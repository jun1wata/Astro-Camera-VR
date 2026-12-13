package com.jun1wata.astrocameravr;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

final class CaptureSaveLayout {
    static String folder(Instant captured, ZoneId localZone) {
        return captured.atZone(localZone).toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE);
    }

    // Worker-thread-only UI estimator. No per-frame clock read, allocation, or I/O.
    static final class CaptureFps {
        private static final long WINDOW_NS = 3_000_000_000L;
        private static final int CAPACITY = 4096;
        private static final int MASK = CAPACITY - 1;
        private final long[] samples = new long[CAPACITY];
        private int first, size;

        void reset() {
            first = size = 0;
        }

        void record(long timestampNs) {
            while (size > 0 && (size == CAPACITY || timestampNs - samples[first] > WINDOW_NS)) {
                first = (first + 1) & MASK;
                size--;
            }
            samples[(first + size) & MASK] = timestampNs;
            size++;
        }

        double fps() {
            if (size < 2) return 0;
            long span = samples[(first + size - 1) & MASK] - samples[first];
            return span > 0 ? (size - 1) * 1_000_000_000.0 / span : 0;
        }
    }

    private CaptureSaveLayout() {}
}
