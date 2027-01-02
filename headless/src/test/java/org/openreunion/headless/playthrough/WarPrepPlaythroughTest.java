package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.WarPrepLandmark;
import org.openreunion.headless.WarPrepPolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Tier 0 headless playthroughs for outbound war preparation across synthetic, Floppy, and Official English CD editions:
 * forward natural Hero One continuation through Jaanosian fall, Jade dock Radio analysis, Device reveal, University
 * training, Hyperspace Drive, Galleon, Satellite Carrier, Phoenix exploration, and staged Morgrul space combat; bounded
 * Galleon/Kall Talk 5 gift vs refusal, hyperdrive/pilot range refusals, FOR_ANALYSIS Starfighter force equipping, and
 * public-observation policy isolation.
 */
class WarPrepPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final String HOME = "amnesty.p5";
    private static final String PHOENIX = "phoenix";
    private static final String PHOENIX_3 = "phoenix.p3";
    private static final String PATHFINDER = "Pathfinder";
    private static final String VANGUARD = "Vanguard";
    private static final String ENVOY = "Envoy";
    private static final int BUDGET = 45_000;
    private static final long NATURAL_SEED = 808L;
    private static final long CONTROL_SEED = 971L;
    private static final long LOAD_ENTROPY = 404L;
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Ordinary Hero One New Game continues past distress into Jaanosian fall, Jade dock Radio, device reveal, Galleon/Carrier build, Phoenix exploration, staged space combat, and clean reload across Floppy, English CD, and synthetic control")
    void naturalFundedWarPrepThroughFallRadioGalleonAndPhoenixExploration() {
        var report = PlaythroughSuiteRunner.run(
                List.of(
                        naturalScenario(PlaythroughMediaMode.SYNTHETIC),
                        naturalScenario(PlaythroughMediaMode.DUAL_EDITION)),
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("war-prep-natural"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        long expectedPasses = MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION) ? 2 : 1;
        assertThat(report.passedCount()).isEqualTo(expectedPasses);
        assertThat(report.skippedCount()).isEqualTo(2 - expectedPasses);
    }

    @Test
    @DisplayName(
            "Bounded Galleon and Kall playthrough restores unanswered choices and the committed gift reply, equips FOR_ANALYSIS Starfighters, and settles staged space combat")
    void constructedGalleonKallContactGiftRefusalAndBoundedControls() throws IOException {
        NewGameSeed baseSeed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var report = PlaythroughSuiteRunner.run(
                List.of(
                        boundedControlsScenario(PlaythroughMediaMode.SYNTHETIC),
                        boundedControlsScenario(PlaythroughMediaMode.DUAL_EDITION)),
                CATALOGUE,
                baseSeed,
                tempDir.resolve("war-prep-controls"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        long expectedPasses = MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION) ? 2 : 1;
        assertThat(report.passedCount()).isEqualTo(expectedPasses);
        assertThat(report.skippedCount()).isEqualTo(2 - expectedPasses);
    }

    @Test
    @DisplayName(
            "WarPrepPolicy yields identical commands across distinct privileged seeds given equal public observations and reports unmet milestone on budget exhaustion")
    void warPrepPolicyPublicObservationIsolationAndBudgetReporting() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var first = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 111L, SaveStorage.unavailable());
        var second = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 999L, SaveStorage.unavailable());

        var policyA = new WarPrepPolicy();
        var policyB = new WarPrepPolicy();
        for (int step = 0; step < 9; step++) {
            assertThat(first.projection())
                    .usingRecursiveComparison()
                    .ignoringFields("sessionId", "campaign.campaignId")
                    .isEqualTo(second.projection());
            RunResult runA = policyA.advanceTo(first, WarPrepLandmark.PHOENIX_EXPLORED, 1);
            RunResult runB = policyB.advanceTo(second, WarPrepLandmark.PHOENIX_EXPLORED, 1);
            assertThat(runA.commands()).hasSize(1).containsExactlyElementsOf(runB.commands());
        }
        assertThat(first.campaignDiagnostics().orElseThrow().sampledDeadline())
                .isNotEqualTo(second.campaignDiagnostics().orElseThrow().sampledDeadline());

        var exhaustedSession = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), NATURAL_SEED, SaveStorage.unavailable());
        var exhaustedPolicy = new WarPrepPolicy();
        RunResult exhausted = exhaustedPolicy.advanceTo(exhaustedSession, WarPrepLandmark.PHOENIX_EXPLORED, 2);
        assertThat(exhausted.stopped()).isFalse();
        assertThat(exhausted.steps()).isEqualTo(2);
        assertThat(exhausted.detail()).contains("Step budget exhausted", "FIRST_HOUR", "HERO_SELECTION");
    }

    private static PlaythroughScenario naturalScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "war-prep-natural-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return "forward-natural Hero One through Jaanosian fall, Jade dock Radio, Hyperspace Drive, Galleon, Carrier, and Phoenix exploration ("
                        + WarPrepPolicy.POLICY_ID
                        + ")";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public long seed() {
                return NATURAL_SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws IOException {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    var floppy = new NaturalJourney(edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY));
                    var cd =
                            new NaturalJourney(edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD));
                    floppy.run();
                    cd.run();
                    assertThat(cd.observations)
                            .usingRecursiveComparison()
                            .ignoringFieldsMatchingRegexes(
                                    ".*(sessionId|mediaState|campaignId|lastCommandElapsedHours|saveRequestStatus|commandRoomHologramCue|commandRoomHologramVecOrdinal)")
                            .isEqualTo(floppy.observations);
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppy.steps + cd.steps,
                            floppy.observations.size() + cd.observations.size(),
                            "Natural war-prep journey matched public observations across Floppy and Official English CD");
                }
                var single = new NaturalJourney(context);
                single.run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this,
                        single.steps,
                        single.observations.size(),
                        "Natural war-prep journey settled all landmarks cleanly");
            }
        };
    }

    private static PlaythroughScenario boundedControlsScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "war-prep-controls-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return "bounded Galleon/Kall Talk 5 gift vs refusal, hyperdrive/pilot gates, Starfighter FOR_ANALYSIS equipping, and SPACE_COMBAT staging";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public long seed() {
                return CONTROL_SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws IOException {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    var floppy = new ControlsJourney(edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY));
                    var cd = new ControlsJourney(
                            edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD));
                    floppy.run();
                    cd.run();
                    assertThat(cd.observations)
                            .usingRecursiveComparison()
                            .ignoringFieldsMatchingRegexes(
                                    ".*(sessionId|mediaState|campaignId|lastCommandElapsedHours|saveRequestStatus|commandRoomHologramCue|commandRoomHologramVecOrdinal)")
                            .isEqualTo(floppy.observations);
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppy.steps + cd.steps,
                            floppy.observations.size() + cd.observations.size(),
                            "Bounded war-prep controls matched across Floppy and Official English CD");
                }
                var single = new ControlsJourney(context);
                single.run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this, single.steps, single.observations.size(), "Bounded war-prep controls passed cleanly");
            }
        };
    }

    private static PlaythroughScenarioContext edition(
            PlaythroughScenarioContext context, Path root, PlaythroughMediaMode mode) {
        Path work = context.createIsolatedDir(mode.name());
        return new PlaythroughScenarioContext(
                context.catalogue(),
                context.seed(),
                work,
                work.resolve("saves"),
                new MediaBinding.AdmittedDirectory(root, mode));
    }

    private static final class NaturalJourney {
        private final PlaythroughScenarioContext context;
        private final InMemorySaveStorage storage;
        private final ImprovementSelections improvements;
        private final PlaySession session;
        private final WarPrepPolicy policy = new WarPrepPolicy();
        private final List<SessionProjection> observations = new ArrayList<>();
        private int steps;
        private boolean sawNaturalSpaceCombat;

        NaturalJourney(PlaythroughScenarioContext context) {
            this.context = context;
            this.storage = new InMemorySaveStorage();
            this.improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
            this.session = createSession(context, improvements, NATURAL_SEED, storage);
        }

        void run() {
            reachHandlingCombat(WarPrepLandmark.JAANOSIAN_DISTRESS_ANSWERED);
            assertThat(knowledge(active(), "hunter")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(knowledge(active(), "laser-cannon")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(active().economy().fleets().groupKindPermissions()).containsExactly(true, true, false, false);
            observations.add(projection());

            pauseHandlingCombat(WarPrepLandmark.JAANOSIAN_FELL, a -> isLine(a, 11));
            assertThat(active().pendingNotice())
                    .isEqualTo(new PendingNoticeView.StoryMessageLine(
                            noticeIdOf(active().pendingNotice()), 11, "jaanosian"));
            pauseHandlingCombat(WarPrepLandmark.JAANOSIAN_FELL, p -> p.activeScreen() == NavigationScreen.ALIEN_SCENE);
            assertThat(active().economy().diplomacy().activeAlienScene()).isEqualTo(1);
            reachHandlingCombat(WarPrepLandmark.JAANOSIAN_FELL);
            assertThat(active().economy().diplomacy().contactedFactions())
                    .noneMatch(f -> "jaanosian".equals(f.factionId()));
            assertThat(active().economy().messages()).anyMatch(m -> line(m, 11) && "jaanosian".equals(m.subjectId()));
            assertThat(active().storyGrade()).isEqualTo(2);
            observations.add(projection());

            reachHandlingCombat(WarPrepLandmark.JADE_MORGRUL_CONTACTED);
            assertThat(knowledge(active(), "radio")).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
            observations.add(projection());

            reachHandlingCombat(WarPrepLandmark.DEVICE_REVEALED);
            assertThat(active().economy().research().deviceRevealed()).isTrue();
            assertThat(active().economy().messages()).anyMatch(m -> line(m, 30));
            observations.add(projection());

            reachHandlingCombat(WarPrepLandmark.GALLEON_AND_CARRIER_READY);
            var skills = active().economy().personnel().developerSkills();
            assertThat(skills.getOrDefault(ResearchDiscipline.MATHEMATICS, 0)).isGreaterThanOrEqualTo(5);
            assertThat(skills.getOrDefault(ResearchDiscipline.PHYSICS, 0)).isGreaterThanOrEqualTo(5);
            assertThat(skills.getOrDefault(ResearchDiscipline.ELECTRONICS, 0)).isGreaterThanOrEqualTo(4);
            assertThat(knowledge(active(), "hyperspace-drive")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(knowledge(active(), "galleon")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(knowledge(active(), "satellite-carrier")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(findFleet(active(), VANGUARD)).isPresent();
            assertThat(findFleet(active(), PATHFINDER))
                    .hasValueSatisfying(
                            f -> assertThat(f.hasFlightCapableShip()).isTrue());
            assertThat(active().economy().fleets().groupKindPermissions()).containsExactly(true, true, false, true);
            observations.add(projection());

            pauseHandlingCombat(WarPrepLandmark.PHOENIX_EXPLORED, a -> isLine(a, 34));
            pauseHandlingCombat(
                    WarPrepLandmark.PHOENIX_EXPLORED, p -> p.activeScreen() == NavigationScreen.ALIEN_SCENE);
            assertThat(active().economy().diplomacy().activeAlienScene()).isEqualTo(2);
            reachHandlingCombat(WarPrepLandmark.PHOENIX_EXPLORED);
            assertThat(active().economy().starMap().systemKnowledge().getOrDefault(PHOENIX, SystemKnowledge.HIDDEN))
                    .isEqualTo(SystemKnowledge.EXPLORED);
            assertThat(active().knownBodies())
                    .filteredOn(body -> PHOENIX.equals(body.systemId()))
                    .extracting(KnownBodyView::bodyId)
                    .containsExactlyInAnyOrder("phoenix.p2", "phoenix.p3", "phoenix.p3.m1", "phoenix.p3.m2");
            assertThat(findFleet(active(), PATHFINDER)).hasValueSatisfying(f -> {
                assertThat(f.targetSystemId()).isEqualTo(PHOENIX);
                assertThat(f.status()).isEqualTo(FleetStatus.ORBITING);
                assertThat(f.systemStarTarget()).isFalse();
            });
            assertThat(sawNaturalSpaceCombat)
                    .as("Expected Morgrul first-wave SPACE_COMBAT encounter on Home during post-Fall progression")
                    .isTrue();
            observations.add(projection());

            var postPhoenix = policy.copy();
            SaveCheckpoint.on(session, storage, context, "post-phoenix-explored")
                    .slot(1)
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> {
                        assertThat(a.economy()
                                        .starMap()
                                        .systemKnowledge()
                                        .getOrDefault(PHOENIX, SystemKnowledge.HIDDEN))
                                .isEqualTo(SystemKnowledge.EXPLORED);
                        assertThat(knowledge(a, "galleon")).isEqualTo(ResearchKnowledge.DONE);
                    })
                    .matchedContinuation((reference, restored) -> {
                        RunResult refExit = policy.advanceTo(reference, WarPrepLandmark.CLEAN_EXIT, BUDGET);
                        RunResult resExit = postPhoenix.advanceTo(restored, WarPrepLandmark.CLEAN_EXIT, BUDGET);
                        assertThat(refExit.stopped()).as(refExit.detail()).isTrue();
                        assertThat(resExit.stopped()).as(resExit.detail()).isTrue();
                        assertThat(restored.gateway().readProjection())
                                .usingRecursiveComparison()
                                .ignoringFields(
                                        "sessionId",
                                        "revision",
                                        "saveRequestStatus",
                                        "campaign.lastCommandElapsedHours",
                                        "campaign.economy.research.commandRoomHologramCue",
                                        "campaign.economy.research.commandRoomHologramVecOrdinal")
                                .isEqualTo(reference.gateway().readProjection());
                    })
                    .verify();
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
            observations.add(projection());
        }

        private void reachHandlingCombat(WarPrepLandmark landmark) {
            pauseHandlingCombat(landmark, _ -> false);
        }

        private void pauseHandlingCombat(WarPrepLandmark landmark, Predicate<SessionProjection> targetPause) {
            for (int guard = 0; guard < 16; guard++) {
                RunResult run = policy.advanceUntil(
                        session,
                        landmark,
                        p -> targetPause.test(p) || p.activeScreen() == NavigationScreen.SPACE_COMBAT,
                        BUDGET);
                steps += run.steps();
                assertThat(run.stopped()).as(run.detail()).isTrue();
                assertThat(run.projection().health()).isEqualTo(SessionHealth.HEALTHY);
                if (run.projection().activeScreen() == NavigationScreen.SPACE_COMBAT) {
                    verifyAndSettleSpaceCombat(guard + 5);
                    if (targetPause.test(projection())) {
                        return;
                    }
                    continue;
                }
                return;
            }
            throw new IllegalStateException("Exceeded SPACE_COMBAT handling iterations before " + landmark);
        }

        private void verifyAndSettleSpaceCombat(int slot) {
            sawNaturalSpaceCombat = true;
            CampaignView.Active atCombat = active();
            PendingSpaceEncounterView encounter =
                    atCombat.economy().spaceCombat().pendingEncounter();
            assertThat(encounter.active()).isTrue();
            assertThat(encounter.attackerFactionId()).isEqualTo("morgrul");
            assertThat(encounter.battleBodyId()).isEqualTo(HOME);

            String reqId = "combat-defer-" + slot;
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(slot, reqId));
            steps++;
            assertThat(projection().saveRequestStatus())
                    .isInstanceOfSatisfying(
                            SaveRequestStatus.Deferred.class,
                            d -> assertThat(d.requestId()).isEqualTo(reqId));
            assertThat(storage.hasSlot(new SaveSlot.ManualSlot(slot))).isFalse();

            SaveStorage.LoadResult rolling = storage.read(new SaveSlot.RollingSlot(), context.catalogue());
            assertThat(rolling).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
            CampaignSnapshot rollingSnap = ((SaveStorage.LoadResult.Loaded) rolling).snapshot();
            assertThat(rollingSnap.continuation()).isEqualTo(ContinuationKind.HOUR_READY);

            for (int t = 0; t < 400 && projection().activeScreen() == NavigationScreen.SPACE_COMBAT; t++) {
                CampaignPlaythroughStages.apply(session, new GameCommand.StepSpaceCombat(40));
                steps++;
            }
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            var resultView = active().economy().spaceCombat().result();
            assertThat(resultView.active()).isTrue();
            assertThat(resultView.playerWon()).isTrue();
            assertThat(resultView.retreated()).isFalse();
            assertThat(storage.hasSlot(new SaveSlot.ManualSlot(slot))).isFalse();

            CommandOutcome wrongEnd = CampaignPlaythroughStages.submitRaw(
                    session, new GameCommand.EndSpaceBattle(resultView.battleId() + 99, resultView.resultId()));
            steps++;
            assertThat(wrongEnd.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(wrongEnd.reason()).isEqualTo(RejectionReason.INVALID_TARGET);
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);

            CommandOutcome settled = CampaignPlaythroughStages.apply(
                    session, new GameCommand.EndSpaceBattle(resultView.battleId(), resultView.resultId()));
            steps++;
            assertThat(settled.status()).isEqualTo(CommandStatus.APPLIED);
            assertThat(settled.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(settled.projection().saveRequestStatus())
                    .isInstanceOfSatisfying(
                            SaveRequestStatus.Written.class,
                            w -> assertThat(w.requestId()).isEqualTo(reqId));
            assertThat(storage.hasSlot(new SaveSlot.ManualSlot(slot))).isTrue();
            observations.add(projection());
        }

        private CampaignView.Active active() {
            return CampaignPlaythroughStages.activeCampaign(session);
        }

        private SessionProjection projection() {
            return session.gateway().readProjection();
        }
    }

    private static final class ControlsJourney {
        private final PlaythroughScenarioContext context;
        private final InMemorySaveStorage storage;
        private final ImprovementSelections improvements;
        private final List<SessionProjection> observations = new ArrayList<>();
        private int steps;

        ControlsJourney(PlaythroughScenarioContext context) {
            this.context = context;
            this.storage = new InMemorySaveStorage();
            this.improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        }

        void run() throws IOException {
            verifyNoHyperdriveControlsAcrossKinds();
            verifyGalleonBuildPilotGatesAndKallBranches();
            verifyDeterministicSpaceCombatStaging();
        }

        private void verifyNoHyperdriveControlsAcrossKinds() throws IOException {
            NewGameSeed noHyperSeed = seedNoHyperdriveControls();
            PlaySession s = createSessionWithSeed(context, noHyperSeed, improvements, CONTROL_SEED, storage);
            startCustomCampaign(s);
            steps += 3;
            CampaignPlaythroughStages.hireCandidate(s, "thomas-dempsey");
            CampaignPlaythroughStages.hireCandidate(s, "jack-benson");
            steps += 6;
            unlockFleetKindsViaResearch(s, List.of("satellite-carrier", "transfer-ship", "hunter"));

            String carrierId =
                    createFleetAndAddUnit(s, "carrier", "GateCarrier", FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1);
            String armyId = createFleetAndAddUnit(s, "army", "GateArmy", FleetEquipmentCategory.SPACE_SHIPS, 0, 1);
            String tradeId = createFleetAndAddUnit(s, "trade", "GateTrade", FleetEquipmentCategory.TRADE_SHIPS, 0, 1);

            for (String fleetId : List.of(carrierId, armyId, tradeId)) {
                CampaignPlaythroughStages.apply(s, new GameCommand.OpenFleetControl());
                CampaignPlaythroughStages.apply(s, new GameCommand.SelectFleetGroup(fleetId));
                CampaignPlaythroughStages.apply(s, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
                CampaignPlaythroughStages.apply(s, new GameCommand.OpenDestinationPicker());
                CommandOutcome rejected = CampaignPlaythroughStages.submitRaw(
                        s, new GameCommand.OrderFleetInterstellarMove(fleetId, PHOENIX));
                steps += 5;
                assertThat(rejected.status()).isEqualTo(CommandStatus.REJECTED);
                assertThat(rejected.reason()).isEqualTo(RejectionReason.NO_HYPERDRIVE);
                CampaignPlaythroughStages.apply(s, new GameCommand.CancelDestinationPicker());
                CampaignPlaythroughStages.apply(s, new GameCommand.ReturnToCommandRoom());
                steps += 2;
            }
            observations.add(s.gateway().readProjection());
        }

        private void verifyGalleonBuildPilotGatesAndKallBranches() throws IOException {
            NewGameSeed galleonSeed = seedGalleonReadyWithMultiSystemMap();
            var controlStorage = new InMemorySaveStorage();
            PlaySession session =
                    createSessionWithSeed(context, galleonSeed, improvements, CONTROL_SEED, controlStorage);

            startCustomCampaign(session);
            steps += 3;
            CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
            CampaignPlaythroughStages.hireCandidate(session, "bruce-jordan");
            steps += 6;
            unlockFleetKindsViaResearch(session, List.of("transfer-ship", "hunter"));

            // Manufacture 1 Galleon on New Earth from real stocked resources.
            steps += CampaignPlaythroughStages.orderManufacturing(session, "galleon", 1);
            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    120,
                    a -> a.economy().homeItemStock().getOrDefault("galleon", 0) >= 1
                            && a.pendingNotice() instanceof PendingNoticeView.None,
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());

            // Docked Vanguard ARMY fleet awaits Kall's Starfighter gift; Envoy TRADE fleet carries Galleon.
            String vanguardId = createFleetWithoutUnits(session, "army", VANGUARD);
            String envoyId = createFleetAndAddUnit(session, "trade", ENVOY, FleetEquipmentCategory.TRADE_SHIPS, 0, 1);
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(envoyId));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenGroupComposition(false));
            CampaignPlaythroughStages.apply(
                    session, new GameCommand.AdjustGroupUnit(envoyId, FleetEquipmentCategory.TRADE_SHIPS, 3, 1));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(envoyId));
            steps += 6;

            // Grade 1 pilot bruce-jordan cannot jump to phoenix.
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
            CommandOutcome grade1Rej = CampaignPlaythroughStages.submitRaw(
                    session, new GameCommand.OrderFleetInterstellarMove(envoyId, PHOENIX));
            steps++;
            assertThat(grade1Rej.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(grade1Rej.reason()).isEqualTo(RejectionReason.PILOT_OUT_OF_RANGE);
            CampaignPlaythroughStages.apply(session, new GameCommand.CancelDestinationPicker());
            CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());

            // Grade 2 pilot jack-benson cannot reach Antares (system 4), but jumps to Phoenix (system 2).
            CampaignPlaythroughStages.hireCandidate(session, "jack-benson");
            steps += 3;
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
            CommandOutcome grade2Far = CampaignPlaythroughStages.submitRaw(
                    session, new GameCommand.OrderFleetInterstellarMove(envoyId, "antares"));
            steps++;
            assertThat(grade2Far.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(grade2Far.reason()).isEqualTo(RejectionReason.PILOT_OUT_OF_RANGE);
            CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetInterstellarMove(envoyId, PHOENIX));
            steps++;
            CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
            steps++;

            // Jump arrives at Phoenix and settles on Kall's world phoenix.p3, triggering FirstContact("kall").
            advanceWarPrepUntilKallContact(session, 400);
            CampaignView.Active atKallContact = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(atKallContact
                            .economy()
                            .starMap()
                            .systemKnowledge()
                            .getOrDefault(PHOENIX, SystemKnowledge.HIDDEN))
                    .isEqualTo(SystemKnowledge.EXPLORED);
            assertThat(findFleet(atKallContact, ENVOY)).hasValueSatisfying(f -> {
                assertThat(f.targetSystemId()).isEqualTo(PHOENIX);
                assertThat(f.targetBodyId()).isEqualTo(PHOENIX_3);
                assertThat(f.systemStarTarget()).isFalse();
            });
            observations.add(session.gateway().readProjection());

            PendingNoticeView fcNotice = atKallContact.pendingNotice();
            assertThat(fcNotice)
                    .isInstanceOfSatisfying(
                            PendingNoticeView.FirstContact.class,
                            fc -> assertThat(fc.factionId()).isEqualTo("kall"));
            CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(noticeIdOf(fcNotice)));
            steps++;

            CampaignView.Active atLine15 = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(atLine15.pendingNotice())
                    .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                        assertThat(line.lineNumber()).isEqualTo(15);
                        assertThat(line.subjectId()).isEqualTo("kall");
                    });
            assertThat(faction(atLine15, "kall").relation()).isEqualTo(FactionRelation.ALLIED);
            observations.add(session.gateway().readProjection());

            CampaignPlaythroughStages.apply(
                    session, new GameCommand.AcknowledgeNotice(noticeIdOf(atLine15.pendingNotice())));
            steps++;
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(CampaignPlaythroughStages.activeCampaign(session)
                            .economy()
                            .diplomacy()
                            .interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(5, 1, List.of(1), false, 0, 0));

            StoryClockState talk5Clocks = session.campaignDiagnostics()
                    .orElseThrow()
                    .strategic()
                    .economy()
                    .storyClocks();
            assertThat(talk5Clocks.kallFirstClockTimer()).isBetween(1500, 1999);
            assertThat(controlStorage.read(new SaveSlot.RollingSlot(), context.catalogue()))
                    .isInstanceOfSatisfying(SaveStorage.LoadResult.Loaded.class, loaded -> {
                        assertThat(loaded.snapshot().continuation()).isEqualTo(ContinuationKind.HOUR_READY);
                        assertThat(loaded.snapshot().activeScreen()).isEqualTo("COMMAND_ROOM");
                    });
            var rollingSlot = new SaveSlot.RollingSlot();
            byte[] preTalkRollingSave = controlStorage.rawBytes(rollingSlot).orElseThrow();

            // Save at Talk 5 Menu 1: freshEntropy exercises q5 Refusal; main/matched exercises q4 Gift!
            SaveCheckpoint.on(session, controlStorage, context, "talk5-menu1")
                    .slot(3)
                    .inInteraction()
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> {
                        assertThat(a.economy().diplomacy().interaction())
                                .isEqualTo(new ActiveInteractionView.AlienTalk(5, 1, List.of(1), false, 0, 0));
                        assertThat(knowledge(a, "starfighter")).isEqualTo(ResearchKnowledge.UNKNOWN);
                    })
                    .freshEntropy(this::verifyTalk5RefusalBranch)
                    .matchedContinuation((reference, restored) -> {
                        answerTalk5Gift(reference);
                        answerTalk5Gift(restored);
                        assertThat(CampaignPlaythroughStages.activeCampaign(restored))
                                .usingRecursiveComparison()
                                .ignoringFields(
                                        "campaignId",
                                        "lastCommandElapsedHours",
                                        "economy.research.commandRoomHologramCue",
                                        "economy.research.commandRoomHologramVecOrdinal")
                                .isEqualTo(CampaignPlaythroughStages.activeCampaign(reference));
                    })
                    .verify();

            SaveCheckpoint.on(session, controlStorage, context, "kall-gift-reply")
                    .slot(4)
                    .inInteraction()
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(this::assertLockedKallGift)
                    .matchedContinuation((reference, restored) -> {
                        acknowledgeKallGift(reference, talk5Clocks);
                        acknowledgeKallGift(restored, talk5Clocks);
                    })
                    .freshEntropy(restored -> acknowledgeKallGift(restored, talk5Clocks))
                    .verify();
            assertThat(controlStorage.rawBytes(rollingSlot).orElseThrow()).isEqualTo(preTalkRollingSave);

            observations.add(session.gateway().readProjection());

            // Assign FOR_ANALYSIS Starfighters into both mobile ARMY group (Vanguard) and New Earth Local Force!
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(vanguardId));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenGroupComposition(false));
            CampaignPlaythroughStages.apply(
                    session, new GameCommand.AdjustGroupUnit(vanguardId, FleetEquipmentCategory.SPACE_SHIPS, 1, 2));
            CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenColonySurface());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenPlanetForces());
            String homeLocalId = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .fleets()
                    .selectedPlanetForceId();
            CampaignPlaythroughStages.apply(
                    session, new GameCommand.AdjustGroupUnit(homeLocalId, FleetEquipmentCategory.SPACE_SHIPS, 1, 1));
            CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
            steps += 9;

            CampaignView.Active afterEquip = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(afterEquip.economy().homeItemStock().getOrDefault("starfighter", 0))
                    .isEqualTo(7);
            assertThat(findFleet(afterEquip, VANGUARD))
                    .hasValueSatisfying(
                            f -> assertThat(f.hasFlightCapableShip()).isTrue());
            observations.add(session.gateway().readProjection());
        }

        private void verifyTalk5RefusalBranch(PlaySession restored) {
            CampaignPlaythroughStages.apply(restored, new GameCommand.AnswerAlienTalk(1));
            CampaignPlaythroughStages.apply(restored, new GameCommand.AcknowledgeAlienTalkReply());
            CampaignPlaythroughStages.apply(restored, new GameCommand.AnswerAlienTalk(2));
            CampaignPlaythroughStages.apply(restored, new GameCommand.AcknowledgeAlienTalkReply());
            assertThat(CampaignPlaythroughStages.activeCampaign(restored)
                            .economy()
                            .diplomacy()
                            .interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(5, 4, List.of(4, 5), false, 0, 0));
            CampaignPlaythroughStages.apply(restored, new GameCommand.AnswerAlienTalk(5));
            CampaignPlaythroughStages.apply(restored, new GameCommand.AcknowledgeAlienTalkReply());

            assertThat(restored.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            CampaignView.Active afterRefusal = CampaignPlaythroughStages.activeCampaign(restored);
            assertThat(faction(afterRefusal, "kall").relation()).isEqualTo(FactionRelation.ALLIED);
            assertThat(knowledge(afterRefusal, "starfighter")).isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(afterRefusal.economy().homeItemStock().getOrDefault("starfighter", 0))
                    .isZero();
            assertThat(restored.campaignDiagnostics()
                            .orElseThrow()
                            .strategic()
                            .economy()
                            .storyClocks()
                            .kallFirstClockTimer())
                    .isPositive();
        }

        private void answerTalk5Gift(PlaySession target) {
            CampaignPlaythroughStages.apply(target, new GameCommand.AnswerAlienTalk(1));
            CampaignPlaythroughStages.apply(target, new GameCommand.AcknowledgeAlienTalkReply());
            CampaignPlaythroughStages.apply(target, new GameCommand.AnswerAlienTalk(2));
            CampaignPlaythroughStages.apply(target, new GameCommand.AcknowledgeAlienTalkReply());
            CampaignPlaythroughStages.apply(target, new GameCommand.AnswerAlienTalk(4));
        }

        private void acknowledgeKallGift(PlaySession target, StoryClockState entryClocks) {
            CampaignDiagnostics before = target.campaignDiagnostics().orElseThrow();
            assertThat(before.strategic().economy().storyClocks()).isEqualTo(entryClocks);
            assertThat(target.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertLockedKallGift(CampaignPlaythroughStages.activeCampaign(target));
            CommandOutcome duplicateAnswer =
                    CampaignPlaythroughStages.submitRaw(target, new GameCommand.AnswerAlienTalk(4));
            assertThat(duplicateAnswer.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(duplicateAnswer.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            assertLockedKallGift(CampaignPlaythroughStages.activeCampaign(target));
            CampaignPlaythroughStages.apply(target, new GameCommand.AcknowledgeAlienTalkReply());
            assertThat(target.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(CampaignPlaythroughStages.submitRaw(target, new GameCommand.AcknowledgeAlienTalkReply())
                            .status())
                    .isEqualTo(CommandStatus.REJECTED);
            CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(target);
            assertThat(active.economy().diplomacy().interaction()).isInstanceOf(ActiveInteractionView.None.class);
            assertKallGift(active);
            CampaignDiagnostics after = target.campaignDiagnostics().orElseThrow();
            assertThat(after.strategic().economy().storyClocks()).isEqualTo(entryClocks);
            assertThat(after.randomState()).isEqualTo(before.randomState());
        }

        private void assertLockedKallGift(CampaignView.Active active) {
            assertThat(active.economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(5, 4, List.of(4, 5), true, 5, 0));
            assertKallGift(active);
        }

        private void assertKallGift(CampaignView.Active active) {
            assertThat(active.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            assertThat(faction(active, "kall").relation()).isEqualTo(FactionRelation.ALLIED);
            assertThat(knowledge(active, "starfighter")).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
            assertThat(active.economy().homeItemStock().getOrDefault("starfighter", 0))
                    .isEqualTo(10);
        }

        private void verifyDeterministicSpaceCombatStaging() throws IOException {
            NewGameSeed attackSeed = seedMorgrulAttackControl();
            PlaySession combatSession = createSessionWithSeed(context, attackSeed, improvements, CONTROL_SEED, storage);
            CampaignPlaythroughStages.startNewCampaign(combatSession, HeroId.HERO_ONE);
            steps += 3;

            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    combatSession,
                    6,
                    a -> a.pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                            && "FOREIGN_ATTACK".equals(alert.kind()),
                    (n, _) ->
                            n instanceof PendingNoticeView.CampaignAlert alert && "FOREIGN_ATTACK".equals(alert.kind())
                                    ? Decision.STOP_AT_NOTICE
                                    : Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            PendingNoticeView attackNotice =
                    CampaignPlaythroughStages.activeCampaign(combatSession).pendingNotice();
            CampaignPlaythroughStages.apply(combatSession, new GameCommand.AcknowledgeNotice(noticeIdOf(attackNotice)));
            steps++;

            assertThat(combatSession.gateway().readProjection().activeScreen())
                    .isEqualTo(NavigationScreen.SPACE_COMBAT);
            PendingSpaceEncounterView encounter = CampaignPlaythroughStages.activeCampaign(combatSession)
                    .economy()
                    .spaceCombat()
                    .pendingEncounter();
            assertThat(encounter.active()).isTrue();
            assertThat(encounter.attackerFactionId()).isEqualTo("morgrul");
            assertThat(encounter.battleBodyId()).isEqualTo(HOME);

            CommandOutcome retreat =
                    CampaignPlaythroughStages.apply(combatSession, new GameCommand.RetreatFromSpaceCombat());
            steps++;
            assertThat(retreat.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            var retreatResult = CampaignPlaythroughStages.activeCampaign(combatSession)
                    .economy()
                    .spaceCombat()
                    .result();
            assertThat(retreatResult.active()).isTrue();
            assertThat(retreatResult.retreated()).isTrue();
            assertThat(retreatResult.playerWon()).isFalse();
            assertThat(retreatResult.groundHandoff()).isTrue();

            CampaignPlaythroughStages.apply(combatSession, new GameCommand.RequestSave(4, "combat-control-save"));
            steps++;
            assertThat(combatSession.gateway().readProjection().saveRequestStatus())
                    .isInstanceOfSatisfying(
                            SaveRequestStatus.Deferred.class,
                            d -> assertThat(d.requestId()).isEqualTo("combat-control-save"));

            CommandOutcome settled = CampaignPlaythroughStages.apply(
                    combatSession, new GameCommand.EndSpaceBattle(retreatResult.battleId(), retreatResult.resultId()));
            steps++;
            assertThat(settled.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
            assertThat(CampaignPlaythroughStages.activeCampaign(combatSession)
                            .economy()
                            .groundCombat()
                            .pendingAssignment()
                            .active())
                    .isTrue();
            assertThat(settled.projection().saveRequestStatus())
                    .isInstanceOfSatisfying(
                            SaveRequestStatus.Deferred.class,
                            d -> assertThat(d.requestId()).isEqualTo("combat-control-save"));
            observations.add(combatSession.gateway().readProjection());
        }

        private static void startCustomCampaign(PlaySession target) {
            CampaignPlaythroughStages.apply(target, new GameCommand.OpenNewGameSetup());
            CampaignPlaythroughStages.apply(target, new GameCommand.AdvanceFromNewGameSetup());
            CommandOutcome started =
                    CampaignPlaythroughStages.apply(target, new GameCommand.SelectHero(HeroId.HERO_ONE));
            assertThat(started.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(started.projection().campaignCreated()).isTrue();
        }

        private void unlockFleetKindsViaResearch(PlaySession target, List<String> inventionIds) {
            for (String id : inventionIds) {
                steps += CampaignPlaythroughStages.startResearch(target, id);
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        target,
                        10,
                        a -> knowledge(a, id) == ResearchKnowledge.DONE
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
            }
        }

        private String createFleetAndAddUnit(
                PlaySession session,
                String targetKind,
                String name,
                FleetEquipmentCategory category,
                int slot,
                int delta) {
            String fleetId = createFleetWithoutUnits(session, targetKind, name);
            CampaignPlaythroughStages.apply(session, new GameCommand.AdjustGroupUnit(fleetId, category, slot, delta));
            CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
            steps += 2;
            return fleetId;
        }

        private String createFleetWithoutUnits(PlaySession session, String targetKind, String name) {
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenShipInfo());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewFleetEditor());
            steps += 2;
            for (int i = 0; i < 4; i++) {
                String currentKind = switch (CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .fleets()
                        .newFleetEditor()) {
                    case NewFleetEditorView.Open open -> open.kind().key();
                    case NewFleetEditorView.None _ -> throw new IllegalStateException("Expected open NewFleetEditor");
                };
                if (targetKind.equals(currentKind)) {
                    break;
                }
                CampaignPlaythroughStages.apply(session, new GameCommand.CycleNewFleetEditorKind());
                steps++;
            }
            CampaignPlaythroughStages.apply(session, new GameCommand.SetNewFleetEditorName(name));
            CampaignPlaythroughStages.apply(session, new GameCommand.CommitNewFleetGroup());
            steps += 2;
            return CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .fleets()
                    .selectedMobileFleetId();
        }

        private void advanceWarPrepUntilKallContact(PlaySession session, int maxHours) {
            for (int iter = 0; iter < maxHours; iter++) {
                SessionProjection proj = session.gateway().readProjection();
                CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
                if (proj.activeScreen() == NavigationScreen.ALIEN_SCENE) {
                    CampaignPlaythroughStages.apply(session, new GameCommand.DismissAlienScene());
                    steps++;
                    continue;
                }
                if (active.pendingNotice() instanceof PendingNoticeView.FirstContact fc
                        && "kall".equals(fc.factionId())) {
                    return;
                }
                if (!(active.pendingNotice() instanceof PendingNoticeView.None)) {
                    if (active.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt prompt) {
                        CampaignPlaythroughStages.apply(
                                session,
                                new GameCommand.AcknowledgeDiscoveryNaming(prompt.noticeId(), prompt.currentName()));
                    } else {
                        CampaignPlaythroughStages.apply(
                                session, new GameCommand.AcknowledgeNotice(noticeIdOf(active.pendingNotice())));
                    }
                    steps++;
                    continue;
                }
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        maxHours,
                        a -> !(a.pendingNotice() instanceof PendingNoticeView.None)
                                || session.gateway().readProjection().activeScreen() == NavigationScreen.ALIEN_SCENE,
                        (_, _) -> Decision.STOP_AT_NOTICE,
                        new ArrayList<>());
            }
            assertThat(CampaignPlaythroughStages.activeCampaign(session).pendingNotice())
                    .isInstanceOf(PendingNoticeView.FirstContact.class);
        }
    }

    private static PlaySession createSession(
            PlaythroughScenarioContext context,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage storage) {
        if (context.mediaBinding() instanceof MediaBinding.Synthetic) {
            return PlaySession.forSyntheticTesting(
                    context.catalogue(), context.seed(), improvements, campaignSeed, storage);
        }
        return context.createMediaSession(improvements, RECIPE, campaignSeed, storage, () -> LOAD_ENTROPY);
    }

    private static PlaySession createSessionWithSeed(
            PlaythroughScenarioContext context,
            NewGameSeed customSeed,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage storage) {
        if (context.mediaBinding() instanceof MediaBinding.AdmittedDirectory(Path root, PlaythroughMediaMode _)) {
            return PlaySession.forMediaTesting(
                    context.catalogue(),
                    customSeed,
                    ApplicationPreferences.defaults()
                            .withDefaultImprovements(improvements)
                            .withMediaDirectory(root),
                    RECIPE,
                    campaignSeed,
                    storage,
                    () -> LOAD_ENTROPY);
        }
        return PlaySession.forSyntheticTesting(context.catalogue(), customSeed, improvements, campaignSeed, storage);
    }

    private static NewGameSeed seedNoHyperdriveControls() throws IOException {
        String raw = loadStandardJson();
        String patched = replaceRequired(raw, "\"credits\": 120000,", "\"credits\": 500000,");
        patched = setInventionKnowledge(patched, "transfer-ship", "available", 10000, 1);
        patched = setInventionKnowledge(patched, "satellite-carrier", "available", 10000, 1);
        patched = setInventionKnowledge(patched, "hunter", "available", 10000, 1);
        patched = setInventionKnowledge(patched, "laser-cannon", "done", 10000, 0);
        patched = setHomeItemStock(patched, true, true, true);
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static NewGameSeed seedGalleonReadyWithMultiSystemMap() throws IOException {
        String raw = loadStandardJson();
        String patched = replaceRequired(raw, "\"credits\": 120000,", "\"credits\": 500000,");
        patched = replaceRequired(
                patched,
                "\"mirach\": \"hidden\",\\s*\"antares\": \"hidden\",",
                "\"mirach\": \"discovered\",\n        \"antares\": \"discovered\",");
        patched = replaceRequired(
                patched,
                "\"homeOres\": \\{\\s*\"detoxin\": 0,\\s*\"energon\": 0,\\s*\"kremir\": 0,\\s*\"lepitium\": 0,\\s*\"raenium\": 0,\\s*\"texon\": 0\\s*\\}",
                "\"homeOres\": {\n"
                        + "        \"detoxin\": 30000,\n"
                        + "        \"energon\": 30000,\n"
                        + "        \"kremir\": 30000,\n"
                        + "        \"lepitium\": 30000,\n"
                        + "        \"raenium\": 10000,\n"
                        + "        \"texon\": 10000\n"
                        + "      }");
        patched = setInventionKnowledge(patched, "transfer-ship", "available", 10000, 1);
        patched = setInventionKnowledge(patched, "satellite-carrier", "done", 10000, 0);
        patched = setInventionKnowledge(patched, "hunter", "available", 10000, 1);
        patched = setInventionKnowledge(patched, "laser-cannon", "done", 10000, 0);
        patched = setInventionKnowledge(patched, "galleon", "done", 10000, 0);
        patched = setHomeItemStock(patched, false, true, false);
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static String setHomeItemStock(
            String json, boolean addSatelliteCarrier, boolean addTransferShip, boolean addHunter) {
        return replaceRequired(
                json,
                "\"items\": \\{\\s*\"miner-droid\": 1,\\s*\"satellite\": 0,\\s*\"satellite-carrier\": 0,\\s*\"miner-station\": 0,\\s*\"transfer-ship\": 0,\\s*\"trade-ship\": 0,\\s*\"hunter\": 0,",
                ("\"items\": {\n"
                                + "        \"miner-droid\": 1,\n"
                                + "        \"satellite\": 0,\n"
                                + "        \"satellite-carrier\": %d,\n"
                                + "        \"miner-station\": 0,\n"
                                + "        \"transfer-ship\": %d,\n"
                                + "        \"trade-ship\": 0,\n"
                                + "        \"hunter\": %d,")
                        .formatted(addSatelliteCarrier ? 1 : 0, addTransferShip ? 1 : 0, addHunter ? 1 : 0));
    }

    private static NewGameSeed seedMorgrulAttackControl() throws IOException {
        String raw = loadStandardJson();
        String patched = replaceRequired(
                raw,
                "(\"faction\": \"morgrul\",\\s*\"mission\": \"assault\",\\s*\"activity\": \"stationed\",\\s*\"nextMission\": )\"none\"(,[^\\}]*\"timer\": )0(,[^\\}]*\"units\": \\{[^\\}]*\\},\\s*\"location\": )\"mirach\\.p3\"",
                "$1\"assault\"$22$3\"amnesty.p5\"");
        String homeUnitsTarget = """
                          "body": "amnesty.p5",
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 0,
                """;
        String homeUnitsReplacement = """
                          "body": "amnesty.p5",
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                """;
        assertThat(patched).contains(homeUnitsTarget);
        patched = patched.replace(homeUnitsTarget, homeUnitsReplacement);
        String homeWeaponsTarget = """
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                            "starfighter": 0,
                            "destroyer": 0,
                            "cruiser": 0,
                            "trooper": 0,
                            "battle-tank": 0,
                            "aircraft": 0,
                            "missile-launcher": 0
                          },
                          "weapons": {
                            "hunter": [0, 0, 0, 0],
                """;
        String homeWeaponsReplacement = """
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                            "starfighter": 0,
                            "destroyer": 0,
                            "cruiser": 0,
                            "trooper": 0,
                            "battle-tank": 0,
                            "aircraft": 0,
                            "missile-launcher": 0
                          },
                          "weapons": {
                            "hunter": [40, 0, 0, 0],
                """;
        assertThat(patched).contains(homeWeaponsTarget);
        patched = patched.replace(homeWeaponsTarget, homeWeaponsReplacement);
        String morgrulRelTarget = """
                          "id": "morgrul",
                          "currentHome": "mirach.p3",
                          "alive": true,
                          "relation": "uncontacted",
                """;
        String morgrulRelReplacement = """
                          "id": "morgrul",
                          "currentHome": "mirach.p3",
                          "alive": true,
                          "relation": "hostile",
                """;
        assertThat(patched).contains(morgrulRelTarget);
        patched = patched.replace(morgrulRelTarget, morgrulRelReplacement);
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static String setInventionKnowledge(String json, String id, String knowledge, int oldWork, int newWork) {
        String withKnowledge = replaceRequired(
                json, "(\"id\": \"" + id + "\",\\s*\"knowledge\": \")unknown\"", "$1" + knowledge + "\"");
        return replaceRequired(withKnowledge, "\"" + id + "\": " + oldWork + ",", "\"" + id + "\": " + newWork + ",");
    }

    private static String loadStandardJson() throws IOException {
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String replaceRequired(String input, String regex, String replacement) {
        String out = input.replaceFirst(regex, replacement);
        if (Objects.equals(input, out)) {
            throw new IllegalStateException("Expected regex to match seed JSON: " + regex);
        }
        return out;
    }

    private static ContactedFactionView faction(CampaignView.Active active, String id) {
        return active.economy().diplomacy().contactedFactions().stream()
                .filter(f -> id.equals(f.factionId()))
                .findFirst()
                .orElseThrow();
    }

    private static ResearchKnowledge knowledge(CampaignView.Active active, String inventionId) {
        return CampaignPlaythroughStages.findResearch(active, inventionId).knowledge();
    }

    private static Optional<PlayerFleetView> findFleet(CampaignView.Active active, String name) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> name.equals(f.name()))
                .findFirst();
    }

    private static boolean isLine(SessionProjection projection, int number) {
        return projection.campaign() instanceof CampaignView.Active active
                && active.pendingNotice() instanceof PendingNoticeView.StoryMessageLine line
                && line.lineNumber() == number;
    }

    private static boolean line(MessageLogEntryView message, int number) {
        return "MESSAGE_LINE".equals(message.kind()) && message.messageLine() == number;
    }

    private static String noticeIdOf(PendingNoticeView pn) {
        return switch (pn) {
            case PendingNoticeView.IdeaReady n -> n.noticeId();
            case PendingNoticeView.CourseCompleted n -> n.noticeId();
            case PendingNoticeView.CivilNotice n -> n.noticeId();
            case PendingNoticeView.DiscoveryPrompt n -> n.noticeId();
            case PendingNoticeView.LocalJobReturned n -> n.noticeId();
            case PendingNoticeView.ResearchCompleted n -> n.noticeId();
            case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
            case PendingNoticeView.MoonExploration n -> n.noticeId();
            case PendingNoticeView.ReconNotice n -> n.noticeId();
            case PendingNoticeView.SatelliteTheft n -> n.noticeId();
            case PendingNoticeView.FirstContact n -> n.noticeId();
            case PendingNoticeView.StoryMessageLine n -> n.noticeId();
            case PendingNoticeView.ColonyFounded n -> n.noticeId();
            case PendingNoticeView.CampaignAlert n -> n.noticeId();
            case PendingNoticeView.None _ -> "";
        };
    }
}
