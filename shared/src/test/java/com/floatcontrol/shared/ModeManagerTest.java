package com.floatcontrol.shared;

import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.modes.ActiveMode;
import com.floatcontrol.shared.modes.ModeManager;
import com.floatcontrol.shared.modes.MouseFloatingConfig;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionTimerConfig;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ModeManagerTest {

    @Test
    public void exposesExactlyTwoOperatingModesAndEnforcesMutualExclusion() {
        // Requirement 1: Exactly two non-idle operating modes exist (Gamer Mode, Mouse Floating Mode)
        int nonIdleModes = 0;
        for (ActiveMode m : ActiveMode.values()) {
            if (m != ActiveMode.ACTIVE_NONE) {
                nonIdleModes++;
            }
        }
        assertEquals(2, nonIdleModes);

        AtomicInteger gamerStops = new AtomicInteger(0);
        AtomicInteger mouseStops = new AtomicInteger(0);

        ModeManager manager = new ModeManager(new ModeManager.LifecycleHooks() {
            @Override
            public void stopGamerMode(String reason) {
                gamerStops.incrementAndGet();
            }

            @Override
            public void stopMouseMode(String reason) {
                mouseStops.incrementAndGet();
            }
        });

        assertEquals(ActiveMode.ACTIVE_NONE, manager.getActiveMode());
        assertFalse(manager.isGamerActive());
        assertFalse(manager.isMouseActive());

        // Activating Gamer Mode must not start Mouse Mode
        manager.activateGamerMode("Start Gamer");
        assertEquals(ActiveMode.ACTIVE_GAMER, manager.getActiveMode());
        assertTrue(manager.isGamerActive());
        assertFalse(manager.isMouseActive());
        assertEquals(0, mouseStops.get());

        // Switching Gamer -> Mouse safely stops Gamer first
        manager.activateMouseMode("Open Mouse");
        assertEquals(ActiveMode.ACTIVE_MOUSE, manager.getActiveMode());
        assertTrue(manager.isMouseActive());
        assertFalse(manager.isGamerActive());
        assertEquals(1, gamerStops.get());

        // Switching Mouse -> Gamer safely stops Mouse first
        manager.activateGamerMode("Back to Gamer");
        assertEquals(ActiveMode.ACTIVE_GAMER, manager.getActiveMode());
        assertEquals(1, mouseStops.get());

        // Emergency Stop halts both idempotently
        manager.emergencyStopAll("E-Stop");
        assertEquals(ActiveMode.ACTIVE_NONE, manager.getActiveMode());
        assertEquals(2, gamerStops.get());
        assertEquals(2, mouseStops.get());
    }

    @Test
    public void mouseConfigStaysIndependentFromGamerTimerConfig() {
        FloatControlConfig gamerConfig = new FloatControlConfig();
        gamerConfig.sessionTimer = new SessionTimerConfig(SessionDuration.Preset.MINUTES_15, 0);

        MouseFloatingConfig mouseConfig = new MouseFloatingConfig();
        assertFalse(mouseConfig.floatingMouseEnabled);
        assertTrue(mouseConfig.mouseSessionTimer.toSessionDuration().isUnlimited());
        assertEquals(4, MouseFloatingConfig.clampCursorStep(1));
        assertEquals(160, MouseFloatingConfig.clampCursorStep(999));
    }
}
