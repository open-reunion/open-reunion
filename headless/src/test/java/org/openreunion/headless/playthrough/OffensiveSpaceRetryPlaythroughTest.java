package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.OffensiveSpaceRetryLandmark;
import org.openreunion.headless.OffensiveSpaceRetryPolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Tier 0 headless continuous playthroughs extending the Hero One campaign through an under-strength offensive defeat at
 * Mirach 3, Star Map return and home recall, native post-loss and mid-production reload differentials, paid
 * manufacturing and fitting, and decisive retry victory handing off to {@link NavigationScreen#GROUND_ASSIGNMENT}.
 */
class OffensiveSpaceRetryPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();
    private static final long CAMPAIGN_SEED = 808L;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Continuing Hero One campaign loses under-strength Mirach 3 probe cleanly to Star Map, recalls Strike, verifies post-loss and mid-production native reload differentials, refits paid reinforcements, and wins retry space battle into Ground Assignment across synthetic and dual-edition runs")
    void naturalFundedOffensiveDefeatReloadPaidRetryAndGroundAssignmentHandoff() {
        var scenarios = new ArrayList<PlaythroughScenario>();
        scenarios.add(naturalScenario(PlaythroughMediaMode.SYNTHETIC));
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION)) {
            scenarios.add(naturalScenario(PlaythroughMediaMode.DUAL_EDITION));
        }
        var report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("offensive-space-retry"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
    }

    @Test
    @DisplayName(
            "OffensiveSpaceRetryPolicy emits identical full command sequences from a settled post-loss checkpoint under distinct privileged RNG seeds and reports unmet landmarks on a 40-step budget")
    void policyDeterminismAndStepBudgetExhaustion() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var setupContext = new PlaythroughScenarioContext(
                CATALOGUE,
                seed,
                tempDir.resolve("det-setup"),
                tempDir.resolve("saves-setup"),
                new MediaBinding.Synthetic());
        var contextA = new PlaythroughScenarioContext(
                CATALOGUE, seed, tempDir.resolve("det-a"), tempDir.resolve("saves-a"), new MediaBinding.Synthetic());
        var contextB = new PlaythroughScenarioContext(
                CATALOGUE, seed, tempDir.resolve("det-b"), tempDir.resolve("saves-b"), new MediaBinding.Synthetic());
        var contextTight = new PlaythroughScenarioContext(
                CATALOGUE,
                seed,
                tempDir.resolve("det-tight"),
                tempDir.resolve("saves-tight"),
                new MediaBinding.Synthetic());
        var improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);

        var setupSaves = new InMemorySaveStorage();
        PlaySession setupSession = setupContext.createSyntheticSession(improvements, 808L, setupSaves);
        CampaignPlaythroughStages.startNewCampaign(setupSession, HeroId.HERO_ONE);
        var basePolicy = new OffensiveSpaceRetryPolicy();
        RunResult toPostLoss = basePolicy.advanceTo(
                setupSession, OffensiveSpaceRetryLandmark.OFFENSIVE_DEFEAT_RETURNED_TO_STAR_MAP, 175_000);
        assertThat(toPostLoss.stopped()).as(toPostLoss.detail()).isTrue();
        assertThat(setupSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                setupSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.RequestSave(1, "post-loss-determinism")))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        var loadedSnap = setupSaves.read(new SaveSlot.ManualSlot(1), CATALOGUE);
        assertThat(loadedSnap).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        var postLossSnapshot = ((SaveStorage.LoadResult.Loaded) loadedSnap).snapshot();

        var storageA = new InMemorySaveStorage();
        var storageB = new InMemorySaveStorage();
        var storageTight = new InMemorySaveStorage();
        assertThat(storageA.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, postLossSnapshot))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);
        assertThat(storageB.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, postLossSnapshot))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);
        assertThat(storageTight.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, postLossSnapshot))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);

        PlaySession sessionA = contextA.createSyntheticLoadSession(101L, storageA, () -> 101L);
        PlaySession sessionB = contextB.createSyntheticLoadSession(909L, storageB, () -> 909L);
        for (PlaySession forked : List.of(sessionA, sessionB)) {
            assertThat(forked.gateway()
                            .submit(CommandEnvelope.of(
                                    forked.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenEntryDisk()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(forked.gateway()
                            .submit(CommandEnvelope.of(
                                    forked.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.LoadSave(new SaveSlot.ManualSlot(1))))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
        }

        OffensiveSpaceRetryPolicy policyA = basePolicy.copy();
        OffensiveSpaceRetryPolicy policyB = basePolicy.copy();
        RunResult runA = policyA.advanceTo(sessionA, OffensiveSpaceRetryLandmark.RECALLED_AND_DOCKED_AT_HOME, 10_000);
        RunResult runB = policyB.advanceTo(sessionB, OffensiveSpaceRetryLandmark.RECALLED_AND_DOCKED_AT_HOME, 10_000);

        assertThat(runA.stopped()).as(runA.detail()).isTrue();
        assertThat(runB.stopped()).as(runB.detail()).isTrue();
        assertThat(runA.commands()).isNotEmpty();
        assertThat(runA.commands()).isEqualTo(runB.commands());

        PlaySession tightSession = contextTight.createSyntheticLoadSession(303L, storageTight, () -> 303L);
        assertThat(tightSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                tightSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenEntryDisk()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(tightSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                tightSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.LoadSave(new SaveSlot.ManualSlot(1))))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        RunResult exhausted = basePolicy
                .copy()
                .advanceTo(tightSession, OffensiveSpaceRetryLandmark.PAID_REINFORCEMENTS_FITTED_AND_DISPATCHED, 40);
        assertThat(exhausted.stopped()).isFalse();
        assertThat(exhausted.detail()).contains("Step budget exhausted");
    }

    private static PlaythroughScenario naturalScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "offensive-space-retry-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public String description() {
                return "Natural offensive space defeat, paid replacement refit, and retry handoff (" + mode + ")";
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
                            "Floppy (" + floppySteps + " cmds) & CD (" + cdSteps
                                    + " cmds) completed offensive defeat, paid refit, and retry into Ground Assignment");
                }
                int steps = new NaturalJourney(context).run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this,
                        steps,
                        2,
                        "Synthetic campaign completed offensive defeat, paid refit, and retry into Ground Assignment");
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

            var policy = new OffensiveSpaceRetryPolicy();

            RunResult recon = policy.advanceTo(
                    session, OffensiveSpaceRetryLandmark.MIRACH_SPY_RECON_AND_EXPLORER1_READY, 130_000);
            commands += recon.commands().size();
            assertThat(recon.stopped()).as(recon.detail()).isTrue();

            RunResult lossReturn = policy.advanceTo(
                    session, OffensiveSpaceRetryLandmark.OFFENSIVE_DEFEAT_RETURNED_TO_STAR_MAP, 45_000);
            commands += lossReturn.commands().size();
            assertThat(lossReturn.stopped()).as(lossReturn.detail()).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);

            CampaignView.Active afterLoss = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(afterLoss.economy().starMap().selectedSystemId()).isEqualTo("mirach");
            PlayerFleetView recallingStrike = findStrike(afterLoss);
            assertThat(recallingStrike.status()).isIn(FleetStatus.APPROACHING_JUMP, FleetStatus.IN_TRANSIT);
            assertThat(recallingStrike.targetBodyId()).isEqualTo("amnesty.p5");
            int postLossStrikeShips = spaceShipCount(recallingStrike);
            assertThat(postLossStrikeShips).isGreaterThanOrEqualTo(2);

            // Post-loss settled native reload differential from STAR_MAP: matched-seed equality + fresh-entropy
            // continuation.
            SaveCheckpoint.on(session, storage, context, "post-loss-star-map")
                    .slot(1)
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> {
                        assertThat(a.economy().starMap().selectedSystemId()).isEqualTo("mirach");
                        PlayerFleetView s = findStrike(a);
                        assertThat(s.targetBodyId()).isEqualTo("amnesty.p5");
                        assertThat(spaceShipCount(s)).isEqualTo(postLossStrikeShips);
                    })
                    .matchedContinuation((live, matched) -> {
                        var liveRecall = policy.copy()
                                .advanceTo(live, OffensiveSpaceRetryLandmark.RECALLED_AND_DOCKED_AT_HOME, 10_000);
                        var matchedRecall = policy.copy()
                                .advanceTo(matched, OffensiveSpaceRetryLandmark.RECALLED_AND_DOCKED_AT_HOME, 10_000);
                        assertThat(liveRecall.stopped()).as(liveRecall.detail()).isTrue();
                        assertThat(matchedRecall.stopped())
                                .as(matchedRecall.detail())
                                .isTrue();
                        assertThat(CampaignPlaythroughStages.activeCampaign(matched)
                                        .economy()
                                        .fleets())
                                .isEqualTo(CampaignPlaythroughStages.activeCampaign(live)
                                        .economy()
                                        .fleets());
                    })
                    .freshEntropy(divergent -> CampaignPlaythroughStages.advanceHoursUntil(
                            divergent,
                            1_000,
                            a -> findStrike(a).status() == FleetStatus.ORBITING
                                    && a.pendingNotice() instanceof PendingNoticeView.None,
                            (_, _) -> Decision.ACKNOWLEDGE,
                            new ArrayList<>()))
                    .verify();

            RunResult docked =
                    policy.advanceTo(session, OffensiveSpaceRetryLandmark.RECALLED_AND_DOCKED_AT_HOME, 10_000);
            commands += docked.commands().size();
            assertThat(docked.stopped()).as(docked.detail()).isTrue();
            assertThat(findStrike(CampaignPlaythroughStages.activeCampaign(session))
                            .status())
                    .isEqualTo(FleetStatus.DOCKED);

            // Pause mid-production while paid retry hulls are queued to verify mid-production native reload
            // differential.
            RunResult midProd = policy.advanceUntil(
                    session,
                    OffensiveSpaceRetryLandmark.PAID_REINFORCEMENTS_FITTED_AND_DISPATCHED,
                    proj -> proj.campaign() instanceof CampaignView.Active active
                            && active.economy().manufacturing().entries().stream()
                                    .anyMatch(e ->
                                            ("destroyer".equals(e.recipeId()) || "starfighter".equals(e.recipeId()))
                                                    && e.queue() > 0),
                    40_000);
            commands += midProd.commands().size();
            assertThat(midProd.stopped()).as(midProd.detail()).isTrue();
            OffensiveSpaceRetryPolicy atMidProdCopy = policy.copy();

            SaveCheckpoint.on(session, storage, context, "mid-production-retry-refit")
                    .slot(2)
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> assertThat(a.economy().manufacturing().entries().stream()
                                    .anyMatch(e -> e.queue() > 0))
                            .isTrue())
                    .matchedContinuation((live, matched) -> {
                        int midCheckHours =
                                CampaignPlaythroughStages.activeCampaign(live).elapsedHours() + 10;
                        CampaignPlaythroughStages.advanceHoursUntil(
                                live,
                                64,
                                a -> a.elapsedHours() >= midCheckHours
                                        && a.pendingNotice() instanceof PendingNoticeView.None,
                                (_, _) -> Decision.ACKNOWLEDGE,
                                new ArrayList<>());
                        CampaignPlaythroughStages.advanceHoursUntil(
                                matched,
                                64,
                                a -> a.elapsedHours() >= midCheckHours
                                        && a.pendingNotice() instanceof PendingNoticeView.None,
                                (_, _) -> Decision.ACKNOWLEDGE,
                                new ArrayList<>());
                        CampaignView.Active liveMid = CampaignPlaythroughStages.activeCampaign(live);
                        CampaignView.Active matchedMid = CampaignPlaythroughStages.activeCampaign(matched);
                        assertThat(liveMid.economy().manufacturing().entries()).anySatisfy(e -> {
                            assertThat(e.recipeId()).isIn("destroyer", "starfighter");
                            assertThat(e.queue()).isPositive();
                            assertThat(e.pieceWork()).isPositive();
                        });
                        assertThat(matchedMid.economy().manufacturing())
                                .isEqualTo(liveMid.economy().manufacturing());
                        assertThat(matchedMid.resources()).isEqualTo(liveMid.resources());

                        CampaignPlaythroughStages.advanceHoursUntil(
                                live,
                                2_000,
                                a -> a.economy().manufacturing().entries().stream()
                                                .allMatch(e -> e.queue() == 0)
                                        && a.pendingNotice() instanceof PendingNoticeView.None,
                                (_, _) -> Decision.ACKNOWLEDGE,
                                new ArrayList<>());
                        CampaignPlaythroughStages.advanceHoursUntil(
                                matched,
                                2_000,
                                a -> a.economy().manufacturing().entries().stream()
                                                .allMatch(e -> e.queue() == 0)
                                        && a.pendingNotice() instanceof PendingNoticeView.None,
                                (_, _) -> Decision.ACKNOWLEDGE,
                                new ArrayList<>());
                        assertThat(CampaignPlaythroughStages.activeCampaign(matched)
                                        .economy()
                                        .homeItemStock())
                                .isEqualTo(CampaignPlaythroughStages.activeCampaign(live)
                                        .economy()
                                        .homeItemStock());
                        assertThat(CampaignPlaythroughStages.activeCampaign(matched)
                                        .economy()
                                        .manufacturing())
                                .isEqualTo(CampaignPlaythroughStages.activeCampaign(live)
                                        .economy()
                                        .manufacturing());
                    })
                    .freshEntropy(divergent -> {
                        var cont = atMidProdCopy
                                .copy()
                                .advanceTo(
                                        divergent,
                                        OffensiveSpaceRetryLandmark.PAID_REINFORCEMENTS_FITTED_AND_DISPATCHED,
                                        50_000);
                        assertThat(cont.stopped()).as(cont.detail()).isTrue();
                    })
                    .verify();

            RunResult dispatched = policy.advanceTo(
                    session, OffensiveSpaceRetryLandmark.PAID_REINFORCEMENTS_FITTED_AND_DISPATCHED, 50_000);
            commands += dispatched.commands().size();
            assertThat(dispatched.stopped()).as(dispatched.detail()).isTrue();
            PlayerFleetView retryStrike = findStrike(CampaignPlaythroughStages.activeCampaign(session));
            assertThat(retryStrike.targetBodyId()).isEqualTo("mirach.p3");
            assertThat(retryStrike.status()).isEqualTo(FleetStatus.ORBITING);
            assertThat(spaceShipCount(retryStrike)).isGreaterThan(postLossStrikeShips);

            RunResult handedOff =
                    policy.advanceTo(session, OffensiveSpaceRetryLandmark.RETRY_WON_GROUND_ASSIGNMENT, 10_000);
            commands += handedOff.commands().size();
            assertThat(handedOff.stopped()).as(handedOff.detail()).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
            CampaignView.Active atGround = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(atGround.economy().groundCombat().pendingAssignment().active())
                    .isTrue();
            assertThat(atGround.economy().groundCombat().pendingAssignment().playerAttack())
                    .isTrue();
            assertThat(atGround.economy().groundCombat().pendingAssignment().battleBodyId())
                    .isEqualTo("mirach.p3");
            assertThat(findBody(atGround, "mirach.p3").ownedByPlayer()).isFalse();

            RunResult exited = policy.advanceTo(session, OffensiveSpaceRetryLandmark.CLEAN_EXIT, 32);
            commands += exited.commands().size();
            assertThat(exited.stopped()).as(exited.detail()).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
            return commands;
        }
    }

    private static BodyEconomyView findBody(CampaignView.Active active, String bodyId) {
        return active.economy().bodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow();
    }

    private static PlayerFleetView findStrike(CampaignView.Active active) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> "Strike".equals(f.name()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Strike fleet not found"));
    }

    private static int spaceShipCount(PlayerFleetView fleet) {
        return fleet.slots().stream()
                .filter(s -> s.row() == 0)
                .mapToInt(FleetSlotRowView::count)
                .sum();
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
}
