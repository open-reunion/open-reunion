package org.openreunion.facilities;

import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.universe.BodyRef;

/** The location, work and retained operating values of a facility. */
public record FacilityInstallation(FacilityTypeId type, Site site, Work work, Operation operation) {
    public FacilityInstallation {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(site, "site");
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(operation, "operation");
    }

    /** The actual body and tile coordinates. */
    public record Site(BodyRef body, int column, int row) {
        public Site {
            Objects.requireNonNull(body, "body");
        }
    }

    /** Retained construction work ({@code 0..255}) and the sampled output. */
    public record Work(int remaining, int output) {
        public static final int MAX_REMAINING = 255;

        public Work {
            if (remaining < 0 || remaining > MAX_REMAINING) {
                throw new IllegalArgumentException(
                        "Facility remaining work out of range 0.." + MAX_REMAINING + ": " + remaining);
            }
        }
    }

    /** Retained power, worker and energy allocations and working percentage. */
    public record Operation(boolean powered, int workers, int energy, int working) {}
}
