package com.floatcontrol.desktop;

import com.floatcontrol.desktop.diagnostics.DesktopDiagnosticsService;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.shared.timers.SessionDuration;
import com.floatcontrol.shared.timers.SessionTimerConfig;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DesktopConfigAndDiagnosticsTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void persistsValidatedGamerAndMouseConfigSeparately() {
        Path cfgFile = tempFolder.getRoot().toPath().resolve("config.properties");
        DesktopConfigStore store = new DesktopConfigStore(cfgFile);

        assertTrue(store.setGamerTargets(450f, 320f, 950f, 650f));
        assertFalse(store.setGamerTargets(Float.NaN, 100f, 200f, 300f));
        store.getConfig().lowDistractionMode = true;
        store.getMouseConfig().cursorSpeedStepPx = 999; // clamped on save/reload
        store.save();

        DesktopConfigStore reloaded = new DesktopConfigStore(cfgFile);
        assertEquals(450f, reloaded.getConfig().gamerMoveX, 0.01f);
        assertEquals(650f, reloaded.getConfig().gamerJumpY, 0.01f);
        assertTrue(reloaded.getConfig().lowDistractionMode);
        assertEquals(160, reloaded.getMouseConfig().cursorSpeedStepPx);
        assertTrue(reloaded.getSessionDuration().isUnlimited());
        assertTrue(reloaded.getMouseSessionDuration().isUnlimited());

        reloaded.setSessionTimerConfig(new SessionTimerConfig(SessionDuration.Preset.CUSTOM, 25));
        DesktopConfigStore reloadedTimer = new DesktopConfigStore(cfgFile);
        assertEquals(25, reloadedTimer.getSessionDuration().getMinutes());
        assertTrue(reloadedTimer.getMouseSessionDuration().isUnlimited());

        reloadedTimer.clearAll();
        assertFalse(Files.exists(cfgFile));
        assertTrue(reloadedTimer.getSessionDuration().isUnlimited());
    }

    @Test
    public void exportsLocalDiagnosticReportWithGenuineMeasurements() throws Exception {
        DesktopDiagnosticsService diag = new DesktopDiagnosticsService();
        diag.recordMouseSample(10.0, 20.0, 1_000_000_000L, 1.5);
        diag.recordMouseSample(110.0, 20.0, 1_500_000_000L, 2.5);
        diag.recordFrameNanos(2_000_000_000L);
        diag.recordFrameNanos(2_016_000_000L);

        Path reportsDir = tempFolder.newFolder("reports").toPath();
        Path report = diag.exportLocalReport(reportsDir);
        assertTrue(Files.exists(report));
        String content = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(content.contains("Total Distance: 100.0 px"));
        assertTrue(content.contains("FloatControl Desktop UI (Swing Repaint)"));
    }
}
