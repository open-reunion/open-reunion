package org.openreunion.media.asset;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Named UI and event sound effects under {@code SOUND/*.SMP}. */
public enum UiSfxAsset implements SfxAsset {
    ABORT("abort", "SOUND/ABORT.SMP"),
    ADDROID("addroid", "SOUND/ADDROID.SMP"),
    ADDSTAT("addstat", "SOUND/ADDSTAT.SMP"),
    ATTACK("attack", "SOUND/ATTACK.SMP"),
    ATTENTIO("attentio", "SOUND/ATTENTIO.SMP"),
    BACK("back", "SOUND/BACK.SMP"),
    BASEEFF("baseeff", "SOUND/BASEEFF.SMP"),
    BUILD("build", "SOUND/BUILD.SMP"),
    BUILDCOL("buildcol", "SOUND/BUILDCOL.SMP"),
    BUILDERS("builders", "SOUND/BUILDERS.SMP"),
    BUILDIN("buildin", "SOUND/BUILDIN.SMP"),
    BUY("buy", "SOUND/BUY.SMP"),
    CANCEL("cancel", "SOUND/CANCEL.SMP"),
    CHANGE("change", "SOUND/CHANGE.SMP"),
    CLICK_OK("click-ok", "SOUND/CLICK-OK.SMP"),
    COMMANDE("commande", "SOUND/COMMANDE.SMP"),
    CONTROLL("controll", "SOUND/CONTROLL.SMP"),
    CPANEL("cpanel", "SOUND/CPANEL.SMP"),
    CREDITS("credits", "SOUND/CREDITS.SMP"),
    DESIGNAB("designab", "SOUND/DESIGNAB.SMP"),
    DESIGNRE("designre", "SOUND/DESIGNRE.SMP"),
    DESTRUCT("destruct", "SOUND/DESTRUCT.SMP"),
    DEVELOPE("develope", "SOUND/DEVELOPE.SMP"),
    DISK("disk", "SOUND/DISK.SMP"),
    DOOR1("door1", "SOUND/DOOR1.SMP"),
    DOOR2("door2", "SOUND/DOOR2.SMP"),
    DOOR3("door3", "SOUND/DOOR3.SMP"),
    ENDBATTL("endbattl", "SOUND/ENDBATTL.SMP"),
    FIGHTERS("fighters", "SOUND/FIGHTERS.SMP"),
    GROUP("group", "SOUND/GROUP.SMP"),
    GROUPDIS("groupdis", "SOUND/GROUPDIS.SMP"),
    GROUPNEW("groupnew", "SOUND/GROUPNEW.SMP"),
    HIBA("hiba", "SOUND/HIBA.SMP"),
    HIPER("hiper", "SOUND/HIPER.SMP"),
    HOLO("holo", "SOUND/HOLO.SMP"),
    ICON("icon", "SOUND/ICON.SMP"),
    KIIRO("kiiro", "SOUND/KIIRO.SMP"),
    LANDING("landing", "SOUND/LANDING.SMP"),
    LAUNCH("launch", "SOUND/LAUNCH.SMP"),
    LOAD("load", "SOUND/LOAD.SMP"),
    LOCAL("local", "SOUND/LOCAL.SMP"),
    LOCAL1("local1", "SOUND/LOCAL1.SMP"),
    LOCAL2("local2", "SOUND/LOCAL2.SMP"),
    LOCAL3("local3", "SOUND/LOCAL3.SMP"),
    LOCAL4("local4", "SOUND/LOCAL4.SMP"),
    LOCAL5("local5", "SOUND/LOCAL5.SMP"),
    LOCAL6("local6", "SOUND/LOCAL6.SMP"),
    LOCAL7("local7", "SOUND/LOCAL7.SMP"),
    LOCAL8("local8", "SOUND/LOCAL8.SMP"),
    MAINCPU("maincpu", "SOUND/MAINCPU.SMP"),
    MESSAGE("message", "SOUND/MESSAGE.SMP"),
    MESSAGES("messages", "SOUND/MESSAGES.SMP"),
    MINE("mine", "SOUND/MINE.SMP"),
    MINERSTA("minersta", "SOUND/MINERSTA.SMP"),
    MOON("moon", "SOUND/MOON.SMP"),
    MOVESHIP("moveship", "SOUND/MOVESHIP.SMP"),
    NOTHANKS("nothanks", "SOUND/NOTHANKS.SMP"),
    OKAY("okay", "SOUND/OKAY.SMP"),
    PILOTS("pilots", "SOUND/PILOTS.SMP"),
    PLALIEN("plalien", "SOUND/PLALIEN.SMP"),
    PLANET("planet", "SOUND/PLANET.SMP"),
    PLANETFO("planetfo", "SOUND/PLANETFO.SMP"),
    PLANETIN("planetin", "SOUND/PLANETIN.SMP"),
    PLUSEFUL("pluseful", "SOUND/PLUSEFUL.SMP"),
    PLYOUR("plyour", "SOUND/PLYOUR.SMP"),
    PRODUCTI("producti", "SOUND/PRODUCTI.SMP"),
    RESEARCH("research", "SOUND/RESEARCH.SMP"),
    RETREAT("retreat", "SOUND/RETREAT.SMP"),
    SAT1("sat1", "SOUND/SAT1.SMP"),
    SAT2("sat2", "SOUND/SAT2.SMP"),
    SAT3("sat3", "SOUND/SAT3.SMP"),
    SAT4("sat4", "SOUND/SAT4.SMP"),
    SATROBB1("satrobb1", "SOUND/SATROBB1.SMP"),
    SATROBB2("satrobb2", "SOUND/SATROBB2.SMP"),
    SATROBB3("satrobb3", "SOUND/SATROBB3.SMP"),
    SAVE("save", "SOUND/SAVE.SMP"),
    SELECT("select", "SOUND/SELECT.SMP"),
    SELECT1("select1", "SOUND/SELECT1.SMP"),
    SELECT2("select2", "SOUND/SELECT2.SMP"),
    SELECT3("select3", "SOUND/SELECT3.SMP"),
    STARMAP("starmap", "SOUND/STARMAP.SMP"),
    STARTDES("startdes", "SOUND/STARTDES.SMP"),
    SURFACE("surface", "SOUND/SURFACE.SMP"),
    TALK("talk", "SOUND/TALK.SMP"),
    TAXDEC("taxdec", "SOUND/TAXDEC.SMP"),
    TAXINC("taxinc", "SOUND/TAXINC.SMP"),
    TRACTOR("tractor", "SOUND/TRACTOR.SMP"),
    TRANSFER("transfer", "SOUND/TRANSFER.SMP"),
    UNITADD("unitadd", "SOUND/UNITADD.SMP"),
    WELCOME("welcome", "SOUND/WELCOME.SMP"),
    X("x", "SOUND/X.SMP"),
    ZOOMOUT("zoomout", "SOUND/ZOOMOUT.SMP");

    private static final List<UiSfxAsset> ALL = List.of(values());
    private static final Map<String, UiSfxAsset> BY_CUE_NAME = buildCueMap();

    private final String cueName;
    private final String canonicalRelativePath;

    UiSfxAsset(String cueName, String canonicalRelativePath) {
        this.cueName = cueName;
        this.canonicalRelativePath = canonicalRelativePath;
    }

    @Override
    public String canonicalRelativePath() {
        return canonicalRelativePath;
    }

    /** Returns the lowercase cue name (for example {@code "click-ok"}). */
    public String cueName() {
        return cueName;
    }

    /**
     * Looks up a UI sound effect by case-insensitive cue name (for example {@code "click-ok"}), returning empty for
     * null or blank input.
     */
    public static Optional<UiSfxAsset> fromCueName(String cueName) {
        if (cueName == null || cueName.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_CUE_NAME.get(cueName.trim().toLowerCase(Locale.ROOT)));
    }

    /** Returns all 92 admitted UI sound effect assets in declaration order. */
    public static List<UiSfxAsset> all() {
        return ALL;
    }

    private static Map<String, UiSfxAsset> buildCueMap() {
        var map = new HashMap<String, UiSfxAsset>(values().length * 2);
        for (UiSfxAsset asset : values()) {
            map.put(asset.cueName, asset);
        }
        return Map.copyOf(map);
    }
}
