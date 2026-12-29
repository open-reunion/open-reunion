package org.openreunion.model;

import java.util.Objects;
import java.util.Optional;

/**
 * Canonical identity for the four space-combat ship classes.
 *
 * <p>Tactical combat stats, spawn envelopes, damage scaling, and cooldown rules remain encapsulated inside the space
 * combat simulation package.
 */
public enum SpaceUnitType {
    HUNTER(UnitClass.HUNTER),
    STARFIGHTER(UnitClass.STARFIGHTER),
    DESTROYER(UnitClass.DESTROYER),
    CRUISER(UnitClass.CRUISER);

    private final UnitClass unitClass;

    SpaceUnitType(UnitClass unitClass) {
        this.unitClass = unitClass;
    }

    /** Returns the canonical lowercase slug key for this space ship class. */
    public String key() {
        return unitClass.key();
    }

    /** Returns the shared cross-domain {@link UnitClass} corresponding to this space ship class. */
    public UnitClass unitClass() {
        return unitClass;
    }

    /** Resolves a space unit type from its matching {@link UnitClass}. */
    public static SpaceUnitType fromUnitClass(UnitClass unitClass) {
        Objects.requireNonNull(unitClass, "unitClass");
        for (SpaceUnitType value : values()) {
            if (value.unitClass == unitClass) {
                return value;
            }
        }
        throw new IllegalArgumentException("Not a space unit class: " + unitClass);
    }

    /** Resolves a space unit type from its canonical lowercase slug key, or empty when unrecognised. */
    public static Optional<SpaceUnitType> fromKey(String key) {
        Objects.requireNonNull(key, "key");
        for (SpaceUnitType value : values()) {
            if (value.key().equals(key)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
