package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StrategicState;
import org.openreunion.personnel.CourseQuote;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.OpportunityGate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class SaveAndRecoveryTest {
    private static final DefinitionCatalogue CATALOGUE = CoreTestCatalogues.standard();
    private static final NewGameSeed SEED = CoreTestCatalogues.standardSeed(CATALOGUE);

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Disk save returns to the room, and a subsequent load restores frozen Improvements with a fresh session")
    void loadSaveInstallsFreshSessionIdAndFrozenImprovements() {
        var storage = new SnapshotSaveStorage();
        var improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        var session = PlaySession.forSyntheticTesting(CATALOGUE, SEED, improvements, 42L, storage);

        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        submit(session, new GameCommand.SelectHero(HeroId.HERO_TWO));
        submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        submit(session, new GameCommand.OpenCampaignDisk());
        assertThat(storage.invalidations()).isOne();
        var beforeSave = session.projection();
        var diagnostics = session.campaignDiagnostics();
        CommandOutcome saved = submit(session, new GameCommand.RequestSave(1, "save-1"));
        assertThat(storage.invalidations()).isEqualTo(2);
        assertThat(session.projection()).isSameAs(saved.projection()).isNotSameAs(beforeSave);
        assertThat(saved.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(saved.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(saved.projection().campaign()).isEqualTo(beforeSave.campaign());
        assertThat(saved.sessionId()).isEqualTo(beforeSave.sessionId());
        assertThat(session.campaignDiagnostics()).isEqualTo(diagnostics);
        var slot = new SaveSlot.ManualSlot(1);
        assertThat(storage.snapshotOf(slot).orElseThrow().activeScreen()).isEqualTo("CAMPAIGN_DISK");

        submit(session, new GameCommand.OpenCampaignDisk());
        long revAfterDisk = session.projection().revision();
        var repeated = submit(session, new GameCommand.RequestSave(1, "save-1"));
        assertThat(repeated.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(repeated.revision()).isEqualTo(revAfterDisk);
        assertThat(repeated.changedIdentities()).isEmpty();
        assertThat(repeated.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        assertThat(repeated.projection().saveRequestStatus())
                .isEqualTo(saved.projection().saveRequestStatus());
        assertThat(storage.writeCount(slot)).isEqualTo(1);

        SessionId oldSessionId = session.sessionId();
        var beforeLoad = session.projection();

        // Failed load leaves session intact.
        CommandOutcome missingLoad = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(11)));
        assertThat(missingLoad.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(missingLoad.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
        assertThat(missingLoad.projection()).isEqualTo(beforeLoad);

        // Successful load replaces SessionId and invalidates old handle.
        CommandOutcome loaded = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(storage.invalidations()).isEqualTo(6);
        assertThat(session.projection()).isSameAs(loaded.projection()).isNotSameAs(beforeLoad);
        assertThat(loaded.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(loaded.sessionId()).isNotEqualTo(oldSessionId);
        assertThat(loaded.projection().improvementSelections()).isEqualTo(improvements);
        assertThat(loaded.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isZero();

        CommandOutcome stale = session.gateway()
                .submit(CommandEnvelope.of(
                        oldSessionId, CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
        assertThat(stale.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(stale.reason()).isEqualTo(RejectionReason.WRONG_SESSION);
    }

    @Test
    @DisplayName("SessionFaulted blocks mutations and recovers only via validated LoadSave")
    void sessionFaultedRecoversOnLoad() {
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(CATALOGUE, SEED, ImprovementSelections.allOff(), 11L, storage);

        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        submit(session, new GameCommand.RequestSave(1, "clean-save"));

        session.latchSessionFault("Simulated partial write");
        assertThat(session.projection().health()).isEqualTo(SessionHealth.SESSION_FAULTED);

        CommandOutcome blocked = submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertThat(blocked.status()).isEqualTo(CommandStatus.SESSION_FAULTED);

        CommandOutcome recovered = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(recovered.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(recovered.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(recovered.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    @Test
    @DisplayName("Rolling autosave writes on 7th midnight when enabled and QuickSave resets midnight count")
    void rollingAutosaveAndQuickSaveFollowAutosaveRules() {
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true), 9L, storage);

        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        assertThat(storage.writeCount(new SaveSlot.RollingSlot())).isZero();

        // Advance through 6 midnights -> no rolling write yet.
        for (int day = 0; day < 6; day++) {
            for (int h = 0; h < 24; h++) {
                submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
                submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            }
        }
        assertThat(storage.writeCount(new SaveSlot.RollingSlot())).isZero();

        // 7th midnight triggers rolling autosave with HOUR_READY candidate.
        for (int h = 0; h < 24; h++) {
            submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        assertThat(storage.writeCount(new SaveSlot.RollingSlot())).isEqualTo(1);
        assertThat(storage.kindOf(new SaveSlot.RollingSlot())).contains(SaveKind.AUTOSAVE);
        assertThat(storage.snapshotOf(new SaveSlot.RollingSlot()).orElseThrow().continuation())
                .isEqualTo(ContinuationKind.HOUR_READY);

        // QuickSave writes live awaiting-input state.
        CommandOutcome quick = submit(session, new GameCommand.QuickSave());
        assertThat(quick.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(storage.writeCount(new SaveSlot.RollingSlot())).isEqualTo(2);
        assertThat(storage.kindOf(new SaveSlot.RollingSlot())).contains(SaveKind.QUICK_SAVE);
        assertThat(storage.snapshotOf(new SaveSlot.RollingSlot()).orElseThrow().continuation())
                .isEqualTo(ContinuationKind.AWAITING_INPUT);
    }

    @Test
    @DisplayName("Runtime media loss preserves active campaign and resumes on RetryMedia")
    void runtimeMediaLossPreservesCampaignAcrossRecovery() throws IOException {
        byte[] pic = {1, 2, 3};
        byte[] init = new byte[14_002];
        Path root = tempDir.resolve("media");
        Files.createDirectories(root.resolve("GRAFIKA"));
        Files.createDirectories(root.resolve("SAVE"));
        Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), pic);
        Files.write(root.resolve("SAVE/INIT"), init);
        var recipe = new MediaRecipe(
                "test-entry",
                1,
                "test",
                4096,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "scene.entry-menu", "GRAFIKA/OPTIONS.PIC", pic.length, MediaAdmission.sha256Hex(pic)),
                        new MediaRecipe.RequiredMember(
                                "data.initial-facilities", "SAVE/INIT", init.length, MediaAdmission.sha256Hex(init))));

        var session = PlaySession.create(
                CATALOGUE,
                SEED,
                ApplicationPreferences.defaults().withMediaDirectory(root),
                recipe,
                new SnapshotSaveStorage());
        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));

        var admitted = session.admittedMediaSet().orElseThrow();
        Files.delete(root.resolve("GRAFIKA/OPTIONS.PIC"));
        var member = admitted.findMember("GRAFIKA/OPTIONS.PIC").orElseThrow();
        assertThat(MediaAdmission.readVerifiedBytes(admitted, member)).hasSize((int) member.sizeBytes());
        // A decoder failure remains recoverable independently of source availability.
        var ex = new MediaRejection(
                MediaRejectionReason.MEMBER_FORMAT_INVALID,
                member.role(),
                member.canonicalRelativePath(),
                admitted.recipeId(),
                admitted.recipeRevision(),
                "Invalid decoded member");
        session.reportMediaFailure(admitted, ex);

        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
        assertThat(session.projection().campaignCreated()).isTrue();
        assertThat(submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), pic);
        CommandOutcome recovered = submit(session, new GameCommand.RetryMedia());
        assertThat(recovered.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(recovered.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(recovered.projection().campaignCreated()).isTrue();
    }

    @Test
    @DisplayName(
            "CampaignState load and save preserve RetainedEconomyState carry, quotes, offers, alerts, and dates with zero RNG draws")
    void preservesRetainedEconomyStateAcrossSnapshotAndLoad() {
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(CATALOGUE, SEED, ImprovementSelections.allOff(), 13L, storage);
        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        submit(session, new GameCommand.RequestSave(1, "base"));

        CampaignSnapshot base = storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        RetainedEconomyState baseEco = base.strategic().economy();
        var modifiedEconomy = baseEco.toBuilder()
                .treasuryCarry(-11)
                .personnel(baseEco.personnel().toBuilder()
                        .appointments(Map.of(StaffRole.BUILDER, "arwen-nielson"))
                        .courses(List.of())
                        .activeQuote(new CourseQuote(StaffRole.BUILDER, 0, 14_000L))
                        .scientistLoanTimer(0)
                        .build())
                .lastDiscoveryDate(base.date())
                .build();
        var expanded = new CampaignSnapshot(
                base.campaignId(),
                base.capturedRevision(),
                base.heroId(),
                base.improvements(),
                base.ruleSetId(),
                base.ruleSetRevision(),
                base.catalogueSetId(),
                base.catalogueFingerprint(),
                base.date(),
                base.opportunityCounter(),
                base.continuation(),
                base.admittedPhase(),
                base.admittedContext(),
                "COMMAND_ROOM",
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                new StrategicState(
                        base.strategic().politics(),
                        base.strategic().forces(),
                        base.strategic().records(),
                        modifiedEconomy));
        storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, expanded);

        submit(session, new GameCommand.OpenCampaignDisk());
        CommandOutcome loaded = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        assertThat(loaded.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isZero();

        submit(session, new GameCommand.OpenCampaignDisk());
        submit(session, new GameCommand.RequestSave(3, "round-trip"));
        CampaignSnapshot saved = storage.snapshotOf(new SaveSlot.ManualSlot(3)).orElseThrow();
        assertThat(saved.strategic().economy()).isEqualTo(modifiedEconomy);
    }

    @Test
    @DisplayName(
            "Opening Disk closes Commanders, preserves suspended Advisor 24 or unreplied SPACE_LOCAL, and saves cleanly")
    void returnableDiskPreservesSuspendedInteractionContextAcrossReturnAndSave() {
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(CATALOGUE, SEED, ImprovementSelections.allOff(), 55L, storage);
        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));

        // Commanders screen (screen 2) does NOT suspend across Disk; Return lands in COMMAND_ROOM.
        assertThat(submit(session, new GameCommand.OpenPersonnel()).projection().activeScreen())
                .isEqualTo(NavigationScreen.PERSONNEL);
        assertThat(submit(session, new GameCommand.OpenCampaignDisk())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Suspended Advisor dialogue (screen 24) returns cleanly and manual save restores PERSONNEL.
        assertThat(submit(session, new GameCommand.HireCandidate("bruce-jordan"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenAdvisorDialogue(StaffRole.PILOT))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.PERSONNEL);
        assertThat(submit(session, new GameCommand.OpenCampaignDisk())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.PERSONNEL);
        submit(session, new GameCommand.OpenCampaignDisk());
        CommandOutcome savedPersonnel = submit(session, new GameCommand.RequestSave(1, "personnel-disk-save"));
        assertThat(savedPersonnel.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(savedPersonnel.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
        CampaignSnapshot personnelSnapshot =
                storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        assertThat(personnelSnapshot.activeScreen()).isEqualTo("PERSONNEL");
        assertThat(personnelSnapshot.admittedContext()).isEqualTo(OpportunityGate.Context.RUNNING);
        assertThat(personnelSnapshot.strategic().economy().interaction())
                .isInstanceOf(SettledInteraction.Advisor.class);

        // Suspended unreplied SPACE_LOCAL dialogue returns cleanly with pendingOffer preserved.
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(submit(session, new GameCommand.OpenSpaceLocal())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.SPACE_LOCAL);
        assertThat(submit(session, new GameCommand.OpenLocalActor(LocalActor.BARTENDER))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenCampaignDisk())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        CommandOutcome returnedLocal = submit(session, new GameCommand.ReturnToCommandRoom());
        assertThat(returnedLocal.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);
        var activeView = (CampaignView.Active) returnedLocal.projection().campaign();
        assertThat(activeView.economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(SpaceLocalView.PendingOfferView.Active.class, offer -> {
                    assertThat(offer.actor()).isEqualTo(LocalActor.BARTENDER);
                    assertThat(offer.replied()).isFalse();
                });
        submit(session, new GameCommand.OpenCampaignDisk());
        CommandOutcome savedLocal = submit(session, new GameCommand.RequestSave(2, "local-disk-save"));
        assertThat(savedLocal.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);
        assertThat(storage.snapshotOf(new SaveSlot.ManualSlot(2)).orElseThrow().activeScreen())
                .isEqualTo("SPACE_LOCAL");
    }

    @Test
    @DisplayName("PlaySession saveSlotSummaries delegates safely under session lock without mutating session state")
    void playSessionExposesSaveSlotSummaries() {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 77L, new SnapshotSaveStorage());
        long revBefore = session.projection().revision();
        assertThat(session.saveSlotSummaries()).hasSize(13);
        assertThat(session.saveSlotSummaries().getFirst())
                .isEqualTo(new SaveSlotSummary.Empty(new SaveSlot.ManualSlot(1)));
        assertThat(session.projection().revision()).isEqualTo(revBefore);

        var unavailableSession = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 77L, SaveStorage.unavailable());
        assertThat(unavailableSession.saveSlotSummaries()).isEmpty();
    }

    @Test
    @DisplayName("Alien Talk post-answer internal failure latches SESSION_FAULTED and recovers via LoadSave")
    void alienTalkPostAnswerFaultLatchesSessionFaultedAndRecoversOnLoad() {
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(CATALOGUE, SEED, ImprovementSelections.allOff(), 17L, storage);
        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        submit(session, new GameCommand.OpenCampaignDisk());
        submit(session, new GameCommand.RequestSave(1, "base"));

        CampaignSnapshot base = storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        RetainedEconomyState baseEco = base.strategic().economy();
        var talkEco = baseEco.toBuilder()
                .starterTasks(List.of())
                .treasuryCarry(baseEco.treasuryCarry())
                .remoteOres(baseEco.remoteOres())
                .storageAlertState(baseEco.storageAlertState())
                .colonyDetails(baseEco.colonyDetails())
                .personnel(baseEco.personnel())
                .spaceLocal(baseEco.spaceLocal())
                .selectedBody(baseEco.selectedBody())
                .activeResearchId(baseEco.activeResearchId())
                .satelliteTheftDone(baseEco.satelliteTheftDone())
                .satelliteTheftTimer(baseEco.satelliteTheftTimer())
                .reconDetails(baseEco.reconDetails())
                .messages(baseEco.messages())
                .activeFleetListMode(baseEco.activeFleetListMode())
                .selectedMobileFleetId(baseEco.selectedMobileFleetId())
                .selectedPlanetForceId(baseEco.selectedPlanetForceId())
                .storyClocks(baseEco.storyClocks())
                .interaction(new SettledInteraction.AlienTalk(2, 1, false, 0, 0, 0))
                .selectedStarMapSystemId("amnesty")
                .build();
        var talkSnap = new CampaignSnapshot(
                base.campaignId(),
                base.capturedRevision(),
                base.heroId(),
                base.improvements(),
                base.ruleSetId(),
                base.ruleSetRevision(),
                base.catalogueSetId(),
                base.catalogueFingerprint(),
                base.date(),
                base.opportunityCounter(),
                base.continuation(),
                base.admittedPhase(),
                OpportunityGate.Context.DISK,
                "ALIEN_TALK",
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                new StrategicState(
                        base.strategic().politics(),
                        base.strategic().forces(),
                        base.strategic().records(),
                        talkEco));
        storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, talkSnap);

        submit(session, new GameCommand.OpenCampaignDisk());
        CommandOutcome loadedTalk = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        assertThat(loadedTalk.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(loadedTalk.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);

        session.armTestFaultAfterAlienTalkAnswerForTesting();
        CommandOutcome faulted = submit(session, new GameCommand.AnswerAlienTalk(1));
        assertThat(faulted.status()).isEqualTo(CommandStatus.SESSION_FAULTED);
        assertThat(faulted.projection().health()).isEqualTo(SessionHealth.SESSION_FAULTED);

        CommandOutcome recovered = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        assertThat(recovered.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(recovered.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(recovered.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }
}
