package com.jun1wata.astrocameravr;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Locale;
import java.util.function.Predicate;

final class SerRecordingInfo {
    private static final long UNIX = 621355968000000000L;
    private static final int MAX_CHANGES = 1024;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH_mm_ss", Locale.ROOT);
    record Settings(double exposureUs, double gain, double offset, double traffic, int captureSlowdown) {
        Settings(double exposureUs,double gain,double offset,double traffic){this(exposureUs,gain,offset,traffic,-1);}
    }
    record Change(Instant utc, long frame, Settings value) {}
    final Instant requested;
    final ZoneId zone;
    final String version, camera, flatFile;
    final boolean flatApplied;
    final int x, y, binX, binY, mode;
    final Settings initial;
    private Settings latest;
    private final ArrayList<Change> changes = new ArrayList<>();
    private int omitted;

    SerRecordingInfo(Instant requested, ZoneId zone, String version, String camera, String flatFile, boolean flatApplied,
                     int x, int y, int binX, int binY, int mode, Settings initial) {
        this.requested = requested;
        this.zone = zone;
        this.version = version;
        this.camera = camera;
        this.flatFile = flatFile;
        this.flatApplied = flatApplied;
        this.x = x;
        this.y = y;
        this.binX = binX;
        this.binY = binY;
        this.mode = mode;
        this.initial = latest = initial;
    }

    String stem() { return CLOCK.format(requested.atZone(zone)); }

    static String unique(String stem, Predicate<String> exists) {
        for (int n=1;n<=9999;n++) {
            String candidate = n == 1 ? stem : stem + String.format(Locale.ROOT, "_%02d", n);
            if (!exists.test(candidate+".ser") && !exists.test(candidate+".ser.part")
                    && !exists.test(candidate+".CameraSettings.txt")
                    && !exists.test(candidate+".CameraSettings.txt.part")) return candidate;
        }
        throw new IllegalArgumentException("SER filename limit");
    }

    synchronized void observe(Instant utc, long frame, Settings next) {
        if (next.equals(latest)) return;
        latest = next;
        if (changes.size() < MAX_CHANGES) changes.add(new Change(utc, frame, next));
        else omitted++;
    }

    static Instant instant(long ticks) {
        long elapsed = ticks - UNIX;
        return Instant.ofEpochSecond(Math.floorDiv(elapsed, 10_000_000L),
                Math.floorMod(elapsed, 10_000_000L)*100);
    }

    synchronized String format(int w, int h, int color, int frames, int drops, int repeats,
                               long first, long last, boolean partial) {
        return format(w,h,color,frames,drops,repeats,first,last,partial,16);
    }

    synchronized String format(int w, int h, int color, int frames, int drops, int repeats,
                               long first, long last, boolean partial, int bits) {
        Instant start = instant(first), end = instant(last);
        double actualFps = frames > 1 && last > first ? (frames-1)*10_000_000.0/(last-first) : 0;
        return "[" + clean(camera) + "]\r\n"
                + "Application=Astro Camera VR " + clean(version) + "\r\n"
                + "Camera=" + clean(camera) + "\r\n"
                + "Binning=" + binX + "x" + binY + "\r\n"
                + "Capture Area=" + w + "x" + h + "\r\n"
                + "ROI=" + x + "," + y + "," + w + "," + h + "\r\n"
                + "ReadMode=" + mode + "\r\n"
                + "Colour Space=RAW" + bits + "\r\n"
                + "Bayer Pattern=" + switch (color) {
                    case 8 -> "RGGB"; case 9 -> "GRBG"; case 10 -> "GBRG"; case 11 -> "BGGR"; default -> "MONO";
                } + "\r\n" + settings(initial, "\r\n") + "\r\n"
                + "FlatCorrection=" + (flatApplied ? "On" : "Off") + "\r\n"
                + (flatApplied ? "FlatFile=" + (flatFile.isEmpty() ? "Not saved" : clean(flatFile)) + "\r\n" : "")
                + "StartCapture=" + start + "\r\nEndCapture=" + end + "\r\n"
                + "StartCaptureLocal=" + start.atZone(zone).toOffsetDateTime() + "\r\n"
                + "EndCaptureLocal=" + end.atZone(zone).toOffsetDateTime() + "\r\n"
                + "FramesCaptured=" + frames + "\r\nDroppedFrames=" + drops + "\r\n"
                + "RepeatedCapturedFrames=" + repeats + "\r\n"
                + String.format(Locale.ROOT, "ActualFrameRate=%.4ffps\r\n", actualFps)
                + "RecordingStatus=" + (partial ? "WriteError" : "Complete") + "\r\n"
                + changesText();
    }

    private String changesText() {
        if (changes.isEmpty()) return "";
        StringBuilder out = new StringBuilder("\r\n[Setting changes during recording]\r\n");
        for (Change c : changes) out.append(c.utc()).append(" capturedBeforeChange=").append(c.frame())
                .append(' ').append(settings(c.value(), " / ")).append("\r\n");
        if (omitted > 0) out.append("AdditionalChanges=").append(omitted).append("\r\n");
        return out.toString();
    }

    private static String settings(Settings s, String separator) {
        return String.format(Locale.ROOT, "Exposure=%.4fms%sGain=%s%sOffset=%s%sUSB Traffic=%s%%",
                s.exposureUs()/1000.0, separator, number(s.gain()), separator, number(s.offset()),
                separator, number(s.traffic()))
                + (s.captureSlowdown()<0 ? "" : separator+"Capture Slowdown="+s.captureSlowdown());
    }

    private static String number(double n) {
        if (!Double.isFinite(n)) return "N/A";
        return n == Math.rint(n) ? Long.toString((long)n) : Double.toString(n);
    }

    private static String clean(String value) {
        return value.replace('\r',' ').replace('\n',' ');
    }
}