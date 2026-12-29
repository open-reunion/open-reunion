package org.openreunion.io.save;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;

/**
 * Atomic filesystem-backed {@link SaveStorage} storing manual slots {@code slot-01.json..slot-12.json} and rolling
 * {@code autosave.json}.
 */
public final class FileSaveStorage implements SaveStorage {
    @FunctionalInterface
    interface Replacer {
        AtomicSaveFile.Replacement replace(Path slot, byte[] encoded);
    }

    private final Path saveDirectory;
    private final Replacer replacer;
    private final Map<SaveSlot, CachedSummary> cache = new HashMap<>();

    private record Metadata(Object fileKey, long size, FileTime modified, FileTime changed) {}

    private record CachedSummary(DefinitionCatalogue catalogue, Metadata metadata, SaveSlotSummary summary) {}

    @Override
    public synchronized void invalidateSummaries() {
        cache.clear();
    }

    public FileSaveStorage(Path saveDirectory) {
        this(saveDirectory, AtomicSaveFile::replace);
    }

    FileSaveStorage(Path saveDirectory, Replacer replacer) {
        this.saveDirectory = Objects.requireNonNull(saveDirectory, "saveDirectory")
                .toAbsolutePath()
                .normalize();
        this.replacer = Objects.requireNonNull(replacer, "replacer");
    }

    @Override
    public synchronized WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(snapshot, "snapshot");

        byte[] encoded;
        try {
            encoded = NativeSaveCodec.encode(kind, snapshot);
        } catch (StrictJsonException ex) {
            return new WriteResult.Failed("Failed to encode native save: " + ex.getMessage());
        }

        String sha256 = NativeSaveEnvelope.read(encoded, JsonBudget.NATIVE_SAVE).sha256();
        try {
            Files.createDirectories(saveDirectory);
        } catch (IOException | SecurityException ex) {
            return new WriteResult.Failed(
                    "Unable to prepare save directory: " + ex.getClass().getSimpleName());
        }

        Path target = slotPath(slot);
        cache.remove(slot);
        AtomicSaveFile.Replacement replacement = replacer.replace(target, encoded);
        return switch (replacement) {
            case AtomicSaveFile.Written(var warning) ->
                new WriteResult.Written(
                        sha256,
                        warning.map(w -> "Durability warning: " + w.getClass().getSimpleName())
                                .orElse(""));
            case AtomicSaveFile.Failed(Throwable cause) ->
                new WriteResult.Failed("Save write failed: " + cause.getClass().getSimpleName());
            case AtomicSaveFile.Unverified(Throwable cause) ->
                new WriteResult.Unverified("Save replacement outcome unverified: "
                        + cause.getClass().getSimpleName());
        };
    }

    @Override
    public LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(catalogue, "catalogue");

        Path target = slotPath(slot);
        byte[] bytes;
        try {
            bytes = AtomicSaveFile.read(target, JsonBudget.NATIVE_SAVE.maxBytes());
        } catch (IOException | SecurityException ex) {
            return new LoadResult.Failed(
                    "Unable to read save slot: " + ex.getClass().getSimpleName());
        }

        try {
            NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(bytes, catalogue);
            return new LoadResult.Loaded(decoded.kind(), decoded.snapshot(), decoded.sha256());
        } catch (StrictJsonException | IllegalArgumentException ex) {
            return new LoadResult.Failed("Invalid native save: " + ex.getMessage());
        }
    }

    @Override
    public synchronized List<SaveSlotSummary> listSummaries(DefinitionCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        var summaries = new ArrayList<SaveSlotSummary>(SaveSlot.ManualSlot.MAX_SLOT + 1);
        for (int slotIndex = SaveSlot.ManualSlot.MIN_SLOT; slotIndex <= SaveSlot.ManualSlot.MAX_SLOT; slotIndex++) {
            summaries.add(summariseSlot(new SaveSlot.ManualSlot(slotIndex), catalogue));
        }
        summaries.add(summariseSlot(new SaveSlot.RollingSlot(), catalogue));
        return List.copyOf(summaries);
    }

    private SaveSlotSummary summariseSlot(SaveSlot slot, DefinitionCatalogue catalogue) {
        Path target = slotPath(slot);
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            cache.remove(slot);
            return new SaveSlotSummary.Empty(slot);
        }
        var previous = cache.get(slot);
        Metadata current = metadata(target);
        if (current != null
                && previous != null
                && previous.catalogue() == catalogue
                && previous.metadata().equals(current)) {
            return previous.summary();
        }
        cache.remove(slot);

        SaveSlotSummary summary = switch (read(slot, catalogue)) {
            case LoadResult.Loaded(SaveKind kind, CampaignSnapshot snapshot, String _) ->
                new SaveSlotSummary.Occupied(
                        slot,
                        kind,
                        snapshot.heroId(),
                        snapshot.date(),
                        snapshot.credits(),
                        snapshot.capturedRevision(),
                        snapshot.activeScreen());
            case LoadResult.Failed(String detail) -> new SaveSlotSummary.Corrupt(slot, detail);
        };
        // Never publish a decode under metadata that changed while the file was open.
        if (current != null && current.equals(metadata(target))) {
            cache.put(slot, new CachedSummary(catalogue, current, summary));
        }
        return summary;
    }

    private static Metadata metadata(Path path) {
        try {
            var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile() || attributes.fileKey() == null) {
                return null;
            }
            // Unix change time also catches in-place writes that restore the old modification time.
            FileTime modified = attributes.lastModifiedTime();
            FileTime changed =
                    path.getFileSystem().supportedFileAttributeViews().contains("unix")
                            ? (FileTime) Files.getAttribute(path, "unix:ctime", LinkOption.NOFOLLOW_LINKS)
                            : modified;
            return new Metadata(attributes.fileKey(), attributes.size(), modified, changed);
        } catch (IOException | SecurityException | UnsupportedOperationException _) {
            // Fall back to the normal existence and detached read checks.
            return null;
        }
    }

    private Path slotPath(SaveSlot slot) {
        return switch (slot) {
            case SaveSlot.ManualSlot(int slotIndex) ->
                saveDirectory.resolve(String.format(Locale.ROOT, "slot-%02d.json", slotIndex));
            case SaveSlot.RollingSlot() -> saveDirectory.resolve("autosave.json");
        };
    }
}
