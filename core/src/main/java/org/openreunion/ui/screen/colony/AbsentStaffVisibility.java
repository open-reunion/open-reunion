package org.openreunion.ui.screen.colony;

import java.util.Objects;

/**
 * Visibility predicate for Command Room advisor portraits during door, window, and console redraws.
 *
 * <p>Advisors currently away at university courses or off-site assignments stay hidden across every redraw kind and
 * become visible again only once hired and present.
 */
public final class AbsentStaffVisibility {
    /** Distinct Command Room redraw triggers that refresh occupant portraits. */
    public enum RedrawKind {
        DOOR,
        WINDOW,
        CONSOLE
    }

    private AbsentStaffVisibility() {}

    /**
     * Returns {@code true} iff an advisor slot is hired and neither away on a university course nor loaned out for
     * external technical work.
     */
    public static boolean isVisibleInCommandRoom(
            RedrawKind redrawKind, boolean hired, boolean awayOnCourse, boolean awayOnLoan) {
        Objects.requireNonNull(redrawKind, "redrawKind");
        return hired && !awayOnCourse && !awayOnLoan;
    }
}
