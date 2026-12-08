package com.floatcontrol.shared.security;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Arrays;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Shared cryptographic PIN policy: random salt generation, PBKDF2WithHmacSHA256
 * key derivation, constant-time byte/char comparisons, buffer wiping, and
 * increasing failed-attempt lockout delays.
 */
public final class PinCryptoPolicy {

    public static final int SALT_BYTES = 16;
    public static final int HASH_BITS = 256;
    public static final int PBKDF2_ITERATIONS = 100_000;
    public static final long MAX_LOCKOUT_MS = 60_000L;

    private PinCryptoPolicy() {
    }

    public static byte[] generateSalt(SecureRandom secureRandom) {
        byte[] salt = new byte[SALT_BYTES];
        secureRandom.nextBytes(salt);
        return salt;
    }

    public static byte[] deriveHash(char[] pin, byte[] salt) throws GeneralSecurityException {
        if (pin == null || salt == null || salt.length == 0) {
            throw new GeneralSecurityException("Invalid PIN or salt");
        }
        PBEKeySpec spec = new PBEKeySpec(pin, salt, PBKDF2_ITERATIONS, HASH_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return factory.generateSecret(spec).getEncoded();
        } catch (InvalidKeySpecException e) {
            throw new GeneralSecurityException("Failed to derive PIN hash", e);
        } finally {
            spec.clearPassword();
        }
    }

    public static boolean constantTimeEquals(byte[] a, byte[] b) {
        if (a == null || b == null) {
            return false;
        }
        int diff = a.length ^ b.length;
        int len = Math.min(a.length, b.length);
        for (int i = 0; i < len; i++) {
            diff |= (a[i] ^ b[i]);
        }
        return diff == 0;
    }

    public static boolean constantTimeCharEquals(char[] a, char[] b) {
        if (a == null || b == null) {
            return false;
        }
        int diff = a.length ^ b.length;
        int len = Math.min(a.length, b.length);
        for (int i = 0; i < len; i++) {
            diff |= (a[i] ^ b[i]);
        }
        return diff == 0;
    }

    public static long computeLockoutDelayMs(int failedAttempts) {
        if (failedAttempts <= 2) {
            return 0L;
        }
        switch (failedAttempts) {
            case 3:
                return 5_000L;
            case 4:
                return 15_000L;
            case 5:
                return 30_000L;
            default:
                return MAX_LOCKOUT_MS;
        }
    }

    public static void wipe(byte[] data) {
        if (data != null) {
            Arrays.fill(data, (byte) 0);
        }
    }

    public static void wipe(char[] data) {
        if (data != null) {
            Arrays.fill(data, (char) 0);
        }
    }
}
