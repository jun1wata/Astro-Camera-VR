package com.jun1wata.astrocameravr;

import java.util.Arrays;

public final class TrafficSettingSelfTest {
    public static void main(String[] args) {
        int[] full = TrafficSetting.choices(0, 80, 0);
        assert full.length == 81;
        for (int i = 0; i < full.length; i++) assert full[i] == i && TrafficSetting.restore(i) == i;
        assert TrafficSetting.restore(-1) == 10 && TrafficSetting.restore(81) == 10;
        assert TrafficSetting.restore(0) == 0 && TrafficSetting.restore(80) == 80;
        assert Arrays.equals(TrafficSetting.choices(50, 65, 3), new int[]{50, 53, 56, 59, 62, 65});
        assert Arrays.equals(TrafficSetting.choices(58, 66, 2), new int[]{58, 60, 62, 64, 66});
        assert Arrays.equals(TrafficSetting.choices(1.5, 6, 0.5), new int[]{2, 3, 4, 5, 6});
        assert Arrays.equals(TrafficSetting.choices(1.5, 6, 1), new int[]{});
        assert Arrays.equals(TrafficSetting.choices(40, 40, 0), new int[]{40});
        assert TrafficSetting.choices(5, 0, 1).length == 0;
        assert TrafficSetting.choices(0, 60, Double.NaN).length == 0;
        assert TrafficSetting.choices(0, 80, 1e12).length == 1;
        int[] observed = TrafficSetting.choices(0, 60, 1);
        assert observed.length == 61 && TrafficSetting.nearest(observed, 80) == 60;
        assert TrafficSetting.nearest(full, 80) == 80;
        assert TrafficSetting.nearest(new int[]{}, 40) == TrafficSetting.UNAVAILABLE;
        assert TrafficSetting.readback(70) == 70;
        assert Double.isNaN(TrafficSetting.readback(0xffff_ffffL));
        assert Double.isNaN(TrafficSetting.readback(-1));
        assert TrafficSetting.accepted(40, 0, 40) && TrafficSetting.accepted(40, 0, Double.NaN);
        assert !TrafficSetting.accepted(40, 0, 41) && !TrafficSetting.accepted(40, -1, 40);
        System.out.println("TrafficSettingSelfTest PASS: all 81 values, default, preserved preferences, SDK range and readback");
    }
}
