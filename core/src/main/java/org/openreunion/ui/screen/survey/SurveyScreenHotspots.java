package org.openreunion.ui.screen.survey;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.ui.hit.PackedHitRect;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Pure {@code 320x200} hotspot geometry and {@code 12}-slot toolbar tables for Research-Design, Info-Buy, Star Map,
 * Planet Info satellite deployment, Messages Log, and Credits.
 */
public final class SurveyScreenHotspots {
    public static final int RESEARCH_SLOT_COUNT = 35;

    private SurveyScreenHotspots() {}

    /** Returns Research-Design 2-slot static toolbar. */
    public static ToolbarSlots researchToolbar() {
        return ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN, ToolbarCommand.INFO_BUY);
    }

    /**
     * Returns the 35 invention slots ({@code 1..35}) arranged in {@code 5} columns by {@code 7} rows on
     * {@code RESEARCH.PIC}.
     */
    public static List<ScreenHotspot> researchHotspots(String[] captions35, boolean[] available35) {
        Objects.requireNonNull(captions35, "captions35");
        Objects.requireNonNull(available35, "available35");
        var out = new ArrayList<ScreenHotspot>(RESEARCH_SLOT_COUNT);
        for (int j = 1; j <= RESEARCH_SLOT_COUNT; j++) {
            int row = (j - 1) / 5;
            int col = (j - 1) % 5;
            int x = col == 0 ? 0 : (col * 32) - 2;
            int y = (row * 16) + 52;
            boolean avail = (j - 1) < available35.length && available35[j - 1];
            String cap = avail && (j - 1) < captions35.length && captions35[j - 1] != null ? captions35[j - 1] : "";
            out.add(new ScreenHotspot(j, PackedHitRect.of(x, y, 32, 16), cap, 0, true));
        }
        return List.copyOf(out);
    }

    /** Returns Info-Buy 3D toolbar. */
    public static ToolbarSlots infoBuyToolbar() {
        return ToolbarSlots.of(
                ToolbarCommand.BACK_TO_MAIN,
                ToolbarCommand.RESEARCH_DESIGN,
                ToolbarCommand.BUY_ITEM,
                ToolbarCommand.SELECT,
                ToolbarCommand.PROJECT_UP,
                ToolbarCommand.PROJECT_DOWN);
    }

    /** Returns Info-Buy 3D hotspots ({@code 1}: Picture/Info toggle, {@code 2}: Select). */
    public static List<ScreenHotspot> infoBuyHotspots(boolean showingPicture, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        TextKey toggleKey = showingPicture ? TextKey.HOTSPOT_SEE_INFO : TextKey.HOTSPOT_SEE_PICTURE;
        return List.of(
                new ScreenHotspot(1, PackedHitRect.of(129, 49, 190, 127), catalogue.get(toggleKey), 0, true),
                new ScreenHotspot(
                        2, PackedHitRect.of(0, 49, 128, 127), catalogue.get(TextKey.HOTSPOT_SELECT), 0, true));
    }

    /** Returns Info-Buy Select List toolbar. */
    public static ToolbarSlots infoBuySelectToolbar() {
        return ToolbarSlots.of(
                ToolbarCommand.BACK_TO_MAIN,
                ToolbarCommand.RESEARCH_DESIGN,
                ToolbarCommand.BUY_ITEM,
                ToolbarCommand.SELECT_OFF,
                ToolbarCommand.PROJECT_UP,
                ToolbarCommand.PROJECT_DOWN);
    }

    /** Returns Info-Buy Select List hotspots using {@link TextCatalogue#keyEcho()}. */
    public static List<ScreenHotspot> infoBuySelectHotspots(boolean showingPicture) {
        return infoBuySelectHotspots(showingPicture, TextCatalogue.keyEcho());
    }

    /** Returns Info-Buy Select List 6 hotspots (right toggle, list panel, 4 scroll corners). */
    public static List<ScreenHotspot> infoBuySelectHotspots(boolean showingPicture, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        TextKey toggleKey = showingPicture ? TextKey.HOTSPOT_SEE_INFO : TextKey.HOTSPOT_SEE_PICTURE;
        String scrollUp = catalogue.get(TextKey.HOTSPOT_SCROLL_UP);
        String scrollDown = catalogue.get(TextKey.HOTSPOT_SCROLL_DOWN);
        return List.of(
                new ScreenHotspot(1, PackedHitRect.of(129, 49, 190, 127), catalogue.get(toggleKey), 0, true),
                new ScreenHotspot(2, PackedHitRect.of(12, 49, 104, 128), "", 0, false),
                new ScreenHotspot(3, PackedHitRect.of(0, 49, 11, 18), scrollUp, 0, false),
                new ScreenHotspot(4, PackedHitRect.of(114, 49, 12, 18), scrollUp, 0, false),
                new ScreenHotspot(5, PackedHitRect.of(0, 158, 11, 18), scrollDown, 0, false),
                new ScreenHotspot(6, PackedHitRect.of(114, 158, 12, 18), scrollDown, 0, false));
    }

    /** Returns Buy Item Quantity Editor toolbar. */
    public static ToolbarSlots buyEditorToolbar() {
        return ToolbarSlots.of(
                ToolbarCommand.ADD_TEN,
                ToolbarCommand.ADD_ONE,
                ToolbarCommand.MINUS_ONE,
                ToolbarCommand.MINUS_TEN,
                ToolbarCommand.OK_BUY,
                ToolbarCommand.CANCEL_BUY);
    }

    /** Returns Galactic / System Star Map system-view toolbar. */
    public static ToolbarSlots starMapSystemToolbar() {
        return ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN);
    }

    /** Returns Galactic / System Star Map zoomed planet toolbar. */
    public static ToolbarSlots starMapZoomedToolbar() {
        return starMapZoomedToolbar(false, false, false);
    }

    /**
     * Returns Galactic / System Star Map zoomed planet toolbar including contextual attack, move units, and ground war
     * buttons.
     */
    public static ToolbarSlots starMapZoomedToolbar(boolean canAttack, boolean canMoveUnits, boolean canGroundWar) {
        ToolbarSlots.Builder cmds =
                ToolbarSlots.builder().add(ToolbarCommand.BACK_TO_MAIN).add(ToolbarCommand.ZOOM_OUT);
        if (canAttack) {
            cmds.add(ToolbarCommand.ATTACK);
        }
        if (canMoveUnits) {
            cmds.add(ToolbarCommand.MOVE_UNITS);
        }
        if (canGroundWar) {
            cmds.add(ToolbarCommand.GROUND_WAR);
        }
        return cmds.build();
    }

    /**
     * Returns Planet Information toolbar including optional Control Panel return, Miner Station deployment, and
     * Colonisation when eligible.
     */
    public static ToolbarSlots planetInfoToolbar(
            boolean ownColony,
            boolean canAddSatellite,
            boolean fromFleetControl,
            boolean canAddMinerStation,
            boolean canColonise) {
        return planetInfoToolbar(
                ownColony,
                canAddSatellite,
                false,
                false,
                false,
                false,
                fromFleetControl,
                canAddMinerStation,
                canColonise);
    }

    /**
     * Returns Planet Information toolbar including optional Control Panel, carried satellites, Miner Station, and
     * Colonisation when eligible.
     */
    public static ToolbarSlots planetInfoToolbar(
            boolean ownColony,
            boolean canAddStockSatellite,
            boolean canAddCarriedSatellite,
            boolean canAddSpySatellite,
            boolean canAddSpyShip,
            boolean canAddSolarSatellite,
            boolean fromFleetControl,
            boolean canAddMinerStation,
            boolean canColonise) {
        ToolbarSlots.Builder cmds = ToolbarSlots.builder()
                .add(ToolbarCommand.BACK_TO_MAIN)
                .add(ToolbarCommand.BODY_GALACTIC_MAP)
                .add(ToolbarCommand.PLANET_MAIN);
        if (fromFleetControl) {
            cmds.add(ToolbarCommand.CONTROL_PANEL);
        }
        if (ownColony) {
            cmds.add(ToolbarCommand.INCREASE_TAX);
            cmds.add(ToolbarCommand.DECREASE_TAX);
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

    /** Returns single-slot back toolbar shared by Messages Log and Credits. */
    public static ToolbarSlots singleBackToolbar() {
        return ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN);
    }

    /** Returns empty screen-body hotspot list (Messages Log, Buy Qty Editor, Credits). */
    public static List<ScreenHotspot> emptyHotspots() {
        return List.of();
    }

    /**
     * Builds system selector tab hotspots ({@code 1..8}) when hyperdrive/scanner access is unlocked on Star Map,
     * skipping blank/unrevealed slots while keeping fixed row alignment.
     */
    public static List<ScreenHotspot> starMapSystemTabs(List<String> systemNames) {
        Objects.requireNonNull(systemNames, "systemNames");
        var out = new ArrayList<ScreenHotspot>(Math.min(8, systemNames.size()));
        for (int k = 1; k <= Math.min(8, systemNames.size()); k++) {
            String caption = systemNames.get(k - 1);
            if (caption != null && !caption.isBlank()) {
                out.add(new ScreenHotspot(k, PackedHitRect.of(256, 49 + ((k - 1) * 19), 64, 19), caption, 0, true));
            }
        }
        return List.copyOf(out);
    }

    /**
     * Builds Star Map and Destination Picker hotspots uniformly from Z-ordered {@code placements}, adding system tabs
     * when {@code systemNames} is non-empty and reversing placements so frontmost near/centre bodies win overlap tests.
     */
    public static List<ScreenHotspot> starMapHotspotsInHitOrder(
            List<StarMapBodyPlacement> placements, List<String> systemNames) {
        Objects.requireNonNull(placements, "placements");
        Objects.requireNonNull(systemNames, "systemNames");
        var out = new ArrayList<ScreenHotspot>(placements.size() + systemNames.size());
        if (!systemNames.isEmpty()) {
            out.addAll(starMapSystemTabs(systemNames));
        }
        for (int i = placements.size() - 1; i >= 0; i--) {
            out.add(placements.get(i).toHotspot());
        }
        return List.copyOf(out);
    }

    /** Positioned star-map body record pairing 1-based logical hotspot ID with its bounds and cursor. */
    public record StarMapBodyPlacement(
            String bodyId, int logicalId, int x, int y, int size, boolean farPass, String caption) {
        public ScreenHotspot toHotspot() {
            return new ScreenHotspot(logicalId, PackedHitRect.of(x, y, size, size), caption, 5, false);
        }
    }
}
