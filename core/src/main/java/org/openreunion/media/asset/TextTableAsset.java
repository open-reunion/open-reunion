package org.openreunion.media.asset;

import java.util.List;

/** Singleton transformed text tables under {@code TEXT/*.TXT} and {@code TEXT/*.SP}. */
public enum TextTableAsset implements TransformedTextAsset {
    INVENTIONS("TEXT/KITALAL.TXT"),
    MESSAGES("TEXT/MESSAGE.TXT"),
    PIRATES("TEXT/PIRATE.TXT"),
    SURFACES("TEXT/SZ_FELSZ.TXT"),
    ADVISOR_OFFERS("TEXT/AJANLAS.SP"),
    ADVISOR_QUESTIONS("TEXT/KERDES1.SP"),
    ADVISOR_REPLIES("TEXT/VALASZ1.SP"),
    ADVISOR_REPEAT_QUESTIONS("TEXT/RKERDES1.SP");

    private static final List<TextTableAsset> ALL = List.of(values());
    private final String canonicalRelativePath;

    TextTableAsset(String canonicalRelativePath) {
        this.canonicalRelativePath = canonicalRelativePath;
    }

    @Override
    public String canonicalRelativePath() {
        return canonicalRelativePath;
    }

    /** Returns all 8 admitted singleton text table assets in declaration order. */
    public static List<TextTableAsset> all() {
        return ALL;
    }
}
