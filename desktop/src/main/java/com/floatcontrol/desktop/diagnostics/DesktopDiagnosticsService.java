package com.floatcontrol.desktop.diagnostics;

import com.floatcontrol.desktop.windows.WindowsPlatformInfo;
import com.floatcontrol.shared.diagnostics.DiagnosticReportFormatter;
import com.floatcontrol.shared.diagnostics.FramePerformanceTracker;
import com.floatcontrol.shared.diagnostics.InputDiagnosticsTracker;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Coordinates genuine Windows Swing mouse-event diagnostics, Swing UI render frame-time
 * tracking, and local report export.
 */
public final class DesktopDiagnosticsService {

    public static final String LIMITATION_NOTE =
            "Software response delay reflects OS-to-Swing event queue dispatch (not hardware display latency). "
                    + "FPS/frame-time measures FloatControl's own Swing render loop; FloatControl does not hook "
                    + "external DirectX/Vulkan/OpenGL game processes.";

    private final InputDiagnosticsTracker inputTracker = new InputDiagnosticsTracker();
    private final FramePerformanceTracker frameTracker =
            new FramePerformanceTracker("FloatControl Desktop UI (Swing Repaint)");

    public void recordMouseSample(double x, double y, long nanoTime, double processingDelayMs) {
        inputTracker.recordSample(x, y, nanoTime, processingDelayMs);
    }

    public void endStroke() {
        inputTracker.endStroke();
    }

    public void recordFrameNanos(long nanoTime) {
        frameTracker.recordFrameNanos(nanoTime);
    }

    public void reset() {
        inputTracker.reset();
        frameTracker.reset();
    }

    public InputDiagnosticsTracker.Snapshot getInputSnapshot() {
        return inputTracker.getSnapshot(System.nanoTime());
    }

    public FramePerformanceTracker.Snapshot getFrameSnapshot() {
        return frameTracker.getSnapshot();
    }

    public Path exportLocalReport() throws IOException {
        return exportLocalReport(WindowsPlatformInfo.getAppDataDirectory().resolve("reports"));
    }

    public Path exportLocalReport(Path reportsDir) throws IOException {
        Files.createDirectories(reportsDir);
        String osLabel = System.getProperty("os.name", "Windows") + " ("
                + System.getProperty("os.arch", "x64") + ")";
        String content = DiagnosticReportFormatter.formatReport(
                osLabel,
                getInputSnapshot(),
                getFrameSnapshot(),
                LIMITATION_NOTE
        );
        Path outFile = reportsDir.resolve(
                String.format(Locale.US, "floatcontrol-report-%d.txt", System.currentTimeMillis())
        );
        Files.writeString(outFile, content, StandardCharsets.UTF_8);
        return outFile;
    }
}
