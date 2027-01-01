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
import org.openreunion.headless.MorgrulConquestLandmark;
import org.openreunion.headless.MorgrulConquestPolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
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
 * Tier 0 headless continuous playthroughs extending the Hero One campaign through offensive space retry, an offensive
 * Mirach 3 ground defeat and Star Map return, post-ground-loss native reload differential, Home recall and paid ground
 * replacement refit, decisive retry conquest, {@code FACTION_ELIMINATED} -> Story line 35 -> Scene 3 settlement into
 * Stage 5, and settled Stage-5 native reload differential across synthetic and dual-edition runs.
 */
class MorgrulConquestPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();
    private static final long CAMPAIGN_SEED = 808L;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Continuing Hero One campaign loses initial Mirach 3 ground assault with surviving warships, verifies post-ground-loss Star Map reload differentials, recalls and fits paid replacement Battle Tanks, wins decisive conquest into Stage 5 Command Room with systems 4-6 revealed, and verifies settled Stage-5 reload differentials across synthetic and dual-edition runs")
    void naturalMorgrulConquestAndPostLossAndStage5ReloadDifferentials() {
        var scenarios = new ArrayList<PlaythroughScenario>();
        scenarios.add(naturalScenario(PlaythroughMediaMode.SYNTHETIC));
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION)) {
            scenarios.add(naturalScenario(PlaythroughMediaMode.DUAL_EDITION));
        }
        var report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("morgrul-conquest"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
    }

    @Test
    @DisplayName(
            "MorgrulConquestPolicy emits identical full command sequences from settled post-ground-loss STAR_MAP under distinct privileged RNG seeds and reports unmet landmarks on a 40-step budget")
    void postGroundLossPolicyDeterminismAndStepBudgetExhaustion() {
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
        PlaySession setupSession = setupContext.createSyntheticSession(improvements, CAMPAIGN_SEED, setupSaves);
        CampaignPlaythroughStages.startNewCampaign(setupSession, HeroId.HERO_ONE);
        var basePolicy = new MorgrulConquestPolicy();
        RunResult toPostGroundLoss = basePolicy.advanceTo(
                setupSession, MorgrulConquestLandmark.OFFENSIVE_GROUND_DEFEAT_RETURNED_TO_STAR_MAP, 240_000);
        assertThat(toPostGroundLoss.stopped()).as(toPostGroundLoss.detail()).isTrue();
        assertThat(setupSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                setupSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.RequestSave(1, "post-ground-loss-determinism")))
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

        MorgrulConquestPolicy policyA = basePolicy.copy();
        MorgrulConquestPolicy policyB = basePolicy.copy();
        RunResult runA = policyA.advanceTo(sessionA, MorgrulConquestLandmark.GROUND_LOSS_DOCKED_AT_HOME, 10_000);
        RunResult runB = policyB.advanceTo(sessionB, MorgrulConquestLandmark.GROUND_LOSS_DOCKED_AT_HOME, 10_000);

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
                .advanceTo(tightSession, MorgrulConquestLandmark.PAID_GROUND_REPLACEMENTS_FITTED_AND_DISPATCHED, 40);
        assertThat(exhausted.stopped()).isFalse();
        assertThat(exhausted.detail()).contains("Step budget exhausted");
    }

    private static PlaythroughScenario naturalScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "morgrul-conquest-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public String description() {
                return "Natural Morgrul conquest with initial ground loss, paid ground refit, and Stage 5 settlement ("
                        + mode
                        + ")";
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
                                    + " cmds) completed Mirach 3 ground loss, paid ground refit, and Morgrul conquest into Stage 5");
                }
                int steps = new NaturalJourney(context).run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this,
                        steps,
                        2,
                        "Synthetic campaign completed Mirach 3 ground loss, paid ground refit, and Morgrul conquest into Stage 5");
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

            var policy = new MorgrulConquestPolicy();
            RunResult toAssignment =
                    policy.advanceTo(session, MorgrulConquestLandmark.OFFENSIVE_RETRY_GROUND_ASSIGNMENT_READY, 240_000);
            commands += toAssignment.commands().size();
            assertThat(toAssignment.stopped()).as(toAssignment.detail()).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
            int shipsBeforeGroundLoss = spaceShipCount(findStrike(CampaignPlaythroughStages.activeCampaign(session)));
            assertThat(shipsBeforeGroundLoss).isGreaterThanOrEqualTo(5);

            RunResult groundLoss = policy.advanceTo(
                    session, MorgrulConquestLandmark.OFFENSIVE_GROUND_DEFEAT_RETURNED_TO_STAR_MAP, 10_000);
            commands += groundLoss.commands().size();
            assertThat(groundLoss.stopped()).as(groundLoss.detail()).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);

            CampaignView.Active afterLoss = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(afterLoss.economy().starMap().selectedSystemId()).isEqualTo("mirach");
            assertThat(afterLoss.economy().selectedBodyId()).isEqualTo("mirach.p3");
            BodyEconomyView mirachAfterLoss = findBody(afterLoss, "mirach.p3");
            assertThat(mirachAfterLoss.ownedByPlayer()).isFalse();
            assertThat(mirachAfterLoss.visibleOwnerOrdinal()).isPositive();
            PlayerFleetView orbitingStrike = findStrike(afterLoss);
            assertThat(orbitingStrike.status()).isEqualTo(FleetStatus.ORBITING);
            assertThat(orbitingStrike.targetBodyId()).isEqualTo("mirach.p3");
            assertThat(spaceShipCount(orbitingStrike)).isEqualTo(shipsBeforeGroundLoss);
            assertThat(tankCount(orbitingStrike)).isZero();
            assertThat(groundUnitCount(orbitingStrike)).isZero();

            // Checkpoint 1: Post-ground-loss STAR_MAP native reload differential (matched seed + fresh entropy).
            MorgrulConquestPolicy postLossForkCopy = policy.copy();
            SaveCheckpoint.on(session, storage, context, "post-ground-loss-star-map")
                    .slot(1)
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> {
                        assertThat(a.economy().starMap().selectedSystemId()).isEqualTo("mirach");
                        assertThat(a.economy().selectedBodyId()).isEqualTo("mirach.p3");
                        BodyEconomyView body = findBody(a, "mirach.p3");
                        assertThat(body.ownedByPlayer()).isFalse();
                        assertThat(body.visibleOwnerOrdinal()).isPositive();
                        PlayerFleetView s = findStrike(a);
                        assertThat(s.status()).isEqualTo(FleetStatus.ORBITING);
                        assertThat(s.targetBodyId()).isEqualTo("mirach.p3");
                        assertThat(groundUnitCount(s)).isZero();
                    })
                    .matchedContinuation((live, matched) -> {
                        var liveDock = policy.copy()
                                .advanceTo(live, MorgrulConquestLandmark.GROUND_LOSS_DOCKED_AT_HOME, 10_000);
                        var matchedDock = postLossForkCopy
                                .copy()
                                .advanceTo(matched, MorgrulConquestLandmark.GROUND_LOSS_DOCKED_AT_HOME, 10_000);
                        assertThat(liveDock.stopped()).as(liveDock.detail()).isTrue();
                        assertThat(matchedDock.stopped())
                                .as(matchedDock.detail())
                                .isTrue();
                        CampaignView.Active liveActive = CampaignPlaythroughStages.activeCampaign(live);
                        CampaignView.Active matchedActive = CampaignPlaythroughStages.activeCampaign(matched);
                        assertThat(matchedActive.economy().fleets())
                                .isEqualTo(liveActive.economy().fleets());
                        assertThat(matchedActive.economy().bodies())
                                .isEqualTo(liveActive.economy().bodies());
                        assertThat(matchedActive.resources()).isEqualTo(liveActive.resources());
                        assertThat(matchedActive.economy().research().projects())
                                .isEqualTo(liveActive.economy().research().projects());
                        assertThat(matchedActive.economy().research().activeInventionId())
                                .isEqualTo(liveActive.economy().research().activeInventionId());
                        assertThat(matchedActive.economy().research().developerAwayTimer())
                                .isEqualTo(liveActive.economy().research().developerAwayTimer());
                        assertThat(matchedActive.economy().research().developerAvailable())
                                .isEqualTo(liveActive.economy().research().developerAvailable());
                        assertThat(matchedActive.economy().research().developerHiredWithExperience())
                                .isEqualTo(liveActive.economy().research().developerHiredWithExperience());
                        assertThat(matchedActive.economy().research().deviceRevealed())
                                .isEqualTo(liveActive.economy().research().deviceRevealed());
                        assertThat(matchedActive.economy().selectedBodyId())
                                .isEqualTo(liveActive.economy().selectedBodyId());
                    })
                    .freshEntropy(divergent -> {
                        var cont = postLossForkCopy
                                .copy()
                                .advanceTo(divergent, MorgrulConquestLandmark.GROUND_LOSS_DOCKED_AT_HOME, 10_000);
                        assertThat(cont.stopped()).as(cont.detail()).isTrue();
                    })
                    .verify();

            RunResult docked = policy.advanceTo(session, MorgrulConquestLandmark.GROUND_LOSS_DOCKED_AT_HOME, 10_000);
            commands += docked.commands().size();
            assertThat(docked.stopped()).as(docked.detail()).isTrue();
            assertThat(findStrike(CampaignPlaythroughStages.activeCampaign(session))
                            .status())
                    .isEqualTo(FleetStatus.DOCKED);

            RunResult dispatched = policy.advanceTo(
                    session, MorgrulConquestLandmark.PAID_GROUND_REPLACEMENTS_FITTED_AND_DISPATCHED, 80_000);
            commands += dispatched.commands().size();
            assertThat(dispatched.stopped()).as(dispatched.detail()).isTrue();
            PlayerFleetView retryStrike = findStrike(CampaignPlaythroughStages.activeCampaign(session));
            assertThat(retryStrike.targetBodyId()).isEqualTo("mirach.p3");
            assertThat(retryStrike.status()).isEqualTo(FleetStatus.ORBITING);
            assertThat(tankCount(retryStrike)).isEqualTo(20);

            RunResult conquered = policy.advanceTo(session, MorgrulConquestLandmark.MORGRUL_CONQUERED, 25_000);
            commands += conquered.commands().size();
            assertThat(conquered.stopped()).as(conquered.detail()).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            CampaignView.Active stage5 = CampaignPlaythroughStages.activeCampaign(session);
            assertThat(stage5.storyGrade()).isEqualTo(5);
            assertThat(stage5.economy().starMap().systemKnowledge().get("antares"))
                    .isEqualTo(SystemKnowledge.DISCOVERED);
            assertThat(stage5.economy().starMap().systemKnowledge().get("orionis"))
                    .isEqualTo(SystemKnowledge.DISCOVERED);
            assertThat(stage5.economy().starMap().systemKnowledge().get("lyrae"))
                    .isEqualTo(SystemKnowledge.DISCOVERED);
            BodyEconomyView claimedMirach3 = findBody(stage5, "mirach.p3");
            assertThat(claimedMirach3.ownedByPlayer()).isTrue();
            assertThat(claimedMirach3.spyShips()).isZero();
            assertThat(stage5.localForces().stream()
                            .filter(lf -> "mirach.p3".equals(lf.bodyId()))
                            .findFirst()
                            .orElseThrow()
                            .capacityThousands())
                    .isZero();
            assertThat(stage5.economy().research().projects().stream()
                            .filter(p -> "pirate-ship".equals(p.inventionId()))
                            .findFirst()
                            .orElseThrow()
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
            assertThat(stage5.economy().research().projects().stream()
                            .filter(p -> "ion-cannon".equals(p.inventionId()))
                            .findFirst()
                            .orElseThrow()
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.UNKNOWN);

            // Checkpoint 2: Settled Stage 5 COMMAND_ROOM native reload differential (prior to Antares/Orionis/Lyrae
            // exploration).
            SaveCheckpoint.on(session, storage, context, "settled-stage5-command-room")
                    .slot(2)
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> {
                        assertThat(a.storyGrade()).isEqualTo(5);
                        assertThat(a.economy().starMap().systemKnowledge().get("antares"))
                                .isEqualTo(SystemKnowledge.DISCOVERED);
                        assertThat(a.economy().starMap().systemKnowledge().get("orionis"))
                                .isEqualTo(SystemKnowledge.DISCOVERED);
                        assertThat(a.economy().starMap().systemKnowledge().get("lyrae"))
                                .isEqualTo(SystemKnowledge.DISCOVERED);
                        assertThat(findBody(a, "mirach.p3").ownedByPlayer()).isTrue();
                    })
                    .matchedContinuation((live, matched) -> {
                        int targetHours =
                                CampaignPlaythroughStages.activeCampaign(live).elapsedHours() + 4;
                        CampaignPlaythroughStages.advanceHoursUntil(
                                live,
                                32,
                                a -> a.elapsedHours() >= targetHours
                                        && a.pendingNotice() instanceof PendingNoticeView.None,
                                (_, _) -> Decision.ACKNOWLEDGE,
                                new ArrayList<>());
                        CampaignPlaythroughStages.advanceHoursUntil(
                                matched,
                                32,
                                a -> a.elapsedHours() >= targetHours
                                        && a.pendingNotice() instanceof PendingNoticeView.None,
                                (_, _) -> Decision.ACKNOWLEDGE,
                                new ArrayList<>());
                        assertThat(CampaignPlaythroughStages.activeCampaign(matched)
                                        .economy()
                                        .bodies())
                                .isEqualTo(CampaignPlaythroughStages.activeCampaign(live)
                                        .economy()
                                        .bodies());
                    })
                    .freshEntropy(divergent -> {
                        int targetDivHours = CampaignPlaythroughStages.activeCampaign(divergent)
                                        .elapsedHours()
                                + 2;
                        CampaignPlaythroughStages.advanceHoursUntil(
                                divergent,
                                16,
                                a -> a.elapsedHours() >= targetDivHours
                                        && a.pendingNotice() instanceof PendingNoticeView.None,
                                (_, _) -> Decision.ACKNOWLEDGE,
                                new ArrayList<>());
                        CampaignView.Active postAdvance = CampaignPlaythroughStages.activeCampaign(divergent);
                        assertThat(postAdvance.storyGrade()).isEqualTo(5);
                        assertThat(findBody(postAdvance, "mirach.p3").ownedByPlayer())
                                .isTrue();
                        assertThat(postAdvance
                                        .economy()
                                        .starMap()
                                        .systemKnowledge()
                                        .get("antares"))
                                .isEqualTo(SystemKnowledge.DISCOVERED);
                        assertThat(postAdvance
                                        .economy()
                                        .starMap()
                                        .systemKnowledge()
                                        .get("orionis"))
                                .isEqualTo(SystemKnowledge.DISCOVERED);
                        assertThat(postAdvance
                                        .economy()
                                        .starMap()
                                        .systemKnowledge()
                                        .get("lyrae"))
                                .isEqualTo(SystemKnowledge.DISCOVERED);
                    })
                    .verify();

            RunResult exited = policy.advanceTo(session, MorgrulConquestLandmark.CLEAN_EXIT, 32);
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

    private static int tankCount(PlayerFleetView fleet) {
        return fleet.slots().stream()
                .filter(s -> s.row() == 1 && s.slotIndex() == 1)
                .findFirst()
                .map(FleetSlotRowView::count)
                .orElse(0);
    }

    private static int groundUnitCount(PlayerFleetView fleet) {
        return fleet.slots().stream()
                .filter(s -> s.row() == 1)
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
