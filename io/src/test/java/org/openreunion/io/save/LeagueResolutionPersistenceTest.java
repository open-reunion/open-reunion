package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityInstallation.Operation;
import org.openreunion.facilities.FacilityInstallation.Site;
import org.openreunion.facilities.FacilityInstallation.Work;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.OpeningRecords.Colony;
import org.openreunion.persistence.OpeningRecords.Deployment;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.ColonyDetail;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class LeagueResolutionPersistenceTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId ANTARES = new SystemId("antares");
    private static final SystemId ORIONIS = new SystemId("orionis");
    private static final SystemId LYRAE = new SystemId("lyrae");
    private static final SystemId RIGEL = new SystemId("rigel");

    private static final BodyRef AMNESTY_P5 = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef ORIONIS_3 = BodyRef.planet(ORIONIS, 3);
    private static final BodyRef LYRAE_3 = BodyRef.planet(LYRAE, 3);
    private static final BodyRef LYRAE_5 = BodyRef.planet(LYRAE, 5);
    private static final BodyRef LYRAE_7 = BodyRef.planet(LYRAE, 7);

    private static final FactionId LISONIAN = new FactionId("lisonian");
    private static final FactionId UNDORLING = new FactionId("undorling");
    private static final FactionId HIRACHI = new FactionId("hirachi");
    private static final FactionId DRUEDIAN = new FactionId("druedian");
    private static final InventionId CRUISER = new InventionId("cruiser");

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips pre-assault Stage 5 and settled Stage 6 League resolution states under closed RULE_SET_REVISION 1")
    void roundTripsPreAssaultAndPostResolutionStage6ClosedSchemaSnapshots() {
        CampaignSnapshot preAssault = buildPreAssaultSnapshot();
        byte[] preBytes = NativeSaveCodec.encode(SaveKind.MANUAL, preAssault);
        CampaignSnapshot decodedPre =
                NativeSaveCodec.decode(preBytes, CATALOGUE).snapshot();
        assertThat(decodedPre).isEqualTo(preAssault);
        assertThat(decodedPre.ruleSetRevision()).isEqualTo(1);
        assertThat(decodedPre.storyGrade()).isEqualTo(5);
        assertThat(decodedPre.universe().systems()).containsEntry(RIGEL, SystemKnowledge.HIDDEN);
        assertThat(findCruiserInvention(decodedPre).knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(decodedPre
                        .strategic()
                        .politics()
                        .faction(UNDORLING)
                        .orElseThrow()
                        .alive())
                .isTrue();
        assertThat(decodedPre
                        .strategic()
                        .politics()
                        .faction(UNDORLING)
                        .orElseThrow()
                        .relation())
                .isEqualTo(FactionRelation.ALLIED);

        CampaignSnapshot postResolution = buildPostResolutionSnapshot(true, ResearchKnowledge.DONE, 0, 0);
        byte[] postBytes = NativeSaveCodec.encode(SaveKind.MANUAL, postResolution);
        CampaignSnapshot decodedPost =
                NativeSaveCodec.decode(postBytes, CATALOGUE).snapshot();
        assertThat(decodedPost).isEqualTo(postResolution);
        assertThat(decodedPost.ruleSetRevision()).isEqualTo(1);
        assertThat(decodedPost.storyGrade()).isEqualTo(6);
        assertThat(decodedPost.activeScreen()).isEqualTo("COMMAND_ROOM");
        assertThat(decodedPost.continuation()).isEqualTo(ContinuationKind.AWAITING_INPUT);
        assertThat(decodedPost.universe().systems()).containsEntry(RIGEL, SystemKnowledge.DISCOVERED);
        assertThat(findCruiserInvention(decodedPost).knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(decodedPost.strategic().records().researchWork()).containsEntry("cruiser", 0);
        assertThat(decodedPost.strategic().records().items().getOrDefault("cruiser", 0))
                .isZero();

        Politics postPolitics = decodedPost.strategic().politics();
        for (FactionId dead : List.of(LISONIAN, HIRACHI, DRUEDIAN)) {
            Politics.Faction f = postPolitics.faction(dead).orElseThrow();
            assertThat(f.alive()).isFalse();
            assertThat(f.relation()).isEqualTo(FactionRelation.ELIMINATED);
            assertThat(f.currentHome()).isEmpty();
        }
        Politics.Faction undorlings = postPolitics.faction(UNDORLING).orElseThrow();
        assertThat(undorlings.alive()).isTrue();
        assertThat(undorlings.relation()).isEqualTo(FactionRelation.ALLIED);
        assertThat(undorlings.currentHome()).contains(LYRAE_3);
        assertThat(postPolitics.isOwnedByPlayer(LYRAE_7)).isTrue();
        assertThat(decodedPost.strategic().forces().foreignForce(UNDORLING, 1)).isPresent();
    }

    @Test
    @DisplayName(
            "NativeSaveCodec preserves dead/allied historical Undorlings and occupied ANALYSING Cruiser work and stock")
    void roundTripsDeadAlliedHistoricalSubjectAndOccupiedCruiserState() {
        CampaignSnapshot deadAlliedSnap = buildPostResolutionSnapshot(false, ResearchKnowledge.DONE, 0, 0);
        byte[] deadBytes = NativeSaveCodec.encode(SaveKind.MANUAL, deadAlliedSnap);
        CampaignSnapshot decodedDead =
                NativeSaveCodec.decode(deadBytes, CATALOGUE).snapshot();
        assertThat(decodedDead).isEqualTo(deadAlliedSnap);
        Politics.Faction deadAllied =
                decodedDead.strategic().politics().faction(UNDORLING).orElseThrow();
        assertThat(deadAllied.alive()).isFalse();
        assertThat(deadAllied.relation()).isEqualTo(FactionRelation.ALLIED);
        assertThat(deadAllied.currentHome()).isEmpty();

        CampaignSnapshot occupiedCruiserSnap = buildPostResolutionSnapshot(true, ResearchKnowledge.ANALYSING, 4_200, 1);
        byte[] occupiedBytes = NativeSaveCodec.encode(SaveKind.MANUAL, occupiedCruiserSnap);
        CampaignSnapshot decodedOccupied =
                NativeSaveCodec.decode(occupiedBytes, CATALOGUE).snapshot();
        assertThat(decodedOccupied).isEqualTo(occupiedCruiserSnap);
        assertThat(findCruiserInvention(decodedOccupied).knowledge()).isEqualTo(ResearchKnowledge.ANALYSING);
        assertThat(decodedOccupied.strategic().records().researchWork()).containsEntry("cruiser", 4_200);
        assertThat(decodedOccupied.strategic().records().items()).containsEntry("cruiser", 1);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec rejects malformed Stage 6 saves, unsupported transient scene continuations, and missing story fields")
    void rejectsMalformedStage6SavesAndUnsupportedTransientScreens() {
        CampaignSnapshot valid = buildPostResolutionSnapshot(true, ResearchKnowledge.DONE, 0, 0);
        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, valid);

        for (Mutation invalidMutation : List.of(
                new Mutation("\"grade\":6", "\"grade\":-1"),
                new Mutation("\"grade\":6,", ""),
                new Mutation("\"rigel\":\"discovered\"", "\"rigel\":null"),
                new Mutation("\"screen\":\"command-room\"", "\"screen\":\"alien-scene\""),
                new Mutation("\"screen\":\"command-room\"", "\"screen\":\"ground-combat-result\""))) {
            byte[] corrupted = rechecksum(encoded, invalidMutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(corrupted, CATALOGUE))
                    .as("Reject invalid mutation %s", invalidMutation.to())
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    private static CampaignSnapshot buildPreAssaultSnapshot() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var sysKnow = new LinkedHashMap<>(seed.universe().systems());
        sysKnow.put(ANTARES, SystemKnowledge.EXPLORED);
        sysKnow.put(ORIONIS, SystemKnowledge.EXPLORED);
        sysKnow.put(LYRAE, SystemKnowledge.EXPLORED);
        sysKnow.put(RIGEL, SystemKnowledge.HIDDEN);
        var universe = new UniverseKnowledge(
                seed.universe().names(),
                sysKnow,
                seed.universe().planets(),
                seed.universe().bodies());

        Politics pol = cleanAntaresPolitics(seed.politics()
                .eliminateFaction(DRUEDIAN)
                .eliminateFaction(HIRACHI)
                .withRelation(LISONIAN, FactionRelation.HOSTILE)
                .withRelation(UNDORLING, FactionRelation.ALLIED)
                .claimBodyForPlayer(ORIONIS_3, false)
                .claimBodyForPlayer(LYRAE_5, false));

        Forces forces = stripNonForeignGarrisons(
                seed.forces()
                        .instantiate(seed.politics().factions().stream()
                                .map(Politics.Faction::id)
                                .toList())
                        .annihilateSystem(ANTARES, AMNESTY_P5, new DrawTapeRandom(List.of()))
                        .clearForeignForces(DRUEDIAN)
                        .clearForeignForces(HIRACHI),
                pol);

        return snapshotFrom(seed, universe, pol, forces, 5, ResearchKnowledge.UNKNOWN, 11_000, 0);
    }

    private static CampaignSnapshot buildPostResolutionSnapshot(
            boolean undorlingAlive, ResearchKnowledge cruiserKnowledge, int cruiserWork, int cruiserStock) {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var sysKnow = new LinkedHashMap<>(seed.universe().systems());
        sysKnow.put(ANTARES, SystemKnowledge.EXPLORED);
        sysKnow.put(ORIONIS, SystemKnowledge.EXPLORED);
        sysKnow.put(LYRAE, SystemKnowledge.EXPLORED);
        sysKnow.put(RIGEL, SystemKnowledge.DISCOVERED);
        var universe = new UniverseKnowledge(
                seed.universe().names(),
                sysKnow,
                seed.universe().planets(),
                seed.universe().bodies());

        Politics pol = cleanAntaresPolitics(seed.politics()
                .eliminateFaction(DRUEDIAN)
                .eliminateFaction(HIRACHI)
                .eliminateFaction(LISONIAN)
                .claimBodyForPlayer(ORIONIS_3, false)
                .claimBodyForPlayer(LYRAE_5, false)
                .claimBodyForPlayer(LYRAE_7, false));
        if (undorlingAlive) {
            pol = pol.withRelation(UNDORLING, FactionRelation.ALLIED);
        } else {
            pol = pol.eliminateFaction(UNDORLING)
                    .withRelation(UNDORLING, FactionRelation.ALLIED)
                    .claimBodyForPlayer(LYRAE_3, false);
        }

        Forces forces = stripNonForeignGarrisons(
                seed.forces()
                        .instantiate(seed.politics().factions().stream()
                                .map(Politics.Faction::id)
                                .toList())
                        .annihilateSystem(ANTARES, AMNESTY_P5, new DrawTapeRandom(List.of()))
                        .clearForeignForces(DRUEDIAN)
                        .clearForeignForces(HIRACHI)
                        .clearForeignForces(LISONIAN),
                pol);
        if (!undorlingAlive) {
            forces = stripNonForeignGarrisons(forces.clearForeignForces(UNDORLING), pol);
        } else {
            var remaining = new EnumMap<UnitClass, Integer>(UnitClass.class);
            for (UnitClass uc : UnitClass.values()) {
                remaining.put(uc, uc == UnitClass.HUNTER ? 3 : 0);
            }
            List<Entry<ForeignForce>> updatedForeigns = new ArrayList<>();
            for (Entry<ForeignForce> entry : forces.foreignForces()) {
                if (UNDORLING.value().equals(entry.id().ownerScope())
                        && entry.id().sequence() == 1L) {
                    updatedForeigns.add(new Entry<>(
                            entry.id(),
                            new ForeignForce(
                                    Optional.of(LYRAE_3),
                                    ForeignForceMission.ASSAULT,
                                    ForeignForceActivity.STATIONED,
                                    ForeignForceMission.NONE,
                                    0,
                                    0,
                                    new UnitCounts(remaining))));
                } else {
                    updatedForeigns.add(entry);
                }
            }
            forces = new Forces(
                    forces.localForces(),
                    forces.garrisons(),
                    updatedForeigns,
                    forces.playerFleets(),
                    forces.localAllocator(),
                    forces.foreignAllocators(),
                    forces.playerFleetAllocator(),
                    forces.fleetAccess(),
                    forces.groupKindPermissions(),
                    forces.pendingLaunch(),
                    forces.tradeRoutes());
        }

        return snapshotFrom(seed, universe, pol, forces, 6, cruiserKnowledge, cruiserWork, cruiserStock);
    }

    private static Politics cleanAntaresPolitics(Politics politics) {
        Politics next = politics;
        for (Politics.Holding holding : politics.ownership()) {
            if (ANTARES.equals(holding.body().system())) {
                next = next.withoutHolding(holding.body());
            }
        }
        for (Politics.Faction faction : politics.factions()) {
            if (faction.currentHome().isPresent()
                    && ANTARES.equals(faction.currentHome().get().system())) {
                next = next.withoutCurrentHome(faction.id());
            }
        }
        return next;
    }

    private static Forces stripNonForeignGarrisons(Forces forces, Politics politics) {
        Forces updated = forces;
        for (var garrison : forces.garrisons()) {
            if (!(politics.ownerOf(garrison.body()).orElse(null) instanceof Politics.Foreign)) {
                updated = updated.withoutGarrison(garrison.body());
            }
        }
        return updated;
    }

    private static CampaignSnapshot snapshotFrom(
            NewGameSeed seed,
            UniverseKnowledge universe,
            Politics politics,
            Forces forces,
            int storyGrade,
            ResearchKnowledge cruiserKnowledge,
            int cruiserWork,
            int cruiserStock) {
        var homeFacility = List.of(new FacilityEntry(
                1L,
                new FacilityInstallation(
                        new FacilityTypeId("command-centre"),
                        new Site(AMNESTY_P5, 1, 1),
                        new Work(0, 10),
                        new Operation(true, 900, 25, 0))));
        var inventions = new ArrayList<InventionEntry>(CATALOGUE.inventions().size());
        var work = new LinkedHashMap<String, Integer>(seed.records().researchWork());
        for (var inv : CATALOGUE.inventions()) {
            if (CRUISER.equals(inv.id())) {
                inventions.add(new InventionEntry(inv.id(), cruiserKnowledge, -1));
                work.put(inv.id().value(), cruiserWork);
            } else {
                inventions.add(new InventionEntry(inv.id(), ResearchKnowledge.DONE, -1));
                work.put(inv.id().value(), 0);
            }
        }
        var items = new LinkedHashMap<String, Integer>(seed.records().items());
        if (cruiserStock > 0) {
            items.put("cruiser", cruiserStock);
        } else {
            items.remove("cruiser");
        }
        var cleanedColonies = seed.records().colonies().stream()
                .map(c -> c.body().startsWith("antares.")
                        ? new Colony(c.body(), false, 0, 0, 0, "0000000000000000", c.hazard(), 0)
                        : c)
                .toList();
        var cleanedDeployments = seed.records().deployments().stream()
                .map(d -> d.body().startsWith("antares.") ? new Deployment(d.body(), 0, 0, SatelliteState.NONE, 0) : d)
                .toList();
        var records = new OpeningRecords(
                cleanedColonies,
                cleanedDeployments,
                seed.records().retainedConstructionPower(),
                seed.records().candidateMemory(),
                work,
                seed.records().queue(),
                seed.records().pieceWork(),
                items,
                seed.records().localAvailability());
        var clocks = StoryClockState.builder()
                .morgrulBeaten(true)
                .antaresDestroyed(true)
                .leagueFirstAttackDone(true)
                .build();
        RetainedEconomyState baseEco = RetainedEconomyState.empty();
        RetainedEconomyState eco = new RetainedEconomyState(
                baseEco.treasuryCarry(),
                Map.of(),
                List.of(),
                List.<ColonyDetail>of(),
                baseEco.personnel(),
                baseEco.spaceLocal(),
                Optional.empty(),
                AMNESTY_P5,
                "",
                false,
                0,
                List.of(),
                List.of(),
                FleetListMode.LOCAL,
                "",
                "",
                clocks,
                new SettledInteraction.None(),
                "lyrae",
                List.of());

        return new CampaignSnapshot(
                UUID.randomUUID().toString(),
                12L,
                "hero-1",
                ImprovementSelections.allOff(),
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                CATALOGUE.catalogueSetId(),
                CATALOGUE.semanticFingerprint(),
                new GameDate(2929, 6, 10, 4),
                0,
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                Context.RUNNING,
                "COMMAND_ROOM",
                250_000L,
                new OreAmounts(100, 100, 100, 100, 100, 100),
                100,
                storyGrade,
                6123,
                1420,
                universe,
                homeFacility,
                1L,
                inventions,
                1L,
                new StrategicState(politics, forces, records, eco));
    }

    private static InventionEntry findCruiserInvention(CampaignSnapshot snap) {
        return snap.inventions().stream()
                .filter(e -> CRUISER.equals(e.id()))
                .findFirst()
                .orElseThrow();
    }

    private record Mutation(String from, String to) {}

    private static byte[] rechecksum(byte[] original, Mutation... mutations) {
        String changed = new String(original, StandardCharsets.UTF_8);
        for (Mutation mutation : mutations) {
            assertThat(changed).contains(mutation.from());
            changed = changed.replace(mutation.from(), mutation.to());
        }
        var envelope = StrictJson.parseObject(changed, JsonBudget.NATIVE_SAVE, NullPolicy.ALLOW_FIELD_NULLS);
        return changed.replace(envelope.requireString("sha256"), envelope.canonicalSha256Excluding("sha256"))
                .getBytes(StandardCharsets.UTF_8);
    }
}
