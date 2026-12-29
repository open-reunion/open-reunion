package org.openreunion.desktop.cutscene.classic;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.desktop.cutscene.PaletteSpan;
import org.openreunion.desktop.cutscene.PaletteTransitionKind;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.media.presentation.VgaDac;

class CutscenePaletteEngineTest {

    @Test
    @DisplayName(
            "PaletteEngine converts 8-bit raw trailers to 6-bit DAC values and preserves slot 0 for NON_ZERO spans")
    void convertsRawPaletteAndRespectsNonZeroSpan() {
        var engine = new CutscenePaletteEngine();
        var dac = new VgaDac();

        byte[] raw = new byte[IndexedPicture.PALETTE_BYTES];
        raw[0] = (byte) 40;
        raw[1] = (byte) 80;
        raw[2] = (byte) 120;
        raw[3] = (byte) 200;
        raw[4] = (byte) 240;
        raw[5] = (byte) 252;

        engine.loadTargetFromRawPalette(raw);
        engine.commitTargetToCurrent();
        engine.loadCurrentToDac(dac);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(10);
        assertThat(dac.sixBitChannel(1, 0)).isEqualTo(50);
        assertThat(dac.sixBitChannel(1, 2)).isEqualTo(63);

        byte[] base = engine.snapshotCurrent();
        engine.applyFadeProgress(dac, PaletteTransitionKind.TO_BLACK, base, PaletteSpan.NON_ZERO, 1.0, 1.0);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(10);
        assertThat(dac.sixBitChannel(1, 0)).isZero();

        engine.applyFadeProgress(dac, PaletteTransitionKind.FROM_BLACK, base, PaletteSpan.NON_ZERO, 0.5, 1.0);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(10);
        assertThat(dac.sixBitChannel(1, 0)).isEqualTo(25);

        engine.setCurrentAndDacBlack(dac, PaletteSpan.NON_ZERO);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(10);
        assertThat(dac.sixBitChannel(1, 0)).isZero();
    }

    @Test
    @DisplayName(
            "PaletteEngine applies half-white peak whiteness symmetrically for TO_HALF_WHITE and HALF_WHITE_TO_PALETTE")
    void computesHalfWhiteDurationAndPeakAccurately() {
        var engine = new CutscenePaletteEngine();
        var dac = new VgaDac();
        byte[] sixBit = new byte[IndexedPicture.PALETTE_BYTES];
        sixBit[0] = 13;
        engine.loadTargetSixBit(sixBit);
        engine.commitTargetToCurrent();
        byte[] base = engine.snapshotCurrent();

        engine.applyFadeProgress(dac, PaletteTransitionKind.TO_HALF_WHITE, base, PaletteSpan.ALL, 1.0, 0.6);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(Math.toIntExact(Math.round(13 + ((63 - 13) * 0.6))));

        engine.applyFadeProgress(dac, PaletteTransitionKind.HALF_WHITE_TO_PALETTE, base, PaletteSpan.ALL, 0.0, 0.6);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(Math.toIntExact(Math.round(13 + ((63 - 13) * 0.6))));

        engine.applyFadeProgress(dac, PaletteTransitionKind.HALF_WHITE_TO_PALETTE, base, PaletteSpan.ALL, 1.0, 0.6);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(13);

        engine.applyFadeProgress(dac, PaletteTransitionKind.TO_WHITE, base, PaletteSpan.ALL, 1.0, 1.0);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(63);

        engine.applyFadeProgress(dac, PaletteTransitionKind.WHITE_TO_PALETTE, base, PaletteSpan.ALL, 1.0, 1.0);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(13);

        engine.scaleSkipFadeout(dac, base, 0.5);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(Math.toIntExact(Math.round(13 * 0.5)));

        // White fades with NON_ZERO span preserve slot 0 while whitening slot 1.
        byte[] twoSlot = new byte[IndexedPicture.PALETTE_BYTES];
        twoSlot[0] = 10;
        twoSlot[3] = 20;
        engine.applyFadeProgress(dac, PaletteTransitionKind.TO_WHITE, twoSlot, PaletteSpan.ALL, 0.0, 1.0);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(10);
        engine.applyFadeProgress(dac, PaletteTransitionKind.TO_WHITE, twoSlot, PaletteSpan.NON_ZERO, 1.0, 1.0);
        assertThat(dac.sixBitChannel(0, 0)).isEqualTo(10);
        assertThat(dac.sixBitChannel(1, 0)).isEqualTo(63);

        // whitenTarget operates against target palette; reset and setCurrentAndDacBlack(ALL) zero all entries.
        byte[] rawEdges = new byte[IndexedPicture.PALETTE_BYTES];
        rawEdges[0] = 0;
        rawEdges[1] = 3;
        rawEdges[2] = (byte) 255;
        engine.loadTargetFromRawPalette(rawEdges);
        engine.whitenTarget(dac, 0.0);
        assertThat(dac.sixBitChannel(0, 0)).isZero();
        assertThat(dac.sixBitChannel(0, 1)).isZero();
        assertThat(dac.sixBitChannel(0, 2)).isEqualTo(63);
        engine.commitTargetToCurrent();
        engine.setCurrentAndDacBlack(dac, PaletteSpan.ALL);
        assertThat(dac.sixBitChannel(0, 2)).isZero();
        engine.reset();
        engine.loadCurrentToDac(dac);
        assertThat(dac.sixBitChannel(0, 2)).isZero();
    }

    @Test
    @DisplayName("PaletteEngine maps Mode 12h 16-colour strip palettes through Mode12Canvas attribute slots")
    void mapsMode12StripPaletteToAttributeSlots() {
        var engine = new CutscenePaletteEngine();
        var dac = new VgaDac();
        byte[] raw = new byte[IndexedPicture.PALETTE_BYTES];
        for (int colour = 0; colour < 16; colour++) {
            raw[colour * 3] = (byte) ((colour * 4) << 2);
            raw[(colour * 3) + 1] = (byte) ((colour * 2) << 2);
            raw[(colour * 3) + 2] = (byte) (colour << 2);
        }
        engine.clearTarget();
        engine.mapMode12StripPalette(raw);
        engine.commitTargetToCurrent();
        engine.loadCurrentToDac(dac);

        for (int colour = 0; colour < 16; colour++) {
            int slot = Mode12Canvas.mappedDacSlot(colour);
            assertThat(dac.sixBitChannel(slot, 0)).isEqualTo(colour * 4);
            assertThat(dac.sixBitChannel(slot, 1)).isEqualTo(colour * 2);
            assertThat(dac.sixBitChannel(slot, 2)).isEqualTo(colour);
        }
        assertThat(dac.sixBitChannel(255, 0)).isZero();
    }
}
