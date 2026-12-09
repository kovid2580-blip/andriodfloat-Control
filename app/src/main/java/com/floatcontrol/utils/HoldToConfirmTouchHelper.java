package com.floatcontrol.utils;

import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import com.floatcontrol.shared.timers.HoldToConfirmLogic;

import java.util.HashMap;
import java.util.Map;

/**
 * Attaches press-and-hold (5 seconds by default) behavior with live countdown feedback
 * to Android {@link TextView} / {@link android.widget.Button} views to prevent mistouches.
 */
public final class HoldToConfirmTouchHelper {

    public interface HoldCondition {
        boolean requiresHold();
    }

    private static final long POLL_INTERVAL_MS = 100L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<View, Binding> bindings = new HashMap<>();

    public void attach(
            TextView view,
            boolean compactLabel,
            HoldCondition condition,
            Runnable onConfirmed
    ) {
        if (view == null || onConfirmed == null) {
            return;
        }
        Binding binding = new Binding(view, compactLabel, condition, onConfirmed);
        bindings.put(view, binding);
        installTouchListener(view, binding);
    }

    public boolean isHolding(View view) {
        Binding binding = bindings.get(view);
        return binding != null && binding.logic.isHolding();
    }

    public void cancelAll() {
        handler.removeCallbacksAndMessages(null);
        for (Binding binding : bindings.values()) {
            binding.cancel();
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void installTouchListener(TextView view, Binding binding) {
        view.setOnTouchListener((v, event) -> {
            if (!v.isEnabled()) {
                binding.cancel();
                return false;
            }
            int action = event.getActionMasked();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    binding.onActionDown();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!isInsideView(v, event.getX(), event.getY())) {
                        binding.cancel();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    boolean inside = isInsideView(v, event.getX(), event.getY());
                    binding.onActionUp(inside);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    binding.cancel();
                    return true;
                default:
                    return false;
            }
        });
    }

    private static boolean isInsideView(View v, float x, float y) {
        return x >= 0f && x <= v.getWidth() && y >= 0f && y <= v.getHeight();
    }

    private final class Binding {
        final TextView view;
        final boolean compactLabel;
        final HoldCondition condition;
        final Runnable onConfirmed;
        final HoldToConfirmLogic logic;

        CharSequence idleLabel;
        long activeHoldId = -1L;
        boolean waitingImmediateRelease;
        boolean triggeredCurrentPress;

        final Runnable pollRunnable = new Runnable() {
            @Override
            public void run() {
                if (activeHoldId < 0L || !logic.isHolding()) {
                    return;
                }
                if (!view.isAttachedToWindow() || !view.isEnabled() || view.getVisibility() != View.VISIBLE) {
                    cancel();
                    return;
                }
                if (logic.pollTrigger(activeHoldId)) {
                    completeHold();
                } else {
                    updateCountdownLabel();
                    handler.postDelayed(this, POLL_INTERVAL_MS);
                }
            }
        };

        Binding(TextView view, boolean compactLabel, HoldCondition condition, Runnable onConfirmed) {
            this.view = view;
            this.compactLabel = compactLabel;
            this.condition = condition;
            this.onConfirmed = onConfirmed;
            this.logic = new HoldToConfirmLogic(SystemClock::elapsedRealtime);
        }

        void onActionDown() {
            cancel();
            triggeredCurrentPress = false;
            view.setPressed(true);
            if (condition != null && !condition.requiresHold()) {
                waitingImmediateRelease = true;
                return;
            }
            idleLabel = view.getText();
            activeHoldId = logic.beginHold();
            updateCountdownLabel();
            handler.postDelayed(pollRunnable, POLL_INTERVAL_MS);
        }

        void onActionUp(boolean inside) {
            view.setPressed(false);
            if (triggeredCurrentPress) {
                triggeredCurrentPress = false;
                return;
            }
            if (waitingImmediateRelease) {
                waitingImmediateRelease = false;
                if (inside && view.isEnabled()) {
                    view.performClick();
                    onConfirmed.run();
                }
                return;
            }
            cancel();
        }

        void completeHold() {
            handler.removeCallbacks(pollRunnable);
            activeHoldId = -1L;
            triggeredCurrentPress = true;
            waitingImmediateRelease = false;
            view.setPressed(false);
            restoreIdleLabel();
            view.performClick();
            onConfirmed.run();
        }

        void cancel() {
            handler.removeCallbacks(pollRunnable);
            boolean wasHolding = logic.isHolding() || activeHoldId >= 0L;
            activeHoldId = -1L;
            waitingImmediateRelease = false;
            logic.cancelHold();
            view.setPressed(false);
            if (wasHolding) {
                restoreIdleLabel();
            }
        }

        private void updateCountdownLabel() {
            int remainingSec = Math.max(1, logic.getRemainingSecondsCeil());
            String text = compactLabel ? (remainingSec + "s") : ("Hold " + remainingSec + "s");
            view.setText(text);
        }

        private void restoreIdleLabel() {
            if (idleLabel != null) {
                view.setText(idleLabel);
                idleLabel = null;
            }
        }
    }
}
