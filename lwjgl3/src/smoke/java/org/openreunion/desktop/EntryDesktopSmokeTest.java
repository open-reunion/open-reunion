package org.openreunion.desktop;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lwjgl.glfw.GLFW;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.desktop.platform.DirectoryChooser;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MediaDirectoryPreference;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.OriginalMediaTestPaths;

/**
 * Multi-frame Wayland desktop smoke test exercising bootstrap recovery, original-media decoding, pixel-exact
 * {@code 320x200} {@code GL_NEAREST} verification across Entry Menu, Hero Selection, and Entry Disk, GPU invalidation
 * recovery, Improvement setup, cross-screen hold barriers, keyboard Escape navigation, and clean exit.
 */
class EntryDesktopSmokeTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Missing media directory enters MEDIA_BOOTSTRAP without exposing host paths and recovers cleanly")
    void bootstrapRecoveryFlow() throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("entry-bootstrap");
        var runner = new SmokeStepRunner(captureDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path realMediaDir = OriginalMediaTestPaths.existingFloppyDir().orElse(null);
        MediaDirectoryPreference mediaPreference = realMediaDir != null
                ? new MediaDirectoryPreference.Remembered(realMediaDir)
                : new MediaDirectoryPreference.Unset();
        SmokeTestHarness.withIsolatedLogs(
                tempDir.resolve("logs-bootstrap"), () -> runInvalidBootstrapCheck(catalogue, mediaPreference, runner));
    }

    @Test
    @DisplayName("Entry Menu, GPU invalidation recovery, New Game setup, Hero Selection, and Entry Disk render exactly")
    void realMediaEntryFlow() throws IOException {
        Path realMediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path captureDir = SmokeTestHarness.captureSubdir("entry");
        var runner = new SmokeStepRunner(captureDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        SmokeTestHarness.withIsolatedLogs(
                tempDir.resolve("logs-entry"), () -> runRealMediaEntryCheck(catalogue, realMediaDir, runner));
    }

    private static void runInvalidBootstrapCheck(
            DefinitionCatalogue catalogue, MediaDirectoryPreference mediaPreference, SmokeStepRunner runner)
            throws IOException {
        Path tempMissing = Files.createTempDirectory("openreunion-missing-media");
        Path nonExistent = tempMissing.resolve("missing");
        Path prefFile = tempMissing.resolve("preferences.json");
        var prefStore = PreferencesPersistence.forFile(prefFile);
        try {
            var prefs = ApplicationPreferences.defaults().withMediaDirectory(nonExistent);
            var session = PlaySession.create(
                    catalogue,
                    NewGameSeedLoader.loadStandard(catalogue),
                    prefs,
                    MediaManifestLoader.loadDefault(),
                    SaveStorage.unavailable());
            DirectoryChooser chooser = (_, _) -> switch (mediaPreference) {
                case MediaDirectoryPreference.Remembered(Path directory) -> new DirectoryChoice.Selected(directory);
                case MediaDirectoryPreference.Unset() -> new DirectoryChoice.Cancelled();
            };
            var app = DesktopApplication.builder(session, prefs, prefStore)
                    .directoryChooser(chooser)
                    .pollSystemPointer(true)
                    .frameObserver((_, _, _, _, _) -> {})
                    .build();
            var completed = new AtomicBoolean(false);

            runner.addIdleFrame("bootstrap:frame0", (entryApp, _, _, fbw, fbh) -> {
                SessionProjection projection = entryApp.session().projection();
                SmokeStepRunner.require(
                        projection.activeScreen() == NavigationScreen.MEDIA_BOOTSTRAP,
                        "Bootstrap expected MEDIA_BOOTSTRAP");
                SmokeStepRunner.require(
                        projection.mediaState() instanceof MediaStateProjection.Rejected rejected
                                && !rejected.rejection().detail().contains(nonExistent.toString())
                                && !rejected.rejection().detail().contains(tempMissing.toString()),
                        "Bootstrap expected Rejected without exposing host paths");
                SmokeStepRunner.require(entryApp.presenter().uploads() == 0L, "Bootstrap expected 0 texture uploads");
                runner.capturePreCampaignFrame(fbw, fbh, "00-media-bootstrap");
            });

            runner.addClick(
                    "bootstrap:cancel",
                    mediaBootstrapButton(DesktopUiLayout.MediaBootstrapLayout::cancelButton),
                    Input.Buttons.LEFT,
                    false,
                    (entryApp, _, _, _, _) -> SmokeStepRunner.require(
                            entryApp.session().projection().activeScreen() == NavigationScreen.MEDIA_BOOTSTRAP,
                            "Cancel without prior media must stay on MEDIA_BOOTSTRAP"));

            switch (mediaPreference) {
                case MediaDirectoryPreference.Remembered _ -> {
                    runner.addClick(
                            "bootstrap:select",
                            mediaBootstrapButton(DesktopUiLayout.MediaBootstrapLayout::selectButton),
                            Input.Buttons.LEFT,
                            false,
                            null);
                    runner.addWaitUntil(
                            "bootstrap:wait-entry-menu",
                            60,
                            entryApp -> entryApp.session().projection().activeScreen() == NavigationScreen.ENTRY_MENU,
                            (entryApp, _, _, fbw, fbh) -> {
                                SmokeStepRunner.require(
                                        entryApp.presenter().uploads() == 1L,
                                        "Bootstrap expected 1 texture upload after interactive admission");
                                SmokeStepRunner.require(
                                        prefStore.load().mediaDirectory().equals(mediaPreference),
                                        "PreferencesPersistence did not persist chosen media directory");
                                runner.verifyAndCaptureOriginalFrame(entryApp, fbw, fbh, false, null);
                            });
                    runner.addRelease("bootstrap:exit-arm", SmokeStepRunner.scenePoint(160, 118), false, null);
                    runner.addPress(
                            "bootstrap:exit-press",
                            SmokeStepRunner.scenePoint(160, 118),
                            Input.Buttons.LEFT,
                            false,
                            (entryApp, _, _, _, _) -> {
                                SmokeStepRunner.require(
                                        entryApp.session().projection().activeScreen() == NavigationScreen.EXITED,
                                        "Bootstrap exit band after interactive admission must transition to EXITED");
                                completed.set(true);
                            });
                }
                case MediaDirectoryPreference.Unset() -> {
                    runner.addRelease(
                            "bootstrap:exit-arm",
                            mediaBootstrapButton(DesktopUiLayout.MediaBootstrapLayout::exitButton),
                            false,
                            null);
                    runner.addPress(
                            "bootstrap:exit-press",
                            mediaBootstrapButton(DesktopUiLayout.MediaBootstrapLayout::exitButton),
                            Input.Buttons.LEFT,
                            false,
                            (entryApp, _, _, _, _) -> {
                                SmokeStepRunner.require(
                                        entryApp.session().projection().activeScreen() == NavigationScreen.EXITED,
                                        "Bootstrap exit button must transition to EXITED");
                                completed.set(true);
                            });
                }
            }

            runner.run(app, () -> WindowPreferences.DEFAULTS);
            SmokeStepRunner.require(completed.get(), "Bootstrap smoke script did not complete");
            SmokeStepRunner.require(app.presenter().isDisposed(), "Bootstrap presenter not disposed");
            SmokeStepRunner.require(
                    app.presenter().cachedKey().isEmpty(), "Bootstrap presenter retained a key after disposal");
            SmokeStepRunner.require(
                    app.presenter().disposals() == app.presenter().uploads(),
                    "Bootstrap leaked an uploaded GPU texture");
            SessionProjection finalProjection = app.session().projection();
            SmokeStepRunner.require(
                    finalProjection.activeScreen() == NavigationScreen.EXITED, "Bootstrap expected EXITED");
            SmokeStepRunner.require(!finalProjection.campaignCreated(), "Bootstrap campaignCreated must stay false");
        } finally {
            Files.deleteIfExists(prefFile);
            Files.deleteIfExists(tempMissing);
        }
    }

    private static void runRealMediaEntryCheck(DefinitionCatalogue catalogue, Path mediaDir, SmokeStepRunner runner) {
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(mediaDir);
        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                SmokeStepRunner.readSmokeSeed(),
                SaveStorage.unavailable());
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .frameObserver((_, _, _, _, _) -> {})
                .build();
        var expectedMenuRevision = new AtomicLong(-1L);
        var completed = new AtomicBoolean(false);

        runner.addIdleFrame("entry:frame0", (entryApp, lw, lh, fbw, fbh) -> {
            SmokeStepRunner.require(
                    Gdx.app.getType() == Application.ApplicationType.Desktop, "Expected Desktop backend");
            SmokeStepRunner.require(lw == 1000 && lh == 700, "Expected 1000x700 logical window, got " + lw + "x" + lh);
            SmokeStepRunner.require(fbw > 0 && fbh > 0, "Expected positive framebuffer size, got " + fbw + "x" + fbh);
            String waylandDisplay = System.getenv("WAYLAND_DISPLAY");
            if (waylandDisplay != null && !waylandDisplay.isBlank()) {
                int platform = GLFW.glfwGetPlatform();
                SmokeStepRunner.require(
                        platform == GLFW.GLFW_PLATFORM_WAYLAND,
                        "Expected GLFW Wayland platform when WAYLAND_DISPLAY is set, got " + platform);
            }
            SessionProjection projection = entryApp.session().projection();
            SmokeStepRunner.require(
                    projection.activeScreen() == NavigationScreen.ENTRY_MENU, "Frame 0 expected ENTRY_MENU");
            SmokeStepRunner.require(!projection.campaignCreated(), "Frame 0 campaignCreated must stay false");
            SmokeStepRunner.require(entryApp.presenter().uploads() == 1L, "Expected 1 texture upload on frame 0");
            runner.verifyAndCaptureOriginalFrame(entryApp, fbw, fbh, false, "01-entry-menu");
        });

        runner.addIdleFrame("entry:cached-tick", (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    a.presenter().fullPresents() == 1 && a.presenter().cachedPresents() > 0,
                    "Idle tick must reuse menu texture");
        });
        runner.addPreAndRender(
                "entry:gpu-invalidation",
                (entryApp, _, _) -> entryApp.presenter().invalidateGpu(),
                (entryApp, _, _, fbw, fbh) -> {
                    SessionProjection projection = entryApp.session().projection();
                    SmokeStepRunner.require(
                            projection.activeScreen() == NavigationScreen.ENTRY_MENU,
                            "Post-invalidation expected ENTRY_MENU");
                    SmokeStepRunner.require(
                            entryApp.presenter().gpuInvalidations() == 1L, "Expected 1 GPU invalidation");
                    SmokeStepRunner.require(
                            entryApp.presenter().uploads() == 2L, "Expected texture re-upload after GPU loss");
                    SmokeStepRunner.require(
                            entryApp.presenter().disposals() == 1L,
                            "Expected 1 GPU texture disposal after invalidation");
                    runner.verifyAndCaptureOriginalFrame(entryApp, fbw, fbh, false, null);
                    expectedMenuRevision.set(projection.revision());
                });

        runner.addClick(
                "entry:letterbox-miss",
                (_, lw, _) -> new double[] {lw * 0.5, 4.0},
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, _, _) -> {
                    SessionProjection projection = entryApp.session().projection();
                    SmokeStepRunner.require(
                            projection.revision() == expectedMenuRevision.get()
                                    && projection.activeScreen() == NavigationScreen.ENTRY_MENU,
                            "Letterbox click must not navigate");
                });

        runner.addClick(
                "entry:scene-margin-miss",
                SmokeStepRunner.scenePoint(160, 20),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, _, _) -> {
                    SessionProjection projection = entryApp.session().projection();
                    SmokeStepRunner.require(
                            projection.revision() == expectedMenuRevision.get()
                                    && projection.activeScreen() == NavigationScreen.ENTRY_MENU,
                            "Off-band scene click must not navigate");
                });

        runner.addClick(
                "entry:new-game",
                SmokeStepRunner.scenePoint(160, 62),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            entryApp.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                            "New Game band must navigate to NEW_GAME_SETUP");
                    SmokeStepRunner.require(
                            entryApp.session()
                                    .projection()
                                    .improvementSelections()
                                    .equals(ImprovementSelections.allOn()),
                            "New Game setup must start with all 8 Improvements enabled by default");
                    runner.capturePreCampaignFrame(fbw, fbh, "02-new-game-setup");
                });

        runner.addClick(
                "entry:toggle-station-expansion",
                improvementRowPoint(Improvement.STATION_EXPANSION),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "entry:toggle-trade-routes",
                improvementRowPoint(Improvement.TRADE_ROUTES),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "entry:toggle-autosave", improvementRowPoint(Improvement.AUTOSAVE), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "entry:toggle-keyboard-input",
                improvementRowPoint(Improvement.KEYBOARD_INPUT),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, fbw, fbh) -> {
                    SessionProjection projection = entryApp.session().projection();
                    SmokeStepRunner.require(
                            projection.activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                            "Expected NEW_GAME_SETUP after Improvement toggles");
                    SmokeStepRunner.require(
                            projection
                                    .improvementSelections()
                                    .enabled()
                                    .equals(Set.of(
                                            Improvement.REPEAT_PLACEMENT,
                                            Improvement.EXTENDED_BUILDINGS,
                                            Improvement.STORAGE_ALERTS,
                                            Improvement.UNIVERSITY_COURSES)),
                            "Expected 4 Improvements toggled off from all-on defaults");
                    runner.capturePreCampaignFrame(fbw, fbh, "03-new-game-setup-toggled");
                });
        runner.addClick(
                "entry:retoggle-keyboard-input",
                improvementRowPoint(Improvement.KEYBOARD_INPUT),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, _, _) -> {
                    SessionProjection projection = entryApp.session().projection();
                    SmokeStepRunner.require(
                            projection
                                    .improvementSelections()
                                    .enabled()
                                    .equals(Set.of(
                                            Improvement.REPEAT_PLACEMENT,
                                            Improvement.KEYBOARD_INPUT,
                                            Improvement.EXTENDED_BUILDINGS,
                                            Improvement.STORAGE_ALERTS,
                                            Improvement.UNIVERSITY_COURSES)),
                            "Expected KEYBOARD_INPUT toggled back on");
                });

        runner.addRelease(
                "entry:setup-next-arm",
                newGameSetupButton(DesktopUiLayout.NewGameSetupLayout::nextButton),
                false,
                null);
        runner.addPress(
                "entry:setup-next-press",
                newGameSetupButton(DesktopUiLayout.NewGameSetupLayout::nextButton),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, fbw, fbh) -> {
                    SessionProjection projection = entryApp.session().projection();
                    SmokeStepRunner.require(
                            projection.activeScreen() == NavigationScreen.HERO_SELECTION,
                            "Next must enter HERO_SELECTION");
                    SmokeStepRunner.require(!projection.campaignCreated(), "Hero boundary must never create campaign");
                    runner.verifyAndCaptureOriginalFrame(entryApp, fbw, fbh, false, "04-hero-selection");
                });
        runner.addPress(
                "entry:setup-next-bleed-hold",
                newGameSetupButton(DesktopUiLayout.NewGameSetupLayout::nextButton),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, _, _) -> {
                    SessionProjection projection = entryApp.session().projection();
                    SmokeStepRunner.require(
                            projection.activeScreen() == NavigationScreen.HERO_SELECTION,
                            "Held press must not bleed through HERO_SELECTION");
                    SmokeStepRunner.require(!projection.campaignCreated(), "Held press must never create campaign");
                });
        runner.addRelease(
                "entry:setup-next-release",
                newGameSetupButton(DesktopUiLayout.NewGameSetupLayout::nextButton),
                false,
                null);

        runner.addKeyJustPressed(
                "entry:hero-escape",
                Input.Keys.ESCAPE,
                false,
                (entryApp, _, _, _, _) -> SmokeStepRunner.require(
                        entryApp.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                        "Escape from HERO_SELECTION must return to NEW_GAME_SETUP"));

        runner.addClick(
                "entry:setup-back",
                newGameSetupButton(DesktopUiLayout.NewGameSetupLayout::backButton),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, _, _) -> SmokeStepRunner.require(
                        entryApp.session().projection().activeScreen() == NavigationScreen.ENTRY_MENU,
                        "Back from setup must return to ENTRY_MENU"));

        runner.addRelease("entry:menu-disk-arm", SmokeStepRunner.scenePoint(120, 90), false, null);
        runner.addPress(
                "entry:menu-disk-press",
                SmokeStepRunner.scenePoint(120, 90),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            entryApp.session().projection().activeScreen() == NavigationScreen.ENTRY_DISK,
                            "Disk band must navigate to ENTRY_DISK");
                    runner.verifyAndCaptureOriginalFrame(entryApp, fbw, fbh, true, "05-entry-disk");
                });
        runner.addPress(
                "entry:menu-disk-bleed-hold",
                SmokeStepRunner.scenePoint(120, 90),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            entryApp.session().projection().activeScreen() == NavigationScreen.ENTRY_DISK,
                            "Held press must stay on ENTRY_DISK");
                    SmokeStepRunner.require(
                            entryApp.uiState().diskSelectedSlot() == 1,
                            "Held press must not bleed through to Entry Disk slots");
                });
        runner.addRelease("entry:menu-disk-release", SmokeStepRunner.scenePoint(120, 90), false, null);

        runner.addClick(
                "entry:disk-slot1",
                SmokeStepRunner.scenePoint(120, 66),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, _, _) -> SmokeStepRunner.require(
                        entryApp.uiState().diskSelectedSlot() == 1, "Expected Slot 1 selected"));
        runner.addClick(
                "entry:disk-load-empty",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, _, _) -> {
                    SessionProjection projection = entryApp.session().projection();
                    SmokeStepRunner.require(
                            projection.activeScreen() == NavigationScreen.ENTRY_DISK && !projection.campaignCreated(),
                            "Empty slot load must stay on ENTRY_DISK without creating campaign");
                });

        runner.addRelease("entry:disk-exit-arm", SmokeStepRunner.scenePoint(72, 16), false, null);
        runner.addPress(
                "entry:disk-exit-press",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (entryApp, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            entryApp.session().projection().activeScreen() == NavigationScreen.EXITED,
                            "QUIT must transition to EXITED");
                    completed.set(true);
                });

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeStepRunner.require(completed.get(), "Entry smoke flow did not complete");
        SmokeStepRunner.require(app.presenter().isDisposed(), "Entry presenter was not disposed");
        SmokeStepRunner.require(app.presenter().cachedKey().isEmpty(), "Entry presenter retained a key after disposal");
        SmokeStepRunner.require(app.presenter().gpuInvalidations() == 1L, "Entry expected exact 1 GPU invalidation");
        SmokeStepRunner.require(app.presenter().uploads() == 2L, "Entry expected exact 2 GPU uploads");
        SmokeStepRunner.require(
                app.presenter().disposals() == app.presenter().uploads(), "Entry leaked an uploaded GPU texture");
        SmokeStepRunner.require(
                app.presenter().postBlitBatchCalls() == 0L, "Entry expected zero post-blit batch calls");
        SessionProjection finalProjection = app.session().projection();
        SmokeStepRunner.require(finalProjection.activeScreen() == NavigationScreen.EXITED, "Entry expected EXITED");
        SmokeStepRunner.require(!finalProjection.campaignCreated(), "Entry campaignCreated must stay false");
        System.out.println("ENTRY_DESKTOP_SMOKE_PASS " + runner.summarySuffix());
    }

    private static SmokeStepRunner.CursorLocator mediaBootstrapButton(
            Function<DesktopUiLayout.MediaBootstrapLayout, DesktopUiLayout.UiRect> selector) {
        return (app, lw, lh) -> {
            DesktopUiLayout.UiRect rect = selector.apply(DesktopUiLayout.mediaBootstrap(lw, lh));
            return SmokeStepRunner.logicalPoint(rect.centreX(), rect.centreY()).locate(app, lw, lh);
        };
    }

    private static SmokeStepRunner.CursorLocator newGameSetupButton(
            Function<DesktopUiLayout.NewGameSetupLayout, DesktopUiLayout.UiRect> selector) {
        return (app, lw, lh) -> {
            DesktopUiLayout.UiRect rect = selector.apply(DesktopUiLayout.newGameSetup(lw, lh));
            return SmokeStepRunner.logicalPoint(rect.centreX(), rect.centreY()).locate(app, lw, lh);
        };
    }

    private static SmokeStepRunner.CursorLocator improvementRowPoint(Improvement target) {
        return (app, lw, lh) -> {
            DesktopUiLayout.UiRect rect = DesktopUiLayout.newGameSetup(lw, lh).rows().stream()
                    .filter(row -> row.improvement() == target)
                    .findFirst()
                    .orElseThrow()
                    .rowRect();
            return SmokeStepRunner.logicalPoint(rect.centreX(), rect.centreY()).locate(app, lw, lh);
        };
    }
}
