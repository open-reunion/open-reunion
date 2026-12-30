package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lwjgl.glfw.GLFW;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.CampaignLandmark;
import org.openreunion.headless.CampaignPlaythroughPolicy;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.PicMask;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionId;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * End-to-end Wayland desktop smoke verifying the Jade first-contact encounter from zero-preload New Game through
 * MoonExploration, FirstContact, StoryMessageLine(5), Jaanosian NAGY5 cockpit landing, zoomed Star Map foreign fleet
 * tabs, Colony Info SHIPS navigation, and Messages Log formatting across admitted editions.
 */
class JadeContactDesktopSmokeTest {
    private static final int COCKPIT_VIEWPORT_TOP_Y = 49;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Jade first-contact encounter, Jaanosian cockpit landing, and foreign fleet tabs pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "JadeContact");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("jade-contact");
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
                808L,
                storage);
        var app = DesktopApplication.forTesting(session, prefs, prefStore);

        // 1. Entry Menu -> Setup -> Hero 1 -> Command Room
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

        var policy = new CampaignPlaythroughPolicy();
        runner.addPreAndRender(
                "prepare-jade-discovery",
                (a, _, _) -> {
                    var result = policy.advanceTo(a.session(), CampaignLandmark.JADE_DISCOVERED, 30_000);
                    SmokeStepRunner.require(result.stopped(), result.detail());
                },
                (a, _, _, _, _) -> {
                    var jade = active(a).knownBodies().stream()
                            .filter(body -> "amnesty.p7".equals(body.bodyId()))
                            .findFirst()
                            .orElseThrow();
                    SmokeStepRunner.require(jade.surveyed() && !jade.visited(), "Expected unvisited discovered Jade");
                    SmokeStepRunner.require(
                            active(a).economy().fleets().playerFleets().isEmpty(),
                            "The Slot 1 checkpoint must precede Trade fleet setup");
                });
        addDismissPendingHologramIfActive(runner, "dismiss-jade-discovery-hologram");
        runner.addClick(
                "open-pre-travel-star-map",
                SmokeStepRunner.scenePoint(40, 60),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP, "Expected STAR_MAP"));
        runner.addClick(
                "zoom-into-unvisited-jade",
                locateStarMapBody("amnesty.p7"),
                Input.Buttons.LEFT,
                false,
                (a, lw, lh, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            "amnesty.p7".equals(a.uiState().survey().starMapZoomedBodyId()),
                            "Expected Star Map zoomed into unvisited Jade");
                    String waylandDisplay = System.getenv("WAYLAND_DISPLAY");
                    if (waylandDisplay != null && !waylandDisplay.isBlank()) {
                        SmokeStepRunner.require(
                                GLFW.glfwGetPlatform() == GLFW.GLFW_PLATFORM_WAYLAND, "Expected the Wayland backend");
                        SmokeStepRunner.require(
                                lw == 1000 && lh == 700,
                                "Expected 1000x700 logical window on Wayland, got " + lw + "x" + lh);
                        SmokeStepRunner.require(
                                fbw >= lw && fbh >= lh && (long) fbw * lh == (long) fbh * lw,
                                "Expected scaled framebuffer >= logical window on Wayland, got " + fbw + "x" + fbh);
                    }
                    assertUnvisitedBadge(a);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "00-jade-unvisited");
                });
        runner.addClick("unvisited-jade-zoom-out", SmokeStepRunner.scenePoint(72, 16), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "unvisited-map-back-to-room", SmokeStepRunner.scenePoint(24, 16), Input.Buttons.LEFT, false, null);
        addDiskSave(runner, 1, 62, savesDir);

        runner.addPreAndRender(
                "prepare-jade-arrival",
                (a, _, _) -> {
                    var result = policy.advanceUntil(
                            a.session(),
                            CampaignLandmark.JADE_FIRST_CONTACT,
                            p -> p.campaign() instanceof CampaignView.Active active
                                    && active.pendingNotice() instanceof PendingNoticeView.MoonExploration moon
                                    && "amnesty.p7".equals(moon.bodyId()),
                            30_000);
                    SmokeStepRunner.require(result.stopped(), result.detail());
                },
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.MoonExploration moon
                                    && "amnesty.p7".equals(moon.bodyId())
                                    && !moon.byCarrier(),
                            "Expected MoonExploration notice for Jade arrival");
                    a.audioController().clearSfxHistoryForTesting();
                });

        // 3. Click through MoonExploration -> FirstContact ("message" SFX) -> StoryMessageLine(5) ("attentio" SFX)
        runner.addClick(
                "ack-moon-to-first-contact",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.FirstContact fc
                                    && "jaanosian".equals(fc.factionId())
                                    && "amnesty.p7".equals(fc.bodyId()),
                            "Expected FirstContact notice on Jaanosian Jade");
                    SmokeStepRunner.require(
                            Collections.frequency(a.audioController().sfxHistoryForTesting(), "message") == 1,
                            "Expected single 'message' SFX on FirstContact notice");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-jade-first-contact");
                    a.audioController().clearSfxHistoryForTesting();
                });
        runner.addClick(
                "ack-first-contact-to-language-line",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine line
                                    && line.lineNumber() == 5,
                            "Expected StoryMessageLine(5) after FirstContact acknowledgement");
                    SmokeStepRunner.require(
                            Collections.frequency(a.audioController().sfxHistoryForTesting(), "attentio") == 1,
                            "Expected single 'attentio' SFX on StoryMessageLine notice");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-jade-language-barrier");
                });
        runner.addClick(
                "ack-language-line-settle",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.None,
                            "Expected pending notice cleared after StoryMessageLine(5)");
                    SmokeStepRunner.require(
                            findResearch(a, "communicator").knowledge() == ResearchKnowledge.UNKNOWN,
                            "Expected Communicator research to remain pending until its idea timer expires");
                    boolean hasJaanosianContact = active(a).economy().diplomacy().contactedFactions().stream()
                            .anyMatch(cf -> "jaanosian".equals(cf.factionId())
                                    && cf.relation() == FactionRelation.NEUTRAL
                                    && cf.alive());
                    SmokeStepRunner.require(hasJaanosianContact, "Expected Jaanosians contacted at relation 4");
                });
        addDismissPendingHologramIfActive(runner, "dismiss-jade-arrival-hologram");

        // 4. Open Ship Info -> Fleet Control -> Land on Jade -> verify NAGY5.PIC cockpit viewport -> Launch
        runner.addClick(
                "open-ship-info-door-for-jade-cockpit",
                SmokeStepRunner.scenePoint(215, 70),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().commandRoomDoor() == DesktopUiState.CommandRoomDoor.SHIP_INFO,
                        "Expected CommandRoomDoor.SHIP_INFO on hotspot (215, 70)"));
        runner.addPreAndRender(
                "settle-ship-info-door-for-jade-cockpit",
                (a, _, _) -> {
                    for (int f = 0; f < 50 && a.uiState().isCommandRoomDoorAnimating(); f++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SHIP_INFO,
                        "Expected SHIP_INFO after Ship Info door completes"));
        runner.addClick(
                "open-fleet-control-jade",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                        "Expected FLEET_CONTROL"));
        runner.addClick("dock-at-jaanosian-jade", SmokeStepRunner.scenePoint(35, 175), Input.Buttons.LEFT, false, null);
        runner.addPreAndRender(
                "settle-jade-dock-animation",
                (a, _, _) -> {
                    for (int f = 0; f < 130 && a.uiState().fleet().isLaunchDockAnimating(); f++) {
                        a.stepAnimationFrameForTesting();
                    }
                    SmokeStepRunner.finishAlertFlash(a);
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a)
                                            .economy()
                                            .fleets()
                                            .playerFleets()
                                            .getFirst()
                                            .status()
                                    == FleetStatus.DOCKED,
                            "Expected docked at Jade");
                    SmokeStepRunner.require(
                            "PLANETS/NAGY5.PIC"
                                    .equals(FleetDesktopRenderer.resolveCockpitSurfacePic(
                                            a.session().catalogue(), active(a).economy(), "amnesty.p7")),
                            "Expected NAGY5.PIC cockpit surface on Jaanosian Jade");
                    var repo = new MediaRoleRepository();
                    AdmittedMediaSet admitted = a.session().admittedMediaSet().orElseThrow();
                    PicMask windscreenMask = repo.readCockpitWindscreenMask(admitted);
                    int[] actual = sampleViewportPixels(a.presenter().canvas(), windscreenMask);
                    int[] expectedNagy5 = samplePicInMask(
                            windscreenMask, repo.readIndexedPicture(admitted, PlanetPictureAsset.largeGlobe(5)));
                    int[] unexpectedNagy12 = samplePicInMask(
                            windscreenMask, repo.readIndexedPicture(admitted, PlanetPictureAsset.largeGlobe(12)));
                    SmokeStepRunner.require(Arrays.equals(actual, expectedNagy5), "Cockpit must show NAGY5.PIC");
                    SmokeStepRunner.require(
                            !Arrays.equals(actual, unexpectedNagy12), "Cockpit must not show NAGY12.PIC");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-jade-cockpit-landed");
                });
        runner.addClick("launch-from-jade", SmokeStepRunner.scenePoint(35, 175), Input.Buttons.LEFT, false, null);
        runner.addPreAndRender(
                "settle-jade-launch-animation",
                (a, _, _) -> {
                    for (int f = 0; f < 130 && a.uiState().fleet().isLaunchDockAnimating(); f++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                null);

        // 5. Inspect zoomed Star Map at Jade: odd-slot Jaanosian Fleet 1 (slot 3, kind 5)
        runner.addClick("cockpit-back-to-room", SmokeStepRunner.scenePoint(24, 16), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "open-starmap-from-room",
                SmokeStepRunner.scenePoint(40, 60),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP, "Expected STAR_MAP"));
        runner.addClick(
                "zoom-into-jade", locateStarMapBody("amnesty.p7"), Input.Buttons.LEFT, false, (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            "amnesty.p7".equals(a.uiState().survey().starMapZoomedBodyId()),
                            "Expected Star Map zoomed into Jade");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-jade-starmap-zoom");
                    a.audioController().clearSfxHistoryForTesting();
                });
        runner.addClick(
                "select-jaanosian-fleet-tab",
                SmokeStepRunner.scenePoint(272, 74),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().survey().starMapSelectedFleetIdx() == 3,
                            "Expected Jaanosian Fleet 1 at odd slot 3");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("x"),
                            "Expected 'x' SFX selecting foreign fleet tab");
                    ToolbarSlots bar = DesktopToolbarResolver.activeToolbar(
                            a.session().catalogue(), a.session().projection(), a.uiState());
                    SmokeStepRunner.require(
                            !bar.contains(ToolbarCommand.MOVE_UNITS),
                            "MOVE UNITS must stay absent when foreign fleet tab selected");
                });
        runner.addClick(
                "right-click-jaanosian-fleet-tab",
                SmokeStepRunner.scenePoint(272, 74),
                Input.Buttons.RIGHT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                        "Right-clicking foreign fleet tab must remain on STAR_MAP"));

        // 6. Visit Jade Colony Surface -> Colony Info -> SHIPS -> SHIP_INFO + "baseeff" -> Messages Log -> Escape
        runner.addClick("starmap-zoom-out", SmokeStepRunner.scenePoint(72, 16), Input.Buttons.LEFT, false, null);
        runner.addClick("starmap-back-to-room", SmokeStepRunner.scenePoint(24, 16), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "open-ship-info-door-for-jade-surface",
                SmokeStepRunner.scenePoint(215, 70),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().commandRoomDoor() == DesktopUiState.CommandRoomDoor.SHIP_INFO,
                        "Expected CommandRoomDoor.SHIP_INFO on hotspot (215, 70)"));
        runner.addPreAndRender(
                "settle-ship-info-door-for-jade-surface",
                (a, _, _) -> {
                    for (int f = 0; f < 50 && a.uiState().isCommandRoomDoorAnimating(); f++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SHIP_INFO,
                        "Expected SHIP_INFO after Ship Info door completes"));
        runner.addClick(
                "open-fleet-control-for-jade-surface",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "open-jade-surface-from-cockpit",
                SmokeStepRunner.scenePoint(160, 90),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COLONY_SURFACE
                                && "amnesty.p7".equals(active(a).economy().selectedBodyId()),
                        "Expected COLONY_SURFACE on Jade"));
        runner.addClick(
                "open-jade-colony-info",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_INFO,
                            "Expected COLONY_INFO on Jade");
                    a.audioController().clearSfxHistoryForTesting();
                });
        runner.addClick(
                "jade-colony-info-ships",
                SmokeStepRunner.scenePoint(25, 115),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.SHIP_INFO,
                            "Expected SHIPS hotspot to open SHIP_INFO");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("baseeff"),
                            "Expected 'baseeff' SFX on SHIPS hotspot");
                });
        runner.addClick("ship-info-back-to-room", SmokeStepRunner.scenePoint(24, 16), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "open-messages-log",
                SmokeStepRunner.scenePoint(20, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.MESSAGES_LOG,
                            "Expected MESSAGES_LOG");
                    boolean hasFirstContact =
                            active(a).economy().messages().stream().anyMatch(m -> "FIRST_CONTACT".equals(m.kind()));
                    SmokeStepRunner.require(hasFirstContact, "Expected FIRST_CONTACT entry in Messages Log");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-jade-messages");
                });
        runner.addClick("messages-back-to-room", SmokeStepRunner.scenePoint(24, 16), Input.Buttons.LEFT, false, null);
        addDiskSave(runner, 2, 71, savesDir);
        var resume = new ResumeEvidence();
        addOpenDisk(runner, "jade-reopen-disk-for-load");
        runner.addClick(
                "jade-load-select-slot-2",
                SmokeStepRunner.scenePoint(60, 71),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(a.uiState().diskSelectedSlot() == 2, "Expected Slot 2 selection");
                    resume.sessionBeforeLoad = a.session().sessionId();
                    resume.hour = active(a).elapsedHours();
                });
        runner.addClick(
                "jade-load-slot-2",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            !a.session().sessionId().equals(resume.sessionBeforeLoad),
                            "Load must replace the active session");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected Command Room restored after loading Slot 2");
                    SmokeStepRunner.require(
                            active(a).elapsedHours() == resume.hour, "Slot 2 must restore the saved campaign hour");
                    verifyNoContactReplay(a);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "08-jade-resumed");
                });
        for (int step = 0; step < 5; step++) {
            runner.addClick(
                    "jade-resume-clock-" + step,
                    SmokeStepRunner.scenePoint(280, 40),
                    Input.Buttons.RIGHT,
                    false,
                    (a, _, _, _, _) -> verifyNoContactReplay(a));
        }
        runner.addPreAndRender("verify-jade-clock-progress", (_, _, _) -> {}, (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    active(a).elapsedHours() >= resume.hour + 5,
                    "Expected five hours of live Clock progress after loading Slot 2");
            verifyNoContactReplay(a);
        });
        runner.addKeyJustPressed(
                "jade-smoke-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "JadeContact");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "JadeContactDesktopSmokeTest expected EXITED");
        System.out.println("JADE_CONTACT_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static void addDismissPendingHologramIfActive(SmokeStepRunner runner, String stepName) {
        runner.addPreAndRender(
                stepName,
                (a, _, _) -> {
                    if (a.uiState().commandRoomHologram().isActive()) {
                        a.uiState().commandRoomHologram().requestDismiss();
                        for (int f = 0;
                                f < 80 && a.uiState().commandRoomHologram().isActive();
                                f++) {
                            a.stepAnimationFrameForTesting();
                        }
                    }
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        !a.uiState().commandRoomHologram().isActive(), "Expected pending research hologram dismissed"));
    }

    private static void addOpenDisk(SmokeStepRunner runner, String label) {
        runner.addClick(
                label + "-page-two",
                SmokeStepRunner.scenePoint(300, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().toolbarPage() == 1, "Expected Command Room toolbar page two"));
        runner.addClick(
                label,
                SmokeStepRunner.scenePoint(168, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Expected Campaign Disk"));
    }

    private static void addDiskSave(SmokeStepRunner runner, int slot, int rowY, Path savesDir) {
        addOpenDisk(runner, "jade-disk-for-save-" + slot);
        runner.addClick(
                "jade-select-save-slot-" + slot,
                SmokeStepRunner.scenePoint(60, rowY),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().diskSelectedSlot() == slot, "Incorrect manual save slot selected"));
        runner.addClick(
                "jade-open-save-editor-" + slot,
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().inlineEditorKind() == DesktopUiState.InlineEditorKind.DISK_SAVE_NAME,
                            "Expected manual save name editor");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "jade-disk-slot-" + slot);
                });
        runner.addKeyJustPressed("jade-commit-save-" + slot, Input.Keys.ENTER, false, (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    a.session().projection().saveRequestStatus() instanceof SaveRequestStatus.Written written
                            && written.slotIndex() == slot
                            && Files.isRegularFile(savesDir.resolve("slot-%02d.json".formatted(slot))),
                    "Expected written manual Slot " + slot);
            SmokeStepRunner.require(
                    a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                    "Expected Command Room after saving");
        });
        runner.addClick(
                "jade-disk-return-page-one-" + slot,
                SmokeStepRunner.scenePoint(300, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().toolbarPage() == 0, "Expected toolbar page one after save"));
    }

    private static void assertUnvisitedBadge(DesktopApplication app) {
        var badge = app.mediaRoles()
                .readIndexedPicture(app.session().admittedMediaSet().orElseThrow(), PlanetPictureAsset.backdrop(4));
        var expected = new IndexedCanvas();
        expected.blitKeyed(badge, 194, 18, 33, 9, 270, 54, 0x40, 0x40);
        int checked = 0;
        for (int y = 54; y < 63; y++) {
            for (int x = 270; x < 303; x++) {
                int pixel = expected.pixelAt(x, y);
                if (pixel != 0) {
                    SmokeStepRunner.require(
                            app.presenter().canvas().pixelAt(x, y) == pixel,
                            "Expected HATTER4 unvisited badge at (%d,%d)".formatted(x, y));
                    checked++;
                }
            }
        }
        SmokeStepRunner.require(checked > 0, "Expected nonempty HATTER4 badge");
    }

    private static void verifyNoContactReplay(DesktopApplication app) {
        var campaign = active(app);
        SmokeStepRunner.require(
                !(campaign.pendingNotice() instanceof PendingNoticeView.FirstContact)
                        && !(campaign.pendingNotice() instanceof PendingNoticeView.StoryMessageLine line
                                && line.lineNumber() == 5),
                "Contact notice replayed after loading Slot 2");
        var messages = campaign.economy().messages();
        SmokeStepRunner.require(
                messages.stream()
                                .filter(m -> "FIRST_CONTACT".equals(m.kind()) && "amnesty.p7".equals(m.bodyId()))
                                .count()
                        == 1,
                "Expected exactly one Jade contact log entry");
        SmokeStepRunner.require(
                messages.stream()
                                .filter(m -> "MESSAGE_LINE".equals(m.kind())
                                        && "jaanosian".equals(m.subjectId())
                                        && m.messageLine() == 5)
                                .count()
                        == 1,
                "Expected exactly one Jade language log entry");
    }

    private static final class ResumeEvidence {
        SessionId sessionBeforeLoad;
        int hour;
    }

    private static SmokeStepRunner.CursorLocator locateStarMapBody(String bodyId) {
        return (app, lw, lh) -> {
            List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                    StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            app.session().catalogue(),
                            active(app),
                            app.uiState().survey());
            for (SurveyScreenHotspots.StarMapBodyPlacement p : placements) {
                if (bodyId.equals(p.bodyId())) {
                    int sx = p.x() + (p.size() / 2);
                    int sy = p.y() + (p.size() / 2);
                    var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx + 0.5, sy + 0.5);
                    return new double[] {vp.x(), vp.y()};
                }
            }
            throw new IllegalStateException("Body placement not visible: " + bodyId);
        };
    }

    private static int[] sampleViewportPixels(IndexedCanvas canvas, PicMask mask) {
        int[] out = new int[40];
        List<PicMask.RowSpan> spans = mask.rowSpans();
        for (int i = 0; i < out.length; i++) {
            PicMask.RowSpan span = spans.get((i * 5) % spans.size());
            out[i] = canvas.pixelAt(span.x() + (span.width() / 2), COCKPIT_VIEWPORT_TOP_Y + span.y());
        }
        return out;
    }

    private static int[] samplePicInMask(PicMask mask, IndexedPicture pic) {
        var canvas = new IndexedCanvas();
        for (PicMask.RowSpan span : mask.rowSpans()) {
            canvas.blitOpaque(
                    pic, span.x(), span.y() + 43, span.width(), 1, span.x(), COCKPIT_VIEWPORT_TOP_Y + span.y(), 0x80);
        }
        return sampleViewportPixels(canvas, mask);
    }

    private static ResearchProjectView findResearch(DesktopApplication app, String inventionId) {
        return active(app).economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return (CampaignView.Active) app.session().projection().campaign();
    }
}
