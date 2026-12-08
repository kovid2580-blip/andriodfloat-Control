package com.floatcontrol.desktop.ui;

import java.awt.AWTException;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;

/**
 * Transparent Windows System Tray integration showing live automation state with
 * Open Dashboard, Stop, Emergency Stop, and Exit controls. Never conceals activity.
 */
public final class DesktopTrayManager {

    public interface Actions {
        void onOpenDashboard();

        void onStopAutomation();

        void onEmergencyStop();

        void onExitApplication();
    }

    private TrayIcon trayIcon;
    private boolean installed;

    public boolean install(Actions actions) {
        if (installed || !SystemTray.isSupported()) {
            return installed;
        }
        try {
            SystemTray tray = SystemTray.getSystemTray();
            PopupMenu menu = new PopupMenu();

            MenuItem openItem = new MenuItem("Open FloatControl Dashboard");
            openItem.addActionListener(e -> {
                if (actions != null) {
                    actions.onOpenDashboard();
                }
            });

            MenuItem stopItem = new MenuItem("Stop Automation");
            stopItem.addActionListener(e -> {
                if (actions != null) {
                    actions.onStopAutomation();
                }
            });

            MenuItem eStopItem = new MenuItem("Emergency Stop");
            eStopItem.addActionListener(e -> {
                if (actions != null) {
                    actions.onEmergencyStop();
                }
            });

            MenuItem exitItem = new MenuItem("Exit FloatControl");
            exitItem.addActionListener(e -> {
                if (actions != null) {
                    actions.onExitApplication();
                }
            });

            menu.add(openItem);
            menu.addSeparator();
            menu.add(stopItem);
            menu.add(eStopItem);
            menu.addSeparator();
            menu.add(exitItem);

            trayIcon = new TrayIcon(
                    AppIcon.renderIcon(16, ThemePalette.ACCENT_RED),
                    "FloatControl — Stopped",
                    menu
            );
            trayIcon.setImageAutoSize(true);
            trayIcon.addActionListener(e -> {
                if (actions != null) {
                    actions.onOpenDashboard();
                }
            });
            tray.add(trayIcon);
            installed = true;
            return true;
        } catch (AWTException | SecurityException | UnsupportedOperationException e) {
            return false;
        }
    }

    public void updateStatus(boolean active) {
        if (!installed || trayIcon == null) {
            return;
        }
        trayIcon.setImage(AppIcon.renderIcon(
                16,
                active ? ThemePalette.ACCENT_GREEN : ThemePalette.ACCENT_RED
        ));
        trayIcon.setToolTip(active ? "FloatControl — Active" : "FloatControl — Stopped");
    }

    public void showNotification(String message) {
        if (!installed || trayIcon == null || message == null || message.isEmpty()) {
            return;
        }
        trayIcon.displayMessage("FloatControl", message, TrayIcon.MessageType.INFO);
    }

    public void uninstall() {
        if (!installed || trayIcon == null) {
            return;
        }
        try {
            SystemTray.getSystemTray().remove(trayIcon);
        } catch (RuntimeException ignored) {
            // Tray already torn down.
        }
        installed = false;
        trayIcon = null;
    }
}
