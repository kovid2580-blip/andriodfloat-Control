package com.floatcontrol.shared.configuration;

import com.floatcontrol.shared.timers.SessionTimerConfig;

/**
 * Shared configuration model and Gamer Mode defaults across FloatControl Android and Windows builds.
 * FloatControl exposes exactly two independent modes: Gamer Mode and Mouse Floating Mode.
 */
public final class FloatControlConfig {

    public static final String APP_NAME = "FloatControl";
    public static final String APP_VERSION = "1.0.0";
    public static final String PRODUCT_CATEGORY = "Gaming Utility / Input Diagnostics";
    public static final String PRODUCT_DESCRIPTION =
            "FloatControl is a dual-mode utility with Gamer Mode (Move/Jump automation, "
                    + "Input & Frame Diagnostics, and session timer) and Mouse Floating Mode "
                    + "(floating cursor movement, clicks, scroll, and speed control).";

    public static final int MODE_GAMER = 1;

    public static final long DEFAULT_LOCK_TIMEOUT_MS = 60_000L;
    public static final long MAX_LOCK_TIMEOUT_MS = 900_000L;
    public static final float MAX_REASONABLE_COORDINATE = 16384f;

    public float gamerMoveX = 400f;
    public float gamerMoveY = 650f;
    public float gamerJumpX = 1100f;
    public float gamerJumpY = 650f;
    public boolean gamerTargetsVisible = false;
    public boolean gamerPanelMinimized = false;
    public boolean lowDistractionMode = false;
    public boolean startMinimized = false;
    public boolean startOnLogin = false;
    public long pinLockTimeoutMs = DEFAULT_LOCK_TIMEOUT_MS;
    public String targetPackage = "";
    public SessionTimerConfig sessionTimer = new SessionTimerConfig();
}
