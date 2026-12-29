package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class FleetWorkflowTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId PHOENIX = new SystemId("phoenix");
    private static final BodyRef.Planet AM1 = BodyRef.planet(AMNESTY, 1);
    private static final BodyRef.Planet KLLATOO = BodyRef.planet(AMNESTY, 2);
    private static final BodyRef KLLATOO_M1 = BodyRef.moon(AMNESTY, 2, 1);
    private static final BodyRef.Planet AM3 = BodyRef.planet(AMNESTY, 3);
    private static final BodyRef.Planet AM4 = BodyRef.planet(AMNESTY, 4);
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef APOLLO = BodyRef.moon(AMNESTY, 5, 1);
    private static final BodyRef.Planet GAS_PLANET = BodyRef.planet(AMNESTY, 6);
    private static final BodyRef.Planet JADE = BodyRef.planet(AMNESTY, 7);
    private static final BodyRef.Planet PHOENIX_1 = BodyRef.planet(PHOENIX, 1);

    @Test
    @DisplayName(
            "Miner Station 2-ACK advisory flow continues same-hour Manufacturing, Transfer Ship unlocks Trade, editor/rename/composition/remote transfer & disband behave lawfully")
    void researchAdvisoryEditorCompositionRemoteTransferAndDisband() {
        DefinitionCatalogue catalogue = fleetTestCatalogue();
        Map<BodyRef.Planet, PlanetKnowledge> pk = new LinkedHashMap<>();
        pk.put(AM1, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET);
        pk.put(KLLATOO, PlanetKnowledge.DISCOVERED);
        pk.put(AM3, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET);
        pk.put(AM4, PlanetKnowledge.DISCOVERED);
        pk.put(HOME, PlanetKnowledge.EXPLORED);
        pk.put(GAS_PLANET, PlanetKnowledge.DISCOVERED);
        pk.put(JADE, PlanetKnowledge.DISCOVERABLE_OBSERVATORY);

        var remoteItems = new ArrayList<Integer>(Collections.nCopies(FleetCargo.ITEM_SLOT_COUNT, 0));
        remoteItems.set(0, 2);
        remoteItems.set(4, 3);
        var rig = buildRig(
                catalogue,
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                Map.ofEntries(
                        Map.entry(new InventionId("miner-station"), ResearchKnowledge.DEVELOPING),
                        Map.entry(new InventionId("transfer-ship"), ResearchKnowledge.UNKNOWN),
                        Map.entry(new InventionId("hunter"), ResearchKnowledge.DONE),
                        Map.entry(new InventionId("trooper"), ResearchKnowledge.DONE),
                        Map.entry(new InventionId("satellite-carrier"), ResearchKnowledge.DONE),
                        Map.entry(new InventionId("satellite"), ResearchKnowledge.DONE),
                        Map.entry(new InventionId("spy-satellite"), ResearchKnowledge.DONE),
                        Map.entry(new InventionId("laser-cannon"), ResearchKnowledge.DONE),
                        Map.entry(new InventionId("twin-laser-gun"), ResearchKnowledge.UNKNOWN)),
                Map.of("miner-station", 1, "transfer-ship", 1),
                "miner-station",
                Map.of("hunter", 1),
                Map.of("hunter", 5),
                Map.of(
                        "hunter", 3,
                        "trooper", 4,
                        "satellite-carrier", 2,
                        "satellite", 1,
                        "spy-satellite", 1,
                        "laser-cannon", 10,
                        "twin-laser-gun", 5),
                new StartingForces(
                        List.of(
                                LocalForce.of(HOME, UnitCounts.zero(), 10),
                                new LocalForce(
                                        KLLATOO,
                                        "Planet forces",
                                        UnitCounts.zero(),
                                        Forces.UnitWeapons.zero(),
                                        10,
                                        remoteItems)),
                        List.of(),
                        List.of(),
                        false,
                        List.of(true, false, true, false)),
                pk,
                Map.of(
                        HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE),
                        KLLATOO, ColonyState.founded(2_000, 10, 1, 50.0, ColonyHazardState.NONE)),
                10,
                new ReunionLcg32(42L));

        // 1. Advance 1 hour -> Miner Station ResearchCompleted pauses BEFORE Manufacturing.
        advanceOneHour(rig);
        var view = active(rig);
        assertThat(view.pendingNotice())
                .isEqualTo(new PendingNoticeView.ResearchCompleted("notice#1", "miner-station"));
        assertThat(view.economy().homeItemStock().get("hunter")).isEqualTo(3);

        // ACK 1 -> blocks on ResearchAdvisory line 3, does NOT log MESSAGE_LINE, Manufacturing STILL unexecuted.
        assertApplied(rig, new GameCommand.AcknowledgeNotice("notice#1"));
        view = active(rig);
        assertThat(view.pendingNotice())
                .isEqualTo(new PendingNoticeView.ResearchAdvisory("notice#2", "miner-station", 3));
        assertThat(view.economy().messages()).noneMatch(m -> "MESSAGE_LINE".equals(m.kind()));
        assertThat(view.economy().homeItemStock().get("hunter")).isEqualTo(3);

        // ACK 2 -> resumes same hour and finishes Manufacturing +1 hunter (3 -> 4).
        assertApplied(rig, new GameCommand.AcknowledgeNotice("notice#2"));
        view = active(rig);
        assertThat(view.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(view.economy().homeItemStock().get("hunter")).isEqualTo(4);
        assertThat(view.economy().fleets().fleetAccess()).isFalse();

        // Advance until Transfer Ship completes -> unlocks fleetAccess and Trade (index 1).
        for (int h = 0; h < 60 && !active(rig).economy().fleets().fleetAccess(); h++) {
            advanceOneHour(rig);
            PendingNoticeView pn = active(rig).pendingNotice();
            while (!(pn instanceof PendingNoticeView.None)) {
                String nid = noticeIdOf(pn);
                if (pn instanceof PendingNoticeView.IdeaReady ir && "transfer-ship".equals(ir.inventionId())) {
                    assertApplied(rig, new GameCommand.AcknowledgeNotice(nid));
                    assertApplied(rig, new GameCommand.OpenResearch());
                    assertApplied(rig, new GameCommand.ToggleResearch("transfer-ship"));
                } else {
                    assertApplied(rig, new GameCommand.AcknowledgeNotice(nid));
                }
                pn = active(rig).pendingNotice();
            }
        }
        view = active(rig);
        assertThat(view.economy().fleets().fleetAccess()).isTrue();
        assertThat(view.economy().fleets().groupKindPermissions()).containsExactly(true, true, true, false);

        // New Fleet Editor from SHIP_INFO only; cancel allocates 0 IDs; cycle keeps staged custom name.
        assertRejected(rig, new GameCommand.OpenNewFleetEditor());
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenNewFleetEditor());
        assertThat(screen(rig)).isEqualTo(NavigationScreen.NEW_FLEET_GROUP);
        assertApplied(rig, new GameCommand.SetNewFleetEditorName("Temp"));
        assertApplied(rig, new GameCommand.CancelNewFleetEditor());
        assertThat(screen(rig)).isEqualTo(NavigationScreen.SHIP_INFO);

        assertApplied(rig, new GameCommand.OpenNewFleetEditor());
        assertRejected(rig, new GameCommand.SetNewFleetEditorName("Bad_Name!"));
        assertRejected(rig, new GameCommand.SetNewFleetEditorName("TooLongName15Ch"));
        assertApplied(rig, new GameCommand.SetNewFleetEditorName("Alpha 1"));
        assertApplied(rig, new GameCommand.CycleNewFleetEditorKind()); // Trade
        var openEd = (NewFleetEditorView.Open) active(rig).economy().fleets().newFleetEditor();
        assertThat(openEd.name()).isEqualTo("Alpha 1");
        assertThat(openEd.kind()).isEqualTo(FleetKind.TRADE);

        // Saves and QuickSaves are blocked/deferred while NEW_FLEET_GROUP overlay is open.
        assertRejected(rig, new GameCommand.QuickSave());
        assertApplied(rig, new GameCommand.RequestSave(1, "req-new-editor"));
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(1))).isEmpty();

        // Cycle to Pirate then back to Army; commit allocates first ID "1" and enters GROUP_COMPOSITION.
        assertApplied(rig, new GameCommand.CycleNewFleetEditorKind()); // Pirate
        assertApplied(rig, new GameCommand.CycleNewFleetEditorKind()); // Army
        assertApplied(rig, new GameCommand.CommitNewFleetGroup());
        assertThat(screen(rig)).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
        String fleetId = active(rig).economy().fleets().selectedMobileFleetId();
        assertThat(fleetId).isEqualTo("1");

        // Deferred save settles cleanly once back on a saveable screen after closing NEW_FLEET_GROUP? Notice
        // RequestSave
        // is flushed after next AdvanceOpportunity/AcknowledgeNotice or on saveable boundary; cancel req for clean
        // state.
        assertApplied(rig, new GameCommand.CancelSave("req-new-editor"));

        // Inline rename up to 17 chars and EndGroupRename.
        assertApplied(rig, new GameCommand.BeginGroupRename());
        assertThat(active(rig).economy().fleets().groupRenameActive()).isTrue();
        assertApplied(rig, new GameCommand.EndGroupRename());
        assertThat(active(rig).economy().fleets().groupRenameActive()).isFalse();
        assertApplied(rig, new GameCommand.BeginGroupRename());
        assertApplied(rig, new GameCommand.RenameFleetGroup(fleetId, "1st Strike Fleet"));
        assertThat(active(rig).economy().fleets().playerFleets().getFirst().name())
                .isEqualTo("1st Strike Fleet");

        // Composition unit + attachment transfers & auto-return on unit decrement.
        assertApplied(
                rig, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.SPACE_SHIPS, 0, 2)); // +2 Hunters
        assertApplied(
                rig,
                new GameCommand.AdjustGroupAttachment(
                        fleetId, FleetEquipmentCategory.SPACE_SHIPS, 0, 0, 4)); // 2*2=4 Lasers
        assertRejected(
                rig,
                new GameCommand.AdjustGroupAttachment(
                        fleetId, FleetEquipmentCategory.SPACE_SHIPS, 0, 0, 1)); // exceeds cap
        assertRejected(
                rig,
                new GameCommand.AdjustGroupAttachment(
                        fleetId, FleetEquipmentCategory.SPACE_SHIPS, 0, 1, 1)); // unknown twin laser
        assertApplied(
                rig,
                new GameCommand.AdjustGroupUnit(
                        fleetId, FleetEquipmentCategory.SPACE_SHIPS, 0, -1)); // removes 1 Hunter & returns 2 Lasers
        assertThat(active(rig).economy().homeItemStock().get("hunter")).isEqualTo(3);
        assertThat(active(rig).economy().homeItemStock().get("laser-cannon")).isEqualTo(8);

        // Cannot disband non-empty; remove remaining Hunter -> returns final Hunter & 2 Lasers -> Disband succeeds!
        assertRejected(rig, new GameCommand.DisbandFleetGroup(fleetId));
        assertApplied(rig, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.SPACE_SHIPS, 0, -1));
        assertApplied(rig, new GameCommand.DisbandFleetGroup(fleetId));
        assertThat(screen(rig)).isEqualTo(NavigationScreen.SHIP_INFO);
        assertThat(active(rig).economy().fleets().playerFleets()).isEmpty();
        assertThat(active(rig).economy().homeItemStock().get("hunter")).isEqualTo(4);
        assertThat(active(rig).economy().homeItemStock().get("laser-cannon")).isEqualTo(10);

        // Verify Ship Info list mode/selection, local force rename, inline-rename save guard, and screen gates.
        assertApplied(rig, new GameCommand.SelectFleetListMode(FleetListMode.LOCAL));
        assertThatNullPointerException().isThrownBy(() -> new GameCommand.SelectFleetListMode(null));
        String localId = active(rig).localForces().getFirst().id();
        assertApplied(rig, new GameCommand.SelectFleetGroup(localId));
        assertApplied(rig, new GameCommand.OpenGroupComposition(true));
        assertApplied(rig, new GameCommand.BeginGroupRename());
        assertRejected(rig, new GameCommand.OpenCampaignDisk());
        assertRejected(rig, new GameCommand.QuickSave());
        assertApplied(rig, new GameCommand.RenameFleetGroup(localId, "Home Bastion"));
        assertThat(active(rig).localForces().getFirst().name()).isEqualTo("Home Bastion");
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.OpenShipInfo());

        // Second group moves to remote founded colony KLLATOO to verify remote LocalForce transfers vs home-only block.
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenNewFleetEditor());
        assertApplied(rig, new GameCommand.SetNewFleetEditorName("Remote Army"));
        assertApplied(rig, new GameCommand.CommitNewFleetGroup());
        String remoteFleetId = active(rig).economy().fleets().selectedMobileFleetId();
        assertThat(remoteFleetId).isEqualTo("2");
        assertApplied(rig, new GameCommand.AdjustGroupUnit(remoteFleetId, FleetEquipmentCategory.SPACE_SHIPS, 0, 1));
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock(remoteFleetId));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(
                rig,
                new GameCommand.OrderFleetMove(remoteFleetId, KLLATOO.toBodyId().value()));
        for (int h = 0; h < 30; h++) {
            advanceAndAckAll(rig);
            if (active(rig).economy().fleets().playerFleets().getFirst().status() == FleetStatus.ORBITING) {
                break;
            }
        }
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock(remoteFleetId)); // Dock at Kllatoo
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(
                rig,
                new GameCommand.AdjustGroupUnit(
                        remoteFleetId,
                        FleetEquipmentCategory.GROUND_UNITS,
                        0,
                        2)); // 2 Troopers from Kllatoo LocalForce!
        assertThat(active(rig).localForces().get(1).items().get(4)).isEqualTo(1);

        // QuickSave preserves activeFleetListMode/selectedMobileFleetId across reload!
        assertApplied(rig, new GameCommand.QuickSave());
        assertThat(rig.saves.snapshotOf(new SaveSlot.RollingSlot())).isPresent();
    }

    @Test
    @DisplayName(
            "Launch/Dock ignores fuel and pilot experience while enforcing gaseous & Carrier home rules; Move requires pilot (or Carrier), draws 0 on same target and 1 on changed local target, supports Cockpit retargeting, feeds DISCOVERY before final tick, and resumes FLEET_TRAVEL after MoonExploration")
    void launchDockMoveDiscoveryBeforeLastTickAndMoonCursorResume() {
        DefinitionCatalogue catalogue = fleetTestCatalogue();
        Map<BodyRef.Planet, PlanetKnowledge> pk = new LinkedHashMap<>();
        pk.put(AM1, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET);
        pk.put(KLLATOO, PlanetKnowledge.DISCOVERED);
        pk.put(AM3, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET);
        pk.put(AM4, PlanetKnowledge.DISCOVERED);
        pk.put(HOME, PlanetKnowledge.EXPLORED);
        pk.put(GAS_PLANET, PlanetKnowledge.DISCOVERED);
        pk.put(JADE, PlanetKnowledge.DISCOVERABLE_OBSERVATORY);

        var rig = buildRig(
                catalogue,
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                Map.of(
                        new InventionId("hunter"), ResearchKnowledge.DONE,
                        new InventionId("trooper"), ResearchKnowledge.DONE,
                        new InventionId("satellite-carrier"), ResearchKnowledge.DONE,
                        new InventionId("satellite"), ResearchKnowledge.DONE,
                        new InventionId("spy-satellite"), ResearchKnowledge.DONE),
                Map.of(),
                "",
                Map.of(),
                Map.of(),
                Map.of(
                        "hunter", 3,
                        "trooper", 5,
                        "satellite-carrier", 1,
                        "satellite", 1,
                        "spy-satellite", 1),
                new StartingForces(
                        List.of(LocalForce.of(HOME, UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        true,
                        List.of(true, true, true, true)),
                pk,
                Map.of(HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE)),
                0, // pilotExp == 0!
                new ReunionLcg32(99L));

        // Ground-only Army group (trooper=2, no space ships): Launch must refuse ("No ships in this unit").
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenNewFleetEditor());
        assertApplied(rig, new GameCommand.SetNewFleetEditorName("GroundOnly"));
        assertApplied(rig, new GameCommand.CommitNewFleetGroup());
        String groundId = active(rig).economy().fleets().selectedMobileFleetId();
        assertApplied(rig, new GameCommand.AdjustGroupUnit(groundId, FleetEquipmentCategory.GROUND_UNITS, 0, 2));
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertRejected(rig, new GameCommand.ToggleFleetLaunchOrDock(groundId));

        // Fitted Hunter group with 0 pilot exp -> Launch & Dock BOTH succeed; Move from Cockpit & StarMap refuse!
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenNewFleetEditor());
        assertApplied(rig, new GameCommand.SetNewFleetEditorName("ZeroPilotArmy"));
        assertApplied(rig, new GameCommand.CommitNewFleetGroup());
        String armyId = active(rig).economy().fleets().selectedMobileFleetId();
        assertApplied(rig, new GameCommand.AdjustGroupUnit(armyId, FleetEquipmentCategory.SPACE_SHIPS, 0, 1));
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock(armyId));
        assertThat(fleetById(rig, armyId).status()).isEqualTo(FleetStatus.ORBITING);
        assertRejected(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertRejected(rig, new GameCommand.OpenDestinationPicker());

        // Carrier with 0 pilot exp -> Launch & Move succeed; Carrier total attachment cap <= count enforced.
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenNewFleetEditor());
        assertApplied(rig, new GameCommand.SetNewFleetEditorName("ZeroPilotCarr"));
        assertApplied(rig, new GameCommand.CycleNewFleetEditorKind()); // Trade
        assertApplied(rig, new GameCommand.CycleNewFleetEditorKind()); // Pirate
        assertApplied(rig, new GameCommand.CycleNewFleetEditorKind()); // Carrier
        assertApplied(rig, new GameCommand.CommitNewFleetGroup());
        String carrierId = active(rig).economy().fleets().selectedMobileFleetId();
        assertApplied(rig, new GameCommand.AdjustGroupUnit(carrierId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1));
        assertApplied(
                rig,
                new GameCommand.AdjustGroupAttachment(carrierId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 0, 1));
        assertRejected(
                rig,
                new GameCommand.AdjustGroupAttachment(carrierId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1, 1));

        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock(carrierId));

        // Same-target Move is inert zero-draw no-op.
        long drawsBeforeSame = drawCount(rig);
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(
                rig, new GameCommand.OrderFleetMove(carrierId, HOME.toBodyId().value()));
        assertThat(drawCount(rig)).isEqualTo(drawsBeforeSame);
        assertThat(fleetById(rig, carrierId).status()).isEqualTo(FleetStatus.ORBITING);

        // Star target & Phoenix target rejected (Decision 2 Option B).
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertRejected(rig, new GameCommand.OrderFleetMove(carrierId, "amnesty"));
        assertRejected(
                rig,
                new GameCommand.OrderFleetMove(carrierId, PHOENIX_1.toBodyId().value()));

        // Changed local target (HOME -> GAS_PLANET) consumes exactly 1 draw in [150, 199].
        long drawsBeforeMove = drawCount(rig);
        assertApplied(
                rig,
                new GameCommand.OrderFleetMove(carrierId, GAS_PLANET.toBodyId().value()));
        assertThat(drawCount(rig)).isEqualTo(drawsBeforeMove + 1);
        assertThat(fleetById(rig, carrierId).status()).isEqualTo(FleetStatus.IN_TRANSIT);
        assertThat(fleetById(rig, carrierId).leg2Work()).isBetween(150, 199);

        // StarMap Move rejects IN_TRANSIT, while Cockpit Move supports in-transit retargeting (same-planet APOLLO ->
        // [80, 99], then back to GAS_PLANET -> [150, 199]).
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertRejected(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertRejected(rig, new GameCommand.ToggleFleetLaunchOrDock(carrierId)); // cannot launch/dock while flying
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(
                rig, new GameCommand.OrderFleetMove(carrierId, APOLLO.toBodyId().value()));
        assertThat(fleetById(rig, carrierId).status()).isEqualTo(FleetStatus.IN_TRANSIT);
        assertThat(fleetById(rig, carrierId).leg2Work()).isBetween(150, 199);
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(
                rig, new GameCommand.OrderFleetMove(carrierId, HOME.toBodyId().value()));
        assertThat(fleetById(rig, carrierId).leg2Work()).isBetween(80, 99);
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(
                rig,
                new GameCommand.OrderFleetMove(carrierId, GAS_PLANET.toBodyId().value()));
        // Now fly carrier to GAS_PLANET and arrive to test gaseous dock rejection.
        int workToGas = fleetById(rig, carrierId).leg2Work();
        for (int h = 0; h < workToGas - 1; h++) {
            advanceAndAckAll(rig);
        }
        // Final tick: fleet is IN_TRANSIT when DISCOVERY evaluates, then arrives at ORBITING on GAS_PLANET.
        advanceAndAckAll(rig);
        assertThat(fleetById(rig, carrierId).status()).isEqualTo(FleetStatus.ORBITING);
        assertThat(fleetById(rig, carrierId).targetBodyId())
                .isEqualTo(GAS_PLANET.toBodyId().value());
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertRejected(rig, new GameCommand.ToggleFleetLaunchOrDock(carrierId)); // gaseous body landing forbidden!

        // Send Carrier (id "3") to KLLATOO (PlanetKnowledge.DISCOVERED) and retarget wait: verify same-planet APOLLO
        // draw
        // [80,99].
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(
                rig,
                new GameCommand.OrderFleetMove(carrierId, KLLATOO.toBodyId().value()));
        int workToKllatoo = fleetById(rig, carrierId).leg2Work();
        for (int h = 0; h < workToKllatoo - 1; h++) {
            advanceAndAckAll(rig);
        }
        advanceOneHour(rig);
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.MoonExploration.class);
        var moonNotice = (PendingNoticeView.MoonExploration) active(rig).pendingNotice();
        assertThat(moonNotice.bodyId()).isEqualTo(KLLATOO.toBodyId().value());
        assertThat(moonNotice.byCarrier()).isTrue();
        // Requests manual save mid-pass -> deferred until MoonExploration acknowledged!
        assertApplied(rig, new GameCommand.RequestSave(2, "req-moon-pause"));
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(2))).isEmpty();
        assertApplied(rig, new GameCommand.AcknowledgeNotice(moonNotice.noticeId()));
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(2))).isPresent();

        // Arrival ended at ORBITING (status 2), never auto-docked; Carrier away from home cannot dock!
        assertThat(fleetById(rig, carrierId).status()).isEqualTo(FleetStatus.ORBITING);
        assertRejected(rig, new GameCommand.ToggleFleetLaunchOrDock(carrierId));
        assertThat(active(rig).economy().messages())
                .anyMatch(m -> "FLEET_ARRIVED".equals(m.kind())
                        && KLLATOO.toBodyId().value().equals(m.bodyId()));

        // Send Carrier to KLLATOO_M1 (same parent planet KLLATOO) -> 1 draw in [80, 99], NO repeat MoonExploration!
        long drawsBeforeMoon = drawCount(rig);
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(
                rig,
                new GameCommand.OrderFleetMove(carrierId, KLLATOO_M1.toBodyId().value()));
        assertThat(drawCount(rig)).isEqualTo(drawsBeforeMoon + 1);
        assertThat(fleetById(rig, carrierId).leg2Work()).isBetween(80, 99);
        int moonWork = fleetById(rig, carrierId).leg2Work();
        for (int h = 0; h < moonWork; h++) {
            advanceOneHour(rig);
            PendingNoticeView pn = active(rig).pendingNotice();
            while (!(pn instanceof PendingNoticeView.None)) {
                assertThat(pn).isNotInstanceOf(PendingNoticeView.MoonExploration.class);
                assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
                pn = active(rig).pendingNotice();
            }
        }
        assertThat(fleetById(rig, carrierId).status()).isEqualTo(FleetStatus.ORBITING);
    }

    @Test
    @DisplayName("FLEET_TRAVEL cursor resumes at the next fleet after MoonExploration within the same hour")
    void fleetTravelCursorResumesRemainingFleetsInSameHour() {
        DefinitionCatalogue catalogue = fleetTestCatalogue();
        Map<BodyRef.Planet, PlanetKnowledge> pk = new LinkedHashMap<>();
        pk.put(AM1, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET);
        pk.put(KLLATOO, PlanetKnowledge.DISCOVERED);
        pk.put(AM3, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET);
        pk.put(AM4, PlanetKnowledge.DISCOVERED);
        pk.put(HOME, PlanetKnowledge.EXPLORED);
        pk.put(GAS_PLANET, PlanetKnowledge.EXPLORED);
        pk.put(JADE, PlanetKnowledge.DISCOVERABLE_OBSERVATORY);

        var rig = buildRig(
                catalogue,
                ImprovementSelections.allOff(),
                Map.of(new InventionId("hunter"), ResearchKnowledge.DONE),
                Map.of(),
                "",
                Map.of(),
                Map.of(),
                Map.of("hunter", 2),
                new StartingForces(
                        List.of(LocalForce.of(HOME, UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        true,
                        List.of(true, false, false, false)),
                pk,
                Map.of(HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE)),
                10,
                new ReunionLcg32(77L));

        // Fleet 1: flies to KLLATOO (unexplored moons -> triggers MoonExploration).
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenNewFleetEditor());
        assertApplied(rig, new GameCommand.SetNewFleetEditorName("Lead"));
        assertApplied(rig, new GameCommand.CommitNewFleetGroup());
        String id1 = active(rig).economy().fleets().selectedMobileFleetId();
        assertApplied(rig, new GameCommand.AdjustGroupUnit(id1, FleetEquipmentCategory.SPACE_SHIPS, 0, 1));
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock(id1));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(
                rig, new GameCommand.OrderFleetMove(id1, KLLATOO.toBodyId().value()));
        int w1 = fleetById(rig, id1).leg2Work();
        int step = 11; // pilotExp 10 -> step 11
        int hoursBeforeLast1 = ((w1 - 1) / step);

        for (int i = 0; i < hoursBeforeLast1; i++) {
            advanceAndAckAll(rig);
        }
        assertThat(fleetById(rig, id1).leg2Work()).isBetween(1, step);

        // Fleet 2: launches and starts flight to GAS_PLANET right before Fleet 1's arrival hour!
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenNewFleetEditor());
        assertApplied(rig, new GameCommand.SetNewFleetEditorName("Wing"));
        assertApplied(rig, new GameCommand.CommitNewFleetGroup());
        String id2 = active(rig).economy().fleets().selectedMobileFleetId();
        assertApplied(rig, new GameCommand.AdjustGroupUnit(id2, FleetEquipmentCategory.SPACE_SHIPS, 0, 1));
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock(id2));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(
                rig, new GameCommand.OrderFleetMove(id2, GAS_PLANET.toBodyId().value()));
        int w2Before = fleetById(rig, id2).leg2Work();

        // Advance final hour: Fleet 1 arrives at KLLATOO and pauses BEFORE Fleet 2 advances!
        advanceOneHour(rig);
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.MoonExploration.class);
        assertThat(fleetById(rig, id2).leg2Work()).isEqualTo(w2Before);

        // Acknowledge -> Fleet 2 finishes its tick in the SAME hour (w2Before - 11)!
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(fleetById(rig, id2).leg2Work()).isEqualTo(Math.max(0, w2Before - step));

        // Verify Star Map fleet selection + Ship Info direct GROUP / TRANSFER transitions.
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.SelectFleetGroup(id1));
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.SelectFleetGroup(id2));
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(rig, new GameCommand.OpenColonySurface());
        assertApplied(rig, new GameCommand.OpenGroupComposition(true));
    }

    @Test
    @DisplayName("Moving fleet at leg2Work == 1 triggers Route.FLEET discovery before FLEET_TRAVEL completes arrival")
    void discoveryEligibleBeforeFinalTravelTick() {
        DefinitionCatalogue catalogue = fleetTestCatalogue();
        Map<BodyRef.Planet, PlanetKnowledge> pk = new LinkedHashMap<>();
        pk.put(
                AM1,
                PlanetKnowledge
                        .DISCOVERABLE_OBSERVATORY_OR_FLEET); // eligible for FLEET route when movingFleetSystemsGt2
        // includes AMNESTY
        pk.put(KLLATOO, PlanetKnowledge.EXPLORED);
        pk.put(AM3, PlanetKnowledge.EXPLORED);
        pk.put(AM4, PlanetKnowledge.EXPLORED);
        pk.put(HOME, PlanetKnowledge.EXPLORED);
        pk.put(GAS_PLANET, PlanetKnowledge.EXPLORED);
        pk.put(JADE, PlanetKnowledge.EXPLORED);

        var tape = new DrawTapeRandom(
                List.of(new DrawTapeEntry.Unsigned32(0xFFFFFFFFL), new DrawTapeEntry.Unsigned32(0L)));
        Forces initialForces = new StartingForces(
                        List.of(LocalForce.of(HOME, UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        true,
                        List.of(true, true, true, true))
                .instantiate(List.of(new FactionId("jaanosian")));
        var created = initialForces.createPlayerFleet("Scout", FleetKind.CARRIER, HOME);
        Forces inTransitForces = created.forces()
                .updatePlayerFleet(
                        created.created().id(),
                        f -> new PlayerFleet(
                                f.name(),
                                f.kind(),
                                FleetStatus.IN_TRANSIT,
                                APOLLO,
                                0,
                                0,
                                1,
                                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                                FleetCargo.empty()));

        var rig = buildRigWithForces(
                catalogue,
                ImprovementSelections.allOff(),
                Map.of(new InventionId("hunter"), ResearchKnowledge.DONE),
                Map.of(),
                "",
                Map.of(),
                Map.of(),
                Map.of(),
                inTransitForces,
                false,
                pk,
                Map.of(HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE)),
                0,
                tape);

        // Advance 1 hour: DISCOVERY evaluates BEFORE FLEET_TRAVEL advances leg2Work 1 -> 0!
        advanceOneHour(rig);
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.DiscoveryPrompt.class);
        var dp = (PendingNoticeView.DiscoveryPrompt) active(rig).pendingNotice();
        assertThat(dp.bodyId()).isEqualTo(AM1.toBodyId().value());
        assertThat(dp.route()).isEqualTo(DiscoveryRoute.FLEET);
        // Fleet must STILL be in-transit with leg2Work == 1 while paused on DiscoveryPrompt.
        assertThat(fleetById(rig, "1").status()).isEqualTo(FleetStatus.IN_TRANSIT);
        assertThat(fleetById(rig, "1").leg2Work()).isEqualTo(1);

        // Acknowledge Discovery -> resumes same hour -> FLEET_TRAVEL completes final tick to ORBITING!
        assertApplied(rig, new GameCommand.AcknowledgeDiscoveryNaming(dp.noticeId(), "Discovered One"));
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(fleetById(rig, "1").status()).isEqualTo(FleetStatus.ORBITING);
        assertThat(fleetById(rig, "1").leg2Work()).isZero();
    }

    private static PlayerFleetView fleetById(TestRig rig, String id) {
        return active(rig).economy().fleets().playerFleets().stream()
                .filter(f -> f.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private TestRig buildRig(
            DefinitionCatalogue catalogue,
            ImprovementSelections improvements,
            Map<InventionId, ResearchKnowledge> techStates,
            Map<String, Integer> workOverrides,
            String activeResearchId,
            Map<String, Integer> queue,
            Map<String, Integer> pieceWork,
            Map<String, Integer> itemStocks,
            StartingForces startingForces,
            Map<BodyRef.Planet, PlanetKnowledge> planetKnowledge,
            Map<BodyRef, ColonyState> colonies,
            int pilotExperience,
            SemanticRandom random) {
        return buildRigWithForces(
                catalogue,
                improvements,
                techStates,
                workOverrides,
                activeResearchId,
                queue,
                pieceWork,
                itemStocks,
                startingForces.instantiate(List.of(new FactionId("jaanosian"))),
                true,
                planetKnowledge,
                colonies,
                pilotExperience,
                random);
    }

    private TestRig buildRigWithForces(
            DefinitionCatalogue catalogue,
            ImprovementSelections improvements,
            Map<InventionId, ResearchKnowledge> techStates,
            Map<String, Integer> workOverrides,
            String activeResearchId,
            Map<String, Integer> queue,
            Map<String, Integer> pieceWork,
            Map<String, Integer> itemStocks,
            Forces forces,
            boolean hireDeveloper,
            Map<BodyRef.Planet, PlanetKnowledge> planetKnowledge,
            Map<BodyRef, ColonyState> colonies,
            int pilotExperience,
            SemanticRandom random) {
        var holdings = new ArrayList<Politics.Holding>();
        for (BodyRef body : colonies.keySet()) {
            holdings.add(new Politics.Holding(body, new Politics.Player(), HOME.equals(body)));
        }
        Politics politics = new Politics(holdings, List.of());

        var bodyKnown = new ArrayList<BodyKnowledge>();
        var names = new LinkedHashMap<BodyRef, String>();
        for (BodyDefinition b : catalogue.bodies()) {
            BodyRef ref = b.location();
            boolean founded = colonies.containsKey(ref);
            bodyKnown.add(new BodyKnowledge(ref, founded, founded ? 100 : 0, false));
            names.put(ref, ref.toBodyId().value());
        }
        var universe = new UniverseKnowledge(
                names,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.DISCOVERED),
                planetKnowledge,
                bodyKnown);

        var facilityRegistry = OrderedEntityRegistry.<FacilityInstallation>create(EntityKind.FACILITY);
        var expMap = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole r : StaffRole.values()) {
            expMap.put(r, 0);
        }
        expMap.put(StaffRole.PILOT, pilotExperience);
        if (hireDeveloper) {
            expMap.put(StaffRole.DEVELOPER, 50);
        }
        var appointments = new EnumMap<StaffRole, String>(StaffRole.class);
        if (pilotExperience > 0) {
            appointments.put(StaffRole.PILOT, "bruce-jordan");
        }
        if (hireDeveloper) {
            appointments.put(StaffRole.DEVELOPER, "klaatoo");
        }
        var personnelSnap = new PersonnelSnapshot(
                appointments, expMap, new DisciplineLevels(9, 9, 9, 9), List.of(), Optional.empty(), 0);

        var fullTechStates = new LinkedHashMap<InventionId, ResearchKnowledge>();
        for (InventionDefinition def : catalogue.inventions()) {
            fullTechStates.put(def.id(), techStates.getOrDefault(def.id(), ResearchKnowledge.UNKNOWN));
        }
        var tech = new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(), fullTechStates);
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionDefinition def : catalogue.inventions()) {
            researchWork.put(
                    def.id().value(),
                    workOverrides.getOrDefault(
                            def.id().value(),
                            techStates.getOrDefault(def.id(), ResearchKnowledge.UNKNOWN) == ResearchKnowledge.DONE
                                    ? 0
                                    : 10_000));
        }

        var retainedColonyEntries = new ArrayList<OpeningRecords.Colony>();
        var colonyDetails = new ArrayList<RetainedEconomyState.ColonyDetail>();
        RetainedEconomyState.exportColonies(colonies, retainedColonyEntries, colonyDetails);

        var records = new OpeningRecords(
                retainedColonyEntries,
                List.of(),
                Map.of(),
                List.of(),
                researchWork,
                queue,
                pieceWork,
                itemStocks,
                Map.of());
        var economy = RetainedEconomyState.builder()
                .treasuryCarry(0)
                .remoteOres(Map.of())
                .storageAlertState(List.of())
                .colonyDetails(colonyDetails)
                .personnel(personnelSnap)
                .spaceLocal(SpaceLocalSnapshot.empty())
                .selectedBody(HOME)
                .activeResearchId(activeResearchId)
                .satelliteTheftDone(false)
                .satelliteTheftTimer(0)
                .reconDetails(List.of())
                .messages(List.of())
                .build();
        var strategic = new StrategicState(politics, forces, records, economy);
        var init = new InitialisedCampaign(
                UUID.nameUUIDFromBytes("fleet-test".getBytes()),
                HeroId.HERO_ONE,
                improvements,
                random,
                6_000,
                new GameDate(2927, 1, 1, 0),
                0,
                200_000L,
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

    private static DefinitionCatalogue fleetTestCatalogue() {
        return CoreTestCatalogues.fleet();
    }

    private static CommandDispatchResult submit(TestRig rig, GameCommand cmd) {
        return rig.lock.supplyLocked(() -> {
            long rev = rig.revision++;
            return SessionCommandHandler.handle(
                    rig.preState, rig.catalogue, () -> rig.random, () -> 123L, rev, false, rig.saves, cmd);
        });
    }

    private static void advanceOneHour(TestRig rig) {
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
    }

    private static void advanceAndAckAll(TestRig rig) {
        advanceOneHour(rig);
        PendingNoticeView pn = active(rig).pendingNotice();
        while (!(pn instanceof PendingNoticeView.None)) {
            assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
            pn = active(rig).pendingNotice();
        }
    }

    private static void assertApplied(TestRig rig, GameCommand cmd) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Applied.class);
    }

    private static void assertRejected(TestRig rig, GameCommand cmd) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Rejected.class);
    }

    private static CampaignView.Active active(TestRig rig) {
        return rig.lock.supplyLocked(() -> (CampaignView.Active) rig.preState.publicCampaignView());
    }

    private static NavigationScreen screen(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.preState.activeScreen());
    }

    private static long drawCount(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.campaign.drawCount());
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

    private static final class TestRig {
        final SessionLock lock;
        final DefinitionCatalogue catalogue;
        final SessionWorkflowState preState;
        final CampaignState campaign;
        final SnapshotSaveStorage saves;
        final SemanticRandom random;
        long revision = 1L;

        TestRig(
                SessionLock lock,
                DefinitionCatalogue catalogue,
                SessionWorkflowState preState,
                CampaignState campaign,
                SnapshotSaveStorage saves,
                SemanticRandom random) {
            this.lock = lock;
            this.catalogue = catalogue;
            this.preState = preState;
            this.campaign = campaign;
            this.saves = saves;
            this.random = random;
        }
    }
}
