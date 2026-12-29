package org.openreunion.session.projection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.BattleSide;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.OreKind;
import org.openreunion.model.ProjectileHeading;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SpaceUnitType;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.session.projection.BodyEconomyView.EpisodeView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.GroundCombatView.GroundBaseView;
import org.openreunion.session.projection.GroundCombatView.GroundProjectileView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.PersonnelView.CandidateView;
import org.openreunion.session.projection.PersonnelView.CourseSlotView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatShipView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterGroupView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterSourceKind;
import org.openreunion.session.projection.SpaceLocalView.LocalJobView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;

class ProjectionVocabularyTest {

    @Test
    @DisplayName("FleetListMode, DestinationPickerMode, and MainComputerMode expose expected projection domain values")
    void projectionModeEnumsExposeExpectedValues() {
        assertThat(FleetListMode.values()).containsExactly(FleetListMode.MOBILE, FleetListMode.LOCAL);
        assertThat(DestinationPickerMode.values())
                .containsExactly(DestinationPickerMode.MANUAL, DestinationPickerMode.TRADE_ROUTE);
        assertThat(MainComputerMode.values())
                .containsExactly(MainComputerMode.OWNED, MainComputerMode.USEFUL, MainComputerMode.ALIEN);
    }

    @Test
    @DisplayName("FleetRosterView and nested records enforce non-null enum components, defaults, and defensive copies")
    void fleetRosterViewValidationAndDefaults() {
        var zeroOres = new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0);
        assertThatNullPointerException()
                .isThrownBy(() -> new FleetRosterView(
                        true,
                        List.of(true, false, false, false),
                        null,
                        "",
                        "",
                        List.of(),
                        new NewFleetEditorView.None(),
                        new DestinationPickerView.None(),
                        false));
        assertThatNullPointerException()
                .isThrownBy(() -> PlayerFleetView.builder("1", "Alpha", null, FleetStatus.DOCKED, zeroOres)
                        .targetBodyId("amnesty.p5")
                        .leg1Work(0)
                        .jumpWork(0)
                        .leg2Work(0)
                        .estimatedRemainingHours(0)
                        .slots(List.of())
                        .cargoItems(List.of())
                        .cargoCapacityTonnes(0L)
                        .usedCargoSpaceTonnes(0L)
                        .hasFlightCapableShip(true)
                        .manuallyDisbandable(false)
                        .build());
        assertThatNullPointerException()
                .isThrownBy(() -> PlayerFleetView.builder("1", "Alpha", FleetKind.ARMY, null, zeroOres)
                        .targetBodyId("amnesty.p5")
                        .leg1Work(0)
                        .jumpWork(0)
                        .leg2Work(0)
                        .estimatedRemainingHours(0)
                        .slots(List.of())
                        .cargoItems(List.of())
                        .cargoCapacityTonnes(0L)
                        .usedCargoSpaceTonnes(0L)
                        .hasFlightCapableShip(true)
                        .manuallyDisbandable(false)
                        .build());
        assertThatNullPointerException().isThrownBy(() -> new NewFleetEditorView.Open("Alpha", null));
        assertThatNullPointerException()
                .isThrownBy(() -> new DestinationPickerView.Open("1", null, DestinationPickerMode.MANUAL));
        assertThatNullPointerException()
                .isThrownBy(() -> new DestinationPickerView.Open("1", NavigationScreen.FLEET_CONTROL, null));
        assertThat(new DestinationPickerView.Open("1", NavigationScreen.FLEET_CONTROL).mode())
                .isEqualTo(DestinationPickerMode.MANUAL);

        var stops = new ArrayList<>(List.of("amnesty.p5", "amnesty.p5.m1"));
        var route = new TradeRouteAssignment.Active(stops, 1, 1, TradeRoutePhase.FLYING, 0, true);
        stops.add("phoenix.p2");
        assertThat(route.stopBodyIds()).containsExactly("amnesty.p5", "amnesty.p5.m1");
        assertThatNullPointerException()
                .isThrownBy(() ->
                        new TradeRouteAssignment.Active(List.of("amnesty.p5", "amnesty.p5.m1"), 1, 1, null, 0, true));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TradeRouteAssignment.Active(
                        List.of("amnesty.p5", " "), 1, 1, TradeRoutePhase.FLYING, 0, true));
    }

    @Test
    @DisplayName("MainComputerView, SpaceEncounterGroupView, and SpaceCombatShipView reject null enum components")
    void spaceAndMainComputerViewValidation() {
        assertThatNullPointerException().isThrownBy(() -> new MainComputerView(null, List.of()));
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceEncounterGroupView(
                        null,
                        SpaceEncounterSourceKind.FOREIGN_FORCE,
                        "morgrul#1",
                        UnitClass.HUNTER,
                        1,
                        10,
                        100,
                        false));
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceEncounterGroupView(
                        BattleSide.ATTACKER, null, "morgrul#1", UnitClass.HUNTER, 1, 10, 100, false));
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceEncounterGroupView(
                        BattleSide.ATTACKER,
                        SpaceEncounterSourceKind.FOREIGN_FORCE,
                        "morgrul#1",
                        null,
                        1,
                        10,
                        100,
                        false));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SpaceEncounterGroupView(
                        BattleSide.ATTACKER,
                        SpaceEncounterSourceKind.FOREIGN_FORCE,
                        "morgrul#1",
                        UnitClass.TROOPER,
                        1,
                        10,
                        100,
                        false));
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceCombatShipView(1, null, SpaceUnitType.HUNTER, 10, 20, true, 0));
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceCombatShipView(1, BattleSide.DEFENDER, null, 10, 20, true, 0));
    }

    @Test
    @DisplayName(
            "PersonnelView and SpaceLocalView accept empty maps, copy into unmodifiable enum maps, and reject null keys or values")
    void personnelAndSpaceLocalEnumMapSafety() {
        var emptyPersonnel = new PersonnelView(
                Map.of(), Map.of(), Map.of(), List.of(), new ActiveCourseQuoteView.None(), List.of(), 0);
        assertThat(emptyPersonnel.appointments()).isEmpty();
        assertThat(emptyPersonnel.experience()).isEmpty();
        assertThat(emptyPersonnel.appointments()).isUnmodifiable();

        var nullKeyAppointments = new HashMap<StaffRole, String>();
        nullKeyAppointments.put(null, "bruce-jordan");
        assertThatNullPointerException()
                .isThrownBy(() -> new PersonnelView(
                        nullKeyAppointments,
                        Map.of(),
                        Map.of(),
                        List.of(),
                        new ActiveCourseQuoteView.None(),
                        List.of(),
                        0));

        var nullValAppointments = new HashMap<StaffRole, String>();
        nullValAppointments.put(StaffRole.PILOT, null);
        assertThatNullPointerException()
                .isThrownBy(() -> new PersonnelView(
                        nullValAppointments,
                        Map.of(),
                        Map.of(),
                        List.of(),
                        new ActiveCourseQuoteView.None(),
                        List.of(),
                        0));

        var nullKeyExp = new HashMap<StaffRole, Integer>();
        nullKeyExp.put(null, 10);
        assertThatNullPointerException()
                .isThrownBy(() -> new PersonnelView(
                        Map.of(), nullKeyExp, Map.of(), List.of(), new ActiveCourseQuoteView.None(), List.of(), 0));

        var nullValExp = new HashMap<StaffRole, Integer>();
        nullValExp.put(StaffRole.PILOT, null);
        assertThatNullPointerException()
                .isThrownBy(() -> new PersonnelView(
                        Map.of(), nullValExp, Map.of(), List.of(), new ActiveCourseQuoteView.None(), List.of(), 0));

        var mutableAppointments = new HashMap<StaffRole, String>();
        mutableAppointments.put(StaffRole.FIGHTER, "mach");
        mutableAppointments.put(StaffRole.PILOT, "bruce-jordan");
        var copiedPersonnel = new PersonnelView(
                mutableAppointments,
                Map.of(StaffRole.PILOT, 10),
                Map.of(),
                List.of(),
                new ActiveCourseQuoteView.None(),
                List.of(),
                0);
        mutableAppointments.put(StaffRole.BUILDER, "arwen-nielson");
        assertThat(copiedPersonnel.appointments().keySet()).containsExactly(StaffRole.PILOT, StaffRole.FIGHTER);

        var emptySpaceLocal = new SpaceLocalView(
                Map.of(), List.of(), new PendingOfferView.None(), UnmodifiableEnumSet.empty(SpaceLocalFlag.class));
        assertThat(emptySpaceLocal.availability()).isEmpty();
        assertThat(emptySpaceLocal.availability()).isUnmodifiable();

        var nullKeyAvail = new HashMap<LocalActor, Integer>();
        nullKeyAvail.put(null, 1);
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceLocalView(
                        nullKeyAvail,
                        List.of(),
                        new PendingOfferView.None(),
                        UnmodifiableEnumSet.empty(SpaceLocalFlag.class)));

        var nullValAvail = new HashMap<LocalActor, Integer>();
        nullValAvail.put(LocalActor.ERAN, null);
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceLocalView(
                        nullValAvail,
                        List.of(),
                        new PendingOfferView.None(),
                        UnmodifiableEnumSet.empty(SpaceLocalFlag.class)));
    }

    @Test
    @DisplayName("Colony, personnel, space-local, research, politics, and notice views reject null enum components")
    void campaignVocabularyRecordsRejectNullEnums() {
        assertThatNullPointerException().isThrownBy(() -> new EpisodeView(null, 1, 0));
        assertThatNullPointerException().isThrownBy(() -> new CourseSlotView(null, 10, 0));
        assertThatNullPointerException().isThrownBy(() -> new ActiveCourseQuoteView.Quoted(null, 0, 100L));
        assertThatNullPointerException()
                .isThrownBy(() -> new CandidateView("bruce-jordan", null, 1, 1000, 10, 30, false, false));
        assertThatNullPointerException().isThrownBy(() -> new ActiveInteractionView.Advisor(null, 1, false, 0));
        assertThatNullPointerException().isThrownBy(() -> new LocalJobView.EranMission(5, null));
        assertThatNullPointerException().isThrownBy(() -> new LocalJobView.SpyAssignment(5, 3, null));
        assertThatNullPointerException()
                .isThrownBy(() -> new PendingOfferView.Active(null, 1, List.of(), false, 0, 0, 0, 0, 0L, 0, 0));
        assertThatNullPointerException().isThrownBy(() -> new ResearchProjectView("satellite", null, 0, 100, 0));
        assertThatNullPointerException()
                .isThrownBy(() -> new ContactedFactionView(
                        "kall", new LocalisedText.Plain("Kall"), FactionRelation.HOSTILE, true, null));
        assertThatNullPointerException().isThrownBy(() -> new PendingNoticeView.CourseCompleted("n1", null));
        assertThatNullPointerException()
                .isThrownBy(() -> new PendingNoticeView.DiscoveryPrompt("n1", "amnesty.p7", null, "Jade"));
        assertThat(new EpisodeView(CivilCondition.FOOD, 1, 0).condition()).isEqualTo(CivilCondition.FOOD);
        assertThat(new ResearchProjectView("satellite", ResearchKnowledge.DONE, 0, 100, 0).knowledge())
                .isEqualTo(ResearchKnowledge.DONE);
        assertThat(new ContactedFactionView(
                                "kall",
                                new LocalisedText.Plain("Kall"),
                                FactionRelation.HOSTILE,
                                true,
                                IntelligenceReportLevel.MILITARY)
                        .intelligenceReportLevel())
                .isEqualTo(IntelligenceReportLevel.MILITARY);
        assertThat(new PendingNoticeView.DiscoveryPrompt("n1", "amnesty.p7", DiscoveryRoute.OBSERVATORY, "Jade")
                        .route())
                .isEqualTo(DiscoveryRoute.OBSERVATORY);
    }

    @Test
    @DisplayName(
            "LocalForceView, BodyEconomyView, ActiveManufacturingEditorView.Open, and PersonnelView.developerSkills enforce empty-safe unmodifiable enum collections and reject nulls")
    void taxonomyEnumCollectionsSafetyAndDefensiveCopying() {
        var zeroOres = new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0);

        var emptyForce =
                new LocalForceView("lf-1", "amnesty.p5", "Home", 10, Map.of(), Map.of(), LocalForceView.ZERO_ITEMS);
        assertThat(emptyForce.units()).isEmpty();
        assertThat(emptyForce.weapons()).isEmpty();
        assertThat(emptyForce.units()).isUnmodifiable();
        assertThat(emptyForce.weapons()).isUnmodifiable();

        var mutableUnits = new HashMap<UnitClass, Integer>();
        mutableUnits.put(UnitClass.TROOPER, 3);
        mutableUnits.put(UnitClass.HUNTER, 2);
        var mutableWeapons = new HashMap<UnitClass, List<Integer>>();
        var trooperWeapons = new ArrayList<>(List.of(1, 0, 0, 0));
        mutableWeapons.put(UnitClass.TROOPER, trooperWeapons);
        var copiedForce = new LocalForceView(
                "lf-1", "amnesty.p5", "Home", 10, mutableUnits, mutableWeapons, LocalForceView.ZERO_ITEMS);
        mutableUnits.put(UnitClass.CRUISER, 9);
        trooperWeapons.set(0, 99);
        assertThat(copiedForce.units().keySet()).containsExactly(UnitClass.HUNTER, UnitClass.TROOPER);
        assertThat(copiedForce.weapons().get(UnitClass.TROOPER)).containsExactly(1, 0, 0, 0);

        var nullKeyUnits = new HashMap<UnitClass, Integer>();
        nullKeyUnits.put(null, 1);
        assertThatNullPointerException()
                .isThrownBy(() -> new LocalForceView(
                        "lf-1", "amnesty.p5", "Home", 10, nullKeyUnits, Map.of(), LocalForceView.ZERO_ITEMS));
        var nullValUnits = new HashMap<UnitClass, Integer>();
        nullValUnits.put(UnitClass.TROOPER, null);
        assertThatNullPointerException()
                .isThrownBy(() -> new LocalForceView(
                        "lf-1", "amnesty.p5", "Home", 10, nullValUnits, Map.of(), LocalForceView.ZERO_ITEMS));
        var nullKeyWeapons = new HashMap<UnitClass, List<Integer>>();
        nullKeyWeapons.put(null, List.of(0, 0, 0, 0));
        assertThatNullPointerException()
                .isThrownBy(() -> new LocalForceView(
                        "lf-1", "amnesty.p5", "Home", 10, Map.of(), nullKeyWeapons, LocalForceView.ZERO_ITEMS));
        var nullListWeapons = new HashMap<UnitClass, List<Integer>>();
        nullListWeapons.put(UnitClass.TROOPER, null);
        assertThatNullPointerException()
                .isThrownBy(() -> new LocalForceView(
                        "lf-1", "amnesty.p5", "Home", 10, Map.of(), nullListWeapons, LocalForceView.ZERO_ITEMS));
        var nullElementWeapons = new HashMap<UnitClass, List<Integer>>();
        var badList = new ArrayList<Integer>();
        badList.add(null);
        nullElementWeapons.put(UnitClass.TROOPER, badList);
        assertThatNullPointerException()
                .isThrownBy(() -> new LocalForceView(
                        "lf-1", "amnesty.p5", "Home", 10, Map.of(), nullElementWeapons, LocalForceView.ZERO_ITEMS));

        var mutableFullOres = new HashSet<OreKind>();
        mutableFullOres.add(OreKind.TEXON);
        mutableFullOres.add(OreKind.ENERGON);
        var mutableGarrison = new HashMap<UnitClass, Integer>();
        mutableGarrison.put(UnitClass.TROOPER, 5);
        mutableGarrison.put(UnitClass.HUNTER, 4);
        var body = new BodyEconomyView(
                "amnesty.p5",
                true,
                true,
                0,
                1000,
                0,
                0,
                1,
                10,
                50.0,
                50,
                1000,
                1000,
                1000,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                ColonyHazardState.NONE,
                0,
                List.of(),
                10,
                0,
                0,
                zeroOres,
                10_000L,
                true,
                mutableFullOres,
                false,
                1,
                new LocalisedText.Plain("Player"),
                false,
                false,
                false,
                1,
                false,
                mutableGarrison,
                SatelliteState.NONE,
                0,
                false,
                false);
        mutableFullOres.add(OreKind.DETOXIN);
        mutableGarrison.put(UnitClass.CRUISER, 1);
        assertThat(body.storageFullOres()).containsExactly(OreKind.ENERGON, OreKind.TEXON);
        assertThat(body.storageFullOres()).isUnmodifiable();
        assertThat(body.visibleAlienGarrison().keySet()).containsExactly(UnitClass.HUNTER, UnitClass.TROOPER);
        assertThat(body.visibleAlienGarrison()).isUnmodifiable();

        var nullOreSet = new HashSet<OreKind>();
        nullOreSet.add(null);
        assertThatNullPointerException()
                .isThrownBy(() ->
                        new ActiveManufacturingEditorView.Open("hunter", 0, 5, 1, 0, 100L, 100L, false, nullOreSet));
        assertThat(new ActiveManufacturingEditorView.Open("hunter", 0, 5, 1, 0, 100L, 100L, false, Set.of())
                        .shortOresOnLastAdjust())
                .isEmpty();

        var nullKeySkills = new HashMap<ResearchDiscipline, Integer>();
        nullKeySkills.put(null, 2);
        assertThatNullPointerException()
                .isThrownBy(() -> new PersonnelView(
                        Map.of(), Map.of(), nullKeySkills, List.of(), new ActiveCourseQuoteView.None(), List.of(), 0));
        var nullValSkills = new HashMap<ResearchDiscipline, Integer>();
        nullValSkills.put(ResearchDiscipline.PHYSICS, null);
        assertThatNullPointerException()
                .isThrownBy(() -> new PersonnelView(
                        Map.of(), Map.of(), nullValSkills, List.of(), new ActiveCourseQuoteView.None(), List.of(), 0));

        var mutableSkills = new HashMap<ResearchDiscipline, Integer>();
        mutableSkills.put(ResearchDiscipline.ELECTRONICS, 4);
        mutableSkills.put(ResearchDiscipline.MATHEMATICS, 3);
        var devPersonnel = new PersonnelView(
                Map.of(), Map.of(), mutableSkills, List.of(), new ActiveCourseQuoteView.None(), List.of(), 0);
        mutableSkills.put(ResearchDiscipline.PHYSICS, 9);
        assertThat(devPersonnel.developerSkills().keySet())
                .containsExactly(ResearchDiscipline.MATHEMATICS, ResearchDiscipline.ELECTRONICS);
        assertThat(devPersonnel.developerSkills()).isUnmodifiable();
    }

    @Test
    @DisplayName(
            "GroundBaseView, GroundUnitView, and GroundProjectileView reject null BattleSide and CardinalDirection")
    void groundCombatViewsRejectNullSideAndDirection() {
        assertThatNullPointerException().isThrownBy(() -> new GroundBaseView(null, 21, 0, 4, false));
        assertThatNullPointerException()
                .isThrownBy(() -> new GroundProjectileView(null, 0, 0, 10, 10, 1, 2, ProjectileHeading.SOUTH, 10));
        assertThatNullPointerException()
                .isThrownBy(() -> new GroundProjectileView(BattleSide.ATTACKER, 0, 0, 10, 10, 1, 2, null, 10));
        assertThatNullPointerException()
                .isThrownBy(() -> new GroundUnitView(
                        null,
                        1,
                        GroundUnitType.TROOPER,
                        1,
                        100,
                        0,
                        0,
                        CardinalDirection.EAST,
                        0,
                        GroundUnitMode.HOLD,
                        0,
                        0,
                        0,
                        0,
                        0,
                        GroundCombatEffect.NONE,
                        0,
                        0,
                        false,
                        2));
        assertThatNullPointerException()
                .isThrownBy(() -> new GroundUnitView(
                        BattleSide.ATTACKER,
                        1,
                        GroundUnitType.TROOPER,
                        1,
                        100,
                        0,
                        0,
                        null,
                        0,
                        GroundUnitMode.HOLD,
                        0,
                        0,
                        0,
                        0,
                        0,
                        GroundCombatEffect.NONE,
                        0,
                        0,
                        false,
                        2));
        assertThatNullPointerException()
                .isThrownBy(() -> new GroundUnitView(
                        BattleSide.ATTACKER,
                        1,
                        GroundUnitType.TROOPER,
                        1,
                        100,
                        0,
                        0,
                        CardinalDirection.EAST,
                        0,
                        GroundUnitMode.HOLD,
                        0,
                        0,
                        0,
                        0,
                        0,
                        null,
                        0,
                        0,
                        false,
                        2));
    }

    @Test
    @DisplayName(
            "ColonyEconomyView, BodyEconomyView, and PlayerFleetView builders round-trip, default empty values, and enforce invariants")
    void projectionBuildersRoundTripAndEnforceInvariants() {
        var empty = ColonyEconomyView.empty();
        assertThat(ColonyEconomyView.builder().build()).isEqualTo(empty);
        assertThat(empty.starMap().knownSystemIds()).containsExactly("amnesty");
        assertThat(empty.starMap().systemKnowledge()).containsEntry("amnesty", SystemKnowledge.EXPLORED);
        assertThat(empty.starMap()).isEqualTo(StarMapView.empty());
        assertThat(empty.diplomacy()).isEqualTo(DiplomacyView.empty());
        assertThat(empty.spaceCombat()).isEqualTo(SpaceCombatView.inactive());
        assertThat(empty.groundCombat()).isEqualTo(GroundCombatView.inactive());
        assertThat(empty.personnel()).isEqualTo(PersonnelView.empty());
        assertThat(empty.spaceLocal()).isEqualTo(SpaceLocalView.empty());
        assertThatThrownBy(() -> new DiplomacyView(List.of(), List.of(), new ActiveInteractionView.None(), -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatNullPointerException().isThrownBy(() -> new StarMapView(null, List.of(), Map.of(), false));
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceCombatView(null, SpaceCombatView.SpaceCombatResultView.inactive()));
        assertThatNullPointerException()
                .isThrownBy(() -> new GroundCombatView(
                        GroundCombatView.PendingGroundAssignmentView.inactive(),
                        null,
                        GroundCombatView.GroundCombatResultView.inactive()));
        assertThat(empty.toBuilder().treasuryCarry(12).build().treasuryCarry()).isEqualTo(12);
        assertThat(empty.toBuilder().build()).isEqualTo(empty);
        assertThatThrownBy(
                        () -> ColonyEconomyView.builder().terminalHomeLoss(true).build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("TerminalOutcome.Defeat");
        assertThatNullPointerException()
                .isThrownBy(() -> ColonyEconomyView.builder().selectedBodyId(null));

        var zeroOres = new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0);
        var body = BodyEconomyView.builder("amnesty.p5", zeroOres)
                .ownedByPlayer(true)
                .founded(true)
                .population(5_000)
                .build();
        assertThat(body.toBuilder().build()).isEqualTo(body);
        assertThat(body.storageFullOres()).isEmpty();
        assertThat(body.visibleAlienGarrison()).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> BodyEconomyView.builder("amnesty.p5", null));

        var fleet = FleetRosterView.PlayerFleetView.builder("f1", "Alpha", FleetKind.ARMY, FleetStatus.DOCKED, zeroOres)
                .build();
        assertThat(fleet.toBuilder().build()).isEqualTo(fleet);
        assertThat(fleet.cargoItems()).hasSize(13).containsOnly(0);
        assertThat(fleet.tradeRoute()).isEqualTo(FleetRosterView.TradeRouteAssignment.NONE);
        assertThatNullPointerException().isThrownBy(() -> fleet.toBuilder().targetBodyId(null));
    }
}
