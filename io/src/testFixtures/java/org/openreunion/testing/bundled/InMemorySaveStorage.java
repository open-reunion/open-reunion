package org.openreunion.testing.bundled;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.io.save.NativeSaveCodec;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;

/**
 * Thread-safe in-memory {@link SaveStorage} that executes the full {@link NativeSaveCodec} encode, envelope SHA-256
 * integrity, decode, and slot-summary contract without filesystem writes.
 *
 * <p>Stored byte arrays are defensively cloned on write, inspection, and copy so callers cannot observe or mutate
 * internal slot state.
 */
public final class InMemorySaveStorage implements SaveStorage {
    private record StoredSlot(byte[] encoded, long generation) {}

    private record CachedSummary(DefinitionCatalogue catalogue, long generation, SaveSlotSummary summary) {}

    private final Map<SaveSlot, StoredSlot> slots = new HashMap<>();
    private final Map<SaveSlot, CachedSummary> cache = new HashMap<>();
    private long nextGeneration;

    @Override
    public synchronized WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(snapshot, "snapshot");

        byte[] encoded;
        String sha256;
        try {
            encoded = NativeSaveCodec.encode(kind, snapshot);
            sha256 = StrictJson.parseObject(encoded, JsonBudget.NATIVE_SAVE, NullPolicy.ALLOW_FIELD_NULLS)
                    .requireString("sha256");
        } catch (StrictJsonException ex) {
            return new WriteResult.Failed("Failed to encode native save: " + ex.getMessage());
        }

        byte[] snapshotCopy = encoded.clone();
        slots.put(slot, new StoredSlot(snapshotCopy, ++nextGeneration));
        cache.remove(slot);
        return new WriteResult.Written(sha256, "");
    }

    @Override
    public LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(catalogue, "catalogue");

        StoredSlot stored;
        synchronized (this) {
            stored = slots.get(slot);
        }
        if (stored == null) {
            return new LoadResult.Failed("Unable to read save slot: empty slot " + slot);
        }
        return decodeStored(stored, catalogue);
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

    @Override
    public synchronized void invalidateSummaries() {
        cache.clear();
    }

    /** Returns a defensive copy of the raw encoded bytes stored for {@code slot}, if present. */
    public synchronized Optional<byte[]> rawBytes(SaveSlot slot) {
        Objects.requireNonNull(slot, "slot");
        StoredSlot stored = slots.get(slot);
        if (stored == null) {
            return Optional.empty();
        }
        return Optional.of(stored.encoded().clone());
    }

    /** Returns the UTF-8 JSON text stored for {@code slot}, if present. */
    public Optional<String> rawJson(SaveSlot slot) {
        return rawBytes(slot).map(bytes -> new String(bytes, StandardCharsets.UTF_8));
    }

    /** Returns whether {@code slot} currently holds any stored payload bytes (valid or corrupt). */
    public synchronized boolean hasSlot(SaveSlot slot) {
        Objects.requireNonNull(slot, "slot");
        return slots.containsKey(slot);
    }

    /** Replaces {@code slot} directly with a defensive copy of raw bytes and invalidates its cached summary. */
    public synchronized void putRawBytes(SaveSlot slot, byte[] bytes) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(bytes, "bytes");
        slots.put(slot, new StoredSlot(bytes.clone(), ++nextGeneration));
        cache.remove(slot);
    }

    /** Replaces {@code slot} directly with UTF-8 encoded JSON text and invalidates its cached summary. */
    public void putRawJson(SaveSlot slot, String json) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(json, "json");
        putRawBytes(slot, json.getBytes(StandardCharsets.UTF_8));
    }

    /** Removes {@code slot} and clears any cached summary for it. */
    public synchronized void remove(SaveSlot slot) {
        Objects.requireNonNull(slot, "slot");
        slots.remove(slot);
        cache.remove(slot);
    }

    /** Creates an isolated copy containing cloned byte payloads for every populated slot. */
    public synchronized InMemorySaveStorage copy() {
        var copy = new InMemorySaveStorage();
        long generation = 0L;
        for (Map.Entry<SaveSlot, StoredSlot> entry : slots.entrySet()) {
            copy.slots.put(
                    entry.getKey(), new StoredSlot(entry.getValue().encoded().clone(), ++generation));
        }
        copy.nextGeneration = generation;
        return copy;
    }

    private SaveSlotSummary summariseSlot(SaveSlot slot, DefinitionCatalogue catalogue) {
        StoredSlot stored = slots.get(slot);
        if (stored == null) {
            cache.remove(slot);
            return new SaveSlotSummary.Empty(slot);
        }
        CachedSummary previous = cache.get(slot);
        if (previous != null && previous.catalogue() == catalogue && previous.generation() == stored.generation()) {
            return previous.summary();
        }
        cache.remove(slot);

        SaveSlotSummary summary = switch (decodeStored(stored, catalogue)) {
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
        cache.put(slot, new CachedSummary(catalogue, stored.generation(), summary));
        return summary;
    }

    private static LoadResult decodeStored(StoredSlot stored, DefinitionCatalogue catalogue) {
        if (stored.encoded().length > JsonBudget.NATIVE_SAVE.maxBytes()) {
            return new LoadResult.Failed("Unable to read save slot: IOException");
        }
        try {
            NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(stored.encoded(), catalogue);
            return new LoadResult.Loaded(decoded.kind(), decoded.snapshot(), decoded.sha256());
        } catch (StrictJsonException | IllegalArgumentException ex) {
            return new LoadResult.Failed("Invalid native save: " + ex.getMessage());
        }
    }
}
