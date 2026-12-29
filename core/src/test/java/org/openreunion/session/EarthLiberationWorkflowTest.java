package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.StaffRole;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.KeyboardCommandTranslator;
import org.openreunion.session.command.KeyboardCommandTranslator.KeyAction;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.GroundCombatView;
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.testing.CoreForceBuilders;
import org.openreunion.testing.CoreLateCampaignFixtures;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class EarthLiberationWorkflowTest {
    private static final String HOME = "amnesty.p5";
    private static final String SUN = "sun";
    private static final String EARTH = "sun.p3";
    private static final String EARTH_MOON = "sun.p3.m1";
    private static final String EARTHLING = "earthling";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Earth offensive space loss books losses once, rejects mismatched END, returns to STAR_MAP sending fleet home with ground troops intact, and refuses ground assignment")
    void earthOffensiveSpaceLossBooksOnceReturnsToStarMapSendsFleetHomeAndRefusesGroundAssignment() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        PlayerFleet weakStrike = armyFleet("Vanguard", EARTH, FleetStatus.ORBITING, 2, 1, 10, 4, false);
        CampaignSnapshot base = CoreLateCampaignFixtures.buildSolAssaultSnapshot(
                catalogue,
                400_000L,
                OreAmounts.ZERO,
                List.of(weakStrike),
                defaultEarthGarrison(),
                List.of(),
                false,
                10);
        NewGameSeed seed = CoreTestCatalogues.seedFromSnapshot(catalogue, base);
        var session = PlaySession.forRandomTesting(catalogue, seed, 501L, storage, () -> 601L);
        loadSlot1(session, storage, base);

        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).economy().terminalOutcome()).isEqualTo(new TerminalOutcome.None());
        CommandOutcome entered = submit(session, new GameCommand.InitiateGroundAssault("1", EARTH));
        assertThat(entered.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(entered.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);

        stepUntilSpaceResult(session);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        SpaceCombatView.SpaceCombatResultView result =
                active(session).economy().spaceCombat().result();
        assertThat(result.active()).isTrue();
        assertThat(result.playerWon()).isFalse();
        assertThat(result.groundHandoff()).isFalse();

        // Repeated projection reads consume zero draws and leave booked hulls intact.
        var bookedDiag = session.campaignDiagnostics().orElseThrow();
        long drawsAtResult = bookedDiag.gameplayDraws();
        PlayerFleetView bookedFleet = findFleet(active(session), "1");
        int bookedHunters = findSlot(bookedFleet, 0, 0).count();
        assertThat(bookedHunters).isLessThan(2);
        assertThat(session.gateway().readProjection()).isEqualTo(session.projection());
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isEqualTo(drawsAtResult);
        assertThat(active(session).economy().groundCombat().pendingAssignment().active())
                .isFalse();

        // Mismatched END identity is rejected without leaving SPACE_COMBAT_RESULT.
        CommandOutcome mismatched =
                submit(session, new GameCommand.EndSpaceBattle(result.battleId() + 99L, result.resultId()));
        assertThat(mismatched.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(mismatched.reason()).isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);

        // Matching END returns to STAR_MAP focused on sun/sun.p3, retreats fleet towards Home, and retains ground
        // troops.
        CommandOutcome ended = submit(session, new GameCommand.EndSpaceBattle(result.battleId(), result.resultId()));
        assertThat(ended.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(ended.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(ended).economy().starMap().selectedSystemId()).isEqualTo(SUN);
        assertThat(active(ended).economy().selectedBodyId()).isEqualTo(EARTH);
        assertThat(active(ended).economy().groundCombat().pendingAssignment().active())
                .isFalse();
        assertThat(active(ended).economy().terminalOutcome()).isEqualTo(new TerminalOutcome.None());
        assertThat(active(ended).storyGrade()).isEqualTo(6);

        PlayerFleetView retreating = findFleet(active(ended), "1");
        assertThat(retreating.status()).isEqualTo(FleetStatus.APPROACHING_JUMP);
        assertThat(retreating.targetBodyId()).isEqualTo(HOME);
        assertThat(findSlot(retreating, 1, 0).count()).isEqualTo(10);
        assertThat(findSlot(retreating, 1, 1).count()).isEqualTo(4);

        var postPol = session.campaignDiagnostics().orElseThrow().strategic().politics();
        assertThat(foreignOwnerId(postPol, EARTH)).contains(EARTHLING);
        assertThat(isBodyPrincipal(postPol, EARTH)).isTrue();
        assertThat(earthlingFaction(postPol).alive()).isTrue();

        // Duplicate END is rejected.
        assertThat(submit(session, new GameCommand.EndSpaceBattle(result.battleId(), result.resultId()))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);
    }

    @Test
    @DisplayName("Earth offensive space victory books both sides once, rejects stale END, and opens GROUND_ASSIGNMENT")
    void earthOffensiveSpaceWinBooksBothSidesOnceAndOpensGroundAssignment() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        PlayerFleet strongStrike = armyFleet("Armada", EARTH, FleetStatus.ORBITING, 40, 20, 20, 10, false);
        CampaignSnapshot base = CoreLateCampaignFixtures.buildSolAssaultSnapshot(
                catalogue,
                400_000L,
                OreAmounts.ZERO,
                List.of(strongStrike),
                defaultEarthGarrison(),
                List.of(),
                false,
                10);
        NewGameSeed seed = CoreTestCatalogues.seedFromSnapshot(catalogue, base);
        var session = PlaySession.forRandomTesting(catalogue, seed, 502L, storage, () -> 602L);
        loadSlot1(session, storage, base);

        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", EARTH))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilSpaceResult(session);

        SpaceCombatView.SpaceCombatResultView result =
                active(session).economy().spaceCombat().result();
        assertThat(result.active()).isTrue();
        assertThat(result.playerWon()).isTrue();
        assertThat(result.groundHandoff()).isTrue();

        // Enemy losses already booked before result display (with at least 1/5 space hull recovery); repeated reads
        // add zero draws.
        var bookedDiag = session.campaignDiagnostics().orElseThrow();
        long drawsAtResult = bookedDiag.gameplayDraws();
        assertThat(garrisonSpaceCounts(bookedDiag.strategic(), EARTH)).containsExactly(4, 4, 0, 0);
        assertThat(session.gateway().readProjection()).isEqualTo(session.projection());
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isEqualTo(drawsAtResult);

        assertThat(submit(session, new GameCommand.EndSpaceBattle(result.battleId() + 1L, result.resultId()))
                        .reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);

        CommandOutcome ended = submit(session, new GameCommand.EndSpaceBattle(result.battleId(), result.resultId()));
        assertThat(ended.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(ended.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
        assertThat(active(ended).economy().groundCombat().pendingAssignment().active())
                .isTrue();
        assertThat(active(ended).economy().groundCombat().pendingAssignment().playerAttack())
                .isTrue();
        assertThat(active(ended).economy().terminalOutcome()).isEqualTo(new TerminalOutcome.None());
    }

    @Test
    @DisplayName(
            "Earth losing ground assault books reduced garrison and foreign force separately, defers save until END, persists reduced defenders across reload, enforces paid replacement gates, and retries against exact retained defenders")
    void earthLosingGroundAssaultDefersSavePersistsReducedDefendersAcrossReloadAndSupportsPaidRetry() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();

        // Arm Fleet 1 with strong space escort + probing ground wave (8 Troopers, 4 Tanks with Plasma Guns).
        PlayerFleet probingStrike = armyFleet("Probe", EARTH, FleetStatus.ORBITING, 40, 20, 8, 4, true);
        Garrison earthGarrison = earthGarrison(0, 0, 30, 20);
        UnitCounts earthlingGroundForce = earthlingGroundCounts(30, 20);
        CampaignSnapshot base = CoreLateCampaignFixtures.buildSolAssaultSnapshot(
                catalogue,
                590_000L,
                uniformOres(250_000),
                List.of(probingStrike),
                earthGarrison,
                List.of(earthlingGroundForce),
                true,
                100);
        NewGameSeed seed = CoreTestCatalogues.seedFromSnapshot(catalogue, base);
        var session = PlaySession.forRandomTesting(catalogue, seed, 503L, storage, () -> 603L);
        loadSlot1(session, storage, base);

        // Win Earth space battle to reach GROUND_ASSIGNMENT.
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", EARTH))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilSpaceResult(session);
        SpaceCombatView.SpaceCombatResultView sp =
                active(session).economy().spaceCombat().result();
        assertThat(sp.playerWon()).isTrue();
        assertThat(submit(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);

        // Ground assignment draws from attacking army's actual inventory; save defers across ground screens.
        GroundCombatView.PendingGroundAssignmentView assign =
                active(session).economy().groundCombat().pendingAssignment();
        assertThat(attackerTotals(assign)).containsExactly(8, 4, 0, 0);
        assertThat(defenderTotals(assign)).containsExactly(60, 40, 0, 0);
        assertThat(submit(session, new GameCommand.RequestSave(2, "defer-ground"))
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();

        assertThat(submit(session, new GameCommand.StartGroundBattle()).status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilGroundResult(session);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);

        GroundCombatView.GroundCombatResultView gr =
                active(session).economy().groundCombat().result();
        assertThat(gr.playerWon()).isFalse();
        assertThat(gr.hostileLosses().get(0) + gr.hostileLosses().get(1)).isGreaterThan(0);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();

        // Repeated projection polls on GROUND_COMBAT_RESULT add zero draws and zero additional bookings.
        var bookedDiag = session.campaignDiagnostics().orElseThrow();
        long drawsAtGroundResult = bookedDiag.gameplayDraws();
        assertThat(session.gateway().readProjection()).isEqualTo(session.projection());
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isEqualTo(drawsAtGroundResult);

        // Verify defender reductions persist separately on sun.p3 garrison and Earthling local foreign force.
        int expectedSurvTroopers = 60 - gr.hostileLosses().get(0);
        int expectedSurvTanks = 40 - gr.hostileLosses().get(1);
        List<Integer> expectedGarrison = garrisonGroundCounts(bookedDiag.strategic(), EARTH);
        List<Integer> expectedForeign = earthlingForeignGroundCounts(bookedDiag.strategic(), 6);
        assertThat(expectedGarrison.get(0)).isEqualTo((30 * expectedSurvTroopers) / 60);
        assertThat(expectedGarrison.get(1)).isEqualTo((20 * expectedSurvTanks) / 40);
        assertThat(expectedForeign.get(0)).isEqualTo((30 * expectedSurvTroopers) / 60);
        assertThat(expectedForeign.get(1)).isEqualTo((20 * expectedSurvTanks) / 40);

        // Losing EndGroundBattle settles to STAR_MAP, flushes deferred Slot 2 save, preserves Earthling ownership,
        // stage 6, and orbiting fleet.
        CommandOutcome endLoss = submit(session, new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()));
        assertThat(endLoss.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(endLoss.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(endLoss.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isTrue();
        assertThat(active(endLoss).storyGrade()).isEqualTo(6);
        assertThat(active(endLoss).economy().terminalOutcome()).isEqualTo(new TerminalOutcome.None());
        assertThat(findFleet(active(endLoss), "1").status()).isEqualTo(FleetStatus.ORBITING);
        assertThat(findFleet(active(endLoss), "1").targetBodyId()).isEqualTo(EARTH);
        assertThat(findSlot(findFleet(active(endLoss), "1"), 1, 0).count()).isZero();
        assertThat(findSlot(findFleet(active(endLoss), "1"), 1, 1).count()).isZero();

        var postLossPol =
                session.campaignDiagnostics().orElseThrow().strategic().politics();
        assertThat(foreignOwnerId(postLossPol, EARTH)).contains(EARTHLING);
        assertThat(isBodyPrincipal(postLossPol, EARTH)).isTrue();
        assertThat(earthlingFaction(postLossPol).alive()).isTrue();
        assertThat(earthlingFaction(postLossPol).relation()).isEqualTo(FactionRelation.HOSTILE);

        // Reload post-loss save into fresh session and verify exact retained defenders (no reset on reload).
        var reloaded = PlaySession.forRandomTesting(catalogue, seed, 504L, storage, () -> 604L);
        loadSlot1WithSnapshot(reloaded, SaveSlot.ManualSlot.MIN_SLOT + 1);
        assertThat(reloaded.campaignDiagnostics().orElseThrow().gameplayDraws()).isZero();
        var reloadedDiag = reloaded.campaignDiagnostics().orElseThrow().strategic();
        assertThat(garrisonGroundCounts(reloadedDiag, EARTH)).isEqualTo(expectedGarrison);
        assertThat(earthlingForeignGroundCounts(reloadedDiag, 6)).isEqualTo(expectedForeign);
        assertThat(active(reloaded).storyGrade()).isEqualTo(6);

        // Move Fleet 1 back to Home and dock for paid replacement manufacturing + fitting.
        assertThat(submit(reloaded, new GameCommand.OpenFleetControl()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.OpenDestinationPicker()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.OrderFleetMove("1", HOME)).status())
                .isEqualTo(CommandStatus.APPLIED);
        advanceHoursUntil(
                reloaded,
                300,
                () -> findFleet(active(reloaded), "1").status() == FleetStatus.ORBITING
                        && HOME.equals(findFleet(active(reloaded), "1").targetBodyId()));
        assertThat(submit(reloaded, new GameCommand.OpenFleetControl()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.ToggleFleetLaunchOrDock("1"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(findFleet(active(reloaded), "1").status()).isEqualTo(FleetStatus.DOCKED);

        // Unaffordable manufacturing order cannot exceed affordable quantity and debits nothing when unconfirmed.
        assertThat(submit(reloaded, new GameCommand.OpenInfoBuy()).status()).isEqualTo(CommandStatus.APPLIED);
        long creditsBefore = active(reloaded).resources().credits();
        long detoxinBefore = active(reloaded).resources().detoxin();
        assertThat(submit(reloaded, new GameCommand.OpenManufacturingEditor("battle-tank"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.AdjustManufacturingQuantity(1_000))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        var cappedEditor = (ManufacturingView.ActiveManufacturingEditorView.Open)
                active(reloaded).economy().manufacturing().editor();
        assertThat(cappedEditor.creditsExceededOnLastAdjust()).isTrue();
        assertThat(cappedEditor.stagedQuantity()).isLessThan(1_000);
        assertThat(submit(reloaded, new GameCommand.CancelManufacturingOrder()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(reloaded).resources().credits()).isEqualTo(creditsBefore);
        assertThat(active(reloaded).resources().detoxin()).isEqualTo(detoxinBefore);

        // Order affordable replacement Cruiser, Tanks, Troopers, and Plasma Guns, then verify zero-affordable Destroyer
        // order clamps to 0 with zero debit/queue.
        submitOrder(reloaded, "battle-tank", 20);
        submitOrder(reloaded, "trooper", 10);
        submitOrder(reloaded, "plasma-gun", 15);
        submitOrder(reloaded, "cruiser", 1);
        long expectedSpent = 20L * 6_000L + 10L * 4_500L + 15L * 5_000L + 340_000L;
        long creditsAfterOrders = creditsBefore - expectedSpent;
        assertThat(active(reloaded).resources().credits()).isEqualTo(creditsAfterOrders);
        assertThat(creditsAfterOrders).isLessThan(38_000L);

        assertThat(submit(reloaded, new GameCommand.OpenManufacturingEditor("destroyer"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.AdjustManufacturingQuantity(1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        var unaffordableDestroyer = (ManufacturingView.ActiveManufacturingEditorView.Open)
                active(reloaded).economy().manufacturing().editor();
        assertThat(unaffordableDestroyer.maxQuantity()).isZero();
        assertThat(unaffordableDestroyer.stagedQuantity()).isZero();
        assertThat(unaffordableDestroyer.creditsExceededOnLastAdjust()).isTrue();
        assertThat(submit(reloaded, new GameCommand.ConfirmManufacturingOrder()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(reloaded).resources().credits()).isEqualTo(creditsAfterOrders);
        assertThat(active(reloaded).economy().manufacturing().entries().stream()
                        .filter(e -> "destroyer".equals(e.recipeId()))
                        .findFirst()
                        .orElseThrow()
                        .queue())
                .isZero();

        advanceHoursUntil(
                reloaded,
                500,
                () -> active(reloaded).economy().homeItemStock().getOrDefault("cruiser", 0) >= 1
                        && active(reloaded).economy().homeItemStock().getOrDefault("battle-tank", 0) >= 20
                        && active(reloaded).economy().homeItemStock().getOrDefault("trooper", 0) >= 10
                        && active(reloaded).economy().homeItemStock().getOrDefault("plasma-gun", 0) >= 15);

        // Fit finished replacement ship/troops/weapons into legal rated capacity and verify over-capacity rejection.
        assertThat(submit(reloaded, new GameCommand.OpenShipInfo()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.OpenGroupComposition(false)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.SPACE_SHIPS, 3, 1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.GROUND_UNITS, 1, 20))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.GROUND_UNITS, 0, 10))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                reloaded,
                                new GameCommand.AdjustGroupAttachment("1", FleetEquipmentCategory.SPACE_SHIPS, 3, 3, 3))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(
                                reloaded,
                                new GameCommand.AdjustGroupAttachment("1", FleetEquipmentCategory.SPACE_SHIPS, 3, 3, 1))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        // Launch and fly back to sun.p3 -> verify retry assignment sees exact retained reduced defenders!
        assertThat(submit(reloaded, new GameCommand.OpenFleetControl()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.ToggleFleetLaunchOrDock("1"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.OpenDestinationPicker()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.OrderFleetMove("1", EARTH)).status())
                .isEqualTo(CommandStatus.APPLIED);
        advanceHoursUntil(
                reloaded,
                300,
                () -> findFleet(active(reloaded), "1").status() == FleetStatus.ORBITING
                        && EARTH.equals(findFleet(active(reloaded), "1").targetBodyId()));

        assertThat(submit(reloaded, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(reloaded, new GameCommand.InitiateGroundAssault("1", EARTH))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilSpaceResult(reloaded);
        SpaceCombatView.SpaceCombatResultView retrySp =
                active(reloaded).economy().spaceCombat().result();
        assertThat(retrySp.playerWon()).isTrue();
        assertThat(submit(reloaded, new GameCommand.EndSpaceBattle(retrySp.battleId(), retrySp.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);

        GroundCombatView.PendingGroundAssignmentView retryAssign =
                active(reloaded).economy().groundCombat().pendingAssignment();
        assertThat(defenderTotals(retryAssign))
                .containsExactly(
                        expectedGarrison.get(0) + expectedForeign.get(0),
                        expectedGarrison.get(1) + expectedForeign.get(1),
                        0,
                        0);
    }

    @Test
    @DisplayName(
            "Winning Earth ground END emits FACTION_ELIMINATED while keeping Earthling ownership until ACK, and ACK eliminates Earthlings, founds non-principal Earth colony with surviving fleet troopers, retains storyGrade 6, fails deferred save, and enters VICTORY_ENDING")
    void earthGroundVictoryDefersEliminationAndClaimUntilNoticeAckAndCommitsVictoryEnding() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        PlayerFleet strike = armyFleet("Liberator", EARTH, FleetStatus.ORBITING, 40, 20, 60, 40, true);
        Garrison weakEarthGarrison = earthGarrison(0, 0, 2, 0);
        CampaignSnapshot base = CoreLateCampaignFixtures.buildSolAssaultSnapshot(
                catalogue, 400_000L, OreAmounts.ZERO, List.of(strike), weakEarthGarrison, List.of(), false, 10);
        NewGameSeed seed = CoreTestCatalogues.seedFromSnapshot(catalogue, base);
        var session = PlaySession.forRandomTesting(catalogue, seed, 505L, storage, () -> 605L);
        loadSlot1(session, storage, base);

        // Viewing Star Map / Earth knowledge alone never triggers victory.
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).economy().terminalOutcome()).isEqualTo(new TerminalOutcome.None());

        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", EARTH))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilSpaceResult(session);
        SpaceCombatView.SpaceCombatResultView sp =
                active(session).economy().spaceCombat().result();
        assertThat(sp.playerWon()).isTrue();
        assertThat(submit(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
        assertThat(submit(session, new GameCommand.StartGroundBattle()).status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilGroundResult(session);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);

        // At GROUND_COMBAT_RESULT (before END): Earth is STILL Earthling principal, Earthlings alive/hostile,
        // terminalOutcome is None (distinct from groundCombatResult.active()).
        GroundCombatView.GroundCombatResultView gr =
                active(session).economy().groundCombat().result();
        assertThat(gr.active()).isTrue();
        assertThat(gr.playerWon()).isTrue();
        assertThat(active(session).economy().terminalOutcome()).isEqualTo(new TerminalOutcome.None());
        var preEndPol = session.campaignDiagnostics().orElseThrow().strategic().politics();
        assertThat(foreignOwnerId(preEndPol, EARTH)).contains(EARTHLING);
        assertThat(isBodyPrincipal(preEndPol, EARTH)).isTrue();
        assertThat(earthlingFaction(preEndPol).alive()).isTrue();
        assertThat(earthlingFaction(preEndPol).relation()).isEqualTo(FactionRelation.HOSTILE);

        // Matching EndGroundBattle transitions to STAR_MAP with pending FACTION_ELIMINATED notice; old owner STILL
        // holds.
        CommandOutcome endWin = submit(session, new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()));
        assertThat(endWin.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(endWin.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(endWin).economy().terminalOutcome()).isEqualTo(new TerminalOutcome.None());
        assertThat(active(endWin).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
                    assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED");
                    assertThat(alert.factionId()).isEqualTo(EARTHLING);
                    assertThat(alert.targetId()).isEqualTo(EARTH);
                    LocalisedText expected = LocalisedText.of(
                            TextKey.NOTICE_FACTION_ELIMINATED,
                            Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_EARTHLING)));
                    assertThat(alert.text()).isEqualTo(expected);
                });
        var whilePendingPol =
                session.campaignDiagnostics().orElseThrow().strategic().politics();
        assertThat(foreignOwnerId(whilePendingPol, EARTH)).contains(EARTHLING);
        assertThat(isBodyPrincipal(whilePendingPol, EARTH)).isTrue();
        assertThat(earthlingFaction(whilePendingPol).alive()).isTrue();
        assertThat(earthlingFaction(whilePendingPol).currentHome()).isPresent();

        // RequestSave during pending FACTION_ELIMINATED defers, and AdvanceOpportunity refuses.
        assertThat(submit(session, new GameCommand.RequestSave(3, "victory-deferred"))
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        // Acknowledge FACTION_ELIMINATED -> immediate settled final live snapshot + VICTORY_ENDING!
        String noticeId = noticeIdOf(active(endWin).pendingNotice());
        CommandOutcome acked = submit(session, new GameCommand.AcknowledgeNotice(noticeId));
        assertThat(acked.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(acked.projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);
        assertThat(acked.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Failed.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(3))).isFalse();
        assertThat(acked.projection().legalNextCommands())
                .containsExactly("openCampaignDisk", "openMediaSelection", "requestExit");

        CampaignView.Active finalView = active(acked);
        assertThat(finalView.storyGrade()).isEqualTo(6);
        assertThat(finalView.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(finalView.owedHourPending()).isFalse();
        assertThat(finalView.economy().terminalHomeLoss()).isFalse();
        assertThat(finalView.economy().terminalOutcome()).isEqualTo(new TerminalOutcome.Victory("EARTH_LIBERATED"));

        BodyEconomyView earthView = finalView.economy().body(EARTH).orElseThrow();
        assertThat(earthView.ownedByPlayer()).isTrue();
        assertThat(earthView.founded()).isTrue();
        assertThat(earthView.population()).isBetween(2_000, 4_999);
        assertThat(earthView.morale()).isEqualTo(30.0);
        assertThat(earthView.taxRate()).isEqualTo(3);
        assertThat(earthView.development()).isEqualTo(20);

        var postDiag = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(isPlayerOwned(postDiag.politics(), EARTH)).isTrue();
        assertThat(isBodyPrincipal(postDiag.politics(), EARTH)).isFalse();
        assertThat(isBodyOwned(postDiag.politics(), EARTH_MOON)).isFalse();
        Politics.Faction earthlings = earthlingFaction(postDiag.politics());
        assertThat(earthlings.alive()).isFalse();
        assertThat(earthlings.relation()).isEqualTo(FactionRelation.ELIMINATED);
        assertThat(earthlings.speed()).isZero();
        assertThat(earthlings.credits()).isZero();
        assertThat(earthlings.currentHome()).isEmpty();
        assertThat(earthlingForeignForceCount(postDiag)).isZero();
        assertThat(finalView.localForces().stream().anyMatch(lf -> EARTH.equals(lf.bodyId())))
                .isTrue();
        assertThat(finalView.economy().facilities().stream()
                        .anyMatch(f -> EARTH.equals(f.bodyId()) && "command-centre".equals(f.typeId())))
                .isTrue();
        PlayerFleetView finalStrike = findFleet(finalView, "1");
        assertThat(findSlot(finalStrike, 1, 0).count()).isGreaterThan(0);
    }

    @Test
    @DisplayName(
            "Terminal Victory refuses gameplay mutators without changing revision, preserves settled state across Disk and media-failure recovery, translates zero keyboard shortcuts, and cleanly separates civil vs ground defeat causes")
    void terminalVictoryRefusesGameplayMutatorsPreservesStateAcrossMediaFailureAndSeparatesDefeatCauses()
            throws IOException {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        byte[] picBytes = "PIC_DATA".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = new byte[14_002];
        Path mediaRoot = tempDir.resolve("media");
        Files.createDirectories(mediaRoot.resolve("GRAFIKA"));
        Files.createDirectories(mediaRoot.resolve("SAVE"));
        Files.write(mediaRoot.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
        Files.write(mediaRoot.resolve("SAVE/INIT"), initBytes);
        MediaRecipe recipe = minimalRecipe(picBytes, initBytes);

        var storage = new SnapshotSaveStorage();
        PlayerFleet strike = armyFleet("Liberator", EARTH, FleetStatus.ORBITING, 40, 20, 60, 40, true);
        Garrison weakEarthGarrison = earthGarrison(0, 0, 2, 0);
        CampaignSnapshot base = CoreLateCampaignFixtures.buildSolAssaultSnapshot(
                catalogue, 400_000L, OreAmounts.ZERO, List.of(strike), weakEarthGarrison, List.of(), false, 10);
        NewGameSeed seed = CoreTestCatalogues.seedFromSnapshot(catalogue, base);
        var session = PlaySession.forMediaTesting(
                catalogue,
                seed,
                ApplicationPreferences.defaults().withMediaDirectory(mediaRoot),
                recipe,
                506L,
                storage,
                () -> 606L);
        loadSlot1(session, storage, base);

        // Win Earth battle to enter VICTORY_ENDING.
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", EARTH))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilSpaceResult(session);
        SpaceCombatView.SpaceCombatResultView sp =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
        submit(session, new GameCommand.StartGroundBattle());
        stepUntilGroundResult(session);
        GroundCombatView.GroundCombatResultView gr =
                active(session).economy().groundCombat().result();
        CommandOutcome endWin = submit(session, new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()));
        CommandOutcome victory = submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(endWin).pendingNotice())));
        assertThat(victory.projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);

        long settledRevision = victory.revision();
        int settledEarthPop =
                active(victory).economy().body(EARTH).orElseThrow().population();
        long settledDraws = session.campaignDiagnostics().orElseThrow().gameplayDraws();

        // All strategic/economy/time/save/navigation commands are refused with WRONG_PHASE and zero mutation.
        for (GameCommand rejectedCmd : List.of(
                new GameCommand.AdvanceOpportunity(Phase.WAITING),
                new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED),
                new GameCommand.ToggleResearch("satellite"),
                new GameCommand.OrderFleetMove("1", HOME),
                new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()),
                new GameCommand.OpenStarMap(),
                new GameCommand.OpenInfoBuy(),
                new GameCommand.OpenAdvisorDialogue(StaffRole.PILOT),
                new GameCommand.RequestSave(4, "after-win"),
                new GameCommand.QuickSave(),
                new GameCommand.ReturnToCommandRoom())) {
            CommandOutcome out = submit(session, rejectedCmd);
            assertThat(out.status()).as("Command %s", rejectedCmd).isEqualTo(CommandStatus.REJECTED);
            assertThat(out.reason()).as("Command %s", rejectedCmd).isEqualTo(RejectionReason.WRONG_PHASE);
            assertThat(out.revision()).isEqualTo(settledRevision);
        }
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isEqualTo(settledDraws);
        assertThat(active(session).economy().body(EARTH).orElseThrow().population())
                .isEqualTo(settledEarthPop);

        // Keyboard translator emits nothing on VICTORY_ENDING even with KEYBOARD_INPUT + AUTOSAVE enabled.
        var allKeys = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        for (KeyAction action : KeyAction.values()) {
            assertThat(KeyboardCommandTranslator.translate(
                            allKeys, NavigationScreen.VICTORY_ENDING, "notice#1", action))
                    .isEmpty();
        }

        // Allowed Disk navigation suspends VICTORY_ENDING and returns cleanly.
        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        assertThat(session.projection().legalNextCommands())
                .containsExactly("loadSave", "returnToCommandRoom", "openMediaSelection", "requestExit");
        assertThat(submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);

        // OpenMediaSelection -> CancelMediaSelection restores VICTORY_ENDING.
        assertThat(submit(session, new GameCommand.OpenMediaSelection()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
        assertThat(submit(session, new GameCommand.CancelMediaSelection()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);

        // Simulated runtime media failure while on VICTORY_ENDING preserves terminal victory & settled Earth state!
        var admitted = session.admittedMediaSet().orElseThrow();
        var member = admitted.findMember("GRAFIKA/OPTIONS.PIC").orElseThrow();
        session.reportMediaFailure(
                admitted,
                new MediaRejection(
                        MediaRejectionReason.MEMBER_UNREADABLE,
                        member.role(),
                        member.canonicalRelativePath(),
                        admitted.recipeId(),
                        admitted.recipeRevision(),
                        "Missing ending file"));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
        assertThat(session.projection().mediaState()).isInstanceOf(MediaStateProjection.Rejected.class);
        assertThat(active(session).economy().terminalOutcome())
                .isEqualTo(new TerminalOutcome.Victory("EARTH_LIBERATED"));
        assertThat(active(session).economy().terminalHomeLoss()).isFalse();
        assertThat(active(session).economy().body(EARTH).orElseThrow().population())
                .isEqualTo(settledEarthPop);
        assertThat(active(session).storyGrade()).isEqualTo(6);
        assertThat(submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        // Retry/re-admission returns directly to VICTORY_ENDING with zero elapsed hours and identical state.
        int hoursBeforeRecovery = active(session).elapsedHours();
        CommandOutcome recovered = submit(session, new GameCommand.SelectMediaDirectory(mediaRoot));
        assertThat(recovered.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(recovered.projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);
        assertThat(active(recovered).elapsedHours()).isEqualTo(hoursBeforeRecovery);
        assertThat(active(recovered).economy().terminalOutcome())
                .isEqualTo(new TerminalOutcome.Victory("EARTH_LIBERATED"));
        assertThat(active(recovered).economy().body(EARTH).orElseThrow().population())
                .isEqualTo(settledEarthPop);

        // Clean terminal exit from VICTORY_ENDING.
        CommandOutcome exited = submit(session, new GameCommand.RequestExit());
        assertThat(exited.status()).isEqualTo(CommandStatus.TERMINAL);
        assertThat(exited.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);

        // Separate control: civil New Earth collapse transitions to DEFEAT_ENDING with HOME_COLONY_LOST_CIVIL!
        CampaignSnapshot civilBase = CoreLateCampaignFixtures.buildSolAssaultSnapshot(
                catalogue, 400_000L, OreAmounts.ZERO, List.of(), defaultEarthGarrison(), List.of(), false, 10);
        NewGameSeed civilSeed = CoreTestCatalogues.seedFromSnapshot(catalogue, civilBase);
        var civilSession = PlaySession.forRandomTesting(catalogue, civilSeed, 507L, storage, () -> 607L);
        loadSlot1(civilSession, storage, civilBase);
        assertThat(submit(civilSession, new GameCommand.SetColonyTax(HOME, 7)).status())
                .isEqualTo(CommandStatus.APPLIED);
        boolean collapsedSeen = false;
        for (int h = 0; h < 600 && !collapsedSeen; h++) {
            submit(civilSession, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int tick = 0; tick < 80; tick++) {
                CampaignView.Active cur = active(civilSession);
                if (cur.pendingNotice() instanceof PendingNoticeView.CivilNotice cn && cn.homeLost()) {
                    collapsedSeen = true;
                    assertThat(submit(civilSession, new GameCommand.RequestSave(5, "civil-defeat-defer"))
                                    .projection()
                                    .saveRequestStatus())
                            .isInstanceOf(SaveRequestStatus.Deferred.class);
                    CommandOutcome ack = submit(civilSession, new GameCommand.AcknowledgeNotice(cn.noticeId()));
                    assertThat(ack.status()).isEqualTo(CommandStatus.APPLIED);
                    assertThat(ack.projection().activeScreen()).isEqualTo(NavigationScreen.DEFEAT_ENDING);
                    assertThat(ack.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Failed.class);
                    assertThat(ack.projection().legalNextCommands()).containsExactly("openCampaignDisk", "requestExit");
                    assertThat(active(ack).economy().terminalHomeLoss()).isTrue();
                    assertThat(active(ack).economy().terminalOutcome())
                            .isEqualTo(new TerminalOutcome.Defeat("HOME_COLONY_LOST_CIVIL"));
                    break;
                }
                if (cur.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt dp) {
                    submit(civilSession, new GameCommand.AcknowledgeDiscoveryNaming(dp.noticeId(), dp.currentName()));
                    continue;
                }
                if (!(cur.pendingNotice() instanceof PendingNoticeView.None)) {
                    submit(civilSession, new GameCommand.AcknowledgeNotice(noticeIdOf(cur.pendingNotice())));
                    continue;
                }
                if (civilSession.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                    submit(civilSession, new GameCommand.DismissAlienScene());
                    continue;
                }
                if (cur.owedHourPending() || cur.opportunityCounter() >= 100) {
                    submit(civilSession, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                    continue;
                }
                break;
            }
        }
        assertThat(collapsedSeen).isTrue();
        assertThat(submit(civilSession, new GameCommand.AdvanceOpportunity(Phase.WAITING))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);
        assertThat(submit(civilSession, new GameCommand.OpenStarMap()).reason()).isEqualTo(RejectionReason.WRONG_PHASE);
    }

    private static List<Integer> attackerTotals(GroundCombatView.PendingGroundAssignmentView assign) {
        var totals = new EnumMap<GroundUnitType, Integer>(GroundUnitType.class);
        GroundUnitType[] types = GroundUnitType.values();
        for (int t = 0; t < types.length; t++) {
            totals.put(types[t], assign.attackerPool().get(t));
        }
        for (var s : assign.attackerSlots()) {
            totals.merge(s.unitType(), s.count(), Integer::sum);
        }
        return List.of(
                totals.getOrDefault(GroundUnitType.TROOPER, 0),
                totals.getOrDefault(GroundUnitType.BATTLE_TANK, 0),
                totals.getOrDefault(GroundUnitType.AIRCRAFT, 0),
                totals.getOrDefault(GroundUnitType.MISSILE_LAUNCHER, 0));
    }

    private static List<Integer> defenderTotals(GroundCombatView.PendingGroundAssignmentView assign) {
        var totals = new EnumMap<GroundUnitType, Integer>(GroundUnitType.class);
        for (var s : assign.defenderSlots()) {
            totals.merge(s.unitType(), s.count(), Integer::sum);
        }
        return List.of(
                totals.getOrDefault(GroundUnitType.TROOPER, 0),
                totals.getOrDefault(GroundUnitType.BATTLE_TANK, 0),
                totals.getOrDefault(GroundUnitType.AIRCRAFT, 0),
                totals.getOrDefault(GroundUnitType.MISSILE_LAUNCHER, 0));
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

    private static void stepUntilGroundResult(PlaySession session) {
        for (int i = 0; i < 600; i++) {
            if (session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT) {
                return;
            }
            assertThat(submit(session, new GameCommand.StepGroundCombat(40)).status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        throw new AssertionError("Ground battle did not reach GROUND_COMBAT_RESULT");
    }

    private static void advanceHoursUntil(PlaySession session, int maxHours, BooleanSupplier cond) {
        for (int h = 0; h < maxHours; h++) {
            if (cond.getAsBoolean()) {
                return;
            }
            assertThat(submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            for (int tick = 0; tick < 80; tick++) {
                CampaignView.Active cur = active(session);
                PendingNoticeView pending = cur.pendingNotice();
                if (pending instanceof PendingNoticeView.DiscoveryPrompt dp) {
                    assertThat(submit(
                                            session,
                                            new GameCommand.AcknowledgeDiscoveryNaming(dp.noticeId(), dp.currentName()))
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                    continue;
                }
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
                    CommandOutcome adv = submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                    assertThat(adv.status())
                            .as("AdvanceOpportunity failed: %s", adv.detail())
                            .isEqualTo(CommandStatus.APPLIED);
                    continue;
                }
                break;
            }
        }
        assertThat(cond.getAsBoolean())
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

    private static void loadSlot1(PlaySession session, SaveStorage storage, CampaignSnapshot snapshot) {
        storage.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, snapshot);
        loadSlot1WithSnapshot(session, 1);
    }

    private static void loadSlot1WithSnapshot(PlaySession session, int slotIndex) {
        NavigationScreen screen = session.projection().activeScreen();
        if (screen == NavigationScreen.ENTRY_MENU) {
            assertThat(submit(session, new GameCommand.OpenEntryDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
        } else if (screen != NavigationScreen.ENTRY_DISK && screen != NavigationScreen.CAMPAIGN_DISK) {
            assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        assertThat(submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(slotIndex)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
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

    private static MediaRecipe minimalRecipe(byte[] picBytes, byte[] initBytes) {
        return new MediaRecipe(
                "test-entry",
                1,
                "test-edition",
                4096,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "scene.entry-menu",
                                "GRAFIKA/OPTIONS.PIC",
                                picBytes.length,
                                MediaAdmission.sha256Hex(picBytes)),
                        new MediaRecipe.RequiredMember(
                                "data.initial-facilities",
                                "SAVE/INIT",
                                initBytes.length,
                                MediaAdmission.sha256Hex(initBytes))));
    }

    private static Garrison defaultEarthGarrison() {
        return earthGarrison(20, 20, 30, 10);
    }

    private static Garrison earthGarrison(int hunters, int starfighters, int troopers, int battleTanks) {
        return CoreForceBuilders.garrison(
                EARTH,
                Map.of(
                        UnitClass.HUNTER, hunters,
                        UnitClass.STARFIGHTER, starfighters,
                        UnitClass.TROOPER, troopers,
                        UnitClass.BATTLE_TANK, battleTanks));
    }

    private static UnitCounts earthlingGroundCounts(int troopers, int battleTanks) {
        return CoreForceBuilders.unitCounts(Map.of(UnitClass.TROOPER, troopers, UnitClass.BATTLE_TANK, battleTanks));
    }

    private static OreAmounts uniformOres(int amount) {
        return new OreAmounts(amount, amount, amount, amount, amount, amount);
    }

    private static PlayerFleet armyFleet(
            String name,
            String bodyKey,
            FleetStatus status,
            int hunters,
            int destroyers,
            int troopers,
            int tanks,
            boolean plasma) {
        var counts = new LinkedHashMap<UnitClass, Integer>();
        var atts = new LinkedHashMap<UnitClass, List<Integer>>();
        if (hunters > 0) {
            counts.put(UnitClass.HUNTER, hunters);
            atts.put(UnitClass.HUNTER, List.of(hunters * 2, 0, 0, 0));
        }
        if (destroyers > 0) {
            counts.put(UnitClass.DESTROYER, destroyers);
            atts.put(UnitClass.DESTROYER, List.of(0, destroyers * 2, destroyers * 4, 0));
        }
        if (troopers > 0) {
            counts.put(UnitClass.TROOPER, troopers);
            atts.put(UnitClass.TROOPER, plasma ? List.of(0, troopers * 3, 0, 0) : List.of(troopers, 0, 0, 0));
        }
        if (tanks > 0) {
            counts.put(UnitClass.BATTLE_TANK, tanks);
            atts.put(UnitClass.BATTLE_TANK, plasma ? List.of(0, tanks * 3, 0, 0) : List.of(tanks * 3, tanks, 0, 0));
        }
        return CoreForceBuilders.armyFleet(name, status, bodyKey, counts, atts);
    }

    private static Optional<String> foreignOwnerId(Politics politics, String bodyKey) {
        return politics.ownership().stream()
                .filter(h -> bodyKey.equals(h.body().taggedKey()) && h.owner() instanceof Politics.Foreign)
                .map(h -> ((Politics.Foreign) h.owner()).faction().value())
                .findFirst();
    }

    private static boolean isBodyPrincipal(Politics politics, String bodyKey) {
        return politics.ownership().stream()
                .filter(h -> bodyKey.equals(h.body().taggedKey()))
                .map(Politics.Holding::principal)
                .findFirst()
                .orElse(false);
    }

    private static boolean isBodyOwned(Politics politics, String bodyKey) {
        return politics.ownership().stream()
                .anyMatch(h -> bodyKey.equals(h.body().taggedKey()));
    }

    private static boolean isPlayerOwned(Politics politics, String bodyKey) {
        return politics.ownership().stream()
                .anyMatch(h -> bodyKey.equals(h.body().taggedKey()) && h.owner() instanceof Politics.Player);
    }

    private static Politics.Faction earthlingFaction(Politics politics) {
        return politics.factions().stream()
                .filter(f -> EARTHLING.equals(f.id().value()))
                .findFirst()
                .orElseThrow();
    }

    private static long earthlingForeignForceCount(StrategicState strategic) {
        return strategic.forces().foreignForces().stream()
                .filter(e -> EARTHLING.equals(e.id().ownerScope()))
                .count();
    }

    private static List<Integer> garrisonSpaceCounts(StrategicState strategic, String bodyKey) {
        return strategic.forces().garrisons().stream()
                .filter(g -> bodyKey.equals(g.body().taggedKey()))
                .findFirst()
                .map(g -> List.of(
                        g.units().counts().getOrDefault(UnitClass.HUNTER, 0),
                        g.units().counts().getOrDefault(UnitClass.STARFIGHTER, 0),
                        g.units().counts().getOrDefault(UnitClass.DESTROYER, 0),
                        g.units().counts().getOrDefault(UnitClass.CRUISER, 0)))
                .orElse(List.of(0, 0, 0, 0));
    }

    private static List<Integer> garrisonGroundCounts(StrategicState strategic, String bodyKey) {
        return strategic.forces().garrisons().stream()
                .filter(g -> bodyKey.equals(g.body().taggedKey()))
                .findFirst()
                .map(g -> List.of(
                        g.units().counts().getOrDefault(UnitClass.TROOPER, 0),
                        g.units().counts().getOrDefault(UnitClass.BATTLE_TANK, 0),
                        g.units().counts().getOrDefault(UnitClass.AIRCRAFT, 0),
                        g.units().counts().getOrDefault(UnitClass.MISSILE_LAUNCHER, 0)))
                .orElse(List.of(0, 0, 0, 0));
    }

    private static List<Integer> earthlingForeignGroundCounts(StrategicState strategic, long forceNumber) {
        return strategic.forces().foreignForces().stream()
                .filter(e -> EARTHLING.equals(e.id().ownerScope()) && e.id().sequence() == forceNumber)
                .findFirst()
                .map(e -> List.of(
                        e.value().units().counts().getOrDefault(UnitClass.TROOPER, 0),
                        e.value().units().counts().getOrDefault(UnitClass.BATTLE_TANK, 0),
                        e.value().units().counts().getOrDefault(UnitClass.AIRCRAFT, 0),
                        e.value().units().counts().getOrDefault(UnitClass.MISSILE_LAUNCHER, 0)))
                .orElseThrow();
    }
}
