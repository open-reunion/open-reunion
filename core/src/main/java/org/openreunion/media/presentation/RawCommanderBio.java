package org.openreunion.media.presentation;

import java.util.Objects;

/** Decoded candidate biography strings from {@code TEXT/SZ_FACE.RAW} for a single commander record. */
public record RawCommanderBio(String introLine, String specialityLine, String offerLine) {
    public RawCommanderBio {
        Objects.requireNonNull(introLine, "introLine");
        Objects.requireNonNull(specialityLine, "specialityLine");
        Objects.requireNonNull(offerLine, "offerLine");
    }
}
