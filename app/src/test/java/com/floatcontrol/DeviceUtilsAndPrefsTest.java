package com.floatcontrol;

import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionTimerConfig;
import com.floatcontrol.storage.PreferenceManager;
import com.floatcontrol.utils.DeviceUtils;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DeviceUtilsAndPrefsTest {

    @Test
    public void clampBoundsWorkForNormalAndInvertedRanges() {
        assertEquals(50f, DeviceUtils.clamp(50f, 0f, 100f), 0.01f);
        assertEquals(0f, DeviceUtils.clamp(-10f, 0f, 100f), 0.01f);
        assertEquals(100f, DeviceUtils.clamp(150f, 0f, 100f), 0.01f);
        assertEquals(10f, DeviceUtils.clamp(5f, 10f, 5f), 0.01f);

        assertEquals(50, DeviceUtils.clampInt(50, 0, 100));
        assertEquals(0, DeviceUtils.clampInt(-3, 0, 100));
        assertEquals(100, DeviceUtils.clampInt(200, 0, 100));
        assertEquals(10, DeviceUtils.clampInt(5, 10, 5));
    }

    @Test
    public void preferenceManagerValidatesCoordinatesTimersAndModeSeparation() {
        FakeAutomationHarness.InMemorySharedPreferences prefs =
                new FakeAutomationHarness.InMemorySharedPreferences();
        PreferenceManager pm = new PreferenceManager(prefs);

        assertFalse(pm.hasSavedTargets());

        // Reject negative, NaN, Infinite, and out-of-range coordinates
        assertFalse(pm.saveTargets(-1f, 200f, 300f, 400f, 1080f, 1920f));
        assertFalse(pm.saveTargets(100f, Float.NaN, 300f, 400f, 1080f, 1920f));
        assertFalse(pm.saveTargets(100f, 200f, Float.POSITIVE_INFINITY, 400f, 1080f, 1920f));
        assertFalse(pm.saveTargets(1200f, 200f, 300f, 400f, 1080f, 1920f));
        assertFalse(pm.hasSavedTargets());

        // Persist valid Move & Jump coordinates
        assertTrue(pm.saveTargets(120.5f, 450.25f, 900f, 1200f, 1080f, 1920f));
        assertTrue(pm.hasSavedTargets());
        assertEquals(120.5f, pm.getMoveX(0f), 0.01f);
        assertEquals(450.25f, pm.getMoveY(0f), 0.01f);
        assertEquals(900f, pm.getJumpX(0f), 0.01f);
        assertEquals(1200f, pm.getJumpY(0f), 0.01f);

        assertFalse(pm.saveTargets(-5f, 100f, 100f, 100f, 1080f, 1920f));
        assertEquals(120.5f, pm.getMoveX(0f), 0.01f);

        pm.setTargetGamePackage("  com.example.game  ");
        assertEquals("com.example.game", pm.getTargetGamePackage());

        pm.savePillPosition(42, 128);
        pm.savePillPosition(-5, 10);
        assertTrue(pm.hasPillPosition());
        assertEquals(42, pm.getPillX(0));
        assertEquals(128, pm.getPillY(0));

        pm.setGamerPanelMinimized(true);
        assertTrue(pm.isGamerPanelMinimized());

        pm.setPinLockTimeoutMs(300_000L);
        assertEquals(300_000L, pm.getPinLockTimeoutMs());

        // Gamer timer defaults to Unlimited and Mouse timer does not inherit Gamer timer
        assertTrue(pm.getSessionDuration().isUnlimited());
        pm.setSessionTimerConfig(new SessionTimerConfig(SessionDuration.Preset.MINUTES_30, 0));
        PreferenceManager reloadedPm = new PreferenceManager(prefs);
        assertEquals(30, reloadedPm.getSessionDuration().getMinutes());
        assertTrue(reloadedPm.getMouseSessionDuration().isUnlimited());

        // Independent mouse speed clamping
        reloadedPm.setMouseCursorSpeedStepPx(999);
        assertEquals(160, reloadedPm.getMouseCursorSpeedStepPx());
        reloadedPm.setMouseCursorSpeedStepPx(1);
        assertEquals(4, reloadedPm.getMouseCursorSpeedStepPx());

        reloadedPm.clearAllConfiguration();
        assertTrue(new PreferenceManager(prefs).getSessionDuration().isUnlimited());

        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            assertFalse(entry.getKey().contains("salt"));
            assertFalse(entry.getKey().contains("ciphertext"));
            assertFalse(entry.getKey().contains("password"));
        }
    }

    @Test
    public void targetVisibilityPreferencePersistsAcrossRestartsAndKeepsSavedCoordinates() {
        FakeAutomationHarness.InMemorySharedPreferences prefs =
                new FakeAutomationHarness.InMemorySharedPreferences();
        PreferenceManager pm = new PreferenceManager(prefs);

        assertFalse(pm.isTargetsVisible());
        assertTrue(pm.saveTargets(220f, 640f, 880f, 640f, 1080f, 1920f));
        pm.setTargetsVisible(true);

        PreferenceManager reloaded = new PreferenceManager(prefs);
        assertTrue(reloaded.isTargetsVisible());
        assertEquals(220f, reloaded.getMoveX(0f), 0.01f);
        assertEquals(640f, reloaded.getMoveY(0f), 0.01f);
        assertEquals(880f, reloaded.getJumpX(0f), 0.01f);
        assertEquals(640f, reloaded.getJumpY(0f), 0.01f);

        // Hiding target markers keeps saved coordinates intact
        reloaded.setTargetsVisible(false);
        assertFalse(new PreferenceManager(prefs).isTargetsVisible());
        assertTrue(new PreferenceManager(prefs).hasSavedTargets());
        assertEquals(220f, new PreferenceManager(prefs).getMoveX(0f), 0.01f);

        reloaded.clearAllConfiguration();
        assertFalse(new PreferenceManager(prefs).isTargetsVisible());
        assertFalse(new PreferenceManager(prefs).hasSavedTargets());
    }
}
