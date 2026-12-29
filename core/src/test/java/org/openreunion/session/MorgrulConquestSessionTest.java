package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.GroundCombatView;
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.CampaignSnapshotInspector;
import org.openreunion.testing.CoreForceBuilders;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class MorgrulConquestSessionTest {
    private static final String HOME = "amnesty.p5";
    private static final String AMNESTY_2 = "amnesty.p2";
    private static final String MIRACH_2 = "mirach.p2";
    private static final String MIRACH_3 = "mirach.p3";
    private static final String MIRACH_3_M1 = "mirach.p3.m1";
    private static final String PHOENIX_1 = "phoenix.p1";
    private static final String MORGRUL = "morgrul";
    private static final String KALL = "kall";

    @Test
    @DisplayName(
            "Offensive Mirach 3 ground loss preserves orbiting hulls, books reduced Morgrul defenders, excludes remote allied Kall at phoenix.p3, rejects duplicate and stale battle-1 END, verifies Battle 2 defeat, returns to focused STAR_MAP, and reloads cleanly without rescaling")
    void offensiveGroundLossPreservesHullsReducesDefendersRejectsDuplicateAndStaleEndAndReloadsCleanly() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                401L,
                storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);
        NewGameSeed syntheticSeed = CoreTestCatalogues.seedFromSnapshot(catalogue, base);

        PlayerFleet probeFleet = armyFleet(ArmyFleetSpec.builder("Strike", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(4, 8)
                .destroyers(2, 8)
                .troopers(2)
                .tanks(0)
                .build());
        PlayerFleet followUpProbe = armyFleet(ArmyFleetSpec.builder("FollowUp", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(2, 4)
                .destroyers(0, 0)
                .troopers(2)
                .tanks(0)
                .build());
        CampaignSnapshot assaultSnap = buildConquestSnapshot(ConquestSnapshotSpec.builder(base, catalogue)
                .mirach3Garrison(GarrisonSpec.builder()
                        .space(0, 0, 0, 0)
                        .ground(61, 40, 0, 0)
                        .build())
                .kallAtMirach3(false)
                .relations(2, 6)
                .playerFleets(List.of(probeFleet, followUpProbe))
                .build());
        loadSlot1(session, storage, assaultSnap);

        // Battle 1: initiate assault on mirach.p3 -> remote allied Kall Force 1 at phoenix.p3 contributes 0 ground
        // units.
        submit(session, new GameCommand.OpenStarMap());
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView sp1 =
                active(session).economy().spaceCombat().result();
        assertThat(sp1.playerWon()).isTrue();
        assertThat(submit(session, new GameCommand.EndSpaceBattle(sp1.battleId(), sp1.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);

        // Allied Kall Force 1 is remote at phoenix.p3 (.kallAtMirach3(false)), so attacker ground total has only the
        // player's 4 troopers.
        GroundCombatView.PendingGroundAssignmentView assign =
                active(session).economy().groundCombat().pendingAssignment();
        assertThat(attackerTotals(assign)).containsExactly(4, 0, 0, 0);

        submit(session, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(session);
        GroundCombatView.GroundCombatResultView gr1 =
                active(session).economy().groundCombat().result();
        assertThat(gr1.playerWon()).isFalse();
        assertThat(gr1.retreated()).isFalse();
        long battle1Id = gr1.battleId();
        long result1Id = gr1.resultId();

        // Orbiting warship hulls survive ground defeat while committed ground units are booked as lost; hostile
        // ground casualties reduce retained garrison.
        PlayerFleetView survivingStrike = findFleet(active(session), "1");
        assertThat(findSlot(survivingStrike, 0, 0).count()).isEqualTo(4);
        assertThat(findSlot(survivingStrike, 0, 2).count()).isEqualTo(2);
        assertThat(findSlot(survivingStrike, 1, 0).count()).isZero();
        var postLossDiag = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(foreignOwnerId(postLossDiag.politics(), MIRACH_3)).contains(MORGRUL);
        assertThat(isBodyPrincipal(postLossDiag.politics(), MIRACH_3)).isTrue();
        List<Integer> expectedMirach3Ground = garrisonGroundCounts(postLossDiag, MIRACH_3);
        assertThat(expectedMirach3Ground.get(0))
                .isEqualTo(61 - gr1.hostileLosses().get(0));
        assertThat(expectedMirach3Ground.get(1))
                .isEqualTo(40 - gr1.hostileLosses().get(1));

        // Ending Battle 1 returns to STAR_MAP focused on mirach / mirach.p3; duplicate END is rejected!
        CommandOutcome end1 = submit(session, new GameCommand.EndGroundBattle(battle1Id, result1Id));
        assertThat(end1.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(end1.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(session).economy().starMap().selectedSystemId()).isEqualTo("mirach");
        assertThat(active(session).economy().selectedBodyId()).isEqualTo(MIRACH_3);
        assertThat(submit(session, new GameCommand.EndGroundBattle(battle1Id, result1Id))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        // Save settled post-loss checkpoint in Slot 2 BEFORE running Battle 2 on uninterrupted session.
        assertThat(submit(session, new GameCommand.RequestSave(2, "post-ground-loss"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(storage.snapshotOf(new SaveSlot.ManualSlot(2)).orElseThrow().activeScreen())
                .isEqualTo("STAR_MAP");

        // Reload Slot 2 on both matched seed and fresh RNG entropy -> 0 draws on load, STAR_MAP focus & reduced
        // garrison
        // intact.
        long matchedSeed = session.campaignDiagnostics().orElseThrow().randomState();
        var entropyIdx = new AtomicInteger();
        long[] seeds = {matchedSeed, 77_777L};
        PlaySession matchedSession = PlaySession.forRandomTesting(
                catalogue, syntheticSeed, 402L, storage, () -> seeds[entropyIdx.getAndIncrement()]);
        submit(matchedSession, new GameCommand.OpenEntryDisk());
        assertThat(submit(matchedSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(matchedSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(matchedSession).economy().starMap().selectedSystemId())
                .isEqualTo("mirach");
        assertThat(active(matchedSession).economy().selectedBodyId()).isEqualTo(MIRACH_3);
        assertThat(matchedSession.campaignDiagnostics().orElseThrow().gameplayDraws())
                .isZero();
        assertThat(garrisonGroundCounts(
                        matchedSession.campaignDiagnostics().orElseThrow().strategic(), MIRACH_3))
                .isEqualTo(expectedMirach3Ground);

        PlaySession freshSession = PlaySession.forRandomTesting(
                catalogue, syntheticSeed, 403L, storage, () -> seeds[entropyIdx.getAndIncrement()]);
        submit(freshSession, new GameCommand.OpenEntryDisk());
        assertThat(submit(freshSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(freshSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(freshSession.campaignDiagnostics().orElseThrow().gameplayDraws())
                .isZero();
        assertThat(garrisonGroundCounts(
                        freshSession.campaignDiagnostics().orElseThrow().strategic(), MIRACH_3))
                .isEqualTo(expectedMirach3Ground);

        // Uninterrupted Battle 2 with FollowUp fleet -> stale Battle 1 END IDs must be rejected on Battle 2 result
        // screen!
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("2", MIRACH_3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView sp2 =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(sp2.battleId(), sp2.resultId()));
        submit(session, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(session);
        GroundCombatView.GroundCombatResultView gr2 =
                active(session).economy().groundCombat().result();
        assertThat(gr2.battleId()).isNotEqualTo(battle1Id);
        assertThat(gr2.playerWon()).isFalse();
        assertThat(gr2.retreated()).isFalse();
        PlayerFleetView survivingFollowUp = findFleet(active(session), "2");
        assertThat(findSlot(survivingFollowUp, 0, 0).count()).isEqualTo(2);
        assertThat(findSlot(survivingFollowUp, 1, 0).count()).isZero();
        CommandOutcome staleEnd = submit(session, new GameCommand.EndGroundBattle(battle1Id, result1Id));
        assertThat(staleEnd.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);

        assertThat(submit(session, new GameCommand.EndGroundBattle(gr2.battleId(), gr2.resultId()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);

        // Forward matched-seed 10h check from post-loss reload matches fresh reload deterministically when idle.
        advanceHours(matchedSession, 5);
        advanceHours(freshSession, 5);
        assertThat(active(matchedSession).economy().fleets())
                .isEqualTo(active(freshSession).economy().fleets());
    }

    @Test
    @DisplayName(
            "Paid ground replacement manufacturing enforces 1-short credit and 6-ore gates on Troopers, Tanks, and Weapons, fits onto surviving Army hulls after completion, and excludes remote Kall at phoenix.p3 on retry")
    void paidGroundReplacementManufacturingAndFittingWithKallZeroSupportOnRetry() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                404L,
                storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        PlayerFleet emptyStrike = armyFleet(ArmyFleetSpec.builder("Strike", HOME)
                .status(FleetStatus.DOCKED)
                .hunters(4, 8)
                .destroyers(4, 16)
                .troopers(0)
                .tanks(0)
                .build());

        // 1a. 1-credit short control on Trooper (4499 vs 4500).
        CampaignSnapshot shortTrooperCredits = buildConquestSnapshot(ConquestSnapshotSpec.builder(base, catalogue)
                .credits(4_499L)
                .homeOres(1_000, 970, 60, 335, 130, 236)
                .playerFleets(List.of(emptyStrike))
                .build());
        loadSlot1(session, storage, shortTrooperCredits);
        submit(session, new GameCommand.OpenInfoBuy());
        submit(session, new GameCommand.OpenManufacturingEditor("trooper"));
        submit(session, new GameCommand.AdjustManufacturingQuantity(1));
        var creditShortEditor = (ManufacturingView.ActiveManufacturingEditorView.Open)
                active(session).economy().manufacturing().editor();
        assertThat(creditShortEditor.maxQuantity()).isZero();
        assertThat(creditShortEditor.stagedQuantity()).isZero();
        assertThat(creditShortEditor.creditsExceededOnLastAdjust()).isTrue();
        submit(session, new GameCommand.CancelManufacturingOrder());
        assertThat(active(session).resources().credits()).isEqualTo(4_499L);

        // 1b. 1-ore short controls: Texon 235 vs 236 on Trooper, Raenium 779 vs 780 on Battle Tank, Kremir 34 vs 35 on
        // Twin Laser Gun.
        CampaignSnapshot shortTrooperOre = buildConquestSnapshot(ConquestSnapshotSpec.builder(base, catalogue)
                .credits(20_000L)
                .homeOres(1_000, 970, 60, 335, 130, 235)
                .playerFleets(List.of(emptyStrike))
                .build());
        loadSlot1(session, storage, shortTrooperOre);
        submit(session, new GameCommand.OpenInfoBuy());
        submit(session, new GameCommand.OpenManufacturingEditor("trooper"));
        submit(session, new GameCommand.AdjustManufacturingQuantity(1));
        assertThat(((ManufacturingView.ActiveManufacturingEditorView.Open)
                                active(session).economy().manufacturing().editor())
                        .maxQuantity())
                .isZero();
        submit(session, new GameCommand.CancelManufacturingOrder());
        assertThat(active(session).resources().texon()).isEqualTo(235);

        CampaignSnapshot shortTankOre = buildConquestSnapshot(ConquestSnapshotSpec.builder(base, catalogue)
                .credits(20_000L)
                .homeOres(1_300, 1_215, 66, 95, 779, 150)
                .playerFleets(List.of(emptyStrike))
                .build());
        loadSlot1(session, storage, shortTankOre);
        submit(session, new GameCommand.OpenInfoBuy());
        submit(session, new GameCommand.OpenManufacturingEditor("battle-tank"));
        submit(session, new GameCommand.AdjustManufacturingQuantity(1));
        assertThat(((ManufacturingView.ActiveManufacturingEditorView.Open)
                                active(session).economy().manufacturing().editor())
                        .maxQuantity())
                .isZero();
        submit(session, new GameCommand.CancelManufacturingOrder());

        CampaignSnapshot shortTwinOre = buildConquestSnapshot(ConquestSnapshotSpec.builder(base, catalogue)
                .credits(20_000L)
                .homeOres(85, 75, 34, 25, 118, 0)
                .playerFleets(List.of(emptyStrike))
                .build());
        loadSlot1(session, storage, shortTwinOre);
        submit(session, new GameCommand.OpenInfoBuy());
        submit(session, new GameCommand.OpenManufacturingEditor("twin-laser-gun"));
        submit(session, new GameCommand.AdjustManufacturingQuantity(1));
        assertThat(((ManufacturingView.ActiveManufacturingEditorView.Open)
                                active(session).economy().manufacturing().editor())
                        .maxQuantity())
                .isZero();
        submit(session, new GameCommand.CancelManufacturingOrder());

        // 2. Ample paid ground refit -> exact debits for 8 Troopers, 4 Battle Tanks, 20 Laser Cannons, 4 Twin Laser
        // Guns.
        CampaignSnapshot refitReady = buildConquestSnapshot(ConquestSnapshotSpec.builder(base, catalogue)
                .credits(500_000L)
                .homeOres(200_000, 200_000, 200_000, 200_000, 200_000, 200_000)
                .kallAtMirach3(false)
                .relations(2, 6)
                .playerFleets(List.of(emptyStrike))
                .build());
        loadSlot1(session, storage, refitReady);
        submit(session, new GameCommand.OpenInfoBuy());
        long startCredits = active(session).resources().credits();
        submitOrder(session, "trooper", 8);
        submitOrder(session, "battle-tank", 4);
        submitOrder(session, "laser-cannon", 20);
        submitOrder(session, "twin-laser-gun", 4);

        long expectedCredits = (8L * 4_500L) + (4L * 6_000L) + (20L * 1_550L) + (4L * 2_650L);
        CampaignResources afterOrders = active(session).resources();
        assertThat(afterOrders.credits()).isEqualTo(startCredits - expectedCredits);
        assertThat(afterOrders.detoxin()).isEqualTo(200_000 - (8 * 1_000 + 4 * 1_300 + 20 * 50 + 4 * 85));
        assertThat(afterOrders.energon()).isEqualTo(200_000 - (8 * 970 + 4 * 1_215 + 20 * 35 + 4 * 75));
        assertThat(afterOrders.kremir()).isEqualTo(200_000 - (8 * 60 + 4 * 66 + 20 * 16 + 4 * 35));
        assertThat(afterOrders.lepitium()).isEqualTo(200_000 - (8 * 335 + 4 * 95 + 20 * 15 + 4 * 25));
        assertThat(afterOrders.raenium()).isEqualTo(200_000 - (8 * 130 + 4 * 780 + 20 * 78 + 4 * 118));
        assertThat(afterOrders.texon()).isEqualTo(200_000 - (8 * 236 + 4 * 150));

        // Unfinished ground units cannot be fitted early.
        submit(session, new GameCommand.OpenShipInfo());
        submit(session, new GameCommand.OpenGroupComposition(false));
        assertThat(submit(session, new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.GROUND_UNITS, 0, 1))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        // Advance manufacturing queue until all ordered ground units & weapons finish at production rate 10.
        advanceHoursUntil(
                session,
                750,
                () -> active(session).economy().homeItemStock().getOrDefault("trooper", 0) >= 8
                        && active(session).economy().homeItemStock().getOrDefault("battle-tank", 0) >= 4
                        && active(session).economy().homeItemStock().getOrDefault("laser-cannon", 0) >= 20
                        && active(session).economy().homeItemStock().getOrDefault("twin-laser-gun", 0) >= 4);

        // Fit 8 Troopers + 8 Laser Cannons, 4 Battle Tanks + 12 Laser Cannons + 4 Twin Laser Guns onto Strike.
        submit(session, new GameCommand.OpenShipInfo());
        submit(session, new GameCommand.OpenGroupComposition(false));
        assertThat(submit(session, new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.GROUND_UNITS, 0, 8))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                session,
                                new GameCommand.AdjustGroupAttachment(
                                        "1", FleetEquipmentCategory.GROUND_UNITS, 0, 0, 8))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.GROUND_UNITS, 1, 4))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                session,
                                new GameCommand.AdjustGroupAttachment(
                                        "1", FleetEquipmentCategory.GROUND_UNITS, 1, 0, 12))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                session,
                                new GameCommand.AdjustGroupAttachment(
                                        "1", FleetEquipmentCategory.GROUND_UNITS, 1, 1, 4))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        PlayerFleetView refitted = findFleet(active(session), "1");
        assertThat(findSlot(refitted, 1, 0).count()).isEqualTo(8);
        assertThat(findSlot(refitted, 1, 0).attachments().get(0)).isEqualTo(8);
        assertThat(findSlot(refitted, 1, 1).count()).isEqualTo(4);
        assertThat(findSlot(refitted, 1, 1).attachments().get(0)).isEqualTo(12);
        assertThat(findSlot(refitted, 1, 1).attachments().get(1)).isEqualTo(4);

        // Launch, move to mirach.p3, arrive, and retry assault -> remote Kall at phoenix.p3 contributes zero ground
        // units.
        submit(session, new GameCommand.OpenFleetControl());
        assertThat(submit(session, new GameCommand.ToggleFleetLaunchOrDock("1")).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenDestinationPicker()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OrderFleetMove("1", MIRACH_3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        advanceHoursUntil(
                session,
                120,
                () -> findFleet(active(session), "1").status() == FleetStatus.ORBITING
                        && MIRACH_3.equals(findFleet(active(session), "1").targetBodyId()));

        submit(session, new GameCommand.OpenStarMap());
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView sp =
                active(session).economy().spaceCombat().result();
        assertThat(submit(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
        assertThat(attackerTotals(active(session).economy().groundCombat().pendingAssignment()))
                .containsExactly(8, 4, 0, 0);
    }

    @Test
    @DisplayName(
            "Secondary Morgrul conquest omits elimination and stage 5, while principal Mirach 3 conquest defers state until line 35 ACK, consumes 3 RNG draws with Pirate Ship retained FOR_ANALYSIS and zero Ion grant, reveals systems 4-6, preserves recon/sats across cleared Morgrul worlds, flushes deferred save on Scene 3 dismiss, and reloads Stage 5 cleanly")
    void secondaryVsPrincipalMorgrulConquestDeferredSaveDrawBudgetAndStage5Reload() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                405L,
                storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);
        NewGameSeed syntheticSeed = CoreTestCatalogues.seedFromSnapshot(catalogue, base);

        PlayerFleet conquestArmy = armyFleet(ArmyFleetSpec.builder("Liberator", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(6, 12)
                .destroyers(4, 16)
                .troopers(120)
                .tanks(40)
                .build());
        PlayerFleet moonArmy = armyFleet(ArmyFleetSpec.builder("MoonRaider", MIRACH_3_M1)
                .status(FleetStatus.ORBITING)
                .hunters(6, 12)
                .destroyers(2, 8)
                .troopers(60)
                .tanks(10)
                .build());

        CampaignSnapshot stage4Snap = buildConquestSnapshot(ConquestSnapshotSpec.builder(base, catalogue)
                .pirateShipKnowledge("FOR_ANALYSIS")
                .mirach3Recon(60, 2, 1)
                .moon1Recon(45, 1)
                .phoenix1Recon(45, 1)
                .mirach3Garrison(GarrisonSpec.builder()
                        .space(0, 0, 0, 0)
                        .ground(1, 0, 0, 0)
                        .build())
                .moon1Garrison(GarrisonSpec.builder()
                        .space(0, 0, 0, 0)
                        .ground(1, 0, 0, 0)
                        .build())
                .kallAtMirach3(false)
                .relations(2, 2)
                .playerFleets(List.of(conquestArmy, moonArmy))
                .build());
        loadSlot1(session, storage, stage4Snap);

        // 1. Secondary Morgrul body (mirach.p3.m1, principal=false) -> claimed cleanly, Morgrul survives, stage stays
        // 4!
        submit(session, new GameCommand.OpenStarMap());
        submit(session, new GameCommand.InitiateGroundAssault("2", MIRACH_3_M1));
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView moonSp =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(moonSp.battleId(), moonSp.resultId()));
        submit(session, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(session);
        GroundCombatView.GroundCombatResultView moonGr =
                active(session).economy().groundCombat().result();
        assertThat(moonGr.playerWon()).isTrue();
        CommandOutcome moonEnd = submit(session, new GameCommand.EndGroundBattle(moonGr.battleId(), moonGr.resultId()));
        assertThat(moonEnd.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(moonEnd).pendingNotice()).isEqualTo(new PendingNoticeView.None());
        var afterMoon = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(isOwnedByPlayer(afterMoon, MIRACH_3_M1)).isTrue();
        assertThat(isBodyPrincipal(afterMoon.politics(), MIRACH_3_M1)).isFalse();
        assertThat(isFactionAlive(afterMoon.politics(), MORGRUL)).isTrue();
        assertThat(active(session).storyGrade()).isEqualTo(4);
        assertThat(active(session).economy().starMap().systemKnowledge().get("antares"))
                .isEqualTo(SystemKnowledge.HIDDEN);

        // 2. Principal conquest of mirach.p3 with deferred Slot 3 save.
        submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView spWin =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(spWin.battleId(), spWin.resultId()));
        assertThat(submit(session, new GameCommand.RequestSave(3, "stage5-deferred"))
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        submit(session, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(session);
        GroundCombatView.GroundCombatResultView grWin =
                active(session).economy().groundCombat().result();
        assertThat(grWin.playerWon()).isTrue();

        // Pre-FACTION_ELIMINATED ACK -> Morgrul still owns principal mirach.p3, alive, stage=4, systems 4-6 hidden.
        CommandOutcome endPrincipal =
                submit(session, new GameCommand.EndGroundBattle(grWin.battleId(), grWin.resultId()));
        assertThat(endPrincipal.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(endPrincipal.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(active(endPrincipal).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.CampaignAlert.class,
                        alert -> assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED"));
        var preElimDiag = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(foreignOwnerId(preElimDiag.politics(), MIRACH_3)).contains(MORGRUL);
        assertThat(isBodyPrincipal(preElimDiag.politics(), MIRACH_3)).isTrue();
        assertThat(isFactionAlive(preElimDiag.politics(), MORGRUL)).isTrue();
        assertThat(active(session).storyGrade()).isEqualTo(4);
        assertThat(active(session).economy().starMap().systemKnowledge().get("antares"))
                .isEqualTo(SystemKnowledge.HIDDEN);

        // ACK FACTION_ELIMINATED -> StoryMessageLine(35, "morgrul"), still Morgrul-owned / alive / stage 4 / hidden
        // systems!
        CommandOutcome ackElim = submit(
                session,
                new GameCommand.AcknowledgeNotice(
                        noticeIdOf(active(endPrincipal).pendingNotice())));
        assertThat(ackElim.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(active(ackElim).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                    assertThat(line.lineNumber()).isEqualTo(35);
                    assertThat(line.subjectId()).isEqualTo(MORGRUL);
                });
        assertThat(foreignOwnerId(
                        session.campaignDiagnostics().orElseThrow().strategic().politics(), MIRACH_3))
                .contains(MORGRUL);
        assertThat(active(session).storyGrade()).isEqualTo(4);

        // ACK line 35 -> consumes 3 draws (foundColony + 2 Command Centre placement), 0 draws for already FOR_ANALYSIS
        // pirate-ship!
        long drawsBeforeLine35Ack = session.campaignDiagnostics().orElseThrow().gameplayDraws();
        CommandOutcome ack35 = submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(ackElim).pendingNotice())));
        long drawsAfterLine35Ack = session.campaignDiagnostics().orElseThrow().gameplayDraws();
        assertThat(drawsAfterLine35Ack - drawsBeforeLine35Ack).isEqualTo(3L);
        assertThat(ack35.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(session).economy().diplomacy().activeAlienScene()).isEqualTo(3);
        assertThat(ack35.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(3))).isFalse();

        // DismissAlienScene settles Stage 5 in COMMAND_ROOM and flushes deferred Slot 3.
        CommandOutcome dismissed = submit(session, new GameCommand.DismissAlienScene());
        assertThat(dismissed.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(dismissed.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(3))).isTrue();

        CampaignSnapshot savedStage5 =
                storage.snapshotOf(new SaveSlot.ManualSlot(3)).orElseThrow();
        StrategicState postStrategic = savedStage5.strategic();
        assertThat(postStrategic.economy().storyClocks().morgrulBeaten()).isTrue();
        assertThat(postStrategic.economy().storyClocks().driftingShipArmed()).isFalse();
        assertThat(postStrategic.economy().storyClocks().driftingShipDone()).isTrue();
        assertThat(isFactionAlive(postStrategic.politics(), MORGRUL)).isFalse();
        assertThat(relationOf(postStrategic.politics(), MORGRUL)).isEqualTo(FactionRelation.ELIMINATED);
        assertThat(relationOf(postStrategic.politics(), KALL)).isEqualTo(FactionRelation.ALLIED);
        assertThat(activeForeignForceCount(postStrategic, MORGRUL)).isZero();
        assertThat(isOwnedByPlayer(postStrategic, PHOENIX_1)).isFalse();
        assertThat(foreignOwnerId(postStrategic.politics(), PHOENIX_1)).isEmpty();
        assertThat(bodySatellites(savedStage5, PHOENIX_1)).isEqualTo(SatelliteState.REGULAR);
        assertThat(active(session).knownBodies().stream()
                        .filter(b -> PHOENIX_1.equals(b.bodyId()))
                        .findFirst()
                        .orElseThrow()
                        .infoLevel())
                .isEqualTo(45);

        assertThat(isOwnedByPlayer(postStrategic, MIRACH_3)).isTrue();
        assertThat(isBodyPrincipal(postStrategic.politics(), MIRACH_3)).isFalse();
        assertThat(hasFacility(savedStage5, MIRACH_3, "command-centre")).isTrue();
        assertThat(localForceCapacityThousands(postStrategic, MIRACH_3)).isZero();
        assertThat(resolveBodyCapacityTonnes(savedStage5, MIRACH_3, false)).isZero();
        assertThat(bodySatellites(savedStage5, MIRACH_3)).isEqualTo(SatelliteState.SPY);
        assertThat(bodySpyShips(savedStage5, MIRACH_3)).isZero();
        assertThat(active(session).knownBodies().stream()
                        .filter(b -> MIRACH_3.equals(b.bodyId()))
                        .findFirst()
                        .orElseThrow()
                        .infoLevel())
                .isEqualTo(60);

        assertThat(localAvailability(postStrategic, LocalActor.PIRATE)).isEqualTo(2);
        assertThat(savedStage5.storyGrade()).isEqualTo(5);
        assertThat(active(session).economy().starMap().systemKnowledge().get("antares"))
                .isEqualTo(SystemKnowledge.DISCOVERED);
        assertThat(active(session).economy().starMap().systemKnowledge().get("orionis"))
                .isEqualTo(SystemKnowledge.DISCOVERED);
        assertThat(active(session).economy().starMap().systemKnowledge().get("lyrae"))
                .isEqualTo(SystemKnowledge.DISCOVERED);
        assertThat(inventionKnowledge(savedStage5, "pirate-ship")).isEqualTo("FOR_ANALYSIS");
        assertThat(inventionIdeaHours(savedStage5, "pirate-ship")).isEqualTo(-1);
        assertThat(inventionKnowledge(savedStage5, "ion-cannon")).isEqualTo("UNKNOWN");
        assertThat(inventionKnowledge(savedStage5, "radiation-shield")).isEqualTo("UNKNOWN");

        // 3. Reload settled Stage-5 Slot 3 on matched seed & fresh host RNG entropy -> direct COMMAND_ROOM resume!
        long matchedStage5Seed = session.campaignDiagnostics().orElseThrow().randomState();
        var entropyIdx = new AtomicInteger();
        long[] seeds = {matchedStage5Seed, 88_888L};
        PlaySession matchedStage5 = PlaySession.forRandomTesting(
                catalogue, syntheticSeed, 406L, storage, () -> seeds[entropyIdx.getAndIncrement()]);
        submit(matchedStage5, new GameCommand.OpenEntryDisk());
        assertThat(submit(matchedStage5, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(matchedStage5.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(matchedStage5.campaignDiagnostics().orElseThrow().gameplayDraws())
                .isZero();
        assertThat(active(matchedStage5).storyGrade()).isEqualTo(5);
        assertThat(active(matchedStage5).economy().starMap().systemKnowledge().get("antares"))
                .isEqualTo(SystemKnowledge.DISCOVERED);
        assertThat(active(matchedStage5).economy().starMap().systemKnowledge().get("orionis"))
                .isEqualTo(SystemKnowledge.DISCOVERED);
        assertThat(active(matchedStage5).economy().starMap().systemKnowledge().get("lyrae"))
                .isEqualTo(SystemKnowledge.DISCOVERED);

        PlaySession freshStage5 = PlaySession.forRandomTesting(
                catalogue, syntheticSeed, 407L, storage, () -> seeds[entropyIdx.getAndIncrement()]);
        submit(freshStage5, new GameCommand.OpenEntryDisk());
        assertThat(submit(freshStage5, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(freshStage5.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(freshStage5.campaignDiagnostics().orElseThrow().gameplayDraws())
                .isZero();
        assertThat(active(freshStage5).economy().bodies())
                .isEqualTo(active(matchedStage5).economy().bodies());

        advanceHours(matchedStage5, 4);
        advanceHours(session, 4);
        assertThat(active(matchedStage5).economy().bodies())
                .isEqualTo(active(session).economy().bodies());

        // 4. Contrast check: when pirate-ship begins UNKNOWN, line 35 ACK invokes offerForAnalysis before
        // schedule(50, 20), so schedule is a no-op with 0 extra RNG draws (3 total draws) and ideaHours == -1 while Ion
        // technologies remain UNKNOWN.
        CampaignSnapshot unknownPirateSnap = buildConquestSnapshot(ConquestSnapshotSpec.builder(base, catalogue)
                .pirateShipKnowledge("UNKNOWN")
                .mirach3Garrison(GarrisonSpec.builder()
                        .space(0, 0, 0, 0)
                        .ground(1, 0, 0, 0)
                        .build())
                .kallAtMirach3(false)
                .relations(2, 2)
                .playerFleets(List.of(conquestArmy))
                .build());
        loadSlot1(session, storage, unknownPirateSnap);
        submit(session, new GameCommand.OpenStarMap());
        submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView unkSp =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(unkSp.battleId(), unkSp.resultId()));
        submit(session, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(session);
        GroundCombatView.GroundCombatResultView unkGr =
                active(session).economy().groundCombat().result();
        CommandOutcome unkEnd = submit(session, new GameCommand.EndGroundBattle(unkGr.battleId(), unkGr.resultId()));
        CommandOutcome unkElim = submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(unkEnd).pendingNotice())));
        long unkDrawsBefore35 = session.campaignDiagnostics().orElseThrow().gameplayDraws();
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(unkElim).pendingNotice())));
        long unkDrawsAfter35 = session.campaignDiagnostics().orElseThrow().gameplayDraws();
        assertThat(unkDrawsAfter35 - unkDrawsBefore35).isEqualTo(3L);
        submit(session, new GameCommand.DismissAlienScene());
        submit(session, new GameCommand.OpenCampaignDisk());
        submit(session, new GameCommand.RequestSave(4, "unknown-pirate-conquest"));
        CampaignSnapshot unknownPost =
                storage.snapshotOf(new SaveSlot.ManualSlot(4)).orElseThrow();
        assertThat(inventionKnowledge(unknownPost, "pirate-ship")).isEqualTo("FOR_ANALYSIS");
        assertThat(inventionIdeaHours(unknownPost, "pirate-ship")).isEqualTo(-1);
        assertThat(inventionKnowledge(unknownPost, "ion-cannon")).isEqualTo("UNKNOWN");
        assertThat(inventionKnowledge(unknownPost, "radiation-shield")).isEqualTo("UNKNOWN");
    }

    @Test
    @DisplayName(
            "Morgrul conquest and Storage-20 civil collapse purge keep uncolonised 10,000 t Miner Station, Home local force, and claimed zero-capacity Mirach 3 strictly isolated")
    void conquestAndPurgedStorage20ColonyPreserveMinerStationAndHomeCapacities() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                408L,
                storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        PlayerFleet strike = armyFleet(ArmyFleetSpec.builder("Strike", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(6, 12)
                .destroyers(4, 16)
                .troopers(120)
                .tanks(40)
                .build());
        CampaignSnapshot capacitySnap = buildConquestSnapshot(ConquestSnapshotSpec.builder(base, catalogue)
                .mirach3Garrison(GarrisonSpec.builder()
                        .space(0, 0, 0, 0)
                        .ground(1, 0, 0, 0)
                        .build())
                .minerStationAtMirach2(true)
                .storage20ColonyAtAmnesty2(900)
                .playerFleets(List.of(strike))
                .build());
        loadSlot1(session, storage, capacitySnap);

        // Pre-conquest baseline: AMNESTY_2 = 20,000 t (Storage 20), MIRACH_2 = 10,000 t (Miner Station), HOME =
        // 10,000 t.
        CampaignSnapshot initialLoaded =
                storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        assertThat(resolveBodyCapacityTonnes(initialLoaded, AMNESTY_2, false)).isEqualTo(20_000L);
        assertThat(resolveBodyCapacityTonnes(initialLoaded, MIRACH_2, false)).isEqualTo(10_000L);
        assertThat(resolveBodyCapacityTonnes(initialLoaded, HOME, false)).isEqualTo(10_000L);

        // Conquer mirach.p3 -> initialises mirach.p3 LocalForce to 0 t while preserving AMNESTY_2 (20k), MIRACH_2
        // (10k), HOME (10k).
        submit(session, new GameCommand.OpenStarMap());
        submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView sp =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
        submit(session, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(session);
        GroundCombatView.GroundCombatResultView gr =
                active(session).economy().groundCombat().result();
        CommandOutcome endWin = submit(session, new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()));
        CommandOutcome ackElim = submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(endWin).pendingNotice())));
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(ackElim).pendingNotice())));
        submit(session, new GameCommand.DismissAlienScene());

        submit(session, new GameCommand.OpenCampaignDisk());
        assertThat(submit(session, new GameCommand.RequestSave(2, "post-conquest"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CampaignSnapshot postConquest =
                storage.snapshotOf(new SaveSlot.ManualSlot(2)).orElseThrow();
        assertThat(localForceCapacityThousands(postConquest.strategic(), MIRACH_3))
                .isZero();
        assertThat(resolveBodyCapacityTonnes(postConquest, MIRACH_3, false)).isZero();
        assertThat(resolveBodyCapacityTonnes(postConquest, AMNESTY_2, false)).isEqualTo(20_000L);
        assertThat(resolveBodyCapacityTonnes(postConquest, MIRACH_2, false)).isEqualTo(10_000L);
        assertThat(resolveBodyCapacityTonnes(postConquest, HOME, false)).isEqualTo(10_000L);

        // Return to COMMAND_ROOM and advance 1 hour -> AMNESTY_2 (< 1,000 pop) collapses and purges its Storage 20
        // colony!
        submit(session, new GameCommand.ReturnToCommandRoom());
        advanceHours(session, 1);
        submit(session, new GameCommand.OpenCampaignDisk());
        assertThat(submit(session, new GameCommand.RequestSave(3, "post-purge")).status())
                .isEqualTo(CommandStatus.APPLIED);
        CampaignSnapshot postPurge =
                storage.snapshotOf(new SaveSlot.ManualSlot(3)).orElseThrow();
        assertThat(hasLocalForce(postPurge.strategic(), AMNESTY_2)).isFalse();
        assertThat(hasFacility(postPurge, AMNESTY_2, "storage-bay")).isFalse();
        assertThat(resolveBodyCapacityTonnes(postPurge, AMNESTY_2, false)).isZero();
        assertThat(resolveBodyCapacityTonnes(postPurge, MIRACH_2, false)).isEqualTo(10_000L);
        assertThat(resolveBodyCapacityTonnes(postPurge, HOME, false)).isEqualTo(10_000L);
        assertThat(resolveBodyCapacityTonnes(postPurge, MIRACH_3, false)).isZero();
    }

    @Test
    @DisplayName(
            "Local allied Kall at mirach.p3 joins offensive ground roster, GROUND_ASSIGNMENT edits/cancel work cleanly, live retreat preserves survivors, and RequestSave defers across GROUND_COMBAT and GROUND_COMBAT_RESULT")
    void localAlliedKallParticipationGroundAssignmentEditsRetreatAndCombatSaveDeferral() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                409L,
                storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        PlayerFleet strike = armyFleet(ArmyFleetSpec.builder("Strike", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(4, 8)
                .destroyers(2, 8)
                .troopers(8)
                .tanks(0)
                .build());
        CampaignSnapshot localAllySnap = buildConquestSnapshot(ConquestSnapshotSpec.builder(base, catalogue)
                .mirach3Garrison(GarrisonSpec.builder()
                        .space(0, 0, 0, 0)
                        .ground(40, 20, 0, 0)
                        .build())
                .kallAtMirach3(true)
                .relations(2, 6)
                .playerFleets(List.of(strike))
                .build());
        loadSlot1(session, storage, localAllySnap);

        // Local allied Kall Force 2 at mirach.p3 (15 Troopers, 25 Battle Tanks) joins attacker totals alongside
        // player's 8 Troopers, while remote allied Kall Force 1 at phoenix.p3 is excluded -> [23, 25, 0, 0].
        submit(session, new GameCommand.OpenStarMap());
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView sp =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);

        GroundCombatView.PendingGroundAssignmentView assign =
                active(session).economy().groundCombat().pendingAssignment();
        assertThat(attackerTotals(assign)).containsExactly(23, 25, 0, 0);

        // Exercise GROUND_ASSIGNMENT Adjust/Assign/Remove/Cancel commands.
        int slotCountBefore = assign.attackerSlots().size();
        int firstSlotIndex = assign.attackerSlots().getFirst().slotIndex();
        int firstCountBefore = assign.attackerSlots().getFirst().count();
        for (int i = 0; i < 3; i++) {
            assertThat(submit(session, new GameCommand.AdjustGroundUnitSlot(firstSlotIndex, -1))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        GroundCombatView.PendingGroundAssignmentView afterAdjust =
                active(session).economy().groundCombat().pendingAssignment();
        assertThat(afterAdjust.attackerSlots().getFirst().count()).isEqualTo(firstCountBefore - 3);
        assertThat(afterAdjust.attackerPool().getFirst()).isGreaterThanOrEqualTo(3);

        assertThat(submit(session, new GameCommand.AssignGroundUnitSlot(GroundUnitType.TROOPER))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        GroundCombatView.PendingGroundAssignmentView afterAssign =
                active(session).economy().groundCombat().pendingAssignment();
        assertThat(afterAssign.attackerSlots().size()).isEqualTo(slotCountBefore + 1);
        int addedSlotIndex = afterAssign.attackerSlots().getLast().slotIndex();

        assertThat(submit(session, new GameCommand.RemoveGroundUnitSlot(addedSlotIndex))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session)
                        .economy()
                        .groundCombat()
                        .pendingAssignment()
                        .attackerSlots()
                        .size())
                .isEqualTo(slotCountBefore);

        assertThat(submit(session, new GameCommand.CancelGroundAttack()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(findSlot(findFleet(active(session), "1"), 1, 0).count()).isEqualTo(8);

        // Re-enter battle, verify RequestSave deferrals across GROUND_COMBAT and RetreatFromGroundCombat ->
        // GROUND_COMBAT_RESULT -> flushed save on settled return.
        submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView spRetry =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(spRetry.battleId(), spRetry.resultId()));
        submit(session, new GameCommand.StartGroundBattle());
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT);

        CommandOutcome deferCombat = submit(session, new GameCommand.RequestSave(2, "defer-ground-combat"));
        assertThat(deferCombat.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(deferCombat.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();

        CommandOutcome retreatOut = submit(session, new GameCommand.RetreatFromGroundCombat());
        assertThat(retreatOut.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(retreatOut.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
        assertThat(retreatOut.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        GroundCombatView.GroundCombatResultView retreatResult =
                active(retreatOut).economy().groundCombat().result();
        assertThat(retreatResult.retreated()).isTrue();
        assertThat(retreatResult.playerWon()).isFalse();
        assertThat(findSlot(findFleet(active(retreatOut), "1"), 1, 0).count()).isGreaterThan(0);

        CommandOutcome endRetreat =
                submit(session, new GameCommand.EndGroundBattle(retreatResult.battleId(), retreatResult.resultId()));
        assertThat(endRetreat.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(endRetreat.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isTrue();

        // Also verify RequestSave directly initiated while on GROUND_COMBAT_RESULT defers and then flushes on END.
        submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView spThird =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(spThird.battleId(), spThird.resultId()));
        submit(session, new GameCommand.StartGroundBattle());
        submit(session, new GameCommand.RetreatFromGroundCombat());
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);

        CommandOutcome deferResult = submit(session, new GameCommand.RequestSave(3, "defer-ground-result"));
        assertThat(deferResult.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(deferResult.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(3))).isFalse();

        GroundCombatView.GroundCombatResultView secondRetreat =
                active(session).economy().groundCombat().result();
        CommandOutcome flushedEnd =
                submit(session, new GameCommand.EndGroundBattle(secondRetreat.battleId(), secondRetreat.resultId()));
        assertThat(flushedEnd.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(3))).isTrue();
    }

    @Test
    @DisplayName(
            "Enabled STATION_EXPANSION doubles uncolonised mirach.p2 capacity on second Miner Station while preserving conquest zero-capacity Mirach 3 and post-purge Storage-20 isolation")
    void stationExpansionEnabledAllowsAdditiveMirach2CapacityAcrossConquestAndPurge() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.AUTOSAVE, true)
                .with(Improvement.STATION_EXPANSION, true);
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), improvements, 410L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        PlayerFleet strike = armyFleet(ArmyFleetSpec.builder("Strike", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(6, 12)
                .destroyers(4, 16)
                .troopers(120)
                .tanks(40)
                .build());
        PlayerFleet tradeStations = tradeFleetWithMinerStations("Trader", MIRACH_2, 2);
        CampaignSnapshot snap = buildConquestSnapshot(ConquestSnapshotSpec.builder(base, catalogue)
                .mirach3Garrison(GarrisonSpec.builder()
                        .space(0, 0, 0, 0)
                        .ground(1, 0, 0, 0)
                        .build())
                .minerStationAtMirach2(true)
                .storage20ColonyAtAmnesty2(900)
                .playerFleets(List.of(strike, tradeStations))
                .build());
        loadSlot1(session, storage, snap);

        assertThat(active(session).economy().body(MIRACH_2).orElseThrow().storageCapacityPerOre())
                .isEqualTo(10_000L);
        assertThat(submit(session, new GameCommand.SelectBody(MIRACH_2)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenColonyInfo()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.DeployMinerStation(MIRACH_2)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).economy().body(MIRACH_2).orElseThrow().storageCapacityPerOre())
                .isEqualTo(20_000L);
        assertThat(active(session).economy().body(AMNESTY_2).orElseThrow().storageCapacityPerOre())
                .isEqualTo(20_000L);

        // Conquer mirach.p3 -> settled mirach.p3 capacity stays 0 while mirach.p2 retains 20,000 t across purge.
        submit(session, new GameCommand.OpenStarMap());
        submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView sp =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
        submit(session, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(session);
        GroundCombatView.GroundCombatResultView gr =
                active(session).economy().groundCombat().result();
        CommandOutcome endWin = submit(session, new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()));
        CommandOutcome ackElim = submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(endWin).pendingNotice())));
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(ackElim).pendingNotice())));
        submit(session, new GameCommand.DismissAlienScene());

        assertThat(active(session).economy().body(MIRACH_3).orElseThrow().storageCapacityPerOre())
                .isZero();
        assertThat(active(session).economy().body(MIRACH_2).orElseThrow().storageCapacityPerOre())
                .isEqualTo(20_000L);

        advanceHours(session, 1);
        assertThat(active(session).economy().body(AMNESTY_2).orElseThrow().storageCapacityPerOre())
                .isZero();
        assertThat(active(session).economy().body(MIRACH_2).orElseThrow().storageCapacityPerOre())
                .isEqualTo(20_000L);
        assertThat(active(session).economy().body(HOME).orElseThrow().storageCapacityPerOre())
                .isEqualTo(10_000L);
    }

    private static CampaignSnapshot seedManualSlot1(PlaySession session, SnapshotSaveStorage storage) {
        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        submit(session, new GameCommand.OpenCampaignDisk());
        assertThat(submit(session, new GameCommand.RequestSave(1, "seed")).status())
                .isEqualTo(CommandStatus.APPLIED);
        return storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
    }

    private static void loadSlot1(PlaySession session, SaveStorage storage, CampaignSnapshot snapshot) {
        storage.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, snapshot);
        if (session.projection().activeScreen() != NavigationScreen.CAMPAIGN_DISK) {
            if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                submit(session, new GameCommand.DismissAlienScene());
            }
            submit(session, new GameCommand.OpenCampaignDisk());
        }
        assertThat(submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static void submitOrder(PlaySession session, String recipeId, int count) {
        assertThat(submit(session, new GameCommand.OpenManufacturingEditor(recipeId))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdjustManufacturingQuantity(count))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.ConfirmManufacturingOrder()).status())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static void stepSpaceUntilResult(PlaySession session) {
        for (int i = 0; i < 400; i++) {
            if (session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT) {
                return;
            }
            assertThat(submit(session, new GameCommand.StepSpaceCombat(40)).status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        throw new AssertionError("Expected space combat result");
    }

    private static void stepGroundUntilResult(PlaySession session) {
        for (int i = 0; i < 600; i++) {
            if (session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT) {
                return;
            }
            assertThat(submit(session, new GameCommand.StepGroundCombat(20)).status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        throw new AssertionError("Expected ground combat result");
    }

    private static void advanceHours(PlaySession session, int hours) {
        for (int h = 0; h < hours; h++) {
            assertThat(submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            for (int tick = 0; tick < 80; tick++) {
                CampaignView.Active cur = active(session);
                PendingNoticeView pending = cur.pendingNotice();
                if (!(pending instanceof PendingNoticeView.None)) {
                    assertThat(submit(session, new GameCommand.AcknowledgeNotice(noticeIdOf(pending)))
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                    continue;
                }
                if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                    assertThat(submit(session, new GameCommand.DismissAlienScene())
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                    continue;
                }
                if (cur.owedHourPending() || cur.opportunityCounter() >= 100) {
                    assertThat(submit(session, new GameCommand.AdvanceOpportunity(Phase.HELD))
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                    continue;
                }
                break;
            }
        }
    }

    private static void advanceHoursUntil(PlaySession session, int maxHours, BooleanSupplier condition) {
        for (int i = 0; i < maxHours; i++) {
            if (condition.getAsBoolean()) {
                return;
            }
            advanceHours(session, 1);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }

    private static List<Integer> attackerTotals(GroundCombatView.PendingGroundAssignmentView assign) {
        var totals = new EnumMap<GroundUnitType, Integer>(GroundUnitType.class);
        for (var slot : assign.attackerSlots()) {
            totals.merge(slot.unitType(), slot.count(), Integer::sum);
        }
        GroundUnitType[] types = GroundUnitType.values();
        for (int t = 0; t < Math.min(types.length, assign.attackerPool().size()); t++) {
            totals.merge(types[t], assign.attackerPool().get(t), Integer::sum);
        }
        return List.of(
                totals.getOrDefault(GroundUnitType.TROOPER, 0),
                totals.getOrDefault(GroundUnitType.BATTLE_TANK, 0),
                totals.getOrDefault(GroundUnitType.AIRCRAFT, 0),
                totals.getOrDefault(GroundUnitType.MISSILE_LAUNCHER, 0));
    }

    private static PlayerFleetView findFleet(CampaignView.Active active, String fleetId) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> fleetId.equals(f.id()))
                .findFirst()
                .orElseThrow();
    }

    private static FleetSlotRowView findSlot(PlayerFleetView fleet, int row, int slot) {
        return fleet.slots().stream()
                .filter(s -> s.row() == row && s.slotIndex() == slot)
                .findFirst()
                .orElseThrow();
    }

    private static String noticeIdOf(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.StoryMessageLine n -> n.noticeId();
            case PendingNoticeView.CampaignAlert n -> n.noticeId();
            case PendingNoticeView.ResearchCompleted n -> n.noticeId();
            case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
            case PendingNoticeView.IdeaReady n -> n.noticeId();
            case PendingNoticeView.FirstContact n -> n.noticeId();
            case PendingNoticeView.CourseCompleted n -> n.noticeId();
            case PendingNoticeView.CivilNotice n -> n.noticeId();
            case PendingNoticeView.LocalJobReturned n -> n.noticeId();
            case PendingNoticeView.ColonyFounded n -> n.noticeId();
            case PendingNoticeView.ReconNotice n -> n.noticeId();
            case PendingNoticeView.MoonExploration n -> n.noticeId();
            case PendingNoticeView.SatelliteTheft n -> n.noticeId();
            case PendingNoticeView.DiscoveryPrompt n -> n.noticeId();
            case PendingNoticeView.None _ -> throw new AssertionError("No active notice");
        };
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static CampaignView.Active active(CommandOutcome outcome) {
        return (CampaignView.Active) outcome.projection().campaign();
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }

    private static final class ArmyFleetSpec {
        private final String name;
        private final String bodyId;
        private FleetStatus status = FleetStatus.ORBITING;
        private int hunters;
        private int hunterLasers;
        private int destroyers;
        private int destroyerMissiles;
        private int troopers;
        private int tanks;

        private ArmyFleetSpec(String name, String bodyId) {
            this.name = name;
            this.bodyId = bodyId;
        }

        static ArmyFleetSpec builder(String name, String bodyId) {
            return new ArmyFleetSpec(name, bodyId);
        }

        ArmyFleetSpec status(FleetStatus status) {
            this.status = status;
            return this;
        }

        ArmyFleetSpec hunters(int count, int lasers) {
            this.hunters = count;
            this.hunterLasers = lasers;
            return this;
        }

        ArmyFleetSpec destroyers(int count, int missiles) {
            this.destroyers = count;
            this.destroyerMissiles = missiles;
            return this;
        }

        ArmyFleetSpec troopers(int count) {
            this.troopers = count;
            return this;
        }

        ArmyFleetSpec tanks(int count) {
            this.tanks = count;
            return this;
        }

        ArmyFleetSpec build() {
            return this;
        }
    }

    private static final class GarrisonSpec {
        private Map<UnitClass, Integer> space = Map.of();
        private Map<UnitClass, Integer> ground = Map.of();

        static GarrisonSpec builder() {
            return new GarrisonSpec();
        }

        GarrisonSpec space(int h, int sf, int d, int c) {
            this.space = Map.of(
                    UnitClass.HUNTER, h, UnitClass.STARFIGHTER, sf, UnitClass.DESTROYER, d, UnitClass.CRUISER, c);
            return this;
        }

        GarrisonSpec ground(int tr, int tk, int ac, int ml) {
            this.ground = Map.of(
                    UnitClass.TROOPER, tr,
                    UnitClass.BATTLE_TANK, tk,
                    UnitClass.AIRCRAFT, ac,
                    UnitClass.MISSILE_LAUNCHER, ml);
            return this;
        }

        GarrisonSpec build() {
            return this;
        }

        Map<UnitClass, Integer> toCounts() {
            var out = new EnumMap<UnitClass, Integer>(UnitClass.class);
            out.putAll(space);
            out.putAll(ground);
            return out;
        }
    }

    private static final class ConquestSnapshotSpec {
        private final CampaignSnapshot base;
        private final DefinitionCatalogue catalogue;
        private long credits = 100_000L;
        private OreAmounts homeOres = OreAmounts.ZERO;
        private int morgrulRelation = 2;
        private int kallRelation = 6;
        private boolean includeKallAtMirach3;
        private List<PlayerFleet> playerFleets = List.of();
        private GarrisonSpec mirach3Garrison =
                GarrisonSpec.builder().space(0, 0, 0, 0).ground(1, 0, 0, 0).build();
        private GarrisonSpec moon1Garrison =
                GarrisonSpec.builder().space(0, 0, 0, 0).ground(1, 0, 0, 0).build();
        private GarrisonSpec phoenix1Garrison =
                GarrisonSpec.builder().space(0, 0, 0, 0).ground(1, 0, 0, 0).build();
        private ResearchKnowledge pirateShipKnowledge = ResearchKnowledge.UNKNOWN;
        private int mirach3InfoLevel = 45;
        private int mirach3Satellites;
        private int mirach3SpyShips;
        private int moon1InfoLevel = 45;
        private int moon1Satellites;
        private int phoenix1InfoLevel = 45;
        private int phoenix1Satellites;
        private boolean minerStationAtMirach2;
        private int storage20ColonyPopulation;
        private final StoryClockState storyClocks = StoryClockState.builder()
                .jaanosianMeeting1Done(true)
                .jaanosianMeeting2Done(true)
                .jaanosianSosDone(true)
                .jaanosianFallDone(true)
                .morgrulAttack1Done(true)
                .morgrulAttack2Done(true)
                .morgrulAttack3Done(true)
                .driftingShipArmed(true)
                .firstBattleWon(true)
                .morgrulAttack3Won(true)
                .build();

        private ConquestSnapshotSpec(CampaignSnapshot base, DefinitionCatalogue catalogue) {
            this.base = base;
            this.catalogue = catalogue;
        }

        static ConquestSnapshotSpec builder(CampaignSnapshot base, DefinitionCatalogue catalogue) {
            return new ConquestSnapshotSpec(base, catalogue);
        }

        ConquestSnapshotSpec credits(long credits) {
            this.credits = credits;
            return this;
        }

        ConquestSnapshotSpec homeOres(int d, int e, int k, int l, int r, int t) {
            this.homeOres = new OreAmounts(d, e, k, l, r, t);
            return this;
        }

        ConquestSnapshotSpec relations(int morgrul, int kall) {
            this.morgrulRelation = morgrul;
            this.kallRelation = kall;
            return this;
        }

        ConquestSnapshotSpec kallAtMirach3(boolean include) {
            this.includeKallAtMirach3 = include;
            return this;
        }

        ConquestSnapshotSpec playerFleets(List<PlayerFleet> fleets) {
            this.playerFleets = fleets;
            return this;
        }

        ConquestSnapshotSpec mirach3Garrison(GarrisonSpec spec) {
            this.mirach3Garrison = spec;
            return this;
        }

        ConquestSnapshotSpec moon1Garrison(GarrisonSpec spec) {
            this.moon1Garrison = spec;
            return this;
        }

        ConquestSnapshotSpec pirateShipKnowledge(String state) {
            this.pirateShipKnowledge = ResearchKnowledge.valueOf(state);
            return this;
        }

        ConquestSnapshotSpec mirach3Recon(int info, int sat, int spyShips) {
            this.mirach3InfoLevel = info;
            this.mirach3Satellites = sat;
            this.mirach3SpyShips = spyShips;
            return this;
        }

        ConquestSnapshotSpec moon1Recon(int info, int sat) {
            this.moon1InfoLevel = info;
            this.moon1Satellites = sat;
            return this;
        }

        ConquestSnapshotSpec phoenix1Recon(int info, int sat) {
            this.phoenix1InfoLevel = info;
            this.phoenix1Satellites = sat;
            return this;
        }

        ConquestSnapshotSpec minerStationAtMirach2(boolean enabled) {
            this.minerStationAtMirach2 = enabled;
            return this;
        }

        ConquestSnapshotSpec storage20ColonyAtAmnesty2(int population) {
            this.storage20ColonyPopulation = population;
            return this;
        }

        ConquestSnapshotSpec build() {
            return this;
        }
    }

    private static CampaignSnapshot buildConquestSnapshot(ConquestSnapshotSpec spec) {
        return CampaignSnapshotFixture.mutate(spec.base, f -> {
            f.capturedRevision(spec.base.capturedRevision() + 1L)
                    .credits(spec.credits)
                    .homeOres(spec.homeOres)
                    .opportunityCounter(0)
                    .storyGrade(4)
                    .continuation(ContinuationKind.AWAITING_INPUT)
                    .admittedPhase(Phase.WAITING)
                    .activeScreenRunning("COMMAND_ROOM")
                    .selectedBody(HOME)
                    .selectedStarMapSystem("amnesty")
                    .activeFleetListMode(FleetListMode.MOBILE)
                    .selectedMobileFleet(spec.playerFleets.isEmpty() ? "" : "1")
                    .storyClocks(spec.storyClocks)
                    .interaction(new SettledInteraction.None())
                    .setFleetAccess(true, List.of(true, true, true, true))
                    .clearPendingForeignLaunch()
                    .clearPlayerFleets()
                    .clearLocalForces()
                    .clearGarrisons()
                    .clearForeignForces()
                    .resetAllFactions(
                            spec.catalogue,
                            FactionRelation.UNCONTACTED,
                            Map.of(
                                    "jaanosian",
                                    FactionRelation.ALLIED,
                                    MORGRUL,
                                    toRelation(spec.morgrulRelation),
                                    KALL,
                                    toRelation(spec.kallRelation),
                                    "phelonian",
                                    FactionRelation.NEUTRAL),
                            Map.of("jaanosian", "", MORGRUL, MIRACH_3, KALL, "phoenix.p3", "phelonian", "phoenix.p5"))
                    .setPlayerHolding(HOME, true)
                    .setForeignHolding(MIRACH_3, MORGRUL, true)
                    .setForeignHolding(MIRACH_3_M1, MORGRUL, false)
                    .setForeignHolding(PHOENIX_1, MORGRUL, false)
                    .setForeignHolding("phoenix.p5", "phelonian", true)
                    .upsertLocalForce(HOME, Map.of(UnitClass.TROOPER, 20, UnitClass.BATTLE_TANK, 10), 10)
                    .upsertGarrison(MIRACH_3, spec.mirach3Garrison.toCounts())
                    .upsertGarrison(MIRACH_3_M1, spec.moon1Garrison.toCounts())
                    .upsertGarrison(PHOENIX_1, spec.phoenix1Garrison.toCounts())
                    .upsertForeignForce(
                            "1",
                            MORGRUL,
                            PHOENIX_1,
                            ForeignForceMission.ASSAULT,
                            ForeignForceMission.NONE,
                            ForeignForceActivity.STATIONED,
                            0,
                            0,
                            Map.of(
                                    UnitClass.HUNTER, 8,
                                    UnitClass.STARFIGHTER, 2,
                                    UnitClass.TROOPER, 10,
                                    UnitClass.BATTLE_TANK, 2))
                    .addDormantForeignForce(
                            "2",
                            MORGRUL,
                            Map.of(
                                    UnitClass.HUNTER, 20,
                                    UnitClass.STARFIGHTER, 20,
                                    UnitClass.DESTROYER, 4,
                                    UnitClass.TROOPER, 30,
                                    UnitClass.BATTLE_TANK, 20,
                                    UnitClass.AIRCRAFT, 10))
                    .upsertForeignForce(
                            "1",
                            KALL,
                            "phoenix.p3",
                            ForeignForceMission.ASSAULT,
                            ForeignForceMission.NONE,
                            ForeignForceActivity.STATIONED,
                            0,
                            0,
                            Map.of(
                                    UnitClass.HUNTER, 20,
                                    UnitClass.STARFIGHTER, 20,
                                    UnitClass.TROOPER, 14,
                                    UnitClass.BATTLE_TANK, 20));
            if (spec.includeKallAtMirach3) {
                f.upsertForeignForce(
                        "2",
                        KALL,
                        MIRACH_3,
                        ForeignForceMission.ASSAULT,
                        ForeignForceMission.NONE,
                        ForeignForceActivity.STATIONED,
                        0,
                        0,
                        Map.of(
                                UnitClass.HUNTER, 10,
                                UnitClass.STARFIGHTER, 5,
                                UnitClass.TROOPER, 15,
                                UnitClass.BATTLE_TANK, 25));
            }
            f.replacePlayerFleets(spec.playerFleets);
            for (var inv : spec.catalogue.inventions()) {
                String id = inv.id().value();
                if ("pirate-ship".equals(id)) {
                    f.markInvention(id, spec.pirateShipKnowledge, -1);
                } else if ("ion-cannon".equals(id) || "radiation-shield".equals(id)) {
                    f.markInvention(id, ResearchKnowledge.UNKNOWN, -1);
                } else {
                    f.markInvention(id, ResearchKnowledge.DONE, 0);
                }
            }
            f.editOpeningRecords(rec -> {
                var avail = new EnumMap<LocalActor, Integer>(LocalActor.class);
                avail.putAll(SpaceLocalState.initial().availabilityMap());
                avail.put(LocalActor.SPY, 2);
                return rec.toBuilder().items(Map.of()).localAvailability(avail).build();
            });
            if (spec.base.strategic().records().colonies().stream().noneMatch(c -> HOME.equals(c.body()))) {
                f.setColonyRecord(HOME, true, 10_000, 40, 3, 50.0, ColonyHazardState.NONE, 0);
            }
            f.setDeployment(MIRACH_3, 0, 0, toSatellite(spec.mirach3Satellites), spec.mirach3SpyShips);
            f.setDeployment(MIRACH_3_M1, 0, 0, toSatellite(spec.moon1Satellites), 0);
            f.setDeployment(PHOENIX_1, 0, 0, toSatellite(spec.phoenix1Satellites), 0);
            if (spec.minerStationAtMirach2) {
                f.setPlayerHolding(MIRACH_2, false);
                f.setDeployment(MIRACH_2, 1, 0, SatelliteState.NONE, 0);
                f.setColonyRecord(MIRACH_2, false, 0, 0, 0, 0.0, new ColonyHazardState.ActiveDisease(0), 0);
            }
            if (spec.storage20ColonyPopulation > 0) {
                f.setPlayerHolding(AMNESTY_2, false);
                f.upsertLocalForce(AMNESTY_2, Map.of(), 20);
                f.setColonyRecord(
                        AMNESTY_2, true, spec.storage20ColonyPopulation, 10, 0, 50.0, ColonyHazardState.NONE, 0);
                f.setDeployment(AMNESTY_2, 0, 0, SatelliteState.NONE, 0);
                f.addFacility(AMNESTY_2, "command-centre", 0, 0, 0, 1_000);
                f.addFacility(AMNESTY_2, "windtrap", 6, 0, 0, 1_200);
                f.addFacility(AMNESTY_2, "storage-bay", 4, 0, 0, 0);
                f.removeFacilitiesOn(HOME);
                f.addFacilityIfAbsent(HOME, "home-storage-10", 8, 0);
            }
            for (String s : List.of("amnesty", "phoenix", "mirach")) {
                f.setSystemKnowledge(s, SystemKnowledge.EXPLORED);
            }
            for (String s : List.of("sun", "antares", "orionis", "lyrae")) {
                f.setSystemKnowledge(s, SystemKnowledge.HIDDEN);
            }
            for (var sys : spec.catalogue.systems()) {
                if (Set.of("amnesty", "phoenix", "mirach").contains(sys.id().value())) {
                    for (var p : sys.planets()) {
                        f.revealPlanetIfHidden(p.taggedKey(), PlanetKnowledge.DISCOVERED);
                    }
                }
            }
            for (var bd : spec.catalogue.bodies()) {
                String k = bd.location().taggedKey();
                if (HOME.equals(k)) {
                    f.setBodyKnowledge(k, true, 100, true);
                } else if (MIRACH_3.equals(k)) {
                    f.setBodyKnowledge(k, true, spec.mirach3InfoLevel, false);
                } else if (MIRACH_3_M1.equals(k)) {
                    f.setBodyKnowledge(k, true, spec.moon1InfoLevel, false);
                } else if (PHOENIX_1.equals(k)) {
                    f.setBodyKnowledge(k, true, spec.phoenix1InfoLevel, false);
                } else if (AMNESTY_2.equals(k) && spec.storage20ColonyPopulation > 0) {
                    f.setBodyKnowledge(k, true, 100, true);
                } else if (MIRACH_2.equals(k) && spec.minerStationAtMirach2) {
                    f.setBodyKnowledge(k, true, 60, true);
                } else if (Set.of("amnesty", "phoenix", "mirach")
                        .contains(bd.location().system().value())) {
                    f.setBodyKnowledge(k, true, 45, false);
                }
            }
            f.appointRole(StaffRole.PILOT, "jack-benson", 15)
                    .appointRole(StaffRole.BUILDER, "elanor-brady", 15)
                    .appointRole(StaffRole.FIGHTER, "kyle-douglas", 25)
                    .appointRole(StaffRole.DEVELOPER, "thomas-dempsey", 15);
        });
    }

    private static PlayerFleet armyFleet(ArmyFleetSpec spec) {
        var counts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        var atts = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
        if (spec.hunters > 0) {
            counts.put(UnitClass.HUNTER, spec.hunters);
            atts.put(UnitClass.HUNTER, List.of(spec.hunterLasers, 0, 0, 0));
        }
        if (spec.destroyers > 0) {
            counts.put(UnitClass.DESTROYER, spec.destroyers);
            atts.put(UnitClass.DESTROYER, List.of(0, 0, spec.destroyerMissiles, 0));
        }
        if (spec.troopers > 0) {
            counts.put(UnitClass.TROOPER, spec.troopers);
        }
        if (spec.tanks > 0) {
            counts.put(UnitClass.BATTLE_TANK, spec.tanks);
        }
        return CoreForceBuilders.armyFleet(spec.name, spec.status, spec.bodyId, counts, atts);
    }

    private static PlayerFleet tradeFleetWithMinerStations(String name, String bodyId, int minerStationCount) {
        return CoreForceBuilders.fleet(
                name,
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                bodyId,
                0,
                0,
                0,
                Map.of(UnitClass.HUNTER, 1),
                Map.of(UnitClass.HUNTER, List.of(0, 0, 0, minerStationCount)));
    }

    private static Optional<String> foreignOwnerId(Politics politics, String bodyId) {
        return politics.ownership().stream()
                .filter(h -> bodyId.equals(h.body().taggedKey()) && h.owner() instanceof Politics.Foreign)
                .map(h -> ((Politics.Foreign) h.owner()).faction().value())
                .findFirst();
    }

    private static boolean isBodyPrincipal(Politics politics, String bodyId) {
        return politics.ownership().stream()
                .filter(h -> bodyId.equals(h.body().taggedKey()))
                .map(Politics.Holding::principal)
                .findFirst()
                .orElse(false);
    }

    private static boolean isFactionAlive(Politics politics, String factionId) {
        return politics.factions().stream()
                .filter(f -> factionId.equals(f.id().value()))
                .map(Politics.Faction::alive)
                .findFirst()
                .orElse(false);
    }

    private static FactionRelation relationOf(Politics politics, String factionId) {
        return politics.factions().stream()
                .filter(f -> factionId.equals(f.id().value()))
                .map(Politics.Faction::relation)
                .findFirst()
                .orElse(FactionRelation.ELIMINATED);
    }

    private static boolean isOwnedByPlayer(StrategicState strategic, String bodyId) {
        return strategic.politics().ownership().stream()
                .anyMatch(h -> bodyId.equals(h.body().taggedKey()) && h.owner() instanceof Politics.Player);
    }

    private static int localForceCapacityThousands(StrategicState strategic, String bodyId) {
        return strategic.forces().localForces().stream()
                .filter(e -> bodyId.equals(e.value().body().taggedKey()))
                .map(e -> e.value().capacityThousands())
                .findFirst()
                .orElse(0);
    }

    private static boolean hasLocalForce(StrategicState strategic, String bodyId) {
        return strategic.forces().localForces().stream()
                .anyMatch(e -> bodyId.equals(e.value().body().taggedKey()));
    }

    private static long activeForeignForceCount(StrategicState strategic, String factionId) {
        return strategic.forces().foreignForces().stream()
                .filter(e ->
                        factionId.equals(e.id().ownerScope()) && e.value().activity() != ForeignForceActivity.DORMANT)
                .count();
    }

    private static int localAvailability(StrategicState strategic, LocalActor actor) {
        return strategic.records().localAvailability().getOrDefault(actor, 0);
    }

    private static List<Integer> garrisonGroundCounts(StrategicState strategic, String bodyId) {
        return strategic.forces().garrisons().stream()
                .filter(g -> bodyId.equals(g.body().taggedKey()))
                .findFirst()
                .map(g -> List.of(
                        g.units().counts().getOrDefault(UnitClass.TROOPER, 0),
                        g.units().counts().getOrDefault(UnitClass.BATTLE_TANK, 0),
                        g.units().counts().getOrDefault(UnitClass.AIRCRAFT, 0),
                        g.units().counts().getOrDefault(UnitClass.MISSILE_LAUNCHER, 0)))
                .orElse(List.of(0, 0, 0, 0));
    }

    private static boolean hasFacility(CampaignSnapshot snapshot, String bodyId, String facilityTypeId) {
        return CampaignSnapshotInspector.hasFacility(snapshot, bodyId, facilityTypeId);
    }

    private static String inventionKnowledge(CampaignSnapshot snapshot, String inventionId) {
        return CampaignSnapshotInspector.inventionKnowledge(snapshot, inventionId)
                .name();
    }

    private static int inventionIdeaHours(CampaignSnapshot snapshot, String inventionId) {
        return CampaignSnapshotInspector.ideaHoursOf(snapshot, inventionId);
    }

    private static SatelliteState bodySatellites(CampaignSnapshot snapshot, String bodyId) {
        return CampaignSnapshotInspector.bodySatellites(snapshot).getOrDefault(bodyId, SatelliteState.NONE);
    }

    private static int bodySpyShips(CampaignSnapshot snapshot, String bodyId) {
        return CampaignSnapshotInspector.bodySpyShips(snapshot).getOrDefault(bodyId, 0);
    }

    private static long resolveBodyCapacityTonnes(
            CampaignSnapshot snapshot, String bodyId, boolean moreMinerStationsEnabled) {
        return CampaignSnapshotInspector.resolveBodyCapacityTonnes(snapshot, bodyId, moreMinerStationsEnabled);
    }

    private static SatelliteState toSatellite(int code) {
        return switch (code) {
            case 0 -> SatelliteState.NONE;
            case 1 -> SatelliteState.REGULAR;
            case 2 -> SatelliteState.SPY;
            default -> throw new IllegalArgumentException("Unexpected satellite code: " + code);
        };
    }

    private static FactionRelation toRelation(int code) {
        return switch (code) {
            case -1 -> FactionRelation.ELIMINATED;
            case 0 -> FactionRelation.UNCONTACTED;
            case 1, 2 -> FactionRelation.HOSTILE;
            case 3, 4 -> FactionRelation.NEUTRAL;
            case 6 -> FactionRelation.ALLIED;
            default -> throw new IllegalArgumentException("Unexpected relation code: " + code);
        };
    }
}
