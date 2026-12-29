package org.openreunion.desktop;

import org.openreunion.media.presentation.VecViewportRenderer;

/**
 * Presentation-only animation state for the Command Room wireframe hologram ({@code HOLO1/2.PIC} iris +
 * {@code V9.VEC}).
 *
 * <p>Operates strictly over 60 Hz UI ticks without performing any gameplay RNG draws or session mutations.
 */
final class CommandRoomHologramState {
    static final int BEAM_MAX_HEIGHT = 135;
    static final int BEAM_STEP_PER_TICK = 6;
    static final int IRIS_MAX_STEP = 57;
    static final int IRIS_STEP_PER_TICK = 2;
    static final int BEAM_X_MIN = 164;
    static final int BEAM_X_MAX = 168;
    static final int BEAM_BASE_Y = 186;
    static final int IRIS_TOP_Y = 49;
    static final int IRIS_CENTRE_X = 166;

    enum Phase {
        INACTIVE,
        BEAM_RISE,
        IRIS_OPEN,
        SPINNING,
        IRIS_CLOSE
    }

    private Phase phase = Phase.INACTIVE;
    private int vecOrdinal = 9;
    private int beamHeight;
    private int irisStep;
    private int angleXThirdDeg;
    private int angleYThirdDeg;
    private int angleZThirdDeg = VecViewportRenderer.HOLOGRAM_INITIAL_ANGLE_Z;

    void reset() {
        phase = Phase.INACTIVE;
        vecOrdinal = 9;
        beamHeight = 0;
        irisStep = 0;
        angleXThirdDeg = 0;
        angleYThirdDeg = 0;
        angleZThirdDeg = VecViewportRenderer.HOLOGRAM_INITIAL_ANGLE_Z;
    }

    void start(int vecOrdinal) {
        phase = Phase.BEAM_RISE;
        this.vecOrdinal = Math.clamp(vecOrdinal, 1, 35);
        beamHeight = 1;
        irisStep = 0;
        angleXThirdDeg = 0;
        angleYThirdDeg = 0;
        angleZThirdDeg = VecViewportRenderer.HOLOGRAM_INITIAL_ANGLE_Z;
    }

    int vecOrdinal() {
        return vecOrdinal;
    }

    void requestDismiss() {
        switch (phase) {
            case INACTIVE -> {}
            case BEAM_RISE -> reset();
            case IRIS_OPEN, SPINNING -> {
                if (phase == Phase.SPINNING) {
                    irisStep = IRIS_MAX_STEP;
                }
                phase = Phase.IRIS_CLOSE;
            }
            case IRIS_CLOSE -> {}
        }
    }

    void tick60Hz() {
        switch (phase) {
            case INACTIVE -> {}
            case BEAM_RISE -> {
                beamHeight = Math.min(BEAM_MAX_HEIGHT, beamHeight + BEAM_STEP_PER_TICK);
                if (beamHeight >= BEAM_MAX_HEIGHT) {
                    phase = Phase.IRIS_OPEN;
                    irisStep = 0;
                }
            }
            case IRIS_OPEN -> {
                irisStep = Math.min(IRIS_MAX_STEP, irisStep + IRIS_STEP_PER_TICK);
                if (irisStep >= IRIS_MAX_STEP) {
                    phase = Phase.SPINNING;
                }
            }
            case SPINNING -> {
                angleXThirdDeg = (angleXThirdDeg + VecViewportRenderer.HOLOGRAM_SPIN_DELTA_X)
                        % VecViewportRenderer.HOLOGRAM_ANGLE_PERIOD;
            }
            case IRIS_CLOSE -> {
                irisStep -= IRIS_STEP_PER_TICK;
                if (irisStep <= 0) {
                    reset();
                }
            }
        }
    }

    boolean isActive() {
        return phase != Phase.INACTIVE;
    }

    Phase phase() {
        return phase;
    }

    int beamHeight() {
        return beamHeight;
    }

    int irisStep() {
        return irisStep;
    }

    int angleXThirdDeg() {
        return angleXThirdDeg;
    }

    int angleYThirdDeg() {
        return angleYThirdDeg;
    }

    int angleZThirdDeg() {
        return angleZThirdDeg;
    }
}
