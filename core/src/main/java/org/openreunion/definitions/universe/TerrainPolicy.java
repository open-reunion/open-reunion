package org.openreunion.definitions.universe;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable 256-entry placement-blocking predicate for a surface terrain binding.
 *
 * <p>Covers all tile ordinals {@code 0..255} including tail ordinals {@code 240..255}. Internally copies the backing
 * boolean table so callers cannot mutate policy state.
 */
public final class TerrainPolicy {
    public static final int TILE_COUNT = 256;

    private final int binding;
    private final boolean[] blockedTiles;

    /** Constructs an immutable policy for {@code binding} from a 256-element blocking array. */
    public TerrainPolicy(int binding, boolean[] blockedTiles) {
        if (binding < 1) {
            throw new IllegalArgumentException("Terrain binding must be positive: " + binding);
        }
        Objects.requireNonNull(blockedTiles, "blockedTiles");
        if (blockedTiles.length != TILE_COUNT) {
            throw new IllegalArgumentException(
                    "Terrain policy requires " + TILE_COUNT + " tile entries, got " + blockedTiles.length);
        }
        this.binding = binding;
        this.blockedTiles = blockedTiles.clone();
    }

    /** Returns the 1-based terrain binding ordinal. */
    public int binding() {
        return binding;
    }

    /** Returns {@code true} when {@code tileOrdinal} in {@code 0..255} blocks placement. */
    public boolean isBlocked(int tileOrdinal) {
        if (tileOrdinal < 0 || tileOrdinal >= TILE_COUNT) {
            throw new IllegalArgumentException("Tile ordinal out of range 0..255: " + tileOrdinal);
        }
        return blockedTiles[tileOrdinal];
    }

    /** Returns a defensive copy of all 256 tile-blocking flags. */
    public boolean[] blockedTable() {
        return blockedTiles.clone();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TerrainPolicy that)) {
            return false;
        }
        return binding == that.binding && Arrays.equals(blockedTiles, that.blockedTiles);
    }

    @Override
    public int hashCode() {
        int result = Integer.hashCode(binding);
        result = 31 * result + Arrays.hashCode(blockedTiles);
        return result;
    }

    @Override
    public String toString() {
        return "TerrainPolicy[binding=" + binding + "]";
    }
}
