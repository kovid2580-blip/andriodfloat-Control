package com.floatcontrol.desktop.ui;

import com.floatcontrol.shared.modes.ActiveMode;

import java.awt.AWTException;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;

/**
 * Transparent Windows System Tray integration showing active mode status with
 * Open Mode Selector, Stop Active Mode, Emergency Stop (All), and Exit controls.
 */
public final class DesktopTrayManager {

    public interface Actions {
        void onOpenModeSelector();

        void onStopActiveMode();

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

            MenuItem openItem = new MenuItem("Open FloatControl");
            openItem.addActionListener(e -> {
                if (actions != null) {
                    actions.onOpenModeSelector();
                }
            });

            MenuItem stopItem = new MenuItem("Stop Active Mode");
            stopItem.addActionListener(e -> {
                if (actions != null) {
                    actions.onStopActiveMode();
                }
            });

            MenuItem eStopItem = new MenuItem("Emergency Stop (All)");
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
                    actions.onOpenModeSelector();
                }
            });
            tray.add(trayIcon);
            installed = true;
            return true;
        } catch (AWTException | SecurityException | UnsupportedOperationException e) {
            return false;
        }
    }

    public void updateStatus(ActiveMode activeMode) {
        if (!installed || trayIcon == null) {
            return;
        }
        boolean active = activeMode != null && activeMode != ActiveMode.ACTIVE_NONE;
        trayIcon.setImage(AppIcon.renderIcon(
                16,
                active ? ThemePalette.ACCENT_GREEN : ThemePalette.ACCENT_RED
        ));
        trayIcon.setToolTip(active
                ? "FloatControl — " + activeMode.getDisplayName() + " Active"
                : "FloatControl — Stopped");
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
