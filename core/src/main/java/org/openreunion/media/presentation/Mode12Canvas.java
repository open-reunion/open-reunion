package org.openreunion.media.presentation;

import java.util.Arrays;
import java.util.Objects;

/**
 * Canonical 640x480 Mode 12h 16-colour indexed framebuffer mirroring PC VGA planar EGA attribute palette lookup.
 *
 * <p>Each pixel stores a 4-bit colour index {@code 0..15}. Expansion into RGBA8888 maps each nibble through
 * {@link #mappedDacSlot(int)} into a live 256-entry {@link VgaDac}, isolating Mode 12h cutscene slides from 256-colour
 * Mode 13h chrome assumptions.
 */
public final class Mode12Canvas {
    public static final int WIDTH = 640;
    public static final int HEIGHT = 480;
    public static final int PIXEL_COUNT = WIDTH * HEIGHT;
    public static final int RGBA_BYTE_COUNT = PIXEL_COUNT * 4;

    private static final int[] ATTR_MAP = {0, 1, 2, 3, 4, 5, 0x14, 7, 0x38, 0x39, 0x3A, 0x3B, 0x3C, 0x3D, 0x3E, 0x3F};

    private final byte[] pixels = new byte[PIXEL_COUNT];

    /** Initialises an all-zero 640x480 Mode 12h framebuffer. */
    public Mode12Canvas() {}

    /**
     * Returns the canonical EGA VGA-DAC slot ({@code 0..63}) assigned to Mode 12h nibble {@code colourIndex & 0x0F}.
     */
    public static int mappedDacSlot(int colourIndex) {
        return ATTR_MAP[colourIndex & 0x0F];
    }

    /** Clears every pixel in the 640x480 framebuffer to colour index {@code 0}. */
    public void clear() {
        Arrays.fill(pixels, (byte) 0);
    }

    /**
     * Copies {@code rows} horizontal scanlines starting at row {@code 0} of {@code strip} into the canvas starting at
     * {@code dstY}, masking every source pixel to {@code 0..15} and zeroing any trailing columns past
     * {@code strip.width()} (for example 636-pixel-wide captions on the 640-pixel scanline).
     *
     * @throws NullPointerException when {@code strip} is null
     * @throws IllegalArgumentException when row bounds exceed {@code 0..480} or {@code strip.height()}
     */
    public void blitStrip(int dstY, int rows, IndexedPicture strip) {
        Objects.requireNonNull(strip, "strip");
        if (dstY < 0 || rows < 0 || dstY + rows > HEIGHT || rows > strip.height()) {
            throw new IllegalArgumentException(
                    "Invalid Mode 12h strip bounds: dstY=" + dstY + " rows=" + rows + " stripHeight=" + strip.height());
        }
        int copyWidth = Math.min(strip.width(), WIDTH);
        int srcWidth = strip.width();
        byte[] src = strip.visibleIndices();
        for (int row = 0; row < rows; row++) {
            int srcRow = row * srcWidth;
            int dstRow = (dstY + row) * WIDTH;
            for (int col = 0; col < copyWidth; col++) {
                pixels[dstRow + col] = (byte) (src[srcRow + col] & 0x0F);
            }
            if (copyWidth < WIDTH) {
                Arrays.fill(pixels, dstRow + copyWidth, dstRow + WIDTH, (byte) 0);
            }
        }
    }

    /** Returns the 4-bit colour index {@code 0..15} at {@code (x, y)}. */
    public int pixelAt(int x, int y) {
        if (x < 0 || x >= WIDTH || y < 0 || y >= HEIGHT) {
            throw new IndexOutOfBoundsException("Mode 12h coordinate (" + x + ", " + y + ") out of 640x480");
        }
        return pixels[(y * WIDTH) + x] & 0x0F;
    }

    /** Expands the 640x480 framebuffer through the EGA attribute map and live {@code dac} into RGBA8888 bytes. */
    public void expandToRgba8888(VgaDac dac, byte[] dstRgba) {
        Objects.requireNonNull(dac, "dac");
        Objects.requireNonNull(dstRgba, "dstRgba");
        if (dstRgba.length != RGBA_BYTE_COUNT) {
            throw new IllegalArgumentException("Expected " + RGBA_BYTE_COUNT + " bytes, got " + dstRgba.length);
        }
        byte[] rLut = new byte[16];
        byte[] gLut = new byte[16];
        byte[] bLut = new byte[16];
        for (int i = 0; i < 16; i++) {
            int slot = ATTR_MAP[i];
            rLut[i] = (byte) dac.rgb8Channel(slot, 0);
            gLut[i] = (byte) dac.rgb8Channel(slot, 1);
            bLut[i] = (byte) dac.rgb8Channel(slot, 2);
        }
        for (int i = 0; i < PIXEL_COUNT; i++) {
            int colour = pixels[i] & 0x0F;
            int out = i * 4;
            dstRgba[out] = rLut[colour];
            dstRgba[out + 1] = gLut[colour];
            dstRgba[out + 2] = bLut[colour];
            dstRgba[out + 3] = (byte) 0xFF;
        }
    }
}
