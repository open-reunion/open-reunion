package org.openreunion.forces;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
import org.openreunion.definitions.StandardCampaignKeys.Factions;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;
import org.openreunion.random.SemanticRandom;

/** Strategic force state with separate campaign and faction identity scopes. */
public record Forces(
        List<Entry<LocalForce>> localForces,
        List<Garrison> garrisons,
        List<Entry<ForeignForce>> foreignForces,
        List<Entry<PlayerFleet>> playerFleets,
        long localAllocator,
        Map<FactionId, Long> foreignAllocators,
        long playerFleetAllocator,
        boolean fleetAccess,
        List<Boolean> groupKindPermissions,
        PendingForeignLaunch pendingLaunch,
        List<TradeRoute> tradeRoutes) {
    /** Result of committing a newly created mobile fleet group and its updated {@link Forces} container. */
    public record CreatedFleet(Forces forces, Entry<PlayerFleet> created) {
        public CreatedFleet {
            Objects.requireNonNull(forces, "forces");
            Objects.requireNonNull(created, "created");
        }
    }

    public Forces {
        localForces = List.copyOf(localForces);
        garrisons = List.copyOf(garrisons);
        foreignForces = List.copyOf(foreignForces);
        playerFleets = List.copyOf(playerFleets);
        foreignAllocators = Map.copyOf(foreignAllocators);
        groupKindPermissions = List.copyOf(groupKindPermissions);
        tradeRoutes = List.copyOf(tradeRoutes);
        Objects.requireNonNull(pendingLaunch, "pendingLaunch");
        if (pendingLaunch instanceof PendingForeignLaunch.Scheduled scheduled
                && !foreignAllocators.containsKey(scheduled.faction())) {
            throw new IllegalArgumentException("Pending launch references unknown faction: "
                    + scheduled.faction().value());
        }
        if (groupKindPermissions.size() != 4
                || playerFleets.size() > PlayerFleet.MAX_PLAYER_FLEETS
                || localForces.stream()
                                .map(entry -> entry.value().body())
                                .distinct()
                                .count()
                        != localForces.size()
                || garrisons.stream().map(Garrison::body).distinct().count() != garrisons.size()) {
            throw new IllegalArgumentException("Invalid force permissions, fleet limit, or duplicate body");
        }
        OrderedEntityRegistry.restore(EntityKind.LOCAL_FORCE, "", localAllocator, localForces);
        OrderedEntityRegistry<PlayerFleet> playerFleetRegistry =
                OrderedEntityRegistry.restore(EntityKind.PLAYER_FLEET, "", playerFleetAllocator, playerFleets);
        for (var entry : foreignForces) {
            if (!foreignAllocators.containsKey(new FactionId(entry.id().ownerScope()))) {
                throw new IllegalArgumentException("Foreign force lacks an owner allocator");
            }
        }
        for (var scope : foreignAllocators.entrySet()) {
            String faction = scope.getKey().value();
            var entries = foreignForces.stream()
                    .filter(entry -> faction.equals(entry.id().ownerScope()))
                    .toList();
            OrderedEntityRegistry.restore(EntityKind.FOREIGN_FORCE, faction, scope.getValue(), entries);
        }
        if (!tradeRoutes.isEmpty()) {
            var routeFleetIds = HashSet.<EntityId>newHashSet(tradeRoutes.size());
            for (TradeRoute route : tradeRoutes) {
                if (!routeFleetIds.add(route.fleetId())) {
                    throw new IllegalArgumentException("Duplicate trade route for fleet: " + route.fleetId());
                }
                PlayerFleet ownerFleet = playerFleetRegistry
                        .find(route.fleetId())
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Trade route references unknown fleet: " + route.fleetId()));
                if (ownerFleet.kind() != FleetKind.TRADE) {
                    throw new IllegalArgumentException(
                            "Trade route requires FleetKind.TRADE fleet: " + route.fleetId());
                }
            }
        }
    }

    /** Creates a mutable builder initialised with empty forces and disabled fleet access. */
    public static Builder builder() {
        return new Builder();
    }

    /** Creates a mutable builder pre-populated with this {@link Forces} snapshot. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /** Validated builder for {@link Forces}. */
    public static final class Builder {
        private List<Entry<LocalForce>> localForces = List.of();
        private List<Garrison> garrisons = List.of();
        private List<Entry<ForeignForce>> foreignForces = List.of();
        private List<Entry<PlayerFleet>> playerFleets = List.of();
        private long localAllocator;
        private Map<FactionId, Long> foreignAllocators = Map.of();
        private long playerFleetAllocator;
        private boolean fleetAccess;
        private List<Boolean> groupKindPermissions = List.of(false, false, false, false);
        private PendingForeignLaunch pendingLaunch = new PendingForeignLaunch.None();
        private List<TradeRoute> tradeRoutes = List.of();

        private Builder() {}

        private Builder(Forces src) {
            this.localForces = src.localForces;
            this.garrisons = src.garrisons;
            this.foreignForces = src.foreignForces;
            this.playerFleets = src.playerFleets;
            this.localAllocator = src.localAllocator;
            this.foreignAllocators = src.foreignAllocators;
            this.playerFleetAllocator = src.playerFleetAllocator;
            this.fleetAccess = src.fleetAccess;
            this.groupKindPermissions = src.groupKindPermissions;
            this.pendingLaunch = src.pendingLaunch;
            this.tradeRoutes = src.tradeRoutes;
        }

        public Builder localForces(List<Entry<LocalForce>> value) {
            this.localForces = Objects.requireNonNull(value, "localForces");
            return this;
        }

        public Builder garrisons(List<Garrison> value) {
            this.garrisons = Objects.requireNonNull(value, "garrisons");
            return this;
        }

        public Builder foreignForces(List<Entry<ForeignForce>> value) {
            this.foreignForces = Objects.requireNonNull(value, "foreignForces");
            return this;
        }

        public Builder playerFleets(List<Entry<PlayerFleet>> value) {
            this.playerFleets = Objects.requireNonNull(value, "playerFleets");
            return this;
        }

        public Builder localAllocator(long value) {
            this.localAllocator = value;
            return this;
        }

        public Builder foreignAllocators(Map<FactionId, Long> value) {
            this.foreignAllocators = Objects.requireNonNull(value, "foreignAllocators");
            return this;
        }

        public Builder playerFleetAllocator(long value) {
            this.playerFleetAllocator = value;
            return this;
        }

        public Builder fleetAccess(boolean value) {
            this.fleetAccess = value;
            return this;
        }

        public Builder groupKindPermissions(List<Boolean> value) {
            this.groupKindPermissions = Objects.requireNonNull(value, "groupKindPermissions");
            return this;
        }

        public Builder pendingLaunch(PendingForeignLaunch value) {
            this.pendingLaunch = Objects.requireNonNull(value, "pendingLaunch");
            return this;
        }

        public Builder tradeRoutes(List<TradeRoute> value) {
            this.tradeRoutes = Objects.requireNonNull(value, "tradeRoutes");
            return this;
        }

        /** Validates invariants and constructs the immutable {@link Forces} snapshot. */
        public Forces build() {
            return new Forces(
                    localForces,
                    garrisons,
                    foreignForces,
                    playerFleets,
                    localAllocator,
                    foreignAllocators,
                    playerFleetAllocator,
                    fleetAccess,
                    groupKindPermissions,
                    pendingLaunch,
                    tradeRoutes);
        }
    }

    /** Returns the garrison stationed on {@code body}, when present. */
    public Optional<Garrison> garrisonAt(BodyRef body) {
        Objects.requireNonNull(body, "body");
        for (Garrison garrison : garrisons) {
            if (garrison.body().equals(body)) {
                return Optional.of(garrison);
            }
        }
        return Optional.empty();
    }

    /** Removes any garrison stationed on {@code body} while keeping all other forces intact. */
    public Forces withoutGarrison(BodyRef body) {
        Objects.requireNonNull(body, "body");
        if (garrisonAt(body).isEmpty()) {
            return this;
        }
        var remaining = garrisons.stream().filter(g -> !g.body().equals(body)).toList();
        return new Forces(
                localForces,
                remaining,
                foreignForces,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                tradeRoutes);
    }

    /** Replaces the garrison on {@code body} or appends a new garrison entry if absent. */
    public Forces replaceGarrison(BodyRef body, UnitCounts units) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(units, "units");
        var updated = new ArrayList<Garrison>(garrisons.size() + 1);
        for (Garrison existing : garrisons) {
            if (!existing.body().equals(body)) {
                updated.add(existing);
            }
        }
        updated.add(new Garrison(body, units));
        return new Forces(
                localForces,
                updated,
                foreignForces,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                tradeRoutes);
    }

    /** Returns the 1-based foreign force for {@code factionId}, when present. */
    public Optional<ForeignForce> foreignForce(FactionId factionId, int oneBasedForceIndex) {
        Objects.requireNonNull(factionId, "factionId");
        if (oneBasedForceIndex < 1) {
            throw new IllegalArgumentException("Foreign force index must be positive: " + oneBasedForceIndex);
        }
        int seen = 0;
        for (Entry<ForeignForce> entry : foreignForces) {
            if (factionId.value().equals(entry.id().ownerScope())) {
                seen++;
                if (seen == oneBasedForceIndex) {
                    return Optional.of(entry.value());
                }
            }
        }
        return Optional.empty();
    }

    /** Returns the 1-based foreign force entry (ID and state) for {@code factionId}, when present. */
    public Optional<Entry<ForeignForce>> foreignForceEntry(FactionId factionId, int oneBasedForceIndex) {
        Objects.requireNonNull(factionId, "factionId");
        if (oneBasedForceIndex < 1) {
            throw new IllegalArgumentException("Foreign force index must be positive: " + oneBasedForceIndex);
        }
        int seen = 0;
        for (Entry<ForeignForce> entry : foreignForces) {
            if (factionId.value().equals(entry.id().ownerScope())) {
                seen++;
                if (seen == oneBasedForceIndex) {
                    return Optional.of(entry);
                }
            }
        }
        return Optional.empty();
    }

    /** Removes every foreign force belonging to {@code factionId} while retaining monotonic allocators. */
    public Forces clearForeignForces(FactionId factionId) {
        Objects.requireNonNull(factionId, "factionId");
        var remaining = foreignForces.stream()
                .filter(entry -> !factionId.value().equals(entry.id().ownerScope()))
                .toList();
        if (remaining.size() == foreignForces.size()) {
            return this;
        }
        return new Forces(
                localForces,
                garrisons,
                remaining,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                tradeRoutes);
    }

    /** Unconditionally overwrites the single replaceable delayed foreign-force launch tuple. */
    public Forces scheduleForeignLaunch(
            FactionId factionId, int forceNumber, int delayHours, ForeignForceMission mission) {
        Objects.requireNonNull(factionId, "factionId");
        Objects.requireNonNull(mission, "mission");
        return new Forces(
                localForces,
                garrisons,
                foreignForces,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                new PendingForeignLaunch.Scheduled(factionId, forceNumber, delayHours, mission),
                tradeRoutes);
    }

    /** Clears any pending delayed foreign-force launch tuple. */
    public Forces clearPendingForeignLaunch() {
        if (pendingLaunch instanceof PendingForeignLaunch.None) {
            return this;
        }
        return new Forces(
                localForces,
                garrisons,
                foreignForces,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                new PendingForeignLaunch.None(),
                tradeRoutes);
    }

    /**
     * Ticks the pending delayed foreign-force launch tuple once, dispatching towards New Earth when hostile and
     * applying follow-on chained launches.
     */
    public Forces tickPendingForeignLaunch(Politics politics, SemanticRandom random) {
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(random, "random");
        if (!(pendingLaunch instanceof PendingForeignLaunch.Scheduled scheduled)) {
            return this;
        }
        int nextTimer = scheduled.timer() - 1;
        if (nextTimer > 0) {
            return new Forces(
                    localForces,
                    garrisons,
                    foreignForces,
                    playerFleets,
                    localAllocator,
                    foreignAllocators,
                    playerFleetAllocator,
                    fleetAccess,
                    groupKindPermissions,
                    new PendingForeignLaunch.Scheduled(
                            scheduled.faction(), scheduled.forceNumber(), nextTimer, scheduled.mission()),
                    tradeRoutes);
        }
        Forces next = clearPendingForeignLaunch();
        Politics.Faction faction = politics.faction(scheduled.faction()).orElse(null);
        if (faction != null
                && faction.relation().isHostile()
                && next.foreignForce(scheduled.faction(), scheduled.forceNumber())
                        .isPresent()) {
            next = next.dispatchForeignForce(
                    scheduled.faction(),
                    scheduled.forceNumber(),
                    Bodies.NEW_EARTH,
                    scheduled.mission(),
                    true,
                    faction.speed(),
                    random);
        }
        if (Factions.MORGRUL.equals(scheduled.faction()) && scheduled.forceNumber() == 6) {
            next = next.scheduleForeignLaunch(
                    Factions.MORGRUL, 7, 4500 + random.nextWord(100), ForeignForceMission.ASSAULT);
        } else if (Factions.LISONIAN.equals(scheduled.faction()) && scheduled.forceNumber() == 6) {
            next = next.scheduleForeignLaunch(
                    Factions.LISONIAN, 7, 3000 + random.nextWord(500), ForeignForceMission.ASSAULT);
        } else if (Factions.LISONIAN.equals(scheduled.faction()) && scheduled.forceNumber() == 5) {
            next = next.scheduleForeignLaunch(
                    Factions.LISONIAN, 6, 1500 + random.nextWord(500), ForeignForceMission.ASSAULT);
        } else if (Factions.UNDORLING.equals(scheduled.faction()) && scheduled.forceNumber() == 1) {
            next = next.scheduleForeignLaunch(
                    Factions.LISONIAN, 5, 1000 + random.nextWord(500), ForeignForceMission.ASSAULT);
        } else if (Factions.EARTHLING.equals(scheduled.faction()) && scheduled.forceNumber() == 4) {
            next = next.scheduleForeignLaunch(
                    Factions.EARTHLING, 5, 2000 + random.nextWord(500), ForeignForceMission.ASSAULT);
        } else if (Factions.EARTHLING.equals(scheduled.faction()) && scheduled.forceNumber() == 3) {
            next = next.scheduleForeignLaunch(
                    Factions.EARTHLING, 4, 2000 + random.nextWord(500), ForeignForceMission.ASSAULT);
        }
        return next;
    }

    /**
     * Dispatches {@code factionId}'s 1-based force towards {@code target}, sampling travel only when destination
     * changes, setting attack timer {@code 5 + word(max(1, 100 - speed))} and {@code nextMission}, and optionally
     * setting {@code mission}.
     */
    public Forces dispatchForeignForce(
            FactionId factionId,
            int oneBasedForceIndex,
            BodyRef target,
            ForeignForceMission nextMission,
            boolean setCurrentMission,
            int factionSpeed,
            SemanticRandom random) {
        Objects.requireNonNull(factionId, "factionId");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(nextMission, "nextMission");
        Objects.requireNonNull(random, "random");
        Entry<ForeignForce> entry = foreignForceEntry(factionId, oneBasedForceIndex)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown foreign force " + oneBasedForceIndex + " for faction " + factionId.value()));
        ForeignForce existing = entry.value();
        Forces base = this;
        if (!existing.location().equals(Optional.of(target))) {
            int travelHours = computeForeignTravelHours(existing.location().orElse(null), target, random);
            base = base.retargetForeignForce(factionId, oneBasedForceIndex, target, travelHours);
        }
        int speedRoom = Math.max(1, 100 - factionSpeed);
        int timer = 5 + random.nextWord(speedRoom);
        return base.updateForeignForce(
                entry.id(),
                ff -> new ForeignForce(
                        ff.location(),
                        setCurrentMission ? nextMission : ff.mission(),
                        ff.activity(),
                        nextMission,
                        ff.travel(),
                        timer,
                        ff.units()));
    }

    /** Lands {@code factionId}'s 1-based force at its current body, merging units into garrison if owned by faction. */
    public Forces landForeignForce(FactionId factionId, int oneBasedForceIndex, Politics politics) {
        Objects.requireNonNull(factionId, "factionId");
        Objects.requireNonNull(politics, "politics");
        Entry<ForeignForce> entry = foreignForceEntry(factionId, oneBasedForceIndex)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown foreign force " + oneBasedForceIndex + " for faction " + factionId.value()));
        ForeignForce existing = entry.value();
        Forces next = this;
        BodyRef loc = existing.location().orElse(null);
        if (loc != null
                && politics.ownerOf(loc).orElse(null) instanceof Politics.Foreign(FactionId heldBy)
                && heldBy.equals(factionId)) {
            Garrison currentGarrison = next.garrisonAt(loc).orElse(new Garrison(loc, UnitCounts.zero()));
            var merged = new EnumMap<UnitClass, Integer>(UnitClass.class);
            for (UnitClass unitClass : UnitClass.values()) {
                int sum = currentGarrison.units().counts().getOrDefault(unitClass, 0)
                        + (existing.units().counts().getOrDefault(unitClass, 0) & 0xFFFF);
                merged.put(unitClass, Math.min(65535, sum));
            }
            next = next.replaceGarrison(loc, new UnitCounts(merged));
        }
        return next.updateForeignForce(
                entry.id(),
                ff -> new ForeignForce(
                        ff.location(),
                        ff.mission(),
                        ForeignForceActivity.DORMANT,
                        ff.nextMission(),
                        ff.travel(),
                        ff.timer(),
                        ff.units()));
    }

    /**
     * Applies strategic post-END space-battle reactions: winning scatters or lands active hostile forces
     * ({@code relation == 2, mission > 1}), while losing or retreating disbands stationary home player fleets into
     * local forces or sends non-home stationary fleets back to New Earth and scatters/lands allied forces
     * ({@code relation == 6}).
     */
    public Forces applySpaceBattleEndReactions(
            BodyRef.Planet battlePlanet, boolean playerWon, Politics politics, SemanticRandom random) {
        return applySpaceBattleEndReactions(battlePlanet, playerWon, politics, random, true);
    }

    public Forces applySpaceBattleEndReactions(
            BodyRef.Planet battlePlanet,
            boolean playerWon,
            Politics politics,
            SemanticRandom random,
            boolean tradeRoutesEnabled) {
        Objects.requireNonNull(battlePlanet, "battlePlanet");
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(random, "random");

        Forces next = this;
        if (!playerWon) {
            boolean atHomePlanet = battlePlanet.equals(Bodies.NEW_EARTH);
            for (Entry<PlayerFleet> entry : List.copyOf(playerFleets)) {
                PlayerFleet fleet = entry.value();
                if (fleet.status().isTravelling()) {
                    continue;
                }
                BodyRef fleetBody = fleet.targetBody().orElse(null);
                if (fleetBody == null || !parentPlanetOf(fleetBody).equals(battlePlanet)) {
                    continue;
                }
                if (atHomePlanet) {
                    next = next.disbandPlayerFleet(entry.id());
                } else {
                    next = next.sendPlayerFleetHome(entry.id(), random, tradeRoutesEnabled);
                }
            }
            return applyForeignEndReactions(next, FactionRelation.ALLIED, battlePlanet, politics, random);
        }
        return applyForeignEndReactions(next, FactionRelation.HOSTILE, battlePlanet, politics, random);
    }

    private Forces sendPlayerFleetHome(EntityId id, SemanticRandom random, boolean clearTradeRoute) {
        PlayerFleet fleet = playerFleet(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown player fleet id: " + id))
                .value();
        if (fleet.targetBody().equals(Optional.of(Bodies.NEW_EARTH))) {
            return clearTradeRoute ? withoutTradeRoute(id) : this;
        }
        UnaryOperator<PlayerFleet> updater;
        if (fleet.targetSystem().equals(Bodies.NEW_EARTH.system())) {
            boolean sameParent = fleet.targetBody()
                    .map(cur -> parentPlanetOf(cur).equals(Bodies.NEW_EARTH))
                    .orElse(false);
            int leg2Work = sameParent ? (80 + random.nextWord(20)) : (150 + random.nextWord(50));
            updater = f -> new PlayerFleet(
                    f.name(),
                    f.kind(),
                    FleetStatus.IN_TRANSIT,
                    Bodies.NEW_EARTH,
                    0,
                    0,
                    leg2Work,
                    f.composition(),
                    f.cargo());
        } else {
            int leg1Work = 200 + random.nextWord(50);
            int leg2Work = 200 + random.nextWord(50);
            updater = f -> new PlayerFleet(
                    f.name(),
                    f.kind(),
                    FleetStatus.APPROACHING_JUMP,
                    Bodies.NEW_EARTH,
                    leg1Work,
                    1,
                    leg2Work,
                    f.composition(),
                    f.cargo());
        }
        return clearTradeRoute ? updatePlayerFleetWithoutTradeRoute(id, updater) : updatePlayerFleet(id, updater);
    }

    private static Forces applyForeignEndReactions(
            Forces forces,
            FactionRelation targetRelation,
            BodyRef.Planet battlePlanet,
            Politics politics,
            SemanticRandom random) {
        Forces next = forces;
        for (Politics.Faction faction : politics.factions()) {
            if (faction.relation() != targetRelation) {
                continue;
            }
            BodyRef home = faction.currentHome().orElse(null);
            if (home == null) {
                continue;
            }
            String scope = faction.id().value();
            int forceNumber = 0;
            for (Entry<ForeignForce> entry : List.copyOf(next.foreignForces())) {
                if (!scope.equals(entry.id().ownerScope())) {
                    continue;
                }
                forceNumber++;
                ForeignForce ff = entry.value();
                BodyRef loc = ff.location().orElse(null);
                if (ff.activity() != ForeignForceActivity.STATIONED
                        || !ff.mission().isDeployedMission()
                        || loc == null
                        || !parentPlanetOf(loc).equals(battlePlanet)) {
                    continue;
                }
                if (parentPlanetOf(home).equals(battlePlanet)) {
                    next = next.landForeignForce(faction.id(), forceNumber, politics);
                } else if (!loc.equals(home)) {
                    int travelHours = computeForeignTravelHours(loc, home, random);
                    next = next.retargetForeignForce(faction.id(), forceNumber, home, travelHours);
                }
            }
        }
        return next;
    }

    private static BodyRef.Planet parentPlanetOf(BodyRef body) {
        return body.parentRef().orElseGet(() -> (BodyRef.Planet) body);
    }

    /** Applies an in-place transformation to an existing foreign force preserving identity and order. */
    public Forces updateForeignForce(EntityId id, UnaryOperator<ForeignForce> updater) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(updater, "updater");
        boolean found = false;
        var updated = new ArrayList<Entry<ForeignForce>>(foreignForces.size());
        for (Entry<ForeignForce> entry : foreignForces) {
            if (entry.id().equals(id)) {
                ForeignForce next = Objects.requireNonNull(updater.apply(entry.value()), "updatedForeignForce");
                updated.add(new Entry<>(entry.id(), next));
                found = true;
            } else {
                updated.add(entry);
            }
        }
        if (!found) {
            throw new IllegalArgumentException("Unknown foreign force id: " + id);
        }
        return new Forces(
                localForces,
                garrisons,
                updated,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                tradeRoutes);
    }

    private static int computeForeignTravelHours(BodyRef origin, BodyRef target, SemanticRandom random) {
        if (origin != null && origin.system().equals(target.system())) {
            BodyRef.Planet originParent = origin.parentRef().orElseGet(() -> (BodyRef.Planet) origin);
            BodyRef.Planet targetParent = target.parentRef().orElseGet(() -> (BodyRef.Planet) target);
            if (originParent.equals(targetParent)) {
                return 6 + random.nextWord(5);
            }
            return 20 + random.nextWord(10);
        }
        return 50 + random.nextWord(20);
    }

    /**
     * Retargets the 1-based foreign force of {@code factionId} to {@code target} with active transit ({@code activity =
     * 2}), preserving identity, mission, and unit counts. Returns unchanged if already targeting {@code target}.
     */
    public Forces retargetForeignForce(FactionId factionId, int oneBasedForceIndex, BodyRef target, int travelHours) {
        Objects.requireNonNull(factionId, "factionId");
        Objects.requireNonNull(target, "target");
        if (oneBasedForceIndex < 1) {
            throw new IllegalArgumentException("Foreign force index must be positive: " + oneBasedForceIndex);
        }
        int seen = 0;
        boolean found = false;
        var updated = new ArrayList<Entry<ForeignForce>>(foreignForces.size());
        for (Entry<ForeignForce> entry : foreignForces) {
            if (factionId.value().equals(entry.id().ownerScope())) {
                seen++;
                if (seen == oneBasedForceIndex) {
                    found = true;
                    ForeignForce existing = entry.value();
                    if (existing.location().equals(Optional.of(target))) {
                        return this;
                    }
                    updated.add(new Entry<>(
                            entry.id(),
                            new ForeignForce(
                                    Optional.of(target),
                                    existing.mission(),
                                    ForeignForceActivity.IN_TRANSIT,
                                    ForeignForceMission.NONE,
                                    travelHours,
                                    0,
                                    existing.units())));
                    continue;
                }
            }
            updated.add(entry);
        }
        if (!found) {
            throw new IllegalArgumentException(
                    "Unknown foreign force " + oneBasedForceIndex + " for faction " + factionId.value());
        }
        return new Forces(
                localForces,
                garrisons,
                updated,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                tradeRoutes);
    }

    /** Returns the active local force stationed on {@code body}, when present. */
    public Optional<LocalForce> localForceAt(BodyRef body) {
        Objects.requireNonNull(body, "body");
        return localForces.stream()
                .map(Entry::value)
                .filter(force -> force.body().equals(body))
                .findFirst();
    }

    /** Returns the mobile player fleet entry with runtime {@code id}, when present. */
    public Optional<Entry<PlayerFleet>> playerFleet(EntityId id) {
        Objects.requireNonNull(id, "id");
        return playerFleets.stream().filter(entry -> entry.id().equals(id)).findFirst();
    }

    /** Returns whether {@code kind} is currently unlocked via {@link #groupKindPermissions()}. */
    public boolean isKindUnlocked(FleetKind kind) {
        Objects.requireNonNull(kind, "kind");
        return Boolean.TRUE.equals(groupKindPermissions.get(kind.permissionIndex()));
    }

    /** Returns the first unlocked fleet kind scanning from {@link FleetKind#ARMY} in canonical order. */
    public Optional<FleetKind> firstUnlockedKind() {
        for (FleetKind kind : FleetKind.values()) {
            if (isKindUnlocked(kind)) {
                return Optional.of(kind);
            }
        }
        return Optional.empty();
    }

    /** Returns the next unlocked fleet kind cycling forward from {@code current}, or {@code current} if sole kind. */
    public FleetKind nextUnlockedKind(FleetKind current) {
        Objects.requireNonNull(current, "current");
        FleetKind[] all = FleetKind.values();
        int start = current.permissionIndex();
        for (int offset = 1; offset <= all.length; offset++) {
            FleetKind candidate = all[(start + offset) % all.length];
            if (isKindUnlocked(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("No fleet kind permission unlocked");
    }

    /**
     * Ensures a {@link LocalForce} exists on {@code body}, creating one with zero units, zero weapons, and retained
     * capacity {@code 0} without running building power balance when absent.
     */
    public Forces ensureLocalForceForBody(BodyRef body) {
        return ensureLocalForceForBody(body, LocalForce.defaultNameForBody(body));
    }

    /**
     * Ensures {@code body} has an ordinary {@link LocalForce} entry, creating a zero-unit empty force named
     * {@code defaultName} if none exists yet.
     */
    public Forces ensureLocalForceForBody(BodyRef body, String defaultName) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(defaultName, "defaultName");
        if (localForceAt(body).isPresent()) {
            return this;
        }
        OrderedEntityRegistry<LocalForce> registry =
                OrderedEntityRegistry.restore(EntityKind.LOCAL_FORCE, "", localAllocator, localForces);
        registry.create(_ ->
                new LocalForce(body, defaultName, UnitCounts.zero(), UnitWeapons.zero(), 0, LocalForce.ZERO_ITEMS));
        return new Forces(
                registry.orderedEntries(),
                garrisons,
                foreignForces,
                playerFleets,
                registry.lastIssuedSequence(),
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                tradeRoutes);
    }

    /**
     * Updates the retained capacity of an existing {@link LocalForce} on {@code body} at qualified balance while
     * leaving all other forces and allocator sequences unchanged.
     */
    public Forces updateLocalForceCapacity(BodyRef body, int capacityThousands) {
        Objects.requireNonNull(body, "body");
        LocalForce existing = localForceAt(body).orElse(null);
        if (existing == null || existing.capacityThousands() == capacityThousands) {
            return this;
        }
        var updated = new ArrayList<Entry<LocalForce>>(localForces.size());
        for (Entry<LocalForce> entry : localForces) {
            LocalForce value = entry.value();
            if (value.body().equals(body)) {
                updated.add(new Entry<>(
                        entry.id(),
                        new LocalForce(
                                body, value.name(), value.units(), value.weapons(), capacityThousands, value.items())));
            } else {
                updated.add(entry);
            }
        }
        return new Forces(
                updated,
                garrisons,
                foreignForces,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                tradeRoutes);
    }

    /** Updates an existing {@link LocalForce} on {@code body} while keeping its runtime ID and allocator intact. */
    public Forces updateLocalForce(BodyRef body, UnaryOperator<LocalForce> updater) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(updater, "updater");
        boolean found = false;
        var updated = new ArrayList<Entry<LocalForce>>(localForces.size());
        for (Entry<LocalForce> entry : localForces) {
            if (entry.value().body().equals(body)) {
                LocalForce next = Objects.requireNonNull(updater.apply(entry.value()), "updatedLocalForce");
                if (!next.body().equals(body)) {
                    throw new IllegalArgumentException("Local force update cannot change body");
                }
                updated.add(new Entry<>(entry.id(), next));
                found = true;
            } else {
                updated.add(entry);
            }
        }
        if (!found) {
            throw new IllegalArgumentException("No local force at body " + body.taggedKey());
        }
        return new Forces(
                updated,
                garrisons,
                foreignForces,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                tradeRoutes);
    }

    /** Removes any {@link LocalForce} stationed on {@code body} while keeping allocator sequence and other forces. */
    public Forces removeLocalForce(BodyRef body) {
        Objects.requireNonNull(body, "body");
        if (localForceAt(body).isEmpty()) {
            return this;
        }
        var remaining = localForces.stream()
                .filter(entry -> !entry.value().body().equals(body))
                .toList();
        return new Forces(
                remaining,
                garrisons,
                foreignForces,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                tradeRoutes);
    }

    /**
     * Enables {@code fleetAccess} and grants permission bits for each group kind index in {@code 0..3} without revoking
     * existing permissions.
     */
    public Forces unlockGroupAccess(boolean enableFleetAccess, List<Integer> unlockedGroupKindIndices) {
        Objects.requireNonNull(unlockedGroupKindIndices, "unlockedGroupKindIndices");
        boolean nextFleetAccess = fleetAccess || enableFleetAccess;
        var nextPermissions = new ArrayList<Boolean>(groupKindPermissions);
        for (Integer idxObj : unlockedGroupKindIndices) {
            int idx = Objects.requireNonNull(idxObj, "groupKindIndex");
            if (idx < 0 || idx >= nextPermissions.size()) {
                throw new IllegalArgumentException("Group kind index out of range 0..3: " + idx);
            }
            nextPermissions.set(idx, Boolean.TRUE);
        }
        return new Forces(
                localForces,
                garrisons,
                foreignForces,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                nextFleetAccess,
                nextPermissions,
                pendingLaunch,
                tradeRoutes);
    }

    /**
     * Commits a newly created empty docked player fleet at {@code homeBody}, allocating its never-reused runtime ID
     * only upon confirmation.
     */
    public CreatedFleet createPlayerFleet(String name, FleetKind kind, BodyRef homeBody) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(homeBody, "homeBody");
        if (!fleetAccess) {
            throw new IllegalStateException("Fleet creation is not yet unlocked");
        }
        if (!isKindUnlocked(kind)) {
            throw new IllegalArgumentException("Fleet kind is not unlocked: " + kind);
        }
        if (playerFleets.size() >= PlayerFleet.MAX_PLAYER_FLEETS) {
            throw new IllegalStateException("Maximum player fleet limit reached: " + PlayerFleet.MAX_PLAYER_FLEETS);
        }
        OrderedEntityRegistry<PlayerFleet> registry =
                OrderedEntityRegistry.restore(EntityKind.PLAYER_FLEET, "", playerFleetAllocator, playerFleets);
        Entry<PlayerFleet> created = registry.create(_ -> PlayerFleet.newEmptyDocked(name, kind, homeBody));
        var updatedForces = new Forces(
                localForces,
                garrisons,
                foreignForces,
                registry.orderedEntries(),
                localAllocator,
                foreignAllocators,
                registry.lastIssuedSequence(),
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                tradeRoutes);
        return new CreatedFleet(updatedForces, created);
    }

    /** Applies an in-place transformation to an existing mobile fleet while preserving list order and identity. */
    public Forces updatePlayerFleet(EntityId id, UnaryOperator<PlayerFleet> updater) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(updater, "updater");
        return new Forces(
                localForces,
                garrisons,
                foreignForces,
                replacePlayerFleetEntry(id, updater),
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                tradeRoutes);
    }

    /**
     * Atomically updates an existing mobile fleet and assigns or replaces its {@link TradeRoute} in one aggregate
     * reconstruction.
     *
     * <p>Replaces an existing route in place or appends a new route at the end of {@link #tradeRoutes()}, preserving
     * list order for surviving entries.
     *
     * @throws IllegalArgumentException if {@code id} is unknown, does not match {@code route.fleetId()}, or the updated
     *     fleet is not {@link FleetKind#TRADE}
     */
    public Forces updatePlayerFleetAndTradeRoute(
            EntityId id, UnaryOperator<PlayerFleet> fleetUpdater, TradeRoute route) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(fleetUpdater, "fleetUpdater");
        Objects.requireNonNull(route, "route");
        if (!id.equals(route.fleetId())) {
            throw new IllegalArgumentException(
                    "Trade route fleetId " + route.fleetId() + " does not match target fleet " + id);
        }
        return new Forces(
                localForces,
                garrisons,
                foreignForces,
                replacePlayerFleetEntry(id, fleetUpdater),
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                replaceOrAppendTradeRoute(route));
    }

    /**
     * Atomically updates an existing mobile fleet and clears any assigned {@link TradeRoute} in one aggregate
     * reconstruction while preserving surviving list orders.
     *
     * @throws IllegalArgumentException if {@code id} is unknown
     */
    public Forces updatePlayerFleetWithoutTradeRoute(EntityId id, UnaryOperator<PlayerFleet> fleetUpdater) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(fleetUpdater, "fleetUpdater");
        return new Forces(
                localForces,
                garrisons,
                foreignForces,
                replacePlayerFleetEntry(id, fleetUpdater),
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                removeTradeRouteEntry(id));
    }

    /**
     * Replaces the player fleet and trade route lists in a single aggregate construction while enforcing all fleet
     * registry, ownership, and uniqueness invariants.
     *
     * @throws IllegalArgumentException if {@code updatedPlayerFleets} or {@code updatedTradeRoutes} violates any
     *     {@link Forces} invariant
     */
    public Forces withPlayerFleetsAndTradeRoutes(
            List<Entry<PlayerFleet>> updatedPlayerFleets, List<TradeRoute> updatedTradeRoutes) {
        Objects.requireNonNull(updatedPlayerFleets, "updatedPlayerFleets");
        Objects.requireNonNull(updatedTradeRoutes, "updatedTradeRoutes");
        return new Forces(
                localForces,
                garrisons,
                foreignForces,
                updatedPlayerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                updatedTradeRoutes);
    }

    /** Returns the active {@link TradeRoute} assigned to {@code fleetId}, when present. */
    public Optional<TradeRoute> tradeRouteOf(EntityId fleetId) {
        Objects.requireNonNull(fleetId, "fleetId");
        for (TradeRoute route : tradeRoutes) {
            if (route.fleetId().equals(fleetId)) {
                return Optional.of(route);
            }
        }
        return Optional.empty();
    }

    /** Assigns or replaces the {@link TradeRoute} for {@code route.fleetId()}, preserving list order. */
    public Forces withTradeRoute(TradeRoute route) {
        Objects.requireNonNull(route, "route");
        return new Forces(
                localForces,
                garrisons,
                foreignForces,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                replaceOrAppendTradeRoute(route));
    }

    /** Removes any {@link TradeRoute} assigned to {@code fleetId}. */
    public Forces withoutTradeRoute(EntityId fleetId) {
        Objects.requireNonNull(fleetId, "fleetId");
        List<TradeRoute> remaining = removeTradeRouteEntry(fleetId);
        if (remaining == tradeRoutes) {
            return this;
        }
        return new Forces(
                localForces,
                garrisons,
                foreignForces,
                playerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                remaining);
    }

    private List<Entry<PlayerFleet>> replacePlayerFleetEntry(EntityId id, UnaryOperator<PlayerFleet> updater) {
        boolean found = false;
        var updated = new ArrayList<Entry<PlayerFleet>>(playerFleets.size());
        for (Entry<PlayerFleet> entry : playerFleets) {
            if (entry.id().equals(id)) {
                PlayerFleet next = Objects.requireNonNull(updater.apply(entry.value()), "updatedPlayerFleet");
                updated.add(new Entry<>(entry.id(), next));
                found = true;
            } else {
                updated.add(entry);
            }
        }
        if (!found) {
            throw new IllegalArgumentException("Unknown player fleet id: " + id);
        }
        return updated;
    }

    private List<TradeRoute> replaceOrAppendTradeRoute(TradeRoute route) {
        var updated = new ArrayList<TradeRoute>(tradeRoutes.size() + 1);
        boolean replaced = false;
        for (TradeRoute existing : tradeRoutes) {
            if (existing.fleetId().equals(route.fleetId())) {
                updated.add(route);
                replaced = true;
            } else {
                updated.add(existing);
            }
        }
        if (!replaced) {
            updated.add(route);
        }
        return updated;
    }

    private List<TradeRoute> removeTradeRouteEntry(EntityId fleetId) {
        if (tradeRoutes.isEmpty()) {
            return tradeRoutes;
        }
        var remaining = new ArrayList<TradeRoute>(tradeRoutes.size());
        boolean removed = false;
        for (TradeRoute route : tradeRoutes) {
            if (route.fleetId().equals(fleetId)) {
                removed = true;
            } else {
                remaining.add(route);
            }
        }
        return removed ? remaining : tradeRoutes;
    }

    /**
     * Evaluates whether a mobile player fleet qualifies for manual disbanding: docked at a player-owned founded colony
     * with empty unit hulls, empty attachments/weapons, empty ores, and empty carried items.
     */
    public boolean canManuallyDisband(EntityId id, Politics politics, Map<BodyRef, ColonyState> colonies) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(colonies, "colonies");
        Entry<PlayerFleet> entry = playerFleet(id).orElse(null);
        if (entry == null) {
            return false;
        }
        PlayerFleet fleet = entry.value();
        BodyRef fleetBody = fleet.targetBody().orElse(null);
        if (fleet.status() != FleetStatus.DOCKED || fleetBody == null) {
            return false;
        }
        if (!politics.isOwnedByPlayer(fleetBody)) {
            return false;
        }
        ColonyState colony = colonies.get(fleetBody);
        if (colony == null || !colony.founded()) {
            return false;
        }
        return FleetEquipmentTables.hasEmptyUnitHulls(fleet)
                && FleetEquipmentTables.hasEmptyAttachments(fleet)
                && fleet.cargo().isEmpty();
    }

    /**
     * Disbands a mobile player fleet: merges eligible military equipment ({@link FleetKind#ARMY} space/ground units and
     * weapons, or {@link FleetKind#PIRATE} space units and weapons) once into an existing {@link LocalForce} on the
     * fleet's current body (never creating a force and never crediting global home stock), compacts only the player
     * fleet list preserving surviving identities and order, and leaves all other allocators and lists intact.
     */
    public Forces disbandPlayerFleet(EntityId id) {
        Objects.requireNonNull(id, "id");
        Entry<PlayerFleet> targetEntry =
                playerFleet(id).orElseThrow(() -> new IllegalArgumentException("Unknown player fleet id: " + id));
        PlayerFleet fleet = targetEntry.value();
        Forces nextForces = this;
        BodyRef fleetBody = fleet.targetBody().orElse(null);
        if ((fleet.kind() == FleetKind.ARMY || fleet.kind() == FleetKind.PIRATE)
                && fleetBody != null
                && localForceAt(fleetBody).isPresent()) {
            nextForces =
                    nextForces.updateLocalForce(fleetBody, existing -> mergeEligibleMilitaryEquipment(existing, fleet));
        }
        var remaining = nextForces.playerFleets().stream()
                .filter(entry -> !entry.id().equals(id))
                .toList();
        var remainingRoutes = nextForces.tradeRoutes().stream()
                .filter(route -> !route.fleetId().equals(id))
                .toList();
        return new Forces(
                nextForces.localForces(),
                nextForces.garrisons(),
                nextForces.foreignForces(),
                remaining,
                nextForces.localAllocator(),
                nextForces.foreignAllocators(),
                nextForces.playerFleetAllocator(),
                nextForces.fleetAccess(),
                nextForces.groupKindPermissions(),
                nextForces.pendingLaunch(),
                remainingRoutes);
    }

    /**
     * Purges forces during annihilation of {@code systemId}: clears foreign forces referencing {@code systemId} in
     * place without altering slot indices, removes local forces and garrisons in {@code systemId}, drops stationary
     * player groups and their owned trade routes, and retargets in-flight player groups targeting {@code systemId} back
     * to {@code homeBody} with two cross-system travel draws while keeping equipment and cargo intact.
     */
    public Forces annihilateSystem(SystemId systemId, BodyRef homeBody, SemanticRandom random) {
        Objects.requireNonNull(systemId, "systemId");
        Objects.requireNonNull(homeBody, "homeBody");
        Objects.requireNonNull(random, "random");

        var nextLocalForces = localForces.stream()
                .filter(entry -> !entry.value().body().system().equals(systemId))
                .toList();
        var nextGarrisons = garrisons.stream()
                .filter(g -> !g.body().system().equals(systemId))
                .toList();
        var nextForeignForces = new ArrayList<Entry<ForeignForce>>(foreignForces.size());
        for (Entry<ForeignForce> entry : foreignForces) {
            ForeignForce ff = entry.value();
            if (ff.location().isPresent() && ff.location().get().system().equals(systemId)) {
                nextForeignForces.add(new Entry<>(
                        entry.id(),
                        new ForeignForce(
                                Optional.empty(),
                                ForeignForceMission.NONE,
                                ForeignForceActivity.DORMANT,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())));
            } else {
                nextForeignForces.add(entry);
            }
        }

        var droppedFleetIds = new HashSet<EntityId>();
        var nextPlayerFleets = new ArrayList<Entry<PlayerFleet>>(playerFleets.size());
        for (Entry<PlayerFleet> entry : playerFleets) {
            PlayerFleet fleet = entry.value();
            if (!fleet.targetSystem().equals(systemId)) {
                nextPlayerFleets.add(entry);
            } else if (fleet.status().isTravelling()) {
                int leg1 = 200 + random.nextWord(50);
                int leg2 = 200 + random.nextWord(50);
                PlayerFleet retargeted = new PlayerFleet(
                        fleet.name(),
                        fleet.kind(),
                        FleetStatus.APPROACHING_JUMP,
                        homeBody,
                        leg1,
                        1,
                        leg2,
                        fleet.composition(),
                        fleet.cargo());
                nextPlayerFleets.add(new Entry<>(entry.id(), retargeted));
            } else {
                droppedFleetIds.add(entry.id());
            }
        }

        var nextTradeRoutes = droppedFleetIds.isEmpty()
                ? tradeRoutes
                : tradeRoutes.stream()
                        .filter(route -> !droppedFleetIds.contains(route.fleetId()))
                        .toList();
        return new Forces(
                nextLocalForces,
                nextGarrisons,
                nextForeignForces,
                nextPlayerFleets,
                localAllocator,
                foreignAllocators,
                playerFleetAllocator,
                fleetAccess,
                groupKindPermissions,
                pendingLaunch,
                nextTradeRoutes);
    }

    private static LocalForce mergeEligibleMilitaryEquipment(LocalForce existing, PlayerFleet fleet) {
        var mergedCounts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        var mergedWeapons = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
        for (UnitClass unitClass : UnitClass.values()) {
            mergedCounts.put(unitClass, existing.units().counts().get(unitClass));
            mergedWeapons.put(unitClass, existing.weapons().countsFor(unitClass));
        }
        FleetComposition comp = fleet.composition();
        mergeRow(FleetEquipmentTables.spaceClasses(), comp, 0, mergedCounts, mergedWeapons);
        if (fleet.kind() == FleetKind.ARMY) {
            mergeRow(FleetEquipmentTables.groundClasses(), comp, 1, mergedCounts, mergedWeapons);
        }
        return new LocalForce(
                existing.body(),
                existing.name(),
                new UnitCounts(mergedCounts),
                new UnitWeapons(mergedWeapons),
                existing.capacityThousands(),
                existing.items());
    }

    private static void mergeRow(
            List<UnitClass> classes,
            FleetComposition comp,
            int row,
            EnumMap<UnitClass, Integer> mergedCounts,
            EnumMap<UnitClass, List<Integer>> mergedWeapons) {
        for (int s = 0; s < classes.size(); s++) {
            UnitClass unitClass = classes.get(s);
            FleetUnitSlot src = comp.slot(row, s);
            mergedCounts.put(unitClass, mergedCounts.get(unitClass) + src.count());
            List<Integer> existingW = mergedWeapons.get(unitClass);
            mergedWeapons.put(
                    unitClass,
                    List.of(
                            existingW.get(0) + src.attachment0(),
                            existingW.get(1) + src.attachment1(),
                            existingW.get(2) + src.attachment2(),
                            existingW.get(3) + src.attachment3()));
        }
    }

    /** A starting row is identified by its place in the faction's authored visit order. */
    public record ForeignStart(FactionId faction, ForeignForce force) {
        public ForeignStart {
            Objects.requireNonNull(faction, "faction");
            Objects.requireNonNull(force, "force");
        }
    }

    /** Authored force values, before any runtime identities have been issued. */
    public record StartingForces(
            List<LocalForce> localForces,
            List<Garrison> garrisons,
            List<ForeignStart> foreignForces,
            boolean fleetAccess,
            List<Boolean> groupKindPermissions) {
        public StartingForces {
            localForces = List.copyOf(localForces);
            garrisons = List.copyOf(garrisons);
            foreignForces = List.copyOf(foreignForces);
            groupKindPermissions = List.copyOf(groupKindPermissions);
        }

        /** Creates fresh campaign-scoped and faction-scoped identity sequences in authored order. */
        public Forces instantiate(List<FactionId> factions) {
            var locals = OrderedEntityRegistry.<LocalForce>create(EntityKind.LOCAL_FORCE);
            for (var local : localForces) {
                locals.create(_ -> local);
            }
            var registries = new LinkedHashMap<FactionId, OrderedEntityRegistry<ForeignForce>>();
            for (var faction : factions) {
                registries.put(faction, OrderedEntityRegistry.createScoped(EntityKind.FOREIGN_FORCE, faction.value()));
            }
            var foreign = new ArrayList<Entry<ForeignForce>>();
            for (var start : foreignForces) {
                foreign.add(registries.get(start.faction()).create(_ -> start.force()));
            }
            var allocators = new LinkedHashMap<FactionId, Long>();
            registries.forEach((faction, registry) -> allocators.put(faction, registry.lastIssuedSequence()));
            return Forces.builder()
                    .localForces(locals.orderedEntries())
                    .garrisons(garrisons)
                    .foreignForces(foreign)
                    .localAllocator(locals.lastIssuedSequence())
                    .foreignAllocators(allocators)
                    .fleetAccess(fleetAccess)
                    .groupKindPermissions(groupKindPermissions)
                    .build();
        }
    }

    /**
     * Stationed player local-force group holding display name, unit counts, per-unit weapons, retained effective ore
     * capacity in thousands of tonnes per ore, and thirteen generic warehouse item-slot counts.
     */
    public record LocalForce(
            BodyRef body,
            String name,
            UnitCounts units,
            UnitWeapons weapons,
            int capacityThousands,
            List<Integer> items) {
        public static final List<Integer> ZERO_ITEMS = List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

        public LocalForce {
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(units, "units");
            Objects.requireNonNull(weapons, "weapons");
            Objects.requireNonNull(items, "items");
            PlayerFleet.validateFleetName(name, PlayerFleet.MAX_RENAME_LENGTH);
            if (capacityThousands < 0 || capacityThousands > Short.MAX_VALUE) {
                throw new IllegalArgumentException("Invalid retained local force capacity");
            }
            items = List.copyOf(items);
            if (items.size() != FleetCargo.ITEM_SLOT_COUNT) {
                throw new IllegalArgumentException("Local force items require 13 slots, got " + items.size());
            }
            for (int i = 0; i < FleetCargo.ITEM_SLOT_COUNT; i++) {
                int count = items.get(i);
                if (count < 0 || count > FleetUnitSlot.MAX_WORD_VALUE) {
                    throw new IllegalArgumentException(
                            "Local force item count out of range at slot " + i + ": " + count);
                }
            }
        }

        /** Creates a local force with default body name, zero weapons, and zero warehouse items. */
        public static LocalForce of(BodyRef body, UnitCounts units, int capacityThousands) {
            return builder(body, units, capacityThousands).build();
        }

        /** Creates a builder seeded with default body name, zero weapons, and zero warehouse items. */
        public static Builder builder(BodyRef body, UnitCounts units, int capacityThousands) {
            return new Builder(body, units, capacityThousands);
        }

        /** Creates a builder pre-populated with this {@link LocalForce}. */
        public Builder toBuilder() {
            return new Builder(this);
        }

        /** Validated builder for {@link LocalForce}. */
        public static final class Builder {
            private BodyRef body;
            private String name;
            private boolean nameExplicitlySet;
            private UnitCounts units;
            private UnitWeapons weapons = UnitWeapons.zero();
            private int capacityThousands;
            private List<Integer> items = ZERO_ITEMS;

            private Builder(BodyRef body, UnitCounts units, int capacityThousands) {
                this.body = Objects.requireNonNull(body, "body");
                this.name = defaultNameForBody(body);
                this.units = Objects.requireNonNull(units, "units");
                this.capacityThousands = capacityThousands;
            }

            private Builder(LocalForce src) {
                this.body = src.body;
                this.name = src.name;
                this.nameExplicitlySet = true;
                this.units = src.units;
                this.weapons = src.weapons;
                this.capacityThousands = src.capacityThousands;
                this.items = src.items;
            }

            public Builder body(BodyRef value) {
                this.body = Objects.requireNonNull(value, "body");
                if (!nameExplicitlySet) {
                    this.name = defaultNameForBody(this.body);
                }
                return this;
            }

            public Builder name(String value) {
                this.name = Objects.requireNonNull(value, "name");
                this.nameExplicitlySet = true;
                return this;
            }

            public Builder units(UnitCounts value) {
                this.units = Objects.requireNonNull(value, "units");
                return this;
            }

            public Builder weapons(UnitWeapons value) {
                this.weapons = Objects.requireNonNull(value, "weapons");
                return this;
            }

            public Builder capacityThousands(int value) {
                this.capacityThousands = value;
                return this;
            }

            public Builder items(List<Integer> value) {
                this.items = Objects.requireNonNull(value, "items");
                return this;
            }

            /** Validates invariants and constructs the immutable {@link LocalForce}. */
            public LocalForce build() {
                return new LocalForce(body, name, units, weapons, capacityThousands, items);
            }
        }

        static String defaultNameForBody(BodyRef body) {
            Objects.requireNonNull(body, "body");
            return Bodies.NEW_EARTH.equals(body) ? "New Earth forces" : "Planet forces";
        }
    }

    /** Complete set of four-slot weapon counts keyed by shared military {@link UnitClass}. */
    public record UnitWeapons(Map<UnitClass, List<Integer>> weapons) {
        private static final UnitWeapons ZERO = createZero();

        public UnitWeapons {
            Objects.requireNonNull(weapons, "weapons");
            if (weapons.size() != UnitClass.values().length) {
                throw new IllegalArgumentException("Incomplete unit weapons map");
            }
            var copy = UnmodifiableEnumMap.<UnitClass, List<Integer>>builder(UnitClass.class);
            for (UnitClass unitClass : UnitClass.values()) {
                List<Integer> raw = weapons.get(unitClass);
                if (raw == null || raw.size() != FleetUnitSlot.ATTACHMENT_SLOTS) {
                    throw new IllegalArgumentException("Missing or invalid 4-slot weapon list for " + unitClass);
                }
                var slots = new ArrayList<Integer>(FleetUnitSlot.ATTACHMENT_SLOTS);
                for (Integer value : raw) {
                    if (value == null || value < 0 || value > FleetUnitSlot.MAX_WORD_VALUE) {
                        throw new IllegalArgumentException("Invalid weapon count for " + unitClass + ": " + value);
                    }
                    slots.add(value);
                }
                copy.put(unitClass, List.copyOf(slots));
            }
            weapons = copy.build();
        }

        /** Returns an all-zero weapon vector across every {@link UnitClass}. */
        public static UnitWeapons zero() {
            return ZERO;
        }

        private static UnitWeapons createZero() {
            var zeroList = List.of(0, 0, 0, 0);
            var builder = UnmodifiableEnumMap.<UnitClass, List<Integer>>builder(UnitClass.class);
            for (UnitClass unitClass : UnitClass.values()) {
                builder.put(unitClass, zeroList);
            }
            return new UnitWeapons(builder.build());
        }

        /** Returns the immutable four-slot weapon counts for {@code unitClass}. */
        public List<Integer> countsFor(UnitClass unitClass) {
            Objects.requireNonNull(unitClass, "unitClass");
            return weapons.get(unitClass);
        }
    }

    /** Foreign ground and space strength attributed to a body. */
    public record Garrison(BodyRef body, UnitCounts units) {
        public Garrison {
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(units, "units");
        }
    }

    /** Ordered foreign group state, including dormant groups with no location. */
    public record ForeignForce(
            Optional<BodyRef> location,
            ForeignForceMission mission,
            ForeignForceActivity activity,
            ForeignForceMission nextMission,
            int travel,
            int timer,
            UnitCounts units) {
        public ForeignForce {
            Objects.requireNonNull(location, "location");
            Objects.requireNonNull(mission, "mission");
            Objects.requireNonNull(activity, "activity");
            Objects.requireNonNull(nextMission, "nextMission");
            Objects.requireNonNull(units, "units");
            if (travel < 0
                    || travel > Short.MAX_VALUE
                    || timer < 0
                    || timer > Short.MAX_VALUE
                    || (activity != ForeignForceActivity.DORMANT && location.isEmpty())) {
                throw new IllegalArgumentException("Invalid foreign mission, activity, location or timing");
            }
        }
    }

    /** A complete set of counts keyed by the shared military classes. */
    public record UnitCounts(Map<UnitClass, Integer> counts) {
        private static final UnitCounts ZERO = createZero();

        public UnitCounts {
            UnmodifiableEnumMap<UnitClass, Integer> copy = UnmodifiableEnumMap.copyOf(UnitClass.class, counts);
            if (copy.size() != UnitClass.values().length
                    || copy.values().stream().anyMatch(count -> count < 0 || count > 65535)) {
                throw new IllegalArgumentException("Invalid or incomplete unit counts");
            }
            counts = copy;
        }

        /** Returns an all-zero unit vector across every {@link UnitClass}. */
        public static UnitCounts zero() {
            return ZERO;
        }

        private static UnitCounts createZero() {
            var builder = UnmodifiableEnumMap.<UnitClass, Integer>builder(UnitClass.class);
            for (UnitClass unitClass : UnitClass.values()) {
                builder.put(unitClass, 0);
            }
            return new UnitCounts(builder.build());
        }
    }
}
