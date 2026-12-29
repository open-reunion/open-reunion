package org.openreunion.preferences;

import java.util.Objects;

/** Window presentation preferences stored outside campaign saves. */
public record WindowPreferences(int width, int height, boolean maximised, ScalingMode scalingMode) {
    public static final int DEFAULT_WIDTH = 1000;
    public static final int DEFAULT_HEIGHT = 700;
    public static final ScalingMode DEFAULT_SCALING_MODE = ScalingMode.NEAREST;
    public static final WindowPreferences DEFAULTS =
            new WindowPreferences(DEFAULT_WIDTH, DEFAULT_HEIGHT, false, DEFAULT_SCALING_MODE);

    public WindowPreferences {
        if (width < 320 || height < 200) {
            throw new IllegalArgumentException(
                    "Window dimensions must be at least 320x200, got " + width + "x" + height);
        }
        Objects.requireNonNull(scalingMode, "scalingMode");
    }

    /** Returns a copy with updated {@link #scalingMode}. */
    public WindowPreferences withScalingMode(ScalingMode scalingMode) {
        return new WindowPreferences(width, height, maximised, scalingMode);
    }
}
