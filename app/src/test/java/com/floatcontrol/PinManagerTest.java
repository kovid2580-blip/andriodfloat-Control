package com.floatcontrol;

import com.floatcontrol.security.PinManager;

import org.junit.Before;
import org.junit.Test;

import java.security.SecureRandom;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class PinManagerTest {

    private FakeAutomationHarness.InMemorySharedPreferences securityPrefs;
    private FakeClock clock;
    private InMemoryAesProtector protector;
    private PinManager pinManager;

    @Before
    public void setUp() throws Exception {
        securityPrefs = new FakeAutomationHarness.InMemorySharedPreferences();
        clock = new FakeClock();
        protector = new InMemoryAesProtector();
        pinManager = new PinManager(securityPrefs, clock, protector, new SecureRandom());
    }

    @Test
    public void pinCreationConfirmationAndVerificationWork() {
        assertFalse(pinManager.isPinEnabled());
        assertTrue(pinManager.isUnlocked(60_000L));

        // Invalid format rejected
        assertEquals(
                PinManager.Status.INVALID_FORMAT,
                pinManager.setupPin("12".toCharArray(), "12".toCharArray()).status
        );
        assertEquals(
                PinManager.Status.INVALID_FORMAT,
                pinManager.setupPin("12a4".toCharArray(), "12a4".toCharArray()).status
        );

        // Mismatch rejected
        assertEquals(
                PinManager.Status.MISMATCH,
                pinManager.setupPin("1234".toCharArray(), "1235".toCharArray()).status
        );
        assertFalse(pinManager.isPinEnabled());

        // Valid creation
        assertEquals(
                PinManager.Status.SUCCESS,
                pinManager.setupPin("482910".toCharArray(), "482910".toCharArray()).status
        );
        assertTrue(pinManager.isPinEnabled());

        // Verify no plaintext PIN is persisted anywhere in SharedPreferences
        for (Map.Entry<String, ?> entry : securityPrefs.getAll().entrySet()) {
            assertFalse(String.valueOf(entry.getValue()).contains("482910"));
        }

        // Lock and verify incorrect vs correct PIN
        pinManager.lockNow();
        assertFalse(pinManager.isUnlocked(60_000L));

        assertEquals(
                PinManager.Status.INVALID_PIN,
                pinManager.verifyPin("000000".toCharArray()).status
        );
        assertFalse(pinManager.isUnlocked(60_000L));

        assertEquals(
                PinManager.Status.SUCCESS,
                pinManager.verifyPin("482910".toCharArray()).status
        );
        assertTrue(pinManager.isUnlocked(60_000L));
    }

    @Test
    public void saltAndCiphertextAreUniqueAcrossSetups() throws Exception {
        FakeAutomationHarness.InMemorySharedPreferences prefsA =
                new FakeAutomationHarness.InMemorySharedPreferences();
        FakeAutomationHarness.InMemorySharedPreferences prefsB =
                new FakeAutomationHarness.InMemorySharedPreferences();

        PinManager pmA = new PinManager(prefsA, clock, new InMemoryAesProtector(), new SecureRandom());
        PinManager pmB = new PinManager(prefsB, clock, new InMemoryAesProtector(), new SecureRandom());

        assertEquals(
                PinManager.Status.SUCCESS,
                pmA.setupPin("2468".toCharArray(), "2468".toCharArray()).status
        );
        assertEquals(
                PinManager.Status.SUCCESS,
                pmB.setupPin("2468".toCharArray(), "2468".toCharArray()).status
        );

        assertNotEquals(
                prefsA.getString(PinManager.KEY_PIN_SALT, ""),
                prefsB.getString(PinManager.KEY_PIN_SALT, "")
        );
        assertNotEquals(
                prefsA.getString(PinManager.KEY_PIN_CIPHERTEXT, ""),
                prefsB.getString(PinManager.KEY_PIN_CIPHERTEXT, "")
        );
    }

    @Test
    public void failedAttemptsTriggerIncreasingDelaysAndResetOnSuccess() {
        assertEquals(
                PinManager.Status.SUCCESS,
                pinManager.setupPin("1357".toCharArray(), "1357".toCharArray()).status
        );
        pinManager.lockNow();

        // Attempt 1 & 2: 0s delay
        assertEquals(0L, pinManager.verifyPin("0001".toCharArray()).retryAfterMs);
        assertEquals(0L, pinManager.verifyPin("0002".toCharArray()).retryAfterMs);

        // Attempt 3: 5s lockout
        PinManager.VerificationResult third = pinManager.verifyPin("0003".toCharArray());
        assertEquals(PinManager.Status.INVALID_PIN, third.status);
        assertEquals(5_000L, third.retryAfterMs);

        // Immediate attempt (even with correct PIN) is blocked by lockout
        PinManager.VerificationResult blocked = pinManager.verifyPin("1357".toCharArray());
        assertEquals(PinManager.Status.LOCKED_OUT, blocked.status);
        assertTrue(blocked.retryAfterMs > 0L);

        // Advance past 5s lockout -> attempt 4 fails -> 15s lockout
        clock.advanceMs(5_000L);
        PinManager.VerificationResult fourth = pinManager.verifyPin("0004".toCharArray());
        assertEquals(PinManager.Status.INVALID_PIN, fourth.status);
        assertEquals(15_000L, fourth.retryAfterMs);

        // Advance past 15s lockout -> correct PIN succeeds and resets counter
        clock.advanceMs(15_000L);
        PinManager.VerificationResult ok = pinManager.verifyPin("1357".toCharArray());
        assertEquals(PinManager.Status.SUCCESS, ok.status);
        assertEquals(0, pinManager.getFailedAttempts());
    }

    @Test
    public void inactivityTimeoutAndDisableRequirePin() {
        assertEquals(
                PinManager.Status.SUCCESS,
                pinManager.setupPin("9090".toCharArray(), "9090".toCharArray()).status
        );

        assertTrue(pinManager.isUnlocked(30_000L));
        clock.advanceMs(29_999L);
        assertTrue(pinManager.isUnlocked(30_000L));

        clock.advanceMs(1L);
        assertFalse(pinManager.isUnlocked(30_000L));

        // Disable requires valid current PIN
        assertEquals(
                PinManager.Status.INVALID_PIN,
                pinManager.disablePin("1111".toCharArray()).status
        );
        assertTrue(pinManager.isPinEnabled());

        assertEquals(
                PinManager.Status.SUCCESS,
                pinManager.disablePin("9090".toCharArray()).status
        );
        assertFalse(pinManager.isPinEnabled());
    }

    @Test
    public void constantTimeEqualsHandlesMatchMismatchAndDifferentLengths() {
        assertTrue(PinManager.constantTimeEquals(new byte[]{1, 2, 3}, new byte[]{1, 2, 3}));
        assertFalse(PinManager.constantTimeEquals(new byte[]{1, 2, 3}, new byte[]{1, 2, 4}));
        assertFalse(PinManager.constantTimeEquals(new byte[]{1, 2, 3}, new byte[]{1, 2}));
        assertFalse(PinManager.constantTimeEquals(null, new byte[]{1}));
    }

    private static final class FakeClock implements PinManager.Clock {
        private long wallMs = 1_700_000_000_000L;
        private long elapsedMs = 10_000L;

        void advanceMs(long delta) {
            wallMs += delta;
            elapsedMs += delta;
        }

        @Override
        public long currentTimeMillis() {
            return wallMs;
        }

        @Override
        public long elapsedRealtime() {
            return elapsedMs;
        }
    }

    private static final class InMemoryAesProtector implements PinManager.KeyProtector {
        private SecretKey key;

        InMemoryAesProtector() throws Exception {
            KeyGenerator gen = KeyGenerator.getInstance("AES");
            gen.init(256);
            this.key = gen.generateKey();
        }

        @Override
        public PinManager.ProtectedBlob protect(byte[] plaintext) throws java.security.GeneralSecurityException {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            return new PinManager.ProtectedBlob(cipher.doFinal(plaintext), cipher.getIV());
        }

        @Override
        public byte[] unprotect(byte[] ciphertext, byte[] iv) throws java.security.GeneralSecurityException {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            return cipher.doFinal(ciphertext);
        }

        @Override
        public void clearKey() {
            // Keep key regeneratable if re-enabled in test.
        }
    }
}
