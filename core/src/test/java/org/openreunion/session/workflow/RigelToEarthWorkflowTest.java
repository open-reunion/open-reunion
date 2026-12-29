package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.session.projection.SpaceLocalView.LocalJobView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.testing.CoreForceBuilders;
import org.openreunion.testing.CoreLateCampaignFixtures;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class RigelToEarthWorkflowTest {
    private static final SystemId RIGEL = new SystemId("rigel");
    private static final SystemId SUN = new SystemId("sun");
    private static final BodyRef.Planet HOME = BodyRef.planet(new SystemId("amnesty"), 5);
    private static final BodyRef.Planet RIGEL_1 = BodyRef.planet(RIGEL, 1);
    private static final BodyRef.Planet RIGEL_2 = BodyRef.planet(RIGEL, 2);
    private static final BodyRef.Planet SUN_1 = BodyRef.planet(SUN, 1);
    private static final BodyRef.Planet SUN_2 = BodyRef.planet(SUN, 2);
    private static final BodyRef.Planet EARTH = BodyRef.planet(SUN, 3);
    private static final BodyRef.Planet SUN_4 = BodyRef.planet(SUN, 4);
    private static final BodyRef.Planet SUN_5 = BodyRef.planet(SUN, 5);
    private static final BodyRef.Planet SUN_6 = BodyRef.planet(SUN, 6);
    private static final BodyRef.Planet SUN_7 = BodyRef.planet(SUN, 7);
    private static final BodyRef.Planet SUN_8 = BodyRef.planet(SUN, 8);
    private static final FactionId SYONIAN = new FactionId("syonian");
    private static final FactionId EARTHLING = new FactionId("earthling");
    private static final InventionId PLASMA_GUN = new InventionId("plasma-gun");
    private static final InventionId MISSILE_LAUNCHER = new InventionId("missile-launcher");
    private static final InventionId MENTAL_RADAR = new InventionId("mental-radar");
    private static final InventionId ENERGY_SHIELD = new InventionId("energy-shield");
    private static final FacilityTypeId ENERGY_SHIELD_FACILITY = new FacilityTypeId("energy-shield");

    @Test
    @DisplayName(
            "Rigel arrival opens system and names Rigel 1 while keeping Rigel 2 hidden; dock or launch at Rigel 1 emits blocking line 31 before ACK, offers late weapons + schedules Mental Radar + opens Scene 6 on ACK, and never repeats")
    void rigelExplorationAndWreckViaDockAndLaunchWithCarrierRefusal() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        PlayerFleet scout = armyFleet("Scout", HOME, FleetStatus.ORBITING, 2, 1, 0, 0);
        PlayerFleet carrier = carrierFleet("Carrier", RIGEL_1, 1, 1, 0);
        var random = new ScriptedRandom();
        random.queueWord(20, 17);
        var rig = buildRig(
                catalogue,
                random,
                500_000L,
                OreAmounts.ZERO,
                List.of(scout, carrier),
                Map.of(),
                3,
                3,
                0,
                defaultEarthGarrison(),
                SpaceLocalState.initial());

        // Travel Scout from Home to known-not-open Rigel (0 -> 1).
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetInterstellarMove("1", RIGEL.value()));

        var notices = new ArrayList<PendingNoticeView>();
        advanceHoursCollecting(
                rig,
                300,
                () -> {
                    PlayerFleetView view = findFleet(active(rig), "1");
                    return view.status() == FleetStatus.ORBITING
                            && RIGEL_1.taggedKey().equals(view.targetBodyId());
                },
                notices,
                true,
                false);

        assertThat(notices)
                .anySatisfy(n -> assertThat(n).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
                    assertThat(alert.kind()).isEqualTo("SYSTEM_EXPLORED");
                    assertThat(alert.targetId()).isEqualTo("rigel");
                }));
        assertThat(notices)
                .anySatisfy(n -> assertThat(n)
                        .isInstanceOfSatisfying(
                                PendingNoticeView.DiscoveryPrompt.class,
                                d -> assertThat(d.bodyId()).isEqualTo(RIGEL_1.taggedKey())));
        assertThat(notices)
                .anySatisfy(n -> assertThat(n)
                        .isInstanceOfSatisfying(
                                PendingNoticeView.MoonExploration.class,
                                m -> assertThat(m.bodyId()).isEqualTo(RIGEL_1.taggedKey())));
        assertThat(notices)
                .noneSatisfy(n -> assertThat(n)
                        .isInstanceOfSatisfying(
                                PendingNoticeView.StoryMessageLine.class,
                                s -> assertThat(s.lineNumber()).isEqualTo(31)));

        CampaignDiagnostics afterArrival = diagnostics(rig);
        assertThat(afterArrival.universe().systems()).containsEntry(RIGEL, SystemKnowledge.EXPLORED);
        assertThat(afterArrival.universe().planets()).containsEntry(RIGEL_1, PlanetKnowledge.EXPLORED);
        assertThat(afterArrival.universe().planets()).containsEntry(RIGEL_2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR);
        assertThat(researchProject(active(rig), "plasma-gun").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(researchProject(active(rig), "missile-launcher").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);

        // Remote Carrier docking refusal at Rigel 1 produces no wreck reward.
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.SelectFleetGroup("2"));
        assertRejected(rig, new GameCommand.ToggleFleetLaunchOrDock("2"), RejectionReason.WRONG_PHASE);
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);

        // Lawful dock at Rigel 1 emits line 31 BEFORE ACK while keeping plasma-gun, missile-launcher, and mental-radar
        // untouched.
        long drawsBeforeDock = rig.random.drawCount();
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock("1"));
        assertThat(findFleet(active(rig), "1").status()).isEqualTo(FleetStatus.DOCKED);
        assertThat(rig.random.drawCount()).isEqualTo(drawsBeforeDock);
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                    assertThat(line.lineNumber()).isEqualTo(31);
                    assertThat(line.subjectId()).isEqualTo("plasma-gun");
                });
        assertThat(researchProject(active(rig), "plasma-gun").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(researchProject(active(rig), "missile-launcher").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.technology().ideaHours(MENTAL_RADAR)))
                .isEqualTo(-1);

        // RequestSave defers across blocking StoryMessageLine(31) and ALIEN_SCENE until DismissAlienScene.
        String line31Id = noticeIdOf(active(rig).pendingNotice());
        assertApplied(rig, new GameCommand.RequestSave(10, "defer-31"));
        assertThat(saveStatusOf(rig)).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(rig.saves.read(new SaveSlot.ManualSlot(10), catalogue))
                .isNotInstanceOf(SaveStorage.LoadResult.Loaded.class);
        assertApplied(rig, new GameCommand.AcknowledgeNotice(line31Id));
        assertThat(rig.random.drawCount()).isEqualTo(drawsBeforeDock + 1L);
        assertThat(researchProject(active(rig), "plasma-gun").knowledge()).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(researchProject(active(rig), "missile-launcher").knowledge())
                .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.technology().ideaHours(MENTAL_RADAR)))
                .isEqualTo(117);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(rig).economy().diplomacy().activeAlienScene()).isEqualTo(6);
        assertThat(saveStatusOf(rig)).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(rig.saves.read(new SaveSlot.ManualSlot(10), catalogue))
                .isNotInstanceOf(SaveStorage.LoadResult.Loaded.class);
        assertApplied(rig, new GameCommand.DismissAlienScene());
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(saveStatusOf(rig)).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(rig.saves.read(new SaveSlot.ManualSlot(10), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Loaded.class);

        // Subsequent launch/dock and carried satellite deploy do not repeat the wreck or consume RNG.
        assertApplied(rig, new GameCommand.OpenFleetControl());
        long drawsAfterAck = rig.random.drawCount();
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock("1"));
        assertThat(findFleet(active(rig), "1").status()).isEqualTo(FleetStatus.ORBITING);
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock("1"));
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(rig.random.drawCount()).isEqualTo(drawsAfterAck);

        // Separate control: lawful launch toggle (DOCKED -> ORBITING) when plasma-gun is UNKNOWN triggers line 31 too.
        PlayerFleet dockedScout = armyFleet("DockedScout", RIGEL_1, FleetStatus.DOCKED, 2, 0, 0, 0);
        var openRig = buildOpenRigelRig(catalogue, List.of(dockedScout), SpaceLocalState.initial());
        assertApplied(openRig, new GameCommand.OpenFleetControl());
        assertApplied(openRig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(openRig, new GameCommand.ToggleFleetLaunchOrDock("1"));
        assertThat(findFleet(active(openRig), "1").status()).isEqualTo(FleetStatus.ORBITING);
        assertThat(active(openRig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        l -> assertThat(l.lineNumber()).isEqualTo(31));
    }

    @Test
    @DisplayName(
            "Carried regular satellite, Spy Satellite, and Spy Ship deployments at Rigel 1 spend payload first, trigger line 31 once, and prevent repeat on later dock")
    void rigel1WreckViaCarriedDeployments() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();

        // 1) Carried Spy Satellite deployment at Rigel 1
        PlayerFleet carrier = carrierFleet("Carrier", RIGEL_1, 1, 1, 0);
        PlayerFleet scout = armyFleet("Scout", RIGEL_1, FleetStatus.ORBITING, 2, 0, 0, 0);
        var spySatRandom = new ScriptedRandom();
        spySatRandom.queueWord(20, 9);
        var spySatRig = buildOpenRigelRig(catalogue, spySatRandom, List.of(carrier, scout), SpaceLocalState.initial());

        assertApplied(spySatRig, new GameCommand.OpenStarMap());
        long drawsBeforeDeploy = spySatRig.random.drawCount();
        assertApplied(spySatRig, new GameCommand.DeploySpySatellite(RIGEL_1.taggedKey()));

        // Pre-ACK: payload deducted, satellite placed = 2, weapons still UNKNOWN, 0 RNG draws.
        assertThat(spySatRig.random.drawCount()).isEqualTo(drawsBeforeDeploy);
        assertThat(active(spySatRig).economy().recon().bodySatellites())
                .containsEntry(RIGEL_1.taggedKey(), SatelliteState.SPY);
        assertThat(findFleet(active(spySatRig), "1").slots().stream()
                        .filter(s -> s.row() == 0 && s.slotIndex() == 0)
                        .findFirst()
                        .orElseThrow()
                        .attachments()
                        .get(1))
                .isZero();
        assertThat(active(spySatRig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        l -> assertThat(l.lineNumber()).isEqualTo(31));
        assertThat(researchProject(active(spySatRig), "plasma-gun").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);

        assertApplied(
                spySatRig,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(spySatRig).pendingNotice())));
        assertThat(researchProject(active(spySatRig), "plasma-gun").knowledge())
                .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(researchProject(active(spySatRig), "missile-launcher").knowledge())
                .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(spySatRig.lock.supplyLocked(
                        () -> spySatRig.campaign.technology().ideaHours(MENTAL_RADAR)))
                .isEqualTo(109);
        assertThat(screenOf(spySatRig)).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(spySatRig).economy().diplomacy().activeAlienScene()).isEqualTo(6);
        assertApplied(spySatRig, new GameCommand.DismissAlienScene());

        // Later dock at Rigel 1 does not repeat wreck.
        assertApplied(spySatRig, new GameCommand.OpenFleetControl());
        assertApplied(spySatRig, new GameCommand.SelectFleetGroup("2"));
        assertApplied(spySatRig, new GameCommand.ToggleFleetLaunchOrDock("2"));
        assertThat(active(spySatRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);

        // 2) Regular carried satellite deployment at Rigel 1
        PlayerFleet regCarrier = carrierFleet("CarrierReg", RIGEL_1, 1, 0, 0);
        var regRig = buildOpenRigelRig(catalogue, new ScriptedRandom(), List.of(regCarrier), SpaceLocalState.initial());
        assertApplied(regRig, new GameCommand.OpenStarMap());
        assertApplied(regRig, new GameCommand.DeployCarriedSatellite(RIGEL_1.taggedKey()));
        assertThat(active(regRig).economy().recon().bodySatellites())
                .containsEntry(RIGEL_1.taggedKey(), SatelliteState.REGULAR);
        assertThat(active(regRig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        l -> assertThat(l.lineNumber()).isEqualTo(31));

        // 3) Carried Spy Ship deployment check (synthetic foreign-owned Rigel 1 at Info 30)
        PlayerFleet spyShipCarrier = carrierFleet("CarrierShip", RIGEL_1, 0, 0, 1);
        var spyShipRig = buildOpenRigelRig(
                catalogue, new ScriptedRandom(), List.of(spyShipCarrier), SpaceLocalState.initial(), true);
        assertApplied(spyShipRig, new GameCommand.OpenStarMap());
        assertApplied(spyShipRig, new GameCommand.DeploySpyShip(RIGEL_1.taggedKey()));
        assertThat(active(spyShipRig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        l -> assertThat(l.lineNumber()).isEqualTo(31));
        assertApplied(
                spyShipRig,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(spyShipRig).pendingNotice())));
        assertThat(screenOf(spyShipRig)).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(spyShipRig).economy().diplomacy().activeAlienScene()).isEqualTo(6);
    }

    @Test
    @DisplayName(
            "Mental Radar pauses countdown when Developer is away, emits blocking line 33 at 50 remaining, completes to DONE without revealing Rigel 2, and unlocks later D4 Rigel 2 discovery")
    void mentalRadarCountdownBlockingLine33CompletionAndSeparateDiscovery() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        PlayerFleet scout = armyFleet("Scout", RIGEL_1, FleetStatus.ORBITING, 2, 0, 0, 0);
        var random = new ScriptedRandom();
        random.queueWord(20, 0); // 100 + 0 = 100 hours
        var rig = buildOpenRigelRig(catalogue, random, List.of(scout), SpaceLocalState.initial());

        // Trigger Rigel 1 wreck and ACK line 31 -> Mental Radar timer = 100
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock("1"));
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertApplied(rig, new GameCommand.DismissAlienScene());

        // Unhired/absent developer (StaffHired[3] == 0) pauses Mental Radar countdown just like a loaned developer.
        setDeveloperHired(rig, false);
        advanceHours(rig, 2);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.technology().ideaHours(MENTAL_RADAR)))
                .isEqualTo(100);
        setDeveloperHired(rig, true);

        // Loan developer for 2 hours -> countdown must NOT decrement while Developer is unavailable!
        setScientistLoanTimer(rig, 5);
        advanceHours(rig, 2);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.technology().ideaHours(MENTAL_RADAR)))
                .isEqualTo(100);

        // End developer loan, advance 49 staffed hours -> timer reaches 51
        setScientistLoanTimer(rig, 0);
        advanceHours(rig, 49);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.technology().ideaHours(MENTAL_RADAR)))
                .isEqualTo(51);

        // 50th staffed hour (51 -> 50) emits blocking StoryMessageLine(33, "mental-radar") while still UNKNOWN!
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                    assertThat(line.lineNumber()).isEqualTo(33);
                    assertThat(line.subjectId()).isEqualTo("mental-radar");
                });
        assertThat(researchProject(active(rig), "mental-radar").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign.technology().ideaHours(MENTAL_RADAR)))
                .isEqualTo(50);

        String line33Id = noticeIdOf(active(rig).pendingNotice());
        assertApplied(rig, new GameCommand.RequestSave(10, "defer-33"));
        assertThat(saveStatusOf(rig)).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(rig.saves.read(new SaveSlot.ManualSlot(10), catalogue))
                .isNotInstanceOf(SaveStorage.LoadResult.Loaded.class);
        assertRejected(rig, new GameCommand.AcknowledgeNotice("bad-id"), RejectionReason.INVALID_TARGET);
        assertApplied(rig, new GameCommand.AcknowledgeNotice(line33Id));
        assertThat(saveStatusOf(rig)).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(rig.saves.read(new SaveSlot.ManualSlot(10), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        assertThat(active(rig).economy().messages()).anySatisfy(msg -> {
            assertThat(msg.kind()).isEqualTo("MESSAGE_LINE");
            assertThat(msg.subjectId()).isEqualTo("mental-radar");
            assertThat(msg.messageLine()).isEqualTo(33);
        });

        // Advance 49 more staffed hours -> timer at 1, then 50th hour emits IdeaReady(mental-radar) while still UNKNOWN
        advanceHours(rig, 49);
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.IdeaReady.class,
                        idea -> assertThat(idea.inventionId()).isEqualTo("mental-radar"));
        assertThat(researchProject(active(rig), "mental-radar").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);

        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(researchProject(active(rig), "mental-radar").knowledge()).isEqualTo(ResearchKnowledge.AVAILABLE);
        assertThat(researchProject(active(rig), "plasma-gun").knowledge()).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(researchProject(active(rig), "missile-launcher").knowledge())
                .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);

        // Research Mental Radar to completion (baseTime 10000, exp 90 -> 90/hr -> 112 hours).
        // Queue a high Unsigned32 miss on the completion hour so D4 doesn't discover on a later hour until tested.
        assertApplied(rig, new GameCommand.OpenResearch());
        assertApplied(rig, new GameCommand.ToggleResearch("mental-radar"));
        for (int i = 0; i < 120; i++) {
            rig.random.queueUnsigned32(0xFFFFFFFFL);
        }
        var researchNotices = new ArrayList<PendingNoticeView>();
        advanceHoursCollecting(
                rig,
                120,
                () -> researchProject(active(rig), "mental-radar").knowledge() == ResearchKnowledge.DONE,
                researchNotices);
        assertThat(researchNotices)
                .anySatisfy(n -> assertThat(n)
                        .isInstanceOfSatisfying(
                                PendingNoticeView.ResearchCompleted.class,
                                rc -> assertThat(rc.inventionId()).isEqualTo("mental-radar")));
        assertThat(diagnostics(rig).universe().planets())
                .containsEntry(RIGEL_2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR);
        assertThat(manufacturingStock(active(rig), "cruiser")).isZero();
        assertApplied(rig, new GameCommand.OpenInfoBuy());
        assertRejected(rig, new GameCommand.OpenManufacturingEditor("mental-radar"), RejectionReason.INVALID_TARGET);

        // Next hourly D4 pass (with draw = 0 < threshold) discovers Rigel 2 via Route.MENTAL_RADAR!
        rig.random.clearUnsigned32Queue();
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(rig).pendingNotice()).isInstanceOfSatisfying(PendingNoticeView.DiscoveryPrompt.class, d -> {
            assertThat(d.bodyId()).isEqualTo(RIGEL_2.taggedKey());
            assertThat(d.route()).isEqualTo(DiscoveryRoute.MENTAL_RADAR);
        });
        String discoveryId = noticeIdOf(active(rig).pendingNotice());
        assertApplied(rig, new GameCommand.AcknowledgeDiscoveryNaming(discoveryId, "Syon Prime"));
        assertThat(diagnostics(rig).universe().planets()).containsEntry(RIGEL_2, PlanetKnowledge.DISCOVERED);
        assertThat(active(rig).knownBodies().stream()
                        .filter(b -> RIGEL_2.taggedKey().equals(b.bodyId()))
                        .findFirst()
                        .orElseThrow()
                        .displayName())
                .isEqualTo("Syon Prime");
    }

    @Test
    @DisplayName(
            "Carrier at Rigel 2 avoids Syonian contact; non-carrier arrival triggers FirstContact -> line 29 -> Talk 10 menus 1..6; q6 atomically reveals Sol, grants Energy Shield DONE with zero facilities/stock, exposes Bounty Hunter, and preserves Stage 6")
    void syonianContactAndTalk10MenusAndAtomicRevelation() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        PlayerFleet carrier = carrierFleet("Carrier", RIGEL_1, 1, 0, 0);
        PlayerFleet scout = armyFleet("Scout", RIGEL_1, FleetStatus.ORBITING, 2, 0, 0, 0);
        var rig =
                buildOpenRigelRig(catalogue, new ScriptedRandom(), List.of(carrier, scout), SpaceLocalState.initial());
        // Advance one hour with Mental Radar DONE so D4 discovers Rigel 2 cleanly
        grantInventions(rig, MENTAL_RADAR);
        advanceHoursUntil(
                rig, 5, () -> diagnostics(rig).universe().planets().get(RIGEL_2) == PlanetKnowledge.DISCOVERED);

        // Carrier moving to Rigel 2 does NOT contact Syonians!
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetMove("1", RIGEL_2.taggedKey()));
        advanceHoursUntil(
                rig,
                120,
                () -> findFleet(active(rig), "1").status() == FleetStatus.ORBITING
                        && RIGEL_2.taggedKey()
                                .equals(findFleet(active(rig), "1").targetBodyId()));
        assertThat(diagnostics(rig).strategic().politics().relationOf(SYONIAN)).isEqualTo(FactionRelation.UNCONTACTED);
        assertThat(diagnostics(rig).universe().systems()).containsEntry(SUN, SystemKnowledge.HIDDEN);

        // Non-carrier Scout arrival at Rigel 2 emits FirstContact("syonian") before relation changes.
        assertApplied(rig, new GameCommand.SelectFleetGroup("2"));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetMove("2", RIGEL_2.taggedKey()));
        advanceHoursUntilNotice(rig, 120, () -> active(rig).pendingNotice() instanceof PendingNoticeView.FirstContact);
        assertThat(active(rig).pendingNotice()).isInstanceOfSatisfying(PendingNoticeView.FirstContact.class, fc -> {
            assertThat(fc.factionId()).isEqualTo("syonian");
            assertThat(fc.bodyId()).isEqualTo(RIGEL_2.taggedKey());
        });
        assertThat(diagnostics(rig).strategic().politics().relationOf(SYONIAN)).isEqualTo(FactionRelation.UNCONTACTED);
        assertThat(diagnostics(rig).universe().systems()).containsEntry(SUN, SystemKnowledge.HIDDEN);

        // ACK FirstContact -> syonian relation becomes 6, emits StoryMessageLine(29), Talk 10 not yet entered.
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(diagnostics(rig).strategic().politics().relationOf(SYONIAN)).isEqualTo(FactionRelation.ALLIED);
        assertThat(screenOf(rig)).isNotEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                    assertThat(line.lineNumber()).isEqualTo(29);
                    assertThat(line.subjectId()).isEqualTo("syonian");
                });
        assertThat(diagnostics(rig).universe().systems()).containsEntry(SUN, SystemKnowledge.HIDDEN);

        // RequestSave defers across blocking StoryMessageLine(29) until ACK opens Talk 10 Menu 1.
        assertApplied(rig, new GameCommand.RequestSave(10, "defer-29"));
        assertThat(saveStatusOf(rig)).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(rig.saves.read(new SaveSlot.ManualSlot(10), catalogue))
                .isNotInstanceOf(SaveStorage.LoadResult.Loaded.class);
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(saveStatusOf(rig)).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(rig.saves.read(new SaveSlot.ManualSlot(10), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        assertThat(active(rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(10, 1, List.of(1), false, 0, 0));

        // q1..q5 keep sun hidden (-1), energy-shield UNKNOWN, BOUNTY_HUNTER availability 1, storyGrade 6.
        for (int menu = 1; menu <= 5; menu++) {
            assertApplied(rig, new GameCommand.AnswerAlienTalk(menu));
            assertThat(active(rig).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(10, menu, List.of(menu), true, menu + 1, menu + 1));
            assertThat(diagnostics(rig).universe().systems()).containsEntry(SUN, SystemKnowledge.HIDDEN);
            assertThat(researchProject(active(rig), "energy-shield").knowledge())
                    .isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(active(rig).economy().spaceLocal().availability().get(LocalActor.BOUNTY_HUNTER))
                    .isEqualTo(1);
            assertThat(active(rig).storyGrade()).isEqualTo(6);
            assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
            assertThat(active(rig).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(10, menu + 1, List.of(menu + 1), false, 0, 0));
        }

        // q6 atomically reveals Sol (0), grants energy-shield DONE (0 facilities, 0 stock), exposes BOUNTY_HUNTER (2),
        // 0 RNG draws.
        long drawsBeforeQ6 = rig.random.drawCount();
        assertApplied(rig, new GameCommand.AnswerAlienTalk(6));
        assertThat(rig.random.drawCount()).isEqualTo(drawsBeforeQ6);
        assertThat(active(rig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(10, 6, List.of(6), true, 7, 0));
        assertThat(diagnostics(rig).universe().systems()).containsEntry(SUN, SystemKnowledge.DISCOVERED);
        for (int p = 1; p <= 8; p++) {
            assertThat(diagnostics(rig).universe().planets())
                    .containsEntry(BodyRef.planet(SUN, p), PlanetKnowledge.HIDDEN);
        }
        assertThat(researchProject(active(rig), "energy-shield").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active(rig).economy().manufacturing().entries().stream()
                        .noneMatch(e -> "energy-shield".equals(e.recipeId())))
                .isTrue();
        assertThat(facilitiesCount(rig, HOME, ENERGY_SHIELD_FACILITY)).isZero();
        assertThat(active(rig).economy().spaceLocal().availability().get(LocalActor.BOUNTY_HUNTER))
                .isEqualTo(2);
        assertThat(active(rig).storyGrade()).isEqualTo(6);
        assertThat(diagnostics(rig).strategic().politics().relationOf(EARTHLING))
                .isEqualTo(FactionRelation.UNCONTACTED);

        // ACK locked reply 7 returns cleanly to COMMAND_ROOM with no extra story message line.
        assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
    }

    @Test
    @DisplayName(
            "Bounty Hunter bar contract enforces Stranger rename, MKA gate, refusal Menu 3 branch, 100k debit, busy lock, and exact Earth garrison clamp on expiry with line 41 log")
    void bountyHunterContractAndEarthGarrisonClamp() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var sl = SpaceLocalState.initial();
        sl.setAvailability(LocalActor.BOUNTY_HUNTER, 2);
        Garrison positionedEarth = new Garrison(
                EARTH,
                CoreForceBuilders.unitCounts(Map.of(
                        UnitClass.HUNTER,
                        22,
                        UnitClass.STARFIGHTER,
                        33,
                        UnitClass.DESTROYER,
                        0,
                        UnitClass.CRUISER,
                        1,
                        UnitClass.TROOPER,
                        12,
                        UnitClass.BATTLE_TANK,
                        7,
                        UnitClass.AIRCRAFT,
                        15,
                        UnitClass.MISSILE_LAUNCHER,
                        10)));
        var random = new ScriptedRandom();
        random.queueWord(100, 12); // 100 + 12 = 112 hours
        var rig = buildRig(
                catalogue, random, 300_000L, OreAmounts.ZERO, List.of(), Map.of(), 3, 3, 40, positionedEarth, sl);
        mutateSnapshot(
                rig,
                snap -> new CampaignSnapshot(
                        snap.campaignId(),
                        snap.capturedRevision(),
                        snap.heroId(),
                        snap.improvements(),
                        snap.ruleSetId(),
                        snap.ruleSetRevision(),
                        snap.catalogueSetId(),
                        snap.catalogueFingerprint(),
                        snap.date(),
                        snap.opportunityCounter(),
                        snap.continuation(),
                        snap.admittedPhase(),
                        snap.admittedContext(),
                        snap.activeScreen(),
                        snap.credits(),
                        snap.homeOres(),
                        snap.productionRate(),
                        snap.storyGrade(),
                        snap.sampledDeadline(),
                        snap.elapsedHours(),
                        snap.universe(),
                        snap.facilities(),
                        snap.facilityAllocatorLastSequence(),
                        snap.inventions(),
                        snap.noticeAllocatorLastSequence(),
                        new StrategicState(
                                snap.strategic().politics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                                snap.strategic().forces(),
                                snap.strategic().records(),
                                snap.strategic().economy())));

        // 1) Initial visit opens Menu 1 (q1), sets BOUNTY_HUNTER_MET ("Stranger" -> "Bounty-Hunter").
        assertApplied(rig, new GameCommand.OpenSpaceLocal());
        assertThat(active(rig).economy().spaceLocal().hasFlag(SpaceLocalFlag.BOUNTY_HUNTER_MET))
                .isFalse();
        assertApplied(rig, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertLocalMenu(rig, "BOUNTY_HUNTER", 1, List.of(1));
        assertApplied(rig, new GameCommand.ChooseLocalQuestion(1));
        assertThat(active(rig).economy().spaceLocal().hasFlag(SpaceLocalFlag.BOUNTY_HUNTER_MET))
                .isTrue();
        assertApplied(rig, new GameCommand.AcknowledgeLocalReply());

        // 2) Without MKA (MKA_CONTACT_DISCLOSED unset), reopening enters Menu 6 (q7 -> reply 7 -> exit).
        assertApplied(rig, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertLocalMenu(rig, "BOUNTY_HUNTER", 6, List.of(7));
        assertApplied(rig, new GameCommand.ChooseLocalQuestion(7));
        assertApplied(rig, new GameCommand.AcknowledgeLocalReply());

        // 3) Grant MKA flag via MKA_CONTACT, then Bounty Hunter opens Menu 2 -> 4 -> 5.
        configureSpaceLocal(rig, Map.of(LocalActor.MKA_CONTACT, 2), Map.of(SpaceLocalFlag.MKA_CONTACT_DISCLOSED, true));
        assertApplied(rig, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertLocalMenu(rig, "BOUNTY_HUNTER", 2, List.of(2));
        assertApplied(rig, new GameCommand.ChooseLocalQuestion(2));
        assertApplied(rig, new GameCommand.AcknowledgeLocalReply());
        assertLocalMenu(rig, "BOUNTY_HUNTER", 4, List.of(3));
        assertApplied(rig, new GameCommand.ChooseLocalQuestion(3));
        assertApplied(rig, new GameCommand.AcknowledgeLocalReply());
        assertLocalMenu(rig, "BOUNTY_HUNTER", 5, List.of(4, 5));

        // Refuse q5: sets BOUNTY_HUNTER_REFUSED, zero debit, zero job, Earth garrison untouched.
        assertApplied(rig, new GameCommand.ChooseLocalQuestion(5));
        assertThat(active(rig).economy().spaceLocal().hasFlag(SpaceLocalFlag.BOUNTY_HUNTER_REFUSED))
                .isTrue();
        assertThat(active(rig).resources().credits()).isEqualTo(300_000L);
        assertThat(active(rig).economy().spaceLocal().activeJobs()).isEmpty();
        assertApplied(rig, new GameCommand.AcknowledgeLocalReply());

        // Reopen now enters Menu 3 (q6): accept debits 100k and starts bounty-hunt timer 112.
        assertApplied(rig, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertLocalMenu(rig, "BOUNTY_HUNTER", 3, List.of(6));
        assertApplied(rig, new GameCommand.ChooseLocalQuestion(6));
        assertThat(active(rig).resources().credits()).isEqualTo(200_000L);
        assertThat(active(rig).economy().spaceLocal().activeJobs()).containsExactly(new LocalJobView.BountyHunt(112));
        assertApplied(rig, new GameCommand.AcknowledgeLocalReply());

        // Busy actor cannot be reopened; Earth garrison untouched while job timer > 0.
        assertRejected(rig, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER), RejectionReason.WRONG_PHASE);
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        advanceHours(rig, 111);
        assertThat(active(rig).economy().spaceLocal().activeJobs()).containsExactly(new LocalJobView.BountyHunt(1));
        assertThat(diagnostics(rig).strategic().forces().garrisonAt(EARTH).orElseThrow())
                .isEqualTo(positionedEarth);

        // 112th hour expiry clamps Earth garrison BEFORE showing LocalJobReturned("BOUNTY_RETURNED")!
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.LocalJobReturned.class,
                        lr -> assertThat(lr.kind()).isEqualTo("BOUNTY_RETURNED"));

        UnitCounts expectedClamped = CoreForceBuilders.unitCounts(Map.of(
                UnitClass.HUNTER,
                2,
                UnitClass.STARFIGHTER,
                33,
                UnitClass.DESTROYER,
                0,
                UnitClass.CRUISER,
                0,
                UnitClass.TROOPER,
                12,
                UnitClass.BATTLE_TANK,
                0,
                UnitClass.AIRCRAFT,
                5,
                UnitClass.MISSILE_LAUNCHER,
                0));
        assertThat(diagnostics(rig)
                        .strategic()
                        .forces()
                        .garrisonAt(EARTH)
                        .orElseThrow()
                        .units())
                .isEqualTo(expectedClamped);
        assertThat(active(rig).economy().spaceLocal().availability().get(LocalActor.BOUNTY_HUNTER))
                .isEqualTo(1);
        assertThat(active(rig).economy().spaceLocal().activeJobs()).isEmpty();
        Politics postPol = diagnostics(rig).strategic().politics();
        assertThat(postPol.faction(EARTHLING).orElseThrow().alive()).isTrue();
        assertThat(postPol.relationOf(EARTHLING)).isEqualTo(FactionRelation.HOSTILE);
        assertThat(postPol.ownerOf(EARTH)).contains(new Politics.Foreign(EARTHLING));
        // Earthling foreign mobile force 1 untouched
        assertThat(diagnostics(rig)
                        .strategic()
                        .forces()
                        .foreignForce(EARTHLING, 1)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.CRUISER))
                .isEqualTo(2);

        // ACK logs Message line 41 with subject "earthling" and no duplicate return fires later.
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(active(rig).economy().messages()).anySatisfy(msg -> {
            assertThat(msg.kind()).isEqualTo("MESSAGE_LINE");
            assertThat(msg.subjectId()).isEqualTo("earthling");
            assertThat(msg.messageLine()).isEqualTo(41);
        });
        advanceHours(rig, 10);
        assertThat(diagnostics(rig)
                        .strategic()
                        .forces()
                        .garrisonAt(EARTH)
                        .orElseThrow()
                        .units())
                .isEqualTo(expectedClamped);

        // Direct Menu 5 q4 acceptance branch also debits 100k and starts deal 2 job.
        var directSl = SpaceLocalState.initial();
        directSl.setAvailability(LocalActor.BOUNTY_HUNTER, 2);
        directSl.setFlag(SpaceLocalFlag.BOUNTY_HUNTER_MET, true);
        directSl.setFlag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED, true);
        var directRig = buildRig(
                catalogue,
                new ScriptedRandom(),
                150_000L,
                OreAmounts.ZERO,
                List.of(),
                Map.of(),
                3,
                3,
                40,
                positionedEarth,
                directSl);
        assertApplied(directRig, new GameCommand.OpenSpaceLocal());
        assertApplied(directRig, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertApplied(directRig, new GameCommand.ChooseLocalQuestion(2));
        assertApplied(directRig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(directRig, new GameCommand.ChooseLocalQuestion(3));
        assertApplied(directRig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(directRig, new GameCommand.ChooseLocalQuestion(4));
        assertThat(active(directRig).resources().credits()).isEqualTo(50_000L);
        assertThat(active(directRig).economy().spaceLocal().activeJobs())
                .anySatisfy(j -> assertThat(j.actor()).isEqualTo(LocalActor.BOUNTY_HUNTER));
    }

    @Test
    @DisplayName(
            "Cruiser requires Orbital Space Station stock, Plasma Gun and Missile Launcher build/fit cleanly with short-stock refusal, Mental Radar has no recipe, knowledge alone fills zero stock, and Energy Shield requires rank-3 Builder")
    void lateManufacturingFittingAndOptionalEnergyShield() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        PlayerFleet army = armyFleet("Armada", HOME, FleetStatus.DOCKED, 0, 0, 0, 0);
        OreAmounts richOres = new OreAmounts(100_000, 100_000, 100_000, 100_000, 100_000, 100_000);
        var rig = buildRig(
                catalogue,
                new ScriptedRandom(),
                2_000_000L,
                richOres,
                List.of(army),
                Map.of("space-station", 0, "missile", 5),
                3,
                2,
                0,
                defaultEarthGarrison(),
                SpaceLocalState.initial());

        // Complete late tech via grantDirectly: plasma-gun, missile-launcher, mental-radar, energy-shield (cruiser
        // already DONE).
        grantInventions(rig, PLASMA_GUN, MISSILE_LAUNCHER, MENTAL_RADAR, ENERGY_SHIELD);
        // ResearchKnowledge alone fills zero stock or fleet slots.
        assertThat(manufacturingStock(active(rig), "cruiser")).isZero();
        assertThat(manufacturingStock(active(rig), "plasma-gun")).isZero();
        assertThat(manufacturingStock(active(rig), "missile-launcher")).isZero();

        // Cruiser fails with 0 space-station stock even with space-station DONE.
        assertApplied(rig, new GameCommand.OpenInfoBuy());
        assertRejected(rig, new GameCommand.OpenManufacturingEditor("cruiser"), RejectionReason.WRONG_PHASE);
        assertRejected(rig, new GameCommand.OpenManufacturingEditor("mental-radar"), RejectionReason.INVALID_TARGET);

        // Give 1 space-station stock -> Cruiser maxQuantity capped at 1, paid 340k + exact ores, 2000 work.
        rig.lock.runLocked(() -> rig.campaign.storesForTesting().addItems(new ItemId("space-station"), 1));
        assertApplied(rig, new GameCommand.OpenManufacturingEditor("cruiser"));
        assertThat(active(rig).economy().manufacturing().editor())
                .isInstanceOfSatisfying(
                        ActiveManufacturingEditorView.Open.class,
                        ed -> assertThat(ed.maxQuantity()).isEqualTo(1));
        assertApplied(rig, new GameCommand.AdjustManufacturingQuantity(2));
        assertThat(active(rig).economy().manufacturing().editor())
                .isInstanceOfSatisfying(
                        ActiveManufacturingEditorView.Open.class,
                        ed -> assertThat(ed.stagedQuantity()).isEqualTo(1));
        assertApplied(rig, new GameCommand.ConfirmManufacturingOrder());
        CampaignResources afterCruiserOrder = active(rig).resources();
        assertThat(afterCruiserOrder.credits()).isEqualTo(1_660_000L);
        assertThat(homeOresOf(afterCruiserOrder))
                .isEqualTo(new OreAmounts(90_000, 81_325, 87_623, 93_335, 98_800, 97_140));

        // Order 2 Plasma Guns (10,000 Cr) and 1 Missile Launcher (26,000 Cr).
        assertApplied(rig, new GameCommand.OpenManufacturingEditor("plasma-gun"));
        assertApplied(rig, new GameCommand.AdjustManufacturingQuantity(2));
        assertApplied(rig, new GameCommand.ConfirmManufacturingOrder());
        assertApplied(rig, new GameCommand.OpenManufacturingEditor("missile-launcher"));
        assertApplied(rig, new GameCommand.AdjustManufacturingQuantity(1));
        assertApplied(rig, new GameCommand.ConfirmManufacturingOrder());

        // Production rate 100 -> 20 hours builds 1 Cruiser, 2 Plasma Guns (3+3=5h), 1 Missile Launcher (5h).
        advanceHoursUntil(
                rig,
                25,
                () -> manufacturingStock(active(rig), "cruiser") == 1
                        && manufacturingStock(active(rig), "plasma-gun") == 2
                        && manufacturingStock(active(rig), "missile-launcher") == 1);

        // Fit Cruiser, Plasma Guns (category 1, shipSlot 3, weaponSlot 3), Missiles, and Missile Launcher into mixed
        // Army fleet.
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.SPACE_SHIPS, 3, 1));
        assertThat(manufacturingStock(active(rig), "cruiser")).isZero();
        // Second Cruiser short-stock fit refuses cleanly when stock is now 0.
        assertRejected(
                rig,
                new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.SPACE_SHIPS, 3, 1),
                RejectionReason.WRONG_PHASE);
        assertApplied(rig, new GameCommand.AdjustGroupAttachment("1", FleetEquipmentCategory.SPACE_SHIPS, 3, 3, 2));
        assertApplied(rig, new GameCommand.AdjustGroupAttachment("1", FleetEquipmentCategory.SPACE_SHIPS, 3, 2, 2));
        // Short-stock Plasma Gun fit refuses cleanly (stock now 0).
        assertRejected(
                rig,
                new GameCommand.AdjustGroupAttachment("1", FleetEquipmentCategory.SPACE_SHIPS, 3, 3, 1),
                RejectionReason.WRONG_PHASE);

        assertApplied(rig, new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.GROUND_UNITS, 3, 1));
        assertApplied(rig, new GameCommand.AdjustGroupAttachment("1", FleetEquipmentCategory.GROUND_UNITS, 3, 2, 3));
        assertThat(manufacturingStock(active(rig), "cruiser")).isZero();
        assertThat(manufacturingStock(active(rig), "plasma-gun")).isZero();
        assertThat(manufacturingStock(active(rig), "missile-launcher")).isZero();

        // Losing the fitted Cruiser leaves 0 in fleet and 0 in stock; knowledge grants and new fleet orders never
        // regenerate it.
        stripCruiserFromFleet(rig, 1L);
        assertThat(cruiserCountInFleet(rig, 1L)).isZero();
        grantInventions(rig, new InventionId("pirate-ship"), new InventionId("hyperspace-drive"));
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock("1"));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetMove("1", HOME.taggedKey()));
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        assertThat(cruiserCountInFleet(rig, 1L)).isZero();
        assertThat(manufacturingStock(active(rig), "cruiser")).isZero();
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock("1"));
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertRejected(
                rig,
                new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.SPACE_SHIPS, 3, 1),
                RejectionReason.WRONG_PHASE);
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());

        // Energy Shield facility placement: rank-2 builder refuses, rank-3 builder succeeds for 170,000 Cr.
        assertApplied(rig, new GameCommand.OpenColonySurface());
        assertRejected(
                rig,
                new GameCommand.PlaceFacility("energy-shield", HOME.taggedKey(), 10, 1, false),
                RejectionReason.WRONG_PHASE);

        var rank3Rig = buildRig(
                catalogue,
                new ScriptedRandom(),
                500_000L,
                richOres,
                List.of(),
                Map.of(),
                3,
                3,
                0,
                defaultEarthGarrison(),
                SpaceLocalState.initial());
        grantInventions(rank3Rig, ENERGY_SHIELD);
        assertApplied(rank3Rig, new GameCommand.OpenColonySurface());
        assertApplied(rank3Rig, new GameCommand.PlaceFacility("energy-shield", HOME.taggedKey(), 10, 1, false));
        assertThat(active(rank3Rig).resources().credits()).isEqualTo(330_000L);
        assertThat(facilitiesCount(rank3Rig, HOME, ENERGY_SHIELD_FACILITY)).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "Sol travel names 8 planets without Earthling contact, Spy Satellite caps recon at 31 while uncontacted, Army arrival exposes MKA & triggers hostile line 38 + Earth force 3->4->5 wave, recon crosses 40, and Ground Assault enforces full admission matrix")
    void solExplorationSeparateEarthContactReconWaveAndAssaultGating() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        PlayerFleet carrier = carrierFleet("Carrier", RIGEL_2, 0, 1, 0);
        PlayerFleet army = armyFleet("Strike", HOME, FleetStatus.ORBITING, 0, 4, 20, 0);
        PlayerFleet trade = tradeFleet("Merchant", EARTH);
        var random = new ScriptedRandom();
        random.queueWord(200, 15); // Earth force 3 delay = 1000 + 15 = 1015
        random.queueWord(500, 7); // Earth force 4 delay = 2000 + 7 = 2007
        random.queueWord(500, 9); // Earth force 5 delay = 2000 + 9 = 2009
        var rig = buildRig(
                catalogue,
                random,
                1_000_000L,
                OreAmounts.ZERO,
                List.of(carrier, army, trade),
                Map.of(),
                2,
                3,
                0,
                defaultEarthGarrison(),
                SpaceLocalState.initial());
        revealSystemForTest(rig, SUN);
        grantInventions(rig, MENTAL_RADAR, ENERGY_SHIELD);

        // 1) Carrier travels to known-not-open Sol (0 -> 1): explores 8 planets, zero Earthling contact.
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetInterstellarMove("1", SUN.value()));

        var solNotices = new ArrayList<PendingNoticeView>();
        advanceHoursCollecting(
                rig,
                300,
                () -> {
                    PlayerFleetView view = findFleet(active(rig), "1");
                    return view.status() == FleetStatus.ORBITING
                            && SUN_8.taggedKey().equals(view.targetBodyId());
                },
                solNotices,
                true,
                false);
        for (BodyRef.Planet p : List.of(SUN_1, SUN_2, EARTH, SUN_4, SUN_5, SUN_6, SUN_7, SUN_8)) {
            assertThat(solNotices)
                    .anySatisfy(n -> assertThat(n)
                            .isInstanceOfSatisfying(
                                    PendingNoticeView.DiscoveryPrompt.class,
                                    d -> assertThat(d.bodyId()).isEqualTo(p.taggedKey())));
        }
        assertThat(solNotices).noneSatisfy(n -> assertThat(n).isInstanceOf(PendingNoticeView.FirstContact.class));
        assertThat(diagnostics(rig).universe().systems()).containsEntry(SUN, SystemKnowledge.EXPLORED);
        assertThat(diagnostics(rig).strategic().politics().relationOf(EARTHLING))
                .isEqualTo(FactionRelation.UNCONTACTED);

        // 2) Move Carrier to sun.p3 -> NO Earthling contact; deploy Spy Satellite -> marker 2, info 0, relation 0.
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetMove("1", EARTH.taggedKey()));
        advanceHoursUntil(
                rig,
                150,
                () -> findFleet(active(rig), "1").status() == FleetStatus.ORBITING
                        && EARTH.taggedKey().equals(findFleet(active(rig), "1").targetBodyId()));
        assertThat(diagnostics(rig).strategic().politics().relationOf(EARTHLING))
                .isEqualTo(FactionRelation.UNCONTACTED);

        assertApplied(rig, new GameCommand.DeploySpySatellite(EARTH.taggedKey()));
        assertThat(active(rig).economy().recon().bodySatellites()).containsEntry(EARTH.taggedKey(), SatelliteState.SPY);
        assertThat(bodyInfo(active(rig), EARTH.taggedKey())).isZero();
        assertThat(diagnostics(rig).strategic().politics().relationOf(EARTHLING))
                .isEqualTo(FactionRelation.UNCONTACTED);

        // D6 recon progresses up to exact cap 31 and halts while Earthlings are uncontacted.
        advanceHours(rig, 480);
        int cappedInfo = bodyInfo(active(rig), EARTH.taggedKey());
        assertThat(cappedInfo).isEqualTo(31);
        advanceHours(rig, 48);
        assertThat(bodyInfo(active(rig), EARTH.taggedKey())).isEqualTo(cappedInfo);

        // 3) Move Army fleet (2) to sun.p3 -> exposes MKA_CONTACT, emits FirstContact("earthling").
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.SelectFleetGroup("2"));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetMove("2", EARTH.taggedKey()));
        advanceHoursUntilNotice(rig, 300, () -> active(rig).pendingNotice() instanceof PendingNoticeView.FirstContact);
        assertThat(active(rig).pendingNotice()).isInstanceOfSatisfying(PendingNoticeView.FirstContact.class, fc -> {
            assertThat(fc.factionId()).isEqualTo("earthling");
            assertThat(fc.bodyId()).isEqualTo(EARTH.taggedKey());
        });
        assertThat(active(rig).economy().spaceLocal().availability().get(LocalActor.MKA_CONTACT))
                .isEqualTo(2);
        assertThat(diagnostics(rig).strategic().politics().relationOf(EARTHLING))
                .isEqualTo(FactionRelation.UNCONTACTED);

        // ACK FirstContact -> relation 2, line 38 pending, pendingLaunch still None.
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(diagnostics(rig).strategic().politics().relationOf(EARTHLING))
                .isEqualTo(FactionRelation.HOSTILE);
        assertThat(diagnostics(rig).strategic().forces().pendingLaunch()).isEqualTo(new PendingForeignLaunch.None());
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                    assertThat(line.lineNumber()).isEqualTo(38);
                    assertThat(line.subjectId()).isEqualTo("earthling");
                });

        // RequestSave defers across blocking StoryMessageLine(38) until ACK arms Earth force 3 launch.
        assertApplied(rig, new GameCommand.RequestSave(10, "defer-38"));
        assertThat(saveStatusOf(rig)).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(rig.saves.read(new SaveSlot.ManualSlot(10), catalogue))
                .isNotInstanceOf(SaveStorage.LoadResult.Loaded.class);
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(saveStatusOf(rig)).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(rig.saves.read(new SaveSlot.ManualSlot(10), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        assertThat(diagnostics(rig).strategic().forces().pendingLaunch())
                .isEqualTo(new PendingForeignLaunch.Scheduled(EARTHLING, 3, 1015, ForeignForceMission.ASSAULT));

        // Recon resumes past 31 towards 40+ now that relation == 2!
        advanceHoursUntil(rig, 300, () -> bodyInfo(active(rig), EARTH.taggedKey()) >= 40);
        assertThat(bodyInfo(active(rig), EARTH.taggedKey())).isGreaterThanOrEqualTo(40);

        // Premature Info 39 & invalid group/location/fighter/allied refusals never change Earth ownership or dispatch
        // combat.
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertRejected(
                rig,
                new GameCommand.InitiateGroundAssault("1", EARTH.taggedKey()),
                RejectionReason.ASSAULT_NOT_AUTHORISED);
        assertRejected(
                rig,
                new GameCommand.InitiateGroundAssault("3", EARTH.taggedKey()),
                RejectionReason.ASSAULT_NOT_AUTHORISED);
        assertRejected(
                rig,
                new GameCommand.InitiateGroundAssault("2", SUN_4.taggedKey()),
                RejectionReason.ASSAULT_NOT_AUTHORISED);

        // Check delayed Earth wave: force 3 still dormant at timer 1 -> dispatches at 0 -> rearms force 4 -> rearms
        // force 5.
        int remainingTo1 = ((PendingForeignLaunch.Scheduled)
                                diagnostics(rig).strategic().forces().pendingLaunch())
                        .timer()
                - 1;
        advanceHours(rig, remainingTo1);
        assertThat(diagnostics(rig).strategic().forces().pendingLaunch())
                .isEqualTo(new PendingForeignLaunch.Scheduled(EARTHLING, 3, 1, ForeignForceMission.ASSAULT));
        assertThat(diagnostics(rig)
                        .strategic()
                        .forces()
                        .foreignForce(EARTHLING, 3)
                        .orElseThrow()
                        .activity())
                .isEqualTo(ForeignForceActivity.DORMANT);

        advanceHours(rig, 1);
        assertThat(diagnostics(rig)
                        .strategic()
                        .forces()
                        .foreignForce(EARTHLING, 3)
                        .orElseThrow()
                        .activity())
                .isEqualTo(ForeignForceActivity.IN_TRANSIT);
        assertThat(diagnostics(rig)
                        .strategic()
                        .forces()
                        .foreignForce(EARTHLING, 3)
                        .orElseThrow()
                        .location())
                .contains(HOME);
        assertThat(diagnostics(rig).strategic().forces().pendingLaunch())
                .isEqualTo(new PendingForeignLaunch.Scheduled(EARTHLING, 4, 2007, ForeignForceMission.ASSAULT));

        // Force 4 tick (on isolated timer-1 wave snapshot so Force 3 transit doesn't engage undefended Home) -> rearms
        // force 5 (2009).
        var waveForces = diagnostics(rig)
                .strategic()
                .forces()
                .scheduleForeignLaunch(EARTHLING, 4, 1, ForeignForceMission.ASSAULT);
        mutateSnapshot(
                rig,
                snap -> new CampaignSnapshot(
                        snap.campaignId(),
                        snap.capturedRevision(),
                        snap.heroId(),
                        snap.improvements(),
                        snap.ruleSetId(),
                        snap.ruleSetRevision(),
                        snap.catalogueSetId(),
                        snap.catalogueFingerprint(),
                        snap.date(),
                        snap.opportunityCounter(),
                        snap.continuation(),
                        snap.admittedPhase(),
                        snap.admittedContext(),
                        snap.activeScreen(),
                        snap.credits(),
                        snap.homeOres(),
                        snap.productionRate(),
                        snap.storyGrade(),
                        snap.sampledDeadline(),
                        snap.elapsedHours(),
                        snap.universe(),
                        snap.facilities(),
                        snap.facilityAllocatorLastSequence(),
                        snap.inventions(),
                        snap.noticeAllocatorLastSequence(),
                        new StrategicState(
                                snap.strategic().politics(),
                                waveForces,
                                snap.strategic().records(),
                                snap.strategic().economy())));
        advanceHours(rig, 1);
        assertThat(diagnostics(rig).strategic().forces().pendingLaunch())
                .isEqualTo(new PendingForeignLaunch.Scheduled(EARTHLING, 5, 2009, ForeignForceMission.ASSAULT));

        // Lawful Ground Assault gating tests on separate isolated assault rigs:
        // Info 39 refuses; Info 40 with unskilled/no fighter refuses; Info 40 with rank-2 Fighter enters SPACE_COMBAT
        // cleanly.
        PlayerFleet armyAtEarth = armyFleet("Strike", EARTH, FleetStatus.ORBITING, 4, 0, 10, 0);
        var info39Rig = buildOpenSolRig(catalogue, List.of(armyAtEarth), 2, 39, 2);
        assertApplied(info39Rig, new GameCommand.OpenStarMap());
        assertRejected(
                info39Rig,
                new GameCommand.InitiateGroundAssault("1", EARTH.taggedKey()),
                RejectionReason.ASSAULT_NOT_AUTHORISED);
        assertThat(screenOf(info39Rig)).isEqualTo(NavigationScreen.STAR_MAP);

        var noFighterRig = buildOpenSolRig(catalogue, List.of(armyAtEarth), 0, 40, 2);
        assertApplied(noFighterRig, new GameCommand.OpenStarMap());
        assertRejected(
                noFighterRig,
                new GameCommand.InitiateGroundAssault("1", EARTH.taggedKey()),
                RejectionReason.NO_FIGHTER);

        var rank1Rig = buildOpenSolRig(catalogue, List.of(armyAtEarth), 1, 40, 2);
        assertApplied(rank1Rig, new GameCommand.OpenStarMap());
        assertRejected(
                rank1Rig,
                new GameCommand.InitiateGroundAssault("1", EARTH.taggedKey()),
                RejectionReason.FIGHTER_UNSKILLED_FOR_GROUND);

        var alliedRig = buildOpenSolRig(catalogue, List.of(armyAtEarth), 2, 40, 6);
        assertApplied(alliedRig, new GameCommand.OpenStarMap());
        assertRejected(
                alliedRig,
                new GameCommand.InitiateGroundAssault("1", EARTH.taggedKey()),
                RejectionReason.ASSAULT_NOT_AUTHORISED);

        var lawfulRig = buildOpenSolRig(catalogue, List.of(armyAtEarth), 2, 40, 2);
        assertApplied(lawfulRig, new GameCommand.OpenStarMap());
        assertApplied(lawfulRig, new GameCommand.InitiateGroundAssault("1", EARTH.taggedKey()));
        assertThat(screenOf(lawfulRig)).isEqualTo(NavigationScreen.SPACE_COMBAT);
        assertThat(diagnostics(lawfulRig)
                        .strategic()
                        .politics()
                        .faction(EARTHLING)
                        .orElseThrow()
                        .alive())
                .isTrue();
        assertThat(diagnostics(lawfulRig).strategic().politics().ownerOf(EARTH))
                .contains(new Politics.Foreign(EARTHLING));
    }

    @Test
    @DisplayName(
            "Restoring native saves at locked Talk 10 q6, Bounty Hunter choice/locked/busy states, and MKA locked q9 avoids duplicate debits, grants, draws, or clamps and rejects stale ACKs")
    void restoresSettledInteractionsWithoutDuplicatingConsequences() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();

        // 1) Locked Talk 10 q6 save -> load into fresh session -> zero duplicate effects, ACK returns to Command Room
        // once.
        PlayerFleet scout = armyFleet("Scout", RIGEL_1, FleetStatus.ORBITING, 2, 0, 0, 0);
        var rig = buildOpenRigelRig(catalogue, new ScriptedRandom(), List.of(scout), SpaceLocalState.initial());
        grantInventions(rig, MENTAL_RADAR);
        mutateSnapshot(rig, snap -> {
            var planets = new LinkedHashMap<>(snap.universe().planets());
            planets.put(RIGEL_2, PlanetKnowledge.DISCOVERED);
            var uk = new UniverseKnowledge(
                    snap.universe().names(),
                    snap.universe().systems(),
                    planets,
                    snap.universe().bodies());
            return new CampaignSnapshot(
                    snap.campaignId(),
                    snap.capturedRevision(),
                    snap.heroId(),
                    snap.improvements(),
                    snap.ruleSetId(),
                    snap.ruleSetRevision(),
                    snap.catalogueSetId(),
                    snap.catalogueFingerprint(),
                    snap.date(),
                    snap.opportunityCounter(),
                    snap.continuation(),
                    snap.admittedPhase(),
                    snap.admittedContext(),
                    snap.activeScreen(),
                    snap.credits(),
                    snap.homeOres(),
                    snap.productionRate(),
                    snap.storyGrade(),
                    snap.sampledDeadline(),
                    snap.elapsedHours(),
                    uk,
                    snap.facilities(),
                    snap.facilityAllocatorLastSequence(),
                    snap.inventions(),
                    snap.noticeAllocatorLastSequence(),
                    snap.strategic());
        });
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetMove("1", RIGEL_2.taggedKey()));
        advanceHoursUntilNotice(rig, 120, () -> active(rig).pendingNotice() instanceof PendingNoticeView.FirstContact);
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        for (int q = 1; q <= 5; q++) {
            assertApplied(rig, new GameCommand.AnswerAlienTalk(q));
            assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
        }
        assertApplied(rig, new GameCommand.AnswerAlienTalk(6));
        assertApplied(rig, new GameCommand.OpenCampaignDisk());
        assertApplied(rig, new GameCommand.RequestSave(1, "talk10-q6-locked"));
        CampaignSnapshot talk10Snap =
                rig.saves.read(new SaveSlot.ManualSlot(1), catalogue) instanceof SaveStorage.LoadResult.Loaded loaded
                        ? loaded.snapshot()
                        : null;
        assertThat(talk10Snap).isNotNull();

        var freshRig = buildOpenRigelRig(catalogue, new ScriptedRandom(), List.of(scout), SpaceLocalState.initial());
        freshRig.saves.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, talk10Snap);
        assertApplied(freshRig, new GameCommand.OpenCampaignDisk());
        assertApplied(freshRig, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(freshRig.random.drawCount()).isZero();
        assertThat(active(freshRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(screenOf(freshRig)).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(active(freshRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.AlienTalk(10, 6, List.of(6), true, 7, 0));
        assertThat(diagnostics(freshRig).universe().systems()).containsEntry(SUN, SystemKnowledge.DISCOVERED);
        assertThat(researchProject(active(freshRig), "energy-shield").knowledge())
                .isEqualTo(ResearchKnowledge.DONE);
        assertApplied(freshRig, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(screenOf(freshRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertRejected(freshRig, new GameCommand.AcknowledgeAlienTalkReply(), RejectionReason.WRONG_PHASE);

        // 2) Locked Bounty Hunter q6 save -> load into fresh session -> no second 100k debit or second RNG draw.
        var sl = SpaceLocalState.initial();
        sl.setAvailability(LocalActor.BOUNTY_HUNTER, 2);
        sl.setFlag(SpaceLocalFlag.BOUNTY_HUNTER_MET, true);
        sl.setFlag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED, true);
        sl.setFlag(SpaceLocalFlag.BOUNTY_HUNTER_REFUSED, true);
        var bountyRig = buildRig(
                catalogue,
                new ScriptedRandom(),
                250_000L,
                OreAmounts.ZERO,
                List.of(),
                Map.of(),
                3,
                3,
                40,
                defaultEarthGarrison(),
                sl);
        assertApplied(bountyRig, new GameCommand.OpenSpaceLocal());
        assertApplied(bountyRig, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertApplied(bountyRig, new GameCommand.ChooseLocalQuestion(6));
        assertApplied(bountyRig, new GameCommand.OpenCampaignDisk());
        assertApplied(bountyRig, new GameCommand.RequestSave(2, "bounty-q6-locked"));
        CampaignSnapshot bountySnap = ((SaveStorage.LoadResult.Loaded)
                        bountyRig.saves.read(new SaveSlot.ManualSlot(2), catalogue))
                .snapshot();

        var freshBountyRig = buildOpenRigelRig(catalogue, new ScriptedRandom(), List.of(), SpaceLocalState.initial());
        freshBountyRig.saves.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, bountySnap);
        assertApplied(freshBountyRig, new GameCommand.OpenCampaignDisk());
        assertApplied(freshBountyRig, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        assertThat(freshBountyRig.random.drawCount()).isZero();
        assertThat(active(freshBountyRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(screenOf(freshBountyRig)).isEqualTo(NavigationScreen.SPACE_LOCAL);
        assertThat(active(freshBountyRig).resources().credits()).isEqualTo(150_000L);
        assertThat(active(freshBountyRig).economy().spaceLocal().activeJobs())
                .anySatisfy(j -> assertThat(j.actor()).isEqualTo(LocalActor.BOUNTY_HUNTER));
        assertApplied(freshBountyRig, new GameCommand.AcknowledgeLocalReply());
        assertRejected(freshBountyRig, new GameCommand.AcknowledgeLocalReply(), RejectionReason.WRONG_PHASE);
        assertThat(active(freshBountyRig).resources().credits()).isEqualTo(150_000L);

        // 3) MKA_CONTACT locked q9 save -> load into fresh session -> availability already 1, flag[6]=true, no extra
        // debit on ACK.
        var mkaRig = buildOpenSolRig(catalogue, List.of(), 2, 40, 2);
        configureSpaceLocal(mkaRig, Map.of(LocalActor.MKA_CONTACT, 2), Map.of());
        assertApplied(mkaRig, new GameCommand.OpenSpaceLocal());
        assertApplied(mkaRig, new GameCommand.OpenLocalActor(LocalActor.MKA_CONTACT));
        assertApplied(mkaRig, new GameCommand.ChooseLocalQuestion(1));
        assertApplied(mkaRig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(mkaRig, new GameCommand.ChooseLocalQuestion(2));
        assertApplied(mkaRig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(mkaRig, new GameCommand.ChooseLocalQuestion(3));
        assertApplied(mkaRig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(mkaRig, new GameCommand.ChooseLocalQuestion(7));
        assertApplied(mkaRig, new GameCommand.AcknowledgeLocalReply());
        assertApplied(mkaRig, new GameCommand.ChooseLocalQuestion(9));
        assertThat(active(mkaRig).resources().credits()).isEqualTo(400_000L);
        assertThat(active(mkaRig).economy().spaceLocal().availability().get(LocalActor.MKA_CONTACT))
                .isEqualTo(1);
        assertThat(active(mkaRig).economy().spaceLocal().hasFlag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED))
                .isTrue();
        assertApplied(mkaRig, new GameCommand.OpenCampaignDisk());
        assertApplied(mkaRig, new GameCommand.RequestSave(3, "mka-q9-locked"));
        CampaignSnapshot mkaSnap =
                ((SaveStorage.LoadResult.Loaded) mkaRig.saves.read(new SaveSlot.ManualSlot(3), catalogue)).snapshot();

        var freshMkaRig = buildOpenSolRig(catalogue, List.of(), 2, 40, 2);
        freshMkaRig.saves.write(new SaveSlot.ManualSlot(3), SaveKind.MANUAL, mkaSnap);
        assertApplied(freshMkaRig, new GameCommand.OpenCampaignDisk());
        assertApplied(freshMkaRig, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)));
        assertThat(freshMkaRig.random.drawCount()).isZero();
        assertThat(active(freshMkaRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(screenOf(freshMkaRig)).isEqualTo(NavigationScreen.SPACE_LOCAL);
        assertThat(active(freshMkaRig).resources().credits()).isEqualTo(400_000L);
        assertThat(active(freshMkaRig).economy().spaceLocal().availability().get(LocalActor.MKA_CONTACT))
                .isEqualTo(1);
        assertThat(active(freshMkaRig).economy().spaceLocal().hasFlag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED))
                .isTrue();
        assertThat(active(freshMkaRig).economy().diplomacy().interaction())
                .isEqualTo(new ActiveInteractionView.SpaceLocal(true));
        assertThat(active(freshMkaRig).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(PendingOfferView.Active.class, offer -> {
                    assertThat(offer.actor()).isEqualTo(LocalActor.MKA_CONTACT);
                    assertThat(offer.replied()).isTrue();
                    assertThat(offer.replyLine()).isEqualTo(7);
                });
        assertApplied(freshMkaRig, new GameCommand.AcknowledgeLocalReply());
        assertThat(screenOf(freshMkaRig)).isEqualTo(NavigationScreen.SPACE_LOCAL);
        assertThat(active(freshMkaRig).economy().spaceLocal().pendingOffer()).isInstanceOf(PendingOfferView.None.class);
        assertRejected(freshMkaRig, new GameCommand.AcknowledgeLocalReply(), RejectionReason.WRONG_PHASE);
        assertApplied(freshMkaRig, new GameCommand.ReturnToCommandRoom());
        assertThat(screenOf(freshMkaRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(active(freshMkaRig).resources().credits()).isEqualTo(400_000L);
    }

    @Test
    @DisplayName(
            "Hidden or unrevealed destination move orders refuse cleanly for sun == -1, rigel.p2 == -4 (before and after Mental Radar DONE), and sun.p3 when sun == 0")
    void hiddenOrUnrevealedDestinationMoveOrdersAreRejected() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        PlayerFleet hyperScout = armyFleet("HyperScout", HOME, FleetStatus.ORBITING, 0, 1, 0, 0);
        var rig = buildOpenRigelRig(catalogue, new ScriptedRandom(), List.of(hyperScout), SpaceLocalState.initial());
        assertThat(diagnostics(rig).universe().systems()).containsEntry(SUN, SystemKnowledge.HIDDEN);
        assertThat(diagnostics(rig).universe().planets())
                .containsEntry(RIGEL_2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR);

        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertRejected(
                rig, new GameCommand.OrderFleetInterstellarMove("1", SUN.value()), RejectionReason.INVALID_TARGET);
        assertRejected(rig, new GameCommand.OrderFleetMove("1", RIGEL_2.taggedKey()), RejectionReason.INVALID_TARGET);

        // Completing Mental Radar to DONE alone must NOT make still-undiscovered Rigel 2 (-4) targetable.
        assertApplied(rig, new GameCommand.CancelDestinationPicker());
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        grantInventions(rig, MENTAL_RADAR);
        assertThat(researchProject(active(rig), "mental-radar").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(diagnostics(rig).universe().planets())
                .containsEntry(RIGEL_2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR);
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertRejected(rig, new GameCommand.OrderFleetMove("1", RIGEL_2.taggedKey()), RejectionReason.INVALID_TARGET);

        // Revealing Sol (0) without visiting leaves Earth (-1) unrevealed and refuses local OrderFleetMove.
        assertApplied(rig, new GameCommand.CancelDestinationPicker());
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        mutateSnapshot(rig, snap -> {
            var sys = new LinkedHashMap<>(snap.universe().systems());
            sys.put(SUN, SystemKnowledge.DISCOVERED);
            var updatedUniverse = new UniverseKnowledge(
                    snap.universe().names(),
                    sys,
                    snap.universe().planets(),
                    snap.universe().bodies());
            return new CampaignSnapshot(
                    snap.campaignId(),
                    snap.capturedRevision(),
                    snap.heroId(),
                    snap.improvements(),
                    snap.ruleSetId(),
                    snap.ruleSetRevision(),
                    snap.catalogueSetId(),
                    snap.catalogueFingerprint(),
                    snap.date(),
                    snap.opportunityCounter(),
                    snap.continuation(),
                    snap.admittedPhase(),
                    snap.admittedContext(),
                    snap.activeScreen(),
                    snap.credits(),
                    snap.homeOres(),
                    snap.productionRate(),
                    snap.storyGrade(),
                    snap.sampledDeadline(),
                    snap.elapsedHours(),
                    updatedUniverse,
                    snap.facilities(),
                    snap.facilityAllocatorLastSequence(),
                    snap.inventions(),
                    snap.noticeAllocatorLastSequence(),
                    snap.strategic());
        });
        assertThat(diagnostics(rig).universe().systems()).containsEntry(SUN, SystemKnowledge.DISCOVERED);
        assertThat(diagnostics(rig).universe().planets()).containsEntry(EARTH, PlanetKnowledge.HIDDEN);
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertRejected(rig, new GameCommand.OrderFleetMove("1", EARTH.taggedKey()), RejectionReason.INVALID_TARGET);
    }

    private static TestRig buildOpenRigelRig(
            DefinitionCatalogue catalogue, List<PlayerFleet> fleets, SpaceLocalState sl) {
        return buildOpenRigelRig(catalogue, new ScriptedRandom(), fleets, sl, false);
    }

    private static TestRig buildOpenRigelRig(
            DefinitionCatalogue catalogue, ScriptedRandom random, List<PlayerFleet> fleets, SpaceLocalState sl) {
        return buildOpenRigelRig(catalogue, random, fleets, sl, false);
    }

    private static TestRig buildOpenRigelRig(
            DefinitionCatalogue catalogue,
            ScriptedRandom random,
            List<PlayerFleet> fleets,
            SpaceLocalState sl,
            boolean foreignRigel1ForSpyShip) {
        var rig = buildRig(
                catalogue, random, 500_000L, OreAmounts.ZERO, fleets, Map.of(), 3, 3, 0, defaultEarthGarrison(), sl);
        rig.lock.runLocked(() -> {
            rig.campaign.hourSequenceForTesting().revealSystemIfUnknown(RIGEL);
            CampaignDiagnostics diag = rig.campaign.diagnostics();
            // Open Rigel (0 -> 1) and Rigel 1 (-1 -> 1) cleanly via snapshot restore.
            var sys = new LinkedHashMap<>(diag.universe().systems());
            sys.put(RIGEL, SystemKnowledge.EXPLORED);
            var planets = new LinkedHashMap<>(diag.universe().planets());
            planets.put(RIGEL_1, PlanetKnowledge.EXPLORED);
            var bodies = new ArrayList<>(diag.universe().bodies());
            if (foreignRigel1ForSpyShip) {
                bodies.replaceAll(b ->
                        b.body().equals(RIGEL_1) ? new CampaignSnapshot.BodyKnowledge(RIGEL_1, true, 30, false) : b);
            }
            var uk = new CampaignSnapshot.UniverseKnowledge(diag.universe().names(), sys, planets, bodies);
            Politics pol = diag.strategic().politics();
            if (foreignRigel1ForSpyShip) {
                pol = pol.claimBodyForFaction(RIGEL_1, EARTHLING, false);
            }
            var snap = rig.campaign.toSnapshot(
                    1L,
                    catalogue,
                    NavigationScreen.COMMAND_ROOM,
                    ContinuationKind.AWAITING_INPUT,
                    Phase.WAITING,
                    Context.RUNNING);
            var adjusted = new CampaignSnapshot(
                    snap.campaignId(),
                    snap.capturedRevision(),
                    snap.heroId(),
                    snap.improvements(),
                    snap.ruleSetId(),
                    snap.ruleSetRevision(),
                    snap.catalogueSetId(),
                    snap.catalogueFingerprint(),
                    snap.date(),
                    snap.opportunityCounter(),
                    snap.continuation(),
                    snap.admittedPhase(),
                    snap.admittedContext(),
                    snap.activeScreen(),
                    snap.credits(),
                    snap.homeOres(),
                    snap.productionRate(),
                    snap.storyGrade(),
                    snap.sampledDeadline(),
                    snap.elapsedHours(),
                    uk,
                    snap.facilities(),
                    snap.facilityAllocatorLastSequence(),
                    snap.inventions(),
                    snap.noticeAllocatorLastSequence(),
                    new StrategicState(
                            pol,
                            snap.strategic().forces(),
                            snap.strategic().records(),
                            snap.strategic().economy()));
            CampaignState restored = CampaignState.restore(rig.lock, adjusted, catalogue, random);
            rig.preState.replaceCampaign(restored, NavigationScreen.COMMAND_ROOM);
            rig.campaign = restored;
        });
        return rig;
    }

    private static TestRig buildOpenSolRig(
            DefinitionCatalogue catalogue,
            List<PlayerFleet> fleets,
            int fighterGrade,
            int earthInfoLevel,
            int earthlingRelation) {
        var random = new ScriptedRandom();
        var rig = buildRig(
                catalogue,
                random,
                500_000L,
                OreAmounts.ZERO,
                fleets,
                Map.of(),
                fighterGrade,
                3,
                earthInfoLevel,
                defaultEarthGarrison(),
                SpaceLocalState.initial());
        rig.lock.runLocked(() -> {
            CampaignDiagnostics diag = rig.campaign.diagnostics();
            var sys = new LinkedHashMap<>(diag.universe().systems());
            sys.put(RIGEL, SystemKnowledge.EXPLORED);
            sys.put(SUN, SystemKnowledge.EXPLORED);
            var planets = new LinkedHashMap<>(diag.universe().planets());
            planets.put(RIGEL_1, PlanetKnowledge.EXPLORED);
            planets.put(RIGEL_2, PlanetKnowledge.EXPLORED);
            for (int p = 1; p <= 8; p++) {
                planets.put(BodyRef.planet(SUN, p), PlanetKnowledge.EXPLORED);
            }
            var uk = new CampaignSnapshot.UniverseKnowledge(
                    diag.universe().names(), sys, planets, diag.universe().bodies());
            Politics pol = diag.strategic()
                    .politics()
                    .withRelation(SYONIAN, FactionRelation.ALLIED)
                    .withRelation(EARTHLING, toRelation(earthlingRelation));
            var snap = rig.campaign.toSnapshot(
                    1L,
                    catalogue,
                    NavigationScreen.COMMAND_ROOM,
                    ContinuationKind.AWAITING_INPUT,
                    Phase.WAITING,
                    Context.RUNNING);
            var adjusted = new CampaignSnapshot(
                    snap.campaignId(),
                    snap.capturedRevision(),
                    snap.heroId(),
                    snap.improvements(),
                    snap.ruleSetId(),
                    snap.ruleSetRevision(),
                    snap.catalogueSetId(),
                    snap.catalogueFingerprint(),
                    snap.date(),
                    snap.opportunityCounter(),
                    snap.continuation(),
                    snap.admittedPhase(),
                    snap.admittedContext(),
                    snap.activeScreen(),
                    snap.credits(),
                    snap.homeOres(),
                    snap.productionRate(),
                    snap.storyGrade(),
                    snap.sampledDeadline(),
                    snap.elapsedHours(),
                    uk,
                    snap.facilities(),
                    snap.facilityAllocatorLastSequence(),
                    snap.inventions(),
                    snap.noticeAllocatorLastSequence(),
                    new StrategicState(
                            pol,
                            snap.strategic().forces(),
                            snap.strategic().records(),
                            snap.strategic().economy()));
            CampaignState restored = CampaignState.restore(rig.lock, adjusted, catalogue, random);
            rig.preState.replaceCampaign(restored, NavigationScreen.COMMAND_ROOM);
            rig.campaign = restored;
        });
        return rig;
    }

    private static TestRig buildRig(
            DefinitionCatalogue catalogue,
            ScriptedRandom random,
            long credits,
            OreAmounts homeOres,
            List<PlayerFleet> playerFleets,
            Map<String, Integer> itemStockOverrides,
            int fighterGrade,
            int builderGrade,
            int earthInfoLevel,
            Garrison earthGarrison,
            SpaceLocalState spaceLocal) {
        InitialisedCampaign init = CoreLateCampaignFixtures.createStage6RigelCampaign(
                catalogue,
                random,
                credits,
                homeOres,
                playerFleets,
                itemStockOverrides,
                fighterGrade,
                builderGrade,
                earthInfoLevel,
                earthGarrison,
                spaceLocal);
        var lock = new SessionLock();
        var preState = SessionWorkflowState.initialise(
                lock,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults()
                        .withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true)),
                true,
                CoreTestCatalogues.standardSeed(catalogue));
        var campaign = new CampaignState(lock, init, catalogue);
        var saves = new SnapshotSaveStorage();
        lock.runLocked(() -> {
            preState.installCampaign(campaign);
            preState.activeScreen(NavigationScreen.COMMAND_ROOM);
        });
        return new TestRig(lock, catalogue, preState, campaign, saves, random);
    }

    private static Garrison defaultEarthGarrison() {
        return new Garrison(
                EARTH,
                CoreForceBuilders.unitCounts(Map.of(
                        UnitClass.HUNTER,
                        20,
                        UnitClass.STARFIGHTER,
                        20,
                        UnitClass.TROOPER,
                        30,
                        UnitClass.BATTLE_TANK,
                        10)));
    }

    private static PlayerFleet armyFleet(
            String name, BodyRef body, FleetStatus status, int hunters, int destroyers, int troopers, int tanks) {
        FleetComposition comp = FleetComposition.empty();
        if (hunters > 0) {
            comp = comp.withSlot(0, 0, new FleetUnitSlot(hunters, hunters * 2, 0, 0, 0));
        }
        if (destroyers > 0) {
            comp = comp.withSlot(0, 2, new FleetUnitSlot(destroyers, 0, destroyers * 2, destroyers * 4, 0));
        }
        if (troopers > 0) {
            comp = comp.withSlot(1, 0, new FleetUnitSlot(troopers, troopers, 0, 0, 0));
        }
        if (tanks > 0) {
            comp = comp.withSlot(1, 1, new FleetUnitSlot(tanks, tanks * 3, tanks, 0, 0));
        }
        return new PlayerFleet(
                name, FleetKind.ARMY, status, new FleetDestination.Body(body), 0, 0, 0, comp, FleetCargo.empty());
    }

    private static PlayerFleet carrierFleet(String name, BodyRef body, int regSats, int spySats, int spyShips) {
        FleetComposition comp =
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, regSats, spySats, spyShips, 0));
        return new PlayerFleet(
                name,
                FleetKind.CARRIER,
                FleetStatus.ORBITING,
                new FleetDestination.Body(body),
                0,
                0,
                0,
                comp,
                FleetCargo.empty());
    }

    private static PlayerFleet tradeFleet(String name, BodyRef body) {
        FleetComposition comp = FleetComposition.empty().withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0));
        return new PlayerFleet(
                name,
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                new FleetDestination.Body(body),
                0,
                0,
                0,
                comp,
                FleetCargo.empty());
    }

    private static void assertLocalMenu(TestRig rig, String actor, int menuIndex, List<Integer> questions) {
        assertThat(active(rig).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(SpaceLocalView.PendingOfferView.Active.class, offer -> {
                    assertThat(offer.actor()).isEqualTo(LocalActor.valueOf(actor));
                    assertThat(offer.menuIndex()).isEqualTo(menuIndex);
                    assertThat(offer.questions()).isEqualTo(questions);
                    assertThat(offer.replied()).isFalse();
                });
    }

    private static PlayerFleetView findFleet(CampaignView.Active active, String fleetId) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> fleetId.equals(f.id()))
                .findFirst()
                .orElseThrow();
    }

    private static ResearchProjectView researchProject(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static int manufacturingStock(CampaignView.Active active, String recipeId) {
        return active.economy().manufacturing().entries().stream()
                .filter(e -> recipeId.equals(e.recipeId()))
                .findFirst()
                .orElseThrow()
                .stock();
    }

    private static int bodyInfo(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .mapToInt(KnownBodyView::infoLevel)
                .findFirst()
                .orElseThrow();
    }

    private static OreAmounts homeOresOf(CampaignResources res) {
        return new OreAmounts(
                Math.toIntExact(res.detoxin()),
                Math.toIntExact(res.energon()),
                Math.toIntExact(res.kremir()),
                Math.toIntExact(res.lepitium()),
                Math.toIntExact(res.raenium()),
                Math.toIntExact(res.texon()));
    }

    private static void grantInventions(TestRig rig, InventionId... ids) {
        var targets = List.of(ids);
        mutateSnapshot(rig, snap -> {
            var updated = snap.inventions().stream()
                    .map(e -> targets.contains(e.id()) ? new InventionEntry(e.id(), ResearchKnowledge.DONE, 0) : e)
                    .toList();
            return new CampaignSnapshot(
                    snap.campaignId(),
                    snap.capturedRevision(),
                    snap.heroId(),
                    snap.improvements(),
                    snap.ruleSetId(),
                    snap.ruleSetRevision(),
                    snap.catalogueSetId(),
                    snap.catalogueFingerprint(),
                    snap.date(),
                    snap.opportunityCounter(),
                    snap.continuation(),
                    snap.admittedPhase(),
                    snap.admittedContext(),
                    snap.activeScreen(),
                    snap.credits(),
                    snap.homeOres(),
                    snap.productionRate(),
                    snap.storyGrade(),
                    snap.sampledDeadline(),
                    snap.elapsedHours(),
                    snap.universe(),
                    snap.facilities(),
                    snap.facilityAllocatorLastSequence(),
                    updated,
                    snap.noticeAllocatorLastSequence(),
                    snap.strategic());
        });
    }

    private static void revealSystemForTest(TestRig rig, SystemId systemId) {
        mutateSnapshot(rig, snap -> {
            var sys = new LinkedHashMap<>(snap.universe().systems());
            sys.put(systemId, SystemKnowledge.DISCOVERED);
            var uk = new UniverseKnowledge(
                    snap.universe().names(),
                    sys,
                    snap.universe().planets(),
                    snap.universe().bodies());
            return new CampaignSnapshot(
                    snap.campaignId(),
                    snap.capturedRevision(),
                    snap.heroId(),
                    snap.improvements(),
                    snap.ruleSetId(),
                    snap.ruleSetRevision(),
                    snap.catalogueSetId(),
                    snap.catalogueFingerprint(),
                    snap.date(),
                    snap.opportunityCounter(),
                    snap.continuation(),
                    snap.admittedPhase(),
                    snap.admittedContext(),
                    snap.activeScreen(),
                    snap.credits(),
                    snap.homeOres(),
                    snap.productionRate(),
                    snap.storyGrade(),
                    snap.sampledDeadline(),
                    snap.elapsedHours(),
                    uk,
                    snap.facilities(),
                    snap.facilityAllocatorLastSequence(),
                    snap.inventions(),
                    snap.noticeAllocatorLastSequence(),
                    snap.strategic());
        });
    }

    private static SaveRequestStatus saveStatusOf(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.preState.saveRequestStatus());
    }

    private static int cruiserCountInFleet(TestRig rig, long entityIdValue) {
        return diagnostics(rig).strategic().forces().playerFleets().stream()
                .filter(e -> e.id().sequence() == entityIdValue)
                .findFirst()
                .orElseThrow()
                .value()
                .composition()
                .slot(1, 3)
                .count();
    }

    private static void stripCruiserFromFleet(TestRig rig, long entityIdValue) {
        mutateSnapshot(rig, snap -> {
            Forces f = snap.strategic().forces();
            var updatedFleets = f.playerFleets().stream()
                    .map(entry -> {
                        if (entry.id().sequence() != entityIdValue) {
                            return entry;
                        }
                        PlayerFleet pf = entry.value();
                        FleetComposition comp = pf.composition().withSlot(1, 3, new FleetUnitSlot(0, 0, 0, 0, 0));
                        return new OrderedEntityRegistry.Entry<>(
                                entry.id(),
                                new PlayerFleet(
                                        pf.name(),
                                        pf.kind(),
                                        pf.status(),
                                        pf.target(),
                                        pf.leg1Work(),
                                        pf.jumpWork(),
                                        pf.leg2Work(),
                                        comp,
                                        pf.cargo()));
                    })
                    .toList();
            Forces updatedForces = f.withPlayerFleetsAndTradeRoutes(updatedFleets, f.tradeRoutes());
            return new CampaignSnapshot(
                    snap.campaignId(),
                    snap.capturedRevision(),
                    snap.heroId(),
                    snap.improvements(),
                    snap.ruleSetId(),
                    snap.ruleSetRevision(),
                    snap.catalogueSetId(),
                    snap.catalogueFingerprint(),
                    snap.date(),
                    snap.opportunityCounter(),
                    snap.continuation(),
                    snap.admittedPhase(),
                    snap.admittedContext(),
                    snap.activeScreen(),
                    snap.credits(),
                    snap.homeOres(),
                    snap.productionRate(),
                    snap.storyGrade(),
                    snap.sampledDeadline(),
                    snap.elapsedHours(),
                    snap.universe(),
                    snap.facilities(),
                    snap.facilityAllocatorLastSequence(),
                    snap.inventions(),
                    snap.noticeAllocatorLastSequence(),
                    new StrategicState(
                            snap.strategic().politics(),
                            updatedForces,
                            snap.strategic().records(),
                            snap.strategic().economy()));
        });
    }

    private static void setDeveloperHired(TestRig rig, boolean hired) {
        mutateSnapshot(rig, snap -> {
            RetainedEconomyState eco = snap.strategic().economy();
            PersonnelSnapshot p = eco.personnel();
            var updatedAppointments = new LinkedHashMap<>(p.appointments());
            if (hired) {
                updatedAppointments.put(StaffRole.DEVELOPER, "thomas-dempsey");
            } else {
                updatedAppointments.remove(StaffRole.DEVELOPER);
            }
            var updatedP = new PersonnelSnapshot(
                    updatedAppointments,
                    p.currentExperience(),
                    p.currentSkills(),
                    p.courses(),
                    p.activeQuote(),
                    p.scientistLoanTimer());
            var updatedEco = new RetainedEconomyState(
                    eco.treasuryCarry(),
                    eco.remoteOres(),
                    eco.storageAlertState(),
                    eco.colonyDetails(),
                    updatedP,
                    eco.spaceLocal(),
                    eco.lastDiscoveryDate(),
                    eco.selectedBody(),
                    eco.activeResearchId(),
                    eco.satelliteTheftDone(),
                    eco.satelliteTheftTimer(),
                    eco.reconDetails(),
                    eco.messages(),
                    eco.activeFleetListMode(),
                    eco.selectedMobileFleetId(),
                    eco.selectedPlanetForceId(),
                    eco.storyClocks(),
                    eco.interaction(),
                    eco.selectedStarMapSystemId(),
                    eco.starterTasks());
            return new CampaignSnapshot(
                    snap.campaignId(),
                    snap.capturedRevision(),
                    snap.heroId(),
                    snap.improvements(),
                    snap.ruleSetId(),
                    snap.ruleSetRevision(),
                    snap.catalogueSetId(),
                    snap.catalogueFingerprint(),
                    snap.date(),
                    snap.opportunityCounter(),
                    snap.continuation(),
                    snap.admittedPhase(),
                    snap.admittedContext(),
                    snap.activeScreen(),
                    snap.credits(),
                    snap.homeOres(),
                    snap.productionRate(),
                    snap.storyGrade(),
                    snap.sampledDeadline(),
                    snap.elapsedHours(),
                    snap.universe(),
                    snap.facilities(),
                    snap.facilityAllocatorLastSequence(),
                    snap.inventions(),
                    snap.noticeAllocatorLastSequence(),
                    new StrategicState(
                            snap.strategic().politics(),
                            snap.strategic().forces(),
                            snap.strategic().records(),
                            updatedEco));
        });
    }

    private static void setScientistLoanTimer(TestRig rig, int timerHours) {
        mutateSnapshot(rig, snap -> {
            RetainedEconomyState eco = snap.strategic().economy();
            PersonnelSnapshot p = eco.personnel();
            var updatedP = new PersonnelSnapshot(
                    p.appointments(),
                    p.currentExperience(),
                    p.currentSkills(),
                    p.courses(),
                    p.activeQuote(),
                    timerHours);
            var updatedEco = new RetainedEconomyState(
                    eco.treasuryCarry(),
                    eco.remoteOres(),
                    eco.storageAlertState(),
                    eco.colonyDetails(),
                    updatedP,
                    eco.spaceLocal(),
                    eco.lastDiscoveryDate(),
                    eco.selectedBody(),
                    eco.activeResearchId(),
                    eco.satelliteTheftDone(),
                    eco.satelliteTheftTimer(),
                    eco.reconDetails(),
                    eco.messages(),
                    eco.activeFleetListMode(),
                    eco.selectedMobileFleetId(),
                    eco.selectedPlanetForceId(),
                    eco.storyClocks(),
                    eco.interaction(),
                    eco.selectedStarMapSystemId(),
                    eco.starterTasks());
            return new CampaignSnapshot(
                    snap.campaignId(),
                    snap.capturedRevision(),
                    snap.heroId(),
                    snap.improvements(),
                    snap.ruleSetId(),
                    snap.ruleSetRevision(),
                    snap.catalogueSetId(),
                    snap.catalogueFingerprint(),
                    snap.date(),
                    snap.opportunityCounter(),
                    snap.continuation(),
                    snap.admittedPhase(),
                    snap.admittedContext(),
                    snap.activeScreen(),
                    snap.credits(),
                    snap.homeOres(),
                    snap.productionRate(),
                    snap.storyGrade(),
                    snap.sampledDeadline(),
                    snap.elapsedHours(),
                    snap.universe(),
                    snap.facilities(),
                    snap.facilityAllocatorLastSequence(),
                    snap.inventions(),
                    snap.noticeAllocatorLastSequence(),
                    new StrategicState(
                            snap.strategic().politics(),
                            snap.strategic().forces(),
                            snap.strategic().records(),
                            updatedEco));
        });
    }

    private static void configureSpaceLocal(
            TestRig rig, Map<LocalActor, Integer> availOverrides, Map<SpaceLocalFlag, Boolean> flagOverrides) {
        mutateSnapshot(rig, snap -> {
            OpeningRecords rec = snap.strategic().records();
            var avail = new EnumMap<LocalActor, Integer>(LocalActor.class);
            avail.putAll(rec.localAvailability());
            avail.putAll(availOverrides);
            var updatedRec = new OpeningRecords(
                    rec.colonies(),
                    rec.deployments(),
                    rec.retainedConstructionPower(),
                    rec.candidateMemory(),
                    rec.researchWork(),
                    rec.queue(),
                    rec.pieceWork(),
                    rec.items(),
                    avail);
            RetainedEconomyState eco = snap.strategic().economy();
            SpaceLocalSnapshot sl = eco.spaceLocal();
            var flags = new HashSet<>(sl.localFlags());
            flagOverrides.forEach((flag, enabled) -> {
                if (enabled) {
                    flags.add(flag);
                } else {
                    flags.remove(flag);
                }
            });
            var updatedSl = new SpaceLocalSnapshot(sl.jobs(), flags, sl.pendingOffer(), sl.windowComponentStamps());
            var updatedEco = new RetainedEconomyState(
                    eco.treasuryCarry(),
                    eco.remoteOres(),
                    eco.storageAlertState(),
                    eco.colonyDetails(),
                    eco.personnel(),
                    updatedSl,
                    eco.lastDiscoveryDate(),
                    eco.selectedBody(),
                    eco.activeResearchId(),
                    eco.satelliteTheftDone(),
                    eco.satelliteTheftTimer(),
                    eco.reconDetails(),
                    eco.messages(),
                    eco.activeFleetListMode(),
                    eco.selectedMobileFleetId(),
                    eco.selectedPlanetForceId(),
                    eco.storyClocks(),
                    eco.interaction(),
                    eco.selectedStarMapSystemId(),
                    eco.starterTasks());
            return new CampaignSnapshot(
                    snap.campaignId(),
                    snap.capturedRevision(),
                    snap.heroId(),
                    snap.improvements(),
                    snap.ruleSetId(),
                    snap.ruleSetRevision(),
                    snap.catalogueSetId(),
                    snap.catalogueFingerprint(),
                    snap.date(),
                    snap.opportunityCounter(),
                    snap.continuation(),
                    snap.admittedPhase(),
                    snap.admittedContext(),
                    snap.activeScreen(),
                    snap.credits(),
                    snap.homeOres(),
                    snap.productionRate(),
                    snap.storyGrade(),
                    snap.sampledDeadline(),
                    snap.elapsedHours(),
                    snap.universe(),
                    snap.facilities(),
                    snap.facilityAllocatorLastSequence(),
                    snap.inventions(),
                    snap.noticeAllocatorLastSequence(),
                    new StrategicState(
                            snap.strategic().politics(), snap.strategic().forces(), updatedRec, updatedEco));
        });
    }

    private static void mutateSnapshot(TestRig rig, UnaryOperator<CampaignSnapshot> mutator) {
        rig.lock.runLocked(() -> {
            NavigationScreen screen = rig.preState.activeScreen();
            CampaignSnapshot current = rig.preState
                    .campaign()
                    .orElseThrow()
                    .toSnapshot(
                            1L, rig.catalogue, screen, ContinuationKind.AWAITING_INPUT, Phase.WAITING, Context.RUNNING);
            CampaignSnapshot adjusted = mutator.apply(current);
            CampaignState restored = CampaignState.restore(rig.lock, adjusted, rig.catalogue, rig.random);
            rig.preState.replaceCampaign(restored, screen);
            rig.campaign = restored;
        });
    }

    private static long facilitiesCount(TestRig rig, BodyRef body, FacilityTypeId typeId) {
        return rig.lock.supplyLocked(() -> rig.preState.campaign().orElseThrow().facilities().orderedEntries().stream()
                .filter(e ->
                        e.value().site().body().equals(body) && e.value().type().equals(typeId))
                .count());
    }

    private static void advanceHours(TestRig rig, int hours) {
        advanceHoursCollecting(rig, hours, () -> false, null, false, false);
    }

    private static void advanceHoursUntil(TestRig rig, int maxHours, BooleanSupplier cond) {
        advanceHoursCollecting(rig, maxHours, cond, null, true, false);
    }

    private static void advanceHoursUntilNotice(TestRig rig, int maxHours, BooleanSupplier cond) {
        advanceHoursCollecting(rig, maxHours, cond, null, true, true);
    }

    private static void advanceHoursCollecting(
            TestRig rig, int maxHours, BooleanSupplier cond, List<PendingNoticeView> sink) {
        advanceHoursCollecting(rig, maxHours, cond, sink, false, false);
    }

    private static void advanceHoursCollecting(
            TestRig rig,
            int maxHours,
            BooleanSupplier cond,
            List<PendingNoticeView> sink,
            boolean requireCondition,
            boolean stopBeforeDrainingNotices) {
        for (int h = 0; h < maxHours; h++) {
            if (cond.getAsBoolean()) {
                return;
            }
            assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int t = 0; t < 40; t++) {
                if (stopBeforeDrainingNotices && cond.getAsBoolean()) {
                    return;
                }
                PendingNoticeView pn = active(rig).pendingNotice();
                if (!(pn instanceof PendingNoticeView.None)) {
                    if (sink != null) {
                        sink.add(pn);
                    }
                    if (pn instanceof PendingNoticeView.DiscoveryPrompt dp) {
                        assertApplied(rig, new GameCommand.AcknowledgeDiscoveryNaming(dp.noticeId(), dp.currentName()));
                    } else {
                        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
                    }
                    continue;
                }
                if (screenOf(rig) == NavigationScreen.ALIEN_SCENE) {
                    assertApplied(rig, new GameCommand.DismissAlienScene());
                    continue;
                }
                if (active(rig).owedHourPending() || active(rig).opportunityCounter() >= 100) {
                    assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                    continue;
                }
                break;
            }
        }
        if (requireCondition) {
            assertThat(cond.getAsBoolean())
                    .as("Expected condition within %d hours", maxHours)
                    .isTrue();
        }
    }

    private static CommandDispatchResult submit(TestRig rig, GameCommand cmd) {
        return rig.lock.supplyLocked(() -> SessionCommandHandler.handle(
                rig.preState, rig.catalogue, () -> rig.random, () -> 123L, rig.revision++, false, rig.saves, cmd));
    }

    private static void assertApplied(TestRig rig, GameCommand cmd) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s -> %s", cmd, res).isInstanceOf(CommandDispatchResult.Applied.class);
    }

    private static void assertRejected(TestRig rig, GameCommand cmd, RejectionReason expectedReason) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res)
                .as("Expected rejection %s for %s, got %s", expectedReason, cmd, res)
                .isInstanceOfSatisfying(
                        CommandDispatchResult.Rejected.class,
                        r -> assertThat(r.reason()).isEqualTo(expectedReason));
    }

    private static CampaignView.Active active(TestRig rig) {
        return rig.lock.supplyLocked(() -> (CampaignView.Active) rig.preState.publicCampaignView());
    }

    private static NavigationScreen screenOf(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.preState.activeScreen());
    }

    private static CampaignDiagnostics diagnostics(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.preState.campaign().orElseThrow().diagnostics());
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
        private final Deque<Long> queuedUnsigned32 = new ArrayDeque<>();
        private long draws;

        void queueWord(int bound, int value) {
            queuedByBound.computeIfAbsent(bound, _ -> new ArrayDeque<>()).addLast(value);
        }

        void queueUnsigned32(long value) {
            queuedUnsigned32.addLast(value);
        }

        void clearUnsigned32Queue() {
            queuedUnsigned32.clear();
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
            return queuedUnsigned32.isEmpty() ? 0L : queuedUnsigned32.removeFirst();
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
        CampaignState campaign;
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
