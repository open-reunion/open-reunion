package org.openreunion.io.preferences;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.preferences.ApplicationPreferences;
import org.slf4j.LoggerFactory;

class PreferencesCollaboratorsTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "PreferencesJsonCodec round-trips ApplicationPreferences in memory and produces sanitised single-line failure summaries")
    void codecRoundTripsAndSummarisesFailures() {
        var codec = new PreferencesJsonCodec();
        var prefs = ApplicationPreferences.defaults().withIntroSeen(true).withLanguage("en-classic");
        byte[] encoded = codec.encode(prefs);
        assertThat(codec.decode(encoded)).isEqualTo(prefs);

        // Retired keyBindings error carries concise Jackson-free summary without class metadata or newlines.
        String legacy = new String(encoded, StandardCharsets.UTF_8)
                .replace("\"language\" : \"en-classic\"", "\"keyBindings\" : { },\n  \"language\" : \"en-classic\"");
        assertThatThrownBy(() -> codec.decode(legacy.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(PreferencesException.class, ex -> {
                    assertThat(ex.failureKind()).isEqualTo(PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
                    String summary = PreferencesJsonCodec.summariseFailure(ex);
                    assertThat(summary)
                            .contains("keyBindings")
                            .doesNotContain("(class ")
                            .doesNotContain(" at [")
                            .doesNotContain("\n")
                            .doesNotContain("\r");
                });

        // Control characters in exception messages are replaced with spaces.
        var injected = new PreferencesException("bad\u0000\u001b[31mvalue\nsecond line");
        assertThat(PreferencesJsonCodec.summariseFailure(injected)).isEqualTo("bad  [31mvalue");
    }

    @Test
    @DisplayName("StrictJsonException.conciseMessage compacts Jackson metadata inside io.json")
    void strictJsonConciseMessageStripsJacksonDetails() {
        record SampleDto(String known) {}
        assertThatThrownBy(() -> StrictJson.readStrict(
                        "{\"unknown\":1}", SampleDto.class, JsonBudget.PREFERENCES, NullPolicy.FORBID_ALL))
                .isInstanceOfSatisfying(
                        StrictJsonException.class,
                        ex -> assertThat(ex.conciseMessage())
                                .contains("unknown")
                                .doesNotContain("(class ")
                                .doesNotContain(" at [")
                                .doesNotContain("\n"));
    }

    @Test
    @DisplayName("AtomicPreferencesFile resolves relative parent directory and enforces bounded regular-file reads")
    void atomicFileResolvesRelativeParentAndBoundsReads() throws IOException {
        Path file = tempDir.resolve("nested/prefs.json");
        var atomicFile = new AtomicPreferencesFile(file);
        assertThat(atomicFile.existsNoFollow()).isFalse();
        assertThat(atomicFile.parentDirectory())
                .contains(tempDir.resolve("nested").toAbsolutePath());

        byte[] payload = "hello".getBytes(StandardCharsets.UTF_8);
        atomicFile.writeAtomically(payload);
        assertThat(atomicFile.existsNoFollow()).isTrue();
        assertThat(atomicFile.readBoundedBytes()).isEqualTo(payload);

        var relative = new AtomicPreferencesFile(Path.of("relative-prefs.json"));
        assertThat(relative.parentDirectory())
                .contains(Path.of("relative-prefs.json").toAbsolutePath().getParent());
    }

    @Test
    @DisplayName("InvalidFileQuarantine validates maxBackups and restores quarantined file on best-effort rollback")
    void quarantineValidatesConfigAndRollsBack() throws IOException {
        Clock clock = Clock.fixed(Instant.parse("2026-12-30T08:00:00Z"), ZoneOffset.UTC);
        assertThatThrownBy(() -> new InvalidFileQuarantine(clock, 0)).isInstanceOf(IllegalArgumentException.class);

        Path source = tempDir.resolve("preferences.json");
        Files.writeString(source, "{ invalid }", StandardCharsets.UTF_8);
        var quarantine = new InvalidFileQuarantine(clock, 2);
        Path backup = quarantine.quarantine(source.toAbsolutePath());
        assertThat(source).doesNotExist();
        assertThat(Files.readString(backup, StandardCharsets.UTF_8)).isEqualTo("{ invalid }");

        var primary = new PreferencesException("save failed");
        quarantine.restoreBestEffort(backup, source.toAbsolutePath(), primary);
        assertThat(Files.readString(source, StandardCharsets.UTF_8)).isEqualTo("{ invalid }");
        assertThat(backup).doesNotExist();
    }

    @Test
    @DisplayName(
            "PreferencesWriter enforces write protection structurally and PreferencesPersistence resolves configDirectory for relative paths")
    void writerAndPersistenceEnforceGuardAndConfigDirectory() {
        var saved = new ArrayList<ApplicationPreferences>();
        var backing = new PreferencesPersistence() {
            @Override
            public ApplicationPreferences load() {
                return ApplicationPreferences.defaults();
            }

            @Override
            public void save(ApplicationPreferences preferences) {
                saved.add(preferences);
            }
        };
        var log = LoggerFactory.getLogger(PreferencesCollaboratorsTest.class);
        var writable = PreferencesWriter.direct(backing);
        assertThat(writable.isWritable()).isTrue();
        assertThat(writable.saveIfWritable(ApplicationPreferences.defaults(), "test", log))
                .isTrue();
        assertThat(saved).hasSize(1);

        var readOnly = PreferencesWriter.preservedReadOnly(tempDir);
        assertThat(readOnly.isWritable()).isFalse();
        assertThat(readOnly.configDirectory()).contains(tempDir);
        assertThat(readOnly.saveIfWritable(ApplicationPreferences.defaults(), "test", log))
                .isFalse();
        assertThat(saved).hasSize(1);

        var relativeStore = PreferencesPersistence.forFile(Path.of("preferences.json"));
        assertThat(relativeStore.configDirectory())
                .contains(Path.of("preferences.json").toAbsolutePath().getParent());
        assertThat(PreferencesPersistence.ephemeral().configDirectory()).isEmpty();
    }
}
