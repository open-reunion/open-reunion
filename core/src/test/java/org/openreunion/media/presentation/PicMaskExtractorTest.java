package org.openreunion.media.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PicMaskExtractorTest {
    private static final int FULL_WIDTH = 320;
    private static final int FULL_HEIGHT = 151;
    private static final int RADAR_CENTRE_X = 79;
    private static final int RADAR_CENTRE_Y = 75;
    private static final int RADAR_RADIUS = 65;

    private static final int[][] WINDSCREEN_SEEDS = {
        {160, 35}, {8, 16}, {310, 18}, {21, 76}, {298, 75}, {55, 53}, {262, 53}
    };

    @Test
    @DisplayName("extractSpaceCombatRadar rejects null input")
    void extractSpaceCombatRadarRejectsNull() {
        assertThatThrownBy(() -> PicMaskExtractor.extractSpaceCombatRadar(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("extractCockpitWindscreen rejects null input")
    void extractCockpitWindscreenRejectsNull() {
        assertThatThrownBy(() -> PicMaskExtractor.extractCockpitWindscreen(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("PicMask enforces dimension, span-bound, and defensive-copy invariants")
    void picMaskEnforcesInvariants() {
        var mutable = new ArrayList<PicMask.RowSpan>();
        mutable.add(new PicMask.RowSpan(10, 5, 12));
        var mask = new PicMask(320, 151, mutable, false);
        mutable.clear();

        assertThat(mask.rowSpans()).containsExactly(new PicMask.RowSpan(10, 5, 12));
        assertThat(mask.pixelCount()).isEqualTo(12);
        assertThat(mask.contains(5, 10)).isTrue();
        assertThat(mask.contains(16, 10)).isTrue();
        assertThat(mask.contains(17, 10)).isFalse();
        assertThat(mask.contains(4, 10)).isFalse();

        assertThatThrownBy(() -> new PicMask(0, 151, List.of(), false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PicMask(320, 151, List.of(new PicMask.RowSpan(151, 0, 1)), false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PicMask(320, 151, List.of(new PicMask.RowSpan(0, 315, 6)), false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PicMask.RowSpan(-1, 0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PicMask.RowSpan(0, -1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PicMask.RowSpan(0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "extractSpaceCombatRadar recovers a closed circular cutout while excluding borders and right-pane pixels")
    void extractsClosedRadarCircle() {
        byte[] pixels = filledBuffer(FULL_WIDTH, FULL_HEIGHT, (byte) 7);
        int expectedPixels = 0;
        for (int y = 0; y < FULL_HEIGHT; y++) {
            for (int x = 0; x < 160; x++) {
                int dx = x - RADAR_CENTRE_X;
                int dy = y - RADAR_CENTRE_Y;
                if ((dx * dx) + (dy * dy) <= RADAR_RADIUS * RADAR_RADIUS) {
                    pixels[(y * FULL_WIDTH) + x] = 0;
                    expectedPixels++;
                }
            }
            // Leave matching zero indices across the right pane to ensure BFS remains confined to x < 160.
            for (int x = 160; x < FULL_WIDTH; x++) {
                pixels[(y * FULL_WIDTH) + x] = 0;
            }
        }

        PicMask mask = PicMaskExtractor.extractSpaceCombatRadar(syntheticPicture(FULL_WIDTH, FULL_HEIGHT, pixels));

        assertThat(mask.isSyntheticFallback()).isFalse();
        assertThat(mask.width()).isEqualTo(FULL_WIDTH);
        assertThat(mask.height()).isEqualTo(FULL_HEIGHT);
        assertThat(mask.pixelCount()).isEqualTo(expectedPixels);
        assertThat(mask.rowSpans()).hasSize((RADAR_RADIUS * 2) + 1);
        assertThat(mask.contains(RADAR_CENTRE_X, RADAR_CENTRE_Y)).isTrue();
        assertThat(mask.contains(0, RADAR_CENTRE_Y)).isFalse();
        assertThat(mask.contains(159, RADAR_CENTRE_Y)).isFalse();
        assertThat(mask.contains(160, RADAR_CENTRE_Y)).isFalse();
        assertThat(mask.contains(240, RADAR_CENTRE_Y)).isFalse();
    }

    @Test
    @DisplayName(
            "extractSpaceCombatRadar falls back to the analytic radius-65 circle on blank, undersized, or tiny cutouts")
    void radarFallsBackOnBlankUndersizedOrTinyInputs() {
        byte[] blank = new byte[FULL_WIDTH * FULL_HEIGHT];
        PicMask fromBlank = PicMaskExtractor.extractSpaceCombatRadar(syntheticPicture(FULL_WIDTH, FULL_HEIGHT, blank));
        assertSyntheticRadarDisk(fromBlank);

        byte[] undersizedWidth = filledBuffer(159, FULL_HEIGHT, (byte) 0);
        assertSyntheticRadarDisk(
                PicMaskExtractor.extractSpaceCombatRadar(syntheticPicture(159, FULL_HEIGHT, undersizedWidth)));

        byte[] undersizedHeight = filledBuffer(160, 150, (byte) 0);
        assertSyntheticRadarDisk(
                PicMaskExtractor.extractSpaceCombatRadar(syntheticPicture(160, 150, undersizedHeight)));

        byte[] tiny = filledBuffer(FULL_WIDTH, FULL_HEIGHT, (byte) 5);
        for (int y = RADAR_CENTRE_Y - 10; y <= RADAR_CENTRE_Y + 10; y++) {
            for (int x = RADAR_CENTRE_X - 10; x <= RADAR_CENTRE_X + 10; x++) {
                tiny[(y * FULL_WIDTH) + x] = 0;
            }
        }
        assertSyntheticRadarDisk(
                PicMaskExtractor.extractSpaceCombatRadar(syntheticPicture(FULL_WIDTH, FULL_HEIGHT, tiny)));
    }

    @Test
    @DisplayName("extractSpaceCombatRadar falls back when the fill leaks to the left-pane boundary")
    void radarFallsBackOnBoundaryLeak() {
        byte[] pixels = filledBuffer(FULL_WIDTH, FULL_HEIGHT, (byte) 3);
        for (int y = 20; y <= 130; y++) {
            for (int x = 20; x <= 140; x++) {
                pixels[(y * FULL_WIDTH) + x] = 0;
            }
        }
        for (int x = 0; x <= 20; x++) {
            pixels[(RADAR_CENTRE_Y * FULL_WIDTH) + x] = 0;
        }

        PicMask mask = PicMaskExtractor.extractSpaceCombatRadar(syntheticPicture(FULL_WIDTH, FULL_HEIGHT, pixels));

        assertSyntheticRadarDisk(mask);
    }

    @Test
    @DisplayName("extractCockpitWindscreen recovers all seven disconnected panes while excluding struts and console")
    void extractsAllSevenWindscreenPanes() {
        byte[] pixels = filledBuffer(FULL_WIDTH, FULL_HEIGHT, (byte) 9);
        int expectedPixels = 0;
        int[][] paneRects = {
            {100, 10, 120, 50}, // seed (160, 35)
            {0, 8, 24, 24}, // seed (8, 16)
            {296, 8, 24, 24}, // seed (310, 18)
            {10, 66, 24, 20}, // seed (21, 76)
            {286, 65, 24, 20}, // seed (298, 75)
            {44, 44, 24, 18}, // seed (55, 53)
            {250, 44, 24, 18} // seed (262, 53)
        };
        for (int[] rect : paneRects) {
            for (int y = rect[1]; y < rect[1] + rect[3]; y++) {
                for (int x = rect[0]; x < rect[0] + rect[2]; x++) {
                    pixels[(y * FULL_WIDTH) + x] = 0;
                    expectedPixels++;
                }
            }
        }
        // Place an unseeded raw-zero hole in the lower console to confirm BFS ignores non-pane regions.
        pixels[(130 * FULL_WIDTH) + 160] = 0;

        PicMask mask = PicMaskExtractor.extractCockpitWindscreen(syntheticPicture(FULL_WIDTH, FULL_HEIGHT, pixels));

        assertThat(mask.isSyntheticFallback()).isFalse();
        assertThat(mask.width()).isEqualTo(FULL_WIDTH);
        assertThat(mask.height()).isEqualTo(FULL_HEIGHT);
        assertThat(mask.pixelCount()).isEqualTo(expectedPixels);
        for (int[] seed : WINDSCREEN_SEEDS) {
            assertThat(mask.contains(seed[0], seed[1])).isTrue();
        }
        assertThat(mask.contains(0, 0)).isFalse();
        assertThat(mask.contains(319, 0)).isFalse();
        assertThat(mask.contains(160, 130)).isFalse();
        assertThat(mask.contains(80, 40)).isFalse();
    }

    @Test
    @DisplayName(
            "extractCockpitWindscreen falls back to the rectangular upper viewport on blank, undersized, leaking, or tiny inputs")
    void windscreenFallsBackOnInvalidArtwork() {
        byte[] blank = new byte[FULL_WIDTH * FULL_HEIGHT];
        assertSyntheticWindscreen(
                PicMaskExtractor.extractCockpitWindscreen(syntheticPicture(FULL_WIDTH, FULL_HEIGHT, blank)));

        byte[] undersized = filledBuffer(319, FULL_HEIGHT, (byte) 0);
        assertSyntheticWindscreen(
                PicMaskExtractor.extractCockpitWindscreen(syntheticPicture(319, FULL_HEIGHT, undersized)));

        byte[] consoleLeak = filledBuffer(FULL_WIDTH, FULL_HEIGHT, (byte) 4);
        for (int y = 20; y <= 120; y++) {
            for (int x = 140; x <= 180; x++) {
                consoleLeak[(y * FULL_WIDTH) + x] = 0;
            }
        }
        assertSyntheticWindscreen(
                PicMaskExtractor.extractCockpitWindscreen(syntheticPicture(FULL_WIDTH, FULL_HEIGHT, consoleLeak)));

        byte[] cornerLeak = filledBuffer(FULL_WIDTH, FULL_HEIGHT, (byte) 4);
        for (int y = 10; y <= 50; y++) {
            for (int x = 120; x <= 200; x++) {
                cornerLeak[(y * FULL_WIDTH) + x] = 0;
            }
        }
        for (int y = 0; y <= 16; y++) {
            for (int x = 0; x <= 8; x++) {
                cornerLeak[(y * FULL_WIDTH) + x] = 0;
            }
        }
        assertSyntheticWindscreen(
                PicMaskExtractor.extractCockpitWindscreen(syntheticPicture(FULL_WIDTH, FULL_HEIGHT, cornerLeak)));

        byte[] tiny = filledBuffer(FULL_WIDTH, FULL_HEIGHT, (byte) 4);
        for (int y = 30; y < 40; y++) {
            for (int x = 155; x < 165; x++) {
                tiny[(y * FULL_WIDTH) + x] = 0;
            }
        }
        assertSyntheticWindscreen(
                PicMaskExtractor.extractCockpitWindscreen(syntheticPicture(FULL_WIDTH, FULL_HEIGHT, tiny)));
    }

    private static void assertSyntheticRadarDisk(PicMask mask) {
        assertThat(mask.isSyntheticFallback()).isTrue();
        assertThat(mask.width()).isEqualTo(FULL_WIDTH);
        assertThat(mask.height()).isEqualTo(FULL_HEIGHT);
        assertThat(mask.rowSpans()).hasSize((RADAR_RADIUS * 2) + 1);
        assertThat(mask.contains(RADAR_CENTRE_X, RADAR_CENTRE_Y)).isTrue();
        assertThat(mask.contains(RADAR_CENTRE_X, 10)).isTrue();
        assertThat(mask.contains(RADAR_CENTRE_X, 140)).isTrue();
        assertThat(mask.contains(RADAR_CENTRE_X, 9)).isFalse();
        assertThat(mask.contains(RADAR_CENTRE_X, 141)).isFalse();
        assertThat(mask.contains(14, RADAR_CENTRE_Y)).isTrue();
        assertThat(mask.contains(144, RADAR_CENTRE_Y)).isTrue();
        assertThat(mask.contains(13, RADAR_CENTRE_Y)).isFalse();
        assertThat(mask.contains(145, RADAR_CENTRE_Y)).isFalse();
    }

    private static void assertSyntheticWindscreen(PicMask mask) {
        assertThat(mask.isSyntheticFallback()).isTrue();
        assertThat(mask.width()).isEqualTo(FULL_WIDTH);
        assertThat(mask.height()).isEqualTo(FULL_HEIGHT);
        assertThat(mask.rowSpans()).hasSize(101);
        assertThat(mask.pixelCount()).isEqualTo(101 * 288);
        assertThat(mask.contains(16, 4)).isTrue();
        assertThat(mask.contains(303, 104)).isTrue();
        assertThat(mask.contains(15, 4)).isFalse();
        assertThat(mask.contains(304, 104)).isFalse();
        assertThat(mask.contains(160, 3)).isFalse();
        assertThat(mask.contains(160, 105)).isFalse();
    }

    private static byte[] filledBuffer(int width, int height, byte fill) {
        var pixels = new byte[width * height];
        Arrays.fill(pixels, fill);
        return pixels;
    }

    private static IndexedPicture syntheticPicture(int width, int height, byte[] pixels) {
        return new IndexedPicture(width, height, pixels, new byte[IndexedPicture.PALETTE_BYTES], "sha-src");
    }
}
