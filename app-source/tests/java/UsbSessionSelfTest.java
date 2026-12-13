package com.jun1wata.astrocameravr;

import java.util.List;

public final class UsbSessionSelfTest {
    public static void main(String[] args) {
        UsbSession.Device boot = new UsbSession.Device(0x1618, 0x0585, 1004, "/dev/bus/usb/001/004");
        UsbSession.Device runtime = new UsbSession.Device(0x1618, 0x0586, 2003, "/dev/bus/usb/002/003");
        UsbSession.Device other = new UsbSession.Device(0x1618, 0x0586, 2004, "/dev/bus/usb/002/004");
        UsbSession.Device unknown = new UsbSession.Device(0x1618, 0x0677, 1004, boot.path());
        assert boot.profile() == runtime.profile() && unknown.profile() == null;
        assert UsbCameraProfiles.connectProfile(0x1111, 0x0586) == null;
        assert boot.profile().acceptsModel("QHY5III585C") && boot.profile().acceptsModel("QHY5III585M");
        assert !boot.profile().acceptsModel("QHY5III678M");
        assert !boot.profile().acceptsModel(null) && !BayerDetection.knownModel("QHY5III585M");
        assert boot.profile().initialTraffic() == 0 && boot.profile().hardwareVerified();
        assert UsbSession.choice(List.of()) == UsbSession.Choice.NONE;
        assert UsbSession.choice(List.of(runtime)) == UsbSession.Choice.UNIQUE;
        assert UsbSession.choice(List.of(other, runtime)) == UsbSession.Choice.AMBIGUOUS;
        assert UsbSession.choice(List.of(runtime, other)) == UsbSession.Choice.AMBIGUOUS;

        UsbSession session = new UsbSession(151, boot);
        assert session.selects(151, boot) && !session.selects(150, boot);
        assert !session.bootExited(150, 100);
        assert !session.selectRuntime(151, runtime, false, 100);
        assert session.bootExited(151, 100) && session.waiting();
        assert !session.bootExited(151, 150) && !session.selects(151, boot);
        assert !session.selectRuntime(150, runtime, false, 120);
        var trial = new UsbSession.Device(0x1618, 0x0679, 4503, "/dev/bus/usb/004/003");
        var trialBoot = new UsbSession.Device(0x1618, 0x0678, 4502, "/dev/bus/usb/004/002");
        assert trialBoot.profile() == trial.profile() && trial.profile() != null;
        assert !trial.profile().hardwareVerified() && trial.profile().acceptsModel("QHY5III678M");
        assert trial.profile().acceptsModel("QHY5III678C") && trial.profile().initialTraffic() == null;
        assert !trial.profile().acceptsModel("QHY5III462M") && !trial.profile().policy().attach();
        UsbSession experimental = new UsbSession(156, trialBoot);
        assert experimental.bootExited(156, 200);
        assert !experimental.selectRuntime(156, runtime, false, 210);
        assert experimental.selectRuntime(156, trial, false, 210);
        for (var profile : UsbCameraProfiles.PROFILES) {
            if (!profile.family().startsWith("QHY5III") || profile.hardwareVerified()) continue;
            assert profile.policy().ramTransfer() && profile.policy().live();
            assert !profile.policy().normal() && !profile.policy().attach();
            assert profile.raw16LeModels().isEmpty();
            assert UsbCameraProfiles.connectProfile(profile.vid(), profile.bootPid()) == profile;
        }
        assert !session.selectRuntime(151, trial, false, 120);
        assert !session.selectRuntime(151, boot, false, 120);
        assert !session.selectRuntime(151, runtime, true, 120);
        assert session.selectRuntime(151, runtime, false, 150) && !session.waiting();
        assert !session.selectRuntime(151, runtime, false, 155); // duplicate event
        assert session.selects(151, runtime) && !session.selects(151, other);
        assert session.isOriginalBoot(boot);
        UsbSession shared = new UsbSession(153, boot, List.of(other));
        assert shared.bootExited(153, 100);
        assert !shared.isNewRuntime(other) && shared.isNewRuntime(runtime);
        assert !shared.selectRuntime(153, other, false, 110);
        assert shared.selectRuntime(153, runtime, false, 120);

        UsbSession timeout = new UsbSession(152, boot);
        assert timeout.bootExited(152, 300) && !timeout.expired(10299) && timeout.expired(10300);
        assert !timeout.selectRuntime(152, runtime, false, 10300);
        assert UsbSession.POLL_MS == 200;
        var bootAddress = new UsbSession.Address(0x1618, 0x0585);
        var runtimeAddress = new UsbSession.Address(0x1618, 0x0586);
        assert new UsbSession.BootRoute(bootAddress, List.of(runtimeAddress), true).terminalMatches(runtime);
        assert !new UsbSession.BootRoute(bootAddress, List.of(runtimeAddress), false).automated();
        assert !new UsbSession.BootRoute(bootAddress, List.of(bootAddress), true).automated();
        assert !new UsbSession.BootRoute(bootAddress, List.of(runtimeAddress, bootAddress), true).automated();
        assert !new UsbSession.BootRoute(bootAddress, List.of(new UsbSession.Address(0x19b4, 0x0586)), true).automated();
        var role = UsbCameraProfiles.Role.RUNTIME;
        assert UsbSession.mayOpen(151, role, runtime, runtime, true, true);
        assert !UsbSession.mayOpen(151, role, runtime, boot, true, true);
        assert !UsbSession.mayOpen(151, role, runtime, other, true, true);
        assert !UsbSession.mayOpen(151, role, boot, boot, true, true);
        assert !UsbSession.mayOpen(151, role, runtime, runtime, true, false); // existing FD
        assert !UsbSession.mayOpen(151, role, runtime, runtime, false, true); // fresh permission required
        assert !UsbSession.mayOpen(0, role, runtime, runtime, true, true);
        assert UsbSession.mayOpen(155, role, trial, trial, true, true);
        assert !UsbSession.mayOpen(155, role, trialBoot, trialBoot, true, true);
        System.out.println("UsbSessionSelfTest PASS: profile, identity, ambiguity, generation, re-enumeration, hard FD gate");
    }
}

