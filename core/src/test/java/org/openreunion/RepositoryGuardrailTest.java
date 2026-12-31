package org.openreunion;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Enforces repository-wide Checkstyle integrity and British English prose consistency. */
class RepositoryGuardrailTest {
    private static final List<String> FORBIDDEN_CHECKSTYLE_FILTERS = List.of(
            "SuppressionSingleFilter",
            "SuppressionFilter",
            "SuppressionXpathFilter",
            "SuppressWarningsFilter",
            "SuppressWarningsHolder");

    private static final Pattern AMERICAN_SPELLING_PATTERN = Pattern.compile(
            "\\b(colors?|colored|coloring|behaviors?|behavioral|initialize[ds]?|initializing|initialization"
                    + "|serialize[ds]?|serializing|serialization|normalize[ds]?|normalizing|normalization"
                    + "|catalogs?|defenses?|centers?|centered|centering|analyze[ds]?|analyzing|canceled|canceling"
                    + "|labeled|labeling|artifacts?|customize[ds]?|customization"
                    + "|localiz(?:e[ds]?|ing|ation)|coloniz(?:e[ds]?|ing|ation)|authoriz(?:e[ds]?|ing|ation)"
                    + "|standardiz(?:e[ds]?|ing|ation)|specializ(?:e[ds]?|ing|ation)"
                    + "|favors?|favored|favoring|favorites?|honors?|honored|honoring"
                    + "|utilize[ds]?|utilizing|optimize[ds]?|optimizing|optimization)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern FENCED_CODE_BLOCK = Pattern.compile("```.*?```", Pattern.DOTALL);
    private static final Pattern INLINE_CODE_SPAN = Pattern.compile("`[^`]*`");
    private static final Pattern DISPLAY_NAME_ANNOTATION =
            Pattern.compile("@DisplayName\\s*\\((.*?)\\)", Pattern.DOTALL);
    private static final Pattern STRING_LITERAL = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern FROZEN_WIRE_TOKENS =
            Pattern.compile("\\b(colonizationEditor|COLONIZATION|ASSAULT_NOT_AUTHORIZED"
                    + "|openColonization|confirmColonization|cancelColonization|Color|COLOR)\\b");
    private static final Pattern ENUM_DECLARATION = Pattern.compile("\\benum\\s+([A-Z][A-Za-z0-9_]*)\\b");
    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("//[^\\n]*");
    private static final Pattern EXPLICIT_NON_ENUM_COLLECTION = Pattern.compile(
            "\\bnew\\s+(HashMap|LinkedHashMap|TreeMap|HashSet|LinkedHashSet)\\s*<\\s*([A-Z][A-Za-z0-9_]*)\\b");
    private static final Pattern DIAMOND_NON_ENUM_COLLECTION =
            Pattern.compile("\\b(Map|Set)<\\s*([A-Z][A-Za-z0-9_]*)\\b[^>]*>\\s+[A-Za-z_][A-Za-z0-9_]*\\s*=\\s*"
                    + "new\\s+(HashMap|LinkedHashMap|TreeMap|HashSet|LinkedHashSet)\\s*<");
    private static final Pattern ENUM_TYPED_VARIABLE = Pattern.compile(
            "\\b(EnumMap|EnumSet|Map|Set)<\\s*([A-Z][A-Za-z0-9_]*)\\b[^>]*>\\s+([A-Za-z_][A-Za-z0-9_]*)");
    private static final Pattern COPY_OF_CALL =
            Pattern.compile("\\b(Map|Set)\\.copyOf\\(\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*\\)");
    private static final Pattern UNMODIFIABLE_WRAPPER_VAR =
            Pattern.compile("\\bCollections\\.(unmodifiableMap|unmodifiableSet)\\(\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*\\)");
    private static final Pattern UNMODIFIABLE_WRAPPER_INLINE =
            Pattern.compile("\\bCollections\\.(unmodifiableMap\\(\\s*new\\s+EnumMap|unmodifiableSet\\(\\s*EnumSet\\.)");
    private static final Pattern ENUM_VAR_OF_CALL = Pattern.compile(
            "\\b(Map|Set)<\\s*([A-Z][A-Za-z0-9_]*)\\b[^>]*>\\s+[A-Za-z_][A-Za-z0-9_]*\\s*=\\s*(Map|Set)\\.of\\(");
    private static final Pattern OF_WITH_ENUM_CONSTANT =
            Pattern.compile("\\b(Map|Set)\\.of\\(\\s*([A-Z][A-Za-z0-9_]*)\\.");
    private static final String STANDARD_CAMPAIGN_KEYS_FILE =
            "core/src/main/java/org/openreunion/definitions/StandardCampaignKeys.java";
    private static final Pattern RAW_DEFINITION_KEY_LITERAL = Pattern.compile(
            "\\bnew\\s+(?:org\\.openreunion\\.definitions\\.)?(?:DefinitionKey\\.)?"
                    + "(SystemId|BodyId|SurfaceProfileId|InventionId|RecipeId|ItemId|FacilityTypeId|FactionId)\\s*\\(+\\s*\"");
    private static final Pattern RAW_PARSE_TAGGED_LITERAL = Pattern.compile(
            "\\b(?:org\\.openreunion\\.definitions\\.)?DefinitionKey\\.parseTagged\\s*\\([^,]+,[^,]+,\\s*\\(*\\s*\"");
    private static final Pattern RAW_BODY_REF_PARSE_LITERAL = Pattern.compile(
            "\\b(?:org\\.openreunion\\.definitions\\.universe\\.)?BodyRef\\.parseTaggedKey\\s*\\(+\\s*\"");
    private static final Pattern RAW_STANDARD_BODY_REF_COORD = Pattern.compile(
            "\\b(?:(?:org\\.openreunion\\.definitions\\.universe\\.)?BodyRef\\.(?:planet|moon)"
                    + "|new\\s+(?:org\\.openreunion\\.definitions\\.universe\\.)?BodyRef\\.(?:Planet|Moon))\\s*\\(\\s*"
                    + "(?:org\\.openreunion\\.definitions\\.)?(?:StandardCampaignKeys\\.)?Systems\\.[A-Z0-9_]+\\s*,\\s*\\d+");

    @Test
    @DisplayName("Checkstyle configuration contains zero suppression filters")
    void checkstyleConfigurationContainsZeroSuppressionFilters() throws IOException {
        Path checkstyleConfig = resolveRepoRoot().resolve("config/checkstyle/checkstyle.xml");
        String content = Files.readString(checkstyleConfig, StandardCharsets.UTF_8);
        for (String forbidden : FORBIDDEN_CHECKSTYLE_FILTERS) {
            assertThat(content)
                    .as("config/checkstyle/checkstyle.xml must not contain %s", forbidden)
                    .doesNotContain(forbidden);
        }
    }

    @Test
    @DisplayName("Documentation prose uses uniform British English outside code spans and fenced blocks")
    void documentationProseUsesBritishEnglish() throws IOException {
        Path repoRoot = resolveRepoRoot();
        var docFiles = new ArrayList<Path>();
        for (String topLevel : List.of(
                "README.md",
                "CONTRIBUTING.md",
                "AGENTS.md",
                "CHANGELOG.md",
                ".github/PULL_REQUEST_TEMPLATE.md",
                ".github/SECURITY.md")) {
            Path candidate = repoRoot.resolve(topLevel);
            if (Files.isRegularFile(candidate)) {
                docFiles.add(candidate);
            }
        }
        Path docsDir = repoRoot.resolve("docs");
        if (Files.isDirectory(docsDir)) {
            try (Stream<Path> walk = Files.walk(docsDir)) {
                walk.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".md"))
                        .sorted()
                        .forEach(docFiles::add);
            }
        }
        Path issueTemplateDir = repoRoot.resolve(".github/ISSUE_TEMPLATE");
        if (Files.isDirectory(issueTemplateDir)) {
            try (Stream<Path> list = Files.list(issueTemplateDir)) {
                list.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".md"))
                        .sorted()
                        .forEach(docFiles::add);
            }
        }
        assertThat(docFiles).isNotEmpty();

        var violations = new ArrayList<String>();
        for (Path docFile : docFiles) {
            String raw = Files.readString(docFile, StandardCharsets.UTF_8);
            String withoutFences = FENCED_CODE_BLOCK.matcher(raw).replaceAll("");
            String proseOnly = INLINE_CODE_SPAN.matcher(withoutFences).replaceAll("");
            Matcher matcher = AMERICAN_SPELLING_PATTERN.matcher(proseOnly);
            while (matcher.find()) {
                violations.add(repoRoot.relativize(docFile) + ": '" + matcher.group(0) + "'");
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("JUnit @DisplayName descriptions use uniform British English outside frozen wire tokens")
    void displayNameDescriptionsUseBritishEnglish() throws IOException {
        Path repoRoot = resolveRepoRoot();
        var violations = new ArrayList<String>();
        int scannedFiles = 0;
        for (String module : List.of("core", "io", "headless", "lwjgl3")) {
            Path srcDir = repoRoot.resolve(module).resolve("src");
            if (!Files.isDirectory(srcDir)) {
                continue;
            }
            List<Path> javaFiles;
            try (Stream<Path> walk = Files.walk(srcDir)) {
                javaFiles = walk.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".java"))
                        .sorted()
                        .toList();
            }
            for (Path javaFile : javaFiles) {
                scannedFiles++;
                String source = Files.readString(javaFile, StandardCharsets.UTF_8);
                Matcher annotationMatcher = DISPLAY_NAME_ANNOTATION.matcher(source);
                while (annotationMatcher.find()) {
                    var literalText = new StringBuilder();
                    Matcher stringMatcher = STRING_LITERAL.matcher(annotationMatcher.group(1));
                    while (stringMatcher.find()) {
                        literalText.append(stringMatcher.group(1)).append(' ');
                    }
                    String cleaned =
                            FROZEN_WIRE_TOKENS.matcher(literalText.toString()).replaceAll("");
                    Matcher spellingMatcher = AMERICAN_SPELLING_PATTERN.matcher(cleaned);
                    while (spellingMatcher.find()) {
                        violations.add(repoRoot.relativize(javaFile)
                                + ": '"
                                + spellingMatcher.group(0)
                                + "' in \""
                                + literalText.toString().trim()
                                + "\"");
                    }
                }
            }
        }
        assertThat(scannedFiles).isGreaterThan(50);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName(
            "Production sources use UnmodifiableEnumMap, UnmodifiableEnumSet, and mutable EnumMap/EnumSet for enum collections")
    void productionSourcesUseEnumMapAndEnumSetForEnumCollections() throws IOException {
        Path repoRoot = resolveRepoRoot();
        var mainFiles = new ArrayList<Path>();
        for (String module : List.of("core", "io", "headless", "lwjgl3")) {
            Path mainDir = repoRoot.resolve(module).resolve("src/main/java");
            if (!Files.isDirectory(mainDir)) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(mainDir)) {
                walk.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".java"))
                        .sorted()
                        .forEach(mainFiles::add);
            }
        }
        var enumNames = new HashSet<String>();
        for (Path mainFile : mainFiles) {
            String stripped = stripComments(Files.readString(mainFile, StandardCharsets.UTF_8));
            Matcher enumMatcher = ENUM_DECLARATION.matcher(stripped);
            while (enumMatcher.find()) {
                enumNames.add(enumMatcher.group(1));
            }
        }
        assertThat(enumNames.size()).isGreaterThan(50);

        var violations = new ArrayList<String>();
        for (Path mainFile : mainFiles) {
            String source = Files.readString(mainFile, StandardCharsets.UTF_8);
            violations.addAll(
                    findEnumCollectionViolations(repoRoot.relativize(mainFile).toString(), source, enumNames));
        }
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName(
            "Enum collection guardrail flags forbidden enum map/set forms while permitting UnmodifiableEnumMap/Set and mutable EnumMap/EnumSet")
    void enumCollectionGuardrailDetectsForbiddenPatternsAndPermitsCompliantCode() {
        Set<String> enums = Set.of("StaffRole", "OreKind");
        String nonCompliant = """
                class Sample {
                    // new HashMap<StaffRole, Integer>() in comment is ignored
                    void bad(Set<OreKind> ores, EnumSet<OreKind> flagged, Map<StaffRole, Integer> roleMap) {
                        var a = new HashMap<StaffRole, Integer>();
                        Map<StaffRole, Integer> b = new LinkedHashMap<>();
                        var c = Set.copyOf(ores);
                        var d = Set.copyOf(flagged);
                        var e = Collections.unmodifiableMap(roleMap);
                        var f = Collections.unmodifiableSet(flagged);
                        var g = Collections.unmodifiableMap(new EnumMap<>(roleMap));
                        var h = Collections.unmodifiableSet(EnumSet.copyOf(ores));
                        Set<OreKind> i = Set.of();
                        var j = Map.of(StaffRole.SCIENTIST, 1);
                        var k = Set.of(OreKind.DETOXIN);
                    }
                    record BadRecord(Map<StaffRole, Integer> roles) {
                        BadRecord {
                            roles = Map.copyOf(roles);
                        }
                    }
                }
                """;
        List<String> caught = findEnumCollectionViolations("Sample.java", nonCompliant, enums);
        assertThat(caught).hasSize(12);
        assertThat(caught)
                .anyMatch(v -> v.contains("new HashMap<StaffRole>"))
                .anyMatch(v -> v.contains("Map<StaffRole> = new LinkedHashMap<>"))
                .anyMatch(v -> v.contains("Set.copyOf(ores)"))
                .anyMatch(v -> v.contains("Set.copyOf(flagged)"))
                .anyMatch(v -> v.contains("Collections.unmodifiableMap(roleMap)"))
                .anyMatch(v -> v.contains("Collections.unmodifiableSet(flagged)"))
                .anyMatch(v -> v.contains("Collections.unmodifiableMap(new EnumMap"))
                .anyMatch(v -> v.contains("Collections.unmodifiableSet(EnumSet."))
                .anyMatch(v -> v.contains("Set<OreKind> = Set.of()"))
                .anyMatch(v -> v.contains("Map.of(StaffRole."))
                .anyMatch(v -> v.contains("Set.of(OreKind."))
                .anyMatch(v -> v.contains("Map.copyOf(roles)"));

        String compliant = """
                class Clean {
                    void ok() {
                        var a = new EnumMap<StaffRole, Integer>(StaffRole.class);
                        var b = EnumSet.noneOf(OreKind.class);
                        var c = new HashMap<String, Integer>();
                        var d = Map.copyOf(c);
                        var e = Collections.unmodifiableMap(c);
                        var f = UnmodifiableEnumMap.copyOf(StaffRole.class, a);
                        var g = UnmodifiableEnumMap.empty(StaffRole.class);
                        var h = UnmodifiableEnumSet.copyOf(OreKind.class, b);
                        var i = UnmodifiableEnumSet.empty(OreKind.class);
                    }
                }
                """;
        assertThat(findEnumCollectionViolations("Clean.java", compliant, enums)).isEmpty();
    }

    @Test
    @DisplayName(
            "Production sources use StandardCampaignKeys rather than raw literal DefinitionKey or BodyRef constructors")
    void productionSourcesUseStandardCampaignKeysInsteadOfRawLiterals() throws IOException {
        Path repoRoot = resolveRepoRoot();
        var violations = new ArrayList<String>();
        int scannedFiles = 0;
        for (String module : List.of("core", "io", "headless", "lwjgl3")) {
            Path mainDir = repoRoot.resolve(module).resolve("src/main/java");
            if (!Files.isDirectory(mainDir)) {
                continue;
            }
            List<Path> javaFiles;
            try (Stream<Path> walk = Files.walk(mainDir)) {
                javaFiles = walk.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".java"))
                        .sorted()
                        .toList();
            }
            for (Path javaFile : javaFiles) {
                String relative = repoRoot.relativize(javaFile).toString().replace('\\', '/');
                if (STANDARD_CAMPAIGN_KEYS_FILE.equals(relative)) {
                    continue;
                }
                scannedFiles++;
                String source = Files.readString(javaFile, StandardCharsets.UTF_8);
                violations.addAll(findRawDefinitionKeyLiteralViolations(relative, source));
            }
        }
        assertThat(scannedFiles).isGreaterThan(50);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName(
            "StandardCampaignKeys guardrail flags raw literal key and body constructors while permitting dynamic parsing and constant references")
    void standardCampaignKeysGuardrailFlagsRawLiteralsAndPermitsDynamicParsing() {
        String nonCompliant = """
                class Sample {
                    // new FactionId("jaanosian") in comment is ignored
                    /* BodyRef.parseTaggedKey("amnesty.p5") in block comment is ignored */
                    void bad() {
                        var a = new SystemId("amnesty");
                        var b = new DefinitionKey.BodyId("amnesty.p5");
                        var c = new SurfaceProfileId("earth-like");
                        var d = new InventionId("communicator");
                        var e = new DefinitionKey.RecipeId("satellite");
                        var f = new ItemId("miner-droid");
                        var g = new FacilityTypeId("command-centre");
                        var h = new DefinitionKey.FactionId("jaanosian");
                        var i = BodyRef.parseTaggedKey("amnesty.p5");
                        var j = BodyRef.planet(Systems.AMNESTY, 5);
                        var k = BodyRef.moon(StandardCampaignKeys.Systems.MIRACH, 2, 1);
                        var l = new BodyRef.Planet(Systems.SUN, 3);
                        var m = new BodyRef.Moon(StandardCampaignKeys.Systems.MIRACH, 2, 1);
                        var n = new org.openreunion.definitions.DefinitionKey.SystemId("amnesty");
                        var o = new SystemId(("amnesty"));
                        var p = DefinitionKey.parseTagged(DefinitionKind.SYSTEM, "system", "amnesty");
                        var q = org.openreunion.definitions.universe.BodyRef.parseTaggedKey("amnesty.p5");
                        var r = BodyRef.planet(org.openreunion.definitions.StandardCampaignKeys.Systems.AMNESTY, 5);
                    }
                }
                """;
        List<String> caught = findRawDefinitionKeyLiteralViolations("Sample.java", nonCompliant);
        assertThat(caught).hasSize(18);

        String compliant = """
                class Clean {
                    void ok(String raw, SystemId systemId, int p, int m) {
                        var a = new FactionId(raw);
                        var b = BodyRef.parseTaggedKey(raw);
                        var c = BodyRef.planet(systemId, p + 1);
                        var d = BodyRef.moon(systemId, p + 1, m + 1);
                        var e = new BodyRef.Planet(systemId, p);
                        var f = Factions.JAANOSIAN;
                        var g = Bodies.NEW_EARTH;
                    }
                }
                """;
        assertThat(findRawDefinitionKeyLiteralViolations("Clean.java", compliant))
                .isEmpty();
    }

    static List<String> findRawDefinitionKeyLiteralViolations(String relativePath, String source) {
        String stripped = stripComments(source);
        var violations = new ArrayList<String>();
        for (Pattern pattern : List.of(
                RAW_DEFINITION_KEY_LITERAL,
                RAW_PARSE_TAGGED_LITERAL,
                RAW_BODY_REF_PARSE_LITERAL,
                RAW_STANDARD_BODY_REF_COORD)) {
            Matcher matcher = pattern.matcher(stripped);
            while (matcher.find()) {
                violations.add(relativePath + ":" + lineNumber(stripped, matcher.start()) + ": " + matcher.group());
            }
        }
        return violations;
    }

    static List<String> findEnumCollectionViolations(String relativePath, String source, Set<String> enumNames) {
        String stripped = stripComments(source);
        var violations = new ArrayList<String>();

        Matcher explicitMatcher = EXPLICIT_NON_ENUM_COLLECTION.matcher(stripped);
        while (explicitMatcher.find()) {
            String keyType = explicitMatcher.group(2);
            if (enumNames.contains(keyType)) {
                violations.add(relativePath + ":" + lineNumber(stripped, explicitMatcher.start()) + ": new "
                        + explicitMatcher.group(1) + "<" + keyType + ">");
            }
        }

        Matcher diamondMatcher = DIAMOND_NON_ENUM_COLLECTION.matcher(stripped);
        while (diamondMatcher.find()) {
            String keyType = diamondMatcher.group(2);
            if (enumNames.contains(keyType)) {
                violations.add(relativePath + ":" + lineNumber(stripped, diamondMatcher.start()) + ": "
                        + diamondMatcher.group(1) + "<" + keyType + "> = new " + diamondMatcher.group(3) + "<>");
            }
        }

        var enumMapVars = new HashSet<String>();
        var enumSetVars = new HashSet<String>();
        Matcher varMatcher = ENUM_TYPED_VARIABLE.matcher(stripped);
        while (varMatcher.find()) {
            String container = varMatcher.group(1);
            String keyType = varMatcher.group(2);
            String varName = varMatcher.group(3);
            if (!enumNames.contains(keyType)) {
                continue;
            }
            if ("Map".equals(container) || "EnumMap".equals(container)) {
                enumMapVars.add(varName);
            } else {
                enumSetVars.add(varName);
            }
        }

        Matcher copyOfMatcher = COPY_OF_CALL.matcher(stripped);
        while (copyOfMatcher.find()) {
            String kind = copyOfMatcher.group(1);
            String varName = copyOfMatcher.group(2);
            boolean isEnumMap = "Map".equals(kind) && enumMapVars.contains(varName);
            boolean isEnumSet = "Set".equals(kind) && enumSetVars.contains(varName);
            if (isEnumMap || isEnumSet) {
                violations.add(relativePath + ":" + lineNumber(stripped, copyOfMatcher.start()) + ": " + kind
                        + ".copyOf(" + varName + ")");
            }
        }

        Matcher unmodifiableVarMatcher = UNMODIFIABLE_WRAPPER_VAR.matcher(stripped);
        while (unmodifiableVarMatcher.find()) {
            String kind = unmodifiableVarMatcher.group(1);
            String varName = unmodifiableVarMatcher.group(2);
            boolean isEnumMap = "unmodifiableMap".equals(kind) && enumMapVars.contains(varName);
            boolean isEnumSet = "unmodifiableSet".equals(kind) && enumSetVars.contains(varName);
            if (isEnumMap || isEnumSet) {
                violations.add(relativePath + ":" + lineNumber(stripped, unmodifiableVarMatcher.start())
                        + ": Collections." + kind + "(" + varName + ")");
            }
        }

        Matcher unmodifiableInlineMatcher = UNMODIFIABLE_WRAPPER_INLINE.matcher(stripped);
        while (unmodifiableInlineMatcher.find()) {
            violations.add(relativePath + ":" + lineNumber(stripped, unmodifiableInlineMatcher.start())
                    + ": Collections." + unmodifiableInlineMatcher.group(1));
        }

        Matcher varOfMatcher = ENUM_VAR_OF_CALL.matcher(stripped);
        while (varOfMatcher.find()) {
            String keyType = varOfMatcher.group(2);
            if (enumNames.contains(keyType)) {
                violations.add(relativePath + ":" + lineNumber(stripped, varOfMatcher.start()) + ": "
                        + varOfMatcher.group(1) + "<" + keyType + "> = " + varOfMatcher.group(3) + ".of()");
            }
        }

        Matcher ofConstMatcher = OF_WITH_ENUM_CONSTANT.matcher(stripped);
        while (ofConstMatcher.find()) {
            String keyType = ofConstMatcher.group(2);
            if (enumNames.contains(keyType)) {
                violations.add(relativePath + ":" + lineNumber(stripped, ofConstMatcher.start()) + ": "
                        + ofConstMatcher.group(1) + ".of(" + keyType + ".)");
            }
        }
        return violations;
    }

    private static String stripComments(String source) {
        String withoutBlocks = BLOCK_COMMENT.matcher(source).replaceAll(match -> {
            long newlines = match.group().chars().filter(ch -> ch == '\n').count();
            return "\n".repeat((int) newlines);
        });
        return LINE_COMMENT.matcher(withoutBlocks).replaceAll("");
    }

    private static int lineNumber(String text, int offset) {
        int line = 1;
        for (int i = 0; i < offset; i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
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
}
