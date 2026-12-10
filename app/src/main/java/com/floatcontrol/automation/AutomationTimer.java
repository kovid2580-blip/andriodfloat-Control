package com.floatcontrol.automation;

import com.floatcontrol.shared.timers.AutomationTimerCalculator;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.shared.timers.SessionTimerLogic;

/**
 * Android-facing timer snapshot and formatting facade backed by shared AutomationTimerCalculator.
 */
public final class AutomationTimer {

    public static final String STATE_EXECUTING = AutomationTimerCalculator.STATE_EXECUTING;
    public static final String STATE_PAUSED = AutomationTimerCalculator.STATE_PAUSED;
    public static final String STATE_STOPPED = AutomationTimerCalculator.STATE_STOPPED;

    public interface TimeSource {
        long elapsedRealtime();
    }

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
            return AutomationTimerCalculator.formatRunningTime(elapsedMs);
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
            return AutomationTimerCalculator.formatCountdownSeconds(nextActionRemainingMs);
        }

        public String getFormattedSessionRemaining() {
            if (!running && !paused) {
                return unlimitedSession ? SessionTimerLogic.LABEL_UNLIMITED : "00:00:00";
            }
            if (unlimitedSession) {
                return SessionTimerLogic.LABEL_UNLIMITED;
            }
            return AutomationTimerCalculator.formatRunningTime(sessionRemainingMs);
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
