package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.SceneFadeTransitionState.Phase;
import org.openreunion.desktop.ToolbarTransitionState.Mode;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.desktop.settings.GameplayOption;
import org.openreunion.desktop.settings.GameplaySetting;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.testing.OriginalMediaAssumptions;

/**
 * Multi-frame Wayland desktop smoke test verifying real OpenGL backbuffer reconstruction across overlapping toolbar
 * interlace reveals, scene palette fade-out/fade-in frames, 21-step page-arrow vertical scrolls, and live {@code F12}
 * {@code Gameplay -> UI} transition toggles.
 */
class ScreenTransitionsDesktopSmokeTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Overlapped interlace reveal, scene palette fades, 21-step page-arrow scroll, and F12 live toggle pass backbuffer verification on Floppy media")
    void floppyScreenTransitions() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs-floppy");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir.resolve("run-floppy")));
    }

    private static void runScenario(Path mediaDir, Path scratch) throws IOException {
        Path captureRoot = SmokeTestHarness.captureSubdir("screen-transitions");
        var runner = new SmokeStepRunner(captureRoot);
        Path prefFile = scratch.resolve("config/preferences.json");
        var prefStore = PreferencesPersistence.forFile(prefFile);
        ApplicationPreferences initialPrefs = ApplicationPreferences.defaults()
                .withMediaDirectory(mediaDir)
                .withIntroSeen(true)
                .withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true))
                .withWindow(new WindowPreferences(1250, 875, false, WindowPreferences.DEFAULT_SCALING_MODE));
        prefStore.save(initialPrefs);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                initialPrefs,
                MediaManifestLoader.loadDefault(),
                SmokeStepRunner.readSmokeSeed(),
                new FileSaveStorage(scratch.resolve("saves")),
                SmokeStepRunner::readSmokeSeed);
        var app = DesktopApplication.builder(session, initialPrefs, prefStore)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .allowScreenTransitions(true)
                .pollSystemPointer(true)
                .build();
        var completed = new AtomicBoolean(false);

        // 1. Start a New Game and land cleanly in Command Room.
        runner.addClick(
                "entry:new-game", SmokeStepRunner.scenePoint(163, 62), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                            "Expected NEW_GAME_SETUP");
                });
        runner.addKeyJustPressed("setup:advance", Input.Keys.ENTER, false, (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    a.session().projection().activeScreen() == NavigationScreen.HERO_SELECTION,
                    "Expected HERO_SELECTION");
        });
        runner.addClick(
                "hero:select", SmokeStepRunner.scenePoint(240, 100), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM");
                });
        runner.addPreAndRender(
                "command-room:settled",
                (a, _, _) -> {
                    a.uiState().clearHeroConfirmationSplash();
                    a.uiState().finishScreenTransitions();
                },
                (a, _, _, fbw, fbh) -> {
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "01-command-room-settled");
                });

        // 2. Command Room -> Research: capture overlapped interlace + scene FADE_OUT, FADE_IN, and settled.
        runner.addClick(
                "toolbar:open-research",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.RESEARCH, "Expected RESEARCH");
                    SmokeStepRunner.require(
                            a.uiState().toolbarTransition().mode() == Mode.INTERLACE, "Expected INTERLACE active");
                    SmokeStepRunner.require(
                            a.uiState().sceneFadeTransition().phase() == Phase.FADE_OUT, "Expected FADE_OUT active");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "02-research-interlace-fadeout");
                });
        runner.addPreAndRender(
                "research:fadein",
                (a, _, _) -> {
                    for (int i = 0; i < SceneFadeTransitionState.FADE_OUT_TICKS; i++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().sceneFadeTransition().phase() == Phase.FADE_IN, "Expected FADE_IN active");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "03-research-interlace-fadein");
                });
        runner.addPreAndRender(
                "research:settled",
                (a, _, _) -> {
                    for (int i = 0; i < ToolbarTransitionState.INTERLACE_TICKS; i++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().toolbarTransition().mode() == Mode.NONE, "Expected toolbar settled");
                    SmokeStepRunner.require(
                            a.uiState().sceneFadeTransition().phase() == Phase.NONE, "Expected scene fade settled");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "04-research-settled");
                });

        // 3. Return to Command Room and test 21-step Page Arrow SCROLL_NEXT and SCROLL_PREV.
        runner.addClick(
                "toolbar:back-command-room",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM"));
        runner.addPreAndRender(
                "command-room:settle-for-scroll",
                (a, _, _) -> {
                    for (int i = 0; i < ToolbarTransitionState.INTERLACE_TICKS; i++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                null);
        runner.addClick(
                "toolbar:scroll-next",
                SmokeStepRunner.scenePoint(304, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().toolbarTransition().mode() == Mode.SCROLL_NEXT, "Expected SCROLL_NEXT active");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "05-toolbar-scroll-next");
                });
        runner.addPreAndRender(
                "toolbar:scroll-next-mid",
                (a, _, _) -> {
                    for (int i = 0; i < 10; i++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                (a, _, _, fbw, fbh) ->
                        runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "06-toolbar-scroll-next-mid"));
        runner.addPreAndRender(
                "toolbar:scroll-next-settle",
                (a, _, _) -> {
                    for (int i = 0; i < 12; i++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().toolbarTransition().mode() == Mode.NONE
                                && a.uiState().toolbarPage() == 1,
                        "Expected settled on Page 2"));
        runner.addKeyJustPressed("toolbar:scroll-prev", Input.Keys.NUM_7, false, (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(
                    a.uiState().toolbarTransition().mode() == Mode.SCROLL_PREV, "Expected SCROLL_PREV active");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "07-toolbar-scroll-prev");
        });
        runner.addPreAndRender(
                "toolbar:scroll-prev-settle",
                (a, _, _) -> {
                    for (int i = 0; i < ToolbarTransitionState.SCROLL_TICKS; i++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().toolbarTransition().mode() == Mode.NONE
                                && a.uiState().toolbarPage() == 0,
                        "Expected settled on Page 1"));

        // 4. Open F12 -> Right (Gameplay -> UI), toggle all three transition switches OFF, verify instant switch.
        runner.addKeyJustPressed("settings:open", Input.Keys.F12, false, null);
        runner.addKeyJustPressed("settings:ui-subtab", Input.Keys.RIGHT, false, null);
        runner.addKeyJustPressed("settings:toggle-interlace-off", Input.Keys.ENTER, false, (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    a.settingsOverlayForTesting()
                            .snapshot()
                            .gameplayOptions()
                            .get(0)
                            .equals(new GameplayOption(GameplaySetting.TOOLBAR_INTERLACE, false)),
                    "Expected Interlaced Toolbar OFF");
        });
        runner.addKeyJustPressed("settings:down-scroll", Input.Keys.DOWN, false, null);
        runner.addKeyJustPressed("settings:toggle-scroll-off", Input.Keys.ENTER, false, (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    a.settingsOverlayForTesting()
                            .snapshot()
                            .gameplayOptions()
                            .get(1)
                            .equals(new GameplayOption(GameplaySetting.TOOLBAR_PAGE_SCROLL, false)),
                    "Expected Toolbar Page Scroll OFF");
        });
        runner.addKeyJustPressed("settings:down-fades", Input.Keys.DOWN, false, null);
        runner.addKeyJustPressed("settings:toggle-fades-off", Input.Keys.ENTER, false, (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    a.settingsOverlayForTesting()
                            .snapshot()
                            .gameplayOptions()
                            .get(2)
                            .equals(new GameplayOption(GameplaySetting.SCREEN_FADES, false)),
                    "Expected Screen Fades OFF");
        });
        runner.addKeyJustPressed("settings:close", Input.Keys.ESCAPE, false, null);
        runner.addClick(
                "toolbar:instant-research",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.RESEARCH, "Expected RESEARCH");
                    SmokeStepRunner.require(
                            a.uiState().toolbarTransition().mode() == Mode.NONE
                                    && a.uiState().sceneFadeTransition().phase() == Phase.NONE,
                            "Expected instant switch when all UI transition toggles are OFF");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "08-research-instant-off");
                    completed.set(true);
                });

        runner.run(app, () -> new WindowPreferences(1250, 875, false, WindowPreferences.DEFAULT_SCALING_MODE));
        SmokeStepRunner.require(completed.get(), "ScreenTransitionsDesktopSmokeTest did not finish all steps");
    }
}
