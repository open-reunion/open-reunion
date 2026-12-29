package org.openreunion.desktop.cutscene;

import java.util.List;
import java.util.Objects;
import org.openreunion.media.asset.ModuleMusicAsset;

/**
 * Named chapter of an opening cutscene timeline with its entry video mode, music track, and ordered events.
 *
 * <p>Event lists are defensively copied so chapters remain immutable after construction.
 */
public record CutsceneChapter(
        String id, VideoMode initialMode, ModuleMusicAsset musicTrack, List<TimelineEvent> events) {
    /** Validates chapter metadata and copies {@code events} immutably. */
    public CutsceneChapter {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Chapter id must not be blank");
        }
        Objects.requireNonNull(initialMode, "initialMode");
        Objects.requireNonNull(musicTrack, "musicTrack");
        Objects.requireNonNull(events, "events");
        events = List.copyOf(events);
    }
}
