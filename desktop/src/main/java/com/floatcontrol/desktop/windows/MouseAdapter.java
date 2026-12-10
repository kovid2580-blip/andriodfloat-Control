package com.floatcontrol.desktop.windows;

import java.awt.AWTException;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Robot;
import java.awt.event.InputEvent;

/**
 * Abstraction over desktop pointer control so unit tests never move or click the real mouse.
 */
public interface MouseAdapter {

    void moveMouse(int x, int y);

    int[] getCursorPosition();

    default void leftClick(int x, int y) {
    }

    default void doubleClick(int x, int y) {
    }

    default void rightClick(int x, int y) {
    }

    default void scrollAt(int x, int y, int wheelAmount) {
    }

    default void swipeDrag(int startX, int startY, int endX, int endY, long durationMs) {
    }

    final class AwtRobotMouseAdapter implements MouseAdapter {
        private final Robot robot;

        public AwtRobotMouseAdapter() throws AWTException {
            this.robot = new Robot();
            this.robot.setAutoDelay(0);
        }

        @Override
        public void moveMouse(int x, int y) {
            robot.mouseMove(x, y);
        }

        @Override
        public int[] getCursorPosition() {
            try {
                PointerInfo info = MouseInfo.getPointerInfo();
                if (info != null && info.getLocation() != null) {
                    Point p = info.getLocation();
                    return new int[]{p.x, p.y};
                }
            } catch (RuntimeException ignored) {
                // Pointer info unavailable on headless/locked desktop.
            }
            return new int[]{0, 0};
        }

        @Override
        public void leftClick(int x, int y) {
            robot.mouseMove(x, y);
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        }

        @Override
        public void doubleClick(int x, int y) {
            robot.mouseMove(x, y);
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
            robot.delay(65);
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        }

        @Override
        public void rightClick(int x, int y) {
            robot.mouseMove(x, y);
            robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
            robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
        }

        @Override
        public void scrollAt(int x, int y, int wheelAmount) {
            robot.mouseMove(x, y);
            robot.mouseWheel(wheelAmount);
        }

        @Override
        public void swipeDrag(int startX, int startY, int endX, int endY, long durationMs) {
            int steps = 12;
            int stepDelay = (int) Math.max(8L, durationMs / steps);
            robot.mouseMove(startX, startY);
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
            try {
                for (int i = 1; i <= steps; i++) {
                    float t = i / (float) steps;
                    int ix = Math.round(startX + (endX - startX) * t);
                    int iy = Math.round(startY + (endY - startY) * t);
                    robot.mouseMove(ix, iy);
                    robot.delay(stepDelay);
                }
            } finally {
                robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
            }
        }
    }
}
