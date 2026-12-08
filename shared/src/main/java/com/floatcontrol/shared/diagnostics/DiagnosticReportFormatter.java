package com.floatcontrol.shared.diagnostics;

import com.floatcontrol.shared.timers.AutomationTimerCalculator;

import java.util.Locale;

/**
 * Formats local-only FloatControl input and frame-performance diagnostic reports.
 */
public final class DiagnosticReportFormatter {

    private DiagnosticReportFormatter() {
    }

    public static String formatReport(
            String platformName,
            InputDiagnosticsTracker.Snapshot input,
            FramePerformanceTracker.Snapshot frame,
            String limitationNote
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("FloatControl Local Diagnostics Report\n");
        sb.append("=====================================\n");
        sb.append("Platform: ").append(platformName == null ? "Unknown" : platformName).append('\n');

        if (input != null) {
            sb.append("\n[Input & Movement Diagnostics]\n");
            sb.append("Test Duration: ")
                    .append(AutomationTimerCalculator.formatRunningTime(input.durationMs))
                    .append(" (").append(input.durationMs).append(" ms)\n");
            sb.append("Input Events: ").append(input.eventCount).append('\n');
            sb.append(String.format(Locale.US, "Total Distance: %.1f px\n", input.totalDistancePx));
            sb.append(String.format(Locale.US, "Average Speed: %.1f px/s\n", input.averageSpeedPxPerSec));
            sb.append(String.format(Locale.US, "Last Speed: %.1f px/s\n", input.currentSpeedPxPerSec));
            sb.append(String.format(Locale.US, "Event Frequency: %.1f Hz\n", input.eventFrequencyHz));
            sb.append(String.format(Locale.US, "Movement Consistency: %.1f%%\n", input.movementConsistencyPct));
            sb.append("Software Response Delay Samples: ").append(input.latencySampleCount).append('\n');
            sb.append(String.format(
                    Locale.US,
                    "App Processing Delay (min/avg/max): %.2f / %.2f / %.2f ms\n",
                    input.minResponseDelayMs,
                    input.avgResponseDelayMs,
                    input.maxResponseDelayMs
            ));
            sb.append("Note: Response delay measures OS-to-application event dispatch, not total hardware-to-photon latency.\n");
        }

        if (frame != null) {
            sb.append("\n[Frame Timing & FPS Diagnostics]\n");
            sb.append("Measurement Source: ").append(frame.sourceName).append('\n');
            sb.append("Measured Frames: ").append(frame.frameCount).append('\n');
            sb.append(String.format(
                    Locale.US,
                    "FPS (current/avg/min): %.1f / %.1f / %.1f\n",
                    frame.currentFps,
                    frame.averageFps,
                    frame.minFps
            ));
            sb.append(String.format(
                    Locale.US,
                    "Frame Time (last/avg/min/max): %.2f / %.2f / %.2f / %.2f ms\n",
                    frame.lastFrameTimeMs,
                    frame.avgFrameTimeMs,
                    frame.minFrameTimeMs,
                    frame.maxFrameTimeMs
            ));
            sb.append(String.format(Locale.US, "Frame-Time Consistency: %.1f%%\n", frame.consistencyPct));
        }

        if (limitationNote != null && !limitationNote.isEmpty()) {
            sb.append("\n[Platform Limitations]\n");
            sb.append(limitationNote).append('\n');
        }
        return sb.toString();
    }
}
