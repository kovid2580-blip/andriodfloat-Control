package com.floatcontrol.shared.timers;

/**
 * Monotonic and wall-clock time abstraction for shared core logic.
 */
public interface TimeSource {
    long elapsedRealtimeMs();

    default long currentTimeMillis() {
        return System.currentTimeMillis();
    }
}
