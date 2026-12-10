package com.floatcontrol.desktop;

import com.floatcontrol.desktop.automation.DesktopAutomationService;
import com.floatcontrol.desktop.modes.DesktopModeManager;
import com.floatcontrol.desktop.modes.DesktopMouseModeController;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.desktop.windows.MouseAdapter;
import com.floatcontrol.shared.modes.ActiveMode;
import com.floatcontrol.shared.movement.MovementBounds;
import com.floatcontrol.shared.timers.AutomationTimerCalculator;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionTimerConfig;
import com.floatcontrol.shared.timers.TimeSource;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DesktopModeSeparationTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void switchingBetweenGamerAndMouseEnforcesMutualExclusionAndEmergencyStop() {
        Path cfgFile = tempFolder.getRoot().toPath().resolve("config.properties");
        DesktopConfigStore store = new DesktopConfigStore(cfgFile);
        store.setSessionTimerConfig(new SessionTimerConfig(SessionDuration.Preset.MINUTES_30, 0));

        FakeMouseAdapter mouse = new FakeMouseAdapter();
        AtomicLong clock = new AtomicLong(10_000L);
        TimeSource time = clock::get;
        DesktopAutomationService automation = new DesktopAutomationService(
                mouse,
                (multi, margin) -> MovementBounds.ofSize(1920f, 1080f, margin),
                time
        );
        DesktopModeManager modeManager = new DesktopModeManager(
                store,
                automation,
                mouse,
                (multi, margin) -> MovementBounds.ofSize(1920f, 1080f, margin)
        );
        AtomicInteger gamerUiHidden = new AtomicInteger();
        AtomicInteger mouseUiHidden = new AtomicInteger();
        modeManager.setUiHooks(new DesktopModeManager.UiHooks() {
            @Override
            public void onHideGamerFloating() {
                gamerUiHidden.incrementAndGet();
            }

            @Override
            public void onHideMouseFloating() {
                mouseUiHidden.incrementAndGet();
            }
        });

        assertEquals(ActiveMode.ACTIVE_NONE, modeManager.getActiveMode());

        // Start Gamer Mode (mouse must stay inactive)
        assertTrue(modeManager.getGamerController().start());
        assertEquals(ActiveMode.ACTIVE_GAMER, modeManager.getActiveMode());
        assertTrue(modeManager.getGamerController().isRunning());
        assertFalse(modeManager.getMouseController().isActive());

        // Manual Move & Jump triggers execute Move swipe and Jump click
        modeManager.getGamerController().triggerMoveNow();
        modeManager.getGamerController().triggerJumpNow();
        assertTrue(mouse.actions.contains("SWIPE:400,650->400,500"));
        assertTrue(mouse.actions.contains("L@1100,650"));

        // Switch to Mouse Mode -> stops Gamer Mode first
        assertTrue(modeManager.getMouseController().start());
        assertEquals(ActiveMode.ACTIVE_MOUSE, modeManager.getActiveMode());
        assertFalse(modeManager.getGamerController().isRunning());
        assertTrue(modeManager.getMouseController().isActive());
        assertEquals(1, gamerUiHidden.get());

        // Mouse session timer stays Unlimited independently of Gamer Mode's 30-min timer
        assertTrue(store.getMouseSessionDuration().isUnlimited());

        // Perform real mouse clicks, double click, right click, and scroll
        DesktopMouseModeController mc = modeManager.getMouseController();
        mc.setCursorSpeedStepPx(50);
        mc.moveCursorDirection(1, 0);
        mc.leftClick();
        mc.doubleClick();
        mc.rightClick();
        mc.scrollUp();
        mc.scrollDown();
        assertTrue(mouse.actions.contains("L@250,200"));
        assertTrue(mouse.actions.contains("2X@250,200"));
        assertTrue(mouse.actions.contains("R@250,200"));
        assertTrue(mouse.actions.contains("SCR:-3"));
        assertTrue(mouse.actions.contains("SCR:3"));

        // Switch back to Gamer Mode -> stops Mouse Mode cleanly
        assertTrue(modeManager.getGamerController().start());
        assertEquals(ActiveMode.ACTIVE_GAMER, modeManager.getActiveMode());
        assertFalse(mc.isActive());
        assertEquals(1, mouseUiHidden.get());

        // Pause Gamer Mode -> retains elapsed offset & PAUSED status, Resume restarts cleanly
        clock.addAndGet(15_000L);
        assertTrue(modeManager.getGamerController().pause("Pause test"));
        AutomationTimerCalculator.StatusSnapshot pausedSnap = modeManager.getGamerController().getStatusSnapshot();
        assertTrue(pausedSnap.paused);
        assertEquals("00:00:15", pausedSnap.getFormattedRunningTime());
        assertEquals(AutomationTimerCalculator.STATE_PAUSED, pausedSnap.getFormattedNextAction());

        assertTrue(modeManager.getGamerController().resume());
        assertTrue(modeManager.getGamerController().isRunning());

        // Emergency stop halts everything idempotently
        modeManager.emergencyStopAll("Emergency");
        assertEquals(ActiveMode.ACTIVE_NONE, modeManager.getActiveMode());
        assertFalse(modeManager.getGamerController().isRunning());
        assertFalse(modeManager.getGamerController().isPaused());
        assertFalse(mc.isActive());
    }

    @Test
    public void desktopTargetVisibilityAndCoordinatesPersistIndependentlyOfMouseMode() {
        Path cfgFile = tempFolder.getRoot().toPath().resolve("targets.properties");
        DesktopConfigStore store = new DesktopConfigStore(cfgFile);

        assertFalse(store.isGamerTargetsVisible());
        assertTrue(store.setGamerTargets(320f, 540f, 1250f, 620f));
        store.setGamerTargetsVisible(true);

        // Out-of-bounds or NaN target coordinates must be rejected safely
        assertFalse(store.setGamerTargets(-20000f, 540f, 1250f, 620f));
        assertFalse(store.setGamerTargets(320f, Float.NaN, 1250f, 620f));

        DesktopConfigStore reloaded = new DesktopConfigStore(cfgFile);
        assertTrue(reloaded.isGamerTargetsVisible());
        assertEquals(320f, reloaded.getConfig().gamerMoveX, 0.01f);
        assertEquals(540f, reloaded.getConfig().gamerMoveY, 0.01f);
        assertEquals(1250f, reloaded.getConfig().gamerJumpX, 0.01f);
        assertEquals(620f, reloaded.getConfig().gamerJumpY, 0.01f);

        FakeMouseAdapter mouse = new FakeMouseAdapter();
        DesktopAutomationService automation = new DesktopAutomationService(
                mouse,
                (multi, margin) -> MovementBounds.ofSize(1920f, 1080f, margin)
        );
        DesktopModeManager modeManager = new DesktopModeManager(
                reloaded,
                automation,
                mouse,
                (multi, margin) -> MovementBounds.ofSize(1920f, 1080f, margin)
        );

        modeManager.getGamerController().triggerMoveNow();
        modeManager.getGamerController().triggerJumpNow();
        assertTrue(mouse.actions.contains("SWIPE:320,540->320,390"));
        assertTrue(mouse.actions.contains("L@1250,620"));

        // Switching to Mouse Mode and moving cursor leaves Gamer targets untouched
        assertTrue(modeManager.getMouseController().start());
        modeManager.getMouseController().moveCursorDirection(1, 1);
        reloaded.saveMousePanelPosition(180, 260);
        assertEquals(320f, reloaded.getConfig().gamerMoveX, 0.01f);
        assertEquals(1250f, reloaded.getConfig().gamerJumpX, 0.01f);
        assertTrue(reloaded.isGamerTargetsVisible());
    }

    private static final class FakeMouseAdapter implements MouseAdapter {
        final List<String> actions = new ArrayList<>();
        int x = 200;
        int y = 200;

        @Override
        public void moveMouse(int x, int y) {
            this.x = x;
            this.y = y;
        }

        @Override
        public int[] getCursorPosition() {
            return new int[]{x, y};
        }

        @Override
        public void leftClick(int x, int y) {
            actions.add("L@" + x + "," + y);
        }

        @Override
        public void doubleClick(int x, int y) {
            actions.add("2X@" + x + "," + y);
        }

        @Override
        public void rightClick(int x, int y) {
            actions.add("R@" + x + "," + y);
        }

        @Override
        public void scrollAt(int x, int y, int wheelAmount) {
            actions.add("SCR:" + wheelAmount);
        }

        @Override
        public void swipeDrag(int startX, int startY, int endX, int endY, long durationMs) {
            actions.add("SWIPE:" + startX + "," + startY + "->" + endX + "," + endY);
        }
    }
}
