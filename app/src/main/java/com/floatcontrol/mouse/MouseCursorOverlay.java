package com.floatcontrol.mouse;

import android.content.Context;
import android.graphics.Point;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;

import com.floatcontrol.R;
import com.floatcontrol.overlay.OverlayWindowManager;
import com.floatcontrol.utils.DeviceUtils;

/**
 * Non-touchable floating virtual cursor pointer overlay so Accessibility gestures
 * pass straight through the pointer tip to underlying Android apps.
 */
public final class MouseCursorOverlay {

    private final Context context;
    private final OverlayWindowManager windowManager;
    private final View cursorView;
    private final WindowManager.LayoutParams layoutParams;
    private boolean attached;

    public MouseCursorOverlay(Context context, OverlayWindowManager windowManager, float initialX, float initialY) {
        this.context = context;
        this.windowManager = windowManager;
        this.cursorView = LayoutInflater.from(context).inflate(R.layout.mouse_cursor_overlay, null);
        this.layoutParams = windowManager.createOverlayParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                Math.round(initialX),
                Math.round(initialY),
                true
        );
        this.layoutParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
    }

    public boolean show(float x, float y) {
        updatePosition(x, y);
        if (attached) {
            return true;
        }
        attached = windowManager.addView(cursorView, layoutParams);
        return attached;
    }

    public void updatePosition(float x, float y) {
        Point screen = DeviceUtils.getScreenSize(context);
        layoutParams.x = DeviceUtils.clampInt(Math.round(x), 0, Math.max(0, screen.x - 1));
        layoutParams.y = DeviceUtils.clampInt(Math.round(y), 0, Math.max(0, screen.y - 1));
        if (attached) {
            windowManager.updateView(cursorView, layoutParams);
        }
    }

    public void hide() {
        if (!attached) {
            return;
        }
        windowManager.removeView(cursorView);
        attached = false;
    }
}
