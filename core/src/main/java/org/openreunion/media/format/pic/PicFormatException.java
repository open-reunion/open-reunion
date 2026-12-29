package org.openreunion.media.format.pic;

/** Thrown when a byte stream violates the strict {@code SpidyGfx} PIC format contract. */
public final class PicFormatException extends Exception {
    private final int byteOffset;

    /** Creates a format exception reporting the offending byte offset and failure reason. */
    public PicFormatException(int byteOffset, String message) {
        super("PIC format error at offset " + byteOffset + ": " + message);
        this.byteOffset = byteOffset;
    }

    /** Returns the zero-based byte offset where decoding failed. */
    public int byteOffset() {
        return byteOffset;
    }
}
