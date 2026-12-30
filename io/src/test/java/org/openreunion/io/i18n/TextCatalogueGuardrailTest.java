package org.openreunion.io.i18n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextInterpolator;
import org.openreunion.i18n.TextKey;
import org.openreunion.i18n.TextSlotSpec;
import org.openreunion.io.json.JsonBudget;

class TextCatalogueGuardrailTest {
    private static final List<String> UNIVERSAL_FORBIDDEN_PHRASES = List.of(
            "not accomodable",
            "-EFEND",
            "-TTACK",
            "EXIT TO DOS",
            "Invention up ",
            "Add/sub ??",
            "You builder not able",
            "lost the contact with your satellite",
            "The autosave can only be loaded",
            "Route: unloading",
            "Miner Stations",
            "Game saved",
            "Can't save now",
            "Autosave Y-M-D",
            "COPYRIGHT (C) 1994 GRANDSLAM",
            "ALL RIGHTS RESERVED",
            "Empty--------------",
            "Storage is full on",
            "stop 1 lost",
            "another order",
            "are on ground",
            "Syronian");

    private static final List<String> OPEN_REUNION_EN_FORBIDDEN_PHRASES = List.of(
            "OK, I will work for you.",
            "Go to university?",
            "Because of disease your people need",
            "Due to sanitary conditions you need",
            "Your people demand a University",
            "One of your buildings exploded",
            "They call themselves",
            "You haven't hired a pilot!",
            "No ships in this unit!",
            "The ships are on the ground!",
            "unable to undertake",
            "Ore needed: (One piece)",
            "This building needs a builder plant!",
            "This building needs a vehicle plant!");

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

    private static final Map<String, String> WORST_CASE_VALUES = buildWorstCaseValues();

    @Test
    @DisplayName(
            "Bundled en.json and en-classic.json satisfy 1:1 TextKey parity, placeholder contracts, box budgets, and copy policies")
    void verifiesBundledEnglishCatalogue() throws Exception {
        assertThat(TextCatalogueLoader.bundledLocales()).containsExactly("en", "en-classic");
        assertThat(TextCatalogueLoader.loadForLocaleOrFallback("EN").locale()).isEqualTo("en");
        assertThat(TextCatalogueLoader.loadForLocaleOrFallback("en-classic").locale())
                .isEqualTo("en-classic");
        assertThat(TextCatalogueLoader.loadForLocaleOrFallback("EN-CLASSIC").locale())
                .isEqualTo("en-classic");
        assertThat(TextCatalogueLoader.loadForLocaleOrFallback("zz-unknown").locale())
                .isEqualTo("en");

        TextCatalogue english = TextCatalogueLoader.loadEnglish();
        TextCatalogue classic = TextCatalogueLoader.loadClassicEnglish();
        assertThat(english.locale()).isEqualTo("en");
        assertThat(classic.locale()).isEqualTo("en-classic");

        verifyBundledResource(TextCatalogueLoader.ENGLISH_RESOURCE, "en", english, true);
        verifyBundledResource(TextCatalogueLoader.CLASSIC_ENGLISH_RESOURCE, "en-classic", classic, false);

        assertThat(String.join(" ", classic.getLines(TextKey.NOTICE_ATTACK_FLEET)))
                .contains("are under attack by")
                .doesNotContain("is under attack by");
        assertThat(String.join(" ", english.getLines(TextKey.NOTICE_ATTACK_FLEET)))
                .contains("are under attack by")
                .doesNotContain("is under attack by");

        // Decision 8 Credits stay identical across both English profiles, and Syonian spelling stays clean.
        assertThat(TextKey.SETUP_ROW_FORMAT.placeholders()).containsExactlyInAnyOrder("name", "description");
        assertThat(english.get(TextKey.SETUP_ROW_FORMAT))
                .doesNotContain("[X]")
                .doesNotContain("[ ]")
                .doesNotContain("{state}");
        assertThat(classic.get(TextKey.SETUP_ROW_FORMAT))
                .doesNotContain("[X]")
                .doesNotContain("[ ]")
                .doesNotContain("{state}");

        assertThat(classic.get(TextKey.CREDITS_TITLE)).isEqualTo(english.get(TextKey.CREDITS_TITLE));
        assertThat(classic.getLines(TextKey.CREDITS_BODY)).isEqualTo(english.getLines(TextKey.CREDITS_BODY));
        assertThat(english.get(TextKey.FACTION_SINGULAR_SYONIAN)).isEqualTo("Syonian");
        assertThat(classic.get(TextKey.FACTION_SINGULAR_SYONIAN)).isEqualTo("Syonian");

        // Representative Sub-tier 4B keys intentionally differ between Open Reunion and Classic.
        assertThat(classic.getLines(TextKey.NOTICE_CIVIL_HOSPITAL))
                .isNotEqualTo(english.getLines(TextKey.NOTICE_CIVIL_HOSPITAL))
                .containsExactly("Due to sanitary conditions you need", "a hospital on", "{longBody}");
        assertThat(classic.get(TextKey.FLEET_MODAL_NO_PILOT))
                .isNotEqualTo(english.get(TextKey.FLEET_MODAL_NO_PILOT))
                .isEqualTo("You haven't hired a pilot!");
        assertThat(classic.get(TextKey.CANDIDATE_BIO_HIRE_ACCEPTED))
                .isNotEqualTo(english.get(TextKey.CANDIDATE_BIO_HIRE_ACCEPTED))
                .isEqualTo("OK, I will work for you.");
        assertThat(classic.get(TextKey.INFOBUY_ORE_NEEDED_ONE))
                .isNotEqualTo(english.get(TextKey.INFOBUY_ORE_NEEDED_ONE))
                .isEqualTo("Ore needed: (One piece)");
        assertThat(classic.get(TextKey.ADVISOR_COURSE_CONFIRM))
                .isNotEqualTo(english.get(TextKey.ADVISOR_COURSE_CONFIRM))
                .isEqualTo("Go to university?");
        assertThat(classic.get(TextKey.SPY_FLEET_POWER_HEADER))
                .isNotEqualTo(english.get(TextKey.SPY_FLEET_POWER_HEADER))
                .isEqualTo("The {number}. army power is:");
    }

    @Test
    @DisplayName(
            "English faction notices avoid doubled articles across all 11 plural faction names and keep 52-key parity with Classic")
    void englishFactionNoticesAvoidDoubledArticlesAndKeepClassicParity() {
        TextCatalogue english = TextCatalogueLoader.loadEnglish();
        TextCatalogue classic = TextCatalogueLoader.loadClassicEnglish();

        List<TextKey> pluralFactionKeys = List.of(
                TextKey.FACTION_PLURAL_JAANOSIAN,
                TextKey.FACTION_PLURAL_MORGRUL,
                TextKey.FACTION_PLURAL_KALL,
                TextKey.FACTION_PLURAL_PHELONIAN,
                TextKey.FACTION_PLURAL_ERAN,
                TextKey.FACTION_PLURAL_LISONIAN,
                TextKey.FACTION_PLURAL_UNDORLING,
                TextKey.FACTION_PLURAL_HIRACHI,
                TextKey.FACTION_PLURAL_DRUEDIAN,
                TextKey.FACTION_PLURAL_SYONIAN,
                TextKey.FACTION_PLURAL_EARTHLING);
        List<TextKey> factionNotices = List.of(
                TextKey.NOTICE_FIRST_CONTACT_TRADE,
                TextKey.NOTICE_FIRST_CONTACT_EXPLORE,
                TextKey.NOTICE_FIRST_CONTACT_HOME,
                TextKey.NOTICE_FIRST_CONTACT_SYSTEM,
                TextKey.NOTICE_RECON_FOREIGN_COLONY,
                TextKey.NOTICE_FACTION_ELIMINATED);

        for (TextKey factionKey : pluralFactionKeys) {
            String faction = english.get(factionKey);
            for (TextKey noticeKey : factionNotices) {
                Map<String, Object> args = switch (noticeKey) {
                    case NOTICE_FIRST_CONTACT_TRADE, NOTICE_FIRST_CONTACT_EXPLORE, NOTICE_FIRST_CONTACT_HOME ->
                        Map.of("system", "Amnesty", "faction", faction);
                    case NOTICE_FIRST_CONTACT_SYSTEM -> Map.of("longBody", "Amnesty: Jade", "faction", faction);
                    case NOTICE_RECON_FOREIGN_COLONY -> Map.of("body", "Jade", "faction", faction);
                    case NOTICE_FACTION_ELIMINATED -> Map.of("faction", faction);
                    default -> throw new IllegalStateException("Unexpected notice key: " + noticeKey);
                };
                String rendered = String.join(" ", english.formatLines(noticeKey, args));
                assertThat(rendered)
                        .as("%s with %s", noticeKey, factionKey)
                        .doesNotContain("the The ")
                        .doesNotContain("a The ")
                        .doesNotMatch(".*\\bThe\\b.*forces.*");
            }
        }

        int differingEntries = 0;
        for (TextKey key : TextKey.values()) {
            assertThat(english.getLines(key)).isNotEmpty();
            assertThat(classic.getLines(key)).isNotEmpty();
            if (!english.getLines(key).equals(classic.getLines(key))) {
                differingEntries++;
            }
        }
        assertThat(differingEntries).isEqualTo(52);
    }

    @Test
    @DisplayName("Bundled en.json and en-classic.json use uniform British English without American spelling drift")
    void bundledEnglishCataloguesUseBritishEnglish() {
        for (TextCatalogue catalogue :
                List.of(TextCatalogueLoader.loadEnglish(), TextCatalogueLoader.loadClassicEnglish())) {
            for (TextKey key : TextKey.values()) {
                for (String line : catalogue.getLines(key)) {
                    Matcher matcher = AMERICAN_SPELLING_PATTERN.matcher(line);
                    assertThat(matcher.find())
                            .as(
                                    "Locale '%s' key '%s' contains American spelling '%s' in '%s'",
                                    catalogue.locale(), key.id(), matcher.hasMatch() ? matcher.group(0) : "", line)
                            .isFalse();
                }
            }
        }
    }

    private static void verifyBundledResource(
            String resourcePath, String expectedLocale, TextCatalogue catalogue, boolean enforceOpenReunionRewrites)
            throws Exception {
        byte[] rawBytes = readResourceBytes(resourcePath);
        String rawJson = new String(rawBytes, StandardCharsets.UTF_8);

        for (String forbidden : UNIVERSAL_FORBIDDEN_PHRASES) {
            assertThat(rawJson)
                    .as("%s must not contain forbidden phrase '%s'", resourcePath, forbidden)
                    .doesNotContain(forbidden);
        }
        if (enforceOpenReunionRewrites) {
            for (String forbidden : OPEN_REUNION_EN_FORBIDDEN_PHRASES) {
                assertThat(rawJson)
                        .as("%s must not contain classic-only phrase '%s'", resourcePath, forbidden)
                        .doesNotContain(forbidden);
            }
        }

        assertThat(TextCatalogueLoader.load(new ByteArrayInputStream(rawBytes)).locale())
                .isEqualTo(expectedLocale);
        assertThat(TextCatalogueLoader.load(new StringReader(rawJson)).locale()).isEqualTo(expectedLocale);

        for (TextKey key : TextKey.values()) {
            List<String> lines = catalogue.getLines(key);
            assertThat(lines).isNotEmpty();
            if (key.slot() instanceof TextSlotSpec.InGame6x8 box) {
                for (String line : lines) {
                    assertThat(line)
                            .as("InGame6x8 key %s in %s must not contain pipe separator", key.id(), resourcePath)
                            .doesNotContain("|");
                }
                List<String> rendered = formatWithWorstCase(catalogue, key);
                assertThat(rendered)
                        .as("Key %s in %s line count exceeds maxLines %d", key.id(), resourcePath, box.maxLines())
                        .hasSizeLessThanOrEqualTo(box.maxLines());
                for (String line : rendered) {
                    TextInterpolator.validateSyntax(line);
                    assertThat(line.length())
                            .as(
                                    "Line length for key %s in %s ('%s') exceeds maxChars %d",
                                    key.id(), resourcePath, line, box.maxChars())
                            .isLessThanOrEqualTo(box.maxChars());
                }
            }
        }
    }

    @Test
    @DisplayName(
            "TextCatalogueLoader rejects missing, unknown, duplicate keys, BOM, bad schema, wrong types, and pipes")
    void rejectsMalformedOrIncompleteCatalogueBundles() throws Exception {
        String baseJson = new String(readEnglishBytes(), StandardCharsets.UTF_8);

        // Missing key.
        String missingKey = baseJson.replace("\"chrome.status_error\": \"ERROR\",", "");
        assertThatThrownBy(() -> loadUtf8(missingKey)).isInstanceOf(TextCatalogueLoadException.class);

        // Unknown / orphaned key.
        String unknownKey = baseJson.replace("\"entries\": {", "\"entries\": {\n    \"orphan.unused_key\": \"Nope\",");
        assertThatThrownBy(() -> loadUtf8(unknownKey)).isInstanceOf(TextCatalogueLoadException.class);

        // Duplicate JSON key.
        String duplicateKey = baseJson.replace(
                "\"chrome.status_error\": \"ERROR\",",
                "\"chrome.status_error\": \"ERROR\",\n    \"chrome.status_error\": \"DUP\",");
        assertThatThrownBy(() -> loadUtf8(duplicateKey)).isInstanceOf(TextCatalogueLoadException.class);

        // UTF-8 BOM prefix.
        byte[] bomBytes = ("\uFEFF" + baseJson).getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> TextCatalogueLoader.load(bomBytes)).isInstanceOf(TextCatalogueLoadException.class);

        // Wrong schemaVersion.
        String wrongSchema = baseJson.replace("\"schemaVersion\": 1,", "\"schemaVersion\": 2,");
        assertThatThrownBy(() -> loadUtf8(wrongSchema)).isInstanceOf(TextCatalogueLoadException.class);

        // Wrong string-vs-array type (single-line given array, multi-line given string).
        String singleGivenArray =
                baseJson.replace("\"chrome.status_error\": \"ERROR\",", "\"chrome.status_error\": [\"ERROR\"],");
        assertThatThrownBy(() -> loadUtf8(singleGivenArray)).isInstanceOf(TextCatalogueLoadException.class);

        String creditsString =
                baseJson.replaceFirst("\"credits\\.body\": \\[[^]]*]", "\"credits.body\": \"Single line\"");
        assertThatThrownBy(() -> loadUtf8(creditsString)).isInstanceOf(TextCatalogueLoadException.class);

        // Pipe separator inside InGame6x8 key.
        String pipeEntry =
                baseJson.replace("\"chrome.status_error\": \"ERROR\",", "\"chrome.status_error\": \"ERR|OR\",");
        assertThatThrownBy(() -> loadUtf8(pipeEntry)).isInstanceOf(TextCatalogueLoadException.class);

        // Missing placeholder.
        String missingPlaceholder = baseJson.replace(
                "\"notice.fleet_arrived\": \"{fleet} arrived at {body}\",",
                "\"notice.fleet_arrived\": \"{fleet} arrived\",");
        assertThatThrownBy(() -> loadUtf8(missingPlaceholder)).isInstanceOf(TextCatalogueLoadException.class);

        // Extra placeholder.
        String extraPlaceholder =
                baseJson.replace("\"chrome.status_error\": \"ERROR\",", "\"chrome.status_error\": \"ERR {extra}\",");
        assertThatThrownBy(() -> loadUtf8(extraPlaceholder)).isInstanceOf(TextCatalogueLoadException.class);

        // Malformed placeholder syntax.
        for (String badTemplate : List.of("{unclosed", "stray}", "{}")) {
            String malformed = baseJson.replace(
                    "\"chrome.status_error\": \"ERROR\",", "\"chrome.status_error\": \"" + badTemplate + "\",");
            assertThatThrownBy(() -> loadUtf8(malformed))
                    .as("Must reject malformed placeholder '%s'", badTemplate)
                    .isInstanceOf(TextCatalogueLoadException.class);
        }

        // Duplicate top-level key.
        String dupTopLevel = baseJson.replace("\"locale\": \"en\",", "\"locale\": \"en\",\n  \"locale\": \"en\",");
        assertThatThrownBy(() -> loadUtf8(dupTopLevel)).isInstanceOf(TextCatalogueLoadException.class);

        // Null entry value and null element inside multi-line array.
        String nullEntry = baseJson.replace("\"chrome.status_error\": \"ERROR\",", "\"chrome.status_error\": null,");
        assertThatThrownBy(() -> loadUtf8(nullEntry)).isInstanceOf(TextCatalogueLoadException.class);
        String nullArrayElement = baseJson.replace(
                "\"credits.body\": [\n      \"Open Reunion contributors\",", "\"credits.body\": [\n      null,");
        assertThatThrownBy(() -> loadUtf8(nullArrayElement)).isInstanceOf(TextCatalogueLoadException.class);

        // Empty multi-line array.
        String emptyArray = baseJson.replaceFirst("\"credits\\.body\": \\[[^]]*]", "\"credits.body\": []");
        assertThatThrownBy(() -> loadUtf8(emptyArray)).isInstanceOf(TextCatalogueLoadException.class);

        // Embedded line breaks inside string entry.
        for (String escapedBreak : List.of("\\n", "\\r")) {
            String withBreak = baseJson.replace(
                    "\"chrome.status_error\": \"ERROR\",", "\"chrome.status_error\": \"ERR" + escapedBreak + "OR\",");
            assertThatThrownBy(() -> loadUtf8(withBreak))
                    .as("Must reject embedded break '%s'", escapedBreak)
                    .isInstanceOf(TextCatalogueLoadException.class);
        }

        // Reader exceeding JsonBudget.TEXT_CATALOGUE byte budget.
        String oversized = "a".repeat(JsonBudget.TEXT_CATALOGUE.maxBytes() + 1);
        assertThatThrownBy(() -> TextCatalogueLoader.load(new StringReader(oversized)))
                .isInstanceOf(TextCatalogueLoadException.class)
                .hasMessageContaining("byte budget");
    }

    private static List<String> formatWithWorstCase(TextCatalogue catalogue, TextKey key) {
        if (key.placeholders().isEmpty()) {
            return catalogue.getLines(key);
        }
        var args = new LinkedHashMap<String, String>();
        for (String name : key.placeholders()) {
            String sample = WORST_CASE_VALUES.get(name);
            assertThat(sample)
                    .as("Worst-case sample missing for placeholder '%s' on key %s", name, key.id())
                    .isNotNull();
            args.put(name, sample);
        }
        return catalogue.formatLines(key, args);
    }

    private static TextCatalogue loadUtf8(String json) {
        return TextCatalogueLoader.load(json.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] readEnglishBytes() throws Exception {
        return readResourceBytes(TextCatalogueLoader.ENGLISH_RESOURCE);
    }

    private static byte[] readResourceBytes(String resourcePath) throws Exception {
        try (InputStream stream = TextCatalogueLoader.class.getResourceAsStream(resourcePath)) {
            assertThat(stream).as("Missing resource %s", resourcePath).isNotNull();
            return stream.readAllBytes();
        }
    }

    private static Map<String, String> buildWorstCaseValues() {
        var map = new LinkedHashMap<String, String>();
        map.put("system", "AAAAAAAA");
        map.put("body", "AAAAAAAAA");
        map.put("planet", "AAAAAAAAA");
        map.put("moon", "AAAAAAAAA");
        map.put("longBody", "A".repeat(34));
        map.put("fleet", "A".repeat(17));
        map.put("faction", "A".repeat(12));
        map.put("advisor", "A".repeat(18));
        map.put("developer", "A".repeat(14));
        map.put("product", "A".repeat(16));
        map.put("facility", "A".repeat(14));
        map.put("count", "999");
        map.put("price", "999999");
        map.put("hours", "999");
        map.put("percent", "100");
        map.put("year", "3000");
        map.put("month", "12");
        map.put("day", "31");
        map.put("hour", "23");
        map.put("stop", "5");
        map.put("total", "5");
        map.put("number", "9");
        map.put("slot", "12");
        map.put("used", "999999");
        map.put("cap", "999999");
        map.put("maths", "99");
        map.put("physics", "99");
        map.put("eltec", "99");
        map.put("ai", "99");
        map.put("location", "AAAAAAAA AAAAAAAAA");
        map.put("label", "Destroyer");
        map.put("systems", "Amnesty/Phoenix/Antares/Orionis/Lyrae");
        map.put("reason", "waypoint 5 unavailable");
        map.put("kind", "UNKNOWN");
        map.put("detail", "Detail text");
        map.put("line", "99");
        return Map.copyOf(map);
    }
}
