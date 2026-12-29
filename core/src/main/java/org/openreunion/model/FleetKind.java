package org.openreunion.model;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Canonical mobile player fleet categories, distinct from zero-based permission indices.
 *
 * <p>UI display-label lookup resides outside {@code org.openreunion.model} in presentation layers.
 */
public enum FleetKind {
    ARMY(1, 0, "army", List.of(FleetEquipmentCategory.SPACE_SHIPS, FleetEquipmentCategory.GROUND_UNITS)),
    TRADE(2, 1, "trade", List.of(FleetEquipmentCategory.TRADE_SHIPS)),
    PIRATE(3, 2, "pirate", List.of(FleetEquipmentCategory.SPACE_SHIPS, FleetEquipmentCategory.TRADE_SHIPS)),
    CARRIER(4, 3, "carrier", List.of(FleetEquipmentCategory.SATELLITE_CARRIER));

    private final int kindNumber;
    private final int permissionIndex;
    private final String key;
    private final List<FleetEquipmentCategory> categories;

    FleetKind(int kindNumber, int permissionIndex, String key, List<FleetEquipmentCategory> categories) {
        this.kindNumber = kindNumber;
        this.permissionIndex = permissionIndex;
        this.key = key;
        this.categories = categories;
    }

    /** Returns the one-based group kind number ({@code 1..4}). */
    public int kindNumber() {
        return kindNumber;
    }

    /** Returns the zero-based index into fleet group kind permissions. */
    public int permissionIndex() {
        return permissionIndex;
    }

    /** Returns the canonical lowercase persistence key for this kind. */
    public String key() {
        return key;
    }

    /** Returns the composition categories enabled for this kind in display order. */
    public List<FleetEquipmentCategory> categories() {
        return categories;
    }

    /** Returns whether {@code category} belongs to this fleet kind. */
    public boolean usesCategory(FleetEquipmentCategory category) {
        Objects.requireNonNull(category, "category");
        return categories.contains(category);
    }

    /** Returns the initial composition category shown when opening group composition for this kind. */
    public FleetEquipmentCategory firstCategory() {
        return categories.getFirst();
    }

    /** Returns the previous category before {@code currentCategory}, or {@code currentCategory} when already first. */
    public FleetEquipmentCategory previousCategory(FleetEquipmentCategory currentCategory) {
        Objects.requireNonNull(currentCategory, "currentCategory");
        int idx = categories.indexOf(currentCategory);
        if (idx <= 0) {
            return currentCategory;
        }
        return categories.get(idx - 1);
    }

    /** Returns the next category after {@code currentCategory}, or {@code currentCategory} when already last. */
    public FleetEquipmentCategory nextCategory(FleetEquipmentCategory currentCategory) {
        Objects.requireNonNull(currentCategory, "currentCategory");
        int idx = categories.indexOf(currentCategory);
        if (idx < 0 || idx + 1 >= categories.size()) {
            return currentCategory;
        }
        return categories.get(idx + 1);
    }

    /** Parses a canonical persisted key ({@code army}, {@code trade}, {@code pirate}, {@code carrier}). */
    public static Optional<FleetKind> fromKey(String raw) {
        Objects.requireNonNull(raw, "raw");
        String normalised = raw.toLowerCase(Locale.ROOT);
        for (FleetKind value : values()) {
            if (value.key.equals(normalised)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }

    /** Looks up a kind by its one-based canonical number ({@code 1..4}). */
    public static Optional<FleetKind> fromKindNumber(int kindNumber) {
        for (FleetKind value : values()) {
            if (value.kindNumber == kindNumber) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
