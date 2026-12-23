package net.kdt.pojavlaunch;

/**
 * Session-only, downward calibration for a 90 FPS target. Each resize reallocates
 * game framebuffers, so avoid repeated up/down transitions and ignore isolated stalls.
 */
final class FrameRateTarget {
    static final int FPS = 90;
    private final int floor;
    private int scale;
    private long lastTime, settleUntil;
    private int lastCount, slowSeconds;
    private boolean sampling;

    FrameRateTarget(int shortSide, int preferredPercent) {
        int side = Math.max(1, shortSide);
        // Keep the launcher's 5% steps. Never raise an already low user setting.
        int start = Math.max(25, (720 * 20 / side) * 5);
        scale = Math.min(preferredPercent, start);
        floor = Math.min(scale, Math.max(25, ((500 * 20 + side - 1) / side) * 5));
    }

    int percent() { return scale; }

    boolean canAdjust() { return scale > floor; }

    void suspend() {
        sampling = false;
        slowSeconds = 0;
    }

    boolean sample(long nowMs, int count) {
        if (!sampling) {
            sampling = true;
            settleUntil = nowMs + 4000;
            lastTime = nowMs;
            lastCount = count;
            return false;
        }
        long elapsed = nowMs - lastTime;
        int posts = count - lastCount;
        lastTime = nowMs;
        lastCount = count;
        if (elapsed < 800 || elapsed > 1500 || nowMs < settleUntil || !canAdjust()) {
            slowSeconds = 0;
            return false;
        }
        float fps = posts * 1000f / elapsed;
        // Do not chase loading screens, brief chunk builds or normal cap jitter.
        if (fps < 15 || fps >= FPS - 2) {
            slowSeconds = 0;
            return false;
        }
        if (++slowSeconds < 3) return false;
        scale = Math.max(floor, scale - (fps < 65 ? 10 : 5));
        slowSeconds = 0;
        settleUntil = nowMs + 6000;
        return true;
    }
}
