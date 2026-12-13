package com.jun1wata.astrocameravr;

import java.util.List;

public class CapturePreferencesSelfTest {
    public static void main(String[] args) {
        double[] values = {4364.25, 152, 5};
        for (CapturePreferences.Control c : CapturePreferences.Control.values()) {
            double original = values[c.ordinal()];
            require(c.read(Double.toString(original), c.initial) == original, "round trip " + c);
            require(c.read(null, c.initial) == c.initial, "missing " + c);
            for (String invalid : new String[]{"", "NaN", "Infinity", "-1", "invalid"})
                require(c.read(invalid, c.initial) == c.initial, "invalid " + c + " " + invalid);
        }
        require(!CapturePreferences.Control.EXPOSURE.valid(900_000_001), "exposure limit");
        RoiChoices.Size wide = CapturePreferences.roi(2892, 2180);
        RoiChoices.Size small = CapturePreferences.roi(1280, 720);
        require(CapturePreferences.roi(-1, 720) == null, "corrupt ROI");
        List<RoiChoices.Option> available = List.of(new RoiChoices.Option(wide, 482, 0, ""),
                new RoiChoices.Option(small, 0, 0, ""));
        require(CapturePreferences.chooseRoi(available, small, wide).equals(small), "remembered ROI wins");
        require(CapturePreferences.chooseRoi(available, new RoiChoices.Size(1, 1), wide).equals(wide), "unavailable ROI");
        require(CapturePreferences.chooseRoi(available, null, wide).equals(wide), "initial fallback");
        require(CapturePreferences.chooseRoi(List.of(), small, wide) == null, "no supported ROI");
        System.out.println("Remembered capture settings and supported ROI fallback PASS");
    }

    private static void require(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
    }
}