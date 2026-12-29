package org.openreunion.testing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;

/**
 * In-memory snapshot-based {@link SaveStorage} for pure {@code :core} tests that do not depend on {@code :io} codec
 * serialisation.
 *
 * <p>For tests exercising full {@code NativeSaveCodec} JSON/SHA-256 round-trips, use
 * {@code org.openreunion.testing.bundled.InMemorySaveStorage} from {@code :io:testFixtures}.
 */
public final class SnapshotSaveStorage implements SaveStorage {
    private record Stored(SaveKind kind, CampaignSnapshot snapshot, String sha256) {}

    private final Map<SaveSlot, Stored> slots = new HashMap<>();
    private final Map<SaveSlot, Integer> writeCounts = new HashMap<>();
    private long sequence;
    private int invalidationCount;

    @Override
    public synchronized WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(snapshot, "snapshot");
        String sha = String.format("%064x", ++sequence);
        slots.put(slot, new Stored(kind, snapshot, sha));
        writeCounts.merge(slot, 1, Integer::sum);
        return new WriteResult.Written(sha, "");
    }

    @Override
    public synchronized LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(catalogue, "catalogue");
        Stored stored = slots.get(slot);
        if (stored == null) {
            return new LoadResult.Failed("Unable to read save slot: empty slot " + slot);
        }
        return new LoadResult.Loaded(stored.kind(), stored.snapshot(), stored.sha256());
    }

    @Override
    public synchronized List<SaveSlotSummary> listSummaries(DefinitionCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        var summaries = new ArrayList<SaveSlotSummary>(SaveSlot.ManualSlot.MAX_SLOT + 1);
        for (int i = SaveSlot.ManualSlot.MIN_SLOT; i <= SaveSlot.ManualSlot.MAX_SLOT; i++) {
            summaries.add(summarise(new SaveSlot.ManualSlot(i)));
        }
        summaries.add(summarise(new SaveSlot.RollingSlot()));
        return List.copyOf(summaries);
    }

    @Override
    public synchronized void invalidateSummaries() {
        invalidationCount++;
    }

    /** Returns the snapshot stored in {@code slot}, if present. */
    public synchronized Optional<CampaignSnapshot> snapshotOf(SaveSlot slot) {
        Objects.requireNonNull(slot, "slot");
        Stored stored = slots.get(slot);
        return stored == null ? Optional.empty() : Optional.of(stored.snapshot());
    }

    /** Returns the {@link SaveKind} stored in {@code slot}, if present. */
    public synchronized Optional<SaveKind> kindOf(SaveSlot slot) {
        Objects.requireNonNull(slot, "slot");
        Stored stored = slots.get(slot);
        return stored == null ? Optional.empty() : Optional.of(stored.kind());
    }

    /** Returns whether {@code slot} currently holds a saved snapshot. */
    public synchronized boolean hasSlot(SaveSlot slot) {
        Objects.requireNonNull(slot, "slot");
        return slots.containsKey(slot);
    }

    /** Returns the number of successful writes recorded for {@code slot}. */
    public synchronized int writeCount(SaveSlot slot) {
        Objects.requireNonNull(slot, "slot");
        return writeCounts.getOrDefault(slot, 0);
    }

    /** Returns the total number of {@link #invalidateSummaries()} calls observed. */
    public synchronized int invalidations() {
        return invalidationCount;
    }

    /** Removes {@code slot} if present. */
    public synchronized void remove(SaveSlot slot) {
        Objects.requireNonNull(slot, "slot");
        slots.remove(slot);
    }

    /** Creates an isolated copy containing the same stored immutable snapshots. */
    public synchronized SnapshotSaveStorage copy() {
        var copy = new SnapshotSaveStorage();
        copy.slots.putAll(this.slots);
        copy.writeCounts.putAll(this.writeCounts);
        copy.sequence = this.sequence;
        copy.invalidationCount = this.invalidationCount;
        return copy;
    }

    private SaveSlotSummary summarise(SaveSlot slot) {
        Stored stored = slots.get(slot);
        if (stored == null) {
            return new SaveSlotSummary.Empty(slot);
        }
        CampaignSnapshot s = stored.snapshot();
        return new SaveSlotSummary.Occupied(
                slot, stored.kind(), s.heroId(), s.date(), s.credits(), s.capturedRevision(), s.activeScreen());
    }
}
