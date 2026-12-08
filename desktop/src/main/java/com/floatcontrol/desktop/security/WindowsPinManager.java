package com.floatcontrol.desktop.security;

import com.floatcontrol.desktop.windows.WindowsDpapiProtector;
import com.floatcontrol.desktop.windows.WindowsPlatformInfo;
import com.floatcontrol.shared.security.PinCryptoPolicy;
import com.floatcontrol.shared.timers.TimeSource;
import com.floatcontrol.shared.validation.InputValidator;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Properties;

/**
 * Windows PIN protection using shared PinCryptoPolicy (random salt + PBKDF2WithHmacSHA256 +
 * constant-time comparison + increasing failed-attempt delays) wrapped with Windows DPAPI
 * (CurrentUser scope). Never stores or logs plaintext PINs.
 */
public final class WindowsPinManager {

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

    private static final String KEY_PIN_ENABLED = "pin_enabled";
    private static final String KEY_PIN_SALT = "pin_salt";
    private static final String KEY_PIN_BLOB = "pin_dpapi_blob";
    private static final String KEY_FAILED_ATTEMPTS = "failed_attempts";
    private static final String KEY_LOCKOUT_UNTIL_WALL_MS = "lockout_until_wall_ms";

    private final Path securityFile;
    private final TimeSource timeSource;
    private final WindowsDpapiProtector.DataProtector dataProtector;
    private final SecureRandom secureRandom;
    private final Properties state = new Properties();

    private boolean sessionUnlocked;
    private long lastActivityElapsedMs;
    private boolean minimizedOrInactive;

    public WindowsPinManager() {
        this(
                WindowsPlatformInfo.getAppDataDirectory().resolve("security.properties"),
                () -> System.nanoTime() / 1_000_000L,
                WindowsDpapiProtector.createDefault(),
                new SecureRandom()
        );
    }

    public WindowsPinManager(
            Path securityFile,
            TimeSource timeSource,
            WindowsDpapiProtector.DataProtector dataProtector,
            SecureRandom secureRandom
    ) {
        if (securityFile == null || timeSource == null || dataProtector == null || secureRandom == null) {
            throw new IllegalArgumentException("WindowsPinManager dependencies must not be null");
        }
        this.securityFile = securityFile;
        this.timeSource = timeSource;
        this.dataProtector = dataProtector;
        this.secureRandom = secureRandom;
        loadState();
        this.sessionUnlocked = !isPinEnabled();
        this.lastActivityElapsedMs = timeSource.elapsedRealtimeMs();
    }

    public String getProtectionBackendName() {
        return dataProtector.getBackendName();
    }

    public synchronized boolean isPinEnabled() {
        return Boolean.parseBoolean(state.getProperty(KEY_PIN_ENABLED, "false"))
                && state.containsKey(KEY_PIN_SALT)
                && state.containsKey(KEY_PIN_BLOB);
    }

    public synchronized boolean isUnlocked(long timeoutMs) {
        if (!isPinEnabled()) {
            sessionUnlocked = true;
            return true;
        }
        if (!sessionUnlocked) {
            return false;
        }
        if (timeoutMs <= 0L && minimizedOrInactive) {
            sessionUnlocked = false;
            return false;
        }
        long now = timeSource.elapsedRealtimeMs();
        if (timeoutMs > 0L && (now - lastActivityElapsedMs) >= timeoutMs) {
            sessionUnlocked = false;
            return false;
        }
        return true;
    }

    public synchronized void touchActivity() {
        lastActivityElapsedMs = timeSource.elapsedRealtimeMs();
        minimizedOrInactive = false;
    }

    public synchronized void onWindowDeactivated(long timeoutMs) {
        minimizedOrInactive = true;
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
        try {
            return Math.max(0, Integer.parseInt(state.getProperty(KEY_FAILED_ATTEMPTS, "0")));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public synchronized long getRemainingLockoutMs() {
        long lockoutUntil;
        try {
            lockoutUntil = Long.parseLong(state.getProperty(KEY_LOCKOUT_UNTIL_WALL_MS, "0"));
        } catch (NumberFormatException e) {
            return 0L;
        }
        if (lockoutUntil <= 0L) {
            return 0L;
        }
        long now = timeSource.currentTimeMillis();
        if (lockoutUntil <= now) {
            return 0L;
        }
        long remaining = lockoutUntil - now;
        if (remaining > PinCryptoPolicy.MAX_LOCKOUT_MS) {
            state.setProperty(KEY_LOCKOUT_UNTIL_WALL_MS, Long.toString(now + PinCryptoPolicy.MAX_LOCKOUT_MS));
            saveState();
            return PinCryptoPolicy.MAX_LOCKOUT_MS;
        }
        return remaining;
    }

    public synchronized VerificationResult setupPin(char[] pin, char[] confirmPin) {
        if (!InputValidator.isValidPinFormat(pin) || !InputValidator.isValidPinFormat(confirmPin)) {
            return new VerificationResult(Status.INVALID_FORMAT, 0L, getFailedAttempts());
        }
        if (!PinCryptoPolicy.constantTimeCharEquals(pin, confirmPin)) {
            return new VerificationResult(Status.MISMATCH, 0L, getFailedAttempts());
        }

        byte[] salt = PinCryptoPolicy.generateSalt(secureRandom);
        byte[] derived = null;
        byte[] protectedBlob = null;
        try {
            derived = PinCryptoPolicy.deriveHash(pin, salt);
            protectedBlob = dataProtector.protect(derived);

            state.setProperty(KEY_PIN_ENABLED, "true");
            state.setProperty(KEY_PIN_SALT, Base64.getEncoder().encodeToString(salt));
            state.setProperty(KEY_PIN_BLOB, Base64.getEncoder().encodeToString(protectedBlob));
            state.setProperty(KEY_FAILED_ATTEMPTS, "0");
            state.setProperty(KEY_LOCKOUT_UNTIL_WALL_MS, "0");
            saveState();

            sessionUnlocked = true;
            minimizedOrInactive = false;
            lastActivityElapsedMs = timeSource.elapsedRealtimeMs();
            return new VerificationResult(Status.SUCCESS, 0L, 0);
        } catch (GeneralSecurityException e) {
            return new VerificationResult(Status.CRYPTO_ERROR, 0L, getFailedAttempts());
        } finally {
            PinCryptoPolicy.wipe(salt);
            PinCryptoPolicy.wipe(derived);
            PinCryptoPolicy.wipe(protectedBlob);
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
        if (!InputValidator.isValidPinFormat(pin)) {
            return recordFailedAttempt();
        }

        String saltB64 = state.getProperty(KEY_PIN_SALT);
        String blobB64 = state.getProperty(KEY_PIN_BLOB);
        if (saltB64 == null || blobB64 == null) {
            return new VerificationResult(Status.CRYPTO_ERROR, 0L, getFailedAttempts());
        }

        byte[] salt = null;
        byte[] blob = null;
        byte[] expectedHash = null;
        byte[] candidateHash = null;
        try {
            salt = Base64.getDecoder().decode(saltB64);
            blob = Base64.getDecoder().decode(blobB64);
            expectedHash = dataProtector.unprotect(blob);
            candidateHash = PinCryptoPolicy.deriveHash(pin, salt);

            if (PinCryptoPolicy.constantTimeEquals(expectedHash, candidateHash)) {
                state.setProperty(KEY_FAILED_ATTEMPTS, "0");
                state.setProperty(KEY_LOCKOUT_UNTIL_WALL_MS, "0");
                saveState();
                sessionUnlocked = true;
                minimizedOrInactive = false;
                lastActivityElapsedMs = timeSource.elapsedRealtimeMs();
                return new VerificationResult(Status.SUCCESS, 0L, 0);
            }
            return recordFailedAttempt();
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            return new VerificationResult(Status.CRYPTO_ERROR, 0L, getFailedAttempts());
        } finally {
            PinCryptoPolicy.wipe(salt);
            PinCryptoPolicy.wipe(blob);
            PinCryptoPolicy.wipe(expectedHash);
            PinCryptoPolicy.wipe(candidateHash);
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
        clearSecurityFile();
        return new VerificationResult(Status.SUCCESS, 0L, 0);
    }

    public synchronized void clearSecurityFile() {
        state.clear();
        sessionUnlocked = true;
        minimizedOrInactive = false;
        try {
            Files.deleteIfExists(securityFile);
        } catch (IOException ignored) {
            // Best-effort cleanup.
        }
    }

    public Path getSecurityFilePath() {
        return securityFile;
    }

    private VerificationResult recordFailedAttempt() {
        int nextAttempts = getFailedAttempts() + 1;
        long delayMs = PinCryptoPolicy.computeLockoutDelayMs(nextAttempts);
        long lockoutUntil = delayMs > 0L ? (timeSource.currentTimeMillis() + delayMs) : 0L;
        state.setProperty(KEY_FAILED_ATTEMPTS, Integer.toString(nextAttempts));
        state.setProperty(KEY_LOCKOUT_UNTIL_WALL_MS, Long.toString(lockoutUntil));
        saveState();
        return new VerificationResult(Status.INVALID_PIN, delayMs, nextAttempts);
    }

    private void loadState() {
        state.clear();
        if (!Files.exists(securityFile)) {
            return;
        }
        try (InputStream in = Files.newInputStream(securityFile)) {
            state.load(in);
        } catch (IOException ignored) {
            // Treat unreadable state as unconfigured.
        }
    }

    private void saveState() {
        try {
            Path parent = securityFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (OutputStream out = Files.newOutputStream(securityFile)) {
                state.store(out, "FloatControl Protected Security State");
            }
        } catch (IOException ignored) {
            // Best-effort persistence.
        }
    }
}
