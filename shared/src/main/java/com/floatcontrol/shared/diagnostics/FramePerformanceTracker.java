package com.floatcontrol.shared.diagnostics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Tracks genuine UI/diagnostic render frame-times and FPS from actual monotonic frame
 * callbacks (Choreographer on Android, Swing paint/tick on Windows).
 * Does not fabricate external game GPU FPS.
 */
public final class FramePerformanceTracker {

    public static final int MAX_HISTORY_SIZE = 60;

    public static final class Snapshot {
        public final String sourceName;
        public final long frameCount;
        public final double currentFps;
        public final double averageFps;
        public final double minFps;
        public final double lastFrameTimeMs;
        public final double avgFrameTimeMs;
        public final double minFrameTimeMs;
        public final double maxFrameTimeMs;
        public final double consistencyPct;
        public final List<Double> recentFrameTimesMs;

        public Snapshot(
                String sourceName,
                long frameCount,
                double currentFps,
                double averageFps,
                double minFps,
                double lastFrameTimeMs,
                double avgFrameTimeMs,
                double minFrameTimeMs,
                double maxFrameTimeMs,
                double consistencyPct,
                List<Double> recentFrameTimesMs
        ) {
            this.sourceName = sourceName;
            this.frameCount = frameCount;
            this.currentFps = currentFps;
            this.averageFps = averageFps;
            this.minFps = minFps;
            this.lastFrameTimeMs = lastFrameTimeMs;
            this.avgFrameTimeMs = avgFrameTimeMs;
            this.minFrameTimeMs = minFrameTimeMs;
            this.maxFrameTimeMs = maxFrameTimeMs;
            this.consistencyPct = consistencyPct;
            this.recentFrameTimesMs = recentFrameTimesMs;
        }
    }

    private final String sourceName;
    private long lastFrameNanos;
    private long frameCount;
    private double totalFrameTimeMs;
    private double lastFrameTimeMs;
    private double minFrameTimeMs = Double.POSITIVE_INFINITY;
    private double maxFrameTimeMs = 0.0;
    private double currentFps;
    private double minFps = Double.POSITIVE_INFINITY;
    private double meanFrameTimeMs;
    private double frameTimeM2;
    private final List<Double> history = new ArrayList<>();

    public FramePerformanceTracker(String sourceName) {
        this.sourceName = sourceName == null ? "App Render Loop" : sourceName;
    }

    public synchronized void reset() {
        lastFrameNanos = 0L;
        frameCount = 0L;
        totalFrameTimeMs = 0.0;
        lastFrameTimeMs = 0.0;
        minFrameTimeMs = Double.POSITIVE_INFINITY;
        maxFrameTimeMs = 0.0;
        currentFps = 0.0;
        minFps = Double.POSITIVE_INFINITY;
        meanFrameTimeMs = 0.0;
        frameTimeM2 = 0.0;
        history.clear();
    }

    public synchronized void recordFrameNanos(long frameTimestampNanos) {
        if (lastFrameNanos == 0L || frameTimestampNanos <= lastFrameNanos) {
            lastFrameNanos = frameTimestampNanos;
            return;
        }

        double dtMs = (frameTimestampNanos - lastFrameNanos) / 1_000_000.0;
        lastFrameNanos = frameTimestampNanos;

        // Ignore extreme pause gaps (> 2s) when window was paused/hidden.
        if (dtMs <= 0.0 || dtMs > 2000.0) {
            return;
        }

        frameCount++;
        lastFrameTimeMs = dtMs;
        totalFrameTimeMs += dtMs;
        if (dtMs < minFrameTimeMs) {
            minFrameTimeMs = dtMs;
        }
        if (dtMs > maxFrameTimeMs) {
            maxFrameTimeMs = dtMs;
        }

        currentFps = 1000.0 / dtMs;
        if (currentFps < minFps) {
            minFps = currentFps;
        }

        double delta = dtMs - meanFrameTimeMs;
        meanFrameTimeMs += delta / frameCount;
        double delta2 = dtMs - meanFrameTimeMs;
        frameTimeM2 += delta * delta2;

        if (history.size() >= MAX_HISTORY_SIZE) {
            history.remove(0);
        }
        history.add(dtMs);
    }

    public synchronized Snapshot getSnapshot() {
        double avgFrameMs = frameCount > 0L ? (totalFrameTimeMs / frameCount) : 0.0;
        double avgFps = avgFrameMs > 0.0 ? (1000.0 / avgFrameMs) : 0.0;
        double safeMinFps = frameCount > 0L ? minFps : 0.0;
        double safeMinFrame = frameCount > 0L ? minFrameTimeMs : 0.0;

        double consistency = 0.0;
        if (frameCount >= 2L && meanFrameTimeMs > 0.0) {
            double variance = frameTimeM2 / (frameCount - 1L);
            double stddev = Math.sqrt(Math.max(0.0, variance));
            double cv = stddev / meanFrameTimeMs;
            consistency = Math.max(0.0, Math.min(100.0, (1.0 - Math.min(1.0, cv)) * 100.0));
        } else if (frameCount == 1L) {
            consistency = 100.0;
        }

        return new Snapshot(
                sourceName,
                frameCount,
                currentFps,
                avgFps,
                safeMinFps,
                lastFrameTimeMs,
                avgFrameMs,
                safeMinFrame,
                maxFrameTimeMs,
                consistency,
                Collections.unmodifiableList(new ArrayList<>(history))
        );
    }
}
