package com.floatcontrol.shared.validation;

import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.movement.RandomBounceEngine;
import com.floatcontrol.shared.timers.SessionDuration;

/**
 * Shared pure-Java input, coordinate, and configuration validation helpers.
 */
public final class InputValidator {

    public static final int MIN_PIN_LENGTH = 4;
    public static final int MAX_PIN_LENGTH = 8;

    private InputValidator() {
    }

    public static boolean isValidCoordinate(float value, float maxAllowed) {
        return isValidCoordinate(value, 0f, maxAllowed);
    }

    public static boolean isValidCoordinate(float value, float minAllowed, float maxAllowed) {
        return Float.isFinite(value)
                && Float.isFinite(minAllowed)
                && Float.isFinite(maxAllowed)
                && maxAllowed >= minAllowed
                && value >= minAllowed
                && value <= maxAllowed;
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

    public static float clampSpeed(float speedPxPerSec) {
        return RandomBounceEngine.clampSpeed(speedPxPerSec);
    }

    public static float clampRandomness(float randomness) {
        return RandomBounceEngine.clampRandomness(randomness);
    }

    public static float clampMargin(float marginPx) {
        if (!Float.isFinite(marginPx) || marginPx < 0f) {
            return 0f;
        }
        return Math.min(FloatControlConfig.MAX_SAFE_MARGIN_PX, marginPx);
    }

    public static long clampLockTimeoutMs(long timeoutMs) {
        if (timeoutMs < 0L) {
            return 0L;
        }
        return Math.min(FloatControlConfig.MAX_LOCK_TIMEOUT_MS, timeoutMs);
    }

    public static int normalizeMode(int mode) {
        if (mode == FloatControlConfig.MODE_KEEP_AWAKE
                || mode == FloatControlConfig.MODE_RANDOM_BOUNCE) {
            return mode;
        }
        return FloatControlConfig.MODE_GAMER_AVATAR;
    }

    public static String sanitizeIdentifier(String value) {
        return value == null ? "" : value.trim();
    }

    public static SessionDuration parseCustomSessionDuration(String rawMinutes) {
        return SessionDuration.parseCustomInput(rawMinutes);
    }
}
