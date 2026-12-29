package org.openreunion.forces.space;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.space.SpaceEncounterRoster.SourceRef;
import org.openreunion.model.UnitClass;

/**
 * Immutable tactical outcome emitted by {@link SpaceCombatSimulator} prior to strategic casualty settlement.
 *
 * <p>Records the battle planet, victory and retreat flags, and surviving ship counts keyed by strategic source and unit
 * class. Entry iteration order is preserved deterministically.
 */
public record SpaceCombatOutcome(
        BodyRef.Planet battlePlanet, boolean playerWon, boolean retreated, Map<SurvivorKey, Integer> survivingCounts) {

    /** Aggregation key pairing a strategic participant source with one space unit class. */
    public record SurvivorKey(SourceRef source, UnitClass unitClass) {
        public SurvivorKey {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(unitClass, "unitClass");
        }
    }

    public SpaceCombatOutcome {
        Objects.requireNonNull(battlePlanet, "battlePlanet");
        Objects.requireNonNull(survivingCounts, "survivingCounts");
        if (retreated && playerWon) {
            throw new IllegalArgumentException("playerWon cannot be true when retreated is true");
        }
        var copy = new LinkedHashMap<SurvivorKey, Integer>(survivingCounts.size());
        for (Map.Entry<SurvivorKey, Integer> entry : survivingCounts.entrySet()) {
            SurvivorKey key = Objects.requireNonNull(entry.getKey(), "survivingCounts key");
            Integer count = Objects.requireNonNull(entry.getValue(), "survivingCounts value");
            if (count < 0) {
                throw new IllegalArgumentException("Surviving count cannot be negative: " + count);
            }
            copy.put(key, count);
        }
        survivingCounts = Collections.unmodifiableMap(copy);
    }

    /** Returns the surviving ship count for {@code source} and {@code unitClass}, or {@code 0} when absent. */
    public int survivingCount(SourceRef source, UnitClass unitClass) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(unitClass, "unitClass");
        return survivingCounts.getOrDefault(new SurvivorKey(source, unitClass), 0);
    }
}
