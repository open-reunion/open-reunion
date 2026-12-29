package org.openreunion.media.asset;

import java.util.List;
import java.util.Optional;

/** Combat screen, terrain, sprite sheet, and HUD pictures under {@code WAR/*.PIC}. */
public enum CombatPictureAsset implements PictureAsset {
    GRANIM("WAR/GRANIM.PIC"),
    GRBEOSZT("WAR/GRBEOSZT.PIC"),
    GRF1("WAR/GRF1.PIC"),
    GRF3("WAR/GRF3.PIC"),
    GRF4("WAR/GRF4.PIC"),
    GRF5("WAR/GRF5.PIC"),
    GRF6("WAR/GRF6.PIC"),
    GRF7("WAR/GRF7.PIC"),
    GRF8("WAR/GRF8.PIC"),
    GRICON("WAR/GRICON.PIC"),
    GRICON2("WAR/GRICON2.PIC"),
    GRLOST("WAR/GRLOST.PIC"),
    GRVICT("WAR/GRVICT.PIC"),
    GRWAR("WAR/GRWAR.PIC"),
    SPANTS("WAR/SPANTS.PIC"),
    SPFACE0("WAR/SPFACE0.PIC"),
    SPFACE1("WAR/SPFACE1.PIC"),
    SPFACE2("WAR/SPFACE2.PIC"),
    SPFACE3("WAR/SPFACE3.PIC"),
    SPHATTER("WAR/SPHATTER.PIC"),
    SPLOST("WAR/SPLOST.PIC"),
    SPVICT("WAR/SPVICT.PIC"),
    SPWAR("WAR/SPWAR.PIC");

    private static final List<CombatPictureAsset> ALL = List.of(values());
    private final String canonicalRelativePath;

    CombatPictureAsset(String canonicalRelativePath) {
        this.canonicalRelativePath = canonicalRelativePath;
    }

    @Override
    public String canonicalRelativePath() {
        return canonicalRelativePath;
    }

    /** Returns {@code WAR/GRF<surfaceIndex>.PIC} when admitted, or empty otherwise. */
    public static Optional<CombatPictureAsset> tryGroundField(int surfaceIndex) {
        return switch (surfaceIndex) {
            case 1 -> Optional.of(GRF1);
            case 3 -> Optional.of(GRF3);
            case 4 -> Optional.of(GRF4);
            case 5 -> Optional.of(GRF5);
            case 6 -> Optional.of(GRF6);
            case 7 -> Optional.of(GRF7);
            case 8 -> Optional.of(GRF8);
            default -> Optional.empty();
        };
    }

    /** Returns {@code WAR/GRF<surfaceIndex>.PIC} when admitted, falling back to {@link #GRF1}. */
    public static CombatPictureAsset groundFieldOrDefault(int surfaceIndex) {
        return tryGroundField(surfaceIndex).orElse(GRF1);
    }

    /** Returns {@code WAR/SPFACE<grade>.PIC} for {@code grade} in {@code 0..3}. */
    public static CombatPictureAsset spaceFace(int grade) {
        return trySpaceFace(grade)
                .orElseThrow(() -> new IllegalArgumentException("Space face grade out of range 0..3: " + grade));
    }

    /** Returns {@code WAR/SPFACE<grade>.PIC} when {@code grade} is in {@code 0..3}, or empty otherwise. */
    public static Optional<CombatPictureAsset> trySpaceFace(int grade) {
        return switch (grade) {
            case 0 -> Optional.of(SPFACE0);
            case 1 -> Optional.of(SPFACE1);
            case 2 -> Optional.of(SPFACE2);
            case 3 -> Optional.of(SPFACE3);
            default -> Optional.empty();
        };
    }

    /** Returns all 23 admitted combat picture assets in declaration order. */
    public static List<CombatPictureAsset> all() {
        return ALL;
    }
}
