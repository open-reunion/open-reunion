package org.openreunion.media.asset;

import java.util.List;

/** Fixed-stride binary string tables under {@code TEXT/*.RAW}. */
public enum RawTextTableAsset implements MediaAssetPath {
    COMMANDER_BIOS("TEXT/SZ_FACE.RAW"),
    SPECIES_NAMES("TEXT/SZ_FAJ.RAW"),
    DISCOVERY_SLOTS("TEXT/SZ_TALAL.RAW");

    private static final List<RawTextTableAsset> ALL = List.of(values());
    private final String canonicalRelativePath;

    RawTextTableAsset(String canonicalRelativePath) {
        this.canonicalRelativePath = canonicalRelativePath;
    }

    @Override
    public String canonicalRelativePath() {
        return canonicalRelativePath;
    }

    /** Returns all 3 admitted raw text table assets in declaration order. */
    public static List<RawTextTableAsset> all() {
        return ALL;
    }
}
