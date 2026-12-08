package com.floatcontrol.shared.movement;

import java.security.SecureRandom;
import java.util.Random;

/**
 * Shared pure-Java physics engine for Random Bounce Movement across Android and Windows.
 * Maintains position (x, y), diagonal velocity (vx, vy), boundary collision reflection,
 * bounded directional randomization, clamping, zero-velocity prevention, and session state.
 */
public final class RandomBounceEngine {

    public static final float DEFAULT_SPEED_PX_PER_SEC = 360f;
    public static final float MIN_SPEED_PX_PER_SEC = 80f;
    public static final float MAX_SPEED_PX_PER_SEC = 1600f;

    public static final float DEFAULT_RANDOMNESS = 0.35f;
    public static final float MIN_RANDOMNESS = 0f;
    public static final float MAX_RANDOMNESS = 1f;

    public static final float DEFAULT_MARGIN_PX = 24f;
    public static final float MAX_COLLISION_VARIATION_DEG = 22f;
    public static final float MIN_AXIS_VELOCITY_RATIO = 0.28f;

    public static final class StepResult {
        public final float fromX;
        public final float fromY;
        public final float toX;
        public final float toY;
        public final boolean collidedX;
        public final boolean collidedY;

        public StepResult(
                float fromX,
                float fromY,
                float toX,
                float toY,
                boolean collidedX,
                boolean collidedY
        ) {
            this.fromX = fromX;
            this.fromY = fromY;
            this.toX = toX;
            this.toY = toY;
            this.collidedX = collidedX;
            this.collidedY = collidedY;
        }

        public boolean collided() {
            return collidedX || collidedY;
        }
    }

    private final Random random;

    private boolean running;
    private long sessionId;
    private MovementBounds bounds;
    private float x;
    private float y;
    private float vx;
    private float vy;
    private float speedPxPerSec = DEFAULT_SPEED_PX_PER_SEC;
    private float randomnessIntensity = DEFAULT_RANDOMNESS;
    private boolean collidedLastStep;

    public RandomBounceEngine() {
        this(new SecureRandom());
    }

    public RandomBounceEngine(Random random) {
        if (random == null) {
            throw new IllegalArgumentException("Random must not be null");
        }
        this.random = random;
        this.bounds = MovementBounds.ofSize(1080f, 1920f, DEFAULT_MARGIN_PX);
    }

    public synchronized long start(
            MovementBounds bounds,
            float speedPxPerSec,
            float randomnessIntensity
    ) {
        if (bounds == null) {
            throw new IllegalArgumentException("MovementBounds must not be null");
        }
        float startX = bounds.minX + (0.15f + 0.70f * random.nextFloat()) * bounds.spanX();
        float startY = bounds.minY + (0.15f + 0.70f * random.nextFloat()) * bounds.spanY();
        int signX = random.nextBoolean() ? 1 : -1;
        int signY = random.nextBoolean() ? 1 : -1;
        double baseAngle = Math.toRadians(28.0 + random.nextDouble() * 34.0);
        float initVx = (float) (signX * Math.cos(baseAngle));
        float initVy = (float) (signY * Math.sin(baseAngle));

        return startWithState(bounds, startX, startY, initVx, initVy, speedPxPerSec, randomnessIntensity);
    }

    public synchronized long startWithState(
            MovementBounds bounds,
            float startX,
            float startY,
            float dirX,
            float dirY,
            float speedPxPerSec,
            float randomnessIntensity
    ) {
        if (bounds == null) {
            throw new IllegalArgumentException("MovementBounds must not be null");
        }
        this.bounds = bounds;
        this.speedPxPerSec = clampSpeed(speedPxPerSec);
        this.randomnessIntensity = clampRandomness(randomnessIntensity);
        this.x = bounds.clampX(startX);
        this.y = bounds.clampY(startY);

        float safeDirX = Float.isFinite(dirX) ? dirX : 1f;
        float safeDirY = Float.isFinite(dirY) ? dirY : 1f;
        this.vx = safeDirX;
        this.vy = safeDirY;
        normalizeVelocityPreservingSigns(safeDirX >= 0f ? 1 : -1, safeDirY >= 0f ? 1 : -1);

        this.sessionId++;
        this.running = true;
        this.collidedLastStep = false;
        return this.sessionId;
    }

    public synchronized void updateBounds(MovementBounds newBounds) {
        if (newBounds == null) {
            return;
        }
        this.bounds = newBounds;
        this.x = newBounds.clampX(this.x);
        this.y = newBounds.clampY(this.y);
    }

    public synchronized void updateParameters(float speedPxPerSec, float randomnessIntensity) {
        this.speedPxPerSec = clampSpeed(speedPxPerSec);
        this.randomnessIntensity = clampRandomness(randomnessIntensity);
        if (running || Math.abs(vx) > 0f || Math.abs(vy) > 0f) {
            normalizeVelocityPreservingSigns(vx >= 0f ? 1 : -1, vy >= 0f ? 1 : -1);
        }
    }

    public synchronized StepResult advance(float dtSeconds) {
        if (!Float.isFinite(dtSeconds) || dtSeconds <= 0f) {
            collidedLastStep = false;
            return new StepResult(x, y, x, y, false, false);
        }

        final float startX = x;
        final float startY = y;

        float candidateX = x + vx * dtSeconds;
        float candidateY = y + vy * dtSeconds;

        boolean hitX = false;
        boolean hitY = false;

        if (candidateX <= bounds.minX) {
            candidateX = bounds.minX + (bounds.minX - candidateX);
            vx = Math.abs(vx);
            hitX = true;
        } else if (candidateX >= bounds.maxX) {
            candidateX = bounds.maxX - (candidateX - bounds.maxX);
            vx = -Math.abs(vx);
            hitX = true;
        }

        if (candidateY <= bounds.minY) {
            candidateY = bounds.minY + (bounds.minY - candidateY);
            vy = Math.abs(vy);
            hitY = true;
        } else if (candidateY >= bounds.maxY) {
            candidateY = bounds.maxY - (candidateY - bounds.maxY);
            vy = -Math.abs(vy);
            hitY = true;
        }

        x = bounds.clampX(candidateX);
        y = bounds.clampY(candidateY);
        collidedLastStep = hitX || hitY;

        if (collidedLastStep) {
            applyPostCollisionVariation(vx >= 0f ? 1 : -1, vy >= 0f ? 1 : -1);
        } else {
            ensureNonZeroDiagonalVelocity();
        }

        return new StepResult(startX, startY, x, y, hitX, hitY);
    }

    public synchronized void invalidateAndReset() {
        sessionId++;
        running = false;
        collidedLastStep = false;
        x = 0f;
        y = 0f;
        vx = 0f;
        vy = 0f;
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized long getSessionId() {
        return sessionId;
    }

    public synchronized MovementBounds getBounds() {
        return bounds;
    }

    public synchronized float getX() {
        return x;
    }

    public synchronized float getY() {
        return y;
    }

    public synchronized float getVx() {
        return vx;
    }

    public synchronized float getVy() {
        return vy;
    }

    public synchronized float getSpeedPxPerSec() {
        return speedPxPerSec;
    }

    public synchronized float getRandomnessIntensity() {
        return randomnessIntensity;
    }

    public synchronized boolean didCollideLastStep() {
        return collidedLastStep;
    }

    private void applyPostCollisionVariation(int expectedSignX, int expectedSignY) {
        double currentAngle = Math.atan2(vy, vx);
        float maxRad = (float) Math.toRadians(MAX_COLLISION_VARIATION_DEG) * randomnessIntensity;
        float deltaRad = (random.nextFloat() * 2f - 1f) * maxRad;
        double perturbedAngle = currentAngle + deltaRad;

        vx = expectedSignX * (float) Math.abs(Math.cos(perturbedAngle));
        vy = expectedSignY * (float) Math.abs(Math.sin(perturbedAngle));
        normalizeVelocityPreservingSigns(expectedSignX, expectedSignY);
    }

    private void ensureNonZeroDiagonalVelocity() {
        float minComponent = speedPxPerSec * MIN_AXIS_VELOCITY_RATIO;
        if (Math.abs(vx) < minComponent
                || Math.abs(vy) < minComponent
                || !Float.isFinite(vx)
                || !Float.isFinite(vy)) {
            normalizeVelocityPreservingSigns(vx >= 0f ? 1 : -1, vy >= 0f ? 1 : -1);
        }
    }

    private void normalizeVelocityPreservingSigns(int signX, int signY) {
        double mag = Math.hypot(vx, vy);
        double ux;
        double uy;
        if (!Double.isFinite(mag) || mag < 1e-4) {
            ux = 0.70710678;
            uy = 0.70710678;
        } else {
            ux = Math.abs(vx) / mag;
            uy = Math.abs(vy) / mag;
        }

        if (ux < MIN_AXIS_VELOCITY_RATIO) {
            ux = MIN_AXIS_VELOCITY_RATIO;
            uy = Math.sqrt(Math.max(0.0, 1.0 - ux * ux));
        } else if (uy < MIN_AXIS_VELOCITY_RATIO) {
            uy = MIN_AXIS_VELOCITY_RATIO;
            ux = Math.sqrt(Math.max(0.0, 1.0 - uy * uy));
        }

        vx = (float) (signX * ux * speedPxPerSec);
        vy = (float) (signY * uy * speedPxPerSec);
    }

    public static float clampSpeed(float speed) {
        if (!Float.isFinite(speed)) {
            return DEFAULT_SPEED_PX_PER_SEC;
        }
        return Math.max(MIN_SPEED_PX_PER_SEC, Math.min(MAX_SPEED_PX_PER_SEC, speed));
    }

    public static float clampRandomness(float randomness) {
        if (!Float.isFinite(randomness)) {
            return DEFAULT_RANDOMNESS;
        }
        return Math.max(MIN_RANDOMNESS, Math.min(MAX_RANDOMNESS, randomness));
    }
}
