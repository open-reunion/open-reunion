package org.openreunion.media.format.smp;

/** Thrown when a byte stream violates the strict headerless {@code SMP/VOC} block format contract. */
public final class SmpFormatException extends Exception {
    /** Creates a format exception reporting the offending byte offset and failure reason. */
    public SmpFormatException(int byteOffset, String message) {
        super("SMP format error at offset " + byteOffset + ": " + message);
    }
}
