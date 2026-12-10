package com.floatcontrol.desktop.modes;

import com.floatcontrol.desktop.automation.DesktopAutomationService;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.timers.AutomationTimerCalculator;
import com.floatcontrol.shared.timers.SessionDuration;

/**
 * Windows Gamer Mode controller managing gaming automation loops (Random Bounce / Keep-Awake),
 * Pause/Resume/Stop, Gamer session timers, and strict isolation from Mouse Floating Mode.
 */
public final class DesktopGamerModeController {

    private final DesktopConfigStore configStore;
    private final DesktopAutomationService automationService;
    private final DesktopModeManager modeManager;

    public DesktopGamerModeController(
            DesktopConfigStore configStore,
            DesktopAutomationService automationService,
            DesktopModeManager modeManager
    ) {
        this.configStore = configStore;
        this.automationService = automationService;
        this.modeManager = modeManager;
    }

    public boolean isRunning() {
        return automationService.isRunning();
    }

    public boolean isPaused() {
        return automationService.isPaused();
    }

    public AutomationTimerCalculator.StatusSnapshot getStatusSnapshot() {
        return automationService.getStatusSnapshot();
    }

    public void addListener(DesktopAutomationService.Listener listener) {
        automationService.addListener(listener);
    }

    public boolean start() {
        modeManager.activateGamerMode("Gamer Mode started");
        FloatControlConfig cfg = configStore.getConfig();
        SessionDuration sessionDuration = configStore.getSessionDuration();
        if (cfg.selectedMode == FloatControlConfig.MODE_KEEP_AWAKE) {
            return automationService.startKeepAwakeMicroCursor(cfg.lowDistractionMode, sessionDuration);
        }
        return automationService.startRandomBounce(
                cfg.bounceSpeedPx,
                cfg.bounceRandomness,
                cfg.bounceMarginPx,
                cfg.multiMonitorEnabled,
                cfg.lowDistractionMode,
                configStore.isUseCustomStartPosition(),
                configStore.getCustomStartX(),
                configStore.getCustomStartY(),
                sessionDuration
        );
    }

    public boolean pause(String reason) {
        return automationService.pause(reason);
    }

    public boolean resume() {
        modeManager.activateGamerMode("Gamer Mode resumed");
        return automationService.resume();
    }

    public void stop(String reason) {
        automationService.stop(reason);
        modeManager.deactivateGamer(reason);
    }

    public void emergencyStop(String reason) {
        automationService.emergencyStop(reason);
    }
}
