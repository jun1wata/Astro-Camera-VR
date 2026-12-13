package com.jun1wata.astrocameravr;

/** Orders the requests and frames of one view. The selected RAW point lives in ZoomCenter. */
final class ZoomRevisions {
    private long sequence, center, centerFloor, newestFrame;

    long request(boolean changesCenter) {
        long revision = ++sequence;
        if (changesCenter) center = centerFloor = revision;
        return revision;
    }

    long center() { return center; }

    void newTrial() {
        newestFrame = centerFloor = 0;
    }

    boolean transition(boolean wasLive, long previousTrial, boolean live, long trial) {
        if (!live || (wasLive && trial == previousTrial)) return false;
        newTrial();
        return true;
    }

    boolean acceptFrame(long revision) {
        if (revision < Math.max(newestFrame, centerFloor)) return false;
        newestFrame = revision;
        return true;
    }

    boolean centerPendingIn(long displayedRevision) {
        return displayedRevision < centerFloor;
    }
}

