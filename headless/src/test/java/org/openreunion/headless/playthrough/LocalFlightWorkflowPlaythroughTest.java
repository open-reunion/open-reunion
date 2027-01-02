package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.StartingHomeOres;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Tier 0 headless local-flight journey covering Miner Station 2-ACK advisory continuation, Transfer Ship Trade unlock,
 * zero-pilot Launch vs Move enforcement, local RNG draw contracts, mid-flight matched/fresh Save/Load parity,
 * MoonExploration travel cursor resume, and empty-group Disband.
 */
class LocalFlightWorkflowPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final StartingHomeOres FLIGHT_ORES = new StartingHomeOres(6_000, 6_000, 6_000, 6_000, 200, 200);

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Local flight Tier 0 playthrough verifies 2-ACK advisory, zero-pilot launch gate, 0/1 Move RNG draws, mid-flight differential & fresh-entropy loads, arrival notices, and disband")
    void localFlightJourneyWithDifferentialAndFreshEntropyReloads() {
        var suiteReport = PlaythroughSuiteRunner.run(
                List.of(localFlightScenario()),
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("flight-suite"),
                MediaEditionSupport.mediaRoots());

        assertThat(suiteReport.allPassed()).as(suiteReport.toMarkdownSummary()).isTrue();
        assertThat(suiteReport.passedCount()).isEqualTo(1L);
        assertThat(suiteReport.failedCount()).isZero();
    }

    private static PlaythroughScenario localFlightScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "local-flight-lifecycle";
            }

            @Override
            public String description() {
                return "End-to-end local flight lifecycle inside Amnesty with mid-flight Save/Load differential verification";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 808L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;
                NewGameSeed stockedSeed =
                        CampaignPlaythroughStages.loadSeedWithStockedHome(context.catalogue(), 120_000L, FLIGHT_ORES);
                var ctx = new PlaythroughScenarioContext(
                        context.catalogue(),
                        stockedSeed,
                        context.scenarioWorkDir(),
                        context.saveDir(),
                        context.mediaBinding());
                var storage = new InMemorySaveStorage();
                PlaySession session = ctx.createSyntheticSession(ImprovementSelections.allOff(), seed(), storage);

                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                steps += 3;
                // Keep Pilot unhired initially so zero-pilot Launch vs Move gating is proven cleanly.
                steps += CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
                steps += CampaignPlaythroughStages.startResearch(session, "satellite");

                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        30,
                        a -> CampaignPlaythroughStages.findResearch(a, "satellite")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                steps += CampaignPlaythroughStages.orderManufacturing(session, "satellite", 1);
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        12,
                        a -> a.economy().homeItemStock().getOrDefault("satellite", 0) >= 1
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                steps += CampaignPlaythroughStages.deploySatellite(session, "amnesty.p5.m1");

                // Wait for natural Apollo survey -> Miner Station idea -> start research and stop at ResearchCompleted.
                var seen = new ArrayList<PendingNoticeView>();
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        220,
                        a -> CampaignPlaythroughStages.findResearch(a, "miner-station")
                                        .knowledge()
                                != ResearchKnowledge.UNKNOWN,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                steps += CampaignPlaythroughStages.startResearch(session, "miner-station");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        60,
                        a -> a.pendingNotice() instanceof PendingNoticeView.ResearchCompleted rc
                                && "miner-station".equals(rc.inventionId()),
                        (n, _) -> n instanceof PendingNoticeView.ResearchCompleted rc
                                        && "miner-station".equals(rc.inventionId())
                                ? NoticePolicy.Decision.STOP_AT_NOTICE
                                : NoticePolicy.Decision.ACKNOWLEDGE,
                        seen);

                var minerDoneNotice = (PendingNoticeView.ResearchCompleted)
                        CampaignPlaythroughStages.activeCampaign(session).pendingNotice();
                int hoursBeforeAdvisory =
                        CampaignPlaythroughStages.activeCampaign(session).elapsedHours();
                int messagesBeforeAdvisory = CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .messages()
                        .size();

                // 1st ACK logs RESEARCH_COMPLETED and yields blocking ResearchAdvisory without recording a
                // MESSAGE_LINE or settling into a new hour.
                CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(minerDoneNotice.noticeId()));
                steps++;
                CampaignView.Active atAdvisory = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(atAdvisory.pendingNotice()).isInstanceOf(PendingNoticeView.ResearchAdvisory.class);
                var advisory = (PendingNoticeView.ResearchAdvisory) atAdvisory.pendingNotice();
                assertThat(advisory.inventionId()).isEqualTo("miner-station");
                assertThat(advisory.messageLine()).isEqualTo(3);
                assertThat(CampaignPlaythroughStages.findResearch(atAdvisory, "transfer-ship")
                                .knowledge())
                        .isEqualTo(ResearchKnowledge.UNKNOWN);
                assertThat(atAdvisory.economy().messages()).hasSize(messagesBeforeAdvisory + 1);
                assertThat(atAdvisory.economy().messages().getLast().kind()).isEqualTo("RESEARCH_COMPLETED");
                assertThat(atAdvisory.elapsedHours()).isEqualTo(hoursBeforeAdvisory);

                // 2nd ACK clears ResearchAdvisory without emitting an extra MESSAGE_LINE entry and settles the
                // same hour.
                CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(advisory.noticeId()));
                steps++;
                CampaignView.Active afterMinerDone = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(afterMinerDone.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
                assertThat(CampaignPlaythroughStages.findResearch(afterMinerDone, "miner-station")
                                .knowledge())
                        .isEqualTo(ResearchKnowledge.DONE);
                assertThat(afterMinerDone.economy().messages())
                        .noneMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == 3);
                assertThat(afterMinerDone.elapsedHours()).isEqualTo(hoursBeforeAdvisory);

                // Advance until Transfer Ship matures and research it to completion -> unlocks Trade kind permission
                // [1].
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

                CampaignView.Active tradeUnlocked = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(tradeUnlocked.economy().fleets().fleetAccess()).isTrue();
                assertThat(tradeUnlocked.economy().fleets().groupKindPermissions())
                        .containsExactly(false, true, false, false);

                // Manufacture 1 Transfer Ship + 1 Miner Station for fleet fitting.
                steps += CampaignPlaythroughStages.orderManufacturing(session, "transfer-ship", 1);
                steps += CampaignPlaythroughStages.orderManufacturing(session, "miner-station", 1);
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        150,
                        a -> a.economy().homeItemStock().getOrDefault("transfer-ship", 0) >= 1
                                && a.economy().homeItemStock().getOrDefault("miner-station", 0) >= 1
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);

                // Empty docked group creation allowed via New Fleet Group editor.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenShipInfo());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewFleetEditor());
                CampaignPlaythroughStages.apply(session, new GameCommand.SetNewFleetEditorName("Amnesty Trade"));
                CampaignPlaythroughStages.apply(session, new GameCommand.CommitNewFleetGroup());
                steps += 4;
                assertThat(session.gateway().readProjection().activeScreen())
                        .isEqualTo(NavigationScreen.GROUP_COMPOSITION);
                String fleetId = CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .fleets()
                        .selectedMobileFleetId();
                assertThat(fleetId).isEqualTo("1");
                CampaignPlaythroughStages.apply(session, new GameCommand.BeginGroupRename());
                CampaignPlaythroughStages.apply(session, new GameCommand.RenameFleetGroup(fleetId, "Amnesty Run"));
                steps += 2;

                // Equip 1 transfer-ship & 1 miner-station, enter Cockpit, verify Launch works with 0 pilot exp while
                // Move refuses.
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 1));
                CampaignPlaythroughStages.apply(
                        session,
                        new GameCommand.AdjustGroupAttachment(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 3, 1));
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
                CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
                steps += 4;
                assertThat(selectedFleet(session, fleetId).status()).isEqualTo(FleetStatus.ORBITING);

                assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.OpenDestinationPicker())
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
                assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.OpenDestinationPicker())
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 2;

                // Hire Bruce Jordan (Pilot exp 10), then verify 0-draw same-target Move vs 1-draw local Move to
                // amnesty.p4.
                steps += CampaignPlaythroughStages.hireCandidate(session, "bruce-jordan");
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
                long drawsBeforeSame =
                        session.campaignDiagnostics().orElseThrow().gameplayDraws();
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
                CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(fleetId, "amnesty.p5"));
                assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                        .isEqualTo(drawsBeforeSame);
                assertThat(selectedFleet(session, fleetId).status()).isEqualTo(FleetStatus.ORBITING);

                // Decision 2 Option B & local scope: reject star target and interstellar jump.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
                assertThat(CampaignPlaythroughStages.submitRaw(
                                        session, new GameCommand.OrderFleetMove(fleetId, "amnesty"))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                assertThat(CampaignPlaythroughStages.submitRaw(
                                        session, new GameCommand.OrderFleetMove(fleetId, "phoenix.p1"))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);

                long drawsBeforeMove =
                        session.campaignDiagnostics().orElseThrow().gameplayDraws();
                CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(fleetId, "amnesty.p4"));
                steps += 5;
                assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                        .isEqualTo(drawsBeforeMove + 1);
                PlayerFleetView ordered = selectedFleet(session, fleetId);
                assertThat(ordered.status()).isEqualTo(FleetStatus.IN_TRANSIT);
                assertThat(ordered.targetBodyId()).isEqualTo("amnesty.p4");

                // Advance 2 hours mid-flight so we verify ongoing travel discovery pass + settled mid-flight Save/Load.
                int departureHour =
                        CampaignPlaythroughStages.activeCampaign(session).elapsedHours();
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        4,
                        a -> a.elapsedHours() >= departureHour + 2
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);
                assertThat(selectedFleet(session, fleetId).status()).isEqualTo(FleetStatus.IN_TRANSIT);

                SaveCheckpoint.on(session, storage, ctx, "mid-flight-amnesty-p4")
                        .slot(1)
                        .improvements(ImprovementSelections.allOff())
                        .mediaRecipe(MediaManifestLoader.loadDefault())
                        .boundary(active -> {
                            PlayerFleetView mid =
                                    active.economy().fleets().playerFleets().getFirst();
                            assertThat(mid.status()).isEqualTo(FleetStatus.IN_TRANSIT);
                            assertThat(mid.targetBodyId()).isEqualTo("amnesty.p4");
                            assertThat(mid.leg2Work()).isPositive();
                        })
                        .matchedContinuation((ref, restored) -> {
                            var refNotices = new ArrayList<PendingNoticeView>();
                            var resNotices = new ArrayList<PendingNoticeView>();
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    ref,
                                    40,
                                    a -> a.pendingNotice() instanceof PendingNoticeView.MoonExploration me
                                            && "amnesty.p4".equals(me.bodyId()),
                                    (n, _) -> n instanceof PendingNoticeView.MoonExploration me
                                                    && "amnesty.p4".equals(me.bodyId())
                                            ? NoticePolicy.Decision.STOP_AT_NOTICE
                                            : NoticePolicy.Decision.ACKNOWLEDGE,
                                    refNotices);
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    restored,
                                    40,
                                    a -> a.pendingNotice() instanceof PendingNoticeView.MoonExploration me
                                            && "amnesty.p4".equals(me.bodyId()),
                                    (n, _) -> n instanceof PendingNoticeView.MoonExploration me
                                                    && "amnesty.p4".equals(me.bodyId())
                                            ? NoticePolicy.Decision.STOP_AT_NOTICE
                                            : NoticePolicy.Decision.ACKNOWLEDGE,
                                    resNotices);
                            CampaignView.Active refAtMoon = CampaignPlaythroughStages.activeCampaign(ref);
                            CampaignView.Active resAtMoon = CampaignPlaythroughStages.activeCampaign(restored);
                            var moonNotice = (PendingNoticeView.MoonExploration) refAtMoon.pendingNotice();
                            assertThat(moonNotice.byCarrier()).isFalse();
                            assertThat(resAtMoon)
                                    .usingRecursiveComparison()
                                    .ignoringFields(
                                            "lastCommandElapsedHours",
                                            "economy.research.commandRoomHologramCue",
                                            "economy.research.commandRoomHologramVecOrdinal")
                                    .isEqualTo(refAtMoon);

                            CampaignPlaythroughStages.apply(
                                    ref, new GameCommand.AcknowledgeNotice(moonNotice.noticeId()));
                            CampaignPlaythroughStages.apply(
                                    restored,
                                    new GameCommand.AcknowledgeNotice(
                                            ((PendingNoticeView.MoonExploration) resAtMoon.pendingNotice())
                                                    .noticeId()));
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    ref,
                                    4,
                                    a -> a.economy()
                                                            .fleets()
                                                            .playerFleets()
                                                            .getFirst()
                                                            .status()
                                                    == FleetStatus.ORBITING
                                            && a.pendingNotice() instanceof PendingNoticeView.None,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    refNotices);
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    restored,
                                    4,
                                    a -> a.economy()
                                                            .fleets()
                                                            .playerFleets()
                                                            .getFirst()
                                                            .status()
                                                    == FleetStatus.ORBITING
                                            && a.pendingNotice() instanceof PendingNoticeView.None,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    resNotices);
                            assertThat(CampaignPlaythroughStages.activeCampaign(restored))
                                    .usingRecursiveComparison()
                                    .ignoringFields(
                                            "lastCommandElapsedHours",
                                            "economy.research.commandRoomHologramCue",
                                            "economy.research.commandRoomHologramVecOrdinal")
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(ref));
                        })
                        .freshEntropy(divergent -> {
                            var freshNotices = new ArrayList<PendingNoticeView>();
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    divergent,
                                    40,
                                    a -> a.economy()
                                                            .fleets()
                                                            .playerFleets()
                                                            .getFirst()
                                                            .status()
                                                    == FleetStatus.ORBITING
                                            && a.pendingNotice() instanceof PendingNoticeView.None,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    freshNotices);
                            assertThat(selectedFleet(divergent, fleetId).targetBodyId())
                                    .isEqualTo("amnesty.p4");
                            assertThat(divergent.gateway().readProjection().campaign())
                                    .isInstanceOfSatisfying(
                                            CampaignView.Active.class,
                                            a -> assertThat(a.economy().messages())
                                                    .anyMatch(m -> "FLEET_ARRIVED".equals(m.kind())
                                                            && "amnesty.p4".equals(m.bodyId())));
                            assertThat(freshNotices)
                                    .anySatisfy(
                                            n -> assertThat(n).isInstanceOf(PendingNoticeView.MoonExploration.class));
                        })
                        .verify();

                // SaveCheckpoint's matched continuation already advanced source session to orbiting amnesty.p4.
                steps += 20;
                assertThat(selectedFleet(session, fleetId).status()).isEqualTo(FleetStatus.ORBITING);
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .messages())
                        .anyMatch(m -> "FLEET_ARRIVED".equals(m.kind()) && "amnesty.p4".equals(m.bodyId()));

                // Dock at unowned amnesty.p4, then fly home and dock again.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
                CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
                assertThat(selectedFleet(session, fleetId).status()).isEqualTo(FleetStatus.DOCKED);
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .body("amnesty.p4")
                                .orElseThrow()
                                .ownedByPlayer())
                        .isFalse();
                CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
                CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(fleetId, "amnesty.p5"));
                steps += 5;
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        40,
                        a -> a.economy().fleets().playerFleets().getFirst().status() == FleetStatus.ORBITING
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seen);

                CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
                CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));

                assertThat(selectedFleet(session, fleetId).status()).isEqualTo(FleetStatus.DOCKED);
                var home = CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .body("amnesty.p5")
                        .orElseThrow();
                assertThat(home.ownedByPlayer()).isTrue();
                assertThat(home.founded()).isTrue();

                // Cannot disband while fitted -> empty hulls + auto-returned attachment ->
                // Disband!
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenGroupComposition(false));
                assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.DisbandFleetGroup(fleetId))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, -1));
                CampaignPlaythroughStages.apply(session, new GameCommand.DisbandFleetGroup(fleetId));
                steps += 5;

                CampaignView.Active finished = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(finished.economy().fleets().playerFleets()).isEmpty();
                assertThat(finished.economy().homeItemStock().get("transfer-ship"))
                        .isEqualTo(1);
                assertThat(finished.economy().homeItemStock().get("miner-station"))
                        .isEqualTo(1);
                assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);

                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 2, "Local flight lifecycle & differential verification passed");
            }
        };
    }

    private static PlayerFleetView selectedFleet(PlaySession session, String fleetId) {
        return CampaignPlaythroughStages.activeCampaign(session).economy().fleets().playerFleets().stream()
                .filter(f -> fleetId.equals(f.id()))
                .findFirst()
                .orElseThrow();
    }
}
