package org.openreunion.definitions.universe;

import java.util.Objects;

/** Immutable surface-map binding associating a role, surface source code, and map variant ({@code 0} is valid). */
public record MapBinding(String role, int surfaceCode, int variant) {
    public static final String SURFACE_MAP_ROLE = "map.surface";

    public MapBinding {
        Objects.requireNonNull(role, "role");
        if (!SURFACE_MAP_ROLE.equals(role)) {
            throw new IllegalArgumentException(
                    "Map binding role must be '" + SURFACE_MAP_ROLE + "', got '" + role + "'");
        }
        if (surfaceCode < 1 || surfaceCode > 11) {
            throw new IllegalArgumentException("Map binding surfaceCode must be in 1..11: " + surfaceCode);
        }
        if (variant < 0) {
            throw new IllegalArgumentException("Map binding variant must be non-negative: " + variant);
        }
    }

    /** Creates a standard surface-map binding for {@code surfaceCode} and {@code variant}. */
    public static MapBinding ofSurface(int surfaceCode, int variant) {
        return new MapBinding(SURFACE_MAP_ROLE, surfaceCode, variant);
    }
}
