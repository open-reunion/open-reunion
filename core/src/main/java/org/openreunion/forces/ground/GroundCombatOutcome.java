package org.openreunion.forces.ground;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.model.GroundUnitType;

/**
 * Immutable tactical outcome emitted by {@link GroundCombatSimulator} prior to strategic casualty settlement.
 *
 * <p>Records the battle body, side orientation, victory and retreat flags, initial totals, and surviving unit counts
 * per ground unit type (including the unassigned attacker reserve pool).
 */
public record GroundCombatOutcome(
        BodyRef battleBody,
        boolean playerAttack,
        boolean playerWon,
        boolean retreated,
        List<Integer> attackerTotals,
        List<Integer> defenderTotals,
        List<Integer> attackerSurvivors,
        List<Integer> defenderSurvivors) {

    public GroundCombatOutcome {
        Objects.requireNonNull(battleBody, "battleBody");
        if (retreated && playerWon) {
            throw new IllegalArgumentException("playerWon cannot be true when retreated is true");
        }
        attackerTotals = copyNonNegativeFour(attackerTotals, "attackerTotals");
        defenderTotals = copyNonNegativeFour(defenderTotals, "defenderTotals");
        attackerSurvivors = copyNonNegativeFour(attackerSurvivors, "attackerSurvivors");
        defenderSurvivors = copyNonNegativeFour(defenderSurvivors, "defenderSurvivors");
    }

    private static List<Integer> copyNonNegativeFour(List<Integer> raw, String label) {
        Objects.requireNonNull(raw, label);
        if (raw.size() != GroundUnitType.values().length) {
            throw new IllegalArgumentException(label + " must contain exactly 4 elements");
        }
        List<Integer> copy = List.copyOf(raw);
        for (int value : copy) {
            if (value < 0) {
                throw new IllegalArgumentException(label + " cannot contain negative value: " + value);
            }
        }
        return copy;
    }
}
