package com.floatcontrol.overlay;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import com.floatcontrol.utils.DeviceUtils;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * Safely manages WindowManager overlay attachments, layout updates, and teardown.
 */
public final class OverlayWindowManager {

    private final WindowManager windowManager;
    private final Set<View> attachedViews = new HashSet<>();

    public OverlayWindowManager(Context context) {
        this.windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    public WindowManager.LayoutParams createOverlayParams(
            int width,
            int height,
            int initialX,
            int initialY,
            boolean layoutInFullScreen
    ) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (layoutInFullScreen) {
            flags |= WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        }

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                width,
                height,
                DeviceUtils.getOverlayWindowType(),
                flags,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = initialX;
        params.y = initialY;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && layoutInFullScreen) {
            params.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return params;
    }

    public boolean addView(View view, WindowManager.LayoutParams params) {
        if (windowManager == null || view == null || params == null) {
            return false;
        }
        if (attachedViews.contains(view) || view.isAttachedToWindow()) {
            return updateView(view, params);
        }
        try {
            windowManager.addView(view, params);
            attachedViews.add(view);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public boolean updateView(View view, WindowManager.LayoutParams params) {
        if (windowManager == null || view == null || params == null) {
            return false;
        }
        if (!attachedViews.contains(view) && !view.isAttachedToWindow()) {
            return false;
        }
        try {
            windowManager.updateViewLayout(view, params);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public void setKeepScreenOn(View view, WindowManager.LayoutParams params, boolean keepOn) {
        if (view == null || params == null) {
            return;
        }
        if (keepOn) {
            params.flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        } else {
            params.flags &= ~WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        }
        updateView(view, params);
    }

    public void removeView(View view) {
        if (windowManager == null || view == null) {
            return;
        }
        boolean wasTracked = attachedViews.remove(view);
        if (!wasTracked && !view.isAttachedToWindow()) {
            return;
        }
        try {
            windowManager.removeViewImmediate(view);
        } catch (RuntimeException ignored) {
            // View was already detached or WindowManager token invalidated.
        }
    }

    public void removeAllViews() {
        Iterator<View> iterator = new HashSet<>(attachedViews).iterator();
        while (iterator.hasNext()) {
            removeView(iterator.next());
        }
        attachedViews.clear();
    }
}
