package org.openreunion.testing;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.BodyCapacityResolver;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.OpeningRecords.Deployment;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.politics.Politics;

/**
 * Read-only strategic snapshot query helpers shared across {@code :core} session and workflow tests.
 *
 * <p>Accepts canonical {@code String} IDs and {@code org.openreunion.model} enums so callers inside
 * {@code org.openreunion.session} stay compliant with {@code import-control.xml}.
 */
public final class CampaignSnapshotInspector {
    private static final List<UnitClass> SPACE_CLASSES =
            List.of(UnitClass.HUNTER, UnitClass.STARFIGHTER, UnitClass.DESTROYER, UnitClass.CRUISER);
    private static final List<UnitClass> GROUND_CLASSES =
            List.of(UnitClass.TROOPER, UnitClass.BATTLE_TANK, UnitClass.AIRCRAFT, UnitClass.MISSILE_LAUNCHER);

    private CampaignSnapshotInspector() {}

    public static Optional<String> foreignOwnerId(CampaignSnapshot snapshot, String bodyKey) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        return holdingOf(snapshot, body)
                .filter(h -> h.owner() instanceof Politics.Foreign)
                .map(h -> ((Politics.Foreign) h.owner()).faction().value());
    }

    public static boolean isOwnedByPlayer(CampaignSnapshot snapshot, String bodyKey) {
        return snapshot.strategic().politics().isOwnedByPlayer(BodyRef.parseTaggedKey(bodyKey));
    }

    public static boolean isBodyOwned(CampaignSnapshot snapshot, String bodyKey) {
        return holdingOf(snapshot, BodyRef.parseTaggedKey(bodyKey)).isPresent();
    }

    public static boolean isBodyPrincipal(CampaignSnapshot snapshot, String bodyKey) {
        return holdingOf(snapshot, BodyRef.parseTaggedKey(bodyKey))
                .map(Politics.Holding::principal)
                .orElse(false);
    }

    public static boolean isFactionAlive(CampaignSnapshot snapshot, String factionId) {
        return findFaction(snapshot, factionId).map(Politics.Faction::alive).orElse(false);
    }

    public static FactionRelation relationOf(CampaignSnapshot snapshot, String factionId) {
        return findFaction(snapshot, factionId).map(Politics.Faction::relation).orElse(FactionRelation.ELIMINATED);
    }

    public static IntelligenceReportLevel factionReportLevel(CampaignSnapshot snapshot, String factionId) {
        return findFaction(snapshot, factionId)
                .map(Politics.Faction::intelligenceReportLevel)
                .orElse(IntelligenceReportLevel.NONE);
    }

    public static Map<UnitClass, Integer> garrisonSpaceCounts(CampaignSnapshot snapshot, String bodyKey) {
        return garrisonCounts(snapshot, bodyKey, SPACE_CLASSES);
    }

    public static Map<UnitClass, Integer> garrisonGroundCounts(CampaignSnapshot snapshot, String bodyKey) {
        return garrisonCounts(snapshot, bodyKey, GROUND_CLASSES);
    }

    public static int garrisonTroopers(CampaignSnapshot snapshot, String bodyKey) {
        return garrisonCounts(snapshot, bodyKey, GROUND_CLASSES).getOrDefault(UnitClass.TROOPER, 0);
    }

    public static boolean hasLocalForce(CampaignSnapshot snapshot, String bodyKey) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        return snapshot.strategic().forces().localForces().stream()
                .anyMatch(e -> e.value().body().equals(body));
    }

    public static int localTroopers(CampaignSnapshot snapshot, String bodyKey) {
        return findLocalForce(snapshot, bodyKey)
                .map(lf -> lf.units().counts().getOrDefault(UnitClass.TROOPER, 0))
                .orElse(0);
    }

    public static int localForceCapacityThousands(CampaignSnapshot snapshot, String bodyKey) {
        return findLocalForce(snapshot, bodyKey)
                .map(LocalForce::capacityThousands)
                .orElse(0);
    }

    public static int localTrooperWeaponSlot(CampaignSnapshot snapshot, String bodyKey, int slotIndex) {
        return findLocalForce(snapshot, bodyKey)
                .map(lf -> lf.weapons()
                        .weapons()
                        .getOrDefault(UnitClass.TROOPER, List.of(0, 0, 0, 0))
                        .get(slotIndex))
                .orElse(0);
    }

    public static ForeignForceActivity foreignForceActivity(
            CampaignSnapshot snapshot, String factionId, long sequence) {
        return findForeignForce(snapshot, factionId, sequence)
                .map(ForeignForce::activity)
                .orElseThrow(() -> new AssertionError("Missing foreign force " + factionId + ":" + sequence));
    }

    public static Optional<String> foreignForceLocationId(CampaignSnapshot snapshot, String factionId, long sequence) {
        return findForeignForce(snapshot, factionId, sequence)
                .flatMap(ForeignForce::location)
                .map(BodyRef::taggedKey);
    }

    public static int foreignForceHunters(CampaignSnapshot snapshot, String factionId, long sequence) {
        return findForeignForce(snapshot, factionId, sequence)
                .map(ff -> ff.units().counts().getOrDefault(UnitClass.HUNTER, 0))
                .orElse(0);
    }

    public static Map<UnitClass, Integer> foreignSpaceCounts(
            CampaignSnapshot snapshot, String factionId, long sequence) {
        return foreignCounts(snapshot, factionId, sequence, SPACE_CLASSES);
    }

    public static Map<UnitClass, Integer> foreignGroundCounts(
            CampaignSnapshot snapshot, String factionId, long sequence) {
        return foreignCounts(snapshot, factionId, sequence, GROUND_CLASSES);
    }

    public static long activeForeignForceCount(CampaignSnapshot snapshot, String factionId) {
        return snapshot.strategic().forces().foreignForces().stream()
                .filter(e ->
                        factionId.equals(e.id().ownerScope()) && e.value().activity() != ForeignForceActivity.DORMANT)
                .count();
    }

    public static long activeForeignForceCountAt(CampaignSnapshot snapshot, String factionId, String bodyKey) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        return snapshot.strategic().forces().foreignForces().stream()
                .filter(e -> factionId.equals(e.id().ownerScope())
                        && e.value().activity() != ForeignForceActivity.DORMANT
                        && e.value().location().map(body::equals).orElse(false))
                .count();
    }

    public static int ideaHoursOf(CampaignSnapshot snapshot, String inventionId) {
        var target = new InventionId(inventionId);
        return snapshot.inventions().stream()
                .filter(e -> e.id().equals(target))
                .mapToInt(CampaignSnapshot.InventionEntry::ideaHours)
                .findFirst()
                .orElse(-1);
    }

    public static ResearchKnowledge inventionKnowledge(CampaignSnapshot snapshot, String inventionId) {
        var target = new InventionId(inventionId);
        return snapshot.inventions().stream()
                .filter(e -> e.id().equals(target))
                .map(CampaignSnapshot.InventionEntry::knowledge)
                .findFirst()
                .orElse(ResearchKnowledge.UNKNOWN);
    }

    public static boolean hasFacility(CampaignSnapshot snapshot, String bodyKey, String facilityTypeId) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        var type = new FacilityTypeId(facilityTypeId);
        return snapshot.facilities().stream()
                .anyMatch(fe -> fe.installation().site().body().equals(body)
                        && fe.installation().type().equals(type));
    }

    public static Map<String, SatelliteState> bodySatellites(CampaignSnapshot snapshot) {
        var out = new LinkedHashMap<String, SatelliteState>();
        for (Deployment d : snapshot.strategic().records().deployments()) {
            if (d.satellite() != SatelliteState.NONE) {
                out.put(d.body(), d.satellite());
            }
        }
        return out;
    }

    public static Map<String, Integer> bodySpyShips(CampaignSnapshot snapshot) {
        var out = new LinkedHashMap<String, Integer>();
        for (Deployment d : snapshot.strategic().records().deployments()) {
            if (d.spyShips() > 0) {
                out.put(d.body(), d.spyShips());
            }
        }
        return out;
    }

    public static int localAvailability(CampaignSnapshot snapshot, LocalActor actor) {
        return snapshot.strategic()
                .records()
                .localAvailability()
                .getOrDefault(Objects.requireNonNull(actor, "actor"), 0);
    }

    public static long resolveBodyCapacityTonnes(
            CampaignSnapshot snapshot, String bodyId, boolean moreMinerStationsEnabled) {
        BodyRef body = BodyRef.parseTaggedKey(bodyId);
        boolean owned = snapshot.strategic().politics().isOwnedByPlayer(body);
        OpeningRecords records = snapshot.strategic().records();
        boolean founded = records.colonies().stream()
                .filter(c -> body.toBodyId().value().equals(c.body()))
                .findFirst()
                .map(OpeningRecords.Colony::founded)
                .orElse(false);
        boolean pending = snapshot.strategic().economy().colonyDetails().stream()
                .filter(d -> body.equals(d.body()))
                .findFirst()
                .map(RetainedEconomyState.ColonyDetail::foundingPending)
                .orElse(false);
        int droids = records.deployments().stream()
                .filter(d -> body.toBodyId().value().equals(d.body()))
                .findFirst()
                .map(OpeningRecords.Deployment::droids)
                .orElse(0);
        return BodyCapacityResolver.resolveCapacityTonnes(
                body, snapshot.strategic().forces(), owned, founded, pending, droids, moreMinerStationsEnabled);
    }

    private static Optional<Politics.Holding> holdingOf(CampaignSnapshot snapshot, BodyRef body) {
        return snapshot.strategic().politics().ownership().stream()
                .filter(h -> h.body().equals(body))
                .findFirst();
    }

    private static Optional<Politics.Faction> findFaction(CampaignSnapshot snapshot, String factionId) {
        return snapshot.strategic().politics().faction(new FactionId(factionId));
    }

    private static Optional<LocalForce> findLocalForce(CampaignSnapshot snapshot, String bodyKey) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        return snapshot.strategic().forces().localForces().stream()
                .filter(e -> e.value().body().equals(body))
                .map(e -> e.value())
                .findFirst();
    }

    private static Optional<ForeignForce> findForeignForce(CampaignSnapshot snapshot, String factionId, long sequence) {
        return snapshot.strategic().forces().foreignForces().stream()
                .filter(e -> factionId.equals(e.id().ownerScope()) && e.id().sequence() == sequence)
                .map(e -> e.value())
                .findFirst();
    }

    private static Map<UnitClass, Integer> garrisonCounts(
            CampaignSnapshot snapshot, String bodyKey, List<UnitClass> classes) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        var out = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass uc : classes) {
            out.put(uc, 0);
        }
        for (Garrison g : snapshot.strategic().forces().garrisons()) {
            if (g.body().equals(body)) {
                for (UnitClass uc : classes) {
                    out.put(uc, g.units().counts().getOrDefault(uc, 0));
                }
                break;
            }
        }
        return UnmodifiableEnumMap.copyOf(UnitClass.class, out);
    }

    private static Map<UnitClass, Integer> foreignCounts(
            CampaignSnapshot snapshot, String factionId, long sequence, List<UnitClass> classes) {
        var out = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass uc : classes) {
            out.put(uc, 0);
        }
        findForeignForce(snapshot, factionId, sequence).ifPresent(ff -> {
            for (UnitClass uc : classes) {
                out.put(uc, ff.units().counts().getOrDefault(uc, 0));
            }
        });
        return UnmodifiableEnumMap.copyOf(UnitClass.class, out);
    }
}
