package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.Forces;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.CampaignSnapshotInspector;
import org.openreunion.testing.CoreForceBuilders;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class SpaceCombatSessionTest {
    @Test
    @DisplayName(
            "Wave 1-3 wins book survivors before the result summary, clear open-wave guards before notices 16/19, defer Spy unlock until line 19 ACK, and validate matching END identity")
    void wavesBookPreResultEnforceMatchingEndAndAdvanceStoryOnAck() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                41L,
                storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        CampaignSnapshot wave2Seed = withDefenceEncounterSnapshot(
                base,
                catalogue,
                1,
                List.of(orbitingHunterFleet("Strike 1", "amnesty.p7", 20, 40, 20)),
                List.of(new ForeignForceSeed("morgrul", 1L, "amnesty.p7", 2, 1, 2, 2)),
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallDone(true)
                        .morgrulAttack1Done(true)
                        .morgrulAttack2Done(true)
                        .morgrulAttack2Open(true)
                        .firstBattleWon(false)
                        .build(),
                1);
        loadSlot1(session, storage, wave2Seed);

        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        CommandOutcome entered = submit(session, new GameCommand.InitiateSpaceAttack("amnesty.p7", "morgrul", 1));
        assertThat(entered.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(storage.hasSlot(new SaveSlot.RollingSlot())).isTrue();

        assertThat(submit(session, new GameCommand.RequestSave(2, "mid-combat"))
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();

        stepUntilResult(session);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        SpaceCombatView.SpaceCombatResultView resultView =
                active(session).economy().spaceCombat().result();
        assertThat(resultView.active()).isTrue();
        assertThat(resultView.playerWon()).isTrue();
        assertThat(resultView.retreated()).isFalse();
        assertThat(resultView.hostileLosses().getFirst()).isBetween(1, 2);

        // Pre-result survivor booking ALREADY updated Morgrul Force 1 BEFORE EndSpaceBattle!
        int bookedMorgrulHunters = foreignForceHunters(
                session.campaignDiagnostics().orElseThrow().strategic().forces(), "morgrul", 1);
        assertThat(bookedMorgrulHunters)
                .isEqualTo(2 - resultView.hostileLosses().getFirst());

        // Stale or mismatched EndSpaceBattle IDs reject cleanly without altering state.
        assertThat(submit(session, new GameCommand.EndSpaceBattle(resultView.battleId() + 99, resultView.resultId()))
                        .reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(submit(session, new GameCommand.EndSpaceBattle(resultView.battleId(), resultView.resultId() + 99))
                        .reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();
        assertThat(submit(session, new GameCommand.QuickSave()).reason()).isEqualTo(RejectionReason.WRONG_PHASE);

        CommandOutcome ended =
                submit(session, new GameCommand.EndSpaceBattle(resultView.battleId(), resultView.resultId()));
        assertThat(ended.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(ended.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Repeated END on COMMAND_ROOM rejects as WRONG_PHASE.
        assertThat(submit(session, new GameCommand.EndSpaceBattle(resultView.battleId(), resultView.resultId()))
                        .reason())
                .isEqualTo(RejectionReason.WRONG_PHASE);

        // Before line 16 ACK: morgrulAttack2Open is ALREADY false, storyGrade is still 2 (<3), save stays deferred!
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        msg -> assertThat(msg.lineNumber()).isEqualTo(16));
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();

        CommandOutcome ack16 = submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        assertThat(ack16.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(((CampaignView.Active) ack16.projection().campaign()).storyGrade())
                .isEqualTo(3);

        assertThat(submit(session, new GameCommand.DismissAlienScene())
                        .projection()
                        .activeScreen())
                .isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isTrue();

        CampaignSnapshot savedAfterWave2 =
                storage.snapshotOf(new SaveSlot.ManualSlot(2)).orElseThrow();
        assertThat(savedAfterWave2.strategic().economy().storyClocks().firstBattleWon())
                .isTrue();
        assertThat(savedAfterWave2.strategic().economy().storyClocks().morgrulAttack2Open())
                .isFalse();
        assertThat(ideaHoursOf(savedAfterWave2, "twin-laser-gun")).isBetween(20, 39);
        assertThat(ideaHoursOf(savedAfterWave2, "trooper")).isBetween(90, 139);
        assertThat(ideaHoursOf(savedAfterWave2, "tractor-beam")).isEqualTo(3);

        // Wave 3 win -> clears morgrulAttack3Open BEFORE line 19; Spy stays 1 until line 19 ACK!
        CampaignSnapshot wave3Seed = withDefenceEncounterSnapshot(
                savedAfterWave2,
                catalogue,
                2,
                List.of(orbitingHunterFleet("Strike 1", "amnesty.p7", 20, 40, 20)),
                List.of(new ForeignForceSeed("morgrul", 2L, "amnesty.p7", 2, 1, 2, 2)),
                savedAfterWave2.strategic().economy().storyClocks().toBuilder()
                        .morgrulAttack3Done(true)
                        .morgrulAttack3Open(true)
                        .morgrulAttack3Timer(0)
                        .build(),
                1);
        loadSlot1(session, storage, wave3Seed);
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateSpaceAttack("amnesty.p7", "morgrul", 1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilResult(session);
        SpaceCombatView.SpaceCombatResultView w3Result =
                active(session).economy().spaceCombat().result();
        assertThat(w3Result.playerWon()).isTrue();
        assertThat(submit(session, new GameCommand.EndSpaceBattle(w3Result.battleId(), w3Result.resultId()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        // Un-ACKed line 19: morgrulAttack3Open is already cleared, while Spy stays 1 and morgrulAttack3Won stays false!
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        msg -> assertThat(msg.lineNumber()).isEqualTo(19));
        var preAckDiag = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(preAckDiag.economy().storyClocks().morgrulAttack3Open()).isFalse();
        assertThat(preAckDiag.economy().storyClocks().morgrulAttack3Won()).isFalse();
        assertThat(preAckDiag.records().localAvailability().get(LocalActor.SPY)).isEqualTo(1);

        submit(session, new GameCommand.RequestSave(3, "wave3-post-ack"));
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(3))).isFalse();

        CommandOutcome ack19 = submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        assertThat(ack19.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
        submit(session, new GameCommand.DismissAlienScene());
        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(3))).isTrue();
        CampaignSnapshot afterWave3Ack =
                storage.snapshotOf(new SaveSlot.ManualSlot(3)).orElseThrow();
        assertThat(afterWave3Ack.storyGrade()).isEqualTo(4);
        assertThat(afterWave3Ack.strategic().economy().storyClocks().morgrulAttack3Open())
                .isFalse();
        assertThat(afterWave3Ack.strategic().economy().storyClocks().morgrulAttack3Won())
                .isTrue();
        assertThat(afterWave3Ack.strategic().records().localAvailability().get(LocalActor.SPY))
                .isEqualTo(2);
        assertThat(ideaHoursOf(afterWave3Ack, "spy-satellite")).isBetween(30, 39);
        assertThat(ideaHoursOf(afterWave3Ack, "spy-ship")).isBetween(500, 599);

        // Winning in SUN unlocks MKA_CONTACT availability 2.
        CampaignSnapshot sunSeed = withDefenceEncounterSnapshot(
                afterWave3Ack,
                catalogue,
                2,
                List.of(orbitingHunterFleet("Sun Strike", "sun.p1", 20, 40, 20)),
                List.of(new ForeignForceSeed("morgrul", 3L, "sun.p1", 2, 1, 2, 2)),
                afterWave3Ack.strategic().economy().storyClocks(),
                1);
        loadSlot1(session, storage, sunSeed);
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateSpaceAttack("sun.p1", "morgrul", 1))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilResult(session);
        SpaceCombatView.SpaceCombatResultView sunResult =
                active(session).economy().spaceCombat().result();
        assertThat(submit(session, new GameCommand.EndSpaceBattle(sunResult.battleId(), sunResult.resultId()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        submit(session, new GameCommand.RequestSave(4, "after-sun"));
        assertThat(storage.snapshotOf(new SaveSlot.ManualSlot(4))
                        .orElseThrow()
                        .strategic()
                        .records()
                        .localAvailability()
                        .get(LocalActor.MKA_CONTACT))
                .isEqualTo(2);
    }

    @Test
    @DisplayName(
            "Phoenix 1 arrival ACK opens Prisoner Talk (Talk 6), Q2/Q5 update Kall betrayal and Attack 3 delay, terminal exit emits blocking line 48, and fault injection preserves Slot 0")
    void phoenixPrisonerTalkKallCancelDelayLine48AndFaultContainment() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                77L,
                storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        var arrivingFleet = arrivingHunterFleet("Phoenix Scout", "phoenix.p1", 1, 8, 10, 0);
        CampaignSnapshot phoenixSeed = withDefenceEncounterSnapshot(
                base,
                catalogue,
                1,
                List.of(arrivingFleet),
                List.of(
                        new ForeignForceSeed("kall", 1L, "amnesty.p5", 1, 0, 0, 0),
                        new ForeignForceSeed("kall", 2L, "phoenix.p5", 2, 1, 0, 5)),
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallDone(true)
                        .driftingShipDone(true)
                        .driftingShipArmed(true)
                        .kallFirstClockDone(true)
                        .kallTurnTimer(300)
                        .morgrulAttack3Timer(120)
                        .build(),
                0);
        loadSlot1(session, storage, phoenixSeed);

        assertThat(submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdvanceOpportunity(Phase.HELD))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        PendingNoticeView notice18 = active(session).pendingNotice();
        assertThat(notice18)
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        n -> assertThat(n.lineNumber()).isEqualTo(18));
        CommandOutcome ack18 = submit(session, new GameCommand.AcknowledgeNotice(noticeIdOf(notice18)));
        assertThat(ack18.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
        var talk1 = (ActiveInteractionView.AlienTalk)
                active(session).economy().diplomacy().interaction();
        assertThat(talk1.talkId()).isEqualTo(6);
        assertThat(talk1.menuNumber()).isEqualTo(1);
        assertThat(talk1.questions()).containsExactly(1, 2, 3);

        // Q2 cancels Kall betrayal and retargets Kall force 2 towards mirach.p3; opens Menu 2.
        assertThat(submit(session, new GameCommand.AnswerAlienTalk(2)).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AcknowledgeAlienTalkReply()).status())
                .isEqualTo(CommandStatus.APPLIED);
        var talk2 = (ActiveInteractionView.AlienTalk)
                active(session).economy().diplomacy().interaction();
        assertThat(talk2.menuNumber()).isEqualTo(2);

        // Q4 -> Menu 3.
        assertThat(submit(session, new GameCommand.AnswerAlienTalk(4)).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AcknowledgeAlienTalkReply()).status())
                .isEqualTo(CommandStatus.APPLIED);
        var talk3 = (ActiveInteractionView.AlienTalk)
                active(session).economy().diplomacy().interaction();
        assertThat(talk3.menuNumber()).isEqualTo(3);

        // Q5 delays MorgrulAttack3Timer by +250; reply ACK finishes Talk 6 -> COMMAND_ROOM with blocking line 48!
        assertThat(submit(session, new GameCommand.AnswerAlienTalk(5)).status()).isEqualTo(CommandStatus.APPLIED);
        CommandOutcome exitAck = submit(session, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(exitAck.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        PendingNoticeView notice48 = active(session).pendingNotice();
        assertThat(notice48).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, n -> {
            assertThat(n.lineNumber()).isEqualTo(48);
            assertThat(n.subjectId()).isEqualTo("morgrul");
        });
        assertThat(submit(session, new GameCommand.AcknowledgeNotice(noticeIdOf(notice48)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestSave(5, "post-talk-6"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CampaignSnapshot postTalk6 =
                storage.snapshotOf(new SaveSlot.ManualSlot(5)).orElseThrow();
        assertThat(postTalk6.strategic().economy().storyClocks().kallTurnCancelled())
                .isTrue();
        assertThat(postTalk6.strategic().economy().storyClocks().kallTurnTimer())
                .isZero();
        assertThat(postTalk6.strategic().economy().storyClocks().morgrulAttack3Timer())
                .isGreaterThan(350);
        assertThat(foreignForceLocationId(postTalk6, "kall", 2)).contains("mirach.p3");
        assertThat(foreignForceActivity(postTalk6, "kall", 2)).isEqualTo(ForeignForceActivity.IN_TRANSIT);

        // Post-booking fault containment + conditional ground handoff boundary!
        CampaignSnapshot faultSeed = withDefenceEncounterSnapshot(
                postTalk6,
                catalogue,
                2,
                List.of(orbitingHunterFleet("Assault Team", "amnesty.p7", 20, 40, 20)),
                List.of(new ForeignForceSeed("morgrul", 1L, "amnesty.p7", 2, 1, 0, 2)),
                postTalk6.strategic().economy().storyClocks(),
                1);
        loadSlot1(session, storage, faultSeed);
        assertThat(submit(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", "amnesty.p7"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CampaignSnapshot beforeFaultSlot1 =
                storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
        CampaignSnapshot beforeFaultRolling =
                storage.snapshotOf(new SaveSlot.RollingSlot()).orElseThrow();
        assertThat(submit(session, new GameCommand.RequestSave(1, "deferred-over-slot1"))
                        .projection()
                        .saveRequestStatus())
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow()).isEqualTo(beforeFaultSlot1);
        session.injectFaultAfterSpaceCasualtyBookingForTesting();
        CommandOutcome faulted = submit(session, new GameCommand.RetreatFromSpaceCombat());
        assertThat(faulted.status()).isEqualTo(CommandStatus.SESSION_FAULTED);
        assertThat(faulted.reason()).isEqualTo(RejectionReason.SESSION_FAULTED);
        assertThat(storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow()).isEqualTo(beforeFaultSlot1);
        assertThat(storage.snapshotOf(new SaveSlot.RollingSlot()).orElseThrow()).isEqualTo(beforeFaultRolling);

        // Both prior manual Slot 1 and rolling Slot 0 remain cleanly reloadable and preserve pre-battle forces!
        var recoveredManual = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                78L,
                storage);
        assertThat(submit(recoveredManual, new GameCommand.OpenEntryDisk()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(recoveredManual, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(foreignForceHunters(
                        recoveredManual
                                .campaignDiagnostics()
                                .orElseThrow()
                                .strategic()
                                .forces(),
                        "morgrul",
                        1))
                .isEqualTo(2);

        var recovered = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                78L,
                storage);
        assertThat(submit(recovered, new GameCommand.OpenEntryDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(recovered, new GameCommand.LoadSave(new SaveSlot.RollingSlot()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(foreignForceHunters(
                        recovered
                                .campaignDiagnostics()
                                .orElseThrow()
                                .strategic()
                                .forces(),
                        "morgrul",
                        1))
                .isEqualTo(2);

        // Player wins ground-mode battle -> EndSpaceBattle transitions cleanly into GROUND_ASSIGNMENT!
        assertThat(submit(recovered, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(recovered, new GameCommand.InitiateGroundAssault("1", "amnesty.p7"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        stepUntilResult(recovered);
        SpaceCombatView.SpaceCombatResultView groundResult =
                active(recovered).economy().spaceCombat().result();
        assertThat(groundResult.playerWon()).isTrue();
        assertThat(groundResult.groundHandoff()).isTrue();
        CommandOutcome groundEnd =
                submit(recovered, new GameCommand.EndSpaceBattle(groundResult.battleId(), groundResult.resultId()));
        assertThat(groundEnd.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(groundEnd.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
        var assignment = ((CampaignView.Active) groundEnd.projection().campaign())
                .economy()
                .groundCombat()
                .pendingAssignment();
        assertThat(assignment.active()).isTrue();
        assertThat(assignment.playerAttack()).isTrue();
        assertThat(assignment.battleBodyId()).isEqualTo("amnesty.p7");
    }

    private static void stepUntilResult(PlaySession session) {
        for (int i = 0; i < 400; i++) {
            if (session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT) {
                return;
            }
            CommandOutcome out = submit(session, new GameCommand.StepSpaceCombat(40));
            assertThat(out.status()).isEqualTo(CommandStatus.APPLIED);
        }
        throw new AssertionError("Expected battle to finish into SPACE_COMBAT_RESULT");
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

    private static String noticeIdOf(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.StoryMessageLine line -> line.noticeId();
            case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
            default -> throw new IllegalStateException("Unexpected notice: " + notice);
        };
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }

    private record ForeignForceSeed(
            String factionId, long sequence, String bodyId, int activity, int active, int mission, int hunters) {}

    private static CampaignSnapshot withDefenceEncounterSnapshot(
            CampaignSnapshot base,
            DefinitionCatalogue catalogue,
            int fighterGrade,
            List<PlayerFleet> playerFleets,
            List<ForeignForceSeed> foreignSeeds,
            StoryClockState clocks,
            int morgrulRelation) {
        return CampaignSnapshotFixture.mutate(base, f -> {
            f.storyGrade(Math.max(2, base.storyGrade()))
                    .storyClocks(clocks)
                    .setFleetAccess(true, List.of(true, true, true, true))
                    .clearPendingForeignLaunch()
                    .clearGarrisons()
                    .clearForeignForces()
                    .replacePlayerFleets(playerFleets)
                    .resetAllFactions(
                            catalogue,
                            FactionRelation.UNCONTACTED,
                            Map.of(
                                    "jaanosian", FactionRelation.ELIMINATED,
                                    "morgrul", toRelation(morgrulRelation),
                                    "kall", FactionRelation.ALLIED,
                                    "phelonian", FactionRelation.NEUTRAL),
                            Map.of("jaanosian", "", "morgrul", "phoenix.p5", "kall", "mirach.p3", "phelonian", ""))
                    .setFactionRelation("jaanosian", "", false, FactionRelation.ELIMINATED)
                    .setPlayerHolding("amnesty.p5", true)
                    .setForeignHolding("amnesty.p7", "morgrul", true)
                    .setForeignHolding("phoenix.p5", "morgrul", false)
                    .setForeignHolding("mirach.p3", "kall", true);
            for (ForeignForceSeed s : foreignSeeds) {
                f.upsertForeignForce(
                        String.valueOf(s.sequence()),
                        s.factionId(),
                        s.bodyId(),
                        ForeignForceMission.values()[s.activity()],
                        ForeignForceMission.values()[s.mission()],
                        ForeignForceActivity.values()[s.active()],
                        0,
                        0,
                        Map.of(UnitClass.HUNTER, s.hunters()));
            }
            for (String sys : List.of("amnesty", "phoenix", "mirach", "sun")) {
                f.setSystemKnowledge(sys, SystemKnowledge.EXPLORED);
            }
            var infoMap = Map.of(
                    "amnesty.p5", 100,
                    "amnesty.p7", 60,
                    "phoenix.p1", 30,
                    "phoenix.p5", 30,
                    "mirach.p3", 30,
                    "sun.p1", 40);
            for (var b : catalogue.bodies()) {
                if (b.parentRef().isEmpty()) {
                    f.setPlanetKnowledge(b.location().taggedKey(), PlanetKnowledge.EXPLORED);
                }
                int info = infoMap.getOrDefault(b.location().taggedKey(), 0);
                f.setBodyKnowledge(b.location().taggedKey(), info > 0, info, info > 0);
            }
            f.appointRole(StaffRole.FIGHTER, fighterGrade >= 2 ? "kyle-douglas" : "michael-james", 40);
            for (var inv : catalogue.inventions()) {
                boolean done = Set.of("radio", "hyperspace-drive", "hunter", "laser-cannon")
                        .contains(inv.id().value());
                f.markInvention(inv.id().value(), done ? ResearchKnowledge.DONE : ResearchKnowledge.UNKNOWN, -1);
            }
            if (base.strategic().records().colonies().isEmpty()) {
                f.setColonyRecord("amnesty.p5", true, 5_000, 60, 1, 30.0, ColonyHazardState.NONE, 0);
            }
            f.editEconomy(eco -> eco.toBuilder().starterTasks(List.of()).build());
        });
    }

    private static PlayerFleet orbitingHunterFleet(
            String name, String bodyId, int hunters, int laserCount, int twinLaserCount) {
        return CoreForceBuilders.fleet(
                name,
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                bodyId,
                0,
                0,
                0,
                Map.of(UnitClass.HUNTER, hunters),
                Map.of(UnitClass.HUNTER, List.of(laserCount, twinLaserCount, 0, 0)));
    }

    private static PlayerFleet arrivingHunterFleet(
            String name, String targetBodyId, int remainingHours, int hunters, int laserCount, int twinLaserCount) {
        return CoreForceBuilders.fleet(
                name,
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                targetBodyId,
                0,
                0,
                remainingHours,
                Map.of(UnitClass.HUNTER, hunters),
                Map.of(UnitClass.HUNTER, List.of(laserCount, twinLaserCount, 0, 0)));
    }

    private static int foreignForceHunters(Forces forces, String factionId, long sequence) {
        return forces.foreignForces().stream()
                .filter(e -> factionId.equals(e.id().ownerScope()) && e.id().sequence() == sequence)
                .findFirst()
                .map(e -> e.value().units().counts().getOrDefault(UnitClass.HUNTER, 0))
                .orElseThrow();
    }

    private static Optional<String> foreignForceLocationId(CampaignSnapshot snapshot, String factionId, long sequence) {
        return snapshot.strategic().forces().foreignForces().stream()
                .filter(e -> factionId.equals(e.id().ownerScope()) && e.id().sequence() == sequence)
                .flatMap(e -> e.value().location().stream())
                .map(b -> b.toBodyId().value())
                .findFirst();
    }

    private static ForeignForceActivity foreignForceActivity(
            CampaignSnapshot snapshot, String factionId, long sequence) {
        return CampaignSnapshotInspector.foreignForceActivity(snapshot, factionId, sequence);
    }

    private static int ideaHoursOf(CampaignSnapshot snapshot, String inventionId) {
        return CampaignSnapshotInspector.ideaHoursOf(snapshot, inventionId);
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
