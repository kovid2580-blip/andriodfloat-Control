package com.floatcontrol.desktop;

import com.floatcontrol.desktop.automation.DesktopAutomationService;
import com.floatcontrol.desktop.diagnostics.DesktopDiagnosticsService;
import com.floatcontrol.desktop.modes.DesktopModeManager;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.desktop.security.WindowsPinManager;
import com.floatcontrol.desktop.ui.DesktopFloatingController;
import com.floatcontrol.desktop.ui.DesktopTrayManager;
import com.floatcontrol.desktop.ui.MainDashboardFrame;
import com.floatcontrol.desktop.ui.ModeSelectionFrame;
import com.floatcontrol.desktop.ui.MouseDashboardFrame;
import com.floatcontrol.desktop.ui.MouseFloatingPanel;
import com.floatcontrol.desktop.windows.MouseAdapter;
import com.floatcontrol.desktop.windows.WindowsDisplayMonitor;
import com.floatcontrol.shared.modes.ActiveMode;
import com.floatcontrol.shared.modes.MouseFloatingConfig;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.shared.timers.SessionTimerLogic;

import java.awt.AWTException;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Windows desktop entrypoint for FloatControl. Launches into the clean Mode Selection screen
 * without automatically starting either Gamer Mode or Mouse Floating Mode.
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
            DesktopModeManager modeManager = new DesktopModeManager(
                    configStore,
                    automationService,
                    mouseAdapter,
                    WindowsDisplayMonitor::getMovementBounds
            );

            final ModeSelectionFrame[] selectorRef = new ModeSelectionFrame[1];
            final MainDashboardFrame[] gamerDashRef = new MainDashboardFrame[1];
            final MouseDashboardFrame[] mouseDashRef = new MouseDashboardFrame[1];
            final DesktopFloatingController[] gamerFloatRef = new DesktopFloatingController[1];
            final MouseFloatingPanel[] mouseFloatRef = new MouseFloatingPanel[1];
            final DesktopTrayManager trayManager = new DesktopTrayManager();

            Runnable emergencyStopAll = () -> {
                modeManager.emergencyStopAll("Emergency stop");
                if (gamerFloatRef[0] != null) {
                    gamerFloatRef[0].updateState(
                            automationService.getStatusSnapshot(),
                            configStore.getConfig().selectedMode
                    );
                }
                if (mouseFloatRef[0] != null) {
                    mouseFloatRef[0].setVisible(false);
                }
                if (gamerDashRef[0] != null) {
                    gamerDashRef[0].refreshDynamicStatus();
                }
                if (mouseDashRef[0] != null) {
                    mouseDashRef[0].refreshStatus();
                }
                if (selectorRef[0] != null) {
                    selectorRef[0].refreshStatus();
                }
                trayManager.updateStatus(ActiveMode.ACTIVE_NONE);
            };

            Runnable exitAction = () -> {
                modeManager.emergencyStopAll("Exit FloatControl");
                automationService.shutdown();
                trayManager.uninstall();
                if (gamerFloatRef[0] != null) {
                    gamerFloatRef[0].dispose();
                }
                if (mouseFloatRef[0] != null) {
                    mouseFloatRef[0].dispose();
                }
                if (gamerDashRef[0] != null) {
                    gamerDashRef[0].dispose();
                }
                if (mouseDashRef[0] != null) {
                    mouseDashRef[0].dispose();
                }
                if (selectorRef[0] != null) {
                    selectorRef[0].dispose();
                }
                System.exit(0);
            };

            modeManager.setUiHooks(new DesktopModeManager.UiHooks() {
                @Override
                public void onHideGamerFloating() {
                    SwingUtilities.invokeLater(() -> {
                        if (gamerFloatRef[0] != null) {
                            gamerFloatRef[0].setVisible(false);
                        }
                    });
                }

                @Override
                public void onHideMouseFloating() {
                    SwingUtilities.invokeLater(() -> {
                        if (mouseFloatRef[0] != null) {
                            mouseFloatRef[0].setVisible(false);
                        }
                    });
                }
            });

            MainDashboardFrame gamerDash = new MainDashboardFrame(
                    configStore,
                    pinManager,
                    automationService,
                    modeManager,
                    diagnosticsService,
                    new MainDashboardFrame.AppCallbacks() {
                        @Override
                        public void onBackToModeSelector() {
                            if (gamerDashRef[0] != null) {
                                gamerDashRef[0].setVisible(false);
                            }
                            if (selectorRef[0] != null) {
                                selectorRef[0].setVisible(true);
                                selectorRef[0].toFront();
                            }
                        }

                        @Override
                        public void onShowFloatingController() {
                            modeManager.activateGamerMode("Gamer Floating Panel opened");
                            if (mouseFloatRef[0] != null) {
                                mouseFloatRef[0].setVisible(false);
                            }
                            if (gamerFloatRef[0] != null) {
                                gamerFloatRef[0].updateState(
                                        automationService.getStatusSnapshot(),
                                        configStore.getConfig().selectedMode
                                );
                                gamerFloatRef[0].setVisible(true);
                            }
                        }

                        @Override
                        public void onEmergencyStopAll() {
                            emergencyStopAll.run();
                        }

                        @Override
                        public void onExitApplication() {
                            exitAction.run();
                        }
                    }
            );
            gamerDashRef[0] = gamerDash;

            MouseDashboardFrame mouseDash = new MouseDashboardFrame(
                    configStore,
                    pinManager,
                    modeManager,
                    new MouseDashboardFrame.AppCallbacks() {
                        @Override
                        public void onBackToModeSelector() {
                            if (mouseDashRef[0] != null) {
                                mouseDashRef[0].setVisible(false);
                            }
                            if (selectorRef[0] != null) {
                                selectorRef[0].setVisible(true);
                                selectorRef[0].toFront();
                            }
                        }

                        @Override
                        public void onShowMouseFloatingPanel() {
                            modeManager.getMouseController().start();
                            if (gamerFloatRef[0] != null) {
                                gamerFloatRef[0].setVisible(false);
                            }
                            if (mouseFloatRef[0] != null) {
                                mouseFloatRef[0].updateState(modeManager.getMouseController());
                                mouseFloatRef[0].setVisible(true);
                            }
                        }

                        @Override
                        public void onHideMouseFloatingPanel() {
                            if (mouseFloatRef[0] != null) {
                                mouseFloatRef[0].setVisible(false);
                            }
                        }

                        @Override
                        public void onEmergencyStopAll() {
                            emergencyStopAll.run();
                        }
                    }
            );
            mouseDashRef[0] = mouseDash;

            DesktopFloatingController gamerFloating = new DesktopFloatingController(
                    configStore,
                    new DesktopFloatingController.Actions() {
                        @Override
                        public void onToggleStartPause() {
                            gamerDash.toggleStartPause();
                        }

                        @Override
                        public void onStopGamer() {
                            gamerDash.stopGamerOnly();
                        }

                        @Override
                        public void onToggleBounceMode() {
                            gamerDash.toggleBounceSubMode();
                        }

                        @Override
                        public void onEmergencyStop() {
                            emergencyStopAll.run();
                        }

                        @Override
                        public void onOpenDashboard() {
                            gamerDash.setVisible(true);
                            gamerDash.toFront();
                        }

                        @Override
                        public void onHideFloating() {
                            if (gamerFloatRef[0] != null) {
                                gamerFloatRef[0].setVisible(false);
                            }
                        }
                    }
            );
            gamerFloatRef[0] = gamerFloating;

            MouseFloatingPanel mouseFloating = new MouseFloatingPanel(
                    configStore,
                    new MouseFloatingPanel.Actions() {
                        @Override
                        public void onCursorMoveDelta(int dx, int dy) {
                            modeManager.getMouseController().moveCursorBy(dx, dy);
                        }

                        @Override
                        public void onLeftClick() {
                            modeManager.getMouseController().leftClick();
                        }

                        @Override
                        public void onDoubleClick() {
                            modeManager.getMouseController().doubleClick();
                        }

                        @Override
                        public void onRightClick() {
                            modeManager.getMouseController().rightClick();
                        }

                        @Override
                        public void onScrollUp() {
                            modeManager.getMouseController().scrollUp();
                        }

                        @Override
                        public void onScrollDown() {
                            modeManager.getMouseController().scrollDown();
                        }

                        @Override
                        public void onSpeedDelta(int deltaPx) {
                            int next = MouseFloatingConfig.clampCursorStep(
                                    modeManager.getMouseController().getCursorSpeedStepPx() + deltaPx
                            );
                            modeManager.getMouseController().setCursorSpeedStepPx(next);
                        }

                        @Override
                        public void onToggleMinimized() {
                            boolean next = !modeManager.getMouseController().isMinimized();
                            modeManager.getMouseController().setMinimized(next);
                        }

                        @Override
                        public void onOpenMouseDashboard() {
                            mouseDash.setVisible(true);
                            mouseDash.toFront();
                        }

                        @Override
                        public void onStopMouse() {
                            modeManager.getMouseController().stop("Stopped floating mouse");
                            mouseFloatRef[0].setVisible(false);
                            mouseDash.refreshStatus();
                        }
                    }
            );
            mouseFloatRef[0] = mouseFloating;

            ModeSelectionFrame selector = new ModeSelectionFrame(
                    modeManager,
                    configStore,
                    pinManager,
                    new ModeSelectionFrame.Actions() {
                        @Override
                        public void onOpenGamerMode() {
                            selectorRef[0].setVisible(false);
                            mouseDash.setVisible(false);
                            gamerDash.setVisible(true);
                            gamerDash.toFront();
                        }

                        @Override
                        public void onOpenMouseMode() {
                            selectorRef[0].setVisible(false);
                            gamerDash.setVisible(false);
                            mouseDash.setVisible(true);
                            mouseDash.toFront();
                        }

                        @Override
                        public void onEmergencyStop() {
                            emergencyStopAll.run();
                        }

                        @Override
                        public void onExitApplication() {
                            exitAction.run();
                        }
                    }
            );
            selectorRef[0] = selector;

            trayManager.install(new DesktopTrayManager.Actions() {
                @Override
                public void onOpenModeSelector() {
                    SwingUtilities.invokeLater(() -> {
                        selector.setVisible(true);
                        selector.toFront();
                    });
                }

                @Override
                public void onStopActiveMode() {
                    SwingUtilities.invokeLater(() -> {
                        ActiveMode active = modeManager.getActiveMode();
                        if (active == ActiveMode.ACTIVE_GAMER) {
                            gamerDash.stopGamerOnly();
                        } else if (active == ActiveMode.ACTIVE_MOUSE) {
                            modeManager.getMouseController().stop("Stopped from tray");
                            mouseFloating.setVisible(false);
                            mouseDash.refreshStatus();
                        }
                        selector.refreshStatus();
                        trayManager.updateStatus(modeManager.getActiveMode());
                    });
                }

                @Override
                public void onEmergencyStop() {
                    SwingUtilities.invokeLater(emergencyStopAll);
                }

                @Override
                public void onExitApplication() {
                    SwingUtilities.invokeLater(exitAction);
                }
            });

            final javax.swing.Timer gamerPillTimer = new javax.swing.Timer(1000, e -> {
                if (gamerFloating.isVisible()) {
                    gamerFloating.updateState(
                            automationService.getStatusSnapshot(),
                            configStore.getConfig().selectedMode
                    );
                }
            });

            final javax.swing.Timer mousePollTimer = new javax.swing.Timer(1000, e -> {
                modeManager.getMouseController().pollTimerExpiration();
                if (mouseFloating.isVisible()) {
                    mouseFloating.updateState(modeManager.getMouseController());
                }
                if (mouseDash.isVisible()) {
                    mouseDash.refreshStatus();
                }
            });

            automationService.addListener((snapshot, reason) -> SwingUtilities.invokeLater(() -> {
                gamerFloating.updateState(snapshot, configStore.getConfig().selectedMode);
                gamerDash.refreshDynamicStatus();
                trayManager.updateStatus(modeManager.getActiveMode());
                selector.refreshStatus();
                if (snapshot.running) {
                    if (!gamerPillTimer.isRunning()) {
                        gamerPillTimer.start();
                    }
                } else {
                    gamerPillTimer.stop();
                    if (snapshot.sessionStatus == SessionState.Status.EXPIRED) {
                        trayManager.showNotification(SessionTimerLogic.MSG_SESSION_EXPIRED);
                    }
                }
            }));

            modeManager.getMouseController().addListener((active, cx, cy, lastAction) ->
                    SwingUtilities.invokeLater(() -> {
                        mouseFloating.updateState(modeManager.getMouseController());
                        mouseDash.refreshStatus();
                        trayManager.updateStatus(modeManager.getActiveMode());
                        selector.refreshStatus();
                        if (active) {
                            if (!mousePollTimer.isRunning()) {
                                mousePollTimer.start();
                            }
                        } else {
                            mousePollTimer.stop();
                        }
                    }));

            modeManager.addListener((prev, curr, reason) -> SwingUtilities.invokeLater(() -> {
                trayManager.updateStatus(curr);
                selector.refreshStatus();
            }));

            // Startup policy: always open Mode Selection screen, never start automation or floating overlays automatically.
            if (!configStore.getConfig().startMinimized) {
                selector.setVisible(true);
            }
        });
    }
}
