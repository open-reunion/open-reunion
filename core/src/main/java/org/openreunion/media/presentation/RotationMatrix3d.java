package org.openreunion.media.presentation;

import java.util.Objects;

/**
 * Unit-length 3x3 rotation matrix generator using continuous 1/3-degree Euler angles.
 *
 * <p>Writes results into caller-owned {@code double[3][3]} rows in place to avoid per-frame allocations and preserve
 * caller row-array aliasing. Angles wrap consistently to {@code [0, 1080)} via {@link Math#floorMod(int, int)} without
 * overflow or negative indices before conversion to radians.
 */
final class RotationMatrix3d {
    static final int ANGLE_PERIOD_THIRD_DEGREES = 1080;
    // Matches the legacy 500-scaled Q16 projection factor (exact in IEEE-754 binary64).
    static final double PROJECTION_UNIT_SCALE = 500.0 / 65536.0;

    private static final int MATRIX_SIZE = 3;
    private static final double THIRD_DEGREES_PER_DEGREE = 3.0;

    private RotationMatrix3d() {}

    /** Converts an integer angle in 1/3-degree steps to radians in {@code [0, 2*pi)}. */
    static double thirdDegreesToRadians(int angleThirdDeg) {
        int wrapped = Math.floorMod(angleThirdDeg, ANGLE_PERIOD_THIRD_DEGREES);
        return Math.toRadians(wrapped / THIRD_DEGREES_PER_DEGREE);
    }

    /**
     * Populates {@code targetMatrix} in place with a unit-length orthonormal orientation basis (screen-Y inverted,
     * determinant {@code -1}) from Euler angles expressed in integer 1/3-degree steps modulo
     * {@value #ANGLE_PERIOD_THIRD_DEGREES}.
     */
    static void computeInto(double[][] targetMatrix, int angleXThirdDeg, int angleYThirdDeg, int angleZThirdDeg) {
        validateTargetMatrix(targetMatrix);

        double radX = thirdDegreesToRadians(angleXThirdDeg);
        double radY = thirdDegreesToRadians(angleYThirdDeg);
        double radZ = thirdDegreesToRadians(angleZThirdDeg);

        double cosX = Math.cos(radX);
        double sinX = Math.sin(radX);
        double cosY = Math.cos(radY);
        double sinY = Math.sin(radY);
        double cosZ = Math.cos(radZ);
        double sinZ = Math.sin(radZ);

        double sinZSinY = sinZ * sinY;
        double cosZSinY = cosZ * sinY;

        targetMatrix[0][0] = normaliseZero(cosY * cosX);
        targetMatrix[0][1] = normaliseZero(cosY * sinX);
        targetMatrix[0][2] = normaliseZero(sinY);
        targetMatrix[1][0] = normaliseZero((sinZSinY * cosX) + (cosZ * sinX));
        targetMatrix[1][1] = normaliseZero((sinZSinY * sinX) - (cosZ * cosX));
        targetMatrix[1][2] = normaliseZero(-sinZ * cosY);
        targetMatrix[2][0] = normaliseZero((sinZ * sinX) - (cosZSinY * cosX));
        targetMatrix[2][1] = normaliseZero((-sinZ * cosX) - (cosZSinY * sinX));
        targetMatrix[2][2] = normaliseZero(cosZ * cosY);
    }

    private static double normaliseZero(double value) {
        return value + 0.0;
    }

    private static void validateTargetMatrix(double[][] targetMatrix) {
        Objects.requireNonNull(targetMatrix, "targetMatrix");
        if (targetMatrix.length != MATRIX_SIZE) {
            throw new IllegalArgumentException(
                    "targetMatrix must have " + MATRIX_SIZE + " rows, got " + targetMatrix.length);
        }
        for (int row = 0; row < MATRIX_SIZE; row++) {
            double[] rowValues = targetMatrix[row];
            if (rowValues == null || rowValues.length != MATRIX_SIZE) {
                throw new IllegalArgumentException(
                        "targetMatrix row " + row + " must be non-null with length " + MATRIX_SIZE);
            }
        }
        if (targetMatrix[0] == targetMatrix[1]
                || targetMatrix[0] == targetMatrix[2]
                || targetMatrix[1] == targetMatrix[2]) {
            throw new IllegalArgumentException("targetMatrix rows must be distinct arrays");
        }
    }
}
