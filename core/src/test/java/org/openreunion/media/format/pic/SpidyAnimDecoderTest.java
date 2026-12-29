package org.openreunion.media.format.pic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.testing.OriginalMediaAssumptions;

class SpidyAnimDecoderTest {

    @Test
    @DisplayName(
            "SpidyAnimDecoder distinguishes previous-frame retention from first-frame restoration across skipped pixels")
    void distinguishesPreviousFrameAndFirstFrameComposition() throws PicFormatException {
        byte[] frame0 = new byte[] {10, 20, 30, 40}; // full literals
        byte[] frame1 = new byte[] {(byte) 0x81, (byte) 0xC2, 90, (byte) 0x81}; // skip 1, fill 2 with 90, skip 1
        byte[] frame2 = new byte[] {(byte) 0x82, 55, (byte) 0x81}; // skip 2, literal 55, skip 1
        byte[] frame3 = new byte[] {(byte) 0x84}; // skip entire 2x2 frame
        byte[] frame4 = new byte[] {0, (byte) 0x83}; // literal 0 overwrites pixel 0, skips rest

        byte[] anim = buildSpidyAnim(2, 2, List.of(frame0, frame1, frame2, frame3, frame4));

        List<SpidyAnimDecoder.Frame> previous = SpidyAnimDecoder.decodePreviousFrame(anim);
        assertThat(previous).hasSize(5);
        assertThat(previous.get(0).indices()).containsExactly(10, 20, 30, 40);
        assertThat(previous.get(1).indices()).containsExactly(10, 90, 90, 40);
        assertThat(previous.get(2).indices()).containsExactly(10, 90, 55, 40);
        assertThat(previous.get(3).indices()).containsExactly(10, 90, 55, 40);
        assertThat(previous.get(4).indices()).containsExactly(0, 90, 55, 40);

        List<SpidyAnimDecoder.Frame> first = SpidyAnimDecoder.decodeFirstFrame(anim);
        assertThat(first).hasSize(5);
        assertThat(first.get(0).indices()).containsExactly(10, 20, 30, 40);
        assertThat(first.get(1).indices()).containsExactly(10, 90, 90, 40);
        assertThat(first.get(2).indices()).containsExactly(10, 20, 55, 40);
        assertThat(first.get(3).indices()).containsExactly(10, 20, 30, 40);
        assertThat(first.get(4).indices()).containsExactly(0, 20, 30, 40);

        byte[] singleFrame = buildSpidyAnim(2, 2, List.of(frame0));
        assertThat(SpidyAnimDecoder.decodeFirstFrame(singleFrame))
                .isEqualTo(SpidyAnimDecoder.decodePreviousFrame(singleFrame));
    }

    @Test
    @DisplayName(
            "SpidyAnimDecoder supports extended tokens, high unsigned fills, cross-row spans, and defensive copies")
    void decodesExtendedTokensCrossRowSpansAndDefensiveCopies() throws PicFormatException {
        byte[] frame0 = new byte[] {(byte) 0xC0, 12, 0, (byte) 200}; // extended fill 12 with 200
        byte[] frame1 =
                new byte[] {(byte) 0x86, (byte) 0xC4, (byte) 255, (byte) 0x82}; // cross-row skip 6, fill 4x255, skip 2
        byte[] frame2 = new byte[] {(byte) 0x80, 10, 0, (byte) 0xC2, 127}; // extended skip 10, fill 2x127

        byte[] anim = buildSpidyAnim(4, 3, List.of(frame0, frame1, frame2));

        List<SpidyAnimDecoder.Frame> previous = SpidyAnimDecoder.decodePreviousFrame(anim);
        List<SpidyAnimDecoder.Frame> first = SpidyAnimDecoder.decodeFirstFrame(anim);

        assertThat(previous.get(2).indices())
                .containsExactly(200, 200, 200, 200, 200, 200, 255, 255, 255, 255, 127, 127);
        assertThat(first.get(2).indices()).containsExactly(200, 200, 200, 200, 200, 200, 200, 200, 200, 200, 127, 127);

        SpidyAnimDecoder.Frame last = first.get(2);
        assertThat(last.width()).isEqualTo(4);
        assertThat(last.height()).isEqualTo(3);
        assertThat(last.indexAt(3, 2)).isEqualTo(127);
        byte[] copy = last.indices();
        copy[11] = 1;
        assertThat(last.indexAt(3, 2)).isEqualTo(127);
        assertThatThrownBy(() -> last.indexAt(4, 0)).isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    @DisplayName(
            "SpidyAnimDecoder rejects null, empty, malformed, mismatched, and under/over-traversing streams in both modes")
    void rejectsMalformedStreamsInBothModes() {
        assertThatThrownBy(() -> SpidyAnimDecoder.decodePreviousFrame(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> SpidyAnimDecoder.decodeFirstFrame(null)).isInstanceOf(NullPointerException.class);

        assertBothModesReject(new byte[0]);
        assertBothModesReject(new byte[14]); // truncated header

        byte[] badMagic = buildSpidyAnim(2, 2, List.of(new byte[] {(byte) 0xC4, 1}));
        badMagic[4] = 'X';
        assertBothModesReject(badMagic);

        assertBothModesReject(buildSpidyAnim(3, 2, List.of(new byte[] {(byte) 0xC6, 1}))); // odd width
        assertBothModesReject(buildSpidyAnim(0, 2, List.of(new byte[0]))); // zero width

        byte[] first2x2 = buildSpidyAnim(2, 2, List.of(new byte[] {(byte) 0xC4, 1}));
        byte[] second4x2 = buildSpidyAnim(4, 2, List.of(new byte[] {(byte) 0xC8, 2}));
        byte[] mismatchedDims = new byte[first2x2.length + second4x2.length];
        System.arraycopy(first2x2, 0, mismatchedDims, 0, first2x2.length);
        System.arraycopy(second4x2, 0, mismatchedDims, first2x2.length, second4x2.length);
        assertBothModesReject(mismatchedDims);

        assertBothModesReject(buildSpidyAnim(2, 2, List.of(new byte[] {1, 2, 3}))); // under-traversal
        assertBothModesReject(buildSpidyAnim(2, 2, List.of(new byte[] {1, 2, 3, 4, 5}))); // over-traversal
        assertBothModesReject(buildSpidyAnim(2, 2, List.of(new byte[] {(byte) 0x80, 0, 0}))); // zero extended skip
        assertBothModesReject(buildSpidyAnim(2, 2, List.of(new byte[] {(byte) 0xC0, 0, 0, 1}))); // zero extended fill
        assertBothModesReject(buildSpidyAnim(2, 2, List.of(new byte[] {(byte) 0x84}))); // skip in frame 0
        assertBothModesReject(buildSpidyAnim(2, 2, List.of(new byte[] {(byte) 0x80, 4, 0}))); // ext skip in frame 0
    }

    @Test
    @DisplayName(
            "SpidyAnimDecoder discriminates first-frame and previous-frame modes at third frame (index 2) on MAIN17.ANI and on later frames of MAIN11/12.ANI")
    void discriminatesThirdFrameOnRealOriginalAnims() throws IOException, PicFormatException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        byte[] main17 = Files.readAllBytes(floppyDir.resolve("ANIM/MAIN17.ANI"));
        List<SpidyAnimDecoder.Frame> main17Prev = SpidyAnimDecoder.decodePreviousFrame(main17);
        List<SpidyAnimDecoder.Frame> main17First = SpidyAnimDecoder.decodeFirstFrame(main17);
        assertThat(main17Prev.size()).isEqualTo(main17First.size()).isGreaterThanOrEqualTo(3);
        assertThat(main17Prev.get(0)).isEqualTo(main17First.get(0));
        assertThat(main17Prev.get(1)).isEqualTo(main17First.get(1));
        assertThat(Arrays.equals(main17Prev.get(2).indices(), main17First.get(2).indices()))
                .as("Frame 2 (third frame) of ANIM/MAIN17.ANI must diverge between PREVIOUS_FRAME and FIRST_FRAME")
                .isFalse();

        for (String name : List.of("ANIM/MAIN11.ANI", "ANIM/MAIN12.ANI")) {
            byte[] bytes = Files.readAllBytes(floppyDir.resolve(name));
            List<SpidyAnimDecoder.Frame> previous = SpidyAnimDecoder.decodePreviousFrame(bytes);
            List<SpidyAnimDecoder.Frame> first = SpidyAnimDecoder.decodeFirstFrame(bytes);
            assertThat(previous.size()).isEqualTo(first.size()).isGreaterThanOrEqualTo(3);
            assertThat(previous.get(0)).isEqualTo(first.get(0));
            assertThat(previous.get(1)).isEqualTo(first.get(1));
            int differingLaterFrames = 0;
            for (int i = 2; i < previous.size(); i++) {
                if (!Arrays.equals(previous.get(i).indices(), first.get(i).indices())) {
                    differingLaterFrames++;
                }
            }
            assertThat(differingLaterFrames)
                    .as("Frames >= 2 of %s must diverge between PREVIOUS_FRAME and FIRST_FRAME", name)
                    .isPositive();
        }
    }

    @Test
    @DisplayName("SpidyAnimDecoder enforces MAX_TOTAL_PIXELS and Frame checks positive dimensions and pixel counts")
    void enforcesTotalPixelBudgetAndFrameInvariants() {
        assertThatThrownBy(() -> new SpidyAnimDecoder.Frame(0, 10, new byte[0]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SpidyAnimDecoder.Frame(2, 0, new byte[0]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SpidyAnimDecoder.Frame(4, 4, new byte[10]))
                .isInstanceOf(IllegalArgumentException.class);

        // 1,050 frames * (320 * 200) = 67,200,000 > MAX_TOTAL_PIXELS (67,108,864) while < MAX_FRAMES (4,096)
        // Extended fill token 0xC0 + count 64,000 (0xFA00 LE) + value 0x01 builds valid frame 0 cleanly.
        byte[] fillFrame0 = new byte[] {(byte) 0xC0, 0x00, (byte) 0xFA, 0x01};
        var frames = new java.util.ArrayList<byte[]>();
        frames.add(fillFrame0);
        byte[] noChange = new byte[0];
        for (int f = 1; f < 1050; f++) {
            frames.add(noChange);
        }
        byte[] overTotalPixels = buildSpidyAnim(320, 200, frames);
        assertBothModesReject(overTotalPixels);
    }

    @Test
    @DisplayName(
            "SpidyAnimDecoder decodePreviousFrameSubrange clears pre-start deltas when accumulateBeforeStart is false and validates full EOF")
    void decodesPreviousFrameSubrangeWithClearAndEofValidation() throws PicFormatException {
        byte[] frame0 = new byte[] {(byte) 0xC4, 0x05}; // pixels 0..3 = index 5
        byte[] frame1 = new byte[] {(byte) 0x82, 0x09, 0x09}; // skip 2, literal 9, literal 9 -> [0,0,9,9] or [5,5,9,9]
        byte[] frame2 = new byte[] {(byte) 0x83, 0x0B}; // skip 3, literal 11
        byte[] stream = buildSpidyAnim(2, 2, List.of(frame0, frame1, frame2));

        List<SpidyAnimDecoder.Frame> full = SpidyAnimDecoder.decodePreviousFrame(stream);
        assertThat(SpidyAnimDecoder.decodePreviousFrameSubrange(stream, 0, 3, true))
                .isEqualTo(full);

        List<SpidyAnimDecoder.Frame> clearedRange = SpidyAnimDecoder.decodePreviousFrameSubrange(stream, 1, 3, false);
        assertThat(clearedRange).hasSize(2);
        assertThat(clearedRange.get(0).indices()).containsExactly(0, 0, 9, 9);
        assertThat(clearedRange.get(1).indices()).containsExactly(0, 0, 9, 11);

        List<SpidyAnimDecoder.Frame> accumulatedRange =
                SpidyAnimDecoder.decodePreviousFrameSubrange(stream, 1, 2, true);
        assertThat(accumulatedRange).hasSize(1);
        assertThat(accumulatedRange.get(0).indices()).containsExactly(5, 5, 9, 9);

        assertThatThrownBy(() -> SpidyAnimDecoder.decodePreviousFrameSubrange(stream, -1, 1, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpidyAnimDecoder.decodePreviousFrameSubrange(stream, 2, 1, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpidyAnimDecoder.decodePreviousFrameSubrange(stream, 1, 4, false))
                .isInstanceOf(PicFormatException.class);

        byte[] truncatedTail = Arrays.copyOf(stream, stream.length - 1);
        assertThatThrownBy(() -> SpidyAnimDecoder.decodePreviousFrameSubrange(truncatedTail, 0, 2, true))
                .isInstanceOf(PicFormatException.class);
    }

    private static void assertBothModesReject(byte[] input) {
        assertThatThrownBy(() -> SpidyAnimDecoder.decodePreviousFrame(input)).isInstanceOf(PicFormatException.class);
        assertThatThrownBy(() -> SpidyAnimDecoder.decodeFirstFrame(input)).isInstanceOf(PicFormatException.class);
    }

    private static byte[] buildSpidyAnim(int width, int height, List<byte[]> payloads) {
        var out = new ByteArrayOutputStream();
        byte[] magic = "SpidyAnim".getBytes(StandardCharsets.US_ASCII);
        for (byte[] payload : payloads) {
            out.write(payload.length & 0xFF);
            out.write((payload.length >>> 8) & 0xFF);
            out.writeBytes(magic);
            out.write(width & 0xFF);
            out.write((width >>> 8) & 0xFF);
            out.write(height & 0xFF);
            out.write((height >>> 8) & 0xFF);
            out.writeBytes(payload);
        }
        return out.toByteArray();
    }
}
