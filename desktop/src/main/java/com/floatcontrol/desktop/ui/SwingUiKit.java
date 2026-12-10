package com.floatcontrol.desktop.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.util.Locale;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.UIManager;

/**
 * Shared dark-theme UI styling, vector cards, and emergency shortcut binding helpers
 * used across ModeSelectionFrame, MainDashboardFrame (Gamer Mode), and MouseDashboardFrame.
 */
public final class SwingUiKit {

    private SwingUiKit() {
    }

    public static void applyDarkDefaults() {
        UIManager.put("TabbedPane.background", ThemePalette.BG_SURFACE);
        UIManager.put("TabbedPane.foreground", ThemePalette.TEXT_PRIMARY);
        UIManager.put("TabbedPane.selected", ThemePalette.BG_ELEVATED);
        UIManager.put("OptionPane.background", ThemePalette.BG_SURFACE);
        UIManager.put("Panel.background", ThemePalette.BG_SCREEN);
    }

    public static JScrollPane wrapScroll(JPanel panel) {
        JScrollPane scroll = new JScrollPane(panel);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.getViewport().setBackground(ThemePalette.BG_SCREEN);
        return scroll;
    }

    public static JPanel createCardPanel(String title) {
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

    public static JLabel makeMutedLabel(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(ThemePalette.TEXT_SECONDARY);
        l.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        return l;
    }

    public static JTextArea makeReadOnlyNote(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setForeground(ThemePalette.TEXT_SECONDARY);
        area.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        return area;
    }

    public static JButton makePrimaryButton(String text) {
        JButton b = new JButton(text);
        b.setFocusable(false);
        b.setBackground(ThemePalette.ACCENT_PRIMARY);
        b.setForeground(ThemePalette.TEXT_PRIMARY);
        b.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        b.setBorder(BorderFactory.createEmptyBorder(7, 14, 7, 14));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    public static JButton makeSecondaryButton(String text) {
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

    public static JButton makeDangerButton(String text) {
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

    public static JButton makeCompactButton(String text, Color bg, Color fg) {
        JButton btn = new JButton(text);
        btn.setFocusable(false);
        btn.setBackground(bg);
        btn.setForeground(fg);
        btn.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        btn.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.BORDER_SUBTLE, 1),
                BorderFactory.createEmptyBorder(4, 9, 4, 9)
        ));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    public static void bindEmergencyShortcut(JFrame frame, String shortcut, Runnable onEmergencyStop) {
        JComponent root = (JComponent) frame.getContentPane();
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).clear();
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
                if (onEmergencyStop != null) {
                    onEmergencyStop.run();
                }
            }
        });
    }
}
