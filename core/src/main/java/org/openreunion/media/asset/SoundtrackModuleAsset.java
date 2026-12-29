package org.openreunion.media.asset;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Gameplay ProTracker soundtrack modules under {@code ANIM/*.SPD}. */
public enum SoundtrackModuleAsset implements ModuleMusicAsset {
    ATV1("atv1", "ANIM/ATV1.SPD"),
    ATV2("atv2", "ANIM/ATV2.SPD"),
    ATV3("atv3", "ANIM/ATV3.SPD"),
    ATV4("atv4", "ANIM/ATV4.SPD"),
    ATV5("atv5", "ANIM/ATV5.SPD"),
    CHOISE("choise", "ANIM/CHOISE.SPD"),
    EARTH("earth", "ANIM/EARTH.SPD"),
    FAILURE("failure", "ANIM/FAILURE.SPD"),
    MAIN1("main1", "ANIM/MAIN1.SPD"),
    MAIN2("main2", "ANIM/MAIN2.SPD"),
    NO("no", "ANIM/NO.SPD"),
    SPACE("space", "ANIM/SPACE.SPD"),
    TALK("talk", "ANIM/TALK.SPD");

    private static final List<SoundtrackModuleAsset> ALL = List.of(values());
    private static final Map<String, SoundtrackModuleAsset> BY_TRACK_KEY = buildTrackMap();

    private final String trackKey;
    private final String canonicalRelativePath;

    SoundtrackModuleAsset(String trackKey, String canonicalRelativePath) {
        this.trackKey = trackKey;
        this.canonicalRelativePath = canonicalRelativePath;
    }

    @Override
    public String canonicalRelativePath() {
        return canonicalRelativePath;
    }

    /**
     * Looks up a soundtrack module by case-insensitive normalised track key, returning empty for null or blank input.
     */
    public static Optional<SoundtrackModuleAsset> fromTrackKey(String trackKey) {
        if (trackKey == null || trackKey.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_TRACK_KEY.get(trackKey.trim().toLowerCase(Locale.ROOT)));
    }

    /** Returns all 13 admitted soundtrack module assets in declaration order. */
    public static List<SoundtrackModuleAsset> all() {
        return ALL;
    }

    private static Map<String, SoundtrackModuleAsset> buildTrackMap() {
        var map = new HashMap<String, SoundtrackModuleAsset>(values().length * 2);
        for (SoundtrackModuleAsset asset : values()) {
            map.put(asset.trackKey, asset);
        }
        return Map.copyOf(map);
    }
}
