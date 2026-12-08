package com.floatcontrol.utils;

import android.content.Context;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import android.view.WindowMetrics;

/**
 * Display dimension, density, and coordinate clamping utilities compatible with API 26-35.
 */
public final class DeviceUtils {

    private DeviceUtils() {
    }

    public static Point getScreenSize(Context context) {
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) {
            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            return new Point(Math.max(1, dm.widthPixels), Math.max(1, dm.heightPixels));
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowMetrics metrics = wm.getMaximumWindowMetrics();
            Rect bounds = metrics.getBounds();
            return new Point(Math.max(1, bounds.width()), Math.max(1, bounds.height()));
        }

        DisplayMetrics metrics = new DisplayMetrics();
        @SuppressWarnings("deprecation")
        Display display = wm.getDefaultDisplay();
        if (display != null) {
            display.getRealMetrics(metrics);
        } else {
            metrics = context.getResources().getDisplayMetrics();
        }
        return new Point(Math.max(1, metrics.widthPixels), Math.max(1, metrics.heightPixels));
    }

    public static int dpToPx(Context context, float dp) {
        float density = context.getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }

    public static float clamp(float value, float min, float max) {
        if (max < min) {
            return min;
        }
        return Math.max(min, Math.min(value, max));
    }

    public static int clampInt(int value, int min, int max) {
        if (max < min) {
            return min;
        }
        return Math.max(min, Math.min(value, max));
    }

    public static int getOverlayWindowType() {
        return WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
    }
}
