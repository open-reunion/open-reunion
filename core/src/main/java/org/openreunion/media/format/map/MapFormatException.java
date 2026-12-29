package org.openreunion.media.format.map;

/** Checked exception thrown when a planetary surface MAP stream violates strict framing or size bounds. */
public final class MapFormatException extends Exception {
    public MapFormatException(int offset, String message) {
        super(message + " at offset " + offset);
    }
}
