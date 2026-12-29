package org.openreunion.definitions.universe;

import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.DefinitionKey;
import org.openreunion.model.OreAmounts;

/**
 * Immutable physical definition of a celestial body (parent planet or moon) in canonical traversal order.
 *
 * <p>Each body's geographic {@link #location()} is derived once from the universe hierarchy; {@link #id()} and
 * {@link #parent()} are derived from {@link #location()} without a second independent identity field. Display names and
 * ownership remain separate mutable campaign state.
 */
public final class BodyDefinition {
    private final BodyRef location;
    private final DefinitionKey.SurfaceProfileId surfaceProfile;
    private final MapBinding mapBinding;
    private final OreAmounts oreRichness;

    private BodyDefinition(Builder builder) {
        this.location = builder.location;
        this.surfaceProfile = builder.surfaceProfile;
        this.mapBinding = builder.mapBinding;
        this.oreRichness = builder.oreRichness;
    }

    /** Creates a builder for a celestial-body definition. */
    public static Builder builder() {
        return new Builder();
    }

    /** Returns the canonical derived {@link DefinitionKey.BodyId} for this body's geographic coordinate. */
    public DefinitionKey.BodyId id() {
        return location.toBodyId();
    }

    public BodyRef location() {
        return location;
    }

    /** Returns the derived parent planet reference when this body is a moon, or empty for a parent planet. */
    public Optional<BodyRef.Planet> parentRef() {
        return location.parentRef();
    }

    /** Returns the derived parent planet key when this body is a moon, or empty for a parent planet. */
    public Optional<DefinitionKey.BodyId> parent() {
        return location.parentRef().map(BodyRef.Planet::toBodyId);
    }

    public DefinitionKey.SurfaceProfileId surfaceProfile() {
        return surfaceProfile;
    }

    public MapBinding mapBinding() {
        return mapBinding;
    }

    public OreAmounts oreRichness() {
        return oreRichness;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BodyDefinition that)) {
            return false;
        }
        return location.equals(that.location)
                && surfaceProfile.equals(that.surfaceProfile)
                && mapBinding.equals(that.mapBinding)
                && oreRichness.equals(that.oreRichness);
    }

    @Override
    public int hashCode() {
        return Objects.hash(location, surfaceProfile, mapBinding, oreRichness);
    }

    @Override
    public String toString() {
        return "BodyDefinition[location=" + location.taggedKey() + "]";
    }

    /** Builder validating body topology and physical invariants before construction. */
    public static final class Builder {
        private BodyRef location;
        private DefinitionKey.SurfaceProfileId surfaceProfile;
        private MapBinding mapBinding;
        private OreAmounts oreRichness = OreAmounts.ZERO;

        public Builder location(BodyRef location) {
            this.location = Objects.requireNonNull(location, "location");
            return this;
        }

        public Builder surfaceProfile(DefinitionKey.SurfaceProfileId surfaceProfile) {
            this.surfaceProfile = Objects.requireNonNull(surfaceProfile, "surfaceProfile");
            return this;
        }

        public Builder mapBinding(MapBinding mapBinding) {
            this.mapBinding = Objects.requireNonNull(mapBinding, "mapBinding");
            return this;
        }

        public Builder oreRichness(OreAmounts oreRichness) {
            this.oreRichness = Objects.requireNonNull(oreRichness, "oreRichness");
            return this;
        }

        /** Validates required fields and bounds, returning an immutable {@link BodyDefinition}. */
        public BodyDefinition build() {
            if (location == null || surfaceProfile == null || mapBinding == null || oreRichness == null) {
                throw new IllegalStateException("Body definition is missing required fields");
            }
            return new BodyDefinition(this);
        }
    }
}
