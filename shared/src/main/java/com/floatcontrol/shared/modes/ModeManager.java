package com.floatcontrol.shared.modes;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Pure-Java coordinator enforcing strict mutual exclusion between Gamer Mode
 * and Mouse Floating Mode across Android and Windows desktop builds.
 */
public final class ModeManager {

    public interface LifecycleHooks {
        void stopGamerMode(String reason);

        void stopMouseMode(String reason);
    }

    public interface ModeChangeListener {
        void onModeChanged(ActiveMode previousMode, ActiveMode newMode, String reason);
    }

    private final LifecycleHooks hooks;
    private final List<ModeChangeListener> listeners = new CopyOnWriteArrayList<>();
    private ActiveMode activeMode = ActiveMode.ACTIVE_NONE;

    public ModeManager() {
        this(null);
    }

    public ModeManager(LifecycleHooks hooks) {
        this.hooks = hooks;
    }

    public synchronized ActiveMode getActiveMode() {
        return activeMode;
    }

    public synchronized boolean isGamerActive() {
        return activeMode == ActiveMode.ACTIVE_GAMER;
    }

    public synchronized boolean isMouseActive() {
        return activeMode == ActiveMode.ACTIVE_MOUSE;
    }

    public void addListener(ModeChangeListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(ModeChangeListener listener) {
        listeners.remove(listener);
    }

    /**
     * Transitions to {@link ActiveMode#ACTIVE_GAMER}, safely stopping Mouse Floating Mode first
     * if currently active.
     */
    public synchronized ActiveMode activateGamerMode(String reason) {
        String safeReason = sanitizeReason(reason, "Switched to Gamer Mode");
        ActiveMode previous = activeMode;
        if (previous == ActiveMode.ACTIVE_MOUSE && hooks != null) {
            hooks.stopMouseMode(safeReason);
        }
        activeMode = ActiveMode.ACTIVE_GAMER;
        if (previous != activeMode) {
            notifyListeners(previous, activeMode, safeReason);
        }
        return activeMode;
    }

    /**
     * Transitions to {@link ActiveMode#ACTIVE_MOUSE}, safely stopping Gamer Mode first
     * if currently active.
     */
    public synchronized ActiveMode activateMouseMode(String reason) {
        String safeReason = sanitizeReason(reason, "Switched to Mouse Floating Mode");
        ActiveMode previous = activeMode;
        if (previous == ActiveMode.ACTIVE_GAMER && hooks != null) {
            hooks.stopGamerMode(safeReason);
        }
        activeMode = ActiveMode.ACTIVE_MOUSE;
        if (previous != activeMode) {
            notifyListeners(previous, activeMode, safeReason);
        }
        return activeMode;
    }

    public synchronized void deactivateMode(ActiveMode mode, String reason) {
        if (mode == null || mode == ActiveMode.ACTIVE_NONE) {
            return;
        }
        if (activeMode != mode) {
            return;
        }
        String safeReason = sanitizeReason(reason, mode.getDisplayName() + " stopped");
        ActiveMode previous = activeMode;
        activeMode = ActiveMode.ACTIVE_NONE;
        notifyListeners(previous, activeMode, safeReason);
    }

    /**
     * Idempotently stops both Gamer Mode and Mouse Floating Mode without requiring PIN.
     */
    public synchronized void emergencyStopAll(String reason) {
        String safeReason = sanitizeReason(reason, "Emergency stop");
        ActiveMode previous = activeMode;
        activeMode = ActiveMode.ACTIVE_NONE;
        if (hooks != null) {
            hooks.stopGamerMode(safeReason);
            hooks.stopMouseMode(safeReason);
        }
        if (previous != ActiveMode.ACTIVE_NONE) {
            notifyListeners(previous, ActiveMode.ACTIVE_NONE, safeReason);
        }
    }

    private void notifyListeners(ActiveMode previous, ActiveMode current, String reason) {
        for (ModeChangeListener listener : listeners) {
            listener.onModeChanged(previous, current, reason);
        }
    }

    private static String sanitizeReason(String reason, String fallback) {
        return (reason == null || reason.trim().isEmpty()) ? fallback : reason.trim();
    }
}
