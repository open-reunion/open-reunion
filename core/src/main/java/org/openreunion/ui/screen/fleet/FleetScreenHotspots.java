package org.openreunion.ui.screen.fleet;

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
 * Pure {@code 320x200} hotspot geometry and {@code 12}-slot toolbar builders for Ship Info, Fleet Control, Cargo
 * Manifest, Destination Picker, New Fleet Group, Group Composition, and Read-Only Trade Route Inspector.
 */
public final class FleetScreenHotspots {
    public static final int KIND_ARMY = 1;
    public static final int KIND_TRADE = 2;
    public static final int KIND_PIRATE = 3;
    public static final int KIND_CARRIER = 4;

    public static final int STATUS_DOCKED = 1;
    public static final int STATUS_ORBITING = 2;
    public static final int STATUS_PLANET_FORCE = 7;

    public static final int CARGO_ORE_ROW_COUNT = 6;
    public static final int CARGO_MAX_ITEM_ROWS = 13;

    private FleetScreenHotspots() {}

    /**
     * Builds Ship Info toolbar, appending {@link ToolbarCommand#ROUTE} when {@code tradeRoutesEnabled} is active in
     * mobile mode with at least one Trade group.
     */
    public static ToolbarSlots shipInfoToolbar(
            boolean fleetAccess,
            boolean mobileMode,
            boolean hasSelectedGroup,
            int kindNumber,
            int statusCode,
            boolean tradeRoutesEnabled,
            boolean hasAnyMobileTradeFleet) {
        ToolbarSlots.Builder cmds = ToolbarSlots.builder().add(ToolbarCommand.BACK_TO_MAIN);
        if (!hasSelectedGroup) {
            if (fleetAccess && mobileMode) {
                cmds.add(ToolbarCommand.NEW_UNIT);
            }
            if (tradeRoutesEnabled && mobileMode && hasAnyMobileTradeFleet) {
                cmds.add(ToolbarCommand.ROUTE);
            }
            return cmds.build();
        }
        if (mobileMode) {
            cmds.add(ToolbarCommand.CONTROL_PANEL);
        }
        cmds.add(ToolbarCommand.GROUP);
        if (fleetAccess && mobileMode) {
            cmds.add(ToolbarCommand.NEW_UNIT);
        }
        if (kindNumber == KIND_TRADE || kindNumber == KIND_PIRATE) {
            cmds.add(ToolbarCommand.TRANSFER);
        }
        if (isStationaryOrLocal(statusCode)) {
            cmds.add(ToolbarCommand.PLANET_MAIN);
        }
        if (tradeRoutesEnabled && mobileMode && hasAnyMobileTradeFleet) {
            cmds.add(ToolbarCommand.ROUTE);
        }
        return cmds.build();
    }

    /** Returns Ship Info hotspots: Change mode ({@code 1}), icon slots ({@code 3..34}), and names ({@code 35..}). */
    public static List<ScreenHotspot> shipInfoHotspots(
            int shownGroupCount, List<String> names, TextCatalogue catalogue) {
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(catalogue, "catalogue");
        int count = Math.clamp(shownGroupCount, 0, 32);
        var out = new ArrayList<ScreenHotspot>(1 + 32 + count);
        out.add(new ScreenHotspot(
                1, PackedHitRect.of(0, 188, 200, 12), catalogue.get(TextKey.HOTSPOT_CHANGE_MODE), 0, true));
        for (int i = 1; i <= 32; i++) {
            int x = ((i - 1) / 8) * 48;
            int y = (((i - 1) % 8) * 16) + 60;
            String caption = i <= count && i - 1 < names.size() && names.get(i - 1) != null ? names.get(i - 1) : "";
            out.add(new ScreenHotspot(i + 2, PackedHitRect.of(x, y, 16, 17), caption, 0, false));
        }
        for (int i = 1; i <= count; i++) {
            int x = (((i - 1) / 8) * 48) + 17;
            int y = (((i - 1) % 8) * 16) + 60;
            String caption = i - 1 < names.size() && names.get(i - 1) != null ? names.get(i - 1) : "";
            out.add(new ScreenHotspot(i + 34, PackedHitRect.of(x, y, 32, 17), caption, 0, false));
        }
        return List.copyOf(out);
    }

    /**
     * Builds Fleet Control toolbar from fleet kind, operational status, stock satellite gate, miner station deployment
     * gate, and colonisation eligibility.
     */
    public static ToolbarSlots fleetControlToolbar(
            int kindNumber,
            int statusCode,
            boolean canAddStockSatellite,
            boolean canAddMinerStation,
            boolean canColonise) {
        return fleetControlToolbar(
                kindNumber,
                statusCode,
                canAddStockSatellite,
                false,
                false,
                false,
                false,
                canAddMinerStation,
                canColonise);
    }

    /**
     * Builds Fleet Control toolbar from fleet kind, operational status, stock/carried satellite gates, miner station
     * deployment gate, and colonisation eligibility.
     */
    public static ToolbarSlots fleetControlToolbar(
            int kindNumber,
            int statusCode,
            boolean canAddStockSatellite,
            boolean canAddCarriedSatellite,
            boolean canAddSpySatellite,
            boolean canAddSpyShip,
            boolean canAddSolarSatellite,
            boolean canAddMinerStation,
            boolean canColonise) {
        return fleetControlToolbar(
                kindNumber,
                statusCode,
                canAddStockSatellite,
                canAddCarriedSatellite,
                canAddSpySatellite,
                canAddSpyShip,
                canAddSolarSatellite,
                canAddMinerStation,
                canColonise,
                false);
    }

    /**
     * Builds Fleet Control toolbar with optional {@link ToolbarCommand#ROUTE} button for Trade fleets when
     * {@code tradeRoutesEnabled} is true.
     */
    public static ToolbarSlots fleetControlToolbar(
            int kindNumber,
            int statusCode,
            boolean canAddStockSatellite,
            boolean canAddCarriedSatellite,
            boolean canAddSpySatellite,
            boolean canAddSpyShip,
            boolean canAddSolarSatellite,
            boolean canAddMinerStation,
            boolean canColonise,
            boolean tradeRoutesEnabled) {
        ToolbarSlots.Builder cmds = ToolbarSlots.builder()
                .add(ToolbarCommand.BACK_TO_MAIN)
                .add(ToolbarCommand.SHIP_INFO)
                .add(ToolbarCommand.GROUP);
        if (kindNumber == KIND_TRADE || kindNumber == KIND_PIRATE) {
            cmds.add(ToolbarCommand.TRANSFER);
        }
        if (statusCode == STATUS_DOCKED || statusCode == STATUS_ORBITING) {
            cmds.add(ToolbarCommand.BODY_GALACTIC_MAP);
            cmds.add(ToolbarCommand.PLANET_MAIN);
            cmds.appendBodyActionTail(
                    canAddStockSatellite,
                    canAddCarriedSatellite,
                    canAddSpySatellite,
                    canAddSpyShip,
                    canAddSolarSatellite,
                    canAddMinerStation,
                    canColonise);
        }
        if (tradeRoutesEnabled && kindNumber == KIND_TRADE) {
            cmds.add(ToolbarCommand.ROUTE);
        }
        return cmds.build();
    }

    /** Returns Fleet Control interactive cockpit hotspots ({@code 1..6}, omitting {@code 1} while travelling). */
    public static List<ScreenHotspot> fleetControlHotspots(int kindNumber, int statusCode, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        var out = new ArrayList<ScreenHotspot>(6);
        if (statusCode <= STATUS_ORBITING) {
            out.add(new ScreenHotspot(
                    1, PackedHitRect.of(0, 49, 320, 87), catalogue.get(TextKey.HOTSPOT_PLANET_MAIN), 0, true));
        }
        TextKey launchKey = switch (statusCode) {
            case STATUS_DOCKED -> TextKey.HOTSPOT_LAUNCH;
            case STATUS_ORBITING -> TextKey.HOTSPOT_DOCKING;
            default -> TextKey.HOTSPOT_NO_EFFECT;
        };
        out.add(new ScreenHotspot(2, PackedHitRect.of(0, 149, 71, 51), catalogue.get(launchKey), 0, true));
        if (kindNumber == KIND_TRADE || kindNumber == KIND_PIRATE) {
            out.add(new ScreenHotspot(
                    3, PackedHitRect.of(77, 141, 42, 40), catalogue.get(TextKey.HOTSPOT_TRANSFER), 0, true));
        }
        TextKey moveKey = switch (statusCode) {
            case STATUS_DOCKED -> TextKey.HOTSPOT_NO_EFFECT;
            case STATUS_ORBITING -> TextKey.HOTSPOT_MOVE;
            default -> TextKey.HOTSPOT_CHANGE_DEST;
        };
        out.add(new ScreenHotspot(4, PackedHitRect.of(131, 137, 59, 63), catalogue.get(moveKey), 0, true));
        out.add(new ScreenHotspot(
                5, PackedHitRect.of(202, 145, 41, 39), catalogue.get(TextKey.HOTSPOT_SHIPS), 0, true));
        out.add(new ScreenHotspot(
                6, PackedHitRect.of(255, 153, 65, 47), catalogue.get(TextKey.HOTSPOT_GROUP), 0, true));
        return List.copyOf(out);
    }

    /** Returns Cargo Manifest fixed toolbar. */
    public static ToolbarSlots cargoManifestToolbar() {
        return ToolbarSlots.of(
                ToolbarCommand.BACK_TO_MAIN,
                ToolbarCommand.SHIP_INFO,
                ToolbarCommand.CONTROL_PANEL,
                ToolbarCommand.GROUP);
    }

    /**
     * Returns whether planet stores and cargo-transfer hotspots are shown/enabled: only when docked at a player-owned
     * body hosting either a colony or active mining droids.
     */
    public static boolean isPlanetStoreVisible(
            int statusCode, boolean playerOwnedBody, boolean hasColonyOrActiveDroids) {
        return statusCode == STATUS_DOCKED && playerOwnedBody && hasColonyOrActiveDroids;
    }

    /** Returns Cargo Manifest transfer arrow hotspots using {@link TextCatalogue#keyEcho()}. */
    public static List<ScreenHotspot> cargoManifestHotspots(boolean planetStoreVisible, int itemRowCount) {
        return cargoManifestHotspots(planetStoreVisible, itemRowCount, TextCatalogue.keyEcho());
    }

    /** Returns Cargo Manifest transfer arrow hotspots when docked at an owned colony/mine, else empty. */
    public static List<ScreenHotspot> cargoManifestHotspots(
            boolean planetStoreVisible, int itemRowCount, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        if (!planetStoreVisible) {
            return List.of();
        }
        String toPlanet = catalogue.get(TextKey.HOTSPOT_TRANSFER_TO_PLANET);
        String toShip = catalogue.get(TextKey.HOTSPOT_TRANSFER_TO_SHIP);
        int rowCount = CARGO_ORE_ROW_COUNT + Math.clamp(itemRowCount, 0, CARGO_MAX_ITEM_ROWS);
        var out = new ArrayList<ScreenHotspot>(rowCount * 2);
        for (int i = 1; i <= rowCount; i++) {
            out.add(new ScreenHotspot(i, PackedHitRect.of(68, (i * 8) + 53, 16, 7), toPlanet, 0, false));
        }
        for (int i = 1; i <= rowCount; i++) {
            out.add(new ScreenHotspot(i + 19, PackedHitRect.of(235, (i * 8) + 53, 16, 7), toShip, 0, false));
        }
        return List.copyOf(out);
    }

    /** Returns Star Map zoomed toolbar with optional {@link ToolbarCommand#MOVE_UNITS} when a fleet is selected. */
    public static ToolbarSlots starMapZoomedFleetToolbar(boolean mobileFleetSelected) {
        if (mobileFleetSelected) {
            return ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN, ToolbarCommand.ZOOM_OUT, ToolbarCommand.MOVE_UNITS);
        }
        return ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN, ToolbarCommand.ZOOM_OUT);
    }

    /** Returns Destination Picker toolbar in system view and with zoom out when zoomed in. */
    public static ToolbarSlots destinationPickerToolbar(boolean zoomedIntoPlanet) {
        return destinationPickerToolbar(zoomedIntoPlanet, false, 0);
    }

    /**
     * Returns Destination Picker toolbar for manual travel or trade-route creation (adding undo once {@code >= 1} stops
     * and accept once {@code >= 2} stops are drafted).
     */
    public static ToolbarSlots destinationPickerToolbar(
            boolean zoomedIntoPlanet, boolean routeBuilderMode, int draftStopCount) {
        if (!routeBuilderMode) {
            if (zoomedIntoPlanet) {
                return ToolbarSlots.of(ToolbarCommand.ABORT_MOVE, ToolbarCommand.ZOOM_OUT);
            }
            return ToolbarSlots.of(ToolbarCommand.ABORT_MOVE);
        }
        ToolbarSlots.Builder cmds = ToolbarSlots.builder().add(ToolbarCommand.ABORT_MOVE);
        if (draftStopCount >= 1) {
            cmds.add(ToolbarCommand.ROUTE_UNDO);
        }
        if (draftStopCount >= 2) {
            cmds.add(ToolbarCommand.ROUTE_OK);
        }
        if (zoomedIntoPlanet) {
            cmds.add(ToolbarCommand.ZOOM_OUT);
        }
        return cmds.build();
    }

    /** Returns New Fleet Group toolbar (create confirm, abort). */
    public static ToolbarSlots newFleetGroupToolbar() {
        return ToolbarSlots.of(ToolbarCommand.OK_CREATE_IT, ToolbarCommand.ABORT);
    }

    /** Returns New Fleet Group hotspots ({@code 1}: Change name, {@code 2}: Change type). */
    public static List<ScreenHotspot> newFleetGroupHotspots(TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        return List.of(
                new ScreenHotspot(
                        1, PackedHitRect.of(132, 91, 93, 13), catalogue.get(TextKey.HOTSPOT_CHANGE_NAME), 0, true),
                new ScreenHotspot(
                        2, PackedHitRect.of(132, 117, 93, 11), catalogue.get(TextKey.HOTSPOT_CHANGE_TYPE), 0, true));
    }

    /** Builds Group Composition toolbar matching mode, fleet kind, status, and disband gate. */
    public static ToolbarSlots groupCompositionToolbar(
            boolean planetForceMode, int kindNumber, int statusCode, boolean manuallyDisbandable) {
        return groupCompositionToolbar(planetForceMode, kindNumber, statusCode, manuallyDisbandable, false, false);
    }

    /**
     * Builds Group Composition toolbar, placing {@link ToolbarCommand#ROUTE_ADD} or {@link ToolbarCommand#ROUTE_DELETE}
     * in the fifth toolbar position for mobile Trade groups when {@code tradeRoutesEnabled} is true.
     */
    public static ToolbarSlots groupCompositionToolbar(
            boolean planetForceMode,
            int kindNumber,
            int statusCode,
            boolean manuallyDisbandable,
            boolean tradeRoutesEnabled,
            boolean hasActiveTradeRoute) {
        ToolbarSlots.Builder cmds =
                ToolbarSlots.builder().add(ToolbarCommand.BACK_TO_MAIN).add(ToolbarCommand.SHIP_INFO);
        if (!planetForceMode) {
            cmds.add(ToolbarCommand.CONTROL_PANEL);
        }
        if (kindNumber == KIND_TRADE || kindNumber == KIND_PIRATE) {
            cmds.add(ToolbarCommand.TRANSFER);
        }
        if (tradeRoutesEnabled && !planetForceMode && kindNumber == KIND_TRADE) {
            cmds.add(hasActiveTradeRoute ? ToolbarCommand.ROUTE_DELETE : ToolbarCommand.ROUTE_ADD);
        }
        if (isStationaryOrLocal(statusCode)) {
            cmds.add(ToolbarCommand.BODY_GALACTIC_MAP);
            cmds.add(ToolbarCommand.PLANET_MAIN);
        }
        if (!planetForceMode && statusCode == STATUS_DOCKED && manuallyDisbandable) {
            cmds.add(ToolbarCommand.DISBAND_UNIT);
        }
        return cmds.build();
    }

    /** Returns Read-Only Trade Route Inspector fixed toolbar. */
    public static ToolbarSlots tradeRouteInspectorToolbar() {
        return ToolbarSlots.of(
                ToolbarCommand.BACK_TO_MAIN,
                ToolbarCommand.SHIP_INFO,
                ToolbarCommand.CONTROL_PANEL,
                ToolbarCommand.GROUP);
    }

    /** Returns Read-Only Trade Route Inspector navigation hotspots using {@link TextCatalogue#keyEcho()}. */
    public static List<ScreenHotspot> tradeRouteInspectorHotspots(boolean hasPrev, boolean hasNext) {
        return tradeRouteInspectorHotspots(hasPrev, hasNext, TextCatalogue.keyEcho());
    }

    /** Returns Read-Only Trade Route Inspector navigation hotspots ({@code 1}: prev, {@code 2}: next). */
    public static List<ScreenHotspot> tradeRouteInspectorHotspots(
            boolean hasPrev, boolean hasNext, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        var out = new ArrayList<ScreenHotspot>(2);
        if (hasPrev) {
            out.add(new ScreenHotspot(
                    1, PackedHitRect.of(7, 53, 14, 12), catalogue.get(TextKey.HOTSPOT_PREV_GROUP), 0, true));
        }
        if (hasNext) {
            out.add(new ScreenHotspot(
                    2, PackedHitRect.of(129, 53, 13, 12), catalogue.get(TextKey.HOTSPOT_NEXT_GROUP), 0, true));
        }
        return List.copyOf(out);
    }

    /**
     * Returns Group Composition hotspots: inline rename ({@code 1}), group arrows ({@code 2, 3}), category page arrows
     * ({@code 5, 6}), editable ship count slots ({@code 8..11}), and editable weapon slots ({@code 13..32}).
     */
    public static List<ScreenHotspot> groupCompositionHotspots(
            boolean planetForceMode,
            boolean canChangeSlots,
            boolean atHomePlanet,
            List<String> unitCaptions,
            List<Boolean> unitUsableRemote,
            List<String> weaponCaptions,
            List<Boolean> weaponUsableRemote,
            TextCatalogue catalogue) {
        Objects.requireNonNull(unitCaptions, "unitCaptions");
        Objects.requireNonNull(unitUsableRemote, "unitUsableRemote");
        Objects.requireNonNull(weaponCaptions, "weaponCaptions");
        Objects.requireNonNull(weaponUsableRemote, "weaponUsableRemote");
        Objects.requireNonNull(catalogue, "catalogue");
        var out = new ArrayList<ScreenHotspot>(25);
        out.add(new ScreenHotspot(
                1, PackedHitRect.of(21, 53, 108, 12), catalogue.get(TextKey.HOTSPOT_CHANGE_NAME), 0, true));
        if (!planetForceMode) {
            out.add(new ScreenHotspot(
                    2, PackedHitRect.of(7, 53, 14, 12), catalogue.get(TextKey.HOTSPOT_PREV_GROUP), 0, true));
            out.add(new ScreenHotspot(
                    3, PackedHitRect.of(129, 53, 13, 12), catalogue.get(TextKey.HOTSPOT_NEXT_GROUP), 0, true));
        }
        out.add(new ScreenHotspot(
                5, PackedHitRect.of(291, 84, 28, 35), catalogue.get(TextKey.HOTSPOT_PAGE_UP), 0, true));
        out.add(new ScreenHotspot(
                6, PackedHitRect.of(291, 121, 28, 35), catalogue.get(TextKey.HOTSPOT_PAGE_DOWN), 0, true));
        if (!canChangeSlots) {
            return List.copyOf(out);
        }
        int shipRows = Math.min(4, unitCaptions.size());
        int weaponCols = Math.min(4, weaponCaptions.size());
        for (int s = 0; s < shipRows; s++) {
            String cap = unitCaptions.get(s);
            boolean remote = s < unitUsableRemote.size() && Boolean.TRUE.equals(unitUsableRemote.get(s));
            if (cap != null && !cap.isEmpty() && (atHomePlanet || remote)) {
                out.add(new ScreenHotspot(8 + s, PackedHitRect.of(106, (s * 10) + 108, 26, 9), cap, 0, false));
            }
        }
        for (int s = 0; s < shipRows; s++) {
            for (int w = 0; w < weaponCols; w++) {
                String wCap = weaponCaptions.get(w);
                boolean remote = w < weaponUsableRemote.size() && Boolean.TRUE.equals(weaponUsableRemote.get(w));
                if (wCap != null && !wCap.isEmpty() && (atHomePlanet || remote)) {
                    int id = 13 + (s * 5) + w;
                    out.add(new ScreenHotspot(
                            id, PackedHitRect.of((w * 38) + 143, (s * 10) + 108, 33, 9), wCap, 0, false));
                }
            }
        }
        return List.copyOf(out);
    }

    private static boolean isStationaryOrLocal(int statusCode) {
        return statusCode == STATUS_DOCKED || statusCode == STATUS_ORBITING || statusCode == STATUS_PLANET_FORCE;
    }
}
