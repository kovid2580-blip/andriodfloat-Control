package com.floatcontrol.modes;

import android.content.Context;
import android.content.Intent;

import com.floatcontrol.service.GameAccessibilityService;
import com.floatcontrol.service.OverlayService;
import com.floatcontrol.shared.modes.ActiveMode;

/**
 * Android application-wide mode coordinator wrapping shared {@link com.floatcontrol.shared.modes.ModeManager}.
 * Guarantees only Gamer Mode OR Mouse Floating Mode owns input/overlay at any time and provides
 * an always-accessible Emergency Stop that halts both modes.
 */
public final class ModeManager {

    private static volatile ModeManager instance;

    private final com.floatcontrol.shared.modes.ModeManager sharedManager;
    private final GamerModeController gamerModeController;
    private volatile OverlayControlListener overlayControlListener;

    public interface OverlayControlListener {
        void onStopGamerOverlay(String reason);

        void onStopMouseOverlay(String reason);
    }

    public static ModeManager getInstance() {
        ModeManager current = instance;
        if (current == null) {
            synchronized (ModeManager.class) {
                current = instance;
                if (current == null) {
                    current = new ModeManager();
                    instance = current;
                }
            }
        }
        return current;
    }

    private ModeManager() {
        this.sharedManager = new com.floatcontrol.shared.modes.ModeManager(
                new com.floatcontrol.shared.modes.ModeManager.LifecycleHooks() {
                    @Override
                    public void stopGamerMode(String reason) {
                        GameAccessibilityService service = GameAccessibilityService.getInstance();
                        if (service != null) {
                            service.stopAutomation(reason);
                        }
                        OverlayControlListener l = overlayControlListener;
                        if (l != null) {
                            l.onStopGamerOverlay(reason);
                        }
                    }

                    @Override
                    public void stopMouseMode(String reason) {
                        GameAccessibilityService service = GameAccessibilityService.getInstance();
                        if (service != null) {
                            service.cancelMouseGestures();
                        }
                        OverlayControlListener l = overlayControlListener;
                        if (l != null) {
                            l.onStopMouseOverlay(reason);
                        }
                    }
                }
        );
        this.gamerModeController = new GamerModeController(this);
    }

    public void setOverlayControlListener(OverlayControlListener listener) {
        this.overlayControlListener = listener;
    }

    public ActiveMode getActiveMode() {
        return sharedManager.getActiveMode();
    }

    public void addListener(com.floatcontrol.shared.modes.ModeManager.ModeChangeListener listener) {
        sharedManager.addListener(listener);
    }

    public void removeListener(com.floatcontrol.shared.modes.ModeManager.ModeChangeListener listener) {
        sharedManager.removeListener(listener);
    }

    public void activateGamerMode(String reason) {
        sharedManager.activateGamerMode(reason);
    }

    public void activateMouseMode(String reason) {
        sharedManager.activateMouseMode(reason);
    }

    public void deactivateGamer(String reason) {
        sharedManager.deactivateMode(ActiveMode.ACTIVE_GAMER, reason);
    }

    public void deactivateMouse(String reason) {
        sharedManager.deactivateMode(ActiveMode.ACTIVE_MOUSE, reason);
    }

    public GamerModeController getGamerModeController() {
        return gamerModeController;
    }

    public void emergencyStopAll(Context context, String reason) {
        String safeReason = (reason == null || reason.isEmpty()) ? "Emergency stop" : reason;
        sharedManager.emergencyStopAll(safeReason);
        GameAccessibilityService.triggerEmergencyStop(context, safeReason);
        if (context != null) {
            Intent stopIntent = new Intent(context, OverlayService.class);
            stopIntent.setAction(OverlayService.ACTION_EMERGENCY_STOP);
            try {
                context.startService(stopIntent);
            } catch (RuntimeException ignored) {
                // Best-effort service notification if overlay service isn't currently running.
            }
        }
    }
}
