package org.openreunion.forces;

import java.util.Objects;
import org.openreunion.model.OreKind;
import org.openreunion.stores.OreStock;

/**
 * Deterministic ore loading and unloading arithmetic for automated trade routes.
 *
 * <p>Pickup loading uses water-filling equal-share allocation across all positive live ore stocks, while hub unloading
 * unloads each carried ore independently up to its destination storage capacity without pulling overfull planetary ore
 * back onto the ship.
 */
public final class TradeRouteTransfer {
    private static final OreKind[] ORES = OreKind.values();

    /** Result of one automated pickup transfer on hour 5 (or direct evaluation). */
    public record LoadOutcome(
            OreStock updatedBodyOres,
            FleetCargo updatedCargo,
            long movedTonnes,
            boolean bodyHasRemainingOre,
            long remainingShipRoom) {
        public LoadOutcome {
            Objects.requireNonNull(updatedBodyOres, "updatedBodyOres");
            Objects.requireNonNull(updatedCargo, "updatedCargo");
        }
    }

    /** Result of one automated hub unload transfer on hour 5. */
    public record UnloadOutcome(
            OreStock updatedHubOres, FleetCargo updatedCargo, long movedTonnes, long remainingShipRoom) {
        public UnloadOutcome {
            Objects.requireNonNull(updatedHubOres, "updatedHubOres");
            Objects.requireNonNull(updatedCargo, "updatedCargo");
        }
    }

    private TradeRouteTransfer() {}

    /**
     * Loads up to {@code availableRoomTonnes} uniformly across positive ore stocks in {@code bodyOres} using exact
     * integer water-filling with deterministic remainder allocation in canonical {@link OreKind} order.
     */
    public static LoadOutcome loadUniformly(OreStock bodyOres, FleetCargo cargo, long availableRoomTonnes) {
        Objects.requireNonNull(bodyOres, "bodyOres");
        Objects.requireNonNull(cargo, "cargo");
        long[] available = new long[ORES.length];
        long totalPositive = 0L;
        for (int i = 0; i < ORES.length; i++) {
            int stock = bodyOres.get(ORES[i]);
            if (stock > 0) {
                available[i] = stock;
                totalPositive += stock;
            }
        }
        if (availableRoomTonnes <= 0L || totalPositive == 0L) {
            return new LoadOutcome(bodyOres, cargo, 0L, totalPositive > 0L, availableRoomTonnes);
        }

        long[] take = new long[ORES.length];
        long remainingToLoad = Math.min(availableRoomTonnes, totalPositive);
        while (remainingToLoad > 0L) {
            int activeCount = 0;
            for (int i = 0; i < ORES.length; i++) {
                if (available[i] - take[i] > 0L) {
                    activeCount++;
                }
            }
            if (activeCount == 0) {
                break;
            }
            long share = remainingToLoad / activeCount;
            if (share == 0L) {
                for (int i = 0; i < ORES.length && remainingToLoad > 0L; i++) {
                    if (available[i] - take[i] > 0L) {
                        take[i] += 1L;
                        remainingToLoad -= 1L;
                    }
                }
                break;
            }
            for (int i = 0; i < ORES.length; i++) {
                long left = available[i] - take[i];
                if (left > 0L) {
                    long delta = Math.min(share, left);
                    take[i] += delta;
                    remainingToLoad -= delta;
                }
            }
        }

        OreStock nextBody = bodyOres;
        OreStock nextCargoOres = cargo.ores();
        long moved = 0L;
        for (int i = 0; i < ORES.length; i++) {
            long amount = take[i];
            if (amount > 0L) {
                int delta = Math.toIntExact(amount);
                nextBody = nextBody.withAddedWrapping(ORES[i], -delta);
                nextCargoOres = nextCargoOres.withAddedWrapping(ORES[i], delta);
                moved += amount;
            }
        }
        FleetCargo nextCargo = new FleetCargo(nextCargoOres, cargo.items());
        boolean bodyHasRemaining = totalPositive > moved;
        long nextRoom = availableRoomTonnes - moved;
        return new LoadOutcome(nextBody, nextCargo, moved, bodyHasRemaining, nextRoom);
    }

    /**
     * Unloads as much of each positive carried ore as fits into {@code hubOres} below {@code hubCapacityTonnes} without
     * transferring overfull hub ore back onto the fleet.
     */
    public static UnloadOutcome unloadPartiallyToHub(
            OreStock hubOres, FleetCargo cargo, long hubCapacityTonnes, long initialAvailableRoomTonnes) {
        Objects.requireNonNull(hubOres, "hubOres");
        Objects.requireNonNull(cargo, "cargo");
        OreStock nextHub = hubOres;
        OreStock nextCargoOres = cargo.ores();
        long moved = 0L;
        for (OreKind ore : ORES) {
            int aboard = nextCargoOres.get(ore);
            if (aboard <= 0) {
                continue;
            }
            int store = nextHub.get(ore);
            long freeRoom = hubCapacityTonnes - store;
            if (freeRoom <= 0L) {
                continue;
            }
            int drop = (int) Math.min(aboard, freeRoom);
            if (drop > 0) {
                nextHub = nextHub.withAddedWrapping(ore, drop);
                nextCargoOres = nextCargoOres.withAddedWrapping(ore, -drop);
                moved += drop;
            }
        }
        FleetCargo nextCargo = new FleetCargo(nextCargoOres, cargo.items());
        return new UnloadOutcome(nextHub, nextCargo, moved, initialAvailableRoomTonnes + moved);
    }

    /** Returns how many positive tonnes in {@code cargo} can currently fit into {@code hubOres} under {@code cap}. */
    public static long totalUnloadableTonnes(OreStock hubOres, FleetCargo cargo, long hubCapacityTonnes) {
        Objects.requireNonNull(hubOres, "hubOres");
        Objects.requireNonNull(cargo, "cargo");
        long total = 0L;
        for (OreKind ore : ORES) {
            int aboard = cargo.ores().get(ore);
            if (aboard <= 0) {
                continue;
            }
            long freeRoom = hubCapacityTonnes - hubOres.get(ore);
            if (freeRoom > 0L) {
                total += Math.min(aboard, freeRoom);
            }
        }
        return total;
    }

    /** Returns whether {@code ores} holds at least one tonne of any positive ore. */
    public static boolean hasPositiveOre(OreStock ores) {
        Objects.requireNonNull(ores, "ores");
        for (OreKind ore : ORES) {
            if (ores.get(ore) > 0) {
                return true;
            }
        }
        return false;
    }

    /** Returns total carried positive ore tonnes across all six ore slots. */
    public static long totalOreAboard(FleetCargo cargo) {
        Objects.requireNonNull(cargo, "cargo");
        long total = 0L;
        for (OreKind ore : ORES) {
            int amount = cargo.ores().get(ore);
            if (amount > 0) {
                total += amount;
            }
        }
        return total;
    }
}
