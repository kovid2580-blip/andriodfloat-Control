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
import android.os.SystemClock;
import android.widget.Toast;

import com.floatcontrol.MainActivity;
import com.floatcontrol.R;
import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.gamer.GamerFloatingController;
import com.floatcontrol.modes.ModeManager;
import com.floatcontrol.modes.MouseModeController;
import com.floatcontrol.mouse.MouseCursorOverlay;
import com.floatcontrol.mouse.MouseFloatingController;
import com.floatcontrol.overlay.OverlayWindowManager;
import com.floatcontrol.overlay.TargetMarker;
import com.floatcontrol.shared.modes.ActiveMode;
import com.floatcontrol.shared.modes.MouseFloatingConfig;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.storage.PreferenceManager;
import com.floatcontrol.utils.DeviceUtils;
import com.floatcontrol.utils.PermissionHelper;

/**
 * Foreground service hosting strictly one active floating panel at a time:
 * either {@link GamerFloatingController} (+ MOVE/JUMP markers) OR {@link MouseFloatingController}
 * (+ non-blocking {@link MouseCursorOverlay}), coordinated by {@link ModeManager}.
 */
public class OverlayService extends Service implements
        GamerFloatingController.Callback,
        GameAccessibilityService.AutomationObserver {

    public static final String ACTION_START_OVERLAY = "com.floatcontrol.action.START_OVERLAY";
    public static final String ACTION_START_GAMER_OVERLAY = "com.floatcontrol.action.START_GAMER_OVERLAY";
    public static final String ACTION_START_MOUSE_OVERLAY = "com.floatcontrol.action.START_MOUSE_OVERLAY";
    public static final String ACTION_TOGGLE_GAMER_TARGETS = "com.floatcontrol.action.TOGGLE_GAMER_TARGETS";
    public static final String ACTION_STOP_OVERLAY = "com.floatcontrol.action.STOP_OVERLAY";
    public static final String ACTION_EMERGENCY_STOP = "com.floatcontrol.action.EMERGENCY_STOP";

    public static final String ACTION_TARGETS_CHANGED = "com.floatcontrol.action.TARGETS_CHANGED";

    public static final String EXTRA_PANEL_MODE = "extra_panel_mode";
    public static final String PANEL_GAMER = "gamer";
    public static final String PANEL_MOUSE = "mouse";

    public static final String ACTION_MOUSE_STATE_CHANGED = "com.floatcontrol.action.MOUSE_STATE_CHANGED";
    public static final String EXTRA_MOUSE_ACTIVE = "extra_mouse_active";
    public static final String EXTRA_MOUSE_X = "extra_mouse_x";
    public static final String EXTRA_MOUSE_Y = "extra_mouse_y";
    public static final String EXTRA_MOUSE_ACTION = "extra_mouse_action";

    private static final String CHANNEL_ID = "floatcontrol_overlay_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final int COMPLETION_NOTIFICATION_ID = 1002;
    private static final long TIMER_TICK_MS = 1000L;

    private static volatile OverlayService activeService;

    private Handler mainHandler;
    private PreferenceManager preferenceManager;
    private OverlayWindowManager overlayWindowManager;

    private GamerFloatingController gamerFloatingController;
    private TargetMarker moveMarker;
    private TargetMarker jumpMarker;
    private boolean moveMarkerActive;
    private boolean jumpMarkerActive;

    private MouseModeController mouseController;
    private MouseFloatingController mouseFloatingController;
    private MouseCursorOverlay mouseCursorOverlay;

    private ActiveMode hostedPanelMode = ActiveMode.ACTIVE_NONE;
    private boolean shutdownInProgress;

    private final Runnable gamerTimerRunnable = new Runnable() {
        @Override
        public void run() {
            if (gamerFloatingController == null || mainHandler == null) {
                return;
            }
            AutomationTimer.StatusSnapshot snapshot = GameAccessibilityService.getGlobalStatusSnapshot();
            gamerFloatingController.updateTimers(snapshot);
            if (snapshot.running) {
                long delay = Math.max(150L, TIMER_TICK_MS - (snapshot.elapsedMs % TIMER_TICK_MS));
                mainHandler.postDelayed(this, delay);
            }
        }
    };

    private final Runnable mouseTimerRunnable = new Runnable() {
        @Override
        public void run() {
            if (mouseController == null || !mouseController.isActive() || mainHandler == null) {
                return;
            }
            if (mouseController.isTimedExpired(SystemClock.elapsedRealtime())) {
                showSessionExpiredNotification("Mouse session completed — timer expired.");
                stopMouseModeOnly("Mouse session expired");
                shutdownOverlay();
                return;
            }
            mainHandler.postDelayed(this, TIMER_TICK_MS);
        }
    };

    public static OverlayService getInstance() {
        return activeService;
    }

    public static MouseModeController getActiveMouseController() {
        OverlayService s = activeService;
        return s != null ? s.mouseController : null;
    }

    public static boolean isGamerPanelVisible() {
        OverlayService s = activeService;
        return s != null && s.hostedPanelMode == ActiveMode.ACTIVE_GAMER && s.gamerFloatingController != null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        activeService = this;
        mainHandler = new Handler(Looper.getMainLooper());
        preferenceManager = new PreferenceManager(this);
        overlayWindowManager = new OverlayWindowManager(this);
        mouseController = new MouseModeController(
                new MouseModeController.GestureBridge() {
                    @Override
                    public boolean dispatchLeftClick(float x, float y) {
                        GameAccessibilityService svc = GameAccessibilityService.getInstance();
                        return svc != null && svc.dispatchMouseLeftClick(x, y);
                    }

                    @Override
                    public boolean dispatchDoubleClick(float x, float y) {
                        GameAccessibilityService svc = GameAccessibilityService.getInstance();
                        return svc != null && svc.dispatchMouseDoubleClick(x, y);
                    }

                    @Override
                    public boolean dispatchRightClick(float x, float y) {
                        GameAccessibilityService svc = GameAccessibilityService.getInstance();
                        return svc != null && svc.dispatchMouseRightClick(x, y);
                    }

                    @Override
                    public boolean dispatchScroll(float x, float y, float deltaY) {
                        GameAccessibilityService svc = GameAccessibilityService.getInstance();
                        return svc != null && svc.dispatchMouseScroll(x, y, deltaY);
                    }
                },
                (active, cx, cy, action) -> {
                    if (mainHandler != null) {
                        mainHandler.post(() -> syncMouseUi(active, cx, cy, action));
                    }
                }
        );

        ModeManager.getInstance().setOverlayControlListener(new ModeManager.OverlayControlListener() {
            @Override
            public void onStopGamerOverlay(String reason) {
                if (mainHandler != null) {
                    mainHandler.post(() -> stopGamerModeOnly(reason));
                }
            }

            @Override
            public void onStopMouseOverlay(String reason) {
                if (mainHandler != null) {
                    mainHandler.post(() -> stopMouseModeOnly(reason));
                }
            }
        });

        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START_OVERLAY;

        if (!isValidAction(action)) {
            if (gamerFloatingController == null && mouseFloatingController == null) {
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
            if (gamerFloatingController == null && mouseFloatingController == null) {
                stopSelf();
            }
            return START_NOT_STICKY;
        }

        if (!PermissionHelper.hasOverlayPermission(this)) {
            shutdownOverlay();
            return START_NOT_STICKY;
        }
        shutdownInProgress = false;

        boolean wantsMouse = ACTION_START_MOUSE_OVERLAY.equals(action)
                || (intent != null && PANEL_MOUSE.equals(intent.getStringExtra(EXTRA_PANEL_MODE)));

        if (ACTION_TOGGLE_GAMER_TARGETS.equals(action)) {
            if (hostedPanelMode != ActiveMode.ACTIVE_GAMER) {
                launchGamerFloatingPanel();
            }
            onToggleTargets();
            return START_NOT_STICKY;
        }

        if (wantsMouse) {
            launchMouseFloatingPanel();
        } else {
            launchGamerFloatingPanel();
        }
        return START_NOT_STICKY;
    }

    private void launchGamerFloatingPanel() {
        stopMouseModeOnly("Switched to Gamer Mode");
        ModeManager.getInstance().activateGamerMode("Gamer Floating Panel opened");
        hostedPanelMode = ActiveMode.ACTIVE_GAMER;

        boolean running = isAutomationRunning();
        startForegroundCompat(buildNotification(ActiveMode.ACTIVE_GAMER, running));
        ensureGamerFloatingControllerAttached();
        if (preferenceManager.isTargetsVisible() && !moveMarkerActive && !jumpMarkerActive) {
            showTargetMarkers(false);
        }
        attachAccessibilityObserver();
        refreshGamerUi(running);
    }

    private void launchMouseFloatingPanel() {
        stopGamerModeOnly("Switched to Mouse Floating Mode");
        ModeManager.getInstance().activateMouseMode("Mouse Floating Panel opened");
        hostedPanelMode = ActiveMode.ACTIVE_MOUSE;

        startForegroundCompat(buildNotification(ActiveMode.ACTIVE_MOUSE, true));
        attachAccessibilityObserver();

        Point screen = DeviceUtils.getScreenSize(this);
        mouseController.configureDisplay(screen.x, screen.y);
        float initX = preferenceManager.getMouseCursorX(screen.x * 0.5f);
        float initY = preferenceManager.getMouseCursorY(screen.y * 0.5f);
        SessionDuration mouseDuration = preferenceManager.getMouseSessionDuration();
        mouseController.start(
                initX,
                initY,
                preferenceManager.getMouseCursorSpeedStepPx(),
                preferenceManager.isMousePanelMinimized(),
                mouseDuration,
                SystemClock.elapsedRealtime()
        );

        ensureMouseOverlaysAttached(mouseController.getCursorX(), mouseController.getCursorY());
        if (!mouseDuration.isUnlimited() && mainHandler != null) {
            mainHandler.removeCallbacks(mouseTimerRunnable);
            mainHandler.postDelayed(mouseTimerRunnable, TIMER_TICK_MS);
        }
        syncMouseUi(
                mouseController.isActive(),
                mouseController.getCursorX(),
                mouseController.getCursorY(),
                mouseController.getLastAction()
        );
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (gamerFloatingController != null) {
            gamerFloatingController.reclampToScreen();
        }
        if (moveMarker != null) {
            moveMarker.reclampToScreen();
        }
        if (jumpMarker != null) {
            jumpMarker.reclampToScreen();
        }
        if (mouseFloatingController != null) {
            mouseFloatingController.reclampToScreen();
        }
        Point screen = DeviceUtils.getScreenSize(this);
        if (mouseController != null) {
            mouseController.configureDisplay(screen.x, screen.y);
            if (mouseCursorOverlay != null) {
                mouseCursorOverlay.updatePosition(mouseController.getCursorX(), mouseController.getCursorY());
            }
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        cleanupAll();
        if (activeService == this) {
            activeService = null;
        }
        super.onDestroy();
    }

    // ---- GamerFloatingController.Callback ----

    @Override
    public void onToggleStartPause() {
        if (!PermissionHelper.hasOverlayPermission(this)) {
            shutdownOverlay();
            return;
        }
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService == null || !GameAccessibilityService.isConnected()) {
            Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
            refreshGamerUi(false);
            return;
        }
        accessibilityService.setAutomationObserver(this);

        if (accessibilityService.isAutomationRunning()) {
            accessibilityService.pauseAutomation("Paused from floating panel");
            refreshGamerUi(false);
            return;
        }

        if (accessibilityService.isAutomationPaused()) {
            ModeManager.getInstance().activateGamerMode("Resumed from floating panel");
            boolean resumed = accessibilityService.resumeAutomation();
            refreshGamerUi(resumed);
            return;
        }

        if (moveMarkerActive || jumpMarkerActive) {
            persistCurrentTargetCoordinates();
        }

        ModeManager.getInstance().activateGamerMode("Gamer automation started");
        SessionDuration sessionDuration = preferenceManager.getSessionDuration();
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
        String targetPkg = preferenceManager.getTargetGamePackage();
        boolean started = accessibilityService.startGamerAutomation(
                moveX,
                moveY,
                jumpX,
                jumpY,
                targetPkg,
                sessionDuration
        );
        refreshGamerUi(started);
    }

    @Override
    public void onStopGamer() {
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService != null) {
            accessibilityService.stopAutomation("Stopped by user");
        }
        refreshGamerUi(false);
    }

    @Override
    public void onToggleTargets() {
        if (moveMarkerActive || jumpMarkerActive) {
            saveAndHideTargetMarkers();
        } else {
            showTargetMarkers(true);
        }
        refreshGamerUi(isAutomationRunning());
    }

    @Override
    public void onTriggerMove() {
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService == null || !GameAccessibilityService.isConnected()) {
            Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
            return;
        }
        Point screen = DeviceUtils.getScreenSize(this);
        float moveX = moveMarker != null
                ? moveMarker.getCenterScreenX()
                : DeviceUtils.clamp(preferenceManager.getMoveX(screen.x * 0.25f), 0f, Math.max(0f, screen.x - 1f));
        float moveY = moveMarker != null
                ? moveMarker.getCenterScreenY()
                : DeviceUtils.clamp(preferenceManager.getMoveY(screen.y * 0.72f), 0f, Math.max(0f, screen.y - 1f));
        accessibilityService.dispatchSingleMove(moveX, moveY);
    }

    @Override
    public void onTriggerJump() {
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService == null || !GameAccessibilityService.isConnected()) {
            Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
            return;
        }
        Point screen = DeviceUtils.getScreenSize(this);
        float jumpX = jumpMarker != null
                ? jumpMarker.getCenterScreenX()
                : DeviceUtils.clamp(preferenceManager.getJumpX(screen.x * 0.78f), 0f, Math.max(0f, screen.x - 1f));
        float jumpY = jumpMarker != null
                ? jumpMarker.getCenterScreenY()
                : DeviceUtils.clamp(preferenceManager.getJumpY(screen.y * 0.72f), 0f, Math.max(0f, screen.y - 1f));
        accessibilityService.dispatchSingleJump(jumpX, jumpY);
    }

    @Override
    public void onToggleMinimized() {
        boolean next = !preferenceManager.isGamerPanelMinimized();
        preferenceManager.setGamerPanelMinimized(next);
        refreshGamerUi(isAutomationRunning());
    }

    // ---- Mouse Floating Helpers ----

    private void onCursorMoveDelta(float dx, float dy) {
        if (mouseController != null) {
            mouseController.moveCursorBy(dx, dy);
            Point screen = DeviceUtils.getScreenSize(this);
            preferenceManager.saveMouseCursorPosition(
                    mouseController.getCursorX(),
                    mouseController.getCursorY(),
                    Math.max(1f, screen.x),
                    Math.max(1f, screen.y)
            );
        }
    }

    private void onLeftClick() {
        if (mouseController != null) {
            if (!GameAccessibilityService.isConnected()) {
                Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
                return;
            }
            mouseController.leftClick();
        }
    }

    private void onDoubleClick() {
        if (mouseController != null) {
            if (!GameAccessibilityService.isConnected()) {
                Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
                return;
            }
            mouseController.doubleClick();
        }
    }

    private void onRightClick() {
        if (mouseController != null) {
            if (!GameAccessibilityService.isConnected()) {
                Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
                return;
            }
            mouseController.rightClick();
        }
    }

    private void onScrollUp() {
        if (mouseController != null) {
            if (!GameAccessibilityService.isConnected()) {
                Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
                return;
            }
            mouseController.scrollUp();
        }
    }

    private void onScrollDown() {
        if (mouseController != null) {
            if (!GameAccessibilityService.isConnected()) {
                Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
                return;
            }
            mouseController.scrollDown();
        }
    }

    private void onSpeedDelta(int deltaStepPx) {
        if (mouseController != null) {
            int next = MouseFloatingConfig.clampCursorStep(
                    preferenceManager.getMouseCursorSpeedStepPx() + deltaStepPx
            );
            preferenceManager.setMouseCursorSpeedStepPx(next);
            mouseController.setCursorSpeedStepPx(next);
        }
    }

    private void onStopMouseRequested() {
        stopMouseModeOnly("Stopped floating mouse");
        ModeManager.getInstance().deactivateMouse("Stopped floating mouse");
        shutdownOverlay();
    }

    // ---- GameAccessibilityService.AutomationObserver ----

    @Override
    public void onAutomationStateChanged(final boolean running, final int activeMode, final String reason) {
        if (mainHandler == null) {
            return;
        }
        mainHandler.post(() -> {
            if (shutdownInProgress) {
                return;
            }
            if (hostedPanelMode == ActiveMode.ACTIVE_GAMER) {
                refreshGamerUi(running);
            }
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
            if (hostedPanelMode == ActiveMode.ACTIVE_GAMER) {
                refreshGamerUi(false);
            }
            Toast.makeText(this, R.string.toast_accessibility_disconnected, Toast.LENGTH_SHORT).show();
        });
    }

    private void performEmergencyStop() {
        stopGamerTimerLoop();
        stopMouseTimerLoop();
        GameAccessibilityService.triggerEmergencyStop(this, "Emergency stop");
        stopMouseModeOnly("Emergency stop");
        if (gamerFloatingController != null) {
            refreshGamerUi(false);
        }
        ModeManager.getInstance().deactivateGamer("Emergency stop");
        ModeManager.getInstance().deactivateMouse("Emergency stop");
    }

    private static boolean isValidAction(String action) {
        return action == null
                || ACTION_START_OVERLAY.equals(action)
                || ACTION_START_GAMER_OVERLAY.equals(action)
                || ACTION_START_MOUSE_OVERLAY.equals(action)
                || ACTION_TOGGLE_GAMER_TARGETS.equals(action)
                || ACTION_STOP_OVERLAY.equals(action)
                || ACTION_EMERGENCY_STOP.equals(action);
    }

    private void ensureGamerFloatingControllerAttached() {
        if (gamerFloatingController == null) {
            gamerFloatingController = new GamerFloatingController(
                    this,
                    overlayWindowManager,
                    preferenceManager,
                    this
            );
        }
        if (!gamerFloatingController.show()) {
            stopSelf();
        }
    }

    private void ensureMouseOverlaysAttached(float cursorX, float cursorY) {
        if (mouseCursorOverlay == null) {
            mouseCursorOverlay = new MouseCursorOverlay(this, overlayWindowManager, cursorX, cursorY);
        }
        mouseCursorOverlay.show(cursorX, cursorY);

        if (mouseFloatingController == null) {
            mouseFloatingController = new MouseFloatingController(
                    this,
                    overlayWindowManager,
                    preferenceManager,
                    new MouseFloatingController.Callback() {
                        @Override
                        public void onCursorMoveDelta(float dx, float dy) {
                            OverlayService.this.onCursorMoveDelta(dx, dy);
                        }

                        @Override
                        public void onLeftClick() {
                            OverlayService.this.onLeftClick();
                        }

                        @Override
                        public void onDoubleClick() {
                            OverlayService.this.onDoubleClick();
                        }

                        @Override
                        public void onRightClick() {
                            OverlayService.this.onRightClick();
                        }

                        @Override
                        public void onScrollUp() {
                            OverlayService.this.onScrollUp();
                        }

                        @Override
                        public void onScrollDown() {
                            OverlayService.this.onScrollDown();
                        }

                        @Override
                        public void onSpeedDelta(int deltaStepPx) {
                            OverlayService.this.onSpeedDelta(deltaStepPx);
                        }

                        @Override
                        public void onToggleMinimized() {
                            if (mouseController != null) {
                                boolean next = !mouseController.isMinimized();
                                preferenceManager.setMousePanelMinimized(next);
                                mouseController.setMinimized(next);
                            }
                        }

                        @Override
                        public void onStopMouseRequested() {
                            OverlayService.this.onStopMouseRequested();
                        }
                    }
            );
        }
        if (!mouseFloatingController.show()) {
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

    private boolean isAutomationPaused() {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        return service != null && service.isAutomationPaused();
    }

    private void showTargetMarkers(boolean showToast) {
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

        TargetMarker.OnMarkerDragListener dragListener = (marker, cx, cy) -> persistCurrentTargetCoordinates();

        if (moveMarker != null) {
            moveMarker.hide();
        }
        moveMarker = new TargetMarker(this, overlayWindowManager, TargetMarker.Type.MOVE, moveX, moveY);
        moveMarker.setOnMarkerDragListener(dragListener);
        moveMarkerActive = moveMarker.show();

        if (jumpMarker != null) {
            jumpMarker.hide();
        }
        jumpMarker = new TargetMarker(this, overlayWindowManager, TargetMarker.Type.JUMP, jumpX, jumpY);
        jumpMarker.setOnMarkerDragListener(dragListener);
        jumpMarkerActive = jumpMarker.show();

        preferenceManager.setTargetsVisible(moveMarkerActive || jumpMarkerActive);
        broadcastTargetsChanged();
        if (showToast && !preferenceManager.isLowDistractionMode()) {
            Toast.makeText(this, R.string.toast_targets_shown, Toast.LENGTH_SHORT).show();
        }
    }

    private void persistCurrentTargetCoordinates() {
        Point screen = DeviceUtils.getScreenSize(this);
        float mx = moveMarker != null
                ? moveMarker.getCenterScreenX()
                : preferenceManager.getMoveX(screen.x * 0.25f);
        float my = moveMarker != null
                ? moveMarker.getCenterScreenY()
                : preferenceManager.getMoveY(screen.y * 0.72f);
        float jx = jumpMarker != null
                ? jumpMarker.getCenterScreenX()
                : preferenceManager.getJumpX(screen.x * 0.78f);
        float jy = jumpMarker != null
                ? jumpMarker.getCenterScreenY()
                : preferenceManager.getJumpY(screen.y * 0.72f);
        preferenceManager.saveTargets(mx, my, jx, jy, Math.max(1f, screen.x), Math.max(1f, screen.y));
        broadcastTargetsChanged();
    }

    private void saveAndHideTargetMarkers() {
        persistCurrentTargetCoordinates();
        hideTargetMarkersOnly();
        preferenceManager.setTargetsVisible(false);
        broadcastTargetsChanged();
        if (!preferenceManager.isLowDistractionMode()) {
            Toast.makeText(this, R.string.toast_targets_saved, Toast.LENGTH_SHORT).show();
        }
    }

    private void broadcastTargetsChanged() {
        Intent b = new Intent(ACTION_TARGETS_CHANGED);
        b.setPackage(getPackageName());
        try {
            sendBroadcast(b);
        } catch (RuntimeException ignored) {
        }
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
        moveMarkerActive = false;
        jumpMarkerActive = false;
    }

    private void refreshGamerUi(boolean running) {
        AutomationTimer.StatusSnapshot snapshot = GameAccessibilityService.getGlobalStatusSnapshot();
        boolean paused = isAutomationPaused();
        boolean minimized = preferenceManager.isGamerPanelMinimized();
        if (gamerFloatingController != null) {
            gamerFloatingController.updateUi(
                    running,
                    paused,
                    minimized,
                    moveMarkerActive || jumpMarkerActive,
                    snapshot
            );
        }
        if (running) {
            startGamerTimerLoop();
        } else {
            stopGamerTimerLoop();
        }
        updateNotification(ActiveMode.ACTIVE_GAMER, running);
    }

    private void syncMouseUi(boolean active, float cursorX, float cursorY, String lastAction) {
        if (mouseCursorOverlay != null) {
            if (active) {
                mouseCursorOverlay.updatePosition(cursorX, cursorY);
            } else {
                mouseCursorOverlay.hide();
                mouseCursorOverlay = null;
            }
        }
        if (mouseFloatingController != null) {
            mouseFloatingController.updateUi(
                    active,
                    mouseController != null && mouseController.isMinimized(),
                    cursorX,
                    cursorY,
                    mouseController != null ? mouseController.getCursorSpeedStepPx() : 28,
                    lastAction
            );
        }
        Intent b = new Intent(ACTION_MOUSE_STATE_CHANGED);
        b.setPackage(getPackageName());
        b.putExtra(EXTRA_MOUSE_ACTIVE, active);
        b.putExtra(EXTRA_MOUSE_X, cursorX);
        b.putExtra(EXTRA_MOUSE_Y, cursorY);
        b.putExtra(EXTRA_MOUSE_ACTION, lastAction == null ? "" : lastAction);
        try {
            sendBroadcast(b);
        } catch (RuntimeException ignored) {
        }
    }

    private void stopGamerModeOnly(String reason) {
        stopGamerTimerLoop();
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService != null) {
            accessibilityService.stopAutomation(reason);
        }
        hideTargetMarkersOnly();
        if (gamerFloatingController != null) {
            gamerFloatingController.hide();
            gamerFloatingController = null;
        }
        if (hostedPanelMode == ActiveMode.ACTIVE_GAMER) {
            hostedPanelMode = ActiveMode.ACTIVE_NONE;
        }
    }

    private void stopMouseModeOnly(String reason) {
        stopMouseTimerLoop();
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService != null) {
            accessibilityService.cancelMouseGestures();
        }
        if (mouseController != null && mouseController.isActive()) {
            mouseController.stop(reason);
        }
        if (mouseCursorOverlay != null) {
            mouseCursorOverlay.hide();
            mouseCursorOverlay = null;
        }
        if (mouseFloatingController != null) {
            mouseFloatingController.hide();
            mouseFloatingController = null;
        }
        if (hostedPanelMode == ActiveMode.ACTIVE_MOUSE) {
            hostedPanelMode = ActiveMode.ACTIVE_NONE;
        }
    }

    private void startGamerTimerLoop() {
        if (mainHandler == null) {
            return;
        }
        mainHandler.removeCallbacks(gamerTimerRunnable);
        mainHandler.post(gamerTimerRunnable);
    }

    private void stopGamerTimerLoop() {
        if (mainHandler != null) {
            mainHandler.removeCallbacks(gamerTimerRunnable);
        }
    }

    private void stopMouseTimerLoop() {
        if (mainHandler != null) {
            mainHandler.removeCallbacks(mouseTimerRunnable);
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
        stopGamerTimerLoop();
        stopMouseTimerLoop();
        ModeManager.getInstance().deactivateGamer("Overlay closed");
        ModeManager.getInstance().deactivateMouse("Overlay closed");
        GameAccessibilityService.triggerEmergencyStop(this, "Overlay closed");
        GameAccessibilityService accessibilityService = GameAccessibilityService.getInstance();
        if (accessibilityService != null) {
            accessibilityService.setAutomationObserver(null);
        }
        stopMouseModeOnly("Overlay closed");
        hideTargetMarkersOnly();
        if (gamerFloatingController != null) {
            gamerFloatingController.hide();
            gamerFloatingController = null;
        }
        if (overlayWindowManager != null) {
            overlayWindowManager.removeAllViews();
        }
        if (mainHandler != null) {
            mainHandler.removeCallbacksAndMessages(null);
        }
        hostedPanelMode = ActiveMode.ACTIVE_NONE;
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

    private void updateNotification(ActiveMode mode, boolean running) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification(mode, running));
        }
    }

    private Notification buildNotification(ActiveMode activeMode, boolean running) {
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
        if (activeMode == ActiveMode.ACTIVE_MOUSE) {
            bodyRes = running
                    ? R.string.notification_body_mouse_running
                    : R.string.notification_body_mouse_idle;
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
