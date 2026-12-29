package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.FleetEquipmentTables;
import org.openreunion.forces.FleetEquipmentTables.EquipmentSlotSpec;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.ui.hit.PackedHitRect;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.fleet.FleetScreenHotspots;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;

/**
 * Isolated pointer, toolbar, and hotspot routing helper for Ship Info, Fleet Control, Cargo Manifest, Destination
 * Picker, New Fleet Group, Group Composition, and Trade Route Inspector.
 */
final class FleetDesktopInput {
    private FleetDesktopInput() {}

    static List<ScreenHotspot> resolveScreenHotspots(
            DefinitionCatalogue catalogue, CampaignView.Active active, NavigationScreen screen, DesktopUiState ui) {
        FleetRosterView fleets = active.economy().fleets();
        return switch (screen) {
            case SHIP_INFO -> {
                var names = new ArrayList<String>();
                if (fleets.activeListMode() == FleetListMode.MOBILE) {
                    for (PlayerFleetView f : fleets.playerFleets()) {
                        names.add(f.name());
                    }
                } else {
                    for (LocalForceView lf : active.localForces()) {
                        names.add(lf.name());
                    }
                }
                yield FleetScreenHotspots.shipInfoHotspots(names.size(), names, ui.textCatalogue());
            }
            case FLEET_CONTROL -> {
                PlayerFleetView sel = FleetUiState.findSelectedMobileFleet(fleets);
                int kindNum = sel != null ? sel.kind().kindNumber() : FleetScreenHotspots.KIND_ARMY;
                int statusCode = sel != null ? sel.status().statusCode() : FleetScreenHotspots.STATUS_ORBITING;
                yield FleetScreenHotspots.fleetControlHotspots(kindNum, statusCode, ui.textCatalogue());
            }
            case CARGO_MANIFEST -> {
                PlayerFleetView sel = FleetUiState.findSelectedMobileFleet(fleets);
                int statusCode = sel != null ? sel.status().statusCode() : FleetScreenHotspots.STATUS_ORBITING;
                BodyEconomyView body =
                        sel != null ? active.economy().body(sel.targetBodyId()).orElse(null) : null;
                boolean ownBody = body != null && body.ownedByPlayer();
                boolean colonyOrDroids = body != null && (body.founded() || body.deployedDroids() > 0);
                boolean visible = FleetScreenHotspots.isPlanetStoreVisible(statusCode, ownBody, colonyOrDroids);
                int itemRows = FleetDesktopRenderer.activeCargoSlotIndices(active.economy())
                        .size();
                yield FleetScreenHotspots.cargoManifestHotspots(visible, itemRows, ui.textCatalogue());
            }
            case DESTINATION_PICKER ->
                buildDestinationPickerHotspots(catalogue, active, ui.survey(), ui.textCatalogue());
            case NEW_FLEET_GROUP -> FleetScreenHotspots.newFleetGroupHotspots(ui.textCatalogue());
            case GROUP_COMPOSITION -> buildGroupCompositionHotspots(active, ui);
            case TRADE_ROUTE_INSPECTOR -> {
                FleetDesktopRenderer.TradeFleetSelection sel = FleetDesktopRenderer.resolveTradeFleetSelection(fleets);
                yield FleetScreenHotspots.tradeRouteInspectorHotspots(
                        sel.hasPrevious(), sel.hasNext(), ui.textCatalogue());
            }
            default -> List.of();
        };
    }

    static boolean handleToolbarCommand(
            DesktopScreenHost host, DesktopUiState ui, NavigationScreen screen, ToolbarCommand command) {
        AdmittedMediaSet mediaSet = host.session().admittedMediaSet().orElse(null);
        DesktopAudioController audio = host.audioController();
        CampaignView.Active active =
                host.session().gateway().readProjection().campaign() instanceof CampaignView.Active c ? c : null;

        return switch (command) {
            case SHIP_INFO -> {
                DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                host.dispatchFromUi(new GameCommand.OpenShipInfo());
                yield true;
            }
            case CONTROL_PANEL -> {
                DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                host.dispatchFromUi(new GameCommand.OpenFleetControl());
                yield true;
            }
            case GROUP -> {
                DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                boolean planetForce = screen == NavigationScreen.COLONY_SURFACE
                        || (screen == NavigationScreen.SHIP_INFO
                                && active != null
                                && active.economy().fleets().activeListMode() == FleetListMode.LOCAL);
                host.dispatchFromUi(new GameCommand.OpenGroupComposition(planetForce));
                yield true;
            }
            case TRANSFER -> {
                DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                host.dispatchFromUi(new GameCommand.OpenCargoManifest());
                yield true;
            }
            case NEW_UNIT -> {
                DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                host.dispatchFromUi(new GameCommand.OpenNewFleetEditor());
                yield true;
            }
            case DISBAND_UNIT -> {
                if (active != null && screen == NavigationScreen.GROUP_COMPOSITION) {
                    PlayerFleetView sel = FleetUiState.findSelectedMobileFleet(
                            active.economy().fleets());
                    if (sel != null) {
                        CommandOutcome outcome = host.dispatchFromUi(new GameCommand.DisbandFleetGroup(sel.id()));
                        if (outcome.status() == CommandStatus.APPLIED) {
                            DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                        } else {
                            audio.playSfx(mediaSet, "hiba");
                        }
                    }
                    yield true;
                }
                yield false;
            }
            case MOVE_UNITS -> {
                if (active != null && screen == NavigationScreen.STAR_MAP) {
                    PlayerFleetView sel =
                            selectedZoomedStarMapFleet(host.session().catalogue(), active, ui.survey());
                    if (sel == null) {
                        yield false;
                    }
                    if (!hasMovePilotOrCarrier(active, sel)) {
                        ui.showLocalModal(
                                "fleet:nopilot", List.of(ui.textCatalogue().get(TextKey.FLEET_MODAL_NO_PILOT)));
                        yield true;
                    }
                    if (!sel.hasFlightCapableShip()) {
                        ui.showLocalModal(
                                "fleet:noships", List.of(ui.textCatalogue().get(TextKey.FLEET_MODAL_NO_SHIPS)));
                        yield true;
                    }
                    if (sel.status().statusCode() != FleetScreenHotspots.STATUS_ORBITING) {
                        ui.showLocalModal(
                                "fleet:ground", List.of(ui.textCatalogue().get(TextKey.FLEET_MODAL_ON_GROUND)));
                        yield true;
                    }
                    DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    ui.fleet().savePickerReturnZoom(ui.survey());
                    host.dispatchFromUi(new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
                    host.dispatchFromUi(new GameCommand.SelectFleetGroup(sel.id()));
                    host.dispatchFromUi(new GameCommand.OpenDestinationPicker());
                    yield true;
                }
                yield false;
            }
            case OK_CREATE_IT -> {
                if (screen == NavigationScreen.NEW_FLEET_GROUP) {
                    String draft = ui.fleet().newGroupDraftName().trim();
                    String toCommit = draft.isEmpty() ? "New Group" : ui.fleet().newGroupDraftName();
                    host.dispatchFromUi(new GameCommand.SetNewFleetEditorName(toCommit));
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.CommitNewFleetGroup());
                    if (outcome.status() == CommandStatus.APPLIED) {
                        audio.playSfx(mediaSet, "okay");
                    }
                    yield true;
                }
                yield false;
            }
            case ABORT -> {
                if (screen == NavigationScreen.NEW_FLEET_GROUP) {
                    audio.playSfx(mediaSet, "hiba");
                    host.dispatchFromUi(new GameCommand.CancelNewFleetEditor());
                    yield true;
                }
                yield false;
            }
            case ABORT_MOVE -> {
                if (screen == NavigationScreen.DESTINATION_PICKER) {
                    audio.playSfx(mediaSet, "abort");
                    ui.fleet().clearTradeRouteDraft();
                    ui.fleet().restorePickerReturnZoom(ui.survey());
                    host.dispatchFromUi(new GameCommand.CancelDestinationPicker());
                    yield true;
                }
                yield false;
            }
            case ROUTE -> {
                if (active != null
                        && (screen == NavigationScreen.SHIP_INFO || screen == NavigationScreen.FLEET_CONTROL)) {
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.OpenTradeRouteInspector());
                    if (outcome.status() == CommandStatus.APPLIED) {
                        DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    } else {
                        audio.playSfx(mediaSet, "hiba");
                    }
                    yield true;
                }
                yield false;
            }
            case ROUTE_ADD -> {
                if (active != null && screen == NavigationScreen.GROUP_COMPOSITION) {
                    commitInlineGroupRename(host, active, ui);
                    PlayerFleetView sel = FleetUiState.findSelectedMobileFleet(
                            active.economy().fleets());
                    if (sel == null) {
                        yield true;
                    }
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.OpenTradeRouteBuilder());
                    if (outcome.status() == CommandStatus.APPLIED) {
                        ui.fleet().clearTradeRouteDraft();
                        ui.fleet().savePickerReturnZoom(ui.survey());
                        ui.survey().setStarMapSystemId(sel.targetSystemId());
                        ui.survey().setStarMapZoomedBodyId("");
                        ui.clearOrbitingFocusFollow();
                        DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    } else {
                        audio.playSfx(mediaSet, "hiba");
                        TextCatalogue textCatalogue = ui.textCatalogue();
                        if (DesktopInputSupport.hasLocalisedKey(
                                        outcome.localisedDetail(), TextKey.REJECT_LAUNCH_NO_PILOT)
                                || DesktopInputSupport.hasLocalisedKey(
                                        outcome.localisedDetail(), TextKey.REJECT_MOVE_NO_PILOT)) {
                            ui.showLocalModal(
                                    "route:add:reject", List.of(textCatalogue.get(TextKey.FLEET_MODAL_NO_PILOT)));
                        } else if (DesktopInputSupport.hasLocalisedKey(
                                        outcome.localisedDetail(), TextKey.REJECT_LAUNCH_NO_SHIPS)
                                || DesktopInputSupport.hasLocalisedKey(
                                        outcome.localisedDetail(), TextKey.REJECT_MOVE_NO_SHIPS)) {
                            ui.showLocalModal(
                                    "route:add:reject", List.of(textCatalogue.get(TextKey.FLEET_MODAL_NO_SHIPS)));
                        } else if (DesktopInputSupport.hasLocalisedKey(
                                outcome.localisedDetail(), TextKey.REJECT_ROUTE_NO_CARGO)) {
                            ui.showLocalModal(
                                    "route:add:reject", List.of(textCatalogue.get(TextKey.FLEET_MODAL_NO_CARGO_ROOM)));
                        } else {
                            String msg = DesktopInputSupport.formatOutcomeDetail(outcome, textCatalogue);
                            ui.showLocalModal("route:add:reject", DesktopDialogueTextCatalogue.wrapLines(msg, 50, 4));
                        }
                    }
                    yield true;
                }
                yield false;
            }
            case ROUTE_DELETE -> {
                if (active != null && screen == NavigationScreen.GROUP_COMPOSITION) {
                    commitInlineGroupRename(host, active, ui);
                    PlayerFleetView sel = FleetUiState.findSelectedMobileFleet(
                            active.economy().fleets());
                    if (sel == null) {
                        yield true;
                    }
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.DeleteTradeRoute(sel.id()));
                    if (outcome.status() == CommandStatus.APPLIED) {
                        DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    } else {
                        audio.playSfx(mediaSet, "hiba");
                    }
                    yield true;
                }
                yield false;
            }
            case ROUTE_UNDO -> {
                if (screen == NavigationScreen.DESTINATION_PICKER) {
                    if (ui.fleet().undoTradeRouteDraftStop()) {
                        DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    } else {
                        audio.playSfx(mediaSet, "hiba");
                    }
                    yield true;
                }
                yield false;
            }
            case ROUTE_OK -> {
                if (active != null && screen == NavigationScreen.DESTINATION_PICKER) {
                    PlayerFleetView pickerFleet = resolveDestinationPickerFleet(active);
                    if (pickerFleet == null) {
                        yield true;
                    }
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.CreateTradeRoute(
                            pickerFleet.id(), ui.fleet().tradeRouteDraftStops()));
                    if (outcome.status() == CommandStatus.APPLIED) {
                        ui.fleet().clearTradeRouteDraft();
                        ui.fleet().restorePickerReturnZoom(ui.survey());
                        ui.clearOrbitingFocusFollow();
                        DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    } else {
                        showDestinationRefusal(audio, mediaSet, ui, outcome);
                    }
                    yield true;
                }
                yield false;
            }
            case ZOOM_OUT -> {
                if (screen == NavigationScreen.DESTINATION_PICKER) {
                    DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    ui.survey().setStarMapZoomedBodyId("");
                    ui.fleet().restartDestinationPrompt();
                    ui.clearOrbitingFocusFollow();
                    yield true;
                }
                yield false;
            }
            case ADD_SATELLITE_STOCK, ADD_SATELLITE, ADD_SPY_SAT, ADD_SPY_SHIP, ADD_SOLAR_SAT -> {
                if (active != null && screen == NavigationScreen.FLEET_CONTROL) {
                    PlayerFleetView sel = FleetUiState.findSelectedMobileFleet(
                            active.economy().fleets());
                    if (sel != null) {
                        DesktopToolbarActions.handleDeployCommand(
                                host, audio, mediaSet, ui.survey(), sel.targetBodyId(), command);
                    }
                    yield true;
                }
                yield false;
            }
            case ADD_MINER_STATION -> {
                if (active != null && screen == NavigationScreen.FLEET_CONTROL) {
                    PlayerFleetView sel = FleetUiState.findSelectedMobileFleet(
                            active.economy().fleets());
                    if (sel != null && DesktopToolbarResolver.canAddMinerStation(active, sel.targetBodyId())) {
                        CommandOutcome outcome =
                                host.dispatchFromUi(new GameCommand.DeployMinerStation(sel.targetBodyId()));
                        if (outcome.status() == CommandStatus.APPLIED) {
                            audio.playSfx(mediaSet, "addstat");
                        }
                    }
                    yield true;
                }
                yield false;
            }
            case PLANET_MAIN -> {
                if (active != null && DesktopInputSupport.isFleetScreen(screen)) {
                    String targetBody = currentFleetBodyId(active);
                    if (!targetBody.isEmpty()) {
                        host.dispatchFromUi(new GameCommand.SelectBody(targetBody));
                    }
                    DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    host.dispatchFromUi(new GameCommand.OpenColonySurface());
                    yield true;
                }
                yield false;
            }
            case BODY_GALACTIC_MAP -> {
                if (active != null && DesktopInputSupport.isFleetScreen(screen)) {
                    String targetBody = currentFleetBodyId(active);
                    String zoomedSysId = null;
                    String zoomedPlanetBody = "";
                    if (!targetBody.isEmpty()) {
                        host.dispatchFromUi(new GameCommand.SelectBody(targetBody));
                        var desc = DesktopWorldTextCatalogue.describeBodySurface(
                                host.session().catalogue(), targetBody);
                        var systems = host.session().catalogue().systems();
                        zoomedSysId = systems.get(Math.clamp(desc.systemOrdinal() - 1, 0, systems.size() - 1))
                                .id()
                                .value();
                        zoomedPlanetBody = DesktopWorldTextCatalogue.resolveZoomPlanetId(
                                host.session().catalogue(), targetBody);
                        ui.survey().setStarMapSystemId(zoomedSysId);
                        ui.survey().setStarMapZoomedBodyId(zoomedPlanetBody);
                    } else {
                        ui.survey().setStarMapZoomedBodyId("");
                    }
                    ui.clearOrbitingFocusFollow();
                    DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    host.dispatchFromUi(new GameCommand.OpenStarMap());
                    if (zoomedSysId != null
                            && StarMapMessagesAndCreditsRenderer.hasInterstellarAccess(active.economy())
                            && active.economy().starMap().knownSystemIds().contains(zoomedSysId)
                            && !zoomedSysId.equals(active.economy().starMap().selectedSystemId())) {
                        host.dispatchFromUi(new GameCommand.SwitchStarMapSystem(zoomedSysId));
                        ui.survey().setStarMapSystemId(zoomedSysId);
                        ui.survey().setStarMapZoomedBodyId(zoomedPlanetBody);
                    }
                    yield true;
                }
                yield false;
            }
            default -> false;
        };
    }

    static boolean handleScreenHotspot(
            DesktopScreenHost host,
            CampaignView.Active active,
            NavigationScreen screen,
            DesktopUiState ui,
            ScreenHotspot hotspot,
            int activeButtons) {
        boolean rightClick = (activeButtons & PointerButtons.RIGHT_BUTTON_BIT) != 0;
        AdmittedMediaSet mediaSet = host.session().admittedMediaSet().orElse(null);
        DesktopAudioController audio = host.audioController();
        int id = hotspot.logicalId();

        return switch (screen) {
            case SHIP_INFO -> handleShipInfoHotspot(host, active, id, rightClick, audio, mediaSet);
            case FLEET_CONTROL -> handleFleetControlHotspot(host, active, ui, id, audio, mediaSet);
            case CARGO_MANIFEST -> handleCargoManifestHotspot(host, active, ui, id, rightClick, audio, mediaSet);
            case DESTINATION_PICKER ->
                handleDestinationPickerHotspot(host, active, ui, id, rightClick, audio, mediaSet);
            case NEW_FLEET_GROUP -> handleNewFleetHotspot(host, ui, id, audio, mediaSet);
            case GROUP_COMPOSITION -> handleGroupCompositionHotspot(host, active, ui, id, rightClick, audio, mediaSet);
            case TRADE_ROUTE_INSPECTOR -> handleTradeRouteInspectorHotspot(host, active, id, audio, mediaSet);
            default -> false;
        };
    }

    static PlayerFleetView selectedZoomedStarMapFleet(
            DefinitionCatalogue catalogue, CampaignView.Active active, SurveyUiState survey) {
        String zoomBodyId = survey.starMapZoomedBodyId();
        int selIdx = survey.starMapSelectedFleetIdx();
        if (zoomBodyId.isEmpty() || selIdx <= 0) {
            return null;
        }
        for (StarMapOrbitalTabs.ZoomedFleetTab tab :
                StarMapOrbitalTabs.zoomedOrbitalTabs(catalogue, active, zoomBodyId)) {
            if (tab.slotIndex() == selIdx) {
                return tab.playerFleet();
            }
        }
        return null;
    }

    private static boolean handleShipInfoHotspot(
            DesktopScreenHost host,
            CampaignView.Active active,
            int id,
            boolean rightClick,
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet) {
        FleetRosterView fleets = active.economy().fleets();
        boolean mobileMode = fleets.activeListMode() == FleetListMode.MOBILE;
        if (id == 1) {
            audio.playSfx(mediaSet, "change");
            host.dispatchFromUi(
                    new GameCommand.SelectFleetListMode(mobileMode ? FleetListMode.LOCAL : FleetListMode.MOBILE));
            return true;
        }
        if (id >= 3 && id <= 34) {
            int slotIndex = id - 3;
            String targetId = resolveRosterSlotId(active, mobileMode, slotIndex);
            if (!targetId.isEmpty()) {
                audio.playSfx(mediaSet, "x");
                host.dispatchFromUi(new GameCommand.SelectFleetGroup(targetId));
            }
            return true;
        }
        if (id >= 35) {
            int slotIndex = id - 35;
            String targetId = resolveRosterSlotId(active, mobileMode, slotIndex);
            if (targetId.isEmpty()) {
                return true;
            }
            host.dispatchFromUi(new GameCommand.SelectFleetGroup(targetId));
            if (rightClick || !mobileMode) {
                audio.playSfx(mediaSet, "group");
                host.dispatchFromUi(new GameCommand.OpenGroupComposition(!mobileMode));
            } else {
                audio.playSfx(mediaSet, "controll");
                host.dispatchFromUi(new GameCommand.OpenFleetControl());
            }
            return true;
        }
        return false;
    }

    private static boolean handleFleetControlHotspot(
            DesktopScreenHost host,
            CampaignView.Active active,
            DesktopUiState ui,
            int id,
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet) {
        if (ui.fleet().isLaunchDockAnimating()) {
            return true;
        }
        PlayerFleetView sel =
                FleetUiState.findSelectedMobileFleet(active.economy().fleets());
        if (sel == null) {
            return true;
        }
        switch (id) {
            case 1 -> {
                host.dispatchFromUi(new GameCommand.SelectBody(sel.targetBodyId()));
                audio.playSfx(mediaSet, "surface");
                host.dispatchFromUi(new GameCommand.OpenColonySurface());
            }
            case 2 -> {
                if (sel.status().statusCode() > FleetScreenHotspots.STATUS_ORBITING) {
                    return true;
                }
                boolean wasDocked = sel.status().statusCode() == FleetScreenHotspots.STATUS_DOCKED;
                PlanetPictureAsset surfacePic = DesktopWorldTextCatalogue.resolveCockpitSurfaceAsset(
                        host.session().catalogue(), active.economy(), sel.targetBodyId());
                CommandOutcome outcome = host.dispatchFromUi(new GameCommand.ToggleFleetLaunchOrDock(sel.id()));
                if (outcome.status() == CommandStatus.APPLIED) {
                    audio.playSfx(mediaSet, wasDocked ? "launch" : "landing");
                    if (wasDocked) {
                        ui.fleet().startLaunchAnimation(surfacePic);
                    } else {
                        ui.fleet().startDockingAnimation(surfacePic);
                    }
                } else {
                    TextCatalogue textCatalogue = ui.textCatalogue();
                    if (DesktopInputSupport.hasLocalisedKey(outcome.localisedDetail(), TextKey.REJECT_LAUNCH_NO_SHIPS)
                            || DesktopInputSupport.hasLocalisedKey(
                                    outcome.localisedDetail(), TextKey.REJECT_MOVE_NO_SHIPS)) {
                        ui.showLocalModal(
                                "fleet:launch:noships", List.of(textCatalogue.get(TextKey.FLEET_MODAL_NO_SHIPS)));
                    } else {
                        String detail = DesktopInputSupport.formatOutcomeDetail(outcome, textCatalogue);
                        ui.showLocalModal("fleet:dock:reject", DesktopDialogueTextCatalogue.wrapLines(detail, 50, 4));
                    }
                }
            }
            case 3 -> {
                audio.playSfx(mediaSet, "transfer");
                host.dispatchFromUi(new GameCommand.OpenCargoManifest());
            }
            case 4 -> {
                if (sel.status().statusCode() == FleetScreenHotspots.STATUS_DOCKED) {
                    return true;
                }
                TextCatalogue textCatalogue = ui.textCatalogue();
                if (!hasMovePilotOrCarrier(active, sel)) {
                    ui.fleet().triggerMoveGaugeAnimation();
                    ui.showLocalModal("fleet:move:nopilot", List.of(textCatalogue.get(TextKey.FLEET_MODAL_NO_PILOT)));
                    return true;
                }
                if (!sel.hasFlightCapableShip()) {
                    ui.showLocalModal("fleet:move:noships", List.of(textCatalogue.get(TextKey.FLEET_MODAL_NO_SHIPS)));
                    return true;
                }
                ui.fleet().triggerMoveGaugeAnimation();
                ui.fleet().savePickerReturnZoom(ui.survey());
                if (sel.systemStarTarget()) {
                    ui.survey().setStarMapSystemId(sel.targetSystemId());
                    ui.survey().setStarMapZoomedBodyId("");
                } else {
                    var desc = DesktopWorldTextCatalogue.describeBodySurface(
                            host.session().catalogue(), sel.targetBodyId());
                    var systems = host.session().catalogue().systems();
                    String sysId = systems.get(Math.clamp(desc.systemOrdinal() - 1, 0, systems.size() - 1))
                            .id()
                            .value();
                    ui.survey().setStarMapSystemId(sysId);
                    ui.survey()
                            .setStarMapZoomedBodyId(DesktopWorldTextCatalogue.resolveZoomPlanetId(
                                    host.session().catalogue(), sel.targetBodyId()));
                }
                audio.playSfx(mediaSet, "controll");
                host.dispatchFromUi(new GameCommand.OpenDestinationPicker());
            }
            case 5 -> {
                audio.playSfx(mediaSet, "baseeff");
                host.dispatchFromUi(new GameCommand.OpenShipInfo());
            }
            case 6 -> {
                audio.playSfx(mediaSet, "group");
                host.dispatchFromUi(new GameCommand.OpenGroupComposition(false));
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private static boolean handleCargoManifestHotspot(
            DesktopScreenHost host,
            CampaignView.Active active,
            DesktopUiState ui,
            int id,
            boolean rightClick,
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet) {
        if ((id >= 1 && id <= 19) || (id >= 20 && id <= 38)) {
            boolean heldLeft = !rightClick;
            executeCargoTransferStep(host, active, ui, id, heldLeft, audio, mediaSet);
            if (ui.localModal() == null) {
                ui.startCargoTransferHold(id, heldLeft);
            }
            return true;
        }
        return false;
    }

    static void executeCargoTransferStep(
            DesktopScreenHost host,
            CampaignView.Active active,
            DesktopUiState ui,
            int id,
            boolean heldLeft,
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet) {
        PlayerFleetView beforeFleet =
                FleetUiState.findSelectedMobileFleet(active.economy().fleets());
        if (beforeFleet == null || beforeFleet.status().statusCode() != FleetScreenHotspots.STATUS_DOCKED) {
            ui.clearCargoTransferHold();
            return;
        }
        boolean toPlanet = id <= 19;
        int row1Based = toPlanet ? id : (id - 19);
        if (row1Based >= 1 && row1Based <= 6) {
            OreKind oreKind = switch (row1Based) {
                case 1 -> OreKind.DETOXIN;
                case 2 -> OreKind.ENERGON;
                case 3 -> OreKind.KREMIR;
                case 4 -> OreKind.LEPITIUM;
                case 5 -> OreKind.RAENIUM;
                default -> OreKind.TEXON;
            };
            long beforeOre = cargoOreAmount(beforeFleet.cargoOres(), row1Based);
            CommandOutcome outcome = host.dispatchFromUi(
                    new GameCommand.TransferCargoOre(beforeFleet.id(), oreKind, toPlanet, heldLeft));
            if (outcome.status() == CommandStatus.APPLIED
                    && outcome.projection().campaign() instanceof CampaignView.Active afterActive) {
                PlayerFleetView afterFleet = FleetUiState.findSelectedMobileFleet(
                        afterActive.economy().fleets());
                long afterOre = afterFleet != null ? cargoOreAmount(afterFleet.cargoOres(), row1Based) : beforeOre;
                if (afterOre != beforeOre) {
                    ui.fleet().triggerCargoFlashRow(row1Based);
                }
            }
            return;
        }
        List<Integer> activeSlots = FleetDesktopRenderer.activeCargoSlotIndices(active.economy());
        int itemIdx = row1Based - 7;
        if (itemIdx < 0 || itemIdx >= activeSlots.size()) {
            return;
        }
        int slotIndex = activeSlots.get(itemIdx);
        int beforeCount = slotIndex < beforeFleet.cargoItems().size()
                ? beforeFleet.cargoItems().get(slotIndex)
                : 0;
        CommandOutcome outcome =
                host.dispatchFromUi(new GameCommand.TransferCargoItem(beforeFleet.id(), slotIndex, toPlanet));
        if (outcome.status() == CommandStatus.APPLIED
                && outcome.projection().campaign() instanceof CampaignView.Active afterActive) {
            PlayerFleetView afterFleet =
                    FleetUiState.findSelectedMobileFleet(afterActive.economy().fleets());
            int afterCount =
                    (afterFleet != null && slotIndex < afterFleet.cargoItems().size())
                            ? afterFleet.cargoItems().get(slotIndex)
                            : beforeCount;
            if (afterCount != beforeCount) {
                ui.fleet().triggerCargoFlashRow(row1Based);
            }
        } else if (outcome.reason() == RejectionReason.SPACEPORT_REQUIRED
                || outcome.reason() == RejectionReason.NO_REMOTE_LOCAL_FORCE) {
            ui.clearCargoTransferHold();
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal("cargo:spaceport", List.of(ui.textCatalogue().get(TextKey.FLEET_MODAL_NEED_SPACEPORT)));
        }
    }

    private static long cargoOreAmount(CampaignResources ores, int row1To6) {
        return switch (row1To6) {
            case 1 -> ores.detoxin();
            case 2 -> ores.energon();
            case 3 -> ores.kremir();
            case 4 -> ores.lepitium();
            case 5 -> ores.raenium();
            default -> ores.texon();
        };
    }

    private static boolean handleDestinationPickerHotspot(
            DesktopScreenHost host,
            CampaignView.Active active,
            DesktopUiState ui,
            int id,
            boolean rightClick,
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet) {
        SurveyUiState survey = ui.survey();
        boolean zoomed = !survey.starMapZoomedBodyId().isEmpty();
        boolean routeBuilderMode =
                active.economy().fleets().destinationPicker() instanceof DestinationPickerView.Open open
                        && open.mode() == DestinationPickerMode.TRADE_ROUTE;
        if (zoomed && id >= 1 && id <= 18) {
            return true;
        }
        if (!zoomed && id >= 1 && id <= 8) {
            if (!StarMapMessagesAndCreditsRenderer.hasInterstellarAccess(active.economy())) {
                return true;
            }
            var systems = host.session().catalogue().systems();
            if (id - 1 >= systems.size()) {
                return true;
            }
            String targetSysId = systems.get(id - 1).id().value();
            if (!active.economy().starMap().knownSystemIds().contains(targetSysId)) {
                return true;
            }
            String currentSysId = survey.starMapSystemId();
            if (targetSysId.equals(currentSysId)) {
                return true;
            }
            PlayerFleetView pickerFleet = resolveDestinationPickerFleet(active);
            if (pickerFleet == null) {
                return true;
            }
            TextCatalogue textCatalogue = ui.textCatalogue();
            if (!hasHyperdriveKit(active.economy(), pickerFleet)) {
                audio.playSfx(mediaSet, "hiba");
                ui.showLocalModal("fleet:hyperdrive", List.of(textCatalogue.get(TextKey.FLEET_MODAL_NO_HYPERDRIVE)));
                return true;
            }
            int currentSysOrd = StarMapMessagesAndCreditsRenderer.systemOrdinal1To8(
                    host.session().catalogue(), currentSysId);
            int targetSysOrd = id;
            int pilotGrade = hiredPilotGrade(active.economy().personnel());
            if (pickerFleet.kind() != FleetKind.CARRIER && pilotGrade <= 0) {
                audio.playSfx(mediaSet, "hiba");
                ui.showLocalModal("fleet:nopilot", List.of(textCatalogue.get(TextKey.FLEET_MODAL_NO_PILOT)));
                return true;
            }
            boolean pilotAllowed = pickerFleet.kind() == FleetKind.CARRIER
                    || pilotGrade == 3
                    || (pilotGrade == 2 && currentSysOrd < 4 && targetSysOrd < 4);
            if (!pilotAllowed) {
                audio.playSfx(mediaSet, "hiba");
                ui.showLocalModal("fleet:pilotrange", textCatalogue.getLines(TextKey.FLEET_MODAL_PILOT_OUT_OF_RANGE));
                return true;
            }
            audio.playSfx(mediaSet, "x");
            survey.setStarMapSystemId(targetSysId);
            survey.setStarMapSelectedFleetIdx(0);
            ui.fleet().restartDestinationPrompt();
            ui.clearOrbitingFocusFollow();
            return true;
        }
        if (!zoomed && id == 19) {
            if (routeBuilderMode) {
                return true;
            }
            String viewedSysId = !survey.starMapSystemId().isEmpty()
                    ? survey.starMapSystemId()
                    : active.economy().starMap().selectedSystemId();
            if (active.economy().starMap().systemKnowledge().getOrDefault(viewedSysId, SystemKnowledge.EXPLORED)
                            == SystemKnowledge.DISCOVERED
                    && !("antares".equals(viewedSysId)
                            && active.economy().starMap().antaresDestroyed())) {
                PlayerFleetView pickerFleet = resolveDestinationPickerFleet(active);
                if (pickerFleet != null) {
                    CommandOutcome outcome = host.dispatchFromUi(
                            new GameCommand.OrderFleetInterstellarMove(pickerFleet.id(), viewedSysId));
                    if (outcome.status() == CommandStatus.APPLIED) {
                        audio.playSfx(mediaSet, "moveship");
                        ui.fleet().restorePickerReturnZoom(ui.survey());
                        ui.clearOrbitingFocusFollow();
                    } else {
                        showDestinationRefusal(audio, mediaSet, ui, outcome);
                    }
                }
                return true;
            }
        }
        List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                        host.session().catalogue(), active, survey);
        SurveyScreenHotspots.StarMapBodyPlacement clicked = null;
        for (var p : placements) {
            if (p.logicalId() == id) {
                clicked = p;
                break;
            }
        }
        if (clicked == null) {
            return true;
        }
        if (!zoomed && !rightClick && id > 19) {
            audio.playSfx(mediaSet, "planet");
            survey.setStarMapZoomedBodyId(clicked.bodyId());
            ui.fleet().restartDestinationPrompt();
            ui.clearOrbitingFocusFollow();
            return true;
        }
        PlayerFleetView pickerFleet = resolveDestinationPickerFleet(active);
        if (pickerFleet != null) {
            if (routeBuilderMode) {
                tryAppendTradeRouteStop(host, active, ui, pickerFleet, clicked.bodyId(), audio, mediaSet);
                return true;
            }
            CommandOutcome outcome =
                    host.dispatchFromUi(new GameCommand.OrderFleetMove(pickerFleet.id(), clicked.bodyId()));
            if (outcome.status() == CommandStatus.APPLIED) {
                audio.playSfx(mediaSet, "moveship");
                ui.fleet().restorePickerReturnZoom(ui.survey());
                ui.clearOrbitingFocusFollow();
            } else {
                showDestinationRefusal(audio, mediaSet, ui, outcome);
            }
        }
        return true;
    }

    private static void tryAppendTradeRouteStop(
            DesktopScreenHost host,
            CampaignView.Active active,
            DesktopUiState ui,
            PlayerFleetView pickerFleet,
            String bodyId,
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet) {
        TextCatalogue textCatalogue = ui.textCatalogue();
        List<String> draftStops = ui.fleet().tradeRouteDraftStops();
        if (draftStops.size() >= 5) {
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal("route:stop:max", List.of(textCatalogue.get(TextKey.ROUTE_MODAL_MAX_STOPS)));
            return;
        }
        if (draftStops.contains(bodyId)) {
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal("route:stop:dup", List.of(textCatalogue.get(TextKey.ROUTE_MODAL_DUP_STOP)));
            return;
        }
        ColonyEconomyView eco = active.economy();
        BodyEconomyView body = eco.body(bodyId).orElse(null);
        if (body == null || !body.ownedByPlayer() || (!body.founded() && body.deployedDroids() <= 0)) {
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal("route:stop:owner", List.of(textCatalogue.get(TextKey.ROUTE_MODAL_OWNER_REQUIRED)));
            return;
        }
        DefinitionCatalogue catalogue = host.session().catalogue();
        if (DesktopWorldTextCatalogue.isGaseousBody(catalogue, bodyId)) {
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal("route:stop:gas", List.of(textCatalogue.get(TextKey.ROUTE_MODAL_GASEOUS_FORBIDDEN)));
            return;
        }
        int stopSysOrd =
                DesktopWorldTextCatalogue.describeBodySurface(catalogue, bodyId).systemOrdinal();
        int curSysOrd = StarMapMessagesAndCreditsRenderer.systemOrdinal1To8(catalogue, pickerFleet.targetSystemId());
        String hubId = draftStops.isEmpty() ? null : draftStops.getFirst();
        int hubSysOrd = hubId != null
                ? DesktopWorldTextCatalogue.describeBodySurface(catalogue, hubId)
                        .systemOrdinal()
                : stopSysOrd;
        boolean needJump = stopSysOrd != curSysOrd || (hubId != null && stopSysOrd != hubSysOrd);
        if (needJump) {
            if (!hasHyperdriveKit(eco, pickerFleet)) {
                audio.playSfx(mediaSet, "hiba");
                ui.showLocalModal("fleet:hyperdrive", List.of(textCatalogue.get(TextKey.FLEET_MODAL_NO_HYPERDRIVE)));
                return;
            }
            int pilotGrade = hiredPilotGrade(eco.personnel());
            boolean curOk =
                    stopSysOrd == curSysOrd || pilotGrade == 3 || (pilotGrade == 2 && curSysOrd < 4 && stopSysOrd < 4);
            boolean hubOk = hubId == null
                    || stopSysOrd == hubSysOrd
                    || pilotGrade == 3
                    || (pilotGrade == 2 && hubSysOrd < 4 && stopSysOrd < 4);
            if (!curOk || !hubOk) {
                audio.playSfx(mediaSet, "hiba");
                ui.showLocalModal("fleet:pilotrange", textCatalogue.getLines(TextKey.FLEET_MODAL_PILOT_OUT_OF_RANGE));
                return;
            }
        }
        ui.fleet().addTradeRouteDraftStop(bodyId);
        audio.playSfx(mediaSet, "select");
    }

    private static boolean handleTradeRouteInspectorHotspot(
            DesktopScreenHost host,
            CampaignView.Active active,
            int id,
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet) {
        if (id != 1 && id != 2) {
            return false;
        }
        if (!(FleetDesktopRenderer.resolveTradeFleetSelection(active.economy().fleets())
                instanceof FleetDesktopRenderer.TradeFleetSelection.Selected sel)) {
            return true;
        }
        String targetId = id == 1 ? sel.previousFleetId() : sel.nextFleetId();
        if (!targetId.isEmpty()) {
            audio.playSfx(mediaSet, "x");
            host.dispatchFromUi(new GameCommand.SelectFleetGroup(targetId));
        }
        return true;
    }

    private static void showDestinationRefusal(
            DesktopAudioController audio, AdmittedMediaSet mediaSet, DesktopUiState ui, CommandOutcome outcome) {
        audio.playSfx(mediaSet, "hiba");
        TextCatalogue textCatalogue = ui.textCatalogue();
        if (outcome.reason() == RejectionReason.NO_HYPERDRIVE) {
            ui.showLocalModal("fleet:hyperdrive", List.of(textCatalogue.get(TextKey.FLEET_MODAL_NO_HYPERDRIVE)));
        } else if (outcome.reason() == RejectionReason.PILOT_OUT_OF_RANGE) {
            ui.showLocalModal("fleet:pilotrange", textCatalogue.getLines(TextKey.FLEET_MODAL_PILOT_OUT_OF_RANGE));
        } else {
            String detail = DesktopInputSupport.formatOutcomeDetail(outcome, textCatalogue);
            ui.showLocalModal("fleet:dest:reject", DesktopDialogueTextCatalogue.wrapLines(detail, 50, 4));
        }
    }

    private static PlayerFleetView resolveDestinationPickerFleet(CampaignView.Active active) {
        if (active.economy().fleets().destinationPicker() instanceof FleetRosterView.DestinationPickerView.Open open) {
            for (PlayerFleetView pf : active.economy().fleets().playerFleets()) {
                if (pf.id().equals(open.fleetId())) {
                    return pf;
                }
            }
        }
        return FleetUiState.findSelectedMobileFleet(active.economy().fleets());
    }

    private static boolean hasHyperdriveKit(ColonyEconomyView eco, PlayerFleetView fleet) {
        int kind = fleet.kind().kindNumber();
        if (kind == FleetScreenHotspots.KIND_CARRIER) {
            return StarMapMessagesAndCreditsRenderer.hasInterstellarAccess(eco);
        }
        int destroyerCount = slotCount(fleet, 0, 2);
        int cruiserOrGalleonCount = slotCount(fleet, 0, 3);
        if (kind == FleetScreenHotspots.KIND_TRADE) {
            return cruiserOrGalleonCount > 0;
        }
        return (kind == FleetScreenHotspots.KIND_ARMY || kind == FleetScreenHotspots.KIND_PIRATE)
                && (destroyerCount > 0 || cruiserOrGalleonCount > 0);
    }

    private static int slotCount(PlayerFleetView fleet, int row, int slotIndex) {
        for (var slot : fleet.slots()) {
            if (slot.row() == row && slot.slotIndex() == slotIndex) {
                return slot.count();
            }
        }
        return 0;
    }

    private static int hiredPilotGrade(PersonnelView personnel) {
        String pilotId = personnel.appointments().get(StaffRole.PILOT);
        if (pilotId == null || pilotId.isBlank()) {
            return 0;
        }
        for (var candidate : personnel.candidates()) {
            if (candidate.id().equals(pilotId)) {
                return candidate.grade();
            }
        }
        return 0;
    }

    private static boolean handleNewFleetHotspot(
            DesktopScreenHost host,
            DesktopUiState ui,
            int id,
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet) {
        if (id == 1) {
            audio.playSfx(mediaSet, "x");
            ui.fleet().activateNewGroupNameEdit();
            return true;
        }
        if (id == 2) {
            audio.playSfx(mediaSet, "x");
            host.dispatchFromUi(new GameCommand.SetNewFleetEditorName(ui.fleet().newGroupDraftName()));
            host.dispatchFromUi(new GameCommand.CycleNewFleetEditorKind());
            return true;
        }
        return false;
    }

    static String selectedGroupId(FleetRosterView fleets) {
        return fleets.activeListMode() == FleetListMode.LOCAL
                ? fleets.selectedPlanetForceId()
                : fleets.selectedMobileFleetId();
    }

    private static boolean handleGroupCompositionHotspot(
            DesktopScreenHost host,
            CampaignView.Active active,
            DesktopUiState ui,
            int id,
            boolean rightClick,
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet) {
        if (id == 1) {
            audio.playSfx(mediaSet, "x");
            if (ui.fleet().isGroupRenameActive()) {
                commitInlineGroupRename(host, active, ui);
            } else {
                String currentName = currentGroupName(active);
                CommandOutcome outcome = host.dispatchFromUi(new GameCommand.BeginGroupRename());
                if (outcome.status() == CommandStatus.APPLIED) {
                    ui.fleet().activateGroupRename(currentName);
                }
            }
            return true;
        }
        if (id == 2 || id == 3) {
            if (!ui.fleet().isPlanetForceMode()) {
                audio.playSfx(mediaSet, "x");
                commitInlineGroupRename(host, active, ui);
                stepGroupSelection(host, active, ui, id == 2 ? -1 : +1);
            }
            return true;
        }
        if (id == 5 || id == 6) {
            audio.playSfx(mediaSet, "x");
            commitInlineGroupRename(host, active, ui);
            ui.fleet().pageCompositionCategory(active, id == 5 ? -1 : +1);
            return true;
        }
        FleetRosterView fleets = active.economy().fleets();
        String selectedId = selectedGroupId(fleets);
        if (selectedId.isEmpty()) {
            return true;
        }
        FleetEquipmentCategory category = ui.fleet().compositionCategory();
        if (id >= 8 && id <= 11) {
            commitInlineGroupRename(host, active, ui);
            int shipSlot = id - 8;
            int delta = rightClick ? -1 : +1;
            var change = new GameCommand.AdjustGroupUnit(selectedId, category, shipSlot, delta);
            if (host.dispatchFromUi(change).status() == CommandStatus.APPLIED) {
                ui.startShipHold(change);
            }
            return true;
        }
        if (id >= 13 && id <= 32) {
            commitInlineGroupRename(host, active, ui);
            int offset = id - 13;
            int shipSlot = offset / 5;
            int weaponSlot = offset % 5;
            int delta = rightClick ? -1 : +1;
            host.dispatchFromUi(
                    new GameCommand.AdjustGroupAttachment(selectedId, category, shipSlot, weaponSlot, delta));
            return true;
        }
        return false;
    }

    static void commitInlineGroupRename(DesktopScreenHost host, CampaignView.Active active, DesktopUiState ui) {
        if (!ui.fleet().isGroupRenameActive()) {
            return;
        }
        FleetRosterView fleets = active.economy().fleets();
        String targetId = fleets.activeListMode() == FleetListMode.LOCAL
                ? fleets.selectedPlanetForceId()
                : fleets.selectedMobileFleetId();
        String draft = ui.fleet().groupRenameDraftName();
        ui.fleet().clearGroupRename();
        if (!targetId.isEmpty() && !draft.isEmpty()) {
            host.dispatchFromUi(new GameCommand.RenameFleetGroup(targetId, draft));
        } else {
            host.dispatchFromUi(new GameCommand.EndGroupRename());
        }
    }

    private static void stepGroupSelection(
            DesktopScreenHost host, CampaignView.Active active, DesktopUiState ui, int delta) {
        FleetRosterView fleets = active.economy().fleets();
        List<PlayerFleetView> mobile = fleets.playerFleets();
        List<LocalForceView> local = active.localForces();
        boolean inLocal = fleets.activeListMode() == FleetListMode.LOCAL;

        int currentLinearIdx;
        if (!inLocal) {
            PlayerFleetView cur = FleetUiState.findSelectedMobileFleet(fleets);
            currentLinearIdx = cur != null ? mobile.indexOf(cur) : -1;
        } else {
            LocalForceView cur = FleetUiState.findSelectedLocalForce(active);
            int lIdx = cur != null ? local.indexOf(cur) : -1;
            currentLinearIdx = lIdx >= 0 ? mobile.size() + lIdx : -1;
        }
        int total = mobile.size() + local.size();
        if (total == 0 || currentLinearIdx < 0) {
            return;
        }
        int nextLinear = Math.clamp(currentLinearIdx + delta, 0, total - 1);
        if (nextLinear == currentLinearIdx) {
            return;
        }
        if (nextLinear < mobile.size()) {
            if (inLocal) {
                host.dispatchFromUi(new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            }
            host.dispatchFromUi(
                    new GameCommand.SelectFleetGroup(mobile.get(nextLinear).id()));
        } else {
            if (!inLocal) {
                host.dispatchFromUi(new GameCommand.SelectFleetListMode(FleetListMode.LOCAL));
            }
            host.dispatchFromUi(new GameCommand.SelectFleetGroup(
                    local.get(nextLinear - mobile.size()).id()));
        }
        ui.resetToolbarPage();
    }

    private static List<ScreenHotspot> buildDestinationPickerHotspots(
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            SurveyUiState survey,
            TextCatalogue textCatalogue) {
        List<String> sysNames = List.of();
        String zoomBodyId = survey.starMapZoomedBodyId();
        String viewedSysId = !survey.starMapSystemId().isEmpty()
                ? survey.starMapSystemId()
                : active.economy().starMap().selectedSystemId();
        if (zoomBodyId.isEmpty() && StarMapMessagesAndCreditsRenderer.hasInterstellarAccess(active.economy())) {
            List<String> knownSystems = active.economy().starMap().knownSystemIds();
            var names = new ArrayList<String>();
            for (var s : catalogue.systems()) {
                String id = s.id().value();
                names.add(knownSystems.contains(id) ? id.toUpperCase(Locale.ROOT) : "");
            }
            sysNames = List.copyOf(names);
        }
        List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(catalogue, active, survey);
        List<ScreenHotspot> out = new ArrayList<>(SurveyScreenHotspots.starMapHotspotsInHitOrder(placements, sysNames));
        if (zoomBodyId.isEmpty()
                && active.economy().starMap().systemKnowledge().getOrDefault(viewedSysId, SystemKnowledge.EXPLORED)
                        == SystemKnowledge.DISCOVERED
                && !("antares".equals(viewedSysId) && active.economy().starMap().antaresDestroyed())) {
            String capName = DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, viewedSysId);
            out.add(new ScreenHotspot(19, PackedHitRect.of(128, 92, 64, 64), capName, 5, false));
        }
        if (!zoomBodyId.isEmpty()) {
            out.addAll(StarMapOrbitalTabs.zoomedFleetTabHotspots(catalogue, active, zoomBodyId, textCatalogue));
        }
        return List.copyOf(out);
    }

    private static List<ScreenHotspot> buildGroupCompositionHotspots(CampaignView.Active active, DesktopUiState ui) {
        FleetRosterView fleets = active.economy().fleets();
        boolean localMode = fleets.activeListMode() == FleetListMode.LOCAL;
        PlayerFleetView mobile = !localMode ? FleetUiState.findSelectedMobileFleet(fleets) : null;
        LocalForceView local = localMode ? FleetUiState.findSelectedLocalForce(active) : null;
        String bodyId = "";
        if (local != null) {
            bodyId = local.bodyId();
        } else if (mobile != null) {
            bodyId = mobile.targetBodyId();
        }
        BodyEconomyView body = !bodyId.isEmpty() ? active.economy().body(bodyId).orElse(null) : null;
        boolean canChangeSlots = body != null
                && body.ownedByPlayer()
                && body.founded()
                && (local != null
                        || (mobile != null && mobile.status().statusCode() == FleetScreenHotspots.STATUS_DOCKED));
        boolean atHomePlanet = "amnesty.p5".equals(bodyId);

        FleetEquipmentCategory category = ui.fleet().compositionCategory();
        List<EquipmentSlotSpec> units = FleetEquipmentTables.unitSlots(category);
        List<EquipmentSlotSpec> weapons = local != null
                ? FleetEquipmentTables.planetForceAttachmentSlots(category)
                : (mobile != null
                        ? FleetEquipmentTables.attachmentSlots(mobile.kind(), category)
                        : FleetEquipmentTables.attachmentSlots(FleetKind.ARMY, category));
        Map<String, ResearchKnowledge> knowledge = new HashMap<>();
        for (ResearchProjectView proj : active.economy().research().projects()) {
            knowledge.put(proj.inventionId(), proj.knowledge());
        }

        TextCatalogue textCatalogue = ui.textCatalogue();
        var unitCaptions = new ArrayList<String>(units.size());
        var unitUsableRemote = new ArrayList<Boolean>(units.size());
        for (EquipmentSlotSpec unit : units) {
            boolean researched = knowledge.getOrDefault(unit.productId().value(), ResearchKnowledge.UNKNOWN)
                    != ResearchKnowledge.UNKNOWN;
            unitCaptions.add(researched ? textCatalogue.get(unit.displayNameKey()) : "");
            unitUsableRemote.add(unit.remoteStockIndex() > 0);
        }
        var weaponCaptions = new ArrayList<String>(weapons.size());
        var weaponUsableRemote = new ArrayList<Boolean>(weapons.size());
        for (EquipmentSlotSpec weapon : weapons) {
            boolean researched = knowledge.getOrDefault(weapon.productId().value(), ResearchKnowledge.UNKNOWN)
                    != ResearchKnowledge.UNKNOWN;
            weaponCaptions.add(researched ? textCatalogue.get(weapon.displayNameKey()) : "");
            weaponUsableRemote.add(weapon.remoteStockIndex() > 0);
        }
        return FleetScreenHotspots.groupCompositionHotspots(
                ui.fleet().isPlanetForceMode(),
                canChangeSlots,
                atHomePlanet,
                unitCaptions,
                unitUsableRemote,
                weaponCaptions,
                weaponUsableRemote,
                textCatalogue);
    }

    private static String resolveRosterSlotId(CampaignView.Active active, boolean mobileMode, int index0Based) {
        if (mobileMode) {
            List<PlayerFleetView> list = active.economy().fleets().playerFleets();
            return index0Based >= 0 && index0Based < list.size()
                    ? list.get(index0Based).id()
                    : "";
        }
        List<LocalForceView> list = active.localForces();
        return index0Based >= 0 && index0Based < list.size()
                ? list.get(index0Based).id()
                : "";
    }

    private static String currentFleetBodyId(CampaignView.Active active) {
        FleetRosterView fleets = active.economy().fleets();
        if (fleets.activeListMode() == FleetListMode.LOCAL) {
            LocalForceView lf = FleetUiState.findSelectedLocalForce(active);
            return lf != null ? lf.bodyId() : "";
        }
        PlayerFleetView pf = FleetUiState.findSelectedMobileFleet(fleets);
        return pf != null ? pf.targetBodyId() : "";
    }

    private static String currentGroupName(CampaignView.Active active) {
        FleetRosterView fleets = active.economy().fleets();
        if (fleets.activeListMode() == FleetListMode.LOCAL) {
            LocalForceView lf = FleetUiState.findSelectedLocalForce(active);
            return lf != null ? lf.name() : "";
        }
        PlayerFleetView pf = FleetUiState.findSelectedMobileFleet(fleets);
        return pf != null ? pf.name() : "";
    }

    private static boolean hasMovePilotOrCarrier(CampaignView.Active active, PlayerFleetView fleet) {
        if (fleet.kind() == FleetKind.CARRIER) {
            return true;
        }
        Integer pilotExp = active.economy().personnel().experience().get(StaffRole.PILOT);
        return pilotExp != null && pilotExp > 0;
    }
}
