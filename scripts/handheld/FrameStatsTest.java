package net.kdt.pojavlaunch.prefs;

import java.io.StringWriter;

public final class FrameStatsTest {
    public static void main(String[] args) throws Exception {
        int[] data = new int[400];
        for (int i = 0; i < 200; i++) {
            data[2 * i] = 16667;
            data[2 * i + 1] = 100;
        }
        data[0] = 80000;
        data[20] = 50000;
        data[40] = 33333;
        FrameStats stats = new FrameStats(data);
        assert stats.count == 200 && stats.over33 == 2 && stats.over50 == 1;
        assert stats.p50 == 16667 && stats.p95 == 16667 && stats.p99 == 33333;
        assert stats.submitP99 == 100;
        assert Math.abs(stats.low - 1e6 / 65000) < 1e-6;
        assert stats.summary(true).contains("15.4 FPS");
        assert stats.summary(false).contains("33.33");
        StringWriter csv = new StringWriter();
        stats.write(csv, "0,1560,720,120.0");
        String[] lines = csv.toString().split("\n");
        assert lines.length == 201;
        assert lines[1].equals("1,80000,80000,100,0,1560,720,120.0");
        assert lines[2].startsWith("2,96667,16667,100,");
        assert lines[200].startsWith("200," + (197 * 16667 + 163333) + ",");
        FrameStats single = new FrameStats(new int[] {20000, 99});
        assert single.fps == 50 && single.low == 50 && single.p99 == 20000;
        for (int fps : new int[]{30, 60, 90, 120, 144}) {
            int[] samples = new int[2 * fps];
            for (int i = 0; i < fps; ++i) samples[2 * i] = 1_000_000 / fps;
            FrameStats run = new FrameStats(samples);
            assert Math.abs(run.fps - fps) < 0.02;
            assert Math.abs(run.low - fps) < 0.02;
        }
        System.out.println("Frame report OK");
    }
}
