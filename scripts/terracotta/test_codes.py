"""Run against the pinned FCL and HMCL Terracotta source directories, in that order."""
from pathlib import Path
import subprocess
import sys
import tempfile

here = Path(__file__).resolve().parent
src = here.parents[1] / 'app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/multiplayer'
assert len(sys.argv) == 3
modules = []
for i, directory in enumerate(sys.argv[1:]):
    base = Path(directory) / 'src/controller/rooms'
    decl = (base / 'mod.rs').read_text()
    decl = decl[decl.index('#[derive'):decl.index('impl Room')]
    code = (base / 'scaffolding/room.rs').read_text()
    code = (code[code.index('static CHARS'):code.index('pub fn create_room')]
            + code[code.index('pub fn parse'):code.index('pub fn start_host')])
    modules.append(f'mod upstream{i} {{\n' + decl + code.replace('fn from_value(', 'pub fn from_value(') + '}')
test = r'''
fn main() {
    for i in 0u128..4096 {
        let v = (i * 0xa7e512233ffaedbfcde1) % 34u128.pow(16);
        let v = v - v % 7;
        let a = upstream0::from_value(v);
        let b = upstream1::from_value(v);
        assert_eq!(a, b);
        let x = upstream0::parse(&b.0).unwrap();
        let y = upstream1::parse(&a.0).unwrap();
        assert_eq!((x.code, x.network_name, x.network_secret), b);
        assert_eq!((y.code, y.network_name, y.network_secret), a);
        println!("{}", a.0);
    }
}
'''
with tempfile.TemporaryDirectory() as folder:
    d = Path(folder)
    rust = d / 'codes.rs'
    rust.write_text('\n'.join(modules) + test)
    subprocess.run(['rustc', '--edition=2024', '-Adead_code', rust, '-o', d/'codes'], check=True)
    vectors = d / 'vectors'
    vectors.write_bytes(subprocess.check_output([d/'codes']))
    assert len(vectors.read_text().splitlines()) == 4096
    subprocess.run(['javac', '-d', d, src/'RoomCode.java', src/'RoomHistory.java',
                    here/'RoomCodeTest.java', here/'RoomHistoryTest.java'], check=True)
    subprocess.run(['java', '-cp', d, 'net.kdt.pojavlaunch.multiplayer.RoomCodeTest', vectors], check=True)
    subprocess.run(['java', '-cp', d, 'net.kdt.pojavlaunch.multiplayer.RoomHistoryTest'], check=True)
    print('4096 Scaffolding network identities matched in both directions')
