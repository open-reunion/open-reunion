package org.openreunion.media.format.adlib;

/** Thrown when a byte stream violates the Reunion AdLib FM tune container or bounds contract. */
public final class AdlibFormatException extends Exception {
    /** Creates a format exception reporting the offending byte offset and failure reason. */
    public AdlibFormatException(int byteOffset, String message) {
        super("AdLib tune error at offset " + byteOffset + ": " + message);
    }
}
