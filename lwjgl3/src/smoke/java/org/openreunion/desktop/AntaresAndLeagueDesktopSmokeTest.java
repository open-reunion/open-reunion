package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.LocalActor;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * End-to-end Wayland desktop smoke exercising Antares Talk {@code 9} Eran rescue ({@code q1 -> q2 -> q3} and line
 * {@code 46}), pre-removal {@code TRADE_ROUTE_INSPECTOR} evacuation and Scene {@code 7} supernova playback,
 * destroyed-Antares Star Map and Destination Picker hotspot {@code 19} suppression, Space Local Bartender tip and Eran
 * Menu {@code 2} deal with {@code ERAN_RETURNED} ({@code MESSAGE.TXT} line {@code 40}), Messages Log line {@code 44},
 * and Disk QuickSave/Load lifecycle across GL frames.
 */
class AntaresAndLeagueDesktopSmokeTest {
    private static final String HOME = "amnesty.p5";
    private static final String ANTARES_2 = "antares.p2";
    private static final int TOOLBAR_Y = 16;
    private static final int TOOLBAR_PAGE_TOGGLE_X = 304;
    private static final int TAB_SYSTEM_X = 288;
    private static final int TAB_ANTARES_Y = 115;
    private static final int DISK_ROW_X = 60;
    private static final int DISK_ROW_13_Y = 170;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Antares evacuation, supernova scene, Eran rescue, and Disk quick-save lifecycle pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "AntaresAndLeague");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("antares-and-league");
        var runner = new SmokeStepRunner(captureDir);
        Path savesDir = scratch.resolve("saves");
        var prefStore = PreferencesPersistence.forFile(scratch.resolve("config/preferences.json"));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.TRADE_ROUTES, true)
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(media);
        prefStore.save(prefs);
        SaveStorage storage = new FileSaveStorage(savesDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                SmokeStepRunner.readSmokeSeed(),
                storage);
        var app = DesktopApplication.forTesting(session, prefs, prefStore);
        String[] trackBeforeScene7 = {""};

        // 1. Entry Menu -> New Game Setup -> Hero 1 -> Command Room -> dismiss hero splash.
        runner.addClick(
                "entry-new-game",
                SmokeStepRunner.scenePoint(160, 62),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                        "Expected NEW_GAME_SETUP"));
        runner.addClick(
                "setup-next",
                (_, lw, lh) -> {
                    DesktopUiLayout.UiRect next =
                            DesktopUiLayout.newGameSetup(lw, lh).nextButton();
                    return new double[] {next.centreX(), next.centreY()};
                },
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.HERO_SELECTION,
                        "Expected HERO_SELECTION"));
        runner.addClick(
                "hero-one",
                SmokeStepRunner.scenePoint(240, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM"));
        runner.addClick(
                "hero-splash-dismiss",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().heroConfirmationSplash() == null, "Expected hero splash dismissed"));

        // 2. Pace-jump to armed Talk 9 + Antares route state, advance Carrier arrival to line 45, complete Talk 9
        // rescue (q1 -> q2 -> q3), and dismiss line 46.
        runner.addPreAndRender(
                "pace-jump-arm-talk9-arrival",
                (a, _, _) -> {
                    armTalk9AndDestroySave(a.session(), storage, catalogue);
                    assertApplied(a.session(), new GameCommand.OpenFleetControl());
                    assertApplied(a.session(), new GameCommand.OpenDestinationPicker());
                    assertApplied(a.session(), new GameCommand.OrderFleetMove("1", ANTARES_2));
                    advanceHoursUntil(
                            a.session(),
                            160,
                            () -> active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                    && sm.lineNumber() == 45);
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                && sm.lineNumber() == 45,
                        "Expected StoryMessageLine 45 modal on Carrier arrival at antares.p2"));
        runner.addClick(
                "ack-line45-enter-talk9",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK
                                    && active(a).economy().diplomacy().interaction()
                                            instanceof ActiveInteractionView.AlienTalk talk
                                    && talk.talkId() == 9
                                    && talk.menuNumber() == 1,
                            "Expected ALIEN_TALK 9 Menu 1 after line 45 ACK");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-talk9-eran-menu1");
                });
        addTalk9Step(runner, "q1", 1, 2);
        addTalk9Step(runner, "q2", 2, 3);
        addTalk9Step(runner, "q3", 3, 0);
        runner.addClick(
                "ack-line46-rescue",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                    && active(a).pendingNotice() instanceof PendingNoticeView.None
                                    && Integer.valueOf(2)
                                            .equals(active(a)
                                                    .economy()
                                                    .spaceLocal()
                                                    .availability()
                                                    .get(LocalActor.ERAN)),
                            "Expected Eran patron unlocked (availability 2) after Talk 9 rescue");
                });

        // 3. Occupy TRADE_ROUTE_INSPECTOR + Antares zoom before line 27 supernova; ACK line 27 -> Scene 7 (PIC7.PIC)
        // with preserved music track and cleared zoom; dismiss Scene 7 -> COMMAND_ROOM.
        runner.addPreAndRender(
                "occupy-route-inspector-and-advance-supernova",
                (a, _, _) -> {
                    var admitted = a.session().admittedMediaSet().orElseThrow();
                    a.audioController().selectMusicTrack(admitted, 1);
                    trackBeforeScene7[0] = a.audioController().activeTrackKey();
                    assertApplied(a.session(), new GameCommand.OpenStarMap());
                    assertApplied(a.session(), new GameCommand.SwitchStarMapSystem("antares"));
                    a.uiState().survey().setStarMapSystemId("antares");
                    a.uiState().survey().setStarMapZoomedBodyId(ANTARES_2);
                    assertApplied(a.session(), new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
                    assertApplied(a.session(), new GameCommand.SelectFleetGroup("2"));
                    assertApplied(a.session(), new GameCommand.OpenTradeRouteInspector());
                    advanceHoursUntil(
                            a.session(),
                            700,
                            () -> active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                    && sm.lineNumber() == 27);
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.TRADE_ROUTE_INSPECTOR
                                && active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                && sm.lineNumber() == 27,
                        "Expected TRADE_ROUTE_INSPECTOR occupied when StoryMessageLine 27 fires"));
        runner.addClick(
                "ack-line27-evacuate-scene7",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_SCENE
                                    && active(a).economy().diplomacy().activeAlienScene() == 7,
                            "Expected ALIEN_SCENE 7 evacuation after line 27 ACK");
                    SmokeStepRunner.require(
                            active(a).economy().starMap().antaresDestroyed(), "Expected antaresDestroyed committed");
                    SmokeStepRunner.require(
                            a.uiState().survey().starMapZoomedBodyId().isEmpty(),
                            "Expected Antares zoomed body cleared on supernova");
                    SmokeStepRunner.require(
                            trackBeforeScene7[0].equals(a.audioController().activeTrackKey()),
                            "Expected active music track preserved across Scene 7");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-scene7-supernova");
                });
        runner.addClick(
                "dismiss-scene7-to-command-room",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM after Scene 7 click dismiss"));

        // 4. Verify destroyed Antares Star Map renders empty starfield and Destination Picker suppresses hotspot 19.
        runner.addKeyJustPressed(
                "open-starmap-destroyed-antares",
                Input.Keys.F3,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                        "Expected STAR_MAP via F3"));
        runner.addClick(
                "switch-starmap-antares",
                SmokeStepRunner.scenePoint(TAB_SYSTEM_X, TAB_ANTARES_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            "antares".equals(a.uiState().survey().starMapSystemId()),
                            "Expected Star Map viewing destroyed Antares");
                    SmokeStepRunner.require(
                            StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                                            catalogue, active(a), a.uiState().survey())
                                    .isEmpty(),
                            "Expected zero Star Map placements for destroyed Antares");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-destroyed-antares-starmap");
                });
        runner.addKeyJustPressed(
                "exit-starmap-to-command-room",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected Escape from STAR_MAP back to COMMAND_ROOM"));
        runner.addClick(
                "open-ship-info-for-picker", SmokeStepRunner.scenePoint(220, 75), Input.Buttons.LEFT, false, null);
        runner.addWaitUntil(
                "wait-ship-info-door",
                60,
                a -> a.session().projection().activeScreen() == NavigationScreen.SHIP_INFO,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SHIP_INFO,
                        "Expected SHIP_INFO after Command Room door animation"));
        runner.addPreAndRender(
                "select-escort-on-ship-info",
                (a, _, _) -> assertApplied(a.session(), new GameCommand.SelectFleetGroup("3")),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "3".equals(active(a).economy().fleets().selectedMobileFleetId()),
                        "Expected hyperdrive Escort fleet 3 selected"));
        addCachedClick(
                runner,
                "open-fleet-control-from-ship-info",
                locateToolbarCommand(ToolbarCommand.CONTROL_PANEL),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                        "Expected FLEET_CONTROL from SHIP_INFO toolbar"));
        runner.addClick(
                "open-picker-for-escort",
                SmokeStepRunner.scenePoint(160, 168),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.DESTINATION_PICKER,
                        "Expected DESTINATION_PICKER"));
        runner.addClick(
                "zoom-out-picker-to-systems",
                SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().survey().starMapZoomedBodyId().isEmpty(), "Expected unzoomed Destination Picker"));
        runner.addClick(
                "picker-switch-to-destroyed-antares",
                SmokeStepRunner.scenePoint(TAB_SYSTEM_X, TAB_ANTARES_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            "antares".equals(a.uiState().survey().starMapSystemId()),
                            "Expected Destination Picker on destroyed Antares");
                    SmokeStepRunner.require(
                            DesktopInputRouter.activeScreenHotspots(
                                            a, a.session().projection(), a.uiState())
                                    .stream()
                                    .noneMatch(h -> h.logicalId() == 19 || h.logicalId() >= 20),
                            "Expected hotspot 19 and planet hotspots suppressed on destroyed Antares");
                });
        runner.addClick(
                "picker-dead-star-noop",
                SmokeStepRunner.scenePoint(160, 124),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.DESTINATION_PICKER,
                        "Expected clicking destroyed Antares star centre to remain in DESTINATION_PICKER"));
        runner.addKeyJustPressed(
                "cancel-picker-to-fleet",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                        "Expected Escape to cancel Destination Picker back to FLEET_CONTROL"));
        runner.addKeyJustPressed(
                "exit-fleet-to-command-room",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected Escape from FLEET_CONTROL back to COMMAND_ROOM"));

        // 5. Space Local Bartender tip (q12 -> q13) -> Eran Menu 2 (q2 -> q3 -> q4 -> q6) -> ERAN_RETURNED (line
        // 40) -> line 44 -> MESSAGES_LOG -> QuickSave/Load -> Clean Exit.
        runner.addPreAndRender(
                "pace-jump-arm-league-space-local",
                (a, _, _) -> armLeagueSpaceLocalSave(a.session(), storage, catalogue),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                && active(a).economy().starMap().antaresDestroyed(),
                        "Expected COMMAND_ROOM with destroyed Antares for Space Local League step"));
        runner.addClick(
                "open-space-local",
                SmokeStepRunner.scenePoint(105, 65),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SPACE_LOCAL,
                        "Expected SPACE_LOCAL"));
        runner.addClick("select-bartender", SmokeStepRunner.scenePoint(58, 105), Input.Buttons.LEFT, false, null);
        addBarQuestionClickAndAdvance(runner, "bartender-q12", 12, null);
        addBarQuestionClickAndAdvance(
                runner,
                "bartender-q13",
                13,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().hasFlag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID),
                        "Expected bartender-league-tip-paid set after Bartender League tip"));
        runner.addClick(
                "select-eran-booth",
                SmokeStepRunner.scenePoint(120, 165),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer
                                && offer.actor() == LocalActor.ERAN,
                        "Expected ERAN offer open on booth click"));
        addBarQuestionClickAndAdvance(runner, "eran-q2", 2, null);
        addBarQuestionClickAndAdvance(runner, "eran-q3", 3, null);
        addBarQuestionClickAndAdvance(runner, "eran-q4", 4, null);
        addBarQuestionClickAndAdvance(
                runner,
                "eran-q6",
                6,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().activeJobs().stream()
                                .anyMatch(j -> j.actor() == LocalActor.ERAN),
                        "Expected active ERAN deal job after q6"));
        runner.addPreAndRender(
                "advance-eran-deal-return",
                (a, _, _) -> {
                    setEranJobTimerToOneHour(a.session(), storage, catalogue);
                    advanceOneHourStopAtNotice(a.session());
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.LocalJobReturned job
                                    && "ERAN_RETURNED".equals(job.kind()),
                            "Expected ERAN_RETURNED modal notice");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-eran-returned-line40");
                });
        runner.addClick(
                "ack-eran-line40-to-line44",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                && sm.lineNumber() == 44,
                        "Expected StoryMessageLine 44 after ERAN_RETURNED line 40 ACK"));
        runner.addClick(
                "ack-line44-to-command-room",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                && active(a).pendingNotice() instanceof PendingNoticeView.None
                                && active(a)
                                        .economy()
                                        .spaceLocal()
                                        .hasFlag(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED),
                        "Expected eran-league-mission-accepted and settled COMMAND_ROOM after line 44 ACK"));
        runner.addClick(
                "open-messages-log",
                SmokeStepRunner.scenePoint(20, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.MESSAGES_LOG,
                            "Expected MESSAGES_LOG from Command Room console");
                    SmokeStepRunner.require(
                            active(a).economy().messages().stream()
                                    .anyMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == 44),
                            "Expected Message line 44 recorded in Messages Log");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-messages-log-line44");
                });
        runner.addKeyJustPressed(
                "close-messages-log",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected Escape from MESSAGES_LOG to return to COMMAND_ROOM"));
        runner.addKeyJustPressed(
                "quicksave-post-deal",
                Input.Keys.F11,
                false,
                (_, _, _, _, _) -> SmokeStepRunner.require(
                        Files.exists(savesDir.resolve("autosave.json")), "Expected F11 autosave.json written"));
        runner.addClick(
                "command-room-page2-for-disk",
                SmokeStepRunner.scenePoint(TOOLBAR_PAGE_TOGGLE_X, TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "open-disk-for-reload",
                SmokeStepRunner.scenePoint(toolbarSlotX(4), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Expected CAMPAIGN_DISK"));
        runner.addClick(
                "select-autosave-row13",
                SmokeStepRunner.scenePoint(DISK_ROW_X, DISK_ROW_13_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().diskSelectedSlot() == 13, "Expected autosave row 13 selected"));
        runner.addClick(
                "load-autosave-row13",
                SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM restored from autosave.json");
                    SmokeStepRunner.require(
                            active(a).economy().starMap().antaresDestroyed()
                                    && active(a)
                                            .economy()
                                            .spaceLocal()
                                            .hasFlag(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED),
                            "Expected destroyed Antares and Eran Undorling deal preserved on reload");
                });
        runner.addKeyJustPressed(
                "escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "AntaresAndLeague");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "AntaresAndLeagueDesktopSmokeTest expected EXITED");
        System.out.println("ANTARES_AND_LEAGUE_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static void addTalk9Step(SmokeStepRunner runner, String tag, int questionLine, int nextExpectedMenu) {
        addCachedClick(runner, "talk9-select-" + tag, locateTalkQuestionRow(questionLine), Input.Buttons.LEFT, null);
        runner.addClick("talk9-reveal-" + tag, SmokeStepRunner.scenePoint(80, 160), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "talk9-advance-" + tag,
                SmokeStepRunner.scenePoint(80, 160),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    if (nextExpectedMenu == 0) {
                        SmokeStepRunner.require(
                                a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                        && active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                        && sm.lineNumber() == 46,
                                "Expected StoryMessageLine 46 after terminal Talk 9 choice");
                    } else {
                        SmokeStepRunner.require(
                                active(a).economy().diplomacy().interaction()
                                                instanceof ActiveInteractionView.AlienTalk talk
                                        && talk.menuNumber() == nextExpectedMenu
                                        && !talk.locked(),
                                "Expected Talk 9 Menu " + nextExpectedMenu + " after " + tag);
                    }
                });
    }

    private static void addBarQuestionClickAndAdvance(
            SmokeStepRunner runner, String tag, int questionId, SmokeStepRunner.PostFrameCheck postCheck) {
        addCachedClick(runner, tag + "-select", locateBarQuestionRow(questionId), Input.Buttons.LEFT, null);
        runner.addClick(tag + "-reveal", SmokeStepRunner.scenePoint(80, 160), Input.Buttons.LEFT, false, null);
        runner.addClick(tag + "-advance", SmokeStepRunner.scenePoint(80, 160), Input.Buttons.LEFT, false, postCheck);
    }

    private static SmokeStepRunner.CursorLocator locateTalkQuestionRow(int targetQuestionLine) {
        return (app, lw, lh) -> {
            int matchedRow = -1;
            for (int r = 1; r <= 7; r++) {
                if (DiplomacyAndLocalInput.wrappedAlienTalkQuestionLineAtRow(
                                app, app.session().projection(), r)
                        == targetQuestionLine) {
                    matchedRow = r;
                    break;
                }
            }
            SmokeStepRunner.require(
                    matchedRow > 0, "Expected AlienTalk menu row for question line " + targetQuestionLine);
            int sy = 134 + ((matchedRow - 1) * 9) + 4;
            var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(40.5, sy + 0.5);
            return new double[] {vp.x(), vp.y()};
        };
    }

    private static SmokeStepRunner.CursorLocator locateBarQuestionRow(int targetQuestionId) {
        return (app, lw, lh) -> {
            int matchedRow = -1;
            for (int r = 1; r <= 7; r++) {
                if (DiplomacyAndLocalInput.wrappedBarQuestionIdAtRow(
                                app, app.session().projection(), r)
                        == targetQuestionId) {
                    matchedRow = r;
                    break;
                }
            }
            SmokeStepRunner.require(matchedRow > 0, "Expected Space Local question row for id " + targetQuestionId);
            int sy = 134 + ((matchedRow - 1) * 9) + 4;
            var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(40.5, sy + 0.5);
            return new double[] {vp.x(), vp.y()};
        };
    }

    private static void addCachedClick(
            SmokeStepRunner runner,
            String label,
            SmokeStepRunner.CursorLocator locator,
            int button,
            SmokeStepRunner.PostFrameCheck postCheck) {
        double[] cached = new double[2];
        runner.addRelease(
                label + ":arm",
                (app, lw, lh) -> {
                    double[] pt = locator.locate(app, lw, lh);
                    cached[0] = pt[0];
                    cached[1] = pt[1];
                    return pt;
                },
                false,
                null);
        runner.addPress(label + ":press", (_, _, _) -> cached, button, false, postCheck);
        runner.addRelease(label + ":release", (_, _, _) -> cached, false, null);
    }

    private static SmokeStepRunner.CursorLocator locateToolbarCommand(ToolbarCommand command) {
        return (app, lw, lh) -> {
            ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                    app.session().catalogue(), app.session().gateway().readProjection(), app.uiState());
            int foundSlot = -1;
            for (int i = 0; i < ToolbarSlots.SLOTS_PER_PAGE; i++) {
                if (tb.commandAt(i).filter(cmd -> cmd == command).isPresent()) {
                    foundSlot = i + 1;
                    break;
                }
            }
            SmokeStepRunner.require(foundSlot > 0, "Expected command " + command + " on page 1 toolbar");
            int sx = ((foundSlot - 1) * 48) + 20;
            var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx + 0.5, 16.5);
            return new double[] {vp.x(), vp.y()};
        };
    }

    private static int toolbarSlotX(int slot1Based) {
        return ((slot1Based - 1) * 48) + 20;
    }

    private static void armTalk9AndDestroySave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "smoke-talk9-destroy",
                fx -> fx.credits(900_000L)
                        .markInventionsDone(List.of("hyperspace-drive"))
                        .storyGrade(5)
                        .editStoryClocks(sc -> sc.toBuilder()
                                .jaanosianMeeting1Done(true)
                                .jaanosianMeeting2Done(true)
                                .jaanosianSosDone(true)
                                .jaanosianFallDone(true)
                                .morgrulAttack1Done(true)
                                .morgrulAttack2Done(true)
                                .firstJumpSeen(true)
                                .morgrulAttack3Done(true)
                                .morgrulWave3FollowUpDone(true)
                                .driftingShipDone(true)
                                .kallFirstClockDone(true)
                                .kallReinforcementSent(true)
                                .kallTurnDone(true)
                                .kallJointAttackDone(true)
                                .firstBattleWon(true)
                                .morgrulAttack3Won(true)
                                .phelonianTalkDone(true)
                                .morgrulBeaten(true)
                                .antaresWarned(true)
                                .antaresRescueTalkArmed(true)
                                .antaresDestroyed(false)
                                .antaresDestroyTimer(300)
                                .build())
                        .setSystemKnowledge("antares", SystemKnowledge.EXPLORED)
                        .markBodyKnown(ANTARES_2, 25)
                        .clearPlayerFleets()
                        .upsertFleet(
                                "1",
                                "Probe",
                                FleetKind.CARRIER,
                                FleetStatus.ORBITING,
                                HOME,
                                0,
                                0,
                                0,
                                Map.of(UnitClass.HUNTER, 1))
                        .upsertFleet(
                                "2",
                                "Trade 2",
                                FleetKind.TRADE,
                                FleetStatus.DOCKED,
                                HOME,
                                0,
                                0,
                                0,
                                Map.of(UnitClass.HUNTER, 1))
                        .upsertFleet(
                                "3",
                                "Escort",
                                FleetKind.ARMY,
                                FleetStatus.ORBITING,
                                HOME,
                                0,
                                0,
                                0,
                                Map.of(UnitClass.DESTROYER, 1))
                        .upsertFleetSlotAttachments("3", UnitClass.DESTROYER, 0, 2, 0, 0)
                        .clearTradeRoutes()
                        .upsertTradeRoute("2", List.of(HOME, ANTARES_2), 0, 1, TradeRoutePhase.DOCKED, 2, false)
                        .unlockAllFleetAccess(3L, "1")
                        .appointRole(StaffRole.PILOT, "julie-anne-roxford", 25));
    }

    private static void armLeagueSpaceLocalSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "smoke-league-bar",
                fx -> fx.credits(400_000L)
                        .storyGrade(5)
                        .editStoryClocks(sc -> sc.toBuilder()
                                .morgrulBeaten(true)
                                .antaresDestroyed(true)
                                .leagueFirstAttackDone(true)
                                .build())
                        .setSystemKnowledge("orionis", SystemKnowledge.EXPLORED)
                        .setSystemKnowledge("lyrae", SystemKnowledge.EXPLORED)
                        .setSystemKnowledge("antares", SystemKnowledge.EXPLORED)
                        .setFactionRelation("eran", "", true, FactionRelation.ALLIED)
                        .setFactionRelation("lisonian", "lyrae.p7", true, FactionRelation.HOSTILE)
                        .setFactionRelation("undorling", "lyrae.p3", true, FactionRelation.HOSTILE)
                        .setLocalAvailability(LocalActor.ERAN, 2)
                        .setLocalAvailability(LocalActor.BARTENDER, 0)
                        .setLocalAvailability(LocalActor.PIRATE, 0)
                        .setLocalFlags(Set.of()));
    }

    private static void setEranJobTimerToOneHour(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session, storage, catalogue, "smoke-eran-job-1hr", fx -> fx.setAllLocalJobHours(1));
    }

    private static void advanceHoursUntil(PlaySession session, int maxHours, BooleanSupplier condition) {
        for (int h = 0; h < maxHours; h++) {
            if (condition.getAsBoolean()) {
                return;
            }
            assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int tick = 0; tick < 80; tick++) {
                if (condition.getAsBoolean()) {
                    return;
                }
                CampaignView.Active cur = active(session);
                PendingNoticeView notice = cur.pendingNotice();
                if (!(notice instanceof PendingNoticeView.None)) {
                    assertApplied(session, new GameCommand.AcknowledgeNotice(noticeId(notice)));
                    continue;
                }
                if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                    assertApplied(session, new GameCommand.DismissAlienScene());
                    continue;
                }
                if (cur.owedHourPending() || cur.opportunityCounter() >= 100) {
                    assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                    continue;
                }
                assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                if (!active(session).owedHourPending() && active(session).opportunityCounter() == 0) {
                    break;
                }
            }
        }
        SmokeStepRunner.require(
                condition.getAsBoolean(), "Smoke condition not satisfied within " + maxHours + " hours");
    }

    private static void advanceOneHourStopAtNotice(PlaySession session) {
        int before = active(session).elapsedHours();
        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                return;
            }
            assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return active(app.session());
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static void assertApplied(PlaySession session, GameCommand command) {
        var out = session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        SmokeStepRunner.require(
                out.status() == CommandStatus.APPLIED, "Expected APPLIED for " + command + ", got " + out.detail());
    }

    private static String noticeId(PendingNoticeView notice) {
        return switch (notice) {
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

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object obj) {
        return (Map<String, Object>) obj;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> asObjectList(Object obj) {
        return (List<Map<String, Object>>) obj;
    }
}
