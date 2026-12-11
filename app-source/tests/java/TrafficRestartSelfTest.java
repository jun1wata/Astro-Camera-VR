package com.jun1wata.astrocameravr;

import static com.jun1wata.astrocameravr.TrafficRestart.Result.*;

public final class TrafficRestartSelfTest {
    private static final class Camera {
        boolean live = true, stopRequested, detached;
        String failAt = "", stopAt = "", detachAt = "";
        final StringBuilder order = new StringBuilder();

        boolean allowed() { return !stopRequested && !detached; }

        boolean step(String name, boolean expectedLive, boolean resultingLive) {
            assert live == expectedLive : name;
            order.append(name).append(' ');
            if (stopAt.equals(name)) stopRequested = true;
            if (detachAt.equals(name)) detached = true;
            if (failAt.equals(name)) return false;
            live = resultingLive;
            return true;
        }

        TrafficRestart.Result run() {
            return TrafficRestart.run(this::allowed, () -> step("STOP", true, false),
                    () -> step("SET", false, false), () -> step("BEGIN", false, true));
        }
    }

    public static void main(String[] args) {
        Camera camera = new Camera();
        assert camera.run() == WAITING_FRAME && camera.order.toString().equals("STOP SET BEGIN ");
        for (String step : new String[]{"STOP", "SET", "BEGIN"}) {
            String prefix = "STOP SET BEGIN ".split(step, 2)[0] + step + " ";
            camera = new Camera();
            camera.stopAt = step;
            assert camera.run() == CANCELED && camera.order.toString().equals(prefix);
            camera = new Camera();
            camera.detachAt = step;
            assert camera.run() == CANCELED && camera.order.toString().equals(prefix);
        }
        camera = new Camera();
        camera.stopRequested = true;
        assert camera.run() == CANCELED && camera.order.isEmpty();
        String[] operations = {"STOP", "SET", "BEGIN"};
        TrafficRestart.Result[] failures = {STOP_FAILED, WRITE_FAILED, BEGIN_FAILED};
        for (int i = 0; i < failures.length; i++) {
            camera = new Camera();
            camera.failAt = operations[i];
            assert camera.run() == failures[i];
            assert camera.order.toString().endsWith(operations[i] + " ");
        }

        TrafficRequests requests = new TrafficRequests();
        requests.offer(1);
        TrafficRequests.Request first = requests.take();
        for (int value = 2; value <= 60; value++) requests.offer(value);
        assert requests.inFlight() && requests.queued() && requests.take() == null;
        assert !requests.complete(first.token() + 1) && requests.complete(first.token());
        TrafficRequests.Request last = requests.take();
        assert last.value() == 60 && last.token() != first.token();
        requests.offer(25);
        requests.discard();
        assert requests.complete(last.token()) && requests.take() == null;
        requests.offer(30);
        last = requests.take();
        requests.clear();
        assert !requests.complete(last.token()) && requests.take() == null;
        System.out.println("TrafficRestartSelfTest PASS: serial stop/set/begin, cancel and failures at every boundary, latest request and stale replies");
    }
}
