package org.openreunion.media.format.vec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.testing.OriginalMediaAssumptions;

class VecDecoderTest {

    @Test
    @DisplayName(
            "VecDecoder decodes multi-record geometry, preserves signed vertex triples and opaque 20-byte suffixes, and rejects invalid records")
    void decodesMultiRecordVecAndRejectsInvalidFraming() throws VecFormatException {
        byte[] opaqueA = new byte[20];
        opaqueA[0] = 1;
        opaqueA[1] = (byte) 0xFF;
        opaqueA[5] = 0x42; // nonzero byte after FF must survive verbatim
        byte[] valid = buildVec(List.of(
                new RawRec(new short[] {-1024, 0, 512, 1024, -512, 0}, new byte[] {1, 2}, opaqueA),
                new RawRec(new short[] {10, 20, 30, 40, 50, 60, 70, 80, 90}, new byte[] {1, 2, 2, 3}, new byte[20])));

        VecModel model = VecDecoder.decode(valid);
        assertThat(model.records()).hasSize(2);
        VecRecord rec0 = model.records().get(0);
        assertThat(rec0.vertexCount()).isEqualTo(2);
        assertThat(rec0.vertexX(0)).isEqualTo(-1024);
        assertThat(rec0.edgeFrom(0)).isEqualTo(1);
        assertThat(rec0.edgeTo(0)).isEqualTo(2);
        assertThat(rec0.opaqueRows()).isEqualTo(opaqueA);
        byte[] copiedOpaque = rec0.opaqueRows();
        copiedOpaque[0] = 99;
        assertThat(rec0.opaqueRows()[0]).isEqualTo((byte) 1);

        byte[] emptyBytes = new byte[0];
        byte[] oneByte = new byte[] {0x01};
        byte[] missingTerm = Arrays.copyOf(valid, valid.length - 2);
        byte[] truncatedPayload = Arrays.copyOf(valid, 8);
        byte[] zeroVerts = buildVecWithCounts(0, new short[0], 1, new byte[] {1, 2}, 1, new byte[20]);
        byte[] zeroEdges = buildVecWithCounts(2, new short[] {0, 0, 0, 1, 1, 1}, 0, new byte[0], 1, new byte[20]);
        byte[] zeroOpaque = buildVecWithCounts(2, new short[] {0, 0, 0, 1, 1, 1}, 1, new byte[] {1, 2}, 0, new byte[0]);
        byte[] emptyTerminated = new byte[] {(byte) 0xFF, (byte) 0xFF};
        byte[] trailingAfterTerm = new byte[valid.length + 1];
        System.arraycopy(valid, 0, trailingAfterTerm, 0, valid.length);
        byte[] equalEndpoints =
                buildVec(List.of(new RawRec(new short[] {1, 2, 3, 4, 5, 6}, new byte[] {1, 1}, new byte[20])));
        byte[] zeroPairVertex =
                buildVec(List.of(new RawRec(new short[] {1, 2, 3, 4, 5, 6}, new byte[] {0, 2}, new byte[20])));
        byte[] outOfRangeVertex =
                buildVec(List.of(new RawRec(new short[] {1, 2, 3, 4, 5, 6}, new byte[] {1, 3}, new byte[20])));
        byte[] badEquation = valid.clone();
        badEquation[0] = (byte) ((badEquation[0] & 0xFF) + 1);

        assertThatThrownBy(() -> VecDecoder.decode(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> VecDecoder.decode(new byte[VecDecoder.MAX_ENCODED_BYTES + 1]))
                .isInstanceOf(VecFormatException.class);
        for (byte[] bad : List.of(
                emptyBytes,
                oneByte,
                missingTerm,
                truncatedPayload,
                zeroVerts,
                zeroEdges,
                zeroOpaque,
                emptyTerminated,
                trailingAfterTerm,
                equalEndpoints,
                zeroPairVertex,
                outOfRangeVertex,
                badEquation)) {
            assertThatThrownBy(() -> VecDecoder.decode(bad)).isInstanceOf(VecFormatException.class);
        }

        // Reject > 4096 records
        var tooMany = new ByteArrayOutputStream();
        byte[] oneTinyRec =
                buildVec(List.of(new RawRec(new short[] {0, 0, 0, 1, 1, 1}, new byte[] {1, 2}, new byte[20])));
        byte[] recBytesOnly = Arrays.copyOf(oneTinyRec, oneTinyRec.length - 2);
        for (int r = 0; r <= VecDecoder.MAX_RECORDS; r++) {
            tooMany.writeBytes(recBytesOnly);
        }
        writeU16Le(tooMany, 0xFFFF);
        assertThatThrownBy(() -> VecDecoder.decode(tooMany.toByteArray())).isInstanceOf(VecFormatException.class);
    }

    @Test
    @DisplayName("VecDecoder validates all 35 VECTORS/V*.VEC files totalling 254 records and 84,742 bytes verbatim")
    void decodesFullVectorDirectoryCorpus() throws IOException, VecFormatException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path vecDir = floppyDir.resolve("VECTORS");
        Assumptions.assumeTrue(Files.isDirectory(vecDir), "Original VECTORS directory unavailable");

        int totalRecords = 0;
        long totalBytes = 0;
        for (int i = 1; i <= 35; i++) {
            byte[] raw = Files.readAllBytes(vecDir.resolve("V" + i + ".VEC"));
            totalBytes += raw.length;
            VecModel model = VecDecoder.decode(raw);
            totalRecords += model.records().size();
        }
        assertThat(totalRecords).isEqualTo(254);
        assertThat(totalBytes).isEqualTo(84_742L);

        // V27.VEC contains opaque rows lacking FF and nonzero trailing bytes; ensure verbatim retention.
        byte[] v27 = Files.readAllBytes(vecDir.resolve("V27.VEC"));
        VecModel v27Model = VecDecoder.decode(v27);
        assertThat(v27Model.records()).hasSize(5);
        assertThat(v27Model.records().get(0).opaqueRowCount()).isPositive();
    }

    private record RawRec(short[] verts, byte[] edges, byte[] opaqueRows) {}

    private static byte[] buildVec(List<RawRec> recs) {
        var out = new ByteArrayOutputStream();
        for (RawRec r : recs) {
            int a = r.verts.length / 3;
            int b = r.edges.length / 2;
            int c = r.opaqueRows.length / 20;
            int len = 6 + (6 * a) + (2 * b) + (20 * c);
            writeU16Le(out, len);
            writeU16Le(out, a);
            for (short s : r.verts) {
                writeU16Le(out, s & 0xFFFF);
            }
            writeU16Le(out, b);
            out.writeBytes(r.edges);
            writeU16Le(out, c);
            out.writeBytes(r.opaqueRows);
        }
        writeU16Le(out, 0xFFFF);
        return out.toByteArray();
    }

    private static byte[] buildVecWithCounts(int a, short[] verts, int b, byte[] edges, int c, byte[] opaqueRows) {
        var out = new ByteArrayOutputStream();
        int len = 6 + (6 * a) + (2 * b) + (20 * c);
        writeU16Le(out, len);
        writeU16Le(out, a);
        for (short s : verts) {
            writeU16Le(out, s & 0xFFFF);
        }
        writeU16Le(out, b);
        out.writeBytes(edges);
        writeU16Le(out, c);
        out.writeBytes(opaqueRows);
        writeU16Le(out, 0xFFFF);
        return out.toByteArray();
    }

    private static void writeU16Le(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }
}
