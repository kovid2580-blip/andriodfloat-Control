package com.floatcontrol.shared;

import com.floatcontrol.shared.timers.HoldToConfirmLogic;
import com.floatcontrol.shared.timers.TimeSource;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HoldToConfirmLogicTest {

    @Test
    public void triggersOnlyAfterFullFiveSecondsAndCancelsCleanlyOnEarlyRelease() {
        AtomicLong elapsed = new AtomicLong(10_000L);
        TimeSource clock = elapsed::get;
        HoldToConfirmLogic hold = new HoldToConfirmLogic(clock);

        assertEquals(5_000L, hold.getHoldDurationMs());
        assertFalse(hold.isHolding());

        // Early release at 4,999ms must NOT trigger
        long id1 = hold.beginHold();
        assertTrue(hold.isHolding());
        assertEquals(5, hold.getRemainingSecondsCeil());

        elapsed.addAndGet(2_500L);
        assertEquals(3, hold.getRemainingSecondsCeil());
        assertFalse(hold.pollTrigger(id1));

        elapsed.addAndGet(2_499L);
        assertEquals(1, hold.getRemainingSecondsCeil());
        assertFalse(hold.pollTrigger(id1));

        hold.cancelHold();
        assertFalse(hold.isHolding());
        elapsed.addAndGet(500L);
        assertFalse(hold.pollTrigger(id1));

        // Full 5,000ms hold triggers exactly once
        long id2 = hold.beginHold();
        elapsed.addAndGet(5_000L);
        assertTrue(hold.pollTrigger(id2));
        assertFalse(hold.isHolding());
        assertFalse(hold.pollTrigger(id2));
    }
}
