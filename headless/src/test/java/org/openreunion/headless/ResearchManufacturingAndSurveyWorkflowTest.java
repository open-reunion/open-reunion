package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.OpeningRecords.Deployment;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.technology.ResearchManager;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class ResearchManufacturingAndSurveyWorkflowTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Ordinary New Game drives Satellite research with Thomas, Info-Buy editor locking/debit, 5-hour build, Apollo deployment, and Info 10 Miner Station survey notice")
    void apolloResearchManufacturingAndSurveyEndToEnd() throws IOException {
        var storage = new InMemorySaveStorage();
        NewGameSeed baseSeed = NewGameSeedLoader.loadStandard(CATALOGUE);
        assertThat(baseSeed.credits()).isEqualTo(120_000);
        NewGameSeed seed = seedWithHomeOres100();
        PlaySession session =
                PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), 12345L, storage);
        enterCommandRoom(session);

        // Hire Thomas Dempsey (Developer exp=20, skills 3/3/4/2, cost 15,000 Cr).
        assertThat(submit(session, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.HireCandidate("thomas-dempsey"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        // Open Research and start Satellite (baseTime=140 -> counts down monotonically until DONE).
        assertThat(submit(session, new GameCommand.OpenResearch()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
        assertThat(submit(session, new GameCommand.ToggleResearch("satellite")).status())
                .isEqualTo(CommandStatus.APPLIED);

        CampaignView.Active beforeResearch = activeCampaign(session);
        ResearchProjectView satRow = findProject(beforeResearch, "satellite");
        assertThat(beforeResearch.economy().research().activeInventionId()).isEqualTo("satellite");
        assertThat(beforeResearch.economy().research().developerAvailable()).isTrue();
        assertThat(satRow.remainingWork()).isEqualTo(10_000);
        assertThat(satRow.completedPercent()).isZero();

        int previousWork = 10_000;
        boolean reachedCompletion = false;
        for (int hour = 0; hour < 15 && !reachedCompletion; hour++) {
            advanceOneHourWithAutoAckExceptResearch(session);
            CampaignView.Active current = activeCampaign(session);
            if (current.pendingNotice() instanceof PendingNoticeView.ResearchCompleted rc) {
                assertThat(rc.inventionId()).isEqualTo("satellite");
                assertThat(submit(session, new GameCommand.AcknowledgeNotice(rc.noticeId()))
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
                reachedCompletion = true;
            } else {
                ResearchProjectView row = findProject(current, "satellite");
                assertThat(row.remainingWork()).isBetween(1, previousWork - 1);
                assertThat(row.completedPercent())
                        .isEqualTo(ResearchManager.completedPercent(row.remainingWork()))
                        .isLessThan(100);
                previousWork = row.remainingWork();
            }
        }
        assertThat(reachedCompletion).isTrue();
        CampaignView.Active afterAck = activeCampaign(session);
        assertThat(findProject(afterAck, "satellite").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(findProject(afterAck, "satellite").completedPercent()).isEqualTo(100);
        assertThat(afterAck.economy().homeItemStock().getOrDefault("satellite", 0))
                .isZero();

        // Open Info-Buy and stage 1 Satellite order -> pauses clock, blocks navigation/boost, defers manual save.
        assertThat(submit(session, new GameCommand.OpenInfoBuy()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenManufacturingEditor("satellite"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).economy().manufacturing().editor())
                .isInstanceOf(ActiveManufacturingEditorView.Open.class);

        assertThat(submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.REJECTED);

        int counterBeforeEditorTick = activeCampaign(session).opportunityCounter();
        advanceOpportunityOnly(session);
        assertThat(activeCampaign(session).opportunityCounter()).isEqualTo(counterBeforeEditorTick);

        CommandOutcome deferredSave = submit(session, new GameCommand.RequestSave(1, "req-editor"));
        assertThat(deferredSave.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(deferredSave.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);

        // Adjust +1 -> Confirm: debits 780 Credits and (37,31,12,5,0,0) ores immediately, sets queue=1, pieceWork=50,
        // flushes save!
        CampaignView.Active beforeOrder = activeCampaign(session);
        long creditsBefore = beforeOrder.resources().credits();
        long detBefore = beforeOrder.resources().detoxin();
        long eneBefore = beforeOrder.resources().energon();
        long kreBefore = beforeOrder.resources().kremir();
        long lepBefore = beforeOrder.resources().lepitium();

        assertThat(submit(session, new GameCommand.AdjustManufacturingQuantity(1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CommandOutcome confirmed = submit(session, new GameCommand.ConfirmManufacturingOrder());
        assertThat(confirmed.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(confirmed.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);

        CampaignView.Active afterOrder = activeCampaign(session);
        assertThat(afterOrder.resources().credits()).isEqualTo(creditsBefore - 780L);
        assertThat(afterOrder.resources().detoxin()).isEqualTo(detBefore - 37);
        assertThat(afterOrder.resources().energon()).isEqualTo(eneBefore - 31);
        assertThat(afterOrder.resources().kremir()).isEqualTo(kreBefore - 12);
        assertThat(afterOrder.resources().lepitium()).isEqualTo(lepBefore - 5);
        assertThat(findManufacturingEntry(afterOrder, "satellite").stock()).isZero();
        assertThat(findManufacturingEntry(afterOrder, "satellite").queue()).isEqualTo(1);
        assertThat(findManufacturingEntry(afterOrder, "satellite").pieceWork()).isEqualTo(50);

        // Advance 4 hours -> pieceWork=10, stock=0; 5th hour -> pieceWork=0, queue=0, stock=1!
        for (int h = 0; h < 4; h++) {
            advanceOneHourWithAutoAckExceptResearch(session);
        }
        CampaignView.Active afterFourBuildHours = activeCampaign(session);
        ManufacturingEntryView fourHourEntry = findManufacturingEntry(afterFourBuildHours, "satellite");
        assertThat(fourHourEntry.pieceWork()).isEqualTo(10);
        assertThat(fourHourEntry.queue()).isEqualTo(1);
        assertThat(fourHourEntry.stock()).isZero();

        advanceOneHourWithAutoAckExceptResearch(session);
        CampaignView.Active afterFiveBuildHours = activeCampaign(session);
        ManufacturingEntryView fiveHourEntry = findManufacturingEntry(afterFiveBuildHours, "satellite");
        assertThat(fiveHourEntry.pieceWork()).isZero();
        assertThat(fiveHourEntry.queue()).isZero();
        assertThat(fiveHourEntry.stock()).isEqualTo(1);
        assertThat(afterFiveBuildHours.economy().homeItemStock()).containsEntry("satellite", 1);

        // Open Star Map and deploy stock satellite directly onto Apollo (amnesty.p5.m1, no fleet required).
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p5.m1"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CampaignView.Active afterDeploy = activeCampaign(session);
        assertThat(afterDeploy.economy().recon().bodySatellites())
                .containsEntry("amnesty.p5.m1", SatelliteState.REGULAR);
        assertThat(afterDeploy.economy().homeItemStock().getOrDefault("satellite", 0))
                .isZero();

        // Duplicate deploy on same body is rejected cleanly.
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p5.m1"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);

        // Progressive survey crosses Info 6 without blocking notice, then crosses Info 10 emitting MiningReadiness +
        // Miner Station clue!
        boolean seenSix = false;
        boolean seenTenNotice = false;
        for (int h = 0; h < 150 && !seenTenNotice; h++) {
            advanceOneHour(session);
            while (activeCampaign(session).pendingNotice() instanceof PendingNoticeView pn
                    && !(pn instanceof PendingNoticeView.None)) {
                if (pn instanceof PendingNoticeView.ReconNotice rn && "amnesty.p5.m1".equals(rn.bodyId())) {
                    assertThat(findKnownBody(activeCampaign(session), "amnesty.p5.m1")
                                    .infoLevel())
                            .isEqualTo(10);
                    assertThat(rn.kind()).isEqualTo("MINING_READY");
                    assertThat(submit(session, new GameCommand.AcknowledgeNotice(rn.noticeId()))
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                    seenTenNotice = true;
                } else {
                    String id = extractNoticeId(pn);
                    assertThat(submit(session, new GameCommand.AcknowledgeNotice(id))
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                }
            }
            int apolloInfo =
                    findKnownBody(activeCampaign(session), "amnesty.p5.m1").infoLevel();
            if (apolloInfo >= 6 && apolloInfo < 10) {
                seenSix = true;
            }
        }
        assertThat(seenSix).isTrue();
        assertThat(seenTenNotice).isTrue();
        var messages = activeCampaign(session).economy().messages();
        assertThat(messages)
                .anySatisfy(m -> assertThat(m.messageLine()).isEqualTo(2))
                .anySatisfy(m -> assertThat(m.kind()).isEqualTo("MINING_READY"));
        int miningReadyIdx = -1;
        int line2Idx = -1;
        for (int i = 0; i < messages.size(); i++) {
            if ("MINING_READY".equals(messages.get(i).kind()) && miningReadyIdx < 0) {
                miningReadyIdx = i;
            }
            if (messages.get(i).messageLine() == 2 && line2Idx < 0) {
                line2Idx = i;
            }
        }
        assertThat(miningReadyIdx).isNotNegative();
        assertThat(line2Idx).isGreaterThan(miningReadyIdx);
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isPositive();
    }

    @Test
    @DisplayName(
            "Skill-shortfall stalls research at B=8000 (20%), completion follow-on waits for ACK, and off-home satellite schedules theft")
    void skillShortfallStallFollowOnAckAndOffHomeTheft() {
        var storage = new InMemorySaveStorage();
        NewGameSeed baseSeed = NewGameSeedLoader.loadStandard(CATALOGUE);

        var inventions = new ArrayList<InventionEntry>(baseSeed.inventions().size());
        for (InventionEntry entry : baseSeed.inventions()) {
            String slug = entry.id().value();
            if ("satellite-carrier".equals(slug) || "galleon".equals(slug)) {
                inventions.add(new InventionEntry(entry.id(), ResearchKnowledge.AVAILABLE, -1));
            } else {
                inventions.add(entry);
            }
        }
        var items = new LinkedHashMap<>(baseSeed.records().items());
        items.put("satellite", 2);
        var modifiedRecords = new OpeningRecords(
                baseSeed.records().colonies(),
                baseSeed.records().deployments(),
                baseSeed.records().retainedConstructionPower(),
                baseSeed.records().candidateMemory(),
                baseSeed.records().researchWork(),
                baseSeed.records().queue(),
                baseSeed.records().pieceWork(),
                items,
                baseSeed.records().localAvailability());
        var seed = new NewGameSeed(
                baseSeed.catalogueSetId(),
                baseSeed.catalogueFingerprint(),
                baseSeed.date(),
                baseSeed.credits(),
                baseSeed.homeOres(),
                baseSeed.productionRate(),
                baseSeed.storyGrade(),
                baseSeed.universe(),
                inventions,
                baseSeed.politics(),
                baseSeed.forces(),
                modifiedRecords);

        PlaySession session = PlaySession.forRandomTesting(CATALOGUE, seed, 77777L, storage, () -> 77777L);
        enterCommandRoom(session);

        // Verify zero research progress while no developer is appointed.
        assertThat(submit(session, new GameCommand.OpenResearch()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.ToggleResearch("satellite-carrier"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        advanceOneHourWithAutoAckAll(session);
        assertThat(findProject(activeCampaign(session), "satellite-carrier").remainingWork())
                .isEqualTo(10_000);

        // Undiscovered planet moon (amnesty.p3.m3) must be rejected before deployment.
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p3.m3"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);

        // Deploy off-home satellite on visible amnesty.p2 -> sets -30 & theft timer 5..14.
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p2"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).economy().recon().bodySatellites())
                .containsEntry("amnesty.p2", new SatelliteState.TheftCooldown(30));
        int initialTheftTimer = activeCampaign(session).economy().recon().satelliteTheftTimer();
        assertThat(initialTheftTimer).isBetween(5, 14);

        // Advance until theft triggers + ACK it -> satelliteTheftDone becomes true and off-home deploy rejects
        // thereafter!
        boolean theftSeen = false;
        for (int i = 0; i < initialTheftTimer + 2 && !theftSeen; i++) {
            advanceOneHour(session);
            while (activeCampaign(session).pendingNotice() instanceof PendingNoticeView pn
                    && !(pn instanceof PendingNoticeView.None)) {
                if (pn instanceof PendingNoticeView.SatelliteTheft st) {
                    theftSeen = true;
                    assertThat(submit(session, new GameCommand.AcknowledgeNotice(st.noticeId()))
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                } else {
                    assertThat(submit(session, new GameCommand.AcknowledgeNotice(extractNoticeId(pn)))
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                }
            }
        }
        assertThat(theftSeen).isTrue();
        assertThat(activeCampaign(session).economy().recon().satelliteTheftDone())
                .isTrue();
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(activeCampaign(session).economy().diplomacy().activeAlienScene())
                .isEqualTo(9);
        assertThat(submit(session, new GameCommand.DismissAlienScene()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p2"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p4"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        // Home planet 5 moon (amnesty.p5.m1) remains deployable even after satelliteTheftDone!
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p5.m1"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        // Hire Thomas Dempsey (3/3/4/2): Galleon requires 5/5/4/0 (shortfall D=4 -> limit B=8000 -> stalls <= 8000).
        assertThat(submit(session, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.HireCandidate("thomas-dempsey"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenResearch()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.ToggleResearch("galleon")).status())
                .isEqualTo(CommandStatus.APPLIED);
        int galleonShortfall = findProject(activeCampaign(session), "galleon").skillShortfall();
        assertThat(galleonShortfall).isEqualTo(4);
        for (int h = 0; h < 60; h++) {
            advanceOneHourWithAutoAckExceptResearch(session);
        }
        ResearchProjectView stalledGalleon = findProject(activeCampaign(session), "galleon");
        int workAtHour60 = stalledGalleon.remainingWork();
        assertThat(workAtHour60).isBetween(7900, 8000);
        for (int h = 0; h < 5; h++) {
            advanceOneHourWithAutoAckExceptResearch(session);
        }
        assertThat(findProject(activeCampaign(session), "galleon").remainingWork())
                .isEqualTo(workAtHour60);
        assertThat(findProject(activeCampaign(session), "galleon").completedPercent())
                .isEqualTo(20);

        // Switch to satellite-carrier -> completes & waits for ACK before unlocking fleetAccess & groupKind 3!
        assertThat(submit(session, new GameCommand.ToggleResearch("satellite-carrier"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        boolean carrierCompleted = false;
        for (int h = 0; h < 25 && !carrierCompleted; h++) {
            advanceOneHourWithAutoAckExceptResearch(session);
            if (activeCampaign(session).pendingNotice() instanceof PendingNoticeView.ResearchCompleted) {
                carrierCompleted = true;
            }
        }
        assertThat(carrierCompleted).isTrue();
        CampaignView.Active completedPreAck = activeCampaign(session);
        assertThat(session.campaignDiagnostics()
                        .orElseThrow()
                        .strategic()
                        .forces()
                        .fleetAccess())
                .isFalse();

        var rc = (PendingNoticeView.ResearchCompleted) completedPreAck.pendingNotice();
        assertThat(submit(session, new GameCommand.AcknowledgeNotice(rc.noticeId()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.campaignDiagnostics()
                        .orElseThrow()
                        .strategic()
                        .forces()
                        .fleetAccess())
                .isTrue();
        assertThat(session.campaignDiagnostics()
                        .orElseThrow()
                        .strategic()
                        .forces()
                        .groupKindPermissions())
                .containsExactly(false, false, false, true);

        // Verify off-home marker steps across midnights to zero (-30 -> -20 -> -10 -> 0).
        SatelliteState satMarker =
                activeCampaign(session).economy().recon().bodySatellites().get("amnesty.p2");
        for (int h = 0; h < 72 && satMarker.isTheftCooldown(); h++) {
            advanceOneHourWithAutoAckAll(session);
            satMarker =
                    activeCampaign(session).economy().recon().bodySatellites().get("amnesty.p2");
        }
        assertThat(satMarker).isEqualTo(SatelliteState.NONE);
    }

    private static void advanceOneHourWithAutoAckAll(PlaySession session) {
        advanceOneHour(session);
        while (activeCampaign(session).pendingNotice() instanceof PendingNoticeView pn
                && !(pn instanceof PendingNoticeView.None)) {
            assertThat(submit(session, new GameCommand.AcknowledgeNotice(extractNoticeId(pn)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
    }

    private static void advanceOneHourWithAutoAckExceptResearch(PlaySession session) {
        advanceOneHour(session);
        while (activeCampaign(session).pendingNotice() instanceof PendingNoticeView pn
                && !(pn instanceof PendingNoticeView.None)
                && !(pn instanceof PendingNoticeView.ResearchCompleted)) {
            assertThat(submit(session, new GameCommand.AcknowledgeNotice(extractNoticeId(pn)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
    }

    private static String extractNoticeId(PendingNoticeView pn) {
        return switch (pn) {
            case PendingNoticeView.IdeaReady r -> r.noticeId();
            case PendingNoticeView.CourseCompleted c -> c.noticeId();
            case PendingNoticeView.CivilNotice cv -> cv.noticeId();
            case PendingNoticeView.DiscoveryPrompt dp -> dp.noticeId();
            case PendingNoticeView.LocalJobReturned lj -> lj.noticeId();
            case PendingNoticeView.ReconNotice rn -> rn.noticeId();
            case PendingNoticeView.SatelliteTheft st -> st.noticeId();
            case PendingNoticeView.ResearchCompleted rc -> rc.noticeId();
            case PendingNoticeView.ResearchAdvisory ra -> ra.noticeId();
            case PendingNoticeView.MoonExploration me -> me.noticeId();
            case PendingNoticeView.FirstContact fc -> fc.noticeId();
            case PendingNoticeView.StoryMessageLine sm -> sm.noticeId();
            case PendingNoticeView.ColonyFounded cf -> cf.noticeId();
            case PendingNoticeView.CampaignAlert ca -> ca.noticeId();
            case PendingNoticeView.None _ -> throw new IllegalStateException();
        };
    }

    private static void enterCommandRoom(PlaySession session) {
        assertThat(submit(session, new GameCommand.OpenNewGameSetup()).status()).isEqualTo(CommandStatus.APPLIED);
        for (Improvement improvement : Improvement.values()) {
            assertThat(submit(session, new GameCommand.SetImprovement(improvement, false))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        assertThat(submit(session, new GameCommand.AdvanceFromNewGameSetup()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE)).status())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static void advanceOneHour(PlaySession session) {
        assertThat(submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        advanceOpportunityOnly(session);
    }

    private static void advanceOpportunityOnly(PlaySession session) {
        assertThat(submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }

    private static CampaignView.Active activeCampaign(PlaySession session) {
        return (CampaignView.Active) session.gateway().readProjection().campaign();
    }

    private static ResearchProjectView findProject(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> p.inventionId().equals(inventionId))
                .findFirst()
                .orElseThrow();
    }

    private static ManufacturingEntryView findManufacturingEntry(CampaignView.Active active, String recipeId) {
        return active.economy().manufacturing().entries().stream()
                .filter(e -> e.recipeId().equals(recipeId))
                .findFirst()
                .orElseThrow();
    }

    private static KnownBodyView findKnownBody(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> b.bodyId().equals(bodyId))
                .findFirst()
                .orElseThrow();
    }

    private static NewGameSeed seedWithHomeOres100() throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String zeroBlock = "\"homeOres\": {\n"
                + "        \"detoxin\": 0,\n"
                + "        \"energon\": 0,\n"
                + "        \"kremir\": 0,\n"
                + "        \"lepitium\": 0,\n"
                + "        \"raenium\": 0,\n"
                + "        \"texon\": 0";
        String stockedBlock = "\"homeOres\": {\n"
                + "        \"detoxin\": 100,\n"
                + "        \"energon\": 100,\n"
                + "        \"kremir\": 100,\n"
                + "        \"lepitium\": 100,\n"
                + "        \"raenium\": 10,\n"
                + "        \"texon\": 10";
        assertThat(raw).contains(zeroBlock);
        return NewGameSeedLoader.decode(
                raw.replace(zeroBlock, stockedBlock).getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    @Test
    @DisplayName(
            "Subscreens, wrong-screen refusals, partial refunds, deferred cancel-save flush, course availability, FIFO 100-message eviction, and COLONY_INFO satellite refusals behave strictly")
    void subscreensCourseAvailabilityPartialRefundsDeferredSaveFifoAndSatelliteRefusals() throws IOException {
        Path saveDir = tempDir.resolve("saves-subscreens");
        var storage = new FileSaveStorage(saveDir);
        NewGameSeed baseSeed = seedWithHomeOres100();
        var inventions = new ArrayList<InventionEntry>(baseSeed.inventions().size());
        for (InventionEntry entry : baseSeed.inventions()) {
            if ("satellite".equals(entry.id().value())) {
                inventions.add(new InventionEntry(entry.id(), ResearchKnowledge.DONE, -1));
            } else if ("galleon".equals(entry.id().value())) {
                inventions.add(new InventionEntry(entry.id(), ResearchKnowledge.AVAILABLE, -1));
            } else {
                inventions.add(entry);
            }
        }
        var items = new LinkedHashMap<>(baseSeed.records().items());
        items.put("satellite", 1);
        var deployments = new ArrayList<>(baseSeed.records().deployments());
        deployments.removeIf(d -> "amnesty.p4".equals(d.body()));
        deployments.add(new Deployment("amnesty.p4", 1, 0, SatelliteState.NONE, 0));
        var modifiedRecords = new OpeningRecords(
                baseSeed.records().colonies(),
                deployments,
                baseSeed.records().retainedConstructionPower(),
                baseSeed.records().candidateMemory(),
                baseSeed.records().researchWork(),
                baseSeed.records().queue(),
                baseSeed.records().pieceWork(),
                items,
                baseSeed.records().localAvailability());
        var seed = new NewGameSeed(
                baseSeed.catalogueSetId(),
                baseSeed.catalogueFingerprint(),
                baseSeed.date(),
                baseSeed.credits(),
                baseSeed.homeOres(),
                baseSeed.productionRate(),
                baseSeed.storyGrade(),
                baseSeed.universe(),
                inventions,
                baseSeed.politics(),
                baseSeed.forces(),
                modifiedRecords);
        PlaySession session = PlaySession.forRandomTesting(CATALOGUE, seed, 2468L, storage, () -> 2468L);
        enterCommandRoom(session);

        // Hidden bodies must not be exposed in recon summary maps.
        assertThat(activeCampaign(session).economy().recon().bodySatellites())
                .doesNotContainKeys("amnesty.p3.m3", "amnesty.p7");
        assertThat(activeCampaign(session).economy().recon().bodyInfoRemainders())
                .doesNotContainKeys("amnesty.p3.m3", "amnesty.p7");

        // Subscreen navigation & wrong-screen refusals.
        assertThat(submit(session, new GameCommand.OpenShipInfo()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);
        assertThat(submit(session, new GameCommand.ToggleResearch("galleon")).status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.AdjustManufacturingQuantity(1))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.ConfirmManufacturingOrder()).status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.CancelManufacturingOrder()).status())
                .isEqualTo(CommandStatus.REJECTED);

        assertThat(submit(session, new GameCommand.OpenMessagesLog()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.MESSAGES_LOG);

        assertThat(submit(session, new GameCommand.OpenResearch()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenManufacturingEditor("satellite"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p5.m1"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);

        // Developer hired + sent to university course: developerAvailable=false while
        // developerHiredWithExperience=true.
        assertThat(submit(session, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.HireCandidate("thomas-dempsey"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).economy().research().developerAvailable())
                .isTrue();
        assertThat(activeCampaign(session).economy().research().developerHiredWithExperience())
                .isTrue();

        assertThat(submit(session, new GameCommand.RequestCourseQuote(StaffRole.DEVELOPER, 1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.ConfirmCourseQuote()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).economy().research().developerAvailable())
                .isFalse();
        assertThat(activeCampaign(session).economy().research().developerHiredWithExperience())
                .isTrue();

        // Info-Buy wrong-context editor commands without open editor, then deferred save flush via
        // CancelManufacturingOrder.
        assertThat(submit(session, new GameCommand.OpenInfoBuy()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdjustManufacturingQuantity(1))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.ConfirmManufacturingOrder()).status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.CancelManufacturingOrder()).status())
                .isEqualTo(CommandStatus.REJECTED);

        assertThat(submit(session, new GameCommand.OpenManufacturingEditor("satellite"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestSave(2, "deferred-cancel"))
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(submit(session, new GameCommand.CancelManufacturingOrder())
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(saveDir.resolve("slot-02.json")).exists();

        // Confirm 2 satellites -> pieceWork initialises to 50 -> reopen & reduce 2 -> 1 (partial refund), cannot go
        // 1 -> 0 while pieceWork > 0.
        long creditsBeforeOrder = activeCampaign(session).resources().credits();
        assertThat(submit(session, new GameCommand.OpenManufacturingEditor("satellite"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdjustManufacturingQuantity(2))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.ConfirmManufacturingOrder()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).resources().credits()).isEqualTo(creditsBeforeOrder - (2L * 780L));
        ManufacturingEntryView ordered = findManufacturingEntry(activeCampaign(session), "satellite");
        assertThat(ordered.queue()).isEqualTo(2);
        assertThat(ordered.pieceWork()).isEqualTo(50);

        assertThat(submit(session, new GameCommand.OpenManufacturingEditor("satellite"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdjustManufacturingQuantity(-1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdjustManufacturingQuantity(-1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        var editor = (ActiveManufacturingEditorView.Open)
                activeCampaign(session).economy().manufacturing().editor();
        assertThat(editor.stagedQuantity()).isEqualTo(1);
        assertThat(editor.netCreditDelta()).isEqualTo(780L);
        assertThat(submit(session, new GameCommand.ConfirmManufacturingOrder()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).resources().credits()).isEqualTo(creditsBeforeOrder - 780L);
        assertThat(findManufacturingEntry(activeCampaign(session), "satellite").queue())
                .isEqualTo(1);

        // COLONY_INFO direct satellite deployment + refusals on founded home, droid-occupied body, hidden body, and 0
        // stock.
        assertThat(submit(session, new GameCommand.OpenColonyInfo()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p5"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p4"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p3.m3"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p5.m1"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).economy().homeItemStock().getOrDefault("satellite", 0))
                .isZero();
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p2"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);

        // Inject 99 saved messages into slot-01.json, reload, and verify 100-entry FIFO eviction on MiningReadiness +
        // Message line 2.
        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestSave(1, "fifo-base")).status())
                .isEqualTo(CommandStatus.APPLIED);
        var injectedMessages = new ArrayList<String>(99);
        for (int i = 1; i <= 99; i++) {
            injectedMessages.add(
                    "{\"bodyId\":\"\",\"day\":1,\"detail\":{\"kind\":\"plain\",\"text\":\"msg-"
                            + i
                            + "\"},\"hour\":1,\"kind\":\"EVENT\",\"messageLine\":0,\"month\":1,\"subjectId\":\"\",\"year\":2927}");
        }
        String slotOneJson = Files.readString(saveDir.resolve("slot-01.json"), StandardCharsets.UTF_8);
        String with99 = recomputeSaveSha256(
                slotOneJson.replace("\"messages\":[]", "\"messages\":[" + String.join(",", injectedMessages) + "]"));
        Files.writeString(saveDir.resolve("slot-01.json"), with99, StandardCharsets.UTF_8);
        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).economy().messages()).hasSize(99);

        boolean reachedMining = false;
        for (int h = 0; h < 120 && !reachedMining; h++) {
            advanceOneHourWithAutoAckAll(session);
            if (findKnownBody(activeCampaign(session), "amnesty.p5.m1").infoLevel() >= 10) {
                reachedMining = true;
            }
        }
        assertThat(reachedMining).isTrue();
        var postMessages = activeCampaign(session).economy().messages();
        assertThat(postMessages).hasSize(100);
        assertThat(postMessages.getFirst().detail()).isEqualTo(LocalisedText.plain("msg-3"));
        assertThat(postMessages.get(97).kind()).isEqualTo("MANUFACTURING_COMPLETED");
        assertThat(postMessages.get(98).kind()).isEqualTo("MINING_READY");
        assertThat(postMessages.get(99).messageLine()).isEqualTo(2);
    }

    @Test
    @DisplayName(
            "Live PlaySession rejects invalid persistence quantities/deployments as LOAD_FAILED while staying HEALTHY")
    void badSavesReturnLoadFailedWithoutFaultingLiveSession() throws IOException {
        Path saveDir = tempDir.resolve("saves-bad");
        var storage = new FileSaveStorage(saveDir);
        PlaySession session =
                PlaySession.forRandomTesting(CATALOGUE, seedWithHomeOres100(), 1111L, storage, () -> 1111L);
        enterCommandRoom(session);
        advanceOneHourWithAutoAckAll(session);
        assertThat(activeCampaign(session).elapsedHours()).isEqualTo(1);

        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestSave(1, "clean-1")).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        String cleanJson = Files.readString(saveDir.resolve("slot-01.json"), StandardCharsets.UTF_8);

        for (var mutation : List.of(
                new String[] {"\"pieceWork\":{\"aircraft\":0", "\"pieceWork\":{\"aircraft\":10"},
                new String[] {"\"body\":\"amnesty.p5\",\"droids\":2,", "\"body\":\"amnesty.p5\",\"droids\":-1,"})) {
            assertThat(cleanJson).contains(mutation[0]);
            String mutated = recomputeSaveSha256(cleanJson.replace(mutation[0], mutation[1]));
            Files.writeString(saveDir.resolve("slot-01.json"), mutated, StandardCharsets.UTF_8);

            CommandOutcome outcome = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
            assertThat(outcome.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(outcome.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
            assertThat(outcome.projection().health()).isEqualTo(SessionHealth.HEALTHY);
            assertThat(session.gateway().readProjection().health()).isEqualTo(SessionHealth.HEALTHY);
            assertThat(activeCampaign(session).elapsedHours()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName(
            "Full PlaySession save/load round-trip resumes active research, manufacturing queue/pieceWork, recon/theft, and message logs")
    void fullSaveLoadRoundTripResumesMidResearchManufacturingReconTheftAndMessages() throws IOException {
        var storage = new InMemorySaveStorage();
        NewGameSeed baseSeed = seedWithHomeOres100();
        var inventions = new ArrayList<InventionEntry>(baseSeed.inventions().size());
        for (InventionEntry entry : baseSeed.inventions()) {
            if ("galleon".equals(entry.id().value())) {
                inventions.add(new InventionEntry(entry.id(), ResearchKnowledge.AVAILABLE, -1));
            } else {
                inventions.add(entry);
            }
        }
        var items = new LinkedHashMap<>(baseSeed.records().items());
        items.put("satellite", 2);
        var modifiedRecords = new OpeningRecords(
                baseSeed.records().colonies(),
                baseSeed.records().deployments(),
                baseSeed.records().retainedConstructionPower(),
                baseSeed.records().candidateMemory(),
                baseSeed.records().researchWork(),
                baseSeed.records().queue(),
                baseSeed.records().pieceWork(),
                items,
                baseSeed.records().localAvailability());
        var seed = new NewGameSeed(
                baseSeed.catalogueSetId(),
                baseSeed.catalogueFingerprint(),
                baseSeed.date(),
                baseSeed.credits(),
                baseSeed.homeOres(),
                baseSeed.productionRate(),
                baseSeed.storyGrade(),
                baseSeed.universe(),
                inventions,
                baseSeed.politics(),
                baseSeed.forces(),
                modifiedRecords);

        PlaySession source = PlaySession.forRandomTesting(CATALOGUE, seed, 5555L, storage, () -> 5555L);
        enterCommandRoom(source);
        assertThat(submit(source, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.HireCandidate("thomas-dempsey"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        // Complete satellite first so message log is non-empty, then start Galleon research mid-project.
        assertThat(submit(source, new GameCommand.OpenResearch()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.ToggleResearch("satellite")).status())
                .isEqualTo(CommandStatus.APPLIED);
        for (int h = 0; h < 12; h++) {
            advanceOneHourWithAutoAckAll(source);
        }
        assertThat(activeCampaign(source).economy().messages())
                .anySatisfy(m -> assertThat(m.kind()).isEqualTo("RESEARCH_COMPLETED"));

        // Deploy seeded satellites on home moon Apollo and off-home Amnesty p2 (sets satelliteTheftTimer > 0).
        assertThat(submit(source, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.DeployStockSatellite("amnesty.p5.m1"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.DeployStockSatellite("amnesty.p2"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        // Start satellite manufacturing (2 ordered -> after 1 hour: queue=2, pieceWork=40) and Galleon mid-research.
        assertThat(submit(source, new GameCommand.OpenInfoBuy()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.OpenManufacturingEditor("satellite"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.AdjustManufacturingQuantity(2))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.ConfirmManufacturingOrder()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.OpenResearch()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.ToggleResearch("galleon")).status())
                .isEqualTo(CommandStatus.APPLIED);
        advanceOneHourWithAutoAckAll(source);

        CampaignView.Active beforeSave = activeCampaign(source);
        int galleonWorkBeforeSave = findProject(beforeSave, "galleon").remainingWork();
        assertThat(galleonWorkBeforeSave).isGreaterThan(0).isLessThan(ResearchManager.INITIAL_WORK);
        assertThat(findManufacturingEntry(beforeSave, "satellite").queue()).isEqualTo(2);
        assertThat(findManufacturingEntry(beforeSave, "satellite").pieceWork()).isEqualTo(40);
        int satelliteTheftTimerBeforeSave = beforeSave.economy().recon().satelliteTheftTimer();
        assertThat(satelliteTheftTimerBeforeSave).isPositive();
        int msgCountBeforeSave = beforeSave.economy().messages().size();

        assertThat(submit(source, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.RequestSave(1, "roundtrip")).status())
                .isEqualTo(CommandStatus.APPLIED);

        // Reload into a fresh PlaySession and continue gameplay.
        PlaySession loaded = PlaySession.forRandomTesting(CATALOGUE, seed, 6666L, storage, () -> 6666L);
        assertThat(submit(loaded, new GameCommand.OpenEntryDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(loaded, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        CampaignView.Active restored = activeCampaign(loaded);
        assertThat(restored.economy().research().activeInventionId()).isEqualTo("galleon");
        assertThat(findProject(restored, "galleon").remainingWork()).isEqualTo(galleonWorkBeforeSave);
        assertThat(findManufacturingEntry(restored, "satellite").queue()).isEqualTo(2);
        assertThat(findManufacturingEntry(restored, "satellite").pieceWork()).isEqualTo(40);
        assertThat(restored.economy().recon().bodySatellites()).containsEntry("amnesty.p5.m1", SatelliteState.REGULAR);
        assertThat(restored.economy().recon().bodySatellites())
                .containsEntry("amnesty.p2", new SatelliteState.TheftCooldown(30));
        assertThat(restored.economy().recon().satelliteTheftTimer()).isEqualTo(satelliteTheftTimerBeforeSave);
        assertThat(restored.economy().messages()).hasSize(msgCountBeforeSave);

        boolean theftFired = false;
        for (int h = 0; h < 20 && !theftFired; h++) {
            advanceOneHour(loaded);
            while (activeCampaign(loaded).pendingNotice() instanceof PendingNoticeView pn
                    && !(pn instanceof PendingNoticeView.None)) {
                if (pn instanceof PendingNoticeView.SatelliteTheft) {
                    theftFired = true;
                }
                assertThat(submit(loaded, new GameCommand.AcknowledgeNotice(extractNoticeId(pn)))
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
            }
        }
        assertThat(theftFired).isTrue();
        CampaignView.Active afterResume = activeCampaign(loaded);
        assertThat(findProject(afterResume, "galleon").remainingWork()).isLessThan(galleonWorkBeforeSave);
        assertThat(afterResume.economy().homeItemStock().getOrDefault("satellite", 0))
                .isGreaterThanOrEqualTo(2);
        assertThat(afterResume.economy().recon().satelliteTheftDone()).isTrue();
        assertThat(afterResume.economy().messages())
                .anySatisfy(m -> assertThat(m.kind()).isEqualTo("SATELLITE_THEFT"));
    }

    private static String recomputeSaveSha256(String json) {
        ParsedJsonObject envelope = StrictJson.parseObject(json, JsonBudget.NATIVE_SAVE, NullPolicy.ALLOW_FIELD_NULLS);
        return json.replace(envelope.requireString("sha256"), envelope.canonicalSha256Excluding("sha256"));
    }
}
