package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.SceneFadeTransitionState.FadeScope;
import org.openreunion.desktop.SceneFadeTransitionState.Phase;
import org.openreunion.desktop.ToolbarTransitionState.Mode;
import org.openreunion.desktop.settings.GameplayOption;
import org.openreunion.desktop.settings.GameplaySetting;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.HeroId;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.ui.input.PointerButtons;

class SceneFadeTransitionTest {
    @Test
    @DisplayName(
            "Scene fade state machine follows 5-tick fade-out and 5-tick fade-in curve, chains smoothly, coalesces pre-render scopes, and preserves clean snapshot across finish")
    void stateMachineCurveChainingCoalescingAndLifecycle() {
        var fade = new SceneFadeTransitionState();
        var canvas = new IndexedCanvas();
        var dac = new VgaDac();

        // Without a clean snapshot, startFade jumps directly to FADE_IN.
        fade.startFade(FadeScope.FULL_SCREEN, true);
        assertThat(fade.phase()).isEqualTo(Phase.FADE_IN);
        assertThat(fade.scope()).isEqualTo(FadeScope.FULL_SCREEN);
        assertThat(fade.hasOutgoingSnapshot()).isFalse();
        assertThat(fade.currentBrightness()).isCloseTo(0.0, within(1e-9));

        // Capture a clean frame and settle.
        canvas.clear(0x55);
        byte[] pal = new byte[VgaDac.ENTRY_COUNT * 3];
        pal[0x55 * 3] = 50;
        dac.loadSixBitPalette(pal);
        fade.finish();
        assertThat(fade.phase()).isEqualTo(Phase.NONE);
        fade.captureCleanFrame(canvas, dac);
        assertThat(fade.hasCleanSnapshot()).isTrue();

        // Full 5-tick fade-out: 0.8, 0.6, 0.4, 0.2, 0.0.
        fade.startFade(FadeScope.INFO_BUY_PANEL, true);
        assertThat(fade.phase()).isEqualTo(Phase.FADE_OUT);
        assertThat(fade.scope()).isEqualTo(FadeScope.INFO_BUY_PANEL);
        // Same-tick pre-render coalescing widens two distinct sub-panel scopes to SCENE_VIEWPORT.
        fade.startFade(FadeScope.COMMANDERS_PORTRAITS, true);
        assertThat(fade.scope()).isEqualTo(FadeScope.SCENE_VIEWPORT);
        // Same-tick pre-render coalescing promotes SCENE_VIEWPORT to FULL_SCREEN.
        fade.startFade(FadeScope.FULL_SCREEN, true);
        assertThat(fade.scope()).isEqualTo(FadeScope.FULL_SCREEN);

        double[] expectedOut = {0.8, 0.6, 0.4, 0.2, 0.0};
        for (int i = 0; i < SceneFadeTransitionState.FADE_OUT_TICKS; i++) {
            assertThat(fade.phase()).isEqualTo(Phase.FADE_OUT);
            assertThat(fade.tick()).isEqualTo(i);
            assertThat(fade.currentBrightness()).isCloseTo(expectedOut[i], within(1e-9));
            fade.advanceOneTick();
        }

        // Full 5-tick fade-in: 0.0, 0.2, 0.4, 0.6, 0.8 -> settled NONE (1.0).
        double[] expectedIn = {0.0, 0.2, 0.4, 0.6, 0.8};
        for (int i = 0; i < SceneFadeTransitionState.FADE_IN_TICKS; i++) {
            assertThat(fade.phase()).isEqualTo(Phase.FADE_IN);
            assertThat(fade.tick()).isEqualTo(i);
            assertThat(fade.currentBrightness()).isCloseTo(expectedIn[i], within(1e-9));
            fade.advanceOneTick();
        }
        assertThat(fade.phase()).isEqualTo(Phase.NONE);
        assertThat(fade.currentBrightness()).isCloseTo(1.0, within(1e-9));

        // Chaining from mid-FADE_IN starts FADE_OUT from current brightness (0.4 -> 0.32 on tick 0).
        fade.startFade(FadeScope.SCENE_VIEWPORT, true);
        for (int i = 0; i < SceneFadeTransitionState.FADE_OUT_TICKS + 2; i++) {
            fade.advanceOneTick();
        }
        assertThat(fade.phase()).isEqualTo(Phase.FADE_IN);
        assertThat(fade.currentBrightness()).isCloseTo(0.4, within(1e-9));
        fade.startFade(FadeScope.SCENE_VIEWPORT, true);
        assertThat(fade.phase()).isEqualTo(Phase.FADE_OUT);
        assertThat(fade.currentBrightness()).isCloseTo(0.32, within(1e-9));

        // Chaining at brightness 0.0 jumps directly to FADE_IN.
        for (int i = 0; i < SceneFadeTransitionState.FADE_OUT_TICKS - 1; i++) {
            fade.advanceOneTick();
        }
        assertThat(fade.currentBrightness()).isCloseTo(0.0, within(1e-9));
        fade.startFade(FadeScope.SCENE_VIEWPORT, true);
        assertThat(fade.phase()).isEqualTo(Phase.FADE_IN);

        // finish() retains clean snapshot while reset() clears it.
        fade.finish();
        assertThat(fade.hasCleanSnapshot()).isTrue();
        fade.reset();
        assertThat(fade.hasCleanSnapshot()).isFalse();

        // Disabled toggle settles immediately.
        fade.captureCleanFrame(canvas, dac);
        fade.startFade(FadeScope.SCENE_VIEWPORT, false);
        assertThat(fade.phase()).isEqualTo(Phase.NONE);
    }

    @Test
    @DisplayName(
            "Real-media Tier A/B fades overlap toolbar interlace, isolate sub-panel DAC ranges, preserve alert flash, yield to Hero reveal, and honour Option A interruption")
    void realMediaTierATierBYieldingAndOptionAInterruption(@TempDir Path tempDir) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path prefsFile = tempDir.resolve("preferences.json");
        var store = PreferencesPersistence.forFile(prefsFile);
        var prefs = ApplicationPreferences.defaults()
                .withIntroSeen(true)
                .withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true))
                .withMediaDirectory(floppyDir);
        store.save(prefs);

        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                12345L,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> 12345L);
        var app = DesktopApplication.builder(session, prefs, store)
                .allowScreenTransitions(true)
                .audioDeviceFactory(noOpDeviceFactory())
                .build();
        try {
            // Seed Entry Menu cleanly, then switch ENTRY_MENU -> ENTRY_DISK (FULL_SCREEN 0x00..0xFF).
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.NONE);
            clickScene(app, 163, 90);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.FADE_OUT);
            assertThat(app.uiState().sceneFadeTransition().scope()).isEqualTo(FadeScope.FULL_SCREEN);
            app.uiState().finishScreenTransitions();

            // Hero Selection -> Command Room yields to HeroConfirmationSequence.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.POINTER, new GameCommand.ReturnToEntryMenu()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.POINTER, new GameCommand.OpenNewGameSetup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.POINTER, new GameCommand.AdvanceFromNewGameSetup()));
            app.renderCpuFrameForTesting();
            app.dispatchFromUi(new GameCommand.SelectHero(HeroId.HERO_ONE));
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().heroConfirmationSplash()).isEqualTo(HeroId.HERO_ONE);
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.NONE);
            app.uiState().clearHeroConfirmationSplash();
            app.renderCpuFrameForTesting();
            byte[] chromeDacBaseline = app.presenter().dac().snapshotSixBitRange(0x00, 0x36);

            // Tier A switch: Command Room -> Research overlaps toolbar interlace and SCENE_VIEWPORT fade.
            app.uiState().triggerAlertFlash();
            for (int i = 0; i < 30; i++) {
                app.stepAnimationFrameForTesting();
            }
            app.uiState().updatePointerLocation(10.5, 10.5, 10, 10, true);
            app.renderCpuFrameForTesting();
            byte[] commandRoomSceneBaseline =
                    app.presenter().canvas().snapshotRegion(1, 50, IndexedCanvas.WIDTH - 2, 149);

            clickScene(app, 72, 16);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.INTERLACE);
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.FADE_OUT);
            assertThat(app.uiState().sceneFadeTransition().scope()).isEqualTo(FadeScope.SCENE_VIEWPORT);

            app.uiState().updatePointerLocation(10.5, 10.5, 10, 10, true);
            app.renderCpuFrameForTesting();
            // Outgoing Command Room scene interior stays on screen during FADE_OUT while chrome DAC is preserved.
            assertThat(app.presenter().canvas().snapshotRegion(1, 50, IndexedCanvas.WIDTH - 2, 149))
                    .isEqualTo(commandRoomSceneBaseline);
            assertThat(app.presenter().dac().snapshotSixBitRange(0x00, 0x36)).isEqualTo(chromeDacBaseline);
            // Slot-0 alert flash survives 0x40..0xFE scaling.
            assertThat(app.presenter().dac().sixBitChannel(0, 0)).isGreaterThan(0);

            // Option A: scene click during FADE_OUT snaps both transitions and consumes click.
            clickScene(app, 160, 120);
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.NONE);
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.NONE);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);

            // Return to Command Room via toolbar click during FADE_OUT (snap-and-dispatch immediately).
            clickScene(app, 160, 120);
            app.renderCpuFrameForTesting();
            app.dispatchFromUi(new GameCommand.OpenStarMap());
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.FADE_OUT);
            // Clicking BACK_TO_MAIN toolbar slot (x=24, y=16) during FADE_OUT snaps & dispatches immediately.
            clickScene(app, 24, 16);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.FADE_OUT);

            // Advance 5 ticks into FADE_IN: pressing a gameplay key snaps and dispatches immediately.
            for (int i = 0; i < SceneFadeTransitionState.FADE_OUT_TICKS; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.FADE_IN);
            app.processKeyDown(Input.Keys.F3, false);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.FADE_OUT);
            app.uiState().finishScreenTransitions();
            app.renderCpuFrameForTesting();

            // Tier B: Star Map zoom triggers SCENE_VIEWPORT fade.
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p5");
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.FADE_OUT);
            assertThat(app.uiState().sceneFadeTransition().scope()).isEqualTo(FadeScope.SCENE_VIEWPORT);
            app.uiState().finishScreenTransitions();

            // Tier B: Info-Buy Picture <-> Info uses INFO_BUY_PANEL (0x60..0xF6); SELECT list does NOT fade.
            app.dispatchFromUi(new GameCommand.OpenInfoBuy());
            app.uiState().finishScreenTransitions();
            app.renderCpuFrameForTesting();
            byte[] infoFrameBaseline = app.presenter().dac().snapshotSixBitRange(0x40, 0x5F);
            byte[] infoSelectBaseline = app.presenter().dac().snapshotSixBitRange(0xF9, 0xFE);

            app.uiState().survey().setInfoBuyListMode(true);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.NONE);
            app.uiState().survey().setInfoBuyListMode(false);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.NONE);

            app.uiState().survey().setInfoBuyShowPicture(true);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.FADE_OUT);
            assertThat(app.uiState().sceneFadeTransition().scope()).isEqualTo(FadeScope.INFO_BUY_PANEL);
            assertThat(app.presenter().dac().snapshotSixBitRange(0x40, 0x5F)).isEqualTo(infoFrameBaseline);
            assertThat(app.presenter().dac().snapshotSixBitRange(0xF9, 0xFE)).isEqualTo(infoSelectBaseline);
            app.uiState().finishScreenTransitions();

            // Tier B: Commanders role switch uses COMMANDERS_PORTRAITS (0x40..0xCF).
            app.dispatchFromUi(new GameCommand.OpenPersonnel());
            app.uiState().enterCommandersFromRoom();
            app.uiState().finishScreenTransitions();
            app.renderCpuFrameForTesting();
            byte[] commandersFrameBaseline = app.presenter().dac().snapshotSixBitRange(0xD0, 0xEF);
            byte[] commandersBioBaseline = app.presenter().dac().snapshotSixBitRange(0xF9, 0xFE);

            clickScene(app, 120, 16);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.FADE_OUT);
            assertThat(app.uiState().sceneFadeTransition().scope()).isEqualTo(FadeScope.COMMANDERS_PORTRAITS);
            assertThat(app.presenter().dac().snapshotSixBitRange(0xD0, 0xEF)).isEqualTo(commandersFrameBaseline);
            assertThat(app.presenter().dac().snapshotSixBitRange(0xF9, 0xFE)).isEqualTo(commandersBioBaseline);
            app.uiState().finishScreenTransitions();

            // Tier B: Planet Info mode switch uses SCENE_VIEWPORT.
            app.dispatchFromUi(new GameCommand.OpenColonyInfo());
            app.uiState().finishScreenTransitions();
            app.renderCpuFrameForTesting();
            app.uiState().setColonyInfoMode(3);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().sceneFadeTransition().scope()).isEqualTo(FadeScope.SCENE_VIEWPORT);
            app.uiState().finishScreenTransitions();

            // Tier B: Colony Surface <-> Mine uses SCENE_VIEWPORT.
            app.dispatchFromUi(new GameCommand.OpenColonySurface());
            app.uiState().finishScreenTransitions();
            app.renderCpuFrameForTesting();
            app.uiState().setSurfaceShowingMine(true);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().sceneFadeTransition().scope()).isEqualTo(FadeScope.SCENE_VIEWPORT);
            app.uiState().finishScreenTransitions();

            // Tier B: Credits subscreen uses SCENE_VIEWPORT.
            app.dispatchFromUi(new GameCommand.OpenCampaignDisk());
            app.uiState().finishScreenTransitions();
            app.renderCpuFrameForTesting();
            app.uiState().survey().setCreditsSubscreenActive(true);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().sceneFadeTransition().scope()).isEqualTo(FadeScope.SCENE_VIEWPORT);
            app.uiState().finishScreenTransitions();

            // Option A: scene click during FADE_OUT on Command Room consumes click (does not open Research).
            app.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.FADE_OUT);
            clickScene(app, 60, 100);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.NONE);

            // Scene click during FADE_IN snaps and dispatches immediately.
            app.dispatchFromUi(new GameCommand.OpenResearch());
            app.renderCpuFrameForTesting();
            app.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
            app.renderCpuFrameForTesting();
            for (int i = 0; i < SceneFadeTransitionState.FADE_OUT_TICKS; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.FADE_IN);
            clickScene(app, 60, 100);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Real-media F12 UI Screen Fades toggle disables fades live while leaving toolbar interlace and page scroll enabled")
    void realMediaScreenFadesToggleDisablesFadesWithoutDisablingInterlace(@TempDir Path tempDir) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path prefsFile = tempDir.resolve("preferences.json");
        var store = PreferencesPersistence.forFile(prefsFile);
        var prefs = ApplicationPreferences.defaults()
                .withIntroSeen(true)
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(floppyDir);
        store.save(prefs);

        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                12345L,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> 12345L);
        var app = DesktopApplication.builder(session, prefs, store)
                .allowScreenTransitions(true)
                .audioDeviceFactory(noOpDeviceFactory())
                .build();
        try {
            app.dispatchFromUi(new GameCommand.OpenNewGameSetup());
            app.dispatchFromUi(new GameCommand.AdvanceFromNewGameSetup());
            app.dispatchFromUi(new GameCommand.SelectHero(HeroId.HERO_ONE));
            app.uiState().clearHeroConfirmationSplash();
            app.renderCpuFrameForTesting();

            app.processKeyDown(Input.Keys.F12, false);
            app.processKeyDown(Input.Keys.RIGHT, false);
            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(app.settingsOverlayForTesting().snapshot().gameplayOptions())
                    .containsExactly(
                            new GameplayOption(GameplaySetting.TOOLBAR_INTERLACE, true),
                            new GameplayOption(GameplaySetting.TOOLBAR_PAGE_SCROLL, true),
                            new GameplayOption(GameplaySetting.SCREEN_FADES, false));
            assertThat(store.load().isClassicToolbarInterlaceEnabled()).isTrue();
            assertThat(store.load().isClassicToolbarPageScrollEnabled()).isTrue();
            assertThat(store.load().isClassicScreenFadesEnabled()).isFalse();

            app.processKeyDown(Input.Keys.ESCAPE, false);
            clickScene(app, 72, 16);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(Phase.NONE);
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.INTERLACE);
        } finally {
            app.dispose();
        }
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        app.processPointerObservation(0, sx + 0.5, sy + 0.5, 320, 200);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, sx + 0.5, sy + 0.5, 320, 200);
        app.processPointerObservation(0, sx + 0.5, sy + 0.5, 320, 200);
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
