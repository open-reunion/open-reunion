package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.GameCommand;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Whole-directory public-observation static audit, seed determinism, and step-budget exhaustion verification for Earth
 * liberation, separated from {@link LiberationPlaythroughTest} and {@link LiberationCohortPlaythroughTest} so Gradle
 * runs these controls in their own test fork without contending for memory or workers with the full natural campaign
 * suite.
 */
class LiberationControlsPlaythroughTest {
    private static final String PLAYTHROUGH_PREFIX = "org/openreunion/headless/playthrough/";
    private static final int MIN_AUDITED_FILES = 40;
    private static final Pattern IMPORT_STATEMENT =
            Pattern.compile("\\bimport\\s+(static\\s+|module\\s+)?([A-Za-z0-9_$.*]+)\\s*;");
    private static final Pattern PACKAGE_STATEMENT = Pattern.compile("\\bpackage\\s+[A-Za-z0-9_$.]+\\s*;");
    private static final Pattern UNICODE_ESCAPE = Pattern.compile("\\\\u+[0-9a-fA-F]{4}");
    private static final Pattern WHITESPACE_AROUND_DOT = Pattern.compile("\\s*\\.\\s*");
    private static final Pattern FOR_TESTING_TOKEN = Pattern.compile("\\b[A-Za-z0-9_]+ForTesting\\b");
    private static final Pattern INLINE_OPEN_REUNION_FQN =
            Pattern.compile("\\borg\\.openreunion(?:\\.[a-z][a-z0-9_]*)+\\.[A-Z][A-Za-z0-9_]*\\b");
    private static final Pattern POLICY_HEADLESS_TYPE =
            Pattern.compile("^org\\.openreunion\\.headless\\.[A-Z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)*$");
    private static final List<String> UNIVERSAL_FORBIDDEN_SUBSTRINGS = List.of(
            "campaignDiagnostics",
            "CampaignDiagnostics",
            "java.lang.reflect",
            "java.lang.invoke",
            "java.lang.instrument",
            "getDeclaredField",
            "getDeclaredMethod",
            "getDeclaredConstructor",
            "getMethod",
            "getMethods",
            "getField",
            "getFields",
            "setAccessible",
            "privateLookupIn",
            "MethodHandles",
            "VarHandle",
            "Class.forName",
            "forPositionedNoticeTesting");
    private static final List<String> POLICY_FORBIDDEN_FACTORIES =
            List.of("forSyntheticTesting", "forRandomTesting", "forMediaTesting");

    @Test
    @DisplayName(
            "Every Java source file under headless/src/testFixtures/java obeys whole-directory public-observation isolation")
    void allTestFixturesUseOnlyPublicObservations() throws IOException {
        Path root = Path.of("src/testFixtures/java");
        assertThat(root).isDirectory();
        List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(root)) {
            javaFiles = walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .sorted(Comparator.naturalOrder())
                    .toList();
        }
        assertThat(javaFiles)
                .as("Whole-directory audit must cover every source file under %s", root)
                .hasSizeGreaterThanOrEqualTo(MIN_AUDITED_FILES);

        var violations = new ArrayList<String>();
        for (Path file : javaFiles) {
            String rel = root.relativize(file).toString().replace('\\', '/');
            boolean isHarness = rel.startsWith(PLAYTHROUGH_PREFIX);
            String source = Files.readString(file);
            violations.addAll(auditSource(rel, source, isHarness));
        }
        assertThat(violations)
                .as("Public-observation audit violations across %d testFixtures files", javaFiles.size())
                .isEmpty();
    }

    @Test
    @DisplayName(
            "Static public-observation audit catches diagnostics, reflection, ForTesting, wildcards, inline FQNs, and disallowed package imports without flagging comments")
    void staticAuditSelfTestsCatchAllBypassVectors() {
        assertThat(auditSource("org/openreunion/headless/SamplePolicy.java", """
                        package org.openreunion.headless;
                        import java.util.List;
                        // Mentions campaignDiagnostics, java.lang.reflect, and fooForTesting in a comment only.
                        /* Multi-line comment: org.openreunion.colonies.ColonyState getDeclaredField */
                        final class SamplePolicy {
                            String note() { return "clean"; }
                        }
                        """, false))
                .isEmpty();

        assertThat(auditSource("org/openreunion/headless/BadInlineDiag.java", """
                        package org.openreunion.headless;
                        final class BadInlineDiag {
                            Object leak(Object x) {
                                return org.openreunion.session.projection.CampaignDiagnostics.class;
                            }
                        }
                        """, false))
                .anySatisfy(v -> assertThat(v).contains("CampaignDiagnostics"))
                .anySatisfy(v -> assertThat(v).contains("inline FQN"));

        assertThat(auditSource("org/openreunion/headless/BadReflect.java", """
                        package org.openreunion.headless;
                        import java.lang.reflect.Field;
                        final class BadReflect {
                            void hack(Class<?> c) throws Exception {
                                Field f = c.getDeclaredField("x");
                                f.setAccessible(true);
                            }
                        }
                        """, true))
                .anySatisfy(v -> assertThat(v).contains("java.lang.reflect"))
                .anySatisfy(v -> assertThat(v).contains("getDeclaredField"))
                .anySatisfy(v -> assertThat(v).contains("setAccessible"));

        assertThat(auditSource("org/openreunion/headless/BadForTesting.java", """
                        package org.openreunion.headless;
                        final class BadForTesting {
                            void run() { helperForTesting(); }
                            void helperForTesting() {}
                        }
                        """, true))
                .anySatisfy(v -> assertThat(v).contains("helperForTesting"));

        assertThat(auditSource("org/openreunion/headless/BadWildcard.java", """
                        package org.openreunion.headless;
                        import java.util.*;
                        final class BadWildcard {}
                        """, false))
                .anySatisfy(v -> assertThat(v).contains("wildcard import"));

        assertThat(auditSource("org/openreunion/headless/BadPolicyImport.java", """
                        package org.openreunion.headless;
                        import org.openreunion.headless.playthrough.SessionInvariantObserver;
                        import org.openreunion.session.PlaySession;
                        final class BadPolicyImport {
                            void start(PlaySession s) {
                                s.campaignDiagnostics();
                                PlaySession.forSyntheticTesting();
                            }
                        }
                        """, false))
                .anySatisfy(
                        v -> assertThat(v).contains("org.openreunion.headless.playthrough.SessionInvariantObserver"))
                .anySatisfy(v -> assertThat(v).contains("campaignDiagnostics"))
                .anySatisfy(v -> assertThat(v).contains("forSyntheticTesting"));

        assertThat(auditSource("org/openreunion/headless/playthrough/BadHarnessInternals.java", """
                        package org.openreunion.headless.playthrough;
                        import org.openreunion.colonies.ColonyState;
                        import org.openreunion.forces.Forces;
                        final class BadHarnessInternals {}
                        """, true))
                .anySatisfy(v -> assertThat(v).contains("org.openreunion.colonies.ColonyState"))
                .anySatisfy(v -> assertThat(v).contains("org.openreunion.forces.Forces"));

        // JLS §3.3 Unicode escapes bypass naive substring checks.
        assertThat(auditSource(
                        "org/openreunion/headless/BadUnicode.java",
                        "package org.openreunion.headless;\n"
                                + "final class BadUnicode { Object f(Object s) { return s.toString(); }\n"
                                + "void g() { campaign\\u0044iagnostics(); helperFor\\u0054esting(); } }\n",
                        false))
                .anySatisfy(v -> assertThat(v).contains("unicode escape"))
                .anySatisfy(v -> assertThat(v).contains("campaignDiagnostics"))
                .anySatisfy(v -> assertThat(v).contains("helperForTesting"));

        // Public reflection / java.lang.invoke bypasses blanket java.* allowlists.
        assertThat(auditSource("org/openreunion/headless/playthrough/BadPublicReflect.java", """
                        package org.openreunion.headless.playthrough;
                        import static java.lang.invoke.MethodHandles.privateLookupIn;
                        final class BadPublicReflect {
                            void hack(Class<?> c) throws Exception {
                                Class.forName("org.openreunion.session.PlaySession").getMethod("x");
                            }
                        }
                        """, true))
                .anySatisfy(v -> assertThat(v).contains("java.lang.invoke"))
                .anySatisfy(v -> assertThat(v).contains("privateLookupIn"))
                .anySatisfy(v -> assertThat(v).contains("Class.forName"))
                .anySatisfy(v -> assertThat(v).contains("getMethod"));

        // Spaced-dot imports, multi-line inline FQNs, and same-line post-import FQNs.
        assertThat(auditSource("org/openreunion/headless/BadWhitespace.java", """
                        package org.openreunion.headless;
                        import org . openreunion . colonies . ColonyState;
                        import java.util.List; org.openreunion.forces.Forces f;
                        final class BadWhitespace {
                            Class<?> c = org.openreunion.
                                colonies.ColonyState.class;
                        }
                        """, false))
                .anySatisfy(v -> assertThat(v).contains("org.openreunion.colonies.ColonyState"))
                .anySatisfy(v -> assertThat(v).contains("org.openreunion.forces.Forces"));
    }

    /**
     * Audits a single Java source file for public-observation isolation, returning human-readable violation entries.
     */
    static List<String> auditSource(String relativePath, String source, boolean isPlaythroughHarness) {
        var violations = new ArrayList<String>();
        String rawCodeOnly = stripComments(source, true);
        if (UNICODE_ESCAPE.matcher(rawCodeOnly).find()) {
            violations.add(relativePath + ": forbidden unicode escape in code");
        }
        String decoded = decodeUnicodeEscapes(source);
        String withoutComments = stripComments(decoded, false);
        String codeOnly = stripComments(decoded, true);
        String normalisedCode = WHITESPACE_AROUND_DOT.matcher(codeOnly).replaceAll(".");

        for (String token : UNIVERSAL_FORBIDDEN_SUBSTRINGS) {
            if (withoutComments.contains(token) || normalisedCode.contains(token)) {
                violations.add(relativePath + ": forbidden token '" + token + "'");
            }
        }
        Matcher forTestingMatcher = FOR_TESTING_TOKEN.matcher(codeOnly);
        while (forTestingMatcher.find()) {
            violations.add(relativePath + ": forbidden *ForTesting token '" + forTestingMatcher.group() + "'");
        }
        if (!isPlaythroughHarness) {
            for (String factory : POLICY_FORBIDDEN_FACTORIES) {
                if (codeOnly.contains(factory)) {
                    violations.add(relativePath + ": policy must not call '" + factory + "'");
                }
            }
        }

        Matcher importMatcher = IMPORT_STATEMENT.matcher(normalisedCode);
        while (importMatcher.find()) {
            String modifier =
                    importMatcher.group(1) != null ? importMatcher.group(1).trim() : "";
            String target = importMatcher.group(2);
            if ("module".equals(modifier)) {
                violations.add(relativePath + ": forbidden module import '" + target + "'");
                continue;
            }
            if (target.endsWith(".*")) {
                violations.add(relativePath + ": forbidden wildcard import '" + target + "'");
                continue;
            }
            if (!isAllowlistedSymbol(target, isPlaythroughHarness)) {
                violations.add(relativePath + ": disallowed import '" + target + "'");
            }
        }

        String withoutHeaderDecls = PACKAGE_STATEMENT
                .matcher(IMPORT_STATEMENT.matcher(normalisedCode).replaceAll(" "))
                .replaceAll(" ");
        Matcher fqnMatcher = INLINE_OPEN_REUNION_FQN.matcher(withoutHeaderDecls);
        while (fqnMatcher.find()) {
            String fqn = fqnMatcher.group();
            if (!isAllowlistedSymbol(fqn, isPlaythroughHarness)) {
                violations.add(relativePath + ": disallowed inline FQN '" + fqn + "'");
            } else {
                violations.add(relativePath + ": unexpected inline FQN '" + fqn + "' (use explicit import)");
            }
        }
        return violations;
    }

    private static String decodeUnicodeEscapes(String raw) {
        var out = new StringBuilder(raw.length());
        int n = raw.length();
        int i = 0;
        while (i < n) {
            if (raw.charAt(i) == '\\' && i + 1 < n && raw.charAt(i + 1) == 'u') {
                int bs = i;
                int backslashes = 0;
                while (bs > 0 && raw.charAt(bs - 1) == '\\') {
                    backslashes++;
                    bs--;
                }
                if (backslashes % 2 == 0) {
                    int j = i + 2;
                    while (j < n && raw.charAt(j) == 'u') {
                        j++;
                    }
                    if (j + 4 <= n) {
                        String hex = raw.substring(j, j + 4);
                        try {
                            out.append((char) Integer.parseInt(hex, 16));
                            i = j + 4;
                            continue;
                        } catch (NumberFormatException _) {
                            // Leave malformed escape intact.
                        }
                    }
                }
            }
            out.append(raw.charAt(i));
            i++;
        }
        return out.toString();
    }

    private static boolean isAllowlistedSymbol(String target, boolean isPlaythroughHarness) {
        if (target.contains("CampaignDiagnostics")
                || target.startsWith("java.lang.reflect.")
                || target.startsWith("java.lang.invoke.")
                || target.startsWith("java.lang.instrument.")) {
            return false;
        }
        if (target.startsWith("java.")) {
            return true;
        }
        if (target.startsWith("org.openreunion.model.")
                || target.startsWith("org.openreunion.session.command.")
                || target.startsWith("org.openreunion.session.projection.")
                || target.startsWith("org.openreunion.time.")
                || target.equals("org.openreunion.facilities.SurfaceTerrain")
                || target.equals("org.openreunion.preferences.ImprovementSelections")
                || target.equals("org.openreunion.session.PlaySession")) {
            return true;
        }
        if (!isPlaythroughHarness) {
            return POLICY_HEADLESS_TYPE.matcher(target).matches()
                    || target.equals("org.openreunion.i18n.LocalisedText")
                    || target.equals("org.openreunion.preferences.Improvement");
        }
        return target.startsWith("org.slf4j.")
                || target.startsWith("org.openreunion.collections.")
                || target.startsWith("org.openreunion.headless.playthrough.")
                || target.startsWith("org.openreunion.io.json.")
                || target.startsWith("org.openreunion.media.admission.")
                || target.startsWith("org.openreunion.media.asset.")
                || target.equals("org.openreunion.definitions.DefinitionCatalogue")
                || target.equals("org.openreunion.headless.PolicyRunHook")
                || target.equals("org.openreunion.initialisation.NewGameSeed")
                || target.equals("org.openreunion.io.save.FileSaveStorage")
                || target.equals("org.openreunion.persistence.SaveSlot")
                || target.equals("org.openreunion.persistence.SaveStorage")
                || target.equals("org.openreunion.preferences.ApplicationPreferences")
                || target.equals("org.openreunion.session.SessionHealth");
    }

    private static String stripComments(String source, boolean stripStringLiterals) {
        var out = new StringBuilder(source.length());
        int n = source.length();
        int i = 0;
        while (i < n) {
            char c = source.charAt(i);
            char next = i + 1 < n ? source.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {
                i += 2;
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && next == '*') {
                i += 2;
                while (i < n) {
                    if (source.charAt(i) == '\n') {
                        out.append('\n');
                    }
                    if (source.charAt(i) == '*' && i + 1 < n && source.charAt(i + 1) == '/') {
                        i += 2;
                        break;
                    }
                    i++;
                }
                continue;
            }
            if (c == '"' && next == '"' && i + 2 < n && source.charAt(i + 2) == '"') {
                if (stripStringLiterals) {
                    out.append("\"\"");
                } else {
                    out.append("\"\"\"");
                }
                i += 3;
                while (i < n) {
                    char ch = source.charAt(i);
                    if (ch == '\\' && i + 1 < n) {
                        if (!stripStringLiterals) {
                            out.append(ch).append(source.charAt(i + 1));
                        } else if (source.charAt(i + 1) == '\n') {
                            out.append('\n');
                        }
                        i += 2;
                        continue;
                    }
                    if (ch == '"' && i + 2 < n && source.charAt(i + 1) == '"' && source.charAt(i + 2) == '"') {
                        if (!stripStringLiterals) {
                            out.append("\"\"\"");
                        }
                        i += 3;
                        break;
                    }
                    if (!stripStringLiterals || ch == '\n') {
                        out.append(ch);
                    }
                    i++;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                char quote = c;
                out.append(quote);
                i++;
                while (i < n) {
                    char ch = source.charAt(i);
                    if (ch == '\\' && i + 1 < n) {
                        if (!stripStringLiterals) {
                            out.append(ch).append(source.charAt(i + 1));
                        }
                        i += 2;
                        continue;
                    }
                    if (ch == quote) {
                        out.append(quote);
                        i++;
                        break;
                    }
                    if (!stripStringLiterals) {
                        out.append(ch);
                    }
                    i++;
                }
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    @Test
    @DisplayName("LiberationPolicy is deterministic on identical seed and stops cleanly when step budget is exhausted")
    void liberationPolicyDeterminismAndStepBudgetExhaustion() {
        var improvements = LiberationPlaythroughTest.defaultImprovements();
        var setupStorage = new InMemorySaveStorage();
        PlaySession setup = PlaySession.forSyntheticTesting(
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                improvements,
                LiberationPlaythroughTest.PRIMARY_SEED,
                setupStorage);
        RunResult setupPre =
                new LiberationPolicy().advanceTo(setup, LiberationLandmark.EARTH_FIRST_LOSS_SETTLED, 300_000);
        assertThat(setupPre.stopped()).as(setupPre.detail()).isTrue();
        LiberationPlaythroughTest.saveOrdinaryManualSlot(setup, 1, "earth-first-loss-settled");

        var slot = new SaveSlot.ManualSlot(1);
        byte[] checkpointBytes = setupStorage.rawBytes(slot).orElseThrow();
        var storageA = new InMemorySaveStorage();
        var storageB = new InMemorySaveStorage();
        storageA.putRawBytes(slot, checkpointBytes);
        storageB.putRawBytes(slot, checkpointBytes);

        PlaySession first = PlaySession.forRandomTesting(
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                LiberationPlaythroughTest.PRIMARY_SEED,
                storageA,
                () -> LiberationPlaythroughTest.PRIMARY_SEED);
        PlaySession second = PlaySession.forRandomTesting(
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                LiberationPlaythroughTest.PRIMARY_SEED,
                storageB,
                () -> LiberationPlaythroughTest.PRIMARY_SEED);
        for (PlaySession forked : List.of(first, second)) {
            CampaignPlaythroughStages.apply(forked, new GameCommand.OpenEntryDisk());
            CampaignPlaythroughStages.apply(forked, new GameCommand.LoadSave(slot));
        }

        RunResult firstRun = new LiberationPolicy().advanceTo(first, LiberationLandmark.VICTORY_ENDING, 250_000);
        RunResult secondRun = new LiberationPolicy().advanceTo(second, LiberationLandmark.VICTORY_ENDING, 250_000);
        assertThat(firstRun.stopped()).as(firstRun.detail()).isTrue();
        assertThat(secondRun.stopped()).as(secondRun.detail()).isTrue();
        assertThat(firstRun.commands()).isNotEmpty();
        assertThat(firstRun.commands()).isEqualTo(secondRun.commands());
        assertThat(second.campaignDiagnostics().orElseThrow().randomState())
                .isEqualTo(first.campaignDiagnostics().orElseThrow().randomState());

        PlaySession tight = PlaySession.forSyntheticTesting(
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                improvements,
                LiberationPlaythroughTest.PRIMARY_SEED,
                SaveStorage.unavailable());
        RunResult exhausted = new LiberationPolicy().advanceTo(tight, LiberationLandmark.CLEAN_EXIT, 10);
        assertThat(exhausted.stopped()).isFalse();
        assertThat(exhausted.commands()).hasSize(10);
    }
}
