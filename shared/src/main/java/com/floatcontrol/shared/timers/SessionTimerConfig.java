package com.floatcontrol.shared.timers;

/**
 * Persisted automation duration configuration. Always defaults to Unlimited.
 */
public final class SessionTimerConfig {

    public SessionDuration.Preset preset = SessionDuration.Preset.UNLIMITED;
    public int customMinutes = 0;

    public SessionTimerConfig() {
    }

    public SessionTimerConfig(SessionDuration.Preset preset, int customMinutes) {
        this.preset = preset == null ? SessionDuration.Preset.UNLIMITED : preset;
        this.customMinutes = SessionDuration.isValidCustomMinutes(customMinutes) ? customMinutes : 0;
    }

    public SessionDuration toSessionDuration() {
        if (preset == null || preset == SessionDuration.Preset.UNLIMITED) {
            return SessionDuration.unlimited();
        }
        if (preset == SessionDuration.Preset.CUSTOM) {
            if (SessionDuration.isValidCustomMinutes(customMinutes)) {
                return SessionDuration.customMinutes(customMinutes);
            }
            return SessionDuration.unlimited();
        }
        return SessionDuration.ofPreset(preset);
    }
}
