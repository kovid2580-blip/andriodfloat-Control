package com.floatcontrol.desktop.automation;

import com.floatcontrol.desktop.windows.MouseAdapter;
import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.movement.MovementBounds;
import com.floatcontrol.shared.movement.RandomBounceEngine;
import com.floatcontrol.shared.timers.AutomationTimerCalculator;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.shared.timers.SessionTimerLogic;
import com.floatcontrol.shared.timers.TimeSource;

import java.security.SecureRandom;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Windows desktop automation engine powered by shared RandomBounceEngine,
 * AutomationTimerCalculator, and SessionTimerLogic (Unlimited default or optional timed duration).
 * Runs a single scheduled thread ONLY while active; cancels all callbacks immediately on
 * Stop, Emergency Stop, or Timer Expiration.
 */
public final class DesktopAutomationService {

    public static final long BOUNCE_TICK_NORMAL_MS = 16L;
    public static final long BOUNCE_TICK_LOW_DISTRACTION_MS = 33L;
    public static final long KEEP_AWAKE_INTERVAL_MS = 30_000L;

    public interface Listener {
        void onAutomationUpdated(AutomationTimerCalculator.StatusSnapshot snapshot, String reason);
    }

    public interface BoundsProvider {
        MovementBounds resolveBounds(boolean multiMonitor, float marginPx);
    }

    private final MouseAdapter mouseAdapter;
    private final BoundsProvider boundsProvider;
    private final TimeSource timeSource;
    private final RandomBounceEngine bounceEngine;
    private final SessionTimerLogic sessionTimerLogic;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private ScheduledExecutorService executor;
    private ScheduledFuture<?> activeFuture;
    private ScheduledFuture<?> expirationFuture;

    private boolean running;
    private int activeMode;
    private boolean executingStep;
    private long sessionId;
    private SessionState sessionState = SessionState.idle(SessionDuration.unlimited());
    private long lastTickElapsedMs;
    private long nextActionDeadlineElapsedMs;
    private boolean multiMonitorEnabled = true;
    private float marginPx = RandomBounceEngine.DEFAULT_MARGIN_PX;
    private boolean lowDistractionMode;
    private boolean keepAwakeToggle;

    public DesktopAutomationService(
            MouseAdapter mouseAdapter,
            BoundsProvider boundsProvider
    ) {
        this(mouseAdapter, boundsProvider, () -> System.nanoTime() / 1_000_000L, new SecureRandom());
    }

    public DesktopAutomationService(
            MouseAdapter mouseAdapter,
            BoundsProvider boundsProvider,
            TimeSource timeSource,
            Random random
    ) {
        if (mouseAdapter == null || boundsProvider == null || timeSource == null || random == null) {
            throw new IllegalArgumentException("DesktopAutomationService dependencies must not be null");
        }
        this.mouseAdapter = mouseAdapter;
        this.boundsProvider = boundsProvider;
        this.timeSource = timeSource;
        this.bounceEngine = new RandomBounceEngine(random);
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

    public synchronized AutomationTimerCalculator.StatusSnapshot getStatusSnapshot() {
        if (running && sessionTimerLogic.isDeadlineReached(sessionState)) {
            expireSessionInternal(sessionState.sessionId);
        }
        if (!running) {
            return new AutomationTimerCalculator.StatusSnapshot(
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
        long elapsed = sessionTimerLogic.getElapsedMs(sessionState);
        long remaining = AutomationTimerCalculator.computeRemainingMs(
                true,
                executingStep,
                nextActionDeadlineElapsedMs,
                now
        );
        long sessionRemaining = sessionTimerLogic.getRemainingMs(sessionState);
        return new AutomationTimerCalculator.StatusSnapshot(
                true,
                activeMode,
                executingStep,
                elapsed,
                remaining,
                sessionState.isUnlimited(),
                sessionRemaining,
                sessionState.status
        );
    }

    public synchronized float getCurrentX() {
        return bounceEngine.getX();
    }

    public synchronized float getCurrentY() {
        return bounceEngine.getY();
    }

    public synchronized boolean startRandomBounce(
            float speedPxPerSec,
            float randomnessIntensity,
            float marginPx,
            boolean multiMonitor,
            boolean lowDistraction,
            boolean useCustomStart,
            float startX,
            float startY
    ) {
        return startRandomBounce(
                speedPxPerSec,
                randomnessIntensity,
                marginPx,
                multiMonitor,
                lowDistraction,
                useCustomStart,
                startX,
                startY,
                SessionDuration.unlimited()
        );
    }

    public synchronized boolean startRandomBounce(
            float speedPxPerSec,
            float randomnessIntensity,
            float marginPx,
            boolean multiMonitor,
            boolean lowDistraction,
            boolean useCustomStart,
            float startX,
            float startY,
            SessionDuration sessionDuration
    ) {
        stopInternal("Restarting", false, false);

        this.multiMonitorEnabled = multiMonitor;
        this.marginPx = marginPx;
        this.lowDistractionMode = lowDistraction;

        MovementBounds bounds = boundsProvider.resolveBounds(multiMonitor, marginPx);
        if (useCustomStart) {
            bounceEngine.startWithState(bounds, startX, startY, 1f, 0.85f, speedPxPerSec, randomnessIntensity);
        } else {
            bounceEngine.start(bounds, speedPxPerSec, randomnessIntensity);
        }

        SessionDuration safeDuration = sessionDuration == null ? SessionDuration.unlimited() : sessionDuration;
        sessionState = sessionTimerLogic.startSession(safeDuration);
        long now = sessionState.startElapsedMs;
        sessionId++;
        final long activeSessionId = sessionId;
        final long activeTimerSessionId = sessionState.sessionId;
        running = true;
        activeMode = FloatControlConfig.MODE_RANDOM_BOUNCE;
        executingStep = false;
        lastTickElapsedMs = now;
        long tickPeriod = lowDistraction ? BOUNCE_TICK_LOW_DISTRACTION_MS : BOUNCE_TICK_NORMAL_MS;
        nextActionDeadlineElapsedMs = now + tickPeriod;

        ensureExecutor();
        scheduleExpirationIfTimed(safeDuration, activeTimerSessionId);
        activeFuture = executor.scheduleAtFixedRate(
                () -> runBounceTick(activeSessionId, tickPeriod),
                0L,
                tickPeriod,
                TimeUnit.MILLISECONDS
        );
        notifyListeners("Random Bounce active");
        return true;
    }

    public synchronized boolean startKeepAwakeMicroCursor(boolean lowDistraction) {
        return startKeepAwakeMicroCursor(lowDistraction, SessionDuration.unlimited());
    }

    public synchronized boolean startKeepAwakeMicroCursor(
            boolean lowDistraction,
            SessionDuration sessionDuration
    ) {
        stopInternal("Restarting", false, false);

        this.lowDistractionMode = lowDistraction;
        SessionDuration safeDuration = sessionDuration == null ? SessionDuration.unlimited() : sessionDuration;
        sessionState = sessionTimerLogic.startSession(safeDuration);
        long now = sessionState.startElapsedMs;
        sessionId++;
        final long activeSessionId = sessionId;
        final long activeTimerSessionId = sessionState.sessionId;
        running = true;
        activeMode = FloatControlConfig.MODE_KEEP_AWAKE;
        executingStep = false;
        nextActionDeadlineElapsedMs = now + KEEP_AWAKE_INTERVAL_MS;

        ensureExecutor();
        scheduleExpirationIfTimed(safeDuration, activeTimerSessionId);
        activeFuture = executor.scheduleAtFixedRate(
                () -> runKeepAwakeTick(activeSessionId),
                KEEP_AWAKE_INTERVAL_MS,
                KEEP_AWAKE_INTERVAL_MS,
                TimeUnit.MILLISECONDS
        );
        notifyListeners("Keep-Awake micro-cursor active");
        return true;
    }

    public synchronized void updateLiveParameters(
            float speedPxPerSec,
            float randomnessIntensity,
            float marginPx,
            boolean multiMonitor,
            boolean lowDistraction
    ) {
        this.marginPx = marginPx;
        this.multiMonitorEnabled = multiMonitor;
        this.lowDistractionMode = lowDistraction;
        MovementBounds bounds = boundsProvider.resolveBounds(multiMonitor, marginPx);
        bounceEngine.updateBounds(bounds);
        bounceEngine.updateParameters(speedPxPerSec, randomnessIntensity);
    }

    public synchronized void refreshBounds() {
        if (!running || activeMode != FloatControlConfig.MODE_RANDOM_BOUNCE) {
            return;
        }
        bounceEngine.updateBounds(boundsProvider.resolveBounds(multiMonitorEnabled, marginPx));
    }

    public synchronized void stop(String reason) {
        if (!running && activeFuture == null && expirationFuture == null) {
            return;
        }
        stopInternal(reason == null || reason.isEmpty() ? "Stopped" : reason, true, false);
    }

    /**
     * Immediately halts all movement threads, invalidates active session, clears movement state,
     * cancels any session timer, and prevents automatic restart without requiring PIN authentication.
     */
    public synchronized void emergencyStop(String reason) {
        stopInternal(reason == null || reason.isEmpty() ? "Emergency stop" : reason, true, false);
    }

    public synchronized void shutdown() {
        stopInternal("Shutdown", false, false);
    }

    private void runBounceTick(long expectedSessionId, long tickPeriodMs) {
        int moveX;
        int moveY;
        synchronized (this) {
            if (!running || expectedSessionId != sessionId || activeMode != FloatControlConfig.MODE_RANDOM_BOUNCE) {
                return;
            }
            if (sessionTimerLogic.isDeadlineReached(sessionState)) {
                expireSessionInternal(sessionState.sessionId);
                return;
            }
            long now = timeSource.elapsedRealtimeMs();
            float dtSec = Math.max(0.005f, Math.min(0.5f, (now - lastTickElapsedMs) / 1000f));
            lastTickElapsedMs = now;
            executingStep = true;
            RandomBounceEngine.StepResult step = bounceEngine.advance(dtSec);
            moveX = Math.round(step.toX);
            moveY = Math.round(step.toY);
            executingStep = false;
            nextActionDeadlineElapsedMs = now + tickPeriodMs;
        }
        try {
            mouseAdapter.moveMouse(moveX, moveY);
        } catch (RuntimeException e) {
            emergencyStop("Mouse movement failed: " + e.getMessage());
        }
    }

    private void runKeepAwakeTick(long expectedSessionId) {
        int targetX;
        int targetY;
        synchronized (this) {
            if (!running || expectedSessionId != sessionId || activeMode != FloatControlConfig.MODE_KEEP_AWAKE) {
                return;
            }
            if (sessionTimerLogic.isDeadlineReached(sessionState)) {
                expireSessionInternal(sessionState.sessionId);
                return;
            }
            executingStep = true;
            int[] pos = mouseAdapter.getCursorPosition();
            int offset = keepAwakeToggle ? -1 : 1;
            keepAwakeToggle = !keepAwakeToggle;
            targetX = pos[0] + offset;
            targetY = pos[1];
        }
        try {
            mouseAdapter.moveMouse(targetX, targetY);
        } catch (RuntimeException e) {
            emergencyStop("Keep-awake cursor nudge failed");
            return;
        }
        synchronized (this) {
            if (running && expectedSessionId == sessionId) {
                executingStep = false;
                nextActionDeadlineElapsedMs = timeSource.elapsedRealtimeMs() + KEEP_AWAKE_INTERVAL_MS;
            }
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
        stopInternal(SessionTimerLogic.MSG_SESSION_EXPIRED, true, true);
    }

    private void ensureExecutor() {
        if (executor == null || executor.isShutdown()) {
            executor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "FloatControl-DesktopMotion");
                t.setDaemon(true);
                return t;
            });
        }
    }

    private synchronized void stopInternal(String reason, boolean notify, boolean expired) {
        boolean wasRunning = running;
        sessionId++;
        running = false;
        activeMode = 0;
        executingStep = false;
        lastTickElapsedMs = 0L;
        nextActionDeadlineElapsedMs = 0L;
        if (sessionState.isRunning()) {
            sessionState = sessionTimerLogic.stopSession(sessionState, expired, reason);
        }
        bounceEngine.invalidateAndReset();

        if (expirationFuture != null) {
            expirationFuture.cancel(false);
            expirationFuture = null;
        }
        if (activeFuture != null) {
            activeFuture.cancel(true);
            activeFuture = null;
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
