package com.floatcontrol.shared;

import com.floatcontrol.shared.movement.MovementBounds;
import com.floatcontrol.shared.movement.RandomBounceEngine;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class RandomBounceEngineTest {

    @Test
    public void handlesHorizontalVerticalAndCornerCollisionsWithinSafeBounds() {
        RandomBounceEngine engine = new RandomBounceEngine(new Random(42L));
        MovementBounds bounds = MovementBounds.ofSize(1000f, 1000f, 24f);

        // Horizontal right collision
        long sid = engine.startWithState(bounds, 960f, 500f, 1f, 0.5f, 500f, 0f);
        assertEquals(1L, sid);
        RandomBounceEngine.StepResult resX = engine.advance(0.4f);
        assertTrue(resX.collidedX);
        assertTrue(engine.getVx() < 0f);
        assertTrue(bounds.contains(engine.getX(), engine.getY()));

        // Vertical top collision
        engine.startWithState(bounds, 500f, 35f, 0.5f, -1f, 500f, 0f);
        RandomBounceEngine.StepResult resY = engine.advance(0.4f);
        assertTrue(resY.collidedY);
        assertTrue(engine.getVy() > 0f);
        assertTrue(bounds.contains(engine.getX(), engine.getY()));

        // Corner collision
        engine.startWithState(bounds, 960f, 960f, 1f, 1f, 600f, 0.5f);
        RandomBounceEngine.StepResult corner = engine.advance(0.3f);
        assertTrue(corner.collidedX && corner.collidedY);
        assertTrue(engine.getVx() < 0f && engine.getVy() < 0f);
        assertTrue(bounds.contains(engine.getX(), engine.getY()));
    }

    @Test
    public void supportsNegativeMultiMonitorVirtualDesktopCoordinates() {
        RandomBounceEngine engine = new RandomBounceEngine(new Random(7L));
        MovementBounds multiMonitor = new MovementBounds(-1920f, -1080f, 3840f, 2160f, 30f);

        engine.startWithState(multiMonitor, -1870f, -500f, -1f, 0.6f, 500f, 0.2f);
        RandomBounceEngine.StepResult step = engine.advance(0.4f);
        assertTrue(step.collidedX);
        assertTrue(engine.getVx() > 0f);
        assertTrue(multiMonitor.contains(engine.getX(), engine.getY()));
    }

    @Test
    public void randomVariationChangesAngleWhilePreventingZeroVelocity() {
        RandomBounceEngine engine = new RandomBounceEngine(new Random(123L));
        MovementBounds bounds = MovementBounds.ofSize(1000f, 1000f, 20f);

        engine.startWithState(bounds, 960f, 500f, 0f, 0f, 450f, 1.0f);
        float minAxis = 450f * RandomBounceEngine.MIN_AXIS_VELOCITY_RATIO - 0.1f;
        assertTrue(Math.abs(engine.getVx()) >= minAxis);
        assertTrue(Math.abs(engine.getVy()) >= minAxis);

        double beforeRatio = Math.abs(engine.getVy() / engine.getVx());
        assertTrue(engine.advance(0.5f).collided());
        double afterRatio = Math.abs(engine.getVy() / engine.getVx());
        assertNotEquals(beforeRatio, afterRatio, 1e-4);
        assertTrue(Math.abs(engine.getVx()) >= minAxis);
        assertTrue(Math.abs(engine.getVy()) >= minAxis);
    }

    @Test
    public void boundsUpdateAndSessionInvalidationWorkSafely() {
        RandomBounceEngine engine = new RandomBounceEngine(new Random(99L));
        long s1 = engine.start(MovementBounds.ofSize(1920f, 1080f, 24f), 400f, 0.35f);
        assertTrue(engine.isRunning());

        MovementBounds smaller = MovementBounds.ofSize(640f, 480f, 24f);
        engine.updateBounds(smaller);
        assertTrue(smaller.contains(engine.getX(), engine.getY()));

        engine.invalidateAndReset();
        assertFalse(engine.isRunning());
        assertNotEquals(s1, engine.getSessionId());
        assertEquals(0f, engine.getVx(), 0.01f);
        assertEquals(0f, engine.getVy(), 0.01f);
    }
}
