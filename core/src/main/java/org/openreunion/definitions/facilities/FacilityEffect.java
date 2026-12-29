package org.openreunion.definitions.facilities;

/**
 * Typed gameplay effect owned by a facility type, kept separate from non-gameplay display parameters.
 *
 * <p>Storage capacity is expressed in thousands of tons ({@code 10} = {@code 10,000 t} per ore).
 */
public sealed interface FacilityEffect
        permits FacilityEffect.PowerGeneration, FacilityEffect.OreStorage, FacilityEffect.ConstructionOutput {

    /** Returns the lowercase kebab-case discriminator tag for this effect variant. */
    String kind();

    /** Facility supplies continuous electrical generation output in power units. */
    record PowerGeneration(int output) implements FacilityEffect {
        public static final String KIND = "power-generation";

        public PowerGeneration {
            if (output < 1) {
                throw new IllegalArgumentException("Power generation output must be positive: " + output);
            }
        }

        @Override
        public String kind() {
            return KIND;
        }
    }

    /** Facility expands mineral storage capacity by {@code capacityThousands} × 1,000 tons per ore. */
    record OreStorage(int capacityThousands) implements FacilityEffect {
        public static final String KIND = "ore-storage";

        public OreStorage {
            if (capacityThousands < 1) {
                throw new IllegalArgumentException(
                        "Ore storage capacityThousands must be positive: " + capacityThousands);
            }
        }

        @Override
        public String kind() {
            return KIND;
        }
    }

    /** Facility supplies base construction work output per active hour. */
    record ConstructionOutput(int baseOutput) implements FacilityEffect {
        public static final String KIND = "construction-output";

        public ConstructionOutput {
            if (baseOutput < 1) {
                throw new IllegalArgumentException("Construction baseOutput must be positive: " + baseOutput);
            }
        }

        @Override
        public String kind() {
            return KIND;
        }
    }
}
