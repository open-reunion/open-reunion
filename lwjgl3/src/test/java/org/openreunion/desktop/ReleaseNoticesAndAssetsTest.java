package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ScalingMode;

class ReleaseNoticesAndAssetsTest {
    @Test
    @DisplayName("Bundled fonts, window icons, release templates, and third-party notices exist without java.awt usage")
    void releaseNoticesIconsFontsAndNoAwtArePresent() throws IOException {
        Path repoRoot = resolveRepoRoot();

        String notices = Files.readString(repoRoot.resolve("NOTICE"), StandardCharsets.UTF_8);
        assertThat(notices)
                .contains(
                        "Opl2Synthesizer.java",
                        "Copyright (C) 2013-2020 Nuke.YKT",
                        "FsrEasuFilter.java",
                        "Copyright (c) 2021 Advanced Micro Devices, Inc. All rights reserved.",
                        "XbrLevel3Filter.java",
                        "Copyright (C) 2011-2015 Hyllian - sergiogdb@gmail.com",
                        "LiberationSans-Regular.ttf",
                        "F12 Settings",
                        "io/src/main/resources/org/openreunion/",
                        "media/",
                        "en-classic.json",
                        "compatibility parameters",
                        "user-supplied",
                        "THIRD-PARTY-NOTICES.txt");

        String thirdParty = Files.readString(repoRoot.resolve("THIRD-PARTY-NOTICES.txt"), StandardCharsets.UTF_8);
        assertThat(thirdParty)
                .contains(
                        "libGDX",
                        "LZMA SDK",
                        "stb_image",
                        "etc1",
                        "META-INF/OPEN-REUNION-MODIFICATIONS.txt",
                        "Jackson",
                        "FastDoubleParser",
                        "jsoniter-scala",
                        "LWJGL",
                        "libffi",
                        "GLFW",
                        "Marcus Geelnard",
                        "OpenAL Soft",
                        "7f9c6de1162b1d4604b9a2f8bcd6c53021566221",
                        "elects to redistribute OpenAL Soft under",
                        "Archontis Politis",
                        "stb",
                        "Sean Barrett",
                        "Logback",
                        "Copyright (C) 1999-2026 QOS.ch",
                        "LGPL-2.1 Section 3",
                        "v_1.6.10",
                        "SLF4J",
                        "JLayer",
                        "1.0.1-gdx-sources.jar",
                        "Tobias Bading",
                        "JOrbis",
                        "0.0.17-sources.jar",
                        "JCraft",
                        "LGPL-2.0-or-later, elected LGPL-2.1",
                        "Liberation Sans",
                        "or substituting -- in part or in whole --",
                        "Temurin",
                        "Open Reunion.app/Contents/runtime/Contents/Home/legal/",
                        "9. Included Third-Party Source Code",
                        "Nuked OPL3 v1.8",
                        "2026-12-12",
                        "2026-12-13",
                        "Advanced Micro Devices, Inc.",
                        "Hyllian - sergiogdb@gmail.com",
                        "Written Offer for Corresponding Source Code")
                .doesNotContain("lwjgl-jemalloc")
                .doesNotContain("or substituting ? in part or in whole ?");

        for (int size : List.of(16, 32, 48, 128, 256)) {
            assertThat(repoRoot.resolve(
                            "lwjgl3/src/main/resources/org/openreunion/desktop/icons/icon-" + size + ".png"))
                    .isRegularFile();
        }
        assertThat(repoRoot.resolve(
                        "lwjgl3/src/main/resources/org/openreunion/desktop/fonts/LiberationSans-Regular.ttf"))
                .isRegularFile();
        assertThat(repoRoot.resolve("lwjgl3/src/main/resources/org/openreunion/desktop/fonts/LiberationSans-OFL.txt"))
                .isRegularFile();
        String oflText = Files.readString(
                repoRoot.resolve("lwjgl3/src/main/resources/org/openreunion/desktop/fonts/LiberationSans-OFL.txt"),
                StandardCharsets.UTF_8);
        assertThat(oflText)
                .contains("or substituting -- in part or in whole --")
                .doesNotContain("substituting ?");

        for (String relTemplate : List.of(
                ".github/actions/setup-java-gradle/action.yml",
                ".github/scripts/ci_scope.py",
                ".github/scripts/release_notes.py",
                ".github/scripts/verify_release_ci.py",
                ".github/workflows/ci.yml",
                ".github/workflows/package.yml",
                ".github/workflows/release.yml",
                "lwjgl3/src/smoke/java/org/openreunion/desktop/ReleaseSmokeProbe.java",
                "lwjgl3/src/release/README.txt",
                "lwjgl3/src/release/launcher/open-reunion",
                "lwjgl3/src/release/launcher/open-reunion.cmd",
                "lwjgl3/src/release/windows/open-reunion.iss",
                "lwjgl3/src/release/macos/Info.plist.template",
                "lwjgl3/src/release/macos/open-reunion-no-jre",
                "lwjgl3/src/release/icons/open-reunion-1024.png",
                "lwjgl3/src/release/icons/open-reunion.ico")) {
            assertThat(repoRoot.resolve(relTemplate)).isRegularFile();
        }

        String iss = Files.readString(
                repoRoot.resolve("lwjgl3/src/release/windows/open-reunion.iss"), StandardCharsets.UTF_8);
        assertThat(iss).contains("[InstallDelete]", "{app}\\app", "{app}\\runtime");

        String plist = Files.readString(
                repoRoot.resolve("lwjgl3/src/release/macos/Info.plist.template"), StandardCharsets.UTF_8);
        assertThat(plist).contains("@SHORT_VERSION@", "@BUNDLE_VERSION@");

        String windowsLauncher = Files.readString(
                repoRoot.resolve("lwjgl3/src/release/launcher/open-reunion.cmd"), StandardCharsets.UTF_8);
        assertThat(windowsLauncher)
                .contains("\r\n")
                .contains("if not defined OPEN_REUNION_CONSOLE goto :console_mode_done")
                .contains("if exist \"%APP_HOME%runtime\\bin\\java.exe\"")
                .contains(":strip_java_home_slash")
                .contains("if \"%JAVA_HOME_CLEAN:~-1%\"==\"/\" goto :do_strip_java_home_slash")
                .contains("for %%D in (\"%JAVA_EXE%\") do set \"JAVAW_EXE=%%~dpDjavaw.exe\"")
                .contains("2^>^&1 \"%%JAVA_EXE%%\" -version")
                .contains("set \"JAVA_VER_STR=%JAVA_VER_STR:\"=%\"")
                .contains("\"%VER_HEAD%\"==\";\"")
                .contains("delims=123456789")
                .contains("delims=0123456789")
                .contains("\"%JAVA_MAJOR:;=%\"==\"%JAVA_MAJOR%\"")
                .contains("\"%JAVA_MAJOR:~0,1%\"==\"0\"")
                .contains("\"%JAVA_MAJOR:~9,1%\"==\"\"")
                .contains("if %JAVA_MAJOR% LSS 25 goto :java_too_old")
                .contains(":java_version_unknown")
                .contains("if not exist \"%JAVA_EXE%\" set \"JAVA_EXE=%JAVAW_EXE%\"")
                .contains("if \"%CONSOLE_MODE%\"==\"1\"")
                .contains("verify >nul")
                .contains("org.openreunion.desktop.DesktopLauncher %*")
                .doesNotContain("if defined OPEN_REUNION_CONSOLE (")
                .doesNotContain("-version 2^>^&1\"")
                .doesNotContain("echo \"%JAVA_MAJOR%\" |")
                .doesNotContain("for %%I in (javaw.exe)");
        assertThat(windowsLauncher.replace("\r\n", "")).doesNotContain("\n").doesNotContain("\r");

        for (String posixScript :
                List.of("lwjgl3/src/release/launcher/open-reunion", "lwjgl3/src/release/macos/open-reunion-no-jre")) {
            String scriptText = Files.readString(repoRoot.resolve(posixScript), StandardCharsets.UTF_8);
            assertThat(scriptText).doesNotContain("\r");
        }

        for (String module : List.of("core", "io", "headless", "lwjgl3")) {
            Path srcMain = repoRoot.resolve(module).resolve("src/main/java");
            try (Stream<Path> walk = Files.walk(srcMain)) {
                List<Path> javaFiles =
                        walk.filter(p -> p.toString().endsWith(".java")).toList();
                for (Path file : javaFiles) {
                    String source = Files.readString(file, StandardCharsets.UTF_8);
                    assertThat(source)
                            .as("Unexpected java.awt dependency in %s", file)
                            .doesNotContain("java.awt");
                }
            }
        }
    }

    // lwjgl-jemalloc is excluded across all configurations so LWJGL resolves the OS standard allocator
    // (StdlibAllocator) directly and no transitive dependency can reintroduce libjemalloc.
    @Test
    @DisplayName("LWJGL excludes jemalloc from the runtime classpath and resolves the standard OS memory allocator")
    void lwjglExcludesJemallocAndUsesStdlibAllocator() {
        assertThat(MemoryUtil.getAllocator().getClass().getSimpleName()).isEqualTo("StdlibAllocator");
        assertThatThrownBy(() -> Class.forName("org.lwjgl.system.jemalloc.JEmalloc"))
                .isInstanceOf(ClassNotFoundException.class);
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

    @Test
    @DisplayName("Release workflow publish-draft job uses git-independent gh api and curl uploads")
    void releaseWorkflowPublishDraftUsesGitIndependentApi() throws IOException {
        Path repoRoot = resolveRepoRoot();
        String releaseWorkflow = readUtf8Lf(repoRoot.resolve(".github/workflows/release.yml"));
        int publishIndex = releaseWorkflow.indexOf("\n  publish-draft:\n");
        assertThat(publishIndex).isGreaterThan(0);
        String publishDraftJob = releaseWorkflow.substring(publishIndex);

        assertThat(releaseWorkflow).doesNotContainPattern("gh\\s+release\\b");
        assertThat(publishDraftJob)
                .contains("contents: write")
                .contains("gh api --paginate --slurp")
                .contains("gh api -X DELETE")
                .contains("gh api -X PATCH")
                .contains("\"repos/${REPO}/releases/${RELEASE_ID}\" --input \"$PAYLOAD_FILE\"")
                .contains("gh api -X POST")
                .contains("\"repos/${REPO}/releases\" --input \"$PAYLOAD_FILE\"")
                .contains("curl --fail-with-body --silent --show-error")
                .contains("-K -")
                .doesNotContain("-H \"Authorization: Bearer ${GH_TOKEN}\"")
                .contains("ENCODED_NAME")
                .contains("UPLOAD_BASE");
    }

    @Test
    @DisplayName(
            "Packaging and release workflows validate concise release notes, capture Temurin 25 metadata, and link pinned THIRD-PARTY-NOTICES.txt")
    void releaseWorkflowCapturesRuntimeMetadataAndCorrespondingSources() throws IOException {
        Path repoRoot = resolveRepoRoot();
        String packageWorkflow = readUtf8Lf(repoRoot.resolve(".github/workflows/package.yml"));
        String releaseWorkflow = readUtf8Lf(repoRoot.resolve(".github/workflows/release.yml"));
        String releaseNotesScript = readUtf8Lf(repoRoot.resolve(".github/scripts/release_notes.py"));

        assertThat(packageWorkflow)
                .contains(
                        "--release-info \"$JDK_RELEASE_FILE\"",
                        "jlink-runtime/release",
                        "runtime-meta-${{ matrix.platform }}",
                        "JAVA_RUNTIME_VERSION",
                        "IMPLEMENTOR",
                        "IMPLEMENTOR_VERSION",
                        "SOURCE",
                        "lwjgl-jemalloc",
                        "META-INF/OPEN-REUNION-MODIFICATIONS.txt",
                        "ReleaseSmokeProbe.java",
                        "THIRD-PARTY-NOTICES.txt");
        int distUploadIndex = packageWorkflow.indexOf("name: dist-${{ matrix.platform }}");
        int metaUploadIndex = packageWorkflow.indexOf("name: runtime-meta-${{ matrix.platform }}");
        assertThat(distUploadIndex).isGreaterThan(0);
        assertThat(metaUploadIndex).isGreaterThan(distUploadIndex);
        assertThat(packageWorkflow.substring(distUploadIndex, metaUploadIndex)).doesNotContain("runtime-meta");

        assertThat(releaseWorkflow)
                .contains(
                        "python3 -B .github/scripts/release_notes.py validate",
                        "--repo \"$REPO\"",
                        "pattern: runtime-meta-*")
                .doesNotContain("--placeholder-runtime-meta");
        int publishIndex = releaseWorkflow.indexOf("\n  publish-draft:\n");
        assertThat(publishIndex).isGreaterThan(0);
        String publishDraftJob = releaseWorkflow.substring(publishIndex);
        assertThat(publishDraftJob)
                .contains(
                        "ref: ${{ needs.validate.outputs.commit_sha }}",
                        "path: repo",
                        "persist-credentials: false",
                        "python3 -B repo/.github/scripts/release_notes.py render",
                        "--repo-root \"repo\"");
        int renderStepIndex = publishDraftJob.indexOf("Render release notes");
        int draftStepIndex = publishDraftJob.indexOf("Create or update GitHub draft release");
        assertThat(renderStepIndex).isGreaterThan(0);
        assertThat(draftStepIndex).isGreaterThan(renderStepIndex);
        assertThat(publishDraftJob.substring(renderStepIndex, draftStepIndex)).doesNotContain("GH_TOKEN");
        int shaStepIndex = releaseWorkflow.indexOf("Verify checksums and assemble SHA256SUMS.txt");
        int notesStepIndex = releaseWorkflow.indexOf("Render release notes");
        assertThat(shaStepIndex).isGreaterThan(0);
        assertThat(notesStepIndex).isGreaterThan(shaStepIndex);
        assertThat(releaseWorkflow.substring(shaStepIndex, notesStepIndex)).doesNotContain("runtime-meta");

        assertThat(releaseNotesScript)
                .as("release_notes.py must iterate all three release platforms")
                .containsPattern(
                        "PLATFORMS(?::[^=]+)?\\s*=\\s*\\([\"']linux-x86_64[\"'],\\s*[\"']windows-x86_64[\"'],\\s*[\"']macos-arm64[\"']\\)")
                .as("release_notes.py must read per-platform runtime-<platform>.json metadata")
                .containsPattern("f[\"']runtime-\\{platform\\}\\.json[\"']")
                .contains(
                        "## What's Changed",
                        "## Source & Licensing",
                        "<details>",
                        "<summary>Bundled Java 25 runtime metadata (Eclipse Temurin 25)</summary>",
                        "GPL-2.0-only")
                .containsPattern("/blob/\\{[^}]+\\}/THIRD-PARTY-NOTICES\\.txt")
                .doesNotContain("https://github.com/nukeykt/Nuked-OPL3")
                .doesNotContain("https://github.com/qos-ch/logback/")
                .doesNotContain("https://github.com/LWJGL/lwjgl3/")
                .doesNotContain("https://github.com/kcat/openal-soft/");
    }

    @Test
    @DisplayName(
            "CI and release workflows enforce deduplicated verification, docs fast path, and tag-only merge-commit gating")
    void ciAndReleaseWorkflowsEnforceDeduplicatedVerificationAndTagGate() throws IOException {
        Path repoRoot = resolveRepoRoot();
        String ciWorkflow = readUtf8Lf(repoRoot.resolve(".github/workflows/ci.yml"));
        String packageWorkflow = readUtf8Lf(repoRoot.resolve(".github/workflows/package.yml"));
        String releaseWorkflow = readUtf8Lf(repoRoot.resolve(".github/workflows/release.yml"));
        String ciScopeScript = readUtf8Lf(repoRoot.resolve(".github/scripts/ci_scope.py"));
        String verifyReleaseCiScript = readUtf8Lf(repoRoot.resolve(".github/scripts/verify_release_ci.py"));

        assertThat(releaseWorkflow)
                .contains(
                        "push:\n    tags:\n      - 'v*'",
                        "actions: read",
                        "python3 -B .github/scripts/verify_release_ci.py",
                        "uses: ./.github/workflows/package.yml",
                        "upload_artifacts: true")
                .doesNotContain("workflow_dispatch")
                .doesNotContain("./gradlew")
                .doesNotContain("gradlew.bat");

        assertThat(ciWorkflow)
                .contains(
                        "pull_request:",
                        "schedule:",
                        "workflow_dispatch:",
                        "name: DCO Sign-off",
                        "name: Build & Check (linux-x86_64)",
                        "name: Test (windows-x86_64)",
                        "name: Test (macos-arm64)",
                        "name: Packaging Dry-Run",
                        "name: Full Build & Check (linux-x86_64)",
                        "name: Docs & Guardrail Check (linux-x86_64)",
                        "name: Full Test (windows-x86_64)",
                        "name: Full Test (macos-arm64)",
                        "python3 -B .github/scripts/ci_scope.py self-test",
                        "python3 -B .github/scripts/verify_release_ci.py self-test",
                        "python3 -B .github/scripts/release_notes.py self-test",
                        "python3 -B .github/scripts/release_notes.py validate-pr",
                        "python3 -B .github/scripts/ci_scope.py classify-ci",
                        "ubuntu-24.04",
                        "windows-2025",
                        "macos-15",
                        "uses: ./.github/actions/setup-java-gradle",
                        "uses: ./.github/workflows/package.yml",
                        "version: \"1.0.0-ci\"",
                        "numeric_version: \"1.0.0\"",
                        "upload_artifacts: false")
                .doesNotContain("\n  push:\n")
                .doesNotContain("!cancelled()");

        long gateAlwaysCount = Pattern.compile("(?m)^    if: always\\(\\) && github\\.event_name == 'pull_request'$")
                .matcher(ciWorkflow)
                .results()
                .count();
        assertThat(gateAlwaysCount)
                .as("All 4 PR Ruleset gate jobs in ci.yml must declare cancellation-safe always() conditions")
                .isEqualTo(4L);

        int docsFastStart = ciWorkflow.indexOf("\n  check-docs-fast:\n");
        int winFullStart = ciWorkflow.indexOf("\n  test-windows-full:\n");
        assertThat(docsFastStart).isGreaterThan(0);
        assertThat(winFullStart).isGreaterThan(docsFastStart);
        assertThat(ciWorkflow.substring(docsFastStart, winFullStart))
                .contains(
                        "spotlessMiscCheck",
                        "org.openreunion.RepositoryGuardrailTest",
                        "org.openreunion.desktop.ReleaseNoticesAndAssetsTest");

        assertThat(ciScopeScript)
                .contains(
                        "--no-renames",
                        "--raw",
                        "-z",
                        "100644",
                        "\".gitattributes\"",
                        "\"LICENSE\"",
                        "\"NOTICE\"",
                        "\"THIRD-PARTY-NOTICES.txt\"",
                        "\".github/workflows/\"",
                        "\".github/actions/\"",
                        "\".github/scripts/\"",
                        "elif event == \"schedule\":",
                        "elif event == \"workflow_dispatch\":",
                        "\"rev-list\", \"--parents\", \"-n\", \"1\"",
                        "\"merge-base\", \"--is-ancestor\"",
                        "^{{tree}}");

        assertThat(verifyReleaseCiScript)
                .contains(
                        "import ci_scope",
                        "ci_scope.verify_up_to_date_merge",
                        "\"DCO Sign-off\"",
                        "\"Build & Check (linux-x86_64)\"",
                        "\"Test (windows-x86_64)\"",
                        "\"Test (macos-arm64)\"",
                        "\"Packaging Dry-Run\"",
                        "\"Full Build & Check (linux-x86_64)\"",
                        "\"Full Test (windows-x86_64)\"",
                        "\"Full Test (macos-arm64)\"",
                        "\"Docs & Guardrail Check (linux-x86_64)\"",
                        "len(matches) == 1",
                        "^{{tree}}");

        assertThat(packageWorkflow)
                .contains(
                        "workflow_call:",
                        "uses: ./.github/actions/setup-java-gradle",
                        "if: inputs.upload_artifacts",
                        ":lwjgl3:stageReleaseApp")
                .doesNotContain("spotlessCheck")
                .doesNotContain("gradlew --no-daemon --stacktrace check")
                .doesNotContain("gradlew --no-daemon --stacktrace test");
    }

    @Test
    @DisplayName("Included third-party source ports preserve required licence headers and avoid trademarked labels")
    void thirdPartySourcePortHeadersAndWordingAreCompliant() throws IOException {
        Path repoRoot = resolveRepoRoot();
        String opl2 = normaliseCommentWhitespace(Files.readString(
                repoRoot.resolve("core/src/main/java/org/openreunion/media/format/adlib/Opl2Synthesizer.java"),
                StandardCharsets.UTF_8));
        assertThat(opl2)
                .contains(
                        "Copyright (C) 2013-2020 Nuke.YKT",
                        "LGPL-2.1 Section 2(b)",
                        "2026-12-12",
                        "2026-12-13",
                        "WITHOUT ANY WARRANTY",
                        "THIRD-PARTY-NOTICES.txt");

        String fsr = Files.readString(
                repoRoot.resolve("lwjgl3/src/main/java/org/openreunion/desktop/scaling/highend/FsrEasuFilter.java"),
                StandardCharsets.UTF_8);
        assertThat(fsr)
                .contains(
                        "Copyright (c) 2021 Advanced Micro Devices, Inc. All rights reserved.",
                        "Permission is hereby granted, free of charge",
                        "THE SOFTWARE IS PROVIDED \"AS IS\"");

        String xbr = Files.readString(
                repoRoot.resolve("lwjgl3/src/main/java/org/openreunion/desktop/scaling/highend/XbrLevel3Filter.java"),
                StandardCharsets.UTF_8);
        assertThat(xbr)
                .contains(
                        "Copyright (C) 2011-2015 Hyllian - sergiogdb@gmail.com",
                        "Permission is hereby granted, free of charge",
                        "THE SOFTWARE IS PROVIDED \"AS IS\"");

        String aperture = Files.readString(
                repoRoot.resolve(
                        "lwjgl3/src/main/java/org/openreunion/desktop/scaling/highend/CrtApertureGrilleFilter.java"),
                StandardCharsets.UTF_8);
        assertThat(aperture).doesNotContainIgnoringCase("Trinitron");
        String enBundle = Files.readString(
                repoRoot.resolve("io/src/main/resources/org/openreunion/i18n/en.json"), StandardCharsets.UTF_8);
        assertThat(enBundle)
                .doesNotContainIgnoringCase("Trinitron")
                .contains("\"scaling.filter.crt-aperture-grille.description\"")
                .contains("aperture-grille RGB stripes");
    }

    @Test
    @DisplayName(
            "Pinned runtime dependency versions in Gradle scripts stay synchronised with THIRD-PARTY-NOTICES.txt and release notes link the pinned notice file")
    void dependencyVersionsStaySynchronisedWithComplianceNotices() throws IOException {
        Path repoRoot = resolveRepoRoot();
        String coreBuild = Files.readString(repoRoot.resolve("core/build.gradle"), StandardCharsets.UTF_8);
        String ioBuild = Files.readString(repoRoot.resolve("io/build.gradle"), StandardCharsets.UTF_8);
        String headlessBuild = Files.readString(repoRoot.resolve("headless/build.gradle"), StandardCharsets.UTF_8);
        String lwjglBuild = Files.readString(repoRoot.resolve("lwjgl3/build.gradle"), StandardCharsets.UTF_8);
        String thirdParty = readUtf8Lf(repoRoot.resolve("THIRD-PARTY-NOTICES.txt"));
        String releaseNotesScript = readUtf8Lf(repoRoot.resolve(".github/scripts/release_notes.py"));

        String jacksonVersion = extractVersion(ioBuild, "tools\\.jackson:jackson-bom:([0-9.]+)");
        String gdxVersion = extractVersion(lwjglBuild, "com\\.badlogicgames\\.gdx:gdx:([0-9.]+)");
        String lwjglVersion = extractVersion(lwjglBuild, "org\\.lwjgl:\\$\\{it\\}:([0-9.]+)");
        String logbackVersion = extractVersion(lwjglBuild, "ch\\.qos\\.logback:logback-classic:([0-9.]+)");
        String slf4jVersion = extractVersion(lwjglBuild, "org\\.slf4j:slf4j-api:([0-9.]+)");

        assertThat(extractVersion(coreBuild, "org\\.slf4j:slf4j-api:([0-9.]+)")).isEqualTo(slf4jVersion);
        assertThat(extractVersion(ioBuild, "org\\.slf4j:slf4j-api:([0-9.]+)")).isEqualTo(slf4jVersion);
        assertThat(extractVersion(headlessBuild, "org\\.slf4j:slf4j-api:([0-9.]+)"))
                .isEqualTo(slf4jVersion);
        assertThat(extractVersion(headlessBuild, "ch\\.qos\\.logback:logback-classic:([0-9.]+)"))
                .isEqualTo(logbackVersion);

        String banner = "================================================================================\n";
        int sec1 = thirdParty.indexOf(banner + "1. libGDX ");
        int sec2 = thirdParty.indexOf(banner + "2. Jackson ");
        int sec3 = thirdParty.indexOf(banner + "3. LWJGL ");
        int sec4 = thirdParty.indexOf(banner + "4. Logback ");
        int sec5 = thirdParty.indexOf(banner + "5. SLF4J ");
        int sec6 = thirdParty.indexOf(banner + "6. JLayer ");
        int secC = thirdParty.indexOf(banner + "SECTION C —");
        assertThat(sec1).as("Section 1 (libGDX) header").isGreaterThan(0);
        assertThat(sec2).as("Section 2 (Jackson) header").isGreaterThan(sec1);
        assertThat(sec3).as("Section 3 (LWJGL) header").isGreaterThan(sec2);
        assertThat(sec4).as("Section 4 (Logback) header").isGreaterThan(sec3);
        assertThat(sec5).as("Section 5 (SLF4J) header").isGreaterThan(sec4);
        assertThat(sec6).as("Section 6 (JLayer) header").isGreaterThan(sec5);
        assertThat(secC).as("Section C header").isGreaterThan(sec6);

        assertThat(thirdParty.substring(sec1, sec2)).contains("gdx-" + gdxVersion + ".jar");
        assertThat(thirdParty.substring(sec2, sec3)).contains("jackson-core-" + jacksonVersion + ".jar");
        assertThat(thirdParty.substring(sec3, sec4))
                .contains("lwjgl-" + lwjglVersion + ".jar", "7f9c6de1162b1d4604b9a2f8bcd6c53021566221");
        assertThat(thirdParty.substring(sec4, sec5))
                .contains("logback-classic-" + logbackVersion + ".jar", "v_" + logbackVersion, "LGPL-2.1 Section 3");
        assertThat(thirdParty.substring(sec5, sec6)).contains("slf4j-api-" + slf4jVersion + ".jar");
        assertThat(thirdParty.substring(sec6, secC))
                .contains("jlayer-1.0.1-gdx.jar", "jorbis-0.0.17.jar", "1.0.1-gdx-sources.jar", "0.0.17-sources.jar");
        assertThat(thirdParty.substring(secC))
                .contains(
                        "Logback " + logbackVersion,
                        "logback/tree/v_" + logbackVersion,
                        "logback-classic-" + logbackVersion + "-sources.jar",
                        "logback-core-" + logbackVersion + "-sources.jar",
                        "LWJGL " + lwjglVersion,
                        "lwjgl3/releases/tag/" + lwjglVersion,
                        "7f9c6de1162b1d4604b9a2f8bcd6c53021566221",
                        "1.0.1-gdx-sources.jar",
                        "0.0.17-sources.jar");
        assertThat(releaseNotesScript)
                .containsPattern("/blob/\\{[^}]+\\}/THIRD-PARTY-NOTICES\\.txt")
                .doesNotContain("logback/tree/v_" + logbackVersion)
                .doesNotContain("logback-classic-" + logbackVersion + "-sources.jar")
                .doesNotContain("logback-core-" + logbackVersion + "-sources.jar")
                .doesNotContain("lwjgl3/releases/tag/" + lwjglVersion)
                .doesNotContain("7f9c6de1162b1d4604b9a2f8bcd6c53021566221");
    }

    @Test
    @DisplayName("Retained application PNG and ICO icons contain only critical PNG chunks with zero metadata")
    void retainedAppIconsContainOnlyCriticalPngChunks() throws IOException {
        Path repoRoot = resolveRepoRoot();
        Set<String> allowedChunks = Set.of("IHDR", "IDAT", "IEND");

        List<Path> pngIcons = new ArrayList<>();
        pngIcons.add(repoRoot.resolve("lwjgl3/src/release/icons/open-reunion-1024.png"));
        for (int size : List.of(16, 32, 48, 128, 256)) {
            pngIcons.add(
                    repoRoot.resolve("lwjgl3/src/main/resources/org/openreunion/desktop/icons/icon-" + size + ".png"));
        }
        for (Path pngIcon : pngIcons) {
            byte[] bytes = Files.readAllBytes(pngIcon);
            assertCleanPng(bytes, pngIcon.getFileName().toString(), allowedChunks);
        }

        Path icoPath = repoRoot.resolve("lwjgl3/src/release/icons/open-reunion.ico");
        byte[] icoBytes = Files.readAllBytes(icoPath);
        ByteBuffer ico = ByteBuffer.wrap(icoBytes).order(ByteOrder.LITTLE_ENDIAN);
        assertThat(icoBytes.length).isGreaterThanOrEqualTo(6);
        assertThat(Short.toUnsignedInt(ico.getShort(0))).isZero();
        assertThat(Short.toUnsignedInt(ico.getShort(2))).isEqualTo(1);
        int entryCount = Short.toUnsignedInt(ico.getShort(4));
        assertThat(entryCount).isGreaterThan(0);
        int headerEnd = 6 + (entryCount * 16);
        assertThat(icoBytes.length).isGreaterThanOrEqualTo(headerEnd);

        int maxEnd = headerEnd;
        for (int i = 0; i < entryCount; i++) {
            int entryPos = 6 + (i * 16);
            int bytesInRes = ico.getInt(entryPos + 8);
            int imageOffset = ico.getInt(entryPos + 12);
            assertThat(imageOffset).isGreaterThanOrEqualTo(headerEnd);
            assertThat(bytesInRes).isGreaterThan(0);
            int imageEnd = imageOffset + bytesInRes;
            assertThat(imageEnd).isLessThanOrEqualTo(icoBytes.length);
            byte[] entryBytes = Arrays.copyOfRange(icoBytes, imageOffset, imageEnd);
            assertCleanPng(entryBytes, "open-reunion.ico[" + i + "]", allowedChunks);
            maxEnd = Math.max(maxEnd, imageEnd);
        }
        assertThat(maxEnd).as("Unexpected trailing bytes in open-reunion.ico").isEqualTo(icoBytes.length);
    }

    private static void assertCleanPng(byte[] bytes, String label, Set<String> allowedChunks) {
        byte[] pngSignature = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        assertThat(bytes.length).as("%s PNG length", label).isGreaterThan(pngSignature.length);
        assertThat(Arrays.copyOf(bytes, pngSignature.length))
                .as("%s PNG signature", label)
                .isEqualTo(pngSignature);

        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        int pos = pngSignature.length;
        int chunkIndex = 0;
        String lastChunkType = "";
        while (pos < bytes.length) {
            assertThat(pos + 12)
                    .as("%s truncated chunk header at %d", label, pos)
                    .isLessThanOrEqualTo(bytes.length);
            int dataLen = buf.getInt(pos);
            assertThat(dataLen).as("%s negative chunk length", label).isGreaterThanOrEqualTo(0);
            String chunkType = new String(bytes, pos + 4, 4, StandardCharsets.US_ASCII);
            assertThat(chunkType)
                    .as("%s unexpected ancillary/metadata PNG chunk '%s'", label, chunkType)
                    .isIn(allowedChunks);
            if (chunkIndex == 0) {
                assertThat(chunkType).as("%s first chunk must be IHDR", label).isEqualTo("IHDR");
            }
            int chunkEnd = pos + 12 + dataLen;
            assertThat(chunkEnd)
                    .as("%s truncated chunk payload for %s", label, chunkType)
                    .isLessThanOrEqualTo(bytes.length);
            if ("IEND".equals(chunkType)) {
                assertThat(dataLen).as("%s IEND length", label).isZero();
            }
            lastChunkType = chunkType;
            pos = chunkEnd;
            chunkIndex++;
        }
        assertThat(lastChunkType).as("%s last chunk must be IEND", label).isEqualTo("IEND");
        assertThat(pos).as("%s trailing bytes after IEND", label).isEqualTo(bytes.length);
    }

    @Test
    @DisplayName("Tracked repository sources, docs, workflows, and build scripts contain no local developer paths")
    void repositoryContainsNoLocalDeveloperPaths() throws IOException {
        Path repoRoot = resolveRepoRoot();
        List<Pattern> forbiddenPatterns = List.of(
                Pattern.compile("(?<![A-Za-z0-9._-])/(?:home|Users)/[A-Za-z0-9._-]+/"),
                Pattern.compile("(?i)(?<![A-Za-z0-9._-])/opt/(?:code|game)/"));
        List<Path> roots = List.of(
                repoRoot.resolve("core/src"),
                repoRoot.resolve("io/src"),
                repoRoot.resolve("headless/src"),
                repoRoot.resolve("lwjgl3/src"),
                repoRoot.resolve("config"),
                repoRoot.resolve("docs"),
                repoRoot.resolve(".github"),
                repoRoot.resolve("gradle"));
        List<Path> candidates = new ArrayList<>();
        for (Path root : roots) {
            try (Stream<Path> walk = Files.walk(root)) {
                candidates.addAll(walk.filter(Files::isRegularFile)
                        .filter(ReleaseNoticesAndAssetsTest::isTextScannable)
                        .toList());
            }
        }
        for (String module : List.of("core", "io", "headless", "lwjgl3")) {
            Path moduleGradle = repoRoot.resolve(module).resolve("build.gradle");
            if (Files.isRegularFile(moduleGradle)) {
                candidates.add(moduleGradle);
            }
        }
        try (Stream<Path> rootFiles = Files.list(repoRoot)) {
            candidates.addAll(rootFiles
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.endsWith(".md")
                                || name.endsWith(".txt")
                                || name.endsWith(".gradle")
                                || name.endsWith(".properties")
                                || name.equals("LICENSE")
                                || name.equals("NOTICE");
                    })
                    .toList());
        }

        for (Path file : candidates) {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            for (Pattern pattern : forbiddenPatterns) {
                Matcher matcher = pattern.matcher(content);
                assertThat(matcher.find())
                        .as(
                                "Unexpected local developer path matching /%s/ in %s",
                                pattern.pattern(), repoRoot.relativize(file))
                        .isFalse();
            }
        }
    }

    @Test
    @DisplayName(
            "Notices, installer scripts, workflows, and public docs reference canonical open-reunion/open-reunion URLs without legacy archive references")
    void canonicalRepositoryUrlsAreUsedAcrossNoticesAndReleaseTemplates() throws IOException {
        Path repoRoot = resolveRepoRoot();
        String canonicalUrl = "https://github.com/open-reunion/open-reunion";

        String thirdParty = readUtf8Lf(repoRoot.resolve("THIRD-PARTY-NOTICES.txt"));
        assertThat(thirdParty).contains(canonicalUrl).contains(canonicalUrl + "/issues");

        String iss = readUtf8Lf(repoRoot.resolve("lwjgl3/src/release/windows/open-reunion.iss"));
        assertThat(iss).contains("AppPublisherURL=" + canonicalUrl).contains("AppSupportURL=" + canonicalUrl);

        List<Path> candidates = new ArrayList<>();
        for (Path root : List.of(
                repoRoot.resolve("docs"), repoRoot.resolve(".github"), repoRoot.resolve("lwjgl3/src/release"))) {
            try (Stream<Path> walk = Files.walk(root)) {
                candidates.addAll(walk.filter(Files::isRegularFile)
                        .filter(ReleaseNoticesAndAssetsTest::isTextScannable)
                        .toList());
            }
        }
        try (Stream<Path> rootFiles = Files.list(repoRoot)) {
            candidates.addAll(rootFiles
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.endsWith(".md") || name.endsWith(".txt") || name.equals("NOTICE");
                    })
                    .toList());
        }

        List<String> legacyRefs = List.of("ekis/open-reunion", "open-reunion-dev-archive");
        for (Path file : candidates) {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            for (String legacy : legacyRefs) {
                assertThat(content)
                        .as("Unexpected legacy repository reference '%s' in %s", legacy, repoRoot.relativize(file))
                        .doesNotContain(legacy);
            }
        }
    }

    @Test
    @DisplayName("Public documentation files exist and all relative Markdown links and section anchors resolve")
    void publicDocumentationLinksAndAnchorsResolve() throws IOException {
        Path repoRoot = resolveRepoRoot();
        List<Path> requiredDocs = List.of(
                repoRoot.resolve("README.md"),
                repoRoot.resolve("CHANGELOG.md"),
                repoRoot.resolve("CONTRIBUTING.md"),
                repoRoot.resolve("docs/departures.md"),
                repoRoot.resolve("docs/features.md"),
                repoRoot.resolve("docs/roadmap.md"),
                repoRoot.resolve("docs/development.md"));
        for (Path doc : requiredDocs) {
            assertThat(doc)
                    .as("Required public doc %s", repoRoot.relativize(doc))
                    .isRegularFile();
        }
        assertThat(repoRoot.resolve("docs/bugfixes.md"))
                .as("Retired docs/bugfixes.md must not exist")
                .doesNotExist();

        Path releasesDir = repoRoot.resolve("docs/releases").normalize();
        List<Path> docsToScan = new ArrayList<>(requiredDocs);
        try (Stream<Path> walk = Files.walk(repoRoot.resolve("docs"))) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".md"))
                    // Historical docs/releases/v*.md snapshots are validated per release by release_notes.py
                    // so renaming docs in later releases cannot break already-published release notes.
                    .filter(p -> !p.normalize().startsWith(releasesDir))
                    .sorted()
                    .filter(p -> !docsToScan.contains(p))
                    .forEach(docsToScan::add);
        }

        Pattern fencedBlock = Pattern.compile("(?:```.*?```|~~~.*?~~~)", Pattern.DOTALL);
        Pattern inlineCode = Pattern.compile("`[^`]*`");
        Pattern markdownLink = Pattern.compile("\\[[^\\]]+]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)");
        Map<Path, Set<String>> anchorCache = new HashMap<>();

        for (Path doc : docsToScan) {
            String raw = readUtf8Lf(doc);
            String stripped =
                    inlineCode.matcher(fencedBlock.matcher(raw).replaceAll("")).replaceAll("");
            Matcher matcher = markdownLink.matcher(stripped);
            while (matcher.find()) {
                String rawTarget = matcher.group(1);
                if (rawTarget.startsWith("http://")
                        || rawTarget.startsWith("https://")
                        || rawTarget.startsWith("mailto:")) {
                    continue;
                }
                int hashIndex = rawTarget.indexOf('#');
                String pathPart = hashIndex >= 0 ? rawTarget.substring(0, hashIndex) : rawTarget;
                String anchorPart = hashIndex >= 0 ? rawTarget.substring(hashIndex + 1) : "";
                Path target = pathPart.isEmpty()
                        ? doc
                        : doc.getParent().resolve(pathPart).normalize();
                assertThat(target)
                        .as("Broken relative link '%s' in %s", rawTarget, repoRoot.relativize(doc))
                        .exists();
                if (!anchorPart.isEmpty() && target.getFileName().toString().endsWith(".md")) {
                    Set<String> anchors =
                            anchorCache.computeIfAbsent(target, ReleaseNoticesAndAssetsTest::extractHeadingAnchors);
                    assertThat(anchors)
                            .as(
                                    "Broken section anchor '#%s' in link '%s' from %s (available: %s)",
                                    anchorPart, rawTarget, repoRoot.relativize(doc), anchors)
                            .contains(anchorPart);
                }
            }
        }
    }

    @Test
    @DisplayName(
            "Public documentation matches shipped CLI flags and GPU scaling modes without internal or reference leakage")
    void publicDocumentationMatchesShippedCliFlagsScalingModesAndLeakageBoundary() throws IOException {
        Path repoRoot = resolveRepoRoot();
        String readme = readUtf8Lf(repoRoot.resolve("README.md"));
        String releaseReadme = readUtf8Lf(repoRoot.resolve("lwjgl3/src/release/README.txt"));
        String features = readUtf8Lf(repoRoot.resolve("docs/features.md"));
        String launcherSource =
                readUtf8Lf(repoRoot.resolve("lwjgl3/src/main/java/org/openreunion/desktop/DesktopLauncher.java"));

        for (ScalingMode mode : ScalingMode.values()) {
            assertThat(features)
                    .as("docs/features.md must list shipped scaling mode '%s'", mode.stableId())
                    .contains("`" + mode.stableId() + "`");
            assertThat(releaseReadme)
                    .as("lwjgl3/src/release/README.txt must list shipped scaling mode '%s'", mode.stableId())
                    .contains(mode.stableId());
        }

        Set<String> documentedFlags =
                Set.of("--media-dir", "--config-dir", "--save-dir", "--scaling", "--ephemeral-preferences");
        Set<String> intentionallyUndocumentedFlags = Set.of("--cutscene-override-dir");
        for (String flag : documentedFlags) {
            assertThat(readme).as("README.md must document CLI flag %s", flag).contains("`" + flag);
            assertThat(releaseReadme)
                    .as("release README.txt must document CLI flag %s", flag)
                    .contains(flag);
            assertThat(launcherSource)
                    .as("DesktopLauncher.java must handle CLI flag %s", flag)
                    .contains("case \"" + flag + "\"");
        }

        Pattern launcherFlagCase = Pattern.compile("case\\s+\"(--[a-z][a-z0-9-]*)\"");
        Matcher launcherMatcher = launcherFlagCase.matcher(launcherSource);
        Set<String> launcherFlags = new HashSet<>();
        while (launcherMatcher.find()) {
            launcherFlags.add(launcherMatcher.group(1));
        }
        assertThat(launcherFlags)
                .as("Every CLI flag handled by DesktopLauncher must be documented or explicitly allowlisted")
                .isNotEmpty()
                .allSatisfy(flag -> assertThat(
                                documentedFlags.contains(flag) || intentionallyUndocumentedFlags.contains(flag))
                        .as("Unaccounted CLI flag '%s' in DesktopLauncher.java", flag)
                        .isTrue());

        Pattern cliFlagPattern = Pattern.compile("(?<![A-Za-z0-9-])(--[a-z][a-z0-9-]*)");
        for (String docText : List.of(readme, releaseReadme)) {
            Matcher flagMatcher = cliFlagPattern.matcher(docText);
            while (flagMatcher.find()) {
                String flag = flagMatcher.group(1);
                assertThat(launcherFlags)
                        .as("Documented CLI flag '%s' must exist in DesktopLauncher.java", flag)
                        .contains(flag);
            }
        }

        TextCatalogue english = TextCatalogueLoader.loadEnglish();
        for (Improvement improvement : Improvement.values()) {
            String displayName = english.get(improvement.displayNameKey());
            assertThat(features)
                    .as("docs/features.md must document Improvement '%s' (%s)", displayName, improvement.stableId())
                    .contains("**" + displayName + "**");
        }

        List<String> forbiddenLeakageTokens = List.of(
                "fixes.h",
                "improvements.h",
                "spwar.c",
                "grwar.c",
                "intel.c",
                "adlib.c",
                "surface.c",
                "routes.c",
                "keyplay.c",
                "autosave.c",
                "protect.c",
                "dseg.h",
                "find_jade",
                "mine_all_systems",
                "meteorite_droids",
                "more_stations",
                "repeat_build",
                "no_building_limit",
                "reunion-j",
                "Stage B",
                "W10D-D1",
                "E08-03",
                "OC-004",
                "Descriptor 29",
                "PLAYABLE_COMPLETE",
                "PLAYABLE_RIGEL_TO_EARTH",
                "DirectoryCutsceneArtworkOverrideSource",
                "storyGrade",
                "FACTION_ELIMINATED",
                "TerminalOutcome",
                "Route.MENTAL_RADAR",
                "Trinitron",
                "32,766");
        List<Path> publicDocs = new ArrayList<>(List.of(
                repoRoot.resolve("README.md"),
                repoRoot.resolve("CHANGELOG.md"),
                repoRoot.resolve("NOTICE"),
                repoRoot.resolve("THIRD-PARTY-NOTICES.txt"),
                repoRoot.resolve("lwjgl3/src/release/README.txt")));
        try (Stream<Path> walk = Files.walk(repoRoot.resolve("docs"))) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".md"))
                    .sorted()
                    .filter(p -> !publicDocs.contains(p))
                    .forEach(publicDocs::add);
        }
        for (Path doc : publicDocs) {
            String content = readUtf8Lf(doc);
            for (String token : forbiddenLeakageTokens) {
                assertThat(content)
                        .as("Forbidden leakage token '%s' in %s", token, repoRoot.relativize(doc))
                        .doesNotContainIgnoringCase(token);
            }
            assertThat(content)
                    .as("Overstated provenance wording in %s", repoRoot.relativize(doc))
                    .doesNotContainIgnoringCase("clean-room")
                    .doesNotContainIgnoringCase("clean room");
        }

        List<Path> extraCleanRoomTargets = new ArrayList<>();
        extraCleanRoomTargets.add(repoRoot.resolve("CONTRIBUTING.md"));
        extraCleanRoomTargets.add(repoRoot.resolve("AGENTS.md"));
        for (String module : List.of("core", "io", "headless", "lwjgl3")) {
            Path srcMain = repoRoot.resolve(module).resolve("src/main/java");
            try (Stream<Path> walk = Files.walk(srcMain)) {
                walk.filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith(".java"))
                        .sorted()
                        .forEach(extraCleanRoomTargets::add);
            }
        }
        for (Path target : extraCleanRoomTargets) {
            String content = readUtf8Lf(target);
            assertThat(content)
                    .as("Overstated provenance wording in %s", repoRoot.relativize(target))
                    .doesNotContainIgnoringCase("clean-room")
                    .doesNotContainIgnoringCase("clean room");
        }
    }

    private static Set<String> extractHeadingAnchors(Path markdownFile) {
        try {
            String raw = readUtf8Lf(markdownFile);
            String withoutFences = Pattern.compile("(?:```.*?```|~~~.*?~~~)", Pattern.DOTALL)
                    .matcher(raw)
                    .replaceAll("");
            Set<String> slugs = new HashSet<>();
            Pattern heading = Pattern.compile("(?m)^#{1,6}\\s+(.+?)\\s*(?:#+\\s*)?$");
            Matcher matcher = heading.matcher(withoutFences);
            while (matcher.find()) {
                String base = matcher.group(1)
                        .replaceAll("`", "")
                        .replaceAll("\\[([^\\]]+)]\\([^)]+\\)", "$1")
                        .toLowerCase(Locale.ROOT)
                        .replaceAll("[^\\p{IsAlphabetic}\\p{IsDigit} _-]", "")
                        .trim()
                        .replace(' ', '-');
                String candidate = base;
                int suffix = 1;
                while (!slugs.add(candidate)) {
                    candidate = base + "-" + suffix;
                    suffix++;
                }
            }
            return slugs;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read markdown headings from " + markdownFile, ex);
        }
    }

    private static String readUtf8Lf(Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String normaliseCommentWhitespace(String source) {
        return source.replaceAll("\\R\\s*\\*\\s*", " ").replaceAll("\\s+", " ");
    }

    private static String extractVersion(String gradleScript, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(gradleScript);
        assertThat(matcher.find())
                .as("Could not find dependency version matching /%s/", regex)
                .isTrue();
        return matcher.group(1);
    }

    private static boolean isTextScannable(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".java")
                || name.endsWith(".gradle")
                || name.endsWith(".md")
                || name.endsWith(".txt")
                || name.endsWith(".yml")
                || name.endsWith(".yaml")
                || name.endsWith(".py")
                || name.endsWith(".sh")
                || name.endsWith(".cmd")
                || name.endsWith(".ps1")
                || name.endsWith(".iss")
                || name.endsWith(".template")
                || name.endsWith(".json")
                || name.endsWith(".xml")
                || name.endsWith(".properties")
                || name.endsWith(".desktop")
                || name.equals("open-reunion")
                || name.equals("open-reunion-no-jre")
                || name.equals("desktop-integration");
    }
}
