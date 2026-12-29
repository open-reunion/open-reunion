package org.openreunion.media.asset;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Validated handle for alien portraits ({@code ALIEN/ALIEN1..16.PIC}) and bar patrons ({@code ALIEN/KOCSMB*.PIC}). */
public record AlienPictureAsset(Kind kind, int index) implements PictureAsset {
    private static final List<AlienPictureAsset> ALL = buildAll();

    /** Alien picture family under {@code ALIEN/}. */
    public enum Kind {
        PORTRAIT("ALIEN/ALIEN", new int[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16}),
        BAR_PATRON("ALIEN/KOCSMB", new int[] {1, 2, 3, 4, 5, 7, 9, 10});

        private final String prefix;
        private final int[] validIndices;

        Kind(String prefix, int[] validIndices) {
            this.prefix = prefix;
            this.validIndices = validIndices;
        }

        boolean supportsIndex(int index) {
            for (int candidate : validIndices) {
                if (candidate == index) {
                    return true;
                }
            }
            return false;
        }
    }

    public AlienPictureAsset {
        Objects.requireNonNull(kind, "kind");
        if (!kind.supportsIndex(index)) {
            throw new IllegalArgumentException("Unsupported alien picture index " + index + " for " + kind);
        }
    }

    /** Returns the validated alien picture asset for {@code (kind, index)}. */
    public static AlienPictureAsset of(Kind kind, int index) {
        return new AlienPictureAsset(kind, index);
    }

    /** Returns the alien picture asset when admitted, or empty otherwise. */
    public static Optional<AlienPictureAsset> tryOf(Kind kind, int index) {
        Objects.requireNonNull(kind, "kind");
        if (!kind.supportsIndex(index)) {
            return Optional.empty();
        }
        return Optional.of(new AlienPictureAsset(kind, index));
    }

    public static AlienPictureAsset portrait(int index) {
        return of(Kind.PORTRAIT, index);
    }

    public static Optional<AlienPictureAsset> tryPortrait(int index) {
        return tryOf(Kind.PORTRAIT, index);
    }

    public static AlienPictureAsset barPatron(int actorIndex) {
        return of(Kind.BAR_PATRON, actorIndex);
    }

    public static Optional<AlienPictureAsset> tryBarPatron(int actorIndex) {
        return tryOf(Kind.BAR_PATRON, actorIndex);
    }

    /** Returns all 24 admitted alien picture assets in deterministic order. */
    public static List<AlienPictureAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return kind.prefix + index + ".PIC";
    }

    private static List<AlienPictureAsset> buildAll() {
        var list = new ArrayList<AlienPictureAsset>(24);
        for (Kind kind : Kind.values()) {
            for (int idx : kind.validIndices) {
                list.add(new AlienPictureAsset(kind, idx));
            }
        }
        return List.copyOf(list);
    }
}
