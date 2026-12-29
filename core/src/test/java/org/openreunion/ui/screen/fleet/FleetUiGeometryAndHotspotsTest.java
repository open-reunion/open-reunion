package org.openreunion.ui.screen.fleet;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class FleetUiGeometryAndHotspotsTest {

    @Test
    @DisplayName("FleetInlineTextFilter accepts [A-Za-z0-9 ], overwrites tail slot at cap, and handles backspace")
    void inlineTextFilterSanitisesAndOverwritesFinalSlot() {
        assertThat(FleetInlineTextFilter.sanitise("Strike-1! OK?", FleetInlineTextFilter.MAX_CREATE_LENGTH))
                .isEqualTo("Strike1 OK");
        String full = "12345678901234";
        assertThat(FleetInlineTextFilter.appendChar(full, 'Z', FleetInlineTextFilter.MAX_CREATE_LENGTH))
                .isEqualTo("1234567890123Z");
        assertThat(FleetInlineTextFilter.appendChar(full, '!', FleetInlineTextFilter.MAX_CREATE_LENGTH))
                .isEqualTo(full);
        assertThat(FleetInlineTextFilter.backspace("AB")).isEqualTo("A");
        assertThat(FleetInlineTextFilter.backspace("")).isEmpty();
        assertThat(FleetInlineTextFilter.cursorX(135, 14, FleetInlineTextFilter.MAX_CREATE_LENGTH))
                .isEqualTo(135 + (13 * 6));
    }

    @Test
    @DisplayName(
            "FleetScreenHotspots gates Cargo Manifest planet column, Fleet Control Move/Transfer, Destination Picker zoom toolbar, and Disband button")
    void fleetScreenHotspotsEnforceToolbarAndHotspotGating() {
        assertThat(FleetScreenHotspots.isPlanetStoreVisible(FleetScreenHotspots.STATUS_DOCKED, true, true))
                .isTrue();
        assertThat(FleetScreenHotspots.isPlanetStoreVisible(FleetScreenHotspots.STATUS_ORBITING, true, true))
                .isFalse();
        assertThat(FleetScreenHotspots.isPlanetStoreVisible(FleetScreenHotspots.STATUS_DOCKED, false, true))
                .isFalse();
        assertThat(FleetScreenHotspots.isPlanetStoreVisible(FleetScreenHotspots.STATUS_DOCKED, true, false))
                .isFalse();
        assertThat(FleetScreenHotspots.cargoManifestHotspots(false, 3)).isEmpty();
        assertThat(FleetScreenHotspots.cargoManifestHotspots(true, 2)).hasSize((6 + 2) * 2);

        // Travelling Trade group: Control Panel hides viewport hotspot 1, enables Transfer 3, maps Move to change-dest
        // key.
        List<ScreenHotspot> transitHotspots =
                FleetScreenHotspots.fleetControlHotspots(FleetScreenHotspots.KIND_TRADE, 4, TextCatalogue.keyEcho());
        assertThat(transitHotspots).extracting(ScreenHotspot::logicalId).containsExactly(2, 3, 4, 5, 6);
        assertThat(transitHotspots.stream()
                        .filter(h -> h.logicalId() == 4)
                        .findFirst()
                        .orElseThrow()
                        .caption())
                .isEqualTo(TextKey.HOTSPOT_CHANGE_DEST.id());

        // Destination Picker system vs zoomed toolbars.
        assertThat(FleetScreenHotspots.destinationPickerToolbar(false).commandAt(0))
                .contains(ToolbarCommand.ABORT_MOVE);
        assertThat(FleetScreenHotspots.destinationPickerToolbar(true))
                .isEqualTo(ToolbarSlots.of(ToolbarCommand.ABORT_MOVE, ToolbarCommand.ZOOM_OUT));
        assertThat(FleetScreenHotspots.starMapZoomedFleetToolbar(true))
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.BACK_TO_MAIN, ToolbarCommand.ZOOM_OUT, ToolbarCommand.MOVE_UNITS));
        assertThat(FleetScreenHotspots.starMapZoomedFleetToolbar(false))
                .isEqualTo(ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN, ToolbarCommand.ZOOM_OUT));

        // Group Composition disband button shown ONLY when docked, mobile, and manuallyDisbandable.
        assertThat(FleetScreenHotspots.groupCompositionToolbar(false, FleetScreenHotspots.KIND_ARMY, 1, true)
                        .contains(ToolbarCommand.DISBAND_UNIT))
                .isTrue();
        assertThat(FleetScreenHotspots.groupCompositionToolbar(false, FleetScreenHotspots.KIND_ARMY, 1, false)
                        .contains(ToolbarCommand.DISBAND_UNIT))
                .isFalse();
        assertThat(FleetScreenHotspots.groupCompositionToolbar(true, FleetScreenHotspots.KIND_ARMY, 1, true)
                        .contains(ToolbarCommand.DISBAND_UNIT))
                .isFalse();
        assertThat(FleetScreenHotspots.fleetControlToolbar(
                                FleetScreenHotspots.KIND_TRADE, FleetScreenHotspots.STATUS_ORBITING, false, true, true)
                        .presentCommands())
                .contains(ToolbarCommand.ADD_MINER_STATION, ToolbarCommand.COLONISATION);
        assertThat(FleetScreenHotspots.fleetControlToolbar(
                                FleetScreenHotspots.KIND_TRADE,
                                FleetScreenHotspots.STATUS_ORBITING,
                                false,
                                false,
                                false)
                        .contains(ToolbarCommand.COLONISATION))
                .isFalse();

        // Automated trade routes UI gating on Ship Info, Fleet Control, Group Composition, Destination Picker, and
        // Read-Only Route Inspector.
        assertThat(FleetScreenHotspots.shipInfoToolbar(true, true, true, FleetScreenHotspots.KIND_TRADE, 1, true, true)
                        .contains(ToolbarCommand.ROUTE))
                .isTrue();
        assertThat(FleetScreenHotspots.shipInfoToolbar(true, true, true, FleetScreenHotspots.KIND_TRADE, 1, false, true)
                        .contains(ToolbarCommand.ROUTE))
                .isFalse();
        assertThat(FleetScreenHotspots.shipInfoToolbar(true, true, true, FleetScreenHotspots.KIND_TRADE, 1, true, false)
                        .contains(ToolbarCommand.ROUTE))
                .isFalse();
        assertThat(FleetScreenHotspots.shipInfoToolbar(true, false, true, FleetScreenHotspots.KIND_ARMY, 7, true, true)
                        .contains(ToolbarCommand.ROUTE))
                .isFalse();

        assertThat(FleetScreenHotspots.fleetControlToolbar(
                                FleetScreenHotspots.KIND_TRADE,
                                1,
                                false,
                                false,
                                false,
                                false,
                                false,
                                false,
                                false,
                                true)
                        .contains(ToolbarCommand.ROUTE))
                .isTrue();
        assertThat(FleetScreenHotspots.fleetControlToolbar(
                                FleetScreenHotspots.KIND_ARMY, 1, false, false, false, false, false, false, false, true)
                        .contains(ToolbarCommand.ROUTE))
                .isFalse();

        ToolbarSlots grpAddDocked = FleetScreenHotspots.groupCompositionToolbar(
                false, FleetScreenHotspots.KIND_TRADE, 1, false, true, false);
        assertThat(grpAddDocked)
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.SHIP_INFO,
                        ToolbarCommand.CONTROL_PANEL,
                        ToolbarCommand.TRANSFER,
                        ToolbarCommand.ROUTE_ADD,
                        ToolbarCommand.BODY_GALACTIC_MAP,
                        ToolbarCommand.PLANET_MAIN));
        assertThat(FleetScreenHotspots.groupCompositionToolbar(
                        false, FleetScreenHotspots.KIND_TRADE, 2, false, true, true))
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.SHIP_INFO,
                        ToolbarCommand.CONTROL_PANEL,
                        ToolbarCommand.TRANSFER,
                        ToolbarCommand.ROUTE_DELETE,
                        ToolbarCommand.BODY_GALACTIC_MAP,
                        ToolbarCommand.PLANET_MAIN));
        assertThat(FleetScreenHotspots.groupCompositionToolbar(
                        false, FleetScreenHotspots.KIND_TRADE, 1, true, false, false))
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.SHIP_INFO,
                        ToolbarCommand.CONTROL_PANEL,
                        ToolbarCommand.TRANSFER,
                        ToolbarCommand.BODY_GALACTIC_MAP,
                        ToolbarCommand.PLANET_MAIN,
                        ToolbarCommand.DISBAND_UNIT));
        assertThat(FleetScreenHotspots.groupCompositionToolbar(
                                true, FleetScreenHotspots.KIND_TRADE, 7, false, true, false)
                        .presentCommands())
                .doesNotContain(ToolbarCommand.ROUTE_ADD, ToolbarCommand.ROUTE_DELETE);
        assertThat(FleetScreenHotspots.groupCompositionToolbar(
                                false, FleetScreenHotspots.KIND_CARRIER, 2, false, true, false)
                        .presentCommands())
                .doesNotContain(ToolbarCommand.ROUTE_ADD, ToolbarCommand.ROUTE_DELETE);
        ToolbarSlots grpAddFlying = FleetScreenHotspots.groupCompositionToolbar(
                false, FleetScreenHotspots.KIND_TRADE, 4, false, true, false);
        assertThat(grpAddFlying)
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.SHIP_INFO,
                        ToolbarCommand.CONTROL_PANEL,
                        ToolbarCommand.TRANSFER,
                        ToolbarCommand.ROUTE_ADD));
        ToolbarSlots grpDelDisband =
                FleetScreenHotspots.groupCompositionToolbar(false, FleetScreenHotspots.KIND_TRADE, 1, true, true, true);
        assertThat(grpDelDisband)
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.SHIP_INFO,
                        ToolbarCommand.CONTROL_PANEL,
                        ToolbarCommand.TRANSFER,
                        ToolbarCommand.ROUTE_DELETE,
                        ToolbarCommand.BODY_GALACTIC_MAP,
                        ToolbarCommand.PLANET_MAIN,
                        ToolbarCommand.DISBAND_UNIT));
        assertThat(FleetScreenHotspots.groupCompositionToolbar(
                                false, FleetScreenHotspots.KIND_ARMY, 1, false, true, false)
                        .presentCommands())
                .doesNotContain(ToolbarCommand.ROUTE_ADD, ToolbarCommand.ROUTE_DELETE);

        assertThat(FleetScreenHotspots.destinationPickerToolbar(false, true, 0))
                .isEqualTo(ToolbarSlots.of(ToolbarCommand.ABORT_MOVE));
        assertThat(FleetScreenHotspots.destinationPickerToolbar(false, true, 1))
                .isEqualTo(ToolbarSlots.of(ToolbarCommand.ABORT_MOVE, ToolbarCommand.ROUTE_UNDO));
        assertThat(FleetScreenHotspots.destinationPickerToolbar(false, true, 2))
                .isEqualTo(
                        ToolbarSlots.of(ToolbarCommand.ABORT_MOVE, ToolbarCommand.ROUTE_UNDO, ToolbarCommand.ROUTE_OK));
        assertThat(FleetScreenHotspots.destinationPickerToolbar(true, true, 2))
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.ABORT_MOVE,
                        ToolbarCommand.ROUTE_UNDO,
                        ToolbarCommand.ROUTE_OK,
                        ToolbarCommand.ZOOM_OUT));

        assertThat(FleetScreenHotspots.tradeRouteInspectorToolbar())
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.SHIP_INFO,
                        ToolbarCommand.CONTROL_PANEL,
                        ToolbarCommand.GROUP));
        assertThat(FleetScreenHotspots.tradeRouteInspectorHotspots(false, false))
                .isEmpty();
        assertThat(FleetScreenHotspots.tradeRouteInspectorHotspots(true, true))
                .extracting(ScreenHotspot::logicalId)
                .containsExactly(1, 2);
    }
}
