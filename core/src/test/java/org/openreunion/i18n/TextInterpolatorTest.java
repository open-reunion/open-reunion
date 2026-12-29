package org.openreunion.i18n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TextInterpolatorTest {

    @Test
    @DisplayName("Interpolator replaces reordered and repeated placeholders literally without escaping apostrophes")
    void interpolatesReorderedRepeatedAndLiteralPunctuation() {
        String template = "It's {fleet} heading to {body} (again: {fleet}) — don't miss '{stop}'!";
        Set<String> placeholders = TextInterpolator.extractPlaceholders(template);
        assertThat(placeholders).containsExactly("fleet", "body", "stop");

        String result =
                TextInterpolator.interpolate(template, Map.of("body", "Apollo", "fleet", "Trade 1", "stop", "{body}"));
        assertThat(result).isEqualTo("It's Trade 1 heading to Apollo (again: Trade 1) — don't miss '{body}'!");
    }

    @Test
    @DisplayName("Interpolator rejects missing, unexpected, and null placeholder arguments")
    void rejectsMismatchedOrNullArguments() {
        assertThatThrownBy(() -> TextInterpolator.interpolate("Hello {fleet}", Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TextInterpolator.interpolate("Hello {fleet}", Map.of("fleet", "A", "extra", "B")))
                .isInstanceOf(IllegalArgumentException.class);
        var mapWithNull = new HashMap<String, Object>();
        mapWithNull.put("fleet", null);
        assertThatThrownBy(() -> TextInterpolator.interpolate("Hello {fleet}", mapWithNull))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest(name = "Rejects malformed placeholder syntax: {0}")
    @ValueSource(strings = {"{unclosed", "stray}", "{}", "{1bad}", "{a-b}", "{a{b}}", "ok {good} bad}"})
    @DisplayName("Interpolator rejects malformed placeholder braces and identifiers")
    void rejectsMalformedPlaceholderSyntax(String template) {
        assertThatThrownBy(() -> TextInterpolator.validateSyntax(template))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TextInterpolator.extractPlaceholders(template))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("LocalisedText preserves typed Plain, Entry, Plural, and Sequence structures with sorted args")
    void buildsTypedLocalisedTextStructuresAndRejectsInvalidArguments() {
        LocalisedText entry = LocalisedText.of(
                TextKey.NOTICE_FLEET_ARRIVED, Map.of("fleet", "Alpha:1&2=50%", "body", "New Earth — öäüß"));
        assertThat(entry).isInstanceOfSatisfying(LocalisedText.Entry.class, e -> {
            assertThat(e.key()).isEqualTo(TextKey.NOTICE_FLEET_ARRIVED);
            assertThat(e.arguments())
                    .containsExactly(
                            Map.entry("body", new LocalisedText.Plain("New Earth — öäüß")),
                            Map.entry("fleet", new LocalisedText.Plain("Alpha:1&2=50%")));
        });

        LocalisedText pluralOne = LocalisedText.plural(
                TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE, TextKey.PLANET_INFO_RIGHT_MINER_STATION_OTHER, 1);
        LocalisedText pluralMany = LocalisedText.plural(
                TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE, TextKey.PLANET_INFO_RIGHT_MINER_STATION_OTHER, 3);
        assertThat(pluralOne).isInstanceOf(LocalisedText.Plural.class);
        assertThat(pluralMany).isInstanceOf(LocalisedText.Plural.class);

        LocalisedText sequence = LocalisedText.sequence(List.of(
                entry, LocalisedText.NONE, pluralOne, pluralMany, LocalisedText.of(TextKey.CHROME_STATUS_ERROR)));
        assertThat(sequence)
                .isInstanceOfSatisfying(
                        LocalisedText.Sequence.class,
                        seq -> assertThat(seq.items()).hasSize(5));

        assertThat(LocalisedText.plain("")).isSameAs(LocalisedText.NONE);
        assertThat(LocalisedText.plain("Apollo")).isEqualTo(new LocalisedText.Plain("Apollo"));
        assertThatThrownBy(() -> LocalisedText.of(TextKey.NOTICE_FLEET_ARRIVED, Map.of("fleet", "OnlyOne")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LocalisedText.of(TextKey.CHROME_STATUS_ERROR, Map.of("extra", "1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LocalisedText.Plain(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("TextCatalogue supports .one/.other plural selection, multi-line subsets, unique chars, and keyEcho")
    void formatsPluralMultilineUniqueCharsAndKeyEcho() {
        var entries = new EnumMap<TextKey, List<String>>(TextKey.class);
        for (TextKey key : TextKey.values()) {
            entries.put(key, syntheticTemplate(key));
        }
        entries.put(TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE, List.of("Miner Station"));
        entries.put(TextKey.PLANET_INFO_RIGHT_MINER_STATION_OTHER, List.of("Miner Station x{count}"));
        entries.put(TextKey.NOTICE_ATTACK_COLONY, List.of("Attack!", "By {faction}", "At {longBody}"));

        TextCatalogue catalogue = TextCatalogue.of("en", entries);
        assertThat(catalogue.formatPlural(
                        TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE, TextKey.PLANET_INFO_RIGHT_MINER_STATION_OTHER, 1))
                .isEqualTo("Miner Station");
        assertThat(catalogue.formatPlural(
                        TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE, TextKey.PLANET_INFO_RIGHT_MINER_STATION_OTHER, 0))
                .isEqualTo("Miner Station x0");
        assertThat(catalogue.formatPlural(
                        TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE, TextKey.PLANET_INFO_RIGHT_MINER_STATION_OTHER, 4))
                .isEqualTo("Miner Station x4");

        assertThat(catalogue.formatLines(
                        TextKey.NOTICE_ATTACK_COLONY, Map.of("faction", "Kalls", "longBody", "Amnesty P5")))
                .containsExactly("Attack!", "By Kalls", "At Amnesty P5");
        assertThatThrownBy(() -> catalogue.get(TextKey.NOTICE_ATTACK_COLONY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(catalogue.uniqueCharacters()).contains("M", "x", "!");

        TextCatalogue echo = TextCatalogue.keyEcho();
        assertThat(echo.get(TextKey.CMD_EXIT_TO_DOS)).isEqualTo("cmd.exit-to-dos");
        assertThat(echo.format(TextKey.NOTICE_FLEET_ARRIVED, Map.of("fleet", "F1", "body", "B1")))
                .isEqualTo("notice.fleet_arrived[body=B1,fleet=F1]");
        assertThat(echo.format(LocalisedText.NONE)).isEmpty();
        assertThat(echo.format(new LocalisedText.Plain("Apollo"))).isEqualTo("Apollo");
    }

    @Test
    @DisplayName("TextCatalogue recursively formats nested LocalisedText arguments for single-line and multi-line keys")
    void formatsNestedLocalisedTextInArguments() {
        var entries = new EnumMap<TextKey, List<String>>(TextKey.class);
        for (TextKey key : TextKey.values()) {
            entries.put(key, syntheticTemplate(key));
        }
        entries.put(TextKey.FACTION_PLURAL_MORGRUL, List.of("The Morgruls"));
        entries.put(TextKey.SPY_SHIP_LABEL_DESTROYER, List.of("Destroyer"));
        entries.put(TextKey.SPY_UNIT_COUNT_LINE, List.of("{label}: {count}"));
        entries.put(TextKey.NOTICE_ATTACK_COLONY, List.of("Attack!", "By {faction}", "At {longBody}"));
        entries.put(TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE, List.of("Miner Station"));
        entries.put(TextKey.PLANET_INFO_RIGHT_MINER_STATION_OTHER, List.of("Miner Station x{count}"));

        TextCatalogue catalogue = TextCatalogue.of("en", entries);

        LocalisedText faction = LocalisedText.of(TextKey.FACTION_PLURAL_MORGRUL);
        assertThat(catalogue.formatLines(
                        TextKey.NOTICE_ATTACK_COLONY, Map.of("faction", faction, "longBody", "Amnesty P5")))
                .containsExactly("Attack!", "By The Morgruls", "At Amnesty P5");

        LocalisedText label = LocalisedText.of(TextKey.SPY_SHIP_LABEL_DESTROYER);
        LocalisedText unitLine = LocalisedText.of(TextKey.SPY_UNIT_COUNT_LINE, Map.of("label", label, "count", 3));
        assertThat(catalogue.format(unitLine)).isEqualTo("Destroyer: 3");

        LocalisedText plural = LocalisedText.plural(
                TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE,
                TextKey.PLANET_INFO_RIGHT_MINER_STATION_OTHER,
                2,
                Map.of());
        assertThat(catalogue.format(TextKey.SPY_UNIT_COUNT_LINE, Map.of("label", plural, "count", 1)))
                .isEqualTo("Miner Station x2: 1");

        TextCatalogue echo = TextCatalogue.keyEcho();
        assertThat(echo.format(unitLine)).isEqualTo("spy.unit_count_line[count=3,label=spy.ship_label.destroyer]");
    }

    @Test
    @DisplayName(
            "TextCatalogue caps recursive Sequence and argument nesting depth and rejects extraneous catalogue keys")
    void capsRecursiveDepthAndRejectsExtraKeys() {
        var entries = new EnumMap<TextKey, List<String>>(TextKey.class);
        for (TextKey key : TextKey.values()) {
            entries.put(key, syntheticTemplate(key));
        }
        entries.put(TextKey.CHROME_STATUS_ERROR, List.of("ERR"));
        entries.put(TextKey.SPY_UNIT_COUNT_LINE, List.of("{label}:{count}"));
        TextCatalogue catalogue = TextCatalogue.of("en", entries);

        // Build a 10-level nested Sequence (> MAX_NESTING_DEPTH = 8).
        LocalisedText nestedSeq = LocalisedText.of(TextKey.CHROME_STATUS_ERROR);
        for (int i = 0; i < 10; i++) {
            nestedSeq = LocalisedText.sequence(List.of(nestedSeq));
        }
        assertThat(catalogue.format(nestedSeq)).isEmpty();
        assertThat(catalogue.formatLines(nestedSeq)).isEmpty();

        // Build a 10-level nested Entry argument chain through SPY_UNIT_COUNT_LINE.label.
        LocalisedText chain = LocalisedText.of(TextKey.CHROME_STATUS_ERROR);
        for (int i = 0; i < 10; i++) {
            chain = LocalisedText.of(TextKey.SPY_UNIT_COUNT_LINE, Map.of("label", chain, "count", i));
        }
        String formatted = catalogue.format(TextKey.SPY_UNIT_COUNT_LINE, Map.of("label", chain, "count", "X"));
        assertThat(formatted).endsWith(":X").doesNotContain("ERR");

        var withNullKey = new HashMap<TextKey, List<String>>(entries);
        withNullKey.put(null, List.of("EXTRA"));
        assertThatThrownBy(() -> TextCatalogue.of("en", withNullKey)).isInstanceOf(IllegalArgumentException.class);
    }

    private static List<String> syntheticTemplate(TextKey key) {
        if (key.placeholders().isEmpty()) {
            return List.of(key.id());
        }
        var sb = new StringBuilder();
        for (String name : key.placeholders()) {
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append('{').append(name).append('}');
        }
        return List.of(sb.toString());
    }
}
