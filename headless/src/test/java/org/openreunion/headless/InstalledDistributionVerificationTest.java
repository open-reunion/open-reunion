package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.testing.OriginalMediaTestPaths;

/**
 * Verifies module logging dependency boundaries, packaged artefact cleanliness, and headless CLI JSONL stdout/stderr
 * isolation without disclosing user-specific filesystem paths.
 */
class InstalledDistributionVerificationTest {

    private static final List<String> FORBIDDEN_MEDIA_EXTENSIONS =
            List.of(".pic", ".ani", ".mod", ".spd", ".smp", ".map", ".vec");

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Core and IO modules declare only SLF4J API without Logback dependencies and module jars exclude proprietary media")
    void coreAndIoExcludeLogbackAndModuleArchivesExcludeProprietaryMedia() throws IOException {
        Path repoRoot = resolveRepoRoot();
        String coreBuild = Files.readString(repoRoot.resolve("core/build.gradle"));
        String ioBuild = Files.readString(repoRoot.resolve("io/build.gradle"));
        assertThat(coreBuild).contains("org.slf4j:slf4j-api").doesNotContain("logback");
        assertThat(ioBuild).contains("org.slf4j:slf4j-api").doesNotContain("logback");

        for (String module : List.of("core", "io")) {
            Path libsDir = repoRoot.resolve(module).resolve("build/libs");
            assertThat(libsDir)
                    .as("Expected built archive directory for %s", module)
                    .isDirectory();
            List<Path> jars;
            try (Stream<Path> listed = Files.list(libsDir)) {
                jars = listed.filter(p -> p.toString().endsWith(".jar")).toList();
            }
            assertThat(jars).as("Expected built jar(s) in %s", libsDir).isNotEmpty();
            for (Path jar : jars) {
                boolean isTestFixturesJar = jar.getFileName().toString().endsWith("-test-fixtures.jar");
                inspectJarHygiene(jar, true, !isTestFixturesJar);
            }
            Path resourcesDir = repoRoot.resolve(module).resolve("build/resources/main");
            if (Files.isDirectory(resourcesDir)) {
                assertNoProprietaryMediaInTree(resourcesDir);
            }
        }
        for (String outerModule : List.of("headless", "lwjgl3")) {
            Path srcResources = repoRoot.resolve(outerModule).resolve("src/main/resources");
            if (Files.isDirectory(srcResources)) {
                assertNoProprietaryMediaInTree(srcResources);
            }
            Path buildResources = repoRoot.resolve(outerModule).resolve("build/resources/main");
            if (Files.isDirectory(buildResources)) {
                assertNoProprietaryMediaInTree(buildResources);
            }
            Path outerLibsDir = repoRoot.resolve(outerModule).resolve("build/libs");
            if (Files.isDirectory(outerLibsDir)) {
                try (Stream<Path> listed = Files.list(outerLibsDir)) {
                    for (Path jar :
                            listed.filter(p -> p.toString().endsWith(".jar")).toList()) {
                        boolean isTestFixturesJar = jar.getFileName().toString().endsWith("-test-fixtures.jar");
                        inspectJarHygiene(jar, false, !isTestFixturesJar);
                        if (outerModule.equals("headless") && !isTestFixturesJar) {
                            assertNoHeadlessTestFixturesInProductionJar(jar);
                        }
                    }
                }
            }
        }
    }

    @Test
    @DisplayName(
            "Headless CLI subprocess emits strict compact JSONL with playable-complete recipe, zero stderr bytes, zero user-path disclosure, and exit code 0")
    void headlessCliSubprocessEmitsCleanJsonlWithZeroStderrAndNoUserPathDisclosure() throws Exception {
        Path missingMedia = tempDir.resolve("absent-media-dir");
        Path configDir = tempDir.resolve("config");
        Path saveDir = tempDir.resolve("saves");
        Path script = tempDir.resolve("commands.jsonl");
        Files.writeString(script, """
                {"command":"inspect"}
                {"command":"requestExit"}
                """, StandardCharsets.UTF_8);

        ProcessResult bootstrapRun = runHeadlessSubprocess(List.of(
                "--media-dir",
                missingMedia.toString(),
                "--config-dir",
                configDir.toString(),
                "--save-dir",
                saveDir.toString(),
                "--script",
                script.toString()));

        assertThat(bootstrapRun.exitCode()).isZero();
        assertThat(bootstrapRun.stderr()).isEmpty();
        assertNoUserSpecificDisclosure(bootstrapRun.stdout());

        List<ParsedJsonObject> lines = parseJsonLines(bootstrapRun.stdout());
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0).requireObject("mediaState").requireString("expectedRecipeId"))
                .isEqualTo(MediaManifestLoader.loadDefault().recipeId());
        assertThat(lines.get(1).requireString("activeScreen")).isEqualTo("EXITED");

        Optional<Path> realMediaDir = OriginalMediaTestPaths.existingFloppyDir();
        if (realMediaDir.isPresent()) {
            Path mediaScript = tempDir.resolve("media-commands.jsonl");
            Files.writeString(mediaScript, """
                    {"command":"inspect"}
                    {"command":"openNewGameSetup"}
                    {"command":"advanceFromNewGameSetup"}
                    {"command":"selectHero","hero":"hero-1"}
                    {"command":"requestExit"}
                    """, StandardCharsets.UTF_8);

            ProcessResult realMediaRun = runHeadlessSubprocess(List.of(
                    "--ephemeral-preferences",
                    "--media-dir",
                    realMediaDir.get().toString(),
                    "--save-dir",
                    tempDir.resolve("real-saves").toString(),
                    "--script",
                    mediaScript.toString()));

            assertThat(realMediaRun.exitCode()).isZero();
            assertThat(realMediaRun.stderr()).isEmpty();
            assertNoUserSpecificDisclosure(realMediaRun.stdout());

            List<ParsedJsonObject> mediaLines = parseJsonLines(realMediaRun.stdout());
            assertThat(mediaLines).hasSize(5);
            assertThat(mediaLines.get(0).requireString("activeScreen")).isEqualTo("ENTRY_MENU");
            assertThat(mediaLines.get(0).requireObject("mediaState").requireString("recipeId"))
                    .isEqualTo(MediaManifestLoader.loadDefault().recipeId());
            ParsedJsonObject heroEco =
                    mediaLines.get(3).requireObject("campaign").requireObject("economy");
            assertThat(heroEco.requireString("terminalOutcome")).isEqualTo("none");
            assertThat(heroEco.has("terminalCause")).isFalse();
            assertThat(mediaLines.get(4).requireString("activeScreen")).isEqualTo("EXITED");
        }
    }

    private static void assertNoHeadlessTestFixturesInProductionJar(Path jar) throws IOException {
        try (var jis = new JarInputStream(Files.newInputStream(jar))) {
            JarEntry entry;
            while ((entry = jis.getNextJarEntry()) != null) {
                String name = entry.getName();
                assertThat(name)
                        .as("Test-fixture class %s must not be packaged in production jar %s", name, jar)
                        .doesNotStartWith("org/openreunion/headless/playthrough/")
                        .doesNotContain("Policy")
                        .doesNotContain("Landmark")
                        .doesNotContain("DefenceSupport");
            }
        }
    }

    private static void inspectJarHygiene(Path jar, boolean forbidLogback, boolean forbidTestFixtures)
            throws IOException {
        try (var jis = new JarInputStream(Files.newInputStream(jar))) {
            JarEntry entry;
            while ((entry = jis.getNextJarEntry()) != null) {
                String name = entry.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (forbidLogback) {
                    assertThat(lower)
                            .as("Forbidden Logback entry %s in %s", name, jar)
                            .doesNotContain("logback");
                }
                if (forbidTestFixtures) {
                    assertThat(name)
                            .as("Test-fixture class %s must not be packaged in production jar %s", name, jar)
                            .doesNotStartWith("org/openreunion/testing/")
                            .doesNotContain("TestFixtures");
                }
                for (String ext : FORBIDDEN_MEDIA_EXTENSIONS) {
                    assertThat(lower)
                            .as("Forbidden proprietary media %s in %s", name, jar)
                            .doesNotEndWith(ext);
                }
            }
        }
    }

    private static void assertNoProprietaryMediaInTree(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                String lower = file.getFileName().toString().toLowerCase(Locale.ROOT);
                assertThat(lower).isNotEqualTo("icon.all").isNotEqualTo("init");
                for (String ext : FORBIDDEN_MEDIA_EXTENSIONS) {
                    assertThat(lower).doesNotEndWith(ext);
                }
            }
        }
    }

    private static void assertNoUserSpecificDisclosure(String output) {
        String userName = System.getProperty("user.name");
        String userHome = System.getProperty("user.home");
        if (userName != null && !userName.isBlank()) {
            assertThat(output).doesNotContain(userName);
        }
        if (userHome != null && !userHome.isBlank()) {
            assertThat(output).doesNotContain(userHome);
        }
    }

    private static List<ParsedJsonObject> parseJsonLines(String stdout) {
        var out = new ArrayList<ParsedJsonObject>();
        for (String line : stdout.split("\\R")) {
            if (!line.isEmpty()) {
                out.add(StrictJson.parseObject(line));
            }
        }
        return out;
    }

    private static ProcessResult runHeadlessSubprocess(List<String> args) throws Exception {
        var command = new ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-cp");
        String cp = System.getProperty("openreunion.headlessRuntimeClasspath");
        if (cp == null || cp.isBlank()) {
            cp = System.getProperty("java.class.path");
        }
        command.add(cp);
        command.add("org.openreunion.headless.HeadlessCommandRunner");
        command.addAll(args);

        var pb = new ProcessBuilder(command);
        Process proc = pb.start();
        byte[] stdoutBytes = proc.getInputStream().readAllBytes();
        byte[] stderrBytes = proc.getErrorStream().readAllBytes();
        boolean finished = proc.waitFor(30, TimeUnit.SECONDS);
        assertThat(finished).isTrue();
        return new ProcessResult(
                proc.exitValue(),
                new String(stdoutBytes, StandardCharsets.UTF_8),
                new String(stderrBytes, StandardCharsets.UTF_8));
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

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
