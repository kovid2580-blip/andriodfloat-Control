package com.floatcontrol.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;

/**
 * Manages optional PIN lock using random salt, PBKDF2WithHmacSHA256, constant-time hash
 * comparison, Android Keystore AES-256-GCM wrapping, exponential failed-attempt delays,
 * and inactivity timeout locking. Never persists or logs plaintext PINs.
 */
public final class PinManager {

    public static final int MIN_PIN_LENGTH = 4;
    public static final int MAX_PIN_LENGTH = 8;
    public static final int SALT_BYTES = 16;
    public static final int HASH_BITS = 256;
    public static final int PBKDF2_ITERATIONS = 100_000;
    public static final long MAX_LOCKOUT_MS = 60_000L;

    private static final String SECURITY_PREFS_NAME = "float_control_security";
    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String KEY_ALIAS = "FloatControlPinKey";

    public static final String KEY_PIN_ENABLED = "pin_enabled";
    public static final String KEY_PIN_SALT = "pin_salt";
    public static final String KEY_PIN_CIPHERTEXT = "pin_ciphertext";
    public static final String KEY_PIN_IV = "pin_iv";
    public static final String KEY_FAILED_ATTEMPTS = "failed_attempts";
    public static final String KEY_LOCKOUT_UNTIL_WALL_MS = "lockout_until_wall_ms";

    public enum Status {
        SUCCESS,
        INVALID_FORMAT,
        MISMATCH,
        INVALID_PIN,
        LOCKED_OUT,
        CRYPTO_ERROR
    }

    public static final class VerificationResult {
        public final Status status;
        public final long retryAfterMs;
        public final int failedAttempts;

        public VerificationResult(Status status, long retryAfterMs, int failedAttempts) {
            this.status = status;
            this.retryAfterMs = Math.max(0L, retryAfterMs);
            this.failedAttempts = Math.max(0, failedAttempts);
        }
    }

    public interface Clock {
        long currentTimeMillis();

        long elapsedRealtime();
    }

    public interface KeyProtector {
        ProtectedBlob protect(byte[] plaintext) throws GeneralSecurityException;

        byte[] unprotect(byte[] ciphertext, byte[] iv) throws GeneralSecurityException;

        void clearKey();
    }

    public static final class ProtectedBlob {
        public final byte[] ciphertext;
        public final byte[] iv;

        public ProtectedBlob(byte[] ciphertext, byte[] iv) {
            this.ciphertext = ciphertext;
            this.iv = iv;
        }
    }

    private final SharedPreferences securityPrefs;
    private final Clock clock;
    private final KeyProtector keyProtector;
    private final SecureRandom secureRandom;

    private boolean sessionUnlocked;
    private long lastActivityElapsedMs;
    private boolean backgrounded;

    public PinManager(Context context) {
        this(
                context.getApplicationContext().getSharedPreferences(SECURITY_PREFS_NAME, Context.MODE_PRIVATE),
                new AndroidClock(),
                new AndroidKeystoreProtector(),
                new SecureRandom()
        );
    }

    public PinManager(
            SharedPreferences securityPrefs,
            Clock clock,
            KeyProtector keyProtector,
            SecureRandom secureRandom
    ) {
        if (securityPrefs == null || clock == null || keyProtector == null || secureRandom == null) {
            throw new IllegalArgumentException("PinManager dependencies must not be null");
        }
        this.securityPrefs = securityPrefs;
        this.clock = clock;
        this.keyProtector = keyProtector;
        this.secureRandom = secureRandom;
        this.sessionUnlocked = !isPinEnabled();
        this.lastActivityElapsedMs = clock.elapsedRealtime();
    }

    public synchronized boolean isPinEnabled() {
        return securityPrefs.getBoolean(KEY_PIN_ENABLED, false)
                && securityPrefs.contains(KEY_PIN_SALT)
                && securityPrefs.contains(KEY_PIN_CIPHERTEXT);
    }

    public synchronized boolean isUnlocked(long timeoutMs) {
        if (!isPinEnabled()) {
            sessionUnlocked = true;
            return true;
        }
        if (!sessionUnlocked) {
            return false;
        }
        long now = clock.elapsedRealtime();
        if (timeoutMs <= 0L && backgrounded) {
            sessionUnlocked = false;
            return false;
        }
        if (timeoutMs > 0L && (now - lastActivityElapsedMs) >= timeoutMs) {
            sessionUnlocked = false;
            return false;
        }
        return true;
    }

    public synchronized void touchActivity() {
        lastActivityElapsedMs = clock.elapsedRealtime();
        backgrounded = false;
    }

    public synchronized void onAppBackgrounded(long timeoutMs) {
        backgrounded = true;
        if (isPinEnabled() && timeoutMs <= 0L) {
            sessionUnlocked = false;
        }
    }

    public synchronized void lockNow() {
        if (isPinEnabled()) {
            sessionUnlocked = false;
        }
    }

    public synchronized int getFailedAttempts() {
        return Math.max(0, securityPrefs.getInt(KEY_FAILED_ATTEMPTS, 0));
    }

    public synchronized long getRemainingLockoutMs() {
        long lockoutUntil = securityPrefs.getLong(KEY_LOCKOUT_UNTIL_WALL_MS, 0L);
        if (lockoutUntil <= 0L) {
            return 0L;
        }
        long now = clock.currentTimeMillis();
        if (lockoutUntil <= now) {
            return 0L;
        }
        long remaining = lockoutUntil - now;
        if (remaining > MAX_LOCKOUT_MS) {
            // Clamp if system wall clock moved backwards.
            securityPrefs.edit().putLong(KEY_LOCKOUT_UNTIL_WALL_MS, now + MAX_LOCKOUT_MS).apply();
            return MAX_LOCKOUT_MS;
        }
        return remaining;
    }

    public synchronized VerificationResult setupPin(char[] pin, char[] confirmPin) {
        if (!isValidPinFormat(pin) || !isValidPinFormat(confirmPin)) {
            return new VerificationResult(Status.INVALID_FORMAT, 0L, getFailedAttempts());
        }
        if (!constantTimeCharEquals(pin, confirmPin)) {
            return new VerificationResult(Status.MISMATCH, 0L, getFailedAttempts());
        }

        byte[] salt = new byte[SALT_BYTES];
        byte[] derived = null;
        try {
            secureRandom.nextBytes(salt);
            derived = deriveHash(pin, salt);
            ProtectedBlob blob = keyProtector.protect(derived);

            securityPrefs.edit()
                    .putBoolean(KEY_PIN_ENABLED, true)
                    .putString(KEY_PIN_SALT, Base64.getEncoder().encodeToString(salt))
                    .putString(KEY_PIN_CIPHERTEXT, Base64.getEncoder().encodeToString(blob.ciphertext))
                    .putString(KEY_PIN_IV, Base64.getEncoder().encodeToString(blob.iv))
                    .putInt(KEY_FAILED_ATTEMPTS, 0)
                    .putLong(KEY_LOCKOUT_UNTIL_WALL_MS, 0L)
                    .apply();

            sessionUnlocked = true;
            backgrounded = false;
            lastActivityElapsedMs = clock.elapsedRealtime();
            return new VerificationResult(Status.SUCCESS, 0L, 0);
        } catch (GeneralSecurityException e) {
            return new VerificationResult(Status.CRYPTO_ERROR, 0L, getFailedAttempts());
        } finally {
            Arrays.fill(salt, (byte) 0);
            if (derived != null) {
                Arrays.fill(derived, (byte) 0);
            }
        }
    }

    public synchronized VerificationResult verifyPin(char[] pin) {
        if (!isPinEnabled()) {
            sessionUnlocked = true;
            return new VerificationResult(Status.SUCCESS, 0L, 0);
        }

        long remainingLockout = getRemainingLockoutMs();
        if (remainingLockout > 0L) {
            return new VerificationResult(Status.LOCKED_OUT, remainingLockout, getFailedAttempts());
        }

        if (!isValidPinFormat(pin)) {
            return recordFailedAttempt();
        }

        String saltB64 = securityPrefs.getString(KEY_PIN_SALT, null);
        String cipherB64 = securityPrefs.getString(KEY_PIN_CIPHERTEXT, null);
        String ivB64 = securityPrefs.getString(KEY_PIN_IV, null);
        if (saltB64 == null || cipherB64 == null || ivB64 == null) {
            return new VerificationResult(Status.CRYPTO_ERROR, 0L, getFailedAttempts());
        }

        byte[] salt = null;
        byte[] cipherBytes = null;
        byte[] ivBytes = null;
        byte[] expectedHash = null;
        byte[] candidateHash = null;
        try {
            salt = Base64.getDecoder().decode(saltB64);
            cipherBytes = Base64.getDecoder().decode(cipherB64);
            ivBytes = Base64.getDecoder().decode(ivB64);

            expectedHash = keyProtector.unprotect(cipherBytes, ivBytes);
            candidateHash = deriveHash(pin, salt);

            if (constantTimeEquals(expectedHash, candidateHash)) {
                securityPrefs.edit()
                        .putInt(KEY_FAILED_ATTEMPTS, 0)
                        .putLong(KEY_LOCKOUT_UNTIL_WALL_MS, 0L)
                        .apply();
                sessionUnlocked = true;
                backgrounded = false;
                lastActivityElapsedMs = clock.elapsedRealtime();
                return new VerificationResult(Status.SUCCESS, 0L, 0);
            }
            return recordFailedAttempt();
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            return new VerificationResult(Status.CRYPTO_ERROR, 0L, getFailedAttempts());
        } finally {
            wipe(salt);
            wipe(cipherBytes);
            wipe(ivBytes);
            wipe(expectedHash);
            wipe(candidateHash);
        }
    }

    public synchronized VerificationResult disablePin(char[] currentPin) {
        if (!isPinEnabled()) {
            sessionUnlocked = true;
            return new VerificationResult(Status.SUCCESS, 0L, 0);
        }
        VerificationResult verification = verifyPin(currentPin);
        if (verification.status != Status.SUCCESS) {
            return verification;
        }
        securityPrefs.edit()
                .remove(KEY_PIN_ENABLED)
                .remove(KEY_PIN_SALT)
                .remove(KEY_PIN_CIPHERTEXT)
                .remove(KEY_PIN_IV)
                .remove(KEY_FAILED_ATTEMPTS)
                .remove(KEY_LOCKOUT_UNTIL_WALL_MS)
                .apply();
        keyProtector.clearKey();
        sessionUnlocked = true;
        backgrounded = false;
        return new VerificationResult(Status.SUCCESS, 0L, 0);
    }

    public static boolean isValidPinFormat(char[] pin) {
        if (pin == null || pin.length < MIN_PIN_LENGTH || pin.length > MAX_PIN_LENGTH) {
            return false;
        }
        for (char c : pin) {
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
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

    private VerificationResult recordFailedAttempt() {
        int nextAttempts = getFailedAttempts() + 1;
        long delayMs = computeLockoutDelayMs(nextAttempts);
        long lockoutUntil = delayMs > 0L ? (clock.currentTimeMillis() + delayMs) : 0L;
        securityPrefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, nextAttempts)
                .putLong(KEY_LOCKOUT_UNTIL_WALL_MS, lockoutUntil)
                .apply();
        return new VerificationResult(Status.INVALID_PIN, delayMs, nextAttempts);
    }

    private static byte[] deriveHash(char[] pin, byte[] salt) throws GeneralSecurityException {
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

    private static boolean constantTimeCharEquals(char[] a, char[] b) {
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

    private static void wipe(byte[] data) {
        if (data != null) {
            Arrays.fill(data, (byte) 0);
        }
    }

    private static final class AndroidClock implements Clock {
        @Override
        public long currentTimeMillis() {
            return System.currentTimeMillis();
        }

        @Override
        public long elapsedRealtime() {
            return SystemClock.elapsedRealtime();
        }
    }

    private static final class AndroidKeystoreProtector implements KeyProtector {
        private static final int GCM_TAG_BITS = 128;

        @Override
        public ProtectedBlob protect(byte[] plaintext) throws GeneralSecurityException {
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] ciphertext = cipher.doFinal(plaintext);
            return new ProtectedBlob(ciphertext, iv);
        }

        @Override
        public byte[] unprotect(byte[] ciphertext, byte[] iv) throws GeneralSecurityException {
            SecretKey key = getExistingKey();
            if (key == null) {
                throw new GeneralSecurityException("Keystore key missing");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return cipher.doFinal(ciphertext);
        }

        @Override
        public void clearKey() {
            try {
                KeyStore keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER);
                keyStore.load(null);
                if (keyStore.containsAlias(KEY_ALIAS)) {
                    keyStore.deleteEntry(KEY_ALIAS);
                }
            } catch (Exception ignored) {
                // Best-effort keystore alias cleanup.
            }
        }

        private SecretKey getOrCreateKey() throws GeneralSecurityException {
            SecretKey existing = getExistingKey();
            if (existing != null) {
                return existing;
            }
            KeyGenerator keyGenerator =
                    KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
            )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build();
            keyGenerator.init(spec);
            return keyGenerator.generateKey();
        }

        private SecretKey getExistingKey() throws GeneralSecurityException {
            try {
                KeyStore keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER);
                keyStore.load(null);
                KeyStore.Entry entry = keyStore.getEntry(KEY_ALIAS, null);
                if (entry instanceof KeyStore.SecretKeyEntry) {
                    return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
                }
                return null;
            } catch (java.io.IOException e) {
                throw new GeneralSecurityException("Failed to load AndroidKeyStore", e);
            }
        }
    }
}
