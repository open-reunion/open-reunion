package org.openreunion.media.asset;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Validated handle for ground-battle portrait ({@code GRANIM1..14}) and space-weapon ({@code SA1..25}) animations. */
public record CombatAnimAsset(Kind kind, int index) implements AnimAsset {
    private static final List<CombatAnimAsset> ALL = buildAll();

    /** Combat animation subdirectory and filename family. */
    public enum Kind {
        GROUND_PORTRAIT("WAR/GRWAR/GRANIM", 1, 14),
        SPACE_WEAPON("WAR/WAR/SA", 1, 25);

        private final String prefix;
        private final int minIndex;
        private final int maxIndex;

        Kind(String prefix, int minIndex, int maxIndex) {
            this.prefix = prefix;
            this.minIndex = minIndex;
            this.maxIndex = maxIndex;
        }

        boolean supportsIndex(int index) {
            return index >= minIndex && index <= maxIndex;
        }
    }

    public CombatAnimAsset {
        Objects.requireNonNull(kind, "kind");
        if (!kind.supportsIndex(index)) {
            throw new IllegalArgumentException("Unsupported combat animation index " + index + " for " + kind);
        }
    }

    /** Returns the validated combat animation asset for {@code (kind, index)}. */
    public static CombatAnimAsset of(Kind kind, int index) {
        return new CombatAnimAsset(kind, index);
    }

    /** Returns the combat animation asset when admitted, or empty otherwise. */
    public static Optional<CombatAnimAsset> tryOf(Kind kind, int index) {
        Objects.requireNonNull(kind, "kind");
        if (!kind.supportsIndex(index)) {
            return Optional.empty();
        }
        return Optional.of(new CombatAnimAsset(kind, index));
    }

    public static Optional<CombatAnimAsset> tryGroundPortrait(int clipId) {
        return tryOf(Kind.GROUND_PORTRAIT, clipId);
    }

    public static CombatAnimAsset spaceWeapon(int animId) {
        return of(Kind.SPACE_WEAPON, animId);
    }

    public static Optional<CombatAnimAsset> trySpaceWeapon(int animId) {
        return tryOf(Kind.SPACE_WEAPON, animId);
    }

    /** Returns all 39 admitted combat animation assets in deterministic order. */
    public static List<CombatAnimAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return kind.prefix + index + ".ANI";
    }

    private static List<CombatAnimAsset> buildAll() {
        var list = new ArrayList<CombatAnimAsset>(39);
        for (Kind kind : Kind.values()) {
            for (int idx = kind.minIndex; idx <= kind.maxIndex; idx++) {
                list.add(new CombatAnimAsset(kind, idx));
            }
        }
        return List.copyOf(list);
    }
}
