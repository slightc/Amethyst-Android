package net.kdt.pojavlaunch;

/** Compile with FrameRateTarget and run with java -ea. Does not simulate GPU performance. */
public final class FrameRateTargetTest {
    public static void main(String[] args) {
        for (int size : new int[]{480, 720, 1080, 1200, 1440, 1600}) {
            for (int preferred = 25; preferred <= 100; preferred += 5) {
                FrameRateTarget target = new FrameRateTarget(size, preferred);
                assert target.percent() <= preferred;
                assert target.percent() * size <= 72000;
                int count = 0;
                for (int i = 0; i < 240; i++) {
                    count += 47;
                    int old = target.percent();
                    boolean changed = target.sample(i * 1000L, count);
                    assert changed == (target.percent() < old);
                    assert target.percent() >= 25 && target.percent() % 5 == 0;
                }
                assert !target.canAdjust();
                assert target.percent() * size >= Math.min(50000, size * preferred);
            }
        }

        FrameRateTarget target = new FrameRateTarget(1200, 90);
        assert target.percent() == 60;
        int frames = Integer.MAX_VALUE - 400;
        for (int i = 0; i < 60; i++) {
            frames += i % 3 == 0 ? 48 : 90;
            assert !target.sample(i * 1000L, frames);
        }
        assert target.percent() == 60;
        for (int i = 60; i < 63; i++) target.sample(i * 1000L, frames += 55);
        assert target.percent() == 50;
        for (int i = 63; i < 68; i++) {
            assert !target.sample(i * 1000L, frames += 47);
        }
        target.suspend();
        for (int i = 70; i < 100; i++) {
            assert !target.sample(i * 1000L, frames += 5);
        }
        for (int i = 100; i < 103; i++) target.sample(i * 1000L, frames += 80);
        assert target.percent() == 45 && !target.canAdjust();
        System.out.println("Frame rate target passed");
    }
}
