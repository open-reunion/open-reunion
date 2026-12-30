package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesktopLoggingTest {
    @TempDir
    Path directory;

    @Test
    @DisplayName("The deployed logging backend writes persistent files and complete causes and suppressed failures")
    void writesActualFileAndFullThrowableWithoutStdout() throws Exception {
        var logs = directory.resolve("logs");
        var error = probe(logs, "normal");
        assertThat(error).contains("Fatal desktop failure", "Caused by:", "Suppressed:");
        var file = Files.readString(logs.resolve("open-reunion.log"));
        assertThat(file).contains("Operational probe ready", "primary operation", "original cause", "cleanup evidence");
        assertThat(file).contains("LoggingProbe.main(", "Caused by:", "Suppressed:");
    }

    @Test
    @DisplayName("An unwritable log location falls back to stderr with full exception evidence and empty stdout")
    void failedInitialisationUsesStderr() throws Exception {
        var obstruction = directory.resolve("file");
        Files.writeString(obstruction, "not a directory");
        var error = probe(obstruction.resolve("logs"), "normal");
        assertThat(error)
                .contains("Persistent logging unavailable", "Operational probe ready", "Caused by:", "Suppressed:");
    }

    @Test
    @DisplayName(
            "File-appender startup failure after directory creation still falls back without Logback status on stdout")
    void blockedActiveFileUsesStderr() throws Exception {
        var logs = directory.resolve("blocked");
        Files.createDirectories(logs.resolve("open-reunion.log"));
        assertThat(probe(logs, "blocked"))
                .contains(
                        "Persistent logging unavailable", "primary operation", "Suppressed:", "FileNotFoundException");
    }

    @Test
    @DisplayName("The production rolling policy creates compressed archives and keeps an active log")
    void configuredFileActuallyRotates() throws Exception {
        var logs = directory.resolve("rotating");
        Files.createDirectories(logs);
        var expired = logs.resolve("open-reunion." + LocalDate.now().minusDays(10) + ".0.log.gz");
        Files.writeString(expired, "expired diagnostic archive");
        probe(logs, "rotate");
        assertThat(expired).doesNotExist();
        try (var files = Files.list(logs)) {
            var paths = files.toList();
            assertThat(paths).anyMatch(path -> path.toString().endsWith(".log.gz"));
            assertThat(paths).contains(logs.resolve("open-reunion.log"));
            assertThat(Files.size(logs.resolve("open-reunion.log"))).isLessThan(3 * 1024 * 1024);
        }
    }

    @Test
    @DisplayName("Quarantined invalid preferences emit a single-line WARN on stderr and full stack trace in log file")
    void quarantinedPreferencesKeepStackTraceOutOfStderrAndInFile() throws Exception {
        var logs = directory.resolve("prefs-logs");
        var config = directory.resolve("prefs-config");
        Files.createDirectories(config);
        var error = probe(logs, "prefs-quarantine", config.toString());
        assertThat(error)
                .contains("Preferences file could not be loaded", "keyBindings", "preferences.json.invalid-")
                .doesNotContain("Caused by:", "UnrecognizedPropertyException", "\tat ");
        var file = Files.readString(logs.resolve("open-reunion.log"));
        assertThat(file)
                .contains(
                        "Preferences file could not be loaded",
                        "preferences.json.invalid-",
                        "Preferences load failure details",
                        "UnrecognizedPropertyException",
                        "Caused by:");
    }

    private String probe(Path logs, String mode, String... extraArgs) throws IOException, InterruptedException {
        var output = directory.resolve(mode + "-stdout.txt");
        var error = directory.resolve(mode + "-stderr.txt");
        var command = new ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-Dopenreunion.logDir=" + logs);
        command.add("-cp");
        command.add(System.getProperty("openreunion.testClasspath"));
        command.add(LoggingProbe.class.getName());
        command.add(mode);
        for (String extra : extraArgs) {
            command.add(extra);
        }
        var process = new ProcessBuilder(command)
                .redirectOutput(output.toFile())
                .redirectError(error.toFile())
                .start();
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).isZero();
        assertThat(Files.readString(output)).isEmpty();
        return Files.readString(error);
    }
}
