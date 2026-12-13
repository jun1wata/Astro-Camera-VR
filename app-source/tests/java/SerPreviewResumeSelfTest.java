package com.jun1wata.astrocameravr;

public final class SerPreviewResumeSelfTest {
    public static void main(String[] args) {
        ZoomRevisions view = new ZoomRevisions();
        check(view.transition(false, 0, true, 100), "initial live");
        long center = view.request(true);
        check(view.acceptFrame(center), "SER frame with new viewport");
        check(!view.acceptFrame(0), "old viewport rejected while still recording");
        check(!view.transition(true, 100, true, 100), "same trial does not reset");
        check(!view.acceptFrame(0), "same trial preserves stale-frame protection");
        check(view.transition(true, 100, true, 200), "SER stop changed trial while LIVE stayed true");
        check(view.acceptFrame(0), "first restored RAW8 zoom revision accepted");
        check(view.center() == center, "user-selected center is retained");
        check(!view.transition(true, 200, false, 0), "offline status does not start live");
        check(view.transition(false, 0, true, 300), "manual reconnect still resets");
        System.out.println("SER stop -> RAW8 preview revision reset PASS");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
