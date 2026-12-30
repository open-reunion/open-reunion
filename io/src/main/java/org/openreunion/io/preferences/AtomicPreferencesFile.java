package org.openreunion.io.preferences;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.io.json.JsonBudget;

/**
 * Safe bounded byte-file storage with symlink rejection and atomic temp-file replacement.
 *
 * <p>Has zero knowledge of JSON, schemas, or preferences domain semantics.
 */
final class AtomicPreferencesFile {
    static final int MAX_PREFERENCES_BYTES = JsonBudget.PREFERENCES.maxBytes();

    private final Path file;

    AtomicPreferencesFile(Path file) {
        this.file = Objects.requireNonNull(file, "file");
    }

    Path absoluteFile() {
        return file.toAbsolutePath().normalize();
    }

    Optional<Path> parentDirectory() {
        return Optional.ofNullable(absoluteFile().getParent());
    }

    boolean existsNoFollow() {
        return Files.exists(file, LinkOption.NOFOLLOW_LINKS);
    }

    byte[] readBoundedBytes() {
        try {
            BasicFileAttributes attrs =
                    Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attrs.isSymbolicLink() || !attrs.isRegularFile()) {
                throw new PreferencesException(
                        "Preferences path is not a regular file", PreferencesException.FailureKind.NON_REGULAR_FILE);
            }
            if (attrs.size() > MAX_PREFERENCES_BYTES) {
                throw new PreferencesException(
                        "Preferences file exceeds maximum size of " + MAX_PREFERENCES_BYTES + " bytes",
                        PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
            }
            byte[] buffer = new byte[MAX_PREFERENCES_BYTES];
            int offset = 0;
            try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                while (offset < buffer.length) {
                    int read = in.read(buffer, offset, buffer.length - offset);
                    if (read < 0) {
                        return Arrays.copyOf(buffer, offset);
                    }
                    offset += read;
                }
                if (in.read() != -1) {
                    throw new PreferencesException(
                            "Preferences file exceeds maximum size of " + MAX_PREFERENCES_BYTES + " bytes",
                            PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
                }
                return buffer;
            }
        } catch (IOException ex) {
            throw new PreferencesException(
                    "Failed to read preferences file: " + file, ex, PreferencesException.FailureKind.IO_ERROR);
        }
    }

    void writeAtomically(byte[] encoded) {
        Objects.requireNonNull(encoded, "encoded");
        Path parent = parentDirectory()
                .orElseThrow(() -> new PreferencesException(
                        "Preferences file has no parent directory: " + file,
                        PreferencesException.FailureKind.IO_ERROR));
        try {
            Files.createDirectories(parent);
        } catch (IOException ex) {
            throw new PreferencesException(
                    "Failed to create preferences directory: " + parent, ex, PreferencesException.FailureKind.IO_ERROR);
        }

        Path tempFile = null;
        try {
            tempFile = Files.createTempFile(parent, "preferences-", ".tmp");
            try (var channel =
                    FileChannel.open(tempFile, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                var buf = ByteBuffer.wrap(encoded);
                while (buf.hasRemaining()) {
                    channel.write(buf);
                }
                channel.force(true);
            }
            try {
                Files.move(tempFile, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException _) {
                Files.move(tempFile, file, StandardCopyOption.REPLACE_EXISTING);
            }
            tempFile = null;
            syncDirectoryBestEffort(parent);
        } catch (IOException ex) {
            throw new PreferencesException(
                    "Failed to write preferences file: " + file, ex, PreferencesException.FailureKind.IO_ERROR);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException _) {
                    // Preserve primary failure.
                }
            }
        }
    }

    static void syncDirectoryBestEffort(Path directory) {
        try (var dirChannel = FileChannel.open(directory, StandardOpenOption.READ)) {
            dirChannel.force(true);
        } catch (IOException _) {
            // Directory fsync is best-effort across host filesystems.
        }
    }
}
