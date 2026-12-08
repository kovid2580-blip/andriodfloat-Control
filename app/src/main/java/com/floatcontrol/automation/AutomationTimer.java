package com.floatcontrol.automation;

import com.floatcontrol.shared.timers.AutomationTimerCalculator;

/**
 * Android-facing timer snapshot and formatting facade backed by shared AutomationTimerCalculator.
 */
public final class AutomationTimer {

    public static final String STATE_EXECUTING = AutomationTimerCalculator.STATE_EXECUTING;
    public static final String STATE_STOPPED = AutomationTimerCalculator.STATE_STOPPED;

    public interface TimeSource {
        long elapsedRealtime();
    }

    public static final class StatusSnapshot {
        public final boolean running;
        public final int activeMode;
        public final boolean executing;
        public final long elapsedMs;
        public final long nextActionRemainingMs;

        public StatusSnapshot(
                boolean running,
                int activeMode,
                boolean executing,
                long elapsedMs,
                long nextActionRemainingMs
        ) {
            this.running = running;
            this.activeMode = activeMode;
            this.executing = executing;
            this.elapsedMs = Math.max(0L, elapsedMs);
            this.nextActionRemainingMs = Math.max(0L, nextActionRemainingMs);
        }

        public String getFormattedRunningTime() {
            return AutomationTimerCalculator.formatRunningTime(elapsedMs);
        }

        public String getFormattedNextAction() {
            if (!running) {
                return STATE_STOPPED;
            }
            if (executing) {
                return STATE_EXECUTING;
            }
            return AutomationTimerCalculator.formatCountdownSeconds(nextActionRemainingMs);
        }
    }

    private AutomationTimer() {
    }

    public static String formatRunningTime(long elapsedMs) {
        return AutomationTimerCalculator.formatRunningTime(elapsedMs);
    }

    public static String formatCountdownSeconds(long remainingMs) {
        return AutomationTimerCalculator.formatCountdownSeconds(remainingMs);
    }

    public static long computeRemainingMs(
            boolean running,
            boolean executing,
            long deadlineElapsedMs,
            long nowElapsedMs
    ) {
        return AutomationTimerCalculator.computeRemainingMs(
                running,
                executing,
                deadlineElapsedMs,
                nowElapsedMs
        );
    }

    public static String formatNextAction(
            boolean running,
            boolean executing,
            long deadlineElapsedMs,
            long nowElapsedMs
    ) {
        return AutomationTimerCalculator.formatNextAction(
                running,
                executing,
                deadlineElapsedMs,
                nowElapsedMs
        );
    }
}
