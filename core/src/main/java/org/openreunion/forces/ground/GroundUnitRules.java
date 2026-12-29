package org.openreunion.forces.ground;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.UnitClass;

/**
 * Package-private tactical constants, balance stats, effect frame counts, and base-footprint geometry for ground
 * combat, keeping simulation rules out of {@link GroundUnitType} and presentation layers.
 */
final class GroundUnitRules {
    static final int BASE_ORIGIN_Y = 4;

    private static final int[] WEAPON_WEIGHTS = {2, 7, 9};

    private GroundUnitRules() {}

    /** Returns the per-unit attack or defence multiplier for weapon slot index {@code 0..2}. */
    static int weaponWeight(int weaponSlotIndex) {
        if (weaponSlotIndex < 0 || weaponSlotIndex >= WEAPON_WEIGHTS.length) {
            throw new IllegalArgumentException("Weapon slot out of range 0..2: " + weaponSlotIndex);
        }
        return WEAPON_WEIGHTS[weaponSlotIndex];
    }

    /** Returns the animation frame count for a non-{@link GroundCombatEffect#NONE} ground combat effect. */
    static int effectFrames(GroundCombatEffect effect) {
        Objects.requireNonNull(effect, "effect");
        return switch (effect) {
            case TROOPER_FIRE, BATTLE_TANK_FIRE, AIRCRAFT_FIRE, MISSILE_LAUNCHER_FIRE, HIT -> 4;
            case ARTILLERY_LAUNCH, DEFENDER_ARTILLERY_LAUNCH -> 9;
            case DESTROYED -> 10;
            case NONE -> throw new IllegalArgumentException("Effect NONE has no animation frames");
        };
    }

    /**
     * Returns whether the given side owns the defending {@code 2x2} colony base rather than the {@code 1x1} assault
     * landing base.
     */
    static boolean isTwoByTwoBase(boolean playerAttack, boolean attackerSide) {
        return playerAttack != attackerSide;
    }

    /** Returns the top-left tile X coordinate of the base footprint for the given battle orientation and side. */
    static int baseOriginX(boolean playerAttack, boolean attackerSide) {
        if (attackerSide) {
            return 0;
        }
        return playerAttack ? 14 : 15;
    }

    /** Returns whether tile {@code (tileX, tileY)} falls inside the given side's canonical base footprint. */
    static boolean baseOccupiesTile(boolean playerAttack, boolean attackerSide, int tileX, int tileY) {
        int originX = baseOriginX(playerAttack, attackerSide);
        if (isTwoByTwoBase(playerAttack, attackerSide)) {
            return (tileX == originX || tileX == originX + 1) && (tileY == BASE_ORIGIN_Y || tileY == BASE_ORIGIN_Y + 1);
        }
        return tileX == originX && tileY == BASE_ORIGIN_Y;
    }

    /** Returns the shared military {@link UnitClass} matching {@code type}. */
    static UnitClass unitClass(GroundUnitType type) {
        return Objects.requireNonNull(type, "type").unitClass();
    }

    /** Maximum units assignable into one tactical slot. */
    static int slotCap(GroundUnitType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case TROOPER, BATTLE_TANK -> 30;
            case AIRCRAFT -> 10;
            case MISSILE_LAUNCHER -> 5;
        };
    }

    /** Per-unit foreign attack weight. */
    static int alienAttack(GroundUnitType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case TROOPER -> 2;
            case BATTLE_TANK -> 13;
            case AIRCRAFT -> 28;
            case MISSILE_LAUNCHER -> 0;
        };
    }

    /** Per-unit foreign defence and projectile power weight. */
    static int alienDefence(GroundUnitType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case TROOPER, BATTLE_TANK -> 0;
            case AIRCRAFT -> 9;
            case MISSILE_LAUNCHER -> 45;
        };
    }

    /** Weapon cooldown reset value when firing or attacking. */
    static int cooldown(GroundUnitType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case TROOPER -> 30;
            case BATTLE_TANK -> 20;
            case AIRCRAFT -> 10;
            case MISSILE_LAUNCHER -> 60;
        };
    }

    /** Incoming damage multiplier. */
    static int vulnerability(GroundUnitType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case TROOPER -> 40;
            case BATTLE_TANK -> 20;
            case AIRCRAFT -> 5;
            case MISSILE_LAUNCHER -> 10;
        };
    }

    /** Delay ticks consumed between movement substeps. */
    static int moveDelay(GroundUnitType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case TROOPER -> 7;
            case BATTLE_TANK -> 6;
            case AIRCRAFT -> 4;
            case MISSILE_LAUNCHER -> 10;
        };
    }

    /** Returns the baseline display strength shown in ground assignment and tactical sidebar cards. */
    static int displayStrength(GroundUnitType type, int count) {
        return count * alienAttack(type);
    }

    /** Returns the physical row-1 {@code FleetComposition} slot index for {@code type}. */
    static int fleetSlotIndex(GroundUnitType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case TROOPER -> 0;
            case BATTLE_TANK -> 1;
            case AIRCRAFT -> 2;
            case MISSILE_LAUNCHER -> 3;
        };
    }

    /** Creates a mutable {@link EnumMap} with all four ground unit types initialised to {@code 0}. */
    static EnumMap<GroundUnitType, Integer> zeroedCounts() {
        var counts = new EnumMap<GroundUnitType, Integer>(GroundUnitType.class);
        for (GroundUnitType type : GroundUnitType.values()) {
            counts.put(type, 0);
        }
        return counts;
    }

    /** Creates a mutable {@link EnumMap} populated from the canonical 4-element ground unit count list. */
    static EnumMap<GroundUnitType, Integer> countsFromList(List<Integer> list) {
        Objects.requireNonNull(list, "list");
        GroundUnitType[] types = GroundUnitType.values();
        requireFourEntries(list, types.length);
        var counts = new EnumMap<GroundUnitType, Integer>(GroundUnitType.class);
        for (int i = 0; i < types.length; i++) {
            counts.put(types[i], Objects.requireNonNull(list.get(i), "count for " + types[i]));
        }
        return counts;
    }

    /** Builds an immutable enum-keyed map from the canonical 4-element ground unit count list. */
    static Map<GroundUnitType, Integer> immutableCountsFromList(List<Integer> list) {
        Objects.requireNonNull(list, "list");
        GroundUnitType[] types = GroundUnitType.values();
        requireFourEntries(list, types.length);
        var builder = UnmodifiableEnumMap.<GroundUnitType, Integer>builder(GroundUnitType.class);
        for (int i = 0; i < types.length; i++) {
            builder.put(types[i], Objects.requireNonNull(list.get(i), "count for " + types[i]));
        }
        return builder.build();
    }

    private static void requireFourEntries(List<Integer> list, int expected) {
        if (list.size() != expected) {
            throw new IllegalArgumentException("Expected " + expected + " ground unit entries, got " + list.size());
        }
    }

    /** Converts a ground unit count map into the canonical 4-element ordered list. */
    static List<Integer> countsToList(Map<GroundUnitType, Integer> counts) {
        Objects.requireNonNull(counts, "counts");
        return List.of(
                counts.getOrDefault(GroundUnitType.TROOPER, 0),
                counts.getOrDefault(GroundUnitType.BATTLE_TANK, 0),
                counts.getOrDefault(GroundUnitType.AIRCRAFT, 0),
                counts.getOrDefault(GroundUnitType.MISSILE_LAUNCHER, 0));
    }
}
