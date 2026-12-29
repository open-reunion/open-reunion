package org.openreunion.initialisation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.colonies.ColonyCivilSimulator;
import org.openreunion.colonies.ColonyState;
import org.openreunion.colonies.ReconnaissanceState;
import org.openreunion.colonies.ReconnaissanceState.BodyReconRecord;
import org.openreunion.colonies.ReconnaissanceState.DateSamples;
import org.openreunion.colonies.ReconnaissanceState.ForeignAdmission;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.DefinitionKey.SurfaceProfileId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.MapBinding;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.DemolitionOutcome;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.facilities.FacilityPlacementContext;
import org.openreunion.facilities.PlacementOutcome;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.space.SpaceBattleBooker;
import org.openreunion.forces.space.SpaceBattleResult;
import org.openreunion.forces.space.SpaceCombatSimulator;
import org.openreunion.forces.space.SpaceEncounterCollector;
import org.openreunion.forces.space.SpaceEncounterRoster;
import org.openreunion.forces.space.SpaceEncounterRoster.SourceRef;
import org.openreunion.model.BattleSide;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.OpeningRecords.CandidateMemory;
import org.openreunion.persistence.OpeningRecords.Colony;
import org.openreunion.persistence.OpeningRecords.Deployment;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.random.Rational;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.StochasticSampler;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.stores.Stores;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.CoreForceBuilders;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.treasury.Treasury;

/**
 * Shared fixture builders and direct domain/engine boundary probes for behavioural profile matrix and unconditional
 * rule verification without introducing external media dependencies.
 */
public final class ProfileMatrixDomainProbes {
    public static final String HOME_ID = "amnesty.p5";
    public static final String JADE_ID = "amnesty.p7";
    public static final String JADE_MOON_ID = "amnesty.p7.m1";
    public static final String COLONISED_MOON_ID = "amnesty.p3.m1";
    public static final String STATION_MOON_ID = "amnesty.p2.m1";
    public static final String PHOENIX_1_ID = "phoenix.p1";
    public static final String PHOENIX_2_ID = "phoenix.p2";
    public static final String PHOENIX_5_ID = "phoenix.p5";
    public static final String MIRACH_BODY_ID = "mirach.p3";
    public static final String ANTARES_4_ID = "antares.p4";
    public static final String EARTH_ID = "sun.p3";

    private static final BodyRef HOME = BodyRef.parseTaggedKey(HOME_ID);
    private static final BodyRef JADE = BodyRef.parseTaggedKey(JADE_ID);
    private static final BodyRef JADE_MOON = BodyRef.parseTaggedKey(JADE_MOON_ID);
    private static final BodyRef COLONISED_MOON = BodyRef.parseTaggedKey(COLONISED_MOON_ID);
    private static final BodyRef STATION_MOON = BodyRef.parseTaggedKey(STATION_MOON_ID);
    private static final BodyRef PHOENIX_5 = BodyRef.parseTaggedKey(PHOENIX_5_ID);
    private static final BodyRef MIRACH_BODY = BodyRef.parseTaggedKey(MIRACH_BODY_ID);

    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId MORGRUL = new FactionId("morgrul");

    private static final FacilityTypeId COMMAND_CENTRE = new FacilityTypeId("command-centre");
    private static final FacilityTypeId NUCLEAR_GENERATOR = new FacilityTypeId("nuclear-generator");
    private static final FacilityTypeId WINDTRAP = new FacilityTypeId("windtrap");
    private static final FacilityTypeId FARM = new FacilityTypeId("farm");
    private static final FacilityTypeId HOUSING = new FacilityTypeId("housing");
    private static final FacilityTypeId HOSPITAL = new FacilityTypeId("hospital");
    private static final FacilityTypeId UNIVERSITY = new FacilityTypeId("university");
    private static final FacilityTypeId MINE = new FacilityTypeId("mine");
    private static final FacilityTypeId DERRICK = new FacilityTypeId("derrick");
    private static final FacilityTypeId MINER_STATION = new FacilityTypeId("miner-station");
    private static final FacilityTypeId ORE_DEPOT = new FacilityTypeId("ore-depot");

    private static final InventionId METEOR_DISINTEGRATOR = new InventionId("meteor-disintegrator");
    private static final OreAmounts RICH_DETOXIN = new OreAmounts(50, 20, 20, 20, 20, 20);
    private static final String MORALE_32_HEX = "4040000000000000";

    private ProfileMatrixDomainProbes() {}

    /** Builds a synthetic multi-system catalogue extending {@link CoreTestCatalogues#campaign()}. */
    public static DefinitionCatalogue defaultCatalogue() {
        var earthLike = new SurfaceProfileId("earth-like");
        return CoreTestCatalogues.override(CoreTestCatalogues.campaign())
                .withBody(BodyDefinition.builder()
                        .location(COLONISED_MOON)
                        .surfaceProfile(earthLike)
                        .mapBinding(MapBinding.ofSurface(1, 0))
                        .oreRichness(RICH_DETOXIN)
                        .build())
                .withBodyOreRichness(HOME_ID, RICH_DETOXIN)
                .withBodyOreRichness(MIRACH_BODY_ID, RICH_DETOXIN)
                .withFingerprint(CoreTestCatalogues.SYNTHETIC_FINGERPRINT)
                .build();
    }

    /** Creates a self-consistent opening {@link NewGameSeed} aligned to {@code catalogue}. */
    public static NewGameSeed standardSeed(DefinitionCatalogue catalogue) {
        CampaignSnapshot base = buildMatrixSnapshot(
                catalogue, ImprovementSelections.allOff(), "COMMAND_ROOM", 0, 1, COLONISED_MOON_ID, STATION_MOON_ID);
        return CoreTestCatalogues.seedFromSnapshot(catalogue, base);
    }

    /** Returns the colonisable detoxin moon identifier used by the matrix tests. */
    public static String pickDetoxinMoonId() {
        return COLONISED_MOON_ID;
    }

    /** Returns the uncolonised moon identifier used by the miner-station scaling tests. */
    public static String pickMiningStationMoonId() {
        return STATION_MOON_ID;
    }

    /**
     * Builds an active late-campaign snapshot prepared for interactive matrix verification across construction limits,
     * Shift repeat placement, moon facilities &amp; derricks, multi-system mining, station storage scaling, cargo cap
     * transfer, university concurrent courses, fleet disbandment, spy reports, and automated trade routes.
     */
    public static CampaignSnapshot buildMatrixSnapshot(
            DefinitionCatalogue catalogue,
            ImprovementSelections improvements,
            String activeScreen,
            int targetFacilityCount,
            int finishedUniversitiesOnHome,
            String colonisedMoonId,
            String stationMoonId) {
        BodyRef colonisedMoon = BodyRef.parseTaggedKey(colonisedMoonId);
        BodyRef stationMoon = BodyRef.parseTaggedKey(stationMoonId);

        var sysKnowledge = new LinkedHashMap<SystemId, SystemKnowledge>();
        for (SystemDefinition sys : catalogue.systems()) {
            sysKnowledge.put(sys.id(), SystemKnowledge.EXPLORED);
        }
        var planetKnowledge = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        var bodyNames = new LinkedHashMap<BodyRef, String>();
        var bodyKnowledge = new ArrayList<BodyKnowledge>();
        var colonyMap = new LinkedHashMap<String, Colony>();
        for (BodyDefinition bodyDef : catalogue.bodies()) {
            BodyRef body = bodyDef.location();
            bodyNames.put(body, body.taggedKey());
            if (body instanceof BodyRef.Planet planet) {
                planetKnowledge.put(planet, PlanetKnowledge.EXPLORED);
            }
            boolean colonisable =
                    catalogue.surfaceProfile(bodyDef.surfaceProfile()).colonisable();
            bodyKnowledge.add(new BodyKnowledge(body, true, 40, colonisable));
            colonyMap.put(
                    body.taggedKey(),
                    new Colony(body.taggedKey(), false, 0, 0, 0, "0000000000000000", ColonyHazardState.NONE, 0));
        }
        for (String foundedId : List.of(HOME_ID, colonisedMoonId, MIRACH_BODY_ID)) {
            colonyMap.put(
                    foundedId, new Colony(foundedId, true, 1_500, 20, 3, MORALE_32_HEX, ColonyHazardState.NONE, 0));
        }

        Politics politics = buildMatrixPolitics(catalogue, colonisedMoon);
        var facilities = buildMatrixFacilities(colonisedMoon, finishedUniversitiesOnHome, targetFacilityCount);
        var inventions = new ArrayList<InventionEntry>(catalogue.inventions().size());
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionDefinition inv : catalogue.inventions()) {
            inventions.add(new InventionEntry(inv.id(), ResearchKnowledge.DONE, 0));
            researchWork.put(inv.id().value(), 0);
        }

        var stationShipSlot = FleetComposition.empty().withSlot(0, 3, new FleetUnitSlot(4, 0, 0, 0, 4));
        var simpleTradeSlot = FleetComposition.empty().withSlot(0, 1, new FleetUnitSlot(2, 0, 0, 0, 0));
        var carrierSlot = FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 2, 2, 0));
        var homeFreight = new FleetCargo(
                new OreAmounts(150_000, 10_000, 0, 0, 0, 0), Collections.nCopies(FleetCargo.ITEM_SLOT_COUNT, 0));

        var forces = new Forces(
                List.of(
                        localForceEntry(1L, HOME, "New Earth local"),
                        localForceEntry(2L, colonisedMoon, "Moon garrison"),
                        localForceEntry(3L, MIRACH_BODY, "Mirach garrison")),
                List.of(new Garrison(PHOENIX_5, CoreForceBuilders.unitCounts(Map.of(UnitClass.HUNTER, 8)))),
                List.of(),
                List.of(
                        fleetEntry(1L, "Freight Home", FleetKind.TRADE, HOME, stationShipSlot, homeFreight),
                        fleetEntry(
                                2L, "Station Rig", FleetKind.TRADE, stationMoon, stationShipSlot, FleetCargo.empty()),
                        fleetEntry(
                                3L,
                                "Disband Spare 1",
                                FleetKind.TRADE,
                                HOME,
                                FleetComposition.empty(),
                                FleetCargo.empty()),
                        fleetEntry(
                                4L,
                                "Disband Spare 2",
                                FleetKind.TRADE,
                                HOME,
                                FleetComposition.empty(),
                                FleetCargo.empty()),
                        fleetEntry(5L, "Convoy Alpha", FleetKind.TRADE, HOME, simpleTradeSlot, FleetCargo.empty()),
                        new Entry<>(
                                EntityId.of(EntityKind.PLAYER_FLEET, 6L),
                                new PlayerFleet(
                                        "Spy Carrier",
                                        FleetKind.CARRIER,
                                        FleetStatus.ORBITING,
                                        PHOENIX_5,
                                        0,
                                        0,
                                        0,
                                        carrierSlot,
                                        FleetCargo.empty()))),
                3L,
                Map.of(MORGRUL, 1L, JAANOSIAN, 1L),
                6L,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.None(),
                List.of());

        var economy = RetainedEconomyState.builder()
                .remoteOres(Map.of(colonisedMoon, new OreStock(500, 0, 0, 0, 0, 0)))
                .personnel(new PersonnelSnapshot(
                        UnmodifiableEnumMap.copyOf(
                                StaffRole.class,
                                Map.of(
                                        StaffRole.PILOT, "julie-anne-roxford",
                                        StaffRole.BUILDER, "william-forbs",
                                        StaffRole.FIGHTER, "mach",
                                        StaffRole.DEVELOPER, "klaatoo")),
                        UnmodifiableEnumMap.copyOf(
                                StaffRole.class,
                                Map.of(
                                        StaffRole.PILOT, 50,
                                        StaffRole.BUILDER, 50,
                                        StaffRole.FIGHTER, 50,
                                        StaffRole.DEVELOPER, 50)),
                        new DisciplineLevels(0, 0, 0, 0),
                        List.of(),
                        Optional.empty(),
                        0))
                .spaceLocal(SpaceLocalSnapshot.empty())
                .lastDiscoveryDate(new GameDate(2931, 6, 15, 12))
                .selectedBody(HOME)
                .satelliteTheftDone(true)
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId("1")
                .selectedPlanetForceId("1")
                .storyClocks(StoryClockState.empty())
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .build();

        var avail = new EnumMap<LocalActor, Integer>(LocalActor.class);
        for (LocalActor actor : LocalActor.values()) {
            avail.put(actor, actor == LocalActor.INFORMER ? 1 : 0);
        }
        var records = new OpeningRecords(
                List.copyOf(colonyMap.values()),
                List.of(
                        new Deployment(HOME_ID, 1, 0, SatelliteState.NONE, 0),
                        new Deployment(colonisedMoonId, 1, 0, SatelliteState.NONE, 0),
                        new Deployment(MIRACH_BODY_ID, 1, 0, SatelliteState.NONE, 0)),
                Map.of(),
                PersonnelCatalogue.allCandidates().stream()
                        .map(c -> new CandidateMemory(c.id(), c.startingExperience(), Map.of()))
                        .toList(),
                researchWork,
                Map.of(),
                Map.of(),
                Map.of(),
                avail);

        return new CampaignSnapshot(
                UUID.randomUUID().toString(),
                100L,
                "hero-1",
                improvements,
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                catalogue.catalogueSetId(),
                catalogue.semanticFingerprint(),
                new GameDate(2931, 6, 15, 12),
                1,
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                Context.RUNNING,
                activeScreen,
                2_000_000L,
                new OreAmounts(499_800, 10_000, 0, 0, 0, 0),
                10,
                4,
                6200,
                100,
                new UniverseKnowledge(bodyNames, sysKnowledge, planetKnowledge, bodyKnowledge),
                facilities,
                facilities.size(),
                inventions,
                0L,
                new StrategicState(politics, forces, records, economy));
    }

    /**
     * Builds a snapshot verifying the 2928-04-01 Jade discovery deadline with zero Observatory facilities and
     * {@code mental-radar} unresearched so only the unconditional deadline route can trigger.
     */
    public static CampaignSnapshot buildJadeDeadlineSnapshot(
            DefinitionCatalogue catalogue,
            ImprovementSelections improvements,
            GameDate startDate,
            PlanetKnowledge jadePlanetStatus) {
        Objects.requireNonNull(jadePlanetStatus, "jadePlanetStatus");
        CampaignSnapshot base =
                buildMatrixSnapshot(catalogue, improvements, "COMMAND_ROOM", 0, 1, COLONISED_MOON_ID, STATION_MOON_ID);
        return CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.date(startDate)
                        .markInvention("mental-radar", ResearchKnowledge.UNKNOWN, -1)
                        .setPlanetKnowledge(JADE_ID, jadePlanetStatus)
                        .setBodyKnowledge(JADE_ID, false, 0, false)
                        .editEconomy(eco -> eco.toBuilder()
                                .clearLastDiscoveryDate()
                                .selectedBody(HOME)
                                .storyClocks(StoryClockState.empty())
                                .selectedStarMapSystemId("amnesty")
                                .build()));
    }

    /**
     * Builds a snapshot with an active 1-hour Space Local Spy job reporting the requested {@link SpyReportKind} for
     * Morgrul or Earthlings.
     */
    public static CampaignSnapshot buildSpyReportSnapshot(
            DefinitionCatalogue catalogue,
            ImprovementSelections improvements,
            String factionIdValue,
            SpyReportKind reportKind) {
        Objects.requireNonNull(reportKind, "reportKind");
        int raceIdx = -1;
        for (int i = 0; i < catalogue.factions().size(); i++) {
            if (catalogue.factions().get(i).id().value().equals(factionIdValue)) {
                raceIdx = i + 2;
                break;
            }
        }
        if (raceIdx < 2) {
            throw new IllegalArgumentException("Unknown faction in catalogue: " + factionIdValue);
        }
        int resolvedRaceIdx = raceIdx;
        CampaignSnapshot base =
                buildMatrixSnapshot(catalogue, improvements, "COMMAND_ROOM", 0, 1, COLONISED_MOON_ID, STATION_MOON_ID);
        return CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.setFactionRelation("earthling", EARTH_ID, true, FactionRelation.HOSTILE)
                        .setFactionCapabilities(
                                "earthling",
                                UnmodifiableEnumSet.copyOf(
                                        UnitClass.class, List.of(UnitClass.CRUISER, UnitClass.BATTLE_TANK)))
                        .setForeignHolding(EARTH_ID, "earthling", true)
                        .setFactionRelation("morgrul", PHOENIX_5_ID, true, FactionRelation.HOSTILE)
                        .setFactionCapabilities("morgrul", UnmodifiableEnumSet.of(UnitClass.HUNTER))
                        .upsertGarrison(EARTH_ID, Map.of(UnitClass.HUNTER, 57))
                        .upsertForeignForce(
                                "1",
                                "morgrul",
                                PHOENIX_2_ID,
                                ForeignForceMission.STATIONED,
                                ForeignForceMission.NONE,
                                ForeignForceActivity.STATIONED,
                                10,
                                0,
                                Map.of(UnitClass.HUNTER, 40_000))
                        .setColonyRecord(EARTH_ID, true, 5_000, 10, 3, 32.0, ColonyHazardState.NONE, 0)
                        .setLocalAvailability(LocalActor.SPY, 2)
                        .editEconomy(eco -> eco.toBuilder()
                                .spaceLocal(eco.spaceLocal().toBuilder()
                                        .jobs(List.of(new ActiveLocalJob.SpyAssignment(1, resolvedRaceIdx, reportKind)))
                                        .build())
                                .build()));
    }

    /** Builds a snapshot poised for Jade moon arrival (positive contact) vs non-Jade transit (negative control). */
    public static CampaignSnapshot buildJadeArrivalSnapshot(
            DefinitionCatalogue catalogue, ImprovementSelections improvements, boolean targetJadeMoon) {
        CampaignSnapshot base =
                buildMatrixSnapshot(catalogue, improvements, "COMMAND_ROOM", 0, 1, COLONISED_MOON_ID, STATION_MOON_ID);
        String dest = targetJadeMoon ? JADE_MOON_ID : PHOENIX_2_ID;
        return CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.setFactionRelation("jaanosian", JADE_ID, true, FactionRelation.UNCONTACTED)
                        .editForces(f -> {
                            var fleets = new ArrayList<>(f.playerFleets());
                            fleets.add(fleetEntry(
                                    7L,
                                    "Explorer",
                                    FleetKind.TRADE,
                                    FleetStatus.IN_TRANSIT,
                                    BodyRef.parseTaggedKey(dest),
                                    0,
                                    0,
                                    1,
                                    FleetComposition.empty().withSlot(0, 1, new FleetUnitSlot(1, 0, 0, 0, 0)),
                                    FleetCargo.empty()));
                            return f.toBuilder()
                                    .playerFleets(fleets)
                                    .playerFleetAllocator(7L)
                                    .build();
                        })
                        .setBodyKnowledge(JADE_ID, true, 0, true)
                        .setBodyKnowledge(JADE_MOON_ID, true, 0, true));
    }

    /** Builds a snapshot poised for Phoenix S.O.S. drifting-ship arrival at phoenix.p1 yielding pirate-ship. */
    public static CampaignSnapshot buildPhoenixDriftingShipSnapshot(
            DefinitionCatalogue catalogue, ImprovementSelections improvements) {
        CampaignSnapshot base =
                buildMatrixSnapshot(catalogue, improvements, "COMMAND_ROOM", 0, 1, COLONISED_MOON_ID, STATION_MOON_ID);
        return CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.markInvention("pirate-ship", ResearchKnowledge.UNKNOWN, -1)
                        .editForces(f -> {
                            var fleets = new ArrayList<>(f.playerFleets());
                            fleets.add(fleetEntry(
                                    7L,
                                    "Rescue 1",
                                    FleetKind.TRADE,
                                    FleetStatus.IN_TRANSIT,
                                    BodyRef.parseTaggedKey(PHOENIX_1_ID),
                                    0,
                                    0,
                                    1,
                                    FleetComposition.empty().withSlot(0, 1, new FleetUnitSlot(1, 0, 0, 0, 0)),
                                    FleetCargo.empty()));
                            return f.toBuilder()
                                    .playerFleets(fleets)
                                    .playerFleetAllocator(7L)
                                    .build();
                        })
                        .storyClocks(StoryClockState.builder()
                                .morgrulAttack3Won(true)
                                .driftingShipArmed(true)
                                .build()));
    }

    /** Builds a snapshot viewing antares.p4 on COLONY_SURFACE one hour prior to System 4 annihilation. */
    public static CampaignSnapshot buildAntaresAnnihilationSnapshot(
            DefinitionCatalogue catalogue, ImprovementSelections improvements) {
        CampaignSnapshot base = buildMatrixSnapshot(
                catalogue, improvements, "COLONY_SURFACE", 0, 1, COLONISED_MOON_ID, STATION_MOON_ID);
        return CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.setPlayerHolding(ANTARES_4_ID, false)
                        .setColonyRecord(ANTARES_4_ID, true, 1_500, 10, 3, 32.0, ColonyHazardState.NONE, 0)
                        .selectedBody(ANTARES_4_ID)
                        .selectedStarMapSystem("antares")
                        .storyClocks(StoryClockState.builder()
                                .morgrulBeaten(true)
                                .antaresWarned(true)
                                .antaresDestroyTimer(1)
                                .build()));
    }

    /** Builds a Space Local snapshot where all four League races 7..10 are completed while Orionis/Lyrae stay open. */
    public static CampaignSnapshot buildLeagueTipSnapshot(
            DefinitionCatalogue catalogue, ImprovementSelections improvements) {
        CampaignSnapshot base =
                buildMatrixSnapshot(catalogue, improvements, "SPACE_LOCAL", 0, 1, COLONISED_MOON_ID, STATION_MOON_ID);
        return CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.setFactionRelation("lisonian", "", true, FactionRelation.ALLIED)
                        .setFactionRelation("undorling", "", true, FactionRelation.ALLIED)
                        .setFactionRelation("hirachi", "", true, FactionRelation.ALLIED)
                        .setFactionRelation("druedian", "", true, FactionRelation.ALLIED)
                        .setLocalAvailability(LocalActor.SPY_HUNTER, 0)
                        .setLocalAvailability(LocalActor.INFORMER, 0)
                        .setLocalAvailability(LocalActor.BARTENDER, 0)
                        .setLocalAvailability(LocalActor.SPY, 1)
                        .setLocalAvailability(LocalActor.PIRATE, 1)
                        .storyClocks(StoryClockState.builder()
                                .leagueFirstAttackDone(true)
                                .build()));
    }

    /**
     * Verifies unconditional destructive-meteor droid isolation: a destructive hit decrements droids only on the struck
     * body while preserving droids on other player bodies.
     */
    public static void verifyDestructiveMeteorHitBodyDroidsOnly(
            DefinitionCatalogue catalogue, ImprovementSelections improvements) {
        Objects.requireNonNull(improvements, "improvements");
        var facilities = FacilityManager.empty();
        for (var site : List.of(
                new FacilityInstallation.Site(HOME, 2, 2), new FacilityInstallation.Site(COLONISED_MOON, 2, 2))) {
            addActive(facilities, COMMAND_CENTRE, site.body(), site.column(), site.row(), 900);
            addActive(facilities, NUCLEAR_GENERATOR, site.body(), 6, 2, 900);
            addActive(facilities, FARM, site.body(), 10, 2, 900);
            addActive(facilities, HOUSING, site.body(), 14, 2, 900);
            addActive(facilities, HOSPITAL, site.body(), 18, 2, 900);
        }
        addActive(facilities, MINE, HOME, 22, 2, 0);

        var techMap = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var order = new ArrayList<InventionId>();
        for (InventionDefinition def : catalogue.inventions()) {
            order.add(def.id());
            techMap.put(
                    def.id(),
                    METEOR_DISINTEGRATOR.equals(def.id()) ? ResearchKnowledge.UNKNOWN : ResearchKnowledge.DONE);
        }
        var tech = new TechnologyIdeas(order, techMap);
        var homeColony = ColonyState.founded(2_000, 20, 3, 25.0, ColonyHazardState.METEOR_CAPABLE);
        var moonColony = ColonyState.founded(2_000, 20, 3, 25.0, ColonyHazardState.METEOR_CAPABLE);
        long meteorThreshold = StochasticSampler.quantiseProbability32(Rational.of(1, 240));
        var homeTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(meteorThreshold - 1),
                new DrawTapeEntry.Word(10, 1),
                new DrawTapeEntry.Word(10, 2),
                new DrawTapeEntry.Word(10, 3),
                new DrawTapeEntry.Word(10, 4),
                new DrawTapeEntry.Word(10, 0),
                new DrawTapeEntry.Word(100, 0),
                new DrawTapeEntry.Word(100, 5),
                new DrawTapeEntry.Unsigned32(0xFFFF_FFFFL)));
        var homeOutcome = ColonyCivilSimulator.evaluateBody(
                HOME, catalogue, facilities, homeColony, tech, 2, false, true, homeTape);
        var moonTape = new DrawTapeRandom(
                List.of(new DrawTapeEntry.Unsigned32(0xFFFF_FFFFL), new DrawTapeEntry.Unsigned32(0xFFFF_FFFFL)));
        var moonOutcome = ColonyCivilSimulator.evaluateBody(
                COLONISED_MOON, catalogue, facilities, moonColony, tech, 2, false, true, moonTape);
        assertThat(homeOutcome.updatedDroids()).isEqualTo(1);
        assertThat(moonOutcome.updatedDroids()).isEqualTo(2);
    }

    /** Verifies unconditional parent-planet and moon garrison casualty attribution under shared orbit battles. */
    public static void verifyPlanetAndMoonGarrisonAttribution(
            DefinitionCatalogue catalogue, ImprovementSelections improvements) {
        Objects.requireNonNull(improvements, "improvements");
        var pol = new Politics(
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true),
                        new Politics.Holding(JADE_MOON, new Politics.Foreign(MORGRUL), false)),
                List.of(new Politics.Faction(
                        MORGRUL,
                        Optional.of(PHOENIX_5),
                        true,
                        FactionRelation.HOSTILE,
                        50,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));
        var fleet = new PlayerFleet(
                "Strike 1",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                JADE,
                0,
                0,
                0,
                FleetComposition.empty()
                        .withSlot(0, 0, new FleetUnitSlot(40, 40, 40, 0, 0))
                        .withSlot(0, 2, new FleetUnitSlot(40, 40, 40, 40, 40))
                        .withSlot(0, 3, new FleetUnitSlot(40, 40, 40, 40, 40)),
                FleetCargo.empty());
        var forces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of(
                        new Garrison(JADE, unitCounts(UnitClass.HUNTER, 10)),
                        new Garrison(JADE_MOON, unitCounts(UnitClass.HUNTER, 10))))
                .foreignForces(List.of())
                .playerFleets(List.of(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), fleet)))
                .localAllocator(1L)
                .foreignAllocators(Map.of(MORGRUL, 1L))
                .playerFleetAllocator(1L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        SpaceEncounterRoster roster = SpaceEncounterCollector.collect(catalogue, pol, forces, JADE, 40);
        assertThat(roster.groups().stream()
                        .filter(g -> g.side() == BattleSide.DEFENDER)
                        .map(SpaceEncounterRoster.CollectedShipGroup::source)
                        .distinct()
                        .toList())
                .containsExactlyInAnyOrder(
                        new SourceRef.BodyGarrison(JADE, MORGRUL), new SourceRef.BodyGarrison(JADE_MOON, MORGRUL));

        var rng = new ReunionLcg32(99L);
        var sim = SpaceCombatSimulator.create(roster, rng);
        for (int s = 0; s < 200 && !sim.isBattleOver(); s++) {
            sim.step(rng);
        }
        SpaceBattleResult result = SpaceBattleBooker.book(catalogue, pol, forces, sim.outcome(false), 1L, 1L);
        assertThat(result.updatedForces()
                        .garrisonAt(JADE)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isBetween(0, 9);
        assertThat(result.updatedForces()
                        .garrisonAt(JADE_MOON)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isBetween(0, 9);
    }

    /** Verifies unconditional starter-setup compaction across consecutive completed slots in the same hour. */
    public static void verifyStarterSetupConsecutiveSlotZeroSkip(
            DefinitionCatalogue catalogue, ImprovementSelections improvements) {
        int limit = improvements.isEnabled(Improvement.EXTENDED_BUILDINGS)
                ? FacilityManager.UNBOUNDED_LIMIT
                : FacilityManager.STANDARD_LIMIT;
        var manager = FacilityManager.empty();
        manager.addStarterTask(new ColonySetupTask(COLONISED_MOON, true, List.of(1, 0, 0, 0, 0, 0)));
        manager.addStarterTask(new ColonySetupTask(STATION_MOON, true, List.of(1, 0, 0, 0, 0, 0)));
        manager.advanceStarterSetupHour(catalogue, _ -> Optional.empty(), limit, new ReunionLcg32(12L));
        assertThat(manager.starterTasks()).isEmpty();
        assertThat(manager.entries()).hasSize(2);
    }

    /** Verifies unconditional full-surface autoplace fallback to unplaced coordinates without dropping facilities. */
    public static void verifyAutoPlaceWhenSurfaceFull(
            DefinitionCatalogue catalogue, ImprovementSelections improvements) {
        boolean extended = improvements.isEnabled(Improvement.EXTENDED_BUILDINGS);
        boolean repeat = improvements.isEnabled(Improvement.REPEAT_PLACEMENT);
        int limit = extended ? FacilityManager.UNBOUNDED_LIMIT : FacilityManager.STANDARD_LIMIT;
        var manager = FacilityManager.empty();
        for (int row = 1; row <= 39; row += 2) {
            for (int col = 1; col <= 63; col += 2) {
                addActive(manager, WINDTRAP, COLONISED_MOON, col, row, 0);
            }
        }
        SurfaceTerrain fullTerrain = SurfaceTerrain.fromGrid(64, 40, new byte[64 * 40]);
        Optional<EntityId> placed = manager.placeAutoFacility(
                COLONISED_MOON, MINER_STATION, catalogue, Optional.of(fullTerrain), limit, new ReunionLcg32(55L));
        assertThat(placed).isPresent();
        FacilityInstallation installed = manager.find(placed.get()).orElseThrow();
        assertThat(installed.site().column()).isEqualTo(SurfaceTerrain.UNPLACED_COORD);
        assertThat(installed.site().row()).isEqualTo(SurfaceTerrain.UNPLACED_COORD);

        var treasury = new Treasury(100_000L, 0);
        var personnel = PersonnelState.initial();
        personnel.hire("arwen-nielson", treasury);
        var emptyForces = Forces.builder().build();
        var ctx = new FacilityPlacementContext(
                catalogue,
                COLONISED_MOON,
                WINDTRAP,
                1,
                1,
                fullTerrain,
                true,
                true,
                true,
                15,
                Map.of(),
                personnel,
                treasury,
                emptyForces,
                1000,
                0,
                extended,
                repeat,
                true);
        assertThat(manager.placeFacility(ctx, new ReunionLcg32(1L)).outcome())
                .isEqualTo(PlacementOutcome.SITE_OCCUPIED);
    }

    /** Verifies unconditional demolition droid handling when a remote colonised body lacks a LocalForce entry. */
    public static void verifyDemolishNoForceNoStockReturn(DefinitionCatalogue catalogue) {
        var manager = FacilityManager.empty();
        EntityId mineId = manager.addSeeded(
                MINE,
                new FacilityInstallation.Site(COLONISED_MOON, 12, 12),
                new FacilityInstallation.Work(0, 0),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        var treasury = new Treasury(10_000L, 0);
        var stores = new Stores(HOME, new OreStock(0, 0, 0, 0, 0, 0), Map.of(), Map.of(), new StorageAlertState());
        var result = manager.demolish(
                mineId,
                COLONISED_MOON,
                catalogue,
                treasury,
                stores,
                Forces.builder().build(),
                1_500,
                0,
                1);
        assertThat(result.outcome()).isEqualTo(DemolitionOutcome.DEMOLISHED);
        assertThat(result.updatedBodyDroids()).isZero();
        assertThat(result.returnedDroidToLocalForce()).isFalse();
        assertThat(stores.itemCount(new ItemId("miner-droid"))).isZero();
        assertThat(treasury.credits()).isEqualTo(8_000L);
    }

    /** Verifies unconditional satellite reconnaissance foreign-admission gating and per-body isolation. */
    public static void verifySpyReportAndReconIsolation(DefinitionCatalogue catalogue) {
        var pol = new Politics(
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(PHOENIX_5, new Politics.Foreign(MORGRUL), true)),
                List.of(new Politics.Faction(
                        MORGRUL,
                        Optional.of(PHOENIX_5),
                        true,
                        FactionRelation.UNCONTACTED,
                        50,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));
        var reconList = new ArrayList<BodyReconRecord>(catalogue.bodies().size());
        for (BodyDefinition def : catalogue.bodies()) {
            BodyRef b = def.location();
            if (HOME.equals(b)) {
                reconList.add(
                        new BodyReconRecord(HOME, true, 100, true, 0, SatelliteState.NONE, new DateSamples.Empty()));
            } else if (PHOENIX_5.equals(b)) {
                reconList.add(new BodyReconRecord(
                        PHOENIX_5, true, 25, false, 18, SatelliteState.REGULAR, new DateSamples.Empty()));
            } else {
                reconList.add(new BodyReconRecord(b, false, 0, false, 0, SatelliteState.NONE, new DateSamples.Empty()));
            }
        }
        var recon = ReconnaissanceState.restore(catalogue, reconList);
        var techMap = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var order = new ArrayList<InventionId>();
        for (InventionDefinition def : catalogue.inventions()) {
            order.add(def.id());
            techMap.put(def.id(), ResearchKnowledge.DONE);
        }
        var tech = new TechnologyIdeas(order, techMap);
        var tape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 4)));
        var outcome =
                recon.visitBody(PHOENIX_5, new GameDate(2931, 6, 15, 1), true, pol, 0, false, catalogue, tech, tape);
        assertThat(outcome.newInfo()).isGreaterThan(25);
        BodyReconRecord record = recon.body(PHOENIX_5);
        assertThat(record.dateSamples())
                .isInstanceOfSatisfying(
                        DateSamples.ForDate.class,
                        fd -> assertThat(fd.foreignAdmission())
                                .isEqualTo(new ForeignAdmission.Evaluated(MORGRUL, true)));
    }

    private static Politics buildMatrixPolitics(DefinitionCatalogue catalogue, BodyRef colonisedMoon) {
        var holdings = List.of(
                new Politics.Holding(HOME, new Politics.Player(), true),
                new Politics.Holding(colonisedMoon, new Politics.Player(), false),
                new Politics.Holding(MIRACH_BODY, new Politics.Player(), false),
                new Politics.Holding(JADE, new Politics.Foreign(JAANOSIAN), true),
                new Politics.Holding(JADE_MOON, new Politics.Foreign(JAANOSIAN), false),
                new Politics.Holding(PHOENIX_5, new Politics.Foreign(MORGRUL), true));
        var factions = new ArrayList<Politics.Faction>();
        for (var fDef : catalogue.factions()) {
            FactionId fid = fDef.id();
            Optional<BodyRef> fHome = switch (fid.value()) {
                case "jaanosian" -> Optional.of(JADE);
                case "morgrul" -> Optional.of(PHOENIX_5);
                default -> Optional.empty();
            };
            FactionRelation relation = switch (fid.value()) {
                case "kall", "syonian" -> FactionRelation.ALLIED;
                case "morgrul" -> FactionRelation.HOSTILE;
                default -> FactionRelation.UNCONTACTED;
            };
            Set<UnitClass> caps = "morgrul".equals(fid.value())
                    ? UnmodifiableEnumSet.of(UnitClass.HUNTER)
                    : UnmodifiableEnumSet.empty(UnitClass.class);
            factions.add(new Politics.Faction(fid, fHome, true, relation, 50, caps, 0, IntelligenceReportLevel.NONE));
        }
        return new Politics(holdings, factions);
    }

    private static List<FacilityEntry> buildMatrixFacilities(
            BodyRef colonisedMoon, int finishedUniversitiesOnHome, int targetFacilityCount) {
        var facilities = new ArrayList<FacilityEntry>();
        long seq = 0L;
        facilities.add(finishedFacility(++seq, COMMAND_CENTRE, HOME, 40, 20));
        facilities.add(finishedFacility(++seq, NUCLEAR_GENERATOR, HOME, 44, 20));
        facilities.add(finishedFacility(++seq, NUCLEAR_GENERATOR, HOME, 48, 20));
        facilities.add(finishedFacility(++seq, FARM, HOME, 40, 24));
        facilities.add(finishedFacility(++seq, HOUSING, HOME, 44, 24));
        facilities.add(finishedFacility(++seq, HOUSING, HOME, 48, 24));
        facilities.add(finishedFacility(++seq, HOUSING, HOME, 52, 24));
        facilities.add(finishedFacility(++seq, HOSPITAL, HOME, 40, 28));
        facilities.add(finishedFacility(++seq, MINE, HOME, 44, 28));
        facilities.add(finishedFacility(++seq, DERRICK, HOME, 48, 28));
        facilities.add(finishedFacility(++seq, ORE_DEPOT, HOME, 36, 28));
        for (int u = 0; u < finishedUniversitiesOnHome; u++) {
            facilities.add(finishedFacility(++seq, UNIVERSITY, HOME, 52 + (u * 4), 28));
        }
        facilities.add(finishedFacility(++seq, COMMAND_CENTRE, colonisedMoon, 40, 20));
        facilities.add(finishedFacility(++seq, NUCLEAR_GENERATOR, colonisedMoon, 44, 20));
        facilities.add(finishedFacility(++seq, DERRICK, colonisedMoon, 48, 20));
        facilities.add(finishedFacility(++seq, FARM, colonisedMoon, 40, 24));
        facilities.add(finishedFacility(++seq, HOUSING, colonisedMoon, 44, 24));
        facilities.add(finishedFacility(++seq, HOSPITAL, colonisedMoon, 48, 24));
        facilities.add(finishedFacility(++seq, MINE, colonisedMoon, 52, 20));
        facilities.add(finishedFacility(++seq, ORE_DEPOT, colonisedMoon, 36, 24));
        facilities.add(finishedFacility(++seq, COMMAND_CENTRE, MIRACH_BODY, 40, 20));
        facilities.add(finishedFacility(++seq, NUCLEAR_GENERATOR, MIRACH_BODY, 44, 20));
        facilities.add(finishedFacility(++seq, DERRICK, MIRACH_BODY, 48, 20));
        facilities.add(finishedFacility(++seq, FARM, MIRACH_BODY, 40, 24));
        facilities.add(finishedFacility(++seq, HOUSING, MIRACH_BODY, 44, 24));
        facilities.add(finishedFacility(++seq, HOSPITAL, MIRACH_BODY, 48, 24));
        facilities.add(finishedFacility(++seq, ORE_DEPOT, MIRACH_BODY, 36, 24));
        while (facilities.size() < targetFacilityCount) {
            facilities.add(finishedFacility(
                    ++seq, NUCLEAR_GENERATOR, HOME, SurfaceTerrain.UNPLACED_COORD, SurfaceTerrain.UNPLACED_COORD));
        }
        return facilities;
    }

    private static Entry<LocalForce> localForceEntry(long seq, BodyRef body, String name) {
        return new Entry<>(
                EntityId.of(EntityKind.LOCAL_FORCE, seq),
                LocalForce.builder(body, UnitCounts.zero(), 500)
                        .name(name)
                        .weapons(UnitWeapons.zero())
                        .build());
    }

    private static Entry<PlayerFleet> fleetEntry(
            long seq, String name, FleetKind kind, BodyRef body, FleetComposition composition, FleetCargo cargo) {
        return fleetEntry(seq, name, kind, FleetStatus.DOCKED, body, 0, 0, 0, composition, cargo);
    }

    private static Entry<PlayerFleet> fleetEntry(
            long seq,
            String name,
            FleetKind kind,
            FleetStatus status,
            BodyRef body,
            int leg1,
            int jump,
            int leg2,
            FleetComposition composition,
            FleetCargo cargo) {
        return new Entry<>(
                EntityId.of(EntityKind.PLAYER_FLEET, seq),
                new PlayerFleet(name, kind, status, body, leg1, jump, leg2, composition, cargo));
    }

    private static FacilityEntry finishedFacility(long seq, FacilityTypeId type, BodyRef body, int col, int row) {
        return new FacilityEntry(
                seq,
                new FacilityInstallation(
                        type,
                        new FacilityInstallation.Site(body, col, row),
                        new FacilityInstallation.Work(0, 0),
                        new FacilityInstallation.Operation(true, 900, 0, 100)));
    }

    private static void addActive(
            FacilityManager manager, FacilityTypeId type, BodyRef body, int col, int row, int workers) {
        manager.addSeeded(
                type,
                new FacilityInstallation.Site(body, col, row),
                new FacilityInstallation.Work(0, 0),
                new FacilityInstallation.Operation(true, workers, 0, 100));
    }

    private static UnitCounts unitCounts(UnitClass unitClass, int count) {
        return CoreForceBuilders.unitCounts(Map.of(unitClass, count));
    }
}
