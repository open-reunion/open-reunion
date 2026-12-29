package org.openreunion.forces;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.facilities.FacilityEffect;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.forces.Forces.LocalForce;

/** Resolves effective per-body ore storage capacity in tonnes and computes finished storage facility totals. */
public final class BodyCapacityResolver {
    private static final long STATION_CAPACITY_TONNES = 10_000L;

    private BodyCapacityResolver() {}

    /**
     * Computes total storage capacity in thousands of tonnes summed over finished storage facilities residing on
     * {@code body}.
     */
    public static int computeStorageThousands(
            BodyRef body, List<FacilityInstallation> facilities, DefinitionCatalogue catalogue) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(facilities, "facilities");
        Objects.requireNonNull(catalogue, "catalogue");
        long total = 0L;
        for (FacilityInstallation installation : facilities) {
            if (!installation.site().body().equals(body) || installation.work().remaining() != 0) {
                continue;
            }
            for (FacilityEffect effect :
                    catalogue.facilityType(installation.type()).effects()) {
                if (effect instanceof FacilityEffect.OreStorage storage) {
                    total += storage.capacityThousands();
                }
            }
        }
        if (total > Short.MAX_VALUE) {
            throw new IllegalArgumentException("Storage capacity exceeds 16-bit signed limit: " + total);
        }
        return (int) total;
    }

    /**
     * Resolves effective ore storage capacity in tonnes for {@code body} using retained active local-force capacity,
     * uncolonised player miner-station backing ({@code 10,000 t}), and the station-expansion Improvement precedence.
     * Unowned or zero-station bodies without a local force report {@code 0 t}.
     */
    public static long resolveCapacityTonnes(
            BodyRef body,
            Forces forces,
            boolean ownedByPlayer,
            boolean founded,
            boolean foundingPending,
            int droids,
            boolean moreMinerStationsEnabled) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(forces, "forces");
        if (droids < 0) {
            throw new IllegalArgumentException("Droid count cannot be negative: " + droids);
        }
        Optional<LocalForce> localForce = forces.localForceAt(body);
        if (moreMinerStationsEnabled && ownedByPlayer && !founded && (localForce.isEmpty() || foundingPending)) {
            if (foundingPending) {
                return STATION_CAPACITY_TONNES * Math.max(droids, 1);
            }
            return droids > 0 ? STATION_CAPACITY_TONNES * droids : 0L;
        }
        if (localForce.isPresent()) {
            return Integer.toUnsignedLong(localForce.get().capacityThousands() & 0xFFFF) * 1_000L;
        }
        if (ownedByPlayer && !founded && droids > 0) {
            return STATION_CAPACITY_TONNES;
        }
        return 0L;
    }
}
