package com.floatcontrol.automation;

import android.os.SystemClock;

import com.floatcontrol.shared.movement.MovementBounds;
import com.floatcontrol.shared.movement.RandomBounceEngine;

import java.security.SecureRandom;
import java.util.Random;

/**
 * Android AccessibilityService integration for Mode 3 (Random Bounce Movement),
 * delegating movement physics, collision reflection, and clamping to shared RandomBounceEngine.
 */
public final class RandomBounceController {

    public static final float DEFAULT_SPEED_PX_PER_SEC = RandomBounceEngine.DEFAULT_SPEED_PX_PER_SEC;
    public static final float MIN_SPEED_PX_PER_SEC = RandomBounceEngine.MIN_SPEED_PX_PER_SEC;
    public static final float MAX_SPEED_PX_PER_SEC = RandomBounceEngine.MAX_SPEED_PX_PER_SEC;

    public static final float DEFAULT_RANDOMNESS = RandomBounceEngine.DEFAULT_RANDOMNESS;
    public static final float MIN_RANDOMNESS = RandomBounceEngine.MIN_RANDOMNESS;
    public static final float MAX_RANDOMNESS = RandomBounceEngine.MAX_RANDOMNESS;

    public static final long STEP_DURATION_MS = 220L;
    public static final long STEP_PAUSE_MS = 40L;
    public static final float DEFAULT_MARGIN_PX = RandomBounceEngine.DEFAULT_MARGIN_PX;
    public static final float MAX_COLLISION_VARIATION_DEG = RandomBounceEngine.MAX_COLLISION_VARIATION_DEG;
    public static final float MIN_AXIS_VELOCITY_RATIO = RandomBounceEngine.MIN_AXIS_VELOCITY_RATIO;

    private final GamerController.GestureExecutor gestureExecutor;
    private final GamerController.Scheduler scheduler;
    private final AutomationTimer.TimeSource timeSource;
    private final RandomBounceEngine engine;

    private GamerController.StateListener stateListener;

    private boolean gestureInFlight;
    private long sessionStartElapsedMs;
    private long lastStepElapsedMs;
    private long nextActionDeadlineElapsedMs;
    private float marginPx = DEFAULT_MARGIN_PX;
    private Runnable pendingRunnable;

    public RandomBounceController(
            GamerController.GestureExecutor gestureExecutor,
            GamerController.Scheduler scheduler
    ) {
        this(gestureExecutor, scheduler, SystemClock::elapsedRealtime, new SecureRandom());
    }

    public RandomBounceController(
            GamerController.GestureExecutor gestureExecutor,
            GamerController.Scheduler scheduler,
            AutomationTimer.TimeSource timeSource,
            Random random
    ) {
        if (gestureExecutor == null || scheduler == null || timeSource == null || random == null) {
            throw new IllegalArgumentException("RandomBounceController dependencies must not be null");
        }
        this.gestureExecutor = gestureExecutor;
        this.scheduler = scheduler;
        this.timeSource = timeSource;
        this.engine = new RandomBounceEngine(random);
    }

    public void setStateListener(GamerController.StateListener stateListener) {
        this.stateListener = stateListener;
    }

    public synchronized boolean isRunning() {
        return engine.isRunning();
    }

    public synchronized boolean isGestureInFlight() {
        return gestureInFlight;
    }

    public synchronized float getX() {
        return engine.getX();
    }

    public synchronized float getY() {
        return engine.getY();
    }

    public synchronized float getVx() {
        return engine.getVx();
    }

    public synchronized float getVy() {
        return engine.getVy();
    }

    public synchronized float getMinX() {
        return engine.getBounds().minX;
    }

    public synchronized float getMaxX() {
        return engine.getBounds().maxX;
    }

    public synchronized float getMinY() {
        return engine.getBounds().minY;
    }

    public synchronized float getMaxY() {
        return engine.getBounds().maxY;
    }

    public synchronized float getSpeedPxPerSec() {
        return engine.getSpeedPxPerSec();
    }

    public synchronized float getRandomnessIntensity() {
        return engine.getRandomnessIntensity();
    }

    public synchronized long getElapsedMs() {
        if (!engine.isRunning() || sessionStartElapsedMs <= 0L) {
            return 0L;
        }
        return Math.max(0L, timeSource.elapsedRealtime() - sessionStartElapsedMs);
    }

    public synchronized long getNextActionDeadlineElapsedMs() {
        return nextActionDeadlineElapsedMs;
    }

    public synchronized long getNextActionRemainingMs() {
        return AutomationTimer.computeRemainingMs(
                engine.isRunning(),
                gestureInFlight,
                nextActionDeadlineElapsedMs,
                timeSource.elapsedRealtime()
        );
    }

    public synchronized boolean start(
            float screenWidth,
            float screenHeight,
            float speedPxPerSec,
            float randomnessIntensity
    ) {
        return start(screenWidth, screenHeight, speedPxPerSec, randomnessIntensity, DEFAULT_MARGIN_PX);
    }

    public synchronized boolean start(
            float screenWidth,
            float screenHeight,
            float speedPxPerSec,
            float randomnessIntensity,
            float marginPx
    ) {
        if (engine.isRunning()) {
            return true;
        }
        if (!isValidDimension(screenWidth) || !isValidDimension(screenHeight)) {
            notifyState(false, "Invalid display bounds");
            return false;
        }
        this.marginPx = normalizeMargin(screenWidth, screenHeight, marginPx);
        MovementBounds bounds = MovementBounds.ofSize(screenWidth, screenHeight, this.marginPx);
        long activeSessionId = engine.start(bounds, speedPxPerSec, randomnessIntensity);
        return finishStart(activeSessionId);
    }

    public synchronized boolean startWithInitialState(
            float screenWidth,
            float screenHeight,
            float startX,
            float startY,
            float dirX,
            float dirY,
            float speedPxPerSec,
            float randomnessIntensity
    ) {
        if (engine.isRunning()) {
            return true;
        }
        if (!isValidDimension(screenWidth) || !isValidDimension(screenHeight)) {
            notifyState(false, "Invalid display bounds");
            return false;
        }
        this.marginPx = normalizeMargin(screenWidth, screenHeight, DEFAULT_MARGIN_PX);
        MovementBounds bounds = MovementBounds.ofSize(screenWidth, screenHeight, this.marginPx);
        long activeSessionId = engine.startWithState(
                bounds,
                startX,
                startY,
                dirX,
                dirY,
                speedPxPerSec,
                randomnessIntensity
        );
        return finishStart(activeSessionId);
    }

    public synchronized void updateDisplayBounds(float screenWidth, float screenHeight) {
        if (!isValidDimension(screenWidth) || !isValidDimension(screenHeight)) {
            return;
        }
        float effectiveMargin = normalizeMargin(screenWidth, screenHeight, marginPx);
        engine.updateBounds(MovementBounds.ofSize(screenWidth, screenHeight, effectiveMargin));
    }

    public synchronized void updateParameters(float speedPxPerSec, float randomnessIntensity) {
        engine.updateParameters(speedPxPerSec, randomnessIntensity);
    }

    public synchronized boolean advanceByDeltaSeconds(float dtSeconds) {
        return engine.advance(dtSeconds).collided();
    }

    public synchronized void stop(String reason) {
        if (!engine.isRunning() && pendingRunnable == null && !gestureInFlight) {
            return;
        }
        stopInternal(reason == null || reason.isEmpty() ? "Stopped" : reason);
    }

    public synchronized void emergencyStop(String reason) {
        stopInternal(reason == null || reason.isEmpty() ? "Emergency stop" : reason);
    }

    private boolean finishStart(final long activeSessionId) {
        cancelPendingRunnable();
        long now = timeSource.elapsedRealtime();
        gestureInFlight = false;
        sessionStartElapsedMs = now;
        lastStepElapsedMs = now;
        nextActionDeadlineElapsedMs = 0L;

        notifyState(true, "Random bounce active");

        Runnable startTask = () -> executeStep(activeSessionId);
        pendingRunnable = startTask;
        scheduler.post(startTask);
        return true;
    }

    private synchronized void executeStep(final long activeSessionId) {
        pendingRunnable = null;
        if (!engine.isRunning() || activeSessionId != engine.getSessionId() || gestureInFlight) {
            return;
        }

        long now = timeSource.elapsedRealtime();
        long elapsedMs = Math.max(STEP_DURATION_MS, Math.min(1500L, now - lastStepElapsedMs));
        float dtSec = elapsedMs / 1000f;
        lastStepElapsedMs = now;

        RandomBounceEngine.StepResult step = engine.advance(dtSec);

        gestureInFlight = true;
        nextActionDeadlineElapsedMs = 0L;

        boolean accepted = gestureExecutor.dispatchSwipe(
                step.fromX,
                step.fromY,
                step.toX,
                step.toY,
                STEP_DURATION_MS,
                new GamerController.GestureCallback() {
                    @Override
                    public void onCompleted() {
                        onStepCompleted(activeSessionId);
                    }

                    @Override
                    public void onCancelled() {
                        onStepCancelled(activeSessionId);
                    }
                }
        );

        if (!accepted) {
            gestureInFlight = false;
            stopInternal("Bounce gesture dispatch failed");
        }
    }

    private synchronized void onStepCompleted(final long activeSessionId) {
        gestureInFlight = false;
        if (!engine.isRunning() || activeSessionId != engine.getSessionId()) {
            return;
        }

        nextActionDeadlineElapsedMs = timeSource.elapsedRealtime() + STEP_PAUSE_MS;
        Runnable nextTask = () -> executeStep(activeSessionId);
        pendingRunnable = nextTask;
        scheduler.postDelayed(nextTask, STEP_PAUSE_MS);
    }

    private synchronized void onStepCancelled(final long activeSessionId) {
        gestureInFlight = false;
        if (engine.isRunning() && activeSessionId == engine.getSessionId()) {
            stopInternal("Bounce gesture cancelled");
        }
    }

    private void stopInternal(String reason) {
        boolean wasRunning = engine.isRunning();
        engine.invalidateAndReset();
        gestureInFlight = false;
        sessionStartElapsedMs = 0L;
        lastStepElapsedMs = 0L;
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
        GamerController.StateListener listener = stateListener;
        if (listener != null) {
            listener.onStateChanged(isRunning, reason);
        }
    }

    private static boolean isValidDimension(float value) {
        return Float.isFinite(value) && value >= 2f;
    }

    private static float normalizeMargin(float screenWidth, float screenHeight, float requestedMargin) {
        float safe = (Float.isFinite(requestedMargin) && requestedMargin >= 0f)
                ? requestedMargin
                : DEFAULT_MARGIN_PX;
        return Math.min(safe, Math.max(1f, Math.min(screenWidth, screenHeight) * 0.1f));
    }

    public static float clampSpeed(float speed) {
        return RandomBounceEngine.clampSpeed(speed);
    }

    public static float clampRandomness(float randomness) {
        return RandomBounceEngine.clampRandomness(randomness);
    }
}
