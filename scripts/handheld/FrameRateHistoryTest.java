package net.kdt.pojavlaunch.prefs;

/** Run with java -ea, compiling alongside FrameRateHistory.java without Android dependencies. */
public final class FrameRateHistoryTest {
    private static final long MS = 1_000_000L;

    public static void main(String[] args) {
        FrameRateHistory h = new FrameRateHistory();
        for (int rate : new int[]{0, 15, 30, 60, 90, 120, 144}) {
            h.reset(0, 0);
            assert h.average() == -1;
            for (int i = 1; i <= 500; i++) {
                h.add(i * 250 * MS, i * rate / 4);
                if (i >= 4) assert h.average() == rate;
                assert h.intervals() == Math.min(i, 60);
            }
            assert h.age(60) == 15_000 * MS;
        }

        // Use actual elapsed time, including irregular Android handler intervals.
        h.reset(0, 200);
        h.add(300 * MS, 218);
        h.add(700 * MS, 242);
        h.add(1050 * MS, 263);
        assert h.average() == 60 && h.sample(0) == 60;
        h.add(1300 * MS, 263);
        assert h.sample(0) == 0 && h.sample(1) == 60 && h.average() == 45;
        h.add(2300 * MS, 263);
        assert h.average() == 0;
        h.add(2550 * MS, 293);
        assert h.sample(0) == 120;
        h.add(2550 * MS, 293);
        assert h.sample(0) == 120;

        h.reset(0, Integer.MAX_VALUE - 4);
        h.add(250 * MS, Integer.MIN_VALUE + 10);
        assert h.average() == 60;
        h.add(30_000 * MS, 500);
        assert h.average() == -1 && h.intervals() == 0;
        h.add(30_250 * MS, 530);
        assert h.average() == 120;
        h.reset(31_000 * MS, 580);
        assert h.intervals() == 0;
        System.out.println("Frame rate history passed");
    }
}
