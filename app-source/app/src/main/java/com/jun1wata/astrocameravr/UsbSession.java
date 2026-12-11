package com.jun1wata.astrocameravr;

import java.util.List;

/** One explicitly selected Android USB connection generation. */
final class UsbSession {
    static final long WAIT_MS = 10_000;
    static final long POLL_MS = 200;

    record Device(int vid, int pid, int deviceId, String path) {
        UsbCameraProfiles.Profile profile() { return UsbCameraProfiles.connectProfile(vid, pid); }
    }

    enum Phase { BOOT, WAIT_RUNTIME, RUNTIME }
    enum Choice { NONE, UNIQUE, AMBIGUOUS }
    record Address(int vid, int pid) {
        boolean matches(Device device) { return device != null && device.vid() == vid && device.pid() == pid; }
    }
    record BootRoute(Address source, List<Address> transitions, boolean authorized) {
        BootRoute { transitions = List.copyOf(transitions); }
        boolean automated() {
            return authorized && transitions.size() == 1
                    && source.vid() == transitions.get(0).vid() && !source.equals(transitions.get(0));
        }
        boolean terminalMatches(Device device) { return automated() && transitions.get(0).matches(device); }
    }

    private final long generation;
    private final Device boot;
    private final List<Device> priorRuntime;
    private final UsbCameraProfiles.Profile profile;
    private final BootRoute bootRoute;
    private Device selected;
    private Phase phase;
    private long deadline;

    UsbSession(long generation, Device selected) {
        this(generation, selected, List.of());
    }

    UsbSession(long generation, Device selected, List<Device> priorRuntime) {
        if (generation <= 0 || selected.profile() == null) throw new IllegalArgumentException("USB session");
        this.generation = generation;
        this.profile = selected.profile();
        bootRoute = new BootRoute(new Address(profile.vid(), profile.bootPid()),
                List.of(new Address(profile.vid(), profile.runtimePid())), profile.policy().ramTransfer());
        this.selected = selected;
        phase = profile.role(selected.vid(), selected.pid()) == UsbCameraProfiles.Role.BOOT
                ? Phase.BOOT : Phase.RUNTIME;
        boot = phase == Phase.BOOT ? selected : null;
        this.priorRuntime = List.copyOf(priorRuntime);
    }

    static Choice choice(List<?> candidates) {
        return candidates.isEmpty() ? Choice.NONE : candidates.size() == 1 ? Choice.UNIQUE : Choice.AMBIGUOUS;
    }

    long generation() { return generation; }
    UsbCameraProfiles.Profile profile() { return profile; }
    boolean waiting() { return phase == Phase.WAIT_RUNTIME; }
    boolean expired(long now) { return waiting() && now >= deadline; }
    long runtimeWaitElapsed(long now) { return waiting() ? Math.max(0, now - deadline + WAIT_MS) : 0; }
    boolean isOriginalBoot(Device candidate) { return boot != null && boot.equals(candidate); }
    boolean isNewRuntime(Device candidate) {
        return bootRoute.terminalMatches(candidate) && candidate.profile() == profile
                && profile.role(candidate.vid(), candidate.pid()) == UsbCameraProfiles.Role.RUNTIME
                && !priorRuntime.contains(candidate) && !isOriginalBoot(candidate);
    }

    boolean selects(long requestedGeneration, Device candidate) {
        return generation == requestedGeneration && selected != null && selected.equals(candidate);
    }

    boolean bootExited(long requestedGeneration, long now) {
        if (generation != requestedGeneration || phase != Phase.BOOT || !bootRoute.automated()) return false;
        phase = Phase.WAIT_RUNTIME;
        selected = null;
        deadline = now + WAIT_MS;
        return true;
    }

    boolean selectRuntime(long requestedGeneration, Device candidate, boolean bootStillPresent, long now) {
        if (generation != requestedGeneration || !waiting() || expired(now) || bootStillPresent
                || !isNewRuntime(candidate)) return false;
        phase = Phase.RUNTIME;
        selected = candidate;
        return true;
    }

    static boolean mayOpen(long generation, UsbCameraProfiles.Role requiredRole, Device requested,
                           Device current, boolean permitted, boolean connectionUnused) {
        if (generation <= 0 || !connectionUnused || !permitted || requested == null
                || !requested.equals(current)) return false;
        UsbCameraProfiles.Profile profile = requested.profile();
        return profile != null && profile.role(requested.vid(), requested.pid()) == requiredRole;
    }
}

