package org.openreunion.media.asset;

import java.util.List;
import java.util.Optional;

/** Still images and palettes under {@code CREDITS/*.PIC}, {@code INTRO/*.PIC}, and {@code VICTORY/*.PIC}. */
public enum CutsceneStillAsset implements PictureAsset {
    CREDITS_A1("CREDITS/A1.PIC"),
    CREDITS_A2("CREDITS/A2.PIC"),
    CREDITS_A3("CREDITS/A3.PIC"),
    CREDITS_A4("CREDITS/A4.PIC"),
    CREDITS_A5("CREDITS/A5.PIC"),
    CREDITS_GAMEBY("CREDITS/GAMEBY.PIC"),
    CREDITS_PAL10("CREDITS/PAL10.PIC"),
    CREDITS_PAL3("CREDITS/PAL3.PIC"),
    CREDITS_PAL4("CREDITS/PAL4.PIC"),
    CREDITS_PRESENTS("CREDITS/PRESENTS.PIC"),
    CREDITS_REUNION("CREDITS/REUNION.PIC"),
    INTRO_ATTACK("INTRO/ATTACK.PIC"),
    INTRO_BASE("INTRO/BASE.PIC"),
    INTRO_BASE0("INTRO/BASE0.PIC"),
    INTRO_FOLYOSO("INTRO/FOLYOSO.PIC"),
    INTRO_GABOR("INTRO/GABOR.PIC"),
    INTRO_LEADER("INTRO/LEADER.PIC"),
    INTRO_MON1("INTRO/MON1.PIC"),
    INTRO_MON2("INTRO/MON2.PIC"),
    INTRO_MON3("INTRO/MON3.PIC"),
    INTRO_MUSZER("INTRO/MUSZER.PIC"),
    INTRO_PAL1("INTRO/PAL1.PIC"),
    INTRO_PAL10("INTRO/PAL10.PIC"),
    INTRO_PAL11("INTRO/PAL11.PIC"),
    INTRO_PAL11X("INTRO/PAL11X.PIC"),
    INTRO_PAL12("INTRO/PAL12.PIC"),
    INTRO_PAL15("INTRO/PAL15.PIC"),
    INTRO_PAL16("INTRO/PAL16.PIC"),
    INTRO_PAL20("INTRO/PAL20.PIC"),
    INTRO_PAL22("INTRO/PAL22.PIC"),
    INTRO_PAL3("INTRO/PAL3.PIC"),
    INTRO_PAL4("INTRO/PAL4.PIC"),
    INTRO_PAL5("INTRO/PAL5.PIC"),
    INTRO_PAL6("INTRO/PAL6.PIC"),
    INTRO_PAL7("INTRO/PAL7.PIC"),
    INTRO_PAL8("INTRO/PAL8.PIC"),
    INTRO_PLANET("INTRO/PLANET.PIC"),
    INTRO_SHIP("INTRO/SHIP.PIC"),
    INTRO_STARS("INTRO/STARS.PIC"),
    INTRO_TRACE("INTRO/TRACE.PIC"),
    VICTORY_CR1("VICTORY/CR1.PIC"),
    VICTORY_CR2("VICTORY/CR2.PIC"),
    VICTORY_CR3("VICTORY/CR3.PIC"),
    VICTORY_EARTH("VICTORY/EARTH.PIC"),
    VICTORY_END("VICTORY/END.PIC"),
    VICTORY_PAL1("VICTORY/PAL1.PIC"),
    VICTORY_RETURN("VICTORY/RETURN.PIC"),
    VICTORY_TX1("VICTORY/TX1.PIC"),
    VICTORY_TX2("VICTORY/TX2.PIC"),
    VICTORY_TX3("VICTORY/TX3.PIC"),
    VICTORY_TX4("VICTORY/TX4.PIC"),
    VICTORY_TX5("VICTORY/TX5.PIC");

    private static final List<CutsceneStillAsset> ALL = List.of(values());
    private final String canonicalRelativePath;

    CutsceneStillAsset(String canonicalRelativePath) {
        this.canonicalRelativePath = canonicalRelativePath;
    }

    @Override
    public String canonicalRelativePath() {
        return canonicalRelativePath;
    }

    /** Returns {@code CREDITS/A<stripIndex>.PIC} for {@code stripIndex} in {@code 1..5}. */
    public static CutsceneStillAsset creditsMode12Strip(int stripIndex) {
        return tryCreditsMode12Strip(stripIndex)
                .orElseThrow(
                        () -> new IllegalArgumentException("Credits slide strip out of range 1..5: " + stripIndex));
    }

    /** Returns {@code CREDITS/A<stripIndex>.PIC} when {@code stripIndex} is in {@code 1..5}, or empty otherwise. */
    public static Optional<CutsceneStillAsset> tryCreditsMode12Strip(int stripIndex) {
        return switch (stripIndex) {
            case 1 -> Optional.of(CREDITS_A1);
            case 2 -> Optional.of(CREDITS_A2);
            case 3 -> Optional.of(CREDITS_A3);
            case 4 -> Optional.of(CREDITS_A4);
            case 5 -> Optional.of(CREDITS_A5);
            default -> Optional.empty();
        };
    }

    /** Returns all 52 admitted cutscene still and palette assets in declaration order. */
    public static List<CutsceneStillAsset> all() {
        return ALL;
    }
}
