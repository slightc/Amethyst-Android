// cc -std=c11 -Iapp_pojavlauncher/src/main/jni scripts/handheld/frame_timing_test.c
#include <assert.h>
#include <stdio.h>
#include "frame_timing.h"

int main(void) {
    // A change of in-game limit must be reflected in the recorded intervals.
    static frame_history_t h;
    int64_t t = 2000000000LL;
    const int rates[] = {30, 60, 90, 120, 144, 60, 90};
    frame_post(&h, t, t);
    for (unsigned i = 0; i < sizeof(rates) / sizeof(rates[0]); ++i) {
        int64_t interval = 1000000000LL / rates[i];
        t += interval;
        frame_post(&h, t - 150000, t);
        assert(h.samples[i][0] == interval / 1000 && h.samples[i][1] == 150);
    }
    h.last = h.cursor = h.count = 0;
    const int64_t period = 1000000000LL / 90;
    static int32_t samples[FRAME_HISTORY_SIZE * 2];
    frame_post(&h, t, t + 100000);
    assert(!frame_copy(&h, samples));
    for (int i = 1; i <= FRAME_HISTORY_SIZE + 17; ++i) {
        t += period;
        frame_post(&h, t + 100000 - i * 1000LL, t + 100000);
    }
    assert(frame_copy(&h, samples) == FRAME_HISTORY_SIZE * 2);
    for (int i = 0; i < FRAME_HISTORY_SIZE; ++i) {
        assert(samples[2*i] == 11111 && samples[2*i+1] == i + 18);
    }
    h.last = 0;
    frame_post(&h, t, t + 10000000000LL);
    assert(h.cursor == 17);
    frame_post(&h, t + 10079000000LL, t + 10080000000LL);
    assert(h.samples[17][0] == 80000 && h.samples[17][1] == 1000);
    assert(frame_micros(3000000000000LL) == INT32_MAX);
    puts("Frame timing OK");
}
