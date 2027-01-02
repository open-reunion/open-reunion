package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.GroundDefenceLandmark;
import org.openreunion.headless.GroundDefencePolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.BattleSide;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.GroundCombatView.GroundSlotView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Tier 0 headless playthroughs extending the funded continuous Hero One campaign through Mirach orbital clearance,
 * tactical ground combat, Morgrul elimination, and settlement across Floppy, Official English CD, and synthetic
 * control, paired with separated bounded control tests for slot caps, targetless stop-pursuit, both-empty immediate
 * settlement, pre-END casualty booking, terminal home defeat, closed-schema defensive guards, deferred saves, and fault
 * recovery.
 */
class GroundDefencePlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();
    private static final long CAMPAIGN_SEED = 808L;
    private static final long CONTROL_SEED = 61_409L;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Continuing Hero One campaign assaults Mirach 3, adjusts ground slots, conquers Morgrul into stage 5 settlement with zero-capacity garrison force, and matches across Floppy, English CD, and synthetic control")
    void naturalFundedGroundDefenceConquestSettlementAndReload() {
        var scenarios = new ArrayList<PlaythroughScenario>();
        scenarios.add(naturalScenario(PlaythroughMediaMode.SYNTHETIC));
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION)) {
            scenarios.add(naturalScenario(PlaythroughMediaMode.DUAL_EDITION));
        }
        var report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("ground-defence-natural"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
    }

    @Test
    @DisplayName(
            "GroundDefencePolicy emits identical command streams across distinct privileged RNG seeds on matching public projections and reports unmet landmark on tight step budget")
    void policyDeterminismAndStepBudgetExhaustion() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var contextA = new PlaythroughScenarioContext(
                CATALOGUE, seed, tempDir.resolve("det-a"), tempDir.resolve("saves-a"), new MediaBinding.Synthetic());
        var contextB = new PlaythroughScenarioContext(
                CATALOGUE, seed, tempDir.resolve("det-b"), tempDir.resolve("saves-b"), new MediaBinding.Synthetic());
        var improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);

        PlaySession sessionA = contextA.createSyntheticSession(improvements, 101L, new InMemorySaveStorage());
        PlaySession sessionB = contextB.createSyntheticSession(improvements, 909L, new InMemorySaveStorage());
        CampaignPlaythroughStages.startNewCampaign(sessionA, HeroId.HERO_ONE);
        CampaignPlaythroughStages.startNewCampaign(sessionB, HeroId.HERO_ONE);

        var policyA = new GroundDefencePolicy();
        var policyB = policyA.copy();
        RunResult runA = policyA.advanceUntil(
                sessionA,
                GroundDefenceLandmark.OFFENSIVE_ASSAULT_READY,
                p -> p.campaign() instanceof CampaignView.Active active && active.elapsedHours() >= 48,
                2_000);
        RunResult runB = policyB.advanceUntil(
                sessionB,
                GroundDefenceLandmark.OFFENSIVE_ASSAULT_READY,
                p -> p.campaign() instanceof CampaignView.Active active && active.elapsedHours() >= 48,
                2_000);
        assertThat(runA.stopped())
                .withFailMessage("Policy A failed: %s", runA.detail())
                .isTrue();
        assertThat(runB.stopped())
                .withFailMessage("Policy B failed: %s", runB.detail())
                .isTrue();
        assertThat(runA.commands()).isEqualTo(runB.commands());

        var exhaustContext = new PlaythroughScenarioContext(
                CATALOGUE,
                seed,
                tempDir.resolve("det-exhaust"),
                tempDir.resolve("saves-exhaust"),
                new MediaBinding.Synthetic());
        PlaySession shortSession = exhaustContext.createSyntheticSession(improvements, 303L, new InMemorySaveStorage());
        CampaignPlaythroughStages.startNewCampaign(shortSession, HeroId.HERO_ONE);
        RunResult exhausted =
                new GroundDefencePolicy().advanceTo(shortSession, GroundDefenceLandmark.MORGRUL_CONQUERED, 6);
        assertThat(exhausted.stopped()).isFalse();
        assertThat(exhausted.detail()).contains("Step budget exhausted");
    }

    @Test
    @DisplayName(
            "Bounded ground controls verify 20-slot cap and reserve arithmetic, targetless stop-pursuit, both-empty immediate settlement without extra draws, pre-END 4th weapon preservation, duplicate END rejection, offensive cancel guard, terminal home defeat, closed-schema non-home defensive rejection, deferred saves, and fault containment")
    void
            boundedGroundControlsAcrossSlotsTargetlessPursuitBothEmptyPreEndCasualtiesDefeatNonHomeDefenceGuardDeferredSaveAndFaultContainment()
                    throws IOException {
        var scenarios = new ArrayList<PlaythroughScenario>();
        scenarios.add(controlsScenario(PlaythroughMediaMode.SYNTHETIC));
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION)) {
            scenarios.add(controlsScenario(PlaythroughMediaMode.DUAL_EDITION));
        }
        var report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("ground-defence-controls"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
    }

    private static PlaythroughScenario naturalScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "ground-defence-natural-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public String description() {
                return "Natural funded ground defence conquest and settlement (" + mode + ")";
            }

            @Override
            public long seed() {
                return CAMPAIGN_SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws IOException {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    int floppySteps =
                            new NaturalJourney(edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY)).run();
                    int cdSteps = new NaturalJourney(
                                    edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD))
                            .run();
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppySteps + cdSteps,
                            2,
                            "Floppy (" + floppySteps + " cmds) & CD (" + cdSteps + " cmds) conquered Morgrul cleanly");
                }
                int steps = new NaturalJourney(context).run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 2, "Synthetic campaign conquered Morgrul cleanly");
            }
        };
    }

    private static PlaythroughScenario controlsScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "ground-defence-controls-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public String description() {
                return "Bounded ground defence controls (" + mode + ")";
            }

            @Override
            public long seed() {
                return CONTROL_SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws IOException {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    int floppySteps =
                            new ControlsJourney(edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY)).run();
                    int cdSteps = new ControlsJourney(
                                    edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD))
                            .run();
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppySteps + cdSteps,
                            4,
                            "Floppy (" + floppySteps + ") & CD (" + cdSteps + ") ground controls passed");
                }
                int steps = new ControlsJourney(context).run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 4, "Synthetic ground defence bounded controls passed");
            }
        };
    }

    private static PlaythroughScenarioContext edition(
            PlaythroughScenarioContext context, Path root, PlaythroughMediaMode mode) {
        return new PlaythroughScenarioContext(
                context.catalogue(),
                context.seed(),
                context.createIsolatedDir(mode.name().toLowerCase(Locale.ROOT)),
                context.saveDir().resolve(mode.name().toLowerCase(Locale.ROOT)),
                new MediaBinding.AdmittedDirectory(root, mode));
    }

    private static final class NaturalJourney {
        private final PlaythroughScenarioContext context;
        private final InMemorySaveStorage storage;
        private final ImprovementSelections improvements;

        NaturalJourney(PlaythroughScenarioContext context) {
            this.context = Objects.requireNonNull(context);
            this.storage = new InMemorySaveStorage();
            this.improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        }

        int run() {
            PlaySession session = createSession(context, improvements, CAMPAIGN_SEED, storage, 111L);
            CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
            int commands = 3;

            var policy = new GroundDefencePolicy();
            RunResult staged = policy.advanceTo(session, GroundDefenceLandmark.OFFENSIVE_ASSAULT_READY, 120_000);
            commands += staged.commands().size();
            assertThat(staged.stopped())
                    .withFailMessage("Offensive staging failed: %s", staged.detail())
                    .isTrue();
            SaveCheckpoint.on(session, storage, context, "pre-assault-mirach3")
                    .slot(2)
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> assertThat(a.economy().bodies().stream()
                                    .filter(b -> "mirach.p3".equals(b.bodyId()))
                                    .findFirst()
                                    .orElseThrow()
                                    .ownedByPlayer())
                            .isFalse())
                    .verify();

            // Advance into GROUND_ASSIGNMENT via InitiateGroundAssault -> Space Combat -> EndSpaceBattle and verify
            // interactive offensive slot adjustment commands before fighting ground battle.
            RunResult atAssign = policy.advanceUntil(
                    session,
                    GroundDefenceLandmark.MORGRUL_CONQUERED,
                    p -> p.activeScreen() == NavigationScreen.GROUND_ASSIGNMENT,
                    3_000);
            commands += atAssign.commands().size();
            assertThat(atAssign.stopped())
                    .withFailMessage("Failed reaching GROUND_ASSIGNMENT: %s", atAssign.detail())
                    .isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
            assertThat(session.projection().legalNextCommands()).contains("cancelGroundAttack");
            PendingGroundAssignmentView assign = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .groundCombat()
                    .pendingAssignment();
            assertThat(assign.active()).isTrue();
            assertThat(assign.playerAttack()).isTrue();
            assertThat(assign.battleBodyId()).isEqualTo("mirach.p3");

            GroundSlotView firstSlot = assign.attackerSlots().getFirst();
            int initialSlots = assign.attackerSlots().size();
            int initialCount = firstSlot.count();
            CampaignPlaythroughStages.apply(session, new GameCommand.AdjustGroundUnitSlot(firstSlot.slotIndex(), -1));
            CampaignPlaythroughStages.apply(session, new GameCommand.AssignGroundUnitSlot(firstSlot.unitType()));
            PendingGroundAssignmentView afterAssign = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .groundCombat()
                    .pendingAssignment();
            assertThat(afterAssign.attackerSlots()).hasSize(initialSlots + 1);
            int addedSlotIdx = afterAssign.attackerSlots().getLast().slotIndex();
            CampaignPlaythroughStages.apply(session, new GameCommand.RemoveGroundUnitSlot(addedSlotIdx));
            CampaignPlaythroughStages.apply(session, new GameCommand.AdjustGroundUnitSlot(firstSlot.slotIndex(), 1));
            assertThat(CampaignPlaythroughStages.activeCampaign(session)
                            .economy()
                            .groundCombat()
                            .pendingAssignment()
                            .attackerSlots()
                            .getFirst()
                            .count())
                    .isEqualTo(initialCount);
            commands += 4;

            RunResult conquered = policy.advanceTo(session, GroundDefenceLandmark.MORGRUL_CONQUERED, 6_000);
            commands += conquered.commands().size();
            assertThat(conquered.stopped())
                    .withFailMessage("Morgrul conquest failed: %s", conquered.detail())
                    .isTrue();

            CampaignView.Active won = CampaignPlaythroughStages.activeCampaign(session);
            BodyEconomyView mirach3 = won.economy().bodies().stream()
                    .filter(b -> "mirach.p3".equals(b.bodyId()))
                    .findFirst()
                    .orElseThrow();
            assertThat(mirach3.ownedByPlayer()).isTrue();
            assertThat(won.storyGrade()).isGreaterThanOrEqualTo(5);
            assertThat(won.economy().starMap().systemKnowledge().get("antares")).isNotEqualTo(SystemKnowledge.HIDDEN);
            assertThat(won.economy().starMap().systemKnowledge().get("orionis")).isNotEqualTo(SystemKnowledge.HIDDEN);
            assertThat(won.economy().starMap().systemKnowledge().get("lyrae")).isNotEqualTo(SystemKnowledge.HIDDEN);
            LocalForceView mirachLocal = won.localForces().stream()
                    .filter(lf -> "mirach.p3".equals(lf.bodyId()))
                    .findFirst()
                    .orElseThrow();
            assertThat(mirachLocal.capacityThousands()).isZero();
            SaveCheckpoint.on(session, storage, context, "post-morgrul-conquest")
                    .slot(3)
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> {
                        assertThat(a.storyGrade()).isGreaterThanOrEqualTo(5);
                        assertThat(a.economy().bodies().stream()
                                        .filter(b -> "mirach.p3".equals(b.bodyId()))
                                        .findFirst()
                                        .orElseThrow()
                                        .ownedByPlayer())
                                .isTrue();
                    })
                    .verify();

            RunResult exit = policy.advanceTo(session, GroundDefenceLandmark.CLEAN_EXIT, 32);
            commands += exit.commands().size();
            assertThat(exit.stopped()).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
            return commands;
        }
    }

    private static final class ControlsJourney {
        private final PlaythroughScenarioContext context;
        private final InMemorySaveStorage storage;
        private final ImprovementSelections improvements;
        private int steps;

        ControlsJourney(PlaythroughScenarioContext context) {
            this.context = Objects.requireNonNull(context);
            this.storage = new InMemorySaveStorage();
            this.improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        }

        int run() {
            verifySlotCapTargetlessStopPursuitPreEndBookingDeferredSaveAndDuplicateEnd();
            verifyBothEmptyImmediateResultZeroDecorativeDrawsAndOffensiveCancel();
            verifyTerminalHomeDefeatSingleDrawAndFailedDeferredSave();
            verifyNonHomeDefensiveJsonRejectionAndGroundFaultContainment();
            return steps;
        }

        private void verifySlotCapTargetlessStopPursuitPreEndBookingDeferredSaveAndDuplicateEnd() {
            NewGameSeed baseSeed = NewGameSeedLoader.loadStandard(CATALOGUE);
            PlaySession session = createSessionWithSeed(context, baseSeed, improvements, CONTROL_SEED + 1, storage);
            CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(1, "defensive-slot1"));
            steps += 5;

            var slot1 = new SaveSlot.ManualSlot(1);
            String rawJson = storage.rawJson(slot1).orElseThrow();

            // Seed Home local force (45 troopers with 4th equipment slot = 100) + incoming weak Morgrul wave (1
            // trooper) -> verify 20-slot cap, reserve arithmetic, targetless stop-pursuit while effect settles!
            String pursuitJson = patchHomeAttackJson(rawJson, 45, 100, 1, 0);
            storage.putRawJson(slot1, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(pursuitJson));
            openCampaignDiskAndLoad(session, 1);
            advanceToForeignAttackGroundAssignment(session);

            // Verify offensive-only CancelGroundAttack is absent and rejected on home defence!
            assertThat(session.projection().legalNextCommands()).doesNotContain("cancelGroundAttack");
            assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.CancelGroundAttack())
                            .reason())
                    .isEqualTo(RejectionReason.WRONG_PHASE);

            // Split first slot down to test 20-slot cap + reserve pool arithmetic!
            PendingGroundAssignmentView beforeCap = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .groundCombat()
                    .pendingAssignment();
            assertThat(beforeCap.attackerSlots()).hasSize(2);
            while (CampaignPlaythroughStages.activeCampaign(session)
                            .economy()
                            .groundCombat()
                            .pendingAssignment()
                            .attackerSlots()
                            .size()
                    < 20) {
                CampaignPlaythroughStages.apply(session, new GameCommand.AdjustGroundUnitSlot(1, -1));
                CampaignPlaythroughStages.apply(session, new GameCommand.AssignGroundUnitSlot(GroundUnitType.TROOPER));
            }
            assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.AdjustGroundUnitSlot(1, -1))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(CampaignPlaythroughStages.activeCampaign(session)
                            .economy()
                            .groundCombat()
                            .pendingAssignment()
                            .attackerPool()
                            .getFirst())
                    .isEqualTo(1);
            CommandOutcome slot21Rejected = CampaignPlaythroughStages.submitRaw(
                    session, new GameCommand.AssignGroundUnitSlot(GroundUnitType.TROOPER));
            assertThat(slot21Rejected.status()).isEqualTo(CommandStatus.REJECTED);

            // Restore 45th trooper & start battle against single Morgrul trooper -> order all player units to attack
            // so front-row units engage & kill enemy #1 while all surviving units hold targetless as effect settles!
            CampaignPlaythroughStages.apply(session, new GameCommand.AdjustGroundUnitSlot(1, 1));
            CampaignPlaythroughStages.apply(session, new GameCommand.StartGroundBattle());
            for (GroundUnitView u : CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .groundCombat()
                    .pendingEncounter()
                    .units()) {
                if (u.side() == BattleSide.ATTACKER && u.count() > 0) {
                    CampaignPlaythroughStages.apply(session, new GameCommand.IssueGroundAttackOrder(u.slotIndex(), 1));
                }
            }
            if (CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .groundCombat()
                    .pendingEncounter()
                    .paused()) {
                CampaignPlaythroughStages.apply(session, new GameCommand.ToggleGroundCombatPause(false));
            }
            boolean sawStopPursuit = false;
            int ticksRun = 0;
            int settleTicks = 0;
            Map<Integer, int[]> settledPositions = new HashMap<>();
            for (int i = 0; i < 1_200 && session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
                ticksRun++;
                CampaignPlaythroughStages.apply(session, new GameCommand.StepGroundCombat(1));
                if (session.projection().activeScreen() != NavigationScreen.GROUND_COMBAT) {
                    break;
                }
                List<GroundUnitView> units = CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .groundCombat()
                        .pendingEncounter()
                        .units();
                boolean anyEnemyAlive = units.stream().anyMatch(u -> u.side() == BattleSide.DEFENDER && u.count() > 0);
                boolean anySettlingEffect =
                        units.stream().anyMatch(u -> u.side() == BattleSide.DEFENDER && u.effectTimer() > 0);
                if (!anyEnemyAlive && anySettlingEffect) {
                    settleTicks++;
                    if (settleTicks >= 2) {
                        assertThat(units.stream().filter(u -> u.side() == BattleSide.ATTACKER && u.count() > 0))
                                .allSatisfy(u -> {
                                    assertThat(u.mode()).isEqualTo(GroundUnitMode.HOLD);
                                    assertThat(u.targetSlot()).isZero();
                                    int[] prev = settledPositions.get(u.slotIndex());
                                    if (prev != null) {
                                        assertThat(u.moving()).isFalse();
                                        assertThat(u.x()).isEqualTo(prev[0]);
                                        assertThat(u.y()).isEqualTo(prev[1]);
                                    } else if (!u.moving()) {
                                        settledPositions.put(u.slotIndex(), new int[] {u.x(), u.y()});
                                    }
                                });
                        sawStopPursuit = true;
                    }
                }
            }
            assertThat(sawStopPursuit)
                    .withFailMessage(
                            "Expected targetless stop-pursuit during settling effect (ticks=%d, screen=%s, enemies=%s, slot1=%s)",
                            ticksRun,
                            session.projection().activeScreen(),
                            session.projection().campaign() instanceof CampaignView.Active act
                                    ? act.economy().groundCombat().pendingEncounter().units().stream()
                                            .filter(u -> u.side() == BattleSide.DEFENDER)
                                            .map(u -> "#" + u.slotIndex() + ":k=" + u.unitKind() + ",c=" + u.count()
                                                    + "@(" + u.x() + "," + u.y() + ")m=" + u.mode() + ",eff="
                                                    + u.effectTimer())
                                            .toList()
                                    : List.of(),
                            session.projection().campaign() instanceof CampaignView.Active act2
                                    ? act2.economy().groundCombat().pendingEncounter().units().stream()
                                            .filter(u -> u.side() == BattleSide.ATTACKER && u.slotIndex() == 1)
                                            .map(u -> "c=" + u.count() + "@(" + u.x() + "," + u.y() + ")m=" + u.mode()
                                                    + ",tgt=" + u.targetSlot())
                                            .toList()
                                    : List.of())
                    .isTrue();
            if (session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT) {
                CampaignPlaythroughStages.apply(session, new GameCommand.RetreatFromGroundCombat());
            }
            if (session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT) {
                GroundCombatResultView stopResult = CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .groundCombat()
                        .result();
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.EndGroundBattle(stopResult.battleId(), stopResult.resultId()));
                while (!(CampaignPlaythroughStages.activeCampaign(session).pendingNotice()
                        instanceof PendingNoticeView.None)) {
                    PendingNoticeView n =
                            CampaignPlaythroughStages.activeCampaign(session).pendingNotice();
                    CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(noticeIdOf(n)));
                }
            }
            steps += 30;

            // Reload Slot 1 with 45 troopers (4th equipment slot = 100) vs 12 Morgrul troopers -> win with casualties
            // -> check pre-END proportional casualty booking preserving 4th equipment word (100), wrong/duplicate
            // EndGroundBattle rejection, and deferred manual save Slot 2 flush on valid EndGroundBattle!
            String balancedWinJson = patchHomeAttackJson(rawJson, 45, 100, 12, 0);
            storage.putRawJson(slot1, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(balancedWinJson));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            openCampaignDiskAndLoad(session, 1);
            advanceToSpaceAttackAndDeferSlot2(session);
            CampaignPlaythroughStages.apply(session, new GameCommand.StartGroundBattle());
            CampaignPlaythroughStages.apply(session, new GameCommand.IssueGroundAttackOrder(1, 1));
            CampaignPlaythroughStages.apply(session, new GameCommand.IssueGroundAttackOrder(2, 1));
            if (CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .groundCombat()
                    .pendingEncounter()
                    .paused()) {
                CampaignPlaythroughStages.apply(session, new GameCommand.ToggleGroundCombatPause(false));
            }
            for (int i = 0; i < 2_000 && session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
                CampaignPlaythroughStages.apply(session, new GameCommand.StepGroundCombat(1));
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
            assertThat(session.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
            assertThat(storage.read(new SaveSlot.ManualSlot(2), CATALOGUE))
                    .isInstanceOf(SaveStorage.LoadResult.Failed.class);

            GroundCombatResultView gRes = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .groundCombat()
                    .result();
            assertThat(gRes.playerWon()).isTrue();
            assertThat(gRes.playerLosses().getFirst()).isGreaterThan(0);
            int bookedTroopers = CampaignPlaythroughStages.activeCampaign(session).localForces().stream()
                    .filter(lf -> "amnesty.p5".equals(lf.bodyId()))
                    .findFirst()
                    .orElseThrow()
                    .units()
                    .getOrDefault(UnitClass.TROOPER, 0);
            assertThat(bookedTroopers).isEqualTo(45 - gRes.playerLosses().getFirst());

            // Wrong battleId rejected cleanly; valid EndGroundBattle flushes deferred Slot 2 & duplicate rejected!
            assertThat(CampaignPlaythroughStages.submitRaw(
                                    session, new GameCommand.EndGroundBattle(gRes.battleId() + 1L, gRes.resultId()))
                            .reason())
                    .isEqualTo(RejectionReason.INVALID_TARGET);
            CommandOutcome ended = CampaignPlaythroughStages.apply(
                    session, new GameCommand.EndGroundBattle(gRes.battleId(), gRes.resultId()));
            assertThat(ended.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
            assertThat(storage.read(new SaveSlot.ManualSlot(2), CATALOGUE))
                    .isInstanceOf(SaveStorage.LoadResult.Loaded.class);
            assertThat(CampaignPlaythroughStages.submitRaw(
                                    session, new GameCommand.EndGroundBattle(gRes.battleId(), gRes.resultId()))
                            .status())
                    .isEqualTo(CommandStatus.REJECTED);

            // Confirm 4th equipment slot (index 3) preserved in native JSON!
            String flushedSlot2 = storage.rawJson(new SaveSlot.ManualSlot(2)).orElseThrow();
            assertThat(flushedSlot2).contains("\"trooper\":[0,0,0,100]");
            steps += 20;
        }

        private void verifyBothEmptyImmediateResultZeroDecorativeDrawsAndOffensiveCancel() {
            NewGameSeed emptySeed = NewGameSeedLoader.loadStandard(CATALOGUE);
            PlaySession session = createSessionWithSeed(context, emptySeed, improvements, CONTROL_SEED + 3, storage);
            CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenPersonnel());
            CampaignPlaythroughStages.apply(session, new GameCommand.HireCandidate("jack-benson"));
            CampaignPlaythroughStages.apply(session, new GameCommand.HireCandidate("kyle-douglas"));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(3, "both-empty-fleet-unlock"));

            var slot3 = new SaveSlot.ManualSlot(3);
            String baseJson = storage.rawJson(slot3).orElseThrow();
            String fleetUnlockedJson = patchBothEmptyFleetUnlockJson(baseJson);
            storage.putRawJson(slot3, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(fleetUnlockedJson));
            openCampaignDiskAndLoad(session, 3);

            CampaignPlaythroughStages.apply(session, new GameCommand.OpenShipInfo());
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewFleetEditor());
            CampaignPlaythroughStages.apply(session, new GameCommand.SetNewFleetEditorName("Empty Strike"));
            CampaignPlaythroughStages.apply(session, new GameCommand.CommitNewFleetGroup());
            String armyId = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .fleets()
                    .selectedMobileFleetId();
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(armyId));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenGroupComposition(false));
            CampaignPlaythroughStages.apply(
                    session, new GameCommand.AdjustGroupUnit(armyId, FleetEquipmentCategory.SPACE_SHIPS, 0, 5));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(armyId));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(3, "both-empty-base"));

            String raw = storage.rawJson(slot3).orElseThrow();
            String emptyAssaultJson = patchBothEmptyAssaultJson(raw);
            storage.putRawJson(slot3, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(emptyAssaultJson));
            openCampaignDiskAndLoad(session, 3);

            // Offensive InitiateGroundAssault on empty phoenix.p5 -> Space Combat wins -> CancelGroundAttack works!
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
            CampaignPlaythroughStages.apply(session, new GameCommand.SwitchStarMapSystem("phoenix"));
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectBody("phoenix.p5"));
            CampaignPlaythroughStages.apply(session, new GameCommand.InitiateGroundAssault(armyId, "phoenix.p5"));
            stepSpaceToResult(session);
            SpaceCombatResultView spWin = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .spaceCombat()
                    .result();
            assertThat(spWin.playerWon()).isTrue();
            CampaignPlaythroughStages.apply(
                    session, new GameCommand.EndSpaceBattle(spWin.battleId(), spWin.resultId()));
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
            assertThat(session.projection().legalNextCommands()).contains("cancelGroundAttack");
            assertThat(CampaignPlaythroughStages.apply(session, new GameCommand.CancelGroundAttack())
                            .projection()
                            .activeScreen())
                    .isEqualTo(NavigationScreen.STAR_MAP);

            // Re-enter both-empty ground assignment -> StartGroundBattle jumps straight to GROUND_COMBAT_RESULT with
            // zero decorative portrait draws!
            CampaignPlaythroughStages.apply(session, new GameCommand.InitiateGroundAssault(armyId, "phoenix.p5"));
            stepSpaceToResult(session);
            SpaceCombatResultView spWin2 = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .spaceCombat()
                    .result();
            CampaignPlaythroughStages.apply(
                    session, new GameCommand.EndSpaceBattle(spWin2.battleId(), spWin2.resultId()));

            long drawsBeforeStart = session.campaignDiagnostics().orElseThrow().gameplayDraws();
            CommandOutcome bothEmptyOutcome =
                    CampaignPlaythroughStages.apply(session, new GameCommand.StartGroundBattle());
            assertThat(bothEmptyOutcome.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
            long drawsAfterStart = session.campaignDiagnostics().orElseThrow().gameplayDraws();
            assertThat(drawsAfterStart).isEqualTo(drawsBeforeStart + 1L);
            GroundCombatResultView grWin = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .groundCombat()
                    .result();
            assertThat(grWin.playerWon())
                    .withFailMessage("Expected both-empty immediate result to win")
                    .isTrue();
            CampaignPlaythroughStages.apply(
                    session, new GameCommand.EndGroundBattle(grWin.battleId(), grWin.resultId()));
            while (!(CampaignPlaythroughStages.activeCampaign(session).pendingNotice()
                    instanceof PendingNoticeView.None)) {
                PendingNoticeView postConquestNotice =
                        CampaignPlaythroughStages.activeCampaign(session).pendingNotice();
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.AcknowledgeNotice(noticeIdOf(postConquestNotice)));
            }
            assertThat(CampaignPlaythroughStages.activeCampaign(session).economy().bodies().stream()
                            .filter(b -> "phoenix.p5".equals(b.bodyId()))
                            .findFirst()
                            .orElseThrow()
                            .ownedByPlayer())
                    .withFailMessage("Expected phoenix.p5 owned by player after both-empty win")
                    .isTrue();
            steps += 25;
        }

        private void verifyTerminalHomeDefeatSingleDrawAndFailedDeferredSave() {
            NewGameSeed defeatSeed = NewGameSeedLoader.loadStandard(CATALOGUE);
            PlaySession session = createSessionWithSeed(context, defeatSeed, improvements, CONTROL_SEED + 5, storage);
            CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(4, "defeat-base"));
            var slot4 = new SaveSlot.ManualSlot(4);
            String raw = storage.rawJson(slot4).orElseThrow();
            String defeatJson = patchHomeAttackJson(raw, 2, 0, 120, 40);
            storage.putRawJson(slot4, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(defeatJson));
            openCampaignDiskAndLoad(session, 4);

            advanceToForeignAttackGroundAssignment(session);
            CommandOutcome deferred =
                    CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(5, "should-fail-on-defeat"));
            assertThat(deferred.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
            CampaignPlaythroughStages.apply(session, new GameCommand.StartGroundBattle());
            if (CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .groundCombat()
                    .pendingEncounter()
                    .paused()) {
                CampaignPlaythroughStages.apply(session, new GameCommand.ToggleGroundCombatPause(false));
            }
            for (int i = 0; i < 400 && session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
                CampaignPlaythroughStages.apply(session, new GameCommand.StepGroundCombat(10));
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
            GroundCombatResultView grLoss = CampaignPlaythroughStages.activeCampaign(session)
                    .economy()
                    .groundCombat()
                    .result();
            assertThat(grLoss.playerWon()).isFalse();

            long drawsBeforeEnd = session.campaignDiagnostics().orElseThrow().gameplayDraws();
            CommandOutcome terminal = CampaignPlaythroughStages.apply(
                    session, new GameCommand.EndGroundBattle(grLoss.battleId(), grLoss.resultId()));
            assertThat(terminal.projection().activeScreen()).isEqualTo(NavigationScreen.DEFEAT_ENDING);
            assertThat(terminal.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Failed.class);
            assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(drawsBeforeEnd + 1L);
            assertThat(storage.read(new SaveSlot.ManualSlot(5), CATALOGUE))
                    .isInstanceOf(SaveStorage.LoadResult.Failed.class);
            steps += 20;
        }

        private void verifyNonHomeDefensiveJsonRejectionAndGroundFaultContainment() {
            // 1. Closed-schema native save rejection for non-home player colony with pending nextMission in {2, 4}.
            var slot1 = new SaveSlot.ManualSlot(1);
            String validSlot1 = storage.rawJson(slot1).orElseThrow();
            String forgedNonHome = replaceRequired(
                    validSlot1,
                    "\\{\"body\":\"phoenix\\.p5\",\"owner\":\\{[^}]+\\},\"principal\":(true|false)\\}",
                    "{\"body\":\"phoenix.p5\",\"owner\":{\"kind\":\"player\"},\"principal\":false}");
            forgedNonHome = replaceRequired(
                    forgedNonHome,
                    ",\\{\"body\":\"phoenix\\.p5\",\"units\":\\{[^}]+\\}\\}|\\{\"body\":\"phoenix\\.p5\",\"units\":\\{[^}]+\\}\\},",
                    "");
            forgedNonHome = replaceRequired(
                    forgedNonHome,
                    "\"location\":\"amnesty\\.p5\",\"mission\":\"[^\"]+\",\"nextMission\":\"[^\"]+\",\"timer\":\\d+,\"travel\":\\d+",
                    "\"location\":\"phoenix.p5\",\"mission\":\"none\",\"nextMission\":\"assault\",\"timer\":0,\"travel\":1");
            var slot6 = new SaveSlot.ManualSlot(6);
            storage.putRawJson(slot6, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(forgedNonHome));
            SaveStorage.LoadResult forgedLoad = storage.read(slot6, CATALOGUE);
            assertThat(forgedLoad).isInstanceOfSatisfying(SaveStorage.LoadResult.Failed.class, failed -> {
                assertThat(failed.detail()).contains("Unsupported pending defensive ground mission");
            });

            // 2. Post-booking ground casualty fault containment preserves Slot 1 and isolates SessionFaulted.
            NewGameSeed baseSeed = NewGameSeedLoader.loadStandard(CATALOGUE);
            PlaySession faultSession =
                    createSessionWithSeed(context, baseSeed, improvements, CONTROL_SEED + 8, storage);
            CampaignPlaythroughStages.apply(faultSession, new GameCommand.OpenEntryDisk());
            CampaignPlaythroughStages.apply(faultSession, new GameCommand.LoadSave(slot1));
            String slot1BytesBeforeFault = storage.rawJson(slot1).orElseThrow();

            advanceToForeignAttackGroundAssignment(faultSession);
            CommandOutcome overwriteDeferred =
                    CampaignPlaythroughStages.apply(faultSession, new GameCommand.RequestSave(1, "over-slot1"));
            assertThat(overwriteDeferred.projection().saveRequestStatus())
                    .isInstanceOf(SaveRequestStatus.Deferred.class);
            CampaignPlaythroughStages.apply(faultSession, new GameCommand.StartGroundBattle());

            if (context.mediaBinding() instanceof MediaBinding.Synthetic) {
                faultSession.injectFaultAfterGroundCasualtyBookingForTesting();
                CommandOutcome faulted =
                        CampaignPlaythroughStages.submitRaw(faultSession, new GameCommand.RetreatFromGroundCombat());
                assertThat(faulted.status()).isEqualTo(CommandStatus.SESSION_FAULTED);
                assertThat(faulted.reason()).isEqualTo(RejectionReason.SESSION_FAULTED);
                assertThat(faulted.projection().saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.SessionFaulted.class);
                assertThat(storage.rawJson(slot1)).contains(slot1BytesBeforeFault);

                PlaySession recovered =
                        createSessionWithSeed(context, baseSeed, improvements, CONTROL_SEED + 9, storage);
                CampaignPlaythroughStages.apply(recovered, new GameCommand.OpenEntryDisk());
                CommandOutcome reloaded = CampaignPlaythroughStages.apply(recovered, new GameCommand.LoadSave(slot1));
                assertThat(reloaded.status()).isEqualTo(CommandStatus.APPLIED);
                assertThat(reloaded.projection().health()).isEqualTo(SessionHealth.HEALTHY);
            }
            steps += 15;
        }
    }

    private static void advanceToForeignAttackGroundAssignment(PlaySession session) {
        CampaignPlaythroughStages.advanceHoursUntil(
                session,
                2,
                a -> a.pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                        && "FOREIGN_ATTACK".equals(alert.kind()),
                (n, _) -> n instanceof PendingNoticeView.CampaignAlert alert && "FOREIGN_ATTACK".equals(alert.kind())
                        ? Decision.STOP_AT_NOTICE
                        : Decision.ACKNOWLEDGE,
                new ArrayList<>());
        PendingNoticeView notice =
                CampaignPlaythroughStages.activeCampaign(session).pendingNotice();
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(noticeIdOf(notice)));
        if (session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT) {
            CampaignPlaythroughStages.apply(session, new GameCommand.RetreatFromSpaceCombat());
        }
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        SpaceCombatResultView sp = CampaignPlaythroughStages.activeCampaign(session)
                .economy()
                .spaceCombat()
                .result();
        CampaignPlaythroughStages.apply(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
    }

    private static void advanceToSpaceAttackAndDeferSlot2(PlaySession session) {
        CampaignPlaythroughStages.advanceHoursUntil(
                session,
                2,
                a -> a.pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                        && "FOREIGN_ATTACK".equals(alert.kind()),
                (n, _) -> n instanceof PendingNoticeView.CampaignAlert alert && "FOREIGN_ATTACK".equals(alert.kind())
                        ? Decision.STOP_AT_NOTICE
                        : Decision.ACKNOWLEDGE,
                new ArrayList<>());
        PendingNoticeView notice =
                CampaignPlaythroughStages.activeCampaign(session).pendingNotice();
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(noticeIdOf(notice)));
        if (session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT) {
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(2, "deferred-across-ground"));
            CampaignPlaythroughStages.apply(session, new GameCommand.RetreatFromSpaceCombat());
        }
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        SpaceCombatResultView sp = CampaignPlaythroughStages.activeCampaign(session)
                .economy()
                .spaceCombat()
                .result();
        CampaignPlaythroughStages.apply(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
        if (session.projection().saveRequestStatus() instanceof SaveRequestStatus.None) {
            CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(2, "deferred-across-ground"));
        }
    }

    private static void stepSpaceToResult(PlaySession session) {
        for (int i = 0; i < 400 && session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT; i++) {
            CampaignPlaythroughStages.apply(session, new GameCommand.StepSpaceCombat(40));
        }
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
    }

    private static String patchHomeAttackJson(
            String rawJson, int homeTroopers, int trooperSlot4Weapon, int attackerTroopers, int attackerTanks) {
        String out = replaceRequired(rawJson, "\"credits\":120000", "\"credits\":300000");
        out = replaceRequired(out, "\"grade\":1", "\"grade\":3");
        out = replaceRequired(out, "\"morgrulAttack3Won\":false", "\"morgrulAttack3Won\":true");
        out = replaceRequired(
                out,
                "\"id\":\"morgrul\",\"intelligenceReportLevel\":\"none\",\"relation\":\"[^\"]+\"",
                "\"id\":\"morgrul\",\"intelligenceReportLevel\":\"none\",\"relation\":\"hostile\"");
        out = replaceRequired(
                out,
                "\"localForces\":\\[\\{\"body\":\"amnesty\\.p5\",\"capacityThousands\":\\d+,\"id\":\"([^\"]+)\",\"items\":\\[[^\\]]+\\],\"name\":\"[^\"]+\",\"units\":\\{[^}]+\\},\"weapons\":\\{[^}]+\\}",
                "\"localForces\":[{\"body\":\"amnesty.p5\",\"capacityThousands\":10,\"id\":\"$1\",\"items\":[0,0,0,0,0,0,0,0,0,0,0,0,0],\"name\":\"New Earth forces\",\"units\":{\"aircraft\":0,\"battle-tank\":0,\"cruiser\":0,\"destroyer\":0,\"hunter\":0,\"missile-launcher\":0,\"starfighter\":0,\"trooper\":"
                        + homeTroopers
                        + "},\"weapons\":{\"aircraft\":[0,0,0,0],\"battle-tank\":[0,0,0,0],\"cruiser\":[0,0,0,0],\"destroyer\":[0,0,0,0],\"hunter\":[0,0,0,0],\"missile-launcher\":[0,0,0,0],\"starfighter\":[0,0,0,0],\"trooper\":[0,0,0,"
                        + trooperSlot4Weapon
                        + "]}");
        out = replaceRequired(
                out,
                "\\{\"activity\":\"[^\"]+\",\"faction\":\"morgrul\",\"id\":\"(\\d+)\",\"mission\":\"[^\"]+\",\"nextMission\":\"[^\"]+\",\"timer\":\\d+,\"travel\":\\d+,\"units\":\\{[^}]+\\}\\}",
                "{\"activity\":\"stationed\",\"faction\":\"morgrul\",\"id\":\"$1\",\"location\":\"amnesty.p5\",\"mission\":\"stationed\",\"nextMission\":\"assault\",\"timer\":1,\"travel\":1,\"units\":{\"aircraft\":0,\"battle-tank\":"
                        + attackerTanks
                        + ",\"cruiser\":0,\"destroyer\":0,\"hunter\":0,\"missile-launcher\":0,\"starfighter\":0,\"trooper\":"
                        + attackerTroopers
                        + "}}");
        return out;
    }

    private static String patchBothEmptyFleetUnlockJson(String rawJson) {
        String out = replaceRequired(
                rawJson,
                "\"treasury\":\\{\"carry\":0,\"credits\":\\d+\\}",
                "\"treasury\":{\"carry\":0,\"credits\":400000}");
        out = replaceRequired(out, "\"grade\":1", "\"grade\":4");
        out = replaceRequired(out, "\"morgrulAttack3Won\":false", "\"morgrulAttack3Won\":true");
        out = replaceRequired(out, "\"fleetAccess\":false", "\"fleetAccess\":true");
        out = replaceRequired(
                out,
                "\"groupKindPermissions\":\\[false,false,false,false\\]",
                "\"groupKindPermissions\":[true,true,true,true]");
        out = replaceRequired(
                out,
                "\"id\":\"hyperspace-drive\",\"knowledge\":\"unknown\"",
                "\"id\":\"hyperspace-drive\",\"knowledge\":\"done\"");
        out = replaceRequired(
                out, "\"id\":\"hunter\",\"knowledge\":\"unknown\"", "\"id\":\"hunter\",\"knowledge\":\"done\"");
        out = replaceRequired(out, "\"phoenix\":\"discovered\",", "\"phoenix\":\"explored\",");
        out = patchStoresItem(out, "hunter", 10);
        out = replaceRequired(out, "\"phoenix\\.p5\":\"discoverable-observatory\",", "\"phoenix.p5\":\"explored\",");
        out = replaceRequired(
                out,
                "\\{\"body\":\"phoenix\\.p5\",\"infoLevel\":0,\"miningReady\":(true|false),\"surveyed\":(true|false)\\}",
                "{\"body\":\"phoenix.p5\",\"infoLevel\":45,\"miningReady\":false,\"surveyed\":true}");
        return out;
    }

    private static String patchBothEmptyAssaultJson(String rawJson) {
        String out = replaceRequired(
                rawJson,
                "\"currentHome\":\"phoenix\\.p5\",\"id\":\"phelonian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"uncontacted\"",
                "\"currentHome\":\"phoenix.p5\",\"id\":\"phelonian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"hostile\"");
        out = replaceRequired(
                out,
                "\"status\":\"orbiting\",\"target\":\\{\"body\":\"amnesty\\.p5\",\"kind\":\"body\"\\}",
                "\"status\":\"orbiting\",\"target\":{\"body\":\"phoenix.p5\",\"kind\":\"body\"}");
        out = replaceRequired(
                out,
                "\"body\":\"phoenix\\.p5\",\"units\":\\{[^}]+\\}",
                "\"body\":\"phoenix.p5\",\"units\":{\"aircraft\":0,\"battle-tank\":0,\"cruiser\":0,\"destroyer\":0,\"hunter\":0,\"missile-launcher\":0,\"starfighter\":0,\"trooper\":0}");
        out = replaceRequired(
                out,
                "\"activity\":\"stationed\",\"faction\":\"phelonian\",\"id\":\"([^\"]+)\",\"location\":\"phoenix\\.p5\",\"mission\":\"assault\",\"nextMission\":\"none\",\"timer\":0,\"travel\":0,\"units\":\\{[^}]+\\}",
                "\"activity\":\"dormant\",\"faction\":\"phelonian\",\"id\":\"$1\",\"location\":\"phoenix.p5\",\"mission\":\"none\",\"nextMission\":\"none\",\"timer\":0,\"travel\":0,\"units\":{\"aircraft\":0,\"battle-tank\":0,\"cruiser\":0,\"destroyer\":0,\"hunter\":0,\"missile-launcher\":0,\"starfighter\":0,\"trooper\":0}");
        return out;
    }

    private static void openCampaignDiskAndLoad(PlaySession session, int slotIndex) {
        if (session.projection().activeScreen() != NavigationScreen.CAMPAIGN_DISK
                && session.projection().activeScreen() != NavigationScreen.ENTRY_DISK) {
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
        }
        CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(slotIndex)));
    }

    private static String patchStoresItem(String json, String itemKey, int qty) {
        int start = json.indexOf("\"items\":{");
        assertThat(start).withFailMessage("Missing stores items object").isNotNegative();
        int end = json.indexOf('}', start);
        assertThat(end).withFailMessage("Malformed stores items object").isGreaterThan(start);
        String block = json.substring(start, end + 1);
        String patchedBlock = replaceRequired(block, "\"" + itemKey + "\":\\d+", "\"" + itemKey + "\":" + qty);
        return json.substring(0, start) + patchedBlock + json.substring(end + 1);
    }

    private static String replaceRequired(String input, String regex, String replacement) {
        String out = input.replaceFirst(regex, replacement);
        if (out.equals(input)) {
            int treasuryIdx = input.indexOf("\"treasury\"");
            int fleetIdx = input.indexOf("\"fleets\"");
            String snippet = treasuryIdx >= 0
                    ? input.substring(Math.max(0, treasuryIdx - 5), Math.min(input.length(), treasuryIdx + 120))
                    : input.substring(0, Math.min(input.length(), 180));
            String fleetSnippet = fleetIdx >= 0
                    ? input.substring(Math.max(0, fleetIdx - 5), Math.min(input.length(), fleetIdx + 120))
                    : "";
            assertThat(out)
                    .withFailMessage(
                            "Pattern did not match: %s (len=%d, treasury=%s, fleets=%s)",
                            regex, input.length(), snippet, fleetSnippet)
                    .isNotEqualTo(input);
        }
        return out;
    }

    private static String noticeIdOf(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
            case PendingNoticeView.StoryMessageLine line -> line.noticeId();
            case PendingNoticeView.IdeaReady ready -> ready.noticeId();
            case PendingNoticeView.LocalJobReturned local -> local.noticeId();
            case PendingNoticeView.FirstContact contact -> contact.noticeId();
            case PendingNoticeView.DiscoveryPrompt discovery -> discovery.noticeId();
            case PendingNoticeView.ResearchCompleted completed -> completed.noticeId();
            case PendingNoticeView.ResearchAdvisory advisory -> advisory.noticeId();
            case PendingNoticeView.MoonExploration moon -> moon.noticeId();
            case PendingNoticeView.ReconNotice recon -> recon.noticeId();
            case PendingNoticeView.SatelliteTheft theft -> theft.noticeId();
            case PendingNoticeView.CourseCompleted course -> course.noticeId();
            case PendingNoticeView.CivilNotice civil -> civil.noticeId();
            case PendingNoticeView.ColonyFounded colony -> colony.noticeId();
            case PendingNoticeView.None _ -> throw new AssertionError("Expected notice, got None");
        };
    }

    private static PlaySession createSession(
            PlaythroughScenarioContext context,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage saveStorage,
            long loadEntropy) {
        if (context.mediaBinding() instanceof MediaBinding.AdmittedDirectory(Path root, PlaythroughMediaMode _)) {
            return context.createMediaSessionForRoot(
                    root, improvements, RECIPE, campaignSeed, saveStorage, () -> loadEntropy);
        }
        return context.createSyntheticSession(improvements, campaignSeed, saveStorage);
    }

    private static PlaySession createSessionWithSeed(
            PlaythroughScenarioContext context,
            NewGameSeed seed,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage saveStorage) {
        if (context.mediaBinding() instanceof MediaBinding.AdmittedDirectory(Path root, PlaythroughMediaMode _)) {
            return PlaySession.forMediaTesting(
                    context.catalogue(),
                    seed,
                    ApplicationPreferences.defaults()
                            .withDefaultImprovements(improvements)
                            .withMediaDirectory(root),
                    RECIPE,
                    campaignSeed,
                    saveStorage,
                    () -> 777L);
        }
        return PlaySession.forSyntheticTesting(context.catalogue(), seed, improvements, campaignSeed, saveStorage);
    }
}
