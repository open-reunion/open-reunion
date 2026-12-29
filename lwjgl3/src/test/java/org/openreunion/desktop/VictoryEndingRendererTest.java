package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.media.asset.AnimAsset;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.session.SessionId;
import org.openreunion.session.projection.NavigationScreen;

class VictoryEndingRendererTest {

    @Test
    @DisplayName("verifyAllResources checks all 12 Victory picture assets separately from the single animation asset")
    void verifyAllResourcesSeparatesPicturesAndAnimations() {
        var pictures = new ArrayList<String>();
        var anims = new ArrayList<String>();
        var source = new VictoryEndingRenderer.VictoryVisualSource() {
            @Override
            public IndexedPicture readPicture(PictureAsset asset) {
                String canonicalPath = asset.canonicalRelativePath();
                pictures.add(canonicalPath);
                return solidPicture(canonicalPath, 1, 10);
            }

            @Override
            public List<IndexedPicture> readAnimFrames(AnimAsset asset) {
                String canonicalPath = asset.canonicalRelativePath();
                anims.add(canonicalPath);
                return List.of(solidPicture(canonicalPath, 1, 10));
            }
        };

        VictoryEndingRenderer.verifyAllResources(source);
        assertThat(pictures)
                .hasSize(12)
                .containsExactly(
                        "VICTORY/TX1.PIC",
                        "VICTORY/TX2.PIC",
                        "VICTORY/PAL1.PIC",
                        "VICTORY/RETURN.PIC",
                        "VICTORY/TX3.PIC",
                        "VICTORY/EARTH.PIC",
                        "VICTORY/END.PIC",
                        "VICTORY/TX4.PIC",
                        "VICTORY/TX5.PIC",
                        "VICTORY/CR1.PIC",
                        "VICTORY/CR2.PIC",
                        "VICTORY/CR3.PIC");
        assertThat(anims).containsExactly("VICTORY/ANIM1.ANI");
    }

    @Test
    @DisplayName("renderCreditsScroll clips 3 stacked 200-row pages cleanly across every scrollY from -5 to 805")
    void renderCreditsScrollClipsEveryRowFromNegativeFiveTo805() {
        var source = new SyntheticVictorySource();
        var canvas = new IndexedCanvas();
        var dac = new VgaDac();

        for (int scrollY = -5; scrollY <= 805; scrollY++) {
            VictoryEndingRenderer.renderCreditsScroll(canvas, dac, source, scrollY);
            assertThat(dac.sixBitChannel(0, 0)).isEqualTo(30); // CR1 palette always loaded
            for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
                int virtualY = scrollY + y;
                int expectedPixel;
                if (scrollY <= 0 || scrollY >= 800 || virtualY < 200 || virtualY >= 800) {
                    expectedPixel = 0;
                } else {
                    int page = (virtualY / 200); // 1 -> CR1, 2 -> CR2, 3 -> CR3
                    int rowInPage = virtualY % 200;
                    expectedPixel = (page * 60) + (rowInPage % 50) + 1;
                }
                assertThat(canvas.pixelAt(0, y))
                        .as("scrollY=%d col=0 row=%d virtualY=%d", scrollY, y, virtualY)
                        .isEqualTo(expectedPixel);
                assertThat(canvas.pixelAt(159, y))
                        .as("scrollY=%d col=159 row=%d virtualY=%d", scrollY, y, virtualY)
                        .isEqualTo(expectedPixel);
                assertThat(canvas.pixelAt(319, y))
                        .as("scrollY=%d col=319 row=%d virtualY=%d", scrollY, y, virtualY)
                        .isEqualTo(expectedPixel);
            }
        }
    }

    @Test
    @DisplayName(
            "renderVictoryEnding handles TX1..COMPLETED fades, distinct card art, ANIM1 frame clamping, RETURN flash, and final black hold")
    void renderVictoryEndingCoversAllStagesAndBoundaries() {
        var source = new SyntheticVictorySource();
        var canvas = new IndexedCanvas();
        var dac = new VgaDac();
        var ui = new DesktopUiState();
        ui.syncScreenTransition(SessionId.generate(), NavigationScreen.VICTORY_ENDING);

        // TX1 tick 0 -> black, tick 40 -> full brightness, tick 120 -> half fadeout.
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(11);
        assertThat(dac.sixBitChannel(0, 0)).isZero();
        advanceTicks(ui, 40);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(21);
        advanceTicks(ui, 80); // tick 120 -> scaleFullScreenBrightness(20, 40) = (21 * 20) / 40 = 10
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(10);
        advanceTicks(ui, 20); // tick 140 (TX1 endpoint) -> black
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isZero();

        // TX2 and PAL1 (fadeOutTicks=0 stays full brightness at lastTick) display distinct artwork and palettes.
        advanceUntilStage(ui, VictoryStage.TX2);
        advanceTicks(ui, 40);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(12);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(22);
        advanceTicks(ui, 180); // tick 220 (hold end) -> still full brightness
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(22);
        advanceTicks(ui, 80); // tick 300 (TX2 fade-out end) -> black
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isZero();

        advanceUntilStage(ui, VictoryStage.PAL1);
        advanceTicks(ui, 70);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(13);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(23);
        advanceTicks(ui, 30); // tick 100 (PAL1 lastTick, fadeOutTicks=0) -> remains full brightness
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(23);

        // ANIM1 clamps 20 available frames at ANIM1_FRAME_LIMIT=16 (index 15 -> pixel 115) and whitens from tick 80.
        advanceUntilStage(ui, VictoryStage.ANIM1);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(100);
        advanceTicks(ui, 80); // ANIM1 fade start tick -> whitenFullScreen(10, 10) == unwhitened PAL1 palette (23)
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(115); // clamped to ANIM1_FRAME_LIMIT - 1 (15)
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(23);
        advanceTicks(ui, 5); // tick 85 -> whitenFullScreen(5, 10) == 63 - ((63 - 23) * 5) / 10 = 43
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(43);

        // RETURN tick 0 (white) -> tick 10 (full palette) -> tick 200 (half fadeout) -> tick 240 (black).
        advanceUntilStage(ui, VictoryStage.RETURN);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(14);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(63);
        advanceTicks(ui, 10);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(24);
        advanceTicks(ui, 190); // tick 200
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(12);
        advanceTicks(ui, 40); // tick 240 -> black
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isZero();

        // Epilogue cards TX3, EARTH, END, TX4, TX5 each render distinct art and palettes at full brightness and fade
        // out.
        advanceUntilStage(ui, VictoryStage.TX3);
        advanceTicks(ui, 40);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(15);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(25);
        advanceTicks(ui, 180); // tick 220 -> black
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isZero();

        advanceUntilStage(ui, VictoryStage.EARTH);
        advanceTicks(ui, 70);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(16);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(26);
        advanceTicks(ui, 210); // tick 280 -> black
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isZero();

        advanceUntilStage(ui, VictoryStage.END);
        advanceTicks(ui, 70);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(17);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(27);
        advanceTicks(ui, 210); // tick 280 -> black
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isZero();

        advanceUntilStage(ui, VictoryStage.TX4);
        advanceTicks(ui, 70);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(18);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(28);
        advanceTicks(ui, 180); // tick 250 -> black
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isZero();

        advanceUntilStage(ui, VictoryStage.TX5);
        advanceTicks(ui, 70);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(19);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(29);
        advanceTicks(ui, 220); // tick 290 -> black
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(dac.sixBitChannel(0, 0)).isZero();

        // CREDITS_SCROLL enters at scrollY=0 (blank) and advances onto CR1.
        advanceUntilStage(ui, VictoryStage.CREDITS_SCROLL);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isZero();
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(30);
        advanceTicks(ui, 250);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 199)).isEqualTo((2 * 60) + 50); // virtualY=449 -> CR2 row 49 -> 170

        // COMPLETED clears canvas and DAC to black.
        advanceUntilStage(ui, VictoryStage.COMPLETED);
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, source, ui);
        assertThat(canvas.pixelAt(0, 0)).isZero();
        assertThat(dac.sixBitChannel(0, 0)).isZero();
    }

    private static void advanceUntilStage(DesktopUiState ui, VictoryStage target) {
        while (ui.victoryStage() != target) {
            ui.advanceFrameTimers();
        }
    }

    private static void advanceTicks(DesktopUiState ui, int count) {
        for (int i = 0; i < count; i++) {
            ui.advanceFrameTimers();
        }
    }

    private static IndexedPicture solidPicture(String id, int pixelValue, int pal0SixBit) {
        byte[] pixels = new byte[IndexedCanvas.PIXEL_COUNT];
        Arrays.fill(pixels, (byte) pixelValue);
        byte[] pal = new byte[IndexedPicture.PALETTE_BYTES];
        pal[0] = (byte) (pal0SixBit << 2);
        return new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, pixels, pal, id);
    }

    private static final class SyntheticVictorySource implements VictoryEndingRenderer.VictoryVisualSource {
        @Override
        public IndexedPicture readPicture(PictureAsset asset) {
            String canonicalPath = asset.canonicalRelativePath();
            if (canonicalPath.startsWith("VICTORY/CR")) {
                int page = canonicalPath.charAt("VICTORY/CR".length()) - '0';
                byte[] pixels = new byte[IndexedCanvas.PIXEL_COUNT];
                for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
                    int val = (page * 60) + (y % 50) + 1;
                    Arrays.fill(pixels, y * IndexedCanvas.WIDTH, (y + 1) * IndexedCanvas.WIDTH, (byte) val);
                }
                byte[] pal = new byte[IndexedPicture.PALETTE_BYTES];
                pal[0] = (byte) ((page == 1 ? 30 : 5) << 2);
                return new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, pixels, pal, canonicalPath);
            }
            return switch (canonicalPath) {
                case "VICTORY/TX1.PIC" -> solidPicture(canonicalPath, 11, 21);
                case "VICTORY/TX2.PIC" -> solidPicture(canonicalPath, 12, 22);
                case "VICTORY/PAL1.PIC" -> solidPicture(canonicalPath, 13, 23);
                case "VICTORY/RETURN.PIC" -> solidPicture(canonicalPath, 14, 24);
                case "VICTORY/TX3.PIC" -> solidPicture(canonicalPath, 15, 25);
                case "VICTORY/EARTH.PIC" -> solidPicture(canonicalPath, 16, 26);
                case "VICTORY/END.PIC" -> solidPicture(canonicalPath, 17, 27);
                case "VICTORY/TX4.PIC" -> solidPicture(canonicalPath, 18, 28);
                case "VICTORY/TX5.PIC" -> solidPicture(canonicalPath, 19, 29);
                default -> solidPicture(canonicalPath, 5, 20);
            };
        }

        @Override
        public List<IndexedPicture> readAnimFrames(AnimAsset asset) {
            String canonicalPath = asset.canonicalRelativePath();
            var frames = new ArrayList<IndexedPicture>();
            for (int i = 0; i < 20; i++) {
                frames.add(solidPicture(canonicalPath + ":" + i, 100 + i, 20));
            }
            return frames;
        }
    }
}
