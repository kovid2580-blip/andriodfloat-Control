package com.floatcontrol;

import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.automation.GamerController;
import com.floatcontrol.modes.MouseModeController;
import com.floatcontrol.security.PinManager;

import org.junit.Before;
import org.junit.Test;

import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AutomationTimerAndEmergencyStopTest {

    private FakeAutomationHarness.FakeScheduler scheduler;
    private FakeAutomationHarness.FakeGestureExecutor executor;
    private GamerController gamerController;
    private MouseModeController mouseController;

    @Before
    public void setUp() {
        scheduler = new FakeAutomationHarness.FakeScheduler();
        executor = new FakeAutomationHarness.FakeGestureExecutor();
        gamerController = new GamerController(executor, scheduler, scheduler);
        mouseController = new MouseModeController(new MouseModeController.GestureBridge() {
            @Override
            public boolean dispatchLeftClick(float x, float y) {
                return executor.dispatchTap(x, y, 45L, null);
            }

            @Override
            public boolean dispatchDoubleClick(float x, float y) {
                return executor.dispatchTap(x, y, 40L, null);
            }

            @Override
            public boolean dispatchRightClick(float x, float y) {
                return executor.dispatchTap(x, y, 600L, null);
            }

            @Override
            public boolean dispatchScroll(float x, float y, float deltaY) {
                return executor.dispatchSwipe(x, y, x, Math.max(0f, y - deltaY), 220L, null);
            }
        }, null);
    }

    @Test
    public void runningTimerAndGamerCountdownTrackDeadlineAndResetOnRestart() {
        assertEquals("00:00:00", AutomationTimer.formatRunningTime(gamerController.getElapsedMs()));
        assertEquals(
                AutomationTimer.STATE_STOPPED,
                AutomationTimer.formatNextAction(
                        gamerController.isRunning(),
                        gamerController.isExecutingSequence(),
                        gamerController.getNextActionDeadlineElapsedMs(),
                        scheduler.elapsedRealtime()
                )
        );

        assertTrue(gamerController.start(300f, 800f, 900f, 750f));
        scheduler.advanceBy(0L);

        assertTrue(gamerController.isExecutingSequence());
        assertEquals(
                AutomationTimer.STATE_EXECUTING,
                AutomationTimer.formatNextAction(
                        true,
                        gamerController.isExecutingSequence(),
                        gamerController.getNextActionDeadlineElapsedMs(),
                        scheduler.elapsedRealtime()
                )
        );

        // Complete MOVE -> 150ms -> JUMP -> complete JUMP
        executor.dispatched.get(0).callback.onCompleted();
        scheduler.advanceBy(150L);
        executor.dispatched.get(1).callback.onCompleted();

        assertFalse(gamerController.isExecutingSequence());
        assertEquals("60s", AutomationTimer.formatCountdownSeconds(gamerController.getNextActionRemainingMs()));

        scheduler.advanceBy(18_000L);
        assertEquals("42s", AutomationTimer.formatCountdownSeconds(gamerController.getNextActionRemainingMs()));
        assertEquals("00:00:18", AutomationTimer.formatRunningTime(gamerController.getElapsedMs()));

        gamerController.stop("Stopped");
        assertEquals(0L, gamerController.getElapsedMs());
        assertEquals("STOPPED", AutomationTimer.formatNextAction(false, false, 0L, scheduler.elapsedRealtime()));

        scheduler.advanceBy(5_000L);
        assertTrue(gamerController.start(300f, 800f, 900f, 750f));
        assertEquals("00:00:00", AutomationTimer.formatRunningTime(gamerController.getElapsedMs()));
    }

    @Test
    public void emergencyStopClearsBothModesWithoutPinAndIsIdempotent() throws Exception {
        KeyGenerator gen = KeyGenerator.getInstance("AES");
        gen.init(256);
        final SecretKey key = gen.generateKey();
        PinManager pinManager = new PinManager(
                new FakeAutomationHarness.InMemorySharedPreferences(),
                new PinManager.Clock() {
                    @Override
                    public long currentTimeMillis() {
                        return 1_000_000L;
                    }

                    @Override
                    public long elapsedRealtime() {
                        return scheduler.elapsedRealtime();
                    }
                },
                new PinManager.KeyProtector() {
                    @Override
                    public PinManager.ProtectedBlob protect(byte[] plaintext) throws java.security.GeneralSecurityException {
                        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                        c.init(Cipher.ENCRYPT_MODE, key);
                        return new PinManager.ProtectedBlob(c.doFinal(plaintext), c.getIV());
                    }

                    @Override
                    public byte[] unprotect(byte[] ciphertext, byte[] iv) throws java.security.GeneralSecurityException {
                        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                        c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
                        return c.doFinal(ciphertext);
                    }

                    @Override
                    public void clearKey() {
                    }
                },
                new SecureRandom()
        );
        pinManager.setupPin("1234".toCharArray(), "1234".toCharArray());
        pinManager.lockNow();
        assertFalse(pinManager.isUnlocked(60_000L));

        assertTrue(gamerController.start(300f, 800f, 900f, 750f));
        scheduler.advanceBy(0L);
        assertTrue(gamerController.isGestureInFlight());

        assertTrue(mouseController.start(200f, 300f, 28, false, null, scheduler.elapsedRealtime()));

        // Emergency stop succeeds while PIN is locked and halts both modes idempotently
        gamerController.emergencyStop("Emergency stop");
        mouseController.emergencyStop("Emergency stop");
        gamerController.emergencyStop("Emergency stop");
        mouseController.emergencyStop("Emergency stop");

        assertFalse(gamerController.isRunning());
        assertFalse(gamerController.isGestureInFlight());
        assertFalse(gamerController.isExecutingSequence());
        assertFalse(mouseController.isActive());
        assertEquals(0, scheduler.pendingCount());

        // Late gesture completion after emergency stop must not restart automation
        executor.dispatched.get(0).callback.onCompleted();
        scheduler.advanceBy(65_000L);
        assertFalse(gamerController.isRunning());
        assertEquals(1, executor.dispatched.size());
    }
}
