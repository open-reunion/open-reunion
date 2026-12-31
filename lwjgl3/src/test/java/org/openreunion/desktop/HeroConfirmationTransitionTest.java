package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.HeroConfirmationSequence.AudioCue;
import org.openreunion.desktop.HeroConfirmationSequence.Phase;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.desktop.settings.GameplayOption;
import org.openreunion.desktop.settings.GameplaySetting;
import org.openreunion.desktop.settings.SettingsOverlayKey;
import org.openreunion.desktop.settings.SettingsTab;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.GameplayPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;

class HeroConfirmationTransitionTest {
    private static final long TEST_SEED = 12345L;

    @Test
    @DisplayName(
            "MOD classic hero sequence walks fade-to-white, white hold, fade-from-white, fade-to-black, and 5-tick Command Room fade-in with no SELECT cues")
    void modClassicSequenceWalksAllPhasesWithoutSelectCues() {
        var sequence = new HeroConfirmationSequence();
        sequence.startClassic(HeroId.HERO_ONE, false);
        assertThat(sequence.phase()).isEqualTo(Phase.FADE_TO_WHITE);
        assertThat(sequence.activeSplashHero()).isEqualTo(HeroId.HERO_ONE);
        assertThat(sequence.isBlockingCampaignMusic()).isTrue();
        assertThat(sequence.fadeToWhiteWhiteness()).isZero();

        for (int i = 0; i < HeroConfirmationSequence.FADE_TO_WHITE_TICKS - 1; i++) {
            assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        }
        assertThat(sequence.fadeToWhiteWhiteness()).isEqualTo(1.0);
        assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        assertThat(sequence.phase()).isEqualTo(Phase.WHITE_HOLD);

        for (int i = 0; i < HeroConfirmationSequence.WHITE_HOLD_TICKS; i++) {
            assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        }
        assertThat(sequence.phase()).isEqualTo(Phase.FADE_FROM_WHITE);

        for (int i = 0; i < HeroConfirmationSequence.FADE_FROM_WHITE_TICKS; i++) {
            assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        }
        assertThat(sequence.phase()).isEqualTo(Phase.FADE_TO_BLACK);

        for (int i = 0; i < HeroConfirmationSequence.FADE_TO_BLACK_TICKS; i++) {
            assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        }
        assertThat(sequence.phase()).isEqualTo(Phase.COMMAND_ROOM_FADE_IN);
        assertThat(sequence.activeSplashHero()).isNull();
        assertThat(sequence.isBlockingCampaignMusic()).isFalse();
        assertThat(sequence.commandRoomFadeInTick()).isEqualTo(1);

        for (int i = 1; i < HeroConfirmationSequence.COMMAND_ROOM_FADE_IN_TICKS - 1; i++) {
            assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        }
        assertThat(sequence.commandRoomFadeInTick()).isEqualTo(HeroConfirmationSequence.COMMAND_ROOM_FADE_IN_TICKS - 1);
        assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        assertThat(sequence.phase()).isEqualTo(Phase.NONE);
    }

    @Test
    @DisplayName(
            "FM classic hero sequence includes SELECT1/2/3 pacing holds and emits SELECT2, SELECT3, and stop cues on exact phase boundaries")
    void fmClassicSequenceEmitsSelectAudioCuesAndHolds() {
        var sequence = new HeroConfirmationSequence();
        sequence.startClassic(HeroId.HERO_TWO, true);

        for (int i = 0; i < HeroConfirmationSequence.FM_FADE_TO_WHITE_TOTAL_TICKS - 1; i++) {
            assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        }
        assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.PLAY_SELECT_TWO);
        assertThat(sequence.phase()).isEqualTo(Phase.WHITE_HOLD);

        for (int i = 0; i < HeroConfirmationSequence.WHITE_HOLD_TICKS; i++) {
            assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        }
        assertThat(sequence.phase()).isEqualTo(Phase.FADE_FROM_WHITE);

        for (int i = 0; i < HeroConfirmationSequence.FADE_FROM_WHITE_TICKS; i++) {
            assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        }
        assertThat(sequence.phase()).isEqualTo(Phase.PORTRAIT_HOLD);

        for (int i = 0; i < HeroConfirmationSequence.FM_PORTRAIT_HOLD_TICKS - 1; i++) {
            assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        }
        assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.PLAY_SELECT_THREE);
        assertThat(sequence.phase()).isEqualTo(Phase.FADE_TO_BLACK);

        for (int i = 0; i < HeroConfirmationSequence.FADE_TO_BLACK_TICKS - 1; i++) {
            assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.NONE);
        }
        assertThat(sequence.advanceOneTick()).isEqualTo(AudioCue.STOP_SELECT_SFX);
        assertThat(sequence.phase()).isEqualTo(Phase.COMMAND_ROOM_FADE_IN);
    }

    @Test
    @DisplayName(
            "Default test DesktopApplication keeps the fast 120-tick static splash while first-play opt-in auto-flips off and manual F12 toggle stays sticky")
    void firstPlayAutoFlipsOffAndManualF12ToggleStaysSticky(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var improvements = ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true);
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = PreferencesPersistence.forFile(prefFile);
        ApplicationPreferences initial = ApplicationPreferences.defaults().withIntroSeen(true);
        store.save(initial);

        // Default builder does not auto-play classic hero transition.
        var defaultSession = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 10L, SaveStorage.unavailable());
        var defaultApp = DesktopApplication.forTesting(defaultSession, store.load(), store);
        try {
            startNewGameAndSelectHero(defaultApp, 240, 100);
            assertThat(defaultApp.uiState().heroConfirmation().phase()).isEqualTo(Phase.STATIC_SPLASH);
            assertThat(store.load().gameplay().classicHeroTransitionSeen()).isFalse();
        } finally {
            defaultApp.dispose();
        }

        // First-play opt-in plays classic transition once and persists classicHeroTransitionSeen=true on start.
        var firstSession = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 11L, SaveStorage.unavailable());
        var firstApp = DesktopApplication.builder(firstSession, store.load(), store)
                .allowClassicHeroTransitionOnFirstPlay(true)
                .build();
        try {
            startNewGameAndSelectHero(firstApp, 240, 100);
            assertThat(firstApp.uiState().heroConfirmation().phase()).isEqualTo(Phase.FADE_TO_WHITE);
            assertThat(store.load().gameplay().classicHeroTransitionSeen()).isTrue();
            assertThat(store.load().gameplay().classicHeroTransition()).isFalse();
            assertThat(firstApp.settingsOverlayForTesting()
                            .snapshot()
                            .gameplayOptions()
                            .get(1))
                    .isEqualTo(new GameplayOption(GameplaySetting.CLASSIC_HERO_TRANSITION, false));
        } finally {
            firstApp.dispose();
        }

        // Second New Game uses fast static splash because first-play flag flipped off.
        var secondSession = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 12L, SaveStorage.unavailable());
        var secondApp = DesktopApplication.builder(secondSession, store.load(), store)
                .allowClassicHeroTransitionOnFirstPlay(true)
                .build();
        try {
            startNewGameAndSelectHero(secondApp, 240, 100);
            assertThat(secondApp.uiState().heroConfirmation().phase()).isEqualTo(Phase.STATIC_SPLASH);

            // Re-enable Classic Hero Transition via F12 (opens on Gameplay tab) -> Down -> Enter.
            secondApp.settingsOverlayForTesting().handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY);
            assertThat(secondApp.settingsOverlayForTesting().snapshot().activeTab())
                    .isEqualTo(SettingsTab.GAMEPLAY);
            assertThat(secondApp
                            .settingsOverlayForTesting()
                            .snapshot()
                            .gameplayOptions()
                            .getFirst())
                    .isEqualTo(new GameplayOption(GameplaySetting.PLAY_INTRO_ON_LAUNCH, false));
            secondApp.settingsOverlayForTesting().handleKeyDown(SettingsOverlayKey.DOWN);
            secondApp.settingsOverlayForTesting().handleKeyDown(SettingsOverlayKey.CONFIRM);
            assertThat(store.load().gameplay()).isEqualTo(new GameplayPreferences(false, true, true, true, true, true));
            assertThat(secondApp
                            .settingsOverlayForTesting()
                            .snapshot()
                            .gameplayOptions()
                            .get(1))
                    .isEqualTo(new GameplayOption(GameplaySetting.CLASSIC_HERO_TRANSITION, true));
        } finally {
            secondApp.dispose();
        }

        // Manually enabled Classic Hero Transition stays sticky across subsequent New Games.
        var stickySession = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 13L, SaveStorage.unavailable());
        var stickyApp = DesktopApplication.builder(stickySession, store.load(), store)
                .allowClassicHeroTransitionOnFirstPlay(false)
                .build();
        try {
            startNewGameAndSelectHero(stickyApp, 240, 100);
            assertThat(stickyApp.uiState().heroConfirmation().phase()).isEqualTo(Phase.FADE_TO_WHITE);
            assertThat(store.load().gameplay().classicHeroTransition()).isTrue();
            assertThat(stickyApp
                            .settingsOverlayForTesting()
                            .snapshot()
                            .gameplayOptions()
                            .get(1))
                    .isEqualTo(new GameplayOption(GameplaySetting.CLASSIC_HERO_TRANSITION, true));
        } finally {
            stickyApp.dispose();
        }
    }

    @Test
    @DisplayName(
            "MOD and FM classic hero transitions drive correct DAC white/black fades, SELECT1..3 cues, skip cleanup, and deferred MAIN1 start")
    void realMediaModAndFmTransitionsVerifyDacAudioAndSkip(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path savesDir = tempDir.resolve("saves");

        // MOD mode: CHOISE.SPD continues, slot 0 stays black at white peak, no SELECT1..3 cues, MAIN1 starts after end.
        ApplicationPreferences modPrefs = ApplicationPreferences.defaults()
                .withMediaDirectory(floppyDir)
                .withIntroSeen(true)
                .withClassicHeroTransition(true)
                .withWindow(new WindowPreferences(1000, 700, false, WindowPreferences.DEFAULT_SCALING_MODE));
        var modSession = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                modPrefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(savesDir),
                () -> TEST_SEED);
        var modApp = DesktopApplication.builder(modSession, modPrefs, PreferencesPersistence.ephemeral())
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .audioDeviceFactory(noOpDeviceFactory())
                .build();
        try {
            startNewGameAndSelectHero(modApp, 240, 100);
            AdmittedMediaSet admitted = modSession.admittedMediaSet().orElseThrow();
            var canvas = new IndexedCanvas();
            var dac = new VgaDac();

            assertThat(modApp.audioController().activeMusicPath()).isEqualTo("ANIM/CHOISE.SPD");
            assertThat(modApp.uiState().heroConfirmation().phase()).isEqualTo(Phase.FADE_TO_WHITE);
            for (int i = 0; i < HeroConfirmationSequence.FADE_TO_WHITE_TICKS - 1; i++) {
                modApp.stepAnimationFrameForTesting();
            }
            DesktopScreenCompositor.renderHeroConfirmationSplash(
                    modApp.mediaRoles(), admitted, canvas, dac, modApp.uiState().heroConfirmation());
            assertThat(dac.sixBitChannel(0, 0)).isZero();
            assertThat(dac.sixBitChannel(1, 0)).isEqualTo(63);
            assertThat(dac.sixBitChannel(255, 2)).isEqualTo(63);

            modApp.stepAnimationFrameForTesting();
            assertThat(modApp.uiState().heroConfirmation().phase()).isEqualTo(Phase.WHITE_HOLD);
            assertThat(modApp.audioController().activeMusicPath()).isEqualTo("ANIM/CHOISE.SPD");

            for (int i = 0;
                    i
                            < HeroConfirmationSequence.WHITE_HOLD_TICKS
                                    + HeroConfirmationSequence.FADE_FROM_WHITE_TICKS
                                    + HeroConfirmationSequence.FADE_TO_BLACK_TICKS
                                    - 1;
                    i++) {
                modApp.stepAnimationFrameForTesting();
            }
            DesktopScreenCompositor.renderHeroConfirmationSplash(
                    modApp.mediaRoles(), admitted, canvas, dac, modApp.uiState().heroConfirmation());
            assertThat(dac.sixBitChannel(1, 0)).isZero();
            assertThat(dac.sixBitChannel(255, 2)).isZero();

            modApp.stepAnimationFrameForTesting();
            assertThat(modApp.uiState().heroConfirmation().phase()).isEqualTo(Phase.COMMAND_ROOM_FADE_IN);
            assertThat(modApp.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN1.SPD");
            assertThat(modApp.audioController().sfxHistoryForTesting()).doesNotContain("select1", "select2", "select3");
        } finally {
            modApp.dispose();
        }

        // FM mode: stops GRWAR/CHOISE.PIC, plays SELECT1->SELECT2->SELECT3, skip immediately clears & starts MAIN1.
        ApplicationPreferences fmPrefs = modPrefs.withAudio(AudioPreferences.DEFAULTS.withMusicFormat(MusicFormat.FM));
        var fmSession = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                fmPrefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(savesDir),
                () -> TEST_SEED);
        var fmApp = DesktopApplication.builder(fmSession, fmPrefs, PreferencesPersistence.ephemeral())
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .audioDeviceFactory(noOpDeviceFactory())
                .build();
        try {
            fmApp.audioController().clearSfxHistoryForTesting();
            startNewGameAndSelectHero(fmApp, 80, 100);
            assertThat(fmApp.uiState().heroConfirmation().phase()).isEqualTo(Phase.FADE_TO_WHITE);
            assertThat(fmApp.audioController().isPlayingMusic()).isFalse();
            assertThat(fmApp.audioController().sfxHistoryForTesting()).containsExactly("select1");

            for (int i = 0; i < HeroConfirmationSequence.FM_FADE_TO_WHITE_TOTAL_TICKS; i++) {
                fmApp.stepAnimationFrameForTesting();
            }
            assertThat(fmApp.uiState().heroConfirmation().phase()).isEqualTo(Phase.WHITE_HOLD);
            assertThat(fmApp.audioController().sfxHistoryForTesting()).containsExactly("select1", "select2");

            // Skip via Esc immediately cancels splash, clears Command Room fade-in, silences SFX, and starts MAIN1.
            fmApp.processKeyDown(Input.Keys.ESCAPE, false);
            fmApp.stepAnimationFrameForTesting();
            assertThat(fmApp.uiState().heroConfirmation().phase()).isEqualTo(Phase.NONE);
            assertThat(fmApp.audioController().activeVoiceCountForTesting()).isZero();
            assertThat(fmApp.audioController().activeMusicPath()).isEqualTo("GRWAR/MAIN1.PIC");
        } finally {
            fmApp.dispose();
        }
    }

    @Test
    @DisplayName("Play Intro on Launch stays sticky when manually enabled via F12 Gameplay tab and stops when disabled")
    void playIntroOnLaunchToggleStaysStickyAcrossLaunches(@TempDir Path tempDir) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = PreferencesPersistence.forFile(prefFile);
        store.save(ApplicationPreferences.defaults()
                .withMediaDirectory(floppyDir)
                .withIntroSeen(true)
                .withWindow(new WindowPreferences(1250, 875, false, WindowPreferences.DEFAULT_SCALING_MODE)));

        Path savesDir = tempDir.resolve("saves");
        var session1 = PlaySession.forMediaTesting(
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
            assertThat(app1.isOpeningIntroActive()).isFalse();
            app1.settingsOverlayForTesting().handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY);
            assertThat(app1.settingsOverlayForTesting().snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
            app1.settingsOverlayForTesting().handleKeyDown(SettingsOverlayKey.CONFIRM);
            assertThat(store.load().gameplay().playIntroOnLaunch()).isTrue();
            assertThat(store.load().introSeen()).isTrue();
        } finally {
            app1.dispose();
        }

        // Next cold launch auto-plays intro and keeps Play Intro on Launch enabled.
        var session2 = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                store.load(),
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(savesDir),
                () -> TEST_SEED);
        var app2 = DesktopApplication.builder(session2, store.load(), store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .autoPlayIntroOnFirstLaunch(true)
                .audioDeviceFactory(noOpDeviceFactory())
                .build();
        try {
            assertThat(app2.isOpeningIntroActive()).isTrue();
            assertThat(store.load().gameplay().playIntroOnLaunch()).isTrue();
            assertThat(app2.settingsOverlayForTesting()
                            .snapshot()
                            .gameplayOptions()
                            .getFirst())
                    .isEqualTo(new GameplayOption(GameplaySetting.PLAY_INTRO_ON_LAUNCH, true));
        } finally {
            app2.dispose();
        }
    }

    private static void startNewGameAndSelectHero(DesktopApplication app, int heroX, int heroY) {
        clickScene(app, 160, 62);
        var nextBtn = DesktopUiLayout.newGameSetup(1000, 700).nextButton();
        app.processPointerObservation(0, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
        app.processPointerObservation(0, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
        clickScene(app, heroX, heroY);
        assertThat(app.session().projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var pt = new SceneViewport(320, 200, 1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(0, pt.x(), pt.y(), 1000, 700);
    }

    private static DesktopAudioController.AudioDeviceFactory noOpDeviceFactory() {
        return (_, _) -> new AudioDevice() {
            @Override
            public boolean isMono() {
                return false;
            }

            @Override
            public void writeSamples(short[] samples, int offset, int numSamples) {}

            @Override
            public void writeSamples(float[] samples, int offset, int numSamples) {}

            @Override
            public int getLatency() {
                return 0;
            }

            @Override
            public void dispose() {}

            @Override
            public void setVolume(float volume) {}

            @Override
            public void pause() {}

            @Override
            public void resume() {}
        };
    }
}
