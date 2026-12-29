package org.openreunion.media.asset;

import java.util.List;
import java.util.Optional;

/** Singleton UI, screen, and chrome pictures under {@code GRAFIKA/*.PIC} plus {@code ICON/ICONMAIN.PIC}. */
public enum UiScreenPictureAsset implements PictureAsset {
    ALIENNFO("GRAFIKA/ALIENNFO.PIC"),
    BENYIL("GRAFIKA/BENYIL.PIC"),
    BEOSZT("GRAFIKA/BEOSZT.PIC"),
    BEOSZTAS("GRAFIKA/BEOSZTAS.PIC"),
    BESZED("GRAFIKA/BESZED.PIC"),
    BESZED2("GRAFIKA/BESZED2.PIC"),
    BOLYGO("GRAFIKA/BOLYGO.PIC"),
    CDS("GRAFIKA/CDS.PIC"),
    CHARSET1("GRAFIKA/CHARSET1.PIC"),
    CHOISE("GRAFIKA/CHOISE.PIC"),
    COLINFO("GRAFIKA/COLINFO.PIC"),
    DEATH("GRAFIKA/DEATH.PIC"),
    DEATH1("GRAFIKA/DEATH1.PIC"),
    DEATH2("GRAFIKA/DEATH2.PIC"),
    DEATHSZ1("GRAFIKA/DEATHSZ1.PIC"),
    DEATHSZ2("GRAFIKA/DEATHSZ2.PIC"),
    DESIGNER("GRAFIKA/DESIGNER.PIC"),
    DISK("GRAFIKA/DISK.PIC"),
    DISKBR("GRAFIKA/DISKBR.PIC"),
    DUMA("GRAFIKA/DUMA.PIC"),
    FACES("GRAFIKA/FACES.PIC"),
    FACES1("GRAFIKA/FACES1.PIC"),
    FACES2("GRAFIKA/FACES2.PIC"),
    FACES3("GRAFIKA/FACES3.PIC"),
    FACES4("GRAFIKA/FACES4.PIC"),
    HERO1("GRAFIKA/HERO1.PIC"),
    HERO2("GRAFIKA/HERO2.PIC"),
    HEROES("GRAFIKA/HEROES.PIC"),
    HOLO1("GRAFIKA/HOLO1.PIC"),
    HOLO2("GRAFIKA/HOLO2.PIC"),
    INFO("GRAFIKA/INFO.PIC"),
    KOCSMA("GRAFIKA/KOCSMA.PIC"),
    KOCSMAAN("GRAFIKA/KOCSMAAN.PIC"),
    KOLONIZ("GRAFIKA/KOLONIZ.PIC"),
    MAIN("GRAFIKA/MAIN.PIC"),
    MAINA1("GRAFIKA/MAINA1.PIC"),
    MAINA2("GRAFIKA/MAINA2.PIC"),
    MAINA3("GRAFIKA/MAINA3.PIC"),
    MAINA4("GRAFIKA/MAINA4.PIC"),
    MAINA5("GRAFIKA/MAINA5.PIC"),
    MAINFACE("GRAFIKA/MAINFACE.PIC"),
    MINER("GRAFIKA/MINER.PIC"),
    OPTIONS("GRAFIKA/OPTIONS.PIC"),
    PIRATES("GRAFIKA/PIRATES.PIC"),
    RESEARCH("GRAFIKA/RESEARCH.PIC"),
    SAT1("GRAFIKA/SAT1.PIC"),
    SAT2("GRAFIKA/SAT2.PIC"),
    SAT3("GRAFIKA/SAT3.PIC"),
    SAT4("GRAFIKA/SAT4.PIC"),
    SELECT("GRAFIKA/SELECT.PIC"),
    SHIP1("GRAFIKA/SHIP1.PIC"),
    SHIP2("GRAFIKA/SHIP2.PIC"),
    SHIP3("GRAFIKA/SHIP3.PIC"),
    SZAMOK("GRAFIKA/SZAMOK.PIC"),
    SZATELIT("GRAFIKA/SZATELIT.PIC"),
    TEXT("GRAFIKA/TEXT.PIC"),
    TRANSFER("GRAFIKA/TRANSFER.PIC"),
    UZENET("GRAFIKA/UZENET.PIC"),
    YOU("GRAFIKA/YOU.PIC"),
    ICON_MAIN("ICON/ICONMAIN.PIC");

    private static final List<UiScreenPictureAsset> ALL = List.of(values());
    private final String canonicalRelativePath;

    UiScreenPictureAsset(String canonicalRelativePath) {
        this.canonicalRelativePath = canonicalRelativePath;
    }

    @Override
    public String canonicalRelativePath() {
        return canonicalRelativePath;
    }

    /** Returns {@code GRAFIKA/FACES<kind>.PIC} for {@code kind} in {@code 1..4}. */
    public static UiScreenPictureAsset commanderPortraitSheet(int kind) {
        return tryCommanderPortraitSheet(kind)
                .orElseThrow(() -> new IllegalArgumentException("Commander portrait sheet out of range 1..4: " + kind));
    }

    /** Returns {@code GRAFIKA/FACES<kind>.PIC} when {@code kind} is in {@code 1..4}, or empty otherwise. */
    public static Optional<UiScreenPictureAsset> tryCommanderPortraitSheet(int kind) {
        return switch (kind) {
            case 1 -> Optional.of(FACES1);
            case 2 -> Optional.of(FACES2);
            case 3 -> Optional.of(FACES3);
            case 4 -> Optional.of(FACES4);
            default -> Optional.empty();
        };
    }

    /** Returns {@code GRAFIKA/SAT<kind>.PIC} for {@code kind} in {@code 1..4}. */
    public static UiScreenPictureAsset satellitePicture(int kind) {
        return trySatellitePicture(kind)
                .orElseThrow(() -> new IllegalArgumentException("Satellite picture out of range 1..4: " + kind));
    }

    /** Returns {@code GRAFIKA/SAT<kind>.PIC} when {@code kind} is in {@code 1..4}, or empty otherwise. */
    public static Optional<UiScreenPictureAsset> trySatellitePicture(int kind) {
        return switch (kind) {
            case 1 -> Optional.of(SAT1);
            case 2 -> Optional.of(SAT2);
            case 3 -> Optional.of(SAT3);
            case 4 -> Optional.of(SAT4);
            default -> Optional.empty();
        };
    }

    /** Returns all 60 admitted UI screen picture assets in declaration order. */
    public static List<UiScreenPictureAsset> all() {
        return ALL;
    }
}
