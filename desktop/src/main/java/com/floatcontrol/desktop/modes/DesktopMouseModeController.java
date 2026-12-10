package com.floatcontrol.desktop.modes;

import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.desktop.windows.MouseAdapter;
import com.floatcontrol.shared.modes.MouseFloatingConfig;
import com.floatcontrol.shared.movement.MovementBounds;
import com.floatcontrol.shared.movement.RandomBounceEngine;
import com.floatcontrol.shared.timers.AutomationTimerCalculator;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.shared.timers.SessionTimerLogic;
import com.floatcontrol.shared.timers.TimeSource;

import java.security.SecureRandom;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Windows Mouse Floating Mode controller using existing {@link MouseAdapter} without
 * initializing Gamer Mode automation or inheriting Gamer Mode session timers.
 */
public final class DesktopMouseModeController {

    public interface BoundsResolver {
        MovementBounds resolveBounds(boolean multiMonitor, float marginPx);
    }

    public interface Listener {
        void onMouseStateChanged(boolean active, int cursorX, int cursorY, String lastAction);
    }

    public static final int SCROLL_LINES_STEP = 3;

    private final MouseAdapter mouseAdapter;
    private final DesktopConfigStore configStore;
    private final BoundsResolver boundsResolver;
    private final DesktopModeManager modeManager;
    private final TimeSource timeSource;
    private final SessionTimerLogic mouseSessionTimerLogic;
    private final RandomBounceEngine autoMoveEngine = new RandomBounceEngine(new SecureRandom());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private ScheduledExecutorService autoMoveExecutor;
    private ScheduledFuture<?> autoMoveFuture;

    private boolean active;
    private boolean autoMoveRunning;
    private int targetX = 320;
    private int targetY = 320;
    private String lastAction = "Inactive";
    private SessionState mouseSessionState = SessionState.idle(SessionDuration.unlimited());
    private long lastTickMs;

    public DesktopMouseModeController(
            MouseAdapter mouseAdapter,
            DesktopConfigStore configStore,
            BoundsResolver boundsResolver,
            DesktopModeManager modeManager
    ) {
        this(
                mouseAdapter,
                configStore,
                boundsResolver,
                modeManager,
                () -> System.nanoTime() / 1_000_000L
        );
    }

    public DesktopMouseModeController(
            MouseAdapter mouseAdapter,
            DesktopConfigStore configStore,
            BoundsResolver boundsResolver,
            DesktopModeManager modeManager,
            TimeSource timeSource
    ) {
        this.mouseAdapter = mouseAdapter;
        this.configStore = configStore;
        this.boundsResolver = boundsResolver;
        this.modeManager = modeManager;
        this.timeSource = timeSource;
        this.mouseSessionTimerLogic = new SessionTimerLogic(timeSource);
    }

    public void addListener(Listener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public synchronized boolean isActive() {
        return active;
    }

    public synchronized int getTargetX() {
        return targetX;
    }

    public synchronized int getTargetY() {
        return targetY;
    }

    public synchronized String getLastAction() {
        return lastAction;
    }

    public synchronized boolean isMinimized() {
        return configStore.getMouseConfig().panelMinimized;
    }

    public synchronized void setMinimized(boolean minimized) {
        configStore.getMouseConfig().panelMinimized = minimized;
        configStore.save();
        notifyListeners();
    }

    public synchronized int getCursorSpeedStepPx() {
        return MouseFloatingConfig.clampCursorStep(configStore.getMouseConfig().cursorSpeedStepPx);
    }

    public synchronized void setCursorSpeedStepPx(int stepPx) {
        configStore.getMouseConfig().cursorSpeedStepPx = MouseFloatingConfig.clampCursorStep(stepPx);
        configStore.save();
        notifyListeners();
    }

    public synchronized boolean start() {
        modeManager.activateMouseMode("Mouse Floating Mode started");
        if (!active) {
            int[] current = mouseAdapter.getCursorPosition();
            if (current != null && current.length >= 2) {
                targetX = current[0];
                targetY = current[1];
            }
        }
        SessionDuration dur = configStore.getMouseSessionDuration();
        mouseSessionState = mouseSessionTimerLogic.startSession(dur);
        active = true;
        lastAction = "Floating Mouse Active";
        if (configStore.getMouseConfig().autoBounceCursor) {
            startAutoCursorGlideLocked();
        }
        notifyListeners();
        return true;
    }

    public synchronized void setAutoMoveEnabled(boolean enabled) {
        configStore.getMouseConfig().autoBounceCursor = enabled;
        configStore.save();
        if (active && enabled) {
            startAutoCursorGlideLocked();
        } else {
            stopAutoCursorGlideLocked();
        }
        notifyListeners();
    }

    public synchronized void captureCurrentPointerPosition() {
        int[] current = mouseAdapter.getCursorPosition();
        if (current != null && current.length >= 2) {
            targetX = current[0];
            targetY = current[1];
            lastAction = "Captured (" + targetX + ", " + targetY + ")";
            notifyListeners();
        }
    }

    public synchronized void moveCursorBy(int dx, int dy) {
        if (!active) {
            return;
        }
        MovementBounds bounds = boundsResolver.resolveBounds(true, 0f);
        int nextX = Math.round(bounds.clampX(targetX + dx));
        int nextY = Math.round(bounds.clampY(targetY + dy));
        targetX = nextX;
        targetY = nextY;
        mouseAdapter.moveMouse(nextX, nextY);
        lastAction = "Moved (" + nextX + ", " + nextY + ")";
        notifyListeners();
    }

    public synchronized void moveCursorDirection(int dirX, int dirY) {
        int step = getCursorSpeedStepPx();
        moveCursorBy(dirX * step, dirY * step);
    }

    public synchronized void leftClick() {
        if (!active) {
            return;
        }
        mouseAdapter.leftClick(targetX, targetY);
        lastAction = "Left Click (" + targetX + ", " + targetY + ")";
        notifyListeners();
    }

    public synchronized void doubleClick() {
        if (!active) {
            return;
        }
        mouseAdapter.doubleClick(targetX, targetY);
        lastAction = "Double Click (" + targetX + ", " + targetY + ")";
        notifyListeners();
    }

    public synchronized void rightClick() {
        if (!active) {
            return;
        }
        mouseAdapter.rightClick(targetX, targetY);
        lastAction = "Right Click (" + targetX + ", " + targetY + ")";
        notifyListeners();
    }

    public synchronized void scrollUp() {
        if (!active) {
            return;
        }
        mouseAdapter.scrollAt(targetX, targetY, -SCROLL_LINES_STEP);
        lastAction = "Scroll Up (" + targetX + ", " + targetY + ")";
        notifyListeners();
    }

    public synchronized void scrollDown() {
        if (!active) {
            return;
        }
        mouseAdapter.scrollAt(targetX, targetY, SCROLL_LINES_STEP);
        lastAction = "Scroll Down (" + targetX + ", " + targetY + ")";
        notifyListeners();
    }

    public synchronized void pollTimerExpiration() {
        if (active && mouseSessionTimerLogic.isDeadlineReached(mouseSessionState)) {
            mouseSessionState = mouseSessionTimerLogic.stopSession(
                    mouseSessionState,
                    true,
                    "Mouse session completed — timer expired."
            );
            stopInternal("Mouse session completed — timer expired.", true);
            modeManager.deactivateMouse("Mouse timer expired");
        }
    }

    public synchronized AutomationTimerCalculator.StatusSnapshot getStatusSnapshot() {
        pollTimerExpiration();
        if (!active) {
            return new AutomationTimerCalculator.StatusSnapshot(
                    false,
                    0,
                    false,
                    0L,
                    0L,
                    mouseSessionState.isUnlimited(),
                    0L,
                    mouseSessionState.status
            );
        }
        return new AutomationTimerCalculator.StatusSnapshot(
                true,
                0,
                autoMoveRunning,
                mouseSessionTimerLogic.getElapsedMs(mouseSessionState),
                0L,
                mouseSessionState.isUnlimited(),
                mouseSessionTimerLogic.getRemainingMs(mouseSessionState),
                mouseSessionState.status
        );
    }

    public synchronized void stop(String reason) {
        stopInternal(reason == null || reason.isEmpty() ? "Floating Mouse Stopped" : reason, false);
        modeManager.deactivateMouse(reason);
    }

    public synchronized void emergencyStop(String reason) {
        stopInternal(reason == null || reason.isEmpty() ? "Emergency Stop" : reason, false);
    }

    private void stopInternal(String reason, boolean alreadyStoppedSession) {
        boolean wasActive = active;
        active = false;
        stopAutoCursorGlideLocked();
        if (!alreadyStoppedSession && mouseSessionState.isRunning()) {
            mouseSessionState = mouseSessionTimerLogic.stopSession(mouseSessionState, false, reason);
        }
        lastAction = reason;
        if (wasActive) {
            notifyListeners();
        }
    }

    private void startAutoCursorGlideLocked() {
        stopAutoCursorGlideLocked();
        MovementBounds bounds = boundsResolver.resolveBounds(true, 16f);
        autoMoveEngine.startWithState(
                bounds,
                targetX,
                targetY,
                1f,
                0.85f,
                configStore.getMouseConfig().cursorBounceSpeedPx,
                configStore.getMouseConfig().cursorBounceRandomness
        );
        lastTickMs = timeSource.elapsedRealtimeMs();
        autoMoveRunning = true;
        autoMoveExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "FloatControl-MouseGlide");
            t.setDaemon(true);
            return t;
        });
        autoMoveFuture = autoMoveExecutor.scheduleAtFixedRate(this::runAutoTick, 0L, 24L, TimeUnit.MILLISECONDS);
    }

    private void runAutoTick() {
        int nextX;
        int nextY;
        synchronized (this) {
            if (!active || !autoMoveRunning) {
                return;
            }
            if (mouseSessionTimerLogic.isDeadlineReached(mouseSessionState)) {
                pollTimerExpiration();
                return;
            }
            long now = timeSource.elapsedRealtimeMs();
            float dtSec = Math.max(0.005f, Math.min(0.25f, (now - lastTickMs) / 1000f));
            lastTickMs = now;
            RandomBounceEngine.StepResult step = autoMoveEngine.advance(dtSec);
            nextX = Math.round(step.toX);
            nextY = Math.round(step.toY);
            targetX = nextX;
            targetY = nextY;
        }
        try {
            mouseAdapter.moveMouse(nextX, nextY);
        } catch (RuntimeException e) {
            emergencyStop("Mouse movement failed");
        }
    }

    private void stopAutoCursorGlideLocked() {
        autoMoveRunning = false;
        autoMoveEngine.invalidateAndReset();
        if (autoMoveFuture != null) {
            autoMoveFuture.cancel(true);
            autoMoveFuture = null;
        }
        if (autoMoveExecutor != null) {
            autoMoveExecutor.shutdownNow();
            autoMoveExecutor = null;
        }
    }

    private void notifyListeners() {
        for (Listener listener : listeners) {
            listener.onMouseStateChanged(active, targetX, targetY, lastAction);
        }
    }
}
