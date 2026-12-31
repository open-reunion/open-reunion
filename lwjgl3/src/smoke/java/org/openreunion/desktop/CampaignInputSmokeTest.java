package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.asset.SoundtrackModuleAsset;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionId;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Multi-frame GLFW Wayland smoke test exercising original-media campaign opening, keyboard gating, autosave and release
 * barriers, retained media playback, and deferred manual save settlement in a shared JVM.
 */
class CampaignInputSmokeTest {
    private static final int EXPECTED_INIT_FACILITY_COUNT = 23;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Keyboard-off campaign input ignores keyboard shortcuts and runs cleanly")
    void keyboardOffMode() throws IOException {
        runMode("keyboard-off", false);
    }

    @Test
    @DisplayName("Keyboard-on campaign input handles shortcuts, saves, and clean exit")
    void keyboardOnMode() throws IOException {
        runMode("keyboard-on", false);
    }

    @Test
    @DisplayName("Keyboard-on autosave campaign input maintains autosave and release barriers")
    void keyboardAutosaveMode() throws IOException {
        runMode("keyboard-autosave", false);
    }

    @Test
    @DisplayName("Notice retention keeps queued notices intact across pointer dismissal and offline media")
    void noticePointerMode() throws IOException {
        runMode("notice-pointer", true);
    }

    @Test
    @DisplayName("Notice retention keeps queued notices intact across keyboard dismissal and offline media")
    void noticeKeyMode() throws IOException {
        runMode("notice-key", true);
    }

    private void runMode(String mode, boolean copyMedia) throws IOException {
        Path sourceMedia = OriginalMediaAssumptions.assumeFloppyDir();
        Path scratch = Files.createDirectories(tempDir.resolve(mode));
        SmokeTestHarness.withIsolatedLogs(
                scratch.resolve("logs"), () -> runSingleMode(mode, sourceMedia, scratch, copyMedia));
    }

    private static void runSingleMode(String mode, Path sourceMedia, Path scratch, boolean copyMedia)
            throws IOException {
        Path media =
                copyMedia ? SmokeTestHarness.copyAdmittedMedia(sourceMedia, scratch.resolve("media")) : sourceMedia;
        Path savesDir = Files.createDirectories(scratch.resolve("saves"));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        ImprovementSelections improvements = improvementsForMode(mode);
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(media);
        var storage = new FileSaveStorage(savesDir);
        boolean positioned = mode.startsWith("notice-");
        PlaySession session = positioned
                ? PlaySession.forPositionedNoticeTesting(
                        catalogue,
                        seed,
                        prefs,
                        MediaManifestLoader.loadDefault(),
                        SmokeStepRunner.readSmokeSeed(),
                        storage)
                : PlaySession.forMediaTesting(
                        catalogue,
                        seed,
                        prefs,
                        MediaManifestLoader.loadDefault(),
                        SmokeStepRunner.readSmokeSeed(),
                        storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        var runner = new SmokeStepRunner(SmokeTestHarness.captureSubdir("campaign-input-" + mode));

        queueOpening(runner, mode);
        switch (mode) {
            case "keyboard-off" -> queueKeyboardOff(runner);
            case "keyboard-on" -> queueKeyboardOn(runner, savesDir);
            case "keyboard-autosave" -> queueKeyboardAutosave(runner, savesDir);
            case "notice-pointer" -> queueNoticeRetention(runner, media, scratch, savesDir, false);
            case "notice-key" -> queueNoticeRetention(runner, media, scratch, savesDir, true);
            default -> throw new IllegalStateException("Unexpected mode: " + mode);
        }

        runner.run(app, () -> WindowPreferences.DEFAULTS);

        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED, mode + " did not exit cleanly");
        SmokeStepRunner.require(app.presenter().isDisposed(), mode + " presenter was not disposed on exit");
        SmokeStepRunner.require(
                app.presenter().cachedKey().isEmpty(), mode + " presenter retained a key after disposal");
        SmokeStepRunner.require(
                app.presenter().disposals() == app.presenter().uploads(), mode + " presenter leaked a GPU texture");
        SmokeStepRunner.require(
                app.presenter().postBlitBatchCalls() == 0L, mode + " presenter emitted post-blit batch calls");
        System.out.printf("CAMPAIGN_INPUT_SMOKE_PASS mode=%s %s%n", mode, runner.summarySuffix());
    }

    private static ImprovementSelections improvementsForMode(String mode) {
        return switch (mode) {
            case "keyboard-off", "notice-pointer" -> ImprovementSelections.allOff();
            case "keyboard-on", "notice-key" -> ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true);
            case "keyboard-autosave" ->
                ImprovementSelections.allOff()
                        .with(Improvement.KEYBOARD_INPUT, true)
                        .with(Improvement.AUTOSAVE, true);
            default -> throw new IllegalStateException("Unexpected mode: " + mode);
        };
    }

    private static void queueOpening(SmokeStepRunner runner, String mode) {
        runner.addClick(
                "open-setup",
                SmokeStepRunner.scenePoint(160, 62),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                        "Entry menu click did not open NEW_GAME_SETUP"));
        if ("keyboard-on".equals(mode) || "keyboard-autosave".equals(mode)) {
            runner.addKeyJustPressed(
                    "setup-enter-hero",
                    Input.Keys.ENTER,
                    false,
                    (app, _, _, _, _) -> SmokeStepRunner.require(
                            app.session().projection().activeScreen() == NavigationScreen.HERO_SELECTION,
                            "Enter on setup did not enter HERO_SELECTION"));
            runner.addKeyJustPressed(
                    "hero-escape-setup",
                    Input.Keys.ESCAPE,
                    false,
                    (app, _, _, _, _) -> SmokeStepRunner.require(
                            app.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                            "Escape on Hero selection did not return to NEW_GAME_SETUP"));
            runner.addKeyJustPressed(
                    "setup-reenter-hero",
                    Input.Keys.ENTER,
                    false,
                    (app, _, _, _, _) -> SmokeStepRunner.require(
                            app.session().projection().activeScreen() == NavigationScreen.HERO_SELECTION,
                            "Second Enter on setup did not enter HERO_SELECTION"));
        } else {
            runner.addClick(
                    "setup-next",
                    (_, lw, lh) -> {
                        var next = DesktopUiLayout.newGameSetup(lw, lh).nextButton();
                        return new double[] {next.centreX(), next.centreY()};
                    },
                    Input.Buttons.LEFT,
                    false,
                    (app, _, _, _, _) -> SmokeStepRunner.require(
                            app.session().projection().activeScreen() == NavigationScreen.HERO_SELECTION,
                            "Next button did not enter HERO_SELECTION"));
        }
        runner.addClick(
                "select-hero-one",
                SmokeStepRunner.scenePoint(240, 100),
                Input.Buttons.LEFT,
                false,
                (app, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            app.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Hero selection did not enter COMMAND_ROOM");
                    SmokeStepRunner.require(
                            active(app).facilityCount() == EXPECTED_INIT_FACILITY_COUNT,
                            "Opening SAVE/INIT did not load "
                                    + EXPECTED_INIT_FACILITY_COUNT
                                    + " facilities, got "
                                    + active(app).facilityCount());
                    runner.verifyAndCaptureOriginalFrame(app, fbw, fbh, false, null);
                });
        runner.addIdleFrame("hero-splash-2", null);
        runner.addIdleFrame(
                "hero-splash-3",
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.uiState().heroConfirmationSplash() == HeroId.HERO_ONE,
                        "Expected HERO_ONE confirmation splash to remain active after 3 frames"));
        runner.addClick(
                "hero-splash-dismiss",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.uiState().heroConfirmationSplash() == null,
                        "Expected hero confirmation splash dismissed on click"));
        runner.addIdleFrame("hero-splash-settled", (app, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(
                    app.uiState().heroConfirmationSplash() == null, "Expected hero splash settled after dismissal");
            runner.verifyAndCaptureOriginalFrame(app, fbw, fbh, true, null);
        });
    }

    private static void queueKeyboardOff(SmokeStepRunner runner) {
        var baselineVisualRev = new AtomicLong(-1L);
        var expectedCounter = new AtomicInteger();
        var dateBeforeSwitchRef = new AtomicReference<GameDate>();
        runner.addIdleFrame("keyboard-off-baseline", (app, _, _, _, _) -> {
            SmokeStepRunner.require(
                    !app.session().projection().improvementSelections().isEnabled(Improvement.KEYBOARD_INPUT),
                    "KEYBOARD_INPUT must remain disabled");
            baselineVisualRev.set(app.session().visualRevisionFor(app.session().projection()));
            expectedCounter.set(active(app).opportunityCounter());
        });

        SmokeStepRunner.PostFrameCheck unchangedCheck = (app, _, _, _, _) -> {
            SessionProjection projection = app.session().projection();
            var cam = active(app);
            SmokeStepRunner.require(
                    projection.activeScreen() == NavigationScreen.COMMAND_ROOM,
                    "Disabled shortcut navigated away from COMMAND_ROOM");
            SmokeStepRunner.require(
                    app.session().visualRevisionFor(projection) == baselineVisualRev.get(),
                    "Disabled shortcut issued command");
            SmokeStepRunner.require(
                    projection.saveRequestStatus() instanceof SaveRequestStatus.None,
                    "Disabled shortcut initiated a save");
            SmokeStepRunner.require(
                    cam.elapsedHours() == 0 && cam.opportunityCounter() == expectedCounter.incrementAndGet(),
                    "Disabled shortcut altered passive clock: elapsed="
                            + cam.elapsedHours()
                            + " counter="
                            + cam.opportunityCounter()
                            + " expected="
                            + expectedCounter.get());
        };
        runner.addKeyJustPressed("disabled-shift-space", Input.Keys.SPACE, true, unchangedCheck);
        for (int keyCode : new int[] {
            Input.Keys.SPACE, Input.Keys.T, Input.Keys.D, Input.Keys.F5, Input.Keys.ENTER, Input.Keys.ESCAPE
        }) {
            runner.addKeyJustPressed("disabled-key-" + keyCode, keyCode, false, unchangedCheck);
        }

        runner.addPress(
                "clock-left-hold",
                SmokeStepRunner.scenePoint(260, 40),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> {
                    var cam = active(app);
                    SmokeStepRunner.require(cam.opportunityCounter() == 95, "Left pointer clock must set 95");
                    SmokeStepRunner.require(cam.elapsedHours() == 0, "Left press must stay at hour 0");
                    dateBeforeSwitchRef.set(cam.date());
                });
        runner.addPress(
                "clock-button-switch-barrier",
                SmokeStepRunner.scenePoint(260, 40),
                Input.Buttons.RIGHT,
                false,
                (app, _, _, _, _) -> {
                    var cam = active(app);
                    SmokeStepRunner.require(
                            cam.elapsedHours() == 0 && cam.opportunityCounter() == 96,
                            "Button switch without release must not retrigger: elapsed="
                                    + cam.elapsedHours()
                                    + " counter="
                                    + cam.opportunityCounter());
                    SmokeStepRunner.require(
                            cam.date().equals(dateBeforeSwitchRef.get()),
                            "Button switch without release must not change date");
                });
        runner.addRelease(
                "clock-release-after-switch",
                SmokeStepRunner.scenePoint(260, 40),
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).elapsedHours() == 0 && active(app).opportunityCounter() == 97,
                        "Releasing clock did not tick by 1: counter="
                                + active(app).opportunityCounter()));
        runner.addPress(
                "clock-right-fast",
                SmokeStepRunner.scenePoint(260, 40),
                Input.Buttons.RIGHT,
                false,
                (app, _, _, fbw, fbh) -> {
                    var cam = active(app);
                    SmokeStepRunner.require(
                            cam.elapsedHours() == 1 && cam.opportunityCounter() == 0,
                            "Right pointer clock did not advance hour 1");
                    runner.verifyAndCaptureOriginalFrame(app, fbw, fbh, true, null);
                });
        runner.addRelease("clock-right-release", SmokeStepRunner.scenePoint(260, 40), false, null);

        runner.addClick(
                "command-room-page-arrow",
                SmokeStepRunner.scenePoint(300, 16),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.uiState().toolbarPage() == 1, "Page arrow did not switch to toolbar page 2"));
        runner.addClick(
                "command-room-disk-slot-4",
                SmokeStepRunner.scenePoint(168, 16),
                Input.Buttons.LEFT,
                false,
                (app, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            app.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                            "Pointer Disk slot 4 failed");
                    runner.verifyAndCaptureOriginalFrame(app, fbw, fbh, true, null);
                });
        runner.addClick(
                "disk-back-slot-1",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Pointer Back from Disk failed"));

        runner.addClick(
                "reopen-disk-for-exit",
                SmokeStepRunner.scenePoint(168, 16),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Reopening Disk for exit failed"));
        runner.addRelease("disk-exit-slot-5:arm", SmokeStepRunner.scenePoint(216, 16), false, null);
        runner.addPress(
                "disk-exit-slot-5:press",
                SmokeStepRunner.scenePoint(216, 16),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Disk Exit slot 5 did not transition to EXITED"));
    }

    private static void queueKeyboardOn(SmokeStepRunner runner, Path savesDir) {
        var heldVisualRev = new AtomicLong(-1L);
        runner.addKeyJustPressed("key-shift-space", Input.Keys.SPACE, true, (app, _, _, _, _) -> {
            SmokeStepRunner.require(
                    app.session().projection().improvementSelections().isEnabled(Improvement.KEYBOARD_INPUT),
                    "KEYBOARD_INPUT must be enabled");
            SmokeStepRunner.require(
                    active(app).opportunityCounter() == 95, "Shift+Space disagreed with left pointer clock");
            heldVisualRev.set(app.session().visualRevisionFor(app.session().projection()));
        });
        runner.addKeyHeld("key-shift-space-held", Input.Keys.SPACE, true, (app, _, _, _, _) -> {
            var cam = active(app);
            SmokeStepRunner.require(
                    cam.elapsedHours() == 0
                            && cam.opportunityCounter() == 96
                            && app.session().visualRevisionFor(app.session().projection()) == heldVisualRev.get(),
                    "Holding Shift+Space repeated the clock boost: counter=" + cam.opportunityCounter());
        });
        runner.addKeyJustPressed(
                "key-t-97",
                Input.Keys.T,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).opportunityCounter() == 97, "Keyboard opportunity from 96 failed"));
        runner.addKeyJustPressed(
                "key-space-100",
                Input.Keys.SPACE,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).opportunityCounter() == 100, "Space disagreed with right pointer clock"));
        runner.addKeyJustPressed(
                "key-t-hour-1",
                Input.Keys.T,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).elapsedHours() == 1 && active(app).opportunityCounter() == 0,
                        "Keyboard first hour disagreed with pointer first hour"));
        runner.addKeyJustPressed(
                "key-d-disk",
                Input.Keys.D,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Disk shortcut D failed"));
        runner.addKeyJustPressed(
                "key-escape-return",
                Input.Keys.ESCAPE,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Disk return shortcut Escape failed"));
        runner.addKeyJustPressed("key-f5-no-autosave", Input.Keys.F5, false, (app, _, _, _, _) -> {
            SmokeStepRunner.require(
                    app.session().projection().saveRequestStatus() instanceof SaveRequestStatus.None
                            && !Files.exists(savesDir.resolve("autosave.json")),
                    "Keyboard preference enabled the independent autosave switch");
            SmokeStepRunner.require(
                    app.uiState().commandRoomDoor() == DesktopUiState.CommandRoomDoor.SHIP_INFO,
                    "F5 in keyboard mode should start CommandRoomDoor.SHIP_INFO");
        });
        runner.addPreAndRender(
                "settle-f5-ship-info-door",
                (app, _, _) -> {
                    for (int f = 0; f < 50 && app.uiState().isCommandRoomDoorAnimating(); f++) {
                        app.stepAnimationFrameForTesting();
                    }
                },
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.SHIP_INFO,
                        "F5 in keyboard mode should open SHIP_INFO after Ship Info door completes"));
        runner.addKeyJustPressed(
                "return-from-ship-info",
                Input.Keys.F2,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "F2 did not return from SHIP_INFO to COMMAND_ROOM"));
        runner.addKeyJustPressed(
                "key-f11-no-autosave",
                Input.Keys.F11,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().saveRequestStatus() instanceof SaveRequestStatus.None
                                && !Files.exists(savesDir.resolve("autosave.json")),
                        "F11 wrote autosave when AUTOSAVE is off"));
        runner.addMove(
                "key-focus-park-mouse",
                SmokeStepRunner.scenePoint(20, 190),
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        !app.uiState().isKeyboardFocusVisible(), "Physical mouse movement must hide keyboard focus"));
        runner.addKeyJustPressed("key-focus-tab-1", Input.Keys.TAB, false, (app, _, _, _, _) -> {
            SmokeStepRunner.require(app.uiState().isKeyboardFocusVisible(), "Tab must enable keyboard focus");
            SmokeStepRunner.require(
                    app.uiState().pointerSceneX() == 24 && app.uiState().pointerSceneY() == 16,
                    "First Tab expected Command Room slot 1 (24,16), got ("
                            + app.uiState().pointerSceneX()
                            + ","
                            + app.uiState().pointerSceneY()
                            + ")");
        });
        runner.addKeyJustPressed("key-focus-tab-2", Input.Keys.TAB, false, (app, _, _, _, _) -> {
            SmokeStepRunner.require(
                    app.uiState().pointerSceneX() == 72 && app.uiState().pointerSceneY() == 16,
                    "Second Tab expected Command Room slot 2 (72,16), got ("
                            + app.uiState().pointerSceneX()
                            + ","
                            + app.uiState().pointerSceneY()
                            + ")");
        });
        runner.addKeyJustPressed("key-focus-shift-tab", Input.Keys.TAB, true, (app, _, _, _, _) -> {
            SmokeStepRunner.require(
                    app.uiState().pointerSceneX() == 24 && app.uiState().pointerSceneY() == 16,
                    "Shift+Tab expected return to Command Room slot 1 (24,16)");
        });
        for (int step = 2; step <= 5; step++) {
            boolean last = step == 5;
            runner.addKeyJustPressed(
                    "key-focus-tab-slot-" + step,
                    Input.Keys.TAB,
                    false,
                    last
                            ? (app, _, _, _, _) -> SmokeStepRunner.require(
                                    app.uiState().pointerSceneX() == 216
                                            && app.uiState().pointerSceneY() == 16,
                                    "Five Tabs expected Command Room slot 5 PLANET MAIN (216,16), got ("
                                            + app.uiState().pointerSceneX()
                                            + ","
                                            + app.uiState().pointerSceneY()
                                            + ")")
                            : null);
        }
        runner.addIdleFrame("key-focus-stationary-mouse", (app, _, _, _, _) -> {
            SmokeStepRunner.require(
                    app.uiState().isKeyboardFocusVisible(),
                    "Stationary physical mouse frame must keep keyboard focus visible");
            SmokeStepRunner.require(
                    app.uiState().pointerSceneX() == 216 && app.uiState().pointerSceneY() == 16,
                    "Stationary physical mouse frame must keep focused coordinates (216,16)");
        });
        runner.addKeyJustPressed(
                "key-focus-enter-slot-5",
                Input.Keys.ENTER,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.COLONY_SURFACE,
                        "Enter on focused slot 5 (PLANET MAIN) expected COLONY_SURFACE"));
        runner.addKeyJustPressed(
                "key-focus-f2-return",
                Input.Keys.F2,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "F2 must return from COLONY_SURFACE to COMMAND_ROOM"));
        runner.addKeyJustPressed(
                "key-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Exit shortcut Escape failed"));
    }

    private static void queueKeyboardAutosave(SmokeStepRunner runner, Path savesDir) {
        var previousSessionRef = new AtomicReference<SessionId>();
        var savedCounterRef = new AtomicInteger();
        runner.addKeyJustPressed("autosave-quicksave-f11", Input.Keys.F11, false, (app, _, _, _, _) -> {
            SmokeStepRunner.require(
                    Files.exists(savesDir.resolve("autosave.json")),
                    "Quick-save shortcut F11 did not write autosave.json");
            savedCounterRef.set(active(app).opportunityCounter() - 1);
            SmokeStepRunner.require(
                    savedCounterRef.get() == 2,
                    "Expected pre-passive autosave counter 2, got " + savedCounterRef.get());
        });
        runner.addKeyJustPressed(
                "autosave-space-boost",
                Input.Keys.SPACE,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).opportunityCounter() == 100, "Clock boost after quick-save failed"));
        runner.addKeyJustPressed("autosave-open-disk", Input.Keys.D, false, (app, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(
                    app.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                    "Disk shortcut D failed");
            runner.verifyAndCaptureOriginalFrame(app, fbw, fbh, true, null);
        });
        runner.addClick(
                "select-autosave-row-13",
                SmokeStepRunner.scenePoint(60, 170),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            app.uiState().diskSelectedSlot() == 13, "Clicking row 13 did not select autosave slot 13");
                    previousSessionRef.set(app.session().sessionId());
                });

        runner.addRelease("load-autosave-slot-2:arm", SmokeStepRunner.scenePoint(72, 16), false, null);
        runner.addPress(
                "load-autosave-slot-2:press",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            !app.session().sessionId().equals(previousSessionRef.get()),
                            "Rolling load did not install fresh session");
                    SmokeStepRunner.require(
                            app.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Rolling load did not return to COMMAND_ROOM");
                    SmokeStepRunner.require(
                            active(app).opportunityCounter() == savedCounterRef.get(),
                            "Loaded quick-save must restore counter "
                                    + savedCounterRef.get()
                                    + ", got "
                                    + active(app).opportunityCounter());
                });

        // Cross-load release barrier: un-released pointer press and held key must not fire clock actions.
        runner.addPress(
                "post-load-pointer-hold-barrier",
                SmokeStepRunner.scenePoint(260, 40),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).opportunityCounter() == savedCounterRef.get() + 1,
                        "Held pointer bypassed post-load release barrier: counter="
                                + active(app).opportunityCounter()));
        runner.addKeyHeld(
                "post-load-held-space",
                Input.Keys.SPACE,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).opportunityCounter() == savedCounterRef.get() + 2,
                        "Held Space triggered clock boost across load: counter="
                                + active(app).opportunityCounter()));
        runner.addIdleFrame(
                "post-load-release-all",
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).opportunityCounter() == savedCounterRef.get() + 3,
                        "Idle release frame did not tick by 1: counter="
                                + active(app).opportunityCounter()));
        runner.addKeyJustPressed(
                "post-load-space-after-release",
                Input.Keys.SPACE,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).opportunityCounter() == 100, "Space failed after post-load release"));
        runner.addKeyJustPressed(
                "autosave-reopen-disk-h",
                Input.Keys.D,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Disk shortcut D failed before held-H load check"));
        runner.addClick(
                "select-autosave-row-13-h",
                SmokeStepRunner.scenePoint(60, 170),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.uiState().diskSelectedSlot() == 13, "Expected row 13 selected before held-H load check"));
        runner.addRelease("reload-autosave-for-held-h:arm", SmokeStepRunner.scenePoint(72, 16), false, null);
        runner.addPress(
                "reload-autosave-for-held-h:press",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                && active(app).opportunityCounter() == savedCounterRef.get(),
                        "Expected COMMAND_ROOM with restored counter "
                                + savedCounterRef.get()
                                + " after reload, got "
                                + active(app).opportunityCounter()));
        runner.addKeyHeld(
                "post-load-held-h",
                Input.Keys.H,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).opportunityCounter() == savedCounterRef.get() + 1,
                        "Held H triggered clock across load: counter="
                                + active(app).opportunityCounter()));
        runner.addIdleFrame(
                "post-load-h-release",
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).opportunityCounter() == savedCounterRef.get() + 2,
                        "Idle H-release frame did not tick by 1: counter="
                                + active(app).opportunityCounter()));
        runner.addKeyJustPressed(
                "post-load-h-after-release",
                Input.Keys.H,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).opportunityCounter() == 96,
                        "H failed after post-load release, expected 96 got "
                                + active(app).opportunityCounter()));
        runner.addKeyHeld(
                "post-load-h-hold-continues",
                Input.Keys.H,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        active(app).opportunityCounter() == 97,
                        "Continued held H after fresh press failed, expected 97 got "
                                + active(app).opportunityCounter()));
        runner.addKeyJustPressed(
                "autosave-exit",
                Input.Keys.ESCAPE,
                false,
                (app, _, _, _, _) -> SmokeStepRunner.require(
                        app.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Escape after autosave restore failed to exit"));
    }

    private static void queueNoticeRetention(
            SmokeStepRunner runner, Path media, Path scratch, Path savesDir, boolean keyboard) throws IOException {
        Path slotOne = savesDir.resolve("slot-01.json");
        Path slotTwo = savesDir.resolve("slot-02.json");

        var priorBytesRef = new AtomicReference<byte[]>();
        var blockedCampaignRef = new AtomicReference<CampaignView.Active>();
        var pendingProjectionRef = new AtomicReference<SessionProjection>();
        var rngRef = new AtomicReference<CampaignDiagnostics>();

        runner.addPreAndRender(
                "notice-setup-deferred-save",
                (app, _, _) -> {
                    var session = app.session();
                    SmokeStepRunner.require(
                            command(session, new GameCommand.RequestSave(1, "prior"))
                                            .status()
                                    == CommandStatus.APPLIED,
                            "Prior slot 1 did not write");
                    priorBytesRef.set(readBytesUnchecked(slotOne));
                    SmokeStepRunner.require(
                            command(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED))
                                            .status()
                                    == CommandStatus.APPLIED,
                            "Positioned clock setup failed");
                    SmokeStepRunner.require(
                            command(session, new GameCommand.AdvanceOpportunity(Phase.WAITING))
                                            .status()
                                    == CommandStatus.APPLIED,
                            "Positioned hour failed");
                    var blocked = active(app);
                    SmokeStepRunner.require(
                            blocked.pendingNotice() instanceof PendingNoticeView.IdeaReady,
                            "No positioned production notice");
                    SmokeStepRunner.require(
                            command(session, new GameCommand.RequestSave(2, "after"))
                                            .projection()
                                            .saveRequestStatus()
                                    instanceof SaveRequestStatus.Deferred,
                            "Notice save did not defer");
                    blockedCampaignRef.set(blocked);
                    pendingProjectionRef.set(session.projection());
                    rngRef.set(session.campaignDiagnostics().orElseThrow());
                },
                (app, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(app).pendingNotice() instanceof PendingNoticeView.IdeaReady,
                            "Pending notice did not remain active after render");
                    SmokeStepRunner.require(
                            app.session().projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred,
                            "Deferred save status did not persist after render");
                    String stem = keyboard ? null : "06-command-room-notice-modal";
                    runner.verifyAndCaptureOriginalFrame(app, fbw, fbh, true, stem);
                });

        runner.addPreAndRender(
                "notice-source-offline",
                (app, _, _) -> {
                    moveFileUnchecked(media, scratch.resolve("offline"));
                    app.mediaRoles().evictAll();
                    app.presenter().invalidateGpu();
                },
                (app, _, _, fbw, fbh) -> {
                    var session = app.session();
                    var binding = session.admittedMediaSet().orElseThrow();
                    SmokeStepRunner.require(
                            session.projection().equals(pendingProjectionRef.get())
                                    && active(app).equals(blockedCampaignRef.get())
                                    && session.campaignDiagnostics()
                                            .orElseThrow()
                                            .equals(rngRef.get())
                                    && Arrays.equals(readBytesUnchecked(slotOne), priorBytesRef.get()),
                            "Removing the source changed the pending campaign");
                    var music = app.mediaRoles().openMusicTrack(binding, SoundtrackModuleAsset.MAIN2, 44100);
                    short[] pcm = new short[1024];
                    SmokeStepRunner.require(
                            music.mixFrames(pcm, 512) == 512 && !Arrays.equals(pcm, new short[1024]),
                            "Cold music playback failed after source removal");
                    runner.verifyAndCaptureOriginalFrame(app, fbw, fbh, true, null);
                });
        SmokeStepRunner.PostFrameCheck settledCheck = (app, _, _, fbw, fbh) -> {
            var session = app.session();
            var cam = active(app);
            var afterDiag = session.campaignDiagnostics().orElseThrow();
            SmokeStepRunner.require(
                    cam.pendingNotice() instanceof PendingNoticeView.None,
                    "Notice ACK did not clear pendingNotice: " + cam.pendingNotice());
            SmokeStepRunner.require(
                    cam.elapsedHours() == 1 && cam.opportunityCounter() == 0,
                    "Notice ACK did not settle clock: elapsed=" + cam.elapsedHours() + " counter="
                            + cam.opportunityCounter());
            SmokeStepRunner.require(
                    afterDiag.gameplayDraws() >= rngRef.get().gameplayDraws(),
                    "Notice ACK regressed RNG draws: before="
                            + rngRef.get().gameplayDraws()
                            + " after="
                            + afterDiag.gameplayDraws());
            SmokeStepRunner.require(
                    session.projection().saveRequestStatus() instanceof SaveRequestStatus.Written,
                    "Notice ACK did not write deferred save: "
                            + session.projection().saveRequestStatus());
            SmokeStepRunner.require(
                    Arrays.equals(readBytesUnchecked(slotOne), priorBytesRef.get()),
                    "Notice ACK modified prior slot 1");
            SmokeStepRunner.require(Files.exists(slotTwo), "Deferred slot-02.json was not created");
            var loaded = new FileSaveStorage(savesDir).read(new SaveSlot.ManualSlot(2), session.catalogue());
            SmokeStepRunner.require(loaded instanceof SaveStorage.LoadResult.Loaded, "Deferred slot did not decode");
            runner.verifyAndCaptureOriginalFrame(app, fbw, fbh, true, null);
        };

        SmokeStepRunner.PostFrameCheck exitedCheck = (app, _, _, _, _) -> SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "Notice retention mode did not exit cleanly");

        if (keyboard) {
            runner.addKeyJustPressed("notice-key-enter-dismiss", Input.Keys.ENTER, false, settledCheck);
            runner.addKeyJustPressed("notice-key-escape-exit", Input.Keys.ESCAPE, false, exitedCheck);
        } else {
            runner.addKeyJustPressed(
                    "notice-pointer-disabled-enter",
                    Input.Keys.ENTER,
                    false,
                    (app, _, _, _, _) -> SmokeStepRunner.require(
                            active(app).pendingNotice() instanceof PendingNoticeView.IdeaReady,
                            "Disabled keyboard Enter acknowledged notice"));
            runner.addClick(
                    "notice-pointer-dismiss",
                    SmokeStepRunner.scenePoint(160, 120),
                    Input.Buttons.LEFT,
                    false,
                    settledCheck);
            runner.addClick(
                    "notice-pointer-page-arrow",
                    SmokeStepRunner.scenePoint(300, 16),
                    Input.Buttons.LEFT,
                    false,
                    (app, _, _, _, _) -> SmokeStepRunner.require(
                            app.uiState().toolbarPage() == 1, "Page arrow did not switch to toolbar page 2"));
            runner.addClick(
                    "notice-pointer-open-disk",
                    SmokeStepRunner.scenePoint(168, 16),
                    Input.Buttons.LEFT,
                    false,
                    (app, _, _, _, _) -> SmokeStepRunner.require(
                            app.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                            "Disk slot 4 did not open CAMPAIGN_DISK"));
            runner.addRelease("notice-pointer-exit:arm", SmokeStepRunner.scenePoint(216, 16), false, null);
            runner.addPress(
                    "notice-pointer-exit:press",
                    SmokeStepRunner.scenePoint(216, 16),
                    Input.Buttons.LEFT,
                    false,
                    exitedCheck);
        }
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return (CampaignView.Active) app.session().projection().campaign();
    }

    private static CommandOutcome command(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }

    private static byte[] readBytesUnchecked(Path path) {
        try {
            return Files.readAllBytes(path);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static void moveFileUnchecked(Path source, Path target) {
        try {
            Files.move(source, target);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
