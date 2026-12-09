package com.floatcontrol.shared.timers;

/**
 * Pure-Java monotonic press-and-hold confirmation state machine (default 5,000 ms)
 * to prevent accidental mistouches on Stop and secondary control buttons.
 */
public final class HoldToConfirmLogic {

    public static final long DEFAULT_HOLD_DURATION_MS = 5_000L;

    private final TimeSource timeSource;
    private final long holdDurationMs;

    private boolean holding;
    private boolean triggered;
    private long holdId;
    private long startElapsedMs;

    public HoldToConfirmLogic(TimeSource timeSource) {
        this(timeSource, DEFAULT_HOLD_DURATION_MS);
    }

    public HoldToConfirmLogic(TimeSource timeSource, long holdDurationMs) {
        if (timeSource == null) {
            throw new IllegalArgumentException("TimeSource must not be null");
        }
        if (holdDurationMs <= 0L) {
            throw new IllegalArgumentException("holdDurationMs must be positive");
        }
        this.timeSource = timeSource;
        this.holdDurationMs = holdDurationMs;
    }

    public long getHoldDurationMs() {
        return holdDurationMs;
    }

    public synchronized long beginHold() {
        holdId++;
        holding = true;
        triggered = false;
        startElapsedMs = timeSource.elapsedRealtimeMs();
        return holdId;
    }

    public synchronized void cancelHold() {
        holdId++;
        holding = false;
        triggered = false;
        startElapsedMs = 0L;
    }

    public synchronized boolean isHolding() {
        return holding;
    }

    public synchronized boolean pollTrigger(long activeHoldId) {
        if (!holding || triggered || activeHoldId != holdId) {
            return false;
        }
        long elapsed = Math.max(0L, timeSource.elapsedRealtimeMs() - startElapsedMs);
        if (elapsed >= holdDurationMs) {
            triggered = true;
            holding = false;
            return true;
        }
        return false;
    }

    public synchronized long getRemainingMs() {
        if (!holding) {
            return 0L;
        }
        long elapsed = Math.max(0L, timeSource.elapsedRealtimeMs() - startElapsedMs);
        return Math.max(0L, holdDurationMs - elapsed);
    }

    public synchronized int getRemainingSecondsCeil() {
        long rem = getRemainingMs();
        if (rem <= 0L) {
            return 0;
        }
        return (int) ((rem + 999L) / 1000L);
    }
}
