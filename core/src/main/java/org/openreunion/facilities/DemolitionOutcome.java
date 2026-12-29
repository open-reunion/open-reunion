package org.openreunion.facilities;

/** Outcome of attempting facility demolition on a colony surface. */
public enum DemolitionOutcome {
    DEMOLISHED,
    FACILITY_NOT_FOUND,
    CANNOT_DEMOLISH_COMMAND_CENTRE,
    FACILITY_UNFINISHED
}
