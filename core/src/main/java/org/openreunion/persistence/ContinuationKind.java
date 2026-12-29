package org.openreunion.persistence;

import java.util.Objects;

/** Native save continuation boundary distinguishing settled waiting state from an owed unstarted hour. */
public enum ContinuationKind {
    AWAITING_INPUT("awaiting-input"),
    HOUR_READY("hour-ready");

    private final String wireName;

    ContinuationKind(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }

    /** Resolves a {@link ContinuationKind} from its canonical wire token. */
    public static ContinuationKind fromWireName(String token) {
        Objects.requireNonNull(token, "token");
        for (var kind : values()) {
            if (kind.wireName.equals(token)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("Unsupported continuation kind: " + token);
    }
}
