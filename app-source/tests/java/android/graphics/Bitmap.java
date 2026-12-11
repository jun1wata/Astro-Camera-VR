package android.graphics;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import javax.imageio.ImageIO;

/** Host stand-in whose PNG output is read back by the save test. */
public final class Bitmap {
    public enum Config { ARGB_8888 }
    public enum CompressFormat { PNG }
    public static final int DENSITY_NONE = 0;

    private final BufferedImage image;

    private Bitmap(int width, int height) {
        image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    }

    public static Bitmap createBitmap(int width, int height, Config config) {
        return new Bitmap(width, height);
    }

    public static Bitmap createBitmap(int[] pixels, int width, int height, Config config) {
        var bitmap = new Bitmap(width, height);
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
        return bitmap;
    }

    public int getPixel(int x, int y) { return image.getRGB(x, y); }
    public void setHasAlpha(boolean hasAlpha) {}
    public void setDensity(int density) {}

    public void setPixels(int[] colors, int offset, int stride, int x, int y, int width, int height) {
        image.setRGB(x, y, width, height, colors, offset, stride);
    }

    public boolean compress(CompressFormat format, int quality, OutputStream output) {
        try {
            return ImageIO.write(image, "png", output);
        } catch (IOException e) {
            return false;
        }
    }

    public void recycle() { image.flush(); }
}
