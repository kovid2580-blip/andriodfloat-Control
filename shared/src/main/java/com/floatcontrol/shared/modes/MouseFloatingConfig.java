package com.floatcontrol.shared.modes;

import com.floatcontrol.shared.timers.SessionTimerConfig;

/**
 * Independent configuration model for Mouse Floating Mode.
 * Never inherits Gamer Mode session timers or Move/Jump targets.
 */
public final class MouseFloatingConfig {

    public static final int MIN_CURSOR_SPEED_STEP_PX = 4;
    public static final int MAX_CURSOR_SPEED_STEP_PX = 160;
    public static final int DEFAULT_CURSOR_SPEED_STEP_PX = 28;
    public static final int CURSOR_SPEED_DELTA_PX = 8;

    public boolean floatingMouseEnabled = false;
    public int cursorSpeedStepPx = DEFAULT_CURSOR_SPEED_STEP_PX;
    public int panelX = -1;
    public int panelY = -1;
    public boolean panelMinimized = false;
    public SessionTimerConfig mouseSessionTimer = new SessionTimerConfig();

    public static int clampCursorStep(int stepPx) {
        if (stepPx < MIN_CURSOR_SPEED_STEP_PX) {
            return MIN_CURSOR_SPEED_STEP_PX;
        }
        return Math.min(MAX_CURSOR_SPEED_STEP_PX, stepPx);
    }
}
