package com.jun1wata.astrocameravr;

import android.graphics.Bitmap;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/** The file worker owns this renderer. No capture service or camera connection is used. */
final class SavedStillRenderer {
    final int width, height;
    private final int channels;
    private final byte[] pixels;
    private final BayerDetection.Pattern bayer;
    private final boolean verifiedModel;
    private final ZoomResampler resampler = new ZoomResampler();
    private final PreviewGamma gamma = new PreviewGamma();
    private DebayerPreview debayer;
    private ByteBuffer nativeOutput;
    private int[] output;
    private int[] planeOutput, fixedLut;
    private byte[] plane;

    SavedStillRenderer(SavedFrames.Image image) {
        width = image.width();
        height = image.height();
        channels = image.channels();
        pixels = image.displaySamples();
        bayer = image.bayer();
        verifiedModel = BayerDetection.knownModel(image.model());
    }

    Bitmap render(ZoomViewport viewport, boolean color, PreviewGamma.Settings tone) throws IOException {
        boolean changed = gamma.update(tone);
        if (changed && fixedLut != null) FixedRgbPreview.compose(tone, fixedLut);
        int size = viewport.outputWidth() * viewport.outputHeight();
        if (output == null || output.length != size) output = new int[size];
        if (bayer != null) {
            if (debayer == null) debayer = new DebayerPreview(pixels.length);
            if (nativeOutput == null || nativeOutput.capacity() != size * Integer.BYTES) {
                nativeOutput = ByteBuffer.allocateDirect(size * Integer.BYTES).order(ByteOrder.nativeOrder());
            }
            debayer.autoPattern = bayer;
            debayer.color = color;
            int[] colorLut = null;
            if (color && verifiedModel) {
                if (fixedLut == null) {
                    fixedLut = new int[FixedRgbPreview.LUT_LENGTH];
                    FixedRgbPreview.compose(tone, fixedLut);
                }
                colorLut = fixedLut;
            }
            if (!debayer.render(ByteBuffer.wrap(pixels), nativeOutput, viewport, 1, gamma.lut(), colorLut)) {
                throw new IOException("保存画像のデベイヤーに失敗しました");
            }
            nativeOutput.asIntBuffer().get(output);
        } else if (channels == 1) {
            resampler.render(ByteBuffer.wrap(pixels), viewport, IntBuffer.wrap(output), gamma.lut());
        } else {
            renderRgb(viewport, color);
        }
        Bitmap bitmap = Bitmap.createBitmap(output, viewport.outputWidth(), viewport.outputHeight(), Bitmap.Config.ARGB_8888);
        bitmap.setHasAlpha(false);
        bitmap.setDensity(Bitmap.DENSITY_NONE);
        return bitmap;
    }

    private void renderRgb(ZoomViewport viewport, boolean color) throws IOException {
        if (plane == null) plane = new byte[width * height];
        if (!color) {
            for (int i = 0, j = 0; i < plane.length; i++, j += 3) {
                plane[i] = (byte) ((77 * (pixels[j] & 255) + 150 * (pixels[j + 1] & 255)
                        + 29 * (pixels[j + 2] & 255) + 128) >> 8);
            }
            resampler.render(ByteBuffer.wrap(plane), viewport, IntBuffer.wrap(output), gamma.lut());
            return;
        }
        if (planeOutput == null || planeOutput.length != output.length) planeOutput = new int[output.length];
        java.util.Arrays.fill(output, 0xff000000);
        for (int channel = 0; channel < 3; channel++) {
            SavedFrames.interrupted();
            for (int i = 0, j = channel; i < plane.length; i++, j += 3) plane[i] = pixels[j];
            resampler.render(ByteBuffer.wrap(plane), viewport, IntBuffer.wrap(planeOutput), gamma.lut());
            int shift = (2 - channel) * 8;
            for (int i = 0; i < output.length; i++) output[i] |= (planeOutput[i] & 255) << shift;
        }
    }
}
