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
import com.floatcontrol.automation.KeepAwakeController;
import com.floatcontrol.automation.RandomBounceController;
import com.floatcontrol.storage.PreferenceManager;

import java.security.SecureRandom;

/**
 * AccessibilityService responsible for dispatching gestures, tracking monotonic automation
 * session timers/deadlines, monitoring foreground window changes, and handling Emergency Stop.
 */
public class GameAccessibilityService extends AccessibilityService {

    public static final String ACTION_AUTOMATION_STATE_CHANGED =
            "com.floatcontrol.action.AUTOMATION_STATE_CHANGED";
    public static final String EXTRA_RUNNING = "extra_running";
    public static final String EXTRA_ACTIVE_MODE = "extra_active_mode";
    public static final String EXTRA_REASON = "extra_reason";

    public interface AutomationObserver {
        void onAutomationStateChanged(boolean running, int activeMode, String reason);

        void onServiceDisconnected();
    }

    /**
     * Pure-Java foreground package tracker so package-change rules can be tested independently.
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
         * Processes a TYPE_WINDOW_STATE_CHANGED event and returns a stop reason if automation
         * must halt, or null if automation should continue.
         */
        public synchronized String onWindowStateChanged(
                String eventPackage,
                String eventClassName,
                boolean gamerModeRunning
        ) {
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
    private KeepAwakeController keepAwakeController;
    private RandomBounceController randomBounceController;
    private ForegroundPackageMonitor packageMonitor;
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
     * Global idempotent Emergency Stop entrypoint callable from MainActivity, OverlayService,
     * or notification actions without requiring PIN verification.
     */
    public static void triggerEmergencyStop(Context context, String reason) {
        String safeReason = (reason == null || reason.isEmpty()) ? "Emergency stop" : reason;
        GameAccessibilityService service = activeInstance;
        if (service != null) {
            service.emergencyStopInternal(safeReason);
        } else if (context != null) {
            sendExplicitStateBroadcast(context.getApplicationContext(), false, 0, safeReason);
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
                MainActivity.class.getName()
        );

        GamerController.GestureExecutor gestureExecutor = new GamerController.GestureExecutor() {
            @Override
            public boolean dispatchSwipe(
                    float startX,
                    float startY,
                    float endX,
                    float endY,
                    long durationMs,
                    GamerController.GestureCallback callback
            ) {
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
                    GamerController.GestureCallback callback
            ) {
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

        gamerController = new GamerController(gestureExecutor, scheduler, timeSource);
        gamerController.setStateListener((running, reason) -> {
            if (!running) {
                packageMonitor.clearSession();
                if (activeMode == PreferenceManager.MODE_GAMER_AVATAR) {
                    activeMode = 0;
                }
            } else {
                activeMode = PreferenceManager.MODE_GAMER_AVATAR;
            }
            notifyObserver(running, PreferenceManager.MODE_GAMER_AVATAR, reason);
        });

        keepAwakeController = new KeepAwakeController(gestureExecutor, scheduler, timeSource);
        keepAwakeController.setStateListener((running, reason) -> {
            if (!running) {
                if (activeMode == PreferenceManager.MODE_KEEP_AWAKE) {
                    activeMode = 0;
                }
            } else {
                activeMode = PreferenceManager.MODE_KEEP_AWAKE;
            }
            notifyObserver(running, PreferenceManager.MODE_KEEP_AWAKE, reason);
        });

        randomBounceController = new RandomBounceController(
                gestureExecutor,
                scheduler,
                timeSource,
                new SecureRandom()
        );
        randomBounceController.setStateListener((running, reason) -> {
            if (!running) {
                packageMonitor.clearSession();
                if (activeMode == PreferenceManager.MODE_RANDOM_BOUNCE) {
                    activeMode = 0;
                }
            } else {
                activeMode = PreferenceManager.MODE_RANDOM_BOUNCE;
            }
            notifyObserver(running, PreferenceManager.MODE_RANDOM_BOUNCE, reason);
        });
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        serviceConnected = true;
        activeInstance = this;
        sendExplicitStateBroadcast(this, false, 0, "Accessibility service connected");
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

        boolean gamerRunning = gamerController != null && gamerController.isRunning();
        boolean bounceRunning = randomBounceController != null && randomBounceController.isRunning();
        boolean monitoredRunning = gamerRunning || bounceRunning;
        String stopReason = packageMonitor.onWindowStateChanged(eventPackage, eventClass, monitoredRunning);
        if (stopReason != null && monitoredRunning) {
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
        return (gamerController != null && gamerController.isRunning())
                || (keepAwakeController != null && keepAwakeController.isRunning())
                || (randomBounceController != null && randomBounceController.isRunning());
    }

    public synchronized AutomationTimer.StatusSnapshot getStatusSnapshot() {
        if (gamerController != null && gamerController.isRunning()) {
            return new AutomationTimer.StatusSnapshot(
                    true,
                    PreferenceManager.MODE_GAMER_AVATAR,
                    gamerController.isExecutingSequence(),
                    gamerController.getElapsedMs(),
                    gamerController.getNextActionRemainingMs()
            );
        }
        if (keepAwakeController != null && keepAwakeController.isRunning()) {
            return new AutomationTimer.StatusSnapshot(
                    true,
                    PreferenceManager.MODE_KEEP_AWAKE,
                    keepAwakeController.isGestureInFlight(),
                    keepAwakeController.getElapsedMs(),
                    keepAwakeController.getNextActionRemainingMs()
            );
        }
        if (randomBounceController != null && randomBounceController.isRunning()) {
            return new AutomationTimer.StatusSnapshot(
                    true,
                    PreferenceManager.MODE_RANDOM_BOUNCE,
                    randomBounceController.isGestureInFlight(),
                    randomBounceController.getElapsedMs(),
                    randomBounceController.getNextActionRemainingMs()
            );
        }
        return new AutomationTimer.StatusSnapshot(false, 0, false, 0L, 0L);
    }

    public synchronized boolean startGamerAutomation(
            float moveX,
            float moveY,
            float jumpX,
            float jumpY,
            String targetGamePackage
    ) {
        if (!serviceConnected || gamerController == null) {
            return false;
        }
        if (keepAwakeController != null && keepAwakeController.isRunning()) {
            keepAwakeController.stop("Switched mode");
        }
        if (randomBounceController != null && randomBounceController.isRunning()) {
            randomBounceController.stop("Switched mode");
        }
        if (gamerController.isRunning()) {
            return true;
        }
        packageMonitor.startSession(targetGamePackage);
        boolean started = gamerController.start(moveX, moveY, jumpX, jumpY);
        if (!started) {
            packageMonitor.clearSession();
        }
        return started;
    }

    public synchronized boolean startKeepAwakeAutomation(KeepAwakeController.KeepAwakeHost host) {
        if (!serviceConnected || keepAwakeController == null) {
            return false;
        }
        if (gamerController != null && gamerController.isRunning()) {
            gamerController.stop("Switched mode");
        }
        if (randomBounceController != null && randomBounceController.isRunning()) {
            randomBounceController.stop("Switched mode");
        }
        if (keepAwakeController.isRunning()) {
            return true;
        }
        return keepAwakeController.start(host);
    }

    public synchronized boolean startRandomBounceAutomation(
            float screenWidth,
            float screenHeight,
            float speedPxPerSec,
            float randomnessIntensity,
            String targetGamePackage
    ) {
        return startRandomBounceAutomation(
                screenWidth,
                screenHeight,
                speedPxPerSec,
                randomnessIntensity,
                RandomBounceController.DEFAULT_MARGIN_PX,
                targetGamePackage
        );
    }

    public synchronized boolean startRandomBounceAutomation(
            float screenWidth,
            float screenHeight,
            float speedPxPerSec,
            float randomnessIntensity,
            float marginPx,
            String targetGamePackage
    ) {
        if (!serviceConnected || randomBounceController == null) {
            return false;
        }
        if (gamerController != null && gamerController.isRunning()) {
            gamerController.stop("Switched mode");
        }
        if (keepAwakeController != null && keepAwakeController.isRunning()) {
            keepAwakeController.stop("Switched mode");
        }
        if (randomBounceController.isRunning()) {
            return true;
        }
        packageMonitor.startSession(targetGamePackage);
        boolean started = randomBounceController.start(
                screenWidth,
                screenHeight,
                speedPxPerSec,
                randomnessIntensity,
                marginPx
        );
        if (!started) {
            packageMonitor.clearSession();
        }
        return started;
    }

    public synchronized void updateDisplayBounds(float screenWidth, float screenHeight) {
        if (randomBounceController != null) {
            randomBounceController.updateDisplayBounds(screenWidth, screenHeight);
        }
    }

    public synchronized void updateBounceParameters(float speedPxPerSec, float randomnessIntensity) {
        if (randomBounceController != null) {
            randomBounceController.updateParameters(speedPxPerSec, randomnessIntensity);
        }
    }

    public synchronized void stopAutomation(String reason) {
        if (gamerController != null && gamerController.isRunning()) {
            gamerController.stop(reason);
        }
        if (keepAwakeController != null && keepAwakeController.isRunning()) {
            keepAwakeController.stop(reason);
        }
        if (randomBounceController != null && randomBounceController.isRunning()) {
            randomBounceController.stop(reason);
        }
        if (packageMonitor != null) {
            packageMonitor.clearSession();
        }
        activeMode = 0;
    }

    private synchronized void emergencyStopInternal(String reason) {
        if (mainHandler != null) {
            mainHandler.removeCallbacksAndMessages(null);
        }
        if (gamerController != null) {
            gamerController.emergencyStop(reason);
        }
        if (keepAwakeController != null) {
            keepAwakeController.emergencyStop(reason);
        }
        if (randomBounceController != null) {
            randomBounceController.emergencyStop(reason);
        }
        if (packageMonitor != null) {
            packageMonitor.clearSession();
        }
        activeMode = 0;
        notifyObserver(false, 0, reason);
    }

    private boolean dispatchPathGesture(
            Path path,
            long durationMs,
            final GamerController.GestureCallback callback
    ) {
        if (!serviceConnected) {
            return false;
        }
        try {
            GestureDescription.StrokeDescription stroke =
                    new GestureDescription.StrokeDescription(path, 0L, Math.max(1L, durationMs));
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
        sendExplicitStateBroadcast(this, false, 0, "Accessibility service disconnected");
    }

    private void notifyObserver(boolean running, int mode, String reason) {
        sendExplicitStateBroadcast(this, running, running ? mode : 0, reason);
        AutomationObserver currentObserver = observer;
        if (currentObserver != null) {
            currentObserver.onAutomationStateChanged(running, mode, reason);
        }
    }

    private static void sendExplicitStateBroadcast(
            Context context,
            boolean running,
            int activeMode,
            String reason
    ) {
        if (context == null) {
            return;
        }
        Intent intent = new Intent(ACTION_AUTOMATION_STATE_CHANGED);
        intent.setPackage(context.getPackageName());
        intent.putExtra(EXTRA_RUNNING, running);
        intent.putExtra(EXTRA_ACTIVE_MODE, activeMode);
        intent.putExtra(EXTRA_REASON, reason == null ? "" : reason);
        try {
            context.sendBroadcast(intent);
        } catch (RuntimeException ignored) {
            // Best-effort local UI sync broadcast.
        }
    }
}
