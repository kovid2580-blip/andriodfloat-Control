package com.floatcontrol.automation;

import java.util.Locale;

/**
 * Pure-Java monotonic timer snapshot and formatting helpers driven by SystemClock.elapsedRealtime()
 * and the actual scheduled execution deadlines in GamerController and KeepAwakeController.
 */
public final class AutomationTimer {

    public static final String STATE_EXECUTING = "EXECUTING";
    public static final String STATE_STOPPED = "STOPPED";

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
            return formatRunningTime(elapsedMs);
        }

        public String getFormattedNextAction() {
            if (!running) {
                return STATE_STOPPED;
            }
            if (executing) {
                return STATE_EXECUTING;
            }
            return formatCountdownSeconds(nextActionRemainingMs);
        }
    }

    private AutomationTimer() {
    }

    public static String formatRunningTime(long elapsedMs) {
        long totalSeconds = Math.max(0L, elapsedMs / 1000L);
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    public static String formatCountdownSeconds(long remainingMs) {
        long clamped = Math.max(0L, remainingMs);
        long seconds = (clamped + 999L) / 1000L;
        return seconds + "s";
    }

    public static long computeRemainingMs(boolean running, boolean executing, long deadlineElapsedMs, long nowElapsedMs) {
        if (!running || executing || deadlineElapsedMs <= 0L) {
            return 0L;
        }
        return Math.max(0L, deadlineElapsedMs - nowElapsedMs);
    }

    public static String formatNextAction(
            boolean running,
            boolean executing,
            long deadlineElapsedMs,
            long nowElapsedMs
    ) {
        if (!running) {
            return STATE_STOPPED;
        }
        if (executing || deadlineElapsedMs <= 0L) {
            return STATE_EXECUTING;
        }
        return formatCountdownSeconds(computeRemainingMs(true, false, deadlineElapsedMs, nowElapsedMs));
    }
}
