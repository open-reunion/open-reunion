package org.openreunion.media.asset;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Gameplay AdLib FM tunes stored under {@code GRWAR/*.PIC}. */
public enum AdlibTrackAsset implements MusicAsset {
    ATV1("atv1", "GRWAR/ATV1.PIC"),
    ATV2("atv2", "GRWAR/ATV2.PIC"),
    ATV3("atv3", "GRWAR/ATV3.PIC"),
    ATV4("atv4", "GRWAR/ATV4.PIC"),
    ATV5("atv5", "GRWAR/ATV5.PIC"),
    CHOISE("choise", "GRWAR/CHOISE.PIC"),
    EARTH("earth", "GRWAR/EARTH.PIC"),
    FAILURE("failure", "GRWAR/FAILURE.PIC"),
    MAIN1("main1", "GRWAR/MAIN1.PIC"),
    MAIN2("main2", "GRWAR/MAIN2.PIC"),
    SPACE("space", "GRWAR/SPACE.PIC"),
    TALK("talk", "GRWAR/TALK.PIC");

    private static final List<AdlibTrackAsset> ALL = List.of(values());
    private static final Map<String, AdlibTrackAsset> BY_TRACK_KEY = buildTrackMap();

    private final String trackKey;
    private final String canonicalRelativePath;

    AdlibTrackAsset(String trackKey, String canonicalRelativePath) {
        this.trackKey = trackKey;
        this.canonicalRelativePath = canonicalRelativePath;
    }

    @Override
    public String canonicalRelativePath() {
        return canonicalRelativePath;
    }

    /** Looks up an AdLib FM tune by case-insensitive normalised track key, returning empty for null or blank input. */
    public static Optional<AdlibTrackAsset> fromTrackKey(String trackKey) {
        if (trackKey == null || trackKey.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_TRACK_KEY.get(trackKey.trim().toLowerCase(Locale.ROOT)));
    }

    /** Returns all 12 admitted AdLib FM tune assets in declaration order. */
    public static List<AdlibTrackAsset> all() {
        return ALL;
    }

    private static Map<String, AdlibTrackAsset> buildTrackMap() {
        var map = new HashMap<String, AdlibTrackAsset>(values().length * 2);
        for (AdlibTrackAsset asset : values()) {
            map.put(asset.trackKey, asset);
        }
        return Map.copyOf(map);
    }
}
