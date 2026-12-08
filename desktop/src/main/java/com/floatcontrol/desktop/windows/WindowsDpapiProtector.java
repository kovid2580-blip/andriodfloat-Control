package com.floatcontrol.desktop.windows;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

/**
 * Protects local PIN hash secrets using Windows DPAPI (CurrentUser scope) via
 * System.Security.Cryptography.ProtectedData, passing data over stdin/stdout so no
 * secrets ever appear on command-line arguments or temp files.
 */
public final class WindowsDpapiProtector {

    public interface DataProtector {
        byte[] protect(byte[] plaintext) throws GeneralSecurityException;

        byte[] unprotect(byte[] protectedBytes) throws GeneralSecurityException;

        String getBackendName();
    }

    private WindowsDpapiProtector() {
    }

    public static DataProtector createDefault() {
        return new PowerShellDpapiProtector();
    }

    private static final class PowerShellDpapiProtector implements DataProtector {
        private static final String PROTECT_SCRIPT =
                "$ErrorActionPreference='Stop'; "
                        + "Add-Type -AssemblyName System.Security; "
                        + "$b=[Convert]::FromBase64String([Console]::In.ReadToEnd().Trim()); "
                        + "$p=[System.Security.Cryptography.ProtectedData]::Protect($b,$null,'CurrentUser'); "
                        + "[Console]::Out.WriteLine([Convert]::ToBase64String($p))";

        private static final String UNPROTECT_SCRIPT =
                "$ErrorActionPreference='Stop'; "
                        + "Add-Type -AssemblyName System.Security; "
                        + "$b=[Convert]::FromBase64String([Console]::In.ReadToEnd().Trim()); "
                        + "$u=[System.Security.Cryptography.ProtectedData]::Unprotect($b,$null,'CurrentUser'); "
                        + "[Console]::Out.WriteLine([Convert]::ToBase64String($u))";

        @Override
        public byte[] protect(byte[] plaintext) throws GeneralSecurityException {
            return invokeDpapi(PROTECT_SCRIPT, plaintext);
        }

        @Override
        public byte[] unprotect(byte[] protectedBytes) throws GeneralSecurityException {
            return invokeDpapi(UNPROTECT_SCRIPT, protectedBytes);
        }

        @Override
        public String getBackendName() {
            return "Windows DPAPI (CurrentUser)";
        }

        private byte[] invokeDpapi(String script, byte[] inputBytes) throws GeneralSecurityException {
            if (inputBytes == null || inputBytes.length == 0) {
                throw new GeneralSecurityException("Empty DPAPI input");
            }
            String os = System.getProperty("os.name", "");
            if (!os.toLowerCase().contains("win")) {
                throw new GeneralSecurityException("DPAPI requires Windows");
            }
            ProcessBuilder pb = new ProcessBuilder(
                    "powershell.exe",
                    "-NoProfile",
                    "-NonInteractive",
                    "-Command",
                    script
            );
            pb.redirectErrorStream(true);
            try {
                Process process = pb.start();
                String b64In = Base64.getEncoder().encodeToString(inputBytes);
                try (BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(process.getOutputStream(), StandardCharsets.US_ASCII))) {
                    writer.write(b64In);
                    writer.newLine();
                    writer.flush();
                }
                StringBuilder out = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.US_ASCII))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        out.append(line.trim());
                    }
                }
                boolean finished = process.waitFor(10, TimeUnit.SECONDS);
                if (!finished) {
                    process.destroyForcibly();
                    throw new GeneralSecurityException("Windows DPAPI operation timed out");
                }
                if (process.exitValue() != 0 || out.length() == 0) {
                    throw new GeneralSecurityException("Windows DPAPI operation failed");
                }
                return Base64.getDecoder().decode(out.toString());
            } catch (IOException | InterruptedException | IllegalArgumentException e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                throw new GeneralSecurityException("Unable to access Windows DPAPI", e);
            }
        }
    }
}
