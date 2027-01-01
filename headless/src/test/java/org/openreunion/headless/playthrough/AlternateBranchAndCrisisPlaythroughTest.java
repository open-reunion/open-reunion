package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.Forces;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LeagueResolutionPolicy;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.LiberationPolicyConfig;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.HeroId;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Targeted deterministic alternate-branch and colony crisis verification suite using only already-exposed seeds and the
 * clean-room {@link ProceduralSyntheticMediaFixture} recipe (zero new seed contamination).
 */
class AlternateBranchAndCrisisPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final String HOME = "amnesty.p5";
    private static final String PHOENIX_1 = "phoenix.p1";
    private static final String ENERGY_SHIELD = "energy-shield";
    private static final List<String> ALL_LEAGUE_PRINCIPALS = List.of("orionis.p3", "lyrae.p5", "lyrae.p7", "lyrae.p3");
    private static final long RETIRED_HERO_TWO_SEED = 0x5E1F393AL;
    private static final long DIRECT_WAR_SEED = 3013L;
    private static final long CRISIS_SEED = 12_345L;
    private static final int FULL_STEP_BUDGET = 600_000;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Hero Two qualification branch completes full Act 1-5 campaign cleanly under SessionInvariantObserver")
    void heroTwoQualificationBranchReachesSettledVictoryWithCleanObserver() {
        var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("media-hero2"), CATALOGUE);
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(fixture.rootDir());
        PlaySession session = PlaySession.forMediaTesting(
                CATALOGUE,
                seed,
                prefs,
                fixture.recipe(),
                RETIRED_HERO_TWO_SEED,
                SaveStorage.unavailable(),
                () -> RETIRED_HERO_TWO_SEED);

        var collector = new CampaignDiagnosticCollector();
        var observer = new SessionInvariantObserver();
        var hook = PolicyRunHook.bounded(collector.andThen(observer));
        var policy = new LiberationPolicy(LiberationPolicyConfig.classicQualification(HeroId.HERO_TWO));

        RunResult victory = policy.advanceUntil(
                session,
                LiberationLandmark.VICTORY_ENDING,
                proj -> proj.activeScreen() == NavigationScreen.DEFEAT_ENDING,
                FULL_STEP_BUDGET,
                hook);
        assertThat(victory.stopped()).as(victory.detail()).isTrue();
        LiberationPlaythroughTest.assertSettledEarthVictory(session);
        assertThat(CampaignPlaythroughStages.activeCampaign(session).hero()).isEqualTo(HeroId.HERO_TWO);
        observer.verifyTerminalVictory(session);
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
        assertThat(collector.totalUnexpectedRejections())
                .as("Unexpected rejections: %s", collector.unexpectedRejections())
                .isZero();
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
    }

    @Test
    @DisplayName(
            "Direct-war Energy Shield branch skips Eran alliance, conquers all four League principals, powers Energy Shield, and passes SessionInvariantObserver")
    void directWarWithEnergyShieldBranchConquersAllFourPrincipalsWithCleanObserver() {
        var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("media-directwar"), CATALOGUE);
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOn())
                .withMediaDirectory(fixture.rootDir());
        PlaySession session = PlaySession.forMediaTesting(
                CATALOGUE,
                seed,
                prefs,
                fixture.recipe(),
                DIRECT_WAR_SEED,
                new InMemorySaveStorage(),
                () -> DIRECT_WAR_SEED);

        var collector = new CampaignDiagnosticCollector();
        var observer = new SessionInvariantObserver();
        var hook = PolicyRunHook.bounded(collector.andThen(observer));
        LiberationPolicyConfig directWarConfig = LiberationPolicyConfig.builder()
                .hero(HeroId.HERO_TWO)
                .buildEnergyShield(true)
                .eranAlliance(false)
                .leagueConquestOrder(LeagueResolutionPolicy.DIRECT_WAR_CONQUEST_ORDER)
                .exerciseEnhancedImprovements(true)
                .qualificationMode(true)
                .policyId("direct-war-shield-qual-hero2")
                .build();
        var policy = new LiberationPolicy(directWarConfig);

        RunResult victory = policy.advanceUntil(
                session,
                LiberationLandmark.VICTORY_ENDING,
                proj -> proj.activeScreen() == NavigationScreen.DEFEAT_ENDING,
                FULL_STEP_BUDGET,
                hook);
        assertThat(victory.stopped()).as(victory.detail()).isTrue();
        LiberationPlaythroughTest.assertSettledEarthVictory(session);

        CampaignView.Active endActive = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(endActive.economy().spaceLocal().hasFlag(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED))
                .as("Direct-war route must skip the Eran Undorling alliance")
                .isFalse();
        for (String principalId : ALL_LEAGUE_PRINCIPALS) {
            assertThat(LiberationPlaythroughTest.bodyView(endActive, principalId)
                            .ownedByPlayer())
                    .as("Direct-war route must conquer League principal %s", principalId)
                    .isTrue();
        }
        long poweredShields = endActive.economy().facilities().stream()
                .filter(f -> HOME.equals(f.bodyId())
                        && ENERGY_SHIELD.equals(f.typeId())
                        && f.remainingWork() == 0
                        && f.powered())
                .count();
        assertThat(poweredShields).as("Home must power >= 1 Energy Shield").isPositive();

        observer.verifyTerminalVictory(session);
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
        assertThat(collector.totalUnexpectedRejections())
                .as("Unexpected rejections: %s", collector.unexpectedRejections())
                .isZero();
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
    }

    @Test
    @DisplayName(
            "Kall betrayal (Q1) turns Kall HOSTILE while alliance preservation (Q2-Q4-Q5) keeps Kall ALLIED past betrayal hour with clean observer")
    void kallBetrayalVsAllianceBranchesDivergeCleanlyWithObserverClean() throws IOException {
        var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("media-kall"), CATALOGUE);
        NewGameSeed phoenixSeed = seedPhoenixApproachControl();
        var storage = new InMemorySaveStorage();
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(fixture.rootDir());

        // Set up pre-talk drifting-ship save on phoenix.p1.
        PlaySession prep = PlaySession.forMediaTesting(
                CATALOGUE, phoenixSeed, prefs, fixture.recipe(), CRISIS_SEED, storage, () -> CRISIS_SEED);
        CampaignPlaythroughStages.startNewCampaign(prep, HeroId.HERO_ONE);
        CampaignPlaythroughStages.apply(prep, new GameCommand.OpenCampaignDisk());
        CampaignPlaythroughStages.apply(prep, new GameCommand.RequestSave(4, "kall-unlock"));
        CampaignSnapshot unlockedRaw =
                ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(4), CATALOGUE)).snapshot();
        Forces rawForces = unlockedRaw.strategic().forces();
        Forces unlockedForces = Forces.builder()
                .localForces(rawForces.localForces())
                .garrisons(rawForces.garrisons())
                .foreignForces(rawForces.foreignForces())
                .playerFleets(rawForces.playerFleets())
                .localAllocator(rawForces.localAllocator())
                .foreignAllocators(rawForces.foreignAllocators())
                .playerFleetAllocator(rawForces.playerFleetAllocator())
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, false, false, false))
                .pendingLaunch(rawForces.pendingLaunch())
                .build();
        storage.write(
                new SaveSlot.ManualSlot(4),
                SaveKind.MANUAL,
                cloneSnapshotWith(
                        unlockedRaw, unlockedForces, unlockedRaw.strategic().economy()));
        CampaignPlaythroughStages.apply(prep, new GameCommand.OpenCampaignDisk());
        CampaignPlaythroughStages.apply(prep, new GameCommand.LoadSave(new SaveSlot.ManualSlot(4)));

        CampaignPlaythroughStages.apply(prep, new GameCommand.OpenPersonnel());
        CampaignPlaythroughStages.apply(prep, new GameCommand.HireCandidate("jack-benson"));
        CampaignPlaythroughStages.apply(prep, new GameCommand.OpenShipInfo());
        CampaignPlaythroughStages.apply(prep, new GameCommand.OpenNewFleetEditor());
        CampaignPlaythroughStages.apply(prep, new GameCommand.SetNewFleetEditorName("Phoenix Scout"));
        CampaignPlaythroughStages.apply(prep, new GameCommand.CommitNewFleetGroup());
        String fleetId = CampaignPlaythroughStages.activeCampaign(prep)
                .economy()
                .fleets()
                .selectedMobileFleetId();
        CampaignPlaythroughStages.apply(prep, new GameCommand.OpenFleetControl());
        CampaignPlaythroughStages.apply(prep, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
        CampaignPlaythroughStages.apply(prep, new GameCommand.SelectFleetGroup(fleetId));
        CampaignPlaythroughStages.apply(prep, new GameCommand.OpenGroupComposition(false));
        CampaignPlaythroughStages.apply(
                prep, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.SPACE_SHIPS, 0, 1));
        CampaignPlaythroughStages.apply(
                prep, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.SPACE_SHIPS, 2, 1));
        CampaignPlaythroughStages.apply(prep, new GameCommand.OpenFleetControl());
        CampaignPlaythroughStages.apply(prep, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
        CampaignPlaythroughStages.apply(prep, new GameCommand.OpenDestinationPicker());
        CampaignPlaythroughStages.apply(prep, new GameCommand.OrderFleetMove(fleetId, PHOENIX_1));
        CampaignPlaythroughStages.apply(prep, new GameCommand.ReturnToCommandRoom());

        advanceUntilFleetReaches(prep, 800, fleetId);
        CampaignPlaythroughStages.apply(prep, new GameCommand.OpenCampaignDisk());
        CampaignPlaythroughStages.apply(prep, new GameCommand.RequestSave(5, "kall-pre-talk"));
        CampaignSnapshot rawSnap =
                ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(5), CATALOGUE)).snapshot();
        StoryClockState armedClocks = rawSnap.strategic().economy().storyClocks().toBuilder()
                .driftingShipDone(true)
                .driftingShipArmed(true)
                .kallFirstClockDone(true)
                .kallTurnTimer(25)
                .morgrulAttack3Timer(300)
                .build();
        RetainedEconomyState armedEco = rawSnap.strategic().economy().toBuilder()
                .starterTasks(List.of())
                .storyClocks(armedClocks)
                .build();
        storage.write(
                new SaveSlot.ManualSlot(5),
                SaveKind.MANUAL,
                cloneSnapshotWith(rawSnap, rawSnap.strategic().forces(), armedEco));

        // Branch A (betrayal): Q1 immediate exit leaves kallTurnCancelled=false; advance until Kall flips HOSTILE.
        var obsA = new SessionInvariantObserver();
        var hookA = PolicyRunHook.bounded(obsA);
        PlaySession branchA = PlaySession.forMediaTesting(
                CATALOGUE, phoenixSeed, prefs, fixture.recipe(), CRISIS_SEED + 11, storage, () -> CRISIS_SEED + 11);
        CampaignPlaythroughStages.apply(branchA, new GameCommand.OpenEntryDisk());
        CampaignPlaythroughStages.apply(branchA, new GameCommand.LoadSave(new SaveSlot.ManualSlot(5)));
        obsA.onReload(branchA.gateway().readProjection());
        advanceUntilLine18(branchA, hookA);
        exec(branchA, new GameCommand.AnswerAlienTalk(1), hookA);
        exec(branchA, new GameCommand.AcknowledgeAlienTalkReply(), hookA);
        assertThat(branchA.campaignDiagnostics()
                        .orElseThrow()
                        .strategic()
                        .economy()
                        .storyClocks()
                        .kallTurnCancelled())
                .isFalse();
        int betrayalHour = -1;
        for (int h = 0; h < 120; h++) {
            stepHourAckingNotices(branchA, hookA);
            FactionRelation rel = relationOf(branchA, "kall");
            if (rel == FactionRelation.HOSTILE) {
                betrayalHour = CampaignPlaythroughStages.activeCampaign(branchA).elapsedHours();
                break;
            }
        }
        assertThat(betrayalHour)
                .as("Branch A (Q1) must trigger Kall betrayal to HOSTILE")
                .isPositive();
        assertThat(obsA.isClean())
                .as("Branch A violations: %s", obsA.violations())
                .isTrue();
        assertThat(branchA.gateway().readProjection().health()).isEqualTo(SessionHealth.HEALTHY);

        // Branch B (alliance preserved): Q2 -> Q4 -> Q5 cancels Kall betrayal; advance well past betrayalHour.
        var obsB = new SessionInvariantObserver();
        var hookB = PolicyRunHook.bounded(obsB);
        PlaySession branchB = PlaySession.forMediaTesting(
                CATALOGUE, phoenixSeed, prefs, fixture.recipe(), CRISIS_SEED + 12, storage, () -> CRISIS_SEED + 12);
        CampaignPlaythroughStages.apply(branchB, new GameCommand.OpenEntryDisk());
        CampaignPlaythroughStages.apply(branchB, new GameCommand.LoadSave(new SaveSlot.ManualSlot(5)));
        obsB.onReload(branchB.gateway().readProjection());
        advanceUntilLine18(branchB, hookB);
        exec(branchB, new GameCommand.AnswerAlienTalk(2), hookB);
        exec(branchB, new GameCommand.AcknowledgeAlienTalkReply(), hookB);
        exec(branchB, new GameCommand.AnswerAlienTalk(4), hookB);
        exec(branchB, new GameCommand.AcknowledgeAlienTalkReply(), hookB);
        exec(branchB, new GameCommand.AnswerAlienTalk(5), hookB);
        exec(branchB, new GameCommand.AcknowledgeAlienTalkReply(), hookB);
        StoryClockState clocksB = branchB.campaignDiagnostics()
                .orElseThrow()
                .strategic()
                .economy()
                .storyClocks();
        assertThat(clocksB.kallTurnCancelled()).isTrue();
        assertThat(clocksB.kallTurnTimer()).isZero();
        while (CampaignPlaythroughStages.activeCampaign(branchB).elapsedHours() <= betrayalHour + 48) {
            stepHourAckingNotices(branchB, hookB);
        }
        assertThat(relationOf(branchB, "kall"))
                .as("Branch B (Q2-Q4-Q5) must keep Kall ALLIED past betrayal hour")
                .isNotEqualTo(FactionRelation.HOSTILE);
        assertThat(obsB.isClean())
                .as("Branch B violations: %s", obsB.violations())
                .isTrue();
        assertThat(branchB.gateway().readProjection().health()).isEqualTo(SessionHealth.HEALTHY);
    }

    @Test
    @DisplayName(
            "Live destructive meteor drives New Earth morale into [-10.0, 0.0) notice window cleanly under SessionInvariantObserver and recovers")
    void destructiveMeteorNoticeNegativeMoraleWindowAndRecoveryStayInvariantClean() throws IOException {
        var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("media-meteor"), CATALOGUE);
        NewGameSeed meteorSeed = seedHomeWithMeteorAndLowMorale();
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(fixture.rootDir());

        // Demolish morale-boosting leisure/church/park and hold tax=7 across already-exposed seeds so a live meteor
        // hits while morale is in [0.0, 9.9], exercising the unclamped [-10.0, 0.0) notice window directly while
        // staying well below FIRST_REVOLT_HOUR (120).
        List<Long> meteorSeeds = ExposedSeedsRegistry.allExposedSeeds().stream()
                .sorted()
                .limit(60)
                .toList();
        boolean observedNegativeMeteor = false;
        PlaySession session = null;
        SessionInvariantObserver observer = null;
        PolicyRunHook hook = null;
        var hitMorales = new ArrayList<Double>();
        for (long candidateSeed : meteorSeeds) {
            session = PlaySession.forMediaTesting(
                    CATALOGUE,
                    meteorSeed,
                    prefs,
                    fixture.recipe(),
                    candidateSeed,
                    SaveStorage.unavailable(),
                    () -> candidateSeed);
            CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
            observer = new SessionInvariantObserver();
            hook = PolicyRunHook.bounded(observer);
            exec(session, new GameCommand.OpenColonySurface(), hook);
            for (FacilityView f : CampaignPlaythroughStages.activeCampaign(session).economy().facilities().stream()
                    .filter(fac -> HOME.equals(fac.bodyId()))
                    .filter(fac -> "leisure-centre".equals(fac.typeId())
                            || "church".equals(fac.typeId())
                            || "park".equals(fac.typeId()))
                    .toList()) {
                exec(session, new GameCommand.DemolishFacility(f.facilityId(), HOME), hook);
            }
            exec(session, new GameCommand.OpenColonyInfo(), hook);
            exec(session, new GameCommand.SetColonyTax(HOME, 7), hook);
            exec(session, new GameCommand.ReturnToCommandRoom(), hook);

            for (int h = 0; h < 72 && !observedNegativeMeteor; h++) {
                exec(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), hook);
                exec(session, new GameCommand.AdvanceOpportunity(Phase.WAITING), hook);
                for (int n = 0; n < 64; n++) {
                    SessionProjection proj = session.gateway().readProjection();
                    if (!(proj.campaign() instanceof CampaignView.Active active)) {
                        break;
                    }
                    PendingNoticeView pn = active.pendingNotice();
                    if (pn instanceof PendingNoticeView.None) {
                        break;
                    }
                    if (pn instanceof PendingNoticeView.CivilNotice civil
                            && HOME.equals(civil.bodyId())
                            && "METEOR_DESTRUCTIVE".equals(civil.kind())) {
                        double morale = homeBody(active).morale();
                        hitMorales.add(morale);
                        assertThat(morale)
                                .as("Destructive meteor notice morale must be in [-10.0, 69.0]")
                                .isBetween(-10.0, 69.0);
                        if (morale < 0.0) {
                            observedNegativeMeteor = true;
                        }
                    }
                    exec(session, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)), hook);
                }
                SessionProjection afterProj = session.gateway().readProjection();
                assertThat(afterProj.health()).isEqualTo(SessionHealth.HEALTHY);
                if (afterProj.activeScreen() == NavigationScreen.DEFEAT_ENDING
                        || !(afterProj.campaign() instanceof CampaignView.Active afterActive)
                        || homeBody(afterActive).population() <= 0) {
                    break;
                }
            }
            if (observedNegativeMeteor) {
                break;
            }
        }
        assertThat(session.gateway().readProjection().activeScreen())
                .as("New Earth must survive the meteor window without revolting")
                .isNotEqualTo(NavigationScreen.DEFEAT_ENDING);
        BodyEconomyView endMeteorHome = homeBody(CampaignPlaythroughStages.activeCampaign(session));
        assertThat(endMeteorHome.founded()).isTrue();
        assertThat(observedNegativeMeteor)
                .as(
                        "Expected live METEOR_DESTRUCTIVE notice with morale in [-10.0, 0.0); hitMorales=%s, pop=%d, morale=%.2f, hour=%d",
                        hitMorales,
                        endMeteorHome.population(),
                        endMeteorHome.morale(),
                        CampaignPlaythroughStages.activeCampaign(session).elapsedHours())
                .isTrue();
        assertThat(observer.verifiedInvariants()).contains("CIVIL_METEOR_MORALE_BOUNDS");
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();

        // Lower tax to 0, rebuild morale-boosting (and any meteor-damaged food/housing) facilities, and recover.
        exec(session, new GameCommand.OpenColonyInfo(), hook);
        exec(session, new GameCommand.SetColonyTax(HOME, 0), hook);
        exec(session, new GameCommand.OpenPersonnel(), hook);
        assertThat(exec(session, new GameCommand.HireCandidate("arwen-nielson"), hook)
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        exec(session, new GameCommand.OpenColonySurface(), hook);
        if (findHomeFacility(session, "builder-plant") == null) {
            placeFirstValid(session, "builder-plant", hook);
        }
        if (findHomeFacility(session, "vehicle-plant") == null) {
            placeFirstValid(session, "vehicle-plant", hook);
        }
        boolean rebuiltLeisure = placeFirstValid(session, "leisure-centre", hook);
        boolean rebuiltPark = placeFirstValid(session, "park", hook);
        boolean rebuiltChurch = placeFirstValid(session, "church", hook);
        assertThat(rebuiltLeisure || rebuiltPark || rebuiltChurch)
                .as(
                        "Must rebuild at least one morale facility on New Earth; credits=%d, homeFacilities=%s",
                        CampaignPlaythroughStages.activeCampaign(session)
                                .resources()
                                .credits(),
                        CampaignPlaythroughStages.activeCampaign(session).economy().facilities().stream()
                                .filter(f -> HOME.equals(f.bodyId()))
                                .map(f -> f.typeId() + "@" + f.column() + "," + f.row() + "(rem=" + f.remainingWork()
                                        + ")")
                                .toList())
                .isTrue();
        if (endMeteorHome.foodShortage()) {
            assertThat(placeFirstValid(session, "farm", hook))
                    .as("Must rebuild farm after meteor food shortage")
                    .isTrue();
        }
        if (endMeteorHome.housingShortage()) {
            assertThat(placeFirstValid(session, "housing", hook))
                    .as("Must rebuild housing after meteor housing shortage")
                    .isTrue();
        }
        exec(session, new GameCommand.ReturnToCommandRoom(), hook);
        for (int h = 0; h < 200; h++) {
            stepHourAckingNotices(session, hook);
        }
        assertThat(session.gateway().readProjection().activeScreen())
                .as("New Earth must survive meteor recovery without revolting")
                .isNotEqualTo(NavigationScreen.DEFEAT_ENDING);
        BodyEconomyView recoveredHome = homeBody(CampaignPlaythroughStages.activeCampaign(session));
        assertThat(recoveredHome.founded()).isTrue();
        assertThat(recoveredHome.morale())
                .as("Morale must recover after lowering tax and rebuilding facilities")
                .isGreaterThan(20.0);
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
        assertThat(session.gateway().readProjection().health()).isEqualTo(SessionHealth.HEALTHY);
    }

    @Test
    @DisplayName("Colony disease outbreak triggers MEDICINE/HOSPITAL pressure and clears cleanly upon rebuilding")
    void colonyDiseaseOutbreakAndRecoveryStayInvariantClean() throws IOException {
        var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("media-disease"), CATALOGUE);
        NewGameSeed diseaseSeed = seedHomeWithActiveDisease();
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(fixture.rootDir());
        PlaySession session = PlaySession.forMediaTesting(
                CATALOGUE,
                diseaseSeed,
                prefs,
                fixture.recipe(),
                CRISIS_SEED,
                SaveStorage.unavailable(),
                () -> CRISIS_SEED);
        CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);

        var observer = new SessionInvariantObserver();
        var hook = PolicyRunHook.bounded(observer);

        // Demolish starting medicine-plant so active disease triggers medicine shortage cleanly.
        exec(session, new GameCommand.OpenColonySurface(), hook);
        FacilityView medPlant = findHomeFacility(session, "medicine-plant");
        assertThat(medPlant).isNotNull();
        assertThat(exec(session, new GameCommand.DemolishFacility(medPlant.facilityId(), HOME), hook)
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        exec(session, new GameCommand.ReturnToCommandRoom(), hook);

        boolean sawDiseaseAndMedicineShortage = false;
        for (int h = 0; h < 96 && !sawDiseaseAndMedicineShortage; h++) {
            stepHourAckingNotices(session, hook);
            BodyEconomyView home = homeBody(CampaignPlaythroughStages.activeCampaign(session));
            if (home.diseaseActive() && home.medicineShortage()) {
                sawDiseaseAndMedicineShortage = true;
            }
        }
        assertThat(sawDiseaseAndMedicineShortage)
                .as(
                        "Expected active disease + medicine shortage on New Earth; home=%s",
                        homeBody(CampaignPlaythroughStages.activeCampaign(session)))
                .isTrue();
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();

        // Rebuild medicine-plant + extra hospital (requires a hired Builder) and verify shortages clear.
        exec(session, new GameCommand.OpenPersonnel(), hook);
        assertThat(exec(session, new GameCommand.HireCandidate("arwen-nielson"), hook)
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        exec(session, new GameCommand.OpenColonySurface(), hook);
        assertThat(placeFirstValid(session, "medicine-plant", hook))
                .as("Must rebuild medicine-plant on New Earth")
                .isTrue();
        assertThat(placeFirstValid(session, "hospital", hook))
                .as("Must rebuild hospital on New Earth")
                .isTrue();
        exec(session, new GameCommand.ReturnToCommandRoom(), hook);

        for (int h = 0; h < 200; h++) {
            stepHourAckingNotices(session, hook);
            BodyEconomyView home = homeBody(CampaignPlaythroughStages.activeCampaign(session));
            if (!home.medicineShortage() && !home.hospitalShortage()) {
                break;
            }
        }
        BodyEconomyView recovered = homeBody(CampaignPlaythroughStages.activeCampaign(session));
        assertThat(recovered.medicineShortage())
                .as("Medicine shortage must clear after rebuild")
                .isFalse();
        assertThat(recovered.hospitalShortage())
                .as("Hospital shortage must clear after rebuild")
                .isFalse();
        assertThat(recovered.population()).isPositive();
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
        assertThat(session.gateway().readProjection().health()).isEqualTo(SessionHealth.HEALTHY);
    }

    @Test
    @DisplayName(
            "Colony food and housing shortages trigger civil notices cleanly and recover when rebuilt under SessionInvariantObserver")
    void colonyFoodAndHousingShortageAndRecoveryStayInvariantClean() {
        var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("media-shortage"), CATALOGUE);
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(fixture.rootDir());
        PlaySession session = PlaySession.forMediaTesting(
                CATALOGUE, seed, prefs, fixture.recipe(), CRISIS_SEED, SaveStorage.unavailable(), () -> CRISIS_SEED);
        CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);

        var observer = new SessionInvariantObserver();
        var hook = PolicyRunHook.bounded(observer);

        // Demolish farm, food-resources, and housing to trigger both food and housing shortages.
        exec(session, new GameCommand.OpenColonySurface(), hook);
        List<FacilityView> toDemolish =
                CampaignPlaythroughStages.activeCampaign(session).economy().facilities().stream()
                        .filter(f -> HOME.equals(f.bodyId()))
                        .filter(f -> "farm".equals(f.typeId())
                                || "food-resources".equals(f.typeId())
                                || "housing".equals(f.typeId()))
                        .toList();
        assertThat(toDemolish).isNotEmpty();
        for (FacilityView f : toDemolish) {
            assertThat(exec(session, new GameCommand.DemolishFacility(f.facilityId(), HOME), hook)
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        exec(session, new GameCommand.ReturnToCommandRoom(), hook);

        boolean sawFoodNotice = false;
        boolean sawHousingNotice = false;
        boolean sawBothShortages = false;
        for (int h = 0; h < 24 && (!sawBothShortages || !sawFoodNotice || !sawHousingNotice); h++) {
            exec(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), hook);
            exec(session, new GameCommand.AdvanceOpportunity(Phase.WAITING), hook);
            for (int n = 0; n < 64; n++) {
                CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
                PendingNoticeView pn = active.pendingNotice();
                if (pn instanceof PendingNoticeView.None) {
                    break;
                }
                if (pn instanceof PendingNoticeView.CivilNotice civil && HOME.equals(civil.bodyId())) {
                    if ("FOOD".equals(civil.kind())) {
                        sawFoodNotice = true;
                    }
                    if ("HOUSING".equals(civil.kind())) {
                        sawHousingNotice = true;
                    }
                }
                exec(session, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)), hook);
            }
            BodyEconomyView home = homeBody(CampaignPlaythroughStages.activeCampaign(session));
            if (home.foodShortage() && home.housingShortage()) {
                sawBothShortages = true;
            }
        }
        assertThat(sawBothShortages)
                .as(
                        "Expected simultaneous food and housing shortage; home=%s",
                        homeBody(CampaignPlaythroughStages.activeCampaign(session)))
                .isTrue();
        assertThat(sawFoodNotice).as("Expected FOOD civil notice").isTrue();
        assertThat(sawHousingNotice).as("Expected HOUSING civil notice").isTrue();
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
        double troughMorale =
                homeBody(CampaignPlaythroughStages.activeCampaign(session)).morale();

        // Rebuild food-resources, farm, and housing facilities (requires a hired Builder) and wait for recovery.
        exec(session, new GameCommand.OpenPersonnel(), hook);
        assertThat(exec(session, new GameCommand.HireCandidate("arwen-nielson"), hook)
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        exec(session, new GameCommand.OpenColonySurface(), hook);
        assertThat(placeFirstValid(session, "food-resources", hook))
                .as("Must rebuild food-resources")
                .isTrue();
        assertThat(placeFirstValid(session, "farm", hook))
                .as("Must rebuild farm")
                .isTrue();
        for (int i = 0; i < 4; i++) {
            assertThat(placeFirstValid(session, "housing", hook))
                    .as("Must rebuild housing #%d", i + 1)
                    .isTrue();
        }
        exec(session, new GameCommand.ReturnToCommandRoom(), hook);

        for (int h = 0; h < 240; h++) {
            stepHourAckingNotices(session, hook);
            troughMorale = Math.min(
                    troughMorale,
                    homeBody(CampaignPlaythroughStages.activeCampaign(session)).morale());
        }
        BodyEconomyView recovered = homeBody(CampaignPlaythroughStages.activeCampaign(session));
        assertThat(recovered.foodShortage())
                .as("Food shortage must clear after rebuild")
                .isFalse();
        assertThat(recovered.housingShortage())
                .as("Housing shortage must clear after rebuild")
                .isFalse();
        assertThat(recovered.morale())
                .as("Morale should recover above shortage trough")
                .isGreaterThan(troughMorale);
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
        assertThat(session.gateway().readProjection().health()).isEqualTo(SessionHealth.HEALTHY);
    }

    private static NewGameSeed seedHomeWithMeteorAndLowMorale() throws IOException {
        String raw = loadStandardJson();
        String patched = replaceRequired(
                raw,
                "(\"body\": \"amnesty\\.p5\",\\s*\"founded\": true,\\s*\"population\": 30000,\\s*\"development\": 40,\\s*\"tax\": 3,\\s*\"morale\": )\"4049000000000000\",\\s*\"hazard\": \\{ \"kind\": \"none\" \\}",
                "$1\"4008000000000000\", \"hazard\": { \"kind\": \"meteor-capable\" }");
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static NewGameSeed seedHomeWithActiveDisease() throws IOException {
        String raw = loadStandardJson();
        String patched = replaceRequired(
                raw,
                "(\"body\": \"amnesty\\.p5\",\\s*\"founded\": true,\\s*\"population\": 30000,\\s*\"development\": 40,\\s*\"tax\": 3,\\s*\"morale\": \"4049000000000000\",\\s*\"hazard\": )\\{ \"kind\": \"none\" \\}",
                "$1{ \"kind\": \"active-disease\", \"daysRemaining\": 1 }");
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static NewGameSeed seedPhoenixApproachControl() throws IOException {
        String raw = loadStandardJson();
        String patched = replaceRequired(
                raw,
                "\"phoenix\": \"discovered\",\\s*\"mirach\": \"hidden\",",
                "\"phoenix\": \"explored\",\n        \"mirach\": \"hidden\",");
        patched = replaceRequired(
                patched, "\"phoenix\\.p1\": \"discoverable-observatory-or-fleet\",", "\"phoenix.p1\": \"explored\",");
        patched = replaceRequired(patched, "(\"body\": \"phoenix\\.p1\",\\s*\"surveyed\": )false", "$1true");
        patched = replaceRequired(patched, "(\"id\": \"hunter\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched = replaceRequired(patched, "(\"id\": \"destroyer\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched = replaceRequired(patched, "(\"id\": \"hyperspace-drive\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched = replaceRequired(
                patched,
                "(\"stores\": \\{[^\\}]*\"homeOres\": \\{[^\\}]*\\},\\s*\"remoteOres\": \\[\\],\\s*\"items\": \\{[^\\}]*)\"hunter\": 0,",
                "$1\"hunter\": 2,");
        patched = replaceRequired(
                patched,
                "(\"stores\": \\{[^\\}]*\"homeOres\": \\{[^\\}]*\\},\\s*\"remoteOres\": \\[\\],\\s*\"items\": \\{[^\\}]*)\"destroyer\": 0,",
                "$1\"destroyer\": 1,");
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static String loadStandardJson() throws IOException {
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String replaceRequired(String input, String regex, String replacement) {
        String out = input.replaceFirst(regex, replacement);
        if (Objects.equals(input, out)) {
            throw new IllegalStateException("Expected regex to match seed JSON: " + regex);
        }
        return out;
    }

    private static CampaignSnapshot cloneSnapshotWith(
            CampaignSnapshot raw, Forces forces, RetainedEconomyState economy) {
        return new CampaignSnapshot(
                raw.campaignId(),
                raw.capturedRevision(),
                raw.heroId(),
                raw.improvements(),
                raw.ruleSetId(),
                raw.ruleSetRevision(),
                raw.catalogueSetId(),
                raw.catalogueFingerprint(),
                raw.date(),
                raw.opportunityCounter(),
                raw.continuation(),
                raw.admittedPhase(),
                raw.admittedContext(),
                raw.activeScreen(),
                raw.credits(),
                raw.homeOres(),
                raw.productionRate(),
                raw.storyGrade(),
                raw.sampledDeadline(),
                raw.elapsedHours(),
                raw.universe(),
                raw.facilities(),
                raw.facilityAllocatorLastSequence(),
                raw.inventions(),
                raw.noticeAllocatorLastSequence(),
                new StrategicState(
                        raw.strategic().politics(), forces, raw.strategic().records(), economy));
    }

    private static boolean placeFirstValid(PlaySession session, String typeId, PolicyRunHook hook) {
        for (int row = 1; row <= 38; row++) {
            for (int col = 1; col <= 62; col++) {
                var before = session.gateway().readProjection();
                var cmd = new GameCommand.PlaceFacility(typeId, HOME, col, row, false);
                CommandOutcome out = CampaignPlaythroughStages.submitRaw(session, cmd);
                hook.record(cmd, before, out, out.status() == CommandStatus.REJECTED);
                if (out.status() == CommandStatus.APPLIED) {
                    return true;
                }
            }
        }
        return false;
    }

    private static FacilityView findHomeFacility(PlaySession session, String typeId) {
        return CampaignPlaythroughStages.activeCampaign(session).economy().facilities().stream()
                .filter(f -> HOME.equals(f.bodyId()) && typeId.equals(f.typeId()))
                .findFirst()
                .orElse(null);
    }

    private static BodyEconomyView homeBody(CampaignView.Active active) {
        return active.economy().body(HOME).orElseThrow();
    }

    private static FactionRelation relationOf(PlaySession session, String factionId) {
        return CampaignPlaythroughStages.activeCampaign(session).economy().diplomacy().contactedFactions().stream()
                .filter(f -> factionId.equals(f.factionId()))
                .map(ContactedFactionView::relation)
                .findFirst()
                .orElse(FactionRelation.UNCONTACTED);
    }

    private static void advanceUntilFleetReaches(PlaySession session, int maxHours, String fleetId) {
        for (int guard = 0; guard < maxHours * 8; guard++) {
            SessionProjection proj = session.gateway().readProjection();
            if (proj.activeScreen() == NavigationScreen.ALIEN_SCENE) {
                CampaignPlaythroughStages.apply(session, new GameCommand.DismissAlienScene());
                continue;
            }
            if (proj.campaign() instanceof CampaignView.Active active) {
                PendingNoticeView pn = active.pendingNotice();
                if (!(pn instanceof PendingNoticeView.None)) {
                    CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
                    continue;
                }
                boolean arrived = active.economy().fleets().playerFleets().stream()
                        .filter(f -> fleetId.equals(f.id()))
                        .anyMatch(f -> f.estimatedRemainingHours() <= 1 && PHOENIX_1.equals(f.targetBodyId()));
                if (arrived) {
                    return;
                }
            }
            CampaignPlaythroughStages.apply(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private static void advanceUntilLine18(PlaySession session, PolicyRunHook hook) {
        for (int h = 0; h < 20; h++) {
            exec(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), hook);
            exec(session, new GameCommand.AdvanceOpportunity(Phase.WAITING), hook);
            for (int n = 0; n < 64; n++) {
                CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
                PendingNoticeView pn = active.pendingNotice();
                if (pn instanceof PendingNoticeView.None) {
                    break;
                }
                if (pn instanceof PendingNoticeView.StoryMessageLine msg && msg.lineNumber() == 18) {
                    exec(session, new GameCommand.AcknowledgeNotice(msg.noticeId()), hook);
                    return;
                }
                exec(session, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)), hook);
            }
        }
        throw new AssertionError("Did not observe StoryMessageLine 18 for Kall/Morgrul prisoner talk");
    }

    private static CommandOutcome exec(PlaySession session, GameCommand cmd, PolicyRunHook hook) {
        var before = session.gateway().readProjection();
        CommandOutcome out = CampaignPlaythroughStages.submitRaw(session, cmd);
        hook.record(cmd, before, out, false);
        return out;
    }

    private static void stepHourAckingNotices(PlaySession session, PolicyRunHook hook) {
        exec(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), hook);
        exec(session, new GameCommand.AdvanceOpportunity(Phase.WAITING), hook);
        for (int n = 0; n < 64; n++) {
            SessionProjection proj = session.gateway().readProjection();
            if (proj.activeScreen() == NavigationScreen.ALIEN_SCENE) {
                exec(session, new GameCommand.DismissAlienScene(), hook);
                continue;
            }
            if (!(proj.campaign() instanceof CampaignView.Active active)) {
                return;
            }
            PendingNoticeView pn = active.pendingNotice();
            if (pn instanceof PendingNoticeView.None) {
                return;
            }
            exec(session, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)), hook);
        }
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
}
