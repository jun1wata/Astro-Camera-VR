package com.jun1wata.astrocameravr;

enum PreviewDisplayMode {
    MONO, COLOR;

    static PreviewDisplayMode requested(boolean color) { return color ? COLOR : MONO; }

    PreviewDisplayMode applied(boolean colorAvailable) { return colorAvailable ? this : MONO; }

    String logName() { return this == COLOR ? "color" : "mono"; }
}
