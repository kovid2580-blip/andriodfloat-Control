package com.floatcontrol.desktop.ui;

import com.floatcontrol.shared.timers.HoldToConfirmLogic;

import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashMap;
import java.util.Map;

import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Attaches press-and-hold (5 seconds by default) behavior with live countdown feedback
 * to Swing buttons to prevent accidental clicks during automation or gameplay.
 */
public final class SwingHoldButtonHelper {

    public interface HoldCondition {
        boolean requiresHold();
    }

    private static final int POLL_INTERVAL_MS = 100;

    private final Map<AbstractButton, Binding> bindings = new HashMap<>();

    public void attach(
            AbstractButton button,
            boolean compactLabel,
            HoldCondition condition,
            Runnable onConfirmed
    ) {
        if (button == null || onConfirmed == null) {
            return;
        }
        Binding binding = new Binding(button, compactLabel, condition, onConfirmed);
        bindings.put(button, binding);
        installMouseListener(button, binding);
    }

    public boolean isHolding(AbstractButton button) {
        Binding binding = bindings.get(button);
        return binding != null && binding.logic.isHolding();
    }

    public void cancelAll() {
        for (Binding binding : bindings.values()) {
            binding.cancel();
        }
    }

    private static void installMouseListener(AbstractButton button, Binding binding) {
        MouseAdapter listener = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e) || !button.isEnabled()) {
                    return;
                }
                binding.onPressed();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (!button.contains(e.getPoint())) {
                    binding.cancel();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                binding.cancel();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                binding.onReleased(button.contains(e.getPoint()));
            }
        };
        button.addMouseListener(listener);
        button.addMouseMotionListener(listener);
    }

    private static final class Binding {
        final AbstractButton button;
        final boolean compactLabel;
        final HoldCondition condition;
        final Runnable onConfirmed;
        final HoldToConfirmLogic logic;
        final Timer pollTimer;

        String idleLabel;
        long activeHoldId = -1L;
        boolean waitingImmediateRelease;
        boolean triggeredCurrentPress;

        Binding(
                AbstractButton button,
                boolean compactLabel,
                HoldCondition condition,
                Runnable onConfirmed
        ) {
            this.button = button;
            this.compactLabel = compactLabel;
            this.condition = condition;
            this.onConfirmed = onConfirmed;
            this.logic = new HoldToConfirmLogic(() -> System.nanoTime() / 1_000_000L);
            this.pollTimer = new Timer(POLL_INTERVAL_MS, e -> onTick());
            this.pollTimer.setRepeats(true);
            this.pollTimer.setCoalesce(true);
        }

        void onPressed() {
            cancel();
            triggeredCurrentPress = false;
            if (condition != null && !condition.requiresHold()) {
                waitingImmediateRelease = true;
                return;
            }
            idleLabel = button.getText();
            activeHoldId = logic.beginHold();
            updateCountdownLabel();
            pollTimer.start();
        }

        void onReleased(boolean inside) {
            if (triggeredCurrentPress) {
                triggeredCurrentPress = false;
                return;
            }
            if (waitingImmediateRelease) {
                waitingImmediateRelease = false;
                if (inside && button.isEnabled()) {
                    onConfirmed.run();
                }
                return;
            }
            cancel();
        }

        void onTick() {
            if (activeHoldId < 0L || !logic.isHolding()) {
                pollTimer.stop();
                return;
            }
            if (!button.isShowing() || !button.isEnabled()) {
                cancel();
                return;
            }
            if (logic.pollTrigger(activeHoldId)) {
                completeHold();
            } else {
                updateCountdownLabel();
            }
        }

        void completeHold() {
            pollTimer.stop();
            activeHoldId = -1L;
            triggeredCurrentPress = true;
            waitingImmediateRelease = false;
            restoreIdleLabel();
            onConfirmed.run();
        }

        void cancel() {
            pollTimer.stop();
            boolean wasHolding = logic.isHolding() || activeHoldId >= 0L;
            activeHoldId = -1L;
            waitingImmediateRelease = false;
            logic.cancelHold();
            if (wasHolding) {
                restoreIdleLabel();
            }
        }

        private void updateCountdownLabel() {
            int remainingSec = Math.max(1, logic.getRemainingSecondsCeil());
            button.setText(compactLabel ? (remainingSec + "s") : ("Hold " + remainingSec + "s"));
        }

        private void restoreIdleLabel() {
            if (idleLabel != null) {
                button.setText(idleLabel);
                idleLabel = null;
            }
        }
    }
}
