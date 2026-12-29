package org.openreunion.forces.space;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.space.SpaceCombatOutcome.SurvivorKey;
import org.openreunion.forces.space.SpaceEncounterRoster.CollectedShipGroup;
import org.openreunion.forces.space.SpaceShipClass.CraftType;
import org.openreunion.forces.space.TacticalFleetSide.TacticalShip;
import org.openreunion.model.BattleSide;
import org.openreunion.random.SemanticRandom;

/**
 * Pure tactical space-combat simulator operating exclusively on an assembled {@link SpaceEncounterRoster} and the
 * campaign {@link SemanticRandom} stream.
 *
 * <p>Produces an immutable {@link SpaceCombatOutcome} describing surviving ship counts by source and class; strategic
 * casualty booking is handled separately by {@link SpaceBattleBooker}.
 */
public final class SpaceCombatSimulator {
    private static final int HIT_CHANCE_PERCENT = 11;
    private static final int CADENCE_TICKS = 4;

    private final BodyRef.Planet battlePlanet;
    private final TacticalFleetSide attackers;
    private final TacticalFleetSide defenders;
    private int stepNo;
    private boolean exploding;
    private boolean battleOver;

    private SpaceCombatSimulator(
            BodyRef.Planet battlePlanet, TacticalFleetSide attackers, TacticalFleetSide defenders) {
        this.battlePlanet = battlePlanet;
        this.attackers = attackers;
        this.defenders = defenders;
        this.stepNo = 0;
        this.exploding = false;
        this.battleOver = false;
    }

    /** Spawns initial tactical fleets from {@code roster} using {@code random}. */
    public static SpaceCombatSimulator create(SpaceEncounterRoster roster, SemanticRandom random) {
        Objects.requireNonNull(roster, "roster");
        Objects.requireNonNull(random, "random");

        var attackerShips = new ArrayList<TacticalShip>(roster.attackerShipCount());
        var defenderShips = new ArrayList<TacticalShip>(roster.defenderShipCount());
        int nextShipId = 1;

        for (CollectedShipGroup group : roster.groups()) {
            SpaceShipClass shipClass = SpaceShipClass.fromUnitClass(group.unitClass());
            for (int n = 0; n < group.count(); n++) {
                int x = shipClass.rollSpawnX(group.mirroredStart(), random);
                int y = shipClass.rollSpawnY(random);
                int routeLength = random.nextWord(6) + 2;
                int flightProfile = SpaceFlightPaths.pickInitialProfile(random);
                var ship = new TacticalShip(
                        nextShipId++,
                        group.side(),
                        group.source(),
                        shipClass,
                        group.damagePerShip(),
                        group.hitPointsPerShip(),
                        x,
                        y,
                        routeLength,
                        flightProfile);
                if (group.side() == BattleSide.ATTACKER) {
                    attackerShips.add(ship);
                } else {
                    defenderShips.add(ship);
                }
            }
        }
        var attackerSide = new TacticalFleetSide(BattleSide.ATTACKER, attackerShips.toArray(TacticalShip[]::new));
        var defenderSide = new TacticalFleetSide(BattleSide.DEFENDER, defenderShips.toArray(TacticalShip[]::new));
        return new SpaceCombatSimulator(roster.battlePlanet(), attackerSide, defenderSide);
    }

    /** Advances combat by one tick on a {@code 1..4} cadence while waiting for active explosions to complete. */
    public void step(SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        stepNo++;
        if (stepNo > CADENCE_TICKS) {
            stepNo = 1;
        }
        if (stepNo != 1) {
            return;
        }
        stepSide(attackers, defenders, random);
        stepSide(defenders, attackers, random);
        boolean attackerExploding = attackers.advanceExplosions();
        boolean defenderExploding = defenders.advanceExplosions();
        exploding = attackerExploding || defenderExploding;
        if (!attackers.hasLiveShips() || !defenders.hasLiveShips()) {
            battleOver = true;
        }
        if (exploding) {
            battleOver = false;
        }
    }

    private void stepSide(TacticalFleetSide acting, TacticalFleetSide opposing, SemanticRandom random) {
        int initialOwnLive = acting.liveCount();
        int facing = acting.horizontalFacing();
        for (int i = 0; i < initialOwnLive; i++) {
            TacticalShip ship = acting.shipAt(i);
            if (ship.hitPoints <= 0) {
                continue;
            }
            if (ship.moveCooldown == 0) {
                int code = SpaceFlightPaths.stepCode(ship.flightProfile, ship.routeLength, ship.stepIndex);
                int heading = SpaceFlightPaths.headingForCode(ship.flightProfile, code);
                ship.x = (ship.x + SpaceFlightPaths.deltaX(heading, facing)) & 0xFF;
                ship.y = (ship.y + SpaceFlightPaths.deltaY(heading)) & 0xFF;
                ship.stepIndex++;
                int nextStepCode = SpaceFlightPaths.stepCode(ship.flightProfile, ship.routeLength, ship.stepIndex);
                if (nextStepCode == 0) {
                    ship.routeLength = random.nextWord(6) + 2;
                    ship.flightProfile = SpaceFlightPaths.pickZoneProfile(ship.x, ship.y, facing, random);
                    ship.stepIndex = 1;
                }
                ship.moveCooldown = ship.shipClass.rollMoveCooldown(random);
            } else {
                ship.moveCooldown--;
            }

            if (!opposing.hasLiveShips()) {
                battleOver = true;
                continue;
            }
            int targetIndex = random.nextWord(opposing.liveCount());
            TacticalShip target = opposing.shipAt(targetIndex);
            if (random.nextWord(100) < HIT_CHANCE_PERCENT) {
                int damage = ship.shipClass.adjustedDamageAgainst(target.shipClass, ship.damage);
                // Preserve signed 16-bit hit-point wrapping before testing survival.
                target.hitPoints = (short) (target.hitPoints - damage);
                if (ship.shipClass.craftType() == CraftType.LIGHT && target.shipClass.craftType() == CraftType.LIGHT) {
                    int killRoll = random.nextWord(100);
                    int killThreshold = ship.shipClass.instantKillThresholdPercent(target.shipClass);
                    if (killRoll <= killThreshold) {
                        target.hitPoints = 0;
                    }
                }
                if (target.hitPoints < 1) {
                    opposing.destroyAt(targetIndex);
                }
            }
        }
    }

    /** Captures the current surviving counts and victory/retreat flags as an immutable tactical outcome. */
    public SpaceCombatOutcome outcome(boolean retreated) {
        var survivors = new LinkedHashMap<SurvivorKey, Integer>();
        attackers.accumulateSurvivors(survivors);
        defenders.accumulateSurvivors(survivors);
        boolean playerWon = !retreated && attackers.hasLiveShips();
        return new SpaceCombatOutcome(battlePlanet, playerWon, retreated, survivors);
    }

    public int stepNo() {
        return stepNo;
    }

    public boolean isExploding() {
        return exploding;
    }

    public boolean isBattleOver() {
        return battleOver;
    }

    public int attackerStartCount() {
        return attackers.startCount();
    }

    public int defenderStartCount() {
        return defenders.startCount();
    }

    public int liveAttackerCount() {
        return attackers.liveCount();
    }

    public int liveDefenderCount() {
        return defenders.liveCount();
    }

    /**
     * Returns immutable ship snapshots ordered attackers first (live then destroyed) followed by defenders (live then
     * destroyed).
     */
    public List<SpaceCombatShip> ships() {
        var out = new ArrayList<SpaceCombatShip>(attackers.startCount() + defenders.startCount());
        attackers.appendSnapshots(out);
        defenders.appendSnapshots(out);
        return List.copyOf(out);
    }
}
