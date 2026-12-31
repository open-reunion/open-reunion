package org.openreunion.io.preferences;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.GameplayPreferences;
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
        var store = PreferencesStore.create(file);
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
        assertThat(savedV1).contains("\"gameplay\" : {");
        assertThat(savedV1).contains("\"playIntroOnLaunch\" : false");
        assertThat(savedV1).contains("\"classicHeroTransition\" : false");
        assertThat(savedV1).contains("\"classicHeroTransitionSeen\" : false");
        assertThat(savedV1).contains("\"classicToolbarInterlace\" : true");
        assertThat(savedV1).contains("\"classicToolbarPageScroll\" : true");
        assertThat(savedV1).contains("\"classicScreenFades\" : true");
        assertThat(savedV1).doesNotContain("classicScreenTransitions");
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

        var gameplayUpdated = updated.withPlayIntroOnLaunch(true)
                .withClassicHeroTransition(true)
                .withClassicToolbarInterlace(false)
                .withClassicToolbarPageScroll(true)
                .withClassicScreenFades(false);
        store.save(gameplayUpdated);
        assertThat(store.load()).isEqualTo(gameplayUpdated);
        assertThat(store.load().gameplay()).isEqualTo(new GameplayPreferences(true, true, true, false, true, false));

        // Pre-1.0.0 quarantineful schema evolution: retired classicScreenTransitions field is rejected and quarantined.
        String retiredRc6Json = Files.readString(file, StandardCharsets.UTF_8)
                .replaceAll(
                        "\"classicToolbarInterlace\"\\s*:\\s*(?:true|false),\\s*"
                                + "\"classicToolbarPageScroll\"\\s*:\\s*(?:true|false),\\s*"
                                + "\"classicScreenFades\"\\s*:\\s*(?:true|false)",
                        "\"classicScreenTransitions\" : true");
        assertThat(retiredRc6Json).contains("\"classicScreenTransitions\"");
        Path rc6File = tempDir.resolve("rc6-retired-transitions.json");
        Files.writeString(rc6File, retiredRc6Json, StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PreferencesStore.create(rc6File).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("classicScreenTransitions");
        var rc6Report = PreferencesStore.create(rc6File).open();
        assertThat(rc6Report).isInstanceOfSatisfying(PreferencesLoadReport.QuarantinedAndReset.class, q -> {
            assertThat(q.preferences().gameplay()).isEqualTo(GameplayPreferences.DEFAULTS);
            assertThat(q.summaryReason()).contains("classicScreenTransitions");
        });

        // Optional-on-read in schemaVersion 1: existing v1 file omitting "gameplay" loads defaults cleanly.
        String legacyWithoutGameplay =
                Files.readString(file, StandardCharsets.UTF_8).replaceAll(",\\s*\"gameplay\"\\s*:\\s*\\{[^}]*\\}", "");
        assertThat(legacyWithoutGameplay).doesNotContain("\"gameplay\"");
        Path legacyFile = tempDir.resolve("legacy-no-gameplay.json");
        Files.writeString(legacyFile, legacyWithoutGameplay, StandardCharsets.UTF_8);
        var legacyReport = PreferencesStore.create(legacyFile).open();
        assertThat(legacyReport).isInstanceOf(PreferencesLoadReport.Loaded.class);
        assertThat(legacyReport.preferences().gameplay()).isEqualTo(GameplayPreferences.DEFAULTS);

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
        assertThatThrownBy(() -> PreferencesStore.create(corruptFile).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("language");

        Path unknownFieldFile = tempDir.resolve("unknown-field.json");
        Files.writeString(
                unknownFieldFile, validSnapshot.replace("\"language\"", "\"legacyMode\": true, \"language\""));
        assertThatThrownBy(() -> PreferencesStore.create(unknownFieldFile).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("legacyMode");
    }

    @Test
    @DisplayName("Preferences store rejects symlinks, NUL media paths, invalid UTF-8, BOM, and oversized files")
    void rejectsInvalidPathsUtf8BomAndOversizedFiles() throws IOException {
        Path validFile = tempDir.resolve("valid/preferences.json");
        var store = PreferencesStore.create(validFile);
        store.save(ApplicationPreferences.defaults());
        byte[] validBytes = Files.readAllBytes(validFile);
        String validSnapshot = new String(validBytes, StandardCharsets.UTF_8);

        Path symlinkFile = tempDir.resolve("symlink-preferences.json");
        Files.createSymbolicLink(symlinkFile, validFile);
        assertThatThrownBy(() -> PreferencesStore.create(symlinkFile).load()).isInstanceOf(PreferencesException.class);

        String nulMediaJson = validSnapshot.replace(
                "\"language\" : \"en\"", "\"mediaDirectory\" : \"bad\\u0000path\", \"language\" : \"en\"");
        assertThat(nulMediaJson).isNotEqualTo(validSnapshot);
        Path nulMediaFile = tempDir.resolve("nul-media.json");
        Files.writeString(nulMediaFile, nulMediaJson, StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PreferencesStore.create(nulMediaFile).load()).isInstanceOf(PreferencesException.class);

        Path bomFile = tempDir.resolve("bom-preferences.json");
        byte[] withBom = new byte[validBytes.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(validBytes, 0, withBom, 3, validBytes.length);
        Files.write(bomFile, withBom);
        assertThatThrownBy(() -> PreferencesStore.create(bomFile).load()).isInstanceOf(PreferencesException.class);

        Path invalidUtf8File = tempDir.resolve("bad-utf8-preferences.json");
        Files.write(invalidUtf8File, new byte[] {'{', '"', 'k', '"', ':', '"', (byte) 0xFF, '"', '}'});
        assertThatThrownBy(() -> PreferencesStore.create(invalidUtf8File).load())
                .isInstanceOf(PreferencesException.class);

        Path oversizedFile = tempDir.resolve("oversized.json");
        Files.write(oversizedFile, new byte[64 * 1024 + 1]);
        assertThatThrownBy(() -> PreferencesStore.create(oversizedFile).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("exceeds maximum size");
    }

    @Test
    @DisplayName(
            "Preferences store rejects -0, floating-point scalars, string coercions, duplicate keys, explicit nulls, and trailing tokens")
    void rejectsNonStrictJsonInPreferences() throws IOException {
        Path validFile = tempDir.resolve("strict/preferences.json");
        var store = PreferencesStore.create(validFile);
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
                validSnapshot.replace("\"playIntroOnLaunch\" : false", "\"playIntroOnLaunch\" : \"false\""),
                validSnapshot.replace("\"classicHeroTransition\" : false", "\"classicHeroTransition\" : 1"),
                validSnapshot.replace("\"classicHeroTransitionSeen\" : false", "\"classicHeroTransitionSeen\" : null"),
                validSnapshot.replace("\"classicToolbarInterlace\" : true", "\"classicToolbarInterlace\" : null"),
                validSnapshot.replace("\"classicToolbarInterlace\" : true", "\"classicToolbarInterlace\" : 1"),
                validSnapshot.replace("\"classicToolbarInterlace\" : true", "\"classicToolbarInterlace\" : \"true\""),
                validSnapshot.replace("\"classicToolbarPageScroll\" : true", "\"classicToolbarPageScroll\" : null"),
                validSnapshot.replace("\"classicToolbarPageScroll\" : true", "\"classicToolbarPageScroll\" : 1"),
                validSnapshot.replace("\"classicToolbarPageScroll\" : true", "\"classicToolbarPageScroll\" : \"true\""),
                validSnapshot.replace("\"classicScreenFades\" : true", "\"classicScreenFades\" : null"),
                validSnapshot.replace("\"classicScreenFades\" : true", "\"classicScreenFades\" : 1"),
                validSnapshot.replace("\"classicScreenFades\" : true", "\"classicScreenFades\" : \"true\""),
                validSnapshot.replaceAll("\"gameplay\"\\s*:\\s*\\{[^}]*\\}", "\"gameplay\" : null"),
                validSnapshot.replaceAll("\"gameplay\"\\s*:\\s*\\{[^}]*\\}", "\"gameplay\" : { }"),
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
            assertThatThrownBy(() -> PreferencesStore.create(badFile).load())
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
        var store = PreferencesStore.create(validFile);
        store.save(ApplicationPreferences.defaults());
        String validJson = Files.readString(validFile, StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertThat(validJson).contains("\"schemaVersion\" : 1");

        for (int badVersion : List.of(0, 2, 3, 4, 5, 6, 99)) {
            Path badFile = tempDir.resolve("bad-version-" + badVersion + ".json");
            Files.writeString(
                    badFile,
                    validJson.replace("\"schemaVersion\" : 1", "\"schemaVersion\" : " + badVersion),
                    StandardCharsets.UTF_8);
            assertThatThrownBy(() -> PreferencesStore.create(badFile).load())
                    .as("Reject unsupported schemaVersion %d", badVersion)
                    .isInstanceOf(PreferencesException.class)
                    .hasMessageContaining("schemaVersion");
        }

        Path missingVersion = tempDir.resolve("missing-version.json");
        String missingVersionJson = validJson.replace("  \"schemaVersion\" : 1,\n", "");
        assertThat(missingVersionJson).isNotEqualTo(validJson);
        Files.writeString(missingVersion, missingVersionJson, StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PreferencesStore.create(missingVersion).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("schemaVersion");

        Path legacyEmptyKeyBindings = tempDir.resolve("legacy-empty-keybindings.json");
        Files.writeString(
                legacyEmptyKeyBindings,
                validJson.replace("\"language\" : \"en\"", "\"keyBindings\" : { },\n  \"language\" : \"en\""),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PreferencesStore.create(legacyEmptyKeyBindings).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("keyBindings");

        Path legacyKeyBindings = tempDir.resolve("legacy-keybindings.json");
        Files.writeString(
                legacyKeyBindings,
                validJson.replace(
                        "\"language\" : \"en\"",
                        "\"keyBindings\" : { \"confirm\" : \"Enter\" },\n  \"language\" : \"en\""),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PreferencesStore.create(legacyKeyBindings).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("keyBindings");

        Path unknownTopLevel = tempDir.resolve("unknown-top.json");
        Files.writeString(
                unknownTopLevel,
                validJson.replace("\"language\" : \"en\"", "\"extraKey\" : true,\n  \"language\" : \"en\""),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PreferencesStore.create(unknownTopLevel).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("extraKey");

        Path unknownWindow = tempDir.resolve("unknown-window.json");
        Files.writeString(
                unknownWindow,
                validJson.replace("\"maximized\" : false", "\"maximized\" : false,\n    \"fullscreen\" : true"),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PreferencesStore.create(unknownWindow).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("fullscreen");

        Path unknownAudio = tempDir.resolve("unknown-audio.json");
        Files.writeString(
                unknownAudio,
                validJson.replace("\"muted\" : false", "\"muted\" : false,\n    \"surround\" : true"),
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PreferencesStore.create(unknownAudio).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("surround");

        List<String> requiredFieldRemovals = List.of(
                "    \"scalingMode\" : \"nearest\"",
                "    \"musicTrack\" : 1,",
                "    \"musicFormat\" : \"mod\",",
                "    \"musicDspEnabled\" : true",
                "  \"introSeen\" : false,",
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
            assertThatThrownBy(() -> PreferencesStore.create(missingField).load())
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
        assertThatThrownBy(() -> PreferencesStore.create(oldV1File).load()).isInstanceOf(PreferencesException.class);
    }

    @Test
    @DisplayName(
            "Preferences store round-trips every bundled language locale and rejects unsupported languages on save and load")
    void roundTripsBundledLocalesAndRejectsUnsupportedLanguagesOnSaveAndLoad() throws IOException {
        assertThat(TextCatalogueLoader.bundledLocales()).contains("en", "en-classic");

        Path file = tempDir.resolve("locales/preferences.json");
        var store = PreferencesStore.create(file);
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
        assertThatThrownBy(() -> PreferencesStore.create(wrongCaseFile).load())
                .isInstanceOf(PreferencesException.class)
                .hasMessageContaining("language");
    }

    @Test
    @DisplayName(
            "loadWithRecovery quarantines invalid regular files verbatim, writes defaults immediately, and leaves load() read-only")
    void loadWithRecoveryQuarantinesInvalidRegularFilesAndResetsDefaults() throws IOException {
        Path configDir = tempDir.resolve("recovery");
        Files.createDirectories(configDir);
        Path file = configDir.resolve("preferences.json");
        Clock t1 = Clock.fixed(Instant.parse("2026-12-30T05:30:00Z"), ZoneOffset.UTC);
        var store = PreferencesStore.create(file, t1);

        // Clean missing file returns Loaded(defaults) without creating a file.
        assertThat(store.open()).isInstanceOfSatisfying(PreferencesLoadReport.Loaded.class, loaded -> {
            assertThat(loaded.preferences()).isEqualTo(ApplicationPreferences.defaults());
            assertThat(loaded.writer().isWritable()).isTrue();
            assertThat(loaded.warningBannerKey()).isEmpty();
        });
        assertThat(file).doesNotExist();

        // Legacy keyBindings regular file is rejected by read-only load() and quarantined by open().
        store.save(ApplicationPreferences.defaults());
        String legacyKeyBindings = Files.readString(file, StandardCharsets.UTF_8)
                .replace("\"language\" : \"en\"", "\"keyBindings\" : { },\n  \"language\" : \"en\"");
        Files.writeString(file, legacyKeyBindings, StandardCharsets.UTF_8);

        assertThatThrownBy(store::load)
                .isInstanceOfSatisfying(
                        PreferencesException.class,
                        ex -> assertThat(ex.failureKind())
                                .isEqualTo(PreferencesException.FailureKind.CONTENT_OR_SCHEMA));
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(legacyKeyBindings);
        assertThat(listInvalidBackups(configDir)).isEmpty();

        PreferencesLoadReport legacyOutcome = store.open();
        assertThat(legacyOutcome).isInstanceOfSatisfying(PreferencesLoadReport.QuarantinedAndReset.class, q -> {
            assertThat(q.preferences()).isEqualTo(ApplicationPreferences.defaults());
            assertThat(q.writer().isWritable()).isTrue();
            assertThat(q.backupFileName()).isEqualTo("preferences.json.invalid-20261230T053000Z");
            assertThat(q.summaryReason()).contains("keyBindings").doesNotContain("(class ");
            assertThat(q.warningBannerKey()).contains(TextKey.PLATFORM_PREFS_QUARANTINED_WARNING);
            assertThat(q.cause().failureKind()).isEqualTo(PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
        });
        assertThat(Files.readString(
                        configDir.resolve("preferences.json.invalid-20261230T053000Z"), StandardCharsets.UTF_8))
                .isEqualTo(legacyKeyBindings);
        assertThat(store.load()).isEqualTo(ApplicationPreferences.defaults());

        // Malformed JSON, unsupported schemaVersion, and oversized regular files all quarantine cleanly.
        Clock t2 = Clock.fixed(Instant.parse("2026-12-30T05:31:00Z"), ZoneOffset.UTC);
        String malformed = "{ broken json";
        Files.writeString(file, malformed, StandardCharsets.UTF_8);
        assertThat(PreferencesStore.create(file, t2).open())
                .isInstanceOfSatisfying(
                        PreferencesLoadReport.QuarantinedAndReset.class,
                        q -> assertThat(q.backupFileName()).isEqualTo("preferences.json.invalid-20261230T053100Z"));
        assertThat(Files.readString(
                        configDir.resolve("preferences.json.invalid-20261230T053100Z"), StandardCharsets.UTF_8))
                .isEqualTo(malformed);

        Clock t3 = Clock.fixed(Instant.parse("2026-12-30T05:32:00Z"), ZoneOffset.UTC);
        String oversized = "x".repeat(AtomicPreferencesFile.MAX_PREFERENCES_BYTES + 16);
        Files.writeString(file, oversized, StandardCharsets.UTF_8);
        assertThat(PreferencesStore.create(file, t3).open())
                .isInstanceOfSatisfying(
                        PreferencesLoadReport.QuarantinedAndReset.class,
                        q -> assertThat(q.backupFileName()).isEqualTo("preferences.json.invalid-20261230T053200Z"));
        assertThat(Files.size(configDir.resolve("preferences.json.invalid-20261230T053200Z")))
                .isEqualTo(oversized.length());
        assertThat(store.load()).isEqualTo(ApplicationPreferences.defaults());
    }

    @Test
    @DisplayName(
            "open resolves same-second collisions without clobbering, caps backups at 3, pins new backup on clock skew, and ignores unrelated files or symlinks")
    void loadWithRecoveryHandlesCollisionsRetentionAndClockSkew() throws IOException {
        Path configDir = tempDir.resolve("retention");
        Files.createDirectories(configDir);
        Path file = configDir.resolve("preferences.json");

        Path unrelated = configDir.resolve("preferences.json.invalid-notes.txt");
        Files.writeString(unrelated, "keep me", StandardCharsets.UTF_8);
        Path symlinkTarget = tempDir.resolve("external-target.json");
        Files.writeString(symlinkTarget, "external", StandardCharsets.UTF_8);
        Path symlinkBackup = configDir.resolve("preferences.json.invalid-20200101T000000Z");
        boolean symlinkCreated = false;
        try {
            Files.createSymbolicLink(symlinkBackup, symlinkTarget);
            symlinkCreated = true;
        } catch (UnsupportedOperationException | IOException _) {
            // Symlinks unavailable on host filesystem.
        }

        // Three collisions within the exact same second produce base, -1, -2 without overwriting.
        Clock sameSecond = Clock.fixed(Instant.parse("2026-12-30T06:00:00Z"), ZoneOffset.UTC);
        var sameSecondStore = PreferencesStore.create(file, sameSecond);
        for (int i = 0; i < 3; i++) {
            Files.writeString(file, "{ bad-" + i, StandardCharsets.UTF_8);
            var outcome = sameSecondStore.open();
            assertThat(outcome).isInstanceOf(PreferencesLoadReport.QuarantinedAndReset.class);
        }
        assertThat(Files.readString(
                        configDir.resolve("preferences.json.invalid-20261230T060000Z"), StandardCharsets.UTF_8))
                .isEqualTo("{ bad-0");
        assertThat(Files.readString(
                        configDir.resolve("preferences.json.invalid-20261230T060000Z-1"), StandardCharsets.UTF_8))
                .isEqualTo("{ bad-1");
        assertThat(Files.readString(
                        configDir.resolve("preferences.json.invalid-20261230T060000Z-2"), StandardCharsets.UTF_8))
                .isEqualTo("{ bad-2");

        // Fourth and fifth invalid files at later timestamps prune oldest regular backups down to 3.
        Files.writeString(file, "{ bad-3", StandardCharsets.UTF_8);
        PreferencesStore.create(file, Clock.fixed(Instant.parse("2026-12-30T06:01:00Z"), ZoneOffset.UTC))
                .open();
        Files.writeString(file, "{ bad-4", StandardCharsets.UTF_8);
        PreferencesStore.create(file, Clock.fixed(Instant.parse("2026-12-30T06:02:00Z"), ZoneOffset.UTC))
                .open();

        List<String> kept = listInvalidBackups(configDir).stream()
                .filter(p -> !Files.isSymbolicLink(p))
                .map(p -> p.getFileName().toString())
                .sorted()
                .toList();
        assertThat(kept)
                .hasSize(InvalidFileQuarantine.MAX_INVALID_BACKUPS)
                .containsExactly(
                        "preferences.json.invalid-20261230T060000Z-2",
                        "preferences.json.invalid-20261230T060100Z",
                        "preferences.json.invalid-20261230T060200Z");

        // Backward clock jump pins the newly created backup rather than immediately deleting it.
        Files.writeString(file, "{ bad-skew", StandardCharsets.UTF_8);
        var skewOutcome = PreferencesStore.create(
                        file, Clock.fixed(Instant.parse("2025-01-01T00:00:00Z"), ZoneOffset.UTC))
                .open();
        assertThat(skewOutcome).isInstanceOf(PreferencesLoadReport.QuarantinedAndReset.class);
        List<String> keptAfterSkew = listInvalidBackups(configDir).stream()
                .filter(p -> !Files.isSymbolicLink(p))
                .map(p -> p.getFileName().toString())
                .sorted()
                .toList();
        assertThat(keptAfterSkew)
                .hasSize(InvalidFileQuarantine.MAX_INVALID_BACKUPS)
                .containsExactly(
                        "preferences.json.invalid-20250101T000000Z",
                        "preferences.json.invalid-20261230T060100Z",
                        "preferences.json.invalid-20261230T060200Z");

        // Unrelated file and symlink backup were never touched.
        assertThat(Files.readString(unrelated, StandardCharsets.UTF_8)).isEqualTo("keep me");
        if (symlinkCreated) {
            assertThat(Files.isSymbolicLink(symlinkBackup)).isTrue();
            assertThat(Files.readString(symlinkTarget, StandardCharsets.UTF_8)).isEqualTo("external");
        }
    }

    @Test
    @DisplayName("open preserves symlinks, directories, and files in unwritable directories without modifying them")
    void loadWithRecoveryPreservesNonRegularAndUnwritablePaths() throws IOException {
        Clock clock = Clock.fixed(Instant.parse("2026-12-30T07:00:00Z"), ZoneOffset.UTC);

        // Directory at preferences path.
        Path dirPath = tempDir.resolve("dir-prefs.json");
        Files.createDirectories(dirPath);
        assertThat(PreferencesStore.create(dirPath, clock).open())
                .isInstanceOfSatisfying(PreferencesLoadReport.UnreadablePreserved.class, u -> {
                    assertThat(u.writer().isWritable()).isFalse();
                    assertThat(u.warningBannerKey()).contains(TextKey.PLATFORM_PREFS_LOAD_WARNING);
                    assertThat(u.cause().failureKind()).isEqualTo(PreferencesException.FailureKind.NON_REGULAR_FILE);
                });
        assertThat(Files.isDirectory(dirPath)).isTrue();

        // Symlink at preferences path pointing to invalid JSON must stay untouched.
        Path target = tempDir.resolve("real-prefs.json");
        Files.writeString(target, "{ broken }", StandardCharsets.UTF_8);
        Path linkPath = tempDir.resolve("link-prefs.json");
        boolean linkCreated = false;
        try {
            Files.createSymbolicLink(linkPath, target);
            linkCreated = true;
        } catch (UnsupportedOperationException | IOException _) {
            // Symlinks unavailable on host filesystem.
        }
        if (linkCreated) {
            assertThat(PreferencesStore.create(linkPath, clock).open())
                    .isInstanceOfSatisfying(PreferencesLoadReport.UnreadablePreserved.class, u -> {
                        assertThat(u.writer().isWritable()).isFalse();
                        assertThat(u.cause().failureKind())
                                .isEqualTo(PreferencesException.FailureKind.NON_REGULAR_FILE);
                    });
            assertThat(Files.isSymbolicLink(linkPath)).isTrue();
            assertThat(Files.readString(target, StandardCharsets.UTF_8)).isEqualTo("{ broken }");
        }

        // Read-only parent directory (POSIX) must fail closed and leave original file intact.
        Path roDir = tempDir.resolve("readonly");
        Files.createDirectories(roDir);
        Path roFile = roDir.resolve("preferences.json");
        Files.writeString(roFile, "{ broken }", StandardCharsets.UTF_8);
        boolean madeReadOnly = roDir.toFile().setWritable(false);
        Assumptions.assumeTrue(madeReadOnly && !Files.isWritable(roDir), "Host allows writing despite chmod -w");
        try {
            assertThat(PreferencesStore.create(roFile, clock).open())
                    .isInstanceOfSatisfying(
                            PreferencesLoadReport.UnreadablePreserved.class,
                            u -> assertThat(u.writer().isWritable()).isFalse());
            assertThat(Files.readString(roFile, StandardCharsets.UTF_8)).isEqualTo("{ broken }");
            assertThat(listInvalidBackups(roDir)).isEmpty();
        } finally {
            roDir.toFile().setWritable(true);
        }
    }

    @Test
    @DisplayName("PreferencesLoadReport validates invariants on QuarantinedAndReset and UnreadablePreserved")
    void quarantinedOutcomeRejectsUnsafeBackupFileNames() {
        var cause = new PreferencesException("invalid");
        var prefs = ApplicationPreferences.defaults();
        var readOnly = PreferencesWriter.preservedReadOnly();
        var writable = PreferencesWriter.direct(PreferencesPersistence.ephemeral());
        assertThatThrownBy(() -> new PreferencesLoadReport.QuarantinedAndReset(prefs, writable, " ", "reason", cause))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PreferencesLoadReport.QuarantinedAndReset(
                        prefs, writable, "sub/backup.json", "reason", cause))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PreferencesLoadReport.QuarantinedAndReset(
                        prefs, writable, "sub\\backup.json", "reason", cause))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PreferencesLoadReport.QuarantinedAndReset(
                        prefs, writable, "preferences.json.invalid-20261230T053000Z", " ", cause))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PreferencesLoadReport.QuarantinedAndReset(
                        prefs, readOnly, "preferences.json.invalid-20261230T053000Z", "reason", cause))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PreferencesLoadReport.UnreadablePreserved(prefs, writable, cause))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new PreferencesLoadReport.UnreadablePreserved(prefs, readOnly, cause)
                        .writer()
                        .isWritable())
                .isFalse();
    }

    private static List<Path> listInvalidBackups(Path directory) throws IOException {
        try (Stream<Path> stream = Files.list(directory)) {
            return stream.filter(p -> p.getFileName().toString().startsWith("preferences.json.invalid-"))
                    .filter(p -> !p.getFileName().toString().endsWith(".txt"))
                    .filter(p -> Files.exists(p, LinkOption.NOFOLLOW_LINKS))
                    .toList();
        }
    }
}
