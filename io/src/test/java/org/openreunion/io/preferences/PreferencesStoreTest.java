package org.openreunion.io.preferences;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MediaDirectoryPreference;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.preferences.WindowPreferences;

class PreferencesStoreTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Preferences store persists external settings and rejects malformed updates without overwriting")
    void persistsAndValidatesExternalPreferences() throws IOException {
        Path file = tempDir.resolve("config/preferences.json");
        var store = new PreferencesStore(file);
        assertThat(store.load()).isEqualTo(ApplicationPreferences.defaults());

        var mediaDir = tempDir.resolve("media");
        var campaignSelections = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        var updated = new ApplicationPreferences(
                new MediaDirectoryPreference.Remembered(mediaDir),
                new WindowPreferences(1280, 800, true, ScalingMode.PIXEL_ART),
                new AudioPreferences(65, 90, false, AudioPreferences.TRACK_TWO, MusicFormat.FM, true),
                "en",
                campaignSelections,
                false);
        store.save(updated);

        assertThat(store.load()).isEqualTo(updated);
        String savedV1 = Files.readString(file, StandardCharsets.UTF_8);
        assertThat(savedV1).contains("\"schemaVersion\" : 1");
        assertThat(savedV1).contains("\"scalingMode\" : \"pixel-art\"");
        assertThat(savedV1).contains("\"musicTrack\" : 2");
        assertThat(savedV1).contains("\"musicFormat\" : \"fm\"");
        assertThat(savedV1).contains("\"musicDspEnabled\" : true");
        assertThat(savedV1).contains("\"introSeen\" : false");
        assertThat(savedV1).doesNotContain("keyBindings");

        for (ScalingMode mode : ScalingMode.values()) {
            var modePrefs = updated.withWindow(updated.window().withScalingMode(mode));
            store.save(modePrefs);
            assertThat(store.load()).isEqualTo(modePrefs);
        }
        store.save(updated);

        var seen = updated.withIntroSeen(true);
        store.save(seen);
        assertThat(store.load()).isEqualTo(seen);
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).contains("\"introSeen\" : true");

        var stopped = updated.withAudio(updated.audio().withMusicTrack(AudioPreferences.TRACK_STOPPED));
        store.save(stopped);
        assertThat(store.load().audio().musicTrack()).isZero();

        var restored = updated.withAudio(updated.audio().withMusicTrack(AudioPreferences.TRACK_ONE));
        store.save(restored);
        assertThat(store.load()).isEqualTo(restored);

        var editedPrefs = updated.withDefaultImprovements(ImprovementSelections.allOn());
        store.save(editedPrefs);
        assertThat(campaignSelections.bitmask())
                .isNotEqualTo(editedPrefs.defaultImprovements().bitmask());

        String validSnapshot = Files.readString(file, StandardCharsets.UTF_8);
        Path corruptFile = tempDir.resolve("corrupt.json");
        Files.writeString(
                corruptFile,
                validSnapshot.replace("\"language\" : \"en\"", "\"language\" : \"fr\""),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new PreferencesStore(corruptFile).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("language");

        Path unknownFieldFile = tempDir.resolve("unknown-field.json");
        Files.writeString(
                unknownFieldFile, validSnapshot.replace("\"language\"", "\"legacyMode\": true, \"language\""));
        assertThatThrownBy(() -> new PreferencesStore(unknownFieldFile).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("legacyMode");
    }

    @Test
    @DisplayName("Preferences store rejects symlinks, NUL media paths, invalid UTF-8, BOM, and oversized files")
    void rejectsInvalidPathsUtf8BomAndOversizedFiles() throws IOException {
        Path validFile = tempDir.resolve("valid/preferences.json");
        var store = new PreferencesStore(validFile);
        store.save(ApplicationPreferences.defaults());
        byte[] validBytes = Files.readAllBytes(validFile);
        String validSnapshot = new String(validBytes, StandardCharsets.UTF_8);

        Path symlinkFile = tempDir.resolve("symlink-preferences.json");
        Files.createSymbolicLink(symlinkFile, validFile);
        assertThatThrownBy(() -> new PreferencesStore(symlinkFile).load()).isInstanceOf(PreferencesException.class);

        String nulMediaJson = validSnapshot.replace(
                "\"language\" : \"en\"", "\"mediaDirectory\" : \"bad\\u0000path\", \"language\" : \"en\"");
        assertThat(nulMediaJson).isNotEqualTo(validSnapshot);
        Path nulMediaFile = tempDir.resolve("nul-media.json");
        Files.writeString(nulMediaFile, nulMediaJson, StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new PreferencesStore(nulMediaFile).load()).isInstanceOf(PreferencesException.class);

        Path bomFile = tempDir.resolve("bom-preferences.json");
        byte[] withBom = new byte[validBytes.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(validBytes, 0, withBom, 3, validBytes.length);
        Files.write(bomFile, withBom);
        assertThatThrownBy(() -> new PreferencesStore(bomFile).load()).isInstanceOf(PreferencesException.class);

        Path invalidUtf8File = tempDir.resolve("bad-utf8-preferences.json");
        Files.write(invalidUtf8File, new byte[] {'{', '"', 'k', '"', ':', '"', (byte) 0xFF, '"', '}'});
        assertThatThrownBy(() -> new PreferencesStore(invalidUtf8File).load()).isInstanceOf(PreferencesException.class);

        Path oversizedFile = tempDir.resolve("oversized.json");
        Files.write(oversizedFile, new byte[64 * 1024 + 1]);
        assertThatThrownBy(() -> new PreferencesStore(oversizedFile).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("exceeds maximum size");
    }

    @Test
    @DisplayName(
            "Preferences store rejects -0, floating-point scalars, string coercions, duplicate keys, explicit nulls, and trailing tokens")
    void rejectsNonStrictJsonInPreferences() throws IOException {
        Path validFile = tempDir.resolve("strict/preferences.json");
        var store = new PreferencesStore(validFile);
        store.save(ApplicationPreferences.defaults());
        String validSnapshot = Files.readString(validFile, StandardCharsets.UTF_8);

        List<String> strictMutations = List.of(
                validSnapshot.replace("\"musicVolume\" : 80", "\"musicVolume\" : -0"),
                validSnapshot.replace("\"musicVolume\" : 80", "\"musicVolume\" : 80.0"),
                validSnapshot.replace("\"musicVolume\" : 80", "\"musicVolume\" : \"80\""),
                validSnapshot.replace("\"muted\" : false", "\"muted\" : \"false\""),
                validSnapshot.replace("\"musicTrack\" : 1", "\"musicTrack\" : -0"),
                validSnapshot.replace("\"musicTrack\" : 1", "\"musicTrack\" : -1"),
                validSnapshot.replace("\"musicTrack\" : 1", "\"musicTrack\" : 1.0"),
                validSnapshot.replace("\"musicTrack\" : 1", "\"musicTrack\" : \"1\""),
                validSnapshot.replace("\"musicTrack\" : 1", "\"musicTrack\" : true"),
                validSnapshot.replace("\"musicTrack\" : 1", "\"musicTrack\" : 3"),
                validSnapshot.replace("\"musicFormat\" : \"mod\"", "\"musicFormat\" : \"midi\""),
                validSnapshot.replace("\"musicFormat\" : \"mod\"", "\"musicFormat\" : 1"),
                validSnapshot.replace("\"musicDspEnabled\" : true", "\"musicDspEnabled\" : \"false\""),
                validSnapshot.replace("\"musicDspEnabled\" : true", "\"musicDspEnabled\" : 1"),
                validSnapshot.replace("\"musicDspEnabled\" : true", "\"musicDspEnabled\" : null"),
                validSnapshot.replace("\"introSeen\" : false", "\"introSeen\" : \"false\""),
                validSnapshot.replace("\"introSeen\" : false", "\"introSeen\" : 1"),
                validSnapshot.replace("\"introSeen\" : false", "\"introSeen\" : null"),
                validSnapshot.replace("\"scalingMode\" : \"nearest\"", "\"scalingMode\" : \"unknown\""),
                validSnapshot.replace("\"scalingMode\" : \"nearest\"", "\"scalingMode\" : \"crt-royale\""),
                validSnapshot.replace("\"scalingMode\" : \"nearest\"", "\"scalingMode\" : \"\""),
                validSnapshot.replace("\"scalingMode\" : \"nearest\"", "\"scalingMode\" : \" nearest \""),
                validSnapshot.replace("\"scalingMode\" : \"nearest\"", "\"scalingMode\" : \"NEAREST\""),
                validSnapshot.replace("\"scalingMode\" : \"nearest\"", "\"scalingMode\" : 1"),
                validSnapshot.replace("\"scalingMode\" : \"nearest\"", "\"scalingMode\" : null"),
                validSnapshot.replace("\"language\" : \"en\"", "\"language\" : \"en\", \"\\u006canguage\" : \"en\""),
                validSnapshot.replace("\"language\" : \"en\"", "\"mediaDirectory\" : null, \"language\" : \"en\""),
                validSnapshot + " {}");

        for (int i = 0; i < strictMutations.size(); i++) {
            String mutated = strictMutations.get(i);
            assertThat(mutated).isNotEqualTo(validSnapshot);
            Path badFile = tempDir.resolve("strict-bad-" + i + ".json");
            Files.writeString(badFile, mutated, StandardCharsets.UTF_8);
            assertThatThrownBy(() -> new PreferencesStore(badFile).load())
                    .withFailMessage("Expected PreferencesException for case %d", i)
                    .isInstanceOf(PreferencesException.class);
        }
    }

    @Test
    @DisplayName(
            "Ephemeral preferences persistence always loads defaults, accepts saves as no-ops, and rejects null preferences")
    void ephemeralPersistenceLoadsDefaultsAndRejectsNullSave() {
        var ephemeral = PreferencesPersistence.ephemeral();
        assertThat(ephemeral.load()).isEqualTo(ApplicationPreferences.defaults());

        var custom = ApplicationPreferences.defaults()
                .withMediaDirectory(tempDir.resolve("media"))
                .withDefaultImprovements(ImprovementSelections.allOff());
        ephemeral.save(custom);
        assertThat(ephemeral.load()).isEqualTo(ApplicationPreferences.defaults());

        assertThatThrownBy(() -> ephemeral.save(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "Preferences store enforces closed schemaVersion 1 and rejects other versions, missing fields, and unknown keys")
    void enforcesClosedSchemaVersionOneAndRejectsInvalidSchemas() throws IOException {
        Path validFile = tempDir.resolve("v1/preferences.json");
        var store = new PreferencesStore(validFile);
        store.save(ApplicationPreferences.defaults());
        String validJson = Files.readString(validFile, StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertThat(validJson).contains("\"schemaVersion\" : 1");

        for (int badVersion : List.of(0, 2, 3, 4, 5, 6, 99)) {
            Path badFile = tempDir.resolve("bad-version-" + badVersion + ".json");
            Files.writeString(
                    badFile,
                    validJson.replace("\"schemaVersion\" : 1", "\"schemaVersion\" : " + badVersion),
                    StandardCharsets.UTF_8);
            assertThatThrownBy(() -> new PreferencesStore(badFile).load())
                    .as("Reject unsupported schemaVersion %d", badVersion)
                    .isInstanceOf(PreferencesException.class)
                    .hasMessageContaining("schemaVersion");
        }

        Path missingVersion = tempDir.resolve("missing-version.json");
        String missingVersionJson = validJson.replace("  \"schemaVersion\" : 1,\n", "");
        assertThat(missingVersionJson).isNotEqualTo(validJson);
        Files.writeString(missingVersion, missingVersionJson, StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new PreferencesStore(missingVersion).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("schemaVersion");

        Path legacyEmptyKeyBindings = tempDir.resolve("legacy-empty-keybindings.json");
        Files.writeString(
                legacyEmptyKeyBindings,
                validJson.replace("\"language\" : \"en\"", "\"keyBindings\" : { },\n  \"language\" : \"en\""),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new PreferencesStore(legacyEmptyKeyBindings).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("keyBindings");

        Path legacyKeyBindings = tempDir.resolve("legacy-keybindings.json");
        Files.writeString(
                legacyKeyBindings,
                validJson.replace(
                        "\"language\" : \"en\"",
                        "\"keyBindings\" : { \"confirm\" : \"Enter\" },\n  \"language\" : \"en\""),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new PreferencesStore(legacyKeyBindings).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("keyBindings");

        Path unknownTopLevel = tempDir.resolve("unknown-top.json");
        Files.writeString(
                unknownTopLevel,
                validJson.replace("\"language\" : \"en\"", "\"extraKey\" : true,\n  \"language\" : \"en\""),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new PreferencesStore(unknownTopLevel).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("extraKey");

        Path unknownWindow = tempDir.resolve("unknown-window.json");
        Files.writeString(
                unknownWindow,
                validJson.replace("\"maximized\" : false", "\"maximized\" : false,\n    \"fullscreen\" : true"),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new PreferencesStore(unknownWindow).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("fullscreen");

        Path unknownAudio = tempDir.resolve("unknown-audio.json");
        Files.writeString(
                unknownAudio,
                validJson.replace("\"muted\" : false", "\"muted\" : false,\n    \"surround\" : true"),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new PreferencesStore(unknownAudio).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("surround");

        List<String> requiredFieldRemovals = List.of(
                "    \"scalingMode\" : \"nearest\"",
                "    \"musicTrack\" : 1,",
                "    \"musicFormat\" : \"mod\",",
                "    \"musicDspEnabled\" : true",
                "  \"introSeen\" : false",
                "  \"language\" : \"en\",",
                "(?s)  \"improvements\" : \\[.*?\\],\\n");
        for (int i = 0; i < requiredFieldRemovals.size(); i++) {
            String snippet = requiredFieldRemovals.get(i);
            String mutated;
            if (snippet.startsWith("(?s)")) {
                mutated = validJson.replaceFirst(snippet, "");
            } else {
                mutated = validJson.replace(snippet + "\n", "");
                if (mutated.equals(validJson)) {
                    mutated = validJson.replace(snippet + ",\n", "");
                }
            }
            assertThat(mutated)
                    .as("Mutation %d changed JSON for %s", i, snippet)
                    .isNotEqualTo(validJson);
            String finalMutated = mutated.replace(",\n  }", "\n  }").replace(",\n    }", "\n    }");
            Path missingField = tempDir.resolve("missing-field-" + i + ".json");
            Files.writeString(missingField, finalMutated, StandardCharsets.UTF_8);
            assertThatThrownBy(() -> new PreferencesStore(missingField).load())
                    .as("Reject missing required v1 field snippet: %s", snippet.trim())
                    .isInstanceOf(PreferencesException.class);
        }

        // Legacy v1-shaped payload missing musicTrack/musicFormat/musicDspEnabled/introSeen/scalingMode is rejected.
        String oldV1Shape = """
                {
                  "schemaVersion" : 1,
                  "mediaDirectory" : "/tmp/original-reunion",
                  "window" : {
                    "width" : 1280,
                    "height" : 720,
                    "maximized" : true
                  },
                  "audio" : {
                    "musicVolume" : 55,
                    "effectsVolume" : 75,
                    "muted" : false
                  },
                  "language" : "en",
                  "improvements" : [ "improvement.autosave" ]
                }
                """;
        Path oldV1File = tempDir.resolve("old-v1-shape.json");
        Files.writeString(oldV1File, oldV1Shape, StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new PreferencesStore(oldV1File).load()).isInstanceOf(PreferencesException.class);
    }

    @Test
    @DisplayName(
            "Preferences store round-trips every bundled language locale and rejects unsupported languages on save and load")
    void roundTripsBundledLocalesAndRejectsUnsupportedLanguagesOnSaveAndLoad() throws IOException {
        assertThat(TextCatalogueLoader.bundledLocales()).contains("en", "en-classic");

        Path file = tempDir.resolve("locales/preferences.json");
        var store = new PreferencesStore(file);
        for (String locale : TextCatalogueLoader.bundledLocales()) {
            var prefs = ApplicationPreferences.defaults().withLanguage(locale);
            store.save(prefs);
            assertThat(store.load()).isEqualTo(prefs);
            assertThat(Files.readString(file, StandardCharsets.UTF_8)).contains("\"language\" : \"" + locale + "\"");
        }

        // Save en-classic last so subsequent rejected saves prove the existing file is untouched.
        var classic = ApplicationPreferences.defaults().withLanguage("en-classic");
        store.save(classic);

        assertThatThrownBy(() -> store.save(ApplicationPreferences.defaults().withLanguage("fr")))
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("language");
        assertThatThrownBy(() -> store.save(ApplicationPreferences.defaults().withLanguage("EN-CLASSIC")))
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("language");
        assertThat(store.load().language()).isEqualTo("en-classic");

        Path wrongCaseFile = tempDir.resolve("wrong-case-language.json");
        Files.writeString(
                wrongCaseFile,
                Files.readString(file, StandardCharsets.UTF_8)
                        .replace("\"language\" : \"en-classic\"", "\"language\" : \"EN-CLASSIC\""),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new PreferencesStore(wrongCaseFile).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("language");
    }
}
