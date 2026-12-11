package com.jun1wata.astrocameravr;

import java.util.LinkedHashMap;
import java.util.Map;

/** Tracks touch and generic notifications without suppressing independent clicks. */
final class ZoomPress {
    private static final long ROUTE_SKEW_MS = 8;
    enum Route { TOUCH, GENERIC }
    enum Decision {
        ACCEPT(true), REJECT(false), DUPLICATE(true), DUPLICATE_OUTSIDE(false);
        final boolean consumed;
        Decision(boolean consumed) { this.consumed = consumed; }
    }

    private static final class Operation {
        final boolean owned;
        boolean paired;
        long endedAt = Long.MAX_VALUE;
        Operation(boolean owned) { this.owned = owned; }
        Decision duplicate() { return owned ? Decision.DUPLICATE : Decision.DUPLICATE_OUTSIDE; }
    }

    private static final class Stream {
        Operation operation;
        long downTime, eventTime;
        boolean active;

        void start(long downTime, long eventTime, Operation operation) {
            this.operation = operation;
            this.downTime = downTime;
            this.eventTime = eventTime;
            active = true;
        }

        boolean repeats(long down, long at) {
            return active && (down > 0 && down == downTime || at == eventTime);
        }

        boolean canPair(long down, long at) {
            if (operation == null || operation.paired || at > operation.endedAt) return false;
            // Android normally provides the same gesture downTime on both routes.
            if (down > 0 && down == downTime) return true;
            // Some pointer adapters omit or change downTime. Pair only overlapping press starts.
            return active && operation.endedAt == Long.MAX_VALUE && Math.abs(at - eventTime) <= ROUTE_SKEW_MS;
        }
    }

    private static final class Device {
        final Stream touch = new Stream();
        final Stream generic = new Stream();
        Stream stream(Route route) { return route == Route.TOUCH ? touch : generic; }
        Stream other(Route route) { return route == Route.TOUCH ? generic : touch; }
    }

    private final Map<Integer, Device> devices = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, Device> oldest) {
            return size() > 16;
        }
    };

    Decision start(Route route, int deviceId, long downTime, long eventTime, boolean inImage) {
        Device device = devices.computeIfAbsent(deviceId, ignored -> new Device());
        Stream stream = device.stream(route);
        if (stream.repeats(downTime, eventTime)
                || route == Route.GENERIC && stream.active && eventTime <= stream.operation.endedAt) {
            return stream.operation.duplicate();
        }
        Stream other = device.other(route);
        if (other.canPair(downTime, eventTime)) {
            other.operation.paired = true;
            stream.start(downTime, eventTime, other.operation);
            return stream.operation.duplicate();
        }
        stream.start(downTime, eventTime, new Operation(inImage));
        return inImage ? Decision.ACCEPT : Decision.REJECT;
    }

    boolean continuation(Route route, int deviceId, long downTime, long eventTime, boolean terminal) {
        Device device = devices.get(deviceId);
        if (device == null) return false;
        Stream stream = device.stream(route);
        if (!stream.active || eventTime < stream.eventTime
                || route == Route.TOUCH && downTime > 0 && stream.downTime > 0 && downTime != stream.downTime) {
            return false;
        }
        if (terminal) {
            stream.active = false;
            stream.operation.endedAt = Math.min(stream.operation.endedAt, eventTime);
        }
        return stream.operation.owned;
    }
}

