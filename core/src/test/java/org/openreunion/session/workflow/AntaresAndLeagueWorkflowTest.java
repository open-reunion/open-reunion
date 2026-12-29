package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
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
import org.junit.jupiter.params.provider.EnumSource;
import org.openreunion.colonies.ColonyState;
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
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.ColonyDetail;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.stores.OreStock;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class AntaresAndLeagueWorkflowTest {
    private static final int MAX_DRAIN_NOTICES = 64;

    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId PHOENIX = new SystemId("phoenix");
    private static final SystemId MIRACH = new SystemId("mirach");
    private static final SystemId ANTARES = new SystemId("antares");
    private static final SystemId ORIONIS = new SystemId("orionis");
    private static final SystemId LYRAE = new SystemId("lyrae");

    private static final BodyRef.Planet AMNESTY_2 = BodyRef.planet(AMNESTY, 2);
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef.Moon APOLLO = BodyRef.moon(AMNESTY, 5, 1);
    private static final BodyRef.Planet MIRACH_3 = BodyRef.planet(MIRACH, 3);
    private static final BodyRef.Planet ANTARES_1 = BodyRef.planet(ANTARES, 1);
    private static final BodyRef.Moon ANTARES_1_M1 = BodyRef.moon(ANTARES, 1, 1);
    private static final BodyRef.Planet ANTARES_2 = BodyRef.planet(ANTARES, 2);
    private static final BodyRef.Planet ANTARES_3 = BodyRef.planet(ANTARES, 3);
    private static final BodyRef.Planet ORIONIS_1 = BodyRef.planet(ORIONIS, 1);
    private static final BodyRef.Planet ORIONIS_2 = BodyRef.planet(ORIONIS, 2);
    private static final BodyRef.Planet LYRAE_1 = BodyRef.planet(LYRAE, 1);
    private static final BodyRef.Planet LYRAE_2 = BodyRef.planet(LYRAE, 2);

    private static final FactionId ERAN = new FactionId("eran");
    private static final FactionId LISONIAN = new FactionId("lisonian");
    private static final FactionId UNDORLING = new FactionId("undorling");
    private static final FactionId HIRACHI = new FactionId("hirachi");
    private static final FactionId DRUEDIAN = new FactionId("druedian");

    private static final InventionId SOLAR_PLANT = new InventionId("solar-plant");
    private static final InventionId AIRCRAFT = new InventionId("aircraft");
    private static final InventionId ION_CANNON = new InventionId("ion-cannon");
    private static final InventionId SPY_SATELLITE = new InventionId("spy-satellite");
    private static final FacilityTypeId OBSERVATORY = new FacilityTypeId("observatory");
    private static final FacilityTypeId COMMAND_CENTRE = new FacilityTypeId("command-centre");
    private static final FacilityTypeId WINDTRAP = new FacilityTypeId("windtrap");
    private static final FacilityTypeId ENERGY_SHIELD = new FacilityTypeId("energy-shield");

    @Test
    @DisplayName("First Antares exploration starts 50-hour warning and Solar Plant idea without restarting on revisit")
    void firstAntaresExplorationStartsWarningAndSolarPlantWithoutRestart() {
        DefinitionCatalogue catalogue = createCatalogue();
        var probeFleet = new PlayerFleet(
                "Explorer",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.SystemStar(ANTARES),
                0,
                0,
                1,
                FleetComposition.empty()
                        .withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0))
                        .withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        var revisitFleet = new PlayerFleet(
                "Followup",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.SystemStar(ANTARES),
                0,
                0,
                3,
                FleetComposition.empty()
                        .withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0))
                        .withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        var random = new ScriptedRandom();
        random.queue(70, 29);
        TestRig rig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.DISCOVERED,
                        ORIONIS,
                        SystemKnowledge.HIDDEN,
                        LYRAE,
                        SystemKnowledge.HIDDEN),
                List.of(probeFleet, revisitFleet),
                List.of(),
                Map.of(),
                List.of(new Politics.Holding(HOME, new Politics.Player(), true)),
                Map.of(SOLAR_PLANT, ResearchKnowledge.UNKNOWN),
                defaultFactions(),
                StoryClockState.empty(),
                SpaceLocalState.initial(),
                ImprovementSelections.allOff(),
                100_000L,
                random);

        advanceAndAckAll(rig);

        StoryClockState afterFirst = rig.lock.supplyLocked(() -> rig.campaign.storyClocks());
        assertThat(afterFirst.antaresWarnTimer()).isEqualTo(50);
        assertThat(afterFirst.antaresWarned()).isFalse();
        assertThat(active(rig).economy().starMap().systemKnowledge().get("antares"))
                .isEqualTo(SystemKnowledge.EXPLORED);
        int ideaHoursAfterFirst =
                rig.lock.supplyLocked(() -> rig.campaign.technology().ideaHours(SOLAR_PLANT));
        assertThat(ideaHoursAfterFirst).isEqualTo(179);

        rig.lock.runLocked(
                () -> rig.campaign.setTestStoryClocks(storyClocksWith(false, 19, false, false, 0, false, 0)));

        advanceAndAckAll(rig);
        advanceAndAckAll(rig);

        StoryClockState afterRevisit = rig.lock.supplyLocked(() -> rig.campaign.storyClocks());
        assertThat(afterRevisit.antaresWarnTimer()).isEqualTo(19);
        int ideaHoursAfterRevisit =
                rig.lock.supplyLocked(() -> rig.campaign.technology().ideaHours(SOLAR_PLANT));
        assertThat(ideaHoursAfterRevisit).isEqualTo(177);
    }

    @Test
    @DisplayName(
            "Warning countdown requires a live powered Observatory in Antares regardless of owner, and destruction ticks without Observatory")
    void observatoryGatingForWarningAndSameVisitDestructionDecrement() {
        DefinitionCatalogue catalogue = createCatalogue();
        StoryClockState initialClocks = storyClocksWith(false, 5, false, false, 0, false, 0);

        // Observatory in Amnesty, unfinished in Antares, unpowered in Antares do not decrement warning timer.
        var nonQualifyingFacilities = List.of(
                new FacilityInstallation(
                        OBSERVATORY,
                        new FacilityInstallation.Site(HOME, 0, 0),
                        new FacilityInstallation.Work(0, 100),
                        new FacilityInstallation.Operation(true, 0, 0, 100)),
                new FacilityInstallation(
                        OBSERVATORY,
                        new FacilityInstallation.Site(ANTARES_1, 0, 0),
                        new FacilityInstallation.Work(3, 100),
                        new FacilityInstallation.Operation(true, 0, 0, 100)),
                new FacilityInstallation(
                        OBSERVATORY,
                        new FacilityInstallation.Site(ANTARES_1, 4, 0),
                        new FacilityInstallation.Work(0, 100),
                        new FacilityInstallation.Operation(false, 0, 0, 100)));

        TestRig noMatchRig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.HIDDEN,
                        LYRAE,
                        SystemKnowledge.HIDDEN),
                List.of(),
                nonQualifyingFacilities,
                Map.of(),
                List.of(new Politics.Holding(HOME, new Politics.Player(), true)),
                Map.of(),
                defaultFactions(),
                initialClocks,
                SpaceLocalState.initial(),
                ImprovementSelections.allOff(),
                100_000L,
                new ScriptedRandom());
        advanceAndAckAll(noMatchRig);
        assertThat(noMatchRig.lock.supplyLocked(
                        () -> noMatchRig.campaign.storyClocks().antaresWarnTimer()))
                .isEqualTo(5);

        // Finished powered Observatory on an Antares moon owned by Erans ticks warning down.
        var moonObservatory = List.of(new FacilityInstallation(
                OBSERVATORY,
                new FacilityInstallation.Site(ANTARES_1_M1, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100)));
        var random = new ScriptedRandom();
        TestRig moonObsRig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.HIDDEN,
                        LYRAE,
                        SystemKnowledge.HIDDEN),
                List.of(),
                moonObservatory,
                Map.of(),
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(ANTARES_1_M1, new Politics.Foreign(ERAN), false)),
                Map.of(),
                defaultFactions(),
                storyClocksWith(false, 1, false, false, 0, false, 0),
                SpaceLocalState.initial(),
                ImprovementSelections.allOff(),
                100_000L,
                random);

        advanceHourWaitNoAck(moonObsRig);
        PendingNoticeView notice = active(moonObsRig).pendingNotice();
        assertThat(notice).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
            assertThat(line.lineNumber()).isEqualTo(25);
        });
        StoryClockState beforeAck = moonObsRig.lock.supplyLocked(() -> moonObsRig.campaign.storyClocks());
        assertThat(beforeAck.antaresWarned()).isTrue();
        assertThat(beforeAck.antaresRescueTalkArmed()).isTrue();
        assertThat(beforeAck.antaresDestroyTimer()).isZero();

        random.queue(100, 42);
        assertApplied(moonObsRig, new GameCommand.AcknowledgeNotice(noticeIdOf(notice)));

        // Step 17 sampled 1000 + 42 = 1042, and Step 18 immediately decremented to 1041 in the same early visit.
        StoryClockState afterAck = moonObsRig.lock.supplyLocked(() -> moonObsRig.campaign.storyClocks());
        assertThat(afterAck.antaresDestroyTimer()).isEqualTo(1041);
    }

    @Test
    @DisplayName(
            "Arrival at intact Antares colony triggers rescue line 45, Talk 9, and sets 560+word(10) without second change")
    void rescueArrivalConsumesArmTriggersTalk9AndSetsFixedDestructionClock() {
        DefinitionCatalogue catalogue = createCatalogue();
        var carrierFleet = new PlayerFleet(
                "Rescue Carrier",
                FleetKind.CARRIER,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.Body(ANTARES_2),
                0,
                0,
                1,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        var eransHomeColony = Map.<BodyRef, ColonyState>of(
                ANTARES_2, ColonyState.founded(5_000, 20, 3, 25.0, ColonyHazardState.NONE));
        StoryClockState armedClocks = storyClocksWith(true, 0, true, false, 999, false, 0);

        var allyRandom = new ScriptedRandom();
        TestRig allyRig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.HIDDEN,
                        LYRAE,
                        SystemKnowledge.HIDDEN),
                List.of(carrierFleet),
                List.of(),
                eransHomeColony,
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(ANTARES_2, new Politics.Foreign(ERAN), true)),
                Map.of(),
                defaultFactions(),
                armedClocks,
                SpaceLocalState.initial(),
                ImprovementSelections.allOff(),
                100_000L,
                allyRandom);

        advanceHourWaitNoAck(allyRig);
        PendingNoticeView line45 = active(allyRig).pendingNotice();
        assertThat(line45).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
            assertThat(line.lineNumber()).isEqualTo(45);
        });
        assertThat(allyRig.lock.supplyLocked(
                        () -> allyRig.campaign.storyClocks().antaresRescueTalkArmed()))
                .isFalse();

        allyRandom.queue(10, 6);
        assertApplied(allyRig, new GameCommand.AcknowledgeNotice(noticeIdOf(line45)));
        assertThat(screenOf(allyRig)).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(allyRig.lock.supplyLocked(
                        () -> allyRig.campaign.storyClocks().antaresDestroyTimer()))
                .isEqualTo(566);

        // Talk 9 q1 -> q2 -> q3 allies Eran, unlocks Eran Space Local patron, and keeps timer at 566.
        assertApplied(allyRig, new GameCommand.AnswerAlienTalk(1));
        assertApplied(allyRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(allyRig, new GameCommand.AnswerAlienTalk(2));
        assertApplied(allyRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(allyRig, new GameCommand.AnswerAlienTalk(3));
        assertThat(active(allyRig).economy().diplomacy().contactedFactions().stream()
                        .filter(f -> f.factionId().equals("eran"))
                        .findFirst()
                        .orElseThrow()
                        .relation())
                .isEqualTo(FactionRelation.ALLIED);
        assertThat(active(allyRig).economy().spaceLocal().availability().get(LocalActor.ERAN))
                .isEqualTo(2);

        assertApplied(allyRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(screenOf(allyRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        PendingNoticeView line46 = active(allyRig).pendingNotice();
        assertThat(line46).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
            assertThat(line.lineNumber()).isEqualTo(46);
        });
        assertApplied(allyRig, new GameCommand.AcknowledgeNotice(noticeIdOf(line46)));
        assertThat(allyRig.lock.supplyLocked(
                        () -> allyRig.campaign.storyClocks().antaresDestroyTimer()))
                .isEqualTo(566);

        // Refuse branch leaves Eran patron unavailable and emits no line 46.
        var refuseRandom = new ScriptedRandom();
        TestRig refuseRig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.HIDDEN,
                        LYRAE,
                        SystemKnowledge.HIDDEN),
                List.of(carrierFleet),
                List.of(),
                eransHomeColony,
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(ANTARES_2, new Politics.Foreign(ERAN), true)),
                Map.of(),
                defaultFactions(),
                armedClocks,
                SpaceLocalState.initial(),
                ImprovementSelections.allOff(),
                100_000L,
                refuseRandom);
        advanceHourWaitNoAck(refuseRig);
        refuseRandom.queue(10, 4);
        assertApplied(
                refuseRig,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(refuseRig).pendingNotice())));
        assertThat(refuseRig.lock.supplyLocked(
                        () -> refuseRig.campaign.storyClocks().antaresDestroyTimer()))
                .isEqualTo(564);
        assertApplied(refuseRig, new GameCommand.AnswerAlienTalk(1));
        assertApplied(refuseRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(refuseRig, new GameCommand.AnswerAlienTalk(2));
        assertApplied(refuseRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(refuseRig, new GameCommand.AnswerAlienTalk(4));
        assertThat(active(refuseRig).economy().spaceLocal().availability().get(LocalActor.ERAN))
                .isEqualTo(1);
        assertApplied(refuseRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(screenOf(refuseRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(active(refuseRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(refuseRig.lock.supplyLocked(
                        () -> refuseRig.campaign.storyClocks().antaresDestroyTimer()))
                .isEqualTo(564);
    }

    @ParameterizedTest(name = "Screen {0} evacuates to Command Room before System 4 annihilation")
    @EnumSource(
            value = NavigationScreen.class,
            names = {
                "COLONY_SURFACE",
                "COLONY_INFO",
                "CARGO_MANIFEST",
                "SHIP_INFO",
                "FLEET_CONTROL",
                "GROUP_COMPOSITION",
                "TRADE_ROUTE_INSPECTOR"
            })
    @DisplayName(
            "Destruction warning line 27 evacuates all affected screens before wiping Antares regardless of system")
    void destructionEvacuatesAffectedScreenEvenWhenDifferentSystemSelected(NavigationScreen screenToOccupy) {
        DefinitionCatalogue catalogue = createCatalogue();
        var antaresFleet = new PlayerFleet(
                "Doomed Antares",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(ANTARES_1),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        var homeTradeFleet = new PlayerFleet(
                "Home Trader",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                new FleetDestination.Body(HOME),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        TestRig rig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.HIDDEN,
                        LYRAE,
                        SystemKnowledge.HIDDEN),
                List.of(antaresFleet, homeTradeFleet),
                List.of(),
                Map.of(ANTARES_1, ColonyState.founded(4_000, 20, 3, 25.0, new ColonyHazardState.ActiveDisease(37))),
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(ANTARES_1, new Politics.Player(), false),
                        new Politics.Holding(ANTARES_2, new Politics.Foreign(ERAN), true)),
                Map.of(),
                defaultFactions(),
                storyClocksWith(true, 0, false, false, 1, false, 0),
                SpaceLocalState.initial(),
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                100_000L,
                new ScriptedRandom());

        // Open target screen while HOME (system 1) is selected, NOT Antares.
        rig.lock.runLocked(() -> {
            rig.campaign.selectBody(HOME.taggedKey());
            rig.preState.activeScreen(screenToOccupy);
            rig.campaign.syncScreen(screenToOccupy);
        });
        assertThat(screenOf(rig)).isEqualTo(screenToOccupy);

        advanceHourWaitNoAck(rig);
        PendingNoticeView line27 = active(rig).pendingNotice();
        assertThat(line27).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
            assertThat(line.lineNumber()).isEqualTo(27);
        });

        assertThat(screenOf(rig)).isEqualTo(screenToOccupy);

        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(line27)));
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(rig).economy().diplomacy().activeAlienScene()).isEqualTo(7);
        assertThat(active(rig).economy().starMap().antaresDestroyed()).isTrue();
        assertThat(active(rig).economy().selectedBodyId()).isEqualTo(HOME.taggedKey());
        assertThat(active(rig).economy().mainComputer().rows())
                .noneMatch(r -> r.bodyId().startsWith("antares."));
        assertApplied(rig, new GameCommand.DismissAlienScene());
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    @ParameterizedTest(name = "Overlay {0} defensively closes to Command Room before System 4 annihilation")
    @EnumSource(
            value = NavigationScreen.class,
            names = {"COLONISATION", "DESTINATION_PICKER", "NEW_FLEET_GROUP"})
    @DisplayName("Destruction warning line 27 defensively closes open overlay screens before annihilation")
    void destructionDefensivelyClosesOverlayScreens(NavigationScreen overlayScreen) {
        DefinitionCatalogue catalogue = createCatalogue();
        var homeFleet = new PlayerFleet(
                "Home Guard",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(HOME),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        TestRig rig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.HIDDEN,
                        LYRAE,
                        SystemKnowledge.HIDDEN),
                List.of(homeFleet),
                List.of(),
                Map.of(),
                List.of(new Politics.Holding(HOME, new Politics.Player(), true)),
                Map.of(),
                defaultFactions(),
                storyClocksWith(true, 0, false, false, 1, false, 0),
                SpaceLocalState.initial(),
                ImprovementSelections.allOff(),
                100_000L,
                new ScriptedRandom());

        // Arm the overlay screen while line 27 fires at next hour.
        advanceHourWaitNoAck(rig);
        PendingNoticeView line27 = active(rig).pendingNotice();
        assertThat(line27).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, l -> {
            assertThat(l.lineNumber()).isEqualTo(27);
        });
        rig.lock.runLocked(() -> {
            rig.preState.activeScreen(overlayScreen);
            rig.campaign.syncScreen(overlayScreen);
        });
        assertThat(screenOf(rig)).isEqualTo(overlayScreen);

        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(line27)));
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(rig).economy().diplomacy().activeAlienScene()).isEqualTo(7);
        assertThat(active(rig).economy().starMap().antaresDestroyed()).isTrue();
        assertThat(active(rig).economy().selectedBodyId()).isEqualTo(HOME.taggedKey());
        assertThat(active(rig).economy().mainComputer().rows())
                .noneMatch(r -> r.bodyId().startsWith("antares."));
        assertApplied(rig, new GameCommand.DismissAlienScene());
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    @Test
    @DisplayName(
            "Annihilation wipes System 4 assets, preserves disease/knowledge, keeps Eran alive without currentHome, retargets inbound fleets, handles deferred save and blocks post-destruction commands")
    void fullAnnihilationSemanticsDeferredSaveAndPostDestructionRejections() {
        DefinitionCatalogue catalogue = createCatalogue();
        var inboundFleet = new PlayerFleet(
                "Inbound Salvage",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.Body(ANTARES_2),
                0,
                0,
                25,
                FleetComposition.empty().withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0)),
                new FleetCargo(
                        new OreStock(0, 0, 0, 0, 250, 0), FleetCargo.empty().items()));
        var stationaryAntaresFleet = new PlayerFleet(
                "Antares Orbit",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(ANTARES_1),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        var mirachFleet = new PlayerFleet(
                "Mirach Guard",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(MIRACH_3),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(3, 0, 0, 0, 0)),
                FleetCargo.empty());

        var antaresFacility = new FacilityInstallation(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(ANTARES_1, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        ColonyState antaresColony = ColonyState.restore(
                true,
                false,
                0,
                6_500,
                0,
                0,
                20,
                0,
                false,
                3,
                25.0,
                0,
                new ColonyHazardState.ActiveDisease(42),
                8,
                Map.of());
        ColonyState eranColony = ColonyState.founded(7_000, 20, 3, 25.0, ColonyHazardState.NONE);
        var lisonianForces = List.of(
                new LisonianForeignEntry(
                        1L,
                        new ForeignForce(
                                Optional.of(ANTARES_1),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(UnitClass.HUNTER, 2))),
                new LisonianForeignEntry(
                        2L,
                        new ForeignForce(
                                Optional.empty(),
                                ForeignForceMission.NONE,
                                ForeignForceActivity.DORMANT,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new LisonianForeignEntry(
                        3L,
                        new ForeignForce(
                                Optional.empty(),
                                ForeignForceMission.NONE,
                                ForeignForceActivity.DORMANT,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new LisonianForeignEntry(
                        4L,
                        new ForeignForce(
                                Optional.empty(),
                                ForeignForceMission.NONE,
                                ForeignForceActivity.DORMANT,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new LisonianForeignEntry(
                        5L,
                        new ForeignForce(
                                Optional.of(LYRAE_1),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(UnitClass.DESTROYER, 1))));

        TestRig rig = buildDetailedAnnihilationRig(
                catalogue,
                List.of(inboundFleet, stationaryAntaresFleet, mirachFleet),
                List.of(antaresFacility),
                Map.of(ANTARES_1, antaresColony, ANTARES_2, eranColony),
                lisonianForces,
                ImprovementSelections.allOff());

        assertApplied(rig, new GameCommand.SelectBody(ANTARES_1.taggedKey()));
        assertApplied(rig, new GameCommand.RequestSave(2, "save-pre-annihilation"));
        SaveStorage.LoadResult preLoaded = rig.saves.read(new SaveSlot.ManualSlot(2), catalogue);
        assertThat(preLoaded).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        CampaignSnapshot preSnap = ((SaveStorage.LoadResult.Loaded) preLoaded).snapshot();
        assertThat(preSnap.strategic().economy().starterTasks())
                .anySatisfy(
                        t -> assertThat(t).isEqualTo(new ColonySetupTask(ANTARES_1, true, List.of(1, 0, 0, 0, 0, 0))))
                .anySatisfy(t -> assertThat(t)
                        .isEqualTo(
                                ColonySetupTask.inactive(ANTARES_3, List.of(true, false, false, false, false, false))))
                .anySatisfy(t -> assertThat(t).isEqualTo(new ColonySetupTask(APOLLO, true, List.of(0, 4, 0, 0, 0, 0))));
        assertApplied(rig, new GameCommand.OpenColonyInfo());
        advanceHourWaitNoAck(rig);
        PendingNoticeView line27 = active(rig).pendingNotice();
        assertThat(line27).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
            assertThat(line.lineNumber()).isEqualTo(27);
        });
        // While line 27 awaits ACK, story flag is committed and warn timer cleared, but occupied assets still exist.
        StoryClockState whilePending = rig.lock.supplyLocked(() -> rig.campaign.storyClocks());
        assertThat(whilePending.antaresDestroyed()).isTrue();
        assertThat(whilePending.antaresWarnTimer()).isZero();
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COLONY_INFO);
        assertThat(active(rig).economy().selectedBodyId()).isEqualTo(ANTARES_1.taggedKey());
        assertThat(active(rig).economy().starMap().antaresDestroyed()).isFalse();
        assertThat(active(rig).economy().mainComputer().rows())
                .anyMatch(r -> ANTARES_1.taggedKey().equals(r.bodyId()));
        assertThat(active(rig).economy().fleets().playerFleets()).hasSize(3);

        // Request manual save during line 27 -> deferred until settled after Scene 7.
        assertApplied(rig, new GameCommand.RequestSave(1, "save-post-annihilation"));
        assertThat(rig.saves.read(new SaveSlot.ManualSlot(1), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Failed.class);

        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(line27)));
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(rig).economy().diplomacy().activeAlienScene()).isEqualTo(7);
        assertThat(active(rig).economy().starMap().antaresDestroyed()).isTrue();
        assertThat(active(rig).economy().selectedBodyId()).isEqualTo(HOME.taggedKey());
        assertThat(active(rig).economy().mainComputer().rows())
                .noneMatch(r -> r.bodyId().startsWith("antares."));
        assertThat(rig.saves.read(new SaveSlot.ManualSlot(1), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Failed.class);

        assertApplied(rig, new GameCommand.DismissAlienScene());
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);

        SaveStorage.LoadResult loaded = rig.saves.read(new SaveSlot.ManualSlot(1), catalogue);
        assertThat(loaded).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        CampaignSnapshot snap = ((SaveStorage.LoadResult.Loaded) loaded).snapshot();

        // Antares holdings, facilities, starter tasks, remote ores, stationary fleets gone.
        assertThat(snap.facilities().stream()
                        .noneMatch(f ->
                                ANTARES.equals(f.installation().site().body().system())))
                .isTrue();
        assertThat(snap.strategic().economy().starterTasks().stream()
                        .noneMatch(t -> ANTARES.equals(t.body().system())))
                .isTrue();
        assertThat(snap.strategic().politics().ownerOf(ANTARES_1)).isEmpty();
        assertThat(snap.strategic().politics().ownerOf(ANTARES_2)).isEmpty();
        assertThat(snap.strategic().economy().remoteOres().keySet().stream().noneMatch(b -> ANTARES.equals(b.system())))
                .isTrue();

        // Eran survives without currentHome while keeping relation.
        Politics.Faction postEran = snap.strategic().politics().faction(ERAN).orElseThrow();
        assertThat(postEran.alive()).isTrue();
        assertThat(postEran.currentHome()).isEmpty();
        assertThat(postEran.relation()).isEqualTo(FactionRelation.NEUTRAL);

        // Foreign force slots preserve Lisonian slot 5 at Lyrae while slot 1 is cleared dormant.
        assertThat(snap.strategic()
                        .forces()
                        .foreignForce(LISONIAN, 1)
                        .orElseThrow()
                        .location())
                .isEmpty();
        assertThat(snap.strategic()
                        .forces()
                        .foreignForce(LISONIAN, 5)
                        .orElseThrow()
                        .location())
                .contains(LYRAE_1);

        // Historical survey/info & independent body-local disease clock preserved on unfunded Antares row.
        assertThat(snap.universe().knownBodies().stream()
                        .filter(bk -> bk.body().equals(ANTARES_1))
                        .findFirst()
                        .orElseThrow()
                        .infoLevel())
                .isEqualTo(45);
        OpeningRecords.Colony antaresRecord = snap.strategic().records().colonies().stream()
                .filter(c -> ANTARES_1.toBodyId().value().equals(c.body()))
                .findFirst()
                .orElseThrow();
        assertThat(antaresRecord.founded()).isFalse();
        assertThat(antaresRecord.hazard()).isEqualTo(new ColonyHazardState.ActiveDisease(42));
        ColonyDetail antaresDetail = snap.strategic().economy().colonyDetails().stream()
                .filter(d -> d.body().equals(ANTARES_1))
                .findFirst()
                .orElseThrow();
        assertThat(antaresDetail.diseaseEligibleHours()).isEqualTo(8);

        // Inbound fleet retargeted to HOME with cargo intact; stationary Antares fleet dropped; Mirach fleet kept.
        assertThat(snap.strategic().forces().playerFleets()).hasSize(2);
        PlayerFleet survivedInbound = snap.strategic().forces().playerFleets().stream()
                .map(OrderedEntityRegistry.Entry::value)
                .filter(f -> "Inbound Salvage".equals(f.name()))
                .findFirst()
                .orElseThrow();
        assertThat(survivedInbound.status()).isEqualTo(FleetStatus.APPROACHING_JUMP);
        assertThat(survivedInbound.targetBody()).contains(HOME);
        assertThat(survivedInbound.cargo().ores().raenium()).isEqualTo(250);
        assertThat(active(rig).economy().selectedBodyId()).isEqualTo(HOME.taggedKey());

        // Main Computer omits Antares; Spy omits Eran topic; Antares targeting commands are rejected.
        assertThat(active(rig).economy().mainComputer().rows().stream()
                        .noneMatch(r -> r.bodyId().startsWith("antares.")))
                .isTrue();
        assertApplied(rig, new GameCommand.OpenSpaceLocal());
        assertApplied(rig, new GameCommand.OpenLocalActor(LocalActor.SPY));
        assertApplied(rig, new GameCommand.ChooseLocalQuestion(9));
        assertApplied(rig, new GameCommand.AcknowledgeLocalReply());
        PendingOfferView.Active spyOffer =
                (PendingOfferView.Active) active(rig).economy().spaceLocal().pendingOffer();
        assertThat(spyOffer.menuIndex()).isEqualTo(6);
        assertThat(spyOffer.questions()).contains(14).doesNotContain(13);
        assertApplied(rig, new GameCommand.CloseLocalDialogue());
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());

        assertRejected(rig, new GameCommand.SelectBody(ANTARES_1.taggedKey()));
        assertRejected(rig, new GameCommand.PlaceFacility("command-centre", ANTARES_1.taggedKey(), 0, 0, false));
        assertRejected(rig, new GameCommand.DeployMinerDroid(ANTARES_1.taggedKey()));
        assertRejected(rig, new GameCommand.DeployMinerStation(ANTARES_1.taggedKey()));
        assertRejected(rig, new GameCommand.DeployStockSatellite(ANTARES_1.taggedKey()));
        assertRejected(rig, new GameCommand.DeployCarriedSatellite(ANTARES_1.taggedKey()));
        assertRejected(rig, new GameCommand.DeploySpySatellite(ANTARES_1.taggedKey()));
        assertRejected(rig, new GameCommand.DeploySpyShip(ANTARES_2.taggedKey()));
        assertRejected(rig, new GameCommand.DeploySolarSatellite(ANTARES_1.taggedKey()));
        assertRejected(rig, new GameCommand.OpenColonisation(ANTARES_1.taggedKey()));

        String mirachFleetId = snap.strategic().forces().playerFleets().stream()
                .filter(e -> "Mirach Guard".equals(e.value().name()))
                .findFirst()
                .orElseThrow()
                .id()
                .sequenceDecimal();
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.SelectFleetGroup(mirachFleetId));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertRejected(rig, new GameCommand.OrderFleetInterstellarMove(mirachFleetId, ANTARES.value()));
        assertRejected(rig, new GameCommand.OrderFleetMove(mirachFleetId, ANTARES_1.taggedKey()));
        assertApplied(rig, new GameCommand.CancelDestinationPicker());
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());

        // Operating Apollo continues ticking cleanly for 10 post-destruction hours while Antares stays purged.
        assertThat(snap.facilities().stream()
                        .anyMatch(f -> APOLLO.equals(f.installation().site().body())))
                .isTrue();
        for (int h = 0; h < 10; h++) {
            advanceAndAckAll(rig);
        }
        assertThat(active(rig).economy().starterTasks()).isEmpty();
        BodyEconomyView apolloAfter = active(rig).economy().bodies().stream()
                .filter(b -> APOLLO.taggedKey().equals(b.bodyId()))
                .findFirst()
                .orElseThrow();
        assertThat(apolloAfter.ownedByPlayer()).isTrue();
        assertThat(active(rig).economy().facilities().stream()
                        .filter(f -> APOLLO.taggedKey().equals(f.bodyId()))
                        .map(FacilityView::typeId))
                .contains("windtrap");

        // Reload post-destruction snapshot cleanly via live Disk LoadSave.
        assertApplied(rig, new GameCommand.OpenCampaignDisk());
        assertApplied(rig, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(active(rig).economy().mainComputer().rows().stream()
                        .noneMatch(r -> r.bodyId().startsWith("antares.")))
                .isTrue();
    }

    @Test
    @DisplayName(
            "Destruction ends Antares trade routes cleanly under Improvement ON and freezes surviving routes under Improvement OFF")
    void destructionTradeRouteInvalidationVsDisabledImprovementFreeze() {
        DefinitionCatalogue catalogue = createCatalogue();
        var antaresTrader = new PlayerFleet(
                "Antares Loop",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                new FleetDestination.Body(ANTARES_1),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        var homeTrader = new PlayerFleet(
                "Home Loop",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                new FleetDestination.Body(HOME),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0)),
                new FleetCargo(
                        new OreStock(0, 50, 0, 0, 0, 0), FleetCargo.empty().items()));
        List<TradeRoute> initialRoutes = List.of(
                new TradeRoute(
                        EntityId.of(EntityKind.PLAYER_FLEET, 1L),
                        List.of(HOME, ANTARES_1),
                        1,
                        1,
                        TradeRoutePhase.FLYING,
                        0,
                        true),
                new TradeRoute(
                        EntityId.of(EntityKind.PLAYER_FLEET, 2L),
                        List.of(HOME, ANTARES_1, AMNESTY_2),
                        1,
                        1,
                        TradeRoutePhase.FLYING,
                        0,
                        true));

        TestRig onRig = buildTradeRouteDestructionRig(
                catalogue,
                List.of(antaresTrader, homeTrader),
                initialRoutes,
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true));
        advanceAndAckAll(onRig);
        assertApplied(onRig, new GameCommand.DismissAlienScene());

        assertThat(active(onRig).economy().fleets().playerFleets()).hasSize(1);
        PlayerFleet surviving = onRig.lock.supplyLocked(() -> onRig.campaign
                .diagnostics()
                .strategic()
                .forces()
                .playerFleets()
                .getFirst()
                .value());
        assertThat(surviving.cargo().ores().energon()).isEqualTo(50);
        assertThat(onRig.lock.supplyLocked(
                        () -> onRig.campaign.diagnostics().strategic().forces().tradeRoutes()))
                .isEmpty();
        List<MessageLogEntryView> endedLogs = active(onRig).economy().messages().stream()
                .filter(m -> "TRADE_ROUTE_ENDED".equals(m.kind()))
                .toList();
        assertThat(endedLogs).hasSize(2);
        assertThat(endedLogs).allSatisfy(m -> assertThat(m.bodyId()).isEqualTo(ANTARES_1.taggedKey()));

        TestRig offRig = buildTradeRouteDestructionRig(
                catalogue, List.of(antaresTrader, homeTrader), initialRoutes, ImprovementSelections.allOff());
        advanceAndAckAll(offRig);
        assertApplied(offRig, new GameCommand.DismissAlienScene());

        List<TradeRoute> offRoutes = offRig.lock.supplyLocked(
                () -> offRig.campaign.diagnostics().strategic().forces().tradeRoutes());
        assertThat(offRoutes).hasSize(1);
        assertThat(offRoutes.getFirst().fleetId()).isEqualTo(EntityId.of(EntityKind.PLAYER_FLEET, 2L));
    }

    @Test
    @DisplayName(
            "League first contact emits line 28 before attack countdown, arms 200+word(50), and runs Lisonian->Undorling->Lisonian5/6/7 launch chain")
    void leagueFirstContactWindowAndLaunchChain() {
        DefinitionCatalogue catalogue = createCatalogue();
        var scout = new PlayerFleet(
                "League Scout",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.Body(ORIONIS_1),
                0,
                0,
                1,
                FleetComposition.empty()
                        .withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0))
                        .withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        var secondScout = new PlayerFleet(
                "Undorling Scout",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.Body(LYRAE_1),
                0,
                0,
                250,
                FleetComposition.empty()
                        .withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0))
                        .withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());

        var random = new ScriptedRandom();
        TestRig rig = buildLeagueRig(catalogue, List.of(scout, secondScout), random);

        // Hour 1: arrives at Orionis 1 -> FirstContact(Lisonian).
        advanceHourWaitNoAck(rig);
        PendingNoticeView firstContact = active(rig).pendingNotice();
        assertThat(firstContact).isInstanceOfSatisfying(PendingNoticeView.FirstContact.class, fc -> {
            assertThat(fc.factionId()).isEqualTo("lisonian");
        });
        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(firstContact)));

        PendingNoticeView line28 = active(rig).pendingNotice();
        assertThat(line28).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
            assertThat(line.lineNumber()).isEqualTo(28);
        });
        assertThat(active(rig).economy().diplomacy().contactedFactions().stream()
                        .filter(f -> f.factionId().equals("lisonian"))
                        .findFirst()
                        .orElseThrow()
                        .relation())
                .isEqualTo(FactionRelation.HOSTILE);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.storyClocks().leagueFirstAttackTimer()))
                .isZero();

        random.queue(50, 21);
        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(line28)));
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.storyClocks().leagueFirstAttackTimer()))
                .isEqualTo(221);

        while (!(active(rig).pendingNotice() instanceof PendingNoticeView.None)) {
            PendingNoticeView pn2 = active(rig).pendingNotice();
            assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn2)));
        }

        // Advance to second League contact (Undorling) -> must NOT re-emit line 28 or reset timer, and Hirachi/Druedian
        // stay unmet.
        boolean seenLine28Again = false;
        for (int h = 0; h < 4; h++) {
            advanceHourWaitNoAck(rig);
            while (!(active(rig).pendingNotice() instanceof PendingNoticeView.None)) {
                PendingNoticeView curPn = active(rig).pendingNotice();
                if (curPn instanceof PendingNoticeView.StoryMessageLine s && s.lineNumber() == 28) {
                    seenLine28Again = true;
                }
                assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(curPn)));
            }
        }
        assertThat(seenLine28Again).isFalse();
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.storyClocks().leagueFirstAttackTimer()))
                .isEqualTo(217);
        assertThat(active(rig).economy().diplomacy().contactedFactions().stream()
                        .map(f -> f.factionId()))
                .doesNotContain("hirachi", "druedian");

        // Jump timer near expiry (timer = 1) -> launches Lisonian:1 to HOME, sets done=true, schedules Undorling:1 and
        // ticks it in same visit.
        rig.lock.runLocked(() -> rig.campaign.setTestStoryClocks(storyClocksWith(true, 0, false, false, 0, false, 1)));
        random.queue(500, 100);
        advanceAndAckAll(rig);

        StoryClockState launchedClocks = rig.lock.supplyLocked(() -> rig.campaign.storyClocks());
        assertThat(launchedClocks.leagueFirstAttackDone()).isTrue();
        assertThat(launchedClocks.leagueFirstAttackTimer()).isZero();
        Forces postLaunchForces = rig.lock.supplyLocked(
                () -> rig.campaign.diagnostics().strategic().forces());
        ForeignForce lisonian1 = postLaunchForces.foreignForce(LISONIAN, 1).orElseThrow();
        assertThat(lisonian1.location()).contains(HOME);
        assertThat(lisonian1.activity()).isEqualTo(ForeignForceActivity.IN_TRANSIT);
        assertThat(lisonian1.nextMission()).isEqualTo(ForeignForceMission.ASSAULT);
        assertThat(postLaunchForces.pendingLaunch())
                .isEqualTo(new PendingForeignLaunch.Scheduled(UNDORLING, 1, 1099, ForeignForceMission.ASSAULT));

        // Even if Undorling becomes allied (relation 6) before timer expiry, slot skips Undorling dispatch and still
        // chains to Lisonian:5.
        rig.lock.runLocked(() -> {
            Politics updated =
                    rig.campaign.diagnostics().strategic().politics().withRelation(UNDORLING, FactionRelation.ALLIED);
            Forces curF = rig.campaign
                    .diagnostics()
                    .strategic()
                    .forces()
                    .scheduleForeignLaunch(UNDORLING, 1, 1, ForeignForceMission.ASSAULT);
            HourSequence hs = rig.campaign.hourSequenceForTesting();
            hs.setPolitics(updated);
            hs.setForces(curF);
        });
        advanceAndAckAll(rig);
        Forces afterUndorlingSkip = rig.lock.supplyLocked(
                () -> rig.campaign.diagnostics().strategic().forces());
        assertThat(afterUndorlingSkip.foreignForce(UNDORLING, 1).orElseThrow().activity())
                .isEqualTo(ForeignForceActivity.STATIONED);
        assertThat(afterUndorlingSkip.pendingLaunch())
                .isInstanceOfSatisfying(PendingForeignLaunch.Scheduled.class, s -> {
                    assertThat(s.faction()).isEqualTo(LISONIAN);
                    assertThat(s.forceNumber()).isEqualTo(5);
                });
    }

    @Test
    @DisplayName(
            "Bartender League tip survives first attack, prioritises pirate topic, allows 4999->-1 debit, and Eran q5/q6 handles tech grants and dead-in-flight target")
    void bartenderTipAndEranJobsIncludingDeadInFlightTarget() {
        DefinitionCatalogue catalogue = createCatalogue();
        SpaceLocalState pirateOff = SpaceLocalState.initial();
        pirateOff.setAvailability(LocalActor.ERAN, 2);
        var random = new ScriptedRandom();
        TestRig tipRig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.HIDDEN,
                        ANTARES,
                        SystemKnowledge.EXPLORED),
                List.of(),
                List.of(),
                Map.of(),
                List.of(new Politics.Holding(HOME, new Politics.Player(), true)),
                Map.of(ION_CANNON, ResearchKnowledge.UNKNOWN, AIRCRAFT, ResearchKnowledge.UNKNOWN),
                leagueHostileFactions(2, 2),
                storyClocksWith(true, 0, false, false, 0, true, 0),
                pirateOff,
                ImprovementSelections.allOff(),
                4_999L,
                random);

        assertApplied(tipRig, new GameCommand.OpenSpaceLocal());
        assertApplied(tipRig, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
        PendingOfferView.Active barOffer =
                (PendingOfferView.Active) active(tipRig).economy().spaceLocal().pendingOffer();
        assertThat(barOffer.menuIndex()).isEqualTo(4);
        assertThat(barOffer.questions()).containsExactly(12, 1, 2);
        assertApplied(tipRig, new GameCommand.ChooseLocalQuestion(12));
        assertApplied(tipRig, new GameCommand.AcknowledgeLocalReply());
        PendingOfferView.Active tipMenu =
                (PendingOfferView.Active) active(tipRig).economy().spaceLocal().pendingOffer();
        assertThat(tipMenu.menuIndex()).isEqualTo(9);
        assertThat(tipMenu.questions()).containsExactly(13, 14);
        assertApplied(tipRig, new GameCommand.ChooseLocalQuestion(13));
        assertThat(active(tipRig).resources().credits()).isEqualTo(-1L);
        assertApplied(tipRig, new GameCommand.AcknowledgeLocalReply());

        // Choose Eran q6 (Undorling deal 2 -> timer 100 + 10 = 110 hours, 0 debit, busy Eran hidden).
        assertApplied(tipRig, new GameCommand.OpenLocalActor(LocalActor.ERAN));
        PendingOfferView.Active eranOffer =
                (PendingOfferView.Active) active(tipRig).economy().spaceLocal().pendingOffer();
        assertThat(eranOffer.menuIndex()).isEqualTo(2);
        assertApplied(tipRig, new GameCommand.ChooseLocalQuestion(2));
        assertApplied(tipRig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(tipRig, new GameCommand.ChooseLocalQuestion(3));
        assertApplied(tipRig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(tipRig, new GameCommand.ChooseLocalQuestion(4));
        assertApplied(tipRig, new GameCommand.AcknowledgeLocalReply());
        random.queue(100, 10);
        assertApplied(tipRig, new GameCommand.ChooseLocalQuestion(6));
        assertApplied(tipRig, new GameCommand.AcknowledgeLocalReply());
        assertThat(active(tipRig).resources().credits()).isEqualTo(-1L);
        assertApplied(tipRig, new GameCommand.ReturnToCommandRoom());

        for (int i = 0; i < 109; i++) {
            advanceAndAckAll(tipRig);
        }
        advanceHourWaitNoAck(tipRig);
        PendingNoticeView jobReturn = active(tipRig).pendingNotice();
        assertThat(jobReturn).isInstanceOfSatisfying(PendingNoticeView.LocalJobReturned.class, jr -> {
            assertThat(jr.kind()).isEqualTo("ERAN_RETURNED");
        });
        assertThat(active(tipRig).economy().diplomacy().contactedFactions().stream()
                        .filter(f -> f.factionId().equals("undorling"))
                        .findFirst()
                        .orElseThrow()
                        .relation())
                .isEqualTo(FactionRelation.ALLIED);

        assertApplied(tipRig, new GameCommand.AcknowledgeNotice(noticeIdOf(jobReturn)));
        PendingNoticeView line44 = active(tipRig).pendingNotice();
        assertThat(line44).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, l -> {
            assertThat(l.lineNumber()).isEqualTo(44);
        });
        assertApplied(tipRig, new GameCommand.AcknowledgeNotice(noticeIdOf(line44)));

        assertThat(tipRig.lock.supplyLocked(() -> tipRig.campaign.technology().knowledge(ION_CANNON)))
                .isEqualTo(ResearchKnowledge.DONE);
        assertThat(tipRig.lock.supplyLocked(() -> tipRig.campaign.technology().knowledge(AIRCRAFT)))
                .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(active(tipRig).economy().spaceLocal().availability().get(LocalActor.UNDORLING))
                .isEqualTo(2);

        // Dead-in-flight Lisonian job keeps alive == false, currentHome == empty, relation == 6, emits 40 + 43.
        SpaceLocalState inFlightDead = restoredEranMission(1, EranMissionTarget.LISONIAN);
        List<Politics.Faction> deadLisonianFactions = new ArrayList<>(leagueHostileFactions(2, 2));
        Politics eliminatedLisonian = new Politics(
                        List.of(new Politics.Holding(HOME, new Politics.Player(), true)), deadLisonianFactions)
                .eliminateFaction(LISONIAN);
        TestRig deadInFlightRig = buildRigWithPolitics(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED),
                eliminatedLisonian,
                inFlightDead,
                new ScriptedRandom());

        advanceHourWaitNoAck(deadInFlightRig);
        PendingNoticeView deadReturn = active(deadInFlightRig).pendingNotice();
        assertThat(deadReturn).isInstanceOfSatisfying(PendingNoticeView.LocalJobReturned.class, jr -> {
            assertThat(jr.kind()).isEqualTo("ERAN_RETURNED");
        });
        assertApplied(deadInFlightRig, new GameCommand.AcknowledgeNotice(noticeIdOf(deadReturn)));
        PendingNoticeView line43 = active(deadInFlightRig).pendingNotice();
        assertThat(line43).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, l -> {
            assertThat(l.lineNumber()).isEqualTo(43);
        });
        assertApplied(deadInFlightRig, new GameCommand.AcknowledgeNotice(noticeIdOf(line43)));

        Politics.Faction postDead = deadInFlightRig.lock.supplyLocked(() -> deadInFlightRig
                .campaign
                .diagnostics()
                .strategic()
                .politics()
                .faction(LISONIAN)
                .orElseThrow());
        assertThat(postDead.alive()).isFalse();
        assertThat(postDead.currentHome()).isEmpty();
        assertThat(postDead.relation()).isEqualTo(FactionRelation.ALLIED);

        // Bartender Pirate topic takes priority over League tip even when Orionis/Lyrae explored and League tip
        // unbought.
        SpaceLocalState piratePriorityState = SpaceLocalState.initial();
        piratePriorityState.setAvailability(LocalActor.PIRATE, 2);
        TestRig piratePriorityRig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED),
                List.of(),
                List.of(),
                Map.of(),
                List.of(new Politics.Holding(HOME, new Politics.Player(), true)),
                Map.of(),
                leagueHostileFactions(2, 2),
                storyClocksWith(true, 0, false, false, 0, true, 0),
                piratePriorityState,
                ImprovementSelections.allOff(),
                100_000L,
                new ScriptedRandom());
        assertApplied(piratePriorityRig, new GameCommand.OpenSpaceLocal());
        assertApplied(piratePriorityRig, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
        PendingOfferView.Active pirateMenu = (PendingOfferView.Active)
                active(piratePriorityRig).economy().spaceLocal().pendingOffer();
        assertThat(pirateMenu.menuIndex()).isEqualTo(3);

        // Eran q6 preserves already-attained DEVELOPING/DONE tech states cleanly without failing or regressing.
        SpaceLocalState inFlightUndorling = restoredEranMission(1, EranMissionTarget.UNDORLING);
        TestRig attainedTechRig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED),
                List.of(),
                List.of(),
                Map.of(),
                List.of(new Politics.Holding(HOME, new Politics.Player(), true)),
                Map.of(ION_CANNON, ResearchKnowledge.AVAILABLE, AIRCRAFT, ResearchKnowledge.DONE),
                leagueHostileFactions(2, 2),
                storyClocksWith(true, 0, false, false, 0, true, 0),
                inFlightUndorling,
                ImprovementSelections.allOff(),
                100_000L,
                new ScriptedRandom());
        advanceAndAckAll(attainedTechRig);
        assertThat(attainedTechRig.lock.supplyLocked(
                        () -> attainedTechRig.campaign.technology().knowledge(ION_CANNON)))
                .isEqualTo(ResearchKnowledge.AVAILABLE);
        assertThat(attainedTechRig.lock.supplyLocked(
                        () -> attainedTechRig.campaign.technology().knowledge(AIRCRAFT)))
                .isEqualTo(ResearchKnowledge.DONE);
    }

    @Test
    @DisplayName(
            "Competing FOREIGN_ATTACK in the same hour preserves both Scene 7 after line 27 and Talk 9 after line 45 in FIFO order")
    void competingForeignAttackSameHourPreservesScene7AndTalk9() {
        DefinitionCatalogue catalogue = createCatalogue();

        var homeDefenders = new PlayerFleet(
                "Home Defenders",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(HOME),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 1, 0, 0, 0)),
                FleetCargo.empty());
        var incomingAttack = List.of(new LisonianForeignEntry(
                1L,
                new ForeignForce(
                        Optional.of(HOME),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.STATIONED,
                        0,
                        1,
                        unitCounts(UnitClass.HUNTER, 2))));

        // Case A: line 27 (EnterAlienScene(7)) + same-hour FOREIGN_ATTACK (EnterSpaceCombat).
        TestRig destroyVsAttackRig = buildRigInternal(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.EXPLORED),
                List.of(homeDefenders),
                List.of(),
                List.of(),
                Map.of(
                        HOME,
                        ColonyState.founded(10_000, 20, 3, 25.0, ColonyHazardState.NONE),
                        ANTARES_2,
                        ColonyState.founded(5_000, 20, 3, 25.0, ColonyHazardState.NONE)),
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(ANTARES_2, new Politics.Foreign(ERAN), true)),
                List.of(),
                Map.of(),
                Map.of(),
                incomingAttack,
                new Politics(
                        List.of(
                                new Politics.Holding(HOME, new Politics.Player(), true),
                                new Politics.Holding(ANTARES_2, new Politics.Foreign(ERAN), true)),
                        defaultFactions()),
                Map.of(),
                storyClocksWith(true, 0, true, false, 1, true, 0),
                SpaceLocalState.initial(),
                ImprovementSelections.allOff(),
                100_000L,
                new ScriptedRandom());

        advanceHourWaitNoAck(destroyVsAttackRig);
        PendingNoticeView line27 = active(destroyVsAttackRig).pendingNotice();
        assertThat(line27).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, l -> {
            assertThat(l.lineNumber()).isEqualTo(27);
        });
        assertApplied(destroyVsAttackRig, new GameCommand.AcknowledgeNotice(noticeIdOf(line27)));

        PendingNoticeView attackDuringDestroy = active(destroyVsAttackRig).pendingNotice();
        assertThat(attackDuringDestroy).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, a -> {
            assertThat(a.kind()).isEqualTo("FOREIGN_ATTACK");
        });
        assertRejected(destroyVsAttackRig, new GameCommand.OpenCampaignDisk());
        assertApplied(destroyVsAttackRig, new GameCommand.AcknowledgeNotice(noticeIdOf(attackDuringDestroy)));

        // FIFO: Scene 7 arrives first; dismissing Scene 7 immediately transitions into queued Space Combat!
        assertThat(screenOf(destroyVsAttackRig)).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(destroyVsAttackRig).economy().diplomacy().activeAlienScene())
                .isEqualTo(7);
        assertRejected(destroyVsAttackRig, new GameCommand.OpenCampaignDisk());
        assertApplied(destroyVsAttackRig, new GameCommand.RequestSave(1, "save-during-queued-combat"));
        assertThat(destroyVsAttackRig.saves.read(new SaveSlot.ManualSlot(1), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Failed.class);

        assertApplied(destroyVsAttackRig, new GameCommand.DismissAlienScene());
        assertThat(screenOf(destroyVsAttackRig))
                .isIn(NavigationScreen.SPACE_COMBAT, NavigationScreen.SPACE_COMBAT_RESULT);
        if (screenOf(destroyVsAttackRig) == NavigationScreen.SPACE_COMBAT) {
            assertApplied(destroyVsAttackRig, new GameCommand.RetreatFromSpaceCombat());
        }
        var resA = active(destroyVsAttackRig).economy().spaceCombat().result();
        assertApplied(destroyVsAttackRig, new GameCommand.EndSpaceBattle(resA.battleId(), resA.resultId()));
        assertThat(screenOf(destroyVsAttackRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(destroyVsAttackRig.saves.read(new SaveSlot.ManualSlot(1), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Loaded.class);

        // Case B: line 45 (EnterAlienTalk(9)) + same-hour FOREIGN_ATTACK (EnterSpaceCombat).
        var carrierArriving = new PlayerFleet(
                "Rescue Carrier",
                FleetKind.CARRIER,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.Body(ANTARES_2),
                0,
                0,
                1,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        var talkRandom = new ScriptedRandom();
        talkRandom.queue(10, 4);
        TestRig rescueVsAttackRig = buildRigInternal(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.EXPLORED),
                List.of(homeDefenders, carrierArriving),
                List.of(),
                List.of(),
                Map.of(
                        HOME,
                        ColonyState.founded(10_000, 20, 3, 25.0, ColonyHazardState.NONE),
                        ANTARES_2,
                        ColonyState.founded(5_000, 20, 3, 25.0, ColonyHazardState.NONE)),
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(ANTARES_2, new Politics.Foreign(ERAN), true)),
                List.of(),
                Map.of(),
                Map.of(),
                incomingAttack,
                new Politics(
                        List.of(
                                new Politics.Holding(HOME, new Politics.Player(), true),
                                new Politics.Holding(ANTARES_2, new Politics.Foreign(ERAN), true)),
                        defaultFactions()),
                Map.of(),
                storyClocksWith(true, 0, true, false, 999, true, 0),
                SpaceLocalState.initial(),
                ImprovementSelections.allOff(),
                100_000L,
                talkRandom);

        advanceHourWaitNoAck(rescueVsAttackRig);
        PendingNoticeView line45 = active(rescueVsAttackRig).pendingNotice();
        assertThat(line45).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, l -> {
            assertThat(l.lineNumber()).isEqualTo(45);
        });
        assertApplied(rescueVsAttackRig, new GameCommand.AcknowledgeNotice(noticeIdOf(line45)));

        PendingNoticeView attackDuringRescue = active(rescueVsAttackRig).pendingNotice();
        assertThat(attackDuringRescue).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, a -> {
            assertThat(a.kind()).isEqualTo("FOREIGN_ATTACK");
        });
        assertApplied(rescueVsAttackRig, new GameCommand.AcknowledgeNotice(noticeIdOf(attackDuringRescue)));

        // FIFO: Talk 9 enters first; completing Talk 9 transitions to queued Space Combat after line 46 ACK!
        assertThat(screenOf(rescueVsAttackRig)).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(active(rescueVsAttackRig).economy().diplomacy().interaction())
                .isInstanceOfSatisfying(
                        ActiveInteractionView.AlienTalk.class,
                        t -> assertThat(t.talkId()).isEqualTo(9));
        assertApplied(rescueVsAttackRig, new GameCommand.AnswerAlienTalk(1));
        assertApplied(rescueVsAttackRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(rescueVsAttackRig, new GameCommand.AnswerAlienTalk(2));
        assertApplied(rescueVsAttackRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(rescueVsAttackRig, new GameCommand.AnswerAlienTalk(3));
        assertApplied(rescueVsAttackRig, new GameCommand.AcknowledgeAlienTalkReply());

        PendingNoticeView line46 = active(rescueVsAttackRig).pendingNotice();
        assertThat(line46).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, l -> {
            assertThat(l.lineNumber()).isEqualTo(46);
        });
        assertApplied(rescueVsAttackRig, new GameCommand.AcknowledgeNotice(noticeIdOf(line46)));
        assertThat(screenOf(rescueVsAttackRig))
                .isIn(NavigationScreen.SPACE_COMBAT, NavigationScreen.SPACE_COMBAT_RESULT);
        if (screenOf(rescueVsAttackRig) == NavigationScreen.SPACE_COMBAT) {
            assertApplied(rescueVsAttackRig, new GameCommand.RetreatFromSpaceCombat());
        }
        var resB = active(rescueVsAttackRig).economy().spaceCombat().result();
        assertApplied(rescueVsAttackRig, new GameCommand.EndSpaceBattle(resB.battleId(), resB.resultId()));
        assertThat(screenOf(rescueVsAttackRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    @Test
    @DisplayName(
            "Live RequestSave and LoadSave preserve Talk 9 and Space Local choice-ready, locked-reply, and in-flight ERAN jobs across matched and divergent seeds")
    void liveSaveAndReloadPreservesTalk9AndSpaceLocalContinuationsAcrossSeeds() {
        DefinitionCatalogue catalogue = createCatalogue();
        var carrierFleet = new PlayerFleet(
                "Rescue Carrier",
                FleetKind.CARRIER,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.Body(ANTARES_2),
                0,
                0,
                1,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        SpaceLocalState initialSpaceLocal = SpaceLocalState.initial();
        var setupRandom = new ScriptedRandom();
        setupRandom.queue(10, 6);
        TestRig rig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.EXPLORED),
                List.of(carrierFleet),
                List.of(),
                Map.of(ANTARES_2, ColonyState.founded(5_000, 20, 3, 25.0, ColonyHazardState.NONE)),
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(ANTARES_2, new Politics.Foreign(ERAN), true),
                        new Politics.Holding(ORIONIS_1, new Politics.Foreign(LISONIAN), true),
                        new Politics.Holding(LYRAE_1, new Politics.Foreign(UNDORLING), true)),
                Map.of(),
                leagueHostileFactionsWithEranHome(2, 2, 4),
                storyClocksWith(true, 0, true, false, 999, true, 0),
                initialSpaceLocal,
                ImprovementSelections.allOff(),
                4_991L,
                setupRandom);

        advanceHourWaitNoAck(rig);
        PendingNoticeView line45 = active(rig).pendingNotice();
        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(line45)));
        assertApplied(rig, new GameCommand.AnswerAlienTalk(1));
        assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(rig, new GameCommand.AnswerAlienTalk(2));
        assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(active(rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(9, 3, List.of(3, 4), false, 0, 0));

        // Direct save inside Talk 9 Menu 3 choice-ready -> reload under matched & divergent seeds.
        assertApplied(rig, new GameCommand.RequestSave(1, "save-talk9-menu3"));
        for (long seed : List.of(0L, 0xCAFEBABEL)) {
            TestRig reloaded = loadIntoFreshSession(
                    catalogue, rig.saves, new SaveSlot.ManualSlot(1), ImprovementSelections.allOff(), seed);
            assertThat(screenOf(reloaded)).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active(reloaded).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(9, 3, List.of(3, 4), false, 0, 0));
            assertApplied(reloaded, new GameCommand.AnswerAlienTalk(3));
            assertThat(active(reloaded).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(9, 3, List.of(3, 4), true, 4, 0));
        }

        // Lock Talk 9 q3 reply, open Disk to save locked-reply, and reload across matched & divergent seeds.
        assertApplied(rig, new GameCommand.AnswerAlienTalk(3));
        assertApplied(rig, new GameCommand.OpenCampaignDisk());
        assertApplied(rig, new GameCommand.RequestSave(2, "save-talk9-locked"));
        TestRig talkLockedDivergent = loadIntoFreshSession(
                catalogue, rig.saves, new SaveSlot.ManualSlot(2), ImprovementSelections.allOff(), 0x12345678L);
        assertThat(screenOf(talkLockedDivergent)).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(active(talkLockedDivergent).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(9, 3, List.of(3, 4), true, 4, 0));
        assertApplied(talkLockedDivergent, new GameCommand.AcknowledgeAlienTalkReply());
        PendingNoticeView line46 = active(talkLockedDivergent).pendingNotice();
        assertThat(line46).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, l -> {
            assertThat(l.lineNumber()).isEqualTo(46);
        });
        assertApplied(talkLockedDivergent, new GameCommand.AcknowledgeNotice(noticeIdOf(line46)));
        assertThat(screenOf(talkLockedDivergent)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(talkLockedDivergent.lock.supplyLocked(
                        () -> talkLockedDivergent.campaign.storyClocks().antaresDestroyTimer()))
                .isEqualTo(566);

        // Bartender Menu 9 choice-ready -> save/reload -> choose q13 locked-reply -> save/reload (no double debit!).
        assertApplied(talkLockedDivergent, new GameCommand.OpenSpaceLocal());
        assertApplied(talkLockedDivergent, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
        assertApplied(talkLockedDivergent, new GameCommand.ChooseLocalQuestion(12));
        assertApplied(talkLockedDivergent, new GameCommand.AcknowledgeLocalReply());
        assertApplied(talkLockedDivergent, new GameCommand.RequestSave(3, "save-bartender-menu9"));

        TestRig bartenderMenuDivergent = loadIntoFreshSession(
                catalogue, rig.saves, new SaveSlot.ManualSlot(3), ImprovementSelections.allOff(), 0x99887766L);
        assertThat(screenOf(bartenderMenuDivergent)).isEqualTo(NavigationScreen.SPACE_LOCAL);
        assertThat(active(bartenderMenuDivergent).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(PendingOfferView.Active.class, offer -> {
                    assertThat(offer.actor()).isEqualTo(LocalActor.BARTENDER);
                    assertThat(offer.menuIndex()).isEqualTo(9);
                    assertThat(offer.replied()).isFalse();
                });

        assertApplied(bartenderMenuDivergent, new GameCommand.ChooseLocalQuestion(13));
        assertThat(active(bartenderMenuDivergent).resources().credits()).isEqualTo(-1L);
        assertApplied(bartenderMenuDivergent, new GameCommand.OpenCampaignDisk());
        assertApplied(bartenderMenuDivergent, new GameCommand.RequestSave(4, "save-bartender-locked"));

        TestRig bartenderLockedDivergent = loadIntoFreshSession(
                catalogue, rig.saves, new SaveSlot.ManualSlot(4), ImprovementSelections.allOff(), 0x55443322L);
        assertThat(screenOf(bartenderLockedDivergent)).isEqualTo(NavigationScreen.SPACE_LOCAL);
        assertThat(active(bartenderLockedDivergent).resources().credits()).isEqualTo(-1L);
        assertThat(active(bartenderLockedDivergent).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(PendingOfferView.Active.class, offer -> {
                    assertThat(offer.actor()).isEqualTo(LocalActor.BARTENDER);
                    assertThat(offer.menuIndex()).isEqualTo(9);
                    assertThat(offer.replied()).isTrue();
                    assertThat(offer.replyLine()).isEqualTo(15);
                });
        assertApplied(bartenderLockedDivergent, new GameCommand.AcknowledgeLocalReply());
        assertThat(active(bartenderLockedDivergent)
                        .economy()
                        .spaceLocal()
                        .hasFlag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID))
                .isTrue();

        // Eran Menu 5 choice-ready -> save/reload -> choose q6 locked-reply -> save/reload -> mid-flight ERAN job.
        assertApplied(bartenderLockedDivergent, new GameCommand.OpenLocalActor(LocalActor.ERAN));
        assertApplied(bartenderLockedDivergent, new GameCommand.ChooseLocalQuestion(2));
        assertApplied(bartenderLockedDivergent, new GameCommand.AcknowledgeLocalReply());
        assertApplied(bartenderLockedDivergent, new GameCommand.ChooseLocalQuestion(3));
        assertApplied(bartenderLockedDivergent, new GameCommand.AcknowledgeLocalReply());
        assertApplied(bartenderLockedDivergent, new GameCommand.ChooseLocalQuestion(4));
        assertApplied(bartenderLockedDivergent, new GameCommand.AcknowledgeLocalReply());
        assertApplied(bartenderLockedDivergent, new GameCommand.RequestSave(5, "save-eran-menu5"));

        TestRig eranMenu5Divergent = loadIntoFreshSession(
                catalogue, rig.saves, new SaveSlot.ManualSlot(5), ImprovementSelections.allOff(), 0xABCDEF01L);
        assertThat(screenOf(eranMenu5Divergent)).isEqualTo(NavigationScreen.SPACE_LOCAL);
        assertThat(active(eranMenu5Divergent).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(PendingOfferView.Active.class, offer -> {
                    assertThat(offer.actor()).isEqualTo(LocalActor.ERAN);
                    assertThat(offer.menuIndex()).isEqualTo(5);
                    assertThat(offer.questions()).containsExactly(5, 6);
                    assertThat(offer.replied()).isFalse();
                });

        // Deterministic q6 job roll depends on loaded ReunionLcg32 stream: capture locked-reply and compare matched
        // vs divergent reload streams to ensure committed timer is NOT re-rolled on LoadSave.
        assertApplied(eranMenu5Divergent, new GameCommand.ChooseLocalQuestion(6));
        int expectedHours = active(eranMenu5Divergent).economy().spaceLocal().activeJobs().stream()
                .filter(j -> j.actor() == LocalActor.ERAN)
                .findFirst()
                .orElseThrow()
                .timerHours();
        assertApplied(eranMenu5Divergent, new GameCommand.OpenCampaignDisk());
        assertApplied(eranMenu5Divergent, new GameCommand.RequestSave(6, "save-eran-locked"));

        for (long seed : List.of(0xABCDEF01L, 0xDEADBEEFL)) {
            TestRig eranLocked = loadIntoFreshSession(
                    catalogue, rig.saves, new SaveSlot.ManualSlot(6), ImprovementSelections.allOff(), seed);
            assertThat(screenOf(eranLocked)).isEqualTo(NavigationScreen.SPACE_LOCAL);
            assertThat(active(eranLocked).economy().spaceLocal().pendingOffer())
                    .isInstanceOfSatisfying(PendingOfferView.Active.class, offer -> {
                        assertThat(offer.actor()).isEqualTo(LocalActor.ERAN);
                        assertThat(offer.menuIndex()).isEqualTo(5);
                        assertThat(offer.replied()).isTrue();
                        assertThat(offer.replyLine()).isEqualTo(6);
                    });
            assertThat(active(eranLocked).economy().spaceLocal().activeJobs().stream()
                            .filter(j -> j.actor() == LocalActor.ERAN)
                            .findFirst()
                            .orElseThrow()
                            .timerHours())
                    .isEqualTo(expectedHours);
        }

        TestRig inFlightSource = loadIntoFreshSession(
                catalogue, rig.saves, new SaveSlot.ManualSlot(6), ImprovementSelections.allOff(), 0xDEADBEEFL);
        assertApplied(inFlightSource, new GameCommand.AcknowledgeLocalReply());
        assertApplied(inFlightSource, new GameCommand.ReturnToCommandRoom());
        for (int h = 0; h < 20; h++) {
            advanceAndAckAll(inFlightSource);
        }
        int remaining = expectedHours - 20;
        assertApplied(inFlightSource, new GameCommand.RequestSave(7, "save-eran-inflight"));
        TestRig inFlightDivergent = loadIntoFreshSession(
                catalogue, rig.saves, new SaveSlot.ManualSlot(7), ImprovementSelections.allOff(), 0x77777777L);
        for (int h = 0; h < remaining - 1; h++) {
            advanceAndAckAll(inFlightDivergent);
        }
        advanceHourWaitNoAck(inFlightDivergent);
        assertThat(active(inFlightDivergent).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.LocalJobReturned.class, jr -> {
                    assertThat(jr.kind()).isEqualTo("ERAN_RETURNED");
                });
    }

    @Test
    @DisplayName(
            "Powered planet Observatory decrements warning, power loss pauses and recovery resumes warning, and missed rescue destroys Antares cleanly")
    void planetObservatoryPowerLossRecoveryAndMissedRescueDestruction() {
        DefinitionCatalogue catalogue = createCatalogue();
        var antares3Facilities = List.of(
                new FacilityInstallation(
                        COMMAND_CENTRE,
                        new FacilityInstallation.Site(ANTARES_3, 1, 1),
                        new FacilityInstallation.Work(0, 100),
                        new FacilityInstallation.Operation(true, 900, 1000, 100)),
                new FacilityInstallation(
                        WINDTRAP,
                        new FacilityInstallation.Site(ANTARES_3, 5, 1),
                        new FacilityInstallation.Work(0, 100),
                        new FacilityInstallation.Operation(true, 15, 1200, 100)),
                new FacilityInstallation(
                        OBSERVATORY,
                        new FacilityInstallation.Site(ANTARES_3, 7, 1),
                        new FacilityInstallation.Work(0, 100),
                        new FacilityInstallation.Operation(true, 50, 750, 100)),
                new FacilityInstallation(
                        ENERGY_SHIELD,
                        new FacilityInstallation.Site(ANTARES_3, 1, 5),
                        new FacilityInstallation.Work(0, 100),
                        new FacilityInstallation.Operation(true, 0, 3_000, 100)));
        var holdings = List.of(
                new Politics.Holding(HOME, new Politics.Player(), true),
                new Politics.Holding(ANTARES_3, new Politics.Player(), false),
                new Politics.Holding(ANTARES_2, new Politics.Foreign(ERAN), true));
        var random = new ScriptedRandom();
        TestRig rig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.HIDDEN,
                        LYRAE,
                        SystemKnowledge.HIDDEN),
                List.of(),
                antares3Facilities,
                Map.of(
                        ANTARES_3,
                        ColonyState.founded(5_000, 20, 3, 25.0, ColonyHazardState.NONE),
                        ANTARES_2,
                        ColonyState.founded(5_000, 20, 3, 25.0, ColonyHazardState.NONE)),
                holdings,
                Map.of(),
                defaultFactions(),
                storyClocksWith(false, 3, false, false, 0, false, 0),
                SpaceLocalState.initial(),
                ImprovementSelections.allOff(),
                100_000L,
                random);

        // Powered planet Observatory decrements 3 -> 2.
        advanceAndAckAll(rig);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.storyClocks().antaresWarnTimer()))
                .isEqualTo(2);

        // Demolishing Windtrap unpowers Observatory -> warning pauses at 2 across hours.
        String windtrapId = active(rig).economy().facilities().stream()
                .filter(f -> ANTARES_3.taggedKey().equals(f.bodyId()) && "windtrap".equals(f.typeId()))
                .findFirst()
                .orElseThrow()
                .facilityId();
        assertApplied(rig, new GameCommand.DemolishFacility(windtrapId, ANTARES_3.taggedKey()));
        assertThat(active(rig).economy().facilities().stream()
                        .filter(f -> ANTARES_3.taggedKey().equals(f.bodyId()) && "observatory".equals(f.typeId()))
                        .findFirst()
                        .orElseThrow()
                        .powered())
                .isFalse();
        for (int h = 0; h < 3; h++) {
            advanceAndAckAll(rig);
        }
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.storyClocks().antaresWarnTimer()))
                .isEqualTo(2);

        // Placing Windtrap back restores Observatory power once constructed and resumes countdown to line 25.
        assertApplied(rig, new GameCommand.PlaceFacility("windtrap", ANTARES_3.taggedKey(), 5, 1, false));
        int guards = 0;
        boolean sawLine25 = false;
        while (!sawLine25 && guards++ < 30) {
            advanceHourWaitNoAck(rig);
            while (!(active(rig).pendingNotice() instanceof PendingNoticeView.None)) {
                PendingNoticeView pn = active(rig).pendingNotice();
                if (pn instanceof PendingNoticeView.StoryMessageLine l && l.lineNumber() == 25) {
                    sawLine25 = true;
                    random.queue(100, 0);
                }
                assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
            }
        }
        assertThat(sawLine25).isTrue();
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.storyClocks().antaresWarned()))
                .isTrue();

        // Missed rescue: let sampled 1000-hour countdown run completely to line 27 without entering Talk 9.
        int remainingToDestroy =
                rig.lock.supplyLocked(() -> rig.campaign.storyClocks().antaresDestroyTimer());
        assertThat(remainingToDestroy).isEqualTo(999);
        for (int h = 0; h < remainingToDestroy - 1; h++) {
            advanceAndAckAll(rig);
        }
        advanceHourWaitNoAck(rig);
        PendingNoticeView line27 = active(rig).pendingNotice();
        assertThat(line27).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, l -> {
            assertThat(l.lineNumber()).isEqualTo(27);
        });
        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(line27)));
        assertApplied(rig, new GameCommand.DismissAlienScene());
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.storyClocks().antaresDestroyed()))
                .isTrue();
        assertThat(active(rig).economy().spaceLocal().availability().get(LocalActor.ERAN))
                .isEqualTo(1);
    }

    @Test
    @DisplayName(
            "Annihilation handles docked/orbiting/inbound/outbound fleets, preserves non-Antares dwell=1 routes, and applies stop-lost precedence over out-of-reach")
    void annihilationHandlesDockedOrbitingInboundOutboundAndSurvivedNonAntaresRoutesWithDwell() {
        DefinitionCatalogue catalogue = createCatalogue();
        var dockedAntares = new PlayerFleet(
                "Docked Antares",
                FleetKind.ARMY,
                FleetStatus.DOCKED,
                new FleetDestination.Body(ANTARES_1),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        var orbitingAntares = new PlayerFleet(
                "Orbiting Antares",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(ANTARES_2),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        var inboundAntares = new PlayerFleet(
                "Inbound Antares",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.Body(ANTARES_1),
                0,
                0,
                12,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        var outboundFromAntares = new PlayerFleet(
                "Outbound Away",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.Body(AMNESTY_2),
                0,
                0,
                8,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        var survivingTrader = new PlayerFleet(
                "Local Shuttle",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                new FleetDestination.Body(AMNESTY_2),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        var lostAndUnreachableAntaresTrader = new PlayerFleet(
                "Antares LongHaul",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                new FleetDestination.Body(HOME),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 1, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());

        List<TradeRoute> routes = List.of(
                new TradeRoute(
                        EntityId.of(EntityKind.PLAYER_FLEET, 5L),
                        List.of(HOME, AMNESTY_2),
                        1,
                        1,
                        TradeRoutePhase.DOCKED,
                        1,
                        false),
                new TradeRoute(
                        EntityId.of(EntityKind.PLAYER_FLEET, 6L),
                        List.of(HOME, ANTARES_1, BodyRef.planet(PHOENIX, 1)),
                        0,
                        1,
                        TradeRoutePhase.DOCKED,
                        4,
                        false));
        TestRig rig = buildTradeRouteDestructionRig(
                catalogue,
                List.of(
                        dockedAntares,
                        orbitingAntares,
                        inboundAntares,
                        outboundFromAntares,
                        survivingTrader,
                        lostAndUnreachableAntaresTrader),
                routes,
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true));

        advanceAndAckAll(rig);
        assertApplied(rig, new GameCommand.DismissAlienScene());

        // Docked + orbiting at Antares dropped; inbound retargeted HOME; outbound survives intact; dwell=1 route
        // survives annihilation and immediately advances to FLYING towards HOME.
        assertThat(active(rig).economy().fleets().playerFleets())
                .extracting(f -> f.name())
                .containsExactlyInAnyOrder("Inbound Antares", "Outbound Away", "Local Shuttle", "Antares LongHaul");
        var survivedInbound = active(rig).economy().fleets().playerFleets().stream()
                .filter(f -> "Inbound Antares".equals(f.name()))
                .findFirst()
                .orElseThrow();
        assertThat(survivedInbound.status()).isEqualTo(FleetStatus.APPROACHING_JUMP);
        assertThat(survivedInbound.targetBodyId()).isEqualTo(HOME.taggedKey());
        var survivedShuttle = active(rig).economy().fleets().playerFleets().stream()
                .filter(f -> "Local Shuttle".equals(f.name()))
                .findFirst()
                .orElseThrow();
        assertThat(survivedShuttle.tradeRoute()).isInstanceOfSatisfying(TradeRouteAssignment.Active.class, tr -> {
            assertThat(tr.phase()).isEqualTo(TradeRoutePhase.FLYING);
            assertThat(tr.currentStopIndex()).isEqualTo(0);
        });
        assertThat(active(rig).economy().messages())
                .filteredOn(m -> "TRADE_ROUTE_ENDED".equals(m.kind()))
                .singleElement()
                .satisfies(m -> assertThat(m.detail())
                        .isEqualTo(LocalisedText.of(
                                TextKey.ROUTE_CANCELLED,
                                Map.of(
                                        "fleet",
                                        "Antares LongHaul",
                                        "reason",
                                        LocalisedText.of(
                                                TextKey.ROUTE_REASON_WAYPOINT_UNAVAILABLE, Map.of("stop", 2))))));

        // Independent TRADE_ROUTES step check: unowned stop ("waypoint 2 unavailable") beats distant unreachable stop
        // ("waypoint 3 beyond range").
        var unownedAndOutOfReachTrader = new PlayerFleet(
                "Precedence Trader",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                new FleetDestination.Body(HOME),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 1, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        TestRig precedenceRig = buildRigInternal(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, ORIONIS, SystemKnowledge.EXPLORED),
                List.of(unownedAndOutOfReachTrader),
                List.of(new TradeRoute(
                        EntityId.of(EntityKind.PLAYER_FLEET, 1L),
                        List.of(HOME, AMNESTY_2, ORIONIS_1),
                        0,
                        1,
                        TradeRoutePhase.DOCKED,
                        4,
                        false)),
                List.of(),
                Map.of(
                        HOME,
                        ColonyState.founded(10_000, 20, 3, 25.0, ColonyHazardState.NONE),
                        ORIONIS_1,
                        ColonyState.founded(5_000, 20, 3, 25.0, ColonyHazardState.NONE)),
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(ORIONIS_1, new Politics.Foreign(LISONIAN), true)),
                List.of(),
                Map.of(),
                Map.of(),
                List.of(),
                new Politics(
                        List.of(
                                new Politics.Holding(HOME, new Politics.Player(), true),
                                new Politics.Holding(ORIONIS_1, new Politics.Foreign(LISONIAN), true)),
                        defaultFactions()),
                Map.of(),
                StoryClockState.empty(),
                SpaceLocalState.initial(),
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                100_000L,
                new ScriptedRandom());
        advanceAndAckAll(precedenceRig);
        assertThat(active(precedenceRig).economy().messages())
                .filteredOn(m -> "TRADE_ROUTE_ENDED".equals(m.kind()))
                .singleElement()
                .satisfies(m -> assertThat(m.detail())
                        .isEqualTo(LocalisedText.of(
                                TextKey.ROUTE_CANCELLED,
                                Map.of(
                                        "fleet",
                                        "Precedence Trader",
                                        "reason",
                                        LocalisedText.of(
                                                TextKey.ROUTE_REASON_WAYPOINT_UNAVAILABLE, Map.of("stop", 2))))));
    }

    @Test
    @DisplayName(
            "Stationed League force on an unowned body triggers FirstContact and line 28, while D6 foreign recon gates strictly at < 31")
    void stationedLeagueForceOnUnownedBodyAndD6ReconGating() {
        DefinitionCatalogue catalogue = createCatalogue();

        // Stationed Lisonian force on UNOWNED ORIONIS_2 still triggers FirstContact -> line 28.
        var unownedScout = new PlayerFleet(
                "Unowned Scout",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.Body(ORIONIS_2),
                0,
                0,
                1,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        TestRig forceRig = buildRigInternal(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, ORIONIS, SystemKnowledge.EXPLORED),
                List.of(unownedScout),
                List.of(),
                List.of(),
                Map.of(HOME, ColonyState.founded(10_000, 20, 3, 25.0, ColonyHazardState.NONE)),
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(ORIONIS_1, new Politics.Foreign(LISONIAN), true)),
                List.of(),
                Map.of(),
                Map.of(),
                List.of(new LisonianForeignEntry(
                        1L,
                        new ForeignForce(
                                Optional.of(ORIONIS_2),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(UnitClass.HUNTER, 2)))),
                new Politics(
                        List.of(
                                new Politics.Holding(HOME, new Politics.Player(), true),
                                new Politics.Holding(ORIONIS_1, new Politics.Foreign(LISONIAN), true)),
                        defaultFactions()),
                Map.of(),
                StoryClockState.empty(),
                SpaceLocalState.initial(),
                ImprovementSelections.allOff(),
                100_000L,
                new ScriptedRandom());
        advanceHourWaitNoAck(forceRig);
        PendingNoticeView fc = active(forceRig).pendingNotice();
        assertThat(fc).isInstanceOfSatisfying(PendingNoticeView.FirstContact.class, first -> {
            assertThat(first.factionId()).isEqualTo("lisonian");
        });
        assertApplied(forceRig, new GameCommand.AcknowledgeNotice(noticeIdOf(fc)));
        assertThat(active(forceRig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, l -> {
                    assertThat(l.lineNumber()).isEqualTo(28);
                });

        // D6 Recon < 31 vs >= 31 gating on unmet Lisonian colony ORIONIS_1 via DeploySpySatellite.
        for (int startInfo : List.of(30, 31)) {
            var carrier = new PlayerFleet(
                    "Recon Carrier",
                    FleetKind.CARRIER,
                    FleetStatus.ORBITING,
                    new FleetDestination.Body(ORIONIS_1),
                    0,
                    0,
                    0,
                    FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 1, 0, 0)),
                    FleetCargo.empty());
            var parkedScout = new PlayerFleet(
                    "Parked Scout",
                    FleetKind.ARMY,
                    FleetStatus.ORBITING,
                    new FleetDestination.Body(ORIONIS_2),
                    0,
                    0,
                    0,
                    FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                    FleetCargo.empty());
            var reconRand = new ScriptedRandom();
            reconRand.queue(5, 4, 4, 4, 4, 4, 4);
            TestRig reconRig = buildRigInternal(
                    catalogue,
                    Map.of(AMNESTY, SystemKnowledge.EXPLORED, ORIONIS, SystemKnowledge.EXPLORED),
                    List.of(carrier, parkedScout),
                    List.of(),
                    List.of(),
                    Map.of(
                            HOME,
                            ColonyState.founded(10_000, 20, 3, 25.0, ColonyHazardState.NONE),
                            ORIONIS_1,
                            ColonyState.founded(5_000, 20, 3, 25.0, ColonyHazardState.NONE)),
                    List.of(
                            new Politics.Holding(HOME, new Politics.Player(), true),
                            new Politics.Holding(ORIONIS_1, new Politics.Foreign(LISONIAN), true)),
                    List.of(),
                    Map.of(ORIONIS_1, startInfo),
                    Map.of(),
                    List.of(),
                    new Politics(
                            List.of(
                                    new Politics.Holding(HOME, new Politics.Player(), true),
                                    new Politics.Holding(ORIONIS_1, new Politics.Foreign(LISONIAN), true)),
                            defaultFactions()),
                    Map.of(SPY_SATELLITE, ResearchKnowledge.DONE),
                    StoryClockState.empty(),
                    SpaceLocalState.initial(),
                    ImprovementSelections.allOff(),
                    100_000L,
                    reconRand);
            assertApplied(reconRig, new GameCommand.OpenStarMap());
            assertApplied(reconRig, new GameCommand.DeploySpySatellite(ORIONIS_1.taggedKey()));
            assertApplied(reconRig, new GameCommand.ReturnToCommandRoom());
            for (int h = 0; h < 26; h++) {
                advanceAndAckAll(reconRig);
            }
            int infoBeforeContact =
                    reconRig.lock.supplyLocked(() -> reconRig.campaign.diagnostics().universe().knownBodies().stream()
                            .filter(b -> ORIONIS_1.equals(b.body()))
                            .findFirst()
                            .orElseThrow()
                            .infoLevel());
            if (startInfo == 30) {
                assertThat(infoBeforeContact).isBetween(32, 39);
            } else {
                assertThat(infoBeforeContact).isEqualTo(31);
            }
            assertThat(active(reconRig).economy().messages().stream()
                            .anyMatch(m -> "FOREIGN_COLONY_FOUND".equals(m.kind())))
                    .isFalse();

            // Dispatch Parked Scout from ORIONIS_2 to ORIONIS_1 -> triggers FirstContact (relation 0 -> 2), after
            // which recon unlocks >= 40 and emits FOREIGN_COLONY_FOUND.
            String scoutId = active(reconRig).economy().fleets().playerFleets().stream()
                    .filter(f -> "Parked Scout".equals(f.name()))
                    .findFirst()
                    .orElseThrow()
                    .id();
            assertApplied(reconRig, new GameCommand.OpenFleetControl());
            assertApplied(reconRig, new GameCommand.SelectFleetGroup(scoutId));
            assertApplied(reconRig, new GameCommand.OpenDestinationPicker());
            assertApplied(reconRig, new GameCommand.OrderFleetMove(scoutId, ORIONIS_1.taggedKey()));
            assertApplied(reconRig, new GameCommand.ReturnToCommandRoom());
            for (int h = 0; h < 60; h++) {
                advanceAndAckAll(reconRig);
            }
            if (startInfo == 30) {
                assertThat(active(reconRig).economy().messages().stream()
                                .anyMatch(m -> "FOREIGN_COLONY_FOUND".equals(m.kind())))
                        .isTrue();
            }
        }
    }

    @Test
    @DisplayName(
            "Eran Deal 1 emits line 40 and 43 for alive Lisonians, unanswered Menu 2..5 preserves flag, and negative controls stay gated")
    void eranDeal1LisonianLine40And43AndNegativeControls() {
        DefinitionCatalogue catalogue = createCatalogue();

        // Deal 1 alive Lisonian: Menu 2 -> 3 -> 4 -> q5 -> EranReturned(1) -> MESSAGE_LINE "Message line 40" + line 43.
        SpaceLocalState readyEran = SpaceLocalState.initial();
        readyEran.setAvailability(LocalActor.ERAN, 2);
        readyEran.setFlag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID, true);
        var rand = new ScriptedRandom();
        rand.queue(100, 5);
        TestRig deal1Rig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED),
                List.of(),
                List.of(),
                Map.of(),
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(ORIONIS_1, new Politics.Foreign(LISONIAN), true),
                        new Politics.Holding(LYRAE_1, new Politics.Foreign(UNDORLING), true)),
                Map.of(),
                leagueHostileFactions(2, 2),
                storyClocksWith(true, 0, false, false, 0, true, 0),
                readyEran,
                ImprovementSelections.allOff(),
                100_000L,
                rand);

        // Unanswered Menu 2..5 leaves flags[5]=false and no active ERAN job.
        assertApplied(deal1Rig, new GameCommand.OpenSpaceLocal());
        assertApplied(deal1Rig, new GameCommand.OpenLocalActor(LocalActor.ERAN));
        assertApplied(deal1Rig, new GameCommand.ChooseLocalQuestion(2));
        assertApplied(deal1Rig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(deal1Rig, new GameCommand.ChooseLocalQuestion(3));
        assertApplied(deal1Rig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(deal1Rig, new GameCommand.ChooseLocalQuestion(4));
        assertApplied(deal1Rig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(deal1Rig, new GameCommand.CloseLocalDialogue());
        assertThat(active(deal1Rig).economy().spaceLocal().hasFlag(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED))
                .isFalse();
        assertThat(active(deal1Rig).economy().spaceLocal().activeJobs()).isEmpty();

        // Re-open Eran and accept q5 (Lisonian Deal 1).
        assertApplied(deal1Rig, new GameCommand.OpenLocalActor(LocalActor.ERAN));
        assertApplied(deal1Rig, new GameCommand.ChooseLocalQuestion(2));
        assertApplied(deal1Rig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(deal1Rig, new GameCommand.ChooseLocalQuestion(3));
        assertApplied(deal1Rig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(deal1Rig, new GameCommand.ChooseLocalQuestion(4));
        assertApplied(deal1Rig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(deal1Rig, new GameCommand.ChooseLocalQuestion(5));
        assertApplied(deal1Rig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(deal1Rig, new GameCommand.ReturnToCommandRoom());
        for (int h = 0; h < 104; h++) {
            advanceAndAckAll(deal1Rig);
        }
        advanceHourWaitNoAck(deal1Rig);
        PendingNoticeView ret = active(deal1Rig).pendingNotice();
        assertThat(ret).isInstanceOfSatisfying(PendingNoticeView.LocalJobReturned.class, jr -> {
            assertThat(jr.kind()).isEqualTo("ERAN_RETURNED");
        });
        assertApplied(deal1Rig, new GameCommand.AcknowledgeNotice(noticeIdOf(ret)));
        assertThat(active(deal1Rig).economy().messages()).anySatisfy(m -> {
            assertThat(m.kind()).isEqualTo("MESSAGE_LINE");
            assertThat(m.messageLine()).isEqualTo(40);
        });
        PendingNoticeView line43 = active(deal1Rig).pendingNotice();
        assertThat(line43).isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, l -> {
            assertThat(l.lineNumber()).isEqualTo(43);
        });
        assertApplied(deal1Rig, new GameCommand.AcknowledgeNotice(noticeIdOf(line43)));
        assertThat(active(deal1Rig).economy().diplomacy().contactedFactions().stream()
                        .filter(f -> f.factionId().equals("lisonian"))
                        .findFirst()
                        .orElseThrow()
                        .relation())
                .isEqualTo(FactionRelation.ALLIED);

        // Negative control 1: no-tip / refused q14 keeps localFlags[4]=false and gates Eran at Menu 1.
        SpaceLocalState refuser = SpaceLocalState.initial();
        refuser.setAvailability(LocalActor.ERAN, 2);
        TestRig refuseTipRig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED),
                List.of(),
                List.of(),
                Map.of(),
                List.of(new Politics.Holding(HOME, new Politics.Player(), true)),
                Map.of(),
                leagueHostileFactions(2, 2),
                storyClocksWith(true, 0, false, false, 0, true, 0),
                refuser,
                ImprovementSelections.allOff(),
                50_000L,
                new ScriptedRandom());
        assertApplied(refuseTipRig, new GameCommand.OpenSpaceLocal());
        assertApplied(refuseTipRig, new GameCommand.OpenLocalActor(LocalActor.ERAN));
        assertThat(active(refuseTipRig).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(
                        PendingOfferView.Active.class,
                        o -> assertThat(o.menuIndex()).isEqualTo(1));
        assertApplied(refuseTipRig, new GameCommand.CloseLocalDialogue());
        assertApplied(refuseTipRig, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
        assertApplied(refuseTipRig, new GameCommand.ChooseLocalQuestion(12));
        assertApplied(refuseTipRig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(refuseTipRig, new GameCommand.ChooseLocalQuestion(14));
        assertApplied(refuseTipRig, new GameCommand.AcknowledgeLocalReply());
        assertThat(active(refuseTipRig).economy().spaceLocal().hasFlag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID))
                .isFalse();
        assertApplied(refuseTipRig, new GameCommand.OpenLocalActor(LocalActor.ERAN));
        assertThat(active(refuseTipRig).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(
                        PendingOfferView.Active.class,
                        o -> assertThat(o.menuIndex()).isEqualTo(1));

        // Negative control 2: non-hostile/direct-war (Lisonian allied/eliminated) keeps Eran at Menu 1 even with tip.
        SpaceLocalState tippedState = SpaceLocalState.initial();
        tippedState.setAvailability(LocalActor.ERAN, 2);
        tippedState.setFlag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID, true);
        TestRig nonHostileRig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED),
                List.of(),
                List.of(),
                Map.of(),
                List.of(new Politics.Holding(HOME, new Politics.Player(), true)),
                Map.of(),
                leagueHostileFactions(6, 2),
                storyClocksWith(true, 0, false, false, 0, true, 0),
                tippedState,
                ImprovementSelections.allOff(),
                50_000L,
                new ScriptedRandom());
        assertApplied(nonHostileRig, new GameCommand.OpenSpaceLocal());
        assertApplied(nonHostileRig, new GameCommand.OpenLocalActor(LocalActor.ERAN));
        assertThat(active(nonHostileRig).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(
                        PendingOfferView.Active.class,
                        o -> assertThat(o.menuIndex()).isEqualTo(1));
    }

    private record LisonianForeignEntry(long sequence, ForeignForce force) {}

    private static StoryClockState storyClocksWith(
            boolean antaresWarned,
            int antaresWarnTimer,
            boolean antaresRescueTalkArmed,
            boolean antaresDestroyed,
            int antaresDestroyTimer,
            boolean leagueFirstDone,
            int leagueFirstTimer) {
        return new StoryClockState(
                true,
                0,
                true,
                0,
                true,
                0,
                true,
                0,
                true,
                0,
                true,
                0,
                true,
                0,
                true,
                false,
                true,
                0,
                false,
                true,
                0,
                true,
                0,
                false,
                true,
                0,
                false,
                true,
                0,
                false,
                true,
                0,
                true,
                true,
                true,
                0,
                0,
                true,
                antaresWarned,
                antaresWarnTimer,
                antaresRescueTalkArmed,
                antaresDestroyed,
                antaresDestroyTimer,
                leagueFirstDone,
                leagueFirstTimer);
    }

    private static SpaceLocalState restoredEranMission(int jobTimerHours, EranMissionTarget target) {
        var avail = new EnumMap<LocalActor, Integer>(SpaceLocalState.initial().availabilityMap());
        avail.put(LocalActor.ERAN, 2);
        return SpaceLocalState.restore(
                avail,
                Set.of(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID, SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED),
                List.of(new ActiveLocalJob.EranMission(jobTimerHours, target)),
                List.of(),
                Optional.empty());
    }

    private static List<Politics.Faction> defaultFactions() {
        return List.of(
                new Politics.Faction(
                        ERAN,
                        Optional.of(ANTARES_2),
                        true,
                        FactionRelation.NEUTRAL,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        LISONIAN,
                        Optional.of(ORIONIS_1),
                        true,
                        FactionRelation.UNCONTACTED,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        UNDORLING,
                        Optional.of(LYRAE_1),
                        true,
                        FactionRelation.UNCONTACTED,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        HIRACHI,
                        Optional.of(ORIONIS_2),
                        true,
                        FactionRelation.UNCONTACTED,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        DRUEDIAN,
                        Optional.of(LYRAE_2),
                        true,
                        FactionRelation.UNCONTACTED,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE));
    }

    private static List<Politics.Faction> leagueHostileFactions(int lisonianRel, int undorlingRel) {
        return List.of(
                new Politics.Faction(
                        ERAN,
                        Optional.empty(),
                        true,
                        FactionRelation.ALLIED,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        LISONIAN,
                        Optional.of(ORIONIS_1),
                        true,
                        toRelation(lisonianRel),
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        UNDORLING,
                        Optional.of(LYRAE_1),
                        true,
                        toRelation(undorlingRel),
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        HIRACHI,
                        Optional.of(ORIONIS_2),
                        true,
                        FactionRelation.UNCONTACTED,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        DRUEDIAN,
                        Optional.of(LYRAE_2),
                        true,
                        FactionRelation.UNCONTACTED,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE));
    }

    private static DefinitionCatalogue createCatalogue() {
        return CoreTestCatalogues.campaign();
    }

    private static List<Politics.Faction> leagueHostileFactionsWithEranHome(
            int lisonianRel, int undorlingRel, int eranRel) {
        return List.of(
                new Politics.Faction(
                        ERAN,
                        Optional.of(ANTARES_2),
                        true,
                        toRelation(eranRel),
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        LISONIAN,
                        Optional.of(ORIONIS_1),
                        true,
                        toRelation(lisonianRel),
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        UNDORLING,
                        Optional.of(LYRAE_1),
                        true,
                        toRelation(undorlingRel),
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        HIRACHI,
                        Optional.of(ORIONIS_2),
                        true,
                        FactionRelation.UNCONTACTED,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        DRUEDIAN,
                        Optional.of(LYRAE_2),
                        true,
                        FactionRelation.UNCONTACTED,
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE));
    }

    private static TestRig buildDetailedAnnihilationRig(
            DefinitionCatalogue catalogue,
            List<PlayerFleet> fleets,
            List<FacilityInstallation> facilitiesList,
            Map<BodyRef, ColonyState> colonies,
            List<LisonianForeignEntry> lisonianForces,
            ImprovementSelections improvements) {
        var holdings = List.of(
                new Politics.Holding(HOME, new Politics.Player(), true),
                new Politics.Holding(APOLLO, new Politics.Player(), false),
                new Politics.Holding(ANTARES_1, new Politics.Player(), false),
                new Politics.Holding(ANTARES_2, new Politics.Foreign(ERAN), true),
                new Politics.Holding(ORIONIS_1, new Politics.Foreign(LISONIAN), true));
        var mergedFacilities = new ArrayList<FacilityInstallation>(facilitiesList);
        mergedFacilities.add(new FacilityInstallation(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(APOLLO, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 600, 100)));
        var mergedColonies = new LinkedHashMap<BodyRef, ColonyState>(colonies);
        mergedColonies.put(
                APOLLO,
                ColonyState.restore(
                        true,
                        false,
                        0,
                        4_000,
                        5,
                        3,
                        20,
                        7,
                        false,
                        3,
                        25.0,
                        2,
                        new ColonyHazardState.ActiveDisease(35),
                        6,
                        Map.of()));
        mergedColonies.put(
                ANTARES_3,
                ColonyState.restore(
                        false,
                        true,
                        24,
                        0,
                        0,
                        0,
                        0,
                        0,
                        false,
                        3,
                        25.0,
                        0,
                        new ColonyHazardState.ActiveDisease(0),
                        0,
                        Map.of()));
        List<ColonySetupTask> starterTasks = List.of(
                new ColonySetupTask(ANTARES_1, true, List.of(1, 0, 0, 0, 0, 0)),
                ColonySetupTask.inactive(ANTARES_3, List.of(true, false, false, false, false, false)),
                new ColonySetupTask(APOLLO, true, List.of(0, 4, 0, 0, 0, 0)));
        SpaceLocalState spyUnlocked = SpaceLocalState.initial();
        spyUnlocked.setAvailability(LocalActor.SPY, 2);
        spyUnlocked.setFlag(SpaceLocalFlag.SPY_CONTACTED, true);
        return buildRigInternal(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        PHOENIX,
                        SystemKnowledge.EXPLORED,
                        MIRACH,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.EXPLORED),
                fleets,
                List.of(),
                mergedFacilities,
                mergedColonies,
                holdings,
                starterTasks,
                Map.of(ANTARES_1, 45),
                Map.of(ANTARES_1, new OreStock(50, 40, 30, 20, 10, 0)),
                lisonianForces,
                new Politics(holdings, defaultFactions()).withRelation(LISONIAN, FactionRelation.HOSTILE),
                Map.of(),
                storyClocksWith(true, 0, true, false, 1, false, 0),
                spyUnlocked,
                improvements,
                100_000L,
                new ScriptedRandom());
    }

    private static TestRig buildTradeRouteDestructionRig(
            DefinitionCatalogue catalogue,
            List<PlayerFleet> fleets,
            List<TradeRoute> routes,
            ImprovementSelections improvements) {
        var holdings = List.of(
                new Politics.Holding(HOME, new Politics.Player(), true),
                new Politics.Holding(AMNESTY_2, new Politics.Player(), false),
                new Politics.Holding(ANTARES_1, new Politics.Player(), false));
        return buildRigInternal(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.HIDDEN,
                        LYRAE,
                        SystemKnowledge.HIDDEN),
                fleets,
                routes,
                List.of(),
                Map.of(
                        HOME,
                        ColonyState.founded(10_000, 20, 3, 25.0, ColonyHazardState.NONE),
                        AMNESTY_2,
                        ColonyState.founded(4_000, 20, 3, 25.0, ColonyHazardState.NONE),
                        ANTARES_1,
                        ColonyState.founded(4_000, 20, 3, 25.0, ColonyHazardState.NONE)),
                holdings,
                List.of(),
                Map.of(),
                Map.of(),
                List.of(),
                new Politics(holdings, defaultFactions()),
                Map.of(),
                storyClocksWith(true, 0, false, false, 1, false, 0),
                SpaceLocalState.initial(),
                improvements,
                100_000L,
                new ScriptedRandom());
    }

    private static TestRig buildLeagueRig(
            DefinitionCatalogue catalogue, List<PlayerFleet> fleets, ScriptedRandom random) {
        var holdings = List.of(
                new Politics.Holding(HOME, new Politics.Player(), true),
                new Politics.Holding(ORIONIS_1, new Politics.Foreign(LISONIAN), true),
                new Politics.Holding(ORIONIS_2, new Politics.Foreign(HIRACHI), true),
                new Politics.Holding(LYRAE_1, new Politics.Foreign(UNDORLING), true),
                new Politics.Holding(LYRAE_2, new Politics.Foreign(DRUEDIAN), true));
        var foreigns = List.of(
                new LisonianForeignEntry(
                        1L,
                        new ForeignForce(
                                Optional.of(ORIONIS_1),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(UnitClass.HUNTER, 2))),
                new LisonianForeignEntry(
                        2L,
                        new ForeignForce(
                                Optional.empty(),
                                ForeignForceMission.NONE,
                                ForeignForceActivity.DORMANT,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new LisonianForeignEntry(
                        3L,
                        new ForeignForce(
                                Optional.empty(),
                                ForeignForceMission.NONE,
                                ForeignForceActivity.DORMANT,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new LisonianForeignEntry(
                        4L,
                        new ForeignForce(
                                Optional.empty(),
                                ForeignForceMission.NONE,
                                ForeignForceActivity.DORMANT,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new LisonianForeignEntry(
                        5L,
                        new ForeignForce(
                                Optional.of(ORIONIS_1),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(UnitClass.HUNTER, 2))),
                new LisonianForeignEntry(
                        6L,
                        new ForeignForce(
                                Optional.of(ORIONIS_1),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(UnitClass.HUNTER, 2))),
                new LisonianForeignEntry(
                        7L,
                        new ForeignForce(
                                Optional.of(ORIONIS_1),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(UnitClass.HUNTER, 2))));
        return buildRigInternal(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        ANTARES,
                        SystemKnowledge.EXPLORED,
                        ORIONIS,
                        SystemKnowledge.EXPLORED,
                        LYRAE,
                        SystemKnowledge.EXPLORED),
                fleets,
                List.of(),
                List.of(),
                Map.of(
                        HOME,
                        ColonyState.founded(10_000, 20, 3, 25.0, ColonyHazardState.NONE),
                        ORIONIS_1,
                        ColonyState.founded(5_000, 20, 3, 25.0, ColonyHazardState.NONE),
                        LYRAE_1,
                        ColonyState.founded(5_000, 20, 3, 25.0, ColonyHazardState.NONE)),
                holdings,
                List.of(),
                Map.of(),
                Map.of(),
                foreigns,
                new Politics(holdings, defaultFactions()),
                Map.of(),
                StoryClockState.empty(),
                SpaceLocalState.initial(),
                ImprovementSelections.allOff(),
                100_000L,
                random);
    }

    private static TestRig buildRigWithPolitics(
            DefinitionCatalogue catalogue,
            Map<SystemId, SystemKnowledge> sysKnowledge,
            Politics politics,
            SpaceLocalState spaceLocal,
            ScriptedRandom random) {
        return buildRigInternal(
                catalogue,
                sysKnowledge,
                List.of(),
                List.of(),
                List.of(),
                Map.of(HOME, ColonyState.founded(10_000, 20, 3, 25.0, ColonyHazardState.NONE)),
                politics.ownership(),
                List.of(),
                Map.of(),
                Map.of(),
                List.of(),
                politics,
                Map.of(),
                storyClocksWith(true, 0, false, false, 0, true, 0),
                spaceLocal,
                ImprovementSelections.allOff(),
                100_000L,
                random);
    }

    private static TestRig buildRig(
            DefinitionCatalogue catalogue,
            Map<SystemId, SystemKnowledge> sysKnowledge,
            List<PlayerFleet> fleets,
            List<FacilityInstallation> facilitiesList,
            Map<BodyRef, ColonyState> colonies,
            List<Politics.Holding> holdings,
            Map<InventionId, ResearchKnowledge> techOverrides,
            List<Politics.Faction> factions,
            StoryClockState storyClocks,
            SpaceLocalState spaceLocal,
            ImprovementSelections improvements,
            long credits,
            ScriptedRandom random) {
        var mergedColonies = new LinkedHashMap<BodyRef, ColonyState>(colonies);
        mergedColonies.putIfAbsent(HOME, ColonyState.founded(10_000, 20, 3, 25.0, ColonyHazardState.NONE));
        return buildRigInternal(
                catalogue,
                sysKnowledge,
                fleets,
                List.of(),
                facilitiesList,
                mergedColonies,
                holdings,
                List.of(),
                Map.of(),
                Map.of(),
                List.of(),
                new Politics(holdings, factions),
                techOverrides,
                storyClocks,
                spaceLocal,
                improvements,
                credits,
                random);
    }

    private static TestRig buildRigInternal(
            DefinitionCatalogue catalogue,
            Map<SystemId, SystemKnowledge> sysKnowledge,
            List<PlayerFleet> fleets,
            List<TradeRoute> routes,
            List<FacilityInstallation> facilitiesList,
            Map<BodyRef, ColonyState> colonies,
            List<Politics.Holding> holdings,
            List<ColonySetupTask> starterTasks,
            Map<BodyRef, Integer> infoOverrides,
            Map<BodyRef, OreStock> remoteOres,
            List<LisonianForeignEntry> lisonianForces,
            Politics politics,
            Map<InventionId, ResearchKnowledge> techOverrides,
            StoryClockState storyClocks,
            SpaceLocalState spaceLocal,
            ImprovementSelections improvements,
            long credits,
            ScriptedRandom random) {
        var sysKnowledgeMap = new LinkedHashMap<SystemId, SystemKnowledge>(sysKnowledge);
        for (SystemDefinition sys : catalogue.systems()) {
            sysKnowledgeMap.putIfAbsent(sys.id(), SystemKnowledge.HIDDEN);
        }
        var planetKnowledge = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        var bodyKnowledge = new ArrayList<BodyKnowledge>();
        for (BodyDefinition bd : catalogue.bodies()) {
            BodyRef ref = bd.location();
            if (ref instanceof BodyRef.Planet planet) {
                SystemKnowledge sysStatus = sysKnowledgeMap.getOrDefault(planet.system(), SystemKnowledge.HIDDEN);
                planetKnowledge.putIfAbsent(
                        planet, sysStatus.isOpen() ? PlanetKnowledge.EXPLORED : PlanetKnowledge.HIDDEN);
            }
            int info = infoOverrides.getOrDefault(ref, 0);
            bodyKnowledge.add(new BodyKnowledge(ref, info > 0, info, false));
        }
        var universe = new UniverseKnowledge(Map.of(), sysKnowledgeMap, planetKnowledge, bodyKnowledge);

        var techStates = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionDefinition inv : catalogue.inventions()) {
            ResearchKnowledge defaultK = inv.id().equals(new InventionId("hyperspace-drive"))
                            || inv.id().equals(new InventionId("control-centre"))
                    ? ResearchKnowledge.DONE
                    : ResearchKnowledge.UNKNOWN;
            ResearchKnowledge k = techOverrides.getOrDefault(inv.id(), defaultK);
            techStates.put(inv.id(), k);
            researchWork.put(inv.id().value(), k == ResearchKnowledge.DONE ? 0 : 10_000);
        }
        var tech = new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(), techStates);

        var facilityEntries = new ArrayList<OrderedEntityRegistry.Entry<FacilityInstallation>>(facilitiesList.size());
        long fSeq = 0L;
        for (FacilityInstallation inst : facilitiesList) {
            fSeq++;
            facilityEntries.add(new OrderedEntityRegistry.Entry<>(EntityId.of(EntityKind.FACILITY, fSeq), inst));
        }
        var facilityRegistry = OrderedEntityRegistry.restore(EntityKind.FACILITY, "", fSeq, facilityEntries);

        var fleetEntries = new ArrayList<OrderedEntityRegistry.Entry<PlayerFleet>>(fleets.size());
        long pfSeq = 0L;
        for (PlayerFleet pf : fleets) {
            pfSeq++;
            fleetEntries.add(new OrderedEntityRegistry.Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, pfSeq), pf));
        }

        var localEntries = new ArrayList<OrderedEntityRegistry.Entry<LocalForce>>();
        localEntries.add(new OrderedEntityRegistry.Entry<>(
                EntityId.of(EntityKind.LOCAL_FORCE, 1L),
                new LocalForce(
                        HOME, "New Earth forces", UnitCounts.zero(), UnitWeapons.zero(), 10, LocalForce.ZERO_ITEMS)));
        long lfSeq = 1L;
        for (Politics.Holding h : holdings) {
            if (h.owner() instanceof Politics.Player && !HOME.equals(h.body())) {
                lfSeq++;
                localEntries.add(new OrderedEntityRegistry.Entry<>(
                        EntityId.of(EntityKind.LOCAL_FORCE, lfSeq),
                        new LocalForce(
                                h.body(),
                                "Colony forces",
                                UnitCounts.zero(),
                                UnitWeapons.zero(),
                                10,
                                LocalForce.ZERO_ITEMS)));
            }
        }

        var foreignEntries = new ArrayList<OrderedEntityRegistry.Entry<ForeignForce>>();
        long maxLisonian = 0L;
        for (LisonianForeignEntry lfe : lisonianForces) {
            foreignEntries.add(new OrderedEntityRegistry.Entry<>(
                    EntityId.scoped(EntityKind.FOREIGN_FORCE, LISONIAN.value(), lfe.sequence()), lfe.force()));
            maxLisonian = Math.max(maxLisonian, lfe.sequence());
        }
        foreignEntries.add(new OrderedEntityRegistry.Entry<>(
                EntityId.scoped(EntityKind.FOREIGN_FORCE, UNDORLING.value(), 1L),
                new ForeignForce(
                        Optional.of(LYRAE_1),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.NONE,
                        0,
                        0,
                        unitCounts(UnitClass.HUNTER, 2))));

        var foreignAlloc = new LinkedHashMap<FactionId, Long>();
        foreignAlloc.put(LISONIAN, Math.max(1L, maxLisonian));
        foreignAlloc.put(UNDORLING, 1L);

        var forces = new Forces(
                localEntries,
                List.of(),
                foreignEntries,
                fleetEntries,
                lfSeq,
                foreignAlloc,
                pfSeq,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.None(),
                routes);

        var mergedColonies = new LinkedHashMap<BodyRef, ColonyState>(colonies);
        mergedColonies.putIfAbsent(HOME, ColonyState.founded(10_000, 20, 3, 25.0, ColonyHazardState.NONE));
        var colonyEntries = new ArrayList<OpeningRecords.Colony>();
        var colonyDetails = new ArrayList<ColonyDetail>();
        RetainedEconomyState.exportColonies(mergedColonies, colonyEntries, colonyDetails);

        var deployments = new ArrayList<OpeningRecords.Deployment>();
        for (BodyRef body : mergedColonies.keySet()) {
            deployments.add(new OpeningRecords.Deployment(body.toBodyId().value(), 0, 0, SatelliteState.NONE, 0));
        }

        var appointments = new EnumMap<StaffRole, String>(StaffRole.class);
        appointments.put(StaffRole.PILOT, "jack-benson");
        appointments.put(StaffRole.BUILDER, "elanor-brady");
        appointments.put(StaffRole.FIGHTER, "kyle-douglas");
        appointments.put(StaffRole.DEVELOPER, "thomas-dempsey");
        var exp = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole r : StaffRole.values()) {
            exp.put(r, 80);
        }
        var personnelSnap = new PersonnelSnapshot(
                appointments, exp, new DisciplineLevels(4, 4, 4, 4), List.of(), Optional.empty(), 0);
        var slSnap = new SpaceLocalSnapshot(
                spaceLocal.activeJobs(), spaceLocal.localFlags(), Optional.empty(), spaceLocal.windowComponentStamps());

        var economy = new RetainedEconomyState(
                0,
                remoteOres,
                List.of(),
                colonyDetails,
                personnelSnap,
                slSnap,
                Optional.empty(),
                HOME,
                "",
                false,
                0,
                List.of(),
                List.of(),
                FleetListMode.MOBILE,
                fleetEntries.isEmpty() ? "" : fleetEntries.getFirst().id().sequenceDecimal(),
                "",
                storyClocks,
                new SettledInteraction.None(),
                AMNESTY.value(),
                starterTasks);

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
                Map.of(),
                availStrings);
        var strategic = new StrategicState(politics, forces, records, economy);
        var init = new InitialisedCampaign(
                UUID.nameUUIDFromBytes("antares-league-test".getBytes()),
                HeroId.HERO_ONE,
                improvements,
                random,
                6_000,
                new GameDate(2929, 1, 1, 0),
                0,
                credits,
                OreAmounts.ZERO,
                100,
                1,
                universe,
                facilityRegistry,
                tech,
                strategic);

        var lock = new SessionLock();
        var preState = SessionWorkflowState.initialise(
                lock,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults().withDefaultImprovements(improvements),
                true,
                CoreTestCatalogues.standardSeed(catalogue));
        var campaign = new CampaignState(lock, init, catalogue);
        var saves = new SnapshotSaveStorage();
        var rig = new TestRig(lock, catalogue, preState, campaign, saves, random);
        lock.runLocked(() -> {
            preState.installCampaign(campaign);
            preState.activeScreen(NavigationScreen.COMMAND_ROOM);
        });
        return rig;
    }

    private static TestRig loadIntoFreshSession(
            DefinitionCatalogue catalogue,
            SnapshotSaveStorage saves,
            SaveSlot slot,
            ImprovementSelections improvements,
            long freshSeed) {
        var lock = new SessionLock();
        var preState = SessionWorkflowState.initialise(
                lock,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults().withDefaultImprovements(improvements),
                true,
                CoreTestCatalogues.standardSeed(catalogue));
        var resOpen = lock.supplyLocked(() -> SessionCommandHandler.handle(
                preState,
                catalogue,
                () -> new ReunionLcg32(0L),
                () -> 123L,
                1L,
                false,
                saves,
                new GameCommand.OpenEntryDisk()));
        assertThat(resOpen).isInstanceOf(CommandDispatchResult.Applied.class);
        var resLoad = lock.supplyLocked(() -> SessionCommandHandler.handle(
                preState,
                catalogue,
                () -> new ReunionLcg32(freshSeed),
                () -> freshSeed,
                2L,
                false,
                saves,
                new GameCommand.LoadSave(slot)));
        assertThat(resLoad).as("LoadSave %s -> %s", slot, resLoad).isInstanceOf(CommandDispatchResult.Applied.class);
        CampaignState restored = lock.supplyLocked(() -> preState.campaign().orElseThrow());
        var rig = new TestRig(lock, catalogue, preState, restored, saves, new ScriptedRandom());
        rig.revision = 3L;
        return rig;
    }

    private static CommandDispatchResult submit(TestRig rig, GameCommand cmd) {
        return rig.lock.supplyLocked(() -> SessionCommandHandler.handle(
                rig.preState, rig.catalogue, () -> rig.random, () -> 123L, rig.revision++, false, rig.saves, cmd));
    }

    private static void assertApplied(TestRig rig, GameCommand cmd) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Applied.class);
    }

    private static void assertRejected(TestRig rig, GameCommand cmd) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Rejected.class);
    }

    private static void advanceHourWaitNoAck(TestRig rig) {
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
    }

    private static void advanceAndAckAll(TestRig rig) {
        advanceHourWaitNoAck(rig);
        int count = 0;
        while (!(active(rig).pendingNotice() instanceof PendingNoticeView.None)) {
            PendingNoticeView pn = active(rig).pendingNotice();
            assertThat(++count).isLessThanOrEqualTo(MAX_DRAIN_NOTICES);
            assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
        }
    }

    private static CampaignView.Active active(TestRig rig) {
        return rig.lock.supplyLocked(() -> (CampaignView.Active) rig.preState.publicCampaignView());
    }

    private static NavigationScreen screenOf(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.preState.activeScreen());
    }

    private static UnitCounts unitCounts(UnitClass cls, int count) {
        var counts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            counts.put(uc, uc == cls ? count : 0);
        }
        return new UnitCounts(counts);
    }

    private static String noticeIdOf(PendingNoticeView pn) {
        return switch (pn) {
            case PendingNoticeView.IdeaReady n -> n.noticeId();
            case PendingNoticeView.CourseCompleted n -> n.noticeId();
            case PendingNoticeView.CivilNotice n -> n.noticeId();
            case PendingNoticeView.DiscoveryPrompt n -> n.noticeId();
            case PendingNoticeView.LocalJobReturned n -> n.noticeId();
            case PendingNoticeView.ResearchCompleted n -> n.noticeId();
            case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
            case PendingNoticeView.MoonExploration n -> n.noticeId();
            case PendingNoticeView.ReconNotice n -> n.noticeId();
            case PendingNoticeView.SatelliteTheft n -> n.noticeId();
            case PendingNoticeView.FirstContact n -> n.noticeId();
            case PendingNoticeView.StoryMessageLine n -> n.noticeId();
            case PendingNoticeView.ColonyFounded n -> n.noticeId();
            case PendingNoticeView.CampaignAlert n -> n.noticeId();
            case PendingNoticeView.None _ -> "";
        };
    }

    private static final class ScriptedRandom implements SemanticRandom {
        private final Map<Integer, Deque<Integer>> queuedByBound = new LinkedHashMap<>();
        private long draws;

        void queue(int bound, int... values) {
            Deque<Integer> q = queuedByBound.computeIfAbsent(bound, _ -> new ArrayDeque<>());
            for (int v : values) {
                q.addLast(v);
            }
        }

        @Override
        public long stateUnsigned() {
            return 0L;
        }

        @Override
        public long drawCount() {
            return draws;
        }

        @Override
        public long nextUnsigned32() {
            draws++;
            return 0L;
        }

        @Override
        public int nextWord(int bound) {
            draws++;
            if (bound <= 1) {
                return 0;
            }
            Deque<Integer> q = queuedByBound.get(bound);
            if (q != null && !q.isEmpty()) {
                return Math.floorMod(q.removeFirst(), bound);
            }
            return 0;
        }
    }

    private static final class TestRig {
        final SessionLock lock;
        final DefinitionCatalogue catalogue;
        final SessionWorkflowState preState;
        final CampaignState campaign;
        final SnapshotSaveStorage saves;
        final ScriptedRandom random;
        long revision = 1L;

        TestRig(
                SessionLock lock,
                DefinitionCatalogue catalogue,
                SessionWorkflowState preState,
                CampaignState campaign,
                SnapshotSaveStorage saves,
                ScriptedRandom random) {
            this.lock = lock;
            this.catalogue = catalogue;
            this.preState = preState;
            this.campaign = campaign;
            this.saves = saves;
            this.random = random;
        }
    }

    private static FactionRelation toRelation(int code) {
        return switch (code) {
            case -1 -> FactionRelation.ELIMINATED;
            case 0 -> FactionRelation.UNCONTACTED;
            case 1, 2 -> FactionRelation.HOSTILE;
            case 3, 4 -> FactionRelation.NEUTRAL;
            case 6 -> FactionRelation.ALLIED;
            default -> throw new IllegalArgumentException("Unexpected relation code: " + code);
        };
    }
}
