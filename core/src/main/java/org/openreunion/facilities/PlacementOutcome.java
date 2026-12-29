package org.openreunion.facilities;

/** Outcome of attempting manual facility placement on a planetary surface. */
public enum PlacementOutcome {
    PLACED,
    NOT_MANUALLY_BUILDABLE,
    BODY_NOT_ELIGIBLE,
    BUILDING_LIMIT_REACHED,
    NO_BUILDER_HIRED,
    PREREQUISITE_NOT_MET,
    TERRAIN_BLOCKED,
    SITE_OCCUPIED,
    INSUFFICIENT_FUNDS
}
