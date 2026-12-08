package com.floatcontrol.shared.configuration;

import com.floatcontrol.shared.movement.RandomBounceEngine;
import com.floatcontrol.shared.timers.SessionTimerConfig;

/**
 * Shared configuration model and mode constants across FloatControl Android and Windows builds.
 */
public final class FloatControlConfig {

    public static final String APP_NAME = "FloatControl";
    public static final String APP_VERSION = "1.0.0";
    public static final String PRODUCT_CATEGORY = "Gaming Utility / Input Diagnostics";
    public static final String PRODUCT_DESCRIPTION =
            "FloatControl is a lightweight gaming utility for input diagnostics, movement testing, "
                    + "responsiveness analysis, performance monitoring, and configurable input automation "
                    + "in permitted environments.";

    public static final int MODE_GAMER_AVATAR = 1;
    public static final int MODE_KEEP_AWAKE = 2;
    public static final int MODE_RANDOM_BOUNCE = 3;

    public static final long DEFAULT_LOCK_TIMEOUT_MS = 60_000L;
    public static final long MAX_LOCK_TIMEOUT_MS = 900_000L;
    public static final float MAX_REASONABLE_COORDINATE = 16384f;
    public static final float MAX_SAFE_MARGIN_PX = 300f;

    public int selectedMode = MODE_RANDOM_BOUNCE;
    public int lastNonBounceMode = MODE_GAMER_AVATAR;
    public float bounceSpeedPx = RandomBounceEngine.DEFAULT_SPEED_PX_PER_SEC;
    public float bounceRandomness = RandomBounceEngine.DEFAULT_RANDOMNESS;
    public float bounceMarginPx = RandomBounceEngine.DEFAULT_MARGIN_PX;
    public boolean lowDistractionMode = false;
    public boolean startMinimized = false;
    public boolean startOnLogin = false;
    public boolean multiMonitorEnabled = true;
    public long pinLockTimeoutMs = DEFAULT_LOCK_TIMEOUT_MS;
    public String targetPackage = "";
    public SessionTimerConfig sessionTimer = new SessionTimerConfig();
}
