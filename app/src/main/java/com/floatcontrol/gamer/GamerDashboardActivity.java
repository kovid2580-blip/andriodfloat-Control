package com.floatcontrol.gamer;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Point;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.floatcontrol.R;
import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.modes.ModeManager;
import com.floatcontrol.security.PinManager;
import com.floatcontrol.security.PinUiHelper;
import com.floatcontrol.service.GameAccessibilityService;
import com.floatcontrol.service.OverlayService;
import com.floatcontrol.shared.diagnostics.DiagnosticReportFormatter;
import com.floatcontrol.shared.diagnostics.FramePerformanceTracker;
import com.floatcontrol.shared.diagnostics.InputDiagnosticsTracker;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionTimerConfig;
import com.floatcontrol.storage.PreferenceManager;
import com.floatcontrol.utils.DeviceUtils;
import com.floatcontrol.utils.HoldToConfirmTouchHelper;
import com.floatcontrol.utils.PermissionHelper;
import com.floatcontrol.utils.PermissionSettingsHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Independent Gamer Mode dashboard: Move & Jump gaming automation, Start/Pause/Resume/Stop,
 * Input Diagnostics, Frame Diagnostics, session timer (Unlimited default), PIN security, and Emergency Stop.
 */
public class GamerDashboardActivity extends Activity {

    private static final int REQ_POST_NOTIFICATIONS = 2001;
    private static final long[] TIMEOUT_VALUES_MS = {
            0L,
            30_000L,
            60_000L,
            300_000L,
            900_000L
    };
    private static final SessionDuration.Preset[] DURATION_PRESETS = {
            SessionDuration.Preset.UNLIMITED,
            SessionDuration.Preset.MINUTES_15,
            SessionDuration.Preset.MINUTES_30,
            SessionDuration.Preset.HOURS_1,
            SessionDuration.Preset.HOURS_2,
            SessionDuration.Preset.HOURS_3,
            SessionDuration.Preset.CUSTOM
    };

    private PreferenceManager preferenceManager;
    private PinManager pinManager;
    private Handler mainHandler;
    private HoldToConfirmTouchHelper holdHelper;

    private TextView tvSecuritySummaryBadge;
    private TextView tvOverlayStatus;
    private TextView tvAccessibilityStatus;
    private TextView tvNetworkStatusBadge;
    private TextView tvDashboardAutomationBadge;
    private TextView tvDashboardAutomationDetail;
    private Button btnGamerDashStartPause;
    private Button btnDashboardStop;

    private View pinLockGateCard;
    private EditText etPinUnlock;
    private TextView tvPinGateError;
    private View protectedSettingsSection;

    private TextView tvTargetSummary;
    private Button btnDashboardToggleTargets;
    private TextView tvSelectedDurationSummary;
    private Spinner spSessionDuration;
    private View customDurationRow;
    private EditText etCustomMinutes;
    private TextView tvCustomDurationError;
    private EditText etTargetPackage;
    private TextView tvPinProtectionStatus;
    private Button btnTogglePin;
    private Button btnLockNow;
    private Spinner spLockTimeout;
    private Switch swLowDistraction;
    private Button btnLaunchController;
    private Button btnHideController;
    private TextView tvDiagnosticsMetrics;
    private Button btnToggleFrameDiag;

    private final InputDiagnosticsTracker inputDiagnosticsTracker = new InputDiagnosticsTracker();
    private final FramePerformanceTracker framePerformanceTracker =
            new FramePerformanceTracker("FloatControl Android UI (Choreographer)");
    private boolean frameMonitorActive;

    private final Choreographer.FrameCallback diagFrameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!frameMonitorActive) {
                return;
            }
            framePerformanceTracker.recordFrameNanos(frameTimeNanos);
            refreshDiagnosticsUi();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private boolean notificationPromptShown;
    private boolean updatingTimeoutSpinner;
    private boolean updatingDurationSpinner;
    private boolean updatingLowDistractionSwitch;
    private boolean receiverRegistered;

    private final BroadcastReceiver automationStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) {
                return;
            }
            if (GameAccessibilityService.ACTION_AUTOMATION_STATE_CHANGED.equals(intent.getAction())) {
                refreshSecurityDashboard();
            } else if (OverlayService.ACTION_TARGETS_CHANGED.equals(intent.getAction())) {
                refreshTargetSummary();
            }
        }
    };

    private final Runnable dashboardTimerRunnable = new Runnable() {
        @Override
        public void run() {
            AutomationTimer.StatusSnapshot snapshot = GameAccessibilityService.getGlobalStatusSnapshot();
            updateAutomationDashboard(snapshot);
            if ((snapshot.running || snapshot.paused) && mainHandler != null) {
                long delay = snapshot.running
                        ? Math.max(200L, 1000L - (snapshot.elapsedMs % 1000L))
                        : 1000L;
                mainHandler.postDelayed(this, delay);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_gamer_dashboard);

        preferenceManager = new PreferenceManager(this);
        pinManager = PinManager.getSharedInstance(this);
        mainHandler = new Handler(Looper.getMainLooper());
        holdHelper = new HoldToConfirmTouchHelper();

        PermissionSettingsHelper.applySystemBarInsets(findViewById(R.id.mainScrollRoot));
        bindViews();
        loadSavedConfiguration();
        refreshAllUi();
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerAutomationReceiver();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAllUi();
    }

    @Override
    protected void onStop() {
        if (holdHelper != null) {
            holdHelper.cancelAll();
        }
        stopFrameMonitor();
        stopDashboardTimer();
        unregisterAutomationReceiver();
        pinManager.onAppBackgrounded(preferenceManager.getPinLockTimeoutMs());
        super.onStop();
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        if (pinManager != null && pinManager.isUnlocked(preferenceManager.getPinLockTimeoutMs())) {
            pinManager.touchActivity();
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIFICATIONS) {
            if (PermissionHelper.areRequiredPermissionsGranted(this) && ensureProtectedUnlocked()) {
                startGamerOverlayService();
            }
        }
    }

    private void bindViews() {
        Button btnBack = findViewById(R.id.btnGamerBack);
        btnBack.setOnClickListener(v -> finish());

        tvSecuritySummaryBadge = findViewById(R.id.tvSecuritySummaryBadge);
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus);
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus);
        tvNetworkStatusBadge = findViewById(R.id.tvNetworkStatusBadge);
        tvDashboardAutomationBadge = findViewById(R.id.tvDashboardAutomationBadge);
        tvDashboardAutomationDetail = findViewById(R.id.tvDashboardAutomationDetail);
        btnGamerDashStartPause = findViewById(R.id.btnGamerDashStartPause);
        btnDashboardStop = findViewById(R.id.btnDashboardStop);

        pinLockGateCard = findViewById(R.id.pinLockGateCard);
        etPinUnlock = findViewById(R.id.etPinUnlock);
        tvPinGateError = findViewById(R.id.tvPinGateError);
        protectedSettingsSection = findViewById(R.id.protectedSettingsSection);

        tvTargetSummary = findViewById(R.id.tvTargetSummary);
        btnDashboardToggleTargets = findViewById(R.id.btnDashboardToggleTargets);
        tvSelectedDurationSummary = findViewById(R.id.tvSelectedDurationSummary);
        spSessionDuration = findViewById(R.id.spSessionDuration);
        customDurationRow = findViewById(R.id.customDurationRow);
        etCustomMinutes = findViewById(R.id.etCustomMinutes);
        tvCustomDurationError = findViewById(R.id.tvCustomDurationError);
        etTargetPackage = findViewById(R.id.etTargetPackage);
        tvPinProtectionStatus = findViewById(R.id.tvPinProtectionStatus);
        btnTogglePin = findViewById(R.id.btnTogglePin);
        btnLockNow = findViewById(R.id.btnLockNow);
        spLockTimeout = findViewById(R.id.spLockTimeout);
        swLowDistraction = findViewById(R.id.swLowDistraction);
        btnLaunchController = findViewById(R.id.btnLaunchController);
        btnHideController = findViewById(R.id.btnHideGamerController);
        tvDiagnosticsMetrics = findViewById(R.id.tvDiagnosticsMetrics);
        btnToggleFrameDiag = findViewById(R.id.btnToggleFrameDiag);

        bindDiagnosticsViews();

        Runnable emergencyStopHandler = () -> {
            stopDashboardTimer();
            PermissionSettingsHelper.triggerEmergencyStop(this, "GamerDashboard");
            refreshSecurityDashboard();
        };

        Button btnEmergencyStop = findViewById(R.id.btnMainEmergencyStop);
        holdHelper.attach(btnEmergencyStop, false, () -> true, emergencyStopHandler);

        Button btnSecurityEmergencyStop = findViewById(R.id.btnSecurityEmergencyStop);
        holdHelper.attach(btnSecurityEmergencyStop, false, () -> true, emergencyStopHandler);

        holdHelper.attach(
                btnGamerDashStartPause,
                false,
                () -> GameAccessibilityService.getGlobalStatusSnapshot().running,
                this::onDashboardStartPauseClicked
        );

        holdHelper.attach(btnDashboardStop, false, () -> true, () -> {
            ModeManager.getInstance().getGamerModeController().stop("Stopped from Gamer Dashboard");
            refreshSecurityDashboard();
        });

        bindDurationControls();

        Button btnOverlaySettings = findViewById(R.id.btnOverlaySettings);
        btnOverlaySettings.setOnClickListener(v -> PermissionSettingsHelper.openOverlaySettings(this));

        Button btnAccessibilitySettings = findViewById(R.id.btnAccessibilitySettings);
        btnAccessibilitySettings.setOnClickListener(v -> PermissionSettingsHelper.openAccessibilitySettings(this));

        Button btnUnlockSettings = findViewById(R.id.btnUnlockSettings);
        btnUnlockSettings.setOnClickListener(v ->
                PinUiHelper.attemptUnlock(this, pinManager, etPinUnlock, tvPinGateError, this::refreshAllUi));

        Button btnForgotPin = findViewById(R.id.btnForgotPin);
        btnForgotPin.setOnClickListener(v -> PinUiHelper.showPinRecoveryDialog(this));

        Button btnSavePackage = findViewById(R.id.btnSavePackage);
        btnSavePackage.setOnClickListener(v -> {
            if (!ensureProtectedUnlocked()) {
                return;
            }
            persistTargetPackage();
            if (!preferenceManager.isLowDistractionMode()) {
                Toast.makeText(this, R.string.package_saved_toast, Toast.LENGTH_SHORT).show();
            }
        });

        btnTogglePin.setOnClickListener(v -> {
            if (pinManager.isPinEnabled()) {
                PinUiHelper.showDisablePinDialog(this, pinManager, this::refreshAllUi);
            } else {
                PinUiHelper.showSetupPinDialog(this, pinManager, this::refreshAllUi);
            }
        });

        btnLockNow.setOnClickListener(v -> {
            pinManager.lockNow();
            refreshPinGateState();
        });

        ArrayAdapter<CharSequence> timeoutAdapter = ArrayAdapter.createFromResource(
                this,
                R.array.pin_timeout_labels,
                android.R.layout.simple_spinner_item
        );
        timeoutAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spLockTimeout.setAdapter(timeoutAdapter);
        spLockTimeout.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (updatingTimeoutSpinner) {
                    return;
                }
                if (!ensureProtectedUnlocked()) {
                    syncTimeoutSpinnerSelection();
                    return;
                }
                if (position >= 0 && position < TIMEOUT_VALUES_MS.length) {
                    preferenceManager.setPinLockTimeoutMs(TIMEOUT_VALUES_MS[position]);
                    pinManager.touchActivity();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        swLowDistraction.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingLowDistractionSwitch) {
                return;
            }
            if (!ensureProtectedUnlocked()) {
                syncLowDistractionSwitch();
                return;
            }
            preferenceManager.setLowDistractionMode(isChecked);
            if (isChecked && frameMonitorActive) {
                stopFrameMonitor();
            }
        });

        Button btnClearLocalData = findViewById(R.id.btnClearLocalData);
        holdHelper.attach(btnClearLocalData, false, () -> true, () -> {
            if (!ensureProtectedUnlocked()) {
                return;
            }
            preferenceManager.clearAllConfiguration();
            loadSavedConfiguration();
            refreshAllUi();
            Toast.makeText(this, R.string.clear_local_data_done, Toast.LENGTH_SHORT).show();
        });

        btnDashboardToggleTargets.setOnClickListener(v -> onToggleTargetsClicked());
        btnLaunchController.setOnClickListener(v -> onLaunchClicked());
        holdHelper.attach(btnHideController, false, () -> true, () -> {
            Intent stopIntent = new Intent(this, OverlayService.class);
            stopIntent.setAction(OverlayService.ACTION_STOP_OVERLAY);
            try {
                startService(stopIntent);
            } catch (RuntimeException ignored) {
            }
            refreshSecurityDashboard();
        });
    }

    private void onDashboardStartPauseClicked() {
        if (!ensureProtectedUnlocked()) {
            return;
        }
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        if (service == null || !GameAccessibilityService.isConnected()) {
            Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
            return;
        }
        if (service.isAutomationRunning()) {
            ModeManager.getInstance().getGamerModeController().pause("Paused from dashboard");
        } else if (service.isAutomationPaused()) {
            ModeManager.getInstance().getGamerModeController().resume();
        } else {
            SessionDuration dur = preferenceManager.getSessionDuration();
            Point screen = DeviceUtils.getScreenSize(this);
            float mx = DeviceUtils.clamp(preferenceManager.getMoveX(screen.x * 0.25f), 0f, Math.max(0f, screen.x - 1f));
            float my = DeviceUtils.clamp(preferenceManager.getMoveY(screen.y * 0.72f), 0f, Math.max(0f, screen.y - 1f));
            float jx = DeviceUtils.clamp(preferenceManager.getJumpX(screen.x * 0.78f), 0f, Math.max(0f, screen.x - 1f));
            float jy = DeviceUtils.clamp(preferenceManager.getJumpY(screen.y * 0.72f), 0f, Math.max(0f, screen.y - 1f));
            ModeManager.getInstance().getGamerModeController().startAvatar(
                    mx, my, jx, jy, preferenceManager.getTargetGamePackage(), dur
            );
        }
        refreshSecurityDashboard();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void bindDiagnosticsViews() {
        View touchDiagPad = findViewById(R.id.touchDiagPad);
        touchDiagPad.setOnTouchListener((v, event) -> {
            if (event == null) {
                return false;
            }
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            double delayMs = Math.max(0.0, SystemClock.uptimeMillis() - event.getEventTime());
            inputDiagnosticsTracker.recordSample(
                    event.getRawX(),
                    event.getRawY(),
                    SystemClock.elapsedRealtimeNanos(),
                    delayMs
            );
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                inputDiagnosticsTracker.endStroke();
                v.getParent().requestDisallowInterceptTouchEvent(false);
            }
            refreshDiagnosticsUi();
            return true;
        });

        btnToggleFrameDiag.setOnClickListener(v -> {
            if (frameMonitorActive) {
                stopFrameMonitor();
            } else {
                startFrameMonitor();
            }
        });

        Button btnResetDiag = findViewById(R.id.btnResetDiag);
        btnResetDiag.setOnClickListener(v -> {
            inputDiagnosticsTracker.reset();
            framePerformanceTracker.reset();
            refreshDiagnosticsUi();
        });

        Button btnSaveDiagReport = findViewById(R.id.btnSaveDiagReport);
        btnSaveDiagReport.setOnClickListener(v -> saveLocalDiagnosticReport());
        refreshDiagnosticsUi();
    }

    private void startFrameMonitor() {
        if (frameMonitorActive) {
            return;
        }
        frameMonitorActive = true;
        btnToggleFrameDiag.setText(R.string.diag_frame_stop);
        Choreographer.getInstance().postFrameCallback(diagFrameCallback);
    }

    private void stopFrameMonitor() {
        if (!frameMonitorActive) {
            return;
        }
        frameMonitorActive = false;
        Choreographer.getInstance().removeFrameCallback(diagFrameCallback);
        if (btnToggleFrameDiag != null) {
            btnToggleFrameDiag.setText(R.string.diag_frame_start);
        }
    }

    private void refreshDiagnosticsUi() {
        if (tvDiagnosticsMetrics == null) {
            return;
        }
        InputDiagnosticsTracker.Snapshot in =
                inputDiagnosticsTracker.getSnapshot(SystemClock.elapsedRealtimeNanos());
        FramePerformanceTracker.Snapshot fr = framePerformanceTracker.getSnapshot();
        tvDiagnosticsMetrics.setText(getString(
                R.string.diag_summary_fmt,
                in.totalDistancePx,
                in.averageSpeedPxPerSec,
                in.eventFrequencyHz,
                in.movementConsistencyPct,
                in.minResponseDelayMs,
                in.avgResponseDelayMs,
                in.maxResponseDelayMs,
                fr.currentFps,
                fr.averageFps,
                fr.minFps,
                fr.avgFrameTimeMs
        ));
    }

    private void saveLocalDiagnosticReport() {
        InputDiagnosticsTracker.Snapshot in =
                inputDiagnosticsTracker.getSnapshot(SystemClock.elapsedRealtimeNanos());
        FramePerformanceTracker.Snapshot fr = framePerformanceTracker.getSnapshot();
        String report = DiagnosticReportFormatter.formatReport(
                "Android API " + Build.VERSION.SDK_INT,
                in,
                fr,
                getString(R.string.diag_limitation_note)
        );
        File reportsDir = new File(getFilesDir(), "reports");
        if (!reportsDir.exists() && !reportsDir.mkdirs()) {
            Toast.makeText(this, R.string.diag_report_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        File outFile = new File(
                reportsDir,
                String.format(Locale.US, "floatcontrol-report-%d.txt", System.currentTimeMillis())
        );
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(report.getBytes(StandardCharsets.UTF_8));
            Toast.makeText(
                    this,
                    getString(R.string.diag_report_saved_fmt, outFile.getName()),
                    Toast.LENGTH_LONG
            ).show();
        } catch (IOException e) {
            Toast.makeText(this, R.string.diag_report_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void loadSavedConfiguration() {
        etTargetPackage.setText(preferenceManager.getTargetGamePackage());
        refreshTargetSummary();
        syncTimeoutSpinnerSelection();
        syncLowDistractionSwitch();
        syncSessionDurationControls();
    }

    private void refreshTargetSummary() {
        Point screen = DeviceUtils.getScreenSize(this);
        float mx = preferenceManager.getMoveX(screen.x * 0.25f);
        float my = preferenceManager.getMoveY(screen.y * 0.72f);
        float jx = preferenceManager.getJumpX(screen.x * 0.78f);
        float jy = preferenceManager.getJumpY(screen.y * 0.72f);
        boolean targetsVisible = preferenceManager.isTargetsVisible();
        tvTargetSummary.setText(String.format(
                Locale.US,
                "MOVE: (%d, %d)  |  JUMP: (%d, %d)%s",
                Math.round(mx),
                Math.round(my),
                Math.round(jx),
                Math.round(jy),
                targetsVisible ? "  [VISIBLE]" : ""
        ));
        if (btnDashboardToggleTargets != null) {
            btnDashboardToggleTargets.setText(
                    targetsVisible ? R.string.gamer_hide_targets : R.string.gamer_show_targets
            );
        }
    }

    private void bindDurationControls() {
        ArrayAdapter<CharSequence> durationAdapter = ArrayAdapter.createFromResource(
                this,
                R.array.session_duration_labels,
                android.R.layout.simple_spinner_item
        );
        durationAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spSessionDuration.setAdapter(durationAdapter);
        spSessionDuration.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (updatingDurationSpinner) {
                    return;
                }
                if (!ensureProtectedUnlocked()) {
                    syncSessionDurationControls();
                    return;
                }
                if (position < 0 || position >= DURATION_PRESETS.length) {
                    return;
                }
                SessionDuration.Preset chosen = DURATION_PRESETS[position];
                tvCustomDurationError.setVisibility(View.GONE);
                if (chosen == SessionDuration.Preset.CUSTOM) {
                    customDurationRow.setVisibility(View.VISIBLE);
                    SessionTimerConfig existing = preferenceManager.getSessionTimerConfig();
                    if (existing.customMinutes > 0 && (etCustomMinutes.getText() == null
                            || etCustomMinutes.getText().length() == 0)) {
                        etCustomMinutes.setText(String.valueOf(existing.customMinutes));
                    }
                    if (SessionDuration.isValidCustomMinutes(existing.customMinutes)) {
                        preferenceManager.setSessionTimerConfig(
                                new SessionTimerConfig(SessionDuration.Preset.CUSTOM, existing.customMinutes)
                        );
                    }
                } else {
                    customDurationRow.setVisibility(View.GONE);
                    preferenceManager.setSessionTimerConfig(new SessionTimerConfig(chosen, 0));
                }
                refreshDurationSummary();
                updateAutomationDashboard(GameAccessibilityService.getGlobalStatusSnapshot());
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        Button btnApplyCustom = findViewById(R.id.btnApplyCustomDuration);
        btnApplyCustom.setOnClickListener(v -> applyCustomDuration());
    }

    private void applyCustomDuration() {
        if (!ensureProtectedUnlocked()) {
            return;
        }
        String raw = etCustomMinutes.getText() != null ? etCustomMinutes.getText().toString() : "";
        SessionDuration parsed = SessionDuration.parseCustomInput(raw);
        if (parsed == null) {
            tvCustomDurationError.setText(R.string.duration_err_invalid);
            tvCustomDurationError.setVisibility(View.VISIBLE);
            return;
        }
        tvCustomDurationError.setVisibility(View.GONE);
        preferenceManager.setSessionTimerConfig(
                new SessionTimerConfig(SessionDuration.Preset.CUSTOM, parsed.getMinutes())
        );
        refreshDurationSummary();
        updateAutomationDashboard(GameAccessibilityService.getGlobalStatusSnapshot());
        Toast.makeText(this, R.string.duration_saved_toast, Toast.LENGTH_SHORT).show();
    }

    private void syncSessionDurationControls() {
        SessionTimerConfig cfg = preferenceManager.getSessionTimerConfig();
        int idx = 0;
        for (int i = 0; i < DURATION_PRESETS.length; i++) {
            if (DURATION_PRESETS[i] == cfg.preset) {
                idx = i;
                break;
            }
        }
        updatingDurationSpinner = true;
        spSessionDuration.setSelection(idx, false);
        updatingDurationSpinner = false;

        if (cfg.preset == SessionDuration.Preset.CUSTOM) {
            customDurationRow.setVisibility(View.VISIBLE);
            if (cfg.customMinutes > 0) {
                etCustomMinutes.setText(String.valueOf(cfg.customMinutes));
            }
        } else {
            customDurationRow.setVisibility(View.GONE);
        }
        tvCustomDurationError.setVisibility(View.GONE);
        refreshDurationSummary();
    }

    private void refreshDurationSummary() {
        if (tvSelectedDurationSummary == null) {
            return;
        }
        SessionDuration effective = preferenceManager.getSessionDuration();
        tvSelectedDurationSummary.setText(
                getString(R.string.duration_selected_fmt, effective.getDisplayLabel())
        );
    }

    private void syncLowDistractionSwitch() {
        if (swLowDistraction == null) {
            return;
        }
        updatingLowDistractionSwitch = true;
        swLowDistraction.setChecked(preferenceManager.isLowDistractionMode());
        updatingLowDistractionSwitch = false;
    }

    private void syncTimeoutSpinnerSelection() {
        long currentTimeout = preferenceManager.getPinLockTimeoutMs();
        int matchIdx = 2;
        for (int i = 0; i < TIMEOUT_VALUES_MS.length; i++) {
            if (TIMEOUT_VALUES_MS[i] == currentTimeout) {
                matchIdx = i;
                break;
            }
        }
        updatingTimeoutSpinner = true;
        spLockTimeout.setSelection(matchIdx, false);
        updatingTimeoutSpinner = false;
    }

    private void refreshAllUi() {
        refreshTargetSummary();
        refreshSecurityDashboard();
        refreshPinGateState();
        refreshPinSettingsSummary();
    }

    private void refreshSecurityDashboard() {
        boolean overlayGranted = PermissionHelper.hasOverlayPermission(this);
        boolean accessibilityEnabled = PermissionHelper.isAccessibilityServiceEnabled(this);
        boolean accessibilityConnected = GameAccessibilityService.isConnected();
        boolean internetDeclared = PermissionHelper.hasInternetPermissionDeclared(this);

        if (overlayGranted) {
            tvOverlayStatus.setText(R.string.status_granted);
            tvOverlayStatus.setBackgroundResource(R.drawable.bg_badge_ok);
            tvOverlayStatus.setTextColor(getColor(R.color.accent_green));
        } else {
            tvOverlayStatus.setText(R.string.status_not_granted);
            tvOverlayStatus.setBackgroundResource(R.drawable.bg_badge_warn);
            tvOverlayStatus.setTextColor(getColor(R.color.accent_red));
        }

        if (accessibilityEnabled && accessibilityConnected) {
            tvAccessibilityStatus.setText(R.string.status_enabled);
            tvAccessibilityStatus.setBackgroundResource(R.drawable.bg_badge_ok);
            tvAccessibilityStatus.setTextColor(getColor(R.color.accent_green));
        } else if (accessibilityEnabled) {
            tvAccessibilityStatus.setText(R.string.status_disconnected);
            tvAccessibilityStatus.setBackgroundResource(R.drawable.bg_badge_warn);
            tvAccessibilityStatus.setTextColor(getColor(R.color.accent_red));
        } else {
            tvAccessibilityStatus.setText(R.string.status_disabled);
            tvAccessibilityStatus.setBackgroundResource(R.drawable.bg_badge_warn);
            tvAccessibilityStatus.setTextColor(getColor(R.color.accent_red));
        }

        if (!internetDeclared) {
            tvNetworkStatusBadge.setText(R.string.privacy_network_badge_offline);
            tvNetworkStatusBadge.setBackgroundResource(R.drawable.bg_badge_ok);
            tvNetworkStatusBadge.setTextColor(getColor(R.color.accent_green));
        } else {
            tvNetworkStatusBadge.setText(R.string.privacy_network_badge_declared);
            tvNetworkStatusBadge.setBackgroundResource(R.drawable.bg_badge_warn);
            tvNetworkStatusBadge.setTextColor(getColor(R.color.accent_red));
        }

        boolean allChecksPassed = overlayGranted
                && accessibilityEnabled
                && accessibilityConnected
                && !internetDeclared;

        if (allChecksPassed) {
            tvSecuritySummaryBadge.setText(R.string.security_status_ready);
            tvSecuritySummaryBadge.setBackgroundResource(R.drawable.bg_badge_ok);
            tvSecuritySummaryBadge.setTextColor(getColor(R.color.accent_green));
        } else {
            tvSecuritySummaryBadge.setText(R.string.security_status_attention);
            tvSecuritySummaryBadge.setBackgroundResource(R.drawable.bg_badge_warn);
            tvSecuritySummaryBadge.setTextColor(getColor(R.color.accent_red));
        }

        boolean readyToLaunch = overlayGranted && accessibilityEnabled;
        btnLaunchController.setAlpha(readyToLaunch ? 1.0f : 0.6f);

        AutomationTimer.StatusSnapshot snapshot = GameAccessibilityService.getGlobalStatusSnapshot();
        updateAutomationDashboard(snapshot);
        if (snapshot.running || snapshot.paused) {
            startDashboardTimer();
        } else {
            stopDashboardTimer();
        }
    }

    private void updateAutomationDashboard(AutomationTimer.StatusSnapshot snapshot) {
        String modeName = getString(R.string.mode_gamer_short);

        if (snapshot.running) {
            tvDashboardAutomationBadge.setText(R.string.dashboard_automation_active);
            tvDashboardAutomationBadge.setBackgroundResource(R.drawable.bg_badge_ok);
            tvDashboardAutomationBadge.setTextColor(getColor(R.color.accent_green));
            if (!holdHelper.isHolding(btnGamerDashStartPause)) {
                btnGamerDashStartPause.setText(R.string.gamer_action_pause);
            }
            btnDashboardStop.setVisibility(View.VISIBLE);
        } else if (snapshot.paused) {
            tvDashboardAutomationBadge.setText(R.string.pill_status_paused);
            tvDashboardAutomationBadge.setBackgroundResource(R.drawable.bg_badge_ok);
            tvDashboardAutomationBadge.setTextColor(getColor(R.color.accent_primary));
            if (!holdHelper.isHolding(btnGamerDashStartPause)) {
                btnGamerDashStartPause.setText(R.string.gamer_action_resume);
            }
            btnDashboardStop.setVisibility(View.VISIBLE);
        } else {
            tvDashboardAutomationBadge.setText(R.string.dashboard_automation_inactive);
            tvDashboardAutomationBadge.setBackgroundResource(R.drawable.bg_button_secondary);
            tvDashboardAutomationBadge.setTextColor(getColor(R.color.text_secondary));
            if (!holdHelper.isHolding(btnGamerDashStartPause)) {
                btnGamerDashStartPause.setText(R.string.gamer_action_start);
            }
            btnDashboardStop.setVisibility(View.GONE);
        }

        String sessionTimingLabel;
        if (snapshot.running || snapshot.paused) {
            sessionTimingLabel = snapshot.unlimitedSession
                    ? getString(R.string.session_unlimited_label)
                    : getString(R.string.session_remaining_fmt, snapshot.getFormattedSessionRemaining());
        } else {
            sessionTimingLabel = preferenceManager.getSessionDuration().getDisplayLabel();
        }
        String pinLabel = pinManager.isPinEnabled() ? "ON" : "OFF";
        tvDashboardAutomationDetail.setText(
                getString(
                        R.string.dashboard_automation_detail_fmt,
                        modeName,
                        snapshot.getFormattedRunningTime(),
                        sessionTimingLabel,
                        pinLabel
                )
        );
    }

    private void refreshPinGateState() {
        boolean unlocked = pinManager.isUnlocked(preferenceManager.getPinLockTimeoutMs());
        if (unlocked) {
            pinLockGateCard.setVisibility(View.GONE);
            protectedSettingsSection.setVisibility(View.VISIBLE);
            tvPinGateError.setVisibility(View.GONE);
            if (etPinUnlock.getText() != null) {
                etPinUnlock.getText().clear();
            }
        } else {
            pinLockGateCard.setVisibility(View.VISIBLE);
            protectedSettingsSection.setVisibility(View.GONE);
            long remainingMs = pinManager.getRemainingLockoutMs();
            if (remainingMs > 0L) {
                long secs = (remainingMs + 999L) / 1000L;
                tvPinGateError.setText(getString(R.string.pin_err_locked_fmt, secs));
                tvPinGateError.setVisibility(View.VISIBLE);
            }
        }
    }

    private void refreshPinSettingsSummary() {
        boolean enabled = pinManager.isPinEnabled();
        if (enabled) {
            tvPinProtectionStatus.setText(R.string.pin_status_enabled);
            btnTogglePin.setText(R.string.pin_action_disable);
            btnLockNow.setVisibility(View.VISIBLE);
        } else {
            tvPinProtectionStatus.setText(R.string.pin_status_disabled);
            btnTogglePin.setText(R.string.pin_action_enable);
            btnLockNow.setVisibility(View.GONE);
        }
        syncTimeoutSpinnerSelection();
    }

    private boolean ensureProtectedUnlocked() {
        if (pinManager.isUnlocked(preferenceManager.getPinLockTimeoutMs())) {
            pinManager.touchActivity();
            return true;
        }
        refreshPinGateState();
        return false;
    }

    private void onToggleTargetsClicked() {
        if (!ensureProtectedUnlocked()) {
            return;
        }
        if (!PermissionHelper.hasOverlayPermission(this)) {
            Toast.makeText(this, R.string.permissions_required_toast, Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(this, OverlayService.class);
        intent.setAction(OverlayService.ACTION_TOGGLE_GAMER_TARGETS);
        intent.putExtra(OverlayService.EXTRA_PANEL_MODE, OverlayService.PANEL_GAMER);
        try {
            startForegroundService(intent);
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.overlay_launch_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void onLaunchClicked() {
        if (!ensureProtectedUnlocked()) {
            return;
        }
        persistTargetPackage();
        refreshSecurityDashboard();

        if (!PermissionHelper.areRequiredPermissionsGranted(this)) {
            Toast.makeText(this, R.string.permissions_required_toast, Toast.LENGTH_LONG).show();
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !PermissionHelper.hasNotificationPermission(this)
                && !notificationPromptShown) {
            notificationPromptShown = true;
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                        new String[]{Manifest.permission.POST_NOTIFICATIONS},
                        REQ_POST_NOTIFICATIONS
                );
                return;
            }
        }

        startGamerOverlayService();
    }

    private void startGamerOverlayService() {
        if (!PermissionHelper.areRequiredPermissionsGranted(this)) {
            Toast.makeText(this, R.string.permissions_required_toast, Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(this, OverlayService.class);
        intent.setAction(OverlayService.ACTION_START_GAMER_OVERLAY);
        intent.putExtra(OverlayService.EXTRA_PANEL_MODE, OverlayService.PANEL_GAMER);
        try {
            startForegroundService(intent);
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.overlay_launch_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void persistTargetPackage() {
        if (etTargetPackage != null && etTargetPackage.getText() != null) {
            preferenceManager.setTargetGamePackage(etTargetPackage.getText().toString());
        }
    }

    private void startDashboardTimer() {
        if (mainHandler == null) {
            return;
        }
        mainHandler.removeCallbacks(dashboardTimerRunnable);
        mainHandler.post(dashboardTimerRunnable);
    }

    private void stopDashboardTimer() {
        if (mainHandler != null) {
            mainHandler.removeCallbacks(dashboardTimerRunnable);
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerAutomationReceiver() {
        if (receiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter(GameAccessibilityService.ACTION_AUTOMATION_STATE_CHANGED);
        filter.addAction(OverlayService.ACTION_TARGETS_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(automationStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(automationStateReceiver, filter);
        }
        receiverRegistered = true;
    }

    private void unregisterAutomationReceiver() {
        if (!receiverRegistered) {
            return;
        }
        try {
            unregisterReceiver(automationStateReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        receiverRegistered = false;
    }
}
