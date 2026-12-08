package com.floatcontrol.shared;

import com.floatcontrol.shared.timers.AutomationTimerCalculator;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.shared.timers.SessionTimerConfig;
import com.floatcontrol.shared.timers.SessionTimerLogic;
import com.floatcontrol.shared.timers.TimeSource;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SessionTimerLogicTest {

    @Test
    public void unlimitedSessionNeverExpiresEvenAcrossLongElapsedTime() {
        MutableTimeSource clock = new MutableTimeSource();
        SessionTimerLogic logic = new SessionTimerLogic(clock);

        SessionTimerConfig defaultConfig = new SessionTimerConfig();
        assertEquals(SessionDuration.Preset.UNLIMITED, defaultConfig.preset);
        SessionDuration duration = defaultConfig.toSessionDuration();
        assertTrue(duration.isUnlimited());

        SessionState state = logic.startSession(duration);
        assertTrue(state.isRunning());
        assertTrue(state.isUnlimited());
        assertEquals(0L, state.deadlineElapsedMs);

        // Advance 24 hours -> still running, never expires
        clock.advanceElapsed(24L * 3_600_000L);
        assertFalse(logic.isDeadlineReached(state));
        assertEquals(0L, logic.getRemainingMs(state));
        assertEquals(SessionTimerLogic.LABEL_UNLIMITED, logic.formatRemaining(state));
        assertEquals("24:00:00", AutomationTimerCalculator.formatRunningTime(logic.getElapsedMs(state)));

        // Manual stop during unlimited session
        SessionState stopped = logic.stopSession(state, false, "Stopped by user");
        assertFalse(stopped.isRunning());
        assertFalse(stopped.isExpired());
        // Repeated stop is idempotent
        SessionState stoppedAgain = logic.stopSession(stopped, false, "Stopped again");
        assertEquals(SessionState.Status.STOPPED, stoppedAgain.status);
    }

    @Test
    public void preset15And30MinuteSessionsExpireAtExactDeadlines() {
        MutableTimeSource clock = new MutableTimeSource();
        SessionTimerLogic logic = new SessionTimerLogic(clock);

        // 15 minutes
        SessionDuration d15 = SessionDuration.ofPreset(SessionDuration.Preset.MINUTES_15);
        assertEquals(900_000L, d15.getDurationMs());
        SessionState s15 = logic.startSession(d15);

        clock.advanceElapsed(899_999L);
        assertFalse(logic.isDeadlineReached(s15));
        assertEquals(1L, logic.getRemainingMs(s15));

        clock.advanceElapsed(1L);
        assertTrue(logic.isDeadlineReached(s15));
        assertEquals(0L, logic.getRemainingMs(s15));

        // 30 minutes
        SessionDuration d30 = SessionDuration.ofPreset(SessionDuration.Preset.MINUTES_30);
        assertEquals(1_800_000L, d30.getDurationMs());
        SessionState s30 = logic.startSession(d30);

        clock.advanceElapsed(1_000_000L);
        assertFalse(logic.isDeadlineReached(s30));
        assertEquals(800_000L, logic.getRemainingMs(s30));

        clock.advanceElapsed(800_000L);
        assertTrue(logic.isDeadlineReached(s30));
    }

    @Test
    public void customDurationCalculationAndInvalidInputRejection() {
        assertNull(SessionDuration.parseCustomInput(null));
        assertNull(SessionDuration.parseCustomInput(""));
        assertNull(SessionDuration.parseCustomInput("   "));
        assertNull(SessionDuration.parseCustomInput("0"));
        assertNull(SessionDuration.parseCustomInput("-5"));
        assertNull(SessionDuration.parseCustomInput("abc"));
        assertNull(SessionDuration.parseCustomInput("1441"));

        SessionDuration custom = SessionDuration.parseCustomInput(" 45 ");
        assertNotNull(custom);
        assertFalse(custom.isUnlimited());
        assertEquals(45, custom.getMinutes());
        assertEquals(45L * 60_000L, custom.getDurationMs());
        assertEquals("Custom: 45 minutes", custom.getDisplayLabel());
    }

    @Test
    public void deviceWallClockChangesDoNotAffectActiveSessionTimingOrCountdown() {
        MutableTimeSource clock = new MutableTimeSource();
        SessionTimerLogic logic = new SessionTimerLogic(clock);
        SessionState state = logic.startSession(SessionDuration.ofPreset(SessionDuration.Preset.HOURS_1));

        // Jump device wall clock forward and backward wildly -> monotonic timing unaffected
        clock.wallMs += 5L * 3_600_000L;
        assertFalse(logic.isDeadlineReached(state));
        assertEquals(3_600_000L, logic.getRemainingMs(state));

        clock.wallMs -= 10L * 3_600_000L;
        clock.advanceElapsed(600_000L); // +10 real elapsed minutes
        assertEquals(600_000L, logic.getElapsedMs(state));
        assertEquals(3_000_000L, logic.getRemainingMs(state));
        assertEquals("00:50:00", logic.formatRemaining(state));
    }

    private static final class MutableTimeSource implements TimeSource {
        long elapsedMs = 50_000L;
        long wallMs = 1_700_000_000_000L;

        void advanceElapsed(long deltaMs) {
            elapsedMs += deltaMs;
            wallMs += deltaMs;
        }

        @Override
        public long elapsedRealtimeMs() {
            return elapsedMs;
        }

        @Override
        public long currentTimeMillis() {
            return wallMs;
        }
    }
}
