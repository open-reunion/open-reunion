package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;

/**
 * Isolated pointer, toolbar, and hotspot routing helper for Research-Design, Info-Buy, Star Map, Planet Info direct
 * satellite launch ({@code SZATELIT.PIC}/{@code SAT1..4.PIC}), Messages Log, and Credits.
 */
final class SurveyDesktopInput {
    private SurveyDesktopInput() {}

    static List<ScreenHotspot> resolveScreenHotspots(
            DefinitionCatalogue catalogue, CampaignView.Active active, NavigationScreen screen, DesktopUiState ui) {
        SurveyUiState survey = ui.survey();
        if (screen == NavigationScreen.CAMPAIGN_DISK && survey.isCreditsSubscreenActive()) {
            return SurveyScreenHotspots.emptyHotspots();
        }
        return switch (screen) {
            case RESEARCH -> buildResearchHotspots(catalogue, active, ui.textCatalogue());
            case INFO_BUY -> {
                if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open) {
                    yield SurveyScreenHotspots.emptyHotspots();
                }
                yield survey.isInfoBuyListMode()
                        ? SurveyScreenHotspots.infoBuySelectHotspots(survey.isInfoBuyShowPicture(), ui.textCatalogue())
                        : SurveyScreenHotspots.infoBuyHotspots(survey.isInfoBuyShowPicture(), ui.textCatalogue());
            }
            case STAR_MAP -> buildStarMapHotspots(catalogue, active, survey, ui.textCatalogue());
            case MESSAGES_LOG -> SurveyScreenHotspots.emptyHotspots();
            default -> List.of();
        };
    }

    static boolean handleToolbarCommand(
            DesktopScreenHost host, DesktopUiState ui, NavigationScreen screen, ToolbarCommand command) {
        var mediaSet = host.session().admittedMediaSet().orElse(null);
        var audio = host.audioController();
        SurveyUiState survey = ui.survey();
        switch (command) {
            case BACK_TO_MAIN -> {
                DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                if (screen == NavigationScreen.CAMPAIGN_DISK && survey.isCreditsSubscreenActive()) {
                    survey.setCreditsSubscreenActive(false);
                    ui.resetTypewriter();
                }
                survey.setStarMapSelectedFleetIdx(0);
                ui.setSurfaceShowingMine(false);
                host.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
                return true;
            }
            case RESEARCH_DESIGN -> {
                DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                host.dispatchFromUi(new GameCommand.OpenResearch());
                return true;
            }
            case INFO_BUY -> {
                DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                survey.setInfoBuyListMode(false);
                survey.setInfoBuyShowPicture(false);
                host.dispatchFromUi(new GameCommand.OpenInfoBuy());
                return true;
            }
            default -> {}
        }

        return switch (command) {
            case MESSAGES -> {
                DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                host.dispatchFromUi(new GameCommand.OpenMessagesLog());
                yield true;
            }
            case GAME_CREDITS -> {
                if (screen == NavigationScreen.CAMPAIGN_DISK) {
                    DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    ui.resetTypewriter();
                    survey.setCreditsSubscreenActive(true);
                    yield true;
                }
                yield false;
            }
            case GALACTIC_MAP, BODY_GALACTIC_MAP -> {
                if (command == ToolbarCommand.BODY_GALACTIC_MAP && DesktopInputSupport.isFleetScreen(screen)) {
                    yield false;
                }
                DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                String targetSysId = null;
                String targetZoomBody = "";
                if (host.session().gateway().readProjection().campaign() instanceof CampaignView.Active active) {
                    if (screen == NavigationScreen.COLONY_INFO || screen == NavigationScreen.COLONY_SURFACE) {
                        String selectedBodyId = active.economy().selectedBodyId();
                        var desc = DesktopWorldTextCatalogue.describeBodySurface(
                                host.session().catalogue(), selectedBodyId);
                        targetSysId = host.session()
                                .catalogue()
                                .systems()
                                .get(Math.clamp(
                                        desc.systemOrdinal() - 1,
                                        0,
                                        host.session().catalogue().systems().size() - 1))
                                .id()
                                .value();
                        targetZoomBody = DesktopWorldTextCatalogue.resolveZoomPlanetId(
                                host.session().catalogue(), selectedBodyId);
                    } else {
                        targetSysId = active.economy().starMap().selectedSystemId();
                    }
                }
                if (targetSysId != null && !targetSysId.isBlank()) {
                    survey.setStarMapSystemId(targetSysId);
                }
                survey.setStarMapZoomedBodyId(targetZoomBody);
                survey.setStarMapSelectedFleetIdx(0);
                ui.clearOrbitingFocusFollow();
                host.dispatchFromUi(new GameCommand.OpenStarMap());
                if (targetSysId != null
                        && (screen == NavigationScreen.COLONY_INFO || screen == NavigationScreen.COLONY_SURFACE)
                        && host.session().gateway().readProjection().campaign() instanceof CampaignView.Active activeNow
                        && StarMapMessagesAndCreditsRenderer.hasInterstellarAccess(activeNow.economy())
                        && activeNow.economy().starMap().knownSystemIds().contains(targetSysId)
                        && !targetSysId.equals(activeNow.economy().starMap().selectedSystemId())) {
                    host.dispatchFromUi(new GameCommand.SwitchStarMapSystem(targetSysId));
                    survey.setStarMapSystemId(targetSysId);
                    survey.setStarMapZoomedBodyId(targetZoomBody);
                }
                yield true;
            }
            case ZOOM_OUT -> {
                if (screen == NavigationScreen.STAR_MAP) {
                    DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    survey.setStarMapZoomedBodyId("");
                    survey.setStarMapSelectedFleetIdx(0);
                    ui.clearOrbitingFocusFollow();
                    yield true;
                }
                yield false;
            }
            case SELECT -> {
                if (screen == NavigationScreen.INFO_BUY) {
                    audio.playSfx(mediaSet, "select");
                    survey.setInfoBuyListMode(true);
                    yield true;
                }
                yield false;
            }
            case SELECT_OFF -> {
                if (screen == NavigationScreen.INFO_BUY) {
                    DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    survey.setInfoBuyListMode(false);
                    yield true;
                }
                yield false;
            }
            case PROJECT_UP, PROJECT_DOWN -> {
                if (screen == NavigationScreen.INFO_BUY
                        && host.session().gateway().readProjection().campaign() instanceof CampaignView.Active active) {
                    DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    List<ManufacturingEntryView> unlocked = SurveyUiState.unlockedEntries(active.economy());
                    if (!unlocked.isEmpty()) {
                        int delta = command == ToolbarCommand.PROJECT_UP ? -1 : 1;
                        int next = Math.clamp(survey.infoBuySelectedIndex() + delta, 0, unlocked.size() - 1);
                        survey.setInfoBuySelectedIndex(next, unlocked.size());
                    }
                    yield true;
                }
                yield false;
            }
            case BUY_ITEM -> {
                if (screen == NavigationScreen.INFO_BUY
                        && host.session().gateway().readProjection().campaign() instanceof CampaignView.Active active) {
                    List<ManufacturingEntryView> unlocked = SurveyUiState.unlockedEntries(active.economy());
                    if (!unlocked.isEmpty()) {
                        ManufacturingEntryView entry =
                                unlocked.get(Math.clamp(survey.infoBuySelectedIndex(), 0, unlocked.size() - 1));
                        CommandOutcome outcome =
                                host.dispatchFromUi(new GameCommand.OpenManufacturingEditor(entry.recipeId()));
                        if (outcome.status() == CommandStatus.APPLIED) {
                            DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                            survey.setInfoBuyShowPicture(false);
                            survey.clearInfoBuyOreShortFlash();
                        } else if (DesktopInputSupport.hasLocalisedKey(
                                        outcome.localisedDetail(), TextKey.REJECT_MFG_NO_SPACE_STATION)
                                || DesktopInputSupport.hasLocalisedKey(
                                        outcome.localisedDetail(), TextKey.REJECT_CAPITAL_SHIP_LIMIT)) {
                            String detail = DesktopInputSupport.formatOutcomeDetail(outcome, ui.textCatalogue());
                            ui.showLocalModal("shop:station", DesktopDialogueTextCatalogue.wrapLines(detail, 48, 4));
                        }
                    }
                    yield true;
                }
                yield false;
            }
            case ADD_ONE, MINUS_ONE, ADD_TEN, MINUS_TEN -> {
                if (screen == NavigationScreen.INFO_BUY) {
                    int delta = switch (command) {
                        case ADD_ONE -> 1;
                        case MINUS_ONE -> -1;
                        case ADD_TEN -> 10;
                        default -> -10;
                    };
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.AdjustManufacturingQuantity(delta));
                    if (outcome.status() == CommandStatus.APPLIED) {
                        DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                    }
                    if (outcome.projection().campaign() instanceof CampaignView.Active active
                            && active.economy().manufacturing().editor()
                                    instanceof ActiveManufacturingEditorView.Open open) {
                        if (open.creditsExceededOnLastAdjust()) {
                            ui.triggerCreditsFlash();
                        }
                        if (!open.shortOresOnLastAdjust().isEmpty()) {
                            survey.triggerInfoBuyOreShortFlash(open.shortOresOnLastAdjust());
                        } else {
                            survey.clearInfoBuyOreShortFlash();
                        }
                    }
                    yield true;
                }
                yield false;
            }
            case OK_BUY -> {
                if (screen == NavigationScreen.INFO_BUY) {
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.ConfirmManufacturingOrder());
                    if (outcome.status() == CommandStatus.APPLIED) {
                        DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                        survey.setInfoBuyShowPicture(true);
                        survey.clearInfoBuyOreShortFlash();
                    }
                    yield true;
                }
                yield false;
            }
            case CANCEL_BUY -> {
                if (screen == NavigationScreen.INFO_BUY) {
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.CancelManufacturingOrder());
                    if (outcome.status() == CommandStatus.APPLIED) {
                        DesktopToolbarActions.playCommandSfx(audio, mediaSet, command);
                        survey.setInfoBuyShowPicture(true);
                        survey.clearInfoBuyOreShortFlash();
                    }
                    yield true;
                }
                yield false;
            }
            case ADD_SATELLITE_STOCK -> {
                if ((screen == NavigationScreen.COLONY_INFO
                                || (screen == NavigationScreen.COLONY_SURFACE && !ui.isSurfaceShowingMine()))
                        && host.session().gateway().readProjection().campaign() instanceof CampaignView.Active active) {
                    DesktopToolbarActions.handleDeployCommand(
                            host, audio, mediaSet, survey, active.economy().selectedBodyId(), command);
                    yield true;
                }
                yield false;
            }
            case ADD_SATELLITE, ADD_SPY_SAT, ADD_SPY_SHIP, ADD_SOLAR_SAT -> {
                if ((screen == NavigationScreen.COLONY_INFO
                                || (screen == NavigationScreen.COLONY_SURFACE && !ui.isSurfaceShowingMine()))
                        && host.session().gateway().readProjection().campaign() instanceof CampaignView.Active active) {
                    DesktopToolbarActions.handleDeployCommand(
                            host, audio, mediaSet, survey, active.economy().selectedBodyId(), command);
                    yield true;
                }
                yield false;
            }
            case ADD_MINER_STATION -> {
                if ((screen == NavigationScreen.COLONY_INFO || screen == NavigationScreen.COLONY_SURFACE)
                        && host.session().gateway().readProjection().campaign() instanceof CampaignView.Active active) {
                    String targetBodyId = active.economy().selectedBodyId();
                    if (DesktopToolbarResolver.canAddMinerStation(active, targetBodyId)) {
                        CommandOutcome outcome = host.dispatchFromUi(new GameCommand.DeployMinerStation(targetBodyId));
                        if (outcome.status() == CommandStatus.APPLIED) {
                            audio.playSfx(mediaSet, "addstat");
                        }
                    }
                    yield true;
                }
                yield false;
            }
            case COLONISATION -> {
                if ((screen == NavigationScreen.COLONY_INFO
                                || screen == NavigationScreen.COLONY_SURFACE
                                || screen == NavigationScreen.FLEET_CONTROL)
                        && host.session().gateway().readProjection().campaign() instanceof CampaignView.Active active) {
                    String targetBodyId;
                    if (screen == NavigationScreen.FLEET_CONTROL) {
                        PlayerFleetView sel = FleetUiState.findSelectedMobileFleet(
                                active.economy().fleets());
                        targetBodyId = sel != null ? sel.targetBodyId() : "";
                    } else {
                        targetBodyId = active.economy().selectedBodyId();
                    }
                    if (!targetBodyId.isBlank()
                            && DesktopToolbarResolver.canColonise(host.session().catalogue(), active, targetBodyId)) {
                        CommandOutcome outcome = host.dispatchFromUi(new GameCommand.OpenColonisation(targetBodyId));
                        if (outcome.status() == CommandStatus.APPLIED) {
                            audio.playSfx(mediaSet, "buildcol");
                        } else {
                            audio.playSfx(mediaSet, "hiba");
                            if (DesktopInputSupport.hasLocalisedKey(
                                            outcome.localisedDetail(), TextKey.REJECT_COLONISATION_BUILDER)
                                    || DesktopInputSupport.hasLocalisedKey(
                                            outcome.localisedDetail(), TextKey.SURFACE_BUILD_NO_BUILDER)) {
                                String detail = DesktopInputSupport.formatOutcomeDetail(outcome, ui.textCatalogue());
                                ui.showLocalModal("colonise:builder", List.of("  " + detail + "  "));
                            }
                        }
                    }
                    yield true;
                }
                yield false;
            }
            case ATTACK -> {
                if (screen == NavigationScreen.STAR_MAP
                        && !survey.starMapZoomedBodyId().isEmpty()
                        && host.session().gateway().readProjection().campaign() instanceof CampaignView.Active active) {
                    var tabs = StarMapOrbitalTabs.zoomedOrbitalTabs(
                            host.session().catalogue(), active, survey.starMapZoomedBodyId());
                    int selIdx = survey.starMapSelectedFleetIdx();
                    var selTab = tabs.stream()
                            .filter(t -> t.slotIndex() == selIdx)
                            .findFirst()
                            .orElse(null);
                    if (selTab == null || selTab.foreignFleet() == null) {
                        yield false;
                    }
                    var vf = selTab.foreignFleet();
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.InitiateSpaceAttack(
                            survey.starMapZoomedBodyId(), vf.factionId(), vf.forceNumber()));
                    if (outcome.status() == CommandStatus.APPLIED) {
                        audio.playSfx(mediaSet, "attack");
                    } else {
                        audio.playSfx(mediaSet, "hiba");
                        ui.showLocalModal(
                                "combat:attack",
                                List.of(" " + DesktopInputSupport.formatOutcomeDetail(outcome, ui.textCatalogue())
                                        + " "));
                    }
                    yield true;
                }
                yield false;
            }
            case GROUND_WAR -> {
                if (screen == NavigationScreen.STAR_MAP
                        && !survey.starMapZoomedBodyId().isEmpty()
                        && host.session().gateway().readProjection().campaign() instanceof CampaignView.Active active) {
                    var tabs = StarMapOrbitalTabs.zoomedOrbitalTabs(
                            host.session().catalogue(), active, survey.starMapZoomedBodyId());
                    int selIdx = survey.starMapSelectedFleetIdx();
                    var selTab = tabs.stream()
                            .filter(t -> t.slotIndex() == selIdx)
                            .findFirst()
                            .orElse(null);
                    if (selTab == null || selTab.playerFleet() == null) {
                        yield false;
                    }
                    PlayerFleetView pf = selTab.playerFleet();
                    CommandOutcome outcome =
                            host.dispatchFromUi(new GameCommand.InitiateGroundAssault(pf.id(), pf.targetBodyId()));
                    if (outcome.status() == CommandStatus.APPLIED) {
                        audio.playSfx(mediaSet, "attack");
                    } else {
                        audio.playSfx(mediaSet, "hiba");
                        ui.showLocalModal(
                                "combat:ground",
                                List.of(" " + DesktopInputSupport.formatOutcomeDetail(outcome, ui.textCatalogue())
                                        + " "));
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
            int activeButtons,
            int sy) {
        var mediaSet = host.session().admittedMediaSet().orElse(null);
        var audio = host.audioController();
        SurveyUiState survey = ui.survey();

        switch (screen) {
            case RESEARCH -> {
                int slot = hotspot.logicalId();
                if (slot < 1 || slot > SurveyScreenHotspots.RESEARCH_SLOT_COUNT) {
                    return true;
                }
                List<ResearchProjectView> projects = active.economy().research().projects();
                if (slot - 1 >= projects.size()) {
                    return true;
                }
                ResearchProjectView proj = projects.get(slot - 1);
                ResearchKnowledge state = proj.knowledge();
                boolean maskedDevice = "hyperspace-drive".equals(proj.inventionId())
                        && !active.economy().research().deviceRevealed();
                if (state == ResearchKnowledge.UNKNOWN || maskedDevice) {
                    return true;
                }
                survey.setResearchSelectedSlot(slot);
                if (state == ResearchKnowledge.DONE) {
                    survey.inspectCompleted(slot);
                    audio.playSfx(mediaSet, "designre");
                    return true;
                }
                CommandOutcome outcome = host.dispatchFromUi(new GameCommand.ToggleResearch(proj.inventionId()));
                if (outcome.status() == CommandStatus.APPLIED) {
                    boolean activeNow = state == ResearchKnowledge.DEVELOPING || state == ResearchKnowledge.ANALYSING;
                    audio.playSfx(mediaSet, activeNow ? "designab" : "startdes");
                    survey.animateResearchChange(projects, slot, activeNow);
                }
                return true;
            }
            case INFO_BUY -> {
                List<ManufacturingEntryView> unlocked = SurveyUiState.unlockedEntries(active.economy());
                int id = hotspot.logicalId();
                if (id == 1) {
                    if (!unlocked.isEmpty()) {
                        audio.playSfx(mediaSet, "x");
                        survey.setInfoBuyShowPicture(!survey.isInfoBuyShowPicture());
                    }
                    return true;
                }
                if (!survey.isInfoBuyListMode() && id == 2) {
                    audio.playSfx(mediaSet, "select");
                    survey.setInfoBuyListMode(true);
                    return true;
                }
                if (survey.isInfoBuyListMode()) {
                    if (id == 2 && !unlocked.isEmpty()) {
                        int rowOffset = Math.clamp((sy - 55) / 9, 0, 12);
                        int clickedIdx = survey.infoBuyListTop() + rowOffset;
                        if (clickedIdx < unlocked.size()) {
                            audio.playSfx(mediaSet, "x");
                            survey.setInfoBuySelectedIndex(clickedIdx, unlocked.size());
                        }
                    } else if (id == 3 || id == 4) {
                        survey.beginInfoBuyScrollHold(-1, unlocked.size());
                        ui.setActiveHold(DesktopUiState.ActiveHold.INFO_BUY_SCROLL_UP);
                    } else if (id == 5 || id == 6) {
                        survey.beginInfoBuyScrollHold(1, unlocked.size());
                        ui.setActiveHold(DesktopUiState.ActiveHold.INFO_BUY_SCROLL_DOWN);
                    }
                    return true;
                }
                return true;
            }
            case STAR_MAP -> {
                int id = hotspot.logicalId();
                String zoomBodyId = survey.starMapZoomedBodyId();
                boolean rightClick = (activeButtons & PointerButtons.RIGHT_BUTTON_BIT) != 0;
                if (zoomBodyId.isEmpty() && id >= 1 && id <= 8) {
                    var systems = host.session().catalogue().systems();
                    if (id - 1 < systems.size()) {
                        String sysId = systems.get(id - 1).id().value();
                        if (active.economy().starMap().knownSystemIds().contains(sysId)) {
                            CommandOutcome outcome = host.dispatchFromUi(new GameCommand.SwitchStarMapSystem(sysId));
                            if (outcome.status() == CommandStatus.APPLIED) {
                                audio.playSfx(mediaSet, "x");
                                survey.setStarMapSystemId(sysId);
                                survey.setStarMapSelectedFleetIdx(0);
                                ui.clearOrbitingFocusFollow();
                            }
                        }
                    }
                    return true;
                }
                if (!zoomBodyId.isEmpty() && id >= 1 && id <= 18) {
                    List<StarMapOrbitalTabs.ZoomedFleetTab> tabs =
                            StarMapOrbitalTabs.zoomedOrbitalTabs(host.session().catalogue(), active, zoomBodyId);
                    StarMapOrbitalTabs.ZoomedFleetTab clickedTab = null;
                    for (var tab : tabs) {
                        if (tab.slotIndex() == id) {
                            clickedTab = tab;
                            break;
                        }
                    }
                    if (clickedTab != null) {
                        if (clickedTab.playerFleet() != null) {
                            PlayerFleetView pf = clickedTab.playerFleet();
                            host.dispatchFromUi(new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
                            host.dispatchFromUi(new GameCommand.SelectFleetGroup(pf.id()));
                            if (rightClick) {
                                audio.playSfx(mediaSet, "controll");
                                host.dispatchFromUi(new GameCommand.OpenFleetControl());
                            } else {
                                audio.playSfx(mediaSet, "x");
                                survey.setStarMapSelectedFleetIdx(id);
                            }
                        } else if (clickedTab.foreignFleet() != null) {
                            audio.playSfx(mediaSet, "x");
                            if (!rightClick) {
                                survey.setStarMapSelectedFleetIdx(id);
                            }
                        }
                    }
                    return true;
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
                if (rightClick) {
                    audio.playSfx(mediaSet, "planetin");
                    host.dispatchFromUi(new GameCommand.SelectBody(clicked.bodyId()));
                    host.dispatchFromUi(new GameCommand.OpenColonyInfo());
                    return true;
                }
                if (survey.starMapZoomedBodyId().isEmpty()) {
                    audio.playSfx(mediaSet, "planet");
                    survey.setStarMapZoomedBodyId(clicked.bodyId());
                    survey.setStarMapSelectedFleetIdx(0);
                    ui.clearOrbitingFocusFollow();
                } else {
                    audio.playSfx(mediaSet, "surface");
                    host.dispatchFromUi(new GameCommand.SelectBody(clicked.bodyId()));
                    host.dispatchFromUi(new GameCommand.OpenColonySurface());
                }
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    static boolean isInfoBuyScrollHoldHit(boolean up, int sx, int sy) {
        for (ScreenHotspot hotspot : SurveyScreenHotspots.infoBuySelectHotspots(false)) {
            int id = hotspot.logicalId();
            boolean matchingId = up ? (id == 3 || id == 4) : (id == 5 || id == 6);
            if (matchingId && hotspot.bounds().contains(sx, sy)) {
                return true;
            }
        }
        return false;
    }

    private static List<ScreenHotspot> buildResearchHotspots(
            DefinitionCatalogue catalogue, CampaignView.Active active, TextCatalogue textCatalogue) {
        String[] captions = new String[SurveyScreenHotspots.RESEARCH_SLOT_COUNT];
        boolean[] available = new boolean[SurveyScreenHotspots.RESEARCH_SLOT_COUNT];
        List<ResearchProjectView> projects = active.economy().research().projects();
        var inventions = catalogue.inventions();
        boolean deviceRevealed = active.economy().research().deviceRevealed();
        for (int i = 0; i < SurveyScreenHotspots.RESEARCH_SLOT_COUNT && i < inventions.size(); i++) {
            ResearchKnowledge knowledge = i < projects.size() ? projects.get(i).knowledge() : ResearchKnowledge.UNKNOWN;
            String invId = inventions.get(i).id().value();
            if (knowledge == ResearchKnowledge.UNKNOWN
                    || (i + 1 == 14 && "hyperspace-drive".equals(invId) && !deviceRevealed)) {
                if (i + 1 == 14) {
                    available[i] = true;
                    captions[i] = textCatalogue.get(TextKey.RESEARCH_UNKNOWN);
                }
            } else {
                available[i] = true;
                captions[i] = DesktopResearchAndLogTextCatalogue.inventionResearchName(catalogue, invId, textCatalogue);
            }
        }
        return SurveyScreenHotspots.researchHotspots(captions, available);
    }

    private static List<ScreenHotspot> buildStarMapHotspots(
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            SurveyUiState survey,
            TextCatalogue textCatalogue) {
        List<String> sysNames = List.of();
        String zoomBodyId = survey.starMapZoomedBodyId();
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
        var out = new ArrayList<ScreenHotspot>(SurveyScreenHotspots.starMapHotspotsInHitOrder(placements, sysNames));
        if (!zoomBodyId.isEmpty()) {
            out.addAll(StarMapOrbitalTabs.zoomedFleetTabHotspots(catalogue, active, zoomBodyId, textCatalogue));
        }
        return List.copyOf(out);
    }
}
