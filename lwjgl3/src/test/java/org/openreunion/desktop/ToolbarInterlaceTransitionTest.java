package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.nio.file.Path;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.ToolbarTransitionState.Mode;
import org.openreunion.desktop.ToolbarTransitionState.RowSource;
import org.openreunion.desktop.ToolbarTransitionState.ToolbarSpec;
import org.openreunion.desktop.settings.GameplayOption;
import org.openreunion.desktop.settings.GameplaySetting;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;

class ToolbarInterlaceTransitionTest {
    @Test
    @DisplayName(
            "Interlace reveal follows exact 2-pass top-down 0x40 wipe and bottom-up restore schedule across 16 ticks")
    void interlaceRevealMatchesTwoPassSchedule() {
        var state = new ToolbarTransitionState();
        var from = new ToolbarSpec(ColonyScreenHotspots.commandRoomToolbar(), 0, false);
        var to = new ToolbarSpec(SurveyScreenHotspots.infoBuyToolbar(), 0, false);

        // First observation seeds without animating.
        state.observeToolbar(from, false, true);
        assertThat(state.mode()).isEqualTo(Mode.NONE);

        // Changing toolbar triggers 16-tick interlace.
        state.observeToolbar(to, true, true);
        assertThat(state.mode()).isEqualTo(Mode.INTERLACE);
        assertThat(state.tick()).isZero();
        assertThat(state.fromSpec()).isEqualTo(from);
        assertThat(state.toSpec()).isEqualTo(to);

        // Tick 0: row 0 = TO, row 1 = 0x40, rows 2..31 = FROM.
        assertThat(state.rowSourceFor(0)).isEqualTo(RowSource.TO);
        assertThat(state.rowSourceFor(1)).isEqualTo(RowSource.FILL_0X40);
        for (int row = 2; row < ToolbarTransitionState.BAR_HEIGHT; row++) {
            assertThat(state.rowSourceFor(row)).as("tick 0 row %d", row).isEqualTo(RowSource.FROM);
        }

        // Advance to tick 7 (last Pass-1 tick): even 0..28 = TO, odd 1..29 = 0x40, rows 30..31 = FROM.
        for (int i = 0; i < 7; i++) {
            state.advanceOneTick();
        }
        assertThat(state.tick()).isEqualTo(7);
        for (int row = 0; row < 30; row++) {
            assertThat(state.rowSourceFor(row))
                    .as("tick 7 row %d", row)
                    .isEqualTo((row & 1) == 0 ? RowSource.TO : RowSource.FILL_0X40);
        }
        assertThat(state.rowSourceFor(30)).isEqualTo(RowSource.FROM);
        assertThat(state.rowSourceFor(31)).isEqualTo(RowSource.FROM);

        // Advance to tick 8 (first Pass-2 tick): all even 0..30 = TO, row 31 = TO, odd 1..29 = 0x40.
        state.advanceOneTick();
        assertThat(state.tick()).isEqualTo(8);
        for (int row = 0; row < ToolbarTransitionState.BAR_HEIGHT; row++) {
            RowSource expected = ((row & 1) == 0 || row == 31) ? RowSource.TO : RowSource.FILL_0X40;
            assertThat(state.rowSourceFor(row)).as("tick 8 row %d", row).isEqualTo(expected);
        }

        // Advance to tick 15 (last Pass-2 tick): only row 1 remains 0x40.
        for (int i = 0; i < 7; i++) {
            state.advanceOneTick();
        }
        assertThat(state.tick()).isEqualTo(15);
        assertThat(state.rowSourceFor(1)).isEqualTo(RowSource.FILL_0X40);
        for (int row = 0; row < ToolbarTransitionState.BAR_HEIGHT; row++) {
            if (row != 1) {
                assertThat(state.rowSourceFor(row)).as("tick 15 row %d", row).isEqualTo(RowSource.TO);
            }
        }

        // Tick 16 settles to Mode.NONE.
        state.advanceOneTick();
        assertThat(state.mode()).isEqualTo(Mode.NONE);
    }

    @Test
    @DisplayName(
            "Rapid re-observation chains from clean target spec without baking mid-interlace scanlines, and disabled toggle snaps immediately")
    void rapidChainingAndDisabledModeWorkCleanly() {
        var state = new ToolbarTransitionState();
        var cmdRoom = new ToolbarSpec(ColonyScreenHotspots.commandRoomToolbar(), 0, false);
        var infoBuy = new ToolbarSpec(SurveyScreenHotspots.infoBuyToolbar(), 0, false);
        var research = new ToolbarSpec(SurveyScreenHotspots.researchToolbar(), 0, false);

        state.observeToolbar(cmdRoom, false, true);
        state.observeToolbar(infoBuy, true, true);
        state.advanceOneTick();
        state.advanceOneTick();
        // Repeating observation with identical state is idempotent.
        state.observeToolbar(infoBuy, false, true);
        assertThat(state.tick()).isEqualTo(2);

        // Chaining to Research uses clean infoBuy as outgoing spec.
        state.observeToolbar(research, true, true);
        assertThat(state.mode()).isEqualTo(Mode.INTERLACE);
        assertThat(state.tick()).isZero();
        assertThat(state.fromSpec()).isEqualTo(infoBuy);
        assertThat(state.toSpec()).isEqualTo(research);

        // Disabled preference snaps cleanly without animating.
        state.observeToolbar(cmdRoom, true, false);
        assertThat(state.mode()).isEqualTo(Mode.NONE);

        // Reset clears settled spec so next screen starts silently.
        state.reset();
        state.observeToolbar(infoBuy, true, true);
        assertThat(state.mode()).isEqualTo(Mode.NONE);

        // Page-only change on identical slots does not start interlace.
        state.observeToolbar(cmdRoom, true, true);
        state.finish();
        var cmdRoomPageTwo = new ToolbarSpec(ColonyScreenHotspots.commandRoomToolbar(), 1, false);
        state.observeToolbar(cmdRoomPageTwo, false, true);
        assertThat(state.mode()).isEqualTo(Mode.NONE);

        // Same-tick pre-render coalescing retains original outgoing spec (cmdRoom -> advisor).
        var commanders = new ToolbarSpec(ColonyScreenHotspots.commandersToolbar(), 0, false);
        var advisor = new ToolbarSpec(ColonyScreenHotspots.advisorToolbar(true), 0, false);
        state.observeToolbar(commanders, true, true);
        assertThat(state.mode()).isEqualTo(Mode.INTERLACE);
        state.observeToolbar(advisor, false, true);
        assertThat(state.mode()).isEqualTo(Mode.INTERLACE);
        assertThat(state.fromSpec()).isEqualTo(cmdRoomPageTwo);
        assertThat(state.toSpec()).isEqualTo(advisor);

        // Once rendered, a subsequent change chains from the new outgoing spec.
        state.markRendered();
        state.observeToolbar(infoBuy, true, true);
        assertThat(state.fromSpec()).isEqualTo(advisor);
        assertThat(state.toSpec()).isEqualTo(infoBuy);
    }

    @Test
    @DisplayName(
            "Real-media screen switch renders exact 0x40 interlaced rows, keeps cursor visible, preserves chrome DAC, and respects F12 live toggle")
    void realMediaToolbarInterlacePixelsCursorDacAndLiveToggle(@TempDir Path tempDir) throws IOException {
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
            // Enter Command Room through DesktopApplication so hero splash suppresses startup fade.
            app.dispatchFromUi(new GameCommand.OpenNewGameSetup());
            app.dispatchFromUi(new GameCommand.AdvanceFromNewGameSetup());
            app.dispatchFromUi(new GameCommand.SelectHero(HeroId.HERO_ONE));
            app.uiState().clearHeroConfirmationSplash();
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.NONE);
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(SceneFadeTransitionState.Phase.NONE);
            byte[] chromeDacBaseline = app.presenter().dac().snapshotSixBitRange(0x00, 0x36);

            // Switch Command Room -> Research via toolbar slot 1 (x = 72, y = 16).
            app.processPointerObservation(0, 72.5, 16.5, 320, 200);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, 72.5, 16.5, 320, 200);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.INTERLACE);

            // Position software cursor over row 1 (inside the interlaced band) to confirm it stays visible.
            app.uiState().updatePointerLocation(10.5, 1.5, 10, 1, true);
            app.renderCpuFrameForTesting();
            var canvas = app.presenter().canvas();
            // Tick 0: row 1 is 0x40 across toolbar excluding cursor area.
            assertThat(canvas.pixelAt(200, 1)).isEqualTo(ToolbarTransitionState.INTERLACE_FILL_COLOUR);
            // Cursor sprite at (10, 1) draws non-0x40 visible ink within its 11-pixel horizontal span.
            assertThat(IntStream.rangeClosed(10, 20)
                            .anyMatch(x -> canvas.pixelAt(x, 1) != ToolbarTransitionState.INTERLACE_FILL_COLOUR))
                    .isTrue();
            // Protected chrome DAC remains byte-identical.
            assertThat(app.presenter().dac().snapshotSixBitRange(0x00, 0x36)).isEqualTo(chromeDacBaseline);

            // Advance 8 ticks into Pass 2: row 31 is restored (not 0x40), row 1 is still 0x40.
            for (int i = 0; i < 8; i++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(canvas.pixelAt(200, 1)).isEqualTo(ToolbarTransitionState.INTERLACE_FILL_COLOUR);
            assertThat(canvas.pixelAt(200, 31)).isNotEqualTo(ToolbarTransitionState.INTERLACE_FILL_COLOUR);

            // Advance remaining 8 ticks to settle.
            for (int i = 0; i < 8; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.NONE);
            app.renderCpuFrameForTesting();
            assertThat(canvas.pixelAt(200, 1)).isNotEqualTo(ToolbarTransitionState.INTERLACE_FILL_COLOUR);

            // Trigger another interlace (Back to Command Room), then toggle Interlaced Toolbar OFF via F12 -> Right ->
            // Enter.
            app.processPointerObservation(0, 24.5, 16.5, 320, 200);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, 24.5, 16.5, 320, 200);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.INTERLACE);

            app.processKeyDown(Input.Keys.F12, false);
            app.processKeyDown(Input.Keys.RIGHT, false);
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(app.settingsOverlayForTesting().snapshot().gameplayOptions())
                    .containsExactly(
                            new GameplayOption(GameplaySetting.TOOLBAR_INTERLACE, false),
                            new GameplayOption(GameplaySetting.TOOLBAR_PAGE_SCROLL, true),
                            new GameplayOption(GameplaySetting.SCREEN_FADES, true));
            assertThat(store.load().isClassicToolbarInterlaceEnabled()).isFalse();
            assertThat(store.load().isClassicToolbarPageScrollEnabled()).isTrue();
            assertThat(store.load().isClassicScreenFadesEnabled()).isTrue();
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.NONE);

            // Subsequent screen switch skips interlace while leaving Screen Fades active.
            app.processKeyDown(Input.Keys.ESCAPE, false);
            app.uiState().finishScreenTransitions();
            app.processPointerObservation(0, 72.5, 16.5, 320, 200);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, 72.5, 16.5, 320, 200);
            assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.NONE);
            assertThat(app.uiState().sceneFadeTransition().phase()).isEqualTo(SceneFadeTransitionState.Phase.FADE_OUT);
        } finally {
            app.dispose();
        }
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
