package org.openreunion.colonies;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;

/** Immutable read-only civil status report for a colony without mutating state or consuming random draws. */
public record ColonyStatusReport(
        BodyRef body,
        boolean founded,
        int population,
        int growthRemainder,
        int hospitalRemainder,
        int development,
        int taxRate,
        double morale,
        int targetMorale,
        int housingCapacity,
        int foodCapacity,
        int hospitalCapacity,
        boolean diseaseActive,
        boolean foodShortage,
        boolean housingShortage,
        boolean hospitalPressure,
        boolean medicineShortage,
        boolean stadiumShortage,
        boolean universityShortage,
        int lowMoraleHours,
        List<CivilNoticeEpisode> activeEpisodes) {
    public ColonyStatusReport {
        Objects.requireNonNull(body, "body");
        activeEpisodes = List.copyOf(activeEpisodes);
    }
}
