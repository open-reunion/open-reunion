package org.openreunion.desktop.cutscene;

import org.openreunion.media.asset.ModuleMusicAsset;

/**
 * Host audio port decoupling opening-cutscene playback from the desktop audio backend.
 *
 * <p>Implementations drive non-looping cutscene music tracks keyed by chapter ID (allowing alternate soundtrack
 * adapters to route external music packs and synthesise ProTracker cue progress via a shadow clock or cue map without
 * changing {@link OpeningTimeline}), advance silent fallback clocks when no audio device is attached, apply linear skip
 * fadeout gain without changing user volume settings, and report 1-based cue progress.
 */
public interface CutsceneAudioPort {
    /** Snapshot of the active track's 1-based ProTracker cue position and completion state. */
    record MusicCuePosition(int order, int row, boolean ended) {}

    /**
     * Starts playback of the non-looping music track for {@code chapterId} (for example {@code "CREDITS"} or
     * {@code "INTRO1"}), with {@code track} identifying the classic module asset.
     */
    void playTrack(String chapterId, ModuleMusicAsset track);

    /** Stops any active cutscene music track and resets linear fade gain to full volume. */
    void stopTrack();

    /** Advances any silent/headless cue clock by {@code deltaSeconds}. */
    void advanceClock(double deltaSeconds);

    /** Applies linear fade gain in {@code [0.0f, 1.0f]} for cutscene skip transitions. */
    void setFadeGain(float gain);

    /** Returns the current 1-based cue position and completion state for the active track. */
    MusicCuePosition musicPosition();
}
