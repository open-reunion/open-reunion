package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.FactionRelation;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Full-campaign natural playthroughs from Hero One New Game across major campaign landmarks, Earth first-loss save
 * differentials, paid retry against retained defenders, and pre-ACK and settled Earth liberation across synthetic,
 * Floppy, and Official English CD editions. Policy isolation/determinism checks live in
 * {@link LiberationControlsPlaythroughTest} and multi-seed cohort classification lives in
 * {@link LiberationCohortPlaythroughTest}.
 */
class LiberationPlaythroughTest {

    static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final MediaRecipe COMPLETE_RECIPE = MediaManifestLoader.loadDefault();
    static final long PRIMARY_SEED = 808L;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Hero One natural campaign completes ordinary saves across campaign landmarks, Earth orbital win and probing ground loss, fresh and matched post-loss save differentials, paid replacement retry, settled Earth liberation, terminal command refusal, and clean exit across synthetic and dual editions")
    void fullNaturalCampaignLiberationWithFirstLossSaveDifferentialsAndRetryAcrossSyntheticAndDualEditions() {
        var scenarios = new ArrayList<PlaythroughScenario>();
        scenarios.add(new FullCampaignScenario(
                "liberation-synthetic",
                "Natural Earth liberation campaign with post-loss save differentials (Synthetic)",
                PlaythroughMediaMode.SYNTHETIC,
                PRIMARY_SEED));
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.FLOPPY)) {
            scenarios.add(new FullCampaignScenario(
                    "liberation-floppy",
                    "Natural Earth liberation campaign with post-loss save differentials (Floppy)",
                    PlaythroughMediaMode.FLOPPY,
                    PRIMARY_SEED));
        }
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.ENGLISH_CD)) {
            scenarios.add(new FullCampaignScenario(
                    "liberation-english-cd",
                    "Natural Earth liberation campaign with post-loss save differentials (English CD)",
                    PlaythroughMediaMode.ENGLISH_CD,
                    PRIMARY_SEED));
        }

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("full-liberation"),
                MediaEditionSupport.mediaRoots());

        int expectedRuns = scenarios.size();
        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        assertThat(report.results()).hasSize(expectedRuns).allSatisfy(r -> {
            assertThat(r.adjudication()).isEqualTo(RunAdjudication.VERIFIED_VICTORY);
            assertThat(r.stepsExecuted()).isPositive();
            assertThat(r.checkpointsVerified()).isEqualTo(6);
        });
    }

    static ImprovementSelections defaultImprovements() {
        return ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true).with(Improvement.TRADE_ROUTES, true);
    }

    private static final class FullCampaignScenario implements PlaythroughScenario {
        private final String scenarioId;
        private final String description;
        private final PlaythroughMediaMode mediaMode;
        private final long seed;

        private FullCampaignScenario(String scenarioId, String description, PlaythroughMediaMode mediaMode, long seed) {
            this.scenarioId = scenarioId;
            this.description = description;
            this.mediaMode = mediaMode;
            this.seed = seed;
        }

        @Override
        public String scenarioId() {
            return scenarioId;
        }

        @Override
        public String description() {
            return description;
        }

        @Override
        public PlaythroughMediaMode mediaMode() {
            return mediaMode;
        }

        @Override
        public long seed() {
            return seed;
        }

        @Override
        public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
            int commands = runNaturalJourney(context);
            return PlaythroughScenarioResult.verifiedVictory(
                    this,
                    commands,
                    6,
                    mediaMode
                            + " campaign ("
                            + commands
                            + " cmds) completed all campaign landmarks, post-loss save differentials, paid retry, and settled Earth liberation");
        }

        private int runNaturalJourney(PlaythroughScenarioContext context) throws Exception {
            ImprovementSelections improvements = defaultImprovements();
            var saveStorage = new InMemorySaveStorage();
            PlaySession session = createSession(context, improvements, seed, saveStorage, seed);
            var policy = new LiberationPolicy();
            int commands = 0;

            // Landmark 1: First Contact settled (Jaanosian contact, Jade discovered & colonised / communicator).
            RunResult firstContact = policy.advanceUntil(
                    session,
                    LiberationLandmark.EARTH_ASSAULT_READY,
                    LiberationPlaythroughTest::isFirstContactReached,
                    150_000);
            assertThat(firstContact.stopped()).as(firstContact.detail()).isTrue();
            commands += firstContact.commands().size();
            commands += saveOrdinaryManualSlot(session, 1, "first-contact");

            // Landmark 2: Jaanosian Crisis / Morgrul defence & Spy Ship unlock (storyGrade == 4).
            RunResult jaanosianCrisis = policy.advanceUntil(
                    session,
                    LiberationLandmark.EARTH_ASSAULT_READY,
                    LiberationPlaythroughTest::isJaanosianCrisisReached,
                    150_000);
            assertThat(jaanosianCrisis.stopped()).as(jaanosianCrisis.detail()).isTrue();
            commands += jaanosianCrisis.commands().size();
            commands += saveOrdinaryManualSlot(session, 2, "jaanosian-crisis");

            // Landmark 3: Morgrul War conquered (mirach.p3 owned & founded, storyGrade == 5).
            RunResult morgrulConquered = policy.advanceUntil(
                    session,
                    LiberationLandmark.EARTH_ASSAULT_READY,
                    LiberationPlaythroughTest::isMorgrulConquered,
                    150_000);
            assertThat(morgrulConquered.stopped()).as(morgrulConquered.detail()).isTrue();
            commands += morgrulConquered.commands().size();
            commands += saveOrdinaryManualSlot(session, 3, "morgrul-war");

            // Landmark 4: The League resolved (orionis.p3 + lyrae.p5 + lyrae.p7 owned, storyGrade == 6).
            RunResult leagueResolved = policy.advanceUntil(
                    session,
                    LiberationLandmark.EARTH_ASSAULT_READY,
                    LiberationPlaythroughTest::isLeagueResolved,
                    150_000);
            assertThat(leagueResolved.stopped()).as(leagueResolved.detail()).isTrue();
            commands += leagueResolved.commands().size();
            commands += saveOrdinaryManualSlot(session, 4, "league-resolved");

            // Landmark 5: Rigel, Syonians, Sol & Earth contacted -> EARTH_ASSAULT_READY.
            RunResult earthReady = policy.advanceTo(session, LiberationLandmark.EARTH_ASSAULT_READY, 250_000);
            assertThat(earthReady.stopped()).as(earthReady.detail()).isTrue();
            commands += earthReady.commands().size();
            commands += saveOrdinaryManualSlot(session, 5, "earth-assault-ready");

            // Decode every manual checkpoint slot 1..5 and continue cleanly from an earlier manual save (slot 4).
            int previousGrade = 0;
            for (int slotIdx = 1; slotIdx <= 5; slotIdx++) {
                SaveStorage.LoadResult loaded = saveStorage.read(new SaveSlot.ManualSlot(slotIdx), CATALOGUE);
                assertThat(loaded)
                        .as("Manual slot %d must decode cleanly from save storage", slotIdx)
                        .isInstanceOf(SaveStorage.LoadResult.Loaded.class);
                CampaignSnapshot snapshot = ((SaveStorage.LoadResult.Loaded) loaded).snapshot();
                assertThat(snapshot.storyGrade()).isGreaterThanOrEqualTo(previousGrade);
                previousGrade = snapshot.storyGrade();
                if (slotIdx == 5) {
                    assertThat(snapshot.storyGrade()).isEqualTo(6);
                }
            }
            {
                PlaySession earlyReload = createSession(context, improvements, seed, saveStorage, seed + 31L);
                CampaignPlaythroughStages.apply(earlyReload, new GameCommand.OpenEntryDisk());
                CampaignPlaythroughStages.apply(earlyReload, new GameCommand.LoadSave(new SaveSlot.ManualSlot(4)));
                assertThat(earlyReload.gateway().readProjection().health()).isEqualTo(SessionHealth.HEALTHY);
                CampaignView.Active earlyActive = CampaignPlaythroughStages.activeCampaign(earlyReload);
                assertThat(hasLeagueResolvedHoldings(earlyActive)).isTrue();
                RunResult earlyContinuation =
                        new LiberationPolicy().advanceTo(earlyReload, LiberationLandmark.EARTH_ASSAULT_READY, 150_000);
                assertThat(earlyContinuation.stopped())
                        .as(earlyContinuation.detail())
                        .isTrue();
                commands += earlyContinuation.commands().size();
            }

            Map<String, Integer> initialGroundGarrison = earthGroundGarrisonCounts(session);
            int initialGroundDefenders = totalUnits(initialGroundGarrison);
            int initialSpaceDefenders = totalEarthSpaceDefenders(session);
            assertThat(initialGroundDefenders).isPositive();
            assertThat(initialSpaceDefenders).isPositive();

            // Earth first wave: win orbital space battle, snapshot defenders entering ground assignment
            // (after AI reinforcement during transit/home defence), then fight probing defeat to STAR_MAP.
            RunResult preGround = policy.advanceUntil(
                    session,
                    LiberationLandmark.EARTH_FIRST_LOSS_SETTLED,
                    proj -> proj.activeScreen() == NavigationScreen.GROUND_ASSIGNMENT
                            && proj.campaign() instanceof CampaignView.Active a
                            && "sun.p3"
                                    .equals(a.economy()
                                            .groundCombat()
                                            .pendingAssignment()
                                            .battleBodyId()),
                    150_000);
            assertThat(preGround.stopped()).as(preGround.detail()).isTrue();
            commands += preGround.commands().size();
            Map<String, Integer> preAssaultGroundGarrison = earthGroundGarrisonCounts(session);
            int preAssaultGroundDefenders = totalUnits(preAssaultGroundGarrison);
            assertThat(preAssaultGroundDefenders).isPositive();

            RunResult firstLoss = policy.advanceTo(session, LiberationLandmark.EARTH_FIRST_LOSS_SETTLED, 150_000);
            assertThat(firstLoss.stopped()).as(firstLoss.detail()).isTrue();
            commands += firstLoss.commands().size();

            CampaignView.Active afterLoss = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(bodyView(afterLoss, "sun.p3").ownedByPlayer()).isFalse();
            assertThat(afterLoss.economy().groundCombat().pendingEncounter().active())
                    .isFalse();
            assertThat(afterLoss.economy().groundCombat().result().active()).isFalse();
            assertThat(afterLoss.economy().terminalOutcome()).isEqualTo(new TerminalOutcome.None());
            assertThat(totalEarthSpaceDefenders(session)).isLessThan(initialSpaceDefenders);

            Map<String, Integer> postLossGroundGarrison = earthGroundGarrisonCounts(session);
            int postLossDefenders = totalUnits(postLossGroundGarrison);
            assertThat(postLossDefenders)
                    .as("Probing ground wave must inflict persistent ground casualties on Earth defenders")
                    .isLessThan(preAssaultGroundDefenders)
                    .isPositive();
            assertThat(strikeGroundUnits(afterLoss)).isZero();

            // Slot 6: Post-loss ordinary native save with fresh-entropy AND matched-next-draw differentials!
            LiberationPolicy matchedPolicyCopy = policy.copy();
            SaveCheckpoint.on(session, saveStorage, context, "earth-first-loss-settled")
                    .slot(6)
                    .improvements(improvements)
                    .mediaRecipe(COMPLETE_RECIPE)
                    .boundary(savedActive -> {
                        assertThat(savedActive.storyGrade()).isEqualTo(6);
                        assertThat(bodyView(savedActive, "sun.p3").ownedByPlayer())
                                .isFalse();
                        assertThat(savedActive.economy().terminalOutcome()).isEqualTo(new TerminalOutcome.None());
                    })
                    .freshEntropy(reloadedFresh -> {
                        assertThat(earthGroundGarrisonCounts(reloadedFresh))
                                .containsExactlyInAnyOrderEntriesOf(postLossGroundGarrison);
                        RunResult freshWin = new LiberationPolicy()
                                .advanceTo(reloadedFresh, LiberationLandmark.VICTORY_ENDING, 250_000);
                        assertThat(freshWin.stopped()).as(freshWin.detail()).isTrue();
                        assertSettledEarthVictory(reloadedFresh);
                        RunResult freshExit =
                                new LiberationPolicy().advanceTo(reloadedFresh, LiberationLandmark.CLEAN_EXIT, 16);
                        assertThat(freshExit.stopped()).isTrue();
                        assertThat(freshExit.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
                    })
                    .matchedContinuation((live, matched) -> {
                        long liveDrawsStart =
                                live.campaignDiagnostics().orElseThrow().gameplayDraws();
                        long matchedDrawsStart =
                                matched.campaignDiagnostics().orElseThrow().gameplayDraws();
                        LiberationPolicy liveCopy = policy.copy();

                        RunResult liveReinforced =
                                liveCopy.advanceTo(live, LiberationLandmark.EARTH_REINFORCED, 200_000);
                        RunResult matchedReinforced =
                                matchedPolicyCopy.advanceTo(matched, LiberationLandmark.EARTH_REINFORCED, 200_000);
                        assertThat(liveReinforced.stopped())
                                .as(liveReinforced.detail())
                                .isTrue();
                        assertThat(matchedReinforced.stopped())
                                .as(matchedReinforced.detail())
                                .isTrue();
                        assertThat(matchedReinforced.commands()).isEqualTo(liveReinforced.commands());
                        assertMatchedStateParity(live, matched, liveDrawsStart, matchedDrawsStart);

                        CampaignView.Active reinforcedActive = CampaignPlaythroughStages.activeCampaign(live);
                        assertThat(liveReinforced.commands())
                                .as(
                                        "Paid retry reinforcement must manufacture and load ground units and attachments at Home")
                                .anyMatch(GameCommand.ConfirmManufacturingOrder.class::isInstance)
                                .anyMatch(GameCommand.AdjustGroupUnit.class::isInstance)
                                .anyMatch(GameCommand.AdjustGroupAttachment.class::isInstance);
                        assertThat(strikeGroundUnits(reinforcedActive))
                                .as("Wave 2 Strike fleet must be reinforced with full replacement ground forces")
                                .isGreaterThanOrEqualTo(165);
                        assertThat(earthGroundGarrisonCounts(live))
                                .as("Earth ground defenders lost in wave 1 must remain reduced until retry")
                                .containsExactlyInAnyOrderEntriesOf(postLossGroundGarrison);

                        // Advance to pre-ACK FACTION_ELIMINATED notice to confirm pre-ACK ownership ordering.
                        RunResult livePreAck = liveCopy.advanceUntil(
                                live,
                                LiberationLandmark.VICTORY_ENDING,
                                proj -> proj.campaign() instanceof CampaignView.Active a
                                        && a.pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                                        && "FACTION_ELIMINATED".equals(alert.kind()),
                                150_000);
                        RunResult matchedPreAck = matchedPolicyCopy.advanceUntil(
                                matched,
                                LiberationLandmark.VICTORY_ENDING,
                                proj -> proj.campaign() instanceof CampaignView.Active a
                                        && a.pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                                        && "FACTION_ELIMINATED".equals(alert.kind()),
                                150_000);
                        assertThat(livePreAck.stopped()).as(livePreAck.detail()).isTrue();
                        assertThat(matchedPreAck.stopped())
                                .as(matchedPreAck.detail())
                                .isTrue();
                        assertThat(normaliseSessionLocalIds(matchedPreAck.commands()))
                                .isEqualTo(normaliseSessionLocalIds(livePreAck.commands()));
                        assertPreAckEliminationState(live);
                        assertPreAckEliminationState(matched);
                        assertMatchedStateParity(live, matched, liveDrawsStart, matchedDrawsStart);

                        // Final ACK settles liberation & transitions both live and matched to VICTORY_ENDING.
                        RunResult liveWin = liveCopy.advanceTo(live, LiberationLandmark.VICTORY_ENDING, 64);
                        RunResult matchedWin =
                                matchedPolicyCopy.advanceTo(matched, LiberationLandmark.VICTORY_ENDING, 64);
                        assertThat(liveWin.stopped()).as(liveWin.detail()).isTrue();
                        assertThat(matchedWin.stopped()).as(matchedWin.detail()).isTrue();
                        assertThat(matchedWin.commands()).isEqualTo(liveWin.commands());
                        assertMatchedStateParity(live, matched, liveDrawsStart, matchedDrawsStart);
                        assertSettledEarthVictory(live);
                        assertSettledEarthVictory(matched);
                    })
                    .verify();

            // Continue primary session to EARTH_LIBERATED -> VICTORY_ENDING -> terminal refusals -> EXITED.
            RunResult primaryVictory = policy.advanceTo(session, LiberationLandmark.VICTORY_ENDING, 300_000);
            assertThat(primaryVictory.stopped()).as(primaryVictory.detail()).isTrue();
            commands += primaryVictory.commands().size();
            assertSettledEarthVictory(session);

            // Terminal command refusal assertions on VICTORY_ENDING.
            CommandOutcome saveReject = CampaignPlaythroughStages.submitRaw(
                    session, new GameCommand.RequestSave(1, "terminal-victory-save"));
            assertThat(saveReject.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(saveReject.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            CommandOutcome roomReject =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.ReturnToCommandRoom());
            assertThat(roomReject.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(roomReject.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            CommandOutcome advanceReject =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            assertThat(advanceReject.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(advanceReject.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            commands += 3;

            RunResult cleanExit = policy.advanceTo(session, LiberationLandmark.CLEAN_EXIT, 16);
            assertThat(cleanExit.stopped()).as(cleanExit.detail()).isTrue();
            assertThat(cleanExit.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
            commands += cleanExit.commands().size();
            return commands;
        }
    }

    private static boolean isFirstContactReached(SessionProjection projection) {
        if (projection.activeScreen() != NavigationScreen.COMMAND_ROOM
                || !(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return false;
        }
        return active.storyGrade() >= 2
                && bodyView(active, "amnesty.p7").ownedByPlayer()
                && contactedFaction(active, "jaanosian") != null;
    }

    private static boolean isJaanosianCrisisReached(SessionProjection projection) {
        if (projection.activeScreen() != NavigationScreen.COMMAND_ROOM
                || !(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return false;
        }
        return active.storyGrade() >= 4 && contactedFaction(active, "morgrul") != null;
    }

    private static boolean isMorgrulConquered(SessionProjection projection) {
        if (projection.activeScreen() != NavigationScreen.COMMAND_ROOM
                || !(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return false;
        }
        return active.storyGrade() >= 5
                && bodyView(active, "mirach.p3").ownedByPlayer()
                && bodyView(active, "mirach.p3").founded();
    }

    private static boolean isLeagueResolved(SessionProjection projection) {
        if (projection.activeScreen() != NavigationScreen.COMMAND_ROOM
                || !(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return false;
        }
        return hasLeagueResolvedHoldings(active);
    }

    private static boolean hasLeagueResolvedHoldings(CampaignView.Active active) {
        return active.storyGrade() >= 6
                && bodyView(active, "orionis.p3").ownedByPlayer()
                && bodyView(active, "lyrae.p5").ownedByPlayer()
                && bodyView(active, "lyrae.p7").ownedByPlayer();
    }

    static int saveOrdinaryManualSlot(PlaySession session, int slot, String requestId) {
        int commands = 0;
        CommandOutcome req = CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(slot, requestId));
        commands++;
        while (req.projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred) {
            req = CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            commands++;
        }
        assertThat(req.projection().saveRequestStatus())
                .as("Manual save slot %d (%s) must commit cleanly", slot, requestId)
                .isInstanceOf(SaveRequestStatus.Written.class);
        return commands;
    }

    private static void assertPreAckEliminationState(PlaySession session) {
        CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(active.pendingNotice()).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
            assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED");
            assertThat(alert.factionId()).isEqualTo("earthling");
            assertThat(alert.targetId()).isEqualTo("sun.p3");
        });
        assertThat(bodyView(active, "sun.p3").ownedByPlayer()).isFalse();
        ContactedFactionView earthling = contactedFaction(active, "earthling");
        assertThat(earthling).isNotNull();
        assertThat(earthling.alive()).isTrue();
        assertThat(active.economy().terminalOutcome()).isEqualTo(new TerminalOutcome.None());
    }

    static void assertSettledEarthVictory(PlaySession session) {
        SessionProjection projection = session.gateway().readProjection();
        assertThat(projection.activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);
        CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(active.storyGrade()).isEqualTo(6);
        assertThat(active.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(active.economy().terminalHomeLoss()).isFalse();
        assertThat(active.economy().terminalOutcome()).isEqualTo(new TerminalOutcome.Victory("EARTH_LIBERATED"));

        BodyEconomyView earth = bodyView(active, "sun.p3");
        assertThat(earth.ownedByPlayer()).isTrue();
        assertThat(earth.founded()).isTrue();
        assertThat(earth.population()).isBetween(2_000, 4_999);

        assertThat(contactedFaction(active, "earthling")).isNull();

        // Surviving player forces remain on Strike at sun.p3 or Home roster.
        int survivingPlayerGround = active.economy().fleets().playerFleets().stream()
                .mapToInt(LiberationPlaythroughTest::totalGroundUnitsOnFleet)
                .sum();
        assertThat(survivingPlayerGround).isPositive();

        // Diagnostics confirm Earthling eliminated (-1), forces = 0, and sun.p3 non-principal player colony.
        CampaignDiagnostics diag = session.campaignDiagnostics().orElseThrow();
        var earthlingDiag = diag.strategic().politics().factions().stream()
                .filter(f -> "earthling".equals(f.id().value()))
                .findFirst()
                .orElseThrow();
        assertThat(earthlingDiag.alive()).isFalse();
        assertThat(earthlingDiag.relation()).isEqualTo(FactionRelation.ELIMINATED);
        assertThat(earthGroundGarrisonCounts(session).values().stream()
                        .mapToInt(Integer::intValue)
                        .sum())
                .isZero();
        assertThat(diag.strategic().forces().foreignForces().stream()
                        .filter(entry -> "earthling".equals(entry.id().ownerScope()))
                        .mapToInt(entry -> entry.value().units().counts().values().stream()
                                .mapToInt(Integer::intValue)
                                .sum())
                        .sum())
                .isZero();
        assertThat(diag.universe().planets().entrySet().stream()
                        .filter(e -> "sun.p3".equals(e.getKey().taggedKey()))
                        .findFirst())
                .isPresent();
    }

    private static int totalEarthSpaceDefenders(PlaySession session) {
        CampaignDiagnostics diag = session.campaignDiagnostics().orElseThrow();
        Set<String> spaceKeys = Set.of("hunter", "starfighter", "destroyer", "cruiser");
        int garrisonSpace = diag.strategic().forces().garrisons().stream()
                .filter(g -> "sun.p3".equals(g.body().taggedKey()))
                .mapToInt(g -> g.units().counts().entrySet().stream()
                        .filter(e -> spaceKeys.contains(e.getKey().key()))
                        .mapToInt(Map.Entry::getValue)
                        .sum())
                .sum();
        int foreignSpace = diag.strategic().forces().foreignForces().stream()
                .filter(entry -> "sun.p3"
                        .equals(entry.value()
                                .location()
                                .map(loc -> loc.taggedKey())
                                .orElse("")))
                .mapToInt(entry -> entry.value().units().counts().entrySet().stream()
                        .filter(e -> spaceKeys.contains(e.getKey().key()))
                        .mapToInt(Map.Entry::getValue)
                        .sum())
                .sum();
        return garrisonSpace + foreignSpace;
    }

    private static Map<String, Integer> earthGroundGarrisonCounts(PlaySession session) {
        Set<String> groundKeys = Set.of("trooper", "battle-tank", "aircraft", "missile-launcher");
        var forces = session.campaignDiagnostics().orElseThrow().strategic().forces();
        var garrison = forces.garrisons().stream()
                .filter(g -> "sun.p3".equals(g.body().taggedKey()))
                .findFirst()
                .orElse(null);
        var map = new LinkedHashMap<String, Integer>();
        if (garrison != null) {
            garrison.units().counts().forEach((unitClass, count) -> {
                if (groundKeys.contains(unitClass.key()) && count > 0) {
                    map.merge(unitClass.key(), count, Integer::sum);
                }
            });
        }
        forces.foreignForces().stream()
                .filter(entry -> "earthling".equals(entry.id().ownerScope())
                        && "sun.p3"
                                .equals(entry.value()
                                        .location()
                                        .map(loc -> loc.taggedKey())
                                        .orElse("")))
                .forEach(entry -> entry.value().units().counts().forEach((unitClass, count) -> {
                    if (groundKeys.contains(unitClass.key()) && count > 0) {
                        map.merge(unitClass.key(), count, Integer::sum);
                    }
                }));
        return map;
    }

    private static int strikeGroundUnits(CampaignView.Active active) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> "Strike".equals(f.name()))
                .mapToInt(LiberationPlaythroughTest::totalGroundUnitsOnFleet)
                .sum();
    }

    private static int totalUnits(Map<String, Integer> counts) {
        return counts.values().stream().mapToInt(Integer::intValue).sum();
    }

    private static List<GameCommand> normaliseSessionLocalIds(List<GameCommand> commands) {
        return commands.stream()
                .map(cmd -> switch (cmd) {
                    case GameCommand.EndSpaceBattle _ -> new GameCommand.EndSpaceBattle(1, 1);
                    case GameCommand.EndGroundBattle _ -> new GameCommand.EndGroundBattle(1, 1);
                    default -> cmd;
                })
                .toList();
    }

    private static int totalGroundUnitsOnFleet(PlayerFleetView fleet) {
        int sum = 0;
        for (FleetSlotRowView slot : fleet.slots()) {
            if (slot.row() == 1) {
                sum += slot.count();
            }
        }
        return sum;
    }

    private static void assertMatchedStateParity(
            PlaySession live, PlaySession matched, long liveDrawsStart, long matchedDrawsStart) {
        SessionProjection liveProj = live.gateway().readProjection();
        SessionProjection matchedProj = matched.gateway().readProjection();
        assertThat(matchedProj.activeScreen()).isEqualTo(liveProj.activeScreen());
        CampaignView.Active liveActive = CampaignPlaythroughStages.activeCampaign(live);
        CampaignView.Active matchedActive = CampaignPlaythroughStages.activeCampaign(matched);
        assertThat(matchedActive.storyGrade()).isEqualTo(liveActive.storyGrade());
        assertThat(matchedActive.economy().treasuryCarry())
                .isEqualTo(liveActive.economy().treasuryCarry());
        assertThat(matchedActive.economy().terminalOutcome())
                .isEqualTo(liveActive.economy().terminalOutcome());
        assertThat(matchedActive.economy().diplomacy().contactedFactions())
                .isEqualTo(liveActive.economy().diplomacy().contactedFactions());
        assertThat(matchedActive.economy().bodies())
                .isEqualTo(liveActive.economy().bodies());
        assertThat(matchedActive.knownBodies()).isEqualTo(liveActive.knownBodies());

        CampaignDiagnostics liveDiag = live.campaignDiagnostics().orElseThrow();
        CampaignDiagnostics matchedDiag = matched.campaignDiagnostics().orElseThrow();
        assertThat(matchedDiag.randomState()).isEqualTo(liveDiag.randomState());
        assertThat(matchedDiag.gameplayDraws() - matchedDrawsStart)
                .isEqualTo(liveDiag.gameplayDraws() - liveDrawsStart);
        assertThat(matchedDiag.universe()).isEqualTo(liveDiag.universe());
        assertThat(matchedDiag.strategic()).isEqualTo(liveDiag.strategic());
    }

    static BodyEconomyView bodyView(CampaignView.Active active, String bodyId) {
        return active.economy().bodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing body " + bodyId));
    }

    private static ContactedFactionView contactedFaction(CampaignView.Active active, String factionId) {
        return active.economy().diplomacy().contactedFactions().stream()
                .filter(f -> factionId.equals(f.factionId()))
                .findFirst()
                .orElse(null);
    }

    private static PlaySession createSession(
            PlaythroughScenarioContext context,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage saveStorage,
            long loadEntropy) {
        if (context.mediaBinding() instanceof MediaBinding.AdmittedDirectory(Path root, PlaythroughMediaMode _)) {
            return context.createMediaSessionForRoot(
                    root, improvements, COMPLETE_RECIPE, campaignSeed, saveStorage, () -> loadEntropy);
        }
        return context.createSyntheticSession(improvements, campaignSeed, saveStorage);
    }
}
