package org.openreunion.media.asset;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Validated handle for planetary graphics under {@code PLANETS/*.PIC}. */
public sealed interface PlanetPictureAsset extends PictureAsset
        permits PlanetPictureAsset.Cockpit, PlanetPictureAsset.Indexed {
    PlanetPictureAsset COCKPIT_FRAME = Cockpit.FRAME;
    PlanetPictureAsset COCKPIT_ANIM = Cockpit.ANIM;

    /** Singleton cockpit pictures under {@code PLANETS/}. */
    enum Cockpit implements PlanetPictureAsset {
        FRAME("PLANETS/MUSZI.PIC"),
        ANIM("PLANETS/MUSZIANM.PIC");

        private final String canonicalRelativePath;

        Cockpit(String canonicalRelativePath) {
            this.canonicalRelativePath = canonicalRelativePath;
        }

        @Override
        public String canonicalRelativePath() {
            return canonicalRelativePath;
        }
    }

    /** Indexed planetary picture families under {@code PLANETS/}. */
    enum Family {
        SURFACE_TILES("FELSZ", 1, 11),
        BUILDINGS("EPUL", 1, 11),
        BUILDINGS_NIGHT("EPULT", 1, 11),
        RADAR("RADAR", 1, 11),
        ORBIT_PREVIEW("PLANET", 0, 11),
        LARGE_GLOBE("NAGY", 0, 12),
        SPECIES_ICON("FAJ", 0, 13),
        STAR_SYSTEM("NAPR", 1, 8),
        SURFACE_ANIMATION("FANIM", new int[] {1, 5, 10}),
        BACKDROP("HATTER", 1, 4);

        private static final List<PlanetPictureAsset> ALL = buildAll();

        private final String prefix;
        private final int[] validIndices;

        Family(String prefix, int minInclusive, int maxInclusive) {
            this.prefix = prefix;
            this.validIndices = new int[(maxInclusive - minInclusive) + 1];
            for (int i = 0; i < validIndices.length; i++) {
                validIndices[i] = minInclusive + i;
            }
        }

        Family(String prefix, int[] validIndices) {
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

        private static List<PlanetPictureAsset> buildAll() {
            var list = new ArrayList<PlanetPictureAsset>(100);
            list.add(Cockpit.FRAME);
            list.add(Cockpit.ANIM);
            for (Family family : values()) {
                for (int idx : family.validIndices) {
                    list.add(new Indexed(family, idx));
                }
            }
            return List.copyOf(list);
        }
    }

    /** Validated indexed picture handle within a {@link Family}. */
    record Indexed(Family family, int index) implements PlanetPictureAsset {
        public Indexed {
            Objects.requireNonNull(family, "family");
            if (!family.supportsIndex(index)) {
                throw new IllegalArgumentException("Unsupported planet picture index " + index + " for " + family);
            }
        }

        @Override
        public String canonicalRelativePath() {
            return "PLANETS/" + family.prefix + index + ".PIC";
        }
    }

    static Indexed surfaceTiles(int index) {
        return new Indexed(Family.SURFACE_TILES, index);
    }

    static Indexed buildings(int index) {
        return new Indexed(Family.BUILDINGS, index);
    }

    static Indexed buildingsNight(int index) {
        return new Indexed(Family.BUILDINGS_NIGHT, index);
    }

    static Indexed radar(int index) {
        return new Indexed(Family.RADAR, index);
    }

    static Indexed orbitPreview(int index) {
        return new Indexed(Family.ORBIT_PREVIEW, index);
    }

    static Indexed largeGlobe(int index) {
        return new Indexed(Family.LARGE_GLOBE, index);
    }

    static Indexed speciesIcon(int index) {
        return new Indexed(Family.SPECIES_ICON, index);
    }

    static Indexed starSystem(int index) {
        return new Indexed(Family.STAR_SYSTEM, index);
    }

    static Indexed surfaceAnimation(int index) {
        return new Indexed(Family.SURFACE_ANIMATION, index);
    }

    static Optional<Indexed> trySurfaceAnimation(int index) {
        return tryIndexed(Family.SURFACE_ANIMATION, index);
    }

    static Indexed backdrop(int index) {
        return new Indexed(Family.BACKDROP, index);
    }

    private static Optional<Indexed> tryIndexed(Family family, int index) {
        if (!family.supportsIndex(index)) {
            return Optional.empty();
        }
        return Optional.of(new Indexed(family, index));
    }

    /** Returns all 100 admitted planetary picture assets in deterministic order. */
    static List<PlanetPictureAsset> all() {
        return Family.ALL;
    }
}
