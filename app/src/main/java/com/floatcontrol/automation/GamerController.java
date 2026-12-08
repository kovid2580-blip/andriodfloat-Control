package com.floatcontrol.automation;

import android.os.SystemClock;

/**
 * Coordinates Mode 1 (Gamer Avatar Controller) non-blocking gesture cycles:
 * MOVE swipe (x1, y1) -> (x1, max(0, y1 - 150)) over 500ms,
 * wait 150ms,
 * JUMP tap (x2, y2) over 50ms,
 * repeat every 60,000ms after completion.
 */
public final class GamerController {

    public static final long CYCLE_INTERVAL_MS = 60_000L;
    public static final float MOVE_SWIPE_OFFSET_Y = 150f;
    public static final long MOVE_DURATION_MS = 500L;
    public static final long JUMP_DELAY_MS = 150L;
    public static final long JUMP_DURATION_MS = 50L;

    public interface GestureCallback {
        void onCompleted();

        void onCancelled();
    }

    public interface GestureExecutor {
        boolean dispatchSwipe(
                float startX,
                float startY,
                float endX,
                float endY,
                long durationMs,
                GestureCallback callback
        );

        boolean dispatchTap(
                float x,
                float y,
                long durationMs,
                GestureCallback callback
        );
    }

    public interface Scheduler {
        void post(Runnable runnable);

        void postDelayed(Runnable runnable, long delayMs);

        void removeCallbacks(Runnable runnable);
    }

    public interface StateListener {
        void onStateChanged(boolean running, String reason);
    }

    private final GestureExecutor gestureExecutor;
    private final Scheduler scheduler;
    private final AutomationTimer.TimeSource timeSource;
    private StateListener stateListener;

    private boolean running;
    private boolean gestureInFlight;
    private boolean executingSequence;
    private long sessionId;
    private long sessionStartElapsedMs;
    private long nextActionDeadlineElapsedMs;
    private float moveX;
    private float moveY;
    private float jumpX;
    private float jumpY;
    private Runnable pendingRunnable;

    public GamerController(GestureExecutor gestureExecutor, Scheduler scheduler) {
        this(gestureExecutor, scheduler, SystemClock::elapsedRealtime);
    }

    public GamerController(
            GestureExecutor gestureExecutor,
            Scheduler scheduler,
            AutomationTimer.TimeSource timeSource
    ) {
        if (gestureExecutor == null || scheduler == null || timeSource == null) {
            throw new IllegalArgumentException("GestureExecutor, Scheduler, and TimeSource must not be null");
        }
        this.gestureExecutor = gestureExecutor;
        this.scheduler = scheduler;
        this.timeSource = timeSource;
    }

    public void setStateListener(StateListener stateListener) {
        this.stateListener = stateListener;
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized boolean isGestureInFlight() {
        return gestureInFlight;
    }

    public synchronized boolean isExecutingSequence() {
        return running && executingSequence;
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
                executingSequence,
                nextActionDeadlineElapsedMs,
                timeSource.elapsedRealtime()
        );
    }

    public synchronized boolean start(float moveX, float moveY, float jumpX, float jumpY) {
        if (running) {
            return true;
        }
        if (!isValidCoordinate(moveX) || !isValidCoordinate(moveY)
                || !isValidCoordinate(jumpX) || !isValidCoordinate(jumpY)) {
            notifyState(false, "Invalid target coordinates");
            return false;
        }

        this.moveX = Math.max(0f, moveX);
        this.moveY = Math.max(0f, moveY);
        this.jumpX = Math.max(0f, jumpX);
        this.jumpY = Math.max(0f, jumpY);

        cancelPendingRunnable();
        sessionId++;
        final long activeSessionId = sessionId;
        running = true;
        gestureInFlight = false;
        executingSequence = true;
        sessionStartElapsedMs = timeSource.elapsedRealtime();
        nextActionDeadlineElapsedMs = 0L;

        notifyState(true, "Gamer automation running");

        Runnable startTask = () -> executeCycle(activeSessionId);
        pendingRunnable = startTask;
        scheduler.post(startTask);
        return true;
    }

    public synchronized void stop(String reason) {
        if (!running && pendingRunnable == null && !gestureInFlight && !executingSequence) {
            return;
        }
        stopInternal(reason == null || reason.isEmpty() ? "Stopped" : reason);
    }

    /**
     * Immediately halts all scheduled and in-flight automation state without requiring PIN.
     */
    public synchronized void emergencyStop(String reason) {
        stopInternal(reason == null || reason.isEmpty() ? "Emergency stop" : reason);
    }

    private synchronized void executeCycle(final long activeSessionId) {
        pendingRunnable = null;
        if (!running || activeSessionId != sessionId || gestureInFlight) {
            return;
        }

        final float startX = moveX;
        final float startY = moveY;
        final float endY = Math.max(0f, startY - MOVE_SWIPE_OFFSET_Y);

        executingSequence = true;
        nextActionDeadlineElapsedMs = 0L;
        gestureInFlight = true;
        boolean accepted = gestureExecutor.dispatchSwipe(
                startX,
                startY,
                startX,
                endY,
                MOVE_DURATION_MS,
                new GestureCallback() {
                    @Override
                    public void onCompleted() {
                        onMoveCompleted(activeSessionId);
                    }

                    @Override
                    public void onCancelled() {
                        onGestureCancelled(activeSessionId, "Move gesture cancelled");
                    }
                }
        );

        if (!accepted) {
            gestureInFlight = false;
            stopInternal("Move gesture dispatch failed");
        }
    }

    private synchronized void onMoveCompleted(final long activeSessionId) {
        if (!running || activeSessionId != sessionId) {
            gestureInFlight = false;
            return;
        }

        Runnable jumpTask = () -> executeJump(activeSessionId);
        pendingRunnable = jumpTask;
        scheduler.postDelayed(jumpTask, JUMP_DELAY_MS);
    }

    private synchronized void executeJump(final long activeSessionId) {
        pendingRunnable = null;
        if (!running || activeSessionId != sessionId) {
            gestureInFlight = false;
            return;
        }

        boolean accepted = gestureExecutor.dispatchTap(
                jumpX,
                jumpY,
                JUMP_DURATION_MS,
                new GestureCallback() {
                    @Override
                    public void onCompleted() {
                        onJumpCompleted(activeSessionId);
                    }

                    @Override
                    public void onCancelled() {
                        onGestureCancelled(activeSessionId, "Jump gesture cancelled");
                    }
                }
        );

        if (!accepted) {
            gestureInFlight = false;
            stopInternal("Jump gesture dispatch failed");
        }
    }

    private synchronized void onJumpCompleted(final long activeSessionId) {
        gestureInFlight = false;
        if (!running || activeSessionId != sessionId) {
            return;
        }

        executingSequence = false;
        nextActionDeadlineElapsedMs = timeSource.elapsedRealtime() + CYCLE_INTERVAL_MS;
        Runnable nextCycleTask = () -> executeCycle(activeSessionId);
        pendingRunnable = nextCycleTask;
        scheduler.postDelayed(nextCycleTask, CYCLE_INTERVAL_MS);
    }

    private synchronized void onGestureCancelled(final long activeSessionId, String reason) {
        gestureInFlight = false;
        if (running && activeSessionId == sessionId) {
            stopInternal(reason);
        }
    }

    private void stopInternal(String reason) {
        boolean wasRunning = running;
        sessionId++;
        running = false;
        gestureInFlight = false;
        executingSequence = false;
        sessionStartElapsedMs = 0L;
        nextActionDeadlineElapsedMs = 0L;
        cancelPendingRunnable();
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
        StateListener listener = stateListener;
        if (listener != null) {
            listener.onStateChanged(isRunning, reason);
        }
    }

    private static boolean isValidCoordinate(float value) {
        return Float.isFinite(value) && value >= 0f;
    }
}
