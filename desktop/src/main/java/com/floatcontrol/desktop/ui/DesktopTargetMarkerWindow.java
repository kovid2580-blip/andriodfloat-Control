package com.floatcontrol.desktop.ui;

import com.floatcontrol.shared.movement.MovementBounds;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.util.function.Supplier;

import javax.swing.JPanel;
import javax.swing.JWindow;

/**
 * Draggable always-on-top circular target handle used to position Gamer Mode
 * MOVE and JUMP coordinates on Windows without stealing keyboard focus.
 */
public final class DesktopTargetMarkerWindow extends JWindow {

    public enum MarkerType {
        MOVE,
        JUMP
    }

    public interface DragListener {
        void onMarkerMoved(DesktopTargetMarkerWindow marker, int centerX, int centerY);
    }

    public static final int MARKER_SIZE_PX = 48;

    private final MarkerType markerType;
    private final Supplier<MovementBounds> boundsSupplier;
    private DragListener dragListener;
    private Point dragOffset;

    public DesktopTargetMarkerWindow(
            MarkerType markerType,
            float centerX,
            float centerY,
            Supplier<MovementBounds> boundsSupplier
    ) {
        this.markerType = markerType;
        this.boundsSupplier = boundsSupplier;

        setAlwaysOnTop(true);
        setFocusableWindowState(false);
        setType(Type.UTILITY);
        setSize(MARKER_SIZE_PX, MARKER_SIZE_PX);

        try {
            setBackground(new Color(0, 0, 0, 0));
        } catch (RuntimeException ignored) {
            setBackground(ThemePalette.BG_SURFACE);
        }

        JPanel badge = new MarkerCirclePanel(markerType);
        badge.setPreferredSize(new Dimension(MARKER_SIZE_PX, MARKER_SIZE_PX));
        badge.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        setContentPane(badge);

        moveToCenter(centerX, centerY);
        attachDragSupport(badge);
    }

    public MarkerType getMarkerType() {
        return markerType;
    }

    public void setDragListener(DragListener dragListener) {
        this.dragListener = dragListener;
    }

    public int getCenterScreenX() {
        return getX() + (MARKER_SIZE_PX / 2);
    }

    public int getCenterScreenY() {
        return getY() + (MARKER_SIZE_PX / 2);
    }

    public void moveToCenter(float centerX, float centerY) {
        MovementBounds bounds = safeBounds();
        int topLeftX = clampX(Math.round(centerX - (MARKER_SIZE_PX / 2f)), bounds);
        int topLeftY = clampY(Math.round(centerY - (MARKER_SIZE_PX / 2f)), bounds);
        setLocation(topLeftX, topLeftY);
    }

    private MovementBounds safeBounds() {
        MovementBounds b = boundsSupplier != null ? boundsSupplier.get() : null;
        return b != null ? b : MovementBounds.ofSize(1920f, 1080f, 0f);
    }

    private int clampX(int x, MovementBounds b) {
        int min = Math.round(b.originX);
        int max = Math.max(min, Math.round(b.originX + b.width) - MARKER_SIZE_PX);
        return Math.max(min, Math.min(max, x));
    }

    private int clampY(int y, MovementBounds b) {
        int min = Math.round(b.originY);
        int max = Math.max(min, Math.round(b.originY + b.height) - MARKER_SIZE_PX);
        return Math.max(min, Math.min(max, y));
    }

    private void attachDragSupport(JPanel panel) {
        panel.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragOffset = e.getPoint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                dragOffset = null;
                if (dragListener != null) {
                    dragListener.onMarkerMoved(
                            DesktopTargetMarkerWindow.this,
                            getCenterScreenX(),
                            getCenterScreenY()
                    );
                }
            }
        });
        panel.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragOffset == null) {
                    return;
                }
                MovementBounds bounds = safeBounds();
                Point loc = getLocation();
                int nextX = clampX(loc.x + e.getX() - dragOffset.x, bounds);
                int nextY = clampY(loc.y + e.getY() - dragOffset.y, bounds);
                setLocation(nextX, nextY);
                if (dragListener != null) {
                    dragListener.onMarkerMoved(
                            DesktopTargetMarkerWindow.this,
                            getCenterScreenX(),
                            getCenterScreenY()
                    );
                }
            }
        });
    }

    private static final class MarkerCirclePanel extends JPanel {
        private final MarkerType type;

        MarkerCirclePanel(MarkerType type) {
            this.type = type;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            Color accent = type == MarkerType.MOVE ? ThemePalette.ACCENT_PRIMARY : ThemePalette.ACCENT_GREEN;
            Color fill = type == MarkerType.MOVE
                    ? new Color(0x13, 0x24, 0x3A, 225)
                    : new Color(0x14, 0x2E, 0x1D, 225);

            g2.setColor(fill);
            g2.fillOval(2, 2, MARKER_SIZE_PX - 4, MARKER_SIZE_PX - 4);
            g2.setColor(accent);
            g2.setStroke(new BasicStroke(2.2f));
            g2.drawOval(2, 2, MARKER_SIZE_PX - 4, MARKER_SIZE_PX - 4);

            // Crosshair dot
            int cx = MARKER_SIZE_PX / 2;
            int cy = MARKER_SIZE_PX / 2;
            g2.fillOval(cx - 2, cy - 2, 4, 4);

            String label = type == MarkerType.MOVE ? "MOVE" : "JUMP";
            g2.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
            FontMetrics fm = g2.getFontMetrics();
            int tw = fm.stringWidth(label);
            g2.setColor(ThemePalette.TEXT_PRIMARY);
            g2.drawString(label, (MARKER_SIZE_PX - tw) / 2, 16);

            g2.dispose();
        }
    }
}
