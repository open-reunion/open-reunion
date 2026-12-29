package org.openreunion.media.asset;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/** Validated handle for a 3D vector model ({@code VECTORS/V1.VEC..V35.VEC}). */
public record VectorAsset(int ordinal) implements MediaAssetPath {
    public static final int MIN_ORDINAL = 1;
    public static final int MAX_ORDINAL = 35;

    private static final List<VectorAsset> ALL = IntStream.rangeClosed(MIN_ORDINAL, MAX_ORDINAL)
            .mapToObj(VectorAsset::new)
            .toList();

    public VectorAsset {
        if (ordinal < MIN_ORDINAL || ordinal > MAX_ORDINAL) {
            throw new IllegalArgumentException(
                    "Vector asset ordinal out of range " + MIN_ORDINAL + ".." + MAX_ORDINAL + ": " + ordinal);
        }
    }

    /** Returns the vector asset for {@code ordinal} in {@code 1..35}. */
    public static VectorAsset of(int ordinal) {
        return new VectorAsset(ordinal);
    }

    /** Returns the vector asset for {@code ordinal} when in {@code 1..35}, or empty otherwise. */
    public static Optional<VectorAsset> tryOf(int ordinal) {
        if (ordinal < MIN_ORDINAL || ordinal > MAX_ORDINAL) {
            return Optional.empty();
        }
        return Optional.of(ALL.get(ordinal - MIN_ORDINAL));
    }

    /** Returns all 35 admitted vector model assets in ascending ordinal order. */
    public static List<VectorAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return "VECTORS/V" + ordinal + ".VEC";
    }
}
