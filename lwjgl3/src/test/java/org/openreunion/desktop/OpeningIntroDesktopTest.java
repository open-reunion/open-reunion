package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import com.badlogic.gdx.graphics.GL20;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.cutscene.CueTrigger;
import org.openreunion.desktop.cutscene.CutsceneChapter;
import org.openreunion.desktop.cutscene.OpeningIntroController;
import org.openreunion.desktop.cutscene.OpeningTimeline;
import org.openreunion.desktop.cutscene.PaletteSpan;
import org.openreunion.desktop.cutscene.PaletteTransitionKind;
import org.openreunion.desktop.cutscene.RevealEffect;
import org.openreunion.desktop.cutscene.SkipButtonBounds;
import org.openreunion.desktop.cutscene.SkipPromptKind;
import org.openreunion.desktop.cutscene.TimelineEvent;
import org.openreunion.desktop.cutscene.TimelineEvent.PaletteFade;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.FrameRange;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowMode12Slide;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowStill;
import org.openreunion.desktop.cutscene.TimelineEvent.Wait;
import org.openreunion.desktop.cutscene.TimelineEvent.WaitRetraces;
import org.openreunion.desktop.cutscene.VideoMode;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesWriter;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.AdmittedMember;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.asset.CutsceneAnimAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.asset.CutsceneStillAsset;
import org.openreunion.media.asset.IntroMode12StripAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.ui.input.PointerButtons;

class OpeningIntroDesktopTest {
    private static final long TEST_SEED = 0x1A2B3C4DL;

    @Test
    @DisplayName(
            "OpeningTimeline references only assets present in playable-complete while excluding the 8 unused corpus files")
    void scriptAssetPathsMatchPlayableCompleteCatalogue() {
        Set<String> required = OpeningTimeline.standard().requiredAssetPaths();
        assertThat(required).isNotEmpty();
        for (String path : required) {
            assertThat(MediaManifestLoader.loadDefault().findMember(path))
                    .as("Missing script asset in playable-complete: %s", path)
                    .isPresent();
        }
        for (String unused : Set.of(
                "CREDITS/ANIM28.ANI",
                "CREDITS/CHARMED.PIC",
                "CREDITS/GRANDSLA.PIC",
                "CREDITS/STEAL3.MOD",
                "INTRO/PAL13.PIC",
                "INTRO/PAL14.PIC",
                "INTRO/PAL21.PIC",
                "INTRO/PLANET2.PIC")) {
            assertThat(required).doesNotContain(unused);
        }
    }

    @Test
    @DisplayName(
            "First launch with introSeen=false auto-plays CREDITS/INTRO and persists introSeen=true, untrusted files remain unoverwritten, and second launch boots straight to ENTRY_MENU")
    void firstLaunchAutoPlayPersistsIntroSeenAndSkipsOnSubsequentLaunch(@TempDir Path tempDir) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = PreferencesPersistence.forFile(prefFile);
        ApplicationPreferences initialPrefs = ApplicationPreferences.defaults()
                .withMediaDirectory(floppyDir)
                .withWindow(new WindowPreferences(1250, 875, false, WindowPreferences.DEFAULT_SCALING_MODE));
        store.save(initialPrefs);
        assertThat(store.load().introSeen()).isFalse();

        Path savesDir = tempDir.resolve("saves");
        PlaySession session1 = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                store.load(),
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(savesDir),
                () -> TEST_SEED);
        var app1 = DesktopApplication.builder(session1, store.load(), store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .autoPlayIntroOnFirstLaunch(true)
                .audioDeviceFactory(noOpDeviceFactory())
                .build();
        try {
            assertThat(app1.isOpeningIntroActive()).isTrue();
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("CREDITS/STEAL2.MOD");
            assertThat(app1.rememberedPreferencesForTesting().introSeen()).isTrue();
            assertThat(store.load().introSeen()).isTrue();
            assertThat(Files.readString(prefFile, StandardCharsets.UTF_8))
                    .contains("\"schemaVersion\" : 1")
                    .contains("\"introSeen\" : true");
        } finally {
            app1.dispose();
        }

        // Second cold launch loads introSeen=true and goes directly to ENTRY_MENU with CHOISE music.
        ApplicationPreferences secondPrefs = store.load();
        assertThat(secondPrefs.introSeen()).isTrue();
        PlaySession session2 = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                secondPrefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(savesDir),
                () -> TEST_SEED);
        var app2 = DesktopApplication.builder(session2, secondPrefs, store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .autoPlayIntroOnFirstLaunch(true)
                .audioDeviceFactory(noOpDeviceFactory())
                .build();
        try {
            assertThat(app2.isOpeningIntroActive()).isFalse();
            assertThat(session2.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(app2.audioController().activeMusicPath()).isEqualTo("ANIM/CHOISE.SPD");
        } finally {
            app2.dispose();
        }

        // Untrusted existing preferences file is never overwritten on auto-play.
        Path untrustedFile = tempDir.resolve("config/untrusted-prefs.json");
        Files.createDirectories(untrustedFile.getParent());
        String sentinel = "{ unreadable-corrupt-prefs }";
        Files.writeString(untrustedFile, sentinel, StandardCharsets.UTF_8);
        var untrustedStore = PreferencesPersistence.forFile(untrustedFile);
        PlaySession session3 = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                initialPrefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(savesDir),
                () -> TEST_SEED);
        var app3 = DesktopApplication.builder(session3, initialPrefs, untrustedStore)
                .preferencesWriter(PreferencesWriter.preservedReadOnly(untrustedFile.getParent()))
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .autoPlayIntroOnFirstLaunch(true)
                .audioDeviceFactory(noOpDeviceFactory())
                .build();
        try {
            assertThat(app3.isOpeningIntroActive()).isTrue();
            assertThat(Files.readString(untrustedFile, StandardCharsets.UTF_8)).isEqualTo(sentinel);
        } finally {
            app3.dispose();
        }
    }

    @Test
    @DisplayName(
            "Entry menu renders subtle metallic REPLAY INTRO inside bottom-right corner using OPTIONS palette indices, brightens on hover/focus, and launches intro on click or keyboard")
    void entryMenuReplayButtonRendersHighlightedAndLaunchesIntro(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withMediaDirectory(floppyDir)
                .withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true))
                .withIntroSeen(true);
        var store = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        store.save(prefs);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> TEST_SEED);
        var app = DesktopApplication.builder(session, prefs, store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory(noOpDeviceFactory())
                .build();
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedPicture optionsPic = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.OPTIONS);
            var optionsDac = new VgaDac();
            optionsDac.loadFullScreenPalette(optionsPic);

            // Baseline idle Entry Menu frame: corner pixels preserved black, REPLAY INTRO pixels use 0x21..0x3E only.
            app.renderCpuFrameForTesting();
            byte[] idlePixels = app.presenter().canvas().pixelsCopy();
            assertThat(idlePixels[0]).isZero();
            assertThat(idlePixels[(10 * IndexedCanvas.WIDTH) + 10]).isZero();
            assertThat(idlePixels[(199 * IndexedCanvas.WIDTH) + 319]).isZero();
            for (int slot = 0x21; slot <= 0x3E; slot++) {
                assertThat(app.presenter().dac().packedRgb24(slot)).isEqualTo(optionsDac.packedRgb24(slot));
            }
            int nonZeroRest = 0;
            for (int y = 182; y <= 193; y++) {
                for (int x = 236; x <= 311; x++) {
                    int idx = idlePixels[(y * IndexedCanvas.WIDTH) + x] & 0xFF;
                    if (idx != 0) {
                        assertThat(idx).isBetween(0x21, 0x3E);
                        nonZeroRest++;
                    }
                }
            }
            assertThat(nonZeroRest).isGreaterThan(80);
            int letterRestIdx = idlePixels[(185 * IndexedCanvas.WIDTH) + 240] & 0xFF;
            assertThat(letterRestIdx).isEqualTo(0x2F);

            // Tab 4 times to focus target (274, 187) -> REPLAY INTRO brightens without moving physical cursor.
            for (int i = 0; i < 4; i++) {
                app.processKeyDown(Input.Keys.TAB, false);
            }
            assertThat(app.uiState().pointerSceneX()).isEqualTo(274);
            assertThat(app.uiState().pointerSceneY()).isEqualTo(187);
            app.renderCpuFrameForTesting();
            byte[] focusPixels = app.presenter().canvas().pixelsCopy();
            int letterFocusIdx = focusPixels[(185 * IndexedCanvas.WIDTH) + 240] & 0xFF;
            assertThat(letterFocusIdx).isEqualTo(0x25);
            assertThat(app.presenter().dac().luma(letterFocusIdx))
                    .isGreaterThan(app.presenter().dac().luma(letterRestIdx));

            // Pressing Enter on 4th keyboard focus target starts opening intro!
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(app.isOpeningIntroActive()).isTrue();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("CREDITS/STEAL2.MOD");

            // Skip via Esc and complete 400 ms fadeout -> returns to ENTRY_MENU, then test pointer click launch.
            app.processKeyDown(Input.Keys.ESCAPE, false);
            for (int i = 0; i < 30 && app.isOpeningIntroActive(); i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isFalse();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/CHOISE.SPD");

            var vp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(274.5, 187.5);
            app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1000, 700);
            assertThat(app.isOpeningIntroActive()).isTrue();
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Opening intro fades SKIP CREDITS/SKIP INTRO in over 400 ms, auto-hides after 2.5 s (pausing on hover), switches chapters on SKIP CREDITS, and skips straight to ENTRY_MENU on SKIP INTRO or Esc")
    void promptFadeAutoHideHoverPauseAndSkipFadeoutUx(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs =
                ApplicationPreferences.defaults().withMediaDirectory(floppyDir).withIntroSeen(true);
        var store = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        store.save(prefs);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> TEST_SEED);
        var app = DesktopApplication.builder(session, prefs, store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory(noOpDeviceFactory())
                .build();
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            SkipButtonBounds creditsBox1x = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_CREDITS);
            SkipButtonBounds introBox1x = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_INTRO);
            assertThat(creditsBox1x.maxX()).isEqualTo(introBox1x.maxX());
            assertThat(creditsBox1x.minX()).isLessThan(introBox1x.minX());

            assertThat(app.startOpeningIntro()).isTrue();
            OpeningIntroController intro = app.openingIntroForTesting();
            assertThat(intro.isInIntroPhaseForTesting()).isFalse();
            assertThat(intro.activePromptKind()).isEqualTo(SkipPromptKind.SKIP_CREDITS);

            // 400 ms fade-in (~24 ticks at 60 Hz).
            assertThat(intro.promptAlphaForTesting()).isZero();
            for (int t = 0; t < 12; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isBetween(0.45, 0.55);
            for (int t = 0; t < 15; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isEqualTo(1.0);

            // Non-Esc keys are ignored.
            for (int key : new int[] {Input.Keys.SPACE, Input.Keys.ENTER, Input.Keys.TAB, Input.Keys.RIGHT}) {
                app.processKeyDown(key, false);
                assertThat(intro.isSkipFadeoutActiveForTesting()).isFalse();
                assertThat(app.isOpeningIntroActive()).isTrue();
            }

            // Initial 3.0 s hold + 400 ms fade-out -> prompt reaches 0.0.
            for (int t = 0; t < 170; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isGreaterThan(0.0);
            for (int t = 0; t < 50; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isZero();

            // Click outside SKIP CREDITS while hidden reveals prompt without skipping.
            var centrePt = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(160.5, 100.5);
            app.processPointerObservation(0, centrePt.x(), centrePt.y(), 1000, 700);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, centrePt.x(), centrePt.y(), 1000, 700);
            app.processPointerObservation(0, centrePt.x(), centrePt.y(), 1000, 700);
            for (int t = 0; t < 25; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isEqualTo(1.0);
            assertThat(intro.isSkipFadeoutActiveForTesting()).isFalse();

            // Hover over SKIP CREDITS (including leftmost region beyond SKIP INTRO bounds) pauses auto-hide (> 3.0 s).
            var skipCreditsPt = OriginalCanvasPresenter.logicalViewport(1000, 700)
                    .sceneToViewport(creditsBox1x.minX() + 3.0, creditsBox1x.minY() + 3.0);
            app.processPointerObservation(0, skipCreditsPt.x(), skipCreditsPt.y(), 1000, 700);
            assertThat(intro.isHoveringSkipButtonForTesting()).isTrue();
            for (int t = 0; t < 200; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isEqualTo(1.0);

            // Render frame with prompt+cursor visible -> Option A overlay present on top-right with 0 post-blit calls.
            app.renderCpuFrameForTesting();
            assertThat(app.presenter().postBlitBatchCalls()).isZero();

            // Move outside SKIP CREDITS -> auto-hides after 2.5 s + 400 ms fade-out.
            app.processPointerObservation(0, centrePt.x(), centrePt.y(), 1000, 700);
            assertThat(intro.isHoveringSkipButtonForTesting()).isFalse();
            for (int t = 0; t < 180; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isZero();

            // Reveal via movement into SKIP CREDITS with held button -> disarms until release, then click -> TO_INTRO.
            app.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, skipCreditsPt.x(), skipCreditsPt.y(), 1000, 700);
            assertThat(intro.isSkipFadeoutActiveForTesting()).isFalse();
            for (int t = 0; t < 25; t++) {
                app.stepAnimationFrameForTesting();
            }
            app.processPointerObservation(0, skipCreditsPt.x(), skipCreditsPt.y(), 1000, 700);
            app.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, skipCreditsPt.x(), skipCreditsPt.y(), 1000, 700);
            assertThat(intro.isSkipFadeoutActiveForTesting()).isTrue();
            assertThat(intro.isSkippingToIntroForTesting()).isTrue();
            assertThat(intro.promptAlphaForTesting()).isZero();

            // Mid-fadeout (~200 ms): DAC dimmed roughly in half and cutscene audio fade gain near 0.5.
            for (int t = 0; t < 12; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.audioController().cutsceneFadeGainForTesting()).isBetween(0.40f, 0.60f);

            // Keep button held across transition to INTRO -> reaches INTRO1.MOD without accidentally clicking SKIP
            // INTRO.
            for (int t = 0; t < 15; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isTrue();
            assertThat(intro.isInIntroPhaseForTesting()).isTrue();
            assertThat(intro.activePromptKind()).isEqualTo(SkipPromptKind.SKIP_INTRO);
            assertThat(intro.isSkipFadeoutActiveForTesting()).isFalse();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("INTRO/INTRO1.MOD");
            assertThat(app.audioController().cutsceneFadeGainForTesting()).isEqualTo(1.0f);

            // Fade SKIP INTRO back in over 400 ms while pointer stays held over SKIP INTRO (must not skip until
            // release).
            var skipIntroPt = OriginalCanvasPresenter.logicalViewport(1000, 700)
                    .sceneToViewport(
                            (introBox1x.minX() + introBox1x.maxX()) * 0.5,
                            (introBox1x.minY() + introBox1x.maxY()) * 0.5);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, skipIntroPt.x(), skipIntroPt.y(), 1000, 700);
            for (int t = 0; t < 26; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isEqualTo(1.0);
            assertThat(intro.isSkipFadeoutActiveForTesting()).isFalse();

            // Release and click SKIP INTRO -> 400 ms combined fadeout -> exits to ENTRY_MENU + CHOISE music.
            app.processPointerObservation(0, skipIntroPt.x(), skipIntroPt.y(), 1000, 700);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, skipIntroPt.x(), skipIntroPt.y(), 1000, 700);
            assertThat(intro.isSkipFadeoutActiveForTesting()).isTrue();
            assertThat(intro.isSkippingToIntroForTesting()).isFalse();
            for (int t = 0; t < 12; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.audioController().cutsceneFadeGainForTesting()).isBetween(0.40f, 0.60f);
            for (int t = 0; t < 15; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isFalse();
            assertThat(app.session().projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/CHOISE.SPD");
            assertThat(app.audioController().cutsceneFadeGainForTesting()).isEqualTo(1.0f);

            // Single Esc during CREDITS skips straight to ENTRY_MENU without entering INTRO.
            assertThat(app.startOpeningIntro()).isTrue();
            assertThat(intro.isInIntroPhaseForTesting()).isFalse();
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(intro.isSkipFadeoutActiveForTesting()).isTrue();
            assertThat(intro.isSkippingToIntroForTesting()).isFalse();
            for (int t = 0; t < 26; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isFalse();
            assertThat(intro.isInIntroPhaseForTesting()).isFalse();
            assertThat(app.session().projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/CHOISE.SPD");

            // Esc pressed mid-flight during SKIP CREDITS fadeout promotes directly to ENTRY_MENU within the same 400
            // ms.
            assertThat(app.startOpeningIntro()).isTrue();
            for (int t = 0; t < 26; t++) {
                app.stepAnimationFrameForTesting();
            }
            app.processPointerObservation(0, skipCreditsPt.x(), skipCreditsPt.y(), 1000, 700);
            app.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, skipCreditsPt.x(), skipCreditsPt.y(), 1000, 700);
            assertThat(intro.isSkippingToIntroForTesting()).isTrue();
            for (int t = 0; t < 12; t++) {
                app.stepAnimationFrameForTesting();
            }
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(intro.isSkipFadeoutActiveForTesting()).isTrue();
            assertThat(intro.isSkippingToIntroForTesting()).isFalse();
            for (int t = 0; t < 15; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isFalse();
            assertThat(intro.isInIntroPhaseForTesting()).isFalse();
            assertThat(app.session().projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/CHOISE.SPD");

            // Clicking REPLAY INTRO after exiting resets phase cleanly back to CREDITS (SKIP CREDITS).
            var replayPt = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(274.5, 187.5);
            app.processPointerObservation(0, replayPt.x(), replayPt.y(), 1000, 700);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, replayPt.x(), replayPt.y(), 1000, 700);
            assertThat(app.isOpeningIntroActive()).isTrue();
            assertThat(intro.isInIntroPhaseForTesting()).isFalse();
            assertThat(intro.activePromptKind()).isEqualTo(SkipPromptKind.SKIP_CREDITS);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("CREDITS/STEAL2.MOD");
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Opening intro advances through real Floppy/CD Mode 13h CREDITS -> Mode 12h 640x480 slides -> Mode 13h ANIM4 and renders narrow INTROP/19X5.PIC strips")
    void advancesThroughMode13Mode12AndBackAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs =
                ApplicationPreferences.defaults().withMediaDirectory(mediaDir).withIntroSeen(true);
        var store = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        store.save(prefs);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> TEST_SEED);
        var app = DesktopApplication.builder(session, prefs, store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory(disabledAudioDeviceFactory())
                .build();
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            assertThat(app.startOpeningIntro()).isTrue();
            OpeningIntroController intro = app.openingIntroForTesting();

            // Verify Mode 13h ANIM3 active frame rendering.
            for (int f = 0; f < 30; f++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(app.presenter().activeWidth()).isEqualTo(IndexedCanvas.WIDTH);
            assertThat(app.presenter().activeHeight()).isEqualTo(IndexedCanvas.HEIGHT);

            // Advance until CREDITS transitions to Mode 12h (CREDITS/A1..5.PIC).
            for (int f = 0; f < 4500 && !intro.isMode12(); f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.isMode12()).isTrue();
            for (int f = 0; f < 250; f++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(app.presenter().activeWidth()).isEqualTo(Mode12Canvas.WIDTH);
            assertThat(app.presenter().activeHeight()).isEqualTo(Mode12Canvas.HEIGHT);
            assertThat(app.presenter().postBlitBatchCalls()).isZero();
            assertThat(countNonBlackRgbaPixels(app.presenter().rgbaBytesCopy())).isGreaterThan(5_000);

            // Advance past CREDITS/A1..5.PIC into ANIM4 strip (returns cleanly to Mode 13h).
            for (int f = 0; f < 2500 && intro.isMode12(); f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.isMode12()).isFalse();
            app.renderCpuFrameForTesting();
            assertThat(app.presenter().activeWidth()).isEqualTo(IndexedCanvas.WIDTH);

            // Verify 636x80 strip INTROP/19X5.PIC zeroes columns 636..639 on Mode12Canvas.
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            var m12 = new Mode12Canvas();
            IndexedPicture narrow = app.mediaRoles().readIndexedPicture(admitted, IntroMode12StripAsset.of("19", 5));
            m12.blitStrip(400, 80, narrow);
            for (int col = 636; col < Mode12Canvas.WIDTH; col++) {
                assertThat(m12.pixelAt(col, 400)).isZero();
            }

            // Clicking 2x SKIP CREDITS during Mode 12h (640x480) transitions back to 320x200 Mode 13h INTRO.
            assertThat(app.startOpeningIntro()).isTrue();
            for (int f = 0; f < 4500 && !intro.isMode12(); f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.isMode12()).isTrue();
            SkipButtonBounds skipCredits2x = SkipButtonBounds.forPrompt(true, SkipPromptKind.SKIP_CREDITS);
            var skipCredits2xPt = OriginalCanvasPresenter.logicalViewport(
                            Mode12Canvas.WIDTH, Mode12Canvas.HEIGHT, 1000, 700)
                    .sceneToViewport(
                            (skipCredits2x.minX() + skipCredits2x.maxX()) * 0.5,
                            (skipCredits2x.minY() + skipCredits2x.maxY()) * 0.5);
            app.processPointerObservation(0, skipCredits2xPt.x(), skipCredits2xPt.y(), 1000, 700);
            for (int t = 0; t < 26; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isEqualTo(1.0);
            app.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, skipCredits2xPt.x(), skipCredits2xPt.y(), 1000, 700);
            assertThat(intro.isSkippingToIntroForTesting()).isTrue();
            for (int t = 0; t < 27; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isTrue();
            assertThat(intro.isInIntroPhaseForTesting()).isTrue();
            assertThat(intro.isMode12()).isFalse();
            assertThat(intro.activePromptKind()).isEqualTo(SkipPromptKind.SKIP_INTRO);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("INTRO/INTRO1.MOD");
            for (int f = 0; f < 40; f++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(app.presenter().activeWidth()).isEqualTo(IndexedCanvas.WIDTH);
            assertThat(app.presenter().activeHeight()).isEqualTo(IndexedCanvas.HEIGHT);
            assertThat(app.presenter().postBlitBatchCalls()).isZero();
            assertThat(countNonBlackRgbaPixels(app.presenter().rgbaBytesCopy())).isGreaterThan(500);
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName("Missing or corrupt intro asset during playback triggers recovery to MEDIA_BOOTSTRAP")
    void corruptIntroAssetRecoversToMediaBootstrap(@TempDir Path tempDir) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        MediaAdmissionResult result = MediaAdmission.admit(floppyDir, MediaManifestLoader.loadDefault());
        AdmittedMediaSet sourceSet = ((MediaAdmissionResult.Admitted) result).mediaSet();
        Path copyRoot = tempDir.resolve("media-copy");
        for (AdmittedMember member : sourceSet.membersByCanonicalPath().values()) {
            Path target = copyRoot.resolve(member.canonicalRelativePath());
            Files.createDirectories(target.getParent());
            Files.write(target, MediaAdmission.readVerifiedBytes(sourceSet, member));
        }

        byte[] originalGamebyBytes = Files.readAllBytes(copyRoot.resolve("CREDITS/GAMEBY.PIC"));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        // 1. Recipe missing CREDITS/GAMEBY.PIC catches MediaVerificationException immediately on startOpeningIntro().
        var missingGamebyRecipe = MediaManifestLoader.loadDefault().without(CutsceneStillAsset.CREDITS_GAMEBY);
        ApplicationPreferences missingPrefs =
                ApplicationPreferences.defaults().withMediaDirectory(copyRoot).withIntroSeen(true);
        var missingStore = PreferencesPersistence.forFile(tempDir.resolve("missing-config/preferences.json"));
        missingStore.save(missingPrefs);
        PlaySession missingSession = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                missingPrefs,
                missingGamebyRecipe,
                TEST_SEED + 1L,
                new FileSaveStorage(tempDir.resolve("missing-saves")),
                () -> TEST_SEED + 1L);
        var missingApp = DesktopApplication.builder(missingSession, missingPrefs, missingStore)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory(disabledAudioDeviceFactory())
                .build();
        try {
            assertThat(missingApp.startOpeningIntro()).isFalse();
            assertThat(missingApp.isOpeningIntroActive()).isFalse();
            assertThat(missingSession.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            assertThat(missingSession.projection().mediaState())
                    .isInstanceOfSatisfying(MediaStateProjection.Rejected.class, rejected -> {
                        assertThat(rejected.rejection().reason())
                                .isEqualTo(MediaRejectionReason.MISSING_REQUIRED_MEMBER);
                        assertThat(rejected.rejection().relativePath()).isEqualTo("CREDITS/GAMEBY.PIC");
                    });
        } finally {
            missingApp.dispose();
        }

        // 2. Full playable-complete: retained snapshot insulates active intro when disk copy is corrupted, then
        // runtime verification failure stops playback cleanly -> MEDIA_BOOTSTRAP -> failed RetryMedia -> restored
        // RetryMedia resumes ENTRY_MENU cleanly.
        ApplicationPreferences prefs =
                ApplicationPreferences.defaults().withMediaDirectory(copyRoot).withIntroSeen(true);
        var store = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        store.save(prefs);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> TEST_SEED);
        var app = DesktopApplication.builder(session, prefs, store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory(disabledAudioDeviceFactory())
                .build();
        try {
            assertThat(app.startOpeningIntro()).isTrue();
            for (int f = 0; f < 25; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isTrue();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("CREDITS/STEAL2.MOD");

            Files.write(copyRoot.resolve("CREDITS/GAMEBY.PIC"), new byte[] {1, 2, 3});
            for (int f = 0; f < 5; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isTrue();

            AdmittedMediaSet admittedCopy = session.admittedMediaSet().orElseThrow();
            AdmittedMember gamebyMember =
                    admittedCopy.findMember("CREDITS/GAMEBY.PIC").orElseThrow();
            app.handleRuntimeMediaFailure(
                    admittedCopy,
                    new MediaVerificationException(new MediaRejection(
                            MediaRejectionReason.MEMBER_FORMAT_INVALID,
                            gamebyMember.role(),
                            gamebyMember.canonicalRelativePath(),
                            admittedCopy.recipeId(),
                            admittedCopy.recipeRevision(),
                            "Simulated mid-intro corrupt CREDITS/GAMEBY.PIC")));
            assertThat(app.isOpeningIntroActive()).isFalse();
            assertThat(app.audioController().isPlayingMusic()).isFalse();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            assertThat(session.projection().mediaState())
                    .isInstanceOfSatisfying(MediaStateProjection.Rejected.class, rejected -> {
                        assertThat(rejected.rejection().reason()).isEqualTo(MediaRejectionReason.MEMBER_FORMAT_INVALID);
                        assertThat(rejected.rejection().relativePath()).isEqualTo("CREDITS/GAMEBY.PIC");
                    });

            CommandOutcome rejectedRetry = app.dispatchFromUi(new GameCommand.RetryMedia());
            assertThat(rejectedRetry.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(rejectedRetry.reason()).isEqualTo(RejectionReason.MEDIA_REJECTED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);

            Files.write(copyRoot.resolve("CREDITS/GAMEBY.PIC"), originalGamebyBytes);
            CommandOutcome recoveredRetry = app.dispatchFromUi(new GameCommand.RetryMedia());
            assertThat(recoveredRetry.status()).isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(app.startOpeningIntro()).isTrue();
            assertThat(app.isOpeningIntroActive()).isTrue();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Natural uninterrupted CREDITS -> INTRO crossing switches to SKIP_INTRO, recomputes hover bounds, and preserves hidden prompt state")
    void naturalCreditsToIntroBoundarySwitchesPromptAndHoverCleanly(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs =
                ApplicationPreferences.defaults().withMediaDirectory(floppyDir).withIntroSeen(true);
        var store = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        store.save(prefs);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> TEST_SEED);
        var app = DesktopApplication.builder(session, prefs, store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory(disabledAudioDeviceFactory())
                .build();
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            SkipButtonBounds creditsBox1x = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_CREDITS);
            SkipButtonBounds introBox1x = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_INTRO);

            // 1. Place pointer inside leftmost 12 px covered by SKIP CREDITS but outside SKIP INTRO, wait past Mode
            // 12h back to Mode 13h, then cross naturally into INTRO and verify hover flips true -> false cleanly.
            assertThat(app.startOpeningIntro()).isTrue();
            OpeningIntroController intro = app.openingIntroForTesting();
            for (int f = 0; f < 4500 && !intro.isMode12(); f++) {
                app.stepAnimationFrameForTesting();
            }
            for (int f = 0; f < 2500 && intro.isMode12(); f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.isMode12()).isFalse();
            assertThat(intro.isInIntroPhaseForTesting()).isFalse();

            int edgeX = creditsBox1x.minX() + 2;
            assertThat(edgeX).isLessThan(introBox1x.minX());
            var creditsOnlyEdgePt = OriginalCanvasPresenter.logicalViewport(1000, 700)
                    .sceneToViewport(edgeX + 0.5, creditsBox1x.minY() + 3.0);
            app.processPointerObservation(0, creditsOnlyEdgePt.x(), creditsOnlyEdgePt.y(), 1000, 700);
            assertThat(intro.isHoveringSkipButtonForTesting()).isTrue();

            for (int f = 0; f < 25_000 && !intro.isInIntroPhaseForTesting(); f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isTrue();
            assertThat(intro.isInIntroPhaseForTesting()).isTrue();
            assertThat(intro.activePromptKind()).isEqualTo(SkipPromptKind.SKIP_INTRO);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("INTRO/INTRO1.MOD");
            assertThat(intro.isHoveringSkipButtonForTesting()).isFalse();

            // 2. Restart cleanly, move pointer outside skip pill until auto-hidden, then cross naturally -> stays
            // hidden (promptAlpha == 0.0).
            assertThat(app.startOpeningIntro()).isTrue();
            var centrePt = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(160.5, 100.5);
            app.processPointerObservation(0, centrePt.x(), centrePt.y(), 1000, 700);
            for (int f = 0; f < 25_000 && !intro.isInIntroPhaseForTesting(); f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.isInIntroPhaseForTesting()).isTrue();
            assertThat(intro.activePromptKind()).isEqualTo(SkipPromptKind.SKIP_INTRO);
            assertThat(intro.promptAlphaForTesting()).isZero();
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "INTROP/17X fades in at INTRO5 order 4 row 15 in sync with S19 narration, flashes pure white on order 6 row 1 impact, restores exact 16-colour DAC, and supports Esc mid-flash")
    void intro17XSyncsWithNarrationAndPreservesBeatSyncedWhiteFlash(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        // 1. Verify exact declarative INTRO5 chapter cues around 16X -> 17X -> white flash -> 18X.
        CutsceneChapter intro5 =
                OpeningTimeline.standard().findChapter("INTRO5").orElseThrow();
        assertThat(intro5.initialMode()).isEqualTo(VideoMode.MODE_12H);
        assertThat(intro5.musicTrack()).isEqualTo(CutsceneMusicAsset.INTRO_5);
        List<TimelineEvent> intro5Events = intro5.events();
        assertThat(intro5Events.get(0))
                .isEqualTo(new ShowMode12Slide(
                        "INTROP",
                        "16X",
                        CueTrigger.IMMEDIATE,
                        0,
                        CueTrigger.at(1, 32),
                        RevealEffect.fadeFromBlack(100)));
        assertThat(intro5Events.get(1))
                .isEqualTo(new ShowMode12Slide(
                        "INTROP",
                        "17X",
                        CueTrigger.at(4, 1),
                        70,
                        CueTrigger.at(4, 15),
                        RevealEffect.fadeFromBlack(50)));
        assertThat(intro5Events.get(2)).isEqualTo(new Wait(CueTrigger.at(6, 1)));
        assertThat(intro5Events.get(3))
                .isEqualTo(
                        new PaletteFade(PaletteTransitionKind.TO_HALF_WHITE, 5, PaletteSpan.ALL, CueTrigger.IMMEDIATE));
        assertThat(intro5Events.get(4))
                .isEqualTo(new PaletteFade(
                        PaletteTransitionKind.WHITE_TO_PALETTE, 10, PaletteSpan.ALL, CueTrigger.IMMEDIATE));
        assertThat(intro5Events.get(5))
                .isEqualTo(new ShowMode12Slide(
                        "INTROP",
                        "18X",
                        CueTrigger.at(7, 32),
                        70,
                        CueTrigger.at(8, 1),
                        RevealEffect.fadeFromBlack(70)));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs =
                ApplicationPreferences.defaults().withMediaDirectory(floppyDir).withIntroSeen(true);
        var store = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        store.save(prefs);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> TEST_SEED);
        var app = DesktopApplication.builder(session, prefs, store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory(disabledAudioDeviceFactory())
                .build();
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            assertThat(app.startOpeningIntro()).isTrue();
            OpeningIntroController intro = app.openingIntroForTesting();
            VgaDac dac = app.presenter().dac();

            // 2. Jump directly to INTRO5 chapter (Mode 12h + INTRO/INTRO5.MOD) and verify 16X full brightness at (2,
            // 10).
            intro.jumpToChapterForTesting("INTRO5");
            assertThat(intro.isInIntroPhaseForTesting()).isTrue();
            assertThat(intro.isMode12()).isTrue();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("INTRO/INTRO5.MOD");

            assertThat(stepUntilCutscenePos(app, 2, 10, 1500)).isTrue();
            app.renderCpuFrameForTesting();
            byte[] rgba16X = app.presenter().rgbaBytesCopy();
            assertThat(dac.sixBitChannel(0, 0)).isEqualTo(4);
            assertThat(dac.sixBitChannel(1, 0)).isEqualTo(63);
            assertThat(dac.sixBitChannel(0x14, 0)).isEqualTo(43);
            assertThat(dac.sixBitChannel(0x38, 0)).isEqualTo(35);

            // 3. 16X fades out at (4, 1) cleanly; verify fading brightness by (4, 5).
            assertThat(stepUntilCutscenePos(app, 4, 5, 1500)).isTrue();
            assertThat(dac.sixBitChannel(1, 0)).isBetween(1, 62);

            // 4. By (4, 22) when S19 narration starts (27.70 s), 17X is live on screen and completes full fade-in.
            assertThat(stepUntilCutscenePos(app, 4, 22, 600)).isTrue();
            assertThat(dac.sixBitChannel(0, 0)).isEqualTo(7);
            assertThat(dac.sixBitChannel(1, 0)).isGreaterThanOrEqualTo(60);
            for (int f = 0; f < 3; f++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            byte[] rgba17X = app.presenter().rgbaBytesCopy();
            assertThat(app.presenter().activeWidth()).isEqualTo(Mode12Canvas.WIDTH);
            assertThat(app.presenter().activeHeight()).isEqualTo(Mode12Canvas.HEIGHT);
            assertThat(app.presenter().postBlitBatchCalls()).isZero();
            assertThat(Arrays.equals(rgba16X, rgba17X)).isFalse();
            assertThat(dac.sixBitChannel(0, 0)).isEqualTo(7);
            assertThat(dac.sixBitChannel(1, 0)).isEqualTo(63);
            assertThat(dac.sixBitChannel(0x14, 0)).isEqualTo(44);
            assertThat(dac.sixBitChannel(0x38, 0)).isEqualTo(36);
            assertThat(dac.sixBitChannel(0x3F, 0)).isEqualTo(9);
            assertThat(dac.sixBitChannel(255, 0)).isZero();

            // 5. Across (4, 23)..(5, 64), 17X stays steady at baseline without premature white flash.
            int guardOrder5 = 0;
            while (app.audioController().cutsceneMusicPosition().order() < 6 && guardOrder5++ < 1000) {
                if (app.audioController().cutsceneMusicPosition().row() <= 60) {
                    assertThat(dac.sixBitChannel(0, 0)).isEqualTo(7);
                    assertThat(dac.sixBitChannel(0x38, 0)).isEqualTo(36);
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.audioController().cutsceneMusicPosition().order()).isEqualTo(6);

            // 6. Musical impact at (6, 1) triggers TO_HALF_WHITE -> full-white WHITE_TO_PALETTE flash -> bit-exact
            // restore.
            boolean sawHalfWhiteRamp = false;
            int peakSlot0 = dac.sixBitChannel(0, 0);
            int peakSlot255 = dac.sixBitChannel(255, 0);
            for (int f = 0; f < 30; f++) {
                int s0 = dac.sixBitChannel(0, 0);
                int s255 = dac.sixBitChannel(255, 0);
                if (s0 > 7 && s0 <= 35 && s255 > 0 && s255 <= 32) {
                    sawHalfWhiteRamp = true;
                }
                peakSlot0 = Math.max(peakSlot0, s0);
                peakSlot255 = Math.max(peakSlot255, s255);
                if (s0 > 50) {
                    app.renderCpuFrameForTesting();
                    assertThat(app.presenter().postBlitBatchCalls()).isZero();
                    assertThat(Arrays.equals(rgba17X, app.presenter().rgbaBytesCopy()))
                            .isFalse();
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(sawHalfWhiteRamp).isTrue();
            assertThat(peakSlot0).isGreaterThanOrEqualTo(55);
            assertThat(peakSlot255).isGreaterThanOrEqualTo(55);
            for (int c = 0; c < 16; c++) {
                int slot = Mode12Canvas.mappedDacSlot(c);
                assertThat(dac.sixBitChannel(slot, 0)).isEqualTo(dac.sixBitChannel(slot, 1));
            }
            assertThat(dac.sixBitChannel(0, 0)).isEqualTo(7);
            assertThat(dac.sixBitChannel(1, 0)).isEqualTo(63);
            assertThat(dac.sixBitChannel(0x14, 0)).isEqualTo(44);
            assertThat(dac.sixBitChannel(0x38, 0)).isEqualTo(36);
            assertThat(dac.sixBitChannel(0x3F, 0)).isEqualTo(9);
            assertThat(dac.sixBitChannel(255, 0)).isZero();

            // 7. 18X fades out 17X cleanly at (7, 32) and presents 18X at (8, 1).
            assertThat(stepUntilCutscenePos(app, 8, 20, 1500)).isTrue();
            assertThat(dac.sixBitChannel(0, 0)).isEqualTo(8);
            assertThat(dac.sixBitChannel(0x38, 0)).isEqualTo(37);
            assertThat(dac.sixBitChannel(0x3F, 0)).isEqualTo(11);

            // 8. Red-team interruption checks: SKIP INTRO click during dark gap (4, 12), Esc mid-(6, 1)-flash, and
            // replayability afterwards.
            intro.jumpToChapterForTesting("INTRO5");
            assertThat(stepUntilCutscenePos(app, 4, 12, 2000)).isTrue();
            SkipButtonBounds skip12 = SkipButtonBounds.forPrompt(true, SkipPromptKind.SKIP_INTRO);
            var skip12Pt = OriginalCanvasPresenter.logicalViewport(Mode12Canvas.WIDTH, Mode12Canvas.HEIGHT, 1000, 700)
                    .sceneToViewport((skip12.minX() + skip12.maxX()) / 2.0, (skip12.minY() + skip12.maxY()) / 2.0);
            app.processPointerObservation(0, skip12Pt.x(), skip12Pt.y(), 1000, 700);
            app.stepAnimationFrameForTesting();
            assertThat(intro.promptAlphaForTesting()).isGreaterThan(0.0);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, skip12Pt.x(), skip12Pt.y(), 1000, 700);
            assertThat(intro.isSkipFadeoutActiveForTesting()).isTrue();
            for (int f = 0; f < 30; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isFalse();
            assertThat(app.session().projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);

            assertThat(app.startOpeningIntro()).isTrue();
            intro.jumpToChapterForTesting("INTRO5");
            assertThat(stepUntilCutscenePos(app, 6, 1, 3000)).isTrue();
            boolean enteredFlash = false;
            for (int f = 0; f < 30; f++) {
                if (dac.sixBitChannel(0, 0) > 20) {
                    enteredFlash = true;
                    break;
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(enteredFlash).isTrue();
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(intro.isSkipFadeoutActiveForTesting()).isTrue();
            for (int f = 0; f < 30; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isFalse();
            assertThat(app.session().projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(app.audioController().isPlayingMusic()).isFalse();
            assertThat(app.audioController().activeMusicPath()).isEmpty();
            assertThat(app.audioController().cutsceneFadeGainForTesting()).isEqualTo(1.0f);
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "CREDITS/ANIM4 starts at STEAL2 order 4 row 52, holds REUNION.PIC white flash until order 5 row 1 cymbal impact, and supports SKIP CREDITS and Esc")
    void creditsAnim4AndReunionFlashSyncWithCymbalImpact(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        // 1. Verify exact declarative CREDITS chapter cues around Mode 12h A1..5 strips -> ANIM4 -> REUNION flash.
        List<TimelineEvent> creditsEvents = OpeningTimeline.standard().credits().events();
        int slideIndex = -1;
        for (int i = 0; i < creditsEvents.size(); i++) {
            if (creditsEvents.get(i) instanceof ShowMode12Slide slide
                    && "CREDITS".equals(slide.directory())
                    && "A".equals(slide.stripPrefix())) {
                slideIndex = i;
                break;
            }
        }
        assertThat(slideIndex).isGreaterThan(0);
        assertThat(creditsEvents.get(slideIndex))
                .isEqualTo(new ShowMode12Slide(
                        "CREDITS", "A", CueTrigger.at(3, 43), 5, CueTrigger.at(4, 1), RevealEffect.fadeFromBlack(70)));
        assertThat(creditsEvents.get(slideIndex + 1))
                .isEqualTo(PlayAnimation.builder(CutsceneAnimAsset.credits(4))
                        .palette(CutsceneStillAsset.CREDITS_PAL4)
                        .at(4, 52)
                        .frameDelayRetraces(3)
                        .framePlan(new FrameRange(0, 41, true))
                        .switchToMode13OnReveal()
                        .build());
        assertThat(creditsEvents.get(slideIndex + 2)).isEqualTo(new Wait(CueTrigger.at(5, 1)));
        assertThat(creditsEvents.get(slideIndex + 3))
                .isEqualTo(
                        new PaletteFade(PaletteTransitionKind.TO_HALF_WHITE, 4, PaletteSpan.ALL, CueTrigger.IMMEDIATE));
        assertThat(creditsEvents.get(slideIndex + 4))
                .isEqualTo(ShowStill.presentDeferredPalette(CutsceneStillAsset.CREDITS_REUNION));
        assertThat(creditsEvents.get(slideIndex + 5))
                .isEqualTo(new PaletteFade(
                        PaletteTransitionKind.WHITE_TO_PALETTE, 10, PaletteSpan.ALL, CueTrigger.IMMEDIATE));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs =
                ApplicationPreferences.defaults().withMediaDirectory(floppyDir).withIntroSeen(true);
        var store = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        store.save(prefs);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> TEST_SEED);
        var app = DesktopApplication.builder(session, prefs, store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory(disabledAudioDeviceFactory())
                .build();
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            assertThat(app.startOpeningIntro()).isTrue();
            OpeningIntroController intro = app.openingIntroForTesting();
            VgaDac dac = app.presenter().dac();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("CREDITS/STEAL2.MOD");

            // 2. Old DOS GUS cue (4, 46) must keep Mode 12h CREDITS/A1..5.PIC on screen cleanly.
            assertThat(stepUntilCutscenePos(app, 4, 46, 3000)).isTrue();
            assertThat(intro.isMode12()).isTrue();

            // 3. ANIM4 begins at (4, 52), switches to Mode 13h, and completes rotation before (5, 1) without early
            // flash.
            assertThat(stepUntilCutscenePos(app, 4, 54, 600)).isTrue();
            assertThat(intro.isMode12()).isFalse();
            app.renderCpuFrameForTesting();
            assertThat(app.presenter().activeWidth()).isEqualTo(IndexedCanvas.WIDTH);
            assertThat(app.presenter().activeHeight()).isEqualTo(IndexedCanvas.HEIGHT);
            byte[] rgbaBeforeFlash = app.presenter().rgbaBytesCopy();
            assertThat(countNonBlackRgbaPixels(rgbaBeforeFlash)).isGreaterThan(0);

            int guardOrder4 = 0;
            while (app.audioController().cutsceneMusicPosition().order() < 5 && guardOrder4++ < 600) {
                assertThat(dac.sixBitChannel(0, 0)).isZero();
                if (app.audioController().cutsceneMusicPosition().row() >= 58) {
                    app.renderCpuFrameForTesting();
                    rgbaBeforeFlash = app.presenter().rgbaBytesCopy();
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.audioController().cutsceneMusicPosition().order()).isEqualTo(5);

            // 4. Musical cymbal crash at (5, 1) triggers TO_HALF_WHITE -> full-white WHITE_TO_PALETTE -> exact
            // REUNION.PIC.
            boolean sawHalfWhiteRamp = false;
            int peakSlot0 = dac.sixBitChannel(0, 0);
            for (int f = 0; f < 30; f++) {
                int s0 = dac.sixBitChannel(0, 0);
                if (s0 > 0 && s0 <= 35) {
                    sawHalfWhiteRamp = true;
                }
                peakSlot0 = Math.max(peakSlot0, s0);
                if (s0 > 50) {
                    app.renderCpuFrameForTesting();
                    assertThat(app.presenter().postBlitBatchCalls()).isZero();
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(sawHalfWhiteRamp).isTrue();
            assertThat(peakSlot0).isGreaterThanOrEqualTo(55);

            app.renderCpuFrameForTesting();
            assertThat(app.presenter().postBlitBatchCalls()).isZero();
            byte[] rgbaAfterFlash = app.presenter().rgbaBytesCopy();
            assertThat(Arrays.equals(rgbaBeforeFlash, rgbaAfterFlash)).isFalse();

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            byte[] reunionRawPal = app.mediaRoles()
                    .readIndexedPicture(admitted, CutsceneStillAsset.CREDITS_REUNION)
                    .rawPaletteBytes();
            for (int slot = 0; slot < VgaDac.ENTRY_COUNT; slot++) {
                for (int channel = 0; channel < 3; channel++) {
                    int expected = (reunionRawPal[(slot * 3) + channel] & 0xFF) >>> 2;
                    assertThat(dac.sixBitChannel(slot, channel))
                            .as("DAC slot %d channel %d mismatch", slot, channel)
                            .isEqualTo(expected);
                }
            }

            // 5. Red-team interruption checks: SKIP CREDITS mid-ANIM4 (4, 56) -> INTRO, and Esc mid-(5, 1)-flash ->
            // ENTRY_MENU.
            assertThat(app.startOpeningIntro()).isTrue();
            assertThat(stepUntilCutscenePos(app, 4, 56, 4000)).isTrue();
            assertThat(intro.isMode12()).isFalse();
            SkipButtonBounds skipCredits1x = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_CREDITS);
            var skipCreditsPt = OriginalCanvasPresenter.logicalViewport(1000, 700)
                    .sceneToViewport(
                            (skipCredits1x.minX() + skipCredits1x.maxX()) * 0.5,
                            (skipCredits1x.minY() + skipCredits1x.maxY()) * 0.5);
            app.processPointerObservation(0, skipCreditsPt.x(), skipCreditsPt.y(), 1000, 700);
            app.stepAnimationFrameForTesting();
            assertThat(intro.promptAlphaForTesting()).isGreaterThan(0.0);
            app.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, skipCreditsPt.x(), skipCreditsPt.y(), 1000, 700);
            assertThat(intro.isSkippingToIntroForTesting()).isTrue();
            for (int f = 0; f < 27; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isTrue();
            assertThat(intro.isInIntroPhaseForTesting()).isTrue();
            assertThat(intro.activePromptKind()).isEqualTo(SkipPromptKind.SKIP_INTRO);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("INTRO/INTRO1.MOD");

            assertThat(app.startOpeningIntro()).isTrue();
            assertThat(stepUntilCutscenePos(app, 5, 1, 4000)).isTrue();
            boolean enteredFlash = false;
            for (int f = 0; f < 30; f++) {
                if (dac.sixBitChannel(0, 0) > 20) {
                    enteredFlash = true;
                    break;
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(enteredFlash).isTrue();
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(intro.isSkipFadeoutActiveForTesting()).isTrue();
            for (int f = 0; f < 30; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isFalse();
            assertThat(app.session().projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(app.audioController().isPlayingMusic()).isFalse();
            assertThat(app.audioController().activeMusicPath()).isEmpty();
            assertThat(app.audioController().cutsceneFadeGainForTesting()).isEqualTo(1.0f);
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "TUNNEL ANIM16 shakes PAL16 visibly across initial frame intervals and ANIM19 steps 20%/40%/60%..100% white into ATTACK.PIC without DAC drop")
    void tunnelAnim16ShakeVisibleAndAnim19WhiteOutRampsMonotonically(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DesktopApplication app = createIntroTestApp(floppyDir, tempDir);
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            assertThat(app.startOpeningIntro()).isTrue();
            OpeningIntroController intro = app.openingIntroForTesting();
            VgaDac dac = app.presenter().dac();
            AdmittedMediaSet admitted = app.session().admittedMediaSet().orElseThrow();

            intro.jumpToChapterForTesting("TUNNEL");
            assertThat(app.audioController().activeMusicPath()).isEqualTo("INTRO/TUNNEL.MOD");

            // 1. ANIM16 initial shake: shaken PAL16 frames must stay visible across the first ~126 ms rather than
            // being overwritten immediately on the same tick.
            List<IndexedPicture> anim16 =
                    app.mediaRoles().decodeAnimFramesUncached(admitted, CutsceneAnimAsset.intro(16), false);
            assertThat(stepUntilCutscenePos(app, 3, 1, 2000)).isTrue();
            int shakenFramesObserved = 0;
            boolean sawAnim16Frame3 = false;
            for (int f = 0; f < 11; f++) {
                byte[] screen = app.presenter().canvas().pixelsCopy();
                if (f < 7) {
                    assertThat(Arrays.equals(screen, anim16.get(1).visibleIndices()))
                            .isFalse();
                    assertThat(Arrays.equals(screen, anim16.get(2).visibleIndices()))
                            .isFalse();
                } else if (Arrays.equals(screen, anim16.get(3).visibleIndices())) {
                    sawAnim16Frame3 = true;
                }
                int minDiffFromUnshakenAnim = Integer.MAX_VALUE;
                for (int frameIdx = 0; frameIdx < 4; frameIdx++) {
                    minDiffFromUnshakenAnim = Math.min(
                            minDiffFromUnshakenAnim,
                            countDifferingPixels(screen, anim16.get(frameIdx).visibleIndices()));
                }
                if (minDiffFromUnshakenAnim > 1_000) {
                    shakenFramesObserved++;
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(shakenFramesObserved).isGreaterThanOrEqualTo(2);
            assertThat(sawAnim16Frame3).isTrue();

            // 2. ANIM19 frames 50..51 -> WhitenessRamp(2, 0, 5) -> ATTACK.PIC: observe 20% -> 40% -> 60%..100% white
            // without finishAnimOp() dropping DAC back to 0%, then hold full white until (6, 20) ATTACK reveal.
            assertThat(stepUntilCutscenePos(app, 5, 45, 3000)).isTrue();
            int prevS0 = dac.sixBitChannel(0, 0);
            int framesNearTwentyPct = 0;
            int framesNearFortyPct = 0;
            boolean sawFullWhiteBeforeCue = false;
            int guard = 0;
            while (guard++ < 300) {
                DesktopAudioController.CutsceneMusicPosition pos =
                        app.audioController().cutsceneMusicPosition();
                if (pos.order() > 6 || (pos.order() == 6 && pos.row() >= 20)) {
                    break;
                }
                int s0 = dac.sixBitChannel(0, 0);
                assertThat(s0).isGreaterThanOrEqualTo(prevS0);
                prevS0 = s0;
                if (s0 >= 11 && s0 <= 15) {
                    framesNearTwentyPct++;
                } else if (s0 >= 23 && s0 <= 27) {
                    framesNearFortyPct++;
                } else if (s0 == 63) {
                    sawFullWhiteBeforeCue = true;
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(framesNearTwentyPct).isGreaterThanOrEqualTo(2);
            assertThat(framesNearFortyPct).isGreaterThanOrEqualTo(2);
            assertThat(sawFullWhiteBeforeCue).isTrue();
            assertThat(dac.sixBitChannel(0, 0)).isEqualTo(63);

            // Wait for WHITE_TO_PALETTE(100) after (6, 20) to reveal exact INTRO/ATTACK.PIC palette.
            for (int f = 0; f < 130; f++) {
                app.stepAnimationFrameForTesting();
            }
            byte[] attackRawPal = app.mediaRoles()
                    .readIndexedPicture(admitted, CutsceneStillAsset.INTRO_ATTACK)
                    .rawPaletteBytes();
            for (int slot = 0; slot < VgaDac.ENTRY_COUNT; slot++) {
                for (int channel = 0; channel < 3; channel++) {
                    assertThat(dac.sixBitChannel(slot, channel))
                            .isEqualTo((attackRawPal[(slot * 3) + channel] & 0xFF) >>> 2);
                }
            }
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "CREDITS fades PAL10 smoothly over 35 retraces before INTRO, and INTRO7 holds 35 black retraces after GABOR fadeout")
    void creditsEndToBlackAndIntro7EndBlackHoldMatchOriginalExit(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        OpeningTimeline timeline = OpeningTimeline.standard();
        List<TimelineEvent> creditsEvents = timeline.credits().events();
        List<TimelineEvent> intro7Events =
                timeline.findChapter("INTRO7").orElseThrow().events();
        assertThat(creditsEvents.get(creditsEvents.size() - 2)).isEqualTo(new Wait(CueTrigger.at(37, 63)));
        assertThat(creditsEvents.getLast())
                .isEqualTo(new PaletteFade(PaletteTransitionKind.TO_BLACK, 35, PaletteSpan.ALL, CueTrigger.IMMEDIATE));
        assertThat(intro7Events.get(intro7Events.size() - 2))
                .isEqualTo(new PaletteFade(PaletteTransitionKind.TO_BLACK, 70, PaletteSpan.ALL, CueTrigger.at(7, 63)));
        assertThat(intro7Events.getLast()).isEqualTo(new WaitRetraces(35));

        DesktopApplication app = createIntroTestApp(floppyDir, tempDir);
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            // 1. CREDITS end: reach STEAL2 (37, 63) -> verify smooth ~0.50 s TO_BLACK(35) before crossing to INTRO1.
            assertThat(app.startOpeningIntro()).isTrue();
            OpeningIntroController intro = app.openingIntroForTesting();
            VgaDac dac = app.presenter().dac();
            assertThat(stepUntilCutscenePos(app, 37, 63, 25_000)).isTrue();
            assertThat(intro.isInIntroPhaseForTesting()).isFalse();
            assertThat(dac.sixBitChannel(1, 0)).isEqualTo(54);

            var intermediateBrightness = new HashSet<Integer>();
            int creditsFadeFrames = 0;
            while (!intro.isInIntroPhaseForTesting() && creditsFadeFrames++ < 100) {
                int s1 = dac.sixBitChannel(1, 0);
                if (s1 > 0 && s1 < 54) {
                    intermediateBrightness.add(s1);
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.isInIntroPhaseForTesting()).isTrue();
            assertThat(creditsFadeFrames).isBetween(25, 40);
            assertThat(intermediateBrightness.size()).isGreaterThanOrEqualTo(10);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("INTRO/INTRO1.MOD");

            // 2. INTRO7 end: GABOR fades out after (7, 63), then WaitRetraces(35) holds black for ~30 frames (0.50 s).
            intro.jumpToChapterForTesting("INTRO7");
            assertThat(stepUntilCutscenePos(app, 7, 63, 5_000)).isTrue();
            int gaborBrightFadeFrames = 0;
            while (dac.sixBitChannel(1, 0) > 0 && gaborBrightFadeFrames++ < 120) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(dac.sixBitChannel(1, 0)).isZero();
            assertThat(app.isOpeningIntroActive()).isTrue();

            int blackHoldFrames = 0;
            while (app.isOpeningIntroActive() && blackHoldFrames < 60) {
                assertThat(dac.sixBitChannel(1, 0)).isZero();
                app.stepAnimationFrameForTesting();
                blackHoldFrames++;
            }
            assertThat(app.isOpeningIntroActive()).isFalse();
            assertThat(blackHoldFrames).isBetween(25, 36);
            assertThat(app.session().projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName("BASE2 holds INTRO/MON3.PIC on canvas for 40 retraces (~0.57 s) during silent tail before TUNNEL")
    void base2DisplaysMon3For40RetracesBeforeTunnel(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        List<TimelineEvent> base2Events =
                OpeningTimeline.standard().findChapter("BASE2").orElseThrow().events();
        int mon3Idx = base2Events.indexOf(ShowStill.instantCut(CutsceneStillAsset.INTRO_MON3));
        assertThat(mon3Idx).isGreaterThan(0);
        assertThat(base2Events.get(mon3Idx + 1)).isEqualTo(new WaitRetraces(40));
        assertThat(base2Events.get(mon3Idx + 2)).isEqualTo(new Wait(CueTrigger.at(7, 6)));

        DesktopApplication app = createIntroTestApp(floppyDir, tempDir);
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            assertThat(app.startOpeningIntro()).isTrue();
            OpeningIntroController intro = app.openingIntroForTesting();
            AdmittedMediaSet admitted = app.session().admittedMediaSet().orElseThrow();
            byte[] mon3Pixels = app.mediaRoles()
                    .readIndexedPicture(admitted, CutsceneStillAsset.INTRO_MON3)
                    .visibleIndices();

            intro.jumpToChapterForTesting("BASE2");

            boolean reachedMon3 = false;
            for (int f = 0; f < 4_000; f++) {
                if (Arrays.equals(app.presenter().canvas().pixelsCopy(), mon3Pixels)) {
                    reachedMon3 = true;
                    break;
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(reachedMon3).isTrue();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("INTRO/BASE2.MOD");

            int mon3HoldFrames = 0;
            while ("INTRO/BASE2.MOD".equals(app.audioController().activeMusicPath()) && mon3HoldFrames < 100) {
                assertThat(Arrays.equals(app.presenter().canvas().pixelsCopy(), mon3Pixels))
                        .isTrue();
                app.stepAnimationFrameForTesting();
                mon3HoldFrames++;
            }
            assertThat(mon3HoldFrames).isBetween(30, 40);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("INTRO/TUNNEL.MOD");
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Stationary pointer across Mode 13h <-> Mode 12h switches never falsely reveals hidden overlay and reprojects live cursor immediately")
    void stationaryPointerDoesNotRevealHiddenOverlayAcrossModeSwitchesAndReprojectsPromptly(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DesktopApplication app = createIntroTestApp(floppyDir, tempDir);
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            // 1. Centre stationary pointer (500, 350) stays hidden across Mode 13h -> Mode 12h -> Mode 13h.
            assertThat(app.startOpeningIntro()).isTrue();
            OpeningIntroController intro = app.openingIntroForTesting();
            for (int f = 0; f < 240; f++) {
                app.processPointerObservation(0, 500.0, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isZero();
            assertThat(intro.isMode12()).isFalse();

            for (int f = 0; f < 4_500 && !intro.isMode12(); f++) {
                app.processPointerObservation(0, 500.0, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
                assertThat(intro.promptAlphaForTesting()).isZero();
            }
            assertThat(intro.isMode12()).isTrue();
            assertThat(intro.pointerSceneXForTesting()).isEqualTo(320);
            assertThat(intro.pointerSceneYForTesting()).isEqualTo(240);

            for (int f = 0; f < 2_500 && intro.isMode12(); f++) {
                app.processPointerObservation(0, 500.0, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
                assertThat(intro.promptAlphaForTesting()).isZero();
            }
            assertThat(intro.isMode12()).isFalse();
            assertThat(intro.isPointerInSceneForTesting()).isTrue();
            assertThat(intro.pointerSceneXForTesting()).isEqualTo(160);
            assertThat(intro.pointerSceneYForTesting()).isEqualTo(100);

            // Real cumulative sub-epsilon motion (> 0.5 px across multiple slow frames) reveals the overlay while
            // staying within <= 0.5 px single-step deadzone leaves it hidden.
            app.processPointerObservation(0, 500.4, 350.0, 1000, 700);
            app.stepAnimationFrameForTesting();
            assertThat(intro.promptAlphaForTesting()).isZero();
            app.processPointerObservation(0, 500.8, 350.0, 1000, 700);
            app.stepAnimationFrameForTesting();
            assertThat(intro.promptAlphaForTesting()).isGreaterThan(0.0);

            // 2. Stationary edge pointer (15, 350) enters Mode 12h pillarbox and returns to Mode 13h without revealing.
            assertThat(app.startOpeningIntro()).isTrue();
            for (int f = 0; f < 240; f++) {
                app.processPointerObservation(0, 15.0, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isZero();
            assertThat(intro.isPointerInSceneForTesting()).isTrue();

            for (int f = 0; f < 4_500 && !intro.isMode12(); f++) {
                app.processPointerObservation(0, 15.0, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
                assertThat(intro.promptAlphaForTesting()).isZero();
            }
            assertThat(intro.isMode12()).isTrue();
            assertThat(intro.isPointerInSceneForTesting()).isFalse();

            for (int f = 0; f < 2_500 && intro.isMode12(); f++) {
                app.processPointerObservation(0, 15.0, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
                assertThat(intro.promptAlphaForTesting()).isZero();
            }
            assertThat(intro.isMode12()).isFalse();
            assertThat(intro.isPointerInSceneForTesting()).isTrue();
            assertThat(intro.promptAlphaForTesting()).isZero();

            // 3. While overlay is visible, transition frame immediately reprojects cursor before next pointer event.
            assertThat(app.startOpeningIntro()).isTrue();
            app.processPointerObservation(0, 500.0, 350.0, 1000, 700);
            assertThat(intro.pointerSceneXForTesting()).isEqualTo(160);
            assertThat(intro.pointerSceneYForTesting()).isEqualTo(100);
            for (int f = 0; f < 4_500 && !intro.isMode12(); f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.isMode12()).isTrue();
            assertThat(intro.pointerSceneXForTesting()).isEqualTo(320);
            assertThat(intro.pointerSceneYForTesting()).isEqualTo(240);

            // 4. Edge pointer with visible prompt entering Mode 12h pillarbox keeps holding, leaving window from
            // pillarbox fades out promptly, and slow cumulative crawl out of Mode 12h scene into pillarbox hides
            // prompt.
            assertThat(app.startOpeningIntro()).isTrue();
            assertThat(stepUntilCutscenePos(app, 3, 30, 3_500)).isTrue();
            for (int f = 0; f < 30; f++) {
                app.processPointerObservation(0, 15.0, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.isMode12()).isFalse();
            assertThat(intro.isPointerInSceneForTesting()).isTrue();
            assertThat(intro.promptAlphaForTesting()).isEqualTo(1.0);

            for (int f = 0; f < 1_000 && !intro.isMode12(); f++) {
                app.processPointerObservation(0, 15.0, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.isMode12()).isTrue();
            assertThat(intro.isPointerInSceneForTesting()).isFalse();
            assertThat(intro.promptAlphaForTesting()).isEqualTo(1.0);
            for (int f = 0; f < 10; f++) {
                app.processPointerObservation(0, 15.0, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
                assertThat(intro.promptAlphaForTesting()).isEqualTo(1.0);
            }

            intro.observePointer(0, false, Double.NaN, Double.NaN, 0, 0);
            for (int f = 0; f < 30; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isZero();

            double leftSceneEdge = OriginalCanvasPresenter.logicalViewport(
                            Mode12Canvas.WIDTH, Mode12Canvas.HEIGHT, 1000, 700)
                    .offsetX();
            for (int f = 0; f < 30; f++) {
                app.processPointerObservation(0, leftSceneEdge + 0.3, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.isPointerInSceneForTesting()).isTrue();
            assertThat(intro.promptAlphaForTesting()).isEqualTo(1.0);

            double crawlX = leftSceneEdge + 0.3;
            for (int step = 0; step < 4; step++) {
                crawlX -= 0.35;
                app.processPointerObservation(0, crawlX, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.isPointerInSceneForTesting()).isFalse();
            for (int f = 0; f < 30; f++) {
                app.processPointerObservation(0, crawlX, 350.0, 1000, 700);
                app.stepAnimationFrameForTesting();
            }
            assertThat(intro.promptAlphaForTesting()).isZero();
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "TO_HALF_WHITE/HALF_WHITE_TO_PALETTE run n - n/2 retraces with exact peak whiteness, and paletted PlayAnimation counts 5 fade-in retraces")
    void halfWhiteDurationAndPlayAnimationPaletteTimerMatchExpectedPacing(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DesktopApplication app = createIntroTestApp(floppyDir, tempDir);
        GL20 prevGl = Gdx.gl;
        Gdx.gl = null;
        try {
            assertThat(app.startOpeningIntro()).isTrue();
            OpeningIntroController intro = app.openingIntroForTesting();
            VgaDac dac = app.presenter().dac();
            AdmittedMediaSet admitted = app.session().admittedMediaSet().orElseThrow();

            // 1. HALF_WHITE_TO_PALETTE(5) at CREDITS PAL10 (20, 1) ramps ~0.6 -> 0.0 over 3 retraces (~2..3 frames at
            // 60 Hz).
            assertThat(stepUntilCutscenePos(app, 20, 1, 12_000)).isTrue();
            for (int f = 0; f < 20 && dac.sixBitChannel(0, 0) == 0; f++) {
                app.stepAnimationFrameForTesting();
            }
            int peakS0 = dac.sixBitChannel(0, 0);
            assertThat(peakS0).isGreaterThan(0);
            for (int f = 0; f < 10; f++) {
                app.stepAnimationFrameForTesting();
                int s0 = dac.sixBitChannel(0, 0);
                if (s0 < peakS0) {
                    break;
                }
                peakS0 = s0;
            }
            assertThat(peakS0).isGreaterThanOrEqualTo(55);
            assertThat(dac.sixBitChannel(0, 0)).isBetween(25, 38);
            int halfWhiteToPaletteFrames = 1;
            while (dac.sixBitChannel(0, 0) > 0 && halfWhiteToPaletteFrames < 10) {
                app.stepAnimationFrameForTesting();
                if (dac.sixBitChannel(0, 0) > 0) {
                    halfWhiteToPaletteFrames++;
                }
            }
            assertThat(dac.sixBitChannel(0, 0)).isZero();
            assertThat(halfWhiteToPaletteFrames).isBetween(1, 3);

            // 2. BASE1 ANIM4 (palPath = INTRO/PAL4.PIC, delay = 70 ms): frame 1 advances right when FROM_BLACK(5) ends.
            intro.jumpToChapterForTesting("BASE1");
            List<IndexedPicture> anim4 =
                    app.mediaRoles().decodeAnimFramesUncached(admitted, CutsceneAnimAsset.intro(4), false);
            byte[] anim4Frame0 = anim4.get(0).visibleIndices();
            byte[] anim4Frame1 = anim4.get(1).visibleIndices();
            assertThat(stepUntilCutscenePos(app, 9, 10, 5_000)).isTrue();

            boolean sawFrame0 = false;
            int framesHoldingFrame0AtFullPal = 0;
            boolean sawFrame1 = false;
            for (int f = 0; f < 40; f++) {
                byte[] screen = app.presenter().canvas().pixelsCopy();
                if (Arrays.equals(screen, anim4Frame0)) {
                    sawFrame0 = true;
                    if (dac.sixBitChannel(24, 0) == 53) {
                        framesHoldingFrame0AtFullPal++;
                    }
                } else if (sawFrame0 && Arrays.equals(screen, anim4Frame1)) {
                    sawFrame1 = true;
                    break;
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(sawFrame0).isTrue();
            assertThat(sawFrame1).isTrue();
            assertThat(framesHoldingFrame0AtFullPal).isLessThanOrEqualTo(1);

            // 3. BASE1 ANIM8 -> TO_HALF_WHITE(10) runs 5 retraces (~4..5 frames at 60 Hz, not 10 retraces / ~9
            // frames).
            assertThat(stepUntilCutscenePos(app, 13, 36, 3_000)).isTrue();
            for (int f = 0; f < 300 && dac.sixBitChannel(0, 0) == 0; f++) {
                app.stepAnimationFrameForTesting();
            }
            // Wait until first white ramp frame <= 35 (before WHITE_TO_PALETTE jumps > 50).
            assertThat(dac.sixBitChannel(0, 0)).isBetween(1, 35);
            int toHalfWhite10Frames = 0;
            while (dac.sixBitChannel(0, 0) <= 35 && toHalfWhite10Frames < 15) {
                app.stepAnimationFrameForTesting();
                toHalfWhite10Frames++;
            }
            assertThat(toHalfWhite10Frames).isBetween(3, 6);
            assertThat(dac.sixBitChannel(0, 0)).isGreaterThan(50);

            // 4. INTRO5 TO_HALF_WHITE(5) at (6, 1) runs 3 retraces to ~0.6 peak whiteness, then hands off to
            // WHITE_TO_PALETTE(10) within <= 4 frames total from cue.
            intro.jumpToChapterForTesting("INTRO5");
            assertThat(stepUntilCutscenePos(app, 6, 1, 3_000)).isTrue();
            int baseS0 = dac.sixBitChannel(0, 0);
            app.stepAnimationFrameForTesting();
            app.stepAnimationFrameForTesting();
            int expectedAfterTwoFrames = Math.toIntExact(Math.round(
                    baseS0 + ((63.0 - baseS0) * 0.6 * ((2.0 / 60.0) / (3.0 * OpeningTimeline.RETRACE_SECONDS)))));
            assertThat(dac.sixBitChannel(0, 0)).isBetween(expectedAfterTwoFrames - 1, expectedAfterTwoFrames + 1);
            int framesFromCue = 2;
            while (dac.sixBitChannel(0, 0) <= 50 && framesFromCue < 10) {
                app.stepAnimationFrameForTesting();
                framesFromCue++;
            }
            assertThat(dac.sixBitChannel(0, 0)).isGreaterThan(50);
            assertThat(framesFromCue).isLessThanOrEqualTo(4);
        } finally {
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    private static DesktopApplication createIntroTestApp(Path floppyDir, Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs =
                ApplicationPreferences.defaults().withMediaDirectory(floppyDir).withIntroSeen(true);
        var store = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        store.save(prefs);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> TEST_SEED);
        return DesktopApplication.builder(session, prefs, store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory(disabledAudioDeviceFactory())
                .build();
    }

    private static int countDifferingPixels(byte[] a, byte[] b) {
        int diff = 0;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                diff++;
            }
        }
        return diff;
    }

    private static boolean stepUntilCutscenePos(DesktopApplication app, int order, int row, int maxFrames) {
        for (int f = 0; f < maxFrames; f++) {
            DesktopAudioController.CutsceneMusicPosition pos =
                    app.audioController().cutsceneMusicPosition();
            if (pos.order() > order || (pos.order() == order && pos.row() >= row)) {
                return true;
            }
            app.stepAnimationFrameForTesting();
        }
        return false;
    }

    private static DesktopAudioController.AudioDeviceFactory disabledAudioDeviceFactory() {
        return (_, _) -> {
            throw new IllegalStateException("Audio device disabled for deterministic silent clock progression");
        };
    }

    private static DesktopAudioController.AudioDeviceFactory noOpDeviceFactory() {
        return (_, mono) -> new AudioDevice() {
            private final AtomicBoolean disposed = new AtomicBoolean(false);

            @Override
            public boolean isMono() {
                return mono;
            }

            @Override
            public void writeSamples(short[] samples, int offset, int numSamples) {
                try {
                    Thread.sleep(5L);
                } catch (InterruptedException _) {
                    Thread.currentThread().interrupt();
                }
            }

            @Override
            public void writeSamples(float[] samples, int offset, int numSamples) {}

            @Override
            public int getLatency() {
                return 1024;
            }

            @Override
            public void dispose() {
                disposed.set(true);
            }

            @Override
            public void setVolume(float volume) {}

            @Override
            public void pause() {}

            @Override
            public void resume() {}
        };
    }

    private static int countNonBlackRgbaPixels(byte[] rgba) {
        int count = 0;
        for (int i = 0; i < rgba.length; i += 4) {
            if ((rgba[i] & 0xFF) != 0 || (rgba[i + 1] & 0xFF) != 0 || (rgba[i + 2] & 0xFF) != 0) {
                count++;
            }
        }
        return count;
    }
}
