package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumMap;
import java.util.LinkedHashMap;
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
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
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
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.CoreForceBuilders;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class OffensiveSpaceRetrySessionTest {
    private static final String HOME = "amnesty.p5";
    private static final String MIRACH_3 = "mirach.p3";
    private static final String MIRACH_3_M1 = "mirach.p3.m1";
    private static final String MIRACH_3_M2 = "mirach.p3.m2";
    private static final String MIRACH_2 = "mirach.p2";
    private static final String MIRACH_2_M1 = "mirach.p2.m1";
    private static final String PHOENIX_1 = "phoenix.p1";
    private static final String PHOENIX_3 = "phoenix.p3";

    @Test
    @DisplayName(
            "Offensive Mirach 3 assault enforces guards, books nonterminal space loss once before END, recalls Strike and Moon 2 Carrier while keeping remote Carrier, rejects duplicate END, and returns to STAR_MAP")
    void offensiveAssaultAdmissionAndComputedDefeatBooksSourcesOnceAndReturnsToStarMapAfterMatchingEnd() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                101L,
                storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        // 1. Negative admission controls: Info 39, allied target, Trade fleet, and grade-1 fighter.
        PlayerFleet weakStrike = armyFleet(ArmyFleetSpec.builder("Strike", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(6, 12)
                .destroyers(2, 8)
                .troopers(10)
                .tanks(5)
                .build());
        PlayerFleet tradeGroup = tradeFleet("Hauler", MIRACH_3);
        CampaignSnapshot info39 = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(200_000L)
                .zeroHomeOres()
                .spaceStationStock(1)
                .mirach3InfoLevel(39)
                .fighterGrade(2)
                .morgrulRelation(2)
                .kallRelation(2)
                .playerFleets(List.of(weakStrike, tradeGroup))
                .includeKallAtMirach3(false)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(session, storage, info39);
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3))
                        .reason())
                .isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED);

        CampaignSnapshot alliedTarget = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(200_000L)
                .zeroHomeOres()
                .spaceStationStock(1)
                .mirach3InfoLevel(45)
                .fighterGrade(2)
                .morgrulRelation(6)
                .kallRelation(6)
                .playerFleets(List.of(weakStrike, tradeGroup))
                .includeKallAtMirach3(false)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(session, storage, alliedTarget);
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3))
                        .reason())
                .isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED);

        // Check Trade fleet and grade-1 fighter rejections on valid Info >= 40 hostile target.
        CampaignSnapshot lowFighter = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(200_000L)
                .zeroHomeOres()
                .spaceStationStock(1)
                .mirach3InfoLevel(45)
                .fighterGrade(1)
                .morgrulRelation(2)
                .kallRelation(6)
                .playerFleets(List.of(weakStrike, tradeGroup))
                .includeKallAtMirach3(false)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(session, storage, lowFighter);
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("2", MIRACH_3))
                        .reason())
                .isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3))
                        .reason())
                .isEqualTo(RejectionReason.FIGHTER_UNSKILLED_FOR_GROUND);

        // 2. Qualified assault with Strike Army (12H/5D), Moon 2 Carrier, Remote Carrier, and allied Kall Force 2.
        PlayerFleet strike = armyFleet(ArmyFleetSpec.builder("Strike", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(12, 24)
                .destroyers(5, 20)
                .troopers(12)
                .tanks(4)
                .build());
        PlayerFleet moon2Carrier = carrierFleet("Moon 2 Carrier", MIRACH_3_M2, 1);
        PlayerFleet remoteCarrier = carrierFleet("Remote Carrier", MIRACH_2_M1, 0);
        CampaignSnapshot assaultReady = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(400_000L)
                .zeroHomeOres()
                .spaceStationStock(1)
                .mirach3InfoLevel(45)
                .fighterGrade(2)
                .morgrulRelation(2)
                .kallRelation(6)
                .playerFleets(List.of(strike, moon2Carrier, remoteCarrier))
                .includeKallAtMirach3(true)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(session, storage, assaultReady);

        // Capture pre-entry rolling Slot 0 and verify manual save defers across SPACE_COMBAT -> SPACE_COMBAT_RESULT.
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        CommandOutcome entered = submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
        assertThat(entered.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(entered.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);
        assertThat(storage.hasSlot(new SaveSlot.RollingSlot())).isTrue();
        CampaignSnapshot rollingCandidate =
                storage.snapshotOf(new SaveSlot.RollingSlot()).orElseThrow();
        assertThat(rollingCandidate.continuation()).isEqualTo(ContinuationKind.AWAITING_INPUT);

        var encounter = active(session).economy().spaceCombat().pendingEncounter();
        assertThat(encounter.active()).isTrue();
        assertThat(encounter.attackerFactionId()).isEqualTo("humans");
        assertThat(encounter.groundMode()).isTrue();
        assertThat(encounter.battlePlanetId()).isEqualTo(MIRACH_3);
        assertThat(encounter.battleBodyId()).isEqualTo(MIRACH_3);
        // Strike (12+5=17) + Kall Force 2 (15+10=25) = 42 attackers;
        // Morgrul F1 (14+5+2=21) + Mirach 3 (10+10+3=23) + Mirach 3 m1 (10+8=18) = 62 defenders.
        assertThat(encounter.attackerShipCount()).isEqualTo(42);
        assertThat(encounter.defenderShipCount()).isEqualTo(62);

        // RequestSave during SPACE_COMBAT defers cleanly.
        assertThat(submit(session, new GameCommand.RequestSave(2, "post-loss-save"))
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();

        // Advance combat step by step; verify explosion settle holds strategic sources untouched before result.
        for (int step = 0; step < 500 && session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT; step++) {
            var diagBefore = session.campaignDiagnostics().orElseThrow().strategic();
            assertThat(garrisonSpaceCounts(diagBefore, MIRACH_3)).containsExactly(10, 10, 3, 0);
            assertThat(garrisonSpaceCounts(diagBefore, MIRACH_3_M1)).containsExactly(10, 8, 0, 0);
            CommandOutcome stepped = submit(session, new GameCommand.StepSpaceCombat(4));
            assertThat(stepped.status()).isEqualTo(CommandStatus.APPLIED);
        }
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);

        SpaceCombatView.SpaceCombatResultView result =
                active(session).economy().spaceCombat().result();
        assertThat(result.active()).isTrue();
        assertThat(result.playerWon()).isFalse();
        assertThat(result.retreated()).isFalse();
        assertThat(result.groundHandoff()).isFalse();
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();

        // Repeated projection reads on SPACE_COMBAT_RESULT leave booked forces, date, and RNG unchanged.
        var bookedDiag = session.campaignDiagnostics().orElseThrow();
        var bookedStrategic = bookedDiag.strategic();
        long drawsAtResult = bookedDiag.gameplayDraws();
        assertThat(session.gateway().readProjection()).isEqualTo(session.projection());
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isEqualTo(drawsAtResult);
        assertThat(active(session).storyGrade()).isEqualTo(4);
        assertThat(active(session).economy().groundCombat().pendingAssignment().active())
                .isFalse();

        // Check per-source booked hulls (at least 1/5 recovery) & untouched remote/bystander forces before END.
        PlayerFleetView bookedStrike = findFleet(active(session), "1");
        int strikeHunters = findSlot(bookedStrike, 0, 0).count();
        int strikeDestroyers = findSlot(bookedStrike, 0, 2).count();
        assertThat(strikeHunters).isGreaterThanOrEqualTo(2);
        assertThat(strikeDestroyers).isGreaterThanOrEqualTo(1);
        assertThat(findSlot(bookedStrike, 0, 0).attachments().getFirst()).isEqualTo((24 * strikeHunters) / 12);
        assertThat(findSlot(bookedStrike, 0, 2).attachments().get(2)).isEqualTo((20 * strikeDestroyers) / 5);

        List<Integer> bookedKall2 = foreignSpaceCounts(bookedStrategic, "kall", 2);
        assertThat(bookedKall2.get(0)).isGreaterThanOrEqualTo(3);
        assertThat(bookedKall2.get(1)).isGreaterThanOrEqualTo(2);
        List<Integer> bookedMorgrul1 = foreignSpaceCounts(bookedStrategic, "morgrul", 1);
        List<Integer> bookedMirach3 = garrisonSpaceCounts(bookedStrategic, MIRACH_3);
        List<Integer> bookedMirach3M1 = garrisonSpaceCounts(bookedStrategic, MIRACH_3_M1);
        assertThat(bookedMorgrul1.get(0) + bookedMirach3.get(0) + bookedMirach3M1.get(0))
                .isEqualTo(34 - result.hostileLosses().get(0));
        assertThat(bookedMorgrul1.get(1) + bookedMirach3.get(1) + bookedMirach3M1.get(1))
                .isEqualTo(23 - result.hostileLosses().get(1));
        assertThat(bookedMorgrul1.get(2) + bookedMirach3.get(2) + bookedMirach3M1.get(2))
                .isEqualTo(5 - result.hostileLosses().get(2));
        // Untouched remote Morgrul Force 2 & unrelated Phoenix 1 garrison.
        assertThat(foreignSpaceCounts(bookedStrategic, "morgrul", 2)).containsExactly(90, 90, 8, 1);
        assertThat(garrisonSpaceCounts(bookedStrategic, PHOENIX_1)).containsExactly(5, 5, 0, 0);

        // Matching END returns to STAR_MAP focused on mirach / mirach.p3, flushes Slot 2, recalls Strike + Moon 2
        // Carrier to HOME, preserves remote Carrier at mirach.p2.m1, recalls Kall Force 2 to Phoenix 3, and leaves
        // Morgrul Force 1 active on Moon 1 and both Mirach garrisons at their booked counts.
        CommandOutcome ended = submit(session, new GameCommand.EndSpaceBattle(result.battleId(), result.resultId()));
        assertThat(ended.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(ended.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(ended).economy().starMap().selectedSystemId()).isEqualTo("mirach");
        assertThat(active(ended).economy().selectedBodyId()).isEqualTo(MIRACH_3);
        assertThat(ended.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isTrue();
        CampaignSnapshot postLossSlot2 =
                storage.snapshotOf(new SaveSlot.ManualSlot(2)).orElseThrow();
        assertThat(postLossSlot2.activeScreen()).isEqualTo("STAR_MAP");
        assertThat(postLossSlot2.capturedRevision()).isGreaterThan(rollingCandidate.capturedRevision());

        PlayerFleetView recalledStrike = findFleet(active(ended), "1");
        assertThat(recalledStrike.status()).isEqualTo(FleetStatus.APPROACHING_JUMP);
        assertThat(recalledStrike.targetBodyId()).isEqualTo(HOME);

        PlayerFleetView recalledCarrier = findFleet(active(ended), "2");
        assertThat(recalledCarrier.status()).isEqualTo(FleetStatus.APPROACHING_JUMP);
        assertThat(recalledCarrier.targetBodyId()).isEqualTo(HOME);
        assertThat(findSlot(recalledCarrier, 0, 0).count()).isOne();
        assertThat(findSlot(recalledCarrier, 0, 0).attachments().get(1)).isOne();

        PlayerFleetView untouchedRemoteCarrier = findFleet(active(ended), "3");
        assertThat(untouchedRemoteCarrier.status()).isEqualTo(FleetStatus.ORBITING);
        assertThat(untouchedRemoteCarrier.targetBodyId()).isEqualTo(MIRACH_2_M1);

        var postEndStrategic = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(foreignForceActivity(postEndStrategic, "kall", 2)).isEqualTo(ForeignForceActivity.IN_TRANSIT);
        assertThat(foreignForceLocationId(postEndStrategic, "kall", 2)).contains(PHOENIX_3);
        assertThat(foreignForceActivity(postEndStrategic, "morgrul", 1)).isEqualTo(ForeignForceActivity.STATIONED);
        assertThat(foreignForceLocationId(postEndStrategic, "morgrul", 1)).contains(MIRACH_3_M1);
        assertThat(garrisonSpaceCounts(postEndStrategic, MIRACH_3)).isEqualTo(bookedMirach3);
        assertThat(garrisonSpaceCounts(postEndStrategic, MIRACH_3_M1)).isEqualTo(bookedMirach3M1);

        // Duplicate END after returning to STAR_MAP rejects cleanly without rescaling or rerouting.
        assertThat(submit(session, new GameCommand.EndSpaceBattle(result.battleId(), result.resultId()))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        // Fault injected right after space casualty booking preserves prior Slot 1 & pre-battle rolling Slot 0.
        loadSlot1(session, storage, assaultReady);
        submit(session, new GameCommand.OpenStarMap());
        submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
        CampaignSnapshot preFaultSlot1 =
                storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        CampaignSnapshot preFaultRolling =
                storage.snapshotOf(new SaveSlot.RollingSlot()).orElseThrow();
        submit(session, new GameCommand.RequestSave(1, "fault-deferred-over-slot1"));
        session.injectFaultAfterSpaceCasualtyBookingForTesting();
        CommandOutcome faulted = submit(session, new GameCommand.RetreatFromSpaceCombat());
        assertThat(faulted.status()).isEqualTo(CommandStatus.SESSION_FAULTED);
        assertThat(storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow()).isEqualTo(preFaultSlot1);
        assertThat(storage.snapshotOf(new SaveSlot.RollingSlot()).orElseThrow()).isEqualTo(preFaultRolling);
    }

    @Test
    @DisplayName(
            "Paid replacement guards enforce 1-Credit-short and 1-ton-short zero clamp, single-Space-Station Destroyer cap, exact 6-ore debits, stock-gated fitting, and mid-production matched-seed reload")
    void paidRefitGuardsOneSpaceStationCapOneShortControlsStockConsumptionAndMidProductionReload() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var baseSession = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                202L,
                storage);
        CampaignSnapshot base = seedManualSlot1(baseSession, storage);
        NewGameSeed syntheticSeed = CoreTestCatalogues.seedFromSnapshot(catalogue, base);

        // 1. One-Credit-short (5,699 vs 5,700) and one-ton-short Hunter controls clamp staged qty to 0 without debit.
        PlayerFleet dockedHome = armyFleet(ArmyFleetSpec.builder("Strike", HOME)
                .status(FleetStatus.DOCKED)
                .hunters(2, 4)
                .destroyers(1, 4)
                .troopers(10)
                .tanks(2)
                .build());
        int[] exactOneHunterOres = {450, 1_875, 406, 454, 78, 0};
        CampaignSnapshot shortCreditSnap = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(5_699L)
                .homeOres(exactOneHunterOres)
                .spaceStationStock(1)
                .mirach3InfoLevel(45)
                .fighterGrade(2)
                .morgrulRelation(2)
                .kallRelation(6)
                .playerFleets(List.of(dockedHome))
                .includeKallAtMirach3(false)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(baseSession, storage, shortCreditSnap);
        assertThat(submit(baseSession, new GameCommand.OpenInfoBuy()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(baseSession, new GameCommand.OpenManufacturingEditor("hunter"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(baseSession, new GameCommand.AdjustManufacturingQuantity(1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        var shortCreditEditor = (ManufacturingView.ActiveManufacturingEditorView.Open)
                active(baseSession).economy().manufacturing().editor();
        assertThat(shortCreditEditor.stagedQuantity()).isZero();
        assertThat(shortCreditEditor.maxQuantity()).isZero();
        assertThat(shortCreditEditor.creditsExceededOnLastAdjust()).isTrue();
        submit(baseSession, new GameCommand.CancelManufacturingOrder());
        assertThat(active(baseSession).resources().credits()).isEqualTo(5_699L);

        CampaignSnapshot shortOreSnap = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(5_700L)
                .homeOres(449, 1_875, 406, 454, 78, 0)
                .spaceStationStock(1)
                .mirach3InfoLevel(45)
                .fighterGrade(2)
                .morgrulRelation(2)
                .kallRelation(6)
                .playerFleets(List.of(dockedHome))
                .includeKallAtMirach3(false)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(baseSession, storage, shortOreSnap);
        submit(baseSession, new GameCommand.OpenInfoBuy());
        submit(baseSession, new GameCommand.OpenManufacturingEditor("hunter"));
        submit(baseSession, new GameCommand.AdjustManufacturingQuantity(1));
        var shortOreEditor = (ManufacturingView.ActiveManufacturingEditorView.Open)
                active(baseSession).economy().manufacturing().editor();
        assertThat(shortOreEditor.stagedQuantity()).isZero();
        assertThat(shortOreEditor.maxQuantity()).isZero();
        submit(baseSession, new GameCommand.CancelManufacturingOrder());
        assertThat(active(baseSession).resources().detoxin()).isEqualTo(449);

        // 2. One Space Station in stock caps Destroyer order of 2 down to 1, and bulk orders + 1 Destroyer debit exact
        // Credits and 6 ores.
        int[] refitOres = {200_000, 400_000, 100_000, 200_000, 100_000, 100_000};
        CampaignSnapshot refitReady = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(500_000L)
                .homeOres(refitOres)
                .spaceStationStock(1)
                .mirach3InfoLevel(45)
                .fighterGrade(2)
                .morgrulRelation(2)
                .kallRelation(6)
                .playerFleets(List.of(dockedHome))
                .includeKallAtMirach3(false)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(baseSession, storage, refitReady);
        submit(baseSession, new GameCommand.OpenInfoBuy());

        // Attempt requesting 2 Destroyers with 1 Space Station -> clamped to 1, cancel leaves funds untouched.
        submit(baseSession, new GameCommand.OpenManufacturingEditor("destroyer"));
        submit(baseSession, new GameCommand.AdjustManufacturingQuantity(2));
        var destEditor = (ManufacturingView.ActiveManufacturingEditorView.Open)
                active(baseSession).economy().manufacturing().editor();
        assertThat(destEditor.maxQuantity()).isOne();
        assertThat(destEditor.stagedQuantity()).isOne();
        submit(baseSession, new GameCommand.CancelManufacturingOrder());
        assertThat(active(baseSession).resources().credits()).isEqualTo(500_000L);

        // Place concurrent bulk orders (4 Hunters, 8 Lasers, 4 Missiles) + 1 Space-Station Destroyer.
        long startCredits = active(baseSession).resources().credits();
        submitOrder(baseSession, "hunter", 4);
        submitOrder(baseSession, "laser-cannon", 8);
        submitOrder(baseSession, "missile", 4);
        submitOrder(baseSession, "destroyer", 1);

        long expectedCreditDebit = (4L * 5_700L) + (8L * 1_550L) + (4L * 3_000L) + 38_000L;
        CampaignResources afterOrder = active(baseSession).resources();
        assertThat(afterOrder.credits()).isEqualTo(startCredits - expectedCreditDebit);
        assertThat(afterOrder.detoxin()).isEqualTo(200_000 - (4 * 450 + 8 * 50 + 4 * 40 + 7_500));
        assertThat(afterOrder.energon()).isEqualTo(400_000 - (4 * 1_875 + 8 * 35 + 4 * 50 + 13_500));
        assertThat(afterOrder.kremir()).isEqualTo(100_000 - (4 * 406 + 8 * 16 + 4 * 60 + 2_056));
        assertThat(afterOrder.lepitium()).isEqualTo(200_000 - (4 * 454 + 8 * 15 + 4 * 50 + 8_000));
        assertThat(afterOrder.raenium()).isEqualTo(100_000 - (4 * 78 + 8 * 78 + 4 * 80 + 2_000));
        assertThat(afterOrder.texon()).isEqualTo(100_000 - (4 * 300 + 1_530));

        // Queued-but-incomplete Destroyer cannot be fitted into Strike before production finishes!
        submit(baseSession, new GameCommand.OpenShipInfo());
        submit(baseSession, new GameCommand.OpenGroupComposition(false));
        assertThat(submit(baseSession, new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.SPACE_SHIPS, 2, 1))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        // Advance 10 hours -> partial production in flight (1 laser & 1 missile done, hunters/destroyer partial).
        advanceHours(baseSession, 10);
        assertThat(active(baseSession).economy().homeItemStock().getOrDefault("laser-cannon", 0))
                .isOne();
        assertThat(active(baseSession).economy().homeItemStock().getOrDefault("missile", 0))
                .isOne();
        assertThat(active(baseSession).economy().homeItemStock().getOrDefault("hunter", 0))
                .isZero();
        assertThat(active(baseSession).economy().homeItemStock().getOrDefault("destroyer", 0))
                .isZero();

        // Save mid-production and fork into matched-seed reload vs uninterrupted reference.
        assertThat(submit(baseSession, new GameCommand.OpenCampaignDisk()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(baseSession, new GameCommand.RequestSave(3, "mid-production"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(baseSession, new GameCommand.OpenInfoBuy()).status()).isEqualTo(CommandStatus.APPLIED);
        long matchedSeed = baseSession.campaignDiagnostics().orElseThrow().randomState();

        var reloadCounter = new AtomicInteger();
        long[] loadSeeds = {matchedSeed, matchedSeed ^ 0x5555L};
        PlaySession matchedSession = PlaySession.forRandomTesting(
                catalogue, syntheticSeed, 202L, storage, () -> loadSeeds[reloadCounter.getAndIncrement()]);
        assertThat(submit(matchedSession, new GameCommand.OpenEntryDisk()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(matchedSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(matchedSession, new GameCommand.OpenInfoBuy()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(matchedSession.campaignDiagnostics().orElseThrow().gameplayDraws())
                .isZero();
        assertThat(active(matchedSession).economy().manufacturing())
                .isEqualTo(active(baseSession).economy().manufacturing());

        // Advance remaining 70 hours in both branches (80 total hours finishes all 4 Hunters, 8 Lasers, 4 Missiles,
        // and the 670-work Destroyer at rate 10).
        advanceHours(baseSession, 70);
        advanceHours(matchedSession, 70);
        assertThat(active(matchedSession).economy().homeItemStock())
                .isEqualTo(active(baseSession).economy().homeItemStock());
        assertThat(active(matchedSession).economy().homeItemStock().get("destroyer"))
                .isOne();
        assertThat(active(matchedSession).economy().homeItemStock().get("hunter"))
                .isEqualTo(4);
        assertThat(active(matchedSession).economy().homeItemStock().get("laser-cannon"))
                .isEqualTo(8);
        assertThat(active(matchedSession).economy().homeItemStock().get("missile"))
                .isEqualTo(4);

        // Fit completed Destroyer, Hunters, Lasers, and Missiles into surviving Strike, consuming stock once.
        submit(matchedSession, new GameCommand.OpenShipInfo());
        submit(matchedSession, new GameCommand.OpenGroupComposition(false));
        assertThat(submit(
                                matchedSession,
                                new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.SPACE_SHIPS, 0, 4))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                matchedSession,
                                new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.SPACE_SHIPS, 2, 1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                matchedSession,
                                new GameCommand.AdjustGroupAttachment("1", FleetEquipmentCategory.SPACE_SHIPS, 0, 0, 8))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                matchedSession,
                                new GameCommand.AdjustGroupAttachment("1", FleetEquipmentCategory.SPACE_SHIPS, 2, 2, 4))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(matchedSession).economy().homeItemStock().getOrDefault("destroyer", 0))
                .isZero();
        assertThat(submit(
                                matchedSession,
                                new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.SPACE_SHIPS, 2, 1))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);
        PlayerFleetView refitted = findFleet(active(matchedSession), "1");
        assertThat(findSlot(refitted, 0, 0).count()).isEqualTo(6);
        assertThat(findSlot(refitted, 0, 2).count()).isEqualTo(2);
    }

    @Test
    @DisplayName(
            "Reloading settled post-loss save directly to STAR_MAP preserves booked casualties without rescaling, completes paid retry against exact retained reduced defenders with Kall absent, rejects invalid END IDs, and lands Morgrul Force 1 onto Moon 1 only on winning END")
    void postLossDetachedReloadAndPaidRetryEngageRetainedMirachForcesRejectStaleEndAndHandOffToGroundAssignment() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var refSession = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                303L,
                storage);
        CampaignSnapshot base = seedManualSlot1(refSession, storage);
        NewGameSeed syntheticSeed = CoreTestCatalogues.seedFromSnapshot(catalogue, base);

        int[] ores = {500_000, 600_000, 200_000, 400_000, 200_000, 200_000};
        PlayerFleet strike = armyFleet(ArmyFleetSpec.builder("Strike", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(12, 24)
                .destroyers(5, 20)
                .troopers(12)
                .tanks(4)
                .build());
        CampaignSnapshot assaultReady = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(1_500_000L)
                .homeOres(ores)
                .spaceStationStock(1)
                .mirach3InfoLevel(45)
                .fighterGrade(2)
                .morgrulRelation(2)
                .kallRelation(6)
                .playerFleets(List.of(strike))
                .includeKallAtMirach3(true)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(refSession, storage, assaultReady);

        // Battle 1: offensive loss at mirach.p3 and matching END returning to STAR_MAP.
        submit(refSession, new GameCommand.OpenStarMap());
        submit(refSession, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
        stepUntilSpaceResult(refSession);
        SpaceCombatView.SpaceCombatResultView lossResult =
                active(refSession).economy().spaceCombat().result();
        assertThat(lossResult.playerWon()).isFalse();
        assertThat(submit(refSession, new GameCommand.EndSpaceBattle(lossResult.battleId(), lossResult.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.STAR_MAP);

        // Save settled post-loss state directly from STAR_MAP in Slot 2 and verify immediate STAR_MAP resume.
        assertThat(submit(refSession, new GameCommand.RequestSave(2, "settled-post-loss"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(refSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(storage.snapshotOf(new SaveSlot.ManualSlot(2)).orElseThrow().activeScreen())
                .isEqualTo("STAR_MAP");
        assertThat(active(refSession).economy().starMap().selectedSystemId()).isEqualTo("mirach");
        assertThat(active(refSession).economy().selectedBodyId()).isEqualTo(MIRACH_3);
        var postLossStrategic = refSession.campaignDiagnostics().orElseThrow().strategic();
        List<Integer> expectedMorgrul1 = foreignSpaceCounts(postLossStrategic, "morgrul", 1);
        List<Integer> expectedMirach3 = garrisonSpaceCounts(postLossStrategic, MIRACH_3);
        List<Integer> expectedMirach3M1 = garrisonSpaceCounts(postLossStrategic, MIRACH_3_M1);
        List<Integer> expectedMirach3Ground = garrisonGroundCounts(postLossStrategic, MIRACH_3);
        List<Integer> expectedMirach3M1Ground = garrisonGroundCounts(postLossStrategic, MIRACH_3_M1);

        // Reload on matched seed and fresh host seed; verify direct STAR_MAP restoration without OpenStarMap(),
        // zero rescaling, zero gameplay draws on load, and equal post-load state.
        long matchedSeed = refSession.campaignDiagnostics().orElseThrow().randomState();
        var entropyIdx = new AtomicInteger();
        long[] loadSeeds = {matchedSeed, 99_991L};
        PlaySession matchedSession = PlaySession.forRandomTesting(
                catalogue, syntheticSeed, 303L, storage, () -> loadSeeds[entropyIdx.getAndIncrement()]);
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

        PlaySession freshEntropySession = PlaySession.forRandomTesting(
                catalogue, syntheticSeed, 303L, storage, () -> loadSeeds[entropyIdx.getAndIncrement()]);
        submit(freshEntropySession, new GameCommand.OpenEntryDisk());
        assertThat(submit(freshEntropySession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(freshEntropySession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(freshEntropySession).economy().starMap().selectedSystemId())
                .isEqualTo("mirach");
        assertThat(active(freshEntropySession).economy().selectedBodyId()).isEqualTo(MIRACH_3);
        assertThat(freshEntropySession.campaignDiagnostics().orElseThrow().gameplayDraws())
                .isZero();
        assertThat(active(freshEntropySession).economy().fleets())
                .isEqualTo(active(matchedSession).economy().fleets());

        // Advance hourly flight directly from restored STAR_MAP across uninterrupted refSession and matched reload.
        advanceHours(refSession, 10);
        advanceHours(matchedSession, 10);
        assertThat(active(matchedSession).economy().fleets())
                .isEqualTo(active(refSession).economy().fleets());
        assertThat(matchedSession.campaignDiagnostics().orElseThrow().randomState())
                .isEqualTo(refSession.campaignDiagnostics().orElseThrow().randomState());

        // Finish recall + Kall Force 2 return to Phoenix 3.
        advanceHoursUntil(
                matchedSession,
                120,
                () -> findFleet(active(matchedSession), "1").status() == FleetStatus.ORBITING
                        && HOME.equals(findFleet(active(matchedSession), "1").targetBodyId())
                        && foreignForceActivity(
                                        matchedSession
                                                .campaignDiagnostics()
                                                .orElseThrow()
                                                .strategic(),
                                        "kall",
                                        2)
                                == ForeignForceActivity.STATIONED);

        // Dock recalled Strike, buy & build strong reinforcements, fit, launch, and return to mirach.p3.
        submit(matchedSession, new GameCommand.OpenShipInfo());
        submit(matchedSession, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
        submit(matchedSession, new GameCommand.SelectFleetGroup("1"));
        submit(matchedSession, new GameCommand.OpenFleetControl());
        assertThat(submit(matchedSession, new GameCommand.ToggleFleetLaunchOrDock("1"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        submit(matchedSession, new GameCommand.OpenInfoBuy());
        submitOrder(matchedSession, "starfighter", 20);
        submitOrder(matchedSession, "twin-laser-gun", 20);
        submitOrder(matchedSession, "missile", 60);
        submitOrder(matchedSession, "plasma-gun", 10);
        // Queue 1 Destroyer at a time (10 total across 67-hour cycles = 670h, finishing all queued hulls & weapons).
        for (int d = 0; d < 10; d++) {
            submit(matchedSession, new GameCommand.OpenInfoBuy());
            submitOrder(matchedSession, "destroyer", 1);
            advanceHours(matchedSession, 67);
        }

        submit(matchedSession, new GameCommand.OpenShipInfo());
        submit(matchedSession, new GameCommand.SelectFleetGroup("1"));
        submit(matchedSession, new GameCommand.OpenGroupComposition(false));
        assertThat(submit(
                                matchedSession,
                                new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.SPACE_SHIPS, 1, 20))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                matchedSession,
                                new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.SPACE_SHIPS, 2, 10))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                matchedSession,
                                new GameCommand.AdjustGroupAttachment(
                                        "1", FleetEquipmentCategory.SPACE_SHIPS, 1, 1, 20))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                matchedSession,
                                new GameCommand.AdjustGroupAttachment(
                                        "1", FleetEquipmentCategory.SPACE_SHIPS, 1, 2, 20))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                matchedSession,
                                new GameCommand.AdjustGroupAttachment(
                                        "1", FleetEquipmentCategory.SPACE_SHIPS, 2, 2, 40))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                matchedSession,
                                new GameCommand.AdjustGroupAttachment(
                                        "1", FleetEquipmentCategory.SPACE_SHIPS, 2, 3, 10))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        submit(matchedSession, new GameCommand.OpenFleetControl());
        assertThat(submit(matchedSession, new GameCommand.ToggleFleetLaunchOrDock("1"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(matchedSession, new GameCommand.OpenDestinationPicker())
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(matchedSession, new GameCommand.OrderFleetMove("1", MIRACH_3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        advanceHoursUntil(
                matchedSession,
                120,
                () -> findFleet(active(matchedSession), "1").status() == FleetStatus.ORBITING
                        && MIRACH_3.equals(
                                findFleet(active(matchedSession), "1").targetBodyId()));

        // Verify Kall Force 2 is stationed back at phoenix.p3 (not mirach.p3) and retained opponents match post-loss.
        var preRetryStrategic =
                matchedSession.campaignDiagnostics().orElseThrow().strategic();
        assertThat(foreignForceLocationId(preRetryStrategic, "kall", 2)).contains(PHOENIX_3);
        assertThat(foreignSpaceCounts(preRetryStrategic, "morgrul", 1)).isEqualTo(expectedMorgrul1);
        assertThat(garrisonSpaceCounts(preRetryStrategic, MIRACH_3)).isEqualTo(expectedMirach3);
        assertThat(garrisonSpaceCounts(preRetryStrategic, MIRACH_3_M1)).isEqualTo(expectedMirach3M1);

        // Battle 2: retry against retained reduced Mirach opponents (Kall absent).
        assertThat(submit(matchedSession, new GameCommand.OpenStarMap()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(matchedSession, new GameCommand.InitiateGroundAssault("1", MIRACH_3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        var retryEncounter = active(matchedSession).economy().spaceCombat().pendingEncounter();
        PlayerFleetView retryStrike = findFleet(active(matchedSession), "1");
        int retryStrikeShips = retryStrike.slots().stream()
                .filter(s -> s.row() == 0)
                .mapToInt(FleetSlotRowView::count)
                .sum();
        int retainedDefenders =
                expectedMorgrul1.stream().mapToInt(Integer::intValue).sum()
                        + expectedMirach3.stream().mapToInt(Integer::intValue).sum()
                        + expectedMirach3M1.stream().mapToInt(Integer::intValue).sum();
        assertThat(retryEncounter.attackerShipCount()).isEqualTo(retryStrikeShips);
        assertThat(retryEncounter.defenderShipCount()).isEqualTo(retainedDefenders);

        stepUntilSpaceResult(matchedSession);
        SpaceCombatView.SpaceCombatResultView retryResult =
                active(matchedSession).economy().spaceCombat().result();
        assertThat(retryResult.playerWon()).isTrue();
        assertThat(retryResult.groundHandoff()).isTrue();

        // Mismatched EndSpaceBattle IDs reject cleanly on battle-2 result without settling or altering state.
        assertThat(submit(
                                matchedSession,
                                new GameCommand.EndSpaceBattle(retryResult.battleId() + 1L, retryResult.resultId()))
                        .reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(submit(
                                matchedSession,
                                new GameCommand.EndSpaceBattle(retryResult.battleId(), retryResult.resultId() + 1L))
                        .reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);

        // Before winning END: Morgrul Force 1 is still active on Moon 1 (has not landed yet) and Mirach 3 is foreign.
        var beforeWinEnd = matchedSession.campaignDiagnostics().orElseThrow().strategic();
        assertThat(foreignForceActivity(beforeWinEnd, "morgrul", 1)).isEqualTo(ForeignForceActivity.STATIONED);
        int bookedMorgrul1SpaceAfterWin = foreignSpaceCounts(beforeWinEnd, "morgrul", 1).stream()
                .mapToInt(Integer::intValue)
                .sum();
        List<Integer> moon1BeforeWinEnd = garrisonSpaceCounts(beforeWinEnd, MIRACH_3_M1);
        assertThat(garrisonGroundCounts(beforeWinEnd, MIRACH_3)).isEqualTo(expectedMirach3Ground);
        assertThat(garrisonGroundCounts(beforeWinEnd, MIRACH_3_M1)).isEqualTo(expectedMirach3M1Ground);

        // Matching winning END lands Morgrul Force 1 onto Moon 1 (mirach.p3.m1, NOT mirach.p3 parent!) and opens
        // GROUND_ASSIGNMENT at mirach.p3 while mirach.p3 remains Morgrul-owned.
        CommandOutcome winEnd =
                submit(matchedSession, new GameCommand.EndSpaceBattle(retryResult.battleId(), retryResult.resultId()));
        assertThat(winEnd.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(winEnd.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
        var assign = active(winEnd).economy().groundCombat().pendingAssignment();
        assertThat(assign.active()).isTrue();
        assertThat(assign.playerAttack()).isTrue();
        assertThat(assign.battleBodyId()).isEqualTo(MIRACH_3);

        var afterWinEnd = matchedSession.campaignDiagnostics().orElseThrow().strategic();
        assertThat(foreignForceActivity(afterWinEnd, "morgrul", 1)).isEqualTo(ForeignForceActivity.DORMANT);
        // Moon 1 received Morgrul Force 1's surviving ships + 10 Troopers + 2 Tanks; parent mirach.p3 did not.
        assertThat(garrisonGroundCounts(afterWinEnd, MIRACH_3_M1))
                .containsExactly(
                        expectedMirach3M1Ground.get(0) + 10,
                        expectedMirach3M1Ground.get(1) + 2,
                        expectedMirach3M1Ground.get(2),
                        expectedMirach3M1Ground.get(3));
        assertThat(garrisonGroundCounts(afterWinEnd, MIRACH_3)).isEqualTo(expectedMirach3Ground);
        int moon1SpaceAfterWinEnd = garrisonSpaceCounts(afterWinEnd, MIRACH_3_M1).stream()
                .mapToInt(Integer::intValue)
                .sum();
        int moon1SpaceBeforeWinEnd =
                moon1BeforeWinEnd.stream().mapToInt(Integer::intValue).sum();
        assertThat(moon1SpaceAfterWinEnd).isEqualTo(moon1SpaceBeforeWinEnd + bookedMorgrul1SpaceAfterWin);
        assertThat(isOwnedByPlayer(afterWinEnd, MIRACH_3)).isFalse();
    }

    @Test
    @DisplayName(
            "Uninterrupted two-battle Mirach 3 assault monotonically increments battle/result IDs and rejects battle-1 END IDs during battle-2 result")
    void uninterruptedTwoBattleAssaultRejectsStaleBattleOneEndIdsDuringBattleTwoResult() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                404L,
                storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        PlayerFleet wave1Strike = armyFleet(ArmyFleetSpec.builder("Strike", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(12, 24)
                .destroyers(5, 20)
                .troopers(12)
                .tanks(4)
                .build());
        PlayerFleet wave2Reserve = armyFleet(ArmyFleetSpec.builder("Reserve", MIRACH_2)
                .status(FleetStatus.ORBITING)
                .hunters(40, 80)
                .destroyers(25, 100)
                .troopers(12)
                .tanks(4)
                .build());
        CampaignSnapshot snap = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(500_000L)
                .zeroHomeOres()
                .spaceStationStock(1)
                .mirach3InfoLevel(45)
                .fighterGrade(2)
                .morgrulRelation(2)
                .kallRelation(6)
                .playerFleets(List.of(wave1Strike, wave2Reserve))
                .includeKallAtMirach3(true)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(session, storage, snap);

        // Battle 1: offensive defeat and settle to STAR_MAP.
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilSpaceResult(session);
        SpaceCombatView.SpaceCombatResultView battle1 =
                active(session).economy().spaceCombat().result();
        assertThat(battle1.playerWon()).isFalse();
        assertThat(battle1.battleId()).isOne();
        assertThat(battle1.resultId()).isOne();
        assertThat(submit(session, new GameCommand.EndSpaceBattle(battle1.battleId(), battle1.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.STAR_MAP);

        // Move Reserve from mirach.p2 to mirach.p3 in the same uninterrupted session, then launch Battle 2.
        assertThat(submit(session, new GameCommand.OpenShipInfo()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.SelectFleetGroup("2")).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenFleetControl()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenDestinationPicker()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OrderFleetMove("2", MIRACH_3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        advanceHoursUntil(
                session,
                120,
                () -> findFleet(active(session), "2").status() == FleetStatus.ORBITING
                        && MIRACH_3.equals(findFleet(active(session), "2").targetBodyId()));

        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("2", MIRACH_3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilSpaceResult(session);
        SpaceCombatView.SpaceCombatResultView battle2 =
                active(session).economy().spaceCombat().result();
        assertThat(battle2.playerWon()).isTrue();
        assertThat(battle2.battleId()).isGreaterThan(battle1.battleId());
        assertThat(battle2.resultId()).isGreaterThan(battle1.resultId());

        // Stale battle-1 EndSpaceBattle IDs must reject during active battle-2 result without clearing or settling.
        assertThat(submit(session, new GameCommand.EndSpaceBattle(battle1.battleId(), battle1.resultId()))
                        .reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        assertThat(active(session).economy().spaceCombat().result().active()).isTrue();
        assertThat(submit(session, new GameCommand.EndSpaceBattle(battle2.battleId(), battle2.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
    }

    @Test
    @DisplayName(
            "Offensive Mirach 3 tactical retreat books single-pass recall via STAR_MAP and space-only attack [55] routes victory to COMMAND_ROOM vs defeat to STAR_MAP")
    void offensiveTacticalRetreatAndSpaceAttackOptionBRouting() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                505L,
                storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        // 1. Tactical [71] RetreatFromSpaceCombat: recall Strike + Moon 2 Carrier, keep Remote Carrier, return to
        // STAR_MAP.
        PlayerFleet strike = armyFleet(ArmyFleetSpec.builder("Strike", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(12, 24)
                .destroyers(5, 20)
                .troopers(12)
                .tanks(4)
                .build());
        PlayerFleet moon2Carrier = carrierFleet("Moon 2 Carrier", MIRACH_3_M2, 1);
        PlayerFleet remoteCarrier = carrierFleet("Remote Carrier", MIRACH_2_M1, 0);
        CampaignSnapshot retreatReady = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(400_000L)
                .zeroHomeOres()
                .spaceStationStock(1)
                .mirach3InfoLevel(45)
                .fighterGrade(2)
                .morgrulRelation(2)
                .kallRelation(6)
                .playerFleets(List.of(strike, moon2Carrier, remoteCarrier))
                .includeKallAtMirach3(true)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(session, storage, retreatReady);
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.SelectBody(MIRACH_3)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", MIRACH_3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.StepSpaceCombat(20)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);

        CommandOutcome retreated = submit(session, new GameCommand.RetreatFromSpaceCombat());
        assertThat(retreated.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(retreated.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        SpaceCombatView.SpaceCombatResultView retreatRes =
                active(retreated).economy().spaceCombat().result();
        assertThat(retreatRes.playerWon()).isFalse();
        assertThat(retreatRes.retreated()).isTrue();
        assertThat(retreatRes.groundHandoff()).isFalse();

        CommandOutcome retreatEnd =
                submit(session, new GameCommand.EndSpaceBattle(retreatRes.battleId(), retreatRes.resultId()));
        assertThat(retreatEnd.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(retreatEnd.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(retreatEnd).economy().starMap().selectedSystemId()).isEqualTo("mirach");
        assertThat(active(retreatEnd).economy().selectedBodyId()).isEqualTo(MIRACH_3);
        assertThat(findFleet(active(retreatEnd), "1").status()).isEqualTo(FleetStatus.APPROACHING_JUMP);
        assertThat(findFleet(active(retreatEnd), "1").targetBodyId()).isEqualTo(HOME);
        assertThat(findFleet(active(retreatEnd), "2").status()).isEqualTo(FleetStatus.APPROACHING_JUMP);
        assertThat(findFleet(active(retreatEnd), "2").targetBodyId()).isEqualTo(HOME);
        assertThat(findFleet(active(retreatEnd), "3").status()).isEqualTo(FleetStatus.ORBITING);
        assertThat(findFleet(active(retreatEnd), "3").targetBodyId()).isEqualTo(MIRACH_2_M1);
        var postRetreatStrategic = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(foreignForceActivity(postRetreatStrategic, "kall", 2)).isEqualTo(ForeignForceActivity.IN_TRANSIT);
        assertThat(foreignForceActivity(postRetreatStrategic, "morgrul", 1)).isEqualTo(ForeignForceActivity.STATIONED);

        // 2. Option B [55] InitiateSpaceAttack: defeat routes to STAR_MAP with recall; victory routes to COMMAND_ROOM.
        PlayerFleet weakSpaceOnly = armyFleet(ArmyFleetSpec.builder("Strike", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(6, 12)
                .destroyers(2, 8)
                .troopers(10)
                .tanks(4)
                .build());
        CampaignSnapshot spaceLossSnap = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(400_000L)
                .zeroHomeOres()
                .spaceStationStock(1)
                .mirach3InfoLevel(45)
                .fighterGrade(2)
                .morgrulRelation(2)
                .kallRelation(6)
                .playerFleets(List.of(weakSpaceOnly))
                .includeKallAtMirach3(false)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(session, storage, spaceLossSnap);
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateSpaceAttack(MIRACH_3, "morgrul", 1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilSpaceResult(session);
        SpaceCombatView.SpaceCombatResultView spaceLoss =
                active(session).economy().spaceCombat().result();
        assertThat(spaceLoss.playerWon()).isFalse();
        assertThat(spaceLoss.groundHandoff()).isFalse();
        CommandOutcome spaceLossEnd =
                submit(session, new GameCommand.EndSpaceBattle(spaceLoss.battleId(), spaceLoss.resultId()));
        assertThat(spaceLossEnd.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(spaceLossEnd).economy().starMap().selectedSystemId()).isEqualTo("mirach");
        assertThat(active(spaceLossEnd).economy().selectedBodyId()).isEqualTo(MIRACH_3);
        assertThat(findFleet(active(spaceLossEnd), "1").status()).isEqualTo(FleetStatus.APPROACHING_JUMP);

        PlayerFleet strongSpaceOnly = armyFleet(ArmyFleetSpec.builder("Strike", MIRACH_3)
                .status(FleetStatus.ORBITING)
                .hunters(40, 80)
                .destroyers(25, 100)
                .troopers(10)
                .tanks(4)
                .build());
        CampaignSnapshot spaceWinSnap = buildOffensiveMirachSnapshot(MirachSnapshotSpec.builder(base, catalogue)
                .credits(400_000L)
                .zeroHomeOres()
                .spaceStationStock(1)
                .mirach3InfoLevel(45)
                .fighterGrade(2)
                .morgrulRelation(2)
                .kallRelation(6)
                .playerFleets(List.of(strongSpaceOnly))
                .includeKallAtMirach3(false)
                .storyClocks(postWave3Clocks())
                .build());
        loadSlot1(session, storage, spaceWinSnap);
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateSpaceAttack(MIRACH_3, "morgrul", 1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilSpaceResult(session);
        SpaceCombatView.SpaceCombatResultView spaceWin =
                active(session).economy().spaceCombat().result();
        assertThat(spaceWin.playerWon()).isTrue();
        assertThat(spaceWin.groundHandoff()).isFalse();
        CommandOutcome spaceWinEnd =
                submit(session, new GameCommand.EndSpaceBattle(spaceWin.battleId(), spaceWin.resultId()));
        assertThat(spaceWinEnd.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(findFleet(active(spaceWinEnd), "1").status()).isEqualTo(FleetStatus.ORBITING);
        assertThat(findFleet(active(spaceWinEnd), "1").targetBodyId()).isEqualTo(MIRACH_3);
        var postSpaceWinStrategic = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(foreignForceActivity(postSpaceWinStrategic, "morgrul", 1)).isEqualTo(ForeignForceActivity.DORMANT);
    }

    private static void submitOrder(PlaySession session, String recipeId, int qty) {
        assertThat(submit(session, new GameCommand.OpenManufacturingEditor(recipeId))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdjustManufacturingQuantity(qty))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.ConfirmManufacturingOrder()).status())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static void stepUntilSpaceResult(PlaySession session) {
        for (int i = 0; i < 600; i++) {
            if (session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT) {
                return;
            }
            assertThat(submit(session, new GameCommand.StepSpaceCombat(40)).status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        throw new AssertionError("Space battle did not reach SPACE_COMBAT_RESULT");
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

    private static void advanceHoursUntil(PlaySession session, int maxHours, BooleanSupplier stopCondition) {
        for (int h = 0; h < maxHours; h++) {
            if (stopCondition.getAsBoolean()) {
                return;
            }
            advanceHours(session, 1);
        }
        assertThat(stopCondition.getAsBoolean())
                .as("Condition not met within %d hours", maxHours)
                .isTrue();
    }

    private static PlayerFleetView findFleet(CampaignView.Active active, String fleetId) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> f.id().equals(fleetId))
                .findFirst()
                .orElseThrow();
    }

    private static FleetSlotRowView findSlot(PlayerFleetView fleet, int row, int slotIndex) {
        return fleet.slots().stream()
                .filter(s -> s.row() == row && s.slotIndex() == slotIndex)
                .findFirst()
                .orElseThrow();
    }

    private static StoryClockState postWave3Clocks() {
        return StoryClockState.builder()
                .jaanosianMeeting1Done(true)
                .jaanosianMeeting2Done(true)
                .jaanosianSosDone(true)
                .jaanosianFallDone(true)
                .morgrulAttack1Done(true)
                .morgrulAttack2Done(true)
                .morgrulAttack3Done(true)
                .firstBattleWon(true)
                .morgrulAttack3Won(true)
                .build();
    }

    private static CampaignSnapshot seedManualSlot1(PlaySession session, SnapshotSaveStorage storage) {
        assertThat(submit(session, new GameCommand.OpenNewGameSetup()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdvanceFromNewGameSetup()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestSave(1, "seed")).status())
                .isEqualTo(CommandStatus.APPLIED);
        return storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
    }

    private static void loadSlot1(PlaySession session, SaveStorage storage, CampaignSnapshot snapshot) {
        storage.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, snapshot);
        if (session.projection().activeScreen() != NavigationScreen.CAMPAIGN_DISK) {
            assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        assertThat(submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static CampaignView.Active active(CommandOutcome outcome) {
        return (CampaignView.Active) outcome.projection().campaign();
    }

    private static String noticeIdOf(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.StoryMessageLine line -> line.noticeId();
            case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
            case PendingNoticeView.ResearchCompleted rc -> rc.noticeId();
            case PendingNoticeView.ResearchAdvisory ra -> ra.noticeId();
            case PendingNoticeView.IdeaReady ir -> ir.noticeId();
            case PendingNoticeView.FirstContact fc -> fc.noticeId();
            case PendingNoticeView.CourseCompleted cc -> cc.noticeId();
            case PendingNoticeView.CivilNotice cn -> cn.noticeId();
            case PendingNoticeView.LocalJobReturned lj -> lj.noticeId();
            case PendingNoticeView.ColonyFounded cf -> cf.noticeId();
            case PendingNoticeView.ReconNotice rn -> rn.noticeId();
            case PendingNoticeView.MoonExploration me -> me.noticeId();
            case PendingNoticeView.SatelliteTheft st -> st.noticeId();
            case PendingNoticeView.DiscoveryPrompt dp -> dp.noticeId();
            case PendingNoticeView.None _ -> throw new AssertionError("Expected notice");
        };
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

    private static final class MirachSnapshotSpec {
        private final CampaignSnapshot base;
        private final DefinitionCatalogue catalogue;
        private long credits;
        private OreAmounts homeOres = OreAmounts.ZERO;
        private int spaceStationStock;
        private int mirach3InfoLevel;
        private int fighterGrade;
        private int morgrulRelation;
        private int kallRelation;
        private List<PlayerFleet> playerFleets = List.of();
        private boolean includeKallAtMirach3;
        private StoryClockState storyClocks = StoryClockState.empty();

        private MirachSnapshotSpec(CampaignSnapshot base, DefinitionCatalogue catalogue) {
            this.base = base;
            this.catalogue = catalogue;
        }

        static MirachSnapshotSpec builder(CampaignSnapshot base, DefinitionCatalogue catalogue) {
            return new MirachSnapshotSpec(base, catalogue);
        }

        MirachSnapshotSpec credits(long credits) {
            this.credits = credits;
            return this;
        }

        MirachSnapshotSpec zeroHomeOres() {
            this.homeOres = OreAmounts.ZERO;
            return this;
        }

        MirachSnapshotSpec homeOres(int[] ores) {
            this.homeOres = new OreAmounts(ores[0], ores[1], ores[2], ores[3], ores[4], ores[5]);
            return this;
        }

        MirachSnapshotSpec homeOres(int d, int e, int k, int l, int r, int t) {
            this.homeOres = new OreAmounts(d, e, k, l, r, t);
            return this;
        }

        MirachSnapshotSpec spaceStationStock(int stock) {
            this.spaceStationStock = stock;
            return this;
        }

        MirachSnapshotSpec mirach3InfoLevel(int level) {
            this.mirach3InfoLevel = level;
            return this;
        }

        MirachSnapshotSpec fighterGrade(int grade) {
            this.fighterGrade = grade;
            return this;
        }

        MirachSnapshotSpec morgrulRelation(int rel) {
            this.morgrulRelation = rel;
            return this;
        }

        MirachSnapshotSpec kallRelation(int rel) {
            this.kallRelation = rel;
            return this;
        }

        MirachSnapshotSpec playerFleets(List<PlayerFleet> fleets) {
            this.playerFleets = fleets;
            return this;
        }

        MirachSnapshotSpec includeKallAtMirach3(boolean include) {
            this.includeKallAtMirach3 = include;
            return this;
        }

        MirachSnapshotSpec storyClocks(StoryClockState clocks) {
            this.storyClocks = clocks;
            return this;
        }

        MirachSnapshotSpec build() {
            return this;
        }
    }

    private static CampaignSnapshot buildOffensiveMirachSnapshot(MirachSnapshotSpec spec) {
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
                                    "morgrul",
                                    toRelation(spec.morgrulRelation),
                                    "kall",
                                    toRelation(spec.kallRelation),
                                    "phelonian",
                                    FactionRelation.NEUTRAL),
                            Map.of(
                                    "jaanosian",
                                    "",
                                    "morgrul",
                                    MIRACH_3_M1,
                                    "kall",
                                    PHOENIX_3,
                                    "phelonian",
                                    "phoenix.p5"))
                    .setPlayerHolding(HOME, true)
                    .setForeignHolding(MIRACH_3, "morgrul", true)
                    .setForeignHolding(MIRACH_3_M1, "morgrul", false)
                    .setForeignHolding(PHOENIX_1, "morgrul", false)
                    .setForeignHolding("phoenix.p5", "phelonian", true)
                    .upsertLocalForce(HOME, Map.of(UnitClass.TROOPER, 20, UnitClass.BATTLE_TANK, 10), 10)
                    .upsertGarrison(
                            MIRACH_3,
                            Map.of(
                                    UnitClass.HUNTER, 10,
                                    UnitClass.STARFIGHTER, 10,
                                    UnitClass.DESTROYER, 3,
                                    UnitClass.TROOPER, 61,
                                    UnitClass.BATTLE_TANK, 40))
                    .upsertGarrison(
                            MIRACH_3_M1,
                            Map.of(
                                    UnitClass.HUNTER, 10,
                                    UnitClass.STARFIGHTER, 8,
                                    UnitClass.TROOPER, 20,
                                    UnitClass.BATTLE_TANK, 5))
                    .upsertGarrison(
                            PHOENIX_1,
                            Map.of(
                                    UnitClass.HUNTER, 5,
                                    UnitClass.STARFIGHTER, 5,
                                    UnitClass.TROOPER, 12,
                                    UnitClass.BATTLE_TANK, 4))
                    .upsertForeignForce(
                            "1",
                            "morgrul",
                            MIRACH_3_M1,
                            ForeignForceMission.ASSAULT,
                            ForeignForceMission.NONE,
                            ForeignForceActivity.STATIONED,
                            0,
                            0,
                            Map.of(
                                    UnitClass.HUNTER, 14,
                                    UnitClass.STARFIGHTER, 5,
                                    UnitClass.DESTROYER, 2,
                                    UnitClass.TROOPER, 10,
                                    UnitClass.BATTLE_TANK, 2))
                    .addDormantForeignForce(
                            "2",
                            "morgrul",
                            Map.of(
                                    UnitClass.HUNTER, 90,
                                    UnitClass.STARFIGHTER, 90,
                                    UnitClass.DESTROYER, 8,
                                    UnitClass.CRUISER, 1,
                                    UnitClass.TROOPER, 70,
                                    UnitClass.BATTLE_TANK, 50,
                                    UnitClass.AIRCRAFT, 20))
                    .upsertForeignForce(
                            "1",
                            "kall",
                            PHOENIX_3,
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
                        "kall",
                        MIRACH_3,
                        ForeignForceMission.ASSAULT,
                        ForeignForceMission.NONE,
                        ForeignForceActivity.STATIONED,
                        0,
                        0,
                        Map.of(
                                UnitClass.HUNTER, 15,
                                UnitClass.STARFIGHTER, 10,
                                UnitClass.TROOPER, 10,
                                UnitClass.BATTLE_TANK, 35));
            }
            f.replacePlayerFleets(spec.playerFleets);
            f.markInventionsDone(spec.catalogue.inventions().stream()
                    .map(inv -> inv.id().value())
                    .toList());
            var items = new LinkedHashMap<String, Integer>();
            if (spec.spaceStationStock > 0) {
                items.put("space-station", spec.spaceStationStock);
            }
            f.editOpeningRecords(rec -> {
                var avail = new EnumMap<LocalActor, Integer>(LocalActor.class);
                avail.putAll(SpaceLocalState.initial().availabilityMap());
                avail.put(LocalActor.SPY, 2);
                return rec.toBuilder().items(items).localAvailability(avail).build();
            });
            if (spec.base.strategic().records().colonies().stream().noneMatch(c -> "amnesty.p5".equals(c.body()))) {
                f.setColonyRecord(HOME, true, 10_000, 40, 3, 50.0, ColonyHazardState.NONE, 0);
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
                } else if (Set.of(MIRACH_2, MIRACH_2_M1, MIRACH_3_M1, MIRACH_3_M2, PHOENIX_1, PHOENIX_3, "phoenix.p5")
                        .contains(k)) {
                    f.setBodyKnowledge(k, true, 45, false);
                } else if (Set.of("amnesty", "phoenix", "mirach")
                        .contains(bd.location().system().value())) {
                    f.setBodyKnowledge(k, false, 0, false);
                }
            }
            f.appointRole(StaffRole.PILOT, "jack-benson", 15)
                    .appointRole(StaffRole.BUILDER, "elanor-brady", 15)
                    .appointRole(
                            StaffRole.FIGHTER,
                            spec.fighterGrade >= 2 ? "kyle-douglas" : "michael-james",
                            spec.fighterGrade >= 2 ? 25 : 10)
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

    private static PlayerFleet carrierFleet(String name, String bodyId, int spySatellites) {
        return CoreForceBuilders.carrierFleet(name, FleetStatus.ORBITING, bodyId, 0, spySatellites, 0, 0);
    }

    private static PlayerFleet tradeFleet(String name, String bodyId) {
        return CoreForceBuilders.fleet(
                name, FleetKind.TRADE, FleetStatus.ORBITING, bodyId, 0, 0, 0, Map.of(UnitClass.HUNTER, 1), Map.of());
    }

    private static ForeignForceActivity foreignForceActivity(
            StrategicState strategic, String factionId, long forceNumber) {
        return strategic.forces().foreignForces().stream()
                .filter(e -> factionId.equals(e.id().ownerScope()) && e.id().sequence() == forceNumber)
                .map(e -> e.value().activity())
                .findFirst()
                .orElseThrow();
    }

    private static Optional<String> foreignForceLocationId(
            StrategicState strategic, String factionId, long forceNumber) {
        return strategic.forces().foreignForces().stream()
                .filter(e -> factionId.equals(e.id().ownerScope()) && e.id().sequence() == forceNumber)
                .flatMap(e -> e.value().location().stream())
                .map(loc -> loc.taggedKey())
                .findFirst();
    }

    private static boolean isOwnedByPlayer(StrategicState strategic, String bodyId) {
        return strategic.politics().ownership().stream()
                .anyMatch(h -> bodyId.equals(h.body().taggedKey()) && h.owner() instanceof Politics.Player);
    }

    private static List<Integer> garrisonSpaceCounts(StrategicState strategic, String bodyId) {
        return strategic.forces().garrisons().stream()
                .filter(g -> bodyId.equals(g.body().taggedKey()))
                .findFirst()
                .map(g -> List.of(
                        g.units().counts().getOrDefault(UnitClass.HUNTER, 0),
                        g.units().counts().getOrDefault(UnitClass.STARFIGHTER, 0),
                        g.units().counts().getOrDefault(UnitClass.DESTROYER, 0),
                        g.units().counts().getOrDefault(UnitClass.CRUISER, 0)))
                .orElse(List.of(0, 0, 0, 0));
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

    private static List<Integer> foreignSpaceCounts(StrategicState strategic, String factionId, long forceNumber) {
        return strategic.forces().foreignForces().stream()
                .filter(e -> factionId.equals(e.id().ownerScope()) && e.id().sequence() == forceNumber)
                .findFirst()
                .map(e -> List.of(
                        e.value().units().counts().getOrDefault(UnitClass.HUNTER, 0),
                        e.value().units().counts().getOrDefault(UnitClass.STARFIGHTER, 0),
                        e.value().units().counts().getOrDefault(UnitClass.DESTROYER, 0),
                        e.value().units().counts().getOrDefault(UnitClass.CRUISER, 0)))
                .orElseThrow();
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
