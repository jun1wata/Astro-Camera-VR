package com.jun1wata.astrocameravr;

import android.hardware.usb.UsbDevice;
import android.os.SystemClock;
import android.util.Log;

final class UsbTrace {
    static final boolean ENABLED = true;
    private static final String TAG = "QHYUsbTrace";
    private final String role;

    UsbTrace(String role) {
        this.role = role;
    }

    static boolean isTarget(UsbDevice device) {
        return CaptureService.usbRole(device) != null;
    }

    void event(String event, UsbDevice device, String details) {
        if (!ENABLED) return;
        long now = SystemClock.elapsedRealtimeNanos();
        String identity = device == null ? "" : " vid=" + Integer.toHexString(device.getVendorId())
                + " usbPid=" + Integer.toHexString(0x10000 | device.getProductId()).substring(1)
                + " node=" + device.getDeviceName() + " androidDeviceId=" + device.getDeviceId();
        Log.i(TAG, "monoNs=" + now + " role=" + role + " event=" + event + identity + " " + details);
    }

    void linkSpeed(UsbDevice device, int fd, int result) {
        // Values from linux/usb/ch9.h, not the libusb speed enum.
        String speed = switch (result) {
            case 1 -> "low";
            case 2 -> "full";
            case 3 -> "high";
            case 4 -> "wireless";
            case 5 -> "super";
            case 6 -> "super_plus";
            default -> "unknown";
        };
        event("LINK_SPEED", device, "source=USBDEVFS_GET_SPEED fd=" + fd + " speed=" + speed
                + " raw=" + result + " errno=" + (result < 0 ? -result : 0));
    }
}
