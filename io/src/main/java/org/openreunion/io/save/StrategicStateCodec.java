package org.openreunion.io.save;

import static org.openreunion.io.save.SaveCodecSupport.body;
import static org.openreunion.io.save.SaveCodecSupport.required;
import static org.openreunion.io.save.SaveCodecSupport.same;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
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
import org.openreunion.forces.Forces.ForeignStart;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;

final class StrategicStateCodec {
    private static final Set<String> PLAYER_OWNER_FIELDS = Set.of("kind");
    private static final Set<String> FACTION_OWNER_FIELDS = Set.of("kind", "faction");
    private static final Set<String> TRADE_ROUTE_FIELDS = Set.of(
            "fleetId", "stops", "currentStopIndex", "resumePickupIndex", "phase", "dwellHours", "hubFullAlertArmed");

    private StrategicStateCodec() {}

    static Politics politics(PoliticsDto dto, DefinitionCatalogue catalogue) {
        return politics(Optional.empty(), dto, catalogue);
    }

    static Politics politics(ParsedJsonObject rawPolitics, PoliticsDto dto, DefinitionCatalogue catalogue) {
        return politics(Optional.of(rawPolitics), dto, catalogue);
    }

    private static Politics politics(
            Optional<ParsedJsonObject> rawPolitics, PoliticsDto dto, DefinitionCatalogue catalogue) {
        required(dto, "politics");
        List<HoldingDto> ownershipDtos = required(dto.ownership(), "ownership");
        List<ParsedJsonObject> rawOwnership =
                rawPolitics.map(p -> p.requireObjectList("ownership")).orElse(null);
        if (rawOwnership != null && rawOwnership.size() != ownershipDtos.size()) {
            throw new StrictJsonException("Ownership row count mismatch");
        }
        var ownership = new ArrayList<Politics.Holding>(ownershipDtos.size());
        for (int i = 0; i < ownershipDtos.size(); i++) {
            HoldingDto row = ownershipDtos.get(i);
            required(row, "holding");
            var owner = required(row.owner(), "owner");
            ParsedJsonObject rawOwner =
                    rawOwnership == null ? null : rawOwnership.get(i).requireObject("owner");
            Politics.Owner typed = switch (required(owner.kind(), "owner kind")) {
                case "player" -> {
                    if (rawOwner != null) {
                        rawOwner.requireFields(PLAYER_OWNER_FIELDS);
                    }
                    same("player owner faction", owner.faction(), null);
                    yield new Politics.Player();
                }
                case "faction" -> {
                    if (rawOwner != null) {
                        rawOwner.requireFields(FACTION_OWNER_FIELDS);
                    }
                    yield new Politics.Foreign(faction(catalogue, owner.faction()));
                }
                default -> throw new StrictJsonException("Unsupported owner kind");
            };
            ownership.add(
                    new Politics.Holding(body(catalogue, row.body()), typed, required(row.principal(), "principal")));
        }
        var factions = required(dto.factions(), "factions").stream()
                .map(row -> {
                    required(row, "faction");
                    var capabilities = UnmodifiableEnumSet.builder(UnitClass.class);
                    for (UnitClass capability : required(row.capabilities(), "capabilities")) {
                        required(capability, "capability");
                        if (capabilities.contains(capability)) {
                            throw new StrictJsonException("Duplicate faction capability");
                        }
                        capabilities.add(capability);
                    }
                    return new Politics.Faction(
                            faction(catalogue, row.id()),
                            location(catalogue, row.currentHome()),
                            required(row.alive(), "alive"),
                            required(row.relation(), "relation"),
                            required(row.speed(), "speed"),
                            capabilities.build(),
                            required(row.credits(), "faction credits"),
                            required(row.intelligenceReportLevel(), "intelligence report level"));
                })
                .toList();
        var requiredOrder =
                catalogue.factions().stream().map(definition -> definition.id()).toList();
        same(
                "faction catalogue order",
                factions.stream().map(Politics.Faction::id).toList(),
                requiredOrder);
        return new Politics(ownership, factions);
    }

    static StartingForces startingForces(ForcesDto dto, Politics politics, DefinitionCatalogue catalogue) {
        checkForceShape(dto);
        same("player groups", dto.playerGroups(), List.of());
        same("force routes", dto.routes(), List.of());
        same("pending launch", dto.pendingLaunch(), Map.of("kind", "none"));
        same("starting fleet access", dto.fleetAccess(), false);
        same("starting group kind permissions", dto.groupKindPermissions(), List.of(false, false, false, false));
        var locals = required(dto.localForces(), "local forces").stream()
                .map(row -> {
                    required(row, "local force");
                    same("seed local force id", row.id(), null);
                    return local(row, catalogue);
                })
                .toList();
        var foreign = required(dto.foreignForces(), "foreign forces").stream()
                .map(row -> {
                    required(row, "foreign force");
                    same("seed foreign force id", row.id(), null);
                    return new ForeignStart(faction(catalogue, row.faction()), foreign(row, catalogue));
                })
                .toList();
        var garrisons = garrisons(dto, catalogue);
        checkHoldings(politics, locals, garrisons);
        return new StartingForces(locals, garrisons, foreign, dto.fleetAccess(), dto.groupKindPermissions());
    }

    static Forces savedForces(
            ParsedJsonObject rawForces,
            ForcesDto dto,
            Politics politics,
            AllocatorsDto allocators,
            DefinitionCatalogue catalogue) {
        checkForceShape(dto);
        required(rawForces, "raw forces");
        required(allocators, "force allocators");
        PendingForeignLaunch pendingLaunch = parsePendingLaunch(rawForces.requireObject("pendingLaunch"), catalogue);
        var locals = required(dto.localForces(), "local forces").stream()
                .map(row -> {
                    required(row, "local force");
                    return new Entry<>(EntityId.of(EntityKind.LOCAL_FORCE, sequence(row.id())), local(row, catalogue));
                })
                .toList();
        var foreign = required(dto.foreignForces(), "foreign forces").stream()
                .map(row -> {
                    required(row, "foreign force");
                    var id = faction(catalogue, row.faction());
                    return new Entry<>(
                            EntityId.scoped(EntityKind.FOREIGN_FORCE, id.value(), sequence(row.id())),
                            foreign(row, catalogue));
                })
                .toList();
        List<PlayerFleetDto> groupRows = dto.playerGroups();
        List<ParsedJsonObject> rawGroupRows = rawForces.requireObjectList("playerGroups");
        if (rawGroupRows.size() != groupRows.size()) {
            throw new StrictJsonException("Player fleet row count mismatch");
        }
        if (groupRows.size() > PlayerFleet.MAX_PLAYER_FLEETS) {
            throw new StrictJsonException("Player fleet count exceeds limit " + PlayerFleet.MAX_PLAYER_FLEETS);
        }
        long playerFleetAllocator = allocator(required(allocators.playerFleets(), "player fleet allocator"));
        var playerFleets = new ArrayList<Entry<PlayerFleet>>(groupRows.size());
        for (int i = 0; i < groupRows.size(); i++) {
            PlayerFleetDto row = groupRows.get(i);
            required(row, "player fleet");
            long seq = sequence(row.id());
            if (playerFleetAllocator == 0L || Long.compareUnsigned(seq, playerFleetAllocator) > 0) {
                throw new StrictJsonException("Player fleet sequence exceeds allocator sequence: " + row.id());
            }
            playerFleets.add(new Entry<>(
                    EntityId.of(EntityKind.PLAYER_FLEET, seq), playerFleet(rawGroupRows.get(i), row, catalogue)));
        }
        var garrisons = garrisons(dto, catalogue);
        checkHoldings(politics, locals.stream().map(Entry::value).toList(), garrisons);
        var nonHomePlayerBodies = new HashSet<BodyRef>();
        for (var holding : politics.ownership()) {
            if (holding.owner() instanceof Politics.Player && !holding.body().equals(Bodies.NEW_EARTH)) {
                nonHomePlayerBodies.add(holding.body());
            }
        }
        for (var entry : foreign) {
            var force = entry.value();
            if ((force.activity() != ForeignForceActivity.DORMANT || force.travel() > 0)
                    && (force.mission().triggersGroundAssault()
                            || force.nextMission().triggersGroundAssault())
                    && force.location().filter(nonHomePlayerBodies::contains).isPresent()) {
                throw new StrictJsonException("Unsupported pending defensive ground mission outside New Earth");
            }
        }
        if (pendingLaunch instanceof PendingForeignLaunch.Scheduled scheduled
                && scheduled.mission().triggersGroundAssault()
                && !politics.isOwnedByPlayer(Bodies.NEW_EARTH)) {
            throw new StrictJsonException("Pending defensive ground launch requires player-owned New Earth");
        }
        var scoped = new HashMap<FactionId, Long>();
        required(allocators.foreign(), "foreign allocators")
                .forEach((key, value) -> scoped.put(faction(catalogue, key), allocator(value)));
        same(
                "allocator faction scopes",
                scoped.keySet(),
                new HashSet<>(
                        politics.factions().stream().map(Politics.Faction::id).toList()));
        List<TradeRoute> tradeRoutes = parseTradeRoutes(rawForces, dto.routes(), playerFleets.size(), catalogue);
        try {
            return new Forces(
                    locals,
                    garrisons,
                    foreign,
                    playerFleets,
                    allocator(allocators.local()),
                    scoped,
                    playerFleetAllocator,
                    dto.fleetAccess(),
                    dto.groupKindPermissions(),
                    pendingLaunch,
                    tradeRoutes);
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid saved forces: " + ex.getMessage(), ex);
        }
    }

    private static List<TradeRoute> parseTradeRoutes(
            ParsedJsonObject rawForces, List<TradeRouteDto> routeDtos, int maxRoutes, DefinitionCatalogue catalogue) {
        if (routeDtos.size() > maxRoutes) {
            throw new StrictJsonException(
                    "Trade route count " + routeDtos.size() + " exceeds player fleet count " + maxRoutes);
        }
        List<ParsedJsonObject> rawRoutes = rawForces.requireObjectList("routes");
        if (rawRoutes.size() != routeDtos.size()) {
            throw new StrictJsonException("Trade route row count mismatch");
        }
        if (routeDtos.isEmpty()) {
            return List.of();
        }
        var routes = new ArrayList<TradeRoute>(routeDtos.size());
        var seenFleetIds = HashSet.<EntityId>newHashSet(routeDtos.size());
        for (int i = 0; i < routeDtos.size(); i++) {
            TradeRouteDto row = routeDtos.get(i);
            required(row, "trade route");
            rawRoutes.get(i).requireFields(TRADE_ROUTE_FIELDS);
            EntityId fleetId = EntityId.of(EntityKind.PLAYER_FLEET, sequence(row.fleetId()));
            if (!seenFleetIds.add(fleetId)) {
                throw new StrictJsonException("Duplicate trade route for fleet: " + row.fleetId());
            }
            List<String> stopStrings = required(row.stops(), "trade route stops");
            if (stopStrings.size() < TradeRoute.MIN_STOPS || stopStrings.size() > TradeRoute.MAX_STOPS) {
                throw new StrictJsonException("Trade route requires "
                        + TradeRoute.MIN_STOPS
                        + ".."
                        + TradeRoute.MAX_STOPS
                        + " stops, got "
                        + stopStrings.size());
            }
            var stops = new ArrayList<BodyRef>(stopStrings.size());
            for (String stopKey : stopStrings) {
                stops.add(body(catalogue, stopKey));
            }
            TradeRoutePhase phase = required(row.phase(), "trade route phase");
            try {
                routes.add(new TradeRoute(
                        fleetId,
                        stops,
                        required(row.currentStopIndex(), "trade route currentStopIndex"),
                        required(row.resumePickupIndex(), "trade route resumePickupIndex"),
                        phase,
                        required(row.dwellHours(), "trade route dwellHours"),
                        required(row.hubFullAlertArmed(), "trade route hubFullAlertArmed")));
            } catch (IllegalArgumentException ex) {
                throw new StrictJsonException("Invalid saved trade route: " + ex.getMessage(), ex);
            }
        }
        return routes;
    }

    private static void checkForceShape(ForcesDto dto) {
        required(dto, "forces");
        required(dto.playerGroups(), "player groups");
        required(dto.routes(), "force routes");
        required(dto.pendingLaunch(), "pending launch");
        required(dto.fleetAccess(), "fleet access");
        List<Boolean> permissions = required(dto.groupKindPermissions(), "group kind permissions");
        same("group kind permission count", permissions.size(), 4);
        for (Boolean permission : permissions) {
            required(permission, "group kind permission");
        }
    }

    private static PendingForeignLaunch parsePendingLaunch(
            ParsedJsonObject rawPendingLaunch, DefinitionCatalogue catalogue) {
        String kind = rawPendingLaunch.requireString("kind");
        return switch (kind) {
            case "none" -> {
                rawPendingLaunch.requireFields(Set.of("kind"));
                yield new PendingForeignLaunch.None();
            }
            case "scheduled" -> {
                rawPendingLaunch.requireFields(Set.of("kind", "faction", "force", "timer", "mission"));
                FactionId fid = faction(catalogue, rawPendingLaunch.requireString("faction"));
                int forceNumber = rawPendingLaunch.requireInt("force");
                int timer = rawPendingLaunch.requireInt("timer");
                ForeignForceMission mission =
                        SaveWireSchema.parseForeignForceMission(rawPendingLaunch.requireString("mission"));
                try {
                    yield new PendingForeignLaunch.Scheduled(fid, forceNumber, timer, mission);
                } catch (IllegalArgumentException ex) {
                    throw new StrictJsonException("Invalid pendingLaunch: " + ex.getMessage(), ex);
                }
            }
            default -> throw new StrictJsonException("Unsupported pendingLaunch kind: " + kind);
        };
    }

    private static void checkHoldings(Politics politics, List<LocalForce> locals, List<Garrison> garrisons) {
        var holdings = new HashMap<BodyRef, Politics.Owner>();
        politics.ownership().forEach(holding -> holdings.put(holding.body(), holding.owner()));
        for (var local : locals) {
            if (!(holdings.get(local.body()) instanceof Politics.Player)) {
                throw new StrictJsonException("Local force requires a player holding");
            }
        }
        for (var garrison : garrisons) {
            if (!(holdings.get(garrison.body()) instanceof Politics.Foreign)) {
                throw new StrictJsonException("Garrison requires a foreign holding");
            }
        }
    }

    private static List<Garrison> garrisons(ForcesDto dto, DefinitionCatalogue catalogue) {
        return required(dto.garrisons(), "garrisons").stream()
                .map(row -> {
                    required(row, "garrison");
                    return new Garrison(body(catalogue, row.body()), counts(row.units()));
                })
                .toList();
    }

    private static LocalForce local(LocalDto row, DefinitionCatalogue catalogue) {
        List<Integer> items = required(row.items(), "local force items");
        for (Integer count : items) {
            required(count, "local force item");
        }
        try {
            return new LocalForce(
                    body(catalogue, row.body()),
                    required(row.name(), "local force name"),
                    counts(row.units()),
                    weapons(row.weapons()),
                    required(row.capacityThousands(), "local capacity"),
                    items);
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid local force: " + ex.getMessage(), ex);
        }
    }

    private static PlayerFleet playerFleet(ParsedJsonObject rawRow, PlayerFleetDto row, DefinitionCatalogue catalogue) {
        FleetKind kind = required(row.kind(), "fleet kind");
        FleetStatus status = required(row.status(), "fleet status");
        FleetDestination target = parseFleetDestination(rawRow.requireObject("target"), catalogue);
        FleetComposition composition = parseFleetComposition(rawRow);
        List<Integer> cargoItems = required(row.cargoItems(), "fleet cargo items");
        for (Integer count : cargoItems) {
            required(count, "fleet cargo item");
        }
        try {
            return new PlayerFleet(
                    required(row.name(), "fleet name"),
                    kind,
                    status,
                    target,
                    required(row.leg1Work(), "fleet leg1Work"),
                    required(row.jumpWork(), "fleet jumpWork"),
                    required(row.leg2Work(), "fleet leg2Work"),
                    composition,
                    new FleetCargo(SaveCodecSupport.parseSignedOreStock(row.cargoOres()), cargoItems));
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid player fleet: " + ex.getMessage(), ex);
        }
    }

    private static FleetComposition parseFleetComposition(ParsedJsonObject rawRow) {
        List<ParsedJsonObject> rawSlots = rawRow.requireObjectList("composition");
        if (rawSlots.size() != FleetComposition.TOTAL_SLOTS) {
            throw new StrictJsonException(
                    "Fleet composition requires " + FleetComposition.TOTAL_SLOTS + " slots, got " + rawSlots.size());
        }
        var slots = new ArrayList<FleetUnitSlot>(FleetComposition.TOTAL_SLOTS);
        for (ParsedJsonObject rawSlot : rawSlots) {
            rawSlot.requireFields(Set.of("count", "attachments"));
            int count = rawSlot.requireInt("count");
            List<Integer> attachments = rawSlot.requireIntList("attachments");
            if (attachments.size() != FleetUnitSlot.ATTACHMENT_SLOTS) {
                throw new StrictJsonException("Fleet slot attachments require "
                        + FleetUnitSlot.ATTACHMENT_SLOTS
                        + " entries, got "
                        + attachments.size());
            }
            try {
                slots.add(new FleetUnitSlot(
                        count, attachments.get(0), attachments.get(1), attachments.get(2), attachments.get(3)));
            } catch (IllegalArgumentException ex) {
                throw new StrictJsonException("Invalid fleet composition slot: " + ex.getMessage(), ex);
            }
        }
        return new FleetComposition(slots);
    }

    private static FleetDestination parseFleetDestination(ParsedJsonObject rawTarget, DefinitionCatalogue catalogue) {
        String kind = rawTarget.requireString("kind");
        return switch (kind) {
            case "body" -> {
                rawTarget.requireFields(Set.of("kind", "body"));
                yield new FleetDestination.Body(body(catalogue, rawTarget.requireString("body")));
            }
            case "system" -> {
                rawTarget.requireFields(Set.of("kind", "system"));
                yield new FleetDestination.SystemStar(system(catalogue, rawTarget.requireString("system")));
            }
            default -> throw new StrictJsonException("Unsupported fleet target kind: " + kind);
        };
    }

    private static SystemId system(DefinitionCatalogue catalogue, String key) {
        try {
            var id = new SystemId(required(key, "system key"));
            catalogue.system(id);
            return id;
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid system key: " + key, ex);
        }
    }

    private static UnitWeapons weapons(Map<UnitClass, List<Integer>> raw) {
        var map = UnmodifiableEnumMap.<UnitClass, List<Integer>>builder(UnitClass.class);
        required(raw, "local weapons").forEach((unitClass, value) -> {
            required(unitClass, "unit class");
            List<Integer> slots = required(value, "weapon slot list");
            if (slots.size() != FleetUnitSlot.ATTACHMENT_SLOTS) {
                throw new StrictJsonException("Local weapons require 4 slots for " + SaveWireSchema.wireKey(unitClass));
            }
            for (Integer count : slots) {
                required(count, "weapon slot count");
            }
            map.put(unitClass, List.copyOf(slots));
        });
        try {
            return new UnitWeapons(map.build());
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid local weapons: " + ex.getMessage(), ex);
        }
    }

    private static ForeignForce foreign(ForeignDto row, DefinitionCatalogue catalogue) {
        return new ForeignForce(
                location(catalogue, row.location()),
                required(row.mission(), "mission"),
                required(row.activity(), "activity"),
                required(row.nextMission(), "next mission"),
                required(row.travel(), "travel"),
                required(row.timer(), "timer"),
                counts(row.units()));
    }

    private static UnitCounts counts(Map<UnitClass, Integer> values) {
        var map = UnmodifiableEnumMap.<UnitClass, Integer>builder(UnitClass.class);
        required(values, "units")
                .forEach((kind, value) -> map.put(required(kind, "unit class"), required(value, "unit count")));
        return new UnitCounts(map.build());
    }

    private static FactionId faction(DefinitionCatalogue catalogue, FactionId id) {
        catalogue.faction(required(id, "faction key"));
        return id;
    }

    private static FactionId faction(DefinitionCatalogue catalogue, String key) {
        var id = new FactionId(required(key, "faction key"));
        catalogue.faction(id);
        return id;
    }

    private static Optional<BodyRef> location(DefinitionCatalogue catalogue, BodyRef ref) {
        return Optional.ofNullable(ref).map(value -> body(catalogue, value));
    }

    private static long sequence(String token) {
        try {
            return EntityId.parseSequence(required(token, "entity sequence"));
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid entity sequence: " + token, ex);
        }
    }

    private static long allocator(String token) {
        return "0".equals(token) ? 0 : sequence(token);
    }

    static PoliticsDto encode(Politics politics) {
        var holdings = politics.ownership().stream()
                .map(row -> new HoldingDto(
                        row.body(),
                        switch (row.owner()) {
                            case Politics.Player _ -> new OwnerDto("player", null);
                            case Politics.Foreign(var faction) -> new OwnerDto("faction", faction);
                        },
                        row.principal()))
                .toList();
        var factions = politics.factions().stream()
                .map(row -> new FactionDto(
                        row.id(),
                        row.currentHome().orElse(null),
                        row.alive(),
                        row.relation(),
                        row.speed(),
                        List.copyOf(row.capabilities()),
                        row.credits(),
                        row.intelligenceReportLevel()))
                .toList();
        return new PoliticsDto(holdings, factions);
    }

    static Map<String, Object> encode(Forces forces) {
        var playerGroups = forces.playerFleets().stream()
                .map(entry -> {
                    PlayerFleet fleet = entry.value();
                    var ores = fleet.cargo().ores();
                    Map<String, Object> encodedTarget = switch (fleet.target()) {
                        case FleetDestination.Body(BodyRef body) -> Map.of("kind", "body", "body", body);
                        case FleetDestination.SystemStar(SystemId system) -> Map.of("kind", "system", "system", system);
                    };
                    var homeOresMap = SaveCodecSupport.encodeOreStock(ores);
                    var groupMap = new LinkedHashMap<String, Object>();
                    groupMap.put("id", entry.id().sequenceDecimal());
                    groupMap.put("name", fleet.name());
                    groupMap.put("kind", fleet.kind());
                    groupMap.put("status", fleet.status());
                    groupMap.put("target", encodedTarget);
                    groupMap.put("leg1Work", fleet.leg1Work());
                    groupMap.put("jumpWork", fleet.jumpWork());
                    groupMap.put("leg2Work", fleet.leg2Work());
                    var composition = fleet.composition().slots().stream()
                            .map(slot -> {
                                var slotMap = new LinkedHashMap<String, Object>();
                                slotMap.put("count", slot.count());
                                slotMap.put(
                                        "attachments",
                                        List.of(
                                                slot.attachment0(),
                                                slot.attachment1(),
                                                slot.attachment2(),
                                                slot.attachment3()));
                                return slotMap;
                            })
                            .toList();
                    groupMap.put("composition", composition);
                    groupMap.put("cargoOres", homeOresMap);
                    groupMap.put("cargoItems", fleet.cargo().items());
                    return groupMap;
                })
                .toList();
        var locals = forces.localForces().stream()
                .map(row -> new LocalDto(
                        row.id().sequenceDecimal(),
                        row.value().body(),
                        row.value().name(),
                        row.value().units().counts(),
                        encodeWeapons(row.value().weapons()),
                        row.value().capacityThousands(),
                        row.value().items()))
                .toList();
        var garrisons = forces.garrisons().stream()
                .map(row -> new GarrisonDto(row.body(), row.units().counts()))
                .toList();
        var foreign = forces.foreignForces().stream()
                .map(entry -> {
                    var row = entry.value();
                    return new ForeignDto(
                            entry.id().sequenceDecimal(),
                            new FactionId(entry.id().ownerScope()),
                            row.location().orElse(null),
                            row.mission(),
                            row.activity(),
                            row.nextMission(),
                            row.travel(),
                            row.timer(),
                            row.units().counts());
                })
                .toList();
        Map<String, Object> encodedPendingLaunch = switch (forces.pendingLaunch()) {
            case PendingForeignLaunch.None() -> Map.of("kind", "none");
            case PendingForeignLaunch.Scheduled scheduled -> {
                var plMap = new LinkedHashMap<String, Object>();
                plMap.put("kind", "scheduled");
                plMap.put("faction", scheduled.faction());
                plMap.put("force", scheduled.forceNumber());
                plMap.put("timer", scheduled.timer());
                plMap.put("mission", scheduled.mission());
                yield plMap;
            }
        };
        var encodedRoutes = forces.tradeRoutes().stream()
                .map(route -> new TradeRouteDto(
                        route.fleetId().sequenceDecimal(),
                        route.stops().stream().map(BodyRef::taggedKey).toList(),
                        route.currentStopIndex(),
                        route.resumePickupIndex(),
                        route.phase(),
                        route.dwellHours(),
                        route.hubFullAlertArmed()))
                .toList();
        var forcesMap = new LinkedHashMap<String, Object>();
        forcesMap.put("playerGroups", playerGroups);
        forcesMap.put("localForces", locals);
        forcesMap.put("garrisons", garrisons);
        forcesMap.put("foreignForces", foreign);
        forcesMap.put("routes", encodedRoutes);
        forcesMap.put("pendingLaunch", encodedPendingLaunch);
        forcesMap.put("fleetAccess", forces.fleetAccess());
        forcesMap.put("groupKindPermissions", forces.groupKindPermissions());
        return forcesMap;
    }

    static AllocatorsDto allocators(Forces forces) {
        var scoped = new LinkedHashMap<FactionId, String>();
        forces.foreignAllocators().forEach((key, value) -> scoped.put(key, Long.toUnsignedString(value)));
        return new AllocatorsDto(
                Long.toUnsignedString(forces.localAllocator()),
                scoped,
                Long.toUnsignedString(forces.playerFleetAllocator()));
    }

    private static Map<UnitClass, List<Integer>> encodeWeapons(UnitWeapons weapons) {
        var map = UnmodifiableEnumMap.<UnitClass, List<Integer>>builder(UnitClass.class);
        for (UnitClass kind : UnitClass.values()) {
            map.put(kind, weapons.countsFor(kind));
        }
        return map.build();
    }

    record PoliticsDto(List<HoldingDto> ownership, List<FactionDto> factions) {}

    record HoldingDto(BodyRef body, OwnerDto owner, Boolean principal) {}

    record OwnerDto(String kind, FactionId faction) {}

    record FactionDto(
            FactionId id,
            BodyRef currentHome,
            Boolean alive,
            FactionRelation relation,
            Integer speed,
            List<UnitClass> capabilities,
            Integer credits,
            IntelligenceReportLevel intelligenceReportLevel) {}

    record LocalDto(
            String id,
            BodyRef body,
            String name,
            Map<UnitClass, Integer> units,
            Map<UnitClass, List<Integer>> weapons,
            Integer capacityThousands,
            List<Integer> items) {}

    record FleetUnitSlotDto(Integer count, List<Integer> attachments) {}

    record PlayerFleetDto(
            String id,
            String name,
            FleetKind kind,
            FleetStatus status,
            Map<String, Object> target,
            Integer leg1Work,
            Integer jumpWork,
            Integer leg2Work,
            List<FleetUnitSlotDto> composition,
            SaveCodecSupport.HomeOresDto cargoOres,
            List<Integer> cargoItems) {}

    record GarrisonDto(BodyRef body, Map<UnitClass, Integer> units) {}

    record ForeignDto(
            String id,
            FactionId faction,
            BodyRef location,
            ForeignForceMission mission,
            ForeignForceActivity activity,
            ForeignForceMission nextMission,
            Integer travel,
            Integer timer,
            Map<UnitClass, Integer> units) {}

    record TradeRouteDto(
            String fleetId,
            List<String> stops,
            Integer currentStopIndex,
            Integer resumePickupIndex,
            TradeRoutePhase phase,
            Integer dwellHours,
            Boolean hubFullAlertArmed) {}

    record ForcesDto(
            List<PlayerFleetDto> playerGroups,
            List<LocalDto> localForces,
            List<GarrisonDto> garrisons,
            List<ForeignDto> foreignForces,
            List<TradeRouteDto> routes,
            Map<String, Object> pendingLaunch,
            Boolean fleetAccess,
            List<Boolean> groupKindPermissions) {}

    record AllocatorsDto(String local, Map<FactionId, String> foreign, String playerFleets) {}
}
