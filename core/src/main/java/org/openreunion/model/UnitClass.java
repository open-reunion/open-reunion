package org.openreunion.model;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** The eight foreign military unit classes in canonical visit order (four space classes, four ground classes). */
public enum UnitClass {
    HUNTER("hunter", Domain.SPACE),
    STARFIGHTER("starfighter", Domain.SPACE),
    DESTROYER("destroyer", Domain.SPACE),
    CRUISER("cruiser", Domain.SPACE),
    TROOPER("trooper", Domain.GROUND),
    BATTLE_TANK("battle-tank", Domain.GROUND),
    AIRCRAFT("aircraft", Domain.GROUND),
    MISSILE_LAUNCHER("missile-launcher", Domain.GROUND);

    /** Combat theatre of a military unit class. */
    public enum Domain {
        SPACE,
        GROUND
    }

    private static final Map<String, UnitClass> BY_KEY = buildKeyMap();

    private final String key;
    private final Domain domain;

    UnitClass(String key, Domain domain) {
        this.key = key;
        this.domain = domain;
    }

    /** Returns the canonical semantic slug for this unit class. */
    public String key() {
        return key;
    }

    /** Returns whether this class operates in space or ground combat. */
    public Domain domain() {
        return domain;
    }

    /** Resolves a canonical slug key to its {@link UnitClass}, or empty when unrecognised. */
    public static Optional<UnitClass> fromKey(String key) {
        Objects.requireNonNull(key, "key");
        return Optional.ofNullable(BY_KEY.get(key));
    }

    // fromKey runs hundreds of times per save/seed decode and during fleet UI rendering.
    // Pre-index an immutable map once to avoid per-call values() cloning and linear scans,
    // and fail fast on duplicate keys.
    private static Map<String, UnitClass> buildKeyMap() {
        UnitClass[] values = values();
        var map = new HashMap<String, UnitClass>(values.length * 2);
        for (UnitClass value : values) {
            if (map.put(value.key, value) != null) {
                throw new IllegalStateException("Duplicate UnitClass key: " + value.key);
            }
        }
        return Map.copyOf(map);
    }
}
