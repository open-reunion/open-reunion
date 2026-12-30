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
import org.openreunion.desktop.ToolbarTransitionState.ToolbarSpec;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.GameCommand;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class ToolbarPageScrollTransitionTest {
    private static final int[] EXPECTED_NEXT_TOP_ROWS = {
        1, 2, 3, 4, 5, 6, 8, 10, 12, 14, 16, 19, 21, 23, 25, 27, 29, 30, 31, 32, 33
    };
    private static final int[] EXPECTED_PREV_TOP_ROWS = {
        32, 31, 30, 29, 28, 26, 24, 22, 20, 18, 15, 13, 11, 9, 7, 5, 4, 3, 2, 1, 0
    };

    @Test
    @DisplayName(
            "Page-arrow scroll follows exact 21-step row offset curve for both forward and reverse directions and settles on tick 21")
    void scrollFollowsExact21StepCurveBothDirections() {
        var state = new ToolbarTransitionState();
        ToolbarSlots cmdRoom = ColonyScreenHotspots.commandRoomToolbar();
        state.observeToolbar(new ToolbarSpec(cmdRoom, 0, false), false, true);

        state.startPageScroll(cmdRoom, 0, 1, false, true);
        assertThat(state.mode()).isEqualTo(Mode.SCROLL_NEXT);
        assertThat(state.isScrollActive()).isTrue();
        for (int tick = 0; tick < ToolbarTransitionState.SCROLL_TICKS; tick++) {
            assertThat(state.tick()).isEqualTo(tick);
            assertThat(state.scrollTopRow()).as("SCROLL_NEXT tick %d", tick).isEqualTo(EXPECTED_NEXT_TOP_ROWS[tick]);
            state.advanceOneTick();
        }
        assertThat(state.mode()).isEqualTo(Mode.NONE);
        assertThat(state.isScrollActive()).isFalse();

        state.startPageScroll(cmdRoom, 1, 0, false, true);
        assertThat(state.mode()).isEqualTo(Mode.SCROLL_PREV);
        for (int tick = 0; tick < ToolbarTransitionState.SCROLL_TICKS; tick++) {
            assertThat(state.tick()).isEqualTo(tick);
            assertThat(state.scrollTopRow()).as("SCROLL_PREV tick %d", tick).isEqualTo(EXPECTED_PREV_TOP_ROWS[tick]);
            state.advanceOneTick();
        }
        assertThat(state.mode()).isEqualTo(Mode.NONE);
    }

    @Test
    @DisplayName(
            "Mid-scroll observation preserves identical page, cancels when page two disappears, chains to interlace on screen switch, and snaps when disabled")
    void midScrollObservationCancellationChainingAndDisabledMode() {
        var state = new ToolbarTransitionState();
        ToolbarSlots cmdRoom = ColonyScreenHotspots.commandRoomToolbar();
        ToolbarSlots research = SurveyScreenHotspots.researchToolbar();

        state.observeToolbar(new ToolbarSpec(cmdRoom, 0, false), false, true);
        state.startPageScroll(cmdRoom, 0, 1, false, true);
        state.advanceOneTick();
        state.advanceOneTick();

        // Identical observation keeps the active scroll running.
        state.observeToolbar(new ToolbarSpec(cmdRoom, 1, false), false, true);
        assertThat(state.mode()).isEqualTo(Mode.SCROLL_NEXT);
        assertThat(state.tick()).isEqualTo(2);

        // Single-page toolbar cannot scroll.
        state.startPageScroll(research, 0, 1, false, true);
        assertThat(state.mode()).isEqualTo(Mode.NONE);

        // Screen switch mid-scroll chains cleanly to INTERLACE using settled spec as outgoing.
        state.observeToolbar(new ToolbarSpec(cmdRoom, 0, false), true, true);
        state.finish();
        state.startPageScroll(cmdRoom, 0, 1, false, true);
        state.observeToolbar(new ToolbarSpec(research, 0, false), true, true);
        assertThat(state.mode()).isEqualTo(Mode.INTERLACE);
        assertThat(state.fromSpec()).isEqualTo(new ToolbarSpec(cmdRoom, 1, false));
        assertThat(state.toSpec()).isEqualTo(new ToolbarSpec(research, 0, false));

        // Disabled preference snaps immediately without animating.
        state.observeToolbar(new ToolbarSpec(cmdRoom, 0, false), true, false);
        state.startPageScroll(cmdRoom, 0, 1, false, false);
        assertThat(state.mode()).isEqualTo(Mode.NONE);
    }

    @Test
    @DisplayName(
            "Real-media pointer click and NUM_7 trigger 21-step vertical page scroll with 0x02 black seam across icons and arrow, visible cursor, and preserved chrome DAC")
    void realMediaPointerAndKeyboardPageScrollVerifySeamCursorAndDac(@TempDir Path tempDir) throws IOException {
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
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.POINTER, new GameCommand.OpenNewGameSetup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.POINTER, new GameCommand.AdvanceFromNewGameSetup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.POINTER, new GameCommand.SelectHero(HeroId.HERO_ONE)));
            app.uiState().clearHeroConfirmationSplash();
            app.renderCpuFrameForTesting();
            byte[] chromeDacBaseline = app.presenter().dac().snapshotSixBitRange(0x00, 0x36);

            // Pointer click on Page Arrow (x = 304.5, y = 16.5) triggers SCROLL_NEXT.
            app.processPointerObservation(0, 304.5, 16.5, 320, 200);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, 304.5, 16.5, 320, 200);
            app.processPointerObservation(0, 304.5, 16.5, 320, 200);
            assertThat(app.uiState().toolbarPage()).isEqualTo(1);
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.SCROLL_NEXT);

            // Advance 10 ticks -> tick 10: scrollTopRow() == 16 -> seam row at dstRow = 32 - 16 = 16.
            for (int i = 0; i < 10; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().toolbarTransition().scrollTopRow()).isEqualTo(16);

            // Place software cursor over the seam row to confirm cursor stays visible above the black seam.
            app.uiState().updatePointerLocation(10.5, 16.5, 10, 16, true);
            app.renderCpuFrameForTesting();
            var canvas = app.presenter().canvas();
            assertThat(canvas.pixelAt(200, 16)).isEqualTo(ToolbarTransitionState.SCROLL_SEAM_COLOUR);
            assertThat(canvas.pixelAt(304, 16)).isEqualTo(ToolbarTransitionState.SCROLL_SEAM_COLOUR);
            assertThat(IntStream.rangeClosed(10, 20)
                            .anyMatch(x -> canvas.pixelAt(x, 16) != ToolbarTransitionState.SCROLL_SEAM_COLOUR))
                    .isTrue();
            assertThat(app.presenter().dac().snapshotSixBitRange(0x00, 0x36)).isEqualTo(chromeDacBaseline);

            // Remaining 11 ticks settle to Mode.NONE on Page 2.
            for (int i = 0; i < 11; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.NONE);
            assertThat(app.uiState().toolbarPage()).isEqualTo(1);

            // Keyboard NUM_7 triggers SCROLL_PREV back to Page 1.
            app.processKeyDown(Input.Keys.NUM_7, false);
            assertThat(app.uiState().toolbarPage()).isZero();
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.SCROLL_PREV);

            for (int i = 0; i < 10; i++) {
                app.stepAnimationFrameForTesting();
            }
            // Tick 10: scrollTopRow() == 15 -> seam row at dstRow = 32 - 15 = 17.
            assertThat(app.uiState().toolbarTransition().scrollTopRow()).isEqualTo(15);
            app.renderCpuFrameForTesting();
            assertThat(canvas.pixelAt(200, 17)).isEqualTo(ToolbarTransitionState.SCROLL_SEAM_COLOUR);
            assertThat(canvas.pixelAt(304, 17)).isEqualTo(ToolbarTransitionState.SCROLL_SEAM_COLOUR);

            for (int i = 0; i < 11; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.NONE);

            // Turning F12 toggle OFF snaps immediately and disables future page scrolls.
            app.processKeyDown(Input.Keys.NUM_7, false);
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.SCROLL_NEXT);
            app.processKeyDown(Input.Keys.F12, false);
            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.NONE);
            app.processKeyDown(Input.Keys.ESCAPE, false);
            app.processKeyDown(Input.Keys.NUM_7, false);
            assertThat(app.uiState().toolbarPage()).isZero();
            assertThat(app.uiState().toolbarTransition().mode()).isEqualTo(Mode.NONE);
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
