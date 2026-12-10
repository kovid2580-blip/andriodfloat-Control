package com.floatcontrol.desktop.ui;

import com.floatcontrol.desktop.automation.DesktopAutomationService;
import com.floatcontrol.desktop.diagnostics.DesktopDiagnosticsService;
import com.floatcontrol.desktop.modes.DesktopGamerModeController;
import com.floatcontrol.desktop.modes.DesktopModeManager;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.desktop.security.WindowsPinManager;
import com.floatcontrol.desktop.windows.WindowsDisplayMonitor;
import com.floatcontrol.desktop.windows.WindowsPlatformInfo;
import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.diagnostics.FramePerformanceTracker;
import com.floatcontrol.shared.diagnostics.InputDiagnosticsTracker;
import com.floatcontrol.shared.timers.AutomationTimerCalculator;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.shared.timers.SessionTimerConfig;
import com.floatcontrol.shared.timers.SessionTimerLogic;
import com.floatcontrol.shared.validation.InputValidator;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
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
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;

/**
 * Main Windows desktop dashboard for FloatControl: Overview, Movement & Automation,
 * Input & Frame Diagnostics, Security & Privacy Dashboard, Settings & About,
 * PIN gate, and always-accessible Emergency Stop.
 */
public final class MainDashboardFrame extends JFrame {

    public interface AppCallbacks {
        void onBackToModeSelector();

        void onShowFloatingController();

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
    private final JLabel lblOverviewMonitor = new JLabel();
    private final JLabel lblSessionNotice = new JLabel(" ");
    private final JButton btnOverviewStartStop = makePrimaryButton("Start Automation");
    private final JButton btnOverviewStop = makeSecondaryButton("Stop");

    private final JRadioButton rbBounceMode = new JRadioButton("Mode 3: Random Bounce Movement");
    private final JRadioButton rbKeepAwakeMode = new JRadioButton("Mode 2: Keep-Awake Micro-Cursor (30s)");
    private final JComboBox<String> cbSessionDuration = new JComboBox<>(DURATION_LABELS);
    private final JTextField tfCustomMinutes = new JTextField(6);
    private final JButton btnApplyCustomMinutes = makePrimaryButton("Apply");
    private final JLabel lblSelectedDuration = new JLabel("Selected: Unlimited Session");
    private final JLabel lblCustomDurationError = new JLabel(" ");
    private final JPanel customDurationPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    private final JSlider slSpeed = new JSlider(80, 1600, 360);
    private final JLabel lblSpeedVal = new JLabel();
    private final JSlider slRandomness = new JSlider(0, 100, 35);
    private final JLabel lblRandomnessVal = new JLabel();
    private final JSlider slMargin = new JSlider(0, 200, 24);
    private final JLabel lblMarginVal = new JLabel();
    private final JCheckBox cbMultiMonitor = new JCheckBox("Use All Connected Monitors (Virtual Desktop)");
    private final JCheckBox cbCustomStart = new JCheckBox("Start at Custom Coordinates (otherwise random)");
    private final JSpinner spStartX = new JSpinner(new SpinnerNumberModel(200, -8192, 8192, 10));
    private final JSpinner spStartY = new JSpinner(new SpinnerNumberModel(200, -8192, 8192, 10));

    private final JTextArea txtDiagnosticsSummary = new JTextArea(8, 40);
    private final FrameHistoryPanel frameHistoryPanel = new FrameHistoryPanel();
    private final JButton btnToggleFrameDiag = makeSecondaryButton("Start Frame Monitor");

    private final JLabel lblSecPin = new JLabel();
    private final JLabel lblSecStorage = new JLabel();
    private final JLabel lblSecNetwork = new JLabel();
    private final JLabel lblSecAdmin = new JLabel();
    private final JLabel lblSecSession = new JLabel();
    private final JLabel lblSecEmergency = new JLabel();

    private final JLabel lblSettingsPinStatus = new JLabel();
    private final JButton btnTogglePin = makeSecondaryButton("Enable PIN");
    private final JButton btnChangePin = makeSecondaryButton("Change PIN");
    private final JButton btnLockNow = makeSecondaryButton("Lock Now");
    private final JComboBox<String> cbTimeout = new JComboBox<>(TIMEOUT_LABELS);
    private final JCheckBox cbLowDistraction = new JCheckBox("Low-Distraction Mode (compact, quiet, suspends idle diagnostics)");
    private final JCheckBox cbStartMinimized = new JCheckBox("Start Minimized to Tray / Floating Pill");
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

        applyDarkDefaults();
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
        tabs.addTab("Overview", wrapScroll(buildOverviewTab()));
        tabs.addTab("Movement & Automation", wrapScroll(buildMovementTab()));
        tabs.addTab("Input & Performance", wrapScroll(buildDiagnosticsTab()));
        tabs.addTab("Security & Privacy", wrapScroll(buildSecurityTab()));
        tabs.addTab("Settings & About", wrapScroll(buildSettingsTab()));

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
        JLabel subtitle = new JLabel("Gaming automation, movement controls and session management · v"
                + FloatControlConfig.APP_VERSION);
        subtitle.setForeground(ThemePalette.TEXT_SECONDARY);
        subtitle.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        brand.add(title, BorderLayout.NORTH);
        brand.add(subtitle, BorderLayout.SOUTH);

        left.add(btnBack);
        left.add(brand);

        JButton btnEmergencyStop = new JButton("EMERGENCY STOP");
        btnEmergencyStop.setFocusable(false);
        btnEmergencyStop.setBackground(ThemePalette.ACCENT_RED_BG);
        btnEmergencyStop.setForeground(ThemePalette.ACCENT_RED);
        btnEmergencyStop.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        btnEmergencyStop.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.ACCENT_RED, 1),
                BorderFactory.createEmptyBorder(8, 16, 8, 16)
        ));
        btnEmergencyStop.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        holdHelper.attach(btnEmergencyStop, false, () -> true, this::triggerEmergencyStop);

        header.add(left, BorderLayout.WEST);
        header.add(btnEmergencyStop, BorderLayout.EAST);
        return header;
    }

    private JPanel buildOverviewTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(ThemePalette.BG_SCREEN);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel statusCard = createCardPanel("Session & Live Timers");
        JPanel grid = new JPanel(new GridLayout(6, 2, 10, 8));
        grid.setOpaque(false);
        grid.add(makeMutedLabel("Automation State:"));
        grid.add(lblOverviewStatus);
        grid.add(makeMutedLabel("Active / Selected Mode:"));
        grid.add(lblOverviewMode);
        grid.add(makeMutedLabel("Session Running Timer:"));
        lblOverviewRunning.setFont(new Font(Font.MONOSPACED, Font.BOLD, 15));
        lblOverviewRunning.setForeground(ThemePalette.TEXT_PRIMARY);
        grid.add(lblOverviewRunning);
        grid.add(makeMutedLabel("Automation Duration / Remaining:"));
        lblOverviewSessionTimer.setFont(new Font(Font.MONOSPACED, Font.BOLD, 14));
        lblOverviewSessionTimer.setForeground(ThemePalette.ACCENT_PRIMARY);
        grid.add(lblOverviewSessionTimer);
        grid.add(makeMutedLabel("Next Action Countdown:"));
        lblOverviewNext.setFont(new Font(Font.MONOSPACED, Font.BOLD, 15));
        lblOverviewNext.setForeground(ThemePalette.TEXT_SECONDARY);
        grid.add(lblOverviewNext);
        grid.add(makeMutedLabel("Connected Displays:"));
        lblOverviewMonitor.setForeground(ThemePalette.TEXT_SECONDARY);
        grid.add(lblOverviewMonitor);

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
        JButton btnShowFloating = makeSecondaryButton("Show Gamer Floating Panel");
        btnShowFloating.addActionListener(e -> {
            if (appCallbacks != null) {
                appCallbacks.onShowFloatingController();
            }
        });
        JButton btnExitApp = makeSecondaryButton("Exit FloatControl");
        holdHelper.attach(btnExitApp, false, () -> true, () -> {
            if (appCallbacks != null) {
                appCallbacks.onExitApplication();
            }
        });
        actionRow.add(btnOverviewStartStop);
        actionRow.add(btnOverviewStop);
        actionRow.add(btnShowFloating);
        actionRow.add(btnExitApp);
        statusCard.add(actionRow, BorderLayout.SOUTH);

        JPanel noteCard = createCardPanel("About FloatControl");
        JTextArea aboutText = makeReadOnlyNote(
                FloatControlConfig.PRODUCT_DESCRIPTION
                        + "\n\nWindows desktop uses permitted java.awt.Robot cursor control across your configured "
                        + "monitor bounds. Emergency Stop is always accessible without PIN authentication."
        );
        noteCard.add(aboutText, BorderLayout.CENTER);

        panel.add(statusCard, BorderLayout.NORTH);
        panel.add(noteCard, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildMovementTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(ThemePalette.BG_SCREEN);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel modeCard = createCardPanel("Operating Mode");
        JPanel modeList = new JPanel(new GridLayout(2, 1, 4, 6));
        modeList.setOpaque(false);
        ButtonGroup bg = new ButtonGroup();
        styleRadio(rbBounceMode);
        styleRadio(rbKeepAwakeMode);
        bg.add(rbBounceMode);
        bg.add(rbKeepAwakeMode);
        rbBounceMode.addActionListener(e -> onModeSelectionChanged());
        rbKeepAwakeMode.addActionListener(e -> onModeSelectionChanged());
        modeList.add(rbBounceMode);
        modeList.add(rbKeepAwakeMode);
        modeCard.add(modeList, BorderLayout.CENTER);

        JPanel bounceCard = createCardPanel("Random Bounce Parameters");
        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        styleSlider(slSpeed);
        styleSlider(slRandomness);
        styleSlider(slMargin);
        lblSpeedVal.setForeground(ThemePalette.TEXT_PRIMARY);
        lblRandomnessVal.setForeground(ThemePalette.TEXT_PRIMARY);
        lblMarginVal.setForeground(ThemePalette.TEXT_PRIMARY);

        slSpeed.addChangeListener(e -> applyBounceParameterChanges());
        slRandomness.addChangeListener(e -> applyBounceParameterChanges());
        slMargin.addChangeListener(e -> applyBounceParameterChanges());

        gbc.gridy = 0; gbc.gridx = 0; gbc.weightx = 0.25;
        form.add(makeMutedLabel("Movement Speed (px/s):"), gbc);
        gbc.gridx = 1; gbc.weightx = 0.6;
        form.add(slSpeed, gbc);
        gbc.gridx = 2; gbc.weightx = 0.15;
        form.add(lblSpeedVal, gbc);

        gbc.gridy = 1; gbc.gridx = 0; gbc.weightx = 0.25;
        form.add(makeMutedLabel("Collision Randomness:"), gbc);
        gbc.gridx = 1; gbc.weightx = 0.6;
        form.add(slRandomness, gbc);
        gbc.gridx = 2; gbc.weightx = 0.15;
        form.add(lblRandomnessVal, gbc);

        gbc.gridy = 2; gbc.gridx = 0; gbc.weightx = 0.25;
        form.add(makeMutedLabel("Safe Boundary Margin (px):"), gbc);
        gbc.gridx = 1; gbc.weightx = 0.6;
        form.add(slMargin, gbc);
        gbc.gridx = 2; gbc.weightx = 0.15;
        form.add(lblMarginVal, gbc);

        styleCheckBox(cbMultiMonitor);
        cbMultiMonitor.addActionListener(e -> applyBounceParameterChanges());
        gbc.gridy = 3; gbc.gridx = 0; gbc.gridwidth = 3;
        form.add(cbMultiMonitor, gbc);

        styleCheckBox(cbCustomStart);
        cbCustomStart.addActionListener(e -> applyCustomStartChanges());
        gbc.gridy = 4; gbc.gridx = 0; gbc.gridwidth = 3;
        form.add(cbCustomStart, gbc);

        JPanel startRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        startRow.setOpaque(false);
        startRow.add(makeMutedLabel("Start X:"));
        startRow.add(spStartX);
        startRow.add(makeMutedLabel("Start Y:"));
        startRow.add(spStartY);
        spStartX.addChangeListener(e -> applyCustomStartChanges());
        spStartY.addChangeListener(e -> applyCustomStartChanges());
        gbc.gridy = 5; gbc.gridx = 0; gbc.gridwidth = 3;
        form.add(startRow, gbc);

        bounceCard.add(form, BorderLayout.CENTER);

        JPanel durationCard = createCardPanel("Automation Duration (Unlimited Default)");
        JPanel durationBody = new JPanel(new GridLayout(3, 1, 4, 6));
        durationBody.setOpaque(false);
        lblSelectedDuration.setForeground(ThemePalette.TEXT_PRIMARY);
        lblSelectedDuration.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));

        JPanel presetRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        presetRow.setOpaque(false);
        presetRow.add(makeMutedLabel("Duration:"));
        cbSessionDuration.addActionListener(e -> onDurationPresetChanged());
        presetRow.add(cbSessionDuration);

        customDurationPanel.setOpaque(false);
        customDurationPanel.add(makeMutedLabel("Minutes (1-1440):"));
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

        JPanel topStack = new JPanel(new BorderLayout(0, 12));
        topStack.setOpaque(false);
        topStack.add(modeCard, BorderLayout.NORTH);
        topStack.add(durationCard, BorderLayout.SOUTH);

        panel.add(topStack, BorderLayout.NORTH);
        panel.add(bounceCard, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildDiagnosticsTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(ThemePalette.BG_SCREEN);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel padCard = createCardPanel("Interactive Mouse & Input Test Pad");
        JPanel testPad = new JPanel(new BorderLayout());
        testPad.setBackground(ThemePalette.BG_ELEVATED);
        testPad.setPreferredSize(new Dimension(400, 140));
        testPad.setBorder(BorderFactory.createLineBorder(ThemePalette.ACCENT_PRIMARY, 1));
        JLabel lblPad = new JLabel(
                "Move or drag your mouse inside this pad to measure real speed, event Hz, consistency & app dispatch delay",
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

        JPanel metricsCard = createCardPanel("Responsiveness & UI Frame-Time Metrics");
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
        JButton btnResetDiag = makeSecondaryButton("Reset Counters");
        btnResetDiag.addActionListener(e -> {
            diagnosticsService.reset();
            refreshDiagnosticsDisplay();
        });
        JButton btnExport = makePrimaryButton("Save Local Report");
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

        JPanel secCard = createCardPanel("Security & Privacy Dashboard");
        JPanel grid = new JPanel(new GridLayout(6, 2, 10, 10));
        grid.setOpaque(false);
        grid.add(makeMutedLabel("PIN Protection:"));
        grid.add(lblSecPin);
        grid.add(makeMutedLabel("Local Protected Storage:"));
        grid.add(lblSecStorage);
        grid.add(makeMutedLabel("Network Access:"));
        grid.add(lblSecNetwork);
        grid.add(makeMutedLabel("Managed-Device Compatibility:"));
        grid.add(lblSecAdmin);
        grid.add(makeMutedLabel("Active Automation Session:"));
        grid.add(lblSecSession);
        grid.add(makeMutedLabel("Emergency Stop Readiness:"));
        grid.add(lblSecEmergency);
        secCard.add(grid, BorderLayout.CENTER);

        JPanel privacyCard = createCardPanel("Privacy & Local Data Control");
        JTextArea note = makeReadOnlyNote(
                "• All settings and diagnostic reports remain strictly local in "
                        + WindowsPlatformInfo.getAppDataDirectory() + ".\n"
                        + "• Zero telemetry, analytics, ads, cloud sync, or network sockets.\n"
                        + "• PIN hashes use 16-byte random salt + PBKDF2WithHmacSHA256 (100k iterations) "
                        + "wrapped with Windows DPAPI (CurrentUser scope). No plaintext PINs or hidden backdoors.\n"
                        + "• No admin privileges, no drivers, no Windows Defender/EDR tampering, no global keylogger hooks."
        );
        JButton btnClearData = makeDangerButton("Clear All Local Data");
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

        JPanel pinCard = createCardPanel("PIN Protection");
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
        timeoutRow.add(makeMutedLabel("Inactivity Lock Timeout:"));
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
        pinCard.add(pinTop, BorderLayout.NORTH);
        pinCard.add(timeoutRow, BorderLayout.CENTER);

        JPanel appCard = createCardPanel("Appearance, Low-Distraction Mode & Startup");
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
            applyBounceParameterChanges();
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
        shortcutRow.add(makeMutedLabel("In-Window Emergency Stop Shortcut:"));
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

        JPanel aboutCard = createCardPanel("Platform Limitations & Recovery");
        aboutCard.add(makeReadOnlyNote(
                "• Emergency Stop shortcuts operate inside FloatControl windows, the always-on-top Floating "
                        + "Controller, and the System Tray menu (FloatControl avoids global keyboard hooks to stay "
                        + "compatible with company-managed EDR policies).\n"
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
        JPanel outer = new JPanel(new GridBagLayout());
        outer.setOpaque(false);

        JPanel card = createCardPanel("Protected Settings Locked");
        card.setPreferredSize(new Dimension(440, 230));
        JPanel body = new JPanel(new GridLayout(4, 1, 6, 8));
        body.setOpaque(false);
        JLabel info = new JLabel(
                "<html>Enter your 4–8 digit PIN to access settings and controls. "
                        + "<b>Emergency Stop remains active above without PIN.</b></html>"
        );
        info.setForeground(ThemePalette.TEXT_SECONDARY);
        pfUnlockPin.setBackground(ThemePalette.BG_ELEVATED);
        pfUnlockPin.setForeground(ThemePalette.TEXT_PRIMARY);
        pfUnlockPin.setCaretColor(ThemePalette.TEXT_PRIMARY);
        pfUnlockPin.addActionListener(e -> attemptUnlock());
        lblPinGateError.setForeground(ThemePalette.ACCENT_RED);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        btns.setOpaque(false);
        JButton btnUnlock = makePrimaryButton("Unlock");
        btnUnlock.addActionListener(e -> attemptUnlock());
        JButton btnForgot = makeSecondaryButton("Forgot PIN?");
        btnForgot.addActionListener(e -> JOptionPane.showMessageDialog(
                this,
                "FloatControl stores no plaintext PINs and contains no recovery backdoor.\n\n"
                        + "To reset a forgotten PIN, close FloatControl, delete:\n"
                        + pinManager.getSecurityFilePath() + "\n"
                        + "and restart FloatControl.",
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
            if (cfg.selectedMode == FloatControlConfig.MODE_KEEP_AWAKE) {
                rbKeepAwakeMode.setSelected(true);
            } else {
                rbBounceMode.setSelected(true);
            }
            slSpeed.setValue(Math.round(cfg.bounceSpeedPx));
            slRandomness.setValue(Math.round(cfg.bounceRandomness * 100f));
            slMargin.setValue(Math.round(cfg.bounceMarginPx));
            lblSpeedVal.setText(Math.round(cfg.bounceSpeedPx) + " px/s");
            lblRandomnessVal.setText(Math.round(cfg.bounceRandomness * 100f) + "%");
            lblMarginVal.setText(Math.round(cfg.bounceMarginPx) + " px");
            cbMultiMonitor.setSelected(cfg.multiMonitorEnabled);
            cbCustomStart.setSelected(configStore.isUseCustomStartPosition());
            spStartX.setValue(Math.round(configStore.getCustomStartX()));
            spStartY.setValue(Math.round(configStore.getCustomStartY()));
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
            if (stc.customMinutes > 0) {
                tfCustomMinutes.setText(Integer.toString(stc.customMinutes));
            } else {
                tfCustomMinutes.setText("");
            }
            lblCustomDurationError.setText(" ");
            lblSelectedDuration.setText("Selected: " + configStore.getSessionDuration().getDisplayLabel());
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
            SessionTimerConfig current = configStore.getConfig().sessionTimer;
            if (current != null && SessionDuration.isValidCustomMinutes(current.customMinutes)) {
                configStore.setSessionTimerConfig(
                        new SessionTimerConfig(SessionDuration.Preset.CUSTOM, current.customMinutes)
                );
                tfCustomMinutes.setText(Integer.toString(current.customMinutes));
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
        configStore.setSessionTimerConfig(
                new SessionTimerConfig(SessionDuration.Preset.CUSTOM, parsed.getMinutes())
        );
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

    public void toggleBounceSubMode() {
        if (!pinManager.isUnlocked(configStore.getConfig().pinLockTimeoutMs)) {
            refreshPinGateVisibility();
            return;
        }
        if (gamerController.isRunning() || gamerController.isPaused()) {
            gamerController.stop("Gamer sub-mode switched");
        }
        FloatControlConfig cfg = configStore.getConfig();
        int next = (cfg.selectedMode == FloatControlConfig.MODE_RANDOM_BOUNCE)
                ? FloatControlConfig.MODE_KEEP_AWAKE
                : FloatControlConfig.MODE_RANDOM_BOUNCE;
        configStore.setSelectedMode(next);
        syncControlsFromConfig();
        refreshDynamicStatus();
    }

    public void toggleAutomation() {
        toggleStartPause();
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
        int mode = (snap.running || snap.paused) ? snap.activeMode : cfg.selectedMode;
        String modeLabel = (mode == FloatControlConfig.MODE_KEEP_AWAKE)
                ? "Keep-Awake Micro-Cursor"
                : "Random Bounce Movement";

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
        lblOverviewMode.setText(modeLabel);
        lblOverviewMode.setForeground(ThemePalette.TEXT_PRIMARY);
        lblOverviewRunning.setText(snap.getFormattedRunningTime());
        lblOverviewNext.setText(snap.getFormattedNextAction());
        lblOverviewMonitor.setText(WindowsDisplayMonitor.getMonitorSummary());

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
                ? "Active (" + modeLabel + ", " + snap.getFormattedRunningTime() + ")"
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

    private void onModeSelectionChanged() {
        if (syncingControls) {
            return;
        }
        pinManager.touchActivity();
        int selected = rbKeepAwakeMode.isSelected()
                ? FloatControlConfig.MODE_KEEP_AWAKE
                : FloatControlConfig.MODE_RANDOM_BOUNCE;
        if (automationService.isRunning()) {
            automationService.stop("Mode changed");
        }
        configStore.setSelectedMode(selected);
        refreshDynamicStatus();
    }

    private void applyBounceParameterChanges() {
        if (syncingControls) {
            return;
        }
        pinManager.touchActivity();
        float speed = InputValidator.clampSpeed(slSpeed.getValue());
        float rnd = InputValidator.clampRandomness(slRandomness.getValue() / 100f);
        float margin = InputValidator.clampMargin(slMargin.getValue());
        lblSpeedVal.setText(Math.round(speed) + " px/s");
        lblRandomnessVal.setText(Math.round(rnd * 100f) + "%");
        lblMarginVal.setText(Math.round(margin) + " px");

        FloatControlConfig cfg = configStore.getConfig();
        cfg.bounceSpeedPx = speed;
        cfg.bounceRandomness = rnd;
        cfg.bounceMarginPx = margin;
        cfg.multiMonitorEnabled = cbMultiMonitor.isSelected();
        configStore.save();

        automationService.updateLiveParameters(
                speed,
                rnd,
                margin,
                cfg.multiMonitorEnabled,
                cfg.lowDistractionMode
        );
    }

    private void applyCustomStartChanges() {
        if (syncingControls) {
            return;
        }
        pinManager.touchActivity();
        float sx = ((Number) spStartX.getValue()).floatValue();
        float sy = ((Number) spStartY.getValue()).floatValue();
        configStore.setCustomStartPosition(cbCustomStart.isSelected(), sx, sy);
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

    private static void applyDarkDefaults() {
        UIManager.put("TabbedPane.background", ThemePalette.BG_SURFACE);
        UIManager.put("TabbedPane.foreground", ThemePalette.TEXT_PRIMARY);
        UIManager.put("TabbedPane.selected", ThemePalette.BG_ELEVATED);
        UIManager.put("OptionPane.background", ThemePalette.BG_SURFACE);
        UIManager.put("Panel.background", ThemePalette.BG_SCREEN);
    }

    private static JScrollPane wrapScroll(JPanel panel) {
        JScrollPane scroll = new JScrollPane(panel);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.getViewport().setBackground(ThemePalette.BG_SCREEN);
        return scroll;
    }

    private static JPanel createCardPanel(String title) {
        JPanel card = new JPanel(new BorderLayout(0, 8));
        card.setBackground(ThemePalette.BG_SURFACE);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.BORDER_SUBTLE, 1),
                BorderFactory.createEmptyBorder(12, 14, 12, 14)
        ));
        JLabel lbl = new JLabel(title.toUpperCase(Locale.US));
        lbl.setForeground(ThemePalette.TEXT_SECONDARY);
        lbl.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        card.add(lbl, BorderLayout.NORTH);
        return card;
    }

    private static JLabel makeMutedLabel(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(ThemePalette.TEXT_SECONDARY);
        l.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        return l;
    }

    private static JTextArea makeReadOnlyNote(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setForeground(ThemePalette.TEXT_SECONDARY);
        area.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        return area;
    }

    private static JButton makePrimaryButton(String text) {
        JButton b = new JButton(text);
        b.setFocusable(false);
        b.setBackground(ThemePalette.ACCENT_PRIMARY);
        b.setForeground(ThemePalette.TEXT_PRIMARY);
        b.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        b.setBorder(BorderFactory.createEmptyBorder(7, 14, 7, 14));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    private static JButton makeSecondaryButton(String text) {
        JButton b = new JButton(text);
        b.setFocusable(false);
        b.setBackground(ThemePalette.BG_ELEVATED);
        b.setForeground(ThemePalette.TEXT_PRIMARY);
        b.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.BORDER_SUBTLE, 1),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)
        ));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    private static JButton makeDangerButton(String text) {
        JButton b = new JButton(text);
        b.setFocusable(false);
        b.setBackground(ThemePalette.ACCENT_RED_BG);
        b.setForeground(ThemePalette.ACCENT_RED);
        b.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.ACCENT_RED, 1),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)
        ));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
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

    private static void styleRadio(JRadioButton rb) {
        rb.setOpaque(false);
        rb.setForeground(ThemePalette.TEXT_PRIMARY);
        rb.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
    }

    private static void styleCheckBox(JCheckBox cb) {
        cb.setOpaque(false);
        cb.setForeground(ThemePalette.TEXT_PRIMARY);
        cb.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    }

    private static void styleSlider(JSlider s) {
        s.setOpaque(false);
        s.setForeground(ThemePalette.TEXT_SECONDARY);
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
