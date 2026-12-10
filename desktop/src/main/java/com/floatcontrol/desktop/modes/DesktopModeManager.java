package com.floatcontrol.desktop.modes;

import com.floatcontrol.desktop.automation.DesktopAutomationService;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.desktop.windows.MouseAdapter;
import com.floatcontrol.shared.modes.ActiveMode;
import com.floatcontrol.shared.modes.ModeManager;

/**
 * Windows coordinator wrapping shared {@link ModeManager} so Gamer Mode and Mouse Floating Mode
 * remain strictly mutually exclusive and Emergency Stop halts both idempotently without PIN.
 */
public final class DesktopModeManager {

    private final ModeManager sharedManager;
    private DesktopGamerModeController gamerController;
    private DesktopMouseModeController mouseController;

    public interface UiHooks {
        void onHideGamerFloating();

        void onHideMouseFloating();
    }

    private UiHooks uiHooks;

    public DesktopModeManager(
            DesktopConfigStore configStore,
            DesktopAutomationService automationService,
            MouseAdapter mouseAdapter,
            DesktopMouseModeController.BoundsResolver boundsResolver
    ) {
        this.sharedManager = new ModeManager(new ModeManager.LifecycleHooks() {
            @Override
            public void stopGamerMode(String reason) {
                if (gamerController != null) {
                    automationService.stop(reason);
                }
                if (uiHooks != null) {
                    uiHooks.onHideGamerFloating();
                }
            }

            @Override
            public void stopMouseMode(String reason) {
                if (mouseController != null) {
                    mouseController.emergencyStop(reason);
                }
                if (uiHooks != null) {
                    uiHooks.onHideMouseFloating();
                }
            }
        });
        this.gamerController = new DesktopGamerModeController(configStore, automationService, this);
        this.mouseController = new DesktopMouseModeController(mouseAdapter, configStore, boundsResolver, this);
    }

    public void setUiHooks(UiHooks uiHooks) {
        this.uiHooks = uiHooks;
    }

    public DesktopGamerModeController getGamerController() {
        return gamerController;
    }

    public DesktopMouseModeController getMouseController() {
        return mouseController;
    }

    public ActiveMode getActiveMode() {
        return sharedManager.getActiveMode();
    }

    public void addListener(ModeManager.ModeChangeListener listener) {
        sharedManager.addListener(listener);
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

    public void emergencyStopAll(String reason) {
        sharedManager.emergencyStopAll(reason);
        gamerController.emergencyStop(reason);
        mouseController.emergencyStop(reason);
    }
}
