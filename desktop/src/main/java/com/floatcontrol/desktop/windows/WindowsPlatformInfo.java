package com.floatcontrol.desktop.windows;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

/**
 * Reports standard-user / company-managed-device compatibility and manages optional,
 * explicit user-consented HKCU startup registration without admin rights or policy bypasses.
 */
public final class WindowsPlatformInfo {

    private static final String RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    private static final String VALUE_NAME = "FloatControl";

    private WindowsPlatformInfo() {
    }

    public static Path getAppDataDirectory() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isEmpty()) {
            return Paths.get(localAppData, "FloatControl");
        }
        return Paths.get(System.getProperty("user.home", "."), ".floatcontrol");
    }

    public static boolean isLocalAppDataWritable() {
        try {
            Path dir = getAppDataDirectory();
            Files.createDirectories(dir);
            return Files.isWritable(dir);
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    public static boolean isRunningElevatedAdmin() {
        try {
            Path systemRoot = Paths.get(System.getenv("SystemRoot") != null
                    ? System.getenv("SystemRoot") : "C:\\Windows", "System32", "config");
            // Standard non-admin accounts cannot write to System32\config; quick zero-elevation probe.
            return Files.isWritable(systemRoot);
        } catch (SecurityException e) {
            return false;
        }
    }

    public static String setUserStartupEnabled(boolean enabled, String executableOrCommand) {
        if (enabled && (executableOrCommand == null || executableOrCommand.trim().isEmpty())) {
            return "No launchable executable path available for startup entry.";
        }
        String[] cmd = enabled
                ? new String[]{"reg.exe", "add", RUN_KEY, "/v", VALUE_NAME, "/t", "REG_SZ", "/d", executableOrCommand, "/f"}
                : new String[]{"reg.exe", "delete", RUN_KEY, "/v", VALUE_NAME, "/f"};
        try {
            Process process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append(' ');
                }
            }
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return "Startup configuration timed out.";
            }
            int exit = process.exitValue();
            if (!enabled && exit != 0) {
                // Deleting a non-existent value is harmless.
                return null;
            }
            if (exit != 0) {
                return "Blocked by system or IT policy. Administrator or IT approval may be required.";
            }
            return null;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return "Unable to update startup entry (company policy may restrict registry access).";
        }
    }
}
