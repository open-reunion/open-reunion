package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lwjgl.glfw.GLFW;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.cutscene.SkipButtonBounds;
import org.openreunion.desktop.cutscene.SkipPromptKind;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesStore;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.testing.OriginalMediaAssumptions;

/**
 * Multi-frame Wayland desktop smoke test verifying first-launch auto-play under the loaded {@code playable-complete}
 * media manifest, {@code introSeen} v1 preferences persistence, two-stage overlay chapter skip ({@code SKIP CREDITS} ->
 * {@code INTRO} -> {@code SKIP INTRO} -> {@code ENTRY_MENU}), single-{@code Esc} direct exit to {@code ENTRY_MENU},
 * bottom-right {@code REPLAY INTRO} Entry Menu activation, and dual Mode 13h ({@code 320x200}) / Mode 12h
 * ({@code 640x480}) {@code GL_NEAREST} backbuffer reconstruction.
 */
class OpeningIntroDesktopSmokeTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Opening intro auto-play, chapter skips, Escape exit, and Mode 12h reconstruction pass on Floppy media")
    void floppyOpeningIntro() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs-floppy");
        SmokeTestHarness.withIsolatedLogs(
                logsDir, () -> runEditionScenario("floppy", mediaDir, tempDir.resolve("run-floppy")));
    }

    @Test
    @DisplayName(
            "Opening intro auto-play, chapter skips, Escape exit, and Mode 12h reconstruction pass on English CD media")
    void cdOpeningIntro() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeEnglishCdDir();
        Path logsDir = tempDir.resolve("logs-cd");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runEditionScenario("cd", mediaDir, tempDir.resolve("run-cd")));
    }

    private static void runEditionScenario(String edition, Path mediaDir, Path scratch) throws IOException {
        Path captureRoot = SmokeTestHarness.captureSubdir("opening-intro");
        Path editionCapture = captureRoot != null ? captureRoot.resolve(edition) : null;
        var runner = new SmokeStepRunner(editionCapture);
        Path prefFile = scratch.resolve("config/preferences.json");
        var prefStore = new PreferencesStore(prefFile);
        ApplicationPreferences initialPrefs = ApplicationPreferences.defaults()
                .withMediaDirectory(mediaDir)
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
                .pollSystemPointer(true)
                .autoPlayIntroOnFirstLaunch(true)
                .untrustedPreferencesFile(false)
                .build();
        var completed = new AtomicBoolean(false);

        // 1. Frame 0: verify first-launch auto-play started in Mode 13h, introSeen persisted, 0 post-blit calls.
        runner.addPreAndRender(
                "intro:mode13-fadein",
                (a, _, _) -> {
                    for (int i = 0; i < 25; i++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                (a, _, _, fbw, fbh) -> {
                    String waylandDisplay = System.getenv("WAYLAND_DISPLAY");
                    if (waylandDisplay != null && !waylandDisplay.isBlank()) {
                        SmokeStepRunner.require(
                                GLFW.glfwGetPlatform() == GLFW.GLFW_PLATFORM_WAYLAND, "Expected Wayland platform");
                    }
                    SmokeStepRunner.require(a.isOpeningIntroActive(), "Expected opening intro auto-started");
                    SmokeStepRunner.require(!a.openingIntroForTesting().isMode12(), "Expected initial Mode 13h");
                    SmokeStepRunner.require(
                            !a.openingIntroForTesting().isInIntroPhaseForTesting(),
                            "Expected CREDITS phase at startup");
                    SmokeStepRunner.require(
                            a.openingIntroForTesting().activePromptKind() == SkipPromptKind.SKIP_CREDITS,
                            "Expected SKIP CREDITS prompt during CREDITS");
                    SmokeStepRunner.require(prefStore.load().introSeen(), "Expected introSeen persisted immediately");
                    SmokeStepRunner.require(
                            a.presenter().activeWidth() == IndexedCanvas.WIDTH
                                    && a.presenter().activeHeight() == IndexedCanvas.HEIGHT,
                            "Expected 320x200 Mode 13h active presenter");
                    SmokeStepRunner.require(
                            a.presenter().postBlitBatchCalls() == 0L, "Expected 0 post-blit batch calls");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "01-intro-credits-mode13");
                });

        // 2a. Click top-right SKIP CREDITS button -> 400 ms fadeout -> advances to INTRO (INTRO1.MOD + SKIP INTRO).
        SkipButtonBounds skipCredits13 = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_CREDITS);
        runner.addClick(
                "intro:skip-credits-button",
                SmokeStepRunner.activeScenePoint(
                        (skipCredits13.minX() + skipCredits13.maxX()) / 2,
                        (skipCredits13.minY() + skipCredits13.maxY()) / 2),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.openingIntroForTesting().isSkippingToIntroForTesting(),
                        "Expected SKIP CREDITS click to trigger 400 ms fadeout to INTRO"));
        runner.addWaitUntil(
                "intro:wait-credits-to-intro",
                300,
                a -> a.openingIntroForTesting().isInIntroPhaseForTesting(),
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(a.isOpeningIntroActive(), "Expected intro still active after CREDITS");
                    SmokeStepRunner.require(
                            a.openingIntroForTesting().activePromptKind() == SkipPromptKind.SKIP_INTRO,
                            "Expected SKIP INTRO label during INTRO phase");
                    SmokeStepRunner.require(
                            "INTRO/INTRO1.MOD".equals(a.audioController().activeMusicPath()),
                            "Expected INTRO/INTRO1.MOD active after SKIP CREDITS");
                    SmokeStepRunner.require(
                            a.presenter().activeWidth() == IndexedCanvas.WIDTH
                                    && a.presenter().activeHeight() == IndexedCanvas.HEIGHT,
                            "Expected 320x200 Mode 13h for INTRO start");
                    SmokeStepRunner.require(
                            a.presenter().postBlitBatchCalls() == 0L, "Expected 0 post-blit batch calls");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "02-intro-story-mode13");
                });

        // 2b. Wait for SKIP INTRO fade-in and click it -> 400 ms fadeout -> lands on ENTRY_MENU with REPLAY INTRO.
        SkipButtonBounds skipIntro13 = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_INTRO);
        runner.addWaitUntil(
                "intro:wait-skip-intro-prompt",
                120,
                a -> a.openingIntroForTesting().promptAlphaForTesting() >= 0.99,
                null);
        runner.addClick(
                "intro:skip-intro-button",
                SmokeStepRunner.activeScenePoint(
                        (skipIntro13.minX() + skipIntro13.maxX()) / 2, (skipIntro13.minY() + skipIntro13.maxY()) / 2),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.openingIntroForTesting().isSkipFadeoutActiveForTesting()
                                && !a.openingIntroForTesting().isSkippingToIntroForTesting(),
                        "Expected SKIP INTRO click to trigger 400 ms fadeout to ENTRY_MENU"));
        runner.addWaitUntil(
                "intro:wait-skip-fadeout-complete", 300, a -> !a.isOpeningIntroActive(), (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ENTRY_MENU,
                            "Expected ENTRY_MENU after SKIP INTRO fadeout");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "03-entry-menu-replay-btn");
                });

        // 3. Click bottom-right REPLAY INTRO button -> advance to Mode 12h 640x480 CREDITS slide -> verify
        // GL_NEAREST.
        runner.addClick(
                "entry:click-replay-intro",
                SmokeStepRunner.scenePoint(274, 187),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) ->
                        SmokeStepRunner.require(a.isOpeningIntroActive(), "Expected REPLAY INTRO to launch intro"));
        runner.addPreAndRender(
                "intro:advance-mode12",
                (a, _, _) -> {
                    for (int f = 0; f < 4500 && !a.openingIntroForTesting().isMode12(); f++) {
                        a.stepAnimationFrameForTesting();
                    }
                    for (int f = 0; f < 250; f++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.openingIntroForTesting().isMode12(), "Expected CREDITS Mode 12h slide active");
                    SmokeStepRunner.require(
                            !a.openingIntroForTesting().isInIntroPhaseForTesting(),
                            "Expected CREDITS phase after REPLAY INTRO");
                    SmokeStepRunner.require(
                            a.presenter().activeWidth() == Mode12Canvas.WIDTH
                                    && a.presenter().activeHeight() == Mode12Canvas.HEIGHT,
                            "Expected 640x480 Mode 12h presenter resize");
                    SmokeStepRunner.require(
                            a.presenter().postBlitBatchCalls() == 0L, "Expected 0 post-blit batch calls");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "04-intro-mode12-640x480");
                });

        // 4. Press Escape on Mode 12h CREDITS -> 400 ms fadeout straight to ENTRY_MENU -> click Exit cleanly.
        runner.addKeyJustPressed(
                "intro:esc-skip",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.openingIntroForTesting().isSkipFadeoutActiveForTesting()
                                && !a.openingIntroForTesting().isSkippingToIntroForTesting(),
                        "Expected Esc key on CREDITS to trigger 400 ms skip fadeout straight to ENTRY_MENU"));
        runner.addWaitUntil("intro:wait-esc-fadeout-complete", 300, a -> !a.isOpeningIntroActive(), (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    !a.openingIntroForTesting().isInIntroPhaseForTesting(),
                    "Expected Esc on CREDITS to bypass INTRO phase");
            SmokeStepRunner.require(
                    a.session().projection().activeScreen() == NavigationScreen.ENTRY_MENU,
                    "Expected ENTRY_MENU after Esc fadeout");
        });
        runner.addRelease("entry:exit-arm", SmokeStepRunner.scenePoint(160, 118), false, null);
        runner.addPress(
                "entry:exit-press",
                SmokeStepRunner.scenePoint(160, 118),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.EXITED,
                            "Expected EXITED after Exit button click");
                    completed.set(true);
                });

        runner.run(app, () -> new WindowPreferences(1250, 875, false, WindowPreferences.DEFAULT_SCALING_MODE));
        SmokeStepRunner.require(completed.get(), "OpeningIntroDesktopSmokeTest did not finish all steps");
        SmokeStepRunner.require(app.presenter().isDisposed(), "Presenter not disposed on exit");
        SmokeStepRunner.require(
                app.presenter().disposals() == app.presenter().uploads(),
                "Leaked GPU textures: uploads=" + app.presenter().uploads() + " disposals="
                        + app.presenter().disposals());
        System.out.println("OpeningIntroDesktopSmokeTest [" + edition + "] PASS (" + runner.summarySuffix() + ")");
    }
}
