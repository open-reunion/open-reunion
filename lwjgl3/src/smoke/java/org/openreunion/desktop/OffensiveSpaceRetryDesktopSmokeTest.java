package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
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
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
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
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * End-to-end Wayland desktop smoke verifying zoomed Star Map [71] Mirach 3 assault, live Descriptor 29 -> 30 SPLOST
 * defeat, GL texture reuse on static {@code SPACE_COMBAT_RESULT} and {@code GROUND_ASSIGNMENT} screens, [65] post-loss
 * return to {@code STAR_MAP} focused and zoomed on {@code mirach.p3} with fleet selection reset followed by [33] zoom
 * out, an explicit save-patched smoke pace jump into paid replacement manufacturing/fitting/dispatch (via UI toolbar
 * recipe scrolling, Group Composition, and Fleet Control Launch/Move -> Destination Picker), retry victory
 * {@code SPVICT}, and [65] handoff into offensive {@code GROUND_ASSIGNMENT}.
 */
class OffensiveSpaceRetryDesktopSmokeTest {
    private static final String HOME = "amnesty.p5";
    private static final String MIRACH_3 = "mirach.p3";
    private static final String MIRACH_3_M1 = "mirach.p3.m1";
    private static final String MIRACH_3_M2 = "mirach.p3.m2";
    private static final String PHOENIX_3 = "phoenix.p3";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Offensive space combat encounter and retry flow preserve campaign state")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "OffensiveSpaceRetry");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("offensive-space-retry");
        var runner = new SmokeStepRunner(captureDir);
        Path savesDir = scratch.resolve("saves");
        var prefStore = PreferencesPersistence.forFile(scratch.resolve("config/preferences.json"));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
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

        // 1. Entry -> New Game Setup -> Hero 1 -> Command Room -> dismiss hero splash.
        runner.addClick(
                "entry-new-game",
                SmokeStepRunner.scenePoint(160, 62),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                        "Expected NEW_GAME_SETUP"));
        runner.addKeyJustPressed(
                "new-game-next",
                Input.Keys.ENTER,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.HERO_SELECTION,
                        "Expected HERO_SELECTION"));
        runner.addClick(
                "select-hero1",
                SmokeStepRunner.scenePoint(240, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                && a.uiState().heroConfirmationSplash() != null,
                        "Expected Hero 1 splash"));
        runner.addClick(
                "dismiss-hero-splash",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().heroConfirmationSplash() == null, "Expected splash dismissed"));

        // 2. Arm Battle 1 probe save -> zoomed Star Map on Mirach 3 -> select Strike -> launch via [71].
        runner.addPreAndRender(
                "open-mirach-star-map",
                (a, _, _) -> {
                    armMirachProbeSave(a.session(), storage, catalogue);
                    assertApplied(a.session(), new GameCommand.OpenStarMap());
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP, "Expected STAR_MAP"));
        addCachedClick(
                runner,
                "switch-to-mirach-system",
                locateScreenHotspotCaption(NavigationScreen.STAR_MAP, "MIRACH"),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "mirach".equals(a.uiState().survey().starMapSystemId()), "Expected Mirach system active"));
        addCachedClick(
                runner,
                "zoom-mirach3",
                locateScreenHotspotCaption(NavigationScreen.STAR_MAP, "Mirach 3"),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        MIRACH_3.equals(a.uiState().survey().starMapZoomedBodyId()), "Expected zoomed mirach.p3"));
        addCachedClick(
                runner,
                "select-strike-tab",
                locateScreenHotspotCaption(NavigationScreen.STAR_MAP, "Strike"),
                Input.Buttons.LEFT,
                (a, _, _, fbw, fbh) -> {
                    ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                            a.session().catalogue(), a.session().gateway().readProjection(), a.uiState());
                    SmokeStepRunner.require(
                            tb.contains(ToolbarCommand.GROUND_WAR), "Expected GROUND_WAR on zoomed Star Map toolbar");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-zoomed-star-map-mirach3");
                });

        int[] initialCinemaScript = {0};
        addCachedClick(
                runner,
                "launch-offensive-space-battle1",
                locateToolbarCommand(ToolbarCommand.GROUND_WAR),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT,
                            "Expected SPACE_COMBAT on [71]");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("attack"), "Expected attack SFX");
                    initialCinemaScript[0] = a.uiState().spaceCombatCinema().currentScript();
                });
        runner.addWaitUntil(
                "wait-space-cinema-render",
                60,
                a -> a.session().projection().activeScreen() != NavigationScreen.SPACE_COMBAT
                        || a.uiState().spaceCombatCinema().currentScript() != initialCinemaScript[0]
                        || a.uiState().spaceCombatCinema().hasNonCurtainPixels(),
                (a, _, _, fbw, fbh) -> {
                    if (a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT) {
                        runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-space-combat-offensive-live");
                    }
                });
        runner.addWaitForSpaceCombatResult("wait-space-battle1-loss", 2_500, (a, _, _, fbw, fbh) -> {
            SpaceCombatResultView loss = active(a).economy().spaceCombat().result();
            SmokeStepRunner.require(
                    loss.active() && !loss.playerWon() && !loss.retreated() && !loss.groundHandoff(),
                    "Expected offensive defeat SPACE_COMBAT_RESULT");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-space-combat-splost");
        });

        // Verify live OpenGL texture reuse on idle SPACE_COMBAT_RESULT.
        long[] splostIdleUploads = {0L};
        long[] splostIdleCached = {0L};
        runner.addMove("splost-park-cursor", SmokeStepRunner.scenePoint(0, 199), (a, _, _, _, _) -> {
            splostIdleUploads[0] = a.presenter().uploads();
            splostIdleCached[0] = a.presenter().cachedPresents();
        });
        runner.addIdleFrame(
                "splost-idle-1",
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.presenter().uploads() == splostIdleUploads[0]
                                && a.presenter().cachedPresents() == splostIdleCached[0] + 1L,
                        "Expected cached present without GPU texture upload on idle frame 1"));
        runner.addIdleFrame(
                "splost-idle-2",
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.presenter().uploads() == splostIdleUploads[0]
                                && a.presenter().cachedPresents() == splostIdleCached[0] + 2L,
                        "Expected cached present without GPU texture upload on idle frame 2"));

        // 3. Click END BATTLE [65] -> plays endbattl SFX, returns to STAR_MAP focused & zoomed on mirach.p3 with
        // selected fleet index cleared, then zoom out via [33].
        addCachedClick(
                runner,
                "end-space-loss-battle",
                locateToolbarCommand(ToolbarCommand.END_BATTLE),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("endbattl"),
                            "Expected endbattl SFX on [65]");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                            "Expected STAR_MAP after offensive space defeat [65]");
                    SmokeStepRunner.require(
                            "mirach".equals(active(a).economy().starMap().selectedSystemId()),
                            "Expected mirach system focus after offensive loss");
                    SmokeStepRunner.require(
                            MIRACH_3.equals(a.uiState().survey().starMapZoomedBodyId()),
                            "Expected preserved mirach.p3 zoom on post-loss return");
                    SmokeStepRunner.require(
                            a.uiState().survey().starMapSelectedFleetIdx() == 0,
                            "Expected cleared Star Map selected fleet tab on post-loss return");
                });
        addCachedClick(
                runner,
                "zoom-out-post-loss-mirach3",
                locateToolbarCommand(ToolbarCommand.ZOOM_OUT),
                Input.Buttons.LEFT,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().survey().starMapZoomedBodyId().isEmpty(),
                            "Expected cleared Star Map zoom after [33] Zoom Out");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-post-loss-star-map");
                });

        // 4. Paid Destroyer manufacture, Group Composition fit, Fleet Control Launch + Destination Picker dispatch,
        // retry
        // win -> GROUND_ASSIGNMENT.
        runner.addPreAndRender(
                "open-info-buy-destroyer",
                (a, _, _) -> {
                    armPostLossRefitSave(a.session(), storage, catalogue);
                    assertApplied(a.session(), new GameCommand.OpenInfoBuy());
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.INFO_BUY,
                        "Expected INFO_BUY before selecting destroyer"));
        int maxRecipeSteps = catalogue.recipes().size();
        for (int s = 0; s < maxRecipeSteps; s++) {
            boolean lastScrollCheck = (s == maxRecipeSteps - 1);
            addCachedClick(
                    runner,
                    "scroll-info-buy-" + s,
                    locateProjectDownUntilRecipe("destroyer"),
                    Input.Buttons.LEFT,
                    lastScrollCheck
                            ? (a, _, _, _, _) -> {
                                var unlocked =
                                        SurveyUiState.unlockedEntries(active(a).economy());
                                int idx = a.uiState().survey().infoBuySelectedIndex();
                                SmokeStepRunner.require(
                                        "destroyer".equals(unlocked.get(idx).recipeId()),
                                        "Expected destroyer selected on INFO_BUY via CMD_PROJECT_DOWN");
                            }
                            : null);
        }
        addCachedClick(runner, "buy-item-destroyer", SmokeStepRunner.scenePoint(100, 16), Input.Buttons.LEFT, null);
        addCachedClick(runner, "plus-one-destroyer", SmokeStepRunner.scenePoint(55, 16), Input.Buttons.LEFT, null);
        addCachedClick(
                runner,
                "confirm-buy-destroyer",
                SmokeStepRunner.scenePoint(200, 16),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> {
                    int q = SurveyUiState.unlockedEntries(active(a).economy()).stream()
                            .filter(e -> "destroyer".equals(e.recipeId()))
                            .findFirst()
                            .orElseThrow()
                            .queue();
                    SmokeStepRunner.require(q == 1, "Expected 1 Destroyer queued via INFO_BUY");
                });

        runner.addPreAndRender(
                "finish-mfg-and-open-group-comp",
                (a, _, _) -> {
                    advanceHoursUntil(
                            a.session(),
                            20,
                            () -> active(a.session()).economy().homeItemStock().getOrDefault("destroyer", 0) >= 1);
                    assertApplied(a.session(), new GameCommand.OpenShipInfo());
                    assertApplied(a.session(), new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
                    assertApplied(a.session(), new GameCommand.SelectFleetGroup("1"));
                    assertApplied(a.session(), new GameCommand.OpenGroupComposition(false));
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.GROUP_COMPOSITION,
                        "Expected GROUP_COMPOSITION"));
        addCachedClick(
                runner,
                "fit-paid-destroyer",
                locateHotspotById(NavigationScreen.GROUP_COMPOSITION, 10),
                Input.Buttons.LEFT,
                (a, _, _, fbw, fbh) -> {
                    PlayerFleetView strike = findFleet(active(a), "1");
                    SmokeStepRunner.require(
                            findSlot(strike, 0, 2).count() == 6,
                            "Expected paid Destroyer fitted into Strike (total 6)");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-group-comp-refit");
                });

        addCachedClick(
                runner,
                "open-fleet-control-panel",
                locateToolbarCommand(ToolbarCommand.CONTROL_PANEL),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                        "Expected FLEET_CONTROL on CMD_CONTROL_PANEL"));
        addCachedClick(
                runner,
                "launch-fitted-strike",
                SmokeStepRunner.scenePoint(35, 175),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        findFleet(active(a), "1").status() == FleetStatus.ORBITING,
                        "Expected orbiting after Launch click"));
        runner.addWaitUntil(
                "wait-launch-dock-anim", 130, a -> !a.uiState().fleet().isLaunchDockAnimating(), null);
        addCachedClick(
                runner,
                "open-destination-picker",
                SmokeStepRunner.scenePoint(160, 168),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.DESTINATION_PICKER,
                        "Expected DESTINATION_PICKER after Move click"));
        addCachedClick(
                runner,
                "picker-zoom-out-if-needed",
                locatePickerZoomOutOrPark(),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().survey().starMapZoomedBodyId().isEmpty(),
                        "Expected unzoomed system view in DESTINATION_PICKER"));
        addCachedClick(
                runner,
                "picker-mirach-tab",
                locateScreenHotspotCaption(NavigationScreen.DESTINATION_PICKER, "MIRACH"),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "mirach".equals(a.uiState().survey().starMapSystemId()),
                        "Expected mirach system in DESTINATION_PICKER"));
        addCachedClick(
                runner,
                "picker-mirach3-body",
                locateScreenHotspotCaption(NavigationScreen.DESTINATION_PICKER, "Mirach 3"),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            MIRACH_3.equals(a.uiState().survey().starMapZoomedBodyId()),
                            "Expected zoomed mirach.p3 in DESTINATION_PICKER");
                    a.audioController().clearSfxHistoryForTesting();
                });
        addCachedClick(
                runner,
                "picker-confirm-mirach3",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("moveship"),
                            "Expected moveship SFX on Destination Picker confirm");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                            "Expected FLEET_CONTROL after Destination Picker confirm");
                });
        runner.addPreAndRender(
                "arrive-mirach3-retry-and-open-star-map",
                (a, _, _) -> {
                    advanceHoursUntil(
                            a.session(),
                            120,
                            () -> findFleet(active(a.session()), "1").status() == FleetStatus.ORBITING
                                    && MIRACH_3.equals(
                                            findFleet(active(a.session()), "1").targetBodyId()));
                    assertApplied(a.session(), new GameCommand.OpenStarMap());
                },
                null);
        addCachedClick(
                runner,
                "retry-mirach-tab",
                locateScreenHotspotCaption(NavigationScreen.STAR_MAP, "MIRACH"),
                Input.Buttons.LEFT,
                null);
        addCachedClick(
                runner,
                "retry-zoom-mirach3",
                locateScreenHotspotCaption(NavigationScreen.STAR_MAP, "Mirach 3"),
                Input.Buttons.LEFT,
                null);
        addCachedClick(
                runner,
                "retry-select-strike",
                locateScreenHotspotCaption(NavigationScreen.STAR_MAP, "Strike"),
                Input.Buttons.LEFT,
                null);
        addCachedClick(
                runner,
                "launch-offensive-space-battle2",
                locateToolbarCommand(ToolbarCommand.GROUND_WAR),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT,
                        "Expected retry SPACE_COMBAT"));
        runner.addWaitUntil(
                "wait-space-battle2-cinema",
                120,
                a -> a.session().projection().activeScreen() != NavigationScreen.SPACE_COMBAT
                        || a.uiState().spaceCombatCinema().hasNonCurtainPixels(),
                (a, _, _, _, _) -> {
                    if (a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT) {
                        SmokeStepRunner.require(
                                a.uiState().spaceCombatCinema().hasNonCurtainPixels(),
                                "Expected right-pane SA cinema pixels drawn on Battle 2");
                    }
                });
        runner.addWaitForSpaceCombatResult("wait-space-battle2-win", 2_500, (a, _, _, fbw, fbh) -> {
            SpaceCombatResultView win = active(a).economy().spaceCombat().result();
            SmokeStepRunner.require(
                    win.active() && win.playerWon() && win.groundHandoff(),
                    "Expected victorious groundHandoff SPACE_COMBAT_RESULT");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "06-space-victory-spvict");
        });
        addCachedClick(
                runner,
                "end-space-win-handoff",
                locateToolbarCommand(ToolbarCommand.END_BATTLE),
                Input.Buttons.LEFT,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.GROUND_ASSIGNMENT,
                            "Expected GROUND_ASSIGNMENT after retry space victory END BATTLE [65]");
                    PendingGroundAssignmentView assign =
                            active(a).economy().groundCombat().pendingAssignment();
                    SmokeStepRunner.require(
                            assign.active() && assign.playerAttack() && MIRACH_3.equals(assign.battleBodyId()),
                            "Expected offensive Mirach 3 pendingGroundAssignment");
                    ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                            a.session().catalogue(), a.session().gateway().readProjection(), a.uiState());
                    SmokeStepRunner.require(
                            tb.contains(ToolbarCommand.CANCEL_ATTACK),
                            "Expected CANCEL ATTACK on offensive GROUND_ASSIGNMENT");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "07-ground-assignment-handoff");
                });

        // Wait for any arrival alert pulse to finish so static GROUND_ASSIGNMENT GL cache reuse is deterministic
        // even when Battle 2 finishes in fewer than 244 presentation ticks.
        runner.addPreAndRender("assign-finish-alert-flash", (a, _, _) -> SmokeStepRunner.finishAlertFlash(a), null);

        // Verify live GL idle frame reuse on static GROUND_ASSIGNMENT screen before exit.
        long[] assignUploads = {0L};
        long[] assignCached = {0L};
        runner.addMove("assign-park-cursor", SmokeStepRunner.scenePoint(0, 199), (a, _, _, _, _) -> {
            assignUploads[0] = a.presenter().uploads();
            assignCached[0] = a.presenter().cachedPresents();
        });
        runner.addIdleFrame(
                "assign-idle-1",
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.presenter().uploads() == assignUploads[0]
                                && a.presenter().cachedPresents() == assignCached[0] + 1L,
                        "Expected cached present without GPU upload on GROUND_ASSIGNMENT"));

        runner.addPreAndRender(
                "request-clean-exit",
                (a, _, _) -> {
                    var out = a.session()
                            .gateway()
                            .submit(CommandEnvelope.of(
                                    a.session().sessionId(), CommandSource.HEADLESS, new GameCommand.RequestExit()));
                    SmokeStepRunner.require(
                            out.status() == CommandStatus.TERMINAL,
                            "Expected TERMINAL on RequestExit, got " + out.status() + ": " + out.detail());
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED after clean shutdown request"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "OffensiveSpaceRetry");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "OffensiveSpaceRetryDesktopSmokeTest expected EXITED");
        System.out.println("OFFENSIVE_SPACE_RETRY_DESKTOP_FRAMES " + runner.summarySuffix());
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

    private static SmokeStepRunner.CursorLocator locateScreenHotspotCaption(
            NavigationScreen expectedScreen, String caption) {
        return (app, lw, lh) -> {
            List<ScreenHotspot> hotspots = expectedScreen == NavigationScreen.STAR_MAP
                    ? SurveyDesktopInput.resolveScreenHotspots(
                            app.session().catalogue(), active(app), expectedScreen, app.uiState())
                    : FleetDesktopInput.resolveScreenHotspots(
                            app.session().catalogue(), active(app), expectedScreen, app.uiState());
            for (ScreenHotspot hs : hotspots) {
                if (caption.equals(hs.caption())) {
                    double sx = hs.bounds().x() + (hs.bounds().width() * 0.5);
                    double sy = hs.bounds().y() + (hs.bounds().height() * 0.5);
                    var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx, sy);
                    return new double[] {vp.x(), vp.y()};
                }
            }
            throw new IllegalStateException("Missing hotspot caption '" + caption + "' on " + expectedScreen);
        };
    }

    private static SmokeStepRunner.CursorLocator locateHotspotById(NavigationScreen expectedScreen, int logicalId) {
        return (app, lw, lh) -> {
            List<ScreenHotspot> hotspots = expectedScreen == NavigationScreen.STAR_MAP
                    ? SurveyDesktopInput.resolveScreenHotspots(
                            app.session().catalogue(), active(app), expectedScreen, app.uiState())
                    : FleetDesktopInput.resolveScreenHotspots(
                            app.session().catalogue(), active(app), expectedScreen, app.uiState());
            for (ScreenHotspot hs : hotspots) {
                if (hs.logicalId() == logicalId) {
                    double sx = hs.bounds().x() + (hs.bounds().width() * 0.5);
                    double sy = hs.bounds().y() + (hs.bounds().height() * 0.5);
                    var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx, sy);
                    return new double[] {vp.x(), vp.y()};
                }
            }
            throw new IllegalStateException("Missing hotspot id " + logicalId + " on " + expectedScreen);
        };
    }

    private static SmokeStepRunner.CursorLocator locateProjectDownUntilRecipe(String recipeId) {
        return (app, lw, lh) -> {
            var unlocked = SurveyUiState.unlockedEntries(active(app).economy());
            int idx = app.uiState().survey().infoBuySelectedIndex();
            if (idx >= 0
                    && idx < unlocked.size()
                    && recipeId.equals(unlocked.get(idx).recipeId())) {
                var park = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(0.5, 199.5);
                return new double[] {park.x(), park.y()};
            }
            return locateToolbarCommand(ToolbarCommand.PROJECT_DOWN).locate(app, lw, lh);
        };
    }

    private static SmokeStepRunner.CursorLocator locatePickerZoomOutOrPark() {
        return (app, lw, lh) -> {
            if (!app.uiState().survey().starMapZoomedBodyId().isEmpty()) {
                return locateToolbarCommand(ToolbarCommand.ZOOM_OUT).locate(app, lw, lh);
            }
            var park = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(0.5, 199.5);
            return new double[] {park.x(), park.y()};
        };
    }

    private static void armMirachProbeSave(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "smoke-mirach-probe", fx -> {
            fx.credits(400_000L);
            patchMirachBase(fx, true);
            patchMirachGarrisons(fx, 10, 10, 3, 61, 40, 10, 8, 0, 20, 5);
            fx.clearPlayerFleets();
            putMilitaryFleet(fx, "1", "Strike", FleetStatus.ORBITING, MIRACH_3, 6, 8, 1, 20, 12);
            fx.unlockAllFleetAccess(1L, "1");
        });
    }

    private static void armPostLossRefitSave(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "smoke-mirach-retry", fx -> {
            fx.credits(900_000L);
            patchMirachBase(fx, false);
            fx.setManufacturingRate(100)
                    .markInventionsDone(List.of(
                            "space-station",
                            "destroyer",
                            "starfighter",
                            "hunter",
                            "trooper",
                            "battle-tank",
                            "laser-cannon",
                            "twin-laser-gun",
                            "missile",
                            "plasma-gun",
                            "hyperspace-drive"))
                    .stockHomeItems(Map.of(
                            "space-station", 1,
                            "twin-laser-gun", 40,
                            "missile", 60,
                            "plasma-gun", 15))
                    .homeOresUniform(150_000);
            patchMirachGarrisons(fx, 3, 2, 1, 61, 40, 3, 2, 0, 20, 5);
            fx.upsertForeignForce(
                            "1",
                            "morgrul",
                            MIRACH_3_M1,
                            ForeignForceMission.ASSAULT,
                            ForeignForceActivity.STATIONED,
                            Map.of(
                                    UnitClass.HUNTER, 2,
                                    UnitClass.STARFIGHTER, 2,
                                    UnitClass.TROOPER, 10,
                                    UnitClass.BATTLE_TANK, 2))
                    .clearPlayerFleets();
            putMilitaryFleet(fx, "1", "Strike", FleetStatus.DOCKED, HOME, 12, 16, 5, 20, 12);
            fx.unlockAllFleetAccess(1L, "1");
        });
    }

    private static void patchMirachBase(CampaignSnapshotFixture fx, boolean kallAtMirach3) {
        fx.markInventionsDone(List.of("hyperspace-drive"))
                .storyGrade(4)
                .editStoryClocks(sc -> sc.toBuilder()
                        .jaanosianSosDone(true)
                        .jaanosianFallDone(true)
                        .morgrulAttack3Won(true)
                        .firstJumpSeen(true)
                        .build())
                .setSystemKnowledge("amnesty", SystemKnowledge.EXPLORED)
                .setSystemKnowledge("phoenix", SystemKnowledge.EXPLORED)
                .setSystemKnowledge("mirach", SystemKnowledge.EXPLORED)
                .setPlanetKnowledge(MIRACH_3, PlanetKnowledge.EXPLORED)
                .setPlanetKnowledge(PHOENIX_3, PlanetKnowledge.EXPLORED)
                .setBodyKnowledge(MIRACH_3, true, 45, false)
                .setBodyKnowledge(MIRACH_3_M1, true, 45, false)
                .setBodyKnowledge(MIRACH_3_M2, true, 45, false)
                .setBodyKnowledge(PHOENIX_3, true, 45, false)
                .setFactionRelation("morgrul", MIRACH_3_M1, true, FactionRelation.HOSTILE)
                .setFactionRelation("kall", PHOENIX_3, true, FactionRelation.ALLIED)
                .upsertForeignForce(
                        "1",
                        "morgrul",
                        MIRACH_3_M1,
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        Map.of(
                                UnitClass.HUNTER, 14,
                                UnitClass.STARFIGHTER, 5,
                                UnitClass.DESTROYER, 2,
                                UnitClass.TROOPER, 10,
                                UnitClass.BATTLE_TANK, 2))
                .upsertForeignForce(
                        "2",
                        "kall",
                        kallAtMirach3 ? MIRACH_3 : PHOENIX_3,
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        Map.of(
                                UnitClass.HUNTER, 15,
                                UnitClass.STARFIGHTER, 10,
                                UnitClass.TROOPER, 10,
                                UnitClass.BATTLE_TANK, 35))
                .appointRole(StaffRole.FIGHTER, "kyle-douglas", 25)
                .appointRole(StaffRole.PILOT, "julie-anne-roxford", 25)
                .appointRole(StaffRole.BUILDER, "elanor-brady", 20);
    }

    private static void patchMirachGarrisons(
            CampaignSnapshotFixture fx,
            int p3H,
            int p3Sf,
            int p3D,
            int p3Tr,
            int p3Tk,
            int m1H,
            int m1Sf,
            int m1D,
            int m1Tr,
            int m1Tk) {
        fx.upsertGarrison(
                        MIRACH_3,
                        Map.of(
                                UnitClass.HUNTER, p3H,
                                UnitClass.STARFIGHTER, p3Sf,
                                UnitClass.DESTROYER, p3D,
                                UnitClass.TROOPER, p3Tr,
                                UnitClass.BATTLE_TANK, p3Tk))
                .upsertGarrison(
                        MIRACH_3_M1,
                        Map.of(
                                UnitClass.HUNTER, m1H,
                                UnitClass.STARFIGHTER, m1Sf,
                                UnitClass.DESTROYER, m1D,
                                UnitClass.TROOPER, m1Tr,
                                UnitClass.BATTLE_TANK, m1Tk));
    }

    private static void putMilitaryFleet(
            CampaignSnapshotFixture fx,
            String id,
            String name,
            FleetStatus status,
            String bodyId,
            int h,
            int sf,
            int d,
            int tr,
            int tk) {
        fx.upsertFleet(
                        id,
                        name,
                        FleetKind.ARMY,
                        status,
                        bodyId,
                        0,
                        0,
                        0,
                        Map.of(
                                UnitClass.HUNTER, h,
                                UnitClass.STARFIGHTER, sf,
                                UnitClass.DESTROYER, d,
                                UnitClass.TROOPER, tr,
                                UnitClass.BATTLE_TANK, tk))
                .upsertFleetSlotAttachments(id, UnitClass.HUNTER, h * 2, h, 0, 0)
                .upsertFleetSlotAttachments(id, UnitClass.STARFIGHTER, 0, sf * 2, sf, 0)
                .upsertFleetSlotAttachments(id, UnitClass.DESTROYER, 0, d * 2, d * 4, d)
                .upsertFleetSlotAttachments(id, UnitClass.TROOPER, tr, 0, 0, 0)
                .upsertFleetSlotAttachments(id, UnitClass.BATTLE_TANK, tk * 3, 0, 0, 0);
    }

    private static void advanceHoursUntil(PlaySession session, int maxHours, BooleanSupplier condition) {
        for (int h = 0; h < maxHours; h++) {
            if (condition.getAsBoolean()) {
                return;
            }
            assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int tick = 0; tick < 80; tick++) {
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

    private static PlayerFleetView findFleet(CampaignView.Active active, String id) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> f.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static FleetSlotRowView findSlot(PlayerFleetView fleet, int row, int slotIndex) {
        return fleet.slots().stream()
                .filter(s -> s.row() == row && s.slotIndex() == slotIndex)
                .findFirst()
                .orElseThrow();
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
            case PendingNoticeView.None() -> "";
        };
    }
}
