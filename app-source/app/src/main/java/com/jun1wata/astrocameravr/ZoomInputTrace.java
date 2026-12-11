package com.jun1wata.astrocameravr;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.HashSet;
import java.util.Set;

final class ZoomInputTrace {
    private static final long SAMPLE_INTERVAL_MS = 100;
    private final Stage3Log log;
    private long lastMotionSample = -SAMPLE_INTERVAL_MS;
    private long lastKeyRepeat = -SAMPLE_INTERVAL_MS;
    private long lastAxisSample = -SAMPLE_INTERVAL_MS;
    private int lastAxisDirection;
    private final Set<Long> reportedRanges = new HashSet<>();

    ZoomInputTrace(Stage3Log log) {
        this.log = log;
    }

    void motion(String route, MotionEvent event) {
        int action = event.getActionMasked();
        long at = event.getEventTime();
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_HOVER_MOVE
                || action == MotionEvent.ACTION_SCROLL) {
            if (at - lastMotionSample < SAMPLE_INTERVAL_MS) return;
            lastMotionSample = at;
        }
        boolean pointer = event.isFromSource(InputDevice.SOURCE_CLASS_POINTER);
        log.addAsync("ZOOM_INPUT type=motion route=" + route + " action=" + MotionEvent.actionToString(event.getAction())
                + " source=" + hex(event.getSource()) + " deviceId=" + event.getDeviceId()
                + " buttonState=" + hex(event.getButtonState()) + " actionButton=" + hex(event.getActionButton())
                + " keyCode=NA x=" + event.getX() + " y=" + event.getY()
                + " coords=" + (pointer ? "window" : "source") + " eventTimeMs=" + at
                + " downTimeMs=" + event.getDownTime() + deviceName(event.getDevice()));
    }

    void key(KeyEvent event) {
        long at = event.getEventTime();
        if (event.getRepeatCount() > 0 && event.getAction() == KeyEvent.ACTION_DOWN) {
            if (at - lastKeyRepeat < SAMPLE_INTERVAL_MS) return;
            lastKeyRepeat = at;
        }
        log.addAsync("ZOOM_INPUT type=key action=" + event.getAction()
                + " source=" + hex(event.getSource()) + " deviceId=" + event.getDeviceId()
                + " buttonState=NA actionButton=NA keyCode=" + event.getKeyCode()
                + " keyName=" + KeyEvent.keyCodeToString(event.getKeyCode()) + " x=NA y=NA eventTimeMs=" + at
                + " downTimeMs=" + event.getDownTime() + " repeat=" + event.getRepeatCount()
                + deviceName(event.getDevice()));
        reportRanges(event.getDevice(), event.getDeviceId(), event.getSource());
        log.addAsync("ZOOM_AXIS type=key action=" + event.getAction() + " source=" + hex(event.getSource())
                + " deviceId=" + event.getDeviceId() + deviceName(event.getDevice())
                + " keyCode=" + event.getKeyCode() + " eventTimeMs=" + at
                + " direction=NA AXIS_VSCROLL=NA AXIS_HSCROLL=NA AXIS_X=NA AXIS_Y=NA AXIS_SCROLL=NA"
                + " AXIS_HAT_X=NA AXIS_HAT_Y=NA");
    }

    void axes(MotionEvent event, boolean consumed) {
        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_SCROLL && action != MotionEvent.ACTION_MOVE) return;
        float vertical = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
        float horizontal = event.getAxisValue(MotionEvent.AXIS_HSCROLL);
        float scroll = event.getAxisValue(MotionEvent.AXIS_SCROLL);
        float y = event.getAxisValue(MotionEvent.AXIS_Y);
        float amount = action == MotionEvent.ACTION_SCROLL ? ZoomViewport.verticalScroll(vertical, horizontal, scroll) : y;
        int direction = amount > 0 ? 1 : amount < 0 ? -1 : 0;
        long at = event.getEventTime();
        if (action == MotionEvent.ACTION_MOVE && direction == lastAxisDirection
                && at - lastAxisSample < SAMPLE_INTERVAL_MS) return;
        lastAxisDirection = direction;
        lastAxisSample = at;
        reportRanges(event.getDevice(), event.getDeviceId(), event.getSource());
        log.addAsync("ZOOM_AXIS type=motion action=" + MotionEvent.actionToString(event.getAction())
                + " source=" + hex(event.getSource()) + " deviceId=" + event.getDeviceId() + deviceName(event.getDevice())
                + " keyCode=NA eventTimeMs=" + at + " direction=" + direction + " handledByZoom=" + consumed
                + " AXIS_VSCROLL=" + vertical + " AXIS_HSCROLL=" + horizontal + " AXIS_SCROLL=" + scroll
                + " AXIS_X=" + event.getAxisValue(MotionEvent.AXIS_X) + " AXIS_Y=" + y
                + " AXIS_HAT_X=" + event.getAxisValue(MotionEvent.AXIS_HAT_X)
                + " AXIS_HAT_Y=" + event.getAxisValue(MotionEvent.AXIS_HAT_Y));
    }

    private void reportRanges(InputDevice device, int id, int source) {
        long key = ((long) id << 32) | Integer.toUnsignedLong(source);
        if (!reportedRanges.add(key)) return;
        StringBuilder text = new StringBuilder("ZOOM_MOTION_RANGE source=").append(hex(source))
                .append(" deviceId=").append(id).append(deviceName(device));
        if (device == null || device.getMotionRanges().isEmpty()) {
            text.append(" ranges=none");
        } else {
            for (InputDevice.MotionRange range : device.getMotionRanges()) {
                text.append(' ').append(MotionEvent.axisToString(range.getAxis()))
                        .append("[source=").append(hex(range.getSource())).append(" min=").append(range.getMin())
                        .append(" max=").append(range.getMax()).append(" flat=").append(range.getFlat())
                        .append(" fuzz=").append(range.getFuzz()).append(" resolution=").append(range.getResolution()).append(']');
            }
        }
        log.addAsync(text.toString());
    }

    void center(MotionEvent event, ZoomPress.Route route, ZoomPress.Decision decision, String reason,
                float x, float y, ZoomCenter.Picture picture, ZoomCenter.RawPoint raw,
                long revision, long markerUpdatedNs, long trial) {
        String name = switch (decision) {
            case ACCEPT -> "ZOOM_CENTER_ACCEPT";
            case REJECT -> "ZOOM_CENTER_REJECT";
            case DUPLICATE, DUPLICATE_OUTSIDE -> "ZOOM_CENTER_DUPLICATE";
        };
        log.addAsync(name + " route=" + route + " action=" + MotionEvent.actionToString(event.getAction())
                + " source=" + hex(event.getSource()) + " deviceId=" + event.getDeviceId()
                + " buttonState=" + hex(event.getButtonState()) + " actionButton=" + hex(event.getActionButton())
                + " eventTimeMs=" + event.getEventTime() + " downTimeMs=" + event.getDownTime()
                + " windowX=" + event.getX() + " windowY=" + event.getY() + " viewX=" + x + " viewY=" + y
                + " imageRect=" + (picture == null ? "none"
                        : picture.left() + "," + picture.top() + "," + picture.right() + "," + picture.bottom())
                + " sourceRect=" + (picture == null ? "none" : picture.viewport().sourceRect())
                + " rawX=" + (raw == null ? "NA" : raw.x()) + " rawY=" + (raw == null ? "NA" : raw.y())
                + " scale=" + (picture == null ? "NA" : picture.viewport().scale()) + " reason=" + reason
                + " centerRevision=" + revision + " markerUpdatedNs=" + markerUpdatedNs + " trial=" + trial);
    }

    static String hex(int value) { return "0x" + Integer.toHexString(value); }

    private static String deviceName(InputDevice device) {
        return device == null ? "" : " deviceName=\"" + device.getName().replace('\n', ' ').replace('\r', ' ') + "\"";
    }
}
