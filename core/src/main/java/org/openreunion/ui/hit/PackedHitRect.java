package org.openreunion.ui.hit;

/** Packed hotspot rectangle with signed 16-bit right bound and unsigned 8-bit bottom bound, both inclusive. */
public record PackedHitRect(short x, int y, short width, int height) {
    public PackedHitRect {
        if (y < 0 || y > 255) {
            throw new IllegalArgumentException("Packed y must fit in unsigned byte 0..255: " + y);
        }
        if (height < 0 || height > 255) {
            throw new IllegalArgumentException("Packed height must fit in unsigned byte 0..255: " + height);
        }
    }

    /** Convenience factory converting integer parameters to the packed domain. */
    public static PackedHitRect of(int x, int y, int width, int height) {
        return new PackedHitRect((short) x, y, (short) width, height);
    }

    /** Computes the inclusive right edge using signed 16-bit arithmetic: {@code signed16(x + width - 1)}. */
    public short inclusiveRight() {
        return (short) (x + width - 1);
    }

    /** Computes the inclusive bottom edge using unsigned 8-bit arithmetic: {@code uint8(y + height - 1)}. */
    public int inclusiveBottom() {
        return (y + height - 1) & 0xFF;
    }

    /** Returns {@code true} when {@code (px, py)} lies within the inclusive packed rectangle bounds. */
    public boolean contains(int px, int py) {
        return px >= x && px <= inclusiveRight() && py >= y && py <= inclusiveBottom();
    }
}
