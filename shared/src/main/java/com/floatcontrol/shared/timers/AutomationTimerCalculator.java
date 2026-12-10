package com.floatcontrol.shared.timers;

import java.util.Locale;

/**
 * Pure-Java monotonic timer snapshot and formatting helpers driven by elapsed time
 * and the actual scheduled execution deadlines.
 */
public final class AutomationTimerCalculator {

    public static final String STATE_EXECUTING = "EXECUTING";
    public static final String STATE_PAUSED = "PAUSED";
    public static final String STATE_STOPPED = "STOPPED";

    public static final class StatusSnapshot {
        public final boolean running;
        public final boolean paused;
        public final int activeMode;
        public final boolean executing;
        public final long elapsedMs;
        public final long nextActionRemainingMs;
        public final boolean unlimitedSession;
        public final long sessionRemainingMs;
        public final SessionState.Status sessionStatus;

        public StatusSnapshot(
                boolean running,
                int activeMode,
                boolean executing,
                long elapsedMs,
                long nextActionRemainingMs
        ) {
            this(
                    running,
                    activeMode,
                    executing,
                    elapsedMs,
                    nextActionRemainingMs,
                    true,
                    0L,
                    running ? SessionState.Status.RUNNING : SessionState.Status.IDLE
            );
        }

        public StatusSnapshot(
                boolean running,
                int activeMode,
                boolean executing,
                long elapsedMs,
                long nextActionRemainingMs,
                boolean unlimitedSession,
                long sessionRemainingMs,
                SessionState.Status sessionStatus
        ) {
            this(
                    running,
                    false,
                    activeMode,
                    executing,
                    elapsedMs,
                    nextActionRemainingMs,
                    unlimitedSession,
                    sessionRemainingMs,
                    sessionStatus
            );
        }

        public StatusSnapshot(
                boolean running,
                boolean paused,
                int activeMode,
                boolean executing,
                long elapsedMs,
                long nextActionRemainingMs,
                boolean unlimitedSession,
                long sessionRemainingMs,
                SessionState.Status sessionStatus
        ) {
            this.running = running;
            this.paused = paused;
            this.activeMode = activeMode;
            this.executing = executing;
            this.elapsedMs = Math.max(0L, elapsedMs);
            this.nextActionRemainingMs = Math.max(0L, nextActionRemainingMs);
            this.unlimitedSession = unlimitedSession;
            this.sessionRemainingMs = Math.max(0L, sessionRemainingMs);
            this.sessionStatus = sessionStatus == null
                    ? (running ? SessionState.Status.RUNNING : SessionState.Status.IDLE)
                    : sessionStatus;
        }

        public String getFormattedRunningTime() {
            return formatRunningTime(elapsedMs);
        }

        public String getFormattedNextAction() {
            if (paused) {
                return STATE_PAUSED;
            }
            if (!running) {
                return STATE_STOPPED;
            }
            if (executing) {
                return STATE_EXECUTING;
            }
            return formatCountdownSeconds(nextActionRemainingMs);
        }

        public String getFormattedSessionRemaining() {
            if (!running && !paused) {
                return unlimitedSession ? SessionTimerLogic.LABEL_UNLIMITED : "00:00:00";
            }
            if (unlimitedSession) {
                return SessionTimerLogic.LABEL_UNLIMITED;
            }
            return formatRunningTime(sessionRemainingMs);
        }
    }

    private AutomationTimerCalculator() {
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

    public static long computeRemainingMs(
            boolean running,
            boolean executing,
            long deadlineElapsedMs,
            long nowElapsedMs
    ) {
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
