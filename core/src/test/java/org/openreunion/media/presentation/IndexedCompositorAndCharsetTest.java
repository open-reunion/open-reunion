package org.openreunion.media.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.asset.CommandRoomAnimAsset;
import org.openreunion.media.format.pic.PicFormatException;
import org.openreunion.media.format.pic.SpidyAnimDecoder;
import org.openreunion.media.format.text.RawTextSlots;
import org.openreunion.media.format.text.TextFormatException;

class IndexedCompositorAndCharsetTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("DAC loads quantise the original palette and leave adjacent slots and source bytes intact")
    void boundedPaletteTransfer() {
        byte[] palette = new byte[IndexedPicture.PALETTE_BYTES];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = (byte) i;
        }
        var picture = dummyPicture(1, 1, 0, palette);
        picture.rawPaletteBytes()[0] = -1;
        var dac = new VgaDac();
        dac.loadFullScreenPalette(picture);
        for (int i = 0; i < palette.length; i++) {
            assertThat(dac.sixBitChannel(i / 3, i % 3)).isEqualTo(Byte.toUnsignedInt(palette[i]) >>> 2);
        }
        byte[] original = dac.snapshotSixBitRange(0, 255);
        assertThatThrownBy(() -> dac.loadScenePaletteRange(picture, 0x40, Integer.MAX_VALUE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(dac.snapshotSixBitRange(0, 255)).isEqualTo(original);
        dac.loadScenePaletteRange(picture, 0x50, 2);
        assertThat(dac.snapshotSixBitRange(0x50, 0x51)).containsExactly(0, 0, 0, 0, 1, 1);
        assertThat(dac.sixBitChannel(0x4F, 2)).isEqualTo(59);
        assertThat(dac.sixBitChannel(0x52, 0)).isEqualTo(61);
        assertThat(picture.rawPaletteBytes()).isEqualTo(palette);
    }

    @Test
    @DisplayName("VGA DAC converts 8-bit entries via (raw >>> 2) and expands white-preserving 8-bit RGB")
    void convertsSixBitDacEntriesAccurately() {
        byte[] iconPal = new byte[768];
        iconPal[0] = (byte) 252; // q=63 -> 255
        iconPal[1] = (byte) 128; // q=32 -> 130
        iconPal[2] = 3; // q=0 -> 0

        var iconMain = dummyPicture(240, 32, 0, iconPal);
        var textPic = dummyPicture(320, 17, 0, new byte[768]);
        var dac = new VgaDac();
        dac.initialiseSharedChrome(iconMain, textPic);

        assertThat(dac.sixBitChannel(0x02, 0)).isEqualTo(63);
        assertThat(dac.rgb8Channel(0x02, 0)).isEqualTo(255);
        assertThat(dac.sixBitChannel(0x02, 1)).isEqualTo(32);
        assertThat(dac.rgb8Channel(0x02, 1)).isEqualTo(130);
        assertThat(dac.sixBitChannel(0x02, 2)).isEqualTo(0);
        assertThat(dac.rgb8Channel(0x02, 2)).isEqualTo(0);
        assertThat(dac.packedRgb24(0x02)).isEqualTo(0xFF8200);
        assertThat(dac.sixBitChannel(0x01, 0)).isEqualTo(30);
        assertThat(dac.rgb8Channel(0x01, 0)).isEqualTo(121);
    }

    @Test
    @DisplayName("Shared chrome DAC 0x00..0x36 and font ramps remain immutable across bounded scene palette loads")
    void preservesSharedChromeDacAcrossScenePaletteLoadsAndFlash() {
        byte[] iconPal = new byte[768];
        for (int i = 0; i < 34 * 3; i++) {
            iconPal[i] = (byte) ((i * 7 + 12) & 0xFC);
        }
        byte[] textPal = new byte[768];
        for (int i = 0; i < 16 * 3; i++) {
            textPal[i] = (byte) ((i * 11 + 8) & 0xFC);
        }

        var dac = new VgaDac();
        dac.initialiseSharedChrome(dummyPicture(240, 32, 0, iconPal), dummyPicture(320, 17, 0, textPal));

        byte[] initialChrome = dac.snapshotSixBitRange(0x00, 0x36);
        byte[] initialRamps = dac.snapshotSixBitRange(0xF1, 0xFE);

        byte[] scenePal = new byte[768];
        for (int i = 0; i < scenePal.length; i++) {
            scenePal[i] = (byte) ((255 - i) & 0xFC);
        }
        var scenePic = dummyPicture(320, 151, 0, scenePal);

        dac.loadScenePaletteRange(scenePic, 0x40, 177);
        dac.loadScenePaletteRange(scenePic, 0x40, 112);
        dac.loadScenePaletteRange(scenePic, 0x40, 144);
        dac.loadScenePaletteRange(scenePic, 0x50, 32);
        dac.loadScenePaletteRange(scenePic, 0x60, 144);
        dac.loadScenePaletteRange(scenePic, 0x70, 16);
        dac.loadScenePaletteRange(scenePic, 0x80, 112);
        dac.loadScenePaletteRange(scenePic, 0xB0, 64);

        assertThat(dac.snapshotSixBitRange(0x00, 0x36)).isEqualTo(initialChrome);
        assertThat(dac.snapshotSixBitRange(0xF1, 0xFE)).isEqualTo(initialRamps);

        assertThatThrownBy(() -> dac.loadScenePaletteRange(scenePic, 0x3F, 16))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dac.loadScenePaletteRange(scenePic, 0x40, 178))
                .isInstanceOf(IllegalArgumentException.class);

        dac.setAlertFlashStep(31);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(60);
        assertThat(dac.sixBitChannel(0, 1)).isZero();
        assertThat(dac.sixBitChannel(0, 2)).isZero();
        assertThat(dac.snapshotSixBitRange(0x00, 0x00)).isEqualTo(new byte[] {0, 0, 0});

        dac.setAlertFlashStep(1);
        assertThat(dac.sixBitChannel(0, 0)).isZero();
        dac.setAlertFlashStep(0);
        assertThat(dac.sixBitChannel(0, 0)).isZero();
        dac.setAlertFlashStep(61);
        assertThat(dac.sixBitChannel(0, 0)).isZero();
        dac.setAlertFlashStep(62);
        assertThat(dac.sixBitChannel(0, 0)).isZero();

        dac.clearAlertFlash();
        assertThat(dac.sixBitChannel(0, 0)).isZero();
        assertContrast(dac, 0x34, 0x35);
        assertContrast(dac, 0xF9, 0xFA);
        assertContrast(dac, 0xFC, 0xFD);
        assertContrast(dac, 0xF1, 0xF2);
        assertContrast(dac, 0xF4, 0xF5);

        byte[] beforeWhiten = dac.snapshotSixBitRange(0x40, 0xEF);
        dac.whitenSceneRange(0x40, 0xEF, 15);
        assertThat(dac.snapshotSixBitRange(0x40, 0xEF)).isEqualTo(beforeWhiten);

        dac.whitenSceneRange(0x80, 0xEF, 0);
        for (int slot = 0x80; slot <= 0xEF; slot++) {
            assertThat(dac.sixBitChannel(slot, 0)).isEqualTo(63);
            assertThat(dac.sixBitChannel(slot, 1)).isEqualTo(63);
            assertThat(dac.sixBitChannel(slot, 2)).isEqualTo(63);
        }
        assertThat(dac.snapshotSixBitRange(0x00, 0x36)).isEqualTo(initialChrome);
        assertThat(dac.snapshotSixBitRange(0xF1, 0xFE)).isEqualTo(initialRamps);

        dac.loadScenePaletteRange(scenePic, 0x80, 112);
        byte[] preHalfWhiten = dac.snapshotSixBitRange(0x80, 0x80);
        dac.whitenSceneRange(0x80, 0x80, 8);
        assertThat(dac.sixBitChannel(0x80, 0)).isEqualTo(63 - (((63 - (preHalfWhiten[0] & 0x3F)) * 8) / 15));

        // Slot-0 alert flash survives non-zero range scaling and clears when slot 0 is included.
        byte[] fullBase = new byte[VgaDac.ENTRY_COUNT * 3];
        dac.copySixBitTo(fullBase);
        assertThat(fullBase).isEqualTo(dac.snapshotSixBit());
        dac.setAlertFlashStep(31);
        dac.scaleRangeBrightness(fullBase, 0x40, 0xFE, 0.4);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(60);
        dac.scaleRangeBrightness(fullBase, 0, 0xFF, 0.4);
        assertThat(dac.sixBitChannel(0, 0)).isZero();

        // Zero-allocation canvas snapshot and row-band restore preserve adjacent bands and validate bounds.
        var canvas = new IndexedCanvas();
        canvas.fillRect(0, 0, IndexedCanvas.WIDTH, 49, 0x11);
        canvas.fillRect(0, 49, IndexedCanvas.WIDTH, 151, 0x55);
        byte[] snapshot = new byte[IndexedCanvas.PIXEL_COUNT];
        canvas.copyPixelsTo(snapshot);
        canvas.clear(0xAA);
        canvas.restoreRows(snapshot, 49, 151);
        assertThat(canvas.pixelAt(10, 48)).isEqualTo(0xAA);
        assertThat(canvas.pixelAt(10, 49)).isEqualTo(0x55);
        assertThat(canvas.pixelAt(319, 199)).isEqualTo(0x55);
        assertThatThrownBy(() -> canvas.copyPixelsTo(new byte[10])).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> canvas.restoreRows(new byte[10], 0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> canvas.restoreRows(snapshot, 190, 20)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> dac.copySixBitTo(new byte[10])).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> dac.whitenSceneRange(0x3F, 0x7F, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dac.whitenSceneRange(0x80, 0xF1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dac.whitenSceneRange(0x90, 0x80, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "VGA DAC full-screen brightness scaling and whitening reach exact black, half-white, white, and unchanged palettes")
    void scalesAndWhitensFullScreenPaletteToExactBoundaryColours() {
        byte[] pal = new byte[IndexedPicture.PALETTE_BYTES];
        for (int slot = 0; slot < VgaDac.ENTRY_COUNT; slot++) {
            pal[slot * 3] = (byte) ((slot * 3) & 0xFC);
            pal[(slot * 3) + 1] = (byte) ((252 - slot) & 0xFC);
            pal[(slot * 3) + 2] = (byte) 128;
        }
        var pic = dummyPicture(2, 2, 0, pal);
        var dac = new VgaDac();

        dac.loadFullScreenPalette(pic);
        byte[] baseline = dac.snapshotSixBitRange(0, 255);
        dac.scaleFullScreenBrightness(40, 40);
        assertThat(dac.snapshotSixBitRange(0, 255)).isEqualTo(baseline);

        dac.scaleFullScreenBrightness(0, 40);
        for (int slot = 0; slot < VgaDac.ENTRY_COUNT; slot++) {
            assertThat(dac.packedRgb24(slot)).isZero();
        }

        dac.loadFullScreenPalette(pic);
        dac.whitenFullScreen(10, 10);
        assertThat(dac.snapshotSixBitRange(0, 255)).isEqualTo(baseline);

        dac.whitenFullScreen(5, 10);
        for (int slot = 0; slot < VgaDac.ENTRY_COUNT; slot++) {
            for (int ch = 0; ch < 3; ch++) {
                int orig = baseline[(slot * 3) + ch] & 0x3F;
                assertThat(dac.sixBitChannel(slot, ch)).isEqualTo(63 - (((63 - orig) * 5) / 10));
            }
        }

        dac.loadFullScreenPalette(pic);
        dac.whitenFullScreen(0, 10);
        for (int slot = 0; slot < VgaDac.ENTRY_COUNT; slot++) {
            assertThat(dac.packedRgb24(slot)).isEqualTo(0xFFFFFF);
        }

        assertThatThrownBy(() -> dac.scaleFullScreenBrightness(1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dac.whitenFullScreen(1, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("IndexedCanvas crops 39x24 toolbar icons, preserves bevel column 43, and honours explicit keys")
    void enforcesToolbarCropExplicitTransparencyKeysAndCursorClipping() {
        var canvas = new IndexedCanvas();
        canvas.clear(0x02);

        byte[] iconMainPixels = new byte[240 * 32];
        for (int row = 0; row < 32; row++) {
            for (int col = 0; col < 48; col++) {
                iconMainPixels[(row * 240) + col] = (byte) ((col == 43) ? 21 : 5);
            }
        }
        // Cursor 0 at src(144, 1, 16, 16): draw marker at (10, 10) inside 11x11 clip, plus out-of-clip col 11.
        iconMainPixels[(11 * 240) + 154] = 15; // (dx=10, dy=10) -> shifted 17
        iconMainPixels[(1 * 240) + 155] = 19; // (dx=11, dy=0) -> outside 11x11 clip
        var iconMain = dummyPicture(240, 32, iconMainPixels, new byte[768]);

        canvas.blitOpaque(iconMain, 0, 0, 48, 32, 48, 0, 2);

        byte[] iconShifted = new byte[IndexedIcon.PIXEL_COUNT];
        for (int i = 0; i < iconShifted.length; i++) {
            int raw = (i == 0) ? 255 : (i % 32);
            iconShifted[i] = (byte) ((raw + 2) & 0xFF);
        }
        var icon = new IndexedIcon(9, iconShifted);
        assertThat(icon.indexAt(0, 0)).isEqualTo(0x01);
        assertThat(icon.indexAt(1, 0)).isEqualTo(0x03);

        canvas.blitToolbarIcon(icon, 1);
        assertThat(canvas.pixelAt(52, 4)).isEqualTo(0x01); // 1*48 + 4
        assertThat(canvas.pixelAt(90, 4)).isEqualTo(icon.indexAt(38, 0)); // col 38 inside 39x24
        assertThat(canvas.pixelAt(91, 4)).isEqualTo(23); // col 43 untouched bevel (21 + 2)

        // Explicit key=0x80 leaves background intact while writing index 0 and 255 opaquely.
        byte[] spritePx = new byte[] {0, (byte) 0x80, (byte) 0xFF, 0x40};
        var spritePic = dummyPicture(4, 1, spritePx, new byte[768]);
        canvas.fillRect(10, 80, 4, 1, 0x55);
        canvas.blitKeyed(spritePic, 0, 0, 4, 1, 10, 80, 0, 0x80);
        assertThat(canvas.pixelAt(10, 80)).isZero();
        assertThat(canvas.pixelAt(11, 80)).isEqualTo(0x55);
        assertThat(canvas.pixelAt(12, 80)).isEqualTo(0xFF);
        assertThat(canvas.pixelAt(13, 80)).isEqualTo(0x40);

        canvas.drawRectOutlineZeroBased(4, 49, 104, 159, 0xE9);
        assertThat(canvas.pixelAt(4, 49)).isEqualTo(0xE9);
        assertThat(canvas.pixelAt(104, 159)).isEqualTo(0xE9);
        assertThat(canvas.pixelAt(5, 50)).isEqualTo(0x02);

        canvas.blitCursor(iconMain, 0, 200, 100);
        assertThat(canvas.pixelAt(210, 110)).isEqualTo(17);
        assertThat(canvas.pixelAt(211, 100)).isEqualTo(0x02);
    }

    @Test
    @DisplayName("IndexedCanvas anchors right and down scroll cursors within 6 pixels of edges without clipping ink")
    void clampsRightAndDownScrollCursorsInsideViewport() {
        byte[] iconMainPixels = new byte[240 * 32];
        // Cursor 1 (left arrow, 6x11) at src(160, 1)
        for (int dy = 0; dy < 11; dy++) {
            for (int dx = 0; dx < 6; dx++) {
                iconMainPixels[((1 + dy) * 240) + (160 + dx)] = 10;
            }
        }
        // Cursor 2 (right arrow, 6x11) at src(176, 1)
        for (int dy = 0; dy < 11; dy++) {
            for (int dx = 0; dx < 6; dx++) {
                iconMainPixels[((1 + dy) * 240) + (176 + dx)] = 12;
            }
        }
        // Cursor 3 (up arrow, 11x6) at src(192, 1)
        for (int dy = 0; dy < 6; dy++) {
            for (int dx = 0; dx < 11; dx++) {
                iconMainPixels[((1 + dy) * 240) + (192 + dx)] = 14;
            }
        }
        // Cursor 4 (down arrow, 11x6) at src(208, 1)
        for (int dy = 0; dy < 6; dy++) {
            for (int dx = 0; dx < 11; dx++) {
                iconMainPixels[((1 + dy) * 240) + (208 + dx)] = 16;
            }
        }
        // Cursor 5 (crosshair, 11x11) at src(224, 1)
        iconMainPixels[(1 * 240) + 224] = 18;
        iconMainPixels[(11 * 240) + 234] = 18;
        var iconMain = dummyPicture(240, 32, iconMainPixels, new byte[768]);

        assertCursorBlitsAllNonZeroInk(iconMain, 1, 90, 100);
        assertCursorBlitsAllNonZeroInk(iconMain, 2, 318, 100);
        assertCursorBlitsAllNonZeroInk(iconMain, 3, 200, 50);
        assertCursorBlitsAllNonZeroInk(iconMain, 4, 200, 198);

        var canvas = new IndexedCanvas();
        canvas.clear(0);
        canvas.blitCursor(iconMain, 2, 318, 100);
        assertThat(canvas.pixelAt(314, 100)).isEqualTo(14);
        assertThat(canvas.pixelAt(319, 110)).isEqualTo(14);

        canvas.clear(0);
        canvas.blitCursor(iconMain, 4, 200, 198);
        assertThat(canvas.pixelAt(200, 194)).isEqualTo(18);
        assertThat(canvas.pixelAt(210, 199)).isEqualTo(18);

        // Non-2/4 cursors remain anchored at (mouseX, mouseY) and clip naturally at viewport edge.
        canvas.clear(0);
        canvas.blitCursor(iconMain, 5, 315, 195);
        assertThat(canvas.pixelAt(315, 195)).isEqualTo(20);
        assertThat(canvas.pixelAt(314, 195)).isZero();

        // Out-of-bounds mouse positions remain no-ops.
        canvas.clear(0);
        canvas.blitCursor(iconMain, 2, 320, 100);
        canvas.blitCursor(iconMain, 4, 200, 200);
        assertThat(canvas.pixelAt(314, 100)).isZero();
        assertThat(canvas.pixelAt(200, 194)).isZero();
    }

    @Test
    @DisplayName("MediaRoleRepository caches previous-frame and first-frame animations separately without collision")
    void cachesPreviousAndFirstFrameAnimationsSeparately() throws IOException {
        byte[] animBytes = buildSpidyAnim(
                2,
                2,
                List.of(new byte[] {1, 2, 3, 4}, new byte[] {(byte) 0x81, (byte) 0xC1, 90, (byte) 0x82}, new byte[] {
                    (byte) 0x82, 5, (byte) 0x81
                }));
        Path root = tempDir.resolve("anim-cache");
        Files.createDirectories(root.resolve("ANIM"));
        Path animFile = Files.write(root.resolve("ANIM/MAIN1.ANI"), animBytes);
        var recipe = new MediaRecipe(
                "synthetic-anim",
                1,
                "test",
                4,
                List.of(new MediaRecipe.RequiredMember(
                        "anim.spidy",
                        CommandRoomAnimAsset.of(1).canonicalRelativePath(),
                        animBytes.length,
                        MediaAdmission.sha256Hex(animBytes))));
        AdmittedMediaSet admitted = ((MediaAdmissionResult.Admitted) MediaAdmission.admit(root, recipe)).mediaSet();
        var repo = new MediaRoleRepository();

        List<IndexedPicture> prevFrames = repo.readAnimFrames(admitted, CommandRoomAnimAsset.of(1));
        List<IndexedPicture> firstFrames = repo.readAnimFramesFirstFrame(admitted, CommandRoomAnimAsset.of(1));

        assertThat(prevFrames).hasSize(3);
        assertThat(firstFrames).hasSize(3);
        assertThat(prevFrames.get(2).indexAt(1, 0)).isEqualTo(90);
        assertThat(firstFrames.get(2).indexAt(1, 0)).isEqualTo(2);
        assertThat(repo.readAnimFrames(admitted, CommandRoomAnimAsset.of(1))).isSameAs(prevFrames);
        assertThat(repo.readAnimFramesFirstFrame(admitted, CommandRoomAnimAsset.of(1)))
                .isSameAs(firstFrames);

        repo.evictAll();
        animBytes[animBytes.length - 1] ^= 1;
        Files.write(animFile, animBytes);
        assertThat(repo.readAnimFramesFirstFrame(admitted, CommandRoomAnimAsset.of(1)))
                .isEqualTo(firstFrames);
    }

    @Test
    @DisplayName("CharsetBlitter writes opaque (px + baseColour) boxes that cleanly erase trailing caption cells")
    void overwritesTrailingCellsWithOpaqueCharsetBoxes() {
        byte[] sheetPx = new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT];
        // Draw ink {1, 2} at glyph ordinal 1 ('B' on col=1, row=0 -> x=16 in Floppy 20x16).
        sheetPx[16] = 1;
        sheetPx[320 + 17] = 2;
        var sheet = new CharsetGlyphSheet(false, sheetPx, "a".repeat(64));

        var canvas = new IndexedCanvas();
        canvas.clear(0x24);
        CharsetBlitter.drawText6x8(canvas, sheet, 16, 37, 18, "BBBB", 0x34);
        assertThat(canvas.pixelAt(22, 37)).isEqualTo(0x35);
        assertThat(canvas.pixelAt(23, 38)).isEqualTo(0x36);

        // Overwrite with shorter caption width 18: trailing cell pixel must revert to background 0x34, not keep old
        // ink.
        CharsetBlitter.drawText6x8(canvas, sheet, 16, 37, 18, "B", 0x34);
        assertThat(canvas.pixelAt(16, 37)).isEqualTo(0x35);
        assertThat(canvas.pixelAt(22, 37)).isEqualTo(0x34);
        assertThat(canvas.pixelAt(23, 38)).isEqualTo(0x34);
    }

    @Test
    @DisplayName("CharsetBlitter maps Unicode dashes and typographic quotes to canonical ASCII bitmap glyphs")
    void mapsUnicodeDashesAndTypographicQuotesToAsciiGlyphs() {
        byte[] sheetPx = new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT];
        for (char glyph : List.of('-', '\'', '"', 'A', 'B', 'C', 'D', 'E')) {
            int ordinal = CharsetGlyphSheet.BASE_GLYPH_ORDER.indexOf(glyph);
            int srcX = (ordinal % 20) * 16;
            int srcY = (ordinal / 20) * 8;
            sheetPx[(srcY * CharsetGlyphSheet.SHEET_WIDTH) + srcX] = 1;
            sheetPx[((srcY + 1) * CharsetGlyphSheet.SHEET_WIDTH) + (srcX + 1)] = 2;
        }
        var sheet = new CharsetGlyphSheet(false, sheetPx, "a".repeat(64));

        String unicode = "A\u2014B\u2013C\u2018D\u2019E\u201CF\u201D";
        String ascii = "A-B-C'D'E\"F\"";
        var unicodeCanvas = new IndexedCanvas();
        var asciiCanvas = new IndexedCanvas();
        unicodeCanvas.clear(0x00);
        asciiCanvas.clear(0x00);

        CharsetBlitter.drawText6x8(unicodeCanvas, sheet, 0, 0, unicode.length(), unicode, 0x34);
        CharsetBlitter.drawText6x8(asciiCanvas, sheet, 0, 0, ascii.length(), ascii, 0x34);

        // Em-dash (col 1) and en-dash (col 3) must draw '-' ink rather than blank fallback pixels.
        assertThat(unicodeCanvas.pixelAt(6, 0)).isEqualTo(0x35);
        assertThat(unicodeCanvas.pixelAt(7, 1)).isEqualTo(0x36);
        assertThat(unicodeCanvas.pixelAt(18, 0)).isEqualTo(0x35);
        assertThat(unicodeCanvas.pixelAt(19, 1)).isEqualTo(0x36);
        for (int y = 0; y < CharsetGlyphSheet.GLYPH_HEIGHT; y++) {
            for (int x = 0; x < unicode.length() * CharsetGlyphSheet.GLYPH_WIDTH; x++) {
                assertThat(unicodeCanvas.pixelAt(x, y)).isEqualTo(asciiCanvas.pixelAt(x, y));
            }
        }
    }

    @Test
    @DisplayName(
            "CD extended CP437 table maps authentic ordinals 80..99 (excluding 92), removes fallback hacks, and guards codepoints above 0xFF")
    void mapsAuthenticCdExtendedGlyphsAndRejectsFallbacksAndHighCodepoints() {
        byte[] sheetPx = new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT];
        var cdSheet = new CharsetGlyphSheet(true, sheetPx, "b".repeat(64));
        var floppySheet = new CharsetGlyphSheet(false, sheetPx, "c".repeat(64));

        int[][] authenticMappings = {
            {0x8E, 80},
            {0x99, 81},
            {0x9A, 82},
            {0x84, 83},
            {0x94, 84},
            {0x81, 85},
            {0xE1, 86},
            {0x01, 86},
            {0x88, 87},
            {0x82, 88},
            {0x8A, 89},
            {0x85, 90},
            {0x90, 91},
            {0x80, 93},
            {0x87, 94},
            {0x93, 95},
            {0x96, 96},
            {0x97, 97},
            {0x95, 98},
            {0x8D, 99}
        };
        for (int[] mapping : authenticMappings) {
            int cp437Byte = mapping[0];
            int ordinal = mapping[1];
            var expected = new CharsetGlyphSheet.GlyphRegion(
                    (ordinal % 40) * 8,
                    (ordinal / 40) * 8,
                    CharsetGlyphSheet.GLYPH_WIDTH,
                    CharsetGlyphSheet.GLYPH_HEIGHT);
            assertThat(cdSheet.glyphRegionFor((char) cp437Byte))
                    .as("CD byte 0x%02X -> ordinal %d", cp437Byte, ordinal)
                    .isEqualTo(expected);
        }

        CharsetGlyphSheet.GlyphRegion cdSpace = cdSheet.glyphRegionFor(' ');
        assertThat(cdSpace)
                .isEqualTo(new CharsetGlyphSheet.GlyphRegion(
                        (CharsetGlyphSheet.CD_SPACE_ORDINAL % 40) * 8,
                        (CharsetGlyphSheet.CD_SPACE_ORDINAL / 40) * 8,
                        CharsetGlyphSheet.GLYPH_WIDTH,
                        CharsetGlyphSheet.GLYPH_HEIGHT));

        // Exhaustively verify every byte in 0x00..0xFF outside BASE_GLYPH_ORDER and authenticMappings maps to space,
        // and confirm removed fallback hacks (0x83, 0x8C, 0x8B) resolve to space ordinal 76.
        var mappedBytes = new HashSet<Integer>();
        for (int[] mapping : authenticMappings) {
            mappedBytes.add(mapping[0]);
        }
        var ordinal92 = new CharsetGlyphSheet.GlyphRegion(
                (92 % 40) * 8, (92 / 40) * 8, CharsetGlyphSheet.GLYPH_WIDTH, CharsetGlyphSheet.GLYPH_HEIGHT);
        for (int byteVal = 0; byteVal <= 0xFF; byteVal++) {
            char ch = (char) byteVal;
            CharsetGlyphSheet.GlyphRegion region = cdSheet.glyphRegionFor(ch);
            assertThat(region)
                    .as("ordinal 92 must stay unmapped for 0x%02X", byteVal)
                    .isNotEqualTo(ordinal92);
            if (CharsetGlyphSheet.BASE_GLYPH_ORDER.indexOf(ch) < 0 && !mappedBytes.contains(byteVal)) {
                assertThat(region)
                        .as("Unmapped or removed CD byte 0x%02X must resolve to CD space", byteVal)
                        .isEqualTo(cdSpace);
            }
        }

        // Codepoints above 0xFF must not alias CP437 low bytes via masking.
        for (char high : new char[] {'\u0100', '\u0101', '\u0182', '\u018E', '\u01E1', '\u208E', '\uFFFF'}) {
            assertThat(cdSheet.glyphRegionFor(high))
                    .as("High codepoint U+%04X must resolve to CD space", (int) high)
                    .isEqualTo(cdSpace);
        }

        var floppyBlank = new CharsetGlyphSheet.GlyphRegion(
                (CharsetGlyphSheet.FLOPPY_BLANK_ORDINAL % 20) * 16,
                (CharsetGlyphSheet.FLOPPY_BLANK_ORDINAL / 20) * 8,
                CharsetGlyphSheet.GLYPH_WIDTH,
                CharsetGlyphSheet.GLYPH_HEIGHT);
        assertThat(floppyBlank).isEqualTo(new CharsetGlyphSheet.GlyphRegion(288, 24, 6, 8));
        for (char nonBase : new char[] {'\u008E', '\u0001', '\u0083', '\u008C', '\u008B', '\u018E', '\uFFFF'}) {
            assertThat(floppySheet.glyphRegionFor(nonBase))
                    .as("Floppy codepoint U+%04X must resolve to blank ordinal 78", (int) nonBase)
                    .isEqualTo(floppyBlank);
        }
    }

    @Test
    @DisplayName(
            "Unicode charset mapping separates U+00E1 from CP437 0xE1, expands ligatures on Floppy, composes NFC on CD, and supports transparent blitting")
    void mapsUnicodeGlyphsNormalisesPerEditionAndBlitsTransparently() {
        byte[] cdSheetPx = new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT];
        byte[] floppySheetPx = new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT];
        // Put recognisable {1, 2} ink on CD ordinal 86 ('ß') and ordinal 88 ('é'), and Floppy base 's' and 'e'.
        markGlyph(cdSheetPx, true, 86, 1, 2);
        markGlyph(cdSheetPx, true, 88, 2, 1);
        markGlyph(floppySheetPx, false, CharsetGlyphSheet.BASE_GLYPH_ORDER.indexOf('s'), 1, 2);
        markGlyph(floppySheetPx, false, CharsetGlyphSheet.BASE_GLYPH_ORDER.indexOf('e'), 2, 1);
        var cdSheet = new CharsetGlyphSheet(true, cdSheetPx, "d".repeat(64));
        var floppySheet = new CharsetGlyphSheet(false, floppySheetPx, "e".repeat(64));

        CharsetGlyphSheet.GlyphRegion cdSpace = cdSheet.glyphRegionForUnicode(' ');
        CharsetGlyphSheet.GlyphRegion cdSharpS = cdRegion(86);
        CharsetGlyphSheet.GlyphRegion cdEAcute = cdRegion(88);

        // Legacy CP437 0xE1 still resolves to ordinal 86 ('ß'), while Unicode U+00E1 ('á') resolves to space.
        assertThat(cdSheet.glyphRegionFor((char) 0xE1)).isEqualTo(cdSharpS);
        assertThat(cdSheet.glyphRegionForUnicode('\u00E1')).isEqualTo(cdSpace);
        assertThat(cdSheet.canRenderUnicodeDirectly('\u00E1')).isFalse();
        assertThat(cdSheet.glyphRegionForUnicode('\u00DF')).isEqualTo(cdSharpS);
        assertThat(cdSheet.canRenderUnicodeDirectly('\u00DF')).isTrue();
        assertThat(cdSheet.glyphRegionForUnicode('\u00E9')).isEqualTo(cdEAcute);
        assertThat(cdSheet.canRenderUnicodeDirectly('\u00E9')).isTrue();
        assertThat(cdSheet.canRenderUnicodeDirectly('\u00E2')).isFalse();
        assertThat(cdSheet.canRenderUnicodeDirectly('\u0416')).isFalse();
        assertThat(cdSheet.glyphRegionForUnicode('\u0416')).isEqualTo(cdSpace);

        // Authentic 19 CD Unicode mappings must match ordinals 80..99 (excluding 92).
        int[][] cdUnicodeMappings = {
            {'\u00C4', 80}, {'\u00D6', 81}, {'\u00DC', 82}, {'\u00E4', 83}, {'\u00F6', 84},
            {'\u00FC', 85}, {'\u00DF', 86}, {'\u00EA', 87}, {'\u00E9', 88}, {'\u00E8', 89},
            {'\u00E0', 90}, {'\u00C9', 91}, {'\u00C7', 93}, {'\u00E7', 94}, {'\u00F4', 95},
            {'\u00FB', 96}, {'\u00F9', 97}, {'\u00F2', 98}, {'\u00EC', 99}
        };
        for (int[] mapping : cdUnicodeMappings) {
            char ch = (char) mapping[0];
            assertThat(cdSheet.glyphRegionForUnicode(ch))
                    .as("CD Unicode U+%04X -> ordinal %d", (int) ch, mapping[1])
                    .isEqualTo(cdRegion(mapping[1]));
            assertThat(cdSheet.canRenderUnicodeDirectly(ch)).isTrue();
            assertThat(floppySheet.canRenderUnicodeDirectly(ch)).isFalse();
        }

        // Floppy expands German sharp-s and ligatures 1-to-2 and strips NFD combining marks.
        assertThat(CharsetBlitter.normaliseUnicodeForSheet(
                        "Stra\u00DFe \u1E9E \u00C6\u00E6 \u0152\u0153 Caf\u00E9", false))
                .isEqualTo("Strasse SS AEae OEoe Cafe");
        // CD composes combining sequences to NFC so 'e' + U+0301 resolves to ordinal 88 ('é').
        assertThat(CharsetBlitter.normaliseUnicodeForSheet("e\u0301", true)).isEqualTo("\u00E9");

        var cdCanvas = new IndexedCanvas();
        cdCanvas.clear(0x20);
        CharsetBlitter.drawText6x8(cdCanvas, cdSheet, 0, 0, 2, "\u00DF" + "e\u0301", 0x30);
        assertThat(cdCanvas.pixelAt(0, 0)).isEqualTo(0x31);
        assertThat(cdCanvas.pixelAt(1, 1)).isEqualTo(0x32);
        assertThat(cdCanvas.pixelAt(6, 0)).isEqualTo(0x32);
        assertThat(cdCanvas.pixelAt(7, 1)).isEqualTo(0x31);

        // Legacy CP437 blitter still maps 0xE1 directly to ordinal 86.
        var cp437Canvas = new IndexedCanvas();
        cp437Canvas.clear(0x20);
        CharsetBlitter.drawCp437Text6x8(cp437Canvas, cdSheet, 0, 0, 1, "\u00E1", 0x30);
        assertThat(cp437Canvas.pixelAt(0, 0)).isEqualTo(0x31);
        assertThat(cp437Canvas.pixelAt(1, 1)).isEqualTo(0x32);

        // Transparent blitter preserves background pixels wherever rawGlyphPx == 0.
        var transparentCanvas = new IndexedCanvas();
        transparentCanvas.clear(0x77);
        CharsetBlitter.drawTransparentText6x8(transparentCanvas, floppySheet, 0, 0, 2, "s", 0x40);
        assertThat(transparentCanvas.pixelAt(0, 0)).isEqualTo(0x41);
        assertThat(transparentCanvas.pixelAt(1, 1)).isEqualTo(0x42);
        assertThat(transparentCanvas.pixelAt(2, 0)).isEqualTo(0x77);
        assertThat(transparentCanvas.pixelAt(6, 0)).isEqualTo(0x77);
    }

    private static void markGlyph(byte[] sheetPx, boolean cdLayout, int ordinal, int px0, int px1) {
        int cols = cdLayout ? 40 : 20;
        int pitchX = cdLayout ? 8 : 16;
        int srcX = (ordinal % cols) * pitchX;
        int srcY = (ordinal / cols) * CharsetGlyphSheet.GLYPH_HEIGHT;
        sheetPx[(srcY * CharsetGlyphSheet.SHEET_WIDTH) + srcX] = (byte) px0;
        sheetPx[((srcY + 1) * CharsetGlyphSheet.SHEET_WIDTH) + (srcX + 1)] = (byte) px1;
    }

    private static CharsetGlyphSheet.GlyphRegion cdRegion(int ordinal) {
        return new CharsetGlyphSheet.GlyphRegion(
                (ordinal % 40) * 8, (ordinal / 40) * 8, CharsetGlyphSheet.GLYPH_WIDTH, CharsetGlyphSheet.GLYPH_HEIGHT);
    }

    @Test
    @DisplayName("SpidyAnimDecoder and RawTextSlots decode previous-frame deltas and mixed Pascal record fields")
    void decodesSpidyAnimPreviousFramesAndMixedRawRecords() throws PicFormatException, TextFormatException {
        byte[] frame1Payload = new byte[] {(byte) 0xC4, 0x05}; // fill 4 pixels with 5
        byte[] frame2Payload = new byte[] {(byte) 0x82, 0x09, (byte) 0x81}; // skip 2, literal 9, skip 1
        byte[] anim = buildSpidyAnim(2, 2, List.of(frame1Payload, frame2Payload));

        List<SpidyAnimDecoder.Frame> frames = SpidyAnimDecoder.decodePreviousFrame(anim);
        assertThat(frames).hasSize(2);
        assertThat(frames.get(0).indices()).containsExactly(5, 5, 5, 5);
        assertThat(frames.get(1).indices()).containsExactly(5, 5, 9, 5);

        byte[] badOddWidth = buildSpidyAnim(3, 2, List.of(new byte[] {(byte) 0xC6, 1}));
        assertThatThrownBy(() -> SpidyAnimDecoder.decodePreviousFrame(badOddWidth))
                .isInstanceOf(PicFormatException.class);

        byte[] mixed = new byte[5 + 7 + 5];
        mixed[0] = 2;
        mixed[1] = 'H';
        mixed[2] = 'i';
        mixed[5] = 3;
        mixed[6] = 'P';
        mixed[7] = 'r';
        mixed[8] = 'o';
        mixed[12] = 1;
        mixed[13] = '!';
        List<List<String>> rows = RawTextSlots.decodeMixedRecordFields(mixed, 4, 6, 4);
        assertThat(rows).containsExactly(List.of("Hi", "Pro", "!"));

        assertThatThrownBy(() -> RawTextSlots.decodeMixedRecordFields(new byte[5], 4, 6))
                .isInstanceOf(TextFormatException.class);
    }

    private static void assertCursorBlitsAllNonZeroInk(IndexedPicture iconMain, int cursorId, int mouseX, int mouseY) {
        int srcBaseX = 144 + (cursorId * 16);
        int srcBaseY = 1;
        int sourceInkPixels = 0;
        for (int dy = 0; dy < 11; dy++) {
            for (int dx = 0; dx < 11; dx++) {
                if (iconMain.indexAt(srcBaseX + dx, srcBaseY + dy) != 0) {
                    sourceInkPixels++;
                }
            }
        }
        assertThat(sourceInkPixels).as("Cursor %d source ink pixels", cursorId).isGreaterThan(0);

        var cursorCanvas = new IndexedCanvas();
        cursorCanvas.clear(0);
        cursorCanvas.blitCursor(iconMain, cursorId, mouseX, mouseY);
        int blittedInkPixels = 0;
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                if (cursorCanvas.pixelAt(x, y) != 0) {
                    blittedInkPixels++;
                }
            }
        }
        assertThat(blittedInkPixels)
                .as("Cursor %d blitted ink pixels at (%d,%d)", cursorId, mouseX, mouseY)
                .isEqualTo(sourceInkPixels);
    }

    private static void assertContrast(VgaDac dac, int bgSlot, int fgSlot) {
        int diff = Math.abs(dac.luma(fgSlot) - dac.luma(bgSlot));
        assertThat(diff)
                .as("Luminance contrast between 0x%02X and 0x%02X", bgSlot, fgSlot)
                .isGreaterThanOrEqualTo(40);
    }

    private static IndexedPicture dummyPicture(int width, int height, int fillIndex, byte[] rawPal768) {
        byte[] pixels = new byte[width * height];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (byte) fillIndex;
        }
        return dummyPicture(width, height, pixels, rawPal768);
    }

    private static IndexedPicture dummyPicture(int width, int height, byte[] pixels, byte[] rawPal768) {
        return new IndexedPicture(width, height, pixels, rawPal768, "1".repeat(64));
    }

    private static byte[] buildSpidyAnim(int width, int height, List<byte[]> payloads) {
        var out = new ByteArrayOutputStream();
        byte[] magic = "SpidyAnim".getBytes(StandardCharsets.US_ASCII);
        for (byte[] payload : payloads) {
            out.write(payload.length & 0xFF);
            out.write((payload.length >>> 8) & 0xFF);
            out.writeBytes(magic);
            out.write(width & 0xFF);
            out.write((width >>> 8) & 0xFF);
            out.write(height & 0xFF);
            out.write((height >>> 8) & 0xFF);
            out.writeBytes(payload);
        }
        return out.toByteArray();
    }
}
