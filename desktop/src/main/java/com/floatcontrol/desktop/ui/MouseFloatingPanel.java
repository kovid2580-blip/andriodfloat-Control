package com.floatcontrol.desktop.ui;

import com.floatcontrol.desktop.modes.DesktopMouseModeController;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.shared.modes.MouseFloatingConfig;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Independent always-on-top Mouse Floating Panel containing strictly mouse controls:
 * touchpad/directional cursor movement, Left/Double/Right Click, Scroll Up/Down,
 * Cursor Speed -/+, Minimize/Expand, and 5-second Hold Stop.
 */
public final class MouseFloatingPanel extends JFrame {

    public interface Actions {
        void onCursorMoveDelta(int dx, int dy);

        void onLeftClick();

        void onDoubleClick();

        void onRightClick();

        void onScrollUp();

        void onScrollDown();

        void onSpeedDelta(int deltaPx);

        void onToggleMinimized();

        void onOpenMouseDashboard();

        void onStopMouse();
    }

    private final DesktopConfigStore configStore;
    private final Actions actions;
    private final SwingHoldButtonHelper holdHelper = new SwingHoldButtonHelper();

    private final DotPanel statusDot = new DotPanel();
    private final JLabel lblCoord = new JLabel("(0, 0)");
    private final JButton btnMinExpand = SwingUiKit.makeCompactButton("Min", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
    private final JPanel bodyContainer = new JPanel(new BorderLayout(0, 6));
    private final JLabel lblSpeedVal = new JLabel("28px", SwingConstants.CENTER);
    private final JLabel lblActionStatus = new JLabel("READY");
    private final JButton btnStopMouse = SwingUiKit.makeCompactButton("Stop", ThemePalette.ACCENT_RED_BG, ThemePalette.ACCENT_RED);

    private Point dragOffset;

    public MouseFloatingPanel(DesktopConfigStore configStore, Actions actions) {
        this.configStore = configStore;
        this.actions = actions;

        setTitle("FloatControl Mouse Panel");
        setUndecorated(true);
        setAlwaysOnTop(true);
        setFocusableWindowState(false);
        setType(Type.UTILITY);
        setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);

        JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBackground(ThemePalette.BG_SURFACE);
        root.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.BORDER_SUBTLE, 1),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)
        ));

        // Header
        JPanel header = new JPanel(new BorderLayout(6, 0));
        header.setOpaque(false);

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        left.setOpaque(false);
        JLabel title = new JLabel("FloatControl");
        title.setForeground(ThemePalette.TEXT_PRIMARY);
        title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        JLabel badge = new JLabel("MOUSE");
        badge.setForeground(ThemePalette.ACCENT_PRIMARY);
        badge.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
        badge.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.BORDER_SUBTLE, 1),
                BorderFactory.createEmptyBorder(1, 5, 1, 5)
        ));
        lblCoord.setForeground(ThemePalette.TEXT_SECONDARY);
        lblCoord.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
        left.add(statusDot);
        left.add(title);
        left.add(badge);
        left.add(lblCoord);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        right.setOpaque(false);
        JButton btnDash = SwingUiKit.makeCompactButton("Dash", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_SECONDARY);
        holdHelper.attach(btnDash, true, () -> true, () -> {
            if (actions != null) {
                actions.onOpenMouseDashboard();
            }
        });
        btnMinExpand.addActionListener(e -> {
            if (actions != null) {
                actions.onToggleMinimized();
            }
        });
        JLabel dragHint = new JLabel(":::");
        dragHint.setForeground(ThemePalette.TEXT_MUTED);
        right.add(btnDash);
        right.add(btnMinExpand);
        right.add(dragHint);

        header.add(left, BorderLayout.WEST);
        header.add(right, BorderLayout.EAST);

        // Collapsible Mouse Control Body
        bodyContainer.setOpaque(false);

        JPanel touchpad = new JPanel(new BorderLayout());
        touchpad.setBackground(ThemePalette.BG_ELEVATED);
        touchpad.setBorder(BorderFactory.createLineBorder(ThemePalette.ACCENT_PRIMARY, 1));
        touchpad.setPreferredSize(new Dimension(250, 68));
        JLabel padHint = new JLabel("Drag here to steer mouse cursor", SwingConstants.CENTER);
        padHint.setForeground(ThemePalette.TEXT_SECONDARY);
        padHint.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        touchpad.add(padHint, BorderLayout.CENTER);
        attachTouchpadDrag(touchpad);

        // Direction + Speed row
        JPanel navSpeedRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        navSpeedRow.setOpaque(false);
        JButton btnLeft = SwingUiKit.makeCompactButton("◀", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
        JButton btnUp = SwingUiKit.makeCompactButton("▲", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
        JButton btnDown = SwingUiKit.makeCompactButton("▼", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
        JButton btnRight = SwingUiKit.makeCompactButton("▶", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
        JButton btnSpdDown = SwingUiKit.makeCompactButton("-", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
        JButton btnSpdUp = SwingUiKit.makeCompactButton("+", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);

        lblSpeedVal.setForeground(ThemePalette.TEXT_PRIMARY);
        lblSpeedVal.setFont(new Font(Font.MONOSPACED, Font.BOLD, 10));
        lblSpeedVal.setPreferredSize(new Dimension(38, 18));

        btnLeft.addActionListener(e -> moveStep(-1, 0));
        btnUp.addActionListener(e -> moveStep(0, -1));
        btnDown.addActionListener(e -> moveStep(0, 1));
        btnRight.addActionListener(e -> moveStep(1, 0));
        btnSpdDown.addActionListener(e -> {
            if (actions != null) {
                actions.onSpeedDelta(-MouseFloatingConfig.CURSOR_SPEED_DELTA_PX);
            }
        });
        btnSpdUp.addActionListener(e -> {
            if (actions != null) {
                actions.onSpeedDelta(MouseFloatingConfig.CURSOR_SPEED_DELTA_PX);
            }
        });

        navSpeedRow.add(btnLeft);
        navSpeedRow.add(btnUp);
        navSpeedRow.add(btnDown);
        navSpeedRow.add(btnRight);
        navSpeedRow.add(btnSpdDown);
        navSpeedRow.add(lblSpeedVal);
        navSpeedRow.add(btnSpdUp);

        // Click & Scroll Row
        JPanel actionsRow = new JPanel(new GridLayout(1, 5, 4, 0));
        actionsRow.setOpaque(false);
        JButton btnLClick = SwingUiKit.makeCompactButton("L-Click", ThemePalette.ACCENT_PRIMARY, ThemePalette.TEXT_PRIMARY);
        JButton btn2xClick = SwingUiKit.makeCompactButton("2x", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
        JButton btnRClick = SwingUiKit.makeCompactButton("R-Click", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
        JButton btnScrUp = SwingUiKit.makeCompactButton("Scr ▲", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
        JButton btnScrDown = SwingUiKit.makeCompactButton("Scr ▼", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);

        btnLClick.addActionListener(e -> {
            if (actions != null) {
                actions.onLeftClick();
            }
        });
        btn2xClick.addActionListener(e -> {
            if (actions != null) {
                actions.onDoubleClick();
            }
        });
        btnRClick.addActionListener(e -> {
            if (actions != null) {
                actions.onRightClick();
            }
        });
        btnScrUp.addActionListener(e -> {
            if (actions != null) {
                actions.onScrollUp();
            }
        });
        btnScrDown.addActionListener(e -> {
            if (actions != null) {
                actions.onScrollDown();
            }
        });

        actionsRow.add(btnLClick);
        actionsRow.add(btn2xClick);
        actionsRow.add(btnRClick);
        actionsRow.add(btnScrUp);
        actionsRow.add(btnScrDown);

        bodyContainer.add(touchpad, BorderLayout.NORTH);
        bodyContainer.add(navSpeedRow, BorderLayout.CENTER);
        bodyContainer.add(actionsRow, BorderLayout.SOUTH);

        // Bottom row (visible even when minimized)
        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.setOpaque(false);
        lblActionStatus.setForeground(ThemePalette.ACCENT_GREEN);
        lblActionStatus.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));

        // Stop Floating Mouse requires 5s press-and-hold
        holdHelper.attach(btnStopMouse, true, () -> true, () -> {
            if (actions != null) {
                actions.onStopMouse();
            }
        });
        bottom.add(lblActionStatus, BorderLayout.CENTER);
        bottom.add(btnStopMouse, BorderLayout.EAST);

        root.add(header, BorderLayout.NORTH);
        root.add(bodyContainer, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
        pack();

        MouseFloatingConfig mc = configStore.getMouseConfig();
        if (mc.panelX >= -8000 && mc.panelY >= -8000 && (mc.panelX != -1 || mc.panelY != -1)) {
            setLocation(mc.panelX, mc.panelY);
        } else {
            setLocation(40, 80);
        }

        attachWindowDrag(header);
    }

    public void updateState(DesktopMouseModeController controller) {
        boolean active = controller.isActive();
        boolean minimized = controller.isMinimized();
        statusDot.setDotColor(active ? ThemePalette.ACCENT_GREEN : ThemePalette.ACCENT_RED);
        lblCoord.setText("(" + controller.getTargetX() + ", " + controller.getTargetY() + ")");
        lblSpeedVal.setText(controller.getCursorSpeedStepPx() + "px");
        lblActionStatus.setText(controller.getLastAction());
        lblActionStatus.setForeground(active ? ThemePalette.ACCENT_GREEN : ThemePalette.TEXT_SECONDARY);

        bodyContainer.setVisible(!minimized);
        btnMinExpand.setText(minimized ? "Exp" : "Min");
        pack();
    }

    @Override
    public void setVisible(boolean visible) {
        if (!visible) {
            holdHelper.cancelAll();
        }
        super.setVisible(visible);
    }

    @Override
    public void dispose() {
        holdHelper.cancelAll();
        super.dispose();
    }

    private void moveStep(int dirX, int dirY) {
        if (actions != null) {
            int step = MouseFloatingConfig.clampCursorStep(configStore.getMouseConfig().cursorSpeedStepPx);
            actions.onCursorMoveDelta(dirX * step, dirY * step);
        }
    }

    private void attachTouchpadDrag(JPanel pad) {
        pad.setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        final int[] last = new int[2];
        pad.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                last[0] = e.getXOnScreen();
                last[1] = e.getYOnScreen();
            }
        });
        pad.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                int dx = e.getXOnScreen() - last[0];
                int dy = e.getYOnScreen() - last[1];
                last[0] = e.getXOnScreen();
                last[1] = e.getYOnScreen();
                float gain = Math.max(1.0f, configStore.getMouseConfig().cursorSpeedStepPx / 16f);
                if (actions != null && (dx != 0 || dy != 0)) {
                    actions.onCursorMoveDelta(Math.round(dx * gain), Math.round(dy * gain));
                }
            }
        });
    }

    private void attachWindowDrag(JPanel header) {
        header.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        header.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragOffset = e.getPoint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (dragOffset != null) {
                    Point loc = getLocation();
                    configStore.saveMousePanelPosition(loc.x, loc.y);
                    dragOffset = null;
                }
            }
        });
        header.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragOffset != null) {
                    Point loc = getLocation();
                    setLocation(loc.x + e.getX() - dragOffset.x, loc.y + e.getY() - dragOffset.y);
                }
            }
        });
    }

    private static final class DotPanel extends JPanel {
        private Color color = ThemePalette.ACCENT_RED;

        DotPanel() {
            setOpaque(false);
            setPreferredSize(new Dimension(10, 10));
        }

        void setDotColor(Color c) {
            this.color = c;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.fillOval(1, 1, 8, 8);
            g2.setColor(ThemePalette.BORDER_SUBTLE);
            g2.setStroke(new BasicStroke(1f));
            g2.drawOval(1, 1, 8, 8);
            g2.dispose();
        }
    }
}
