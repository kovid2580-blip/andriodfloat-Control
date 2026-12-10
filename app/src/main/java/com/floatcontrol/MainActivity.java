package com.floatcontrol;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import com.floatcontrol.gamer.GamerDashboardActivity;
import com.floatcontrol.modes.ModeManager;
import com.floatcontrol.mouse.MouseDashboardActivity;
import com.floatcontrol.security.PinManager;
import com.floatcontrol.service.GameAccessibilityService;
import com.floatcontrol.shared.modes.ActiveMode;
import com.floatcontrol.utils.HoldToConfirmTouchHelper;
import com.floatcontrol.utils.PermissionHelper;
import com.floatcontrol.utils.PermissionSettingsHelper;

/**
 * Main Mode Selection screen for FloatControl.
 * Presents Gamer Mode and Mouse Floating Mode without automatically starting either mode.
 */
public class MainActivity extends Activity {

    private PinManager pinManager;
    private HoldToConfirmTouchHelper holdHelper;
    private TextView tvActiveMode;
    private TextView tvSecuritySummary;

    private final com.floatcontrol.shared.modes.ModeManager.ModeChangeListener modeListener =
            (prev, curr, reason) -> runOnUiThread(this::refreshSummary);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        PermissionSettingsHelper.applySystemBarInsets(findViewById(R.id.modeSelectScrollRoot));

        pinManager = PinManager.getSharedInstance(this);
        holdHelper = new HoldToConfirmTouchHelper();

        tvActiveMode = findViewById(R.id.tvModeSelectActiveMode);
        tvSecuritySummary = findViewById(R.id.tvModeSelectSecuritySummary);

        Button btnOpenGamer = findViewById(R.id.btnOpenGamerMode);
        btnOpenGamer.setOnClickListener(v ->
                startActivity(new Intent(this, GamerDashboardActivity.class)));

        Button btnOpenMouse = findViewById(R.id.btnOpenMouseMode);
        btnOpenMouse.setOnClickListener(v ->
                startActivity(new Intent(this, MouseDashboardActivity.class)));

        Button btnEmergencyStop = findViewById(R.id.btnModeSelectEmergencyStop);
        holdHelper.attach(btnEmergencyStop, false, () -> true, () -> {
            PermissionSettingsHelper.triggerEmergencyStop(this, "ModeSelection");
            refreshSummary();
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        ModeManager.getInstance().addListener(modeListener);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshSummary();
    }

    @Override
    protected void onStop() {
        ModeManager.getInstance().removeListener(modeListener);
        if (holdHelper != null) {
            holdHelper.cancelAll();
        }
        super.onStop();
    }

    private void refreshSummary() {
        ActiveMode active = ModeManager.getInstance().getActiveMode();
        tvActiveMode.setText(getString(R.string.mode_selection_active_fmt, active.getDisplayName()));

        String overlayState = PermissionHelper.hasOverlayPermission(this)
                ? getString(R.string.status_granted)
                : getString(R.string.status_not_granted);
        String accState;
        if (PermissionHelper.isAccessibilityServiceEnabled(this) && GameAccessibilityService.isConnected()) {
            accState = getString(R.string.status_enabled);
        } else if (PermissionHelper.isAccessibilityServiceEnabled(this)) {
            accState = getString(R.string.status_disconnected);
        } else {
            accState = getString(R.string.status_disabled);
        }
        String pinState = pinManager.isPinEnabled()
                ? getString(R.string.pin_status_enabled)
                : getString(R.string.pin_status_disabled);

        tvSecuritySummary.setText(
                "Overlay: " + overlayState + " | Accessibility: " + accState + " | PIN: " + pinState
        );
    }
}
