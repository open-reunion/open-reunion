package org.openreunion.desktop.cutscene;

import java.util.Objects;

/** Synchronisation condition governing when a timeline event executes or reveals. */
public sealed interface CueTrigger permits CueTrigger.Immediate, CueTrigger.AtMusicCue {
    /** Singleton trigger executing immediately without waiting for a musical cue. */
    Immediate IMMEDIATE = new Immediate();

    /** Creates a trigger anchored at the given 1-based {@code (order, row)} musical cue. */
    static CueTrigger at(int order, int row) {
        return new AtMusicCue(new MusicCue(order, row));
    }

    /** Executes immediately without waiting on music playback position. */
    record Immediate() implements CueTrigger {}

    /** Waits until playback reaches or passes {@code cue}, or until the active track ends. */
    record AtMusicCue(MusicCue cue) implements CueTrigger {
        public AtMusicCue {
            Objects.requireNonNull(cue, "cue");
        }
    }
}
