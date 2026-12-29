package org.openreunion.desktop.cutscene.classic;

import java.util.Arrays;
import org.openreunion.desktop.cutscene.PaletteSpan;
import org.openreunion.desktop.cutscene.PaletteTransitionKind;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.media.presentation.VgaDac;

/**
 * Owns current and target 6-bit palettes and applies cutscene fades, half-white peaks, whiteness ramps, Mode 12h EGA
 * slot mapping, and skip-fadeout brightness scaling onto a {@link VgaDac}.
 */
final class CutscenePaletteEngine {
    private static final int MODE12_COLOUR_COUNT = 16;

    private final byte[] currentPalette = new byte[IndexedPicture.PALETTE_BYTES];
    private final byte[] targetPalette = new byte[IndexedPicture.PALETTE_BYTES];

    void reset() {
        Arrays.fill(currentPalette, (byte) 0);
        Arrays.fill(targetPalette, (byte) 0);
    }

    void clearTarget() {
        Arrays.fill(targetPalette, (byte) 0);
    }

    void loadTargetFromRawPalette(byte[] rawPaletteBytes) {
        for (int i = 0; i < IndexedPicture.PALETTE_BYTES; i++) {
            targetPalette[i] = (byte) (Byte.toUnsignedInt(rawPaletteBytes[i]) >>> 2);
        }
    }

    void loadTargetSixBit(byte[] sixBitPaletteBytes) {
        System.arraycopy(sixBitPaletteBytes, 0, targetPalette, 0, IndexedPicture.PALETTE_BYTES);
    }

    void mapMode12StripPalette(byte[] rawPaletteBytes) {
        for (int colour = 0; colour < MODE12_COLOUR_COUNT; colour++) {
            int slot = Mode12Canvas.mappedDacSlot(colour);
            int srcBase = colour * 3;
            int dstBase = slot * 3;
            targetPalette[dstBase] = (byte) (Byte.toUnsignedInt(rawPaletteBytes[srcBase]) >>> 2);
            targetPalette[dstBase + 1] = (byte) (Byte.toUnsignedInt(rawPaletteBytes[srcBase + 1]) >>> 2);
            targetPalette[dstBase + 2] = (byte) (Byte.toUnsignedInt(rawPaletteBytes[srcBase + 2]) >>> 2);
        }
    }

    void commitTargetToCurrent() {
        System.arraycopy(targetPalette, 0, currentPalette, 0, IndexedPicture.PALETTE_BYTES);
    }

    void loadCurrentToDac(VgaDac dac) {
        dac.loadSixBitPalette(currentPalette);
    }

    void setCurrentAndDacBlack(VgaDac dac, PaletteSpan span) {
        Arrays.fill(currentPalette, span.firstIndex() * 3, (span.lastIndex() + 1) * 3, (byte) 0);
        dac.setBlackRange(span.firstIndex(), span.lastIndex());
    }

    byte[] snapshotCurrent() {
        return currentPalette.clone();
    }

    byte[] snapshotTarget() {
        return targetPalette.clone();
    }

    void whitenTarget(VgaDac dac, double whiteness) {
        dac.whitenRange(targetPalette, 0, VgaDac.ENTRY_COUNT - 1, whiteness);
    }

    void scaleSkipFadeout(VgaDac dac, byte[] startSixBit, double progress) {
        dac.scaleRangeBrightness(startSixBit, 0, VgaDac.ENTRY_COUNT - 1, 1.0 - progress);
    }

    void applyFadeProgress(
            VgaDac dac,
            PaletteTransitionKind kind,
            byte[] baseSixBit,
            PaletteSpan span,
            double progress,
            double peakWhiteness) {
        int first = span.firstIndex();
        int last = span.lastIndex();
        switch (kind) {
            case TO_BLACK -> dac.scaleRangeBrightness(baseSixBit, first, last, 1.0 - progress);
            case FROM_BLACK -> dac.scaleRangeBrightness(baseSixBit, first, last, progress);
            case WHITE_TO_PALETTE -> dac.whitenRange(baseSixBit, first, last, 1.0 - progress);
            case TO_WHITE -> dac.whitenRange(baseSixBit, first, last, progress);
            case TO_HALF_WHITE -> dac.whitenRange(baseSixBit, first, last, peakWhiteness * progress);
            case HALF_WHITE_TO_PALETTE -> dac.whitenRange(baseSixBit, first, last, peakWhiteness * (1.0 - progress));
        }
    }
}
