package com.floatcontrol.mouse;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.TextView;

import com.floatcontrol.R;
import com.floatcontrol.overlay.OverlayWindowManager;
import com.floatcontrol.shared.modes.MouseFloatingConfig;
import com.floatcontrol.storage.PreferenceManager;
import com.floatcontrol.utils.DeviceUtils;
import com.floatcontrol.utils.HoldToConfirmTouchHelper;

/**
 * Independent Mouse Floating Panel hosting strictly mouse controls:
 * interactive cursor touchpad + directional D-pad, Left/Double/Right Click,
 * Scroll Up/Down, Cursor Speed -/+, Minimize/Expand, and 5s Hold Stop.
 */
public final class MouseFloatingController {

    public interface Callback {
        void onCursorMoveDelta(float dx, float dy);

        void onLeftClick();

        void onDoubleClick();

        void onRightClick();

        void onScrollUp();

        void onScrollDown();

        void onSpeedDelta(int deltaStepPx);

        void onToggleMinimized();

        void onStopMouseRequested();
    }

    private final Context context;
    private final OverlayWindowManager windowManager;
    private final PreferenceManager preferenceManager;
    private final Callback callback;
    private final View rootView;
    private final WindowManager.LayoutParams layoutParams;

    private final View statusDot;
    private final View bodyContainer;
    private final TextView tvCoord;
    private final TextView tvSpeedValue;
    private final TextView tvStatusAction;
    private final TextView btnMinExpand;
    private final TextView viewTouchpad;
    private final TextView btnCursorLeft;
    private final TextView btnCursorUp;
    private final TextView btnCursorDown;
    private final TextView btnCursorRight;
    private final TextView btnSpeedDown;
    private final TextView btnSpeedUp;
    private final TextView btnLeftClick;
    private final TextView btnDoubleClick;
    private final TextView btnRightClick;
    private final TextView btnScrollUp;
    private final TextView btnScrollDown;
    private final TextView btnMouseStop;
    private final HoldToConfirmTouchHelper holdHelper = new HoldToConfirmTouchHelper();

    private boolean attached;

    public MouseFloatingController(
            Context context,
            OverlayWindowManager windowManager,
            PreferenceManager preferenceManager,
            Callback callback
    ) {
        this.context = context;
        this.windowManager = windowManager;
        this.preferenceManager = preferenceManager;
        this.callback = callback;

        this.rootView = LayoutInflater.from(context).inflate(R.layout.mouse_floating_panel, null);
        this.statusDot = rootView.findViewById(R.id.viewMouseDot);
        this.bodyContainer = rootView.findViewById(R.id.mouseBodyContainer);
        this.tvCoord = rootView.findViewById(R.id.tvMouseCoord);
        this.tvSpeedValue = rootView.findViewById(R.id.tvMouseSpeedValue);
        this.tvStatusAction = rootView.findViewById(R.id.tvMouseStatusAction);
        this.btnMinExpand = rootView.findViewById(R.id.btnMouseMinExpand);
        this.viewTouchpad = rootView.findViewById(R.id.viewMouseTouchpad);
        this.btnCursorLeft = rootView.findViewById(R.id.btnCursorLeft);
        this.btnCursorUp = rootView.findViewById(R.id.btnCursorUp);
        this.btnCursorDown = rootView.findViewById(R.id.btnCursorDown);
        this.btnCursorRight = rootView.findViewById(R.id.btnCursorRight);
        this.btnSpeedDown = rootView.findViewById(R.id.btnMouseSpeedDown);
        this.btnSpeedUp = rootView.findViewById(R.id.btnMouseSpeedUp);
        this.btnLeftClick = rootView.findViewById(R.id.btnLeftClick);
        this.btnDoubleClick = rootView.findViewById(R.id.btnDoubleClick);
        this.btnRightClick = rootView.findViewById(R.id.btnRightClick);
        this.btnScrollUp = rootView.findViewById(R.id.btnScrollUp);
        this.btnScrollDown = rootView.findViewById(R.id.btnScrollDown);
        this.btnMouseStop = rootView.findViewById(R.id.btnMouseStop);

        int defaultX = DeviceUtils.dpToPx(context, 16);
        int defaultY = DeviceUtils.dpToPx(context, 120);
        Point screen = DeviceUtils.getScreenSize(context);
        int startX = DeviceUtils.clampInt(
                preferenceManager.getMousePanelX(defaultX),
                0,
                Math.max(0, screen.x - DeviceUtils.dpToPx(context, 236))
        );
        int startY = DeviceUtils.clampInt(
                preferenceManager.getMousePanelY(defaultY),
                0,
                Math.max(0, screen.y - DeviceUtils.dpToPx(context, 210))
        );

        this.layoutParams = windowManager.createOverlayParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                startX,
                startY,
                false
        );

        bindInteractions();
        updateUi(
                true,
                preferenceManager.isMousePanelMinimized(),
                screen.x * 0.5f,
                screen.y * 0.5f,
                preferenceManager.getMouseCursorSpeedStepPx(),
                context.getString(R.string.mouse_pill_active)
        );
    }

    public boolean show() {
        if (attached) {
            return true;
        }
        attached = windowManager.addView(rootView, layoutParams);
        return attached;
    }

    public void hide() {
        holdHelper.cancelAll();
        if (!attached) {
            return;
        }
        windowManager.removeView(rootView);
        attached = false;
    }

    public void updateUi(
            boolean active,
            boolean minimized,
            float cursorX,
            float cursorY,
            int cursorSpeedStepPx,
            String statusText
    ) {
        if (statusDot.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) statusDot.getBackground().mutate()).setColor(
                    context.getColor(active ? R.color.accent_green : R.color.accent_red)
            );
        }
        tvCoord.setText("(" + Math.round(cursorX) + "," + Math.round(cursorY) + ")");
        tvSpeedValue.setText(cursorSpeedStepPx + "px");
        tvStatusAction.setText(statusText == null ? context.getString(R.string.mouse_pill_active) : statusText);
        tvStatusAction.setTextColor(context.getColor(active ? R.color.accent_green : R.color.text_secondary));

        bodyContainer.setVisibility(minimized ? View.GONE : View.VISIBLE);
        btnMinExpand.setText(minimized ? R.string.mouse_pill_exp : R.string.mouse_pill_min);
        if (attached) {
            reclampToScreen();
        }
    }

    public void reclampToScreen() {
        if (!attached) {
            return;
        }
        Point screen = DeviceUtils.getScreenSize(context);
        int width = rootView.getWidth() > 0 ? rootView.getWidth() : DeviceUtils.dpToPx(context, 236);
        int height = rootView.getHeight() > 0 ? rootView.getHeight() : DeviceUtils.dpToPx(context, 210);
        layoutParams.x = DeviceUtils.clampInt(layoutParams.x, 0, Math.max(0, screen.x - width));
        layoutParams.y = DeviceUtils.clampInt(layoutParams.y, 0, Math.max(0, screen.y - height));
        windowManager.updateView(rootView, layoutParams);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void bindInteractions() {
        // Stop Floating Mouse requires 5-second continuous hold to prevent mistouches.
        holdHelper.attach(btnMouseStop, true, () -> true, () -> {
            if (callback != null) {
                callback.onStopMouseRequested();
            }
        });

        btnMinExpand.setOnClickListener(v -> {
            if (callback != null) {
                callback.onToggleMinimized();
            }
        });

        btnCursorLeft.setOnClickListener(v -> {
            if (callback != null) {
                callback.onCursorMoveDelta(-preferenceManager.getMouseCursorSpeedStepPx(), 0f);
            }
        });
        btnCursorUp.setOnClickListener(v -> {
            if (callback != null) {
                callback.onCursorMoveDelta(0f, -preferenceManager.getMouseCursorSpeedStepPx());
            }
        });
        btnCursorDown.setOnClickListener(v -> {
            if (callback != null) {
                callback.onCursorMoveDelta(0f, preferenceManager.getMouseCursorSpeedStepPx());
            }
        });
        btnCursorRight.setOnClickListener(v -> {
            if (callback != null) {
                callback.onCursorMoveDelta(preferenceManager.getMouseCursorSpeedStepPx(), 0f);
            }
        });

        btnSpeedDown.setOnClickListener(v -> {
            if (callback != null) {
                callback.onSpeedDelta(-MouseFloatingConfig.CURSOR_SPEED_DELTA_PX);
            }
        });
        btnSpeedUp.setOnClickListener(v -> {
            if (callback != null) {
                callback.onSpeedDelta(MouseFloatingConfig.CURSOR_SPEED_DELTA_PX);
            }
        });

        btnLeftClick.setOnClickListener(v -> {
            if (callback != null) {
                callback.onLeftClick();
            }
        });
        btnDoubleClick.setOnClickListener(v -> {
            if (callback != null) {
                callback.onDoubleClick();
            }
        });
        btnRightClick.setOnClickListener(v -> {
            if (callback != null) {
                callback.onRightClick();
            }
        });
        btnScrollUp.setOnClickListener(v -> {
            if (callback != null) {
                callback.onScrollUp();
            }
        });
        btnScrollDown.setOnClickListener(v -> {
            if (callback != null) {
                callback.onScrollDown();
            }
        });

        // Interactive cursor touchpad (scaled by speed setting)
        viewTouchpad.setOnTouchListener(new View.OnTouchListener() {
            private float lastX;
            private float lastY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event == null) {
                    return false;
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        lastX = event.getRawX();
                        lastY = event.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - lastX;
                        float dy = event.getRawY() - lastY;
                        lastX = event.getRawX();
                        lastY = event.getRawY();
                        float gain = Math.max(1.0f, preferenceManager.getMouseCursorSpeedStepPx() / 18f);
                        if (callback != null && (Math.abs(dx) > 0.1f || Math.abs(dy) > 0.1f)) {
                            callback.onCursorMoveDelta(dx * gain, dy * gain);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                    default:
                        return false;
                }
            }
        });

        final int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        View.OnTouchListener dragListener = new View.OnTouchListener() {
            private int startParamX;
            private int startParamY;
            private float startRawX;
            private float startRawY;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event == null) {
                    return false;
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startParamX = layoutParams.x;
                        startParamY = layoutParams.y;
                        startRawX = event.getRawX();
                        startRawY = event.getRawY();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - startRawX;
                        float dy = event.getRawY() - startRawY;
                        if (!dragging && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                            dragging = true;
                        }
                        if (dragging) {
                            Point screen = DeviceUtils.getScreenSize(context);
                            int width = rootView.getWidth() > 0 ? rootView.getWidth() : DeviceUtils.dpToPx(context, 236);
                            int height = rootView.getHeight() > 0 ? rootView.getHeight() : DeviceUtils.dpToPx(context, 210);
                            layoutParams.x = DeviceUtils.clampInt(
                                    startParamX + Math.round(dx),
                                    0,
                                    Math.max(0, screen.x - width)
                            );
                            layoutParams.y = DeviceUtils.clampInt(
                                    startParamY + Math.round(dy),
                                    0,
                                    Math.max(0, screen.y - height)
                            );
                            windowManager.updateView(rootView, layoutParams);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (dragging) {
                            preferenceManager.saveMousePanelPosition(layoutParams.x, layoutParams.y);
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                    default:
                        return false;
                }
            }
        };

        rootView.setOnTouchListener(dragListener);
        View header = rootView.findViewById(R.id.mousePillHeader);
        if (header != null) {
            header.setOnTouchListener(dragListener);
        }
    }
}
