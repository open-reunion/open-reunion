package org.openreunion.model;

/** Typed orbital satellite deployment state for a body, replacing signed sentinel integers. */
public sealed interface SatelliteState
        permits SatelliteState.None, SatelliteState.Regular, SatelliteState.Spy, SatelliteState.TheftCooldown {

    int INITIAL_THEFT_COOLDOWN_POINTS = 30;
    int MAX_THEFT_COOLDOWN_POINTS = 128;
    int MIDNIGHT_COOLDOWN_DECAY = 10;

    SatelliteState NONE = new None();
    SatelliteState REGULAR = new Regular();
    SatelliteState SPY = new Spy();

    /** No satellite is stationed in orbit or in theft cooldown. */
    record None() implements SatelliteState {}

    /** An active regular reconnaissance satellite is stationed in orbit. */
    record Regular() implements SatelliteState {}

    /** An active spy satellite is stationed in orbit. */
    record Spy() implements SatelliteState {}

    /** An off-home satellite deployment is in theft cooldown with {@code 1..128} remaining points. */
    record TheftCooldown(int remainingPoints) implements SatelliteState {
        public TheftCooldown {
            if (remainingPoints < 1 || remainingPoints > MAX_THEFT_COOLDOWN_POINTS) {
                throw new IllegalArgumentException("Theft cooldown remainingPoints out of range 1.."
                        + MAX_THEFT_COOLDOWN_POINTS + ": " + remainingPoints);
            }
        }
    }

    /** Returns whether an active regular or spy satellite is stationed in orbit. */
    default boolean isActive() {
        return this instanceof Regular || this instanceof Spy;
    }

    /** Returns whether this body has an active off-home satellite theft cooldown. */
    default boolean isTheftCooldown() {
        return this instanceof TheftCooldown;
    }

    /** Returns the post-midnight state, decaying theft cooldown by {@value #MIDNIGHT_COOLDOWN_DECAY} towards none. */
    default SatelliteState decayAtMidnight() {
        return switch (this) {
            case TheftCooldown(int remainingPoints) -> {
                int next = remainingPoints - MIDNIGHT_COOLDOWN_DECAY;
                yield next <= 0 ? NONE : new TheftCooldown(next);
            }
            case None _, Regular _, Spy _ -> this;
        };
    }
}
