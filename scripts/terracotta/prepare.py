"""Deterministic ARM64 no-TUN and timing changes for FCL's Terracotta 050b551 build.
See quick-join.patch for the corresponding Rust source changes.
"""
import hashlib
import pathlib
import sys
import urllib.request

FCL = 'c3080bb0f4df0207ef95754a6e850d160759d513'
URL = (f'https://raw.githubusercontent.com/FCL-Team/FoldCraftLauncher/{FCL}/'
       'Terracotta/src/main/jniLibs/arm64-v8a/libterracotta.so')
SHA = '0f5de7f7732208bac23e1befa2a7c58e23f626dcefe2a6ea41d3fc0072a6a910'

def prepare(data):
    if hashlib.sha256(data).hexdigest() != SHA:
        raise ValueError('Unexpected Terracotta build, refusing to change it')
    lib = bytearray(data)

    # The pinned ELF has a 16 KiB bias for the executable LOAD segment.
    def edit(pc, before, after):
        off = pc - 0x4000
        end = off + len(before)
        if lib[off:end] != before or len(before) != len(after):
            raise ValueError(f'Unexpected instructions at {pc:#x}')
        lib[off:end] = after

    # API lookup immediately, preserve the existing 500 ms retry on failure.
    edit(0x305988, bytes.fromhex('19c10e94'), bytes.fromhex('1f2003d5'))
    # sleep(Duration::from_millis(1500)) shared with the unchanged LAN beacon.
    sleep = 0x6b5dec
    helper = bytes.fromhex('01a08c5220008052a1b9a3723a64fe17')
    if lib[sleep-0x4000:sleep-0x4000+16] != helper:
        raise ValueError('Unexpected sleep helper')

    def retry(pc, reg, count, before):
        # cmp wN, count; preserve exit branch; cbz wN, +8; bl sleep_1500ms
        branch = int.from_bytes(before[4:8], 'little')
        instructions = [0x7100001f | reg << 5 | count << 10, branch,
                        0x34000040 | reg, 0x94000000 | ((sleep - pc - 12) // 4)]
        edit(pc, before, b''.join(x.to_bytes(4, 'little') for x in instructions))

    # First probe at t=0. Keep 15 s / 240 s of retry delays respectively.
    retry(0x306ae4, 27, 11, bytes.fromhex('7f170071e009005460008052c6a60e94'))
    retry(0x306e74, 24, 161, bytes.fromhex('1ff30071c037005480008052e2a50e94'))
    # The application already uses NoTun and explicit port forwards. Keep
    # machine-id setup, the Scaffolding port worker and all room traffic intact.
    def branch(pc, original, dest):
        assert pc % 4 == dest % 4 == 0 and 0 < dest - pc < 1 << 27
        word = 0x14000000 | ((dest - pc) // 4)
        edit(pc, bytes.fromhex(original), word.to_bytes(4, 'little'))

    # Skip obtaining JavaVM and the global class reference used only by the
    # Android TUN worker. Resume at the original data directory parser.
    branch(0x2fec44, 'cca20e94', 0x2fecb4)
    # x24 is initialized immediately before this branch for both thread spawns.
    # Run only the second one, which prepares the Scaffolding port.
    branch(0x2fed20, 'b46738a9', 0x2fee9c)
    # Use the existing "address unchanged" continuation. Do not enqueue any
    # TUN requests or retain the room through an unconsumed descriptor handle.
    branch(0x2f703c, '7b7243b8', 0x2f70cc)
    return lib

if __name__ == '__main__':
    target = pathlib.Path(sys.argv[1])
    if len(sys.argv) > 2:
        data = pathlib.Path(sys.argv[2]).read_bytes()
    else:
        with urllib.request.urlopen(URL, timeout=90) as response:
            data = response.read()
    result = prepare(data)
    target.parent.mkdir(exist_ok=True, parents=True)
    target.write_bytes(result)
    print('Terracotta 050b551 / quick join:', hashlib.sha256(result).hexdigest())
