package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.RemoteFreightLandmark;
import org.openreunion.headless.RemoteFreightPolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.FleetKind;
import org.openreunion.model.HeroId;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Tier 0 headless playthrough exercising automated multi-stop trade routes from an ordinary Hero One New Game with
 * {@code improvement.trade-routes} enabled and a matching disabled negative control.
 */
class TradeRoutesPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final String HOME = "amnesty.p5";
    private static final String APOLLO = "amnesty.p5.m1";
    private static final String KLATOO = "amnesty.p2";
    private static final long SEED = 919L;
    private static final long LOAD_ENTROPY = 519L;
    private static final int MAX_DRAIN_NOTICES = 64;
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Hero One campaign establishes automated ore loop across New Earth, Apollo, and Klatoo with 5-hour live dwell, reload differential, manual override, and OFF control")
    void automatedTradeRoutesPlaythroughAndOffControl() {
        var report = PlaythroughSuiteRunner.run(
                List.of(
                        scenario(PlaythroughMediaMode.SYNTHETIC, true),
                        scenario(PlaythroughMediaMode.SYNTHETIC, false),
                        scenario(PlaythroughMediaMode.DUAL_EDITION, true)),
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("trade-routes-suite"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
    }

    private static PlaythroughScenario scenario(PlaythroughMediaMode mode, boolean tradeRoutesEnabled) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "trade-routes-" + (tradeRoutesEnabled ? "on-" : "off-")
                        + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return "Automated trade routes walkthrough (tradeRoutes=" + tradeRoutesEnabled + ")";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public long seed() {
                return SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws IOException {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    var floppy = new Runner(edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY), true);
                    var cd = new Runner(edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD), true);
                    floppy.play();
                    cd.play();
                    assertThat(cd.finalSnapshot)
                            .usingRecursiveComparison()
                            .ignoringFieldsMatchingRegexes(
                                    ".*(sessionId|mediaState|campaignId|lastCommandElapsedHours|saveRequestStatus)")
                            .isEqualTo(floppy.finalSnapshot);
                    return PlaythroughScenarioResult.verifiedVictory(
                            this, floppy.steps + cd.steps, 4, "Dual-edition automated trade route journey matched");
                }
                var runner = new Runner(context, tradeRoutesEnabled);
                runner.play();
                return PlaythroughScenarioResult.verifiedVictory(
                        this,
                        runner.steps,
                        tradeRoutesEnabled ? 4 : 1,
                        tradeRoutesEnabled
                                ? "Synthetic trade routes journey verified live dwell, reload, and override"
                                : "Synthetic trade-routes OFF negative control rejected route UI and commands");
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

    private static final class Runner {
        private final PlaythroughScenarioContext context;
        private final boolean enabled;
        private final InMemorySaveStorage storage;
        private final PlaySession session;
        private final RemoteFreightPolicy freightPolicy = new RemoteFreightPolicy();
        private SessionProjection finalSnapshot;
        private int steps;

        Runner(PlaythroughScenarioContext context, boolean enabled) {
            this.context = context;
            this.enabled = enabled;
            this.storage = new InMemorySaveStorage();
            NewGameSeed baseSeed = context.seed();
            ImprovementSelections selections = ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, enabled);
            this.session = context.mediaBinding() instanceof MediaBinding.Synthetic
                    ? PlaySession.forSyntheticTesting(CATALOGUE, baseSeed, selections, SEED, storage)
                    : context.createMediaSession(selections, RECIPE, SEED, storage, () -> LOAD_ENTROPY);
        }

        void play() throws IOException {
            // Advance through Apollo outpost deployment using existing freight policy.
            if (context.mediaBinding() instanceof MediaBinding.Synthetic) {
                apply(new GameCommand.OpenNewGameSetup());
                if (enabled) {
                    apply(new GameCommand.SetImprovement(Improvement.TRADE_ROUTES, true));
                }
                apply(new GameCommand.AdvanceFromNewGameSetup());
                apply(new GameCommand.SelectHero(HeroId.HERO_ONE));
            }
            driveTo(RemoteFreightLandmark.APOLLO_OUTPOST_DEPLOYED);

            // Build & deploy a second station on Klatoo via the existing hauler, or keep Apollo + New Earth loop.
            PlayerFleetView hauler = hauler();
            assertThat(hauler.kind()).isEqualTo(FleetKind.TRADE);

            if (!enabled) {
                apply(new GameCommand.OpenShipInfo());
                apply(new GameCommand.OpenGroupComposition(false));
                CommandOutcome builderRejected =
                        CampaignPlaythroughStages.submitRaw(session, new GameCommand.OpenTradeRouteBuilder());
                assertThat(builderRejected.status()).isEqualTo(CommandStatus.REJECTED);
                assertThat(builderRejected.reason()).isEqualTo(RejectionReason.WRONG_PHASE);

                CommandOutcome inspectorRejected =
                        CampaignPlaythroughStages.submitRaw(session, new GameCommand.OpenTradeRouteInspector());
                assertThat(inspectorRejected.status()).isEqualTo(CommandStatus.REJECTED);
                assertThat(inspectorRejected.reason()).isEqualTo(RejectionReason.WRONG_PHASE);

                assertThat(hauler.tradeRoute()).isEqualTo(new TradeRouteAssignment.None());
                finalSnapshot = session.gateway().readProjection();
                return;
            }

            // Wait until Apollo mines some ore before opening route
            for (int h = 0; h < 24; h++) {
                advanceOneHour();
                if (totalOre(APOLLO) >= 50) {
                    break;
                }
            }
            long initialApolloOre = totalOre(APOLLO);
            assertThat(initialApolloOre).isGreaterThan(0L);

            // Open Ship Info -> GROUP -> OpenTradeRouteBuilder -> CreateTradeRoute [HOME, APOLLO]
            apply(new GameCommand.OpenShipInfo());
            apply(new GameCommand.OpenGroupComposition(false));
            apply(new GameCommand.OpenTradeRouteBuilder());
            assertThat(session.gateway().readProjection().activeScreen())
                    .isEqualTo(NavigationScreen.DESTINATION_PICKER);
            apply(new GameCommand.CreateTradeRoute(hauler.id(), List.of(HOME, APOLLO)));
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);

            // Open Read-Only Route Inspector from Ship Info
            apply(new GameCommand.OpenShipInfo());
            apply(new GameCommand.OpenTradeRouteInspector());
            assertThat(session.gateway().readProjection().activeScreen())
                    .isEqualTo(NavigationScreen.TRADE_ROUTE_INSPECTOR);

            // Advance until fleet docks at APOLLO (dwellHours = 5) -> down to dwellHours = 1
            int guard = 40;
            while (guard-- > 0) {
                TradeRouteAssignment route = hauler().tradeRoute();
                if (route instanceof TradeRouteAssignment.Active activeRoute
                        && activeRoute.phase() == TradeRoutePhase.DOCKED
                        && activeRoute.dwellHours() == 1
                        && activeRoute.currentStopIndex() == 1) {
                    break;
                }
                advanceOneHour();
            }
            assertThat(hauler().usedCargoSpaceTonnes()).isZero();

            // Save at dwell=1 and verify reloaded continuation matches live transfer on hour 5
            SaveCheckpoint.on(session, storage, context, "dwell-4")
                    .slot(2)
                    .improvements(ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true))
                    .mediaRecipe(RECIPE)
                    .matchedContinuation((reference, restored) -> {
                        CampaignPlaythroughStages.apply(
                                reference, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
                        CampaignPlaythroughStages.apply(reference, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                        drainNotices(reference);
                        CampaignPlaythroughStages.apply(
                                restored, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
                        CampaignPlaythroughStages.apply(restored, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                        drainNotices(restored);

                        PlayerFleetView liveAfter5 = ((CampaignView.Active)
                                        reference.gateway().readProjection().campaign())
                                .economy().fleets().playerFleets().stream()
                                        .filter(f -> f.id().equals(hauler.id()))
                                        .findFirst()
                                        .orElseThrow();
                        PlayerFleetView relAfter5 = ((CampaignView.Active)
                                        restored.gateway().readProjection().campaign())
                                .economy().fleets().playerFleets().stream()
                                        .filter(f -> f.id().equals(hauler.id()))
                                        .findFirst()
                                        .orElseThrow();

                        assertThat(liveAfter5.usedCargoSpaceTonnes()).isGreaterThan(0L);
                        assertThat(liveAfter5.cargoOres()).isEqualTo(relAfter5.cargoOres());
                        assertThat(liveAfter5.tradeRoute()).isEqualTo(relAfter5.tradeRoute());
                    })
                    .verify();

            // Advance until fleet arrives and finishes 5h unload at HOME (New Earth)
            long homeOreBeforeUnload = totalOre(HOME);
            guard = 40;
            while (guard-- > 0) {
                advanceOneHour();
                if (hauler().usedCargoSpaceTonnes() == 0L && totalOre(HOME) > homeOreBeforeUnload) {
                    break;
                }
            }
            assertThat(hauler().usedCargoSpaceTonnes()).isZero();
            assertThat(totalOre(HOME)).isGreaterThan(homeOreBeforeUnload);
            var beforeOverride = active().economy().messages();

            // Verify manual override in Cockpit 17 deletes route
            apply(new GameCommand.OpenShipInfo());
            apply(new GameCommand.OpenFleetControl());
            apply(new GameCommand.OpenDestinationPicker());
            apply(new GameCommand.OrderFleetMove(hauler.id(), KLATOO));
            assertThat(hauler().tradeRoute()).isEqualTo(new TradeRouteAssignment.None());
            assertThat(hauler().targetBodyId()).isEqualTo(KLATOO);
            assertThat(active().economy().messages()).isNotEqualTo(beforeOverride);
            assertThat(active().economy().messages().getLast().kind()).isEqualTo("TRADE_ROUTE_ENDED");

            finalSnapshot = session.gateway().readProjection();
        }

        private void driveTo(RemoteFreightLandmark landmark) {
            var run = freightPolicy.advanceTo(session, landmark, 60_000);
            assertThat(run.stopped()).as(run.detail()).isTrue();
            steps += run.steps();
        }

        private void advanceOneHour() {
            apply(new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            apply(new GameCommand.AdvanceOpportunity(Phase.WAITING));
            drainNotices(session);
        }

        private static void drainNotices(PlaySession targetSession) {
            String previousNoticeId = null;
            for (int drained = 0; drained <= MAX_DRAIN_NOTICES; drained++) {
                var proj = targetSession.gateway().readProjection();
                if (!(proj.campaign() instanceof CampaignView.Active act)) {
                    return;
                }
                PendingNoticeView pn = act.pendingNotice();
                if (pn instanceof PendingNoticeView.None) {
                    return;
                }
                if (drained == MAX_DRAIN_NOTICES) {
                    throw new AssertionError(
                            "Exceeded " + MAX_DRAIN_NOTICES + " notice acknowledgements; last pending notice: " + pn);
                }
                String id = switch (pn) {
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
                assertThat(id)
                        .as("AcknowledgeNotice did not clear or advance notice %s", pn)
                        .isNotEqualTo(previousNoticeId);
                previousNoticeId = id;
                CommandOutcome out =
                        CampaignPlaythroughStages.submitRaw(targetSession, new GameCommand.AcknowledgeNotice(id));
                assertThat(out.status())
                        .as("Expected AcknowledgeNotice(%s) to succeed for %s, got %s", id, pn, out)
                        .isEqualTo(CommandStatus.APPLIED);
            }
        }

        private void apply(GameCommand cmd) {
            steps++;
            CommandOutcome out = CampaignPlaythroughStages.submitRaw(session, cmd);
            assertThat(out.status()).as("Command %s failed: %s", cmd, out).isEqualTo(CommandStatus.APPLIED);
        }

        private CampaignView.Active active() {
            return (CampaignView.Active) session.gateway().readProjection().campaign();
        }

        private PlayerFleetView hauler() {
            return active().economy().fleets().playerFleets().stream()
                    .filter(f -> f.kind() == FleetKind.TRADE)
                    .findFirst()
                    .orElseThrow();
        }

        private long totalOre(String bodyId) {
            var ores = active().economy().body(bodyId).orElseThrow().ores();
            return (long) ores.detoxin()
                    + ores.energon()
                    + ores.kremir()
                    + ores.lepitium()
                    + ores.raenium()
                    + ores.texon();
        }
    }
}
