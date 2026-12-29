package org.openreunion.media.format.icon;

/** Checked exception thrown when an {@code ICON.ALL} sprite container violates strict framing or RLE bounds. */
public final class IconAllFormatException extends Exception {
    public IconAllFormatException(int offset, String message) {
        super(message + " at offset " + offset);
    }
}
