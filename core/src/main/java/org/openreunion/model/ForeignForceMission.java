package org.openreunion.model;

/** Mission kind carried by a foreign force's active or queued orders. */
public enum ForeignForceMission {
    NONE,
    STATIONED,
    ASSAULT,
    HIGH_SPACE_ATTACK,
    HIGH_ASSAULT;

    /** Returns whether this mission represents an active deployment rather than none or garrison duty. */
    public boolean isDeployedMission() {
        return this == ASSAULT || this == HIGH_SPACE_ATTACK || this == HIGH_ASSAULT;
    }

    /** Returns whether triggering this mission initiates a ground assault when targeting a player-owned body. */
    public boolean triggersGroundAssault() {
        return this == ASSAULT || this == HIGH_ASSAULT;
    }

    /** Returns whether this mission carries the high-mission flag. */
    public boolean isHighMission() {
        return this == HIGH_SPACE_ATTACK || this == HIGH_ASSAULT;
    }
}
