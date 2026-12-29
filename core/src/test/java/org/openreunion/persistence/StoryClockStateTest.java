package org.openreunion.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.function.ObjIntConsumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class StoryClockStateTest {
    @Test
    @DisplayName("Empty clock state clears all completion flags and zeroes all timers")
    void emptyClearsAllFields() {
        StoryClockState empty = StoryClockState.empty();

        assertThat(empty.jaanosianMeeting1Done()).isFalse();
        assertThat(empty.jaanosianMeeting1Timer()).isZero();
        assertThat(empty.morgrulWave3FollowUpDone()).isFalse();
        assertThat(empty.morgrulWave3FollowUpTimer()).isZero();
        assertThat(empty.driftingShipDone()).isFalse();
        assertThat(empty.driftingShipTimer()).isZero();
        assertThat(empty.driftingShipArmed()).isFalse();
        assertThat(empty.kallReinforcementSent()).isFalse();
        assertThat(empty.mirachRevealTimer()).isZero();
        assertThat(empty.antaresWarned()).isFalse();
        assertThat(empty.antaresWarnTimer()).isZero();
        assertThat(empty.antaresRescueTalkArmed()).isFalse();
        assertThat(empty.antaresDestroyed()).isFalse();
        assertThat(empty.antaresDestroyTimer()).isZero();
        assertThat(empty.leagueFirstAttackDone()).isFalse();
        assertThat(empty.leagueFirstAttackTimer()).isZero();
    }

    @Test
    @DisplayName("Builder and toBuilder round-trip every story clock field including renamed progression clocks")
    void builderAndToBuilderRoundTripAllFields() {
        StoryClockState built = StoryClockState.builder()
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
                .driftingShipTimer(105)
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
                .antaresDestroyTimer(1_038)
                .leagueFirstAttackDone(true)
                .leagueFirstAttackTimer(219)
                .build();

        assertThat(built.jaanosianMeeting1Done()).isTrue();
        assertThat(built.jaanosianMeeting1Timer()).isEqualTo(11);
        assertThat(built.jaanosianMeeting2Timer()).isEqualTo(22);
        assertThat(built.jaanosianSosDone()).isTrue();
        assertThat(built.jaanosianSosTimer()).isEqualTo(33);
        assertThat(built.jaanosianFallTimer()).isEqualTo(44);
        assertThat(built.morgrulAttack1Done()).isTrue();
        assertThat(built.morgrulAttack1Timer()).isEqualTo(55);
        assertThat(built.morgrulAttack2Timer()).isEqualTo(66);
        assertThat(built.deviceRevealed()).isTrue();
        assertThat(built.deviceRevealTimer()).isEqualTo(77);
        assertThat(built.firstJumpSeen()).isTrue();
        assertThat(built.morgrulAttack2Open()).isTrue();
        assertThat(built.morgrulAttack3Timer()).isEqualTo(88);
        assertThat(built.morgrulAttack3Open()).isTrue();
        assertThat(built.morgrulWave3FollowUpDone()).isTrue();
        assertThat(built.morgrulWave3FollowUpTimer()).isEqualTo(99);
        assertThat(built.driftingShipDone()).isTrue();
        assertThat(built.driftingShipTimer()).isEqualTo(105);
        assertThat(built.driftingShipArmed()).isTrue();
        assertThat(built.kallFirstClockTimer()).isEqualTo(111);
        assertThat(built.kallReinforcementSent()).isTrue();
        assertThat(built.kallTurnTimer()).isEqualTo(222);
        assertThat(built.kallTurnCancelled()).isTrue();
        assertThat(built.kallJointAttackTimer()).isEqualTo(333);
        assertThat(built.firstBattleWon()).isTrue();
        assertThat(built.morgrulAttack3Won()).isTrue();
        assertThat(built.phelonianTalkTimer()).isEqualTo(444);
        assertThat(built.mirachRevealTimer()).isEqualTo(555);
        assertThat(built.morgrulBeaten()).isTrue();
        assertThat(built.antaresWarned()).isTrue();
        assertThat(built.antaresWarnTimer()).isEqualTo(50);
        assertThat(built.antaresRescueTalkArmed()).isTrue();
        assertThat(built.antaresDestroyed()).isFalse();
        assertThat(built.antaresDestroyTimer()).isEqualTo(1_038);
        assertThat(built.leagueFirstAttackDone()).isTrue();
        assertThat(built.leagueFirstAttackTimer()).isEqualTo(219);
        assertThat(built.toBuilder().build()).isEqualTo(built);
    }

    @Test
    @DisplayName("Builder defaults omitted mid- and late-campaign clocks to inactive values")
    void builderDefaultsOmittedClocks() {
        StoryClockState early = StoryClockState.builder()
                .jaanosianMeeting1Done(true)
                .jaanosianMeeting1Timer(1)
                .jaanosianMeeting2Timer(2)
                .jaanosianSosDone(true)
                .jaanosianSosTimer(3)
                .jaanosianFallTimer(4)
                .morgrulAttack1Done(true)
                .morgrulAttack1Timer(5)
                .morgrulAttack2Timer(6)
                .deviceRevealed(true)
                .deviceRevealTimer(7)
                .build();
        assertThat(early.jaanosianMeeting1Done()).isTrue();
        assertThat(early.deviceRevealTimer()).isEqualTo(7);
        assertThat(early.morgrulWave3FollowUpTimer()).isZero();
        assertThat(early.driftingShipArmed()).isFalse();
        assertThat(early.kallReinforcementSent()).isFalse();
        assertThat(early.mirachRevealTimer()).isZero();
        assertThat(early.antaresWarned()).isFalse();
        assertThat(early.leagueFirstAttackTimer()).isZero();

        StoryClockState mid = early.toBuilder()
                .jaanosianMeeting1Done(false)
                .jaanosianSosDone(false)
                .morgrulAttack1Done(false)
                .deviceRevealed(false)
                .firstJumpSeen(true)
                .morgrulAttack2Open(true)
                .morgrulAttack3Timer(8)
                .morgrulAttack3Open(true)
                .morgrulWave3FollowUpDone(true)
                .morgrulWave3FollowUpTimer(9)
                .driftingShipDone(true)
                .driftingShipTimer(10)
                .driftingShipArmed(true)
                .kallFirstClockTimer(11)
                .kallReinforcementSent(true)
                .kallTurnTimer(12)
                .kallTurnCancelled(true)
                .kallJointAttackTimer(13)
                .firstBattleWon(true)
                .morgrulAttack3Won(true)
                .phelonianTalkTimer(14)
                .mirachRevealTimer(15)
                .morgrulBeaten(true)
                .build();
        assertThat(mid.morgrulWave3FollowUpDone()).isTrue();
        assertThat(mid.morgrulWave3FollowUpTimer()).isEqualTo(9);
        assertThat(mid.driftingShipDone()).isTrue();
        assertThat(mid.driftingShipTimer()).isEqualTo(10);
        assertThat(mid.driftingShipArmed()).isTrue();
        assertThat(mid.kallReinforcementSent()).isTrue();
        assertThat(mid.mirachRevealTimer()).isEqualTo(15);
        assertThat(mid.morgrulBeaten()).isTrue();
        assertThat(mid.antaresWarned()).isFalse();
        assertThat(mid.antaresWarnTimer()).isZero();
        assertThat(mid.antaresRescueTalkArmed()).isFalse();
        assertThat(mid.antaresDestroyed()).isFalse();
        assertThat(mid.antaresDestroyTimer()).isZero();
        assertThat(mid.leagueFirstAttackDone()).isFalse();
        assertThat(mid.leagueFirstAttackTimer()).isZero();
    }

    @Test
    @DisplayName("initialForNewGame accepts 6000..6399 opening deadlines and rejects out-of-range values")
    void initialForNewGameValidatesDeadlineRange() {
        assertThat(StoryClockState.initialForNewGame(6_000).jaanosianSosTimer()).isEqualTo(6_000);
        assertThat(StoryClockState.initialForNewGame(6_399).jaanosianSosTimer()).isEqualTo(6_399);
        assertThatIllegalArgumentException().isThrownBy(() -> StoryClockState.initialForNewGame(5_999));
        assertThatIllegalArgumentException().isThrownBy(() -> StoryClockState.initialForNewGame(6_400));
    }

    @ParameterizedTest(name = "{0} accepts 0..32767 and rejects -1 and 32768")
    @MethodSource("timerSetters")
    @DisplayName("Every story timer enforces the 0..Short.MAX_VALUE range")
    void allTimersEnforceSignedShortBounds(String fieldName, ObjIntConsumer<StoryClockState.Builder> setter) {
        StoryClockState.Builder zeroBuilder = StoryClockState.builder();
        setter.accept(zeroBuilder, 0);
        assertThat(zeroBuilder.build()).isEqualTo(StoryClockState.empty());

        StoryClockState.Builder maxBuilder = StoryClockState.builder();
        setter.accept(maxBuilder, Short.MAX_VALUE);
        assertThat(maxBuilder.build()).isNotNull();

        assertThatIllegalArgumentException()
                .as("%s negative", fieldName)
                .isThrownBy(() -> {
                    StoryClockState.Builder builder = StoryClockState.builder();
                    setter.accept(builder, -1);
                    builder.build();
                })
                .withMessageContaining(fieldName);
        assertThatIllegalArgumentException()
                .as("%s above Short.MAX_VALUE", fieldName)
                .isThrownBy(() -> {
                    StoryClockState.Builder builder = StoryClockState.builder();
                    setter.accept(builder, Short.MAX_VALUE + 1);
                    builder.build();
                })
                .withMessageContaining(fieldName);
    }

    private static Stream<Arguments> timerSetters() {
        return Stream.of(
                Arguments.of("jaanosianMeeting1Timer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::jaanosianMeeting1Timer),
                Arguments.of("jaanosianMeeting2Timer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::jaanosianMeeting2Timer),
                Arguments.of("jaanosianSosTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::jaanosianSosTimer),
                Arguments.of("jaanosianFallTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::jaanosianFallTimer),
                Arguments.of("morgrulAttack1Timer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::morgrulAttack1Timer),
                Arguments.of("morgrulAttack2Timer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::morgrulAttack2Timer),
                Arguments.of("deviceRevealTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::deviceRevealTimer),
                Arguments.of("morgrulAttack3Timer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::morgrulAttack3Timer),
                Arguments.of("morgrulWave3FollowUpTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::morgrulWave3FollowUpTimer),
                Arguments.of("driftingShipTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::driftingShipTimer),
                Arguments.of("kallFirstClockTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::kallFirstClockTimer),
                Arguments.of("kallTurnTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::kallTurnTimer),
                Arguments.of("kallJointAttackTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::kallJointAttackTimer),
                Arguments.of("phelonianTalkTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::phelonianTalkTimer),
                Arguments.of("mirachRevealTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::mirachRevealTimer),
                Arguments.of("antaresWarnTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::antaresWarnTimer),
                Arguments.of("antaresDestroyTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::antaresDestroyTimer),
                Arguments.of("leagueFirstAttackTimer", (ObjIntConsumer<StoryClockState.Builder>)
                        StoryClockState.Builder::leagueFirstAttackTimer));
    }
}
