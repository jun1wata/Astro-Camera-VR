package com.jun1wata.astrocameravr;

import java.util.Arrays;

// Owned by the UI thread. One IPC in flight and at most one unsent value per control.
final class LiveControlQueue {
    static final int EXPOSURE = 0, GAIN = 1, GAMMA = 2, BRIGHTNESS = 3, CONTRAST = 4, OFFSET = 5;
    private final double[] latest = {Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    private long sequence, inFlight;

    record Request(long token, double exposure, double gain, double gamma, double brightness, double contrast, double offset) {}

    void offerTone(PreviewGamma.Settings tone) {
        offer(GAMMA, tone.gamma());
        offer(BRIGHTNESS, tone.brightness());
        offer(CONTRAST, tone.contrast());
    }

    void offer(int control, double value) {
        latest[control] = value;
    }

    boolean hasPending(int control) {
        return Double.isFinite(latest[control]);
    }

    boolean hasPending() {
        return hasPending(EXPOSURE) || hasPending(GAIN) || hasPending(GAMMA)
                || hasPending(BRIGHTNESS) || hasPending(CONTRAST) || hasPending(OFFSET);
    }

    Request take() {
        if (inFlight != 0 || !hasPending()) return null;
        inFlight = ++sequence;
        Request request = new Request(inFlight, latest[EXPOSURE], latest[GAIN], latest[GAMMA],
                latest[BRIGHTNESS], latest[CONTRAST], latest[OFFSET]);
        Arrays.fill(latest, Double.NaN);
        return request;
    }

    boolean complete(long token) {
        if (token == 0 || token != inFlight) return false;
        inFlight = 0;
        return true;
    }

    void clear() {
        inFlight = 0;
        discardPending();
    }

    void discardPending() {
        Arrays.fill(latest, Double.NaN);
    }
}
