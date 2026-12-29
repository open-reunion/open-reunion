package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.ground.GroundAssignmentDraft;
import org.openreunion.forces.ground.GroundBattleBooker;
import org.openreunion.forces.ground.GroundBattleResult;
import org.openreunion.forces.ground.GroundCombatSimulator;
import org.openreunion.forces.ground.GroundEncounterCollector;
import org.openreunion.forces.ground.GroundEncounterRoster;
import org.openreunion.forces.space.SpaceBattleBooker;
import org.openreunion.forces.space.SpaceBattleResult;
import org.openreunion.forces.space.SpaceCombatSimulator;
import org.openreunion.forces.space.SpaceEncounterCollector;
import org.openreunion.forces.space.SpaceEncounterRoster;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.BattleSide;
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
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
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
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.GroundCombatView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class LeagueResolutionWorkflowTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId ORIONIS = new SystemId("orionis");
    private static final SystemId LYRAE = new SystemId("lyrae");
    private static final SystemId RIGEL = new SystemId("rigel");

    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef.Planet ORIONIS_2 = BodyRef.planet(ORIONIS, 2);
    private static final BodyRef.Planet ORIONIS_3 = BodyRef.planet(ORIONIS, 3);
    private static final BodyRef.Planet LYRAE_3 = BodyRef.planet(LYRAE, 3);
    private static final BodyRef.Moon LYRAE_3_M1 = BodyRef.moon(LYRAE, 3, 1);
    private static final BodyRef.Planet LYRAE_5 = BodyRef.planet(LYRAE, 5);
    private static final BodyRef.Planet LYRAE_7 = BodyRef.planet(LYRAE, 7);
    private static final BodyRef.Planet RIGEL_2 = BodyRef.planet(RIGEL, 2);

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

    private static final InventionId CRUISER = new InventionId("cruiser");
    private static final FacilityTypeId COMMAND_CENTRE = new FacilityTypeId("command-centre");

    @Test
    @DisplayName(
            "Qualifying League resolution preserves old state across result/FACTION_ELIMINATED/line 32 until ACK, then atomically commits Scene 5, Stage 6, Rigel 0, Cruiser DONE (0 stock), claimed lyrae.p7, and living allied Undorlings")
    void orderedLeagueResolutionSettlementPreservesOldStateUntilLine32AckAndUnlocksStage6RigelCruiser() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        PlayerFleet strike = strongStrikeFleet("Strike", LYRAE_7, 12, 60, 0);
        var rig = buildLeagueRig(
                catalogue,
                List.of(strike),
                6,
                true,
                ResearchKnowledge.UNKNOWN,
                10_000,
                0,
                SpaceLocalState.initial(),
                new ScriptedRandom());

        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.InitiateGroundAssault("1", LYRAE_7.taggedKey()));
        stepSpaceUntilResult(rig);
        SpaceCombatView.SpaceCombatResultView sp =
                active(rig).economy().spaceCombat().result();
        assertThat(sp.playerWon()).isTrue();
        assertThat(sp.groundHandoff()).isTrue();
        assertThat(sp.playerLosses()).containsExactly(0, 0, 0, 0);
        assertThat(sp.hostileLosses()).containsExactly(2, 0, 0, 0);
        Forces preEndSpaceForces = diagnostics(rig).strategic().forces();
        assertThat(preEndSpaceForces.garrisonAt(LYRAE_7)).isPresent().get().satisfies(g -> {
            assertThat(g.units().counts().get(UnitClass.HUNTER)).isZero();
            assertThat(g.units().counts().get(UnitClass.TROOPER)).isEqualTo(2);
        });
        assertThat(preEndSpaceForces.foreignForce(LISONIAN, 1))
                .isPresent()
                .get()
                .satisfies(ff -> {
                    assertThat(ff.activity()).isEqualTo(ForeignForceActivity.STATIONED);
                    assertThat(ff.units().counts().get(UnitClass.HUNTER)).isZero();
                    assertThat(ff.units().counts().get(UnitClass.TROOPER)).isEqualTo(1);
                });
        assertThat(preEndSpaceForces.foreignForce(UNDORLING, 1))
                .isPresent()
                .get()
                .satisfies(ff ->
                        assertThat(ff.units().counts().get(UnitClass.HUNTER)).isEqualTo(1));
        assertThat(preEndSpaceForces.foreignForce(UNDORLING, 2))
                .isPresent()
                .get()
                .satisfies(ff ->
                        assertThat(ff.units().counts().get(UnitClass.TROOPER)).isEqualTo(5));
        assertBystanderGarrisonsUntouched(preEndSpaceForces);
        assertSpaceCombatResultIdempotent(rig, sp);

        assertApplied(rig, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
        assertRejected(rig, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()), RejectionReason.WRONG_PHASE);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
        assertApplied(rig, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(rig);

        GroundCombatView.GroundCombatResultView gr =
                active(rig).economy().groundCombat().result();
        assertThat(gr.playerWon()).isTrue();
        assertThat(gr.playerLosses()).containsExactly(0, 0, 0, 0);
        assertThat(gr.hostileLosses()).containsExactly(3, 0, 0, 0);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);

        // 1. At finalised GROUND_COMBAT_RESULT (before END): old state persists, allied ground survivors remain, and
        // repeated visits / rejected step / mismatched END preserve counts and Forces verbatim.
        assertPreResolutionWorldIntact(rig, LISONIAN, LYRAE_7, ResearchKnowledge.UNKNOWN, 0);
        Forces preEndGroundForces = diagnostics(rig).strategic().forces();
        assertThat(preEndGroundForces.foreignForce(UNDORLING, 2))
                .isPresent()
                .get()
                .satisfies(ff ->
                        assertThat(ff.units().counts().get(UnitClass.TROOPER)).isEqualTo(5));
        assertBystanderGarrisonsUntouched(preEndGroundForces);
        assertGroundCombatResultIdempotent(rig, gr);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);

        // 2. Matching EndGroundBattle clears result and emits FACTION_ELIMINATED, keeping old state intact.
        assertApplied(rig, new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()));
        assertRejected(rig, new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()), RejectionReason.WRONG_PHASE);
        assertThat(active(rig).pendingNotice()).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
            assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED");
            assertThat(alert.factionId()).isEqualTo("lisonian");
            assertThat(alert.targetId()).isEqualTo(LYRAE_7.taggedKey());
        });
        assertPreResolutionWorldIntact(rig, LISONIAN, LYRAE_7, ResearchKnowledge.UNKNOWN, 0);

        String elimNoticeId = noticeIdOf(active(rig).pendingNotice());
        assertRejected(rig, new GameCommand.AcknowledgeNotice(elimNoticeId + "9"), RejectionReason.INVALID_TARGET);
        assertRejected(rig, new GameCommand.AcknowledgeNotice("bad-notice-id"), RejectionReason.INVALID_TARGET);
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.CampaignAlert.class,
                        alert -> assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED"));
        assertPreResolutionWorldIntact(rig, LISONIAN, LYRAE_7, ResearchKnowledge.UNKNOWN, 0);

        // 3. Acknowledge FACTION_ELIMINATED -> emits blocking StoryMessageLine(32) while old state STILL persists.
        assertApplied(rig, new GameCommand.AcknowledgeNotice(elimNoticeId));
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                    assertThat(line.lineNumber()).isEqualTo(32);
                    assertThat(line.subjectId()).isEqualTo("lisonian");
                });
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.STAR_MAP);
        assertPreResolutionWorldIntact(rig, LISONIAN, LYRAE_7, ResearchKnowledge.UNKNOWN, 0);

        String line32NoticeId = noticeIdOf(active(rig).pendingNotice());
        assertRejected(rig, new GameCommand.AcknowledgeNotice(line32NoticeId + "9"), RejectionReason.INVALID_TARGET);
        assertRejected(rig, new GameCommand.AcknowledgeNotice(elimNoticeId), RejectionReason.INVALID_TARGET);
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        line -> assertThat(line.lineNumber()).isEqualTo(32));
        assertPreResolutionWorldIntact(rig, LISONIAN, LYRAE_7, ResearchKnowledge.UNKNOWN, 0);

        // 4. Acknowledge StoryMessageLine(32) -> commits Scene 5, Stage 6, Rigel 0, Cruiser DONE (0 stock), Lisonian
        // elimination & clearing, player claim on lyrae.p7, and living allied Undorlings intact.
        assertApplied(rig, new GameCommand.AcknowledgeNotice(line32NoticeId));
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(rig).economy().diplomacy().activeAlienScene()).isEqualTo(5);
        assertThat(active(rig).storyGrade()).isEqualTo(6);
        assertThat(active(rig).economy().starMap().systemKnowledge())
                .containsEntry("rigel", SystemKnowledge.DISCOVERED);
        assertThat(active(rig).economy().starMap().knownSystemIds()).contains("rigel");
        assertThat(active(rig).knownBodies()).noneMatch(b -> b.bodyId().startsWith("rigel."));

        ResearchProjectView cruiserProj = researchProject(active(rig), "cruiser");
        assertThat(cruiserProj.knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(cruiserProj.remainingWork()).isZero();
        assertThat(cruiserProj.completedPercent()).isEqualTo(100);
        assertThat(manufacturingStock(active(rig), "cruiser")).isZero();
        assertThat(manufacturingQueue(active(rig), "cruiser")).isZero();
        assertThat(findFleet(active(rig), "1").slots().stream()
                        .filter(s -> s.row() == 0 && s.slotIndex() == 3)
                        .findFirst()
                        .orElseThrow()
                        .count())
                .isZero();

        StrategicState post = diagnostics(rig).strategic();
        assertThat(post.forces()
                        .playerFleet(EntityId.of(EntityKind.PLAYER_FLEET, 1L))
                        .orElseThrow()
                        .value()
                        .composition()
                        .slot(0, 3)
                        .count())
                .isZero();
        Politics.Faction lisonians = post.politics().faction(LISONIAN).orElseThrow();
        assertThat(lisonians.alive()).isFalse();
        assertThat(lisonians.relation()).isEqualTo(FactionRelation.ELIMINATED);
        assertThat(lisonians.speed()).isZero();
        assertThat(lisonians.credits()).isZero();
        assertThat(lisonians.currentHome()).isEmpty();
        assertThat(post.politics().bodiesOwnedBy(LISONIAN)).isEmpty();
        assertThat(post.politics().ownerOf(ORIONIS_2)).isEmpty();
        assertThat(post.politics().ownerOf(LYRAE_3_M1)).isEmpty();
        assertThat(post.forces().foreignForces().stream()
                        .filter(e -> "lisonian".equals(e.id().ownerScope())
                                && e.value().activity() != ForeignForceActivity.DORMANT))
                .isEmpty();

        Politics.Holding claimedLyrae7 = holdingOf(post.politics(), LYRAE_7).orElseThrow();
        assertThat(claimedLyrae7.owner()).isInstanceOf(Politics.Player.class);
        assertThat(claimedLyrae7.principal()).isFalse();
        assertThat(post.forces().localForceAt(LYRAE_7)).isPresent();
        assertThat(facilitiesCount(rig, LYRAE_7, COMMAND_CENTRE)).isEqualTo(1);

        Politics.Faction undorlings = post.politics().faction(UNDORLING).orElseThrow();
        assertThat(undorlings.alive()).isTrue();
        assertThat(undorlings.relation()).isEqualTo(FactionRelation.ALLIED);
        assertThat(undorlings.currentHome()).contains(LYRAE_3);
        assertThat(post.politics().ownerOf(LYRAE_3)).contains(new Politics.Foreign(UNDORLING));
        assertThat(post.forces().foreignForce(UNDORLING, 1))
                .isPresent()
                .get()
                .satisfies(ff ->
                        assertThat(ff.units().counts().get(UnitClass.HUNTER)).isEqualTo(1));
        assertThat(post.forces().foreignForce(UNDORLING, 2))
                .isPresent()
                .get()
                .satisfies(ff ->
                        assertThat(ff.units().counts().get(UnitClass.TROOPER)).isEqualTo(5));
        assertThat(post.forces().garrisonAt(LYRAE_3)).isPresent().get().satisfies(g -> {
            assertThat(g.units().counts().get(UnitClass.HUNTER)).isEqualTo(1);
            assertThat(g.units().counts().get(UnitClass.TROOPER)).isEqualTo(4);
        });

        // 5. Dismiss Scene 5 -> settled Stage-6 COMMAND_ROOM and Stage-6 developer skill caps available.
        assertApplied(rig, new GameCommand.DismissAlienScene());
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(active(rig).storyGrade()).isEqualTo(6);
        assertThat(PersonnelCatalogue.developerSkillCap(6, 2, ResearchDiscipline.PHYSICS))
                .isEqualTo(7);
        assertThat(PersonnelCatalogue.developerSkillCap(6, 3, ResearchDiscipline.PHYSICS))
                .isEqualTo(9);
    }

    @Test
    @DisplayName(
            "Losing or retreated EndGroundBattle on qualifying lyrae.p7 never eliminates Lisonians or settles Stage 6 and retains reduced defenders")
    void nonWinningEndGroundBattleOnQualifyingPrincipalRetainsReducedDefendersWithoutResolution() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();

        // 1. Genuine losing ground battle on qualifying lyrae.p7: attackers damage defenders before losing.
        PlayerFleet outgunnedStrike = strongStrikeFleet("Strike", LYRAE_7, 12, 5, 0);
        UnitCounts reinforcedLyrae7 =
                unitCounts(Map.of(UnitClass.HUNTER, 1, UnitClass.TROOPER, 2, UnitClass.BATTLE_TANK, 15));
        var lossRig = buildLeagueRig(
                catalogue,
                List.of(outgunnedStrike),
                6,
                true,
                ResearchKnowledge.UNKNOWN,
                10_000,
                0,
                SpaceLocalState.initial(),
                new ScriptedRandom(),
                reinforcedLyrae7);

        assertApplied(lossRig, new GameCommand.OpenStarMap());
        assertApplied(lossRig, new GameCommand.InitiateGroundAssault("1", LYRAE_7.taggedKey()));
        stepSpaceUntilResult(lossRig);
        SpaceCombatView.SpaceCombatResultView spLoss =
                active(lossRig).economy().spaceCombat().result();
        assertApplied(lossRig, new GameCommand.EndSpaceBattle(spLoss.battleId(), spLoss.resultId()));
        assertApplied(lossRig, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(lossRig);

        GroundCombatView.GroundCombatResultView grLoss =
                active(lossRig).economy().groundCombat().result();
        assertThat(grLoss.playerWon()).isFalse();
        assertThat(grLoss.retreated()).isFalse();
        int totalDefenderLosses =
                grLoss.hostileLosses().stream().mapToInt(Integer::intValue).sum();
        assertThat(totalDefenderLosses).isBetween(1, 17);

        assertApplied(lossRig, new GameCommand.EndGroundBattle(grLoss.battleId(), grLoss.resultId()));
        assertThat(screenOf(lossRig)).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(lossRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertPreResolutionWorldIntact(lossRig, LISONIAN, LYRAE_7, ResearchKnowledge.UNKNOWN, 0);
        Garrison remainingReinforced =
                diagnostics(lossRig).strategic().forces().garrisonAt(LYRAE_7).orElseThrow();
        int remainingDefenders = remainingReinforced.units().counts().get(UnitClass.TROOPER)
                + remainingReinforced.units().counts().get(UnitClass.BATTLE_TANK);
        assertThat(remainingDefenders).isEqualTo(18 - totalDefenderLosses);
        assertThat(remainingDefenders).isPositive().isLessThan(18);

        // 2. Retreated ground battle on qualifying lyrae.p7 after reducing defenders: books reduced defenders without
        // elimination or Stage 6 resolution.
        PlayerFleet retreatStrike = strongStrikeFleet("Strike", LYRAE_7, 12, 2, 0);
        UnitCounts retreatGarrison = unitCounts(Map.of(UnitClass.HUNTER, 1, UnitClass.TROOPER, 10));
        var retreatRig = buildLeagueRig(
                catalogue,
                List.of(retreatStrike),
                6,
                true,
                ResearchKnowledge.UNKNOWN,
                10_000,
                0,
                SpaceLocalState.initial(),
                new ScriptedRandom(),
                retreatGarrison);

        assertApplied(retreatRig, new GameCommand.OpenStarMap());
        assertApplied(retreatRig, new GameCommand.InitiateGroundAssault("1", LYRAE_7.taggedKey()));
        stepSpaceUntilResult(retreatRig);
        SpaceCombatView.SpaceCombatResultView spRetreat =
                active(retreatRig).economy().spaceCombat().result();
        assertApplied(retreatRig, new GameCommand.EndSpaceBattle(spRetreat.battleId(), spRetreat.resultId()));
        assertApplied(retreatRig, new GameCommand.StartGroundBattle());

        boolean reducedDefender = false;
        for (int i = 0; i < 6_000 && screenOf(retreatRig) == NavigationScreen.GROUND_COMBAT; i++) {
            int liveDef = active(retreatRig).economy().groundCombat().pendingEncounter().units().stream()
                    .filter(u -> u.side() == BattleSide.DEFENDER)
                    .mapToInt(GroundCombatView.GroundUnitView::count)
                    .sum();
            if (liveDef > 0 && liveDef < 11) {
                reducedDefender = true;
                break;
            }
            assertApplied(retreatRig, new GameCommand.StepGroundCombat(1));
        }
        assertThat(reducedDefender).isTrue();
        assertApplied(retreatRig, new GameCommand.RetreatFromGroundCombat());
        assertThat(screenOf(retreatRig)).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);

        GroundCombatView.GroundCombatResultView grRetreat =
                active(retreatRig).economy().groundCombat().result();
        assertThat(grRetreat.playerWon()).isFalse();
        assertThat(grRetreat.retreated()).isTrue();
        int retreatedLosses = grRetreat.hostileLosses().getFirst();
        assertThat(retreatedLosses).isBetween(1, 10);

        assertApplied(retreatRig, new GameCommand.EndGroundBattle(grRetreat.battleId(), grRetreat.resultId()));
        assertThat(screenOf(retreatRig)).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(retreatRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertPreResolutionWorldIntact(retreatRig, LISONIAN, LYRAE_7, ResearchKnowledge.UNKNOWN, 0);
        int remainingAfterRetreat = diagnostics(retreatRig)
                .strategic()
                .forces()
                .garrisonAt(LYRAE_7)
                .orElseThrow()
                .units()
                .counts()
                .get(UnitClass.TROOPER);
        assertThat(remainingAfterRetreat).isEqualTo(11 - retreatedLosses);
        assertThat(remainingAfterRetreat).isBetween(1, 10);
    }

    @Test
    @DisplayName(
            "Occupied Cruiser knowledge (ANALYSING) and existing Stores stock remain untouched while qualifying League resolution commits Stage 6 and Rigel 0")
    void occupiedCruiserKnowledgeAndStockRemainUntouchedWhileStage6AndRigelCommit() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        PlayerFleet strike = strongStrikeFleet("Strike", LYRAE_7, 12, 60, 0);
        var rig = buildLeagueRig(
                catalogue,
                List.of(strike),
                6,
                true,
                ResearchKnowledge.ANALYSING,
                4_200,
                1,
                SpaceLocalState.initial(),
                new ScriptedRandom());

        conquerAndAckThroughLine32(rig, LYRAE_7);

        ResearchProjectView cruiserProj = researchProject(active(rig), "cruiser");
        assertThat(cruiserProj.knowledge()).isEqualTo(ResearchKnowledge.ANALYSING);
        assertThat(cruiserProj.remainingWork()).isEqualTo(4_200);
        assertThat(manufacturingStock(active(rig), "cruiser")).isEqualTo(1);
        assertThat(active(rig).storyGrade()).isEqualTo(6);
        assertThat(active(rig).economy().starMap().systemKnowledge())
                .containsEntry("rigel", SystemKnowledge.DISCOVERED);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(rig).economy().diplomacy().activeAlienScene()).isEqualTo(5);
    }

    @Test
    @DisplayName(
            "Secondary League body conquest (lyrae.p3.m1) clears and claims the moon only without FACTION_ELIMINATED, line 32, Scene 5, Rigel, or Cruiser")
    void secondaryLeagueMoonConquestClearsAndClaimsOnlyWithoutEliminationOrResolution() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        PlayerFleet strike = strongStrikeFleet("Strike", LYRAE_3_M1, 12, 60, 0);
        var rig = buildLeagueRig(
                catalogue,
                List.of(strike),
                6,
                true,
                ResearchKnowledge.UNKNOWN,
                10_000,
                0,
                SpaceLocalState.initial(),
                new ScriptedRandom());

        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.InitiateGroundAssault("1", LYRAE_3_M1.taggedKey()));
        stepSpaceUntilResult(rig);
        SpaceCombatView.SpaceCombatResultView sp =
                active(rig).economy().spaceCombat().result();
        assertApplied(rig, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
        assertApplied(rig, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(rig);
        GroundCombatView.GroundCombatResultView gr =
                active(rig).economy().groundCombat().result();
        assertThat(gr.playerWon()).isTrue();

        assertApplied(rig, new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()));
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(rig).storyGrade()).isEqualTo(5);
        assertThat(active(rig).economy().starMap().systemKnowledge()).containsEntry("rigel", SystemKnowledge.HIDDEN);
        assertThat(researchProject(active(rig), "cruiser").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);

        Politics postPolitics = diagnostics(rig).strategic().politics();
        assertThat(postPolitics.ownerOf(LYRAE_3_M1)).contains(new Politics.Player());
        Politics.Faction lisonians = postPolitics.faction(LISONIAN).orElseThrow();
        assertThat(lisonians.alive()).isTrue();
        assertThat(lisonians.currentHome()).contains(LYRAE_7);
    }

    @Test
    @DisplayName(
            "Space and ground combat book allied casualties strictly to attackerLosses, shift hostile forces to defenders while blocking League resolution, exclude uncontacted forces, and settle after conquering the remaining principal")
    void
            spaceAndGroundAttributionBooksAlliedLossesToAttackerBlocksOnHostileOrUncontactedAndContinuesToSecondPrincipal() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();

        // 1. Controlled SpaceEncounterCollector + SpaceCombatSimulator fixture where an allied Undorling Hunter IS
        // destroyed alongside a player Hunter while a second allied Undorling force survives against Lisonian Cruisers
        // -> allied casualty books strictly to attackerLosses, updatedForces zeroes the lost ally hull and preserves
        // the surviving allied force.
        Politics alliedPolitics = leaguePolitics(true, 6, true, 2, false, -1);
        PlayerFleet weakPlayerFleet = new PlayerFleet(
                "Probe",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(LYRAE_7),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        Forces alliedLossForces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of(new Garrison(LYRAE_7, unitCounts(Map.of(UnitClass.CRUISER, 4)))))
                .foreignForces(List.of(
                        new OrderedEntityRegistry.Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, UNDORLING.value(), 1L),
                                new ForeignForce(
                                        Optional.of(LYRAE_7),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        unitCounts(Map.of(UnitClass.HUNTER, 1)))),
                        new OrderedEntityRegistry.Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, UNDORLING.value(), 2L),
                                new ForeignForce(
                                        Optional.of(LYRAE_7),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        unitCounts(Map.of(UnitClass.CRUISER, 1))))))
                .playerFleets(List.of(
                        new OrderedEntityRegistry.Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), weakPlayerFleet)))
                .localAllocator(0L)
                .foreignAllocators(Map.of(UNDORLING, 2L))
                .playerFleetAllocator(1L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        SpaceEncounterRoster alliedLossRoster =
                SpaceEncounterCollector.collect(catalogue, alliedPolitics, alliedLossForces, LYRAE_7, 40);
        assertThat(alliedLossRoster.attackerShipCount()).isEqualTo(3);
        assertThat(alliedLossRoster.defenderShipCount()).isEqualTo(4);
        var lossSim = SpaceCombatSimulator.create(alliedLossRoster, new ReunionLcg32(71L));
        var lossRandom = new ReunionLcg32(72L);
        for (int i = 0; i < 400 && !lossSim.isBattleOver() && lossSim.liveAttackerCount() > 1; i++) {
            lossSim.step(lossRandom);
        }
        assertThat(lossSim.liveAttackerCount()).isEqualTo(1);
        var retreatOutcome = lossSim.outcome(true);
        SpaceBattleResult bookedAlliedLoss =
                SpaceBattleBooker.book(catalogue, alliedPolitics, alliedLossForces, retreatOutcome, 1L, 1L);
        assertThat(bookedAlliedLoss.playerWon()).isFalse();
        assertThat(bookedAlliedLoss.playerLosses()).containsExactly(2, 0, 0, 0);
        assertThat(bookedAlliedLoss.hostileLosses()).containsExactly(0, 0, 0, 0);
        assertThat(bookedAlliedLoss.updatedForces().foreignForce(UNDORLING, 1))
                .isPresent()
                .get()
                .satisfies(ff ->
                        assertThat(ff.units().counts().get(UnitClass.HUNTER)).isZero());
        assertThat(bookedAlliedLoss.updatedForces().foreignForce(UNDORLING, 2))
                .isPresent()
                .get()
                .satisfies(ff ->
                        assertThat(ff.units().counts().get(UnitClass.CRUISER)).isEqualTo(1));

        // 1b. Controlled GroundEncounterCollector + GroundCombatSimulator attribution:
        // Allied Undorling troops at lyrae.p7 fight on attacker side & book losses to attackerLosses; hostile Undorling
        // troops shift strictly to defender side; uncontacted Undorling troops stay excluded from both sides.
        Forces groundAttrForces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of(new Garrison(LYRAE_7, unitCounts(Map.of(UnitClass.BATTLE_TANK, 40)))))
                .foreignForces(List.of(new OrderedEntityRegistry.Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, UNDORLING.value(), 1L),
                        new ForeignForce(
                                Optional.of(LYRAE_7),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(Map.of(UnitClass.TROOPER, 2))))))
                .playerFleets(List.of(
                        new OrderedEntityRegistry.Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), weakPlayerFleet)))
                .localAllocator(0L)
                .foreignAllocators(Map.of(UNDORLING, 1L))
                .playerFleetAllocator(1L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        GroundEncounterRoster groundAlliedRoster =
                GroundEncounterCollector.collect(alliedPolitics, groundAttrForces, LYRAE_7, true);
        assertThat(groundAlliedRoster.attackerTotals()).containsExactly(2, 0, 0, 0);
        assertThat(groundAlliedRoster.defenderTotals()).containsExactly(0, 40, 0, 0);
        var groundLossSim =
                GroundCombatSimulator.enter(new GroundAssignmentDraft(groundAlliedRoster), new ReunionLcg32(73L));
        var groundLossRng = new ReunionLcg32(74L);
        for (int i = 0; i < 4_000 && !groundLossSim.isBattleOver(); i++) {
            groundLossSim.step(groundLossRng);
        }
        assertThat(groundLossSim.isBattleOver()).isTrue();
        GroundBattleResult bookedGroundAlliedLoss =
                GroundBattleBooker.book(alliedPolitics, groundAttrForces, groundLossSim.outcome(false), 1L, 1L);
        assertThat(bookedGroundAlliedLoss.playerWon()).isFalse();
        assertThat(bookedGroundAlliedLoss.attackerLosses().getFirst()).isEqualTo(2);
        assertThat(bookedGroundAlliedLoss.defenderLosses()).containsExactly(0, 0, 0, 0);

        Politics hostilePolitics = leaguePolitics(true, 2, true, 2, false, -1);
        GroundEncounterRoster groundHostileRoster =
                GroundEncounterCollector.collect(hostilePolitics, groundAttrForces, LYRAE_7, true);
        assertThat(groundHostileRoster.attackerTotals()).containsExactly(0, 0, 0, 0);
        assertThat(groundHostileRoster.defenderTotals()).containsExactly(2, 40, 0, 0);

        Politics uncontactedPolitics = leaguePolitics(true, 0, true, 2, false, -1);
        GroundEncounterRoster groundUncontactedRoster =
                GroundEncounterCollector.collect(uncontactedPolitics, groundAttrForces, LYRAE_7, true);
        assertThat(groundUncontactedRoster.attackerTotals()).containsExactly(0, 0, 0, 0);
        assertThat(groundUncontactedRoster.defenderTotals()).containsExactly(0, 40, 0, 0);

        // 2. Hostile Undorlings (relation == 2) shift Undorling space hulls to defender side, then retreat/disperse
        // after losing space combat (leaving the 3 Lisonian garrison defenders on lyrae.p7) while blocking League
        // resolution on lyrae.p7 win; continuing in the SAME world against untouched lyrae.p3 settles Stage 6.
        PlayerFleet strongStrike = strongStrikeFleet("Strike", LYRAE_7, 12, 120, 0);
        var hostileRig = buildLeagueRig(
                catalogue,
                List.of(strongStrike),
                2,
                true,
                ResearchKnowledge.UNKNOWN,
                10_000,
                0,
                SpaceLocalState.initial(),
                new ScriptedRandom());

        assertApplied(hostileRig, new GameCommand.OpenStarMap());
        assertApplied(hostileRig, new GameCommand.InitiateGroundAssault("1", LYRAE_7.taggedKey()));
        stepSpaceUntilResult(hostileRig);
        SpaceCombatView.SpaceCombatResultView spHostile =
                active(hostileRig).economy().spaceCombat().result();
        assertThat(spHostile.playerWon()).isTrue();
        // Defenders at lyrae.p7: 1 Lisonian garrison + 1 Lisonian foreign + 1 hostile Undorling foreign = 3 Hunters.
        assertThat(spHostile.hostileLosses().getFirst()).isEqualTo(3);
        assertThat(spHostile.playerLosses()).containsExactly(0, 0, 0, 0);

        // Repeated EndSpaceBattle identity check, step rejection on result, & duplicate rejection.
        assertSpaceCombatResultIdempotent(hostileRig, spHostile);
        assertApplied(hostileRig, new GameCommand.EndSpaceBattle(spHostile.battleId(), spHostile.resultId()));
        assertRejected(
                hostileRig,
                new GameCommand.EndSpaceBattle(spHostile.battleId(), spHostile.resultId()),
                RejectionReason.WRONG_PHASE);

        // Ground assignment at lyrae.p7: 120 player tanks vs 3 Lisonian garrison troopers (hostile foreign fleet
        // dispersed after space defeat).
        GroundCombatView.PendingGroundAssignmentView hostileAssign =
                active(hostileRig).economy().groundCombat().pendingAssignment();
        assertThat(defenderTotal(hostileAssign)).isEqualTo(3);
        assertApplied(hostileRig, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(hostileRig);
        GroundCombatView.GroundCombatResultView grHostile =
                active(hostileRig).economy().groundCombat().result();
        assertThat(grHostile.playerWon()).isTrue();
        assertThat(grHostile.playerLosses()).containsExactly(0, 0, 0, 0);
        assertThat(grHostile.hostileLosses()).containsExactly(3, 0, 0, 0);
        assertGroundCombatResultIdempotent(hostileRig, grHostile);

        assertApplied(hostileRig, new GameCommand.EndGroundBattle(grHostile.battleId(), grHostile.resultId()));
        assertRejected(
                hostileRig,
                new GameCommand.EndGroundBattle(grHostile.battleId(), grHostile.resultId()),
                RejectionReason.WRONG_PHASE);
        assertThat(active(hostileRig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.CampaignAlert.class,
                        a -> assertThat(a.kind()).isEqualTo("FACTION_ELIMINATED"));
        // Undorlings are alive and hostile -> line 32 & Stage 6 are blocked; Lisonians are eliminated immediately.
        assertApplied(
                hostileRig,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(hostileRig).pendingNotice())));
        assertThat(active(hostileRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(screenOf(hostileRig)).isEqualTo(NavigationScreen.STAR_MAP);
        assertThat(active(hostileRig).storyGrade()).isEqualTo(5);
        assertThat(active(hostileRig).economy().starMap().systemKnowledge())
                .containsEntry("rigel", SystemKnowledge.HIDDEN);
        assertThat(researchProject(active(hostileRig), "cruiser").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(diagnostics(hostileRig)
                        .strategic()
                        .politics()
                        .faction(LISONIAN)
                        .orElseThrow()
                        .alive())
                .isFalse();
        assertThat(diagnostics(hostileRig)
                        .strategic()
                        .politics()
                        .faction(UNDORLING)
                        .orElseThrow()
                        .alive())
                .isTrue();

        // Undorlings' home lyrae.p3 defenders remained completely untouched and can now be conquered in the SAME world.
        assertThat(diagnostics(hostileRig)
                        .strategic()
                        .forces()
                        .garrisonAt(LYRAE_3)
                        .orElseThrow()
                        .units()
                        .counts())
                .containsEntry(UnitClass.TROOPER, 4);
        assertApplied(hostileRig, new GameCommand.ReturnToCommandRoom());
        assertApplied(hostileRig, new GameCommand.OpenFleetControl());
        assertApplied(hostileRig, new GameCommand.SelectFleetGroup("1"));
        assertApplied(hostileRig, new GameCommand.OpenDestinationPicker());
        assertApplied(hostileRig, new GameCommand.OrderFleetMove("1", LYRAE_3.taggedKey()));
        advanceHoursUntil(
                hostileRig,
                40,
                () -> findFleet(active(hostileRig), "1").status() == FleetStatus.ORBITING
                        && LYRAE_3.taggedKey()
                                .equals(findFleet(active(hostileRig), "1").targetBodyId()));

        conquerAndAckThroughLine32(hostileRig, LYRAE_3);
        assertThat(active(hostileRig).storyGrade()).isEqualTo(6);
        assertThat(active(hostileRig).economy().starMap().systemKnowledge())
                .containsEntry("rigel", SystemKnowledge.DISCOVERED);
        assertThat(researchProject(active(hostileRig), "cruiser").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(diagnostics(hostileRig)
                        .strategic()
                        .politics()
                        .faction(UNDORLING)
                        .orElseThrow()
                        .alive())
                .isFalse();

        // 3. Uncontacted Undorlings (relation == 0) stay neutral (excluded from both combat sides) AND block League
        // resolution when conquering lyrae.p7.
        PlayerFleet uncontactedStrike = strongStrikeFleet("Strike", LYRAE_7, 12, 120, 0);
        var uncontactedRig = buildLeagueRig(
                catalogue,
                List.of(uncontactedStrike),
                0,
                true,
                ResearchKnowledge.UNKNOWN,
                10_000,
                0,
                SpaceLocalState.initial(),
                new ScriptedRandom());
        assertApplied(uncontactedRig, new GameCommand.OpenStarMap());
        assertApplied(uncontactedRig, new GameCommand.InitiateGroundAssault("1", LYRAE_7.taggedKey()));
        stepSpaceUntilResult(uncontactedRig);
        SpaceCombatView.SpaceCombatResultView spUnk =
                active(uncontactedRig).economy().spaceCombat().result();
        assertThat(spUnk.hostileLosses().getFirst()).isEqualTo(2); // Only the 2 Lisonian Hunters!
        assertApplied(uncontactedRig, new GameCommand.EndSpaceBattle(spUnk.battleId(), spUnk.resultId()));
        GroundCombatView.PendingGroundAssignmentView assignUnk =
                active(uncontactedRig).economy().groundCombat().pendingAssignment();
        assertThat(defenderTotal(assignUnk)).isEqualTo(3); // Only the 3 Lisonian Troopers!
        assertApplied(uncontactedRig, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(uncontactedRig);
        GroundCombatView.GroundCombatResultView grUnk =
                active(uncontactedRig).economy().groundCombat().result();
        assertApplied(uncontactedRig, new GameCommand.EndGroundBattle(grUnk.battleId(), grUnk.resultId()));
        assertApplied(
                uncontactedRig,
                new GameCommand.AcknowledgeNotice(
                        noticeIdOf(active(uncontactedRig).pendingNotice())));
        assertThat(active(uncontactedRig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(active(uncontactedRig).storyGrade()).isEqualTo(5);
        assertThat(active(uncontactedRig).economy().starMap().systemKnowledge())
                .containsEntry("rigel", SystemKnowledge.HIDDEN);
        // Uncontacted Undorling forces at lyrae.p7 remained intact!
        assertThat(diagnostics(uncontactedRig).strategic().forces().foreignForce(UNDORLING, 1))
                .isPresent()
                .get()
                .satisfies(ff ->
                        assertThat(ff.units().counts().get(UnitClass.HUNTER)).isEqualTo(1));
        assertThat(diagnostics(uncontactedRig).strategic().forces().foreignForce(UNDORLING, 2))
                .isPresent()
                .get()
                .satisfies(ff ->
                        assertThat(ff.units().counts().get(UnitClass.TROOPER)).isEqualTo(5));
    }

    @Test
    @DisplayName(
            "Dead historical Undorlings marked allied by in-flight Eran return qualify for League resolution without reviving")
    void deadAlliedHistoricalSubjectQualifiesWithoutRevivingFaction() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        PlayerFleet strike = strongStrikeFleet("Strike", LYRAE_7, 12, 60, 0);
        var eranJobAvail = new LinkedHashMap<>(SpaceLocalState.initial().availabilityMap());
        eranJobAvail.put(LocalActor.ERAN, 2);
        SpaceLocalState localWithInFlightEranDeal = SpaceLocalState.restore(
                eranJobAvail,
                Set.of(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID),
                List.of(new ActiveLocalJob.EranMission(1, EranMissionTarget.UNDORLING)),
                List.of(),
                Optional.empty());
        // Undorlings are already eliminated (alive = false, relation = -1) before Eran returns.
        var rig = buildLeagueRig(
                catalogue,
                List.of(strike),
                -1,
                false,
                ResearchKnowledge.UNKNOWN,
                10_000,
                0,
                localWithInFlightEranDeal,
                new ScriptedRandom());

        // Advance 1 hour -> Eran returns with UNDORLING target, setting undorling.relation = 6 while keeping alive =
        // false.
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.LocalJobReturned.class);
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        l -> assertThat(l.lineNumber()).isEqualTo(44));
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));

        Politics.Faction deadAllied =
                diagnostics(rig).strategic().politics().faction(UNDORLING).orElseThrow();
        assertThat(deadAllied.alive()).isFalse();
        assertThat(deadAllied.relation()).isEqualTo(FactionRelation.ALLIED);
        assertThat(deadAllied.currentHome()).isEmpty();

        conquerAndAckThroughLine32(rig, LYRAE_7);
        assertThat(active(rig).storyGrade()).isEqualTo(6);
        assertThat(active(rig).economy().starMap().systemKnowledge())
                .containsEntry("rigel", SystemKnowledge.DISCOVERED);
        assertThat(researchProject(active(rig), "cruiser").knowledge()).isEqualTo(ResearchKnowledge.DONE);

        Politics.Faction postUndorling =
                diagnostics(rig).strategic().politics().faction(UNDORLING).orElseThrow();
        assertThat(postUndorling.alive()).isFalse();
        assertThat(postUndorling.currentHome()).isEmpty();
    }

    @Test
    @DisplayName(
            "RequestSave defers across SPACE_COMBAT, SPACE_COMBAT_RESULT, GROUND_ASSIGNMENT, GROUND_COMBAT, GROUND_COMBAT_RESULT, FACTION_ELIMINATED, line 32, and Scene 5, flushing on DismissAlienScene")
    void saveRequestsDeferAcrossEveryCombatNoticeAndScene5BoundaryAndFlushOnCommandRoomReturn() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        PlayerFleet strike = strongStrikeFleet("Strike", LYRAE_7, 12, 60, 0);
        var rig = buildLeagueRig(
                catalogue,
                List.of(strike),
                6,
                true,
                ResearchKnowledge.UNKNOWN,
                10_000,
                0,
                SpaceLocalState.initial(),
                new ScriptedRandom());

        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.InitiateGroundAssault("1", LYRAE_7.taggedKey()));
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.SPACE_COMBAT);
        assertDeferredSaveInitial(rig, 2, "defer-space-combat");

        stepSpaceUntilResult(rig);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        assertSaveRemainsDeferred(rig, 2, "defer-space-combat", 3, "defer-space-result");

        SpaceCombatView.SpaceCombatResultView sp =
                active(rig).economy().spaceCombat().result();
        assertApplied(rig, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
        assertSaveRemainsDeferred(rig, 2, "defer-space-combat", 4, "defer-ground-assign");

        assertApplied(rig, new GameCommand.StartGroundBattle());
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.GROUND_COMBAT);
        assertSaveRemainsDeferred(rig, 2, "defer-space-combat", 5, "defer-ground-combat");

        stepGroundUntilResult(rig);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
        assertSaveRemainsDeferred(rig, 2, "defer-space-combat", 6, "defer-ground-result");

        GroundCombatView.GroundCombatResultView gr =
                active(rig).economy().groundCombat().result();
        assertApplied(rig, new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()));
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.CampaignAlert.class,
                        a -> assertThat(a.kind()).isEqualTo("FACTION_ELIMINATED"));
        assertSaveRemainsDeferred(rig, 2, "defer-space-combat", 7, "defer-faction-elim");

        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        l -> assertThat(l.lineNumber()).isEqualTo(32));
        assertSaveRemainsDeferred(rig, 2, "defer-space-combat", 8, "defer-line-32");

        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(rig).economy().diplomacy().activeAlienScene()).isEqualTo(5);
        assertSaveRemainsDeferred(rig, 2, "defer-space-combat", 9, "defer-scene-5");

        // Dismiss Scene 5 -> settles Stage-6 COMMAND_ROOM and flushes the deferred save into Slot 2.
        assertApplied(rig, new GameCommand.DismissAlienScene());
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(rig.lock.supplyLocked(() -> rig.preState.saveRequestStatus()))
                .isInstanceOfSatisfying(
                        SaveRequestStatus.Written.class,
                        w -> assertThat(w.slotIndex()).isEqualTo(2));
        CampaignSnapshot flushed =
                ((SaveStorage.LoadResult.Loaded) rig.saves.read(new SaveSlot.ManualSlot(2), catalogue)).snapshot();
        assertThat(flushed.storyGrade()).isEqualTo(6);
        assertThat(flushed.activeScreen()).isEqualTo("COMMAND_ROOM");
        assertThat(flushed.universe().systems()).containsEntry(RIGEL, SystemKnowledge.DISCOVERED);

        // Fresh rig: RequestSave initiated directly on ALIEN_SCENE(5) also defers until DismissAlienScene.
        var scene5Rig = buildLeagueRig(
                catalogue,
                List.of(strongStrikeFleet("Strike", LYRAE_7, 12, 60, 0)),
                6,
                true,
                ResearchKnowledge.UNKNOWN,
                10_000,
                0,
                SpaceLocalState.initial(),
                new ScriptedRandom());
        conquerAndAckThroughLine32(scene5Rig, LYRAE_7);
        assertThat(screenOf(scene5Rig)).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(scene5Rig).economy().diplomacy().activeAlienScene()).isEqualTo(5);
        assertDeferredSaveInitial(scene5Rig, 4, "defer-directly-at-scene-5");
        assertApplied(scene5Rig, new GameCommand.DismissAlienScene());
        assertThat(scene5Rig.lock.supplyLocked(() -> scene5Rig.preState.saveRequestStatus()))
                .isInstanceOfSatisfying(
                        SaveRequestStatus.Written.class,
                        w -> assertThat(w.slotIndex()).isEqualTo(4));
        assertThat(scene5Rig.saves.hasSlot(new SaveSlot.ManualSlot(4))).isTrue();
    }

    private static void assertDeferredSaveInitial(TestRig rig, int slot, String requestId) {
        assertApplied(rig, new GameCommand.RequestSave(slot, requestId));
        SaveRequestStatus status = rig.lock.supplyLocked(() -> rig.preState.saveRequestStatus());
        assertThat(status).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(rig.saves.hasSlot(new SaveSlot.ManualSlot(slot))).isFalse();
    }

    private static void assertSaveRemainsDeferred(
            TestRig rig, int pendingSlot, String pendingRequestId, int blockedSlot, String blockedRequestId) {
        CommandDispatchResult repeat = submit(rig, new GameCommand.RequestSave(pendingSlot, pendingRequestId));
        assertThat(repeat).isInstanceOf(CommandDispatchResult.Observed.class);
        CommandDispatchResult second = submit(rig, new GameCommand.RequestSave(blockedSlot, blockedRequestId));
        assertThat(second)
                .isInstanceOfSatisfying(
                        CommandDispatchResult.Rejected.class,
                        r -> assertThat(r.reason()).isEqualTo(RejectionReason.SAVE_PENDING));
        assertThat(rig.lock.supplyLocked(() -> rig.preState.saveRequestStatus()))
                .isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(rig.saves.hasSlot(new SaveSlot.ManualSlot(pendingSlot))).isFalse();
    }

    private static void conquerAndAckThroughLine32(TestRig rig, BodyRef targetBody) {
        if (screenOf(rig) != NavigationScreen.STAR_MAP) {
            assertApplied(rig, new GameCommand.OpenStarMap());
        }
        assertApplied(rig, new GameCommand.InitiateGroundAssault("1", targetBody.taggedKey()));
        stepSpaceUntilResult(rig);
        SpaceCombatView.SpaceCombatResultView sp =
                active(rig).economy().spaceCombat().result();
        assertApplied(rig, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
        assertApplied(rig, new GameCommand.StartGroundBattle());
        stepGroundUntilResult(rig);
        GroundCombatView.GroundCombatResultView gr =
                active(rig).economy().groundCombat().result();
        assertApplied(rig, new GameCommand.EndGroundBattle(gr.battleId(), gr.resultId()));
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.CampaignAlert.class,
                        a -> assertThat(a.kind()).isEqualTo("FACTION_ELIMINATED"));
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        l -> assertThat(l.lineNumber()).isEqualTo(32));
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
    }

    private static void assertSpaceCombatResultIdempotent(TestRig rig, SpaceCombatView.SpaceCombatResultView expected) {
        Forces baselineForces = diagnostics(rig).strategic().forces();
        assertThat(active(rig).economy().spaceCombat().result()).isEqualTo(expected);
        assertRejected(rig, new GameCommand.StepSpaceCombat(40), RejectionReason.WRONG_PHASE);
        assertRejected(
                rig,
                new GameCommand.EndSpaceBattle(expected.battleId() + 1L, expected.resultId()),
                RejectionReason.INVALID_TARGET);
        assertRejected(
                rig,
                new GameCommand.EndSpaceBattle(expected.battleId(), expected.resultId() + 1L),
                RejectionReason.INVALID_TARGET);
        SpaceCombatView.SpaceCombatResultView repeated =
                active(rig).economy().spaceCombat().result();
        assertThat(repeated.playerLosses()).isEqualTo(expected.playerLosses());
        assertThat(repeated.hostileLosses()).isEqualTo(expected.hostileLosses());
        assertThat(diagnostics(rig).strategic().forces()).isEqualTo(baselineForces);
    }

    private static void assertGroundCombatResultIdempotent(
            TestRig rig, GroundCombatView.GroundCombatResultView expected) {
        Forces baselineForces = diagnostics(rig).strategic().forces();
        assertThat(active(rig).economy().groundCombat().result()).isEqualTo(expected);
        assertRejected(rig, new GameCommand.StepGroundCombat(20), RejectionReason.WRONG_PHASE);
        assertRejected(
                rig,
                new GameCommand.EndGroundBattle(expected.battleId() + 1L, expected.resultId()),
                RejectionReason.INVALID_TARGET);
        assertRejected(
                rig,
                new GameCommand.EndGroundBattle(expected.battleId(), expected.resultId() + 1L),
                RejectionReason.INVALID_TARGET);
        GroundCombatView.GroundCombatResultView repeated =
                active(rig).economy().groundCombat().result();
        assertThat(repeated.playerLosses()).isEqualTo(expected.playerLosses());
        assertThat(repeated.hostileLosses()).isEqualTo(expected.hostileLosses());
        assertThat(diagnostics(rig).strategic().forces()).isEqualTo(baselineForces);
    }

    private static void assertBystanderGarrisonsUntouched(Forces forces) {
        assertThat(forces.garrisonAt(ORIONIS_2)).isPresent().get().satisfies(g -> {
            assertThat(g.units().counts().get(UnitClass.HUNTER)).isEqualTo(1);
            assertThat(g.units().counts().get(UnitClass.TROOPER)).isEqualTo(2);
        });
        assertThat(forces.garrisonAt(LYRAE_3_M1)).isPresent().get().satisfies(g -> {
            assertThat(g.units().counts().get(UnitClass.HUNTER)).isEqualTo(1);
            assertThat(g.units().counts().get(UnitClass.TROOPER)).isEqualTo(1);
        });
        assertThat(forces.garrisonAt(LYRAE_3)).isPresent().get().satisfies(g -> {
            assertThat(g.units().counts().get(UnitClass.HUNTER)).isEqualTo(1);
            assertThat(g.units().counts().get(UnitClass.TROOPER)).isEqualTo(4);
        });
    }

    private static void assertPreResolutionWorldIntact(
            TestRig rig,
            FactionId owner,
            BodyRef body,
            ResearchKnowledge expectedCruiserKnowledge,
            int expectedCruiserStock) {
        CampaignView.Active view = active(rig);
        assertThat(view.storyGrade()).isEqualTo(5);
        assertThat(view.economy().starMap().systemKnowledge()).containsEntry("rigel", SystemKnowledge.HIDDEN);
        assertThat(view.economy().starMap().knownSystemIds()).doesNotContain("rigel");
        assertThat(researchProject(view, "cruiser").knowledge()).isEqualTo(expectedCruiserKnowledge);
        assertThat(manufacturingStock(view, "cruiser")).isEqualTo(expectedCruiserStock);
        Politics pol = diagnostics(rig).strategic().politics();
        Politics.Holding holding = holdingOf(pol, body).orElseThrow();
        assertThat(holding.owner()).isEqualTo(new Politics.Foreign(owner));
        assertThat(holding.principal()).isTrue();
        Politics.Faction faction = pol.faction(owner).orElseThrow();
        assertThat(faction.alive()).isTrue();
        assertThat(faction.relation()).isEqualTo(FactionRelation.HOSTILE);
    }

    private static TestRig buildLeagueRig(
            DefinitionCatalogue catalogue,
            List<PlayerFleet> fleets,
            int undorlingRelation,
            boolean undorlingAlive,
            ResearchKnowledge cruiserKnowledge,
            int cruiserWork,
            int cruiserStock,
            SpaceLocalState spaceLocal,
            ScriptedRandom random) {
        return buildLeagueRig(
                catalogue,
                fleets,
                undorlingRelation,
                undorlingAlive,
                cruiserKnowledge,
                cruiserWork,
                cruiserStock,
                spaceLocal,
                random,
                unitCounts(Map.of(UnitClass.HUNTER, 1, UnitClass.TROOPER, 2)));
    }

    private static TestRig buildLeagueRig(
            DefinitionCatalogue catalogue,
            List<PlayerFleet> fleets,
            int undorlingRelation,
            boolean undorlingAlive,
            ResearchKnowledge cruiserKnowledge,
            int cruiserWork,
            int cruiserStock,
            SpaceLocalState spaceLocal,
            ScriptedRandom random,
            UnitCounts lyrae7Garrison) {
        var holdings = new ArrayList<Politics.Holding>();
        holdings.add(new Politics.Holding(HOME, new Politics.Player(), true));
        holdings.add(new Politics.Holding(ORIONIS_3, new Politics.Player(), false));
        holdings.add(new Politics.Holding(LYRAE_5, new Politics.Player(), false));
        holdings.add(new Politics.Holding(LYRAE_7, new Politics.Foreign(LISONIAN), true));
        holdings.add(new Politics.Holding(ORIONIS_2, new Politics.Foreign(LISONIAN), false));
        holdings.add(new Politics.Holding(LYRAE_3_M1, new Politics.Foreign(LISONIAN), false));
        if (undorlingAlive) {
            holdings.add(new Politics.Holding(LYRAE_3, new Politics.Foreign(UNDORLING), true));
        } else {
            holdings.add(new Politics.Holding(LYRAE_3, new Politics.Player(), false));
        }

        Politics politics = leaguePolitics(undorlingAlive, undorlingRelation, true, 2, false, -1, holdings);

        var garrisons = new ArrayList<Garrison>();
        garrisons.add(new Garrison(LYRAE_7, lyrae7Garrison));
        garrisons.add(new Garrison(ORIONIS_2, unitCounts(Map.of(UnitClass.HUNTER, 1, UnitClass.TROOPER, 2))));
        garrisons.add(new Garrison(LYRAE_3_M1, unitCounts(Map.of(UnitClass.HUNTER, 1, UnitClass.TROOPER, 1))));
        if (undorlingAlive) {
            garrisons.add(new Garrison(LYRAE_3, unitCounts(Map.of(UnitClass.HUNTER, 1, UnitClass.TROOPER, 4))));
        }

        var foreigns = new ArrayList<OrderedEntityRegistry.Entry<ForeignForce>>();
        foreigns.add(new OrderedEntityRegistry.Entry<>(
                EntityId.scoped(EntityKind.FOREIGN_FORCE, LISONIAN.value(), 1L),
                new ForeignForce(
                        Optional.of(LYRAE_7),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.NONE,
                        0,
                        0,
                        unitCounts(Map.of(UnitClass.HUNTER, 1, UnitClass.TROOPER, 1)))));
        if (undorlingAlive) {
            foreigns.add(new OrderedEntityRegistry.Entry<>(
                    EntityId.scoped(EntityKind.FOREIGN_FORCE, UNDORLING.value(), 1L),
                    new ForeignForce(
                            Optional.of(LYRAE_7),
                            ForeignForceMission.ASSAULT,
                            ForeignForceActivity.STATIONED,
                            ForeignForceMission.NONE,
                            0,
                            0,
                            unitCounts(Map.of(UnitClass.HUNTER, 1)))));
            foreigns.add(new OrderedEntityRegistry.Entry<>(
                    EntityId.scoped(EntityKind.FOREIGN_FORCE, UNDORLING.value(), 2L),
                    new ForeignForce(
                            Optional.of(LYRAE_7),
                            ForeignForceMission.ASSAULT,
                            ForeignForceActivity.STATIONED,
                            ForeignForceMission.NONE,
                            0,
                            0,
                            unitCounts(Map.of(UnitClass.TROOPER, 5)))));
        } else {
            foreigns.add(new OrderedEntityRegistry.Entry<>(
                    EntityId.scoped(EntityKind.FOREIGN_FORCE, UNDORLING.value(), 1L),
                    new ForeignForce(
                            Optional.empty(),
                            ForeignForceMission.NONE,
                            ForeignForceActivity.DORMANT,
                            ForeignForceMission.NONE,
                            0,
                            0,
                            UnitCounts.zero())));
            foreigns.add(new OrderedEntityRegistry.Entry<>(
                    EntityId.scoped(EntityKind.FOREIGN_FORCE, UNDORLING.value(), 2L),
                    new ForeignForce(
                            Optional.empty(),
                            ForeignForceMission.NONE,
                            ForeignForceActivity.DORMANT,
                            ForeignForceMission.NONE,
                            0,
                            0,
                            UnitCounts.zero())));
        }

        var fleetEntries = new ArrayList<OrderedEntityRegistry.Entry<PlayerFleet>>();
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

        var forces = new Forces(
                localEntries,
                garrisons,
                foreigns,
                fleetEntries,
                1L,
                Map.of(LISONIAN, 1L, UNDORLING, 2L),
                pfSeq,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.None(),
                List.of());

        var sysKnow = new LinkedHashMap<SystemId, SystemKnowledge>();
        for (SystemDefinition sys : catalogue.systems()) {
            sysKnow.put(
                    sys.id(),
                    RIGEL.equals(sys.id()) || "sun".equals(sys.id().value())
                            ? SystemKnowledge.HIDDEN
                            : SystemKnowledge.EXPLORED);
        }
        var planetKnow = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        var bodyKnow = new ArrayList<BodyKnowledge>();
        for (BodyDefinition bd : catalogue.bodies()) {
            BodyRef ref = bd.location();
            if (ref instanceof BodyRef.Planet planet) {
                planetKnow.put(
                        planet,
                        sysKnow.getOrDefault(planet.system(), SystemKnowledge.HIDDEN)
                                        .isOpen()
                                ? PlanetKnowledge.EXPLORED
                                : PlanetKnowledge.HIDDEN);
            }
            int info = (LYRAE_7.equals(ref) || LYRAE_3_M1.equals(ref) || LYRAE_3.equals(ref)) ? 45 : 0;
            bodyKnow.add(new BodyKnowledge(ref, info > 0, info, false));
        }

        var techStates = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionDefinition inv : catalogue.inventions()) {
            if (CRUISER.equals(inv.id())) {
                techStates.put(inv.id(), cruiserKnowledge);
                researchWork.put(inv.id().value(), cruiserWork);
            } else {
                techStates.put(inv.id(), ResearchKnowledge.DONE);
                researchWork.put(inv.id().value(), 0);
            }
        }
        var itemStock = new LinkedHashMap<String, Integer>();
        if (cruiserStock > 0) {
            itemStock.put("cruiser", cruiserStock);
        }

        var colonies = new LinkedHashMap<BodyRef, ColonyState>();
        colonies.put(HOME, ColonyState.founded(10_000, 20, 3, 25.0, ColonyHazardState.NONE));
        colonies.put(ORIONIS_3, ColonyState.founded(4_000, 20, 3, 25.0, ColonyHazardState.NONE));
        colonies.put(LYRAE_5, ColonyState.founded(4_000, 20, 3, 25.0, ColonyHazardState.NONE));
        if (!undorlingAlive) {
            colonies.put(LYRAE_3, ColonyState.founded(4_000, 20, 3, 25.0, ColonyHazardState.NONE));
        }

        var colonyEntries = new ArrayList<OpeningRecords.Colony>();
        var colonyDetails = new ArrayList<ColonyDetail>();
        RetainedEconomyState.exportColonies(colonies, colonyEntries, colonyDetails);

        var appointments = new EnumMap<StaffRole, String>(StaffRole.class);
        appointments.put(StaffRole.PILOT, "julie-anne-roxford");
        appointments.put(StaffRole.BUILDER, "william-forbs");
        appointments.put(StaffRole.FIGHTER, "kyle-douglas");
        appointments.put(StaffRole.DEVELOPER, "thomas-dempsey");
        var exp = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole role : StaffRole.values()) {
            exp.put(role, 80);
        }
        var personnelSnap = new PersonnelSnapshot(
                appointments, exp, new DisciplineLevels(6, 6, 6, 4), List.of(), Optional.empty(), 0);
        var slSnap =
                new SpaceLocalSnapshot(spaceLocal.activeJobs(), spaceLocal.localFlags(), Optional.empty(), List.of());

        var clocks = StoryClockState.builder()
                .morgrulBeaten(true)
                .antaresDestroyed(true)
                .leagueFirstAttackDone(true)
                .build();
        var economy = new RetainedEconomyState(
                0,
                Map.of(),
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
                "1",
                "",
                clocks,
                new SettledInteraction.None(),
                LYRAE.value(),
                List.of());
        var availStrings = new EnumMap<LocalActor, Integer>(LocalActor.class);
        availStrings.putAll(spaceLocal.availabilityMap());
        var records = new OpeningRecords(
                colonyEntries,
                List.of(),
                Map.of(),
                List.of(),
                researchWork,
                Map.of(),
                Map.of(),
                itemStock,
                availStrings);
        var strategic = new StrategicState(politics, forces, records, economy);
        var init = new InitialisedCampaign(
                UUID.nameUUIDFromBytes("league-resolution-test".getBytes()),
                HeroId.HERO_ONE,
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                random,
                6_000,
                new GameDate(2929, 6, 1, 0),
                0,
                250_000L,
                OreAmounts.ZERO,
                100,
                5,
                new UniverseKnowledge(Map.of(), sysKnow, planetKnow, bodyKnow),
                OrderedEntityRegistry.create(EntityKind.FACILITY),
                new TechnologyIdeas(
                        catalogue.inventions().stream()
                                .map(InventionDefinition::id)
                                .toList(),
                        techStates),
                strategic);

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

    private static Politics leaguePolitics(
            boolean undorlingAlive,
            int undorlingRelation,
            boolean lisonianAlive,
            int lisonianRelation,
            boolean hirachiAlive,
            int hirachiRelation) {
        var holdings = new ArrayList<Politics.Holding>();
        holdings.add(new Politics.Holding(HOME, new Politics.Player(), true));
        if (lisonianAlive) {
            holdings.add(new Politics.Holding(LYRAE_7, new Politics.Foreign(LISONIAN), true));
        }
        if (undorlingAlive) {
            holdings.add(new Politics.Holding(LYRAE_3, new Politics.Foreign(UNDORLING), true));
        }
        if (hirachiAlive) {
            holdings.add(new Politics.Holding(LYRAE_5, new Politics.Foreign(HIRACHI), true));
        }
        return leaguePolitics(
                undorlingAlive,
                undorlingRelation,
                lisonianAlive,
                lisonianRelation,
                hirachiAlive,
                hirachiRelation,
                holdings);
    }

    private static Politics leaguePolitics(
            boolean undorlingAlive,
            int undorlingRelation,
            boolean lisonianAlive,
            int lisonianRelation,
            boolean hirachiAlive,
            int hirachiRelation,
            List<Politics.Holding> holdings) {
        List<Politics.Faction> factions = List.of(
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
                        lisonianAlive ? Optional.of(LYRAE_7) : Optional.empty(),
                        lisonianAlive,
                        toRelation(lisonianRelation),
                        lisonianAlive ? 10 : 0,
                        Set.of(UnitClass.HUNTER),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        UNDORLING,
                        undorlingAlive ? Optional.of(LYRAE_3) : Optional.empty(),
                        undorlingAlive,
                        toRelation(undorlingRelation),
                        undorlingAlive ? 10 : 0,
                        Set.of(UnitClass.HUNTER),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        HIRACHI,
                        hirachiAlive ? Optional.of(LYRAE_5) : Optional.empty(),
                        hirachiAlive,
                        toRelation(hirachiRelation),
                        hirachiAlive ? 10 : 0,
                        Set.of(UnitClass.HUNTER),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        DRUEDIAN,
                        Optional.empty(),
                        false,
                        FactionRelation.ELIMINATED,
                        0,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        SYONIAN,
                        Optional.of(RIGEL_2),
                        true,
                        FactionRelation.ALLIED,
                        10,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        EARTHLING,
                        Optional.empty(),
                        true,
                        FactionRelation.HOSTILE,
                        10,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE));
        return new Politics(holdings, factions);
    }

    private static PlayerFleet strongStrikeFleet(String name, BodyRef body, int destroyers, int tanks, int troopers) {
        FleetComposition comp = FleetComposition.empty()
                .withSlot(0, 2, new FleetUnitSlot(destroyers, 0, destroyers * 2, destroyers * 4, 0))
                .withSlot(1, 0, new FleetUnitSlot(troopers, troopers, 0, 0, 0))
                .withSlot(1, 1, new FleetUnitSlot(tanks, tanks * 3, tanks, 0, 0));
        return new PlayerFleet(
                name,
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(body),
                0,
                0,
                0,
                comp,
                FleetCargo.empty());
    }

    private static UnitCounts unitCounts(Map<UnitClass, Integer> overrides) {
        var counts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            counts.put(uc, overrides.getOrDefault(uc, 0));
        }
        return new UnitCounts(counts);
    }

    private static int defenderTotal(GroundCombatView.PendingGroundAssignmentView assign) {
        return assign.defenderSlots().stream()
                .mapToInt(GroundCombatView.GroundSlotView::count)
                .sum();
    }

    private static PlayerFleetView findFleet(CampaignView.Active active, String fleetId) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> fleetId.equals(f.id()))
                .findFirst()
                .orElseThrow();
    }

    private static Optional<Politics.Holding> holdingOf(Politics politics, BodyRef body) {
        return politics.ownership().stream().filter(h -> h.body().equals(body)).findFirst();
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

    private static int manufacturingQueue(CampaignView.Active active, String recipeId) {
        return active.economy().manufacturing().entries().stream()
                .filter(e -> recipeId.equals(e.recipeId()))
                .findFirst()
                .orElseThrow()
                .queue();
    }

    private static long facilitiesCount(TestRig rig, BodyRef body, FacilityTypeId typeId) {
        return rig.lock.supplyLocked(() -> rig.campaign.facilities().orderedEntries().stream()
                .filter(e ->
                        e.value().site().body().equals(body) && e.value().type().equals(typeId))
                .count());
    }

    private static void stepSpaceUntilResult(TestRig rig) {
        for (int i = 0; i < 400; i++) {
            if (screenOf(rig) == NavigationScreen.SPACE_COMBAT_RESULT) {
                return;
            }
            assertApplied(rig, new GameCommand.StepSpaceCombat(40));
        }
        throw new AssertionError("Expected SPACE_COMBAT_RESULT");
    }

    private static void stepGroundUntilResult(TestRig rig) {
        for (int i = 0; i < 600; i++) {
            if (screenOf(rig) == NavigationScreen.GROUND_COMBAT_RESULT) {
                return;
            }
            assertApplied(rig, new GameCommand.StepGroundCombat(20));
        }
        throw new AssertionError("Expected GROUND_COMBAT_RESULT");
    }

    private static void advanceHoursUntil(TestRig rig, int maxHours, BooleanSupplier cond) {
        for (int h = 0; h < maxHours; h++) {
            if (cond.getAsBoolean()) {
                return;
            }
            assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int t = 0; t < 40; t++) {
                if (!(active(rig).pendingNotice() instanceof PendingNoticeView.None)) {
                    assertApplied(
                            rig,
                            new GameCommand.AcknowledgeNotice(
                                    noticeIdOf(active(rig).pendingNotice())));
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
        assertThat(cond.getAsBoolean()).isTrue();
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
        return rig.lock.supplyLocked(() -> rig.campaign.diagnostics());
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

    private enum MemberPredicateState {
        DEAD_ELIMINATED(false, -1, true),
        DEAD_ALLIED_HISTORY(false, 6, true),
        LIVING_ALLIED(true, 6, true),
        LIVING_HOSTILE(true, 2, false),
        LIVING_UNCONTACTED(true, 0, false);

        final boolean alive;
        final int relation;
        final boolean qualifiesAsRemainingMember;

        MemberPredicateState(boolean alive, int relation, boolean qualifiesAsRemainingMember) {
            this.alive = alive;
            this.relation = relation;
            this.qualifiesAsRemainingMember = qualifiesAsRemainingMember;
        }
    }

    @ParameterizedTest(name = "principal={0}, others=[{1}, {2}, {3}] -> qualifies={4}")
    @MethodSource("leaguePredicateMatrix")
    @DisplayName(
            "HourSequence.qualifiesForLeagueResolution evaluates the exact 4-member League matrix and rejects non-League principals")
    void qualifiesForLeagueResolutionMatchesExhaustiveMemberMatrix(
            FactionId principal,
            MemberPredicateState m0,
            MemberPredicateState m1,
            MemberPredicateState m2,
            boolean expectedQualifies) {
        List<FactionId> league = List.of(LISONIAN, UNDORLING, HIRACHI, DRUEDIAN);
        var stateByFaction = new LinkedHashMap<FactionId, MemberPredicateState>();
        List<FactionId> others =
                league.stream().filter(f -> !f.equals(principal)).toList();
        if (others.size() == 3) {
            stateByFaction.put(principal, MemberPredicateState.LIVING_HOSTILE);
            stateByFaction.put(others.get(0), m0);
            stateByFaction.put(others.get(1), m1);
            stateByFaction.put(others.get(2), m2);
        } else {
            stateByFaction.put(LISONIAN, m0);
            stateByFaction.put(UNDORLING, m1);
            stateByFaction.put(HIRACHI, m2);
            stateByFaction.put(DRUEDIAN, MemberPredicateState.DEAD_ELIMINATED);
        }

        List<Politics.Faction> factions = List.of(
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
                        SYONIAN,
                        Optional.empty(),
                        true,
                        FactionRelation.UNCONTACTED,
                        0,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE),
                leagueFactionEntry(LISONIAN, LYRAE_7, stateByFaction.get(LISONIAN)),
                leagueFactionEntry(UNDORLING, LYRAE_3, stateByFaction.get(UNDORLING)),
                leagueFactionEntry(HIRACHI, LYRAE_5, stateByFaction.get(HIRACHI)),
                leagueFactionEntry(DRUEDIAN, ORIONIS_3, stateByFaction.get(DRUEDIAN)));

        var politics = new Politics(List.of(new Politics.Holding(HOME, new Politics.Player(), true)), factions);
        assertThat(HourSequence.qualifiesForLeagueResolution(politics, principal))
                .isEqualTo(expectedQualifies);
    }

    private static Politics.Faction leagueFactionEntry(FactionId id, BodyRef home, MemberPredicateState state) {
        return new Politics.Faction(
                id,
                state.alive ? Optional.of(home) : Optional.empty(),
                state.alive,
                toRelation(state.relation),
                state.alive ? 10 : 0,
                Set.of(UnitClass.HUNTER),
                0,
                IntelligenceReportLevel.NONE);
    }

    private static Stream<Arguments> leaguePredicateMatrix() {
        var cases = new ArrayList<Arguments>();
        List<FactionId> league = List.of(LISONIAN, UNDORLING, HIRACHI, DRUEDIAN);
        MemberPredicateState[] states = MemberPredicateState.values();
        for (FactionId principal : league) {
            for (MemberPredicateState s0 : states) {
                for (MemberPredicateState s1 : states) {
                    for (MemberPredicateState s2 : states) {
                        boolean expected = s0.qualifiesAsRemainingMember
                                && s1.qualifiesAsRemainingMember
                                && s2.qualifiesAsRemainingMember;
                        cases.add(Arguments.of(principal, s0, s1, s2, expected));
                    }
                }
            }
        }
        for (FactionId nonLeague : List.of(ERAN, PHELONIAN, KALL, MORGRUL, SYONIAN)) {
            cases.add(Arguments.of(
                    nonLeague,
                    MemberPredicateState.DEAD_ELIMINATED,
                    MemberPredicateState.DEAD_ELIMINATED,
                    MemberPredicateState.DEAD_ELIMINATED,
                    false));
        }
        return cases.stream();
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
