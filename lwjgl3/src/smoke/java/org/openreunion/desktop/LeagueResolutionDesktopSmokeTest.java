package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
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
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.ResearchKnowledge;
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
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;

/**
 * End-to-end Wayland desktop smoke verifying League Resolution under the loaded {@code playable-complete} media
 * manifest: final League conquest ({@code lyrae.p7}), static {@code GRVICT.PIC} GL cached-frame reuse,
 * {@code FACTION_ELIMINATED -> StoryMessageLine(32) -> Scene 5} ({@code PICS/PIC5.PIC}, {@code ANIM/ATV4.SPD}, idle GL
 * cached-frame reuse), deferred manual save slot {@code 2} flush on Scene {@code 5} dismissal into Stage {@code 6},
 * Rigel Star Map reveal ({@code PLANETS/NAPR7.PIC} with 0 planets), Cruiser Research ({@code DONE}) and Info-Buy
 * ({@code VECTORS/V33.VEC}), living Undorling ally preservation, and real {@code CAMPAIGN_DISK} Row {@code 2} reload
 * across GL frames.
 */
class LeagueResolutionDesktopSmokeTest {
    private static final String ORIONIS_3 = "orionis.p3";
    private static final String LYRAE_3 = "lyrae.p3";
    private static final String LYRAE_5 = "lyrae.p5";
    private static final String LYRAE_7 = "lyrae.p7";
    private static final String RIGEL_2 = "rigel.p2";

    private static final int TOOLBAR_Y = 16;
    private static final int TOOLBAR_PAGE_TOGGLE_X = 304;
    private static final int TAB_SYSTEM_X = 288;
    private static final int TAB_LYRAE_Y = 153;
    private static final int TAB_RIGEL_Y = 172;
    private static final int ZOOMED_FLEET_TAB1_X = 273;
    private static final int ZOOMED_FLEET_TAB1_Y = 58;
    private static final int DISK_ROW_X = 60;
    private static final int DISK_ROW_2_Y = 71;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("League resolution diplomacy, ATV4 music cue, and campaign state transitions pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "LeagueResolution");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("league-resolution");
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

        // 2. Pace-jump to pre-assault Stage 5 (Druedians & Hirachi defeated, Undorlings allied at lyrae.p3,
        // Lisonians holding lyrae.p7) and drive F3 Star Map -> Lyrae 7 -> [71] -> SPVICT -> GROUND_ASSIGNMENT ->
        // deferred Slot 2 save -> [11] -> GROUND_COMBAT -> static GRVICT (10-tick GL cache reuse).
        runner.addPreAndRender(
                "pace-jump-league-pre-assault",
                (a, _, _) -> armLeagueResolutionSave(a.session(), storage, catalogue),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                && active(a).storyGrade() == 5,
                        "Expected Stage 5 COMMAND_ROOM after pace-jump load"));
        runner.addKeyJustPressed(
                "open-starmap",
                Input.Keys.F3,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                        "Expected STAR_MAP via F3"));
        runner.addClick(
                "select-lyrae-tab",
                SmokeStepRunner.scenePoint(TAB_SYSTEM_X, TAB_LYRAE_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "lyrae".equals(a.uiState().survey().starMapSystemId()), "Expected Star Map viewing Lyrae"));
        addCachedClick(runner, "zoom-lyrae7", locateOrbitingBody(LYRAE_7), Input.Buttons.LEFT, null);
        runner.addClick(
                "select-strike-fleet",
                SmokeStepRunner.scenePoint(ZOOMED_FLEET_TAB1_X, ZOOMED_FLEET_TAB1_Y),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "launch-ground-war-lyrae7",
                SmokeStepRunner.scenePoint(toolbarSlotX(4), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT
                                || a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT,
                        "Expected SPACE_COMBAT or SPACE_COMBAT_RESULT on [71]"));
        runner.addWaitUntil(
                "wait-lyrae7-space-cinema",
                120,
                a -> a.session().projection().activeScreen() != NavigationScreen.SPACE_COMBAT
                        || a.uiState().spaceCombatCinema().hasNonCurtainPixels(),
                (a, _, _, _, _) -> {
                    if (a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT) {
                        SmokeStepRunner.require(
                                a.uiState().spaceCombatCinema().hasNonCurtainPixels(),
                                "Expected right-pane SA cinema pixels drawn on Lyrae 7 space battle");
                    }
                });
        runner.addWaitForSpaceCombatResult("wait-lyrae7-space-victory", 2_500, (a, _, _, fbw, fbh) -> {
            SpaceCombatResultView sp = active(a).economy().spaceCombat().result();
            SmokeStepRunner.require(
                    sp.playerWon() && sp.groundHandoff(), "Expected victorious SPVICT handing off to ground");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-spvict-lyrae7");
        });
        runner.addClick(
                "enter-lyrae7-ground-assignment",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.GROUND_ASSIGNMENT,
                        "Expected GROUND_ASSIGNMENT"));
        runner.addPreAndRender(
                "queue-deferred-stage6-save",
                (a, _, _) -> {
                    var out = a.session()
                            .gateway()
                            .submit(CommandEnvelope.of(
                                    a.session().sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.RequestSave(2, "smoke-stage6-deferred")));
                    SmokeStepRunner.require(
                            out.status() == CommandStatus.APPLIED
                                    && out.projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred,
                            "Expected Deferred manual save on GROUND_ASSIGNMENT");
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred,
                        "Expected Deferred manual save retained"));
        int[] lyrae7PortraitFrame = {-1};
        runner.addClick(
                "start-lyrae7-ground-attack",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.GROUND_COMBAT
                                    || a.session().projection().activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT,
                            "Expected GROUND_COMBAT on [11]");
                    lyrae7PortraitFrame[0] = a.uiState().groundCombatPortrait().currentFrameIndex();
                });
        runner.addWaitUntil(
                "wait-lyrae7-portrait-advance",
                60,
                a -> a.session().projection().activeScreen() != NavigationScreen.GROUND_COMBAT
                        || a.uiState().groundCombatPortrait().currentFrameIndex() != lyrae7PortraitFrame[0],
                null);
        runner.addWaitForGroundCombatResult("wait-lyrae7-ground-victory", 2_500, (a, _, _, fbw, fbh) -> {
            GroundCombatResultView win = active(a).economy().groundCombat().result();
            SmokeStepRunner.require(win.active() && win.playerWon(), "Expected victorious GRVICT");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-grvict-lyrae7");
        });

        long[] grvictFull = {0L};
        long[] grvictUploads = {0L};
        long[] grvictCached = {0L};
        runner.addMove("grvict-park-cursor", SmokeStepRunner.scenePoint(0, 199), (a, _, _, _, _) -> {
            grvictFull[0] = a.presenter().fullPresents();
            grvictUploads[0] = a.presenter().uploads();
            grvictCached[0] = a.presenter().cachedPresents();
        });
        for (int t = 1; t <= 10; t++) {
            final int tick = t;
            runner.addIdleFrame(
                    "grvict-idle-" + tick,
                    (a, _, _, _, _) -> SmokeStepRunner.require(
                            a.presenter().fullPresents() == grvictFull[0]
                                    && a.presenter().uploads() == grvictUploads[0]
                                    && a.presenter().cachedPresents() == grvictCached[0] + tick,
                            "Expected static GRVICT cached present on tick " + tick));
        }

        // 3. [65] END BATTLE -> FACTION_ELIMINATED -> StoryMessageLine(32) -> Scene 5 (PIC5.PIC + ATV4.SPD +
        // idle GL cached reuse) -> pointer dismiss settles Stage 6 COMMAND_ROOM and flushes deferred Slot 2 save.
        runner.addClick(
                "end-lyrae7-victory",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                                    && "FACTION_ELIMINATED".equals(alert.kind()),
                            "Expected FACTION_ELIMINATED notice after [65]");
                    SmokeStepRunner.require(
                            active(a).storyGrade() == 5
                                    && a.session().projection().saveRequestStatus()
                                            instanceof SaveRequestStatus.Deferred,
                            "Expected Stage 5 and deferred save before line 32 ACK");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-faction-eliminated-modal");
                });
        runner.addClick(
                "ack-faction-eliminated-to-line32",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                    && sm.lineNumber() == 32,
                            "Expected StoryMessageLine 32 after FACTION_ELIMINATED ACK");
                    SmokeStepRunner.require(
                            active(a).storyGrade() == 5
                                    && a.session().projection().saveRequestStatus()
                                            instanceof SaveRequestStatus.Deferred,
                            "Expected Stage 5 and deferred save held while line 32 open");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-line32-modal");
                });
        runner.addClick(
                "ack-line32-enter-scene5",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_SCENE
                                    && active(a).economy().diplomacy().activeAlienScene() == 5,
                            "Expected ALIEN_SCENE 5 after line 32 ACK");
                    SmokeStepRunner.require(
                            active(a).storyGrade() == 6
                                    && SystemKnowledge.DISCOVERED.equals(active(a)
                                            .economy()
                                            .starMap()
                                            .systemKnowledge()
                                            .get("rigel"))
                                    && findProject(active(a), "cruiser").knowledge() == ResearchKnowledge.DONE
                                    && a.session().projection().saveRequestStatus()
                                            instanceof SaveRequestStatus.Deferred,
                            "Expected Stage 6 atomic settlement while deferred save still held in Scene 5");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/ATV4.SPD")
                                    && a.audioController().diskSyncTrackState() == 3,
                            "Expected ANIM/ATV4.SPD and diskSyncTrackState 3 on Scene 5");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "05-scene5-pic5");
                });

        long[] scene5Full = {0L};
        long[] scene5Uploads = {0L};
        long[] scene5Cached = {0L};
        runner.addMove("scene5-park-cursor", SmokeStepRunner.scenePoint(0, 199), (a, _, _, _, _) -> {
            scene5Full[0] = a.presenter().fullPresents();
            scene5Uploads[0] = a.presenter().uploads();
            scene5Cached[0] = a.presenter().cachedPresents();
        });
        for (int t = 1; t <= 4; t++) {
            final int tick = t;
            runner.addIdleFrame(
                    "scene5-idle-" + tick,
                    (a, _, _, _, _) -> SmokeStepRunner.require(
                            a.presenter().fullPresents() == scene5Full[0]
                                    && a.presenter().uploads() == scene5Uploads[0]
                                    && a.presenter().cachedPresents() == scene5Cached[0] + tick,
                            "Expected static Scene 5 cached present without upload on tick " + tick));
        }

        runner.addClick(
                "dismiss-scene5-to-stage6",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM after Scene 5 click dismiss");
                    SmokeStepRunner.require(
                            a.session().projection().saveRequestStatus() instanceof SaveRequestStatus.Written,
                            "Expected deferred manual save Slot 2 flushed on Scene 5 dismissal");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "06-stage6-command-room");
                });

        // 4. Verify Stage 6 Rigel Star Map reveal (NAPR7, 0 planets), Cruiser DONE in Research & Info-Buy V33, and real
        // Disk Row 2 reload preserving Stage 6, Rigel 0, Cruiser DONE, and living Undorling ally.
        runner.addKeyJustPressed(
                "open-starmap-stage6",
                Input.Keys.F3,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                        "Expected STAR_MAP via F3"));
        runner.addClick(
                "select-rigel-tab7",
                SmokeStepRunner.scenePoint(TAB_SYSTEM_X, TAB_RIGEL_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            "rigel".equals(a.uiState().survey().starMapSystemId())
                                    && StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                                                    catalogue,
                                                    active(a),
                                                    a.uiState().survey())
                                            .isEmpty(),
                            "Expected revealed Rigel Star Map with 0 planets");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "07-rigel-starmap-napr7");
                });
        runner.addKeyJustPressed(
                "exit-rigel-starmap",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM from Star Map Escape"));
        runner.addPreAndRender(
                "open-research-select-cruiser",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.OpenResearch());
                    int cruiserSlot =
                            findProjectIndex(active(a).economy().research().projects(), "cruiser") + 1;
                    a.uiState().survey().setResearchSelectedSlot(cruiserSlot);
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.RESEARCH, "Expected RESEARCH");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "08-research-cruiser-done");
                });
        runner.addPreAndRender(
                "open-infobuy-select-cruiser",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.OpenInfoBuy());
                    var unlocked =
                            a.uiState().survey().availableProducts(active(a).economy());
                    int idx = -1;
                    for (int i = 0; i < unlocked.size(); i++) {
                        if ("cruiser".equals(unlocked.get(i).recipeId())) {
                            idx = i;
                            break;
                        }
                    }
                    SmokeStepRunner.require(idx >= 0, "Expected Cruiser unlocked in Info-Buy");
                    a.uiState().survey().setInfoBuySelectedIndex(idx, unlocked.size());
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.INFO_BUY,
                            "Expected INFO_BUY displaying Cruiser V33.VEC");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "09-infobuy-cruiser-v33");
                });
        runner.addClick(
                "infobuy-cruiser-blocked-without-station",
                SmokeStepRunner.scenePoint(toolbarSlotX(3), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.None
                                && a.uiState().localModal() != null,
                        "Expected Cruiser buy blocked with local Space Station warning modal"));
        runner.addClick(
                "dismiss-cruiser-station-modal",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().localModal() == null, "Expected Space Station warning modal dismissed"));
        runner.addKeyJustPressed(
                "exit-infobuy-to-command-room",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM on Escape from Info-Buy"));
        runner.addClick(
                "toggle-toolbar-page2",
                SmokeStepRunner.scenePoint(TOOLBAR_PAGE_TOGGLE_X, TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "open-disk-slot2-reload",
                SmokeStepRunner.scenePoint(toolbarSlotX(4), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Expected CAMPAIGN_DISK for Slot 2 reload"));
        runner.addClick(
                "select-stage6-slot2",
                SmokeStepRunner.scenePoint(DISK_ROW_X, DISK_ROW_2_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) ->
                        SmokeStepRunner.require(a.uiState().diskSelectedSlot() == 2, "Expected Slot 2 selected"));
        runner.addClick(
                "load-stage6-slot2",
                SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM restored from Slot 2");
                    CampaignView.Active reloaded = active(a);
                    SmokeStepRunner.require(
                            reloaded.storyGrade() == 6
                                    && SystemKnowledge.DISCOVERED.equals(reloaded.economy()
                                            .starMap()
                                            .systemKnowledge()
                                            .get("rigel"))
                                    && findProject(reloaded, "cruiser").knowledge() == ResearchKnowledge.DONE
                                    && reloaded.economy().diplomacy().contactedFactions().stream()
                                            .anyMatch(f -> "undorling".equals(f.factionId())
                                                    && f.relation() == FactionRelation.ALLIED)
                                    && reloaded.economy().diplomacy().contactedFactions().stream()
                                            .noneMatch(f -> "lisonian".equals(f.factionId())
                                                    || "druedian".equals(f.factionId())
                                                    || "hirachi".equals(f.factionId())),
                            "Expected settled Stage 6 invariants after real Slot 2 Disk reload");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "10-stage6-slot2-reloaded");
                });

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
        SmokeTestHarness.verifyPresenterClosed(app, "LeagueResolution");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "LeagueResolutionDesktopSmokeTest expected EXITED");
        System.out.println("LEAGUE_RESOLUTION_DESKTOP_FRAMES " + runner.summarySuffix());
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

    private static int toolbarSlotX(int slot1To6) {
        return ((slot1To6 - 1) * 48) + 20;
    }

    private static int findProjectIndex(List<ResearchProjectView> projects, String targetId) {
        for (int i = 0; i < projects.size(); i++) {
            if (targetId.equals(projects.get(i).inventionId())) {
                return i;
            }
        }
        throw new IllegalStateException("Missing research project: " + targetId);
    }

    private static ResearchProjectView findProject(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static SmokeStepRunner.CursorLocator locateOrbitingBody(String bodyId) {
        return (app, lw, lh) -> {
            for (var placement : StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                    app.session().catalogue(), active(app), app.uiState().survey())) {
                if (bodyId.equals(placement.bodyId())) {
                    double sx = placement.x() + (placement.size() * 0.5);
                    double sy = placement.y() + (placement.size() * 0.5);
                    var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx, sy);
                    return new double[] {vp.x(), vp.y()};
                }
            }
            throw new IllegalStateException("Missing orbiting body placement: " + bodyId);
        };
    }

    private static void armLeagueResolutionSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "smoke-league-resolve", fx -> {
            fx.credits(900_000L)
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
                            .antaresDestroyed(true)
                            .leagueFirstAttackDone(true)
                            .build())
                    .markInventionsDone(List.of(
                            "hyperspace-drive",
                            "hunter",
                            "starfighter",
                            "destroyer",
                            "trooper",
                            "battle-tank",
                            "aircraft",
                            "laser-cannon",
                            "twin-laser-gun",
                            "missile",
                            "plasma-gun",
                            "spy-satellite"))
                    .setSystemKnowledge("amnesty", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("phoenix", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("mirach", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("antares", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("orionis", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("lyrae", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("rigel", SystemKnowledge.HIDDEN)
                    .markBodyKnown(ORIONIS_3, 60)
                    .markBodyKnown(LYRAE_3, 60)
                    .markBodyKnown(LYRAE_5, 60)
                    .markBodyKnown(LYRAE_7, 60)
                    .removeHoldingsInSystem("antares");
            for (String body : List.of(
                    ORIONIS_3, LYRAE_5, "orionis.p1.m2", "orionis.p2", "orionis.p2.m1", "lyrae.p3.m1", "lyrae.p5.m3")) {
                fx.setPlayerHolding(body, false);
            }
            fx.setForeignHolding(LYRAE_3, "undorling", true)
                    .setForeignHolding("lyrae.p4", "undorling", false)
                    .setForeignHolding(LYRAE_7, "lisonian", true)
                    .setForeignHolding(RIGEL_2, "syonian", true)
                    .clearColoniesInSystem("antares")
                    .removeDeploymentsInSystem("antares")
                    .setFactionRelation("eran", "", true, FactionRelation.ALLIED)
                    .setFactionRelation("undorling", LYRAE_3, true, FactionRelation.ALLIED)
                    .setFactionRelation("lisonian", LYRAE_7, true, FactionRelation.HOSTILE)
                    .setFactionRelation("hirachi", "", false, FactionRelation.ELIMINATED)
                    .setFactionRelation("druedian", "", false, FactionRelation.ELIMINATED)
                    .retainGarrisonsOnlyForForeignHoldings()
                    .upsertGarrison(
                            LYRAE_7, Map.of(UnitClass.STARFIGHTER, 1, UnitClass.TROOPER, 3, UnitClass.BATTLE_TANK, 1))
                    .removeForeignForcesInSystem("antares")
                    .removeForeignForcesForFaction("hirachi")
                    .removeForeignForcesForFaction("druedian")
                    .removeForeignForcesForFactionExceptAt("lisonian", LYRAE_7)
                    .removeForeignForcesForFactionExceptAt("undorling", LYRAE_3)
                    .upsertForeignForce(
                            "1",
                            "lisonian",
                            LYRAE_7,
                            ForeignForceMission.ASSAULT,
                            ForeignForceActivity.STATIONED,
                            Map.of(UnitClass.TROOPER, 2))
                    .setForeignForcesActivityAt(LYRAE_3, ForeignForceActivity.STATIONED)
                    .clearPlayerFleets();
            int sf = 55;
            int d = 4;
            int tk = 40;
            int ac = 20;
            fx.upsertFleet(
                            "1",
                            "Strike",
                            FleetKind.ARMY,
                            FleetStatus.ORBITING,
                            LYRAE_7,
                            0,
                            0,
                            0,
                            Map.of(
                                    UnitClass.STARFIGHTER, sf,
                                    UnitClass.DESTROYER, d,
                                    UnitClass.BATTLE_TANK, tk,
                                    UnitClass.AIRCRAFT, ac))
                    .upsertFleetSlotAttachments("1", UnitClass.STARFIGHTER, 0, sf * 4, sf, 0)
                    .upsertFleetSlotAttachments("1", UnitClass.DESTROYER, 0, d * 2, d * 4, d)
                    .upsertFleetSlotAttachments("1", UnitClass.BATTLE_TANK, tk * 3, tk, 0, 0)
                    .upsertFleetSlotAttachments("1", UnitClass.AIRCRAFT, 0, ac * 4, ac, 0)
                    .unlockAllFleetAccess(1L, "1")
                    .appointRole(StaffRole.FIGHTER, "kyle-douglas", 25)
                    .appointRole(StaffRole.PILOT, "julie-anne-roxford", 25)
                    .appointRole(StaffRole.BUILDER, "elanor-brady", 20);
        });
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return (CampaignView.Active) app.session().projection().campaign();
    }

    private static void assertApplied(PlaySession session, GameCommand command) {
        var out = session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        SmokeStepRunner.require(
                out.status() == CommandStatus.APPLIED, "Expected APPLIED for " + command + ", got " + out.detail());
    }
}
