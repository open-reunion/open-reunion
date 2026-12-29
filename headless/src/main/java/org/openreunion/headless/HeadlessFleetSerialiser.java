package org.openreunion.headless;

import static org.openreunion.headless.HeadlessProjectionSupport.wireScreenName;

import java.util.List;
import java.util.Map;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.UnitClass;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.LocalForceView;

/** Serialises {@link LocalForceView} and {@link FleetRosterView} projections into headless JSONL DTOs. */
final class HeadlessFleetSerialiser {
    private HeadlessFleetSerialiser() {}

    static LocalForceDto toLocalForceDto(LocalForceView force) {
        return new LocalForceDto(
                force.id(),
                force.bodyId(),
                force.name(),
                force.capacityThousands(),
                force.units(),
                force.weapons(),
                force.items());
    }

    static FleetRosterDto toFleetRosterDto(FleetRosterView fleets) {
        NewFleetEditorDto editor = fleets.newFleetEditor() instanceof NewFleetEditorView.Open open
                ? new NewFleetEditorDto(open.name(), open.kind())
                : null;
        DestinationPickerDto picker = fleets.destinationPicker() instanceof DestinationPickerView.Open open
                ? new DestinationPickerDto(open.fleetId(), wireScreenName(open.returnScreen()), open.mode())
                : null;
        var playerFleetDtos = fleets.playerFleets().stream()
                .map(HeadlessFleetSerialiser::toPlayerFleetDto)
                .toList();
        return new FleetRosterDto(
                fleets.fleetAccess(),
                fleets.groupKindPermissions(),
                fleets.activeListMode(),
                fleets.selectedMobileFleetId(),
                fleets.selectedPlanetForceId(),
                playerFleetDtos,
                editor,
                picker,
                fleets.groupRenameActive());
    }

    private static PlayerFleetDto toPlayerFleetDto(PlayerFleetView pf) {
        TradeRouteAssignmentDto routeDto = pf.tradeRoute() instanceof TradeRouteAssignment.Active activeRoute
                ? new TradeRouteAssignmentDto(
                        activeRoute.stopBodyIds(),
                        activeRoute.currentStopIndex(),
                        activeRoute.resumePickupIndex(),
                        activeRoute.phase().name(),
                        activeRoute.dwellHours(),
                        activeRoute.hubFullAlertArmed())
                : null;
        return new PlayerFleetDto(
                pf.id(),
                pf.name(),
                pf.kind(),
                pf.kind().kindNumber(),
                pf.status(),
                pf.status().statusCode(),
                pf.targetBodyId(),
                pf.targetSystemId(),
                pf.systemStarTarget(),
                pf.justPerformedHyperspaceJump(),
                pf.leg1Work(),
                pf.jumpWork(),
                pf.leg2Work(),
                pf.estimatedRemainingHours(),
                pf.slots(),
                pf.cargoOres(),
                pf.cargoItems(),
                pf.cargoCapacityTonnes(),
                pf.usedCargoSpaceTonnes(),
                pf.hasFlightCapableShip(),
                pf.manuallyDisbandable(),
                routeDto);
    }

    record FleetRosterDto(
            boolean fleetAccess,
            List<Boolean> groupKindPermissions,
            FleetListMode activeListMode,
            String selectedMobileFleetId,
            String selectedPlanetForceId,
            List<PlayerFleetDto> playerFleets,
            NewFleetEditorDto newFleetEditor,
            DestinationPickerDto destinationPicker,
            boolean groupRenameActive) {}

    record PlayerFleetDto(
            String id,
            String name,
            FleetKind kind,
            int kindNumber,
            FleetStatus status,
            int statusCode,
            String targetBodyId,
            String targetSystemId,
            boolean systemStarTarget,
            boolean justPerformedHyperspaceJump,
            int leg1Work,
            int jumpWork,
            int leg2Work,
            int estimatedRemainingHours,
            List<FleetSlotRowView> slots,
            CampaignResources cargoOres,
            List<Integer> cargoItems,
            long cargoCapacityTonnes,
            long usedCargoSpaceTonnes,
            boolean hasFlightCapableShip,
            boolean manuallyDisbandable,
            TradeRouteAssignmentDto tradeRoute) {}

    record TradeRouteAssignmentDto(
            List<String> stopBodyIds,
            int currentStopIndex,
            int resumePickupIndex,
            String phase,
            int dwellHours,
            boolean hubFullAlertArmed) {}

    record NewFleetEditorDto(String name, FleetKind kind) {}

    record DestinationPickerDto(String fleetId, String returnScreen, DestinationPickerMode mode) {}

    record LocalForceDto(
            String id,
            String bodyId,
            String name,
            int capacityThousands,
            Map<UnitClass, Integer> units,
            Map<UnitClass, List<Integer>> weapons,
            List<Integer> items) {}
}
