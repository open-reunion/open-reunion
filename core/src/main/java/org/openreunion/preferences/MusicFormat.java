package org.openreunion.preferences;

import java.util.Objects;

/** Preferred music synthesis format persisted in external audio preferences. */
public enum MusicFormat {
    /** Original 4-channel ProTracker modules ({@code ANIM/*.SPD}). */
    MOD("mod"),
    /** Original 9-channel AdLib OPL2 FM tunes ({@code GRWAR/*.PIC}). */
    FM("fm");

    private final String stableId;

    MusicFormat(String stableId) {
        this.stableId = stableId;
    }

    /** Returns the canonical serialised preference identifier ({@code "mod"} or {@code "fm"}). */
    public String stableId() {
        return stableId;
    }

    /** Resolves a {@link MusicFormat} from its exact canonical identifier. */
    public static MusicFormat fromStableId(String stableId) {
        Objects.requireNonNull(stableId, "stableId");
        for (MusicFormat candidate : values()) {
            if (candidate.stableId.equals(stableId)) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("Unsupported musicFormat: '" + stableId + "'");
    }
}
