package com.jun1wata.astrocameravr;

final class TrafficRequests {
    record Request(long token, int value) {}

    private long sequence;
    private Request inFlight;
    private int latest = TrafficSetting.UNAVAILABLE;

    void offer(int value) { latest = value; }
    boolean inFlight() { return inFlight != null; }
    boolean queued() { return latest != TrafficSetting.UNAVAILABLE; }

    Request take() {
        if (inFlight() || !queued()) return null;
        inFlight = new Request(++sequence, latest);
        discard();
        return inFlight;
    }

    boolean complete(long token) {
        if (!inFlight() || inFlight.token() != token) return false;
        inFlight = null;
        return true;
    }

    void discard() { latest = TrafficSetting.UNAVAILABLE; }

    void clear() {
        discard();
        inFlight = null;
    }
}
