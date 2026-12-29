package org.openreunion.media.format.smp;

import java.util.Arrays;
import java.util.Objects;

/**
 * Pure strict decoder for headerless Creative Voice ({@code SMP}) single-block sound effects.
 *
 * <p>Validates the 1 MiB product safety cap, type {@code 0x01} sound block header, non-empty unsigned 8-bit mono PCM
 * codec ({@code 0x00}), exact EOF length invariant {@code sourceBytes == L + 5 == sampleBytes + 7}, and explicit
 * trailing {@code 0x00} terminator.
 */
public final class SmpDecoder {
    public static final String DECODER_ID = "smp-voc";
    public static final int DECODER_REVISION = 1;
    public static final int MAX_ENCODED_BYTES = 1024 * 1024;

    private SmpDecoder() {}

    /**
     * Decodes a strict headerless single-block {@code SMP} byte stream into an immutable {@link SmpClip}.
     *
     * @throws NullPointerException when {@code source} is null
     * @throws SmpFormatException when framing, codec, extent, or terminator checks fail
     */
    public static SmpClip decode(byte[] source) throws SmpFormatException {
        Objects.requireNonNull(source, "source");
        if (source.length > MAX_ENCODED_BYTES) {
            throw new SmpFormatException(0, "SMP stream exceeds safety budget of " + MAX_ENCODED_BYTES + " bytes");
        }
        if (source.length < 7) {
            throw new SmpFormatException(source.length, "Truncated SMP sound block: " + source.length + " bytes");
        }
        if (source[0] != 1) {
            throw new SmpFormatException(0, "Unsupported SMP block type: " + (source[0] & 0xFF));
        }
        int blockLength = (source[1] & 0xFF) | ((source[2] & 0xFF) << 8) | ((source[3] & 0xFF) << 16);
        if (blockLength < 3) {
            throw new SmpFormatException(1, "SMP block must contain divisor, codec, and at least 1 PCM byte");
        }
        if (blockLength + 5 != source.length) {
            throw new SmpFormatException(
                    Math.min(blockLength + 4, source.length),
                    "SMP declared block extent " + (blockLength + 5) + " differs from EOF " + source.length);
        }
        if (source[5] != 0) {
            throw new SmpFormatException(5, "Unsupported SMP codec " + (source[5] & 0xFF) + "; expected 0");
        }
        if (source[source.length - 1] != 0) {
            throw new SmpFormatException(source.length - 1, "Missing terminal 0x00 block after SMP stream");
        }
        int divisor = source[4] & 0xFF;
        byte[] samples = Arrays.copyOfRange(source, 6, source.length - 1);
        return new SmpClip(divisor, samples);
    }
}
