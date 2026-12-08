package com.floatcontrol.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Point;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;

import com.floatcontrol.MainActivity;
import com.floatcontrol.R;
import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.automation.RandomBounceController;
import com.floatcontrol.overlay.FloatingController;
import com.floatcontrol.overlay.OverlayWindowManager;
import com.floatcontrol.overlay.TargetMarker;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.storage.PreferenceManager;
import com.floatcontrol.utils.DeviceUtils;
import com.floatcontrol.utils.PermissionHelper;

/**
 * Foreground service hosting the floating controller pill, target markers,
 * live 1-second timer UI refresh, and Emergency Stop notification/overlay controls.
 */
public class OverlayService extends Service implements
        FloatingController.Callback,
        GameAccessibilityService.AutomationObserver {

    public static final String ACTION_START_OVERLAY = "com.floatcontrol.action.START_OVERLAY";
    public static final String ACTION_STOP_OVERLAY = "com.floatcontrol.action.STOP_OVERLAY";
    public static final String ACTION_EMERGENCY_STOP = "com.floatcontrol.action.EMERGENCY_STOP";

    private static final String CHANNEL_ID = "floatcontrol_overlay_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final int COMPLETION_NOTIFICATION_ID = 1002;
    private static final long TIMER_TICK_MS = 1000L;

    private Handler mainHandler;
    private PreferenceManager preferenceManager;
    private OverlayWindowManager overlayWindowManager;
    private FloatingController floatingController;

    private TargetMarker moveMarker;
    private TargetMarker jumpMarker;
    private boolean targetSetupActive;
    private boolean shutdownInProgress;
    private int currentMode = PreferenceManager.MODE_GAMER_AVATAR;

    private final Runnable timerRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (floatingController == null || mainHandler == null) {
                return;
            }
            AutomationTimer.StatusSnapshot snapshot = GameAccessibilityService.getGlobalStatusSnapshot();
            floatingController.updateTimers(snapshot);
            if (snapshot.running) {
                long delay = Math.max(150L, TIMER_TICK_MS - (snapshot.elapsedMs % TIMER_TICK_MS));
                mainHandler.postDelayed(this, delay);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        preferenceManager = new PreferenceManager(this);
        overlayWindowManager = new OverlayWindowManager(this);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START_OVERLAY;

        if (!isValidAction(action)) {
            if (floatingController == null) {
                stopSelf();
            }
            return START_NOT_STICKY;
        }

        if (ACTION_STOP_OVERLAY.equals(action)) {
            shutdownOverlay();
            return START_NOT_STICKY;
        }

        if (ACTION_EMERGENCY_STOP.equals(action)) {
            performEmergencyStop();
            if (floatingController == null) {
                stopSelf();
            }
            return START_NOT_STICKY;
        }

        if (!PermissionHelper.hasOverlayPermission(this)) {
            shutdownOverlay();
            return START_NOT_STICKY;
        }
        shutdownInProgress = false;

        int newMode = preferenceManager.getSelectedMode();
        if (newMode != currentMode && isAutomationRunning()) {
            GameAccessibilityService.triggerEmergencyStop(this, "Mode changed");
        }
        currentMode = newMode;
        boolean isRunning = isAutomationRunning();
        startForegroundCompat(buildNotification(currentMode, isRunning));

        ensureFloatingControllerAttached();
        attachAccessibilityObserver();
        refreshStateUi(isRunning);

        return START_NOT_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (floatingController != null) {
            floatingController.reclampToScreen();
        }
        if (moveMarker != null) {
            moveMarker.reclampToScreen();
        }
        if (jumpMarker != null) {
            jumpMarker.reclampToScreen();
        }
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService != null) {
            Point screen = DeviceUtils.getScreenSize(this);
            accessibilityService.updateDisplayBounds(screen.x, screen.y);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        cleanupAll();
        super.onDestroy();
    }

    @Override
    public void onToggleStartStop() {
        if (!PermissionHelper.hasOverlayPermission(this)) {
            shutdownOverlay();
            return;
        }

        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService == null || !GameAccessibilityService.isConnected()) {
            Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
            refreshStateUi(false);
            return;
        }

        accessibilityService.setAutomationObserver(this);

        if (accessibilityService.isAutomationRunning()) {
            accessibilityService.stopAutomation("Stopped by user");
            refreshStateUi(false);
            return;
        }

        if (targetSetupActive) {
            saveAndHideTargetMarkers();
        }

        currentMode = preferenceManager.getSelectedMode();
        SessionDuration sessionDuration = preferenceManager.getSessionDuration();
        boolean started;
        if (currentMode == PreferenceManager.MODE_KEEP_AWAKE) {
            started = accessibilityService.startKeepAwakeAutomation(floatingController, sessionDuration);
        } else if (currentMode == PreferenceManager.MODE_RANDOM_BOUNCE) {
            Point screen = DeviceUtils.getScreenSize(this);
            started = accessibilityService.startRandomBounceAutomation(
                    screen.x,
                    screen.y,
                    preferenceManager.getBounceSpeedPx(),
                    preferenceManager.getBounceRandomness(),
                    preferenceManager.getBounceMarginPx(),
                    preferenceManager.getTargetGamePackage(),
                    sessionDuration
            );
        } else {
            Point screen = DeviceUtils.getScreenSize(this);
            float defaultMoveX = screen.x * 0.25f;
            float defaultMoveY = screen.y * 0.72f;
            float defaultJumpX = screen.x * 0.78f;
            float defaultJumpY = screen.y * 0.72f;

            float moveX = DeviceUtils.clamp(
                    preferenceManager.getMoveX(defaultMoveX),
                    0f,
                    Math.max(0f, screen.x - 1f)
            );
            float moveY = DeviceUtils.clamp(
                    preferenceManager.getMoveY(defaultMoveY),
                    0f,
                    Math.max(0f, screen.y - 1f)
            );
            float jumpX = DeviceUtils.clamp(
                    preferenceManager.getJumpX(defaultJumpX),
                    0f,
                    Math.max(0f, screen.x - 1f)
            );
            float jumpY = DeviceUtils.clamp(
                    preferenceManager.getJumpY(defaultJumpY),
                    0f,
                    Math.max(0f, screen.y - 1f)
            );
            String targetPkg = preferenceManager.getTargetGamePackage();
            started = accessibilityService.startGamerAutomation(
                    moveX,
                    moveY,
                    jumpX,
                    jumpY,
                    targetPkg,
                    sessionDuration
            );
        }

        refreshStateUi(started);
    }

    @Override
    public void onToggleTargetSetup() {
        currentMode = preferenceManager.getSelectedMode();
        boolean quiet = preferenceManager.isLowDistractionMode();
        if (currentMode == PreferenceManager.MODE_KEEP_AWAKE) {
            if (!quiet) {
                Toast.makeText(this, R.string.toast_mode2_no_targets, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (currentMode == PreferenceManager.MODE_RANDOM_BOUNCE) {
            if (!quiet) {
                Toast.makeText(this, R.string.toast_mode3_no_targets, Toast.LENGTH_SHORT).show();
            }
            return;
        }

        if (targetSetupActive) {
            saveAndHideTargetMarkers();
            if (!quiet) {
                Toast.makeText(this, R.string.toast_targets_saved, Toast.LENGTH_SHORT).show();
            }
        } else {
            showTargetMarkers();
        }
        refreshStateUi(isAutomationRunning());
    }

    @Override
    public void onToggleRandomBounceMode() {
        if (isAutomationRunning()) {
            GameAccessibilityService.triggerEmergencyStop(this, "Mode switched");
        }
        if (targetSetupActive) {
            hideTargetMarkersOnly();
            targetSetupActive = false;
        }
        int active = preferenceManager.getSelectedMode();
        int nextMode = (active == PreferenceManager.MODE_RANDOM_BOUNCE)
                ? preferenceManager.getLastNonBounceMode()
                : PreferenceManager.MODE_RANDOM_BOUNCE;
        preferenceManager.setSelectedMode(nextMode);
        refreshStateUi(isAutomationRunning());
        if (floatingController != null) {
            floatingController.reclampToScreen();
        }
    }

    @Override
    public void onBounceSpeedDelta(float deltaPxPerSec) {
        float updated = RandomBounceController.clampSpeed(preferenceManager.getBounceSpeedPx() + deltaPxPerSec);
        preferenceManager.setBounceSpeedPx(updated);
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService != null) {
            accessibilityService.updateBounceParameters(updated, preferenceManager.getBounceRandomness());
        }
        refreshStateUi(isAutomationRunning());
    }

    @Override
    public void onBounceRandomnessDelta(float deltaRandomness) {
        float updated = RandomBounceController.clampRandomness(
                preferenceManager.getBounceRandomness() + deltaRandomness
        );
        preferenceManager.setBounceRandomness(updated);
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService != null) {
            accessibilityService.updateBounceParameters(preferenceManager.getBounceSpeedPx(), updated);
        }
        refreshStateUi(isAutomationRunning());
    }

    @Override
    public void onEmergencyStopRequested() {
        performEmergencyStop();
    }

    @Override
    public void onCloseRequested() {
        shutdownOverlay();
    }

    @Override
    public void onAutomationStateChanged(final boolean running, final int activeMode, final String reason) {
        if (mainHandler == null) {
            return;
        }
        mainHandler.post(() -> {
            if (shutdownInProgress) {
                return;
            }
            if (!running && floatingController != null) {
                floatingController.setKeepScreenOn(false);
            }
            refreshStateUi(running);
        });
    }

    @Override
    public void onSessionExpired(final String message) {
        if (mainHandler == null) {
            return;
        }
        mainHandler.post(() -> {
            if (shutdownInProgress) {
                return;
            }
            showSessionExpiredNotification(message);
            shutdownOverlay();
        });
    }

    @Override
    public void onServiceDisconnected() {
        if (mainHandler == null) {
            return;
        }
        mainHandler.post(() -> {
            if (floatingController != null) {
                floatingController.setKeepScreenOn(false);
            }
            refreshStateUi(false);
            Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
        });
    }

    private void performEmergencyStop() {
        stopTimerLoop();
        GameAccessibilityService.triggerEmergencyStop(this, "Emergency stop");
        if (floatingController != null) {
            floatingController.setKeepScreenOn(false);
        }
        refreshStateUi(false);
    }

    private static boolean isValidAction(String action) {
        return action == null
                || ACTION_START_OVERLAY.equals(action)
                || ACTION_STOP_OVERLAY.equals(action)
                || ACTION_EMERGENCY_STOP.equals(action);
    }

    private void ensureFloatingControllerAttached() {
        if (floatingController == null) {
            floatingController = new FloatingController(
                    this,
                    overlayWindowManager,
                    preferenceManager,
                    this
            );
        }
        if (!floatingController.show()) {
            stopSelf();
        }
    }

    private void attachAccessibilityObserver() {
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService != null) {
            accessibilityService.setAutomationObserver(this);
        }
    }

    private boolean isAutomationRunning() {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        return service != null && service.isAutomationRunning();
    }

    private void showTargetMarkers() {
        hideTargetMarkersOnly();
        Point screen = DeviceUtils.getScreenSize(this);
        float moveX = DeviceUtils.clamp(
                preferenceManager.getMoveX(screen.x * 0.25f),
                0f,
                Math.max(0f, screen.x - 1f)
        );
        float moveY = DeviceUtils.clamp(
                preferenceManager.getMoveY(screen.y * 0.72f),
                0f,
                Math.max(0f, screen.y - 1f)
        );
        float jumpX = DeviceUtils.clamp(
                preferenceManager.getJumpX(screen.x * 0.78f),
                0f,
                Math.max(0f, screen.x - 1f)
        );
        float jumpY = DeviceUtils.clamp(
                preferenceManager.getJumpY(screen.y * 0.72f),
                0f,
                Math.max(0f, screen.y - 1f)
        );

        moveMarker = new TargetMarker(this, overlayWindowManager, TargetMarker.Type.MOVE, moveX, moveY);
        jumpMarker = new TargetMarker(this, overlayWindowManager, TargetMarker.Type.JUMP, jumpX, jumpY);

        boolean moveShown = moveMarker.show();
        boolean jumpShown = jumpMarker.show();
        targetSetupActive = moveShown && jumpShown;
        if (!targetSetupActive) {
            hideTargetMarkersOnly();
        }
    }

    private void saveAndHideTargetMarkers() {
        if (moveMarker != null && jumpMarker != null) {
            Point screen = DeviceUtils.getScreenSize(this);
            preferenceManager.saveTargets(
                    moveMarker.getCenterScreenX(),
                    moveMarker.getCenterScreenY(),
                    jumpMarker.getCenterScreenX(),
                    jumpMarker.getCenterScreenY(),
                    Math.max(1f, screen.x),
                    Math.max(1f, screen.y)
            );
        }
        hideTargetMarkersOnly();
        targetSetupActive = false;
    }

    private void hideTargetMarkersOnly() {
        if (moveMarker != null) {
            moveMarker.hide();
            moveMarker = null;
        }
        if (jumpMarker != null) {
            jumpMarker.hide();
            jumpMarker = null;
        }
    }

    private void refreshStateUi(boolean running) {
        currentMode = preferenceManager.getSelectedMode();
        AutomationTimer.StatusSnapshot snapshot = GameAccessibilityService.getGlobalStatusSnapshot();
        if (floatingController != null) {
            floatingController.updateUi(currentMode, running, targetSetupActive, snapshot);
        }
        if (running) {
            startTimerLoop();
        } else {
            stopTimerLoop();
        }
        updateNotification(currentMode, running);
    }

    private void startTimerLoop() {
        if (mainHandler == null) {
            return;
        }
        mainHandler.removeCallbacks(timerRefreshRunnable);
        mainHandler.post(timerRefreshRunnable);
    }

    private void stopTimerLoop() {
        if (mainHandler != null) {
            mainHandler.removeCallbacks(timerRefreshRunnable);
        }
    }

    private synchronized void shutdownOverlay() {
        if (shutdownInProgress) {
            return;
        }
        shutdownInProgress = true;
        cleanupAll();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void showSessionExpiredNotification(String message) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this,
                3,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        String body = (message == null || message.isEmpty())
                ? getString(R.string.session_expired_notification_body)
                : message;
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(body)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .build();
        nm.notify(COMPLETION_NOTIFICATION_ID, notification);
    }

    private void cleanupAll() {
        stopTimerLoop();
        GameAccessibilityService.triggerEmergencyStop(this, "Overlay closed");
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService != null) {
            accessibilityService.setAutomationObserver(null);
        }
        hideTargetMarkersOnly();
        targetSetupActive = false;
        if (floatingController != null) {
            floatingController.hide();
            floatingController = null;
        }
        if (overlayWindowManager != null) {
            overlayWindowManager.removeAllViews();
        }
        if (mainHandler != null) {
            mainHandler.removeCallbacksAndMessages(null);
        }
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            );
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createNotificationChannel() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        int importance = preferenceManager.isLowDistractionMode()
                ? NotificationManager.IMPORTANCE_MIN
                : NotificationManager.IMPORTANCE_LOW;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                importance
        );
        channel.setDescription(getString(R.string.notification_channel_desc));
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
    }

    private void updateNotification(int mode, boolean running) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification(mode, running));
        }
    }

    private Notification buildNotification(int mode, boolean running) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent emergencyIntent = new Intent(this, OverlayService.class);
        emergencyIntent.setAction(ACTION_EMERGENCY_STOP);
        PendingIntent emergencyPendingIntent = PendingIntent.getService(
                this,
                1,
                emergencyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent stopOverlayIntent = new Intent(this, OverlayService.class);
        stopOverlayIntent.setAction(ACTION_STOP_OVERLAY);
        PendingIntent closePendingIntent = PendingIntent.getService(
                this,
                2,
                stopOverlayIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        int bodyRes;
        if (mode == PreferenceManager.MODE_KEEP_AWAKE) {
            bodyRes = running
                    ? R.string.notification_body_awake_running
                    : R.string.notification_body_awake_idle;
        } else if (mode == PreferenceManager.MODE_RANDOM_BOUNCE) {
            bodyRes = running
                    ? R.string.notification_body_bounce_running
                    : R.string.notification_body_bounce_idle;
        } else {
            bodyRes = running
                    ? R.string.notification_body_gamer_running
                    : R.string.notification_body_gamer_idle;
        }

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(bodyRes))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(
                        new Notification.Action.Builder(
                                null,
                                getString(R.string.notification_action_emergency_stop),
                                emergencyPendingIntent
                        ).build()
                )
                .addAction(
                        new Notification.Action.Builder(
                                null,
                                getString(R.string.notification_action_stop),
                                closePendingIntent
                        ).build()
                )
                .build();
    }
}
