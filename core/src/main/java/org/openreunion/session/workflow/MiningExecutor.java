package org.openreunion.session.workflow;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.StandardCampaignKeys.Facilities;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.forces.BodyCapacityResolver;
import org.openreunion.forces.Forces;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.politics.Politics;
import org.openreunion.random.SemanticRandom;
import org.openreunion.stores.Stores;

/**
 * Executes post-Treasury mineral production cleanly against physical body locations, capacities, and storage alert
 * latches without selection-index or display substitution.
 */
public final class MiningExecutor {
    private static final OreKind[] DROID_ORES = {
        OreKind.ENERGON, OreKind.KREMIR, OreKind.LEPITIUM, OreKind.RAENIUM, OreKind.TEXON
    };

    private MiningExecutor() {}

    /** Ordered bodies that newly triggered a mineral storage-full transition alert during this hour. */
    public record MiningResult(List<BodyRef> alertedBodies) {
        public MiningResult {
            alertedBodies = List.copyOf(alertedBodies);
        }
    }

    /**
     * Runs Derrick ore-1 extraction in live facility record order followed by open-system parent-then-moons droid
     * extraction of ores 2–6.
     */
    public static MiningResult executeMiningPhase(
            DefinitionCatalogue catalogue,
            Map<SystemId, SystemKnowledge> systemKnowledge,
            Politics politics,
            Map<BodyRef, ColonyState> colonies,
            FacilityManager facilities,
            Forces forces,
            Stores stores,
            Map<BodyRef, Integer> bodyDroids,
            boolean stationExpansionEnabled,
            boolean storageAlertsEnabled,
            SemanticRandom random) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(systemKnowledge, "systemKnowledge");
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(colonies, "colonies");
        Objects.requireNonNull(facilities, "facilities");
        Objects.requireNonNull(forces, "forces");
        Objects.requireNonNull(stores, "stores");
        Objects.requireNonNull(bodyDroids, "bodyDroids");
        Objects.requireNonNull(random, "random");

        var alerted = new LinkedHashSet<BodyRef>();

        // Derrick extraction of Detoxin in facility creation order on each Derrick's actual body.
        for (OrderedEntityRegistry.Entry<FacilityInstallation> entry : facilities.entries()) {
            FacilityInstallation f = entry.value();
            if (!Facilities.DERRICK.equals(f.type())
                    || f.work().remaining() != 0
                    || !f.operation().powered()) {
                continue;
            }
            BodyRef body = f.site().body();
            long capacity = capacityForBody(
                    body, politics.isOwnedByPlayer(body), colonies, forces, bodyDroids, stationExpansionEnabled);
            int current = stores.oresOn(body).get(OreKind.DETOXIN);
            if (stores.alerts().evaluateProduction(body, OreKind.DETOXIN, current, capacity, storageAlertsEnabled)) {
                alerted.add(body);
            }
            if (current < capacity && random.nextWord(100) < 35) {
                int deposit = catalogue.bodyByRef(body).oreRichness().get(OreKind.DETOXIN);
                stores.addOreWrapped(body, OreKind.DETOXIN, deposit / 10);
            }
        }

        // Open-system parent-then-moons droid sweep for Energon through Texon.
        for (SystemDefinition system : catalogue.systems()) {
            if (!systemKnowledge
                    .getOrDefault(system.id(), SystemKnowledge.HIDDEN)
                    .isOpen()) {
                continue;
            }
            for (BodyRef.Planet planet : system.planets()) {
                mineDroidBody(
                        planet,
                        catalogue,
                        politics,
                        colonies,
                        forces,
                        stores,
                        bodyDroids,
                        stationExpansionEnabled,
                        storageAlertsEnabled,
                        random,
                        alerted);
                for (BodyRef moon : catalogue.moonsOf(planet)) {
                    mineDroidBody(
                            moon,
                            catalogue,
                            politics,
                            colonies,
                            forces,
                            stores,
                            bodyDroids,
                            stationExpansionEnabled,
                            storageAlertsEnabled,
                            random,
                            alerted);
                }
            }
        }

        return new MiningResult(new ArrayList<>(alerted));
    }

    private static void mineDroidBody(
            BodyRef body,
            DefinitionCatalogue catalogue,
            Politics politics,
            Map<BodyRef, ColonyState> colonies,
            Forces forces,
            Stores stores,
            Map<BodyRef, Integer> bodyDroids,
            boolean stationExpansionEnabled,
            boolean storageAlertsEnabled,
            SemanticRandom random,
            LinkedHashSet<BodyRef> alerted) {
        if (!politics.isOwnedByPlayer(body)) {
            return;
        }
        ColonyState colony = colonies.get(body);
        boolean foundedColony = colony != null && colony.founded();
        int droids = bodyDroids.getOrDefault(body, 0);
        if (!foundedColony && droids == 0) {
            return;
        }

        long capacity = capacityForBody(body, true, colonies, forces, bodyDroids, stationExpansionEnabled);
        OreAmounts deposits = catalogue.bodyByRef(body).oreRichness();
        boolean everyHour = foundedColony || stationExpansionEnabled;

        for (OreKind ore : DROID_ORES) {
            int stock = stores.oresOn(body).get(ore);
            int deposit = deposits.get(ore);
            if (droids != 0
                    && deposit != 0
                    && stores.alerts().evaluateProduction(body, ore, stock, capacity, storageAlertsEnabled)) {
                alerted.add(body);
            }
            if (stock < capacity && (everyHour || random.nextWord(100) < 30)) {
                short signedProduct = (short) (deposit * droids);
                int yield = signedProduct / 10;
                stores.addOreWrapped(body, ore, yield);
            }
        }
    }

    private static long capacityForBody(
            BodyRef body,
            boolean ownedByPlayer,
            Map<BodyRef, ColonyState> colonies,
            Forces forces,
            Map<BodyRef, Integer> bodyDroids,
            boolean stationExpansionEnabled) {
        ColonyState colony = colonies.get(body);
        boolean founded = colony != null && colony.founded();
        boolean pendingFounding = colony != null && colony.foundingPending();
        int droids = bodyDroids.getOrDefault(body, 0);
        return BodyCapacityResolver.resolveCapacityTonnes(
                body, forces, ownedByPlayer, founded, pendingFounding, droids, stationExpansionEnabled);
    }
}
