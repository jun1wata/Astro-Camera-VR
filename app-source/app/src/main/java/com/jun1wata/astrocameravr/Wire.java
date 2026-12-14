package com.jun1wata.astrocameravr;

import android.os.Bundle;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

final class Wire {
    static final int OPEN = 1, START = 2, STOP = 3, ABANDON = 4, DISCONNECT = 5,
            SAVE = 6, ACK = 7, DISPLAY = 8, PREVIEW_SIZE = 10, LIVE_CONTROLS = 11, ZOOM = 12,
            HISTOGRAM_VISIBLE = 13, ROI_CHANGE = 14, SELECT_CAMERA = 15, SET_TRAFFIC = 16, TRIAL_CONSENT = 17, FLAT_DISPLAY = 18, SSD_REMOVE = 19;
    static final int STATE = 20, MEMORY = 21, FRAME = 22, METRICS = 23,
            BOOT_COMPLETE = 24, RETIRING = 25, NOTICE = 26, 
            LIVE_CONTROL_INFO = 28, LIVE_CONTROL_RESULT = 29, ZOOM_ACK = 30, HISTOGRAM = 31,
            ROI_INFO = 32, ROI_SAVING = 33, CAMERA_CHOICES = 34, TRAFFIC_RESULT = 35, DIAGNOSTIC = 36,
            TRIAL_CONSENT_REQUIRED = 37, TRIAL_PASSED = 38, DIAGNOSTIC_VALUES = 39, SSD_REMOVE_RESULT = 40;
    static final int CAPTURE_BITS = 41, CAPTURE_BITS_RESULT = 42;
    static final String GENERATION = "generation";
    static final String FORMAT_GENERATION = "formatGeneration";

    static boolean send(Messenger receiver, int what, Bundle data, Messenger replyTo) {
        if (receiver == null) return false;
        Message message = Message.obtain(null, what);
        message.setData(data);
        message.replyTo = replyTo;
        try {
            receiver.send(message);
            return true;
        } catch (RemoteException e) {
            return false;
        }
    }

    private Wire() {}
}
