package org.openreunion.model;

import java.util.Objects;

/**
 * Closed set of ground combat unit animation and overlay effects.
 *
 * <p>{@link #DEFENDER_ARTILLERY_LAUNCH} is retained for the eight-entry classic sprite frame table even though live
 * simulation rounds emit {@link #ARTILLERY_LAUNCH} for both sides and offset defender frames during rendering.
 */
public enum GroundCombatEffect {
    NONE,
    TROOPER_FIRE,
    BATTLE_TANK_FIRE,
    AIRCRAFT_FIRE,
    MISSILE_LAUNCHER_FIRE,
    ARTILLERY_LAUNCH,
    DEFENDER_ARTILLERY_LAUNCH,
    DESTROYED,
    HIT;

    /** Resolves the direct-fire animation effect corresponding to {@code type}. */
    public static GroundCombatEffect firingEffectFor(GroundUnitType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case TROOPER -> TROOPER_FIRE;
            case BATTLE_TANK -> BATTLE_TANK_FIRE;
            case AIRCRAFT -> AIRCRAFT_FIRE;
            case MISSILE_LAUNCHER -> MISSILE_LAUNCHER_FIRE;
        };
    }
}
