package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.LoggerContext;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.diagnostics.BuildVersion;
import org.slf4j.LoggerFactory;

class DesktopLoggingLifecycleTest {
    private static final String LOG_DIR_PROPERTY = "openreunion.logDir";

    @TempDir
    Path tempDir;

    private String previousLogDir;

    @BeforeEach
    void captureLogDirProperty() {
        previousLogDir = System.getProperty(LOG_DIR_PROPERTY);
    }

    @AfterEach
    void restoreLoggingContext() {
        if (previousLogDir == null) {
            System.clearProperty(LOG_DIR_PROPERTY);
        } else {
            System.setProperty(LOG_DIR_PROPERTY, previousLogDir);
        }
        if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
            context.reset();
            context.start();
            DesktopLogging.configure(context);
        }
    }

    @Test
    @DisplayName("DesktopLogging.shutdown stops the LoggerContext and initialise restarts it into the current log dir")
    void initialiseRestartsStoppedContext() throws IOException {
        Path firstDir = tempDir.resolve("first");
        System.setProperty(LOG_DIR_PROPERTY, firstDir.toString());
        DesktopLogging.reconfigureForCurrentDirectory();
        LoggerFactory.getLogger(DesktopLoggingLifecycleTest.class).info("first-session-event");
        DesktopLogging.shutdown();

        var context = (LoggerContext) LoggerFactory.getILoggerFactory();
        assertThat(context.isStarted()).isFalse();

        Path secondDir = tempDir.resolve("second");
        System.setProperty(LOG_DIR_PROPERTY, secondDir.toString());
        DesktopLogging.initialise();

        assertThat(context.isStarted()).isTrue();
        LoggerFactory.getLogger(DesktopLoggingLifecycleTest.class).info("second-session-event");
        DesktopLogging.shutdown();
        assertThat(context.isStarted()).isFalse();

        String firstLog = Files.readString(firstDir.resolve("open-reunion.log"), StandardCharsets.UTF_8);
        String secondLog = Files.readString(secondDir.resolve("open-reunion.log"), StandardCharsets.UTF_8);
        assertThat(firstLog).contains("first-session-event").doesNotContain("second-session-event");
        assertThat(secondLog)
                .contains(
                        "Desktop diagnostics initialised (version " + BuildVersion.current() + ")",
                        "second-session-event");
        assertThat(secondLog).doesNotContain("first-session-event");
    }

    @Test
    @DisplayName("reconfigureForCurrentDirectory switches active file output cleanly between temp directories")
    void reconfigureSwitchesLogDirectoryWithoutCrossTalk() throws IOException {
        Path dirA = tempDir.resolve("dir-a");
        Path dirB = tempDir.resolve("dir-b");

        System.setProperty(LOG_DIR_PROPERTY, dirA.toString());
        DesktopLogging.reconfigureForCurrentDirectory();
        LoggerFactory.getLogger(DesktopLoggingLifecycleTest.class).info("marker-alpha");

        System.setProperty(LOG_DIR_PROPERTY, dirB.toString());
        DesktopLogging.reconfigureForCurrentDirectory();
        LoggerFactory.getLogger(DesktopLoggingLifecycleTest.class).info("marker-beta");
        DesktopLogging.shutdown();

        assertThat(Files.readString(dirA.resolve("open-reunion.log"), StandardCharsets.UTF_8))
                .contains("marker-alpha")
                .doesNotContain("marker-beta");
        assertThat(Files.readString(dirB.resolve("open-reunion.log"), StandardCharsets.UTF_8))
                .contains("marker-beta")
                .doesNotContain("marker-alpha");
    }

    @Test
    @DisplayName(
            "reconfigureForCurrentDirectory falls back to stderr for an unwritable log dir and recovers afterwards")
    void reconfigureFallsBackAndRecovers() throws IOException {
        Path obstruction = tempDir.resolve("blocker-file");
        Files.writeString(obstruction, "not a directory", StandardCharsets.UTF_8);
        Path unwritableDir = obstruction.resolve("logs");
        Path recoveredDir = tempDir.resolve("recovered");

        PrintStream originalErr = System.err;
        var capturedErr = new ByteArrayOutputStream();
        try {
            System.setErr(new PrintStream(capturedErr, true, StandardCharsets.UTF_8));
            System.setProperty(LOG_DIR_PROPERTY, unwritableDir.toString());
            DesktopLogging.reconfigureForCurrentDirectory();
        } finally {
            System.setErr(originalErr);
        }

        assertThat(capturedErr.toString(StandardCharsets.UTF_8)).contains("Persistent logging unavailable");

        System.setProperty(LOG_DIR_PROPERTY, recoveredDir.toString());
        DesktopLogging.reconfigureForCurrentDirectory();
        LoggerFactory.getLogger(DesktopLoggingLifecycleTest.class).info("recovered-event");
        DesktopLogging.shutdown();

        assertThat(Files.readString(recoveredDir.resolve("open-reunion.log"), StandardCharsets.UTF_8))
                .contains("recovered-event");
    }
}
