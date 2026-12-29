package org.openreunion.media.asset;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/** Validated handle for a research/manufacturing item card ({@code INFO/INFO1.PIC..INFO35.PIC}). */
public record InfoPictureAsset(int ordinal) implements PictureAsset {
    public static final int MIN_ORDINAL = 1;
    public static final int MAX_ORDINAL = 35;

    private static final List<InfoPictureAsset> ALL = IntStream.rangeClosed(MIN_ORDINAL, MAX_ORDINAL)
            .mapToObj(InfoPictureAsset::new)
            .toList();

    public InfoPictureAsset {
        if (ordinal < MIN_ORDINAL || ordinal > MAX_ORDINAL) {
            throw new IllegalArgumentException(
                    "Info picture ordinal out of range " + MIN_ORDINAL + ".." + MAX_ORDINAL + ": " + ordinal);
        }
    }

    /** Returns the info picture asset for {@code ordinal} in {@code 1..35}. */
    public static InfoPictureAsset of(int ordinal) {
        return new InfoPictureAsset(ordinal);
    }

    /** Returns the info picture asset when {@code ordinal} is in {@code 1..35}, or empty otherwise. */
    public static Optional<InfoPictureAsset> tryOf(int ordinal) {
        if (ordinal < MIN_ORDINAL || ordinal > MAX_ORDINAL) {
            return Optional.empty();
        }
        return Optional.of(ALL.get(ordinal - MIN_ORDINAL));
    }

    /** Returns all 35 admitted info picture assets in ascending ordinal order. */
    public static List<InfoPictureAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return "INFO/INFO" + ordinal + ".PIC";
    }
}
