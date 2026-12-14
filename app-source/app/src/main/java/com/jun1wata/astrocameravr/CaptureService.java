package com.jun1wata.astrocameravr;

import static com.jun1wata.astrocameravr.Wire.*;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.SharedMemory;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.util.AtomicFile;
import android.util.Log;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.time.Instant;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;
import java.util.zip.CRC32;

public class CaptureService extends Service {
    private static final int RETRY_MS = 5;
    private static final long SHUTDOWN_LIMIT_MS = 12_000;

    private Handler worker;
    private Messenger inbound;
    private Stage3Log log;
    private UsbTrace trace;
    private UsbManager usb;
    private volatile UsbDevice device;
    private volatile boolean detached;
    private volatile boolean disconnectRequested;
    private volatile boolean userStopRequested;
    private volatile long generation;

    // Accessed only on worker. The vendor's own I/O threads are separate.
    private Messenger client;
    private QhyCamera camera;
    private UsbCameraProfiles.Profile profile;
    private CameraCapabilities capabilities;
    private List<RoiChoices.Option> roiOptions = List.of();
    private FrameFormat configuredFormat;
    private UsbDeviceConnection connection;
    private int fd = -1;
    private boolean initialized, opened, live, retiring, stalled;
    private boolean disconnecting, writerActive, raw16Available, stillLive;
    private CaptureMemoryBudget.Decision memoryBudget;
    private long diagnosticPssBytes;
    private String[] pendingTrialIdentity;
    private boolean trialCamera, trialPassed;
    private long initialTrialDeadline;
    private String terminalAfterWrite;
    private String liveCause;
    private long liveInterruptedAt;
    private double liveGain, liveOffset;
    private Bundle stillResume;
    private ByteBuffer stillBuffer;
    private FrameFormat stillFormat;
    private boolean stillAcceptedFrame;
    private long stillStarted, stillDeadline, stillTrial;
    private final int[] stillMetadata = new int[4];
    private final Runnable stillPoll = this::readStill;
    private int w, h, channels;
    private boolean roi, color;
    private boolean zoomMode;
    private double traffic = Double.NaN;
    private int savedTraffic = TrafficSetting.DEFAULT;
    private int trafficTarget = TrafficSetting.UNAVAILABLE;
    private int[] trafficChoices = new int[0];
    private boolean trafficReady = true;
    private TrafficChange trafficChange;
    private long trafficMetricsToken;
    private final double[] ranges = new double[6];
    private long trial, started, lastSuccess, successes, failures, consecutive, badFormat, stallAfter;
    private int lastError;
    private long lastSample, lastCpu, lastOk, lastFailures, lastPixelLog, lastMemory, lastFailureLog;
    private long lastFormatLog;
    private SdkControlRange exposureRange, gainRange, offsetRange;
    private double liveExposureUs;
    private long exposureGraceUntil;
    private PreviewGamma previewGamma;
    private CRC32 gammaCrc;
    private boolean verifyGamma;
    private double displayFps;
    private String memoryLine = "";
    private int bufferSize;
    private ByteBuffer buffer;
    private int previousSize;
    private final int[] metadata = new int[4];
    private SharedMemory shared;
    private ByteBuffer mapped;
    private IntBuffer preview;
    private PreviewCrop crop;
    private PreviewLayout previewLayout;
    private final PreviewLease previewLease = new PreviewLease();
    private int pendingViewWidth, pendingViewHeight;
    private Bundle pendingRoiStart;
    private long pendingRoiMapping;
    private final Runnable roiStartTimeout = () -> failRoiStart("preview_ack_timeout");
    private ByteBuffer latestRaw;
    private ZoomResampler zoomResampler;
    private DebayerPreview debayerPreview;
    private BayerDetection detectedBayer;
    private int[] colorLut;
    private PreviewDisplayMode appliedDisplayMode = PreviewDisplayMode.MONO;
    private long lastDebayerLogMs;
    private ZoomViewport zoomViewport;
    private int zoomX, zoomY;
    private double zoomScale = ZoomViewport.MIN_SCALE;
    private long zoomRevision;
    private long appliedCenterRevision;
    private boolean zoomDirty;
    private int frameToken;
    private boolean firstFrameAttempt;
    private final Runnable poll = this::getFrame;
    private final Runnable sample = this::sample;
    private boolean saveRequested;
    private RgbHistogram histogram;
    private boolean histogramVisible;
    private int histogramEpoch;
    private final AtomicBoolean saving = new AtomicBoolean();
    private Handler serviceMain;
    private boolean shutdownArmed;
    private volatile boolean finishLocalWrite;
    private String[] pendingCameraIds;
    private final LiveTiming liveTiming = new LiveTiming();
    private final DiagnosticSettings diagnosticSettings = new DiagnosticSettings();
    private final DiagnosticFrameStats liveFrameStats = new DiagnosticFrameStats();
    private final DiagnosticFrameStats stillFrameStats = new DiagnosticFrameStats();
    private static final String PARAM_BATCH = "SetQHYCCDParam(EXPOSURE/GAIN/OFFSET)";
    private long lastWorkerCpuNs;

    protected boolean bootOnly() { return false; }

    private record TrafficWrite(Integer sdkRet, boolean accepted, String reason) {}

    private static final class TrafficChange {
        final int requested;
        final long token, started = SystemClock.elapsedRealtime();
        final double before;
        final String method;
        long stopMs, beginMs, stoppedAt, resumedAt;
        boolean readbackMismatch;
        TrafficWrite write;

        TrafficChange(int requested, long token, double before, boolean live) {
            this.requested = requested;
            this.token = token;
            this.before = before;
            method = live ? "B" : "STOPPED";
        }
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            UsbDevice removed = usbExtra(intent);
            UsbDevice active = device;
            if (!bootOnly() && matches(active, removed)) {
                detached = true;
                armShutdownDeadline();
                worker.post(() -> abandon("USB physical detach"));
            }
            if (UsbTrace.ENABLED && UsbTrace.isTarget(removed)) {
                trace.event("USB_DETACH", removed, "source=service_broadcast");
            }
        }
    };

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override public void onCreate() {
        super.onCreate();
        log = new Stage3Log(this, bootOnly() ? "boot" : "camera");
        if (UsbTrace.ENABLED) {
            trace = new UsbTrace(bootOnly() ? "boot" : "camera");
            trace.event("SERVICE_CREATE", null, "processPid=" + Process.myPid());
        }
        usb = getSystemService(UsbManager.class);
        HandlerThread thread = new HandlerThread("QHY-Stage3-SDK");
        thread.start();
        worker = new Handler(thread.getLooper());
        serviceMain = new Handler(Looper.getMainLooper());
        inbound = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
        IntentFilter filter = new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver, filter);
    }

    @Override public IBinder onBind(Intent intent) { return inbound.getBinder(); }

    @Override public void onDestroy() {
        unregisterReceiver(receiver);
        if (!bootOnly()) disconnectRequested = true;
        armShutdownDeadline();
        worker.post(() -> {
            if (!retiring) abandon("UI binding closed");
        });
        super.onDestroy();
    }

    private boolean receive(Message m) {
        Bundle data = m.getData();
        Messenger sender = m.replyTo;
        int command = m.what;
        if (generation != 0 && generation == data.getLong(GENERATION)) {
            if (command == STOP && !saving.get()) userStopRequested = true;
            if (command == START) userStopRequested = false;
            if (command == ABANDON) {
                detached = true;
                armShutdownDeadline();
            }
            if (command == DISCONNECT) {
                if (!bootOnly()) disconnectRequested = true;
                armShutdownDeadline();
            }
        }
        worker.post(() -> command(command, data, sender));
        return true;
    }

    private void armShutdownDeadline() {
        if (shutdownArmed) return;
        shutdownArmed = true;
        serviceMain.postDelayed(() -> {
            if (finishLocalWrite) return;
            // A vendor call can block the worker. Let the OS reclaim the isolated process.
            // Do not close the SDK handle or USB FD from this thread.
            android.util.Log.w("AstroCameraVR", "SHUTDOWN_DEADLINE pid=" + Process.myPid()
                    + " generation=" + generation + " detached=" + detached);
            Process.killProcess(Process.myPid());
        }, SHUTDOWN_LIMIT_MS);
    }

    private void command(int command, Bundle data, Messenger sender) {
        if (retiring || (command != OPEN && (generation == 0 || generation != data.getLong(GENERATION)))) return;
        if (!bootOnly() && (disconnectRequested || terminalAfterWrite != null)
                && command != OPEN && command != DISCONNECT && command != ABANDON) return;
        switch (command) {
            case OPEN -> {
                if (client == null && sender != null && data.getLong(GENERATION) > 0) {
                    generation = data.getLong(GENERATION);
                    client = sender;
                    open(data);
                }
            }
            case START -> {
                data.putString("liveCause", data.getBoolean("manualStart") ? "user" : "connect");
                start(data);
            }
            case STOP -> {
                if (!saving.get()) {
                    if (trafficChange != null) finishTrafficChange(false, "user_stop", R.string.traffic_canceled);
                    if ((!live || stop("user")) && !retiring) state(AppText.get(R.string.traffic_stopped), true);
                }
            }
            case SET_TRAFFIC -> changeTraffic(data.getInt("trafficRequested", TrafficSetting.UNAVAILABLE),
                    data.getLong("trafficToken"));
            case ROI_CHANGE -> changeLiveRoi(data);
            case HISTOGRAM_VISIBLE -> {
                if (!bootOnly()) {
                    histogramVisible = data.getBoolean("visible");
                    histogramEpoch = data.getInt("epoch");
                    if (histogram != null) histogram.visibility(histogramVisible, histogramEpoch);
                    log.add("RGB_HISTOGRAM_CONFIG trial=" + trial + " visible=" + histogramVisible
                            + " epoch=" + histogramEpoch);
                }
            }
            case DISCONNECT -> disconnect();
            case ABANDON -> abandon("UI observed USB detach");
            case SELECT_CAMERA -> selectCamera(data.getString("cameraId"));
            case TRIAL_CONSENT -> {
                if (pendingTrialIdentity != null && !detached && present()) {
                    String[] identity = pendingTrialIdentity;
                    pendingTrialIdentity = null;
                    trialCamera = true;
                    initializeCamera(identity);
                }
            }
            case ACK -> {
                long format = data.getLong(FORMAT_GENERATION);
                if (data.getBoolean("roiMemoryReady")) {
                    if (pendingRoiStart != null && PreviewLease.matches(format, pendingRoiMapping)) {
                        Bundle start = pendingRoiStart;
                        clearRoiStart();
                        log.add("ROI_PREVIEW_READY generation=" + generation + " formatGeneration=" + format);
                        begin(start);
                        publishPreviewSize();
                    }
                } else if (previewLease.acknowledge(format, data.getInt("token"))) {
                    if (pendingRoiStart != null && pendingRoiMapping == 0) {
                        applyPendingRoi();
                        return;
                    }
                    publishPreviewSize();
                    renderPendingZoom();
                }
            }
            case DISPLAY -> displayFps = data.getDouble("fps");
            case ZOOM -> {
                applyZoom(data);
            }
            case LIVE_CONTROLS -> {
                applyLiveControls(data);
            }
            case PREVIEW_SIZE -> {
                pendingViewWidth = data.getInt("viewWidth");
                pendingViewHeight = data.getInt("viewHeight");
                publishPreviewSize();
            }
            case SAVE -> requestSave(data);
            case CAPTURE_BITS -> changeCaptureBits(data);
            case FLAT_DISPLAY -> setFlatDisplay(data.getBoolean("enabled"));
            case SSD_REMOVE -> {
                if (closingDriveWriter != null && !closingDriveWriter.writerRunning()) closingDriveWriter = null;
                Bundle result = new Bundle();
                result.putBoolean("ready", !saving.get() && !writerActive && flatStack == null
                        && ser == null && closingDriveWriter == null && !retiring);
                reply(SSD_REMOVE_RESULT, result);
            }
            default -> { }
        }
    }

    private void open(Bundle data) {
        savedTraffic = TrafficSetting.restore(data.getInt("trafficPreference", TrafficSetting.DEFAULT));
        device = parcelDevice(data);
        UsbSession.Device requested = usbKey(device);
        UsbCameraProfiles.Role role = bootOnly() ? UsbCameraProfiles.Role.BOOT : UsbCameraProfiles.Role.RUNTIME;
        var devices = usb.getDeviceList();
        UsbDevice current = device == null ? null : devices.get(device.getDeviceName());
        if (!UsbSession.mayOpen(generation, role, requested, usbKey(current),
                current != null && usb.hasPermission(current), connection == null && fd < 0 && !detached)) {
            if (UsbTrace.ENABLED) trace.event("USB_OPEN_SKIPPED", device, "reason=device_or_permission_expired");
            diagnostic("usb_open_policy", "blocked", null, 0, "role_permission_or_generation");
            retire(AppText.get(R.string.usb_check_failed));
            return;
        }
        profile = requested.profile();
        if (bootOnly() && !profile.hardwareVerified() && !data.getBoolean("trialRamApproved")) {
            diagnostic("trial_ram", "blocked", null, 0, "approval_missing");
            retire(AppText.get(R.string.usb_check_failed));
            return;
        }
        Bundle routeEvidence = new Bundle();
        routeEvidence.putString("usb_profile", profile.family());
        routeEvidence.putString("usb_static_grade", profile.confidence());
        routeEvidence.putInt("usb_slot", profile.usbSlot());
        routeEvidence.putString("usb_role", role.name());
        routeEvidence.putBoolean("usb_permission", true);
        reply(DIAGNOSTIC_VALUES, routeEvidence);
        int vid = requested.vid(), pid = requested.pid();
        log.add(String.format(Locale.ROOT, "USB_CONNECT generation=%d role=%s VID/PID=%04x:%04x profile=%s profileBaselineSdk=%s",
                generation, role, vid, pid, profile.family(), profile.sdkVersion()));
        boolean openStarted = false;
        if (UsbTrace.ENABLED) trace.event("USB_PERMISSION", device, "granted=true source=service_check");
        try {
            camera = new QhyCamera();
            if (UsbTrace.ENABLED) {
                openStarted = true;
                trace.event("USB_OPEN_BEGIN", device, "");
            }
            connection = usb.openDevice(device);
        } catch (RuntimeException | LinkageError e) {
            if (UsbTrace.ENABLED) {
                trace.event(openStarted ? "USB_OPEN_END" : "SDK_LOAD_ERROR", device,
                        "result=exception type=" + e.getClass().getSimpleName());
            }
            log.add("USB/SDK open exception: " + e);
            retire(AppText.get(R.string.usb_open_failed));
            return;
        }
        if (UsbTrace.ENABLED) trace.event("USB_OPEN_END", device,
                "result=" + (connection == null ? "null" : "opened"));
        fd = connection == null ? -1 : connection.getFileDescriptor();
        if (UsbTrace.ENABLED) trace.event("FD_ACQUIRED", device, "fd=" + fd);
        String path = device.getDeviceName();
        String[] components = path.split("/");
        String address = components.length >= 2 ? " bus=" + components[components.length - 2]
                + " deviceAddress=" + components[components.length - 1] : "";
        log.add(String.format(Locale.ROOT, "openDevice %04x:%04x node=%s%s androidDeviceId=%d fd=%d",
                vid, pid, path, address, device.getDeviceId(), fd));
        if (fd < 0 || checkFd() != 0 || !present()) {
            if (UsbTrace.ENABLED) trace.event("LINK_SPEED", device, "speed=unknown reason=fd_or_device_invalid");
            retire(AppText.get(R.string.sdk_usb_invalid));
            return;
        }
        int linkSpeed = camera.usbLinkSpeed(fd);
        if (UsbTrace.ENABLED) trace.linkSpeed(device, fd, linkSpeed);
        diagnostic("usb_link_speed", linkSpeed < 0 ? "unavailable" : "observed", linkSpeed, 0, role.name());
        if (linkSpeed > 0) {
            Bundle measured = new Bundle();
            measured.putInt("usb_speed_code", linkSpeed);
            reply(DIAGNOSTIC_VALUES, measured);
        }
        initialized = call("InitQHYCCDResource", camera::initSdk, "SDK_RESOURCE_INIT") == 0;
        if (initialized) {
            int[] version = new int[4];
            int versionStatus = camera.getSdkVersion(version);
            Bundle info = new Bundle();
            String runtime = versionStatus == 0 ? String.format(Locale.ROOT,
                    "%d.%d.%d.%d", version[0], version[1], version[2], version[3]) : "";
            if (!runtime.isEmpty()) info.putString("sdk_runtime", runtime);
            reply(DIAGNOSTIC_VALUES, info);
            diagnostic("GetQHYCCDSDKVersion", versionStatus == 0 ? "ok" : "failed", versionStatus, 0, "");
            if (!profile.hardwareVerified() && !getString(R.string.qhy_expected_runtime).equals(runtime)) {
                diagnostic("trial_sdk", "blocked", versionStatus, 0, "expected_packaged_runtime:" + runtime);
                releaseHealthy();
                retire(AppText.get(R.string.trial_sdk_mismatch));
                return;
            }
        }
        int result = initialized
                ? call(String.format(Locale.ROOT, "OSXInitQHYCCDAndroidFirmwareArray(vid=%04x pid=%04x)", vid, pid),
                        () -> camera.attachUsb(vid, pid, fd), bootOnly() ? "RAM_FIRMWARE_CALL" : "SDK_REGISTER")
                : -1;
        if (bootOnly()) {
            if (UsbTrace.ENABLED) {
                trace.event("BOOT_WORK_END", device, "sdkRet=" + result + " ramCallInvoked=" + initialized
                        + " finalControlTransfer=unobservable startCommand=unobservable source=vendor_sdk");
            }
            Bundle response = new Bundle();
            response.putInt("ret", result);
            reply(BOOT_COMPLETE, response);
            // Keep the boot descriptor alive until the UI acknowledges completion.
            worker.postDelayed(() -> retire("boot timeout waiting for UI acknowledgment",
                    AppText.get(R.string.usb_runtime_timeout)), 5000);
            return;
        }
        if (!present()) {
            abandon("runtime detached during SDK attach");
            return;
        }
        if (result != 0) {
            releaseHealthy();
            retire(AppText.get(R.string.sdk_registration_failed) + result);
            return;
        }
        String[] ids = new String[256];
        int count = call("ScanQHYCCD / GetQHYCCDId", () -> camera.listCameraIds(ids));
        if (!present() || detached || disconnectRequested) {
            abandon("USB unavailable after SDK enumeration");
            return;
        }
        if (count <= 0 || count > ids.length) {
            releaseHealthy();
            retire(AppText.get(R.string.sdk_scan_failed) + count);
            return;
        }
        pendingCameraIds = Arrays.copyOf(ids, count);
        if (count == 1) {
            selectCamera(ids[0]);
        } else {
            Bundle choices = new Bundle();
            choices.putStringArray("cameraIds", pendingCameraIds);
            if (!reply(CAMERA_CHOICES, choices)) disconnect();
        }
    }

    private void selectCamera(String selectedId) {
        if (pendingCameraIds == null || selectedId == null
                || !Arrays.asList(pendingCameraIds).contains(selectedId)) return;
        pendingCameraIds = null;
        if (detached || !present() || disconnectRequested) {
            abandon("USB unavailable before SDK OPEN");
            return;
        }
        int openResult = call("OpenQHYCCD", () -> camera.openCamera(selectedId), "CAMERA_OPEN");
        opened = openResult == 0;
        if (!opened) {
            releaseHealthy();
            retire(openResult == QhyCamera.AMBIGUOUS_CAMERA
                    ? AppText.get(R.string.sdk_open_ambiguous)
                    : AppText.get(R.string.sdk_open_failed) + openResult);
            return;
        }
        String[] identity = new String[2];
        int verified = call("GetQHYCCDModel", () -> camera.identify(identity));
        boolean baseline = verified == 0 && profile.policy().normal()
                && profile.acceptsModel(identity[1]) && BayerDetection.knownModel(identity[1]);
        diagnostic("model_identity", verified == 0 ? "ok" : "failed", verified, 0,
                verified == 0 ? identity[1] : "");
        log.add("CAMERA_IDENTITY generation=" + generation + " id=" + identity[0]
                + " model=" + identity[1] + " expected=" + profile.sdkModels() + " sdkRet=" + verified);
        if (verified != 0 || !profile.acceptsModel(identity[1]) || !profile.policy().initialize() || !profile.policy().live()) {
            diagnostic("model_policy", "blocked", null, 0, profile.reason());
            releaseHealthy();
            retire(verified == 0
                    ? AppText.get(R.string.sdk_model_unverified) + identity[1]
                    : AppText.get(R.string.sdk_model_unknown) + verified);
            return;
        }
        if (baseline) initializeCamera(identity);
        else {
            pendingTrialIdentity = identity;
            if (!reply(TRIAL_CONSENT_REQUIRED, new Bundle())) disconnect();
        }
    }

    private void initializeCamera(String[] identity) {
        int prepareResult = call("Init and read sensor geometry", () -> camera.prepareCapture(trialCamera), "CAMERA_INIT");
        diagnosticSettings.sdkSetting("read_mode", 0, prepareResult, "SetQHYCCDReadMode", "prepare_batch_result",
                SystemClock.elapsedRealtime());
        if (prepareResult != 0 || !configure(identity)) {
            publishDiagnosticSettings();
            releaseHealthy();
            retire(AppText.get(R.string.roi_configuration_failed));
            return;
        }
        exposureRange = capabilities.exposure().range().value();
        gainRange = capabilities.gain().range().value();
        offsetRange = baselineCamera() ? capabilities.offset().range().value() : null;
        refreshRaw16Availability();
        log.add("RAW16_CAPABILITY model=" + capabilities.model() + " sdk=" + capabilities.sdkVersion()
                + " raw16=" + capabilities.raw16() + " live=" + capabilities.live()
                + " single=" + capabilities.single() + " available=" + raw16Available);
        if (baselineCamera() && raw16Available) restoreLastFlat(identity[0]);
        previewGamma = new PreviewGamma();
        gammaCrc = new CRC32();
        if (hasDetectedBayer() && BayerDetection.knownModel(capabilities.model())) {
            colorLut = new int[FixedRgbPreview.LUT_LENGTH];
            FixedRgbPreview.compose(previewGamma.settings(), colorLut);
        }
        log.add("PREVIEW_GAMMA_LUT gamma=1.0 lutUpdated=true phase=init");
        sendLiveControlInfo();
        buildRoiOptions();
        sendRoiInfo(true);
        log.add("AUTO_LIVE_CONNECT_READY generation=" + generation + " roiCandidates=" + roiOptions.size());
        state(roiOptions.isEmpty() ? AppText.get(R.string.roi_no_valid_option) : identity[1] + AppText.get(R.string.notice_connected), true);
        publishPreviewSize();
    }

    private void publishPreviewSize() {
        if (pendingRoiStart == null) publishPreviewSize(false);
    }

    private void publishPreviewSize(boolean roiChanged) {
        if (!opened || configuredFormat == null || retiring || previewLease.inFlight()
                || pendingViewWidth <= 0 || pendingViewHeight <= 0) return;
        PreviewCrop nextCrop = PreviewCrop.centered(w, h, pendingViewWidth, pendingViewHeight);
        PreviewLayout layout = usesHalfPreview()
                ? PreviewLayout.fit(w / 2, h / 2, pendingViewWidth, pendingViewHeight)
                : new PreviewLayout(pendingViewWidth, pendingViewHeight, nextCrop.width, nextCrop.height);
        pendingViewWidth = pendingViewHeight = 0;
        if (layout == null || layout.bytes() == 0) {
            previewMemoryFailure(AppText.get(R.string.preview_size_invalid));
            return;
        }
        if (!roiChanged && layout.equals(previewLayout)) return;
        if (!roiChanged && previewLayout != null && layout.width() == previewLayout.width() && layout.height() == previewLayout.height()) {
            previewLayout = layout;
            crop = nextCrop;
            if (live && usesHalfPreview()) zoomDirty = true;
            return;
        }

        SharedMemory candidate = null;
        ByteBuffer writable = null;
        try {
            candidate = SharedMemory.create("astro-preview", layout.bytes());
            writable = candidate.mapReadWrite();
            IntBuffer integers = writable.order(ByteOrder.nativeOrder()).asIntBuffer();
            if (!candidate.setProtect(android.system.OsConstants.PROT_READ)) {
                previewMemoryFailure(AppText.get(R.string.preview_ro_failed));
                return;
            }
            Bundle memory = new Bundle();
            memory.putLong(FORMAT_GENERATION, previewLease.nextGeneration());
            memory.putParcelable("memory", candidate);
            memory.putInt("w", layout.width());
            memory.putInt("h", layout.height());
            memory.putInt("sourceWidth", w);
            memory.putInt("sourceHeight", h);
            memory.putInt("rowStrideBytes", layout.width() * Integer.BYTES);
            memory.putInt("sharedMemoryBytes", layout.bytes());
            memory.putBoolean("roiMemoryReadyRequired", roiChanged);
            if (!reply(MEMORY, memory)) {
                if (roiChanged) failRoiStart("preview_ipc_send_failed");
                return;
            }

            closePreview();
            shared = candidate;
            mapped = writable;
            preview = integers;
            candidate = null;
            writable = null;
            previewLease.publish();
            configuredFormat = configuredFormat.withGenerations(generation, previewLease.generation());
            previewLayout = layout;
            crop = nextCrop;
            if (live && usesHalfPreview()) {
                zoomViewport = createViewport();
                zoomDirty = true;
            }
            log.add("PREVIEW_MEMORY formatGeneration=" + previewLease.generation()
                    + " outputPx=" + layout.width() + "x" + layout.height() + " argbBytes=" + layout.bytes());
        } catch (ErrnoException | OutOfMemoryError e) {
            previewMemoryFailure(AppText.get(R.string.preview_allocate_failed) + e);
        } finally {
            if (writable != null) SharedMemory.unmap(writable);
            if (candidate != null) candidate.close();
        }
    }

    private void previewMemoryFailure(String reason) {
        if (pendingRoiStart != null) {
            failRoiStart("preview_allocation: " + reason);
            return;
        }
        if (shared != null) {
            notice(reason);
            return;
        }
        releaseHealthy();
        retire(reason);
    }

    private void closePreview() {
        if (mapped != null) SharedMemory.unmap(mapped);
        if (shared != null) shared.close();
        mapped = null;
        shared = null;
        preview = null;
    }

    private boolean configure(String[] identity) {
        zoomMode = true;
        roi = true;
        color = false;
        long at = SystemClock.elapsedRealtime();
        log.add("ROI_APPLY_BEGIN generation=" + generation + " method=connect_default");
        int[] selected = new int[4];
        Arrays.fill(ranges, Double.NaN);
        int configResult = call("QHYCCD configure center ROI",
                () -> camera.configure(true, false, false, 0, 0, selected, ranges));
        long configuredAt = SystemClock.elapsedRealtime();
        diagnosticSettings.sdkSetting("roi", "center_roi", configResult, "SetQHYCCDResolution",
                "configure_batch_result", configuredAt);
        diagnosticSettings.sdkSetting("bin", java.util.Map.of("x", 1, "y", 1), configResult, "SetQHYCCDBinMode",
                "configure_batch_result", configuredAt);
        diagnosticSettings.sdkSetting("transfer_bits", 8, configResult, "SetQHYCCDBitsMode",
                "configure_batch_result", configuredAt);
        if (configResult == 0) {
            var actual = new FrameFormat.Rect(selected[0], selected[1], selected[2], selected[3]);
            diagnosticSettings.sdkReadback("roi", DiagnosticSnapshot.roiValue(actual), 0L,
                    "GetQHYCCDCurrentROI", configuredAt);
        }
        if (configResult != 0) {
            log.add("ROI_APPLY_FAILED stage=sdk ret=" + configResult + " durationMs="
                    + (SystemClock.elapsedRealtime() - at) + " recovery=close_session");
            return false;
        }
        w = selected[2];
        h = selected[3];
        channels = color ? 3 : 1;
        if (w <= 0 || h <= 0 || (long) w * h > FrameFormat.MAX_PIXELS) {
            log.add("Unsupported image size " + w + "x" + h);
            return false;
        }
        if (!present()) {
            abandon("runtime detached before capability discovery");
            return false;
        }
        capabilities = CameraCapabilities.readQhy(camera, identity[0], identity[1],
                BayerDetection.knownModel(identity[1]),
                new CameraCapabilities.UsbAddress(device.getVendorId(), device.getProductId()),
                item -> log.add("CAMERA_CAPABILITIES generation=" + generation + " " + item));
        reply(DIAGNOSTIC_VALUES, DiagnosticSnapshot.capabilities(capabilities));
        long capabilityReadAt = SystemClock.elapsedRealtime();
        for (var value : capabilities.currentValues()) {
            String key = switch (value.id()) {
                case 8 -> "exposure";
                case 6 -> "gain";
                case 7 -> "offset";
                default -> "usb_traffic";
            };
            diagnosticSettings.sdkReadback(key, value.reading().value(), value.reading().sdkResult(),
                    "GetQHYCCDParam", capabilityReadAt);
        }
        var mode = capabilities.currentReadMode();
        diagnosticSettings.sdkReadback("read_mode", mode.value(), mode.sdkResult(), "GetQHYCCDReadMode", capabilityReadAt);
        publishDiagnosticSettings();
        if (!baselineCamera()) {
            String sdk = getString(R.string.qhy_expected_runtime);
            String reason = capabilities.trialBlockReason(sdk, w, h, trialCamera);
            diagnostic("trial_live_gate", reason.isEmpty() ? "ok" : "blocked", null, 0, reason);
            log.add("TRIAL_CAMERA_GATE model=" + identity[1] + " sdk=" + capabilities.sdkVersion().value()
                    + " expected=" + sdk + " reason=" + (reason.isEmpty() ? "eligible_raw8" : reason));
            if (!reason.isEmpty()) return false;
        }
        log.add("CAMERA_POLICY model=" + identity[1] + " usb=" + capabilities.usbAddress()
                + " firmware=" + profile.firmware() + " adcBits=" + capabilities.adcBits().support()
                + " roiAlignment=2 roiAlignmentSource=app_policy"
                + " verified=" + baselineCamera());
        if (!present()) {
            abandon("runtime detached during capability discovery");
            return false;
        }
        FrameFormat.Rect roiRect = new FrameFormat.Rect(selected[0], selected[1], w, h);
        if (channels == 1) {
            detectBayer(roiRect);
            if (hasDetectedBayer() && zoomMode) {
                log.add("COLOR_PROFILE model=" + detectedBayer.model() + " readMode=0 name=normalized_fixed_rgb"
                        + " status=provisional gains=" + FixedRgbPreview.COEFFICIENTS + " rounding=final_only");
            }
        }
        configuredFormat = FrameFormat.packed(w, h, 8, channels, roiRect, 1, 1,
                hasDetectedBayer() ? detectedBayer.output() : null,
                hasDetectedBayer() ? BayerDetection.Basis.OUTPUT : null, 0);
        if (configuredFormat == null) return false;
        Long requirement = capabilities.memoryBytes().value();
        if (requirement == null || !configuredFormat.allowsSdkBytes(requirement)) {
            log.add("ROI_APPLY_FAILED stage=buffer sdkBytes=" + requirement + " sdkResult="
                    + capabilities.memoryBytes().sdkResult() + " payload=" + configuredFormat.payloadBytes()
                    + " recovery=close_session");
            return false;
        }
        configuredFormat = configuredFormat.withGenerations(generation, previewLease.generation());
        publishDiagnosticFormat();
        zoomX = w / 2;
        zoomY = h / 2;
        CameraCapabilities.Control trafficRange = capabilities.traffic();
        ranges[3] = trafficRange.min();
        ranges[4] = trafficRange.max();
        ranges[5] = trafficRange.step();
        trafficChoices = TrafficSetting.choices(ranges[3], ranges[4], ranges[5]);
        log.add("FRAME_FORMAT_CONFIG generation=" + generation + " stream=LIVE sdkDebayer=" + color
                + " " + configuredFormat.summary());
        log.add("ROI_APPLY_END generation=" + generation + " sdkReadback=" + capabilities.roi().value()
                + " durationMs=" + (SystemClock.elapsedRealtime() - at)
                + " sdkBytes=" + requirement + " payload=" + configuredFormat.payloadBytes()
                + " capture=not_started");
        log.add("configured dimensions=" + w + "x" + h + " USBTraffic SDK min/max/step="
                + ranges[3] + "/" + ranges[4] + "/" + ranges[5]);
        traffic = readTraffic();
        if (UsbTrace.ENABLED) trace.event("TRAFFIC", device, "source=configure_readback value=" + traffic);
        int initialTraffic = TrafficSetting.nearest(trafficChoices, savedTraffic);
        log.add("USB_TRAFFIC_CAPABILITY generation=" + generation + " saved=" + savedTraffic
                + " selected=" + initialTraffic + " choices=" + Arrays.toString(trafficChoices));
        if (initialTraffic != TrafficSetting.UNAVAILABLE) applyTraffic(initialTraffic, "restore");
        else publishDiagnosticSettings();
        return !retiring;
    }

    private void buildRoiOptions() {
        CameraCapabilities.Sensor sensor = capabilities.sensor().value();
        FrameFormat.Rect area = capabilities.effectiveArea().value();
        Integer readMode = capabilities.currentReadMode().value();
        // SetQHYCCDReadMode(0) already succeeded. A contradictory readback suppresses these candidates.
        var generated = sensor != null && (readMode == null || readMode == 0)
                ? RoiChoices.candidates(area, sensor.width(), sensor.height(), baselineCamera()) : List.<RoiChoices.Option>of();
        if (trialCamera && !generated.isEmpty()) {
            FrameFormat.Rect selected = configuredFormat.roi();
            var withTrialRoi = new ArrayList<>(generated);
            withTrialRoi.add(new RoiChoices.Option(new RoiChoices.Size(selected.width(), selected.height()),
                    selected.x(), selected.y(), ""));
            generated = withTrialRoi;
        }
        var ranking = RoiChoices.rank(generated, area);
        roiOptions = ranking.shown();
        log.add("ROI_CANDIDATES generation=" + generation + " model=" + capabilities.model() + " id="
                + capabilities.id() + " source=effective_area_policy sdkList=unavailable readMode=" + readMode
                + " bin=1x1 generated=" + generated + " preValidation=" + ranking.inputCount()
                + " validated=" + ranking.ordered().size() + " duplicates=" + ranking.duplicates()
                + " shown=" + roiOptions + " omitted=" + ranking.omitted()
                + " blanks=" + (RoiChoices.BUTTON_COUNT - roiOptions.size())
                + " initial=" + RoiChoices.initial(roiOptions, RoiChoices.DEFAULT));
    }

    private void sendRoiInfo(boolean initial) {
        FrameFormat.Rect actual = configuredFormat.roi();
        Bundle data = new Bundle();
        if (initial) {
            data.putBoolean("useAppliedRoi", !baselineCamera());
            int[] options = new int[roiOptions.size() * 4];
            int at = 0;
            for (RoiChoices.Option option : roiOptions) {
                options[at++] = option.x();
                options[at++] = option.y();
                options[at++] = option.size().width();
                options[at++] = option.size().height();
            }
            data.putIntArray("roiOptions", options);
            if (flatDisplay && flatMaster != null && configuredFormat.readMode() != null) {
                for (RoiChoices.Option option : roiOptions) {
                    if (flatMaster.matchesRoi(option, configuredFormat.binX(), configuredFormat.binY(),
                            configuredFormat.readMode())) {
                        data.putIntArray("lastFlatRoi", new int[]{option.size().width(), option.size().height()});
                        break;
                    }
                }
            }
        }
        data.putIntArray("appliedRoi", new int[]{actual.x(), actual.y(), actual.width(), actual.height()});
        if (!initial && pendingRoiStart == null) data.putBoolean("restoreSelection", true);
        if (!reply(ROI_INFO, data) && !initial) failRoiStart("roi_info_ipc_send_failed");
    }

    private void detectBayer(FrameFormat.Rect selected) {
        if (monochrome()) {
            detectedBayer = null;
            log.add("BAYER_AUTO_DETECT cameraModel=" + capabilities.model() + " bypass=MONOCHROME");
            return;
        }
        int roiX = selected.x(), roiY = selected.y();
        FrameFormat.Rect area = capabilities.effectiveArea().value();
        // Native planning has already validated the ROI and matching read-back.
        if (area == null || area.width() == 0 || area.height() == 0) area = selected;
        int[] effective = area == null ? null : new int[]{area.x(), area.y(), area.width(), area.height()};
        int ret = (int) capabilities.bayer().sdkResult();
        detectedBayer = baselineCamera()
                ? BayerDetection.detect(capabilities.model(), ret, effective, roiX, roiY, w, h)
                : BayerDetection.detect(capabilities.model(), ret, effective, roiX, roiY, w, h, 0, 1, null, false);
        log.add("BAYER_AUTO_DETECT cameraModel=" + detectedBayer.model() + " sdkQuery=" + detectedBayer.sdkQuery()
                + " sdkRet=" + ret + " sdkRetHex=0x" + Integer.toHexString(ret)
                + " sensorBayer=" + detectedBayer.sensorName() + " source=" + detectedBayer.source()
                + " basis=SENSOR roiX=" + roiX + " roiY=" + roiY + " effective=" + Arrays.toString(effective)
                + " outputFlip=" + (BayerDetection.knownModel(detectedBayer.model()) ? "none_sdk_default" : "unknown")
                + " outputBayer=" + detectedBayer.outputName() + " success=" + detectedBayer.success()
                + " fallback=" + detectedBayer.usedFallback());
    }

    private boolean hasDetectedBayer() { return detectedBayer != null && detectedBayer.success(); }

    private boolean monochrome() {
        return capabilities != null && !baselineCamera() && capabilities.color() == CameraCapabilities.Color.MONO;
    }

    private boolean baselineCamera() {
        return !trialCamera && capabilities != null && BayerDetection.knownModel(capabilities.model());
    }

    private void refreshRaw16Availability() {
        raw16Available = capabilities != null && configuredFormat != null
                && Raw16Samples.available(profile.knowsRaw16Layout(capabilities.model()),
                    Boolean.TRUE.equals(capabilities.raw16().value()), baselineCamera(), trialPassed,
                    monochrome() || (capabilities.color() == CameraCapabilities.Color.COLOR
                            && hasDetectedBayer() && !detectedBayer.usedFallback()
                            && configuredFormat.bayer() != null));
    }

    private double readTraffic() {
        if (!TrafficSetting.hasRange(ranges[3], ranges[4], ranges[5])
                || disconnectRequested || !present()) return Double.NaN;
        double result = camera.getTraffic();
        log.add("GetQHYCCDParam(USBTRAFFIC) value=" + result);
        // GetQHYCCDParam is a double API, but can return the SDK's unsigned error sentinel.
        diagnosticSettings.sdkReadback("usb_traffic", diagnosticNumber(TrafficSetting.readback(result)),
                result == 4294967295.0 || result == -1 ? 4294967295L : null,
                "GetQHYCCDParam(USBTRAFFIC)", SystemClock.elapsedRealtime());
        return TrafficSetting.readback(result);
    }

    private void sendLiveControlInfo() {
        Bundle data = new Bundle();
        if (exposureRange != null) {
            data.putDoubleArray("exposureRange", new double[]{exposureRange.min, exposureRange.max, exposureRange.step});
            double value = detached ? Double.NaN : camera.getLiveControl(true);
            if (!detached) recordLiveReadback(true, value, exposureRange, SystemClock.elapsedRealtime());
            data.putDouble("exposure", value);
            if (live && exposureRange.contains(value)) {
                liveExposureUs = value;
                stallAfter = exposureTimeout(value);
            }
        }
        if (gainRange != null) {
            data.putDoubleArray("gainRange", new double[]{gainRange.min, gainRange.max, gainRange.step});
            double value = detached ? Double.NaN : camera.getLiveControl(false);
            if (!detached) recordLiveReadback(false, value, gainRange, SystemClock.elapsedRealtime());
            data.putDouble("gain", value);
            if (live && gainRange.contains(value)) liveGain = value;
        }
        if (offsetRange != null) {
            data.putDoubleArray("offsetRange", new double[]{offsetRange.min, offsetRange.max, offsetRange.step});
            if ((live || serLive()) && offsetRange.contains(liveOffset)) data.putDouble("offset", liveOffset);
        }
        if (live && configuredFormat != null) {
            data.putIntArray("captureSettingsRoi", new int[]{configuredFormat.roi().width(), configuredFormat.roi().height()});
            data.putDouble("captureSettings_exposure", liveExposureUs);
            data.putDouble("captureSettings_gain", liveGain);
            data.putDouble("captureSettings_offset", liveOffset);
        }
        reply(LIVE_CONTROL_INFO, data);
        publishDiagnosticSettings();
    }

    private void applyLiveControls(Bundle request) {
        Bundle result = new Bundle();
        long requestedTrial = request.getLong("trial");
        result.putLong("token", request.getLong("token"));
        result.putLong("trial", requestedTrial);
        String unavailable = (!live && !serLive()) || stalled || requestedTrial != trial ? AppText.get(R.string.live_trial_stale)
                : !present() ? AppText.get(R.string.usb_detached) : "";
        if (request.containsKey("exposure")) {
            result.putBundle("exposure", applyLiveCameraControl(true, request.getDouble("exposure"), unavailable));
        }
        if (request.containsKey("gain")) {
            result.putBundle("gain", applyLiveCameraControl(false, request.getDouble("gain"), unavailable));
        }
        if (request.containsKey("offset")) {
            result.putBundle("offset", applyLiveOffset(request.getDouble("offset"), unavailable));
        }
        if (request.containsKey("gamma") || request.containsKey("brightness") || request.containsKey("contrast")) {
            PreviewGamma.Settings current = previewGamma == null ? PreviewGamma.Settings.DEFAULTS : previewGamma.settings();
            PreviewGamma.Settings requested = readTone(request, current);
            boolean accepted = unavailable.isEmpty() && !detached && usesHalfPreview() && requested.valid();
            if (accepted) updateTone(requested, "live");
            writeTone(result, accepted ? requested : current);
            result.putBoolean("gammaAccepted", accepted);
        }
        if (serLive() && stillResume != null) {
            if (request.containsKey("exposure") || request.containsKey("gain") || request.containsKey("offset"))
                ser.settingsChanged(Instant.now(), successes, recordedSettings());
            stillResume.putDouble("exposure", liveExposureUs);
            stillResume.putDouble("gain", liveGain);
            stillResume.putDouble("offset", liveOffset);
            if (previewGamma != null) writeTone(stillResume, previewGamma.settings());
            if (request.containsKey("exposure")) stillDeadline = SystemClock.elapsedRealtime() + exposureTimeout(liveExposureUs);
        }
        reply(LIVE_CONTROL_RESULT, result);
        if (request.containsKey("exposure") || request.containsKey("gain") || request.containsKey("offset")) publishSaving();
        publishDiagnosticSettings();
    }

    private Bundle applyLiveCameraControl(boolean exposure, double requested, String unavailable) {
        long begin = SystemClock.elapsedRealtime();
        String key = exposure ? "exposure" : "gain";
        diagnosticSettings.userRequest(key, requested, begin);
        SdkControlRange range = exposure ? exposureRange : gainRange;
        Integer ret = null;
        double readback = Double.NaN;
        String reason = unavailable;
        if (reason.isEmpty()) {
            if (detached) reason = AppText.get(R.string.usb_detached);
            else if (range == null || !range.contains(requested)) reason = AppText.get(R.string.sdk_value_range);
            else {
                ret = camera.setLiveControl(exposure, requested);
                long appliedAt = SystemClock.elapsedRealtime();
                diagnosticSettings.sdkSetting(key, requested, ret,
                        exposure ? "SetQHYCCDParam(EXPOSURE)" : "SetQHYCCDParam(GAIN)", "live_user", appliedAt);
                if (!detached) {
                    readback = camera.getLiveControl(exposure);
                    recordLiveReadback(exposure, readback, range, SystemClock.elapsedRealtime());
                }
                if (ret != 0) reason = AppText.get(R.string.sdk_set_failed);
                else if (!range.contains(readback)) reason = AppText.get(R.string.sdk_read_failed);
                else if (!SdkControlRange.sameValue(requested, readback)) reason = AppText.get(R.string.sdk_read_mismatch);
            }
        }
        long end = SystemClock.elapsedRealtime();
        if (exposure && ret != null) {
            double effective = range.contains(readback) ? readback : ret == 0 ? requested : liveExposureUs;
            if (!SdkControlRange.sameValue(liveExposureUs, effective)) {
                // A frame exposed with the previous setting may still be in flight.
                exposureGraceUntil = Math.max(exposureGraceUntil,
                        end + exposureTimeout(Math.max(liveExposureUs, effective)));
                liveExposureUs = effective;
                stallAfter = exposureTimeout(effective);
            }
        }
        if (!exposure && ret != null) {
            if (range.contains(readback)) liveGain = readback;
            else if (ret == 0) liveGain = requested;
        }
        String name = exposure ? "Exposure" : "Gain";
        log.add("LIVE_CONTROL param=" + name + " requested=" + requested + " sdkRet="
                + (ret == null ? "not_called" : ret) + " readback=" + readback + " durationMs=" + (end - begin)
                + " live=" + live + " frame=" + successes + " trial=" + trial
                + " verified=" + reason.isEmpty() + " reason=" + reason);
        Bundle result = new Bundle();
        result.putDouble("requested", requested);
        if (ret != null) result.putInt("sdkRet", ret);
        result.putDouble("readback", readback);
        result.putString("reason", reason);
        result.putDouble("current", exposure ? liveExposureUs : liveGain);
        return result;
    }

    private Bundle applyLiveOffset(double requested, String unavailable) {
        String reason = unavailable;
        double readback = Double.NaN;
        Integer ret = null;
        diagnosticSettings.userRequest("offset", requested, SystemClock.elapsedRealtime());
        if (reason.isEmpty()) {
            if (detached) reason = AppText.get(R.string.usb_detached);
            else if (offsetRange == null || !offsetRange.contains(requested))
                reason = AppText.get(R.string.sdk_value_range);
            else {
                ret = camera.setLiveOffset(requested);
                diagnosticSettings.sdkSetting("offset", requested, ret, "SetQHYCCDParam(OFFSET)", "live_user",
                        SystemClock.elapsedRealtime());
                if (!detached) readback = camera.readControl(7);
                boolean valid = offsetRange.contains(readback);
                diagnosticSettings.sdkReadback("offset", valid ? readback : null,
                        readback == 4294967295.0 || readback == -1 ? 4294967295L : null,
                        "GetQHYCCDParam(OFFSET)", SystemClock.elapsedRealtime());
                if (valid) liveOffset = readback;
                else if (ret == 0) liveOffset = requested;
                if (ret != 0) reason = AppText.get(R.string.sdk_set_failed);
                else if (!valid) reason = AppText.get(R.string.sdk_read_failed);
                else if (!SdkControlRange.sameValue(requested, readback))
                    reason = AppText.get(R.string.sdk_read_mismatch);
            }
        }
        log.add("LIVE_CONTROL param=Offset requested=" + requested + " sdkRet=" + ret
                + " readback=" + readback + " reason=" + reason);
        Bundle result = new Bundle();
        result.putDouble("current", liveOffset);
        if (ret != null) result.putInt("sdkRet", ret);
        result.putString("reason", reason);
        return result;
    }

    private static long exposureTimeout(double exposureUs) {
        return 5_000 + (long) (exposureUs / 1000);
    }

    private boolean usesHalfPreview() {
        return zoomMode && channels == 1;
    }

    static PreviewGamma.Settings readTone(Bundle data, PreviewGamma.Settings fallback) {
        return new PreviewGamma.Settings(data.getInt("brightness", fallback.brightness()),
                data.getInt("contrast", fallback.contrast()), data.getInt("gamma", fallback.gamma()));
    }

    static void writeTone(Bundle data, PreviewGamma.Settings tone) {
        data.putInt("brightness", tone.brightness());
        data.putInt("contrast", tone.contrast());
        data.putInt("gamma", tone.gamma());
    }

    private void updateTone(PreviewGamma.Settings requested, String phase) {
        PreviewGamma.Settings previous = previewGamma.settings();
        boolean changed = previewGamma.update(requested);
        if (changed && colorLut != null) FixedRgbPreview.compose(requested, colorLut);
        boolean gammaChanged = previous.gamma() != requested.gamma();
        verifyGamma |= gammaChanged;
        if (gammaChanged || !"live".equals(phase)) {
            log.add("PREVIEW_GAMMA_LUT gamma=" + requested.gamma() / 100.0 + " lutUpdated=" + changed
                    + " phase=" + phase + " live=" + live + " frame=" + successes + " trial=" + trial);
        }
        if (previous.brightness() != requested.brightness() || previous.contrast() != requested.contrast()) {
            log.addAsync("PREVIEW_TONE_LUT brightness=" + requested.brightness() + " contrast="
                    + requested.contrast() / 100.0 + " gamma=" + requested.gamma() / 100.0
                    + " phase=" + phase + " frame=" + successes + " trial=" + trial);
        }
    }

    private boolean applyTraffic(int requested, String source) {
        TrafficWrite write = writeTraffic(requested);
        trafficResult(requested, write.sdkRet(), write.accepted(), source, write.reason(), 0);
        retireIfTrafficUsbLost();
        return write.accepted();
    }

    private TrafficWrite writeTraffic(int requested) {
        if (!opened || live || stillLive || retiring || disconnectRequested) {
            return new TrafficWrite(null, false, AppText.get(R.string.traffic_busy));
        }
        if (!TrafficSetting.allows(requested, ranges[3], ranges[4], ranges[5])) {
            return new TrafficWrite(null, false, AppText.get(R.string.traffic_range));
        }
        if (!present() || checkFd() != 0 || disconnectRequested || detached) {
            traffic = Double.NaN;
            if (!disconnectRequested) abandon("USB or FD unavailable before setting Traffic");
            return new TrafficWrite(null, false, AppText.get(R.string.usb_invalid));
        }
        int result = call("SetQHYCCDParam(USBTRAFFIC=" + requested + ")",
                () -> camera.setTraffic(requested));
        diagnosticSettings.sdkSetting("usb_traffic", requested, result, "SetQHYCCDParam(USBTRAFFIC)",
                trafficChange == null ? "restore_or_reapply" : "user", SystemClock.elapsedRealtime());
        boolean available = !disconnectRequested && present();
        traffic = available ? readTraffic() : Double.NaN;
        trafficTarget = requested;
        trafficReady = available && TrafficSetting.accepted(requested, result, traffic);
        String reason = !available ? AppText.get(R.string.usb_invalid)
                : result != 0 ? AppText.get(R.string.sdk_set_failed)
                : !trafficReady ? AppText.get(R.string.traffic_mismatch)
                : Double.isFinite(traffic) ? AppText.get(R.string.traffic_applied)
                : AppText.get(R.string.traffic_no_readback);
        return new TrafficWrite(result, trafficReady, reason);
    }

    private void retireIfTrafficUsbLost() {
        if (!retiring && !disconnectRequested && !present()) abandon("USB unavailable during Traffic change");
    }

    private void changeTraffic(int requested, long token) {
        diagnosticSettings.userRequest("usb_traffic", requested, SystemClock.elapsedRealtime());
        if (!opened || stillLive || saving.get() || pendingRoiStart != null || trafficChange != null
                || stalled || detached || (live && (userStopRequested || successes == 0))) {
            trafficResult(requested, null, false, "user", AppText.get(R.string.traffic_busy), token);
            return;
        }
        if (!TrafficSetting.allows(requested, ranges[3], ranges[4], ranges[5])) {
            trafficResult(requested, null, false, "user", AppText.get(R.string.traffic_range), token);
            return;
        }
        var change = new TrafficChange(requested, token, traffic, live);
        trafficChange = change;
        if (!live) {
            change.write = writeTraffic(requested);
            finishTrafficChange(change.write.accepted(), "stopped", 0);
            retireIfTrafficUsbLost();
            return;
        }
        TrafficRestart.Result result = TrafficRestart.run(this::mayResumeTraffic, () -> {
            long start = SystemClock.elapsedRealtime();
            boolean stopped = stop("traffic");
            change.stoppedAt = SystemClock.elapsedRealtime();
            change.stopMs = change.stoppedAt - start;
            return stopped;
        }, () -> {
            change.write = writeTraffic(requested);
            return change.write.accepted();
        }, () -> beginTrafficLive(change));
        if (result == TrafficRestart.Result.WAITING_FRAME) return;
        int message = switch (result) {
            case CANCELED -> R.string.traffic_canceled;
            case WRITE_FAILED -> 0;
            case BEGIN_FAILED -> change.readbackMismatch ? R.string.traffic_mismatch : R.string.traffic_resume_failed;
            default -> R.string.traffic_change_failed;
        };
        finishTrafficChange(false, result.name(), message);
        if (result == TrafficRestart.Result.BEGIN_FAILED && change.resumedAt == 0
                && !disconnectRequested && !detached) {
            abandon("Begin for Traffic did not complete successfully");
        } else if (result == TrafficRestart.Result.BEGIN_FAILED && live && mayResumeTraffic()) {
            stop("traffic_readback");
        }
        retireIfTrafficUsbLost();
        if (!retiring && !disconnectRequested && !detached && !live) {
            state(AppText.get(result == TrafficRestart.Result.CANCELED
                    ? R.string.traffic_stopped : R.string.traffic_change_failed), true);
        }
    }

    private boolean mayResumeTraffic() {
        return !disconnectRequested && !userStopRequested && !retiring && present();
    }

    private boolean beginTrafficLive(TrafficChange change) {
        if (!mayResumeTraffic()) return true; // A queued STOP or disconnect owns the next transition.
        if (checkFd() != 0) return false;
        state(AppText.get(R.string.traffic_resuming), false);
        long start = SystemClock.elapsedRealtime();
        if (!mayResumeTraffic()) return true;
        int result = call("BeginQHYCCDLive traffic", camera::beginLive, "LIVE_BEGIN");
        long ended = SystemClock.elapsedRealtime();
        change.beginMs = ended - start;
        if (result != 0) return false;
        live = true;
        change.resumedAt = ended;
        if (!mayResumeTraffic()) return true;
        traffic = readTraffic();
        if (Double.isFinite(traffic) && !SdkControlRange.sameValue(change.requested, traffic)) {
            trafficReady = false;
            change.readbackMismatch = true;
            return false;
        }
        exposureGraceUntil = ended + stallAfter;
        lastSample = ended;
        lastCpu = Process.getElapsedCpuTime();
        lastWorkerCpuNs = Debug.threadCpuTimeNanos();
        lastOk = successes;
        lastFailures = failures;
        liveTiming.reset();
        if (histogram != null) histogram.start();
        worker.post(poll);
        worker.postDelayed(sample, 1000);
        return true;
    }

    private void finishTrafficChange(boolean accepted, String outcome, int message) {
        TrafficChange change = trafficChange;
        if (change == null) return;
        trafficChange = null;
        long now = SystemClock.elapsedRealtime();
        Integer sdkRet = change.write == null ? null : change.write.sdkRet();
        String reason = message != 0 ? AppText.get(message)
                : accepted ? AppText.get(Double.isFinite(traffic) ? R.string.traffic_applied : R.string.traffic_no_readback)
                : change.write.reason();
        log.add("USB_TRAFFIC_CHANGE token=" + change.token + " method=" + change.method + " trial=" + trial
                + " before=" + change.before + " requested=" + change.requested
                + " sent=" + (sdkRet == null ? "not_called" : change.requested)
                + " stopMs=" + change.stopMs + " beginMs=" + change.beginMs
                + " stoppedMs=" + (change.stoppedAt == 0 ? 0 : (change.resumedAt == 0 ? now : change.resumedAt) - change.stoppedAt)
                + " firstFrameAfterBeginMs=" + (accepted && change.resumedAt != 0 ? now - change.resumedAt : -1)
                + " changeMs=" + (now - change.started) + " live=" + live
                + " failures=" + failures + " badFormat=" + badFormat + " outcome=" + outcome);
        trafficResult(change.requested, sdkRet, accepted, "user", reason, change.token);
        if (accepted && change.resumedAt != 0) trafficMetricsToken = change.token;
    }

    private void trafficResult(int requested, Integer result, boolean accepted, String source, String reason, long token) {
        boolean verified = accepted && SdkControlRange.sameValue(requested, traffic);
        if (UsbTrace.ENABLED) trace.event("TRAFFIC", device, "source=apply requested=" + requested
                + " sdkRet=" + result + " value=" + traffic + " verified=" + verified);
        log.add("USB_TRAFFIC_RESULT generation=" + generation + " token=" + token + " source=" + source + " requested=" + requested
                + " sdkRet=" + (result == null ? "not_called" : result)
                + " sdkReadback=" + traffic + " accepted=" + accepted + " verified=" + verified);
        Bundle data = new Bundle();
        data.putLong("trafficToken", token);
        data.putInt("requested", requested);
        if (result != null) data.putInt("sdkRet", result);
        data.putDouble("readback", traffic);
        data.putBoolean("accepted", accepted);
        data.putBoolean("ready", trafficReady);
        data.putString("source", source);
        data.putString("reason", reason);
        reply(TRAFFIC_RESULT, data);
        publishDiagnosticSettings();
    }

    private boolean ensureTraffic(String source) {
        if (!trafficReady || disconnectRequested || !present()) return false;
        traffic = readTraffic();
        return trafficTarget == TrafficSetting.UNAVAILABLE || !Double.isFinite(traffic)
                || SdkControlRange.sameValue(trafficTarget, traffic) || applyTraffic(trafficTarget, source);
    }

    private void start(Bundle data) {
        if (!opened || live || retiring || disconnectRequested || pendingRoiStart != null) return;
        if (preview == null || !PreviewLease.matches(data.getLong(FORMAT_GENERATION), previewLease.generation())) {
            state(AppText.get(R.string.preview_not_ready), true);
            return;
        }
        if (saving.get() || stalled) {
            state(AppText.get(R.string.live_not_ready), true);
            return;
        }
        FrameFormat.Rect requested = requestedRoi(data);
        if (requested == null) {
            log.add("ROI_START_REJECT no_valid_candidate generation=" + generation);
            state(AppText.get(R.string.roi_choose_valid), true);
            return;
        }
        if (trialCamera && !trialPassed && !requested.equals(configuredFormat.roi())) return;
        if ("user".equals(data.getString("liveCause"))) {
            diagnosticSettings.userRequest("roi", DiagnosticSnapshot.roiValue(requested), SystemClock.elapsedRealtime());
            publishDiagnosticSettings();
        }
        if (requested.equals(configuredFormat.roi())) {
            log.add("ROI_START_REUSE generation=" + generation + " formatGeneration=" + previewLease.generation()
                    + " roi=" + requested);
            begin(data);
            return;
        }
        pendingRoiStart = data;
        worker.postDelayed(roiStartTimeout, 5000);
        if (!previewLease.inFlight()) applyPendingRoi();
    }

    private boolean canCapture() {
        return live && trafficChange == null && successes > 0 && !stalled && !saving.get() && !disconnectRequested && !detached;
    }

    private Bundle snapshot(Bundle displaySettings) {
        Bundle resume = new Bundle(displaySettings);
        resume.putDouble("exposure", liveExposureUs);
        resume.putDouble("gain", liveGain);
        resume.putDouble("offset", liveOffset);
        return resume;
    }

    private void changeLiveRoi(Bundle data) {
        FrameFormat.Rect requested = requestedRoi(data);
        if (requested != null) {
            diagnosticSettings.userRequest("roi", DiagnosticSnapshot.roiValue(requested), SystemClock.elapsedRealtime());
            publishDiagnosticSettings();
        }
        if (!canCapture() || requested == null
                || !PreviewLease.matches(data.getLong(FORMAT_GENERATION), previewLease.generation())) {
            log.add("ROI_CHANGE_REJECT generation=" + generation + " requested=" + requested);
            if (configuredFormat != null && pendingRoiStart == null) {
                sendRoiInfo(false);
                state(AppText.get(R.string.roi_change_unavailable), canCapture());
            }
            return;
        }
        if (requested.equals(configuredFormat.roi())) {
            state("LIVE", true);
            return;
        }
        Bundle resume = snapshot(data);
        resume.putString("liveCause", "roi");
        resume.putLong("interruptedAt", SystemClock.elapsedRealtime());
        if (stop("roi") && !disconnectRequested) start(resume);
    }

    private FrameFormat.Rect requestedRoi(Bundle data) {
        var size = new RoiChoices.Size(data.getInt("roiWidth"), data.getInt("roiHeight"));
        for (RoiChoices.Option option : roiOptions) {
            if (option.size().equals(size)) return new FrameFormat.Rect(option.x(), option.y(), size.width(), size.height());
        }
        return null;
    }

    private void applyPendingRoi() {
        worker.removeCallbacks(roiStartTimeout);
        Bundle settings = pendingRoiStart;
        FrameFormat.Rect requested = requestedRoi(settings);
        if (disconnectRequested) return;
        if (!present() || checkFd() != 0) {
            abandon("USB unavailable before ROI change");
            return;
        }
        int[] actual = new int[4];
        log.add("ROI_APPLY_BEGIN generation=" + generation + " previous=" + configuredFormat.roi()
                + " requested=" + requested + " method=same_handle init=false reopen=false");
        int ret = call("Set/GetQHYCCD ROI", () -> camera.changeRoi(requested.x(), requested.y(),
                requested.width(), requested.height(), actual));
        long roiAt = SystemClock.elapsedRealtime();
        diagnosticSettings.sdkSetting("roi", DiagnosticSnapshot.roiValue(requested), ret,
                "SetQHYCCDResolution/GetQHYCCDCurrentROI", "roi_change", roiAt);
        if (ret == 0) {
            var measured = new FrameFormat.Rect(actual[0], actual[1], actual[2], actual[3]);
            diagnosticSettings.sdkReadback("roi", DiagnosticSnapshot.roiValue(measured), 0L, "GetQHYCCDCurrentROI", roiAt);
        }
        publishDiagnosticSettings();
        if (!present()) {
            abandon("USB detached during ROI change");
            return;
        }
        if (disconnectRequested) return;
        var readback = new FrameFormat.Rect(actual[0], actual[1], actual[2], actual[3]);
        if (ret != 0 || !requested.equals(readback)) {
            clearRoiStart();
            log.add("ROI_APPLY_FAILED stage=sdk ret=" + ret + " actual=" + readback);
            abandon(AppText.get(R.string.roi_change_failed) + ret);
            return;
        }
        w = readback.width();
        h = readback.height();
        detectBayer(readback);
        configuredFormat = FrameFormat.packed(w, h, configuredFormat.bits(), channels, readback, 1, 1,
                hasDetectedBayer() ? detectedBayer.output() : null,
                hasDetectedBayer() ? BayerDetection.Basis.OUTPUT : null, 0);
        if (configuredFormat == null) {
            failRoiStart("invalid_frame_format");
            return;
        }
        refreshRaw16Availability();
        publishDiagnosticFormat();
        log.add("ROI_APPLY_END generation=" + generation + " sdkReadback=" + readback
                + " payload=" + configuredFormat.payloadBytes() + " capture=not_started");
        previousSize = 0;
        settings.putDouble("zoomScale", ZoomViewport.MIN_SCALE);
        settings.putInt("rawX", w / 2);
        settings.putInt("rawY", h / 2);
        settings.putBoolean("roiChanged", true);
        if (pendingViewWidth <= 0 || pendingViewHeight <= 0) {
            pendingViewWidth = previewLayout.viewWidth();
            pendingViewHeight = previewLayout.viewHeight();
        }
        pendingRoiMapping = previewLease.nextGeneration();
        sendRoiInfo(false);
        if (!retiring) {
            publishPreviewSize(true);
            if (!retiring) worker.postDelayed(roiStartTimeout, 5000);
        }
    }

    private void clearRoiStart() {
        worker.removeCallbacks(roiStartTimeout);
        pendingRoiStart = null;
        pendingRoiMapping = 0;
    }

    private void failRoiStart(String reason) {
        log.add("ROI_APPLY_FAILED stage=start reason=" + reason);
        releaseHealthy();
        retire(AppText.get(R.string.roi_change_aborted) + reason);
    }

    private Bundle lastLiveStart = new Bundle();
    private int bitSwitchPending;
    private ByteBuffer live16Display;

    private void bitResult(boolean accepted) {
        Bundle b = new Bundle();
        b.putInt("captureBits", configuredFormat == null ? 8 : configuredFormat.bits());
        b.putBoolean("accepted", accepted);
        reply(CAPTURE_BITS_RESULT, b);
    }

    private boolean configureCaptureBits(int bits) {
        if (configuredFormat.bits() == bits) return true;
        if (bits != 8 && (bits != 16 || !raw16Available || channels != 1)) return false;
        FrameFormat wanted = FrameFormat.packed(w,h,bits,channels,configuredFormat.roi(),
                configuredFormat.binX(), configuredFormat.binY(), configuredFormat.bayer(),
                configuredFormat.bayer() == null ? null : BayerDetection.Basis.OUTPUT, configuredFormat.readMode());
        if (wanted == null || !allocationFits(wanted, wanted.payloadBytes())) return false;
        int ret = call("SetQHYCCDBitsMode(" + bits + ")", () -> camera.setCaptureBits(bits));
        diagnosticSettings.sdkSetting("transfer_bits", bits, ret, "SetQHYCCDBitsMode", "live_depth", SystemClock.elapsedRealtime());
        if (ret != 0) return false;
        configuredFormat = wanted;
        previousSize = 0;
        flatPreviewBuffer = live16Display = null;
        publishDiagnosticFormat();
        return true;
    }

    private void changeCaptureBits(Bundle data) {
        int wanted = data.getInt("captureBits");
        if (!canCapture() || ser != null || wanted == configuredFormat.bits()
                || (wanted != 8 && (wanted != 16 || !raw16Available))) {
            bitResult(wanted == configuredFormat.bits());
            return;
        }
        Bundle resume = snapshot(data);
        resume.putString("liveCause", "live_depth");
        int previous = configuredFormat.bits();
        if (!stop("capture_depth")) { bitResult(false); return; }
        if (configureCaptureBits(wanted)) bitSwitchPending = previous;
        else { bitResult(false); }
        begin(resume);
    }

    private void failLiveStart(Bundle data, String reason) {
        if (retiring || disconnectRequested) return;
        if (bitSwitchPending == 0) {
            state(reason, true);
            return;
        }
        rollbackCaptureBits(data, reason);
    }

    private void rollbackCaptureBits(Bundle data, String reason) {
        int previous = bitSwitchPending;
        bitSwitchPending = 0;
        log.add("CAPTURE_DEPTH_ROLLBACK bits=" + previous + " reason=" + reason);
        if (!configureCaptureBits(previous)) {
            abandon(AppText.get(R.string.capture_depth_failed));
            return;
        }
        Bundle resume = new Bundle(data);
        resume.putString("liveCause", "live_depth_rollback");
        bitResult(false);
        begin(resume);
    }

    private void begin(Bundle data) {
        if (disconnectRequested || retiring) return;
        if (!present() || checkFd() != 0) {
            abandon("USB unavailable before Begin");
            return;
        }
        if ("connect".equals(data.getString("liveCause")) && raw16Available
                && data.getInt("captureBits", 8) == 16 && configureCaptureBits(16)) bitSwitchPending = 8;
        if ("user".equals(data.getString("liveCause"))) {
            long requestedAt = SystemClock.elapsedRealtime();
            for (String key : new String[]{"exposure", "gain", "offset"}) {
                double value = data.getDouble(key);
                if (Double.isFinite(value)) diagnosticSettings.userRequest(key, value, requestedAt);
            }
        }
        if (!baselineCamera()) {
            if (trialCamera && !trialPassed) data.putDouble("exposure", Math.min(data.getDouble("exposure"), 1_000_000));
            fitTrialSetting(data, "exposure", exposureRange);
            fitTrialSetting(data, "gain", gainRange);
            // Read the available offset for diagnostics without writing a trial default.
            data.putDouble("offset", Double.NaN);
            if (!Double.isFinite(data.getDouble("exposure")) || !Double.isFinite(data.getDouble("gain"))
                    || (!trialPassed && data.getDouble("exposure") > 1_000_000)) {
                diagnostic("trial_settings", "blocked", null, 0, "exposure_or_gain_range");
                publishDiagnosticSettings();
                state(AppText.get(R.string.parameters_failed), true);
                return;
            }
        }
        if (baselineCamera() && "connect".equals(data.getString("liveCause"))) {
            fitInitialControl(data, "exposure", exposureRange);
            fitInitialControl(data, "gain", gainRange);
            fitInitialControl(data, "offset", offsetRange);
        }
        double exposure = data.getDouble("exposure");
        int settingsRet = call("SetQHYCCDParam(EXPOSURE/GAIN/OFFSET)", () -> camera.applyParameters(
                exposure, data.getDouble("gain"), data.getDouble("offset")));
        recordParameterBatch(data, settingsRet, data.getString("liveCause", "live_start"));
        boolean restoringStill = "raw16_restore".equals(data.getString("liveCause"));
        if (data.getBoolean("roiChanged") || restoringStill) {
            log.add("LIVE_SETTINGS_RESTORE cause=" + data.getString("liveCause") + " exposureGainOffsetRet=" + settingsRet);
        }
        if (settingsRet != 0) {
            failLiveStart(data, AppText.get(R.string.parameters_failed));
            return;
        }
        long length = camera.getMemoryLength();
        int payload = configuredFormat.payloadBytes();
        log.add("GetQHYCCDMemLength ret=" + length + " payload=" + payload);
        if (!configuredFormat.allowsLiveSdkBytes(length)) {
            diagnostic("live_buffer", "blocked", null, 0, "sdk_buffer_limit");
            failLiveStart(data, AppText.get(R.string.sdk_buffer_invalid) + length);
            return;
        }
        if (!allocationFits(configuredFormat, length)) {
            if (bitSwitchPending != 0) {
                failLiveStart(data, AppText.get(R.string.trial_memory_budget));
                return;
            }
            releaseHealthy();
            retire(AppText.get(R.string.trial_memory_budget));
            return;
        }
        try {
            bufferSize = (int) length;
            if (buffer == null || buffer.capacity() < length) buffer = ByteBuffer.allocateDirect(bufferSize);
            if (usesHalfPreview() && (latestRaw == null || latestRaw.capacity() != payload)) {
                latestRaw = ByteBuffer.allocateDirect(payload);
            }
            boolean debayerAvailable = (hasDetectedBayer());
            if (debayerAvailable && usesHalfPreview() && (debayerPreview == null || !debayerPreview.fits(w * h))) {
                debayerPreview = new DebayerPreview(w * h);
            }
            if (!debayerAvailable && usesHalfPreview() && zoomResampler == null) {
                zoomResampler = new ZoomResampler();
            }
            if ((hasDetectedBayer() || monochrome()) && usesHalfPreview() && histogram == null) {
                histogram = new RgbHistogram();
            }
        } catch (OutOfMemoryError e) {
            failLiveStart(data, AppText.get(R.string.camera_buffer_failed));
            return;
        } catch (LinkageError e) {
            log.add("DEBAYER_LIBRARY_ERROR " + e);
            failLiveStart(data, AppText.get(R.string.preview_library_failed));
            return;
        }
        if (!ensureTraffic("before_live")) {
            failLiveStart(data, AppText.get(R.string.traffic_start_blocked));
            return;
        }
        double trafficBefore = traffic;
        long beginAt = SystemClock.elapsedRealtime();
        if (disconnectRequested) return;
        if (call("BeginQHYCCDLive", camera::beginLive, "LIVE_BEGIN") != 0) {
            abandon("Begin did not complete successfully");
            return;
        }
        live = true;
        lastLiveStart = new Bundle(data);
        initialTrialDeadline = trialCamera && !trialPassed ? beginAt + 5_000 : 0;
        if (disconnectRequested || detached) return; // The queued stop/detach owns the handle now.
        liveCause = data.getString("liveCause", "connect");
        liveInterruptedAt = data.getLong("interruptedAt");
        liveGain = data.getDouble("gain");
        liveOffset = data.getDouble("offset");
        traffic = detached ? Double.NaN : readTraffic();
        Bundle currentSettings = new Bundle();
        currentSettings.putDouble("exposure_setting_us", exposure);
        currentSettings.putDouble("gain_setting", liveGain);
        currentSettings.putDouble("offset_setting", liveOffset);
        currentSettings.putDouble("usb_traffic_setting", trafficTarget == TrafficSetting.UNAVAILABLE ? Double.NaN : trafficTarget);
        currentSettings.putDouble("usb_traffic_readback", traffic);
        reply(DIAGNOSTIC_VALUES, currentSettings);
        if (UsbTrace.ENABLED) trace.event("TRAFFIC", device, "source=begin_live before=" + trafficBefore
                + " after=" + traffic);
        String comparison = !Double.isFinite(trafficBefore) || !Double.isFinite(traffic) ? "unknown"
                : trafficBefore == traffic ? "unchanged" : "changed";
        log.add("Traffic BeginQHYCCDLive before=" + trafficBefore + " after=" + traffic
                + " comparison=" + comparison);
        if (trafficTarget != TrafficSetting.UNAVAILABLE && Double.isFinite(traffic)
                && !SdkControlRange.sameValue(trafficTarget, traffic)) {
            trafficResult(trafficTarget, null, false, "live_readback", AppText.get(R.string.traffic_mismatch), 0);
        }
        stalled = false;
        firstFrameAttempt = true;
        saveRequested = false;
        trial = SystemClock.elapsedRealtimeNanos();
        started = lastSample = beginAt;
        lastCpu = Process.getElapsedCpuTime();
        lastWorkerCpuNs = Debug.threadCpuTimeNanos();
        liveTiming.reset();
        lastSuccess = successes = failures = badFormat = consecutive = lastOk = lastFailures = 0;
        liveFrameStats.reset();
        publishDiagnosticFrames();
        lastPixelLog = lastMemory = lastFailureLog = lastFormatLog = 0;
        lastError = previousSize = 0;
        displayFps = 0;
        if (usesHalfPreview()) {
            updateViewport(data);
            zoomRevision = 0;
            appliedCenterRevision = 0;
            recordAppliedCenter(data);
            zoomDirty = false;
            if (debayerPreview != null) debayerPreview.resetFrame();
            lastDebayerLogMs = 0;
            configureDebayer(data, true);
        }
        stallAfter = exposureTimeout(exposure);
        liveExposureUs = exposure;
        exposureGraceUntil = 0;
        if (usesHalfPreview()) {
            PreviewGamma.Settings requested = readTone(data, previewGamma.settings());
            updateTone(requested.valid() ? requested : PreviewGamma.Settings.DEFAULTS, "start");
            verifyGamma = true;
        }
        sendLiveControlInfo();
        log.add("generation=" + generation + " trial=" + trial + " START traffic=" + traffic + " roi=" + roi + " color=" + color
                + " dimensions=" + w + "x" + h + " exposureUs=" + exposure);
        if (histogram != null) {
            histogram.visibility(histogramVisible, histogramEpoch);
            histogram.start();
        }
        log.add("RGB_HISTOGRAM_CONFIG trial=" + trial + " bayer="
                + (hasDetectedBayer() ? detectedBayer.outputName() : "UNKNOWN")
                + " width=" + w + " height=" + h + " sampleStride=16 intervalMs=1000"
                + " visible=" + histogramVisible + " available=" + (histogram != null));
        state(AppText.get(R.string.live_initial_frame), false);
        worker.post(poll);
        worker.postDelayed(sample, 1000);
    }

    private void getFrame() {
        if (!live || retiring || stalled || disconnectRequested) return;
        if (trafficChange != null && userStopRequested) return;
        if (detached) {
            abandon("USB detached before frame poll");
            return;
        }
        if (disconnectRequested) return;
        if (initialTrialDeadline != 0 && SystemClock.elapsedRealtime() >= initialTrialDeadline) {
            diagnostic("trial_first_frame", "failed", null, 5_000, "timeout");
            if (stop("trial_timeout")) {
                releaseHealthy();
                retire(AppText.get(R.string.trial_timeout));
            }
            return;
        }
        long callStarted = SystemClock.elapsedRealtimeNanos();
        int result = camera.getLiveFrame(buffer, metadata);
        long callEnded = SystemClock.elapsedRealtimeNanos();
        boolean valid = result == 0 && configuredFormat.matches(metadata);
        liveFrameStats.record(result, valid, callEnded);
        if (detached) {
            abandon("USB detached during frame poll");
            return;
        }
        if (trafficChange != null && (userStopRequested || disconnectRequested)) return;
        liveTiming.recordCall(callEnded - callStarted, callEnded, result, valid);
        if (firstFrameAttempt || (valid && successes == 0)) {
            if (!valid) diagnostic("first_frame_attempt", "observed", result, 0, "format_or_sdk_pending");
            log.add("ROI_FIRST_FRAME generation=" + generation + " formatGeneration=" + previewLease.generation()
                    + " trial=" + trial + " ret=" + result + " valid="
                    + valid
                    + (result == 0 ? " actual=" + Arrays.toString(metadata) : ""));
            firstFrameAttempt = false;
        }
        if (valid) {
            long now = SystemClock.elapsedRealtime();
            int size = configuredFormat.payloadBytes();
            successes++;
            if (trafficChange != null) {
                log.add("USB_TRAFFIC_FRAME token=" + trafficChange.token + " trial=" + trial
                        + " frame=" + successes + " " + frameFormat());
                finishTrafficChange(true, "FIRST_VALID_FRAME", 0);
                state("LIVE", true);
            }
            if (successes == 1) {
                diagnostic("live_first_frame", "ok", result, now - started, "format_matched");
                diagnosticSettings.sdkReadback("transfer_bits", metadata[2], 0L,
                        "GetQHYCCDLiveFrame", now);
                publishDiagnosticSettings();
                publishDiagnosticFrames();
                log.add("LIVE_START_CONFIRMED generation=" + generation + " formatGeneration="
                        + previewLease.generation() + " trial=" + trial + " cause=" + liveCause
                        + " interruptedMs=" + (liveInterruptedAt == 0 ? 0 : now - liveInterruptedAt));
                state("LIVE RAW" + configuredFormat.bits(), true);
                if (bitSwitchPending != 0) { bitSwitchPending = 0; bitResult(true); }
                Bundle format = new Bundle();
                format.putLong("first_frame_ms", now - started);
                format.putInt("frame_width_px", metadata[0]);
                format.putInt("frame_height_px", metadata[1]);
                format.putInt("frame_bits", metadata[2]);
                format.putInt("frame_channels", metadata[3]);
                format.putLong("frame_payload_bytes", size);
                format.putLong("acquired_frames", successes);
                reply(DIAGNOSTIC_VALUES, format);
            }
            consecutive = 0;
            lastSuccess = now;
            exposureGraceUntil = 0;
            if (histogram != null && histogram.due(now)) collectHistogram(now);
            if (lastPixelLog == 0 || now - lastPixelLog >= 1000 || saveRequested) {
                long crc = FrameDiagnostics.crc32(buffer, size);
                log.add("GetQHYCCDLiveFrame ret=0 FRAME_FORMAT_RECEIVED generation=" + generation
                        + " trial=" + trial + " frame=" + successes
                        + " acquired=" + Instant.now() + " acquiredUptimeMs=" + now
                        + " " + frameFormat() + String.format(Locale.ROOT, " crc32=%08x", crc));
                lastPixelLog = now;
            }
            if (ser != null) recordLiveFrame(now, callEnded);
            if (flatStack != null) readFlat(true, 0);
            if (saveRequested) save(size);
            if (usesHalfPreview()) cacheLatestRaw(size);
            if (!previewLease.inFlight() && preview != null) previewFrame(buffer, false);
            if (initialTrialDeadline != 0) {
                initialTrialDeadline = 0;
                if (stop("first_frame_trial")) {
                    trialPassed = true;
                    refreshRaw16Availability();
                    if (raw16Available) restoreLastFlat(capabilities.id());
                    diagnostic("trial_first_frame", "ok", result, now - started, "valid_raw8");
                    diagnostic("trial_raw16_eligibility", raw16Available ? "ok" : "unavailable",
                            null, 0, "sdk_raw16=" + capabilities.raw16().value()
                                    + " sensor=" + capabilities.color()
                                    + " bayer=" + (hasDetectedBayer() ? detectedBayer.outputName() : "none"));
                    state(AppText.get(R.string.trial_passed), true);
                    if (!reply(TRIAL_PASSED, new Bundle())) disconnect();
                }
                return;
            }
            worker.post(poll);
        } else {
            long now = SystemClock.elapsedRealtime();
            if (result == 0) {
                badFormat++;
                if (lastFormatLog == 0 || now - lastFormatLog >= 1000) {
                    log.add("GetQHYCCDLiveFrame format_mismatch ret=0 trial=" + trial + " actual " + frameFormat()
                             + " expected=" + w + "x" + h + "/" + configuredFormat.bits() + "bit/" + channels + "ch"
                            + " expectedPayload=" + configuredFormat.payloadBytes());
                    lastFormatLog = now;
                }
            } else {
                failures++;
                if (lastFailureLog == 0 || (consecutive == 0 && now - lastFailureLog >= 1000)) {
                    log.add("GetQHYCCDLiveFrame failure ret=" + result);
                    lastFailureLog = now;
                }
            }
            lastError = result;
            consecutive++;
            long gap = SystemClock.elapsedRealtime() - (lastSuccess == 0 ? started : lastSuccess);
            if (gap >= stallAfter && (now >= exposureGraceUntil)) {
                if (bitSwitchPending != 0 && successes == 0) {
                    var resume = snapshot(lastLiveStart);
                    if (stop("capture_depth_timeout")) rollbackCaptureBits(resume, "first_frame_timeout");
                    else if (!retiring) abandon(AppText.get(R.string.capture_depth_failed));
                    return;
                }
                if (ser != null) { closeSer(); saving.set(false); publishSaving(); }
                if (flatStack != null) { flatStack = null; flatResult = AppText.get(R.string.flat_frames); }
                stalled = true;
                publishDiagnosticFrames();
                diagnostic("live_frame_stall", "failed", result, gap, "consecutive_errors");
                if (histogram != null) histogram.stop();
                log.add("trial=" + trial + " STALL gapMs=" + gap + " no automatic restart; poll drained");
                finishTrafficChange(false, "FIRST_FRAME_TIMEOUT", R.string.traffic_resume_failed);
                cancelPendingCapture("RAW8 stream stalled");
                state(AppText.get(R.string.live_stalled), false);
            } else {
                worker.postDelayed(poll, RETRY_MS);
            }
        }
    }

    private boolean allocationFits(FrameFormat format, long sdkBytes) {
        return allocationFits(format, sdkBytes, 0);
    }

    private boolean allocationFits(FrameFormat format, long sdkBytes, long pendingBytes) {
        if (previewLayout == null) return false;
        var manager = getSystemService(ActivityManager.class);
        var memory = new ActivityManager.MemoryInfo();
        if (manager != null) manager.getMemoryInfo(memory);
        var process = new Debug.MemoryInfo();
        Debug.getMemoryInfo(process);
        long retained = pendingBytes + (buffer == null ? 0L : buffer.capacity())
                + (latestRaw == null ? 0L : latestRaw.capacity())
                + (debayerPreview == null ? 0L : debayerPreview.allocatedBytes());
        memoryBudget = CaptureMemoryBudget.assess(format.width(), format.height(), format.bits(), format.channels(),
                sdkBytes, format.bayer() != null, previewLayout.width(), previewLayout.height(), retained,
                memory.availMem, (long) process.getTotalPss() * 1024, manager == null || memory.lowMemory);
        boolean permitted = !trialCamera || memoryBudget.allowed();
        diagnostic("memory_budget", permitted ? "observed" : "blocked", sdkBytes > 0 ? (int) sdkBytes : null, 0,
                "peakBytes=" + memoryBudget.peak() + " budgetBytes=" + memoryBudget.budget()
                        + " result=" + memoryBudget.result());
        Bundle allocation = new Bundle();
        allocation.putLong("sdk_request_bytes", sdkBytes);
        if (memoryBudget.peak() >= 0) allocation.putLong("memory_peak_bytes", memoryBudget.peak());
        allocation.putLong("memory_budget_bytes", memoryBudget.budget());
        allocation.putString("buffer_state", permitted ? "accepted" : memoryBudget.result());
        reply(DIAGNOSTIC_VALUES, allocation);
        return permitted;
    }

    private void collectHistogram(long now) {
        Bundle result = histogram.collect(buffer, w, h, monochrome() ? null : detectedBayer.output(), now, successes, trial,
                live ? configuredFormat.bits() : 8);
        if (result == null) {
            histogram.stop();
            log.add("RGB_HISTOGRAM_STOP trial=" + trial + " reason=invalid_raw_buffer");
            return;
        }
        int[] bins = result.getIntArray("bins");
        int count = result.getInt("cells");
        if (monochrome()) Log.i("QHYStage3", "camera MONO_HISTOGRAM_STATS trial=" + trial + " frame=" + successes
                + " samples=" + count + " saturated=" + bins[255]);
        else Log.i("QHYStage3", "camera RGB_HISTOGRAM_STATS trial=" + trial + " frame=" + successes
                + " bayer=" + detectedBayer.outputName() + " sampleCountR=" + count
                + " sampleCountG=" + 2 * count + " sampleCountB=" + count
                + " saturatedR=" + bins[255] + " saturatedG=" + bins[511] + " saturatedB=" + bins[767]
                + " saturationRateR=" + HistogramUpdate.saturation(bins[255], count)
                + " saturationRateG=" + HistogramUpdate.saturation(bins[511], 2 * count)
                + " saturationRateB=" + HistogramUpdate.saturation(bins[767], count)
                + " rawUnchanged=read_only");
        result.putLong("sentNs", SystemClock.elapsedRealtimeNanos());
        if (!reply(HISTOGRAM, result)) histogram.stop();
    }

    private String frameFormat() {
        FrameFormat received = configuredFormat.received(metadata);
        return (received == null ? "metadata=" + Arrays.toString(metadata) + " payload=unknown" : received.summary())
                + " frameMetadata=dimensions_bits_channels roiBinReadMode=from_configuration";
    }

    private void updateViewport(Bundle data) {
        zoomScale = data.getDouble("zoomScale", ZoomViewport.MIN_SCALE);
        zoomX = Math.max(0, Math.min(w - 1, data.getInt("rawX", w / 2)));
        zoomY = Math.max(0, Math.min(h - 1, data.getInt("rawY", h / 2)));
        zoomViewport = createViewport();
    }

    private ZoomViewport createViewport() {
        return ZoomViewport.centered(zoomScale, zoomX, zoomY, w, h, previewLayout.width(), previewLayout.height());
    }

    private void applyZoom(Bundle data) {
        long revision = data.getLong("zoomRevision");
        if ((live || serLive()) && !stalled && !detached && data.getLong("trial") == trial && usesHalfPreview()
                && revision > zoomRevision
                && PreviewLease.matches(data.getLong(FORMAT_GENERATION), previewLease.generation())) {
            updateViewport(data);
            zoomRevision = revision;
            recordAppliedCenter(data);
            zoomDirty = true;
            configureDebayer(data, false);
        }
        Bundle reply = new Bundle();
        reply.putLong("zoomRevision", revision);
        reply.putLong("trial", data.getLong("trial"));
        reply.putLong(FORMAT_GENERATION, data.getLong(FORMAT_GENERATION));
        reply(ZOOM_ACK, reply);
        renderPendingZoom();
    }

    private void recordAppliedCenter(Bundle data) {
        long centerRevision = data.getLong("centerRevision");
        if (centerRevision <= appliedCenterRevision) return;
        appliedCenterRevision = centerRevision;
        log.addAsync("ZOOM_CENTER_APPLIED centerRevision=" + centerRevision + " zoomRevision=" + zoomRevision
                + " rawX=" + data.getInt("rawX") + " rawY=" + data.getInt("rawY")
                + " scale=" + zoomViewport.scale() + " sourceRect=" + zoomViewport.sourceRect()
                + " appliedNs=" + SystemClock.elapsedRealtimeNanos() + " trial=" + trial);
    }

    private void renderPendingZoom() {
        // A failed SDK acquisition may overwrite its buffer. Zoom reuses the last valid snapshot.
        if (zoomDirty && !previewLease.inFlight() && preview != null && live && trafficChange == null && !stalled && !detached
                && latestRaw != null && previousSize == configuredFormat.payloadBytes()) {
            previewFrame(latestRaw, true);
        }
    }

    private void configureDebayer(Bundle data, boolean starting) {
        PreviewDisplayMode requested = PreviewDisplayMode.requested(data.getBoolean("previewColor"));
        PreviewDisplayMode applied = requested.applied(hasDetectedBayer());
        PreviewDisplayMode previous = appliedDisplayMode;
        appliedDisplayMode = applied;
        long modeAt = SystemClock.elapsedRealtime();
        if (!starting) diagnosticSettings.userRequest("display_mode", requested.logName(), modeAt);
        diagnosticSettings.applicationState("display_mode", requested.logName(), applied.logName(), modeAt);
        publishDiagnosticSettings();
        if (hasDetectedBayer()) {
            debayerPreview.autoPattern = detectedBayer.output();
            debayerPreview.color = applied == PreviewDisplayMode.COLOR;
        }
        if (starting) {
            String pattern = detectedBayer == null ? "UNKNOWN" : detectedBayer.outputName();
            String source = detectedBayer == null ? "UNKNOWN" : detectedBayer.source().name();
            log.add("DEBAYER_CONFIG bayer=" + pattern + " evidence=" + source
                    + " roi=" + configuredFormat.roi() + " input=RAW" + configuredFormat.bits()
                    + "/1ch sdkDebayer=false"
                    + " method=" + (hasDetectedBayer() ? "BILINEAR implementation=CPP_NATIVE" : "disabled reason=phase_unknown")
                    + " trial=" + trial);
        }
        if (starting || previous != applied) {
            log.add("DISPLAY_MODE requested=" + requested.logName() + " applied=" + applied.logName()
                    + " previous=" + previous.logName() + " frame=" + successes + " trial=" + trial);
            verifyGamma = true;
        }
    }

    private void previewFrame(ByteBuffer raw, boolean cached) {
        if (crop == null) return;
        // Verify the capture input, not the 8-bit display conversion of RAW16.
        ByteBuffer captureRaw = raw;
        if (live && configuredFormat.bits() == 16) {
            if (live16Display == null || live16Display.capacity() != w * h) live16Display = ByteBuffer.allocateDirect(w * h);
            if (flatDisplay && flatMaster != null && flatMaster.matches(flatKey()))
                flatPreviewApplier().display16(raw, live16Display, 8);
            else if (!DebayerPreview.display16(raw, live16Display, w * h, 8)) return;
            raw = live16Display;
        } else if (live && flatDisplay && flatMaster != null && flatMaster.matches(flatKey())) {
            if (flatPreviewBuffer == null || flatPreviewBuffer.capacity() < configuredFormat.payloadBytes()) {
                try {
                    flatPreviewBuffer = ByteBuffer.allocateDirect(configuredFormat.payloadBytes());
                } catch (OutOfMemoryError e) {
                    flatDisplay = false;
                    flatResult = AppText.get(R.string.flat_mem);
                    publishSaving();
                    return;
                }
            }
            flatPreviewApplier().display8(raw, flatPreviewBuffer);
            raw = flatPreviewBuffer;
        }
        boolean half = usesHalfPreview();
        boolean zoom = half;
        boolean checkRaw = half && verifyGamma;
        long zoomProcessUs = 0;
        boolean debayered = zoom && (hasDetectedBayer());
        long now = debayered ? SystemClock.elapsedRealtime() : 0;
        long before = checkRaw ? gammaRawChecksum(captureRaw) : 0;
        long previewStart = SystemClock.elapsedRealtimeNanos();
        long previewCpuStart = Debug.threadCpuTimeNanos();
        if (debayered) {
            if (!debayerPreview.render(raw, mapped, zoomViewport, successes, previewGamma.lut(),
                    colorLut)) {
                if (lastDebayerLogMs == 0 || now - lastDebayerLogMs >= 1000) {
                    log.add("DEBAYER_RENDER_ERROR frame=" + successes + " trial=" + trial);
                    lastDebayerLogMs = now;
                }
                return;
            }
            zoomProcessUs = debayerPreview.processUs[1];
            if (zoomDirty || checkRaw || lastDebayerLogMs == 0 || now - lastDebayerLogMs >= 1000) {
                log.add("DEBAYER_RENDER inputPx=" + w + "x" + h + " outputPx=" + w + "x" + h
                        + " processUs=" + debayerPreview.processUs[0]
                        + " zoomUs=" + zoomProcessUs + " gammaUs=" + debayerPreview.processUs[2]
                        + " rgbReused=" + debayerPreview.reusedRgb + " frame=" + successes + " trial=" + trial);
                lastDebayerLogMs = now;
                if (debayerPreview.color && colorLut != null) {
                    log.add("COLOR_RENDER bayer=" + detectedBayer.outputName() + " profile=normalized_fixed_rgb"
                            + " gains=" + FixedRgbPreview.COEFFICIENTS + " colorGammaUs=" + debayerPreview.processUs[2]
                            + " frame=" + successes + " trial=" + trial);
                }
            }
        } else if (zoom) {
            long start = SystemClock.elapsedRealtimeNanos();
            try {
                zoomResampler.render(raw, zoomViewport, preview, previewGamma.lut());
            } catch (OutOfMemoryError e) {
                notice(AppText.get(R.string.preview_work_failed));
                return;
            }
            zoomProcessUs = (SystemClock.elapsedRealtimeNanos() - start) / 1000;
        } else {
            crop.copyArgb(raw, w, channels, preview);
        }
        liveTiming.recordPreview(SystemClock.elapsedRealtimeNanos() - previewStart,
                Debug.threadCpuTimeNanos() - previewCpuStart);
        Bundle data = new Bundle();
        data.putBoolean("half", half);
        data.putInt("w", previewLayout.width());
        data.putInt("h", previewLayout.height());
        data.putInt("viewWidth", previewLayout.viewWidth());
        data.putInt("viewHeight", previewLayout.viewHeight());
        data.putInt("sourceWidth", w);
        data.putInt("sourceHeight", h);
        data.putLong("frameSequence", successes);
        data.putInt("cropX", half ? 0 : crop.x);
        data.putInt("cropY", half ? 0 : crop.y);
        if (half) data.putInt("gamma", previewGamma.setting());
        if (zoom) {
            data.putDouble("zoomScale", zoomViewport.scale());
            data.putDouble("zoomLeft", zoomViewport.left());
            data.putDouble("zoomTop", zoomViewport.top());
            data.putDouble("zoomWidth", zoomViewport.width());
            data.putDouble("zoomHeight", zoomViewport.height());
            data.putLong("zoomRevision", zoomRevision);
            data.putLong("zoomProcessUs", zoomProcessUs);
            data.putLong("zoomFrame", successes);
            data.putLong("zoomTrial", trial);
            data.putBoolean("zoomCached", cached);
            if (debayered) {
                data.putBoolean("debayered", true);
                data.putString("displayMode", debayerPreview.mode());
                data.putLong("debayerUs", debayerPreview.processUs[0]);
                data.putLong("gammaUs", debayerPreview.processUs[2]);
            } else {
                data.putString("displayMode", appliedDisplayMode.logName());
            }
        }
        if (++frameToken == 0) ++frameToken;
        data.putInt("token", frameToken);
        if (reply(FRAME, data)) {
            previewLease.sent(frameToken);
            if (zoom) zoomDirty = false;
            if (checkRaw) {
                long after = gammaRawChecksum(captureRaw);
                log.add("PREVIEW_GAMMA_APPLIED gamma=" + previewGamma.setting() / 100.0
                        + " frame=" + successes + " trial=" + trial + " rawUnchanged=" + (before == after)
                        + " crcBefore=" + Long.toHexString(before) + " crcAfter=" + Long.toHexString(after));
                verifyGamma = false;
            }
        }
    }

    private long gammaRawChecksum(ByteBuffer raw) {
        ByteBuffer pixels = raw.duplicate();
        pixels.position(0);
        pixels.limit(configuredFormat.payloadBytes());
        gammaCrc.reset();
        gammaCrc.update(pixels);
        return gammaCrc.getValue();
    }

    private Ser16 ser;
    private Ser16 closingDriveWriter;
    private boolean serFlatActive;
    private Flat16 flatMaster;
    private String flatCalibrationFile = "";
    private boolean flatDisplay;
    private String flatCameraId = "";
    private static final String FLAT_ENABLED = "apply_last_flat";

    private AtomicFile lastFlatFile() {
        String file = trialCamera ? "last-flat-" + java.util.UUID.nameUUIDFromBytes(
                flatCameraId.getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".v1" : "last-flat.v1";
        return new AtomicFile(new File(getNoBackupFilesDir(), file));
    }

    private String flatEnabledKey() {
        return trialCamera ? FLAT_ENABLED + ":" + flatCameraId : FLAT_ENABLED;
    }

    private android.content.SharedPreferences flatPrefs() {
        return getSharedPreferences("flat_reuse", MODE_PRIVATE);
    }

    private void restoreLastFlat(String sdkId) {
        if (sdkId == null || sdkId.isBlank()) return;
        flatCameraId = device.getVendorId() + ":" + device.getProductId() + ":" + sdkId;
        try (var in = new BufferedInputStream(lastFlatFile().openRead())) {
            Flat16.Cached last = Flat16.load(in, flatCameraId);
            if (last == null) return;
            flatMaster = last.master();
            flatCalibrationFile = last.png();
            flatDisplay = flatPrefs().getBoolean(flatEnabledKey(), false);
            flatResult = AppText.get(R.string.flat_restored);
            log.add("FLAT16_RESTORED enabled=" + flatDisplay);
        } catch (FileNotFoundException missing) {
            // Nothing has been captured in this version yet.
        } catch (IOException | RuntimeException | OutOfMemoryError invalid) {
            log.add("FLAT16_RESTORE_FAILED " + invalid.getClass().getSimpleName());
        }
    }

    private boolean persistLastFlat(Flat16 master, String cameraId, String png) {
        if (cameraId.isEmpty()) return false;
        AtomicFile cache = lastFlatFile();
        FileOutputStream out = null;
        try {
            out = cache.startWrite();
            master.save(out, cameraId, png);
            cache.finishWrite(out);
            return true;
        } catch (IOException | RuntimeException | OutOfMemoryError failure) {
            if (out != null) cache.failWrite(out);
            cache.delete(); // Never automatically use the older flat after a failed replacement.
            log.add("FLAT16_CACHE_FAILED " + failure.getClass().getSimpleName());
            return false;
        }
    }
    private Flat16.Applier flatDisplayApplier;
    private ByteBuffer flatPreviewBuffer;
    private String flatDrive = "";

    private Flat16.Applier flatPreviewApplier() {
        if (flatDisplayApplier == null) flatDisplayApplier = flatMaster.new Applier();
        return flatDisplayApplier;
    }

    private void setFlatDisplay(boolean enabled) {
        if (ser != null || flatMaster == null || !flatMaster.matches(flatKey())) return;
        flatDisplay = enabled;
        if (!flatPrefs().edit().putBoolean(flatEnabledKey(), enabled).commit())
            log.add("FLAT16_TOGGLE_STORE_FAILED");
        publishSaving();
        if (debayerPreview != null) debayerPreview.resetFrame();
        if (live && previousSize > 0) {
            zoomDirty = true;
            renderPendingZoom();
        }
    }
    private Flat16.Stack flatStack;
    private int flatWarmup;
    private long flatPreviousCrc;
    private String flatResult = "";

    private int serColor() {
        if (monochrome()) return 0;
        if (configuredFormat.bayer() == null) return -1;
        return switch (configuredFormat.bayer()) {
            case RGGB -> 8;
            case GRBG -> 9;
            case GBRG -> 10;
            case BGGR -> 11;
        };
    }

    private Flat16.Key flatKey() {
        if (configuredFormat == null || channels != 1 || (trialCamera && !trialPassed)
                || configuredFormat.roi() == null || configuredFormat.readMode() == null
                || (long)w * h > Flat16.MAX_PIXELS) return null;
        int color = serColor();
        if (color < 0) return null;
        FrameFormat.Rect roi = configuredFormat.roi();
        return new Flat16.Key(w, h, roi.x(), roi.y(), configuredFormat.binX(), configuredFormat.binY(),
                configuredFormat.readMode(), color);
    }

    private void writeFlatState(Bundle data) {
        Flat16.Key key = flatKey();
        boolean ready = key != null && flatMaster != null && flatMaster.matches(key);
        data.putBoolean("flatAvailable", key != null);
        data.putBoolean("flatReady", ready);
        data.putBoolean("flatChecked", ready && flatDisplay);
        data.putBoolean("serFlatActive", serFlatActive);
        data.putString("flatResult", flatMaster != null && !ready && !saving.get()
                ? AppText.get(R.string.flat_mismatch)
                : !flatResult.isEmpty() ? flatResult
                : AppText.get(trialPassed && !raw16Available ? R.string.trial_raw16_unavailable
                            : ready ? R.string.flat_ready : R.string.flat_idle));
    }

    private void setupFlat(Bundle data) {
        Flat16.Key key = flatKey();
        String drive = data.getString("serTree", "");
        if (key == null || drive.isEmpty()) {
            flatResult = AppText.get(key == null ? R.string.flat_format : R.string.flat_drive_required);
            publishSaving();
            return;
        }
        try {
            flatStack = new Flat16.Stack(key);
        } catch (OutOfMemoryError e) {
            flatResult = AppText.get(R.string.flat_mem);
            publishSaving();
            return;
        }
        flatDrive = drive;
        log.add("FLAT16_REQUEST key=" + key + " exposureUs=" + liveExposureUs
                + " gain=" + liveGain + " offset=" + liveOffset);
        flatWarmup = 2;
        flatPreviousCrc = -1;
        pendingStillDrive = "";
        flatResult = AppText.get(R.string.flat_progress, 0);
        saving.set(true);
        publishSaving();
        stillDeadline = SystemClock.elapsedRealtime() + 2 * exposureTimeout(liveExposureUs);
    }

    private void readFlat(boolean valid, int ret) {
        ByteBuffer flatRaw = live ? buffer : stillBuffer;
        FrameFormat flatFormat = live ? configuredFormat : stillFormat;
        String failure = "";
        if (ret == 0 && !valid && (!trialCamera || stillAcceptedFrame)) {
            failure = AppText.get(R.string.flat_format);
        } else if (valid && flatWarmup > 0) {
            flatWarmup--;
        } else if (valid) {
            try {
                long crc = FrameDiagnostics.crc32(flatRaw, flatFormat.payloadBytes());
                if (crc != flatPreviousCrc) {
                    flatStack.add(flatRaw, flatFormat.bits());
                    flatPreviousCrc = crc;
                    int count = flatStack.count;
                    if (count == Flat16.FRAMES) {
                        Flat16 candidate = flatStack.buildFlat();
                        byte[] mosaic = flatStack.averageRaw(flatFormat.bits());
                        log.add("FLAT16_OK frames=" + count + " key=" + flatStack.key
                                + " exposureUs=" + liveExposureUs + " pedestal=not_subtracted");
                        exportFlat(candidate, mosaic, flatFormat, flatStack.key.pattern(), flatDrive);
                        flatStack = null;
                        return;
                    }
                    flatResult = AppText.get(R.string.flat_progress, count);
                    stillDeadline = SystemClock.elapsedRealtime() + 2 * exposureTimeout(liveExposureUs);
                    publishSaving();
                }
            } catch (Flat16.Rejected e) {
                int message = switch (e.problem) {
                    case FLAT_DIM -> R.string.flat_dim;
                    case FLAT_CLIPPED -> R.string.flat_clip;
                    case FLAT_UNEVEN -> R.string.flat_uneven;
                    case LIGHT_CHANGED -> R.string.flat_unstable;
                };
                failure = AppText.get(message);
            } catch (OutOfMemoryError e) {
                failure = AppText.get(R.string.flat_mem);
            }
        }
        if (failure.isEmpty() && SystemClock.elapsedRealtime() >= stillDeadline)
            failure = AppText.get(R.string.flat_frames);
        if (!failure.isEmpty()) {
            flatStack = null;
            flatResult = failure;
            saving.set(false);
            publishSaving();
            notice(failure);
        }
    }
    private void exportFlat(Flat16 candidate, byte[] mosaic, FrameFormat format, int color, String drive) {
        var when = Instant.now();
        var zone = java.time.ZoneId.systemDefault();
        String day = CaptureSaveLayout.folder(when, zone);
        String pattern = switch (color) {
            case 8 -> "RGGB"; case 9 -> "GRBG"; case 10 -> "GBRG"; case 11 -> "BGGR"; default -> "MONO";
        };
        String name = "FLAT_" + when.toEpochMilli() + "_" + pattern + "_" + format.width()
                + "x" + format.height() + "_RAW" + format.bits() + "_" + Flat16.FRAMES + "avg.png";
        flatResult = AppText.get(R.string.flat_saving);
        String cameraId = flatCameraId;
        boolean wasEnabled = flatDisplay;
        Thread writer = new Thread(() -> {
            boolean saved = false;
            try {
                new SerTree(getContentResolver(), android.net.Uri.parse(drive), day, "flat")
                        .writeFlat(name, mosaic, format);
                saved = true;
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
                log.add("FLAT16_EXPORT_FAILED " + e.getClass().getSimpleName() + " " + e.getMessage());
            }
            boolean ok = saved;
            String png = ok ? day + "/flat/" + name : "";
            boolean stateSaved = flatPrefs().edit().putBoolean(flatEnabledKey(), wasEnabled).commit();
            boolean retained = persistLastFlat(candidate, cameraId, png) && stateSaved;
            worker.post(() -> {
                writerActive = false;
                saving.set(false);
                if (retiring) return;
                if (terminalAfterWrite != null) {
                    retire(terminalAfterWrite);
                } else if (disconnecting) {
                    retire(AppText.get(R.string.capture_ended));
                } else {
                    flatMaster = candidate;
                    flatCalibrationFile = png;
                    flatDisplayApplier = null;
                    if (debayerPreview != null) debayerPreview.resetFrame();
                    flatResult = ok ? AppText.get(R.string.flat_saved, flatCalibrationFile)
                            : AppText.get(R.string.flat_unsaved_usable);
                    if (!retained) flatResult += " " + AppText.get(R.string.flat_reuse_failed);
                    if (ok) log.add("FLAT16_EXPORT_OK " + flatCalibrationFile);
                    log.add("FLAT16_READY match=" + candidate.matches(flatKey()) + " pngSaved=" + ok
                            + " current=" + flatKey());
                    publishSaving();
                }
            });
        }, "Flat16-SSD");
        writer.start();
        writerActive = true;
        publishSaving();
    }

    private boolean displayRecordingFrame() {
        if (serFlatActive && flatMaster != null) {
            flatPreviewApplier().display16(stillBuffer, buffer, serRange.shift);
            return true;
        }
        return DebayerPreview.display16(stillBuffer, buffer, w * h, serRange.shift);
    }

    private boolean serLive() { return ser != null && stillLive && !retiring; }
    private long serCrc;
    private int serDuplicates, lastSerWritten;
    private long nextSerStatus;
    private final CaptureSaveLayout.CaptureFps serCaptureFps = new CaptureSaveLayout.CaptureFps();
    private String pendingStillDrive = "";
    private SerRange serRange;

    private SerRecordingInfo.Settings recordedSettings() {
        return new SerRecordingInfo.Settings(liveExposureUs, liveGain, liveOffset, traffic);
    }

    private String closeSer() {
        if (ser == null) return "";
        ser.repeats(serDuplicates);
        String result = ser.stop() + " / repeat " + serDuplicates;
        if (ser.settingsFailed) result += " / " + AppText.get(R.string.ser_settings_write_failed);
        if (ser.writerRunning()) closingDriveWriter = ser;
        ser = null;
        serFlatActive = false;
        log.add(result);
        return result;
    }

    private void requestSave(Bundle data) {
        if (data.getBoolean("serStop")) {
            if (ser != null) {
                String result = closeSer();
                saving.set(false);
                notice(result);
            }
            publishSaving();
            return;
        }
        int bits = data.getInt("saveBits");
        if (closingDriveWriter != null) {
            if (closingDriveWriter.writerRunning()) {
                publishSaving();
                notice(AppText.get(R.string.ssd_remove_busy));
                return;
            }
            closingDriveWriter = null;
        }
        if (!canCapture() || bits != configuredFormat.bits()
                || !PreviewLease.matches(data.getLong(FORMAT_GENERATION), previewLease.generation())) {
            log.add("SAVE_REJECT bits=" + bits + " generation=" + generation);
            publishSaving();
            if (data.getBoolean("serStart")) notice(AppText.get(!raw16Available ? R.string.ser_raw16_required
                    : saving.get() ? R.string.ser_capture_busy : R.string.ser_live_required));
            return;
        }
        if (trialCamera && bits == 16) {
            FrameFormat candidate = raw16Format();
            long pixels = (long) w * h;
            long extra = data.getBoolean("serStart") ? pixels * 6
                    : data.getBoolean("flatCapture") ? pixels * 8 : 0;
            if (candidate == null || !allocationFits(candidate, candidate.payloadBytes(), extra)) {
                String reason = AppText.get(R.string.trial_raw16_memory);
                if (data.getBoolean("flatCapture")) flatResult = reason;
                publishSaving();
                notice(reason);
                return;
            }
        }
        if (data.getBoolean("flatCapture")) {
            setupFlat(data);
            return;
        }
        String tree = data.getString("serTree", "");
        if (tree.isEmpty()) {
            publishSaving();
            notice(AppText.get(R.string.capture_drive_required));
            return;
        }
        if (data.getBoolean("serStart")) {
            int color = serColor();
            if (color < 0) {
                notice("SER16: Bayer配列不明");
                publishSaving();
                return;
            }

            boolean applyFlat = data.getBoolean("applyFlat");
            if (applyFlat && (flatMaster == null || !flatMaster.matches(flatKey()))) {
                flatResult = AppText.get(R.string.flat_mismatch);
                publishSaving();
                notice(flatResult);
                return;
            }
            try {
                Instant now = Instant.now();
                var zone = java.time.ZoneId.systemDefault();
                String day = CaptureSaveLayout.folder(now, zone);
                FrameFormat.Rect roi = configuredFormat.roi();
                Integer readMode = configuredFormat.readMode();
                SerRecordingInfo info = new SerRecordingInfo(now, zone, AppText.get(R.string.release_version),
                        capabilities.model(), applyFlat ? flatCalibrationFile : "", applyFlat,
                        roi.x(), roi.y(), configuredFormat.binX(), configuredFormat.binY(),
                        readMode == null ? -1 : readMode, recordedSettings());
                ser = new Ser16(new SerTree(getContentResolver(), android.net.Uri.parse(tree), day),
                        w, h, color, applyFlat ? flatMaster : null, info, bits);
                serFlatActive = applyFlat;
                nextSerStatus = 0;
                serCaptureFps.reset();
                serDuplicates = 0;
                serRange = new SerRange();
                log.add("SER16 driveDay=" + day + " file=" + ser.filename() + " ColorID=" + color);
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
                publishSaving();
                log.add("SER_START_FAILED " + e);
                notice(AppText.get(e instanceof OutOfMemoryError ? R.string.ser_memory_error : R.string.ser_drive_error));
                return;
            }
        }
        pendingStillDrive = ser == null ? tree : "";
        log.add("SAVE_REQUEST bits=" + bits + " trial=" + trial + " roi=" + configuredFormat.roi());
        saving.set(true);
        publishSaving();
        if (ser == null) saveRequested = true;
    }

    private void recordLiveFrame(long now, long acquiredNs) {
        if (!ser.error.isEmpty()) {
            String result = closeSer();
            saving.set(false);
            publishSaving();
            notice(result);
            return;
        }
        Instant acquired = Instant.now();
        ser.settingsChanged(acquired, ser.written, recordedSettings());
        ser.offer(buffer, acquired);
        serCaptureFps.record(acquiredNs);
        if (now >= nextSerStatus) {
            notice(String.format(Locale.ROOT, "SER%d REC %d frames / drop %d / fps %.1f",
                    ser.bits, ser.written, ser.dropped, serCaptureFps.fps()));
            nextSerStatus = now + 500;
        }
    }

    private void publishSaving() {
        Bundle saved = new Bundle();
        saved.putBoolean("roiSaving", saving.get());
        saved.putBoolean("serRecording", ser != null);
        writeFlatState(saved);
        reply(ROI_SAVING, saved);
    }

    private void cancelPendingCapture(String reason) {
        saveRequested = false;
        if (!saving.get() || writerActive) return;
        log.add("SAVE_RESULT bits=" + (stillResume == null ? 8 : 16)
                + " raw=false png=false complete=false error=" + reason);
        saving.set(false);
    }

    private void save(int size) {
        saveRequested = false;
        try {
            byte[] pixels = new byte[size];
            copyPayload(pixels);
            if (flatDisplay && flatMaster != null && flatMaster.matches(flatKey()))
                flatMaster.new Applier().apply(ByteBuffer.wrap(pixels), configuredFormat.bits());
            writeFrame(pixels, configuredFormat, new FrameFiles.Capture(Instant.now(), capabilities.model(),
                    liveExposureUs, liveGain, liveOffset, trial, successes, monochrome(),
                    trialCamera && capabilities.color() == CameraCapabilities.Color.COLOR && !hasDetectedBayer()));
        } catch (OutOfMemoryError e) {
            saving.set(false);
            publishSaving();
            notice(AppText.get(R.string.save_buffer_failed));
        }
    }

    private void writeFrame(byte[] pixels, FrameFormat format, FrameFiles.Capture shot) {
        long writeAt = SystemClock.elapsedRealtime();
        String tree = pendingStillDrive;
        pendingStillDrive = "";
        FrameFiles.DriveExport drive = (id, raw, png, marker) -> {
            String day = CaptureSaveLayout.folder(shot.utc(), java.time.ZoneId.systemDefault());
            new SerTree(getContentResolver(), android.net.Uri.parse(tree), day).copyStill(id, raw, png, marker);
            return day;
        };
        FrameFiles.save(this, pixels, format, shot, log::addAsync, drive, result -> worker.post(() -> {
            writerActive = false;
            saving.set(false);
            Bundle saved = new Bundle();
            saved.putBoolean("raw_saved", result.complete() && result.raw());
            saved.putBoolean("png_saved", result.complete() && result.png());
            reply(DIAGNOSTIC_VALUES, saved);
            diagnostic("image_save", result.complete() ? "ok" : "failed", null,
                    SystemClock.elapsedRealtime() - writeAt, "");
            log.add("SAVE_RESULT bits=" + format.bits() + " shotId=" + result.id() + " raw=" + result.raw()
                    + " png=" + result.png() + " complete=" + result.complete()
                    + " durationMs=" + (SystemClock.elapsedRealtime() - writeAt) + " error=" + result.error());
            if (retiring) return;
            if (terminalAfterWrite != null) {
                retire(terminalAfterWrite);
            } else if (disconnecting) {
                retire(AppText.get(R.string.capture_ended) + " / " + saveMessage(result));
            } else {
                publishSaving();
                notice(saveMessage(result));
            }
        }));
        writerActive = true;
    }

    private String saveMessage(FrameFiles.Result result) {
        if (!result.driveError().isEmpty())
            return AppText.get(R.string.capture_drive_export_failed, result.driveError());
        if (!result.driveFolder().isEmpty())
            return AppText.get(R.string.capture_drive_saved, result.driveFolder(), result.id());
        if (result.complete()) return AppText.get(R.string.save_success_path, result.id());
        log.addAsync(result.message());
        return AppText.get(R.string.save_failed);
    }

    private FrameFormat raw16Format() {
        if (configuredFormat == null) return null;
        return FrameFormat.packed(w, h, 16, 1, configuredFormat.roi(),
                configuredFormat.binX(), configuredFormat.binY(), configuredFormat.bayer(),
                configuredFormat.bayerBasis(), configuredFormat.readMode());
    }

    private void startStill(Bundle display) {
        stillResume = snapshot(display);
        stillResume.putString("liveCause", "raw16_restore");
        stillStarted = SystemClock.elapsedRealtime();
        stillResume.putLong("interruptedAt", stillStarted);
        if (!stop("raw16") || disconnectRequested) return;
        int ret = call("SetQHYCCDBitsMode(16)", () -> camera.setCaptureBits(16));
        long bitsAt = SystemClock.elapsedRealtime();
        diagnosticSettings.userRequest("transfer_bits", 16, bitsAt);
        diagnosticSettings.sdkSetting("transfer_bits", 16, ret, "SetQHYCCDBitsMode", "raw16_transition", bitsAt);
        publishDiagnosticSettings();
        log.add("RAW16_CONFIG ret=" + ret + " generation=" + generation + " roi=" + configuredFormat.roi()
                + " stream=temporary_live byteOrder=little-endian");
        if (disconnectRequested) return;
        if (ret != 0 || !present() || !restoreParameters(stillResume, "raw16")) {
            finishStill(null, AppText.get(R.string.raw16_config_failed));
            return;
        }
        if (trialCamera) {
            int colorFlag = camera.controlAvailable(59); // CAM_IS_COLOR
            int bayerFlag = monochrome() ? 0 : camera.controlAvailable(20); // CAM_COLOR
            if (!Raw16Samples.trialLayoutUnchanged(monochrome(),
                    detectedBayer == null ? null : detectedBayer.sensor(), colorFlag, bayerFlag)) {
                diagnostic("trial_raw16_layout", "blocked", null, 0,
                        "color=" + colorFlag + " bayer=" + bayerFlag);
                finishStill(null, AppText.get(R.string.trial_raw16_layout));
                return;
            }
        }
        stillFormat = raw16Format();
        long length = camera.getMemoryLength();
        if (stillFormat == null || !stillFormat.allowsStillSdkBytes(length) || !allocationFits(stillFormat, length)) {
            finishStill(null, AppText.get(R.string.raw16_buffer_invalid) + length);
            return;
        }
        stillFormat = stillFormat.withGenerations(generation, previewLease.generation());
        log.add("RAW16_BUFFER sdkBytes=" + length + " " + stillFormat.summary());
        try {
            stillBuffer = camera.allocateStillBuffer((int) length);
        } catch (OutOfMemoryError e) {
            finishStill(null, AppText.get(R.string.raw16_buffer_failed));
            return;
        }
        if (stillBuffer == null) {
            finishStill(null, AppText.get(R.string.raw16_buffer_failed));
            return;
        }
        if (disconnectRequested) return;
        if (!present() || checkFd() != 0) {
            abandon("USB unavailable before RAW16 Begin");
            return;
        }
        if (call("BeginQHYCCDLive RAW16", camera::beginLive) != 0) {
            abandon("RAW16 Begin failed; SDK state uncertain");
            return;
        }
        stillAcceptedFrame = false;
        stillLive = true;
        if (ser != null) {
            serCrc = -1;
            serDuplicates = lastSerWritten = 0;
            started = lastSample = SystemClock.elapsedRealtime();
            serCaptureFps.reset();
            lastCpu = Process.getElapsedCpuTime();
            lastWorkerCpuNs = Debug.threadCpuTimeNanos();
            lastSuccess = successes = failures = badFormat = consecutive = lastOk = lastFailures = 0;
            lastError = 0;
            displayFps = 0;
            liveTiming.reset();
            stillFrameStats.reset();
            if (histogram != null) {
                histogram.visibility(histogramVisible, histogramEpoch);
                histogram.start();
            }
            sendLiveControlInfo();
            state("SER16 LIVE", true);
            worker.removeCallbacks(sample);
            worker.postDelayed(sample, 1000);
        }
        publishDiagnosticFrames();
        stillTrial = SystemClock.elapsedRealtimeNanos();
        stillDeadline = SystemClock.elapsedRealtime() + exposureTimeout(stillResume.getDouble("exposure"));
        worker.post(stillPoll);
    }

    private void readStill() {
        if (!stillLive || retiring || disconnectRequested) return;
        if (!present()) {
            abandon("USB detached before RAW16 read");
            return;
        }
        long callStart = SystemClock.elapsedRealtimeNanos();
        int ret = camera.getLiveFrame(stillBuffer, stillMetadata);
        long callEnd = SystemClock.elapsedRealtimeNanos();
        boolean valid = ret == 0 && stillFormat.matches(stillMetadata);
        stillFrameStats.record(ret, valid, callEnd);
        if (serLive()) {
            liveTiming.recordCall(callEnd - callStart, callEnd, ret, valid);
            if (valid) {
                lastSuccess = SystemClock.elapsedRealtime();
                consecutive = 0;
            } else {
                failures++;
                consecutive++;
                lastError = ret;
                if (ret == 0) badFormat++;
            }
        }
        if (!present()) {
            abandon("USB detached during RAW16 read");
            return;
        }
        if (disconnectRequested) return;
        if (trialCamera && valid && !stillAcceptedFrame) {
            diagnostic("trial_raw16_first_frame", "ok", ret, SystemClock.elapsedRealtime() - stillStarted,
                    Arrays.toString(stillMetadata));
        }
        if (trialCamera && stillAcceptedFrame && ret == 0 && !valid) {
            diagnostic("trial_raw16_layout", "blocked", ret, 0, Arrays.toString(stillMetadata));
            finishStill(null, AppText.get(R.string.trial_raw16_layout));
            return;
        }
        if (valid) stillAcceptedFrame = true;
        if (flatStack != null) {
            readFlat(valid, ret);
            return;
        }
        if (ser != null && !ser.error.isEmpty()) {
            finishStill(null, "SSD");
            return;
        }
        if (valid && ser != null) {
            Instant acquired = Instant.now();
            long crc = FrameDiagnostics.crc32(stillBuffer, stillFormat.payloadBytes());
            if (crc == serCrc) serDuplicates++;
            serCrc = crc;
            ser.offer(stillBuffer, acquired);
            // Reuse the monotonic time already sampled at the end of this SDK frame read.
            serCaptureFps.record(callEnd);
            successes++;
            if (!previewLease.inFlight() && preview != null) {
                buffer.clear();
                if (serRange.samples < 8 || SystemClock.elapsedRealtime() >= nextSerStatus) {
                    serRange.observe(stillBuffer, w * h);
                    log.add("SER16_RANGE peak=" + serRange.peak + " mask=" + Integer.toHexString(serRange.mask)
                            + " p999=" + serRange.p999 + " shift=" + serRange.shift);
                }
                if (displayRecordingFrame()) {
                    long previewNow = SystemClock.elapsedRealtime();
                    if (histogram != null && histogram.due(previewNow)) collectHistogram(previewNow);
                    if (usesHalfPreview()) cacheLatestRaw(w*h);
                    if (debayerPreview != null) debayerPreview.resetFrame();
                    previewFrame(buffer, false);
                }
            }
            long now = SystemClock.elapsedRealtime();
            if (now >= nextSerStatus) {
                log.add("SER16_FRAME crc=" + serCrc + " seq=" + successes + " pending=" + previewLease.inFlight());
                int written = ser.written;
                double fps = serCaptureFps.fps();
                notice(String.format(Locale.ROOT, "SER16 REC %d frames / drop %d / repeat %d / fps %.1f",
                        written, ser.dropped, serDuplicates, fps));

                nextSerStatus = now + 500;
            }
            stillDeadline = now + exposureTimeout(stillResume.getDouble("exposure"));
            worker.post(stillPoll);
            return;
        }
        if (valid) {
            diagnosticSettings.sdkReadback("transfer_bits", stillMetadata[2], 0L,
                    "GetQHYCCDLiveFrame", SystemClock.elapsedRealtime());
            publishDiagnosticSettings();
            byte[] pixels;
            try {
                pixels = new byte[stillFormat.payloadBytes()];
                stillBuffer.position(0);
                stillBuffer.get(pixels);
            } catch (OutOfMemoryError e) {
                finishStill(null, AppText.get(R.string.raw16_save_failed));
                return;
            }
            log.add("RAW16_FRAME actual=" + Arrays.toString(stillMetadata) + " payload=" + pixels.length
                    + " captureMs=" + (SystemClock.elapsedRealtime() - stillStarted));
            finishStill(pixels, "");
        } else if (SystemClock.elapsedRealtime() >= stillDeadline) {
            diagnostic("raw16_frame_timeout", "failed", ret, SystemClock.elapsedRealtime() - stillStarted, "timeout");
            finishStill(null, AppText.get(R.string.raw16_timeout) + ret
                    + (ret == 0 ? " format=" + Arrays.toString(stillMetadata) : ""));
        } else {
            worker.postDelayed(stillPoll, RETRY_MS);
        }
    }

    private boolean stopStill(String cause) {
        if (ser != null) worker.removeCallbacks(sample);
        worker.removeCallbacks(stillPoll);
        if (!stillLive) return true;
        stillLive = false;
        publishDiagnosticFrames();
        if (!present() || checkFd() != 0 || call("StopQHYCCDLive RAW16 " + cause, camera::stopLive) != 0) {
            abandon("RAW16 stop failed or USB unavailable");
            return false;
        }
        return true;
    }

    private void releaseStill() {
        worker.removeCallbacks(stillPoll);
        if (stillBuffer != null) {
            stillBuffer = null;
            camera.releaseStillBuffer();
            log.add("RAW16_BUFFER_RELEASED generation=" + generation);
        }
    }

    private void finishStill(byte[] pixels, String error) {
        if (retiring || terminalAfterWrite != null) return;
        Instant acquired = Instant.now();
        if (!stopStill("capture")) return;
        boolean calibration = flatStack != null;
        if (calibration) {
            flatStack = null;
            if (!error.isEmpty()) {
                flatResult = error;
                log.add("FLAT16_FAILED " + error);
            }
        }
        String recording = closeSer();
        if ((calibration && !writerActive) || !recording.isEmpty()) {
            saving.set(false);
            publishSaving();
        }
        releaseStill();
        Bundle resume = stillResume;
        stillResume = null;
        if (pixels != null) {
            try {
                writeFrame(pixels, stillFormat, new FrameFiles.Capture(acquired, capabilities.model(),
                        resume.getDouble("exposure"), resume.getDouble("gain"), resume.getDouble("offset"), stillTrial, 1,
                        monochrome()));
            } catch (OutOfMemoryError e) {
                error = AppText.get(R.string.raw16_writer_failed);
            }
        }
        stillFormat = null;
        if (!error.isEmpty()) {
            log.add("SAVE_RESULT bits=16 raw=false png=false complete=false error=" + error);
            saving.set(false);
            publishSaving();
            notice(error);
        }
        if (disconnectRequested) return;
        if (!present() || checkFd() != 0) {
            abandon("USB unavailable before RAW8 restore");
            return;
        }
        int restored = call("SetQHYCCDBitsMode(8) restore", () -> camera.setCaptureBits(8));
        diagnosticSettings.sdkSetting("transfer_bits", 8, restored, "SetQHYCCDBitsMode", "raw8_restore",
                SystemClock.elapsedRealtime());
        publishDiagnosticSettings();
        log.add("RAW8_RESTORE ret=" + restored + " generation=" + generation);
        if (restored != 0) {
            abandon(AppText.get(R.string.raw8_restore_failed) + restored);
            return;
        }
        begin(resume);
        if (!recording.isEmpty()) notice(recording + " " + error);
    }

    private boolean restoreParameters(Bundle data, String phase) {
        if (!present() || disconnectRequested) return false;
        int ret = call("SetQHYCCDParam(EXPOSURE/GAIN/OFFSET) " + phase, () -> camera.applyParameters(
                data.getDouble("exposure"), data.getDouble("gain"), data.getDouble("offset")));
        recordParameterBatch(data, ret, phase);
        if (ret != 0 || !present() || disconnectRequested) return false;
        return ensureTraffic(phase);
    }

    private static void fitInitialControl(Bundle data, String key, SdkControlRange range) {
        double value = data.getDouble(key, Double.NaN);
        if (range != null && Double.isFinite(value) && !range.contains(value))
            data.putDouble(key, range.snap(value));
    }

    private void fitTrialSetting(Bundle data, String key, SdkControlRange range) {
        double requested = data.getDouble(key);
        double applied = range == null || !Double.isFinite(requested) ? Double.NaN : range.snap(requested);
        data.putDouble(key, applied);
        log.add("TRIAL_CONTROL name=" + key + " requested=" + requested + " normalized=" + applied
                + " supported=" + (range != null));
    }

    private void copyPayload(byte[] destination) {
        buffer.position(0);
        buffer.get(destination);
        buffer.position(0);
    }

    private void cacheLatestRaw(int size) {
        latestRaw.clear();
        buffer.position(0);
        buffer.limit(size);
        latestRaw.put(buffer).flip();
        buffer.clear();
        previousSize = size;
    }

    private void sample() {
        if (retiring || (!live && !serLive())) return;
        emitMetrics(serLive() ? "SER16" : "sample");
        worker.postDelayed(sample, 1000);
    }

    private void emitMetrics(String phase) {
        long now = SystemClock.elapsedRealtime();
        long cpu = Process.getElapsedCpuTime();
        long workerCpuNs = Debug.threadCpuTimeNanos();
        LiveTiming.Window perf = liveTiming.sample(SystemClock.elapsedRealtimeNanos());
        double interval = Math.max(1, now - lastSample);
        if (lastMemory == 0 || now - lastMemory >= 5000) {
            Debug.MemoryInfo info = new Debug.MemoryInfo();
            Debug.getMemoryInfo(info);
            diagnosticPssBytes = (long) info.getTotalPss() * 1024;
            Runtime runtime = Runtime.getRuntime();
            memoryLine = "PSSKiB=" + info.getTotalPss() + " nativeAllocKiB="
                    + Debug.getNativeHeapAllocatedSize() / 1024 + " javaUsedKiB="
                    + (runtime.totalMemory() - runtime.freeMemory()) / 1024;
            lastMemory = now;
        }
        double sdkFps = (successes - lastOk) * 1000 / interval;
        long latest = lastSuccess == 0 ? -1 : lastSuccess - started;
        double cpuPct = 100 * (cpu - lastCpu) / interval;
        boolean recording = serLive();
        String summary = String.format(Locale.ROOT,
                AppText.get(R.string.metrics_base)
                + AppText.get(R.string.metrics_extra)
                + " %dx%d/%dbit/%dch buffer=%d CPU=%.1f%% %s fd=%d sdkCallMaxUs=%d %s",
                trial, phase, traffic, sdkFps, displayFps, successes, failures,
                failures - lastFailures, consecutive, badFormat, lastError,
                now - (lastSuccess == 0 ? started : lastSuccess), latest, w, h,
                recording ? 16 : configuredFormat.bits(), recording ? 1 : channels,
                recording ? stillBuffer.capacity() : bufferSize, cpuPct, memoryLine, fd, perf.maxCallNs() / 1000,
                stalled ? "STALL" : "");
        if (recording) {
            int written = ser.written;
            double rate = (written - lastSerWritten) * 1000.0 / interval;
            lastSerWritten = written;
            summary = String.format(Locale.ROOT,
                    "SER16 %.1fs  REC %d  %.2f fps  %.1f MB/s  drop %d  repeat %d%n",
                    (now - started) / 1000.0, written, rate, rate * stillFormat.payloadBytes() / 1e6,
                    ser.dropped, serDuplicates) + summary;
        }
        log.add(summary + " perfWindowMs=" + (now - lastSample) + " workerCpuUs=" + (workerCpuNs - lastWorkerCpuNs) / 1000
                + " sdkCalls=" + perf.calls() + " sdkRet0=" + perf.returnedZero() + " sdkValid=" + perf.validFrames()
                + " sdkRetFail=" + (perf.calls() - perf.returnedZero()) + " sdkCallAvgUs=" + perf.avgCallNs() / 1000
                + " sdkCallP95UpperUs=" + ((perf.p95UpperNs() + 999) / 1000)
                + " successGapCount=" + perf.gapCount() + " successGapAvgUs=" + perf.avgGapNs() / 1000
                + " successGapMaxUs=" + perf.maxGapNs() / 1000 + " invalidRunMs=" + perf.invalidRunNs() / 1_000_000
                + " retryMs=" + RETRY_MS + " previewCalls=" + perf.previews()
                + " previewAvgWallUs=" + perf.avgPreviewWallNs() / 1000 + " previewAvgCpuUs=" + perf.avgPreviewCpuNs() / 1000);
        if (trafficMetricsToken != 0) {
            logTrafficMetrics("AFTER", trafficMetricsToken, sdkFps, cpuPct, now - lastSample);
            trafficMetricsToken = 0;
        }
        if (trafficChange != null && "poll drained before STOP".equals(phase)) {
            logTrafficMetrics("BEFORE", trafficChange.token, sdkFps, cpuPct, now - lastSample);
        }
        Bundle data = new Bundle();
        data.putString("text", summary);
        reply(METRICS, data);
        Bundle counts = new Bundle();
        counts.putDouble("sdk_fps", sdkFps);
        counts.putDouble("display_fps", displayFps);
        counts.putDouble("process_cpu_pct", cpuPct);
        if (diagnosticPssBytes > 0) counts.putLong("process_pss_bytes", diagnosticPssBytes);
        counts.putLong("acquired_frames", successes);
        counts.putLong("consecutive_frame_errors", consecutive);
        if (latest >= 0) counts.putLong("last_frame_elapsed_ms", latest);
        if (recording) counts.putBundle("raw16_frame_polling", DiagnosticSnapshot.pack(stillFrameStats.snapshot(false)));
        else counts.putBundle("frame_polling", DiagnosticSnapshot.pack(liveFrameStats.snapshot(stalled)));
        reply(DIAGNOSTIC_VALUES, counts);
        lastSample = now;
        lastCpu = cpu;
        lastWorkerCpuNs = workerCpuNs;
        lastOk = successes;
        lastFailures = failures;
    }

    private void logTrafficMetrics(String phase, long token, double sdkFps, double cpuPct, long windowMs) {
        log.add("USB_TRAFFIC_" + phase + " token=" + token + " trial=" + trial + " sdkFps=" + sdkFps
                + " displayFps=" + displayFps + " cpuPct=" + cpuPct + " windowMs=" + windowMs
                + " successes=" + successes + " failures=" + failures + " badFormat=" + badFormat);
    }

    private boolean stop(String cause) {
        if (!live || retiring) return false;
        worker.removeCallbacks(poll);
        worker.removeCallbacks(sample);
        emitMetrics("poll drained before STOP");
        if (stalled || !present() || checkFd() != 0) {
            abandon(stalled ? "Stop requested after stream stall" : "Stop after USB detach");
            return false;
        }
        live = false; // No second Stop, including error paths.
        if (histogram != null) {
            histogram.stop();
            log.add("RGB_HISTOGRAM_STOP trial=" + trial + " frame=" + successes + " retainLast=true");
        }
        state(AppText.get(trafficChange == null ? R.string.live_stopping : R.string.traffic_applying), false);
        int result = call("StopQHYCCDLive " + cause, camera::stopLive);
        if (result != 0 || !present()) {
            abandon("Stop failed or USB lost ret=" + result);
            return false;
        }
        return true;
    }

    private void disconnect() {
        if (bootOnly()) {
            retire("Boot SDK call returned; exit boot process to release FD and SDK globals",
                    AppText.get(R.string.usb_enumerating).strip());
            return;
        }
        disconnectRequested = true;
        finishTrafficChange(false, "disconnect", R.string.traffic_canceled);
        if (disconnecting || terminalAfterWrite != null) return;
        disconnecting = true;
        cancelPendingCapture("disconnect_requested");
        clearRoiStart();
        if ((live && !stop("disconnect")) || !stopStill("disconnect") || retiring) return;
        releaseStill();
        stillResume = null;
        stillFormat = null;
        releaseHealthy();
        if (!writerActive) retire("DISCONNECT complete", AppText.get(R.string.capture_ended));
        else {
            finishLocalWrite = true;
            state(AppText.get(R.string.disconnect_after_save), false);
        }
    }

    private void releaseHealthy() {
        if (!present()) return;
        if (opened) {
            opened = false;
            if (call("CloseQHYCCD", camera::closeCamera) != 0) return;
        }
        if (initialized && present()) {
            initialized = false;
            if (call("ReleaseQHYCCDResource", camera::releaseSdk) != 0) return;
        }
        if (connection != null) {
            if (UsbTrace.ENABLED) trace.event("USB_CLOSE_BEGIN", device, "fd=" + fd);
            connection.close();
            if (UsbTrace.ENABLED) trace.event("USB_CLOSE_END", device,
                    "fd=" + fd + " release=android_connection_close_returned");
            log.add("Android USB connection closed fd=" + fd);
            connection = null;
            fd = -1;
        }
    }

    private void abandon(String reason) {
        if (retiring) return;
        finishTrafficChange(false, detached ? "usb_detached" : "session_abandoned", R.string.traffic_change_failed);
        if (live) emitMetrics("ABANDON");
        cancelPendingCapture(reason);
        String terminal = reason + " / skip vendor cleanup; OS process teardown";
        String message = detached ? AppText.get(R.string.usb_detached) : AppText.get(R.string.capture_failed);
        if (writerActive && !detached) {
            terminalAfterWrite = message;
            live = false;
            worker.removeCallbacks(poll);
            worker.removeCallbacks(sample);
            clearRoiStart();
            releaseStill();
            log.add("ABANDON " + terminal);
            state(message, false);
        } else {
            retire(terminal, message);
        }
    }

    private void retire(String reason) {
        retire(reason, reason);
    }

    private void retire(String reason, String message) {
        if (retiring) return;
        retiring = true;
        closeSer();
        live = false;
        if (!bootOnly()) {
            if (histogram != null) histogram.stop();
            log.add("RGB_HISTOGRAM_CLEAR trial=" + trial + " reason=" + reason);
        }
        worker.removeCallbacks(poll);
        worker.removeCallbacks(sample);
        clearRoiStart();
        releaseStill();
        closePreview();
        log.add("RETIRE " + reason);
        Bundle data = new Bundle();
        data.putString("text", message);
        data.putInt("pid", Process.myPid());
        reply(RETIRING, data);
        // No explicit FD or handle close on the unhealthy path. The isolated
        // process exits after the current SDK call has already returned.
        worker.postDelayed(() -> {
            if (UsbTrace.ENABLED) trace.event("PROCESS_EXIT_REQUEST", device,
                    "fd=" + fd + " fdRelease=" + (fd >= 0 ? "via_os_teardown_expected" : "none_open"));
            Process.killProcess(Process.myPid());
        }, 150);
    }

    private int call(String api, IntSupplier operation) {
        return call(api, operation, null);
    }

    private int call(String api, IntSupplier operation, String event) {
        long start = SystemClock.elapsedRealtime();
        log.add(api + " BEGIN");
        if (UsbTrace.ENABLED && event != null) trace.event(event, device, "phase=begin");
        int result = operation.getAsInt();
        if (UsbTrace.ENABLED && event != null) trace.event(event, device, "phase=end ret=" + result);
        long duration = SystemClock.elapsedRealtime() - start;
        log.add(api + " END ret=" + result + " durationMs=" + duration);
        boolean success = api.startsWith("ScanQHYCCD") ? result > 0 : result == 0;
        diagnostic(event == null ? api : event, success ? "ok" : "failed", result, duration, "");
        return result;
    }

    private void diagnostic(String stage, String outcome, Integer result, long duration, String detail) {
        Bundle data = new Bundle();
        data.putString("stage", stage);
        data.putString("outcome", outcome);
        if (result != null) data.putLong("result", result);
        data.putLong("durationMs", duration);
        data.putString("detail", detail);
        reply(DIAGNOSTIC, data);
    }

    private void publishDiagnosticFormat() {
        FrameFormat format = configuredFormat;
        Bundle values = new Bundle();
        values.putBundle("configured_roi", DiagnosticSnapshot.rectangle(format.roi()));
        values.putBundle("roi_readback", DiagnosticSnapshot.rectangle(format.roi()));
        values.putInt("stream_mode", 1);
        values.putInt("transfer_bits", format.bits());
        values.putInt("channels", format.channels());
        values.putString("bayer_output", format.bayer() == null ? "unknown" : format.bayer().name());
        if (detectedBayer != null) values.putString("bayer_source", detectedBayer.source().name());
        reply(DIAGNOSTIC_VALUES, values);
    }

    private void recordParameterBatch(Bundle data, int result, String source) {
        long now = SystemClock.elapsedRealtime();
        for (String key : new String[]{"exposure", "gain", "offset"}) {
            double value = data.getDouble(key);
            if (Double.isFinite(value)) diagnosticSettings.sdkSetting(key, value, result, PARAM_BATCH,
                    "batch_" + source, now);
        }
        publishDiagnosticSettings();
    }

    private void recordLiveReadback(boolean exposure, double result, SdkControlRange range, long now) {
        diagnosticSettings.sdkReadback(exposure ? "exposure" : "gain",
                range.contains(result) ? result : null,
                result == 4294967295.0 || result == -1 ? 4294967295L : null,
                exposure ? "GetQHYCCDParam(EXPOSURE)" : "GetQHYCCDParam(GAIN)", now);
    }

    private static Double diagnosticNumber(double value) {
        return Double.isFinite(value) ? value : null;
    }

    private void publishDiagnosticSettings() {
        Bundle values = new Bundle();
        values.putBundle("capture_settings", DiagnosticSnapshot.pack(diagnosticSettings.snapshot()));
        reply(DIAGNOSTIC_VALUES, values);
    }

    private void publishDiagnosticFrames() {
        Bundle values = new Bundle();
        values.putBundle("frame_polling", DiagnosticSnapshot.pack(liveFrameStats.snapshot(stalled)));
        values.putBundle("raw16_frame_polling", DiagnosticSnapshot.pack(stillFrameStats.snapshot(false)));
        values.putString("capture_status", diagnosticCaptureStatus());
        reply(DIAGNOSTIC_VALUES, values);
    }

    private String diagnosticCaptureStatus() {
        if (stalled) return "Stalled";
        if (stillLive) return "RAW16 capture";
        if (live) return successes > 0 ? "LIVE" : "Waiting for first frame";
        if (trafficChange != null) return "Restarting";
        return opened ? "Stopped" : "Disconnected";
    }

    private int checkFd() {
        int result = camera.checkFd(fd);
        if (UsbTrace.ENABLED) trace.event("FD_CHECK", device, "fd=" + fd + " ret=" + result);
        log.add("FD fcntl/fstat fd=" + fd + " ret=" + result);
        return result;
    }

    private boolean present() {
        return !detached && device != null && matches(device, usb.getDeviceList().get(device.getDeviceName()));
    }

    private void state(String text, boolean interactive) {
        Bundle data = new Bundle();
        data.putString("text", text);
        data.putBoolean("live", live || serLive() || (trafficChange != null && "B".equals(trafficChange.method)));
        data.putBoolean("stalled", stalled);
        data.putString("diagnosticCaptureStatus", diagnosticCaptureStatus());
        data.putBoolean("interactive", interactive);
        data.putBoolean("roiSaving", saving.get());
        data.putBoolean("raw16Available", raw16Available);
        data.putInt("captureBits", configuredFormat == null ? 8 : configuredFormat.bits());
        writeFlatState(data);
        data.putDouble("traffic", traffic);
        data.putDouble("trafficMin", ranges[3]);
        data.putDouble("trafficMax", ranges[4]);
        data.putDouble("trafficStep", ranges[5]);
        data.putIntArray("trafficChoices", trafficChoices);
        data.putInt("trafficTarget", trafficTarget);
        data.putBoolean("trafficReady", trafficReady);
        data.putLong("trial", trial);
        if ((live || serLive()) && previewGamma != null) writeTone(data, previewGamma.settings());
        data.putBoolean("bayerAvailable", usesHalfPreview() && hasDetectedBayer());
        data.putBoolean("monochrome", monochrome());
        data.putBoolean("offsetAvailable", baselineCamera());
        data.putBoolean("bayerUnknown", usesHalfPreview() && detectedBayer != null && !hasDetectedBayer());
        reply(STATE, data);
    }

    private void notice(String text) {
        log.add(text);
        Bundle data = new Bundle();
        data.putString("text", text);
        reply(NOTICE, data);
    }

    private boolean reply(int event, Bundle data) {
        data.putLong(GENERATION, generation);
        if (!data.containsKey(FORMAT_GENERATION)) data.putLong(FORMAT_GENERATION, previewLease.generation());
        return send(client, event, data, null);
    }

    @SuppressWarnings("deprecation")
    private static UsbDevice parcelDevice(Bundle data) {
        if (Build.VERSION.SDK_INT >= 33) return data.getParcelable("device", UsbDevice.class);
        return data.getParcelable("device");
    }

    @SuppressWarnings("deprecation")
    static UsbDevice usbExtra(Intent intent) {
        if (Build.VERSION.SDK_INT >= 33) {
            return intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice.class);
        }
        return intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
    }

    static boolean matches(UsbDevice a, UsbDevice b) {
        return a != null && usbKey(a).equals(usbKey(b));
    }

    static UsbSession.Device usbKey(UsbDevice d) {
        return d == null ? null : new UsbSession.Device(d.getVendorId(), d.getProductId(),
                d.getDeviceId(), d.getDeviceName());
    }

    static UsbCameraProfiles.Role usbRole(UsbDevice d) {
        if (d == null) return null;
        UsbCameraProfiles.Profile p = UsbCameraProfiles.connectProfile(d.getVendorId(), d.getProductId());
        return p == null ? null : p.role(d.getVendorId(), d.getProductId());
    }
}
