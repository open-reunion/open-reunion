package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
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
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.GroundCombatView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.CampaignSnapshotInspector;
import org.openreunion.testing.CoreForceBuilders;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class GroundDefenceSessionTest {
    private static final String HOME = "amnesty.p5";
    private static final String JADE = "amnesty.p7";
    private static final String PHOENIX_5 = "phoenix.p5";
    private static final String MORGRUL = "morgrul";

    @Test
    @DisplayName(
            "Defensive space loss hands off post-space home forces into GROUND_ASSIGNMENT, rejects offensive-only cancel, books retreat losses before END preserving the fourth weapon word, and keeps manual saves deferred until settled END")
    void defensiveSpaceLossHandoffSlotManagementTacticsPreEndBookingAndDeferredSave() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), TestImprovements.autosave(), 91L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        LocalForce homeForce = homeLocalForce(45, 45, 100);
        ForeignForce incomingWave = foreignForce(HOME, 1, 1, 2, 0, 1, 5, 0, 0, 4, 0);
        CampaignSnapshot seed = buildGroundSnapshot(
                base,
                catalogue,
                2,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallDone(true)
                        .morgrulAttack1Done(true)
                        .morgrulAttack2Done(true)
                        .firstBattleWon(true)
                        .build(),
                3,
                List.of(orbitingSpaceAndGroundFleet("Home Patrol", HOME, 2, 0, 0, 0)),
                List.of(homeForce),
                Map.of(),
                Map.of(MORGRUL, List.of(incomingWave)),
                Map.of("morgrul", 2, "kall", 6, "phelonian", 4),
                Map.of(LocalActor.SPY, 1, LocalActor.PIRATE, 1),
                false);
        loadSlot1(session, storage, seed);

        // Enemy force arrives with nextMission=2 on New Earth -> FOREIGN_ATTACK -> ACK enters SPACE_COMBAT!
        advanceHours(session, 1);
        var blocked = session.projection();
        PendingNoticeView attackNotice = active(session).pendingNotice();
        assertThat(attackNotice).isInstanceOf(PendingNoticeView.CampaignAlert.class);
        assertThat(submit(session, new GameCommand.AcknowledgeNotice(noticeIdOf(attackNotice)))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.SPACE_COMBAT);

        assertThat(session.projection()).isNotSameAs(blocked);
        assertThat(active(session).pendingNotice()).isNotEqualTo(attackNotice);
        // Defer manual save Slot 2 across Space Combat -> Ground Assignment -> Ground Combat -> Ground Result!
        assertThat(submit(session, new GameCommand.RequestSave(2, "across-ground-defence"))
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();

        // Player retreats Space Combat -> groundHandoff=true -> EndSpaceBattle opens GROUND_ASSIGNMENT!
        assertThat(submit(session, new GameCommand.RetreatFromSpaceCombat())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        SpaceCombatView.SpaceCombatResultView spaceRes =
                active(session).economy().spaceCombat().result();
        assertThat(spaceRes.playerWon()).isFalse();
        assertThat(spaceRes.groundHandoff()).isTrue();

        CommandOutcome enteredAssign =
                submit(session, new GameCommand.EndSpaceBattle(spaceRes.battleId(), spaceRes.resultId()));
        assertThat(enteredAssign.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(enteredAssign.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
        assertThat(enteredAssign.projection().legalNextCommands()).doesNotContain("cancelGroundAttack");
        assertThat(enteredAssign.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);

        GroundCombatView.PendingGroundAssignmentView assignView =
                active(session).economy().groundCombat().pendingAssignment();
        assertThat(assignView.active()).isTrue();
        assertThat(assignView.playerAttack()).isFalse();
        assertThat(assignView.battleBodyId()).isEqualTo("amnesty.p5");
        assertThat(assignView.attackerSlots()).hasSize(2);
        assertThat(assignView.attackerSlots().get(0).count()).isEqualTo(30);
        assertThat(assignView.attackerSlots().get(1).count()).isEqualTo(15);

        // Defensive assignment rejects CancelGroundAttack and supports pool/slot manipulation!
        assertThat(submit(session, new GameCommand.CancelGroundAttack()).reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);
        assertThat(submit(session, new GameCommand.AdjustGroundUnitSlot(2, -1)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session)
                        .economy()
                        .groundCombat()
                        .pendingAssignment()
                        .attackerPool()
                        .getFirst())
                .isEqualTo(1);
        assertThat(submit(session, new GameCommand.AssignGroundUnitSlot(GroundUnitType.TROOPER))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).economy().groundCombat().pendingAssignment().attackerSlots())
                .hasSize(3);
        assertThat(submit(session, new GameCommand.RemoveGroundUnitSlot(3)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdjustGroundUnitSlot(2, 1)).status())
                .isEqualTo(CommandStatus.APPLIED);

        // Start tactical ground battle -> enters GROUND_COMBAT, freezes campaign hours!
        CommandOutcome started = submit(session, new GameCommand.StartGroundBattle());
        assertThat(started.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(started.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT);
        assertThat(active(session).economy().groundCombat().pendingEncounter().surfaceIndex())
                .isEqualTo(1);
        var preOppDate = active(session).date();
        CommandOutcome opp = submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(opp.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).date()).isEqualTo(preOppDate);

        // Pause, select own & enemy units, issue legal Move/Attack, reject invalid orders, unpause & step combat!
        assertThat(submit(session, new GameCommand.ToggleGroundCombatPause(true))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        long drawsPausedStart = session.campaignDiagnostics().orElseThrow().gameplayDraws();
        assertThat(submit(session, new GameCommand.StepGroundCombat(5)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isEqualTo(drawsPausedStart);

        assertThat(submit(session, new GameCommand.SelectGroundUnit(true, 1)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.SelectGroundUnit(true, 19)).reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(submit(session, new GameCommand.IssueGroundMoveOrder(1, 5, 4))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.IssueGroundMoveOrder(1, 0, 4))
                        .reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(submit(session, new GameCommand.IssueGroundAttackOrder(2, 1)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.IssueGroundAttackOrder(2, 19))
                        .reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);

        assertThat(submit(session, new GameCommand.ToggleGroundCombatPause(false))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.StepGroundCombat(495)).status())
                .isEqualTo(CommandStatus.APPLIED);

        // Retreat enters GROUND_COMBAT_RESULT and books losses BEFORE EndGroundBattle while preserving 4th weapon word!
        CommandOutcome retreated = submit(session, new GameCommand.RetreatFromGroundCombat());
        assertThat(retreated.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(retreated.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
        assertThat(retreated.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();

        GroundCombatView.GroundCombatResultView gRes =
                active(session).economy().groundCombat().result();
        assertThat(gRes.active()).isTrue();
        assertThat(gRes.retreated()).isTrue();
        assertThat(gRes.playerWon()).isFalse();
        assertThat(gRes.playerLosses().getFirst()).isGreaterThan(0);

        int bookedTroopers =
                localTroopers(session.campaignDiagnostics().orElseThrow().strategic(), HOME);
        assertThat(bookedTroopers).isEqualTo(45 - gRes.playerLosses().getFirst());
        assertThat(localTrooperWeaponSlot(
                        session.campaignDiagnostics().orElseThrow().strategic(), HOME, 3))
                .isEqualTo(100);

        // Mismatched EndGroundBattle rejects without rescaling or clearing Home!
        assertThat(submit(session, new GameCommand.EndGroundBattle(gRes.battleId() + 1L, gRes.resultId()))
                        .reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(localTroopers(session.campaignDiagnostics().orElseThrow().strategic(), HOME))
                .isEqualTo(bookedTroopers);
    }

    @Test
    @DisplayName(
            "Both-empty ground encounter completes immediately on entry with one round draw and zero decorative portrait draws")
    void bothEmptyGroundFinishesImmediatelyIntoWinWithoutPortraitStallOrExtraDraws() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), TestImprovements.autosave(), 33L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        // Stationed space-only Army at empty foreign JADE colony -> Space wins immediately -> both-empty ground!
        CampaignSnapshot seed = buildGroundSnapshot(
                base,
                catalogue,
                2,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallDone(true)
                        .morgrulAttack1Done(true)
                        .morgrulAttack2Done(true)
                        .firstBattleWon(true)
                        .build(),
                4,
                List.of(orbitingSpaceAndGroundFleet("Empty Landers", JADE, 5, 0, 0, 0)),
                List.of(homeLocalForce(0, 0, 0)),
                Map.of(),
                Map.of(),
                Map.of("morgrul", 2, "kall", 6, "phelonian", 4),
                Map.of(LocalActor.SPY, 1),
                false);
        loadSlot1(session, storage, seed);

        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", "amnesty.p7"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView sp =
                active(session).economy().spaceCombat().result();
        assertThat(submit(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);

        GroundCombatView.PendingGroundAssignmentView assign =
                active(session).economy().groundCombat().pendingAssignment();
        assertThat(assign.attackerSlots()).isEmpty();
        assertThat(assign.defenderSlots()).isEmpty();

        long preDraws = session.campaignDiagnostics().orElseThrow().gameplayDraws();
        CommandOutcome started = submit(session, new GameCommand.StartGroundBattle());
        assertThat(started.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(started.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
        // Only round-1 side initiative nextWord(2) consumed; zero decorative portrait draws!
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws() - preDraws)
                .isEqualTo(1L);
        assertThat(active(session).economy().groundCombat().result().playerWon())
                .isTrue();
    }

    @Test
    @DisplayName(
            "Third-open-wave defensive ground victory emits line 16 (not 19) before pre-ACK Spy 1, then ACK sets Spy 2, schedules spy-satellite/spy-ship, bumps stage 4, and opens Scene 3")
    void thirdOpenGroundWaveVictoryEmitsLine16AndUnlocksSpyOnAck() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), TestImprovements.autosave(), 47L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        ForeignForce wave3 = foreignForce(HOME, 1, 1, 2, 0, 1, 2, 1, 0, 0, 0);
        CampaignSnapshot seed = buildGroundSnapshot(
                base,
                catalogue,
                2,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallDone(true)
                        .morgrulAttack1Done(true)
                        .morgrulAttack2Done(true)
                        .morgrulAttack3Done(true)
                        .morgrulAttack3Open(true)
                        .firstBattleWon(true)
                        .build(),
                3,
                List.of(orbitingSpaceAndGroundFleet("Home Shield", HOME, 1, 0, 0, 0)),
                List.of(homeLocalForce(80, 160, 0)),
                Map.of(),
                Map.of(MORGRUL, List.of(wave3)),
                Map.of("morgrul", 2, "kall", 6, "phelonian", 4),
                Map.of(LocalActor.SPY, 1),
                false);
        loadSlot1(session, storage, seed);

        advanceHours(session, 1);
        assertThat(submit(
                                session,
                                new GameCommand.AcknowledgeNotice(
                                        noticeIdOf(active(session).pendingNotice())))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.SPACE_COMBAT);
        submit(session, new GameCommand.RetreatFromSpaceCombat());
        SpaceCombatView.SpaceCombatResultView sp =
                active(session).economy().spaceCombat().result();
        assertThat(submit(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
        assertThat(submit(session, new GameCommand.StartGroundBattle()).status())
                .isEqualTo(CommandStatus.APPLIED);

        stepGroundUntilResult(session);
        GroundCombatView.GroundCombatResultView gRes =
                active(session).economy().groundCombat().result();
        assertThat(gRes.playerWon()).isTrue();

        CommandOutcome endOut = submit(session, new GameCommand.EndGroundBattle(gRes.battleId(), gRes.resultId()));
        assertThat(endOut.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(endOut.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(endOut).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                    assertThat(line.lineNumber()).isEqualTo(16);
                    assertThat(line.subjectId()).isEqualTo("morgrul");
                });

        // Pre-ACK checks: Spy still 1, stage still 3, morgrulAttack3Won still false!
        var preAckDiag = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(preAckDiag.records().localAvailability().get(LocalActor.SPY)).isEqualTo(1);
        assertThat(preAckDiag.economy().storyClocks().morgrulAttack3Won()).isFalse();
        assertThat(active(session).storyGrade()).isEqualTo(3);

        CommandOutcome ack16 = submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(endOut).pendingNotice())));
        assertThat(ack16.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(ack16.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(session).economy().diplomacy().activeAlienScene()).isEqualTo(3);
        assertThat(active(session).storyGrade()).isEqualTo(4);

        var postAckDiag = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(postAckDiag.records().localAvailability().get(LocalActor.SPY))
                .isEqualTo(2);
        assertThat(postAckDiag.economy().storyClocks().morgrulAttack3Won()).isTrue();

        assertThat(submit(session, new GameCommand.DismissAlienScene())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestSave(4, "wave3-spy")).status())
                .isEqualTo(CommandStatus.APPLIED);
        CampaignSnapshot savedWave3 =
                storage.snapshotOf(new SaveSlot.ManualSlot(4)).orElseThrow();
        assertThat(CampaignSnapshotInspector.ideaHoursOf(savedWave3, "spy-satellite"))
                .isBetween(30, 39);
        assertThat(CampaignSnapshotInspector.ideaHoursOf(savedWave3, "spy-ship"))
                .isBetween(500, 599);
    }

    @Test
    @DisplayName(
            "Offensive cancel returns to Star Map, offensive loss preserves defenders, secondary conquest omits story end, and principal Morgrul conquest chains alert -> line 35 -> reveals systems 4-6, sets Kall=6/Pirate=2/stage=5, eliminates Morgrul, and claims zero-capacity colony before flushing deferred save")
    void offensiveCancelLossSecondaryAndPrincipalMorgrulConquestSequence() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), TestImprovements.autosave(), 63L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        // 1. Secondary offensive conquest (phoenix.p5, principal=false) AND offensive CancelGroundAttack check!
        CampaignSnapshot secondarySeed = buildGroundSnapshot(
                base,
                catalogue,
                2,
                StoryClockState.builder()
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
                        .build(),
                4,
                List.of(orbitingSpaceAndGroundFleet("Spearhead", PHOENIX_5, 5, 80, 160, 0)),
                List.of(homeLocalForce(20, 40, 0)),
                Map.of(
                        PHOENIX_5, garrison(PHOENIX_5, 0, 1, 0, 0, 0),
                        JADE, garrison(JADE, 0, 200, 0, 0, 0)),
                Map.of(),
                Map.of("morgrul", 2, "kall", 2, "phelonian", 4),
                Map.of(LocalActor.SPY, 2, LocalActor.PIRATE, 1),
                false);
        loadSlot1(session, storage, secondarySeed);

        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", "phoenix.p5"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView sp1 =
                active(session).economy().spaceCombat().result();
        assertThat(submit(session, new GameCommand.EndSpaceBattle(sp1.battleId(), sp1.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
        assertThat(session.projection().legalNextCommands()).contains("cancelGroundAttack");
        assertThat(submit(session, new GameCommand.CancelGroundAttack())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.STAR_MAP);

        // Re-initiate and win secondary body phoenix.p5 -> claimed cleanly without eliminating Morgrul or stage 5!
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", "phoenix.p5"))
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
        assertThat(gr2.playerWon()).isTrue();
        CommandOutcome secEnd = submit(session, new GameCommand.EndGroundBattle(gr2.battleId(), gr2.resultId()));
        assertThat(secEnd.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(secEnd.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(secEnd).pendingNotice()).isEqualTo(new PendingNoticeView.None());
        var afterSecondary = session.campaignDiagnostics().orElseThrow();
        assertThat(isOwnedByPlayer(afterSecondary.strategic().politics(), PHOENIX_5))
                .isTrue();
        assertThat(isFactionAlive(afterSecondary.strategic().politics(), MORGRUL))
                .isTrue();
        assertThat(active(session).storyGrade()).isEqualTo(4);
        assertThat(active(session).economy().starMap().systemKnowledge().get("antares"))
                .isEqualTo(SystemKnowledge.HIDDEN);

        // 2. Offensive loss on JADE (amnesty.p7) -> enemy owner and reduced defenders persist!
        CampaignSnapshot lossSeed = buildGroundSnapshot(
                base,
                catalogue,
                2,
                StoryClockState.builder()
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
                        .build(),
                4,
                List.of(orbitingSpaceAndGroundFleet("Small Probe", JADE, 5, 5, 5, 0)),
                List.of(homeLocalForce(20, 40, 0)),
                Map.of(JADE, garrison(JADE, 0, 120, 0, 0, 0)),
                Map.of(),
                Map.of("morgrul", 2, "kall", 2, "phelonian", 4),
                Map.of(LocalActor.SPY, 2, LocalActor.PIRATE, 1),
                false);
        loadSlot1(session, storage, lossSeed);
        submit(session, new GameCommand.OpenStarMap());
        submit(session, new GameCommand.InitiateGroundAssault("1", "amnesty.p7"));
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView spLoss =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(spLoss.battleId(), spLoss.resultId()));
        submit(session, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(session);
        GroundCombatView.GroundCombatResultView grLoss =
                active(session).economy().groundCombat().result();
        assertThat(grLoss.playerWon()).isFalse();
        assertThat(submit(session, new GameCommand.EndGroundBattle(grLoss.battleId(), grLoss.resultId()))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.STAR_MAP);
        var postLoss = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(isOwnedByPlayer(postLoss.politics(), JADE)).isFalse();
        int reducedDefenders = postLoss.forces().garrisons().stream()
                .filter(g -> JADE.equals(g.body().taggedKey()))
                .findFirst()
                .map(g -> g.units().counts().getOrDefault(UnitClass.TROOPER, 0))
                .orElse(0);
        assertThat(reducedDefenders).isEqualTo(120 - grLoss.hostileLosses().getFirst());

        // 3. Principal Morgrul conquest (amnesty.p7, principal=true) + deferred Slot 2 save!
        CampaignSnapshot principalSeed = buildGroundSnapshot(
                base,
                catalogue,
                2,
                StoryClockState.builder()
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
                        .build(),
                4,
                List.of(orbitingSpaceAndGroundFleet("Liberation Army", JADE, 5, 120, 240, 0)),
                List.of(homeLocalForce(20, 40, 0)),
                Map.of(JADE, garrison(JADE, 0, 1, 0, 0, 0)),
                Map.of(),
                Map.of("morgrul", 2, "kall", 2, "phelonian", 4),
                Map.of(LocalActor.SPY, 2, LocalActor.PIRATE, 1),
                true);
        loadSlot1(session, storage, principalSeed);

        submit(session, new GameCommand.OpenStarMap());
        submit(session, new GameCommand.InitiateGroundAssault("1", "amnesty.p7"));
        stepSpaceUntilResult(session);
        SpaceCombatView.SpaceCombatResultView spWin =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(spWin.battleId(), spWin.resultId()));

        // Defer manual save Slot 2 before final battle and carry across notices + Scene 3!
        assertThat(submit(session, new GameCommand.RequestSave(2, "principal-save"))
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        submit(session, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(session);
        GroundCombatView.GroundCombatResultView grWin =
                active(session).economy().groundCombat().result();
        assertThat(grWin.playerWon()).isTrue();

        CommandOutcome endPrincipal =
                submit(session, new GameCommand.EndGroundBattle(grWin.battleId(), grWin.resultId()));
        assertThat(endPrincipal.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(endPrincipal.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(active(endPrincipal).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.CampaignAlert.class,
                        alert -> assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED"));

        // Step A (before FACTION_ELIMINATED ACK): old owner MORGRUL, principal=true, living Morgrul, stage 4, systems
        // 4-6 hidden!
        var diagBeforeElim = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(foreignOwnerId(diagBeforeElim.politics(), JADE)).contains(MORGRUL);
        assertThat(isBodyPrincipal(diagBeforeElim.politics(), JADE)).isTrue();
        assertThat(isFactionAlive(diagBeforeElim.politics(), MORGRUL)).isTrue();
        assertThat(active(session).storyGrade()).isEqualTo(4);
        assertThat(active(session).economy().starMap().systemKnowledge().get("antares"))
                .isEqualTo(SystemKnowledge.HIDDEN);
        assertThat(active(session).economy().starMap().systemKnowledge().get("orionis"))
                .isEqualTo(SystemKnowledge.HIDDEN);
        assertThat(active(session).economy().starMap().systemKnowledge().get("lyrae"))
                .isEqualTo(SystemKnowledge.HIDDEN);

        // Step B: ACK FACTION_ELIMINATED -> emits Story line 35, STILL old owner/principal/stage 4/hidden systems!
        CommandOutcome ackElim = submit(
                session,
                new GameCommand.AcknowledgeNotice(
                        noticeIdOf(active(endPrincipal).pendingNotice())));
        assertThat(ackElim.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(ackElim.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(active(ackElim).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                    assertThat(line.lineNumber()).isEqualTo(35);
                    assertThat(line.subjectId()).isEqualTo("morgrul");
                });
        assertThat(foreignOwnerId(
                        session.campaignDiagnostics().orElseThrow().strategic().politics(), JADE))
                .contains(MORGRUL);
        assertThat(active(session).storyGrade()).isEqualTo(4);
        assertThat(active(session).economy().starMap().systemKnowledge().get("antares"))
                .isEqualTo(SystemKnowledge.HIDDEN);

        // Step C: ACK line 35 -> Morgrul eliminated, Kall=6, Pirate=2, systems 4-6=0, PirateShip offered+scheduled,
        // JADE claimed with Info/sat preserved, Spy Ship cleared to 0, zero-capacity LocalForce, Scene 3!
        CommandOutcome ack35 = submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(ackElim).pendingNotice())));
        assertThat(ack35.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(ack35.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(session).economy().diplomacy().activeAlienScene()).isEqualTo(3);
        assertThat(ack35.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();

        var postConquest = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(postConquest.economy().storyClocks().morgrulBeaten()).isTrue();
        assertThat(postConquest.economy().storyClocks().driftingShipDone()).isTrue();
        assertThat(postConquest.economy().storyClocks().driftingShipArmed()).isFalse();
        assertThat(isFactionAlive(postConquest.politics(), MORGRUL)).isFalse();
        assertThat(relationOf(postConquest.politics(), MORGRUL)).isEqualTo(FactionRelation.ELIMINATED);
        assertThat(relationOf(postConquest.politics(), "kall")).isEqualTo(FactionRelation.ALLIED);
        assertThat(isOwnedByPlayer(postConquest.politics(), JADE)).isTrue();
        assertThat(isOwnedByPlayer(postConquest.politics(), PHOENIX_5)).isFalse();
        assertThat(active(session).storyGrade()).isEqualTo(5);
        assertThat(active(session).economy().starMap().systemKnowledge().get("antares"))
                .isEqualTo(SystemKnowledge.DISCOVERED);
        assertThat(active(session).economy().starMap().systemKnowledge().get("orionis"))
                .isEqualTo(SystemKnowledge.DISCOVERED);
        assertThat(active(session).economy().starMap().systemKnowledge().get("lyrae"))
                .isEqualTo(SystemKnowledge.DISCOVERED);
        assertThat(postConquest.records().localAvailability().get(LocalActor.PIRATE))
                .isEqualTo(2);
        assertThat(active(session).economy().research().projects().stream()
                        .filter(p -> p.inventionId().equals("pirate-ship"))
                        .findFirst()
                        .orElseThrow()
                        .knowledge())
                .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(localForceCapacity(postConquest, JADE)).isZero();
        assertThat(active(session).knownBodies().stream()
                        .filter(b -> b.bodyId().equals("amnesty.p7"))
                        .findFirst()
                        .orElseThrow()
                        .infoLevel())
                .isEqualTo(60);
        var jadeView = active(session).economy().bodies().stream()
                .filter(b -> b.bodyId().equals("amnesty.p7"))
                .findFirst()
                .orElseThrow();
        assertThat(jadeView.satellite()).isEqualTo(SatelliteState.SPY);
        assertThat(jadeView.spyShips()).isZero();

        // DismissAlienScene returns to COMMAND_ROOM and flushes deferred manual Save Slot 2 cleanly!
        CommandOutcome dismissed = submit(session, new GameCommand.DismissAlienScene());
        assertThat(dismissed.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(dismissed.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(dismissed.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isTrue();
        CampaignSnapshot saved2 = storage.snapshotOf(new SaveSlot.ManualSlot(2)).orElseThrow();
        assertThat(saved2.storyGrade()).isEqualTo(5);
        assertThat(isOwnedByPlayer(saved2.strategic().politics(), JADE)).isTrue();
        assertThat(CampaignSnapshotInspector.ideaHoursOf(saved2, "pirate-ship")).isEqualTo(-1);
    }

    @Test
    @DisplayName(
            "Home ground defeat purges Home with single word(3000) draw, preserves Spy 1, opens DEFEAT_ENDING, fails deferred save; post-booking fault contains SessionFaulted; HourSequence rejects non-home defensive mission 2/4")
    void homeDefeatSingleDrawFaultContainmentAndNonHomeDefensiveGuard() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), TestImprovements.autosave(), 55L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        // 1. Terminal Home Defeat: empty own Home local force vs Morgrul nextMission=2 arrival!
        ForeignForce lethalWave = foreignForce(HOME, 1, 1, 2, 0, 1, 2, 30, 0, 0, 0);
        CampaignSnapshot defeatSeed = buildGroundSnapshot(
                base,
                catalogue,
                2,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallDone(true)
                        .morgrulAttack1Done(true)
                        .morgrulAttack2Done(true)
                        .firstBattleWon(true)
                        .build(),
                3,
                List.of(orbitingSpaceAndGroundFleet("Screen", HOME, 1, 0, 0, 0)),
                List.of(homeLocalForce(0, 0, 0)),
                Map.of(),
                Map.of(MORGRUL, List.of(lethalWave)),
                Map.of("morgrul", 2, "kall", 6, "phelonian", 4),
                Map.of(LocalActor.SPY, 1),
                false);
        loadSlot1(session, storage, defeatSeed);

        advanceHours(session, 1);
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        submit(session, new GameCommand.RetreatFromSpaceCombat());
        SpaceCombatView.SpaceCombatResultView sp =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));

        // Defer save Slot 3 BEFORE defeat END!
        assertThat(submit(session, new GameCommand.RequestSave(3, "defeat-pending"))
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        submit(session, new GameCommand.StartGroundBattle());
        GroundCombatView.GroundCombatResultView gr =
                active(session).economy().groundCombat().result();
        assertThat(gr.playerWon()).isFalse();

        long drawsBeforeDefeatEnd = session.campaignDiagnostics().orElseThrow().gameplayDraws();
        CommandOutcome defeatEnd = submit(session, new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()));
        assertThat(defeatEnd.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(defeatEnd.projection().activeScreen()).isEqualTo(NavigationScreen.DEFEAT_ENDING);
        assertThat(defeatEnd.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Failed.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(3))).isFalse();

        var postDefeatDiag = session.campaignDiagnostics().orElseThrow();
        assertThat(postDefeatDiag.gameplayDraws() - drawsBeforeDefeatEnd).isEqualTo(1L);
        assertThat(hasLocalForce(postDefeatDiag.strategic(), HOME)).isFalse();
        assertThat(postDefeatDiag.strategic().records().localAvailability().get(LocalActor.SPY))
                .isEqualTo(1);
        assertThat(active(session).economy().terminalHomeLoss()).isTrue();
        assertThat(active(session).economy().terminalOutcome())
                .isEqualTo(new TerminalOutcome.Defeat("HOME_COLONY_LOST_GROUND"));
        assertThat(session.projection().legalNextCommands()).containsExactly("openCampaignDisk", "requestExit");
        assertThat(submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);
        assertThat(submit(session, new GameCommand.RequestSave(4, "after-defeat"))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        CommandOutcome openStarMapOnDefeat = submit(session, new GameCommand.OpenStarMap());
        assertThat(openStarMapOnDefeat.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(openStarMapOnDefeat.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DEFEAT_ENDING);

        CommandOutcome returnOnDefeat = submit(session, new GameCommand.ReturnToCommandRoom());
        assertThat(returnOnDefeat.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(returnOnDefeat.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DEFEAT_ENDING);

        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DEFEAT_ENDING);

        // 2. Post-booking ground fault injection -> SESSION_FAULTED + SessionFaulted save + prior save intact!
        ForeignForce faultWave = foreignForce(HOME, 1, 1, 2, 0, 1, 1, 5, 0, 0, 0);
        CampaignSnapshot faultSeed = buildGroundSnapshot(
                base,
                catalogue,
                2,
                StoryClockState.empty(),
                3,
                List.of(orbitingSpaceAndGroundFleet("Screen", HOME, 1, 0, 0, 0)),
                List.of(homeLocalForce(20, 40, 0)),
                Map.of(),
                Map.of(MORGRUL, List.of(faultWave)),
                Map.of("morgrul", 2, "kall", 6, "phelonian", 4),
                Map.of(LocalActor.SPY, 1),
                false);
        loadSlot1(session, storage, faultSeed);
        CampaignSnapshot beforeFaultSlot1 =
                storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        advanceHours(session, 1);
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        submit(session, new GameCommand.RetreatFromSpaceCombat());
        SpaceCombatView.SpaceCombatResultView faultSp =
                active(session).economy().spaceCombat().result();
        submit(session, new GameCommand.EndSpaceBattle(faultSp.battleId(), faultSp.resultId()));
        assertThat(submit(session, new GameCommand.RequestSave(1, "fault-ground"))
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        submit(session, new GameCommand.StartGroundBattle());
        session.injectFaultAfterGroundCasualtyBookingForTesting();
        CommandOutcome faultOutcome = submit(session, new GameCommand.RetreatFromGroundCombat());
        assertThat(faultOutcome.status()).isEqualTo(CommandStatus.SESSION_FAULTED);
        assertThat(faultOutcome.reason()).isEqualTo(RejectionReason.SESSION_FAULTED);
        assertThat(faultOutcome.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.SessionFaulted.class);
        assertThat(storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow()).isEqualTo(beforeFaultSlot1);

        // 3. Verify paired non-home player colony space arrival (nextMission=3) enters SPACE_COMBAT cleanly!
        var recoverySession = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), TestImprovements.autosave(), 77L, storage);
        assertThat(submit(recoverySession, new GameCommand.OpenEntryDisk()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(recoverySession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        CampaignSnapshot baseRec =
                storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        CampaignSnapshot spaceArrival = withNonHomeForeignForce(baseRec, JADE, 3);
        loadSlot1(recoverySession, storage, spaceArrival);
        advanceHours(recoverySession, 1);
        assertThat(submit(
                                recoverySession,
                                new GameCommand.AcknowledgeNotice(
                                        noticeIdOf(active(recoverySession).pendingNotice())))
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.SPACE_COMBAT);
        submit(recoverySession, new GameCommand.RetreatFromSpaceCombat());
        assertThat(active(recoverySession).economy().spaceCombat().result().groundHandoff())
                .isFalse();
    }

    private static void advanceHours(PlaySession session, int hours) {
        for (int i = 0; i < hours; i++) {
            assertThat(submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            CommandOutcome out = submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            assertThat(out.status()).isEqualTo(CommandStatus.APPLIED);
        }
    }

    private static void stepSpaceUntilResult(PlaySession session) {
        for (int i = 0; i < 400; i++) {
            if (session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT) {
                return;
            }
            assertThat(submit(session, new GameCommand.StepSpaceCombat(40)).status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        throw new AssertionError("Expected space battle to finish");
    }

    private static void stepGroundUntilResult(PlaySession session) {
        for (int i = 0; i < 600; i++) {
            if (session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT) {
                return;
            }
            assertThat(submit(session, new GameCommand.StepGroundCombat(20)).status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        throw new AssertionError("Expected ground battle to finish");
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
            if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                submit(session, new GameCommand.DismissAlienScene());
            }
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
            case PendingNoticeView.StoryMessageLine m -> m.noticeId();
            case PendingNoticeView.CampaignAlert a -> a.noticeId();
            default -> throw new AssertionError("Unexpected notice: " + notice);
        };
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }

    private static final class TestImprovements {
        static ImprovementSelections autosave() {
            return ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        }
    }

    private static LocalForce homeLocalForce(int troopers, int laser1, int attachment3) {
        return CoreForceBuilders.localForce(
                HOME,
                "New Earth forces",
                Map.of(UnitClass.TROOPER, troopers),
                Map.of(UnitClass.TROOPER, List.of(laser1, 0, 0, attachment3)),
                10);
    }

    private static PlayerFleet orbitingSpaceAndGroundFleet(
            String name, String bodyId, int hunters, int troopers, int laser1, int attachment3) {
        return CoreForceBuilders.fleet(
                name,
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                bodyId,
                0,
                0,
                0,
                Map.of(UnitClass.HUNTER, hunters, UnitClass.TROOPER, troopers),
                Map.of(
                        UnitClass.HUNTER, List.of(hunters > 0 ? hunters * 2 : 0, 0, 0, 0),
                        UnitClass.TROOPER, List.of(laser1, 0, 0, attachment3)));
    }

    private static ForeignForce foreignForce(
            String bodyId,
            int activity,
            int active,
            int mission,
            int nextMission,
            int travel,
            int hunters,
            int troopers,
            int tanks,
            int aircraft,
            int missiles) {
        return CoreForceBuilders.foreignForce(
                bodyId,
                ForeignForceMission.values()[activity],
                ForeignForceActivity.values()[active],
                ForeignForceMission.values()[mission],
                nextMission,
                travel,
                Map.of(
                        UnitClass.HUNTER, hunters,
                        UnitClass.TROOPER, troopers,
                        UnitClass.BATTLE_TANK, tanks,
                        UnitClass.AIRCRAFT, aircraft,
                        UnitClass.MISSILE_LAUNCHER, missiles));
    }

    private static Garrison garrison(String bodyId, int hunters, int troopers, int tanks, int aircraft, int missiles) {
        return CoreForceBuilders.garrison(
                bodyId,
                Map.of(
                        UnitClass.HUNTER, hunters,
                        UnitClass.TROOPER, troopers,
                        UnitClass.BATTLE_TANK, tanks,
                        UnitClass.AIRCRAFT, aircraft,
                        UnitClass.MISSILE_LAUNCHER, missiles));
    }

    private static CampaignSnapshot withNonHomeForeignForce(
            CampaignSnapshot base, String nonHomePlayerBodyId, int nextMission) {
        return CampaignSnapshotFixture.mutate(
                base,
                f -> f.setPlayerHolding(nonHomePlayerBodyId, false)
                        .clearGarrisons()
                        .clearForeignForces()
                        .replacePlayerFleets(
                                List.of(orbitingSpaceAndGroundFleet("Picket", nonHomePlayerBodyId, 1, 0, 0, 0)))
                        .upsertForeignForce(
                                "1",
                                "morgrul",
                                nonHomePlayerBodyId,
                                ForeignForceMission.STATIONED,
                                ForeignForceMission.values()[nextMission],
                                ForeignForceActivity.STATIONED,
                                0,
                                1,
                                Map.of(UnitClass.HUNTER, 2, UnitClass.TROOPER, 10))
                        .setFleetAccess(true, List.of(true, true, true, true))
                        .clearPendingForeignLaunch());
    }

    private static CampaignSnapshot buildGroundSnapshot(
            CampaignSnapshot base,
            DefinitionCatalogue catalogue,
            int fighterGrade,
            StoryClockState clocks,
            int storyGrade,
            List<PlayerFleet> playerFleets,
            List<LocalForce> localForces,
            Map<String, Garrison> garrisonsByBodyId,
            Map<String, List<ForeignForce>> foreignByFactionId,
            Map<String, Integer> relations,
            Map<LocalActor, Integer> localAvailOverrides,
            boolean jadeSatAndSpyShip) {
        return CampaignSnapshotFixture.mutate(base, f -> {
            f.storyGrade(storyGrade)
                    .storyClocks(clocks)
                    .setFleetAccess(true, List.of(true, true, true, true))
                    .clearPendingForeignLaunch()
                    .clearLocalForces()
                    .clearGarrisons()
                    .clearForeignForces()
                    .replacePlayerFleets(playerFleets)
                    .resetAllFactions(
                            catalogue,
                            FactionRelation.UNCONTACTED,
                            Map.of(
                                    "jaanosian",
                                    FactionRelation.ELIMINATED,
                                    "morgrul",
                                    toRelation(relations.getOrDefault("morgrul", 2)),
                                    "kall",
                                    toRelation(relations.getOrDefault("kall", 6)),
                                    "phelonian",
                                    FactionRelation.NEUTRAL),
                            Map.of("jaanosian", "", "morgrul", "phoenix.p5", "kall", "mirach.p3", "phelonian", ""))
                    .setFactionRelation("jaanosian", "", false, FactionRelation.ELIMINATED)
                    .setPlayerHolding(HOME, true)
                    .setForeignHolding(JADE, "morgrul", true)
                    .setForeignHolding("phoenix.p5", "morgrul", false)
                    .setForeignHolding("mirach.p3", "kall", true);
            for (LocalForce lf : localForces) {
                f.upsertLocalForce(lf.body().taggedKey(), lf.units().counts(), lf.capacityThousands());
                lf.weapons()
                        .weapons()
                        .forEach((uc, slots) -> f.setLocalForceWeapons(
                                lf.body().taggedKey(), uc, slots.get(0), slots.get(1), slots.get(2), slots.get(3)));
            }
            for (Garrison g : garrisonsByBodyId.values()) {
                f.upsertGarrison(g.body().taggedKey(), g.units().counts());
            }
            foreignByFactionId.forEach((fid, list) -> {
                for (int i = 0; i < list.size(); i++) {
                    ForeignForce ff = list.get(i);
                    f.upsertForeignForce(
                            String.valueOf(i + 1),
                            fid,
                            ff.location().map(loc -> loc.taggedKey()).orElse(""),
                            ff.mission(),
                            ff.nextMission(),
                            ff.activity(),
                            ff.travel(),
                            ff.timer(),
                            ff.units().counts());
                }
            });
            for (String sys : List.of("amnesty", "phoenix", "mirach", "sun")) {
                f.setSystemKnowledge(sys, SystemKnowledge.EXPLORED);
            }
            for (String sys : List.of("antares", "orionis", "lyrae")) {
                f.setSystemKnowledge(sys, SystemKnowledge.HIDDEN);
            }
            for (var b : catalogue.bodies()) {
                String k = b.location().taggedKey();
                if (b.parentRef().isEmpty()) {
                    f.setPlanetKnowledge(k, PlanetKnowledge.EXPLORED);
                }
                boolean surveyed = !Set.of("antares", "orionis", "lyrae")
                        .contains(b.location().system().value());
                int info = HOME.equals(k) ? 100 : (JADE.equals(k) ? 60 : 45);
                f.setBodyKnowledge(k, surveyed, surveyed ? info : 0, surveyed);
            }
            if (jadeSatAndSpyShip) {
                f.setDeployment(JADE, 0, 0, SatelliteState.SPY, 1);
            }
            f.editOpeningRecords(rec -> {
                var avail = new EnumMap<LocalActor, Integer>(LocalActor.class);
                avail.putAll(SpaceLocalState.initial().availabilityMap());
                avail.putAll(localAvailOverrides);
                return rec.toBuilder().localAvailability(avail).build();
            });
            for (var inv : catalogue.inventions()) {
                String id = inv.id().value();
                if ("pirate-ship".equals(id)) {
                    f.markInvention(id, ResearchKnowledge.UNKNOWN, -1);
                } else {
                    boolean done = Set.of("radio", "hyperspace-drive", "hunter", "laser-cannon")
                            .contains(id);
                    f.markInvention(id, done ? ResearchKnowledge.DONE : ResearchKnowledge.UNKNOWN, -1);
                }
            }
            if (base.strategic().records().colonies().isEmpty()) {
                f.setColonyRecord(HOME, true, 5_000, 60, 1, 30.0, ColonyHazardState.NONE, 0);
            }
            f.appointRole(StaffRole.FIGHTER, fighterGrade >= 2 ? "kyle-douglas" : "michael-james", 40);
            f.editEconomy(eco -> eco.toBuilder().starterTasks(List.of()).build());
        });
    }

    private static int localTroopers(StrategicState strategic, String bodyKey) {
        return strategic.forces().localForces().stream()
                .filter(e -> bodyKey.equals(e.value().body().taggedKey()))
                .findFirst()
                .map(e -> e.value().units().counts().getOrDefault(UnitClass.TROOPER, 0))
                .orElse(0);
    }

    private static int localTrooperWeaponSlot(StrategicState strategic, String bodyKey, int slotIndex) {
        return strategic.forces().localForces().stream()
                .filter(e -> bodyKey.equals(e.value().body().taggedKey()))
                .findFirst()
                .map(e -> e.value()
                        .weapons()
                        .weapons()
                        .getOrDefault(UnitClass.TROOPER, List.of(0, 0, 0, 0))
                        .get(slotIndex))
                .orElse(0);
    }

    private static boolean hasLocalForce(StrategicState strategic, String bodyKey) {
        return strategic.forces().localForces().stream()
                .anyMatch(e -> bodyKey.equals(e.value().body().taggedKey()));
    }

    private static int localForceCapacity(StrategicState strategic, String bodyKey) {
        return strategic.forces().localForces().stream()
                .filter(e -> bodyKey.equals(e.value().body().taggedKey()))
                .map(e -> e.value().capacityThousands())
                .findFirst()
                .orElse(0);
    }

    private static boolean isOwnedByPlayer(Politics politics, String bodyKey) {
        return politics.ownership().stream()
                .anyMatch(h -> bodyKey.equals(h.body().taggedKey()) && h.owner() instanceof Politics.Player);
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
