package org.openreunion.definitions.facilities;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import org.openreunion.definitions.DefinitionKey;

/**
 * Immutable definition of a facility type including typed category, prerequisites, footprint, demands, qualified
 * gameplay effects, and optional display-only output provenance.
 *
 * <p>Per-surface placement and output multipliers live on {@code SurfaceProfileDefinition}.
 */
public final class FacilityTypeDefinition {
    private final DefinitionKey.FacilityTypeId id;
    private final FacilityCategory category;
    private final BuildPrerequisites buildPrerequisites;
    private final Footprint footprint;
    private final int workerDemand;
    private final int energyDemand;
    private final int cost;
    private final int powerPriority;
    private final int constructionDrawBound;
    private final List<FacilityEffect> effects;
    private final Integer displayOutput;

    private FacilityTypeDefinition(Builder builder) {
        this.id = builder.id;
        this.category = builder.category;
        this.buildPrerequisites = builder.buildPrerequisites;
        this.footprint = builder.footprint;
        this.workerDemand = builder.workerDemand;
        this.energyDemand = builder.energyDemand;
        this.cost = builder.cost;
        this.powerPriority = builder.powerPriority;
        this.constructionDrawBound = builder.constructionDrawBound;
        this.effects = List.copyOf(builder.effects);
        this.displayOutput = builder.displayOutput;
    }

    /** Creates a builder for a facility-type definition. */
    public static Builder builder() {
        return new Builder();
    }

    public DefinitionKey.FacilityTypeId id() {
        return id;
    }

    public FacilityCategory category() {
        return category;
    }

    public BuildPrerequisites buildPrerequisites() {
        return buildPrerequisites;
    }

    public Footprint footprint() {
        return footprint;
    }

    public int workerDemand() {
        return workerDemand;
    }

    public int energyDemand() {
        return energyDemand;
    }

    public int cost() {
        return cost;
    }

    public int powerPriority() {
        return powerPriority;
    }

    public int constructionDrawBound() {
        return constructionDrawBound;
    }

    /** Returns the immutable list of typed gameplay effects owned by this facility type. */
    public List<FacilityEffect> effects() {
        return effects;
    }

    /** Returns the continuous power generation output, or {@code 0} when absent. */
    public int powerGeneration() {
        for (var effect : effects) {
            if (effect instanceof FacilityEffect.PowerGeneration(int output)) {
                return output;
            }
        }
        return 0;
    }

    /** Returns the mineral storage capacity in thousands of tons per ore, or {@code 0} when absent. */
    public int storageCapacityThousands() {
        for (var effect : effects) {
            if (effect instanceof FacilityEffect.OreStorage(int capacityThousands)) {
                return capacityThousands;
            }
        }
        return 0;
    }

    /** Returns the base construction output per active hour, or {@code 0} when absent. */
    public int constructionOutputBase() {
        for (var effect : effects) {
            if (effect instanceof FacilityEffect.ConstructionOutput(int baseOutput)) {
                return baseOutput;
            }
        }
        return 0;
    }

    /** Returns an optional display-only legacy output parameter when present without a direct gameplay effect. */
    public OptionalInt displayOutput() {
        return displayOutput == null ? OptionalInt.empty() : OptionalInt.of(displayOutput);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof FacilityTypeDefinition that)) {
            return false;
        }
        return workerDemand == that.workerDemand
                && energyDemand == that.energyDemand
                && cost == that.cost
                && powerPriority == that.powerPriority
                && constructionDrawBound == that.constructionDrawBound
                && id.equals(that.id)
                && category == that.category
                && buildPrerequisites.equals(that.buildPrerequisites)
                && footprint.equals(that.footprint)
                && effects.equals(that.effects)
                && Objects.equals(displayOutput, that.displayOutput);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                id,
                category,
                buildPrerequisites,
                footprint,
                workerDemand,
                energyDemand,
                cost,
                powerPriority,
                constructionDrawBound,
                effects,
                displayOutput);
    }

    @Override
    public String toString() {
        return "FacilityTypeDefinition[id=" + id.value() + "]";
    }

    /** Builder validating facility-type fields before construction. */
    public static final class Builder {
        private DefinitionKey.FacilityTypeId id;
        private FacilityCategory category;
        private BuildPrerequisites buildPrerequisites = BuildPrerequisites.NONE;
        private Footprint footprint;
        private int workerDemand = -1;
        private int energyDemand = -1;
        private int cost = -1;
        private int powerPriority = -1;
        private int constructionDrawBound = -1;
        private List<FacilityEffect> effects = List.of();
        private Integer displayOutput;

        public Builder id(DefinitionKey.FacilityTypeId id) {
            this.id = Objects.requireNonNull(id, "id");
            return this;
        }

        public Builder category(FacilityCategory category) {
            this.category = Objects.requireNonNull(category, "category");
            return this;
        }

        public Builder buildPrerequisites(BuildPrerequisites buildPrerequisites) {
            this.buildPrerequisites = Objects.requireNonNull(buildPrerequisites, "buildPrerequisites");
            return this;
        }

        public Builder footprint(Footprint footprint) {
            this.footprint = Objects.requireNonNull(footprint, "footprint");
            return this;
        }

        public Builder workerDemand(int workerDemand) {
            this.workerDemand = workerDemand;
            return this;
        }

        public Builder energyDemand(int energyDemand) {
            this.energyDemand = energyDemand;
            return this;
        }

        public Builder cost(int cost) {
            this.cost = cost;
            return this;
        }

        public Builder powerPriority(int powerPriority) {
            this.powerPriority = powerPriority;
            return this;
        }

        public Builder constructionDrawBound(int constructionDrawBound) {
            this.constructionDrawBound = constructionDrawBound;
            return this;
        }

        public Builder effects(List<FacilityEffect> effects) {
            this.effects = Objects.requireNonNull(effects, "effects");
            return this;
        }

        public Builder displayOutput(int displayOutput) {
            if (displayOutput < 1) {
                throw new IllegalArgumentException("Optional displayOutput must be positive: " + displayOutput);
            }
            this.displayOutput = displayOutput;
            return this;
        }

        /** Validates required fields and bounds before returning an immutable {@link FacilityTypeDefinition}. */
        public FacilityTypeDefinition build() {
            if (id == null || category == null || buildPrerequisites == null || footprint == null || effects == null) {
                throw new IllegalStateException("Facility type is missing required fields");
            }
            if (workerDemand < 0 || energyDemand < 0 || cost < 0 || powerPriority < 0 || constructionDrawBound < 1) {
                throw new IllegalStateException("Facility demands, cost, priority, or draw bound out of range");
            }
            var seenKinds = new HashSet<String>(effects.size());
            for (var effect : effects) {
                var nonNullEffect = Objects.requireNonNull(effect, "effect");
                if (!seenKinds.add(nonNullEffect.kind())) {
                    throw new IllegalStateException("Duplicate facility effect kind: " + nonNullEffect.kind());
                }
            }
            return new FacilityTypeDefinition(this);
        }
    }
}
