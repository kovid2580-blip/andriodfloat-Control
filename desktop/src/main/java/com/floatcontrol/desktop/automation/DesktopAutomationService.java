package com.floatcontrol.desktop.automation;

import com.floatcontrol.desktop.windows.MouseAdapter;
import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.movement.MovementBounds;
import com.floatcontrol.shared.movement.RandomBounceEngine;
import com.floatcontrol.shared.timers.AutomationTimerCalculator;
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
 * Windows desktop automation engine powered by shared RandomBounceEngine and AutomationTimerCalculator.
 * Runs a single scheduled thread ONLY while active; cancels all callbacks immediately on Stop or
 * Emergency Stop.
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
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private ScheduledExecutorService executor;
    private ScheduledFuture<?> activeFuture;

    private boolean running;
    private int activeMode;
    private boolean executingStep;
    private long sessionId;
    private long sessionStartElapsedMs;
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
        if (!running) {
            return new AutomationTimerCalculator.StatusSnapshot(false, 0, false, 0L, 0L);
        }
        long now = timeSource.elapsedRealtimeMs();
        long elapsed = sessionStartElapsedMs > 0L ? Math.max(0L, now - sessionStartElapsedMs) : 0L;
        long remaining = AutomationTimerCalculator.computeRemainingMs(
                true,
                executingStep,
                nextActionDeadlineElapsedMs,
                now
        );
        return new AutomationTimerCalculator.StatusSnapshot(true, activeMode, executingStep, elapsed, remaining);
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
        stopInternal("Restarting", false);

        this.multiMonitorEnabled = multiMonitor;
        this.marginPx = marginPx;
        this.lowDistractionMode = lowDistraction;

        MovementBounds bounds = boundsProvider.resolveBounds(multiMonitor, marginPx);
        if (useCustomStart) {
            bounceEngine.startWithState(bounds, startX, startY, 1f, 0.85f, speedPxPerSec, randomnessIntensity);
        } else {
            bounceEngine.start(bounds, speedPxPerSec, randomnessIntensity);
        }

        long now = timeSource.elapsedRealtimeMs();
        sessionId++;
        final long activeSessionId = sessionId;
        running = true;
        activeMode = FloatControlConfig.MODE_RANDOM_BOUNCE;
        executingStep = false;
        sessionStartElapsedMs = now;
        lastTickElapsedMs = now;
        long tickPeriod = lowDistraction ? BOUNCE_TICK_LOW_DISTRACTION_MS : BOUNCE_TICK_NORMAL_MS;
        nextActionDeadlineElapsedMs = now + tickPeriod;

        ensureExecutor();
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
        stopInternal("Restarting", false);

        this.lowDistractionMode = lowDistraction;
        long now = timeSource.elapsedRealtimeMs();
        sessionId++;
        final long activeSessionId = sessionId;
        running = true;
        activeMode = FloatControlConfig.MODE_KEEP_AWAKE;
        executingStep = false;
        sessionStartElapsedMs = now;
        nextActionDeadlineElapsedMs = now + KEEP_AWAKE_INTERVAL_MS;

        ensureExecutor();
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
        if (!running && activeFuture == null) {
            return;
        }
        stopInternal(reason == null || reason.isEmpty() ? "Stopped" : reason, true);
    }

    /**
     * Immediately halts all movement threads, invalidates active session, clears movement state,
     * resets countdown, and prevents automatic restart without requiring PIN authentication.
     */
    public synchronized void emergencyStop(String reason) {
        stopInternal(reason == null || reason.isEmpty() ? "Emergency stop" : reason, true);
    }

    public synchronized void shutdown() {
        stopInternal("Shutdown", false);
    }

    private void runBounceTick(long expectedSessionId, long tickPeriodMs) {
        int moveX;
        int moveY;
        synchronized (this) {
            if (!running || expectedSessionId != sessionId || activeMode != FloatControlConfig.MODE_RANDOM_BOUNCE) {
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

    private void ensureExecutor() {
        if (executor == null || executor.isShutdown()) {
            executor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "FloatControl-DesktopMotion");
                t.setDaemon(true);
                return t;
            });
        }
    }

    private synchronized void stopInternal(String reason, boolean notify) {
        boolean wasRunning = running;
        sessionId++;
        running = false;
        activeMode = 0;
        executingStep = false;
        sessionStartElapsedMs = 0L;
        lastTickElapsedMs = 0L;
        nextActionDeadlineElapsedMs = 0L;
        bounceEngine.invalidateAndReset();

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
