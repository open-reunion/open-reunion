package org.openreunion.forces.space;

import java.util.Objects;
import org.openreunion.model.SpaceUnitType;
import org.openreunion.model.UnitClass;
import org.openreunion.random.SemanticRandom;

/**
 * Tactical and roster parameters for the four space-combat ship classes.
 *
 * <p>Light craft ({@link #HUNTER} and {@link #STARFIGHTER}) take reduced efficiency against capital ships
 * ({@link #DESTROYER} and {@link #CRUISER}) and roll an instant-kill chance when hitting another light craft.
 */
enum SpaceShipClass {
    HUNTER(SpaceUnitType.HUNTER, UnitClass.HUNTER, 800, 11, 60, 10, 30, 90, 0, 2, CraftType.LIGHT),
    STARFIGHTER(SpaceUnitType.STARFIGHTER, UnitClass.STARFIGHTER, 2000, 68, 40, 30, 40, 70, 0, 2, CraftType.LIGHT),
    DESTROYER(SpaceUnitType.DESTROYER, UnitClass.DESTROYER, 5000, 374, 30, 30, 40, 70, 2, 3, CraftType.CAPITAL),
    CRUISER(SpaceUnitType.CRUISER, UnitClass.CRUISER, 12000, 840, 30, 20, 50, 50, 300, 1000, CraftType.CAPITAL);

    enum CraftType {
        LIGHT,
        CAPITAL
    }

    private final SpaceUnitType spaceUnitType;
    private final UnitClass unitClass;
    private final int baseHitPoints;
    private final int alienDamage;
    private final int spawnXBase;
    private final int spawnXSpan;
    private final int spawnYBase;
    private final int spawnYSpan;
    private final int cooldownBase;
    private final int cooldownSpan;
    private final CraftType craftType;

    SpaceShipClass(
            SpaceUnitType spaceUnitType,
            UnitClass unitClass,
            int baseHitPoints,
            int alienDamage,
            int spawnXBase,
            int spawnXSpan,
            int spawnYBase,
            int spawnYSpan,
            int cooldownBase,
            int cooldownSpan,
            CraftType craftType) {
        this.spaceUnitType = Objects.requireNonNull(spaceUnitType, "spaceUnitType");
        this.unitClass = unitClass;
        this.baseHitPoints = baseHitPoints;
        this.alienDamage = alienDamage;
        this.spawnXBase = spawnXBase;
        this.spawnXSpan = spawnXSpan;
        this.spawnYBase = spawnYBase;
        this.spawnYSpan = spawnYSpan;
        this.cooldownBase = cooldownBase;
        this.cooldownSpan = cooldownSpan;
        this.craftType = Objects.requireNonNull(craftType, "craftType");
    }

    static SpaceShipClass fromUnitClass(UnitClass unitClass) {
        return switch (SpaceUnitType.fromUnitClass(unitClass)) {
            case HUNTER -> HUNTER;
            case STARFIGHTER -> STARFIGHTER;
            case DESTROYER -> DESTROYER;
            case CRUISER -> CRUISER;
        };
    }

    SpaceUnitType spaceUnitType() {
        return spaceUnitType;
    }

    UnitClass unitClass() {
        return unitClass;
    }

    int slotIndex() {
        return switch (this) {
            case HUNTER -> 0;
            case STARFIGHTER -> 1;
            case DESTROYER -> 2;
            case CRUISER -> 3;
        };
    }

    int baseHitPoints() {
        return baseHitPoints;
    }

    /**
     * Per-ship damage for all computer-controlled foreign forces and garrisons (both hostile and allied), which track
     * hull counts without per-slot weapon attachments or commander XP.
     *
     * <p>Equals the class's unscaled full-loadout weapon sum (matching a fully armed player ship at
     * {@code fighterExperience = 20}, {@code 1.0x}). Player ships scale from {@code 2/3x} at XP {@code 0} up to
     * {@code ~1.32x} at max XP {@code 90} (exceeding this baseline past XP {@code 20}, subject to integer rounding).
     */
    int alienDamage() {
        return alienDamage;
    }

    CraftType craftType() {
        return craftType;
    }

    int adjustedDamageAgainst(SpaceShipClass target, int rawDamage) {
        Objects.requireNonNull(target, "target");
        if (craftType == CraftType.LIGHT && target.craftType == CraftType.CAPITAL) {
            return rawDamage / 3;
        }
        return rawDamage;
    }

    /** Returns the inclusive instant-kill threshold (0..99 roll) for a light-craft hit against another light craft. */
    int instantKillThresholdPercent(SpaceShipClass target) {
        Objects.requireNonNull(target, "target");
        if (craftType != CraftType.LIGHT || target.craftType != CraftType.LIGHT) {
            throw new IllegalArgumentException(
                    "Instant-kill chance applies only between light craft: " + this + " -> " + target);
        }
        if (this == HUNTER) {
            return target == HUNTER ? 3 : 1;
        }
        return target == HUNTER ? 6 : 3;
    }

    int rollSpawnX(boolean mirroredStart, SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        int x = spawnXBase + random.nextWord(spawnXSpan);
        return mirroredStart ? SpaceFlightPaths.ARENA_MIRROR_X - x : x;
    }

    int rollSpawnY(SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        return spawnYBase + random.nextWord(spawnYSpan);
    }

    int rollMoveCooldown(SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        return (cooldownBase + random.nextWord(cooldownSpan)) & 0xFF;
    }
}
