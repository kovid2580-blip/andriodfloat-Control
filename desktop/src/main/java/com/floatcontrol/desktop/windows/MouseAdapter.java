package com.floatcontrol.desktop.windows;

import java.awt.AWTException;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Robot;

/**
 * Abstraction over desktop pointer control so unit tests never move the real mouse.
 */
public interface MouseAdapter {

    void moveMouse(int x, int y);

    int[] getCursorPosition();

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
    }
}
