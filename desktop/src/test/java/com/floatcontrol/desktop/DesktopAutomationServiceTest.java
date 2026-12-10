package com.floatcontrol.desktop;

import com.floatcontrol.desktop.automation.DesktopAutomationService;
import com.floatcontrol.desktop.windows.MouseAdapter;
import com.floatcontrol.shared.configuration.FloatControlConfig;
import com.floatcontrol.shared.movement.MovementBounds;
import com.floatcontrol.shared.timers.AutomationTimerCalculator;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionState;
import com.floatcontrol.shared.timers.SessionTimerLogic;
import com.floatcontrol.shared.timers.TimeSource;

import org.junit.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DesktopAutomationServiceTest {

    @Test
    public void executesMoveAndJumpCycleAndStopsOnEmergencyStop() throws Exception {
        RecordingMouseAdapter mouse = new RecordingMouseAdapter();
        AtomicLong elapsed = new AtomicLong(10_000L);
        TimeSource fakeTime = elapsed::get;

        DesktopAutomationService service = new DesktopAutomationService(
                mouse,
                (multi, margin) -> MovementBounds.ofSize(1920f, 1080f, margin),
                fakeTime
        );

        assertTrue(service.startGamerAutomation(400, 650, 1100, 650, SessionDuration.unlimited()));
        assertTrue(service.isRunning());

        long deadline = System.currentTimeMillis() + 2000L;
        while (mouse.actions.size() < 2 && System.currentTimeMillis() < deadline) {
            Thread.sleep(25L);
        }
        assertTrue("Expected MOVE and JUMP sequence", mouse.actions.size() >= 2);
        assertEquals("SWIPE:400,650->400,500", mouse.actions.get(0));
        assertEquals("JUMP:1100,650", mouse.actions.get(1));

        AutomationTimerCalculator.StatusSnapshot activeSnap = service.getStatusSnapshot();
        assertTrue(activeSnap.running);
        assertEquals(FloatControlConfig.MODE_GAMER, activeSnap.activeMode);

        // Emergency stop halts automation idempotently
        service.emergencyStop("Test emergency stop");
        service.emergencyStop("Repeated emergency stop");
        assertFalse(service.isRunning());
        assertEquals("STOPPED", service.getStatusSnapshot().getFormattedNextAction());
    }

    @Test
    public void timedSessionExpiresStopsAutomationAndNeverAutoRestarts() throws Exception {
        RecordingMouseAdapter mouse = new RecordingMouseAdapter();
        AtomicLong elapsed = new AtomicLong(10_000L);
        AtomicLong wall = new AtomicLong(1_700_000_000_000L);
        TimeSource fakeTime = new TimeSource() {
            @Override
            public long elapsedRealtimeMs() {
                return elapsed.get();
            }

            @Override
            public long currentTimeMillis() {
                return wall.get();
            }
        };

        DesktopAutomationService service = new DesktopAutomationService(
                mouse,
                (multi, margin) -> MovementBounds.ofSize(1920f, 1080f, margin),
                fakeTime
        );

        final List<String> reasons = new CopyOnWriteArrayList<>();
        service.addListener((snapshot, reason) -> reasons.add(reason));

        SessionDuration d15 = SessionDuration.ofPreset(SessionDuration.Preset.MINUTES_15);
        assertTrue(service.startGamerAutomation(400, 650, 1100, 650, d15));
        assertTrue(service.isRunning());
        assertFalse(service.getStatusSnapshot().unlimitedSession);

        // Wall-clock jump must not trigger premature expiration
        wall.addAndGet(3_600_000L);
        assertTrue(service.getStatusSnapshot().running);
        assertEquals(900_000L, service.getStatusSnapshot().sessionRemainingMs);

        elapsed.addAndGet(450_000L);
        assertEquals("00:07:30", service.getStatusSnapshot().getFormattedSessionRemaining());

        elapsed.addAndGet(450_000L);
        AutomationTimerCalculator.StatusSnapshot expiredSnap = service.getStatusSnapshot();
        assertFalse(expiredSnap.running);
        assertEquals(SessionState.Status.EXPIRED, expiredSnap.sessionStatus);
        assertTrue(reasons.contains(SessionTimerLogic.MSG_SESSION_EXPIRED));

        service.stop("Repeated");
        service.emergencyStop("Repeated emergency");
        Thread.sleep(50L);
        assertFalse(service.isRunning());
    }

    @Test
    public void unlimitedGamerModeNeverExpiresAutomaticallyAndPauseResumeWorks() {
        RecordingMouseAdapter mouse = new RecordingMouseAdapter();
        AtomicLong elapsed = new AtomicLong(1_000L);
        TimeSource fakeTime = elapsed::get;

        DesktopAutomationService service = new DesktopAutomationService(
                mouse,
                (multi, margin) -> MovementBounds.ofSize(1920f, 1080f, margin),
                fakeTime
        );

        assertTrue(service.startGamerAutomation(300, 700, 900, 700, SessionDuration.unlimited()));
        elapsed.addAndGet(5L * 3_600_000L);
        assertTrue(service.getStatusSnapshot().running);
        assertTrue(service.getStatusSnapshot().unlimitedSession);
        assertEquals(SessionTimerLogic.LABEL_UNLIMITED, service.getStatusSnapshot().getFormattedSessionRemaining());

        assertTrue(service.pause("Pause test"));
        assertTrue(service.isPaused());
        assertEquals("05:00:00", service.getStatusSnapshot().getFormattedRunningTime());

        assertTrue(service.resume());
        assertTrue(service.isRunning());

        service.emergencyStop("Emergency");
        assertFalse(service.isRunning());
        assertFalse(service.isPaused());
    }

    private static final class RecordingMouseAdapter implements MouseAdapter {
        final List<String> actions = new CopyOnWriteArrayList<>();

        @Override
        public void moveMouse(int x, int y) {
        }

        @Override
        public int[] getCursorPosition() {
            return new int[]{100, 100};
        }

        @Override
        public void swipeDrag(int startX, int startY, int endX, int endY, long durationMs) {
            actions.add("SWIPE:" + startX + "," + startY + "->" + endX + "," + endY);
        }

        @Override
        public void leftClick(int x, int y) {
            actions.add("JUMP:" + x + "," + y);
        }
    }
}
