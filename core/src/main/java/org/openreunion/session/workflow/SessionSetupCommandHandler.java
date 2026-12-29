package org.openreunion.session.workflow;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
import org.openreunion.definitions.StandardCampaignKeys.Facilities;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.initialisation.CampaignInitialiser;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.model.HeroId;
import org.openreunion.preferences.Improvement;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;

/** Handles media admission/recovery, entry menu navigation, Improvement setup, campaign start, and session exit. */
final class SessionSetupCommandHandler {
    private SessionSetupCommandHandler() {}

    static CommandDispatchResult handleSelectMedia(SessionWorkflowState state, Path directory) {
        if (state.activeScreen() != NavigationScreen.MEDIA_BOOTSTRAP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "SelectMediaDirectory requires MEDIA_BOOTSTRAP screen, active is " + state.activeScreen());
        }
        MediaAdmissionResult result = MediaAdmission.admit(directory, state.mediaRecipe());
        if (result instanceof MediaAdmissionResult.Admitted(AdmittedMediaSet mediaSet)) {
            state.admitMedia(mediaSet);
            return new CommandDispatchResult.Applied(
                    "Admitted original media recipe " + mediaSet.recipeId() + " rev " + mediaSet.recipeRevision(),
                    List.of("media", "navigation"));
        }
        var rejected = (MediaAdmissionResult.Rejected) result;
        state.rejectMedia(rejected.rejection());
        return new CommandDispatchResult.Rejected(
                RejectionReason.MEDIA_REJECTED, rejected.rejection().detail());
    }

    static CommandDispatchResult handleRetryMedia(SessionWorkflowState state) {
        var directory = state.mediaRetryDirectory();
        if (state.activeScreen() != NavigationScreen.MEDIA_BOOTSTRAP || directory.isEmpty()) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "No interrupted media to retry");
        }
        return handleSelectMedia(state, directory.orElseThrow());
    }

    static CommandDispatchResult handleCancelMedia(SessionWorkflowState state) {
        if (state.activeScreen() != NavigationScreen.MEDIA_BOOTSTRAP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "CancelMediaSelection requires MEDIA_BOOTSTRAP screen, active is " + state.activeScreen());
        }
        if (state.hasAdmittedMedia()) {
            state.clearLastRejection();
            state.activeScreen(state.cancelMediaReturnScreen());
            return new CommandDispatchResult.Applied(
                    "Cancelled media reselection; retained admitted media", List.of("navigation"));
        }
        if (state.mediaRetryDirectory().isPresent()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.MEDIA_REJECTED, "Media directory selection was cancelled");
        }
        var rejection = new MediaRejection(
                MediaRejectionReason.CANCELLED,
                "",
                "",
                state.mediaRecipe().recipeId(),
                state.mediaRecipe().recipeRevision(),
                "Media directory selection was cancelled; select a valid original media directory or exit.");
        state.rejectMedia(rejection);
        return new CommandDispatchResult.Rejected(RejectionReason.MEDIA_REJECTED, rejection.detail());
    }

    static CommandDispatchResult handleOpenMediaSelection(SessionWorkflowState state) {
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.ENTRY_MENU
                && screen != NavigationScreen.NEW_GAME_SETUP
                && screen != NavigationScreen.HERO_SELECTION
                && screen != NavigationScreen.ENTRY_DISK
                && screen != NavigationScreen.CAMPAIGN_DISK
                && screen != NavigationScreen.VICTORY_ENDING) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cannot open media selection from screen " + screen);
        }
        state.openMediaSelection();
        return new CommandDispatchResult.Applied("Opened media selection", List.of("navigation"));
    }

    static CommandDispatchResult handleOpenNewGameSetup(SessionWorkflowState state) {
        NavigationScreen screen = state.activeScreen();
        if (screen == NavigationScreen.MEDIA_BOOTSTRAP && !state.hasAdmittedMedia()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.MEDIA_NOT_ADMITTED,
                    "Valid original media must be admitted before entering New Game setup");
        }
        if (screen != NavigationScreen.ENTRY_MENU) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "OpenNewGameSetup requires ENTRY_MENU screen, active is " + screen);
        }
        state.activeScreen(NavigationScreen.NEW_GAME_SETUP);
        return new CommandDispatchResult.Applied("Opened New Game setup", List.of("navigation"));
    }

    static CommandDispatchResult handleOpenEntryDisk(SessionWorkflowState state) {
        NavigationScreen screen = state.activeScreen();
        if (screen == NavigationScreen.MEDIA_BOOTSTRAP && !state.hasAdmittedMedia()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.MEDIA_NOT_ADMITTED,
                    "Valid original media must be admitted before opening entry Disk");
        }
        if (screen != NavigationScreen.ENTRY_MENU) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "OpenEntryDisk requires ENTRY_MENU screen, active is " + screen);
        }
        state.activeScreen(NavigationScreen.ENTRY_DISK);
        return new CommandDispatchResult.Applied("Opened entry Disk", List.of("navigation"));
    }

    static CommandDispatchResult handleSetImprovement(
            SessionWorkflowState state, Improvement improvement, boolean enabled) {
        if (state.activeScreen() != NavigationScreen.NEW_GAME_SETUP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "SetImprovement requires NEW_GAME_SETUP screen, active is " + state.activeScreen());
        }
        state.improvementSelections(state.improvementSelections().with(improvement, enabled));
        return new CommandDispatchResult.Applied(
                "Set " + improvement.stableId() + " to " + enabled, List.of(improvement.stableId()));
    }

    static CommandDispatchResult handleAdvanceFromSetup(SessionWorkflowState state) {
        if (state.activeScreen() != NavigationScreen.NEW_GAME_SETUP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "AdvanceFromNewGameSetup requires NEW_GAME_SETUP screen, active is " + state.activeScreen());
        }
        state.activeScreen(NavigationScreen.HERO_SELECTION);
        return new CommandDispatchResult.Applied("Opened Hero selection", List.of("navigation"));
    }

    static CommandDispatchResult handleSelectHero(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            Supplier<SemanticRandom> newGameRandom,
            long currentRevision,
            HeroId hero) {
        if (state.activeScreen() != NavigationScreen.HERO_SELECTION || state.hasCampaign()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "SelectHero requires HERO_SELECTION screen without an active campaign, active is "
                            + state.activeScreen());
        }
        if (!state.hasAdmittedMedia()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.MEDIA_NOT_ADMITTED,
                    "Valid original media must be admitted before starting a campaign");
        }
        Objects.requireNonNull(catalogue, "catalogue");

        SemanticRandom random = newGameRandom.get();
        InitialisedCampaign initialised;
        if (state.syntheticTestAdmission()) {
            OrderedEntityRegistry<FacilityInstallation> baselineFacilities = syntheticServiceBaseline(catalogue);
            initialised = CampaignInitialiser.initialiseSeed(
                    catalogue, state.seed(), baselineFacilities, hero, state.improvementSelections(), random);
        } else {
            AdmittedMediaSet admittedMedia = state.admittedMedia().orElseThrow();
            try {
                initialised = CampaignInitialiser.initialise(
                        catalogue, state.seed(), admittedMedia, hero, state.improvementSelections(), random);
                if (state.isPositionedNoticeTesting()
                        && initialised.facilities().size() == 0) {
                    OrderedEntityRegistry<FacilityInstallation> baseline = syntheticServiceBaseline(catalogue);
                    baseline.orderedEntries()
                            .forEach(entry -> initialised.facilities().create(_ -> entry.value()));
                }
            } catch (MediaVerificationException ex) {
                state.recordMediaFailure(ex.rejection());
                return new CommandDispatchResult.Rejected(
                        RejectionReason.MEDIA_REJECTED, ex.rejection().detail());
            }
        }

        var campaign = new CampaignState(state.lock(), initialised, catalogue);
        if (state.isPositionedNoticeTesting()) {
            campaign.enableWorkingDeveloperForTesting();
            campaign.technology().schedule(Inventions.SATELLITE_CARRIER, 1, 0, random);
        }
        campaign.initialiseRollingCandidate(currentRevision + 1, catalogue, NavigationScreen.COMMAND_ROOM);
        state.installCampaign(campaign);
        state.activeScreen(NavigationScreen.COMMAND_ROOM);
        return new CommandDispatchResult.Applied(
                "Initialised campaign with " + hero.displayName() + " and entered Command Room",
                List.of("campaign", "navigation"));
    }

    static CommandDispatchResult handleReturnToEntryMenu(SessionWorkflowState state) {
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.NEW_GAME_SETUP
                && screen != NavigationScreen.HERO_SELECTION
                && screen != NavigationScreen.ENTRY_DISK) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "ReturnToEntryMenu is not legal from screen " + screen);
        }
        state.activeScreen(NavigationScreen.ENTRY_MENU);
        return new CommandDispatchResult.Applied("Returned to entry menu", List.of("navigation"));
    }

    static CommandDispatchResult handleReturnToSetup(SessionWorkflowState state) {
        if (state.activeScreen() != NavigationScreen.HERO_SELECTION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "ReturnToNewGameSetup requires HERO_SELECTION screen, active is " + state.activeScreen());
        }
        state.activeScreen(NavigationScreen.NEW_GAME_SETUP);
        return new CommandDispatchResult.Applied("Returned to New Game setup", List.of("navigation"));
    }

    static CommandDispatchResult handleRequestExit(SessionWorkflowState state) {
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.MEDIA_BOOTSTRAP
                && screen != NavigationScreen.ENTRY_MENU
                && screen != NavigationScreen.ENTRY_DISK
                && !SessionCommandSupport.isCampaignScreen(screen)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "RequestExit is not legal from screen " + screen);
        }
        state.cancelPendingSaveOnExit();
        state.activeScreen(NavigationScreen.EXITED);
        return new CommandDispatchResult.Terminal("Exited session", List.of("navigation"));
    }

    static OrderedEntityRegistry<FacilityInstallation> syntheticServiceBaseline(DefinitionCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        var registry = OrderedEntityRegistry.<FacilityInstallation>create(EntityKind.FACILITY);
        if (catalogue.facilityTypes().isEmpty()) {
            return registry;
        }
        var home = Bodies.NEW_EARTH;
        var ids = catalogue.facilityTypes().stream().map(f -> f.id()).collect(Collectors.toSet());
        if (ids.contains(Facilities.COMMAND_CENTRE)) {
            registry.create(_ -> new FacilityInstallation(
                    Facilities.COMMAND_CENTRE,
                    new FacilityInstallation.Site(home, 1, 1),
                    new FacilityInstallation.Work(0, 100),
                    new FacilityInstallation.Operation(true, 1_100, 0, 100)));
        }
        if (ids.contains(Facilities.NUCLEAR_GENERATOR)) {
            for (int col : new int[] {7, 13}) {
                registry.create(_ -> new FacilityInstallation(
                        Facilities.NUCLEAR_GENERATOR,
                        new FacilityInstallation.Site(home, col, 1),
                        new FacilityInstallation.Work(0, 100),
                        new FacilityInstallation.Operation(true, 120, 0, 100)));
            }
        }
        if (ids.contains(Facilities.HOUSING)) {
            for (int col : new int[] {19, 25, 31}) {
                registry.create(_ -> new FacilityInstallation(
                        Facilities.HOUSING,
                        new FacilityInstallation.Site(home, col, 1),
                        new FacilityInstallation.Work(0, 100),
                        new FacilityInstallation.Operation(true, 0, 1_100, 100)));
            }
        }
        if (ids.contains(Facilities.FOOD_RESOURCES)) {
            registry.create(_ -> new FacilityInstallation(
                    Facilities.FOOD_RESOURCES,
                    new FacilityInstallation.Site(home, 1, 9),
                    new FacilityInstallation.Work(0, 100),
                    new FacilityInstallation.Operation(true, 245, 590, 100)));
        }
        if (ids.contains(Facilities.HOSPITAL)) {
            registry.create(_ -> new FacilityInstallation(
                    Facilities.HOSPITAL,
                    new FacilityInstallation.Site(home, 7, 9),
                    new FacilityInstallation.Work(0, 100),
                    new FacilityInstallation.Operation(true, 156, 330, 100)));
        }
        if (ids.contains(Facilities.STORAGE_BAY)) {
            registry.create(_ -> new FacilityInstallation(
                    Facilities.STORAGE_BAY,
                    new FacilityInstallation.Site(home, 13, 9),
                    new FacilityInstallation.Work(0, 100),
                    new FacilityInstallation.Operation(true, 0, 0, 100)));
        }
        return registry;
    }
}
