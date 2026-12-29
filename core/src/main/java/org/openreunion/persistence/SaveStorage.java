package org.openreunion.persistence;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;

/** Storage port for atomic native campaign persistence and detached validation. */
public interface SaveStorage {

    /** Outcome of writing a validated {@link CampaignSnapshot} to a {@link SaveSlot}. */
    sealed interface WriteResult permits WriteResult.Written, WriteResult.Failed, WriteResult.Unverified {
        /** The intended save bytes were atomically installed on disk. */
        record Written(String sha256, String durabilityWarning) implements WriteResult {
            public Written {
                Objects.requireNonNull(sha256, "sha256");
                Objects.requireNonNull(durabilityWarning, "durabilityWarning");
            }
        }

        /** Write failed before replacement; the prior slot remains intact. */
        record Failed(String detail) implements WriteResult {
            public Failed {
                Objects.requireNonNull(detail, "detail");
            }
        }

        /** Replacement outcome could not be verified on disk. */
        record Unverified(String detail) implements WriteResult {
            public Unverified {
                Objects.requireNonNull(detail, "detail");
            }
        }
    }

    /** Outcome of reading and detached-validating a {@link SaveSlot}. */
    sealed interface LoadResult permits LoadResult.Loaded, LoadResult.Failed {
        /** The slot decoded and passed all detached integrity and semantic validation checks. */
        record Loaded(SaveKind kind, CampaignSnapshot snapshot, String sha256) implements LoadResult {
            public Loaded {
                Objects.requireNonNull(kind, "kind");
                Objects.requireNonNull(snapshot, "snapshot");
                Objects.requireNonNull(sha256, "sha256");
            }
        }

        /** Reading or detached validation failed; no live session state was modified. */
        record Failed(String detail) implements LoadResult {
            public Failed {
                Objects.requireNonNull(detail, "detail");
            }
        }
    }

    /** Encodes and atomically writes {@code snapshot} to {@code slot}. */
    WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot);

    /** Reads and detached-validates {@code slot} against {@code catalogue}. */
    LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue);

    /**
     * Lists detached metadata summaries for manual slots {@code 1..12} and the rolling slot, or returns an empty list
     * when storage is unavailable or does not support enumeration.
     */
    default List<SaveSlotSummary> listSummaries(DefinitionCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        return List.of();
    }

    /** Discards any cached listing before a new Disk visit or a save/load operation. */
    default void invalidateSummaries() {}

    /** Returns a no-op storage implementation that reports save/load as unconfigured. */
    static SaveStorage unavailable() {
        return new SaveStorage() {
            @Override
            public WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
                return new WriteResult.Failed("Save storage is not configured");
            }

            @Override
            public LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue) {
                return new LoadResult.Failed("Save storage is not configured");
            }
        };
    }
}
