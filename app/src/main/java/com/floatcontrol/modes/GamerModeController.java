package com.floatcontrol.modes;

import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.service.GameAccessibilityService;
import com.floatcontrol.shared.timers.SessionDuration;

/**
 * Coordinates Android Gamer Mode lifecycle (Move and Jump automation, Pause/Resume/Stop,
 * Gamer session timer, and strict isolation from Mouse Floating Mode).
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
        modeManager.activateGamerMode("Gamer Mode started");
        return service.startGamerAutomation(moveX, moveY, jumpX, jumpY, targetPkg, sessionDuration);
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

    public boolean triggerMoveOnce(float x, float y) {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        return service != null && service.dispatchSingleMove(x, y);
    }

    public boolean triggerJumpOnce(float x, float y) {
        GameAccessibilityService service = GameAccessibilityService.getInstance();
        return service != null && service.dispatchSingleJump(x, y);
    }
}
