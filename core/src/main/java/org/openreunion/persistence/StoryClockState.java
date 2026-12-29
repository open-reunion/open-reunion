package org.openreunion.persistence;

/**
 * Retained story countdown clocks and completion flags covering Jaanosian contact meetings, opening pressure expiry,
 * Jaanosian fall, Morgrul waves, hyperspace-device revelation, the drifting ship encounter, Kall alliance/turn/joint
 * attack progression, Mirach discovery, Antares warning/rescue/destruction, and League attack progression.
 */
public record StoryClockState(
        boolean jaanosianMeeting1Done,
        int jaanosianMeeting1Timer,
        boolean jaanosianMeeting2Done,
        int jaanosianMeeting2Timer,
        boolean jaanosianSosDone,
        int jaanosianSosTimer,
        boolean jaanosianFallDone,
        int jaanosianFallTimer,
        boolean morgrulAttack1Done,
        int morgrulAttack1Timer,
        boolean morgrulAttack2Done,
        int morgrulAttack2Timer,
        boolean deviceRevealed,
        int deviceRevealTimer,
        boolean firstJumpSeen,
        boolean morgrulAttack2Open,
        boolean morgrulAttack3Done,
        int morgrulAttack3Timer,
        boolean morgrulAttack3Open,
        boolean morgrulWave3FollowUpDone,
        int morgrulWave3FollowUpTimer,
        boolean driftingShipDone,
        int driftingShipTimer,
        boolean driftingShipArmed,
        boolean kallFirstClockDone,
        int kallFirstClockTimer,
        boolean kallReinforcementSent,
        boolean kallTurnDone,
        int kallTurnTimer,
        boolean kallTurnCancelled,
        boolean kallJointAttackDone,
        int kallJointAttackTimer,
        boolean firstBattleWon,
        boolean morgrulAttack3Won,
        boolean phelonianTalkDone,
        int phelonianTalkTimer,
        int mirachRevealTimer,
        boolean morgrulBeaten,
        boolean antaresWarned,
        int antaresWarnTimer,
        boolean antaresRescueTalkArmed,
        boolean antaresDestroyed,
        int antaresDestroyTimer,
        boolean leagueFirstAttackDone,
        int leagueFirstAttackTimer) {

    public StoryClockState {
        validateTimer("jaanosianMeeting1Timer", jaanosianMeeting1Timer);
        validateTimer("jaanosianMeeting2Timer", jaanosianMeeting2Timer);
        validateTimer("jaanosianSosTimer", jaanosianSosTimer);
        validateTimer("jaanosianFallTimer", jaanosianFallTimer);
        validateTimer("morgrulAttack1Timer", morgrulAttack1Timer);
        validateTimer("morgrulAttack2Timer", morgrulAttack2Timer);
        validateTimer("deviceRevealTimer", deviceRevealTimer);
        validateTimer("morgrulAttack3Timer", morgrulAttack3Timer);
        validateTimer("morgrulWave3FollowUpTimer", morgrulWave3FollowUpTimer);
        validateTimer("driftingShipTimer", driftingShipTimer);
        validateTimer("kallFirstClockTimer", kallFirstClockTimer);
        validateTimer("kallTurnTimer", kallTurnTimer);
        validateTimer("kallJointAttackTimer", kallJointAttackTimer);
        validateTimer("phelonianTalkTimer", phelonianTalkTimer);
        validateTimer("mirachRevealTimer", mirachRevealTimer);
        validateTimer("antaresWarnTimer", antaresWarnTimer);
        validateTimer("antaresDestroyTimer", antaresDestroyTimer);
        validateTimer("leagueFirstAttackTimer", leagueFirstAttackTimer);
    }

    /** Returns an all-clear, all-zero clock state for synthetic reduced-catalogue fixtures. */
    public static StoryClockState empty() {
        return builder().build();
    }

    /** Returns the New Game clock state armed with the sampled opening pressure deadline. */
    public static StoryClockState initialForNewGame(int sampledDeadline) {
        if (sampledDeadline < 6000 || sampledDeadline > 6399) {
            throw new IllegalArgumentException("sampledDeadline out of range 6000..6399: " + sampledDeadline);
        }
        return builder().jaanosianSosTimer(sampledDeadline).build();
    }

    /** Returns a mutable builder initialised to all-clear, all-zero clocks. */
    public static Builder builder() {
        return new Builder();
    }

    /** Returns a mutable builder pre-populated with this state's values. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    private static void validateTimer(String field, int value) {
        if (value < 0 || value > Short.MAX_VALUE) {
            throw new IllegalArgumentException(field + " out of range 0.." + Short.MAX_VALUE + ": " + value);
        }
    }

    /** Mutable builder for {@link StoryClockState}. */
    public static final class Builder {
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

        private Builder() {}

        private Builder(StoryClockState src) {
            this.jaanosianMeeting1Done = src.jaanosianMeeting1Done;
            this.jaanosianMeeting1Timer = src.jaanosianMeeting1Timer;
            this.jaanosianMeeting2Done = src.jaanosianMeeting2Done;
            this.jaanosianMeeting2Timer = src.jaanosianMeeting2Timer;
            this.jaanosianSosDone = src.jaanosianSosDone;
            this.jaanosianSosTimer = src.jaanosianSosTimer;
            this.jaanosianFallDone = src.jaanosianFallDone;
            this.jaanosianFallTimer = src.jaanosianFallTimer;
            this.morgrulAttack1Done = src.morgrulAttack1Done;
            this.morgrulAttack1Timer = src.morgrulAttack1Timer;
            this.morgrulAttack2Done = src.morgrulAttack2Done;
            this.morgrulAttack2Timer = src.morgrulAttack2Timer;
            this.deviceRevealed = src.deviceRevealed;
            this.deviceRevealTimer = src.deviceRevealTimer;
            this.firstJumpSeen = src.firstJumpSeen;
            this.morgrulAttack2Open = src.morgrulAttack2Open;
            this.morgrulAttack3Done = src.morgrulAttack3Done;
            this.morgrulAttack3Timer = src.morgrulAttack3Timer;
            this.morgrulAttack3Open = src.morgrulAttack3Open;
            this.morgrulWave3FollowUpDone = src.morgrulWave3FollowUpDone;
            this.morgrulWave3FollowUpTimer = src.morgrulWave3FollowUpTimer;
            this.driftingShipDone = src.driftingShipDone;
            this.driftingShipTimer = src.driftingShipTimer;
            this.driftingShipArmed = src.driftingShipArmed;
            this.kallFirstClockDone = src.kallFirstClockDone;
            this.kallFirstClockTimer = src.kallFirstClockTimer;
            this.kallReinforcementSent = src.kallReinforcementSent;
            this.kallTurnDone = src.kallTurnDone;
            this.kallTurnTimer = src.kallTurnTimer;
            this.kallTurnCancelled = src.kallTurnCancelled;
            this.kallJointAttackDone = src.kallJointAttackDone;
            this.kallJointAttackTimer = src.kallJointAttackTimer;
            this.firstBattleWon = src.firstBattleWon;
            this.morgrulAttack3Won = src.morgrulAttack3Won;
            this.phelonianTalkDone = src.phelonianTalkDone;
            this.phelonianTalkTimer = src.phelonianTalkTimer;
            this.mirachRevealTimer = src.mirachRevealTimer;
            this.morgrulBeaten = src.morgrulBeaten;
            this.antaresWarned = src.antaresWarned;
            this.antaresWarnTimer = src.antaresWarnTimer;
            this.antaresRescueTalkArmed = src.antaresRescueTalkArmed;
            this.antaresDestroyed = src.antaresDestroyed;
            this.antaresDestroyTimer = src.antaresDestroyTimer;
            this.leagueFirstAttackDone = src.leagueFirstAttackDone;
            this.leagueFirstAttackTimer = src.leagueFirstAttackTimer;
        }

        public Builder jaanosianMeeting1Done(boolean value) {
            this.jaanosianMeeting1Done = value;
            return this;
        }

        public Builder jaanosianMeeting1Timer(int value) {
            this.jaanosianMeeting1Timer = value;
            return this;
        }

        public Builder jaanosianMeeting2Done(boolean value) {
            this.jaanosianMeeting2Done = value;
            return this;
        }

        public Builder jaanosianMeeting2Timer(int value) {
            this.jaanosianMeeting2Timer = value;
            return this;
        }

        public Builder jaanosianSosDone(boolean value) {
            this.jaanosianSosDone = value;
            return this;
        }

        public Builder jaanosianSosTimer(int value) {
            this.jaanosianSosTimer = value;
            return this;
        }

        public Builder jaanosianFallDone(boolean value) {
            this.jaanosianFallDone = value;
            return this;
        }

        public Builder jaanosianFallTimer(int value) {
            this.jaanosianFallTimer = value;
            return this;
        }

        public Builder morgrulAttack1Done(boolean value) {
            this.morgrulAttack1Done = value;
            return this;
        }

        public Builder morgrulAttack1Timer(int value) {
            this.morgrulAttack1Timer = value;
            return this;
        }

        public Builder morgrulAttack2Done(boolean value) {
            this.morgrulAttack2Done = value;
            return this;
        }

        public Builder morgrulAttack2Timer(int value) {
            this.morgrulAttack2Timer = value;
            return this;
        }

        public Builder deviceRevealed(boolean value) {
            this.deviceRevealed = value;
            return this;
        }

        public Builder deviceRevealTimer(int value) {
            this.deviceRevealTimer = value;
            return this;
        }

        public Builder firstJumpSeen(boolean value) {
            this.firstJumpSeen = value;
            return this;
        }

        public Builder morgrulAttack2Open(boolean value) {
            this.morgrulAttack2Open = value;
            return this;
        }

        public Builder morgrulAttack3Done(boolean value) {
            this.morgrulAttack3Done = value;
            return this;
        }

        public Builder morgrulAttack3Timer(int value) {
            this.morgrulAttack3Timer = value;
            return this;
        }

        public Builder morgrulAttack3Open(boolean value) {
            this.morgrulAttack3Open = value;
            return this;
        }

        public Builder morgrulWave3FollowUpDone(boolean value) {
            this.morgrulWave3FollowUpDone = value;
            return this;
        }

        public Builder morgrulWave3FollowUpTimer(int value) {
            this.morgrulWave3FollowUpTimer = value;
            return this;
        }

        public Builder driftingShipDone(boolean value) {
            this.driftingShipDone = value;
            return this;
        }

        public Builder driftingShipTimer(int value) {
            this.driftingShipTimer = value;
            return this;
        }

        public Builder driftingShipArmed(boolean value) {
            this.driftingShipArmed = value;
            return this;
        }

        public Builder kallFirstClockDone(boolean value) {
            this.kallFirstClockDone = value;
            return this;
        }

        public Builder kallFirstClockTimer(int value) {
            this.kallFirstClockTimer = value;
            return this;
        }

        public Builder kallReinforcementSent(boolean value) {
            this.kallReinforcementSent = value;
            return this;
        }

        public Builder kallTurnDone(boolean value) {
            this.kallTurnDone = value;
            return this;
        }

        public Builder kallTurnTimer(int value) {
            this.kallTurnTimer = value;
            return this;
        }

        public Builder kallTurnCancelled(boolean value) {
            this.kallTurnCancelled = value;
            return this;
        }

        public Builder kallJointAttackDone(boolean value) {
            this.kallJointAttackDone = value;
            return this;
        }

        public Builder kallJointAttackTimer(int value) {
            this.kallJointAttackTimer = value;
            return this;
        }

        public Builder firstBattleWon(boolean value) {
            this.firstBattleWon = value;
            return this;
        }

        public Builder morgrulAttack3Won(boolean value) {
            this.morgrulAttack3Won = value;
            return this;
        }

        public Builder phelonianTalkDone(boolean value) {
            this.phelonianTalkDone = value;
            return this;
        }

        public Builder phelonianTalkTimer(int value) {
            this.phelonianTalkTimer = value;
            return this;
        }

        public Builder mirachRevealTimer(int value) {
            this.mirachRevealTimer = value;
            return this;
        }

        public Builder morgrulBeaten(boolean value) {
            this.morgrulBeaten = value;
            return this;
        }

        public Builder antaresWarned(boolean value) {
            this.antaresWarned = value;
            return this;
        }

        public Builder antaresWarnTimer(int value) {
            this.antaresWarnTimer = value;
            return this;
        }

        public Builder antaresRescueTalkArmed(boolean value) {
            this.antaresRescueTalkArmed = value;
            return this;
        }

        public Builder antaresDestroyed(boolean value) {
            this.antaresDestroyed = value;
            return this;
        }

        public Builder antaresDestroyTimer(int value) {
            this.antaresDestroyTimer = value;
            return this;
        }

        public Builder leagueFirstAttackDone(boolean value) {
            this.leagueFirstAttackDone = value;
            return this;
        }

        public Builder leagueFirstAttackTimer(int value) {
            this.leagueFirstAttackTimer = value;
            return this;
        }

        /** Validates invariants and constructs the immutable {@link StoryClockState}. */
        public StoryClockState build() {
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
    }
}
