package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtomicSaveFileTest {
    @TempDir
    Path directory;

    @Test
    @DisplayName("Atomic replacement updates the slot and bounded read rejects oversize and symlink targets")
    void replacesAndReads() throws IOException {
        Path slot = directory.resolve("slot.json");
        Files.writeString(slot, "original");
        assertThat(AtomicSaveFile.replace(slot, bytes("replacement"))).isInstanceOf(AtomicSaveFile.Written.class);
        assertThat(AtomicSaveFile.read(slot, 11)).isEqualTo(bytes("replacement"));
        assertThatThrownBy(() -> AtomicSaveFile.read(slot, 10)).isInstanceOf(IOException.class);
        var link = Files.createSymbolicLink(directory.resolve("link.json"), slot);
        assertThatThrownBy(() -> AtomicSaveFile.read(link, 11)).isInstanceOf(IOException.class);
    }

    @Test
    @DisplayName("Replacement and reads target the same slot when a parent path crosses a symbolic link")
    void replacesTheSamePathThatReadsResolve() throws IOException {
        Path elsewhere = Files.createDirectory(directory.resolve("elsewhere"));
        Path nested = Files.createDirectory(elsewhere.resolve("nested"));
        Files.createSymbolicLink(directory.resolve("link"), nested);
        Path slot = directory.resolve("link").resolve("..").resolve("slot.json");
        Path localSlot = Files.writeString(directory.resolve("slot.json"), "local");
        Path actualSlot = Files.writeString(elsewhere.resolve("slot.json"), "elsewhere");

        if (directory.getFileSystem().supportedFileAttributeViews().contains("unix")) {
            assertThat(Files.isSameFile(slot, actualSlot)).isTrue();
        }
        boolean resolvesAcrossLink = Files.isSameFile(slot, actualSlot);
        Path expectedTarget = resolvesAcrossLink ? actualSlot : localSlot;
        Path untouchedTarget = resolvesAcrossLink ? localSlot : actualSlot;
        String initialExpected = resolvesAcrossLink ? "elsewhere" : "local";
        String initialUntouched = resolvesAcrossLink ? "local" : "elsewhere";

        assertThat(AtomicSaveFile.read(slot, 16)).isEqualTo(bytes(initialExpected));
        assertThat(AtomicSaveFile.replace(slot, bytes("new"))).isInstanceOf(AtomicSaveFile.Written.class);
        assertThat(AtomicSaveFile.read(slot, 16)).isEqualTo(bytes("new"));
        assertThat(Files.readString(expectedTarget)).isEqualTo("new");
        assertThat(Files.readString(untouchedTarget)).isEqualTo(initialUntouched);
    }

    @Test
    @DisplayName("Unsupported atomic replacement preserves the earlier slot, skips directory sync and removes the temp")
    void leavesOldSlotOnUnsupportedReplacement() throws IOException {
        Path slot = directory.resolve("slot.json");
        Files.writeString(slot, "original");
        var result = AtomicSaveFile.replace(
                slot,
                bytes("replacement"),
                (temporary, _) -> {
                    assertThat(temporary.getParent()).isEqualTo(directory);
                    assertThat(Files.readAllBytes(temporary)).isEqualTo(bytes("replacement"));
                    throw new AtomicMoveNotSupportedException("", "", "atomic replacement unavailable");
                },
                _ -> {
                    throw new AssertionError("Directory sync must follow a replacement");
                });
        assertThat(result).isInstanceOf(AtomicSaveFile.Failed.class);
        assertThat(Files.readString(slot)).isEqualTo("original");
        try (var entries = Files.list(directory)) {
            assertThat(entries.toList()).containsExactly(slot);
        }
    }

    @Test
    @DisplayName("A directory sync failure leaves the new file written and reports the original warning")
    void reportsActualWriteAfterDirectorySyncFailure() throws IOException {
        Path slot = directory.resolve("slot.json");
        Files.writeString(slot, "original");
        var syncFailure = new IOException("Injected directory sync failure");
        var result = AtomicSaveFile.replace(slot, bytes("replacement"), AtomicSaveFileTest::move, _ -> {
            throw syncFailure;
        });
        assertThat(result)
                .isInstanceOfSatisfying(
                        AtomicSaveFile.Written.class,
                        written -> assertThat(written.warning()).containsSame(syncFailure));
        assertThat(Files.readString(slot)).isEqualTo("replacement");
    }

    @Test
    @DisplayName("Indeterminate replacement is checked against the intended bytes and never retried")
    void inspectsDestinationAfterAmbiguousFailure() throws IOException {
        Path oldSlot = directory.resolve("old.json");
        Files.writeString(oldSlot, "original");
        var ambiguous = new IOException("Injected uncertain replacement");
        var attempts = new int[1];
        var unverified = AtomicSaveFile.replace(
                oldSlot,
                bytes("replacement"),
                (_, _) -> {
                    attempts[0]++;
                    throw ambiguous;
                },
                _ -> {
                    throw new AssertionError("Cannot sync before a confirmed replacement");
                });
        assertThat(unverified)
                .isInstanceOfSatisfying(
                        AtomicSaveFile.Unverified.class,
                        rejected -> assertThat(rejected.cause()).isSameAs(ambiguous));
        assertThat(Files.readString(oldSlot)).isEqualTo("original");
        assertThat(attempts[0]).isEqualTo(1);

        Path installedSlot = directory.resolve("installed.json");
        var installed = AtomicSaveFile.replace(
                installedSlot,
                bytes("replacement"),
                (temporary, destination) -> {
                    move(temporary, destination);
                    throw ambiguous;
                },
                _ -> {});
        assertThat(installed)
                .isInstanceOfSatisfying(
                        AtomicSaveFile.Written.class,
                        written -> assertThat(written.warning()).containsSame(ambiguous));
        assertThat(Files.readString(installedSlot)).isEqualTo("replacement");
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("Default atomic replacement settles with an empty durability warning on supported filesystems")
    void defaultReplacementProducesNoDurabilityWarning() throws IOException {
        Path slot = directory.resolve("clean-slot.json");
        var result = AtomicSaveFile.replace(slot, bytes("payload"));
        assertThat(result)
                .isInstanceOfSatisfying(
                        AtomicSaveFile.Written.class,
                        written -> assertThat(written.warning()).isEmpty());
        assertThat(AtomicSaveFile.read(slot, 16)).isEqualTo(bytes("payload"));
    }

    @Test
    @DisplayName("An unexpected replacement failure propagates after removing the temporary snapshot")
    void cleansUpOnUnexpectedReplacementFailure() throws IOException {
        Path slot = directory.resolve("slot.json");
        Files.writeString(slot, "original");
        var failure = new IllegalStateException("Injected internal replacement failure");
        assertThatThrownBy(() -> AtomicSaveFile.replace(
                        slot,
                        bytes("replacement"),
                        (_, _) -> {
                            throw failure;
                        },
                        _ -> {}))
                .isSameAs(failure);
        assertThat(Files.readString(slot)).isEqualTo("original");
        try (var entries = Files.list(directory)) {
            assertThat(entries.toList()).containsExactly(slot);
        }
    }

    private static void move(Path temporary, Path destination) throws IOException {
        Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
