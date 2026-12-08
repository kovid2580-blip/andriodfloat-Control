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
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DesktopAutomationServiceTest {

    @Test
    public void movesMockedMouseWithinMultiMonitorBoundsAndStopsOnEmergencyStop() throws Exception {
        RecordingMouseAdapter mouse = new RecordingMouseAdapter();
        MovementBounds multiMonitor = new MovementBounds(-1920f, -1080f, 3840f, 2160f, 24f);
        AtomicLong clockMs = new AtomicLong(10_000L);
        TimeSource fakeTime = new TimeSource() {
            @Override
            public long elapsedRealtimeMs() {
                return clockMs.addAndGet(16L);
            }

            @Override
            public long currentTimeMillis() {
                return 1_700_000_000_000L;
            }
        };

        DesktopAutomationService service = new DesktopAutomationService(
                mouse,
                (multi, margin) -> multi ? multiMonitor : MovementBounds.ofSize(1920f, 1080f, margin),
                fakeTime,
                new Random(42L)
        );

        assertTrue(service.startRandomBounce(500f, 0.4f, 24f, true, false, true, -1880f, -500f));
        assertTrue(service.isRunning());

        // Wait briefly for daemon executor to dispatch mocked mouse moves
        long deadline = System.currentTimeMillis() + 2000L;
        while (mouse.moves.size() < 3 && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L);
        }
        assertTrue("Expected mocked mouse moves >= 3", mouse.moves.size() >= 3);

        for (int[] pt : mouse.moves) {
            assertTrue(pt[0] >= Math.floor(multiMonitor.minX) && pt[0] <= Math.ceil(multiMonitor.maxX));
            assertTrue(pt[1] >= Math.floor(multiMonitor.minY) && pt[1] <= Math.ceil(multiMonitor.maxY));
        }

        AutomationTimerCalculator.StatusSnapshot activeSnap = service.getStatusSnapshot();
        assertTrue(activeSnap.running);
        assertEquals(FloatControlConfig.MODE_RANDOM_BOUNCE, activeSnap.activeMode);

        // Emergency stop must halt thread, reset state, and be idempotent
        service.emergencyStop("Test emergency stop");
        service.emergencyStop("Repeated emergency stop");
        assertFalse(service.isRunning());
        assertEquals(0f, service.getCurrentX(), 0.01f);
        assertEquals(0f, service.getCurrentY(), 0.01f);

        int countAfterStop = mouse.moves.size();
        Thread.sleep(80L);
        assertEquals(countAfterStop, mouse.moves.size());

        AutomationTimerCalculator.StatusSnapshot stoppedSnap = service.getStatusSnapshot();
        assertFalse(stoppedSnap.running);
        assertEquals("STOPPED", stoppedSnap.getFormattedNextAction());
    }

    @Test
    public void keepAwakeCountdownAndLowDistractionModeWorkCleanly() {
        RecordingMouseAdapter mouse = new RecordingMouseAdapter();
        AtomicLong elapsed = new AtomicLong(5_000L);
        TimeSource fakeTime = () -> elapsed.get();

        DesktopAutomationService service = new DesktopAutomationService(
                mouse,
                (multi, margin) -> MovementBounds.ofSize(1920f, 1080f, margin),
                fakeTime,
                new Random(7L)
        );

        assertTrue(service.startKeepAwakeMicroCursor(true));
        assertTrue(service.isRunning());
        assertEquals("30s", service.getStatusSnapshot().getFormattedNextAction());

        elapsed.addAndGet(12_000L);
        AutomationTimerCalculator.StatusSnapshot mid = service.getStatusSnapshot();
        assertEquals("00:00:12", mid.getFormattedRunningTime());
        assertEquals("18s", mid.getFormattedNextAction());

        service.stop("Stopped");
        assertFalse(service.isRunning());
    }

    @Test
    public void timedSessionExpiresStopsComponentsAndNeverAutoRestarts() throws Exception {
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
                fakeTime,
                new Random(11L)
        );

        final List<String> reasons = new CopyOnWriteArrayList<>();
        service.addListener((snapshot, reason) -> reasons.add(reason));

        SessionDuration d15 = SessionDuration.ofPreset(SessionDuration.Preset.MINUTES_15);
        assertTrue(service.startRandomBounce(400f, 0.25f, 24f, false, false, false, 0f, 0f, d15));
        assertTrue(service.isRunning());
        assertFalse(service.getStatusSnapshot().unlimitedSession);

        // Device wall clock shift does not trigger expiration
        wall.addAndGet(3_600_000L);
        assertTrue(service.getStatusSnapshot().running);
        assertEquals(900_000L, service.getStatusSnapshot().sessionRemainingMs);

        // Advance monotonic clock halfway (UI refresh recalculates accurate remaining time)
        elapsed.addAndGet(450_000L);
        assertEquals("00:07:30", service.getStatusSnapshot().getFormattedSessionRemaining());

        // Advance monotonic clock past 15-minute deadline -> auto stops and marks EXPIRED
        elapsed.addAndGet(450_000L);
        AutomationTimerCalculator.StatusSnapshot expiredSnap = service.getStatusSnapshot();
        assertFalse(expiredSnap.running);
        assertEquals(SessionState.Status.EXPIRED, expiredSnap.sessionStatus);
        assertTrue(reasons.contains(SessionTimerLogic.MSG_SESSION_EXPIRED));

        // Repeated stops after expiration do not error and session does not auto-restart
        service.stop("Repeated");
        service.emergencyStop("Repeated emergency");
        Thread.sleep(60L);
        assertFalse(service.isRunning());
    }

    @Test
    public void emergencyStopOverridesActiveTimedSessionAndUnlimitedNeverExpires() {
        RecordingMouseAdapter mouse = new RecordingMouseAdapter();
        AtomicLong elapsed = new AtomicLong(1_000L);
        TimeSource fakeTime = elapsed::get;

        DesktopAutomationService service = new DesktopAutomationService(
                mouse,
                (multi, margin) -> MovementBounds.ofSize(1920f, 1080f, margin),
                fakeTime,
                new Random(19L)
        );

        // Unlimited remains running even after 5 hours of monotonic elapsed time
        assertTrue(service.startKeepAwakeMicroCursor(false, SessionDuration.unlimited()));
        elapsed.addAndGet(5L * 3_600_000L);
        assertTrue(service.getStatusSnapshot().running);
        assertTrue(service.getStatusSnapshot().unlimitedSession);
        assertEquals(SessionTimerLogic.LABEL_UNLIMITED, service.getStatusSnapshot().getFormattedSessionRemaining());
        service.stop("Manual stop");
        assertFalse(service.isRunning());

        // Emergency stop cancels timed session cleanly
        assertTrue(service.startKeepAwakeMicroCursor(
                false,
                SessionDuration.ofPreset(SessionDuration.Preset.MINUTES_30)
        ));
        service.emergencyStop("Emergency override");
        assertFalse(service.isRunning());
        assertEquals(SessionState.Status.STOPPED, service.getStatusSnapshot().sessionStatus);
    }

    private static final class RecordingMouseAdapter implements MouseAdapter {
        final List<int[]> moves = new CopyOnWriteArrayList<>();
        private int lastX = 100;
        private int lastY = 100;

        @Override
        public void moveMouse(int x, int y) {
            lastX = x;
            lastY = y;
            moves.add(new int[]{x, y});
        }

        @Override
        public int[] getCursorPosition() {
            return new int[]{lastX, lastY};
        }
    }
}
