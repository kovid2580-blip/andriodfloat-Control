package com.floatcontrol;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.security.PinManager;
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

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/**
 * Setup, Security & Privacy Dashboard, PIN gate, and Emergency Stop console.
 */
public class MainActivity extends Activity {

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
    private Button btnDashboardStop;

    private View pinLockGateCard;
    private EditText etPinUnlock;
    private TextView tvPinGateError;
    private View protectedSettingsSection;

    private RadioGroup rgOperatingMode;
    private RadioButton rbModeGamer;
    private RadioButton rbModeKeepAwake;
    private RadioButton rbModeRandomBounce;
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
    private TextView tvDiagnosticsMetrics;
    private Button btnToggleFrameDiag;

    private final InputDiagnosticsTracker inputDiagnosticsTracker = new InputDiagnosticsTracker();
    private final FramePerformanceTracker framePerformanceTracker =
            new FramePerformanceTracker("FloatControl UI (Choreographer)");
    private boolean frameMonitorActive;
    private boolean updatingLowDistractionSwitch;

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
    private boolean receiverRegistered;

    private final BroadcastReceiver automationStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshSecurityDashboard();
        }
    };

    private final Runnable dashboardTimerRunnable = new Runnable() {
        @Override
        public void run() {
            AutomationTimer.StatusSnapshot snapshot = GameAccessibilityService.getGlobalStatusSnapshot();
            updateAutomationDashboard(snapshot);
            if (snapshot.running && mainHandler != null) {
                long delay = Math.max(200L, 1000L - (snapshot.elapsedMs % 1000L));
                mainHandler.postDelayed(this, delay);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        preferenceManager = new PreferenceManager(this);
        pinManager = new PinManager(this);
        mainHandler = new Handler(Looper.getMainLooper());
        holdHelper = new HoldToConfirmTouchHelper();

        applySystemBarInsets();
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
                startOverlayServiceInternal();
            }
        }
    }

    private void applySystemBarInsets() {
        View scrollRoot = findViewById(R.id.mainScrollRoot);
        if (scrollRoot == null) {
            return;
        }
        scrollRoot.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets sysBars =
                        insets.getInsets(WindowInsets.Type.systemBars());
                v.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom);
            } else {
                @SuppressWarnings("deprecation")
                int top = insets.getSystemWindowInsetTop();
                @SuppressWarnings("deprecation")
                int bottom = insets.getSystemWindowInsetBottom();
                v.setPadding(0, top, 0, bottom);
            }
            return insets;
        });
    }

    private void bindViews() {
        tvSecuritySummaryBadge = findViewById(R.id.tvSecuritySummaryBadge);
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus);
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus);
        tvNetworkStatusBadge = findViewById(R.id.tvNetworkStatusBadge);
        tvDashboardAutomationBadge = findViewById(R.id.tvDashboardAutomationBadge);
        tvDashboardAutomationDetail = findViewById(R.id.tvDashboardAutomationDetail);
        btnDashboardStop = findViewById(R.id.btnDashboardStop);

        pinLockGateCard = findViewById(R.id.pinLockGateCard);
        etPinUnlock = findViewById(R.id.etPinUnlock);
        tvPinGateError = findViewById(R.id.tvPinGateError);
        protectedSettingsSection = findViewById(R.id.protectedSettingsSection);

        rgOperatingMode = findViewById(R.id.rgOperatingMode);
        rbModeGamer = findViewById(R.id.rbModeGamer);
        rbModeKeepAwake = findViewById(R.id.rbModeKeepAwake);
        rbModeRandomBounce = findViewById(R.id.rbModeRandomBounce);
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
        tvDiagnosticsMetrics = findViewById(R.id.tvDiagnosticsMetrics);
        btnToggleFrameDiag = findViewById(R.id.btnToggleFrameDiag);

        bindDiagnosticsViews();

        Button btnEmergencyStop = findViewById(R.id.btnMainEmergencyStop);
        holdHelper.attach(btnEmergencyStop, false, () -> true, this::triggerEmergencyStop);

        holdHelper.attach(btnDashboardStop, false, () -> true, () -> {
            GameAccessibilityService service = GameAccessibilityService.getInstance();
            if (service != null) {
                service.stopAutomation("Stopped from dashboard");
            }
            refreshSecurityDashboard();
        });

        bindDurationControls();

        Button btnOverlaySettings = findViewById(R.id.btnOverlaySettings);
        btnOverlaySettings.setOnClickListener(v -> openOverlaySettings());

        Button btnAccessibilitySettings = findViewById(R.id.btnAccessibilitySettings);
        btnAccessibilitySettings.setOnClickListener(v -> openAccessibilitySettings());

        Button btnUnlockSettings = findViewById(R.id.btnUnlockSettings);
        btnUnlockSettings.setOnClickListener(v -> attemptUnlockWithPin());

        Button btnForgotPin = findViewById(R.id.btnForgotPin);
        btnForgotPin.setOnClickListener(v -> showPinRecoveryDialog());

        Button btnSavePackage = findViewById(R.id.btnSavePackage);
        btnSavePackage.setOnClickListener(v -> {
            if (!ensureProtectedUnlocked()) {
                return;
            }
            persistTargetPackage();
            Toast.makeText(this, R.string.package_saved_toast, Toast.LENGTH_SHORT).show();
        });

        rgOperatingMode.setOnCheckedChangeListener((group, checkedId) -> {
            if (!ensureProtectedUnlocked()) {
                loadSavedConfiguration();
                return;
            }
            int mode;
            if (checkedId == R.id.rbModeKeepAwake) {
                mode = PreferenceManager.MODE_KEEP_AWAKE;
            } else if (checkedId == R.id.rbModeRandomBounce) {
                mode = PreferenceManager.MODE_RANDOM_BOUNCE;
            } else {
                mode = PreferenceManager.MODE_GAMER_AVATAR;
            }
            preferenceManager.setSelectedMode(mode);
            updateAutomationDashboard(GameAccessibilityService.getGlobalStatusSnapshot());
        });

        btnTogglePin.setOnClickListener(v -> {
            if (!ensureProtectedUnlocked()) {
                return;
            }
            if (pinManager.isPinEnabled()) {
                showDisablePinDialog();
            } else {
                showSetupPinDialog();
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

        btnLaunchController.setOnClickListener(v -> onLaunchClicked());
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
        int savedMode = preferenceManager.getSelectedMode();
        if (savedMode == PreferenceManager.MODE_KEEP_AWAKE) {
            rbModeKeepAwake.setChecked(true);
        } else if (savedMode == PreferenceManager.MODE_RANDOM_BOUNCE) {
            rbModeRandomBounce.setChecked(true);
        } else {
            rbModeGamer.setChecked(true);
        }
        etTargetPackage.setText(preferenceManager.getTargetGamePackage());
        syncTimeoutSpinnerSelection();
        syncLowDistractionSwitch();
        syncSessionDurationControls();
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
        int matchIdx = 2; // default 1m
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
        if (snapshot.running) {
            startDashboardTimer();
        } else {
            stopDashboardTimer();
        }
    }

    private void updateAutomationDashboard(AutomationTimer.StatusSnapshot snapshot) {
        int displayMode = snapshot.running ? snapshot.activeMode : preferenceManager.getSelectedMode();
        String modeName;
        if (displayMode == PreferenceManager.MODE_KEEP_AWAKE) {
            modeName = getString(R.string.mode_awake_short);
        } else if (displayMode == PreferenceManager.MODE_RANDOM_BOUNCE) {
            modeName = getString(R.string.mode_bounce_short);
        } else {
            modeName = getString(R.string.mode_gamer_short);
        }

        if (snapshot.running) {
            tvDashboardAutomationBadge.setText(R.string.dashboard_automation_active);
            tvDashboardAutomationBadge.setBackgroundResource(R.drawable.bg_badge_ok);
            tvDashboardAutomationBadge.setTextColor(getColor(R.color.accent_green));
            btnDashboardStop.setVisibility(View.VISIBLE);
        } else {
            tvDashboardAutomationBadge.setText(R.string.dashboard_automation_inactive);
            tvDashboardAutomationBadge.setBackgroundResource(R.drawable.bg_button_secondary);
            tvDashboardAutomationBadge.setTextColor(getColor(R.color.text_secondary));
            btnDashboardStop.setVisibility(View.GONE);
        }

        String sessionTimingLabel;
        if (snapshot.running) {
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

    private void attemptUnlockWithPin() {
        char[] entered = extractPinChars(etPinUnlock);
        try {
            PinManager.VerificationResult result = pinManager.verifyPin(entered);
            if (etPinUnlock.getText() != null) {
                etPinUnlock.getText().clear();
            }
            if (result.status == PinManager.Status.SUCCESS) {
                tvPinGateError.setVisibility(View.GONE);
                refreshAllUi();
            } else if (result.status == PinManager.Status.LOCKED_OUT || result.retryAfterMs > 0L) {
                long secs = (result.retryAfterMs + 999L) / 1000L;
                tvPinGateError.setText(getString(R.string.pin_err_locked_fmt, secs));
                tvPinGateError.setVisibility(View.VISIBLE);
            } else {
                tvPinGateError.setText(R.string.pin_err_invalid);
                tvPinGateError.setVisibility(View.VISIBLE);
            }
        } finally {
            Arrays.fill(entered, (char) 0);
        }
    }

    private void showSetupPinDialog() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = DeviceUtils.dpToPx(this, 18);
        container.setPadding(pad, pad, pad, 0);

        final EditText etPin = createPinInput(getString(R.string.pin_setup_hint));
        final EditText etConfirm = createPinInput(getString(R.string.pin_confirm_hint));
        final TextView tvErr = new TextView(this);
        tvErr.setTextColor(getColor(R.color.accent_red));
        tvErr.setTextSize(12f);
        tvErr.setVisibility(View.GONE);

        container.addView(etPin);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = DeviceUtils.dpToPx(this, 10);
        container.addView(etConfirm, lp);
        container.addView(tvErr, lp);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.pin_setup_title)
                .setView(container)
                .setPositiveButton(R.string.pin_btn_save, null)
                .setNegativeButton(R.string.pin_btn_cancel, null)
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            char[] pin = extractPinChars(etPin);
            char[] confirm = extractPinChars(etConfirm);
            try {
                PinManager.VerificationResult res = pinManager.setupPin(pin, confirm);
                if (res.status == PinManager.Status.SUCCESS) {
                    clearEditText(etPin);
                    clearEditText(etConfirm);
                    Toast.makeText(this, R.string.pin_toast_enabled, Toast.LENGTH_SHORT).show();
                    refreshAllUi();
                    dialog.dismiss();
                } else if (res.status == PinManager.Status.MISMATCH) {
                    tvErr.setText(R.string.pin_err_mismatch);
                    tvErr.setVisibility(View.VISIBLE);
                } else if (res.status == PinManager.Status.CRYPTO_ERROR) {
                    tvErr.setText(R.string.pin_err_crypto);
                    tvErr.setVisibility(View.VISIBLE);
                } else {
                    tvErr.setText(R.string.pin_err_format);
                    tvErr.setVisibility(View.VISIBLE);
                }
            } finally {
                Arrays.fill(pin, (char) 0);
                Arrays.fill(confirm, (char) 0);
            }
        }));
        dialog.show();
    }

    private void showDisablePinDialog() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = DeviceUtils.dpToPx(this, 18);
        container.setPadding(pad, pad, pad, 0);

        final EditText etCurrent = createPinInput(getString(R.string.pin_input_hint));
        final TextView tvErr = new TextView(this);
        tvErr.setTextColor(getColor(R.color.accent_red));
        tvErr.setTextSize(12f);
        tvErr.setVisibility(View.GONE);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = DeviceUtils.dpToPx(this, 8);
        container.addView(etCurrent);
        container.addView(tvErr, lp);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.pin_disable_title)
                .setView(container)
                .setPositiveButton(R.string.pin_btn_disable, null)
                .setNegativeButton(R.string.pin_btn_cancel, null)
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            char[] current = extractPinChars(etCurrent);
            try {
                PinManager.VerificationResult res = pinManager.disablePin(current);
                clearEditText(etCurrent);
                if (res.status == PinManager.Status.SUCCESS) {
                    Toast.makeText(this, R.string.pin_toast_disabled, Toast.LENGTH_SHORT).show();
                    refreshAllUi();
                    dialog.dismiss();
                } else if (res.status == PinManager.Status.LOCKED_OUT || res.retryAfterMs > 0L) {
                    long secs = (res.retryAfterMs + 999L) / 1000L;
                    tvErr.setText(getString(R.string.pin_err_locked_fmt, secs));
                    tvErr.setVisibility(View.VISIBLE);
                } else {
                    tvErr.setText(R.string.pin_err_invalid);
                    tvErr.setVisibility(View.VISIBLE);
                }
            } finally {
                Arrays.fill(current, (char) 0);
            }
        }));
        dialog.show();
    }

    private void showPinRecoveryDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.pin_recovery_title)
                .setMessage(R.string.pin_recovery_message)
                .setPositiveButton(R.string.pin_recovery_ok, null)
                .show();
    }

    private EditText createPinInput(String hint) {
        EditText editText = new EditText(this);
        editText.setHint(hint);
        editText.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        editText.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PinManager.MAX_PIN_LENGTH)});
        editText.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return editText;
    }

    private static char[] extractPinChars(EditText editText) {
        if (editText == null || editText.getText() == null) {
            return new char[0];
        }
        int len = editText.getText().length();
        char[] chars = new char[len];
        editText.getText().getChars(0, len, chars, 0);
        return chars;
    }

    private static void clearEditText(EditText editText) {
        if (editText != null && editText.getText() != null) {
            editText.getText().clear();
        }
    }

    private void triggerEmergencyStop() {
        stopDashboardTimer();
        GameAccessibilityService.triggerEmergencyStop(this, "Emergency stop from MainActivity");
        refreshSecurityDashboard();
        Toast.makeText(this, R.string.emergency_stop_triggered, Toast.LENGTH_SHORT).show();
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

        startOverlayServiceInternal();
    }

    private void startOverlayServiceInternal() {
        if (!PermissionHelper.areRequiredPermissionsGranted(this)) {
            Toast.makeText(this, R.string.permissions_required_toast, Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(this, OverlayService.class);
        intent.setAction(OverlayService.ACTION_START_OVERLAY);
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

    private void openOverlaySettings() {
        try {
            startActivity(PermissionHelper.createOverlayPermissionIntent(this));
        } catch (ActivityNotFoundException | SecurityException e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(fallback);
            } catch (ActivityNotFoundException | SecurityException ignored) {
                Toast.makeText(this, R.string.settings_open_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(PermissionHelper.createAccessibilitySettingsIntent());
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.settings_open_failed, Toast.LENGTH_SHORT).show();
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
            // Receiver was already unregistered.
        }
        receiverRegistered = false;
    }
}
