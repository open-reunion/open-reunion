package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextInterpolator;
import org.openreunion.i18n.TextKey;
import org.openreunion.i18n.TextSlotSpec;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;

class TextCatalogueCharsetGuardrailTest {
    private static final Map<String, String> WORST_CASE_VALUES = buildWorstCaseValues();

    @Test
    @DisplayName(
            "All bundled locale catalogues InGame6x8 entries fit worst-case pixel boxes and render cleanly on both CD and Floppy charsets")
    void verifiesBundledEnglishCatalogueFitsBothCharsets() {
        CharsetGlyphSheet cdSheet = syntheticSheet(true);
        CharsetGlyphSheet floppySheet = syntheticSheet(false);

        for (String locale : TextCatalogueLoader.bundledLocales()) {
            TextCatalogue catalogue = TextCatalogueLoader.loadForLocaleOrFallback(locale);
            assertThat(catalogue.locale()).isEqualTo(locale);
            for (TextKey key : TextKey.values()) {
                if (key.slot() instanceof TextSlotSpec.InGame6x8 box) {
                    List<String> rendered = formatWithWorstCase(catalogue, key);
                    assertFitsBoxAndGlyphs(key, box, rendered, cdSheet, floppySheet);
                }
            }
        }
    }

    @Test
    @DisplayName(
            "Charset guardrail rejects box overflow, Floppy sharp-s 1-to-2 expansion overflow, and unrenderable CD glyphs")
    void detectsBoxOverflowSharpSExpansionAndUnrenderableCdGlyphs() {
        CharsetGlyphSheet cdSheet = syntheticSheet(true);
        CharsetGlyphSheet floppySheet = syntheticSheet(false);

        var statusBox = (TextSlotSpec.InGame6x8) TextKey.CHROME_STATUS_ERROR.slot();
        assertThatThrownBy(() -> assertFitsBoxAndGlyphs(
                        TextKey.CHROME_STATUS_ERROR, statusBox, List.of("12345678901"), cdSheet, floppySheet))
                .isInstanceOf(AssertionError.class);

        String exactWithSharpS = "123456789\u00DF";
        assertThat(CharsetBlitter.normaliseUnicodeForSheet(exactWithSharpS, true))
                .hasSize(statusBox.maxChars());
        assertThat(CharsetBlitter.normaliseUnicodeForSheet(exactWithSharpS, false))
                .hasSize(statusBox.maxChars() + 1);
        assertThatThrownBy(() -> assertFitsBoxAndGlyphs(
                        TextKey.CHROME_STATUS_ERROR, statusBox, List.of(exactWithSharpS), cdSheet, floppySheet))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Floppy");

        for (String badCdLine : List.of("Caf\u00E1", "\u0416")) {
            assertThatThrownBy(() -> assertFitsBoxAndGlyphs(
                            TextKey.CHROME_STATUS_ERROR, statusBox, List.of(badCdLine), cdSheet, floppySheet))
                    .as("Must reject unrenderable CD string '%s'", badCdLine)
                    .isInstanceOf(AssertionError.class)
                    .hasMessageContaining("CD");
        }

        // Multi-line overflow against a single-line box.
        assertThatThrownBy(() -> assertFitsBoxAndGlyphs(
                        TextKey.CHROME_STATUS_ERROR, statusBox, List.of("OK", "EXTRA"), cdSheet, floppySheet))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("maxLines");

        // Floppy sheet must reject unrenderable non-Latin Cyrillic directly.
        assertThat(floppySheet.canRenderUnicodeDirectly('\u0416')).isFalse();
        assertThat(CharsetBlitter.normaliseUnicodeForSheet("\u0416", false)).isEqualTo("\u0416");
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

    private static void assertFitsBoxAndGlyphs(
            TextKey key,
            TextSlotSpec.InGame6x8 box,
            List<String> renderedLines,
            CharsetGlyphSheet cdSheet,
            CharsetGlyphSheet floppySheet) {
        assertThat(renderedLines)
                .as("Key %s line count exceeds maxLines %d", key.id(), box.maxLines())
                .hasSizeLessThanOrEqualTo(box.maxLines());
        for (String line : renderedLines) {
            TextInterpolator.validateSyntax(line);
            String cdLine = CharsetBlitter.normaliseUnicodeForSheet(line, true);
            assertThat(cdLine.length())
                    .as("CD line length for key %s ('%s') exceeds maxChars %d", key.id(), cdLine, box.maxChars())
                    .isLessThanOrEqualTo(box.maxChars());
            for (int i = 0; i < cdLine.length(); i++) {
                char ch = cdLine.charAt(i);
                assertThat(cdSheet.canRenderUnicodeDirectly(ch))
                        .as(
                                "CD CHARSET1.PIC cannot render U+%04X ('%s') in key %s line '%s'",
                                (int) ch, ch, key.id(), cdLine)
                        .isTrue();
            }

            String floppyLine = CharsetBlitter.normaliseUnicodeForSheet(line, false);
            assertThat(floppyLine.length())
                    .as(
                            "Floppy line length for key %s ('%s') exceeds maxChars %d",
                            key.id(), floppyLine, box.maxChars())
                    .isLessThanOrEqualTo(box.maxChars());
            for (int i = 0; i < floppyLine.length(); i++) {
                char ch = floppyLine.charAt(i);
                assertThat(floppySheet.canRenderUnicodeDirectly(ch))
                        .as(
                                "Floppy CHARSET1.PIC cannot render normalised U+%04X ('%s') in key %s line '%s'",
                                (int) ch, ch, key.id(), floppyLine)
                        .isTrue();
            }
        }
    }

    private static CharsetGlyphSheet syntheticSheet(boolean cdLayout) {
        return new CharsetGlyphSheet(
                cdLayout, new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT], "0".repeat(64));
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
