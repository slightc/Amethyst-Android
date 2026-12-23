package net.kdt.pojavlaunch.prefs;

import java.io.IOException;
import java.io.Writer;
import java.util.Arrays;
import java.util.Locale;

/** Snapshot of successful main-window posts. Submission includes driver waits, not limiter sleep. */
final class FrameStats {
    private final int[] pairs;
    final int count, p50, p95, p99, submitP99;
    final double fps, low, seconds;
    int over33, over50;

    FrameStats(int[] pairs) {
        this.pairs = pairs;
        count = pairs.length / 2;
        if (count == 0 || count * 2 != pairs.length) throw new IllegalArgumentException();
        int[] intervals = new int[count], submit = new int[count];
        long total = 0, slow = 0;
        for (int i = 0; i < count; ++i) {
            int us = intervals[i] = pairs[2 * i];
            submit[i] = pairs[2 * i + 1];
            total += us;
            if (us > 33333) over33++;
            if (us > 50000) over50++;
        }
        Arrays.sort(intervals);
        Arrays.sort(submit);
        int tail = (count + 99) / 100;
        for (int i = count - tail; i < count; ++i) slow += intervals[i];
        seconds = total / 1e6;
        fps = count * 1e6 / Math.max(1L, total);
        low = tail * 1e6 / Math.max(1L, slow);
        p50 = intervals[(count * 50 - 1) / 100];
        p95 = intervals[(count * 95 - 1) / 100];
        p99 = intervals[(count * 99 - 1) / 100];
        submitP99 = submit[(count * 99 - 1) / 100];
    }

    String summary(boolean zh) {
        return String.format(Locale.US, zh
                ? "%d 帧间隔 · %.1f 秒\n平均 %.1f FPS · 1%% Low %.1f FPS\n\n帧时间（毫秒）\nP50 %.2f · P95 %.2f · P99 %.2f\n提交耗时 P99 %.2f 毫秒\n\n超过 33.33 毫秒 %d 次\n其中超过 50 毫秒 %d 次"
                : "%d intervals · %.1f s\nMean %.1f FPS · 1%% low %.1f FPS\n\nFrame time (ms)\nP50 %.2f · P95 %.2f · P99 %.2f\nSubmit P99 %.2f ms\n\nOver 33.33 ms: %d\nOf these, over 50 ms: %d",
                count, seconds, fps, low, p50 / 1000., p95 / 1000., p99 / 1000.,
                submitP99 / 1000., over33, over50);
    }

    void write(Writer out, String settings) throws IOException {
        out.write("index,play_us,interval_us,submit_us,launcher_cap_fps,width,height,display_hz_at_export_request\n");
        long elapsed = 0;
        for (int i = 0; i < count; ++i) {
            elapsed += pairs[2 * i];
            out.write((i + 1) + "," + elapsed + "," + pairs[2 * i] + "," + pairs[2 * i + 1]
                    + "," + settings + "\n");
        }
    }
}
