package com.floatcontrol.shared.timers;

/**
 * Represents the user's selected Automation Session Duration.
 * Unlimited is the permanent default.
 */
public final class SessionDuration {

    public static final int MAX_CUSTOM_MINUTES = 1440; // 24 hours max reasonable custom input

    public enum Preset {
        UNLIMITED(0, "Unlimited (Default)"),
        MINUTES_15(15, "15 minutes"),
        MINUTES_30(30, "30 minutes"),
        HOURS_1(60, "1 hour"),
        HOURS_2(120, "2 hours"),
        HOURS_3(180, "3 hours"),
        CUSTOM(-1, "Custom duration");

        public final int minutes;
        public final String label;

        Preset(int minutes, String label) {
            this.minutes = minutes;
            this.label = label;
        }

        public static Preset fromName(String name) {
            if (name == null || name.trim().isEmpty()) {
                return UNLIMITED;
            }
            String normalized = name.trim().toUpperCase();
            for (Preset preset : values()) {
                if (preset.name().equals(normalized)) {
                    return preset;
                }
            }
            return UNLIMITED;
        }
    }

    private final Preset preset;
    private final int minutes;

    private SessionDuration(Preset preset, int minutes) {
        this.preset = preset;
        this.minutes = minutes;
    }

    public static SessionDuration unlimited() {
        return new SessionDuration(Preset.UNLIMITED, 0);
    }

    public static SessionDuration ofPreset(Preset preset) {
        if (preset == null || preset == Preset.UNLIMITED) {
            return unlimited();
        }
        if (preset == Preset.CUSTOM) {
            throw new IllegalArgumentException("Use customMinutes(int) for CUSTOM preset");
        }
        return new SessionDuration(preset, preset.minutes);
    }

    public static SessionDuration customMinutes(int minutes) {
        if (!isValidCustomMinutes(minutes)) {
            throw new IllegalArgumentException(
                    "Custom duration must be between 1 and " + MAX_CUSTOM_MINUTES + " minutes"
            );
        }
        return new SessionDuration(Preset.CUSTOM, minutes);
    }

    public static SessionDuration parseCustomInput(String rawMinutes) {
        if (rawMinutes == null) {
            return null;
        }
        String trimmed = rawMinutes.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            int mins = Integer.parseInt(trimmed);
            if (!isValidCustomMinutes(mins)) {
                return null;
            }
            return customMinutes(mins);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static boolean isValidCustomMinutes(int minutes) {
        return minutes >= 1 && minutes <= MAX_CUSTOM_MINUTES;
    }

    public Preset getPreset() {
        return preset;
    }

    public boolean isUnlimited() {
        return preset == Preset.UNLIMITED || minutes <= 0;
    }

    public int getMinutes() {
        return isUnlimited() ? 0 : minutes;
    }

    public long getDurationMs() {
        return isUnlimited() ? 0L : (long) minutes * 60_000L;
    }

    public String getDisplayLabel() {
        if (isUnlimited()) {
            return "Unlimited Session";
        }
        if (preset != Preset.CUSTOM) {
            return preset.label;
        }
        return minutes == 1 ? "Custom: 1 minute" : ("Custom: " + minutes + " minutes");
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof SessionDuration)) {
            return false;
        }
        SessionDuration other = (SessionDuration) obj;
        return preset == other.preset && minutes == other.minutes;
    }

    @Override
    public int hashCode() {
        return 31 * preset.hashCode() + minutes;
    }
}
