package com.floatcontrol.desktop;

import com.floatcontrol.desktop.security.WindowsPinManager;
import com.floatcontrol.desktop.windows.WindowsDpapiProtector;
import com.floatcontrol.shared.timers.TimeSource;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WindowsPinManagerTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private Path securityFile;
    private FakeTimeSource timeSource;
    private WindowsPinManager pinManager;

    @Before
    public void setUp() throws Exception {
        securityFile = tempFolder.newFile("security.properties").toPath();
        Files.deleteIfExists(securityFile);
        timeSource = new FakeTimeSource();
        pinManager = new WindowsPinManager(
                securityFile,
                timeSource,
                new TestAesProtector(),
                new SecureRandom()
        );
    }

    @Test
    public void pinSetupVerifyThrottlingTimeoutAndNoPlaintextStorage() throws Exception {
        assertFalse(pinManager.isPinEnabled());
        assertEquals(
                WindowsPinManager.Status.SUCCESS,
                pinManager.setupPin("7391".toCharArray(), "7391".toCharArray()).status
        );
        assertTrue(pinManager.isPinEnabled());

        String storedContent = Files.readString(securityFile, StandardCharsets.UTF_8);
        assertFalse(storedContent.contains("7391"));

        pinManager.lockNow();
        assertFalse(pinManager.isUnlocked(60_000L));

        assertEquals(WindowsPinManager.Status.INVALID_PIN, pinManager.verifyPin("0001".toCharArray()).status);
        assertEquals(WindowsPinManager.Status.INVALID_PIN, pinManager.verifyPin("0002".toCharArray()).status);
        WindowsPinManager.VerificationResult third = pinManager.verifyPin("0003".toCharArray());
        assertEquals(WindowsPinManager.Status.INVALID_PIN, third.status);
        assertEquals(5_000L, third.retryAfterMs);

        // Even correct PIN blocked during lockout
        assertEquals(WindowsPinManager.Status.LOCKED_OUT, pinManager.verifyPin("7391".toCharArray()).status);

        timeSource.advance(5_000L);
        assertEquals(WindowsPinManager.Status.SUCCESS, pinManager.verifyPin("7391".toCharArray()).status);
        assertTrue(pinManager.isUnlocked(60_000L));

        // Inactivity timeout locks protected settings
        timeSource.advance(60_000L);
        assertFalse(pinManager.isUnlocked(60_000L));

        // Disable requires current PIN
        assertEquals(WindowsPinManager.Status.INVALID_PIN, pinManager.disablePin("9999".toCharArray()).status);
        assertEquals(WindowsPinManager.Status.SUCCESS, pinManager.disablePin("7391".toCharArray()).status);
        assertFalse(pinManager.isPinEnabled());
    }

    private static final class FakeTimeSource implements TimeSource {
        private long elapsed = 10_000L;
        private long wall = 1_700_000_000_000L;

        void advance(long ms) {
            elapsed += ms;
            wall += ms;
        }

        @Override
        public long elapsedRealtimeMs() {
            return elapsed;
        }

        @Override
        public long currentTimeMillis() {
            return wall;
        }
    }

    private static final class TestAesProtector implements WindowsDpapiProtector.DataProtector {
        private final SecretKey key;

        TestAesProtector() throws Exception {
            KeyGenerator gen = KeyGenerator.getInstance("AES");
            gen.init(256);
            this.key = gen.generateKey();
        }

        @Override
        public byte[] protect(byte[] plaintext) throws GeneralSecurityException {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = c.getIV();
            byte[] ct = c.doFinal(plaintext);
            byte[] out = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ct, 0, out, iv.length, ct.length);
            return out;
        }

        @Override
        public byte[] unprotect(byte[] protectedBytes) throws GeneralSecurityException {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, protectedBytes, 0, 12));
            return c.doFinal(protectedBytes, 12, protectedBytes.length - 12);
        }

        @Override
        public String getBackendName() {
            return "Test AES-GCM Protector";
        }
    }
}
