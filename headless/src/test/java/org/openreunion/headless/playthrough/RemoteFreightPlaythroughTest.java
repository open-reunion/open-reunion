package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.headless.CampaignPlaythroughPolicy;
import org.openreunion.headless.RemoteFreightLandmark;
import org.openreunion.headless.RemoteFreightPolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.StartingHomeOres;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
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
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Tier 0 headless playthroughs for remote freight and paid remote colonisation. The natural journey starts from an
 * ordinary funded New Game and builds, deploys, mines, hauls and unloads Apollo ore, earns Control Centre knowledge,
 * trains developer physics through university tuition, hires a Rank 2 builder, purchases and completes paid Apollo
 * founding across a pending-colony save checkpoint, places starter and farming facilities, and sustains power, housing,
 * and food across 24 consecutive hours. The constructed control starts from a stocked home to verify remote miner
 * station deployment, signed cargo ore and generic item transfers, spaceport item gating, cargo save/load round-trip,
 * and empty-hold disband guards.
 */
class RemoteFreightPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final StartingHomeOres FREIGHT_ORES = new StartingHomeOres(8_000, 8_000, 8_000, 8_000, 1_500, 1_500);
    private static final String HOME = "amnesty.p5";
    private static final String APOLLO = "amnesty.p5.m1";
    private static final long NATURAL_SEED = 909L;
    private static final long LOAD_ENTROPY = 505L;
    private static final int BUDGET = 60_000;
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Constructed stocked-home control deploys miner station on Apollo, accrues remote ore, transfers signed ores and items, gates disband, and round-trips native saves")
    void constructedRemoteFreightDeploymentTransfersAndPersistence() {
        var suiteReport = PlaythroughSuiteRunner.run(
                List.of(remoteFreightScenario()),
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("remote-freight-suite"),
                MediaEditionSupport.mediaRoots());

        assertThat(suiteReport.allPassed()).as(suiteReport.toMarkdownSummary()).isTrue();
        assertThat(suiteReport.passedCount()).isEqualTo(1L);
        assertThat(suiteReport.failedCount()).isZero();
    }

    @Test
    @DisplayName(
            "Ordinary funded Hero One New Game hauls Apollo ore home, earns Control Centre, buys and sustains a paid colony with reload parity on Floppy, English CD and a resource-free control")
    void naturalFundedRemoteFreightJourney() {
        var report = PlaythroughSuiteRunner.run(
                List.of(
                        naturalScenario(PlaythroughMediaMode.SYNTHETIC),
                        naturalScenario(PlaythroughMediaMode.DUAL_EDITION)),
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("natural-freight-suite"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        long expectedPasses = MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION) ? 2 : 1;
        assertThat(report.passedCount()).isEqualTo(expectedPasses);
        assertThat(report.skippedCount()).isEqualTo(2 - expectedPasses);
    }

    private static PlaythroughScenario naturalScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "natural-remote-freight-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return "natural-new-game / independent expansion route, " + RemoteFreightPolicy.POLICY_ID
                        + ", with in-run save-differential checkpoints";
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
                    floppy.play();
                    cd.play();
                    assertThat(cd.observations)
                            .usingRecursiveComparison()
                            .ignoringFieldsMatchingRegexes(
                                    ".*(sessionId|mediaState|campaignId|lastCommandElapsedHours|saveRequestStatus)")
                            .isEqualTo(floppy.observations);
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppy.steps + cd.steps,
                            6,
                            "Both editions settled all remote freight and paid colony landmarks and matched public observations");
                }
                var synthetic = new NaturalJourney(context);
                synthetic.play();
                return PlaythroughScenarioResult.verifiedVictory(
                        this,
                        synthetic.steps,
                        3,
                        "Resource-free remote freight and paid colony journey settled all landmarks");
            }
        };
    }

    private static PlaythroughScenarioContext edition(
            PlaythroughScenarioContext context, Path root, PlaythroughMediaMode mode) {
        var work = context.createIsolatedDir(mode.name());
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
        private final PlaySession session;
        private final RemoteFreightPolicy policy = new RemoteFreightPolicy();
        private final List<SessionProjection> observations = new ArrayList<>();
        private int steps;

        NaturalJourney(PlaythroughScenarioContext context) {
            this.context = context;
            this.storage = new InMemorySaveStorage();
            if (context.mediaBinding() instanceof MediaBinding.Synthetic) {
                session = context.createSyntheticLoadSession(NATURAL_SEED, storage, () -> LOAD_ENTROPY);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewGameSetup());
                for (Improvement improvement : Improvement.values()) {
                    CampaignPlaythroughStages.apply(session, new GameCommand.SetImprovement(improvement, false));
                }
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToEntryMenu());
            } else {
                session = context.createMediaSession(
                        ImprovementSelections.allOff(), RECIPE, NATURAL_SEED, storage, () -> LOAD_ENTROPY);
            }
        }

        void play() throws IOException {
            assertThat(projection().campaignCreated()).isFalse();
            drive(policy, session, RemoteFreightLandmark.LOCAL_FLIGHT_READY, a -> a.elapsedHours() == 0);
            assertThat(active().resources().credits()).isEqualTo(120_000);
            assertThat(active().economy().homeItemStock())
                    .doesNotContainKeys("satellite", "transfer-ship", "miner-station");
            assertThat(active().economy().fleets().playerFleets()).isEmpty();

            drive(policy, session, RemoteFreightLandmark.LOCAL_FLIGHT_READY, _ -> false);
            assertThat(research(session, "miner-station")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(research(session, "transfer-ship")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(active().economy().homeItemStock()).containsEntry("transfer-ship", 1);
            assertThat(active().economy().homeItemStock()).doesNotContainKey("miner-station");

            drive(policy, session, RemoteFreightLandmark.MINER_STATION_BUILT, _ -> false);
            assertThat(active().economy().homeItemStock()).containsEntry("miner-station", 1);
            assertThat(active().economy().fleets().playerFleets()).isEmpty();

            drive(policy, session, RemoteFreightLandmark.TRADE_GROUP_FITTED, _ -> false);
            var hauler = hauler(active());
            assertThat(hauler.status()).isEqualTo(FleetStatus.DOCKED);
            assertThat(hauler.targetBodyId()).isEqualTo(HOME);
            assertThat(hauler.hasFlightCapableShip()).isTrue();
            assertThat(active().economy().homeItemStock().getOrDefault("miner-station", 0))
                    .isZero();
            assertThat(active().economy().body(APOLLO).orElseThrow().ownedByPlayer())
                    .isFalse();
            assertThat(research(session, "control-centre")).isEqualTo(ResearchKnowledge.UNKNOWN);

            drive(policy, session, RemoteFreightLandmark.APOLLO_OUTPOST_DEPLOYED, _ -> false);
            var deployed = active();
            assertThat(deployed.economy().body(APOLLO).orElseThrow().ownedByPlayer())
                    .isTrue();
            assertThat(deployed.economy().body(APOLLO).orElseThrow().deployedDroids())
                    .isEqualTo(1);
            assertThat(ore(deployed.economy().body(APOLLO).orElseThrow().ores()))
                    .isZero();
            assertThat(research(session, "control-centre")).isEqualTo(ResearchKnowledge.UNKNOWN);

            var deployedPolicy = policy.copy();
            checkpoint(1, "apollo-outpost-deployed")
                    .matchedContinuation((reference, restored) -> {
                        drive(policy, reference, RemoteFreightLandmark.CONTROL_CENTRE_IDEA_RECEIVED, _ -> false);
                        drive(deployedPolicy, restored, RemoteFreightLandmark.CONTROL_CENTRE_IDEA_RECEIVED, _ -> false);
                        assertThat(research(reference, "control-centre")).isNotEqualTo(ResearchKnowledge.UNKNOWN);
                        assertParity(reference, restored);
                    })
                    .verify();
            assertThat(research(session, "control-centre")).isNotEqualTo(ResearchKnowledge.DONE);

            drive(policy, session, RemoteFreightLandmark.APOLLO_ORE_LOADED, a -> dockedAt(a, APOLLO));
            var apolloBefore = active().economy().body(APOLLO).orElseThrow().ores();
            long creditsBeforeLoad = active().resources().credits();
            assertThat(ore(apolloBefore)).isGreaterThanOrEqualTo(100);
            assertThat(ore(hauler(active()).cargoOres())).isZero();

            drive(policy, session, RemoteFreightLandmark.APOLLO_ORE_LOADED, _ -> false);
            var loaded = hauler(active());
            var apolloAfter = active().economy().body(APOLLO).orElseThrow().ores();
            assertThat(ore(loaded.cargoOres())).isGreaterThanOrEqualTo(100);
            assertThat(ore(apolloBefore) - ore(apolloAfter)).isEqualTo(ore(loaded.cargoOres()));
            assertThat(active().resources().credits()).isEqualTo(creditsBeforeLoad);
            assertThat(CampaignPlaythroughStages.submitRaw(
                                    session, new GameCommand.TransferCargoItem(loaded.id(), 12, true))
                            .status())
                    .isEqualTo(CommandStatus.REJECTED);
            apply(new GameCommand.OpenGroupComposition(false));
            assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.DisbandFleetGroup(loaded.id()))
                            .status())
                    .isEqualTo(CommandStatus.REJECTED);

            drive(policy, session, RemoteFreightLandmark.ORE_UNLOADED_AT_HOME, a -> inTransitHome(a));
            long carried = ore(hauler(active()).cargoOres());
            assertThat(carried).isEqualTo(ore(loaded.cargoOres()));
            assertThat(active().economy().body(APOLLO).orElseThrow().ownedByPlayer())
                    .isTrue();

            var hauled = policy.copy();
            var freshHaul = policy.copy();
            checkpoint(2, "laden-haul-in-transit")
                    .matchedContinuation((reference, restored) -> {
                        unloadChecked(policy, reference, carried);
                        unloadChecked(hauled, restored, carried);
                        assertParity(reference, restored);
                    })
                    .freshEntropy(restored -> unloadChecked(freshHaul, restored, carried))
                    .verify();
            var home = hauler(active());
            assertThat(home.status()).isEqualTo(FleetStatus.DOCKED);
            assertThat(ore(home.cargoOres())).isZero();
            apply(new GameCommand.OpenGroupComposition(false));
            assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.DisbandFleetGroup(home.id()))
                            .status())
                    .isEqualTo(CommandStatus.REJECTED);

            // Live Control Centre guard before completion; no manufactured stock created at any point.
            assertThat(research(session, "control-centre")).isNotEqualTo(ResearchKnowledge.DONE);
            assertThat(active().economy().homeItemStock()).doesNotContainKey("control-centre");
            CommandOutcome blockedByControlCentre =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.OpenColonisation(APOLLO));
            assertThat(blockedByControlCentre.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(blockedByControlCentre.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            assertThat(blockedByControlCentre.detail()).contains("Control Centre");

            drive(policy, session, RemoteFreightLandmark.CONTROL_CENTRE_RESEARCHED, _ -> false);
            assertThat(research(session, "control-centre")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(active().economy().personnel().developerSkills().get(ResearchDiscipline.PHYSICS))
                    .isGreaterThanOrEqualTo(4);
            assertThat(active().economy().homeItemStock()).doesNotContainKey("control-centre");

            // Live Grade 1 builder rank guard before hiring Rank 2 builder Elanor Brady.
            assertThat(active().economy().personnel().appointments().get(StaffRole.BUILDER))
                    .isEqualTo("arwen-nielson");
            CommandOutcome rankTooLow =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.OpenColonisation(APOLLO));
            assertThat(rankTooLow.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(rankTooLow.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            assertThat(rankTooLow.localisedDetail()).isEqualTo(LocalisedText.of(TextKey.REJECT_COLONISATION_BUILDER));

            // Advance until Rank 2 builder is hired and package budget is available, then test failed spend and cancel.
            drive(
                    policy,
                    session,
                    RemoteFreightLandmark.PAID_COLONY_PURCHASED,
                    a -> "elanor-brady"
                                    .equals(a.economy()
                                            .personnel()
                                            .appointments()
                                            .get(StaffRole.BUILDER))
                            && a.resources().credits() >= 121_000L);
            long creditsBeforePurchase = active().resources().credits();
            apply(new GameCommand.OpenColonisation(APOLLO));
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COLONISATION);
            assertThat(active().economy().colonisationEditor().totalCost()).isEqualTo(100_000L);
            boolean testedInsufficientFunds = false;
            for (int slot : List.of(1, 3, 5, 2, 4, 6)) {
                CommandOutcome toggle =
                        CampaignPlaythroughStages.submitRaw(session, new GameCommand.ToggleColonisationStarter(slot));
                if (toggle.status() == CommandStatus.REJECTED) {
                    assertThat(toggle.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
                    assertThat(toggle.detail()).contains("Insufficient credits");
                    testedInsufficientFunds = true;
                    break;
                }
                steps++;
            }
            if (creditsBeforePurchase < 192_000L) {
                assertThat(testedInsufficientFunds).isTrue();
            }
            apply(new GameCommand.CancelColonisation());
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(active().resources().credits()).isEqualTo(creditsBeforePurchase);
            assertThat(active().economy().body(APOLLO).orElseThrow().foundingPending())
                    .isFalse();
            assertThat(active().economy().starterTasks()).isEmpty();

            drive(policy, session, RemoteFreightLandmark.PAID_COLONY_PURCHASED, _ -> false);
            assertThat(active().resources().credits()).isEqualTo(creditsBeforePurchase - 121_000L);
            BodyEconomyView pendingApollo = active().economy().body(APOLLO).orElseThrow();
            assertThat(pendingApollo.foundingPending()).isTrue();
            assertThat(pendingApollo.founded()).isFalse();
            assertThat(pendingApollo.foundingHoursRemaining()).isGreaterThan(0);
            assertThat(pendingApollo.deployedDroids()).isEqualTo(1);
            assertThat(active().economy().starterTasks()).singleElement().satisfies(task -> {
                assertThat(task.bodyId()).isEqualTo(APOLLO);
                assertThat(task.active()).isFalse();
                assertThat(task.timers()).containsExactly(0, 1, 0, 1, 0, 1);
            });
            assertThat(active().localForces()).anySatisfy(lf -> {
                assertThat(lf.bodyId()).isEqualTo(APOLLO);
                assertThat(lf.capacityThousands()).isZero();
                assertThat(lf.units().values().stream()
                                .mapToInt(Integer::intValue)
                                .sum())
                        .isZero();
            });

            var pendingPolicy = policy.copy();
            var freshPendingPolicy = policy.copy();
            checkpoint(3, "pending-remote-colony")
                    .matchedContinuation((reference, restored) -> {
                        drive(policy, reference, RemoteFreightLandmark.COLONY_FOUNDED, _ -> false);
                        drive(pendingPolicy, restored, RemoteFreightLandmark.COLONY_FOUNDED, _ -> false);
                        assertFoundedApollo(reference);
                        assertFoundedApollo(restored);
                        assertParity(reference, restored);
                    })
                    .freshEntropy(restored -> {
                        drive(freshPendingPolicy, restored, RemoteFreightLandmark.COLONY_FOUNDED, _ -> false);
                        assertFoundedApollo(restored);
                    })
                    .verify();

            drive(policy, session, RemoteFreightLandmark.COLONY_SUSTAINABLE, _ -> false);
            assertThat(active().economy().starterTasks()).isEmpty();
            List<FacilityView> apolloFacilities = active().economy().facilities().stream()
                    .filter(f -> APOLLO.equals(f.bodyId()))
                    .toList();
            assertThat(apolloFacilities)
                    .extracting(FacilityView::typeId)
                    .contains("miner-station", "command-centre", "windtrap", "mine", "housing", "farm")
                    .doesNotContain("nuclear-generator", "builder-plant", "radar");
            assertThat(apolloFacilities).allSatisfy(facility -> {
                assertThat(facility.column()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);
                assertThat(facility.row()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);
                assertThat(facility.remainingWork()).isZero();
                assertThat(facility.powered()).isTrue();
            });
            BodyEconomyView sustainedApollo = active().economy().body(APOLLO).orElseThrow();
            assertThat(sustainedApollo.founded()).isTrue();
            assertThat(sustainedApollo.population()).isGreaterThanOrEqualTo(2_000);
            assertThat(sustainedApollo.foodShortage()).isFalse();
            assertThat(sustainedApollo.housingShortage()).isFalse();
            assertThat(sustainedApollo.livingCapacity()).isGreaterThanOrEqualTo(sustainedApollo.population());
            assertThat(sustainedApollo.foodCapacity()).isGreaterThanOrEqualTo(sustainedApollo.population());
            assertThat(sustainedApollo.storageCapacityPerOre()).isEqualTo(20_000L);

            drive(policy, session, RemoteFreightLandmark.CLEAN_EXIT, _ -> false);
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
        }

        private static void assertFoundedApollo(PlaySession target) {
            BodyEconomyView foundedApollo = CampaignPlaythroughStages.activeCampaign(target)
                    .economy()
                    .body(APOLLO)
                    .orElseThrow();
            assertThat(foundedApollo.founded()).isTrue();
            assertThat(foundedApollo.foundingPending()).isFalse();
            assertThat(foundedApollo.population()).isBetween(2_000, 4_999);
            assertThat(foundedApollo.development()).isEqualTo(20);
            assertThat(foundedApollo.taxRate()).isEqualTo(3);
            assertThat(foundedApollo.deployedDroids()).isEqualTo(1);
        }

        private void unloadChecked(RemoteFreightPolicy actor, PlaySession target, long carried) {
            drive(
                    actor,
                    target,
                    RemoteFreightLandmark.ORE_UNLOADED_AT_HOME,
                    a -> dockedAt(a, HOME) && ore(cargo(a)) > 0);
            var before = CampaignPlaythroughStages.activeCampaign(target);
            assertThat(ore(cargo(before))).isEqualTo(carried);
            var unload = drive(actor, target, RemoteFreightLandmark.ORE_UNLOADED_AT_HOME, _ -> false);
            assertThat(unload.commands())
                    .filteredOn(GameCommand.TransferCargoOre.class::isInstance)
                    .isNotEmpty()
                    .allSatisfy(command -> assertThat(((GameCommand.TransferCargoOre) command).toPlanet())
                            .isTrue());
            var after = CampaignPlaythroughStages.activeCampaign(target);
            assertThat(ore(cargo(after))).isZero();
            assertThat(ore(after.resources()) - ore(before.resources())).isEqualTo(carried);
            assertThat(after.resources().credits()).isEqualTo(before.resources().credits());
        }

        private CampaignPlaythroughPolicy.RunResult drive(
                RemoteFreightPolicy actor,
                PlaySession target,
                RemoteFreightLandmark landmark,
                Predicate<CampaignView.Active> stop) {
            var run = actor.advanceUntil(
                    target, landmark, p -> p.campaign() instanceof CampaignView.Active a && stop.test(a), BUDGET);
            assertThat(run.stopped()).as(run.detail()).isTrue();
            assertThat(run.projection().health()).isEqualTo(SessionHealth.HEALTHY);
            steps += run.steps();
            if (target == session) {
                observations.add(run.projection());
            }
            return run;
        }

        private SaveCheckpoint checkpoint(int slot, String label) {
            return SaveCheckpoint.on(session, storage, context, label)
                    .slot(slot)
                    .mediaRecipe(RECIPE);
        }

        private void apply(GameCommand command) {
            CampaignPlaythroughStages.apply(session, command);
            steps++;
        }

        private CampaignView.Active active() {
            return CampaignPlaythroughStages.activeCampaign(session);
        }

        private SessionProjection projection() {
            return session.gateway().readProjection();
        }
    }

    private static void assertParity(PlaySession reference, PlaySession restored) {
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
    }

    private static ResearchKnowledge research(PlaySession target, String inventionId) {
        return CampaignPlaythroughStages.findResearch(CampaignPlaythroughStages.activeCampaign(target), inventionId)
                .knowledge();
    }

    private static PlayerFleetView hauler(CampaignView.Active active) {
        return active.economy().fleets().playerFleets().stream()
                .filter(fleet -> "Apollo Hauler".equals(fleet.name()))
                .findFirst()
                .orElseThrow();
    }

    private static CampaignResources cargo(CampaignView.Active active) {
        return hauler(active).cargoOres();
    }

    private static boolean dockedAt(CampaignView.Active active, String bodyId) {
        return active.economy().fleets().playerFleets().stream()
                .anyMatch(fleet -> "Apollo Hauler".equals(fleet.name())
                        && fleet.status() == FleetStatus.DOCKED
                        && bodyId.equals(fleet.targetBodyId()));
    }

    private static boolean inTransitHome(CampaignView.Active active) {
        return active.economy().fleets().playerFleets().stream()
                .anyMatch(fleet -> "Apollo Hauler".equals(fleet.name())
                        && fleet.status() == FleetStatus.IN_TRANSIT
                        && HOME.equals(fleet.targetBodyId())
                        && ore(fleet.cargoOres()) > 0);
    }

    private static long ore(CampaignResources ores) {
        return ores.detoxin() + ores.energon() + ores.kremir() + ores.lepitium() + ores.raenium() + ores.texon();
    }

    private static PlaythroughScenario remoteFreightScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "remote-freight-haulage";
            }

            @Override
            public String description() {
                return "Deploy remote miner station on Apollo, mine ore, transfer cargo ores/items, and round-trip native save";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 909L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;
                NewGameSeed stockedSeed =
                        CampaignPlaythroughStages.loadSeedWithStockedHome(context.catalogue(), 300_000L, FREIGHT_ORES);
                var ctx = new PlaythroughScenarioContext(
                        context.catalogue(),
                        stockedSeed,
                        context.scenarioWorkDir(),
                        context.saveDir(),
                        context.mediaBinding());
                var storage = new InMemorySaveStorage();
                PlaySession session = ctx.createSyntheticSession(ImprovementSelections.allOff(), seed(), storage);

                CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewGameSetup());
                CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceFromNewGameSetup());
                CampaignPlaythroughStages.apply(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
                steps += 3;
                steps += CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
                steps += CampaignPlaythroughStages.hireCandidate(session, "arwen-nielson");
                steps += CampaignPlaythroughStages.hireCandidate(session, "bruce-jordan");

                // Build Observatory, power, and Spaceport prerequisite chain at Home so Apollo mines and Home handles
                // cargo items.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenColonySurface());
                placeFirstOpenSite(session, HOME, "observatory");
                placeFirstOpenSite(session, HOME, "nuclear-generator");
                placeFirstOpenSite(session, HOME, "nuclear-generator");
                placeFirstOpenSite(session, HOME, "builder-plant");
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 6;
                var seen = new ArrayList<PendingNoticeView>();
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        250,
                        a -> a.economy().facilities().stream()
                                        .anyMatch(f -> HOME.equals(f.bodyId())
                                                && "observatory".equals(f.typeId())
                                                && f.powered())
                                && a.economy().facilities().stream()
                                        .anyMatch(f -> HOME.equals(f.bodyId())
                                                && "builder-plant".equals(f.typeId())
                                                && f.remainingWork() == 0)
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenColonySurface());
                placeFirstOpenSite(session, HOME, "vehicle-plant");
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 3;
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        250,
                        a -> a.economy().facilities().stream()
                                        .anyMatch(f -> HOME.equals(f.bodyId())
                                                && "vehicle-plant".equals(f.typeId())
                                                && f.remainingWork() == 0)
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenColonySurface());
                placeFirstOpenSite(session, HOME, "spaceport");
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 3;
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        250,
                        a -> a.economy().facilities().stream()
                                        .anyMatch(f -> HOME.equals(f.bodyId())
                                                && "spaceport".equals(f.typeId())
                                                && f.remainingWork() == 0)
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);

                // Survey Apollo with a satellite so remote mining yields positive ore output.
                steps += CampaignPlaythroughStages.startResearch(session, "satellite");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        40,
                        a -> CampaignPlaythroughStages.findResearch(a, "satellite")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                steps += CampaignPlaythroughStages.orderManufacturing(session, "satellite", 1);
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        40,
                        a -> a.economy().homeItemStock().getOrDefault("satellite", 0) >= 1
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
                CampaignPlaythroughStages.apply(session, new GameCommand.DeployStockSatellite(APOLLO));
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 3;
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        400,
                        a -> a.knownBodies().stream().anyMatch(b -> APOLLO.equals(b.bodyId()) && b.infoLevel() >= 40)
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);

                // Research and build Miner Station + Transfer Ship + Miner Droid for freight ops.
                steps += CampaignPlaythroughStages.startResearch(session, "miner-station");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        40,
                        a -> CampaignPlaythroughStages.findResearch(a, "miner-station")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        80,
                        a -> CampaignPlaythroughStages.findResearch(a, "transfer-ship")
                                        .knowledge()
                                != ResearchKnowledge.UNKNOWN,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                steps += CampaignPlaythroughStages.startResearch(session, "transfer-ship");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        180,
                        a -> CampaignPlaythroughStages.findResearch(a, "transfer-ship")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                steps += CampaignPlaythroughStages.orderManufacturing(session, "transfer-ship", 1);
                steps += CampaignPlaythroughStages.orderManufacturing(session, "miner-station", 1);
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        160,
                        a -> a.economy().homeItemStock().getOrDefault("transfer-ship", 0) >= 1
                                && a.economy().homeItemStock().getOrDefault("miner-station", 0) >= 1
                                && a.economy().homeItemStock().getOrDefault("miner-droid", 0) >= 1
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);

                // Create Trade fleet, equip Transfer Ship + Miner Station, keep docked on planet 5 -> deploy on Apollo.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenShipInfo());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewFleetEditor());
                CampaignPlaythroughStages.apply(session, new GameCommand.SetNewFleetEditorName("Apollo Hauler"));
                CampaignPlaythroughStages.apply(session, new GameCommand.CommitNewFleetGroup());
                steps += 4;
                String fleetId = CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .fleets()
                        .selectedMobileFleetId();
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 1));
                CampaignPlaythroughStages.apply(
                        session,
                        new GameCommand.AdjustGroupAttachment(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 3, 1));
                steps += 2;

                CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
                CampaignPlaythroughStages.apply(session, new GameCommand.SelectBody(APOLLO));
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenColonyInfo());
                CampaignPlaythroughStages.apply(session, new GameCommand.DeployMinerStation(APOLLO));
                steps += 4;

                // Acknowledge any immediate control/idea notice settled after station deployment.
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        2,
                        a -> a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);

                CampaignView.Active afterDeploy = CampaignPlaythroughStages.activeCampaign(session);
                BodyEconomyView apolloEco = afterDeploy.economy().body(APOLLO).orElseThrow();
                assertThat(apolloEco.ownedByPlayer()).isTrue();
                assertThat(afterDeploy.economy().facilities())
                        .anyMatch(f -> APOLLO.equals(f.bodyId()) && "miner-station".equals(f.typeId()));
                LocalForceView homeLocal = afterDeploy.localForces().stream()
                        .filter(lf -> HOME.equals(lf.bodyId()))
                        .findFirst()
                        .orElseThrow();
                assertThat(homeLocal.items()).hasSize(13).containsOnly(0);

                // Open Cargo Manifest at Home, load 100 Detoxin onto Hauler, guard Disband while holding ore.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenShipInfo());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCargoManifest());
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.TransferCargoOre(fleetId, OreKind.DETOXIN, false, true));
                steps += 3;

                CampaignPlaythroughStages.apply(session, new GameCommand.OpenGroupComposition(false));
                assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.DisbandFleetGroup(fleetId))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                steps += 2;

                // Fly to Apollo and dock cleanly on Apollo to test spaceport-gated item transfer & remote ore.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
                CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
                CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(fleetId, APOLLO));
                steps += 4;
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        80,
                        a -> a.economy().fleets().playerFleets().getFirst().status() == FleetStatus.ORBITING
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
                CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
                steps += 2;

                // At Apollo without founded colony/spaceport/local force: ore unload works, item transfer refuses.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCargoManifest());
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.TransferCargoOre(fleetId, OreKind.DETOXIN, true, true));
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .body(APOLLO)
                                .orElseThrow()
                                .ores()
                                .detoxin())
                        .isEqualTo(100L);
                assertThat(CampaignPlaythroughStages.submitRaw(
                                        session, new GameCommand.TransferCargoItem(fleetId, 12, true))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.TransferCargoOre(fleetId, OreKind.DETOXIN, false, false));
                steps += 4;

                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
                CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(1, "remote-freight-save"));
                steps += 2;

                var loadResult = storage.read(new SaveSlot.ManualSlot(1), CATALOGUE);
                assertThat(loadResult).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
                var decoded = ((SaveStorage.LoadResult.Loaded) loadResult).snapshot();
                assertThat(decoded.facilities())
                        .anyMatch(f -> APOLLO.equals(f.installation()
                                        .site()
                                        .body()
                                        .toBodyId()
                                        .value())
                                && f.installation().site().column() == SurfaceTerrain.UNPLACED_COORD
                                && f.installation().site().row() == SurfaceTerrain.UNPLACED_COORD);

                CampaignView.Active beforeSave = CampaignPlaythroughStages.activeCampaign(session);
                CampaignView.Active reloaded = CampaignPlaythroughStages.activeCampaign(session);
                PlayerFleetView haulerAfter =
                        reloaded.economy().fleets().playerFleets().getFirst();
                assertThat(haulerAfter.cargoOres().detoxin()).isEqualTo(100L);

                // Reload Slot 1 into a fresh PlaySession and assert full CampaignView parity before continuing.
                PlaySession restoredSession =
                        ctx.createSyntheticSession(ImprovementSelections.allOff(), seed(), storage);
                CampaignPlaythroughStages.apply(restoredSession, new GameCommand.OpenEntryDisk());
                CampaignPlaythroughStages.apply(restoredSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
                CampaignView.Active restored = CampaignPlaythroughStages.activeCampaign(restoredSession);
                assertThat(restored)
                        .usingRecursiveComparison()
                        .ignoringFields(
                                "lastCommandElapsedHours",
                                "economy.research.commandRoomHologramCue",
                                "economy.research.commandRoomHologramVecOrdinal")
                        .isEqualTo(beforeSave);
                session = restoredSession;

                // Unload remaining 1 detoxin on Apollo, return to Home, research miner-droid, load & unload slot 12,
                // then disband cleanly.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenShipInfo());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCargoManifest());
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.TransferCargoOre(fleetId, OreKind.DETOXIN, true, false));
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
                CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
                CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(fleetId, HOME));
                steps += 7;
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        80,
                        a -> HOME.equals(a.economy()
                                        .fleets()
                                        .playerFleets()
                                        .getFirst()
                                        .targetBodyId())
                                && a.economy()
                                                .fleets()
                                                .playerFleets()
                                                .getFirst()
                                                .status()
                                        == FleetStatus.ORBITING
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
                CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
                steps += CampaignPlaythroughStages.startResearch(session, "miner-droid");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        40,
                        a -> CampaignPlaythroughStages.findResearch(a, "miner-droid")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenShipInfo());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCargoManifest());
                CampaignPlaythroughStages.apply(session, new GameCommand.TransferCargoItem(fleetId, 12, false));
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .fleets()
                                .playerFleets()
                                .getFirst()
                                .cargoItems()
                                .get(12))
                        .isEqualTo(1);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenGroupComposition(false));
                assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.DisbandFleetGroup(fleetId))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCargoManifest());
                CampaignPlaythroughStages.apply(session, new GameCommand.TransferCargoItem(fleetId, 12, true));
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenGroupComposition(false));
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, -1));
                CampaignPlaythroughStages.apply(session, new GameCommand.DisbandFleetGroup(fleetId));
                steps += 12;

                CampaignView.Active finished = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(finished.economy().fleets().playerFleets()).isEmpty();
                return PlaythroughScenarioResult.verifiedVictory(this, steps, 4, "Remote freight verified cleanly");
            }
        };
    }

    private static void placeFirstOpenSite(PlaySession session, String bodyId, String facilityTypeId) {
        for (int row = 1; row <= 22; row++) {
            for (int col = 1; col <= 42; col++) {
                var outcome = CampaignPlaythroughStages.submitRaw(
                        session, new GameCommand.PlaceFacility(facilityTypeId, bodyId, col, row, false));
                if (outcome.status() == CommandStatus.APPLIED) {
                    return;
                }
            }
        }
        throw new AssertionError("No open placement cell found for " + facilityTypeId + " on " + bodyId);
    }
}
