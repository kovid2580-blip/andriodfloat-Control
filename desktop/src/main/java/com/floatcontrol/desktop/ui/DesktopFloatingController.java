package com.floatcontrol.desktop.ui;

import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.shared.timers.AutomationTimerCalculator;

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
 * Clean, always-on-top Windows Gamer Floating Control Panel hosting strictly gaming controls:
 * Target (show/hide/save MOVE &amp; JUMP markers), Start/Pause/Resume, Stop, Move, Jump,
 * elapsed &amp; remaining session timers, and Minimize/Expand.
 * Contains no Emergency Stop, Random Bounce, Keep Awake, or mouse cursor controls.
 */
public final class DesktopFloatingController extends JFrame {

    public interface Actions {
        void onToggleStartPause();

        void onStopGamer();

        void onToggleTargets();

        void onTriggerMove();

        void onTriggerJump();

        void onToggleMinimized();
    }

    private final DesktopConfigStore configStore;
    private final Actions actions;
    private final SwingHoldButtonHelper holdHelper = new SwingHoldButtonHelper();

    private final StatusDotPanel statusDot;
    private final JLabel lblStatusBadge;
    private final JButton btnMinExpand = SwingUiKit.makeCompactButton("Min", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
    private final JPanel bodyContainer = new JPanel(new BorderLayout(0, 6));
    private final JLabel lblRunningTimer;
    private final JLabel lblSessionRemaining;
    private final JLabel lblNextAction;
    private final JButton btnStartPause;
    private final JButton btnStopGamer;
    private final JButton btnTargetSetup;
    private final JButton btnMove;
    private final JButton btnJump;

    private Point dragOffset;
    private boolean running;

    public DesktopFloatingController(DesktopConfigStore configStore, Actions actions) {
        this.configStore = configStore;
        this.actions = actions;

        setTitle("FloatControl Gamer Panel");
        setUndecorated(true);
        setAlwaysOnTop(true);
        setFocusableWindowState(false);
        setResizable(false);
        setType(Type.UTILITY);
        setIconImages(AppIcon.createWindowIcons());
        getContentPane().setBackground(ThemePalette.BG_SURFACE);

        JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBackground(ThemePalette.BG_SURFACE);
        root.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.BORDER_SUBTLE, 1),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)
        ));

        // Header row
        JPanel header = new JPanel(new BorderLayout(6, 0));
        header.setOpaque(false);

        JPanel leftHeader = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        leftHeader.setOpaque(false);
        statusDot = new StatusDotPanel();
        JLabel lblTitle = new JLabel("FloatControl");
        lblTitle.setForeground(ThemePalette.TEXT_PRIMARY);
        lblTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        JLabel lblModeBadge = new JLabel("GAMER");
        lblModeBadge.setForeground(ThemePalette.ACCENT_PRIMARY);
        lblModeBadge.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
        lblStatusBadge = new JLabel("STOPPED");
        lblStatusBadge.setForeground(ThemePalette.TEXT_SECONDARY);
        lblStatusBadge.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
        leftHeader.add(statusDot);
        leftHeader.add(lblTitle);
        leftHeader.add(lblModeBadge);
        leftHeader.add(lblStatusBadge);

        JPanel rightHeader = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        rightHeader.setOpaque(false);
        btnMinExpand.addActionListener(e -> {
            if (actions != null) {
                actions.onToggleMinimized();
            }
        });
        JLabel lblGrip = new JLabel(":::");
        lblGrip.setForeground(ThemePalette.TEXT_MUTED);
        lblGrip.setFont(new Font(Font.MONOSPACED, Font.BOLD, 11));
        rightHeader.add(btnMinExpand);
        rightHeader.add(lblGrip);

        header.add(leftHeader, BorderLayout.WEST);
        header.add(rightHeader, BorderLayout.EAST);

        // Collapsible Gamer Body (Timers + Controls)
        bodyContainer.setOpaque(false);

        JPanel timerBox = new JPanel(new GridLayout(1, 3, 10, 0));
        timerBox.setBackground(ThemePalette.BG_ELEVATED);
        timerBox.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.BORDER_SUBTLE, 1),
                BorderFactory.createEmptyBorder(4, 8, 4, 8)
        ));

        JPanel runCol = new JPanel(new BorderLayout(0, 1));
        runCol.setOpaque(false);
        JLabel lblRunTitle = new JLabel("RUNNING");
        lblRunTitle.setForeground(ThemePalette.TEXT_MUTED);
        lblRunTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 9));
        lblRunningTimer = new JLabel("00:00:00");
        lblRunningTimer.setForeground(ThemePalette.TEXT_PRIMARY);
        lblRunningTimer.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
        runCol.add(lblRunTitle, BorderLayout.NORTH);
        runCol.add(lblRunningTimer, BorderLayout.SOUTH);

        JPanel sessCol = new JPanel(new BorderLayout(0, 1));
        sessCol.setOpaque(false);
        JLabel lblSessTitle = new JLabel("SESSION", SwingConstants.CENTER);
        lblSessTitle.setForeground(ThemePalette.TEXT_MUTED);
        lblSessTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 9));
        lblSessionRemaining = new JLabel("UNLIMITED", SwingConstants.CENTER);
        lblSessionRemaining.setForeground(ThemePalette.TEXT_SECONDARY);
        lblSessionRemaining.setFont(new Font(Font.MONOSPACED, Font.BOLD, 11));
        sessCol.add(lblSessTitle, BorderLayout.NORTH);
        sessCol.add(lblSessionRemaining, BorderLayout.SOUTH);

        JPanel nextCol = new JPanel(new BorderLayout(0, 1));
        nextCol.setOpaque(false);
        JLabel lblNextTitle = new JLabel("NEXT ACTION", SwingConstants.RIGHT);
        lblNextTitle.setForeground(ThemePalette.TEXT_MUTED);
        lblNextTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 9));
        lblNextAction = new JLabel("STOPPED", SwingConstants.RIGHT);
        lblNextAction.setForeground(ThemePalette.TEXT_SECONDARY);
        lblNextAction.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
        nextCol.add(lblNextTitle, BorderLayout.NORTH);
        nextCol.add(lblNextAction, BorderLayout.SOUTH);

        timerBox.add(runCol);
        timerBox.add(sessCol);
        timerBox.add(nextCol);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        controls.setOpaque(false);
        btnStartPause = SwingUiKit.makeCompactButton("Start", ThemePalette.ACCENT_PRIMARY, ThemePalette.TEXT_PRIMARY);
        btnStopGamer = SwingUiKit.makeCompactButton("Stop", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
        btnTargetSetup = SwingUiKit.makeCompactButton("Target", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
        btnMove = SwingUiKit.makeCompactButton("Move", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);
        btnJump = SwingUiKit.makeCompactButton("Jump", ThemePalette.BG_ELEVATED, ThemePalette.TEXT_PRIMARY);

        // Start & Resume trigger immediately; Pause, Stop, Target, Move & Jump require 5s continuous hold.
        holdHelper.attach(btnStartPause, true, () -> running, () -> {
            if (actions != null) {
                actions.onToggleStartPause();
            }
        });
        holdHelper.attach(btnStopGamer, true, () -> true, () -> {
            if (actions != null) {
                actions.onStopGamer();
            }
        });
        holdHelper.attach(btnTargetSetup, true, () -> true, () -> {
            if (actions != null) {
                actions.onToggleTargets();
            }
        });
        holdHelper.attach(btnMove, true, () -> true, () -> {
            if (actions != null) {
                actions.onTriggerMove();
            }
        });
        holdHelper.attach(btnJump, true, () -> true, () -> {
            if (actions != null) {
                actions.onTriggerJump();
            }
        });

        controls.add(btnStartPause);
        controls.add(btnStopGamer);
        controls.add(btnTargetSetup);
        controls.add(btnMove);
        controls.add(btnJump);

        bodyContainer.add(timerBox, BorderLayout.NORTH);
        bodyContainer.add(controls, BorderLayout.SOUTH);

        root.add(header, BorderLayout.NORTH);
        root.add(bodyContainer, BorderLayout.CENTER);
        setContentPane(root);
        pack();

        int savedX = configStore.getFloatingX();
        int savedY = configStore.getFloatingY();
        if (savedX >= -8000 && savedY >= -8000 && (savedX != -1 || savedY != -1)) {
            setLocation(savedX, savedY);
        } else {
            setLocation(24, 60);
        }

        attachDragSupport(root);
        attachDragSupport(header);
        attachDragSupport(timerBox);
    }

    public void updateState(AutomationTimerCalculator.StatusSnapshot snapshot) {
        boolean paused = snapshot != null && snapshot.paused;
        this.running = snapshot != null && snapshot.running;
        boolean minimized = configStore.getConfig().gamerPanelMinimized;
        boolean targetsVisible = configStore.isGamerTargetsVisible();

        bodyContainer.setVisible(!minimized);
        btnMinExpand.setText(minimized ? "Exp" : "Min");

        if (targetsVisible) {
            if (!holdHelper.isHolding(btnTargetSetup)) {
                btnTargetSetup.setText("Save Target");
            }
            btnTargetSetup.setBackground(ThemePalette.ACCENT_GREEN_BG);
            btnTargetSetup.setForeground(ThemePalette.ACCENT_GREEN);
        } else {
            if (!holdHelper.isHolding(btnTargetSetup)) {
                btnTargetSetup.setText("Target");
            }
            btnTargetSetup.setBackground(ThemePalette.BG_ELEVATED);
            btnTargetSetup.setForeground(ThemePalette.TEXT_PRIMARY);
        }

        if (this.running) {
            statusDot.setDotColor(ThemePalette.ACCENT_GREEN);
            lblStatusBadge.setText("ACTIVE");
            lblStatusBadge.setForeground(ThemePalette.ACCENT_GREEN);
            if (!holdHelper.isHolding(btnStartPause)) {
                btnStartPause.setText("Pause");
            }
            btnStartPause.setBackground(ThemePalette.BG_ELEVATED);
            btnStopGamer.setEnabled(true);

            lblRunningTimer.setText(snapshot.getFormattedRunningTime());
            if (snapshot.unlimitedSession) {
                lblSessionRemaining.setText("UNLIMITED");
                lblSessionRemaining.setForeground(ThemePalette.TEXT_SECONDARY);
            } else {
                lblSessionRemaining.setText(snapshot.getFormattedSessionRemaining());
                lblSessionRemaining.setForeground(ThemePalette.ACCENT_PRIMARY);
            }
            String next = snapshot.getFormattedNextAction();
            lblNextAction.setText(next);
            lblNextAction.setForeground(AutomationTimerCalculator.STATE_EXECUTING.equals(next)
                    ? ThemePalette.ACCENT_PRIMARY
                    : ThemePalette.ACCENT_GREEN);
        } else if (paused) {
            statusDot.setDotColor(ThemePalette.ACCENT_PRIMARY);
            lblStatusBadge.setText("PAUSED");
            lblStatusBadge.setForeground(ThemePalette.ACCENT_PRIMARY);
            if (!holdHelper.isHolding(btnStartPause)) {
                btnStartPause.setText("Resume");
            }
            btnStartPause.setBackground(ThemePalette.ACCENT_PRIMARY);
            btnStopGamer.setEnabled(true);

            lblRunningTimer.setText(snapshot.getFormattedRunningTime());
            lblSessionRemaining.setText(snapshot.unlimitedSession
                    ? "UNLIMITED"
                    : snapshot.getFormattedSessionRemaining());
            lblNextAction.setText(AutomationTimerCalculator.STATE_PAUSED);
            lblNextAction.setForeground(ThemePalette.ACCENT_PRIMARY);
        } else {
            statusDot.setDotColor(ThemePalette.ACCENT_RED);
            lblStatusBadge.setText("STOPPED");
            lblStatusBadge.setForeground(ThemePalette.TEXT_SECONDARY);
            if (!holdHelper.isHolding(btnStartPause)) {
                btnStartPause.setText("Start");
            }
            btnStartPause.setBackground(ThemePalette.ACCENT_PRIMARY);
            btnStopGamer.setEnabled(false);

            lblRunningTimer.setText("00:00:00");
            if (configStore.getSessionDuration().isUnlimited()) {
                lblSessionRemaining.setText("UNLIMITED");
            } else {
                lblSessionRemaining.setText(
                        AutomationTimerCalculator.formatRunningTime(configStore.getSessionDuration().getDurationMs())
                );
            }
            lblSessionRemaining.setForeground(ThemePalette.TEXT_MUTED);
            lblNextAction.setText("STOPPED");
            lblNextAction.setForeground(ThemePalette.TEXT_MUTED);
        }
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

    private void attachDragSupport(JPanel panel) {
        panel.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        panel.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragOffset = e.getPoint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (dragOffset != null) {
                    Point loc = getLocation();
                    configStore.saveFloatingPosition(loc.x, loc.y);
                    dragOffset = null;
                }
            }
        });
        panel.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragOffset != null) {
                    Point loc = getLocation();
                    setLocation(loc.x + e.getX() - dragOffset.x, loc.y + e.getY() - dragOffset.y);
                }
            }
        });
    }

    private static final class StatusDotPanel extends JPanel {
        private Color dotColor = ThemePalette.ACCENT_RED;

        StatusDotPanel() {
            setOpaque(false);
            setPreferredSize(new Dimension(10, 10));
        }

        void setDotColor(Color color) {
            this.dotColor = color;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(dotColor);
            g2.fillOval(1, 1, 8, 8);
            g2.setColor(ThemePalette.BORDER_SUBTLE);
            g2.setStroke(new BasicStroke(1f));
            g2.drawOval(1, 1, 8, 8);
            g2.dispose();
        }
    }
}
