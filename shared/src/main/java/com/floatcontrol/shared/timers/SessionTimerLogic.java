package com.floatcontrol.shared.timers;

/**
 * Monotonic-clock session timer coordinator handling both Unlimited (no automatic timeout)
 * and Timed (deadline-derived countdown and expiration) sessions.
 */
public final class SessionTimerLogic {

    public static final String MSG_SESSION_EXPIRED = "Automation session completed — timer expired.";
    public static final String LABEL_UNLIMITED = "Unlimited Session";

    private final TimeSource timeSource;
    private long nextSessionId = 0L;

    public SessionTimerLogic(TimeSource timeSource) {
        if (timeSource == null) {
            throw new IllegalArgumentException("TimeSource must not be null");
        }
        this.timeSource = timeSource;
    }

    public synchronized SessionState startSession(SessionDuration requestedDuration) {
        SessionDuration duration = requestedDuration == null
                ? SessionDuration.unlimited()
                : requestedDuration;
        nextSessionId++;
        long now = timeSource.elapsedRealtimeMs();
        long deadline = duration.isUnlimited() ? 0L : (now + duration.getDurationMs());
        return new SessionState(
                nextSessionId,
                SessionState.Status.RUNNING,
                duration,
                now,
                deadline,
                ""
        );
    }

    public SessionState stopSession(SessionState current, boolean expired, String reason) {
        if (current == null || !current.isRunning()) {
            return current != null ? current : SessionState.idle(SessionDuration.unlimited());
        }
        SessionState.Status nextStatus = expired ? SessionState.Status.EXPIRED : SessionState.Status.STOPPED;
        String finalReason = expired
                ? MSG_SESSION_EXPIRED
                : (reason == null ? "Stopped" : reason);
        return new SessionState(
                current.sessionId,
                nextStatus,
                current.duration,
                0L,
                0L,
                finalReason
        );
    }

    public long getElapsedMs(SessionState state) {
        if (state == null || !state.isRunning() || state.startElapsedMs <= 0L) {
            return 0L;
        }
        return Math.max(0L, timeSource.elapsedRealtimeMs() - state.startElapsedMs);
    }

    public long getRemainingMs(SessionState state) {
        if (state == null || !state.isRunning() || state.isUnlimited() || state.deadlineElapsedMs <= 0L) {
            return 0L;
        }
        return Math.max(0L, state.deadlineElapsedMs - timeSource.elapsedRealtimeMs());
    }

    public boolean isDeadlineReached(SessionState state) {
        if (state == null || !state.isRunning() || state.isUnlimited() || state.deadlineElapsedMs <= 0L) {
            return false;
        }
        return timeSource.elapsedRealtimeMs() >= state.deadlineElapsedMs;
    }

    public String formatRemaining(SessionState state) {
        if (state == null || !state.isRunning()) {
            return AutomationTimerCalculator.formatRunningTime(0L);
        }
        if (state.isUnlimited()) {
            return LABEL_UNLIMITED;
        }
        return AutomationTimerCalculator.formatRunningTime(getRemainingMs(state));
    }
}
