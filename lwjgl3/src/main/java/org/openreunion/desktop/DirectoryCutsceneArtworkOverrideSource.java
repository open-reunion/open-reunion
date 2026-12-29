package org.openreunion.desktop;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryUtil;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverride;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverrideSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Filesystem loader resolving optional user-supplied PNG cutscene overrides relative to a configured root directory.
 *
 * <p>No original or derivative 1994 artwork is bundled in Open Reunion. Users supply local PNG files matching the
 * classic surface dimensions ({@code 640x480} for Mode 12h narrative slides and {@code 320x200} for Mode 13h stills).
 * Pixels with {@code alpha >= 128} replace the underlying classic pixel; pixels with {@code alpha < 128} preserve the
 * original decoded image pixel.
 *
 * <p>Concrete examples:
 *
 * <ul>
 *   <li>{@code INTROP/3X.png} ({@code 640x480}) overrides {@code INTROP/3X1.PIC}–{@code INTROP/3X5.PIC} (the U.N.
 *       military tanks slide where the background tanks' upper domes are flat-cropped at {@code y = 110}, row 10 of
 *       {@code INTROP/3X2.PIC}). Supplying a transparent PNG with opaque pixels only above {@code y = 110} restores the
 *       domes while keeping the localised captions in {@code INTROP/3X5.PIC} intact.
 *   <li>{@code INTRO/ATTACK.png} ({@code 320x200}) overrides {@code INTRO/ATTACK.PIC}.
 * </ul>
 *
 * <p>Lookup checks exact relative names first and falls back to a single case-insensitive match within each directory.
 * Files must be regular files resolving inside the configured root (escaping symlinks are rejected), must not exceed
 * {@value #MAX_OVERRIDE_FILE_BYTES} bytes, and must decode to the exact expected dimensions. Missing directories,
 * missing files, traversal attempts, and invalid images fall back cleanly to original media without logging user
 * filesystem paths.
 */
final class DirectoryCutsceneArtworkOverrideSource implements CutsceneArtworkOverrideSource {
    static final int MAX_OVERRIDE_FILE_BYTES = 8 * 1024 * 1024;
    private static final int MODE12_WIDTH = 640;
    private static final int MODE12_HEIGHT = 480;
    private static final int MODE13_WIDTH = 320;
    private static final int MODE13_HEIGHT = 200;
    private static final int READ_CHUNK_BYTES = 8192;
    private static final Logger LOG = LoggerFactory.getLogger(DirectoryCutsceneArtworkOverrideSource.class);

    private final Path rootDirectory;

    DirectoryCutsceneArtworkOverrideSource(Path rootDirectory) {
        this.rootDirectory = Objects.requireNonNull(rootDirectory, "rootDirectory");
    }

    Path rootDirectory() {
        return rootDirectory;
    }

    @Override
    public Optional<CutsceneArtworkOverride> loadSlideOverride(String slideId) {
        String[] segments = parseRelativeSegments(slideId);
        if (segments == null) {
            return Optional.empty();
        }
        segments[segments.length - 1] = segments[segments.length - 1] + ".png";
        return loadPng(slideId, segments, MODE12_WIDTH, MODE12_HEIGHT);
    }

    @Override
    public Optional<CutsceneArtworkOverride> loadStillOverride(String canonicalPath) {
        String[] segments = parseRelativeSegments(canonicalPath);
        if (segments == null) {
            return Optional.empty();
        }
        String leaf = segments[segments.length - 1];
        if (leaf.length() > 4 && leaf.toUpperCase(Locale.ROOT).endsWith(".PIC")) {
            leaf = leaf.substring(0, leaf.length() - 4);
        }
        segments[segments.length - 1] = leaf + ".png";
        return loadPng(canonicalPath, segments, MODE13_WIDTH, MODE13_HEIGHT);
    }

    private Optional<CutsceneArtworkOverride> loadPng(
            String logicalId, String[] segments, int expectedWidth, int expectedHeight) {
        if (!Files.isDirectory(rootDirectory)) {
            return Optional.empty();
        }
        try {
            Path realRoot = rootDirectory.toRealPath();
            Optional<Path> resolved = resolveCaseInsensitive(realRoot, segments);
            if (resolved.isEmpty()) {
                return Optional.empty();
            }
            Path candidate = resolved.get();
            Path realFile = candidate.toRealPath();
            if (!realFile.startsWith(realRoot)) {
                LOG.warn("Ignoring cutscene override for {} because resolved target escapes override root", logicalId);
                return Optional.empty();
            }
            if (!Files.isRegularFile(realFile)) {
                return Optional.empty();
            }
            byte[] encoded = readBounded(realFile, logicalId);
            if (encoded == null) {
                return Optional.empty();
            }
            return decodeRgbaPng(encoded, logicalId, expectedWidth, expectedHeight);
        } catch (IOException | InvalidPathException ex) {
            LOG.warn("Failed to read cutscene override for {}; falling back to original media", logicalId, ex);
            return Optional.empty();
        }
    }

    private static Optional<Path> resolveCaseInsensitive(Path realRoot, String[] segments) throws IOException {
        Path current = realRoot;
        for (int i = 0; i < segments.length; i++) {
            String segment = segments[i];
            Path exact = current.resolve(segment);
            boolean isLeaf = i == segments.length - 1;
            if (isLeaf ? Files.exists(exact) : Files.isDirectory(exact)) {
                current = exact;
                continue;
            }
            String lowerTarget = segment.toLowerCase(Locale.ROOT);
            List<Path> matches;
            try (Stream<Path> entries = Files.list(current)) {
                matches = entries.filter(path -> {
                            Path fileName = path.getFileName();
                            return fileName != null
                                    && fileName.toString()
                                            .toLowerCase(Locale.ROOT)
                                            .equals(lowerTarget);
                        })
                        .limit(2)
                        .toList();
            }
            if (matches.size() != 1) {
                return Optional.empty();
            }
            current = matches.getFirst();
        }
        return Optional.of(current);
    }

    private static byte[] readBounded(Path file, String logicalId) throws IOException {
        try (InputStream in = Files.newInputStream(file);
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[READ_CHUNK_BYTES];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_OVERRIDE_FILE_BYTES) {
                    LOG.warn(
                            "Ignoring cutscene override for {} because file exceeds {} bytes",
                            logicalId,
                            MAX_OVERRIDE_FILE_BYTES);
                    return null;
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static Optional<CutsceneArtworkOverride> decodeRgbaPng(
            byte[] encodedBytes, String logicalId, int expectedWidth, int expectedHeight) {
        if (encodedBytes.length == 0) {
            LOG.warn("Ignoring empty cutscene override for {}", logicalId);
            return Optional.empty();
        }
        ByteBuffer encoded = MemoryUtil.memAlloc(encodedBytes.length);
        ByteBuffer decoded = null;
        try {
            encoded.put(encodedBytes).flip();
            int[] width = new int[1];
            int[] height = new int[1];
            int[] channels = new int[1];
            decoded = STBImage.stbi_load_from_memory(encoded, width, height, channels, STBImage.STBI_rgb_alpha);
            if (decoded == null) {
                LOG.warn(
                        "Ignoring invalid cutscene override PNG for {}: {}", logicalId, STBImage.stbi_failure_reason());
                return Optional.empty();
            }
            if (width[0] != expectedWidth || height[0] != expectedHeight) {
                LOG.warn(
                        "Ignoring cutscene override for {}: expected {}x{}, got {}x{}",
                        logicalId,
                        expectedWidth,
                        expectedHeight,
                        width[0],
                        height[0]);
                return Optional.empty();
            }
            byte[] rgba = new byte[Math.multiplyExact(Math.multiplyExact(expectedWidth, expectedHeight), 4)];
            // Use an absolute read so decoded.position() stays at 0; STBImage.stbi_image_free(ByteBuffer)
            // passes MemoryUtil.memAddress(buffer) (base + position) rather than memAddress0(buffer).
            decoded.get(0, rgba);
            return Optional.of(new CutsceneArtworkOverride(expectedWidth, expectedHeight, rgba));
        } finally {
            if (decoded != null) {
                // Reset position defensively so stbi_image_free always receives the base allocation address.
                decoded.rewind();
                STBImage.stbi_image_free(decoded);
            }
            MemoryUtil.memFree(encoded);
        }
    }

    private static String[] parseRelativeSegments(String logicalPath) {
        if (logicalPath == null || logicalPath.isBlank()) {
            return null;
        }
        if (logicalPath.indexOf('\\') >= 0 || logicalPath.indexOf(':') >= 0) {
            return null;
        }
        for (int i = 0; i < logicalPath.length(); i++) {
            char ch = logicalPath.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                return null;
            }
        }
        if (logicalPath.startsWith("/") || logicalPath.endsWith("/")) {
            return null;
        }
        String[] segments = logicalPath.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return null;
            }
        }
        return segments;
    }
}
