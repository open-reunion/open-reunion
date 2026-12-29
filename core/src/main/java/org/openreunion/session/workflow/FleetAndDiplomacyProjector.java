package org.openreunion.session.workflow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.diplomacy.catalogue.AlienTalkCatalogue;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.FleetEquipmentTables;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.politics.Politics;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.DiplomacyView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.DiplomacyView.VisibleForeignFleetView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.StarMapView;

/** Pure read-only projector for player fleets, diplomacy, visible foreign fleets, interactions, and Star Map state. */
final class FleetAndDiplomacyProjector {
    private FleetAndDiplomacyProjector() {}

    static StarMapView projectStarMap(
            String selectedStarMapSystemId,
            List<String> knownStarMapSystemIds,
            Map<SystemId, SystemKnowledge> systemKnowledge,
            boolean antaresDestroyed) {
        var systemKnowledgeStrings = new LinkedHashMap<String, SystemKnowledge>(systemKnowledge.size());
        systemKnowledge.forEach((sysId, status) -> systemKnowledgeStrings.put(sysId.value(), status));
        return new StarMapView(
                selectedStarMapSystemId, knownStarMapSystemIds, systemKnowledgeStrings, antaresDestroyed);
    }

    static DiplomacyView projectDiplomacy(
            DefinitionCatalogue catalogue,
            Politics politics,
            Forces forces,
            LinkedHashSet<BodyRef.Planet> zoomedVisibleBasePlanets,
            SettledInteraction interaction,
            int activeAlienScene) {
        return new DiplomacyView(
                projectContactedFactions(politics),
                projectVisibleForeignFleets(catalogue, politics, forces, zoomedVisibleBasePlanets),
                projectInteraction(interaction),
                activeAlienScene);
    }

    static FleetRosterView projectFleetRoster(
            Forces forces,
            Politics politics,
            Map<BodyRef, ColonyState> colonies,
            PersonnelState personnel,
            Map<BodyRef, String> bodyKeysByRef,
            FleetListMode activeFleetListMode,
            String selectedMobileFleetId,
            String selectedPlanetForceId,
            boolean newFleetEditorOpen,
            String newFleetEditorName,
            FleetKind newFleetEditorKind,
            boolean destinationPickerOpen,
            String destinationPickerFleetId,
            NavigationScreen destinationPickerReturnScreen,
            boolean groupRenameActive,
            Set<EntityId> fleetsJumpedThisHour,
            boolean tradeRoutesEnabled,
            DestinationPickerMode destinationPickerMode) {
        Objects.requireNonNull(activeFleetListMode, "activeFleetListMode");
        Objects.requireNonNull(destinationPickerMode, "destinationPickerMode");
        if (forces == null) {
            return FleetRosterView.empty();
        }
        int pilotExp = personnel != null ? personnel.experience(StaffRole.PILOT) : 0;
        Map<EntityId, TradeRoute> routesByFleet = Map.of();
        if (tradeRoutesEnabled && !forces.tradeRoutes().isEmpty()) {
            routesByFleet = HashMap.newHashMap(forces.tradeRoutes().size());
            for (TradeRoute route : forces.tradeRoutes()) {
                routesByFleet.put(route.fleetId(), route);
            }
        }
        var fleetViews = new ArrayList<PlayerFleetView>(forces.playerFleets().size());
        for (var entry : forces.playerFleets()) {
            PlayerFleet fleet = entry.value();
            FleetComposition comp = fleet.composition();
            var slotViews = new ArrayList<FleetSlotRowView>(FleetComposition.TOTAL_SLOTS);
            for (int row = 0; row < FleetComposition.ROW_COUNT; row++) {
                for (int s = 0; s < FleetComposition.SLOTS_PER_ROW; s++) {
                    FleetUnitSlot slot = comp.slot(row, s);
                    slotViews.add(new FleetSlotRowView(
                            row,
                            s,
                            slot.count(),
                            List.of(slot.attachment0(), slot.attachment1(), slot.attachment2(), slot.attachment3())));
                }
            }
            var ores = fleet.cargo().ores();
            var oreRes = new CampaignResources(
                    0L,
                    ores.detoxin(),
                    ores.energon(),
                    ores.kremir(),
                    ores.lepitium(),
                    ores.raenium(),
                    ores.texon(),
                    0);
            boolean disbandable = forces.canManuallyDisband(entry.id(), politics, colonies);
            String targetBodyId =
                    fleet.targetBody().map(b -> bodyKeyFor(b, bodyKeysByRef)).orElse("");
            boolean systemStarTarget = fleet.target() instanceof FleetDestination.SystemStar;
            TradeRouteAssignment routeView = TradeRouteAssignment.NONE;
            TradeRoute assigned = routesByFleet.get(entry.id());
            if (assigned != null) {
                var stopBodyIds = new ArrayList<String>(assigned.stops().size());
                for (BodyRef stop : assigned.stops()) {
                    stopBodyIds.add(bodyKeyFor(stop, bodyKeysByRef));
                }
                routeView = new TradeRouteAssignment.Active(
                        stopBodyIds,
                        assigned.currentStopIndex(),
                        assigned.resumePickupIndex(),
                        assigned.phase(),
                        assigned.dwellHours(),
                        assigned.hubFullAlertArmed());
            }
            fleetViews.add(new PlayerFleetView(
                    entry.id().sequenceDecimal(),
                    fleet.name(),
                    fleet.kind(),
                    fleet.status(),
                    targetBodyId,
                    fleet.targetSystem().value(),
                    systemStarTarget,
                    fleetsJumpedThisHour.contains(entry.id()),
                    fleet.leg1Work(),
                    fleet.jumpWork(),
                    fleet.leg2Work(),
                    fleet.estimatedRemainingHours(pilotExp),
                    slotViews,
                    oreRes,
                    fleet.cargo().items(),
                    FleetEquipmentTables.shipCargoCapacityTonnes(fleet),
                    FleetEquipmentTables.usedCargoSpaceTonnes(fleet),
                    FleetEquipmentTables.hasFlightCapableShip(fleet),
                    disbandable,
                    routeView));
        }
        NewFleetEditorView editorView = newFleetEditorOpen
                ? new NewFleetEditorView.Open(newFleetEditorName, newFleetEditorKind)
                : new NewFleetEditorView.None();
        DestinationPickerView pickerView = destinationPickerOpen
                ? new DestinationPickerView.Open(
                        destinationPickerFleetId, destinationPickerReturnScreen, destinationPickerMode)
                : new DestinationPickerView.None();
        return new FleetRosterView(
                forces.fleetAccess(),
                forces.groupKindPermissions(),
                activeFleetListMode,
                selectedMobileFleetId,
                selectedPlanetForceId,
                fleetViews,
                editorView,
                pickerView,
                groupRenameActive);
    }

    private static ActiveInteractionView projectInteraction(SettledInteraction interaction) {
        return switch (interaction) {
            case SettledInteraction.None _ -> new ActiveInteractionView.None();
            case SettledInteraction.AlienTalk talk ->
                new ActiveInteractionView.AlienTalk(
                        talk.talkId(),
                        talk.menuNumber(),
                        AlienTalkCatalogue.require(talk.talkId()).questionIds(talk.menuNumber()),
                        talk.locked(),
                        talk.replyLine(),
                        talk.nextMenuNumber());
            case SettledInteraction.Advisor advisor ->
                new ActiveInteractionView.Advisor(
                        advisor.role(), advisor.menuNumber(), advisor.locked(), advisor.replyLine());
            case SettledInteraction.SpaceLocal local -> new ActiveInteractionView.SpaceLocal(local.locked());
        };
    }

    private static List<ContactedFactionView> projectContactedFactions(Politics politics) {
        if (politics == null) {
            return List.of();
        }
        var out = new ArrayList<ContactedFactionView>();
        for (Politics.Faction faction : politics.factions()) {
            if (faction.relation().isContacted()) {
                out.add(new ContactedFactionView(
                        faction.id().value(),
                        LocalisedText.of(FactionPresentationCatalogue.pluralNameKey(faction.id())),
                        faction.relation(),
                        faction.alive(),
                        faction.intelligenceReportLevel()));
            }
        }
        return out;
    }

    private static List<VisibleForeignFleetView> projectVisibleForeignFleets(
            DefinitionCatalogue catalogue,
            Politics politics,
            Forces forces,
            LinkedHashSet<BodyRef.Planet> zoomedVisibleBasePlanets) {
        if (politics == null || forces == null || forces.foreignForces().isEmpty()) {
            return List.of();
        }
        Set<String> alliedScopes = null;
        for (Politics.Faction faction : politics.factions()) {
            if (faction.relation().isAllied()) {
                if (alliedScopes == null) {
                    alliedScopes = new HashSet<>();
                }
                alliedScopes.add(faction.id().value());
            }
        }
        var watchedPlanets = new LinkedHashSet<BodyRef.Planet>(zoomedVisibleBasePlanets);
        for (OrderedEntityRegistry.Entry<PlayerFleet> entry : forces.playerFleets()) {
            PlayerFleet fleet = entry.value();
            if (!fleet.status().isTravelling() && fleet.targetBody().isPresent()) {
                watchedPlanets.add(ColonyAndFacilityProjector.parentPlanetOf(
                        fleet.targetBody().get()));
            }
        }
        if (alliedScopes != null) {
            for (OrderedEntityRegistry.Entry<Forces.ForeignForce> entry : forces.foreignForces()) {
                Forces.ForeignForce ff = entry.value();
                if (ff.activity() == ForeignForceActivity.STATIONED
                        && ff.location().isPresent()
                        && alliedScopes.contains(entry.id().ownerScope())) {
                    watchedPlanets.add(ColonyAndFacilityProjector.parentPlanetOf(
                            ff.location().get()));
                }
            }
        }
        if (watchedPlanets.isEmpty()) {
            return List.of();
        }
        var byScope = HashMap.<String, List<Forces.ForeignForce>>newHashMap(
                politics.factions().size());
        for (OrderedEntityRegistry.Entry<Forces.ForeignForce> entry : forces.foreignForces()) {
            byScope.computeIfAbsent(entry.id().ownerScope(), _ -> new ArrayList<>())
                    .add(entry.value());
        }
        var visible = new ArrayList<VisibleForeignFleetView>();
        for (Politics.Faction faction : politics.factions()) {
            String scope = faction.id().value();
            List<Forces.ForeignForce> scopedForces = byScope.get(scope);
            if (scopedForces == null) {
                continue;
            }
            int ordinal = FactionPresentationCatalogue.ordinalOf(catalogue, faction.id());
            LocalisedText singularName = LocalisedText.of(FactionPresentationCatalogue.singularNameKey(faction.id()));
            int forceNumber = 0;
            for (Forces.ForeignForce ff : scopedForces) {
                forceNumber++;
                if (ff.activity() == ForeignForceActivity.STATIONED
                        && ff.mission().isDeployedMission()
                        && ff.location().isPresent()) {
                    BodyRef loc = ff.location().get();
                    if (watchedPlanets.contains(ColonyAndFacilityProjector.parentPlanetOf(loc))) {
                        visible.add(new VisibleForeignFleetView(
                                scope, singularName, ordinal, forceNumber, loc.taggedKey(), faction.relation()));
                    }
                }
            }
        }
        return visible;
    }

    private static String bodyKeyFor(BodyRef body, Map<BodyRef, String> bodyKeysByRef) {
        return bodyKeysByRef.computeIfAbsent(body, BodyRef::taggedKey);
    }
}
