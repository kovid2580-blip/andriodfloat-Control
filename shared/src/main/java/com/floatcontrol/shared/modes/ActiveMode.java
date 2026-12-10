package com.floatcontrol.shared.modes;

/**
 * Represents the mutually exclusive top-level active operating mode in FloatControl.
 */
public enum ActiveMode {
    ACTIVE_NONE("None"),
    ACTIVE_GAMER("Gamer Mode"),
    ACTIVE_MOUSE("Mouse Floating Mode");

    private final String displayName;

    ActiveMode(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
