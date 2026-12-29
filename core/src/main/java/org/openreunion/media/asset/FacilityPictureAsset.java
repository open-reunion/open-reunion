package org.openreunion.media.asset;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/** Validated handle for a facility building illustration ({@code EPULET/EPULET1.PIC..EPULET26.PIC}). */
public record FacilityPictureAsset(int kind) implements PictureAsset {
    public static final int MIN_KIND = 1;
    public static final int MAX_KIND = 26;

    private static final List<FacilityPictureAsset> ALL = IntStream.rangeClosed(MIN_KIND, MAX_KIND)
            .mapToObj(FacilityPictureAsset::new)
            .toList();

    public FacilityPictureAsset {
        if (kind < MIN_KIND || kind > MAX_KIND) {
            throw new IllegalArgumentException(
                    "Facility picture kind out of range " + MIN_KIND + ".." + MAX_KIND + ": " + kind);
        }
    }

    /** Returns the facility picture asset for {@code kind} in {@code 1..26}. */
    public static FacilityPictureAsset of(int kind) {
        return new FacilityPictureAsset(kind);
    }

    /** Returns the facility picture asset when {@code kind} is in {@code 1..26}, or empty otherwise. */
    public static Optional<FacilityPictureAsset> tryOf(int kind) {
        if (kind < MIN_KIND || kind > MAX_KIND) {
            return Optional.empty();
        }
        return Optional.of(ALL.get(kind - MIN_KIND));
    }

    /** Returns all 26 admitted facility picture assets in ascending kind order. */
    public static List<FacilityPictureAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return "EPULET/EPULET" + kind + ".PIC";
    }
}
