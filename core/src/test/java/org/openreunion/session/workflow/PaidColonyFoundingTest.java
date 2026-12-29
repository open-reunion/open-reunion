package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.ColonyStarterCatalogue;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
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
import org.openreunion.stores.OreStock;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class PaidColonyFoundingTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId PHOENIX = new SystemId("phoenix");
    private static final SystemId MIRACH = new SystemId("mirach");
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef.Planet AMNESTY_P1 = BodyRef.planet(AMNESTY, 1);
    private static final BodyRef.Planet AMNESTY_P2 = BodyRef.planet(AMNESTY, 2);
    private static final BodyRef.Planet AMNESTY_P3 = BodyRef.planet(AMNESTY, 3);
    private static final BodyRef.Planet AMNESTY_P4 = BodyRef.planet(AMNESTY, 4);
    private static final BodyRef.Planet AMNESTY_P7 = BodyRef.planet(AMNESTY, 7);
    private static final BodyRef.Planet PHOENIX_P1 = BodyRef.planet(PHOENIX, 1);
    private static final BodyRef.Planet MIRACH_P1 = BodyRef.planet(MIRACH, 1);
    private static final FactionId JAANOSIAN = new FactionId("jaanosian");

    @Test
    @DisplayName(
            "Colonisation guards Control Centre, recon, surface, foreign/founded state, builder rank, starter pricing, cancel, and 10-setup cap")
    void colonisationEligibilityBuilderRefusalsPricingCancelAndQueueCap() {
        var catalogue = buildColonisationCatalogue();

        // Missing Control Centre research refuses entry.
        var noCtrlRig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                250_000L,
                "elanor-brady",
                Map.of(
                        new InventionId("control-centre"), ResearchKnowledge.AVAILABLE,
                        new InventionId("nuclear-generator"), ResearchKnowledge.DONE),
                List.of(),
                List.of(),
                new ReunionLcg32(11L));
        CommandDispatchResult noCtrlRes = submit(noCtrlRig, new GameCommand.OpenColonisation("amnesty.p2"));
        assertThat(noCtrlRes).isInstanceOf(CommandDispatchResult.Rejected.class);
        assertThat(((CommandDispatchResult.Rejected) noCtrlRes).reason()).isEqualTo(RejectionReason.WRONG_PHASE);

        // With Control Centre DONE: check too-hot, foreign, founded, and exact builder rank refusals.
        var rig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                250_000L,
                null,
                Map.of(
                        new InventionId("control-centre"), ResearchKnowledge.DONE,
                        new InventionId("nuclear-generator"), ResearchKnowledge.UNKNOWN),
                List.of(),
                List.of(),
                new ReunionLcg32(17L));

        assertThat(((CommandDispatchResult.Rejected) submit(rig, new GameCommand.OpenColonisation("amnesty.p1")))
                        .reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(((CommandDispatchResult.Rejected) submit(rig, new GameCommand.OpenColonisation("amnesty.p7")))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);
        assertThat(((CommandDispatchResult.Rejected) submit(rig, new GameCommand.OpenColonisation("amnesty.p5")))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        // Unhired builder -> localised refusal token.
        assertRejectedDetail(
                rig,
                new GameCommand.OpenColonisation("amnesty.p2"),
                TextCatalogue.keyEcho().format(LocalisedText.of(TextKey.SURFACE_BUILD_NO_BUILDER)));

        // Grade 1 builder cannot build any paid colony.
        assertApplied(rig, new GameCommand.HireCandidate("arwen-nielson"));
        assertRejectedDetail(
                rig,
                new GameCommand.OpenColonisation("amnesty.p2"),
                TextCatalogue.keyEcho().format(LocalisedText.of(TextKey.REJECT_COLONISATION_BUILDER)));

        // Grade 2 builder works in Amnesty/Phoenix (< sys 3), refuses Mirach (sys 3).
        assertApplied(rig, new GameCommand.HireCandidate("elanor-brady"));
        assertRejectedDetail(
                rig,
                new GameCommand.OpenColonisation("mirach.p1"),
                TextCatalogue.keyEcho().format(LocalisedText.of(TextKey.REJECT_COLONISATION_BUILDER)));

        assertApplied(rig, new GameCommand.OpenColonisation("phoenix.p1"));
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COLONISATION);
        assertApplied(rig, new GameCommand.CancelColonisation());
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COLONY_SURFACE);

        // Grade 3 builder opens Colonisation in Mirach; test starter slot pricing & cancel under 108,000 credits.
        var priceRig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                108_000L,
                "william-forbs",
                Map.of(
                        new InventionId("control-centre"), ResearchKnowledge.DONE,
                        new InventionId("nuclear-generator"), ResearchKnowledge.UNKNOWN),
                List.of(),
                List.of(),
                new ReunionLcg32(19L));
        long creditsBefore = active(priceRig).resources().credits();
        long drawsBefore = drawCount(priceRig);
        assertApplied(priceRig, new GameCommand.OpenColonisation("amnesty.p2"));
        ColonisationEditorView editor = active(priceRig).economy().colonisationEditor();
        assertThat(editor.open()).isTrue();
        assertThat(editor.bodyId()).isEqualTo("amnesty.p2");
        assertThat(editor.totalCost()).isEqualTo(100_000L);
        assertThat(editor.slots()).hasSize(6);

        // Slot 1 (nuclear-generator) UNKNOWN -> Sorry; Slot 2 (windtrap) unsuitable on earth-like -> Sorry.
        assertThat(slot(editor, 1).available()).isFalse();
        assertThat(slot(editor, 2).available()).isFalse();
        assertRejected(priceRig, new GameCommand.ToggleColonisationStarter(1));
        assertRejected(priceRig, new GameCommand.ToggleColonisationStarter(2));

        // 108,000 credits: Mine (+6,000 -> 106,000) fits; Builder Plant (+21,000) and Housing (+5,000) refuse.
        assertApplied(priceRig, new GameCommand.ToggleColonisationStarter(4));
        assertThat(active(priceRig).economy().colonisationEditor().totalCost()).isEqualTo(106_000L);
        assertRejected(priceRig, new GameCommand.ToggleColonisationStarter(3));
        assertRejected(priceRig, new GameCommand.ToggleColonisationStarter(6));
        assertApplied(priceRig, new GameCommand.ToggleColonisationStarter(4));
        assertApplied(priceRig, new GameCommand.ToggleColonisationStarter(6));
        assertThat(active(priceRig).economy().colonisationEditor().totalCost()).isEqualTo(105_000L);

        // Cancel discards draft without debit, RNG draw, or starter task.
        assertApplied(priceRig, new GameCommand.CancelColonisation());
        assertThat(screenOf(priceRig)).isEqualTo(NavigationScreen.COLONY_SURFACE);
        assertThat(active(priceRig).resources().credits()).isEqualTo(creditsBefore);
        assertThat(drawCount(priceRig)).isEqualTo(drawsBefore);
        assertThat(active(priceRig).economy().starterTasks()).isEmpty();
        assertThat(active(priceRig).economy().colonisationEditor().open()).isFalse();

        // Low credits (<100,000) still opens editor, while Confirm refuses cleanly.
        var lowCreditRig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                50_000L,
                "william-forbs",
                Map.of(
                        new InventionId("control-centre"), ResearchKnowledge.DONE,
                        new InventionId("nuclear-generator"), ResearchKnowledge.DONE),
                List.of(),
                List.of(),
                new ReunionLcg32(23L));
        assertApplied(lowCreditRig, new GameCommand.OpenColonisation("amnesty.p2"));
        assertRejected(lowCreditRig, new GameCommand.ConfirmColonisation());
        assertThat(active(lowCreditRig).resources().credits()).isEqualTo(50_000L);
        assertApplied(lowCreditRig, new GameCommand.CancelColonisation());

        // Queue cap of 10 pending setups blocks an 11th OpenColonisation.
        var fullQueue = new ArrayList<ColonySetupTask>();
        for (int idx = 1; idx <= ColonyStarterCatalogue.MAX_PENDING_SETUPS; idx++) {
            BodyRef body = BodyRef.planet(new SystemId("s" + idx), 1);
            fullQueue.add(ColonySetupTask.inactive(body, List.of(false, false, false, false, false, false)));
        }
        var cappedRig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                500_000L,
                "william-forbs",
                Map.of(new InventionId("control-centre"), ResearchKnowledge.DONE),
                fullQueue,
                List.of(),
                new ReunionLcg32(31L));
        assertRejected(cappedRig, new GameCommand.OpenColonisation("amnesty.p2"));
    }

    @Test
    @DisplayName(
            "Paid colonisation defers on Colonisation screen, settles founding/construction/starter order, compacts tasks, and auto-places unplaced starters on surface view")
    void paidFoundingDeferralLifecycleCompactionAndSurfacePlacement() {
        var catalogue = buildColonisationCatalogue();
        var deployments =
                List.of(new OpeningRecords.Deployment(AMNESTY_P3.toBodyId().value(), 1, 2, SatelliteState.NONE, 0));
        var rig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                400_000L,
                "william-forbs",
                Map.of(
                        new InventionId("control-centre"), ResearchKnowledge.DONE,
                        new InventionId("nuclear-generator"), ResearchKnowledge.DONE),
                List.of(),
                deployments,
                new ReunionLcg32(777L));
        rig.lock.runLocked(
                () -> rig.campaign.acceptTestStoresAndOutpost(AMNESTY_P3, new OreStock(0, 0, 500, 0, 0, 0), 1));

        // Desert body amnesty.p3 enables Windtrap too; buy colony with Builder Plant (slot 3) & Mine (slot 4) ->
        // 127,000.
        assertApplied(rig, new GameCommand.OpenColonisation("amnesty.p3"));
        assertThat(slot(active(rig).economy().colonisationEditor(), 2).available())
                .isTrue();
        assertApplied(rig, new GameCommand.ToggleColonisationStarter(3));
        assertApplied(rig, new GameCommand.ToggleColonisationStarter(4));
        assertApplied(rig, new GameCommand.ConfirmColonisation());
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COLONY_SURFACE);
        assertThat(active(rig).resources().credits()).isEqualTo(273_000L);

        BodyEconomyView pendingView = active(rig).economy().body("amnesty.p3").orElseThrow();
        assertThat(pendingView.ownedByPlayer()).isTrue();
        assertThat(pendingView.founded()).isFalse();
        assertThat(pendingView.foundingPending()).isTrue();
        int remainingHours = pendingView.foundingHoursRemaining();
        assertThat(remainingHours).isIn(24, 48);
        assertThat(active(rig).knownBodies().stream()
                        .filter(kb -> kb.bodyId().equals("amnesty.p3"))
                        .findFirst()
                        .orElseThrow()
                        .infoLevel())
                .isEqualTo(45);
        assertThat(active(rig).localForces().stream()
                        .filter(lf -> lf.bodyId().equals("amnesty.p3"))
                        .findFirst()
                        .orElseThrow()
                        .capacityThousands())
                .isZero();
        assertThat(active(rig).economy().starterTasks()).hasSize(1);
        assertThat(active(rig).economy().starterTasks().getFirst().active()).isFalse();
        assertThat(active(rig).economy().starterTasks().getFirst().timers()).containsExactly(0, 0, 1, 1, 0, 0);

        for (int h = 0; h < remainingHours - 1; h++) {
            advanceAndAckAll(rig);
        }
        assertThat(active(rig).economy().body("amnesty.p3").orElseThrow().foundingHoursRemaining())
                .isEqualTo(1);

        // Open Colonisation on another body (amnesty.p2) before the due hour -> clock is paused and saves defer.
        assertApplied(rig, new GameCommand.OpenColonisation("amnesty.p2"));
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COLONISATION);
        assertApplied(rig, new GameCommand.RequestSave(1, "save-col"));
        assertThat(rig.lock.supplyLocked(() -> rig.preState.saveRequestStatus()))
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        assertRejected(rig, new GameCommand.OpenCampaignDisk());
        assertRejected(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(rig).economy().body("amnesty.p3").orElseThrow().foundingHoursRemaining())
                .isEqualTo(1);

        // Exit Colonisation cleanly -> deferred save completes automatically; test unsafe due-deferred context.
        assertApplied(rig, new GameCommand.CancelColonisation());
        assertThat(rig.lock.supplyLocked(() -> rig.preState.saveRequestStatus()))
                .isInstanceOf(SaveRequestStatus.Written.class);
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());

        // Due hour with unsafe founding context: foundingHoursRemaining hits 0 while foundingPending stays true!
        rig.lock.runLocked(() -> rig.preState.setUnsafeFoundingContextForTesting(true));
        advanceHourWaitNoAck(rig);
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        BodyEconomyView deferredView = active(rig).economy().body("amnesty.p3").orElseThrow();
        assertThat(deferredView.founded()).isFalse();
        assertThat(deferredView.foundingPending()).isTrue();
        assertThat(deferredView.foundingHoursRemaining()).isZero();
        assertThat(active(rig).economy().facilities().stream()
                        .filter(f -> f.bodyId().equals("amnesty.p3")))
                .isEmpty();

        // Another hour in unsafe context keeps deferred state intact without resetting or duplicating.
        advanceHourWaitNoAck(rig);
        deferredView = active(rig).economy().body("amnesty.p3").orElseThrow();
        assertThat(deferredView.founded()).isFalse();
        assertThat(deferredView.foundingPending()).isTrue();
        assertThat(deferredView.foundingHoursRemaining()).isZero();

        // Clear unsafe founding context and advance 1 safe hour -> ColonyFounded fires!
        rig.lock.runLocked(() -> rig.preState.setUnsafeFoundingContextForTesting(false));

        advanceHourWaitNoAck(rig);
        PendingNoticeView pendingNotice = active(rig).pendingNotice();
        assertThat(pendingNotice).isInstanceOf(PendingNoticeView.ColonyFounded.class);
        var foundedNotice = (PendingNoticeView.ColonyFounded) pendingNotice;
        assertThat(foundedNotice.bodyId()).isEqualTo("amnesty.p3");

        // Pre-ACK checks: founded still false, Command Centre auto-placed unplaced (255, 255), starters activated.
        assertThat(active(rig).economy().body("amnesty.p3").orElseThrow().founded())
                .isFalse();
        FacilityView preAckCmd = active(rig).economy().facilities().stream()
                .filter(f -> f.bodyId().equals("amnesty.p3") && f.typeId().equals("command-centre"))
                .findFirst()
                .orElseThrow();
        assertThat(preAckCmd.column()).isEqualTo(SurfaceTerrain.UNPLACED_COORD);
        int preAckCmdRemaining = preAckCmd.remainingWork();

        var activeTask = active(rig).economy().starterTasks().getFirst();
        assertThat(activeTask.active()).isTrue();
        int builderTimerAtFounding = activeTask.timers().get(2);
        int mineTimerAtFounding = activeTask.timers().get(3);
        assertThat(builderTimerAtFounding).isBetween(50, 59);
        assertThat(mineTimerAtFounding).isBetween(builderTimerAtFounding + 5, builderTimerAtFounding + 9);

        // ACK finishes founding, CONSTRUCTION works Command Centre, STARTER_SETUP ticks once, CIVIL skips body!
        assertApplied(rig, new GameCommand.AcknowledgeNotice(foundedNotice.noticeId()));
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);

        BodyEconomyView postAckView = active(rig).economy().body("amnesty.p3").orElseThrow();
        assertThat(postAckView.founded()).isTrue();
        assertThat(postAckView.foundingPending()).isFalse();
        assertThat(postAckView.foundingHoursRemaining()).isZero();
        assertThat(postAckView.population()).isBetween(2_000, 4_999);
        assertThat(postAckView.development()).isEqualTo(20);
        assertThat(postAckView.taxRate()).isEqualTo(3);
        assertThat(postAckView.morale()).isEqualTo(30.0);
        assertThat(postAckView.satellite()).isEqualTo(SatelliteState.NONE);
        assertThat(postAckView.deployedDroids()).isEqualTo(1);
        assertThat(postAckView.ores().kremir()).isEqualTo(500);
        assertThat(postAckView.episodes()).isEmpty();
        assertThat(postAckView.housingShortage()).isFalse();

        FacilityView postAckCmd = active(rig).economy().facilities().stream()
                .filter(f -> f.bodyId().equals("amnesty.p3") && f.typeId().equals("command-centre"))
                .findFirst()
                .orElseThrow();
        assertThat(postAckCmd.remainingWork()).isLessThanOrEqualTo(preAckCmdRemaining);
        var postHourTask = active(rig).economy().starterTasks().getFirst();
        assertThat(postHourTask.timers().get(2)).isEqualTo(builderTimerAtFounding - 1);
        assertThat(postHourTask.timers().get(3)).isEqualTo(mineTimerAtFounding - 1);

        // Surface placement fixes unplaced (255, 255) Command Centre with 0 cost & 0 RNG!
        long drawsBeforeSurface = drawCount(rig);
        long creditsBeforeSurface = active(rig).resources().credits();
        assertApplied(rig, new GameCommand.SelectBody("amnesty.p3"));
        assertApplied(rig, new GameCommand.OpenColonySurface());
        FacilityView placedCmd = active(rig).economy().facilities().stream()
                .filter(f -> f.bodyId().equals("amnesty.p3") && f.typeId().equals("command-centre"))
                .findFirst()
                .orElseThrow();
        assertThat(placedCmd.column()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);
        assertThat(placedCmd.row()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);
        assertThat(drawCount(rig)).isEqualTo(drawsBeforeSurface);
        assertThat(active(rig).resources().credits()).isEqualTo(creditsBeforeSurface);

        // Advance until Builder Plant matures while viewing HOME -> unplaced until switching back to amnesty.p3!
        assertApplied(rig, new GameCommand.SelectBody("amnesty.p5"));
        int remBuilder =
                active(rig).economy().starterTasks().getFirst().timers().get(2);
        for (int h = 0; h < remBuilder; h++) {
            advanceAndAckAll(rig);
        }
        FacilityView spawnedBuilder = active(rig).economy().facilities().stream()
                .filter(f -> f.bodyId().equals("amnesty.p3") && f.typeId().equals("builder-plant"))
                .findFirst()
                .orElseThrow();
        assertThat(spawnedBuilder.column()).isEqualTo(SurfaceTerrain.UNPLACED_COORD);
        assertApplied(rig, new GameCommand.SelectBody("amnesty.p3"));
        FacilityView placedBuilder = active(rig).economy().facilities().stream()
                .filter(f -> f.bodyId().equals("amnesty.p3") && f.typeId().equals("builder-plant"))
                .findFirst()
                .orElseThrow();
        assertThat(placedBuilder.column()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);
        assertThat(placedBuilder.row()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);

        // Direct unit contract: bare package STILL draws nextWord(10) on activation, and compaction
        // advances both shifted simultaneous setup tasks in the same hour!
        var manager = FacilityManager.empty();
        manager.addStarterTask(ColonySetupTask.inactive(AMNESTY_P4, List.of(false, false, false, false, false, false)));
        manager.addStarterTask(new ColonySetupTask(AMNESTY_P2, true, List.of(0, 0, 0, 1, 0, 0)));
        manager.addStarterTask(new ColonySetupTask(PHOENIX_P1, true, List.of(0, 0, 0, 0, 0, 1)));
        var bareTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(10, 4),
                new DrawTapeEntry.Word(60, 10),
                new DrawTapeEntry.Word(80, 10),
                new DrawTapeEntry.Word(60, 5),
                new DrawTapeEntry.Word(80, 5),
                new DrawTapeEntry.Word(60, 7),
                new DrawTapeEntry.Word(80, 7)));
        manager.activateStarterTasksForBody(AMNESTY_P4, catalogue, Optional.empty(), 1000, bareTape);
        assertThat(manager.starterTaskCount()).isEqualTo(3);
        manager.advanceStarterSetupHour(catalogue, _ -> Optional.empty(), 1000, bareTape);
        assertThat(manager.starterTaskCount()).isZero();
        assertThat(bareTape.remaining()).isZero();
    }

    @Test
    @DisplayName(
            "Colony purge and collapse cancel pending founding and starter tasks without refund, and Station Expansion handles 1..4 stations and deferred pending capacity")
    void lossCancellationAndStationExpansionContracts() {
        var catalogue = buildColonisationCatalogue();

        // Direct purge clears pending founding & starter tasks.
        var manager = FacilityManager.empty();
        manager.addStarterTask(ColonySetupTask.inactive(AMNESTY_P2, List.of(false, false, true, false, false, false)));
        var pendingCol = ColonyState.unfounded(ColonyHazardState.NONE);
        pendingCol.startPendingFounding(24);
        manager.purgeBody(AMNESTY_P2);
        pendingCol.cancelPendingFounding();
        assertThat(pendingCol.foundingPending()).isFalse();
        assertThat(pendingCol.foundingHoursRemaining()).isZero();
        assertThat(manager.starterTasks()).isEmpty();

        // Live campaign collapse while starter tasks are still counting down purges starter tasks & prevents revival.
        var collapseRig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                400_000L,
                "william-forbs",
                Map.of(new InventionId("control-centre"), ResearchKnowledge.DONE),
                List.of(),
                List.of(),
                new ReunionLcg32(99L));
        assertApplied(collapseRig, new GameCommand.OpenColonisation("amnesty.p2"));
        assertApplied(collapseRig, new GameCommand.ToggleColonisationStarter(4));
        assertApplied(collapseRig, new GameCommand.ConfirmColonisation());
        long creditsAfterBuy = active(collapseRig).resources().credits();
        assertThat(creditsAfterBuy).isEqualTo(294_000L);
        int fHours =
                active(collapseRig).economy().body("amnesty.p2").orElseThrow().foundingHoursRemaining();
        for (int h = 0; h < fHours; h++) {
            advanceAndAckAll(collapseRig);
        }
        assertThat(active(collapseRig)
                        .economy()
                        .body("amnesty.p2")
                        .orElseThrow()
                        .founded())
                .isTrue();
        assertThat(active(collapseRig).economy().starterTasks()).hasSize(1);
        assertApplied(collapseRig, new GameCommand.SetColonyTax("amnesty.p2", 7));
        boolean lost = false;
        for (int h = 0; h < 400; h++) {
            advanceHourWaitNoAck(collapseRig);
            PendingNoticeView pn = active(collapseRig).pendingNotice();
            while (!(pn instanceof PendingNoticeView.None)) {
                if (pn instanceof PendingNoticeView.CivilNotice cn
                        && cn.bodyId().equals("amnesty.p2")
                        && ("COLONY_COLLAPSED".equals(cn.kind()) || "COLONY_REVOLTED".equals(cn.kind()))) {
                    lost = true;
                }
                assertApplied(collapseRig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
                pn = active(collapseRig).pendingNotice();
            }
            if (lost) {
                break;
            }
        }
        assertThat(lost).isTrue();
        assertThat(active(collapseRig).economy().starterTasks()).isEmpty();
        assertThat(active(collapseRig)
                        .economy()
                        .body("amnesty.p2")
                        .orElseThrow()
                        .founded())
                .isFalse();
        assertApplied(collapseRig, new GameCommand.OpenColonisation("amnesty.p2"));
        assertApplied(collapseRig, new GameCommand.ConfirmColonisation());
        assertThat(active(collapseRig).economy().starterTasks()).hasSize(1);
        assertThat(active(collapseRig).economy().starterTasks().getFirst().timers())
                .containsOnly(0);

        // Station Expansion off vs on: pending capacity is 0 without improvement vs 10,000 * max(droids, 1) with it,
        // and up to 4 stations without extra info or notices.
        var noExpRig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                400_000L,
                "william-forbs",
                Map.of(new InventionId("control-centre"), ResearchKnowledge.DONE),
                List.of(),
                List.of(),
                new ReunionLcg32(44L));
        assertApplied(noExpRig, new GameCommand.OpenColonisation("amnesty.p2"));
        assertApplied(noExpRig, new GameCommand.ConfirmColonisation());
        assertThat(active(noExpRig).economy().body("amnesty.p2").orElseThrow().storageCapacityPerOre())
                .isZero();

        ImprovementSelections stationExp = ImprovementSelections.allOff().with(Improvement.STATION_EXPANSION, true);
        var expRig = buildRig(
                catalogue,
                stationExp,
                400_000L,
                "william-forbs",
                Map.of(
                        new InventionId("control-centre"), ResearchKnowledge.DONE,
                        new InventionId("miner-station"), ResearchKnowledge.DONE),
                List.of(),
                List.of(),
                new ReunionLcg32(55L));
        assertApplied(expRig, new GameCommand.OpenColonyInfo());

        assertApplied(expRig, new GameCommand.DeployMinerStation("amnesty.p2"));
        BodyEconomyView s1 = active(expRig).economy().body("amnesty.p2").orElseThrow();
        assertThat(s1.deployedDroids()).isEqualTo(1);
        assertThat(s1.storageCapacityPerOre()).isEqualTo(10_000L);
        assertThat(active(expRig).knownBodies().stream()
                        .filter(kb -> kb.bodyId().equals("amnesty.p2"))
                        .findFirst()
                        .orElseThrow()
                        .infoLevel())
                .isEqualTo(45);

        assertApplied(expRig, new GameCommand.DeployMinerStation("amnesty.p2"));
        assertApplied(expRig, new GameCommand.DeployMinerStation("amnesty.p2"));
        assertApplied(expRig, new GameCommand.DeployMinerStation("amnesty.p2"));
        assertRejected(expRig, new GameCommand.DeployMinerStation("amnesty.p2"));
        BodyEconomyView s4 = active(expRig).economy().body("amnesty.p2").orElseThrow();
        assertThat(s4.deployedDroids()).isEqualTo(4);
        assertThat(s4.storageCapacityPerOre()).isEqualTo(40_000L);
        assertThat(active(expRig).knownBodies().stream()
                        .filter(kb -> kb.bodyId().equals("amnesty.p2"))
                        .findFirst()
                        .orElseThrow()
                        .infoLevel())
                .isEqualTo(45);

        // Pending & due-but-deferred pending colony retains 10,000 t per max(droids, 1).
        assertApplied(expRig, new GameCommand.OpenColonisation("amnesty.p3"));
        assertApplied(expRig, new GameCommand.ConfirmColonisation());
        BodyEconomyView p3Pending = active(expRig).economy().body("amnesty.p3").orElseThrow();
        assertThat(p3Pending.storageCapacityPerOre()).isEqualTo(10_000L);

        int rem = p3Pending.foundingHoursRemaining();
        for (int h = 0; h < rem - 1; h++) {
            advanceAndAckAll(expRig);
        }
        expRig.lock.runLocked(() -> expRig.preState.setUnsafeFoundingContextForTesting(true));
        advanceHourWaitNoAck(expRig);
        expRig.lock.runLocked(() -> expRig.preState.setUnsafeFoundingContextForTesting(false));
        BodyEconomyView p3Deferred = active(expRig).economy().body("amnesty.p3").orElseThrow();
        assertThat(p3Deferred.foundingPending()).isTrue();
        assertThat(p3Deferred.foundingHoursRemaining()).isZero();
        assertThat(p3Deferred.storageCapacityPerOre()).isEqualTo(10_000L);
    }

    @Test
    @DisplayName(
            "Full watched surface keeps starters unplaced, facility cap refuses cleanly, and non-midnight +24/+48 founding expiries and pending purge hold")
    void watchedFullSurfaceFacilityCapAndNonMidnightFoundingBounds() {
        var catalogue = buildColonisationCatalogue();

        // 1. Full watched 8x8 surface forces auto-placed Command Centre and slot-6 Housing to register unplaced.
        var fullManager = FacilityManager.empty();
        SurfaceTerrain fullTerrain = SurfaceTerrain.openGrid(8, 8);
        var rng = new ReunionLcg32(201L);
        var cmdId = new FacilityTypeId("command-centre");
        for (int i = 0; i < 4; i++) {
            assertThat(fullManager.placeAutoFacility(
                            AMNESTY_P2,
                            cmdId,
                            catalogue,
                            Optional.of(fullTerrain),
                            FacilityManager.STANDARD_LIMIT,
                            rng))
                    .isPresent();
        }
        fullManager.addStarterTask(
                ColonySetupTask.inactive(AMNESTY_P2, List.of(false, false, false, false, false, true)));
        fullManager.activateStarterTasksForBody(
                AMNESTY_P2, catalogue, Optional.of(fullTerrain), FacilityManager.STANDARD_LIMIT, rng);
        assertThat(fullManager.count()).isEqualTo(5);
        var unplacedCmd = fullManager.entries().get(4).value();
        assertThat(unplacedCmd.type()).isEqualTo(cmdId);
        assertThat(unplacedCmd.site().column()).isEqualTo(SurfaceTerrain.UNPLACED_COORD);
        assertThat(unplacedCmd.site().row()).isEqualTo(SurfaceTerrain.UNPLACED_COORD);

        // 2. FacilityManager at STANDARD_LIMIT (1000) cleanly refuses adding more starter facilities.
        var capManager = FacilityManager.empty();
        var housingId = new FacilityTypeId("housing");
        for (int i = 0; i < FacilityManager.STANDARD_LIMIT; i++) {
            assertThat(capManager.placeAutoFacility(
                            HOME, housingId, catalogue, Optional.empty(), FacilityManager.STANDARD_LIMIT, rng))
                    .isPresent();
        }
        assertThat(capManager.count()).isEqualTo(FacilityManager.STANDARD_LIMIT);
        capManager.addStarterTask(
                ColonySetupTask.inactive(AMNESTY_P3, List.of(false, false, false, false, false, false)));
        capManager.activateStarterTasksForBody(
                AMNESTY_P3, catalogue, Optional.empty(), FacilityManager.STANDARD_LIMIT, rng);
        assertThat(capManager.count()).isEqualTo(FacilityManager.STANDARD_LIMIT);
        assertThat(capManager.entries().stream()
                        .filter(e -> e.value().site().body().equals(AMNESTY_P3)))
                .isEmpty();

        // 3. Non-midnight purchases (04:00) expire at exact +24h (word(2)=0) and +48h (word(2)=1).
        for (int word2Value : new int[] {0, 1}) {
            var word2Rng = new ControlledWord2Random(new ReunionLcg32(210L + word2Value));
            var nonMidnightRig = buildRig(
                    catalogue,
                    ImprovementSelections.allOff(),
                    400_000L,
                    "william-forbs",
                    Map.of(new InventionId("control-centre"), ResearchKnowledge.DONE),
                    List.of(),
                    List.of(),
                    word2Rng);
            for (int h = 0; h < 5; h++) {
                advanceAndAckAll(nonMidnightRig);
            }
            assertThat(active(nonMidnightRig).date().hour()).isEqualTo(4);
            word2Rng.overrideWord2 = word2Value;
            assertApplied(nonMidnightRig, new GameCommand.OpenColonisation("amnesty.p2"));
            assertApplied(nonMidnightRig, new GameCommand.ConfirmColonisation());
            word2Rng.overrideWord2 = null;

            int expectedHours = 24 * (1 + word2Value);
            assertThat(active(nonMidnightRig)
                            .economy()
                            .body("amnesty.p2")
                            .orElseThrow()
                            .foundingHoursRemaining())
                    .isEqualTo(expectedHours);
            for (int h = 0; h < expectedHours - 1; h++) {
                advanceAndAckAll(nonMidnightRig);
                assertThat(active(nonMidnightRig)
                                .economy()
                                .body("amnesty.p2")
                                .orElseThrow()
                                .founded())
                        .isFalse();
            }
            advanceHourWaitNoAck(nonMidnightRig);
            assertThat(active(nonMidnightRig).pendingNotice()).isInstanceOf(PendingNoticeView.ColonyFounded.class);
            assertThat(active(nonMidnightRig).date().hour()).isEqualTo(4);
        }
    }

    @Test
    @DisplayName(
            "Station Expansion contrasts 30% OFF vs every-hour multi-droid extraction, enforces 20,000 t pending capacity, and preserves droids and ore on founding")
    void stationExpansionHourlyMiningAndPendingRetentionThroughFounding() {
        var catalogue = buildColonisationCatalogue();

        // OFF: 1 station cap and 30% probabilistic trial on nextWord(100).
        var offWord100Rng = new ControlledWordRandom(100, 50, new ReunionLcg32(301L));
        var offRig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                400_000L,
                "william-forbs",
                Map.of(
                        new InventionId("control-centre"), ResearchKnowledge.DONE,
                        new InventionId("miner-station"), ResearchKnowledge.DONE),
                List.of(),
                List.of(),
                offWord100Rng);
        assertApplied(offRig, new GameCommand.OpenColonyInfo());
        assertApplied(offRig, new GameCommand.DeployMinerStation("amnesty.p2"));
        assertRejected(offRig, new GameCommand.DeployMinerStation("amnesty.p2"));
        advanceAndAckAll(offRig);
        assertThat(active(offRig)
                        .economy()
                        .body("amnesty.p2")
                        .orElseThrow()
                        .ores()
                        .kremir())
                .isZero();
        offWord100Rng.nextOverride = 10;
        advanceAndAckAll(offRig);
        assertThat(active(offRig)
                        .economy()
                        .body("amnesty.p2")
                        .orElseThrow()
                        .ores()
                        .kremir())
                .isEqualTo(3);

        // ON: 2 stations mine unconditionally every hour (0..20,000 t), persist through pending founding, and keep
        // droids/ore when ColonyFounded completes.
        var onWord2Rng = new ControlledWord2Random(new ReunionLcg32(302L));
        var onRig = buildRig(
                catalogue,
                ImprovementSelections.allOff().with(Improvement.STATION_EXPANSION, true),
                400_000L,
                "william-forbs",
                Map.of(
                        new InventionId("control-centre"), ResearchKnowledge.DONE,
                        new InventionId("miner-station"), ResearchKnowledge.DONE),
                List.of(),
                List.of(),
                onWord2Rng);
        assertApplied(onRig, new GameCommand.OpenColonyInfo());
        assertApplied(onRig, new GameCommand.DeployMinerStation("amnesty.p2"));
        assertApplied(onRig, new GameCommand.DeployMinerStation("amnesty.p2"));
        advanceAndAckAll(onRig);
        BodyEconomyView minedOutpost =
                active(onRig).economy().body("amnesty.p2").orElseThrow();
        assertThat(minedOutpost.ores().energon()).isEqualTo(4);
        assertThat(minedOutpost.ores().kremir()).isEqualTo(6);
        assertThat(minedOutpost.ores().lepitium()).isEqualTo(8);
        assertThat(minedOutpost.ores().raenium()).isEqualTo(10);
        assertThat(minedOutpost.ores().texon()).isEqualTo(12);

        onWord2Rng.overrideWord2 = 0;
        assertApplied(onRig, new GameCommand.OpenColonisation("amnesty.p2"));
        assertApplied(onRig, new GameCommand.ConfirmColonisation());
        onWord2Rng.overrideWord2 = null;

        BodyEconomyView pendingWith2Droids =
                active(onRig).economy().body("amnesty.p2").orElseThrow();
        assertThat(pendingWith2Droids.foundingPending()).isTrue();
        assertThat(pendingWith2Droids.deployedDroids()).isEqualTo(2);
        assertThat(pendingWith2Droids.storageCapacityPerOre()).isEqualTo(20_000L);

        int rem = pendingWith2Droids.foundingHoursRemaining();
        for (int h = 0; h < rem; h++) {
            advanceAndAckAll(onRig);
        }
        BodyEconomyView foundedWithDroids =
                active(onRig).economy().body("amnesty.p2").orElseThrow();
        assertThat(foundedWithDroids.founded()).isTrue();
        assertThat(foundedWithDroids.foundingPending()).isFalse();
        assertThat(foundedWithDroids.deployedDroids()).isEqualTo(2);
        assertThat(foundedWithDroids.ores().kremir()).isEqualTo(6 * (rem + 1));
        assertThat(foundedWithDroids.storageCapacityPerOre())
                .isEqualTo(active(onRig).localForces().stream()
                                .filter(lf -> "amnesty.p2".equals(lf.bodyId()))
                                .findFirst()
                                .orElseThrow()
                                .capacityThousands()
                        * 1_000L);
        assertThat(foundedWithDroids.storageCapacityPerOre()).isEqualTo(20_000L);
    }

    @Test
    @DisplayName(
            "Two pending colonies reaching zero in the same HourSequence hour emit sequential ColonyFounded notices and complete founding in that hour")
    void simultaneousColonyFoundedExpiriesCompleteInSameHour() {
        var catalogue = buildColonisationCatalogue();
        var word2Rng = new ControlledWord2Random(new ReunionLcg32(401L));
        var rig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                400_000L,
                "william-forbs",
                Map.of(new InventionId("control-centre"), ResearchKnowledge.DONE),
                List.of(),
                List.of(),
                word2Rng);

        word2Rng.overrideWord2 = 0;
        assertApplied(rig, new GameCommand.OpenColonisation("amnesty.p2"));
        assertApplied(rig, new GameCommand.ToggleColonisationStarter(6));
        assertApplied(rig, new GameCommand.ConfirmColonisation());
        assertApplied(rig, new GameCommand.OpenColonisation("amnesty.p3"));
        assertApplied(rig, new GameCommand.ToggleColonisationStarter(4));
        assertApplied(rig, new GameCommand.ConfirmColonisation());
        word2Rng.overrideWord2 = null;

        assertThat(active(rig).economy().body("amnesty.p2").orElseThrow().foundingHoursRemaining())
                .isEqualTo(24);
        assertThat(active(rig).economy().body("amnesty.p3").orElseThrow().foundingHoursRemaining())
                .isEqualTo(24);
        for (int h = 0; h < 23; h++) {
            advanceAndAckAll(rig);
        }

        int hoursBefore = active(rig).elapsedHours();
        advanceHourWaitNoAck(rig);
        assertThat(active(rig).elapsedHours()).isEqualTo(hoursBefore + 1);
        PendingNoticeView firstNotice = active(rig).pendingNotice();
        assertThat(firstNotice).isInstanceOf(PendingNoticeView.ColonyFounded.class);
        assertThat(((PendingNoticeView.ColonyFounded) firstNotice).bodyId()).isEqualTo("amnesty.p2");

        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(firstNotice)));
        assertThat(active(rig).elapsedHours()).isEqualTo(hoursBefore + 1);
        PendingNoticeView secondNotice = active(rig).pendingNotice();
        assertThat(secondNotice).isInstanceOf(PendingNoticeView.ColonyFounded.class);
        assertThat(((PendingNoticeView.ColonyFounded) secondNotice).bodyId()).isEqualTo("amnesty.p3");

        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(secondNotice)));
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(active(rig).economy().body("amnesty.p2").orElseThrow().founded())
                .isTrue();
        assertThat(active(rig).economy().body("amnesty.p3").orElseThrow().founded())
                .isTrue();
        assertThat(active(rig).economy().starterTasks()).hasSize(2);
        assertThat(active(rig).economy().facilities())
                .extracting(FacilityView::bodyId)
                .contains("amnesty.p2", "amnesty.p3");
    }

    private static ColonisationSlotView slot(ColonisationEditorView editor, int idx) {
        return editor.slots().stream()
                .filter(s -> s.slotIndex() == idx)
                .findFirst()
                .orElseThrow();
    }

    private static DefinitionCatalogue buildColonisationCatalogue() {
        return CoreTestCatalogues.paidColony();
    }

    private static TestRig buildRig(
            DefinitionCatalogue catalogue,
            ImprovementSelections improvements,
            long credits,
            String builderId,
            Map<InventionId, ResearchKnowledge> overrides,
            List<ColonySetupTask> starterTasks,
            List<OpeningRecords.Deployment> deployments,
            SemanticRandom random) {
        var systems = Map.of(
                AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED, MIRACH, SystemKnowledge.EXPLORED);
        var planets = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        for (var sys : catalogue.systems()) {
            for (var p : sys.planets()) {
                planets.put(p, PlanetKnowledge.EXPLORED);
            }
        }
        var bodies = List.of(
                new BodyKnowledge(AMNESTY_P1, true, 35, true),
                new BodyKnowledge(AMNESTY_P2, true, 35, true),
                new BodyKnowledge(AMNESTY_P3, true, 35, true),
                new BodyKnowledge(AMNESTY_P4, true, 35, false),
                new BodyKnowledge(HOME, true, 100, true),
                new BodyKnowledge(BodyRef.planet(AMNESTY, 6), false, 0, false),
                new BodyKnowledge(AMNESTY_P7, true, 35, false),
                new BodyKnowledge(PHOENIX_P1, true, 35, false),
                new BodyKnowledge(MIRACH_P1, true, 35, false));
        var universe = new UniverseKnowledge(Map.of(), systems, planets, bodies);

        var order = catalogue.inventions().stream().map(InventionDefinition::id).toList();
        var knowledge = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var ideaHours = new LinkedHashMap<InventionId, Integer>();
        for (InventionId id : order) {
            knowledge.put(id, overrides.getOrDefault(id, ResearchKnowledge.UNKNOWN));
            ideaHours.put(id, -1);
        }
        var tech = TechnologyIdeas.restore(order, knowledge, ideaHours);

        var homeLocal = LocalForce.builder(HOME, UnitCounts.zero(), 100)
                .name("New Earth forces")
                .weapons(org.openreunion.forces.Forces.UnitWeapons.zero())
                .build();
        var baseForces = new StartingForces(
                        List.of(homeLocal), List.of(), List.of(), true, List.of(true, true, true, true))
                .instantiate(List.of(JAANOSIAN));
        var createdTrade = baseForces.createPlayerFleet("Trade 1", FleetKind.TRADE, AMNESTY_P2);
        Forces forces = createdTrade
                .forces()
                .updatePlayerFleet(
                        createdTrade.created().id(),
                        _ -> new PlayerFleet(
                                "Trade 1",
                                FleetKind.TRADE,
                                FleetStatus.ORBITING,
                                AMNESTY_P2,
                                0,
                                0,
                                0,
                                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 6)),
                                FleetCargo.empty()));

        var politics = new Politics(
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(AMNESTY_P7, new Politics.Foreign(JAANOSIAN), false)),
                List.of(new Politics.Faction(
                        JAANOSIAN,
                        Optional.of(AMNESTY_P7),
                        true,
                        FactionRelation.HOSTILE,
                        20,
                        Set.of(),
                        100_000,
                        IntelligenceReportLevel.NONE)));

        var homeCol = new OpeningRecords.Colony(
                HOME.toBodyId().value(), true, 10_000, 20, 3, "403e000000000000", ColonyHazardState.NONE, 0);
        var exp = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole r : StaffRole.values()) {
            exp.put(r, r == StaffRole.BUILDER && builderId != null ? 25 : 0);
        }
        var appointments = new EnumMap<StaffRole, String>(StaffRole.class);
        if (builderId != null) {
            appointments.put(StaffRole.BUILDER, builderId);
        }
        var pers = new PersonnelSnapshot(appointments, exp, DisciplineLevels.ZERO, List.of(), Optional.empty(), 0);
        var records = new OpeningRecords(
                List.of(homeCol), deployments, Map.of(), List.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
        var economy = new RetainedEconomyState(
                0,
                Map.of(),
                List.of(),
                List.of(),
                pers,
                SpaceLocalSnapshot.empty(),
                Optional.empty(),
                HOME,
                "",
                false,
                0,
                List.of(),
                List.of(),
                FleetListMode.MOBILE,
                "",
                "",
                StoryClockState.empty(),
                new SettledInteraction.None(),
                "amnesty",
                starterTasks);

        var init = new InitialisedCampaign(
                UUID.randomUUID(),
                HeroId.HERO_ONE,
                improvements,
                random,
                6_000,
                new GameDate(2927, 1, 1, 23),
                0,
                credits,
                OreAmounts.ZERO,
                100,
                1,
                universe,
                OrderedEntityRegistry.create(EntityKind.FACILITY),
                tech,
                new StrategicState(politics, forces, records, economy));

        var lock = new SessionLock();
        var preState = SessionWorkflowState.initialise(
                lock,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults(),
                true,
                CoreTestCatalogues.standardSeed(catalogue));
        var campaign = new CampaignState(lock, init, catalogue);
        var saves = new SnapshotSaveStorage();
        var rig = new TestRig(lock, catalogue, preState, campaign, saves, random);
        lock.runLocked(() -> {
            preState.installCampaign(campaign);
            preState.activeScreen(NavigationScreen.COMMAND_ROOM);
            campaign.initialiseRollingCandidate(0L, catalogue, NavigationScreen.COMMAND_ROOM);
        });
        return rig;
    }

    private static void advanceHourWaitNoAck(TestRig rig) {
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
    }

    private static void advanceAndAckAll(TestRig rig) {
        advanceHourWaitNoAck(rig);
        PendingNoticeView pn = active(rig).pendingNotice();
        while (!(pn instanceof PendingNoticeView.None)) {
            assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
            pn = active(rig).pendingNotice();
        }
    }

    private static CommandDispatchResult submit(TestRig rig, GameCommand cmd) {
        return rig.lock.supplyLocked(() -> {
            long rev = rig.revision++;
            return SessionCommandHandler.handle(
                    rig.preState, rig.catalogue, () -> rig.random, () -> 123L, rev, false, rig.saves, cmd);
        });
    }

    private static void assertApplied(TestRig rig, GameCommand cmd) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Applied.class);
    }

    private static void assertRejected(TestRig rig, GameCommand cmd) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Rejected.class);
    }

    private static void assertRejectedDetail(TestRig rig, GameCommand cmd, String expectedDetail) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Rejected.class);
        assertThat(((CommandDispatchResult.Rejected) res).detail()).isEqualTo(expectedDetail);
    }

    private static CampaignView.Active active(TestRig rig) {
        return rig.lock.supplyLocked(() -> (CampaignView.Active) rig.preState.publicCampaignView());
    }

    private static NavigationScreen screenOf(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.preState.activeScreen());
    }

    private static long drawCount(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.campaign.drawCount());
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

    private static final class TestRig {
        final SessionLock lock;
        final DefinitionCatalogue catalogue;
        final SessionWorkflowState preState;
        final CampaignState campaign;
        final SnapshotSaveStorage saves;
        final SemanticRandom random;
        long revision = 1L;

        TestRig(
                SessionLock lock,
                DefinitionCatalogue catalogue,
                SessionWorkflowState preState,
                CampaignState campaign,
                SnapshotSaveStorage saves,
                SemanticRandom random) {
            this.lock = lock;
            this.catalogue = catalogue;
            this.preState = preState;
            this.campaign = campaign;
            this.saves = saves;
            this.random = random;
        }
    }

    private static final class ControlledWord2Random extends ControlledWordRandom {
        Integer overrideWord2;

        ControlledWord2Random(SemanticRandom delegate) {
            super(2, 0, delegate);
        }

        @Override
        public int nextWord(int bound) {
            if (bound == 2 && overrideWord2 != null) {
                return overrideWord2;
            }
            return delegate.nextWord(bound);
        }
    }

    private static class ControlledWordRandom implements SemanticRandom {
        final int targetBound;
        int nextOverride;
        final SemanticRandom delegate;

        ControlledWordRandom(int targetBound, int nextOverride, SemanticRandom delegate) {
            this.targetBound = targetBound;
            this.nextOverride = nextOverride;
            this.delegate = delegate;
        }

        @Override
        public long stateUnsigned() {
            return delegate.stateUnsigned();
        }

        @Override
        public long drawCount() {
            return delegate.drawCount();
        }

        @Override
        public long nextUnsigned32() {
            return delegate.nextUnsigned32();
        }

        @Override
        public int nextWord(int bound) {
            if (bound == targetBound) {
                return nextOverride;
            }
            return delegate.nextWord(bound);
        }
    }
}
