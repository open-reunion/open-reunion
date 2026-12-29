package org.openreunion.forces.ground;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.Forces;
import org.openreunion.model.GroundUnitType;

/**
 * Immutable pre-result outcome and booked strategic casualties produced once when a ground battle finishes or retreats.
 */
public record GroundBattleResult(
        long battleId,
        long resultId,
        BodyRef battleBody,
        boolean playerAttack,
        boolean playerWon,
        boolean retreated,
        List<Integer> attackerLosses,
        List<Integer> defenderLosses,
        List<Integer> attackerSurvivors,
        List<Integer> defenderSurvivors,
        Forces updatedForces) {

    public GroundBattleResult {
        if (battleId < 1L || resultId < 1L) {
            throw new IllegalArgumentException("battleId and resultId must be positive");
        }
        Objects.requireNonNull(battleBody, "battleBody");
        attackerLosses = copyFour(attackerLosses, "attackerLosses");
        defenderLosses = copyFour(defenderLosses, "defenderLosses");
        attackerSurvivors = copyFour(attackerSurvivors, "attackerSurvivors");
        defenderSurvivors = copyFour(defenderSurvivors, "defenderSurvivors");
        Objects.requireNonNull(updatedForces, "updatedForces");
    }

    private static List<Integer> copyFour(List<Integer> values, String label) {
        Objects.requireNonNull(values, label);
        if (values.size() != GroundUnitType.values().length) {
            throw new IllegalArgumentException(label + " must contain exactly 4 ground unit types");
        }
        return List.copyOf(values);
    }
}
