package com.floatcontrol.modes;

import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.storage.PreferenceManager;

/**
 * Independent Android Mouse Floating Mode controller.
 * Manages floating mouse cursor state, cursor speed, clicks, scrolls, panel minimize state,
 * and optional independent mouse timer without initializing Gamer Mode automation.
 */
public final class MouseModeController {

    public interface GestureBridge {
        boolean dispatchLeftClick(float x, float y);

        boolean dispatchDoubleClick(float x, float y);

        boolean dispatchRightClick(float x, float y);

        boolean dispatchScroll(float x, float y, float deltaY);
    }

    public interface StateListener {
        void onMouseStateChanged(boolean active, float cursorX, float cursorY, String lastAction);
    }

    public static final float SCROLL_STEP_PX = 360f;

    private final GestureBridge gestureBridge;
    private final StateListener listener;

    private boolean active;
    private boolean minimized;
    private float cursorX = 320f;
    private float cursorY = 480f;
    private float screenWidth = 1080f;
    private float screenHeight = 1920f;
    private int cursorSpeedStepPx = 28;
    private long startedElapsedMs;
    private SessionDuration mouseDuration = SessionDuration.unlimited();
    private String lastAction = "Stopped";

    public MouseModeController(GestureBridge gestureBridge, StateListener listener) {
        if (gestureBridge == null) {
            throw new IllegalArgumentException("GestureBridge must not be null");
        }
        this.gestureBridge = gestureBridge;
        this.listener = listener;
    }

    public synchronized void configureDisplay(float width, float height) {
        this.screenWidth = Math.max(100f, width);
        this.screenHeight = Math.max(100f, height);
        clampCursorToBounds();
    }

    public synchronized boolean start(
            float initialX,
            float initialY,
            int speedStepPx,
            boolean minimized,
            SessionDuration optionalDuration,
            long nowElapsedMs
    ) {
        this.cursorX = initialX;
        this.cursorY = initialY;
        clampCursorToBounds();
        this.cursorSpeedStepPx = Math.max(4, Math.min(160, speedStepPx));
        this.minimized = minimized;
        this.mouseDuration = optionalDuration == null ? SessionDuration.unlimited() : optionalDuration;
        this.startedElapsedMs = Math.max(0L, nowElapsedMs);
        this.active = true;
        this.lastAction = "Floating Mouse Ready";
        notifyStateChanged();
        return true;
    }

    public synchronized void stop(String reason) {
        if (!active && "Stopped".equals(lastAction)) {
            return;
        }
        active = false;
        startedElapsedMs = 0L;
        lastAction = (reason == null || reason.isEmpty()) ? "Floating Mouse Stopped" : reason;
        notifyStateChanged();
    }

    public synchronized void emergencyStop(String reason) {
        stop(reason == null || reason.isEmpty() ? "Emergency Stop" : reason);
    }

    public synchronized boolean isActive() {
        return active;
    }

    public synchronized boolean isMinimized() {
        return minimized;
    }

    public synchronized void setMinimized(boolean minimized) {
        this.minimized = minimized;
        notifyStateChanged();
    }

    public synchronized float getCursorX() {
        return cursorX;
    }

    public synchronized float getCursorY() {
        return cursorY;
    }

    public synchronized int getCursorSpeedStepPx() {
        return cursorSpeedStepPx;
    }

    public synchronized void setCursorSpeedStepPx(int stepPx) {
        this.cursorSpeedStepPx = Math.max(4, Math.min(160, stepPx));
        notifyStateChanged();
    }

    public synchronized String getLastAction() {
        return lastAction;
    }

    public synchronized SessionDuration getMouseDuration() {
        return mouseDuration;
    }

    public synchronized AutomationTimer.StatusSnapshot getStatusSnapshot(long nowElapsedMs) {
        if (!active) {
            return new AutomationTimer.StatusSnapshot(
                    false,
                    false,
                    0,
                    false,
                    0L,
                    0L,
                    mouseDuration.isUnlimited(),
                    0L,
                    SessionState.Status.STOPPED
            );
        }
        long elapsed = Math.max(0L, nowElapsedMs - startedElapsedMs);
        long remaining = mouseDuration.isUnlimited()
                ? 0L
                : Math.max(0L, mouseDuration.getDurationMs() - elapsed);
        return new AutomationTimer.StatusSnapshot(
                true,
                false,
                PreferenceManager.MODE_KEEP_AWAKE,
                false,
                elapsed,
                0L,
                mouseDuration.isUnlimited(),
                remaining,
                SessionState.Status.RUNNING
        );
    }

    public synchronized boolean isTimedExpired(long nowElapsedMs) {
        if (!active || mouseDuration.isUnlimited()) {
            return false;
        }
        return (nowElapsedMs - startedElapsedMs) >= mouseDuration.getDurationMs();
    }

    public synchronized void moveCursorBy(float dx, float dy) {
        if (!active) {
            return;
        }
        cursorX += dx;
        cursorY += dy;
        clampCursorToBounds();
        lastAction = "Cursor (" + Math.round(cursorX) + ", " + Math.round(cursorY) + ")";
        notifyStateChanged();
    }

    public synchronized void moveCursorDirection(int dirX, int dirY) {
        moveCursorBy(dirX * cursorSpeedStepPx, dirY * cursorSpeedStepPx);
    }

    public synchronized void setCursorPosition(float x, float y) {
        cursorX = x;
        cursorY = y;
        clampCursorToBounds();
        lastAction = "Cursor (" + Math.round(cursorX) + ", " + Math.round(cursorY) + ")";
        notifyStateChanged();
    }

    public boolean leftClick() {
        float x;
        float y;
        synchronized (this) {
            if (!active) {
                return false;
            }
            x = cursorX;
            y = cursorY;
        }
        boolean ok = gestureBridge.dispatchLeftClick(x, y);
        synchronized (this) {
            lastAction = ok ? "Left Click" : "Left Click failed (Accessibility)";
            notifyStateChanged();
        }
        return ok;
    }

    public boolean doubleClick() {
        float x;
        float y;
        synchronized (this) {
            if (!active) {
                return false;
            }
            x = cursorX;
            y = cursorY;
        }
        boolean ok = gestureBridge.dispatchDoubleClick(x, y);
        synchronized (this) {
            lastAction = ok ? "Double Click" : "Double Click failed (Accessibility)";
            notifyStateChanged();
        }
        return ok;
    }

    public boolean rightClick() {
        float x;
        float y;
        synchronized (this) {
            if (!active) {
                return false;
            }
            x = cursorX;
            y = cursorY;
        }
        boolean ok = gestureBridge.dispatchRightClick(x, y);
        synchronized (this) {
            lastAction = ok ? "Right Click (Long-Press)" : "Right Click failed (Accessibility)";
            notifyStateChanged();
        }
        return ok;
    }

    public boolean scrollUp() {
        return performScroll(-SCROLL_STEP_PX, "Scroll Up");
    }

    public boolean scrollDown() {
        return performScroll(SCROLL_STEP_PX, "Scroll Down");
    }

    private boolean performScroll(float deltaY, String label) {
        float x;
        float y;
        synchronized (this) {
            if (!active) {
                return false;
            }
            x = cursorX;
            y = cursorY;
        }
        boolean ok = gestureBridge.dispatchScroll(x, y, deltaY);
        synchronized (this) {
            lastAction = ok ? label : (label + " failed (Accessibility)");
            notifyStateChanged();
        }
        return ok;
    }

    private void clampCursorToBounds() {
        cursorX = Math.max(0f, Math.min(Math.max(0f, screenWidth - 1f), cursorX));
        cursorY = Math.max(0f, Math.min(Math.max(0f, screenHeight - 1f), cursorY));
    }

    private void notifyStateChanged() {
        if (listener != null) {
            listener.onMouseStateChanged(active, cursorX, cursorY, lastAction);
        }
    }
}
