package org.openreunion.forces;

import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.model.ForeignForceMission;

/** Single replaceable delayed foreign-force launch tuple retained by {@link Forces}. */
public sealed interface PendingForeignLaunch permits PendingForeignLaunch.None, PendingForeignLaunch.Scheduled {

    /** No pending delayed foreign-force launch. */
    record None() implements PendingForeignLaunch {}

    /** Delayed launch targeting New Earth for {@code faction}'s 1-based {@code forceNumber}. */
    record Scheduled(FactionId faction, int forceNumber, int timer, ForeignForceMission mission)
            implements PendingForeignLaunch {
        public Scheduled {
            Objects.requireNonNull(faction, "faction");
            Objects.requireNonNull(mission, "mission");
            if (forceNumber < 1) {
                throw new IllegalArgumentException("forceNumber must be positive: " + forceNumber);
            }
            if (timer < 1 || timer > Short.MAX_VALUE) {
                throw new IllegalArgumentException("timer out of range 1..32767: " + timer);
            }
        }
    }
}
