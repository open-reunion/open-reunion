package org.openreunion.model;

/** Discovery and exploration eligibility state of a parent planet. */
public enum PlanetKnowledge {
    HIDDEN,
    DISCOVERABLE_OBSERVATORY_OR_FLEET,
    DISCOVERABLE_OBSERVATORY,
    DISCOVERABLE_MENTAL_RADAR,
    DISCOVERED,
    EXPLORED;

    /** Returns whether the planet and its moons are visible to the player. */
    public boolean isKnown() {
        return this == DISCOVERED || this == EXPLORED;
    }

    /** Returns whether the planet can be discovered by an observatory or the Jade deadline route. */
    public boolean isDiscoverableByObservatory() {
        return this == DISCOVERABLE_OBSERVATORY_OR_FLEET || this == DISCOVERABLE_OBSERVATORY;
    }

    /** Returns whether the planet can be discovered by a moving fleet. */
    public boolean isDiscoverableByFleet() {
        return this == DISCOVERABLE_OBSERVATORY_OR_FLEET;
    }

    /** Returns whether the planet can be discovered by Mental Radar. */
    public boolean isDiscoverableByMentalRadar() {
        return this == DISCOVERABLE_MENTAL_RADAR;
    }
}
