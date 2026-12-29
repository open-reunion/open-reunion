package org.openreunion.media.format.vec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;

/**
 * Pure strict decoder for count-delimited {@code VEC} 3D model resources ({@code V1.VEC}–{@code V35.VEC}).
 *
 * <p>Validates the {@code 0xFFFF} EOF terminator, non-empty record list, positive section counts, exact payload extent
 * {@code L == 6 + 6*A + 2*B + 20*C}, 1-based vertex index bounds {@code 1..A} with distinct endpoints, and verbatim
 * preservation of every 20-byte opaque polygon row.
 */
public final class VecDecoder {
    public static final String DECODER_ID = "vec-model";
    public static final int DECODER_REVISION = 1;
    public static final int MAX_ENCODED_BYTES = 1024 * 1024;
    public static final int MAX_RECORDS = 4096;

    private VecDecoder() {}

    /**
     * Decodes a strict {@code VEC} byte stream into an immutable {@link VecModel}.
     *
     * @throws NullPointerException when {@code source} is null
     * @throws VecFormatException when framing, section counts, edge indices, or terminator fail validation
     */
    public static VecModel decode(byte[] source) throws VecFormatException {
        Objects.requireNonNull(source, "source");
        if (source.length > MAX_ENCODED_BYTES) {
            throw new VecFormatException(0, "VEC stream exceeds safety budget of " + MAX_ENCODED_BYTES + " bytes");
        }
        var records = new ArrayList<VecRecord>();
        int offset = 0;
        while (true) {
            int length = readWord(source, offset, source.length);
            if (length == 0xFFFF) {
                if (offset + 2 != source.length) {
                    throw new VecFormatException(offset + 2, "Trailing bytes after VEC 0xFFFF terminator");
                }
                if (records.isEmpty()) {
                    throw new VecFormatException(offset, "Empty VEC stream with no model records is unsupported");
                }
                return new VecModel(records);
            }
            if (records.size() >= MAX_RECORDS) {
                throw new VecFormatException(offset, "VEC record count exceeds safety budget " + MAX_RECORDS);
            }
            int end = offset + 2 + length;
            if (end > source.length) {
                throw new VecFormatException(offset, "VEC record payload exceeds source extent");
            }
            int vertexCount = readWord(source, offset + 2, end);
            int pairsCountAt = offset + 4 + (6 * vertexCount);
            int edgeCount = readWord(source, pairsCountAt, end);
            int rowsCountAt = pairsCountAt + 2 + (2 * edgeCount);
            int opaqueRowCount = readWord(source, rowsCountAt, end);
            if (vertexCount == 0 || edgeCount == 0 || opaqueRowCount == 0) {
                throw new VecFormatException(offset + 2, "Zero section count inside VEC record is unsupported");
            }
            if (rowsCountAt + 2L + ((long) VecRecord.OPAQUE_ROW_BYTES * opaqueRowCount) != end) {
                throw new VecFormatException(
                        rowsCountAt, "VEC record section count equation differs from declared payload length");
            }
            short[] vertices = new short[vertexCount * 3];
            for (int i = 0; i < vertices.length; i++) {
                int pos = offset + 4 + (i * 2);
                vertices[i] = (short) ((source[pos] & 0xFF) | ((source[pos + 1] & 0xFF) << 8));
            }
            for (int i = pairsCountAt + 2; i < rowsCountAt; i += 2) {
                int v0 = source[i] & 0xFF;
                int v1 = source[i + 1] & 0xFF;
                if (v0 == 0 || v0 > vertexCount || v1 == 0 || v1 > vertexCount) {
                    throw new VecFormatException(i, "VEC edge vertex index out of bounds 1.." + vertexCount);
                }
                if (v0 == v1) {
                    throw new VecFormatException(i, "Degenerate VEC edge pair referencing identical vertex " + v0);
                }
            }
            byte[] edgePairs = Arrays.copyOfRange(source, pairsCountAt + 2, rowsCountAt);
            byte[] opaqueRows = Arrays.copyOfRange(source, rowsCountAt + 2, end);
            records.add(new VecRecord(offset, length, vertices, edgePairs, opaqueRows));
            offset = end;
        }
    }

    private static int readWord(byte[] source, int offset, int end) throws VecFormatException {
        if (offset > end - 2) {
            throw new VecFormatException(Math.min(offset, end), "Truncated 16-bit word or section in VEC stream");
        }
        return (source[offset] & 0xFF) | ((source[offset + 1] & 0xFF) << 8);
    }
}
