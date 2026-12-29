package org.openreunion.media.format.text;

/** Checked exception thrown when a transformed text or RAW slot resource violates strict bounds or grammar. */
public final class TextFormatException extends Exception {
    public TextFormatException(int offset, String message) {
        super(message + " at offset " + offset);
    }
}
