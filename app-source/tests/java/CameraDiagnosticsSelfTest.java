package com.jun1wata.astrocameravr;

public final class CameraDiagnosticsSelfTest {
    public static void main(String[] args) {
        var runtime = UsbCameraProfiles.connectProfile(0x1618, 0x0175);
        assert runtime.policy().identify() && runtime.policy().initialize() && runtime.policy().live();
        assert runtime.policy().usbInfo() && runtime.policy().ramTransfer() && !runtime.policy().attach();
        assert UsbCameraProfiles.connectProfile(0x1618, 0x0174) == runtime;
        assert UsbCameraProfiles.observedProfile(0x1618, 0x0174) == runtime;
        assert UsbCameraProfiles.connectProfile(0x1618, 0x0921) == null;
        assert UsbCameraProfiles.observedProfile(0x1618, 0x0921) != null;
        assert UsbCameraProfiles.connectProfile(0x19b4, 0x0678) == null;

        var trace = new CameraDiagnostics();
        trace.reset(100);
        trace.add("usb", "ok", 0L, 101, 1, "");
        trace.add("registered", "blocked", null, 102, 0, "runtime-only");
        for (int i = 0; i < 128; i++) trace.add("notice", "observed", null, 110 + i, 0, "");
        assert trace.snapshot().size() == 128 && trace.dropped() == 2;
        assert trace.firstFailure().elapsedMs() == 2 && trace.firstFailure().result() == null;
        assert trace.lastSuccess().stage().equals("usb");
        trace.reset(250);
        assert trace.snapshot().isEmpty() && trace.firstFailure() == null && trace.lastSuccess() == null;
        System.out.println("Camera diagnostics and staged USB access PASS");
    }
}
