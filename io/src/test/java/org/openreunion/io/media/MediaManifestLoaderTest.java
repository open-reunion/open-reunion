package org.openreunion.io.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.asset.MediaAssetPaths;

class MediaManifestLoaderTest {
    private static final String BASE_RESOURCE = "/org/openreunion/media/base.json";
    private static final String FLOPPY_RESOURCE = "/org/openreunion/media/editions/english-floppy.json";
    private static final String CD_RESOURCE = "/org/openreunion/media/editions/english-cd.json";

    private static final String CHARSET_PATH = "GRAFIKA/CHARSET1.PIC";
    private static final String FLOPPY_CHARSET_SHA256 =
            "6028aae336d26d5b955e3136934d725e9ca2592c76a4a6302c612af459d464d8";
    private static final String CD_CHARSET_SHA256 = "e608f0cb25c83849ba1eae10feb4ccc80a18aa90260dc446536632c6a667c820";

    @Test
    @DisplayName(
            "loadDefault caches the immutable 867-member dual-edition playable-complete rev 2 recipe with edition-specific CHARSET1.PIC")
    void loadsAndCachesDefaultDualEditionManifest() {
        MediaRecipe first = MediaManifestLoader.loadDefault();
        MediaRecipe second = MediaManifestLoader.loadDefault();

        assertThat(second).isSameAs(first);
        assertThat(first.recipeId()).isEqualTo("playable-complete");
        assertThat(first.recipeRevision()).isEqualTo(2);
        assertThat(first.maxTraversalEntries()).isEqualTo(MediaRecipe.MAX_TRAVERSAL_ENTRIES);
        assertThat(first.editionVariants())
                .extracting(MediaRecipe.EditionVariant::editionLabel)
                .containsExactly(MediaRecipe.ENGLISH_FLOPPY_EDITION, MediaRecipe.ENGLISH_CD_EDITION);

        for (MediaRecipe.EditionVariant variant : first.editionVariants()) {
            assertThat(variant.requiredMembers())
                    .hasSize(MediaAssetPaths.allPlayableComplete().size());
            assertThatThrownBy(() -> variant.requiredMembers().clear())
                    .isInstanceOf(UnsupportedOperationException.class);
        }

        assertThat(first.editionVariants().getFirst().requiredMembers()).anySatisfy(member -> {
            assertThat(member.canonicalRelativePath()).isEqualTo(CHARSET_PATH);
            assertThat(member.role()).isEqualTo("font.charset-one");
            assertThat(member.expectedBytes()).isEqualTo(3_173L);
            assertThat(member.expectedSha256()).isEqualTo(FLOPPY_CHARSET_SHA256);
        });
        assertThat(first.editionVariants().getLast().requiredMembers()).anySatisfy(member -> {
            assertThat(member.canonicalRelativePath()).isEqualTo(CHARSET_PATH);
            assertThat(member.role()).isEqualTo("font.charset-one");
            assertThat(member.expectedBytes()).isEqualTo(3_985L);
            assertThat(member.expectedSha256()).isEqualTo(CD_CHARSET_SHA256);
        });
    }

    @Test
    @DisplayName("String and byte[] load overloads apply edition overrides and additions accurately")
    void supportsOverridesAndAdditionsAcrossStringAndByteOverloads() throws IOException {
        String baseJson = readResource(BASE_RESOURCE);
        String floppyJson = readResource(FLOPPY_RESOURCE);
        String cdJson = readResource(CD_RESOURCE);

        // Split one member out of base.json into edition additions so both overrides and additions are exercised.
        String removedMemberObject = """
                {
                  "role": "data.initial-facilities",
                  "path": "SAVE/INIT",
                  "bytes": 14002,
                  "sha256": "a643823bf57c28de54a211079b9e0e6dc5725e9469e57439977ee579fcc8f069"
                }""";
        String baseWithoutInit = removeMemberJson(baseJson, "SAVE/INIT");
        String floppyWithAddition =
                floppyJson.replace("\"additions\": []", "\"additions\": [" + removedMemberObject + "]");
        String cdWithAddition = cdJson.replace("\"additions\": []", "\"additions\": [" + removedMemberObject + "]");

        MediaRecipe fromStrings =
                MediaManifestLoader.load(baseWithoutInit, List.of(floppyWithAddition, cdWithAddition));
        MediaRecipe fromBytes = MediaManifestLoader.load(
                baseWithoutInit.getBytes(StandardCharsets.UTF_8),
                List.of(
                        floppyWithAddition.getBytes(StandardCharsets.UTF_8),
                        cdWithAddition.getBytes(StandardCharsets.UTF_8)));

        assertThat(fromStrings.editionVariants()).hasSize(2);
        assertThat(fromStrings.editionVariants().getFirst().requiredMembers())
                .hasSize(867)
                .anySatisfy(m -> assertThat(m.canonicalRelativePath()).isEqualTo("SAVE/INIT"));
        assertThat(fromStrings.editionVariants().getLast().requiredMembers())
                .hasSize(867)
                .anySatisfy(m -> {
                    assertThat(m.canonicalRelativePath()).isEqualTo(CHARSET_PATH);
                    assertThat(m.expectedBytes()).isEqualTo(3_985L);
                    assertThat(m.expectedSha256()).isEqualTo(CD_CHARSET_SHA256);
                });
        assertThat(fromBytes.editionVariants()).isEqualTo(fromStrings.editionVariants());

        // Also exercise removing the last member in base.json and supplying it via edition additions.
        String lastMemberObject = """
                {
                  "role": "anim.war-cinema.9",
                  "path": "WAR/WAR/SA9.ANI",
                  "bytes": 18774,
                  "sha256": "481ddba282db79c829ad563cea7ef33af5181bdd3a5109b81f7fd0df224372b7"
                }""";
        String baseWithoutLast = removeMemberJson(baseJson, "WAR/WAR/SA9.ANI");
        String floppyWithLast = floppyJson.replace("\"additions\": []", "\"additions\": [" + lastMemberObject + "]");
        String cdWithLast = cdJson.replace("\"additions\": []", "\"additions\": [" + lastMemberObject + "]");
        MediaRecipe fromLastAddition = MediaManifestLoader.load(baseWithoutLast, List.of(floppyWithLast, cdWithLast));
        assertThat(fromLastAddition.editionVariants().getFirst().requiredMembers())
                .hasSize(867)
                .anySatisfy(m -> assertThat(m.canonicalRelativePath()).isEqualTo("WAR/WAR/SA9.ANI"));
        assertThat(fromLastAddition.editionVariants().getLast().requiredMembers())
                .hasSize(867)
                .anySatisfy(m -> assertThat(m.canonicalRelativePath()).isEqualTo("WAR/WAR/SA9.ANI"));
    }

    @Test
    @DisplayName("Loader rejects null arguments, null list elements, and empty edition overlay lists")
    void rejectsNullArgumentsAndEmptyEditions() throws IOException {
        String baseJson = readResource(BASE_RESOURCE);
        String floppyJson = readResource(FLOPPY_RESOURCE);
        byte[] baseBytes = baseJson.getBytes(StandardCharsets.UTF_8);
        byte[] floppyBytes = floppyJson.getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> MediaManifestLoader.load(null, List.of(floppyJson)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, List.of()))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, Collections.singletonList(null)))
                .isInstanceOf(MediaManifestException.class);

        assertThatThrownBy(() -> MediaManifestLoader.load((byte[]) null, List.of(floppyBytes)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(baseBytes, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(baseBytes, List.of()))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(baseBytes, Collections.singletonList(null)))
                .isInstanceOf(MediaManifestException.class);
    }

    @Test
    @DisplayName("Loader rejects unknown JSON properties, explicit nulls, BOMs, duplicates, and trailing tokens")
    void rejectsClosedSchemaJsonViolations() throws IOException {
        String baseJson = readResource(BASE_RESOURCE);
        String floppyJson = readResource(FLOPPY_RESOURCE);

        String unknownBaseField =
                baseJson.replaceFirst("\"id\": \"media.base\",", "\"id\": \"media.base\",\n  \"extra\": 1,");
        assertThatThrownBy(() -> MediaManifestLoader.load(unknownBaseField, List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class)
                .hasCauseInstanceOf(StrictJsonException.class);

        String unknownEditionField = floppyJson.replace("\"additions\": []", "\"additions\": [],\n  \"extra\": true");
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, List.of(unknownEditionField)))
                .isInstanceOf(MediaManifestException.class)
                .hasCauseInstanceOf(StrictJsonException.class);

        String unknownMemberField =
                baseJson.replaceFirst("\"bytes\": 9024,", "\"bytes\": 9024,\n      \"note\": \"x\",");
        assertThatThrownBy(() -> MediaManifestLoader.load(unknownMemberField, List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class)
                .hasCauseInstanceOf(StrictJsonException.class);

        String explicitNull = floppyJson.replace("\"playable-complete\"", "null");
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, List.of(explicitNull)))
                .isInstanceOf(MediaManifestException.class)
                .hasCauseInstanceOf(StrictJsonException.class);

        String nullArrayElement = baseJson.replace("  \"members\": [\n", "  \"members\": [\n    null,\n");
        assertThatThrownBy(() -> MediaManifestLoader.load(nullArrayElement, List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class)
                .hasCauseInstanceOf(StrictJsonException.class);

        String missingField = floppyJson.replace("  \"maxTraversalEntries\": 4096,\n", "");
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, List.of(missingField)))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("maxTraversalEntries");

        String duplicateJsonKey =
                floppyJson.replace("\"schemaVersion\": 1,", "\"schemaVersion\": 1,\n  \"schemaVersion\": 1,");
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, List.of(duplicateJsonKey)))
                .isInstanceOf(MediaManifestException.class)
                .hasCauseInstanceOf(StrictJsonException.class);

        String trailingToken = floppyJson + " {}";
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, List.of(trailingToken)))
                .isInstanceOf(MediaManifestException.class)
                .hasCauseInstanceOf(StrictJsonException.class);

        byte[] rawFloppy = floppyJson.getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[rawFloppy.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(rawFloppy, 0, withBom, 3, rawFloppy.length);
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson.getBytes(StandardCharsets.UTF_8), List.of(withBom)))
                .isInstanceOf(MediaManifestException.class)
                .hasCauseInstanceOf(StrictJsonException.class);

        byte[] invalidUtf8 = new byte[] {(byte) 0xFF, (byte) 0xFE};
        assertThatThrownBy(() -> MediaManifestLoader.load(invalidUtf8, List.of(rawFloppy)))
                .isInstanceOf(MediaManifestException.class)
                .hasCauseInstanceOf(StrictJsonException.class);
    }

    @ParameterizedTest(name = "schemaVersion={0}")
    @ValueSource(ints = {0, 2, -1})
    @DisplayName("Loader rejects unsupported schemaVersion values in base and edition manifests")
    void rejectsUnsupportedSchemaVersion(int version) throws IOException {
        String baseJson = readResource(BASE_RESOURCE);
        String floppyJson = readResource(FLOPPY_RESOURCE);

        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson.replace("\"schemaVersion\": 1", "\"schemaVersion\": " + version), List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson, List.of(floppyJson.replace("\"schemaVersion\": 1", "\"schemaVersion\": " + version))))
                .isInstanceOf(MediaManifestException.class);
    }

    @Test
    @DisplayName("Loader rejects bad manifest ids, blank scalars, non-positive counts, and malformed SHA-256 digests")
    void rejectsInvalidHeaderAndMemberFields() throws IOException {
        String baseJson = readResource(BASE_RESOURCE);
        String floppyJson = readResource(FLOPPY_RESOURCE);
        String cdJson = readResource(CD_RESOURCE);

        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson.replace("\"media.base\"", "\"media.other\""), List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson, List.of(floppyJson.replace("\"media.edition\"", "\"media.other\""))))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson, List.of(floppyJson.replace("\"english-floppy\"", "\"   \""))))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson, List.of(floppyJson.replace("\"playable-complete\"", "\"\""))))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson, List.of(floppyJson.replace("\"recipeRevision\": 2", "\"recipeRevision\": 0"))))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson,
                        List.of(floppyJson.replace("\"maxTraversalEntries\": 4096", "\"maxTraversalEntries\": 0"))))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson.replaceFirst("\"bytes\": 9024", "\"bytes\": 0"), List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("bytes");
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson.replaceFirst("\"bytes\": 9024", "\"bytes\": -5"), List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("bytes");
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson.replaceFirst("\"bytes\": 9024", "\"bytes\": 2147483648"), List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("bytes");
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson.replaceFirst("\"bytes\": 9024", "\"bytes\": 9024.0"), List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson.replaceFirst("\"bytes\": 9024", "\"bytes\": 9024.5"), List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson.replaceFirst("\"bytes\": 9024", "\"bytes\": -0"), List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class);
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson.replaceFirst("\"role\": \"sprite\\.alien-pack\\.alien1-pic\"", "\"role\": \"  \""),
                        List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("role");

        for (String badHash : List.of(CD_CHARSET_SHA256.toUpperCase(Locale.ROOT), "abc123", "g".repeat(64))) {
            String tampered = cdJson.replace(CD_CHARSET_SHA256, badHash);
            assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, List.of(floppyJson, tampered)))
                    .isInstanceOf(MediaManifestException.class)
                    .hasMessageContaining("sha256");
        }
    }

    @Test
    @DisplayName(
            "Loader rejects non-canonical paths, unregistered asset paths, duplicates, dangling overrides, collisions, and incomplete coverage")
    void rejectsInvalidPathsOverlaysAndCoverage() throws IOException {
        String baseJson = readResource(BASE_RESOURCE);
        String floppyJson = readResource(FLOPPY_RESOURCE);
        String cdJson = readResource(CD_RESOURCE);

        // Non-canonical lowercase and backslash paths
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson, List.of(floppyJson, cdJson.replace(CHARSET_PATH, "grafika/charset1.pic"))))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("canonical");
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson, List.of(floppyJson, cdJson.replace(CHARSET_PATH, "GRAFIKA\\\\CHARSET1.PIC"))))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("canonical");

        // Unknown path not in MediaAssetPaths
        String unknownOverride = """
                [{"role": "extra.unknown", "path": "GRAFIKA/NO_SUCH_FILE.PIC", "bytes": 1, "sha256": "%s"}]""".formatted("0".repeat(64));
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson,
                        List.of(floppyJson.replace("\"overrides\": []", "\"overrides\": " + unknownOverride))))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("MediaAssetPaths");

        // Dangling override (valid MediaAssetPath removed from base)
        String baseWithoutInit = removeMemberJson(baseJson, "SAVE/INIT");
        String initMember = """
                {"role": "data.initial-facilities", "path": "SAVE/INIT", "bytes": 14002, "sha256": "a643823bf57c28de54a211079b9e0e6dc5725e9469e57439977ee579fcc8f069"}""";
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseWithoutInit,
                        List.of(floppyJson.replace("\"overrides\": []", "\"overrides\": [" + initMember + "]"))))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("absent from base manifest");

        // Incomplete coverage (base missing SAVE/INIT with empty additions)
        assertThatThrownBy(() -> MediaManifestLoader.load(baseWithoutInit, List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("does not match");

        // Duplicate override path
        String dupOverride = cdJson.replace(
                "\"overrides\": [",
                "\"overrides\": ["
                        + "{\"role\": \"font.charset-one\", \"path\": \"GRAFIKA/CHARSET1.PIC\", \"bytes\": 3985, \"sha256\": \""
                        + CD_CHARSET_SHA256
                        + "\"}, ");
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, List.of(floppyJson, dupOverride)))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("duplicate override");

        // Duplicate addition path
        String dupAdd =
                floppyJson.replace("\"additions\": []", "\"additions\": [" + initMember + ", " + initMember + "]");
        assertThatThrownBy(() -> MediaManifestLoader.load(baseWithoutInit, List.of(dupAdd)))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("duplicate addition");

        // Addition colliding with existing base path
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson,
                        List.of(floppyJson.replace("\"additions\": []", "\"additions\": [" + initMember + "]"))))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("collides with existing base manifest path");

        // Duplicate path inside base manifest
        String dupBase = baseJson.replace("  \"members\": [\n", "  \"members\": [\n    " + initMember + ",\n");
        assertThatThrownBy(() -> MediaManifestLoader.load(dupBase, List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("Duplicate member path");

        // Duplicate role across distinct paths inside base manifest
        String dupBaseRole = baseJson.replace(
                "\"role\": \"sprite.alien-pack.alien10-pic\"", "\"role\": \"sprite.alien-pack.alien1-pic\"");
        assertThatThrownBy(() -> MediaManifestLoader.load(dupBaseRole, List.of(floppyJson)))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("Duplicate member role");

        // Addition introducing a duplicate role already used in base manifest
        String dupRoleAddition = initMember.replace("data.initial-facilities", "sprite.alien-pack.alien1-pic");
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseWithoutInit,
                        List.of(floppyJson.replace("\"additions\": []", "\"additions\": [" + dupRoleAddition + "]"))))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("duplicate role");

        // Override attempting to rename the base member's role
        String renamedOverride = cdJson.replace("\"role\": \"font.charset-one\"", "\"role\": \"font.charset-renamed\"");
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, List.of(floppyJson, renamedOverride)))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("preserve role");

        // Mismatched recipe metadata across editions
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson, List.of(floppyJson, cdJson.replace("\"playable-complete\"", "\"other-recipe\""))))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("recipeId");
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson,
                        List.of(floppyJson, cdJson.replace("\"recipeRevision\": 2", "\"recipeRevision\": 3"))))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("recipeRevision");
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson,
                        List.of(
                                floppyJson,
                                cdJson.replace("\"maxTraversalEntries\": 4096", "\"maxTraversalEntries\": 2048"))))
                .isInstanceOf(MediaManifestException.class)
                .hasMessageContaining("maxTraversalEntries");

        // Duplicate editionLabel and unlabelled identical alias variants
        assertThatThrownBy(() -> MediaManifestLoader.load(baseJson, List.of(floppyJson, floppyJson)))
                .isInstanceOf(MediaManifestException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("editionLabel");
        assertThatThrownBy(() -> MediaManifestLoader.load(
                        baseJson, List.of(floppyJson, floppyJson.replace("english-floppy", "alias-edition"))))
                .isInstanceOf(MediaManifestException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("alias variant");
    }

    private static String removeMemberJson(String baseJson, String pathToRemove) {
        String[] lines = baseJson.split("\n", -1);
        var kept = new ArrayList<String>();
        boolean inMembers = false;
        boolean skipping = false;
        var currentObj = new ArrayList<String>();
        for (String line : lines) {
            if (line.equals("  \"members\": [")) {
                inMembers = true;
                kept.add(line);
                continue;
            }
            if (inMembers && line.equals("  ]")) {
                if (!kept.isEmpty() && kept.getLast().equals("    },")) {
                    kept.set(kept.size() - 1, "    }");
                }
                inMembers = false;
                kept.add(line);
                continue;
            }
            if (inMembers && line.equals("    {")) {
                skipping = true;
                currentObj.clear();
                currentObj.add(line);
                continue;
            }
            if (skipping) {
                currentObj.add(line);
                if (line.equals("    },") || line.equals("    }")) {
                    String block = String.join("\n", currentObj);
                    if (!block.contains("\"path\": \"" + pathToRemove + "\"")) {
                        kept.addAll(currentObj);
                    }
                    skipping = false;
                }
                continue;
            }
            kept.add(line);
        }
        return String.join("\n", kept);
    }

    private static String readResource(String path) throws IOException {
        try (InputStream stream = MediaManifestLoaderTest.class.getResourceAsStream(path)) {
            assertThat(stream).as("Missing resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
