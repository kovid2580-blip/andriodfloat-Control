package com.floatcontrol;

import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.modes.MouseModeController;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionTimerConfig;
import com.floatcontrol.storage.PreferenceManager;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MouseModeAndSeparationTest {

    @Test
    public void mouseModeDispatchesOnlyMouseOperationsClampsBoundsAndStopsCleanly() {
        List<String> events = new ArrayList<>();
        MouseModeController.GestureBridge bridge = new MouseModeController.GestureBridge() {
            @Override
            public boolean dispatchLeftClick(float x, float y) {
                events.add("LCLICK@" + Math.round(x) + "," + Math.round(y));
                return true;
            }

            @Override
            public boolean dispatchDoubleClick(float x, float y) {
                events.add("DCLICK@" + Math.round(x) + "," + Math.round(y));
                return true;
            }

            @Override
            public boolean dispatchRightClick(float x, float y) {
                events.add("RCLICK@" + Math.round(x) + "," + Math.round(y));
                return true;
            }

            @Override
            public boolean dispatchScroll(float x, float y, float deltaY) {
                events.add("SCROLL:" + Math.round(deltaY));
                return true;
            }
        };

        MouseModeController controller = new MouseModeController(bridge, null);
        controller.configureDisplay(1080f, 1920f);
        assertFalse(controller.isActive());

        // Start mouse mode independently (Unlimited default, speed 40)
        assertTrue(controller.start(500f, 600f, 40, false, SessionDuration.unlimited(), 1_000L));
        assertTrue(controller.isActive());

        controller.moveCursorDirection(1, -1); // +40, -40
        assertEquals(540f, controller.getCursorX(), 0.01f);
        assertEquals(560f, controller.getCursorY(), 0.01f);

        assertTrue(controller.leftClick());
        assertTrue(controller.doubleClick());
        assertTrue(controller.rightClick());
        assertTrue(controller.scrollUp());
        assertTrue(controller.scrollDown());

        assertEquals(5, events.size());
        assertEquals("LCLICK@540,560", events.get(0));
        assertEquals("DCLICK@540,560", events.get(1));
        assertEquals("RCLICK@540,560", events.get(2));
        assertEquals("SCROLL:-360", events.get(3));
        assertEquals("SCROLL:360", events.get(4));

        // Minimize / expand toggle
        controller.setMinimized(true);
        assertTrue(controller.isMinimized());
        controller.setMinimized(false);
        assertFalse(controller.isMinimized());

        // Unlimited mouse session never expires after hours
        assertFalse(controller.isTimedExpired(1_000L + 10_000_000L));

        // Clamping within screen bounds
        controller.moveCursorBy(5000f, 5000f);
        assertEquals(1079f, controller.getCursorX(), 0.01f);
        assertEquals(1919f, controller.getCursorY(), 0.01f);

        // Emergency stop halts mouse gestures
        controller.emergencyStop("E-STOP");
        assertFalse(controller.isActive());
        assertFalse(controller.leftClick());
    }

    @Test
    public void mousePreferencesDoNotInheritGamerSessionTimer() {
        FakeAutomationHarness.InMemorySharedPreferences prefs =
                new FakeAutomationHarness.InMemorySharedPreferences();
        PreferenceManager pm = new PreferenceManager(prefs);

        // Set Gamer session timer to 15 minutes
        pm.setSessionTimerConfig(new SessionTimerConfig(SessionDuration.Preset.MINUTES_15, 0));
        assertEquals(15, pm.getSessionDuration().getMinutes());

        // Mouse session timer stays Unlimited independently
        assertTrue(pm.getMouseSessionDuration().isUnlimited());

        pm.setMouseCursorSpeedStepPx(64);
        assertEquals(64, pm.getMouseCursorSpeedStepPx());
        pm.saveMousePanelPosition(120, 240);
        assertTrue(pm.hasMousePanelPosition());
        assertEquals(120, pm.getMousePanelX(0));
        assertEquals(240, pm.getMousePanelY(0));

        // Paused snapshot formats PAUSED cleanly
        AutomationTimer.StatusSnapshot pausedSnap = new AutomationTimer.StatusSnapshot(
                false, true, PreferenceManager.MODE_GAMER, false, 45_000L, 0L, true, 0L, null
        );
        assertEquals(AutomationTimer.STATE_PAUSED, pausedSnap.getFormattedNextAction());
        assertEquals("00:00:45", pausedSnap.getFormattedRunningTime());
    }

    @Test
    public void gamerTargetsStayIsolatedFromMouseFloatingOperations() {
        FakeAutomationHarness.InMemorySharedPreferences prefs =
                new FakeAutomationHarness.InMemorySharedPreferences();
        PreferenceManager pm = new PreferenceManager(prefs);
        assertTrue(pm.saveTargets(310f, 700f, 920f, 720f, 1080f, 1920f));
        pm.setTargetsVisible(true);

        MouseModeController.GestureBridge bridge = new MouseModeController.GestureBridge() {
            @Override
            public boolean dispatchLeftClick(float x, float y) {
                return true;
            }

            @Override
            public boolean dispatchDoubleClick(float x, float y) {
                return true;
            }

            @Override
            public boolean dispatchRightClick(float x, float y) {
                return true;
            }

            @Override
            public boolean dispatchScroll(float x, float y, float deltaY) {
                return true;
            }
        };
        MouseModeController mouseController = new MouseModeController(bridge, null);
        mouseController.configureDisplay(1080f, 1920f);
        assertTrue(mouseController.start(500f, 500f, 32, false, SessionDuration.unlimited(), 2_000L));
        mouseController.moveCursorBy(60f, -40f);
        pm.saveMouseCursorPosition(mouseController.getCursorX(), mouseController.getCursorY(), 1080f, 1920f);
        mouseController.stop("Done");

        assertEquals(310f, pm.getMoveX(0f), 0.01f);
        assertEquals(700f, pm.getMoveY(0f), 0.01f);
        assertEquals(920f, pm.getJumpX(0f), 0.01f);
        assertEquals(720f, pm.getJumpY(0f), 0.01f);
        assertTrue(pm.isTargetsVisible());
        assertEquals(560f, pm.getMouseCursorX(0f), 0.01f);
    }
}
