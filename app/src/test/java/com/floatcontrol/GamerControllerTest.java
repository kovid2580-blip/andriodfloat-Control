package com.floatcontrol;

import com.floatcontrol.automation.GamerController;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GamerControllerTest {

    private FakeAutomationHarness.FakeScheduler scheduler;
    private FakeAutomationHarness.FakeGestureExecutor executor;
    private GamerController controller;
    private List<Boolean> stateEvents;

    @Before
    public void setUp() {
        scheduler = new FakeAutomationHarness.FakeScheduler();
        executor = new FakeAutomationHarness.FakeGestureExecutor();
        controller = new GamerController(executor, scheduler, scheduler);
        stateEvents = new ArrayList<>();
        controller.setStateListener((running, reason) -> stateEvents.add(running));
    }

    @Test
    public void executesMoveDelayJumpAndRepeatsAt60Seconds() {
        assertTrue(controller.start(300f, 800f, 900f, 750f));
        assertTrue(controller.isRunning());

        // Immediate post runs MOVE swipe
        scheduler.advanceBy(0L);
        assertEquals(1, executor.dispatched.size());
        FakeAutomationHarness.RecordedGesture move = executor.dispatched.get(0);
        assertEquals("SWIPE", move.kind);
        assertEquals(300f, move.x1, 0.01f);
        assertEquals(800f, move.y1, 0.01f);
        assertEquals(300f, move.x2, 0.01f);
        assertEquals(650f, move.y2, 0.01f);
        assertEquals(500L, move.durationMs);
        assertTrue(controller.isGestureInFlight());

        // Complete MOVE -> waits 150ms before JUMP
        move.callback.onCompleted();
        scheduler.advanceBy(149L);
        assertEquals(1, executor.dispatched.size());

        scheduler.advanceBy(1L);
        assertEquals(2, executor.dispatched.size());
        FakeAutomationHarness.RecordedGesture jump = executor.dispatched.get(1);
        assertEquals("TAP", jump.kind);
        assertEquals(900f, jump.x1, 0.01f);
        assertEquals(750f, jump.y1, 0.01f);
        assertEquals(50L, jump.durationMs);

        // Complete JUMP -> schedules next cycle in 60,000ms
        jump.callback.onCompleted();
        assertFalse(controller.isGestureInFlight());

        scheduler.advanceBy(59_999L);
        assertEquals(2, executor.dispatched.size());

        scheduler.advanceBy(1L);
        assertEquals(3, executor.dispatched.size());
        assertEquals("SWIPE", executor.dispatched.get(2).kind);
    }

    @Test
    public void clampsMoveEndYToZeroWhenNearTopEdge() {
        assertTrue(controller.start(200f, 80f, 500f, 500f));
        scheduler.advanceBy(0L);
        assertEquals(1, executor.dispatched.size());
        assertEquals(0f, executor.dispatched.get(0).y2, 0.01f);
    }

    @Test
    public void idempotentStartDoesNotCreateDuplicateLoops() {
        assertTrue(controller.start(300f, 800f, 900f, 750f));
        assertTrue(controller.start(300f, 800f, 900f, 750f));
        scheduler.advanceBy(0L);
        assertEquals(1, executor.dispatched.size());
        assertEquals(1, stateEvents.size());
    }

    @Test
    public void stopCancelsPendingTasksAndIgnoresLateCallbacks() {
        assertTrue(controller.start(300f, 800f, 900f, 750f));
        scheduler.advanceBy(0L);
        FakeAutomationHarness.RecordedGesture move = executor.dispatched.get(0);

        controller.stop("User stopped");
        assertFalse(controller.isRunning());
        assertEquals(0, scheduler.pendingCount());

        // Late callback after stop must not schedule jump
        move.callback.onCompleted();
        scheduler.advanceBy(1000L);
        assertEquals(1, executor.dispatched.size());
    }

    @Test
    public void dispatchFailureStopsAutomationImmediately() {
        executor.acceptSwipe = false;
        assertTrue(controller.start(300f, 800f, 900f, 750f));
        scheduler.advanceBy(0L);

        assertFalse(controller.isRunning());
        assertFalse(controller.isGestureInFlight());
        assertEquals(0, scheduler.pendingCount());
        assertEquals(Boolean.FALSE, stateEvents.get(stateEvents.size() - 1));
    }

    @Test
    public void cancelledGestureStopsAutomationImmediately() {
        assertTrue(controller.start(300f, 800f, 900f, 750f));
        scheduler.advanceBy(0L);

        executor.dispatched.get(0).callback.onCancelled();
        assertFalse(controller.isRunning());
        assertFalse(controller.isGestureInFlight());
        assertEquals(0, scheduler.pendingCount());
    }
}
