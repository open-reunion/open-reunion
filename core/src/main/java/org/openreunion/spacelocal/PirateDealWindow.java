package org.openreunion.spacelocal;

/**
 * Activated calendar component stamp window for a Space Local pirate deal, retaining exact un-normalised components
 * produced by single-carry initialisation and post-outcome {@code endYear = 0} consumption writes.
 */
public record PirateDealWindow(
        int startYear,
        int startMonth,
        int startDay,
        int startHour,
        int endYear,
        int endMonth,
        int endDay,
        int endHour) {

    /** Returns a copy of this window with {@code endYear} set to zero after outcome resolution. */
    public PirateDealWindow consumed() {
        return new PirateDealWindow(startYear, startMonth, startDay, startHour, 0, endMonth, endDay, endHour);
    }
}
