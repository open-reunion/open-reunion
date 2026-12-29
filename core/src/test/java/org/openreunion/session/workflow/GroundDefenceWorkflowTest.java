package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.ColonyDetail;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreForceBuilders;
import org.openreunion.testing.CoreForceBuilders.IndexedForeignForce;
import org.openreunion.testing.CoreForceBuilders.IndexedLocalForce;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class GroundDefenceWorkflowTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId PHOENIX = new SystemId("phoenix");
    private static final SystemId MIRACH = new SystemId("mirach");
    private static final SystemId ANTARES = new SystemId("antares");

    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef.Planet JADE = BodyRef.planet(AMNESTY, 7);
    private static final BodyRef.Planet PHOENIX_3 = BodyRef.planet(PHOENIX, 3);
    private static final BodyRef.Planet PHOENIX_5 = BodyRef.planet(PHOENIX, 5);
    private static final BodyRef.Planet MIRACH_3 = BodyRef.planet(MIRACH, 3);
    private static final BodyRef.Planet ANTARES_2 = BodyRef.planet(ANTARES, 2);

    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId MORGRUL = new FactionId("morgrul");
    private static final FactionId KALL = new FactionId("kall");
    private static final FactionId PHELONIAN = new FactionId("phelonian");
    private static final FactionId LISONIAN = new FactionId("lisonian");

    @ParameterizedTest(name = "Restoring non-home defensive mission={0} fails loudly on hourly arrival at amnesty.p7")
    @ValueSource(ints = {2, 4})
    @DisplayName(
            "CampaignState.restore plus hourly advance throws IllegalStateException when a defensive ground mission triggers on a player-owned non-home colony")
    void nonHomeDefensiveMissionThroughCampaignRestoreFailsLoudly(int nextMission) {
        CampaignSnapshot snapshot = buildSnapshotForJadeMission(true, nextMission);
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();

        var restoreLock = new SessionLock();
        var preState = SessionWorkflowState.initialise(
                restoreLock,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults(),
                true,
                CoreTestCatalogues.standardSeed(catalogue));
        var random = new ReunionLcg32(42L);
        CampaignState restored = restoreLock.supplyLocked(() -> {
            CampaignState cs = CampaignState.restore(restoreLock, snapshot, catalogue, random);
            preState.installCampaign(cs);
            preState.activeScreen(NavigationScreen.COMMAND_ROOM);
            cs.initialiseRollingCandidate(0L, catalogue, NavigationScreen.COMMAND_ROOM);
            return cs;
        });

        CommandDispatchResult boosted = restoreLock.supplyLocked(() -> SessionCommandHandler.handle(
                preState,
                catalogue,
                () -> random,
                () -> 123L,
                1L,
                false,
                new SnapshotSaveStorage(),
                new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED)));
        assertThat(boosted).isInstanceOf(CommandDispatchResult.Applied.class);

        assertThatThrownBy(() -> restoreLock.supplyLocked(() -> SessionCommandHandler.handle(
                        preState,
                        catalogue,
                        () -> random,
                        () -> 123L,
                        2L,
                        false,
                        new SnapshotSaveStorage(),
                        new GameCommand.AdvanceOpportunity(Phase.WAITING))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unsupported pending defensive ground mission outside New Earth: amnesty.p7");
        assertThat(restored).isNotNull();
    }

    @Test
    @DisplayName(
            "Restored Morgrul mission=2 arriving on an undefended foreign non-home body clears mission cleanly without throwing")
    void foreignOwnedNonHomeWithNextMission2ClearsCleanly() {
        CampaignSnapshot snapshot = buildSnapshotForJadeMission(false, 2);
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();

        var restoreLock = new SessionLock();
        var preState = SessionWorkflowState.initialise(
                restoreLock,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults(),
                true,
                CoreTestCatalogues.standardSeed(catalogue));
        var random = new ReunionLcg32(42L);
        restoreLock.runLocked(() -> {
            CampaignState cs = CampaignState.restore(restoreLock, snapshot, catalogue, random);
            preState.installCampaign(cs);
            preState.activeScreen(NavigationScreen.COMMAND_ROOM);
            cs.initialiseRollingCandidate(0L, catalogue, NavigationScreen.COMMAND_ROOM);
        });

        var saves = new SnapshotSaveStorage();
        CommandDispatchResult res1 = restoreLock.supplyLocked(() -> SessionCommandHandler.handle(
                preState,
                catalogue,
                () -> random,
                () -> 123L,
                1L,
                false,
                saves,
                new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED)));
        CommandDispatchResult res2 = restoreLock.supplyLocked(() -> SessionCommandHandler.handle(
                preState,
                catalogue,
                () -> random,
                () -> 123L,
                2L,
                false,
                saves,
                new GameCommand.AdvanceOpportunity(Phase.WAITING)));
        assertThat(res1).isInstanceOf(CommandDispatchResult.Applied.class);
        assertThat(res2).isInstanceOf(CommandDispatchResult.Applied.class);
        assertThat(restoreLock.supplyLocked(() -> preState.activeScreen())).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    private static CampaignSnapshot buildSnapshotForJadeMission(boolean playerOwnsJade, int nextMission) {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var random = new ReunionLcg32(42L);

        var holdings = new ArrayList<Politics.Holding>();
        holdings.add(new Politics.Holding(HOME, new Politics.Player(), true));
        holdings.add(new Politics.Holding(
                JADE, playerOwnsJade ? new Politics.Player() : new Politics.Foreign(MORGRUL), true));
        var factions = List.of(
                new Politics.Faction(
                        JAANOSIAN,
                        Optional.of(JADE),
                        true,
                        FactionRelation.UNCONTACTED,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        MORGRUL,
                        Optional.of(MIRACH_3),
                        true,
                        FactionRelation.HOSTILE,
                        20,
                        Set.of(UnitClass.HUNTER, UnitClass.STARFIGHTER, UnitClass.DESTROYER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        KALL,
                        Optional.of(PHOENIX_3),
                        true,
                        FactionRelation.ALLIED,
                        20,
                        Set.of(UnitClass.HUNTER, UnitClass.DESTROYER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        PHELONIAN,
                        Optional.of(PHOENIX_5),
                        true,
                        FactionRelation.NEUTRAL,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        LISONIAN,
                        Optional.of(ANTARES_2),
                        true,
                        FactionRelation.UNCONTACTED,
                        20,
                        Set.of(UnitClass.HUNTER, UnitClass.STARFIGHTER, UnitClass.DESTROYER),
                        100_000,
                        IntelligenceReportLevel.NONE));
        var politics = new Politics(holdings, factions);

        var forces = CoreForceBuilders.forces(
                List.of(),
                List.of(new IndexedLocalForce(1L, LocalForce.of(HOME, UnitCounts.zero(), 10))),
                List.of(),
                List.of(new IndexedForeignForce(
                        MORGRUL.value(),
                        1L,
                        new ForeignForce(
                                Optional.of(JADE),
                                ForeignForceMission.STATIONED,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.values()[nextMission],
                                0,
                                1,
                                trooperCounts(10)))),
                1L,
                Map.of("morgrul", 10L, "kall", 10L, "phelonian", 10L),
                0L,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.None());

        var bodyKnown = new ArrayList<BodyKnowledge>();
        var names = new LinkedHashMap<BodyRef, String>();
        var pk = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        for (BodyDefinition b : catalogue.bodies()) {
            BodyRef ref = b.location();
            bodyKnown.add(new BodyKnowledge(ref, HOME.equals(ref) || JADE.equals(ref), 100, true));
            names.put(ref, ref.toBodyId().value());
            if (ref instanceof BodyRef.Planet p && !pk.containsKey(p)) {
                pk.put(p, p.system().equals(AMNESTY) ? PlanetKnowledge.EXPLORED : PlanetKnowledge.HIDDEN);
            }
        }
        var universe = new UniverseKnowledge(
                names,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        PHOENIX,
                        SystemKnowledge.DISCOVERED,
                        MIRACH,
                        SystemKnowledge.DISCOVERED,
                        ANTARES,
                        SystemKnowledge.DISCOVERED),
                pk,
                bodyKnown);

        var expMap = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole r : StaffRole.values()) {
            expMap.put(r, 0);
        }
        var personnelSnap = new PersonnelSnapshot(
                new EnumMap<>(StaffRole.class),
                expMap,
                new DisciplineLevels(4, 4, 4, 2),
                List.of(),
                Optional.empty(),
                0);

        var techStates = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionDefinition def : catalogue.inventions()) {
            techStates.put(def.id(), ResearchKnowledge.UNKNOWN);
            researchWork.put(def.id().value(), 10_000);
        }
        var tech = new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(), techStates);

        var coloniesMap = new LinkedHashMap<BodyRef, ColonyState>();
        coloniesMap.put(HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE));
        if (playerOwnsJade) {
            coloniesMap.put(JADE, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE));
        }
        var retainedColonyEntries = new ArrayList<OpeningRecords.Colony>();
        var colonyDetails = new ArrayList<ColonyDetail>();
        RetainedEconomyState.exportColonies(coloniesMap, retainedColonyEntries, colonyDetails);

        var records = new OpeningRecords(
                retainedColonyEntries,
                List.of(),
                Map.of(),
                List.of(),
                researchWork,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of());
        var storyClocks = StoryClockState.builder()
                .jaanosianMeeting1Done(true)
                .jaanosianMeeting2Done(true)
                .jaanosianSosDone(true)
                .jaanosianFallDone(true)
                .morgrulAttack1Done(true)
                .morgrulAttack2Done(true)
                .firstBattleWon(true)
                .build();
        var economy = RetainedEconomyState.builder()
                .treasuryCarry(0)
                .remoteOres(Map.of())
                .storageAlertState(List.of())
                .colonyDetails(colonyDetails)
                .personnel(personnelSnap)
                .spaceLocal(SpaceLocalSnapshot.empty())
                .selectedBody(HOME)
                .activeResearchId("")
                .satelliteTheftDone(false)
                .satelliteTheftTimer(0)
                .reconDetails(List.of())
                .messages(List.of())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId("")
                .selectedPlanetForceId("")
                .storyClocks(storyClocks)
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .build();
        var init = new InitialisedCampaign(
                UUID.nameUUIDFromBytes("ground-defence-workflow-test".getBytes()),
                HeroId.HERO_ONE,
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                random,
                6_000,
                new GameDate(2927, 1, 1, 23),
                0,
                200_000L,
                OreAmounts.ZERO,
                100,
                1,
                universe,
                OrderedEntityRegistry.create(EntityKind.FACILITY),
                tech,
                new StrategicState(politics, forces, records, economy));

        var lock = new SessionLock();
        var campaign = new CampaignState(lock, init, catalogue);
        return lock.supplyLocked(() -> campaign.toSnapshot(
                0L,
                catalogue,
                NavigationScreen.COMMAND_ROOM,
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                Context.RUNNING));
    }

    private static UnitCounts trooperCounts(int count) {
        var counts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            counts.put(uc, uc == UnitClass.TROOPER ? count : 0);
        }
        return new UnitCounts(counts);
    }
}
