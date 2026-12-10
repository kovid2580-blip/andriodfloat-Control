package com.floatcontrol.desktop.ui;

import com.floatcontrol.desktop.modes.DesktopModeManager;
import com.floatcontrol.desktop.modes.DesktopMouseModeController;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.desktop.security.WindowsPinManager;
import com.floatcontrol.shared.modes.MouseFloatingConfig;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionTimerConfig;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Arrays;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JSlider;
import javax.swing.JTabbedPane;

/**
 * Independent Mouse Floating Mode Dashboard for Windows:
 * floating mouse panel toggle/hide/stop, cursor speed control, L-Click / 2x Click / R-Click /
 * Scroll Up / Scroll Down, panel position, independent optional mouse timer,
 * shared Security &amp; Privacy status, PIN gate, and Emergency Stop.
 */
public final class MouseDashboardFrame extends JFrame {

    public interface AppCallbacks {
        void onBackToModeSelector();

        void onShowMouseFloatingPanel();

        void onHideMouseFloatingPanel();

        void onEmergencyStopAll();
    }

    private static final String CARD_LOCKED = "LOCKED";
    private static final String CARD_UNLOCKED = "UNLOCKED";
    private static final SessionDuration.Preset[] TIMER_PRESETS = {
            SessionDuration.Preset.UNLIMITED,
            SessionDuration.Preset.MINUTES_15,
            SessionDuration.Preset.MINUTES_30,
            SessionDuration.Preset.HOURS_1,
            SessionDuration.Preset.HOURS_2,
            SessionDuration.Preset.HOURS_3
    };
    private static final String[] TIMER_LABELS = {
            "Unlimited (Default)",
            "15 minutes",
            "30 minutes",
            "1 hour",
            "2 hours",
            "3 hours"
    };

    private final DesktopConfigStore configStore;
    private final WindowsPinManager pinManager;
    private final DesktopModeManager modeManager;
    private final DesktopMouseModeController mouseController;
    private final AppCallbacks callbacks;
    private final SwingHoldButtonHelper holdHelper = new SwingHoldButtonHelper();

    private final CardLayout gateCards = new CardLayout();
    private final JPanel gateContainer = new JPanel(gateCards);
    private final JPasswordField pfPin = new JPasswordField(12);
    private final JLabel lblPinError = new JLabel(" ");

    private final JLabel lblStatus = new JLabel();
    private final JLabel lblCursorCoord = new JLabel();
    private final JLabel lblPanelPos = new JLabel();
    private final JSlider slSpeed = new JSlider(
            MouseFloatingConfig.MIN_CURSOR_SPEED_STEP_PX,
            MouseFloatingConfig.MAX_CURSOR_SPEED_STEP_PX,
            MouseFloatingConfig.DEFAULT_CURSOR_SPEED_STEP_PX
    );
    private final JLabel lblSpeedVal = new JLabel();
    private final JComboBox<String> cbMouseDuration = new JComboBox<>(TIMER_LABELS);
    private final JLabel lblMouseTimerSummary = new JLabel();
    private final JLabel lblSecStatus = new JLabel();

    private boolean syncing;

    public MouseDashboardFrame(
            DesktopConfigStore configStore,
            WindowsPinManager pinManager,
            DesktopModeManager modeManager,
            AppCallbacks callbacks
    ) {
        this.configStore = configStore;
        this.pinManager = pinManager;
        this.modeManager = modeManager;
        this.mouseController = modeManager.getMouseController();
        this.callbacks = callbacks;

        SwingUiKit.applyDarkDefaults();
        setTitle("FloatControl — Mouse Floating Mode");
        setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
        setSize(780, 560);
        setMinimumSize(new Dimension(680, 480));
        setLocationRelativeTo(null);
        setIconImages(AppIcon.createWindowIcons());

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(ThemePalette.BG_SCREEN);
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        root.add(buildHeader(), BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.setBackground(ThemePalette.BG_SURFACE);
        tabs.setForeground(ThemePalette.TEXT_PRIMARY);
        tabs.addTab("Mouse Controls", SwingUiKit.wrapScroll(buildControlsTab()));
        tabs.addTab("Settings & Security", SwingUiKit.wrapScroll(buildSettingsAndSecurityTab()));

        gateContainer.setOpaque(false);
        gateContainer.add(buildPinGate(), CARD_LOCKED);
        gateContainer.add(tabs, CARD_UNLOCKED);
        root.add(gateContainer, BorderLayout.CENTER);
        setContentPane(root);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowDeactivated(WindowEvent e) {
                pinManager.onWindowDeactivated(configStore.getConfig().pinLockTimeoutMs);
                refreshStatus();
            }

            @Override
            public void windowClosing(WindowEvent e) {
                holdHelper.cancelAll();
            }
        });

        SwingUiKit.bindEmergencyShortcut(this, configStore.getEmergencyShortcut(), () -> {
            if (callbacks != null) {
                callbacks.onEmergencyStopAll();
            }
            refreshStatus();
        });

        syncControlsFromConfig();
        refreshStatus();
    }

    private JPanel buildHeader() {
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setBackground(ThemePalette.BG_SURFACE);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.BORDER_SUBTLE, 1),
                BorderFactory.createEmptyBorder(10, 14, 10, 14)
        ));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        JButton btnBack = SwingUiKit.makeSecondaryButton("← Back to Modes");
        btnBack.addActionListener(e -> {
            if (callbacks != null) {
                callbacks.onBackToModeSelector();
            }
        });
        JPanel titles = new JPanel(new GridLayout(2, 1, 0, 2));
        titles.setOpaque(false);
        JLabel title = new JLabel("Mouse Floating Mode");
        title.setForeground(ThemePalette.TEXT_PRIMARY);
        title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
        JLabel sub = new JLabel("Floating mouse controls, cursor movement and click operations");
        sub.setForeground(ThemePalette.TEXT_SECONDARY);
        sub.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        titles.add(title);
        titles.add(sub);
        left.add(btnBack);
        left.add(titles);

        JButton btnEmergencyStop = SwingUiKit.makeDangerButton("EMERGENCY STOP");
        holdHelper.attach(btnEmergencyStop, false, () -> true, () -> {
            if (callbacks != null) {
                callbacks.onEmergencyStopAll();
            }
            refreshStatus();
        });

        header.add(left, BorderLayout.WEST);
        header.add(btnEmergencyStop, BorderLayout.EAST);
        return header;
    }

    private JPanel buildControlsTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(ThemePalette.BG_SCREEN);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel stateCard = SwingUiKit.createCardPanel("Floating Mouse Runtime");
        JPanel grid = new JPanel(new GridLayout(3, 2, 8, 8));
        grid.setOpaque(false);
        grid.add(SwingUiKit.makeMutedLabel("Mouse State:"));
        grid.add(lblStatus);
        grid.add(SwingUiKit.makeMutedLabel("Tracked Cursor Target:"));
        grid.add(lblCursorCoord);
        grid.add(SwingUiKit.makeMutedLabel("Floating Panel Position:"));
        grid.add(lblPanelPos);

        JPanel rowBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        rowBtns.setOpaque(false);
        JButton btnStartShow = SwingUiKit.makePrimaryButton("Show Floating Mouse");
        btnStartShow.addActionListener(e -> {
            if (callbacks != null) {
                callbacks.onShowMouseFloatingPanel();
            }
            refreshStatus();
        });
        JButton btnHideOnly = SwingUiKit.makeSecondaryButton("Hide Panel");
        btnHideOnly.addActionListener(e -> {
            if (callbacks != null) {
                callbacks.onHideMouseFloatingPanel();
            }
            refreshStatus();
        });
        JButton btnStopHide = SwingUiKit.makeDangerButton("Stop Floating Mouse");
        holdHelper.attach(btnStopHide, false, () -> true, () -> {
            mouseController.stop("Stopped from Mouse Dashboard");
            if (callbacks != null) {
                callbacks.onHideMouseFloatingPanel();
            }
            refreshStatus();
        });
        JButton btnCapture = SwingUiKit.makeSecondaryButton("Capture Current Pointer");
        btnCapture.addActionListener(e -> {
            if (!mouseController.isActive()) {
                mouseController.start();
            }
            mouseController.captureCurrentPointerPosition();
            refreshStatus();
        });
        rowBtns.add(btnStartShow);
        rowBtns.add(btnHideOnly);
        rowBtns.add(btnStopHide);
        rowBtns.add(btnCapture);

        stateCard.add(grid, BorderLayout.CENTER);
        stateCard.add(rowBtns, BorderLayout.SOUTH);

        JPanel opsCard = SwingUiKit.createCardPanel("Cursor Click & Scroll Operations (Real Windows Robot)");
        JPanel opsBtns = new JPanel(new GridLayout(2, 4, 8, 8));
        opsBtns.setOpaque(false);
        JButton btnLClick = SwingUiKit.makePrimaryButton("Left Click");
        JButton btnDClick = SwingUiKit.makeSecondaryButton("Double Click");
        JButton btnRClick = SwingUiKit.makeSecondaryButton("Right Click");
        JButton btnUp = SwingUiKit.makeSecondaryButton("Move Up");
        JButton btnDown = SwingUiKit.makeSecondaryButton("Move Down");
        JButton btnLeft = SwingUiKit.makeSecondaryButton("Move Left");
        JButton btnScrUp = SwingUiKit.makeSecondaryButton("Scroll Up");
        JButton btnScrDown = SwingUiKit.makeSecondaryButton("Scroll Down");

        btnLClick.addActionListener(e -> ensureAndRun(mouseController::leftClick));
        btnDClick.addActionListener(e -> ensureAndRun(mouseController::doubleClick));
        btnRClick.addActionListener(e -> ensureAndRun(mouseController::rightClick));
        btnUp.addActionListener(e -> ensureAndRun(() -> mouseController.moveCursorDirection(0, -1)));
        btnDown.addActionListener(e -> ensureAndRun(() -> mouseController.moveCursorDirection(0, 1)));
        btnLeft.addActionListener(e -> ensureAndRun(() -> mouseController.moveCursorDirection(-1, 0)));
        btnScrUp.addActionListener(e -> ensureAndRun(mouseController::scrollUp));
        btnScrDown.addActionListener(e -> ensureAndRun(mouseController::scrollDown));

        opsBtns.add(btnLClick);
        opsBtns.add(btnDClick);
        opsBtns.add(btnRClick);
        opsBtns.add(btnScrUp);
        opsBtns.add(btnLeft);
        opsBtns.add(btnUp);
        opsBtns.add(btnDown);
        opsBtns.add(btnScrDown);
        opsCard.add(opsBtns, BorderLayout.CENTER);

        panel.add(stateCard, BorderLayout.NORTH);
        panel.add(opsCard, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildSettingsAndSecurityTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(ThemePalette.BG_SCREEN);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel cfgCard = SwingUiKit.createCardPanel("Cursor Speed & Panel Settings");
        JPanel cfgBody = new JPanel(new GridLayout(3, 1, 6, 8));
        cfgBody.setOpaque(false);

        JPanel speedRow = new JPanel(new BorderLayout(10, 0));
        speedRow.setOpaque(false);
        slSpeed.setOpaque(false);
        lblSpeedVal.setForeground(ThemePalette.TEXT_PRIMARY);
        slSpeed.addChangeListener(e -> {
            if (!syncing) {
                int val = slSpeed.getValue();
                lblSpeedVal.setText(val + " px/step");
                mouseController.setCursorSpeedStepPx(val);
            }
        });
        speedRow.add(SwingUiKit.makeMutedLabel("Cursor Speed:"), BorderLayout.WEST);
        speedRow.add(slSpeed, BorderLayout.CENTER);
        speedRow.add(lblSpeedVal, BorderLayout.EAST);

        JPanel posRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        posRow.setOpaque(false);
        JButton btnResetPos = SwingUiKit.makeSecondaryButton("Reset Floating Panel Position");
        btnResetPos.addActionListener(e -> {
            configStore.saveMousePanelPosition(-1, -1);
            refreshStatus();
        });
        posRow.add(btnResetPos);

        JPanel timerRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        timerRow.setOpaque(false);
        timerRow.add(SwingUiKit.makeMutedLabel("Optional Mouse Timer (Independent):"));
        cbMouseDuration.addActionListener(e -> {
            if (syncing) {
                return;
            }
            int idx = cbMouseDuration.getSelectedIndex();
            if (idx >= 0 && idx < TIMER_PRESETS.length) {
                configStore.setMouseSessionTimerConfig(new SessionTimerConfig(TIMER_PRESETS[idx], 0));
                syncControlsFromConfig();
            }
        });
        lblMouseTimerSummary.setForeground(ThemePalette.ACCENT_PRIMARY);
        timerRow.add(cbMouseDuration);
        timerRow.add(lblMouseTimerSummary);

        cfgBody.add(speedRow);
        cfgBody.add(timerRow);
        cfgBody.add(posRow);
        cfgCard.add(cfgBody, BorderLayout.CENTER);

        JPanel secCard = SwingUiKit.createCardPanel("Security & Privacy Dashboard");
        lblSecStatus.setForeground(ThemePalette.TEXT_PRIMARY);
        lblSecStatus.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        secCard.add(lblSecStatus, BorderLayout.NORTH);
        secCard.add(SwingUiKit.makeReadOnlyNote(
                "• Mouse Floating Mode runs independently from Gamer Mode and never inherits Gamer session timers.\n"
                        + "• Activating Mouse Floating Mode safely stops any active Gamer Mode automation.\n"
                        + "• Uses standard user-space java.awt.Robot events (zero kernel drivers, offline, Emergency Stop ready)."
        ), BorderLayout.CENTER);

        JButton btnSecEmergency = SwingUiKit.makeDangerButton("EMERGENCY STOP ALL MODES");
        holdHelper.attach(btnSecEmergency, false, () -> true, () -> {
            if (callbacks != null) {
                callbacks.onEmergencyStopAll();
            }
            refreshStatus();
        });
        JPanel secFooter = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 6));
        secFooter.setOpaque(false);
        secFooter.add(btnSecEmergency);
        secCard.add(secFooter, BorderLayout.SOUTH);

        panel.add(cfgCard, BorderLayout.NORTH);
        panel.add(secCard, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildPinGate() {
        JPanel outer = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 40));
        outer.setOpaque(false);
        JPanel card = SwingUiKit.createCardPanel("Protected Settings Locked");
        card.setPreferredSize(new Dimension(420, 210));
        JPanel body = new JPanel(new GridLayout(4, 1, 6, 8));
        body.setOpaque(false);
        lblPinError.setForeground(ThemePalette.ACCENT_RED);
        JButton btnUnlock = SwingUiKit.makePrimaryButton("Unlock");
        btnUnlock.addActionListener(e -> attemptUnlock());
        pfPin.addActionListener(e -> attemptUnlock());
        body.add(SwingUiKit.makeMutedLabel("Enter PIN to adjust Mouse Floating Mode settings. Emergency Stop stays active."));
        body.add(pfPin);
        body.add(lblPinError);
        body.add(btnUnlock);
        card.add(body, BorderLayout.CENTER);
        outer.add(card);
        return outer;
    }

    private void attemptUnlock() {
        char[] entered = pfPin.getPassword();
        try {
            WindowsPinManager.VerificationResult res = pinManager.verifyPin(entered);
            pfPin.setText("");
            if (res.status == WindowsPinManager.Status.SUCCESS) {
                lblPinError.setText(" ");
                refreshStatus();
            } else {
                lblPinError.setText("Incorrect PIN or temporarily locked.");
            }
        } finally {
            Arrays.fill(entered, (char) 0);
        }
    }

    private void ensureAndRun(Runnable action) {
        if (!mouseController.isActive()) {
            mouseController.start();
        }
        action.run();
        refreshStatus();
    }

    private void syncControlsFromConfig() {
        syncing = true;
        try {
            MouseFloatingConfig mc = configStore.getMouseConfig();
            int speed = MouseFloatingConfig.clampCursorStep(mc.cursorSpeedStepPx);
            slSpeed.setValue(speed);
            lblSpeedVal.setText(speed + " px/step");

            SessionDuration.Preset p = mc.mouseSessionTimer != null
                    ? mc.mouseSessionTimer.preset
                    : SessionDuration.Preset.UNLIMITED;
            int idx = 0;
            for (int i = 0; i < TIMER_PRESETS.length; i++) {
                if (TIMER_PRESETS[i] == p) {
                    idx = i;
                    break;
                }
            }
            cbMouseDuration.setSelectedIndex(idx);
            lblMouseTimerSummary.setText(configStore.getMouseSessionDuration().getDisplayLabel());
        } finally {
            syncing = false;
        }
    }

    public void refreshStatus() {
        boolean unlocked = pinManager.isUnlocked(configStore.getConfig().pinLockTimeoutMs);
        gateCards.show(gateContainer, unlocked ? CARD_UNLOCKED : CARD_LOCKED);

        boolean active = mouseController.isActive();
        lblStatus.setText(active ? "ACTIVE · " + mouseController.getLastAction() : "STOPPED");
        lblStatus.setForeground(active ? ThemePalette.ACCENT_GREEN : ThemePalette.TEXT_SECONDARY);
        lblCursorCoord.setText("(" + mouseController.getTargetX() + ", " + mouseController.getTargetY() + ")");
        MouseFloatingConfig mc = configStore.getMouseConfig();
        lblPanelPos.setText((mc.panelX >= 0 || mc.panelY >= 0)
                ? "(" + mc.panelX + ", " + mc.panelY + ")"
                : "Default (40, 80)");
        lblSecStatus.setText("Active Global Mode: " + modeManager.getActiveMode().getDisplayName()
                + " | PIN: " + (pinManager.isPinEnabled() ? "Enabled" : "Disabled (Optional)"));
    }

    @Override
    public void setVisible(boolean visible) {
        if (!visible) {
            holdHelper.cancelAll();
        } else {
            refreshStatus();
        }
        super.setVisible(visible);
    }

    @Override
    public void dispose() {
        holdHelper.cancelAll();
        super.dispose();
    }
}
