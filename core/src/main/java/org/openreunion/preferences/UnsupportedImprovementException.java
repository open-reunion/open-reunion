package org.openreunion.preferences;

import java.util.List;
import java.util.Objects;

/** Thrown when configuration or campaign setup supplies unknown or unsupported Improvement identifiers. */
public final class UnsupportedImprovementException extends IllegalArgumentException {

    /** Creates an exception identifying every unrecognised or unsupported Improvement identifier. */
    public UnsupportedImprovementException(List<String> unknownIds) {
        super("Unsupported Improvement selection(s): " + String.join(", ", Objects.requireNonNull(unknownIds)));
    }
}
