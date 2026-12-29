package org.openreunion.testing;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityInstallation.Operation;
import org.openreunion.facilities.FacilityInstallation.Site;
import org.openreunion.facilities.FacilityInstallation.Work;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.initialisation.CampaignInitialiser;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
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
import org.openreunion.persistence.OpeningRecords.Colony;
import org.openreunion.persistence.OpeningRecords.Deployment;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.ColonyDetail;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

/** Reusable late-campaign Stage 6 / Sol snapshot builders for {@code :core} tests. */
public final class CoreLateCampaignFixtures {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId RIGEL = new SystemId("rigel");
    private static final SystemId LYRAE = new SystemId("lyrae");
    private static final SystemId SUN = new SystemId("sun");

    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef.Planet RIGEL_1 = BodyRef.planet(RIGEL, 1);
    private static final BodyRef.Planet RIGEL_2 = BodyRef.planet(RIGEL, 2);
    private static final BodyRef.Moon RIGEL_2_M1 = BodyRef.moon(RIGEL, 2, 1);
    private static final BodyRef.Planet LYRAE_3 = BodyRef.planet(LYRAE, 3);
    private static final BodyRef.Planet EARTH = BodyRef.planet(SUN, 3);
    private static final BodyRef.Moon EARTH_MOON = BodyRef.moon(SUN, 3, 1);
    private static final BodyRef.Planet SUN_4 = BodyRef.planet(SUN, 4);
    private static final BodyRef.Planet SUN_5 = BodyRef.planet(SUN, 5);
    private static final BodyRef.Planet SUN_6 = BodyRef.planet(SUN, 6);

    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId MORGRUL = new FactionId("morgrul");
    private static final FactionId KALL = new FactionId("kall");
    private static final FactionId PHELONIAN = new FactionId("phelonian");
    private static final FactionId ERAN = new FactionId("eran");
    private static final FactionId LISONIAN = new FactionId("lisonian");
    private static final FactionId UNDORLING = new FactionId("undorling");
    private static final FactionId HIRACHI = new FactionId("hirachi");
    private static final FactionId DRUEDIAN = new FactionId("druedian");
    private static final FactionId SYONIAN = new FactionId("syonian");
    private static final FactionId EARTHLING = new FactionId("earthling");

    private static final FacilityTypeId COMMAND_CENTRE = new FacilityTypeId("command-centre");
    private static final FacilityTypeId NUCLEAR_GENERATOR = new FacilityTypeId("nuclear-generator");

    private CoreLateCampaignFixtures() {}

    /** Builds a Stage-6 {@link CampaignInitialiser.InitialisedCampaign} matching post-League progression into Rigel. */
    public static CampaignInitialiser.InitialisedCampaign createStage6RigelCampaign(
            DefinitionCatalogue catalogue,
            SemanticRandom random,
            long credits,
            OreAmounts homeOres,
            List<PlayerFleet> playerFleets,
            Map<String, Integer> itemStockOverrides,
            int fighterGrade,
            int builderGrade,
            int earthInfoLevel,
            Garrison earthGarrison,
            SpaceLocalState spaceLocal) {
        var sysKnow = new LinkedHashMap<SystemId, SystemKnowledge>();
        for (SystemDefinition sys : catalogue.systems()) {
            SystemKnowledge val = switch (sys.id().value()) {
                case "amnesty", "phoenix", "mirach", "orionis", "lyrae" -> SystemKnowledge.EXPLORED;
                case "rigel" -> SystemKnowledge.DISCOVERED;
                default -> SystemKnowledge.HIDDEN;
            };
            sysKnow.put(sys.id(), val);
        }

        var planetKnow = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        var bodyKnow = new ArrayList<BodyKnowledge>();
        var colonyEntries = new ArrayList<Colony>();
        var deployments = new ArrayList<Deployment>();
        for (BodyDefinition bodyDef : catalogue.bodies()) {
            BodyRef body = bodyDef.location();
            if (body instanceof BodyRef.Planet planet) {
                PlanetKnowledge pVal;
                if (RIGEL.equals(planet.system())) {
                    pVal = RIGEL_1.equals(planet) ? PlanetKnowledge.HIDDEN : PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR;
                } else if (SUN.equals(planet.system())) {
                    pVal = PlanetKnowledge.HIDDEN;
                } else if (HOME.equals(planet)) {
                    pVal = PlanetKnowledge.EXPLORED;
                } else {
                    pVal = PlanetKnowledge.DISCOVERED;
                }
                planetKnow.put(planet, pVal);
            }
            boolean home = HOME.equals(body);
            boolean earth = EARTH.equals(body);
            bodyKnow.add(new BodyKnowledge(
                    body, home || (earth && earthInfoLevel > 0), home ? 100 : (earth ? earthInfoLevel : 0), home));
            colonyEntries.add(new Colony(
                    body.toBodyId().value(),
                    home,
                    home ? 5_000 : 0,
                    home ? 60 : 0,
                    0,
                    home ? "4049000000000000" : "0000000000000000",
                    ColonyHazardState.NONE,
                    0));
            deployments.add(new Deployment(body.toBodyId().value(), 0, 0, SatelliteState.NONE, 0));
        }

        var techStates = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionDefinition inv : catalogue.inventions()) {
            boolean unknownLate = Set.of("plasma-gun", "missile-launcher", "mental-radar", "energy-shield")
                    .contains(inv.id().value());
            techStates.put(inv.id(), unknownLate ? ResearchKnowledge.UNKNOWN : ResearchKnowledge.DONE);
            researchWork.put(inv.id().value(), unknownLate ? 10_000 : 0);
        }

        var itemStock = new LinkedHashMap<String, Integer>();
        itemStockOverrides.forEach(itemStock::put);

        var holdings = List.of(
                new Politics.Holding(HOME, new Politics.Player(), true),
                new Politics.Holding(RIGEL_2, new Politics.Foreign(SYONIAN), true),
                new Politics.Holding(RIGEL_2_M1, new Politics.Foreign(SYONIAN), false),
                new Politics.Holding(EARTH, new Politics.Foreign(EARTHLING), true),
                new Politics.Holding(EARTH_MOON, new Politics.Foreign(EARTHLING), false));

        var factions = List.of(
                new Politics.Faction(
                        JAANOSIAN,
                        Optional.empty(),
                        false,
                        FactionRelation.ELIMINATED,
                        0,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        MORGRUL,
                        Optional.empty(),
                        false,
                        FactionRelation.ELIMINATED,
                        0,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        KALL,
                        Optional.empty(),
                        true,
                        FactionRelation.ALLIED,
                        10,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        PHELONIAN,
                        Optional.empty(),
                        false,
                        FactionRelation.ELIMINATED,
                        0,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        ERAN,
                        Optional.empty(),
                        true,
                        FactionRelation.ALLIED,
                        10,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        LISONIAN,
                        Optional.empty(),
                        false,
                        FactionRelation.ELIMINATED,
                        0,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        UNDORLING,
                        Optional.of(LYRAE_3),
                        true,
                        FactionRelation.ALLIED,
                        10,
                        UnmodifiableEnumSet.of(UnitClass.HUNTER),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        HIRACHI,
                        Optional.empty(),
                        false,
                        FactionRelation.ELIMINATED,
                        0,
                        UnmodifiableEnumSet.empty(UnitClass.class),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        DRUEDIAN,
                        Optional.empty(),
                        false,
                        FactionRelation.ELIMINATED,
                        0,
                        UnmodifiableEnumSet.empty(UnitClass.class),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        SYONIAN,
                        Optional.of(RIGEL_2),
                        true,
                        FactionRelation.UNCONTACTED,
                        10,
                        UnmodifiableEnumSet.copyOf(
                                UnitClass.class,
                                List.of(
                                        UnitClass.HUNTER,
                                        UnitClass.STARFIGHTER,
                                        UnitClass.DESTROYER,
                                        UnitClass.CRUISER)),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        EARTHLING,
                        Optional.of(EARTH),
                        true,
                        FactionRelation.UNCONTACTED,
                        10,
                        UnmodifiableEnumSet.copyOf(
                                UnitClass.class,
                                List.of(
                                        UnitClass.HUNTER,
                                        UnitClass.STARFIGHTER,
                                        UnitClass.DESTROYER,
                                        UnitClass.CRUISER,
                                        UnitClass.TROOPER,
                                        UnitClass.BATTLE_TANK,
                                        UnitClass.AIRCRAFT,
                                        UnitClass.MISSILE_LAUNCHER)),
                        0,
                        IntelligenceReportLevel.NONE));
        var politics = new Politics(holdings, factions);

        var localRegistry = OrderedEntityRegistry.<LocalForce>create(EntityKind.LOCAL_FORCE);
        localRegistry.create(_ -> LocalForce.of(HOME, CoreForceBuilders.unitCounts(Map.of(UnitClass.HUNTER, 2)), 0));
        var fleetRegistry = OrderedEntityRegistry.<PlayerFleet>create(EntityKind.PLAYER_FLEET);
        for (PlayerFleet pf : playerFleets) {
            fleetRegistry.create(_ -> pf);
        }
        var foreignAllocators = new LinkedHashMap<FactionId, Long>();
        var foreignEntries = new ArrayList<Entry<ForeignForce>>();
        for (Politics.Faction fac : factions) {
            if (EARTHLING.equals(fac.id())) {
                foreignEntries.add(new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, EARTHLING.value(), 1L),
                        new ForeignForce(
                                Optional.of(EARTH),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                CoreForceBuilders.unitCounts(Map.of(
                                        UnitClass.STARFIGHTER, 20, UnitClass.DESTROYER, 3, UnitClass.CRUISER, 2)))));
                foreignEntries.add(new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, EARTHLING.value(), 2L),
                        new ForeignForce(
                                Optional.of(SUN_4),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                CoreForceBuilders.unitCounts(Map.of(UnitClass.HUNTER, 20)))));
                foreignEntries.add(new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, EARTHLING.value(), 3L),
                        new ForeignForce(
                                Optional.empty(),
                                ForeignForceMission.NONE,
                                ForeignForceActivity.DORMANT,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                CoreForceBuilders.unitCounts(Map.of(
                                        UnitClass.STARFIGHTER, 80,
                                        UnitClass.DESTROYER, 12,
                                        UnitClass.CRUISER, 3,
                                        UnitClass.TROOPER, 30,
                                        UnitClass.BATTLE_TANK, 30,
                                        UnitClass.AIRCRAFT, 30)))));
                foreignEntries.add(new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, EARTHLING.value(), 4L),
                        new ForeignForce(
                                Optional.of(SUN_5),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                CoreForceBuilders.unitCounts(Map.of(UnitClass.CRUISER, 6)))));
                foreignEntries.add(new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, EARTHLING.value(), 5L),
                        new ForeignForce(
                                Optional.of(SUN_6),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                CoreForceBuilders.unitCounts(Map.of(UnitClass.CRUISER, 15)))));
                foreignAllocators.put(EARTHLING, 5L);
            } else if (SYONIAN.equals(fac.id())) {
                foreignEntries.add(new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, SYONIAN.value(), 1L),
                        new ForeignForce(
                                Optional.of(RIGEL_2),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                CoreForceBuilders.unitCounts(Map.of(UnitClass.CRUISER, 10)))));
                foreignAllocators.put(SYONIAN, 1L);
            } else {
                foreignAllocators.put(fac.id(), 0L);
            }
        }
        var garrisons = List.of(
                earthGarrison,
                new Garrison(
                        RIGEL_2, CoreForceBuilders.unitCounts(Map.of(UnitClass.HUNTER, 30, UnitClass.TROOPER, 30))));
        var forces = Forces.builder()
                .localForces(localRegistry.orderedEntries())
                .garrisons(garrisons)
                .foreignForces(foreignEntries)
                .playerFleets(fleetRegistry.orderedEntries())
                .localAllocator(localRegistry.lastIssuedSequence())
                .foreignAllocators(foreignAllocators)
                .playerFleetAllocator(fleetRegistry.lastIssuedSequence())
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();

        var facilities = OrderedEntityRegistry.<FacilityInstallation>create(EntityKind.FACILITY);
        facilities.create(_ -> new FacilityInstallation(
                COMMAND_CENTRE, new Site(HOME, 1, 1), new Work(0, 10), new Operation(true, 900, 25, 0)));
        facilities.create(_ -> new FacilityInstallation(
                NUCLEAR_GENERATOR, new Site(HOME, 5, 1), new Work(0, 10), new Operation(true, 3_600, 0, 200)));

        String builderId = switch (builderGrade) {
            case 1 -> "arwen-nielson";
            case 2 -> "elanor-brady";
            default -> "william-forbs";
        };
        String fighterId = switch (fighterGrade) {
            case 0 -> null;
            case 1 -> "michael-james";
            case 2 -> "kyle-douglas";
            default -> "mach";
        };
        var appointments = new EnumMap<StaffRole, String>(StaffRole.class);
        appointments.put(StaffRole.PILOT, "julie-anne-roxford");
        appointments.put(StaffRole.BUILDER, builderId);
        appointments.put(StaffRole.DEVELOPER, "klaatoo");
        if (fighterId != null) {
            appointments.put(StaffRole.FIGHTER, fighterId);
        }
        var expMap = new EnumMap<StaffRole, Integer>(StaffRole.class);
        expMap.put(StaffRole.PILOT, 90);
        expMap.put(StaffRole.BUILDER, 90);
        expMap.put(StaffRole.DEVELOPER, 90);
        expMap.put(StaffRole.FIGHTER, fighterId != null ? 90 : 0);

        var personnel = new PersonnelSnapshot(
                appointments, expMap, new DisciplineLevels(9, 9, 9, 9), List.of(), Optional.empty(), 0);
        var slSnap = new SpaceLocalSnapshot(
                spaceLocal.activeJobs(),
                spaceLocal.localFlags(),
                spaceLocal.pendingOffer(),
                spaceLocal.windowComponentStamps());
        var clocks = StoryClockState.builder()
                .jaanosianMeeting1Done(true)
                .jaanosianMeeting2Done(true)
                .jaanosianSosDone(true)
                .jaanosianFallDone(true)
                .morgrulAttack1Done(true)
                .morgrulAttack2Done(true)
                .deviceRevealed(true)
                .firstJumpSeen(true)
                .morgrulAttack3Done(true)
                .morgrulWave3FollowUpDone(true)
                .driftingShipDone(true)
                .kallFirstClockDone(true)
                .kallTurnDone(true)
                .kallJointAttackDone(true)
                .firstBattleWon(true)
                .morgrulAttack3Won(true)
                .phelonianTalkDone(true)
                .morgrulBeaten(true)
                .antaresWarned(true)
                .antaresDestroyed(true)
                .leagueFirstAttackDone(true)
                .build();

        var economy = new RetainedEconomyState(
                0,
                Map.of(),
                List.of(),
                List.of(new ColonyDetail(HOME, 0, 0, 0, false, 0, 0, List.of(), false)),
                personnel,
                slSnap,
                Optional.empty(),
                HOME,
                "",
                true,
                0,
                List.of(),
                List.of(),
                FleetListMode.MOBILE,
                playerFleets.isEmpty() ? "" : "1",
                "",
                clocks,
                new SettledInteraction.None(),
                RIGEL.value(),
                List.of());
        var availStrings = new EnumMap<LocalActor, Integer>(LocalActor.class);
        availStrings.putAll(spaceLocal.availabilityMap());
        var records = new OpeningRecords(
                colonyEntries,
                deployments,
                Map.of(),
                List.of(),
                researchWork,
                Map.of(),
                Map.of(),
                itemStock,
                availStrings);
        var strategic = new StrategicState(politics, forces, records, economy);
        return new CampaignInitialiser.InitialisedCampaign(
                UUID.nameUUIDFromBytes("rigel-to-earth-test".getBytes(StandardCharsets.UTF_8)),
                HeroId.HERO_ONE,
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                random,
                6_000,
                new GameDate(2929, 7, 1, 0),
                0,
                credits,
                homeOres,
                100,
                6,
                new UniverseKnowledge(Map.of(), sysKnow, planetKnow, bodyKnow),
                facilities,
                new TechnologyIdeas(
                        catalogue.inventions().stream()
                                .map(InventionDefinition::id)
                                .toList(),
                        techStates),
                strategic);
    }

    /** Builds a Stage-6 snapshot with Sol revealed, Earthlings hostile, and configurable forces and industry. */
    public static CampaignSnapshot buildSolAssaultSnapshot(
            DefinitionCatalogue catalogue,
            long credits,
            OreAmounts homeOres,
            List<PlayerFleet> playerFleets,
            Garrison earthGarrison,
            List<UnitCounts> earthlingGroundForcesAtEarth,
            boolean includeSpaceStation,
            int productionRate) {
        CampaignInitialiser.InitialisedCampaign init = createStage6RigelCampaign(
                catalogue,
                new ReunionLcg32(42L),
                credits,
                homeOres,
                playerFleets,
                includeSpaceStation ? Map.of("space-station", 1) : Map.of(),
                2,
                3,
                50,
                earthGarrison,
                SpaceLocalState.initial());

        var sys = new LinkedHashMap<>(init.universe().systems());
        sys.put(RIGEL, SystemKnowledge.EXPLORED);
        sys.put(SUN, SystemKnowledge.EXPLORED);
        var planets = new LinkedHashMap<>(init.universe().planets());
        planets.put(RIGEL_1, PlanetKnowledge.EXPLORED);
        planets.put(RIGEL_2, PlanetKnowledge.EXPLORED);
        for (int p = 1; p <= 8; p++) {
            planets.put(BodyRef.planet(SUN, p), PlanetKnowledge.EXPLORED);
        }
        var bodies = new ArrayList<BodyKnowledge>();
        for (BodyKnowledge bk : init.universe().bodies()) {
            if (EARTH.equals(bk.body())) {
                bodies.add(new BodyKnowledge(EARTH, true, 50, false));
            } else {
                bodies.add(bk);
            }
        }
        var uk = new UniverseKnowledge(init.universe().names(), sys, planets, bodies);

        Politics pol = init.strategic()
                .politics()
                .withRelation(SYONIAN, FactionRelation.ALLIED)
                .withRelation(EARTHLING, FactionRelation.HOSTILE);
        Forces forces = init.strategic().forces();
        if (!earthlingGroundForcesAtEarth.isEmpty()) {
            var updatedForeign = new ArrayList<>(forces.foreignForces());
            long seq = forces.foreignAllocators().getOrDefault(EARTHLING, 5L);
            for (UnitCounts uc : earthlingGroundForcesAtEarth) {
                seq++;
                updatedForeign.add(new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, EARTHLING.value(), seq),
                        new ForeignForce(
                                Optional.of(EARTH),
                                ForeignForceMission.STATIONED,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                uc)));
            }
            var allocs = new LinkedHashMap<>(forces.foreignAllocators());
            allocs.put(EARTHLING, seq);
            forces = forces.toBuilder()
                    .foreignForces(updatedForeign)
                    .foreignAllocators(allocs)
                    .build();
        }

        var facilityEntries = new ArrayList<FacilityEntry>();
        long facSeq = init.facilities().lastIssuedSequence();
        for (var entry : init.facilities().orderedEntries()) {
            facilityEntries.add(new FacilityEntry(entry.id().sequence(), entry.value()));
        }

        var invEntries = new ArrayList<InventionEntry>();
        for (var id : init.technology().inventionOrder()) {
            boolean unlocked = Set.of(
                            "plasma-gun",
                            "missile-launcher",
                            "cruiser",
                            "destroyer",
                            "hunter",
                            "battle-tank",
                            "trooper",
                            "space-station")
                    .contains(id.value());
            ResearchKnowledge k =
                    unlocked ? ResearchKnowledge.DONE : init.technology().knowledge(id);
            int hours = unlocked ? 0 : init.technology().ideaHours(id);
            invEntries.add(new InventionEntry(id, k, hours));
        }

        var strategic = new StrategicState(
                pol, forces, init.strategic().records(), init.strategic().economy());
        return new CampaignSnapshot(
                init.campaignId().toString(),
                1L,
                init.hero().stableId(),
                init.frozenImprovements(),
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                catalogue.catalogueSetId(),
                catalogue.semanticFingerprint(),
                init.initialDate(),
                init.initialCounter(),
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                Context.RUNNING,
                NavigationScreen.COMMAND_ROOM.name(),
                init.credits(),
                init.homeOres(),
                productionRate,
                init.storyGrade(),
                init.sampledDeadline(),
                0,
                uk,
                facilityEntries,
                facSeq,
                invEntries,
                0L,
                strategic);
    }
}
