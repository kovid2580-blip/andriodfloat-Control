package com.floatcontrol.desktop;

import com.floatcontrol.desktop.diagnostics.DesktopDiagnosticsService;
import com.floatcontrol.desktop.security.DesktopConfigStore;
import com.floatcontrol.shared.configuration.FloatControlConfig;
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
    public void persistsValidatedConfigAndLowDistractionMode() {
        Path cfgFile = tempFolder.getRoot().toPath().resolve("config.properties");
        DesktopConfigStore store = new DesktopConfigStore(cfgFile);

        store.setSelectedMode(FloatControlConfig.MODE_KEEP_AWAKE);
        store.setSelectedMode(FloatControlConfig.MODE_RANDOM_BOUNCE);
        store.getConfig().lowDistractionMode = true;
        store.getConfig().bounceSpeedPx = 5000f; // clamped on save/reload
        store.getConfig().bounceRandomness = 0.6f;
        assertTrue(store.setCustomStartPosition(true, 450f, 320f));
        assertFalse(store.setCustomStartPosition(true, Float.NaN, 100f));
        store.save();

        DesktopConfigStore reloaded = new DesktopConfigStore(cfgFile);
        assertEquals(FloatControlConfig.MODE_RANDOM_BOUNCE, reloaded.getConfig().selectedMode);
        assertEquals(FloatControlConfig.MODE_KEEP_AWAKE, reloaded.getConfig().lastNonBounceMode);
        assertTrue(reloaded.getConfig().lowDistractionMode);
        assertEquals(1600f, reloaded.getConfig().bounceSpeedPx, 0.01f);
        assertEquals(0.6f, reloaded.getConfig().bounceRandomness, 0.01f);
        assertTrue(reloaded.isUseCustomStartPosition());
        assertEquals(450f, reloaded.getCustomStartX(), 0.01f);
        assertTrue(reloaded.getSessionDuration().isUnlimited());

        reloaded.setSessionTimerConfig(new SessionTimerConfig(SessionDuration.Preset.CUSTOM, 25));
        DesktopConfigStore reloadedTimer = new DesktopConfigStore(cfgFile);
        assertEquals(25, reloadedTimer.getSessionDuration().getMinutes());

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
