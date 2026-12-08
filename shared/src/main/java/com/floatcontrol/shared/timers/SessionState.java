package com.floatcontrol.shared.timers;

/**
 * Immutable snapshot of an automation session's monotonic timing state.
 */
public final class SessionState {

    public enum Status {
        IDLE,
        RUNNING,
        STOPPED,
        EXPIRED
    }

    public final long sessionId;
    public final Status status;
    public final SessionDuration duration;
    public final long startElapsedMs;
    public final long deadlineElapsedMs;
    public final String reason;

    public SessionState(
            long sessionId,
            Status status,
            SessionDuration duration,
            long startElapsedMs,
            long deadlineElapsedMs,
            String reason
    ) {
        this.sessionId = sessionId;
        this.status = status == null ? Status.IDLE : status;
        this.duration = duration == null ? SessionDuration.unlimited() : duration;
        this.startElapsedMs = Math.max(0L, startElapsedMs);
        this.deadlineElapsedMs = this.duration.isUnlimited() ? 0L : Math.max(0L, deadlineElapsedMs);
        this.reason = reason == null ? "" : reason;
    }

    public static SessionState idle(SessionDuration duration) {
        return new SessionState(0L, Status.IDLE, duration, 0L, 0L, "");
    }

    public boolean isRunning() {
        return status == Status.RUNNING;
    }

    public boolean isUnlimited() {
        return duration.isUnlimited();
    }

    public boolean isExpired() {
        return status == Status.EXPIRED;
    }
}
