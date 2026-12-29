package org.openreunion.persistence;

import java.util.Objects;
import org.openreunion.time.GameDate;

/**
 * Detached read-only metadata summary of one persisted save slot ({@code 1..12} or rolling autosave) without mutating
 * any active session state.
 */
public sealed interface SaveSlotSummary
        permits SaveSlotSummary.Occupied, SaveSlotSummary.Empty, SaveSlotSummary.Corrupt {

    /** Returns the target save slot described by this summary. */
    SaveSlot slot();

    /** Slot holds a valid, detached-verified campaign snapshot. */
    record Occupied(
            SaveSlot slot,
            SaveKind kind,
            String heroId,
            GameDate date,
            long credits,
            long capturedRevision,
            String activeScreen)
            implements SaveSlotSummary {
        public Occupied {
            Objects.requireNonNull(slot, "slot");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(heroId, "heroId");
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(activeScreen, "activeScreen");
        }
    }

    /** Slot has no backing file on disk yet. */
    record Empty(SaveSlot slot) implements SaveSlotSummary {
        public Empty {
            Objects.requireNonNull(slot, "slot");
        }
    }

    /** Slot exists (or is an invalid entry) and failed detached decoding or verification. */
    record Corrupt(SaveSlot slot, String detail) implements SaveSlotSummary {
        public Corrupt {
            Objects.requireNonNull(slot, "slot");
            Objects.requireNonNull(detail, "detail");
        }
    }
}
