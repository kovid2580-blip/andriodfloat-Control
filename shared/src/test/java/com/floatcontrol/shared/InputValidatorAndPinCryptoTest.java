package com.floatcontrol.shared;

import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.security.PinCryptoPolicy;
import com.floatcontrol.shared.validation.InputValidator;

import org.junit.Test;

import java.security.SecureRandom;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class InputValidatorAndPinCryptoTest {

    @Test
    public void validatesCoordinatesPinFormatAndLockTimeouts() {
        assertTrue(InputValidator.isValidCoordinate(100f, 0f, 1080f));
        assertFalse(InputValidator.isValidCoordinate(-1f, 0f, 1080f));
        assertFalse(InputValidator.isValidCoordinate(Float.NaN, 0f, 1080f));
        assertFalse(InputValidator.isValidCoordinate(1200f, 0f, 1080f));

        assertEquals(0L, InputValidator.clampLockTimeoutMs(-50L));
        assertEquals(FloatControlConfig.MAX_LOCK_TIMEOUT_MS, InputValidator.clampLockTimeoutMs(9_999_999L));
        assertEquals("com.example.game", InputValidator.sanitizeIdentifier("  com.example.game  "));
        assertTrue(InputValidator.isValidPinFormat("4829".toCharArray()));
        assertFalse(InputValidator.isValidPinFormat("12".toCharArray()));
    }

    @Test
    public void derivesPbkdf2HashesAndComparesInConstantTime() throws Exception {
        SecureRandom sr = new SecureRandom();
        byte[] salt1 = PinCryptoPolicy.generateSalt(sr);
        byte[] salt2 = PinCryptoPolicy.generateSalt(sr);
        assertFalse(Arrays.equals(salt1, salt2));

        byte[] hashA = PinCryptoPolicy.deriveHash("4829".toCharArray(), salt1);
        byte[] hashB = PinCryptoPolicy.deriveHash("4829".toCharArray(), salt1);
        byte[] hashWrong = PinCryptoPolicy.deriveHash("4820".toCharArray(), salt1);

        assertTrue(PinCryptoPolicy.constantTimeEquals(hashA, hashB));
        assertFalse(PinCryptoPolicy.constantTimeEquals(hashA, hashWrong));

        assertEquals(0L, PinCryptoPolicy.computeLockoutDelayMs(1));
        assertEquals(0L, PinCryptoPolicy.computeLockoutDelayMs(2));
        assertEquals(5_000L, PinCryptoPolicy.computeLockoutDelayMs(3));
        assertEquals(15_000L, PinCryptoPolicy.computeLockoutDelayMs(4));
        assertEquals(30_000L, PinCryptoPolicy.computeLockoutDelayMs(5));
        assertEquals(60_000L, PinCryptoPolicy.computeLockoutDelayMs(6));
    }
}
