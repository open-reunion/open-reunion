package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.ui.screen.entry.EntryMenuHotspots;

class EntryVersionLabelTest {

    @Test
    @DisplayName(
            "brightestWhiteEntrySlot chooses pure neutral white in 0x21..0xFF, ignores cursor slots, and falls back on black")
    void brightestWhiteEntrySlotSelectsNeutralWhiteAboveCursorSlots() {
        var palette = new byte[VgaDac.ENTRY_COUNT * 3];
        // Pure white inside cursor range 0x05 must be ignored.
        setSixBit(palette, 0x05, 63, 63, 63);
        // Bright warm tint at 0x25 loses to neutral white at 0x2F.
        setSixBit(palette, 0x25, 63, 63, 30);
        setSixBit(palette, 0x2F, 58, 58, 58);

        var dac = new VgaDac();
        dac.loadSixBitPalette(palette);
        assertThat(DesktopScreenCompositor.brightestWhiteEntrySlot(dac)).isEqualTo(0x2F);

        var blackDac = new VgaDac();
        assertThat(DesktopScreenCompositor.brightestWhiteEntrySlot(blackDac)).isEqualTo(0x21);
    }

    @Test
    @DisplayName(
            "renderEntryVersionLabel draws crisp 3x5 flat white glyphs in bottom-left corner without DAC mutation or REPLAY INTRO overlap")
    void rendersFlatWhiteVersionTruncatedBeforeReplayIntro() {
        var palette = new byte[VgaDac.ENTRY_COUNT * 3];
        setSixBit(palette, 0x2A, 63, 63, 63);
        var dac = new VgaDac();
        dac.loadSixBitPalette(palette);
        byte[] beforeDac = dac.snapshotSixBit();

        var releaseCanvas = new IndexedCanvas();
        releaseCanvas.clear(0);
        DesktopScreenCompositor.renderEntryVersionLabel(releaseCanvas, dac, "1.0.0-rc5");
        // "1.0.0-RC5" spans exactly 31x5 px starting at (3, 193).
        assertThat(releaseCanvas.pixelAt(4, 193)).isEqualTo(0x2A);
        assertThat(releaseCanvas.pixelAt(3, 197)).isEqualTo(0x2A);
        assertThat(releaseCanvas.pixelAt(5, 197)).isEqualTo(0x2A);
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                if (y < DesktopScreenCompositor.ENTRY_VERSION_Y
                        || y
                                >= DesktopScreenCompositor.ENTRY_VERSION_Y
                                        + DesktopScreenCompositor.ENTRY_VERSION_GLYPH_HEIGHT
                        || x < DesktopScreenCompositor.ENTRY_VERSION_X
                        || x >= DesktopScreenCompositor.ENTRY_VERSION_X + 31) {
                    assertThat(releaseCanvas.pixelAt(x, y)).isZero();
                }
            }
        }

        var canvas = new IndexedCanvas();
        canvas.clear(0);
        String overlong = "1.0.0-rc4-dev+ba0fcc3-extra-characters-past-the-right-limit-long-tail-overflow";
        DesktopScreenCompositor.renderEntryVersionLabel(canvas, dac, overlong);

        // DAC palette stays completely untouched.
        assertThat(dac.snapshotSixBit()).isEqualTo(beforeDac);
        // Left margin (x = 0..2), bottom margin (y = 198..199), and corners remain black.
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < 3; x++) {
                assertThat(canvas.pixelAt(x, y)).isZero();
            }
        }
        for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
            assertThat(canvas.pixelAt(x, 198)).isZero();
            assertThat(canvas.pixelAt(x, 199)).isZero();
            assertThat(canvas.pixelAt(x, 192)).isZero();
        }
        assertThat(canvas.pixelAt(0, 0)).isZero();
        assertThat(canvas.pixelAt(10, 10)).isZero();
        assertThat(canvas.pixelAt(319, 199)).isZero();
        // Zero pixels enter x >= ENTRY_VERSION_MAX_RIGHT_X (224) or REPLAY INTRO bounds (x >= 232).
        for (int y = DesktopScreenCompositor.ENTRY_VERSION_Y;
                y < DesktopScreenCompositor.ENTRY_VERSION_Y + DesktopScreenCompositor.ENTRY_VERSION_GLYPH_HEIGHT;
                y++) {
            for (int x = DesktopScreenCompositor.ENTRY_VERSION_MAX_RIGHT_X; x < IndexedCanvas.WIDTH; x++) {
                assertThat(canvas.pixelAt(x, y)).isZero();
            }
            for (int x = EntryMenuHotspots.REPLAY_INTRO_MIN_X; x < IndexedCanvas.WIDTH; x++) {
                assertThat(canvas.pixelAt(x, y)).isZero();
            }
        }
    }

    @Test
    @DisplayName(
            "ENTRY_MENU renders the current build version in OPTIONS.PIC's brightest white slot without altering palette or corners")
    void realMediaEntryMenuDrawsVersionInUnmodifiedWhiteSlot(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs =
                ApplicationPreferences.defaults().withMediaDirectory(floppyDir).withIntroSeen(true);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                42L,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> 42L);
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(false)
                .build();
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedPicture optionsPic = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.OPTIONS);
            var expectedDac = new VgaDac();
            expectedDac.loadFullScreenPalette(optionsPic);
            int expectedWhiteSlot = DesktopScreenCompositor.brightestWhiteEntrySlot(expectedDac);

            app.renderCpuFrameForTesting();
            IndexedCanvas canvas = app.presenter().canvas();
            VgaDac liveDac = app.presenter().dac();

            // OPTIONS.PIC palette partition 0x21..0xFF remains untouched.
            for (int slot = 0x21; slot < VgaDac.ENTRY_COUNT; slot++) {
                assertThat(liveDac.packedRgb24(slot)).isEqualTo(expectedDac.packedRgb24(slot));
            }
            assertThat(liveDac.sixBitChannel(expectedWhiteSlot, 0)).isGreaterThanOrEqualTo(50);
            assertThat(liveDac.sixBitChannel(expectedWhiteSlot, 1)).isGreaterThanOrEqualTo(50);
            assertThat(liveDac.sixBitChannel(expectedWhiteSlot, 2)).isGreaterThanOrEqualTo(50);

            // Margins and corners preserved black.
            assertThat(canvas.pixelAt(0, 0)).isZero();
            assertThat(canvas.pixelAt(10, 10)).isZero();
            assertThat(canvas.pixelAt(319, 199)).isZero();
            for (int y = DesktopScreenCompositor.ENTRY_VERSION_Y;
                    y < DesktopScreenCompositor.ENTRY_VERSION_Y + DesktopScreenCompositor.ENTRY_VERSION_GLYPH_HEIGHT;
                    y++) {
                for (int x = 0; x < DesktopScreenCompositor.ENTRY_VERSION_X; x++) {
                    assertThat(canvas.pixelAt(x, y)).isZero();
                }
            }
            for (int x = DesktopScreenCompositor.ENTRY_VERSION_X;
                    x < DesktopScreenCompositor.ENTRY_VERSION_MAX_RIGHT_X;
                    x++) {
                assertThat(canvas.pixelAt(x, 198)).isZero();
                assertThat(canvas.pixelAt(x, 199)).isZero();
            }

            // Bottom-left region contains strictly the single white ink colour.
            int whitePixels = 0;
            for (int y = DesktopScreenCompositor.ENTRY_VERSION_Y;
                    y < DesktopScreenCompositor.ENTRY_VERSION_Y + DesktopScreenCompositor.ENTRY_VERSION_GLYPH_HEIGHT;
                    y++) {
                for (int x = DesktopScreenCompositor.ENTRY_VERSION_X;
                        x < DesktopScreenCompositor.ENTRY_VERSION_MAX_RIGHT_X;
                        x++) {
                    if (canvas.pixelAt(x, y) == expectedWhiteSlot) {
                        whitePixels++;
                    }
                }
            }
            assertThat(whitePixels).isGreaterThan(10);
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    private static void setSixBit(byte[] palette, int slot, int r, int g, int b) {
        palette[slot * 3] = (byte) r;
        palette[(slot * 3) + 1] = (byte) g;
        palette[(slot * 3) + 2] = (byte) b;
    }
}
