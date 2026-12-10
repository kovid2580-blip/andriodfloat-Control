package com.floatcontrol.utils;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Toast;

import com.floatcontrol.R;
import com.floatcontrol.modes.ModeManager;

/**
 * Shared Android permission settings launchers, inset handling, and Emergency Stop helper.
 */
public final class PermissionSettingsHelper {

    private PermissionSettingsHelper() {
    }

    public static void applySystemBarInsets(View scrollRoot) {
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

    public static void openOverlaySettings(Activity activity) {
        try {
            activity.startActivity(PermissionHelper.createOverlayPermissionIntent(activity));
        } catch (ActivityNotFoundException | SecurityException e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(fallback);
            } catch (ActivityNotFoundException | SecurityException ignored) {
                Toast.makeText(activity, R.string.settings_open_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    public static void openAccessibilitySettings(Activity activity) {
        try {
            activity.startActivity(PermissionHelper.createAccessibilitySettingsIntent());
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(activity, R.string.settings_open_failed, Toast.LENGTH_SHORT).show();
        }
    }

    public static void triggerEmergencyStop(Context context, String source) {
        ModeManager.getInstance().emergencyStopAll(context, "Emergency stop from " + source);
        Toast.makeText(context, R.string.emergency_stop_triggered, Toast.LENGTH_SHORT).show();
    }
}
