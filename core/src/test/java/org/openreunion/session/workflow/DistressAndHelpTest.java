package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.ForeignStart;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class DistressAndHelpTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId PHOENIX = new SystemId("phoenix");
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef.Planet JADE = BodyRef.planet(AMNESTY, 7);
    private static final BodyRef.Planet PHOENIX_1 = BodyRef.planet(PHOENIX, 1);
    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId MORGRUL = new FactionId("morgrul");

    @Test
    @DisplayName(
            "Distress timer with Communicator DONE emits line 10, sets fall=200+word(50) & Morgrul=50+word(20), ticks both once in full hour, then enters Talk 4 after rolling autosave")
    void distressWithCommunicatorSettlesFullHourBeforeEnteringTalk4() {
        var catalogue = CoreTestCatalogues.diplomacy();
        var tape = new ScriptedHeadRandom(
                List.of(new DrawTapeEntry.Word(50, 12), new DrawTapeEntry.Word(20, 7)), new ReunionLcg32(551L));

        var rig = buildRig(
                catalogue,
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                Map.of(new InventionId("communicator"), ResearchKnowledge.DONE),
                "",
                0,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosTimer(1)
                        .jaanosianFallTimer(80)
                        .build(),
                4,
                PHOENIX_1,
                tape);

        advanceHourWaitNoAck(rig);
        assertThat(active(rig).pendingNotice())
                .isEqualTo(new PendingNoticeView.StoryMessageLine("notice#1", 10, "jaanosian"));

        // Before ACK: jaanosianSosDone false, fall timer untouched, Morgrul Force 1 still at phoenix.p1.
        StoryClockState beforeAck = rig.lock.supplyLocked(() -> rig.campaign.storyClocks());
        assertThat(beforeAck.jaanosianSosDone()).isFalse();
        assertThat(beforeAck.jaanosianFallTimer()).isEqualTo(80);
        assertThat(morgrulForce1(rig).location()).contains(PHOENIX_1);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);

        // ACK commits SOS consequences, runs step 5 & FOREIGN_FORCE_TRAVEL in same hour, then opens Talk 4 + autosave.
        assertApplied(rig, new GameCommand.AcknowledgeNotice("notice#1"));
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(rig.saves.kindOf(new SaveSlot.RollingSlot())).contains(SaveKind.AUTOSAVE);
        assertThat(tape.scriptedRemaining()).isZero();

        StoryClockState afterAck = rig.lock.supplyLocked(() -> rig.campaign.storyClocks());
        assertThat(afterAck.jaanosianSosDone()).isTrue();
        assertThat(afterAck.jaanosianFallTimer()).isEqualTo(211);
        ForeignForce mf1 = morgrulForce1(rig);
        assertThat(mf1.location()).contains(JADE);
        assertThat(mf1.activity()).isEqualTo(ForeignForceActivity.IN_TRANSIT);
        assertThat(mf1.travel()).isEqualTo(56);

        assertThat(active(rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 1, List.of(1), false, 0, 0));
    }

    @Test
    @DisplayName(
            "Distress without Communicator emits line 6 without opening Talk 4 even if Communicator completes later in RESEARCH, and skips Morgrul draw when already at Jade")
    void distressWithoutCommunicatorAndSameHourResearchAndAlreadyAtJadeMorgrul() {
        var catalogue = CoreTestCatalogues.diplomacy();
        var rig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                Map.of(new InventionId("communicator"), ResearchKnowledge.DEVELOPING),
                "communicator",
                1,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosTimer(1)
                        .jaanosianFallTimer(99)
                        .build(),
                0,
                JADE,
                new ReunionLcg32(555L));

        advanceHourWaitNoAck(rig);
        assertThat(active(rig).pendingNotice())
                .isEqualTo(new PendingNoticeView.StoryMessageLine("notice#1", 6, "jaanosian"));

        long drawsBeforeAck = rig.lock.supplyLocked(() -> rig.campaign.drawCount());
        assertApplied(rig, new GameCommand.AcknowledgeNotice("notice#1"));
        // 1 draw for fallTimer (200 + word(50)), 0 draws for Morgrul Force 1 already at Jade.
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.drawCount()) - drawsBeforeAck)
                .isEqualTo(1L);

        // Same-hour RESEARCH completes communicator -> ResearchCompleted emitted, Talk 4 must NOT open!
        assertThat(active(rig).pendingNotice())
                .isEqualTo(new PendingNoticeView.ResearchCompleted("notice#2", "communicator"));
        assertApplied(rig, new GameCommand.AcknowledgeNotice("notice#2"));
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.storyClocks().jaanosianSosDone()))
                .isTrue();

        // Hostile relation (1..2) suppresses SOS trigger even when timer > 0.
        var hostileRig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                Map.of(new InventionId("communicator"), ResearchKnowledge.DONE),
                "",
                0,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosTimer(1)
                        .jaanosianFallTimer(99)
                        .build(),
                2,
                PHOENIX_1,
                new ReunionLcg32(556L));
        advanceAndAckAll(hostileRig);
        assertThat(hostileRig.lock.supplyLocked(
                        () -> hostileRig.campaign.storyClocks().jaanosianSosTimer()))
                .isEqualTo(1);
    }

    @Test
    @DisplayName(
            "Talk 4 grants Hunter, Laser Cannon, and Army access before reply ACK on q4/q5, keeps fall timer intact, and exits without grant on q6")
    void talk4BranchesGrantMilitaryHelpBeforeAckAndRefuseOnQ6() {
        var catalogue = CoreTestCatalogues.diplomacy();

        // q1 -> m2 -> q3 -> m4 -> q5 -> grant Hunter + Laser Cannon + Army BEFORE reply ACK!
        var grantRig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                Map.of(
                        new InventionId("communicator"), ResearchKnowledge.DONE,
                        new InventionId("hunter"), ResearchKnowledge.UNKNOWN,
                        new InventionId("laser-cannon"), ResearchKnowledge.UNKNOWN),
                "",
                0,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallTimer(150)
                        .build(),
                4,
                PHOENIX_1,
                new ReunionLcg32(601L));
        grantRig.lock.runLocked(() -> {
            grantRig.campaign.enterTestAlienTalk(4);
            grantRig.preState.activeScreen(NavigationScreen.ALIEN_TALK);
        });
        assertThat(active(grantRig).economy().fleets().groupKindPermissions())
                .containsExactly(false, true, false, false);

        assertApplied(grantRig, new GameCommand.AnswerAlienTalk(1));
        assertThat(active(grantRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 1, List.of(1), true, 2, 2));
        assertApplied(grantRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(active(grantRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 2, List.of(2, 3), false, 0, 0));

        assertApplied(grantRig, new GameCommand.AnswerAlienTalk(3));
        assertThat(active(grantRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 2, List.of(2, 3), true, 4, 4));
        assertApplied(grantRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(active(grantRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 4, List.of(4, 5, 6), false, 0, 0));

        assertApplied(grantRig, new GameCommand.AnswerAlienTalk(5));
        assertThat(active(grantRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 4, List.of(4, 5, 6), true, 6, 0));
        assertThat(projectById(grantRig, "hunter").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(projectById(grantRig, "laser-cannon").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active(grantRig).economy().fleets().groupKindPermissions())
                .containsExactly(true, true, false, false);
        assertThat(grantRig.lock.supplyLocked(
                        () -> grantRig.campaign.storyClocks().jaanosianFallTimer()))
                .isEqualTo(150);

        assertApplied(grantRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(screenOf(grantRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);

        // q2 -> m3 -> q6 -> reply 7, exit WITHOUT any grants.
        var refuseRig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                Map.of(
                        new InventionId("communicator"), ResearchKnowledge.DONE,
                        new InventionId("hunter"), ResearchKnowledge.UNKNOWN,
                        new InventionId("laser-cannon"), ResearchKnowledge.UNKNOWN),
                "",
                0,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallTimer(150)
                        .build(),
                4,
                PHOENIX_1,
                new ReunionLcg32(602L));
        refuseRig.lock.runLocked(() -> {
            refuseRig.campaign.enterTestAlienTalk(4);
            refuseRig.preState.activeScreen(NavigationScreen.ALIEN_TALK);
        });
        assertApplied(refuseRig, new GameCommand.AnswerAlienTalk(1));
        assertApplied(refuseRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(refuseRig, new GameCommand.AnswerAlienTalk(2));
        assertThat(active(refuseRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 2, List.of(2, 3), true, 3, 3));
        assertApplied(refuseRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(active(refuseRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 3, List.of(4, 5, 6), false, 0, 0));
        assertApplied(refuseRig, new GameCommand.AnswerAlienTalk(6));
        assertThat(active(refuseRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 3, List.of(4, 5, 6), true, 7, 0));
        assertThat(projectById(refuseRig, "hunter").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(projectById(refuseRig, "laser-cannon").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(active(refuseRig).economy().fleets().groupKindPermissions())
                .containsExactly(false, true, false, false);
        assertApplied(refuseRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(screenOf(refuseRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    @Test
    @DisplayName(
            "Talk 4 q4 and Menu 3 q4/q5 grant Hunter, Laser Cannon, and Army before reply ACK, while wrong-menu, duplicate answers, and premature ACK reject cleanly")
    void talk4Q4Menu3AndRejectionCases() {
        var catalogue = CoreTestCatalogues.diplomacy();

        // q1 -> m2 -> q2 -> m3 -> q4 -> grants BEFORE ACK; plus rejection checks on m1, m3, and locked reply.
        var menu3Q4Rig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                Map.of(
                        new InventionId("communicator"), ResearchKnowledge.DONE,
                        new InventionId("hunter"), ResearchKnowledge.UNKNOWN,
                        new InventionId("laser-cannon"), ResearchKnowledge.UNKNOWN),
                "",
                0,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallTimer(150)
                        .build(),
                4,
                PHOENIX_1,
                new ReunionLcg32(603L));
        menu3Q4Rig.lock.runLocked(() -> {
            menu3Q4Rig.campaign.enterTestAlienTalk(4);
            menu3Q4Rig.preState.activeScreen(NavigationScreen.ALIEN_TALK);
        });
        assertRejected(menu3Q4Rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertRejected(menu3Q4Rig, new GameCommand.AnswerAlienTalk(5));
        assertApplied(menu3Q4Rig, new GameCommand.AnswerAlienTalk(1));
        assertRejected(menu3Q4Rig, new GameCommand.AnswerAlienTalk(1));
        assertApplied(menu3Q4Rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertRejected(menu3Q4Rig, new GameCommand.AnswerAlienTalk(4));
        assertApplied(menu3Q4Rig, new GameCommand.AnswerAlienTalk(2));
        assertApplied(menu3Q4Rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(active(menu3Q4Rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 3, List.of(4, 5, 6), false, 0, 0));

        assertApplied(menu3Q4Rig, new GameCommand.AnswerAlienTalk(4));
        assertThat(active(menu3Q4Rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 3, List.of(4, 5, 6), true, 5, 0));
        assertThat(projectById(menu3Q4Rig, "hunter").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(projectById(menu3Q4Rig, "laser-cannon").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active(menu3Q4Rig).economy().fleets().groupKindPermissions())
                .containsExactly(true, true, false, false);
        assertThat(menu3Q4Rig.lock.supplyLocked(
                        () -> menu3Q4Rig.campaign.storyClocks().jaanosianFallTimer()))
                .isEqualTo(150);
        assertApplied(menu3Q4Rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(screenOf(menu3Q4Rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Menu 3 -> q5 and Menu 4 -> q4 also grant before ACK and exit cleanly.
        var menu3Q5Rig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                Map.of(
                        new InventionId("communicator"), ResearchKnowledge.DONE,
                        new InventionId("hunter"), ResearchKnowledge.UNKNOWN,
                        new InventionId("laser-cannon"), ResearchKnowledge.UNKNOWN),
                "",
                0,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallTimer(150)
                        .build(),
                4,
                PHOENIX_1,
                new ReunionLcg32(604L));
        menu3Q5Rig.lock.runLocked(() -> {
            menu3Q5Rig.campaign.enterTestAlienTalk(4);
            menu3Q5Rig.preState.activeScreen(NavigationScreen.ALIEN_TALK);
        });
        assertApplied(menu3Q5Rig, new GameCommand.AnswerAlienTalk(1));
        assertApplied(menu3Q5Rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(menu3Q5Rig, new GameCommand.AnswerAlienTalk(2));
        assertApplied(menu3Q5Rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(menu3Q5Rig, new GameCommand.AnswerAlienTalk(5));
        assertThat(active(menu3Q5Rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 3, List.of(4, 5, 6), true, 6, 0));
        assertThat(projectById(menu3Q5Rig, "hunter").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(projectById(menu3Q5Rig, "laser-cannon").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active(menu3Q5Rig).economy().fleets().groupKindPermissions())
                .containsExactly(true, true, false, false);
        assertApplied(menu3Q5Rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(screenOf(menu3Q5Rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);

        var menu4Q4Rig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                Map.of(
                        new InventionId("communicator"), ResearchKnowledge.DONE,
                        new InventionId("hunter"), ResearchKnowledge.UNKNOWN,
                        new InventionId("laser-cannon"), ResearchKnowledge.UNKNOWN),
                "",
                0,
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallTimer(150)
                        .build(),
                4,
                PHOENIX_1,
                new ReunionLcg32(605L));
        menu4Q4Rig.lock.runLocked(() -> {
            menu4Q4Rig.campaign.enterTestAlienTalk(4);
            menu4Q4Rig.preState.activeScreen(NavigationScreen.ALIEN_TALK);
        });
        assertApplied(menu4Q4Rig, new GameCommand.AnswerAlienTalk(1));
        assertApplied(menu4Q4Rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(menu4Q4Rig, new GameCommand.AnswerAlienTalk(3));
        assertApplied(menu4Q4Rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(active(menu4Q4Rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 4, List.of(4, 5, 6), false, 0, 0));
        assertApplied(menu4Q4Rig, new GameCommand.AnswerAlienTalk(4));
        assertThat(active(menu4Q4Rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(4, 4, List.of(4, 5, 6), true, 5, 0));
        assertThat(projectById(menu4Q4Rig, "hunter").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(projectById(menu4Q4Rig, "laser-cannon").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active(menu4Q4Rig).economy().fleets().groupKindPermissions())
                .containsExactly(true, true, false, false);
        assertApplied(menu4Q4Rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(screenOf(menu4Q4Rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    private static TestRig buildRig(
            DefinitionCatalogue catalogue,
            ImprovementSelections improvements,
            Map<InventionId, ResearchKnowledge> knowledgeOverrides,
            String activeResearchId,
            int activeResearchRemaining,
            StoryClockState clocks,
            int jaanosianRelation,
            BodyRef morgrulLoc,
            SemanticRandom random) {
        var systems = Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED);
        var planets = Map.of(
                BodyRef.planet(AMNESTY, 1),
                PlanetKnowledge.EXPLORED,
                BodyRef.planet(AMNESTY, 2),
                PlanetKnowledge.EXPLORED,
                BodyRef.planet(AMNESTY, 3),
                PlanetKnowledge.EXPLORED,
                BodyRef.planet(AMNESTY, 4),
                PlanetKnowledge.EXPLORED,
                HOME,
                PlanetKnowledge.EXPLORED,
                BodyRef.planet(AMNESTY, 6),
                PlanetKnowledge.EXPLORED,
                JADE,
                PlanetKnowledge.EXPLORED,
                PHOENIX_1,
                PlanetKnowledge.EXPLORED);
        var bodies = List.of(
                new BodyKnowledge(HOME, true, 100, true),
                new BodyKnowledge(JADE, true, 50, false),
                new BodyKnowledge(PHOENIX_1, false, 0, false));
        var universe = new UniverseKnowledge(Map.of(), systems, planets, bodies);

        var order = catalogue.inventions().stream().map(InventionDefinition::id).toList();
        var knowledge = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var ideaHours = new LinkedHashMap<InventionId, Integer>();
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionId id : order) {
            ResearchKnowledge st = knowledgeOverrides.getOrDefault(id, ResearchKnowledge.UNKNOWN);
            knowledge.put(id, st);
            ideaHours.put(id, -1);
            if (id.value().equals(activeResearchId)) {
                researchWork.put(id.value(), activeResearchRemaining);
            } else {
                researchWork.put(id.value(), st == ResearchKnowledge.DONE ? 0 : 10_000);
            }
        }
        var tech = TechnologyIdeas.restore(order, knowledge, ideaHours);

        var homeLocal = LocalForce.builder(HOME, UnitCounts.zero(), 100)
                .name("New Earth forces")
                .weapons(org.openreunion.forces.Forces.UnitWeapons.zero())
                .build();
        var forces = new StartingForces(
                        List.of(homeLocal),
                        List.of(),
                        List.of(new ForeignStart(
                                MORGRUL,
                                new ForeignForce(
                                        Optional.of(morgrulLoc),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        UnitCounts.zero()))),
                        true,
                        List.of(false, true, false, false))
                .instantiate(List.of(JAANOSIAN, MORGRUL));

        var politics = new Politics(
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(JADE, new Politics.Foreign(JAANOSIAN), true)),
                List.of(
                        new Politics.Faction(
                                JAANOSIAN,
                                Optional.of(JADE),
                                true,
                                toRelation(jaanosianRelation),
                                20,
                                Set.of(),
                                100_000,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                MORGRUL,
                                Optional.of(BodyRef.planet(AMNESTY, 1)),
                                true,
                                FactionRelation.HOSTILE,
                                20,
                                Set.of(),
                                100_000,
                                IntelligenceReportLevel.NONE)));

        var homeCol = new OpeningRecords.Colony(
                HOME.toBodyId().value(), true, 10_000, 20, 3, "403e000000000000", ColonyHazardState.NONE, 0);
        var jadeCol = new OpeningRecords.Colony(
                JADE.toBodyId().value(), true, 10_000, 20, 3, "403e000000000000", ColonyHazardState.NONE, 0);
        var exp = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole r : StaffRole.values()) {
            exp.put(r, 50);
        }
        var appointments = activeResearchId.isEmpty()
                ? Map.<StaffRole, String>of()
                : Map.of(StaffRole.DEVELOPER, "thomas-dempsey");
        var pers = new PersonnelSnapshot(
                appointments, exp, new DisciplineLevels(4, 4, 4, 4), List.of(), Optional.empty(), 0);
        var records = new OpeningRecords(
                List.of(homeCol, jadeCol),
                List.of(),
                Map.of(),
                List.of(),
                researchWork,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of());
        var eco = RetainedEconomyState.builder()
                .treasuryCarry(0)
                .remoteOres(Map.of())
                .storageAlertState(List.of())
                .colonyDetails(List.of())
                .personnel(pers)
                .spaceLocal(SpaceLocalSnapshot.empty())
                .selectedBody(HOME)
                .activeResearchId(activeResearchId)
                .satelliteTheftDone(false)
                .satelliteTheftTimer(0)
                .reconDetails(List.of())
                .messages(List.of())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId("")
                .selectedPlanetForceId("")
                .storyClocks(clocks)
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .build();

        var init = new InitialisedCampaign(
                UUID.randomUUID(),
                HeroId.HERO_ONE,
                improvements,
                random,
                6_000,
                new GameDate(2927, 1, 1, 10),
                0,
                50_000L,
                OreAmounts.ZERO,
                100,
                1,
                universe,
                OrderedEntityRegistry.create(EntityKind.FACILITY),
                tech,
                new StrategicState(politics, forces, records, eco));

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

    private static ForeignForce morgrulForce1(TestRig rig) {
        return rig.lock.supplyLocked(
                () -> rig.campaign.forces().foreignForce(MORGRUL, 1).orElseThrow());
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

    private static ResearchProjectView projectById(TestRig rig, String id) {
        return active(rig).economy().research().projects().stream()
                .filter(p -> p.inventionId().equals(id))
                .findFirst()
                .orElseThrow();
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

    private static CampaignView.Active active(TestRig rig) {
        return rig.lock.supplyLocked(() -> (CampaignView.Active) rig.preState.publicCampaignView());
    }

    private static NavigationScreen screenOf(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.preState.activeScreen());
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

    private static final class ScriptedHeadRandom implements SemanticRandom {
        private final List<DrawTapeEntry.Word> prefix;
        private final SemanticRandom fallback;
        private int cursor;

        ScriptedHeadRandom(List<DrawTapeEntry.Word> prefix, SemanticRandom fallback) {
            this.prefix = List.copyOf(prefix);
            this.fallback = fallback;
        }

        int scriptedRemaining() {
            return prefix.size() - cursor;
        }

        @Override
        public long stateUnsigned() {
            return fallback.stateUnsigned();
        }

        @Override
        public long drawCount() {
            return cursor + fallback.drawCount();
        }

        @Override
        public long nextUnsigned32() {
            if (cursor < prefix.size()) {
                throw new AssertionError("Expected word draw at cursor " + cursor);
            }
            return fallback.nextUnsigned32();
        }

        @Override
        public int nextWord(int bound) {
            if (cursor < prefix.size()) {
                DrawTapeEntry.Word entry = prefix.get(cursor++);
                assertThat(bound).isEqualTo(entry.expectedBound());
                return entry.value();
            }
            return fallback.nextWord(bound);
        }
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
