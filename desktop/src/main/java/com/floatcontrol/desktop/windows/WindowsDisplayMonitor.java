package com.floatcontrol.desktop.windows;

import com.floatcontrol.shared.movement.MovementBounds;

import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;

/**
 * Computes single-monitor and virtual multi-monitor bounds using Java AWT GraphicsEnvironment.
 */
public final class WindowsDisplayMonitor {

    private WindowsDisplayMonitor() {
    }

    public static MovementBounds getMovementBounds(boolean multiMonitor, float marginPx) {
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            if (ge == null) {
                return MovementBounds.ofSize(1920f, 1080f, marginPx);
            }
            if (!multiMonitor) {
                GraphicsDevice primary = ge.getDefaultScreenDevice();
                if (primary != null && primary.getDefaultConfiguration() != null) {
                    Rectangle r = primary.getDefaultConfiguration().getBounds();
                    return new MovementBounds(r.x, r.y, r.width, r.height, marginPx);
                }
            }
            GraphicsDevice[] devices = ge.getScreenDevices();
            if (devices == null || devices.length == 0) {
                return MovementBounds.ofSize(1920f, 1080f, marginPx);
            }
            Rectangle union = computeVirtualBounds(devices);
            return new MovementBounds(union.x, union.y, union.width, union.height, marginPx);
        } catch (RuntimeException e) {
            return MovementBounds.ofSize(1920f, 1080f, marginPx);
        }
    }

    public static Rectangle computeVirtualBounds(GraphicsDevice[] devices) {
        Rectangle union = null;
        for (GraphicsDevice device : devices) {
            if (device == null) {
                continue;
            }
            GraphicsConfiguration gc = device.getDefaultConfiguration();
            if (gc == null) {
                continue;
            }
            Rectangle b = gc.getBounds();
            if (union == null) {
                union = new Rectangle(b);
            } else {
                union = union.union(b);
            }
        }
        return union != null ? union : new Rectangle(0, 0, 1920, 1080);
    }

    public static String getMonitorSummary() {
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            if (ge == null) {
                return "Display info unavailable";
            }
            GraphicsDevice[] devices = ge.getScreenDevices();
            if (devices == null || devices.length == 0) {
                return "0 monitors";
            }
            Rectangle union = computeVirtualBounds(devices);
            return devices.length + (devices.length == 1 ? " monitor" : " monitors")
                    + " (virtual " + union.width + "x" + union.height
                    + " @ " + union.x + "," + union.y + ")";
        } catch (RuntimeException e) {
            return "Display info unavailable";
        }
    }
}
