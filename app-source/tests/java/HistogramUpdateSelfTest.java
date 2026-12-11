package com.jun1wata.astrocameravr;

public final class HistogramUpdateSelfTest {
    public static void main(String[] args) {
        HistogramUpdate update = new HistogramUpdate();
        update.visibility(true);
        assert !update.due(100);
        update.start();
        assert update.due(100);
        assert update.accepts(7, 7, 1, 1);
        assert !update.accepts(7, 7, 2, 1);
        assert !update.accepts(7, 8, 1, 1);
        assert update.record(100) == 0;
        for (int ms = 101; ms < 1100; ms++) assert !update.due(ms);
        assert update.due(1100);
        assert update.record(1100) == 1000;
        update.visibility(false);
        assert !update.due(8000) && !update.accepts(7, 7, 1, 1);
        update.visibility(true);
        assert update.due(8000);
        assert update.record(8000) == 6900;
        assert !update.due(8001); // No catch-up work.
        update.stop();
        assert update.hasSnapshot() && !update.due(9999) && !update.accepts(7, 7, 1, 1);
        update.start();
        assert update.due(10000); // First valid frame after LIVE restart.
        update.clear();
        assert !update.hasSnapshot() && !update.due(12000);
        update.start();
        assert !update.accepts(0, 0, 1, 1);
        assert !update.accepts(9, 7, 1, 1); // Reconnect or process failure.

        assert HistogramUpdate.saturation(0, 0).equals("—");
        assert HistogramUpdate.saturation(0, 24797).equals("0.00%");
        assert HistogramUpdate.saturation(24797, 24797).equals("100.00%");
        assert HistogramUpdate.saturation(1, 49594).equals("<0.01% (1)");
        assert HistogramUpdate.saturation(1, 20000).equals("0.01%");
        assert HistogramUpdate.saturation(19, 1008).equals("1.88%");
        System.out.println("HistogramUpdate: visibility/epoch/trial, stop/retain/clear, 1s cadence, "
                + "255 DN and saturation rounding PASS");
    }
}
