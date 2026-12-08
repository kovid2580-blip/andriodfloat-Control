package com.floatcontrol;

import com.floatcontrol.automation.KeepAwakeController;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class KeepAwakeControllerTest {

    private FakeAutomationHarness.FakeScheduler scheduler;
    private FakeAutomationHarness.FakeGestureExecutor executor;
    private KeepAwakeController controller;
    private boolean keepScreenOnFlag;

    @Before
    public void setUp() {
        scheduler = new FakeAutomationHarness.FakeScheduler();
        executor = new FakeAutomationHarness.FakeGestureExecutor();
        controller = new KeepAwakeController(executor, scheduler, scheduler);
        keepScreenOnFlag = false;
    }

    @Test
    public void togglesKeepScreenOnAndDispatchesEvery30Seconds() {
        KeepAwakeController.KeepAwakeHost host = keepOn -> keepScreenOnFlag = keepOn;

        assertTrue(controller.start(host));
        assertTrue(controller.isRunning());
        assertTrue(keepScreenOnFlag);

        scheduler.advanceBy(29_999L);
        assertEquals(0, executor.dispatched.size());

        scheduler.advanceBy(1L);
        assertEquals(1, executor.dispatched.size());
        FakeAutomationHarness.RecordedGesture tap = executor.dispatched.get(0);
        assertEquals(5f, tap.x1, 0.01f);
        assertEquals(5f, tap.y1, 0.01f);
        assertEquals(KeepAwakeController.MICRO_GESTURE_DURATION_MS, tap.durationMs);

        tap.callback.onCompleted();
        scheduler.advanceBy(30_000L);
        assertEquals(2, executor.dispatched.size());

        controller.stop("Stopped");
        assertFalse(controller.isRunning());
        assertFalse(keepScreenOnFlag);
        assertEquals(0, scheduler.pendingCount());
    }

    @Test
    public void dispatchFailureClearsKeepScreenOnAndStops() {
        executor.acceptTap = false;
        KeepAwakeController.KeepAwakeHost host = keepOn -> keepScreenOnFlag = keepOn;

        assertTrue(controller.start(host));
        assertTrue(keepScreenOnFlag);

        scheduler.advanceBy(30_000L);
        assertFalse(controller.isRunning());
        assertFalse(keepScreenOnFlag);
        assertEquals(0, scheduler.pendingCount());
    }
}
