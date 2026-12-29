package org.openreunion.session;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.session.workflow.SessionWorkflowState;

/** Assembles immutable {@link SessionProjection} read models from {@link SessionWorkflowState} without side effects. */
final class SessionProjectionAssembler {
    private AdmittedMediaSet binding;
    private MediaStateProjection.Admitted admitted;

    SessionProjection assemble(SessionId sessionId, long revision, SessionHealth health, SessionWorkflowState state) {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(health, "health");
        Objects.requireNonNull(state, "state");

        NavigationScreen activeScreen = state.activeScreen();
        boolean campaignCreated = state.hasCampaign();
        CampaignView campaign = state.publicCampaignView();
        boolean hasOpenManufacturingEditor = campaign instanceof CampaignView.Active active
                && active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open;
        boolean hasUnrepliedLocalDialogue = campaign instanceof CampaignView.Active active
                && active.economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer
                && !offer.replied();
        boolean hasLockedAlienReply = state.hasLockedAlienReply();
        boolean groundOffensiveAssignment = campaign instanceof CampaignView.Active active
                && active.economy().groundCombat().pendingAssignment().active()
                && active.economy().groundCombat().pendingAssignment().playerAttack();
        MediaStateProjection mediaProjection = buildMediaProjection(state);
        return new SessionProjection(
                sessionId,
                revision,
                health,
                activeScreen,
                campaignCreated,
                mediaProjection,
                state.improvementSelections(),
                campaign,
                state.saveRequestStatus(),
                legalNextCommandsFor(
                        health,
                        activeScreen,
                        state.mediaRetryDirectory().isPresent(),
                        state.hasPendingNotice(),
                        state.owedHourPending(),
                        state.hasLockedLocalReply(),
                        hasLockedAlienReply,
                        hasOpenManufacturingEditor,
                        hasUnrepliedLocalDialogue,
                        state.isTerminal(),
                        groundOffensiveAssignment));
    }

    private MediaStateProjection buildMediaProjection(SessionWorkflowState state) {
        MediaRejection rejection = state.lastRejection().orElse(null);
        AdmittedMediaSet current = state.admittedMedia().orElse(null);
        if (rejection != null || binding != current) {
            binding = null;
            admitted = null;
        }
        if (rejection != null) {
            return new MediaStateProjection.Rejected(rejection);
        }
        if (state.syntheticTestAdmission()) {
            return new MediaStateProjection.Admitted(
                    state.mediaRecipe().recipeId(),
                    state.mediaRecipe().recipeRevision(),
                    "synthetic-test-admission",
                    Map.of(),
                    1,
                    true);
        }
        if (admitted != null) {
            return admitted;
        }
        AdmittedMediaSet admittedMedia = current;
        if (admittedMedia != null) {
            var digests = new LinkedHashMap<String, String>();
            for (var entry : admittedMedia.membersByCanonicalPath().entrySet()) {
                digests.put(entry.getKey(), entry.getValue().sha256());
            }
            admitted = new MediaStateProjection.Admitted(
                    admittedMedia.recipeId(),
                    admittedMedia.recipeRevision(),
                    admittedMedia.editionLabel(),
                    digests,
                    admittedMedia.walkedEntryCount(),
                    false);
            binding = admittedMedia;
            return admitted;
        }
        return new MediaStateProjection.NotSelected(
                state.mediaRecipe().recipeId(), state.mediaRecipe().recipeRevision());
    }

    private static List<String> legalNextCommandsFor(
            SessionHealth health,
            NavigationScreen screen,
            boolean canRetryMedia,
            boolean hasPendingNotice,
            boolean owesHour,
            boolean hasLockedLocalReply,
            boolean hasLockedAlienReply,
            boolean hasOpenManufacturingEditor,
            boolean hasUnrepliedLocalDialogue,
            boolean terminal,
            boolean groundOffensiveAssignment) {
        if (health == SessionHealth.SESSION_FAULTED) {
            return List.of("loadSave");
        }
        if (screen == NavigationScreen.COMMAND_ROOM
                || screen == NavigationScreen.MAIN_COMPUTER
                || screen == NavigationScreen.COLONY_SURFACE
                || screen == NavigationScreen.COLONISATION
                || screen == NavigationScreen.COLONY_INFO
                || screen == NavigationScreen.PERSONNEL
                || screen == NavigationScreen.SPACE_LOCAL
                || screen == NavigationScreen.RESEARCH
                || screen == NavigationScreen.INFO_BUY
                || screen == NavigationScreen.STAR_MAP
                || screen == NavigationScreen.FLEET_CONTROL
                || screen == NavigationScreen.CARGO_MANIFEST
                || screen == NavigationScreen.DESTINATION_PICKER
                || screen == NavigationScreen.NEW_FLEET_GROUP
                || screen == NavigationScreen.GROUP_COMPOSITION
                || screen == NavigationScreen.TRADE_ROUTE_INSPECTOR
                || screen == NavigationScreen.SHIP_INFO
                || screen == NavigationScreen.MESSAGES_LOG
                || screen == NavigationScreen.ALIEN_TALK
                || screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.SPACE_COMBAT
                || screen == NavigationScreen.SPACE_COMBAT_RESULT
                || screen == NavigationScreen.GROUND_ASSIGNMENT
                || screen == NavigationScreen.GROUND_COMBAT
                || screen == NavigationScreen.GROUND_COMBAT_RESULT
                || screen == NavigationScreen.DEFEAT_ENDING
                || screen == NavigationScreen.VICTORY_ENDING
                || screen == NavigationScreen.CAMPAIGN_DISK) {
            if (terminal) {
                return switch (screen) {
                    case CAMPAIGN_DISK ->
                        List.of("loadSave", "returnToCommandRoom", "openMediaSelection", "requestExit");
                    case DEFEAT_ENDING -> List.of("openCampaignDisk", "requestExit");
                    case VICTORY_ENDING -> List.of("openCampaignDisk", "openMediaSelection", "requestExit");
                    default -> List.of("openCampaignDisk", "returnToCommandRoom", "requestExit");
                };
            }
            if (owesHour) {
                return List.of("advanceOpportunity", "requestSave", "cancelSave", "requestExit");
            }
            if (hasPendingNotice) {
                if (screen == NavigationScreen.CAMPAIGN_DISK) {
                    return List.of(
                            "acknowledgeNotice",
                            "acknowledgeDiscoveryNaming",
                            "requestSave",
                            "cancelSave",
                            "loadSave",
                            "openMediaSelection",
                            "requestExit");
                }
                return List.of(
                        "acknowledgeNotice", "acknowledgeDiscoveryNaming", "requestSave", "cancelSave", "requestExit");
            }
            if (hasLockedLocalReply && screen != NavigationScreen.CAMPAIGN_DISK) {
                return List.of("acknowledgeLocalReply", "openCampaignDisk", "requestSave", "cancelSave", "requestExit");
            }
            if (hasLockedAlienReply && screen != NavigationScreen.CAMPAIGN_DISK) {
                return List.of(
                        "acknowledgeAlienTalkReply", "openCampaignDisk", "requestSave", "cancelSave", "requestExit");
            }
            if (hasOpenManufacturingEditor) {
                return List.of(
                        "adjustManufacturingQuantity",
                        "confirmManufacturingOrder",
                        "cancelManufacturingOrder",
                        "advanceOpportunity",
                        "requestSave",
                        "cancelSave",
                        "requestExit");
            }
        }
        return switch (screen) {
            case MEDIA_BOOTSTRAP ->
                canRetryMedia
                        ? List.of("retryMedia", "selectMediaDirectory", "requestExit")
                        : List.of("selectMediaDirectory", "cancelMediaSelection", "requestExit");
            case ENTRY_MENU -> List.of("openNewGameSetup", "openEntryDisk", "openMediaSelection", "requestExit");
            case NEW_GAME_SETUP ->
                List.of("setImprovement", "advanceFromNewGameSetup", "returnToEntryMenu", "openMediaSelection");
            case HERO_SELECTION ->
                List.of("selectHero", "returnToNewGameSetup", "returnToEntryMenu", "openMediaSelection");
            case ENTRY_DISK -> List.of("loadSave", "returnToEntryMenu", "openMediaSelection", "requestExit");
            case COMMAND_ROOM ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "openColonySurface",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openStarMap",
                        "openFleetControl",
                        "openShipInfo",
                        "openMainComputer",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case MAIN_COMPUTER ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "selectMainComputerMode",
                        "openColonySurface",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openStarMap",
                        "openShipInfo",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case COLONY_SURFACE ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "selectBody",
                        "placeFacility",
                        "demolishFacility",
                        "deployMinerDroid",
                        "deployMinerStation",
                        "openColonization",
                        "openPlanetForces",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openStarMap",
                        "openShipInfo",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case COLONISATION ->
                List.of(
                        "toggleColonizationStarter",
                        "confirmColonization",
                        "cancelColonization",
                        "advanceOpportunity",
                        "requestSave",
                        "cancelSave",
                        "requestExit");
            case COLONY_INFO ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "selectBody",
                        "setColonyTax",
                        "deployStockSatellite",
                        "deployCarriedSatellite",
                        "deploySpySatellite",
                        "deploySpyShip",
                        "deploySolarSatellite",
                        "deployMinerStation",
                        "openColonization",
                        "openColonySurface",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openStarMap",
                        "openShipInfo",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case PERSONNEL ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "hireCandidate",
                        "selectAdvisorMenu",
                        "showAdvisorReply",
                        "acknowledgeAdvisorReply",
                        "requestCourseQuote",
                        "confirmCourseQuote",
                        "cancelCourseQuote",
                        "openColonySurface",
                        "openColonyInfo",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openStarMap",
                        "openShipInfo",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case SPACE_LOCAL ->
                hasUnrepliedLocalDialogue
                        ? List.of(
                                "advanceOpportunity",
                                "openLocalActor",
                                "chooseLocalQuestion",
                                "closeLocalDialogue",
                                "openColonySurface",
                                "openColonyInfo",
                                "openPersonnel",
                                "openResearch",
                                "openInfoBuy",
                                "openStarMap",
                                "openShipInfo",
                                "openMessagesLog",
                                "openCampaignDisk",
                                "returnToCommandRoom",
                                "requestSave",
                                "cancelSave",
                                "quickSave",
                                "requestExit")
                        : List.of(
                                "boostClock",
                                "advanceOpportunity",
                                "openLocalActor",
                                "chooseLocalQuestion",
                                "closeLocalDialogue",
                                "openColonySurface",
                                "openColonyInfo",
                                "openPersonnel",
                                "openResearch",
                                "openInfoBuy",
                                "openStarMap",
                                "openShipInfo",
                                "openMessagesLog",
                                "openCampaignDisk",
                                "returnToCommandRoom",
                                "requestSave",
                                "cancelSave",
                                "quickSave",
                                "requestExit");
            case RESEARCH ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "toggleResearch",
                        "openColonySurface",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openInfoBuy",
                        "openStarMap",
                        "openShipInfo",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case INFO_BUY ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "openManufacturingEditor",
                        "openColonySurface",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openStarMap",
                        "openShipInfo",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case STAR_MAP ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "selectBody",
                        "switchStarMapSystem",
                        "deployStockSatellite",
                        "deployCarriedSatellite",
                        "deploySpySatellite",
                        "deploySpyShip",
                        "deploySolarSatellite",
                        "openColonization",
                        "openDestinationPicker",
                        "initiateSpaceAttack",
                        "initiateGroundAssault",
                        "openColonySurface",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openShipInfo",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case FLEET_CONTROL ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "selectFleetListMode",
                        "selectFleetGroup",
                        "openCargoManifest",
                        "openGroupComposition",
                        "openTradeRouteInspector",
                        "openDestinationPicker",
                        "toggleFleetLaunchOrDock",
                        "disbandFleetGroup",
                        "deployCarriedSatellite",
                        "deploySpySatellite",
                        "deploySpyShip",
                        "deploySolarSatellite",
                        "deployMinerStation",
                        "openColonization",
                        "openColonySurface",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openStarMap",
                        "openShipInfo",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case CARGO_MANIFEST ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "transferCargoOre",
                        "transferCargoItem",
                        "openFleetControl",
                        "openColonySurface",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openStarMap",
                        "openShipInfo",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case DESTINATION_PICKER ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "selectBody",
                        "orderFleetMove",
                        "orderFleetInterstellarMove",
                        "createTradeRoute",
                        "cancelDestinationPicker",
                        "requestExit");
            case NEW_FLEET_GROUP ->
                List.of(
                        "setNewFleetEditorName",
                        "cycleNewFleetEditorKind",
                        "commitNewFleetGroup",
                        "cancelNewFleetEditor",
                        "requestExit");
            case GROUP_COMPOSITION ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "selectFleetGroup",
                        "beginGroupRename",
                        "renameFleetGroup",
                        "endGroupRename",
                        "adjustGroupUnit",
                        "adjustGroupAttachment",
                        "disbandFleetGroup",
                        "openTradeRouteBuilder",
                        "createTradeRoute",
                        "deleteTradeRoute",
                        "openTradeRouteInspector",
                        "openColonization",
                        "openFleetControl",
                        "openColonySurface",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openStarMap",
                        "openShipInfo",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case TRADE_ROUTE_INSPECTOR ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "selectFleetGroup",
                        "openShipInfo",
                        "openFleetControl",
                        "openGroupComposition",
                        "openColonySurface",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openStarMap",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case SHIP_INFO ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "openNewFleetEditor",
                        "openTradeRouteInspector",
                        "openColonySurface",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openStarMap",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case MESSAGES_LOG ->
                List.of(
                        "boostClock",
                        "advanceOpportunity",
                        "openColonySurface",
                        "openColonyInfo",
                        "openPersonnel",
                        "openAdvisorDialogue",
                        "openSpaceLocal",
                        "openResearch",
                        "openInfoBuy",
                        "openStarMap",
                        "openShipInfo",
                        "openMessagesLog",
                        "openCampaignDisk",
                        "returnToCommandRoom",
                        "requestSave",
                        "cancelSave",
                        "quickSave",
                        "requestExit");
            case CAMPAIGN_DISK ->
                List.of(
                        "requestSave",
                        "cancelSave",
                        "loadSave",
                        "advanceOpportunity",
                        "returnToCommandRoom",
                        "openMediaSelection",
                        "requestExit");
            case ALIEN_TALK ->
                hasLockedAlienReply
                        ? List.of(
                                "acknowledgeAlienTalkReply",
                                "openCampaignDisk",
                                "requestSave",
                                "cancelSave",
                                "requestExit")
                        : List.of("answerAlienTalk", "openCampaignDisk", "requestSave", "cancelSave", "requestExit");
            case ALIEN_SCENE -> List.of("dismissAlienScene", "requestExit");
            case SPACE_COMBAT ->
                List.of(
                        "stepSpaceCombat",
                        "retreatFromSpaceCombat",
                        "advanceOpportunity",
                        "requestSave",
                        "cancelSave",
                        "requestExit");
            case SPACE_COMBAT_RESULT ->
                List.of("endSpaceBattle", "advanceOpportunity", "requestSave", "cancelSave", "requestExit");
            case GROUND_ASSIGNMENT ->
                groundOffensiveAssignment
                        ? List.of(
                                "assignGroundUnitSlot",
                                "removeGroundUnitSlot",
                                "adjustGroundUnitSlot",
                                "cancelGroundAttack",
                                "startGroundBattle",
                                "advanceOpportunity",
                                "requestSave",
                                "cancelSave",
                                "requestExit")
                        : List.of(
                                "assignGroundUnitSlot",
                                "removeGroundUnitSlot",
                                "adjustGroundUnitSlot",
                                "startGroundBattle",
                                "advanceOpportunity",
                                "requestSave",
                                "cancelSave",
                                "requestExit");
            case GROUND_COMBAT ->
                List.of(
                        "stepGroundCombat",
                        "selectGroundUnit",
                        "issueGroundMoveOrder",
                        "issueGroundAttackOrder",
                        "toggleGroundCombatPause",
                        "retreatFromGroundCombat",
                        "advanceOpportunity",
                        "requestSave",
                        "cancelSave",
                        "requestExit");
            case GROUND_COMBAT_RESULT ->
                List.of("endGroundBattle", "advanceOpportunity", "requestSave", "cancelSave", "requestExit");
            case DEFEAT_ENDING -> List.of("openCampaignDisk", "requestExit");
            case VICTORY_ENDING -> List.of("openCampaignDisk", "openMediaSelection", "requestExit");
            case EXITED -> List.of();
        };
    }
}
