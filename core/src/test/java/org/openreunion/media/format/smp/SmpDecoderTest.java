package org.openreunion.media.format.smp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.testing.OriginalMediaAssumptions;

class SmpDecoderTest {

    @Test
    @DisplayName("SmpDecoder decodes strict headerless type-1 streams and computes rational rates")
    void decodesStrictSmp() throws SmpFormatException {
        byte[] samples = new byte[] {0, (byte) 128, (byte) 255, 64};
        byte[] smp = buildSmp(174, samples);

        SmpClip clip = SmpDecoder.decode(smp);
        assertThat(clip.frequencyDivisor()).isEqualTo(174);
        assertThat(clip.sampleCount()).isEqualTo(4);
        assertThat(clip.sampleRateHz()).isCloseTo(1_000_000.0 / (256 - 174), within(1e-9));
        assertThat(clip.sampleAtUnsigned(1)).isEqualTo(128);
        assertThat(clip.sampleAtUnsigned(2)).isEqualTo(255);

        byte[] copy = clip.unsignedSamples();
        copy[0] = 99;
        assertThat(clip.sampleAtUnsigned(0)).isZero();

        SmpClip minDiv = SmpDecoder.decode(buildSmp(0, new byte[] {(byte) 0x80}));
        assertThat(minDiv.sampleRateHz()).isCloseTo(1_000_000.0 / 256.0, within(1e-9));
        SmpClip minCorpusDiv = SmpDecoder.decode(buildSmp(56, new byte[] {(byte) 0x80}));
        assertThat(minCorpusDiv.sampleRateHz()).isCloseTo(5_000.0, within(1e-9));
        SmpClip maxCorpusDiv = SmpDecoder.decode(buildSmp(206, new byte[] {(byte) 0x80}));
        assertThat(maxCorpusDiv.sampleRateHz()).isCloseTo(20_000.0, within(1e-9));
        SmpClip maxDiv = SmpDecoder.decode(buildSmp(255, new byte[] {(byte) 0x80}));
        assertThat(maxDiv.sampleRateHz()).isCloseTo(1_000_000.0, within(1e-9));

        byte[] multiByteSamples = new byte[65_600];
        multiByteSamples[0] = 0x11;
        multiByteSamples[multiByteSamples.length - 1] = (byte) 0xFE;
        SmpClip largeClip = SmpDecoder.decode(buildSmp(174, multiByteSamples));
        assertThat(largeClip.sampleCount()).isEqualTo(65_600);
        assertThat(largeClip.sampleAtUnsigned(0)).isEqualTo(0x11);
        assertThat(largeClip.sampleAtUnsigned(65_599)).isEqualTo(0xFE);

        byte[] midSamples = new byte[300];
        assertThat(SmpDecoder.decode(buildSmp(174, midSamples)).sampleCount()).isEqualTo(300);

        byte[] highBitSample = buildSmp(128, new byte[] {(byte) 0x80});
        assertThat(SmpDecoder.decode(highBitSample).frequencyDivisor()).isEqualTo(128);
    }

    @Test
    @DisplayName("SmpDecoder rejects wrong block types, codecs, missing terminators, truncations, and size mismatches")
    void rejectsMalformedSmpStreams() {
        assertThatThrownBy(() -> SmpDecoder.decode(null)).isInstanceOf(NullPointerException.class);
        for (int trunc = 0; trunc <= 6; trunc++) {
            final int size = trunc;
            assertThatThrownBy(() -> SmpDecoder.decode(new byte[size])).isInstanceOf(SmpFormatException.class);
        }

        assertThatThrownBy(() -> new SmpClip(-1, new byte[] {0})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SmpClip(256, new byte[] {0})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SmpClip(174, new byte[0])).isInstanceOf(IllegalArgumentException.class);

        byte[] valid = buildSmp(174, new byte[] {10, 20, 30});
        byte[] wrongType = valid.clone();
        wrongType[0] = 2;
        byte[] wrongCodec = valid.clone();
        wrongCodec[5] = 1;
        byte[] missingTerminator = valid.clone();
        missingTerminator[missingTerminator.length - 1] = 1;
        byte[] trailing = new byte[valid.length + 1];
        System.arraycopy(valid, 0, trailing, 0, valid.length);
        byte[] tooShortBlockLen = new byte[] {1, 2, 0, 0, (byte) 174, 0, 0};

        for (byte[] bad : List.of(wrongType, wrongCodec, missingTerminator, trailing, tooShortBlockLen)) {
            assertThatThrownBy(() -> SmpDecoder.decode(bad)).isInstanceOf(SmpFormatException.class);
        }
        assertThatThrownBy(() -> SmpDecoder.decode(new byte[SmpDecoder.MAX_ENCODED_BYTES + 1]))
                .isInstanceOf(SmpFormatException.class);
    }

    @Test
    @DisplayName("SmpDecoder decodes all 92 SOUND/*.SMP resources within contracted rate and size invariants")
    void decodesFullSoundDirectorySmpCorpus() throws IOException, SmpFormatException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path soundDir = floppyDir.resolve("SOUND");
        Assumptions.assumeTrue(Files.isDirectory(soundDir), "Original SOUND directory unavailable");
        List<Path> files;
        try (var stream = Files.list(soundDir)) {
            files = stream.filter(p -> p.getFileName().toString().toUpperCase().endsWith(".SMP"))
                    .sorted()
                    .toList();
        }
        assertThat(files).hasSize(92);
        for (Path p : files) {
            byte[] raw = Files.readAllBytes(p);
            SmpClip clip = SmpDecoder.decode(raw);
            assertThat(clip.sampleCount()).isEqualTo(raw.length - 7);
            assertThat(clip.sampleRateHz()).isBetween(5_000.0, 20_000.0);
        }
    }

    private static byte[] buildSmp(int divisor, byte[] samples) {
        int blockLen = samples.length + 2;
        byte[] out = new byte[blockLen + 5];
        out[0] = 1;
        out[1] = (byte) (blockLen & 0xFF);
        out[2] = (byte) ((blockLen >>> 8) & 0xFF);
        out[3] = (byte) ((blockLen >>> 16) & 0xFF);
        out[4] = (byte) (divisor & 0xFF);
        out[5] = 0;
        System.arraycopy(samples, 0, out, 6, samples.length);
        out[out.length - 1] = 0;
        return out;
    }
}
