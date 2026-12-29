package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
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
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.workflow.SessionWorkflowState;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class CommandGatewayTest {
    private static final DefinitionCatalogue CATALOGUE = CoreTestCatalogues.standard();
    private static final NewGameSeed SEED = CoreTestCatalogues.standardSeed(CATALOGUE);

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Failed media retry and invalid replacement preserve the interrupted setup until verified rebind")
    void resumesInterruptedSetupAfterVerifiedMediaRebind() throws IOException {
        byte[] picture = {1, 2, 3};
        byte[] initialFacilities = {4, 5, 6};
        Path root = createValidMedia(picture, initialFacilities);
        var session = PlaySession.create(
                CATALOGUE,
                SEED,
                ApplicationPreferences.defaults().withMediaDirectory(root),
                customRecipe(picture, initialFacilities),
                SaveStorage.unavailable());
        var gateway = session.gateway();
        var initialMedia = gateway.readProjection().mediaState();
        submit(session, new GameCommand.OpenNewGameSetup());
        var setup = submit(session, new GameCommand.SetImprovement(Improvement.KEYBOARD_INPUT, true))
                .projection();
        assertThat(setup.mediaState()).isSameAs(initialMedia);
        var admitted = session.admittedMediaSet().orElseThrow();
        var pictureMember = admitted.findMember("GRAFIKA/OPTIONS.PIC").orElseThrow();
        Files.delete(root.resolve("GRAFIKA/OPTIONS.PIC"));

        assertThat(MediaAdmission.readVerifiedBytes(admitted, pictureMember)).hasSize((int) pictureMember.sizeBytes());
        // A decoder failure remains recoverable independently of source availability.
        var failure = new MediaRejection(
                MediaRejectionReason.MEMBER_FORMAT_INVALID,
                pictureMember.role(),
                pictureMember.canonicalRelativePath(),
                admitted.recipeId(),
                admitted.recipeRevision(),
                "Invalid decoded member");
        session.reportMediaFailure(admitted, failure);

        var interrupted = gateway.readProjection();
        assertThat(interrupted).isNotSameAs(setup);
        assertThat(interrupted.mediaState()).isInstanceOf(MediaStateProjection.Rejected.class);
        assertThat(interrupted.activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
        assertThat(interrupted.legalNextCommands()).contains("retryMedia");
        assertThat(session.admittedMediaSet()).isEmpty();
        var cancelled = submit(session, new GameCommand.CancelMediaSelection());
        assertThat(cancelled.reason()).isEqualTo(RejectionReason.MEDIA_REJECTED);
        assertThat(cancelled.projection()).isEqualTo(interrupted);
        assertThat(submit(session, new GameCommand.AdvanceFromNewGameSetup()).status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.RetryMedia()).reason()).isEqualTo(RejectionReason.MEDIA_REJECTED);
        assertThat(submit(session, new GameCommand.SelectMediaDirectory(tempDir.resolve("invalid")))
                        .reason())
                .isEqualTo(RejectionReason.MEDIA_REJECTED);
        assertThat(gateway.readProjection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
        assertThat(gateway.readProjection().improvementSelections()).isEqualTo(setup.improvementSelections());

        Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), picture);
        var recovered = submit(session, new GameCommand.RetryMedia());
        assertThat(recovered.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(recovered.projection().activeScreen()).isEqualTo(NavigationScreen.NEW_GAME_SETUP);
        assertThat(recovered.projection().sessionId()).isEqualTo(setup.sessionId());
        assertThat(recovered.projection().improvementSelections()).isEqualTo(setup.improvementSelections());
        assertThat(recovered.projection().campaignCreated()).isFalse();
        session.reportMediaFailure(admitted, failure);
        assertThat(gateway.readProjection()).isEqualTo(recovered.projection());
        assertThat(submit(session, new GameCommand.RetryMedia()).reason()).isEqualTo(RejectionReason.WRONG_PHASE);
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }

    @Test
    @DisplayName("Media loss while the chooser is open retains its setup caller and the original retry directory")
    void recoversSetupCallerWhenBindingFailsDuringSelection() throws IOException {
        byte[] picture = {1, 2, 3};
        byte[] initialFacilities = {4, 5, 6};
        Path root = createValidMedia(picture, initialFacilities);
        var session = PlaySession.create(
                CATALOGUE,
                SEED,
                ApplicationPreferences.defaults().withMediaDirectory(root),
                customRecipe(picture, initialFacilities),
                SaveStorage.unavailable());
        submit(session, new GameCommand.OpenNewGameSetup());
        var setup = submit(session, new GameCommand.SetImprovement(Improvement.KEYBOARD_INPUT, true))
                .projection();
        var admitted = session.admittedMediaSet().orElseThrow();
        var selecting = submit(session, new GameCommand.OpenMediaSelection()).projection();
        Files.delete(root.resolve("GRAFIKA/OPTIONS.PIC"));
        var member = admitted.findMember("GRAFIKA/OPTIONS.PIC").orElseThrow();
        assertThat(MediaAdmission.readVerifiedBytes(admitted, member)).hasSize((int) member.sizeBytes());
        // A decoder failure remains recoverable independently of source availability.
        var failure = new MediaRejection(
                MediaRejectionReason.MEMBER_FORMAT_INVALID,
                member.role(),
                member.canonicalRelativePath(),
                admitted.recipeId(),
                admitted.recipeRevision(),
                "Invalid decoded member");
        session.reportMediaFailure(admitted, failure);

        assertThat(session.gateway()
                        .submit(CommandEnvelope.atRevision(
                                selecting.sessionId(),
                                selecting.revision(),
                                CommandSource.HEADLESS,
                                new GameCommand.CancelMediaSelection()))
                        .reason())
                .isEqualTo(RejectionReason.STALE_REVISION);
        Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), picture);
        var recovered = submit(session, new GameCommand.RetryMedia());
        assertThat(recovered.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(recovered.projection().activeScreen()).isEqualTo(setup.activeScreen());
        assertThat(recovered.projection().improvementSelections()).isEqualTo(setup.improvementSelections());
    }

    @Test
    @DisplayName(
            "Media bootstrap rejects missing/cancelled selection and unlocks entry navigation only after admission")
    void gatesEntryNavigationOnAdmittedMedia() throws IOException {
        byte[] picBytes = "PIC_DATA".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT_DATA".getBytes(StandardCharsets.UTF_8);
        var recipe = customRecipe(picBytes, initBytes);

        var session = PlaySession.create(
                CATALOGUE, SEED, ApplicationPreferences.defaults(), recipe, SaveStorage.unavailable());
        var gateway = session.gateway();
        assertThat(gateway.readProjection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
        assertThat(gateway.readProjection().campaignCreated()).isFalse();

        // Cannot enter setup or disk before admitting media.
        var blockedSetup = gateway.submit(
                CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        assertThat(blockedSetup.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(blockedSetup.reason()).isEqualTo(RejectionReason.MEDIA_NOT_ADMITTED);

        // Cancelled initial selection stays on bootstrap with actionable diagnostic.
        var cancelled = gateway.submit(
                CommandEnvelope.of(session.sessionId(), CommandSource.POINTER, new GameCommand.CancelMediaSelection()));
        assertThat(cancelled.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(cancelled.reason()).isEqualTo(RejectionReason.MEDIA_REJECTED);
        assertThat(cancelled.projection().mediaState()).isInstanceOf(MediaStateProjection.Rejected.class);

        // Invalid directory keeps recovery UI without advancing revision.
        long revBeforeBad = gateway.readProjection().revision();
        var invalidDir = gateway.submit(CommandEnvelope.of(
                session.sessionId(),
                CommandSource.POINTER,
                new GameCommand.SelectMediaDirectory(tempDir.resolve("missing"))));
        assertThat(invalidDir.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(invalidDir.reason()).isEqualTo(RejectionReason.MEDIA_REJECTED);
        assertThat(invalidDir.revision()).isEqualTo(revBeforeBad);

        // Admitting valid directory unlocks ENTRY_MENU.
        Path validRoot = createValidMedia(picBytes, initBytes);
        var admitted = gateway.submit(CommandEnvelope.of(
                session.sessionId(), CommandSource.POINTER, new GameCommand.SelectMediaDirectory(validRoot)));
        assertThat(admitted.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(admitted.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
        assertThat(admitted.projection().mediaState()).isInstanceOf(MediaStateProjection.Admitted.class);
        assertThat(admitted.projection().campaignCreated()).isFalse();

        // Reselection cancel while valid media is already admitted returns cleanly to ENTRY_MENU.
        var openReselect = gateway.submit(
                CommandEnvelope.of(session.sessionId(), CommandSource.POINTER, new GameCommand.OpenMediaSelection()));
        assertThat(openReselect.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
        var cancelReselect = gateway.submit(
                CommandEnvelope.of(session.sessionId(), CommandSource.POINTER, new GameCommand.CancelMediaSelection()));
        assertThat(cancelReselect.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(cancelReselect.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
    }

    @Test
    @DisplayName(
            "Entry navigation supports eight independent Improvements, nonmutating unavailable destinations, and clean exit")
    void routesSetupDiskAndExitWithoutCreatingCampaign() {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 0L, SaveStorage.unavailable());
        var gateway = session.gateway();

        var toSetup = gateway.submit(
                CommandEnvelope.of(session.sessionId(), CommandSource.POINTER, new GameCommand.OpenNewGameSetup()));
        assertThat(toSetup.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(toSetup.projection().activeScreen()).isEqualTo(NavigationScreen.NEW_GAME_SETUP);

        // Toggle every Improvement independently without cross-coupling.
        for (var improvement : Improvement.values()) {
            var enabledOutcome = gateway.submit(CommandEnvelope.of(
                    session.sessionId(), CommandSource.POINTER, new GameCommand.SetImprovement(improvement, true)));
            assertThat(enabledOutcome.status()).isEqualTo(CommandStatus.APPLIED);
            assertThat(enabledOutcome.projection().improvementSelections().isEnabled(improvement))
                    .isTrue();
        }
        assertThat(gateway.readProjection().improvementSelections().bitmask()).isEqualTo(255);

        var disabledOne = gateway.submit(CommandEnvelope.of(
                session.sessionId(),
                CommandSource.HEADLESS,
                new GameCommand.SetImprovement(Improvement.AUTOSAVE, false)));
        assertThat(disabledOne.projection().improvementSelections().isEnabled(Improvement.AUTOSAVE))
                .isFalse();
        assertThat(disabledOne.projection().improvementSelections().enabled()).hasSize(7);

        // Advance -> Hero selection boundary without creating campaign yet.
        var toHero = gateway.submit(CommandEnvelope.of(
                session.sessionId(), CommandSource.POINTER, new GameCommand.AdvanceFromNewGameSetup()));
        assertThat(toHero.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(toHero.projection().activeScreen()).isEqualTo(NavigationScreen.HERO_SELECTION);
        assertThat(toHero.projection().campaignCreated()).isFalse();

        // Return to setup -> entry menu -> entry Disk.
        assertThat(gateway.submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.POINTER, new GameCommand.ReturnToNewGameSetup()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.NEW_GAME_SETUP);
        assertThat(gateway.submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.POINTER, new GameCommand.ReturnToEntryMenu()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.ENTRY_MENU);

        var toDisk = gateway.submit(
                CommandEnvelope.of(session.sessionId(), CommandSource.POINTER, new GameCommand.OpenEntryDisk()));
        assertThat(toDisk.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(toDisk.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);

        // Entry Disk load attempts are nonmutating.
        long revBeforeSlot = toDisk.revision();
        var loadAttempt = gateway.submit(CommandEnvelope.of(
                session.sessionId(), CommandSource.POINTER, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1))));
        assertThat(loadAttempt.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(loadAttempt.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
        assertThat(loadAttempt.revision()).isEqualTo(revBeforeSlot);

        for (int invalidSlot : List.of(-1, 0, 13, 99)) {
            assertThatThrownBy(() -> new SaveSlot.ManualSlot(invalidSlot))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("1..12");
        }

        // Return and exit cleanly.
        gateway.submit(
                CommandEnvelope.of(session.sessionId(), CommandSource.POINTER, new GameCommand.ReturnToEntryMenu()));
        var exited = gateway.submit(
                CommandEnvelope.of(session.sessionId(), CommandSource.POINTER, new GameCommand.RequestExit()));
        assertThat(exited.status()).isEqualTo(CommandStatus.TERMINAL);
        assertThat(exited.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
        assertThat(exited.projection().campaignCreated()).isFalse();
    }

    @Test
    @DisplayName(
            "Command gateway rejects wrong session, stale revision, wrong phase, exited session, and faulted session")
    void rejectsWrongContextStaleRevisionAndFaultedSession() {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 0L, SaveStorage.unavailable());
        var gateway = session.gateway();

        var wrongSession = gateway.submit(
                CommandEnvelope.of(SessionId.generate(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        assertThat(wrongSession.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(wrongSession.reason()).isEqualTo(RejectionReason.WRONG_SESSION);

        long currentRev = gateway.readProjection().revision();
        var staleRev = gateway.submit(CommandEnvelope.atRevision(
                session.sessionId(), currentRev + 5, CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        assertThat(staleRev.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(staleRev.reason()).isEqualTo(RejectionReason.STALE_REVISION);
        assertThat(staleRev.revision()).isEqualTo(currentRev);

        var wrongPhase = gateway.submit(CommandEnvelope.of(
                session.sessionId(),
                CommandSource.HEADLESS,
                new GameCommand.SetImprovement(Improvement.TRADE_ROUTES, true)));
        assertThat(wrongPhase.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(wrongPhase.reason()).isEqualTo(RejectionReason.WRONG_PHASE);

        session.reportMediaFailure(new MediaRejection(
                MediaRejectionReason.MEMBER_UNREADABLE,
                "scene.entry-menu",
                "GRAFIKA/OPTIONS.PIC",
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE.recipeId(),
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE.recipeRevision(),
                "Missing file during render"));
        assertThat(gateway.readProjection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);

        session.latchSessionFault("Simulated internal fault");
        long faultedRevision = gateway.readProjection().revision();
        session.reportMediaFailure(new MediaRejection(
                MediaRejectionReason.MEMBER_UNREADABLE,
                "scene.entry-menu",
                "GRAFIKA/OPTIONS.PIC",
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE.recipeId(),
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE.recipeRevision(),
                "Ignored while faulted"));
        assertThat(gateway.readProjection().revision()).isEqualTo(faultedRevision);
        var faulted = gateway.submit(
                CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, new GameCommand.RequestExit()));
        assertThat(faulted.status()).isEqualTo(CommandStatus.SESSION_FAULTED);
        assertThat(faulted.reason()).isEqualTo(RejectionReason.SESSION_FAULTED);

        var exitedSession = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 0L, SaveStorage.unavailable());
        exitedSession
                .gateway()
                .submit(CommandEnvelope.of(
                        exitedSession.sessionId(), CommandSource.HEADLESS, new GameCommand.RequestExit()));
        long exitedRevision = exitedSession.projection().revision();
        exitedSession.reportMediaFailure(new MediaRejection(
                MediaRejectionReason.MEMBER_UNREADABLE,
                "scene.entry-menu",
                "GRAFIKA/OPTIONS.PIC",
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE.recipeId(),
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE.recipeRevision(),
                "Ignored after exit"));
        assertThat(exitedSession.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
        assertThat(exitedSession.projection().revision()).isEqualTo(exitedRevision);
    }

    @Test
    @DisplayName(
            "Hero selection initialises funded campaign, enters Command Room, and advances bounded clock without leaking privileged state")
    void heroSelectionStartsCampaignAndExecutesCommandRoomClock() {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 77L, SaveStorage.unavailable());
        assertThat(submit(session, new GameCommand.OpenNewGameSetup()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.SetImprovement(Improvement.KEYBOARD_INPUT, true))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdvanceFromNewGameSetup()).status())
                .isEqualTo(CommandStatus.APPLIED);

        var started = submit(session, new GameCommand.SelectHero(HeroId.HERO_TWO));
        assertThat(started.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(started.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(started.projection().campaignCreated()).isTrue();
        assertThat(started.projection().improvementSelections().isEnabled(Improvement.KEYBOARD_INPUT))
                .isTrue();

        var initialCampaign = (CampaignView.Active) started.projection().campaign();
        assertThat(initialCampaign.hero()).isEqualTo(HeroId.HERO_TWO);
        assertThat(initialCampaign.date()).isEqualTo(new GameDate(2927, 8, 13, 23));
        assertThat(initialCampaign.opportunityCounter()).isZero();
        assertThat(initialCampaign.resources().credits()).isEqualTo(120_000L);
        assertThat(initialCampaign.resources().productionRate()).isEqualTo(10);
        assertThat(initialCampaign.storyGrade()).isEqualTo(1);
        assertThat(initialCampaign.elapsedHours()).isZero();
        assertThat(initialCampaign.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);

        // Cannot re-select Hero or return to setup once campaign is active.
        assertThat(submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE)).reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);
        assertThat(submit(session, new GameCommand.ReturnToNewGameSetup()).reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);
        assertThat(submit(session, new GameCommand.SetImprovement(Improvement.AUTOSAVE, true))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        // First legitimate command: BoostClock raises counter to 100 without advancing date.
        var boosted = submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertThat(boosted.status()).isEqualTo(CommandStatus.APPLIED);
        var boostedCampaign = (CampaignView.Active) boosted.projection().campaign();
        assertThat(boostedCampaign.opportunityCounter()).isEqualTo(100);
        assertThat(boostedCampaign.date()).isEqualTo(new GameDate(2927, 8, 13, 23));
        assertThat(boostedCampaign.lastCommandElapsedHours()).isZero();

        // AdvanceOpportunity crosses >100, advances midnight hour, and settles counter to 0.
        var advanced = submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(advanced.status()).isEqualTo(CommandStatus.APPLIED);
        var advancedCampaign = (CampaignView.Active) advanced.projection().campaign();
        assertThat(advancedCampaign.date()).isEqualTo(new GameDate(2927, 8, 14, 0));
        assertThat(advancedCampaign.opportunityCounter()).isZero();
        assertThat(advancedCampaign.elapsedHours()).isEqualTo(1);
        assertThat(advancedCampaign.lastCommandElapsedHours()).isEqualTo(1);

        // Campaign Disk pauses counter increment on AdvanceOpportunity.
        assertThat(submit(session, new GameCommand.OpenCampaignDisk())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        var diskOpp = submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(diskOpp.status()).isEqualTo(CommandStatus.APPLIED);
        var diskCampaign = (CampaignView.Active) diskOpp.projection().campaign();
        assertThat(diskCampaign.opportunityCounter()).isZero();
        assertThat(diskCampaign.lastCommandElapsedHours()).isZero();
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Wrong notice ACK is rejected without mutating revision.
        long revBeforeAck = session.projection().revision();
        assertThat(submit(session, new GameCommand.AcknowledgeNotice("notice#1"))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);
        assertThat(session.projection().revision()).isEqualTo(revBeforeAck);
    }

    @Test
    @DisplayName("Malformed admitted initialisation data still fails at Hero selection after a source change")
    void malformedAdmittedInitRecoversWithoutCampaign() throws IOException {
        byte[] picture = {1, 2, 3};
        byte[] initialFacilities = {4, 5, 6};
        Path root = createValidMedia(picture, initialFacilities);
        var session = PlaySession.create(
                CATALOGUE,
                SEED,
                ApplicationPreferences.defaults().withMediaDirectory(root),
                customRecipe(picture, initialFacilities),
                SaveStorage.unavailable());
        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());

        // Corrupt SAVE/INIT before Hero selection
        Files.write(root.resolve("SAVE/INIT"), new byte[] {9, 9, 9});
        var rejected = submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        assertThat(rejected.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(rejected.reason()).isEqualTo(RejectionReason.MEDIA_REJECTED);
        assertThat(rejected.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
        assertThat(rejected.projection().campaignCreated()).isFalse();
        assertThat(rejected.projection().campaign()).isInstanceOf(CampaignView.None.class);
    }

    private Path createValidMedia(byte[] picBytes, byte[] initBytes) throws IOException {
        Path root = tempDir.resolve("media");
        Files.createDirectories(root.resolve("GRAFIKA"));
        Files.createDirectories(root.resolve("SAVE"));
        Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
        Files.write(root.resolve("SAVE/INIT"), initBytes);
        return root;
    }

    private static MediaRecipe customRecipe(byte[] picBytes, byte[] initBytes) {
        return new MediaRecipe(
                "test-entry",
                1,
                "test-edition",
                4096,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "scene.entry-menu",
                                "GRAFIKA/OPTIONS.PIC",
                                picBytes.length,
                                MediaAdmission.sha256Hex(picBytes)),
                        new MediaRecipe.RequiredMember(
                                "data.initial-facilities",
                                "SAVE/INIT",
                                initBytes.length,
                                MediaAdmission.sha256Hex(initBytes))));
    }

    @Test
    @DisplayName(
            "Repeated inspections share immutable snapshots without changing seeded command results or random draws")
    void projectionReuse() {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 77L, SaveStorage.unavailable());
        var control = PlaySession.forSyntheticTesting(
                CATALOGUE, SEED, ImprovementSelections.allOff(), 77L, SaveStorage.unavailable());
        for (GameCommand command : List.of(
                new GameCommand.OpenNewGameSetup(),
                new GameCommand.AdvanceFromNewGameSetup(),
                new GameCommand.SelectHero(HeroId.HERO_ONE),
                new GameCommand.OpenCampaignDisk())) {
            var before = session.projection();
            assertThat(session.gateway().readProjection()).isSameAs(before);
            var expected = submit(control, command);
            var actual = submit(session, command);
            assertThat(actual.status()).isEqualTo(expected.status());
            assertThat(session.projection()).isSameAs(actual.projection()).isNotSameAs(before);
            assertThat(actual.projection().campaign())
                    .usingRecursiveComparison()
                    .ignoringFields("campaignId")
                    .isEqualTo(expected.projection().campaign());
            assertThat(session.campaignDiagnostics()).isEqualTo(control.campaignDiagnostics());
        }
        for (Runnable hook : List.<Runnable>of(
                session::armTestFaultAfterPaidDebitForTesting,
                session::armTestFaultMidHomeLossForTesting,
                session::armTestFaultAfterAlienTalkAnswerForTesting,
                session::injectFaultAfterSpaceCasualtyBookingForTesting,
                session::injectFaultAfterGroundCasualtyBookingForTesting,
                () -> session.setUnsafeFoundingContextForTesting(true),
                () -> session.adjustHomeEnergonForTesting(1))) {
            var old = session.projection();
            hook.run();
            assertThat(session.projection()).isNotSameAs(old);
        }
        var prior = session.projection();
        session.latchSessionFault("fault");
        assertThat(session.projection()).isNotSameAs(prior);
        assertThat(session.projection().health()).isEqualTo(SessionHealth.SESSION_FAULTED);
    }
}
