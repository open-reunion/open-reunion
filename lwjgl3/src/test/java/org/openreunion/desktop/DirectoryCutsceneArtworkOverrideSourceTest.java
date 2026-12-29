package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverride;

class DirectoryCutsceneArtworkOverrideSourceTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Loads a 640x480 INTROP/3X.png slide override preserving exact RGBA pixels and alpha")
    void loadsMode12SlideOverrideWithAlpha() throws IOException {
        byte[] rgba = new byte[640 * 480 * 4];
        int patch = ((105 * 640) + 240) * 4;
        rgba[patch] = (byte) 210;
        rgba[patch + 1] = (byte) 215;
        rgba[patch + 2] = (byte) 220;
        rgba[patch + 3] = (byte) 255;

        Path file = tempDir.resolve("INTROP").resolve("3X.png");
        Files.createDirectories(file.getParent());
        Files.write(file, encodeRgbaPng(640, 480, rgba));

        var source = new DirectoryCutsceneArtworkOverrideSource(tempDir);
        Optional<CutsceneArtworkOverride> loaded = source.loadSlideOverride("INTROP/3X");

        assertThat(loaded).isPresent();
        CutsceneArtworkOverride override = loaded.get();
        assertThat(override.width()).isEqualTo(640);
        assertThat(override.height()).isEqualTo(480);
        assertThat(override.rgba8888()).isEqualTo(rgba);
    }

    @Test
    @DisplayName("Resolves slide overrides case-insensitively across nested directories")
    void resolvesSlideOverrideCaseInsensitively() throws IOException {
        byte[] rgba = new byte[640 * 480 * 4];
        rgba[3] = (byte) 255;
        Path file = tempDir.resolve("introp").resolve("3x.png");
        Files.createDirectories(file.getParent());
        Files.write(file, encodeRgbaPng(640, 480, rgba));

        var source = new DirectoryCutsceneArtworkOverrideSource(tempDir);
        assertThat(source.loadSlideOverride("INTROP/3X")).isPresent();
    }

    @Test
    @DisplayName("Loads a 320x200 still override by stripping .PIC suffix from canonical path")
    void loadsMode13StillOverrideFromPicPath() throws IOException {
        byte[] rgba = new byte[320 * 200 * 4];
        rgba[0] = (byte) 12;
        rgba[1] = (byte) 34;
        rgba[2] = (byte) 56;
        rgba[3] = (byte) 255;
        Path file = tempDir.resolve("INTRO").resolve("ATTACK.png");
        Files.createDirectories(file.getParent());
        Files.write(file, encodeRgbaPng(320, 200, rgba));

        var source = new DirectoryCutsceneArtworkOverrideSource(tempDir);
        Optional<CutsceneArtworkOverride> loaded = source.loadStillOverride("INTRO/ATTACK.PIC");

        assertThat(loaded).isPresent();
        assertThat(loaded.get().width()).isEqualTo(320);
        assertThat(loaded.get().height()).isEqualTo(200);
        assertThat(loaded.get().rgba8888()).isEqualTo(rgba);
    }

    @Test
    @DisplayName("Repeatedly loads and frees slide and still PNG overrides without corrupting native heap memory")
    void releasesDecodedBuffersCleanlyAcrossRepeatedLoads() throws IOException {
        byte[] slideRgba = new byte[640 * 480 * 4];
        int slidePatch = ((105 * 640) + 240) * 4;
        slideRgba[slidePatch] = (byte) 180;
        slideRgba[slidePatch + 1] = (byte) 190;
        slideRgba[slidePatch + 2] = (byte) 200;
        slideRgba[slidePatch + 3] = (byte) 255;

        byte[] stillRgba = new byte[320 * 200 * 4];
        stillRgba[0] = (byte) 12;
        stillRgba[1] = (byte) 34;
        stillRgba[2] = (byte) 56;
        stillRgba[3] = (byte) 255;

        Path slideFile = tempDir.resolve("INTROP").resolve("3X.png");
        Files.createDirectories(slideFile.getParent());
        Files.write(slideFile, encodeRgbaPng(640, 480, slideRgba));

        Path stillFile = tempDir.resolve("INTRO").resolve("ATTACK.png");
        Files.createDirectories(stillFile.getParent());
        Files.write(stillFile, encodeRgbaPng(320, 200, stillRgba));

        var source = new DirectoryCutsceneArtworkOverrideSource(tempDir);
        for (int iteration = 0; iteration < 8; iteration++) {
            Optional<CutsceneArtworkOverride> slide = source.loadSlideOverride("INTROP/3X");
            assertThat(slide).as("slide iteration %d", iteration).isPresent();
            assertThat(slide.get().width()).isEqualTo(640);
            assertThat(slide.get().height()).isEqualTo(480);
            assertThat(slide.get().rgba8888()).isEqualTo(slideRgba);

            Optional<CutsceneArtworkOverride> still = source.loadStillOverride("INTRO/ATTACK.PIC");
            assertThat(still).as("still iteration %d", iteration).isPresent();
            assertThat(still.get().width()).isEqualTo(320);
            assertThat(still.get().height()).isEqualTo(200);
            assertThat(still.get().rgba8888()).isEqualTo(stillRgba);
        }
    }

    @Test
    @DisplayName("Returns empty when override directory or requested file does not exist")
    void returnsEmptyWhenMissing() {
        var missingRoot = new DirectoryCutsceneArtworkOverrideSource(tempDir.resolve("absent"));
        assertThat(missingRoot.loadSlideOverride("INTROP/3X")).isEmpty();
        assertThat(missingRoot.loadStillOverride("INTRO/ATTACK.PIC")).isEmpty();

        var emptyRoot = new DirectoryCutsceneArtworkOverrideSource(tempDir);
        assertThat(emptyRoot.loadSlideOverride("INTROP/3X")).isEmpty();
        assertThat(emptyRoot.loadStillOverride("INTRO/ATTACK.PIC")).isEmpty();
    }

    @Test
    @DisplayName("Rejects corrupt PNG bytes and mismatched dimensions without throwing")
    void rejectsCorruptAndWrongSizedPngs() throws IOException {
        Path introp = tempDir.resolve("INTROP");
        Files.createDirectories(introp);
        Files.write(introp.resolve("3X.png"), new byte[] {1, 2, 3, 4});
        Files.write(introp.resolve("4X.png"), encodeRgbaPng(320, 200, new byte[320 * 200 * 4]));

        var source = new DirectoryCutsceneArtworkOverrideSource(tempDir);
        assertThat(source.loadSlideOverride("INTROP/3X")).isEmpty();
        assertThat(source.loadSlideOverride("INTROP/4X")).isEmpty();
    }

    @ParameterizedTest(name = "rejects unsafe logical path \"{0}\"")
    @ValueSource(
            strings = {"", "   ", "../INTROP/3X", "INTROP/../3X", "/INTROP/3X", "INTROP\\3X", "INTROP/./3X", "C:/3X"})
    @DisplayName("Rejects traversal, absolute, drive-qualified, and backslash logical paths")
    void rejectsUnsafeLogicalPaths(String logicalPath) {
        var source = new DirectoryCutsceneArtworkOverrideSource(tempDir);

        assertThat(source.loadSlideOverride(logicalPath)).isEmpty();
        assertThat(source.loadStillOverride(logicalPath)).isEmpty();
    }

    @Test
    @DisplayName("Rejects symlinks that escape the configured override root directory")
    void rejectsSymlinkEscapingRoot() throws IOException {
        Path outside = Files.createTempDirectory("openreunion-outside-");
        try {
            Path target = outside.resolve("3X.png");
            Files.write(target, encodeRgbaPng(640, 480, new byte[640 * 480 * 4]));

            Path overrideRoot = tempDir.resolve("overrides");
            Path introp = overrideRoot.resolve("INTROP");
            Files.createDirectories(introp);
            Path link = introp.resolve("3X.png");
            try {
                Files.createSymbolicLink(link, target);
            } catch (UnsupportedOperationException | SecurityException _) {
                return;
            }

            var source = new DirectoryCutsceneArtworkOverrideSource(overrideRoot);
            assertThat(source.loadSlideOverride("INTROP/3X")).isEmpty();
        } finally {
            Files.deleteIfExists(outside.resolve("3X.png"));
            Files.deleteIfExists(outside);
        }
    }

    private static byte[] encodeRgbaPng(int width, int height, byte[] rgba) throws IOException {
        var raw = new byte[height * (1 + (width * 4))];
        int srcStride = width * 4;
        for (int y = 0; y < height; y++) {
            int dstRow = y * (1 + srcStride);
            raw[dstRow] = 0;
            System.arraycopy(rgba, y * srcStride, raw, dstRow + 1, srcStride);
        }
        var deflater = new Deflater();
        deflater.setInput(raw);
        deflater.finish();
        var compressed = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!deflater.finished()) {
            compressed.write(buf, 0, deflater.deflate(buf));
        }
        deflater.end();

        var out = new ByteArrayOutputStream();
        out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        ByteBuffer ihdr = ByteBuffer.allocate(13);
        ihdr.putInt(width)
                .putInt(height)
                .put((byte) 8)
                .put((byte) 6)
                .put((byte) 0)
                .put((byte) 0)
                .put((byte) 0);
        writeChunk(out, new byte[] {'I', 'H', 'D', 'R'}, ihdr.array());
        writeChunk(out, new byte[] {'I', 'D', 'A', 'T'}, compressed.toByteArray());
        writeChunk(out, new byte[] {'I', 'E', 'N', 'D'}, new byte[0]);
        return out.toByteArray();
    }

    private static void writeChunk(ByteArrayOutputStream out, byte[] tag, byte[] data) throws IOException {
        out.write(ByteBuffer.allocate(4).putInt(data.length).array());
        out.write(tag);
        out.write(data);
        var crc = new CRC32();
        crc.update(tag);
        crc.update(data);
        out.write(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }
}
