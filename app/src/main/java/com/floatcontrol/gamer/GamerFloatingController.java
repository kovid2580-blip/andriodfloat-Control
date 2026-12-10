package com.floatcontrol.gamer;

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
import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.automation.KeepAwakeController;
import com.floatcontrol.overlay.OverlayWindowManager;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.storage.PreferenceManager;
import com.floatcontrol.utils.DeviceUtils;
import com.floatcontrol.utils.HoldToConfirmTouchHelper;

/**
 * Independent Gamer Floating Control Panel hosting strictly gaming controls:
 * Start/Pause/Resume, Stop, Move target toggle, Jump target toggle, Random Bounce toggle & tuning,
 * live Session timers, Emergency Stop, and Close.
 */
public final class GamerFloatingController implements KeepAwakeController.KeepAwakeHost {

    public static final float SPEED_STEP_PX = 120f;
    public static final float RANDOMNESS_STEP = 0.15f;

    public interface Callback {
        void onToggleStartPause();

        void onStopGamer();

        void onToggleMoveTarget();

        void onToggleJumpTarget();

        void onToggleRandomBounceMode();

        void onBounceSpeedDelta(float deltaPxPerSec);

        void onBounceRandomnessDelta(float deltaRandomness);

        void onEmergencyStopRequested();

        void onCloseRequested();
    }

    private final Context context;
    private final OverlayWindowManager windowManager;
    private final PreferenceManager preferenceManager;
    private final Callback callback;
    private final View rootView;
    private final WindowManager.LayoutParams layoutParams;

    private final View statusDot;
    private final TextView tvStatusLabel;
    private final TextView tvModeBadge;
    private final TextView tvRunningTimer;
    private final TextView tvSessionRemaining;
    private final TextView tvNextAction;
    private final TextView btnBounceToggle;
    private final View bounceParamsRow;
    private final TextView tvSpeedValue;
    private final TextView tvRandomValue;
    private final TextView btnSpeedDown;
    private final TextView btnSpeedUp;
    private final TextView btnRandomDown;
    private final TextView btnRandomUp;
    private final TextView btnStartPause;
    private final TextView btnGamerStop;
    private final TextView btnMoveTarget;
    private final TextView btnJumpTarget;
    private final TextView btnEmergencyStop;
    private final TextView btnCloseOverlay;
    private final HoldToConfirmTouchHelper holdHelper = new HoldToConfirmTouchHelper();

    private boolean attached;
    private boolean running;

    public GamerFloatingController(
            Context context,
            OverlayWindowManager windowManager,
            PreferenceManager preferenceManager,
            Callback callback
    ) {
        this.context = context;
        this.windowManager = windowManager;
        this.preferenceManager = preferenceManager;
        this.callback = callback;

        this.rootView = LayoutInflater.from(context).inflate(R.layout.floating_controller, null);
        this.statusDot = rootView.findViewById(R.id.viewStatusDot);
        this.tvStatusLabel = rootView.findViewById(R.id.tvStatusLabel);
        this.tvModeBadge = rootView.findViewById(R.id.tvModeBadge);
        this.tvRunningTimer = rootView.findViewById(R.id.tvRunningTimer);
        this.tvSessionRemaining = rootView.findViewById(R.id.tvSessionRemaining);
        this.tvNextAction = rootView.findViewById(R.id.tvNextAction);
        this.btnBounceToggle = rootView.findViewById(R.id.btnBounceToggle);
        this.bounceParamsRow = rootView.findViewById(R.id.bounceParamsRow);
        this.tvSpeedValue = rootView.findViewById(R.id.tvSpeedValue);
        this.tvRandomValue = rootView.findViewById(R.id.tvRandomValue);
        this.btnSpeedDown = rootView.findViewById(R.id.btnSpeedDown);
        this.btnSpeedUp = rootView.findViewById(R.id.btnSpeedUp);
        this.btnRandomDown = rootView.findViewById(R.id.btnRandomDown);
        this.btnRandomUp = rootView.findViewById(R.id.btnRandomUp);
        this.btnStartPause = rootView.findViewById(R.id.btnStartPause);
        this.btnGamerStop = rootView.findViewById(R.id.btnGamerStop);
        this.btnMoveTarget = rootView.findViewById(R.id.btnMoveTarget);
        this.btnJumpTarget = rootView.findViewById(R.id.btnJumpTarget);
        this.btnEmergencyStop = rootView.findViewById(R.id.btnEmergencyStop);
        this.btnCloseOverlay = rootView.findViewById(R.id.btnCloseOverlay);

        int defaultX = DeviceUtils.dpToPx(context, 16);
        int defaultY = DeviceUtils.dpToPx(context, 96);
        Point screen = DeviceUtils.getScreenSize(context);
        int startX = DeviceUtils.clampInt(
                preferenceManager.getPillX(defaultX),
                0,
                Math.max(0, screen.x - DeviceUtils.dpToPx(context, 250))
        );
        int startY = DeviceUtils.clampInt(
                preferenceManager.getPillY(defaultY),
                0,
                Math.max(0, screen.y - DeviceUtils.dpToPx(context, 180))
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
                preferenceManager.getSelectedMode(),
                false,
                false,
                false,
                false,
                new AutomationTimer.StatusSnapshot(false, 0, false, 0L, 0L)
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
        setKeepScreenOn(false);
        windowManager.removeView(rootView);
        attached = false;
    }

    public void updateUi(
            int mode,
            boolean isRunning,
            boolean isPaused,
            boolean isMoveMarkerActive,
            boolean isJumpMarkerActive,
            AutomationTimer.StatusSnapshot snapshot
    ) {
        this.running = isRunning;
        if (mode == PreferenceManager.MODE_RANDOM_BOUNCE) {
            tvModeBadge.setText(R.string.pill_mode_bounce);
            btnMoveTarget.setAlpha(0.55f);
            btnJumpTarget.setAlpha(0.55f);
            if (!holdHelper.isHolding(btnBounceToggle)) {
                btnBounceToggle.setText(R.string.pill_bounce_on);
            }
            btnBounceToggle.setBackgroundResource(R.drawable.bg_badge_ok);
            btnBounceToggle.setTextColor(context.getColor(R.color.accent_green));
            bounceParamsRow.setVisibility(View.VISIBLE);
            tvSpeedValue.setText(context.getString(
                    R.string.pill_speed_fmt,
                    Math.round(preferenceManager.getBounceSpeedPx())
            ));
            tvRandomValue.setText(context.getString(
                    R.string.pill_random_fmt,
                    Math.round(preferenceManager.getBounceRandomness() * 100f)
            ));
        } else {
            if (mode == PreferenceManager.MODE_KEEP_AWAKE) {
                tvModeBadge.setText(R.string.pill_mode_awake);
                btnMoveTarget.setAlpha(0.55f);
                btnJumpTarget.setAlpha(0.55f);
            } else {
                tvModeBadge.setText(R.string.pill_mode_gamer);
                btnMoveTarget.setAlpha(1.0f);
                btnJumpTarget.setAlpha(1.0f);
            }
            if (!holdHelper.isHolding(btnBounceToggle)) {
                btnBounceToggle.setText(R.string.pill_bounce_off);
            }
            btnBounceToggle.setBackgroundResource(R.drawable.bg_button_secondary);
            btnBounceToggle.setTextColor(context.getColor(R.color.text_secondary));
            bounceParamsRow.setVisibility(View.GONE);
        }

        if (isRunning) {
            tvStatusLabel.setText(R.string.pill_status_active);
            tvStatusLabel.setTextColor(context.getColor(R.color.accent_green));
            if (!holdHelper.isHolding(btnStartPause)) {
                btnStartPause.setText(R.string.pill_pause);
            }
            btnStartPause.setBackgroundResource(R.drawable.bg_button_secondary);
            btnGamerStop.setEnabled(true);
            btnGamerStop.setAlpha(1.0f);
            tintStatusDot(context.getColor(R.color.accent_green));
        } else if (isPaused) {
            tvStatusLabel.setText(R.string.pill_status_paused);
            tvStatusLabel.setTextColor(context.getColor(R.color.accent_primary));
            if (!holdHelper.isHolding(btnStartPause)) {
                btnStartPause.setText(R.string.pill_resume);
            }
            btnStartPause.setBackgroundResource(R.drawable.bg_button_primary);
            btnGamerStop.setEnabled(true);
            btnGamerStop.setAlpha(1.0f);
            tintStatusDot(context.getColor(R.color.accent_primary));
        } else {
            tvStatusLabel.setText(R.string.pill_status_stopped);
            tvStatusLabel.setTextColor(context.getColor(R.color.text_secondary));
            if (!holdHelper.isHolding(btnStartPause)) {
                btnStartPause.setText(R.string.pill_start);
            }
            btnStartPause.setBackgroundResource(R.drawable.bg_button_primary);
            btnGamerStop.setEnabled(false);
            btnGamerStop.setAlpha(0.5f);
            tintStatusDot(context.getColor(R.color.accent_red));
        }

        if (isMoveMarkerActive && mode == PreferenceManager.MODE_GAMER_AVATAR) {
            if (!holdHelper.isHolding(btnMoveTarget)) {
                btnMoveTarget.setText(R.string.pill_save_move);
            }
            btnMoveTarget.setBackgroundResource(R.drawable.bg_badge_ok);
        } else {
            if (!holdHelper.isHolding(btnMoveTarget)) {
                btnMoveTarget.setText(R.string.pill_move_target);
            }
            btnMoveTarget.setBackgroundResource(R.drawable.bg_button_secondary);
        }

        if (isJumpMarkerActive && mode == PreferenceManager.MODE_GAMER_AVATAR) {
            if (!holdHelper.isHolding(btnJumpTarget)) {
                btnJumpTarget.setText(R.string.pill_save_jump);
            }
            btnJumpTarget.setBackgroundResource(R.drawable.bg_badge_ok);
        } else {
            if (!holdHelper.isHolding(btnJumpTarget)) {
                btnJumpTarget.setText(R.string.pill_jump_target);
            }
            btnJumpTarget.setBackgroundResource(R.drawable.bg_button_secondary);
        }

        updateTimers(snapshot);
    }

    public void updateTimers(AutomationTimer.StatusSnapshot snapshot) {
        if (snapshot == null || (!snapshot.running && !snapshot.paused)) {
            tvRunningTimer.setText(R.string.timer_zero);
            tvRunningTimer.setTextColor(context.getColor(R.color.text_secondary));
            SessionDuration configured = preferenceManager.getSessionDuration();
            if (configured.isUnlimited()) {
                tvSessionRemaining.setText(R.string.pill_session_unlimited);
            } else {
                tvSessionRemaining.setText(AutomationTimer.formatRunningTime(configured.getDurationMs()));
            }
            tvSessionRemaining.setTextColor(context.getColor(R.color.text_muted));
            tvNextAction.setText(R.string.pill_status_stopped);
            tvNextAction.setTextColor(context.getColor(R.color.text_muted));
            return;
        }

        tvRunningTimer.setText(snapshot.getFormattedRunningTime());
        tvRunningTimer.setTextColor(context.getColor(R.color.text_primary));

        if (snapshot.unlimitedSession) {
            tvSessionRemaining.setText(R.string.pill_session_unlimited);
            tvSessionRemaining.setTextColor(context.getColor(R.color.text_secondary));
        } else {
            tvSessionRemaining.setText(snapshot.getFormattedSessionRemaining());
            tvSessionRemaining.setTextColor(context.getColor(R.color.accent_primary));
        }

        String nextAction = snapshot.getFormattedNextAction();
        tvNextAction.setText(nextAction);
        if (AutomationTimer.STATE_PAUSED.equals(nextAction)) {
            tvNextAction.setTextColor(context.getColor(R.color.accent_primary));
        } else if (AutomationTimer.STATE_EXECUTING.equals(nextAction)) {
            tvNextAction.setTextColor(context.getColor(R.color.accent_primary));
        } else {
            tvNextAction.setTextColor(context.getColor(R.color.accent_green));
        }
    }

    public void reclampToScreen() {
        if (!attached) {
            return;
        }
        Point screen = DeviceUtils.getScreenSize(context);
        int pillWidth = rootView.getWidth() > 0 ? rootView.getWidth() : DeviceUtils.dpToPx(context, 250);
        int pillHeight = rootView.getHeight() > 0 ? rootView.getHeight() : DeviceUtils.dpToPx(context, 180);

        layoutParams.x = DeviceUtils.clampInt(layoutParams.x, 0, Math.max(0, screen.x - pillWidth));
        layoutParams.y = DeviceUtils.clampInt(layoutParams.y, 0, Math.max(0, screen.y - pillHeight));
        windowManager.updateView(rootView, layoutParams);
    }

    @Override
    public void setKeepScreenOn(boolean keepScreenOn) {
        if (attached) {
            windowManager.setKeepScreenOn(rootView, layoutParams, keepScreenOn);
        }
    }

    private void tintStatusDot(int color) {
        if (statusDot.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) statusDot.getBackground().mutate()).setColor(color);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void bindInteractions() {
        holdHelper.attach(btnBounceToggle, true, () -> true, () -> {
            if (callback != null) {
                callback.onToggleRandomBounceMode();
            }
        });

        holdHelper.attach(btnSpeedDown, true, () -> true, () -> {
            if (callback != null) {
                callback.onBounceSpeedDelta(-SPEED_STEP_PX);
            }
        });

        holdHelper.attach(btnSpeedUp, true, () -> true, () -> {
            if (callback != null) {
                callback.onBounceSpeedDelta(SPEED_STEP_PX);
            }
        });

        holdHelper.attach(btnRandomDown, true, () -> true, () -> {
            if (callback != null) {
                callback.onBounceRandomnessDelta(-RANDOMNESS_STEP);
            }
        });

        holdHelper.attach(btnRandomUp, true, () -> true, () -> {
            if (callback != null) {
                callback.onBounceRandomnessDelta(RANDOMNESS_STEP);
            }
        });

        // Start & Resume execute immediately on single tap; Pause requires 5s continuous hold.
        holdHelper.attach(btnStartPause, true, () -> running, () -> {
            if (callback != null) {
                callback.onToggleStartPause();
            }
        });

        holdHelper.attach(btnGamerStop, true, () -> true, () -> {
            if (callback != null) {
                callback.onStopGamer();
            }
        });

        holdHelper.attach(btnMoveTarget, true, () -> true, () -> {
            if (callback != null) {
                callback.onToggleMoveTarget();
            }
        });

        holdHelper.attach(btnJumpTarget, true, () -> true, () -> {
            if (callback != null) {
                callback.onToggleJumpTarget();
            }
        });

        holdHelper.attach(btnEmergencyStop, true, () -> true, () -> {
            if (callback != null) {
                callback.onEmergencyStopRequested();
            }
        });

        holdHelper.attach(btnCloseOverlay, true, () -> true, () -> {
            if (callback != null) {
                callback.onCloseRequested();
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
                            int pillWidth = rootView.getWidth() > 0
                                    ? rootView.getWidth()
                                    : DeviceUtils.dpToPx(context, 250);
                            int pillHeight = rootView.getHeight() > 0
                                    ? rootView.getHeight()
                                    : DeviceUtils.dpToPx(context, 180);

                            layoutParams.x = DeviceUtils.clampInt(
                                    startParamX + Math.round(dx),
                                    0,
                                    Math.max(0, screen.x - pillWidth)
                            );
                            layoutParams.y = DeviceUtils.clampInt(
                                    startParamY + Math.round(dy),
                                    0,
                                    Math.max(0, screen.y - pillHeight)
                            );
                            windowManager.updateView(rootView, layoutParams);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (dragging) {
                            preferenceManager.savePillPosition(layoutParams.x, layoutParams.y);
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
        View pillHeader = rootView.findViewById(R.id.pillHeader);
        if (pillHeader != null) {
            pillHeader.setOnTouchListener(dragListener);
        }
        View pillTimerRow = rootView.findViewById(R.id.pillTimerRow);
        if (pillTimerRow != null) {
            pillTimerRow.setOnTouchListener(dragListener);
        }
    }
}
