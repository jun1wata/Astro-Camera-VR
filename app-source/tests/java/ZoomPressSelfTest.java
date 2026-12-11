package com.jun1wata.astrocameravr;

import static com.jun1wata.astrocameravr.ZoomPress.Decision.*;
import static com.jun1wata.astrocameravr.ZoomPress.Route.*;

public final class ZoomPressSelfTest {
    private static final class PreviewFixture {
        final ZoomPress input = new ZoomPress();
        final ZoomCenter center = new ZoomCenter();
        final ZoomRevisions revisions = new ZoomRevisions();
        final ZoomCenter.Picture picture = new ZoomCenter.Picture(10, 55, 1456, 1145,
                ZoomViewport.centered(0.5, 1446, 1090));
        int accepts;
        boolean passToControls;

        ZoomPress.Decision down(ZoomPress.Route route, int deviceId, long down, long time, float x, float y) {
            var point = picture.pick(x, y);
            var decision = input.start(route, deviceId, down, time, point != null);
            passToControls = !decision.consumed;
            if (decision == ACCEPT) {
                center.selectRaw(point.x(), point.y());
                revisions.request(true);
                accepts++;
            }
            return decision;
        }
    }

    private static void dragOnePress(int movement) {
        PreviewFixture f = new PreviewFixture();
        assert f.down(TOUCH, -1, 100, 100, 210, 355) == ACCEPT;
        assert f.center.rawX() == 400 && f.center.rawY() == 600 && f.accepts == 1;
        assert f.picture.pick(210 + movement, 355).x() != f.center.rawX();
        assert f.input.continuation(TOUCH, -1, 100, 105, false); // movement is consumed
        assert f.center.rawX() == 400 && f.accepts == 1;
        assert f.input.continuation(TOUCH, -1, 100, 150, true); // UP
        assert f.center.rawX() == 400 && f.accepts == 1;
        assert !f.input.continuation(TOUCH, -1, 100, 151, true);
    }

    private static void ownershipAndDuplicates() {
        PreviewFixture f = new PreviewFixture();
        assert f.down(TOUCH, -1, 1000, 1000, 210, 355) == ACCEPT;
        assert f.down(GENERIC, -1, 1000, 1015, 600, 355) == DUPLICATE;
        assert f.down(TOUCH, -1, 1000, 1200, 600, 355) == DUPLICATE; // long press
        assert f.down(GENERIC, -1, 0, 1250, 600, 355) == DUPLICATE;
        assert f.accepts == 1 && f.center.rawX() == 400;
        assert f.input.continuation(TOUCH, -1, 1000, 1260, true); // CANCEL
        assert f.input.continuation(GENERIC, -1, 1000, 1261, true);
        assert f.down(GENERIC, -1, 0, 1262, 400, 355) == ACCEPT;
        assert f.down(TOUCH, -1, 1263, 1263, 405, 355) == DUPLICATE; // fallback in reverse order
        assert f.input.continuation(GENERIC, -1, 0, 1264, true);
        assert f.input.continuation(TOUCH, -1, 1263, 1265, true);
        assert f.down(TOUCH, -1, 1266, 1266, 410, 355) == ACCEPT;
        assert f.accepts == 3 && f.center.rawX() == 800;
        assert f.input.continuation(TOUCH, -1, 1266, 1267, true);
        assert f.down(GENERIC, -1, 0, 1268, 420, 355) == ACCEPT; // rapid cross-route from released press
        assert f.accepts == 4;

        PreviewFixture panel = new PreviewFixture();
        assert panel.down(TOUCH, 8, 90, 90, 1550, 500) == REJECT && panel.passToControls;
        assert panel.down(GENERIC, 8, 90, 91, 1100, 500) == DUPLICATE_OUTSIDE && panel.passToControls;
        assert !panel.input.continuation(TOUCH, 8, 90, 110, true);
        assert !panel.input.continuation(GENERIC, 8, 90, 111, true);
        assert panel.down(TOUCH, 8, 120, 120, 970, 54) == REJECT; // letterbox margin
        assert panel.accepts == 0 && panel.revisions.center() == 0;
        assert panel.down(TOUCH, 9, 120, 120, 970, 500) == ACCEPT; // other pointer
    }

    private static void geometryAndRevisions() {
        for (double scale : new double[]{0.5, 1.0, 2.0, 4.0}) {
            var viewport = ZoomViewport.centered(scale, 1446, 1090);
            var picture = new ZoomCenter.Picture(0, 55, 1446, 1145, viewport);
            for (int offset : new int[]{0, 130, 595}) {
                float x = ZoomCenter.viewCoordinate(723 + offset, offset);
                float y = ZoomCenter.viewCoordinate(600 + offset, offset);
                assert picture.pick(x, y).equals(new ZoomCenter.RawPoint(1446, 1090));
            }
            assert picture.pick(1446, 55) == null && picture.pick(0, 1145) == null;
            assert picture.pick(Float.NaN, 55) == null;
            var edge = ZoomViewport.centered(scale, 0, 0);
            assert new ZoomCenter.Picture(0, 55, 1446, 1145, edge).pick(0, 55)
                    .equals(new ZoomCenter.RawPoint(0, 0));
            var clipped = ZoomViewport.centered(scale, 2891, 2179);
            assert new ZoomCenter.Picture(5, 55, 1451, 1145, clipped).pick(1450.99f, 1144.99f)
                    .equals(new ZoomCenter.RawPoint(2891, 2179));
        }

        ZoomRevisions ordering = new ZoomRevisions();
        assert ordering.acceptFrame(0);
        long old = ordering.request(false);
        long first = ordering.request(true);
        long latest = ordering.request(true);
        assert ordering.centerPendingIn(old) && !ordering.acceptFrame(old) && !ordering.acceptFrame(first);
        assert ordering.acceptFrame(latest) && !ordering.centerPendingIn(latest);
        assert ordering.acceptFrame(latest) && !ordering.acceptFrame(first);
        long scroll = ordering.request(false);
        assert ordering.acceptFrame(scroll) && !ordering.acceptFrame(latest) && ordering.center() == latest;
        ordering.newTrial();
        assert ordering.acceptFrame(0) && ordering.center() == latest && ordering.request(false) > scroll;

        assert ZoomViewport.verticalScroll(1, 0, 0) == 1;
        assert ZoomViewport.verticalScroll(0, 1, 1) == 0;
        assert ZoomViewport.scaleAfterScroll(1.0, 1) > 1.0;
        assert ZoomViewport.scaleAfterScroll(1.0, -1) < 1.0;
        assert ZoomViewport.scaleAfterScroll(4.0, 1) == 4.0;
    }

    public static void main(String[] args) {
        for (int movement : new int[]{86, 321, 247, 267}) dragOnePress(movement);
        ownershipAndDuplicates();
        geometryAndRevisions();
        System.out.println("ZoomPressSelfTest PASS: DOWN, drag, UP/CANCEL, long/rapid press, cross-route, panel, geometry, revisions and scroll");
    }
}

