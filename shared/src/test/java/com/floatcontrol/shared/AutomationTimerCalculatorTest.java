package com.floatcontrol.shared;

import com.floatcontrol.shared.timers.AutomationTimerCalculator;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class AutomationTimerCalculatorTest {

    @Test
    public void formatsRunningTimeAndDeadlineCountdownsAccurately() {
        assertEquals("00:00:00", AutomationTimerCalculator.formatRunningTime(0L));
        assertEquals("00:12:35", AutomationTimerCalculator.formatRunningTime(755_000L));
        assertEquals("01:01:01", AutomationTimerCalculator.formatRunningTime(3_661_999L));

        assertEquals("STOPPED", AutomationTimerCalculator.formatNextAction(false, false, 50_000L, 10_000L));
        assertEquals("EXECUTING", AutomationTimerCalculator.formatNextAction(true, true, 50_000L, 10_000L));
        assertEquals("42s", AutomationTimerCalculator.formatNextAction(true, false, 52_000L, 10_000L));
        assertEquals("1s", AutomationTimerCalculator.formatNextAction(true, false, 10_050L, 10_000L));
        assertEquals(0L, AutomationTimerCalculator.computeRemainingMs(true, false, 9_000L, 10_000L));
    }
}
