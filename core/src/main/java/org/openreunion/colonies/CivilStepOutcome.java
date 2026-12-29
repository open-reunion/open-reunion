package org.openreunion.colonies;

import java.util.List;

/** Result of evaluating one eligible colony's civil simulation phase for a single hour. */
public record CivilStepOutcome(
        long taxTwentyFourths,
        boolean colonyLost,
        boolean homeLost,
        int updatedDroids,
        int updatedPopulation,
        List<CivilNoticeEvent> notices) {
    public CivilStepOutcome {
        notices = List.copyOf(notices);
    }

    /** Convenience empty outcome for ineligible bodies. */
    public static CivilStepOutcome empty(int currentDroids, int currentPopulation) {
        return new CivilStepOutcome(0L, false, false, currentDroids, currentPopulation, List.of());
    }
}
