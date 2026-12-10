package com.floatcontrol.desktop.security;

import com.floatcontrol.desktop.windows.WindowsPlatformInfo;
import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.modes.MouseFloatingConfig;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionTimerConfig;
import com.floatcontrol.shared.validation.InputValidator;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Validated local configuration store for Windows desktop settings.
 * Never stores PINs or authentication material.
 */
public final class DesktopConfigStore {

    public static final String DEFAULT_SHORTCUT = "Ctrl+Shift+S";

    private final Path configFile;

    private FloatControlConfig config = new FloatControlConfig();
    private MouseFloatingConfig mouseConfig = new MouseFloatingConfig();
    private boolean useCustomStartPosition = false;
    private float customStartX = 200f;
    private float customStartY = 200f;
    private int floatingX = -1;
    private int floatingY = -1;
    private String emergencyShortcut = DEFAULT_SHORTCUT;

    public DesktopConfigStore() {
        this(WindowsPlatformInfo.getAppDataDirectory().resolve("config.properties"));
    }

    public DesktopConfigStore(Path configFile) {
        this.configFile = configFile;
        load();
    }

    public synchronized void load() {
        FloatControlConfig loaded = new FloatControlConfig();
        if (configFile == null || !Files.exists(configFile)) {
            this.config = loaded;
            return;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(configFile)) {
            props.load(in);
            loaded.selectedMode = InputValidator.normalizeMode(
                    parseInt(props.getProperty("selected_mode"), FloatControlConfig.MODE_RANDOM_BOUNCE)
            );
            int lastNonBounce = parseInt(
                    props.getProperty("last_non_bounce_mode"),
                    FloatControlConfig.MODE_KEEP_AWAKE
            );
            loaded.lastNonBounceMode = (lastNonBounce == FloatControlConfig.MODE_KEEP_AWAKE)
                    ? FloatControlConfig.MODE_KEEP_AWAKE
                    : FloatControlConfig.MODE_GAMER_AVATAR;
            loaded.bounceSpeedPx = InputValidator.clampSpeed(
                    parseFloat(props.getProperty("bounce_speed_px"), loaded.bounceSpeedPx)
            );
            loaded.bounceRandomness = InputValidator.clampRandomness(
                    parseFloat(props.getProperty("bounce_randomness"), loaded.bounceRandomness)
            );
            loaded.bounceMarginPx = InputValidator.clampMargin(
                    parseFloat(props.getProperty("bounce_margin_px"), loaded.bounceMarginPx)
            );
            loaded.lowDistractionMode = Boolean.parseBoolean(props.getProperty("low_distraction_mode", "false"));
            loaded.startMinimized = Boolean.parseBoolean(props.getProperty("start_minimized", "false"));
            loaded.startOnLogin = Boolean.parseBoolean(props.getProperty("start_on_login", "false"));
            loaded.multiMonitorEnabled = Boolean.parseBoolean(props.getProperty("multi_monitor_enabled", "true"));
            loaded.pinLockTimeoutMs = InputValidator.clampLockTimeoutMs(
                    parseLong(props.getProperty("pin_lock_timeout_ms"), FloatControlConfig.DEFAULT_LOCK_TIMEOUT_MS)
            );
            SessionDuration.Preset preset = SessionDuration.Preset.fromName(
                    props.getProperty("session_timer_preset", SessionDuration.Preset.UNLIMITED.name())
            );
            int customMins = parseInt(props.getProperty("session_timer_custom_minutes"), 0);
            loaded.sessionTimer = new SessionTimerConfig(preset, customMins);

            MouseFloatingConfig loadedMouse = new MouseFloatingConfig();
            loadedMouse.cursorSpeedStepPx = MouseFloatingConfig.clampCursorStep(
                    parseInt(props.getProperty("mouse_cursor_speed"), MouseFloatingConfig.DEFAULT_CURSOR_SPEED_STEP_PX)
            );
            loadedMouse.autoBounceCursor = Boolean.parseBoolean(props.getProperty("mouse_auto_move", "false"));
            loadedMouse.cursorBounceSpeedPx = MouseFloatingConfig.clampBounceSpeed(
                    parseFloat(props.getProperty("mouse_bounce_speed"), loadedMouse.cursorBounceSpeedPx)
            );
            loadedMouse.cursorBounceRandomness = MouseFloatingConfig.clampBounceRandomness(
                    parseFloat(props.getProperty("mouse_bounce_randomness"), loadedMouse.cursorBounceRandomness)
            );
            loadedMouse.panelX = parseInt(props.getProperty("mouse_panel_x"), -1);
            loadedMouse.panelY = parseInt(props.getProperty("mouse_panel_y"), -1);
            loadedMouse.panelMinimized = Boolean.parseBoolean(props.getProperty("mouse_panel_minimized", "false"));
            SessionDuration.Preset mousePreset = SessionDuration.Preset.fromName(
                    props.getProperty("mouse_session_timer_preset", SessionDuration.Preset.UNLIMITED.name())
            );
            int mouseCustomMins = parseInt(props.getProperty("mouse_session_timer_custom_minutes"), 0);
            loadedMouse.mouseSessionTimer = new SessionTimerConfig(mousePreset, mouseCustomMins);
            this.mouseConfig = loadedMouse;

            this.useCustomStartPosition = Boolean.parseBoolean(props.getProperty("use_custom_start", "false"));
            float sx = parseFloat(props.getProperty("custom_start_x"), 200f);
            float sy = parseFloat(props.getProperty("custom_start_y"), 200f);
            this.customStartX = InputValidator.isValidCoordinate(sx, -16384f, 16384f) ? sx : 200f;
            this.customStartY = InputValidator.isValidCoordinate(sy, -16384f, 16384f) ? sy : 200f;
            this.floatingX = parseInt(props.getProperty("floating_x"), -1);
            this.floatingY = parseInt(props.getProperty("floating_y"), -1);
            String sc = InputValidator.sanitizeIdentifier(props.getProperty("emergency_shortcut"));
            this.emergencyShortcut = sc.isEmpty() ? DEFAULT_SHORTCUT : sc;
        } catch (IOException ignored) {
            // Fall back to safe defaults.
        }
        this.config = loaded;
    }

    public synchronized void save() {
        if (configFile == null) {
            return;
        }
        try {
            Path parent = configFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Properties props = new Properties();
            props.setProperty("selected_mode", Integer.toString(InputValidator.normalizeMode(config.selectedMode)));
            props.setProperty("last_non_bounce_mode", Integer.toString(config.lastNonBounceMode));
            props.setProperty("bounce_speed_px", Float.toString(InputValidator.clampSpeed(config.bounceSpeedPx)));
            props.setProperty("bounce_randomness", Float.toString(InputValidator.clampRandomness(config.bounceRandomness)));
            props.setProperty("bounce_margin_px", Float.toString(InputValidator.clampMargin(config.bounceMarginPx)));
            props.setProperty("low_distraction_mode", Boolean.toString(config.lowDistractionMode));
            props.setProperty("start_minimized", Boolean.toString(config.startMinimized));
            props.setProperty("start_on_login", Boolean.toString(config.startOnLogin));
            props.setProperty("multi_monitor_enabled", Boolean.toString(config.multiMonitorEnabled));
            props.setProperty("pin_lock_timeout_ms", Long.toString(InputValidator.clampLockTimeoutMs(config.pinLockTimeoutMs)));
            SessionTimerConfig stc = config.sessionTimer != null ? config.sessionTimer : new SessionTimerConfig();
            props.setProperty("session_timer_preset", stc.preset.name());
            props.setProperty("session_timer_custom_minutes", Integer.toString(stc.customMinutes));
            props.setProperty("mouse_cursor_speed", Integer.toString(MouseFloatingConfig.clampCursorStep(mouseConfig.cursorSpeedStepPx)));
            props.setProperty("mouse_auto_move", Boolean.toString(mouseConfig.autoBounceCursor));
            props.setProperty("mouse_bounce_speed", Float.toString(MouseFloatingConfig.clampBounceSpeed(mouseConfig.cursorBounceSpeedPx)));
            props.setProperty("mouse_bounce_randomness", Float.toString(MouseFloatingConfig.clampBounceRandomness(mouseConfig.cursorBounceRandomness)));
            props.setProperty("mouse_panel_x", Integer.toString(mouseConfig.panelX));
            props.setProperty("mouse_panel_y", Integer.toString(mouseConfig.panelY));
            props.setProperty("mouse_panel_minimized", Boolean.toString(mouseConfig.panelMinimized));
            SessionTimerConfig mstc = mouseConfig.mouseSessionTimer != null ? mouseConfig.mouseSessionTimer : new SessionTimerConfig();
            props.setProperty("mouse_session_timer_preset", mstc.preset.name());
            props.setProperty("mouse_session_timer_custom_minutes", Integer.toString(mstc.customMinutes));
            props.setProperty("use_custom_start", Boolean.toString(useCustomStartPosition));
            props.setProperty("custom_start_x", Float.toString(customStartX));
            props.setProperty("custom_start_y", Float.toString(customStartY));
            props.setProperty("floating_x", Integer.toString(floatingX));
            props.setProperty("floating_y", Integer.toString(floatingY));
            props.setProperty("emergency_shortcut", emergencyShortcut);

            try (OutputStream out = Files.newOutputStream(configFile)) {
                props.store(out, "FloatControl Local Configuration");
            }
        } catch (IOException ignored) {
            // Best-effort local persistence.
        }
    }

    public synchronized FloatControlConfig getConfig() {
        return config;
    }

    public synchronized MouseFloatingConfig getMouseConfig() {
        return mouseConfig;
    }

    public synchronized void saveMousePanelPosition(int x, int y) {
        if (x < -16384 || x > 16384 || y < -16384 || y > 16384) {
            return;
        }
        mouseConfig.panelX = x;
        mouseConfig.panelY = y;
        save();
    }

    public synchronized SessionDuration getMouseSessionDuration() {
        if (mouseConfig.mouseSessionTimer == null) {
            mouseConfig.mouseSessionTimer = new SessionTimerConfig();
        }
        return mouseConfig.mouseSessionTimer.toSessionDuration();
    }

    public synchronized void setMouseSessionTimerConfig(SessionTimerConfig timerConfig) {
        if (timerConfig == null) {
            mouseConfig.mouseSessionTimer = new SessionTimerConfig();
        } else {
            mouseConfig.mouseSessionTimer = new SessionTimerConfig(timerConfig.preset, timerConfig.customMinutes);
        }
        save();
    }

    public synchronized SessionDuration getSessionDuration() {
        if (config.sessionTimer == null) {
            config.sessionTimer = new SessionTimerConfig();
        }
        return config.sessionTimer.toSessionDuration();
    }

    public synchronized void setSessionTimerConfig(SessionTimerConfig timerConfig) {
        if (timerConfig == null) {
            config.sessionTimer = new SessionTimerConfig();
        } else {
            config.sessionTimer = new SessionTimerConfig(timerConfig.preset, timerConfig.customMinutes);
        }
        save();
    }

    public synchronized void setSelectedMode(int mode) {
        int normalized = InputValidator.normalizeMode(mode);
        config.selectedMode = normalized;
        if (normalized != FloatControlConfig.MODE_RANDOM_BOUNCE) {
            config.lastNonBounceMode = normalized;
        }
        save();
    }

    public synchronized boolean isUseCustomStartPosition() {
        return useCustomStartPosition;
    }

    public synchronized float getCustomStartX() {
        return customStartX;
    }

    public synchronized float getCustomStartY() {
        return customStartY;
    }

    public synchronized boolean setCustomStartPosition(boolean enabled, float x, float y) {
        if (!InputValidator.isValidCoordinate(x, -16384f, 16384f)
                || !InputValidator.isValidCoordinate(y, -16384f, 16384f)) {
            return false;
        }
        this.useCustomStartPosition = enabled;
        this.customStartX = x;
        this.customStartY = y;
        save();
        return true;
    }

    public synchronized int getFloatingX() {
        return floatingX;
    }

    public synchronized int getFloatingY() {
        return floatingY;
    }

    public synchronized void saveFloatingPosition(int x, int y) {
        if (x < -16384 || x > 16384 || y < -16384 || y > 16384) {
            return;
        }
        this.floatingX = x;
        this.floatingY = y;
        save();
    }

    public synchronized String getEmergencyShortcut() {
        return emergencyShortcut;
    }

    public synchronized void setEmergencyShortcut(String shortcut) {
        String sanitized = InputValidator.sanitizeIdentifier(shortcut);
        this.emergencyShortcut = sanitized.isEmpty() ? DEFAULT_SHORTCUT : sanitized;
        save();
    }

    public synchronized void clearAll() {
        this.config = new FloatControlConfig();
        this.mouseConfig = new MouseFloatingConfig();
        this.useCustomStartPosition = false;
        this.customStartX = 200f;
        this.customStartY = 200f;
        this.floatingX = -1;
        this.floatingY = -1;
        this.emergencyShortcut = DEFAULT_SHORTCUT;
        if (configFile != null) {
            try {
                Files.deleteIfExists(configFile);
            } catch (IOException ignored) {
                // Best-effort deletion.
            }
        }
    }

    public Path getConfigFilePath() {
        return configFile;
    }

    private static int parseInt(String val, int def) {
        if (val == null) {
            return def;
        }
        try {
            return Integer.parseInt(val.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static long parseLong(String val, long def) {
        if (val == null) {
            return def;
        }
        try {
            return Long.parseLong(val.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static float parseFloat(String val, float def) {
        if (val == null) {
            return def;
        }
        try {
            return Float.parseFloat(val.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
