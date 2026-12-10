package com.floatcontrol.desktop.automation;

import com.floatcontrol.desktop.windows.MouseAdapter;
import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.movement.MovementBounds;
import com.floatcontrol.shared.timers.AutomationTimerCalculator;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.shared.timers.SessionTimerLogic;
import com.floatcontrol.shared.timers.TimeSource;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Windows Gamer Mode automation engine executing non-blocking Move &amp; Jump cycles
 * (500ms Move swipe -&gt; 150ms delay -&gt; 50ms Jump click every 60,000ms),
 * powered by shared monotonic timers (Unlimited default or optional timed duration).
 */
public final class DesktopAutomationService {

    public static final long CYCLE_INTERVAL_MS = 60_000L;
    public static final int MOVE_SWIPE_OFFSET_Y = 150;
    public static final long MOVE_DURATION_MS = 500L;
    public static final long JUMP_DELAY_MS = 150L;
    public static final long JUMP_DURATION_MS = 50L;

    public interface Listener {
        void onAutomationUpdated(AutomationTimerCalculator.StatusSnapshot snapshot, String reason);
    }

    public interface BoundsProvider {
        MovementBounds resolveBounds(boolean multiMonitor, float marginPx);
    }

    private final MouseAdapter mouseAdapter;
    private final BoundsProvider boundsProvider;
    private final TimeSource timeSource;
    private final SessionTimerLogic sessionTimerLogic;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private ScheduledExecutorService executor;
    private ScheduledFuture<?> cycleFuture;
    private ScheduledFuture<?> jumpFuture;
    private ScheduledFuture<?> expirationFuture;

    private boolean running;
    private boolean paused;
    private boolean executingStep;
    private long sessionId;
    private SessionState sessionState = SessionState.idle(SessionDuration.unlimited());
    private long sessionElapsedOffsetMs;
    private long resumedDeadlineElapsedMs;
    private long pausedAccumulatedElapsedMs;
    private boolean pausedUnlimitedSession = true;
    private long pausedRemainingSessionMs;
    private long nextActionDeadlineElapsedMs;

    private int moveX = 400;
    private int moveY = 650;
    private int jumpX = 1100;
    private int jumpY = 650;

    public DesktopAutomationService(
            MouseAdapter mouseAdapter,
            BoundsProvider boundsProvider
    ) {
        this(mouseAdapter, boundsProvider, () -> System.nanoTime() / 1_000_000L);
    }

    public DesktopAutomationService(
            MouseAdapter mouseAdapter,
            BoundsProvider boundsProvider,
            TimeSource timeSource
    ) {
        if (mouseAdapter == null || boundsProvider == null || timeSource == null) {
            throw new IllegalArgumentException("DesktopAutomationService dependencies must not be null");
        }
        this.mouseAdapter = mouseAdapter;
        this.boundsProvider = boundsProvider;
        this.timeSource = timeSource;
        this.sessionTimerLogic = new SessionTimerLogic(timeSource);
    }

    public void addListener(Listener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized boolean isPaused() {
        return paused && !running;
    }

    public synchronized AutomationTimerCalculator.StatusSnapshot getStatusSnapshot() {
        if (running && isCurrentDeadlineReached()) {
            expireSessionInternal(sessionState.sessionId);
        }
        if (isPaused()) {
            return new AutomationTimerCalculator.StatusSnapshot(
                    false,
                    true,
                    FloatControlConfig.MODE_GAMER,
                    false,
                    pausedAccumulatedElapsedMs,
                    0L,
                    pausedUnlimitedSession,
                    pausedRemainingSessionMs,
                    SessionState.Status.RUNNING
            );
        }
        if (!running) {
            return new AutomationTimerCalculator.StatusSnapshot(
                    false,
                    false,
                    0,
                    false,
                    0L,
                    0L,
                    sessionState.isUnlimited(),
                    0L,
                    sessionState.status
            );
        }
        long now = timeSource.elapsedRealtimeMs();
        long elapsed = sessionElapsedOffsetMs + sessionTimerLogic.getElapsedMs(sessionState);
        long remaining = AutomationTimerCalculator.computeRemainingMs(
                true,
                executingStep,
                nextActionDeadlineElapsedMs,
                now
        );
        long sessionRemaining = getCurrentRemainingMs();
        return new AutomationTimerCalculator.StatusSnapshot(
                true,
                false,
                FloatControlConfig.MODE_GAMER,
                executingStep,
                elapsed,
                remaining,
                sessionState.isUnlimited(),
                sessionRemaining,
                sessionState.status
        );
    }

    public synchronized boolean startGamerAutomation(
            int moveX,
            int moveY,
            int jumpX,
            int jumpY,
            SessionDuration sessionDuration
    ) {
        stopInternal("Restarting", false, false);
        clearPausedState();

        MovementBounds bounds = boundsProvider.resolveBounds(true, 0f);
        this.moveX = Math.round(bounds.clampX(moveX));
        this.moveY = Math.round(bounds.clampY(moveY));
        this.jumpX = Math.round(bounds.clampX(jumpX));
        this.jumpY = Math.round(bounds.clampY(jumpY));

        SessionDuration safeDuration = sessionDuration == null ? SessionDuration.unlimited() : sessionDuration;
        sessionState = sessionTimerLogic.startSession(safeDuration);
        sessionId++;
        final long activeSessionId = sessionId;
        final long activeTimerSessionId = sessionState.sessionId;
        running = true;
        executingStep = true;
        nextActionDeadlineElapsedMs = 0L;

        ensureExecutor();
        scheduleExpirationIfTimed(safeDuration, activeTimerSessionId);
        cycleFuture = executor.schedule(() -> runCycle(activeSessionId), 0L, TimeUnit.MILLISECONDS);
        notifyListeners("Gamer automation active");
        return true;
    }

    public void triggerMoveOnce(int x, int y) {
        MovementBounds bounds = boundsProvider.resolveBounds(true, 0f);
        int sx = Math.round(bounds.clampX(x));
        int sy = Math.round(bounds.clampY(y));
        int ey = Math.round(bounds.clampY(sy - MOVE_SWIPE_OFFSET_Y));
        mouseAdapter.swipeDrag(sx, sy, sx, ey, MOVE_DURATION_MS);
    }

    public void triggerJumpOnce(int x, int y) {
        MovementBounds bounds = boundsProvider.resolveBounds(true, 0f);
        int jx = Math.round(bounds.clampX(x));
        int jy = Math.round(bounds.clampY(y));
        mouseAdapter.leftClick(jx, jy);
    }

    public synchronized boolean pause(String reason) {
        if (!running) {
            return false;
        }
        AutomationTimerCalculator.StatusSnapshot snap = getStatusSnapshot();
        pausedAccumulatedElapsedMs = snap.elapsedMs;
        pausedUnlimitedSession = snap.unlimitedSession;
        pausedRemainingSessionMs = snap.sessionRemainingMs;

        stopInternal(reason == null || reason.isEmpty() ? "Paused" : reason, false, false);
        paused = true;
        notifyListeners(reason == null || reason.isEmpty() ? "Paused" : reason);
        return true;
    }

    public synchronized boolean resume() {
        if (!isPaused()) {
            return false;
        }
        long elapsedOffset = pausedAccumulatedElapsedMs;
        boolean unlimited = pausedUnlimitedSession;
        long remaining = pausedRemainingSessionMs;
        clearPausedState();

        sessionElapsedOffsetMs = elapsedOffset;
        resumedDeadlineElapsedMs = (!unlimited && remaining > 0L)
                ? (timeSource.elapsedRealtimeMs() + remaining)
                : 0L;
        SessionDuration seed = unlimited
                ? SessionDuration.unlimited()
                : SessionDuration.ofPreset(SessionDuration.Preset.MINUTES_15);
        sessionState = sessionTimerLogic.startSession(seed);
        sessionId++;
        final long activeSessionId = sessionId;
        final long activeTimerSessionId = sessionState.sessionId;
        running = true;
        executingStep = true;
        nextActionDeadlineElapsedMs = 0L;
        ensureExecutor();

        if (!unlimited && remaining > 0L) {
            expirationFuture = executor.schedule(
                    () -> expireSessionInternal(activeTimerSessionId),
                    remaining,
                    TimeUnit.MILLISECONDS
            );
        }
        cycleFuture = executor.schedule(() -> runCycle(activeSessionId), 0L, TimeUnit.MILLISECONDS);
        notifyListeners("Gamer automation resumed");
        return true;
    }

    public synchronized void stop(String reason) {
        if (!running && !paused && cycleFuture == null && expirationFuture == null) {
            return;
        }
        clearPausedState();
        stopInternal(reason == null || reason.isEmpty() ? "Stopped" : reason, true, false);
    }

    public synchronized void emergencyStop(String reason) {
        clearPausedState();
        stopInternal(reason == null || reason.isEmpty() ? "Emergency stop" : reason, true, false);
    }

    public synchronized void shutdown() {
        clearPausedState();
        stopInternal("Shutdown", false, false);
    }

    private void runCycle(long expectedSessionId) {
        int sx;
        int sy;
        int ey;
        synchronized (this) {
            if (!running || expectedSessionId != sessionId) {
                return;
            }
            if (isCurrentDeadlineReached()) {
                expireSessionInternal(sessionState.sessionId);
                return;
            }
            executingStep = true;
            nextActionDeadlineElapsedMs = 0L;
            MovementBounds bounds = boundsProvider.resolveBounds(true, 0f);
            sx = Math.round(bounds.clampX(moveX));
            sy = Math.round(bounds.clampY(moveY));
            ey = Math.round(bounds.clampY(sy - MOVE_SWIPE_OFFSET_Y));
        }

        try {
            mouseAdapter.swipeDrag(sx, sy, sx, ey, MOVE_DURATION_MS);
        } catch (RuntimeException e) {
            emergencyStop("Move action failed: " + e.getMessage());
            return;
        }

        synchronized (this) {
            if (!running || expectedSessionId != sessionId || executor == null || executor.isShutdown()) {
                return;
            }
            jumpFuture = executor.schedule(() -> runJump(expectedSessionId), JUMP_DELAY_MS, TimeUnit.MILLISECONDS);
        }
    }

    private void runJump(long expectedSessionId) {
        int jx;
        int jy;
        synchronized (this) {
            if (!running || expectedSessionId != sessionId) {
                return;
            }
            if (isCurrentDeadlineReached()) {
                expireSessionInternal(sessionState.sessionId);
                return;
            }
            MovementBounds bounds = boundsProvider.resolveBounds(true, 0f);
            jx = Math.round(bounds.clampX(jumpX));
            jy = Math.round(bounds.clampY(jumpY));
        }

        try {
            mouseAdapter.leftClick(jx, jy);
        } catch (RuntimeException e) {
            emergencyStop("Jump action failed: " + e.getMessage());
            return;
        }

        synchronized (this) {
            if (!running || expectedSessionId != sessionId || executor == null || executor.isShutdown()) {
                return;
            }
            executingStep = false;
            nextActionDeadlineElapsedMs = timeSource.elapsedRealtimeMs() + CYCLE_INTERVAL_MS;
            cycleFuture = executor.schedule(() -> runCycle(expectedSessionId), CYCLE_INTERVAL_MS, TimeUnit.MILLISECONDS);
        }
    }

    private void scheduleExpirationIfTimed(SessionDuration duration, long activeTimerSessionId) {
        if (duration.isUnlimited()) {
            return;
        }
        expirationFuture = executor.schedule(
                () -> expireSessionInternal(activeTimerSessionId),
                duration.getDurationMs(),
                TimeUnit.MILLISECONDS
        );
    }

    private synchronized void expireSessionInternal(long expectedTimerSessionId) {
        if (!running
                || !sessionState.isRunning()
                || sessionState.sessionId != expectedTimerSessionId
                || sessionState.isUnlimited()) {
            return;
        }
        clearPausedState();
        stopInternal(SessionTimerLogic.MSG_SESSION_EXPIRED, true, true);
    }

    private void ensureExecutor() {
        if (executor == null || executor.isShutdown()) {
            executor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "FloatControl-GamerMotion");
                t.setDaemon(true);
                return t;
            });
        }
    }

    private void clearPausedState() {
        paused = false;
        pausedAccumulatedElapsedMs = 0L;
        pausedRemainingSessionMs = 0L;
        sessionElapsedOffsetMs = 0L;
        resumedDeadlineElapsedMs = 0L;
    }

    private boolean isCurrentDeadlineReached() {
        if (sessionState.isUnlimited()) {
            return false;
        }
        if (resumedDeadlineElapsedMs > 0L) {
            return timeSource.elapsedRealtimeMs() >= resumedDeadlineElapsedMs;
        }
        return sessionTimerLogic.isDeadlineReached(sessionState);
    }

    private long getCurrentRemainingMs() {
        if (sessionState.isUnlimited()) {
            return 0L;
        }
        if (resumedDeadlineElapsedMs > 0L) {
            return Math.max(0L, resumedDeadlineElapsedMs - timeSource.elapsedRealtimeMs());
        }
        return sessionTimerLogic.getRemainingMs(sessionState);
    }

    private synchronized void stopInternal(String reason, boolean notify, boolean expired) {
        boolean wasRunning = running;
        sessionId++;
        running = false;
        executingStep = false;
        nextActionDeadlineElapsedMs = 0L;
        if (sessionState.isRunning()) {
            sessionState = sessionTimerLogic.stopSession(sessionState, expired, reason);
        }
        if (expirationFuture != null) {
            expirationFuture.cancel(false);
            expirationFuture = null;
        }
        if (jumpFuture != null) {
            jumpFuture.cancel(true);
            jumpFuture = null;
        }
        if (cycleFuture != null) {
            cycleFuture.cancel(true);
            cycleFuture = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        if (notify && wasRunning) {
            notifyListeners(reason);
        }
    }

    private void notifyListeners(String reason) {
        AutomationTimerCalculator.StatusSnapshot snap = getStatusSnapshot();
        for (Listener listener : listeners) {
            listener.onAutomationUpdated(snap, reason);
        }
    }
}
