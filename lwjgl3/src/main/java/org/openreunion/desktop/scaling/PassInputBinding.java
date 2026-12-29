package org.openreunion.desktop.scaling;

import java.util.Objects;

/** Binds one GLSL {@code sampler2D} uniform to an input texture source and required hardware filtering mode. */
public record PassInputBinding(String uniformName, PassInputSource source, TextureFilterKind filter) {
    /** Validates non-blank uniform name and non-null source and filter. */
    public PassInputBinding {
        Objects.requireNonNull(uniformName, "uniformName");
        if (uniformName.isBlank()) {
            throw new IllegalArgumentException("uniformName must not be blank");
        }
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(filter, "filter");
    }
}
