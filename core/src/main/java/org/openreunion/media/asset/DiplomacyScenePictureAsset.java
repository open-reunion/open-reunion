package org.openreunion.media.asset;

import java.util.List;
import java.util.Optional;

/** Diplomacy and story scene pictures under {@code PICS/*.PIC}. */
public enum DiplomacyScenePictureAsset implements PictureAsset {
    ATVEZETO("PICS/ATVEZETO.PIC"),
    PIC1("PICS/PIC1.PIC"),
    PIC2("PICS/PIC2.PIC"),
    PIC3("PICS/PIC3.PIC"),
    PIC4("PICS/PIC4.PIC"),
    PIC5("PICS/PIC5.PIC"),
    PIC6("PICS/PIC6.PIC"),
    PIC7("PICS/PIC7.PIC"),
    PIC9("PICS/PIC9.PIC"),
    PIC10("PICS/PIC10.PIC"),
    SAJAT1("PICS/SAJAT1.PIC"),
    SAJAT2("PICS/SAJAT2.PIC"),
    SZEK2("PICS/SZEK2.PIC"),
    SZEK3("PICS/SZEK3.PIC"),
    SZEK4("PICS/SZEK4.PIC"),
    SZEK5("PICS/SZEK5.PIC"),
    SZEK6("PICS/SZEK6.PIC"),
    SZEK11("PICS/SZEK11.PIC");

    private static final List<DiplomacyScenePictureAsset> ALL = List.of(values());
    private final String canonicalRelativePath;

    DiplomacyScenePictureAsset(String canonicalRelativePath) {
        this.canonicalRelativePath = canonicalRelativePath;
    }

    @Override
    public String canonicalRelativePath() {
        return canonicalRelativePath;
    }

    /** Returns {@code PICS/PIC<scene>.PIC} for admitted scene indices ({@code 1..7, 9, 10}). */
    public static DiplomacyScenePictureAsset scene(int sceneIndex) {
        return tryScene(sceneIndex)
                .orElseThrow(() -> new IllegalArgumentException("Unsupported diplomacy scene index: " + sceneIndex));
    }

    /** Returns {@code PICS/PIC<scene>.PIC} when admitted, or empty otherwise. */
    public static Optional<DiplomacyScenePictureAsset> tryScene(int sceneIndex) {
        return switch (sceneIndex) {
            case 1 -> Optional.of(PIC1);
            case 2 -> Optional.of(PIC2);
            case 3 -> Optional.of(PIC3);
            case 4 -> Optional.of(PIC4);
            case 5 -> Optional.of(PIC5);
            case 6 -> Optional.of(PIC6);
            case 7 -> Optional.of(PIC7);
            case 9 -> Optional.of(PIC9);
            case 10 -> Optional.of(PIC10);
            default -> Optional.empty();
        };
    }

    /** Returns {@code PICS/SZEK<index>.PIC} for admitted chair indices ({@code 2..6, 11}). */
    public static DiplomacyScenePictureAsset chair(int chairIndex) {
        return tryChair(chairIndex)
                .orElseThrow(() -> new IllegalArgumentException("Unsupported diplomacy chair index: " + chairIndex));
    }

    /** Returns {@code PICS/SZEK<index>.PIC} when admitted, or empty otherwise. */
    public static Optional<DiplomacyScenePictureAsset> tryChair(int chairIndex) {
        return switch (chairIndex) {
            case 2 -> Optional.of(SZEK2);
            case 3 -> Optional.of(SZEK3);
            case 4 -> Optional.of(SZEK4);
            case 5 -> Optional.of(SZEK5);
            case 6 -> Optional.of(SZEK6);
            case 11 -> Optional.of(SZEK11);
            default -> Optional.empty();
        };
    }

    /** Returns all 18 admitted diplomacy scene picture assets in declaration order. */
    public static List<DiplomacyScenePictureAsset> all() {
        return ALL;
    }
}
