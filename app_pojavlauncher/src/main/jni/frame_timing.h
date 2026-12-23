#ifndef AMETHYST_FRAME_TIMING_H
#define AMETHYST_FRAME_TIMING_H

#include <stdint.h>
#include <limits.h>

#define FRAME_HISTORY_SIZE 7200

static inline int32_t frame_micros(int64_t ns) {
    int64_t us = ns / 1000;
    return us > INT32_MAX ? INT32_MAX : (int32_t)us;
}

typedef struct {
    int64_t last;
    unsigned cursor, count;
    int32_t samples[FRAME_HISTORY_SIZE][2];
} frame_history_t;

static inline void frame_post(frame_history_t *h, int64_t start, int64_t end) {
    if (h->last && end > h->last) {
        h->samples[h->cursor][0] = frame_micros(end - h->last);
        h->samples[h->cursor][1] = frame_micros(end - start);
        h->cursor = (h->cursor + 1) % FRAME_HISTORY_SIZE;
        if (h->count < FRAME_HISTORY_SIZE) ++h->count;
    }
    h->last = end;
}

static inline unsigned frame_copy(const frame_history_t *h, int32_t *out) {
    unsigned i = (h->cursor + FRAME_HISTORY_SIZE - h->count) % FRAME_HISTORY_SIZE;
    for (unsigned n = 0; n < h->count; ++n) {
        *out++ = h->samples[i][0];
        *out++ = h->samples[i][1];
        i = (i + 1) % FRAME_HISTORY_SIZE;
    }
    return h->count * 2;
}
#endif
