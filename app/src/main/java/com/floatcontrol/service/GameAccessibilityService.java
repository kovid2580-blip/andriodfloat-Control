package com.floatcontrol.service;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.graphics.Path;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

import com.floatcontrol.MainActivity;
import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.automation.GamerController;
import com.floatcontrol.gamer.GamerDashboardActivity;
import com.floatcontrol.mouse.MouseDashboardActivity;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.shared.timers.SessionTimerLogic;
import com.floatcontrol.shared.timers.TimeSource;
import com.floatcontrol.storage.PreferenceManager;

/**
 * AccessibilityService dispatching Gamer Mode Move/Jump gestures and Mouse
 * Floating Mode
 * pointer/scroll gestures, enforcing strict foreground monitoring during Gamer
 * Mode and
 * immediate Emergency Stop.
 */
public class GameAccessibilityService extends AccessibilityService {

    public static final String ACTION_AUTOMATION_STATE_CHANGED = "com.floatcontrol.action.AUTOMATION_STATE_CHANGED";
    public static final String EXTRA_RUNNING = "extra_running";
    public static final String EXTRA_PAUSED = "extra_paused";
    public static final String EXTRA_ACTIVE_MODE = "extra_active_mode";
    public static final String EXTRA_REASON = "extra_reason";
    public static final String EXTRA_EXPIRED = "extra_expired";

    public interface AutomationObserver {
        void onAutomationStateChanged(boolean running, int activeMode, String reason);

        default void onSessionExpired(String message) {
        }

        void onServiceDisconnected();
    }

    /**
     * Pure-Java foreground package tracker so package-change rules can be tested
     * independently.
     */
    public static final class ForegroundPackageMonitor {
        private final String ownPackageName;
        private final String settingsActivityClassName;
        private String configuredTargetPackage = "";
        private String lastExternalPackage;
        private String sessionGamePackage;
        private boolean hasEnteredGameDuringSession;

        public ForegroundPackageMonitor(String ownPackageName, String settingsActivityClassName) {
            this.ownPackageName = ownPackageName == null ? "" : ownPackageName;
            this.settingsActivityClassName = settingsActivityClassName == null ? "" : settingsActivityClassName;
        }

        public synchronized void startSession(String targetPackage) {
            this.configuredTargetPackage = targetPackage == null ? "" : targetPackage.trim();
            if (!this.configuredTargetPackage.isEmpty()) {
                this.sessionGamePackage = this.configuredTargetPackage;
                this.hasEnteredGameDuringSession = this.configuredTargetPackage.equals(this.lastExternalPackage);
            } else {
                this.sessionGamePackage = this.lastExternalPackage;
                this.hasEnteredGameDuringSession = this.lastExternalPackage != null;
            }
        }

        public synchronized void clearSession() {
            this.configuredTargetPackage = "";
            this.sessionGamePackage = null;
            this.hasEnteredGameDuringSession = false;
        }

        public synchronized String getLastExternalPackage() {
            return lastExternalPackage;
        }

        /**
         * Processes a TYPE_WINDOW_STATE_CHANGED event and returns a stop reason if
         * automation
         * must halt, or null if automation should continue.
         */
        public synchronized String onWindowStateChanged(
                String eventPackage,
                String eventClassName,
                boolean gamerModeRunning) {
            if (eventPackage == null) {
                return null;
            }
            String pkg = eventPackage.trim();
            if (pkg.isEmpty()) {
                return null;
            }

            if (ownPackageName.equals(pkg)) {
                if (gamerModeRunning
                        && hasEnteredGameDuringSession
                        && settingsActivityClassName.equals(eventClassName)) {
                    return "Foreground changed to FloatControl settings";
                }
                return null;
            }

            lastExternalPackage = pkg;

            if (!gamerModeRunning) {
                return null;
            }

            if (!configuredTargetPackage.isEmpty()) {
                if (!configuredTargetPackage.equals(pkg)) {
                    return "Foreground app changed away from " + configuredTargetPackage;
                }
                hasEnteredGameDuringSession = true;
                return null;
            }

            if (sessionGamePackage == null) {
                sessionGamePackage = pkg;
                hasEnteredGameDuringSession = true;
                return null;
            }

            if (!sessionGamePackage.equals(pkg)) {
                return "Foreground app changed to " + pkg;
            }

            hasEnteredGameDuringSession = true;
            return null;
        }
    }

    private static volatile GameAccessibilityService activeInstance;

    private Handler mainHandler;
    private GamerController gamerController;
    private ForegroundPackageMonitor packageMonitor;
    private SessionTimerLogic sessionTimerLogic;
    private SessionState sessionState = SessionState.idle(SessionDuration.unlimited());
    private Runnable expirationRunnable;
    private long resumedDeadlineElapsedMs;
    private long sessionElapsedOffsetMs;
    private boolean automationPaused;
    private long pausedAccumulatedElapsedMs;
    private boolean pausedUnlimitedSession = true;
    private long pausedRemainingSessionMs;
    private float pausedMoveX;
    private float pausedMoveY;
    private float pausedJumpX;
    private float pausedJumpY;
    private String pausedTargetPackage = "";
    private Runnable mousePendingRunnable;
    private AutomationObserver observer;
    private volatile boolean serviceConnected;
    private int activeMode;

    public static GameAccessibilityService getInstance() {
        return activeInstance;
    }

    public static boolean isConnected() {
        GameAccessibilityService service = activeInstance;
        return service != null && service.serviceConnected;
    }

    /**
     * Global idempotent Emergency Stop entrypoint callable from Mode Selection,
     * Dashboards,
     * or Notification actions without requiring PIN verification.
     */
    public static void triggerEmergencyStop(Context context, String reason) {
        String safeReason = (reason == null || reason.isEmpty()) ? "Emergency stop" : reason;
        GameAccessibilityService service = activeInstance;
        if (service != null) {
            service.emergencyStopInternal(safeReason);
        } else if (context != null) {
            sendExplicitStateBroadcast(context.getApplicationContext(), false, 0, safeReason, false);
        }
    }

    public static AutomationTimer.StatusSnapshot getGlobalStatusSnapshot() {
        GameAccessibilityService service = activeInstance;
        if (service == null) {
            return new AutomationTimer.StatusSnapshot(false, 0, false, 0L, 0L);
        }
        return service.getStatusSnapshot();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        packageMonitor = new ForegroundPackageMonitor(
                getPackageName(),
                MainActivity.class.getName());

        GamerController.GestureExecutor gestureExecutor = new GamerController.GestureExecutor() {
            @Override
            public boolean dispatchSwipe(
                    float startX,
                    float startY,
                    float endX,
                    float endY,
                    long durationMs,
                    GamerController.GestureCallback callback) {
                Path path = new Path();
                path.moveTo(startX, startY);
                path.lineTo(endX, endY);
                return dispatchPathGesture(path, durationMs, callback);
            }

            @Override
            public boolean dispatchTap(
                    float x,
                    float y,
                    long durationMs,
                    GamerController.GestureCallback callback) {
                Path path = new Path();
                path.moveTo(x, y);
                return dispatchPathGesture(path, durationMs, callback);
            }
        };

        GamerController.Scheduler scheduler = new GamerController.Scheduler() {
            @Override
            public void post(Runnable runnable) {
                if (mainHandler != null && runnable != null) {
                    mainHandler.post(runnable);
                }
            }

            @Override
            public void postDelayed(Runnable runnable, long delayMs) {
                if (mainHandler != null && runnable != null) {
                    mainHandler.postDelayed(runnable, delayMs);
                }
            }

            @Override
            public void removeCallbacks(Runnable runnable) {
                if (mainHandler != null && runnable != null) {
                    mainHandler.removeCallbacks(runnable);
                }
            }
        };

        AutomationTimer.TimeSource timeSource = SystemClock::elapsedRealtime;
        TimeSource sharedTimeSource = SystemClock::elapsedRealtime;
        sessionTimerLogic = new SessionTimerLogic(sharedTimeSource);

        gamerController = new GamerController(gestureExecutor, scheduler, timeSource);
        gamerController.setStateListener((running, reason) -> {
            if (!running) {
                packageMonitor.clearSession();
                if (activeMode == PreferenceManager.MODE_GAMER) {
                    activeMode = 0;
                    clearSessionTimerIfInactive(reason);
                }
            } else {
                activeMode = PreferenceManager.MODE_GAMER;
            }
            notifyObserver(running, PreferenceManager.MODE_GAMER, reason, false);
        });
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        serviceConnected = true;
        activeInstance = this;
        sendExplicitStateBroadcast(this, false, 0, "Accessibility service connected", false);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || !serviceConnected) {
            return;
        }
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        CharSequence packageChars = event.getPackageName();
        CharSequence classChars = event.getClassName();
        String eventPackage = packageChars != null ? packageChars.toString() : null;
        String eventClass = classChars != null ? classChars.toString() : null;
        if (GamerDashboardActivity.class.getName().equals(eventClass)
                || MouseDashboardActivity.class.getName().equals(eventClass)) {
            eventClass = MainActivity.class.getName();
        }

        boolean gamerRunning = gamerController != null && gamerController.isRunning();
        String stopReason = packageMonitor.onWindowStateChanged(eventPackage, eventClass, gamerRunning);
        if (stopReason != null && gamerRunning) {
            stopAutomation(stopReason);
        }
    }

    @Override
    public void onInterrupt() {
        emergencyStopInternal("Accessibility service interrupted");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        handleDisconnect();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        handleDisconnect();
        super.onDestroy();
    }

    public void setAutomationObserver(AutomationObserver observer) {
        this.observer = observer;
    }

    public synchronized boolean isAutomationRunning() {
        return gamerController != null && gamerController.isRunning();
    }

    public synchronized boolean isAutomationPaused() {
        return automationPaused && !isAutomationRunning();
    }

    public synchronized AutomationTimer.StatusSnapshot getStatusSnapshot() {
        if (sessionTimerLogic != null
                && sessionState.isRunning()
                && isCurrentDeadlineReached()) {
            expireSessionInternal(sessionState.sessionId);
        }

        if (isAutomationPaused()) {
            return new AutomationTimer.StatusSnapshot(
                    false,
                    true,
                    PreferenceManager.MODE_GAMER,
                    false,
                    pausedAccumulatedElapsedMs,
                    0L,
                    pausedUnlimitedSession,
                    pausedRemainingSessionMs,
                    SessionState.Status.RUNNING);
        }

        boolean unlimited = sessionState.isUnlimited();
        long remainingMs = (sessionTimerLogic != null && sessionState.isRunning())
                ? getCurrentRemainingMs()
                : 0L;
        long baseElapsedMs = (sessionTimerLogic != null && sessionState.isRunning())
                ? sessionTimerLogic.getElapsedMs(sessionState)
                : 0L;
        long sessionElapsedMs = baseElapsedMs > 0L ? (sessionElapsedOffsetMs + baseElapsedMs) : 0L;

        if (gamerController != null && gamerController.isRunning()) {
            return new AutomationTimer.StatusSnapshot(
                    true,
                    false,
                    PreferenceManager.MODE_GAMER,
                    gamerController.isExecutingSequence(),
                    sessionElapsedMs > 0L ? sessionElapsedMs
                            : (sessionElapsedOffsetMs + gamerController.getElapsedMs()),
                    gamerController.getNextActionRemainingMs(),
                    unlimited,
                    remainingMs,
                    sessionState.status);
        }

        return new AutomationTimer.StatusSnapshot(
                false,
                false,
                0,
                false,
                0L,
                0L,
                unlimited,
                0L,
                sessionState.status);
    }

    public synchronized boolean startGamerAutomation(
            float moveX,
            float moveY,
            float jumpX,
            float jumpY,
            String targetGamePackage) {
        return startGamerAutomation(
                moveX,
                moveY,
                jumpX,
                jumpY,
                targetGamePackage,
                SessionDuration.unlimited());
    }

    public synchronized boolean startGamerAutomation(
            float moveX,
            float moveY,
            float jumpX,
            float jumpY,
            String targetGamePackage,
            SessionDuration sessionDuration) {
        if (!serviceConnected || gamerController == null) {
            return false;
        }
        clearPausedState();
        if (gamerController.isRunning()) {
            return true;
        }
        this.pausedMoveX = moveX;
        this.pausedMoveY = moveY;
        this.pausedJumpX = jumpX;
        this.pausedJumpY = jumpY;
        this.pausedTargetPackage = targetGamePackage == null ? "" : targetGamePackage;
        beginSessionTimer(sessionDuration);
        packageMonitor.startSession(targetGamePackage);
        boolean started = gamerController.start(moveX, moveY, jumpX, jumpY);
        if (!started) {
            cancelSessionTimer(false, "Start failed");
            packageMonitor.clearSession();
        }
        return started;
    }

    public synchronized boolean pauseAutomation(String reason) {
        if (!isAutomationRunning()) {
            return false;
        }
        AutomationTimer.StatusSnapshot snap = getStatusSnapshot();
        pausedAccumulatedElapsedMs = snap.elapsedMs;
        pausedUnlimitedSession = snap.unlimitedSession;
        pausedRemainingSessionMs = snap.sessionRemainingMs;
        automationPaused = true;

        cancelExpirationCallbackOnly();
        String safeReason = (reason == null || reason.isEmpty()) ? "Paused" : reason;
        haltGamerController(safeReason, false);
        activeMode = 0;
        notifyObserver(false, PreferenceManager.MODE_GAMER, safeReason, false);
        return true;
    }

    public synchronized boolean resumeAutomation() {
        if (!automationPaused || !serviceConnected || gamerController == null) {
            return false;
        }
        long elapsedOffset = pausedAccumulatedElapsedMs;
        boolean unlimited = pausedUnlimitedSession;
        long remainingMs = pausedRemainingSessionMs;
        clearPausedState();

        sessionElapsedOffsetMs = elapsedOffset;
        resumedDeadlineElapsedMs = (!unlimited && remainingMs > 0L)
                ? (SystemClock.elapsedRealtime() + remainingMs)
                : 0L;
        SessionDuration timerSeed = unlimited
                ? SessionDuration.unlimited()
                : SessionDuration.ofPreset(SessionDuration.Preset.MINUTES_15);
        sessionState = sessionTimerLogic.startSession(timerSeed);
        if (!unlimited && remainingMs > 0L && mainHandler != null) {
            cancelExpirationCallbackOnly();
            final long sid = sessionState.sessionId;
            expirationRunnable = () -> expireSessionInternal(sid);
            mainHandler.postDelayed(expirationRunnable, remainingMs);
        }

        packageMonitor.startSession(pausedTargetPackage);
        boolean started = gamerController.start(pausedMoveX, pausedMoveY, pausedJumpX, pausedJumpY);
        if (!started) {
            cancelSessionTimer(false, "Resume failed");
            sessionElapsedOffsetMs = 0L;
            resumedDeadlineElapsedMs = 0L;
            packageMonitor.clearSession();
        }
        return started;
    }

    public synchronized void stopAutomation(String reason) {
        clearPausedState();
        cancelSessionTimer(false, reason);
        haltGamerController(reason, false);
        activeMode = 0;
        notifyObserver(false, 0, reason, false);
    }

    public synchronized boolean dispatchSingleMove(float x, float y) {
        if (!serviceConnected) {
            return false;
        }
        float safeX = Math.max(0f, x);
        float safeY = Math.max(0f, y);
        float endY = Math.max(0f, safeY - GamerController.MOVE_SWIPE_OFFSET_Y);
        Path p = new Path();
        p.moveTo(safeX, safeY);
        p.lineTo(safeX, endY);
        return dispatchPathGesture(p, GamerController.MOVE_DURATION_MS, null);
    }

    public synchronized boolean dispatchSingleJump(float x, float y) {
        if (!serviceConnected) {
            return false;
        }
        Path p = new Path();
        p.moveTo(Math.max(0f, x), Math.max(0f, y));
        return dispatchPathGesture(p, GamerController.JUMP_DURATION_MS, null);
    }

    public synchronized boolean dispatchMouseLeftClick(float x, float y) {
        if (!serviceConnected) {
            return false;
        }
        Path p = new Path();
        p.moveTo(Math.max(0f, x), Math.max(0f, y));
        return dispatchPathGesture(p, 45L, null);
    }

    public synchronized boolean dispatchMouseRightClick(float x, float y) {
        if (!serviceConnected) {
            return false;
        }
        Path p = new Path();
        p.moveTo(Math.max(0f, x), Math.max(0f, y));
        return dispatchPathGesture(p, 600L, null);
    }

    public synchronized boolean dispatchMouseDoubleClick(float x, float y) {
        if (!serviceConnected) {
            return false;
        }
        cancelMouseGestures();
        final float safeX = Math.max(0f, x);
        final float safeY = Math.max(0f, y);
        Path first = new Path();
        first.moveTo(safeX, safeY);
        return dispatchPathGesture(first, 40L, new GamerController.GestureCallback() {
            @Override
            public void onCompleted() {
                if (!serviceConnected || mainHandler == null) {
                    return;
                }
                mousePendingRunnable = () -> {
                    mousePendingRunnable = null;
                    if (serviceConnected) {
                        Path second = new Path();
                        second.moveTo(safeX, safeY);
                        dispatchPathGesture(second, 40L, null);
                    }
                };
                mainHandler.postDelayed(mousePendingRunnable, 85L);
            }

            @Override
            public void onCancelled() {
                mousePendingRunnable = null;
            }
        });
    }

    public synchronized boolean dispatchMouseScroll(float x, float y, float deltaY) {
        if (!serviceConnected) {
            return false;
        }
        float safeX = Math.max(0f, x);
        float startY = Math.max(0f, y);
        float endY = Math.max(0f, startY - deltaY);
        Path p = new Path();
        p.moveTo(safeX, startY);
        p.lineTo(safeX, endY);
        return dispatchPathGesture(p, 220L, null);
    }

    public synchronized void cancelMouseGestures() {
        if (mainHandler != null && mousePendingRunnable != null) {
            mainHandler.removeCallbacks(mousePendingRunnable);
            mousePendingRunnable = null;
        }
    }

    private synchronized void emergencyStopInternal(String reason) {
        clearPausedState();
        cancelMouseGestures();
        if (mainHandler != null) {
            mainHandler.removeCallbacksAndMessages(null);
        }
        expirationRunnable = null;
        if (sessionTimerLogic != null && sessionState.isRunning()) {
            sessionState = sessionTimerLogic.stopSession(sessionState, false, reason);
        }
        haltGamerController(reason, true);
        activeMode = 0;
        notifyObserver(false, 0, reason, false);
    }

    private synchronized void expireSessionInternal(long expectedSessionId) {
        if (!sessionState.isRunning()
                || sessionState.sessionId != expectedSessionId
                || sessionState.isUnlimited()) {
            return;
        }
        clearPausedState();
        cancelExpirationCallbackOnly();
        sessionState = sessionTimerLogic.stopSession(
                sessionState,
                true,
                SessionTimerLogic.MSG_SESSION_EXPIRED);
        haltGamerController(SessionTimerLogic.MSG_SESSION_EXPIRED, true);
        activeMode = 0;
        notifyObserver(false, 0, SessionTimerLogic.MSG_SESSION_EXPIRED, true);
        AutomationObserver currentObserver = observer;
        if (currentObserver != null) {
            currentObserver.onSessionExpired(SessionTimerLogic.MSG_SESSION_EXPIRED);
        }
    }

    private void haltGamerController(String reason, boolean emergency) {
        if (gamerController != null) {
            if (emergency) {
                gamerController.emergencyStop(reason);
            } else if (gamerController.isRunning()) {
                gamerController.stop(reason);
            }
        }
        if (packageMonitor != null) {
            packageMonitor.clearSession();
        }
    }

    private void beginSessionTimer(SessionDuration requestedDuration) {
        cancelExpirationCallbackOnly();
        sessionElapsedOffsetMs = 0L;
        resumedDeadlineElapsedMs = 0L;
        SessionDuration safeDuration = requestedDuration == null
                ? SessionDuration.unlimited()
                : requestedDuration;
        sessionState = sessionTimerLogic.startSession(safeDuration);
        if (!safeDuration.isUnlimited() && mainHandler != null) {
            final long sid = sessionState.sessionId;
            expirationRunnable = () -> expireSessionInternal(sid);
            mainHandler.postDelayed(expirationRunnable, safeDuration.getDurationMs());
        }
    }

    private void clearPausedState() {
        automationPaused = false;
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
            return SystemClock.elapsedRealtime() >= resumedDeadlineElapsedMs;
        }
        return sessionTimerLogic.isDeadlineReached(sessionState);
    }

    private long getCurrentRemainingMs() {
        if (sessionState.isUnlimited()) {
            return 0L;
        }
        if (resumedDeadlineElapsedMs > 0L) {
            return Math.max(0L, resumedDeadlineElapsedMs - SystemClock.elapsedRealtime());
        }
        return sessionTimerLogic.getRemainingMs(sessionState);
    }

    private void cancelSessionTimer(boolean expired, String reason) {
        cancelExpirationCallbackOnly();
        if (sessionTimerLogic != null && sessionState.isRunning()) {
            sessionState = sessionTimerLogic.stopSession(sessionState, expired, reason);
        }
    }

    private void clearSessionTimerIfInactive(String reason) {
        if (!isAutomationRunning()) {
            cancelSessionTimer(false, reason);
        }
    }

    private void cancelExpirationCallbackOnly() {
        if (mainHandler != null && expirationRunnable != null) {
            mainHandler.removeCallbacks(expirationRunnable);
            expirationRunnable = null;
        }
    }

    private boolean dispatchPathGesture(
            Path path,
            long durationMs,
            final GamerController.GestureCallback callback) {
        if (!serviceConnected) {
            return false;
        }
        try {
            GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0L,
                    Math.max(1L, durationMs));
            GestureDescription gesture = new GestureDescription.Builder()
                    .addStroke(stroke)
                    .build();

            return dispatchGesture(gesture, new GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription gestureDescription) {
                    if (callback != null) {
                        callback.onCompleted();
                    }
                }

                @Override
                public void onCancelled(GestureDescription gestureDescription) {
                    if (callback != null) {
                        callback.onCancelled();
                    }
                }
            }, mainHandler);
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            return false;
        }
    }

    private void handleDisconnect() {
        serviceConnected = false;
        emergencyStopInternal("Accessibility service disconnected");
        AutomationObserver currentObserver = observer;
        observer = null;
        if (activeInstance == this) {
            activeInstance = null;
        }
        if (currentObserver != null) {
            currentObserver.onServiceDisconnected();
        }
        sendExplicitStateBroadcast(this, false, 0, "Accessibility service disconnected", false);
    }

    private void notifyObserver(boolean running, int mode, String reason, boolean expired) {
        sendExplicitStateBroadcast(this, running, running ? mode : 0, reason, expired);
        AutomationObserver currentObserver = observer;
        if (currentObserver != null) {
            currentObserver.onAutomationStateChanged(running, mode, reason);
        }
    }

    private static void sendExplicitStateBroadcast(
            Context context,
            boolean running,
            int activeMode,
            String reason,
            boolean expired) {
        if (context == null) {
            return;
        }
        Intent intent = new Intent(ACTION_AUTOMATION_STATE_CHANGED);
        intent.setPackage(context.getPackageName());
        intent.putExtra(EXTRA_RUNNING, running);
        GameAccessibilityService inst = activeInstance;
        intent.putExtra(EXTRA_PAUSED, inst != null && inst.isAutomationPaused());
        intent.putExtra(EXTRA_ACTIVE_MODE, activeMode);
        intent.putExtra(EXTRA_REASON, reason == null ? "" : reason);
        intent.putExtra(EXTRA_EXPIRED, expired);
        try {
            context.sendBroadcast(intent);
        } catch (RuntimeException ignored) {
            // Best-effort local UI sync broadcast.
        }
    }
}
