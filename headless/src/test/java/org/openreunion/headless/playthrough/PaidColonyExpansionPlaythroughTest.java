package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NativeSaveCodec;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonisationEditorView;
import org.openreunion.session.projection.ColonisationEditorView.ColonisationSlotView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Tier 0 headless walkthroughs covering paid remote colony founding (builder rank guards, starter slot selection,
 * cancel/confirm pricing, save deferral on the Colonisation screen, due-deferred pending colony reload completion,
 * starter task activation and surface auto-placement) and optional Station Expansion multi-station deployment.
 */
class PaidColonyExpansionPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final String KLATOO = "amnesty.p2";
    private static final String BARADA = "amnesty.p2.m1";
    private static final String AMNESTY_2 = "amnesty.p3";
    private static final long BASE_SEED = 941L;
    private static final long EXPANSION_SEED = 942L;
    private static final long LOAD_ENTROPY = 541L;
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Paid colonisation enforces builder ranks, defers saves until confirm/cancel, completes due-deferred founding across native save/load, places starters, and gates second stations when Station Expansion is off")
    void paidColonyFoundingDeferredSaveAndStationGuardParity() throws IOException {
        NewGameSeed seed = seedForPaidColony();
        var report = PlaythroughSuiteRunner.run(
                List.of(
                        paidColonyScenario(PlaythroughMediaMode.SYNTHETIC, false),
                        paidColonyScenario(PlaythroughMediaMode.DUAL_EDITION, false)),
                CATALOGUE,
                seed,
                tempDir.resolve("paid-colony-base"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        long expectedPasses = MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION) ? 2 : 1;
        assertThat(report.passedCount()).isEqualTo(expectedPasses);
        assertThat(report.skippedCount()).isEqualTo(2 - expectedPasses);
    }

    @Test
    @DisplayName(
            "Station Expansion improvement supports 1..4 stations on a single body with 10,000 t per droid and pending colony storage parity")
    void stationExpansionAllowsUpToFourStationsAcrossEditions() throws IOException {
        NewGameSeed seed = seedForPaidColony();
        var report = PlaythroughSuiteRunner.run(
                List.of(
                        paidColonyScenario(PlaythroughMediaMode.SYNTHETIC, true),
                        paidColonyScenario(PlaythroughMediaMode.DUAL_EDITION, true)),
                CATALOGUE,
                seed,
                tempDir.resolve("paid-colony-expansion"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        long expectedPasses = MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION) ? 2 : 1;
        assertThat(report.passedCount()).isEqualTo(expectedPasses);
        assertThat(report.skippedCount()).isEqualTo(2 - expectedPasses);
    }

    private static PlaythroughScenario paidColonyScenario(PlaythroughMediaMode mode, boolean stationExpansion) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                String kind = stationExpansion ? "station-expansion" : "paid-colony";
                return kind + "-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return stationExpansion
                        ? "Station Expansion 1..4 outposts and 10,000 t per droid storage with dual-edition parity"
                        : "Paid colonisation, save deferral, due-deferred founding reload, starter placement, and baseline 1-station guard";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public long seed() {
                return stationExpansion ? EXPANSION_SEED : BASE_SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws IOException {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    var floppy = new Journey(
                            edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY), stationExpansion);
                    var cd = new Journey(
                            edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD), stationExpansion);
                    floppy.run();
                    cd.run();
                    assertThat(cd.observations)
                            .usingRecursiveComparison()
                            .ignoringFieldsMatchingRegexes(
                                    ".*(sessionId|mediaState|campaignId|lastCommandElapsedHours|saveRequestStatus)")
                            .isEqualTo(floppy.observations);
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppy.steps + cd.steps,
                            4,
                            "Floppy and Official English CD matched all paid colony and Station Expansion observations");
                }
                var single = new Journey(context, stationExpansion);
                single.run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this, single.steps, 2, "Paid colony and Station Expansion scenario settled cleanly");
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

    private static final class Journey {
        private final PlaythroughScenarioContext context;
        private final boolean stationExpansion;
        private final ImprovementSelections improvements;
        private final InMemorySaveStorage storage;
        private final PlaySession session;
        private final List<SessionProjection> observations = new ArrayList<>();
        private int steps;

        Journey(PlaythroughScenarioContext context, boolean stationExpansion) {
            this.context = context;
            this.stationExpansion = stationExpansion;
            this.improvements = ImprovementSelections.allOff().with(Improvement.STATION_EXPANSION, stationExpansion);
            this.storage = new InMemorySaveStorage();
            long campaignSeed = stationExpansion ? EXPANSION_SEED : BASE_SEED;
            if (context.mediaBinding() instanceof MediaBinding.Synthetic) {
                this.session = PlaySession.forSyntheticTesting(
                        context.catalogue(), context.seed(), improvements, campaignSeed, storage);
            } else {
                this.session =
                        context.createMediaSession(improvements, RECIPE, campaignSeed, storage, () -> LOAD_ENTROPY);
            }
        }

        void run() {
            apply(new GameCommand.OpenNewGameSetup());
            apply(new GameCommand.AdvanceFromNewGameSetup());
            apply(new GameCommand.SelectHero(HeroId.HERO_ONE));
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active().resources().credits()).isEqualTo(900_000L);
            assertThat(active().economy().stationExpansionEnabled()).isEqualTo(stationExpansion);

            if (stationExpansion) {
                runStationExpansionJourney();
            } else {
                runPaidColonyBaseJourney();
            }
        }

        private void runPaidColonyBaseJourney() {
            // 1. Builder rank refusals before Grade 2 hire.
            CommandOutcome missingBuilder =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.OpenColonisation(KLATOO));
            assertThat(missingBuilder.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(missingBuilder.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            assertThat(missingBuilder.localisedDetail()).isEqualTo(LocalisedText.of(TextKey.SURFACE_BUILD_NO_BUILDER));

            steps += CampaignPlaythroughStages.hireCandidate(session, "arwen-nielson");
            CommandOutcome rankTooLow =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.OpenColonisation(KLATOO));
            assertThat(rankTooLow.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(rankTooLow.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            assertThat(rankTooLow.localisedDetail()).isEqualTo(LocalisedText.of(TextKey.REJECT_COLONISATION_BUILDER));

            steps += CampaignPlaythroughStages.hireCandidate(session, "elanor-brady");
            long creditsAfterHires = active().resources().credits();
            assertThat(creditsAfterHires).isEqualTo(900_000L - 1_000L - 26_000L);

            // 2. Slot toggle, unavailable slot refusal on rocky surface, save deferral flushed on Cancel.
            apply(new GameCommand.OpenColonisation(KLATOO));
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COLONISATION);
            ColonisationEditorView editor = active().economy().colonisationEditor();
            assertThat(editor.open()).isTrue();
            assertThat(editor.bodyId()).isEqualTo(KLATOO);
            assertThat(editor.totalCost()).isEqualTo(100_000L);
            assertThat(slot(editor, 2).available()).isFalse();

            CommandOutcome unavailableSlot =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.ToggleColonisationStarter(2));
            assertThat(unavailableSlot.status()).isEqualTo(CommandStatus.REJECTED);

            apply(new GameCommand.ToggleColonisationStarter(4));
            int mineCost = slot(active().economy().colonisationEditor(), 4).cost();
            assertThat(active().economy().colonisationEditor().totalCost()).isEqualTo(100_000L + mineCost);

            CommandOutcome deferredOnCancel =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.RequestSave(2, "defer-cancel"));
            assertThat(deferredOnCancel.status()).isEqualTo(CommandStatus.APPLIED);
            assertThat(deferredOnCancel.projection().saveRequestStatus())
                    .isInstanceOf(SaveRequestStatus.Deferred.class);
            var slot2 = new SaveSlot.ManualSlot(2);
            assertThat(storage.hasSlot(slot2)).isFalse();

            apply(new GameCommand.CancelColonisation());
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
            assertThat(storage.hasSlot(slot2)).isTrue();
            assertThat(active().resources().credits()).isEqualTo(creditsAfterHires);
            assertThat(active().economy().body(KLATOO).orElseThrow().foundingPending())
                    .isFalse();
            assertThat(active().economy().starterTasks()).isEmpty();
            observations.add(projection());

            // 3. Toggle starters 1, 3, 4; defer save on COLONISATION; ConfirmColonisation flushes save & arms pending.
            apply(new GameCommand.OpenColonisation(KLATOO));
            apply(new GameCommand.ToggleColonisationStarter(1));
            apply(new GameCommand.ToggleColonisationStarter(3));
            apply(new GameCommand.ToggleColonisationStarter(4));
            long confirmedCost = active().economy().colonisationEditor().totalCost();

            CommandOutcome deferredOnConfirm =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.RequestSave(3, "defer-confirm"));
            assertThat(deferredOnConfirm.status()).isEqualTo(CommandStatus.APPLIED);
            assertThat(deferredOnConfirm.projection().saveRequestStatus())
                    .isInstanceOf(SaveRequestStatus.Deferred.class);
            var slot3 = new SaveSlot.ManualSlot(3);
            assertThat(storage.hasSlot(slot3)).isFalse();

            apply(new GameCommand.ConfirmColonisation());
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
            assertThat(storage.hasSlot(slot3)).isTrue();
            assertThat(active().resources().credits()).isEqualTo(creditsAfterHires - confirmedCost);

            BodyEconomyView klatooPending = active().economy().body(KLATOO).orElseThrow();
            assertThat(klatooPending.foundingPending()).isTrue();
            assertThat(klatooPending.founded()).isFalse();
            assertThat(klatooPending.foundingHoursRemaining()).isGreaterThan(0);
            assertThat(klatooPending.storageCapacityPerOre()).isZero();
            assertThat(active().economy().starterTasks()).hasSize(1);
            assertThat(active().economy().starterTasks().getFirst().active()).isFalse();
            observations.add(projection());

            // 4. Advance to 1 hour before founding, verify COLONISATION clock is paused, then arm unsafe due context.
            apply(new GameCommand.ReturnToCommandRoom());
            int remaining = klatooPending.foundingHoursRemaining();
            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    remaining,
                    a -> a.economy().body(KLATOO).orElseThrow().foundingHoursRemaining() <= 1
                            && a.pendingNotice() instanceof PendingNoticeView.None,
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            assertThat(active().economy().body(KLATOO).orElseThrow().foundingHoursRemaining())
                    .isEqualTo(1);

            apply(new GameCommand.OpenColonisation(AMNESTY_2));
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COLONISATION);
            CommandOutcome pausedBoost = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED)));
            assertThat(pausedBoost.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(pausedBoost.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            int pausedHour = active().elapsedHours();
            apply(new GameCommand.AdvanceOpportunity(Phase.WAITING));
            assertThat(active().elapsedHours()).isEqualTo(pausedHour);
            assertThat(active().economy().body(KLATOO).orElseThrow().foundingHoursRemaining())
                    .isEqualTo(1);

            apply(new GameCommand.CancelColonisation());
            apply(new GameCommand.ReturnToCommandRoom());
            boolean syntheticSession = context.mediaBinding() instanceof MediaBinding.Synthetic;
            if (syntheticSession) {
                session.setUnsafeFoundingContextForTesting(true);
                tickExactlyOneHour();
                session.setUnsafeFoundingContextForTesting(false);
                BodyEconomyView dueDeferred = active().economy().body(KLATOO).orElseThrow();
                assertThat(dueDeferred.foundingPending()).isTrue();
                assertThat(dueDeferred.founded()).isFalse();
                assertThat(dueDeferred.foundingHoursRemaining()).isZero();
                assertThat(active().pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            }

            // Checkpoint due-deferred (synthetic) or pending-before-due (real media) state via SaveStorage.
            int expectedRemainingAtCheckpoint = syntheticSession ? 0 : 1;
            SaveCheckpoint.on(
                            session, storage, context, syntheticSession ? "due-deferred-pending" : "pending-before-due")
                    .slot(4)
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> {
                        BodyEconomyView b = a.economy().body(KLATOO).orElseThrow();
                        assertThat(b.foundingPending()).isTrue();
                        assertThat(b.founded()).isFalse();
                        assertThat(b.foundingHoursRemaining()).isEqualTo(expectedRemainingAtCheckpoint);
                        assertThat(a.economy().starterTasks()).hasSize(1);
                        assertThat(a.economy().starterTasks().getFirst().active())
                                .isFalse();
                    })
                    .matchedContinuation((reference, restored) -> {
                        for (PlaySession target : List.of(reference, restored)) {
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    target,
                                    3,
                                    a -> a.pendingNotice() instanceof PendingNoticeView.ColonyFounded cf
                                            && KLATOO.equals(cf.bodyId()),
                                    (n, _) -> n instanceof PendingNoticeView.ColonyFounded cf
                                                    && KLATOO.equals(cf.bodyId())
                                            ? Decision.STOP_AT_NOTICE
                                            : Decision.ACKNOWLEDGE,
                                    new ArrayList<>());
                            CampaignView.Active beforeAck = CampaignPlaythroughStages.activeCampaign(target);
                            assertThat(beforeAck.pendingNotice())
                                    .isEqualTo(new PendingNoticeView.ColonyFounded(
                                            ((PendingNoticeView.ColonyFounded) beforeAck.pendingNotice()).noticeId(),
                                            KLATOO,
                                            "Klatoo"));
                            CampaignPlaythroughStages.apply(
                                    target,
                                    new GameCommand.AcknowledgeNotice(
                                            ((PendingNoticeView.ColonyFounded) beforeAck.pendingNotice()).noticeId()));
                        }
                        assertThat(CampaignPlaythroughStages.activeCampaign(restored))
                                .usingRecursiveComparison()
                                .ignoringFields(
                                        "lastCommandElapsedHours",
                                        "economy.research.commandRoomHologramCue",
                                        "economy.research.commandRoomHologramVecOrdinal")
                                .isEqualTo(CampaignPlaythroughStages.activeCampaign(reference));
                    })
                    .freshEntropy(divergent -> {
                        CampaignPlaythroughStages.advanceHoursUntil(
                                divergent,
                                3,
                                a -> a.economy().body(KLATOO).orElseThrow().founded()
                                        && a.pendingNotice() instanceof PendingNoticeView.None,
                                (_, _) -> Decision.ACKNOWLEDGE,
                                new ArrayList<>());
                        assertThat(CampaignPlaythroughStages.activeCampaign(divergent)
                                        .economy()
                                        .body(KLATOO)
                                        .orElseThrow()
                                        .founded())
                                .isTrue();
                    })
                    .verify();

            var dueSave = NativeSaveCodec.decode(
                    storage.rawBytes(new SaveSlot.ManualSlot(4)).orElseThrow(), context.catalogue());
            assertThat(dueSave.snapshot().strategic().economy().colonyDetails()).anySatisfy(c -> {
                assertThat(c.body().toBodyId().value()).isEqualTo(KLATOO);
                assertThat(c.foundingPending()).isTrue();
            });

            // 5. Advance live session past due-deferred founding & starter spawn + auto-placement.
            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    5,
                    a -> a.economy().body(KLATOO).orElseThrow().founded()
                            && a.pendingNotice() instanceof PendingNoticeView.None,
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());

            CampaignView.Active foundedActive = active();
            BodyEconomyView foundedKlatoo = foundedActive.economy().body(KLATOO).orElseThrow();
            assertThat(foundedKlatoo.founded()).isTrue();
            assertThat(foundedKlatoo.foundingPending()).isFalse();
            assertThat(foundedKlatoo.population()).isBetween(2_000, 4_999);
            assertThat(foundedKlatoo.development()).isEqualTo(20);
            assertThat(foundedKlatoo.taxRate()).isEqualTo(3);
            assertThat(foundedKlatoo.morale()).isEqualTo(30.0);
            assertThat(foundedActive.economy().fleets().activeListMode()).isEqualTo(FleetListMode.LOCAL);
            assertThat(foundedActive.localForces()).anySatisfy(lf -> {
                assertThat(lf.bodyId()).isEqualTo(KLATOO);
                assertThat(lf.name()).isEqualTo("Klatoo forces");
            });
            assertThat(foundedActive.economy().starterTasks()).hasSize(1);
            assertThat(foundedActive.economy().starterTasks().getFirst().active())
                    .isTrue();
            observations.add(projection());

            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    300,
                    a -> a.economy().starterTasks().isEmpty() && a.pendingNotice() instanceof PendingNoticeView.None,
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());

            apply(new GameCommand.SelectBody(KLATOO));
            apply(new GameCommand.OpenColonySurface());
            List<FacilityView> klatooFacilities = active().economy().facilities().stream()
                    .filter(f -> KLATOO.equals(f.bodyId()))
                    .toList();
            assertThat(klatooFacilities)
                    .extracting(FacilityView::typeId)
                    .contains("command-centre", "nuclear-generator", "builder-plant", "mine");
            assertThat(klatooFacilities).allSatisfy(f -> {
                assertThat(f.column()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);
                assertThat(f.row()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);
            });
            apply(new GameCommand.ReturnToCommandRoom());
            observations.add(projection());

            // 6. Baseline Station Expansion OFF rejects 2nd Miner Station and keeps 10,000 t storage capacity.
            var _ = sendTradeHaulerTo(BARADA, 2);
            apply(new GameCommand.OpenStarMap());
            apply(new GameCommand.SelectBody(BARADA));
            apply(new GameCommand.OpenColonyInfo());
            apply(new GameCommand.DeployMinerStation(BARADA));
            BodyEconomyView firstOutpost = active().economy().body(BARADA).orElseThrow();
            assertThat(firstOutpost.deployedDroids()).isEqualTo(1);
            assertThat(firstOutpost.storageCapacityPerOre()).isEqualTo(10_000L);

            CommandOutcome secondRejected =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.DeployMinerStation(BARADA));
            assertThat(secondRejected.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(secondRejected.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            assertThat(active().economy().body(BARADA).orElseThrow().deployedDroids())
                    .isEqualTo(1);
            assertThat(active().economy().body(BARADA).orElseThrow().storageCapacityPerOre())
                    .isEqualTo(10_000L);
            apply(new GameCommand.ReturnToCommandRoom());
            observations.add(projection());
        }

        private void runStationExpansionJourney() {
            steps += CampaignPlaythroughStages.hireCandidate(session, "elanor-brady");
            var _ = sendTradeHaulerTo(BARADA, 4);

            apply(new GameCommand.OpenStarMap());
            apply(new GameCommand.SelectBody(BARADA));
            apply(new GameCommand.OpenColonyInfo());
            for (int count = 1; count <= 4; count++) {
                apply(new GameCommand.DeployMinerStation(BARADA));
                BodyEconomyView barada = active().economy().body(BARADA).orElseThrow();
                assertThat(barada.deployedDroids()).isEqualTo(count);
                assertThat(barada.storageCapacityPerOre()).isEqualTo(10_000L * count);
            }
            CommandOutcome fifthRejected =
                    CampaignPlaythroughStages.submitRaw(session, new GameCommand.DeployMinerStation(BARADA));
            assertThat(fifthRejected.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(active().economy().body(BARADA).orElseThrow().deployedDroids())
                    .isEqualTo(4);
            observations.add(projection());

            // Pending colonisation body under Station Expansion also reports 10,000 t per max(droids, 1).
            apply(new GameCommand.SelectBody(AMNESTY_2));
            apply(new GameCommand.OpenColonisation(AMNESTY_2));
            assertThat(slot(active().economy().colonisationEditor(), 2).available())
                    .isTrue();
            apply(new GameCommand.ToggleColonisationStarter(2));
            apply(new GameCommand.ConfirmColonisation());
            BodyEconomyView amnesty2 = active().economy().body(AMNESTY_2).orElseThrow();
            assertThat(amnesty2.foundingPending()).isTrue();
            assertThat(amnesty2.storageCapacityPerOre()).isEqualTo(10_000L);
            observations.add(projection());
        }

        private String sendTradeHaulerTo(String targetBodyId, int stations) {
            if (!active().economy().personnel().appointments().containsKey(StaffRole.PILOT)) {
                steps += CampaignPlaythroughStages.hireCandidate(session, "bruce-jordan");
            }
            if (!active().economy().fleets().fleetAccess()) {
                steps += CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
                steps += CampaignPlaythroughStages.startResearch(session, "transfer-ship");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        10,
                        a -> CampaignPlaythroughStages.findResearch(a, "transfer-ship")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                assertThat(active().economy().fleets().fleetAccess()).isTrue();
            }
            apply(new GameCommand.OpenShipInfo());
            apply(new GameCommand.OpenNewFleetEditor());
            apply(new GameCommand.SetNewFleetEditorName("Outpost Crew"));
            apply(new GameCommand.CommitNewFleetGroup());
            String fleetId = active().economy().fleets().selectedMobileFleetId();
            apply(new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, stations));
            apply(new GameCommand.AdjustGroupAttachment(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 3, stations));
            apply(new GameCommand.OpenFleetControl());
            apply(new GameCommand.ToggleFleetLaunchOrDock(fleetId));
            apply(new GameCommand.OpenDestinationPicker());
            apply(new GameCommand.OrderFleetMove(fleetId, targetBodyId));
            apply(new GameCommand.ReturnToCommandRoom());
            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    session,
                    120,
                    a -> a.economy().fleets().playerFleets().stream()
                                    .filter(f -> fleetId.equals(f.id()))
                                    .findFirst()
                                    .map(f ->
                                            f.status() == FleetStatus.ORBITING && targetBodyId.equals(f.targetBodyId()))
                                    .orElse(false)
                            && a.pendingNotice() instanceof PendingNoticeView.None,
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            return fleetId;
        }

        private void tickExactlyOneHour() {
            int before = active().elapsedHours();
            apply(new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int i = 0; i < 120 && active().elapsedHours() == before; i++) {
                apply(new GameCommand.AdvanceOpportunity(Phase.WAITING));
            }
            assertThat(active().elapsedHours()).isEqualTo(before + 1);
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

    private static ColonisationSlotView slot(ColonisationEditorView editor, int slotIndex) {
        return editor.slots().stream()
                .filter(s -> s.slotIndex() == slotIndex)
                .findFirst()
                .orElseThrow();
    }

    private static NewGameSeed seedForPaidColony() throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String patched = replaceRequired(raw, "\"credits\": 120000", "\"credits\": 900000");
        patched = replaceRequired(
                patched, "\"amnesty\\.p3\": \"discoverable-observatory-or-fleet\",", "\"amnesty.p3\": \"discovered\",");
        patched = replaceRequired(
                patched,
                "(\"body\": \"amnesty\\.p2\",\\s*\"surveyed\":)\\s*false(,\\s*\"infoLevel\":)\\s*0",
                "$1 true$2 45");
        patched = replaceRequired(
                patched,
                "(\"body\": \"amnesty\\.p2\\.m1\",\\s*\"surveyed\":)\\s*false(,\\s*\"infoLevel\":)\\s*0",
                "$1 true$2 45");
        patched = replaceRequired(
                patched,
                "(\"body\": \"amnesty\\.p3\",\\s*\"surveyed\":)\\s*false(,\\s*\"infoLevel\":)\\s*0",
                "$1 true$2 45");
        patched = replaceRequired(patched, "(\"id\": \"miner-station\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched =
                replaceRequired(patched, "(\"id\": \"transfer-ship\",\\s*\"knowledge\": \")unknown\"", "$1available\"");
        patched = replaceRequired(patched, "(\"id\": \"control-centre\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched = replaceRequired(patched, "\"transfer-ship\": 10000,", "\"transfer-ship\": 10,");
        patched = replaceRequired(
                patched,
                "(\"remoteOres\": \\[\\],\\s*\"items\": \\{[\\s\\S]*?\"miner-station\":)\\s*0(,\\s*\"transfer-ship\":)\\s*0,",
                "$1 4$2 4,");
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static String replaceRequired(String input, String regex, String replacement) {
        String out = input.replaceFirst(regex, replacement);
        assertThat(out).as("Expected regex to match seed JSON: %s", regex).isNotEqualTo(input);
        return out;
    }
}
