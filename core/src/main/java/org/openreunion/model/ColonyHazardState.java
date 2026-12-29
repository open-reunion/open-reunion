package org.openreunion.model;

/** Typed representation of a body's disease and meteor hazard state, replacing sentinel integers. */
public sealed interface ColonyHazardState
        permits ColonyHazardState.None, ColonyHazardState.ActiveDisease, ColonyHazardState.MeteorCapable {

    int MAX_DISEASE_DAYS_REMAINING = 99;

    ColonyHazardState NONE = new None();
    ColonyHazardState METEOR_CAPABLE = new MeteorCapable();

    /** No disease outbreak or meteor-capable hazard window is active. */
    record None() implements ColonyHazardState {}

    /** An active disease countdown in {@code 0..99} days remaining. */
    record ActiveDisease(int daysRemaining) implements ColonyHazardState {
        public ActiveDisease {
            if (daysRemaining < 0 || daysRemaining > MAX_DISEASE_DAYS_REMAINING) {
                throw new IllegalArgumentException("Active disease daysRemaining out of range 0.."
                        + MAX_DISEASE_DAYS_REMAINING + ": " + daysRemaining);
            }
        }
    }

    /** The body is eligible for meteor strikes. */
    record MeteorCapable() implements ColonyHazardState {}
}
