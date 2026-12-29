package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.RigelToEarthLandmark;
import org.openreunion.headless.RigelToEarthPolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceLocalView.LocalJobView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Shared-checkpoint bounded controls, branch comparisons, determinism checks, and step-budget checks for the
 * Rigel-to-Earth campaign progression, split from {@link RigelToEarthPlaythroughTest} so checkpoint controls run in a
 * separate Gradle test fork from the natural playthrough.
 */
class RigelToEarthControlsPlaythroughTest {
    private static final Object CHECKPOINT_LOCK = new Object();
    private static volatile SharedCheckpoints sharedCheckpoints;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void initialiseSharedCheckpoints() {
        ensureSharedCheckpoints();
    }

    @Test
    @DisplayName(
            "Bounded controls: Carrier at Rigel 2 causes no Syonian contact, uncontacted Sol recon caps below 40, and Earth Ground Assault rejects Info < 40, wrong fleet kind, and wrong target body before lawful SPACE_COMBAT staging")
    void rigelToEarthBoundedControls() {
        InMemorySaveStorage sharedSaves = ensureSharedCheckpoints();

        // 1. Carrier arrival at discovered Rigel 2 must NOT trigger Syonian first contact or reveal Sol.
        var carrierCtrlCtx = new PlaythroughScenarioContext(
                RigelToEarthPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(RigelToEarthPlaythroughTest.CATALOGUE),
                tempDir.resolve("ctrl-carrier-r2"),
                tempDir.resolve("ctrl-carrier-r2-saves"),
                new MediaBinding.Synthetic());
        InMemorySaveStorage carrierSaves = copySharedSaves(sharedSaves);
        PlaySession carrierSession = carrierCtrlCtx.createSyntheticLoadSession(111L, carrierSaves, () -> 111L);
        loadSlot(carrierSession, 2); // Pre-Syonian checkpoint: rigel.p2 discovered, syonian uncontacted.

        CampaignView.Active preCarrier = CampaignPlaythroughStages.activeCampaign(carrierSession);
        assertThat(preCarrier.economy().diplomacy().contactedFactions())
                .noneMatch(f -> "syonian".equals(f.factionId()));
        assertThat(preCarrier.economy().starMap().systemKnowledge()).containsEntry("sun", SystemKnowledge.HIDDEN);
        PlayerFleetView pathfinderAtHome = RigelToEarthPlaythroughTest.findFleetByName(preCarrier, "Pathfinder");
        if (pathfinderAtHome.status() == FleetStatus.DOCKED) {
            CampaignPlaythroughStages.apply(carrierSession, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(carrierSession, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            CampaignPlaythroughStages.apply(carrierSession, new GameCommand.SelectFleetGroup(pathfinderAtHome.id()));
            CampaignPlaythroughStages.apply(
                    carrierSession, new GameCommand.ToggleFleetLaunchOrDock(pathfinderAtHome.id()));
            CampaignPlaythroughStages.apply(carrierSession, new GameCommand.ReturnToCommandRoom());
        }
        CampaignPlaythroughStages.apply(carrierSession, new GameCommand.OpenFleetControl());
        CampaignPlaythroughStages.apply(carrierSession, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
        CampaignPlaythroughStages.apply(carrierSession, new GameCommand.SelectFleetGroup(pathfinderAtHome.id()));
        CampaignPlaythroughStages.apply(carrierSession, new GameCommand.OpenDestinationPicker());
        CommandOutcome hiddenSunOrder = CampaignPlaythroughStages.submitRaw(
                carrierSession, new GameCommand.OrderFleetInterstellarMove(pathfinderAtHome.id(), "sun"));
        assertThat(hiddenSunOrder.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(hiddenSunOrder.reason()).isEqualTo(RejectionReason.INVALID_TARGET);
        CampaignPlaythroughStages.apply(carrierSession, new GameCommand.CancelDestinationPicker());
        CampaignPlaythroughStages.apply(carrierSession, new GameCommand.ReturnToCommandRoom());

        // 1b. From Slot 1 (LEAGUE_RESOLVED), rigel.p2 == -4 refuses OrderFleetMove both before and after Mental
        // Radar reaches DONE while still undiscovered.
        var radarHiddenCtrlCtx = new PlaythroughScenarioContext(
                RigelToEarthPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(RigelToEarthPlaythroughTest.CATALOGUE),
                tempDir.resolve("ctrl-radar-r2-hidden"),
                tempDir.resolve("ctrl-radar-r2-hidden-saves"),
                new MediaBinding.Synthetic());
        InMemorySaveStorage radarHiddenSaves = copySharedSaves(sharedSaves);
        PlaySession radarHiddenSession =
                radarHiddenCtrlCtx.createSyntheticLoadSession(112L, radarHiddenSaves, () -> 112L);
        loadSlot(radarHiddenSession, 1);
        CampaignView.Active preRadarActive = CampaignPlaythroughStages.activeCampaign(radarHiddenSession);
        PlayerFleetView strikePreRadar = RigelToEarthPlaythroughTest.findFleetByName(preRadarActive, "Strike");
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.OpenFleetControl());
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.SelectFleetGroup(strikePreRadar.id()));
        if (strikePreRadar.status() == FleetStatus.DOCKED) {
            CampaignPlaythroughStages.apply(
                    radarHiddenSession, new GameCommand.ToggleFleetLaunchOrDock(strikePreRadar.id()));
        }
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.OpenDestinationPicker());
        CommandOutcome preRadarHiddenR2 = CampaignPlaythroughStages.submitRaw(
                radarHiddenSession, new GameCommand.OrderFleetMove(strikePreRadar.id(), "rigel.p2"));
        assertThat(preRadarHiddenR2.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(preRadarHiddenR2.reason()).isEqualTo(RejectionReason.INVALID_TARGET);
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.CancelDestinationPicker());
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.ReturnToCommandRoom());

        var hiddenRadarPolicy = new RigelToEarthPolicy();
        RunResult radarDoneWhileR2Hidden = hiddenRadarPolicy.advanceUntil(
                radarHiddenSession,
                RigelToEarthLandmark.SOL_REVEALED,
                proj -> proj.activeScreen() == NavigationScreen.COMMAND_ROOM
                        && proj.campaign() instanceof CampaignView.Active a
                        && a.pendingNotice() instanceof PendingNoticeView.None
                        && RigelToEarthPlaythroughTest.researchProject(a, "mental-radar")
                                        .knowledge()
                                == ResearchKnowledge.DONE
                        && a.knownBodies().stream().noneMatch(b -> "rigel.p2".equals(b.bodyId())),
                250_000);
        assertThat(radarDoneWhileR2Hidden.stopped())
                .as(radarDoneWhileR2Hidden.detail())
                .isTrue();
        assertThat(RigelToEarthPlaythroughTest.universePlanetKnowledge(radarHiddenSession, "rigel.p2"))
                .isEqualTo(PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR);
        CampaignView.Active radarDoneActive = CampaignPlaythroughStages.activeCampaign(radarHiddenSession);
        PlayerFleetView strikeAtRadarDone = RigelToEarthPlaythroughTest.findFleetByName(radarDoneActive, "Strike");
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.OpenFleetControl());
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.SelectFleetGroup(strikeAtRadarDone.id()));
        if (strikeAtRadarDone.status() == FleetStatus.DOCKED) {
            CampaignPlaythroughStages.apply(
                    radarHiddenSession, new GameCommand.ToggleFleetLaunchOrDock(strikeAtRadarDone.id()));
        }
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.OpenDestinationPicker());
        CommandOutcome postRadarHiddenR2 = CampaignPlaythroughStages.submitRaw(
                radarHiddenSession, new GameCommand.OrderFleetMove(strikeAtRadarDone.id(), "rigel.p2"));
        assertThat(postRadarHiddenR2.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(postRadarHiddenR2.reason()).isEqualTo(RejectionReason.INVALID_TARGET);
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.CancelDestinationPicker());
        CampaignPlaythroughStages.apply(radarHiddenSession, new GameCommand.ReturnToCommandRoom());

        orderInterstellarMove(carrierSession, pathfinderAtHome.id(), "rigel", "rigel.p2");
        advanceHoursSatisfying(carrierSession, 300, active -> {
            PlayerFleetView pf = RigelToEarthPlaythroughTest.findFleetByName(active, "Pathfinder");
            return pf.status() == FleetStatus.ORBITING && "rigel.p2".equals(pf.targetBodyId());
        });
        CampaignView.Active postCarrier = CampaignPlaythroughStages.activeCampaign(carrierSession);
        assertThat(postCarrier.economy().diplomacy().contactedFactions())
                .noneMatch(f -> "syonian".equals(f.factionId()));
        assertThat(postCarrier.economy().starMap().systemKnowledge()).containsEntry("sun", SystemKnowledge.HIDDEN);
        assertThat(postCarrier.economy().spaceLocal().availability().get(LocalActor.BOUNTY_HUNTER))
                .isEqualTo(1);

        // 2. Uncontacted Sol recon cap, premature Info < 40 assault refusal, wrong fleet kind/target refusals,
        // and lawful Earth Ground Assault SPACE_COMBAT staging (without resolving Earth conquest).
        var assaultCtrlCtx = new PlaythroughScenarioContext(
                RigelToEarthPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(RigelToEarthPlaythroughTest.CATALOGUE),
                tempDir.resolve("ctrl-assault"),
                tempDir.resolve("ctrl-assault-saves"),
                new MediaBinding.Synthetic());
        InMemorySaveStorage assaultSaves = copySharedSaves(sharedSaves);
        PlaySession session = assaultCtrlCtx.createSyntheticLoadSession(222L, assaultSaves, () -> 222L);
        loadSlot(session, 3); // SOL_REVEALED checkpoint

        CampaignView.Active solRevealedPreVisit = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(solRevealedPreVisit.economy().starMap().systemKnowledge())
                .containsEntry("sun", SystemKnowledge.DISCOVERED);
        PlayerFleetView strikeAtSolReveal = RigelToEarthPlaythroughTest.findFleetByName(solRevealedPreVisit, "Strike");
        boolean strikeWasDockedAtSolReveal = strikeAtSolReveal.status() == FleetStatus.DOCKED;
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
        CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
        CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(strikeAtSolReveal.id()));
        if (strikeWasDockedAtSolReveal) {
            CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(strikeAtSolReveal.id()));
        }
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
        CommandOutcome hiddenEarthMove = CampaignPlaythroughStages.submitRaw(
                session, new GameCommand.OrderFleetMove(strikeAtSolReveal.id(), "sun.p3"));
        assertThat(hiddenEarthMove.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(hiddenEarthMove.reason()).isEqualTo(RejectionReason.INVALID_TARGET);
        CampaignPlaythroughStages.apply(session, new GameCommand.CancelDestinationPicker());
        if (strikeWasDockedAtSolReveal) {
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(strikeAtSolReveal.id()));
            CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(strikeAtSolReveal.id()));
        }
        CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());

        var policy = new RigelToEarthPolicy();
        RunResult atCap = policy.advanceUntil(
                session,
                RigelToEarthLandmark.EARTH_CONTACTED,
                proj -> proj.activeScreen() == NavigationScreen.COMMAND_ROOM
                        && proj.campaign() instanceof CampaignView.Active a
                        && a.pendingNotice() instanceof PendingNoticeView.None
                        && a.economy()
                                .recon()
                                .bodySatellites()
                                .getOrDefault("sun.p3", SatelliteState.NONE)
                                .equals(SatelliteState.SPY)
                        && RigelToEarthPlaythroughTest.knownBodyInfo(a, "sun.p3") >= 31
                        && a.economy().diplomacy().contactedFactions().stream()
                                .noneMatch(f -> "earthling".equals(f.factionId())),
                200_000);
        assertThat(atCap.stopped()).as(atCap.detail()).isTrue();
        CampaignView.Active capStart = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(capStart.economy().diplomacy().contactedFactions())
                .noneMatch(f -> "earthling".equals(f.factionId()));
        assertThat(RigelToEarthPlaythroughTest.knownBodyInfo(capStart, "sun.p3"))
                .isBetween(31, 36);

        // Advance 48 hours while uncontacted -> recon must stabilise below 40 (never crossing 40 while relation == 0).
        int startHours = capStart.elapsedHours();
        advanceHoursSatisfying(session, 60, a -> a.elapsedHours() >= startHours + 48);
        int stabilisedInfo =
                RigelToEarthPlaythroughTest.knownBodyInfo(CampaignPlaythroughStages.activeCampaign(session), "sun.p3");
        assertThat(stabilisedInfo).isBetween(31, 36);
        int extraHours = CampaignPlaythroughStages.activeCampaign(session).elapsedHours();
        advanceHoursSatisfying(session, 30, a -> a.elapsedHours() >= extraHours + 24);
        assertThat(RigelToEarthPlaythroughTest.knownBodyInfo(
                        CampaignPlaythroughStages.activeCampaign(session), "sun.p3"))
                .isEqualTo(stabilisedInfo);

        // Continue to EARTH_CONTACTED (Earth info still < 40!).
        RunResult earthContacted = policy.advanceTo(session, RigelToEarthLandmark.EARTH_CONTACTED, 200_000);
        assertThat(earthContacted.stopped()).as(earthContacted.detail()).isTrue();
        CampaignView.Active atEarthContact = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(RigelToEarthPlaythroughTest.knownBodyInfo(atEarthContact, "sun.p3"))
                .isLessThan(40);
        PlayerFleetView strikeAtContact = RigelToEarthPlaythroughTest.findFleetByName(atEarthContact, "Strike");
        assertThat(strikeAtContact.targetBodyId()).isEqualTo("sun.p3");

        // Premature Ground Assault at Info < 40 must refuse cleanly without combat or ownership change.
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
        CommandOutcome prematureOut = CampaignPlaythroughStages.submitRaw(
                session, new GameCommand.InitiateGroundAssault(strikeAtContact.id(), "sun.p3"));
        assertThat(prematureOut.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(prematureOut.reason()).isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED);
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());

        // Advance to EARTH_ASSAULT_READY (Info >= 40).
        RunResult assaultReady = policy.advanceTo(session, RigelToEarthLandmark.EARTH_ASSAULT_READY, 200_000);
        assertThat(assaultReady.stopped()).as(assaultReady.detail()).isTrue();
        CampaignView.Active readyActive = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(RigelToEarthPlaythroughTest.knownBodyInfo(readyActive, "sun.p3"))
                .isGreaterThanOrEqualTo(40);

        PlayerFleetView pathfinderAtEarth = RigelToEarthPlaythroughTest.findFleetByName(readyActive, "Pathfinder");
        PlayerFleetView strikeAtEarth = RigelToEarthPlaythroughTest.findFleetByName(readyActive, "Strike");
        assertThat(pathfinderAtEarth.targetBodyId()).isEqualTo("sun.p3");

        CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
        // Wrong group kind (Carrier at sun.p3) must refuse.
        CommandOutcome wrongGroupOut = CampaignPlaythroughStages.submitRaw(
                session, new GameCommand.InitiateGroundAssault(pathfinderAtEarth.id(), "sun.p3"));
        assertThat(wrongGroupOut.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(wrongGroupOut.reason()).isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED);

        // Wrong target body (Strike orbiting sun.p3 targeting sun.p4) must refuse.
        CommandOutcome wrongTargetOut = CampaignPlaythroughStages.submitRaw(
                session, new GameCommand.InitiateGroundAssault(strikeAtEarth.id(), "sun.p4"));
        assertThat(wrongTargetOut.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(wrongTargetOut.reason()).isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED);

        // Lawful Ground Assault enters SPACE_COMBAT staging cleanly while keeping Earthlings alive and Earth foreign.
        CampaignPlaythroughStages.apply(session, new GameCommand.InitiateGroundAssault(strikeAtEarth.id(), "sun.p3"));
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);
        CampaignView.Active inCombat = CampaignPlaythroughStages.activeCampaign(session);
        ContactedFactionView earthling = RigelToEarthPlaythroughTest.findContact(inCombat, "earthling");
        assertThat(earthling.alive()).isTrue();
        assertThat(earthling.relation()).isEqualTo(FactionRelation.HOSTILE);
        assertThat(RigelToEarthPlaythroughTest.bodyView(inCombat, "sun.p3").ownedByPlayer())
                .isFalse();
    }

    @Test
    @DisplayName(
            "Optional Energy Shield comparison: withEnergyShield builds and powers a rank-3 Energy Shield facility on Home alongside late Cruiser/Plasma Gun/Missile Launcher kit, whereas default route keeps 0 Shield facilities with Energy Shield DONE")
    void optionalEnergyShieldRouteComparison() {
        InMemorySaveStorage sharedSaves = ensureSharedCheckpoints();

        var noShieldCtx = new PlaythroughScenarioContext(
                RigelToEarthPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(RigelToEarthPlaythroughTest.CATALOGUE),
                tempDir.resolve("cmp-noshield"),
                tempDir.resolve("cmp-noshield-saves"),
                new MediaBinding.Synthetic());
        var shieldCtx = new PlaythroughScenarioContext(
                RigelToEarthPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(RigelToEarthPlaythroughTest.CATALOGUE),
                tempDir.resolve("cmp-shield"),
                tempDir.resolve("cmp-shield-saves"),
                new MediaBinding.Synthetic());

        PlaySession noShieldSession =
                noShieldCtx.createSyntheticLoadSession(501L, copySharedSaves(sharedSaves), () -> 501L);
        PlaySession shieldSession =
                shieldCtx.createSyntheticLoadSession(501L, copySharedSaves(sharedSaves), () -> 501L);
        loadSlot(noShieldSession, 3); // SOL_REVEALED
        loadSlot(shieldSession, 3); // SOL_REVEALED

        RunResult noShieldRes =
                new RigelToEarthPolicy().advanceTo(noShieldSession, RigelToEarthLandmark.EARTH_ASSAULT_READY, 350_000);
        RunResult shieldRes = RigelToEarthPolicy.withEnergyShield()
                .advanceTo(shieldSession, RigelToEarthLandmark.EARTH_ASSAULT_READY, 350_000);
        assertThat(noShieldRes.stopped()).as(noShieldRes.detail()).isTrue();
        assertThat(shieldRes.stopped()).as(shieldRes.detail()).isTrue();

        CampaignView.Active noShieldActive = CampaignPlaythroughStages.activeCampaign(noShieldSession);
        CampaignView.Active shieldActive = CampaignPlaythroughStages.activeCampaign(shieldSession);

        assertThat(RigelToEarthPlaythroughTest.researchProject(noShieldActive, "energy-shield")
                        .knowledge())
                .isEqualTo(ResearchKnowledge.DONE);
        assertThat(RigelToEarthPlaythroughTest.researchProject(shieldActive, "energy-shield")
                        .knowledge())
                .isEqualTo(ResearchKnowledge.DONE);
        assertThat(noShieldActive.economy().facilities()).noneMatch(f -> "energy-shield".equals(f.typeId()));
        assertThat(shieldActive.economy().facilities()).anySatisfy(f -> {
            assertThat(f.bodyId()).isEqualTo("amnesty.p5");
            assertThat(f.typeId()).isEqualTo("energy-shield");
            assertThat(f.remainingWork()).isZero();
            assertThat(f.powered()).isTrue();
        });

        RigelToEarthPlaythroughTest.assertLateKitReadyOnStrike(noShieldActive);
        RigelToEarthPlaythroughTest.assertLateKitReadyOnStrike(shieldActive);
    }

    @Test
    @DisplayName(
            "Optional Bounty Hunter branch from EARTH_CONTACTED completes MKA gate, exercises refusal Menu 3 branch, debits 100k, survives busy save/restore without duplicate debit, clamps Earth garrison on expiry, and logs line 41")
    void bountyHunterBranchWithSaveRestoreAndEarthGarrisonClamp() {
        InMemorySaveStorage sharedSaves = ensureSharedCheckpoints();
        var improvements =
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true).with(Improvement.TRADE_ROUTES, true);
        var context = new PlaythroughScenarioContext(
                RigelToEarthPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(RigelToEarthPlaythroughTest.CATALOGUE),
                tempDir.resolve("bounty-branch"),
                tempDir.resolve("bounty-branch-saves"),
                new MediaBinding.Synthetic());
        InMemorySaveStorage saves = copySharedSaves(sharedSaves);
        PlaySession session = context.createSyntheticLoadSession(707L, saves, () -> 707L);
        loadSlot(session, 4); // EARTH_CONTACTED

        // Ensure treasury covers 100k MKA + 100k Bounty Hunter contract cleanly through natural tax/mining hours.
        advanceHoursSatisfying(session, 550, a -> a.resources().credits() >= 220_000L);

        CampaignView.Active preBounty = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(preBounty.economy().spaceLocal().availability().get(LocalActor.BOUNTY_HUNTER))
                .isEqualTo(2);
        assertThat(preBounty.economy().spaceLocal().availability().get(LocalActor.MKA_CONTACT))
                .isEqualTo(2);
        assertThat(preBounty.economy().spaceLocal().hasFlag(SpaceLocalFlag.BOUNTY_HUNTER_MET))
                .isFalse();
        assertThat(preBounty.economy().spaceLocal().hasFlag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED))
                .isFalse();
        assertThat(preBounty.economy().spaceLocal().hasFlag(SpaceLocalFlag.BOUNTY_HUNTER_REFUSED))
                .isFalse();

        Map<String, Integer> expectedInitialEarthGarrison = Map.of(
                "hunter", 80,
                "starfighter", 60,
                "destroyer", 4,
                "cruiser", 3,
                "trooper", 30,
                "battle-tank", 60,
                "aircraft", 50,
                "missile-launcher", 30);
        assertThat(earthGarrisonCounts(session)).containsAllEntriesOf(expectedInitialEarthGarrison);

        // 1. Initial Bounty Hunter visit opens Menu 1 (q1), sets localFlags[10] = true ("Stranger" -> "Bounty-Hunter").
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenSpaceLocal());
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertLocalMenu(session, "BOUNTY_HUNTER", 1, List.of(1));
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(1));
        assertThat(CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .spaceLocal()
                        .hasFlag(SpaceLocalFlag.BOUNTY_HUNTER_MET))
                .isTrue();
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());

        // 2. Without MKA completion (localFlags[6] == false), reopening opens Menu 6 (q7).
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertLocalMenu(session, "BOUNTY_HUNTER", 6, List.of(7));
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(7));
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());

        // 3. Complete MKA_CONTACT gate (q1 -> q2 -> q3 [-100k] -> q7 -> q9) setting localFlags[6] = true.
        long creditsBeforeMka =
                CampaignPlaythroughStages.activeCampaign(session).resources().credits();
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.MKA_CONTACT));
        assertLocalMenu(session, "MKA_CONTACT", 1, List.of(1));
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(1));
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
        assertLocalMenu(session, "MKA_CONTACT", 2, List.of(2));
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(2));
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
        assertLocalMenu(session, "MKA_CONTACT", 3, List.of(3, 4, 5));
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(3));
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
        assertLocalMenu(session, "MKA_CONTACT", 4, List.of(6, 7));
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(7));
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
        assertLocalMenu(session, "MKA_CONTACT", 5, List.of(8, 9, 10));
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(9));
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());

        CampaignView.Active afterMka = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(afterMka.resources().credits()).isEqualTo(creditsBeforeMka - 100_000L);
        assertThat(afterMka.economy().spaceLocal().hasFlag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED))
                .isTrue();
        assertThat(afterMka.economy().spaceLocal().availability().get(LocalActor.MKA_CONTACT))
                .isEqualTo(1);

        // 4. Reopen Bounty Hunter: Menu 2 -> Menu 4 -> Menu 5 -> refuse q5 (zero debit, sets flags[7]).
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertLocalMenu(session, "BOUNTY_HUNTER", 2, List.of(2));
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(2));
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
        assertLocalMenu(session, "BOUNTY_HUNTER", 4, List.of(3));
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(3));
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
        assertLocalMenu(session, "BOUNTY_HUNTER", 5, List.of(4, 5));
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(5));
        CampaignView.Active afterRefusal = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(afterRefusal.resources().credits()).isEqualTo(creditsBeforeMka - 100_000L);
        assertThat(afterRefusal.economy().spaceLocal().hasFlag(SpaceLocalFlag.BOUNTY_HUNTER_REFUSED))
                .isTrue();
        assertThat(afterRefusal.economy().spaceLocal().activeJobs()).isEmpty();
        assertThat(earthGarrisonCounts(session)).containsAllEntriesOf(expectedInitialEarthGarrison);
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());

        // 5. Reopen Bounty Hunter -> Menu 3 (q6): accept debits 100k and schedules deal 2 job (100..199h).
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertLocalMenu(session, "BOUNTY_HUNTER", 3, List.of(6));
        CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(6));
        CampaignView.Active afterAccept = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(afterAccept.resources().credits()).isEqualTo(creditsBeforeMka - 200_000L);
        assertThat(afterAccept.economy().spaceLocal().activeJobs())
                .singleElement()
                .satisfies(job -> {
                    assertThat(job.actor()).isEqualTo(LocalActor.BOUNTY_HUNTER);
                    assertThat(job).isInstanceOf(LocalJobView.BountyHunt.class);
                    assertThat(job.timerHours()).isBetween(100, 199);
                });
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());

        // Busy actor cannot be reopened while timerHours > 0.
        CommandOutcome busyReject =
                CampaignPlaythroughStages.submitRaw(session, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertThat(busyReject.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(busyReject.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
        CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());

        // 6. Save & restore while Bounty Hunter job is busy -> zero duplicate debit, matched expiry Earth clamp!
        Map<String, Integer> expectedClampedEarthGarrison = Map.of(
                "hunter", 60,
                "starfighter", 60,
                "destroyer", 3,
                "cruiser", 1,
                "trooper", 30,
                "battle-tank", 50,
                "aircraft", 40,
                "missile-launcher", 20);
        SaveCheckpoint.on(session, saves, context, "bounty-busy")
                .slot(5)
                .improvements(improvements)
                .mediaRecipe(RigelToEarthPlaythroughTest.RECIPE)
                .boundary(active -> {
                    assertThat(active.resources().credits()).isEqualTo(creditsBeforeMka - 200_000L);
                    assertThat(active.economy().spaceLocal().activeJobs())
                            .singleElement()
                            .satisfies(j -> assertThat(j.actor()).isEqualTo(LocalActor.BOUNTY_HUNTER));
                })
                .matchedContinuation((live, matched) -> {
                    long liveDrawsStart =
                            live.campaignDiagnostics().orElseThrow().gameplayDraws();
                    long matchedDrawsStart =
                            matched.campaignDiagnostics().orElseThrow().gameplayDraws();
                    // Busy reopen stays rejected after restore.
                    CampaignPlaythroughStages.apply(matched, new GameCommand.OpenSpaceLocal());
                    CommandOutcome restoredBusyReject = CampaignPlaythroughStages.submitRaw(
                            matched, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
                    assertThat(restoredBusyReject.status()).isEqualTo(CommandStatus.REJECTED);
                    assertThat(restoredBusyReject.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
                    CampaignPlaythroughStages.apply(matched, new GameCommand.ReturnToCommandRoom());

                    // Advance both to BountyReturned notice (pausing BEFORE acknowledging LocalJobReturned!).
                    advanceHoursToNotice(
                            live,
                            240,
                            n -> n instanceof PendingNoticeView.LocalJobReturned lr
                                    && "BOUNTY_RETURNED".equals(lr.kind()));
                    advanceHoursToNotice(
                            matched,
                            240,
                            n -> n instanceof PendingNoticeView.LocalJobReturned lr
                                    && "BOUNTY_RETURNED".equals(lr.kind()));

                    for (PlaySession branch : List.of(live, matched)) {
                        CampaignView.Active atNotice = CampaignPlaythroughStages.activeCampaign(branch);
                        assertThat(atNotice.pendingNotice())
                                .isInstanceOfSatisfying(
                                        PendingNoticeView.LocalJobReturned.class,
                                        lr -> assertThat(lr.kind()).isEqualTo("BOUNTY_RETURNED"));
                        assertThat(earthGarrisonCounts(branch)).containsAllEntriesOf(expectedClampedEarthGarrison);
                        assertThat(atNotice.economy()
                                        .spaceLocal()
                                        .availability()
                                        .get(LocalActor.BOUNTY_HUNTER))
                                .isEqualTo(1);
                        assertThat(atNotice.economy().spaceLocal().activeJobs()).isEmpty();
                        ContactedFactionView earthling = RigelToEarthPlaythroughTest.findContact(atNotice, "earthling");
                        assertThat(earthling.alive()).isTrue();
                        assertThat(earthling.relation()).isEqualTo(FactionRelation.HOSTILE);
                        assertThat(RigelToEarthPlaythroughTest.bodyView(atNotice, "sun.p3")
                                        .ownedByPlayer())
                                .isFalse();
                        // Earthling foreign mobile force 1 untouched
                        int force1Cruisers = branch
                                .campaignDiagnostics()
                                .orElseThrow()
                                .strategic()
                                .forces()
                                .foreignForces()
                                .stream()
                                .filter(e ->
                                        "earthling".equals(e.id().ownerScope()) && "1".equals(e.id().sequenceDecimal()))
                                .findFirst()
                                .orElseThrow()
                                .value()
                                .units()
                                .counts()
                                .entrySet()
                                .stream()
                                .filter(u -> "cruiser".equals(u.getKey().key()))
                                .mapToInt(Map.Entry::getValue)
                                .findFirst()
                                .orElse(0);
                        assertThat(force1Cruisers).isEqualTo(2);

                        // ACK LocalJobReturned -> logs Message line 41 with subject "earthling".
                        CampaignPlaythroughStages.acknowledgeNotice(
                                branch, atNotice.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                        assertThat(CampaignPlaythroughStages.activeCampaign(branch)
                                        .economy()
                                        .messages())
                                .anySatisfy(m -> {
                                    assertThat(m.kind()).isEqualTo("MESSAGE_LINE");
                                    assertThat(m.subjectId()).isEqualTo("earthling");
                                    assertThat(m.messageLine()).isEqualTo(41);
                                });
                    }
                    RigelToEarthPlaythroughTest.assertMatchedStateParity(
                            live, matched, liveDrawsStart, matchedDrawsStart);

                    // Advance 10 more hours -> no duplicate return or second garrison clamp.
                    int hoursAfterAck =
                            CampaignPlaythroughStages.activeCampaign(live).elapsedHours();
                    advanceHoursSatisfying(live, 20, a -> a.elapsedHours() >= hoursAfterAck + 10);
                    advanceHoursSatisfying(matched, 20, a -> a.elapsedHours() >= hoursAfterAck + 10);
                    assertThat(earthGarrisonCounts(live)).containsAllEntriesOf(expectedClampedEarthGarrison);
                    assertThat(earthGarrisonCounts(matched)).containsAllEntriesOf(expectedClampedEarthGarrison);
                    RigelToEarthPlaythroughTest.assertMatchedStateParity(
                            live, matched, liveDrawsStart, matchedDrawsStart);
                })
                .freshEntropy(divergent -> {
                    advanceHoursToNotice(
                            divergent,
                            240,
                            n -> n instanceof PendingNoticeView.LocalJobReturned lr
                                    && "BOUNTY_RETURNED".equals(lr.kind()));
                    assertThat(earthGarrisonCounts(divergent)).containsAllEntriesOf(expectedClampedEarthGarrison);
                })
                .verify();
    }

    @Test
    @DisplayName(
            "RigelToEarthPolicy emits identical command sequences from settled LEAGUE_RESOLVED checkpoint under distinct privileged RNG seeds and reports unmet landmarks on a 40-step budget")
    void rigelToEarthPolicyDeterminismAndStepBudgetExhaustion() {
        InMemorySaveStorage sharedSaves = ensureSharedCheckpoints();
        var seed = NewGameSeedLoader.loadStandard(RigelToEarthPlaythroughTest.CATALOGUE);
        var contextA = new PlaythroughScenarioContext(
                RigelToEarthPlaythroughTest.CATALOGUE,
                seed,
                tempDir.resolve("det-a"),
                tempDir.resolve("saves-a"),
                new MediaBinding.Synthetic());
        var contextB = new PlaythroughScenarioContext(
                RigelToEarthPlaythroughTest.CATALOGUE,
                seed,
                tempDir.resolve("det-b"),
                tempDir.resolve("saves-b"),
                new MediaBinding.Synthetic());
        var contextTight = new PlaythroughScenarioContext(
                RigelToEarthPlaythroughTest.CATALOGUE,
                seed,
                tempDir.resolve("det-tight"),
                tempDir.resolve("saves-tight"),
                new MediaBinding.Synthetic());

        InMemorySaveStorage storageA = copySharedSaves(sharedSaves);
        InMemorySaveStorage storageB = copySharedSaves(sharedSaves);
        InMemorySaveStorage storageTight = copySharedSaves(sharedSaves);

        PlaySession sessionA = contextA.createSyntheticLoadSession(101L, storageA, () -> 101L);
        PlaySession sessionB = contextB.createSyntheticLoadSession(909L, storageB, () -> 909L);
        PlaySession tightSession = contextTight.createSyntheticLoadSession(303L, storageTight, () -> 303L);
        loadSlot(sessionA, 1);
        loadSlot(sessionB, 1);
        loadSlot(tightSession, 1);

        var policyA = new RigelToEarthPolicy();
        var policyB = new RigelToEarthPolicy();
        RunResult runA = policyA.advanceUntil(
                sessionA,
                RigelToEarthLandmark.RIGEL_EXPLORED,
                proj -> proj.campaign() instanceof CampaignView.Active a
                        && "klaatoo"
                                .equals(a.economy().personnel().appointments().get(StaffRole.DEVELOPER))
                        && a.economy().fleets().playerFleets().stream()
                                .anyMatch(f -> "Strike".equals(f.name()) && "rigel".equals(f.targetSystemId())),
                25_000);
        RunResult runB = policyB.advanceUntil(
                sessionB,
                RigelToEarthLandmark.RIGEL_EXPLORED,
                proj -> proj.campaign() instanceof CampaignView.Active a
                        && "klaatoo"
                                .equals(a.economy().personnel().appointments().get(StaffRole.DEVELOPER))
                        && a.economy().fleets().playerFleets().stream()
                                .anyMatch(f -> "Strike".equals(f.name()) && "rigel".equals(f.targetSystemId())),
                25_000);
        assertThat(runA.stopped()).as(runA.detail()).isTrue();
        assertThat(runB.stopped()).as(runB.detail()).isTrue();
        assertThat(runA.commands()).isNotEmpty();
        assertThat(runA.commands()).isEqualTo(runB.commands());

        RunResult exhausted =
                new RigelToEarthPolicy().advanceTo(tightSession, RigelToEarthLandmark.EARTH_ASSAULT_READY, 40);
        assertThat(exhausted.stopped()).isFalse();
        assertThat(exhausted.detail()).contains("Step budget exhausted");
    }

    private static InMemorySaveStorage ensureSharedCheckpoints() {
        SharedCheckpoints existing = sharedCheckpoints;
        if (existing != null) {
            return unwrapSharedCheckpoints(existing);
        }
        synchronized (CHECKPOINT_LOCK) {
            if (sharedCheckpoints != null) {
                return unwrapSharedCheckpoints(sharedCheckpoints);
            }
            try {
                var storage = new InMemorySaveStorage();
                var improvements = ImprovementSelections.allOff()
                        .with(Improvement.AUTOSAVE, true)
                        .with(Improvement.TRADE_ROUTES, true);
                PlaySession session = PlaySession.forSyntheticTesting(
                        RigelToEarthPlaythroughTest.CATALOGUE,
                        NewGameSeedLoader.loadStandard(RigelToEarthPlaythroughTest.CATALOGUE),
                        improvements,
                        RigelToEarthPlaythroughTest.CAMPAIGN_SEED,
                        storage);
                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                var policy = new RigelToEarthPolicy();

                // Slot 1: LEAGUE_RESOLVED
                RunResult league = policy.advanceTo(session, RigelToEarthLandmark.LEAGUE_RESOLVED, 650_000);
                assertThat(league.stopped()).as(league.detail()).isTrue();
                saveSlot(session, 1, "league-resolved");

                // Slot 2: RADAR_RESEARCHED + Rigel 2 discovered BEFORE Syonian contact
                RunResult radarDiscovered = policy.advanceUntil(
                        session,
                        RigelToEarthLandmark.SYONIAN_TALK_READY,
                        proj -> proj.activeScreen() == NavigationScreen.COMMAND_ROOM
                                && proj.campaign() instanceof CampaignView.Active a
                                && a.pendingNotice() instanceof PendingNoticeView.None
                                && a.knownBodies().stream().anyMatch(b -> "rigel.p2".equals(b.bodyId()))
                                && a.economy().diplomacy().contactedFactions().stream()
                                        .noneMatch(f -> "syonian".equals(f.factionId()))
                                && a.economy().fleets().playerFleets().stream()
                                        .anyMatch(f -> "Pathfinder".equals(f.name())
                                                && "amnesty.p5".equals(f.targetBodyId())
                                                && f.status() != FleetStatus.IN_TRANSIT),
                        400_000);
                assertThat(radarDiscovered.stopped())
                        .as(radarDiscovered.detail())
                        .isTrue();
                saveSlot(session, 2, "rigel2-discovered");

                // Slot 3: SOL_REVEALED
                RunResult solRevealed = policy.advanceTo(session, RigelToEarthLandmark.SOL_REVEALED, 150_000);
                assertThat(solRevealed.stopped()).as(solRevealed.detail()).isTrue();
                saveSlot(session, 3, "sol-revealed");

                // Slot 4: EARTH_CONTACTED
                RunResult earthContacted = policy.advanceTo(session, RigelToEarthLandmark.EARTH_CONTACTED, 350_000);
                assertThat(earthContacted.stopped()).as(earthContacted.detail()).isTrue();
                saveSlot(session, 4, "earth-contacted");

                sharedCheckpoints = new SharedCheckpoints.Ready(storage);
                return storage;
            } catch (RuntimeException | Error failure) {
                sharedCheckpoints = new SharedCheckpoints.Failed(failure);
                throw failure;
            }
        }
    }

    private static InMemorySaveStorage unwrapSharedCheckpoints(SharedCheckpoints state) {
        return switch (state) {
            case SharedCheckpoints.Ready(InMemorySaveStorage saves) -> saves;
            case SharedCheckpoints.Failed(Throwable cause) ->
                throw new AssertionError("Shared checkpoint setup failed earlier", cause);
        };
    }

    private static InMemorySaveStorage copySharedSaves(InMemorySaveStorage source) {
        var target = new InMemorySaveStorage();
        for (int slotIndex = 1; slotIndex <= 4; slotIndex++) {
            var slot = new SaveSlot.ManualSlot(slotIndex);
            source.rawBytes(slot).ifPresent(bytes -> target.putRawBytes(slot, bytes));
        }
        return target;
    }

    private static void saveSlot(PlaySession session, int slot, String requestId) {
        CommandOutcome req = CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(slot, requestId));
        while (req.projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred) {
            req = CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        assertThat(req.projection().saveRequestStatus())
                .as("Shared checkpoint save slot %d (%s) must commit", slot, requestId)
                .isInstanceOf(SaveRequestStatus.Written.class);
    }

    private static void loadSlot(PlaySession session, int slot) {
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenEntryDisk());
        CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(slot)));
    }

    private static void orderInterstellarMove(PlaySession session, String fleetId, String systemId, String bodyId) {
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
        CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(fleetId));
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
        CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetInterstellarMove(fleetId, systemId));
        CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
        advanceHoursSatisfying(session, 240, a -> {
            PlayerFleetView f = findFleetById(a, fleetId);
            return f.status() != FleetStatus.IN_TRANSIT
                    && f.status() != FleetStatus.HYPERSPACE_JUMP
                    && f.status() != FleetStatus.APPROACHING_JUMP
                    && systemId.equals(f.targetSystemId());
        });
        if (!bodyId.equals(findFleetById(CampaignPlaythroughStages.activeCampaign(session), fleetId)
                .targetBodyId())) {
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
            CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(fleetId));
            CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
            CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(fleetId, bodyId));
            CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
        }
    }

    private static void advanceHoursSatisfying(
            PlaySession session, int maxHours, Predicate<CampaignView.Active> condition) {
        CampaignPlaythroughStages.advanceHoursUntil(
                session,
                maxHours,
                a -> condition.test(a) && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                new ArrayList<>());
    }

    private static void advanceHoursToNotice(PlaySession session, int maxHours, Predicate<PendingNoticeView> match) {
        for (int h = 0; h < maxHours; h++) {
            CampaignView.Active cur = CampaignPlaythroughStages.activeCampaign(session);
            if (!(cur.pendingNotice() instanceof PendingNoticeView.None)) {
                if (match.test(cur.pendingNotice())) {
                    return;
                }
                CampaignPlaythroughStages.acknowledgeNotice(
                        session, cur.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                continue;
            }
            if (session.gateway().readProjection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                CampaignPlaythroughStages.apply(session, new GameCommand.DismissAlienScene());
                continue;
            }
            CampaignPlaythroughStages.apply(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int tick = 0; tick < 120; tick++) {
                CampaignView.Active inner = CampaignPlaythroughStages.activeCampaign(session);
                if (!(inner.pendingNotice() instanceof PendingNoticeView.None)) {
                    if (match.test(inner.pendingNotice())) {
                        return;
                    }
                    CampaignPlaythroughStages.acknowledgeNotice(
                            session, inner.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                    continue;
                }
                if (session.gateway().readProjection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                    CampaignPlaythroughStages.apply(session, new GameCommand.DismissAlienScene());
                    continue;
                }
                if (!inner.owedHourPending() && inner.opportunityCounter() == 0) {
                    break;
                }
                CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            }
        }
        throw new AssertionError("Expected matching notice within " + maxHours + " hours");
    }

    private static Map<String, Integer> earthGarrisonCounts(PlaySession session) {
        var garrison = session.campaignDiagnostics().orElseThrow().strategic().forces().garrisons().stream()
                .filter(g -> "sun.p3".equals(g.body().taggedKey()))
                .findFirst()
                .orElseThrow();
        var map = new LinkedHashMap<String, Integer>();
        garrison.units().counts().forEach((unitClass, count) -> map.put(unitClass.key(), count));
        return map;
    }

    private static void assertLocalMenu(PlaySession session, String actor, int menuIndex, List<Integer> questions) {
        CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(active.economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(PendingOfferView.Active.class, offer -> {
                    assertThat(offer.actor()).isEqualTo(LocalActor.valueOf(actor));
                    assertThat(offer.menuIndex()).isEqualTo(menuIndex);
                    assertThat(offer.questions()).isEqualTo(questions);
                    assertThat(offer.replied()).isFalse();
                });
    }

    private static PlayerFleetView findFleetById(CampaignView.Active active, String fleetId) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> fleetId.equals(f.id()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing fleet id: " + fleetId));
    }

    private sealed interface SharedCheckpoints permits SharedCheckpoints.Ready, SharedCheckpoints.Failed {
        record Ready(InMemorySaveStorage saves) implements SharedCheckpoints {}

        record Failed(Throwable cause) implements SharedCheckpoints {}
    }
}
