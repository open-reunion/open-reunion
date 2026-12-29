package org.openreunion.ui.screen.colony;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.ui.hit.PackedHitRect;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/** Pure {@code 320x200} hotspot geometry and {@code 12}-slot toolbar tables for opening and colony screens. */
public final class ColonyScreenHotspots {
    /** Command Room advisor slot metadata linking seat coordinates with display priority. */
    public record CommandRoomAdvisorSlot(
            int staffKind, PackedHitRect bounds, TextKey defaultRoleKey, int spriteDestX, int spriteDestY) {
        public CommandRoomAdvisorSlot {
            Objects.requireNonNull(bounds, "bounds");
            Objects.requireNonNull(defaultRoleKey, "defaultRoleKey");
        }
    }

    private record StaticConsoleSpec(int logicalId, PackedHitRect bounds, TextKey captionKey) {}

    public static final List<CommandRoomAdvisorSlot> COMMAND_ROOM_ADVISORS = List.of(
            new CommandRoomAdvisorSlot(1, PackedHitRect.of(245, 103, 50, 97), TextKey.HOTSPOT_ROLE_PILOT, 245, 103),
            new CommandRoomAdvisorSlot(2, PackedHitRect.of(200, 100, 46, 65), TextKey.HOTSPOT_ROLE_BUILDER, 200, 100),
            new CommandRoomAdvisorSlot(3, PackedHitRect.of(77, 87, 57, 84), TextKey.HOTSPOT_ROLE_FIGHTER, 77, 87),
            new CommandRoomAdvisorSlot(4, PackedHitRect.of(43, 105, 49, 95), TextKey.HOTSPOT_ROLE_DEVELOPER, 43, 105));

    private static final List<StaticConsoleSpec> COMMAND_ROOM_CONSOLES = List.of(
            new StaticConsoleSpec(5, PackedHitRect.of(42, 71, 38, 60), TextKey.HOTSPOT_RESEARCH_DESIGN),
            new StaticConsoleSpec(6, PackedHitRect.of(0, 71, 42, 79), TextKey.HOTSPOT_MESSAGE),
            new StaticConsoleSpec(7, PackedHitRect.of(163, 49, 30, 54), TextKey.HOTSPOT_COMMANDERS),
            new StaticConsoleSpec(8, PackedHitRect.of(255, 49, 65, 88), TextKey.HOTSPOT_INFO_BUY),
            new StaticConsoleSpec(9, PackedHitRect.of(0, 49, 80, 22), TextKey.HOTSPOT_STARMAP),
            new StaticConsoleSpec(10, PackedHitRect.of(81, 49, 48, 49), TextKey.HOTSPOT_SPACE_LOCAL),
            new StaticConsoleSpec(11, PackedHitRect.of(194, 49, 53, 82), TextKey.HOTSPOT_SHIP_INFO),
            new StaticConsoleSpec(12, PackedHitRect.of(73, 157, 190, 43), TextKey.HOTSPOT_PLANET_MAIN));

    private ColonyScreenHotspots() {}

    /** Returns the two full-height click halves on Hero Selection ({@code CHOISE.PIC}). */
    public static List<ScreenHotspot> heroSelectionHotspots() {
        return List.of(
                new ScreenHotspot(1, PackedHitRect.of(0, 0, 160, 200), "", 0, true),
                new ScreenHotspot(2, PackedHitRect.of(160, 0, 160, 200), "", 0, true));
    }

    /** Returns Command Room static 12-slot toolbar (Page 1 & Page 2). */
    public static ToolbarSlots commandRoomToolbar() {
        return ToolbarSlots.of(
                ToolbarCommand.INFO_BUY,
                ToolbarCommand.RESEARCH_DESIGN,
                ToolbarCommand.SHIP_INFO,
                ToolbarCommand.GALACTIC_MAP,
                ToolbarCommand.PLANET_MAIN,
                ToolbarCommand.MESSAGES,
                ToolbarCommand.COMMANDERS,
                ToolbarCommand.SPACE_LOCAL,
                ToolbarCommand.MAIN_COMPUTER,
                ToolbarCommand.DISK_OPERATIONS);
    }

    /** Builds priority-ordered Command Room hotspots using {@link TextCatalogue#keyEcho()} for default labels. */
    public static List<ScreenHotspot> commandRoomHotspots(boolean[] visibleByKind1To4, String[] captionByKind1To4) {
        return commandRoomHotspots(visibleByKind1To4, captionByKind1To4, TextCatalogue.keyEcho());
    }

    /**
     * Builds priority-ordered Command Room hotspots placing visible seated staff slots ahead of consoles {@code 5..12}.
     */
    public static List<ScreenHotspot> commandRoomHotspots(
            boolean[] visibleByKind1To4, String[] captionByKind1To4, TextCatalogue catalogue) {
        Objects.requireNonNull(visibleByKind1To4, "visibleByKind1To4");
        Objects.requireNonNull(captionByKind1To4, "captionByKind1To4");
        Objects.requireNonNull(catalogue, "catalogue");
        var out = new ArrayList<ScreenHotspot>(12);
        for (int i = 0; i < COMMAND_ROOM_ADVISORS.size(); i++) {
            int kind = i + 1;
            if (visibleByKind1To4.length > i && visibleByKind1To4[i]) {
                CommandRoomAdvisorSlot slot = COMMAND_ROOM_ADVISORS.get(i);
                String name = captionByKind1To4.length > i && captionByKind1To4[i] != null
                        ? captionByKind1To4[i]
                        : catalogue.get(slot.defaultRoleKey());
                out.add(new ScreenHotspot(kind, slot.bounds(), name, 0, true));
            }
        }
        for (StaticConsoleSpec console : COMMAND_ROOM_CONSOLES) {
            out.add(new ScreenHotspot(
                    console.logicalId(), console.bounds(), catalogue.get(console.captionKey()), 0, true));
        }
        return List.copyOf(out);
    }

    /** Returns Commanders / Hiring 12-slot toolbar. */
    public static ToolbarSlots commandersToolbar() {
        return ToolbarSlots.of(
                ToolbarCommand.BACK_TO_MAIN,
                ToolbarCommand.PILOTS,
                ToolbarCommand.BUILDERS,
                ToolbarCommand.FIGHTERS,
                ToolbarCommand.DEVELOPERS,
                ToolbarCommand.HIRE_MAN);
    }

    /** Returns the 3 candidate selection hotspots ({@code 1..3}) on Commanders / Hiring. */
    public static List<ScreenHotspot> commandersHotspots(String c1, String c2, String c3) {
        return List.of(
                new ScreenHotspot(1, PackedHitRect.of(5, 50, 99, 109), Objects.requireNonNullElse(c1, ""), 0, true),
                new ScreenHotspot(2, PackedHitRect.of(110, 50, 99, 109), Objects.requireNonNullElse(c2, ""), 0, true),
                new ScreenHotspot(3, PackedHitRect.of(216, 50, 99, 109), Objects.requireNonNullElse(c3, ""), 0, true));
    }

    /** Returns Advisor Dialogue 12-slot toolbar with optional returnable Disk in Slot 2. */
    public static ToolbarSlots advisorToolbar(boolean returnableDiskEnabled) {
        if (returnableDiskEnabled) {
            return ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN, ToolbarCommand.DISK_OPERATIONS);
        }
        return ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN);
    }

    /** Returns Advisor Dialogue single menu-drag hotspot ({@code 1}). */
    public static List<ScreenHotspot> advisorHotspots(TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        return List.of(new ScreenHotspot(
                1, PackedHitRect.of(112, 92, 96, 45), catalogue.get(TextKey.HOTSPOT_TALKING), 0, false));
    }

    /** Returns Colony Surface 12-slot toolbar with optional Miner Station deployment command. */
    public static ToolbarSlots surfaceToolbar(boolean ownColony, boolean canAddMinerStation) {
        return surfaceToolbar(ownColony, false, canAddMinerStation);
    }

    /**
     * Returns Colony Surface 12-slot toolbar including optional Control Panel return when entered from Fleet Control
     * and Miner Station deployment when available.
     */
    public static ToolbarSlots surfaceToolbar(boolean ownColony, boolean fromFleetControl, boolean canAddMinerStation) {
        return surfaceToolbar(ownColony, fromFleetControl, canAddMinerStation, false);
    }

    /**
     * Returns Colony Surface 12-slot toolbar including optional Control Panel return, Miner Station deployment, and
     * Colonisation when eligible.
     */
    public static ToolbarSlots surfaceToolbar(
            boolean ownColony, boolean fromFleetControl, boolean canAddMinerStation, boolean canColonise) {
        return surfaceToolbar(
                ownColony, fromFleetControl, false, false, false, false, false, canAddMinerStation, canColonise);
    }

    /**
     * Returns Colony Surface 12-slot toolbar including Control Panel, carried satellites, Miner Station, and
     * Colonisation when eligible.
     */
    public static ToolbarSlots surfaceToolbar(
            boolean ownColony,
            boolean fromFleetControl,
            boolean canAddStockSatellite,
            boolean canAddCarriedSatellite,
            boolean canAddSpySatellite,
            boolean canAddSpyShip,
            boolean canAddSolarSatellite,
            boolean canAddMinerStation,
            boolean canColonise) {
        ToolbarSlots.Builder cmds = ToolbarSlots.builder()
                .add(ToolbarCommand.BACK_TO_MAIN)
                .add(ToolbarCommand.BODY_GALACTIC_MAP)
                .add(ToolbarCommand.PLANET_INFO)
                .add(ToolbarCommand.SPACEPORT);
        if (ownColony) {
            cmds.add(ToolbarCommand.PLANET_FORCES);
        }
        if (fromFleetControl) {
            cmds.add(ToolbarCommand.CONTROL_PANEL);
        }
        cmds.appendBodyActionTail(
                canAddStockSatellite,
                canAddCarriedSatellite,
                canAddSpySatellite,
                canAddSpyShip,
                canAddSolarSatellite,
                canAddMinerStation,
                canColonise);
        return cmds.build();
    }

    /** Returns Colonisation toolbar (build confirm, abort). */
    public static ToolbarSlots colonisationToolbar() {
        return ToolbarSlots.of(ToolbarCommand.OK_BUILD_IT, ToolbarCommand.ABORT);
    }

    /** Returns Colonisation hotspots {@code 1..9} using {@link TextCatalogue#keyEcho()} for portrait/arrow captions. */
    public static List<ScreenHotspot> colonisationHotspots(List<String> starterCaptions) {
        return colonisationHotspots(starterCaptions, TextCatalogue.keyEcho());
    }

    /**
     * Returns Colonisation hotspots {@code 1..9}: portrait/arrows ({@code 1..3}) plus six starter slots ({@code 4..9}).
     */
    public static List<ScreenHotspot> colonisationHotspots(List<String> starterCaptions, TextCatalogue catalogue) {
        Objects.requireNonNull(starterCaptions, "starterCaptions");
        Objects.requireNonNull(catalogue, "catalogue");
        if (starterCaptions.size() != 6) {
            throw new IllegalArgumentException(
                    "Colonisation starter captions require 6 entries, got " + starterCaptions.size());
        }
        return List.of(
                new ScreenHotspot(
                        1, PackedHitRect.of(267, 54, 48, 48), catalogue.get(TextKey.HOTSPOT_CHANGE_PEOPLE), 0, true),
                new ScreenHotspot(
                        2, PackedHitRect.of(267, 105, 23, 11), catalogue.get(TextKey.HOTSPOT_PREV_PEOPLE), 0, true),
                new ScreenHotspot(
                        3, PackedHitRect.of(291, 105, 23, 11), catalogue.get(TextKey.HOTSPOT_NEXT_PEOPLE), 0, true),
                new ScreenHotspot(
                        4, PackedHitRect.of(6, 130, 64, 64), Objects.requireNonNull(starterCaptions.get(0)), 0, true),
                new ScreenHotspot(
                        5, PackedHitRect.of(74, 130, 32, 32), Objects.requireNonNull(starterCaptions.get(1)), 0, true),
                new ScreenHotspot(
                        6, PackedHitRect.of(110, 130, 64, 64), Objects.requireNonNull(starterCaptions.get(2)), 0, true),
                new ScreenHotspot(
                        7, PackedHitRect.of(178, 130, 48, 48), Objects.requireNonNull(starterCaptions.get(3)), 0, true),
                new ScreenHotspot(
                        8, PackedHitRect.of(230, 130, 48, 48), Objects.requireNonNull(starterCaptions.get(4)), 0, true),
                new ScreenHotspot(
                        9,
                        PackedHitRect.of(282, 130, 32, 32),
                        Objects.requireNonNull(starterCaptions.get(5)),
                        0,
                        true));
    }

    /** Returns Colony Surface active map-mode hotspots {@code 1..11}. */
    public static List<ScreenHotspot> surfaceMapHotspots(boolean buildable, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        String noEffect = catalogue.get(TextKey.HOTSPOT_NO_EFFECT);
        String upCap = buildable ? catalogue.get(TextKey.HOTSPOT_INVENTION_UP) : noEffect;
        String downCap = buildable ? catalogue.get(TextKey.HOTSPOT_INVENTION_DOWN) : noEffect;
        String infoCap = buildable ? catalogue.get(TextKey.HOTSPOT_INVENTION_INFO) : noEffect;
        String buildCap = buildable ? catalogue.get(TextKey.HOTSPOT_BUILD) : "";
        return List.of(
                new ScreenHotspot(
                        1, PackedHitRect.of(93, 53, 224, 144), catalogue.get(TextKey.HOTSPOT_TERRAIN), 0, false),
                new ScreenHotspot(2, PackedHitRect.of(0, 138, 89, 62), catalogue.get(TextKey.HOTSPOT_RADAR), 0, false),
                new ScreenHotspot(3, PackedHitRect.of(0, 64, 11, 32), upCap, 0, true),
                new ScreenHotspot(4, PackedHitRect.of(0, 97, 11, 32), downCap, 0, true),
                new ScreenHotspot(5, PackedHitRect.of(12, 66, 77, 59), infoCap, 0, true),
                new ScreenHotspot(6, PackedHitRect.of(89, 53, 4, 144), catalogue.get(TextKey.HOTSPOT_LEFT), 1, false),
                new ScreenHotspot(7, PackedHitRect.of(317, 53, 3, 144), catalogue.get(TextKey.HOTSPOT_RIGHT), 2, false),
                new ScreenHotspot(8, PackedHitRect.of(93, 49, 224, 4), catalogue.get(TextKey.HOTSPOT_UP), 3, false),
                new ScreenHotspot(9, PackedHitRect.of(93, 197, 224, 3), catalogue.get(TextKey.HOTSPOT_DOWN), 4, false),
                new ScreenHotspot(10, PackedHitRect.of(0, 50, 44, 13), buildCap, 0, true),
                new ScreenHotspot(
                        11, PackedHitRect.of(45, 50, 44, 13), catalogue.get(TextKey.HOTSPOT_DESTROY), 0, true));
    }

    /** Returns Colony Surface info-mode hotspots ({@code 4} in Mode 3, {@code 2} in Mode 4). */
    public static List<ScreenHotspot> surfaceInfoHotspots(boolean includeArrows, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        String seeSurface = catalogue.get(TextKey.HOTSPOT_SEE_SURFACE);
        if (!includeArrows) {
            return List.of(
                    new ScreenHotspot(1, PackedHitRect.of(90, 49, 230, 151), seeSurface, 0, true),
                    new ScreenHotspot(2, PackedHitRect.of(12, 66, 77, 59), seeSurface, 0, true));
        }
        return List.of(
                new ScreenHotspot(1, PackedHitRect.of(90, 49, 230, 151), seeSurface, 0, true),
                new ScreenHotspot(2, PackedHitRect.of(12, 66, 77, 59), seeSurface, 0, true),
                new ScreenHotspot(
                        3, PackedHitRect.of(0, 64, 11, 32), catalogue.get(TextKey.HOTSPOT_INVENTION_UP), 0, true),
                new ScreenHotspot(
                        4, PackedHitRect.of(0, 97, 11, 32), catalogue.get(TextKey.HOTSPOT_INVENTION_DOWN), 0, true));
    }

    /** Returns Planet Information Mode 0 hotspots ({@code 1..3}, excluding extra non-original overlays). */
    public static List<ScreenHotspot> planetInfoMode0Hotspots(TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        return List.of(
                new ScreenHotspot(
                        1, PackedHitRect.of(0, 49, 57, 47), catalogue.get(TextKey.HOTSPOT_SEE_OWNER_INFO), 0, true),
                new ScreenHotspot(2, PackedHitRect.of(0, 97, 57, 47), catalogue.get(TextKey.HOTSPOT_SHIPS), 0, true),
                new ScreenHotspot(
                        3, PackedHitRect.of(0, 145, 96, 55), catalogue.get(TextKey.HOTSPOT_SEE_SURFACE), 0, true));
    }

    /** Returns Planet Information Mode 1 / Mode 3 full-viewport return hotspot. */
    public static List<ScreenHotspot> planetInfoReturnHotspots(TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        return List.of(new ScreenHotspot(
                1, PackedHitRect.of(0, 49, 320, 151), catalogue.get(TextKey.HOTSPOT_SEE_PLANET_INFO), 0, true));
    }

    /** Returns Mine / Miner Droid 12-slot toolbar. */
    public static ToolbarSlots minerToolbar() {
        return ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN, ToolbarCommand.PLANET_MAIN, ToolbarCommand.ADD_DROIDS);
    }

    /** Returns Mine / Miner Droid return hotspot. */
    public static List<ScreenHotspot> minerHotspots(TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        return List.of(new ScreenHotspot(
                1, PackedHitRect.of(0, 49, 320, 151), catalogue.get(TextKey.HOTSPOT_BACK_TO_SURFACE), 0, true));
    }

    /** Returns Space Local Bar 12-slot toolbar. */
    public static ToolbarSlots spaceLocalBarToolbar() {
        return ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN);
    }

    /**
     * Returns Space Local Bar active patron hotspots ({@code 1..10}), excluding permanently inactive slot {@code 8}.
     */
    public static List<ScreenHotspot> spaceLocalBarHotspots(boolean[] patronVisible1To10, String[] patronNames1To10) {
        Objects.requireNonNull(patronVisible1To10, "patronVisible1To10");
        Objects.requireNonNull(patronNames1To10, "patronNames1To10");
        PackedHitRect[] rects = new PackedHitRect[] {
            PackedHitRect.of(281, 60, 38, 140),
            PackedHitRect.of(236, 89, 45, 93),
            PackedHitRect.of(258, 61, 28, 97),
            PackedHitRect.of(0, 129, 73, 71),
            PackedHitRect.of(75, 131, 92, 69),
            PackedHitRect.of(31, 77, 55, 69),
            PackedHitRect.of(163, 82, 56, 118),
            null, // slot 8 is permanently state 1 (cleared)
            PackedHitRect.of(106, 54, 69, 68),
            PackedHitRect.of(199, 50, 40, 36)
        };
        var out = new ArrayList<ScreenHotspot>(10);
        for (int i = 0; i < rects.length; i++) {
            if (rects[i] != null && patronVisible1To10.length > i && patronVisible1To10[i]) {
                String name = patronNames1To10.length > i && patronNames1To10[i] != null ? patronNames1To10[i] : "";
                out.add(new ScreenHotspot(i + 1, rects[i], name, 0, true));
            }
        }
        return List.copyOf(out);
    }

    /** Returns Bar Dialogue 12-slot toolbar (Disk when settled unreplied menu, empty on locked reply). */
    public static ToolbarSlots spaceLocalDialogueToolbar(boolean returnableDiskEnabled) {
        if (returnableDiskEnabled) {
            return ToolbarSlots.of(ToolbarCommand.DISK_OPERATIONS);
        }
        return ToolbarSlots.empty();
    }

    /** Returns Bar Dialogue talking hotspot. */
    public static List<ScreenHotspot> spaceLocalDialogueHotspots(boolean replied, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        return List.of(new ScreenHotspot(
                1, PackedHitRect.of(6, 134, 210, 63), catalogue.get(TextKey.HOTSPOT_TALKING), 0, replied));
    }

    /** Returns Alien Talk 12-slot toolbar (Disk when settled, empty on unsettled state). */
    public static ToolbarSlots alienTalkToolbar(boolean returnableDiskEnabled) {
        if (returnableDiskEnabled) {
            return ToolbarSlots.of(ToolbarCommand.DISK_OPERATIONS);
        }
        return ToolbarSlots.empty();
    }

    /** Returns Alien Talk talking hotspot ({@code 1}) using {@link TextCatalogue#keyEcho()}. */
    public static List<ScreenHotspot> alienTalkHotspots(boolean lockedReply) {
        return alienTalkHotspots(lockedReply, TextCatalogue.keyEcho());
    }

    /** Returns Alien Talk talking hotspot ({@code 1}). */
    public static List<ScreenHotspot> alienTalkHotspots(boolean lockedReply, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        return List.of(new ScreenHotspot(
                1, PackedHitRect.of(6, 134, 210, 63), catalogue.get(TextKey.HOTSPOT_TALKING), 0, lockedReply));
    }

    /** Returns Alien Cutscene full-screen dismissal hotspot ({@code 1}). */
    public static List<ScreenHotspot> alienSceneHotspots() {
        return List.of(new ScreenHotspot(1, PackedHitRect.of(0, 0, 320, 200), "", 0, true));
    }

    /** Returns Main Computer 4-slot toolbar. */
    public static ToolbarSlots mainComputerToolbar() {
        return ToolbarSlots.of(
                ToolbarCommand.BACK_TO_MAIN,
                ToolbarCommand.YOUR_PLANETS,
                ToolbarCommand.USEFUL_PLANETS,
                ToolbarCommand.ALIEN_PLANETS);
    }

    /** Returns Main Computer scrollbar hotspot ({@code 1}). */
    public static List<ScreenHotspot> mainComputerHotspots(TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        return List.of(new ScreenHotspot(
                1, PackedHitRect.of(308, 55, 12, 140), catalogue.get(TextKey.HOTSPOT_SCROLL_BAR), 0, false));
    }

    /** Returns Space Battle staging single-slot toolbar (retreat). */
    public static ToolbarSlots spaceCombatToolbar() {
        return ToolbarSlots.of(ToolbarCommand.RETREAT);
    }

    /** Returns empty screen-body hotspot list for Space Battle staging. */
    public static List<ScreenHotspot> spaceCombatHotspots() {
        return List.of();
    }

    /** Returns Space Battle end summary single-slot toolbar (end battle). */
    public static ToolbarSlots spaceCombatResultToolbar() {
        return ToolbarSlots.of(ToolbarCommand.END_BATTLE);
    }

    /** Returns empty screen-body hotspot list for Space Battle end summary. */
    public static List<ScreenHotspot> spaceCombatResultHotspots() {
        return List.of();
    }

    /**
     * Returns Ground Forces Deployment 12-slot toolbar, keeping cancel attack offensive-only and showing unit-add
     * buttons only for types present in available forces.
     */
    public static ToolbarSlots groundAssignmentToolbar(
            boolean playerAttack, boolean hasTrooper, boolean hasTank, boolean hasAircraft, boolean hasMissile) {
        ToolbarSlots.Builder cmds = ToolbarSlots.builder().add(ToolbarCommand.OK_ATTACK);
        if (playerAttack) {
            cmds.add(ToolbarCommand.CANCEL_ATTACK);
        }
        if (hasTrooper) {
            cmds.add(ToolbarCommand.ADD_TROOPER);
        }
        if (hasTank) {
            cmds.add(ToolbarCommand.ADD_TANK);
        }
        if (hasAircraft) {
            cmds.add(ToolbarCommand.ADD_AIRCRAFT);
        }
        if (hasMissile) {
            cmds.add(ToolbarCommand.ADD_MISSILE);
        }
        return cmds.build();
    }

    /** Returns Ground Forces Deployment 40 hotspots ({@code 1..20} remove slot, {@code 21..40} adjust pool). */
    public static List<ScreenHotspot> groundAssignmentHotspots(TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        String removeCap = catalogue.get(TextKey.HOTSPOT_REMOVE_UNIT);
        String adjustCap = catalogue.get(TextKey.HOTSPOT_ADJUST_UNITS);
        var out = new ArrayList<ScreenHotspot>(40);
        for (int k = 0; k < 20; k++) {
            int col = (k % 4) * 77;
            int y = (k / 4) * 23 + 56;
            out.add(new ScreenHotspot(k + 1, PackedHitRect.of(col + 10, y, 18, 16), removeCap, 0, true));
        }
        for (int k = 0; k < 20; k++) {
            int col = (k % 4) * 77;
            int y = (k / 4) * 23 + 56;
            out.add(new ScreenHotspot(k + 21, PackedHitRect.of(col + 51, y, 30, 16), adjustCap, 0, false));
        }
        return List.copyOf(out);
    }

    /** Returns Ground Battle single-slot toolbar (retreat). */
    public static ToolbarSlots groundCombatToolbar() {
        return ToolbarSlots.of(ToolbarCommand.GROUND_RETREAT);
    }

    /** Returns Ground Battle tactical hotspots ({@code 1..4}). */
    public static List<ScreenHotspot> groundCombatHotspots(int orderCursorId, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        int cursor = orderCursorId == 5 ? 5 : 0;
        return List.of(
                new ScreenHotspot(1, PackedHitRect.of(64, 52, 256, 144), "", cursor, false),
                new ScreenHotspot(
                        2, PackedHitRect.of(0, 168, 64, 16), catalogue.get(TextKey.HOTSPOT_MOVE), cursor, true),
                new ScreenHotspot(
                        3, PackedHitRect.of(0, 184, 64, 16), catalogue.get(TextKey.HOTSPOT_ATTACK), cursor, true),
                new ScreenHotspot(4, PackedHitRect.of(0, 0, 0, 0), "", 0, false));
    }

    /** Returns Ground Battle end summary single-slot toolbar (end battle). */
    public static ToolbarSlots groundCombatResultToolbar() {
        return ToolbarSlots.of(ToolbarCommand.END_BATTLE);
    }

    /** Returns empty screen-body hotspot list for Ground Battle end summary. */
    public static List<ScreenHotspot> groundCombatResultHotspots() {
        return List.of();
    }

    /** Returns empty toolbar for Defeat Ending. */
    public static ToolbarSlots defeatEndingToolbar() {
        return ToolbarSlots.empty();
    }

    /** Returns empty hotspot list for Defeat Ending. */
    public static List<ScreenHotspot> defeatEndingHotspots() {
        return List.of();
    }

    /** Returns empty toolbar for Victory Ending. */
    public static ToolbarSlots victoryEndingToolbar() {
        return ToolbarSlots.empty();
    }

    /** Returns empty hotspot list for Victory Ending. */
    public static List<ScreenHotspot> victoryEndingHotspots() {
        return List.of();
    }

    /** Returns Disk Operations 12-slot toolbar for in-game or entry-menu context. */
    public static ToolbarSlots diskToolbar(boolean inGame) {
        return diskToolbar(inGame, false);
    }

    /**
     * Returns Disk Operations toolbar, leaving slot 4 empty instead of Game Credits when entered from a suspended
     * interaction dialogue.
     */
    public static ToolbarSlots diskToolbar(boolean inGame, boolean suspendedInteraction) {
        if (!inGame) {
            return ToolbarSlots.of(ToolbarCommand.LOAD, ToolbarCommand.EXIT_TO_DOS);
        }
        if (suspendedInteraction) {
            return ToolbarSlots.builder()
                    .add(ToolbarCommand.BACK_TO_MAIN)
                    .add(ToolbarCommand.LOAD)
                    .add(ToolbarCommand.SAVE)
                    .skip()
                    .add(ToolbarCommand.EXIT_TO_DOS)
                    .build();
        }
        return ToolbarSlots.of(
                ToolbarCommand.BACK_TO_MAIN,
                ToolbarCommand.LOAD,
                ToolbarCommand.SAVE,
                ToolbarCommand.GAME_CREDITS,
                ToolbarCommand.EXIT_TO_DOS);
    }

    /** Returns Disk Operations hotspots {@code 1..8} (deck buttons + CRT save slot well). */
    public static List<ScreenHotspot> diskHotspots(boolean autosaveEnabled, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        PackedHitRect slotRect =
                autosaveEnabled ? PackedHitRect.of(11, 58, 130, 117) : PackedHitRect.of(11, 64, 130, 108);
        return List.of(
                new ScreenHotspot(
                        1, PackedHitRect.of(273, 155, 16, 13), catalogue.get(TextKey.HOTSPOT_MUSIC_1), 0, true),
                new ScreenHotspot(
                        2, PackedHitRect.of(290, 155, 16, 13), catalogue.get(TextKey.HOTSPOT_MUSIC_2), 0, true),
                new ScreenHotspot(
                        3, PackedHitRect.of(273, 169, 34, 13), catalogue.get(TextKey.HOTSPOT_STOP_MUSIC), 0, true),
                new ScreenHotspot(
                        4, PackedHitRect.of(273, 183, 34, 13), catalogue.get(TextKey.HOTSPOT_EFFECTS_TOGGLE), 0, true),
                new ScreenHotspot(5, slotRect, catalogue.get(TextKey.HOTSPOT_SELECT_SLOT), 0, false),
                new ScreenHotspot(
                        6, PackedHitRect.of(217, 183, 23, 13), catalogue.get(TextKey.HOTSPOT_FM_MUSIC), 0, true),
                new ScreenHotspot(
                        7, PackedHitRect.of(242, 183, 23, 13), catalogue.get(TextKey.HOTSPOT_MOD_MUSIC), 0, true),
                new ScreenHotspot(
                        8, PackedHitRect.of(167, 183, 23, 13), catalogue.get(TextKey.HOTSPOT_DSP_TOGGLE), 0, true));
    }
}
