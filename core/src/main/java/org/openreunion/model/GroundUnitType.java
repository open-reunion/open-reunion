package org.openreunion.model;

import java.util.Objects;
import java.util.Optional;

/**
 * Canonical identity for the four mobile ground unit types.
 *
 * <p>Tactical combat stats, weapon weights, animation frame counts, and base-footprint geometry remain encapsulated
 * inside the ground combat simulation package.
 */
public enum GroundUnitType {
    TROOPER(UnitClass.TROOPER),
    BATTLE_TANK(UnitClass.BATTLE_TANK),
    AIRCRAFT(UnitClass.AIRCRAFT),
    MISSILE_LAUNCHER(UnitClass.MISSILE_LAUNCHER);

    private final UnitClass unitClass;

    GroundUnitType(UnitClass unitClass) {
        this.unitClass = unitClass;
    }

    /** Returns the canonical lowercase slug key for this ground unit type. */
    public String key() {
        return unitClass.key();
    }

    /** Returns the shared cross-domain {@link UnitClass} corresponding to this ground unit type. */
    public UnitClass unitClass() {
        return unitClass;
    }

    /** Resolves a ground unit type from its matching {@link UnitClass}. */
    public static GroundUnitType fromUnitClass(UnitClass unitClass) {
        Objects.requireNonNull(unitClass, "unitClass");
        for (GroundUnitType value : values()) {
            if (value.unitClass == unitClass) {
                return value;
            }
        }
        throw new IllegalArgumentException("Not a ground unit class: " + unitClass);
    }

    /** Resolves a ground unit type from its canonical lowercase slug key, or empty when unrecognised. */
    public static Optional<GroundUnitType> fromKey(String key) {
        Objects.requireNonNull(key, "key");
        for (GroundUnitType value : values()) {
            if (value.key().equals(key)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
