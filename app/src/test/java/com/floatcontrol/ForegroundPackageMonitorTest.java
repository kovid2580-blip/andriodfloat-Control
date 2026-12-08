package com.floatcontrol;

import com.floatcontrol.service.GameAccessibilityService;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class ForegroundPackageMonitorTest {

    private static final String OWN_PKG = "com.floatcontrol";
    private static final String MAIN_ACT = "com.floatcontrol.MainActivity";

    @Test
    public void ignoresOwnOverlayWindowsAndTracksExternalPackage() {
        GameAccessibilityService.ForegroundPackageMonitor monitor =
                new GameAccessibilityService.ForegroundPackageMonitor(OWN_PKG, MAIN_ACT);

        monitor.startSession("com.example.game");
        assertNull(monitor.onWindowStateChanged(OWN_PKG, "android.widget.LinearLayout", true));
        assertNull(monitor.getLastExternalPackage());

        assertNull(monitor.onWindowStateChanged("com.example.game", "GameActivity", true));
        assertEquals("com.example.game", monitor.getLastExternalPackage());

        String stopReason = monitor.onWindowStateChanged("com.android.launcher", "Launcher", true);
        assertNotNull(stopReason);
    }

    @Test
    public void autoDetectedModeAdoptsFirstExternalGameAndStopsOnSwitch() {
        GameAccessibilityService.ForegroundPackageMonitor monitor =
                new GameAccessibilityService.ForegroundPackageMonitor(OWN_PKG, MAIN_ACT);

        monitor.startSession("");
        assertNull(monitor.onWindowStateChanged(OWN_PKG, "OverlayView", true));
        assertNull(monitor.onWindowStateChanged("com.game.one", "Main", true));
        assertNull(monitor.onWindowStateChanged("com.game.one", "Popup", true));

        String stopReason = monitor.onWindowStateChanged("com.other.app", "OtherActivity", true);
        assertNotNull(stopReason);
    }

    @Test
    public void returningToMainActivityAfterGameEnteredStopsAutomation() {
        GameAccessibilityService.ForegroundPackageMonitor monitor =
                new GameAccessibilityService.ForegroundPackageMonitor(OWN_PKG, MAIN_ACT);

        monitor.startSession("com.example.game");
        // Before entering the game, settings window does not prematurely block
        assertNull(monitor.onWindowStateChanged(OWN_PKG, MAIN_ACT, true));

        // Enter game, then return to FloatControl MainActivity
        assertNull(monitor.onWindowStateChanged("com.example.game", "GameActivity", true));
        assertNotNull(monitor.onWindowStateChanged(OWN_PKG, MAIN_ACT, true));
    }

    @Test
    public void clearingSessionAllowsCleanRestartWithNewTargetPackage() {
        GameAccessibilityService.ForegroundPackageMonitor monitor =
                new GameAccessibilityService.ForegroundPackageMonitor(OWN_PKG, MAIN_ACT);

        monitor.startSession("com.game.first");
        assertNull(monitor.onWindowStateChanged("com.game.first", "Main", true));
        monitor.clearSession();

        // When not running, switching apps does not trigger a stop reason
        assertNull(monitor.onWindowStateChanged("com.game.second", "Main", false));

        // Restarting session with a new package tracks the new package cleanly
        monitor.startSession("com.game.second");
        assertNull(monitor.onWindowStateChanged("com.game.second", "Main", true));
        assertNotNull(monitor.onWindowStateChanged("com.game.first", "Main", true));
    }
}
