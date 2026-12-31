package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.GL20;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Exercises automatic {@code 60 Hz} campaign clock progression, pause gating across screens/overlays/focus, single-step
 * hold coordination, {@code HOUR_READY} continuation, and GL frame-cache preservation via
 * {@link DesktopApplication#draw()}.
 */
class DesktopAutoClockTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    private static final class StubState {
        float rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
        int logicalW = 1000;
        int logicalH = 700;
        int backBufferW = 1250;
        int backBufferH = 875;
        double cursorX = 500.0;
        double cursorY = 350.0;
        boolean leftDown;
        boolean rightDown;
        final Set<Integer> pressedKeys = new HashSet<>();
        final Set<Integer> justPressedKeys = new HashSet<>();
    }

    @Test
    @DisplayName("Live Command Room starts time automatically and rolls 1 game hour after exactly 101 idle 60 Hz ticks")
    void commandRoomAdvancesOneHourAfter101IdleTicks(@TempDir Path tempDir) {
        var session = startSyntheticSession(tempDir, ImprovementSelections.allOff());
        var state = new StubState();
        withGdxStubs(state, () -> {
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            try {
                // Dismiss hero confirmation splash so Command Room clock is live.
                app.uiState().clearHeroConfirmationSplash();
                long initialVisual = session.visualRevisionFor(session.projection());

                for (int tick = 1; tick <= 100; tick++) {
                    app.draw();
                    assertThat(active(session).opportunityCounter())
                            .as("Counter after idle tick %d", tick)
                            .isEqualTo(tick);
                    assertThat(active(session).elapsedHours()).isZero();
                    assertThat(session.visualRevisionFor(session.projection())).isEqualTo(initialVisual);
                }

                app.draw();
                assertThat(active(session).elapsedHours()).isEqualTo(1);
                assertThat(active(session).opportunityCounter()).isZero();
                assertThat(session.visualRevisionFor(session.projection())).isGreaterThan(initialVisual);
            } finally {
                app.dispose();
            }
        });
    }

    @Test
    @DisplayName("Idle 60 Hz ticks pause on unfocused window, F12 settings overlay, and app.pause, then resume cleanly")
    void pausesOnFocusLossSettingsOverlayAndWindowPause(@TempDir Path tempDir) {
        var session = startSyntheticSession(tempDir, ImprovementSelections.allOff());
        var state = new StubState();
        var focused = new AtomicBoolean(true);
        withGdxStubs(state, () -> {
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            app.setWindowCursorBridgeForTesting(new DesktopCursorController.WindowCursorBridge() {
                @Override
                public boolean isFocused() {
                    return focused.get();
                }

                @Override
                public boolean isHovered() {
                    return focused.get();
                }

                @Override
                public boolean setCursorHidden(boolean hidden) {
                    return true;
                }
            });
            try {
                app.uiState().clearHeroConfirmationSplash();
                app.draw();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(2);

                // Unfocused window pauses automatic time.
                focused.set(false);
                for (int i = 0; i < 10; i++) {
                    app.draw();
                }
                assertThat(active(session).opportunityCounter()).isEqualTo(2);

                // Regaining focus resumes ticking immediately.
                focused.set(true);
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(3);

                // F12 Settings overlay pauses automatic time.
                state.justPressedKeys.add(Input.Keys.F12);
                app.draw();
                state.justPressedKeys.clear();
                assertThat(app.isSettingsOverlayOpen()).isTrue();
                for (int i = 0; i < 10; i++) {
                    app.draw();
                }
                assertThat(active(session).opportunityCounter()).isEqualTo(3);

                // Closing Settings overlay resumes ticking.
                state.justPressedKeys.add(Input.Keys.ESCAPE);
                app.draw();
                state.justPressedKeys.clear();
                assertThat(app.isSettingsOverlayOpen()).isFalse();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(4);

                // Window pause (minimised / hidden) stops ticking; resume restarts it.
                app.pause();
                for (int i = 0; i < 10; i++) {
                    app.draw();
                }
                assertThat(active(session).opportunityCounter()).isEqualTo(4);

                app.resume();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(5);

                // Zero-sized surface stops ticking cleanly.
                state.logicalW = 0;
                state.logicalH = 0;
                state.backBufferW = 0;
                state.backBufferH = 0;
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(5);
            } finally {
                app.dispose();
            }
        });
    }

    @Test
    @DisplayName(
            "Paused screens, dialogues, editors, modals, and blocking overlays stop time while Group Composition rename keeps running")
    void pausedContextsStopTimeWhileGroupRenameRuns(@TempDir Path tempDir) {
        var storage = new FileSaveStorage(tempDir);
        var session = startSyntheticSession(tempDir, storage, ImprovementSelections.allOff());
        var state = new StubState();
        withGdxStubs(state, () -> {
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            try {
                // Hero confirmation splash blocks automatic ticking until dismissed.
                app.uiState().showHeroConfirmationSplash(HeroId.HERO_ONE, DesktopUiState.DEFAULT_HERO_SPLASH_FRAMES);
                assertThat(app.uiState().heroConfirmationSplash()).isNotNull();
                for (int i = 0; i < 5; i++) {
                    app.draw();
                }
                assertThat(active(session).opportunityCounter()).isZero();
                app.uiState().clearHeroConfirmationSplash();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(1);

                // Local modal blocks time.
                app.uiState().showLocalModal("test:modal", List.of("Paused"));
                int atModal = active(session).opportunityCounter();
                app.draw();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atModal);
                app.uiState().clearLocalModal();

                // Campaign Disk pauses time.
                submitApplied(session, new GameCommand.OpenCampaignDisk());
                int atDisk = active(session).opportunityCounter();
                app.draw();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atDisk);

                // Inline Disk save editor pauses time.
                app.uiState().beginDiskSaveEditor(1, "Slot 1");
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atDisk);
                app.uiState().cancelInlineEditor();

                // Return to Command Room -> live.
                submitApplied(session, new GameCommand.ReturnToCommandRoom());
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atDisk + 1);

                // Advisor Dialogue pauses time while Commanders hiring runs.
                submitApplied(session, new GameCommand.OpenPersonnel());
                submitApplied(session, new GameCommand.HireCandidate("bruce-jordan"));
                int atCommanders = active(session).opportunityCounter();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atCommanders + 1);

                submitApplied(session, new GameCommand.OpenAdvisorDialogue(StaffRole.PILOT));
                int atAdvisor = active(session).opportunityCounter();
                app.draw();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atAdvisor);

                // Space Local Bar runs while Patron Dialogue pauses time.
                submitApplied(session, new GameCommand.ReturnToCommandRoom());
                submitApplied(session, new GameCommand.OpenSpaceLocal());
                int atBar = active(session).opportunityCounter();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atBar + 1);

                submitApplied(session, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
                int atPatron = active(session).opportunityCounter();
                app.draw();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atPatron);
                submitApplied(session, new GameCommand.CloseLocalDialogue());

                // Info-Buy runs outside qty editor and pauses inside qty editor.
                var homeEntry = active(session).economy().manufacturing().entries().stream()
                        .filter(entry -> !entry.requiresSpaceStation())
                        .findFirst()
                        .orElseThrow();
                submitApplied(session, new GameCommand.OpenCampaignDisk());
                submitApplied(session, new GameCommand.RequestSave(1, "shop-unlock"));
                CampaignSnapshot base = ((SaveStorage.LoadResult.Loaded)
                                storage.read(new SaveSlot.ManualSlot(1), CATALOGUE))
                        .snapshot();
                CampaignSnapshot unlockedShop = CampaignSnapshotFixture.mutate(
                                base,
                                f -> f.markInvention(homeEntry.inventionId(), ResearchKnowledge.DONE, -1)
                                        .setFleetAccess(true, List.of(true, true, true, true)))
                        .toBuilder()
                        .activeScreen("INFO_BUY")
                        .admittedContext(Context.RUNNING)
                        .build();
                storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, unlockedShop);
                submitApplied(session, new GameCommand.OpenCampaignDisk());
                submitApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
                int atShop = active(session).opportunityCounter();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atShop + 1);
                submitApplied(session, new GameCommand.OpenManufacturingEditor(homeEntry.recipeId()));
                int atQtyEdit = active(session).opportunityCounter();
                app.draw();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atQtyEdit);
                submitApplied(session, new GameCommand.CancelManufacturingOrder());

                // New Fleet Group pauses time.
                submitApplied(session, new GameCommand.ReturnToCommandRoom());
                submitApplied(session, new GameCommand.OpenShipInfo());
                submitApplied(session, new GameCommand.OpenNewFleetEditor());
                int atNewGroup = active(session).opportunityCounter();
                app.draw();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atNewGroup);

                // Group Composition keeps running even during non-blocking inline group rename (Decision #3).
                submitApplied(session, new GameCommand.SetNewFleetEditorName("Scout 1"));
                submitApplied(session, new GameCommand.CommitNewFleetGroup());
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
                submitApplied(session, new GameCommand.BeginGroupRename());
                app.uiState().fleet().activateGroupRename("Scout 1");
                int atRename = active(session).opportunityCounter();
                app.draw();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(atRename + 2);
            } finally {
                app.dispose();
            }
        });
    }

    @Test
    @DisplayName("Clock holds and held H advance once per tick without double-stepping alongside passive ticking")
    void clockHoldsAndHeldHDoNotDoubleStep(@TempDir Path tempDir) {
        var session =
                startSyntheticSession(tempDir, ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true));
        var state = new StubState();
        var viewport = new SceneViewport(320, 200, state.logicalW, state.logicalH);
        withGdxStubs(state, () -> {
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            try {
                app.uiState().clearHeroConfirmationSplash();

                // Left-hold CLOCK_SLOW: arm PressGate with a released observation first, then press on the clock.
                var clockPt = viewport.sceneToViewport(260.5, 40.5);
                state.cursorX = clockPt.x();
                state.cursorY = clockPt.y();
                state.leftDown = false;
                state.rawDeltaSeconds = 0.0f;
                app.draw();
                state.leftDown = true;
                state.rawDeltaSeconds = 0.0f;
                app.draw();
                assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.CLOCK_SLOW);
                assertThat(active(session).opportunityCounter()).isEqualTo(95);

                state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
                for (int i = 1; i <= 5; i++) {
                    app.draw();
                    assertThat(active(session).opportunityCounter()).isEqualTo(95 + i);
                    assertThat(active(session).elapsedHours()).isZero();
                }
                app.draw();
                assertThat(active(session).elapsedHours()).isEqualTo(1);
                assertThat(active(session).opportunityCounter()).isZero();

                // Right-hold CLOCK_FAST: exactly 1 hour per tick.
                state.leftDown = false;
                state.rawDeltaSeconds = 0.0f;
                app.draw();
                state.rightDown = true;
                state.rawDeltaSeconds = 0.0f;
                app.draw();
                assertThat(active(session).elapsedHours()).isEqualTo(2);
                state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
                app.draw();
                assertThat(active(session).elapsedHours()).isEqualTo(3);

                // Held H: exactly 1 step per 60 Hz tick (not 2).
                state.rightDown = false;
                state.rawDeltaSeconds = 0.0f;
                app.draw();
                state.pressedKeys.add(Input.Keys.H);
                state.justPressedKeys.add(Input.Keys.H);
                state.rawDeltaSeconds = 0.0f;
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(96);

                state.justPressedKeys.clear();
                state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(97);
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(98);
            } finally {
                app.dispose();
            }
        });
    }

    @Test
    @DisplayName("Multi-tick catch-up stops advancing immediately when an earlier tick raises a blocking notice")
    void multiTickCatchUpStopsWhenHourRaisesNotice(@TempDir Path tempDir) {
        var storage = new FileSaveStorage(tempDir);
        var session = PlaySession.forPositionedNoticeTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                55L,
                storage);
        submitApplied(session, new GameCommand.OpenNewGameSetup());
        submitApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        submitApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));

        // Position counter at 99 so tick 1 reaches 100, tick 2 rolls hour 1 + raises notice, ticks 3..4 must NOT
        // dispatch AdvanceOpportunity.
        for (int i = 0; i < 99; i++) {
            submitApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        assertThat(active(session).opportunityCounter()).isEqualTo(99);
        long revisionBefore = session.projection().revision();

        var state = new StubState();
        state.rawDeltaSeconds = (float) (PresentationClock.FIXED_STEP_SECONDS * 4.0 + 0.001);
        withGdxStubs(state, () -> {
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            try {
                app.uiState().clearHeroConfirmationSplash();
                app.draw();
                assertThat(active(session).elapsedHours()).isEqualTo(1);
                assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), session.projection()))
                        .isTrue();
                // HourSequence clears opportunityCounter to 0 at end of hour after blocking notices are acknowledged.
                assertThat(active(session).opportunityCounter()).isEqualTo(101);
                assertThat(session.projection().revision() - revisionBefore).isEqualTo(2);
                assertThat(app.statusBanner()).isEmpty();
            } finally {
                app.dispose();
            }
        });
    }

    @Test
    @DisplayName("Loading an HOUR_READY autosave automatically resolves the owed hour on the first live focused tick")
    void hourReadyAutosaveAutoContinuesOnFirstFocusedTick(@TempDir Path tempDir) {
        var storage = new FileSaveStorage(tempDir);
        var session = startSyntheticSession(
                tempDir, storage, ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true));
        submitApplied(session, new GameCommand.QuickSave());
        CampaignSnapshot base =
                ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.RollingSlot(), CATALOGUE)).snapshot();
        CampaignSnapshot hourReady = base.toBuilder()
                .opportunityCounter(101)
                .continuation(ContinuationKind.HOUR_READY)
                .admittedPhase(Phase.WAITING)
                .admittedContext(Context.RUNNING)
                .activeScreen("COMMAND_ROOM")
                .build();
        storage.write(new SaveSlot.RollingSlot(), SaveKind.AUTOSAVE, hourReady);
        submitApplied(session, new GameCommand.OpenCampaignDisk());
        submitApplied(session, new GameCommand.LoadSave(new SaveSlot.RollingSlot()));
        assertThat(active(session).owedHourPending()).isTrue();
        assertThat(active(session).elapsedHours()).isZero();

        var state = new StubState();
        withGdxStubs(state, () -> {
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            try {
                app.uiState().clearHeroConfirmationSplash();
                app.draw();
                assertThat(active(session).owedHourPending()).isFalse();
                assertThat(active(session).elapsedHours()).isEqualTo(1);
                assertThat(active(session).opportunityCounter()).isZero();
            } finally {
                app.dispose();
            }
        });
    }

    @Test
    @DisplayName(
            "Initial H press and clock clicks on real 60 Hz frames advance once without sharing a passive tick step")
    void initialPressFramesDoNotDoubleStepWithPassiveClock(@TempDir Path tempDir) {
        var session =
                startSyntheticSession(tempDir, ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true));
        var state = new StubState();
        var focused = new AtomicBoolean(true);
        var viewport = new SceneViewport(320, 200, state.logicalW, state.logicalH);
        withGdxStubs(state, () -> {
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            app.setWindowCursorBridgeForTesting(new DesktopCursorController.WindowCursorBridge() {
                @Override
                public boolean isFocused() {
                    return focused.get();
                }

                @Override
                public boolean isHovered() {
                    return focused.get();
                }

                @Override
                public boolean setCursorHidden(boolean hidden) {
                    return true;
                }
            });
            try {
                app.uiState().clearHeroConfirmationSplash();
                state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;

                // Initial left-click CLOCK_SLOW at counter == 0 boosts to 95 (not 96).
                var clockPt = viewport.sceneToViewport(260.5, 40.5);
                state.cursorX = clockPt.x();
                state.cursorY = clockPt.y();
                state.leftDown = false;
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(1);

                state.leftDown = true;
                app.draw();
                assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.CLOCK_SLOW);
                assertThat(active(session).opportunityCounter()).isEqualTo(95);

                // Release mouse -> passive ticking resumes at 1 step/tick.
                state.leftDown = false;
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(96);

                // Initial H press at counter == 96 advances to 97 (not 98).
                state.pressedKeys.add(Input.Keys.H);
                state.justPressedKeys.add(Input.Keys.H);
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(97);

                // Release H -> passive ticking resumes at 1 step/tick (98, 99, 100).
                state.justPressedKeys.clear();
                state.pressedKeys.clear();
                app.draw();
                app.draw();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(100);

                // Initial H press at counter == 100 rolls hour 1 with counter == 0 (not 96).
                state.pressedKeys.add(Input.Keys.H);
                state.justPressedKeys.add(Input.Keys.H);
                app.draw();
                assertThat(active(session).elapsedHours()).isEqualTo(1);
                assertThat(active(session).opportunityCounter()).isZero();

                // Advance to counter == 100, then right-click CLOCK_FAST -> rolls exactly 1 hour (not 2).
                state.justPressedKeys.clear();
                state.pressedKeys.clear();
                for (int i = 0; i < 100; i++) {
                    submitApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                }
                assertThat(active(session).opportunityCounter()).isEqualTo(100);
                state.rightDown = true;
                app.draw();
                assertThat(active(session).elapsedHours()).isEqualTo(2);
                assertThat(active(session).opportunityCounter()).isZero();
            } finally {
                app.dispose();
            }
        });
    }

    @Test
    @DisplayName("HOUR_READY autosave stays pending while unfocused or in F12 settings, then resolves on focus return")
    void hourReadyAutosaveStaysPendingWhileUnfocusedOrInSettings(@TempDir Path tempDir) {
        var storage = new FileSaveStorage(tempDir);
        var session = startSyntheticSession(
                tempDir, storage, ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true));
        submitApplied(session, new GameCommand.QuickSave());
        CampaignSnapshot base =
                ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.RollingSlot(), CATALOGUE)).snapshot();
        CampaignSnapshot hourReady = base.toBuilder()
                .opportunityCounter(101)
                .continuation(ContinuationKind.HOUR_READY)
                .admittedPhase(Phase.WAITING)
                .admittedContext(Context.RUNNING)
                .activeScreen("COMMAND_ROOM")
                .build();
        storage.write(new SaveSlot.RollingSlot(), SaveKind.AUTOSAVE, hourReady);
        submitApplied(session, new GameCommand.OpenCampaignDisk());
        submitApplied(session, new GameCommand.LoadSave(new SaveSlot.RollingSlot()));

        var state = new StubState();
        var focused = new AtomicBoolean(false);
        withGdxStubs(state, () -> {
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            app.setWindowCursorBridgeForTesting(new DesktopCursorController.WindowCursorBridge() {
                @Override
                public boolean isFocused() {
                    return focused.get();
                }

                @Override
                public boolean isHovered() {
                    return focused.get();
                }

                @Override
                public boolean setCursorHidden(boolean hidden) {
                    return true;
                }
            });
            try {
                app.uiState().clearHeroConfirmationSplash();
                app.draw();
                app.draw();
                assertThat(active(session).owedHourPending()).isTrue();
                assertThat(active(session).elapsedHours()).isZero();

                // Focus returns while opening F12 Settings -> still pending.
                focused.set(true);
                state.justPressedKeys.add(Input.Keys.F12);
                app.draw();
                state.justPressedKeys.clear();
                assertThat(app.isSettingsOverlayOpen()).isTrue();
                app.draw();
                assertThat(active(session).owedHourPending()).isTrue();
                assertThat(active(session).elapsedHours()).isZero();

                // Closing Settings stops suppressing the clock; next focused tick resolves the owed hour.
                state.justPressedKeys.add(Input.Keys.ESCAPE);
                app.draw();
                state.justPressedKeys.clear();
                assertThat(app.isSettingsOverlayOpen()).isFalse();
                app.draw();
                assertThat(active(session).owedHourPending()).isFalse();
                assertThat(active(session).elapsedHours()).isEqualTo(1);
            } finally {
                app.dispose();
            }
        });
    }

    @Test
    @DisplayName(
            "Main Computer reuses cached GL canvas across idle clock-only ticks 1..100 and recomposites on tick 101")
    void idleLiveScreenReusesCachedCanvasAcrossClockOnlyTicks(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        submitApplied(session, new GameCommand.OpenNewGameSetup());
        submitApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        submitApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        submitApplied(session, new GameCommand.OpenMainComputer());

        var state = new StubState();
        withGdxStubs(state, () -> {
            var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
            try {
                app.create();
                app.uiState().clearHeroConfirmationSplash();
                state.rawDeltaSeconds = 0.0f;
                app.draw();
                long baseFull = app.presenter().fullPresents();
                long baseCached = app.presenter().cachedPresents();

                state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
                for (int tick = 1; tick <= 100; tick++) {
                    app.draw();
                    assertThat(active(session).opportunityCounter()).isEqualTo(tick);
                    assertThat(app.presenter().fullPresents())
                            .as("Tick %d must reuse cached canvas", tick)
                            .isEqualTo(baseFull);
                    assertThat(app.presenter().cachedPresents()).isEqualTo(baseCached + tick);
                }

                // Tick 101 rolls the hour and updates the displayed date -> must recomposite.
                app.draw();
                assertThat(active(session).elapsedHours()).isEqualTo(1);
                assertThat(app.presenter().fullPresents()).isEqualTo(baseFull + 1);
            } finally {
                app.dispose();
            }
        });
    }

    @Test
    @DisplayName("Shift+Space, Space, and T on real 60 Hz frames advance once without sharing a passive tick step")
    void shiftSpaceSpaceAndTDoNotDoubleStepWithPassiveClock(@TempDir Path tempDir) {
        var session =
                startSyntheticSession(tempDir, ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true));
        var state = new StubState();
        var focused = new AtomicBoolean(true);
        withGdxStubs(state, () -> {
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            app.setWindowCursorBridgeForTesting(new DesktopCursorController.WindowCursorBridge() {
                @Override
                public boolean isFocused() {
                    return focused.get();
                }

                @Override
                public boolean isHovered() {
                    return focused.get();
                }

                @Override
                public boolean setCursorHidden(boolean hidden) {
                    return true;
                }
            });
            try {
                app.uiState().clearHeroConfirmationSplash();
                state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;

                // Shift+Space boosts to 95 (not 96).
                state.pressedKeys.add(Input.Keys.SHIFT_LEFT);
                state.pressedKeys.add(Input.Keys.SPACE);
                state.justPressedKeys.add(Input.Keys.SPACE);
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(95);
                assertThat(active(session).elapsedHours()).isZero();

                // T advances from 95 to 96 (not 97).
                state.pressedKeys.clear();
                state.justPressedKeys.clear();
                state.pressedKeys.add(Input.Keys.T);
                state.justPressedKeys.add(Input.Keys.T);
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(96);
                assertThat(active(session).elapsedHours()).isZero();

                // Space boosts to 100 without rolling over to hour 1.
                state.pressedKeys.clear();
                state.justPressedKeys.clear();
                state.pressedKeys.add(Input.Keys.SPACE);
                state.justPressedKeys.add(Input.Keys.SPACE);
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(100);
                assertThat(active(session).elapsedHours()).isZero();

                // T at 100 rolls exactly hour 1, counter 0.
                state.pressedKeys.clear();
                state.justPressedKeys.clear();
                state.pressedKeys.add(Input.Keys.T);
                state.justPressedKeys.add(Input.Keys.T);
                app.draw();
                assertThat(active(session).elapsedHours()).isEqualTo(1);
                assertThat(active(session).opportunityCounter()).isZero();
            } finally {
                app.dispose();
            }
        });
    }

    @Test
    @DisplayName(
            "Dismissing a blocking notice modal or loading from Campaign Disk does not tick passive time on the dismissal frame")
    void dismissingNoticeOrLeavingDiskDoesNotTickPassiveClockOnSameFrame(@TempDir Path tempDir) {
        var storage = new FileSaveStorage(tempDir);
        var session = PlaySession.forPositionedNoticeTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true),
                55L,
                storage);
        submitApplied(session, new GameCommand.OpenNewGameSetup());
        submitApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        submitApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        for (int i = 0; i < 101; i++) {
            submitApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        assertThat(active(session).elapsedHours()).isEqualTo(1);
        assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.IdeaReady.class);

        var state = new StubState();
        var focused = new AtomicBoolean(true);
        withGdxStubs(state, () -> {
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            app.setWindowCursorBridgeForTesting(new DesktopCursorController.WindowCursorBridge() {
                @Override
                public boolean isFocused() {
                    return focused.get();
                }

                @Override
                public boolean isHovered() {
                    return focused.get();
                }

                @Override
                public boolean setCursorHidden(boolean hidden) {
                    return true;
                }
            });
            try {
                app.uiState().clearHeroConfirmationSplash();
                state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;

                // Dismissing the blocking notice modal via Enter leaves counter at 0 on the dismissal frame.
                state.pressedKeys.add(Input.Keys.ENTER);
                state.justPressedKeys.add(Input.Keys.ENTER);
                app.draw();
                assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
                assertThat(active(session).elapsedHours()).isEqualTo(1);
                assertThat(active(session).opportunityCounter()).isZero();

                // Next live frame resumes ticking.
                state.pressedKeys.clear();
                state.justPressedKeys.clear();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(1);

                // Returning from Campaign Disk via Escape leaves counter unchanged on the transition frame.
                submitApplied(session, new GameCommand.OpenCampaignDisk());
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
                state.pressedKeys.add(Input.Keys.ESCAPE);
                state.justPressedKeys.add(Input.Keys.ESCAPE);
                app.draw();
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
                assertThat(active(session).opportunityCounter()).isEqualTo(1);

                // Next live frame resumes ticking.
                state.pressedKeys.clear();
                state.justPressedKeys.clear();
                app.draw();
                assertThat(active(session).opportunityCounter()).isEqualTo(2);
            } finally {
                app.dispose();
            }
        });
    }

    private static PlaySession startSyntheticSession(Path tempDir, ImprovementSelections improvements) {
        return startSyntheticSession(tempDir, new FileSaveStorage(tempDir), improvements);
    }

    private static PlaySession startSyntheticSession(
            Path tempDir, SaveStorage storage, ImprovementSelections improvements) {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), improvements, 62L, storage);
        submitApplied(session, new GameCommand.OpenNewGameSetup());
        submitApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        submitApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        return session;
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static void submitApplied(PlaySession session, GameCommand command) {
        var outcome =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        assertThat(outcome.status())
                .as("Expected APPLIED for %s (%s)", command, outcome.detail())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static void withGdxStubs(StubState state, Runnable action) {
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        GL20 prevGl = Gdx.gl;
        try {
            Gdx.graphics = (Graphics) Proxy.newProxyInstance(
                    DesktopAutoClockTest.class.getClassLoader(), new Class<?>[] {Graphics.class}, (_, method, _) -> {
                        return switch (method.getName()) {
                            case "getWidth" -> state.logicalW;
                            case "getHeight" -> state.logicalH;
                            case "getBackBufferWidth" -> state.backBufferW;
                            case "getBackBufferHeight" -> state.backBufferH;
                            case "getRawDeltaTime", "getDeltaTime" -> state.rawDeltaSeconds;
                            case "getDisplayMode" -> new Graphics.DisplayMode(1920, 1080, 60, 32) {};
                            default -> defaultValue(method.getReturnType());
                        };
                    });
            Gdx.input = (Input) Proxy.newProxyInstance(
                    DesktopAutoClockTest.class.getClassLoader(), new Class<?>[] {Input.class}, (_, method, args) -> {
                        return switch (method.getName()) {
                            case "getX" -> (int) Math.round(state.cursorX);
                            case "getY" -> (int) Math.round(state.cursorY);
                            case "isButtonPressed" -> {
                                int button = (Integer) args[0];
                                yield button == Input.Buttons.LEFT
                                        ? state.leftDown
                                        : (button == Input.Buttons.RIGHT && state.rightDown);
                            }
                            case "isKeyPressed" -> state.pressedKeys.contains((Integer) args[0]);
                            case "isKeyJustPressed" -> state.justPressedKeys.contains((Integer) args[0]);
                            default -> defaultValue(method.getReturnType());
                        };
                    });
            Gdx.app = (Application) Proxy.newProxyInstance(
                    DesktopAutoClockTest.class.getClassLoader(),
                    new Class<?>[] {Application.class},
                    (_, method, _) -> defaultValue(method.getReturnType()));
            Gdx.gl = null;
            action.run();
        } finally {
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            Gdx.gl = prevGl;
        }
    }

    private static Object defaultValue(Class<?> returnType) {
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
        return null;
    }
}
