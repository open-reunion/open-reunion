package org.openreunion.desktop.cutscene;

/**
 * 1-based musical synchronisation cue expressed in natural {@code (order, row)} order.
 *
 * <p>Both {@code order} and {@code row} must be positive.
 */
public record MusicCue(int order, int row) {
    /** Validates that both {@code order} and {@code row} are 1-based positive indices. */
    public MusicCue {
        if (order < 1 || row < 1) {
            throw new IllegalArgumentException(
                    "Music cue must be 1-based positive (order, row): (" + order + ", " + row + ")");
        }
    }
}
