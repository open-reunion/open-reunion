package org.openreunion.desktop;

import java.util.Arrays;
import java.util.Objects;
import java.util.SplittableRandom;

/**
 * Procedural 3D-projected starfield buffer for the fleet transit cockpit viewport.
 *
 * <p>Uses an injected {@link SplittableRandom} so cockpit star animation stays decoupled from authoritative gameplay
 * randomness and can be verified deterministically.
 */
final class CockpitStarfield {
    static final int STAR_COUNT = 1101;
    static final int WIDTH = 320;
    static final int HEIGHT = 110;

    private static final int SPAWN_X_SPAN = 654;
    private static final int SPAWN_X_HALF_SPAN = 327;
    private static final int SPAWN_Y_SPAN = 210;
    private static final int SPAWN_Y_HALF_SPAN = 105;
    private static final int INITIAL_DEPTH_SPAN = 900;
    private static final int INITIAL_DEPTH_MIN = 115;
    private static final int SPEED_SPAN = 10;
    private static final int MIN_SPEED = 5;
    private static final int INNER_EXCLUSION_RADIUS = 50;
    private static final int CORE_EXCLUSION_RADIUS = 30;

    private static final int DEPTH_CAMERA_OFFSET = 100;
    private static final int PROJECTION_SCALE = 100;
    private static final int CENTRE_X = 160;
    private static final int CENTRE_Y = 49;
    private static final int DEPTH_COLOUR_STEP = 60;
    private static final int BRIGHTEST_STAR_COLOUR = 112;
    private static final int BACKGROUND_COLOUR = 127;

    private static final int WRAP_BOUND_X = 140;
    private static final int WRAP_BOUND_Y = 45;
    private static final int RESPAWN_DEPTH_SPAN = 500;
    private static final int RESPAWN_DEPTH_MIN = 500;
    private static final int MIN_ACTIVE_DEPTH = -100;

    private final SplittableRandom random;
    private final int[] starX = new int[STAR_COUNT];
    private final int[] starY = new int[STAR_COUNT];
    private final int[] starDepth = new int[STAR_COUNT];
    private final int[] starSpeed = new int[STAR_COUNT];
    private final byte[] pixelBuffer = new byte[WIDTH * HEIGHT];
    private int stepTick;

    CockpitStarfield(SplittableRandom random) {
        this.random = Objects.requireNonNull(random, "random");
        reset();
    }

    /** Re-initialises all star positions, depths, and speeds from the random source, resets the tick, and redraws. */
    void reset() {
        for (int i = 0; i < STAR_COUNT; i++) {
            int x = random.nextInt(SPAWN_X_SPAN) - SPAWN_X_HALF_SPAN;
            int y = random.nextInt(SPAWN_Y_SPAN) - SPAWN_Y_HALF_SPAN;
            int depth = random.nextInt(INITIAL_DEPTH_SPAN) + INITIAL_DEPTH_MIN;
            int speed = random.nextInt(SPEED_SPAN) + MIN_SPEED;
            if (Math.abs(x) < INNER_EXCLUSION_RADIUS && Math.abs(y) < INNER_EXCLUSION_RADIUS) {
                x *= 2;
                y *= 2;
            }
            if (Math.abs(x) < CORE_EXCLUSION_RADIUS && Math.abs(y) < CORE_EXCLUSION_RADIUS) {
                x = Math.abs(x) + CORE_EXCLUSION_RADIUS;
                y = Math.abs(y) + CORE_EXCLUSION_RADIUS;
            }
            starX[i] = x;
            starY[i] = y;
            starDepth[i] = depth;
            starSpeed[i] = speed;
        }
        stepTick = 0;
        clearAndPlot();
    }

    /** Clears accumulated pixels to the background colour and re-plots every star at its current depth. */
    void clearAndPlot() {
        Arrays.fill(pixelBuffer, (byte) BACKGROUND_COLOUR);
        plotStars();
    }

    /** Advances star positions by one frame, optionally preserving existing pixels to draw radial trails. */
    void step(boolean keepTrails) {
        stepTick++;
        for (int i = 0; i < STAR_COUNT; i++) {
            int distance = starDepth[i] + DEPTH_CAMERA_OFFSET;
            if (distance == 0) {
                distance = DEPTH_CAMERA_OFFSET;
            }
            int projectedX = (starX[i] * PROJECTION_SCALE) / distance;
            int projectedY = (starY[i] * PROJECTION_SCALE) / distance;
            starDepth[i] -= starSpeed[i];
            if (Math.abs(projectedX) > WRAP_BOUND_X
                    || Math.abs(projectedY) > WRAP_BOUND_Y
                    || starDepth[i] <= MIN_ACTIVE_DEPTH) {
                starDepth[i] = random.nextInt(RESPAWN_DEPTH_SPAN) + RESPAWN_DEPTH_MIN;
            }
        }
        if (!keepTrails) {
            Arrays.fill(pixelBuffer, (byte) BACKGROUND_COLOUR);
        }
        plotStars();
    }

    /** Returns the palette index at viewport-relative {@code (relX, relY)}, or the background colour out of bounds. */
    int pixelAt(int relX, int relY) {
        if (relX < 0 || relX >= WIDTH || relY < 0 || relY >= HEIGHT) {
            return BACKGROUND_COLOUR;
        }
        return Byte.toUnsignedInt(pixelBuffer[(relY * WIDTH) + relX]);
    }

    /** Returns the number of simulation steps applied since construction or the last {@link #reset()}. */
    int stepTick() {
        return stepTick;
    }

    private void plotStars() {
        for (int i = 0; i < STAR_COUNT; i++) {
            int distance = starDepth[i] + DEPTH_CAMERA_OFFSET;
            if (distance == 0) {
                continue;
            }
            int relX = ((starX[i] * PROJECTION_SCALE) / distance) + CENTRE_X;
            int relY = ((starY[i] * PROJECTION_SCALE) / distance) + CENTRE_Y;
            if (relX >= 0 && relX < WIDTH && relY >= 0 && relY < HEIGHT) {
                int colour = Math.clamp(
                        (starDepth[i] / DEPTH_COLOUR_STEP) + BRIGHTEST_STAR_COLOUR,
                        BRIGHTEST_STAR_COLOUR,
                        BACKGROUND_COLOUR);
                pixelBuffer[(relY * WIDTH) + relX] = (byte) colour;
            }
        }
    }
}
