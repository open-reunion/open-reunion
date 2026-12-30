package org.openreunion.media.presentation;

import java.util.Arrays;
import java.util.Objects;

/**
 * Live 256-entry 6-bit VGA DAC palette maintaining Mode 13h chrome, scene backdrop, font-ramp, and alert-flash slots.
 *
 * <p>Stores canonical 6-bit channels ({@code 0..63}, derived from raw 8-bit PIC entries via {@code raw >>> 2}) and
 * expands to 8-bit RGB via {@code (q << 2) | (q >>> 4)}. Preserves chrome entries {@code 0x00..0x36} and alert/gold
 * font ramps {@code 0xF1..0xF6}, {@code 0xF9..0xFE} across all shared-chrome scene loads.
 */
public final class VgaDac {
    public static final int ENTRY_COUNT = 256;
    public static final int CHROME_PROTECTED_END = 0x36;
    public static final int SCENE_MIN_SLOT = 0x40;
    public static final int SCENE_MAX_SLOT_EXCLUSIVE = 0xF1;

    private final byte[] sixBitRgb = new byte[ENTRY_COUNT * 3];
    private int flashRedOverrideSixBit = -1;

    /** Initialises an all-zero 256-entry DAC table. */
    public VgaDac() {}

    /**
     * Configures the fixed shared-chrome DAC partitions from {@code ICON/ICONMAIN.PIC} and {@code GRAFIKA/TEXT.PIC}
     * together with canonical shadow, cyan, gold, and crimson font ramps.
     */
    public void initialiseSharedChrome(IndexedPicture iconMain, IndexedPicture textPic) {
        Objects.requireNonNull(iconMain, "iconMain");
        Objects.requireNonNull(textPic, "textPic");
        Arrays.fill(sixBitRgb, (byte) 0);
        flashRedOverrideSixBit = -1;

        setSixBitEntry(0x00, 0, 0, 0);
        setSixBitEntry(0x01, 30, 30, 30);

        iconMain.copySixBitPaletteTo(sixBitRgb, 0x02, 34);

        textPic.copySixBitPaletteTo(sixBitRgb, 0x24, 16);

        // Top chrome cyan font ramp (0x34..0x36)
        setSixBitEntry(0x34, 0, 0, 0);
        setSixBitEntry(0x35, 15, 34, 56);
        setSixBitEntry(0x36, 7, 26, 46);

        restoreSceneFontRamps();
    }

    /** Loads all 256 palette entries directly (used exclusively by pre-game full-screen backdrops). */
    public void loadFullScreenPalette(IndexedPicture pic) {
        Objects.requireNonNull(pic, "pic");
        flashRedOverrideSixBit = -1;
        pic.copySixBitPaletteTo(sixBitRgb, 0, ENTRY_COUNT);
    }

    /** Loads 256 6-bit RGB entries ({@code 0..63}) into all DAC slots. */
    public void loadSixBitPalette(byte[] sixBit768) {
        validateSixBitPaletteArray(sixBit768);
        flashRedOverrideSixBit = -1;
        for (int i = 0; i < ENTRY_COUNT * 3; i++) {
            sixBitRgb[i] = (byte) (sixBit768[i] & 0x3F);
        }
    }

    /**
     * Loads the 16 Mode 12h colours ({@code sixBit768[0..47]}) into the EGA attribute-mapped VGA DAC slots and zeroes
     * all remaining DAC slots.
     */
    public void loadMode12Palette(byte[] sixBit768) {
        validateSixBitPaletteArray(sixBit768);
        flashRedOverrideSixBit = -1;
        Arrays.fill(sixBitRgb, (byte) 0);
        for (int colour = 0; colour < 16; colour++) {
            int src = colour * 3;
            int slot = Mode12Canvas.mappedDacSlot(colour);
            setSixBitEntry(slot, sixBit768[src] & 0x3F, sixBit768[src + 1] & 0x3F, sixBit768[src + 2] & 0x3F);
        }
    }

    /** Clears inclusive DAC slots {@code firstSlotInclusive..lastSlotInclusive} to black ({@code 0, 0, 0}). */
    public void setBlackRange(int firstSlotInclusive, int lastSlotInclusive) {
        validateSlotRange(firstSlotInclusive, lastSlotInclusive);
        flashRedOverrideSixBit = -1;
        Arrays.fill(sixBitRgb, firstSlotInclusive * 3, (lastSlotInclusive + 1) * 3, (byte) 0);
    }

    /**
     * Updates inclusive DAC slots {@code firstSlotInclusive..lastSlotInclusive} by scaling a baseline 6-bit palette by
     * continuous {@code factor} ({@code 0.0} = black, {@code 1.0} = base palette). Preserves the transient slot-0
     * alert-flash override whenever {@code firstSlotInclusive > 0}.
     */
    public void scaleRangeBrightness(
            byte[] baseSixBit768, int firstSlotInclusive, int lastSlotInclusive, double factor) {
        validateSixBitPaletteArray(baseSixBit768);
        validateSlotRange(firstSlotInclusive, lastSlotInclusive);
        if (firstSlotInclusive == 0) {
            flashRedOverrideSixBit = -1;
        }
        double clamped = Math.clamp(Double.isFinite(factor) ? factor : 0.0, 0.0, 1.0);
        int startByte = firstSlotInclusive * 3;
        int endByte = (lastSlotInclusive + 1) * 3;
        for (int i = startByte; i < endByte; i++) {
            int orig = baseSixBit768[i] & 0x3F;
            sixBitRgb[i] = (byte) Math.clamp(Math.round(orig * clamped), 0, 63);
        }
    }

    /**
     * Updates inclusive DAC slots {@code firstSlotInclusive..lastSlotInclusive} by interpolating linearly from a
     * baseline 6-bit palette towards pure white ({@code 63}), where {@code whiteness == 0.0} yields the baseline and
     * {@code whiteness == 1.0} yields full white.
     */
    public void whitenRange(byte[] baseSixBit768, int firstSlotInclusive, int lastSlotInclusive, double whiteness) {
        validateSixBitPaletteArray(baseSixBit768);
        validateSlotRange(firstSlotInclusive, lastSlotInclusive);
        flashRedOverrideSixBit = -1;
        double clamped = Math.clamp(Double.isFinite(whiteness) ? whiteness : 0.0, 0.0, 1.0);
        int startByte = firstSlotInclusive * 3;
        int endByte = (lastSlotInclusive + 1) * 3;
        for (int i = startByte; i < endByte; i++) {
            int orig = baseSixBit768[i] & 0x3F;
            sixBitRgb[i] = (byte) Math.clamp(Math.round(orig + ((63.0 - orig) * clamped)), 0, 63);
        }
    }

    /** Loads full-screen cutscene palette entries {@code 0..191} into DAC slots {@code 0x40..0xFF}. */
    public void loadCutscenePalette(IndexedPicture pic) {
        Objects.requireNonNull(pic, "pic");
        pic.copySixBitPaletteTo(sixBitRgb, SCENE_MIN_SLOT, 192);
    }

    /**
     * Sets a single 6-bit VGA DAC colour ({@code 0..63}) within scene slots {@code 0x40..0xF0} (e.g. wireframe green).
     */
    public void setSceneColour(int slot, int r6, int g6, int b6) {
        if (slot < SCENE_MIN_SLOT || slot >= SCENE_MAX_SLOT_EXCLUSIVE) {
            throw new IllegalArgumentException(String.format(
                    "Scene DAC slot 0x%02X violates [0x%02X..0x%02X)", slot, SCENE_MIN_SLOT, SCENE_MAX_SLOT_EXCLUSIVE));
        }
        setSixBitEntry(slot, Math.clamp(r6, 0, 63), Math.clamp(g6, 0, 63), Math.clamp(b6, 0, 63));
    }

    /**
     * Loads {@code ICONMAIN.PIC} mouse-cursor colours (raw entries {@code 0..30}) into DAC slots {@code 0x02..0x20}
     * without disturbing higher full-screen entry backdrop slots {@code >= 0x21}.
     */
    public void loadCursorPalette(IndexedPicture iconMain) {
        Objects.requireNonNull(iconMain, "iconMain");
        iconMain.copySixBitPaletteTo(sixBitRgb, 0x02, 31);
    }

    /**
     * Loads {@code count} raw palette entries starting at {@code pic} index {@code 0} into DAC slots {@code dstStart ..
     * dstStart + count - 1}. Enforces scene-partition bounds {@code 0x40..0xF0} so shared chrome ({@code 0x00..0x36})
     * and scene font ramps ({@code 0xF1..0xFE}) cannot be overwritten.
     */
    public void loadScenePaletteRange(IndexedPicture pic, int dstStart, int count) {
        Objects.requireNonNull(pic, "pic");
        if (count < 0) {
            throw new IllegalArgumentException("count must be non-negative: " + count);
        }
        if (dstStart < SCENE_MIN_SLOT || dstStart > SCENE_MAX_SLOT_EXCLUSIVE - count) {
            throw new IllegalArgumentException(String.format(
                    "Scene DAC load [0x%02X..0x%02X) violates protected chrome/font bounds [0x%02X..0x%02X)",
                    dstStart, (long) dstStart + count, SCENE_MIN_SLOT, SCENE_MAX_SLOT_EXCLUSIVE));
        }
        pic.copySixBitPaletteTo(sixBitRgb, dstStart, count);
    }

    /**
     * Brightens scene DAC slots {@code firstSlot..lastSlotInclusive} towards white ({@code 63}), matching VGA fade
     * steps ({@code 0 = white, 15 = unchanged}) while protecting shared chrome ({@code 0x00..0x36}) and scene font
     * ramps ({@code 0xF1..0xFE}).
     */
    public void whitenSceneRange(int firstSlot, int lastSlotInclusive, int level) {
        if (firstSlot < SCENE_MIN_SLOT
                || lastSlotInclusive >= SCENE_MAX_SLOT_EXCLUSIVE
                || firstSlot > lastSlotInclusive) {
            throw new IllegalArgumentException(String.format(
                    "Scene DAC whiten [0x%02X..0x%02X] violates protected chrome/font bounds [0x%02X..0x%02X)",
                    firstSlot, lastSlotInclusive, SCENE_MIN_SLOT, SCENE_MAX_SLOT_EXCLUSIVE));
        }
        int clampedLevel = Math.clamp(level, 0, 15);
        for (int slot = firstSlot; slot <= lastSlotInclusive; slot++) {
            int base = slot * 3;
            for (int c = 0; c < 3; c++) {
                int orig = sixBitRgb[base + c] & 0x3F;
                sixBitRgb[base + c] = (byte) (63 - (((63 - orig) * clampedLevel) / 15));
            }
        }
    }

    /**
     * Scales all 256 DAC slots proportionally from black ({@code numerator == 0}) to unchanged ({@code numerator ==
     * denominator}) in place.
     */
    public void scaleFullScreenBrightness(int numerator, int denominator) {
        if (denominator <= 0) {
            throw new IllegalArgumentException("denominator must be positive: " + denominator);
        }
        flashRedOverrideSixBit = -1;
        int clamped = Math.clamp(numerator, 0, denominator);
        for (int i = 0; i < ENTRY_COUNT * 3; i++) {
            int orig = sixBitRgb[i] & 0x3F;
            sixBitRgb[i] = (byte) ((orig * clamped) / denominator);
        }
    }

    /**
     * Brightens all 256 DAC slots towards pure white ({@code 63}), matching VGA fade-to-white polarity where
     * {@code numerator == 0} produces pure white and {@code numerator == denominator} preserves the loaded palette.
     */
    public void whitenFullScreen(int numerator, int denominator) {
        if (denominator <= 0) {
            throw new IllegalArgumentException("denominator must be positive: " + denominator);
        }
        flashRedOverrideSixBit = -1;
        int clamped = Math.clamp(numerator, 0, denominator);
        for (int i = 0; i < ENTRY_COUNT * 3; i++) {
            int orig = sixBitRgb[i] & 0x3F;
            sixBitRgb[i] = (byte) (63 - (((63 - orig) * clamped) / denominator));
        }
    }

    /** Restores canonical gold ({@code 0xF9..0xFB}) and crimson ({@code 0xFC..0xFE}) font ramps and shop copies. */
    public void restoreSceneFontRamps() {
        setSixBitEntry(0xF9, 0, 0, 0);
        setSixBitEntry(0xFA, 45, 42, 0);
        setSixBitEntry(0xFB, 32, 29, 0);
        setSixBitEntry(0xFC, 0, 0, 0);
        setSixBitEntry(0xFD, 57, 17, 6);
        setSixBitEntry(0xFE, 41, 13, 4);

        for (int i = 0; i < 6; i++) {
            int src = (0xF9 + i) * 3;
            int dst = (0xF1 + i) * 3;
            sixBitRgb[dst] = sixBitRgb[src];
            sixBitRgb[dst + 1] = sixBitRgb[src + 1];
            sixBitRgb[dst + 2] = sixBitRgb[src + 2];
        }
    }

    /** Configures unused DAC partition slots {@code 0x38..0x3B} with the green accent ramp for trade-route UI. */
    public void loadGreenAccentRamp() {
        setSixBitEntry(0x38, 0, 0, 0);
        setSixBitEntry(0x39, 14, 54, 18);
        setSixBitEntry(0x3A, 8, 36, 10);
        setSixBitEntry(0x3B, 4, 20, 6);
    }

    /**
     * Configures unused DAC partition slots {@code 0x3C..0x3F} with the dark-slate panel chrome ramp for the Trade
     * Route Inspector table and status footer without disturbing protected chrome ({@code 0x00..0x36}), the green
     * accent ramp ({@code 0x38..0x3B}), scene palette slots ({@code 0x40..0xF0}), or font ramps ({@code 0xF1..0xFE}).
     */
    public void loadPanelChromeRamp() {
        setSixBitEntry(0x3C, 5, 7, 11);
        setSixBitEntry(0x3D, 9, 12, 18);
        setSixBitEntry(0x3E, 18, 23, 32);
        setSixBitEntry(0x3F, 2, 3, 6);
    }

    /** Sets transient red-border alert DAC override on slot {@code 0} without mutating stored slot {@code 0}. */
    public void setAlertFlashStep(int flashStep) {
        flashRedOverrideSixBit = Math.clamp(60 - (2 * Math.abs(flashStep - 31)), 0, 63);
    }

    /** Clears transient red-border alert DAC override, restoring slot {@code 0}. */
    public void clearAlertFlash() {
        flashRedOverrideSixBit = -1;
    }

    /**
     * Returns the active 6-bit DAC channel {@code 0..63} for {@code slot} and {@code channel} ({@code 0=R,1=G,2=B}).
     */
    public int sixBitChannel(int slot, int channel) {
        if (slot < 0 || slot >= ENTRY_COUNT || channel < 0 || channel > 2) {
            throw new IndexOutOfBoundsException("Invalid DAC query: slot=" + slot + " channel=" + channel);
        }
        if (slot == 0 && channel == 0 && flashRedOverrideSixBit >= 0) {
            return flashRedOverrideSixBit;
        }
        return sixBitRgb[(slot * 3) + channel] & 0x3F;
    }

    /** Returns the expanded 8-bit RGB channel {@code 0..255} via {@code (q << 2) | (q >>> 4)}. */
    public int rgb8Channel(int slot, int channel) {
        int q = sixBitChannel(slot, channel);
        return (q << 2) | (q >>> 4);
    }

    /** Returns packed {@code 0xRRGGBB} for {@code slot}. */
    public int packedRgb24(int slot) {
        int r = rgb8Channel(slot, 0);
        int g = rgb8Channel(slot, 1);
        int b = rgb8Channel(slot, 2);
        return (r << 16) | (g << 8) | b;
    }

    /** Computes integer BT.601 luma ({@code 0..255}) for contrast checks. */
    public int luma(int slot) {
        int r = rgb8Channel(slot, 0);
        int g = rgb8Channel(slot, 1);
        int b = rgb8Channel(slot, 2);
        return ((299 * r) + (587 * g) + (114 * b)) / 1000;
    }

    /** Copies all 256 stored 6-bit RGB triplets ({@code 768} bytes) into {@code dst768} without allocating. */
    public void copySixBitTo(byte[] dst768) {
        validateSixBitPaletteArray(dst768);
        System.arraycopy(sixBitRgb, 0, dst768, 0, ENTRY_COUNT * 3);
    }

    /** Returns a defensive snapshot of all 256 stored 6-bit RGB triplets ({@code 768} bytes). */
    public byte[] snapshotSixBit() {
        return snapshotSixBitRange(0, ENTRY_COUNT - 1);
    }

    /** Returns a defensive snapshot of raw stored 6-bit triplets for slots {@code start..endInclusive}. */
    public byte[] snapshotSixBitRange(int startInclusive, int endInclusive) {
        validateSlotRange(startInclusive, endInclusive);
        return Arrays.copyOfRange(sixBitRgb, startInclusive * 3, (endInclusive + 1) * 3);
    }

    private static void validateSixBitPaletteArray(byte[] sixBit768) {
        Objects.requireNonNull(sixBit768, "sixBit768");
        if (sixBit768.length != ENTRY_COUNT * 3) {
            throw new IllegalArgumentException("Expected 768 bytes, got " + sixBit768.length);
        }
    }

    private static void validateSlotRange(int firstSlotInclusive, int lastSlotInclusive) {
        if (firstSlotInclusive < 0 || lastSlotInclusive >= ENTRY_COUNT || firstSlotInclusive > lastSlotInclusive) {
            throw new IllegalArgumentException("Invalid DAC range: " + firstSlotInclusive + ".." + lastSlotInclusive);
        }
    }

    /** Populates {@code dstRgb768} with 256 active 8-bit RGB triplets using the live flash state. */
    public void expandAllRgb8(byte[] dstRgb768) {
        Objects.requireNonNull(dstRgb768, "dstRgb768");
        if (dstRgb768.length != ENTRY_COUNT * 3) {
            throw new IllegalArgumentException("Expected 768 bytes, got " + dstRgb768.length);
        }
        for (int slot = 0; slot < ENTRY_COUNT; slot++) {
            int base = slot * 3;
            dstRgb768[base] = (byte) rgb8Channel(slot, 0);
            dstRgb768[base + 1] = (byte) rgb8Channel(slot, 1);
            dstRgb768[base + 2] = (byte) rgb8Channel(slot, 2);
        }
    }

    private void setSixBitEntry(int slot, int r6, int g6, int b6) {
        sixBitRgb[slot * 3] = (byte) (r6 & 0x3F);
        sixBitRgb[(slot * 3) + 1] = (byte) (g6 & 0x3F);
        sixBitRgb[(slot * 3) + 2] = (byte) (b6 & 0x3F);
    }
}
