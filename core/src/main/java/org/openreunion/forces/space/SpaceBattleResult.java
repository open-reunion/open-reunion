package org.openreunion.forces.space;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.Forces;

/** Immutable settled outcome and booked strategic losses produced once when a space battle finishes or retreats. */
public record SpaceBattleResult(
        long battleId,
        long resultId,
        BodyRef.Planet battlePlanet,
        boolean playerWon,
        boolean retreated,
        List<Integer> playerLosses,
        List<Integer> hostileLosses,
        Forces updatedForces) {
    public SpaceBattleResult {
        if (battleId < 1L || resultId < 1L) {
            throw new IllegalArgumentException("battleId and resultId must be positive");
        }
        Objects.requireNonNull(battlePlanet, "battlePlanet");
        Objects.requireNonNull(playerLosses, "playerLosses");
        Objects.requireNonNull(hostileLosses, "hostileLosses");
        Objects.requireNonNull(updatedForces, "updatedForces");
        if (playerLosses.size() != 4 || hostileLosses.size() != 4) {
            throw new IllegalArgumentException("Loss arrays must contain exactly 4 space classes");
        }
        playerLosses = List.copyOf(playerLosses);
        hostileLosses = List.copyOf(hostileLosses);
    }
}
