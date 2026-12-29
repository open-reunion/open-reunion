package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.ProfileMatrixDomainProbes;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreKind;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.KeyboardCommandTranslator;
import org.openreunion.session.command.KeyboardCommandTranslator.KeyAction;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView.CandidateView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class ProfileBehaviouralMatrixTest {
    private static final DefinitionCatalogue CATALOGUE = ProfileMatrixDomainProbes.defaultCatalogue();
    private static final String COLONISED_MOON = ProfileMatrixDomainProbes.pickDetoxinMoonId();
    private static final String STATION_MOON = ProfileMatrixDomainProbes.pickMiningStationMoonId();

    @Test
    @DisplayName(
            "Consequential mixed profile combinations govern station scaling, alerts, trade routes, facility caps, repeat placement, concurrent courses, autosave, and keyboard input without leaking across reloads")
    void consequentialMixedProfilesAndReloadPreservation() {
        // 0. Freeze every individual Improvement toggle through New Game setup -> Hero launch.
        var setupMix = ImprovementSelections.allOff()
                .with(Improvement.STATION_EXPANSION, true)
                .with(Improvement.REPEAT_PLACEMENT, true)
                .with(Improvement.UNIVERSITY_COURSES, true)
                .with(Improvement.KEYBOARD_INPUT, true);
        PlaySession setupSession = PlaySession.forRandomTesting(
                CATALOGUE,
                ProfileMatrixDomainProbes.standardSeed(CATALOGUE),
                99L,
                new FaultableSaveStorage(),
                () -> 99L);
        assertApplied(setupSession, new GameCommand.OpenNewGameSetup());
        for (Improvement imp : Improvement.values()) {
            assertApplied(setupSession, new GameCommand.SetImprovement(imp, setupMix.isEnabled(imp)));
        }
        assertApplied(setupSession, new GameCommand.AdvanceFromNewGameSetup());
        assertApplied(setupSession, new GameCommand.SelectHero(HeroId.HERO_ONE));
        assertThat(setupSession.projection().improvementSelections()).isEqualTo(setupMix);
        assertRejected(
                setupSession, new GameCommand.SetImprovement(Improvement.AUTOSAVE, true), RejectionReason.WRONG_PHASE);

        // Group A1: STATION_EXPANSION=ON, STORAGE_ALERTS=OFF, TRADE_ROUTES=ON
        var groupA1 = ImprovementSelections.allOff()
                .with(Improvement.STATION_EXPANSION, true)
                .with(Improvement.STORAGE_ALERTS, false)
                .with(Improvement.TRADE_ROUTES, true);
        var storageA1 = new FaultableSaveStorage();
        PlaySession sessionA1 = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildMatrixSnapshot(
                        CATALOGUE, groupA1, "COMMAND_ROOM", 0, 1, COLONISED_MOON, STATION_MOON),
                storageA1,
                101L);

        assertApplied(sessionA1, new GameCommand.OpenFleetControl());
        assertApplied(sessionA1, new GameCommand.OpenCargoManifest());
        assertApplied(sessionA1, new GameCommand.TransferCargoOre("1", OreKind.DETOXIN, true, false));
        advanceAndAckAll(sessionA1);
        BodyEconomyView homeA1 = bodyView(sessionA1.projection(), ProfileMatrixDomainProbes.HOME_ID);
        assertThat(homeA1.ores().detoxin()).isEqualTo(500_000L);
        assertThat(active(sessionA1.projection()).economy().messages()).isEmpty();

        assertApplied(sessionA1, new GameCommand.OpenColonyInfo());
        assertApplied(sessionA1, new GameCommand.DeployMinerStation(STATION_MOON));
        assertApplied(sessionA1, new GameCommand.DeployMinerStation(STATION_MOON));
        assertThat(bodyView(sessionA1.projection(), STATION_MOON).storageCapacityPerOre())
                .isEqualTo(20_000L);

        assertApplied(sessionA1, new GameCommand.OpenFleetControl());
        assertApplied(sessionA1, new GameCommand.SelectFleetGroup("5"));
        assertApplied(sessionA1, new GameCommand.OpenGroupComposition(false));
        assertApplied(sessionA1, new GameCommand.OpenTradeRouteBuilder());
        assertApplied(
                sessionA1,
                new GameCommand.CreateTradeRoute("5", List.of(ProfileMatrixDomainProbes.HOME_ID, COLONISED_MOON)));
        assertThat(fleetView(sessionA1.projection(), "5").tradeRoute()).isInstanceOf(TradeRouteAssignment.Active.class);

        // Save Group A1 and restore into a brand-new host session configured with inverse defaults.
        assertApplied(sessionA1, new GameCommand.ReturnToCommandRoom());
        assertApplied(sessionA1, new GameCommand.OpenCampaignDisk());
        assertApplied(sessionA1, new GameCommand.RequestSave(2, "save-group-a1"));

        var hostStorage = new FaultableSaveStorage();
        hostStorage.copySlotFrom(storageA1, new SaveSlot.ManualSlot(2));
        PlaySession restoredIntoOppositeHost = PlaySession.forSyntheticTesting(
                CATALOGUE,
                ProfileMatrixDomainProbes.standardSeed(CATALOGUE),
                ImprovementSelections.allOn(),
                10_000L,
                hostStorage);
        assertApplied(restoredIntoOppositeHost, new GameCommand.OpenEntryDisk());
        assertApplied(restoredIntoOppositeHost, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        assertThat(restoredIntoOppositeHost.projection().improvementSelections())
                .isEqualTo(groupA1);
        assertApplied(restoredIntoOppositeHost, new GameCommand.OpenColonyInfo());
        assertApplied(restoredIntoOppositeHost, new GameCommand.DeployMinerStation(STATION_MOON));
        assertThat(bodyView(restoredIntoOppositeHost.projection(), STATION_MOON).storageCapacityPerOre())
                .isEqualTo(30_000L);
        assertRejected(restoredIntoOppositeHost, new GameCommand.QuickSave(), RejectionReason.WRONG_PHASE);

        // Group A2: STATION_EXPANSION=OFF, STORAGE_ALERTS=ON, TRADE_ROUTES=OFF
        var groupA2 = ImprovementSelections.allOff()
                .with(Improvement.STATION_EXPANSION, false)
                .with(Improvement.STORAGE_ALERTS, true)
                .with(Improvement.TRADE_ROUTES, false);
        PlaySession sessionA2 = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildMatrixSnapshot(
                        CATALOGUE, groupA2, "COMMAND_ROOM", 0, 1, COLONISED_MOON, STATION_MOON),
                new FaultableSaveStorage(),
                202L);
        assertApplied(sessionA2, new GameCommand.OpenFleetControl());
        assertApplied(sessionA2, new GameCommand.OpenCargoManifest());
        assertApplied(sessionA2, new GameCommand.TransferCargoOre("1", OreKind.DETOXIN, true, false));
        advanceAndAckAll(sessionA2);
        assertThat(active(sessionA2.projection()).economy().messages()).isNotEmpty();

        assertApplied(sessionA2, new GameCommand.OpenColonyInfo());
        assertApplied(sessionA2, new GameCommand.DeployMinerStation(STATION_MOON));
        assertRejected(sessionA2, new GameCommand.DeployMinerStation(STATION_MOON), RejectionReason.WRONG_PHASE);
        assertThat(bodyView(sessionA2.projection(), STATION_MOON).storageCapacityPerOre())
                .isEqualTo(10_000L);

        assertApplied(sessionA2, new GameCommand.OpenFleetControl());
        assertApplied(sessionA2, new GameCommand.SelectFleetGroup("5"));
        assertApplied(sessionA2, new GameCommand.OpenGroupComposition(false));
        assertRejected(sessionA2, new GameCommand.OpenTradeRouteBuilder(), RejectionReason.WRONG_PHASE);
        assertRejected(
                sessionA2,
                new GameCommand.CreateTradeRoute("5", List.of(ProfileMatrixDomainProbes.HOME_ID, COLONISED_MOON)),
                RejectionReason.WRONG_PHASE);

        // Group B1 vs B2: EXTENDED_BUILDINGS x REPEAT_PLACEMENT
        var extOnRepeatOff = ImprovementSelections.allOff().with(Improvement.EXTENDED_BUILDINGS, true);
        // 1,000 facilities -> 1,001st succeeds with repeat=false; 32,766 -> 32,767th also succeeds when extended.
        PlaySession session1000Ext = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildMatrixSnapshot(
                        CATALOGUE, extOnRepeatOff, "COLONY_SURFACE", 1_000, 1, COLONISED_MOON, STATION_MOON),
                new FaultableSaveStorage(),
                303L);
        CommandOutcome placed1001 = submit(
                session1000Ext,
                new GameCommand.PlaceFacility("windtrap", ProfileMatrixDomainProbes.HOME_ID, 2, 2, true));
        assertThat(placed1001.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(placed1001.detail()).contains("repeat=false");
        assertThat(active(placed1001.projection()).facilityCount()).isEqualTo(1_001);

        PlaySession session32766Ext = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildMatrixSnapshot(
                        CATALOGUE, extOnRepeatOff, "COLONY_SURFACE", 32_766, 1, COLONISED_MOON, STATION_MOON),
                new FaultableSaveStorage(),
                304L);
        assertThat(active(session32766Ext.projection()).facilityCount()).isEqualTo(32_766);
        CommandOutcome placed32767 = submit(
                session32766Ext,
                new GameCommand.PlaceFacility("windtrap", ProfileMatrixDomainProbes.HOME_ID, 2, 2, false));
        assertThat(placed32767.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(placed32767.detail()).contains("repeat=false");
        assertThat(active(placed32767.projection()).facilityCount()).isEqualTo(32_767);

        var extOnRepeatOn = ImprovementSelections.allOff()
                .with(Improvement.EXTENDED_BUILDINGS, true)
                .with(Improvement.REPEAT_PLACEMENT, true);
        PlaySession session32766ExtRepeat = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildMatrixSnapshot(
                        CATALOGUE, extOnRepeatOn, "COLONY_SURFACE", 32_766, 1, COLONISED_MOON, STATION_MOON),
                new FaultableSaveStorage(),
                304L);
        CommandOutcome placed32767Repeat = submit(
                session32766ExtRepeat,
                new GameCommand.PlaceFacility("windtrap", ProfileMatrixDomainProbes.HOME_ID, 2, 2, true));
        assertThat(placed32767Repeat.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(placed32767Repeat.detail()).contains("repeat=true");
        assertThat(active(placed32767Repeat.projection()).facilityCount()).isEqualTo(32_767);
        CommandOutcome placed32768Repeat = submit(
                session32766ExtRepeat,
                new GameCommand.PlaceFacility("windtrap", ProfileMatrixDomainProbes.HOME_ID, 6, 2, true));
        assertThat(placed32768Repeat.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(active(placed32768Repeat.projection()).facilityCount()).isEqualTo(32_768);

        var extOffRepeatOn = ImprovementSelections.allOff().with(Improvement.REPEAT_PLACEMENT, true);
        PlaySession session998Std = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildMatrixSnapshot(
                        CATALOGUE, extOffRepeatOn, "COLONY_SURFACE", 998, 1, COLONISED_MOON, STATION_MOON),
                new FaultableSaveStorage(),
                305L);
        CommandOutcome placed999 = submit(
                session998Std,
                new GameCommand.PlaceFacility("windtrap", ProfileMatrixDomainProbes.HOME_ID, 2, 2, true));
        assertThat(placed999.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(placed999.detail()).contains("repeat=true");
        CommandOutcome placed1000 = submit(
                session998Std,
                new GameCommand.PlaceFacility("windtrap", ProfileMatrixDomainProbes.HOME_ID, 6, 2, true));
        assertThat(placed1000.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(placed1000.detail()).contains("repeat=false");
        assertRejected(
                session998Std,
                new GameCommand.PlaceFacility("windtrap", ProfileMatrixDomainProbes.HOME_ID, 10, 2, true),
                RejectionReason.WRONG_PHASE);

        // Group C1 vs C2: UNIVERSITY_COURSES x AUTOSAVE x KEYBOARD_INPUT
        var uniKeyboardNoAuto = ImprovementSelections.allOff()
                .with(Improvement.UNIVERSITY_COURSES, true)
                .with(Improvement.KEYBOARD_INPUT, true);
        PlaySession sessionUni = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildMatrixSnapshot(
                        CATALOGUE, uniKeyboardNoAuto, "PERSONNEL", 0, 2, COLONISED_MOON, STATION_MOON),
                new FaultableSaveStorage(),
                401L);
        assertApplied(sessionUni, new GameCommand.RequestCourseQuote(StaffRole.PILOT, 0));
        assertApplied(sessionUni, new GameCommand.ConfirmCourseQuote());
        assertApplied(sessionUni, new GameCommand.RequestCourseQuote(StaffRole.BUILDER, 0));
        assertApplied(sessionUni, new GameCommand.ConfirmCourseQuote());
        assertRejected(sessionUni, new GameCommand.QuickSave(), RejectionReason.WRONG_PHASE);
        assertThat(KeyboardCommandTranslator.translate(
                        uniKeyboardNoAuto, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_F11))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(
                        uniKeyboardNoAuto, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_D))
                .contains(new GameCommand.OpenCampaignDisk());

        var noUniAutoNoKey = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        var autoStorage = new FaultableSaveStorage();
        PlaySession sessionNoUni = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildMatrixSnapshot(
                        CATALOGUE, noUniAutoNoKey, "PERSONNEL", 0, 2, COLONISED_MOON, STATION_MOON),
                autoStorage,
                402L);
        assertApplied(sessionNoUni, new GameCommand.RequestCourseQuote(StaffRole.PILOT, 0));
        assertApplied(sessionNoUni, new GameCommand.ConfirmCourseQuote());
        assertRejected(
                sessionNoUni, new GameCommand.RequestCourseQuote(StaffRole.BUILDER, 0), RejectionReason.WRONG_PHASE);
        // Active Advisor dialogue pauses QuickSave (Context.DISK); returning to Command Room re-enables it.
        assertRejected(sessionNoUni, new GameCommand.QuickSave(), RejectionReason.WRONG_PHASE);
        assertApplied(sessionNoUni, new GameCommand.ReturnToCommandRoom());
        assertApplied(sessionNoUni, new GameCommand.QuickSave());
        assertThat(autoStorage.has(new SaveSlot.RollingSlot())).isTrue();
        assertThat(KeyboardCommandTranslator.translate(
                        noUniAutoNoKey, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_T))
                .isEmpty();
        assertThat(KeyboardCommandTranslator.translate(
                        noUniAutoNoKey, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_F11))
                .contains(new GameCommand.QuickSave());
    }

    @Test
    @DisplayName(
            "PlaySession surfaces SaveRequestStatus durability warnings, preserves prior slots on Failed/Unverified writes, and rejects corrupt/unknown-switch loads cleanly without mutating live session")
    void playSessionFaultWarningAndCorruptLoadPreservation() {
        var profile = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        var storage = new FaultableSaveStorage();
        PlaySession session = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildMatrixSnapshot(
                        CATALOGUE, profile, "COMMAND_ROOM", 0, 1, COLONISED_MOON, STATION_MOON),
                storage,
                505L);

        var slot1 = new SaveSlot.ManualSlot(1);
        var slot2 = new SaveSlot.ManualSlot(2);
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(1, "req-clean"));
        CampaignSnapshot cleanSaved = storage.snapshot(slot1);

        // 1. Written with durability warning succeeds and surfaces warning text.
        storage.setNextWriteWarning("Durability warning: directory fsync unsupported");
        CommandOutcome warnOutcome = submit(session, new GameCommand.RequestSave(2, "req-warn"));
        assertThat(warnOutcome.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(warnOutcome.projection().saveRequestStatus())
                .isInstanceOfSatisfying(
                        SaveRequestStatus.Written.class,
                        w -> assertThat(w.durabilityWarning()).contains("Durability warning"));
        assertThat(storage.snapshot(slot2)).isNotNull();

        // 2. Failed and Unverified writes preserve prior slot 1 and keep session healthy.
        storage.setNextWriteResult(new SaveStorage.WriteResult.Failed("Injected atomic-move unsupported"));
        CommandOutcome failWrite = submit(session, new GameCommand.RequestSave(1, "req-fail"));
        assertThat(failWrite.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(failWrite.reason()).isEqualTo(RejectionReason.SAVE_FAILED);
        assertThat(storage.snapshot(slot1)).isEqualTo(cleanSaved);

        storage.setNextWriteResult(new SaveStorage.WriteResult.Unverified("Injected indeterminate mismatch"));
        CommandOutcome unverifiedWrite = submit(session, new GameCommand.RequestSave(1, "req-unverified"));
        assertThat(unverifiedWrite.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(unverifiedWrite.reason()).isEqualTo(RejectionReason.SAVE_FAILED);
        assertThat(storage.snapshot(slot1)).isEqualTo(cleanSaved);
        assertThat(unverifiedWrite.projection().health()).isEqualTo(SessionHealth.HEALTHY);

        // 3. Corrupt/unknown-switch/incompatible LoadSave failures reject cleanly with zero live mutation.
        if (session.projection().activeScreen() != NavigationScreen.CAMPAIGN_DISK) {
            assertApplied(session, new GameCommand.OpenCampaignDisk());
        }
        SessionProjection beforeBadLoads = session.projection();
        for (String rejectionDetail : List.of(
                "Unknown improvement switch: improvement.future",
                "Duplicate improvement switch: improvement.autosave",
                "Unsupported ruleSet.id or ruleSet.revision",
                "Checksum mismatch on corrupt save")) {
            var badSlot = new SaveSlot.ManualSlot(3);
            storage.setSlotLoadFailure(badSlot, rejectionDetail);
            CommandOutcome badLoad = submit(session, new GameCommand.LoadSave(badSlot));
            assertThat(badLoad.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(badLoad.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
            assertThat(badLoad.detail()).contains(rejectionDetail);

            SessionProjection after = badLoad.projection();
            assertThat(after.sessionId()).isEqualTo(beforeBadLoads.sessionId());
            assertThat(after.health()).isEqualTo(SessionHealth.HEALTHY);
            assertThat(after.improvementSelections()).isEqualTo(beforeBadLoads.improvementSelections());
            assertThat(after.campaign()).isEqualTo(beforeBadLoads.campaign());
            assertThat(storage.snapshot(slot1)).isEqualTo(cleanSaved);
        }
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("variedProfiles")
    @DisplayName("All eighteen unconditional corrected rules hold identically under varied Improvement profiles")
    void allEighteenUnconditionalFixesAcrossVariedProfiles(ProfileCase profileCase) {
        ImprovementSelections profile = profileCase.selections();

        // 1a. Jade discovery deadline: 2928-04-01 triggers with 0 observatories, while pre-deadline and -4 stay
        // silent.
        PlaySession jadePreDeadline = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildJadeDeadlineSnapshot(
                        CATALOGUE, profile, new GameDate(2928, 3, 29, 23), PlanetKnowledge.DISCOVERABLE_OBSERVATORY),
                new FaultableSaveStorage(),
                598L);
        assertThat(advanceHourAndCollectNotices(jadePreDeadline))
                .noneMatch(PendingNoticeView.DiscoveryPrompt.class::isInstance);

        PlaySession jadeMinus4 = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildJadeDeadlineSnapshot(
                        CATALOGUE, profile, new GameDate(2928, 3, 30, 23), PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                new FaultableSaveStorage(),
                599L);
        assertThat(advanceHourAndCollectNotices(jadeMinus4))
                .noneMatch(PendingNoticeView.DiscoveryPrompt.class::isInstance);

        PlaySession jadeDue = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildJadeDeadlineSnapshot(
                        CATALOGUE, profile, new GameDate(2928, 3, 30, 23), PlanetKnowledge.DISCOVERABLE_OBSERVATORY),
                new FaultableSaveStorage(),
                600L);
        assertThat(advanceHourAndCollectNotices(jadeDue))
                .anySatisfy(notice -> assertThat(notice)
                        .isInstanceOfSatisfying(PendingNoticeView.DiscoveryPrompt.class, dp -> {
                            assertThat(dp.bodyId()).isEqualTo(ProfileMatrixDomainProbes.JADE_ID);
                            assertThat(dp.route()).isEqualTo(DiscoveryRoute.JADE_DEADLINE);
                        }));

        // 1b. find_jade: positive Jade moon arrival triggers Jaanosian contact; non-Jade arrival does not.
        PlaySession jadeNeg = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildJadeArrivalSnapshot(CATALOGUE, profile, false),
                new FaultableSaveStorage(),
                601L);
        advanceOneHourOnly(jadeNeg);
        assertThat(active(jadeNeg.projection()).pendingNotice()).isNotInstanceOf(PendingNoticeView.FirstContact.class);

        PlaySession jadePos = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildJadeArrivalSnapshot(CATALOGUE, profile, true),
                new FaultableSaveStorage(),
                602L);
        advanceOneHourOnly(jadePos);
        assertThat(active(jadePos.projection()).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.FirstContact.class,
                        fc -> assertThat(fc.bodyId()).isEqualTo(ProfileMatrixDomainProbes.JADE_MOON_ID));

        // 2, 4, 5, 7, 10, 11, 12, 15, 17 via live PlaySession on matrix world:
        PlaySession mainSession = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildMatrixSnapshot(
                        CATALOGUE, profile, "COMMAND_ROOM", 0, 1, COLONISED_MOON, STATION_MOON),
                new FaultableSaveStorage(),
                603L);

        // (4) build_on_moons + (5) derricks_on_moons: place on colonised moon, switch selection to HOME, then advance.
        assertApplied(mainSession, new GameCommand.OpenColonySurface());
        assertApplied(mainSession, new GameCommand.SelectBody(COLONISED_MOON));
        assertApplied(mainSession, new GameCommand.PlaceFacility("housing", COLONISED_MOON, 2, 2, false));
        assertApplied(mainSession, new GameCommand.PlaceFacility("derrick", COLONISED_MOON, 6, 2, false));
        assertApplied(mainSession, new GameCommand.SelectBody(ProfileMatrixDomainProbes.HOME_ID));
        FacilityView queuedMoonHousing = active(mainSession.projection()).economy().facilities().stream()
                .filter(f -> COLONISED_MOON.equals(f.bodyId()) && "housing".equals(f.typeId()) && f.remainingWork() > 0)
                .findFirst()
                .orElseThrow();
        String queuedMoonHousingId = queuedMoonHousing.facilityId();
        int moonHousingWorkBefore = queuedMoonHousing.remainingWork();
        long moonDetoxinBefore =
                bodyView(mainSession.projection(), COLONISED_MOON).ores().detoxin();

        // (10) away_staff_hidden: sending PILOT on course marks PILOT away=true cleanly and rejects duplicate hire.
        assertApplied(mainSession, new GameCommand.OpenPersonnel());
        assertApplied(mainSession, new GameCommand.RequestCourseQuote(StaffRole.PILOT, 0));
        assertApplied(mainSession, new GameCommand.ConfirmCourseQuote());
        assertThat(findCandidate(mainSession.projection(), "julie-anne-roxford").away())
                .isTrue();
        assertThat(submit(mainSession, new GameCommand.RequestCourseQuote(StaffRole.PILOT, 0))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);

        // (7) disband_list_count: disbanding spare group 3 when 6 groups exist shrinks roster cleanly without off-by-1.
        int countBeforeDisband = active(mainSession.projection())
                .economy()
                .fleets()
                .playerFleets()
                .size();
        assertApplied(mainSession, new GameCommand.OpenFleetControl());
        assertApplied(mainSession, new GameCommand.DisbandFleetGroup("3"));
        assertThat(active(mainSession.projection()).economy().fleets().playerFleets())
                .hasSize(countBeforeDisband - 1);
        assertThat(fleetView(mainSession.projection(), "6").id()).isEqualTo("6");

        // (11) cargo_planet_cap: unload clamps at HOME cap (500,000 t) AND load clamps cleanly at ship cargo room.
        assertApplied(mainSession, new GameCommand.OpenCargoManifest());
        assertApplied(mainSession, new GameCommand.TransferCargoOre("1", OreKind.DETOXIN, true, false));
        assertThat(bodyView(mainSession.projection(), ProfileMatrixDomainProbes.HOME_ID)
                        .ores()
                        .detoxin())
                .isEqualTo(500_000L);
        long fleet5Room = fleetView(mainSession.projection(), "5").cargoCapacityTonnes()
                - fleetView(mainSession.projection(), "5").usedCargoSpaceTonnes();
        assertThat(fleet5Room).isEqualTo(4_000L);
        assertApplied(mainSession, new GameCommand.TransferCargoOre("5", OreKind.DETOXIN, false, false));
        assertThat(fleetView(mainSession.projection(), "5").cargoOres().detoxin())
                .isEqualTo(4_000L);
        assertThat(bodyView(mainSession.projection(), ProfileMatrixDomainProbes.HOME_ID)
                        .ores()
                        .detoxin())
                .isEqualTo(496_000L);
        assertApplied(mainSession, new GameCommand.TransferCargoOre("5", OreKind.DETOXIN, false, false));
        assertThat(bodyView(mainSession.projection(), ProfileMatrixDomainProbes.HOME_ID)
                        .ores()
                        .detoxin())
                .isEqualTo(496_000L);

        // (12) station_storage: deploying 1st miner station on uncolonised moon grants 10,000 t storage cap.
        assertApplied(mainSession, new GameCommand.OpenColonyInfo());
        assertApplied(mainSession, new GameCommand.DeployMinerStation(STATION_MOON));
        assertThat(bodyView(mainSession.projection(), STATION_MOON).storageCapacityPerOre())
                .isEqualTo(10_000L);

        // (17a) spy_reports: deploying Spy Ship reveals foreign garrison on phoenix.p5 cleanly.
        assertThat(bodyView(mainSession.projection(), ProfileMatrixDomainProbes.PHOENIX_5_ID)
                        .visibleAlienGarrison())
                .isEmpty();
        assertApplied(mainSession, new GameCommand.DeploySpyShip(ProfileMatrixDomainProbes.PHOENIX_5_ID));
        assertThat(bodyView(mainSession.projection(), ProfileMatrixDomainProbes.PHOENIX_5_ID)
                        .visibleAlienGarrison())
                .isNotEmpty();

        // (2) mine_all_systems + (4) build_on_moons + (5) derricks_on_moons: advance 20 hours with HOME still selected.
        long mirachEnergonBefore = bodyView(mainSession.projection(), ProfileMatrixDomainProbes.MIRACH_BODY_ID)
                .ores()
                .energon();
        for (int hour = 0; hour < 20; hour++) {
            advanceAndAckAll(mainSession);
        }
        assertThat(active(mainSession.projection()).economy().selectedBodyId())
                .isEqualTo(ProfileMatrixDomainProbes.HOME_ID);
        assertThat(bodyView(mainSession.projection(), ProfileMatrixDomainProbes.MIRACH_BODY_ID)
                        .ores()
                        .energon())
                .isGreaterThan(mirachEnergonBefore);
        int moonHousingWorkAfter =
                facilityById(mainSession.projection(), queuedMoonHousingId).remainingWork();
        assertThat(moonHousingWorkAfter).isLessThan(moonHousingWorkBefore);
        assertThat(bodyView(mainSession.projection(), COLONISED_MOON).ores().detoxin())
                .isGreaterThan(moonDetoxinBefore);

        // (15) demolish_droids: excess droid returns to HOME stock / remote LocalForce stock and debits 2,000 Cr.
        String homeMineId = findFinishedFacilityId(mainSession.projection(), ProfileMatrixDomainProbes.HOME_ID, "mine");
        int homeDroidsBefore = bodyView(mainSession.projection(), ProfileMatrixDomainProbes.HOME_ID)
                .deployedDroids();
        int homeStockBefore =
                active(mainSession.projection()).economy().homeItemStock().getOrDefault("miner-droid", 0);
        long creditsBeforeHomeDemolish =
                active(mainSession.projection()).resources().credits();
        assertApplied(mainSession, new GameCommand.DemolishFacility(homeMineId, ProfileMatrixDomainProbes.HOME_ID));
        assertThat(bodyView(mainSession.projection(), ProfileMatrixDomainProbes.HOME_ID)
                        .deployedDroids())
                .isEqualTo(homeDroidsBefore - 1);
        assertThat(active(mainSession.projection()).economy().homeItemStock().getOrDefault("miner-droid", 0))
                .isEqualTo(homeStockBefore + 1);
        assertThat(active(mainSession.projection()).resources().credits())
                .isEqualTo(creditsBeforeHomeDemolish - 2_000L);

        String moonMineId = findFinishedFacilityId(mainSession.projection(), COLONISED_MOON, "mine");
        int moonDroidsBefore =
                bodyView(mainSession.projection(), COLONISED_MOON).deployedDroids();
        int moonLocalDroidStockBefore = localForceDroidStock(mainSession, COLONISED_MOON);
        int mirachDroidsBefore = bodyView(mainSession.projection(), ProfileMatrixDomainProbes.MIRACH_BODY_ID)
                .deployedDroids();
        long creditsBeforeMoonDemolish =
                active(mainSession.projection()).resources().credits();
        assertApplied(mainSession, new GameCommand.DemolishFacility(moonMineId, COLONISED_MOON));
        assertThat(bodyView(mainSession.projection(), COLONISED_MOON).deployedDroids())
                .isEqualTo(moonDroidsBefore - 1);
        assertThat(localForceDroidStock(mainSession, COLONISED_MOON)).isEqualTo(moonLocalDroidStockBefore + 1);
        assertThat(active(mainSession.projection()).resources().credits())
                .isEqualTo(creditsBeforeMoonDemolish - 2_000L);
        assertThat(bodyView(mainSession.projection(), ProfileMatrixDomainProbes.MIRACH_BODY_ID)
                        .deployedDroids())
                .isEqualTo(mirachDroidsBefore);

        // (17b) spy_reports: Space Local Spy jobs preserve subject race name, 7-line garrison, army power, and weapons.
        PlaySession spyGarrisonSession = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildSpyReportSnapshot(
                        CATALOGUE, profile, "earthling", SpyReportKind.GARRISON),
                new FaultableSaveStorage(),
                608L);
        advanceOneHourOnly(spyGarrisonSession);
        assertThat(active(spyGarrisonSession.projection()).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.LocalJobReturned.class,
                        ev -> assertThat(ev.kind()).isEqualTo("SPY_REPORT_READY"));
        assertApplied(
                spyGarrisonSession,
                new GameCommand.AcknowledgeNotice(
                        noticeIdOf(active(spyGarrisonSession.projection()).pendingNotice())));
        assertThat(active(spyGarrisonSession.projection()).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
                    assertThat(alert.kind()).isEqualTo("SPY_REPORT");
                    assertThat(alert.text()).isInstanceOfSatisfying(LocalisedText.Sequence.class, seq -> {
                        assertThat(seq.items()).hasSize(10);
                        assertThat(seq.items().getFirst())
                                .isEqualTo(LocalisedText.of(
                                        TextKey.SPY_HEADER,
                                        Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_EARTHLING))));
                        assertThat(seq.items().get(2))
                                .isEqualTo(LocalisedText.of(
                                        TextKey.SPY_UNIT_COUNT_LINE,
                                        Map.of("count", 57, "label", LocalisedText.of(TextKey.SPY_SHIP_LABEL_HUNTER))));
                    });
                });

        PlaySession spyArmySession = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildSpyReportSnapshot(CATALOGUE, profile, "morgrul", SpyReportKind.ARMY),
                new FaultableSaveStorage(),
                609L);
        advanceOneHourOnly(spyArmySession);
        assertApplied(
                spyArmySession,
                new GameCommand.AcknowledgeNotice(
                        noticeIdOf(active(spyArmySession.projection()).pendingNotice())));
        assertThat(active(spyArmySession.projection()).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
                    assertThat(alert.kind()).isEqualTo("SPY_REPORT");
                    assertThat(alert.text()).isInstanceOfSatisfying(LocalisedText.Sequence.class, seq -> {
                        assertThat(seq.items())
                                .contains(
                                        LocalisedText.of(
                                                TextKey.SPY_HEADER,
                                                Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_MORGRUL))),
                                        LocalisedText.of(TextKey.SPY_FLEET_POWER_HEADER, Map.of("number", 1)),
                                        LocalisedText.of(
                                                TextKey.SPY_UNIT_COUNT_LINE,
                                                Map.of(
                                                        "count",
                                                        40_000,
                                                        "label",
                                                        LocalisedText.of(TextKey.SPY_SHIP_LABEL_HUNTER))));
                    });
                });

        PlaySession spyWeaponsSession = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildSpyReportSnapshot(
                        CATALOGUE, profile, "earthling", SpyReportKind.WEAPONS),
                new FaultableSaveStorage(),
                610L);
        advanceOneHourOnly(spyWeaponsSession);
        assertApplied(
                spyWeaponsSession,
                new GameCommand.AcknowledgeNotice(
                        noticeIdOf(active(spyWeaponsSession.projection()).pendingNotice())));
        assertThat(active(spyWeaponsSession.projection()).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
                    assertThat(alert.kind()).isEqualTo("SPY_REPORT");
                    assertThat(alert.text()).isInstanceOfSatisfying(LocalisedText.Sequence.class, seq -> {
                        assertThat(seq.items())
                                .contains(
                                        LocalisedText.of(
                                                TextKey.SPY_HEADER,
                                                Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_EARTHLING))),
                                        LocalisedText.of(TextKey.SPY_WEAPONS_HEADER),
                                        LocalisedText.of(TextKey.SPY_SHIP_LABEL_CRUISER),
                                        LocalisedText.of(TextKey.SPY_GROUND_LABEL_TANK));
                    });
                });

        // (6) drifting_ship: Phoenix S.O.S. fleet arrival at phoenix.p1 offers pirate-ship with line 18 notice.
        PlaySession driftingSession = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildPhoenixDriftingShipSnapshot(CATALOGUE, profile),
                new FaultableSaveStorage(),
                604L);
        advanceOneHourOnly(driftingSession);
        assertThat(active(driftingSession.projection()).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, msg -> {
                    assertThat(msg.lineNumber()).isEqualTo(18);
                    assertThat(msg.subjectId()).isEqualTo("pirate-ship");
                });

        // (8) annihilate_leaves_screen: destroying System 4 while viewing antares.p4 leaves COLONY_SURFACE cleanly.
        PlaySession annihilateSession = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildAntaresAnnihilationSnapshot(CATALOGUE, profile),
                new FaultableSaveStorage(),
                605L);
        advanceOneHourOnly(annihilateSession);
        PendingNoticeView line27 = active(annihilateSession.projection()).pendingNotice();
        assertThat(line27).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
        assertApplied(annihilateSession, new GameCommand.AcknowledgeNotice(noticeIdOf(line27)));
        assertThat(annihilateSession.projection().activeScreen()).isNotEqualTo(NavigationScreen.COLONY_SURFACE);
        assertRejected(
                annihilateSession,
                new GameCommand.SelectBody(ProfileMatrixDomainProbes.ANTARES_4_ID),
                RejectionReason.INVALID_TARGET);

        // (16) building_limit: enforced at 1,000 (standard) with 0 debit/RNG; unbounded past 32,766 (extended).
        boolean extended = profile.isEnabled(Improvement.EXTENDED_BUILDINGS);
        int startingCount = extended ? 32_766 : 1_000;
        PlaySession limitSession = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildMatrixSnapshot(
                        CATALOGUE, profile, "COLONY_SURFACE", startingCount, 1, COLONISED_MOON, STATION_MOON),
                new FaultableSaveStorage(),
                606L);
        long creditsBeforeLimit = active(limitSession.projection()).resources().credits();
        long drawsBeforeLimit = limitSession.campaignDiagnostics().orElseThrow().gameplayDraws();
        if (extended) {
            int windtrapCost = CATALOGUE.facilityTypes().stream()
                    .filter(type -> "windtrap".equals(type.id().value()))
                    .findFirst()
                    .orElseThrow()
                    .cost();
            CommandOutcome placed = submit(
                    limitSession,
                    new GameCommand.PlaceFacility("windtrap", ProfileMatrixDomainProbes.HOME_ID, 2, 2, false));
            assertThat(placed.status()).isEqualTo(CommandStatus.APPLIED);
            assertThat(active(limitSession.projection()).resources().credits())
                    .isEqualTo(creditsBeforeLimit - windtrapCost);
            assertThat(limitSession.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isGreaterThan(drawsBeforeLimit);
            assertThat(active(limitSession.projection()).facilityCount()).isEqualTo(startingCount + 1);
        } else {
            assertRejected(
                    limitSession,
                    new GameCommand.PlaceFacility("windtrap", ProfileMatrixDomainProbes.HOME_ID, 2, 2, false),
                    RejectionReason.WRONG_PHASE);
            assertThat(active(limitSession.projection()).resources().credits()).isEqualTo(creditsBeforeLimit);
            assertThat(limitSession.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(drawsBeforeLimit);
            assertThat(active(limitSession.projection()).facilityCount()).isEqualTo(startingCount);
        }

        // (18) league_tip: Bartender offers and pays question 12/13 tip even when leagueFirstAttackDone=true and 7..10
        // won.
        PlaySession bartenderSession = launchSnapshotSession(
                ProfileMatrixDomainProbes.buildLeagueTipSnapshot(CATALOGUE, profile), new FaultableSaveStorage(), 607L);
        assertApplied(bartenderSession, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
        assertThat(active(bartenderSession.projection()).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(PendingOfferView.Active.class, offer -> {
                    assertThat(offer.menuIndex()).isEqualTo(4);
                    assertThat(offer.questions()).contains(12);
                });
        assertApplied(bartenderSession, new GameCommand.ChooseLocalQuestion(12));
        assertApplied(bartenderSession, new GameCommand.AcknowledgeLocalReply());
        assertThat(active(bartenderSession.projection()).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(PendingOfferView.Active.class, offer -> {
                    assertThat(offer.menuIndex()).isEqualTo(9);
                    assertThat(offer.questions()).containsExactly(13, 14);
                });
        long creditsBeforeTip =
                active(bartenderSession.projection()).resources().credits();
        assertApplied(bartenderSession, new GameCommand.ChooseLocalQuestion(13));
        assertThat(active(bartenderSession.projection()).resources().credits()).isEqualTo(creditsBeforeTip - 5_000L);

        // (3) meteorite_droids, (9) autoplace_when_full, (13) garrison_losses, (14) colony_setups, (15) no-force, (17):
        ProfileMatrixDomainProbes.verifyDestructiveMeteorHitBodyDroidsOnly(CATALOGUE, profile);
        ProfileMatrixDomainProbes.verifyAutoPlaceWhenSurfaceFull(CATALOGUE, profile);
        ProfileMatrixDomainProbes.verifyPlanetAndMoonGarrisonAttribution(CATALOGUE, profile);
        ProfileMatrixDomainProbes.verifyStarterSetupConsecutiveSlotZeroSkip(CATALOGUE, profile);
        ProfileMatrixDomainProbes.verifyDemolishNoForceNoStockReturn(CATALOGUE);
        ProfileMatrixDomainProbes.verifySpyReportAndReconIsolation(CATALOGUE);
    }

    private static Stream<ProfileCase> variedProfiles() {
        return Stream.of(
                new ProfileCase("all-off", ImprovementSelections.allOff()),
                new ProfileCase("all-on", ImprovementSelections.allOn()),
                new ProfileCase(
                        "mixed-station-alerts-repeat",
                        ImprovementSelections.allOff()
                                .with(Improvement.STATION_EXPANSION, true)
                                .with(Improvement.STORAGE_ALERTS, true)
                                .with(Improvement.REPEAT_PLACEMENT, true)),
                new ProfileCase(
                        "mixed-extended-routes-courses-autosave-keyboard",
                        ImprovementSelections.allOff()
                                .with(Improvement.EXTENDED_BUILDINGS, true)
                                .with(Improvement.TRADE_ROUTES, true)
                                .with(Improvement.UNIVERSITY_COURSES, true)
                                .with(Improvement.AUTOSAVE, true)
                                .with(Improvement.KEYBOARD_INPUT, true)));
    }

    private record ProfileCase(String label, ImprovementSelections selections) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static PlaySession launchSnapshotSession(
            CampaignSnapshot snapshot, FaultableSaveStorage storage, long seed) {
        storage.write(new SaveSlot.ManualSlot(4), SaveKind.MANUAL, snapshot);
        PlaySession session = PlaySession.forRandomTesting(
                CATALOGUE, ProfileMatrixDomainProbes.standardSeed(CATALOGUE), seed, storage, () -> seed);
        assertApplied(session, new GameCommand.OpenEntryDisk());
        assertApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(4)));
        return session;
    }

    private static CommandOutcome submit(PlaySession session, GameCommand cmd) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
    }

    private static void assertApplied(PlaySession session, GameCommand cmd) {
        CommandOutcome out = submit(session, cmd);
        assertThat(out.status())
                .as("Command %s failed: %s (%s)", cmd, out.reason(), out.detail())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static void assertRejected(PlaySession session, GameCommand cmd, RejectionReason reason) {
        CommandOutcome out = submit(session, cmd);
        assertThat(out.status()).as("Command %s should be rejected", cmd).isEqualTo(CommandStatus.REJECTED);
        assertThat(out.reason()).isEqualTo(reason);
    }

    private static void advanceOneHourOnly(PlaySession session) {
        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
    }

    private static void advanceAndAckAll(PlaySession session) {
        advanceOneHourOnly(session);
        PendingNoticeView notice = active(session.projection()).pendingNotice();
        int safety = 0;
        while (!(notice instanceof PendingNoticeView.None)) {
            if (++safety > 32) {
                throw new AssertionError("Too many notices drained: " + notice);
            }
            assertApplied(session, new GameCommand.AcknowledgeNotice(noticeIdOf(notice)));
            notice = active(session.projection()).pendingNotice();
        }
    }

    private static List<PendingNoticeView> advanceHourAndCollectNotices(PlaySession session) {
        advanceOneHourOnly(session);
        var collected = new ArrayList<PendingNoticeView>();
        PendingNoticeView notice = active(session.projection()).pendingNotice();
        int safety = 0;
        while (!(notice instanceof PendingNoticeView.None)) {
            if (++safety > 32) {
                throw new AssertionError("Too many notices drained: " + notice);
            }
            collected.add(notice);
            assertApplied(session, new GameCommand.AcknowledgeNotice(noticeIdOf(notice)));
            notice = active(session.projection()).pendingNotice();
        }
        return List.copyOf(collected);
    }

    private static CampaignView.Active active(SessionProjection projection) {
        assertThat(projection.campaign()).isInstanceOf(CampaignView.Active.class);
        return (CampaignView.Active) projection.campaign();
    }

    private static BodyEconomyView bodyView(SessionProjection projection, String bodyId) {
        return active(projection).economy().body(bodyId).orElseThrow();
    }

    private static PlayerFleetView fleetView(SessionProjection projection, String fleetId) {
        return active(projection).economy().fleets().playerFleets().stream()
                .filter(f -> f.id().equals(fleetId))
                .findFirst()
                .orElseThrow();
    }

    private static CandidateView findCandidate(SessionProjection projection, String candidateId) {
        return active(projection).economy().personnel().candidates().stream()
                .filter(c -> c.id().equals(candidateId))
                .findFirst()
                .orElseThrow();
    }

    private static String findFinishedFacilityId(SessionProjection projection, String bodyId, String typeId) {
        return active(projection).economy().facilities().stream()
                .filter(f -> bodyId.equals(f.bodyId()) && typeId.equals(f.typeId()) && f.remainingWork() == 0)
                .map(FacilityView::facilityId)
                .findFirst()
                .orElseThrow();
    }

    private static FacilityView facilityById(SessionProjection projection, String facilityId) {
        return active(projection).economy().facilities().stream()
                .filter(f -> facilityId.equals(f.facilityId()))
                .findFirst()
                .orElseThrow();
    }

    private static int localForceDroidStock(PlaySession session, String bodyId) {
        return session.campaignDiagnostics().orElseThrow().strategic().forces().localForces().stream()
                .filter(e -> bodyId.equals(e.value().body().taggedKey()))
                .findFirst()
                .orElseThrow()
                .value()
                .items()
                .get(12);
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
            case PendingNoticeView.None() -> throw new AssertionError("Expected non-empty notice");
        };
    }

    private static final class FaultableSaveStorage implements SaveStorage {
        private record Stored(SaveKind kind, CampaignSnapshot snapshot, String sha256) {}

        private final Map<SaveSlot, Stored> slots = new HashMap<>();
        private final Map<SaveSlot, String> forcedLoadFailures = new HashMap<>();
        private WriteResult forcedNextWriteResult;
        private String nextWriteWarning = "";
        private int seq;

        void setNextWriteWarning(String warning) {
            this.nextWriteWarning = warning;
            this.forcedNextWriteResult = null;
        }

        void setNextWriteResult(WriteResult result) {
            this.forcedNextWriteResult = result;
        }

        void setSlotLoadFailure(SaveSlot slot, String detail) {
            forcedLoadFailures.put(slot, detail);
        }

        void copySlotFrom(FaultableSaveStorage other, SaveSlot slot) {
            Stored s = other.slots.get(slot);
            if (s != null) {
                slots.put(slot, s);
            }
        }

        boolean has(SaveSlot slot) {
            return slots.containsKey(slot);
        }

        CampaignSnapshot snapshot(SaveSlot slot) {
            Stored s = slots.get(slot);
            return s != null ? s.snapshot() : null;
        }

        @Override
        public void invalidateSummaries() {}

        @Override
        public WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
            if (forcedNextWriteResult != null) {
                WriteResult next = forcedNextWriteResult;
                forcedNextWriteResult = null;
                return next;
            }
            String sha = String.format("%064x", ++seq);
            slots.put(slot, new Stored(kind, snapshot, sha));
            String warn = nextWriteWarning;
            nextWriteWarning = "";
            return new WriteResult.Written(sha, warn);
        }

        @Override
        public LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue) {
            String forcedFail = forcedLoadFailures.get(slot);
            if (forcedFail != null) {
                return new LoadResult.Failed(forcedFail);
            }
            Stored stored = slots.get(slot);
            if (stored == null) {
                return new LoadResult.Failed("Slot is empty");
            }
            return new LoadResult.Loaded(stored.kind(), stored.snapshot(), stored.sha256());
        }

        @Override
        public List<SaveSlotSummary> listSummaries(DefinitionCatalogue catalogue) {
            var summaries = new ArrayList<SaveSlotSummary>(SaveSlot.ManualSlot.MAX_SLOT + 1);
            for (int i = SaveSlot.ManualSlot.MIN_SLOT; i <= SaveSlot.ManualSlot.MAX_SLOT; i++) {
                summaries.add(summarise(new SaveSlot.ManualSlot(i)));
            }
            summaries.add(summarise(new SaveSlot.RollingSlot()));
            return List.copyOf(summaries);
        }

        private SaveSlotSummary summarise(SaveSlot slot) {
            Stored stored = slots.get(slot);
            if (stored == null) {
                return new SaveSlotSummary.Empty(slot);
            }
            CampaignSnapshot snapshot = stored.snapshot();
            return new SaveSlotSummary.Occupied(
                    slot,
                    stored.kind(),
                    snapshot.heroId(),
                    snapshot.date(),
                    snapshot.credits(),
                    snapshot.capturedRevision(),
                    snapshot.activeScreen());
        }
    }
}
