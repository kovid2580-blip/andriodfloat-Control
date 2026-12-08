package com.floatcontrol.automation;

import android.os.SystemClock;

/**
 * Coordinates Mode 2 (Keep-Awake / Micro-Movement):
 * applies FLAG_KEEP_SCREEN_ON on the visible overlay window and dispatches
 * a best-effort micro-tap at (5, 5) every 30 seconds without overlapping gestures.
 */
public final class KeepAwakeController {

    public static final long INTERVAL_MS = 30_000L;
    public static final float MICRO_GESTURE_X = 5f;
    public static final float MICRO_GESTURE_Y = 5f;
    public static final long MICRO_GESTURE_DURATION_MS = 10L;

    public interface KeepAwakeHost {
        void setKeepScreenOn(boolean keepScreenOn);
    }

    private final GamerController.GestureExecutor gestureExecutor;
    private final GamerController.Scheduler scheduler;
    private final AutomationTimer.TimeSource timeSource;
    private KeepAwakeHost host;
    private GamerController.StateListener stateListener;

    private boolean running;
    private boolean gestureInFlight;
    private long sessionId;
    private long sessionStartElapsedMs;
    private long nextActionDeadlineElapsedMs;
    private Runnable pendingRunnable;

    public KeepAwakeController(
            GamerController.GestureExecutor gestureExecutor,
            GamerController.Scheduler scheduler
    ) {
        this(gestureExecutor, scheduler, SystemClock::elapsedRealtime);
    }

    public KeepAwakeController(
            GamerController.GestureExecutor gestureExecutor,
            GamerController.Scheduler scheduler,
            AutomationTimer.TimeSource timeSource
    ) {
        if (gestureExecutor == null || scheduler == null || timeSource == null) {
            throw new IllegalArgumentException("GestureExecutor, Scheduler, and TimeSource must not be null");
        }
        this.gestureExecutor = gestureExecutor;
        this.scheduler = scheduler;
        this.timeSource = timeSource;
    }

    public synchronized void setHost(KeepAwakeHost host) {
        this.host = host;
    }

    public void setStateListener(GamerController.StateListener stateListener) {
        this.stateListener = stateListener;
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized boolean isGestureInFlight() {
        return gestureInFlight;
    }

    public synchronized long getElapsedMs() {
        if (!running || sessionStartElapsedMs <= 0L) {
            return 0L;
        }
        return Math.max(0L, timeSource.elapsedRealtime() - sessionStartElapsedMs);
    }

    public synchronized long getNextActionDeadlineElapsedMs() {
        return nextActionDeadlineElapsedMs;
    }

    public synchronized long getNextActionRemainingMs() {
        return AutomationTimer.computeRemainingMs(
                running,
                gestureInFlight,
                nextActionDeadlineElapsedMs,
                timeSource.elapsedRealtime()
        );
    }

    public synchronized boolean start(KeepAwakeHost activeHost) {
        if (activeHost != null) {
            this.host = activeHost;
        }
        if (running) {
            if (this.host != null) {
                this.host.setKeepScreenOn(true);
            }
            return true;
        }

        cancelPendingRunnable();
        sessionId++;
        final long activeSessionId = sessionId;
        running = true;
        gestureInFlight = false;
        sessionStartElapsedMs = timeSource.elapsedRealtime();
        nextActionDeadlineElapsedMs = 0L;

        if (this.host != null) {
            this.host.setKeepScreenOn(true);
        }

        notifyState(true, "Keep-awake mode active");
        scheduleNextGesture(activeSessionId);
        return true;
    }

    public synchronized void stop(String reason) {
        if (!running && pendingRunnable == null && !gestureInFlight) {
            if (host != null) {
                host.setKeepScreenOn(false);
            }
            return;
        }
        stopInternal(reason == null || reason.isEmpty() ? "Stopped" : reason);
    }

    /**
     * Immediately cancels scheduled micro-taps, clears screen-on flag, and resets timer state.
     */
    public synchronized void emergencyStop(String reason) {
        stopInternal(reason == null || reason.isEmpty() ? "Emergency stop" : reason);
    }

    private synchronized void scheduleNextGesture(final long activeSessionId) {
        if (!running || activeSessionId != sessionId) {
            return;
        }
        nextActionDeadlineElapsedMs = timeSource.elapsedRealtime() + INTERVAL_MS;
        Runnable task = () -> dispatchMicroGesture(activeSessionId);
        pendingRunnable = task;
        scheduler.postDelayed(task, INTERVAL_MS);
    }

    private synchronized void dispatchMicroGesture(final long activeSessionId) {
        pendingRunnable = null;
        if (!running || activeSessionId != sessionId || gestureInFlight) {
            return;
        }

        gestureInFlight = true;
        nextActionDeadlineElapsedMs = 0L;
        boolean accepted = gestureExecutor.dispatchTap(
                MICRO_GESTURE_X,
                MICRO_GESTURE_Y,
                MICRO_GESTURE_DURATION_MS,
                new GamerController.GestureCallback() {
                    @Override
                    public void onCompleted() {
                        onMicroGestureCompleted(activeSessionId);
                    }

                    @Override
                    public void onCancelled() {
                        onMicroGestureCancelled(activeSessionId);
                    }
                }
        );

        if (!accepted) {
            gestureInFlight = false;
            stopInternal("Keep-awake gesture dispatch failed");
        }
    }

    private synchronized void onMicroGestureCompleted(final long activeSessionId) {
        gestureInFlight = false;
        if (running && activeSessionId == sessionId) {
            scheduleNextGesture(activeSessionId);
        }
    }

    private synchronized void onMicroGestureCancelled(final long activeSessionId) {
        gestureInFlight = false;
        if (running && activeSessionId == sessionId) {
            stopInternal("Keep-awake gesture cancelled");
        }
    }

    private void stopInternal(String reason) {
        boolean wasRunning = running;
        sessionId++;
        running = false;
        gestureInFlight = false;
        sessionStartElapsedMs = 0L;
        nextActionDeadlineElapsedMs = 0L;
        cancelPendingRunnable();
        if (host != null) {
            host.setKeepScreenOn(false);
        }
        if (wasRunning) {
            notifyState(false, reason);
        }
    }

    private void cancelPendingRunnable() {
        if (pendingRunnable != null) {
            scheduler.removeCallbacks(pendingRunnable);
            pendingRunnable = null;
        }
    }

    private void notifyState(boolean isRunning, String reason) {
        GamerController.StateListener listener = stateListener;
        if (listener != null) {
            listener.onStateChanged(isRunning, reason);
        }
    }
}
