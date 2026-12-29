package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.media.presentation.VecViewportRenderer;

final class CommandRoomHologramStateTest {
    @Test
    @DisplayName("BEAM_RISE advances by 6 per tick from height 1 and enters IRIS_OPEN on tick 23")
    void beamRiseAdvancesBySixPerTickAndTransitionsOnTick23() {
        CommandRoomHologramState state = new CommandRoomHologramState();
        state.start(34);

        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.BEAM_RISE);
        assertThat(state.vecOrdinal()).isEqualTo(34);
        assertThat(state.beamHeight()).isEqualTo(1);

        state.tick60Hz();
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.BEAM_RISE);
        assertThat(state.beamHeight()).isEqualTo(1 + CommandRoomHologramState.BEAM_STEP_PER_TICK);

        for (int tick = 2; tick <= 22; tick++) {
            state.tick60Hz();
        }
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.BEAM_RISE);
        assertThat(state.beamHeight()).isEqualTo(133);

        state.tick60Hz();
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.IRIS_OPEN);
        assertThat(state.beamHeight()).isEqualTo(CommandRoomHologramState.BEAM_MAX_HEIGHT);
        assertThat(state.irisStep()).isZero();
    }

    @Test
    @DisplayName("IRIS_OPEN advances by 2 per tick and enters SPINNING on tick 29 (52 ticks total from start)")
    void irisOpenAdvancesByTwoPerTickAndTransitionsToSpinningOnTick52Total() {
        CommandRoomHologramState state = new CommandRoomHologramState();
        state.start(9);

        for (int tick = 0; tick < 23; tick++) {
            state.tick60Hz();
        }
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.IRIS_OPEN);
        assertThat(state.irisStep()).isZero();

        state.tick60Hz();
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.IRIS_OPEN);
        assertThat(state.irisStep()).isEqualTo(CommandRoomHologramState.IRIS_STEP_PER_TICK);

        for (int tick = 2; tick <= 28; tick++) {
            state.tick60Hz();
        }
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.IRIS_OPEN);
        assertThat(state.irisStep()).isEqualTo(56);

        state.tick60Hz();
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.SPINNING);
        assertThat(state.irisStep()).isEqualTo(CommandRoomHologramState.IRIS_MAX_STEP);
    }

    @Test
    @DisplayName("SPINNING advances angleXThirdDeg by HOLOGRAM_SPIN_DELTA_X modulo HOLOGRAM_ANGLE_PERIOD")
    void spinningAdvancesAngleXModuloPeriod() {
        CommandRoomHologramState state = new CommandRoomHologramState();
        state.start(9);
        advanceTicks(state, 52);

        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.SPINNING);
        assertThat(state.angleXThirdDeg()).isZero();
        assertThat(state.angleYThirdDeg()).isZero();
        assertThat(state.angleZThirdDeg()).isEqualTo(VecViewportRenderer.HOLOGRAM_INITIAL_ANGLE_Z);

        state.tick60Hz();
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.SPINNING);
        assertThat(state.angleXThirdDeg()).isEqualTo(VecViewportRenderer.HOLOGRAM_SPIN_DELTA_X);

        int fullCycleTicks = VecViewportRenderer.HOLOGRAM_ANGLE_PERIOD / VecViewportRenderer.HOLOGRAM_SPIN_DELTA_X;
        advanceTicks(state, fullCycleTicks - 2);
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.SPINNING);
        assertThat(state.angleXThirdDeg())
                .isEqualTo(VecViewportRenderer.HOLOGRAM_ANGLE_PERIOD - VecViewportRenderer.HOLOGRAM_SPIN_DELTA_X);

        state.tick60Hz();
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.SPINNING);
        assertThat(state.angleXThirdDeg()).isZero();
    }

    @Test
    @DisplayName("requestDismiss from SPINNING starts IRIS_CLOSE at 57 and resets to INACTIVE after 29 ticks")
    void dismissFromSpinningClosesIrisInTwentyNineTicks() {
        CommandRoomHologramState state = new CommandRoomHologramState();
        state.start(9);
        advanceTicks(state, 52);
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.SPINNING);

        state.requestDismiss();
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.IRIS_CLOSE);
        assertThat(state.irisStep()).isEqualTo(CommandRoomHologramState.IRIS_MAX_STEP);

        state.tick60Hz();
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.IRIS_CLOSE);
        assertThat(state.irisStep())
                .isEqualTo(CommandRoomHologramState.IRIS_MAX_STEP - CommandRoomHologramState.IRIS_STEP_PER_TICK);

        advanceTicks(state, 27);
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.IRIS_CLOSE);
        assertThat(state.irisStep()).isEqualTo(1);

        state.tick60Hz();
        assertThat(state.phase()).isEqualTo(CommandRoomHologramState.Phase.INACTIVE);
        assertThat(state.isActive()).isFalse();
        assertThat(state.beamHeight()).isZero();
        assertThat(state.irisStep()).isZero();
    }

    @Test
    @DisplayName("requestDismiss resets immediately during BEAM_RISE and closes from current irisStep mid-IRIS_OPEN")
    void dismissDuringBeamRiseAndMidIrisOpenBehavesSmoothly() {
        CommandRoomHologramState beamState = new CommandRoomHologramState();
        beamState.start(21);
        advanceTicks(beamState, 10);
        assertThat(beamState.phase()).isEqualTo(CommandRoomHologramState.Phase.BEAM_RISE);

        beamState.requestDismiss();
        assertThat(beamState.phase()).isEqualTo(CommandRoomHologramState.Phase.INACTIVE);
        assertThat(beamState.isActive()).isFalse();
        assertThat(beamState.beamHeight()).isZero();
        assertThat(beamState.irisStep()).isZero();
        assertThat(beamState.vecOrdinal()).isEqualTo(9);

        CommandRoomHologramState irisState = new CommandRoomHologramState();
        irisState.start(21);
        advanceTicks(irisState, 23 + 5);
        assertThat(irisState.phase()).isEqualTo(CommandRoomHologramState.Phase.IRIS_OPEN);
        assertThat(irisState.irisStep()).isEqualTo(10);

        irisState.requestDismiss();
        assertThat(irisState.phase()).isEqualTo(CommandRoomHologramState.Phase.IRIS_CLOSE);
        assertThat(irisState.irisStep()).isEqualTo(10);

        advanceTicks(irisState, 4);
        assertThat(irisState.phase()).isEqualTo(CommandRoomHologramState.Phase.IRIS_CLOSE);
        assertThat(irisState.irisStep()).isEqualTo(2);

        irisState.tick60Hz();
        assertThat(irisState.phase()).isEqualTo(CommandRoomHologramState.Phase.INACTIVE);
        assertThat(irisState.isActive()).isFalse();
    }

    private static void advanceTicks(CommandRoomHologramState state, int ticks) {
        for (int i = 0; i < ticks; i++) {
            state.tick60Hz();
        }
    }
}
