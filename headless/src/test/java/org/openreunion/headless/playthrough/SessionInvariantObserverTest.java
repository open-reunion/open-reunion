package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.LiberationPolicyConfig;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.BattleSide;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.SessionId;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.GroundCombatView;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.PersonnelView.CourseSlotView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterGroupView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterSourceKind;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Phase;

class SessionInvariantObserverTest {
    private static final long WAVE_1_DEFEAT_SEED = 2219165490L;

    @Test
    @DisplayName(
            "MeteorDestructive pending notice allows morale in [-10.0, 69.0] while rejecting -10.5 and settled negative morale -0.5")
    void meteorDestructiveAllowsNegativeTenWithoutFalsePositive() {
        var obs = new SessionInvariantObserver();
        SessionProjection before = projection(10, 50.0, 10_000, new PendingNoticeView.None(), 100L);
        SessionProjection meteorOk = projection(
                11,
                -9.5,
                10_000,
                new PendingNoticeView.CivilNotice("n1", "amnesty.p5", "METEOR_DESTRUCTIVE", LocalisedText.NONE, false),
                100L);
        obs.onCommandExecuted(new GameCommand.AdvanceOpportunity(Phase.WAITING), before, applied(meteorOk), false);
        assertThat(obs.isClean())
                .as("morale=-9.5 during METEOR_DESTRUCTIVE must pass")
                .isTrue();
        assertThat(obs.verifiedInvariants()).contains("CIVIL_METEOR_MORALE_BOUNDS");

        SessionProjection meteorTooLow = projection(
                12,
                -10.5,
                10_000,
                new PendingNoticeView.CivilNotice("n2", "amnesty.p5", "METEOR_DESTRUCTIVE", LocalisedText.NONE, false),
                100L);
        obs.onCommandExecuted(
                new GameCommand.AdvanceOpportunity(Phase.WAITING), meteorOk, applied(meteorTooLow), false);
        assertThat(obs.violations())
                .extracting(SessionInvariantObserver.InvariantViolation::invariantId)
                .containsExactly("CIVIL_METEOR_MORALE_BOUNDS");

        var settledObs = new SessionInvariantObserver();
        SessionProjection settledNeg = projection(11, -0.5, 10_000, new PendingNoticeView.None(), 100L);
        settledObs.onCommandExecuted(
                new GameCommand.AdvanceOpportunity(Phase.WAITING), before, applied(settledNeg), false);
        assertThat(settledObs.violations())
                .extracting(SessionInvariantObserver.InvariantViolation::invariantId)
                .containsExactly("CIVIL_MORALE_BOUNDS");
    }

    @Test
    @DisplayName(
            "Founded colony with zero population fails when settled, while remaining allowed during pending civil collapse notice")
    void foundedZeroPopCheckedOnlyAfterCivilNoticeSettlement() {
        var obs = new SessionInvariantObserver();
        SessionProjection before = projection(10, 20.0, 1_000, new PendingNoticeView.None(), 100L);
        SessionProjection pendingCollapse = projection(
                11,
                5.0,
                0,
                new PendingNoticeView.CivilNotice("c1", "amnesty.p5", "COLLAPSE", LocalisedText.NONE, false),
                100L);
        obs.onCommandExecuted(
                new GameCommand.AdvanceOpportunity(Phase.WAITING), before, applied(pendingCollapse), false);
        assertThat(obs.isClean()).isTrue();

        SessionProjection settledZeroPop = projection(12, 5.0, 0, new PendingNoticeView.None(), 100L);
        obs.onCommandExecuted(
                new GameCommand.AdvanceOpportunity(Phase.WAITING), before, applied(settledZeroPop), false);
        assertThat(obs.violations())
                .extracting(SessionInvariantObserver.InvariantViolation::invariantId)
                .containsExactly("CIVIL_FOUNDED_POSITIVE_POP");
    }

    @Test
    @DisplayName(
            "Space combat conservation passes on exact playerLosses delta and detects mismatched strategic ship loss")
    void spaceCombatConservationDetectsTamperedDelta() {
        var obs = new SessionInvariantObserver();
        PlayerFleetView preFleet = PlayerFleetView.builder(
                        "f1",
                        "Vanguard",
                        FleetKind.ARMY,
                        FleetStatus.ORBITING,
                        new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0))
                .targetBodyId("amnesty.p5")
                .slots(List.of(new FleetSlotRowView(0, 0, 10, List.of(20, 0, 0, 0))))
                .build();
        SessionProjection pre =
                projectionWithFleet(100, NavigationScreen.STAR_MAP, preFleet, SpaceCombatView.inactive());
        var enc = new PendingSpaceEncounterView(
                true,
                7L,
                0,
                "amnesty.p5",
                "amnesty.p5",
                "morgrul",
                LocalisedText.NONE,
                1,
                false,
                false,
                1,
                5,
                10,
                5,
                10,
                List.of(
                        new SpaceEncounterGroupView(
                                BattleSide.DEFENDER,
                                SpaceEncounterSourceKind.PLAYER_MOBILE_FLEET,
                                "f1",
                                UnitClass.HUNTER,
                                10,
                                1,
                                1,
                                false),
                        new SpaceEncounterGroupView(
                                BattleSide.ATTACKER,
                                SpaceEncounterSourceKind.FOREIGN_FORCE,
                                "hostile-1",
                                UnitClass.HUNTER,
                                5,
                                1,
                                1,
                                true)),
                List.of());
        SessionProjection inCombat = projectionWithFleet(
                100,
                NavigationScreen.SPACE_COMBAT,
                preFleet,
                new SpaceCombatView(enc, SpaceCombatResultView.inactive()));
        obs.onCommandExecuted(new GameCommand.AdvanceOpportunity(Phase.WAITING), pre, applied(inCombat), false);

        PlayerFleetView postFleetExact = preFleet.toBuilder()
                .slots(List.of(new FleetSlotRowView(0, 0, 7, List.of(14, 0, 0, 0))))
                .build();
        var resultExact = new SpaceCombatResultView(
                true,
                7L,
                1L,
                true,
                false,
                false,
                "amnesty.p5",
                "amnesty.p5",
                "morgrul",
                List.of(3, 0, 0, 0),
                List.of(5, 0, 0, 0));
        SessionProjection exactProj = projectionWithFleet(
                100,
                NavigationScreen.SPACE_COMBAT_RESULT,
                postFleetExact,
                new SpaceCombatView(PendingSpaceEncounterView.inactive(), resultExact));
        obs.onCommandExecuted(new GameCommand.StepSpaceCombat(1), inCombat, applied(exactProj), false);
        assertThat(obs.isClean()).isTrue();
        assertThat(obs.verifiedInvariants()).contains("SPACE_COMBAT_CONSERVATION");

        // Tampered strategic count: 4 ships lost strategically while playerLosses reports 3.
        var badObs = new SessionInvariantObserver();
        badObs.onCommandExecuted(new GameCommand.AdvanceOpportunity(Phase.WAITING), pre, applied(inCombat), false);
        PlayerFleetView postFleetWrong = preFleet.toBuilder()
                .slots(List.of(new FleetSlotRowView(0, 0, 6, List.of(12, 0, 0, 0))))
                .build();
        SessionProjection badProj = projectionWithFleet(
                100,
                NavigationScreen.SPACE_COMBAT_RESULT,
                postFleetWrong,
                new SpaceCombatView(PendingSpaceEncounterView.inactive(), resultExact));
        badObs.onCommandExecuted(new GameCommand.StepSpaceCombat(1), inCombat, applied(badProj), false);
        assertThat(badObs.violations())
                .extracting(SessionInvariantObserver.InvariantViolation::invariantId)
                .containsExactly("SPACE_COMBAT_CONSERVATION");
    }

    @Test
    @DisplayName(
            "Direct-to-GROUND_COMBAT defensive battle reads defender/attacker unit lists accurately and verifies ground conservation")
    void directGroundCombatDefensiveConservationWithoutAssignmentScreen() {
        var obs = new SessionInvariantObserver();
        var preHomeForce = new LocalForceView(
                "local-home",
                "amnesty.p5",
                "Home",
                10,
                UnmodifiableEnumMap.of(UnitClass.TROOPER, 8),
                UnmodifiableEnumMap.empty(UnitClass.class),
                LocalForceView.ZERO_ITEMS);
        SessionProjection base = projection(120, 50.0, 10_000, new PendingNoticeView.None(), 1_000L);
        SessionProjection before =
                withLocalForces(base, NavigationScreen.STAR_MAP, List.of(preHomeForce), GroundCombatView.inactive());

        var defenderUnit = new GroundUnitView(
                BattleSide.DEFENDER,
                1,
                GroundUnitType.TROOPER,
                8,
                10,
                1,
                1,
                CardinalDirection.NORTH,
                0,
                GroundUnitMode.HOLD,
                1,
                1,
                0,
                0,
                0,
                GroundCombatEffect.NONE,
                0,
                0,
                false,
                10);
        var attackerUnit = new GroundUnitView(
                BattleSide.ATTACKER,
                1,
                GroundUnitType.TROOPER,
                5,
                10,
                2,
                2,
                CardinalDirection.SOUTH,
                0,
                GroundUnitMode.HOLD,
                2,
                2,
                0,
                0,
                0,
                GroundCombatEffect.NONE,
                0,
                0,
                false,
                10);
        var enc = new PendingGroundEncounterView(
                true,
                9L,
                "amnesty.p5",
                "amnesty.p5",
                "morgrul",
                LocalisedText.NONE,
                false,
                false,
                1,
                0,
                true,
                List.of(defenderUnit, attackerUnit),
                List.of(),
                List.of(),
                List.of(0, 0, 0, 0));
        SessionProjection inGround = withLocalForces(
                base,
                NavigationScreen.GROUND_COMBAT,
                List.of(preHomeForce),
                new GroundCombatView(PendingGroundAssignmentView.inactive(), enc, GroundCombatResultView.inactive()));
        obs.onCommandExecuted(new GameCommand.AdvanceOpportunity(Phase.WAITING), before, applied(inGround), false);

        var postHomeForce = new LocalForceView(
                "local-home",
                "amnesty.p5",
                "Home",
                10,
                UnmodifiableEnumMap.of(UnitClass.TROOPER, 5),
                UnmodifiableEnumMap.empty(UnitClass.class),
                LocalForceView.ZERO_ITEMS);
        var result = new GroundCombatResultView(
                true,
                9L,
                1L,
                false,
                true,
                false,
                "amnesty.p5",
                "amnesty.p5",
                "morgrul",
                List.of(3, 0, 0, 0),
                List.of(5, 0, 0, 0));
        SessionProjection resultProj = withLocalForces(
                base,
                NavigationScreen.GROUND_COMBAT_RESULT,
                List.of(postHomeForce),
                new GroundCombatView(
                        PendingGroundAssignmentView.inactive(), PendingGroundEncounterView.inactive(), result));
        obs.onCommandExecuted(new GameCommand.StepGroundCombat(1), inGround, applied(resultProj), false);

        assertThat(obs.isClean()).as("Violations: %s", obs.violations()).isTrue();
        assertThat(obs.verifiedInvariants()).contains("GROUND_COMBAT_CONSERVATION");
    }

    @Test
    @DisplayName(
            "Enhanced feature invariants track concurrent courses, station expansion, and active trade routes cleanly")
    void enhancedFeatureInvariantsDetectBadCourseAndRouteState() {
        var obs = new SessionInvariantObserver();
        SessionProjection before = projection(10, 50.0, 10_000, new PendingNoticeView.None(), 100L);
        CampaignView.Active baseActive = (CampaignView.Active) before.campaign();
        var routeFleet = PlayerFleetView.builder(
                        "t1",
                        "Trader",
                        FleetKind.TRADE,
                        FleetStatus.ORBITING,
                        new CampaignResources(0, 10, 0, 0, 0, 0, 0, 0))
                .targetBodyId("amnesty.p5")
                .tradeRoute(new TradeRouteAssignment.Active(
                        List.of("amnesty.p5", "amnesty.p5.m1"), 0, 0, TradeRoutePhase.DOCKED, 0, false))
                .build();
        var economy = baseActive.economy().toBuilder()
                .personnel(new PersonnelView(
                        UnmodifiableEnumMap.empty(StaffRole.class),
                        UnmodifiableEnumMap.empty(StaffRole.class),
                        UnmodifiableEnumMap.empty(ResearchDiscipline.class),
                        List.of(
                                new CourseSlotView(StaffRole.BUILDER, 10, 0),
                                new CourseSlotView(StaffRole.PILOT, 12, 0)),
                        new PersonnelView.ActiveCourseQuoteView.None(),
                        List.of(),
                        0))
                .facilities(List.of(
                        new FacilityView("m1", "miner-station", "amnesty.p5.m1", 1, 1, 0, 100, true, 0, 0, 100),
                        new FacilityView("m2", "miner-station", "amnesty.p5.m1", 5, 1, 0, 100, true, 0, 0, 100)))
                .fleets(new FleetRosterView(
                        true,
                        List.of(true, true, true, true),
                        FleetListMode.MOBILE,
                        "",
                        "",
                        List.of(routeFleet),
                        new FleetRosterView.NewFleetEditorView.None(),
                        new FleetRosterView.DestinationPickerView.None(),
                        false))
                .build();
        SessionProjection after = replaceActive(before, 11, economy);
        obs.onCommandExecuted(new GameCommand.AdvanceOpportunity(Phase.WAITING), before, applied(after), false);
        assertThat(obs.isClean()).isTrue();
        assertThat(obs.concurrentCoursesObserved()).isTrue();
        assertThat(obs.stationExpansionObserved()).isTrue();
        assertThat(obs.tradeRouteObserved()).isTrue();
        assertThat(obs.verifiedInvariants())
                .contains("ENHANCED_UNIVERSITY_COURSES", "ENHANCED_STATION_EXPANSION", "ENHANCED_TRADE_ROUTES");
    }

    @Test
    @DisplayName(
            "Real Wave 1 defeat seed passes all settled SessionInvariantObserver checks including terminal defeat mutation refusal and clean RequestExit")
    void realWave1DefeatPassesSettledAndTerminalDefeatInvariants() {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        PlaySession session = PlaySession.forSyntheticTesting(
                catalogue, seed, ImprovementSelections.allOff(), WAVE_1_DEFEAT_SEED, SaveStorage.unavailable());

        var observer = new SessionInvariantObserver();
        var hook = PolicyRunHook.bounded(observer);
        var policy = new LiberationPolicy(LiberationPolicyConfig.classic(HeroId.HERO_ONE));
        var run = policy.advanceUntil(session, LiberationLandmark.VICTORY_ENDING, _ -> false, 600_000, hook);

        assertThat(run.projection().activeScreen()).isEqualTo(NavigationScreen.DEFEAT_ENDING);
        observer.verifyTerminalDefeat(session);

        assertThat(observer.isClean())
                .as("Real Wave-1 defeat must have zero invariant violations: %s", observer.violations())
                .isTrue();
        assertThat(observer.boundariesChecked()).isGreaterThan(100L);
        assertThat(observer.verifiedInvariants())
                .contains(
                        "ECONOMY_NON_NEGATIVE",
                        "CIVIL_SETTLED_BOUNDS",
                        "TERMINAL_DEFEAT_HEALTH",
                        "TERMINAL_DEFEAT_OUTCOME",
                        "TERMINAL_DEFEAT_MUTATION_REFUSAL",
                        "TERMINAL_DEFEAT_CLEAN_EXIT");
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
    }

    private static CommandOutcome applied(SessionProjection after) {
        return new CommandOutcome(
                CommandStatus.APPLIED,
                RejectionReason.NONE,
                "ok",
                after.sessionId(),
                after.revision(),
                List.of(),
                after,
                LocalisedText.NONE);
    }

    private static SessionProjection projection(
            int elapsedHours, double homeMorale, int homePop, PendingNoticeView notice, long credits) {
        var ores = new CampaignResources(0, 10, 10, 10, 10, 10, 10, 0);
        var home = BodyEconomyView.builder("amnesty.p5", ores)
                .ownedByPlayer(true)
                .founded(true)
                .population(homePop)
                .morale(homeMorale)
                .satellite(SatelliteState.NONE)
                .hazard(ColonyHazardState.NONE)
                .build();
        var economy = ColonyEconomyView.builder()
                .selectedBodyId("amnesty.p5")
                .bodies(List.of(home))
                .terminalOutcome(new TerminalOutcome.None())
                .build();
        var active = new CampaignView.Active(
                "camp-1",
                HeroId.HERO_ONE,
                new GameDate(2928, 1, 1, 12),
                0,
                new CampaignResources(credits, 10, 10, 10, 10, 10, 10, 10),
                0,
                1,
                elapsedHours,
                0,
                false,
                List.of(),
                List.of(),
                notice,
                economy);
        return new SessionProjection(
                SessionId.generate(),
                elapsedHours,
                SessionHealth.HEALTHY,
                NavigationScreen.COMMAND_ROOM,
                true,
                new MediaStateProjection.Admitted("synthetic", 1, "synthetic", Map.of(), 1, true),
                ImprovementSelections.allOff(),
                active,
                new SaveRequestStatus.None(),
                List.of());
    }

    private static SessionProjection projectionWithFleet(
            int elapsedHours, NavigationScreen screen, PlayerFleetView fleet, SpaceCombatView combat) {
        SessionProjection base = projection(elapsedHours, 50.0, 10_000, new PendingNoticeView.None(), 100L);
        CampaignView.Active active = (CampaignView.Active) base.campaign();
        var economy = active.economy().toBuilder()
                .fleets(new FleetRosterView(
                        true,
                        List.of(true, true, true, true),
                        FleetListMode.MOBILE,
                        "",
                        "",
                        List.of(fleet),
                        new FleetRosterView.NewFleetEditorView.None(),
                        new FleetRosterView.DestinationPickerView.None(),
                        false))
                .spaceCombat(combat)
                .build();
        var next = replaceActive(base, elapsedHours, economy);
        return new SessionProjection(
                next.sessionId(),
                next.revision(),
                next.health(),
                screen,
                next.campaignCreated(),
                next.mediaState(),
                next.improvementSelections(),
                next.campaign(),
                next.saveRequestStatus(),
                next.legalNextCommands());
    }

    private static SessionProjection withLocalForces(
            SessionProjection base,
            NavigationScreen screen,
            List<LocalForceView> localForces,
            GroundCombatView groundCombat) {
        CampaignView.Active a = (CampaignView.Active) base.campaign();
        ColonyEconomyView econ =
                a.economy().toBuilder().groundCombat(groundCombat).build();
        var next = new CampaignView.Active(
                a.campaignId(),
                a.hero(),
                a.date(),
                a.opportunityCounter(),
                a.resources(),
                econ.facilities().size(),
                a.storyGrade(),
                a.elapsedHours(),
                a.lastCommandElapsedHours(),
                a.owedHourPending(),
                a.knownBodies(),
                localForces,
                a.pendingNotice(),
                econ);
        return new SessionProjection(
                base.sessionId(),
                base.revision() + 1,
                base.health(),
                screen,
                base.campaignCreated(),
                base.mediaState(),
                base.improvementSelections(),
                next,
                base.saveRequestStatus(),
                base.legalNextCommands());
    }

    private static SessionProjection replaceActive(
            SessionProjection base, int elapsedHours, ColonyEconomyView economy) {
        CampaignView.Active a = (CampaignView.Active) base.campaign();
        var next = new CampaignView.Active(
                a.campaignId(),
                a.hero(),
                a.date(),
                a.opportunityCounter(),
                a.resources(),
                economy.facilities().size(),
                a.storyGrade(),
                elapsedHours,
                a.lastCommandElapsedHours(),
                a.owedHourPending(),
                a.knownBodies(),
                a.localForces(),
                a.pendingNotice(),
                economy);
        return new SessionProjection(
                base.sessionId(),
                base.revision() + 1,
                base.health(),
                base.activeScreen(),
                base.campaignCreated(),
                base.mediaState(),
                base.improvementSelections(),
                next,
                base.saveRequestStatus(),
                base.legalNextCommands());
    }
}
