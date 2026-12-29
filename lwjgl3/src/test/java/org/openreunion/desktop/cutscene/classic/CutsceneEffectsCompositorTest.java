package org.openreunion.desktop.cutscene.classic;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.desktop.cutscene.CueTrigger;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverride;
import org.openreunion.desktop.cutscene.RevealEffect;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowMode12Slide;
import org.openreunion.media.asset.AnimAsset;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.media.presentation.VgaDac;

class CutsceneEffectsCompositorTest {
    private static final long SHAKE_SEED = 0x5245554E494F4EL;

    @Test
    @DisplayName(
            "Mode 12h 5-strip composition blits 100-row bands, zeroes columns past narrow 636px strips, and maps palette slots")
    void composesFiveMode12StripsWithNarrowRightPaddingZeroed() {
        var compositor = new CutsceneEffectsCompositor();
        var palettes = new CutscenePaletteEngine();
        var dac = new VgaDac();

        CutsceneAssetSource assets = new CutsceneAssetSource() {
            @Override
            public IndexedPicture readIndexedPicture(PictureAsset asset) {
                String canonicalPath = asset.canonicalRelativePath();
                int stripNum = canonicalPath.charAt(canonicalPath.length() - 5) - '0';
                int width = stripNum == 5 ? 636 : 640;
                int height = stripNum == 5 ? 80 : 100;
                byte[] pixels = new byte[width * height];
                Arrays.fill(pixels, (byte) stripNum);
                byte[] rawPal = new byte[IndexedPicture.PALETTE_BYTES];
                rawPal[stripNum * 3] = (byte) ((stripNum * 10) << 2);
                return new IndexedPicture(width, height, pixels, rawPal, "src-" + stripNum);
            }

            @Override
            public byte[] readCutscenePalette(PictureAsset asset) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<IndexedPicture> decodeAnimFrames(AnimAsset asset, boolean firstFrameComposition) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<IndexedPicture> decodeAnimFramesRange(
                    AnimAsset asset, int startFrameInclusive, int endFrameExclusive, boolean accumulateBeforeStart) {
                throw new UnsupportedOperationException();
            }
        };

        // Pre-seed DAC slot 0 to non-zero to confirm loadMode12Strips blacks DAC before target commit.
        byte[] preSeed = new byte[IndexedPicture.PALETTE_BYTES];
        preSeed[0] = 55;
        preSeed[1] = 55;
        preSeed[2] = 55;
        dac.loadSixBitPalette(preSeed);
        compositor.loadMode12Strips(
                assets,
                palettes,
                dac,
                ShowMode12Slide.introSlide(
                        "19", CueTrigger.IMMEDIATE, 0, CueTrigger.IMMEDIATE, RevealEffect.INSTANT_CUT));
        assertThat(dac.sixBitChannel(0, 0)).isZero();
        Mode12Canvas m12 = compositor.mode12Canvas();
        assertThat(m12.pixelAt(0, 0)).isEqualTo(1);
        assertThat(m12.pixelAt(639, 99)).isEqualTo(1);
        assertThat(m12.pixelAt(639, 100)).isEqualTo(2);
        assertThat(m12.pixelAt(639, 199)).isEqualTo(2);
        assertThat(m12.pixelAt(0, 200)).isEqualTo(3);
        assertThat(m12.pixelAt(639, 299)).isEqualTo(3);
        assertThat(m12.pixelAt(0, 300)).isEqualTo(4);
        assertThat(m12.pixelAt(639, 399)).isEqualTo(4);
        assertThat(m12.pixelAt(635, 479)).isEqualTo(5);
        for (int col = 636; col < Mode12Canvas.WIDTH; col++) {
            assertThat(m12.pixelAt(col, 400)).isZero();
            assertThat(m12.pixelAt(col, 479)).isZero();
        }
        palettes.commitTargetToCurrent();
        palettes.loadCurrentToDac(dac);
        assertThat(dac.sixBitChannel(Mode12Canvas.mappedDacSlot(5), 0)).isEqualTo(50);
    }

    @Test
    @DisplayName("ScrollStill composes bottom rows of next image above top rows of old image and commits final pixels")
    void scrollStillSplitsRowsAndCommitsNextBuffer() {
        var compositor = new CutsceneEffectsCompositor();
        var canvas = new IndexedCanvas();

        byte[] oldPixels = new byte[IndexedCanvas.PIXEL_COUNT];
        byte[] nextPixels = new byte[IndexedCanvas.PIXEL_COUNT];
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            Arrays.fill(oldPixels, y * IndexedCanvas.WIDTH, (y + 1) * IndexedCanvas.WIDTH, (byte) 10);
            Arrays.fill(nextPixels, y * IndexedCanvas.WIDTH, (y + 1) * IndexedCanvas.WIDTH, (byte) (50 + (y % 50)));
        }

        compositor.renderScrollFrame(oldPixels, nextPixels, 150, canvas);
        // topBytes = 50 rows of nextPixels starting at y=150, followed by 150 rows of oldPixels starting at y=0.
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(50 + (150 % 50));
        assertThat(canvas.pixelAt(0, 49)).isEqualTo(50 + (199 % 50));
        assertThat(canvas.pixelAt(0, 50)).isEqualTo(10);
        assertThat(canvas.pixelAt(0, 199)).isEqualTo(10);

        compositor.renderScrollFrame(oldPixels, nextPixels, 0, canvas);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(50);
        assertThat(canvas.pixelAt(0, 199)).isEqualTo(50 + (199 % 50));

        compositor.renderScrollFrame(oldPixels, nextPixels, 199, canvas);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(50 + (199 % 50));
        assertThat(canvas.pixelAt(0, 1)).isEqualTo(10);
        assertThat(canvas.pixelAt(0, 199)).isEqualTo(10);

        compositor.commitScrollResult(nextPixels, canvas);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(50);
        assertThat(compositor.snapshotPicBuffer()).isEqualTo(nextPixels);
    }

    @Test
    @DisplayName(
            "Flyby wraps stars across all 168 steps, enters planet and ship from left edge, and keys index 0 as transparent")
    void flybyCoversAll168StepsWithParallaxAndKeying() {
        var compositor = new CutsceneEffectsCompositor();
        var canvas = new IndexedCanvas();
        byte[] stars = new byte[IndexedCanvas.PIXEL_COUNT];
        byte[] planet = new byte[IndexedCanvas.PIXEL_COUNT];
        byte[] ship = new byte[IndexedCanvas.PIXEL_COUNT];
        byte[] compose = new byte[IndexedCanvas.PIXEL_COUNT];

        for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
            int rowLastBase = (IndexedCanvas.HEIGHT - 1) * IndexedCanvas.WIDTH;
            stars[x] = (byte) ((x % 200) + 1);
            stars[rowLastBase + x] = (byte) (((x + 17) % 200) + 1);
            planet[x] = (byte) (x % 2 == 0 ? 77 : 0);
            ship[x] = (byte) 99;
        }

        // Verify all 168 steps (0..167) across row 0 and row 199, entry thresholds, and ship-over-planet layering.
        for (int step = 0; step < 168; step++) {
            int starScrollX = ((step * 2) % IndexedCanvas.WIDTH) + 1;
            int planetWidth = Math.min(IndexedCanvas.WIDTH, Math.max((((step * 2) - 80) * 5) / 4, 0));
            int shipWidth = Math.min(IndexedCanvas.WIDTH, Math.max(((step * 2) - 176) * 2, 0));
            compositor.renderFlybyFrame(stars, planet, ship, compose, step, canvas);
            // Bottom row has zero planet/ship pixels so pure star wrap is checked across all 168 steps.
            assertThat(canvas.pixelAt(0, 199))
                    .as("step=%d bottom star col 0", step)
                    .isEqualTo(stars[
                                    ((IndexedCanvas.HEIGHT - 1) * IndexedCanvas.WIDTH)
                                            + IndexedCanvas.WIDTH
                                            - starScrollX]
                            & 0xFF);
            assertThat(canvas.pixelAt(starScrollX % IndexedCanvas.WIDTH, 199))
                    .as("step=%d bottom star wrap seam", step)
                    .isEqualTo(stars[
                                    ((IndexedCanvas.HEIGHT - 1) * IndexedCanvas.WIDTH)
                                            + (starScrollX == IndexedCanvas.WIDTH
                                                    ? IndexedCanvas.WIDTH - starScrollX
                                                    : 0)]
                            & 0xFF);
            if (step == 40) {
                assertThat(planetWidth).isZero();
            } else if (step == 41) {
                assertThat(planetWidth).isEqualTo(2);
                assertThat(canvas.pixelAt(0, 0)).isEqualTo(77); // even src col 318
                assertThat(canvas.pixelAt(1, 0)).isEqualTo(stars[IndexedCanvas.WIDTH - starScrollX + 1] & 0xFF);
            } else if (step == 88) {
                assertThat(shipWidth).isZero();
            } else if (step == 89) {
                assertThat(shipWidth).isEqualTo(4);
                assertThat(canvas.pixelAt(0, 0)).isEqualTo(99);
                assertThat(canvas.pixelAt(3, 0)).isEqualTo(99);
                assertThat(canvas.pixelAt(4, 0)).isEqualTo(77); // planet visible just right of ship
            } else if (step == 167) {
                assertThat(canvas.pixelAt(0, 0)).isEqualTo(99);
                assertThat(canvas.pixelAt(315, 0)).isEqualTo(99);
                assertThat(canvas.pixelAt(319, 0)).isNotEqualTo(99);
            }
        }
    }

    @Test
    @DisplayName(
            "applyShakeOffset copies interior sub-rectangle, clamps out-of-range offsets, ignores invalid amplitudes, and preserves outer border")
    void shakeUsesDeterministicSeedAndPreservesBorder() {
        var compositor = new CutsceneEffectsCompositor();
        var referenceRng = new SplittableRandom(SHAKE_SEED);
        var canvas = new IndexedCanvas();
        byte[] picPixels = new byte[IndexedCanvas.PIXEL_COUNT];
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                picPixels[(y * IndexedCanvas.WIDTH) + x] = (byte) ((x + (y * 3)) % 251 + 1);
            }
        }
        compositor.loadPicIntoBuffer(
                new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, picPixels, new byte[768], "s"));
        canvas.clear(200);

        int amp = 3;
        int dx = referenceRng.nextInt(amp);
        int dy = referenceRng.nextInt(amp);
        int origin = amp / 2;
        compositor.applyShakeOffset(amp, dx, dy, canvas);

        assertThat(canvas.pixelAt(0, 0)).isEqualTo(200);
        assertThat(canvas.pixelAt(319, 199)).isEqualTo(200);
        assertThat(canvas.pixelAt(318, 198)).isEqualTo(200);
        assertThat(canvas.pixelAt(origin, origin)).isEqualTo(picPixels[(dy * IndexedCanvas.WIDTH) + dx] & 0xFF);
        assertThat(canvas.pixelAt(origin + 10, origin + 5))
                .isEqualTo(picPixels[((dy + 5) * IndexedCanvas.WIDTH) + dx + 10] & 0xFF);

        // Out-of-range offsets are clamped to [0, amp - 1].
        compositor.applyShakeOffset(amp, -5, 99, canvas);
        assertThat(canvas.pixelAt(origin, origin)).isEqualTo(picPixels[((amp - 1) * IndexedCanvas.WIDTH)] & 0xFF);

        // Invalid amplitudes are ignored without mutating canvas.
        canvas.clear(77);
        compositor.applyShakeOffset(0, 0, 0, canvas);
        compositor.applyShakeOffset(IndexedCanvas.HEIGHT, 0, 0, canvas);
        assertThat(canvas.pixelAt(origin, origin)).isEqualTo(77);
    }

    @Test
    @DisplayName("blitAnimFrame copies full 320x200 frames directly and clears background before blitting sub-frames")
    void blitAnimFrameHandlesFullAndSubFrames() {
        var compositor = new CutsceneEffectsCompositor();
        var canvas = new IndexedCanvas();
        byte[] fullPixels = new byte[IndexedCanvas.PIXEL_COUNT];
        Arrays.fill(fullPixels, (byte) 44);
        compositor.blitAnimFrame(
                new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, fullPixels, new byte[768], "f"), canvas);
        assertThat(canvas.pixelAt(319, 199)).isEqualTo(44);

        byte[] subPixels = new byte[16 * 16];
        Arrays.fill(subPixels, (byte) 88);
        compositor.blitAnimFrame(new IndexedPicture(16, 16, subPixels, new byte[768], "s"), canvas);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(88);
        assertThat(canvas.pixelAt(15, 15)).isEqualTo(88);
        assertThat(canvas.pixelAt(16, 0)).isZero();
        assertThat(canvas.pixelAt(319, 199)).isZero();
    }

    @Test
    @DisplayName(
            "applyMode12Override quantises opaque pixels to nearest EGA-mapped colours while preserving transparent pixels and captions")
    void mode12OverrideQuantisesOpaquePixelsAndPreservesTransparentAreas() {
        var compositor = new CutsceneEffectsCompositor();
        var palettes = new CutscenePaletteEngine();
        var dac = new VgaDac();
        byte[] baseStrip = new byte[Mode12Canvas.WIDTH * 100];
        Arrays.fill(baseStrip, (byte) 3);
        byte[] rawPal = new byte[IndexedPicture.PALETTE_BYTES];
        // Set colour 0 = black, colour 3 = dark grey, colour 15 = white (matching INTROP greyscale layout).
        rawPal[3 * 3] = (byte) (16 << 2);
        rawPal[3 * 3 + 1] = (byte) (16 << 2);
        rawPal[3 * 3 + 2] = (byte) (16 << 2);
        rawPal[15 * 3] = (byte) (63 << 2);
        rawPal[15 * 3 + 1] = (byte) (63 << 2);
        rawPal[15 * 3 + 2] = (byte) (63 << 2);
        var stripPic = new IndexedPicture(Mode12Canvas.WIDTH, 100, baseStrip, rawPal, "src");
        compositor.mode12Canvas().blitStrip(0, 100, stripPic);
        compositor
                .mode12Canvas()
                .blitStrip(
                        400,
                        80,
                        new IndexedPicture(Mode12Canvas.WIDTH, 80, new byte[Mode12Canvas.WIDTH * 80], rawPal, "cap"));
        palettes.clearTarget();
        palettes.mapMode12StripPalette(rawPal);
        byte[] targetSixBit = palettes.snapshotTarget();

        byte[] rgba = new byte[Mode12Canvas.RGBA_BYTE_COUNT];
        // Opaque near-white pixel at (240, 100) — simulating a dome patch above y = 110 on INTROP/3X.
        int patchOffset = ((100 * Mode12Canvas.WIDTH) + 240) * 4;
        rgba[patchOffset] = (byte) 250;
        rgba[patchOffset + 1] = (byte) 250;
        rgba[patchOffset + 2] = (byte) 250;
        rgba[patchOffset + 3] = (byte) 255;
        // Semi-transparent pixel (alpha = 127) at (10, 10) must preserve original colour index 3.
        int partialOffset = ((10 * Mode12Canvas.WIDTH) + 10) * 4;
        rgba[partialOffset] = (byte) 255;
        rgba[partialOffset + 1] = (byte) 255;
        rgba[partialOffset + 2] = (byte) 255;
        rgba[partialOffset + 3] = (byte) 127;

        boolean applied = compositor.applyMode12Override(
                new CutsceneArtworkOverride(Mode12Canvas.WIDTH, Mode12Canvas.HEIGHT, rgba), targetSixBit);

        assertThat(applied).isTrue();
        assertThat(compositor.mode12Canvas().pixelAt(240, 100)).isEqualTo(15);
        assertThat(compositor.mode12Canvas().pixelAt(10, 10)).isEqualTo(3);
        assertThat(compositor.mode12Canvas().pixelAt(300, 440)).isZero();

        // Wrong dimensions leave the existing Mode 12h canvas untouched.
        assertThat(compositor.applyMode12Override(
                        new CutsceneArtworkOverride(320, 200, new byte[IndexedCanvas.RGBA_BYTE_COUNT]), targetSixBit))
                .isFalse();
        assertThat(compositor.mode12Canvas().pixelAt(240, 100)).isEqualTo(15);
        assertThat(dac.sixBitChannel(0, 0)).isZero();
    }

    @Test
    @DisplayName(
            "applyMode13OverrideToBuffer quantises opaque pixels to nearest 256-colour entry and ignores dimension mismatches")
    void mode13OverrideQuantisesOpaquePixelsAndRespectsAlpha() {
        var compositor = new CutsceneEffectsCompositor();
        byte[] targetSixBit = new byte[IndexedPicture.PALETTE_BYTES];
        targetSixBit[10 * 3] = 63; // pure red
        targetSixBit[20 * 3 + 2] = 63; // pure blue
        byte[] buffer = new byte[IndexedCanvas.PIXEL_COUNT];
        Arrays.fill(buffer, (byte) 7);

        byte[] rgba = new byte[IndexedCanvas.RGBA_BYTE_COUNT];
        int opaqueRed = ((20 * IndexedCanvas.WIDTH) + 30) * 4;
        rgba[opaqueRed] = (byte) 250;
        rgba[opaqueRed + 3] = (byte) 128;
        int opaqueBlue = ((25 * IndexedCanvas.WIDTH) + 35) * 4;
        rgba[opaqueBlue + 2] = (byte) 245;
        rgba[opaqueBlue + 3] = (byte) 255;
        int transparentPixel = ((1 * IndexedCanvas.WIDTH) + 1) * 4;
        rgba[transparentPixel] = (byte) 255;
        rgba[transparentPixel + 3] = (byte) 127;

        assertThat(compositor.applyMode13OverrideToBuffer(
                        buffer,
                        new CutsceneArtworkOverride(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, rgba),
                        targetSixBit))
                .isTrue();
        assertThat(buffer[(20 * IndexedCanvas.WIDTH) + 30] & 0xFF).isEqualTo(10);
        assertThat(buffer[(25 * IndexedCanvas.WIDTH) + 35] & 0xFF).isEqualTo(20);
        assertThat(buffer[(1 * IndexedCanvas.WIDTH) + 1] & 0xFF).isEqualTo(7);

        assertThat(compositor.applyMode13OverrideToBuffer(
                        buffer, new CutsceneArtworkOverride(10, 10, new byte[400]), targetSixBit))
                .isFalse();
        assertThat(buffer[(20 * IndexedCanvas.WIDTH) + 30] & 0xFF).isEqualTo(10);
    }
}
