package com.jun1wata.astrocameravr;

import static com.jun1wata.astrocameravr.Wire.*;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Messenger;
import android.os.Process;
import android.os.SharedMemory;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

@SuppressLint("SetTextI18n")
public final class MainActivity extends Activity {
    private static final int PREVIEW_WIDTH_PX = 1446;
    private static final int PREVIEW_HEIGHT_PX = 1090;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable waitForRuntime = this::checkRuntime;
    private final Runnable displaySample = this::reportDisplay;
    private UsbManager usb;
    private Stage3Log log;
    private ZoomInputTrace zoomInput;
    private final UsbTrace trace = UsbTrace.ENABLED ? new UsbTrace("ui") : null;
    private final CameraDiagnostics diagnostics = new CameraDiagnostics();
    private List<java.util.Map<String, Object>> usbObservations = List.of();
    private final java.util.Map<String, Object> diagnosticValues = new java.util.LinkedHashMap<>();
    private static final int SAVE_DIAGNOSTIC = 241;
    private String pendingDiagnosticExport;
    private long diagnosticDrawBase;
    private UsbDevice seenBoot, seenRuntime;
    private String permissionAction;
    private PendingIntent permission;
    private UsbDevice requestingDevice;
    private AlertDialog cameraDialog;
    private int permissionToken;
    private Link link;
    private Bundle connectSettings;
    private UsbSession usbSession;
    private long lastDisplayTime, lastDrawn, reportedExit, lastMetricsAt;
    private long lastUiCpuMs, lastUiThreadCpuNs;
    private boolean connected, interactive, live, stalled;
    private Preview preview;
    private Button serButton, ssdButton, flatButton, ejectButton;
    private android.widget.CheckBox capture8, capture16;
    private int captureBits = 8;
    private boolean raw8Available=true;
    private boolean changingBits;
    private boolean ejectPending;
    private android.widget.CheckBox flatCheck;
    private boolean applyingFlatState;
    private TextView flatStatus;
    private boolean flatAvailable, flatReady, flatRecording;
    private static final int PICK_SER_FOLDER = 243;
    private boolean checkingSsd;
    private String serTree = "";
    private boolean serRecording;
    private long serDrawBase;
    private Button connect, disconnect, save16, savedPreviewButton;
    private SeekBar trafficSlider;
    private TextView trafficLabel;
    private static final String TRAFFIC_PREFERENCE = "usb_traffic_percent";
    private static final int[] OFFLINE_TRAFFIC = TrafficSetting.choices(0, TrafficSetting.MAX, 0);
    private SharedPreferences cameraPreferences;
    private SharedPreferences.Editor pendingCameraPreferences;
    private final Runnable flushCameraPreferences = this::saveCameraPreferences;
    private final double[] savedControls = new double[CapturePreferences.Control.values().length];
    private RoiChoices.Size savedRoi;
    private int savedTraffic, trafficSelection;
    private int[] trafficChoices = OFFLINE_TRAFFIC;
    private final TrafficRequests trafficRequests = new TrafficRequests();
    private final Runnable finishTrafficInput = this::requestTraffic;
    private boolean trafficDragging, trafficReady = true;
    private int trafficAccepted = TrafficSetting.UNAVAILABLE;
    private double trafficReadback = Double.NaN;
    private String trafficWarning = "";
    private SavedPreview savedPreview;
    private LinearLayout paneParent;
    private boolean savedPaneAttached;
    private TextView status, usbText, metrics;
    private RgbHistogramView histogramView;
    private final Rect histogramVisibleRect = new Rect();
    private boolean histogramVisible, activityStarted;
    private int histogramEpoch;
    private RoiButtons roiButtons;
    private List<RoiChoices.Option> roiOptions = List.of();
    private RoiChoices.Size roiRequested;
    private RoiChoices.Size roiApplied;
    private String lastRoiButtonState = "";
    private int[] lastAppliedRoi;
    private boolean roiSaving, raw16Available, disconnectPending;
    private EditText exposure, gain, offset;
    private final Button[][] fieldArrows = new Button[3][2];
    private SdkControlRange offsetRange;
    private final LiveControlQueue liveControls = new LiveControlQueue();
    private final Runnable flushLiveControls = this::sendLatestLiveControls;
    private long liveTrial;
    private CameraSlider exposureSlider, gainSlider;
    private TextView brightnessStatus, contrastStatus, gammaStatus;
    private Button monoButton, colorButton;
    private TextView displayModeLabel;
    private PreviewDisplayMode requestedDisplayMode = PreviewDisplayMode.MONO;
    private boolean bayerAvailable, bayerUnknown, offsetAvailable;
    private SeekBar brightnessSlider, contrastSlider, gammaSlider;
    private int brightnessValue;
    private int contrastValue = PreviewGamma.CONTRAST_DEFAULT;
    private int gammaValue = PreviewGamma.DEFAULT;

    private static final String ASI_TRAFFIC_PREF = "asi_capture_slowdown";
    private UsbDevice asiPermissionDevice;
    private long asiGeneration;
    private final BroadcastReceiver usbEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (permissionAction.equals(action)) {
                if (asiPermissionDevice != null) {
                    UsbDevice expected = asiPermissionDevice;
                    if (permissionToken != intent.getIntExtra("token", 0)) return;
                    UsbDevice approved = CaptureService.usbExtra(intent);
                    asiPermissionDevice = null;
                    cancelPermission();
                    if (CaptureService.matches(expected, approved) && usb.hasPermission(approved))
                        bindAsi(approved);
                    else fail(AppText.get(R.string.usb_permission_denied));
                } else permissionResult(intent);
            } else {
                if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                    UsbDevice removed = CaptureService.usbExtra(intent);
                    if (link != null && !link.boot() && CaptureService.matches(link.device, removed)) {
                        link.expectedExit = true;
                        status.setText(AppText.get(R.string.usb_detaching));
                        interactive = false;
                        buttons();
                        link.transmit(ABANDON, null);
                    }
                    if (CaptureService.matches(asiPermissionDevice, removed)) asiPermissionDevice = null;
                    if (CaptureService.matches(requestingDevice, removed)) {
                        cancelPermission();
                        fail(AppText.get(R.string.usb_permission_detach));
                    }
                }
                if (UsbTrace.ENABLED) recordUsbEvent(intent, "broadcast");
                refreshUsb();
            }
        }
    };

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        usb = getSystemService(UsbManager.class);
        log = new Stage3Log(this, "ui");
        zoomInput = new ZoomInputTrace(log);
        permissionAction = getPackageName() + ".USB_PERMISSION";
        cameraPreferences = getSharedPreferences("camera_settings", MODE_PRIVATE);
        try {
            savedTraffic = TrafficSetting.restore(cameraPreferences.getInt(TRAFFIC_PREFERENCE, TrafficSetting.DEFAULT));
        } catch (ClassCastException e) {
            savedTraffic = TrafficSetting.DEFAULT;
        }
        trafficSelection = savedTraffic;
        loadCapturePreferences();
        buildUi();
        IntentFilter filter = new IntentFilter(permissionAction);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbEvents, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(usbEvents, filter);
        if (UsbTrace.ENABLED) recordUsbEvent(getIntent(), "launch_intent");
        refreshUsb();
        String exit = readExit(null, 0);
        if (!exit.isEmpty()) status.setText(exit);
        lastDisplayTime = SystemClock.elapsedRealtime();
        main.postDelayed(displaySample, 1000);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction())) {
            log.add("onNewIntent USB attach (enumeration only)");
            if (UsbTrace.ENABLED) recordUsbEvent(intent, "new_intent");
            refreshUsb();
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (savedPaneAttached) {
            if (savedPreview.handle(event, ZoomPress.Route.TOUCH)) return true;
        } else if (zoomInput != null) {
            zoomInput.motion("touch", event);
            if (preview != null && preview.handleZoomPress(event, ZoomPress.Route.TOUCH)) return true;
        }
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (savedPaneAttached) {
            if (savedPreview.handle(event, ZoomPress.Route.GENERIC)) return true;
        } else if (zoomInput != null) {
            zoomInput.motion("generic", event);
            boolean zoomed = preview != null && preview.handleZoomScroll(event);
            zoomInput.axes(event, zoomed);
            if (zoomed) return true;
            if (preview != null && preview.handleZoomPress(event, ZoomPress.Route.GENERIC)) return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (zoomInput != null) zoomInput.key(event);
        return super.dispatchKeyEvent(event);
    }

    @Override protected void onStart() {
        super.onStart();
        activityStarted = true;
        updateHistogramVisibility();
    }

    @Override protected void onStop() {
        saveCameraPreferences();
        activityStarted = false;
        updateHistogramVisibility();
        super.onStop();
    }

    private void updateHistogramVisibility() {
        if (histogramView == null) return;
        boolean visible = activityStarted && histogramView.getWindowVisibility() == View.VISIBLE
                && histogramView.isShown() && histogramView.getLocalVisibleRect(histogramVisibleRect);
        if (visible == histogramVisible) return;
        histogramVisible = visible;
        histogramEpoch++;
        histogramView.setMeasuring(visible);
        sendHistogramVisibility(link);
    }

    private void sendHistogramVisibility(Link source) {
        if (histogramView == null || source == null || source.boot() || source.remote == null) return;
        Bundle visibility = new Bundle();
        visibility.putBoolean("visible", histogramVisible);
        visibility.putInt("epoch", histogramEpoch);
        source.transmit(HISTOGRAM_VISIBLE, visibility);
    }

    @Override protected void onDestroy() {
        saveCameraPreferences();
        if (savedPreview != null) savedPreview.destroy();
        main.removeCallbacksAndMessages(null);
        unregisterReceiver(usbEvents);
        cancelPermission();
        if (link != null) {
            link.transmit(DISCONNECT, null);
            releaseLink(link);
        }
        super.onDestroy();
    }

    private List<UsbDevice> candidates(UsbCameraProfiles.Profile profile, UsbCameraProfiles.Role role) {
        List<UsbDevice> devices = new ArrayList<>();
        for (UsbDevice d : usb.getDeviceList().values()) {
            UsbCameraProfiles.Profile candidate = CaptureService.usbKey(d).profile();
            if (candidate != null && (profile == null || candidate.equals(profile))
                    && (role == null || candidate.role(d.getVendorId(), d.getProductId()) == role)) {
                devices.add(d);
            }
        }
        devices.sort(Comparator.comparing(UsbDevice::getDeviceName));
        return devices;
    }

    private void refreshUsb() {
        StringBuilder text = new StringBuilder();
        List<java.util.Map<String, Object>> observations = new ArrayList<>();
        boolean hasBoot = false;
        boolean hasRuntime = false;
        for (UsbDevice d : usb.getDeviceList().values()) {
            UsbCameraProfiles.Role role = CaptureService.usbRole(d);
            if (role == null && !AsiLiveService.matches(d) && UsbCameraProfiles.PROFILES.stream().noneMatch(p -> p.vid() == d.getVendorId())) continue;
            UsbCameraProfiles.Profile observed = UsbCameraProfiles.observedProfile(d.getVendorId(), d.getProductId());
            if (observations.size() < 8) {
                observations.add(DiagnosticSnapshot.read(DiagnosticSnapshot.usb(d, usb.hasPermission(d), observed)));
            }
            if (UsbTrace.ENABLED && role != null) {
                hasBoot |= role == UsbCameraProfiles.Role.BOOT;
                hasRuntime |= role == UsbCameraProfiles.Role.RUNTIME;
                recordDetection(d, "usb_list");
            }
            text.append(String.format(Locale.ROOT, AppText.get(R.string.usb_device_line),
                    d.getVendorId(), d.getProductId(), d.getDeviceName(), usb.hasPermission(d)));
        }
        if (UsbTrace.ENABLED) {
            if (!hasBoot && seenBoot != null) {
                trace.event("DEVICE_MISSING", seenBoot, "source=usb_list");
                seenBoot = null;
            }
            if (!hasRuntime && seenRuntime != null) {
                trace.event("DEVICE_MISSING", seenRuntime, "source=usb_list");
                seenRuntime = null;
            }
        }
        usbObservations = List.copyOf(observations);
        usbText.setText(text.length() == 0 ? AppText.get(R.string.usb_waiting) : text.toString().trim());
        buttons();
    }

    private void recordUsbEvent(Intent intent, String source) {
        if (intent == null) return;
        String action = intent.getAction();
        boolean attached = UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action);
        if (!attached && !UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) return;
        UsbDevice device = CaptureService.usbExtra(intent);
        if (!UsbTrace.isTarget(device)) return;
        trace.event(attached ? "USB_ATTACH" : "USB_DETACH", device, "source=" + source);
    }

    private void recordDetection(UsbDevice device, String source) {
        boolean boot = CaptureService.usbRole(device) == UsbCameraProfiles.Role.BOOT;
        UsbDevice seen = boot ? seenBoot : seenRuntime;
        if (!CaptureService.matches(seen, device)) {
            trace.event("DEVICE_FIRST_SEEN", device, "source=" + source);
            if (boot) seenBoot = device;
            else seenRuntime = device;
        }
    }

    private void connect() {
        if (link != null || permission != null || usbSession != null || cameraDialog != null) return;
        if (savedPreview.blocksConnect()) return;
        if (savedPaneAttached) {
            savedPreview.closeForConnect(() -> {
                swapSavedPane(false);
                log.addAsync("SAVED_PREVIEW_CONNECT pane=live; saved generation invalidated");
                connect();
            });
            return;
        }
        List<UsbDevice> devices = candidates(null, null);
        for (UsbDevice device : usb.getDeviceList().values())
            if (AsiLiveService.matches(device)) devices.add(device);
        UsbSession.Choice choice = UsbSession.choice(devices);
        if (choice == UsbSession.Choice.NONE) {
            usbDiagnostic("usb_selection", "blocked", "no_eligible_runtime_or_boot", 0);
            fail(AppText.get(R.string.usb_no_camera));
            return;
        }
        if (choice == UsbSession.Choice.AMBIGUOUS) {
            showUsbChoices(devices, false);
            return;
        }
        connectSelected(devices.get(0));
    }

    private void connectSelected(UsbDevice target) {
        if (AsiLiveService.matches(target)) requestAsi(target);
        else connectSelected(target, false);
    }

    private void connectSelected(UsbDevice target, boolean trialRamApproved) {
        if (link != null || usbSession != null || permission != null) return;
        UsbDevice current = usb.getDeviceList().get(target.getDeviceName());
        if (!CaptureService.matches(target, current)) {
            fail(AppText.get(R.string.usb_changed));
            return;
        }
        UsbSession.Device chosen = CaptureService.usbKey(target);
        UsbCameraProfiles.Profile profile = chosen == null ? null : chosen.profile();
        if (profile == null) return;
        if (CaptureService.usbRole(target) == UsbCameraProfiles.Role.BOOT
                && !profile.hardwareVerified() && !trialRamApproved) {
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle(AppText.get(R.string.trial_title))
                    .setMessage(AppText.get(R.string.trial_ram_consent, profile.family()))
                    .setPositiveButton(android.R.string.ok, (ignored, which) -> connectSelected(target, true))
                    .setNegativeButton(android.R.string.cancel, null)
                    .create();
            cameraDialog = dialog;
            dialog.setOnDismissListener(ignored -> { if (cameraDialog == dialog) cameraDialog = null; });
            dialog.show();
            return;
        }
        try {
            connectSettings = cameraInputs();
            connectSettings.putBoolean("trialRamApproved", trialRamApproved);
            connectSettings.putInt("trafficPreference", savedTraffic);
        } catch (IllegalArgumentException e) {
            status.setText(AppText.get(R.string.input_error) + e.getMessage());
            return;
        }
        diagnostics.reset(SystemClock.elapsedRealtime());
        diagnosticValues.clear();
        diagnosticDrawBase = preview.drawn;
        diagnosticValues.put("usb_vid_pid", usbPair(target));
        diagnostics.add("usb_selection", "ok", null, SystemClock.elapsedRealtime(), 0, usbPair(target));
        List<UsbSession.Device> priorRuntime = new ArrayList<>();
        for (UsbDevice d : candidates(chosen.profile(), UsbCameraProfiles.Role.RUNTIME)) {
            priorRuntime.add(CaptureService.usbKey(d));
        }
        usbSession = new UsbSession(SystemClock.elapsedRealtimeNanos(), chosen, priorRuntime);
        log.add("USB_CONNECT generation=" + usbSession.generation() + " role=" + CaptureService.usbRole(target)
                + " VID/PID=" + usbPair(target) + " path=" + target.getDeviceName());
        if (UsbTrace.ENABLED) {
            trace.event("CONNECT", target, "source=user");
            recordDetection(target, "connect_lookup");
        }
        requestOrBind(target);
    }

    private void showUsbChoices(List<UsbDevice> devices, boolean runtime) {
        if (cameraDialog != null) return;
        String[] labels = new String[devices.size()];
        for (int i = 0; i < labels.length; i++) {
            UsbDevice d = devices.get(i);
            labels[i] = (AsiLiveService.matches(d) ? AsiLiveService.label(d) : CaptureService.usbKey(d).profile().family()) + "  " + usbPair(d)
                    + "\n" + d.getDeviceName();
        }
        cameraDialog = new AlertDialog.Builder(this)
                .setTitle(runtime ? AppText.get(R.string.usb_runtime_choose) : AppText.get(R.string.usb_choose))
                .setItems(labels, (dialog, index) -> {
                    if (runtime) acceptRuntime(devices.get(index));
                    else connectSelected(devices.get(index));
                })
                .setNegativeButton(AppText.get(R.string.cancel), (dialog, which) -> cancelRuntimeChoice(runtime))
                .setOnCancelListener(dialog -> cancelRuntimeChoice(runtime)).create();
        cameraDialog.setOnDismissListener(dialog -> cameraDialog = null);
        cameraDialog.show();
        if (runtime) main.postDelayed(waitForRuntime, UsbSession.POLL_MS);
    }

    private void cancelRuntimeChoice(boolean runtime) {
        if (runtime) fail(AppText.get(R.string.usb_runtime_cancel));
    }

    private void requestOrBind(UsbDevice device) {
        if (!selectedDevicePresent(device)) return;
        if (usb.hasPermission(device)) {
            usbDiagnostic("permission", "ok", usbPair(device), 0);
            if (UsbTrace.ENABLED) trace.event("USB_PERMISSION", device, "granted=true source=already_granted");
            bind(device);
            return;
        }
        int token = ++permissionToken;
        Intent callback = new Intent(permissionAction).setPackage(getPackageName()).putExtra("token", token)
                .putExtra(GENERATION, usbSession.generation());
        int flags = PendingIntent.FLAG_ONE_SHOT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        requestingDevice = device;
        usbDiagnostic("permission_request", "observed", usbPair(device), 0);
        permission = PendingIntent.getBroadcast(this, token, callback, flags);
        try {
            status.setText(AppText.get(R.string.usb_permission_wait) + device.getDeviceName());
            if (UsbTrace.ENABLED) trace.event("USB_PERMISSION_REQUEST", device, "token=" + token);
            usb.requestPermission(device, permission);
            buttons();
        } catch (RuntimeException e) {
            usbDiagnostic("permission_request", "failed", usbPair(device), 0);
            if (UsbTrace.ENABLED) trace.event("USB_PERMISSION", device, "granted=false source=request_exception");
            cancelPermission();
            fail(AppText.get(R.string.usb_permission_error) + e.getMessage());
        }
    }

    private void permissionResult(Intent intent) {
        if (permission == null || usbSession == null || permissionToken != intent.getIntExtra("token", 0)
                || usbSession.generation() != intent.getLongExtra(GENERATION, 0)) return;
        UsbDevice expected = requestingDevice;
        UsbDevice granted = CaptureService.usbExtra(intent);
        cancelPermission();
        if (CaptureService.matches(expected, granted)
                && intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                && usb.hasPermission(granted)) {
            usbDiagnostic("permission", "ok", usbPair(granted), 0);
            if (UsbTrace.ENABLED) trace.event("USB_PERMISSION", granted, "granted=true source=callback");
            bind(granted);
        } else {
            usbDiagnostic("permission", "failed", "denied_or_device_changed", 0);
            if (UsbTrace.ENABLED) trace.event("USB_PERMISSION", expected, "granted=false source=callback_validation");
            fail(AppText.get(R.string.usb_permission_denied));
        }
    }

    private void cancelPermission() {
        if (permission != null) permission.cancel();
        permission = null;
        requestingDevice = null;
    }

    private void requestAsi(UsbDevice d) {
        if (usb.hasPermission(d)) {bindAsi(d);return;}
        asiPermissionDevice = requestingDevice = d;
        int token = ++permissionToken;
        Intent callback = new Intent(permissionAction).setPackage(getPackageName()).putExtra("token",token);
        int flags = PendingIntent.FLAG_ONE_SHOT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        permission = PendingIntent.getBroadcast(this,token,callback,flags);
        try {
            status.setText(AppText.get(R.string.usb_permission_wait) + AsiLiveService.label(d));
            usb.requestPermission(d,permission);buttons();
        } catch (RuntimeException e) {
            asiPermissionDevice = null;cancelPermission();
            fail(AppText.get(R.string.usb_permission_error)+e.getMessage());
        }
    }

    private void bindAsi(UsbDevice d) {
        if (!CaptureService.matches(d, usb.getDeviceList().get(d.getDeviceName()))) {
            fail(AppText.get(R.string.usb_changed));return;
        }
        connectSettings = new Bundle();
        connectSettings.putInt("captureBits", getPreferences(MODE_PRIVATE).getInt(AsiLiveService.settingKey("asiCaptureBits",d),16));
        connectSettings.putBoolean("asiColor",requestedDisplayMode == PreviewDisplayMode.COLOR);
        connectSettings.putInt("asiTraffic",cameraPreferences.getInt(AsiLiveService.settingKey(ASI_TRAFFIC_PREF,d),0));
        CaptureService.writeTone(connectSettings,toneSettings());
        asiGeneration = Math.max(asiGeneration+1,SystemClock.elapsedRealtime());
        Link next = new Link(d,asiGeneration);
        next.autoStartSent = true;
        link = next;
        status.setText(AsiLiveService.label(d) + ": connecting");buttons();
        if (!bindService(new Intent(this,AsiLiveService.class),next,Context.BIND_AUTO_CREATE)){
            link=null;fail(AppText.get(R.string.service_start_failed));
        }
    }

    private void bind(UsbDevice device) {
        if (!selectedDevicePresent(device)) return;
        Link next = new Link(device, usbSession.generation());
        link = next;
        status.setText(usbPair(device) + (next.boot() ? AppText.get(R.string.usb_boot_preparing) : AppText.get(R.string.usb_runtime_preparing)));
        buttons();
        Class<?> service = next.boot() ? BootService.class : CaptureService.class;
        if (UsbTrace.ENABLED) trace.event("SERVICE_BIND_REQUEST", device, "target=" + service.getSimpleName());
        if (!bindService(new Intent(this, service), next, Context.BIND_AUTO_CREATE)) {
            if (UsbTrace.ENABLED) trace.event("SERVICE_BIND_FAILED", device, "target=" + service.getSimpleName());
            link = null;
            fail(AppText.get(R.string.service_start_failed));
        }
    }

    private boolean selectedDevicePresent(UsbDevice device) {
        UsbDevice current = usb.getDeviceList().get(device.getDeviceName());
        if (usbSession != null
                && usbSession.selects(usbSession.generation(), CaptureService.usbKey(device))
                && CaptureService.matches(device, current)) return true;
        fail(AppText.get(R.string.usb_changed));
        return false;
    }

    private static String usbPair(UsbDevice device) {
        return String.format(Locale.ROOT, "%04x:%04x", device.getVendorId(), device.getProductId());
    }

    private final class Link implements ServiceConnection {
        boolean autoStartSent;
        final UsbDevice device;
        final long generation;
        final Messenger callback;
        Messenger remote;
        boolean expectedExit, bootComplete;
        int bootResult;
        String retireText;
        final long boundAt = System.currentTimeMillis();
        ByteBuffer mapping;
        IntBuffer pixels;
        long formatGeneration;

        Link(UsbDevice device, long generation) {
            this.device = device;
            this.generation = generation;
            callback = new Messenger(new Handler(Looper.getMainLooper(), message -> {
                if (link == this) process(this, message.what, message.getData());
                return true;
            }));
        }

        boolean asi() { return AsiLiveService.matches(device); }
        boolean boot() { return !asi() && CaptureService.usbRole(device) == UsbCameraProfiles.Role.BOOT; }

        boolean transmit(int command, Bundle data) {
            Bundle message = data == null ? new Bundle() : data;
            message.putLong(GENERATION, generation);
            if (!message.containsKey(FORMAT_GENERATION)) message.putLong(FORMAT_GENERATION, formatGeneration);
            return send(remote, command, message, null);
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (link != this) return;
            if (remote != null) return;
            if (UsbTrace.ENABLED) trace.event("SERVICE_BOUND", device, "target=" + name.getShortClassName());
            remote = new Messenger(binder);
            Bundle settings = new Bundle(connectSettings);
            settings.putParcelable("device", device);
            settings.putLong(GENERATION, generation);
            if (!send(remote, OPEN, settings, callback)) serviceGone(this);
            else {
                sendHistogramVisibility(this);
                if (!boot()) sendPreviewSize(this);
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) { serviceGone(this); }
        @Override public void onBindingDied(ComponentName name) { serviceGone(this); }
        @Override public void onNullBinding(ComponentName name) { serviceGone(this); }
    }

    private void process(Link source, int event, Bundle data) {
        if (data.getLong(GENERATION) != source.generation) return;
        switch (event) {
            case AsiLiveService.CLOSED -> {
                if (!source.asi()) return;
                source.expectedExit = true;
                serviceGone(source);
                status.setText(data.getString("text") == null ? AppText.get(R.string.flat_disconnected) : data.getString("text"));
            }
            case DIAGNOSTIC -> {
                String stage = data.getString("stage");
                String detail = data.getString("detail");
                if ("model_identity".equals(stage) && "ok".equals(data.getString("outcome"))) {
                    diagnosticValues.put("model", detail);
                }
                diagnostics.add(stage, data.getString("outcome"),
                        data.containsKey("result") ? data.getLong("result") : null,
                        SystemClock.elapsedRealtime(), data.getLong("durationMs"), detail);
            }
            case DIAGNOSTIC_VALUES -> diagnosticValues.putAll(DiagnosticSnapshot.read(data));
            case TRIAL_CONSENT_REQUIRED -> showTrialDialog(source, false);
            case TRIAL_PASSED -> showTrialDialog(source, true);
            case BOOT_COMPLETE -> {
                if (!source.boot() || source.bootComplete) return;
                source.bootComplete = true;
                source.bootResult = data.getInt("ret");
                source.expectedExit = true;
                if (UsbTrace.ENABLED) trace.event("BOOT_WORK_REPORTED", source.device, "sdkRet=" + source.bootResult);
                status.setText(usbPair(source.device) + " SDK ret=" + source.bootResult + AppText.get(R.string.usb_enumerating));
                source.transmit(DISCONNECT, null);
            }
            case RETIRING -> {
                if (UsbTrace.ENABLED) trace.event("SERVICE_RETIRING", source.device,
                        "targetProcessPid=" + data.getInt("pid"));
                source.expectedExit = true;
                interactive = false;
                if (histogramView != null) histogramView.clear();
                source.retireText = data.getString("text");
                status.setText(source.retireText);
                buttons();
            }
            case MEMORY -> receiveMemory(source, data);
            case CAMERA_CHOICES -> showSdkChoices(source, data.getStringArray("cameraIds"));
            case ROI_INFO -> receiveRoiInfo(data);
            case TRAFFIC_RESULT -> receiveTrafficResult(data);
            case SSD_REMOVE_RESULT -> {
                if (!ejectPending) break;
                ejectPending = false;
                if (data.getBoolean("ready")) driveClosed();
                else status.setText(AppText.get(R.string.ssd_remove_busy));
                buttons();
            }
            case ROI_SAVING -> {
                readFlatUi(data);
                if (!serRecording && data.getBoolean("serRecording")) {
                    serDrawBase = preview.drawn;
                    serButton.post(() -> {
                        if (serRecording) serButton.requestRectangleOnScreen(
                                new Rect(0, 0, serButton.getWidth(), serButton.getHeight()), true);
                    });
                }
                serRecording = data.getBoolean("serRecording");
                roiSaving = data.getBoolean("roiSaving");
                buttons();
            }
            case STATE -> {
                readFlatUi(data);
                if (!source.boot()) diagnosticValues.put("capture_status", data.getString("diagnosticCaptureStatus"));
                long previousLiveTrial = liveTrial;
                boolean wasLive = live;
                boolean wasAdjustable = canAdjustLiveControls();
                live = data.getBoolean("live");
                stalled = data.getBoolean("stalled");
                interactive = !disconnectPending && data.getBoolean("interactive");
                roiSaving = data.getBoolean("roiSaving");
                raw16Available = data.getBoolean("raw16Available");
                raw8Available = data.getBoolean("raw8Available",true);
                captureBits = data.getInt("captureBits", 8);
                connected = source.mapping != null;
                bayerAvailable = data.getBoolean("bayerAvailable");
                bayerUnknown = data.getBoolean("bayerUnknown");
                offsetAvailable = data.getBoolean("offsetAvailable");
                trafficReady = data.getBoolean("trafficReady", true);
                trafficReadback = data.getDouble("traffic", Double.NaN);
                int[] allowed = data.getIntArray("trafficChoices");
                if (allowed != null && !Arrays.equals(trafficChoices, allowed)) {
                    int selected = data.getInt("trafficTarget", TrafficSetting.UNAVAILABLE);
                    showTrafficChoices(allowed, selected < 0 ? trafficSelection : selected);
                }
                liveTrial = (live || serRecording) ? data.getLong("trial") : 0;
                // SER keeps the LIVE flag set. RAW8 starts a new trial even without a false-to-true edge.
                boolean startsLiveTrial = preview.zoomRevisions.transition(wasLive, previousLiveTrial, live, liveTrial);
                if (wasLive && (!live || startsLiveTrial)) liveControls.clear();
                if (startsLiveTrial) {
                    log.addAsync("PREVIEW_LIVE_TRIAL old=" + previousLiveTrial + " new=" + liveTrial);
                    preview.clearZoomRequests();
                    preview.clearFrame();
                    lastDrawn = preview.drawn;
                    lastDisplayTime = SystemClock.elapsedRealtime();
                    lastMetricsAt = lastDisplayTime;
                    lastUiCpuMs = Process.getElapsedCpuTime();
                    lastUiThreadCpuNs = Debug.threadCpuTimeNanos();
                }
                if ((!live || stalled)) preview.clearZoomRequests();
                if (histogramView != null) {
                    histogramView.session(live, bayerAvailable, connected, stalled, data.getBoolean("monochrome"));
                }
                String stateText = data.getString("text");
                boolean showTrafficWarning = interactive && !stalled && !trafficWarning.isEmpty()
                        && (!trafficReady || "LIVE".equals(stateText));
                status.setText(showTrafficWarning ? trafficWarning : stateText);
                buttons();
                if (!wasAdjustable && canAdjustLiveControls()
                        && !toneSettings().equals(CaptureService.readTone(data, PreviewGamma.Settings.DEFAULTS))) {
                    queueTone();
                }
            }
            case LIVE_CONTROL_INFO -> {
                exposureSlider.bindRange(data);
                gainSlider.bindRange(data);
                offsetRange = SdkControlRange.from(data.getDoubleArray("offsetRange"));
                if (!source.asi()) rememberStartedCapture(data);
                else { exposure.setText(controlValue(data.getDouble("exposure"))); gain.setText(controlValue(data.getDouble("gain"))); }
                if (offsetRange != null && !liveControls.hasPending(LiveControlQueue.OFFSET)) {
                    double value = data.getDouble("offset", Double.NaN);
                    if (offsetRange.contains(value)) offset.setText(controlValue(value));
                }
                refreshLiveControls();
            }
            case LIVE_CONTROL_RESULT -> {
                receiveLiveControlResult(data);
            }
            case ZOOM_ACK -> {
                if (matchesFormat(source, data)) preview.zoomAcknowledged(data);
            }
            case HISTOGRAM -> {
                if (histogramView != null && live && !source.expectedExit && matchesFormat(source, data)) {
                    boolean shown = histogramView.accept(data, liveTrial, histogramEpoch);
                    if (source.asi() && shown && data.getBoolean("firstForMode"))
                        android.util.Log.i("AvrAsiLive","histogram accepted by UI: mono=" + data.getBoolean("monochrome"));
                }
            }
            case FRAME -> {
                try {
                    if (source.pixels != null && (live || serRecording) && matchesFormat(source, data)) {
                        preview.show(source.pixels, data);
                    }
                } finally {
                    Bundle ack = new Bundle();
                    ack.putInt("token", data.getInt("token"));
                    ack.putLong(FORMAT_GENERATION, data.getLong(FORMAT_GENERATION));
                    source.transmit(ACK, ack);
                }
            }
            case METRICS -> {
                lastMetricsAt = SystemClock.elapsedRealtime();
                metrics.setText(data.getString("text"));
            }
            case CAPTURE_BITS_RESULT -> {
                changingBits = false;
                captureBits = data.getInt("captureBits", 8);
                if (data.getBoolean("accepted")) getPreferences(MODE_PRIVATE).edit()
                        .putInt(source.asi() ? AsiLiveService.settingKey("asiCaptureBits",source.device) : "qhyCaptureBits", captureBits).apply();
                else status.setText(AppText.get(R.string.capture_depth_failed));
                buttons();
            }
            case NOTICE -> {
                String msg = data.getString("text", "");
                if (serRecording && (msg.startsWith("SER16 REC ") || msg.startsWith("SER8 REC "))) {
                    long shown = preview.drawn - serDrawBase;
                    String livePrefix = "LIVE " + shown + " / ";
                    log.addAsync("SER16_DRAW " + livePrefix + msg);
                    msg = livePrefix + msg.replaceFirst(" REC ", " ")
                            .replaceFirst(" / repeat [0-9]+(?= / fps )", "");
                }
                status.setText(source.asi() && !trafficWarning.isEmpty() && msg.startsWith("ZWO LIVE")
                        ? trafficWarning : msg);
            }
            default -> { }
        }
    }

    private void showSdkChoices(Link source, String[] ids) {
        if (ids == null || ids.length < 2) return;
        if (cameraDialog != null) cameraDialog.dismiss();
        status.setText(AppText.get(R.string.sdk_choose_wait));
        Runnable cancel = () -> action(DISCONNECT, null, AppText.get(R.string.sdk_choose_cancel));
        cameraDialog = new AlertDialog.Builder(this).setTitle(AppText.get(R.string.sdk_choose))
                .setItems(ids, (dialog, index) -> {
                    if (link != source || source.expectedExit) return;
                    Bundle selection = new Bundle();
                    selection.putString("cameraId", ids[index]);
                    action(SELECT_CAMERA, selection, AppText.get(R.string.sdk_choose_opening));
                })
                .setNegativeButton(AppText.get(R.string.cancel), (dialog, which) -> cancel.run())
                .setOnCancelListener(dialog -> cancel.run()).create();
        cameraDialog.setOnDismissListener(dialog -> cameraDialog = null);
        cameraDialog.show();
    }

    private static boolean matchesFormat(Link source, Bundle data) {
        return PreviewLease.matches(data.getLong(FORMAT_GENERATION), source.formatGeneration);
    }

    private void receiveRoiInfo(Bundle data) {
        int[] actual = data.getIntArray("appliedRoi");
        if (actual == null || actual.length != 4) return;
        if (!Arrays.equals(lastAppliedRoi, actual)) preview.resetRoiPosition(actual[2], actual[3]);
        lastAppliedRoi = actual;
        roiApplied = new RoiChoices.Size(actual[2], actual[3]);
        int[] sizes = data.getIntArray("roiOptions");
        if (sizes != null) {
            var options = new ArrayList<RoiChoices.Option>();
            for (int i = 0; i + 3 < sizes.length && options.size() < RoiChoices.BUTTON_COUNT; i += 4) {
                options.add(new RoiChoices.Option(new RoiChoices.Size(sizes[i + 2], sizes[i + 3]),
                        sizes[i], sizes[i + 1], ""));
            }
            roiOptions = List.copyOf(options);
            int[] flatRoi = data.getIntArray("lastFlatRoi");
            RoiChoices.Size preferred = flatRoi != null && flatRoi.length == 2
                    ? new RoiChoices.Size(flatRoi[0], flatRoi[1])
                    : data.getBoolean("useAppliedRoi") ? roiApplied : RoiChoices.DEFAULT;
            // Trial sessions keep their existing sensor-safe starting ROI.
            roiRequested = CapturePreferences.chooseRoi(roiOptions,
                    data.getBoolean("useAppliedRoi") ? null : savedRoi, preferred);
        } else if (data.getBoolean("restoreSelection")) {
            roiRequested = roiApplied;
        }
        buttons();
    }

    private boolean roiPendingChange() {
        return connected && roiRequested != null && !roiRequested.equals(roiApplied);
    }

    private boolean canSelectRoi() {
        return canCapture() && link != null && !link.expectedExit && !(link.asi() && serRecording);
    }

    private void selectRoi(RoiChoices.Option option) {
        if (!canSelectRoi() || !roiOptions.contains(option)) {
            log.addAsync("ROI_BUTTON_REJECT requested=" + option.size().text()
                    + " reason=" + roiButtonBlockReason());
            return;
        }
        if (option.size().equals(roiApplied)) return;
        log.addAsync("ROI_SELECTED previous=" + roiRequested + " requested=" + option.size().text()
                + " applied=" + roiApplied + " candidateX=" + option.x() + " candidateY=" + option.y()
                + " policy=stop_apply_restart");
        Bundle settings = restartSettings(option.size());
        if (link.transmit(ROI_CHANGE, settings)) {
            roiRequested = option.size();
            interactive = false;
            status.setText(AppText.get(R.string.roi_changing));
            buttons();
        }
    }

    private String roiButtonBlockReason() {
        if (disconnectPending) return "disconnect";
        if (roiSaving) return "saving";
        if (stalled) return "stalled";
        if (!canSelectRoi()) return "sdk_not_idle_or_transition";
        if (lastAppliedRoi == null) return "capabilities_unavailable";
        if (roiOptions.isEmpty()) return "no_valid_candidate";
        return "candidate_unavailable";
    }

    @SuppressWarnings("deprecation")
    private void receiveMemory(Link source, Bundle data) {
        SharedMemory memory = Build.VERSION.SDK_INT >= 33
                ? data.getParcelable("memory", SharedMemory.class) : data.getParcelable("memory");
        if (memory == null) return;
        try {
            long incoming = data.getLong(FORMAT_GENERATION);
            if (!PreviewLease.isNewer(incoming, source.formatGeneration)) return;
            int w = data.getInt("w"), h = data.getInt("h");
            int rawW = data.getInt("sourceWidth"), rawH = data.getInt("sourceHeight");
            int bytes = new PreviewLayout(0, 0, w, h).bytes();
            if (bytes == 0 || bytes != memory.getSize() || bytes != data.getInt("sharedMemoryBytes")
                    || w * Integer.BYTES != data.getInt("rowStrideBytes") || rawW <= 0 || rawH <= 0
                    || (long) rawW * rawH > FrameFormat.MAX_PIXELS) {
                status.setText(AppText.get(R.string.preview_invalid));
                return;
            }
            ByteBuffer next = memory.mapReadOnly();
            IntBuffer pixels;
            try {
                pixels = next.order(ByteOrder.nativeOrder()).asIntBuffer();
            } catch (OutOfMemoryError e) {
                SharedMemory.unmap(next);
                throw e;
            }
            if (source.mapping != null) SharedMemory.unmap(source.mapping);
            source.mapping = next;
            source.pixels = pixels;
            source.formatGeneration = incoming;
            preview.setRawSize(rawW, rawH);
            preview.clearZoomRequests();
            preview.clearFrame();
            if (live) preview.queueZoomRequest();
            connected = true;
            if (data.getBoolean("roiMemoryReadyRequired")) {
                Bundle ready = new Bundle();
                ready.putBoolean("roiMemoryReady", true);
                source.transmit(ACK, ready);
            }
            buttons();
        } catch (ErrnoException | OutOfMemoryError e) {
            if (source.mapping == null) {
                source.expectedExit = true;
                source.transmit(DISCONNECT, null);
            }
            status.setText(AppText.get(R.string.preview_map_failed));
        } finally {
            memory.close();
        }
    }

    private void sendPreviewSize(Link source) {
        if (source == null || source.boot() || source.remote == null) return;
        Bundle size = new Bundle();
        size.putInt("viewWidth", preview.getWidth());
        size.putInt("viewHeight", preview.getHeight());
        source.transmit(PREVIEW_SIZE, size);
    }

    private void releaseLink(Link source) {
        link = null;
        unbindService(source);
        if (source.mapping != null) SharedMemory.unmap(source.mapping);
    }

    private void serviceGone(Link source) {
        if (link != source) return;
        boolean canceled = disconnectPending;
        usbDiagnostic(source.boot() ? "boot_process_exit" : "capture_process_exit",
                canceled || source.expectedExit ? "ok" : "failed", usbPair(source.device), 0);
        if (cameraDialog != null) cameraDialog.dismiss();
        if (UsbTrace.ENABLED) trace.event("SERVICE_GONE", source.device,
                "bootComplete=" + source.bootComplete + " expected=" + source.expectedExit);
        releaseLink(source);
        if (!source.boot() && !"Stalled".equals(diagnosticValues.get("capture_status"))) {
            diagnosticValues.put("capture_status", "Disconnected");
        }
        if (histogramView != null) histogramView.clear();
        connected = interactive = live = stalled = false;
        roiSaving = false;
        serRecording = false;
        ejectPending = false;
        flatAvailable = flatReady = flatRecording = false;
        flatStatus.setText(AppText.get(R.string.flat_disconnected));
        raw16Available = disconnectPending = false;
        captureBits = 8;
        changingBits = false;
        cancelTrafficInput();
        trafficRequests.clear();
        trafficAccepted = TrafficSetting.UNAVAILABLE;
        trafficReadback = Double.NaN;
        trafficReady = true;
        trafficWarning = "";
        showTrafficChoices(OFFLINE_TRAFFIC, savedTraffic);
        roiApplied = null;
        roiRequested = null;
        lastAppliedRoi = null;
        roiOptions = List.of();
        if (!source.boot()) log.addAsync("ROI_CLEAR generation=" + source.generation + " blanks=" + RoiChoices.BUTTON_COUNT);
        preview.clearZoomRequests();
        preview.clearFrame();
        liveTrial = 0;
        liveControls.clear();
        exposureSlider.bindRange(Bundle.EMPTY);
        gainSlider.bindRange(Bundle.EMPTY);
        log.add("service disconnected process=" + (source.boot() ? "boot" : "camera")
                + " expected=" + source.expectedExit);
        if (source.bootComplete && source.bootResult == 0 && !canceled && usbSession != null
                && usbSession.bootExited(source.generation, SystemClock.elapsedRealtime())) {
            checkRuntime();
        } else if (!source.expectedExit) {
            fail(AppText.get(R.string.sdk_exit));
        } else {
            usbSession = null;
            if (source.bootComplete && source.bootResult != 0) status.setText(AppText.get(R.string.boot_failed));
            refreshUsb();
        }
        main.postDelayed(() -> {
            String exit = readExit(source.boot() ? ":boot" : ":camera", source.boundAt);
            if (link == null && source.retireText == null && !exit.isEmpty()) status.setText(exit);
        }, 1000);
    }

    private void checkRuntime() {
        if (usbSession == null || !usbSession.waiting()) return;
        long now = SystemClock.elapsedRealtime();
        if (usbSession.expired(now)) {
            usbDiagnostic("runtime_wait", "failed", originalBootPresent() ? "boot_still_present" : "runtime_not_selected",
                    usbSession.runtimeWaitElapsed(now));
            if (cameraDialog != null) cameraDialog.dismiss();
            if (UsbTrace.ENABLED) trace.event("RUNTIME_WAIT_TIMEOUT", null, "generation=" + usbSession.generation());
            fail(AppText.get(R.string.usb_runtime_timeout));
            return;
        }
        if (cameraDialog != null || originalBootPresent()) {
            main.postDelayed(waitForRuntime, UsbSession.POLL_MS);
            return;
        }
        List<UsbDevice> matches = candidates(usbSession.profile(), UsbCameraProfiles.Role.RUNTIME);
        boolean otherRuntimePresent = matches.removeIf(d -> !usbSession.isNewRuntime(CaptureService.usbKey(d)));
        if (matches.size() > 1 || (matches.size() == 1 && otherRuntimePresent)) {
            showUsbChoices(matches, true);
        } else if (matches.size() == 1) {
            acceptRuntime(matches.get(0));
        } else {
            main.postDelayed(waitForRuntime, UsbSession.POLL_MS);
        }
    }

    private boolean originalBootPresent() {
        return candidates(usbSession.profile(), UsbCameraProfiles.Role.BOOT).stream()
                .anyMatch(d -> usbSession.isOriginalBoot(CaptureService.usbKey(d)));
    }

    private void acceptRuntime(UsbDevice runtime) {
        UsbDevice current = usb.getDeviceList().get(runtime.getDeviceName());
        long elapsed = usbSession == null ? 0 : usbSession.runtimeWaitElapsed(SystemClock.elapsedRealtime());
        if (usbSession != null && CaptureService.matches(runtime, current)
                && usbSession.selectRuntime(usbSession.generation(), CaptureService.usbKey(runtime),
                        originalBootPresent(), SystemClock.elapsedRealtime())) {
            usbDiagnostic("runtime_reenumeration", "ok", usbPair(runtime), elapsed);
            diagnosticValues.put("usb_vid_pid", usbPair(runtime));
            if (UsbTrace.ENABLED) {
                recordDetection(runtime, "reenumeration_poll");
                trace.event("RUNTIME_READY", runtime, "source=reenumeration_poll");
            }
            log.add("runtime enumerated after boot process death generation=" + usbSession.generation()
                    + " VID/PID=" + usbPair(runtime) + " node=" + runtime.getDeviceName());
            requestOrBind(runtime);
        } else {
            fail(AppText.get(R.string.usb_runtime_changed));
        }
    }

    private void usbDiagnostic(String stage, String outcome, String detail, long duration) {
        diagnostics.add(stage, outcome, null, SystemClock.elapsedRealtime(), duration, detail);
    }

    private String readExit(String suffix, long since) {
        ActivityManager manager = getSystemService(ActivityManager.class);
        for (ApplicationExitInfo exit : manager.getHistoricalProcessExitReasons(getPackageName(), 0, 12)) {
            String process = exit.getProcessName();
            if (!(getPackageName() + ":camera").equals(process)
                    && !(getPackageName() + ":boot").equals(process)) continue;
            if (suffix != null && !(getPackageName() + suffix).equals(process)) continue;
            if (exit.getTimestamp() < since) continue;
            if (exit.getTimestamp() <= reportedExit) return "";
            reportedExit = exit.getTimestamp();
            if (UsbTrace.ENABLED) trace.event("PROCESS_EXIT_OBSERVED", null,
                    "target=" + process + " targetProcessPid=" + exit.getPid() + " reason=" + exit.getReason()
                            + " status=" + exit.getStatus() + " exitEpochMs=" + exit.getTimestamp());
            int reason = exit.getReason();
            if (reason == ApplicationExitInfo.REASON_SIGNALED && exit.getStatus() == 9) return "";
            String evidence = AppText.get(R.string.sdk_exit_detail) + process + " pid=" + exit.getPid()
                    + " reason=" + reason + " status=" + exit.getStatus()
                    + " at=" + Instant.ofEpochMilli(exit.getTimestamp());
            log.add(evidence);
            return evidence;
        }
        return "";
    }

    private void reportDisplay() {
        long now = SystemClock.elapsedRealtime();
        if (link != null && live) {
            Bundle data = new Bundle();
            long window = Math.max(1, now - lastDisplayTime);
            data.putDouble("fps", (preview.drawn - lastDrawn) * 1000.0 / window);
            diagnosticValues.put("displayed_frames", preview.drawn - diagnosticDrawBase);
            diagnosticValues.put("preview_state", preview.drawn > diagnosticDrawBase ? "displayed" : "waiting");
            link.transmit(DISPLAY, data);
            long processCpuMs = Process.getElapsedCpuTime();
            long mainCpuNs = Debug.threadCpuTimeNanos();
            android.util.Log.i("QHYStage3", "ui LIVE_CPU_UI trial=" + liveTrial
                    + " perfWindowMs=" + window + " processCpuMs=" + (processCpuMs - lastUiCpuMs)
                    + " mainCpuUs=" + (mainCpuNs - lastUiThreadCpuNs) / 1000);
            lastUiCpuMs = processCpuMs;
            lastUiThreadCpuNs = mainCpuNs;
            if (now - lastMetricsAt >= 5000 && !stalled) {
                status.setText(AppText.get(R.string.sdk_not_responding));
            }
        }
        lastDisplayTime = now;
        lastDrawn = preview.drawn;
        main.postDelayed(displaySample, 1000);
    }

    private Bundle restartSettings(RoiChoices.Size size) {
        Bundle settings = new Bundle();
        CaptureService.writeTone(settings, toneSettings());
        settings.putInt("roiWidth", size.width());
        settings.putInt("roiHeight", size.height());
        preview.putZoomSettings(settings);
        return settings;
    }

    private void maybeAutoStart() {
        if (link == null || link.boot() || link.autoStartSent || disconnectPending || link.expectedExit
                || !connected || !interactive || live || roiRequested == null) return;
        link.autoStartSent = true;
        if (!trafficReady) return;
        Bundle settings = restartSettings(roiRequested);
        settings.putAll(connectSettings);
        settings.putInt("captureBits", getPreferences(MODE_PRIVATE).getInt("qhyCaptureBits",8));
        action(START, settings, AppText.get(R.string.live_auto_start));
    }

    private void showTrialDialog(Link source, boolean passed) {
        if (link != source || disconnectPending) return;
        if (cameraDialog != null) cameraDialog.dismiss();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(AppText.get(R.string.trial_title))
                .setMessage(AppText.get(passed ? R.string.trial_passed : R.string.trial_consent))
                .setPositiveButton(android.R.string.ok, (ignored, which) -> {
                    if (link != source || disconnectPending) return;
                    if (!passed) action(TRIAL_CONSENT, null, AppText.get(R.string.trial_title));
                    else if (roiApplied != null) {
                        roiRequested = roiApplied;
                        source.autoStartSent = false;
                        maybeAutoStart();
                    }
                })
                .setNegativeButton(android.R.string.cancel, (ignored, which) ->
                        action(DISCONNECT, null, AppText.get(R.string.disconnecting)))
                .setOnCancelListener(ignored -> action(DISCONNECT, null, AppText.get(R.string.disconnecting)))
                .create();
        cameraDialog = dialog;
        dialog.setOnDismissListener(ignored -> { if (cameraDialog == dialog) cameraDialog = null; });
        dialog.show();
    }

    private Bundle cameraInputs() {
        Bundle inputs = new Bundle();
        inputs.putDouble("exposure", number(exposure, AppText.get(R.string.exposure), 900_000_000));
        inputs.putDouble("gain", number(gain, AppText.get(R.string.gain), Double.MAX_VALUE));
        inputs.putDouble("offset", number(offset, AppText.get(R.string.offset), Double.MAX_VALUE));
        return inputs;
    }

    private void loadCapturePreferences() {
        for (CapturePreferences.Control control : CapturePreferences.Control.values()) {
            try {
                savedControls[control.ordinal()] = control.read(cameraPreferences.getString(control.key, null), control.initial);
            } catch (ClassCastException e) {
                savedControls[control.ordinal()] = control.initial;
            }
        }
        try {
            savedRoi = CapturePreferences.roi(cameraPreferences.getInt("roi_width", 0),
                    cameraPreferences.getInt("roi_height", 0));
        } catch (ClassCastException e) {
            savedRoi = null;
        }
        try {
            requestedDisplayMode = PreviewDisplayMode.requested(cameraPreferences.getBoolean("preview_color", false));
        } catch (ClassCastException e) {
            requestedDisplayMode = PreviewDisplayMode.MONO;
        }
    }

    private SharedPreferences.Editor queueCapturePreference() {
        if (pendingCameraPreferences == null) pendingCameraPreferences = cameraPreferences.edit();
        main.removeCallbacks(flushCameraPreferences);
        main.postDelayed(flushCameraPreferences, 350);
        return pendingCameraPreferences;
    }

    private void saveCameraPreferences() {
        main.removeCallbacks(flushCameraPreferences);
        if (pendingCameraPreferences != null) {
            pendingCameraPreferences.apply();
            pendingCameraPreferences = null;
        }
    }

    private void rememberControl(CapturePreferences.Control control, double value) {
        int index = control.ordinal();
        if (!control.valid(value) || savedControls[index] == value) return;
        savedControls[index] = value;
        queueCapturePreference().putString(control.key, Double.toString(value));
    }

    private void rememberAcceptedControl(CapturePreferences.Control control, Bundle result) {
        if (result != null && result.getInt("sdkRet", -1) == 0)
            rememberControl(control, result.getDouble("current", Double.NaN));
    }

    private void rememberStartedCapture(Bundle data) {
        int[] dimensions = data.getIntArray("captureSettingsRoi");
        if (dimensions == null || dimensions.length != 2) return;
        RoiChoices.Size size = CapturePreferences.roi(dimensions[0], dimensions[1]);
        if (size != null && !size.equals(savedRoi)) {
            savedRoi = size;
            queueCapturePreference().putInt("roi_width", size.width()).putInt("roi_height", size.height());
        }
        rememberStartedControl(data, CapturePreferences.Control.EXPOSURE, exposure, LiveControlQueue.EXPOSURE);
        rememberStartedControl(data, CapturePreferences.Control.GAIN, gain, LiveControlQueue.GAIN);
        rememberStartedControl(data, CapturePreferences.Control.OFFSET, offset, LiveControlQueue.OFFSET);
    }

    private void rememberStartedControl(Bundle data, CapturePreferences.Control control, EditText field, int id) {
        if (liveControls.hasPending(id)) return;
        double value = data.getDouble("captureSettings_" + control.key, Double.NaN);
        if (!control.valid(value)) return;
        rememberControl(control, value);
        String text = controlValue(value);
        if (!text.contentEquals(field.getText())) field.setText(text);
    }

    private void saveTrafficPreference(int value) {
        if (savedTraffic == value) return;
        savedTraffic = value;
        cameraPreferences.edit().putInt(TRAFFIC_PREFERENCE, value).apply();
    }

    private void saveCurrentTrafficPreference(int value) {
        if (link != null && link.asi()) cameraPreferences.edit().putInt(AsiLiveService.settingKey(ASI_TRAFFIC_PREF,link.device),value).apply();
        else saveTrafficPreference(value);
    }

    private boolean canEditConnectedTraffic() {
        return link != null && !link.expectedExit && connected && !stalled && !roiSaving
                && !disconnectPending && trafficChoices.length > 0
                && (!link.asi() || (!serRecording && !changingBits))
                && (interactive || (live && trafficRequests.inFlight()));
    }

    private void requestTraffic() {
        if (link == null && usbSession == null && permission == null && !savedPaneAttached) {
            if (trafficSelection >= 0) saveTrafficPreference(trafficSelection);
            buttons();
            return;
        }
        if (!canEditConnectedTraffic()) return;
        trafficRequests.offer(trafficSelection);
        sendNextTraffic();
    }

    private void sendNextTraffic() {
        if (!canEditConnectedTraffic()) return;
        TrafficRequests.Request request = trafficRequests.take();
        if (request == null) return;
        if (trafficReady && request.value() == trafficAccepted
                && (!Double.isFinite(trafficReadback) || SdkControlRange.sameValue(request.value(), trafficReadback))) {
            trafficRequests.complete(request.token());
            saveCurrentTrafficPreference(request.value());
            clearTrafficWarning();
            buttons();
            return;
        }
        Bundle data = new Bundle();
        data.putInt("trafficRequested", request.value());
        data.putLong("trafficToken", request.token());
        if (!link.transmit(SET_TRAFFIC, data)) {
            trafficRequests.complete(request.token());
            showTrafficWarning(AppText.get(R.string.traffic_send_failed));
        }
        buttons();
    }

    private void cancelTrafficInput() {
        main.removeCallbacks(finishTrafficInput);
        trafficRequests.discard();
        trafficDragging = false;
    }

    private void receiveTrafficResult(Bundle data) {
        int requested = data.getInt("requested", TrafficSetting.UNAVAILABLE);
        String source = data.getString("source", "");
        boolean user = "user".equals(source);
        if (user && !trafficRequests.complete(data.getLong("trafficToken"))) return;
        boolean accepted = data.getBoolean("accepted");
        if (accepted) {
            trafficAccepted = requested;
            if (!user && link != null && link.asi() && !trafficDragging)
                showTrafficChoices(trafficChoices, requested);
            if (user && !disconnectPending) saveCurrentTrafficPreference(requested);
            clearTrafficWarning();
        } else {
            if (user) trafficRequests.discard();
            if (!disconnectPending) showTrafficWarning(
                    data.getString("reason", AppText.get(R.string.traffic_change_failed)));
        }
        trafficReady = data.getBoolean("ready", true);
        trafficReadback = data.getDouble("readback", Double.NaN);
        if (user && !accepted && !trafficDragging) {
            int actual = Double.isFinite(trafficReadback) ? (int) Math.round(trafficReadback) : trafficAccepted;
            showTrafficChoices(trafficChoices, actual >= 0 ? actual : savedTraffic);
        }
        buttons();
    }

    private void showTrafficWarning(String warning) {
        trafficWarning = warning;
        status.setText(warning);
    }

    private void clearTrafficWarning() {
        if (!trafficWarning.isEmpty() && trafficWarning.contentEquals(status.getText())) status.setText("");
        trafficWarning = "";
    }

    private void showTrafficChoices(int[] allowed, int wanted) {
        trafficChoices = allowed;
        trafficSelection = TrafficSetting.nearest(allowed, wanted);
        trafficSlider.setMax(Math.max(0, allowed.length - 1));
        trafficSlider.setProgress(Math.max(0, Arrays.binarySearch(allowed, trafficSelection)));
    }

    private void refreshTrafficControls(boolean pendingConnection) {
        trafficSlider.setEnabled((!pendingConnection && !savedPaneAttached) || canEditConnectedTraffic());
        boolean asi = link != null && link.asi();
        String text = trafficSelection < 0 ? AppText.get(R.string.traffic_unavailable)
                : AppText.get(asi ? R.string.asi_speed_label : R.string.traffic_label, trafficSelection);
        if (link != null && link.asi() && connected && trafficSelection>=0 && Double.isFinite(trafficReadback)) {
            text += " / " + AppText.get(R.string.asi_traffic_applied, (int)Math.round(trafficReadback));
        }
        if (connected && trafficChoices.length != 0) {
            text += asi ? "  (0–80)" : "  " + AppText.get(R.string.traffic_bounds, trafficChoices[0],
                    trafficChoices[trafficChoices.length - 1]);
        }
        trafficLabel.setText(text);
    }

    private boolean canCapture() {
        return connected && interactive && live && !stalled && !roiSaving && !disconnectPending
                && !ejectPending && !trafficRequests.inFlight();
    }

    private boolean hasCaptureDrive() {
        if (checkingSsd || serTree.isEmpty()) {
            status.setText(AppText.get(R.string.capture_drive_required));
            return false;
        }
        return true;
    }

    private void saveFrame(int bits) {
        if (!canCapture() || roiApplied == null || (bits == 16 && !raw16Available)) return;
        if (!hasCaptureDrive()) return;
        Bundle settings = restartSettings(roiApplied);
        settings.putInt("saveBits", bits);
        settings.putString("serTree", serTree);
        if (!link.transmit(SAVE, settings)) return;
        roiSaving = true;
        status.setText(bits + AppText.get(R.string.saving_bits));
        buttons();
    }

    private static double number(EditText field, String name, double max) {
        String input = field.getText().toString().trim();
        if (input.isEmpty()) throw new IllegalArgumentException(name + AppText.get(R.string.field_missing));
        try {
            double value = Double.parseDouble(input);
            if (Double.isFinite(value) && value >= 0 && value <= max) return value;
        } catch (NumberFormatException ignored) {
            // Keep the field name in the error message.
        }
        throw new IllegalArgumentException(name + AppText.get(R.string.field_invalid));
    }

    private void action(int command, Bundle data, String text) {
        if (link == null || !link.transmit(command, data)) return;
        if (command == DISCONNECT) {
            cancelTrafficInput();
            disconnectPending = true;
        }
        interactive = false;
        status.setText(text);
        buttons();
    }

    private void fail(String message) {
        if (link == null && permission == null) {
            main.removeCallbacks(waitForRuntime);
            usbSession = null;
        }
        status.setText(message);
        log.add(message);
        refreshUsb();
    }

    private void buttons() {
        boolean pending = permission != null || usbSession != null || link != null;
        connect.setEnabled(!pending && !savedPreview.blocksConnect());
        savedPreviewButton.setEnabled(!pending && !live && !roiSaving && !disconnectPending && savedPreview.canToggle());
        disconnect.setEnabled(!disconnectPending && link != null && link.remote != null && !link.expectedExit);
        save16.setEnabled(canCapture() && !changingBits && !serRecording);
        capture8.setChecked(captureBits == 8);
        capture16.setChecked(captureBits == 16);
        boolean depthEnabled=canCapture() && !changingBits && !serRecording;
        capture8.setEnabled(depthEnabled && raw8Available);
        capture16.setEnabled(depthEnabled && raw16Available);
        serButton.setText(serRecording ? "録画停止" : "SER録画");
        ssdButton.setEnabled(!checkingSsd && !roiSaving && !serRecording && !disconnectPending && !ejectPending);
        ejectButton.setEnabled(!ejectPending && !disconnectPending && !serTree.isEmpty());
        ssdButton.setText(AppText.get(checkingSsd ? R.string.capture_drive_checking : R.string.capture_drive));
        // When connected, a tap explains what is blocking recording instead of doing nothing.
        serButton.setEnabled(link != null && link.remote != null && !disconnectPending);
        boolean calibrationEnabled = canCapture() && flatAvailable && !changingBits && !serRecording;
        flatButton.setEnabled(calibrationEnabled);
        if (!flatReady && !flatRecording) showFlatChecked(false);
        flatCheck.setEnabled(calibrationEnabled && flatReady);
        refreshRoiButtons();
        refreshDisplayButtons();
        refreshLiveControls();
        refreshTrafficControls(pending);
        if (trafficRequests.queued() && !trafficRequests.inFlight() && canEditConnectedTraffic()) {
            sendNextTraffic();
        }
        maybeAutoStart();
    }

    private void refreshRoiButtons() {
        if (roiButtons == null) return;
        boolean known = connected && lastAppliedRoi != null;
        boolean enabled = canSelectRoi() && !roiOptions.isEmpty();
        String state = "shown=true candidates=" + roiOptions.size() + " confirmed=" + known + " enabled=" + enabled
                + " requested=" + roiRequested + " applied=" + roiApplied + " pendingApply=" + roiPendingChange()
                + " reason=" + (enabled ? "ready" : roiButtonBlockReason());
        if (!state.equals(lastRoiButtonState)) {
            lastRoiButtonState = state;
            log.addAsync("ROI_BUTTON_STATE " + state);
        }
        roiButtons.render(known ? roiOptions : List.of(), roiRequested, enabled);
    }

    private boolean canAdjustLiveControls() {
        return link != null && connected && interactive && live && !stalled && liveTrial != 0;
    }

    private void refreshLiveControls() {
        boolean enabled = canAdjustLiveControls();
        exposureSlider.bar.setEnabled(enabled && exposureSlider.range != null);
        gainSlider.bar.setEnabled(enabled && gainSlider.range != null);
        boolean displayEnabled = enabled || (savedPaneAttached && savedPreview.showingImage());
        brightnessSlider.setEnabled(displayEnabled);
        contrastSlider.setEnabled(displayEnabled);
        gammaSlider.setEnabled(displayEnabled);
        exposure.setEnabled(!live);
        gain.setEnabled(!live);
        offset.setEnabled(!connected || (offsetAvailable && !live));
        refreshFieldArrows();
        if (!enabled) {
            main.removeCallbacks(flushLiveControls);
            liveControls.discardPending();
        }
    }

    private void queueLiveControl(int control, double value) {
        if (!canAdjustLiveControls()) return;
        liveControls.offer(control, value);
        scheduleLiveControls();
    }

    private PreviewGamma.Settings toneSettings() {
        return new PreviewGamma.Settings(brightnessValue, contrastValue, gammaValue);
    }

    private void queueTone() {
        if (savedPaneAttached) {
            savedPreview.displaySettingsChanged();
        } else if (canAdjustLiveControls()) {
            liveControls.offerTone(toneSettings());
            scheduleLiveControls();
        }
    }

    private void showToneValues() {
        brightnessStatus.setText(AppText.get(R.string.brightness) + " " + brightnessValue);
        contrastStatus.setText(AppText.get(R.string.contrast) + " "
                + String.format(Locale.ROOT, "%.2f", contrastValue / 100.0));
    }

    private void scheduleLiveControls() {
        if (liveControls.hasPending() && !main.hasCallbacks(flushLiveControls)) {
            main.postDelayed(flushLiveControls, 75);
        }
    }

    private void sendLatestLiveControls() {
        if (!canAdjustLiveControls()) return;
        LiveControlQueue.Request request = liveControls.take();
        if (request == null) return;
        Bundle data = new Bundle();
        data.putLong("trial", liveTrial);
        data.putLong("token", request.token());
        if (Double.isFinite(request.exposure())) data.putDouble("exposure", request.exposure());
        if (Double.isFinite(request.gain())) data.putDouble("gain", request.gain());
        if (Double.isFinite(request.offset())) data.putDouble("offset", request.offset());
        if (Double.isFinite(request.gamma())) data.putInt("gamma", (int) request.gamma());
        if (Double.isFinite(request.brightness())) data.putInt("brightness", (int) request.brightness());
        if (Double.isFinite(request.contrast())) data.putInt("contrast", (int) request.contrast());
        if (!link.transmit(LIVE_CONTROLS, data)) {
            liveControls.complete(request.token());
            status.setText(AppText.get(R.string.live_request_failed));
        }
    }

    private void receiveLiveControlResult(Bundle data) {
        if (data.getLong("trial") != liveTrial || !liveControls.complete(data.getLong("token"))) return;
        Bundle exposureResult = data.getBundle("exposure");
        Bundle gainResult = data.getBundle("gain");
        if (exposureResult != null) exposureSlider.showResult(exposureResult);
        if (gainResult != null) gainSlider.showResult(gainResult);
        Bundle offsetResult = data.getBundle("offset");
        if (link != null && link.asi()) {
            if (exposureResult != null) exposure.setText(controlValue(exposureResult.getDouble("current")));
            if (gainResult != null) gain.setText(controlValue(gainResult.getDouble("current")));
        } else {
            rememberAcceptedControl(CapturePreferences.Control.EXPOSURE, exposureResult);
            rememberAcceptedControl(CapturePreferences.Control.GAIN, gainResult);
        }
        if (link == null || !link.asi()) rememberAcceptedControl(CapturePreferences.Control.OFFSET, offsetResult);
        if (offsetResult != null && !liveControls.hasPending(LiveControlQueue.OFFSET)) {
            double value = offsetResult.getDouble("current", Double.NaN);
            if (offsetRange != null && offsetRange.contains(value)) offset.setText(controlValue(value));
            String reason = offsetResult.getString("reason", "");
            if (!reason.isEmpty())
                android.widget.Toast.makeText(this, AppText.get(R.string.offset) + ": " + reason,
                        android.widget.Toast.LENGTH_SHORT).show();
        }
        if (data.containsKey("gamma") && !liveControls.hasPending(LiveControlQueue.GAMMA)) {
            PreviewGamma.Settings applied = CaptureService.readTone(data, toneSettings());
            if (applied.valid()) {
                brightnessValue = applied.brightness();
                contrastValue = applied.contrast();
                gammaValue = applied.gamma();
                brightnessSlider.setProgress(brightnessValue - PreviewGamma.BRIGHTNESS_MIN);
                contrastSlider.setProgress((contrastValue - PreviewGamma.CONTRAST_MIN) / PreviewGamma.CONTRAST_STEP);
                gammaSlider.setProgress(gammaValue - PreviewGamma.MIN);
                showToneValues();
                gammaStatus.setText(AppText.get(R.string.gamma_prefix) + gammaValue / 100.0);
            }
            if (!data.getBoolean("gammaAccepted")) status.setText(AppText.get(R.string.tone_apply_failed));
        }
        if (canAdjustLiveControls()) scheduleLiveControls();
    }

    private static String controlValue(double value) {
        return Double.isFinite(value) ? BigDecimal.valueOf(value).stripTrailingZeros().toPlainString() : AppText.get(R.string.value_unavailable);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        paneParent = root;
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        preview = new Preview();
        savedPreview = new SavedPreview(this, log, this::buttons,
                () -> requestedDisplayMode == PreviewDisplayMode.COLOR, this::toneSettings);
        preview.setContentDescription(AppText.get(R.string.live_image));
        preview.setBackgroundColor(Color.BLACK);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout.LayoutParams imageSize = new LinearLayout.LayoutParams(PREVIEW_WIDTH_PX, PREVIEW_HEIGHT_PX);
        imageSize.gravity = Gravity.CENTER_VERTICAL;
        root.addView(preview, imageSize);
        LinearLayout actions = panel;
        status = label(AppText.get(R.string.connect_hint));
        actions.addView(status);
        LinearLayout buttons = new LinearLayout(this);
        actions.addView(buttons);
        connect = button(buttons, AppText.get(R.string.button_connect), this::connect);
        disconnect = button(buttons, AppText.get(R.string.button_disconnect), () -> action(DISCONNECT, null, AppText.get(R.string.disconnecting)));
        savedPreviewButton = button(buttons, AppText.get(R.string.button_preview), this::openSavedPreview);
        savedPreviewButton.setLayoutParams(new LinearLayout.LayoutParams(0, -2, .85f));
        savedPreviewButton.setSingleLine(true);
        float actionDensity = getResources().getDisplayMetrics().density;
        int savePadding = Math.round(3 * actionDensity);
        savedPreviewButton.setPadding(savePadding, savedPreviewButton.getPaddingTop(), savePadding,
                savedPreviewButton.getPaddingBottom());
        Button diagnostic = button(buttons, AppText.get(R.string.diag_button), this::showDiagnostic);
        diagnostic.setLayoutParams(new LinearLayout.LayoutParams(0, -2, .55f));
        Button licenses = button(buttons, AppText.get(R.string.license_button), () -> LicenseDialog.show(this));
        licenses.setLayoutParams(new LinearLayout.LayoutParams(0, -2, .60f));
        licenses.setTextSize(11);
        licenses.setAllCaps(false);
        licenses.setSingleLine(true);
        int licensePadding = Math.round(2 * actionDensity);
        licenses.setPadding(licensePadding, licenses.getPaddingTop(), licensePadding, licenses.getPaddingBottom());
        ScrollView scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1));
        scroll.addView(panel);
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left == oldRight - oldLeft && bottom - top == oldBottom - oldTop) return;
            Rect window = getWindowManager().getCurrentWindowMetrics().getBounds();
            log.add("STAGE36_LAYOUT windowPx=" + window.width() + "x" + window.height()
                    + " contentPx=" + view.getWidth() + "x" + view.getHeight()
                    + " previewPx=" + preview.getWidth() + "x" + preview.getHeight()
                    + " previewX=" + preview.getLeft() + " previewY=" + preview.getTop()
                    + " controlsPx=" + scroll.getWidth() + "x" + scroll.getHeight());
        });
        panel.addView(label(AppText.get(R.string.roi_label)));
        roiButtons = new RoiButtons(this, this::selectRoi);
        panel.addView(roiButtons);
        roiButtons.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            if (l == ol && t == ot && r == or && b == ob) return;
            log.addAsync("ROI_BUTTON_LAYOUT rowPx=" + (r - l) + "x" + (b - t)
                    + " buttonPx=" + RoiChoices.buttonWidth(r - l) + "x" + (b - t)
                    + " panelX=" + l + " panelY=" + t);
        });
        displayModeLabel = label(AppText.get(R.string.display_mode));
        panel.addView(displayModeLabel);
        LinearLayout modesRow = new LinearLayout(this);
        panel.addView(modesRow);
        monoButton = button(modesRow, AppText.get(R.string.mono), () -> requestDisplayMode(PreviewDisplayMode.MONO));
        colorButton = button(modesRow, AppText.get(R.string.color), () -> requestDisplayMode(PreviewDisplayMode.COLOR));
        refreshDisplayButtons();
        LinearLayout inputs = new LinearLayout(this);
        panel.addView(inputs);
        exposure = field(inputs, AppText.get(R.string.exposure), CapturePreferences.Control.EXPOSURE);
        gain = field(inputs, AppText.get(R.string.gain), CapturePreferences.Control.GAIN);
        offset = field(inputs, AppText.get(R.string.offset), CapturePreferences.Control.OFFSET);
        addSaveButtons(panel);
        exposureSlider = new CameraSlider(panel, true);
        gainSlider = new CameraSlider(panel, false);
        addTrafficControls(panel);
        brightnessStatus = label("");
        panel.addView(brightnessStatus);
        brightnessSlider = slider(panel, PreviewGamma.BRIGHTNESS_MAX - PreviewGamma.BRIGHTNESS_MIN, progress -> {
            brightnessValue = PreviewGamma.BRIGHTNESS_MIN + progress;
            showToneValues();
            queueTone();
        });
        brightnessSlider.setContentDescription(AppText.get(R.string.brightness));
        brightnessSlider.setProgress(-PreviewGamma.BRIGHTNESS_MIN);
        contrastStatus = label("");
        panel.addView(contrastStatus);
        contrastSlider = slider(panel, (PreviewGamma.CONTRAST_MAX - PreviewGamma.CONTRAST_MIN) / PreviewGamma.CONTRAST_STEP,
                progress -> {
                    contrastValue = PreviewGamma.CONTRAST_MIN + progress * PreviewGamma.CONTRAST_STEP;
                    showToneValues();
                    queueTone();
                });
        contrastSlider.setContentDescription(AppText.get(R.string.contrast));
        contrastSlider.setProgress((contrastValue - PreviewGamma.CONTRAST_MIN) / PreviewGamma.CONTRAST_STEP);
        showToneValues();
        gammaStatus = label(AppText.get(R.string.gamma_prefix) + gammaValue / 100.0);
        panel.addView(gammaStatus);
        gammaSlider = slider(panel, PreviewGamma.MAX - PreviewGamma.MIN, progress -> {
            gammaValue = progress + PreviewGamma.MIN;
            gammaStatus.setText(AppText.get(R.string.gamma_prefix) + gammaValue / 100.0);
            queueTone();
        });
        gammaSlider.setContentDescription(AppText.get(R.string.gamma));
        gammaSlider.setProgress(PreviewGamma.DEFAULT - PreviewGamma.MIN);
        histogramView = new RgbHistogramView(this);
        int height = Math.round(168 * getResources().getDisplayMetrics().density);
        panel.addView(histogramView, new LinearLayout.LayoutParams(-1, height));
        histogramView.setVisibilityListener(this::updateHistogramVisibility);
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> updateHistogramVisibility());
        root.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> updateHistogramVisibility());
        panel.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> updateHistogramVisibility());
        histogramView.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> updateHistogramVisibility());
        metrics = label(AppText.get(R.string.metrics_title));
        panel.addView(metrics);
        usbText = label("");
        panel.addView(usbText);
        LinearLayout helpRow = new LinearLayout(this);
        panel.addView(helpRow);
        button(helpRow, AppText.get(R.string.help), this::showHelp);
        panel.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (panel.getWidth() == 0 || histogramView.getHeight() == 0) return;
                panel.removeOnLayoutChangeListener(this);
                StringBuilder geometry = new StringBuilder("TONE_PANEL_LAYOUT panel=")
                        .append(panel.getWidth()).append('x').append(panel.getHeight());
                for (int i = 0; i < panel.getChildCount(); i++) {
                    View child = panel.getChildAt(i);
                    appendPanelBounds(geometry.append(' ').append(i), child);
                    if (child instanceof LinearLayout row) {
                        for (int j = 0; j < row.getChildCount(); j++) {
                            appendPanelBounds(geometry.append(' ').append(i).append('.').append(j), row.getChildAt(j));
                        }
                    }
                }
                log.addAsync(geometry.toString());
            }
        });
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle(AppText.get(R.string.help_title))
                .setMessage(AppText.get(R.string.help_version, AppText.get(R.string.release_version))
                        + "\n\n" + AppText.get(R.string.help_body))
                .setPositiveButton(AppText.get(R.string.help_done), null).show();
    }

    private void addTrafficControls(LinearLayout panel) {
        trafficLabel = label("");
        panel.addView(trafficLabel);
        trafficSlider = new SeekBar(this);
        panel.addView(trafficSlider);
        trafficSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar view) {
                trafficDragging = true;
                main.removeCallbacks(finishTrafficInput);
            }

            @Override public void onProgressChanged(SeekBar view, int progress, boolean fromUser) {
                if (!fromUser || !view.isEnabled() || progress >= trafficChoices.length) return;
                trafficSelection = trafficChoices[progress];
                refreshTrafficControls(link != null || usbSession != null || permission != null);
                if (!trafficDragging) {
                    main.removeCallbacks(finishTrafficInput);
                    main.postDelayed(finishTrafficInput, 250);
                }
            }

            @Override public void onStopTrackingTouch(SeekBar view) {
                if (!trafficDragging) return;
                trafficDragging = false;
                requestTraffic();
            }
        });
        trafficSlider.setContentDescription(AppText.get(R.string.traffic_name));
        showTrafficChoices(OFFLINE_TRAFFIC, savedTraffic);
    }

    private static void appendPanelBounds(StringBuilder geometry, View view) {
        geometry.append('=').append(view.getLeft()).append(',').append(view.getTop()).append(',')
                .append(view.getWidth()).append('x').append(view.getHeight());
    }

    private Button measureButton(String text) {
        Button reference = new Button(this);
        reference.setText(text);
        reference.setTextSize(12);
        reference.setMinWidth(0);
        return reference;
    }

    private void openSavedPreview() {
        if (link != null || permission != null || usbSession != null || live || roiSaving
                || disconnectPending || !savedPreview.canToggle()) return;
        if (!savedPaneAttached) {
            swapSavedPane(true);
            histogramView.clear();
        }
        savedPreview.list();
    }

    private void swapSavedPane(boolean attach) {
        View oldPane = attach ? preview : savedPreview.view();
        View nextPane = attach ? savedPreview.view() : preview;
        var params = oldPane.getLayoutParams();
        paneParent.removeView(oldPane);
        paneParent.addView(nextPane, 0, params);
        savedPaneAttached = attach;
    }

    private void addSaveButtons(LinearLayout panel) {
        Button reference = measureButton(AppText.get(R.string.save_hint));
        LinearLayout row = new LinearLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                reference.measure(width, height);
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(reference.getMeasuredHeight(), MeasureSpec.EXACTLY));
            }
        };
        row.setGravity(Gravity.CENTER_VERTICAL);
        serTree = getPreferences(MODE_PRIVATE).getString("captureDrive", "");
        ssdButton = button(row, AppText.get(R.string.capture_drive), this::chooseCaptureDrive);
        ejectButton = button(row, AppText.get(R.string.ssd_remove), this::requestDriveRemoval);
        save16 = button(row, AppText.get(R.string.save_16), () -> saveFrame(captureBits));
        serButton = button(row, "SER録画", () -> {
            if (link == null) return;
            if (serRecording) {
                Bundle stop = new Bundle();
                stop.putBoolean("serStop", true);
                link.transmit(SAVE, stop);
                return;
            }
            if (checkingSsd) {
                serBlocked(R.string.capture_drive_checking);
                return;
            }
            if (!canCapture() || roiApplied == null) {
                serBlocked(roiSaving ? R.string.ser_capture_busy : R.string.ser_live_required);
                return;
            }
            if (changingBits) {
                serBlocked(R.string.ser_capture_busy);
                return;
            }
            if (!captureDriveAvailable()) {
                serBlocked(R.string.ser_drive_reselect);
                chooseCaptureDrive();
                return;
            }
            Bundle settings = restartSettings(roiApplied);
            settings.putInt("saveBits", captureBits);
            settings.putBoolean("serStart", true);
            settings.putBoolean("applyFlat", flatCheck.isChecked() && flatReady);
            settings.putString("serTree", serTree);
            log.addAsync("SER_START_TAP flat=" + settings.getBoolean("applyFlat"));
            if (link.transmit(SAVE, settings)) {
                roiSaving = true;
                status.setText(AppText.get(R.string.ser_starting));
                buttons();
            }
        });
        panel.addView(row);
        LinearLayout flatRow = new LinearLayout(this);
        flatRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView bitLabel = label(AppText.get(R.string.capture_depth_label));
        bitLabel.setSingleLine(true);
        flatRow.addView(bitLabel, new LinearLayout.LayoutParams(-2, -2));
        capture8 = depthCheck(flatRow, 8);
        capture16 = depthCheck(flatRow, 16);
        float density = getResources().getDisplayMetrics().density;
        View bitDivider = new View(this);
        bitDivider.setBackgroundColor(0xff9b9b9b);
        LinearLayout.LayoutParams dividerLayout = new LinearLayout.LayoutParams(
                Math.max(1, Math.round(density)), Math.round(24 * density));
        dividerLayout.setMargins(Math.round(5 * density), 0, Math.round(7 * density), 0);
        flatRow.addView(bitDivider, dividerLayout);
        flatButton = button(flatRow, AppText.get(R.string.flat_button), this::shootFlat);
        flatCheck = new android.widget.CheckBox(this);
        flatCheck.setText(AppText.get(R.string.flat_check));
        flatCheck.setTextColor(android.graphics.Color.WHITE);
        flatCheck.setButtonTintList(null);
        flatCheck.setButtonDrawable(R.drawable.flat_check_states);
        flatCheck.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        flatCheck.setCompoundDrawablePadding((int)(getResources().getDisplayMetrics().density * 6 + .5f));
        flatCheck.setOnCheckedChangeListener((button, checked) -> {
            if (applyingFlatState || link == null || disconnectPending) return;
            Bundle settings = new Bundle();
            settings.putBoolean("enabled", checked);
            link.transmit(FLAT_DISPLAY, settings);
        });
        flatRow.addView(flatCheck);
        panel.addView(flatRow);
        flatStatus = label(AppText.get(R.string.flat_idle));
        panel.addView(flatStatus);
    }

    private android.widget.CheckBox depthCheck(LinearLayout row, int bits) {
        var box = new android.widget.CheckBox(this);
        box.setText(Integer.toString(bits));
        box.setContentDescription(AppText.get(bits == 8 ? R.string.capture_depth_8 : R.string.capture_depth_16));
        box.setSingleLine(true);
        box.setTextColor(android.graphics.Color.WHITE);
        box.setButtonTintList(null);
        box.setButtonDrawable(R.drawable.flat_check_states);
        row.addView(box, new LinearLayout.LayoutParams(-2, -2));
        box.setOnClickListener(v -> {
            if (!changingBits && !serRecording && canCapture() && bits != captureBits
                    && (bits == 8 || raw16Available) && roiApplied != null && link != null) {
                Bundle request = restartSettings(roiApplied);
                request.putInt("captureBits", bits);
                changingBits = link.transmit(CAPTURE_BITS, request);
                if (changingBits) status.setText(AppText.get(R.string.capture_depth_changing));
            }
            buttons();
        });
        return box;
    }

    private void requestDriveRemoval() {
        if (ejectPending || serTree.isEmpty()) return;
        if (checkingSsd || roiSaving || serRecording || disconnectPending) {
            status.setText(AppText.get(R.string.ssd_remove_busy));
            return;
        }
        if (link != null && !link.boot() && link.remote != null) {
            if (link.transmit(SSD_REMOVE, new Bundle())) {
                ejectPending = true;
                buttons();
            } else status.setText(AppText.get(R.string.ssd_remove_busy));
        } else driveClosed();
    }

    private void driveClosed() {
        new AlertDialog.Builder(this)
                .setTitle(AppText.get(R.string.ssd_remove))
                .setMessage(AppText.get(R.string.ssd_remove_next))
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    serTree = "";
                    getPreferences(MODE_PRIVATE).edit().remove("captureDrive").apply();
                    buttons();
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
                    } catch (RuntimeException e) {
                        status.setText(AppText.get(R.string.ssd_remove_shutdown));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void serBlocked(int reason) {
        status.setText(AppText.get(reason));
        log.addAsync("SER_START_UI_BLOCK " + getResources().getResourceEntryName(reason)
                + " live=" + live + " saving=" + roiSaving + " raw16=" + raw16Available);
    }

    private void chooseCaptureDrive() {
        if (checkingSsd || roiSaving || serRecording || disconnectPending) return;
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION),
                PICK_SER_FOLDER);
        } catch (RuntimeException e) {
            status.setText(AppText.get(R.string.capture_drive_error, e.getClass().getSimpleName()));
        }
    }

    private boolean captureDriveAvailable() {
        if (serTree.isEmpty()) return false;
        try {
            android.net.Uri tree = android.net.Uri.parse(serTree);
            boolean granted = getContentResolver().getPersistedUriPermissions().stream()
                    .anyMatch(p -> tree.equals(p.getUri()) && p.isReadPermission() && p.isWritePermission());
            if (!granted) return false;
            if (!"com.android.externalstorage.documents".equals(tree.getAuthority())) return true;
            String id = android.provider.DocumentsContract.getTreeDocumentId(tree);
            int separator = id.indexOf(':');
            if (separator <= 0) return true; // Provider still validates non-volume document IDs.
            String volumeId = id.substring(0, separator);
            if (!volumeId.matches("(?i)[0-9a-f]{4}-[0-9a-f]{4}|[0-9a-f]{16}|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
                return true;
            android.os.storage.StorageManager storage = getSystemService(android.os.storage.StorageManager.class);
            if (storage == null) return true;
            var volumes = storage.getStorageVolumes();
            for (var volume : volumes)
                if (volumeId.equalsIgnoreCase(volume.getUuid()))
                    return android.os.Environment.MEDIA_MOUNTED.equals(volume.getState());
            // Some vendor builds do not expose removable UUIDs to apps; leave the provider in charge.
            return volumes.stream().noneMatch(v -> v.isRemovable() && v.getUuid() != null);
        } catch (RuntimeException e) {
            log.addAsync("SER_DRIVE_CHECK " + e.getClass().getSimpleName());
            return false;
        }
    }

    private void showFlatChecked(boolean checked) {
        applyingFlatState = true;
        try { flatCheck.setChecked(checked); }
        finally { applyingFlatState = false; }
    }

    private void readFlatUi(Bundle data) {
        if (!data.containsKey("flatAvailable")) return;
        flatAvailable = data.getBoolean("flatAvailable");
        flatReady = data.getBoolean("flatReady");
        flatRecording = data.getBoolean("serFlatActive");
        showFlatChecked(data.getBoolean("flatChecked"));
        flatStatus.setText(data.getString("flatResult", ""));
    }

    private void shootFlat() {
        if (!canCapture() || changingBits || serRecording || !flatAvailable || roiApplied == null || link == null) return;
        if (!captureDriveAvailable()) {
            status.setText(AppText.get(R.string.flat_drive_required));
            chooseCaptureDrive();
            return;
        }
        Bundle settings = restartSettings(roiApplied);
        settings.putInt("saveBits", captureBits);
        settings.putString("serTree", serTree);
        settings.putBoolean("flatCapture", true);
        if (link.transmit(SAVE, settings)) {
            roiSaving = true;
            buttons();
        }
    }

    private final class CameraSlider {
        final boolean isExposure;
        final String key, name;
        final int control;
        final TextView detail;
        final SeekBar bar;
        SdkControlRange range;

        CameraSlider(LinearLayout panel, boolean isExposure) {
            this.isExposure = isExposure;
            key = isExposure ? "exposure" : "gain";
            name = AppText.get(isExposure ? R.string.live_exposure : R.string.live_gain);
            control = isExposure ? LiveControlQueue.EXPOSURE : LiveControlQueue.GAIN;
            detail = label(name + AppText.get(R.string.sdk_range_pending));
            panel.addView(detail);
            bar = slider(panel, 1, progress -> {
                if (range == null) return;
                double requested = range.valueAt(progress, isExposure);
                detail.setText(name + AppText.get(R.string.requested) + controlValue(requested));
                queueLiveControl(control, requested);
            });
            bar.setContentDescription(name);
        }

        void bindRange(Bundle data) {
            range = SdkControlRange.from(data.getDoubleArray(key + "Range"));
            if (range == null) {
                detail.setText(name + AppText.get(R.string.sdk_range_pending));
                return;
            }
            double value = data.getDouble(key, Double.NaN);
            bar.setMax(range.sliderMax());
            bar.setProgress(range.progressFor(value, isExposure));
            detail.setText(name + " SDK " + controlValue(value) + AppText.get(R.string.range) + controlValue(range.min)
                    + AppText.get(R.string.range_separator) + controlValue(range.max) + AppText.get(R.string.step) + controlValue(range.step));
        }

        void showResult(Bundle data) {
            double value = data.getDouble("readback", Double.NaN);
            if (liveControls.hasPending(control)) return;
            double actual = data.getDouble("current", value);
            if (range != null && range.contains(actual)) {
                (isExposure ? exposure : gain).setText(controlValue(actual));
            }
            String reason = data.getString("reason", "");
            String ret = data.containsKey("sdkRet") ? Integer.toString(data.getInt("sdkRet")) : AppText.get(R.string.sdk_not_called);
            String sdkStatus = isExposure && "0".equals(ret) ? "" : " / SDK ret=" + ret;
            detail.setText(name + AppText.get(R.string.requested) + controlValue(data.getDouble("requested")) + sdkStatus
                    + AppText.get(R.string.sdk_readback) + controlValue(value)
                    + (reason.isEmpty() ? AppText.get(R.string.sdk_applied) : " / " + reason));
        }
    }

    private void requestDisplayMode(PreviewDisplayMode mode) {
        if (mode == PreviewDisplayMode.COLOR && connected && !bayerAvailable) return;
        if (requestedDisplayMode == mode) return;
        requestedDisplayMode = mode;
        queueCapturePreference().putBoolean("preview_color", mode == PreviewDisplayMode.COLOR);
        refreshDisplayButtons();
        if (link != null && link.asi()) {
            Bundle modeSetting = new Bundle(); modeSetting.putBoolean("asiColor",mode == PreviewDisplayMode.COLOR);
            link.transmit(SELECT_CAMERA,modeSetting);
        }
        if (savedPaneAttached) savedPreview.displaySettingsChanged();
        preview.queueZoomRequest();
    }

    private void refreshDisplayButtons() {
        boolean canChange = !connected || interactive;
        boolean canUseColor = !connected || bayerAvailable;
        PreviewDisplayMode selected = requestedDisplayMode.applied(canUseColor);
        styleDisplayButton(monoButton, selected == PreviewDisplayMode.MONO, canChange);
        styleDisplayButton(colorButton, selected == PreviewDisplayMode.COLOR, canChange && canUseColor);
        displayModeLabel.setText(connected && bayerUnknown
                ? AppText.get(R.string.display_mode_unknown) : AppText.get(R.string.display_mode));
    }

    private void styleDisplayButton(Button control, boolean selected, boolean enabled) {
        control.setSelected(selected);
        control.setEnabled(enabled);
        control.setStateDescription(selected ? AppText.get(R.string.selected) : AppText.get(R.string.not_selected));
        control.setTextColor(Color.WHITE);
        control.setBackgroundTintList(ColorStateList.valueOf(selected ? 0xff1565c0 : 0xff343e4d));
    }

    private SeekBar slider(LinearLayout panel, int max, IntConsumer onChange) {
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setEnabled(false);
        panel.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar view, int progress, boolean fromUser) {
                if (fromUser && view.isEnabled()) onChange.accept(progress);
            }

            @Override public void onStartTrackingTouch(SeekBar view) {}
            @Override public void onStopTrackingTouch(SeekBar view) {}
        });
        return bar;
    }

    private TextView label(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(0xffe5ebf5);
        view.setPadding(12, 6, 12, 6);
        return view;
    }

    private Button button(LinearLayout row, String text, Runnable action) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(12);
        button.setMinWidth(0);
        if (row.getOrientation() == LinearLayout.HORIZONTAL) {
            row.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
        } else row.addView(button);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private void showDiagnostic() {
        var current = new java.util.LinkedHashMap<>(diagnosticValues);
        try {
            var info = getPackageManager().getPackageInfo(getPackageName(), 0);
            current.put("app_version", info.versionName);
            current.put("version_code", info.getLongVersionCode());
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        long snapshotAt = SystemClock.elapsedRealtime();
        current.put("snapshot_elapsed_realtime_ms", snapshotAt);
        addFrameAge(current, "frame_polling", "last_frame_elapsed_ms", snapshotAt);
        addFrameAge(current, "raw16_frame_polling", "raw16_last_frame_elapsed_ms", snapshotAt);
        current.put("device_model", Build.MODEL);
        current.put("android_version", Build.VERSION.RELEASE);
        current.put("os_build", Build.DISPLAY);
        current.put("sdk_headers", AppText.get(R.string.diagnostic_sdk_headers));
        current.put("sdk_archive_sha256", AppText.get(R.string.diagnostic_sdk_zip_hash));
        current.put("sdk_static_library_sha256", AppText.get(R.string.diagnostic_sdk_hash));
        current.put("sdk_ram_fw_count", getResources().getInteger(R.integer.diagnostic_sdk_fw_count));
        current.put("usb_devices", usbObservations);
        var snapshot = diagnostics.snapshot();
        var first = diagnostics.firstFailure();
        var last = diagnostics.lastSuccess();
        int dropped = diagnostics.dropped();
        DiagnosticDialog.show(this, input -> DiagnosticReport.create(current, snapshot, dropped, first, last,
                input.outcome(), input.model(), input.hub(), input.power(), input.notes(), false));
    }

    private static void addFrameAge(java.util.Map<String, Object> values, String source, String field, long now) {
        if (values.get(source) instanceof java.util.Map<?, ?> counts) {
            Object lastFrame = counts.get("last_valid_elapsed_realtime_ms");
            values.put(field, lastFrame instanceof Number at ? Math.max(0, now - at.longValue()) : null);
        }
    }

    @SuppressWarnings("deprecation")
    void saveDiagnosticDocument(String format, String text) {
        String extension = "JSON".equals(format) ? "json" : "Markdown".equals(format) ? "md" : "txt";
        Intent request = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("JSON".equals(format) ? "application/json" : "text/plain")
                .putExtra(Intent.EXTRA_TITLE, "Astro-Camera-VR-diagnostic." + extension);
        pendingDiagnosticExport = text;
        try {
            startActivityForResult(request, SAVE_DIAGNOSTIC);
        } catch (RuntimeException e) {
            pendingDiagnosticExport = null;
            diagnosticExportResult(false);
        }
    }

    @Override @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_SER_FOLDER) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
            android.net.Uri uri = data.getData();
            int requiredFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            if ((data.getFlags() & requiredFlags) != requiredFlags) {
                status.setText(AppText.get(R.string.capture_drive_error, "read/write permission"));
                return;
            }
            checkingSsd = true;
            buttons();
            new Thread(() -> {
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    String day = CaptureSaveLayout.folder(java.time.Instant.now(), java.time.ZoneId.systemDefault());
                    new SerTree(getContentResolver(), uri, day).probe();
                    runOnUiThread(() -> {
                        serTree = uri.toString();
                        getPreferences(MODE_PRIVATE).edit().putString("captureDrive", serTree).apply();
                        checkingSsd = false;
                        buttons();
                        status.setText(AppText.get(R.string.capture_drive_ready, day));
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        checkingSsd = false;
                        buttons();
                        status.setText(AppText.get(R.string.capture_drive_error, e.getMessage()));
                    });
                }
            }, "SSD-probe").start();
            return;
        }
        if (requestCode != SAVE_DIAGNOSTIC) return;
        String text = pendingDiagnosticExport;
        pendingDiagnosticExport = null;
        if (resultCode != RESULT_OK || data == null || data.getData() == null || text == null) return;
        android.net.Uri target = data.getData();
        new Thread(() -> {
            boolean saved;
            try (var stream = getContentResolver().openOutputStream(target, "wt")) {
                saved = stream != null;
                if (saved) stream.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch (java.io.IOException | RuntimeException e) {
                saved = false;
            }
            boolean success = saved;
            main.post(() -> diagnosticExportResult(success));
        }, "AstroCamera-DiagnosticExport").start();
    }

    private void diagnosticExportResult(boolean saved) {
        android.widget.Toast.makeText(this, AppText.get(saved ? R.string.diag_saved : R.string.diag_save_failed),
                android.widget.Toast.LENGTH_SHORT).show();
    }

    private boolean canNudge(int column) {
        if (!connected) return link == null && usbSession == null && permission == null;
        if (!canAdjustLiveControls()) return false;
        return (column == 0 ? exposureSlider.range : column == 1 ? gainSlider.range : offsetRange) != null;
    }

    private void refreshFieldArrows() {
        for (int column = 0; column < fieldArrows.length; column++)
            for (Button arrow : fieldArrows[column])
                if (arrow != null) arrow.setEnabled(canNudge(column));
    }

    private void nudgeField(EditText edit, String name, int column, int direction) {
        if (!canNudge(column)) return;
        double max = column == 0 ? 900_000_000 : Double.MAX_VALUE;
        final double current;
        try {
            current = number(edit, name, Double.MAX_VALUE);
        } catch (IllegalArgumentException invalid) {
            edit.setError(invalid.getMessage());
            return;
        }
        CameraSlider slider = column == 0 ? exposureSlider : column == 1 ? gainSlider : null;
        SdkControlRange range = !connected ? null : slider != null ? slider.range : offsetRange;
        double updated = SdkControlRange.nudge(current, direction * (column == 0 ? 100 : 1),
                column == 0 ? 1 : 0, max, range);
        if (SdkControlRange.sameValue(current, updated)) return;
        edit.setText(controlValue(updated));
        if (!connected) return;
        if (slider != null) {
            slider.bar.setProgress(range.progressFor(updated, column == 0));
            slider.detail.setText(slider.name + AppText.get(R.string.requested) + controlValue(updated));
        }
        queueLiveControl(slider != null ? slider.control : LiveControlQueue.OFFSET, updated);
    }

    private EditText field(LinearLayout row, String name, CapturePreferences.Control control) {
        int index = control.ordinal();
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        column.addView(label(name));
        EditText edit = new EditText(this);
        edit.setSingleLine(true);
        edit.setHint(name);
        edit.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        edit.setGravity(Gravity.CENTER);
        edit.setTextColor(0xffffffff);
        edit.setHintTextColor(0xffbdc5d1);
        GradientDrawable inputBackground = new GradientDrawable();
        inputBackground.setColor(0xff30343b);
        inputBackground.setCornerRadius(4 * getResources().getDisplayMetrics().density);
        edit.setBackground(inputBackground);
        int padding = Math.round(8 * getResources().getDisplayMetrics().density);
        edit.setPadding(padding, padding, padding, padding);
        edit.setText(controlValue(savedControls[index]));
        edit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                if (!connected && link == null && permission == null && usbSession == null)
                    rememberControl(control, control.read(text.toString(), Double.NaN));
            }
        });
        float density = getResources().getDisplayMetrics().density;
        LinearLayout valueRow = new LinearLayout(this);
        valueRow.setGravity(Gravity.CENTER_VERTICAL);
        column.addView(valueRow, new LinearLayout.LayoutParams(-1, -2));
        valueRow.addView(edit, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout arrows = new LinearLayout(this);
        arrows.setOrientation(LinearLayout.VERTICAL);
        valueRow.addView(arrows, new LinearLayout.LayoutParams(Math.round(38 * density), -2));
        for (int i = 0; i < 2; i++) {
            int direction = i == 0 ? 1 : -1;
            Button arrow = new Button(this);
            arrow.setText(i == 0 ? "\u25B2" : "\u25BC");
            arrow.setTextSize(13);
            arrow.setMinHeight(0);
            arrow.setMinimumHeight(0);
            arrow.setPadding(0, 0, 0, 0);
            arrow.setContentDescription(AppText.get(i == 0 ? R.string.step_up : R.string.step_down, name));
            arrow.setOnClickListener(view -> nudgeField(edit, name, index, direction));
            arrows.addView(arrow, new LinearLayout.LayoutParams(-1, Math.round(28 * density)));
            fieldArrows[index][i] = arrow;
        }
        return edit;
    }

    private final class Preview extends View {
        private final Paint paint = new Paint();
        private final Rect destination = new Rect();
        private final ZoomCenter zoomCenter = new ZoomCenter();
        private final ZoomPress zoomPress = new ZoomPress();
        private final ZoomRevisions zoomRevisions = new ZoomRevisions();
        private final Paint centerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] windowOrigin = new int[2];
        private Bitmap bitmap;
        private int[] localPixels;
        private boolean hasFrame, logGeometry = true;
        private boolean halfFrame, centerDrawPending = true;
        private int sourceWidth = ZoomCenter.RAW_WIDTH, sourceHeight = ZoomCenter.RAW_HEIGHT;
        private RoiChoices.Size fitted;
        private double desiredZoom = ZoomViewport.MIN_SCALE;
        private ZoomViewport frameViewport, displayedViewport;
        private Bundle zoomFrameInfo;
        private long frameRevision, pendingZoomRevision, zoomInFlight, lastZoomLogMs;
        private long lastSentCenterRevision;
        private float pendingMarkerX, pendingMarkerY;
        private Bundle geometryToLog;
        private int frameGamma, drawnGamma;
        private long submitted, drawn, lastDrawnToken;

        Preview() {
            super(MainActivity.this);
            paint.setFilterBitmap(false);
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            geometryToLog = null;
            if (live) clearFrame();
            log.add("PREVIEW_VIEW viewPx=" + w + "x" + h);
            sendPreviewSize(link);
        }

        void clearFrame() {
            hasFrame = false;
            fitted = null;
            logGeometry = true;
            geometryToLog = null;
            drawnGamma = 0;
            centerDrawPending = true;
            frameViewport = displayedViewport = null;
            zoomFrameInfo = null;
            invalidate();
        }

        void setRawSize(int width, int height) {
            if (sourceWidth == width && sourceHeight == height) return;
            resetRoiPosition(width, height);
        }

        void resetRoiPosition(int width, int height) {
            zoomCenter.selectRaw(width / 2, height / 2);
            desiredZoom = ZoomViewport.MIN_SCALE;
            fitted = null;
            sourceWidth = width;
            sourceHeight = height;
        }

        boolean handleZoomScroll(MotionEvent event) {
            if (event.getActionMasked() != MotionEvent.ACTION_SCROLL
                    || !event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)
                    || !live || stalled || !zoomHit(event.getX(), event.getY())) return false;
            float amount = ZoomViewport.verticalScroll(event.getAxisValue(MotionEvent.AXIS_VSCROLL),
                    event.getAxisValue(MotionEvent.AXIS_HSCROLL), event.getAxisValue(MotionEvent.AXIS_SCROLL));
            if (amount == 0) return false;
            changeZoom(ZoomViewport.scaleAfterScroll(desiredZoom, amount), amount, "scroll", event.getEventTime());
            return true;
        }

        void changeZoom(double scale, float input, String cause, long eventTime) {
            if (desiredZoom == scale) return;
            log.addAsync("ZOOM_CHANGE from=" + desiredZoom + " to=" + scale + " input=" + input + " cause=" + cause
                    + " rawX=" + zoomCenter.rawX() + " rawY=" + zoomCenter.rawY() + " trial=" + liveTrial
                    + " eventTimeMs=" + eventTime);
            desiredZoom = scale;
            queueZoomRequest();
        }

        void putZoomSettings(Bundle data) {
            data.putDouble("zoomScale", desiredZoom);
            data.putInt("rawX", zoomCenter.rawX());
            data.putInt("rawY", zoomCenter.rawY());
            data.putLong("centerRevision", zoomRevisions.center());
            data.putBoolean("previewColor", requestedDisplayMode == PreviewDisplayMode.COLOR && (!connected || bayerAvailable));
        }

        void clearZoomRequests() {
            zoomInFlight = 0;
            pendingZoomRevision = 0;
            lastSentCenterRevision = 0;
        }

        void zoomAcknowledged(Bundle data) {
            if (zoomInFlight == 0 || data.getLong("zoomRevision") != zoomInFlight
                    || data.getLong("trial") != liveTrial) return;
            zoomInFlight = 0;
            sendPendingZoom();
        }

        private void queueZoomRequest() {
            // The Activity always retains the latest settings, including between LIVE sessions.
            pendingZoomRevision = zoomRevisions.request(false);
            sendPendingZoom();
        }

        private void sendPendingZoom() {
            if (pendingZoomRevision == 0 || zoomInFlight != 0 || link == null || !connected || !interactive
                    || !live || stalled || !halfFrame) return;
            Bundle data = new Bundle();
            putZoomSettings(data);
            data.putLong("trial", liveTrial);
            data.putLong("zoomRevision", pendingZoomRevision);
            long sentNs = SystemClock.elapsedRealtimeNanos();
            if (link.transmit(ZOOM, data)) {
                zoomInFlight = pendingZoomRevision;
                pendingZoomRevision = 0;
                long centerRevision = zoomRevisions.center();
                if (centerRevision > lastSentCenterRevision) {
                    lastSentCenterRevision = centerRevision;
                    log.addAsync("ZOOM_CENTER_IPC centerRevision=" + centerRevision + " zoomRevision=" + zoomInFlight
                            + " ipcSentNs=" + sentNs + " trial=" + liveTrial);
                }
            }
        }

        boolean handleZoomPress(MotionEvent event, ZoomPress.Route route) {
            if (!event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return false;
            int action = event.getActionMasked();
            int device = event.getDeviceId();
            long down = event.getDownTime(), at = event.getEventTime();
            boolean touch = route == ZoomPress.Route.TOUCH;
            boolean starts = touch ? action == MotionEvent.ACTION_DOWN : action == MotionEvent.ACTION_BUTTON_PRESS;
            if (!starts) {
                boolean ends = touch ? action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                        : action == MotionEvent.ACTION_BUTTON_RELEASE
                        && event.getActionButton() == MotionEvent.BUTTON_PRIMARY;
                boolean continues = touch && (action == MotionEvent.ACTION_MOVE
                        || action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP);
                return (ends || continues) && zoomPress.continuation(route, device, down, at, ends);
            }
            getLocationInWindow(windowOrigin);
            float x = ZoomCenter.viewCoordinate(event.getX(), windowOrigin[0]);
            float y = ZoomCenter.viewCoordinate(event.getY(), windowOrigin[1]);
            ZoomCenter.Picture picture = hasFrame && halfFrame && isShown() && displayedViewport != null
                    ? new ZoomCenter.Picture(destination.left, destination.top, destination.right, destination.bottom,
                            displayedViewport) : null;
            int buttons = event.getButtonState();
            boolean primary = touch ? buttons == 0 || (buttons & MotionEvent.BUTTON_PRIMARY) != 0
                    : event.getActionButton() == MotionEvent.BUTTON_PRIMARY;
            if (!primary) {
                zoomInput.center(event, route, ZoomPress.Decision.REJECT, "non_primary", x, y, picture, null,
                        zoomRevisions.center(), 0, liveTrial);
                return false;
            }
            ZoomCenter.RawPoint raw = picture == null ? null : picture.pick(x, y);
            ZoomPress.Decision decision = zoomPress.start(route, device, down, at, raw != null);
            long markerUpdatedNs = 0;
            String reason;
            if (decision == ZoomPress.Decision.ACCEPT) {
                selectZoomCenter(raw, x, y);
                markerUpdatedNs = SystemClock.elapsedRealtimeNanos();
                reason = "primary_press";
            } else if (decision == ZoomPress.Decision.REJECT) {
                boolean inView = x >= 0 && y >= 0 && x < getWidth() && y < getHeight();
                reason = !inView ? "outside_preview" : picture == null ? "no_drawn_zoom_image" : "image_margin";
            } else {
                reason = "same_operation";
            }
            zoomInput.center(event, route, decision, reason, x, y, picture, raw,
                    zoomRevisions.center(), markerUpdatedNs, liveTrial);
            if (decision == ZoomPress.Decision.ACCEPT) sendPendingZoom();
            return decision.consumed;
        }

        private boolean zoomHit(float windowX, float windowY) {
            if (!hasFrame || !halfFrame || !isShown()) return false;
            getLocationInWindow(windowOrigin);
            float viewX = ZoomCenter.viewCoordinate(windowX, windowOrigin[0]);
            float viewY = ZoomCenter.viewCoordinate(windowY, windowOrigin[1]);
            return displayedViewport != null && viewX >= destination.left && viewX < destination.right
                    && viewY >= destination.top && viewY < destination.bottom;
        }

        private void selectZoomCenter(ZoomCenter.RawPoint raw, float viewX, float viewY) {
            zoomCenter.selectRaw(raw.x(), raw.y());
            pendingMarkerX = viewX;
            pendingMarkerY = viewY;
            pendingZoomRevision = zoomRevisions.request(true);
            centerDrawPending = true;
            invalidate();
        }

        void show(IntBuffer data, Bundle frame) {
            int viewWidth = getWidth();
            int viewHeight = getHeight();
            if (frame.getInt("viewWidth") != viewWidth || frame.getInt("viewHeight") != viewHeight) return;
            int w = frame.getInt("w");
            int h = frame.getInt("h");
            if (w <= 0 || h <= 0 || w > viewWidth || h > viewHeight || (long) w * h > data.capacity()) return;
            if (frame.containsKey("zoomScale")) {
                if (frame.getLong("zoomTrial") != liveTrial) return;
                if (!zoomRevisions.acceptFrame(frame.getLong("zoomRevision"))) {
                    sendPendingZoom();
                    return;
                }
            }
            boolean resized = bitmap == null || bitmap.getWidth() != w || bitmap.getHeight() != h;
            if (resized) {
                Bitmap candidate = null;
                try {
                    candidate = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    localPixels = new int[w * h];
                } catch (OutOfMemoryError e) {
                    if (candidate != null) candidate.recycle();
                    log.addAsync("PREVIEW_ALLOCATION_FAILED outputPx=" + w + "x" + h);
                    return;
                }
                bitmap = candidate;
                // CaptureService supplies opaque ARGB pixels, including for RAW8.
                bitmap.setHasAlpha(false);
                bitmap.setDensity(Bitmap.DENSITY_NONE);
            }
            boolean firstInView = !hasFrame;
            data.position(0);
            data.get(localPixels);
            bitmap.setPixels(localPixels, 0, w, 0, 0, w, h);
            hasFrame = true;
            boolean isHalf = frame.getBoolean("half");
            centerDrawPending |= isHalf && !halfFrame;
            halfFrame = isHalf;
            frameGamma = frame.getInt("gamma");
            if (frame.containsKey("zoomScale")) {
                long revision = frame.getLong("zoomRevision");
                if (frameViewport == null || revision != frameRevision) {
                    frameViewport = new ZoomViewport(frame.getDouble("zoomLeft"), frame.getDouble("zoomTop"),
                            frame.getDouble("zoomWidth"), frame.getDouble("zoomHeight"), frame.getDouble("zoomScale"),
                            frame.getInt("sourceWidth"), frame.getInt("sourceHeight"), w, h);
                    frameRevision = revision;
                }
                zoomFrameInfo = frame;
            } else {
                frameViewport = null;
                zoomFrameInfo = null;
            }
            if (firstInView) log.addAsync("PREVIEW_FIRST_ACCEPTED trial=" + liveTrial
                    + " sequence=" + frame.getLong("frameSequence") + " formatGeneration=" + frame.getLong(FORMAT_GENERATION));
            if (logGeometry) geometryToLog = frame;
            sendPendingZoom();
            submitted++;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!hasFrame) return;
            int w = bitmap.getWidth();
            int h = bitmap.getHeight();
            int dw = w, dh = h;
            if (halfFrame && (sourceWidth != RoiChoices.DEFAULT.width() || sourceHeight != RoiChoices.DEFAULT.height())) {
                if (fitted == null) fitted = RoiChoices.fit(sourceWidth, sourceHeight, getWidth(), getHeight());
                dw = fitted.width();
                dh = fitted.height();
            }
            int left = (getWidth() - dw) / 2;
            int top = (getHeight() - dh) / 2;
            destination.set(left, top, left + dw, top + dh);
            canvas.drawBitmap(bitmap, null, destination, paint);
            recordZoomDraw();
            if (halfFrame) drawZoomCenter(canvas, left, top);
            if (lastDrawnToken != submitted) {
                lastDrawnToken = submitted;
                drawn++;
                if (frameGamma > 0 && frameGamma != drawnGamma) {
                    drawnGamma = frameGamma;
                    log.add("PREVIEW_GAMMA_DRAW gamma=" + drawnGamma / 100.0 + " trial=" + liveTrial);
                }
            }
            if (geometryToLog != null) {
                Bundle frame = geometryToLog;
                int sourceWidth = frame.getInt("sourceWidth");
                int sourceHeight = frame.getInt("sourceHeight");
                String sourcePx = " sourcePx=" + sourceWidth + "x" + sourceHeight;
                String viewPx = " viewPx=" + getWidth() + "x" + getHeight();
                String drawPosition = " drawX=" + left + " drawY=" + top;
                double drawScale = (double) destination.width() / w;
                String rendering = " bitmapDensity=" + bitmap.getDensity() + " canvasDensity=" + canvas.getDensity()
                        + " filter=" + paint.isFilterBitmap();
                if (frame.getBoolean("half") && (frame.getDouble("zoomScale") == ZoomViewport.MIN_SCALE)) {
                    log.add("PREVIEW_HALF" + sourcePx + " sourceRect=0,0," + sourceWidth + "," + sourceHeight
                            + viewPx + " outputPx=" + w + "x" + h + " imageScale=" + (double) dw / sourceWidth
                            + " fitPx=" + dw + "x" + dh + " drawScale=" + drawScale + " method=" + displayedViewport.method()
                            + " debayer=" + frame.getBoolean("debayered")
                            + drawPosition + rendering);
                } else if (!frame.getBoolean("half")) {
                    log.add("PREVIEW_1TO1" + sourcePx + viewPx
                            + " cropX=" + frame.getInt("cropX") + " cropY=" + frame.getInt("cropY")
                            + " cropPx=" + w + "x" + h + drawPosition + " scaleX=" + drawScale
                            + " scaleY=" + (double) destination.height() / h + rendering);
                }
                geometryToLog = null;
                logGeometry = false;
            }
        }

        private void recordZoomDraw() {
            boolean changed = displayedViewport != frameViewport;
            if (changed) {
                displayedViewport = frameViewport;
                centerDrawPending = true;
            }
            if (displayedViewport == null || lastDrawnToken == submitted) return;
            long now = SystemClock.elapsedRealtime();
            if (!changed && now - lastZoomLogMs < 1000) return;
            lastZoomLogMs = now;
            log.add("ZOOM_RENDER sourcePx=" + displayedViewport.rawWidth() + "x" + displayedViewport.rawHeight()
                    + " sourceRect=" + displayedViewport.sourceRect() + " outputPx=" + bitmap.getWidth() + "x" + bitmap.getHeight()
                    + " viewPx=" + getWidth() + "x" + getHeight() + " imageScale=" + displayedViewport.scale()
                    + " drawScale=" + (double) destination.width() / bitmap.getWidth() + " method=" + displayedViewport.method()
                    + " cropCenterX=" + displayedViewport.centerX() + " cropCenterY=" + displayedViewport.centerY()
                    + " gamma=" + frameGamma / 100.0 + " frame=" + zoomFrameInfo.getLong("zoomFrame")
                    + " trial=" + zoomFrameInfo.getLong("zoomTrial") + " revision=" + frameRevision
                    + " processUs=" + zoomFrameInfo.getLong("zoomProcessUs") + " cached=" + zoomFrameInfo.getBoolean("zoomCached")
                     + " debayered=" + zoomFrameInfo.getBoolean("debayered")
                    + " displayMode=" + zoomFrameInfo.getString("displayMode") + " debayerUs=" + zoomFrameInfo.getLong("debayerUs")
                    + " gammaUs=" + zoomFrameInfo.getLong("gammaUs"));
        }

        private void drawZoomCenter(Canvas canvas, int left, int top) {
            float x = zoomCenter.markerX(left);
            float y = zoomCenter.markerY(top);
            double scale = ZoomCenter.SCALE;
            boolean visible = true;
            if (zoomRevisions.centerPendingIn(frameRevision)) {
                x = pendingMarkerX;
                y = pendingMarkerY;
                visible = destination.contains((int) x, (int) y);
                if (displayedViewport != null) scale = displayedViewport.scale();
            } else if (displayedViewport != null) {
                double outputX = displayedViewport.outputX(zoomCenter.rawX());
                double outputY = displayedViewport.outputY(zoomCenter.rawY());
                x = left + (float) (outputX * destination.width() / displayedViewport.outputWidth());
                y = top + (float) (outputY * destination.height() / displayedViewport.outputHeight());
                visible = displayedViewport.containsRaster(outputX, outputY);
                scale = displayedViewport.scale();
            }
            if (visible) {
                centerPaint.setColor(Color.BLACK);
                centerPaint.setStrokeWidth(3f);
                canvas.drawLine(x - 6, y, x + 6, y, centerPaint);
                canvas.drawLine(x, y - 6, x, y + 6, centerPaint);
                centerPaint.setColor(Color.CYAN);
                centerPaint.setStrokeWidth(1f);
                canvas.drawLine(x - 6, y, x + 6, y, centerPaint);
                canvas.drawLine(x, y - 6, x, y + 6, centerPaint);
            }
            if (centerDrawPending) {
                log.addAsync("ZOOM_CENTER_DRAW markerX=" + x + " markerY=" + y + " rawX=" + zoomCenter.rawX()
                        + " rawY=" + zoomCenter.rawY() + " scale=" + scale + " visible=" + visible
                        + " centerRevision=" + zoomRevisions.center() + " frameRevision=" + frameRevision
                        + " markerDrawNs=" + SystemClock.elapsedRealtimeNanos() + " trial=" + liveTrial);
                centerDrawPending = false;
            }
        }
    }
}
