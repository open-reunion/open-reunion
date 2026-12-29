package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@EnabledOnOs(OS.WINDOWS)
class WindowsLauncherBatchTest {
    private static final List<String> ISOLATED_ENV_KEYS = List.of(
            "OPEN_REUNION_OPTS", "OPEN_REUNION_CONSOLE", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS");

    private static final String STUB_LAUNCHER_SOURCE = """
            package org.openreunion.desktop;

            import java.nio.charset.StandardCharsets;
            import java.nio.file.Files;
            import java.nio.file.Path;
            import java.nio.file.StandardCopyOption;

            public final class DesktopLauncher {
                private DesktopLauncher() {}

                public static void main(String[] args) throws Exception {
                    if (args.length == 1 && "--invalid-flag".equals(args[0])) {
                        System.err.println("Unknown desktop launcher argument: --invalid-flag");
                        System.exit(2);
                    }
                    if (args.length >= 2 && "--write-marker".equals(args[0])) {
                        Path marker = Path.of(args[1]);
                        Path parent = marker.getParent();
                        if (parent != null) {
                            Files.createDirectories(parent);
                        }
                        Path tmp = marker.resolveSibling(marker.getFileName().toString() + ".tmp");
                        String payload = ProcessHandle.current().pid() + "|" + String.join("|", args);
                        Files.writeString(tmp, payload, StandardCharsets.UTF_8);
                        Files.move(
                                tmp,
                                marker,
                                StandardCopyOption.ATOMIC_MOVE,
                                StandardCopyOption.REPLACE_EXISTING);
                        return;
                    }
                    String stubProp = System.getProperty("openreunion.stubProp");
                    String propSuffix = stubProp == null ? "" : "|prop=" + stubProp;
                    System.out.println("STUB_LAUNCH:" + String.join(",", args) + propSuffix);
                }
            }
            """;

    @TempDir
    static Path sharedStageDir;

    private static Path compiledStubJar;

    @BeforeAll
    static void compileStubJar() throws IOException {
        Path srcDir = Files.createDirectories(sharedStageDir.resolve("src/org/openreunion/desktop"));
        Path classesDir = Files.createDirectories(sharedStageDir.resolve("classes"));
        Path sourceFile = srcDir.resolve("DesktopLauncher.java");
        Files.writeString(sourceFile, STUB_LAUNCHER_SOURCE, StandardCharsets.UTF_8);

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).as("JDK JavaCompiler must be available").isNotNull();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            Iterable<? extends JavaFileObject> units = fileManager.getJavaFileObjects(sourceFile);
            List<String> options = List.of("--release", "25", "-d", classesDir.toString());
            boolean compiled =
                    Boolean.TRUE.equals(compiler.getTask(null, fileManager, diagnostics, options, null, units)
                            .call());
            assertThat(compiled)
                    .as("Stub DesktopLauncher compilation failed: %s", formatDiagnostics(diagnostics))
                    .isTrue();
        }

        Path compiledClass = classesDir.resolve("org/openreunion/desktop/DesktopLauncher.class");
        assertThat(compiledClass).isRegularFile();
        Path stubJar = sharedStageDir.resolve("stub-launcher.jar");
        try (JarOutputStream jarOut = new JarOutputStream(Files.newOutputStream(stubJar))) {
            jarOut.putNextEntry(new JarEntry("org/openreunion/desktop/DesktopLauncher.class"));
            jarOut.write(Files.readAllBytes(compiledClass));
            jarOut.closeEntry();
        }
        compiledStubJar = stubJar;
    }

    @Test
    @DisplayName("Console mode with JAVA_HOME propagates invalid-flag exit code and stderr")
    void consoleModeWithJavaHomePropagatesInvalidFlagExitCodeAndStderr(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));

        LauncherResult result = runLauncher(
                launcher,
                workDir,
                ioDir,
                Map.of("JAVA_HOME", currentJavaHome().toString(), "OPEN_REUNION_CONSOLE", "1"),
                List.of(),
                List.of("--invalid-flag"));

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.stderr()).contains("Unknown desktop launcher argument: --invalid-flag");
    }

    @Test
    @DisplayName("Quoted OPEN_REUNION_CONSOLE=\"1\" activates console mode and propagates exit code 2")
    void quotedConsoleFlagActivatesConsoleModeAndPropagatesExitCode(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));

        LauncherResult result = runLauncher(
                launcher,
                workDir,
                ioDir,
                Map.of("JAVA_HOME", currentJavaHome().toString(), "OPEN_REUNION_CONSOLE", "\"1\""),
                List.of(),
                List.of("--invalid-flag"));

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.stderr()).contains("Unknown desktop launcher argument: --invalid-flag");
    }

    @Test
    @DisplayName("JAVA_HOME with multiple trailing backslashes strips slashes and launches stub")
    void javaHomeWithTrailingBackslashesLaunchesStub(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));

        LauncherResult result = runLauncher(
                launcher,
                workDir,
                ioDir,
                Map.of("JAVA_HOME", currentJavaHome().toString() + "\\\\", "OPEN_REUNION_CONSOLE", "1"),
                List.of(),
                List.of("--hello"));

        assertThat(result.exitCode()).isZero();
        assertThat(result.stdout()).contains("STUB_LAUNCH:--hello");
        assertThat(result.stderr()).isEmpty();
    }

    @Test
    @DisplayName("Forward-slashed JAVA_HOME and OPEN_REUNION_OPTS pass JVM options cleanly")
    void forwardSlashJavaHomeAndOpenReunionOptsLaunchStub(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));
        String forwardSlashJavaHome = currentJavaHome().toString().replace('\\', '/') + "//";

        LauncherResult result = runLauncher(
                launcher,
                workDir,
                ioDir,
                Map.of(
                        "JAVA_HOME", forwardSlashJavaHome,
                        "OPEN_REUNION_OPTS", "-Dopenreunion.stubProp=opts-ok",
                        "OPEN_REUNION_CONSOLE", "1"),
                List.of(),
                List.of("--opts-check"));

        assertThat(result.exitCode()).isZero();
        assertThat(result.stdout()).contains("STUB_LAUNCH:--opts-check|prop=opts-ok");
        assertThat(result.stderr()).isEmpty();
    }

    @Test
    @DisplayName("JAVA_TOOL_OPTIONS and _JAVA_OPTIONS banners do not break Java version detection")
    void jvmOptionBannersDoNotBreakVersionDetection(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));

        LauncherResult result = runLauncher(
                launcher,
                workDir,
                ioDir,
                Map.of(
                        "JAVA_HOME", currentJavaHome().toString(),
                        "JAVA_TOOL_OPTIONS", "-Dopenreunion.stubProp=banner-ok",
                        "_JAVA_OPTIONS", "-Dopenreunion.ignored=1",
                        "OPEN_REUNION_CONSOLE", "1"),
                List.of(),
                List.of("--banner-check"));

        assertThat(result.exitCode()).isZero();
        assertThat(result.stdout()).contains("STUB_LAUNCH:--banner-check|prop=banner-ok");
    }

    @Test
    @DisplayName("Unset JAVA_HOME resolves java.exe from PATH and launches stub")
    void unsetJavaHomeResolvesFromPathAndLaunchesStub(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));
        Path javaBin = currentJavaHome().resolve("bin");

        LauncherResult result = runLauncher(
                launcher,
                workDir,
                ioDir,
                Map.of("PATH", javaBin.toString(), "OPEN_REUNION_CONSOLE", "1"),
                List.of("JAVA_HOME"),
                List.of("--from-path"));

        assertThat(result.exitCode()).isZero();
        assertThat(result.stdout()).contains("STUB_LAUNCH:--from-path");
        assertThat(result.stderr()).isEmpty();
    }

    @Test
    @DisplayName("Invalid JAVA_HOME falls back to valid PATH java.exe and launches stub")
    void invalidJavaHomeFallsBackToValidPathAndLaunchesStub(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));
        Path javaBin = currentJavaHome().resolve("bin");
        Path missingJavaHome = tempDir.resolve("missing-jdk");

        LauncherResult result = runLauncher(
                launcher,
                workDir,
                ioDir,
                Map.of(
                        "JAVA_HOME", missingJavaHome.toString(),
                        "PATH", javaBin.toString(),
                        "OPEN_REUNION_CONSOLE", "1"),
                List.of(),
                List.of("--fallback-ok"));

        assertThat(result.exitCode()).isZero();
        assertThat(result.stdout()).contains("STUB_LAUNCH:--fallback-ok");
        assertThat(result.stderr()).isEmpty();
    }

    @Test
    @DisplayName("Unset JAVA_HOME with empty PATH reports missing Java 25 requirement and exits 1")
    void unsetJavaHomeWithEmptyPathReportsMissingJava(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));
        Path emptyPath = Files.createDirectories(tempDir.resolve("empty-path"));

        LauncherResult result = runLauncher(
                launcher,
                workDir,
                ioDir,
                Map.of("PATH", emptyPath.toString(), "OPEN_REUNION_CONSOLE", "1"),
                List.of("JAVA_HOME"),
                List.of());

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.stderr()).contains("Java 25 or newer is required");
    }

    @Test
    @DisplayName("Single-backslash JAVA_HOME falls back to PATH and fails cleanly when PATH is empty")
    void singleBackslashJavaHomeFallsBackToEmptyPathAndFailsCleanly(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));
        Path emptyPath = Files.createDirectories(tempDir.resolve("empty-path"));

        LauncherResult result = runLauncher(
                launcher,
                workDir,
                ioDir,
                Map.of(
                        "JAVA_HOME", "\\",
                        "PATH", emptyPath.toString(),
                        "OPEN_REUNION_CONSOLE", "1"),
                List.of(),
                List.of());

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.stderr()).contains("Java 25 or newer is required");
    }

    @Test
    @DisplayName("Missing Java in non-console mode executes pause with NUL stdin without hanging")
    void missingJavaInNonConsoleModeExitsCleanlyWithoutHangingOnPause(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));
        Path emptyPath = Files.createDirectories(tempDir.resolve("empty-path"));

        LauncherResult result = runLauncher(
                launcher, workDir, ioDir, Map.of("PATH", emptyPath.toString()), List.of("JAVA_HOME"), List.of());

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.stderr()).contains("Java 25 or newer is required");
    }

    @Test
    @DisplayName("Bundled runtime directory takes precedence when JAVA_HOME is unset and PATH is empty")
    void bundledRuntimeJunctionLaunchesWithoutJavaHomeOrPath(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));
        Path emptyPath = Files.createDirectories(tempDir.resolve("empty-path"));
        Path runtimeJunction = appDir.resolve("runtime");

        createDirectoryJunction(runtimeJunction, currentJavaHome());
        try {
            LauncherResult result = runLauncher(
                    launcher,
                    workDir,
                    ioDir,
                    Map.of("PATH", emptyPath.toString(), "OPEN_REUNION_CONSOLE", "1"),
                    List.of("JAVA_HOME"),
                    List.of("--invalid-flag"));

            assertThat(result.exitCode()).isEqualTo(2);
            assertThat(result.stderr()).contains("Unknown desktop launcher argument: --invalid-flag");
        } finally {
            Files.deleteIfExists(runtimeJunction);
        }
    }

    @Test
    @DisplayName("Unset OPEN_REUNION_CONSOLE launches via start without syntax errors and writes marker")
    void unsetConsoleFlagLaunchesViaStartAndWritesMarker(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));
        Path markerFile = tempDir.resolve("marker dir/unset-marker.txt");

        DetachedResult result = runDetachedLauncher(
                launcher,
                workDir,
                ioDir,
                markerFile,
                Map.of("JAVA_HOME", currentJavaHome().toString()),
                List.of(),
                List.of("--write-marker", markerFile.toString()));

        assertThat(result.launcher().exitCode()).isZero();
        assertThat(result.launcher().stderr()).isEmpty();
        assertThat(result.markerContent()).contains("--write-marker|" + markerFile);
    }

    @Test
    @DisplayName("Shell-metacharacter OPEN_REUNION_CONSOLE launches safely via start and writes marker")
    void shellMetacharacterConsoleFlagLaunchesSafelyAndWritesMarker(@TempDir Path tempDir) throws Exception {
        Path appDir = tempDir.resolve("Open Reunion (test)");
        Path launcher = stageStubLauncherApp(appDir);
        Path workDir = Files.createDirectories(tempDir.resolve("caller work (dir)"));
        Path ioDir = Files.createDirectories(tempDir.resolve("io"));
        Path markerFile = tempDir.resolve("marker dir/meta-marker.txt");

        DetachedResult result = runDetachedLauncher(
                launcher,
                workDir,
                ioDir,
                markerFile,
                Map.of("JAVA_HOME", currentJavaHome().toString(), "OPEN_REUNION_CONSOLE", "foo&bar\"baz)qux"),
                List.of(),
                List.of("--write-marker", markerFile.toString()));

        assertThat(result.launcher().exitCode()).isZero();
        assertThat(result.launcher().stderr()).isEmpty();
        assertThat(result.markerContent()).contains("--write-marker|" + markerFile);
    }

    private static Path currentJavaHome() {
        Path javaHome =
                Path.of(System.getProperty("java.home")).toAbsolutePath().normalize();
        assertThat(javaHome.resolve("bin/java.exe")).isRegularFile();
        return javaHome;
    }

    private static Path stageStubLauncherApp(Path appDir) throws IOException {
        Files.createDirectories(appDir);
        Path libDir = Files.createDirectories(appDir.resolve("lib"));
        Path launcherTarget = appDir.resolve("open-reunion.cmd");
        Path repoRoot = resolveRepoRoot();
        Files.copy(repoRoot.resolve("lwjgl3/src/release/launcher/open-reunion.cmd"), launcherTarget);
        Files.copy(compiledStubJar, libDir.resolve("stub-launcher.jar"));
        return launcherTarget;
    }

    private static void createDirectoryJunction(Path junctionPath, Path targetDir)
            throws IOException, InterruptedException {
        String cmdExe = resolveCmdExe();
        ProcessBuilder pb =
                new ProcessBuilder(cmdExe, "/d", "/c", "mklink", "/J", junctionPath.toString(), targetDir.toString());
        pb.redirectInput(ProcessBuilder.Redirect.from(new File("NUL")));
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output;
        try (InputStream in = process.getInputStream()) {
            output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        boolean finished = process.waitFor(10, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
            throw new AssertionError("Timed out creating directory junction: " + output);
        }
        assertThat(process.exitValue())
                .as("mklink /J failed (%s -> %s): %s", junctionPath, targetDir, output)
                .isZero();
    }

    private static String formatDiagnostics(DiagnosticCollector<JavaFileObject> diagnostics) {
        return diagnostics.getDiagnostics().stream()
                .map(diagnostic -> diagnostic.getLineNumber() + ": " + diagnostic.getMessage(Locale.ROOT))
                .collect(Collectors.joining("; "));
    }

    private static LauncherResult runLauncher(
            Path launcher,
            Path workDir,
            Path ioDir,
            Map<String, String> envOverrides,
            List<String> removeKeys,
            List<String> args)
            throws IOException, InterruptedException {
        Path stdoutFile = ioDir.resolve("stdout.txt");
        Path stderrFile = ioDir.resolve("stderr.txt");
        int exitCode = invokeBatchProcess(launcher, workDir, stdoutFile, stderrFile, envOverrides, removeKeys, args);
        String stdout = Files.readString(stdoutFile, StandardCharsets.UTF_8);
        String stderr = Files.readString(stderrFile, StandardCharsets.UTF_8);
        return new LauncherResult(exitCode, stdout, stderr);
    }

    private static DetachedResult runDetachedLauncher(
            Path launcher,
            Path workDir,
            Path ioDir,
            Path markerFile,
            Map<String, String> envOverrides,
            List<String> removeKeys,
            List<String> args)
            throws IOException, InterruptedException {
        Path stdoutFile = ioDir.resolve("stdout.txt");
        Path stderrFile = ioDir.resolve("stderr.txt");
        int exitCode = invokeBatchProcess(launcher, workDir, stdoutFile, stderrFile, envOverrides, removeKeys, args);
        String markerContent = awaitMarkerAndChildExit(markerFile, exitCode, stdoutFile, stderrFile);
        String stdout = Files.readString(stdoutFile, StandardCharsets.UTF_8);
        String stderr = Files.readString(stderrFile, StandardCharsets.UTF_8);
        return new DetachedResult(new LauncherResult(exitCode, stdout, stderr), markerContent);
    }

    private static int invokeBatchProcess(
            Path launcher,
            Path workDir,
            Path stdoutFile,
            Path stderrFile,
            Map<String, String> envOverrides,
            List<String> removeKeys,
            List<String> args)
            throws IOException, InterruptedException {
        String cmdExe = resolveCmdExe();
        List<String> command = new ArrayList<>(5 + args.size());
        command.add(cmdExe);
        command.add("/d");
        command.add("/c");
        command.add("call");
        command.add(launcher.toString());
        command.addAll(args);

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workDir.toFile());
        pb.redirectInput(ProcessBuilder.Redirect.from(new File("NUL")));
        pb.redirectOutput(stdoutFile.toFile());
        pb.redirectError(stderrFile.toFile());

        Map<String, String> env = pb.environment();
        for (String isolatedKey : ISOLATED_ENV_KEYS) {
            removeIgnoreCase(env, isolatedKey);
        }
        for (String removeKey : removeKeys) {
            removeIgnoreCase(env, removeKey);
        }
        for (Map.Entry<String, String> entry : envOverrides.entrySet()) {
            removeIgnoreCase(env, entry.getKey());
            env.put(entry.getKey(), entry.getValue());
        }

        Process process = pb.start();
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
            throw new AssertionError("Timed out waiting for Windows launcher batch process");
        }
        return process.exitValue();
    }

    private static String resolveCmdExe() {
        String comSpec = System.getenv("COMSPEC");
        if (comSpec == null || comSpec.isBlank()) {
            return "cmd.exe";
        }
        return comSpec;
    }

    private static void removeIgnoreCase(Map<String, String> env, String targetKey) {
        env.keySet().removeIf(existing -> existing.equalsIgnoreCase(targetKey));
    }

    private static String awaitMarkerAndChildExit(Path markerFile, int batchExitCode, Path stdoutFile, Path stderrFile)
            throws IOException, InterruptedException {
        Instant deadline = Instant.now().plusSeconds(15);
        while (!Files.isRegularFile(markerFile)) {
            if (Instant.now().isAfter(deadline)) {
                String stdout = readIfRegularFile(stdoutFile);
                String stderr = readIfRegularFile(stderrFile);
                throw new AssertionError("Timed out waiting for detached marker file at "
                        + markerFile
                        + " (batchExit="
                        + batchExitCode
                        + ", stdout="
                        + stdout
                        + ", stderr="
                        + stderr
                        + ")");
            }
            Thread.sleep(50);
        }
        String content = Files.readString(markerFile, StandardCharsets.UTF_8);
        int separator = content.indexOf('|');
        assertThat(separator)
                .as("Expected pid|args in marker content: %s", content)
                .isGreaterThan(0);
        long pid = Long.parseLong(content.substring(0, separator));
        Optional<ProcessHandle> childHandle = ProcessHandle.of(pid);
        if (childHandle.isPresent()) {
            ProcessHandle handle = childHandle.get();
            try {
                handle.onExit().get(10, TimeUnit.SECONDS);
            } catch (TimeoutException timeout) {
                handle.destroyForcibly();
                try {
                    handle.onExit().get(5, TimeUnit.SECONDS);
                } catch (TimeoutException | ExecutionException _) {
                    // Best-effort wait before temp directory teardown.
                }
                String stdout = readIfRegularFile(stdoutFile);
                String stderr = readIfRegularFile(stderrFile);
                throw new AssertionError(
                        "Timed out waiting for detached child process "
                                + pid
                                + " to exit (stdout="
                                + stdout
                                + ", stderr="
                                + stderr
                                + ")",
                        timeout);
            } catch (ExecutionException execution) {
                throw new AssertionError("Failed waiting for detached child process " + pid, execution);
            }
        }
        return content;
    }

    private static String readIfRegularFile(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            return "";
        }
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    private static Path resolveRepoRoot() {
        Path cwd = Path.of("").toAbsolutePath().normalize();
        if (Files.isRegularFile(cwd.resolve("settings.gradle"))) {
            return cwd;
        }
        Path parent = cwd.getParent();
        if (parent != null && Files.isRegularFile(parent.resolve("settings.gradle"))) {
            return parent;
        }
        throw new IllegalStateException("Cannot resolve repository root from " + cwd);
    }

    private record LauncherResult(int exitCode, String stdout, String stderr) {}

    private record DetachedResult(LauncherResult launcher, String markerContent) {}
}
