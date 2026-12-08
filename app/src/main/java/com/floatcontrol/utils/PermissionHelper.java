package com.floatcontrol.utils;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityManager;

import com.floatcontrol.service.GameAccessibilityService;

import java.util.List;

/**
 * Checks overlay, accessibility service, and notification permissions and builds settings intents.
 */
public final class PermissionHelper {

    private PermissionHelper() {
    }

    public static boolean hasOverlayPermission(Context context) {
        if (context == null) {
            return false;
        }
        try {
            return Settings.canDrawOverlays(context);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean isAccessibilityServiceEnabled(Context context) {
        if (context == null) {
            return false;
        }
        Context appContext = context.getApplicationContext();
        ComponentName expectedComponent = new ComponentName(appContext, GameAccessibilityService.class);

        try {
            AccessibilityManager am = (AccessibilityManager) appContext.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am != null) {
                List<AccessibilityServiceInfo> enabledServices =
                        am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
                if (enabledServices != null) {
                    String expectedId = expectedComponent.flattenToString();
                    String expectedShortId = expectedComponent.flattenToShortString();
                    for (AccessibilityServiceInfo info : enabledServices) {
                        if (info == null || info.getId() == null) {
                            continue;
                        }
                        String serviceId = info.getId();
                        if (serviceId.equals(expectedId) || serviceId.equals(expectedShortId)) {
                            return true;
                        }
                        ComponentName parsed = ComponentName.unflattenFromString(serviceId);
                        if (expectedComponent.equals(parsed)) {
                            return true;
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Fall through to Settings.Secure check.
        }

        try {
            int accessibilityEnabled = Settings.Secure.getInt(
                    appContext.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    0
            );
            if (accessibilityEnabled != 1) {
                return false;
            }
            String enabledServicesSetting = Settings.Secure.getString(
                    appContext.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            );
            if (TextUtils.isEmpty(enabledServicesSetting)) {
                return false;
            }
            TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
            splitter.setString(enabledServicesSetting);
            while (splitter.hasNext()) {
                String entry = splitter.next();
                ComponentName parsed = ComponentName.unflattenFromString(entry);
                if (expectedComponent.equals(parsed)) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
            return false;
        }
        return false;
    }

    public static boolean areRequiredPermissionsGranted(Context context) {
        return hasOverlayPermission(context) && isAccessibilityServiceEnabled(context);
    }

    public static boolean hasNotificationPermission(Context context) {
        if (context == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true;
        }
        try {
            return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean hasInternetPermissionDeclared(Context context) {
        if (context == null) {
            return true;
        }
        try {
            PackageManager pm = context.getPackageManager();
            String pkg = context.getPackageName();
            PackageInfo info;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                info = pm.getPackageInfo(
                        pkg,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS)
                );
            } else {
                @SuppressWarnings("deprecation")
                PackageInfo legacyInfo = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
                info = legacyInfo;
            }
            if (info == null || info.requestedPermissions == null) {
                return false;
            }
            for (String perm : info.requestedPermissions) {
                if (Manifest.permission.INTERNET.equals(perm)) {
                    return true;
                }
            }
            return false;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return true;
        }
    }

    public static Intent createOverlayPermissionIntent(Context context) {
        Intent intent = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + context.getPackageName())
        );
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    public static Intent createAccessibilitySettingsIntent() {
        Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }
}
