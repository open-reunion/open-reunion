package org.openreunion.definitions.facilities;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.openreunion.definitions.DefinitionKey;

/**
 * Immutable construction prerequisites for placing a facility type.
 *
 * <p>Separates optional required invention knowledge, minimum builder rank, and finished prerequisite facility types
 * without collapsing them into a single level integer or fixed plant booleans.
 */
public final class BuildPrerequisites {
    public static final BuildPrerequisites NONE = new BuildPrerequisites(null, 0, Set.of());

    private final DefinitionKey.InventionId requiredInvention;
    private final int requiredBuilderRank;
    private final Set<DefinitionKey.FacilityTypeId> requiredFacilities;

    private BuildPrerequisites(
            DefinitionKey.InventionId requiredInvention,
            int requiredBuilderRank,
            Set<DefinitionKey.FacilityTypeId> requiredFacilities) {
        if (requiredBuilderRank < 0) {
            throw new IllegalArgumentException("requiredBuilderRank must be non-negative: " + requiredBuilderRank);
        }
        Objects.requireNonNull(requiredFacilities, "requiredFacilities");
        var copy = new LinkedHashSet<DefinitionKey.FacilityTypeId>(requiredFacilities.size());
        for (var facilityId : requiredFacilities) {
            copy.add(Objects.requireNonNull(facilityId, "requiredFacility"));
        }
        this.requiredInvention = requiredInvention;
        this.requiredBuilderRank = requiredBuilderRank;
        this.requiredFacilities = Collections.unmodifiableSet(copy);
    }

    /** Creates construction prerequisites with no required invention. */
    public static BuildPrerequisites of(int requiredBuilderRank, Set<DefinitionKey.FacilityTypeId> requiredFacilities) {
        return new BuildPrerequisites(null, requiredBuilderRank, requiredFacilities);
    }

    /** Creates construction prerequisites requiring {@code requiredInvention} plus builder and facility gates. */
    public static BuildPrerequisites requiringInvention(
            DefinitionKey.InventionId requiredInvention,
            int requiredBuilderRank,
            Set<DefinitionKey.FacilityTypeId> requiredFacilities) {
        return new BuildPrerequisites(
                Objects.requireNonNull(requiredInvention, "requiredInvention"),
                requiredBuilderRank,
                requiredFacilities);
    }

    /** Returns the invention required to unlock this facility, or empty if none is required. */
    public Optional<DefinitionKey.InventionId> requiredInvention() {
        return Optional.ofNullable(requiredInvention);
    }

    public int requiredBuilderRank() {
        return requiredBuilderRank;
    }

    /** Returns the immutable set of finished facility types required before building this facility. */
    public Set<DefinitionKey.FacilityTypeId> requiredFacilities() {
        return requiredFacilities;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BuildPrerequisites that)) {
            return false;
        }
        return requiredBuilderRank == that.requiredBuilderRank
                && Objects.equals(requiredInvention, that.requiredInvention)
                && requiredFacilities.equals(that.requiredFacilities);
    }

    @Override
    public int hashCode() {
        return Objects.hash(requiredInvention, requiredBuilderRank, requiredFacilities);
    }

    @Override
    public String toString() {
        return "BuildPrerequisites[requiredInvention="
                + (requiredInvention == null ? "none" : requiredInvention.value())
                + ", requiredBuilderRank=" + requiredBuilderRank
                + ", requiredFacilities=" + requiredFacilities + "]";
    }
}
