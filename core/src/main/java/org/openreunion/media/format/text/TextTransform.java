package org.openreunion.media.format.text;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure decoder for Reunion modular-shifted text streams ({@code TEXT/*.AT}, {@code .LOC}, {@code .SP}, {@code .TXT}).
 */
public final class TextTransform {
    public static final int MAX_SOURCE_BYTES = 1024 * 1024;
    public static final int MAX_RUN_LENGTH = 255;

    private TextTransform() {}

    /**
     * Inverts the per-line byte shift while preserving all {@code CR} ({@code 0x0D}) and {@code LF} ({@code 0x0A})
     * delimiters verbatim and resetting the character index on each delimiter byte individually.
     */
    public static byte[] decode(byte[] input) throws TextFormatException {
        Objects.requireNonNull(input, "input");
        if (input.length > MAX_SOURCE_BYTES) {
            throw new TextFormatException(0, "Text stream exceeds 1 MiB budget: " + input.length);
        }
        byte[] output = new byte[input.length];
        int p = 0;
        for (int i = 0; i < input.length; i++) {
            int raw = input[i] & 0xFF;
            if (raw == '\r' || raw == '\n') {
                output[i] = (byte) raw;
                p = 0;
            } else {
                p++;
                if (p > MAX_RUN_LENGTH) {
                    throw new TextFormatException(i, "Non-delimiter line exceeds " + MAX_RUN_LENGTH + " bytes");
                }
                int decoded = ((raw + 22_400 - (79 * p)) % 224) - 32;
                output[i] = (byte) (decoded & 0xFF);
            }
        }
        return output;
    }

    /** Decodes transformed bytes and splits on line breaks ({@code CRLF}, {@code CR}, or {@code LF}) cleanly. */
    public static List<String> decodeLines(byte[] input) throws TextFormatException {
        byte[] decoded = decode(input);
        var lines = new ArrayList<String>();
        int lineStart = 0;
        for (int i = 0; i < decoded.length; i++) {
            byte b = decoded[i];
            if (b == '\r' || b == '\n') {
                lines.add(new String(decoded, lineStart, i - lineStart, StandardCharsets.ISO_8859_1));
                if (b == '\r' && i + 1 < decoded.length && decoded[i + 1] == '\n') {
                    i++;
                }
                lineStart = i + 1;
            }
        }
        if (lineStart <= decoded.length && (lineStart < decoded.length || decoded.length == 0)) {
            if (lineStart < decoded.length) {
                lines.add(new String(decoded, lineStart, decoded.length - lineStart, StandardCharsets.ISO_8859_1));
            }
        }
        return List.copyOf(lines);
    }
}
