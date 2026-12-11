package com.jun1wata.astrocameravr;

/** The worker may replace the mapping once the UI has finished its outstanding read. */
final class PreviewLease {
    private long generation;
    private int token;

    long generation() { return generation; }
    boolean inFlight() { return token != 0; }
    long nextGeneration() { return generation + 1; }

    void publish() {
        if (inFlight()) throw new IllegalStateException("outstanding frame");
        generation++;
    }

    void sent(int token) { this.token = token; }

    boolean acknowledge(long generation, int token) {
        if (!inFlight() || !matches(generation, this.generation) || token != this.token) return false;
        this.token = 0;
        return true;
    }

    static boolean matches(long incoming, long active) { return incoming > 0 && incoming == active; }
    static boolean isNewer(long incoming, long active) { return incoming > active; }
}
