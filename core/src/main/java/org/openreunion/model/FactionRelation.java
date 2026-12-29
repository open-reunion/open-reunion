package org.openreunion.model;

import java.util.Objects;

/** Canonical diplomatic relation states for foreign factions, ordered from lowest to highest standing. */
public enum FactionRelation {
    ELIMINATED,
    UNCONTACTED,
    HOSTILE,
    NEUTRAL,
    ALLIED;

    public boolean isUncontacted() {
        return this == UNCONTACTED;
    }

    public boolean isContacted() {
        return this == HOSTILE || this == NEUTRAL || this == ALLIED;
    }

    public boolean isHostile() {
        return this == HOSTILE;
    }

    public boolean isNeutral() {
        return this == NEUTRAL;
    }

    public boolean isAllied() {
        return this == ALLIED;
    }

    public boolean isAtLeastAllied() {
        return this == ALLIED;
    }

    public boolean isAboveHostile() {
        return this == NEUTRAL || this == ALLIED;
    }

    public boolean isActiveForCombat() {
        return this == HOSTILE || this == ALLIED;
    }

    public boolean isAtLeast(FactionRelation minimum) {
        Objects.requireNonNull(minimum, "minimum");
        return this.compareTo(minimum) >= 0;
    }

    public boolean isActiveDiplomatically() {
        return this == HOSTILE || this == NEUTRAL;
    }
}
