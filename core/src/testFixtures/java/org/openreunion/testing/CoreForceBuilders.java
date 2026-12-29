package org.openreunion.testing;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.UnitClass;

/**
 * Typed force, fleet, garrison, and local-force builders for {@code :core} tests.
 *
 * <p>Uses canonical {@code String} IDs and {@code org.openreunion.model} enums on its public surface so session and
 * workflow tests remain compliant with {@code import-control.xml}.
 */
public final class CoreForceBuilders {
    private static final int CARGO_ITEM_SLOTS = 13;
    private static final List<UnitClass> UNIT_ORDER = List.of(
            UnitClass.HUNTER,
            UnitClass.STARFIGHTER,
            UnitClass.DESTROYER,
            UnitClass.CRUISER,
            UnitClass.TROOPER,
            UnitClass.BATTLE_TANK,
            UnitClass.AIRCRAFT,
            UnitClass.MISSILE_LAUNCHER);

    private CoreForceBuilders() {}

    public record IndexedLocalForce(long sequence, LocalForce value) {}

    public record IndexedPlayerFleet(long sequence, PlayerFleet value) {}

    public record IndexedForeignForce(String factionScope, long sequence, ForeignForce value) {}

    public static Forces forces(
            List<IndexedPlayerFleet> playerFleets,
            List<IndexedLocalForce> localForces,
            List<Garrison> garrisons,
            List<IndexedForeignForce> foreignForces,
            long localAllocator,
            Map<String, Long> foreignAllocators,
            long playerFleetAllocator,
            boolean fleetAccess,
            List<Boolean> groupKindPermissions,
            PendingForeignLaunch pendingLaunch) {
        var locals = localForces.stream()
                .map(lf -> new Entry<>(EntityId.of(EntityKind.LOCAL_FORCE, lf.sequence()), lf.value()))
                .toList();
        var fleets = playerFleets.stream()
                .map(pf -> new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, pf.sequence()), pf.value()))
                .toList();
        var foreigns = foreignForces.stream()
                .map(ff -> new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, ff.factionScope(), ff.sequence()), ff.value()))
                .toList();
        var typedAllocs = new LinkedHashMap<FactionId, Long>();
        foreignAllocators.forEach((k, v) -> typedAllocs.put(new FactionId(k), v));
        return Forces.builder()
                .localForces(locals)
                .garrisons(garrisons)
                .foreignForces(foreigns)
                .playerFleets(fleets)
                .localAllocator(localAllocator)
                .foreignAllocators(typedAllocs)
                .playerFleetAllocator(playerFleetAllocator)
                .fleetAccess(fleetAccess)
                .groupKindPermissions(groupKindPermissions)
                .pendingLaunch(pendingLaunch)
                .build();
    }

    public static UnitCounts unitCounts(Map<UnitClass, Integer> counts) {
        var builder = UnmodifiableEnumMap.<UnitClass, Integer>builder(UnitClass.class);
        for (UnitClass uc : UNIT_ORDER) {
            builder.put(uc, counts.getOrDefault(uc, 0));
        }
        return new UnitCounts(builder.build());
    }

    public static Garrison garrison(String bodyKey, Map<UnitClass, Integer> counts) {
        return new Garrison(BodyRef.parseTaggedKey(bodyKey), unitCounts(counts));
    }

    public static LocalForce localForce(
            String bodyKey,
            String name,
            Map<UnitClass, Integer> counts,
            Map<UnitClass, List<Integer>> weaponOverrides,
            int capacityThousands) {
        var weapons = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
        for (UnitClass uc : UNIT_ORDER) {
            weapons.put(uc, weaponOverrides.getOrDefault(uc, List.of(0, 0, 0, 0)));
        }
        return new LocalForce(
                BodyRef.parseTaggedKey(bodyKey),
                name,
                unitCounts(counts),
                new UnitWeapons(weapons),
                capacityThousands,
                LocalForce.ZERO_ITEMS);
    }

    public static ForeignForce foreignForce(
            String locationBodyKey,
            ForeignForceMission mission,
            ForeignForceActivity activity,
            ForeignForceMission nextMission,
            int travel,
            int timer,
            Map<UnitClass, Integer> counts) {
        Optional<BodyRef> loc = locationBodyKey == null || locationBodyKey.isEmpty()
                ? Optional.empty()
                : Optional.of(BodyRef.parseTaggedKey(locationBodyKey));
        return new ForeignForce(
                loc,
                Objects.requireNonNull(mission, "mission"),
                Objects.requireNonNull(activity, "activity"),
                Objects.requireNonNull(nextMission, "nextMission"),
                travel,
                timer,
                unitCounts(counts));
    }

    public static PlayerFleet fleet(
            String name,
            FleetKind kind,
            FleetStatus status,
            String bodyKey,
            int leg1Work,
            int jumpWork,
            int leg2Work,
            Map<UnitClass, Integer> counts,
            Map<UnitClass, List<Integer>> attachments) {
        var slots = new ArrayList<FleetUnitSlot>(UNIT_ORDER.size());
        for (UnitClass uc : UNIT_ORDER) {
            int count = counts.getOrDefault(uc, 0);
            List<Integer> att = attachments.getOrDefault(uc, List.of(0, 0, 0, 0));
            slots.add(new FleetUnitSlot(count, att.get(0), att.get(1), att.get(2), att.get(3)));
        }
        var items = new ArrayList<Integer>(CARGO_ITEM_SLOTS);
        for (int i = 0; i < CARGO_ITEM_SLOTS; i++) {
            items.add(0);
        }
        return new PlayerFleet(
                name,
                kind,
                status,
                new FleetDestination.Body(BodyRef.parseTaggedKey(bodyKey)),
                leg1Work,
                jumpWork,
                leg2Work,
                new FleetComposition(slots),
                new FleetCargo(OreAmounts.ZERO, items));
    }

    public static PlayerFleet armyFleet(
            String name,
            FleetStatus status,
            String bodyKey,
            Map<UnitClass, Integer> counts,
            Map<UnitClass, List<Integer>> attachments) {
        return fleet(name, FleetKind.ARMY, status, bodyKey, 0, 0, 0, counts, attachments);
    }

    public static PlayerFleet tradeFleet(String name, FleetStatus status, String bodyKey, int minerStationsInCargo) {
        var items = new ArrayList<Integer>(CARGO_ITEM_SLOTS);
        for (int i = 0; i < CARGO_ITEM_SLOTS; i++) {
            items.add(0);
        }
        items.set(0, minerStationsInCargo);
        var slots = new ArrayList<FleetUnitSlot>(UNIT_ORDER.size());
        slots.add(new FleetUnitSlot(1, 0, 0, 0, 0));
        for (int i = 1; i < UNIT_ORDER.size(); i++) {
            slots.add(new FleetUnitSlot(0, 0, 0, 0, 0));
        }
        return new PlayerFleet(
                name,
                FleetKind.TRADE,
                status,
                new FleetDestination.Body(BodyRef.parseTaggedKey(bodyKey)),
                0,
                0,
                0,
                new FleetComposition(slots),
                new FleetCargo(OreAmounts.ZERO, items));
    }

    public static PlayerFleet carrierFleet(
            String name, FleetStatus status, String bodyKey, int sat, int spySat, int spyShip, int solar) {
        return fleet(
                name,
                FleetKind.CARRIER,
                status,
                bodyKey,
                0,
                0,
                0,
                Map.of(UnitClass.HUNTER, 1),
                Map.of(UnitClass.HUNTER, List.of(sat, spySat, spyShip, solar)));
    }
}
