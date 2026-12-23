// cc -std=c11 -Iapp_pojavlauncher/src/main/jni scripts/handheld/frame_timing_test.c
#include <assert.h>
#include <stdio.h>
#include "frame_timing.h"

int main(void) {
    int64_t period = FRAME_PERIOD_NS, t = 2000000000LL;
    int64_t deadline = next_deadline(0, t);
    assert(deadline == t + period);
    for (int i = 0; i < 72000; ++i) {
        int64_t wake = deadline + (i % 10) * 100000;
        deadline = next_deadline(deadline, wake);
        assert(deadline == t + (i + 2) * period);
    }
    int64_t late = deadline + 45000000;
    assert(next_deadline(deadline, late) == late + period);
    static frame_history_t h;
    static int32_t samples[FRAME_HISTORY_SIZE * 2];
    frame_post(&h, t, t + 100000);
    assert(!frame_copy(&h, samples));
    for (int i = 1; i <= FRAME_HISTORY_SIZE + 17; ++i) {
        t += period;
        frame_post(&h, t + 100000 - i * 1000LL, t + 100000);
    }
    assert(frame_copy(&h, samples) == FRAME_HISTORY_SIZE * 2);
    for (int i = 0; i < FRAME_HISTORY_SIZE; ++i) {
        assert(samples[2*i] == 16666 && samples[2*i+1] == i + 18);
    }
    h.last = 0;
    frame_post(&h, t, t + 10000000000LL);
    assert(h.cursor == 17);
    frame_post(&h, t + 10079000000LL, t + 10080000000LL);
    assert(h.samples[17][0] == 80000 && h.samples[17][1] == 1000);
    assert(frame_micros(3000000000000LL) == INT32_MAX);
    puts("Frame timing OK");
}
