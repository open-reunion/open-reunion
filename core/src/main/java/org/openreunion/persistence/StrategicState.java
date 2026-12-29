package org.openreunion.persistence;

import java.util.Objects;
import org.openreunion.forces.Forces;
import org.openreunion.politics.Politics;

/** Detached state of strategic, civil, personnel, stores, and Space Local owners. */
public record StrategicState(Politics politics, Forces forces, OpeningRecords records, RetainedEconomyState economy) {
    public StrategicState {
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(forces, "forces");
        Objects.requireNonNull(records, "records");
        Objects.requireNonNull(economy, "economy");
    }

    /** Creates a mutable builder initialised with this strategic state. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /** Validated builder for {@link StrategicState}. */
    public static final class Builder {
        private Politics politics;
        private Forces forces;
        private OpeningRecords records;
        private RetainedEconomyState economy;

        private Builder(StrategicState src) {
            this.politics = src.politics;
            this.forces = src.forces;
            this.records = src.records;
            this.economy = src.economy;
        }

        public Builder politics(Politics value) {
            this.politics = Objects.requireNonNull(value, "politics");
            return this;
        }

        public Builder forces(Forces value) {
            this.forces = Objects.requireNonNull(value, "forces");
            return this;
        }

        public Builder records(OpeningRecords value) {
            this.records = Objects.requireNonNull(value, "records");
            return this;
        }

        public Builder economy(RetainedEconomyState value) {
            this.economy = Objects.requireNonNull(value, "economy");
            return this;
        }

        /** Validates invariants and constructs the immutable {@link StrategicState}. */
        public StrategicState build() {
            return new StrategicState(politics, forces, records, economy);
        }
    }
}
