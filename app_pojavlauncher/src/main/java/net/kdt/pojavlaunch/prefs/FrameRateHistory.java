package net.kdt.pojavlaunch.prefs;

/** UI-thread samples of the render thread's cumulative count, indexed newest first. */
final class FrameRateHistory {
    static final int SAMPLE_MS = 250;
    static final long SPAN_NS = 15_000_000_000L;
    private static final long SECOND = 1_000_000_000L;
    private static final int CAPACITY = (int) (SPAN_NS / (SAMPLE_MS * 1_000_000L)) + 2;
    private final int[] frames = new int[CAPACITY];
    private final long[] times = new long[CAPACITY];
    private int head, size;

    void reset(long now, int count) {
        head = 0;
        size = 1;
        times[0] = now;
        frames[0] = count;
    }

    void add(long now, int count) {
        if (now <= times[head]) return;
        if (size == 0 || now - times[head] > SPAN_NS) {
            reset(now, count);
            return;
        }
        head = (head + 1) % CAPACITY;
        frames[head] = count;
        times[head] = now;
        size = Math.min(size + 1, CAPACITY);
        while (size > 2 && age(size - 2) >= SPAN_NS) size--;
    }

    int intervals() {
        return Math.max(0, size - 1);
    }

    private int index(int offset) {
        return (head - offset + CAPACITY) % CAPACITY;
    }

    long age(int offset) {
        return times[head] - times[index(offset)];
    }

    private float rate(int recent, int older) {
        // Subtract as ints so a wrap of the native 32-bit counter is harmless.
        int delta = frames[index(recent)] - frames[index(older)];
        return (float) (delta * (double) SECOND / (age(older) - age(recent)));
    }

    float sample(int offset) {
        return rate(offset, offset + 1);
    }

    int average() {
        if (size < 2) return -1;
        int offset = 1;
        while (offset < intervals() && age(offset) < SECOND) offset++;
        return Math.round(rate(0, offset));
    }
}
