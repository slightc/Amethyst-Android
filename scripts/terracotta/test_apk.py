"""Check a V2 ARM64 APK after signing. Run with python3 test_apk.py app.apk."""
import hashlib
from pathlib import Path
import sys
from zipfile import ZipFile

with ZipFile(Path(sys.argv[1])) as apk:
    assert apk.testzip() is None
    assert len(apk.namelist()) == len(set(apk.namelist()))
    core = apk.read("lib/arm64-v8a/libterracotta.so")
    assert hashlib.sha256(core).hexdigest() == 'a592c67db35b89df7798cea172dcf76e4578e1bd1bc7e3f189eca08813d97375'
    dex = [name for name in apk.namelist() if name.endswith('.dex')]
    bridge = b'Lnet/burningtnt/terracotta/TerracottaAndroidAPI;'
    found = False
    for name in ['AndroidManifest.xml', *dex]:
        data = apk.read(name)
        found |= bridge in data
        for word in ('android.net.VpnService', 'Landroid/net/VpnService;',
                     'BIND_VPN_SERVICE', 'RoomVpnService', 'onVpnServiceStateChanged',
                     'VPN_REQUEST'):
            for encoding in ('utf-8', 'utf-16-le'):
                assert word.encode(encoding) not in data, (name, word)
    assert found
    print(f'Checked V2 native core, manifest and {len(dex)} DEX files. No Android VPN bindings.')
