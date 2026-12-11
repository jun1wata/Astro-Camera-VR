package com.jun1wata.astrocameravr;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

@SuppressLint("ViewConstructor") // The preview supplies its render callback in code.
final class SavedImageView extends View {
    private final Runnable refresh;
    private final Paint paint = new Paint(), crosshair = new Paint();
    private final Rect rect = new Rect();
    private final int[] origin = new int[2];
    private ZoomPress press = new ZoomPress();
    private ZoomViewport drawn;
    private Bitmap bitmap;
    private int sourceW, sourceH, x, y;
    private double scale = ZoomViewport.MIN_SCALE;
    private float pendingX, pendingY;
    private boolean pointed;

    SavedImageView(Context context, Runnable refresh) {
        super(context);
        this.refresh = refresh;
        setBackgroundColor(Color.BLACK);
        setContentDescription(AppText.get(R.string.saved_image));
        paint.setFilterBitmap(false);
        crosshair.setColor(0xff65deff);
        crosshair.setStrokeWidth(2);
    }

    void start(int width, int height) {
        clear();
        sourceW = width;
        sourceH = height;
        x = width / 2;
        y = height / 2;
    }

    ZoomViewport viewport() {
        if (sourceW <= 0 || getWidth() <= 0 || getHeight() <= 0) return null;
        var output = PreviewLayout.fit(Math.max(1, sourceW / 2), Math.max(1, sourceH / 2), getWidth(), getHeight());
        return ZoomViewport.centered(scale, x, y, sourceW, sourceH, output.width(), output.height());
    }

    void show(Bitmap next, ZoomViewport viewport) {
        bitmap = next;
        drawn = viewport;
        pointed = false;
        invalidate();
    }

    void clear() {
        // Let Android release any already-drawn bitmap after its render thread is done.
        bitmap = null;
        drawn = null;
        sourceW = sourceH = 0;
        scale = ZoomViewport.MIN_SCALE;
        pointed = false;
        press = new ZoomPress();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        if (sourceW != 0) refresh.run();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (bitmap == null) return;
        var fit = RoiChoices.fit(sourceW, sourceH, getWidth(), getHeight());
        int left = (getWidth() - fit.width()) / 2, top = (getHeight() - fit.height()) / 2;
        rect.set(left, top, left + fit.width(), top + fit.height());
        canvas.drawBitmap(bitmap, null, rect, paint);
        float mx = pointed ? pendingX : (float) (rect.left + drawn.outputX(x) * rect.width() / drawn.outputWidth());
        float my = pointed ? pendingY : (float) (rect.top + drawn.outputY(y) * rect.height() / drawn.outputHeight());
        int before = canvas.save();
        canvas.clipRect(rect);
        canvas.drawLine(mx - 8, my, mx + 8, my, crosshair);
        canvas.drawLine(mx, my - 8, mx, my + 8, crosshair);
        canvas.restoreToCount(before);
    }

    boolean handle(MotionEvent event, ZoomPress.Route route) {
        if (!isShown() || drawn == null || !event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return false;
        int action = event.getActionMasked();
        getLocationInWindow(origin);
        float localX = ZoomCenter.viewCoordinate(event.getX(), origin[0]);
        float localY = ZoomCenter.viewCoordinate(event.getY(), origin[1]);
        var picture = new ZoomCenter.Picture(rect.left, rect.top, rect.right, rect.bottom, drawn);
        var point = picture.pick(localX, localY);
        if (action == MotionEvent.ACTION_SCROLL && point != null) {
            float amount = ZoomViewport.verticalScroll(event.getAxisValue(MotionEvent.AXIS_VSCROLL),
                    event.getAxisValue(MotionEvent.AXIS_HSCROLL), event.getAxisValue(MotionEvent.AXIS_SCROLL));
            if (amount == 0) return false;
            double next = ZoomViewport.scaleAfterScroll(scale, amount);
            if (next != scale) {
                scale = next;
                refresh.run();
            }
            return true;
        }
        boolean touch = route == ZoomPress.Route.TOUCH;
        boolean starts = touch ? action == MotionEvent.ACTION_DOWN : action == MotionEvent.ACTION_BUTTON_PRESS;
        int device = event.getDeviceId();
        long down = event.getDownTime(), at = event.getEventTime();
        if (!starts) {
            boolean ends = touch ? action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                    : action == MotionEvent.ACTION_BUTTON_RELEASE && event.getActionButton() == MotionEvent.BUTTON_PRIMARY;
            boolean continues = touch && (action == MotionEvent.ACTION_MOVE
                    || action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP);
            return (ends || continues) && press.continuation(route, device, down, at, ends);
        }
        int buttons = event.getButtonState();
        boolean primary = touch ? buttons == 0 || (buttons & MotionEvent.BUTTON_PRIMARY) != 0
                : event.getActionButton() == MotionEvent.BUTTON_PRIMARY;
        if (!primary) return false;
        var decision = press.start(route, device, down, at, point != null);
        if (decision == ZoomPress.Decision.ACCEPT) {
            x = point.x();
            y = point.y();
            pendingX = localX;
            pendingY = localY;
            pointed = true;
            invalidate();
            refresh.run();
        }
        return decision.consumed;
    }
}
