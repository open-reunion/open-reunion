package org.openreunion.session.workflow;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
import org.openreunion.definitions.StandardCampaignKeys.Factions;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.definitions.StandardCampaignKeys.Systems;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.diplomacy.jaanosian.ScientistLoanTalk;
import org.openreunion.diplomacy.phelonian.PhelonianTradeTalk;
import org.openreunion.forces.Forces;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.RetainedEconomyState.MessageLogEntry;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.politics.Politics;
import org.openreunion.random.SemanticRandom;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.time.GameDate;

/**
 * Owns mutable story countdown timers, completion flags, and the resumable 21-step hourly story-timer cursor.
 *
 * <p>Calling {@link #advanceStoryTimers} after {@link #resetHourlyCursor} evaluates each step in canonical order and
 * pauses immediately after emitting a blocking notice so subsequent invocations resume at the next step without
 * double-ticking earlier timers.
 */
final class StoryClockController {

    enum StoryTimerStep {
        SATELLITE_THEFT,
        JAANOSIAN_MEETING_1,
        SCIENTIST_LOAN_RETURN,
        JAANOSIAN_MEETING_2,
        JAANOSIAN_SOS,
        JAANOSIAN_FALL,
        MORGRUL_ATTACK_1,
        DEVICE_REVEAL,
        MORGRUL_ATTACK_2,
        DRIFTING_SHIP,
        MORGRUL_ATTACK_3,
        KALL_FIRST_CLOCK,
        KALL_TURN,
        KALL_JOINT_ATTACK,
        PHELONIAN_TALK,
        MORGRUL_WAVE3_FOLLOW_UP,
        MIRACH_REVEAL,
        ANTARES_WARN,
        ANTARES_DESTROY,
        LEAGUE_FIRST_ATTACK,
        PENDING_FOREIGN_LAUNCH,
        DONE
    }

    /** Narrow campaign callbacks invoked when story timers emit notices or trigger world transitions. */
    interface Host {
        GameDate date();

        PersonnelState personnel();

        TechnologyIdeas technology();

        Politics politics();

        void updatePolitics(Politics politics);

        Forces forces();

        void updateForces(Forces forces);

        Map<SystemId, SystemKnowledge> systemKnowledge();

        boolean hasPoweredAntaresObservatory();

        void setStoryGrade(int grade);

        void appendMessageLog(MessageLogEntry entry);

        void emitSatelliteTheftNotice(LocalisedText detail);

        void emitStoryLineNotice(int lineNumber, String subjectId);

        void enqueueScreenTransition(HourSequence.PendingScreenTransition transition);

        void markLoanReturnPostAck();

        void markMeeting2PostAck();

        void markSosPostAck(boolean translated);

        void markFallPostAck();

        void markDeviceRevealPostAck();

        void markKallTurnPostAck();

        void markAntaresWarnPostAck();

        void markAntaresDestroyPostAck();

        void eliminateFaction(FactionId factionId);

        void purgeJaanosianAndOccupyJade(boolean morgrulAttack2Done, SemanticRandom random);
    }

    private boolean satelliteTheftDone;
    private int satelliteTheftTimer;
    private boolean jaanosianMeeting1Done;
    private int jaanosianMeeting1Timer;
    private boolean jaanosianMeeting2Done;
    private int jaanosianMeeting2Timer;
    private boolean jaanosianSosDone;
    private int jaanosianSosTimer;
    private boolean jaanosianFallDone;
    private int jaanosianFallTimer;
    private boolean morgrulAttack1Done;
    private int morgrulAttack1Timer;
    private boolean morgrulAttack2Done;
    private int morgrulAttack2Timer;
    private boolean deviceRevealed;
    private int deviceRevealTimer;
    private boolean firstJumpSeen;
    private boolean morgrulAttack2Open;
    private boolean morgrulAttack3Done;
    private int morgrulAttack3Timer;
    private boolean morgrulAttack3Open;
    private boolean morgrulWave3FollowUpDone;
    private int morgrulWave3FollowUpTimer;
    private boolean driftingShipDone;
    private int driftingShipTimer;
    private boolean driftingShipArmed;
    private boolean kallFirstClockDone;
    private int kallFirstClockTimer;
    private boolean kallReinforcementSent;
    private boolean kallTurnDone;
    private int kallTurnTimer;
    private boolean kallTurnCancelled;
    private boolean kallJointAttackDone;
    private int kallJointAttackTimer;
    private boolean firstBattleWon;
    private boolean morgrulAttack3Won;
    private boolean phelonianTalkDone;
    private int phelonianTalkTimer;
    private int mirachRevealTimer;
    private boolean morgrulBeaten;
    private boolean antaresWarned;
    private int antaresWarnTimer;
    private boolean antaresRescueTalkArmed;
    private boolean antaresDestroyed;
    private int antaresDestroyTimer;
    private boolean leagueFirstAttackDone;
    private int leagueFirstAttackTimer;
    private StoryTimerStep step = StoryTimerStep.SATELLITE_THEFT;

    StoryClockController(StoryClockState initial, boolean satelliteTheftDone, int satelliteTheftTimer) {
        Objects.requireNonNull(initial, "initial");
        if (satelliteTheftTimer < 0 || satelliteTheftTimer > Short.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "satelliteTheftTimer out of range 0.." + Short.MAX_VALUE + ": " + satelliteTheftTimer);
        }
        this.satelliteTheftDone = satelliteTheftDone;
        this.satelliteTheftTimer = satelliteTheftTimer;
        applyState(initial);
    }

    StoryClockState snapshot() {
        return new StoryClockState(
                jaanosianMeeting1Done,
                jaanosianMeeting1Timer,
                jaanosianMeeting2Done,
                jaanosianMeeting2Timer,
                jaanosianSosDone,
                jaanosianSosTimer,
                jaanosianFallDone,
                jaanosianFallTimer,
                morgrulAttack1Done,
                morgrulAttack1Timer,
                morgrulAttack2Done,
                morgrulAttack2Timer,
                deviceRevealed,
                deviceRevealTimer,
                firstJumpSeen,
                morgrulAttack2Open,
                morgrulAttack3Done,
                morgrulAttack3Timer,
                morgrulAttack3Open,
                morgrulWave3FollowUpDone,
                morgrulWave3FollowUpTimer,
                driftingShipDone,
                driftingShipTimer,
                driftingShipArmed,
                kallFirstClockDone,
                kallFirstClockTimer,
                kallReinforcementSent,
                kallTurnDone,
                kallTurnTimer,
                kallTurnCancelled,
                kallJointAttackDone,
                kallJointAttackTimer,
                firstBattleWon,
                morgrulAttack3Won,
                phelonianTalkDone,
                phelonianTalkTimer,
                mirachRevealTimer,
                morgrulBeaten,
                antaresWarned,
                antaresWarnTimer,
                antaresRescueTalkArmed,
                antaresDestroyed,
                antaresDestroyTimer,
                leagueFirstAttackDone,
                leagueFirstAttackTimer);
    }

    void loadForTesting(StoryClockState clocks) {
        applyState(clocks);
    }

    private void applyState(StoryClockState clocks) {
        Objects.requireNonNull(clocks, "clocks");
        this.jaanosianMeeting1Done = clocks.jaanosianMeeting1Done();
        this.jaanosianMeeting1Timer = clocks.jaanosianMeeting1Timer();
        this.jaanosianMeeting2Done = clocks.jaanosianMeeting2Done();
        this.jaanosianMeeting2Timer = clocks.jaanosianMeeting2Timer();
        this.jaanosianSosDone = clocks.jaanosianSosDone();
        this.jaanosianSosTimer = clocks.jaanosianSosTimer();
        this.jaanosianFallDone = clocks.jaanosianFallDone();
        this.jaanosianFallTimer = clocks.jaanosianFallTimer();
        this.morgrulAttack1Done = clocks.morgrulAttack1Done();
        this.morgrulAttack1Timer = clocks.morgrulAttack1Timer();
        this.morgrulAttack2Done = clocks.morgrulAttack2Done();
        this.morgrulAttack2Timer = clocks.morgrulAttack2Timer();
        this.deviceRevealed = clocks.deviceRevealed();
        this.deviceRevealTimer = clocks.deviceRevealTimer();
        this.firstJumpSeen = clocks.firstJumpSeen();
        this.morgrulAttack2Open = clocks.morgrulAttack2Open();
        this.morgrulAttack3Done = clocks.morgrulAttack3Done();
        this.morgrulAttack3Timer = clocks.morgrulAttack3Timer();
        this.morgrulAttack3Open = clocks.morgrulAttack3Open();
        this.morgrulWave3FollowUpDone = clocks.morgrulWave3FollowUpDone();
        this.morgrulWave3FollowUpTimer = clocks.morgrulWave3FollowUpTimer();
        this.driftingShipDone = clocks.driftingShipDone();
        this.driftingShipTimer = clocks.driftingShipTimer();
        this.driftingShipArmed = clocks.driftingShipArmed();
        this.kallFirstClockDone = clocks.kallFirstClockDone();
        this.kallFirstClockTimer = clocks.kallFirstClockTimer();
        this.kallReinforcementSent = clocks.kallReinforcementSent();
        this.kallTurnDone = clocks.kallTurnDone();
        this.kallTurnTimer = clocks.kallTurnTimer();
        this.kallTurnCancelled = clocks.kallTurnCancelled();
        this.kallJointAttackDone = clocks.kallJointAttackDone();
        this.kallJointAttackTimer = clocks.kallJointAttackTimer();
        this.firstBattleWon = clocks.firstBattleWon();
        this.morgrulAttack3Won = clocks.morgrulAttack3Won();
        this.phelonianTalkDone = clocks.phelonianTalkDone();
        this.phelonianTalkTimer = clocks.phelonianTalkTimer();
        this.mirachRevealTimer = clocks.mirachRevealTimer();
        this.morgrulBeaten = clocks.morgrulBeaten();
        this.antaresWarned = clocks.antaresWarned();
        this.antaresWarnTimer = clocks.antaresWarnTimer();
        this.antaresRescueTalkArmed = clocks.antaresRescueTalkArmed();
        this.antaresDestroyed = clocks.antaresDestroyed();
        this.antaresDestroyTimer = clocks.antaresDestroyTimer();
        this.leagueFirstAttackDone = clocks.leagueFirstAttackDone();
        this.leagueFirstAttackTimer = clocks.leagueFirstAttackTimer();
    }

    void resetHourlyCursor() {
        this.step = StoryTimerStep.SATELLITE_THEFT;
    }

    boolean advanceStoryTimers(Host host, SemanticRandom random) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(random, "random");
        while (step != StoryTimerStep.DONE) {
            boolean paused = switch (step) {
                case SATELLITE_THEFT -> advanceSatelliteTheft(host, random);
                case JAANOSIAN_MEETING_1 -> advanceJaanosianMeeting1(host);
                case SCIENTIST_LOAN_RETURN -> advanceScientistLoanReturn(host);
                case JAANOSIAN_MEETING_2 -> advanceJaanosianMeeting2(host);
                case JAANOSIAN_SOS -> advanceJaanosianSos(host);
                case JAANOSIAN_FALL -> advanceJaanosianFall(host, random);
                case MORGRUL_ATTACK_1 -> advanceMorgrulAttack1(host, random);
                case DEVICE_REVEAL -> advanceDeviceReveal(host);
                case MORGRUL_ATTACK_2 -> advanceMorgrulAttack2(host, random);
                case DRIFTING_SHIP -> advanceDriftingShip(host);
                case MORGRUL_ATTACK_3 -> advanceMorgrulAttack3(host, random);
                case KALL_FIRST_CLOCK -> advanceKallFirstClock(host, random);
                case KALL_TURN -> advanceKallTurn(host);
                case KALL_JOINT_ATTACK -> advanceKallJointAttack(host, random);
                case PHELONIAN_TALK -> advancePhelonianTalk(host);
                case MORGRUL_WAVE3_FOLLOW_UP -> advanceMorgrulWave3FollowUp(host);
                case MIRACH_REVEAL -> advanceMirachReveal(host);
                case ANTARES_WARN -> advanceAntaresWarn(host);
                case ANTARES_DESTROY -> advanceAntaresDestroy(host);
                case LEAGUE_FIRST_ATTACK -> advanceLeagueFirstAttack(host, random);
                case PENDING_FOREIGN_LAUNCH -> advancePendingForeignLaunch(host, random);
                case DONE -> false;
            };
            if (paused) {
                return true;
            }
        }
        return false;
    }

    void initialiseJaanosianStoryTimers(SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        if (!jaanosianMeeting1Done) {
            jaanosianMeeting1Timer = 650 + random.nextWord(70);
        }
        if (!jaanosianMeeting2Done) {
            jaanosianMeeting2Timer = jaanosianMeeting1Timer + 720 + random.nextWord(50);
        }
        if (!jaanosianSosDone) {
            jaanosianSosTimer = jaanosianMeeting2Timer + 1_220 + random.nextWord(100);
        }
        if (!jaanosianFallDone) {
            jaanosianFallTimer = jaanosianSosTimer + 100 + random.nextWord(20);
        }
    }

    void executeJaanosianSosConsequences(Host host, SemanticRandom random) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(random, "random");
        jaanosianSosDone = true;
        if (!jaanosianFallDone) {
            jaanosianFallTimer = 200 + random.nextWord(50);
        }
        Forces forces = host.forces();
        forces.foreignForce(Factions.MORGRUL, 1).ifPresent(force -> {
            if (!force.location().equals(Optional.of(Bodies.JADE))) {
                int travelHours = computeForeignTravelHours(force.location().orElse(null), Bodies.JADE, random);
                host.updateForces(forces.retargetForeignForce(Factions.MORGRUL, 1, Bodies.JADE, travelHours));
            }
        });
    }

    void executeJaanosianFall(Host host, SemanticRandom random) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(random, "random");
        host.purgeJaanosianAndOccupyJade(morgrulAttack2Done, random);
        if (!morgrulAttack1Done) {
            morgrulAttack1Timer = 600 + random.nextWord(50);
        }
        if (!deviceRevealed) {
            deviceRevealTimer = 300 + random.nextWord(50);
        }
        if (!morgrulAttack2Done) {
            morgrulAttack2Timer = 1_800 + random.nextWord(200);
        }
        jaanosianFallDone = true;
        host.setStoryGrade(2);
    }

    void executeKallTurnConsequences(Host host, SemanticRandom random) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(random, "random");
        kallTurnDone = true;
        kallReinforcementSent = false;
        if (!kallJointAttackDone) {
            kallJointAttackTimer = 300 + random.nextWord(50);
        }
        Politics politics = host.politics();
        if (politics.faction(Factions.KALL).isPresent()) {
            politics = politics.withRelation(Factions.KALL, FactionRelation.HOSTILE);
            host.updatePolitics(politics);
        }
        Forces forces = host.forces();
        forces.foreignForce(Factions.MORGRUL, 4).ifPresent(force -> {
            if (!force.location().equals(Optional.of(Bodies.PHOENIX_5))) {
                int travelHours = computeForeignTravelHours(force.location().orElse(null), Bodies.PHOENIX_5, random);
                host.updateForces(forces.retargetForeignForce(Factions.MORGRUL, 4, Bodies.PHOENIX_5, travelHours));
            }
        });
        if (host.politics().faction(Factions.PHELONIAN).isPresent()) {
            host.eliminateFaction(Factions.PHELONIAN);
        }
    }

    void cancelKallBetrayal(Host host, SemanticRandom random) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(random, "random");
        kallTurnCancelled = true;
        kallTurnTimer = 0;
        Forces forces = host.forces();
        if (forces == null || forces.foreignForce(Factions.KALL, 2).isEmpty()) {
            return;
        }
        forces.foreignForce(Factions.KALL, 2).ifPresent(force -> {
            if (!force.location().equals(Optional.of(Bodies.MIRACH_3))) {
                int travelHours = computeForeignTravelHours(force.location().orElse(null), Bodies.MIRACH_3, random);
                host.updateForces(forces.retargetForeignForce(Factions.KALL, 2, Bodies.MIRACH_3, travelHours));
            }
        });
    }

    void delayMorgrulAttack3IfPending() {
        if (!morgrulAttack3Done && morgrulAttack3Timer > 0) {
            morgrulAttack3Timer = Math.min(Short.MAX_VALUE, morgrulAttack3Timer + 250);
        }
    }

    /** Computes foreign fleet travel hours between bodies based on system and parent-planet locality. */
    static int computeForeignTravelHours(BodyRef origin, BodyRef target, SemanticRandom random) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(random, "random");
        if (origin != null && origin.system().equals(target.system())) {
            BodyRef.Planet originParent = origin.parentRef().orElseGet(() -> (BodyRef.Planet) origin);
            BodyRef.Planet targetParent = target.parentRef().orElseGet(() -> (BodyRef.Planet) target);
            if (originParent.equals(targetParent)) {
                return 6 + random.nextWord(5);
            }
            return 20 + random.nextWord(10);
        }
        return 50 + random.nextWord(20);
    }

    boolean satelliteTheftDone() {
        return satelliteTheftDone;
    }

    int satelliteTheftTimer() {
        return satelliteTheftTimer;
    }

    void scheduleSatelliteTheftTimer(int hours) {
        if (hours <= 0 || hours > Short.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "Satellite theft timer hours out of range 1.." + Short.MAX_VALUE + ": " + hours);
        }
        if (!satelliteTheftDone) {
            this.satelliteTheftTimer = hours;
        }
    }

    void armMirachRevealTimer(int hours) {
        if (hours < 0 || hours > Short.MAX_VALUE) {
            throw new IllegalArgumentException("mirachRevealTimer out of range 0.." + Short.MAX_VALUE + ": " + hours);
        }
        this.mirachRevealTimer = hours;
    }

    void markJaanosianMeeting1Done() {
        this.jaanosianMeeting1Done = true;
    }

    boolean deviceRevealed() {
        return deviceRevealed;
    }

    void markDeviceRevealed() {
        this.deviceRevealed = true;
    }

    boolean firstJumpSeen() {
        return firstJumpSeen;
    }

    void markFirstJumpSeen() {
        this.firstJumpSeen = true;
    }

    boolean morgrulAttack2Done() {
        return morgrulAttack2Done;
    }

    boolean consumeMorgrulAttack2Open() {
        boolean open = morgrulAttack2Open;
        morgrulAttack2Open = false;
        return open;
    }

    boolean consumeMorgrulAttack3Open() {
        boolean open = morgrulAttack3Open;
        morgrulAttack3Open = false;
        return open;
    }

    void markMorgrulAttack3Won() {
        this.morgrulAttack3Won = true;
    }

    void markMorgrulBeaten() {
        this.morgrulBeaten = true;
    }

    void markDriftingShipDone() {
        this.driftingShipDone = true;
    }

    boolean driftingShipArmed() {
        return driftingShipArmed;
    }

    boolean consumeDriftingShipArmed() {
        boolean armed = driftingShipArmed;
        driftingShipArmed = false;
        return armed;
    }

    void armKallFirstClockTimerIfNotDone(SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        if (!kallFirstClockDone) {
            this.kallFirstClockTimer = 1_500 + random.nextWord(500);
        }
    }

    boolean firstBattleWon() {
        return firstBattleWon;
    }

    void markFirstBattleWon() {
        this.firstBattleWon = true;
    }

    void armPhelonianTalkTimerIfNotDone(SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        if (!phelonianTalkDone) {
            this.phelonianTalkTimer = 20 + random.nextWord(20);
        }
    }

    boolean leagueFirstAttackDone() {
        return leagueFirstAttackDone;
    }

    int leagueFirstAttackTimer() {
        return leagueFirstAttackTimer;
    }

    void armLeagueFirstAttackTimerIfIdle(SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        if (!leagueFirstAttackDone && leagueFirstAttackTimer == 0) {
            this.leagueFirstAttackTimer = 200 + random.nextWord(50);
        }
    }

    boolean antaresWarned() {
        return antaresWarned;
    }

    int antaresWarnTimer() {
        return antaresWarnTimer;
    }

    void armAntaresWarnTimerIfUnwarned() {
        if (!antaresWarned) {
            this.antaresWarnTimer = 50;
        }
    }

    boolean antaresRescueTalkArmed() {
        return antaresRescueTalkArmed;
    }

    boolean consumeAntaresRescueTalkArmed() {
        boolean armed = antaresRescueTalkArmed;
        antaresRescueTalkArmed = false;
        return armed;
    }

    void disarmAntaresRescueTalk() {
        this.antaresRescueTalkArmed = false;
    }

    boolean antaresDestroyed() {
        return antaresDestroyed;
    }

    void armAntaresDestroyTimerIfIntact(int base, int bound, SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        if (!antaresDestroyed) {
            this.antaresDestroyTimer = base + random.nextWord(bound);
        }
    }

    private boolean advanceSatelliteTheft(Host host, SemanticRandom random) {
        step = StoryTimerStep.JAANOSIAN_MEETING_1;
        if (!satelliteTheftDone && satelliteTheftTimer > 0) {
            satelliteTheftTimer--;
            if (satelliteTheftTimer == 0) {
                satelliteTheftDone = true;
                host.technology().schedule(Inventions.SATELLITE_CARRIER, 10, 10, random);
                LocalisedText detail = LocalisedText.of(TextKey.NOTICE_SATELLITE_THEFT);
                GameDate date = host.date();
                host.appendMessageLog(new MessageLogEntry(
                        date.year(),
                        date.month(),
                        date.day(),
                        date.hour(),
                        "SATELLITE_THEFT",
                        "",
                        Inventions.SATELLITE_CARRIER.value(),
                        detail,
                        0));
                host.emitSatelliteTheftNotice(detail);
                return true;
            }
        }
        return false;
    }

    private boolean advanceJaanosianMeeting1(Host host) {
        step = StoryTimerStep.SCIENTIST_LOAN_RETURN;
        PersonnelState personnel = host.personnel();
        boolean devHired = personnel.appointment(StaffRole.DEVELOPER).isPresent();
        boolean devNotInCourse = personnel.isAvailable(StaffRole.DEVELOPER);
        FactionRelation relation = jaanosianRelation(host.politics());
        if (devHired
                && !jaanosianMeeting1Done
                && jaanosianMeeting1Timer > 0
                && devNotInCourse
                && relation.isAboveHostile()) {
            jaanosianMeeting1Timer--;
            if (jaanosianMeeting1Timer == 0) {
                if (host.technology().knowledge(Inventions.COMMUNICATOR) == ResearchKnowledge.DONE) {
                    host.enqueueScreenTransition(
                            new HourSequence.PendingScreenTransition.EnterAlienTalk(ScientistLoanTalk.TABLE));
                } else {
                    host.emitStoryLineNotice(6, Factions.JAANOSIAN.value());
                    return true;
                }
            }
        }
        return false;
    }

    private boolean advanceScientistLoanReturn(Host host) {
        step = StoryTimerStep.JAANOSIAN_MEETING_2;
        if (host.personnel().tickScientistLoanTimer()) {
            host.markLoanReturnPostAck();
            host.emitStoryLineNotice(8, Factions.JAANOSIAN.value());
            return true;
        }
        return false;
    }

    private boolean advanceJaanosianMeeting2(Host host) {
        step = StoryTimerStep.JAANOSIAN_SOS;
        FactionRelation relation = jaanosianRelation(host.politics());
        if (!jaanosianMeeting2Done && jaanosianMeeting2Timer > 0 && relation.isAboveHostile()) {
            jaanosianMeeting2Timer--;
            if (jaanosianMeeting2Timer == 0) {
                jaanosianMeeting2Done = true;
                if (host.technology().knowledge(Inventions.COMMUNICATOR) == ResearchKnowledge.DONE) {
                    host.markMeeting2PostAck();
                    host.emitStoryLineNotice(9, Factions.JAANOSIAN.value());
                    return true;
                } else {
                    host.emitStoryLineNotice(6, Factions.JAANOSIAN.value());
                    return true;
                }
            }
        }
        return false;
    }

    private boolean advanceJaanosianSos(Host host) {
        step = StoryTimerStep.JAANOSIAN_FALL;
        FactionRelation relation = jaanosianRelation(host.politics());
        if (!jaanosianSosDone && jaanosianSosTimer > 0 && (relation.isUncontacted() || relation.isAboveHostile())) {
            jaanosianSosTimer--;
            if (jaanosianSosTimer == 0) {
                boolean translated = host.technology().knowledge(Inventions.COMMUNICATOR) == ResearchKnowledge.DONE;
                host.markSosPostAck(translated);
                int line = translated ? 10 : 6;
                host.emitStoryLineNotice(line, Factions.JAANOSIAN.value());
                return true;
            }
        }
        return false;
    }

    private boolean advanceJaanosianFall(Host host, SemanticRandom random) {
        step = StoryTimerStep.MORGRUL_ATTACK_1;
        if (!jaanosianFallDone && jaanosianFallTimer > 0) {
            jaanosianFallTimer--;
            if (jaanosianFallTimer == 0) {
                if (jaanosianRelation(host.politics()).isContacted()) {
                    host.markFallPostAck();
                    host.emitStoryLineNotice(11, Factions.JAANOSIAN.value());
                    return true;
                }
                executeJaanosianFall(host, random);
            }
        }
        return false;
    }

    private boolean advanceMorgrulAttack1(Host host, SemanticRandom random) {
        step = StoryTimerStep.DEVICE_REVEAL;
        if (!morgrulAttack1Done && morgrulAttack1Timer > 0) {
            morgrulAttack1Timer--;
            if (morgrulAttack1Timer == 0) {
                dispatchForeignAttackIfPresent(
                        host, Factions.MORGRUL, 1, Bodies.NEW_EARTH, ForeignForceMission.ASSAULT, random);
                morgrulAttack1Done = true;
            }
        }
        return false;
    }

    private boolean advanceDeviceReveal(Host host) {
        step = StoryTimerStep.MORGRUL_ATTACK_2;
        PersonnelState personnel = host.personnel();
        boolean devAppointed = personnel.appointment(StaffRole.DEVELOPER).isPresent();
        boolean devReady = devAppointed
                && personnel.isAvailable(StaffRole.DEVELOPER)
                && personnel.experience(StaffRole.DEVELOPER) > 0
                && personnel.scientistLoanTimer() == 0;
        TechnologyIdeas technology = host.technology();
        if (!deviceRevealed
                && deviceRevealTimer > 0
                && technology.inventionOrder().contains(Inventions.HYPERSPACE_DRIVE)
                && technology.knowledge(Inventions.HYPERSPACE_DRIVE) != ResearchKnowledge.UNKNOWN
                && devReady) {
            deviceRevealTimer--;
            if (deviceRevealTimer == 0) {
                host.markDeviceRevealPostAck();
                host.emitStoryLineNotice(30, Inventions.HYPERSPACE_DRIVE.value());
                return true;
            }
        }
        return false;
    }

    private boolean advanceMorgrulAttack2(Host host, SemanticRandom random) {
        step = StoryTimerStep.DRIFTING_SHIP;
        if (!morgrulAttack2Done && morgrulAttack2Timer > 0) {
            morgrulAttack2Timer--;
            if (morgrulAttack2Timer == 0) {
                dispatchForeignAttackIfPresent(
                        host, Factions.MORGRUL, 2, Bodies.NEW_EARTH, ForeignForceMission.ASSAULT, random);
                morgrulAttack2Done = true;
                morgrulAttack2Open = true;
                if (!morgrulAttack3Done) {
                    morgrulAttack3Timer = 1_100 + random.nextWord(50);
                }
                if (!driftingShipDone) {
                    driftingShipTimer = 100 + random.nextWord(20);
                }
            }
        }
        return false;
    }

    private boolean advanceDriftingShip(Host host) {
        step = StoryTimerStep.MORGRUL_ATTACK_3;
        TechnologyIdeas technology = host.technology();
        if (!driftingShipDone
                && driftingShipTimer > 0
                && technology.inventionOrder().contains(Inventions.RADIO)
                && technology.knowledge(Inventions.RADIO) == ResearchKnowledge.DONE) {
            driftingShipTimer--;
            if (driftingShipTimer == 0) {
                driftingShipDone = true;
                driftingShipArmed = true;
                host.emitStoryLineNotice(17, Bodies.PHOENIX_1.taggedKey());
                return true;
            }
        }
        return false;
    }

    private boolean advanceMorgrulAttack3(Host host, SemanticRandom random) {
        step = StoryTimerStep.KALL_FIRST_CLOCK;
        if (!morgrulAttack3Done && morgrulAttack3Timer > 0) {
            morgrulAttack3Timer--;
            if (morgrulAttack3Timer == 0) {
                dispatchForeignAttackIfPresent(
                        host, Factions.MORGRUL, 3, Bodies.NEW_EARTH, ForeignForceMission.ASSAULT, random);
                morgrulAttack3Done = true;
                morgrulAttack3Open = true;
                if (!morgrulWave3FollowUpDone) {
                    morgrulWave3FollowUpTimer = 50 + random.nextWord(50);
                }
                host.updateForces(host.forces()
                        .scheduleForeignLaunch(
                                Factions.MORGRUL, 6, 8_000 + random.nextWord(500), ForeignForceMission.ASSAULT));
            }
        }
        return false;
    }

    private boolean advanceKallFirstClock(Host host, SemanticRandom random) {
        step = StoryTimerStep.KALL_TURN;
        if (!kallFirstClockDone && kallFirstClockTimer > 0) {
            kallFirstClockTimer--;
            if (kallFirstClockTimer == 0) {
                kallFirstClockDone = true;
                kallReinforcementSent = true;
                if (!kallTurnDone) {
                    kallTurnTimer = 4_000 + random.nextWord(50);
                }
                Forces forces = host.forces();
                forces.foreignForce(Factions.KALL, 2).ifPresent(force -> {
                    if (!force.location().equals(Optional.of(Bodies.PHOENIX_5))) {
                        int travelHours =
                                computeForeignTravelHours(force.location().orElse(null), Bodies.PHOENIX_5, random);
                        host.updateForces(forces.retargetForeignForce(Factions.KALL, 2, Bodies.PHOENIX_5, travelHours));
                    }
                });
            }
        }
        return false;
    }

    private boolean advanceKallTurn(Host host) {
        step = StoryTimerStep.KALL_JOINT_ATTACK;
        if (!kallTurnDone && kallTurnTimer > 0) {
            kallTurnTimer--;
            if (kallTurnTimer == 0) {
                host.markKallTurnPostAck();
                host.emitStoryLineNotice(24, Factions.KALL.value());
                return true;
            }
        }
        return false;
    }

    private boolean advanceKallJointAttack(Host host, SemanticRandom random) {
        step = StoryTimerStep.PHELONIAN_TALK;
        if (!kallJointAttackDone && kallJointAttackTimer > 0) {
            kallJointAttackTimer--;
            if (kallJointAttackTimer == 0) {
                kallJointAttackDone = true;
                dispatchForeignAttackIfPresent(
                        host, Factions.MORGRUL, 4, Bodies.NEW_EARTH, ForeignForceMission.ASSAULT, random);
                dispatchForeignAttackIfPresent(
                        host, Factions.KALL, 2, Bodies.NEW_EARTH, ForeignForceMission.ASSAULT, random);
            }
        }
        return false;
    }

    private boolean advancePhelonianTalk(Host host) {
        step = StoryTimerStep.MORGRUL_WAVE3_FOLLOW_UP;
        if (!phelonianTalkDone
                && phelonianTalkTimer > 0
                && host.politics() != null
                && host.politics().relationOf(Factions.PHELONIAN).isAboveHostile()) {
            phelonianTalkTimer--;
            if (phelonianTalkTimer == 0) {
                phelonianTalkDone = true;
                host.enqueueScreenTransition(
                        new HourSequence.PendingScreenTransition.EnterAlienTalk(PhelonianTradeTalk.TABLE));
            }
        }
        return false;
    }

    private boolean advanceMorgrulWave3FollowUp(Host host) {
        step = StoryTimerStep.MIRACH_REVEAL;
        if (!morgrulWave3FollowUpDone && morgrulWave3FollowUpTimer > 0) {
            morgrulWave3FollowUpTimer--;
            if (morgrulWave3FollowUpTimer == 0) {
                morgrulWave3FollowUpDone = true;
                host.emitStoryLineNotice(20, Factions.MORGRUL.value());
                return true;
            }
        }
        return false;
    }

    private boolean advanceMirachReveal(Host host) {
        step = StoryTimerStep.ANTARES_WARN;
        if (host.systemKnowledge().getOrDefault(Systems.MIRACH, SystemKnowledge.HIDDEN) == SystemKnowledge.HIDDEN
                && mirachRevealTimer > 0) {
            mirachRevealTimer--;
            if (mirachRevealTimer == 0) {
                host.systemKnowledge().put(Systems.MIRACH, SystemKnowledge.DISCOVERED);
                host.emitStoryLineNotice(37, Systems.MIRACH.value());
                return true;
            }
        }
        return false;
    }

    private boolean advanceAntaresWarn(Host host) {
        step = StoryTimerStep.ANTARES_DESTROY;
        if (!antaresWarned && antaresWarnTimer > 0 && host.hasPoweredAntaresObservatory()) {
            antaresWarnTimer--;
            if (antaresWarnTimer == 0) {
                antaresWarned = true;
                antaresRescueTalkArmed = true;
                host.markAntaresWarnPostAck();
                host.emitStoryLineNotice(25, Systems.ANTARES.value());
                return true;
            }
        }
        return false;
    }

    private boolean advanceAntaresDestroy(Host host) {
        step = StoryTimerStep.LEAGUE_FIRST_ATTACK;
        if (!antaresDestroyed && antaresDestroyTimer > 0) {
            antaresDestroyTimer--;
            if (antaresDestroyTimer == 0) {
                antaresDestroyed = true;
                antaresWarnTimer = 0;
                host.markAntaresDestroyPostAck();
                host.emitStoryLineNotice(27, Systems.ANTARES.value());
                return true;
            }
        }
        return false;
    }

    private boolean advanceLeagueFirstAttack(Host host, SemanticRandom random) {
        step = StoryTimerStep.PENDING_FOREIGN_LAUNCH;
        if (!leagueFirstAttackDone && leagueFirstAttackTimer > 0) {
            leagueFirstAttackTimer--;
            if (leagueFirstAttackTimer == 0) {
                dispatchForeignAttackIfPresent(
                        host, Factions.LISONIAN, 1, Bodies.NEW_EARTH, ForeignForceMission.ASSAULT, random);
                leagueFirstAttackDone = true;
                Forces forces = host.forces();
                if (forces != null) {
                    int delay = 1_000 + random.nextWord(500);
                    host.updateForces(
                            forces.scheduleForeignLaunch(Factions.UNDORLING, 1, delay, ForeignForceMission.ASSAULT));
                }
            }
        }
        return false;
    }

    private boolean advancePendingForeignLaunch(Host host, SemanticRandom random) {
        step = StoryTimerStep.DONE;
        Forces forces = host.forces();
        Politics politics = host.politics();
        if (forces != null && politics != null) {
            host.updateForces(forces.tickPendingForeignLaunch(politics, random));
        }
        return false;
    }

    private static void dispatchForeignAttackIfPresent(
            Host host,
            FactionId factionId,
            int forceNumber,
            BodyRef target,
            ForeignForceMission nextMission,
            SemanticRandom random) {
        Forces forces = host.forces();
        Politics politics = host.politics();
        if (forces == null
                || politics == null
                || forces.foreignForce(factionId, forceNumber).isEmpty()) {
            return;
        }
        int speed = politics.faction(factionId).map(Politics.Faction::speed).orElse(0);
        host.updateForces(
                forces.dispatchForeignForce(factionId, forceNumber, target, nextMission, false, speed, random));
    }

    private static FactionRelation jaanosianRelation(Politics politics) {
        return politics.faction(Factions.JAANOSIAN)
                .map(Politics.Faction::relation)
                .orElse(FactionRelation.ELIMINATED);
    }
}
