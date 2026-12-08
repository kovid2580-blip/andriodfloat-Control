package com.floatcontrol.storage;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Lightweight MODE_PRIVATE SharedPreferences wrapper for FloatControl configuration
 * and validated screen coordinates. Never stores PINs or authentication material.
 */
public final class PreferenceManager {

    public static final int MODE_GAMER_AVATAR = 1;
    public static final int MODE_KEEP_AWAKE = 2;

    public static final long DEFAULT_LOCK_TIMEOUT_MS = 60_000L;
    public static final long MAX_LOCK_TIMEOUT_MS = 900_000L;
    public static final float MAX_REASONABLE_COORDINATE = 16384f;

    private static final String PREFS_NAME = "float_control_prefs";

    public static final String KEY_MOVE_X = "move_x";
    public static final String KEY_MOVE_Y = "move_y";
    public static final String KEY_JUMP_X = "jump_x";
    public static final String KEY_JUMP_Y = "jump_y";
    public static final String KEY_TARGETS_SAVED = "targets_saved";
    public static final String KEY_SELECTED_MODE = "selected_mode";
    public static final String KEY_TARGET_GAME_PACKAGE = "target_game_package";
    public static final String KEY_PILL_X = "pill_x";
    public static final String KEY_PILL_Y = "pill_y";
    public static final String KEY_PIN_LOCK_TIMEOUT_MS = "pin_lock_timeout_ms";

    private final SharedPreferences prefs;

    public PreferenceManager(Context context) {
        this(context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE));
    }

    public PreferenceManager(SharedPreferences prefs) {
        if (prefs == null) {
            throw new IllegalArgumentException("SharedPreferences must not be null");
        }
        this.prefs = prefs;
    }

    public int getSelectedMode() {
        int mode = prefs.getInt(KEY_SELECTED_MODE, MODE_GAMER_AVATAR);
        return (mode == MODE_KEEP_AWAKE) ? MODE_KEEP_AWAKE : MODE_GAMER_AVATAR;
    }

    public void setSelectedMode(int mode) {
        int normalized = (mode == MODE_KEEP_AWAKE) ? MODE_KEEP_AWAKE : MODE_GAMER_AVATAR;
        prefs.edit().putInt(KEY_SELECTED_MODE, normalized).apply();
    }

    public boolean hasSavedTargets() {
        return prefs.getBoolean(KEY_TARGETS_SAVED, false)
                && prefs.contains(KEY_MOVE_X)
                && prefs.contains(KEY_MOVE_Y)
                && prefs.contains(KEY_JUMP_X)
                && prefs.contains(KEY_JUMP_Y);
    }

    public float getMoveX(float defaultValue) {
        return readCoordinate(KEY_MOVE_X, defaultValue, MAX_REASONABLE_COORDINATE);
    }

    public float getMoveY(float defaultValue) {
        return readCoordinate(KEY_MOVE_Y, defaultValue, MAX_REASONABLE_COORDINATE);
    }

    public float getJumpX(float defaultValue) {
        return readCoordinate(KEY_JUMP_X, defaultValue, MAX_REASONABLE_COORDINATE);
    }

    public float getJumpY(float defaultValue) {
        return readCoordinate(KEY_JUMP_Y, defaultValue, MAX_REASONABLE_COORDINATE);
    }

    public boolean saveTargets(float moveX, float moveY, float jumpX, float jumpY) {
        return saveTargets(
                moveX,
                moveY,
                jumpX,
                jumpY,
                MAX_REASONABLE_COORDINATE,
                MAX_REASONABLE_COORDINATE
        );
    }

    /**
     * Validates and persists target coordinates. Rejects non-finite, negative,
     * or out-of-range coordinates without overwriting previously valid targets.
     */
    public boolean saveTargets(
            float moveX,
            float moveY,
            float jumpX,
            float jumpY,
            float maxX,
            float maxY
    ) {
        if (!isValidCoordinate(moveX, maxX)
                || !isValidCoordinate(moveY, maxY)
                || !isValidCoordinate(jumpX, maxX)
                || !isValidCoordinate(jumpY, maxY)) {
            return false;
        }
        prefs.edit()
                .putFloat(KEY_MOVE_X, moveX)
                .putFloat(KEY_MOVE_Y, moveY)
                .putFloat(KEY_JUMP_X, jumpX)
                .putFloat(KEY_JUMP_Y, jumpY)
                .putBoolean(KEY_TARGETS_SAVED, true)
                .apply();
        return true;
    }

    public static boolean isValidCoordinate(float value, float maxAllowed) {
        return Float.isFinite(value)
                && Float.isFinite(maxAllowed)
                && maxAllowed >= 0f
                && value >= 0f
                && value <= maxAllowed;
    }

    public String getTargetGamePackage() {
        String pkg = prefs.getString(KEY_TARGET_GAME_PACKAGE, "");
        return pkg == null ? "" : pkg.trim();
    }

    public void setTargetGamePackage(String packageName) {
        String sanitized = packageName == null ? "" : packageName.trim();
        prefs.edit().putString(KEY_TARGET_GAME_PACKAGE, sanitized).apply();
    }

    public boolean hasPillPosition() {
        return prefs.contains(KEY_PILL_X) && prefs.contains(KEY_PILL_Y);
    }

    public int getPillX(int defaultValue) {
        int val = prefs.getInt(KEY_PILL_X, defaultValue);
        return val < 0 ? Math.max(0, defaultValue) : val;
    }

    public int getPillY(int defaultValue) {
        int val = prefs.getInt(KEY_PILL_Y, defaultValue);
        return val < 0 ? Math.max(0, defaultValue) : val;
    }

    public void savePillPosition(int x, int y) {
        if (x < 0 || y < 0 || x > MAX_REASONABLE_COORDINATE || y > MAX_REASONABLE_COORDINATE) {
            return;
        }
        prefs.edit()
                .putInt(KEY_PILL_X, x)
                .putInt(KEY_PILL_Y, y)
                .apply();
    }

    public long getPinLockTimeoutMs() {
        long val = prefs.getLong(KEY_PIN_LOCK_TIMEOUT_MS, DEFAULT_LOCK_TIMEOUT_MS);
        if (val < 0L || val > MAX_LOCK_TIMEOUT_MS) {
            return DEFAULT_LOCK_TIMEOUT_MS;
        }
        return val;
    }

    public void setPinLockTimeoutMs(long timeoutMs) {
        long clamped = Math.max(0L, Math.min(MAX_LOCK_TIMEOUT_MS, timeoutMs));
        prefs.edit().putLong(KEY_PIN_LOCK_TIMEOUT_MS, clamped).apply();
    }

    private float readCoordinate(String key, float defaultValue, float maxAllowed) {
        float value = prefs.getFloat(key, defaultValue);
        if (!isValidCoordinate(value, maxAllowed)) {
            return Math.max(0f, Math.min(maxAllowed, defaultValue));
        }
        return value;
    }
}
