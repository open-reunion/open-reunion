package org.openreunion.model;

/** Closed set of the ten named Space Local contacts in canonical actor ordinal order. */
public enum LocalActor {
    SPY_HUNTER(1),
    SPY(2),
    UNDORLING(3),
    INFORMER(4),
    ERAN(5),
    BARTENDER(6),
    BOUNTY_HUNTER(7),
    UNCLASSIFIED_CONTACT(8),
    PIRATE(9),
    MKA_CONTACT(10);

    private static final LocalActor[] BY_INDEX = buildByIndex();

    private final int actorIndex;

    LocalActor(int actorIndex) {
        this.actorIndex = actorIndex;
    }

    /** One-based actor ordinal ({@code 1..10}). */
    public int actorIndex() {
        return actorIndex;
    }

    /** Resolves an actor from its one-based ordinal {@code 1..10}. */
    public static LocalActor fromIndex(int index) {
        if (index < 1 || index > BY_INDEX.length) {
            throw new IllegalArgumentException("Unknown local actor index: " + index);
        }
        return BY_INDEX[index - 1];
    }

    // fromIndex runs repeatedly in per-frame Space Local bar rendering and pointer hit-testing.
    // Cache values() once to avoid per-call array cloning and linear scans, and fail fast if
    // declaration order diverges from the one-based actorIndex sequence (1..10).
    private static LocalActor[] buildByIndex() {
        LocalActor[] values = values();
        for (int i = 0; i < values.length; i++) {
            if (values[i].actorIndex != i + 1) {
                throw new IllegalStateException("LocalActor " + values[i] + " has actorIndex " + values[i].actorIndex
                        + ", expected " + (i + 1));
            }
        }
        return values;
    }
}
