package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NativeSaveCodec;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.InMemorySaveStorage;

@Execution(ExecutionMode.CONCURRENT)
class ApolloSurveyPolicyTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final int STEP_BUDGET = 2_500;

    @Test
    @DisplayName(
            "ApolloSurveyPolicy completes useful Apollo survey deterministically on synthetic baseline despite differing privileged seeds")
    void syntheticSurveyIgnoresPrivilegedDeadlinesAndReachesMiningReadiness() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var sessionA = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 111L, SaveStorage.unavailable());
        var sessionB = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 999L, SaveStorage.unavailable());

        var resultA = ApolloSurveyPolicy.runToUsefulApolloSurvey(sessionA, STEP_BUDGET);
        var resultB = ApolloSurveyPolicy.runToUsefulApolloSurvey(sessionB, STEP_BUDGET);

        assertThat(resultA.goalReached()).as(resultA.summary()).isTrue();
        assertThat(resultB.goalReached()).as(resultB.summary()).isTrue();
        assertThat(resultA.stepsUsed()).isPositive().isLessThan(STEP_BUDGET);
        assertThat(sessionA.campaignDiagnostics().orElseThrow().sampledDeadline())
                .isNotEqualTo(sessionB.campaignDiagnostics().orElseThrow().sampledDeadline());

        var activeA = (CampaignView.Active) resultA.finalProjection().campaign();
        var activeB = (CampaignView.Active) resultB.finalProjection().campaign();
        assertApolloSurveySettled(activeA);
        assertApolloSurveySettled(activeB);

        // Paired fresh sessions with distinct privileged seeds receive identical decisions for equal public states
        // throughout opening, Thomas hire, and toggling satellite research.
        var detA = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 111L, SaveStorage.unavailable());
        var detB = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 999L, SaveStorage.unavailable());
        var histA = new ArrayList<String>();
        var histB = new ArrayList<String>();
        boolean startedSatelliteResearch = false;
        for (int step = 0; step < 30 && !startedSatelliteResearch; step++) {
            SessionProjection projA = detA.gateway().readProjection();
            SessionProjection projB = detB.gateway().readProjection();
            var obsA = ApolloSurveyPolicy.PublicObservation.fromProjection(projA, histA);
            var obsB = ApolloSurveyPolicy.PublicObservation.fromProjection(projB, histB);
            assertThat(obsA).isEqualTo(obsB);
            assertThat(histA).isEqualTo(histB);
            GameCommand cmdA = ApolloSurveyPolicy.decideNext(obsA, histA);
            GameCommand cmdB = ApolloSurveyPolicy.decideNext(obsB, histB);
            assertThat(cmdA).isEqualTo(cmdB);

            var outA = detA.gateway()
                    .submit(CommandEnvelope.atRevision(
                            projA.sessionId(), projA.revision(), CommandSource.HEADLESS, cmdA));
            var outB = detB.gateway()
                    .submit(CommandEnvelope.atRevision(
                            projB.sessionId(), projB.revision(), CommandSource.HEADLESS, cmdB));
            assertThat(outA.status()).isEqualTo(CommandStatus.APPLIED);
            assertThat(outB.status()).isEqualTo(CommandStatus.APPLIED);
            histA.add(cmdA.getClass().getSimpleName());
            histB.add(cmdB.getClass().getSimpleName());
            if (cmdA instanceof GameCommand.ToggleResearch tr && "satellite".equals(tr.inventionId())) {
                startedSatelliteResearch = true;
            }
        }
        assertThat(startedSatelliteResearch).isTrue();
        assertThat(histA).isEqualTo(histB);
        assertThat(detA.campaignDiagnostics().orElseThrow().sampledDeadline())
                .isNotEqualTo(detB.campaignDiagnostics().orElseThrow().sampledDeadline());
    }

    @Test
    @DisplayName(
            "ApolloSurveyPolicy completes useful Apollo survey on admitted SAVE/INIT media without placing facilities")
    void originalMediaCompletesSurveyNaturallyWithoutFacilityWorkaround() {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                prefs,
                MediaManifestLoader.loadDefault(),
                SaveStorage.unavailable());

        var result = ApolloSurveyPolicy.runToUsefulApolloSurvey(session, STEP_BUDGET);

        assertThat(result.goalReached()).as(result.summary()).isTrue();
        assertThat(result.publicHistory()).doesNotContain("PlaceFacility");
        var active = (CampaignView.Active) result.finalProjection().campaign();
        assertApolloSurveySettled(active);
    }

    @Test
    @DisplayName(
            "Save/restore mid-research, mid-production, and post-deploy preserves exact campaign state and matches uninterrupted continuation")
    void saveRestoreDifferentialParityAcrossMidWorkCheckpoints() throws IOException {
        verifyCheckpointParity(
                "mid-research",
                1,
                5_051L,
                active -> {
                    if (!"satellite".equals(active.economy().research().activeInventionId())) {
                        return false;
                    }
                    ResearchProjectView sat = findResearch(active, "satellite");
                    return sat.remainingWork() > 0 && sat.remainingWork() < 10_000;
                },
                restored -> {
                    ResearchProjectView sat = findResearch(restored, "satellite");
                    assertThat(sat.knowledge()).isEqualTo(ResearchKnowledge.DEVELOPING);
                    assertThat(sat.remainingWork()).isBetween(1, 9_999);
                });

        verifyCheckpointParity(
                "mid-production",
                2,
                6_061L,
                active -> {
                    ManufacturingEntryView sat = findManufacturing(active, "satellite");
                    return sat.queue() == 1 && sat.pieceWork() > 0 && sat.pieceWork() < 50;
                },
                restored -> {
                    ManufacturingEntryView sat = findManufacturing(restored, "satellite");
                    assertThat(sat.queue()).isEqualTo(1);
                    assertThat(sat.pieceWork()).isBetween(1, 49);
                });

        verifyCheckpointParity(
                "post-deploy",
                3,
                7_071L,
                active -> active.economy()
                                .recon()
                                .bodySatellites()
                                .getOrDefault("amnesty.p5.m1", SatelliteState.NONE)
                                .equals(SatelliteState.REGULAR)
                        && findBody(active, "amnesty.p5.m1").infoLevel() > 0
                        && findBody(active, "amnesty.p5.m1").infoLevel() < 10,
                restored -> {
                    assertThat(restored.economy().recon().bodySatellites())
                            .containsEntry("amnesty.p5.m1", SatelliteState.REGULAR);
                    assertThat(findBody(restored, "amnesty.p5.m1").infoLevel()).isBetween(1, 9);
                });
    }

    @Test
    @DisplayName("ApolloSurveyPolicy reports unmet visible goal on tight step budget without corrupting session")
    void budgetExhaustionFailsCleanly() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 42L, SaveStorage.unavailable());

        var result = ApolloSurveyPolicy.runToUsefulApolloSurvey(session, 5);

        assertThat(result.goalReached()).isFalse();
        assertThat(result.stepsUsed()).isEqualTo(5);
        assertThat(result.summary()).contains("Budget exhausted");
        assertThat(result.finalProjection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
    }

    @Test
    @DisplayName(
            "Headless JSONL runner hides privileged fields and completes full survey loop from opening to mining readiness")
    void headlessJsonlExposesZeroPrivilegedFields() throws IOException {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 222L, SaveStorage.unavailable());
        String initial = invokeLine(session, "{\"command\":\"inspect\"}");
        ParsedJsonObject resp = StrictJson.parseObject(initial, JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
        assertNoPrivilegedExposure(initial, resp);

        var history = new ArrayList<String>();
        boolean sawOpenEditor = false;
        boolean sawAdjustQty = false;
        boolean sawConfirmOrder = false;
        boolean sawDeploySatellite = false;
        boolean goalReached = false;

        for (int step = 0; step < STEP_BUDGET; step++) {
            SessionProjection projection = session.gateway().readProjection();
            if (ApolloSurveyPolicy.isGoalReached(projection, ApolloSurveyPolicy.DEFAULT_TARGET_INFO_LEVEL)) {
                goalReached = true;
                break;
            }
            var obs = ApolloSurveyPolicy.PublicObservation.fromProjection(projection, history);
            GameCommand next = ApolloSurveyPolicy.decideNext(obs, history);
            Map<String, Object> cmdMap = toJsonlCommand(next);
            var attributed = new LinkedHashMap<String, Object>(cmdMap);
            attributed.put("sessionId", resp.requireString("sessionId"));
            attributed.put("expectedRevision", resp.requireLong("revision"));
            String lineOut = invokeLine(session, StrictJson.writeCompactJson(attributed));
            resp = StrictJson.parseObject(lineOut, JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
            assertNoPrivilegedExposure(lineOut, resp);

            String status = resp.requireString("status");
            if ("REJECTED".equals(status) && next instanceof GameCommand.PlaceFacility pf) {
                history.add("PlaceFacilityRejected:" + pf.column() + "," + pf.row());
                continue;
            }
            assertThat(status)
                    .as("step=" + step + " cmd=" + cmdMap.get("command") + " detail=" + resp.requireString("detail"))
                    .isEqualTo("APPLIED");
            history.add(next.getClass().getSimpleName());

            if (next instanceof GameCommand.OpenManufacturingEditor) {
                sawOpenEditor = true;
                var manufacturing =
                        resp.requireObject("campaign").requireObject("economy").requireObject("manufacturing");
                assertThat(manufacturing.isObject("editor")).isTrue();
            } else if (next instanceof GameCommand.AdjustManufacturingQuantity) {
                sawAdjustQty = true;
            } else if (next instanceof GameCommand.ConfirmManufacturingOrder) {
                sawConfirmOrder = true;
            } else if (next instanceof GameCommand.DeployStockSatellite) {
                sawDeploySatellite = true;
                assertThat(resp.requireObject("campaign")
                                .requireObject("economy")
                                .requireObject("recon")
                                .requireObject("bodySatellites")
                                .requireObject("amnesty.p5.m1")
                                .requireString("kind"))
                        .isEqualTo("regular");
            }
        }

        assertThat(goalReached).isTrue();
        assertThat(sawOpenEditor).isTrue();
        assertThat(sawAdjustQty).isTrue();
        assertThat(sawConfirmOrder).isTrue();
        assertThat(sawDeploySatellite).isTrue();
        assertThat(resp.requireObject("campaign")
                        .requireObject("economy")
                        .requireObject("recon")
                        .requireObject("bodySatellites")
                        .requireObject("amnesty.p5.m1")
                        .requireString("kind"))
                .isEqualTo("regular");
        assertApolloSurveySettled(
                (CampaignView.Active) session.gateway().readProjection().campaign());
    }

    @Test
    @DisplayName(
            "ApolloSurveyPolicy cancels empty satellite buy-qty editors, acknowledges Space Local replies, and fails fast on non-spatial placement refusals")
    void policyHandlesZeroMaxQuantitySpaceLocalReplyAndNonSpatialRefusalCleanly() {
        var zeroMaxObs = new ApolloSurveyPolicy.PublicObservation(
                NavigationScreen.INFO_BUY,
                true,
                new PendingNoticeView.None(),
                0,
                false,
                100L,
                40L,
                40L,
                20L,
                10L,
                true,
                false,
                true,
                "",
                "DONE",
                0,
                0,
                true,
                "satellite",
                0,
                0,
                false,
                0,
                1,
                16);
        assertThat(ApolloSurveyPolicy.decideNext(zeroMaxObs, List.of()))
                .isInstanceOf(GameCommand.CancelManufacturingOrder.class);

        var localReplyObs = new ApolloSurveyPolicy.PublicObservation(
                NavigationScreen.SPACE_LOCAL,
                true,
                new PendingNoticeView.None(),
                0,
                false,
                100L,
                0L,
                0L,
                0L,
                0L,
                false,
                false,
                false,
                "",
                "UNKNOWN",
                0,
                0,
                false,
                "",
                0,
                0,
                true,
                0,
                1,
                16);
        assertThat(ApolloSurveyPolicy.decideNext(localReplyObs, List.of()))
                .isInstanceOf(GameCommand.AcknowledgeLocalReply.class);

        // Non-spatial PlaceFacility refusal (INSUFFICIENT_FUNDS) stops immediately instead of scanning grid cells.
        NewGameSeed base = NewGameSeedLoader.loadStandard(CATALOGUE);
        List<InventionEntry> inventions = base.inventions().stream()
                .map(entry -> "satellite".equals(entry.id().value())
                        ? new InventionEntry(entry.id(), ResearchKnowledge.DONE, 0)
                        : entry)
                .toList();
        var researchWork = new HashMap<String, Integer>(base.records().researchWork());
        researchWork.put("satellite", 0);
        OpeningRecords updatedRecords = new OpeningRecords(
                base.records().colonies(),
                base.records().deployments(),
                base.records().retainedConstructionPower(),
                base.records().candidateMemory(),
                researchWork,
                base.records().queue(),
                base.records().pieceWork(),
                base.records().items(),
                base.records().localAvailability());
        var lowCreditSeed = new NewGameSeed(
                base.catalogueSetId(),
                base.catalogueFingerprint(),
                base.date(),
                2_000,
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.universe(),
                inventions,
                base.politics(),
                base.forces(),
                updatedRecords);
        var lowCreditSession = PlaySession.forSyntheticTesting(
                CATALOGUE, lowCreditSeed, ImprovementSelections.allOff(), 42L, SaveStorage.unavailable());

        var lowCreditResult = ApolloSurveyPolicy.runToUsefulApolloSurvey(lowCreditSession, STEP_BUDGET);

        assertThat(lowCreditResult.goalReached()).isFalse();
        assertThat(lowCreditResult.summary()).contains("INSUFFICIENT_FUNDS");
        assertThat(lowCreditResult.stepsUsed()).isLessThan(15);
        assertThat(lowCreditResult.publicHistory())
                .noneSatisfy(entry -> assertThat(entry).startsWith("PlaceFacilityRejected:"))
                .containsOnlyOnce("PlaceFacility");
    }

    private static void assertNoPrivilegedExposure(String rawLine, ParsedJsonObject resp) {
        assertThat(rawLine).doesNotContain("amnesty.p7").doesNotContain("phoenix.p1");
        if (resp.isObject("campaign")) {
            var campaign = resp.requireObject("campaign");
            assertThat(campaign.has("sampledDeadline")).isFalse();
            assertThat(campaign.has("gameplayDraws")).isFalse();
            assertThat(campaign.has("randomState")).isFalse();
        }
    }

    private static Map<String, Object> toJsonlCommand(GameCommand cmd) {
        return switch (cmd) {
            case GameCommand.OpenNewGameSetup() -> Map.of("command", "openNewGameSetup");
            case GameCommand.AdvanceFromNewGameSetup() -> Map.of("command", "advanceFromNewGameSetup");
            case GameCommand.SelectHero(var hero) -> Map.of("command", "selectHero", "hero", hero.stableId());
            case GameCommand.OpenPersonnel() -> Map.of("command", "openPersonnel");
            case GameCommand.HireCandidate(String candidateId) ->
                Map.of("command", "hireCandidate", "candidateId", candidateId);
            case GameCommand.OpenResearch() -> Map.of("command", "openResearch");
            case GameCommand.ToggleResearch(String inventionId) ->
                Map.of("command", "toggleResearch", "inventionId", inventionId);
            case GameCommand.ReturnToCommandRoom() -> Map.of("command", "returnToCommandRoom");
            case GameCommand.OpenColonySurface() -> Map.of("command", "openColonySurface");
            case GameCommand.PlaceFacility(String typeId, String bodyId, int col, int row, boolean shift) ->
                Map.of(
                        "command",
                        "placeFacility",
                        "facilityTypeId",
                        typeId,
                        "bodyId",
                        bodyId,
                        "column",
                        col,
                        "row",
                        row,
                        "shiftHeld",
                        shift);
            case GameCommand.OpenInfoBuy() -> Map.of("command", "openInfoBuy");
            case GameCommand.OpenManufacturingEditor(String recipeId) ->
                Map.of("command", "openManufacturingEditor", "recipeId", recipeId);
            case GameCommand.AdjustManufacturingQuantity(int delta) ->
                Map.of("command", "adjustManufacturingQuantity", "delta", delta);
            case GameCommand.ConfirmManufacturingOrder() -> Map.of("command", "confirmManufacturingOrder");
            case GameCommand.CancelManufacturingOrder() -> Map.of("command", "cancelManufacturingOrder");
            case GameCommand.OpenStarMap() -> Map.of("command", "openStarMap");
            case GameCommand.DeployStockSatellite(String bodyId) ->
                Map.of("command", "deployStockSatellite", "bodyId", bodyId);
            case GameCommand.BoostClock(var gesture) -> Map.of("command", "boostClock", "gesture", gesture.name());
            case GameCommand.AdvanceOpportunity(var phase) ->
                Map.of("command", "advanceOpportunity", "phase", phase.name());
            case GameCommand.AcknowledgeNotice(String noticeId) ->
                Map.of("command", "acknowledgeNotice", "noticeId", noticeId);
            case GameCommand.AcknowledgeDiscoveryNaming(String noticeId, String chosenName) ->
                Map.of("command", "acknowledgeDiscoveryNaming", "noticeId", noticeId, "chosenName", chosenName);
            case GameCommand.AcknowledgeLocalReply() -> Map.of("command", "acknowledgeLocalReply");
            case GameCommand.RequestExit() -> Map.of("command", "requestExit");
            default -> throw new IllegalStateException("Unexpected policy command: " + cmd);
        };
    }

    private void verifyCheckpointParity(
            String label,
            int slot,
            long seedValue,
            Predicate<CampaignView.Active> checkpointCondition,
            java.util.function.Consumer<CampaignView.Active> restoredBoundaryCheck) {
        var storage = new InMemorySaveStorage();
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var reference =
                PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), seedValue, storage);

        runUntilCondition(reference, checkpointCondition);
        // Settle onto COMMAND_ROOM at checkpoint boundary so uninterrupted & reloaded share identical screen/state.
        while (reference.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
            var back = reference
                    .gateway()
                    .submit(CommandEnvelope.of(
                            reference.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            assertThat(back.status()).isEqualTo(CommandStatus.APPLIED);
        }
        CampaignView.Active atCheckpoint =
                (CampaignView.Active) reference.projection().campaign();
        restoredBoundaryCheck.accept(atCheckpoint);

        var saveOut = reference
                .gateway()
                .submit(CommandEnvelope.of(
                        reference.sessionId(),
                        CommandSource.HEADLESS,
                        new GameCommand.RequestSave(slot, "ckpt-" + label)));
        assertThat(saveOut.status()).isEqualTo(CommandStatus.APPLIED);

        long matchedSeed = reference.campaignDiagnostics().orElseThrow().randomState();
        var decoded = NativeSaveCodec.decode(
                storage.rawBytes(new SaveSlot.ManualSlot(slot)).orElseThrow(), CATALOGUE);
        assertThat(decoded.snapshot().activeScreen()).isEqualTo("COMMAND_ROOM");
        long divergentSeed = matchedSeed == 1L ? 2L : 1L;
        long[] loadEntropySeeds = {matchedSeed, divergentSeed};
        var loadCounter = new AtomicInteger();

        PlaySession restoredMatched = PlaySession.forRandomTesting(
                CATALOGUE, seed, 999L, storage, () -> loadEntropySeeds[loadCounter.getAndIncrement()]);
        loadSlot(restoredMatched, slot);
        CampaignView.Active restoredActive =
                (CampaignView.Active) restoredMatched.projection().campaign();
        assertThat(restoredActive)
                .usingRecursiveComparison()
                .ignoringFields(
                        "lastCommandElapsedHours",
                        "economy.research.commandRoomHologramCue",
                        "economy.research.commandRoomHologramVecOrdinal")
                .isEqualTo(atCheckpoint);
        restoredBoundaryCheck.accept(restoredActive);

        // Matched-entropy load continues identically to the uninterrupted reference session.
        var refResult = ApolloSurveyPolicy.runToUsefulApolloSurvey(reference, STEP_BUDGET);
        var restoredResult = ApolloSurveyPolicy.runToUsefulApolloSurvey(restoredMatched, STEP_BUDGET);
        assertThat(refResult.goalReached()).as("ref " + label).isTrue();
        assertThat(restoredResult.goalReached()).as("restored " + label).isTrue();
        assertThat(restoredResult.publicHistory()).isEqualTo(refResult.publicHistory());
        assertThat(restoredResult.finalProjection().campaign())
                .usingRecursiveComparison()
                .ignoringFields(
                        "economy.research.commandRoomHologramCue", "economy.research.commandRoomHologramVecOrdinal")
                .isEqualTo(refResult.finalProjection().campaign());

        // Independent fresh-entropy load also settles cleanly to useful Apollo survey.
        PlaySession restoredDivergent = PlaySession.forRandomTesting(
                CATALOGUE, seed, 999L, storage, () -> loadEntropySeeds[loadCounter.getAndIncrement()]);
        loadSlot(restoredDivergent, slot);
        var divergentResult = ApolloSurveyPolicy.runToUsefulApolloSurvey(restoredDivergent, STEP_BUDGET);
        assertThat(divergentResult.goalReached()).as("divergent " + label).isTrue();
        assertApolloSurveySettled(
                (CampaignView.Active) divergentResult.finalProjection().campaign());
    }

    private static void runUntilCondition(PlaySession session, Predicate<CampaignView.Active> condition) {
        var history = new ArrayList<String>();
        for (int step = 0; step < STEP_BUDGET; step++) {
            SessionProjection current = session.gateway().readProjection();
            if (current.campaign() instanceof CampaignView.Active active && condition.test(active)) {
                return;
            }
            var obs = ApolloSurveyPolicy.PublicObservation.fromProjection(current, history);
            GameCommand next = ApolloSurveyPolicy.decideNext(obs, history);
            var outcome = session.gateway()
                    .submit(CommandEnvelope.atRevision(
                            current.sessionId(), current.revision(), CommandSource.HEADLESS, next));
            if (outcome.status() == CommandStatus.REJECTED && next instanceof GameCommand.PlaceFacility pf) {
                history.add("PlaceFacilityRejected:" + pf.column() + "," + pf.row());
                continue;
            }
            assertThat(outcome.status()).isEqualTo(CommandStatus.APPLIED);
            history.add(next.getClass().getSimpleName());
        }
        throw new AssertionError("Checkpoint condition was not reached within budget");
    }

    private static void loadSlot(PlaySession target, int slot) {
        var open = target.gateway()
                .submit(CommandEnvelope.of(
                        target.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenEntryDisk()));
        assertThat(open.status()).isEqualTo(CommandStatus.APPLIED);
        var load = target.gateway()
                .submit(CommandEnvelope.of(
                        target.sessionId(),
                        CommandSource.HEADLESS,
                        new GameCommand.LoadSave(new SaveSlot.ManualSlot(slot))));
        assertThat(load.status()).isEqualTo(CommandStatus.APPLIED);
    }

    private static void assertApolloSurveySettled(CampaignView.Active active) {
        KnownBodyView apollo = findBody(active, "amnesty.p5.m1");
        assertThat(apollo.infoLevel()).isGreaterThanOrEqualTo(ApolloSurveyPolicy.DEFAULT_TARGET_INFO_LEVEL);
        assertThat(apollo.surveyed()).isTrue();
        assertThat(apollo.miningReady()).isTrue();
        assertThat(active.economy().recon().bodySatellites()).containsEntry("amnesty.p5.m1", SatelliteState.REGULAR);
        assertThat(findResearch(active, "satellite").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active.economy().messages())
                .anySatisfy(m -> assertThat(m.kind()).isEqualTo("RESEARCH_COMPLETED"))
                .anySatisfy(m -> assertThat(m.kind()).isEqualTo("MINING_READY"));
    }

    private static ResearchProjectView findResearch(CampaignView.Active active, String id) {
        return active.economy().research().projects().stream()
                .filter(p -> id.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static ManufacturingEntryView findManufacturing(CampaignView.Active active, String id) {
        return active.economy().manufacturing().entries().stream()
                .filter(e -> id.equals(e.recipeId()))
                .findFirst()
                .orElseThrow();
    }

    private static KnownBodyView findBody(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow();
    }

    private static String invokeLine(PlaySession session, String line) throws IOException {
        var out = new StringWriter();
        int exit = HeadlessCommandRunner.run(
                new BufferedReader(new StringReader(line + "\n")), new PrintWriter(out), session);
        assertThat(exit).isZero();
        return out.toString().strip();
    }
}
