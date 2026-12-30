package org.openreunion.preferences;

import java.util.Objects;

/** Audio mixer preferences and persisted campaign soundtrack selection stored outside campaign saves. */
public record AudioPreferences(
        int musicVolume,
        int effectsVolume,
        boolean muted,
        int musicTrack,
        MusicFormat musicFormat,
        boolean musicDspEnabled) {
    public static final int TRACK_STOPPED = 0;
    public static final int TRACK_ONE = 1;
    public static final int TRACK_TWO = 2;
    public static final int DEFAULT_MUSIC_TRACK = TRACK_ONE;
    public static final MusicFormat DEFAULT_MUSIC_FORMAT = MusicFormat.MOD;
    public static final boolean DEFAULT_MUSIC_DSP_ENABLED = true;
    public static final AudioPreferences DEFAULTS =
            new AudioPreferences(80, 80, false, DEFAULT_MUSIC_TRACK, DEFAULT_MUSIC_FORMAT, DEFAULT_MUSIC_DSP_ENABLED);

    public AudioPreferences {
        if (musicVolume < 0 || musicVolume > 100) {
            throw new IllegalArgumentException("musicVolume must be in 0..100: " + musicVolume);
        }
        if (effectsVolume < 0 || effectsVolume > 100) {
            throw new IllegalArgumentException("effectsVolume must be in 0..100: " + effectsVolume);
        }
        if (musicTrack < TRACK_STOPPED || musicTrack > TRACK_TWO) {
            throw new IllegalArgumentException("musicTrack must be in 0..2: " + musicTrack);
        }
        Objects.requireNonNull(musicFormat, "musicFormat");
    }

    /** Returns a mutable builder initialised to {@link #DEFAULTS}. */
    public static Builder builder() {
        return new Builder();
    }

    /** Returns a mutable builder pre-populated with this instance's values. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /** Validated builder for {@link AudioPreferences}. */
    public static final class Builder {
        private int musicVolume = DEFAULTS.musicVolume;
        private int effectsVolume = DEFAULTS.effectsVolume;
        private boolean muted = DEFAULTS.muted;
        private int musicTrack = DEFAULT_MUSIC_TRACK;
        private MusicFormat musicFormat = DEFAULT_MUSIC_FORMAT;
        private boolean musicDspEnabled = DEFAULT_MUSIC_DSP_ENABLED;

        private Builder() {}

        private Builder(AudioPreferences src) {
            this.musicVolume = src.musicVolume;
            this.effectsVolume = src.effectsVolume;
            this.muted = src.muted;
            this.musicTrack = src.musicTrack;
            this.musicFormat = src.musicFormat;
            this.musicDspEnabled = src.musicDspEnabled;
        }

        public Builder musicVolume(int value) {
            this.musicVolume = value;
            return this;
        }

        public Builder effectsVolume(int value) {
            this.effectsVolume = value;
            return this;
        }

        public Builder muted(boolean value) {
            this.muted = value;
            return this;
        }

        public Builder musicTrack(int value) {
            this.musicTrack = value;
            return this;
        }

        public Builder musicFormat(MusicFormat value) {
            this.musicFormat = Objects.requireNonNull(value, "musicFormat");
            return this;
        }

        public Builder musicDspEnabled(boolean value) {
            this.musicDspEnabled = value;
            return this;
        }

        /** Validates invariants and constructs the immutable {@link AudioPreferences}. */
        public AudioPreferences build() {
            return new AudioPreferences(musicVolume, effectsVolume, muted, musicTrack, musicFormat, musicDspEnabled);
        }
    }

    /** Returns a copy with updated {@link #musicVolume()} ({@code 0..100}). */
    public AudioPreferences withMusicVolume(int updatedMusicVolume) {
        return new AudioPreferences(updatedMusicVolume, effectsVolume, muted, musicTrack, musicFormat, musicDspEnabled);
    }

    /** Returns a copy with updated {@link #effectsVolume()} ({@code 0..100}). */
    public AudioPreferences withEffectsVolume(int updatedEffectsVolume) {
        return new AudioPreferences(musicVolume, updatedEffectsVolume, muted, musicTrack, musicFormat, musicDspEnabled);
    }

    /** Returns a copy with updated {@link #muted()} state. */
    public AudioPreferences withMuted(boolean updatedMuted) {
        return new AudioPreferences(musicVolume, effectsVolume, updatedMuted, musicTrack, musicFormat, musicDspEnabled);
    }

    /** Returns a copy with updated campaign {@link #musicTrack} ({@code 0 = stopped, 1..2 = track}). */
    public AudioPreferences withMusicTrack(int musicTrack) {
        return new AudioPreferences(musicVolume, effectsVolume, muted, musicTrack, musicFormat, musicDspEnabled);
    }

    /** Returns a copy with updated {@link #musicFormat} ({@link MusicFormat#MOD} or {@link MusicFormat#FM}). */
    public AudioPreferences withMusicFormat(MusicFormat musicFormat) {
        return new AudioPreferences(musicVolume, effectsVolume, muted, musicTrack, musicFormat, musicDspEnabled);
    }

    /** Returns a copy with updated {@link #musicDspEnabled} flag. */
    public AudioPreferences withMusicDspEnabled(boolean musicDspEnabled) {
        return new AudioPreferences(musicVolume, effectsVolume, muted, musicTrack, musicFormat, musicDspEnabled);
    }
}
