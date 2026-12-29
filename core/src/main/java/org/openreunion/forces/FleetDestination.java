package org.openreunion.forces;

import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;

/** Closed destination target for a player mobile fleet group: either a concrete body or an interstellar system star. */
public sealed interface FleetDestination permits FleetDestination.Body, FleetDestination.SystemStar {

    /** Returns the target star system identity. */
    SystemId system();

    /** Concrete planet or moon destination target. */
    record Body(BodyRef body) implements FleetDestination {
        public Body {
            Objects.requireNonNull(body, "body");
        }

        @Override
        public SystemId system() {
            return body.system();
        }
    }

    /** Interstellar star destination target ({@code planet == 0}) used for system exploration jumps. */
    record SystemStar(SystemId system) implements FleetDestination {
        public SystemStar {
            Objects.requireNonNull(system, "system");
        }
    }
}
