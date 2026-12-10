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
 * Validated local configuration store for Windows desktop Gamer Mode and Mouse Floating Mode settings.
 * Never stores PINs or authentication material.
 */
public final class DesktopConfigStore {

    public static final String DEFAULT_SHORTCUT = "Ctrl+Shift+S";

    private final Path configFile;

    private FloatControlConfig config = new FloatControlConfig();
    private MouseFloatingConfig mouseConfig = new MouseFloatingConfig();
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
        MouseFloatingConfig loadedMouse = new MouseFloatingConfig();
        if (configFile == null || !Files.exists(configFile)) {
            this.config = loaded;
            this.mouseConfig = loadedMouse;
            return;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(configFile)) {
            props.load(in);
            float mx = parseFloat(props.getProperty("gamer_move_x"), loaded.gamerMoveX);
            float my = parseFloat(props.getProperty("gamer_move_y"), loaded.gamerMoveY);
            float jx = parseFloat(props.getProperty("gamer_jump_x"), loaded.gamerJumpX);
            float jy = parseFloat(props.getProperty("gamer_jump_y"), loaded.gamerJumpY);
            loaded.gamerMoveX = InputValidator.isValidCoordinate(mx, -16384f, 16384f) ? mx : loaded.gamerMoveX;
            loaded.gamerMoveY = InputValidator.isValidCoordinate(my, -16384f, 16384f) ? my : loaded.gamerMoveY;
            loaded.gamerJumpX = InputValidator.isValidCoordinate(jx, -16384f, 16384f) ? jx : loaded.gamerJumpX;
            loaded.gamerJumpY = InputValidator.isValidCoordinate(jy, -16384f, 16384f) ? jy : loaded.gamerJumpY;
            loaded.gamerTargetsVisible = Boolean.parseBoolean(props.getProperty("gamer_targets_visible", "false"));
            loaded.gamerPanelMinimized = Boolean.parseBoolean(props.getProperty("gamer_panel_minimized", "false"));
            loaded.lowDistractionMode = Boolean.parseBoolean(props.getProperty("low_distraction_mode", "false"));
            loaded.startMinimized = Boolean.parseBoolean(props.getProperty("start_minimized", "false"));
            loaded.startOnLogin = Boolean.parseBoolean(props.getProperty("start_on_login", "false"));
            loaded.pinLockTimeoutMs = InputValidator.clampLockTimeoutMs(
                    parseLong(props.getProperty("pin_lock_timeout_ms"), FloatControlConfig.DEFAULT_LOCK_TIMEOUT_MS)
            );
            SessionDuration.Preset preset = SessionDuration.Preset.fromName(
                    props.getProperty("session_timer_preset", SessionDuration.Preset.UNLIMITED.name())
            );
            int customMins = parseInt(props.getProperty("session_timer_custom_minutes"), 0);
            loaded.sessionTimer = new SessionTimerConfig(preset, customMins);

            loadedMouse.cursorSpeedStepPx = MouseFloatingConfig.clampCursorStep(
                    parseInt(props.getProperty("mouse_cursor_speed"), MouseFloatingConfig.DEFAULT_CURSOR_SPEED_STEP_PX)
            );
            loadedMouse.panelX = parseInt(props.getProperty("mouse_panel_x"), -1);
            loadedMouse.panelY = parseInt(props.getProperty("mouse_panel_y"), -1);
            loadedMouse.panelMinimized = Boolean.parseBoolean(props.getProperty("mouse_panel_minimized", "false"));
            SessionDuration.Preset mousePreset = SessionDuration.Preset.fromName(
                    props.getProperty("mouse_session_timer_preset", SessionDuration.Preset.UNLIMITED.name())
            );
            int mouseCustomMins = parseInt(props.getProperty("mouse_session_timer_custom_minutes"), 0);
            loadedMouse.mouseSessionTimer = new SessionTimerConfig(mousePreset, mouseCustomMins);

            this.floatingX = parseInt(props.getProperty("floating_x"), -1);
            this.floatingY = parseInt(props.getProperty("floating_y"), -1);
            String sc = InputValidator.sanitizeIdentifier(props.getProperty("emergency_shortcut"));
            this.emergencyShortcut = sc.isEmpty() ? DEFAULT_SHORTCUT : sc;
        } catch (IOException ignored) {
            // Fall back to safe defaults.
        }
        this.config = loaded;
        this.mouseConfig = loadedMouse;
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
            props.setProperty("gamer_move_x", Float.toString(config.gamerMoveX));
            props.setProperty("gamer_move_y", Float.toString(config.gamerMoveY));
            props.setProperty("gamer_jump_x", Float.toString(config.gamerJumpX));
            props.setProperty("gamer_jump_y", Float.toString(config.gamerJumpY));
            props.setProperty("gamer_targets_visible", Boolean.toString(config.gamerTargetsVisible));
            props.setProperty("gamer_panel_minimized", Boolean.toString(config.gamerPanelMinimized));
            props.setProperty("low_distraction_mode", Boolean.toString(config.lowDistractionMode));
            props.setProperty("start_minimized", Boolean.toString(config.startMinimized));
            props.setProperty("start_on_login", Boolean.toString(config.startOnLogin));
            props.setProperty("pin_lock_timeout_ms", Long.toString(InputValidator.clampLockTimeoutMs(config.pinLockTimeoutMs)));
            SessionTimerConfig stc = config.sessionTimer != null ? config.sessionTimer : new SessionTimerConfig();
            props.setProperty("session_timer_preset", stc.preset.name());
            props.setProperty("session_timer_custom_minutes", Integer.toString(stc.customMinutes));

            props.setProperty("mouse_cursor_speed", Integer.toString(MouseFloatingConfig.clampCursorStep(mouseConfig.cursorSpeedStepPx)));
            props.setProperty("mouse_panel_x", Integer.toString(mouseConfig.panelX));
            props.setProperty("mouse_panel_y", Integer.toString(mouseConfig.panelY));
            props.setProperty("mouse_panel_minimized", Boolean.toString(mouseConfig.panelMinimized));
            SessionTimerConfig mstc = mouseConfig.mouseSessionTimer != null ? mouseConfig.mouseSessionTimer : new SessionTimerConfig();
            props.setProperty("mouse_session_timer_preset", mstc.preset.name());
            props.setProperty("mouse_session_timer_custom_minutes", Integer.toString(mstc.customMinutes));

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

    public synchronized boolean setGamerTargets(float moveX, float moveY, float jumpX, float jumpY) {
        if (!InputValidator.isValidCoordinate(moveX, -16384f, 16384f)
                || !InputValidator.isValidCoordinate(moveY, -16384f, 16384f)
                || !InputValidator.isValidCoordinate(jumpX, -16384f, 16384f)
                || !InputValidator.isValidCoordinate(jumpY, -16384f, 16384f)) {
            return false;
        }
        config.gamerMoveX = moveX;
        config.gamerMoveY = moveY;
        config.gamerJumpX = jumpX;
        config.gamerJumpY = jumpY;
        save();
        return true;
    }

    public synchronized void setGamerPanelMinimized(boolean minimized) {
        config.gamerPanelMinimized = minimized;
        save();
    }

    public synchronized boolean isGamerTargetsVisible() {
        return config.gamerTargetsVisible;
    }

    public synchronized void setGamerTargetsVisible(boolean visible) {
        config.gamerTargetsVisible = visible;
        save();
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
