package com.floatcontrol;

import com.floatcontrol.automation.RandomBounceController;

import org.junit.Before;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class RandomBounceControllerTest {

    private FakeAutomationHarness.FakeScheduler scheduler;
    private FakeAutomationHarness.FakeGestureExecutor executor;
    private RandomBounceController controller;

    @Before
    public void setUp() {
        scheduler = new FakeAutomationHarness.FakeScheduler();
        executor = new FakeAutomationHarness.FakeGestureExecutor();
        controller = new RandomBounceController(executor, scheduler, scheduler, new Random(42L));
    }

    @Test
    public void horizontalBoundaryCollisionReversesVxAndClamps() {
        // Right boundary collision
        assertTrue(controller.startWithInitialState(
                1000f, 1000f, 950f, 500f, 1f, 0.5f, 500f, 0f
        ));
        assertTrue(controller.getVx() > 0f);
        assertTrue(controller.advanceByDeltaSeconds(0.5f));
        assertTrue(controller.getVx() < 0f);
        assertTrue(controller.getX() <= controller.getMaxX());
        assertTrue(controller.getX() >= controller.getMinX());

        // Left boundary collision
        controller.stop("reset");
        assertTrue(controller.startWithInitialState(
                1000f, 1000f, 40f, 500f, -1f, 0.5f, 500f, 0f
        ));
        assertTrue(controller.getVx() < 0f);
        assertTrue(controller.advanceByDeltaSeconds(0.5f));
        assertTrue(controller.getVx() > 0f);
        assertTrue(controller.getX() >= controller.getMinX());
    }

    @Test
    public void verticalBoundaryCollisionReversesVyAndClamps() {
        // Bottom boundary collision
        assertTrue(controller.startWithInitialState(
                1000f, 1000f, 500f, 950f, 0.5f, 1f, 500f, 0f
        ));
        assertTrue(controller.getVy() > 0f);
        assertTrue(controller.advanceByDeltaSeconds(0.5f));
        assertTrue(controller.getVy() < 0f);
        assertTrue(controller.getY() <= controller.getMaxY());
        assertTrue(controller.getY() >= controller.getMinY());

        // Top boundary collision
        controller.stop("reset");
        assertTrue(controller.startWithInitialState(
                1000f, 1000f, 500f, 40f, 0.5f, -1f, 500f, 0f
        ));
        assertTrue(controller.getVy() < 0f);
        assertTrue(controller.advanceByDeltaSeconds(0.5f));
        assertTrue(controller.getVy() > 0f);
        assertTrue(controller.getY() >= controller.getMinY());
    }

    @Test
    public void cornerCollisionReversesBothComponentsAndKeepsOutwardHeading() {
        assertTrue(controller.startWithInitialState(
                1000f, 1000f, 960f, 960f, 1f, 1f, 600f, 0.5f
        ));
        assertTrue(controller.getVx() > 0f);
        assertTrue(controller.getVy() > 0f);

        assertTrue(controller.advanceByDeltaSeconds(0.3f));
        assertTrue(controller.getVx() < 0f);
        assertTrue(controller.getVy() < 0f);
        assertTrue(controller.getX() >= controller.getMinX() && controller.getX() <= controller.getMaxX());
        assertTrue(controller.getY() >= controller.getMinY() && controller.getY() <= controller.getMaxY());
    }

    @Test
    public void randomDirectionVariationChangesHeadingAcrossCollisions() {
        RandomBounceController noisy = new RandomBounceController(
                executor, scheduler, scheduler, new Random(12345L)
        );
        assertTrue(noisy.startWithInitialState(
                1000f, 1000f, 950f, 500f, 0.7f, 0.7f, 500f, 1.0f
        ));
        double beforeRatio = Math.abs(noisy.getVy() / noisy.getVx());
        assertTrue(noisy.advanceByDeltaSeconds(0.5f));
        double afterRatio = Math.abs(noisy.getVy() / noisy.getVx());

        assertNotEquals(beforeRatio, afterRatio, 1e-4);
    }

    @Test
    public void zeroAndAxisAlignedVelocitiesAreNormalizedToDiagonal() {
        assertTrue(controller.startWithInitialState(
                1000f, 1000f, 500f, 500f, 0f, 0f, 400f, 0.35f
        ));
        float minAxis = 400f * RandomBounceController.MIN_AXIS_VELOCITY_RATIO - 0.1f;
        assertTrue(Math.abs(controller.getVx()) >= minAxis);
        assertTrue(Math.abs(controller.getVy()) >= minAxis);

        controller.stop("reset");
        assertTrue(controller.startWithInitialState(
                1000f, 1000f, 500f, 500f, 1f, 0f, 400f, 0.35f
        ));
        assertTrue(Math.abs(controller.getVx()) >= minAxis);
        assertTrue(Math.abs(controller.getVy()) >= minAxis);
    }

    @Test
    public void coordinatesAreClampedOnExtremeStartAndDisplayResize() {
        assertTrue(controller.startWithInitialState(
                1080f, 1920f, -500f, 99999f, 1f, 1f, 360f, 0.35f
        ));
        assertEquals(controller.getMinX(), controller.getX(), 0.01f);
        assertEquals(controller.getMaxY(), controller.getY(), 0.01f);

        // Rotate / shrink display bounds -> coordinates re-clamp safely
        controller.updateDisplayBounds(720f, 480f);
        assertTrue(controller.getX() >= controller.getMinX() && controller.getX() <= controller.getMaxX());
        assertTrue(controller.getY() >= controller.getMinY() && controller.getY() <= controller.getMaxY());
    }

    @Test
    public void sessionInvalidationAndEmergencyStopHaltMovementAndIgnoreLateCallbacks() {
        assertTrue(controller.start(1080f, 1920f, 360f, 0.35f));
        scheduler.advanceBy(0L);
        assertEquals(1, executor.dispatched.size());
        assertTrue(controller.isGestureInFlight());

        // Emergency stop while gesture is in-flight
        controller.emergencyStop("Emergency stop");
        assertFalse(controller.isRunning());
        assertFalse(controller.isGestureInFlight());
        assertEquals(0f, controller.getVx(), 0.01f);
        assertEquals(0f, controller.getVy(), 0.01f);
        assertEquals(0, scheduler.pendingCount());

        // Late onCompleted from invalidated session must NOT schedule next swipe
        executor.dispatched.get(0).callback.onCompleted();
        scheduler.advanceBy(1000L);
        assertFalse(controller.isRunning());
        assertEquals(1, executor.dispatched.size());

        // Repeated emergencyStop calls are idempotent
        controller.emergencyStop("Emergency stop");
        assertFalse(controller.isRunning());
    }

    @Test
    public void gestureStepsChainWithoutOverlapAndStopOnDispatchFailure() {
        assertTrue(controller.start(1080f, 1920f, 360f, 0.35f));
        scheduler.advanceBy(0L);
        assertEquals(1, executor.dispatched.size());
        assertEquals(RandomBounceController.STEP_DURATION_MS, executor.dispatched.get(0).durationMs);

        executor.dispatched.get(0).callback.onCompleted();
        assertFalse(controller.isGestureInFlight());
        scheduler.advanceBy(RandomBounceController.STEP_PAUSE_MS);
        assertEquals(2, executor.dispatched.size());

        // Dispatch failure stops cleanly
        executor.acceptSwipe = false;
        executor.dispatched.get(1).callback.onCompleted();
        scheduler.advanceBy(RandomBounceController.STEP_PAUSE_MS);
        assertFalse(controller.isRunning());
        assertEquals(0, scheduler.pendingCount());
    }
}
