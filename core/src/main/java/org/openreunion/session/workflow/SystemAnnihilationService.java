package org.openreunion.session.workflow;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.colonies.ColonyState;
import org.openreunion.colonies.ReconnaissanceState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
import org.openreunion.definitions.StandardCampaignKeys.Facilities;
import org.openreunion.definitions.StandardCampaignKeys.Factions;
import org.openreunion.definitions.StandardCampaignKeys.Systems;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;
import org.openreunion.random.SemanticRandom;
import org.openreunion.stores.Stores;

/**
 * Coordinates destructive body/faction/system purges, colony ownership transfers, foreign garrison sampling, and local
 * defence force naming.
 */
final class SystemAnnihilationService {
    private static final int[] MORGRUL_COLONY_STORES_BASE = {30, 10, 0, 0, 20, 15, 0, 0};
    private static final int[] MORGRUL_COLONY_STORES_EARLY_BASE = {10, 3, 0, 0, 10, 0, 0, 0};
    private static final int[] MORGRUL_COLONY_STORES_RANGE = {5, 3, 0, 0, 10, 5, 0, 0};
    private static final int[] LISONIAN_COLONY_STORES_BASE = {20, 20, 1, 0, 40, 20, 5, 0};
    private static final int[] LISONIAN_COLONY_STORES_RANGE = {10, 10, 0, 0, 10, 10, 5, 0};

    /** Narrow mutable campaign callbacks used by purge, takeover, and annihilation operations. */
    interface Host {
        DefinitionCatalogue catalogue();

        Politics politics();

        void updatePolitics(Politics politics);

        Forces forces();

        void updateForces(Forces forces);

        Stores stores();

        FacilityManager facilities();

        Map<BodyRef, ColonyState> colonies();

        ReconnaissanceState reconnaissance();

        Map<BodyRef, Integer> bodyDroids();

        Map<BodyRef, Integer> bodySolarSats();

        Map<BodyRef, Integer> bodySpyShips();

        int totalSolarSats(BodyRef body);

        String resolveBodyDisplayName(BodyRef body);

        void appendTradeRouteEndedLog(String fleetName, BodyRef stop, LocalisedText reason);
    }

    SystemAnnihilationService() {}

    void clearBodyState(BodyRef body, Host host) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(host, "host");
        host.updateForces(host.forces().withoutGarrison(body));
        host.stores().clearBodyOres(body);
        host.updatePolitics(host.politics().withoutHolding(body));
        ColonyState colony = host.colonies().get(body);
        if (colony != null) {
            colony.cancelPendingFounding();
            colony.destroyColonyLifetime();
        }
        host.bodyDroids().put(body, 0);
        host.bodySolarSats().put(body, 0);
    }

    void destroyBodyHoldings(BodyRef body, Host host) {
        clearBodyState(body, host);
        host.facilities().purgeBody(body);
        host.updateForces(host.forces().removeLocalForce(body));
    }

    void eliminateFaction(FactionId factionId, Host host) {
        Objects.requireNonNull(factionId, "factionId");
        Objects.requireNonNull(host, "host");
        for (BodyRef held : host.politics().bodiesOwnedBy(factionId)) {
            clearBodyState(held, host);
        }
        host.updatePolitics(host.politics().eliminateFaction(factionId));
        host.updateForces(host.forces().clearForeignForces(factionId));
    }

    void claimBodyForForeign(
            FactionId owner, BodyRef body, boolean morgrulAttack2Done, Host host, SemanticRandom random) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(random, "random");
        clearBodyState(body, host);
        ReconnaissanceState reconnaissance = host.reconnaissance();
        if (reconnaissance != null) {
            reconnaissance.setSatellite(body, SatelliteState.NONE);
        }
        host.bodySpyShips().put(body, 0);
        host.updatePolitics(host.politics().claimBodyForFaction(body, owner, false));
        int population = 2_000 + random.nextWord(3_000);
        ColonyState colony = host.colonies().computeIfAbsent(body, _ -> ColonyState.unfounded(ColonyHazardState.NONE));
        colony.foundColony(population, 20, 3, 30.0);
        if (Factions.MORGRUL.equals(owner)) {
            host.updateForces(host.forces().replaceGarrison(body, sampleMorgrulGarrison(random, morgrulAttack2Done)));
        } else if (Factions.LISONIAN.equals(owner)) {
            host.updateForces(host.forces()
                    .replaceGarrison(
                            body,
                            sampleForeignGarrison(random, LISONIAN_COLONY_STORES_BASE, LISONIAN_COLONY_STORES_RANGE)));
        }
    }

    void claimBodyForPlayer(
            BodyRef body,
            Optional<SurfaceTerrain> watchedTerrain,
            int facilityLimit,
            Host host,
            SemanticRandom random) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(watchedTerrain, "watchedTerrain");
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(random, "random");
        clearBodyState(body, host);
        host.bodySpyShips().put(body, 0);
        host.updatePolitics(host.politics().claimBodyForPlayer(body, false));
        int population = 2_000 + random.nextWord(3_000);
        ColonyState colony = host.colonies().computeIfAbsent(body, _ -> ColonyState.unfounded(ColonyHazardState.NONE));
        colony.foundColony(population, 20, 3, 30.0);
        DefinitionCatalogue catalogue = Objects.requireNonNull(host.catalogue(), "catalogue");
        if (!catalogue.bodies().isEmpty()) {
            host.facilities()
                    .placeAutoFacility(
                            body, Facilities.COMMAND_CENTRE, catalogue, watchedTerrain, facilityLimit, random);
            int solarSats = host.totalSolarSats(body);
            host.updateForces(
                    host.facilities().balanceBody(body, catalogue, host.forces(), colony.population(), solarSats));
        }
        host.updateForces(
                host.forces().ensureLocalForceForBody(body, formatLocalForceName(host.resolveBodyDisplayName(body))));
    }

    void purgeJaanosianAndOccupyJade(boolean morgrulAttack2Done, Host host, SemanticRandom random) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(random, "random");
        if (host.politics().faction(Factions.JAANOSIAN).isPresent()) {
            List<BodyRef> heldBodies = host.politics().bodiesOwnedBy(Factions.JAANOSIAN);
            for (BodyRef body : heldBodies) {
                host.updateForces(host.forces().withoutGarrison(body));
                host.updateForces(host.forces().removeLocalForce(body));
                host.bodyDroids().put(body, 0);
                host.stores().clearBodyOres(body);
                host.facilities().purgeBody(body);
                ColonyState heldColony = host.colonies().get(body);
                if (heldColony != null) {
                    heldColony.destroyColonyLifetime();
                }
            }
            host.updatePolitics(host.politics().eliminateFaction(Factions.JAANOSIAN));
            host.updateForces(host.forces().clearForeignForces(Factions.JAANOSIAN));
        }

        if (host.politics().faction(Factions.MORGRUL).isPresent()) {
            host.updateForces(host.forces().withoutGarrison(Bodies.JADE));
            host.updateForces(host.forces().removeLocalForce(Bodies.JADE));
            host.bodyDroids().put(Bodies.JADE, 0);
            host.bodySpyShips().put(Bodies.JADE, 0);
            host.stores().clearBodyOres(Bodies.JADE);
            host.facilities().purgeBody(Bodies.JADE);
            ReconnaissanceState reconnaissance = host.reconnaissance();
            if (reconnaissance != null) {
                reconnaissance.setSatellite(Bodies.JADE, SatelliteState.NONE);
            }
            host.updatePolitics(host.politics().claimBodyForFaction(Bodies.JADE, Factions.MORGRUL, false));
            int population = 2_000 + random.nextWord(3_000);
            ColonyState jadeColony =
                    host.colonies().computeIfAbsent(Bodies.JADE, _ -> ColonyState.unfounded(ColonyHazardState.NONE));
            jadeColony.foundColony(population, 20, 3, 30.0);
            host.updateForces(
                    host.forces().replaceGarrison(Bodies.JADE, sampleMorgrulGarrison(random, morgrulAttack2Done)));
        }
    }

    void annihilateAntares(boolean tradeRoutesEnabled, Host host, SemanticRandom random) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(random, "random");
        Forces initialForces = host.forces();
        if (tradeRoutesEnabled
                && initialForces != null
                && !initialForces.tradeRoutes().isEmpty()) {
            for (TradeRoute route : initialForces.tradeRoutes()) {
                PlayerFleet fleet = initialForces
                        .playerFleet(route.fleetId())
                        .map(OrderedEntityRegistry.Entry::value)
                        .orElse(null);
                if (fleet != null && !fleet.status().isTravelling() && Systems.ANTARES.equals(fleet.targetSystem())) {
                    int antaresIdx = firstAntaresStopIndex(route.stops());
                    BodyRef failedStop = antaresIdx >= 0 ? route.stops().get(antaresIdx) : route.currentTarget();
                    LocalisedText reason = antaresIdx >= 0
                            ? LocalisedText.of(
                                    TextKey.ROUTE_REASON_WAYPOINT_UNAVAILABLE, Map.of("stop", antaresIdx + 1))
                            : LocalisedText.of(TextKey.ROUTE_REASON_FLEET_LOST);
                    host.appendTradeRouteEndedLog(fleet.name(), failedStop, reason);
                }
            }
        }
        if (host.forces() != null) {
            host.updateForces(host.forces().annihilateSystem(Systems.ANTARES, Bodies.NEW_EARTH, random));
        }
        Politics politics = host.politics();
        if (politics != null) {
            for (Politics.Faction faction : politics.factions()) {
                if (faction.currentHome().isPresent()
                        && Systems.ANTARES.equals(faction.currentHome().get().system())) {
                    politics = politics.withoutCurrentHome(faction.id());
                }
            }
            host.updatePolitics(politics);
        }
        DefinitionCatalogue catalogue = Objects.requireNonNull(host.catalogue(), "catalogue");
        FacilityManager facilities = host.facilities();
        ReconnaissanceState reconnaissance = host.reconnaissance();
        for (BodyDefinition bodyDef : catalogue.bodies()) {
            BodyRef body = bodyDef.location();
            if (!Systems.ANTARES.equals(body.system())) {
                continue;
            }
            clearBodyState(body, host);
            if (facilities != null) {
                facilities.purgeBody(body);
            }
            if (host.forces() != null) {
                host.updateForces(host.forces().removeLocalForce(body));
            }
            host.bodySpyShips().put(body, 0);
            if (reconnaissance != null) {
                reconnaissance.setSatellite(body, SatelliteState.NONE);
            }
        }
        if (facilities != null) {
            for (ColonySetupTask task : facilities.starterTasks()) {
                if (Systems.ANTARES.equals(task.body().system())) {
                    facilities.removeStarterTasksForBody(task.body());
                }
            }
        }
        Forces postPurgeForces = host.forces();
        if (tradeRoutesEnabled
                && postPurgeForces != null
                && !postPurgeForces.tradeRoutes().isEmpty()) {
            for (TradeRoute route : List.copyOf(postPurgeForces.tradeRoutes())) {
                int antaresIdx = firstAntaresStopIndex(route.stops());
                if (antaresIdx < 0) {
                    continue;
                }
                String fleetName = host.forces()
                        .playerFleet(route.fleetId())
                        .map(entry -> entry.value().name())
                        .orElse("Trade");
                host.updateForces(host.forces().withoutTradeRoute(route.fleetId()));
                host.appendTradeRouteEndedLog(
                        fleetName,
                        route.stops().get(antaresIdx),
                        LocalisedText.of(TextKey.ROUTE_REASON_WAYPOINT_UNAVAILABLE, Map.of("stop", antaresIdx + 1)));
            }
        }
    }

    /**
     * Samples a Morgrul colony garrison across all eight {@link UnitClass} slots. When {@code !morgrulAttack2Done}, an
     * initial standard-base sample sequence is consumed before drawing the early-campaign garrison counts to preserve
     * the deterministic campaign RNG stream.
     */
    static UnitCounts sampleMorgrulGarrison(SemanticRandom random, boolean morgrulAttack2Done) {
        Objects.requireNonNull(random, "random");
        if (!morgrulAttack2Done) {
            sampleForeignGarrison(random, MORGRUL_COLONY_STORES_BASE, MORGRUL_COLONY_STORES_RANGE);
            return sampleForeignGarrison(random, MORGRUL_COLONY_STORES_EARLY_BASE, MORGRUL_COLONY_STORES_RANGE);
        }
        return sampleForeignGarrison(random, MORGRUL_COLONY_STORES_BASE, MORGRUL_COLONY_STORES_RANGE);
    }

    /** Samples one garrison vector in canonical {@link UnitClass} order from per-class base and range arrays. */
    static UnitCounts sampleForeignGarrison(SemanticRandom random, int[] base, int[] range) {
        Objects.requireNonNull(random, "random");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(range, "range");
        UnitClass[] classes = UnitClass.values();
        if (base.length != classes.length || range.length != classes.length) {
            throw new IllegalArgumentException("Expected " + classes.length + " base and range entries");
        }
        var map = UnmodifiableEnumMap.<UnitClass, Integer>builder(UnitClass.class);
        for (int k = 0; k < classes.length; k++) {
            map.put(classes[k], base[k] + random.nextWord(range[k]));
        }
        return new UnitCounts(map.build());
    }

    /** Normalises a body display name into a valid local defence force name within rename length limits. */
    static String formatLocalForceName(String rawDisplayName) {
        Objects.requireNonNull(rawDisplayName, "rawDisplayName");
        var clean = new StringBuilder();
        for (int i = 0; i < rawDisplayName.length(); i++) {
            char ch = rawDisplayName.charAt(i);
            if (PlayerFleet.isAllowedNameChar(ch)) {
                clean.append(ch);
            } else if (ch == '-' || ch == '_') {
                clean.append(' ');
            }
        }
        String base = clean.toString().trim();
        if (base.isEmpty()) {
            return "Planet forces";
        }
        String combined = base + " forces";
        if (combined.length() > PlayerFleet.MAX_RENAME_LENGTH) {
            combined = combined.substring(0, PlayerFleet.MAX_RENAME_LENGTH).trim();
        }
        return combined.isEmpty() ? "Planet forces" : combined;
    }

    private static int firstAntaresStopIndex(List<BodyRef> stops) {
        for (int i = 0; i < stops.size(); i++) {
            if (Systems.ANTARES.equals(stops.get(i).system())) {
                return i;
            }
        }
        return -1;
    }
}
