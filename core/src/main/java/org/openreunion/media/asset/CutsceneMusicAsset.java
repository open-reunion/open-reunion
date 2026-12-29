package org.openreunion.media.asset;

import java.util.List;

/** Opening and victory ProTracker {@code .MOD} music modules. */
public enum CutsceneMusicAsset implements ModuleMusicAsset {
    CREDITS_STEAL2("CREDITS/STEAL2.MOD"),
    INTRO_BASE1("INTRO/BASE1.MOD"),
    INTRO_BASE2("INTRO/BASE2.MOD"),
    INTRO_1("INTRO/INTRO1.MOD"),
    INTRO_2("INTRO/INTRO2.MOD"),
    INTRO_3("INTRO/INTRO3.MOD"),
    INTRO_4("INTRO/INTRO4.MOD"),
    INTRO_5("INTRO/INTRO5.MOD"),
    INTRO_6("INTRO/INTRO6.MOD"),
    INTRO_7("INTRO/INTRO7.MOD"),
    INTRO_REBEL("INTRO/REBEL.MOD"),
    INTRO_TUNNEL("INTRO/TUNNEL.MOD"),
    VICTORY_ENDSEQ("VICTORY/ENDSEQ.MOD");

    private static final List<CutsceneMusicAsset> ALL = List.of(values());
    private final String canonicalRelativePath;

    CutsceneMusicAsset(String canonicalRelativePath) {
        this.canonicalRelativePath = canonicalRelativePath;
    }

    @Override
    public String canonicalRelativePath() {
        return canonicalRelativePath;
    }

    /** Returns all 13 admitted cutscene music modules in declaration order. */
    public static List<CutsceneMusicAsset> all() {
        return ALL;
    }
}
