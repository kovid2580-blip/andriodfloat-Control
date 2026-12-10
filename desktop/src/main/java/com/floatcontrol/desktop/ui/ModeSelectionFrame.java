package com.floatcontrol.desktop.ui;

import com.floatcontrol.desktop.modes.DesktopModeManager;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.desktop.security.WindowsPinManager;
import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.modes.ActiveMode;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.RoundRectangle2D;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Main startup mode-selection dashboard presenting Gamer Mode and Mouse Floating Mode
 * as clean independent cards. Never launches automation automatically.
 */
public final class ModeSelectionFrame extends JFrame {

    public interface Actions {
        void onOpenGamerMode();

        void onOpenMouseMode();

        void onEmergencyStop();

        void onExitApplication();
    }

    private final DesktopModeManager modeManager;
    private final WindowsPinManager pinManager;
    private final DesktopConfigStore configStore;
    private final Actions actions;
    private final SwingHoldButtonHelper holdHelper = new SwingHoldButtonHelper();

    private final JLabel lblActiveMode = new JLabel();
    private final JLabel lblSecurityBadge = new JLabel();

    public ModeSelectionFrame(
            DesktopModeManager modeManager,
            DesktopConfigStore configStore,
            WindowsPinManager pinManager,
            Actions actions
    ) {
        this.modeManager = modeManager;
        this.configStore = configStore;
        this.pinManager = pinManager;
        this.actions = actions;

        SwingUiKit.applyDarkDefaults();
        setTitle("FloatControl");
        setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
        setSize(760, 480);
        setMinimumSize(new Dimension(680, 440));
        setLocationRelativeTo(null);
        setIconImages(AppIcon.createWindowIcons());

        JPanel root = new JPanel(new BorderLayout(0, 16));
        root.setBackground(ThemePalette.BG_SCREEN);
        root.setBorder(BorderFactory.createEmptyBorder(22, 24, 20, 24));

        // Title + Subtitle
        JPanel header = new JPanel(new BorderLayout(0, 6));
        header.setOpaque(false);
        JLabel title = new JLabel("FloatControl");
        title.setForeground(ThemePalette.TEXT_PRIMARY);
        title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 28));
        JLabel subtitle = new JLabel("Choose how you want to use FloatControl.");
        subtitle.setForeground(ThemePalette.TEXT_SECONDARY);
        subtitle.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        header.add(title, BorderLayout.NORTH);
        header.add(subtitle, BorderLayout.SOUTH);

        // Two distinct Mode Cards
        JPanel cardsGrid = new JPanel(new GridLayout(1, 2, 16, 0));
        cardsGrid.setOpaque(false);
        cardsGrid.add(buildModeCard(
                true,
                "Gamer Mode",
                "Gaming automation, movement controls and session management.",
                "Open Gamer Mode",
                () -> {
                    if (actions != null) {
                        actions.onOpenGamerMode();
                    }
                }
        ));
        cardsGrid.add(buildModeCard(
                false,
                "Mouse Floating Mode",
                "Floating mouse controls, cursor movement and click operations.",
                "Open Mouse Floating Mode",
                () -> {
                    if (actions != null) {
                        actions.onOpenMouseMode();
                    }
                }
        ));

        // Bottom shared security & Emergency Stop bar
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setBackground(ThemePalette.BG_SURFACE);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.BORDER_SUBTLE, 1),
                BorderFactory.createEmptyBorder(10, 14, 10, 14)
        ));

        JPanel statusStack = new JPanel(new GridLayout(2, 1, 0, 3));
        statusStack.setOpaque(false);
        lblActiveMode.setForeground(ThemePalette.TEXT_PRIMARY);
        lblActiveMode.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        lblSecurityBadge.setForeground(ThemePalette.TEXT_SECONDARY);
        lblSecurityBadge.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        statusStack.add(lblActiveMode);
        statusStack.add(lblSecurityBadge);

        JPanel footerBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footerBtns.setOpaque(false);
        JButton btnEmergency = SwingUiKit.makeDangerButton("EMERGENCY STOP");
        holdHelper.attach(btnEmergency, false, () -> true, () -> {
            if (actions != null) {
                actions.onEmergencyStop();
            }
            refreshStatus();
        });
        JButton btnExit = SwingUiKit.makeSecondaryButton("Exit");
        holdHelper.attach(btnExit, false, () -> true, () -> {
            if (actions != null) {
                actions.onExitApplication();
            }
        });
        footerBtns.add(btnEmergency);
        footerBtns.add(btnExit);

        footer.add(statusStack, BorderLayout.CENTER);
        footer.add(footerBtns, BorderLayout.EAST);

        root.add(header, BorderLayout.NORTH);
        root.add(cardsGrid, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        setContentPane(root);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                holdHelper.cancelAll();
            }
        });

        SwingUiKit.bindEmergencyShortcut(this, configStore.getEmergencyShortcut(), () -> {
            if (actions != null) {
                actions.onEmergencyStop();
            }
            refreshStatus();
        });
        refreshStatus();
    }

    public void refreshStatus() {
        ActiveMode mode = modeManager.getActiveMode();
        lblActiveMode.setText("Active Input Mode: " + mode.getDisplayName()
                + " · v" + FloatControlConfig.APP_VERSION);
        String pinState = pinManager.isPinEnabled() ? "PIN Protected" : "PIN Optional (Off)";
        lblSecurityBadge.setText("Security: " + pinState + " · Offline Local · Emergency Stop Always Ready");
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

    private static JPanel buildModeCard(
            boolean gamerIcon,
            String title,
            String description,
            String ctaText,
            Runnable onClick
    ) {
        JPanel card = new JPanel(new BorderLayout(0, 12));
        card.setBackground(ThemePalette.BG_SURFACE);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.BORDER_SUBTLE, 1),
                BorderFactory.createEmptyBorder(18, 18, 18, 18)
        ));

        JPanel top = new JPanel(new BorderLayout(12, 0));
        top.setOpaque(false);
        top.add(new ModeIconPanel(gamerIcon), BorderLayout.WEST);

        JLabel lblTitle = new JLabel(title);
        lblTitle.setForeground(ThemePalette.TEXT_PRIMARY);
        lblTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
        lblTitle.setVerticalAlignment(SwingConstants.CENTER);
        top.add(lblTitle, BorderLayout.CENTER);

        JLabel lblDesc = new JLabel("<html><body style='width:240px'>" + description + "</body></html>");
        lblDesc.setForeground(ThemePalette.TEXT_SECONDARY);
        lblDesc.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        lblDesc.setVerticalAlignment(SwingConstants.TOP);

        JButton btnOpen = SwingUiKit.makePrimaryButton(ctaText);
        btnOpen.setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 14));
        btnOpen.addActionListener(e -> onClick.run());

        card.add(top, BorderLayout.NORTH);
        card.add(lblDesc, BorderLayout.CENTER);
        card.add(btnOpen, BorderLayout.SOUTH);
        return card;
    }

    private static final class ModeIconPanel extends JPanel {
        private final boolean gamer;

        ModeIconPanel(boolean gamer) {
            this.gamer = gamer;
            setOpaque(false);
            setPreferredSize(new Dimension(44, 44));
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(ThemePalette.BG_ELEVATED);
            g2.fill(new RoundRectangle2D.Float(1, 1, 42, 42, 12, 12));
            g2.setColor(ThemePalette.ACCENT_PRIMARY);
            g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            if (gamer) {
                // Vector game controller icon
                g2.draw(new RoundRectangle2D.Float(9, 14, 26, 16, 10, 10));
                g2.drawLine(14, 22, 18, 22);
                g2.drawLine(16, 20, 16, 24);
                g2.fillOval(26, 19, 3, 3);
                g2.fillOval(29, 22, 3, 3);
            } else {
                // Vector mouse icon
                g2.draw(new RoundRectangle2D.Float(13, 8, 18, 28, 14, 14));
                g2.drawLine(13, 18, 31, 18);
                g2.drawLine(22, 8, 22, 18);
            }
            g2.dispose();
        }
    }
}
