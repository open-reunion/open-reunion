package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityIdAllocator;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.RetainedEconomyState.MessageLogEntry;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.politics.Politics;
import org.openreunion.random.SemanticRandom;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.time.GameDate;
import org.openreunion.treasury.Treasury;

class StoryClockControllerTest {
    private static final SystemId MIRACH = new SystemId("mirach");
    private static final BodyRef MIRACH_3 = BodyRef.parseTaggedKey("mirach.p3");
    private static final BodyRef PHOENIX_5 = BodyRef.parseTaggedKey("phoenix.p5");
    private static final BodyRef HOME = BodyRef.parseTaggedKey("amnesty.p5");
    private static final BodyRef JADE = BodyRef.parseTaggedKey("amnesty.p7");
    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId MORGRUL = new FactionId("morgrul");
    private static final FactionId KALL = new FactionId("kall");
    private static final FactionId PHELONIAN = new FactionId("phelonian");
    private static final InventionId SATELLITE_CARRIER = new InventionId("satellite-carrier");
    private static final InventionId COMMUNICATOR = new InventionId("communicator");
    private static final InventionId RADIO = new InventionId("radio");
    private static final InventionId HYPERSPACE_DRIVE = new InventionId("hyperspace-drive");

    @Test
    @DisplayName(
            "snapshot and loadForTesting round-trip all 45 story clock fields without losing satellite theft state")
    void snapshotAndLoadRoundTripAllFields() {
        StoryClockState initial = StoryClockState.builder()
                .jaanosianMeeting1Done(true)
                .jaanosianMeeting1Timer(11)
                .jaanosianMeeting2Done(false)
                .jaanosianMeeting2Timer(22)
                .jaanosianSosDone(true)
                .jaanosianSosTimer(33)
                .jaanosianFallDone(false)
                .jaanosianFallTimer(44)
                .morgrulAttack1Done(true)
                .morgrulAttack1Timer(55)
                .morgrulAttack2Done(false)
                .morgrulAttack2Timer(66)
                .deviceRevealed(true)
                .deviceRevealTimer(77)
                .firstJumpSeen(true)
                .morgrulAttack2Open(true)
                .morgrulAttack3Done(false)
                .morgrulAttack3Timer(88)
                .morgrulAttack3Open(true)
                .morgrulWave3FollowUpDone(true)
                .morgrulWave3FollowUpTimer(99)
                .driftingShipDone(true)
                .driftingShipTimer(101)
                .driftingShipArmed(true)
                .kallFirstClockDone(false)
                .kallFirstClockTimer(111)
                .kallReinforcementSent(true)
                .kallTurnDone(false)
                .kallTurnTimer(222)
                .kallTurnCancelled(true)
                .kallJointAttackDone(false)
                .kallJointAttackTimer(333)
                .firstBattleWon(true)
                .morgrulAttack3Won(true)
                .phelonianTalkDone(false)
                .phelonianTalkTimer(444)
                .mirachRevealTimer(555)
                .morgrulBeaten(true)
                .antaresWarned(true)
                .antaresWarnTimer(50)
                .antaresRescueTalkArmed(true)
                .antaresDestroyed(false)
                .antaresDestroyTimer(900)
                .leagueFirstAttackDone(true)
                .leagueFirstAttackTimer(219)
                .build();
        var controller = new StoryClockController(StoryClockState.empty(), true, 17);

        controller.loadForTesting(initial);

        assertThat(controller.snapshot()).isEqualTo(initial);
        assertThat(controller.satelliteTheftDone()).isTrue();
        assertThat(controller.satelliteTheftTimer()).isEqualTo(17);
    }

    @Test
    @DisplayName(
            "advanceStoryTimers pauses after SATELLITE_THEFT and resumes at JAANOSIAN_MEETING_1 without double-ticking earlier steps")
    void pausesAndResumesAcrossStoryTimerSteps() {
        var personnel = PersonnelState.initial();
        personnel.hire("sapphire-fox", new Treasury(10_000L, 0));
        var host = new FakeHost(personnel, baseTechnology(), basePolitics(4), emptyForces());
        var clocks = StoryClockState.builder().jaanosianMeeting1Timer(1).build();
        var controller = new StoryClockController(clocks, false, 1);
        var random = new RecordingRandom(0);

        controller.resetHourlyCursor();
        boolean firstPause = controller.advanceStoryTimers(host, random);
        assertThat(firstPause).isTrue();
        assertThat(controller.satelliteTheftDone()).isTrue();
        assertThat(controller.satelliteTheftTimer()).isZero();
        assertThat(host.satelliteTheftNotices).containsExactly(LocalisedText.of(TextKey.NOTICE_SATELLITE_THEFT));
        assertThat(host.messageLog).hasSize(1);
        assertThat(host.technology.ideaHours(SATELLITE_CARRIER)).isEqualTo(10);
        assertThat(controller.snapshot().jaanosianMeeting1Timer()).isEqualTo(1);

        boolean secondPause = controller.advanceStoryTimers(host, random);
        assertThat(secondPause).isTrue();
        assertThat(controller.snapshot().jaanosianMeeting1Timer()).isZero();
        assertThat(host.storyLines).containsExactly("6:jaanosian");

        boolean finished = controller.advanceStoryTimers(host, random);
        assertThat(finished).isFalse();
        assertThat(host.satelliteTheftNotices).hasSize(1);
        assertThat(host.storyLines).hasSize(1);
    }

    @Test
    @DisplayName("initialiseJaanosianStoryTimers draws chained timer bounds in exact sequence")
    void initialiseJaanosianStoryTimersDrawsInOrder() {
        var controller = new StoryClockController(StoryClockState.empty(), false, 0);
        var random = new RecordingRandom(3, 5, 7, 11);

        controller.initialiseJaanosianStoryTimers(random);
        StoryClockState snap = controller.snapshot();

        assertThat(random.bounds).containsExactly(70, 50, 100, 20);
        assertThat(snap.jaanosianMeeting1Timer()).isEqualTo(653);
        assertThat(snap.jaanosianMeeting2Timer()).isEqualTo(653 + 725);
        assertThat(snap.jaanosianSosTimer()).isEqualTo(653 + 725 + 1_227);
        assertThat(snap.jaanosianFallTimer()).isEqualTo(653 + 725 + 1_227 + 111);
    }

    @Test
    @DisplayName(
            "executeJaanosianFall purges Jaanosian before drawing Morgrul attack 1, device reveal, and attack 2 timers and sets story grade 2")
    void executeJaanosianFallSetsGradeAndTimersInOrder() {
        var host = new FakeHost(PersonnelState.initial(), baseTechnology(), basePolitics(4), emptyForces());
        var controller = new StoryClockController(StoryClockState.empty(), false, 0);
        var random = new RecordingRandom(4, 6, 8);

        controller.executeJaanosianFall(host, random);
        StoryClockState snap = controller.snapshot();

        assertThat(host.events).containsExactly("purgeJaanosian:false", "storyGrade:2");
        assertThat(random.bounds).containsExactly(50, 50, 200);
        assertThat(snap.morgrulAttack1Timer()).isEqualTo(604);
        assertThat(snap.deviceRevealTimer()).isEqualTo(306);
        assertThat(snap.morgrulAttack2Timer()).isEqualTo(1_808);
        assertThat(snap.jaanosianFallDone()).isTrue();
    }

    @Test
    @DisplayName(
            "executeKallTurnConsequences clears kallReinforcementSent, sets Kall relation to 2, retargets Morgrul force 4, and eliminates Phelonian")
    void executeKallTurnConsequencesUpdatesFlagsRelationForcesAndEliminatesPhelonian() {
        var morgrulAlloc = EntityIdAllocator.createScoped(EntityKind.FOREIGN_FORCE, "morgrul");
        EntityId m1 = morgrulAlloc.allocate();
        EntityId m2 = morgrulAlloc.allocate();
        EntityId m3 = morgrulAlloc.allocate();
        EntityId m4 = morgrulAlloc.allocate();
        Forces forces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of())
                .foreignForces(List.of(
                        dormantForce(m1),
                        dormantForce(m2),
                        dormantForce(m3),
                        new OrderedEntityRegistry.Entry<>(
                                m4,
                                new ForeignForce(
                                        Optional.of(JADE),
                                        ForeignForceMission.STATIONED,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        UnitCounts.zero()))))
                .playerFleets(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of(MORGRUL, morgrulAlloc.lastIssuedSequence()))
                .playerFleetAllocator(0L)
                .fleetAccess(false)
                .groupKindPermissions(List.of(false, false, false, false))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        var initial = StoryClockState.builder().kallReinforcementSent(true).build();
        var host = new FakeHost(PersonnelState.initial(), baseTechnology(), basePolitics(4), forces);
        var controller = new StoryClockController(initial, false, 0);
        var random = new RecordingRandom(10, 5);

        controller.executeKallTurnConsequences(host, random);
        StoryClockState snap = controller.snapshot();

        assertThat(snap.kallTurnDone()).isTrue();
        assertThat(snap.kallReinforcementSent()).isFalse();
        assertThat(snap.kallJointAttackTimer()).isEqualTo(310);
        assertThat(random.bounds).containsExactly(50, 20);
        assertThat(host.politics.relationOf(KALL)).isEqualTo(FactionRelation.HOSTILE);
        ForeignForce updatedForce = host.forces.foreignForce(MORGRUL, 4).orElseThrow();
        assertThat(updatedForce.location()).contains(PHOENIX_5);
        assertThat(updatedForce.travel()).isEqualTo(55);
        assertThat(host.events).containsExactly("eliminate:phelonian");
    }

    @Test
    @DisplayName("cancelKallBetrayal marks turn cancelled, zeroes turn timer, and retargets Kall force 2 to Mirach 3")
    void cancelKallBetrayalRetargetsKallForce2() {
        var kallAlloc = EntityIdAllocator.createScoped(EntityKind.FOREIGN_FORCE, "kall");
        EntityId k1 = kallAlloc.allocate();
        EntityId k2 = kallAlloc.allocate();
        Forces forces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of())
                .foreignForces(List.of(
                        dormantForce(k1),
                        new OrderedEntityRegistry.Entry<>(
                                k2,
                                new ForeignForce(
                                        Optional.of(HOME),
                                        ForeignForceMission.STATIONED,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        UnitCounts.zero()))))
                .playerFleets(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of(KALL, kallAlloc.lastIssuedSequence()))
                .playerFleetAllocator(0L)
                .fleetAccess(false)
                .groupKindPermissions(List.of(false, false, false, false))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        var initial = StoryClockState.builder().kallTurnTimer(500).build();
        var host = new FakeHost(PersonnelState.initial(), baseTechnology(), basePolitics(4), forces);
        var controller = new StoryClockController(initial, false, 0);
        var random = new RecordingRandom(7);

        controller.cancelKallBetrayal(host, random);
        StoryClockState snap = controller.snapshot();

        assertThat(snap.kallTurnCancelled()).isTrue();
        assertThat(snap.kallTurnTimer()).isZero();
        assertThat(random.bounds).containsExactly(20);
        ForeignForce updated = host.forces.foreignForce(KALL, 2).orElseThrow();
        assertThat(updated.location()).contains(MIRACH_3);
        assertThat(updated.travel()).isEqualTo(57);
    }

    @Test
    @DisplayName("mirachRevealTimer counts down to zero, marks Mirach known at level 0, and emits line 37")
    void mirachRevealTimerEmitsLine37() {
        var host = new FakeHost(PersonnelState.initial(), baseTechnology(), basePolitics(4), emptyForces());
        var controller = new StoryClockController(StoryClockState.empty(), true, 0);
        controller.armMirachRevealTimer(2);
        var random = new RecordingRandom(0);

        controller.resetHourlyCursor();
        assertThat(controller.advanceStoryTimers(host, random)).isFalse();
        assertThat(host.systemKnowledge).doesNotContainKey(MIRACH);
        assertThat(controller.snapshot().mirachRevealTimer()).isEqualTo(1);

        controller.resetHourlyCursor();
        assertThat(controller.advanceStoryTimers(host, random)).isTrue();
        assertThat(host.systemKnowledge).containsEntry(MIRACH, SystemKnowledge.DISCOVERED);
        assertThat(host.storyLines).containsExactly("37:mirach");
    }

    @Test
    @DisplayName(
            "Antares warning waits for a powered Antares observatory while destroy countdown clears warn timer and emits line 27")
    void antaresWarningAndDestroyCountdowns() {
        var host = new FakeHost(PersonnelState.initial(), baseTechnology(), basePolitics(4), emptyForces());
        host.poweredAntaresObservatory = false;
        var initial = StoryClockState.builder().antaresWarnTimer(1).build();
        var controller = new StoryClockController(initial, true, 0);
        var random = new RecordingRandom(0);

        controller.resetHourlyCursor();
        assertThat(controller.advanceStoryTimers(host, random)).isFalse();
        assertThat(controller.antaresWarned()).isFalse();
        assertThat(controller.antaresWarnTimer()).isEqualTo(1);

        host.poweredAntaresObservatory = true;
        controller.resetHourlyCursor();
        assertThat(controller.advanceStoryTimers(host, random)).isTrue();
        assertThat(controller.antaresWarned()).isTrue();
        assertThat(controller.antaresRescueTalkArmed()).isTrue();
        assertThat(host.events).contains("markAntaresWarnPostAck");
        assertThat(host.storyLines).containsExactly("25:antares");

        var destroyClocks = StoryClockState.builder()
                .antaresWarnTimer(40)
                .antaresDestroyTimer(1)
                .build();
        controller.loadForTesting(destroyClocks);
        controller.resetHourlyCursor();
        assertThat(controller.advanceStoryTimers(host, random)).isTrue();
        assertThat(controller.antaresDestroyed()).isTrue();
        assertThat(controller.antaresWarnTimer()).isZero();
        assertThat(host.events).contains("markAntaresDestroyPostAck");
        assertThat(host.storyLines).containsExactly("25:antares", "27:antares");
    }

    @Test
    @DisplayName("armMirachRevealTimer and scheduleSatelliteTheftTimer reject out-of-range values")
    void timerArmingRejectsOutOfRangeValues() {
        var controller = new StoryClockController(StoryClockState.empty(), false, 0);

        assertThatIllegalArgumentException().isThrownBy(() -> controller.armMirachRevealTimer(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> controller.armMirachRevealTimer(Short.MAX_VALUE + 1));
        assertThatIllegalArgumentException().isThrownBy(() -> controller.scheduleSatelliteTheftTimer(0));
        assertThatIllegalArgumentException().isThrownBy(() -> controller.scheduleSatelliteTheftTimer(-5));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> controller.scheduleSatelliteTheftTimer(Short.MAX_VALUE + 1));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StoryClockController(StoryClockState.empty(), false, -1));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StoryClockController(StoryClockState.empty(), false, Short.MAX_VALUE + 1));
    }

    private static OrderedEntityRegistry.Entry<ForeignForce> dormantForce(EntityId id) {
        return new OrderedEntityRegistry.Entry<>(
                id,
                new ForeignForce(
                        Optional.empty(),
                        ForeignForceMission.NONE,
                        ForeignForceActivity.DORMANT,
                        ForeignForceMission.NONE,
                        0,
                        0,
                        UnitCounts.zero()));
    }

    private static TechnologyIdeas baseTechnology() {
        return new TechnologyIdeas(
                List.of(SATELLITE_CARRIER, COMMUNICATOR, RADIO, HYPERSPACE_DRIVE),
                Map.of(
                        SATELLITE_CARRIER, ResearchKnowledge.UNKNOWN,
                        COMMUNICATOR, ResearchKnowledge.UNKNOWN,
                        RADIO, ResearchKnowledge.UNKNOWN,
                        HYPERSPACE_DRIVE, ResearchKnowledge.UNKNOWN));
    }

    private static Politics basePolitics(int jaanosianRelation) {
        return new Politics(
                List.of(),
                List.of(
                        new Politics.Faction(
                                JAANOSIAN,
                                Optional.of(JADE),
                                true,
                                toRelation(jaanosianRelation),
                                10,
                                Set.of(),
                                0,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                MORGRUL,
                                Optional.empty(),
                                true,
                                FactionRelation.HOSTILE,
                                10,
                                Set.of(),
                                0,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                KALL,
                                Optional.empty(),
                                true,
                                FactionRelation.ALLIED,
                                10,
                                Set.of(),
                                0,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                PHELONIAN,
                                Optional.empty(),
                                true,
                                FactionRelation.NEUTRAL,
                                10,
                                Set.of(),
                                0,
                                IntelligenceReportLevel.NONE)));
    }

    private static Forces emptyForces() {
        return Forces.builder()
                .localForces(List.of())
                .garrisons(List.of())
                .foreignForces(List.of())
                .playerFleets(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of())
                .playerFleetAllocator(0L)
                .fleetAccess(false)
                .groupKindPermissions(List.of(false, false, false, false))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
    }

    private static final class FakeHost implements StoryClockController.Host {
        private final GameDate date = new GameDate(2_627, 1, 1, 0);
        private final PersonnelState personnel;
        private final TechnologyIdeas technology;
        private Politics politics;
        private Forces forces;
        private final Map<SystemId, SystemKnowledge> systemKnowledge = new HashMap<>();
        private boolean poweredAntaresObservatory;
        private final List<MessageLogEntry> messageLog = new ArrayList<>();
        private final List<LocalisedText> satelliteTheftNotices = new ArrayList<>();
        private final List<String> storyLines = new ArrayList<>();
        private final List<String> events = new ArrayList<>();

        private FakeHost(PersonnelState personnel, TechnologyIdeas technology, Politics politics, Forces forces) {
            this.personnel = personnel;
            this.technology = technology;
            this.politics = politics;
            this.forces = forces;
        }

        @Override
        public GameDate date() {
            return date;
        }

        @Override
        public PersonnelState personnel() {
            return personnel;
        }

        @Override
        public TechnologyIdeas technology() {
            return technology;
        }

        @Override
        public Politics politics() {
            return politics;
        }

        @Override
        public void updatePolitics(Politics politics) {
            this.politics = politics;
        }

        @Override
        public Forces forces() {
            return forces;
        }

        @Override
        public void updateForces(Forces forces) {
            this.forces = forces;
        }

        @Override
        public Map<SystemId, SystemKnowledge> systemKnowledge() {
            return systemKnowledge;
        }

        @Override
        public boolean hasPoweredAntaresObservatory() {
            return poweredAntaresObservatory;
        }

        @Override
        public void setStoryGrade(int grade) {
            events.add("storyGrade:" + grade);
        }

        @Override
        public void appendMessageLog(MessageLogEntry entry) {
            messageLog.add(entry);
        }

        @Override
        public void emitSatelliteTheftNotice(LocalisedText detail) {
            satelliteTheftNotices.add(detail);
        }

        @Override
        public void emitStoryLineNotice(int lineNumber, String subjectId) {
            storyLines.add(lineNumber + ":" + subjectId);
        }

        @Override
        public void enqueueScreenTransition(HourSequence.PendingScreenTransition transition) {
            events.add("transition:" + transition.getClass().getSimpleName());
        }

        @Override
        public void markLoanReturnPostAck() {
            events.add("markLoanReturnPostAck");
        }

        @Override
        public void markMeeting2PostAck() {
            events.add("markMeeting2PostAck");
        }

        @Override
        public void markSosPostAck(boolean translated) {
            events.add("markSosPostAck:" + translated);
        }

        @Override
        public void markFallPostAck() {
            events.add("markFallPostAck");
        }

        @Override
        public void markDeviceRevealPostAck() {
            events.add("markDeviceRevealPostAck");
        }

        @Override
        public void markKallTurnPostAck() {
            events.add("markKallTurnPostAck");
        }

        @Override
        public void markAntaresWarnPostAck() {
            events.add("markAntaresWarnPostAck");
        }

        @Override
        public void markAntaresDestroyPostAck() {
            events.add("markAntaresDestroyPostAck");
        }

        @Override
        public void eliminateFaction(FactionId factionId) {
            events.add("eliminate:" + factionId.value());
        }

        @Override
        public void purgeJaanosianAndOccupyJade(boolean morgrulAttack2Done, SemanticRandom random) {
            events.add("purgeJaanosian:" + morgrulAttack2Done);
        }
    }

    private static final class RecordingRandom implements SemanticRandom {
        private final int[] outputs;
        private int cursor;
        private final List<Integer> bounds = new ArrayList<>();
        private long draws;

        private RecordingRandom(int... outputs) {
            this.outputs = outputs;
        }

        @Override
        public long stateUnsigned() {
            return cursor;
        }

        @Override
        public long drawCount() {
            return draws;
        }

        @Override
        public long nextUnsigned32() {
            draws++;
            return 0L;
        }

        @Override
        public int nextWord(int bound) {
            draws++;
            bounds.add(bound);
            if (cursor < outputs.length) {
                return outputs[cursor++];
            }
            return 0;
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
