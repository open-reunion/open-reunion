package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.initialisation.CampaignInitialiser;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class SessionCommandHandlerTest {
    private static final DefinitionCatalogue CATALOGUE = CoreTestCatalogues.standard();
    private static final NewGameSeed SEED = CoreTestCatalogues.standardSeed(CATALOGUE);

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "SessionWorkflowState initialisation handles unset, missing remembered, valid remembered, and synthetic media")
    void initialisesSessionWorkflowStateAcrossStartupModes() throws IOException {
        byte[] picBytes = "PIC_DATA".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT_DATA".getBytes(StandardCharsets.UTF_8);
        MediaRecipe recipe = customRecipe(picBytes, initBytes);
        var lock = new SessionLock();

        var unset = SessionWorkflowState.initialise(lock, recipe, ApplicationPreferences.defaults(), false, SEED);
        lock.runLocked(() -> {
            assertThat(unset.activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            assertThat(unset.admittedMedia()).isEmpty();
            assertThat(unset.lastRejection()).isEmpty();
            assertThat(unset.hasAdmittedMedia()).isFalse();
            assertThat(SessionCommandHandler.handle(unset, new GameCommand.OpenEntryDisk()))
                    .isInstanceOfSatisfying(
                            CommandDispatchResult.Rejected.class,
                            rejected -> assertThat(rejected.reason()).isEqualTo(RejectionReason.MEDIA_NOT_ADMITTED));
            assertThat(SessionCommandHandler.handle(unset, new GameCommand.OpenMediaSelection()))
                    .isInstanceOfSatisfying(
                            CommandDispatchResult.Rejected.class,
                            rejected -> assertThat(rejected.reason()).isEqualTo(RejectionReason.WRONG_PHASE));
        });

        var missingPrefs = ApplicationPreferences.defaults().withMediaDirectory(tempDir.resolve("missing"));
        var missing = SessionWorkflowState.initialise(lock, recipe, missingPrefs, false, SEED);
        lock.runLocked(() -> {
            assertThat(missing.activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            assertThat(missing.admittedMedia()).isEmpty();
            assertThat(missing.lastRejection()).isPresent();
            assertThat(missing.lastRejection().orElseThrow().reason())
                    .isEqualTo(MediaRejectionReason.MISSING_DIRECTORY);
        });

        Path validRoot = createValidMedia(picBytes, initBytes);
        var validPrefs = ApplicationPreferences.defaults().withMediaDirectory(validRoot);
        var valid = SessionWorkflowState.initialise(lock, recipe, validPrefs, false, SEED);
        lock.runLocked(() -> {
            assertThat(valid.activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(valid.admittedMedia()).isPresent();
            assertThat(valid.lastRejection()).isEmpty();
            assertThat(valid.hasAdmittedMedia()).isTrue();
        });

        var synthetic = SessionWorkflowState.initialise(lock, recipe, ApplicationPreferences.defaults(), true, SEED);
        lock.runLocked(() -> {
            assertThat(synthetic.activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(synthetic.admittedMedia()).isEmpty();
            assertThat(synthetic.hasAdmittedMedia()).isTrue();
        });
    }

    @Test
    @DisplayName("RequestExit returns Terminal only from bootstrap, entry menu, and entry Disk")
    void enforcesLegalRequestExitScreens() {
        var recipe = customRecipe("PIC".getBytes(StandardCharsets.UTF_8), "INIT".getBytes(StandardCharsets.UTF_8));
        var lock = new SessionLock();

        for (var legalScreen :
                List.of(NavigationScreen.MEDIA_BOOTSTRAP, NavigationScreen.ENTRY_MENU, NavigationScreen.ENTRY_DISK)) {
            var state = SessionWorkflowState.initialise(lock, recipe, ApplicationPreferences.defaults(), true, SEED);
            lock.runLocked(() -> {
                state.activeScreen(legalScreen);
                CommandDispatchResult result = SessionCommandHandler.handle(state, new GameCommand.RequestExit());
                assertThat(result).isInstanceOf(CommandDispatchResult.Terminal.class);
                assertThat(state.activeScreen()).isEqualTo(NavigationScreen.EXITED);
            });
        }

        for (var blockedScreen : List.of(NavigationScreen.NEW_GAME_SETUP, NavigationScreen.HERO_SELECTION)) {
            var state = SessionWorkflowState.initialise(lock, recipe, ApplicationPreferences.defaults(), true, SEED);
            lock.runLocked(() -> {
                state.activeScreen(blockedScreen);
                CommandDispatchResult result = SessionCommandHandler.handle(state, new GameCommand.RequestExit());
                assertThat(result)
                        .isInstanceOfSatisfying(
                                CommandDispatchResult.Rejected.class,
                                rejected -> assertThat(rejected.reason()).isEqualTo(RejectionReason.WRONG_PHASE));
                assertThat(state.activeScreen()).isEqualTo(blockedScreen);
            });
        }
    }

    @Test
    @DisplayName("LoadSave validates manual slot range 1..12 and recordMediaFailure preserves Improvement setup")
    void validatesDiskSlotBoundsAndPreservesSetupOnMediaFailure() {
        var recipe = customRecipe("PIC".getBytes(StandardCharsets.UTF_8), "INIT".getBytes(StandardCharsets.UTF_8));
        var lock = new SessionLock();
        var state = SessionWorkflowState.initialise(lock, recipe, ApplicationPreferences.defaults(), true, SEED);

        lock.runLocked(() -> {
            SessionCommandHandler.handle(state, new GameCommand.OpenNewGameSetup());
            SessionCommandHandler.handle(state, new GameCommand.SetImprovement(Improvement.STATION_EXPANSION, true));
            assertThat(SessionCommandHandler.handle(state, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1))))
                    .isInstanceOfSatisfying(
                            CommandDispatchResult.Rejected.class,
                            rejected -> assertThat(rejected.reason()).isEqualTo(RejectionReason.WRONG_PHASE));

            SessionCommandHandler.handle(state, new GameCommand.ReturnToEntryMenu());
            SessionCommandHandler.handle(state, new GameCommand.OpenEntryDisk());

            for (int badSlot : List.of(-1, 0, 13, 99)) {
                assertThatThrownBy(() -> new SaveSlot.ManualSlot(badSlot))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("1..12");
            }
            for (int validSlot : List.of(1, 12)) {
                assertThat(SessionCommandHandler.handle(
                                state,
                                DefinitionCatalogue.builder()
                                        .semanticFingerprint("0".repeat(64))
                                        .build(),
                                0L,
                                new GameCommand.LoadSave(new SaveSlot.ManualSlot(validSlot))))
                        .isInstanceOfSatisfying(
                                CommandDispatchResult.Rejected.class,
                                rejected -> assertThat(rejected.reason()).isEqualTo(RejectionReason.LOAD_FAILED));
            }

            state.recordMediaFailure(new MediaRejection(
                    MediaRejectionReason.MEMBER_DIGEST_MISMATCH,
                    "scene.entry-menu",
                    "GRAFIKA/OPTIONS.PIC",
                    recipe.recipeId(),
                    recipe.recipeRevision(),
                    "Checksum mismatch"));
            assertThat(state.activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            assertThat(state.admittedMedia()).isEmpty();
            assertThat(state.lastRejection()).isPresent();
            assertThat(state.improvementSelections().isEnabled(Improvement.STATION_EXPANSION))
                    .isTrue();
        });
    }

    @Test
    @DisplayName(
            "Mutable SessionWorkflowState access and command handling fail fast when owning SessionLock is not held")
    void failsFastWithoutOwningSessionLockAndLeavesStateUntouched() throws IOException {
        byte[] picBytes = "PIC_DATA".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT_DATA".getBytes(StandardCharsets.UTF_8);
        MediaRecipe recipe = customRecipe(picBytes, initBytes);
        Path validRoot = createValidMedia(picBytes, initBytes);
        ApplicationPreferences validPrefs = ApplicationPreferences.defaults().withMediaDirectory(validRoot);
        var lock = new SessionLock();
        var state = SessionWorkflowState.initialise(lock, recipe, validPrefs, false, SEED);
        AdmittedMediaSet admitted =
                lock.supplyLocked(() -> state.admittedMedia().orElseThrow());
        var rejection = new MediaRejection(
                MediaRejectionReason.MEMBER_DIGEST_MISMATCH,
                "scene.entry-menu",
                "GRAFIKA/OPTIONS.PIC",
                recipe.recipeId(),
                recipe.recipeRevision(),
                "Checksum mismatch");
        ImprovementSelections updatedImprovements =
                validPrefs.defaultImprovements().with(Improvement.STATION_EXPANSION, false);

        assertThat(state.mediaRecipe()).isEqualTo(recipe);
        assertThat(state.syntheticTestAdmission()).isFalse();

        assertThatThrownBy(() -> SessionCommandHandler.handle(state, new GameCommand.OpenNewGameSetup()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(state::activeScreen).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(state::admittedMedia).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(state::lastRejection).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(state::improvementSelections).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(state::hasAdmittedMedia).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> state.recordMediaFailure(rejection)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> state.activeScreen(NavigationScreen.EXITED)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> state.admitMedia(admitted)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> state.rejectMedia(rejection)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(state::clearLastRejection).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> state.improvementSelections(updatedImprovements))
                .isInstanceOf(IllegalStateException.class);

        lock.runLocked(() -> {
            assertThat(state.activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(state.admittedMedia()).contains(admitted);
            assertThat(state.lastRejection()).isEmpty();
            assertThat(state.improvementSelections()).isEqualTo(validPrefs.defaultImprovements());
            state.rejectMedia(rejection);
        });

        assertThatThrownBy(state::clearLastRejection).isInstanceOf(IllegalStateException.class);
        lock.runLocked(() -> assertThat(state.lastRejection()).contains(rejection));
    }

    @Test
    @DisplayName("Holding a different SessionLock still fails fast with IllegalStateException")
    void rejectsForeignSessionLock() {
        var recipe = customRecipe("PIC".getBytes(StandardCharsets.UTF_8), "INIT".getBytes(StandardCharsets.UTF_8));
        var owningLock = new SessionLock();
        var foreignLock = new SessionLock();
        var state = SessionWorkflowState.initialise(owningLock, recipe, ApplicationPreferences.defaults(), true, SEED);
        var rejection = new MediaRejection(
                MediaRejectionReason.MEMBER_UNREADABLE,
                "scene.entry-menu",
                "GRAFIKA/OPTIONS.PIC",
                recipe.recipeId(),
                recipe.recipeRevision(),
                "Unreadable");

        foreignLock.runLocked(() -> {
            assertThatThrownBy(() -> SessionCommandHandler.handle(state, new GameCommand.OpenNewGameSetup()))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> state.recordMediaFailure(rejection)).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(state::activeScreen).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(state::admittedMedia).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(state::lastRejection).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(state::improvementSelections).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(state::hasAdmittedMedia).isInstanceOf(IllegalStateException.class);
        });
    }

    @Test
    @DisplayName("SessionLock tracks monitor ownership accurately across nested reentrant acquisitions")
    void tracksMonitorOwnershipAcrossNestedAcquisitions() {
        var lock = new SessionLock();

        assertThat(lock.isHeldByCurrentThread()).isFalse();
        assertThatThrownBy(lock::requireHeld).isInstanceOf(IllegalStateException.class);

        String outcome = lock.supplyLocked(() -> {
            assertThat(lock.isHeldByCurrentThread()).isTrue();
            assertThatCode(lock::requireHeld).doesNotThrowAnyException();
            lock.runLocked(() -> {
                assertThat(lock.isHeldByCurrentThread()).isTrue();
                assertThatCode(lock::requireHeld).doesNotThrowAnyException();
            });
            assertThat(lock.isHeldByCurrentThread()).isTrue();
            return "completed";
        });

        assertThat(outcome).isEqualTo("completed");
        assertThat(lock.isHeldByCurrentThread()).isFalse();
        assertThatThrownBy(lock::requireHeld).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Deferred manual save waits across chained blocking notices and writes once at final settlement")
    void deferredSaveWaitsAcrossChainedNoticesUntilFinalSettlement() {
        var recipe = customRecipe("PIC".getBytes(StandardCharsets.UTF_8), "INIT".getBytes(StandardCharsets.UTF_8));
        var lock = new SessionLock();
        var state = SessionWorkflowState.initialise(lock, recipe, ApplicationPreferences.defaults(), true, SEED);
        var catalogue = CATALOGUE;
        var satelliteCarrier = new InventionId("satellite-carrier");
        var minerStation = new InventionId("miner-station");
        var random = new ReunionLcg32(19L);
        var invs = SEED.inventions().stream()
                .map(entry -> {
                    if (entry.id().equals(satelliteCarrier) || entry.id().equals(minerStation)) {
                        return new InventionEntry(entry.id(), ResearchKnowledge.UNKNOWN, 1);
                    }
                    return entry;
                })
                .toList();
        var seed = SEED.toBuilder().inventions(invs).build();
        InitialisedCampaign initialised = CampaignInitialiser.initialiseSeed(
                catalogue,
                seed,
                SessionSetupCommandHandler.syntheticServiceBaseline(catalogue),
                HeroId.HERO_ONE,
                ImprovementSelections.allOff(),
                random);
        var writes = new HashMap<SaveSlot, CampaignSnapshot>();
        var saveCounts = new HashMap<SaveSlot, Integer>();
        SaveStorage storage = new SaveStorage() {
            @Override
            public WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
                writes.put(slot, snapshot);
                saveCounts.merge(slot, 1, Integer::sum);
                return new WriteResult.Written("a".repeat(64), "");
            }

            @Override
            public LoadResult read(SaveSlot slot, DefinitionCatalogue cat) {
                return new LoadResult.Failed("unused");
            }
        };

        lock.runLocked(() -> {
            var campaign = new CampaignState(lock, initialised, catalogue);
            campaign.enableWorkingDeveloperForTesting();
            state.installCampaign(campaign);
            state.activeScreen(NavigationScreen.COMMAND_ROOM);

            assertThat(SessionCommandHandler.handle(
                            state,
                            catalogue,
                            () -> random,
                            () -> 0L,
                            1L,
                            false,
                            storage,
                            new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED)))
                    .isInstanceOf(CommandDispatchResult.Applied.class);
            assertThat(SessionCommandHandler.handle(
                            state,
                            catalogue,
                            () -> random,
                            () -> 0L,
                            2L,
                            false,
                            storage,
                            new GameCommand.AdvanceOpportunity(Phase.WAITING)))
                    .isInstanceOf(CommandDispatchResult.Applied.class);

            var firstNotice =
                    (PendingNoticeView.IdeaReady) ((CampaignView.Active) state.publicCampaignView()).pendingNotice();
            assertThat(firstNotice.inventionId()).isEqualTo("miner-station");

            assertThat(SessionCommandHandler.handle(
                            state,
                            catalogue,
                            () -> random,
                            () -> 0L,
                            3L,
                            false,
                            storage,
                            new GameCommand.RequestSave(2, "after-chain")))
                    .isInstanceOf(CommandDispatchResult.Applied.class);
            assertThat(state.saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
            assertThat(saveCounts).isEmpty();

            assertThat(SessionCommandHandler.handle(
                            state,
                            catalogue,
                            () -> random,
                            () -> 0L,
                            4L,
                            false,
                            storage,
                            new GameCommand.AcknowledgeNotice(firstNotice.noticeId())))
                    .isInstanceOf(CommandDispatchResult.Applied.class);

            var secondNotice =
                    (PendingNoticeView.IdeaReady) ((CampaignView.Active) state.publicCampaignView()).pendingNotice();
            assertThat(secondNotice.inventionId()).isEqualTo("satellite-carrier");
            assertThat(state.saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
            assertThat(saveCounts).isEmpty();

            assertThat(SessionCommandHandler.handle(
                            state,
                            catalogue,
                            () -> random,
                            () -> 0L,
                            5L,
                            false,
                            storage,
                            new GameCommand.AcknowledgeNotice(secondNotice.noticeId())))
                    .isInstanceOf(CommandDispatchResult.Applied.class);

            assertThat(state.hasPendingNotice()).isFalse();
            assertThat(state.saveRequestStatus()).isInstanceOfSatisfying(SaveRequestStatus.Written.class, written -> {
                assertThat(written.requestId()).isEqualTo("after-chain");
                assertThat(written.capturedRevision()).isEqualTo(6L);
            });
            var slot = new SaveSlot.ManualSlot(2);
            assertThat(saveCounts.get(slot)).isEqualTo(1);
            assertThat(writes.get(slot).opportunityCounter()).isZero();
            assertThat(writes.get(slot).noticeAllocatorLastSequence()).isEqualTo(2L);
        });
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
}
