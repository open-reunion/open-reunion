package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.GL20;
import java.lang.reflect.Proxy;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionId;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;

class PresentationClockTest {

    @ParameterizedTest(name = "{0} Hz")
    @ValueSource(ints = {30, 60, 70, 120, 144, 240})
    @DisplayName("PresentationClock yields identical 60 Hz tick totals across simulated display refresh rates")
    void presentationClockYieldsIdenticalSixtyHzTickTotalsAcrossRefreshRates(int fps) {
        var clock = new PresentationClock();
        double dt = 1.0 / fps;
        int ticksInOneSecond = 0;
        for (int frame = 0; frame < fps; frame++) {
            ticksInOneSecond += clock.consumeTicks(dt);
        }
        assertThat(ticksInOneSecond).isEqualTo(60);
        assertThat(clock.accumulatorSeconds())
                .isGreaterThanOrEqualTo(0.0)
                .isLessThan(PresentationClock.FIXED_STEP_SECONDS);

        int ticksInRemainingNineSeconds = 0;
        for (int frame = 0; frame < fps * 9; frame++) {
            ticksInRemainingNineSeconds += clock.consumeTicks(dt);
        }
        assertThat(ticksInOneSecond + ticksInRemainingNineSeconds).isEqualTo(600);
        assertThat(clock.accumulatorSeconds())
                .isGreaterThanOrEqualTo(0.0)
                .isLessThan(PresentationClock.FIXED_STEP_SECONDS);
    }

    @Test
    @DisplayName("PresentationClock ignores zero, negative, NaN, and infinite deltas without corrupting remainder")
    void presentationClockIgnoresInvalidDeltasWithoutCorruptingRemainder() {
        var clock = new PresentationClock();
        assertThat(clock.consumeTicks(0.010)).isZero();
        assertThat(clock.accumulatorSeconds()).isCloseTo(0.010, within(1e-12));

        assertThat(clock.consumeTicks(0.0)).isZero();
        assertThat(clock.consumeTicks(-0.016)).isZero();
        assertThat(clock.consumeTicks(Double.NaN)).isZero();
        assertThat(clock.consumeTicks(Double.POSITIVE_INFINITY)).isZero();
        assertThat(clock.consumeTicks(Double.NEGATIVE_INFINITY)).isZero();
        assertThat(clock.accumulatorSeconds()).isCloseTo(0.010, within(1e-12));

        assertThat(clock.consumeTicks(0.010)).isEqualTo(1);
        assertThat(clock.accumulatorSeconds()).isCloseTo(0.020 - PresentationClock.FIXED_STEP_SECONDS, within(1e-12));
    }

    @Test
    @DisplayName("PresentationClock clamps spiral catch-up deltas at 0.1 s and preserves exact sub-step boundaries")
    void presentationClockClampsCatchUpDeltasAndPreservesSubStepBoundary() {
        var clock = new PresentationClock();
        assertThat(clock.consumeTicks(1.5)).isEqualTo(6);
        assertThat(clock.accumulatorSeconds()).isCloseTo(0.0, within(1e-12));

        assertThat(clock.consumeTicks(PresentationClock.MAX_FRAME_DELTA_SECONDS))
                .isEqualTo(6);
        assertThat(clock.accumulatorSeconds()).isCloseTo(0.0, within(1e-12));

        assertThat(clock.consumeTicks(0.0999)).isEqualTo(5);
        assertThat(clock.accumulatorSeconds())
                .isCloseTo(0.0999 - (5 * PresentationClock.FIXED_STEP_SECONDS), within(1e-12));

        clock.reset();
        double withinTolerance = PresentationClock.FIXED_STEP_SECONDS - 5e-13;
        assertThat(clock.consumeTicks(withinTolerance)).isEqualTo(1);
        assertThat(clock.accumulatorSeconds()).isZero();

        clock.reset();
        double justBelowTolerance = PresentationClock.FIXED_STEP_SECONDS - 2e-12;
        assertThat(clock.consumeTicks(justBelowTolerance)).isZero();
        assertThat(clock.accumulatorSeconds()).isCloseTo(justBelowTolerance, within(1e-15));
        assertThat(clock.consumeTicks(PresentationClock.MAX_FRAME_DELTA_SECONDS))
                .isEqualTo(6);

        clock.reset();
        double nearBoundaryRemainder = Math.nextDown(PresentationClock.FIXED_STEP_SECONDS - 1e-12);
        assertThat(clock.consumeTicks(nearBoundaryRemainder)).isZero();
        assertThat(clock.consumeTicks(PresentationClock.MAX_FRAME_DELTA_SECONDS))
                .isEqualTo(7);
        assertThat(clock.accumulatorSeconds()).isZero();

        assertThat(clock.consumeTicks(10.0)).isEqualTo(6);
        assertThat(clock.accumulatorSeconds()).isCloseTo(0.0, within(1e-12));

        double justBelowStep = PresentationClock.FIXED_STEP_SECONDS - 1e-6;
        assertThat(clock.consumeTicks(justBelowStep)).isZero();
        assertThat(clock.accumulatorSeconds()).isCloseTo(justBelowStep, within(1e-12));

        assertThat(clock.consumeTicks(2e-6)).isEqualTo(1);
        assertThat(clock.accumulatorSeconds()).isCloseTo(1e-6, within(1e-11));
    }

    @Test
    @DisplayName("PresentationClock reset clears remainder while preserving deterministic fixed-step smoke mode")
    void presentationClockResetClearsRemainderWhilePreservingFixedStepMode() {
        var clock = new PresentationClock();
        assertThat(clock.consumeFrameTicks(0.012)).isZero();
        assertThat(clock.accumulatorSeconds()).isCloseTo(0.012, within(1e-12));

        clock.reset();
        assertThat(clock.accumulatorSeconds()).isZero();
        assertThat(clock.isFixedStepMode()).isFalse();

        clock.useFixedStepMode();
        assertThat(clock.isFixedStepMode()).isTrue();
        assertThat(clock.consumeFrameTicks(0.001)).isEqualTo(1);
        assertThat(clock.consumeFrameTicks(0.5)).isEqualTo(1);
        assertThat(clock.consumeFrameTicks(Double.NaN)).isEqualTo(1);

        clock.reset();
        assertThat(clock.accumulatorSeconds()).isZero();
        assertThat(clock.isFixedStepMode()).isTrue();
        assertThat(clock.consumeFrameTicks(0.0)).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "DesktopUiState and PresentationClock reset all timers, blinks, editors, modals, and tracks on session replacement")
    void desktopUiStateAndClockResetTimersAndTracksOnSessionReplacement() {
        var ui = new DesktopUiState();
        var clock = new PresentationClock();
        SessionId firstSession = SessionId.generate();
        SessionId secondSession = SessionId.generate();

        ui.syncScreenTransition(firstSession, NavigationScreen.COMMAND_ROOM);
        ui.triggerAlertFlash();
        for (int t = 0; t < 244; t++) {
            assertThat(ui.alertFlashStep()).isBetween(1, 61);
            ui.advanceFrameTimers();
        }
        assertThat(ui.alertFlashStep()).isEqualTo(-1);

        // Advance to tick 300 (multiple of 20 and 50) so all blink counters realign while toggle light phase is 1.
        for (int t = 244; t < 300; t++) {
            ui.advanceFrameTimers();
        }

        ui.showLocalModal("test-modal", List.of("Test modal line"));
        ui.syncDiscoveryPrompt("disc-1");
        assertThat(ui.discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.ANNOUNCEMENT);
        ui.advanceDiscoveryToNaming("disc-1", "EDEN");
        assertThat(ui.discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.NAMING);
        ui.appendInlineChar('X');
        ui.syncTypewriter("bar:1:1:0", "a".repeat(200));
        for (int t = 0; t < 175; t++) {
            ui.advanceFrameTimers();
        }
        ui.triggerCreditsFlash();
        ui.triggerStatusMessage("Test alert", 12);
        ui.triggerAlertFlash();
        ui.triggerDiskButton(1);
        clock.consumeTicks(0.012);

        assertThat(ui.animTick()).isEqualTo(475);
        assertThat(ui.isCreditsFlashActive()).isTrue();
        assertThat(ui.statusFlashMessage()).isEqualTo("Test alert");
        assertThat(ui.alertFlashStep()).isBetween(1, 61);
        assertThat(ui.isSurfaceBlinkOn()).isFalse();
        assertThat(ui.isModalBlinkPromptVisible()).isFalse();
        assertThat(ui.isInlineUnderlineLit()).isFalse();
        assertThat(ui.inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME);
        assertThat(ui.inlineText()).isEqualTo("EDENX");
        assertThat(ui.localModal()).isNotNull();
        assertThat(ui.isTypewriterTyping()).isTrue();
        assertThat(ui.commandRoomRadarFrame()).isPositive();
        assertThat(ui.commandRoomMonitorFrame()).isPositive();
        assertThat(ui.commandRoomLeftLightStep()).isPositive();
        assertThat(ui.commandRoomToggleLightPhase()).isEqualTo(1);
        assertThat(ui.surfaceTerrainFrameIndex()).isPositive();

        boolean replaced = ui.syncScreenTransition(secondSession, NavigationScreen.COMMAND_ROOM);
        assertThat(replaced).isTrue();
        clock.reset();

        assertThat(clock.accumulatorSeconds()).isZero();
        assertThat(ui.animTick()).isZero();
        assertThat(ui.isCreditsFlashActive()).isFalse();
        assertThat(ui.statusFlashMessage()).isEmpty();
        assertThat(ui.alertFlashStep()).isEqualTo(-1);
        assertThat(ui.isSurfaceBlinkOn()).isTrue();
        assertThat(ui.isModalBlinkPromptVisible()).isTrue();
        assertThat(ui.isInlineUnderlineLit()).isTrue();
        assertThat(ui.localModal()).isNull();
        assertThat(ui.inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);
        assertThat(ui.inlineText()).isEmpty();
        assertThat(ui.isTypewriterTyping()).isFalse();
        assertThat(ui.commandRoomLeftLightStep()).isZero();
        assertThat(ui.commandRoomToggleLightPhase()).isZero();
        assertThat(ui.commandRoomRadarFrame()).isZero();
        assertThat(ui.commandRoomMonitorFrame()).isZero();
        assertThat(ui.commandRoomBuilderDoorFrame()).isZero();
        assertThat(ui.surfaceTerrainFrameIndex()).isZero();
        for (int i = 0; i < DesktopSceneAnimations.SPACE_LOCAL_BAR_ANIMS.size(); i++) {
            assertThat(ui.spaceLocalFrameIndex(i)).isZero();
        }
        assertThat(ui.diskTrayFrameIndex()).isEqualTo(22);

        // Re-surfacing the same discovery notice ID on the new session must restart at ANNOUNCEMENT and clean text on
        // NAMING.
        ui.syncDiscoveryPrompt("disc-1");
        assertThat(ui.discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.ANNOUNCEMENT);
        ui.advanceDiscoveryToNaming("disc-1", "EDEN");
        assertThat(ui.inlineText()).isEqualTo("EDEN");
    }

    @Test
    @DisplayName(
            "Render-frame pointer validation and discrete inputs decouple from 60 Hz continuous hold stepping across 0-tick and multi-tick frames")
    void renderFramePointerValidationDecouplesFromSixtyHzContinuousHoldStepping(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                62L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));

            var clockPt = new SceneViewport(320, 200, 1000, 700).sceneToViewport(260.5, 40.5);
            DesktopInputRouter input = app.inputRouter();

            // Sync UI screen state and arm release gate, then press right mouse once -> initiates CLOCK_FAST (1 hour).
            app.processPointerObservation(0, clockPt.x(), clockPt.y(), 1000, 700);
            input.processPointerFrame(
                    app,
                    session.projection(),
                    app.uiState(),
                    PointerButtons.RIGHT_BUTTON_BIT,
                    false,
                    clockPt.x(),
                    clockPt.y(),
                    1000,
                    700);
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.CLOCK_FAST);
            assertThat(((CampaignView.Active) session.projection().campaign()).elapsedHours())
                    .isEqualTo(1L);

            // Simulated 0-tick render frame: processPointerFrame validates hold without stepping extra hours.
            input.processPointerFrame(
                    app,
                    session.projection(),
                    app.uiState(),
                    PointerButtons.RIGHT_BUTTON_BIT,
                    false,
                    clockPt.x(),
                    clockPt.y(),
                    1000,
                    700);
            assertThat(((CampaignView.Active) session.projection().campaign()).elapsedHours())
                    .isEqualTo(1L);

            // Simulated 2-tick catch-up frame (e.g. 30 Hz): 2 steps of stepContinuousPointerHold advance 2 hours.
            for (int t = 0; t < 2; t++) {
                input.stepContinuousPointerHold(
                        app,
                        session.projection(),
                        app.uiState(),
                        PointerButtons.RIGHT_BUTTON_BIT,
                        clockPt.x(),
                        clockPt.y(),
                        1000,
                        700);
            }
            input.processPointerFrame(
                    app,
                    session.projection(),
                    app.uiState(),
                    PointerButtons.RIGHT_BUTTON_BIT,
                    false,
                    clockPt.x(),
                    clockPt.y(),
                    1000,
                    700);
            assertThat(((CampaignView.Active) session.projection().campaign()).elapsedHours())
                    .isEqualTo(3L);

            // Releasing on a 0-tick render frame immediately terminates the active hold.
            input.processPointerFrame(
                    app, session.projection(), app.uiState(), 0, false, clockPt.x(), clockPt.y(), 1000, 700);
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.NONE);
            assertThat(((CampaignView.Active) session.projection().campaign()).elapsedHours())
                    .isEqualTo(3);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "DesktopApplication.draw orchestrates 0-tick and multi-tick catch-up for held H, pointer holds, single-fire discrete keys, transitions, and LoadSave clock reset")
    void entryApplicationDrawOrchestratesSixtyHzTicksHoldsDiscreteKeysTransitionsAndLoadReset(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff()
                        .with(Improvement.KEYBOARD_INPUT, true)
                        .with(Improvement.AUTOSAVE, true),
                62L,
                new FileSaveStorage(tempDir));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));

        var state = new StubGdxState();
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        GL20 prevGl = Gdx.gl;
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            Gdx.graphics = createGraphicsStub(state);
            Gdx.input = createInputStub(state);
            Gdx.app = createAppStub();
            Gdx.gl = null;
            var viewport = new SceneViewport(320, 200, 1000, 700);

            // Initial settle draw with release state
            state.rawDeltaSeconds = 0.0f;
            app.draw();
            assertThat(app.presentationClock().accumulatorSeconds()).isZero();

            // 1. Hold H across a 0-tick press frame and 0-tick hold frame -> no held repeat; then 2-tick frame + TAB
            state.pressedKeys.add(Input.Keys.H);
            state.justPressedKeys.add(Input.Keys.H);
            state.rawDeltaSeconds = 0.005f;
            app.draw();
            assertThat(activeCampaign(session).opportunityCounter()).isEqualTo(96);
            assertThat(activeCampaign(session).elapsedHours()).isZero();

            state.justPressedKeys.clear();
            state.rawDeltaSeconds = 0.005f;
            app.draw();
            assertThat(activeCampaign(session).opportunityCounter()).isEqualTo(96);
            assertThat(activeCampaign(session).elapsedHours()).isZero();

            state.justPressedKeys.add(Input.Keys.TAB);
            assertThat(app.uiState().isKeyboardFocusVisible()).isFalse();
            assertThat(app.uiState().focusTargetIndex()).isZero();
            state.rawDeltaSeconds = 0.034f; // 0.010 + 0.034 = 0.044 -> 2 ticks
            app.draw();
            assertThat(activeCampaign(session).opportunityCounter()).isEqualTo(98);
            assertThat(app.uiState().isKeyboardFocusVisible()).isTrue();
            assertThat(app.uiState().focusTargetIndex()).isZero();

            // Second TAB on a 2-tick frame advances focus index by exactly 1 (never 2); reaching 100 stays at hour 0
            state.rawDeltaSeconds = 0.034f;
            app.draw();
            assertThat(app.uiState().focusTargetIndex()).isEqualTo(1);
            assertThat(activeCampaign(session).opportunityCounter()).isEqualTo(100);
            assertThat(activeCampaign(session).elapsedHours()).isZero();

            // One more 1-tick held-H step exceeds threshold 100 and resolves elapsedHours == 1
            state.justPressedKeys.clear();
            state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
            app.draw();
            assertThat(activeCampaign(session).elapsedHours()).isEqualTo(1L);
            assertThat(activeCampaign(session).owedHourPending()).isFalse();
            assertThat(activeCampaign(session).opportunityCounter()).isZero();

            // Release H so clock hold barrier clears cleanly
            state.justPressedKeys.clear();
            state.pressedKeys.clear();
            state.rawDeltaSeconds = 0.0f;
            app.draw();

            // Reset clock remainder before pointer hold checks
            app.presentationClock().reset();

            // 2. CLOCK_SLOW & CLOCK_FAST via draw(): 0-tick frames do not step, 2-tick frames advance 2 steps
            var clockPt = viewport.sceneToViewport(260.5, 40.5);
            state.cursorX = clockPt.x();
            state.cursorY = clockPt.y();
            state.leftDown = true;
            state.rawDeltaSeconds = 0.005f;
            app.draw();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.CLOCK_SLOW);
            assertThat(activeCampaign(session).opportunityCounter()).isEqualTo(95);

            state.rawDeltaSeconds = 0.034f; // 2 ticks -> counter 95 -> 97
            app.draw();
            assertThat(activeCampaign(session).opportunityCounter()).isEqualTo(97);

            state.leftDown = false;
            state.rawDeltaSeconds = 0.0f;
            app.draw();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.NONE);

            app.presentationClock().reset();
            state.rightDown = true;
            state.rawDeltaSeconds = 0.005f; // initial click advances +1 hour (1 -> 2)
            app.draw();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.CLOCK_FAST);
            assertThat(activeCampaign(session).elapsedHours()).isEqualTo(2L);

            state.rawDeltaSeconds = 0.005f; // still < 1 tick
            app.draw();
            assertThat(activeCampaign(session).elapsedHours()).isEqualTo(2L);

            state.rawDeltaSeconds = 0.034f; // 2 ticks -> +2 hours (2 -> 4)
            app.draw();
            assertThat(activeCampaign(session).elapsedHours()).isEqualTo(4L);

            state.rightDown = false;
            state.rawDeltaSeconds = 0.0f;
            app.draw();

            // 3. SURFACE_EDGE_RIGHT & SURFACE_RIGHT_DRAG via draw()
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));
            app.presentationClock().reset();
            app.draw();

            var rightEdgePt = viewport.sceneToViewport(318.5, 120.5);
            state.cursorX = rightEdgePt.x();
            state.cursorY = rightEdgePt.y();
            state.leftDown = true;
            state.rawDeltaSeconds = 0.005f; // initial edge press scrolls +1
            app.draw();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.SURFACE_EDGE_RIGHT);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(1);

            state.rawDeltaSeconds = 0.034f; // 2 ticks -> +2 tiles
            app.draw();
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(3);

            state.leftDown = false;
            state.rawDeltaSeconds = 0.0f;
            app.draw();

            app.presentationClock().reset();
            var rightDragPt = viewport.sceneToViewport(300.5, 120.5);
            state.cursorX = rightDragPt.x();
            state.cursorY = rightDragPt.y();
            state.rightDown = true;
            state.rawDeltaSeconds = 0.005f; // initial right-drag press scrolls +1
            app.draw();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.SURFACE_RIGHT_DRAG);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(4);

            state.rawDeltaSeconds = 0.034f; // 2 ticks -> +2 tiles
            app.draw();
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(6);

            state.rightDown = false;
            state.rawDeltaSeconds = 0.0f;
            app.draw();

            // 4. Multi-tick catch-up completes Commanders door transition inside draw()
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            app.presentationClock().reset();
            app.draw();

            var doorPt = viewport.sceneToViewport(175.5, 70.5);
            state.cursorX = doorPt.x();
            state.cursorY = doorPt.y();
            state.leftDown = true;
            state.rawDeltaSeconds = 0.001f;
            app.draw();
            assertThat(app.uiState().isCommandRoomDoorAnimating()).isTrue();
            state.leftDown = false;
            for (int f = 0; f < 8; f++) {
                state.rawDeltaSeconds = (float) ((PresentationClock.FIXED_STEP_SECONDS * 2.0) + 0.0001);
                app.draw();
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);

            // 5. LoadSave session replacement inside draw() resets presentationClock remainder
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.QuickSave()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            state.rawDeltaSeconds = 0.010f;
            app.draw();
            assertThat(app.presentationClock().accumulatorSeconds()).isGreaterThan(0.005);

            SessionId beforeLoad = session.sessionId();
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.LoadSave(new SaveSlot.RollingSlot())));
            assertThat(session.sessionId()).isNotEqualTo(beforeLoad);
            state.rawDeltaSeconds = 0.0f;
            app.draw();
            assertThat(app.presentationClock().accumulatorSeconds()).isZero();
        } finally {
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "DesktopApplication.draw reuses cached 320x200 canvas on unchanged 0-tick frames and recomposites immediately on visual changes")
    void entryApplicationDrawReusesCachedCanvasOnUnchangedZeroTickFrames(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true))
                .withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));

        var state = new StubGdxState();
        state.backBufferW = 1250;
        state.backBufferH = 875;
        state.monitorHz = 144;
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        GL20 prevGl = Gdx.gl;
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            Gdx.graphics = createGraphicsStub(state);
            Gdx.input = createInputStub(state);
            Gdx.app = createAppStub();
            Gdx.gl = null;
            app.create();
            assertThat(app.vsyncFallbackMonitor().activeSafetyCapFps())
                    .isEqualTo(VsyncFallbackMonitor.STARTUP_SAFETY_CAP_FPS);

            state.cursorX = 500;
            state.cursorY = 350;
            state.rawDeltaSeconds = 0.005f;
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(1L);
            assertThat(app.presenter().cachedPresents()).isZero();

            // Unchanged 0-tick frames reuse cached canvas without recomposition
            state.rawDeltaSeconds = 0.005f;
            app.draw();
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(1L);
            assertThat(app.presenter().cachedPresents()).isEqualTo(2L);

            // Moving cursor to a new scene coordinate forces immediate recomposition even at 0 ticks
            state.cursorX = 100;
            state.cursorY = 100;
            state.rawDeltaSeconds = 0.0005f;
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(2L);
            assertThat(app.presenter().cachedPresents()).isEqualTo(2L);

            // Starting the command room ambient animation forces recomposition
            state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(3L);

            // Projection revision change (0 ticks) forces recomposition
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenSpaceLocal()));
            state.rawDeltaSeconds = 0.001f;
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(4L);

            // QuickSave, open Campaign Disk, open inline editor, and type char at 0 ticks -> forces recomposition
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.QuickSave()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            state.rawDeltaSeconds = 0.001f;
            app.draw();
            long presentsAtDiskEntry = app.presenter().fullPresents();

            app.uiState().beginDiskSaveEditor(1, "Save 1");
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(presentsAtDiskEntry + 1);

            app.processKeyTyped('Z');
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(presentsAtDiskEntry + 2);

            // SaveSlotLabelStore mutation at 0 ticks increments store version and forces recomposition
            app.slotLabelStore().setLabel(1, "Renamed Slot");
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(presentsAtDiskEntry + 3);

            // GPU invalidation clears cached readiness and forces recomposition
            app.presenter().invalidateGpu();
            assertThat(app.presenter().canPresentCached()).isFalse();
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(presentsAtDiskEntry + 4);
            assertThat(app.presenter().canPresentCached()).isTrue();

            // LoadSave session replacement clears cached key & clock remainder and recomposites cleanly
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.LoadSave(new SaveSlot.RollingSlot())));
            state.rawDeltaSeconds = 0.0f;
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(presentsAtDiskEntry + 5);
            assertThat(app.presentationClock().accumulatorSeconds()).isZero();

            // Post-render typewriter mutation (syncTypewriter inside Space Local reply) must capture post-render key
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenSpaceLocal()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.OpenLocalActor(LocalActor.BARTENDER)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ChooseLocalQuestion(1)));
            state.rawDeltaSeconds = 0.001f;
            app.draw();
            long presentsAfterReply = app.presenter().fullPresents();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();

            long cachedBeforeHit = app.presenter().cachedPresents();
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(presentsAfterReply);
            assertThat(app.presenter().cachedPresents()).isEqualTo(cachedBeforeHit + 1);

            // 0-tick click-to-complete must NEVER reuse the blank frame 1
            app.uiState().completeTypewriter();
            assertThat(app.uiState().isTypewriterTyping()).isFalse();
            app.draw();
            assertThat(app.presenter().fullPresents()).isEqualTo(presentsAfterReply + 1);
        } finally {
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Star Map reuses cached frames across 60 Hz ticks while body placements stay unchanged and recomputes on pixel movement")
    void starMapReusesCachedFramesWhenPlacementsUnchangedAndRecomputesOnMovement(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir.resolve("saves")));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));
        session.gateway()
                .submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenStarMap()));

        var state = new StubGdxState();
        state.backBufferW = 1250;
        state.backBufferH = 875;
        state.monitorHz = 60;
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        GL20 prevGl = Gdx.gl;
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            Gdx.graphics = createGraphicsStub(state);
            Gdx.input = createInputStub(state);
            Gdx.app = createAppStub();
            Gdx.gl = null;
            app.create();

            var parked = new SceneViewport(320, 200, 1000, 700).sceneToViewport(0.5, 199.5);
            state.cursorX = parked.x();
            state.cursorY = parked.y();
            state.rawDeltaSeconds = 0.005f;
            app.draw();
            long initialPresents = app.presenter().fullPresents();
            assertThat(initialPresents).isEqualTo(1L);
            List<SurveyScreenHotspots.StarMapBodyPlacement> initialPlacements =
                    StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            catalogue, activeCampaign(session), app.uiState().survey());

            long cachedHits = 0L;
            boolean sawMovement = false;
            state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
            for (int tick = 0; tick < 120; tick++) {
                long beforeFull = app.presenter().fullPresents();
                long beforeCached = app.presenter().cachedPresents();
                app.draw();
                List<SurveyScreenHotspots.StarMapBodyPlacement> currentPlacements =
                        StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                                catalogue,
                                activeCampaign(session),
                                app.uiState().survey());
                if (currentPlacements.equals(initialPlacements)) {
                    assertThat(app.presenter().fullPresents()).isEqualTo(beforeFull);
                    assertThat(app.presenter().cachedPresents()).isEqualTo(beforeCached + 1L);
                    cachedHits++;
                } else {
                    assertThat(app.presenter().fullPresents()).isEqualTo(beforeFull + 1L);
                    sawMovement = true;
                    break;
                }
            }
            assertThat(cachedHits).isPositive();
            assertThat(sawMovement).isTrue();
        } finally {
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "OriginalCanvasPresenter manages cached readiness across present, invalidateGpu, and dispose without GL")
    void originalCanvasPresenterCachedLifecycleAndDisposal() {
        GL20 prevGl = Gdx.gl;
        var presenter = new OriginalCanvasPresenter();
        try {
            Gdx.gl = null;
            assertThat(presenter.canPresentCached()).isFalse();
            assertThat(presenter.presentCached(1250, 875)).isFalse();
            assertThat(presenter.fullPresents()).isZero();
            assertThat(presenter.cachedPresents()).isZero();

            presenter.canvas().clear(0);
            presenter.present("frame-1", 1250, 875);
            assertThat(presenter.canPresentCached()).isTrue();
            assertThat(presenter.fullPresents()).isEqualTo(1L);

            assertThat(presenter.presentCached(1250, 875)).isTrue();
            assertThat(presenter.cachedPresents()).isEqualTo(1L);

            presenter.invalidateGpu();
            assertThat(presenter.canPresentCached()).isFalse();
            assertThat(presenter.presentCached(1250, 875)).isFalse();

            presenter.present("frame-2", 1250, 875);
            assertThat(presenter.canPresentCached()).isTrue();
            assertThat(presenter.fullPresents()).isEqualTo(2L);

            presenter.dispose();
            assertThat(presenter.isDisposed()).isTrue();
            assertThat(presenter.canPresentCached()).isFalse();
            assertThat(presenter.presentCached(1250, 875)).isFalse();
            assertThatThrownBy(() -> presenter.present("frame-3", 1250, 875)).isInstanceOf(IllegalStateException.class);
        } finally {
            Gdx.gl = prevGl;
            presenter.dispose();
        }
    }

    @Test
    @DisplayName(
            "OriginalCanvasPresenter switches cleanly between 320x200 and 640x480 Mode 12h with pre-upload CPU overlay")
    void originalCanvasPresenterMode12AndCpuOverlay() {
        GL20 prevGl = Gdx.gl;
        var presenter = new OriginalCanvasPresenter();
        try {
            Gdx.gl = null;
            var mode12 = new Mode12Canvas();
            byte[] pal = new byte[IndexedPicture.PALETTE_BYTES];
            pal[15 * 3] = (byte) 252;
            pal[15 * 3 + 1] = (byte) 252;
            pal[15 * 3 + 2] = (byte) 252;
            byte[] sixBit = new byte[IndexedPicture.PALETTE_BYTES];
            sixBit[15 * 3] = 63;
            sixBit[15 * 3 + 1] = 63;
            sixBit[15 * 3 + 2] = 63;
            presenter.dac().loadMode12Palette(sixBit);
            byte[] stripBytes = new byte[640 * 10];
            stripBytes[0] = 15;
            mode12.blitStrip(0, 10, new IndexedPicture(640, 10, stripBytes, pal, "s"));

            presenter.presentMode12("m12", mode12, 1280, 960, (rgba, w, h) -> {
                assertThat(w).isEqualTo(640);
                assertThat(h).isEqualTo(480);
                int idx = ((10 * 640) + 10) * 4;
                rgba[idx] = 12;
                rgba[idx + 1] = 34;
                rgba[idx + 2] = 56;
            });
            assertThat(presenter.activeWidth()).isEqualTo(640);
            assertThat(presenter.activeHeight()).isEqualTo(480);
            assertThat(presenter.postBlitBatchCalls()).isZero();
            byte[] m12Rgba = presenter.rgbaBytesCopy();
            assertThat(m12Rgba).hasSize(Mode12Canvas.RGBA_BYTE_COUNT);
            int overlayIdx = ((10 * 640) + 10) * 4;
            assertThat(m12Rgba[overlayIdx]).isEqualTo((byte) 12);
            assertThat(m12Rgba[overlayIdx + 1]).isEqualTo((byte) 34);
            assertThat(m12Rgba[overlayIdx + 2]).isEqualTo((byte) 56);

            presenter.canvas().clear(0);
            presenter.present("m13", 1000, 700, null);
            assertThat(presenter.activeWidth()).isEqualTo(IndexedCanvas.WIDTH);
            assertThat(presenter.activeHeight()).isEqualTo(IndexedCanvas.HEIGHT);
            assertThat(presenter.rgbaBytesCopy()).hasSize(IndexedCanvas.RGBA_BYTE_COUNT);
        } finally {
            Gdx.gl = prevGl;
            presenter.dispose();
        }
    }

    @Test
    @DisplayName(
            "DesktopApplication enforces VsyncFallbackMonitor pause, 0x0, resize, 360 Hz ceiling raise, monitor query errors, and 60 FPS fallback")
    void entryApplicationVsyncWatchdogIntegrationPauseZeroSurfaceResizeAndMonitorQueries(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                77L,
                new FileSaveStorage(tempDir));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));

        var state = new StubGdxState();
        state.backBufferW = 1000;
        state.backBufferH = 700;
        state.monitorHz = 60;
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        GL20 prevGl = Gdx.gl;
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            Gdx.graphics = createGraphicsStub(state);
            Gdx.input = createInputStub(state);
            Gdx.app = createAppStub();
            Gdx.gl = null;
            app.create();
            assertThat(app.vsyncFallbackMonitor().activeSafetyCapFps())
                    .isEqualTo(VsyncFallbackMonitor.STARTUP_SAFETY_CAP_FPS);

            // Paused window must ignore excessive deltas without triggering fallback
            app.pause();
            state.rawDeltaSeconds = 1.0f / 200.0f;
            for (int i = 0; i < 250; i++) {
                app.draw();
            }
            assertThat(app.vsyncFallbackMonitor().isFallbackApplied()).isFalse();

            // 0x0 minimised backbuffer must also skip watchdog even when resumed
            app.resume();
            state.backBufferW = 0;
            state.backBufferH = 0;
            for (int i = 0; i < 250; i++) {
                app.draw();
            }
            assertThat(app.vsyncFallbackMonitor().isFallbackApplied()).isFalse();

            // Restore active surface, test resize reset, and test throwing/null/empty monitor queries safely
            state.backBufferW = 1000;
            state.backBufferH = 700;
            state.resizeTriggerMonitor = true;
            state.monitorQueryException = new IllegalStateException("Disconnected output");
            state.rawDeltaSeconds = 1.0f / 60.0f;
            for (int i = 0; i < 50; i++) {
                app.draw();
            }
            state.monitorQueryException = null;
            state.nullMonitorsArray = true;
            for (int i = 0; i < 40; i++) {
                app.draw();
            }
            state.nullMonitorsArray = false;
            state.emptyMonitorsArray = true;
            for (int i = 0; i < 40; i++) {
                app.draw();
            }
            state.emptyMonitorsArray = false;
            assertThat(app.vsyncFallbackMonitor().isFallbackApplied()).isFalse();

            // Dynamic 360 Hz monitor discovery raises foreground safety cap cleanly from 300 to 420
            app.resize(1000, 700);
            state.monitorHz = 360;
            state.rawDeltaSeconds = 1.0f / 360.0f;
            for (int i = 0; i < 200; i++) {
                app.draw();
            }
            assertThat(app.vsyncFallbackMonitor().activeSafetyCapFps()).isEqualTo(420);
            assertThat(app.vsyncFallbackMonitor().isFallbackApplied()).isFalse();

            // Sustained strict excess (120 FPS on 60 Hz display) across ~1.0 s triggers 60 FPS fallback
            app.resize(1000, 700);
            state.monitorHz = 60;
            state.rawDeltaSeconds = 1.0f / 120.0f;
            for (int i = 0; i < VsyncFallbackMonitor.WARMUP_FRAMES + 130; i++) {
                app.draw();
            }
            assertThat(app.vsyncFallbackMonitor().isFallbackApplied()).isTrue();
            assertThat(app.vsyncFallbackMonitor().activeSafetyCapFps()).isEqualTo(VsyncFallbackMonitor.FALLBACK_FPS);
        } finally {
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    private static CampaignView.Active activeCampaign(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static final class StubGdxState {
        double cursorX;
        double cursorY;
        boolean leftDown;
        boolean rightDown;
        float rawDeltaSeconds;
        int backBufferW = 1000;
        int backBufferH = 700;
        int monitorHz = 60;
        boolean nullMonitorsArray;
        boolean emptyMonitorsArray;
        boolean resizeTriggerMonitor;
        RuntimeException monitorQueryException;
        final Set<Integer> pressedKeys = new HashSet<>();
        final Set<Integer> justPressedKeys = new HashSet<>();
    }

    private static Graphics createGraphicsStub(StubGdxState state) {
        var monitor = new Graphics.Monitor(0, 0, "Wayland-Test") {};
        return (Graphics) Proxy.newProxyInstance(
                PresentationClockTest.class.getClassLoader(), new Class<?>[] {Graphics.class}, (_, method, _) -> {
                    return switch (method.getName()) {
                        case "getWidth" -> 1000;
                        case "getHeight" -> 700;
                        case "getBackBufferWidth" -> state.backBufferW;
                        case "getBackBufferHeight" -> state.backBufferH;
                        case "getRawDeltaTime", "getDeltaTime" -> state.rawDeltaSeconds;
                        case "getMonitors" -> {
                            if (state.monitorQueryException != null) {
                                throw state.monitorQueryException;
                            }
                            if (state.nullMonitorsArray) {
                                yield null;
                            }
                            if (state.emptyMonitorsArray) {
                                yield new Graphics.Monitor[0];
                            }
                            yield new Graphics.Monitor[] {monitor};
                        }
                        case "getDisplayMode" -> {
                            if (state.monitorQueryException != null && !state.resizeTriggerMonitor) {
                                throw state.monitorQueryException;
                            }
                            yield new Graphics.DisplayMode(1920, 1080, state.monitorHz, 32) {};
                        }
                        default -> defaultPrimitiveValue(method.getReturnType());
                    };
                });
    }

    private static Input createInputStub(StubGdxState state) {
        return (Input) Proxy.newProxyInstance(
                PresentationClockTest.class.getClassLoader(), new Class<?>[] {Input.class}, (_, method, args) -> {
                    return switch (method.getName()) {
                        case "getX" -> (int) Math.round(state.cursorX);
                        case "getY" -> (int) Math.round(state.cursorY);
                        case "isButtonPressed" -> {
                            int button = (Integer) args[0];
                            if (button == Input.Buttons.LEFT) {
                                yield state.leftDown;
                            }
                            if (button == Input.Buttons.RIGHT) {
                                yield state.rightDown;
                            }
                            yield false;
                        }
                        case "isKeyPressed" -> state.pressedKeys.contains((Integer) args[0]);
                        case "isKeyJustPressed" -> state.justPressedKeys.contains((Integer) args[0]);
                        default -> defaultPrimitiveValue(method.getReturnType());
                    };
                });
    }

    private static Application createAppStub() {
        return (Application) Proxy.newProxyInstance(
                PresentationClockTest.class.getClassLoader(),
                new Class<?>[] {Application.class},
                (_, method, _) -> defaultPrimitiveValue(method.getReturnType()));
    }

    private static Object defaultPrimitiveValue(Class<?> returnType) {
        if (!returnType.isPrimitive() || returnType == void.class) {
            return null;
        }
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == float.class) {
            return 0.0f;
        }
        if (returnType == double.class) {
            return 0.0;
        }
        if (returnType == byte.class) {
            return (byte) 0;
        }
        if (returnType == short.class) {
            return (short) 0;
        }
        if (returnType == char.class) {
            return '\0';
        }
        return null;
    }

    @Test
    @DisplayName("Only visible Disk lists query storage while menu, campaign, colony and credits omit the scan")
    void diskOnlySummaries() {
        class CountingStorage implements SaveStorage {
            int reads;

            public WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
                throw new AssertionError();
            }

            public LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue) {
                throw new AssertionError();
            }

            public List<SaveSlotSummary> listSummaries(DefinitionCatalogue catalogue) {
                reads++;
                return List.of(new SaveSlotSummary.Empty(new SaveSlot.ManualSlot(1)));
            }
        }
        var storage = new CountingStorage();
        var session = PlaySession.forSyntheticTesting(
                DefinitionCatalogueLoader.loadDefault(),
                BundledCampaignFixtures.standardSeed(),
                ImprovementSelections.allOff(),
                62L,
                storage);
        for (var screen :
                List.of(NavigationScreen.ENTRY_MENU, NavigationScreen.COMMAND_ROOM, NavigationScreen.COLONY_SURFACE)) {
            assertThat(DesktopCampaignCoordinator.visibleSlotSummaries(session, screen, false))
                    .isEmpty();
        }
        assertThat(DesktopCampaignCoordinator.visibleSlotSummaries(session, NavigationScreen.CAMPAIGN_DISK, true))
                .isEmpty();
        assertThat(storage.reads).isZero();
        assertThat(DesktopCampaignCoordinator.visibleSlotSummaries(session, NavigationScreen.ENTRY_DISK, false))
                .hasSize(1);
        assertThat(DesktopCampaignCoordinator.visibleSlotSummaries(session, NavigationScreen.CAMPAIGN_DISK, false))
                .hasSize(1);
        assertThat(storage.reads).isEqualTo(2);
    }

    @Test
    @DisplayName("A visible Disk list follows external title replacements and removal independently of save bytes")
    void externalSlotLabels(@TempDir Path directory) throws Exception {
        var visible = SaveSlotLabelStore.forDirectory(directory);
        visible.setLabel(12, "Run_09-A.B(2)'");
        assertThat(SaveSlotLabelStore.forDirectory(directory).customLabel(12)).contains("Run_09-A.B(2)'");
        var other = SaveSlotLabelStore.forDirectory(directory);
        other.setLabel(1, "Alpha");
        visible.refresh();
        assertThat(visible.customLabel(1)).contains("Alpha");
        long version = visible.version();
        visible.refresh();
        assertThat(visible.version()).isEqualTo(version);
        other.setLabel(1, "Bravo");
        visible.refresh();
        assertThat(visible.customLabel(1)).contains("Bravo");
        Files.delete(directory.resolve("slot-labels.json"));
        visible.refresh();
        assertThat(visible.customLabel(1)).isEmpty();
    }

    @Test
    @DisplayName("Idle menu snapshots ignore invisible timers across ticks and respond immediately to cursor changes")
    void menuIgnoresInvisibleTimers() {
        var ui = new DesktopUiState();
        ui.syncScreenTransition(SessionId.generate(), NavigationScreen.ENTRY_MENU);
        var menu = ui.visualSnapshot();
        for (int i = 0; i < 120; i++) {
            ui.advanceFrameTimers();
            assertThat(ui.visualSnapshot()).isEqualTo(menu);
        }
        ui.updatePointerLocation(11, 17, 11, 17, true);
        assertThat(ui.visualSnapshot()).isNotEqualTo(menu);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(
            value = NavigationScreen.class,
            names = {"NEW_FLEET_GROUP", "GROUP_COMPOSITION"})
    @DisplayName("Only active fleet name editors invalidate the frame when the underline blinks")
    void fleetUnderlineBlink(NavigationScreen screen) {
        var ui = new DesktopUiState();
        ui.syncScreenTransition(SessionId.generate(), screen);
        var idle = ui.visualSnapshot();
        for (int i = 0; i < 20; i++) {
            ui.advanceFrameTimers();
            assertThat(ui.visualSnapshot()).isEqualTo(idle);
        }
        if (screen == NavigationScreen.NEW_FLEET_GROUP) {
            ui.fleet().activateNewGroupNameEdit();
        } else {
            ui.fleet().activateGroupRename("Alpha");
        }
        var lit = ui.visualSnapshot();
        assertThat(ui.isInlineUnderlineLit()).isTrue();
        for (int i = 0; i < 8; i++) {
            ui.advanceFrameTimers();
            assertThat(ui.visualSnapshot()).isEqualTo(lit);
        }
        ui.advanceFrameTimers();
        assertThat(ui.isInlineUnderlineLit()).isFalse();
        assertThat(ui.visualSnapshot()).isNotEqualTo(lit);
    }

    @Test
    @DisplayName("A symlink replacing slot labels clears existing titles and is ignored on startup")
    void ignoresLinkedLabels(@TempDir Path directory) throws Exception {
        var store = SaveSlotLabelStore.forDirectory(directory);
        store.setLabel(1, "Alpha");
        Path file = directory.resolve("slot-labels.json");
        Path target = Files.move(file, directory.resolve("other.json"));
        Files.createSymbolicLink(file, target);
        store.refresh();
        assertThat(store.customLabel(1)).isEmpty();
        assertThat(SaveSlotLabelStore.forDirectory(directory).customLabel(1)).isEmpty();
    }

    @Test
    @DisplayName("Unix change time exposes same-size edits even when the original modification time is restored")
    void detectsInPlaceLabelEdit(@TempDir Path directory) throws Exception {
        assumeTrue(directory.getFileSystem().supportedFileAttributeViews().contains("unix"));
        var store = SaveSlotLabelStore.forDirectory(directory);
        store.setLabel(1, "Alpha");
        Path file = directory.resolve("slot-labels.json");
        FileTime modified = Files.getLastModifiedTime(file);
        Object changed = Files.getAttribute(file, "unix:ctime");
        String updated = Files.readString(file).replace("Alpha", "Bravo");
        for (int attempt = 0; attempt < 100 && changed.equals(Files.getAttribute(file, "unix:ctime")); attempt++) {
            Files.writeString(file, updated);
            Files.setLastModifiedTime(file, modified);
        }
        assertThat(Files.getAttribute(file, "unix:ctime")).isNotEqualTo(changed);
        store.refresh();
        assertThat(store.customLabel(1)).contains("Bravo");
    }

    @Test
    @DisplayName("An atomic label replacement with matching size and modification time refreshes once")
    void detectsReplacedLabels(@TempDir Path directory) throws Exception {
        var store = SaveSlotLabelStore.forDirectory(directory);
        store.setLabel(1, "Alpha");
        long version = store.version();
        Path file = directory.resolve("slot-labels.json");
        Path replacement = Files.writeString(
                directory.resolve("replacement.json"), Files.readString(file).replace("Alpha", "Bravo"));
        Files.setLastModifiedTime(replacement, Files.getLastModifiedTime(file));
        Files.move(replacement, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        store.refresh();
        assertThat(store.customLabel(1)).contains("Bravo");
        store.refresh();
        assertThat(store.version()).isEqualTo(version + 1);
    }

    @Test
    @DisplayName("Filesystems without file keys refresh labels even when size and modification time match")
    void refreshesUnkeyedLabels(@TempDir Path directory) throws Exception {
        try (var fs = FileSystems.newFileSystem(directory.resolve("labels.zip"), Map.of("create", "true"))) {
            Path root = fs.getPath("/");
            Path file = Files.writeString(root.resolve("slot-labels.json"), """
                    {"schemaVersion":1,"slots":{"1":"Alpha"}}
                    """);
            var original = Files.readAttributes(file, BasicFileAttributes.class);
            assertThat(original.fileKey()).isNull();
            var store = SaveSlotLabelStore.forDirectory(root);
            assertThat(store.customLabel(1)).contains("Alpha");
            Files.writeString(file, Files.readString(file).replace("Alpha", "Bravo"));
            Files.setLastModifiedTime(file, original.lastModifiedTime());
            store.refresh();
            assertThat(store.customLabel(1)).contains("Bravo");
        }
    }

    @Test
    @DisplayName(
            "SaveSlotLabelStore ignores slot-labels.json with unsupported schemaVersion, unknown fields, invalid slot keys, or non-string values")
    void ignoresInvalidSlotLabelSchemas(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("slot-labels.json");
        for (String invalidJson : List.of("""
                {"schemaVersion":0,"slots":{"1":"Alpha"}}
                """, """
                {"schemaVersion":2,"slots":{"1":"Alpha"}}
                """, """
                {"slots":{"1":"Alpha"}}
                """, """
                {"schemaVersion":1,"slots":{"1":"Alpha"},"extra":true}
                """, """
                {"schemaVersion":1,"slots":{"1":"Alpha","99":"Bad"}}
                """, """
                {"schemaVersion":1,"slots":{"1":"Alpha","01":"Bad"}}
                """, """
                {"schemaVersion":1,"slots":{"1":123}}
                """, """
                {"schemaVersion":1}
                """)) {
            Files.writeString(file, invalidJson);
            assertThat(SaveSlotLabelStore.forDirectory(directory).customLabel(1))
                    .as("Expected empty labels for invalid payload: %s", invalidJson.strip())
                    .isEmpty();
        }
        String oversized =
                "{\"schemaVersion\":1,\"slots\":{\"1\":\"" + "A".repeat(JsonBudget.PREFERENCES.maxBytes()) + "\"}}";
        Files.writeString(file, oversized);
        assertThat(SaveSlotLabelStore.forDirectory(directory).customLabel(1))
                .as("Expected empty labels for oversized slot-labels.json")
                .isEmpty();
    }
}
