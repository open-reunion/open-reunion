package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProviderException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NativeSaveEnvelope;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class NativeSessionTest {
    private static final SaveSlot.ManualSlot FIRST_SLOT = new SaveSlot.ManualSlot(1);
    private static final SaveSlot.RollingSlot ROLLING_SLOT = new SaveSlot.RollingSlot();

    @TempDir
    Path directory;

    @Test
    @DisplayName("Two fresh opening campaigns issue the same force identities and first draw and restore every owner")
    void initialisesAndRestoresQualifiedWorld() {
        var storage = new FileSaveStorage(directory);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        var first = PlaySession.forSyntheticTesting(catalogue, seed, ImprovementSelections.allOff(), 0, storage);
        var second = PlaySession.forSyntheticTesting(catalogue, seed, ImprovementSelections.allOff(), 0, storage);
        startCampaign(first);
        startCampaign(second);
        assertThat(first.sessionId()).isNotEqualTo(second.sessionId());
        var firstFacts = first.campaignDiagnostics().orElseThrow();
        var secondFacts = second.campaignDiagnostics().orElseThrow();
        assertThat(firstFacts).isEqualTo(secondFacts);
        assertThat(firstFacts.gameplayDraws()).isEqualTo(1);
        assertThat(firstFacts.randomState()).isEqualTo(1);
        assertThat(firstFacts.sampledDeadline()).isEqualTo(6000);
        var firstView = (CampaignView.Active) first.projection().campaign();
        var secondView = (CampaignView.Active) second.projection().campaign();
        assertThat(firstView.campaignId()).isNotEqualTo(secondView.campaignId());
        assertThat(firstView.knownBodies())
                .anySatisfy(body -> {
                    assertThat(body.displayName()).isEqualTo("Apollo");
                    assertThat(body.surveyed()).isTrue();
                    assertThat(body.infoLevel()).isZero();
                })
                .noneMatch(body -> body.bodyId().equals("amnesty.p7"));
        assertThat(firstView.localForces()).singleElement().satisfies(force -> {
            assertThat(force.bodyId()).isEqualTo("amnesty.p5");
            assertThat(force.capacityThousands()).isZero();
        });
        applied(first, new GameCommand.OpenCampaignDisk());
        applied(first, new GameCommand.RequestSave(1, "opening"));
        var saved = (SaveStorage.LoadResult.Loaded) storage.read(FIRST_SLOT, catalogue);
        assertThat(saved.snapshot().strategic()).isEqualTo(firstFacts.strategic());
        assertThat(saved.snapshot().universe()).isEqualTo(firstFacts.universe());
        var oldId = first.sessionId();
        applied(first, new GameCommand.OpenCampaignDisk());
        applied(first, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(first.sessionId()).isNotEqualTo(oldId);
        var restored = first.campaignDiagnostics().orElseThrow();
        assertThat(restored.strategic()).isEqualTo(firstFacts.strategic());
        assertThat(restored.universe()).isEqualTo(firstFacts.universe());
        assertThat(restored.sampledDeadline()).isEqualTo(firstFacts.sampledDeadline());
        assertThat(restored.gameplayDraws()).isZero();
        assertThat(first.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        applied(first, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        applied(first, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(second.campaignDiagnostics()).contains(secondFacts);
        assertThat(((CampaignView.Active) second.projection().campaign()).date())
                .isEqualTo(seed.date());
    }

    @Test
    @DisplayName("Saving during media recovery preserves valid slot bytes and recovery can load them")
    void mediaRecoveryPreservesSlot() throws IOException {
        Path media = directory.resolve("media");
        Files.createDirectories(media);
        Path picture = media.resolve("entry.pic");
        byte[] pictureBytes = {1, 2, 3};
        byte[] init = new byte[14_002];
        Files.createDirectories(media.resolve("SAVE"));
        Files.write(picture, pictureBytes);
        Files.write(media.resolve("SAVE/INIT"), init);
        var recipe = new MediaRecipe(
                "test-entry",
                1,
                "test",
                4096,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "scene.entry-menu",
                                "entry.pic",
                                pictureBytes.length,
                                MediaAdmission.sha256Hex(pictureBytes)),
                        new MediaRecipe.RequiredMember(
                                "data.initial-facilities", "SAVE/INIT", init.length, MediaAdmission.sha256Hex(init))));
        Path saveDir = directory.resolve("slots");
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ApplicationPreferences.defaults().withMediaDirectory(media),
                recipe,
                new FileSaveStorage(saveDir));
        startCampaign(session);
        applied(session, new GameCommand.RequestSave(1, "good"));
        Path slot = saveDir.resolve("slot-01.json");
        byte[] original = Files.readAllBytes(slot);
        Files.delete(picture);
        var binding = session.admittedMediaSet().orElseThrow();
        var member = binding.findMember("entry.pic").orElseThrow();
        assertThat(MediaAdmission.readVerifiedBytes(binding, member)).hasSize((int) member.sizeBytes());
        // A decoder failure remains recoverable independently of source availability.
        var failure = new MediaRejection(
                MediaRejectionReason.MEMBER_FORMAT_INVALID,
                member.role(),
                member.canonicalRelativePath(),
                binding.recipeId(),
                binding.recipeRevision(),
                "Invalid decoded member");
        session.reportMediaFailure(binding, failure);
        var interrupted = session.projection();

        var refused = submit(session, new GameCommand.RequestSave(1, "during-recovery"));
        assertThat(refused.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(refused.projection()).isEqualTo(interrupted);
        assertThat(Files.readAllBytes(slot)).isEqualTo(original);

        Files.write(picture, pictureBytes);
        applied(session, new GameCommand.RetryMedia());
        applied(session, new GameCommand.OpenCampaignDisk());
        applied(session, new GameCommand.LoadSave(FIRST_SLOT));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(Files.readAllBytes(slot)).isEqualTo(original);
    }

    @ParameterizedTest(name = "Loaded from {0}")
    @EnumSource(
            value = NavigationScreen.class,
            names = {"ENTRY_DISK", "CAMPAIGN_DISK"})
    @DisplayName("A Disk rolling candidate resumes in the Command Room and settles its owed hour once")
    void rollingLoadGatesOtherCommands(NavigationScreen sourceScreen) throws IOException {
        var storage = new FileSaveStorage(directory);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var source = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                24L,
                storage);
        startCampaign(source);
        int hoursThroughSeventhMidnight = 1 + 6 * 24;
        for (int hour = 0; hour < hoursThroughSeventhMidnight; hour++) {
            applied(source, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            applied(source, new GameCommand.AdvanceOpportunity(Phase.HELD));
        }
        var uninterrupted = (CampaignView.Active) source.projection().campaign();
        var saved = (SaveStorage.LoadResult.Loaded) storage.read(ROLLING_SLOT, catalogue);
        assertThat(saved.snapshot().continuation()).isEqualTo(ContinuationKind.HOUR_READY);
        assertThat(saved.snapshot().admittedPhase()).isEqualTo(Phase.HELD);
        PlaySession session = source;
        if (sourceScreen == NavigationScreen.ENTRY_DISK) {
            session = PlaySession.forSyntheticTesting(
                    catalogue, NewGameSeedLoader.loadStandard(catalogue), ImprovementSelections.allOff(), 0L, storage);
            applied(session, new GameCommand.OpenEntryDisk());
        } else {
            applied(session, new GameCommand.OpenCampaignDisk());
        }
        assertThat(session.projection().activeScreen()).isEqualTo(sourceScreen);
        Path rollingFile = directory.resolve("autosave.json");
        byte[] autosave = Files.readAllBytes(rollingFile);
        assertInvalidLoadPreservesProjection(
                session, rechecksum(autosave, new Mutation("\"clock\":\"running\"", "\"clock\":\"space-battle\"")));
        assertInvalidLoadPreservesProjection(
                session,
                rechecksum(autosave, new Mutation("\"opportunityCounter\":101", "\"opportunityCounter\":100")));
        byte[] diskCandidate = rechecksum(
                autosave,
                new Mutation(
                        "\"clock\":\"running\",\"screen\":\"command-room\"",
                        "\"clock\":\"disk\",\"screen\":\"campaign-disk\""));
        Files.write(rollingFile, diskCandidate);
        var oldSessionId = session.sessionId();
        applied(session, new GameCommand.LoadSave(ROLLING_SLOT));
        var waiting = session.projection();
        assertThat(waiting.activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(waiting.sessionId()).isNotEqualTo(oldSessionId);
        assertThat(Files.readAllBytes(rollingFile)).isEqualTo(diskCandidate);
        var restoredRandom = session.campaignDiagnostics().orElseThrow();
        assertThat(restoredRandom.gameplayDraws()).isZero();
        var owed = (CampaignView.Active) waiting.campaign();
        assertThat(owed.date()).isEqualTo(saved.snapshot().date());
        assertThat(owed.opportunityCounter()).isEqualTo(101);
        assertThat(owed.owedHourPending()).isTrue();
        for (GameCommand command : List.of(
                new GameCommand.BoostClock(ClockGesture.LEFT_HELD),
                new GameCommand.OpenCampaignDisk(),
                new GameCommand.QuickSave())) {
            var refused = submit(session, command);
            assertThat(refused.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(refused.projection()).isEqualTo(waiting);
        }

        applied(session, new GameCommand.RequestSave(3, "after-admitted-hour"));
        assertThat(session.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(directory.resolve("slot-03.json")).doesNotExist();
        applied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        var resumedView = (CampaignView.Active) session.projection().campaign();
        assertThat(resumedView.date()).isEqualTo(uninterrupted.date());
        assertThat(resumedView.elapsedHours()).isEqualTo(uninterrupted.elapsedHours());
        assertThat(resumedView.opportunityCounter()).isEqualTo(uninterrupted.opportunityCounter());
        assertThat(resumedView.owedHourPending()).isFalse();
        assertThat(resumedView.pendingNotice()).isEqualTo(uninterrupted.pendingNotice());
        var postOwedDiag = session.campaignDiagnostics().orElseThrow();
        assertThat(postOwedDiag.sampledDeadline()).isEqualTo(restoredRandom.sampledDeadline());
        assertThat(postOwedDiag.gameplayDraws()).isPositive();
        assertThat(session.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        var settled = (SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(3), session.catalogue());
        assertThat(settled.snapshot().continuation()).isEqualTo(ContinuationKind.AWAITING_INPUT);
        assertThat(settled.snapshot().date()).isEqualTo(uninterrupted.date());
        assertThat(settled.snapshot().admittedPhase()).isEqualTo(Phase.HELD);
        applied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        var subsequent = (CampaignView.Active) session.projection().campaign();
        assertThat(subsequent.date()).isEqualTo(uninterrupted.date());
        assertThat(subsequent.opportunityCounter()).isEqualTo(1);
        assertThat(subsequent.pendingNotice()).isEqualTo(uninterrupted.pendingNotice());
    }

    @Test
    @DisplayName(
            "A deferred Disk save returns to the room only after acknowledgement settles the hour and writes the slot")
    void deferredDiskSaveReturnsToRoomWhenWritten() throws IOException {
        var storage = new FileSaveStorage(directory);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forPositionedNoticeTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), ImprovementSelections.allOff(), 24L, storage);
        startCampaign(session);
        applied(session, new GameCommand.RequestSave(1, "before-hour"));
        Path opening = directory.resolve("slot-01.json");
        // This fixture positions a due counter without marking its hour admitted.
        Files.write(
                opening,
                rechecksum(
                        Files.readAllBytes(opening),
                        new Mutation("\"opportunityCounter\":0", "\"opportunityCounter\":101")));
        applied(session, new GameCommand.OpenCampaignDisk());
        applied(session, new GameCommand.LoadSave(FIRST_SLOT));
        applied(session, new GameCommand.OpenCampaignDisk());
        applied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        var blocking = (CampaignView.Active) session.projection().campaign();
        assertThat(blocking.pendingNotice()).isInstanceOf(PendingNoticeView.IdeaReady.class);
        var notice = (PendingNoticeView.IdeaReady) blocking.pendingNotice();

        applied(session, new GameCommand.RequestSave(2, "after-notice"));
        var deferred = session.projection();
        Path destination = directory.resolve("slot-02.json");
        assertThat(deferred.activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        assertThat(deferred.saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(destination).doesNotExist();
        assertThat(submit(session, new GameCommand.AcknowledgeNotice("unknown")).projection())
                .isEqualTo(deferred);

        applied(session, new GameCommand.AcknowledgeNotice(notice.noticeId()));
        var completed = session.projection();
        assertThat(completed.activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(completed.sessionId()).isEqualTo(deferred.sessionId());
        assertThat(completed.saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        var snapshot = ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(2), catalogue)).snapshot();
        assertThat(snapshot.activeScreen()).isEqualTo("CAMPAIGN_DISK");
        assertThat(snapshot.date()).isEqualTo(blocking.date());
        assertThat(snapshot.opportunityCounter()).isZero();
    }

    @Test
    @DisplayName(
            "Two player loads use independent entropy and a matched-stream restore follows the uninterrupted opening")
    void restoresFreshEntropyWithoutDrawsAndMatchesTheUninterruptedOpening() throws IOException {
        var storage = new FileSaveStorage(directory);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        var reference = PlaySession.forSyntheticTesting(catalogue, seed, ImprovementSelections.allOff(), 17L, storage);
        startCampaign(reference);
        var original = reference.campaignDiagnostics().orElseThrow();
        applied(reference, new GameCommand.RequestSave(1, "comparison"));
        Path file = directory.resolve("slot-01.json");
        byte[] bytes = Files.readAllBytes(file);
        long secondSeed = 1L;
        int firstSample = new ReunionLcg32(original.randomState()).nextWord(400);
        while (new ReunionLcg32(secondSeed).nextWord(400) == firstSample || secondSeed == original.randomState()) {
            secondSeed++;
        }
        long[] loadSeeds = {original.randomState(), secondSeed};
        var loads = new AtomicInteger();
        var candidate =
                PlaySession.forRandomTesting(catalogue, seed, 29L, storage, () -> loadSeeds[loads.getAndIncrement()]);
        applied(candidate, new GameCommand.OpenEntryDisk());
        var before = candidate.projection();
        assertThat(submit(candidate, new GameCommand.LoadSave(new SaveSlot.ManualSlot(12)))
                        .projection())
                .isEqualTo(before);
        assertThat(loads.get()).isZero();
        applied(candidate, new GameCommand.LoadSave(FIRST_SLOT));
        assertThat(candidate.sessionId()).isNotEqualTo(before.sessionId());
        var matched = candidate.campaignDiagnostics().orElseThrow();
        assertThat(original.gameplayDraws()).isEqualTo(1);
        assertThat(matched.gameplayDraws()).isZero();
        assertThat(matched.randomState()).isEqualTo(original.randomState());
        assertThat(matched.sampledDeadline()).isEqualTo(original.sampledDeadline());
        assertThat(new ReunionLcg32(matched.randomState()).nextUnsigned32())
                .isEqualTo(new ReunionLcg32(original.randomState()).nextUnsigned32());

        for (PlaySession session : List.of(reference, candidate)) {
            applied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            applied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        assertThat(candidate.projection().campaign())
                .isEqualTo(reference.projection().campaign());
        var candidateAfter = candidate.campaignDiagnostics().orElseThrow();
        var referenceAfter = reference.campaignDiagnostics().orElseThrow();
        assertThat(candidateAfter.sampledDeadline()).isEqualTo(original.sampledDeadline());
        assertThat(candidateAfter.randomState()).isEqualTo(referenceAfter.randomState());
        assertThat(candidateAfter.strategic()).isEqualTo(referenceAfter.strategic());
        assertThat(candidateAfter.universe()).isEqualTo(referenceAfter.universe());
        assertThat(candidateAfter.gameplayDraws()).isPositive();
        assertThat(referenceAfter.gameplayDraws()).isEqualTo(original.gameplayDraws() + candidateAfter.gameplayDraws());
        var firstHandle = candidate.sessionId();
        applied(candidate, new GameCommand.OpenCampaignDisk());
        applied(candidate, new GameCommand.LoadSave(FIRST_SLOT));
        var independent = candidate.campaignDiagnostics().orElseThrow();
        assertThat(candidate.sessionId()).isNotEqualTo(firstHandle);
        assertThat(independent.randomState()).isEqualTo(loadSeeds[1]).isNotEqualTo(matched.randomState());
        assertThat(independent.gameplayDraws()).isZero();
        assertThat(independent.sampledDeadline()).isEqualTo(matched.sampledDeadline());
        assertThat(new ReunionLcg32(independent.randomState()).nextWord(400))
                .isNotEqualTo(new ReunionLcg32(matched.randomState()).nextWord(400));
        assertThat(loads.get()).isEqualTo(2);
        assertThat(Files.readAllBytes(file)).isEqualTo(bytes);
    }

    @Test
    @DisplayName(
            "Player load restores frozen campaign Improvements independently of later setup changes and preserves live state on tampered Improvements or entropy failure")
    void restoresFrozenImprovementsAndPreservesLiveSessionOnTamperedOrEntropyFailure() throws IOException {
        var storage = new FileSaveStorage(directory);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        var frozen = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        var source = PlaySession.forSyntheticTesting(catalogue, seed, frozen, 17L, storage);
        startCampaign(source);
        applied(source, new GameCommand.RequestSave(1, "frozen-improvements"));
        Path slot1 = directory.resolve("slot-01.json");
        byte[] validBytes = Files.readAllBytes(slot1);

        var throwEntropy = new AtomicBoolean(false);
        var target = PlaySession.forRandomTesting(catalogue, seed, 31L, storage, () -> {
            if (throwEntropy.get()) {
                throw new ProviderException("Simulated host entropy unavailability");
            }
            return 99L;
        });
        applied(target, new GameCommand.OpenNewGameSetup());
        applied(target, new GameCommand.SetImprovement(Improvement.EXTENDED_BUILDINGS, true));
        applied(target, new GameCommand.SetImprovement(Improvement.TRADE_ROUTES, true));
        applied(target, new GameCommand.AdvanceFromNewGameSetup());
        applied(target, new GameCommand.SelectHero(HeroId.HERO_TWO));
        applied(target, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        applied(target, new GameCommand.OpenCampaignDisk());
        applied(target, new GameCommand.RequestSave(2, "baseline"));
        applied(target, new GameCommand.OpenCampaignDisk());

        // Inject tampered Improvements with valid SHA-256 and assert rejection preserves live session.
        Path slot3 = directory.resolve("slot-03.json");
        for (var mutation : List.of(
                new Mutation(
                        "\"improvements\":[\"improvement.keyboard-input\",\"improvement.autosave\"]",
                        "\"improvements\":[\"improvement.unknown\"]"),
                new Mutation(
                        "\"improvements\":[\"improvement.keyboard-input\",\"improvement.autosave\"]",
                        "\"improvements\":[\"fix.unknown\"]"))) {
            Files.write(slot3, rechecksum(validBytes, mutation));
            var before = target.projection();
            var beforeDiag = target.campaignDiagnostics();
            var rejected = submit(target, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)));
            assertThat(rejected.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(rejected.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
            assertThat(rejected.projection()).isEqualTo(before);
            assertThat(target.campaignDiagnostics()).isEqualTo(beforeDiag);
        }

        // Host entropy failure during valid save load also leaves live session intact.
        throwEntropy.set(true);
        var beforeEntropy = target.projection();
        var beforeEntropyDiag = target.campaignDiagnostics();
        var entropyFailure = submit(target, new GameCommand.LoadSave(FIRST_SLOT));
        assertThat(entropyFailure.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(entropyFailure.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
        assertThat(entropyFailure.projection()).isEqualTo(beforeEntropy);
        assertThat(target.campaignDiagnostics()).isEqualTo(beforeEntropyDiag);
        throwEntropy.set(false);

        // Fresh pre-campaign session with differing setup toggles loads slot 1 with original frozen Improvements.
        var fresh = PlaySession.forSyntheticTesting(
                catalogue, seed, ImprovementSelections.allOff().with(Improvement.STATION_EXPANSION, true), 5L, storage);
        applied(fresh, new GameCommand.OpenNewGameSetup());
        applied(fresh, new GameCommand.SetImprovement(Improvement.EXTENDED_BUILDINGS, true));
        applied(fresh, new GameCommand.ReturnToEntryMenu());
        applied(fresh, new GameCommand.OpenEntryDisk());
        var loaded = appliedOutcome(fresh, new GameCommand.LoadSave(FIRST_SLOT));
        assertThat(loaded.projection().improvementSelections()).isEqualTo(frozen);
        assertThat(fresh.campaignDiagnostics().orElseThrow().gameplayDraws()).isZero();
        assertThat(Files.readAllBytes(slot1)).isEqualTo(validBytes);
    }

    @Test
    @DisplayName("A deferred request can be cancelled without writing and an explicit retry follows a failed capture")
    void cancelsAndRetriesDeferredSaveWithoutReplacingPriorBytes() throws IOException {
        var storage = new FailableStorage(directory);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forPositionedNoticeTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), ImprovementSelections.allOff(), 17L, storage);
        startCampaign(session);
        applied(session, new GameCommand.RequestSave(1, "before"));
        Path file = directory.resolve("slot-01.json");
        byte[] old = Files.readAllBytes(file);
        applied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        applied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        var blocking = (PendingNoticeView.IdeaReady)
                ((CampaignView.Active) session.projection().campaign()).pendingNotice();
        applied(session, new GameCommand.RequestSave(1, "cancelled"));
        var pending = session.projection();
        assertThat(submit(session, new GameCommand.RequestSave(2, "cancelled")).projection())
                .isEqualTo(pending);
        var duplicate = submit(session, new GameCommand.RequestSave(1, "duplicate"));
        assertThat(duplicate.reason()).isEqualTo(RejectionReason.SAVE_PENDING);
        assertThat(duplicate.projection()).isEqualTo(pending);
        assertThat(submit(session, new GameCommand.CancelSave("wrong")).projection())
                .isEqualTo(pending);
        var cancelled = appliedOutcome(session, new GameCommand.CancelSave("cancelled"));
        assertThat(cancelled.projection().saveRequestStatus())
                .isEqualTo(new SaveRequestStatus.Cancelled("cancelled", 1));
        assertThat(cancelled.projection().campaign()).isEqualTo(pending.campaign());
        assertThat(Files.readAllBytes(file)).isEqualTo(old);
        assertThat(submit(session, new GameCommand.RequestSave(1, "cancelled")).projection())
                .isEqualTo(cancelled.projection());

        applied(session, new GameCommand.RequestSave(1, "forced-failure"));
        storage.nextOutcome = FailableStorage.NextOutcome.FAIL_BEFORE_REPLACE;
        var settled = appliedOutcome(session, new GameCommand.AcknowledgeNotice(blocking.noticeId()));
        assertThat(settled.changedIdentities()).containsExactly("campaign", "save");
        assertThat(settled.projection().saveRequestStatus())
                .isInstanceOfSatisfying(
                        SaveRequestStatus.Failed.class,
                        failure -> assertThat(failure.attemptedRevision()).isEqualTo(settled.revision()));
        assertThat(Files.readAllBytes(file)).isEqualTo(old);
        assertThat(storage.attempts).isEqualTo(2);
        assertThat(submit(session, new GameCommand.RequestSave(1, "forced-failure"))
                        .projection())
                .isEqualTo(settled.projection());
        assertThat(storage.attempts).isEqualTo(2);
        assertThat(submit(session, new GameCommand.CancelSave("cancelled")).reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(submit(session, new GameCommand.CancelSave("forced-failure")).reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);

        var retried = appliedOutcome(session, new GameCommand.RequestSave(1, "explicit-retry"));
        var current = (SaveStorage.LoadResult.Loaded) storage.read(FIRST_SLOT, catalogue);
        assertThat(retried.projection().saveRequestStatus())
                .isInstanceOfSatisfying(SaveRequestStatus.Written.class, written -> {
                    assertThat(written.sha256()).isEqualTo(current.sha256());
                    assertThat(written.capturedDate())
                            .isEqualTo(current.snapshot().date());
                    assertThat(written.capturedRevision())
                            .isEqualTo(current.snapshot().capturedRevision());
                });
        assertThat(current.snapshot().elapsedHours()).isEqualTo(1);
        assertThat(storage.attempts).isEqualTo(3);

        // AlreadyWritten query and expired requestIds do not mutate state or reuse newer completion.
        var alreadyWritten = appliedOutcome(session, new GameCommand.CancelSave("explicit-retry"));
        assertThat(alreadyWritten.projection().saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.AlreadyWritten.class);
        long afterAlreadyRev = alreadyWritten.revision();
        var repeatedAlready = appliedOutcome(session, new GameCommand.CancelSave("explicit-retry"));
        assertThat(repeatedAlready.revision()).isEqualTo(afterAlreadyRev);
        assertThat(repeatedAlready.changedIdentities()).isEmpty();
        assertThat(submit(session, new GameCommand.CancelSave("cancelled")).reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(submit(session, new GameCommand.CancelSave("forced-failure")).reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);

        // Post-replacement sync warning keeps Disk return and records durabilityWarning; Unverified keeps Disk open
        // without silent retry.
        applied(session, new GameCommand.OpenCampaignDisk());
        storage.nextOutcome = FailableStorage.NextOutcome.DURABILITY_WARNING;
        var warned = appliedOutcome(session, new GameCommand.RequestSave(1, "sync-warning"));
        assertThat(warned.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(warned.projection().saveRequestStatus())
                .isInstanceOfSatisfying(SaveRequestStatus.Written.class, written -> {
                    assertThat(written.requestId()).isEqualTo("sync-warning");
                    assertThat(written.durabilityWarning()).contains("Durability warning");
                });
        byte[] warnedBytes = Files.readAllBytes(file);

        applied(session, new GameCommand.OpenCampaignDisk());
        storage.nextOutcome = FailableStorage.NextOutcome.UNVERIFIED;
        var unverified = submit(session, new GameCommand.RequestSave(1, "indeterminate"));
        assertThat(unverified.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(unverified.reason()).isEqualTo(RejectionReason.SAVE_FAILED);
        assertThat(unverified.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        assertThat(unverified.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Failed.class);
        assertThat(storage.attempts).isEqualTo(5);
        assertThat(Files.readAllBytes(file)).isEqualTo(warnedBytes);
    }

    @ParameterizedTest(name = "Notice-time media recovery via {0}")
    @EnumSource(NoticeRecoveryMode.class)
    @DisplayName(
            "Media loss during a blocking notice recovers without losing or duplicating notice effects or deferred saves")
    void recoversNoticeTimeMediaInterruptionWithoutDuplicatingEffects(NoticeRecoveryMode mode) throws IOException {
        Path mediaPrimary = directory.resolve("media-primary");
        Path mediaAlternate = directory.resolve("media-alternate");
        byte[] pictureBytes = {1, 2, 3};
        byte[] initBytes = new byte[14_002];
        for (Path root : List.of(mediaPrimary, mediaAlternate)) {
            Files.createDirectories(root.resolve("SAVE"));
            Files.write(root.resolve("entry.pic"), pictureBytes);
            Files.write(root.resolve("SAVE/INIT"), initBytes);
        }
        var recipe = new MediaRecipe(
                "test-entry",
                1,
                "test",
                4096,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "scene.entry-menu",
                                "entry.pic",
                                pictureBytes.length,
                                MediaAdmission.sha256Hex(pictureBytes)),
                        new MediaRecipe.RequiredMember(
                                "data.initial-facilities",
                                "SAVE/INIT",
                                initBytes.length,
                                MediaAdmission.sha256Hex(initBytes))));
        Path saveDir = directory.resolve("notice-slots");
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var storage = new FileSaveStorage(saveDir);
        var session = PlaySession.forPositionedNoticeTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ApplicationPreferences.defaults().withMediaDirectory(mediaPrimary),
                recipe,
                storage);
        startCampaign(session);
        applied(session, new GameCommand.RequestSave(1, "prior"));
        Path slot1 = saveDir.resolve("slot-01.json");
        byte[] priorBytes = Files.readAllBytes(slot1);

        applied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        applied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        var duringNotice = (CampaignView.Active) session.projection().campaign();
        assertThat(duringNotice.pendingNotice()).isInstanceOf(PendingNoticeView.IdeaReady.class);
        var notice = (PendingNoticeView.IdeaReady) duringNotice.pendingNotice();
        assertThat(duringNotice.opportunityCounter()).isEqualTo(101);

        applied(session, new GameCommand.RequestSave(2, "after-notice"));
        var preInterruption = session.projection();
        var preDiagnostics = session.campaignDiagnostics();

        // Simulate missing required presentation file detected while rendering during the blocking notice.
        Path missingMember = mediaPrimary.resolve("entry.pic");
        Files.delete(missingMember);
        var binding = session.admittedMediaSet().orElseThrow();
        var member = binding.findMember("entry.pic").orElseThrow();
        assertThat(MediaAdmission.readVerifiedBytes(binding, member)).hasSize((int) member.sizeBytes());
        // A decoder failure remains recoverable independently of source availability.
        var verificationFailure = new MediaRejection(
                MediaRejectionReason.MEMBER_FORMAT_INVALID,
                member.role(),
                member.canonicalRelativePath(),
                binding.recipeId(),
                binding.recipeRevision(),
                "Invalid decoded member");
        session.reportMediaFailure(binding, verificationFailure);

        var duringRecovery = session.projection();
        assertThat(duringRecovery.activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
        assertThat(duringRecovery.campaign()).isEqualTo(preInterruption.campaign());
        assertThat(duringRecovery.saveRequestStatus()).isEqualTo(preInterruption.saveRequestStatus());

        Path invalidDir = Files.createDirectories(directory.resolve("invalid-media"));
        for (GameCommand blocked : List.of(
                new GameCommand.AcknowledgeNotice(notice.noticeId()),
                new GameCommand.AdvanceOpportunity(Phase.WAITING),
                new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED),
                new GameCommand.RequestSave(2, "during-recovery"),
                new GameCommand.CancelSave("after-notice"),
                new GameCommand.LoadSave(FIRST_SLOT),
                new GameCommand.RetryMedia(),
                new GameCommand.SelectMediaDirectory(invalidDir))) {
            var rejected = submit(session, blocked);
            assertThat(rejected.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(rejected.projection().sessionId()).isEqualTo(preInterruption.sessionId());
            assertThat(rejected.projection().campaign()).isEqualTo(preInterruption.campaign());
            assertThat(rejected.projection().saveRequestStatus()).isEqualTo(preInterruption.saveRequestStatus());
            assertThat(session.campaignDiagnostics()).isEqualTo(preDiagnostics);
        }
        assertThat(Files.readAllBytes(slot1)).isEqualTo(priorBytes);
        assertThat(saveDir.resolve("slot-02.json")).doesNotExist();

        switch (mode) {
            case RETRY -> {
                Files.write(missingMember, pictureBytes);
                applied(session, new GameCommand.RetryMedia());
            }
            case RESELECT -> applied(session, new GameCommand.SelectMediaDirectory(mediaAlternate));
        }

        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(session.projection().sessionId()).isEqualTo(preInterruption.sessionId());
        assertThat(session.projection().campaign()).isEqualTo(preInterruption.campaign());
        assertThat(session.projection().saveRequestStatus()).isEqualTo(preInterruption.saveRequestStatus());
        assertThat(session.campaignDiagnostics()).isEqualTo(preDiagnostics);

        var acked = appliedOutcome(session, new GameCommand.AcknowledgeNotice(notice.noticeId()));
        var settled = (CampaignView.Active) acked.projection().campaign();
        assertThat(settled.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(settled.elapsedHours()).isEqualTo(1);
        assertThat(settled.opportunityCounter()).isZero();
        var postAckDiag = session.campaignDiagnostics().orElseThrow();
        assertThat(postAckDiag.sampledDeadline())
                .isEqualTo(preDiagnostics.orElseThrow().sampledDeadline());
        assertThat(postAckDiag.gameplayDraws())
                .isGreaterThan(preDiagnostics.orElseThrow().gameplayDraws());
        assertThat(settled.resources().credits())
                .isGreaterThan(duringNotice.resources().credits());
        assertThat(acked.changedIdentities()).containsExactly("campaign", "save");
        assertThat(acked.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(Files.readAllBytes(slot1)).isEqualTo(priorBytes);

        // Duplicate ACK cannot replay or advance.
        assertThat(submit(session, new GameCommand.AcknowledgeNotice(notice.noticeId()))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        applied(session, new GameCommand.OpenCampaignDisk());
        applied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(session.sessionId()).isNotEqualTo(preInterruption.sessionId());
        var reloaded = (CampaignView.Active) session.projection().campaign();
        assertThat(reloaded.elapsedHours()).isEqualTo(1);
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isZero();
    }

    private enum NoticeRecoveryMode {
        RETRY,
        RESELECT
    }

    @ParameterizedTest(name = "{0} terminates the waiting save without a write")
    @EnumSource(PendingEnd.class)
    @DisplayName("Failed load preserves a waiting request, while accepted exit, fault or load ends it")
    void pendingSaveSurvivesFailedLoadButCannotOutliveItsSession(PendingEnd end) throws IOException {
        var storage = new FailableStorage(directory);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forPositionedNoticeTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), ImprovementSelections.allOff(), 17L, storage);
        startCampaign(session);
        applied(session, new GameCommand.RequestSave(1, "before"));
        Path slot = directory.resolve("slot-01.json");
        Files.write(
                slot,
                rechecksum(
                        Files.readAllBytes(slot),
                        new Mutation("\"opportunityCounter\":0", "\"opportunityCounter\":101")));
        byte[] bytes = Files.readAllBytes(slot);
        applied(session, new GameCommand.OpenCampaignDisk());
        applied(session, new GameCommand.LoadSave(FIRST_SLOT));
        applied(session, new GameCommand.OpenCampaignDisk());
        applied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        applied(session, new GameCommand.RequestSave(1, "waiting"));
        var pending = session.projection();
        var rng = session.campaignDiagnostics();
        var failed = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(12)));
        assertThat(failed.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
        assertThat(failed.projection()).isEqualTo(pending);
        assertThat(session.campaignDiagnostics()).isEqualTo(rng);
        var invalidSlot = directory.resolve("slot-03.json");
        Files.write(
                invalidSlot,
                rechecksum(bytes, new Mutation("\"improvements\":[]", "\"improvements\":[\"improvement.unknown\"]")));
        var tamperedLoad = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)));
        assertThat(tamperedLoad.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
        assertThat(tamperedLoad.projection()).isEqualTo(pending);
        assertThat(session.campaignDiagnostics()).isEqualTo(rng);

        switch (end) {
            case EXIT -> {
                var exited = submit(session, new GameCommand.RequestExit());
                assertThat(exited.status()).isEqualTo(CommandStatus.TERMINAL);
                assertThat(exited.projection().saveRequestStatus())
                        .isEqualTo(new SaveRequestStatus.Cancelled("waiting", 1));
            }
            case LOAD -> {
                applied(session, new GameCommand.LoadSave(FIRST_SLOT));
                assertThat(session.sessionId()).isNotEqualTo(pending.sessionId());
                assertThat(session.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.None.class);
                var staleCancel = session.gateway()
                        .submit(CommandEnvelope.of(
                                pending.sessionId(), CommandSource.HEADLESS, new GameCommand.CancelSave("waiting")));
                assertThat(staleCancel.reason()).isEqualTo(RejectionReason.WRONG_SESSION);
                var staleSave = session.gateway()
                        .submit(CommandEnvelope.of(
                                pending.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.RequestSave(2, "stale-req")));
                assertThat(staleSave.reason()).isEqualTo(RejectionReason.WRONG_SESSION);
                assertThat(directory.resolve("slot-02.json")).doesNotExist();
                assertThat(submit(session, new GameCommand.CancelSave("waiting"))
                                .reason())
                        .isEqualTo(RejectionReason.INVALID_TARGET);
            }
            case FAULT -> {
                session.latchSessionFault("Test execution fault during notice");
                assertThat(session.projection().saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.SessionFaulted.class);
                assertThat(submit(session, new GameCommand.RequestSave(1, "new"))
                                .status())
                        .isEqualTo(CommandStatus.SESSION_FAULTED);
                applied(session, new GameCommand.LoadSave(FIRST_SLOT));
                assertThat(session.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.None.class);
            }
        }
        assertThat(storage.attempts).isEqualTo(1);
        assertThat(Files.readAllBytes(slot)).isEqualTo(bytes);
    }

    private enum PendingEnd {
        EXIT,
        LOAD,
        FAULT
    }

    private static final class FailableStorage implements SaveStorage {
        enum NextOutcome {
            NORMAL,
            FAIL_BEFORE_REPLACE,
            UNVERIFIED,
            DURABILITY_WARNING
        }

        private final FileSaveStorage delegate;
        private int attempts;
        private NextOutcome nextOutcome = NextOutcome.NORMAL;

        private FailableStorage(Path directory) {
            delegate = new FileSaveStorage(directory);
        }

        @Override
        public WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
            attempts++;
            NextOutcome mode = nextOutcome;
            nextOutcome = NextOutcome.NORMAL;
            return switch (mode) {
                case FAIL_BEFORE_REPLACE -> new WriteResult.Failed("Injected failure before replacement");
                case UNVERIFIED -> new WriteResult.Unverified("Injected indeterminate replacement");
                case DURABILITY_WARNING ->
                    switch (delegate.write(slot, kind, snapshot)) {
                        case WriteResult.Written(String sha256, String _) ->
                            new WriteResult.Written(sha256, "Durability warning: IOException");
                        case WriteResult.Failed failed -> failed;
                        case WriteResult.Unverified unverified -> unverified;
                    };
                case NORMAL -> delegate.write(slot, kind, snapshot);
            };
        }

        @Override
        public LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue) {
            return delegate.read(slot, catalogue);
        }
    }

    private static CommandOutcome appliedOutcome(PlaySession session, GameCommand command) {
        var result = submit(session, command);
        assertThat(result.status()).as(result.detail()).isEqualTo(CommandStatus.APPLIED);
        return result;
    }

    @Test
    @DisplayName("Checksummed invalid native continuations leave the live session and valid slot intact")
    void refusesIncompatibleContinuationsBeforeInstallation() throws IOException {
        var storage = new FileSaveStorage(directory);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), ImprovementSelections.allOff(), 5L, storage);
        startCampaign(session);
        applied(session, new GameCommand.RequestSave(1, "good"));
        applied(session, new GameCommand.OpenCampaignDisk());
        var live = session.projection();
        var rngAndOwners = session.campaignDiagnostics();
        Path valid = directory.resolve("slot-01.json");
        byte[] original = Files.readAllBytes(valid);
        var invalid = new SaveSlot.ManualSlot(2);
        Path invalidFile = directory.resolve("slot-02.json");
        for (var mutation : List.of(
                new Mutation("\"clock\":\"running\"", "\"clock\":\"disk\""),
                new Mutation("\"clock\":\"running\"", "\"clock\":\"space-battle\""),
                new Mutation("\"continuation\":\"awaiting-input\"", "\"continuation\":\"hour-ready\""),
                new Mutation("\"saveKind\":\"manual\"", "\"saveKind\":\"quick-save\""),
                new Mutation("\"nuclear-generator\":-1", "\"nuclear-generator\":null"),
                new Mutation("\"satellite-carrier\":-1", "\"satellite-carrier\":0"))) {
            byte[] candidate = rechecksum(original, mutation);
            NativeSaveEnvelope.read(candidate, JsonBudget.NATIVE_SAVE);
            Files.write(invalidFile, candidate);

            var rejected = submit(session, new GameCommand.LoadSave(invalid));
            assertThat(rejected.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(rejected.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
            assertThat(rejected.projection()).isEqualTo(live);
            assertThat(session.campaignDiagnostics()).isEqualTo(rngAndOwners);
            assertThat(Files.readAllBytes(valid)).isEqualTo(original);
            assertThat(Files.readAllBytes(invalidFile)).isEqualTo(candidate);
        }
        byte[] ownedRemote = rechecksum(
                original,
                new Mutation(
                        "\"ownership\":[",
                        "\"ownership\":[{\"body\":\"amnesty.p2\",\"owner\":{\"kind\":\"player\"},\"principal\":false},"));
        String jaans = "\"id\":\"1\",\"location\":\"amnesty.p7\",\"mission\":\"assault\",\"nextMission\":\"none\"";
        String pending = "\"id\":\"1\",\"location\":\"amnesty.p2\",\"mission\":\"stationed\",\"nextMission\":\"";
        for (String mission : List.of("assault", "high-assault")) {
            assertInvalidLoadPreservesProjection(
                    session, rechecksum(ownedRemote, new Mutation(jaans, pending + mission + "\"")));
            assertThat(session.campaignDiagnostics()).isEqualTo(rngAndOwners);
        }
        Files.write(invalidFile, rechecksum(ownedRemote, new Mutation(jaans, pending + "stationed\"")));
        assertThat(storage.read(invalid, catalogue)).isInstanceOf(SaveStorage.LoadResult.Loaded.class);

        byte[] dueButUnadmitted =
                rechecksum(original, new Mutation("\"opportunityCounter\":0", "\"opportunityCounter\":101"));
        Files.write(invalidFile, dueButUnadmitted);
        applied(session, new GameCommand.LoadSave(invalid));
        var due = (CampaignView.Active) session.projection().campaign();
        assertThat(due.owedHourPending()).isFalse();
        assertThat(due.opportunityCounter()).isEqualTo(101);
        assertThat(due.date()).isEqualTo(((CampaignView.Active) live.campaign()).date());
        applied(session, new GameCommand.OpenCampaignDisk());
        applied(session, new GameCommand.LoadSave(FIRST_SLOT));
        assertThat(session.sessionId()).isNotEqualTo(live.sessionId());
        assertThat(Files.readAllBytes(valid)).isEqualTo(original);
    }

    private void assertInvalidLoadPreservesProjection(PlaySession session, byte[] bytes) throws IOException {
        NativeSaveEnvelope.read(bytes, JsonBudget.NATIVE_SAVE);
        Files.write(directory.resolve("slot-02.json"), bytes);
        var prior = session.projection();
        var result = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        assertThat(result.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
        assertThat(result.projection()).isEqualTo(prior);
    }

    private static byte[] rechecksum(byte[] original, Mutation mutation) {
        String json = new String(original, StandardCharsets.UTF_8);
        assertThat(json).contains(mutation.from());
        String changed = json.replace(mutation.from(), mutation.to());
        var envelope = StrictJson.parseObject(changed, JsonBudget.NATIVE_SAVE, NullPolicy.ALLOW_FIELD_NULLS);
        return changed.replace(envelope.requireString("sha256"), envelope.canonicalSha256Excluding("sha256"))
                .getBytes(StandardCharsets.UTF_8);
    }

    private record Mutation(String from, String to) {}

    private static void startCampaign(PlaySession session) {
        applied(session, new GameCommand.OpenNewGameSetup());
        applied(session, new GameCommand.AdvanceFromNewGameSetup());
        applied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
    }

    private static void applied(PlaySession session, GameCommand command) {
        var outcome = submit(session, command);
        assertThat(outcome.status()).as(outcome.detail()).isEqualTo(CommandStatus.APPLIED);
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }
}
