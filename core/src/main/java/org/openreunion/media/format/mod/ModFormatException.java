package org.openreunion.media.format.mod;

/** Thrown when a byte stream violates the strict 4-channel ProTracker {@code M.K.} module format contract. */
public final class ModFormatException extends Exception {
    /** Creates a format exception reporting the offending byte offset and failure reason. */
    public ModFormatException(int byteOffset, String message) {
        super("MOD format error at offset " + byteOffset + ": " + message);
    }
}
