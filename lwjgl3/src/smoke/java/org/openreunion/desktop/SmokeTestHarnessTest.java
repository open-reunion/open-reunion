package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

class SmokeTestHarnessTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("withIsolatedLogs routes output into the temp log dir and restores openreunion.logDir")
    void withIsolatedLogsSavesAndRestoresProperty() throws IOException {
        String sentinel = tempDir.resolve("previous").toString();
        String previous = System.getProperty(SmokeTestHarness.LOG_DIR_PROPERTY);
        System.setProperty(SmokeTestHarness.LOG_DIR_PROPERTY, sentinel);
        Path logsDir = tempDir.resolve("smoke-logs");
        try {
            SmokeTestHarness.withIsolatedLogs(logsDir, () -> {
                DesktopLogging.initialise();
                LoggerFactory.getLogger(SmokeTestHarnessTest.class).info("isolated-smoke-line");
            });
            assertThat(System.getProperty(SmokeTestHarness.LOG_DIR_PROPERTY)).isEqualTo(sentinel);
            SmokeTestHarness.verifyCleanLog(logsDir, "harness-test");
        } finally {
            if (previous == null) {
                System.clearProperty(SmokeTestHarness.LOG_DIR_PROPERTY);
            } else {
                System.setProperty(SmokeTestHarness.LOG_DIR_PROPERTY, previous);
            }
        }
    }

    @Test
    @DisplayName("withIsolatedLogs restores openreunion.logDir and stops logging even when the body throws")
    void withIsolatedLogsRestoresPropertyOnFailure() throws IOException {
        String sentinel = tempDir.resolve("previous-on-fail").toString();
        String previous = System.getProperty(SmokeTestHarness.LOG_DIR_PROPERTY);
        System.setProperty(SmokeTestHarness.LOG_DIR_PROPERTY, sentinel);
        Path logsDir = tempDir.resolve("fail-logs");
        try {
            assertThatThrownBy(() -> SmokeTestHarness.withIsolatedLogs(logsDir, () -> {
                        DesktopLogging.initialise();
                        LoggerFactory.getLogger(SmokeTestHarnessTest.class).info("before-failure");
                        throw new IllegalStateException("boom");
                    }))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("boom");
            assertThat(System.getProperty(SmokeTestHarness.LOG_DIR_PROPERTY)).isEqualTo(sentinel);
            SmokeTestHarness.verifyCleanLog(logsDir, "harness-fail-test");
        } finally {
            if (previous == null) {
                System.clearProperty(SmokeTestHarness.LOG_DIR_PROPERTY);
            } else {
                System.setProperty(SmokeTestHarness.LOG_DIR_PROPERTY, previous);
            }
        }
    }

    @Test
    @DisplayName("verifyCleanLog rejects warnings, errors, and stack traces in desktop-logback format")
    void verifyCleanLogRejectsProblems() throws IOException {
        Path logsDir = tempDir.resolve("warn-logs");
        Files.createDirectories(logsDir);
        Files.writeString(
                logsDir.resolve("open-reunion.log"),
                "2026-12-28 20:00:00,000 [main] INFO  org.openreunion.desktop.DesktopLogging - Desktop diagnostics initialised\n"
                        + "2026-12-28 20:00:01,000 [main] WARN  org.openreunion.desktop.Smoke - unexpected warning\n",
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> SmokeTestHarness.verifyCleanLog(logsDir, "warn-smoke"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("warning, error or stack trace");
    }

    @Test
    @DisplayName("verifyExpectedRecoveryLog matches desktop-logback lines and enforces the exact warning count")
    void verifyExpectedRecoveryLogMatchesExactCount() throws IOException {
        Path logsDir = tempDir.resolve("recovery-logs");
        Files.createDirectories(logsDir);
        Files.writeString(
                logsDir.resolve("open-reunion.log"),
                "2026-12-28 20:00:00,000 [main] INFO  org.openreunion.desktop.DesktopLogging - Desktop diagnostics initialised\n"
                        + "2026-12-28 20:00:01,000 [main] WARN  org.openreunion.desktop.DesktopAudio - Runtime media verification failed for audio.music\n"
                        + "\tat org.openreunion.desktop.DesktopAudio.play(DesktopAudio.java:42)\n",
                StandardCharsets.UTF_8);
        SmokeTestHarness.verifyExpectedRecoveryLog(
                logsDir, "recovery-smoke", "Runtime media verification failed for audio.music", 1);
        assertThatThrownBy(() -> SmokeTestHarness.verifyExpectedRecoveryLog(
                        logsDir, "recovery-smoke", "Runtime media verification failed for audio.music", 2))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Expected exactly 2");
        Files.writeString(
                logsDir.resolve("open-reunion.log"),
                "2026-12-28 20:00:00,000 [main] INFO  org.openreunion.desktop.DesktopLogging - Desktop diagnostics initialised\n"
                        + "2026-12-28 20:00:01,000 [main] ERROR org.openreunion.desktop.DesktopAudio - fatal error\n",
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> SmokeTestHarness.verifyExpectedRecoveryLog(
                        logsDir, "recovery-smoke", "Runtime media verification failed for audio.music", 0))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Unexpected ERROR");
    }
}
