package com.floatcontrol.desktop.ui;

import com.floatcontrol.desktop.automation.DesktopAutomationService;
import com.floatcontrol.desktop.diagnostics.DesktopDiagnosticsService;
import com.floatcontrol.desktop.modes.DesktopGamerModeController;
import com.floatcontrol.desktop.modes.DesktopModeManager;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.desktop.security.WindowsPinManager;
import com.floatcontrol.desktop.windows.WindowsPlatformInfo;
import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.diagnostics.FramePerformanceTracker;
import com.floatcontrol.shared.diagnostics.InputDiagnosticsTracker;
import com.floatcontrol.shared.timers.AutomationTimerCalculator;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.shared.timers.SessionTimerConfig;
import com.floatcontrol.shared.timers.SessionTimerLogic;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.Timer;

/**
 * Independent Windows Gamer Mode Dashboard:
 * Move &amp; Jump automation (60s cycle), Start/Pause/Resume/Stop, Session Duration (Unlimited default),
 * Input Diagnostics &amp; Frame Diagnostics, Security &amp; Privacy Dashboard, PIN gate, and Emergency Stop.
 * Contains zero Random Bounce or Keep Awake modes/settings.
 */
public final class MainDashboardFrame extends JFrame {

    public interface AppCallbacks {
        void onBackToModeSelector();

        void onShowFloatingController();

        void onHideFloatingController();

        void onToggleTargets();

        void onTargetsUpdated();

        void onEmergencyStopAll();

        void onExitApplication();
    }

    private static final String CARD_LOCKED = "LOCKED";
    private static final String CARD_UNLOCKED = "UNLOCKED";
    private static final String[] TIMEOUT_LABELS = {
            "Immediate (on minimize/deactivate)",
            "30 seconds",
            "1 minute",
            "5 minutes",
            "15 minutes"
    };
    private static final long[] TIMEOUT_VALUES = {0L, 30_000L, 60_000L, 300_000L, 900_000L};
    private static final String[] SHORTCUT_OPTIONS = {"Ctrl+Shift+S", "F12", "Escape"};
    private static final SessionDuration.Preset[] DURATION_PRESETS = {
            SessionDuration.Preset.UNLIMITED,
            SessionDuration.Preset.MINUTES_15,
            SessionDuration.Preset.MINUTES_30,
            SessionDuration.Preset.HOURS_1,
            SessionDuration.Preset.HOURS_2,
            SessionDuration.Preset.HOURS_3,
            SessionDuration.Preset.CUSTOM
    };
    private static final String[] DURATION_LABELS = {
            "Unlimited (Default)",
            "15 minutes",
            "30 minutes",
            "1 hour",
            "2 hours",
            "3 hours",
            "Custom duration"
    };

    private final DesktopConfigStore configStore;
    private final WindowsPinManager pinManager;
    private final DesktopAutomationService automationService;
    private final DesktopModeManager modeManager;
    private final DesktopGamerModeController gamerController;
    private final DesktopDiagnosticsService diagnosticsService;
    private final AppCallbacks appCallbacks;
    private final SwingHoldButtonHelper holdHelper = new SwingHoldButtonHelper();

    private final JLabel lblOverviewStatus = new JLabel();
    private final JLabel lblOverviewMode = new JLabel();
    private final JLabel lblOverviewRunning = new JLabel("00:00:00");
    private final JLabel lblOverviewSessionTimer = new JLabel("Unlimited Session");
    private final JLabel lblOverviewNext = new JLabel("STOPPED");
    private final JLabel lblSessionNotice = new JLabel(" ");
    private final JButton btnOverviewStartStop = SwingUiKit.makePrimaryButton("Start Automation");
    private final JButton btnOverviewStop = SwingUiKit.makeSecondaryButton("Stop");

    private final JSpinner spMoveX = new JSpinner(new SpinnerNumberModel(400, -8192, 8192, 10));
    private final JSpinner spMoveY = new JSpinner(new SpinnerNumberModel(650, -8192, 8192, 10));
    private final JSpinner spJumpX = new JSpinner(new SpinnerNumberModel(1100, -8192, 8192, 10));
    private final JSpinner spJumpY = new JSpinner(new SpinnerNumberModel(650, -8192, 8192, 10));
    private final JComboBox<String> cbSessionDuration = new JComboBox<>(DURATION_LABELS);
    private final JTextField tfCustomMinutes = new JTextField(6);
    private final JButton btnApplyCustomMinutes = SwingUiKit.makePrimaryButton("Apply");
    private final JLabel lblSelectedDuration = new JLabel("Selected: Unlimited Session");
    private final JLabel lblCustomDurationError = new JLabel(" ");
    private final JPanel customDurationPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));

    private final JTextArea txtDiagnosticsSummary = new JTextArea(8, 40);
    private final FrameHistoryPanel frameHistoryPanel = new FrameHistoryPanel();
    private final JButton btnToggleFrameDiag = SwingUiKit.makeSecondaryButton("Start Frame Monitor");

    private final JLabel lblSecPin = new JLabel();
    private final JLabel lblSecStorage = new JLabel();
    private final JLabel lblSecNetwork = new JLabel();
    private final JLabel lblSecAdmin = new JLabel();
    private final JLabel lblSecSession = new JLabel();
    private final JLabel lblSecEmergency = new JLabel();

    private final JLabel lblSettingsPinStatus = new JLabel();
    private final JButton btnTogglePin = SwingUiKit.makeSecondaryButton("Enable PIN");
    private final JButton btnChangePin = SwingUiKit.makeSecondaryButton("Change PIN");
    private final JButton btnLockNow = SwingUiKit.makeSecondaryButton("Lock Now");
    private final JComboBox<String> cbTimeout = new JComboBox<>(TIMEOUT_LABELS);
    private final JCheckBox cbLowDistraction = new JCheckBox("Low-Distraction Mode (compact, quiet, suspends idle diagnostics)");
    private final JCheckBox cbStartMinimized = new JCheckBox("Start Minimized to Tray");
    private final JCheckBox cbStartOnLogin = new JCheckBox("Launch Automatically on Windows Sign-In (HKCU Run)");
    private final JComboBox<String> cbShortcut = new JComboBox<>(SHORTCUT_OPTIONS);

    private final CardLayout contentCards = new CardLayout();
    private final JPanel gateContainer = new JPanel(contentCards);
    private final JPasswordField pfUnlockPin = new JPasswordField(12);
    private final JLabel lblPinGateError = new JLabel(" ");

    private final Timer uiRefreshTimer;
    private Timer frameMonitorTimer;
    private boolean syncingControls;

    public MainDashboardFrame(
            DesktopConfigStore configStore,
            WindowsPinManager pinManager,
            DesktopAutomationService automationService,
            DesktopModeManager modeManager,
            DesktopDiagnosticsService diagnosticsService,
            AppCallbacks appCallbacks
    ) {
        this.configStore = configStore;
        this.pinManager = pinManager;
        this.automationService = automationService;
        this.modeManager = modeManager;
        this.gamerController = modeManager.getGamerController();
        this.diagnosticsService = diagnosticsService;
        this.appCallbacks = appCallbacks;

        SwingUiKit.applyDarkDefaults();
        setTitle("FloatControl — Gamer Mode");
        setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
        setSize(860, 680);
        setMinimumSize(new Dimension(720, 560));
        setLocationRelativeTo(null);
        setIconImages(AppIcon.createWindowIcons());

        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(ThemePalette.BG_SCREEN);
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));

        root.add(buildHeaderBar(), BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.setBackground(ThemePalette.BG_SURFACE);
        tabs.setForeground(ThemePalette.TEXT_PRIMARY);
        tabs.addTab("Overview", SwingUiKit.wrapScroll(buildOverviewTab()));
        tabs.addTab("Move, Jump & Timer", SwingUiKit.wrapScroll(buildGamerSetupTab()));
        tabs.addTab("Input & Frame Diagnostics", SwingUiKit.wrapScroll(buildDiagnosticsTab()));
        tabs.addTab("Security & Privacy", SwingUiKit.wrapScroll(buildSecurityTab()));
        tabs.addTab("Settings & About", SwingUiKit.wrapScroll(buildSettingsTab()));

        gateContainer.setOpaque(false);
        gateContainer.add(buildPinGatePanel(), CARD_LOCKED);
        gateContainer.add(tabs, CARD_UNLOCKED);
        root.add(gateContainer, BorderLayout.CENTER);
        setContentPane(root);

        uiRefreshTimer = new Timer(1000, e -> refreshDynamicStatus());

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowDeactivated(WindowEvent e) {
                pinManager.onWindowDeactivated(configStore.getConfig().pinLockTimeoutMs);
                refreshPinGateVisibility();
            }

            @Override
            public void windowIconified(WindowEvent e) {
                stopFrameMonitor();
                pinManager.onWindowDeactivated(configStore.getConfig().pinLockTimeoutMs);
                refreshPinGateVisibility();
            }

            @Override
            public void windowActivated(WindowEvent e) {
                refreshPinGateVisibility();
                refreshDynamicStatus();
            }

            @Override
            public void windowClosing(WindowEvent e) {
                holdHelper.cancelAll();
                stopFrameMonitor();
            }
        });

        bindEmergencyShortcut();
        syncControlsFromConfig();
        refreshPinGateVisibility();
        refreshDynamicStatus();
    }

    private JPanel buildHeaderBar() {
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
            if (appCallbacks != null) {
                appCallbacks.onBackToModeSelector();
            }
        });

        JPanel brand = new JPanel(new BorderLayout(0, 2));
        brand.setOpaque(false);
        JLabel title = new JLabel("Gamer Mode");
        title.setForeground(ThemePalette.TEXT_PRIMARY);
        title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 19));
        JLabel subtitle = new JLabel("Move & Jump automation, Input & Frame Diagnostics, and session timer · v"
                + FloatControlConfig.APP_VERSION);
        subtitle.setForeground(ThemePalette.TEXT_SECONDARY);
        subtitle.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        brand.add(title, BorderLayout.NORTH);
        brand.add(subtitle, BorderLayout.SOUTH);

        left.add(btnBack);
        left.add(brand);

        JButton btnEmergencyStop = SwingUiKit.makeDangerButton("EMERGENCY STOP");
        btnEmergencyStop.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        holdHelper.attach(btnEmergencyStop, false, () -> true, this::triggerEmergencyStop);

        header.add(left, BorderLayout.WEST);
        header.add(btnEmergencyStop, BorderLayout.EAST);
        return header;
    }

    private JPanel buildOverviewTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(ThemePalette.BG_SCREEN);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel statusCard = SwingUiKit.createCardPanel("Gamer Session & Live Timers");
        JPanel grid = new JPanel(new GridLayout(5, 2, 10, 8));
        grid.setOpaque(false);
        grid.add(SwingUiKit.makeMutedLabel("Automation State:"));
        grid.add(lblOverviewStatus);
        grid.add(SwingUiKit.makeMutedLabel("Operating Mode:"));
        grid.add(lblOverviewMode);
        grid.add(SwingUiKit.makeMutedLabel("Session Running Timer:"));
        lblOverviewRunning.setFont(new Font(Font.MONOSPACED, Font.BOLD, 15));
        lblOverviewRunning.setForeground(ThemePalette.TEXT_PRIMARY);
        grid.add(lblOverviewRunning);
        grid.add(SwingUiKit.makeMutedLabel("Automation Duration / Remaining:"));
        lblOverviewSessionTimer.setFont(new Font(Font.MONOSPACED, Font.BOLD, 14));
        lblOverviewSessionTimer.setForeground(ThemePalette.ACCENT_PRIMARY);
        grid.add(lblOverviewSessionTimer);
        grid.add(SwingUiKit.makeMutedLabel("Next Action Countdown:"));
        lblOverviewNext.setFont(new Font(Font.MONOSPACED, Font.BOLD, 15));
        lblOverviewNext.setForeground(ThemePalette.TEXT_SECONDARY);
        grid.add(lblOverviewNext);

        JPanel statusBody = new JPanel(new BorderLayout(0, 6));
        statusBody.setOpaque(false);
        statusBody.add(grid, BorderLayout.CENTER);
        lblSessionNotice.setForeground(ThemePalette.ACCENT_AMBER);
        lblSessionNotice.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        statusBody.add(lblSessionNotice, BorderLayout.SOUTH);
        statusCard.add(statusBody, BorderLayout.CENTER);

        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 10));
        actionRow.setOpaque(false);
        holdHelper.attach(btnOverviewStartStop, false, automationService::isRunning, this::toggleStartPause);
        holdHelper.attach(btnOverviewStop, false, () -> true, this::stopGamerOnly);
        JButton btnShowFloating = SwingUiKit.makeSecondaryButton("Show Gamer Floating Panel");
        btnShowFloating.addActionListener(e -> {
            if (appCallbacks != null) {
                appCallbacks.onShowFloatingController();
            }
        });
        JButton btnHideFloating = SwingUiKit.makeSecondaryButton("Hide Panel");
        btnHideFloating.addActionListener(e -> {
            if (appCallbacks != null) {
                appCallbacks.onHideFloatingController();
            }
        });
        JButton btnExitApp = SwingUiKit.makeSecondaryButton("Exit FloatControl");
        holdHelper.attach(btnExitApp, false, () -> true, () -> {
            if (appCallbacks != null) {
                appCallbacks.onExitApplication();
            }
        });
        actionRow.add(btnOverviewStartStop);
        actionRow.add(btnOverviewStop);
        actionRow.add(btnShowFloating);
        actionRow.add(btnHideFloating);
        actionRow.add(btnExitApp);
        statusCard.add(actionRow, BorderLayout.SOUTH);

        JPanel noteCard = SwingUiKit.createCardPanel("About Gamer Mode");
        JTextArea aboutText = SwingUiKit.makeReadOnlyNote(
                "Gamer Mode automates Move (500ms swipe up 150px) -> 150ms delay -> Jump (left click) "
                        + "every 60 seconds, with live elapsed & timed countdown tracking, Input Diagnostics, and Frame Diagnostics.\n\n"
                        + "Unlimited Session Mode is the default and never expires automatically. "
                        + "Emergency Stop halts both Gamer Mode and Mouse Floating Mode immediately without PIN authentication."
        );
        noteCard.add(aboutText, BorderLayout.CENTER);

        panel.add(statusCard, BorderLayout.NORTH);
        panel.add(noteCard, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildGamerSetupTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(ThemePalette.BG_SCREEN);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel targetCard = SwingUiKit.createCardPanel("Move & Jump Coordinates (60s Cycle)");
        JPanel targetGrid = new JPanel(new GridLayout(3, 4, 8, 8));
        targetGrid.setOpaque(false);
        spMoveX.addChangeListener(e -> saveGamerTargetSpinners());
        spMoveY.addChangeListener(e -> saveGamerTargetSpinners());
        spJumpX.addChangeListener(e -> saveGamerTargetSpinners());
        spJumpY.addChangeListener(e -> saveGamerTargetSpinners());

        JButton btnTestMove = SwingUiKit.makeSecondaryButton("Move");
        holdHelper.attach(btnTestMove, false, () -> true, () -> gamerController.triggerMoveNow());
        JButton btnTestJump = SwingUiKit.makeSecondaryButton("Jump");
        holdHelper.attach(btnTestJump, false, () -> true, () -> gamerController.triggerJumpNow());
        JButton btnToggleTargets = SwingUiKit.makeSecondaryButton("Show / Save Targets");
        btnToggleTargets.addActionListener(e -> {
            pinManager.touchActivity();
            if (appCallbacks != null) {
                appCallbacks.onToggleTargets();
            }
        });

        targetGrid.add(SwingUiKit.makeMutedLabel("Move X:"));
        targetGrid.add(spMoveX);
        targetGrid.add(SwingUiKit.makeMutedLabel("Move Y:"));
        targetGrid.add(spMoveY);
        targetGrid.add(SwingUiKit.makeMutedLabel("Jump X:"));
        targetGrid.add(spJumpX);
        targetGrid.add(SwingUiKit.makeMutedLabel("Jump Y:"));
        targetGrid.add(spJumpY);
        targetGrid.add(btnTestMove);
        targetGrid.add(btnTestJump);
        targetGrid.add(btnToggleTargets);
        targetGrid.add(new JLabel());
        targetCard.add(targetGrid, BorderLayout.CENTER);

        JPanel durationCard = SwingUiKit.createCardPanel("Automation Duration (Unlimited Default)");
        JPanel durationBody = new JPanel(new GridLayout(3, 1, 4, 6));
        durationBody.setOpaque(false);
        lblSelectedDuration.setForeground(ThemePalette.TEXT_PRIMARY);
        lblSelectedDuration.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));

        JPanel presetRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        presetRow.setOpaque(false);
        presetRow.add(SwingUiKit.makeMutedLabel("Duration:"));
        cbSessionDuration.addActionListener(e -> onDurationPresetChanged());
        presetRow.add(cbSessionDuration);

        customDurationPanel.setOpaque(false);
        customDurationPanel.add(SwingUiKit.makeMutedLabel("Minutes (1-1440):"));
        tfCustomMinutes.setBackground(ThemePalette.BG_ELEVATED);
        tfCustomMinutes.setForeground(ThemePalette.TEXT_PRIMARY);
        tfCustomMinutes.setCaretColor(ThemePalette.TEXT_PRIMARY);
        btnApplyCustomMinutes.addActionListener(e -> applyCustomMinutes());
        lblCustomDurationError.setForeground(ThemePalette.ACCENT_RED);
        customDurationPanel.add(tfCustomMinutes);
        customDurationPanel.add(btnApplyCustomMinutes);
        customDurationPanel.add(lblCustomDurationError);
        customDurationPanel.setVisible(false);

        durationBody.add(lblSelectedDuration);
        durationBody.add(presetRow);
        durationBody.add(customDurationPanel);
        durationCard.add(durationBody, BorderLayout.CENTER);

        panel.add(targetCard, BorderLayout.NORTH);
        panel.add(durationCard, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildDiagnosticsTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(ThemePalette.BG_SCREEN);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel padCard = SwingUiKit.createCardPanel("Input Diagnostics Test Pad (Gamer Mode)");
        JPanel testPad = new JPanel(new BorderLayout());
        testPad.setBackground(ThemePalette.BG_ELEVATED);
        testPad.setPreferredSize(new Dimension(400, 140));
        testPad.setBorder(BorderFactory.createLineBorder(ThemePalette.ACCENT_PRIMARY, 1));
        JLabel lblPad = new JLabel(
                "Move or drag pointer inside this pad to measure speed, event rate, consistency & app dispatch delay",
                SwingConstants.CENTER
        );
        lblPad.setForeground(ThemePalette.TEXT_SECONDARY);
        lblPad.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        testPad.add(lblPad, BorderLayout.CENTER);

        testPad.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                recordDesktopMouseEvent(e);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                recordDesktopMouseEvent(e);
            }
        });
        testPad.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                diagnosticsService.endStroke();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                diagnosticsService.endStroke();
            }
        });
        padCard.add(testPad, BorderLayout.CENTER);

        JPanel metricsCard = SwingUiKit.createCardPanel("Input & Frame Diagnostics");
        txtDiagnosticsSummary.setEditable(false);
        txtDiagnosticsSummary.setBackground(ThemePalette.BG_ELEVATED);
        txtDiagnosticsSummary.setForeground(ThemePalette.TEXT_PRIMARY);
        txtDiagnosticsSummary.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        txtDiagnosticsSummary.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel centerBox = new JPanel(new BorderLayout(0, 8));
        centerBox.setOpaque(false);
        centerBox.add(txtDiagnosticsSummary, BorderLayout.CENTER);
        centerBox.add(frameHistoryPanel, BorderLayout.SOUTH);
        metricsCard.add(centerBox, BorderLayout.CENTER);

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        btnRow.setOpaque(false);
        btnToggleFrameDiag.addActionListener(e -> toggleFrameMonitor());
        JButton btnResetDiag = SwingUiKit.makeSecondaryButton("Reset Metrics");
        btnResetDiag.addActionListener(e -> {
            diagnosticsService.reset();
            refreshDiagnosticsDisplay();
        });
        JButton btnExport = SwingUiKit.makePrimaryButton("Save Local Report");
        btnExport.addActionListener(e -> exportDiagnosticsReport());
        btnRow.add(btnToggleFrameDiag);
        btnRow.add(btnResetDiag);
        btnRow.add(btnExport);
        metricsCard.add(btnRow, BorderLayout.SOUTH);

        panel.add(padCard, BorderLayout.NORTH);
        panel.add(metricsCard, BorderLayout.CENTER);
        refreshDiagnosticsDisplay();
        return panel;
    }

    private JPanel buildSecurityTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(ThemePalette.BG_SCREEN);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel secCard = SwingUiKit.createCardPanel("Security & Privacy Dashboard");
        JPanel grid = new JPanel(new GridLayout(6, 2, 10, 10));
        grid.setOpaque(false);
        grid.add(SwingUiKit.makeMutedLabel("PIN Protection:"));
        grid.add(lblSecPin);
        grid.add(SwingUiKit.makeMutedLabel("Local Protected Storage:"));
        grid.add(lblSecStorage);
        grid.add(SwingUiKit.makeMutedLabel("Network Access:"));
        grid.add(lblSecNetwork);
        grid.add(SwingUiKit.makeMutedLabel("Managed-Device Compatibility:"));
        grid.add(lblSecAdmin);
        grid.add(SwingUiKit.makeMutedLabel("Active Automation Session:"));
        grid.add(lblSecSession);
        grid.add(SwingUiKit.makeMutedLabel("Emergency Stop Readiness:"));
        grid.add(lblSecEmergency);
        secCard.add(grid, BorderLayout.CENTER);

        JButton btnSecEmergency = SwingUiKit.makeDangerButton("EMERGENCY STOP ALL MODES");
        holdHelper.attach(btnSecEmergency, false, () -> true, this::triggerEmergencyStop);
        JPanel secBtnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 8));
        secBtnRow.setOpaque(false);
        secBtnRow.add(btnSecEmergency);
        secCard.add(secBtnRow, BorderLayout.SOUTH);

        JPanel privacyCard = SwingUiKit.createCardPanel("Privacy & Local Data Control");
        JTextArea note = SwingUiKit.makeReadOnlyNote(
                "• All settings and diagnostic reports remain strictly local in "
                        + WindowsPlatformInfo.getAppDataDirectory() + ".\n"
                        + "• Zero telemetry, analytics, ads, cloud sync, or network sockets.\n"
                        + "• PIN hashes use 16-byte random salt + PBKDF2WithHmacSHA256 (100k iterations) "
                        + "wrapped with Windows DPAPI (CurrentUser scope). No plaintext PINs or hidden backdoors."
        );
        JButton btnClearData = SwingUiKit.makeDangerButton("Clear All Local Data");
        holdHelper.attach(btnClearData, false, () -> true, this::clearAllLocalData);
        JPanel btnWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 8));
        btnWrap.setOpaque(false);
        btnWrap.add(btnClearData);
        privacyCard.add(note, BorderLayout.CENTER);
        privacyCard.add(btnWrap, BorderLayout.SOUTH);

        panel.add(secCard, BorderLayout.NORTH);
        panel.add(privacyCard, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildSettingsTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(ThemePalette.BG_SCREEN);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel pinCard = SwingUiKit.createCardPanel("PIN Protection");
        JPanel pinTop = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        pinTop.setOpaque(false);
        lblSettingsPinStatus.setForeground(ThemePalette.TEXT_PRIMARY);
        lblSettingsPinStatus.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        btnTogglePin.addActionListener(e -> onTogglePinClicked());
        btnChangePin.addActionListener(e -> showSetupOrChangePinDialog());
        btnLockNow.addActionListener(e -> {
            pinManager.lockNow();
            refreshPinGateVisibility();
        });
        pinTop.add(lblSettingsPinStatus);
        pinTop.add(btnTogglePin);
        pinTop.add(btnChangePin);
        pinTop.add(btnLockNow);

        JPanel timeoutRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        timeoutRow.setOpaque(false);
        timeoutRow.add(SwingUiKit.makeMutedLabel("Inactivity Lock Timeout:"));
        cbTimeout.addActionListener(e -> {
            if (syncingControls) {
                return;
            }
            int idx = cbTimeout.getSelectedIndex();
            if (idx >= 0 && idx < TIMEOUT_VALUES.length) {
                configStore.getConfig().pinLockTimeoutMs = TIMEOUT_VALUES[idx];
                configStore.save();
                pinManager.touchActivity();
            }
        });
        timeoutRow.add(cbTimeout);

        JPanel pinBody = new JPanel(new GridLayout(2, 1, 0, 4));
        pinBody.setOpaque(false);
        pinBody.add(pinTop);
        pinBody.add(timeoutRow);
        pinCard.add(pinBody, BorderLayout.CENTER);

        JPanel appCard = SwingUiKit.createCardPanel("Appearance, Low-Distraction Mode & Startup");
        JPanel appList = new JPanel(new GridLayout(4, 1, 4, 6));
        appList.setOpaque(false);
        styleCheckBox(cbLowDistraction);
        styleCheckBox(cbStartMinimized);
        styleCheckBox(cbStartOnLogin);
        cbLowDistraction.addActionListener(e -> {
            if (syncingControls) {
                return;
            }
            configStore.getConfig().lowDistractionMode = cbLowDistraction.isSelected();
            configStore.save();
            if (cbLowDistraction.isSelected()) {
                stopFrameMonitor();
            }
        });
        cbStartMinimized.addActionListener(e -> {
            if (syncingControls) {
                return;
            }
            configStore.getConfig().startMinimized = cbStartMinimized.isSelected();
            configStore.save();
        });
        cbStartOnLogin.addActionListener(e -> onStartOnLoginToggled());

        JPanel shortcutRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        shortcutRow.setOpaque(false);
        shortcutRow.add(SwingUiKit.makeMutedLabel("In-Window Emergency Stop Shortcut:"));
        cbShortcut.addActionListener(e -> {
            if (syncingControls) {
                return;
            }
            Object sel = cbShortcut.getSelectedItem();
            if (sel != null) {
                configStore.setEmergencyShortcut(sel.toString());
                bindEmergencyShortcut();
            }
        });
        shortcutRow.add(cbShortcut);

        appList.add(cbLowDistraction);
        appList.add(cbStartMinimized);
        appList.add(cbStartOnLogin);
        appList.add(shortcutRow);
        appCard.add(appList, BorderLayout.CENTER);

        JPanel aboutCard = SwingUiKit.createCardPanel("Platform Notes & Recovery");
        aboutCard.add(SwingUiKit.makeReadOnlyNote(
                "• Emergency Stop shortcuts operate inside FloatControl windows and the System Tray menu.\n"
                        + "• Forgotten PIN recovery (zero backdoor): close FloatControl and delete "
                        + pinManager.getSecurityFilePath() + ", then restart and set a new PIN."
        ), BorderLayout.CENTER);

        JPanel stack = new JPanel(new BorderLayout(0, 12));
        stack.setOpaque(false);
        stack.add(pinCard, BorderLayout.NORTH);
        stack.add(appCard, BorderLayout.CENTER);
        stack.add(aboutCard, BorderLayout.SOUTH);
        panel.add(stack, BorderLayout.NORTH);
        return panel;
    }

    private JPanel buildPinGatePanel() {
        JPanel outer = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 50));
        outer.setOpaque(false);

        JPanel card = SwingUiKit.createCardPanel("Protected Settings Locked");
        card.setPreferredSize(new Dimension(420, 220));
        JPanel body = new JPanel(new GridLayout(4, 1, 6, 8));
        body.setOpaque(false);

        JLabel info = SwingUiKit.makeMutedLabel("Enter PIN to unlock settings. Emergency Stop remains accessible above.");
        pfUnlockPin.setBackground(ThemePalette.BG_ELEVATED);
        pfUnlockPin.setForeground(ThemePalette.TEXT_PRIMARY);
        pfUnlockPin.setCaretColor(ThemePalette.TEXT_PRIMARY);
        pfUnlockPin.addActionListener(e -> attemptUnlock());

        lblPinGateError.setForeground(ThemePalette.ACCENT_RED);
        lblPinGateError.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        btns.setOpaque(false);
        JButton btnUnlock = SwingUiKit.makePrimaryButton("Unlock");
        btnUnlock.addActionListener(e -> attemptUnlock());
        JButton btnForgot = SwingUiKit.makeSecondaryButton("Forgot PIN?");
        btnForgot.addActionListener(e -> JOptionPane.showMessageDialog(
                this,
                "FloatControl never stores plaintext PINs and has no backdoor.\n"
                        + "Close FloatControl and delete:\n" + pinManager.getSecurityFilePath(),
                "PIN Recovery Process",
                JOptionPane.INFORMATION_MESSAGE
        ));
        btns.add(btnUnlock);
        btns.add(btnForgot);

        body.add(info);
        body.add(pfUnlockPin);
        body.add(lblPinGateError);
        body.add(btns);
        card.add(body, BorderLayout.CENTER);
        outer.add(card);
        return outer;
    }

    private void syncControlsFromConfig() {
        syncingControls = true;
        try {
            FloatControlConfig cfg = configStore.getConfig();
            spMoveX.setValue(Math.round(cfg.gamerMoveX));
            spMoveY.setValue(Math.round(cfg.gamerMoveY));
            spJumpX.setValue(Math.round(cfg.gamerJumpX));
            spJumpY.setValue(Math.round(cfg.gamerJumpY));
            cbLowDistraction.setSelected(cfg.lowDistractionMode);
            cbStartMinimized.setSelected(cfg.startMinimized);
            cbStartOnLogin.setSelected(cfg.startOnLogin);
            cbShortcut.setSelectedItem(configStore.getEmergencyShortcut());

            int timeoutIdx = 2;
            for (int i = 0; i < TIMEOUT_VALUES.length; i++) {
                if (TIMEOUT_VALUES[i] == cfg.pinLockTimeoutMs) {
                    timeoutIdx = i;
                    break;
                }
            }
            cbTimeout.setSelectedIndex(timeoutIdx);

            SessionTimerConfig stc = cfg.sessionTimer != null ? cfg.sessionTimer : new SessionTimerConfig();
            int durIdx = 0;
            for (int i = 0; i < DURATION_PRESETS.length; i++) {
                if (DURATION_PRESETS[i] == stc.preset) {
                    durIdx = i;
                    break;
                }
            }
            cbSessionDuration.setSelectedIndex(durIdx);
            customDurationPanel.setVisible(stc.preset == SessionDuration.Preset.CUSTOM);
            tfCustomMinutes.setText(stc.customMinutes > 0 ? Integer.toString(stc.customMinutes) : "");
            lblCustomDurationError.setText(" ");
            lblSelectedDuration.setText("Selected: " + configStore.getSessionDuration().getDisplayLabel());
        } finally {
            syncingControls = false;
        }
    }

    private void saveGamerTargetSpinners() {
        if (syncingControls) {
            return;
        }
        pinManager.touchActivity();
        configStore.setGamerTargets(
                ((Number) spMoveX.getValue()).floatValue(),
                ((Number) spMoveY.getValue()).floatValue(),
                ((Number) spJumpX.getValue()).floatValue(),
                ((Number) spJumpY.getValue()).floatValue()
        );
        if (appCallbacks != null) {
            appCallbacks.onTargetsUpdated();
        }
    }

    public void syncTargetSpinnersFromConfig() {
        syncingControls = true;
        try {
            FloatControlConfig cfg = configStore.getConfig();
            spMoveX.setValue(Math.round(cfg.gamerMoveX));
            spMoveY.setValue(Math.round(cfg.gamerMoveY));
            spJumpX.setValue(Math.round(cfg.gamerJumpX));
            spJumpY.setValue(Math.round(cfg.gamerJumpY));
        } finally {
            syncingControls = false;
        }
    }

    private void onDurationPresetChanged() {
        if (syncingControls) {
            return;
        }
        pinManager.touchActivity();
        int idx = cbSessionDuration.getSelectedIndex();
        if (idx < 0 || idx >= DURATION_PRESETS.length) {
            return;
        }
        SessionDuration.Preset chosen = DURATION_PRESETS[idx];
        lblCustomDurationError.setText(" ");
        if (chosen == SessionDuration.Preset.CUSTOM) {
            customDurationPanel.setVisible(true);
            SessionTimerConfig existing = configStore.getConfig().sessionTimer;
            if (existing != null && SessionDuration.isValidCustomMinutes(existing.customMinutes)) {
                tfCustomMinutes.setText(Integer.toString(existing.customMinutes));
            }
        } else {
            customDurationPanel.setVisible(false);
            configStore.setSessionTimerConfig(new SessionTimerConfig(chosen, 0));
        }
        lblSelectedDuration.setText("Selected: " + configStore.getSessionDuration().getDisplayLabel());
        refreshDynamicStatus();
    }

    private void applyCustomMinutes() {
        pinManager.touchActivity();
        SessionDuration parsed = SessionDuration.parseCustomInput(tfCustomMinutes.getText());
        if (parsed == null) {
            lblCustomDurationError.setText("Enter 1 to 1440 minutes.");
            return;
        }
        lblCustomDurationError.setText(" ");
        configStore.setSessionTimerConfig(new SessionTimerConfig(SessionDuration.Preset.CUSTOM, parsed.getMinutes()));
        lblSelectedDuration.setText("Selected: " + configStore.getSessionDuration().getDisplayLabel());
        refreshDynamicStatus();
    }

    public void toggleStartPause() {
        if (!pinManager.isUnlocked(configStore.getConfig().pinLockTimeoutMs)) {
            refreshPinGateVisibility();
            return;
        }
        pinManager.touchActivity();
        lblSessionNotice.setText(" ");
        if (gamerController.isRunning()) {
            gamerController.pause("Paused by user");
        } else if (gamerController.isPaused()) {
            gamerController.resume();
        } else {
            gamerController.start();
        }
        refreshDynamicStatus();
    }

    public void stopGamerOnly() {
        gamerController.stop("Stopped from Gamer Mode");
        refreshDynamicStatus();
    }

    public void triggerEmergencyStop() {
        stopFrameMonitor();
        lblSessionNotice.setText(" ");
        if (appCallbacks != null) {
            appCallbacks.onEmergencyStopAll();
        } else {
            modeManager.emergencyStopAll("Emergency stop triggered");
        }
        refreshDynamicStatus();
    }

    public void refreshDynamicStatus() {
        refreshPinGateVisibility();
        AutomationTimerCalculator.StatusSnapshot snap = gamerController.getStatusSnapshot();
        FloatControlConfig cfg = configStore.getConfig();

        if (snap.running) {
            if (!uiRefreshTimer.isRunning()) {
                uiRefreshTimer.start();
            }
            lblOverviewStatus.setText("ACTIVE");
            lblOverviewStatus.setForeground(ThemePalette.ACCENT_GREEN);
            if (!holdHelper.isHolding(btnOverviewStartStop)) {
                btnOverviewStartStop.setText("Pause Automation");
            }
            btnOverviewStop.setEnabled(true);
            lblOverviewSessionTimer.setText(snap.unlimitedSession
                    ? SessionTimerLogic.LABEL_UNLIMITED
                    : ("Remaining: " + snap.getFormattedSessionRemaining()));
            lblSessionNotice.setText(" ");
        } else if (snap.paused) {
            uiRefreshTimer.stop();
            lblOverviewStatus.setText("PAUSED");
            lblOverviewStatus.setForeground(ThemePalette.ACCENT_PRIMARY);
            if (!holdHelper.isHolding(btnOverviewStartStop)) {
                btnOverviewStartStop.setText("Resume Automation");
            }
            btnOverviewStop.setEnabled(true);
            lblOverviewSessionTimer.setText(snap.unlimitedSession
                    ? SessionTimerLogic.LABEL_UNLIMITED
                    : ("Remaining: " + snap.getFormattedSessionRemaining()));
            lblSessionNotice.setText("Gamer automation paused.");
        } else {
            uiRefreshTimer.stop();
            lblOverviewStatus.setText("STOPPED");
            lblOverviewStatus.setForeground(ThemePalette.ACCENT_RED);
            if (!holdHelper.isHolding(btnOverviewStartStop)) {
                btnOverviewStartStop.setText("Start Automation");
            }
            btnOverviewStop.setEnabled(false);
            lblOverviewSessionTimer.setText(configStore.getSessionDuration().getDisplayLabel());
            if (snap.sessionStatus == SessionState.Status.EXPIRED) {
                lblSessionNotice.setText(SessionTimerLogic.MSG_SESSION_EXPIRED);
            }
        }
        lblOverviewMode.setText("Gamer Mode (Move & Jump 60s Cycle)");
        lblOverviewMode.setForeground(ThemePalette.TEXT_PRIMARY);
        lblOverviewRunning.setText(snap.getFormattedRunningTime());
        lblOverviewNext.setText(snap.getFormattedNextAction());

        boolean pinEnabled = pinManager.isPinEnabled();
        lblSecPin.setText(pinEnabled
                ? (pinManager.isUnlocked(cfg.pinLockTimeoutMs) ? "Enabled (Unlocked)" : "Enabled (Locked)")
                : "Disabled (Optional)");
        lblSecPin.setForeground(pinEnabled ? ThemePalette.ACCENT_GREEN : ThemePalette.TEXT_SECONDARY);

        boolean writable = WindowsPlatformInfo.isLocalAppDataWritable();
        lblSecStorage.setText(writable
                ? pinManager.getProtectionBackendName() + " · Private Local"
                : "Local storage read-only / restricted");
        lblSecStorage.setForeground(writable ? ThemePalette.ACCENT_GREEN : ThemePalette.ACCENT_RED);

        lblSecNetwork.setText("Offline · Zero network sockets / zero telemetry");
        lblSecNetwork.setForeground(ThemePalette.ACCENT_GREEN);

        boolean elevated = WindowsPlatformInfo.isRunningElevatedAdmin();
        lblSecAdmin.setText(elevated
                ? "Running elevated (unnecessary for normal operation)"
                : "Standard user · No admin rights / no drivers / EDR-safe");
        lblSecAdmin.setForeground(elevated ? ThemePalette.ACCENT_AMBER : ThemePalette.ACCENT_GREEN);

        lblSecSession.setText(snap.running
                ? "Active (Gamer Mode, " + snap.getFormattedRunningTime() + ")"
                : "Inactive");
        lblSecSession.setForeground(snap.running ? ThemePalette.ACCENT_GREEN : ThemePalette.TEXT_SECONDARY);

        lblSecEmergency.setText("Ready (Always accessible without PIN)");
        lblSecEmergency.setForeground(ThemePalette.ACCENT_GREEN);

        lblSettingsPinStatus.setText(pinEnabled ? "PIN Protection: Enabled" : "PIN Protection: Disabled");
        btnTogglePin.setText(pinEnabled ? "Disable PIN" : "Enable PIN");
        btnChangePin.setVisible(pinEnabled);
        btnLockNow.setVisible(pinEnabled);
    }

    private void refreshPinGateVisibility() {
        boolean unlocked = pinManager.isUnlocked(configStore.getConfig().pinLockTimeoutMs);
        contentCards.show(gateContainer, unlocked ? CARD_UNLOCKED : CARD_LOCKED);
        if (!unlocked) {
            long rem = pinManager.getRemainingLockoutMs();
            if (rem > 0L) {
                lblPinGateError.setText("Locked out. Retry in " + ((rem + 999L) / 1000L) + "s.");
            }
        }
    }

    private void attemptUnlock() {
        char[] entered = pfUnlockPin.getPassword();
        try {
            WindowsPinManager.VerificationResult res = pinManager.verifyPin(entered);
            pfUnlockPin.setText("");
            if (res.status == WindowsPinManager.Status.SUCCESS) {
                lblPinGateError.setText(" ");
                refreshPinGateVisibility();
                refreshDynamicStatus();
            } else if (res.status == WindowsPinManager.Status.LOCKED_OUT || res.retryAfterMs > 0L) {
                lblPinGateError.setText("Too many failed attempts. Retry in " + ((res.retryAfterMs + 999L) / 1000L) + "s.");
            } else {
                lblPinGateError.setText("Incorrect PIN.");
            }
        } finally {
            Arrays.fill(entered, (char) 0);
        }
    }

    private void onTogglePinClicked() {
        if (!pinManager.isPinEnabled()) {
            showSetupOrChangePinDialog();
            return;
        }
        JPasswordField pfCurrent = new JPasswordField(12);
        int option = JOptionPane.showConfirmDialog(
                this,
                new Object[]{"Enter current PIN to disable PIN protection:", pfCurrent},
                "Disable PIN",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE
        );
        char[] current = pfCurrent.getPassword();
        try {
            if (option == JOptionPane.OK_OPTION) {
                WindowsPinManager.VerificationResult res = pinManager.disablePin(current);
                if (res.status == WindowsPinManager.Status.SUCCESS) {
                    JOptionPane.showMessageDialog(this, "PIN protection disabled.");
                } else if (res.retryAfterMs > 0L) {
                    JOptionPane.showMessageDialog(this, "Locked out. Retry in " + ((res.retryAfterMs + 999L) / 1000L) + "s.");
                } else {
                    JOptionPane.showMessageDialog(this, "Incorrect PIN.");
                }
                refreshDynamicStatus();
            }
        } finally {
            Arrays.fill(current, (char) 0);
        }
    }

    private void showSetupOrChangePinDialog() {
        JPasswordField pfNew = new JPasswordField(12);
        JPasswordField pfConfirm = new JPasswordField(12);
        int option = JOptionPane.showConfirmDialog(
                this,
                new Object[]{
                        "New 4–8 digit PIN:", pfNew,
                        "Confirm PIN:", pfConfirm
                },
                "Configure PIN Protection",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE
        );
        char[] pin = pfNew.getPassword();
        char[] confirm = pfConfirm.getPassword();
        try {
            if (option == JOptionPane.OK_OPTION) {
                WindowsPinManager.VerificationResult res = pinManager.setupPin(pin, confirm);
                if (res.status == WindowsPinManager.Status.SUCCESS) {
                    JOptionPane.showMessageDialog(this, "PIN protection enabled (" + pinManager.getProtectionBackendName() + ").");
                } else if (res.status == WindowsPinManager.Status.MISMATCH) {
                    JOptionPane.showMessageDialog(this, "PINs do not match.");
                } else if (res.status == WindowsPinManager.Status.INVALID_FORMAT) {
                    JOptionPane.showMessageDialog(this, "PIN must be 4 to 8 numeric digits.");
                } else {
                    JOptionPane.showMessageDialog(this, "Unable to protect PIN with Windows DPAPI.");
                }
                refreshDynamicStatus();
            }
        } finally {
            Arrays.fill(pin, (char) 0);
            Arrays.fill(confirm, (char) 0);
        }
    }

    private void onStartOnLoginToggled() {
        if (syncingControls) {
            return;
        }
        pinManager.touchActivity();
        boolean requested = cbStartOnLogin.isSelected();
        String exePath = ProcessHandle.current().info().command().orElse("");
        String err = WindowsPlatformInfo.setUserStartupEnabled(requested, exePath);
        if (err != null) {
            syncingControls = true;
            cbStartOnLogin.setSelected(!requested);
            syncingControls = false;
            JOptionPane.showMessageDialog(this, err, "Startup Configuration", JOptionPane.WARNING_MESSAGE);
            return;
        }
        configStore.getConfig().startOnLogin = requested;
        configStore.save();
    }

    private void clearAllLocalData() {
        if (!pinManager.isUnlocked(configStore.getConfig().pinLockTimeoutMs)) {
            refreshPinGateVisibility();
            return;
        }
        int choice = JOptionPane.showConfirmDialog(
                this,
                "Clear all saved FloatControl configuration and PIN protection files?",
                "Clear Local Data",
                JOptionPane.YES_NO_OPTION
        );
        if (choice == JOptionPane.YES_OPTION) {
            configStore.clearAll();
            pinManager.clearSecurityFile();
            syncControlsFromConfig();
            refreshDynamicStatus();
        }
    }

    private void recordDesktopMouseEvent(MouseEvent e) {
        double delayMs = Math.max(0.0, System.currentTimeMillis() - e.getWhen());
        diagnosticsService.recordMouseSample(e.getX(), e.getY(), System.nanoTime(), delayMs);
        refreshDiagnosticsDisplay();
    }

    private void toggleFrameMonitor() {
        if (frameMonitorTimer != null && frameMonitorTimer.isRunning()) {
            stopFrameMonitor();
        } else {
            btnToggleFrameDiag.setText("Stop Frame Monitor");
            frameMonitorTimer = new Timer(16, e -> {
                diagnosticsService.recordFrameNanos(System.nanoTime());
                refreshDiagnosticsDisplay();
            });
            frameMonitorTimer.start();
        }
    }

    private void stopFrameMonitor() {
        if (frameMonitorTimer != null) {
            frameMonitorTimer.stop();
            frameMonitorTimer = null;
        }
        btnToggleFrameDiag.setText("Start Frame Monitor");
    }

    private void refreshDiagnosticsDisplay() {
        InputDiagnosticsTracker.Snapshot in = diagnosticsService.getInputSnapshot();
        FramePerformanceTracker.Snapshot fr = diagnosticsService.getFrameSnapshot();
        txtDiagnosticsSummary.setText(String.format(
                Locale.US,
                "Duration: %s | Events: %d | Distance: %.1f px\n"
                        + "Speed (avg/last): %.1f / %.1f px/s | Frequency: %.1f Hz | Consistency: %.1f%%\n"
                        + "OS-to-Swing Processing Delay (min/avg/max): %.2f / %.2f / %.2f ms\n"
                        + "UI Render FPS (cur/avg/min): %.1f / %.1f / %.1f | Frame Time (avg/min/max): %.2f / %.2f / %.2f ms\n"
                        + "Frame Consistency: %.1f%%\n"
                        + "Limitation: %s",
                AutomationTimerCalculator.formatRunningTime(in.durationMs),
                in.eventCount,
                in.totalDistancePx,
                in.averageSpeedPxPerSec,
                in.currentSpeedPxPerSec,
                in.eventFrequencyHz,
                in.movementConsistencyPct,
                in.minResponseDelayMs,
                in.avgResponseDelayMs,
                in.maxResponseDelayMs,
                fr.currentFps,
                fr.averageFps,
                fr.minFps,
                fr.avgFrameTimeMs,
                fr.minFrameTimeMs,
                fr.maxFrameTimeMs,
                fr.consistencyPct,
                DesktopDiagnosticsService.LIMITATION_NOTE
        ));
        frameHistoryPanel.setFrameHistory(fr.recentFrameTimesMs);
    }

    private void exportDiagnosticsReport() {
        try {
            Path file = diagnosticsService.exportLocalReport();
            JOptionPane.showMessageDialog(
                    this,
                    "Saved local diagnostics report:\n" + file.toAbsolutePath(),
                    "Report Saved",
                    JOptionPane.INFORMATION_MESSAGE
            );
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Unable to save diagnostic report: " + ex.getMessage(),
                    "Save Failed",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private void bindEmergencyShortcut() {
        JComponent root = (JComponent) getContentPane();
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).clear();
        String shortcut = configStore.getEmergencyShortcut();
        KeyStroke ks = KeyStroke.getKeyStroke("control shift S");
        if ("F12".equalsIgnoreCase(shortcut)) {
            ks = KeyStroke.getKeyStroke("F12");
        } else if ("Escape".equalsIgnoreCase(shortcut)) {
            ks = KeyStroke.getKeyStroke("ESCAPE");
        }
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(ks, "EMERGENCY_STOP");
        root.getActionMap().put("EMERGENCY_STOP", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                triggerEmergencyStop();
            }
        });
    }

    private static void styleCheckBox(JCheckBox cb) {
        cb.setOpaque(false);
        cb.setForeground(ThemePalette.TEXT_PRIMARY);
        cb.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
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
        stopFrameMonitor();
        super.dispose();
    }

    private static final class FrameHistoryPanel extends JPanel {
        private List<Double> values = java.util.Collections.emptyList();

        FrameHistoryPanel() {
            setPreferredSize(new Dimension(400, 48));
            setBackground(ThemePalette.BG_ELEVATED);
            setBorder(BorderFactory.createLineBorder(ThemePalette.BORDER_SUBTLE, 1));
        }

        void setFrameHistory(List<Double> history) {
            this.values = history;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (values == null || values.isEmpty()) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            int n = values.size();
            int barW = Math.max(2, w / Math.max(1, FramePerformanceTracker.MAX_HISTORY_SIZE));
            g2.setColor(ThemePalette.ACCENT_PRIMARY);
            for (int i = 0; i < n; i++) {
                double ms = values.get(i);
                int barH = (int) Math.min(h - 4, Math.max(2, (ms / 50.0) * (h - 4)));
                int x = i * barW;
                g2.fillRect(x, h - barH - 2, Math.max(1, barW - 1), barH);
            }
            g2.dispose();
        }
    }
}
