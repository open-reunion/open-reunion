package org.openreunion.media.format.vec;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable decoded record inside a {@code VEC} 3D model file preserving signed 16-bit vertex triples, distinct 1-based
 * vertex edge pairs, and verbatim 20-byte opaque polygon rows.
 */
public record VecRecord(int offset, int length, short[] vertexTriples, byte[] edgePairs, byte[] opaqueRows) {
    public static final int OPAQUE_ROW_BYTES = 20;

    public VecRecord {
        if (offset < 0 || length < 0) {
            throw new IllegalArgumentException("Record offset/length must be non-negative");
        }
        Objects.requireNonNull(vertexTriples, "vertexTriples");
        Objects.requireNonNull(edgePairs, "edgePairs");
        Objects.requireNonNull(opaqueRows, "opaqueRows");
        if (vertexTriples.length == 0 || (vertexTriples.length % 3) != 0) {
            throw new IllegalArgumentException("vertexTriples must contain a positive multiple of 3 shorts");
        }
        if (edgePairs.length == 0 || (edgePairs.length % 2) != 0) {
            throw new IllegalArgumentException("edgePairs must contain a positive multiple of 2 bytes");
        }
        if (opaqueRows.length == 0 || (opaqueRows.length % OPAQUE_ROW_BYTES) != 0) {
            throw new IllegalArgumentException("opaqueRows must contain a positive multiple of 20 bytes");
        }
        vertexTriples = vertexTriples.clone();
        edgePairs = edgePairs.clone();
        opaqueRows = opaqueRows.clone();
    }

    public int vertexCount() {
        return vertexTriples.length / 3;
    }

    public int edgeCount() {
        return edgePairs.length / 2;
    }

    public int opaqueRowCount() {
        return opaqueRows.length / OPAQUE_ROW_BYTES;
    }

    public int vertexX(int index) {
        return vertexTriples[index * 3];
    }

    public int vertexY(int index) {
        return vertexTriples[(index * 3) + 1];
    }

    public int vertexZ(int index) {
        return vertexTriples[(index * 3) + 2];
    }

    /** Returns the 1-based first endpoint vertex index ({@code 1..vertexCount()}) of edge {@code edgeIndex}. */
    public int edgeFrom(int edgeIndex) {
        return edgePairs[edgeIndex * 2] & 0xFF;
    }

    /** Returns the 1-based second endpoint vertex index ({@code 1..vertexCount()}) of edge {@code edgeIndex}. */
    public int edgeTo(int edgeIndex) {
        return edgePairs[(edgeIndex * 2) + 1] & 0xFF;
    }

    @Override
    public short[] vertexTriples() {
        return vertexTriples.clone();
    }

    @Override
    public byte[] edgePairs() {
        return edgePairs.clone();
    }

    @Override
    public byte[] opaqueRows() {
        return opaqueRows.clone();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof VecRecord that)) {
            return false;
        }
        return offset == that.offset
                && length == that.length
                && Arrays.equals(vertexTriples, that.vertexTriples)
                && Arrays.equals(edgePairs, that.edgePairs)
                && Arrays.equals(opaqueRows, that.opaqueRows);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(offset, length);
        result = (31 * result) + Arrays.hashCode(vertexTriples);
        result = (31 * result) + Arrays.hashCode(edgePairs);
        return (31 * result) + Arrays.hashCode(opaqueRows);
    }
}
