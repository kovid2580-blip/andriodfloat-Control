package com.floatcontrol.shared.diagnostics;

/**
 * Measures genuine pointer/touch movement statistics and application-level input
 * processing responsiveness from real timestamped input events. Never fabricates values.
 */
public final class InputDiagnosticsTracker {

    public static final class Snapshot {
        public final long eventCount;
        public final long durationMs;
        public final double totalDistancePx;
        public final double averageSpeedPxPerSec;
        public final double currentSpeedPxPerSec;
        public final double eventFrequencyHz;
        public final double movementConsistencyPct;
        public final long latencySampleCount;
        public final double avgResponseDelayMs;
        public final double minResponseDelayMs;
        public final double maxResponseDelayMs;

        public Snapshot(
                long eventCount,
                long durationMs,
                double totalDistancePx,
                double averageSpeedPxPerSec,
                double currentSpeedPxPerSec,
                double eventFrequencyHz,
                double movementConsistencyPct,
                long latencySampleCount,
                double avgResponseDelayMs,
                double minResponseDelayMs,
                double maxResponseDelayMs
        ) {
            this.eventCount = eventCount;
            this.durationMs = durationMs;
            this.totalDistancePx = totalDistancePx;
            this.averageSpeedPxPerSec = averageSpeedPxPerSec;
            this.currentSpeedPxPerSec = currentSpeedPxPerSec;
            this.eventFrequencyHz = eventFrequencyHz;
            this.movementConsistencyPct = movementConsistencyPct;
            this.latencySampleCount = latencySampleCount;
            this.avgResponseDelayMs = avgResponseDelayMs;
            this.minResponseDelayMs = minResponseDelayMs;
            this.maxResponseDelayMs = maxResponseDelayMs;
        }
    }

    private long startNanos;
    private long lastEventNanos;
    private double lastX;
    private double lastY;
    private boolean hasPointerPosition;

    private long eventCount;
    private double totalDistancePx;
    private double currentSpeedPxPerSec;

    // Welford online variance for step intervals (ms) to measure movement consistency.
    private long intervalCount;
    private double intervalMeanMs;
    private double intervalM2;

    // Application-side input processing delay stats (in ms).
    private long latencySampleCount;
    private double latencySumMs;
    private double minLatencyMs = Double.POSITIVE_INFINITY;
    private double maxLatencyMs = 0.0;

    public synchronized void reset() {
        startNanos = 0L;
        lastEventNanos = 0L;
        lastX = 0.0;
        lastY = 0.0;
        hasPointerPosition = false;
        eventCount = 0L;
        totalDistancePx = 0.0;
        currentSpeedPxPerSec = 0.0;
        intervalCount = 0L;
        intervalMeanMs = 0.0;
        intervalM2 = 0.0;
        latencySampleCount = 0L;
        latencySumMs = 0.0;
        minLatencyMs = Double.POSITIVE_INFINITY;
        maxLatencyMs = 0.0;
    }

    /**
     * Breaks pointer continuity on pointer-up/lift without discarding session totals.
     */
    public synchronized void endStroke() {
        hasPointerPosition = false;
    }

    /**
     * Records a genuine pointer/touch event.
     *
     * @param x                 pointer X coordinate
     * @param y                 pointer Y coordinate
     * @param monotonicNanos    current monotonic timestamp (System.nanoTime / elapsedRealtimeNanos)
     * @param processingDelayMs optional app processing delay >= 0, or < 0 if unavailable
     */
    public synchronized void recordSample(
            double x,
            double y,
            long monotonicNanos,
            double processingDelayMs
    ) {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            return;
        }

        if (startNanos == 0L) {
            startNanos = monotonicNanos;
        }

        eventCount++;

        if (hasPointerPosition && lastEventNanos > 0L && monotonicNanos >= lastEventNanos) {
            double dx = x - lastX;
            double dy = y - lastY;
            double dist = Math.hypot(dx, dy);
            totalDistancePx += dist;

            long dtNanos = monotonicNanos - lastEventNanos;
            if (dtNanos > 0L) {
                double dtSec = dtNanos / 1_000_000_000.0;
                currentSpeedPxPerSec = dist / dtSec;

                double dtMs = dtNanos / 1_000_000.0;
                // Ignore idle pauses > 500ms when computing active sampling cadence consistency.
                if (dtMs <= 500.0) {
                    intervalCount++;
                    double delta = dtMs - intervalMeanMs;
                    intervalMeanMs += delta / intervalCount;
                    double delta2 = dtMs - intervalMeanMs;
                    intervalM2 += delta * delta2;
                }
            }
        } else {
            currentSpeedPxPerSec = 0.0;
        }

        lastX = x;
        lastY = y;
        lastEventNanos = monotonicNanos;
        hasPointerPosition = true;

        if (Double.isFinite(processingDelayMs) && processingDelayMs >= 0.0) {
            latencySampleCount++;
            latencySumMs += processingDelayMs;
            if (processingDelayMs < minLatencyMs) {
                minLatencyMs = processingDelayMs;
            }
            if (processingDelayMs > maxLatencyMs) {
                maxLatencyMs = processingDelayMs;
            }
        }
    }

    public synchronized Snapshot getSnapshot(long currentMonotonicNanos) {
        long durationMs = 0L;
        if (startNanos > 0L && currentMonotonicNanos > startNanos) {
            durationMs = (currentMonotonicNanos - startNanos) / 1_000_000L;
        }

        double durationSec = durationMs / 1000.0;
        double avgSpeed = durationSec > 0.0 ? (totalDistancePx / durationSec) : 0.0;
        double freqHz = durationSec > 0.0 ? (eventCount / durationSec) : 0.0;

        double consistencyPct = 0.0;
        if (intervalCount >= 2L && intervalMeanMs > 0.0) {
            double variance = intervalM2 / (intervalCount - 1L);
            double stddev = Math.sqrt(Math.max(0.0, variance));
            double cv = stddev / intervalMeanMs;
            consistencyPct = Math.max(0.0, Math.min(100.0, (1.0 - Math.min(1.0, cv)) * 100.0));
        } else if (intervalCount == 1L) {
            consistencyPct = 100.0;
        }

        double avgDelay = latencySampleCount > 0L ? (latencySumMs / latencySampleCount) : 0.0;
        double minDelay = latencySampleCount > 0L ? minLatencyMs : 0.0;
        double maxDelay = latencySampleCount > 0L ? maxLatencyMs : 0.0;

        return new Snapshot(
                eventCount,
                durationMs,
                totalDistancePx,
                avgSpeed,
                currentSpeedPxPerSec,
                freqHz,
                consistencyPct,
                latencySampleCount,
                avgDelay,
                minDelay,
                maxDelay
        );
    }
}
