package org.openreunion.media.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.asset.SurfaceMapAsset;
import org.openreunion.media.asset.TextTableAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;

class MediaRoleRepositoryTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Role repository caches indexed pictures, rebuilds after eviction, and maps corrupt or missing PICs to typed rejections")
    void cachesIndexedPicturesRebuildsAfterEvictionAndReportsRejections() throws IOException {
        byte[] palette = new byte[768];
        palette[0] = 3;
        palette[1] = (byte) 252;
        palette[2] = (byte) 128;
        byte[] picBytes = encodePic(2, 2, new byte[] {0, 1, 2, 3}, palette);

        AdmittedMediaSet admitted = admitSinglePic("media", picBytes);
        var repo = new MediaRoleRepository();

        IndexedPicture cold = repo.readIndexedPicture(admitted, UiScreenPictureAsset.OPTIONS);
        IndexedPicture warm = repo.readIndexedPicture(admitted, UiScreenPictureAsset.OPTIONS);
        assertThat(warm).isSameAs(cold);
        assertThat(cold.width()).isEqualTo(2);
        assertThat(cold.height()).isEqualTo(2);
        assertThat(cold.indexAt(1, 0)).isEqualTo(1);
        assertThat(cold.rawPaletteBytes()[1]).isEqualTo((byte) 252);

        repo.evictAll();
        IndexedPicture rebuilt = repo.readIndexedPicture(admitted, UiScreenPictureAsset.OPTIONS);
        assertThat(rebuilt).isEqualTo(cold);

        assertThatThrownBy(() -> repo.readIndexedPicture(admitted, UiScreenPictureAsset.HERO1))
                .isInstanceOf(MediaVerificationException.class)
                .satisfies(ex -> {
                    var rejection = ((MediaVerificationException) ex).rejection();
                    assertThat(rejection.reason()).isEqualTo(MediaRejectionReason.MISSING_REQUIRED_MEMBER);
                    assertThat(rejection.relativePath()).isEqualTo(UiScreenPictureAsset.HERO1.canonicalRelativePath());
                });

        byte[] corruptPic = "NOT_A_PIC_PAYLOAD".getBytes(StandardCharsets.UTF_8);
        AdmittedMediaSet admittedCorrupt = admitSinglePic("media-corrupt", corruptPic);
        assertThatThrownBy(() -> repo.readIndexedPicture(admittedCorrupt, UiScreenPictureAsset.OPTIONS))
                .isInstanceOf(MediaVerificationException.class)
                .satisfies(ex -> {
                    var rejection = ((MediaVerificationException) ex).rejection();
                    assertThat(rejection.reason()).isEqualTo(MediaRejectionReason.MEMBER_FORMAT_INVALID);
                    assertThat(rejection.expectedRecipeId()).isEqualTo("test-entry");
                    assertThat(rejection.expectedRecipeRevision()).isEqualTo(1);
                });
    }

    @Test
    @DisplayName("Standalone Hero pictures survive backing-file tampering via retained admitted bytes")
    void readsHeroPicturesAfterSourceReplacement() throws IOException {
        Path graphics = Files.createDirectory(tempDir.resolve("GRAFIKA"));
        byte[] rle = new byte[320 * 200];
        byte[] palette = new byte[768];
        palette[0] = 3;
        palette[1] = (byte) 252;
        byte[] first = encodePic(320, 200, rle, palette);
        palette[0] = (byte) 209;
        byte[] second = encodePic(320, 200, rle, palette);
        Path firstFile = Files.write(graphics.resolve("HERO1.PIC"), first);
        Path secondFile = graphics.resolve("HERO2.PIC");
        var wrongSizeRecipe = new MediaRecipe(
                "synthetic-hero-size-mismatch",
                1,
                "test",
                10,
                List.of(new MediaRecipe.RequiredMember(
                        "scene.hero-one", "GRAFIKA/HERO1.PIC", first.length + 1L, MediaAdmission.sha256Hex(first))));
        assertThat(MediaAdmission.admit(tempDir, wrongSizeRecipe))
                .isInstanceOfSatisfying(MediaAdmissionResult.Rejected.class, rejected -> {
                    assertThat(rejected.rejection().reason()).isEqualTo(MediaRejectionReason.MEMBER_SIZE_MISMATCH);
                    assertThat(rejected.rejection().role()).isEqualTo("scene.hero-one");
                });
        var recipe = new MediaRecipe(
                "synthetic-hero-images",
                1,
                "test",
                10,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "scene.hero-one", "GRAFIKA/HERO1.PIC", first.length, MediaAdmission.sha256Hex(first)),
                        new MediaRecipe.RequiredMember(
                                "scene.hero-two",
                                "GRAFIKA/HERO2.PIC",
                                second.length,
                                MediaAdmission.sha256Hex(second))));
        assertThat(MediaAdmission.admit(tempDir, recipe))
                .isInstanceOfSatisfying(MediaAdmissionResult.Rejected.class, rejected -> {
                    assertThat(rejected.rejection().reason()).isEqualTo(MediaRejectionReason.MISSING_REQUIRED_MEMBER);
                    assertThat(rejected.rejection().role()).isEqualTo("scene.hero-two");
                });
        Files.write(secondFile, second);
        var admitted = ((MediaAdmissionResult.Admitted) MediaAdmission.admit(tempDir, recipe)).mediaSet();
        var repository = new MediaRoleRepository();
        IndexedPicture one = repository.readIndexedPicture(admitted, UiScreenPictureAsset.HERO1);
        IndexedPicture two = repository.readIndexedPicture(admitted, UiScreenPictureAsset.HERO2);
        assertThat(one.width()).isEqualTo(320);
        assertThat(one.height()).isEqualTo(200);
        assertThat(one.rawPaletteBytes()[0]).isEqualTo((byte) 3);
        assertThat(two.rawPaletteBytes()[0]).isEqualTo((byte) 209);
        assertThat(repository.readIndexedPicture(admitted, UiScreenPictureAsset.HERO1))
                .isSameAs(one);

        repository.evictAll();
        first[0] ^= 1;
        Files.write(firstFile, first);
        assertThat(repository.readIndexedPicture(admitted, UiScreenPictureAsset.HERO1))
                .isEqualTo(one);
        assertThat(repository.readIndexedPicture(admitted, UiScreenPictureAsset.HERO2))
                .isEqualTo(two);
    }

    @Test
    @DisplayName(
            "Role repository caches charset sheets, toolbar icons, surface maps, and text lines and rebuilds from retained bytes after eviction")
    void cachesColonyMediaAcrossAllLoadersAndDetectsColdTampering() throws IOException {
        Path root = tempDir.resolve("cached-colony");
        Files.createDirectories(root.resolve("GRAFIKA"));
        Files.createDirectories(root.resolve("ICON"));
        Files.createDirectories(root.resolve("MAP"));
        Files.createDirectories(root.resolve("TEXT"));

        byte[] palette = new byte[768];
        palette[3] = (byte) 252;
        byte[] charsetRle = new byte[320 * 32];
        charsetRle[0] = 1;
        charsetRle[1] = 0;
        byte[] floppyCharset = encodePic(320, 32, charsetRle, palette);
        byte[] cdCharset = encodePic(320, 32, charsetRle, palette);

        var iconOut = new ByteArrayOutputStream();
        var iconPayload = new ByteArrayOutputStream();
        for (int row = 0; row < 24; row++) {
            iconPayload.write(0xC0 | 40);
            iconPayload.write(1);
        }
        iconPayload.write(0x0C);
        byte[] payloadBytes = iconPayload.toByteArray();
        iconOut.write(payloadBytes.length & 0xFF);
        iconOut.write((payloadBytes.length >>> 8) & 0xFF);
        iconOut.writeBytes(payloadBytes);
        byte[] iconAllBytes = iconOut.toByteArray();

        byte[] mapBytes = new byte[] {2, 2, 10, 20, 30, 40};
        byte[] textBytes = encodePlainText("Cached Line\r\n\r\nLine Three\r\n");

        Files.write(root.resolve("GRAFIKA/CHARSET1.PIC"), floppyCharset);
        Files.write(root.resolve("ICON/ICON.ALL"), iconAllBytes);
        Files.write(root.resolve("MAP/MAP1_0.MAP"), mapBytes);
        Files.write(root.resolve("TEXT/MESSAGE.TXT"), textBytes);

        var recipe = new MediaRecipe(
                "cached-colony",
                1,
                MediaRecipe.ENGLISH_FLOPPY_EDITION,
                32,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "font.charset-one",
                                "GRAFIKA/CHARSET1.PIC",
                                floppyCharset.length,
                                MediaAdmission.sha256Hex(floppyCharset)),
                        new MediaRecipe.RequiredMember(
                                "sprite.toolbar-icons",
                                "ICON/ICON.ALL",
                                iconAllBytes.length,
                                MediaAdmission.sha256Hex(iconAllBytes)),
                        new MediaRecipe.RequiredMember(
                                "map.surface-earth",
                                "MAP/MAP1_0.MAP",
                                mapBytes.length,
                                MediaAdmission.sha256Hex(mapBytes)),
                        new MediaRecipe.RequiredMember(
                                "text.messages",
                                "TEXT/MESSAGE.TXT",
                                textBytes.length,
                                MediaAdmission.sha256Hex(textBytes))));
        AdmittedMediaSet admitted = ((MediaAdmissionResult.Admitted) MediaAdmission.admit(root, recipe)).mediaSet();
        var repo = new MediaRoleRepository();

        CharsetGlyphSheet floppySheet = repo.readCharsetSheet(admitted);
        assertThat(repo.readCharsetSheet(admitted)).isSameAs(floppySheet);
        assertThat(floppySheet.compactCdLayout()).isFalse();
        assertThat(floppySheet.columns()).isEqualTo(20);
        assertThat(floppySheet.cellPitchX()).isEqualTo(16);
        assertThat(floppySheet.glyphRegionFor('A')).isEqualTo(new CharsetGlyphSheet.GlyphRegion(0, 0, 6, 8));
        assertThat(floppySheet.rawPixelAt(0, 0)).isEqualTo(1);
        assertThat(floppySheet.rawPixelAt(1, 0)).isZero();

        List<IndexedIcon> icons = repo.readToolbarIcons(admitted);
        assertThat(repo.readToolbarIcons(admitted)).isSameAs(icons);
        assertThat(icons).hasSize(1);
        assertThat(icons.getFirst().indexAt(0, 0)).isEqualTo(3);

        PreparedSurfaceMap map = repo.readSurfaceMap(admitted, SurfaceMapAsset.of(1, 0));
        assertThat(repo.readSurfaceMap(admitted, SurfaceMapAsset.of(1, 0))).isSameAs(map);
        assertThat(repo.mapCacheHits()).isEqualTo(1);
        assertThat(map.width()).isEqualTo(2);
        assertThat(map.height()).isEqualTo(2);
        assertThat(map.tileAt(1, 0)).isEqualTo(20);

        List<String> lines = repo.readTextLines(admitted, TextTableAsset.MESSAGES);
        assertThat(repo.readTextLines(admitted, TextTableAsset.MESSAGES)).isSameAs(lines);
        assertThat(repo.textCacheHits()).isEqualTo(1);
        assertThat(lines).containsExactly("Cached Line", "", "Line Three");

        repo.evictAll();
        byte[] tamperedMap = new byte[] {2, 2, 10, 20, 30, 99};
        Files.write(root.resolve("MAP/MAP1_0.MAP"), tamperedMap);
        var rebuilt = repo.readSurfaceMap(admitted, SurfaceMapAsset.of(1, 0));
        assertThat(rebuilt.width()).isEqualTo(map.width());
        assertThat(rebuilt.height()).isEqualTo(map.height());
        assertThat(rebuilt.tiles()).containsExactly(map.tiles());

        Path cdRoot = tempDir.resolve("cached-cd-charset");
        Files.createDirectories(cdRoot.resolve("GRAFIKA"));
        Files.write(cdRoot.resolve("GRAFIKA/CHARSET1.PIC"), cdCharset);
        var cdRecipe = new MediaRecipe(
                "cd-charset",
                1,
                MediaRecipe.ENGLISH_CD_EDITION,
                8,
                List.of(new MediaRecipe.RequiredMember(
                        "font.charset-one",
                        "GRAFIKA/CHARSET1.PIC",
                        cdCharset.length,
                        MediaAdmission.sha256Hex(cdCharset))));
        AdmittedMediaSet admittedCd =
                ((MediaAdmissionResult.Admitted) MediaAdmission.admit(cdRoot, cdRecipe)).mediaSet();
        CharsetGlyphSheet cdSheet = repo.readCharsetSheet(admittedCd);
        assertThat(cdSheet.compactCdLayout()).isTrue();
        assertThat(cdSheet.columns()).isEqualTo(40);
        assertThat(cdSheet.cellPitchX()).isEqualTo(8);
    }

    @Test
    @DisplayName("readWarAnimDef parses and caches 25-script ANIM.DEF tables and rejects malformed streams")
    void readsAndCachesWarAnimDefTable() throws IOException {
        byte[] animDef = new byte[WarAnimScriptTable.EXPECTED_BYTES];
        animDef[0] = 1;
        animDef[1] = 1;
        animDef[2] = 16;
        animDef[3] = 0;
        animDef[4] = 0;
        animDef[5] = 0;
        animDef[6] = 0;
        animDef[7] = 4;
        animDef[11] = (byte) 0xFF;
        for (int s = 1; s < WarAnimScriptTable.SCRIPT_COUNT; s++) {
            animDef[(s * WarAnimScriptTable.SCRIPT_STRIDE_BYTES) + 3] = (byte) 0xFF;
        }
        int s10Base = 9 * WarAnimScriptTable.SCRIPT_STRIDE_BYTES;
        animDef[s10Base] = 10;
        animDef[s10Base + 1] = 13;
        animDef[s10Base + 2] = 0;
        animDef[s10Base + 3] = (byte) 0xFF;

        byte[] picBytes = encodePic(2, 2, new byte[] {0, 0, 0, 0}, new byte[768]);
        byte[] initBytes = "INIT".getBytes(StandardCharsets.UTF_8);
        Path root = tempDir.resolve("war-anim-def-media");
        Files.createDirectories(root.resolve("GRAFIKA"));
        Files.createDirectories(root.resolve("SAVE"));
        Files.createDirectories(root.resolve("WAR/ANIM"));
        Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
        Files.write(root.resolve("SAVE/INIT"), initBytes);
        Files.write(root.resolve("WAR/ANIM/ANIM.DEF"), animDef);

        var recipe = new MediaRecipe(
                "test-anim-def",
                1,
                "test-edition",
                4096,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "scene.entry-menu",
                                "GRAFIKA/OPTIONS.PIC",
                                picBytes.length,
                                MediaAdmission.sha256Hex(picBytes)),
                        new MediaRecipe.RequiredMember(
                                "data.initial-facilities",
                                "SAVE/INIT",
                                initBytes.length,
                                MediaAdmission.sha256Hex(initBytes)),
                        new MediaRecipe.RequiredMember(
                                "table.war-anim-def",
                                "WAR/ANIM/ANIM.DEF",
                                animDef.length,
                                MediaAdmission.sha256Hex(animDef))));
        AdmittedMediaSet admitted = ((MediaAdmissionResult.Admitted) MediaAdmission.admit(root, recipe)).mediaSet();
        var repo = new MediaRoleRepository();

        WarAnimScriptTable table = repo.readWarAnimDef(admitted);
        assertThat(repo.readWarAnimDef(admitted)).isSameAs(table);
        assertThat(table.script(1))
                .containsExactly(new WarAnimScriptTable.Step(1, 1, 16, 0), new WarAnimScriptTable.Step(0, 0, 0, 4));
        assertThat(table.script(10)).isEmpty();
        assertThat(table.script(25)).isEmpty();

        assertThatThrownBy(() -> WarAnimScriptTable.parse(new byte[100])).isInstanceOf(IllegalArgumentException.class);
        byte[] unterminated = animDef.clone();
        unterminated[(5 * WarAnimScriptTable.SCRIPT_STRIDE_BYTES) + 3] = 4;
        assertThatThrownBy(() -> WarAnimScriptTable.parse(unterminated))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unterminated");
    }

    private static byte[] encodePlainText(String plain) {
        byte[] ascii = plain.getBytes(StandardCharsets.US_ASCII);
        byte[] out = new byte[ascii.length];
        int p = 0;
        for (int i = 0; i < ascii.length; i++) {
            int b = ascii[i] & 0xFF;
            if (b == '\r' || b == '\n') {
                out[i] = (byte) b;
                p = 0;
            } else {
                p++;
                int x = (((b + 32) % 224) + (79 * p)) % 224;
                if (x < 32) {
                    x += 224;
                }
                out[i] = (byte) x;
            }
        }
        return out;
    }

    private AdmittedMediaSet admitSinglePic(String dirName, byte[] picBytes) throws IOException {
        Path root = tempDir.resolve(dirName);
        Files.createDirectories(root.resolve("GRAFIKA"));
        Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
        var recipe = new MediaRecipe(
                "test-entry",
                1,
                "test-edition",
                8,
                List.of(new MediaRecipe.RequiredMember(
                        "scene.entry-menu",
                        "GRAFIKA/OPTIONS.PIC",
                        picBytes.length,
                        MediaAdmission.sha256Hex(picBytes))));
        MediaAdmissionResult result = MediaAdmission.admit(root, recipe);
        assertThat(result).isInstanceOf(MediaAdmissionResult.Admitted.class);
        return ((MediaAdmissionResult.Admitted) result).mediaSet();
    }

    private static byte[] encodePic(int width, int height, byte[] rleBytes, byte[] palette768) {
        var out = new ByteArrayOutputStream();
        out.writeBytes("SpidyGfx".getBytes(StandardCharsets.US_ASCII));
        out.write(width & 0xFF);
        out.write((width >>> 8) & 0xFF);
        out.write(height & 0xFF);
        out.write((height >>> 8) & 0xFF);
        out.writeBytes(rleBytes);
        out.write(0x0C);
        out.writeBytes(palette768);
        return out.toByteArray();
    }
}
