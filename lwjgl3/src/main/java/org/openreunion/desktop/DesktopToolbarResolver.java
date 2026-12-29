package org.openreunion.desktop;

import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.ColonyStarterCatalogue;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.preferences.Improvement;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.GroundCombatView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.fleet.FleetScreenHotspots;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Pure projection resolver computing the 12-slot toolbar and command-eligibility predicates for all desktop screens
 * without depending on renderers or input handlers.
 */
final class DesktopToolbarResolver {
    private DesktopToolbarResolver() {}

    /** Computes exact 12-slot toolbar commands for the active screen and subscreen with catalogue eligibility. */
    static ToolbarSlots activeToolbar(DefinitionCatalogue catalogue, SessionProjection projection, DesktopUiState ui) {
        Objects.requireNonNull(catalogue, "catalogue");
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.ENTRY_DISK) {
            return ColonyScreenHotspots.diskToolbar(false);
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return ToolbarSlots.empty();
        }
        ColonyEconomyView eco = active.economy();
        return switch (screen) {
            case COMMAND_ROOM -> ColonyScreenHotspots.commandRoomToolbar();
            case PERSONNEL ->
                ui.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE
                        ? ColonyScreenHotspots.advisorToolbar(true)
                        : ColonyScreenHotspots.commandersToolbar();
            case COLONY_SURFACE -> {
                if (ui.isSurfaceShowingMine()) {
                    yield ColonyScreenHotspots.minerToolbar();
                }
                boolean own = DesktopInputSupport.isSelectedBodyOwnColony(eco);
                String bodyId = eco.selectedBodyId();
                yield ColonyScreenHotspots.surfaceToolbar(
                        own,
                        ui.isSurfaceFromFleetControl(),
                        canAddStockSatellite(active, bodyId),
                        canAddCarriedSatellite(active, bodyId),
                        canAddSpySatellite(active, bodyId),
                        canAddSpyShip(active, bodyId),
                        canAddSolarSatellite(active, bodyId),
                        canAddMinerStation(active, bodyId),
                        canColonise(catalogue, active, bodyId));
            }
            case COLONISATION -> ColonyScreenHotspots.colonisationToolbar();
            case RESEARCH, INFO_BUY, STAR_MAP, MESSAGES_LOG, COLONY_INFO ->
                resolveSurveyToolbar(catalogue, active, screen, ui);
            case SHIP_INFO,
                    FLEET_CONTROL,
                    CARGO_MANIFEST,
                    DESTINATION_PICKER,
                    NEW_FLEET_GROUP,
                    GROUP_COMPOSITION,
                    TRADE_ROUTE_INSPECTOR ->
                resolveFleetToolbar(
                        catalogue,
                        active,
                        screen,
                        ui,
                        projection.improvementSelections().isEnabled(Improvement.TRADE_ROUTES));
            case SPACE_LOCAL -> {
                if (eco.spaceLocal().pendingOffer() instanceof SpaceLocalView.PendingOfferView.Active) {
                    yield ColonyScreenHotspots.spaceLocalDialogueToolbar(true);
                }
                yield ColonyScreenHotspots.spaceLocalBarToolbar();
            }
            case ALIEN_TALK -> ColonyScreenHotspots.alienTalkToolbar(true);
            case ALIEN_SCENE -> ToolbarSlots.empty();
            case MAIN_COMPUTER -> ColonyScreenHotspots.mainComputerToolbar();
            case SPACE_COMBAT -> ColonyScreenHotspots.spaceCombatToolbar();
            case SPACE_COMBAT_RESULT -> ColonyScreenHotspots.spaceCombatResultToolbar();
            case GROUND_ASSIGNMENT ->
                groundAssignmentToolbarFor(eco.groundCombat().pendingAssignment());
            case GROUND_COMBAT -> ColonyScreenHotspots.groundCombatToolbar();
            case GROUND_COMBAT_RESULT -> ColonyScreenHotspots.groundCombatResultToolbar();
            case DEFEAT_ENDING -> ColonyScreenHotspots.defeatEndingToolbar();
            case VICTORY_ENDING -> ColonyScreenHotspots.victoryEndingToolbar();
            case CAMPAIGN_DISK -> {
                if (ui.survey().isCreditsSubscreenActive()) {
                    yield resolveSurveyToolbar(catalogue, active, screen, ui);
                }
                yield ColonyScreenHotspots.diskToolbar(true, DesktopInputSupport.isSuspendedInteraction(eco));
            }
            default -> ToolbarSlots.empty();
        };
    }

    static ToolbarSlots resolveSurveyToolbar(
            DefinitionCatalogue catalogue, CampaignView.Active active, NavigationScreen screen, DesktopUiState ui) {
        SurveyUiState survey = ui.survey();
        if (screen == NavigationScreen.CAMPAIGN_DISK && survey.isCreditsSubscreenActive()) {
            return SurveyScreenHotspots.singleBackToolbar();
        }
        return switch (screen) {
            case RESEARCH -> SurveyScreenHotspots.researchToolbar();
            case INFO_BUY -> {
                if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open) {
                    yield SurveyScreenHotspots.buyEditorToolbar();
                }
                yield survey.isInfoBuyListMode()
                        ? SurveyScreenHotspots.infoBuySelectToolbar()
                        : SurveyScreenHotspots.infoBuyToolbar();
            }
            case STAR_MAP -> {
                String zoomBodyId = survey.starMapZoomedBodyId();
                if (zoomBodyId.isEmpty()) {
                    yield SurveyScreenHotspots.starMapSystemToolbar();
                }
                List<StarMapOrbitalTabs.ZoomedFleetTab> tabs =
                        StarMapOrbitalTabs.zoomedOrbitalTabs(catalogue, active, zoomBodyId, ui.textCatalogue());
                int selIdx = survey.starMapSelectedFleetIdx();
                var selTab = tabs.stream()
                        .filter(t -> t.slotIndex() == selIdx)
                        .findFirst()
                        .orElse(null);
                boolean canMoveUnits = selTab != null && selTab.playerFleet() != null;
                boolean canAttack = selTab != null
                        && selTab.foreignFleet() != null
                        && !selTab.foreignFleet().relation().isAtLeastAllied()
                        && hasStationaryPlayerArmyAtPlanet(active.economy(), zoomBodyId);
                boolean canGroundWar = selTab != null
                        && selTab.playerFleet() != null
                        && isEligibleGroundWarSelection(catalogue, active, selTab.playerFleet());
                yield SurveyScreenHotspots.starMapZoomedToolbar(canAttack, canMoveUnits, canGroundWar);
            }
            case MESSAGES_LOG -> SurveyScreenHotspots.singleBackToolbar();
            case COLONY_INFO -> {
                String bodyId = active.economy().selectedBodyId();
                yield SurveyScreenHotspots.planetInfoToolbar(
                        DesktopInputSupport.isSelectedBodyOwnColony(active.economy()),
                        canAddStockSatellite(active, bodyId),
                        canAddCarriedSatellite(active, bodyId),
                        canAddSpySatellite(active, bodyId),
                        canAddSpyShip(active, bodyId),
                        canAddSolarSatellite(active, bodyId),
                        ui.isPlanetInfoFromFleetControl(),
                        canAddMinerStation(active, bodyId),
                        canColonise(catalogue, active, bodyId));
            }
            default -> ToolbarSlots.empty();
        };
    }

    static ToolbarSlots resolveFleetToolbar(
            DefinitionCatalogue catalogue, CampaignView.Active active, NavigationScreen screen, DesktopUiState ui) {
        return resolveFleetToolbar(catalogue, active, screen, ui, ui.fleet().isTradeRoutesEnabled());
    }

    static ToolbarSlots resolveFleetToolbar(
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            NavigationScreen screen,
            DesktopUiState ui,
            boolean tradeRoutesEnabled) {
        FleetRosterView fleets = active.economy().fleets();
        boolean mobileMode = fleets.activeListMode() == FleetListMode.MOBILE;
        return switch (screen) {
            case SHIP_INFO -> {
                if (mobileMode) {
                    PlayerFleetView sel = FleetUiState.findSelectedMobileFleet(fleets);
                    boolean hasSel =
                            sel != null && !fleets.selectedMobileFleetId().isEmpty();
                    int kindNum = sel != null ? sel.kind().kindNumber() : FleetScreenHotspots.KIND_ARMY;
                    int statusCode = sel != null ? sel.status().statusCode() : FleetScreenHotspots.STATUS_ORBITING;
                    boolean hasAnyTrade = fleets.playerFleets().stream().anyMatch(f -> f.kind() == FleetKind.TRADE);
                    yield FleetScreenHotspots.shipInfoToolbar(
                            fleets.fleetAccess(), true, hasSel, kindNum, statusCode, tradeRoutesEnabled, hasAnyTrade);
                }
                LocalForceView sel = FleetUiState.findSelectedLocalForce(active);
                boolean hasSel = sel != null && !fleets.selectedPlanetForceId().isEmpty();
                yield FleetScreenHotspots.shipInfoToolbar(
                        fleets.fleetAccess(),
                        false,
                        hasSel,
                        FleetScreenHotspots.KIND_ARMY,
                        FleetScreenHotspots.STATUS_PLANET_FORCE,
                        tradeRoutesEnabled,
                        false);
            }
            case FLEET_CONTROL -> {
                PlayerFleetView sel = FleetUiState.findSelectedMobileFleet(fleets);
                int kindNum = sel != null ? sel.kind().kindNumber() : FleetScreenHotspots.KIND_ARMY;
                int statusCode = sel != null ? sel.status().statusCode() : FleetScreenHotspots.STATUS_ORBITING;
                String targetBody = sel != null ? sel.targetBodyId() : "";
                boolean stationary = sel != null && statusCode <= FleetScreenHotspots.STATUS_ORBITING;
                boolean canSat = stationary && canAddStockSatellite(active, targetBody);
                boolean canCarried = stationary && canAddCarriedSatellite(active, targetBody);
                boolean canSpySat = stationary && canAddSpySatellite(active, targetBody);
                boolean canSpyShip = stationary && canAddSpyShip(active, targetBody);
                boolean canSolarSat = stationary && canAddSolarSatellite(active, targetBody);
                boolean canMiner = stationary && canAddMinerStation(active, targetBody);
                boolean canColonise = stationary && canColonise(catalogue, active, targetBody);
                yield FleetScreenHotspots.fleetControlToolbar(
                        kindNum,
                        statusCode,
                        canSat,
                        canCarried,
                        canSpySat,
                        canSpyShip,
                        canSolarSat,
                        canMiner,
                        canColonise,
                        tradeRoutesEnabled);
            }
            case CARGO_MANIFEST -> FleetScreenHotspots.cargoManifestToolbar();
            case DESTINATION_PICKER -> {
                boolean routeBuilder = fleets.destinationPicker() instanceof DestinationPickerView.Open open
                        && open.mode() == DestinationPickerMode.TRADE_ROUTE;
                yield FleetScreenHotspots.destinationPickerToolbar(
                        !ui.survey().starMapZoomedBodyId().isEmpty(),
                        routeBuilder,
                        ui.fleet().tradeRouteDraftStops().size());
            }
            case NEW_FLEET_GROUP -> FleetScreenHotspots.newFleetGroupToolbar();
            case GROUP_COMPOSITION -> {
                if (ui.fleet().isPlanetForceMode() || !mobileMode) {
                    yield FleetScreenHotspots.groupCompositionToolbar(
                            true, FleetScreenHotspots.KIND_ARMY, FleetScreenHotspots.STATUS_PLANET_FORCE, false);
                }
                PlayerFleetView sel = FleetUiState.findSelectedMobileFleet(fleets);
                if (sel == null) {
                    yield FleetScreenHotspots.groupCompositionToolbar(
                            false, FleetScreenHotspots.KIND_ARMY, FleetScreenHotspots.STATUS_ORBITING, false);
                }
                yield FleetScreenHotspots.groupCompositionToolbar(
                        false,
                        sel.kind().kindNumber(),
                        sel.status().statusCode(),
                        sel.manuallyDisbandable(),
                        tradeRoutesEnabled,
                        sel.tradeRoute() instanceof TradeRouteAssignment.Active);
            }
            case TRADE_ROUTE_INSPECTOR -> FleetScreenHotspots.tradeRouteInspectorToolbar();
            default -> ToolbarSlots.empty();
        };
    }

    static boolean canAddStockSatellite(CampaignView.Active active, String bodyId) {
        if (bodyId == null || bodyId.isBlank()) {
            return false;
        }
        int stock = active.economy().homeItemStock().getOrDefault("satellite", 0);
        if (stock <= 0) {
            return false;
        }
        SatelliteState deployed = active.economy().recon().bodySatellites().getOrDefault(bodyId, SatelliteState.NONE);
        if (!(deployed instanceof SatelliteState.None)) {
            return false;
        }
        var body = active.economy().body(bodyId).orElse(null);
        boolean eligible = body == null || !body.ownedByPlayer() || (!body.founded() && body.deployedDroids() == 0);
        if (!eligible) {
            return false;
        }
        if (active.economy().recon().satelliteTheftDone()) {
            return bodyId.equals("amnesty.p5") || bodyId.startsWith("amnesty.p5.m");
        }
        return true;
    }

    static boolean canAddMinerStation(CampaignView.Active active, String bodyId) {
        if (bodyId == null || bodyId.isBlank()) {
            return false;
        }
        var body = active.economy().body(bodyId).orElse(null);
        boolean stationExpansion = active.economy().stationExpansionEnabled();
        boolean secondOrMore = false;
        if (body != null) {
            if (body.founded()
                    || (!body.ownedByPlayer() && body.visibleOwnerOrdinal() != 0)
                    || body.alienColonyVisible()) {
                return false;
            }
            if (body.ownedByPlayer()) {
                if (!stationExpansion || body.deployedDroids() <= 0 || body.deployedDroids() >= 4) {
                    return false;
                }
                secondOrMore = true;
            } else if (body.foundingPending() || body.foundingHoursRemaining() > 0 || body.deployedDroids() != 0) {
                return false;
            }
        }
        if (!secondOrMore) {
            var known = DesktopInputSupport.findKnownBody(active, bodyId);
            if (known == null || known.infoLevel() <= 9 || !known.miningReady()) {
                return false;
            }
        }
        String targetPlanetKey = parentPlanetKey(bodyId);
        for (PlayerFleetView fleet : active.economy().fleets().playerFleets()) {
            if (fleet.kind() == FleetKind.TRADE
                    && !fleet.status().isTravelling()
                    && fleet.targetBodyId() != null
                    && !fleet.targetBodyId().isBlank()
                    && targetPlanetKey.equals(parentPlanetKey(fleet.targetBodyId()))) {
                for (var row : fleet.slots()) {
                    if (row.row() == 0
                            && row.attachments().size() > 3
                            && row.attachments().get(3) > 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static boolean canColonise(DefinitionCatalogue catalogue, CampaignView.Active active, String bodyId) {
        Objects.requireNonNull(catalogue, "catalogue");
        if (bodyId == null || bodyId.isBlank()) {
            return false;
        }
        if (active.economy().starterTasks().size() >= ColonyStarterCatalogue.MAX_PENDING_SETUPS) {
            return false;
        }
        boolean controlCentreDone = active.economy().research().projects().stream()
                .anyMatch(p -> "control-centre".equals(p.inventionId()) && p.knowledge() == ResearchKnowledge.DONE);
        if (!controlCentreDone) {
            return false;
        }
        var body = active.economy().body(bodyId).orElse(null);
        if (body != null
                && (body.founded()
                        || body.foundingPending()
                        || body.foundingHoursRemaining() > 0
                        || (!body.ownedByPlayer() && body.visibleOwnerOrdinal() != 0)
                        || body.alienColonyVisible())) {
            return false;
        }
        var known = DesktopInputSupport.findKnownBody(active, bodyId);
        if (known == null || !known.surveyed() || known.infoLevel() <= 29) {
            return false;
        }
        return DesktopWorldTextCatalogue.describeBodySurface(catalogue, bodyId).colonisable();
    }

    static boolean canAddCarriedSatellite(CampaignView.Active active, String bodyId) {
        if (bodyId == null || bodyId.isBlank()) {
            return false;
        }
        SatelliteState deployed = active.economy().recon().bodySatellites().getOrDefault(bodyId, SatelliteState.NONE);
        if (!(deployed instanceof SatelliteState.None)) {
            return false;
        }
        var body = active.economy().body(bodyId).orElse(null);
        boolean eligible = body == null || !body.ownedByPlayer() || (!body.founded() && body.deployedDroids() == 0);
        return eligible && hasEligibleCarrierAttachment(active, bodyId, 0);
    }

    static boolean canAddSpySatellite(CampaignView.Active active, String bodyId) {
        if (bodyId == null || bodyId.isBlank()) {
            return false;
        }
        SatelliteState deployed = active.economy().recon().bodySatellites().getOrDefault(bodyId, SatelliteState.NONE);
        if (!(deployed instanceof SatelliteState.None)) {
            return false;
        }
        var body = active.economy().body(bodyId).orElse(null);
        boolean eligible = body == null || !body.ownedByPlayer() || (!body.founded() && body.deployedDroids() == 0);
        return eligible && hasEligibleCarrierAttachment(active, bodyId, 1);
    }

    static boolean canAddSpyShip(CampaignView.Active active, String bodyId) {
        if (bodyId == null || bodyId.isBlank()) {
            return false;
        }
        var body = active.economy().body(bodyId).orElse(null);
        if (body == null || body.ownedByPlayer() || body.visibleOwnerOrdinal() <= 0 || body.spyShips() != 0) {
            return false;
        }
        var known = DesktopInputSupport.findKnownBody(active, bodyId);
        return known != null && known.infoLevel() > 29 && hasEligibleCarrierAttachment(active, bodyId, 2);
    }

    static boolean canAddSolarSatellite(CampaignView.Active active, String bodyId) {
        if (bodyId == null || bodyId.isBlank()) {
            return false;
        }
        var body = active.economy().body(bodyId).orElse(null);
        return body != null
                && body.ownedByPlayer()
                && body.founded()
                && body.solarSatellites() < 5
                && hasEligibleCarrierAttachment(active, bodyId, 3);
    }

    private static boolean hasEligibleCarrierAttachment(CampaignView.Active active, String bodyId, int slotIdx) {
        String targetParent = parentPlanetKey(bodyId);
        for (PlayerFleetView fleet : active.economy().fleets().playerFleets()) {
            if (fleet.kind() == FleetKind.CARRIER
                    && !fleet.status().isTravelling()
                    && fleet.targetBodyId() != null
                    && !fleet.targetBodyId().isBlank()
                    && targetParent.equals(parentPlanetKey(fleet.targetBodyId()))) {
                for (var row : fleet.slots()) {
                    if (row.attachments().size() > slotIdx && row.attachments().get(slotIdx) > 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static ToolbarSlots groundAssignmentToolbarFor(GroundCombatView.PendingGroundAssignmentView assign) {
        var totals = new EnumMap<GroundUnitType, Integer>(GroundUnitType.class);
        for (GroundCombatView.GroundSlotView slot : assign.attackerSlots()) {
            totals.merge(slot.unitType(), slot.count(), Integer::sum);
        }
        List<Integer> pool = assign.attackerPool();
        GroundUnitType[] types = GroundUnitType.values();
        for (int t = 0; t < types.length && t < pool.size(); t++) {
            totals.merge(types[t], pool.get(t), Integer::sum);
        }
        return ColonyScreenHotspots.groundAssignmentToolbar(
                assign.playerAttack(),
                totals.getOrDefault(GroundUnitType.TROOPER, 0) > 0,
                totals.getOrDefault(GroundUnitType.BATTLE_TANK, 0) > 0,
                totals.getOrDefault(GroundUnitType.AIRCRAFT, 0) > 0,
                totals.getOrDefault(GroundUnitType.MISSILE_LAUNCHER, 0) > 0);
    }

    private static boolean hasStationaryPlayerArmyAtPlanet(ColonyEconomyView eco, String zoomBodyId) {
        String moonPrefix = zoomBodyId + ".m";
        for (PlayerFleetView pf : eco.fleets().playerFleets()) {
            if (pf.kind() == FleetKind.ARMY
                    && !pf.status().isTravelling()
                    && (pf.targetBodyId().equals(zoomBodyId)
                            || pf.targetBodyId().startsWith(moonPrefix))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isEligibleGroundWarSelection(
            DefinitionCatalogue catalogue, CampaignView.Active active, PlayerFleetView pf) {
        if (pf.kind() != FleetKind.ARMY
                || pf.status().isTravelling()
                || pf.targetBodyId().isBlank()) {
            return false;
        }
        var body = active.economy().body(pf.targetBodyId()).orElse(null);
        if (body == null || body.ownedByPlayer() || body.visibleOwnerOrdinal() <= 0) {
            return false;
        }
        var known = DesktopInputSupport.findKnownBody(active, pf.targetBodyId());
        if (known == null || known.infoLevel() < 40) {
            return false;
        }
        int ownerOrdinal = body.visibleOwnerOrdinal();
        for (var cf : active.economy().diplomacy().contactedFactions()) {
            int contactedOrdinal = DesktopWorldTextCatalogue.factionOrdinal(catalogue, cf.factionId());
            boolean sameFaction = ownerOrdinal >= 2 && contactedOrdinal >= 2
                    ? contactedOrdinal == ownerOrdinal
                    : cf.displayName().equals(body.visibleOwnerDisplayName());
            if (sameFaction && cf.relation().isAtLeastAllied()) {
                return false;
            }
        }
        return true;
    }

    private static String parentPlanetKey(String bodyId) {
        int moonSep = bodyId.indexOf(".m");
        return moonSep >= 0 ? bodyId.substring(0, moonSep) : bodyId;
    }
}
