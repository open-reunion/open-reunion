package org.openreunion.io.save;

import java.io.IOException;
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
import java.util.UUID;

/** Bounded reads and atomic replacement for encoded campaign snapshots. */
public final class AtomicSaveFile {
    private AtomicSaveFile() {}

    /** Reads a regular slot within the caller's schema budget. The slot link is never followed. */
    public static byte[] read(Path slot, int maximumBytes) throws IOException {
        if (maximumBytes < 0 || maximumBytes == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid save byte budget");
        }
        var attributes = Files.readAttributes(slot, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile()) {
            throw new IOException("Save slot is not a regular file");
        }
        if (attributes.size() > maximumBytes) {
            throw new IOException("Save slot exceeds the byte budget");
        }
        try (var stream = Files.newInputStream(slot, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = stream.readNBytes(maximumBytes + 1);
            if (bytes.length > maximumBytes) {
                throw new IOException("Save slot grew beyond the byte budget");
            }
            return bytes;
        }
    }

    /** Result of one replacement attempt. */
    public sealed interface Replacement permits Written, Failed, Unverified {}

    /** The intended slot bytes are present. A warning records uncertainty about the write or its durability. */
    public record Written(Optional<Throwable> warning) implements Replacement {
        public Written {
            Objects.requireNonNull(warning, "warning");
        }
    }

    /** Failure before replacement or a refusal to perform an atomic move. */
    public record Failed(Throwable cause) implements Replacement {
        public Failed {
            Objects.requireNonNull(cause, "cause");
        }
    }

    /** A move failed and the slot could not be certified against the intended bytes. */
    public record Unverified(Throwable cause) implements Replacement {
        public Unverified {
            Objects.requireNonNull(cause, "cause");
        }
    }

    /** Fsyncs the exclusive temp file, atomically replaces the slot, then fsyncs the directory. */
    public static Replacement replace(Path slot, byte[] encoded) {
        return replace(slot, encoded, AtomicSaveFile::atomicMove, AtomicSaveFile::syncDirectory);
    }

    static Replacement replace(Path slot, byte[] encoded, Move move, DirectorySync sync) {
        // Preserve filesystem resolution of ".." after a symbolic link in a parent component.
        Path destination = slot.toAbsolutePath();
        Path parent = destination.getParent();
        if (parent == null) {
            throw new IllegalArgumentException("Save slot requires a parent directory");
        }
        byte[] snapshot = encoded.clone();
        Path temporary = parent.resolve(".save-" + UUID.randomUUID() + ".tmp");
        boolean created = false;
        Replacement result;
        try {
            try (var channel = FileChannel.open(
                    temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                created = true;
                var buffer = ByteBuffer.wrap(snapshot);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            result = install(temporary, destination, snapshot, move, sync);
        } catch (IOException | SecurityException failure) {
            result = new Failed(failure);
        } catch (RuntimeException | Error failure) {
            if (created) {
                removeTemporary(temporary, new Failed(failure));
            }
            throw failure;
        }
        if (created) {
            result = removeTemporary(temporary, result);
        }
        return result;
    }

    private static Replacement install(
            Path temporary, Path destination, byte[] snapshot, Move move, DirectorySync sync) {
        Throwable warning = null;
        try {
            move.replace(temporary, destination);
        } catch (AtomicMoveNotSupportedException failure) {
            return new Failed(failure);
        } catch (IOException | SecurityException uncertain) {
            try {
                if (!Arrays.equals(read(destination, snapshot.length), snapshot)) {
                    return new Unverified(uncertain);
                }
            } catch (IOException | SecurityException inspection) {
                uncertain.addSuppressed(inspection);
                return new Unverified(uncertain);
            }
            warning = uncertain;
        }
        try {
            sync.directory(destination.getParent());
        } catch (IOException | UnsupportedOperationException | SecurityException failure) {
            if (warning == null) {
                warning = failure;
            } else {
                warning.addSuppressed(failure);
            }
        }
        return new Written(Optional.ofNullable(warning));
    }

    private static Replacement removeTemporary(Path temporary, Replacement result) {
        try {
            Files.deleteIfExists(temporary);
            return result;
        } catch (IOException | SecurityException cleanup) {
            switch (result) {
                case Failed(var cause) -> cause.addSuppressed(cleanup);
                case Unverified(var cause) -> cause.addSuppressed(cleanup);
                case Written(var warning) -> {
                    if (warning.isEmpty()) {
                        return new Written(Optional.of(cleanup));
                    }
                    warning.orElseThrow().addSuppressed(cleanup);
                }
            }
            return result;
        }
    }

    private static void atomicMove(Path temporary, Path destination) throws IOException {
        Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void syncDirectory(Path parent) throws IOException {
        if (!parent.getFileSystem().supportedFileAttributeViews().contains("unix")) {
            return;
        }
        try (var channel = FileChannel.open(parent, StandardOpenOption.READ)) {
            channel.force(true);
        }
    }

    @FunctionalInterface
    interface Move {
        void replace(Path temporary, Path destination) throws IOException;
    }

    @FunctionalInterface
    interface DirectorySync {
        void directory(Path path) throws IOException;
    }
}
