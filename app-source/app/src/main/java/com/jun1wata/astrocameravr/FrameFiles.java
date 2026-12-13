package com.jun1wata.astrocameravr;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;

final class FrameFiles {
    record Capture(Instant utc, String model, double exposure, double gain, double offset, long trial, long frame,
                   boolean monochrome, boolean unresolvedCfa) {
        Capture(Instant utc, String model, double exposure, double gain, double offset, long trial, long frame,
                boolean monochrome) {
            this(utc, model, exposure, gain, offset, trial, frame, monochrome, false);
        }
        Capture(Instant utc, String model, double exposure, double gain, double offset, long trial, long frame) {
            this(utc, model, exposure, gain, offset, trial, frame, false);
        }
    }
    interface DriveExport {
        String copy(String id, Path raw, Path png, Path metadata) throws IOException;
    }

    record Result(String id, boolean raw, boolean png, boolean complete, String error,
                  String driveFolder, String driveError) {
        Result(String id, boolean raw, boolean png, boolean complete, String error) {
            this(id, raw, png, complete, error, "", "");
        }
        String message() {
            return complete ? "保存済み files/frames/" + id + " (.raw/.png/.txt)" : "RAW/PNG 保存失敗 / " + error;
        }
    }

    static void save(Context context, byte[] pixels, FrameFormat format, Capture capture,
                     Consumer<String> log, Consumer<Result> done) {
        save(context, pixels, format, capture, log, null, done);
    }

    static void save(Context context, byte[] pixels, FrameFormat format, Capture capture,
                     Consumer<String> log, DriveExport drive, Consumer<Result> done) {
        new Thread(() -> done.accept(write(context, pixels, format, capture, log, drive)),
                "AstroCamera-FrameWriter").start();
    }

    private static Result write(Context context, byte[] pixels, FrameFormat format, Capture capture, Consumer<String> log) {
        return write(context, pixels, format, capture, log, null);
    }

    private static Result write(Context context, byte[] pixels, FrameFormat format, Capture capture,
                                Consumer<String> log, DriveExport drive) {
        String id = "frame-" + UUID.randomUUID();
        if (format == null || pixels.length != format.payloadBytes()
                || ((format.bits() == 16 || capture.monochrome() || capture.unresolvedCfa()) && format.channels() != 1)
                || (capture.unresolvedCfa() && format.bayer() != null)) {
            return new Result(id, false, false, false, "ペイロードと形式が一致しません");
        }
        Path dir = new File(context.getFilesDir(), "frames").toPath();
        Path raw = dir.resolve(id + ".raw");
        Path png = dir.resolve(id + ".png");
        Path marker = dir.resolve(id + ".txt");
        Path tempRaw = null, tempPng = null, tempInfo = null;
        boolean rawMoved = false, pngMoved = false, complete = false;
        boolean gray = capture.monochrome() || capture.unresolvedCfa();
        var rawLayout = capture.unresolvedCfa() ? "BAYER_UNKNOWN"
                : capture.monochrome() ? "MONO" : format.channels() == 1 ? "BAYER" : "BGR";
        String pngLayout = gray ? "GRAY" : "RGB";
        long workspace = 0;
        try {
            var image = new StillRgb(pixels, format, capture.model(), gray);
            workspace = image.arrayBytes() + PngEncoder.workspaceBytes(format.width(), format.bits(), image.channels());
            Files.createDirectories(dir);
            tempRaw = Files.createTempFile(dir, id, ".raw.tmp");
            tempPng = Files.createTempFile(dir, id, ".png.tmp");
            tempInfo = Files.createTempFile(dir, id, ".txt.tmp");
            Files.write(tempRaw, pixels);
            long encodeNanos;
            try (var out = Files.newOutputStream(tempPng)) {
                encodeNanos = PngEncoder.write(out, image);
            }
            long pngBytes = Files.size(tempPng);
            if (pngBytes > SavedFrames.MAX_FILE_BYTES) throw new IOException("PNG容量がファイル操作上限を超えました");
            String gains = image.corrected() ? FixedRgbPreview.COEFFICIENTS : "1.0,1.0,1.0";
            log.accept("PNG_SAVE shotId=" + id + " trial=" + capture.trial() + " frame=" + capture.frame()
                    + " size=" + format.width() + "x" + format.height() + " rawLayout=" + rawLayout
                    + " rawBits=" + format.bits() + " rawChannels=" + format.channels() + " inputBayer=" + image.bayer()
                    + " debayer=" + image.method() + " debayerUs=" + image.debayerNanos() / 1000
                    + " rgbCorrectionUs=" + image.correctionNanos() / 1000 + " rgbCorrection=" + gains
                    + " pngLayout=" + pngLayout + " pngBitDepth=" + format.bits() + " pngChannels=" + image.channels()
                    + " pngColorType=" + image.pngType()
                    + " pngEncodeUs=" + encodeNanos / 1000 + " rawBytes=" + pixels.length + " pngBytes=" + pngBytes
                    + " pngWorkspaceBytes=" + workspace + " rawSnapshotBytes=" + pixels.length);
            String info = "trial=" + capture.trial() + " frame=" + capture.frame()
                    + " width=" + format.width() + " height=" + format.height()
                    + " bits=" + format.bits() + " channels=" + format.channels() + " bytes=" + pixels.length
                    + " layout=" + (capture.monochrome() ? "RAW" + format.bits() + " Mono samples"
                    : format.channels() == 1 ? "RAW" + format.bits() + " Bayer samples" : "BGR8")
                    + " stride=" + format.stride() + " roi=" + format.roi()
                    + " bin=" + format.binX() + "x" + format.binY() + " bayer=" + format.bayer()
                    + " readMode=" + format.readMode() + " connectionGeneration=" + format.connectionGeneration()
                    + " formatGeneration=" + format.formatGeneration()
                    + "\nshotId=" + id + "\nacquiredUtc=" + capture.utc() + "\ncameraModel=" + capture.model()
                    + "\nrawByteOrder=" + (format.bits() == 16 ? "little-endian" : "not_applicable")
                    + "\npngBitDepth=" + format.bits() + "\nexposureUs=" + capture.exposure()
                    + "\ngain=" + capture.gain() + "\noffset=" + capture.offset() + "\nframeSequence=" + capture.frame()
                    + "\ncameraColor=" + (capture.monochrome() ? "MONOCHROME" : "COLOR")
                    + "\nbayerBasis=" + format.bayerBasis() + "\nadcBits=UNKNOWN\nadcEvidence=UNAVAILABLE"
                    + "\nrawLayout=" + rawLayout + "\npngLayout=" + pngLayout + "\npngChannels=" + image.channels()
                    + "\npngColorType=" + image.pngType()
                    + "\npngDebayered=" + (image.bayer() != null) + "\npngDebayerMethod=" + image.method()
                    + "\npngInputBayer=" + (image.bayer() == null ? "NONE" : image.bayer())
                    + "\ncfaStatus=" + (capture.unresolvedCfa() ? "UNKNOWN_GRAYSCALE_PREVIEW" : format.bayer() != null ? "CONFIRMED" : "NONE")
                    + "\npngRgbProfile=" + (image.corrected() ? "QHY5III585C_FIXED" : gray ? "NONE" : "IDENTITY")
                    + "\npngRgbCorrectionApplied=" + image.corrected() + "\npngRgbGains=" + gains
                    + "\npngGammaApplied=false\n";
            Files.write(tempInfo, info.getBytes(StandardCharsets.UTF_8));
            Files.move(tempRaw, raw);
            rawMoved = true;
            Files.move(tempPng, png);
            pngMoved = true;
            Files.move(tempInfo, marker); // Publish the completion marker only after both images.
            complete = true;
            if (drive != null) {
                try {
                    return new Result(id, true, true, true, "", drive.copy(id, raw, png, marker), "");
                } catch (IOException | RuntimeException e) {
                    log.accept("DRIVE_SAVE_FAILED shotId=" + id + " error=" + e);
                    return new Result(id, true, true, true, "", "", e.toString());
                }
            }
            return new Result(id, true, true, true, "");
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return new Result(id, rawMoved, pngMoved, false, e.toString());
        } finally {
            deleteTemp(tempRaw);
            deleteTemp(tempPng);
            deleteTemp(tempInfo);
            if (!complete && rawMoved) deleteTemp(raw);
            if (!complete && pngMoved) deleteTemp(png);
            log.accept("PNG_SAVE_RELEASE shotId=" + id + " complete=" + complete
                    + " pngWorkspaceBytes=" + workspace + " release=writer_scope_exit rawSnapshot=writer_exit");
        }
    }

    private static void deleteTemp(Path path) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // A failed write must never publish its marker.
        }
    }

    private FrameFiles() {}
}
