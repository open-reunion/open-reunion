package org.openreunion.desktop;

import com.badlogic.gdx.Gdx;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.lwjgl.glfw.GLFW;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;

/**
 * Shared-JVM lifecycle, logging, media-copy, and assertion helpers for JUnit desktop smoke tests in {@code src/smoke}.
 */
final class SmokeTestHarness {
    static final String LOG_DIR_PROPERTY = "openreunion.logDir";
    static final String CAPTURE_DIR_PROPERTY = "openreunion.captureDir";
    private static final String STARTUP_MARKER = " - Desktop diagnostics initialised";
    private static final Pattern CLEAN_LOG_PROBLEM = Pattern.compile(
            "(?m)^(?:[0-9].*\\s(?:WARN|ERROR)\\s+[^\\r\\n]* - |\\h+at |\\h*(?:Caused by:|Suppressed:|\\.\\.\\. \\d+ common frames omitted))");
    private static final Pattern LOG_ENTRY_PREFIX =
            Pattern.compile("^[0-9].*\\s(TRACE|DEBUG|INFO|WARN|ERROR)\\s+[^\\r\\n]* - (.*)$");

    @FunctionalInterface
    interface ThrowingRunnable {
        void run() throws IOException;
    }

    private SmokeTestHarness() {}

    /**
     * Runs {@code body} with {@value #LOG_DIR_PROPERTY} redirected into {@code logsDir}, shutting down Logback and
     * restoring the prior system property value in {@code finally} while preserving suppressed exceptions.
     */
    static void withIsolatedLogs(Path logsDir, ThrowingRunnable body) throws IOException {
        Objects.requireNonNull(logsDir, "logsDir");
        Objects.requireNonNull(body, "body");
        Files.createDirectories(logsDir);
        String previousLogDir = System.getProperty(LOG_DIR_PROPERTY);
        System.setProperty(LOG_DIR_PROPERTY, logsDir.toString());
        Throwable primaryFailure = null;
        try {
            DesktopLogging.reconfigureForCurrentDirectory();
            body.run();
        } catch (IOException | RuntimeException | Error failure) {
            primaryFailure = failure;
            throw failure;
        } finally {
            try {
                DesktopLogging.shutdown();
            } catch (RuntimeException | Error shutdownFailure) {
                if (primaryFailure == null) {
                    throw shutdownFailure;
                }
                if (shutdownFailure != primaryFailure) {
                    primaryFailure.addSuppressed(shutdownFailure);
                }
            } finally {
                if (previousLogDir == null) {
                    System.clearProperty(LOG_DIR_PROPERTY);
                } else {
                    System.setProperty(LOG_DIR_PROPERTY, previousLogDir);
                }
            }
        }
    }

    /** Verifies that {@code open-reunion.log} contains the startup marker and zero warnings, errors, or traces. */
    static void verifyCleanLog(Path logsDir, String smokeName) throws IOException {
        Path log = logsDir.resolve("open-reunion.log");
        SmokeStepRunner.require(Files.isRegularFile(log), "Missing smoke application log: " + log);
        String content = Files.readString(log);
        SmokeStepRunner.require(content.contains(STARTUP_MARKER), "Missing smoke startup entry in " + smokeName);
        SmokeStepRunner.require(
                !CLEAN_LOG_PROBLEM.matcher(content).find(),
                smokeName + " application log contains a warning, error or stack trace");
    }

    /**
     * Verifies that {@code open-reunion.log} contains the startup marker, zero errors or unexpected traces, and the
     * exact count of intentional recovery warnings matching {@code expectedWarnSubstring}.
     */
    static void verifyExpectedRecoveryLog(
            Path logsDir, String smokeName, String expectedWarnSubstring, int expectedWarnCount) throws IOException {
        Objects.requireNonNull(expectedWarnSubstring, "expectedWarnSubstring");
        Path log = logsDir.resolve("open-reunion.log");
        SmokeStepRunner.require(Files.isRegularFile(log), "Missing smoke application log: " + log);
        List<String> lines = Files.readAllLines(log);
        boolean sawStartup = false;
        int matchedWarns = 0;
        boolean inExpectedTrace = false;
        for (String line : lines) {
            Matcher entry = LOG_ENTRY_PREFIX.matcher(line);
            if (entry.matches()) {
                inExpectedTrace = false;
                String level = entry.group(1);
                String message = entry.group(2);
                if ("INFO".equals(level) && message.contains("Desktop diagnostics initialised")) {
                    sawStartup = true;
                }
                if ("ERROR".equals(level)) {
                    throw new AssertionError("Unexpected ERROR in " + smokeName + " log: " + line);
                }
                if ("WARN".equals(level)) {
                    SmokeStepRunner.require(
                            message.contains(expectedWarnSubstring),
                            "Unexpected WARN in " + smokeName + " log: " + line);
                    matchedWarns++;
                    inExpectedTrace = true;
                }
                continue;
            }
            if (!inExpectedTrace
                    && (line.startsWith("\tat ")
                            || line.startsWith("Caused by:")
                            || line.startsWith("Suppressed:")
                            || line.startsWith("\t... "))) {
                throw new AssertionError("Unexpected exception trace in " + smokeName + " log: " + line);
            }
        }
        SmokeStepRunner.require(sawStartup, "Missing smoke startup entry in " + smokeName + " log");
        SmokeStepRunner.require(
                matchedWarns == expectedWarnCount,
                "Expected exactly "
                        + expectedWarnCount
                        + " intentional recovery WARN entries in "
                        + smokeName
                        + ", got "
                        + matchedWarns);
    }

    /** Copies all verified members of {@code source} under the default recipe into {@code destination}. */
    static Path copyAdmittedMedia(Path source, Path destination) throws IOException {
        MediaRecipe recipe = MediaManifestLoader.loadDefault();
        MediaAdmissionResult result = MediaAdmission.admit(source, recipe);
        if (!(result instanceof MediaAdmissionResult.Admitted(AdmittedMediaSet binding))) {
            throw new IOException("Expected admitted playable-complete directory at " + source);
        }
        for (var member : binding.membersByCanonicalPath().values()) {
            Path copy = destination.resolve(member.canonicalRelativePath());
            Files.createDirectories(copy.getParent());
            Files.write(copy, MediaAdmission.readVerifiedBytes(binding, member));
        }
        return destination;
    }

    /** Returns an optional per-smoke capture directory beneath {@value #CAPTURE_DIR_PROPERTY}. */
    static Path captureSubdir(String name) {
        Path root = SmokeStepRunner.readPathProperty(CAPTURE_DIR_PROPERTY);
        return root != null ? root.resolve(name) : null;
    }

    /** Verifies presenter disposal, cleared cache key, exact GPU upload/disposal parity, and zero post-blit calls. */
    static void verifyPresenterClosed(DesktopApplication app, String smokeName) {
        OriginalCanvasPresenter presenter = app.presenter();
        SmokeStepRunner.require(presenter.isDisposed(), smokeName + " presenter not disposed after exit");
        SmokeStepRunner.require(presenter.cachedKey().isEmpty(), smokeName + " retained cachedKey after disposal");
        SmokeStepRunner.require(presenter.uploads() >= 1L, smokeName + " expected >= 1 GPU texture upload");
        SmokeStepRunner.require(presenter.disposals() == presenter.uploads(), smokeName + " GPU texture leak detected");
        SmokeStepRunner.require(presenter.postBlitBatchCalls() == 0L, smokeName + " expected 0 post-blit calls");
    }

    /** Clears global libGDX and GLFW callback state after a desktop window closes between shared-JVM smoke tests. */
    static void resetStaticGdxState() {
        // libGDX 1.14.2's Lwjgl3Application.cleanup() frees its GLFWErrorCallback without clearing GLFW's native
        // pointer; reset via the raw JNI entrypoint so LWJGL does not look up the freed callback on the next launch.
        GLFW.nglfwSetErrorCallback(0L);
        Gdx.app = null;
        Gdx.graphics = null;
        Gdx.audio = null;
        Gdx.input = null;
        Gdx.files = null;
        Gdx.net = null;
        Gdx.gl = null;
        Gdx.gl20 = null;
        Gdx.gl30 = null;
        Gdx.gl31 = null;
        Gdx.gl32 = null;
    }
}
