package org.openreunion.media.asset;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Validated handle for a ground combat sound effect ({@code SOUND3/GRSND<id>.SMP}). */
public record GroundWarSfxAsset(int soundId) implements SfxAsset {
    private static final int[] VALID_IDS = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 20, 21, 22, 30, 31, 32};
    private static final List<GroundWarSfxAsset> ALL = buildAll();

    public GroundWarSfxAsset {
        if (!isValid(soundId)) {
            throw new IllegalArgumentException("Unsupported ground war SFX id: " + soundId);
        }
    }

    /** Returns the ground combat SFX asset for an admitted {@code soundId}. */
    public static GroundWarSfxAsset of(int soundId) {
        return new GroundWarSfxAsset(soundId);
    }

    /** Returns the ground combat SFX asset when {@code soundId} is admitted, or empty otherwise. */
    public static Optional<GroundWarSfxAsset> tryOf(int soundId) {
        if (!isValid(soundId)) {
            return Optional.empty();
        }
        return Optional.of(new GroundWarSfxAsset(soundId));
    }

    /** Returns all 17 admitted ground combat SFX assets in ascending id order. */
    public static List<GroundWarSfxAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return "SOUND3/GRSND" + soundId + ".SMP";
    }

    private static boolean isValid(int soundId) {
        return (soundId >= 1 && soundId <= 11) || (soundId >= 20 && soundId <= 22) || (soundId >= 30 && soundId <= 32);
    }

    private static List<GroundWarSfxAsset> buildAll() {
        return Arrays.stream(VALID_IDS).mapToObj(GroundWarSfxAsset::new).toList();
    }
}
