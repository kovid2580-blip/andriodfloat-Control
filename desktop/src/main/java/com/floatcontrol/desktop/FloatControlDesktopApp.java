package com.floatcontrol.desktop;

import com.floatcontrol.desktop.automation.DesktopAutomationService;
import com.floatcontrol.desktop.diagnostics.DesktopDiagnosticsService;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.desktop.security.WindowsPinManager;
import com.floatcontrol.desktop.ui.DesktopFloatingController;
import com.floatcontrol.desktop.ui.DesktopTrayManager;
import com.floatcontrol.desktop.ui.MainDashboardFrame;
import com.floatcontrol.desktop.windows.MouseAdapter;
import com.floatcontrol.desktop.windows.WindowsDisplayMonitor;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.shared.timers.SessionTimerLogic;

import java.awt.AWTException;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Windows desktop entrypoint for FloatControl. Launches manually without starting automation
 * automatically, wires Robot cursor control, System Tray, Floating Controller, and Dashboard.
 */
public final class FloatControlDesktopApp {

    private FloatControlDesktopApp() {
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            DesktopConfigStore configStore = new DesktopConfigStore();
            WindowsPinManager pinManager = new WindowsPinManager();
            DesktopDiagnosticsService diagnosticsService = new DesktopDiagnosticsService();

            MouseAdapter mouseAdapter;
            try {
                mouseAdapter = new MouseAdapter.AwtRobotMouseAdapter();
            } catch (AWTException e) {
                JOptionPane.showMessageDialog(
                        null,
                        "Unable to initialize java.awt.Robot for cursor movement: " + e.getMessage(),
                        "FloatControl Startup Error",
                        JOptionPane.ERROR_MESSAGE
                );
                return;
            }

            DesktopAutomationService automationService = new DesktopAutomationService(
                    mouseAdapter,
                    WindowsDisplayMonitor::getMovementBounds
            );

            final DesktopFloatingController[] floatingRef = new DesktopFloatingController[1];
            final MainDashboardFrame[] dashboardRef = new MainDashboardFrame[1];
            final DesktopTrayManager trayManager = new DesktopTrayManager();

            Runnable exitAction = () -> {
                automationService.shutdown();
                trayManager.uninstall();
                if (floatingRef[0] != null) {
                    floatingRef[0].dispose();
                }
                if (dashboardRef[0] != null) {
                    dashboardRef[0].dispose();
                }
                System.exit(0);
            };

            MainDashboardFrame dashboard = new MainDashboardFrame(
                    configStore,
                    pinManager,
                    automationService,
                    diagnosticsService,
                    new MainDashboardFrame.AppCallbacks() {
                        @Override
                        public void onShowFloatingController() {
                            if (floatingRef[0] != null) {
                                floatingRef[0].setVisible(true);
                            }
                        }

                        @Override
                        public void onExitApplication() {
                            exitAction.run();
                        }
                    }
            );
            dashboardRef[0] = dashboard;

            DesktopFloatingController floating = new DesktopFloatingController(
                    configStore,
                    new DesktopFloatingController.Actions() {
                        @Override
                        public void onToggleStartStop() {
                            dashboard.toggleAutomation();
                        }

                        @Override
                        public void onEmergencyStop() {
                            dashboard.triggerEmergencyStop();
                        }

                        @Override
                        public void onOpenDashboard() {
                            dashboard.setVisible(true);
                            dashboard.toFront();
                        }

                        @Override
                        public void onHideFloating() {
                            if (floatingRef[0] != null) {
                                floatingRef[0].setVisible(false);
                            }
                        }
                    }
            );
            floatingRef[0] = floating;

            trayManager.install(new DesktopTrayManager.Actions() {
                @Override
                public void onOpenDashboard() {
                    SwingUtilities.invokeLater(() -> {
                        dashboard.setVisible(true);
                        dashboard.toFront();
                    });
                }

                @Override
                public void onStopAutomation() {
                    SwingUtilities.invokeLater(() -> {
                        automationService.stop("Stopped from tray");
                        dashboard.refreshDynamicStatus();
                    });
                }

                @Override
                public void onEmergencyStop() {
                    SwingUtilities.invokeLater(dashboard::triggerEmergencyStop);
                }

                @Override
                public void onExitApplication() {
                    SwingUtilities.invokeLater(exitAction);
                }
            });

            final javax.swing.Timer pillTimer = new javax.swing.Timer(1000, e -> {
                if (floating.isVisible()) {
                    floating.updateState(
                            automationService.getStatusSnapshot(),
                            configStore.getConfig().selectedMode
                    );
                }
            });

            automationService.addListener((snapshot, reason) -> SwingUtilities.invokeLater(() -> {
                floating.updateState(snapshot, configStore.getConfig().selectedMode);
                trayManager.updateStatus(snapshot.running);
                dashboard.refreshDynamicStatus();
                if (snapshot.running) {
                    if (!pillTimer.isRunning()) {
                        pillTimer.start();
                    }
                } else {
                    pillTimer.stop();
                    if (snapshot.sessionStatus == SessionState.Status.EXPIRED) {
                        trayManager.showNotification(SessionTimerLogic.MSG_SESSION_EXPIRED);
                    }
                }
            }));

            floating.setVisible(true);
            if (!configStore.getConfig().startMinimized) {
                dashboard.setVisible(true);
            }
        });
    }
}
