package org.openreunion.media.asset;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/** Validated handle for a space combat sound effect ({@code SOUND2/WARSND1.SMP..WARSND45.SMP}). */
public record SpaceWarSfxAsset(int soundId) implements SfxAsset {
    public static final int MIN_SOUND_ID = 1;
    public static final int MAX_SOUND_ID = 45;

    private static final List<SpaceWarSfxAsset> ALL = IntStream.rangeClosed(MIN_SOUND_ID, MAX_SOUND_ID)
            .mapToObj(SpaceWarSfxAsset::new)
            .toList();

    public SpaceWarSfxAsset {
        if (soundId < MIN_SOUND_ID || soundId > MAX_SOUND_ID) {
            throw new IllegalArgumentException(
                    "Space war SFX id out of range " + MIN_SOUND_ID + ".." + MAX_SOUND_ID + ": " + soundId);
        }
    }

    /** Returns the space combat SFX asset for {@code soundId} in {@code 1..45}. */
    public static SpaceWarSfxAsset of(int soundId) {
        return new SpaceWarSfxAsset(soundId);
    }

    /** Returns the space combat SFX asset when {@code soundId} is in {@code 1..45}, or empty otherwise. */
    public static Optional<SpaceWarSfxAsset> tryOf(int soundId) {
        if (soundId < MIN_SOUND_ID || soundId > MAX_SOUND_ID) {
            return Optional.empty();
        }
        return Optional.of(ALL.get(soundId - MIN_SOUND_ID));
    }

    /** Returns all 45 admitted space combat SFX assets in ascending id order. */
    public static List<SpaceWarSfxAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return "SOUND2/WARSND" + soundId + ".SMP";
    }
}
