package org.openreunion.media.format.vec;

/** Thrown when a byte stream violates the strict {@code VEC} 3D model record contract. */
public final class VecFormatException extends Exception {
    /** Creates a format exception reporting the offending byte offset and failure reason. */
    public VecFormatException(int byteOffset, String message) {
        super("VEC format error at offset " + byteOffset + ": " + message);
    }
}
