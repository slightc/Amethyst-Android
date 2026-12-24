"""python3 test_timing.py path/to/libterracotta.so (requires unicorn 2.x)"""
import hashlib
import sys
from pathlib import Path
from unicorn import Uc, UC_ARCH_ARM64, UC_MODE_ARM
from unicorn.arm64_const import UC_ARM64_REG_PC, UC_ARM64_REG_X0, UC_ARM64_REG_W1
from unicorn.arm64_const import UC_ARM64_REG_W24, UC_ARM64_REG_W27

data = Path(sys.argv[1]).read_bytes()
assert hashlib.sha256(data).hexdigest() == 'a592c67db35b89df7798cea172dcf76e4578e1bd1bc7e3f189eca08813d97375'
cpu = Uc(UC_ARCH_ARM64, UC_MODE_ARM)
cpu.mem_map(0x4000, 0x800000)
cpu.mem_write(0x4000, data)

def step(pc, count):
    cpu.emu_start(pc, 0, count=count)
    return cpu.reg_read(UC_ARM64_REG_PC)

assert step(0x305988, 1) == 0x30598c  # API check
for pc, counter, limit, fail in [(0x306ae4, UC_ARM64_REG_W27, 11, 0x306c24),
                                  (0x306e74, UC_ARM64_REG_W24, 161, 0x307570)]:
    cpu.reg_write(counter, 0)
    assert step(pc, 3) == pc + 16  # first attempt skips BL
    for i in range(1, limit):
        cpu.reg_write(counter, i)
        assert step(pc, 8) == 0x64eee0  # std::thread::sleep
        assert cpu.reg_read(UC_ARM64_REG_X0) == 1
        assert cpu.reg_read(UC_ARM64_REG_W1) == 500_000_000
    cpu.reg_write(counter, limit)
    assert step(pc, 2) == fail
print('ARM64 initial probes, every retry and both exit branches passed')

# Test the actual control flow at each of the three Android TUN call sites.
assert step(0x2fec44, 1) == 0x2fecb4   # directory parsing, no JVM/global ref
assert step(0x2fed1c, 2) == 0x2fee9c   # skip only the TUN thread
assert cpu.reg_read(UC_ARM64_REG_W24) == 0x779000
assert step(0x2f703c, 1) == 0x2f70cc   # skip queueing a TUN request
print('Userspace-only Android startup and address-change branches passed')
