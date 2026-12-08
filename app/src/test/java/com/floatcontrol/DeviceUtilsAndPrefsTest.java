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
    public void preferenceManagerValidatesCoordinatesAndRejectsInvalidValues() {
        FakeAutomationHarness.InMemorySharedPreferences prefs =
                new FakeAutomationHarness.InMemorySharedPreferences();
        PreferenceManager pm = new PreferenceManager(prefs);

        assertEquals(PreferenceManager.MODE_GAMER_AVATAR, pm.getSelectedMode());
        assertFalse(pm.hasSavedTargets());

        pm.setSelectedMode(PreferenceManager.MODE_KEEP_AWAKE);
        assertEquals(PreferenceManager.MODE_KEEP_AWAKE, pm.getSelectedMode());

        pm.setSelectedMode(999);
        assertEquals(PreferenceManager.MODE_GAMER_AVATAR, pm.getSelectedMode());

        // Reject negative, NaN, Infinite, and out-of-range coordinates
        assertFalse(pm.saveTargets(-1f, 200f, 300f, 400f, 1080f, 1920f));
        assertFalse(pm.saveTargets(100f, Float.NaN, 300f, 400f, 1080f, 1920f));
        assertFalse(pm.saveTargets(100f, 200f, Float.POSITIVE_INFINITY, 400f, 1080f, 1920f));
        assertFalse(pm.saveTargets(1200f, 200f, 300f, 400f, 1080f, 1920f));
        assertFalse(pm.hasSavedTargets());

        // Persist valid coordinates
        assertTrue(pm.saveTargets(120.5f, 450.25f, 900f, 1200f, 1080f, 1920f));
        assertTrue(pm.hasSavedTargets());
        assertEquals(120.5f, pm.getMoveX(0f), 0.01f);
        assertEquals(450.25f, pm.getMoveY(0f), 0.01f);
        assertEquals(900f, pm.getJumpX(0f), 0.01f);
        assertEquals(1200f, pm.getJumpY(0f), 0.01f);

        // Subsequent invalid save must NOT overwrite valid saved coordinates
        assertFalse(pm.saveTargets(-5f, 100f, 100f, 100f, 1080f, 1920f));
        assertEquals(120.5f, pm.getMoveX(0f), 0.01f);

        pm.setTargetGamePackage("  com.example.game  ");
        assertEquals("com.example.game", pm.getTargetGamePackage());

        pm.savePillPosition(42, 128);
        pm.savePillPosition(-5, 10); // rejected
        assertTrue(pm.hasPillPosition());
        assertEquals(42, pm.getPillX(0));
        assertEquals(128, pm.getPillY(0));

        pm.setPinLockTimeoutMs(300_000L);
        assertEquals(300_000L, pm.getPinLockTimeoutMs());

        // Random Bounce mode and tuning persistence + clamping
        pm.setSelectedMode(PreferenceManager.MODE_KEEP_AWAKE);
        pm.setSelectedMode(PreferenceManager.MODE_RANDOM_BOUNCE);
        assertEquals(PreferenceManager.MODE_RANDOM_BOUNCE, pm.getSelectedMode());
        assertEquals(PreferenceManager.MODE_KEEP_AWAKE, pm.getLastNonBounceMode());

        pm.setBounceSpeedPx(5000f);
        assertEquals(1600f, pm.getBounceSpeedPx(), 0.01f);
        pm.setBounceSpeedPx(10f);
        assertEquals(80f, pm.getBounceSpeedPx(), 0.01f);
        pm.setBounceRandomness(2.5f);
        assertEquals(1f, pm.getBounceRandomness(), 0.01f);
        pm.setBounceRandomness(-0.5f);
        assertEquals(0f, pm.getBounceRandomness(), 0.01f);

        // Session duration defaults to Unlimited and remains Unlimited across reload/clear
        assertTrue(pm.getSessionDuration().isUnlimited());
        pm.setSessionTimerConfig(new SessionTimerConfig(SessionDuration.Preset.MINUTES_30, 0));
        PreferenceManager reloadedPm = new PreferenceManager(prefs);
        assertEquals(30, reloadedPm.getSessionDuration().getMinutes());
        reloadedPm.clearAllConfiguration();
        assertTrue(new PreferenceManager(prefs).getSessionDuration().isUnlimited());

        // Verify no sensitive PIN/hash/password keys exist in config preferences
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            assertFalse(entry.getKey().contains("salt"));
            assertFalse(entry.getKey().contains("ciphertext"));
            assertFalse(entry.getKey().contains("password"));
        }
    }
}
