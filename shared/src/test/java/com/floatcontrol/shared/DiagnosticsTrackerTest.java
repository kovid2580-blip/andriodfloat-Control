package com.floatcontrol.shared;

import com.floatcontrol.shared.diagnostics.DiagnosticReportFormatter;
import com.floatcontrol.shared.diagnostics.FramePerformanceTracker;
import com.floatcontrol.shared.diagnostics.InputDiagnosticsTracker;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DiagnosticsTrackerTest {

    @Test
    public void measuresPointerDistanceSpeedFrequencyLatencyAndFormatsReport() {
        InputDiagnosticsTracker input = new InputDiagnosticsTracker();
        long t0 = 1_000_000_000L;
        input.recordSample(0.0, 0.0, t0, 2.0);
        input.recordSample(300.0, 0.0, t0 + 500_000_000L, 4.0);
        input.recordSample(300.0, 400.0, t0 + 1_000_000_000L, 6.0);

        InputDiagnosticsTracker.Snapshot snap = input.getSnapshot(t0 + 1_000_000_000L);
        assertEquals(3L, snap.eventCount);
        assertEquals(1000L, snap.durationMs);
        assertEquals(700.0, snap.totalDistancePx, 0.01);
        assertEquals(700.0, snap.averageSpeedPxPerSec, 0.01);
        assertEquals(3.0, snap.eventFrequencyHz, 0.01);
        assertEquals(100.0, snap.movementConsistencyPct, 0.01);
        assertEquals(2.0, snap.minResponseDelayMs, 0.01);
        assertEquals(4.0, snap.avgResponseDelayMs, 0.01);
        assertEquals(6.0, snap.maxResponseDelayMs, 0.01);

        FramePerformanceTracker frames = new FramePerformanceTracker("Test Canvas");
        long f0 = 2_000_000_000L;
        frames.recordFrameNanos(f0);
        frames.recordFrameNanos(f0 + 16_000_000L);
        frames.recordFrameNanos(f0 + 32_000_000L);

        FramePerformanceTracker.Snapshot fSnap = frames.getSnapshot();
        assertEquals(2L, fSnap.frameCount);
        assertEquals(16.0, fSnap.avgFrameTimeMs, 0.01);
        assertEquals(62.5, fSnap.averageFps, 0.1);
        assertEquals(100.0, fSnap.consistencyPct, 0.01);

        String report = DiagnosticReportFormatter.formatReport("Windows", snap, fSnap, "App-only FPS");
        assertTrue(report.contains("Total Distance: 700.0 px"));
        assertTrue(report.contains("App-only FPS"));
    }
}
