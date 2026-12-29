package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.GL20;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.desktop.platform.DirectoryChooser;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.model.HeroId;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.ui.geometry.SceneViewport;

class DesktopCursorControllerTest {
    @ParameterizedTest(name = "{0}")
    @EnumSource(
            value = NavigationScreen.class,
            names = {
                "ENTRY_MENU",
                "HERO_SELECTION",
                "ENTRY_DISK",
                "COMMAND_ROOM",
                "COLONY_SURFACE",
                "COLONY_INFO",
                "SPACE_LOCAL",
                "PERSONNEL",
                "CAMPAIGN_DISK"
            })
    @DisplayName("DesktopCursorController classifies all 320x200 composited screens as Original viewport screens")
    void classifiesOriginalViewportScreensAccurately(NavigationScreen screen) {
        assertThat(DesktopCursorController.isOriginalViewportScreen(screen)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(
            value = NavigationScreen.class,
            names = {"MEDIA_BOOTSTRAP", "NEW_GAME_SETUP", "EXITED"})
    @DisplayName("DesktopCursorController excludes non-Original and EXITED screens from OS cursor hiding")
    void excludesNonOriginalAndExitedScreens(NavigationScreen screen) {
        assertThat(DesktopCursorController.isOriginalViewportScreen(screen)).isFalse();
    }

    @Test
    @DisplayName(
            "DesktopCursorController deduplicates mode updates, rejects null arguments, and preserves state on bridge failure")
    void controllerDeduplicatesAndHandlesNullAndBridgeFailuresCleanly(@TempDir Path tempDir) {
        assertThatThrownBy(() -> DesktopCursorController.isOriginalViewportScreen(null))
                .isInstanceOf(NullPointerException.class);

        var bridge = new FakeCursorBridge();
        var controller = new DesktopCursorController();
        assertThat(controller.isOsCursorHidden()).isFalse();
        assertThatThrownBy(() -> controller.applyVisibility(null, false)).isInstanceOf(NullPointerException.class);

        // Redundant normal update emits no bridge call
        assertThat(controller.applyVisibility(bridge, false)).isFalse();
        assertThat(bridge.recordedHiddenStates).isEmpty();

        // Failing bridge leaves internal state unchanged so retry can succeed later
        bridge.acceptModeChange = false;
        assertThat(controller.applyVisibility(bridge, true)).isFalse();
        assertThat(controller.isOsCursorHidden()).isFalse();
        assertThat(bridge.recordedHiddenStates).isEmpty();

        // Successful transition hides once and deduplicates repeat calls
        bridge.acceptModeChange = true;
        assertThat(controller.applyVisibility(bridge, true)).isTrue();
        assertThat(controller.isOsCursorHidden()).isTrue();
        assertThat(controller.applyVisibility(bridge, true)).isFalse();
        assertThat(bridge.recordedHiddenStates).containsExactly(true);

        // restoreNormal returns cursor cleanly
        controller.restoreNormal(bridge);
        assertThat(controller.isOsCursorHidden()).isFalse();
        assertThat(bridge.recordedHiddenStates).containsExactly(true, false);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                70L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            assertThatThrownBy(() -> app.setWindowCursorBridgeForTesting(null))
                    .isInstanceOf(NullPointerException.class);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "DesktopApplication syncs OS cursor across viewport, letterbox, leave, focus loss, pause, 0x0, exit, and dispose")
    void entryApplicationSyncsOsCursorAcrossViewportLetterboxLeaveFocusPauseZeroExitAndDispose(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true),
                71L,
                new FileSaveStorage(tempDir));
        advanceToCommandRoom(session);

        var bridge = new FakeCursorBridge();
        var state = new StubGdxState();
        state.cursorX = 500.0;
        state.cursorY = 350.0;
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        GL20 prevGl = Gdx.gl;
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        app.setWindowCursorBridgeForTesting(bridge);
        try {
            Gdx.graphics = createGraphicsStub(state);
            Gdx.input = createInputStub(state);
            Gdx.app = createAppStub();
            Gdx.gl = null;
            app.create();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();

            // 1. Centre inside 320x200 viewport hides OS cursor and activates software pointer
            app.draw();
            assertThat(app.uiState().isPointerInScene()).isTrue();
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            // 2. Moving into top black letterbox margin (y = 10 < offsetY = 37.5) restores OS cursor immediately
            state.cursorY = 10.0;
            app.draw();
            assertThat(app.uiState().isPointerInScene()).isFalse();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();

            // 3. Re-entering scaled scene hides OS cursor again
            state.cursorX = 500.0;
            state.cursorY = 350.0;
            app.draw();
            assertThat(app.uiState().isPointerInScene()).isTrue();
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            // 4. Focus loss (while still hovered inside viewport) restores OS cursor, clears pointerInScene, and
            // ignores clicks/keys
            bridge.focused = false;
            long tickBeforeUnfocused = app.uiState().animTick();
            state.justPressedKeys.add(Input.Keys.D);
            app.draw();
            state.justPressedKeys.clear();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();
            assertThat(app.uiState().isPointerInScene()).isFalse();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            // Non-paused visible unfocused window still advances 60 Hz presentation animations
            assertThat(app.uiState().animTick()).isEqualTo(tickBeforeUnfocused + 1);

            bridge.focused = true;
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            // 5. Start a continuous CLOCK_SLOW hold, then leave window -> clears hold and software cursor
            var viewport = new SceneViewport(320, 200, state.logicalW, state.logicalH);
            var clockPoint = viewport.sceneToViewport(308.0, 38.0);
            state.cursorX = clockPoint.x();
            state.cursorY = clockPoint.y();
            state.leftDown = true;
            app.draw();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.CLOCK_SLOW);
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            state.leftDown = false;
            bridge.hovered = false;
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();
            assertThat(app.uiState().isPointerInScene()).isFalse();
            assertThat(app.uiState().hoverCaption()).isEmpty();
            assertThat(app.uiState().cursorId()).isZero();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.NONE);

            // 6. Pause stops timer ticks and keeps OS cursor visible even if hovered
            bridge.hovered = true;
            state.cursorX = 500.0;
            state.cursorY = 350.0;
            app.pause();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();
            int pausedTick = app.uiState().animTick();
            app.draw();
            assertThat(app.uiState().animTick()).isEqualTo(pausedTick);
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();
            app.resume();
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            // 7. 0x0 backbuffer or 0x0 logical dimensions restore OS cursor and freeze ticks
            state.backBufferW = 0;
            state.backBufferH = 0;
            int zeroBackBufferTick = app.uiState().animTick();
            app.draw();
            assertThat(app.uiState().animTick()).isEqualTo(zeroBackBufferTick);
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();

            state.backBufferW = 1000;
            state.backBufferH = 700;
            state.logicalW = 0;
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();

            state.logicalW = 1000;
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            // 8. NavigationScreen.EXITED restores OS cursor cleanly
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.RequestExit()));
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();

            // 9. dispose() keeps OS cursor visible
            app.dispose();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();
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
            "DesktopApplication blocks press-outside drag-ins, cancels off-scene drag holds on 0-tick frames, and prevents keyboard ghost cursors")
    void preventsOutsideDragGateBypassCancelsOffSceneDragsAndAvoidsKeyboardGhostCursors(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true),
                79L,
                new FileSaveStorage(tempDir));

        var bridge = new FakeCursorBridge();
        var state = new StubGdxState();
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        GL20 prevGl = Gdx.gl;
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        app.setWindowCursorBridgeForTesting(bridge);
        try {
            Gdx.graphics = createGraphicsStub(state);
            Gdx.input = createInputStub(state);
            Gdx.app = createAppStub();
            Gdx.gl = null;
            app.create();

            // 1. Arm EntryMenu on ENTRY_MENU, then press outside window and drag onto "New Game" without releasing:
            // MUST NOT trigger
            var viewport = new SceneViewport(320, 200, state.logicalW, state.logicalH);
            var newGamePoint = viewport.sceneToViewport(160.0, 60.0);
            state.cursorX = 500.0;
            state.cursorY = 350.0;
            app.draw();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);

            bridge.hovered = false;
            state.leftDown = true;
            app.draw();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);

            bridge.hovered = true;
            state.cursorX = newGamePoint.x();
            state.cursorY = newGamePoint.y();
            app.draw();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);

            // Releasing inside letterbox margin and pressing there, then dragging onto New Game, MUST ALSO NOT trigger
            state.leftDown = false;
            state.cursorX = 500.0;
            state.cursorY = 10.0;
            app.draw();
            state.leftDown = true;
            app.draw();
            state.cursorX = newGamePoint.x();
            state.cursorY = newGamePoint.y();
            app.draw();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);

            // 2. Advance to Advisor Dialogue and verify ADVISOR_MENU_DRAG cancels immediately on 0-tick
            // outside/letterbox excursions
            state.leftDown = false;
            advanceToCommandRoom(session);
            app.uiState().enterAdvisorFromRoom(1);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
            var advisorRow1 = viewport.sceneToViewport(150.0, 95.0);
            state.cursorX = advisorRow1.x();
            state.cursorY = advisorRow1.y();
            app.draw();
            state.leftDown = true;
            app.draw();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.ADVISOR_MENU_DRAG);
            assertThat(app.uiState().advisorHoverRow()).isEqualTo(1);

            // Exit into letterbox on a 0-tick (144 Hz) delta: must clear hold and hover row immediately before release
            state.rawDeltaSeconds = 1.0f / 144.0f;
            state.cursorY = 10.0;
            app.draw();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.NONE);
            assertThat(app.uiState().advisorHoverRow()).isZero();
            state.leftDown = false;
            app.draw();
            assertThat(app.uiState().advisorQuestionLine()).isEmpty();

            // Repeat ADVISOR_MENU_DRAG -> leave window on 0-tick frame -> release outside: must NOT commit choice
            state.cursorX = advisorRow1.x();
            state.cursorY = advisorRow1.y();
            app.draw();
            state.leftDown = true;
            app.draw();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.ADVISOR_MENU_DRAG);
            bridge.hovered = false;
            app.draw();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.NONE);
            assertThat(app.uiState().advisorHoverRow()).isZero();
            state.leftDown = false;
            app.draw();
            assertThat(app.uiState().advisorQuestionLine()).isEmpty();

            // 3. Tab inside window -> leave window -> re-enter at identical pixel coordinate must return control to
            // physical mouse
            bridge.hovered = true;
            state.rawDeltaSeconds = 1.0f / 60.0f;
            var idleSpot = viewport.sceneToViewport(50.5, 120.5);
            state.cursorX = idleSpot.x();
            state.cursorY = idleSpot.y();
            app.draw();
            state.justPressedKeys.add(Input.Keys.TAB);
            app.draw();
            state.justPressedKeys.clear();
            assertThat(app.uiState().isKeyboardFocusVisible()).isTrue();
            assertThat(app.uiState().pointerSceneX()).isEqualTo(24);

            bridge.hovered = false;
            app.draw();
            assertThat(app.uiState().isKeyboardFocusVisible()).isTrue();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();

            bridge.hovered = true;
            app.draw();
            assertThat(app.uiState().isKeyboardFocusVisible()).isFalse();
            assertThat(app.uiState().pointerSceneX()).isEqualTo(50);
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            // 4. Press H or screen-switching shortcut while !hovered & keyboardFocusVisible == true: ZERO 1-frame ghost
            // software cursor
            state.justPressedKeys.add(Input.Keys.TAB);
            app.draw();
            state.justPressedKeys.clear();
            bridge.hovered = false;
            app.draw();
            assertThat(app.uiState().isKeyboardFocusVisible()).isTrue();
            assertThat(app.uiState().isPointerInScene()).isTrue();

            state.justPressedKeys.add(Input.Keys.H);
            app.draw();
            state.justPressedKeys.clear();
            assertThat(app.uiState().isKeyboardFocusVisible()).isFalse();
            assertThat(app.uiState().isPointerInScene()).isFalse();

            // Press Tab outside window (shows virtual focus), then Enter screen transition (OpenColonySurface): zero
            // ghost cursor
            state.justPressedKeys.add(Input.Keys.TAB);
            app.draw();
            state.justPressedKeys.clear();
            assertThat(app.uiState().isPointerInScene()).isTrue();
            state.justPressedKeys.add(Input.Keys.D);
            app.draw();
            state.justPressedKeys.clear();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(app.uiState().isKeyboardFocusVisible()).isFalse();
            assertThat(app.uiState().isPointerInScene()).isFalse();

            // 5. Null Gdx.input while drawing must not throw
            Gdx.input = null;
            bridge.hovered = true;
            app.draw();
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
            "DesktopApplication keeps OS cursor visible on pre-campaign screens, active DirectoryChooser, non-GL recovery, and smoke cursor")
    void keepsOsCursorVisibleOnPreCampaignScreensActiveChooserRecoveryAndSmokeCursor(@TempDir Path tempDir)
            throws InterruptedException {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                83L,
                new FileSaveStorage(tempDir));

        var chooserStarted = new CountDownLatch(1);
        var releaseChooser = new CountDownLatch(1);
        var chooserFinished = new CountDownLatch(1);
        DirectoryChooser blockingChooser = (_, _) -> {
            chooserStarted.countDown();
            try {
                releaseChooser.await(5, TimeUnit.SECONDS);
                return new DirectoryChoice.Cancelled();
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
                return new DirectoryChoice.Cancelled();
            } finally {
                chooserFinished.countDown();
            }
        };

        var bridge = new FakeCursorBridge();
        var state = new StubGdxState();
        state.cursorX = 500.0;
        state.cursorY = 350.0;
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        GL20 prevGl = Gdx.gl;
        var app = DesktopApplication.builder(
                        session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral())
                .directoryChooser(blockingChooser)
                .pollSystemPointer(true)
                .frameObserver((_, _, _, _, _) -> {})
                .build();
        app.setWindowCursorBridgeForTesting(bridge);
        try {
            Gdx.graphics = createGraphicsStub(state);
            Gdx.input = createInputStub(state);
            Gdx.app = createAppStub();
            Gdx.gl = null;
            app.create();

            // On ENTRY_MENU hovered in centre -> OS cursor hidden
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            // Outside window on NEW_GAME_SETUP -> clears initial pointerInScene cleanly and leaves OS cursor visible
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
            bridge.hovered = false;
            app.draw();
            assertThat(app.uiState().isPointerInScene()).isFalse();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();

            bridge.hovered = true;
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();

            // Return to ENTRY_MENU and open MEDIA_BOOTSTRAP -> OS cursor stays visible
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToEntryMenu()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenMediaSelection()));
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();

            // Click "Select Folder" button cleanly across release-then-press gate to hold chooserPending = true
            var layout = DesktopUiLayout.mediaBootstrap(state.logicalW, state.logicalH);
            state.cursorX = layout.selectButton().centreX();
            state.cursorY = layout.selectButton().centreY();
            app.draw();
            state.leftDown = true;
            app.draw();
            state.leftDown = false;
            assertThat(chooserStarted.await(5, TimeUnit.SECONDS)).isTrue();

            // Return to ENTRY_MENU while native chooser is open -> OS cursor visible, pointerInScene cleared (no double
            // cursor), and clicks blocked
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.CancelMediaSelection()));
            var viewport = new SceneViewport(320, 200, state.logicalW, state.logicalH);
            var newGamePoint = viewport.sceneToViewport(160.0, 60.0);
            state.cursorX = newGamePoint.x();
            state.cursorY = newGamePoint.y();
            app.draw();
            state.leftDown = true;
            app.draw();
            state.leftDown = false;
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(app.uiState().isPointerInScene()).isFalse();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();

            // Wait deterministically for chooser completion and verify DesktopApplication clears chooserPending and
            // hides
            // OS cursor
            releaseChooser.countDown();
            assertThat(chooserFinished.await(5, TimeUnit.SECONDS)).isTrue();
            long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!app.cursorController().isOsCursorHidden() && System.nanoTime() < deadlineNanos) {
                app.draw();
            }
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            // Synthetic smoke cursor override never hides OS cursor and still processes input when bridge.hovered ==
            // false
            bridge.hovered = false;
            app.setSmokeCursorPosition(500.0, 350.0);
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();
            assertThat(app.uiState().isPointerInScene()).isTrue();

            app.clearSmokeCursorPosition();
            app.draw();
            assertThat(app.uiState().isPointerInScene()).isFalse();

            // Runtime media failure transitions cleanly to MEDIA_BOOTSTRAP and restores OS cursor safely with Gdx.gl ==
            // null
            session.reportMediaFailure(new MediaRejection(
                    MediaRejectionReason.MISSING_REQUIRED_MEMBER,
                    "screen.backdrop",
                    "GRAFIKA/OPTIONS.PIC",
                    MediaManifestLoader.loadDefault().recipeId(),
                    MediaManifestLoader.loadDefault().recipeRevision(),
                    "Simulated runtime loss"));
            bridge.hovered = true;
            app.draw();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();
        } finally {
            releaseChooser.countDown();
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            Gdx.gl = prevGl;
            app.dispose();
        }
    }

    private static void advanceToCommandRoom(PlaySession session) {
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));
    }

    private static final class FakeCursorBridge implements DesktopCursorController.WindowCursorBridge {
        boolean focused = true;
        boolean hovered = true;
        boolean acceptModeChange = true;
        final List<Boolean> recordedHiddenStates = new ArrayList<>();

        @Override
        public boolean isFocused() {
            return focused;
        }

        @Override
        public boolean isHovered() {
            return hovered;
        }

        @Override
        public boolean setCursorHidden(boolean hidden) {
            if (!acceptModeChange) {
                return false;
            }
            recordedHiddenStates.add(hidden);
            return true;
        }
    }

    private static final class StubGdxState {
        int logicalW = 1000;
        int logicalH = 700;
        int backBufferW = 1000;
        int backBufferH = 700;
        double cursorX;
        double cursorY;
        float rawDeltaSeconds = 1.0f / 60.0f;
        boolean leftDown;
        boolean rightDown;
        final Set<Integer> justPressedKeys = new HashSet<>();
    }

    private static Graphics createGraphicsStub(StubGdxState state) {
        return (Graphics) Proxy.newProxyInstance(
                DesktopCursorControllerTest.class.getClassLoader(),
                new Class<?>[] {Graphics.class},
                (_, method, _) -> switch (method.getName()) {
                    case "getWidth" -> state.logicalW;
                    case "getHeight" -> state.logicalH;
                    case "getBackBufferWidth" -> state.backBufferW;
                    case "getBackBufferHeight" -> state.backBufferH;
                    case "getRawDeltaTime", "getDeltaTime" -> state.rawDeltaSeconds;
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Input createInputStub(StubGdxState state) {
        return (Input) Proxy.newProxyInstance(
                DesktopCursorControllerTest.class.getClassLoader(),
                new Class<?>[] {Input.class},
                (_, method, args) -> switch (method.getName()) {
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
                    case "isKeyJustPressed" -> state.justPressedKeys.contains((Integer) args[0]);
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Application createAppStub() {
        return (Application) Proxy.newProxyInstance(
                DesktopCursorControllerTest.class.getClassLoader(),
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
}
