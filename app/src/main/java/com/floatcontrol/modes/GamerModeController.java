package com.floatcontrol.modes;

import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.service.GameAccessibilityService;
import com.floatcontrol.shared.timers.SessionDuration;

/**
 * Coordinates Android Gamer Mode lifecycle, pause/resume, session status snapshots,
 * and strict isolation from Mouse Floating Mode.
 */
public final class GamerModeController {

    private final ModeManager modeManager;

    public GamerModeController(ModeManager modeManager) {
        this.modeManager = modeManager;
    }

    public boolean isRunning() {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        return service != null && service.isAutomationRunning();
    }

    public boolean isPaused() {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        return service != null && service.isAutomationPaused();
    }

    public AutomationTimer.StatusSnapshot getStatusSnapshot() {
        return GameAccessibilityService.getGlobalStatusSnapshot();
    }

    public boolean startAvatar(
            float moveX,
            float moveY,
            float jumpX,
            float jumpY,
            String targetPkg,
            SessionDuration sessionDuration
    ) {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        if (service == null || !GameAccessibilityService.isConnected()) {
            return false;
        }
        modeManager.activateGamerMode("Gamer Avatar started");
        return service.startGamerAutomation(moveX, moveY, jumpX, jumpY, targetPkg, sessionDuration);
    }

    public boolean startRandomBounce(
            float screenW,
            float screenH,
            float speedPxPerSec,
            float randomness,
            float marginPx,
            String targetPkg,
            SessionDuration sessionDuration
    ) {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        if (service == null || !GameAccessibilityService.isConnected()) {
            return false;
        }
        modeManager.activateGamerMode("Gamer Random Bounce started");
        return service.startRandomBounceAutomation(
                screenW,
                screenH,
                speedPxPerSec,
                randomness,
                marginPx,
                targetPkg,
                sessionDuration
        );
    }

    public boolean startKeepAwake(
            com.floatcontrol.automation.KeepAwakeController.KeepAwakeHost host,
            SessionDuration sessionDuration
    ) {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        if (service == null || !GameAccessibilityService.isConnected()) {
            return false;
        }
        modeManager.activateGamerMode("Gamer Keep-Awake started");
        return service.startKeepAwakeAutomation(host, sessionDuration);
    }

    public boolean pause(String reason) {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        return service != null && service.pauseAutomation(reason);
    }

    public boolean resume() {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        if (service == null || !GameAccessibilityService.isConnected()) {
            return false;
        }
        modeManager.activateGamerMode("Gamer Mode resumed");
        return service.resumeAutomation();
    }

    public void stop(String reason) {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        if (service != null) {
            service.stopAutomation(reason);
        }
        modeManager.deactivateGamer("Gamer Mode stopped");
    }
}
