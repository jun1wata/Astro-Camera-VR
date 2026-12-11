package com.jun1wata.astrocameravr;

import java.util.ArrayDeque;
import java.util.List;

/** Session data held in the UI process, independent of the SDK worker lifecycle. */
final class CameraDiagnostics {
    static final int LIMIT = 128;
    record Event(String stage, String outcome, Long result, long elapsedMs, long durationMs, String detail) {}

    private final ArrayDeque<Event> events = new ArrayDeque<>();
    private long started;
    private int dropped;
    private Event firstFailure;
    private Event lastSuccess;

    void reset(long now) {
        events.clear();
        started = now;
        dropped = 0;
        firstFailure = null;
        lastSuccess = null;
    }

    void add(String stage, String outcome, Long result, long now, long durationMs, String detail) {
        Event event = new Event(stage, outcome, result, Math.max(0, now - started), durationMs, detail);
        if ("ok".equals(outcome)) lastSuccess = event;
        if (firstFailure == null && ("failed".equals(outcome) || "blocked".equals(outcome))) firstFailure = event;
        if (events.size() == LIMIT) {
            events.removeFirst();
            dropped++;
        }
        events.addLast(event);
    }

    List<Event> snapshot() { return List.copyOf(events); }
    Event firstFailure() { return firstFailure; }
    Event lastSuccess() { return lastSuccess; }
    int dropped() { return dropped; }
}
