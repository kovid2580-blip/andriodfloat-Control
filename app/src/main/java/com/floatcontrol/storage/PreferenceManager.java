package com.floatcontrol.storage;

import android.content.Context;
import android.content.SharedPreferences;

import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.modes.MouseFloatingConfig;
import com.floatcontrol.shared.movement.RandomBounceEngine;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionTimerConfig;
import com.floatcontrol.shared.validation.InputValidator;

/**
 * Lightweight MODE_PRIVATE SharedPreferences wrapper for FloatControl
 * configuration
 * and validated screen coordinates, delegating validation to shared
 * InputValidator.
 * Never stores PINs or authentication material.
 */
public final class PreferenceManager {

    public static final int MODE_GAMER_AVATAR = FloatControlConfig.MODE_GAMER_AVATAR;
    public static final int MODE_KEEP_AWAKE = FloatControlConfig.MODE_KEEP_AWAKE;
    public static final int MODE_RANDOM_BOUNCE = FloatControlConfig.MODE_RANDOM_BOUNCE;

    public static final long DEFAULT_LOCK_TIMEOUT_MS = FloatControlConfig.DEFAULT_LOCK_TIMEOUT_MS;
    public static final long MAX_LOCK_TIMEOUT_MS = FloatControlConfig.MAX_LOCK_TIMEOUT_MS;
    public static final float MAX_REASONABLE_COORDINATE = FloatControlConfig.MAX_REASONABLE_COORDINATE;

    private static final String PREFS_NAME = "float_control_prefs";

    public static final String KEY_MOVE_X = "move_x";
    public static final String KEY_MOVE_Y = "move_y";
    public static final String KEY_JUMP_X = "jump_x";
    public static final String KEY_JUMP_Y = "jump_y";
    public static final String KEY_TARGETS_SAVED = "targets_saved";
    public static final String KEY_SELECTED_MODE = "selected_mode";
    public static final String KEY_LAST_NON_BOUNCE_MODE = "last_non_bounce_mode";
    public static final String KEY_BOUNCE_SPEED_PX = "bounce_speed_px";
    public static final String KEY_BOUNCE_RANDOMNESS = "bounce_randomness";
    public static final String KEY_BOUNCE_MARGIN_PX = "bounce_margin_px";
    public static final String KEY_LOW_DISTRACTION_MODE = "low_distraction_mode";
    public static final String KEY_TARGET_GAME_PACKAGE = "target_game_package";
    public static final String KEY_PILL_X = "pill_x";
    public static final String KEY_PILL_Y = "pill_y";
    public static final String KEY_PIN_LOCK_TIMEOUT_MS = "pin_lock_timeout_ms";
    public static final String KEY_SESSION_TIMER_PRESET = "session_timer_preset";
    public static final String KEY_SESSION_TIMER_CUSTOM_MINUTES = "session_timer_custom_minutes";

    // Independent Mouse Floating Mode keys
    public static final String KEY_MOUSE_CURSOR_SPEED_STEP = "mouse_cursor_speed_step";
    public static final String KEY_MOUSE_PANEL_X = "mouse_panel_x";
    public static final String KEY_MOUSE_PANEL_Y = "mouse_panel_y";
    public static final String KEY_MOUSE_PANEL_MINIMIZED = "mouse_panel_minimized";
    public static final String KEY_MOUSE_CURSOR_X = "mouse_cursor_x";
    public static final String KEY_MOUSE_CURSOR_Y = "mouse_cursor_y";
    public static final String KEY_MOUSE_SESSION_TIMER_PRESET = "mouse_session_timer_preset";
    public static final String KEY_MOUSE_SESSION_TIMER_CUSTOM_MINUTES = "mouse_session_timer_custom_minutes";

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
        return InputValidator.normalizeMode(prefs.getInt(KEY_SELECTED_MODE, MODE_GAMER_AVATAR));
    }

    public void setSelectedMode(int mode) {
        int normalized = InputValidator.normalizeMode(mode);
        SharedPreferences.Editor editor = prefs.edit().putInt(KEY_SELECTED_MODE, normalized);
        if (normalized != MODE_RANDOM_BOUNCE) {
            editor.putInt(KEY_LAST_NON_BOUNCE_MODE, normalized);
        }
        editor.apply();
    }

    public int getLastNonBounceMode() {
        int mode = prefs.getInt(KEY_LAST_NON_BOUNCE_MODE, MODE_GAMER_AVATAR);
        return (mode == MODE_KEEP_AWAKE) ? MODE_KEEP_AWAKE : MODE_GAMER_AVATAR;
    }

    public float getBounceSpeedPx() {
        float val = prefs.getFloat(KEY_BOUNCE_SPEED_PX, RandomBounceEngine.DEFAULT_SPEED_PX_PER_SEC);
        return InputValidator.clampSpeed(val);
    }

    public void setBounceSpeedPx(float speedPxPerSec) {
        prefs.edit().putFloat(KEY_BOUNCE_SPEED_PX, InputValidator.clampSpeed(speedPxPerSec)).apply();
    }

    public float getBounceRandomness() {
        float val = prefs.getFloat(KEY_BOUNCE_RANDOMNESS, RandomBounceEngine.DEFAULT_RANDOMNESS);
        return InputValidator.clampRandomness(val);
    }

    public void setBounceRandomness(float randomnessIntensity) {
        prefs.edit().putFloat(KEY_BOUNCE_RANDOMNESS, InputValidator.clampRandomness(randomnessIntensity)).apply();
    }

    public float getBounceMarginPx() {
        float val = prefs.getFloat(KEY_BOUNCE_MARGIN_PX, RandomBounceEngine.DEFAULT_MARGIN_PX);
        return InputValidator.clampMargin(val);
    }

    public void setBounceMarginPx(float marginPx) {
        prefs.edit().putFloat(KEY_BOUNCE_MARGIN_PX, InputValidator.clampMargin(marginPx)).apply();
    }

    public boolean isLowDistractionMode() {
        return prefs.getBoolean(KEY_LOW_DISTRACTION_MODE, false);
    }

    public void setLowDistractionMode(boolean enabled) {
        prefs.edit().putBoolean(KEY_LOW_DISTRACTION_MODE, enabled).apply();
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
                MAX_REASONABLE_COORDINATE);
    }

    public boolean saveTargets(
            float moveX,
            float moveY,
            float jumpX,
            float jumpY,
            float maxX,
            float maxY) {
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
        return InputValidator.isValidCoordinate(value, maxAllowed);
    }

    public String getTargetGamePackage() {
        return InputValidator.sanitizeIdentifier(prefs.getString(KEY_TARGET_GAME_PACKAGE, ""));
    }

    public void setTargetGamePackage(String packageName) {
        prefs.edit().putString(KEY_TARGET_GAME_PACKAGE, InputValidator.sanitizeIdentifier(packageName)).apply();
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
        return InputValidator.clampLockTimeoutMs(val);
    }

    public void setPinLockTimeoutMs(long timeoutMs) {
        prefs.edit().putLong(KEY_PIN_LOCK_TIMEOUT_MS, InputValidator.clampLockTimeoutMs(timeoutMs)).apply();
    }

    public SessionTimerConfig getSessionTimerConfig() {
        String presetName = prefs.getString(
                KEY_SESSION_TIMER_PRESET,
                SessionDuration.Preset.UNLIMITED.name());
        SessionDuration.Preset preset = SessionDuration.Preset.fromName(presetName);
        int customMins = prefs.getInt(KEY_SESSION_TIMER_CUSTOM_MINUTES, 0);
        return new SessionTimerConfig(preset, customMins);
    }

    public void setSessionTimerConfig(SessionTimerConfig config) {
        SessionTimerConfig safe = config == null ? new SessionTimerConfig() : config;
        SessionDuration.Preset preset = safe.preset == null
                ? SessionDuration.Preset.UNLIMITED
                : safe.preset;
        int customMins = SessionDuration.isValidCustomMinutes(safe.customMinutes)
                ? safe.customMinutes
                : 0;
        if (preset == SessionDuration.Preset.CUSTOM && customMins <= 0) {
            preset = SessionDuration.Preset.UNLIMITED;
        }
        prefs.edit()
                .putString(KEY_SESSION_TIMER_PRESET, preset.name())
                .putInt(KEY_SESSION_TIMER_CUSTOM_MINUTES, customMins)
                .apply();
    }

    public SessionDuration getSessionDuration() {
        return getSessionTimerConfig().toSessionDuration();
    }

    public int getMouseCursorSpeedStepPx() {
        int val = prefs.getInt(KEY_MOUSE_CURSOR_SPEED_STEP, MouseFloatingConfig.DEFAULT_CURSOR_SPEED_STEP_PX);
        return MouseFloatingConfig.clampCursorStep(val);
    }

    public void setMouseCursorSpeedStepPx(int stepPx) {
        prefs.edit().putInt(KEY_MOUSE_CURSOR_SPEED_STEP, MouseFloatingConfig.clampCursorStep(stepPx)).apply();
    }

    public boolean hasMousePanelPosition() {
        return prefs.contains(KEY_MOUSE_PANEL_X) && prefs.contains(KEY_MOUSE_PANEL_Y);
    }

    public int getMousePanelX(int defaultValue) {
        int val = prefs.getInt(KEY_MOUSE_PANEL_X, defaultValue);
        return val < 0 ? Math.max(0, defaultValue) : val;
    }

    public int getMousePanelY(int defaultValue) {
        int val = prefs.getInt(KEY_MOUSE_PANEL_Y, defaultValue);
        return val < 0 ? Math.max(0, defaultValue) : val;
    }

    public void saveMousePanelPosition(int x, int y) {
        if (x < 0 || y < 0 || x > MAX_REASONABLE_COORDINATE || y > MAX_REASONABLE_COORDINATE) {
            return;
        }
        prefs.edit()
                .putInt(KEY_MOUSE_PANEL_X, x)
                .putInt(KEY_MOUSE_PANEL_Y, y)
                .apply();
    }

    public void resetMousePanelPosition() {
        prefs.edit()
                .remove(KEY_MOUSE_PANEL_X)
                .remove(KEY_MOUSE_PANEL_Y)
                .apply();
    }

    public boolean isMousePanelMinimized() {
        return prefs.getBoolean(KEY_MOUSE_PANEL_MINIMIZED, false);
    }

    public void setMousePanelMinimized(boolean minimized) {
        prefs.edit().putBoolean(KEY_MOUSE_PANEL_MINIMIZED, minimized).apply();
    }

    public float getMouseCursorX(float defaultValue) {
        return readCoordinate(KEY_MOUSE_CURSOR_X, defaultValue, MAX_REASONABLE_COORDINATE);
    }

    public float getMouseCursorY(float defaultValue) {
        return readCoordinate(KEY_MOUSE_CURSOR_Y, defaultValue, MAX_REASONABLE_COORDINATE);
    }

    public void saveMouseCursorPosition(float x, float y, float maxX, float maxY) {
        if (!isValidCoordinate(x, maxX) || !isValidCoordinate(y, maxY)) {
            return;
        }
        prefs.edit()
                .putFloat(KEY_MOUSE_CURSOR_X, x)
                .putFloat(KEY_MOUSE_CURSOR_Y, y)
                .apply();
    }

    public SessionTimerConfig getMouseSessionTimerConfig() {
        String presetName = prefs.getString(
                KEY_MOUSE_SESSION_TIMER_PRESET,
                SessionDuration.Preset.UNLIMITED.name()
        );
        SessionDuration.Preset preset = SessionDuration.Preset.fromName(presetName);
        int customMins = prefs.getInt(KEY_MOUSE_SESSION_TIMER_CUSTOM_MINUTES, 0);
        return new SessionTimerConfig(preset, customMins);
    }

    public void setMouseSessionTimerConfig(SessionTimerConfig config) {
        SessionTimerConfig safe = config == null ? new SessionTimerConfig() : config;
        SessionDuration.Preset preset = safe.preset == null
                ? SessionDuration.Preset.UNLIMITED
                : safe.preset;
        int customMins = SessionDuration.isValidCustomMinutes(safe.customMinutes)
                ? safe.customMinutes
                : 0;
        if (preset == SessionDuration.Preset.CUSTOM && customMins <= 0) {
            preset = SessionDuration.Preset.UNLIMITED;
        }
        prefs.edit()
                .putString(KEY_MOUSE_SESSION_TIMER_PRESET, preset.name())
                .putInt(KEY_MOUSE_SESSION_TIMER_CUSTOM_MINUTES, customMins)
                .apply();
    }

    public SessionDuration getMouseSessionDuration() {
        return getMouseSessionTimerConfig().toSessionDuration();
    }

    public void clearAllConfiguration() {
        prefs.edit().clear().apply();
    }

    private float readCoordinate(String key, float defaultValue, float maxAllowed) {
        float value = prefs.getFloat(key, defaultValue);
        if (!isValidCoordinate(value, maxAllowed)) {
            return Math.max(0f, Math.min(maxAllowed, defaultValue));
        }
        return value;
    }
}
