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
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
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
import android.widget.TextView;
import android.widget.Toast;

import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.security.PinManager;
import com.floatcontrol.service.GameAccessibilityService;
import com.floatcontrol.service.OverlayService;
import com.floatcontrol.storage.PreferenceManager;
import com.floatcontrol.utils.DeviceUtils;
import com.floatcontrol.utils.PermissionHelper;

import java.util.Arrays;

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

    private PreferenceManager preferenceManager;
    private PinManager pinManager;
    private Handler mainHandler;

    private TextView tvSecuritySummaryBadge;
    private TextView tvOverlayStatus;
    private TextView tvAccessibilityStatus;
    private TextView tvNetworkStatusBadge;
    private TextView tvDashboardAutomationBadge;
    private TextView tvDashboardAutomationDetail;

    private View pinLockGateCard;
    private EditText etPinUnlock;
    private TextView tvPinGateError;
    private View protectedSettingsSection;

    private RadioGroup rgOperatingMode;
    private RadioButton rbModeGamer;
    private RadioButton rbModeKeepAwake;
    private EditText etTargetPackage;
    private TextView tvPinProtectionStatus;
    private Button btnTogglePin;
    private Button btnLockNow;
    private Spinner spLockTimeout;
    private Button btnLaunchController;

    private boolean notificationPromptShown;
    private boolean updatingTimeoutSpinner;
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

        pinLockGateCard = findViewById(R.id.pinLockGateCard);
        etPinUnlock = findViewById(R.id.etPinUnlock);
        tvPinGateError = findViewById(R.id.tvPinGateError);
        protectedSettingsSection = findViewById(R.id.protectedSettingsSection);

        rgOperatingMode = findViewById(R.id.rgOperatingMode);
        rbModeGamer = findViewById(R.id.rbModeGamer);
        rbModeKeepAwake = findViewById(R.id.rbModeKeepAwake);
        etTargetPackage = findViewById(R.id.etTargetPackage);
        tvPinProtectionStatus = findViewById(R.id.tvPinProtectionStatus);
        btnTogglePin = findViewById(R.id.btnTogglePin);
        btnLockNow = findViewById(R.id.btnLockNow);
        spLockTimeout = findViewById(R.id.spLockTimeout);
        btnLaunchController = findViewById(R.id.btnLaunchController);

        Button btnEmergencyStop = findViewById(R.id.btnMainEmergencyStop);
        btnEmergencyStop.setOnClickListener(v -> triggerEmergencyStop());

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
            int mode = (checkedId == R.id.rbModeKeepAwake)
                    ? PreferenceManager.MODE_KEEP_AWAKE
                    : PreferenceManager.MODE_GAMER_AVATAR;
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

        btnLaunchController.setOnClickListener(v -> onLaunchClicked());
    }

    private void loadSavedConfiguration() {
        int savedMode = preferenceManager.getSelectedMode();
        if (savedMode == PreferenceManager.MODE_KEEP_AWAKE) {
            rbModeKeepAwake.setChecked(true);
        } else {
            rbModeGamer.setChecked(true);
        }
        etTargetPackage.setText(preferenceManager.getTargetGamePackage());
        syncTimeoutSpinnerSelection();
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
        String modeName = (displayMode == PreferenceManager.MODE_KEEP_AWAKE)
                ? getString(R.string.mode_awake_short)
                : getString(R.string.mode_gamer_short);

        if (snapshot.running) {
            tvDashboardAutomationBadge.setText(R.string.dashboard_automation_active);
            tvDashboardAutomationBadge.setBackgroundResource(R.drawable.bg_badge_ok);
            tvDashboardAutomationBadge.setTextColor(getColor(R.color.accent_green));
        } else {
            tvDashboardAutomationBadge.setText(R.string.dashboard_automation_inactive);
            tvDashboardAutomationBadge.setBackgroundResource(R.drawable.bg_button_secondary);
            tvDashboardAutomationBadge.setTextColor(getColor(R.color.text_secondary));
        }

        tvDashboardAutomationDetail.setText(
                getString(R.string.dashboard_automation_detail_fmt, modeName, snapshot.getFormattedRunningTime())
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
