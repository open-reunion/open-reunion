package org.openreunion.media.asset;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Validated handle for a cutscene animation under {@code CREDITS/}, {@code INTRO/}, or {@code VICTORY/}. */
public record CutsceneAnimAsset(Section section, int index) implements AnimAsset {
    /** Canonical ending animation handle ({@code VICTORY/ANIM1.ANI}). */
    public static final CutsceneAnimAsset VICTORY_ENDING = new CutsceneAnimAsset(Section.VICTORY, 1);

    private static final List<CutsceneAnimAsset> ALL = buildAll();

    /** Cutscene directory owning the animation stream. */
    public enum Section {
        CREDITS("CREDITS", new int[] {3, 4, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27}),
        INTRO("INTRO", new int[] {1, 3, 4, 5, 6, 7, 8, 10, 11, 12, 13, 14, 15, 16, 18, 19, 20, 21, 22, 23, 24}),
        VICTORY("VICTORY", new int[] {1});

        private final String directory;
        private final int[] validIndices;

        Section(String directory, int[] validIndices) {
            this.directory = directory;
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

    public CutsceneAnimAsset {
        Objects.requireNonNull(section, "section");
        if (!section.supportsIndex(index)) {
            throw new IllegalArgumentException("Unsupported cutscene animation index " + index + " for " + section);
        }
    }

    /** Returns the validated cutscene animation asset for {@code (section, index)}. */
    public static CutsceneAnimAsset of(Section section, int index) {
        return new CutsceneAnimAsset(section, index);
    }

    /** Returns the cutscene animation asset when admitted, or empty otherwise. */
    public static Optional<CutsceneAnimAsset> tryOf(Section section, int index) {
        Objects.requireNonNull(section, "section");
        if (!section.supportsIndex(index)) {
            return Optional.empty();
        }
        return Optional.of(new CutsceneAnimAsset(section, index));
    }

    public static CutsceneAnimAsset credits(int index) {
        return of(Section.CREDITS, index);
    }

    public static Optional<CutsceneAnimAsset> tryCredits(int index) {
        return tryOf(Section.CREDITS, index);
    }

    public static CutsceneAnimAsset intro(int index) {
        return of(Section.INTRO, index);
    }

    public static Optional<CutsceneAnimAsset> tryIntro(int index) {
        return tryOf(Section.INTRO, index);
    }

    /** Returns all 42 admitted cutscene animation assets in deterministic order. */
    public static List<CutsceneAnimAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return section.directory + "/ANIM" + index + ".ANI";
    }

    private static List<CutsceneAnimAsset> buildAll() {
        var list = new ArrayList<CutsceneAnimAsset>(42);
        for (Section section : Section.values()) {
            for (int idx : section.validIndices) {
                list.add(new CutsceneAnimAsset(section, idx));
            }
        }
        return List.copyOf(list);
    }
}
