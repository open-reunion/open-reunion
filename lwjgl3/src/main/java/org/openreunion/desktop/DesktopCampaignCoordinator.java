package org.openreunion.desktop;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.openreunion.diagnostics.OperationalFailure;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.asset.CommandRoomAnimAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.preferences.Improvement;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionId;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

/**
 * Coordinates campaign projection synchronisation, frame cache keys, runtime media-failure recovery, cutscene/combat
 * ticks, and Original canvas frame rendering.
 */
final class DesktopCampaignCoordinator {
    private static final Logger LOG = LoggerFactory.getLogger(DesktopCampaignCoordinator.class);

    record PresentedFrameKey(
            SessionId sessionId,
            long visualRevision,
            String locale,
            DesktopUiState.VisualSnapshot uiVisualSnapshot,
            List<SurveyScreenHotspots.StarMapBodyPlacement> starMapPlacements,
            List<SaveSlotSummary> summaries,
            long slotLabelVersion,
            long gpuInvalidations) {}

    private final PlaySession session;
    private final MediaRoleRepository mediaRoles;
    private final DesktopAudioController audioController;
    private final OriginalCanvasPresenter canvasPresenter;
    private final DesktopUiState uiState;
    private final SaveSlotLabelStore slotLabelStore;
    private final PresentationClock presentationClock;
    private final DesktopInputRouter inputRouter;
    private final DesktopScreenMusicCoordinator musicCoordinator;
    private final DesktopOpeningIntroCoordinator introCoordinator;
    private final DesktopBootstrapCoordinator bootstrapCoordinator;

    private record SceneViewKey(
            NavigationScreen screen,
            boolean fullScreen,
            DesktopUiState.PersonnelSubscreen personnelSubscreen,
            StaffRole selectedHireRole,
            boolean surfaceShowingMine,
            String surfaceBodyId,
            int colonyInfoMode,
            String colonyInfoBodyId,
            String starMapSystemId,
            String starMapZoomedBodyId,
            int infoBuySelectedIndex,
            boolean infoBuyShowPicture,
            boolean infoBuyEditorOpen,
            boolean spaceLocalOfferActive,
            boolean creditsSubscreenActive,
            boolean satelliteAnimActive,
            boolean prisonerIntroActive,
            int defeatEndingSlide) {}

    private AdmittedMediaSet currentBinding;
    private AdmittedMediaSet verifiedVictoryEndingMediaSet;
    private VictoryEndingPresentation verifiedVictoryEndingView;
    private PresentedFrameKey lastPresentedFrameKey;
    private SceneViewKey lastSceneViewKey;

    DesktopCampaignCoordinator(
            PlaySession session,
            MediaRoleRepository mediaRoles,
            DesktopAudioController audioController,
            OriginalCanvasPresenter canvasPresenter,
            DesktopUiState uiState,
            SaveSlotLabelStore slotLabelStore,
            PresentationClock presentationClock,
            DesktopInputRouter inputRouter,
            DesktopScreenMusicCoordinator musicCoordinator,
            DesktopOpeningIntroCoordinator introCoordinator,
            DesktopBootstrapCoordinator bootstrapCoordinator) {
        this.session = Objects.requireNonNull(session, "session");
        this.mediaRoles = Objects.requireNonNull(mediaRoles, "mediaRoles");
        this.audioController = Objects.requireNonNull(audioController, "audioController");
        this.canvasPresenter = Objects.requireNonNull(canvasPresenter, "canvasPresenter");
        this.uiState = Objects.requireNonNull(uiState, "uiState");
        this.slotLabelStore = Objects.requireNonNull(slotLabelStore, "slotLabelStore");
        this.presentationClock = Objects.requireNonNull(presentationClock, "presentationClock");
        this.inputRouter = Objects.requireNonNull(inputRouter, "inputRouter");
        this.musicCoordinator = Objects.requireNonNull(musicCoordinator, "musicCoordinator");
        this.introCoordinator = Objects.requireNonNull(introCoordinator, "introCoordinator");
        this.bootstrapCoordinator = Objects.requireNonNull(bootstrapCoordinator, "bootstrapCoordinator");
    }

    void clearPresentedFrameKey() {
        lastPresentedFrameKey = null;
    }

    boolean hasCachedPresentedFrame() {
        return lastPresentedFrameKey != null;
    }

    PresentedFrameKey presentedFrameKey(SessionProjection projection, List<SaveSlotSummary> summaries, String locale) {
        return buildPresentedFrameKey(projection, summaries, locale);
    }

    void seedPresentedFrameKey(SessionProjection projection, List<SaveSlotSummary> summaries, String locale) {
        this.lastPresentedFrameKey = buildPresentedFrameKey(projection, summaries, locale);
    }

    void resetShellAfterIntroExit() {
        introCoordinator.clearActiveMediaSet();
        musicCoordinator.clearLastScreen();
        lastPresentedFrameKey = null;
        lastSceneViewKey = null;
        uiState.sceneFadeTransition().reset();
        inputRouter.disarmAll();
    }

    void handleMediaBindingChange(AdmittedMediaSet mediaSet) {
        if (mediaSet != currentBinding) {
            currentBinding = mediaSet;
            if (introCoordinator.isActive()) {
                introCoordinator.stop();
            }
            introCoordinator.clearActiveMediaSet();
            mediaRoles.evictAll();
            verifiedVictoryEndingMediaSet = null;
            verifiedVictoryEndingView = null;
            uiState.victoryEndingPresentation().reset();
            lastPresentedFrameKey = null;
            lastSceneViewKey = null;
            uiState.sceneFadeTransition().reset();
            uiState.clearHeroConfirmationSplash();
            audioController.stopHeroSelectSfx();
            audioController.stopMusic();
            musicCoordinator.clearLastScreen();
        }
    }

    void handleRuntimeMediaFailure(AdmittedMediaSet mediaSet, MediaVerificationException ex) {
        introCoordinator.clearActiveMediaSet();
        introCoordinator.stop();
        OperationalFailure.report(
                LOG,
                Level.WARN,
                "Runtime media verification failed for " + ex.rejection().role(),
                ex);
        uiState.clearHeroConfirmationSplash();
        audioController.stopHeroSelectSfx();
        audioController.stopMusic();
        musicCoordinator.markBootstrapped();
        mediaRoles.evictAll();
        verifiedVictoryEndingMediaSet = null;
        verifiedVictoryEndingView = null;
        uiState.victoryEndingPresentation().reset();
        lastSceneViewKey = null;
        uiState.sceneFadeTransition().reset();
        canvasPresenter.invalidateGpu();
        bootstrapCoordinator.clearStatusBanner();
        session.reportMediaFailure(mediaSet, ex.rejection());
    }

    boolean syncScreenMusic(NavigationScreen screen) {
        AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
        handleMediaBindingChange(mediaSet);
        try {
            return musicCoordinator.syncScreenMusic(
                    screen, mediaSet, introCoordinator.isActive(), uiState.isClassicHeroTransitionBlockingMusic());
        } catch (MediaVerificationException ex) {
            handleRuntimeMediaFailure(mediaSet, ex);
            return true;
        }
    }

    SessionProjection syncUiWithProjection(DesktopScreenHost host, SessionProjection projection) {
        handleMediaBindingChange(session.admittedMediaSet().orElse(null));
        introCoordinator.maybeAutoPlayOnStartup(
                projection,
                () -> {
                    musicCoordinator.clearLastScreen();
                    lastPresentedFrameKey = null;
                },
                () -> bootstrapCoordinator.reportMissingMedia(session.gateway().readProjection()),
                this::handleRuntimeMediaFailure);
        projection = session.gateway().readProjection();
        projection = syncScreenUiState(host, projection);
        if (syncScreenMusic(projection.activeScreen())) {
            projection = session.gateway().readProjection();
            projection = syncScreenUiState(host, projection);
        }
        if (verifyVictoryEndingMediaIfNeeded(projection)) {
            projection = session.gateway().readProjection();
            projection = syncScreenUiState(host, projection);
        }

        if (projection.campaign() instanceof CampaignView.Active active
                && active.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt prompt) {
            uiState.syncDiscoveryPrompt(prompt.noticeId());
        } else {
            uiState.syncDiscoveryPrompt("");
        }
        if (projection.campaign() instanceof CampaignView.Active active) {
            syncBlockingNoticeSfx(
                    active.pendingNotice(), session.admittedMediaSet().orElse(null));
            if (uiState.syncCommandRoomHologram(
                    projection.activeScreen(),
                    active.economy().research().commandRoomHologramCue(),
                    active.economy().research().commandRoomHologramVecOrdinal())) {
                audioController.playSfx(session.admittedMediaSet().orElse(null), "holo");
            }
            var fleets = active.economy().fleets();
            var selectedFleet = projection.activeScreen() == NavigationScreen.FLEET_CONTROL
                    ? FleetUiState.findSelectedMobileFleet(fleets)
                    : null;
            for (var fleet : fleets.playerFleets()) {
                if (!fleet.justPerformedHyperspaceJump()) {
                    continue;
                }
                boolean firstInHour = uiState.markHyperspaceSfxPlayed(active.elapsedHours(), fleet.id());
                if (firstInHour && selectedFleet != null && fleet.id().equals(selectedFleet.id())) {
                    audioController.playSfx(session.admittedMediaSet().orElse(null), "hiper");
                }
            }
        } else {
            uiState.markBlockingNoticeSfxPlayed("");
        }

        NavigationScreen activeScreen = projection.activeScreen();
        if (activeScreen != NavigationScreen.SPACE_LOCAL
                || (projection.campaign() instanceof CampaignView.Active activeOffer
                        && activeOffer.economy().spaceLocal().pendingOffer()
                                instanceof SpaceLocalView.PendingOfferView.Active)) {
            audioController.stopAmbientSfx();
        }
        boolean blockingModal = DesktopModalRenderer.hasBlockingModal(uiState, projection);
        boolean researchSpinning = false;
        boolean vecSpinning = false;
        boolean starMapOrbiting = false;
        if (projection.campaign() instanceof CampaignView.Active active && !blockingModal) {
            if (activeScreen == NavigationScreen.RESEARCH) {
                var research = active.economy().research();
                researchSpinning = research.developerAvailable()
                        && !research.activeInventionId().isEmpty()
                        && research.projects().stream()
                                .anyMatch(project -> project.inventionId().equals(research.activeInventionId())
                                        && SurveyUiState.canProgress(project));
            }
            vecSpinning = activeScreen == NavigationScreen.INFO_BUY
                    && !uiState.survey().isInfoBuyListMode()
                    && !(active.economy().manufacturing().editor()
                            instanceof ManufacturingView.ActiveManufacturingEditorView.Open)
                    && !uiState.survey().availableProducts(active.economy()).isEmpty();
            starMapOrbiting =
                    activeScreen == NavigationScreen.STAR_MAP || activeScreen == NavigationScreen.DESTINATION_PICKER;
            if (activeScreen == NavigationScreen.MESSAGES_LOG) {
                uiState.recordMessagesViewed(active.economy().messages());
            }
        }
        uiState.updateSurveyAnimationFlags(researchSpinning, vecSpinning, starMapOrbiting);
        if (session.admittedMediaSet().isPresent()) {
            uiState.syncDiskAudioState(
                    audioController.isBackendEnabled(),
                    audioController.diskSyncTrackState(),
                    audioController.isSoundFxEnabled(),
                    audioController.preferences().musicFormat(),
                    audioController.preferences().musicDspEnabled());
        } else {
            uiState.setDiskAudioBackendEnabled(audioController.isBackendEnabled());
            uiState.setDiskMusicFormat(audioController.preferences().musicFormat());
            uiState.setDiskMusicDspEnabled(audioController.preferences().musicDspEnabled());
        }
        return projection;
    }

    boolean verifyVictoryEndingMediaIfNeeded(SessionProjection projection) {
        if (projection.activeScreen() != NavigationScreen.VICTORY_ENDING) {
            return false;
        }
        AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
        VictoryEndingPresentation view = uiState.victoryEndingPresentation();
        if (mediaSet == null || (mediaSet == verifiedVictoryEndingMediaSet && view == verifiedVictoryEndingView)) {
            return false;
        }
        try {
            mediaRoles
                    .openMusicTrack(mediaSet, CutsceneMusicAsset.VICTORY_ENDSEQ, DesktopAudioController.SAMPLE_RATE_HZ)
                    .stop();
            view.verifyAllResources(mediaRoles, mediaSet);
            verifiedVictoryEndingMediaSet = mediaSet;
            verifiedVictoryEndingView = view;
            return false;
        } catch (MediaVerificationException ex) {
            handleRuntimeMediaFailure(mediaSet, ex);
            return true;
        }
    }

    boolean renderDirectVictoryEndingOrRecover(SessionProjection projection, int width, int height) {
        AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
        if (mediaSet == null) {
            bootstrapCoordinator.reportMissingMedia(projection);
            return false;
        }
        try {
            uiState.victoryEndingPresentation().renderDirect(width, height, mediaRoles, mediaSet, uiState);
            return true;
        } catch (MediaVerificationException ex) {
            handleRuntimeMediaFailure(mediaSet, ex);
            return false;
        }
    }

    Optional<String> renderOriginalFrameOrRecover(
            SessionProjection projection, boolean expandCpuRgba, List<SaveSlotSummary> summaries) {
        AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
        if (mediaSet == null) {
            bootstrapCoordinator.reportMissingMedia(projection);
            return Optional.empty();
        }
        try {
            String key = DesktopScreenCompositor.renderOriginalFrame(
                    canvasPresenter,
                    mediaRoles,
                    mediaSet,
                    session.catalogue(),
                    projection,
                    uiState,
                    summaries,
                    slotLabelStore);
            if (expandCpuRgba) {
                canvasPresenter.expandCpuRgba();
            }
            return Optional.of(key);
        } catch (MediaVerificationException ex) {
            handleRuntimeMediaFailure(mediaSet, ex);
            return Optional.empty();
        }
    }

    boolean presentCachedOrRenderOriginal(
            SessionProjection projection, String locale, int backBufferW, int backBufferH, int ticks) {
        NavigationScreen screen = projection.activeScreen();
        boolean credits = uiState.survey().isCreditsSubscreenActive();
        List<SaveSlotSummary> summaries = List.of();
        if (showsSlots(screen, credits)) {
            if (ticks == 0
                    && lastPresentedFrameKey != null
                    && lastPresentedFrameKey.sessionId().equals(projection.sessionId())
                    && lastPresentedFrameKey.visualRevision() == session.visualRevisionFor(projection)
                    && !lastPresentedFrameKey.summaries().isEmpty()) {
                summaries = lastPresentedFrameKey.summaries();
            } else {
                summaries = session.saveSlotSummaries();
                slotLabelStore.refresh();
            }
        }
        PresentedFrameKey preRenderKey = buildPresentedFrameKey(projection, summaries, locale);
        if (preRenderKey.equals(lastPresentedFrameKey) && canvasPresenter.canPresentCached()) {
            canvasPresenter.presentCached(backBufferW, backBufferH);
            return true;
        }

        Optional<String> sceneKey = renderOriginalFrameOrRecover(projection, false, summaries);
        if (sceneKey.isPresent()) {
            canvasPresenter.present(sceneKey.get(), backBufferW, backBufferH);
            // Re-snapshot after rendering so in-render state mutations (e.g. syncTypewriter) are captured.
            lastPresentedFrameKey = buildPresentedFrameKey(projection, summaries, locale);
            return true;
        }
        lastPresentedFrameKey = null;
        return false;
    }

    void stepActiveCutsceneAndSpaceCombat(
            SessionProjection timerProj, Function<GameCommand, CommandOutcome> dispatcher) {
        AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
        if (timerProj.activeScreen() == NavigationScreen.ALIEN_TALK && uiState.isPrisonerIntroActive()) {
            DesktopUiState.PrisonerIntroStep step = uiState.advancePrisonerIntroOneTick();
            if (step == DesktopUiState.PrisonerIntroStep.PLAY_TRACTOR) {
                audioController.playSfx(mediaSet, "tractor");
            } else if (step == DesktopUiState.PrisonerIntroStep.FINISHED) {
                audioController.stopRegularVoices();
            }
        }
        if (timerProj.activeScreen() == NavigationScreen.SPACE_COMBAT
                && !DesktopModalRenderer.hasBlockingModal(uiState, timerProj)
                && timerProj.campaign() instanceof CampaignView.Active active
                && active.economy().spaceCombat().pendingEncounter().active()) {
            long battleId = active.economy().spaceCombat().pendingEncounter().battleId();
            if (!uiState.spaceCombatCinema().isActiveForBattle(battleId)) {
                uiState.spaceCombatCinema().startBattle(battleId, mediaRoles, mediaSet);
            }
            dispatcher.apply(new GameCommand.StepSpaceCombat(1));
            SessionProjection after = session.gateway().readProjection();
            if (after.activeScreen() == NavigationScreen.SPACE_COMBAT) {
                uiState.spaceCombatCinema().tick(mediaRoles, mediaSet, audioController);
            } else {
                uiState.spaceCombatCinema().reset();
            }
        }
        if (timerProj.activeScreen() == NavigationScreen.ALIEN_SCENE
                && timerProj.campaign() instanceof CampaignView.Active activeScene
                && mediaSet != null) {
            int sceneNumber = activeScene.economy().diplomacy().activeAlienScene();
            if (sceneNumber == 2) {
                CommandRoomAnimAsset main14 = CommandRoomAnimAsset.of(14);
                int main14Count = mediaSet.findMember(main14).isPresent()
                        ? mediaRoles.readAnimFrames(mediaSet, main14).size()
                        : 71;
                uiState.advanceScene2OneTick(main14Count);
            } else if (sceneNumber == 9) {
                CommandRoomAnimAsset main8 = CommandRoomAnimAsset.of(8);
                CommandRoomAnimAsset main9 = CommandRoomAnimAsset.of(9);
                int main8Count = mediaSet.findMember(main8).isPresent()
                        ? mediaRoles.readAnimFrames(mediaSet, main8).size()
                        : 34;
                int main9Count = mediaSet.findMember(main9).isPresent()
                        ? mediaRoles.readAnimFrames(mediaSet, main9).size()
                        : 41;
                DesktopUiState.Scene9Step s9 = uiState.advanceScene9OneTick(main8Count, main9Count);
                switch (s9) {
                    case PLAY_SATROBB1 -> audioController.playSfx(mediaSet, "satrobb1");
                    case PLAY_SATROBB2 -> audioController.playSfx(mediaSet, "satrobb2");
                    case PLAY_SATROBB3 -> audioController.playSfx(mediaSet, "satrobb3");
                    case FINISHED -> dispatcher.apply(new GameCommand.DismissAlienScene());
                    case NONE -> {}
                }
            }
        }
        if (timerProj.activeScreen() == NavigationScreen.GROUND_COMBAT
                && !DesktopModalRenderer.hasBlockingModal(uiState, timerProj)
                && timerProj.campaign() instanceof CampaignView.Active activeGround
                && activeGround.economy().groundCombat().pendingEncounter().active()) {
            dispatcher.apply(new GameCommand.StepGroundCombat(1));
            SessionProjection after = session.gateway().readProjection();
            if (after.activeScreen() == NavigationScreen.GROUND_COMBAT
                    && after.campaign() instanceof CampaignView.Active postGround) {
                uiState.groundCombatPresentation()
                        .onSimulationTick(postGround.economy().groundCombat().pendingEncounter(), mediaRoles, mediaSet);
            } else {
                uiState.groundCombatPresentation().reset();
            }
        }
    }

    void completePendingTransitions(TextCatalogue textCatalogue, Function<GameCommand, CommandOutcome> dispatcher) {
        DesktopUiState.CommandRoomDoor completedDoor = uiState.pollCompletedCommandRoomDoor();
        if (completedDoor == DesktopUiState.CommandRoomDoor.COMMANDERS) {
            dispatcher.apply(new GameCommand.OpenPersonnel());
            inputRouter.disarmAll();
        } else if (completedDoor == DesktopUiState.CommandRoomDoor.INFO_BUY) {
            uiState.survey().setInfoBuyListMode(false);
            uiState.survey().setInfoBuyShowPicture(false);
            dispatcher.apply(new GameCommand.OpenInfoBuy());
            inputRouter.disarmAll();
        } else if (completedDoor == DesktopUiState.CommandRoomDoor.SHIP_INFO) {
            dispatcher.apply(new GameCommand.OpenShipInfo());
            inputRouter.disarmAll();
        }
        AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
        if (uiState.pollTypewriterChirpPending()) {
            audioController.playTypewriterChirp(mediaSet);
        }
        String acceptedHireId = uiState.pollCompletedHireAcceptance();
        if (!acceptedHireId.isEmpty()) {
            CommandOutcome outcome = dispatcher.apply(new GameCommand.HireCandidate(acceptedHireId));
            if (outcome.status() == CommandStatus.APPLIED) {
                audioController.playSfx(mediaSet, "welcome");
                dispatcher.apply(new GameCommand.ReturnToCommandRoom());
                inputRouter.disarmAll();
            } else {
                audioController.playSfx(mediaSet, "hiba");
                if (DesktopInputSupport.hasLocalisedKey(outcome.localisedDetail(), TextKey.REJECT_HIRE_CREDITS)) {
                    uiState.triggerCreditsFlash();
                }
                String detail = DesktopInputSupport.formatOutcomeDetail(outcome, textCatalogue);
                String msg = detail.length() > 50 ? detail.substring(0, 50) : detail;
                uiState.setHireStatusReply(msg);
            }
        }
        SessionProjection current = session.gateway().readProjection();
        if (current.activeScreen() == NavigationScreen.VICTORY_ENDING
                && uiState.isVictoryEndingCompleted()
                && !uiState.isVictoryExitDispatched()) {
            uiState.markVictoryExitDispatched();
            dispatcher.apply(new GameCommand.RequestExit());
            inputRouter.disarmAll();
            return;
        }
        if (current.activeScreen() == NavigationScreen.SPACE_LOCAL
                && current.campaign() instanceof CampaignView.Active active
                && !(active.economy().spaceLocal().pendingOffer() instanceof SpaceLocalView.PendingOfferView.Active)
                && uiState.heroConfirmationSplash() == null
                && !DesktopModalRenderer.hasBlockingModal(uiState, current)) {
            audioController.tickSpaceLocalAmbient(mediaSet);
        } else {
            audioController.stopAmbientSfx();
        }
    }

    static List<SaveSlotSummary> visibleSlotSummaries(PlaySession session, NavigationScreen screen, boolean credits) {
        if (showsSlots(screen, credits)) {
            return session.saveSlotSummaries();
        }
        return List.of();
    }

    private static boolean showsSlots(NavigationScreen screen, boolean credits) {
        return screen == NavigationScreen.ENTRY_DISK || (screen == NavigationScreen.CAMPAIGN_DISK && !credits);
    }

    private PresentedFrameKey buildPresentedFrameKey(
            SessionProjection projection, List<SaveSlotSummary> summaries, String locale) {
        List<SurveyScreenHotspots.StarMapBodyPlacement> starMapPlacements = List.of();
        NavigationScreen keyScreen = projection.activeScreen();
        if ((keyScreen == NavigationScreen.STAR_MAP || keyScreen == NavigationScreen.DESTINATION_PICKER)
                && projection.campaign() instanceof CampaignView.Active active) {
            starMapPlacements = StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                    session.catalogue(), active, uiState.survey());
        }
        return new PresentedFrameKey(
                projection.sessionId(),
                session.visualRevisionFor(projection),
                locale,
                uiState.visualSnapshot(DesktopModalRenderer.hasBlockingModal(uiState, projection)),
                starMapPlacements,
                summaries,
                slotLabelStore.version(),
                canvasPresenter.gpuInvalidations());
    }

    private void syncBlockingNoticeSfx(PendingNoticeView notice, AdmittedMediaSet mediaSet) {
        String noticeId = DesktopInputSupport.noticeIdOf(notice);
        if (uiState.survey().defersNotice(notice) || !uiState.markBlockingNoticeSfxPlayed(noticeId)) {
            return;
        }
        String sfxName = switch (notice) {
            case PendingNoticeView.StoryMessageLine _,
                    PendingNoticeView.ResearchAdvisory _,
                    PendingNoticeView.CampaignAlert _ -> "attentio";
            case PendingNoticeView.None _ -> "";
            default -> "message";
        };
        if (!sfxName.isEmpty()) {
            audioController.playSfx(mediaSet, sfxName);
        }
    }

    private SessionProjection syncScreenUiState(DesktopScreenHost host, SessionProjection projection) {
        NavigationScreen prevScreen = uiState.lastScreen();
        boolean replaced = uiState.syncScreenTransition(projection.sessionId(), projection.activeScreen());
        uiState.fleet().setTradeRoutesEnabled(projection.improvementSelections().isEnabled(Improvement.TRADE_ROUTES));
        if (projection.campaign() instanceof CampaignView.Active active) {
            if (projection.activeScreen() == NavigationScreen.RESEARCH
                    && (replaced || prevScreen != NavigationScreen.RESEARCH)) {
                uiState.survey().enterResearch(active.economy(), !replaced && prevScreen == NavigationScreen.INFO_BUY);
            }
            int alerts = uiState.observeMessageAlerts(active.economy().messages(), replaced || prevScreen == null);
            if (alerts > 0) {
                uiState.triggerAlertFlash();
                for (int i = 0; i < alerts; i++) {
                    audioController.playSfx(session.admittedMediaSet().orElse(null), "message");
                }
            }
            uiState.syncActiveInteraction(projection.activeScreen(), active);
            uiState.setActiveAlienSceneNumber(active.economy().diplomacy().activeAlienScene());
            if (projection.activeScreen() == NavigationScreen.STAR_MAP
                    && !replaced
                    && DesktopUiState.isCombatOrAssignmentScreen(prevScreen)) {
                String selectedBody = active.economy().selectedBodyId();
                String battlePlanet = selectedBody.isBlank()
                        ? ""
                        : DesktopWorldTextCatalogue.resolveZoomPlanetId(session.catalogue(), selectedBody);
                uiState.survey()
                        .focusStarMapBattlePlanet(active.economy().starMap().selectedSystemId(), battlePlanet);
            } else if (projection.activeScreen() != NavigationScreen.DESTINATION_PICKER) {
                uiState.survey()
                        .syncCoreStarMapSystem(active.economy().starMap().selectedSystemId());
            }
            if (active.economy().starMap().antaresDestroyed()) {
                if (uiState.survey().starMapZoomedBodyId().startsWith("antares.")) {
                    uiState.survey().setStarMapZoomedBodyId("");
                    uiState.survey().setStarMapSelectedFleetIdx(0);
                }
                uiState.fleet().clearDestroyedAntaresZoom();
            }
            if (projection.activeScreen() == NavigationScreen.ALIEN_TALK
                    && active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk
                    && talk.talkId() == 6) {
                boolean suppressIntro = replaced
                        || prevScreen == NavigationScreen.CAMPAIGN_DISK
                        || prevScreen == NavigationScreen.ENTRY_DISK
                        || prevScreen == NavigationScreen.ALIEN_TALK
                        || talk.menuNumber() != 1
                        || talk.locked();
                uiState.startPrisonerIntroIfNeeded(suppressIntro);
            }
            if (projection.activeScreen() == NavigationScreen.SPACE_COMBAT
                    && active.economy().spaceCombat().pendingEncounter().active()) {
                long battleId =
                        active.economy().spaceCombat().pendingEncounter().battleId();
                if (!uiState.spaceCombatCinema().isActiveForBattle(battleId)) {
                    uiState.spaceCombatCinema()
                            .startBattle(
                                    battleId,
                                    mediaRoles,
                                    session.admittedMediaSet().orElse(null));
                }
            }
            if (projection.activeScreen() == NavigationScreen.GROUND_COMBAT
                    && active.economy().groundCombat().pendingEncounter().active()) {
                uiState.groundCombatPresentation()
                        .syncBattle(
                                active.economy().groundCombat().pendingEncounter(),
                                mediaRoles,
                                session.admittedMediaSet().orElse(null));
            }
        }
        boolean blocked = DesktopModalRenderer.hasBlockingModal(uiState, projection);
        uiState.fleet().syncWithProjection(prevScreen, projection.activeScreen(), projection, blocked);
        var motion = uiState.fleet().observeRoute(projection, session.catalogue(), blocked);
        if (motion != FleetUiState.LaunchDockKind.NONE) {
            audioController.playSfx(
                    session.admittedMediaSet().orElse(null),
                    motion == FleetUiState.LaunchDockKind.LAUNCHING ? "launch" : "landing");
        }
        if (projection.activeScreen() == NavigationScreen.COLONY_SURFACE
                && projection.campaign() instanceof CampaignView.Active active) {
            String bodyId = active.economy().selectedBodyId();
            boolean enteringOrSwitchedBody = replaced
                    || (prevScreen != NavigationScreen.COLONY_SURFACE && prevScreen != NavigationScreen.CAMPAIGN_DISK)
                    || !bodyId.equals(uiState.lastSurfaceBodyId());
            if (enteringOrSwitchedBody) {
                int[] mapDim = resolveSurfaceDimensionsOrRecover(host, projection);
                if (mapDim == null) {
                    projection = session.gateway().readProjection();
                } else {
                    boolean switchedBodyOnSurface = !replaced
                            && prevScreen == NavigationScreen.COLONY_SURFACE
                            && !bodyId.equals(uiState.lastSurfaceBodyId());
                    if (switchedBodyOnSurface) {
                        uiState.setSurfaceShowingMine(false);
                        uiState.setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
                        uiState.setInspectedFacilityId("");
                    }
                    uiState.setLastSurfaceBodyId(bodyId);
                    centreSurfaceViewport(active, bodyId, mapDim[0], mapDim[1]);
                    String selectedTypeId =
                            DesktopWorldTextCatalogue.facilityTypeIdForKind(uiState.selectedFacilityKind());
                    if (uiState.surfaceMode() != DesktopUiState.SurfaceMode.INSPECT
                            && !DesktopWorldTextCatalogue.isFacilitySelectableOnBody(
                                    session.catalogue(), active, bodyId, selectedTypeId)) {
                        uiState.setSelectedFacilityKind(DesktopWorldTextCatalogue.firstSelectableFacilityKind(
                                session.catalogue(), active, bodyId));
                    }
                }
            } else if (prevScreen == NavigationScreen.CAMPAIGN_DISK) {
                int[] mapDim = resolveSurfaceDimensionsOrRecover(host, projection);
                if (mapDim == null) {
                    projection = session.gateway().readProjection();
                } else {
                    uiState.setSurfaceScroll(uiState.surfaceScrollX(), uiState.surfaceScrollY(), mapDim[0], mapDim[1]);
                }
            }
        }
        if (replaced) {
            presentationClock.reset();
        }
        syncToolbarTransition(projection, replaced, prevScreen);
        syncSceneFadeTransition(projection, replaced);
        return projection;
    }

    private void syncSceneFadeTransition(SessionProjection projection, boolean replaced) {
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.MEDIA_BOOTSTRAP
                || screen == NavigationScreen.NEW_GAME_SETUP
                || screen == NavigationScreen.VICTORY_ENDING
                || screen == NavigationScreen.EXITED
                || uiState.heroConfirmationSplash() != null
                || uiState.heroConfirmation().isCommandRoomFadeInActive()
                || introCoordinator.isActive()) {
            lastSceneViewKey = null;
            uiState.sceneFadeTransition().reset();
            return;
        }
        SceneViewKey current = buildSceneViewKey(projection);
        if (replaced || lastSceneViewKey == null) {
            lastSceneViewKey = current;
            uiState.sceneFadeTransition().finish();
            return;
        }
        if (current.equals(lastSceneViewKey)) {
            return;
        }
        SceneFadeTransitionState.FadeScope scope = resolveFadeScope(lastSceneViewKey, current);
        lastSceneViewKey = current;
        uiState.sceneFadeTransition().startFade(scope, uiState.isScreenTransitionsEnabled());
    }

    private SceneViewKey buildSceneViewKey(SessionProjection projection) {
        NavigationScreen screen = projection.activeScreen();
        boolean prisonerIntro = screen == NavigationScreen.ALIEN_TALK && uiState.isPrisonerIntroActive();
        boolean fullScreen = !usesSharedChrome(screen) || prisonerIntro;
        CampaignView.Active active = projection.campaign() instanceof CampaignView.Active a ? a : null;
        DesktopUiState.PersonnelSubscreen personnelSubscreen = screen == NavigationScreen.PERSONNEL
                ? uiState.personnelSubscreen()
                : DesktopUiState.PersonnelSubscreen.COMMANDERS_HIRING;
        StaffRole hireRole = screen == NavigationScreen.PERSONNEL
                        && personnelSubscreen == DesktopUiState.PersonnelSubscreen.COMMANDERS_HIRING
                ? uiState.selectedHireRole()
                : StaffRole.PILOT;
        boolean surfaceMine = screen == NavigationScreen.COLONY_SURFACE && uiState.isSurfaceShowingMine();
        String surfaceBody = screen == NavigationScreen.COLONY_SURFACE && active != null
                ? active.economy().selectedBodyId()
                : "";
        int infoMode = screen == NavigationScreen.COLONY_INFO ? uiState.colonyInfoMode() : 0;
        String infoBody = screen == NavigationScreen.COLONY_INFO && active != null
                ? active.economy().selectedBodyId()
                : "";
        boolean mapScreen = screen == NavigationScreen.STAR_MAP || screen == NavigationScreen.DESTINATION_PICKER;
        String mapSystem = mapScreen ? uiState.survey().starMapSystemId() : "";
        String mapZoom = mapScreen ? uiState.survey().starMapZoomedBodyId() : "";
        boolean infoBuy = screen == NavigationScreen.INFO_BUY;
        boolean editorOpen = infoBuy
                && active != null
                && active.economy().manufacturing().editor()
                        instanceof ManufacturingView.ActiveManufacturingEditorView.Open;
        int infoBuyIdx = infoBuy ? uiState.survey().infoBuySelectedIndex() : 0;
        boolean infoBuyPic = infoBuy && !editorOpen && uiState.survey().isInfoBuyShowPicture();
        boolean localOffer = screen == NavigationScreen.SPACE_LOCAL
                && active != null
                && active.economy().spaceLocal().pendingOffer() instanceof SpaceLocalView.PendingOfferView.Active;
        boolean credits =
                screen == NavigationScreen.CAMPAIGN_DISK && uiState.survey().isCreditsSubscreenActive();
        boolean satellite = uiState.survey().isSatelliteAnimActive();
        int defeatSlide = screen == NavigationScreen.DEFEAT_ENDING ? uiState.defeatEndingSlide() : 0;
        return new SceneViewKey(
                screen,
                fullScreen,
                personnelSubscreen,
                hireRole,
                surfaceMine,
                surfaceBody,
                infoMode,
                infoBody,
                mapSystem,
                mapZoom,
                infoBuyIdx,
                infoBuyPic,
                editorOpen,
                localOffer,
                credits,
                satellite,
                prisonerIntro,
                defeatSlide);
    }

    private static SceneFadeTransitionState.FadeScope resolveFadeScope(SceneViewKey previous, SceneViewKey current) {
        if (previous.fullScreen() || current.fullScreen()) {
            return SceneFadeTransitionState.FadeScope.FULL_SCREEN;
        }
        if (previous.screen() != current.screen() || previous.satelliteAnimActive() != current.satelliteAnimActive()) {
            return SceneFadeTransitionState.FadeScope.SCENE_VIEWPORT;
        }
        if (current.screen() == NavigationScreen.INFO_BUY
                && (previous.infoBuySelectedIndex() != current.infoBuySelectedIndex()
                        || previous.infoBuyShowPicture() != current.infoBuyShowPicture()
                        || previous.infoBuyEditorOpen() != current.infoBuyEditorOpen())) {
            return SceneFadeTransitionState.FadeScope.INFO_BUY_PANEL;
        }
        if (current.screen() == NavigationScreen.PERSONNEL
                && previous.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.COMMANDERS_HIRING
                && current.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.COMMANDERS_HIRING
                && previous.selectedHireRole() != current.selectedHireRole()) {
            return SceneFadeTransitionState.FadeScope.COMMANDERS_PORTRAITS;
        }
        return SceneFadeTransitionState.FadeScope.SCENE_VIEWPORT;
    }

    private void syncToolbarTransition(SessionProjection projection, boolean replaced, NavigationScreen prevScreen) {
        NavigationScreen screen = projection.activeScreen();
        if (!usesSharedChrome(screen)
                || uiState.heroConfirmationSplash() != null
                || (screen == NavigationScreen.ALIEN_TALK && uiState.isPrisonerIntroActive())) {
            uiState.toolbarTransition().reset();
            return;
        }
        boolean tradeRoutes = projection.improvementSelections().isEnabled(Improvement.TRADE_ROUTES);
        var slots = DesktopToolbarResolver.activeToolbar(session.catalogue(), projection, uiState);
        int effectivePage = slots.hasPageTwo() ? uiState.toolbarPage() : 0;
        var current = new ToolbarTransitionState.ToolbarSpec(slots, effectivePage, tradeRoutes);
        boolean screenChanged = !replaced && prevScreen != null && prevScreen != screen;
        uiState.toolbarTransition().observeToolbar(current, screenChanged, uiState.isScreenTransitionsEnabled());
    }

    private static boolean usesSharedChrome(NavigationScreen screen) {
        return switch (screen) {
            case MEDIA_BOOTSTRAP,
                    NEW_GAME_SETUP,
                    ENTRY_MENU,
                    HERO_SELECTION,
                    ALIEN_SCENE,
                    DEFEAT_ENDING,
                    VICTORY_ENDING,
                    EXITED -> false;
            default -> true;
        };
    }

    private int[] resolveSurfaceDimensionsOrRecover(DesktopScreenHost host, SessionProjection projection) {
        try {
            return ColonySurfaceInput.mapDimensions(host, projection);
        } catch (MediaVerificationException ex) {
            AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
            if (mediaSet != null) {
                handleRuntimeMediaFailure(mediaSet, ex);
                return null;
            }
            throw ex;
        }
    }

    private void centreSurfaceViewport(CampaignView.Active active, String bodyId, int mapW, int mapH) {
        ColonyEconomyView eco = active.economy();
        boolean ownBody = eco.body(bodyId).map(BodyEconomyView::ownedByPlayer).orElse(false);
        boolean surveyed = ownBody || DesktopInputSupport.knownInfoLevel(active, bodyId) >= 20;
        if (surveyed) {
            for (var facility : eco.facilities()) {
                if (!facility.bodyId().equals(bodyId) || !"command-centre".equals(facility.typeId())) {
                    continue;
                }
                if (facility.column() != SurfaceTerrain.UNPLACED_COORD
                        && facility.row() != SurfaceTerrain.UNPLACED_COORD
                        && facility.column() >= 1
                        && facility.row() >= 1
                        && facility.column() <= mapW
                        && facility.row() <= mapH) {
                    var tiles = SurfaceBuildingTiles.forFacility("command-centre");
                    int cols = tiles != null ? tiles.columns() : 4;
                    int rows = tiles != null ? tiles.rows() : 4;
                    uiState.centreSurfaceOnFootprint(facility.column(), facility.row(), cols, rows, mapW, mapH);
                    return;
                }
            }
        }
        uiState.centreSurfaceOnMap(mapW, mapH);
    }
}
