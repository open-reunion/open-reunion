package org.openreunion.media.asset;

import java.util.List;

/** Static structured binary data assets in the complete admitted original-media set. */
public enum BinaryDataAsset implements MediaAssetPath {
    INITIAL_FACILITIES("SAVE/INIT"),
    TOOLBAR_ICONS("ICON/ICON.ALL"),
    WAR_ANIM_SCRIPTS("WAR/ANIM/ANIM.DEF");

    private static final List<BinaryDataAsset> ALL = List.of(values());
    private final String canonicalRelativePath;

    BinaryDataAsset(String canonicalRelativePath) {
        this.canonicalRelativePath = canonicalRelativePath;
    }

    @Override
    public String canonicalRelativePath() {
        return canonicalRelativePath;
    }

    /** Returns all admitted binary data assets in declaration order. */
    public static List<BinaryDataAsset> all() {
        return ALL;
    }
}
