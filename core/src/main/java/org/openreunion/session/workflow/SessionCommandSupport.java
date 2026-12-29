package org.openreunion.session.workflow;

import java.util.List;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;

/** Shared screen predicates, readiness guards, terminal rejections, and settled screen transitions. */
final class SessionCommandSupport {
    private SessionCommandSupport() {}

    static boolean applySettledScreenTransition(
            SessionWorkflowState state, CampaignState campaign, SaveStorage saveStorage) {
        return switch (campaign.consumeSettledScreenTransition()) {
            case HourSequence.PendingScreenTransition.None() -> false;
            case HourSequence.PendingScreenTransition.EnterAlienTalk _ -> {
                state.clearSuspendedInteractionScreen();
                state.activeScreen(NavigationScreen.ALIEN_TALK);
                campaign.writeRollingCandidateOnScreenEntry(saveStorage);
                yield true;
            }
            case HourSequence.PendingScreenTransition.EnterAlienScene(int _) -> {
                state.clearSuspendedInteractionScreen();
                state.activeScreen(NavigationScreen.ALIEN_SCENE);
                yield true;
            }
            case HourSequence.PendingScreenTransition.EnterSpaceCombat(PendingSpaceEncounter _) -> {
                state.clearSuspendedInteractionScreen();
                state.activeScreen(
                        campaign.hasActiveSpaceResult()
                                ? NavigationScreen.SPACE_COMBAT_RESULT
                                : NavigationScreen.SPACE_COMBAT);
                campaign.writeRollingCandidateOnScreenEntry(saveStorage);
                yield true;
            }
        };
    }

    static CampaignState requireActiveNonDiskCampaign(SessionWorkflowState state) {
        CampaignState campaign = state.campaign().orElse(null);
        NavigationScreen screen = state.activeScreen();
        if (campaign == null
                || !isCampaignScreen(screen)
                || screen == NavigationScreen.CAMPAIGN_DISK
                || campaign.isTerminal()
                || campaign.hasPendingNotice()) {
            return null;
        }
        return campaign;
    }

    static CampaignState requireReadyEconomyCampaign(SessionWorkflowState state) {
        CampaignState campaign = requireActiveNonDiskCampaign(state);
        if (campaign == null
                || campaign.hasOpenManufacturingEditor()
                || campaign.hasOpenColonisationEditor()
                || state.activeScreen() == NavigationScreen.COLONISATION) {
            return null;
        }
        return campaign;
    }

    static CommandDispatchResult rejectNotReadyForEconomy(SessionWorkflowState state) {
        CampaignState campaign = state.campaign().orElse(null);
        if (campaign != null && campaign.isTerminal()) {
            return terminalRejection(campaign);
        }
        if (campaign != null && campaign.hasPendingNotice()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Acknowledge the blocking notice before issuing economy commands");
        }
        if (campaign != null && campaign.hasOpenManufacturingEditor()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Confirm or cancel the manufacturing quantity editor before issuing other commands");
        }
        if ((campaign != null && campaign.hasOpenColonisationEditor())
                || state.activeScreen() == NavigationScreen.COLONISATION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Confirm or cancel colonisation before issuing other commands");
        }
        return new CommandDispatchResult.Rejected(
                RejectionReason.WRONG_PHASE,
                "Command requires an active non-Disk campaign screen, active is " + state.activeScreen());
    }

    static CommandDispatchResult.Rejected terminalRejection(CampaignState campaign) {
        String message = campaign.isTerminalVictory()
                ? "Campaign ended after Earth liberation; only disk, media selection, or exit is permitted"
                : "Campaign ended after home colony loss; only load or exit is permitted";
        return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, message);
    }

    static List<String> terminalOutcomeChangedIdentities(SessionWorkflowState state, CampaignState campaign) {
        state.clearSuspendedInteractionScreen();
        if (campaign.isTerminalVictory()) {
            state.activeScreen(NavigationScreen.VICTORY_ENDING);
            boolean failedSave =
                    state.failPendingSaveOnTerminal("Terminal victory cannot be saved as a continuing game");
            return failedSave ? List.of("campaign", "save", "navigation") : List.of("campaign", "navigation");
        }
        state.activeScreen(NavigationScreen.DEFEAT_ENDING);
        boolean failedSave =
                state.failPendingSaveOnTerminal("Terminal home colony loss cannot be saved as a continuing game");
        return failedSave ? List.of("campaign", "save", "navigation") : List.of("campaign", "navigation");
    }

    static boolean isCampaignScreen(NavigationScreen screen) {
        return screen == NavigationScreen.COMMAND_ROOM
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
                || isCombatScreen(screen)
                || screen == NavigationScreen.DEFEAT_ENDING
                || screen == NavigationScreen.VICTORY_ENDING
                || screen == NavigationScreen.CAMPAIGN_DISK;
    }

    static boolean isCombatScreen(NavigationScreen screen) {
        return screen == NavigationScreen.SPACE_COMBAT
                || screen == NavigationScreen.SPACE_COMBAT_RESULT
                || screen == NavigationScreen.GROUND_ASSIGNMENT
                || screen == NavigationScreen.GROUND_COMBAT
                || screen == NavigationScreen.GROUND_COMBAT_RESULT;
    }
}
