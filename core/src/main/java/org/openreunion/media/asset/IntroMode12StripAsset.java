package org.openreunion.media.asset;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Validated handle for a Mode 12h opening slide strip ({@code INTROP/<slidePrefix>X<1..5>.PIC}). */
public record IntroMode12StripAsset(String slidePrefix, int stripIndex) implements PictureAsset {
    public static final int MIN_STRIP_INDEX = 1;
    public static final int MAX_STRIP_INDEX = 5;

    private static final List<String> SLIDE_PREFIXES = List.of(
            "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "10_2", "11", "12", "13", "14", "15", "16", "17", "18",
            "19", "20", "21");
    private static final Set<String> VALID_PREFIXES = Set.copyOf(SLIDE_PREFIXES);
    private static final List<IntroMode12StripAsset> ALL = buildAll();

    public IntroMode12StripAsset {
        Objects.requireNonNull(slidePrefix, "slidePrefix");
        slidePrefix = slidePrefix.toUpperCase(Locale.ROOT);
        if (!VALID_PREFIXES.contains(slidePrefix)) {
            throw new IllegalArgumentException("Unsupported INTROP slide prefix: " + slidePrefix);
        }
        if (stripIndex < MIN_STRIP_INDEX || stripIndex > MAX_STRIP_INDEX) {
            throw new IllegalArgumentException(
                    "INTROP strip index out of range " + MIN_STRIP_INDEX + ".." + MAX_STRIP_INDEX + ": " + stripIndex);
        }
    }

    /** Returns the validated {@code INTROP} slide strip asset for {@code (slidePrefix, stripIndex)}. */
    public static IntroMode12StripAsset of(String slidePrefix, int stripIndex) {
        return new IntroMode12StripAsset(slidePrefix, stripIndex);
    }

    /** Returns the {@code INTROP} slide strip asset when admitted, or empty for null or unsupported coordinates. */
    public static Optional<IntroMode12StripAsset> tryOf(String slidePrefix, int stripIndex) {
        if (slidePrefix == null) {
            return Optional.empty();
        }
        String normalised = slidePrefix.toUpperCase(Locale.ROOT);
        if (!VALID_PREFIXES.contains(normalised) || stripIndex < MIN_STRIP_INDEX || stripIndex > MAX_STRIP_INDEX) {
            return Optional.empty();
        }
        return Optional.of(new IntroMode12StripAsset(normalised, stripIndex));
    }

    /** Returns all 110 admitted {@code INTROP} slide strip assets in deterministic order. */
    public static List<IntroMode12StripAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return "INTROP/" + slidePrefix + "X" + stripIndex + ".PIC";
    }

    private static List<IntroMode12StripAsset> buildAll() {
        var list = new ArrayList<IntroMode12StripAsset>(SLIDE_PREFIXES.size() * MAX_STRIP_INDEX);
        for (String prefix : SLIDE_PREFIXES) {
            for (int strip = MIN_STRIP_INDEX; strip <= MAX_STRIP_INDEX; strip++) {
                list.add(new IntroMode12StripAsset(prefix, strip));
            }
        }
        return List.copyOf(list);
    }
}
