package com.floatcontrol.overlay;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Point;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import com.floatcontrol.R;
import com.floatcontrol.utils.DeviceUtils;

/**
 * Draggable circular target handle used to place MOVE and JUMP gesture coordinates.
 */
public final class TargetMarker {

    public enum Type {
        MOVE,
        JUMP
    }

    public interface OnMarkerDragListener {
        void onMarkerDragEnded(TargetMarker marker, float centerX, float centerY);
    }

    private static final int MARKER_SIZE_DP = 48;

    private final Context context;
    private final OverlayWindowManager windowManager;
    private final Type type;
    private final int markerSizePx;
    private final View rootView;
    private final WindowManager.LayoutParams layoutParams;
    private OnMarkerDragListener dragListener;

    public TargetMarker(
            Context context,
            OverlayWindowManager windowManager,
            Type type,
            float centerScreenX,
            float centerScreenY
    ) {
        this.context = context;
        this.windowManager = windowManager;
        this.type = type;
        this.markerSizePx = DeviceUtils.dpToPx(context, MARKER_SIZE_DP);

        this.rootView = LayoutInflater.from(context).inflate(R.layout.target_marker, null);
        TextView label = rootView.findViewById(R.id.tvMarkerLabel);

        if (type == Type.MOVE) {
            rootView.setBackgroundResource(R.drawable.bg_marker_move);
            label.setText(R.string.marker_move_label);
        } else {
            rootView.setBackgroundResource(R.drawable.bg_marker_jump);
            label.setText(R.string.marker_jump_label);
        }

        Point screen = DeviceUtils.getScreenSize(context);
        int initialX = clampTopLeftX(Math.round(centerScreenX - (markerSizePx / 2f)), screen.x);
        int initialY = clampTopLeftY(Math.round(centerScreenY - (markerSizePx / 2f)), screen.y);

        this.layoutParams = windowManager.createOverlayParams(
                markerSizePx,
                markerSizePx,
                initialX,
                initialY,
                true
        );

        attachDragListener();
    }

    public void setOnMarkerDragListener(OnMarkerDragListener dragListener) {
        this.dragListener = dragListener;
    }

    public Type getType() {
        return type;
    }

    public boolean show() {
        return windowManager.addView(rootView, layoutParams);
    }

    public void hide() {
        windowManager.removeView(rootView);
    }

    public void reclampToScreen() {
        Point screen = DeviceUtils.getScreenSize(context);
        layoutParams.x = clampTopLeftX(layoutParams.x, screen.x);
        layoutParams.y = clampTopLeftY(layoutParams.y, screen.y);
        windowManager.updateView(rootView, layoutParams);
    }

    public void moveToCenter(float centerScreenX, float centerScreenY) {
        Point screen = DeviceUtils.getScreenSize(context);
        layoutParams.x = clampTopLeftX(Math.round(centerScreenX - (markerSizePx / 2f)), screen.x);
        layoutParams.y = clampTopLeftY(Math.round(centerScreenY - (markerSizePx / 2f)), screen.y);
        windowManager.updateView(rootView, layoutParams);
    }

    public float getCenterScreenX() {
        if (rootView.isAttachedToWindow() && rootView.getWidth() > 0) {
            int[] loc = new int[2];
            rootView.getLocationOnScreen(loc);
            return loc[0] + (rootView.getWidth() / 2f);
        }
        return layoutParams.x + (markerSizePx / 2f);
    }

    public float getCenterScreenY() {
        if (rootView.isAttachedToWindow() && rootView.getHeight() > 0) {
            int[] loc = new int[2];
            rootView.getLocationOnScreen(loc);
            return loc[1] + (rootView.getHeight() / 2f);
        }
        return layoutParams.y + (markerSizePx / 2f);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachDragListener() {
        rootView.setOnTouchListener(new View.OnTouchListener() {
            private int startParamX;
            private int startParamY;
            private float startRawX;
            private float startRawY;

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
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        Point screen = DeviceUtils.getScreenSize(context);
                        int dx = Math.round(event.getRawX() - startRawX);
                        int dy = Math.round(event.getRawY() - startRawY);
                        layoutParams.x = clampTopLeftX(startParamX + dx, screen.x);
                        layoutParams.y = clampTopLeftY(startParamY + dy, screen.y);
                        windowManager.updateView(rootView, layoutParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (dragListener != null) {
                            dragListener.onMarkerDragEnded(TargetMarker.this, getCenterScreenX(), getCenterScreenY());
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private int clampTopLeftX(int x, int screenWidth) {
        return DeviceUtils.clampInt(x, 0, Math.max(0, screenWidth - markerSizePx));
    }

    private int clampTopLeftY(int y, int screenHeight) {
        return DeviceUtils.clampInt(y, 0, Math.max(0, screenHeight - markerSizePx));
    }
}
