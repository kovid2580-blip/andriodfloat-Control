package com.floatcontrol;

import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.automation.GamerController;
import com.floatcontrol.automation.KeepAwakeController;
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
    private KeepAwakeController keepAwakeController;
    private boolean keepScreenOnFlag;

    @Before
    public void setUp() {
        scheduler = new FakeAutomationHarness.FakeScheduler();
        executor = new FakeAutomationHarness.FakeGestureExecutor();
        gamerController = new GamerController(executor, scheduler, scheduler);
        keepAwakeController = new KeepAwakeController(executor, scheduler, scheduler);
        keepScreenOnFlag = false;
    }

    @Test
    public void runningTimerAndMode1CountdownTrackDeadlineAndResetOnRestart() {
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

        // While gesture sequence is executing -> EXECUTING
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

        // Next cycle scheduled at 60,000ms
        assertFalse(gamerController.isExecutingSequence());
        assertEquals("60s", AutomationTimer.formatCountdownSeconds(gamerController.getNextActionRemainingMs()));

        scheduler.advanceBy(18_000L);
        assertEquals("42s", AutomationTimer.formatCountdownSeconds(gamerController.getNextActionRemainingMs()));
        assertEquals("00:00:18", AutomationTimer.formatRunningTime(gamerController.getElapsedMs()));

        // Stop and restart -> elapsed timer resets cleanly
        gamerController.stop("Stopped");
        assertEquals(0L, gamerController.getElapsedMs());
        assertEquals("STOPPED", AutomationTimer.formatNextAction(false, false, 0L, scheduler.elapsedRealtime()));

        scheduler.advanceBy(5_000L);
        assertTrue(gamerController.start(300f, 800f, 900f, 750f));
        assertEquals("00:00:00", AutomationTimer.formatRunningTime(gamerController.getElapsedMs()));
    }

    @Test
    public void mode2CountdownUses30SecondInterval() {
        KeepAwakeController.KeepAwakeHost host = keepOn -> keepScreenOnFlag = keepOn;
        assertTrue(keepAwakeController.start(host));
        assertTrue(keepScreenOnFlag);

        assertEquals("30s", AutomationTimer.formatCountdownSeconds(keepAwakeController.getNextActionRemainingMs()));
        scheduler.advanceBy(12_000L);
        assertEquals("18s", AutomationTimer.formatCountdownSeconds(keepAwakeController.getNextActionRemainingMs()));
        assertEquals("00:00:12", AutomationTimer.formatRunningTime(keepAwakeController.getElapsedMs()));
    }

    @Test
    public void emergencyStopClearsBothControllersWithoutPinAndIsIdempotent() throws Exception {
        // Lock PIN manager to verify Emergency Stop works while PIN is locked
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

        // Start Mode 1 and leave gesture in-flight
        assertTrue(gamerController.start(300f, 800f, 900f, 750f));
        scheduler.advanceBy(0L);
        assertTrue(gamerController.isGestureInFlight());

        // Start Mode 2 as well (simulating direct controller invocation)
        KeepAwakeController.KeepAwakeHost host = keepOn -> keepScreenOnFlag = keepOn;
        assertTrue(keepAwakeController.start(host));

        // Emergency stop must succeed without PIN and cancel everything
        gamerController.emergencyStop("Emergency stop");
        keepAwakeController.emergencyStop("Emergency stop");
        // Repeated emergency stops are idempotent and never crash
        gamerController.emergencyStop("Emergency stop");
        keepAwakeController.emergencyStop("Emergency stop");

        assertFalse(gamerController.isRunning());
        assertFalse(gamerController.isGestureInFlight());
        assertFalse(gamerController.isExecutingSequence());
        assertFalse(keepAwakeController.isRunning());
        assertFalse(keepAwakeController.isGestureInFlight());
        assertFalse(keepScreenOnFlag);
        assertEquals(0, scheduler.pendingCount());

        // Late gesture completion after emergency stop must not restart automation
        executor.dispatched.get(0).callback.onCompleted();
        scheduler.advanceBy(65_000L);
        assertFalse(gamerController.isRunning());
        assertEquals(1, executor.dispatched.size());
    }
}
