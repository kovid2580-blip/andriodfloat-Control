package com.floatcontrol.mouse;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.floatcontrol.R;
import com.floatcontrol.modes.ModeManager;
import com.floatcontrol.modes.MouseModeController;
import com.floatcontrol.security.PinManager;
import com.floatcontrol.security.PinUiHelper;
import com.floatcontrol.service.GameAccessibilityService;
import com.floatcontrol.service.OverlayService;
import com.floatcontrol.shared.modes.MouseFloatingConfig;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionTimerConfig;
import com.floatcontrol.storage.PreferenceManager;
import com.floatcontrol.utils.HoldToConfirmTouchHelper;
import com.floatcontrol.utils.PermissionHelper;
import com.floatcontrol.utils.PermissionSettingsHelper;

/**
 * Independent Mouse Floating Mode dashboard: cursor speed, panel show/hide/stop,
 * click & scroll actions, floating panel position, shared security/PIN gate,
 * independent optional mouse timer (never inherits Gamer Mode timer), and Emergency Stop.
 */
public class MouseDashboardActivity extends Activity {

    private static final int REQ_POST_NOTIFICATIONS = 2002;
    private static final SessionDuration.Preset[] MOUSE_TIMER_PRESETS = {
            SessionDuration.Preset.UNLIMITED,
            SessionDuration.Preset.MINUTES_15,
            SessionDuration.Preset.MINUTES_30,
            SessionDuration.Preset.HOURS_1,
            SessionDuration.Preset.HOURS_2,
            SessionDuration.Preset.HOURS_3
    };

    private PreferenceManager preferenceManager;
    private PinManager pinManager;
    private HoldToConfirmTouchHelper holdHelper;

    private TextView tvMouseSecBadge;
    private TextView tvMousePermissionDetails;
    private View mousePinLockGateCard;
    private EditText etMousePinUnlock;
    private TextView tvMousePinGateError;
    private View mouseProtectedSection;

    private TextView tvMouseDashStatus;
    private TextView tvMouseSpeedLabel;
    private SeekBar sbMouseSpeed;
    private TextView tvMousePanelPos;
    private TextView tvMouseSelectedDuration;
    private Spinner spMouseDuration;

    private boolean notificationPromptShown;
    private boolean updatingDurationSpinner;
    private boolean receiverRegistered;

    private final BroadcastReceiver mouseStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && OverlayService.ACTION_MOUSE_STATE_CHANGED.equals(intent.getAction())) {
                refreshMouseStatus();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mouse_dashboard);

        preferenceManager = new PreferenceManager(this);
        pinManager = PinManager.getSharedInstance(this);
        holdHelper = new HoldToConfirmTouchHelper();

        PermissionSettingsHelper.applySystemBarInsets(findViewById(R.id.mouseScrollRoot));
        bindViews();
        syncControlsFromPrefs();
        refreshAllUi();
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerMouseReceiver();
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
        unregisterMouseReceiver();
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
                startMouseOverlayService();
            }
        }
    }

    private void bindViews() {
        Button btnBack = findViewById(R.id.btnMouseBack);
        btnBack.setOnClickListener(v -> finish());

        tvMouseSecBadge = findViewById(R.id.tvMouseSecBadge);
        tvMousePermissionDetails = findViewById(R.id.tvMousePermissionDetails);
        mousePinLockGateCard = findViewById(R.id.mousePinLockGateCard);
        etMousePinUnlock = findViewById(R.id.etMousePinUnlock);
        tvMousePinGateError = findViewById(R.id.tvMousePinGateError);
        mouseProtectedSection = findViewById(R.id.mouseProtectedSection);

        tvMouseDashStatus = findViewById(R.id.tvMouseDashStatus);
        tvMouseSpeedLabel = findViewById(R.id.tvMouseSpeedLabel);
        sbMouseSpeed = findViewById(R.id.sbMouseSpeed);
        tvMousePanelPos = findViewById(R.id.tvMousePanelPos);
        tvMouseSelectedDuration = findViewById(R.id.tvMouseSelectedDuration);
        spMouseDuration = findViewById(R.id.spMouseDuration);

        Button btnEmergencyStop = findViewById(R.id.btnMouseEmergencyStop);
        holdHelper.attach(btnEmergencyStop, false, () -> true, () -> {
            PermissionSettingsHelper.triggerEmergencyStop(this, "MouseDashboard");
            refreshAllUi();
        });

        findViewById(R.id.btnMouseOverlaySettings)
                .setOnClickListener(v -> PermissionSettingsHelper.openOverlaySettings(this));
        findViewById(R.id.btnMouseAccessibilitySettings)
                .setOnClickListener(v -> PermissionSettingsHelper.openAccessibilitySettings(this));

        findViewById(R.id.btnMouseUnlockPin).setOnClickListener(v ->
                PinUiHelper.attemptUnlock(
                        this, pinManager, etMousePinUnlock, tvMousePinGateError, this::refreshAllUi
                ));
        findViewById(R.id.btnMouseForgotPin)
                .setOnClickListener(v -> PinUiHelper.showPinRecoveryDialog(this));

        findViewById(R.id.btnShowMousePanel).setOnClickListener(v -> onShowMousePanelClicked());

        Button btnStopMousePanel = findViewById(R.id.btnStopMousePanel);
        holdHelper.attach(btnStopMousePanel, false, () -> true, () -> {
            Intent stopIntent = new Intent(this, OverlayService.class);
            stopIntent.setAction(OverlayService.ACTION_STOP_OVERLAY);
            try {
                startService(stopIntent);
            } catch (RuntimeException ignored) {
            }
            ModeManager.getInstance().deactivateMouse("Stopped from Mouse Dashboard");
            refreshAllUi();
        });

        findViewById(R.id.btnDashLeftClick).setOnClickListener(v -> triggerMouseAction(0));
        findViewById(R.id.btnDashDoubleClick).setOnClickListener(v -> triggerMouseAction(1));
        findViewById(R.id.btnDashRightClick).setOnClickListener(v -> triggerMouseAction(2));
        findViewById(R.id.btnDashScrollUp).setOnClickListener(v -> triggerMouseAction(3));
        findViewById(R.id.btnDashScrollDown).setOnClickListener(v -> triggerMouseAction(4));

        sbMouseSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int speed = MouseFloatingConfig.MIN_CURSOR_SPEED_STEP_PX + progress;
                tvMouseSpeedLabel.setText(getString(R.string.mouse_speed_fmt, speed));
                if (fromUser && ensureProtectedUnlocked()) {
                    preferenceManager.setMouseCursorSpeedStepPx(speed);
                    MouseModeController mc = OverlayService.getActiveMouseController();
                    if (mc != null) {
                        mc.setCursorSpeedStepPx(speed);
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        findViewById(R.id.btnResetMousePanelPos).setOnClickListener(v -> {
            if (!ensureProtectedUnlocked()) {
                return;
            }
            preferenceManager.resetMousePanelPosition();
            refreshPanelPositionText();
        });

        ArrayAdapter<String> durAdapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_item,
                new String[]{
                        "Unlimited (Default)",
                        "15 minutes",
                        "30 minutes",
                        "1 hour",
                        "2 hours",
                        "3 hours"
                }
        );
        durAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spMouseDuration.setAdapter(durAdapter);
        spMouseDuration.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (updatingDurationSpinner || position < 0 || position >= MOUSE_TIMER_PRESETS.length) {
                    return;
                }
                if (!ensureProtectedUnlocked()) {
                    syncControlsFromPrefs();
                    return;
                }
                preferenceManager.setMouseSessionTimerConfig(
                        new SessionTimerConfig(MOUSE_TIMER_PRESETS[position], 0)
                );
                refreshMouseTimerSummary();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private void triggerMouseAction(int kind) {
        if (!GameAccessibilityService.isConnected()) {
            Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
            return;
        }
        MouseModeController mc = OverlayService.getActiveMouseController();
        if (mc == null || !mc.isActive()) {
            Toast.makeText(this, R.string.open_mouse_floating_panel, Toast.LENGTH_SHORT).show();
            return;
        }
        switch (kind) {
            case 0:
                mc.leftClick();
                break;
            case 1:
                mc.doubleClick();
                break;
            case 2:
                mc.rightClick();
                break;
            case 3:
                mc.scrollUp();
                break;
            case 4:
                mc.scrollDown();
                break;
            default:
                break;
        }
        refreshMouseStatus();
    }

    private void onShowMousePanelClicked() {
        if (!ensureProtectedUnlocked()) {
            return;
        }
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
        startMouseOverlayService();
    }

    private void startMouseOverlayService() {
        Intent intent = new Intent(this, OverlayService.class);
        intent.setAction(OverlayService.ACTION_START_MOUSE_OVERLAY);
        intent.putExtra(OverlayService.EXTRA_PANEL_MODE, OverlayService.PANEL_MOUSE);
        try {
            startForegroundService(intent);
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.overlay_launch_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void syncControlsFromPrefs() {
        int speed = preferenceManager.getMouseCursorSpeedStepPx();
        sbMouseSpeed.setProgress(Math.max(0, speed - MouseFloatingConfig.MIN_CURSOR_SPEED_STEP_PX));
        tvMouseSpeedLabel.setText(getString(R.string.mouse_speed_fmt, speed));

        SessionTimerConfig cfg = preferenceManager.getMouseSessionTimerConfig();
        int idx = 0;
        for (int i = 0; i < MOUSE_TIMER_PRESETS.length; i++) {
            if (MOUSE_TIMER_PRESETS[i] == cfg.preset) {
                idx = i;
                break;
            }
        }
        updatingDurationSpinner = true;
        spMouseDuration.setSelection(idx, false);
        updatingDurationSpinner = false;
        refreshMouseTimerSummary();
        refreshPanelPositionText();
    }

    private void refreshMouseTimerSummary() {
        SessionDuration dur = preferenceManager.getMouseSessionDuration();
        tvMouseSelectedDuration.setText(getString(R.string.duration_selected_fmt, dur.getDisplayLabel()));
    }

    private void refreshPanelPositionText() {
        if (preferenceManager.hasMousePanelPosition()) {
            tvMousePanelPos.setText(getString(
                    R.string.mouse_panel_pos_fmt,
                    preferenceManager.getMousePanelX(0),
                    preferenceManager.getMousePanelY(0)
            ));
        } else {
            tvMousePanelPos.setText(R.string.mouse_panel_pos_default);
        }
    }

    private void refreshAllUi() {
        refreshPermissionsAndSecurity();
        refreshPinGateState();
        refreshMouseStatus();
        refreshPanelPositionText();
    }

    private void refreshPermissionsAndSecurity() {
        boolean overlayOk = PermissionHelper.hasOverlayPermission(this);
        boolean accEnabled = PermissionHelper.isAccessibilityServiceEnabled(this);
        boolean accConnected = GameAccessibilityService.isConnected();
        boolean internetDeclared = PermissionHelper.hasInternetPermissionDeclared(this);

        boolean ok = overlayOk && accEnabled && accConnected && !internetDeclared;
        tvMouseSecBadge.setText(ok ? R.string.security_status_ready : R.string.security_status_attention);
        tvMouseSecBadge.setBackgroundResource(ok ? R.drawable.bg_badge_ok : R.drawable.bg_badge_warn);
        tvMouseSecBadge.setTextColor(getColor(ok ? R.color.accent_green : R.color.accent_red));

        String accText = (accEnabled && accConnected)
                ? getString(R.string.status_enabled)
                : (accEnabled ? getString(R.string.status_disconnected) : getString(R.string.status_disabled));
        String ovText = overlayOk ? getString(R.string.status_granted) : getString(R.string.status_not_granted);
        String pinText = pinManager.isPinEnabled()
                ? getString(R.string.pin_status_enabled)
                : getString(R.string.pin_status_disabled);

        tvMousePermissionDetails.setText(
                "Overlay: " + ovText + " | Accessibility: " + accText
                        + "\nNetwork: Offline | Storage: Local MODE_PRIVATE | PIN: " + pinText
        );
    }

    private void refreshMouseStatus() {
        MouseModeController mc = OverlayService.getActiveMouseController();
        if (mc != null && mc.isActive()) {
            tvMouseDashStatus.setText(
                    "Status: ACTIVE | Cursor: (" + Math.round(mc.getCursorX()) + ", "
                            + Math.round(mc.getCursorY()) + ") | " + mc.getLastAction()
            );
        } else {
            tvMouseDashStatus.setText("Status: Inactive | Speed: "
                    + preferenceManager.getMouseCursorSpeedStepPx() + " px/step");
        }
        refreshPanelPositionText();
    }

    private void refreshPinGateState() {
        boolean unlocked = pinManager.isUnlocked(preferenceManager.getPinLockTimeoutMs());
        if (unlocked) {
            mousePinLockGateCard.setVisibility(View.GONE);
            mouseProtectedSection.setVisibility(View.VISIBLE);
            tvMousePinGateError.setVisibility(View.GONE);
            if (etMousePinUnlock.getText() != null) {
                etMousePinUnlock.getText().clear();
            }
        } else {
            mousePinLockGateCard.setVisibility(View.VISIBLE);
            mouseProtectedSection.setVisibility(View.GONE);
            long remainingMs = pinManager.getRemainingLockoutMs();
            if (remainingMs > 0L) {
                long secs = (remainingMs + 999L) / 1000L;
                tvMousePinGateError.setText(getString(R.string.pin_err_locked_fmt, secs));
                tvMousePinGateError.setVisibility(View.VISIBLE);
            }
        }
    }

    private boolean ensureProtectedUnlocked() {
        if (pinManager.isUnlocked(preferenceManager.getPinLockTimeoutMs())) {
            pinManager.touchActivity();
            return true;
        }
        refreshPinGateState();
        return false;
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerMouseReceiver() {
        if (receiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter(OverlayService.ACTION_MOUSE_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(mouseStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(mouseStateReceiver, filter);
        }
        receiverRegistered = true;
    }

    private void unregisterMouseReceiver() {
        if (!receiverRegistered) {
            return;
        }
        try {
            unregisterReceiver(mouseStateReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        receiverRegistered = false;
    }
}
