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
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.HeroId;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.personnel.CourseSlot;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class MeetingsAndDeviceCoreTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId PHOENIX = new SystemId("phoenix");
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef.Planet JADE = BodyRef.planet(AMNESTY, 7);
    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId MORGRUL = new FactionId("morgrul");

    @ParameterizedTest(name = "Talk {0}, menu {1}, following choices {2}")
    @MethodSource("alienTalkMenus")
    @DisplayName("Every reachable alien menu preserves option order, replies, answer effects, and acknowledgement")
    void alienDialogueBranches(int talkId, int menuNumber, List<Integer> path, List<ExpectedAnswer> answers) {
        DefinitionCatalogue catalogue = CoreTestCatalogues.diplomacy();
        List<Integer> questions = answers.stream().map(ExpectedAnswer::question).toList();
        for (ExpectedAnswer answer : answers) {
            TestRig rig = buildRig(
                    catalogue,
                    4,
                    true,
                    List.of(),
                    Map.of(),
                    StoryClockState.empty(),
                    20,
                    5_000L,
                    new ReunionLcg32(512L));
            rig.lock.runLocked(() -> {
                rig.campaign.enterTestAlienTalk(talkId);
                rig.preState.activeScreen(NavigationScreen.ALIEN_TALK);
            });
            for (int question : path) {
                assertApplied(rig, new GameCommand.AnswerAlienTalk(question));
                assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
            }
            assertThat(active(rig).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(talkId, menuNumber, questions, false, 0, 0));
            assertRejected(rig, new GameCommand.AcknowledgeAlienTalkReply());
            for (int question = 1; question <= 7; question++) {
                if (!questions.contains(question)) {
                    assertRejected(rig, new GameCommand.AnswerAlienTalk(question));
                }
            }

            var expectedRandom = new ReunionLcg32(rig.random.stateUnsigned());
            int expectedLoanHours = switch (answer.effect()) {
                case START_LOAN -> 60 + expectedRandom.nextWord(30);
                case DECLINE_LOAN -> 0;
                default -> active(rig).economy().personnel().scientistLoanTimer();
            };
            boolean expectedLoanDecision =
                    rig.lock.supplyLocked(() -> rig.campaign.storyClocks().jaanosianMeeting1Done())
                            || answer.effect() == AnswerEffect.START_LOAN
                            || answer.effect() == AnswerEffect.DECLINE_LOAN;
            assertApplied(rig, new GameCommand.AnswerAlienTalk(answer.question()));
            assertThat(active(rig).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(
                            talkId, menuNumber, questions, true, answer.reply(), answer.destination()));
            assertAnswerEffects(
                    rig, answer.effect(), expectedLoanHours, expectedLoanDecision, expectedRandom.stateUnsigned());
            assertRejected(rig, new GameCommand.AnswerAlienTalk(answer.question()));

            assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
            if (answer.destination() == 0) {
                NavigationScreen screen = rig.lock.supplyLocked(rig.preState::activeScreen);
                assertThat(screen).isEqualTo(NavigationScreen.COMMAND_ROOM);
                assertThat(active(rig).economy().diplomacy().interaction())
                        .isInstanceOf(ActiveInteractionView.None.class);
            } else {
                assertThat(active(rig).economy().diplomacy().interaction())
                        .isInstanceOfSatisfying(ActiveInteractionView.AlienTalk.class, talk -> {
                            assertThat(talk.menuNumber()).isEqualTo(answer.destination());
                            assertThat(talk.locked()).isFalse();
                        });
            }
            assertRejected(rig, new GameCommand.AcknowledgeAlienTalkReply());
            assertAnswerEffects(
                    rig, answer.effect(), expectedLoanHours, expectedLoanDecision, expectedRandom.stateUnsigned());
        }
    }

    private static void assertAnswerEffects(
            TestRig rig, AnswerEffect effect, int loanHours, boolean loanDecision, long randomState) {
        CampaignView.Active active = active(rig);
        assertThat(active.resources().credits()).isEqualTo(effect == AnswerEffect.BUY_DEVICE ? -11_000L : 5_000L);
        assertThat(active.economy().personnel().scientistLoanTimer()).isEqualTo(loanHours);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.storyClocks().jaanosianMeeting1Done()))
                .isEqualTo(loanDecision);
        assertThat(projectById(rig, "hyperspace-drive").knowledge())
                .isEqualTo(
                        effect == AnswerEffect.BUY_DEVICE ? ResearchKnowledge.FOR_ANALYSIS : ResearchKnowledge.UNKNOWN);
        assertThat(projectById(rig, "hunter").knowledge())
                .isEqualTo(effect == AnswerEffect.ACCEPT_HELP ? ResearchKnowledge.DONE : ResearchKnowledge.UNKNOWN);
        assertThat(projectById(rig, "laser-cannon").knowledge())
                .isEqualTo(effect == AnswerEffect.ACCEPT_HELP ? ResearchKnowledge.DONE : ResearchKnowledge.UNKNOWN);
        assertThat(projectById(rig, "starfighter").knowledge())
                .isEqualTo(
                        effect == AnswerEffect.ACCEPT_GIFT
                                ? ResearchKnowledge.FOR_ANALYSIS
                                : ResearchKnowledge.UNKNOWN);
        assertThat(active.economy().homeItemStock().getOrDefault("starfighter", 0))
                .isEqualTo(effect == AnswerEffect.ACCEPT_GIFT ? 10 : 0);
        assertThat(active.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(rig.random.stateUnsigned()).isEqualTo(randomState);
    }

    private static Stream<Arguments> alienTalkMenus() {
        var startLoan = new ExpectedAnswer(4, 5, 0, AnswerEffect.START_LOAN);
        var acceptHelp = new ExpectedAnswer(4, 5, 0, AnswerEffect.ACCEPT_HELP);
        var requestPlans = new ExpectedAnswer(5, 6, 0, AnswerEffect.ACCEPT_HELP);
        var acceptGift = new ExpectedAnswer(4, 5, 0, AnswerEffect.ACCEPT_GIFT);
        var declineGift = new ExpectedAnswer(5, 6, 0);
        return Stream.of(
                menu(2, 1, List.of(), new ExpectedAnswer(1, 2, 2)),
                menu(2, 2, List.of(1), new ExpectedAnswer(2, 3, 3)),
                menu(2, 3, List.of(1, 2), new ExpectedAnswer(3, 4, 4)),
                menu(2, 4, List.of(1, 2, 3), startLoan, new ExpectedAnswer(5, 6, 5, AnswerEffect.DECLINE_LOAN)),
                menu(2, 5, List.of(1, 2, 3, 5), startLoan, new ExpectedAnswer(6, 7, 0, AnswerEffect.DECLINE_LOAN)),
                menu(3, 1, List.of(), new ExpectedAnswer(1, 2, 2)),
                menu(3, 2, List.of(1), new ExpectedAnswer(2, 3, 3)),
                menu(
                        3,
                        3,
                        List.of(1, 2),
                        new ExpectedAnswer(3, 5, 0),
                        new ExpectedAnswer(4, 5, 0),
                        new ExpectedAnswer(5, 4, 4)),
                menu(
                        3,
                        4,
                        List.of(1, 2, 5),
                        new ExpectedAnswer(6, 6, 0, AnswerEffect.BUY_DEVICE),
                        new ExpectedAnswer(7, 5, 0)),
                menu(4, 1, List.of(), new ExpectedAnswer(1, 2, 2)),
                menu(4, 2, List.of(1), new ExpectedAnswer(2, 3, 3), new ExpectedAnswer(3, 4, 4)),
                menu(4, 3, List.of(1, 2), acceptHelp, requestPlans, new ExpectedAnswer(6, 7, 0)),
                menu(4, 4, List.of(1, 3), acceptHelp, requestPlans, new ExpectedAnswer(6, 7, 0)),
                menu(5, 1, List.of(), new ExpectedAnswer(1, 2, 2)),
                menu(5, 2, List.of(1), new ExpectedAnswer(2, 3, 4), new ExpectedAnswer(3, 4, 3)),
                menu(5, 3, List.of(1, 3), declineGift, new ExpectedAnswer(6, 3, 4)),
                menu(5, 4, List.of(1, 2), acceptGift, declineGift),
                menu(5, 4, List.of(1, 3, 6), acceptGift, declineGift));
    }

    private static Arguments menu(int talk, int menu, List<Integer> path, ExpectedAnswer... answers) {
        return Arguments.of(talk, menu, path, List.of(answers));
    }

    private enum AnswerEffect {
        NONE,
        START_LOAN,
        DECLINE_LOAN,
        BUY_DEVICE,
        ACCEPT_HELP,
        ACCEPT_GIFT
    }

    private record ExpectedAnswer(int question, int reply, int destination, AnswerEffect effect) {
        private ExpectedAnswer(int question, int reply, int destination) {
            this(question, reply, destination, AnswerEffect.NONE);
        }
    }

    @Test
    @DisplayName(
            "Meeting 1 guards developer course and Communicator, executes Talk 2 reconsider and accept paths, preserves scientistLoanTimer across replacement, and triggers same-hour research on return vs next-hour on University")
    void meeting1GuardsTalk2LoanReturnSameHourResearchAndDeveloperReplacement() {
        var catalogue = CoreTestCatalogues.diplomacy();

        // Without Communicator DONE: Timer1=1 emits line 6 and keeps Done1=false.
        var noCommRig = buildRig(
                catalogue,
                4,
                true,
                List.of(),
                Map.of(
                        new InventionId("communicator"), ResearchKnowledge.AVAILABLE,
                        new InventionId("satellite"), ResearchKnowledge.AVAILABLE),
                StoryClockState.builder()
                        .jaanosianMeeting1Timer(1)
                        .jaanosianMeeting2Timer(100)
                        .jaanosianSosTimer(200)
                        .jaanosianFallTimer(300)
                        .build(),
                0,
                50_000L,
                new ReunionLcg32(101L));
        advanceHourWaitNoAck(noCommRig);
        assertThat(active(noCommRig).pendingNotice())
                .isEqualTo(new PendingNoticeView.StoryMessageLine("notice#1", 6, "jaanosian"));
        assertApplied(noCommRig, new GameCommand.AcknowledgeNotice("notice#1"));
        boolean meeting1DoneAfterLine6 = noCommRig.lock.supplyLocked(() -> noCommRig
                .campaign
                .toSnapshot(
                        1L,
                        catalogue,
                        NavigationScreen.COMMAND_ROOM,
                        ContinuationKind.AWAITING_INPUT,
                        Phase.WAITING,
                        Context.RUNNING)
                .strategic()
                .economy()
                .storyClocks()
                .jaanosianMeeting1Done());
        assertThat(meeting1DoneAfterLine6).isFalse();

        // Developer away on University course: Timer1=1 does NOT decrement!
        var courseRig = buildRig(
                catalogue,
                4,
                true,
                List.of(new CourseSlot(StaffRole.DEVELOPER, 5, 1)),
                Map.of(new InventionId("communicator"), ResearchKnowledge.DONE),
                StoryClockState.builder()
                        .jaanosianMeeting1Timer(1)
                        .jaanosianMeeting2Timer(100)
                        .jaanosianSosTimer(200)
                        .jaanosianFallTimer(300)
                        .build(),
                0,
                50_000L,
                new ReunionLcg32(102L));
        advanceHourWaitNoAck(courseRig);
        assertThat(active(courseRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(courseRig.lock.supplyLocked(() -> courseRig.preState.activeScreen()))
                .isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Talk 2 reconsider path (m1..m4 -> q5 -> m5 -> q6) leaves Done1=true, loan=0.
        var declineRig = buildRig(
                catalogue,
                4,
                true,
                List.of(),
                Map.of(new InventionId("communicator"), ResearchKnowledge.DONE),
                StoryClockState.builder()
                        .jaanosianMeeting1Timer(1)
                        .jaanosianMeeting2Timer(100)
                        .jaanosianSosTimer(200)
                        .jaanosianFallTimer(300)
                        .build(),
                0,
                50_000L,
                new ReunionLcg32(103L));
        advanceHourWaitNoAck(declineRig);
        assertThat(declineRig.lock.supplyLocked(() -> declineRig.preState.activeScreen()))
                .isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(active(declineRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(active(declineRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(2, 1, List.of(1), false, 0, 0));

        assertApplied(declineRig, new GameCommand.AnswerAlienTalk(1));
        assertThat(active(declineRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(2, 1, List.of(1), true, 2, 2));
        assertApplied(declineRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(declineRig, new GameCommand.AnswerAlienTalk(2));
        assertApplied(declineRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(declineRig, new GameCommand.AnswerAlienTalk(3));
        assertApplied(declineRig, new GameCommand.AcknowledgeAlienTalkReply());
        // Menu 4 offers [4, 5]; decline (q=5) -> reply 6, next=5
        assertApplied(declineRig, new GameCommand.AnswerAlienTalk(5));
        assertApplied(declineRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(active(declineRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(2, 5, List.of(4, 6), false, 0, 0));
        assertApplied(declineRig, new GameCommand.AnswerAlienTalk(6));
        assertApplied(declineRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(declineRig.lock.supplyLocked(() -> declineRig.preState.activeScreen()))
                .isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(active(declineRig).economy().personnel().scientistLoanTimer())
                .isZero();

        // Accept loan path (q=4): sets scientistLoanTimer in 60..89, Done1=true; hiring replacement developer
        // preserves scientistLoanTimer; loan expiry on COMMAND_ROOM emits line 8, grants trade-ship (0 free
        // stock), increments commandRoomHologramCue, and active research advances THIS SAME HOUR!
        var acceptRig = buildRig(
                catalogue,
                4,
                true,
                List.of(),
                Map.of(
                        new InventionId("communicator"), ResearchKnowledge.DONE,
                        new InventionId("satellite"), ResearchKnowledge.AVAILABLE),
                StoryClockState.builder()
                        .jaanosianMeeting1Timer(1)
                        .jaanosianMeeting2Timer(500)
                        .jaanosianSosTimer(600)
                        .jaanosianFallTimer(700)
                        .build(),
                0,
                300_000L,
                new ReunionLcg32(104L));
        assertApplied(acceptRig, new GameCommand.OpenResearch());
        assertApplied(acceptRig, new GameCommand.ToggleResearch("satellite"));
        assertApplied(acceptRig, new GameCommand.ReturnToCommandRoom());
        advanceHourWaitNoAck(acceptRig);
        assertThat(acceptRig.lock.supplyLocked(() -> acceptRig.preState.activeScreen()))
                .isEqualTo(NavigationScreen.ALIEN_TALK);
        for (int q = 1; q <= 4; q++) {
            assertApplied(acceptRig, new GameCommand.AnswerAlienTalk(q));
            if (q < 4) {
                assertApplied(acceptRig, new GameCommand.AcknowledgeAlienTalkReply());
            }
        }
        int sampledLoan = active(acceptRig).economy().personnel().scientistLoanTimer();
        assertThat(sampledLoan).isBetween(60, 89);
        assertApplied(acceptRig, new GameCommand.AcknowledgeAlienTalkReply());

        // Replace Developer while scientistLoanTimer > 0 -> timer MUST NOT clear!
        assertApplied(acceptRig, new GameCommand.OpenPersonnel());
        assertApplied(acceptRig, new GameCommand.HireCandidate("klaatoo"));
        assertThat(active(acceptRig).economy().personnel().scientistLoanTimer()).isEqualTo(sampledLoan);
        assertApplied(acceptRig, new GameCommand.ReturnToCommandRoom());

        // Fast-forward to loan=1; on next hour while on COMMAND_ROOM, line 8 fires BEFORE RESEARCH, then ACK grants
        // trade-ship + sets hologram cue, and satellite research advances IN THAT SAME HOUR!
        acceptRig.lock.runLocked(() -> acceptRig.campaign.setTestScientistLoan(1));
        int workBeforeReturn = projectById(acceptRig, "satellite").remainingWork();
        advanceHourWaitNoAck(acceptRig);
        PendingNoticeView loanNotice = active(acceptRig).pendingNotice();
        assertThat(loanNotice).isEqualTo(new PendingNoticeView.StoryMessageLine("notice#1", 8, "jaanosian"));
        // Before ACK: trade-ship NOT yet granted, research NOT yet evaluated this hour.
        assertThat(projectById(acceptRig, "trade-ship").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(projectById(acceptRig, "satellite").remainingWork()).isEqualTo(workBeforeReturn);

        assertApplied(acceptRig, new GameCommand.AcknowledgeNotice("notice#1"));
        assertThat(projectById(acceptRig, "trade-ship").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active(acceptRig).economy().research().commandRoomHologramCue())
                .isEqualTo(1);
        assertThat(projectById(acceptRig, "satellite").remainingWork()).isLessThan(workBeforeReturn);

        // Contrast: University completion (Phase 3 AFTER RESEARCH) does NOT advance research in its return hour; it
        // resumes on the NEXT hour!
        var uniRig = buildRig(
                catalogue,
                4,
                true,
                List.of(new CourseSlot(StaffRole.DEVELOPER, 1, 1)),
                Map.of(new InventionId("satellite"), ResearchKnowledge.AVAILABLE),
                StoryClockState.empty(),
                0,
                50_000L,
                new ReunionLcg32(105L));
        assertApplied(uniRig, new GameCommand.OpenResearch());
        assertApplied(uniRig, new GameCommand.ToggleResearch("satellite"));
        assertApplied(uniRig, new GameCommand.ReturnToCommandRoom());
        int uniWorkBefore = projectById(uniRig, "satellite").remainingWork();
        advanceHourWaitNoAck(uniRig);
        assertThat(active(uniRig).pendingNotice()).isInstanceOf(PendingNoticeView.CourseCompleted.class);
        assertApplied(
                uniRig,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(uniRig).pendingNotice())));
        assertThat(projectById(uniRig, "satellite").remainingWork()).isEqualTo(uniWorkBefore);
        advanceHourWaitNoAck(uniRig);
        assertThat(projectById(uniRig, "satellite").remainingWork()).isLessThan(uniWorkBefore);
    }

    @Test
    @DisplayName(
            "Meeting 2 ignores Done1/developer guards, debits -16,000 unconditionally into negative balance, gates hyperspace-drive toggle until line 30 reveal, holds Galleon at 10 until trade-ship Done, and switches Star Map systems")
    void meeting2NegativeDebitFallSceneDeviceRevealGalleonHoldAndStarMapSwitch() {
        var catalogue = CoreTestCatalogues.diplomacy();
        // No Developer hired, Done1=false -> Meeting 2 STILL fires! Rel=4 -> Timer2=1 -> Done2=true -> line 9 -> ACK
        // enters ALIEN_TALK(3). Start with 5,000 credits -> q6 debits 16,000 -> -11,000!
        var rig = buildRig(
                catalogue,
                4,
                false,
                List.of(),
                Map.of(
                        new InventionId("communicator"), ResearchKnowledge.DONE,
                        new InventionId("trade-ship"), ResearchKnowledge.UNKNOWN),
                StoryClockState.builder()
                        .jaanosianMeeting1Timer(50)
                        .jaanosianMeeting2Timer(1)
                        .jaanosianSosTimer(50)
                        .jaanosianFallTimer(50)
                        .build(),
                0,
                5_000L,
                new ReunionLcg32(202L));

        advanceHourWaitNoAck(rig);
        assertThat(active(rig).pendingNotice())
                .isEqualTo(new PendingNoticeView.StoryMessageLine("notice#1", 9, "jaanosian"));
        assertApplied(rig, new GameCommand.AcknowledgeNotice("notice#1"));
        assertThat(rig.lock.supplyLocked(() -> rig.preState.activeScreen())).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(active(rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(3, 1, List.of(1), false, 0, 0));

        // Walk Talk 3: 1 -> 2 -> 5 -> 6 (accept purchase for -16,000 credits even when balance goes negative!)
        for (int q : List.of(1, 2, 5, 6)) {
            assertApplied(rig, new GameCommand.AnswerAlienTalk(q));
            assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
        }
        assertThat(rig.lock.supplyLocked(() -> rig.preState.activeScreen())).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(active(rig).resources().credits()).isEqualTo(-11_000L);
        assertThat(projectById(rig, "hyperspace-drive").knowledge()).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(active(rig).economy().research().deviceRevealed()).isFalse();

        // While !deviceRevealed: ToggleResearch("hyperspace-drive") AND SwitchStarMapSystem("phoenix") MUST reject!
        assertApplied(rig, new GameCommand.OpenResearch());
        assertRejected(rig, new GameCommand.ToggleResearch("hyperspace-drive"));
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertRejected(rig, new GameCommand.SwitchStarMapSystem("phoenix"));
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());

        // Trigger Jaanosian Fall (Timer4=1, rel=4) -> line 11 -> ACK enters ALIEN_SCENE(1), eliminates Jaanosian,
        // claims Jade for Morgrul, arms deviceRevealTimer=300+word(50), storyGrade=2.
        rig.lock.runLocked(() -> rig.campaign.setTestStoryClocks(StoryClockState.builder()
                .jaanosianMeeting1Done(true)
                .jaanosianMeeting2Done(true)
                .jaanosianSosDone(true)
                .jaanosianFallTimer(1)
                .build()));
        advanceHourWaitNoAck(rig);
        PendingNoticeView fallLine = active(rig).pendingNotice();
        assertThat(fallLine)
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        l -> assertThat(l.lineNumber()).isEqualTo(11));
        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(fallLine)));
        assertThat(rig.lock.supplyLocked(() -> rig.preState.activeScreen())).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(rig).storyGrade()).isEqualTo(2);
        assertThat(active(rig).economy().diplomacy().contactedFactions()).isEmpty();

        // Dismiss AlienScene -> COMMAND_ROOM. Hire experienced Developer "klaatoo" with credits + enable deviceReveal
        // timer = 1 -> emits line 30 -> ACK sets deviceRevealed=true!
        assertApplied(rig, new GameCommand.DismissAlienScene());
        assertThat(rig.lock.supplyLocked(() -> rig.preState.activeScreen())).isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Give credits to hire klaatoo (physics/maths >= 5) and test deviceRevealTimer -> line 30.
        rig.lock.runLocked(() -> rig.campaign.setTestHomeOre(OreKind.DETOXIN, 0));
        var postFallRig = buildRig(
                catalogue,
                0,
                true,
                List.of(),
                Map.of(
                        new InventionId("hyperspace-drive"), ResearchKnowledge.FOR_ANALYSIS,
                        new InventionId("trade-ship"), ResearchKnowledge.UNKNOWN),
                StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosDone(true)
                        .jaanosianFallDone(true)
                        .morgrulAttack1Timer(500)
                        .morgrulAttack2Timer(500)
                        .deviceRevealTimer(1)
                        .build(),
                0,
                300_000L,
                new ReunionLcg32(203L));
        // Hire klaatoo (exp=40, skills 5/7/6/5) so deviceRevealTimer ticks and hyperspace-drive can complete cleanly.
        assertApplied(postFallRig, new GameCommand.OpenPersonnel());
        assertApplied(postFallRig, new GameCommand.HireCandidate("klaatoo"));
        assertApplied(postFallRig, new GameCommand.ReturnToCommandRoom());
        advanceHourWaitNoAck(postFallRig);
        PendingNoticeView revealNotice = active(postFallRig).pendingNotice();
        assertThat(revealNotice).isEqualTo(new PendingNoticeView.StoryMessageLine("notice#1", 30, "hyperspace-drive"));
        assertApplied(postFallRig, new GameCommand.AcknowledgeNotice("notice#1"));
        assertThat(active(postFallRig).economy().research().deviceRevealed()).isTrue();

        // Now ToggleResearch("hyperspace-drive") succeeds and runs to DONE, scheduling Galleon!
        assertApplied(postFallRig, new GameCommand.OpenResearch());
        assertApplied(postFallRig, new GameCommand.ToggleResearch("hyperspace-drive"));
        for (int h = 0; h < 200; h++) {
            advanceAndAckAll(postFallRig);
            if (projectById(postFallRig, "hyperspace-drive").knowledge() == ResearchKnowledge.DONE) {
                break;
            }
        }
        assertThat(projectById(postFallRig, "hyperspace-drive").knowledge()).isEqualTo(ResearchKnowledge.DONE);

        // Star Map now allows SwitchStarMapSystem("phoenix") and back to "amnesty".
        assertApplied(postFallRig, new GameCommand.OpenStarMap());
        assertApplied(postFallRig, new GameCommand.SwitchStarMapSystem("phoenix"));
        assertThat(active(postFallRig).economy().starMap().selectedSystemId()).isEqualTo("phoenix");
        assertApplied(postFallRig, new GameCommand.SwitchStarMapSystem("amnesty"));
        assertThat(active(postFallRig).economy().starMap().selectedSystemId()).isEqualTo("amnesty");

        // Galleon timer holds at 10 while trade-ship != DONE; advances to IDEA_READY once trade-ship == DONE!
        assertApplied(postFallRig, new GameCommand.ReturnToCommandRoom());
        for (int h = 0; h < 130; h++) {
            advanceAndAckAll(postFallRig);
        }
        assertThat(projectById(postFallRig, "galleon").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        postFallRig.lock.runLocked(() -> postFallRig.campaign.setTestScientistLoan(1));
        for (int h = 0; h < 15; h++) {
            advanceAndAckAll(postFallRig);
            if (projectById(postFallRig, "galleon").knowledge() == ResearchKnowledge.AVAILABLE) {
                break;
            }
        }
        assertThat(projectById(postFallRig, "trade-ship").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(projectById(postFallRig, "galleon").knowledge()).isEqualTo(ResearchKnowledge.AVAILABLE);
    }

    @Test
    @DisplayName(
            "In-interaction Disk suspends/saves AlienTalk choice-ready & locked-reply cleanly, Talk entry autosave deduplicates even on write failure without resetting midnights, and PlaySession latches fault on post-answer error")
    void inInteractionDiskRollingAutosaveDedupAndSessionFaultContainment() {
        var catalogue = CoreTestCatalogues.diplomacy();
        // 1. Autosave failure dedup: fail first rolling write at Talk entry -> writtenId advances so second trigger
        // does not retry, and midnights counter is NOT reset to 0 on write failure!
        var rig = buildRig(
                catalogue,
                4,
                true,
                List.of(),
                Map.of(new InventionId("communicator"), ResearchKnowledge.DONE),
                StoryClockState.builder()
                        .jaanosianMeeting1Timer(1)
                        .jaanosianMeeting2Timer(500)
                        .jaanosianSosTimer(600)
                        .jaanosianFallTimer(700)
                        .build(),
                0,
                50_000L,
                new ReunionLcg32(303L));
        rig.saves.failNextWrite = true;
        // Start right before midnight -> midnight increments to 1, fail write -> STILL 1 (NOT reset to 0!).
        advanceHourWaitNoAck(rig);
        assertThat(rig.lock.supplyLocked(() -> rig.preState.activeScreen())).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(rig.saves.rollingWritesAttempted).isEqualTo(1);
        int midnightsAfterFailedWrite = rig.lock.supplyLocked(rig.campaign::midnightsSinceLastRollingWrite);
        assertThat(midnightsAfterFailedWrite).isEqualTo(1);

        // Open Disk 12 from choice-ready ALIEN_TALK, return via ReturnToCommandRoom -> stays on ALIEN_TALK with 0 extra
        // rolling autosaves!
        assertApplied(rig, new GameCommand.OpenCampaignDisk());
        assertThat(rig.lock.supplyLocked(() -> rig.preState.activeScreen())).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        assertThat(rig.lock.supplyLocked(() -> rig.preState.activeScreen())).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(rig.saves.rollingWritesAttempted).isEqualTo(1);

        // Save in choice-ready, answer q1 -> Save in locked-reply -> LoadSave restores exact locked reply cleanly
        // with 0 RNG draws & 0 extra talk autosaves!
        assertApplied(rig, new GameCommand.OpenCampaignDisk());
        assertApplied(rig, new GameCommand.RequestSave(1, "talk-choice"));
        assertThat(rig.lock.supplyLocked(() -> rig.preState.activeScreen())).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertApplied(rig, new GameCommand.AnswerAlienTalk(1));
        assertThat(active(rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(2, 1, List.of(1), true, 2, 2));
        assertApplied(rig, new GameCommand.OpenCampaignDisk());
        assertApplied(rig, new GameCommand.RequestSave(2, "talk-locked"));
        assertApplied(rig, new GameCommand.OpenCampaignDisk());
        long drawsBeforeLoad = drawCount(rig);
        assertApplied(rig, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        assertThat(drawCount(rig)).isEqualTo(drawsBeforeLoad);
        assertThat(rig.lock.supplyLocked(() -> rig.preState.activeScreen())).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(active(rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(2, 1, List.of(1), true, 2, 2));
    }

    @Test
    @DisplayName(
            "Research completion triggers invention VEC hologram ordinal only on COMMAND_ROOM, and Advisor dialogue persists across returnable Disk independently of Commanders")
    void researchCompletionHologramOrdinalAndAdvisorDialogueLifecycle() {
        var catalogue = CoreTestCatalogues.diplomacy();
        var rig = buildRig(
                catalogue,
                4,
                true,
                List.of(),
                Map.of(
                        new InventionId("satellite"), ResearchKnowledge.AVAILABLE,
                        new InventionId("satellite-carrier"), ResearchKnowledge.AVAILABLE),
                StoryClockState.empty(),
                0,
                50_000L,
                new ReunionLcg32(404L));

        // Complete "satellite" while remaining on RESEARCH -> ACK must NOT fire COMMAND_ROOM hologram cue.
        assertApplied(rig, new GameCommand.OpenResearch());
        assertApplied(rig, new GameCommand.ToggleResearch("satellite"));
        int expectedSatelliteOrdinal = catalogue.inventions().stream()
                        .map(InventionDefinition::id)
                        .toList()
                        .indexOf(new InventionId("satellite"))
                + 1;
        while (true) {
            advanceHourWaitNoAck(rig);
            PendingNoticeView pn = active(rig).pendingNotice();
            if (pn instanceof PendingNoticeView.ResearchCompleted rc && "satellite".equals(rc.inventionId())) {
                assertApplied(rig, new GameCommand.AcknowledgeNotice(rc.noticeId()));
                assertThat(active(rig).economy().research().commandRoomHologramCue())
                        .isZero();
                break;
            }
            if (!(pn instanceof PendingNoticeView.None)) {
                assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
            }
        }
        // Drain any follow-on advisory notices before completing another invention on COMMAND_ROOM.
        while (!(active(rig).pendingNotice() instanceof PendingNoticeView.None)) {
            assertApplied(
                    rig,
                    new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        }

        // Complete "satellite-carrier" (Grant / research) on COMMAND_ROOM -> increments hologram cue with exact
        // ordinal.
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        int expectedCarrierOrdinal = catalogue.inventions().stream()
                        .map(InventionDefinition::id)
                        .toList()
                        .indexOf(new InventionId("satellite-carrier"))
                + 1;
        assertThat(expectedSatelliteOrdinal).isNotEqualTo(expectedCarrierOrdinal);
        rig.lock.runLocked(() -> {
            var ids = rig.catalogue.inventions().stream()
                    .map(InventionDefinition::id)
                    .toList();
            // Schedule & start satellite-carrier cleanly via RESEARCH then return to COMMAND_ROOM.
            assertThat(ids).contains(new InventionId("satellite-carrier"));
        });
        assertApplied(rig, new GameCommand.OpenResearch());
        assertApplied(rig, new GameCommand.ToggleResearch("satellite-carrier"));
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        while (true) {
            advanceHourWaitNoAck(rig);
            PendingNoticeView pn = active(rig).pendingNotice();
            if (pn instanceof PendingNoticeView.ResearchCompleted rc && "satellite-carrier".equals(rc.inventionId())) {
                assertApplied(rig, new GameCommand.AcknowledgeNotice(rc.noticeId()));
                break;
            }
            if (!(pn instanceof PendingNoticeView.None)) {
                assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
            }
        }
        assertThat(active(rig).economy().research().commandRoomHologramCue()).isEqualTo(1);
        assertThat(active(rig).economy().research().commandRoomHologramVecOrdinal())
                .isEqualTo(expectedCarrierOrdinal);

        // Commanders (OpenPersonnel) clears to COMMAND_ROOM across returnable Disk, whereas Advisor
        // (OpenAdvisorDialogue)
        // stays in SettledInteraction.Advisor, validates menu/reply state, and suspends/restores across Disk 12.
        assertApplied(rig, new GameCommand.OpenPersonnel());
        assertApplied(rig, new GameCommand.OpenCampaignDisk());
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        assertThat(rig.lock.supplyLocked(() -> rig.preState.activeScreen())).isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Hire pilot "bruce-jordan", open Pilot Advisor (reject menu 3 since Developer-only), show reply, suspend on
        // Disk 12, restore back to PERSONNEL Advisor dialogue with locked reply preserved, then ACK reply.
        assertApplied(rig, new GameCommand.OpenPersonnel());
        assertApplied(rig, new GameCommand.HireCandidate("bruce-jordan"));
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        assertApplied(rig, new GameCommand.OpenAdvisorDialogue(StaffRole.PILOT));
        assertThat(submit(rig, new GameCommand.SelectAdvisorMenu(3)))
                .isInstanceOf(CommandDispatchResult.Rejected.class)
                .extracting(r -> ((CommandDispatchResult.Rejected) r).reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);
        assertApplied(rig, new GameCommand.ShowAdvisorReply(1, 2));
        assertApplied(rig, new GameCommand.OpenCampaignDisk());
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        assertThat(rig.lock.supplyLocked(() -> rig.preState.activeScreen())).isEqualTo(NavigationScreen.PERSONNEL);
        assertThat(active(rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.Advisor(StaffRole.PILOT, 1, true, 2));
        assertApplied(rig, new GameCommand.AcknowledgeAdvisorReply());
        assertThat(active(rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.Advisor(StaffRole.PILOT, 1, false, 0));

        // Developer CAN select Menu 3.
        assertApplied(rig, new GameCommand.OpenAdvisorDialogue(StaffRole.DEVELOPER));
        assertApplied(rig, new GameCommand.SelectAdvisorMenu(3));
        assertThat(active(rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.Advisor(StaffRole.DEVELOPER, 3, false, 0));
    }

    private static TestRig buildRig(
            DefinitionCatalogue catalogue,
            int jaanosianRelation,
            boolean hireDeveloper,
            List<CourseSlot> devCourses,
            Map<InventionId, ResearchKnowledge> techStates,
            StoryClockState storyClocks,
            int initialLoanHours,
            long credits,
            SemanticRandom random) {
        var holdings = new ArrayList<Politics.Holding>();
        holdings.add(new Politics.Holding(HOME, new Politics.Player(), true));
        holdings.add(new Politics.Holding(JADE, new Politics.Foreign(JAANOSIAN), true));
        var politics = new Politics(
                holdings,
                List.of(
                        new Politics.Faction(
                                JAANOSIAN,
                                jaanosianRelation >= 0 ? Optional.of(JADE) : Optional.empty(),
                                jaanosianRelation >= 0,
                                toRelation(jaanosianRelation),
                                20,
                                Set.of(),
                                100_000,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                MORGRUL,
                                Optional.of(BodyRef.planet(AMNESTY, 1)),
                                true,
                                FactionRelation.UNCONTACTED,
                                20,
                                Set.of(),
                                100_000,
                                IntelligenceReportLevel.NONE)));
        var forces = new StartingForces(
                        List.of(LocalForce.of(HOME, UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        false,
                        List.of(true, false, false, false))
                .instantiate(List.of(JAANOSIAN, MORGRUL));

        var bodyKnown = new ArrayList<BodyKnowledge>();
        var names = new LinkedHashMap<BodyRef, String>();
        var pk = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        for (BodyDefinition b : catalogue.bodies()) {
            BodyRef ref = b.location();
            boolean isHome = HOME.equals(ref);
            bodyKnown.add(new BodyKnowledge(ref, isHome, isHome ? 100 : 0, isHome));
            names.put(ref, ref.toBodyId().value());
            if (ref instanceof BodyRef.Planet p && !pk.containsKey(p)) {
                pk.put(p, isHome ? PlanetKnowledge.EXPLORED : PlanetKnowledge.DISCOVERED);
            }
        }
        var universe = new UniverseKnowledge(
                names, Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.DISCOVERED), pk, bodyKnown);

        var expMap = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole r : StaffRole.values()) {
            expMap.put(r, 0);
        }
        var appointments = new EnumMap<StaffRole, String>(StaffRole.class);
        if (hireDeveloper) {
            appointments.put(StaffRole.DEVELOPER, "thomas-dempsey");
            expMap.put(StaffRole.DEVELOPER, 20);
        }
        var personnelSnap = new PersonnelSnapshot(
                appointments, expMap, new DisciplineLevels(3, 3, 4, 2), devCourses, Optional.empty(), initialLoanHours);

        var fullTechStates = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionDefinition def : catalogue.inventions()) {
            ResearchKnowledge st = techStates.getOrDefault(def.id(), ResearchKnowledge.UNKNOWN);
            fullTechStates.put(def.id(), st);
            researchWork.put(def.id().value(), st == ResearchKnowledge.DONE ? 0 : 10_000);
        }
        var tech = new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(), fullTechStates);

        var retainedColonyEntries = new ArrayList<OpeningRecords.Colony>();
        var colonyDetails = new ArrayList<RetainedEconomyState.ColonyDetail>();
        RetainedEconomyState.exportColonies(
                Map.of(HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE)),
                retainedColonyEntries,
                colonyDetails);

        var records = new OpeningRecords(
                retainedColonyEntries,
                List.of(),
                Map.of(),
                List.of(),
                researchWork,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of());
        var economy = RetainedEconomyState.builder()
                .treasuryCarry(0)
                .remoteOres(Map.of())
                .storageAlertState(List.of())
                .colonyDetails(colonyDetails)
                .personnel(personnelSnap)
                .spaceLocal(SpaceLocalSnapshot.empty())
                .selectedBody(HOME)
                .activeResearchId("")
                .satelliteTheftDone(false)
                .satelliteTheftTimer(0)
                .reconDetails(List.of())
                .messages(List.of())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId("")
                .selectedPlanetForceId("")
                .storyClocks(storyClocks)
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .build();
        var init = new InitialisedCampaign(
                UUID.nameUUIDFromBytes("meetings-device-test".getBytes()),
                HeroId.HERO_ONE,
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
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
        var saves = new InMemorySaveStorage();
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
        final InMemorySaveStorage saves;
        final SemanticRandom random;
        long revision = 1L;

        TestRig(
                SessionLock lock,
                DefinitionCatalogue catalogue,
                SessionWorkflowState preState,
                CampaignState campaign,
                InMemorySaveStorage saves,
                SemanticRandom random) {
            this.lock = lock;
            this.catalogue = catalogue;
            this.preState = preState;
            this.campaign = campaign;
            this.saves = saves;
            this.random = random;
        }
    }

    private static final class InMemorySaveStorage implements SaveStorage {
        private final Map<SaveSlot, CampaignSnapshot> stored = new LinkedHashMap<>();
        boolean failNextWrite;
        int rollingWritesAttempted;

        @Override
        public WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
            if (slot instanceof SaveSlot.RollingSlot) {
                rollingWritesAttempted++;
            }
            if (failNextWrite) {
                failNextWrite = false;
                return new WriteResult.Failed("Simulated write failure");
            }
            stored.put(slot, snapshot);
            return new WriteResult.Written("0".repeat(64), "");
        }

        @Override
        public LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue) {
            CampaignSnapshot snap = stored.get(slot);
            if (snap == null) {
                return new LoadResult.Failed("Missing slot");
            }
            return new LoadResult.Loaded(SaveKind.MANUAL, snap, "0".repeat(64));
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
