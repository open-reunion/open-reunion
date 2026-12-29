package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.BattleSide;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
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
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.SessionId;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.BodyEconomyView.EpisodeView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonisationEditorView;
import org.openreunion.session.projection.ColonisationEditorView.ColonisationSlotView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.DiplomacyView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.DiplomacyView.VisibleForeignFleetView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.GroundCombatView;
import org.openreunion.session.projection.GroundCombatView.GroundBaseView;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.GroundCombatView.GroundProjectileView;
import org.openreunion.session.projection.GroundCombatView.GroundSlotView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.MainComputerView;
import org.openreunion.session.projection.MainComputerView.MainComputerRowKind;
import org.openreunion.session.projection.MainComputerView.MainComputerRowView;
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.PersonnelView.CandidateView;
import org.openreunion.session.projection.PersonnelView.CourseSlotView;
import org.openreunion.session.projection.ReconSummaryView;
import org.openreunion.session.projection.ResearchView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatShipView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterGroupView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterSourceKind;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.session.projection.SpaceLocalView.LocalJobView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.session.projection.StarMapView;
import org.openreunion.session.projection.StarterTaskView;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.time.GameDate;

/** Pins canonical byte-for-byte Headless JSONL projection output across all economy sub-views and frozen tokens. */
class HeadlessProjectionGoldenTest {
    private static final SessionId SESSION_ID = SessionId.parse("00000000-0000-0000-0000-000000000001");

    @Test
    @DisplayName(
            "HeadlessProjectionSerialiser emits exact canonical JSONL across all sub-views and preserves frozen wire tokens")
    void serialisesRichProjectionByteForByte() {
        var json = HeadlessProjectionSerialiser.serialiseOutcome(buildRichOutcome());
        assertThat(json)
                .contains("\"reason\":\"ASSAULT_NOT_AUTHORIZED\"")
                .contains("\"activeScreen\":\"COLONIZATION\"")
                .contains("\"returnScreen\":\"COLONIZATION\"")
                .contains("\"colonizationEditor\":")
                .contains("\"facilitiesTruncated\":false")
                .contains("\"totalFacilityCount\":1")
                .doesNotContain("unavailableSection");
        assertThat(json).isEqualTo(readGolden("golden-rich.jsonl"));
    }

    @Test
    @DisplayName("HeadlessProjectionSerialiser emits exact canonical JSONL for defeat outcome and Advisor interaction")
    void serialisesDefeatAndAdvisorInteractionByteForByte() {
        var defeatEco = ColonyEconomyView.builder()
                .selectedBodyId("amnesty.p5")
                .terminalHomeLoss(true)
                .terminalOutcome(new TerminalOutcome.Defeat("home-lost"))
                .build();
        var advisorOutcome = outcomeWithEconomy(
                defeatEco,
                new ActiveInteractionView.Advisor(StaffRole.BUILDER, 2, true, 4),
                NavigationScreen.PERSONNEL);
        var advisorJson = HeadlessProjectionSerialiser.serialiseOutcome(advisorOutcome);
        assertThat(advisorJson).isEqualTo(readGolden("golden-defeat-advisor.jsonl"));
    }

    @Test
    @DisplayName("HeadlessProjectionSerialiser emits exact canonical JSONL for Space Local interaction variant")
    void serialisesSpaceLocalInteractionByteForByte() {
        var localEco = ColonyEconomyView.builder()
                .selectedBodyId("amnesty.p5")
                .diplomacy(new DiplomacyView(List.of(), List.of(), new ActiveInteractionView.SpaceLocal(true), 0))
                .build();
        var localJson = HeadlessProjectionSerialiser.serialiseOutcome(
                outcomeWithEconomy(localEco, new ActiveInteractionView.SpaceLocal(true), NavigationScreen.SPACE_LOCAL));
        assertThat(localJson).isEqualTo(readGolden("golden-space-local.jsonl"));
    }

    @Test
    @DisplayName("HeadlessProjectionSerialiser emits exact canonical JSONL for victory outcome and None interaction")
    void serialisesVictoryAndNoneInteractionByteForByte() {
        var victoryEco = ColonyEconomyView.builder()
                .selectedBodyId("sun.p3")
                .terminalOutcome(new TerminalOutcome.Victory("earth-liberated"))
                .build();
        var victoryJson = HeadlessProjectionSerialiser.serialiseOutcome(
                outcomeWithEconomy(victoryEco, new ActiveInteractionView.None(), NavigationScreen.VICTORY_ENDING));
        assertThat(victoryJson).isEqualTo(readGolden("golden-victory-none.jsonl"));
    }

    private static CommandOutcome outcomeWithEconomy(
            ColonyEconomyView baseEco, ActiveInteractionView interaction, NavigationScreen screen) {
        var d = baseEco.diplomacy();
        var eco = baseEco.toBuilder()
                .diplomacy(new DiplomacyView(
                        d.contactedFactions(), d.visibleForeignFleets(), interaction, d.activeAlienScene()))
                .build();
        var campaign = new CampaignView.Active(
                "camp-2",
                HeroId.HERO_ONE,
                new GameDate(2927, 8, 14, 1),
                0,
                new CampaignResources(1000, 1, 2, 3, 4, 5, 6, 7),
                0,
                0,
                1,
                1,
                false,
                List.of(),
                List.of(),
                new PendingNoticeView.None(),
                eco);
        var projection = new SessionProjection(
                SESSION_ID,
                9L,
                SessionHealth.HEALTHY,
                screen,
                true,
                new MediaStateProjection.NotSelected("classic", 1),
                ImprovementSelections.allOff(),
                campaign,
                new SaveRequestStatus.None(),
                List.of("returnToCommandRoom"));
        return new CommandOutcome(
                CommandStatus.APPLIED,
                RejectionReason.NONE,
                "ok",
                SESSION_ID,
                9L,
                List.of(),
                projection,
                LocalisedText.plain("ok"));
    }

    private static CommandOutcome buildRichOutcome() {
        var bodyRes = new CampaignResources(0, 10, 20, 30, 40, 50, 60, 12);
        var body = BodyEconomyView.builder("amnesty.p5", bodyRes)
                .ownedByPlayer(true)
                .founded(true)
                .foundingHoursRemaining(0)
                .population(5000)
                .growthRemainder(3)
                .hospitalRemainder(2)
                .development(4)
                .taxRate(15)
                .morale(75.5)
                .moraleTarget(80)
                .livingCapacity(10000)
                .foodCapacity(8000)
                .hospitalCapacity(6000)
                .foodShortage(false)
                .housingShortage(false)
                .hospitalShortage(false)
                .medicineShortage(true)
                .stadiumShortage(false)
                .universityShortage(false)
                .diseaseActive(true)
                .hazard(new ColonyHazardState.ActiveDisease(3))
                .lowMoraleHours(2)
                .episodes(List.of(new EpisodeView(CivilCondition.MEDICINE, 2, 1)))
                .constructionPower(120)
                .solarSatellites(3)
                .deployedDroids(1)
                .storageCapacityPerOre(20000L)
                .storageAlertArmed(true)
                .storageFullOres(UnmodifiableEnumSet.of(OreKind.DETOXIN))
                .cockpitRestrictedArea(false)
                .visibleOwnerOrdinal(1)
                .visibleOwnerDisplayName(LocalisedText.plain("Humans"))
                .alienColonyVisible(false)
                .alienMinerStationVisible(false)
                .hasAlienSurfaceOverlay(false)
                .starMapOwnerFlag(2)
                .hasZoomedVisibleBase(true)
                .visibleAlienGarrison(UnmodifiableEnumMap.of(UnitClass.TROOPER, 4))
                .satellite(new SatelliteState.TheftCooldown(7))
                .spyShips(2)
                .hasZoomedAlliedForce(true)
                .foundingPending(false)
                .build();
        var facility = new FacilityView("facility#1", "command-centre", "amnesty.p5", 1, 2, 0, 10, true, 5, 100, 1);
        var personnel = new PersonnelView(
                UnmodifiableEnumMap.of(StaffRole.PILOT, "bruce"),
                UnmodifiableEnumMap.of(StaffRole.PILOT, 12),
                UnmodifiableEnumMap.of(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 3),
                List.of(new CourseSlotView(StaffRole.BUILDER, 5, 0)),
                new ActiveCourseQuoteView.Quoted(StaffRole.FIGHTER, 0, 5000L),
                List.of(new CandidateView("bruce", StaffRole.PILOT, 2, 1000, 12, 50, true, false)),
                4);
        var spaceLocal = new SpaceLocalView(
                UnmodifiableEnumMap.of(LocalActor.PIRATE, 2),
                List.of(
                        new LocalJobView.EranMission(10, EranMissionTarget.UNDORLING),
                        new LocalJobView.BountyHunt(12),
                        new LocalJobView.PirateDeal(15, 2, true),
                        new LocalJobView.SpyAssignment(20, 3, SpyReportKind.WEAPONS)),
                new PendingOfferView.Active(LocalActor.SPY, 1, List.of(1, 2), true, 1, 42, 2, 3, 2500L, 1, 0),
                UnmodifiableEnumSet.of(SpaceLocalFlag.SPY_CONTACTED));
        var research = new ResearchView(
                "satellite",
                2,
                true,
                true,
                true,
                1,
                9,
                List.of(new ResearchProjectView("satellite", ResearchKnowledge.DEVELOPING, 40, 60, 0)));
        var manufacturing = new ManufacturingView(
                12,
                List.of(new ManufacturingEntryView("r1", "satellite", "satellite", 2, 15, 1, 500, 30, false)),
                new ActiveManufacturingEditorView.Open(
                        "r1", 0, 10, 3, 2, 500L, -500L, true, UnmodifiableEnumSet.of(OreKind.TEXON)));
        var recon =
                new ReconSummaryView(true, 5, Map.of("amnesty.p5", new SatelliteState.Spy()), Map.of("amnesty.p5", 17));
        var messages = List.of(new MessageLogEntryView(
                2927, 8, 13, 12, "MESSAGE_LINE", "amnesty.p5", "sub", LocalisedText.plain("hi"), 5));
        var fleet = PlayerFleetView.builder(
                        "f1",
                        "Trader",
                        FleetKind.TRADE,
                        FleetStatus.IN_TRANSIT,
                        new CampaignResources(0, 1, 2, 3, 4, 5, 6, 0))
                .targetBodyId("amnesty.p5.m1")
                .targetSystemId("amnesty")
                .systemStarTarget(false)
                .justPerformedHyperspaceJump(true)
                .leg1Work(10)
                .jumpWork(20)
                .leg2Work(30)
                .estimatedRemainingHours(4)
                .slots(List.of(new FleetSlotRowView(0, 0, 2, List.of(1, 0, 0, 0))))
                .cargoItems(List.of(0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
                .cargoCapacityTonnes(1000L)
                .usedCargoSpaceTonnes(250L)
                .hasFlightCapableShip(true)
                .manuallyDisbandable(true)
                .tradeRoute(new TradeRouteAssignment.Active(
                        List.of("amnesty.p5", "amnesty.p5.m1"), 1, 0, TradeRoutePhase.FLYING, 2, true))
                .build();
        var fleets = new FleetRosterView(
                true,
                List.of(true, false, true, false),
                FleetListMode.MOBILE,
                "f1",
                "",
                List.of(fleet),
                new NewFleetEditorView.Open("Escort", FleetKind.ARMY),
                new DestinationPickerView.Open("f1", NavigationScreen.COLONISATION, DestinationPickerMode.TRADE_ROUTE),
                true);
        var contacted = List.of(new ContactedFactionView(
                "jaanosian",
                LocalisedText.plain("Jaanosians"),
                FactionRelation.ALLIED,
                true,
                IntelligenceReportLevel.MILITARY));
        var foreignFleets = List.of(new VisibleForeignFleetView(
                "jaanosian", LocalisedText.plain("Jaanosian"), 2, 1, "amnesty.p7", FactionRelation.ALLIED));
        var eco = ColonyEconomyView.builder()
                .selectedBodyId("amnesty.p5")
                .treasuryCarry(99)
                .bodies(List.of(body))
                .facilities(List.of(facility))
                .personnel(personnel)
                .spaceLocal(spaceLocal)
                .homeItemStock(Map.of("satellite", 3))
                .research(research)
                .manufacturing(manufacturing)
                .recon(recon)
                .messages(messages)
                .fleets(fleets)
                .starMap(new StarMapView(
                        "amnesty", List.of("amnesty"), Map.of("amnesty", SystemKnowledge.EXPLORED), true))
                .diplomacy(new DiplomacyView(
                        contacted,
                        foreignFleets,
                        new ActiveInteractionView.AlienTalk(1, 2, List.of(3, 4), true, 12, 3),
                        2))
                .stationExpansionEnabled(true)
                .starterTasks(List.of(new StarterTaskView("amnesty.p5", true, List.of(10, 20))))
                .colonisationEditor(new ColonisationEditorView(
                        true,
                        "amnesty.p6",
                        1500L,
                        List.of(new ColonisationSlotView(1, "command-centre", 1500, true, true))))
                .mainComputer(new MainComputerView(
                        MainComputerMode.OWNED,
                        List.of(new MainComputerRowView(
                                MainComputerRowKind.OWNED_COLONY,
                                LocalisedText.plain("COL"),
                                "amnesty.p5",
                                LocalisedText.plain("New Earth"),
                                false))))
                .spaceCombat(new SpaceCombatView(
                        new PendingSpaceEncounterView(
                                true,
                                11L,
                                3,
                                "amnesty.p5",
                                "amnesty.p5",
                                "morgrul",
                                LocalisedText.plain("Morgrul"),
                                1,
                                false,
                                true,
                                2,
                                4,
                                2,
                                3,
                                1,
                                List.of(new SpaceEncounterGroupView(
                                        BattleSide.ATTACKER,
                                        SpaceEncounterSourceKind.FOREIGN_FORCE,
                                        "morgrul#1",
                                        UnitClass.HUNTER,
                                        4,
                                        10,
                                        20,
                                        true)),
                                List.of(new SpaceCombatShipView(
                                        1, BattleSide.DEFENDER, SpaceUnitType.CRUISER, 10, 20, true, 0))),
                        new SpaceCombatResultView(
                                true,
                                11L,
                                21L,
                                true,
                                false,
                                true,
                                "amnesty.p5",
                                "amnesty.p5",
                                "morgrul",
                                List.of(1, 0, 0, 0),
                                List.of(0, 2, 0, 0))))
                .groundCombat(new GroundCombatView(
                        new PendingGroundAssignmentView(
                                true,
                                12L,
                                "amnesty.p5",
                                "amnesty.p5",
                                "morgrul",
                                LocalisedText.plain("Morgrul"),
                                true,
                                List.of(new GroundSlotView(1, GroundUnitType.TROOPER, 5, 10)),
                                List.of(5, 0, 0, 0),
                                List.of(new GroundSlotView(1, GroundUnitType.BATTLE_TANK, 2, 26))),
                        new PendingGroundEncounterView(
                                true,
                                12L,
                                "amnesty.p5",
                                "amnesty.p5",
                                "morgrul",
                                LocalisedText.plain("Morgrul"),
                                true,
                                false,
                                1,
                                1,
                                true,
                                List.of(new GroundUnitView(
                                        BattleSide.ATTACKER,
                                        1,
                                        GroundUnitType.TROOPER,
                                        5,
                                        100,
                                        2,
                                        3,
                                        CardinalDirection.EAST,
                                        1,
                                        GroundUnitMode.ATTACK,
                                        4,
                                        5,
                                        1,
                                        2,
                                        1,
                                        GroundCombatEffect.TROOPER_FIRE,
                                        3,
                                        1,
                                        true,
                                        10)),
                                List.of(new GroundBaseView(BattleSide.DEFENDER, 21, 14, 4, true)),
                                List.of(new GroundProjectileView(
                                        BattleSide.ATTACKER, 1, 2, 5, 6, 2, 4, ProjectileHeading.NORTHEAST, 8)),
                                List.of(0, 1, 0, 0)),
                        new GroundCombatResultView(
                                true,
                                12L,
                                22L,
                                true,
                                true,
                                false,
                                "amnesty.p5",
                                "amnesty.p5",
                                "morgrul",
                                List.of(1, 0, 0, 0),
                                List.of(0, 0, 1, 0))))
                .build();
        var campaign = new CampaignView.Active(
                "camp-1",
                HeroId.HERO_TWO,
                new GameDate(2927, 8, 13, 23),
                1,
                new CampaignResources(120000L, 2, 3, 5, 7, 11, 13, 12),
                1,
                4,
                10,
                2,
                true,
                List.of(new KnownBodyView("amnesty.p5", "amnesty", "New Earth", true, 100, true, true)),
                List.of(new LocalForceView(
                        "lf1",
                        "amnesty.p5",
                        "Home",
                        100,
                        UnmodifiableEnumMap.of(UnitClass.TROOPER, 5),
                        UnmodifiableEnumMap.of(UnitClass.TROOPER, List.of(1, 0, 0, 0)),
                        List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))),
                new PendingNoticeView.CampaignAlert(
                        "n1", "TEST_ALERT", "morgrul", "amnesty.p5", LocalisedText.plain("alert")),
                eco);
        var projection = new SessionProjection(
                SESSION_ID,
                42L,
                SessionHealth.HEALTHY,
                NavigationScreen.COLONISATION,
                true,
                new MediaStateProjection.Admitted("classic", 1, "floppy", Map.of("a", "b"), 3, true),
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                campaign,
                new SaveRequestStatus.Deferred("req-1", 1, 42L, "pending-notice"),
                List.of("confirmColonization"));
        return new CommandOutcome(
                CommandStatus.REJECTED,
                RejectionReason.ASSAULT_NOT_AUTHORISED,
                "blocked",
                SESSION_ID,
                42L,
                List.of("amnesty.p5"),
                projection,
                LocalisedText.plain("blocked"));
    }

    private static String readGolden(String name) {
        try (var stream = HeadlessProjectionGoldenTest.class.getResourceAsStream(name)) {
            if (stream == null) {
                throw new IllegalStateException("Missing golden fixture: " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read golden fixture: " + name, ex);
        }
    }
}
