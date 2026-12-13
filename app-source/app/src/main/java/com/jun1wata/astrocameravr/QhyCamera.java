package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;

/** Native contract for the sole SDK worker in each USB service process. */
final class QhyCamera implements CameraCapabilities.Probe {
    static final int AMBIGUOUS_CAMERA = 0xa5100005;
    static final int UNSUPPORTED_MODEL = 0xa5100006;
    static {
        System.loadLibrary("qhycamera");
    }

    native int initSdk();
    native int attachUsb(int vid, int pid, int fd);
    native int listCameraIds(String[] ids);
    native int openCamera(String id);
    native int identify(String[] idAndModel);
    native int prepareCapture(boolean trial);
    @Override public native int readFirmware(int[] output);
    @Override public native double readControl(int id);
    native int configure(boolean centerRoi, boolean hdRoi, boolean color, int width, int height,
                         int[] rectangle, double[] limits);
    native int changeRoi(int x, int y, int width, int height, int[] readback);
    native int setCaptureBits(int bits);
    native ByteBuffer allocateStillBuffer(int length);
    native void releaseStillBuffer();
    @Override public native int getArea(boolean overscan, int[] rectangle);
    @Override public native int getCurrentRoi(int[] rectangle);
    @Override public native int getSdkVersion(int[] version);
    @Override public native long getCameraType();
    @Override public native int getChipInfo(double[] physical, int[] dimensions);
    @Override public native int readModeValue(boolean count, int[] output);
    @Override public native int readModeName(int mode, String[] output);
    @Override public native int readModeResolution(int mode, int[] output);
    @Override public native int controlAvailable(int id);
    @Override public native int controlRange(int id, double[] output);
    @Override public native long getMemoryRequirement();
    native int applyParameters(double exposureUs, double gain, double offset);
    native int setLiveControl(boolean exposure, double value);
    native int setLiveOffset(double value);
    native double getLiveControl(boolean exposure);
    native int checkFd(int fd);
    native int usbLinkSpeed(int fd);
    native double getTraffic();
    native int setTraffic(int value);
    native long getMemoryLength();
    native int beginLive();
    native int getLiveFrame(ByteBuffer buffer, int[] metadata);
    native int stopLive();
    native int closeCamera();
    native int releaseSdk();
}
