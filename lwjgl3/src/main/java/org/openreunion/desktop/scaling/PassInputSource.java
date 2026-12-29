package org.openreunion.desktop.scaling;

/** Input texture origin bound to a sampler uniform inside a {@link ShaderPassSpec}. */
public sealed interface PassInputSource
        permits PassInputSource.OriginalSource, PassInputSource.PassOutput, PassInputSource.PreviousFrameOutput {

    /** Binds the canonical uploaded source framebuffer texture ({@code 320x200} or {@code 640x480}). */
    record OriginalSource() implements PassInputSource {}

    /** Binds the offscreen RGBA8888 output written by an earlier pass ({@code 0 <= passIndex < currentPass}). */
    record PassOutput(int passIndex) implements PassInputSource {
        /** Rejects negative pass indices. */
        public PassOutput {
            if (passIndex < 0) {
                throw new IllegalArgumentException("passIndex must be non-negative: " + passIndex);
            }
        }
    }

    /** Binds the previous frame's final composite texture for future temporal phosphor persistence shaders. */
    record PreviousFrameOutput() implements PassInputSource {}
}
