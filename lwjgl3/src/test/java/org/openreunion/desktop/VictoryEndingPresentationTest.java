package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.cutscene.OpeningCutscenePresentation;
import org.openreunion.desktop.cutscene.SkipPromptKind;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionId;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.ui.geometry.SceneViewport;

class VictoryEndingPresentationTest {

    @Test
    @DisplayName(
            "ClassicVictoryEndingView reports indexed rendering, rejects missing TX1 via VictoryEndingRenderer, and renders black on COMPLETED")
    void classicViewDelegatesVerificationAndCompletedFrame() {
        VictoryEndingPresentation view = new ClassicVictoryEndingView();
        var repo = new MediaRoleRepository();
        var emptySet = emptyMediaSet();
        var canvas = new IndexedCanvas();
        var dac = new VgaDac();
        var ui = new DesktopUiState();

        assertThat(view.rendersToIndexedCanvas()).isTrue();
        assertThatThrownBy(() -> view.verifyAllResources(repo, emptySet))
                .isInstanceOf(MediaVerificationException.class)
                .hasMessageContaining("VICTORY/TX1.PIC");
        assertThatThrownBy(() -> view.renderToIndexedCanvas(canvas, dac, repo, emptySet, ui))
                .isInstanceOf(MediaVerificationException.class)
                .hasMessageContaining("VICTORY/TX1.PIC");

        ui.syncScreenTransition(SessionId.generate(), NavigationScreen.VICTORY_ENDING);
        while (ui.victoryStage() != VictoryStage.COMPLETED) {
            ui.advanceFrameTimers();
        }
        canvas.clear(77);
        view.renderToIndexedCanvas(canvas, dac, repo, emptySet, ui);
        assertThat(canvas.pixelAt(0, 0)).isZero();
        assertThat(dac.sixBitChannel(0, 0)).isZero();
        view.reset();
        view.dispose();
    }

    @Test
    @DisplayName(
            "DesktopUiState rejects null VictoryEndingPresentation, updates VisualSnapshot on swap, resets on transition, and skips DesktopScreenCompositor indexed path when non-indexed")
    void customNonIndexedViewSwapsCleanlyAndSkipsIndexedComposite() {
        var ui = new DesktopUiState();
        var custom = new RecordingVictoryView(false);
        var beforeSnapshot = ui.visualSnapshot();

        assertThatThrownBy(() -> ui.setVictoryEndingPresentation(null)).isInstanceOf(NullPointerException.class);
        ui.setVictoryEndingPresentation(custom);
        assertThat(ui.victoryEndingPresentation()).isSameAs(custom);
        assertThat(ui.visualSnapshot()).isNotEqualTo(beforeSnapshot);

        SessionId sessionId = SessionId.generate();
        ui.syncScreenTransition(sessionId, NavigationScreen.VICTORY_ENDING);
        assertThat(custom.resetCount).isEqualTo(1);
        ui.advanceFrameTimers();
        ui.markVictoryExitDispatched();
        assertThat(ui.victoryStageTick()).isEqualTo(1);
        assertThat(ui.isVictoryExitDispatched()).isTrue();
        // Leaving VICTORY_ENDING within the same session resets stage, tick, exit flag, and view.
        ui.syncScreenTransition(sessionId, NavigationScreen.ENTRY_MENU);
        assertThat(ui.victoryStage()).isEqualTo(VictoryStage.TX1);
        assertThat(ui.victoryStageTick()).isZero();
        assertThat(ui.isVictoryExitDispatched()).isFalse();
        assertThat(custom.resetCount).isEqualTo(2);

        // Exiting after reaching COMPLETED retains COMPLETED while still resetting the view.
        ui.syncScreenTransition(sessionId, NavigationScreen.VICTORY_ENDING);
        assertThat(custom.resetCount).isEqualTo(3);
        for (int i = 0; i < 3_500 && ui.victoryStage() != VictoryStage.COMPLETED; i++) {
            ui.advanceFrameTimers();
        }
        assertThat(ui.victoryStage()).isEqualTo(VictoryStage.COMPLETED);
        ui.markVictoryExitDispatched();
        ui.syncScreenTransition(sessionId, NavigationScreen.EXITED);
        assertThat(ui.victoryStage()).isEqualTo(VictoryStage.COMPLETED);
        assertThat(ui.isVictoryExitDispatched()).isTrue();
        assertThat(custom.resetCount).isEqualTo(4);

        var presenter = new OriginalCanvasPresenter(ScalingMode.NEAREST);
        presenter.canvas().clear(42);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                17L,
                SaveStorage.unavailable());
        SessionProjection base = session.projection();
        var victoryProjection = new SessionProjection(
                base.sessionId(),
                base.revision(),
                base.health(),
                NavigationScreen.VICTORY_ENDING,
                base.campaignCreated(),
                base.mediaState(),
                base.improvementSelections(),
                base.campaign(),
                base.saveRequestStatus(),
                base.legalNextCommands());
        String key = DesktopScreenCompositor.renderOriginalFrame(
                presenter,
                new MediaRoleRepository(),
                emptyMediaSet(),
                catalogue,
                victoryProjection,
                ui,
                List.of(),
                SaveSlotLabelStore.inMemory());
        assertThat(key).startsWith("VICTORY_ENDING:");
        assertThat(custom.indexedRenderCount).isZero();
        assertThat(presenter.canvas().pixelAt(0, 0)).isEqualTo(42);
    }

    @Test
    @DisplayName(
            "DesktopApplication delegates activeIntroLogicalViewport and render, stops active intro on media rebind, contains dispose faults, and handles direct Victory missing-media recovery")
    void entryApplicationWiresSwappedVictoryAndCutsceneSeams(@TempDir Path tempDir) throws Exception {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("prefs.json"));
        ApplicationPreferences prefs = ApplicationPreferences.defaults();
        prefStore.save(prefs);
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                91L,
                SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(session, prefStore.load(), prefStore);
        var customVictory = new RecordingVictoryView(false);
        var firstIntro = new RecordingCutscenePresentation();
        var customIntro = new RecordingCutscenePresentation();

        app.uiState().setVictoryEndingPresentation(customVictory);
        app.setOpeningCutscenePresentationForTesting(firstIntro);
        // Replacing an installed presentation disposes the previous instance.
        app.setOpeningCutscenePresentationForTesting(customIntro);
        assertThat(firstIntro.disposeCount).isEqualTo(1);

        customIntro.active = true;
        assertThat(app.isOpeningIntroActive()).isTrue();
        assertThatThrownBy(app::openingIntroForTesting).isInstanceOf(IllegalStateException.class);
        SceneViewport vp = app.activeIntroLogicalViewport(1920, 1080, 1920, 1080);
        assertThat(vp.sceneWidth()).isEqualTo(1920);
        assertThat(vp.sceneHeight()).isEqualTo(1080);
        app.renderCpuFrameForTesting();
        assertThat(customIntro.lastRenderW).isEqualTo(1920);
        assertThat(customIntro.lastRenderH).isEqualTo(1080);

        // Media rebind during an active intro stops the intro and resets the Victory view.
        app.handleMediaBindingChangeForTesting(emptyMediaSet());
        assertThat(customIntro.stopCount).isEqualTo(1);
        assertThat(customIntro.active).isFalse();
        assertThat(customVictory.resetCount).isEqualTo(1);

        // resolveCutsceneMediaSet rejects calls when no media set is active.
        assertThatThrownBy(app::resolveCutsceneMediaSet).isInstanceOf(IllegalStateException.class);

        // Direct Victory rendering reports missing media cleanly when no media set is admitted.
        assertThat(app.renderDirectVictoryEndingOrRecover(session.projection(), 1920, 1080))
                .isFalse();
        assertThat(customVictory.directRenderCount).isZero();

        // Runtime media failure resets Victory view and stops intro.
        customIntro.active = true;
        app.handleRuntimeMediaFailure(
                emptyMediaSet(),
                new MediaVerificationException(new MediaRejection(
                        MediaRejectionReason.MISSING_REQUIRED_MEMBER, "test", "X.PIC", "test", 1, "missing")));
        assertThat(customIntro.stopCount).isEqualTo(2);
        assertThat(customVictory.resetCount).isEqualTo(2);

        // Disposal failure from openingIntro still disposes victoryEndingPresentation, and second dispose is a no-op.
        var boom = new IllegalStateException("intro dispose boom");
        customIntro.throwOnDispose = boom;
        assertThatThrownBy(app::dispose).isSameAs(boom);
        assertThat(customIntro.disposeCount).isEqualTo(1);
        assertThat(customVictory.disposeCount).isEqualTo(1);
        app.dispose();
        assertThat(customIntro.disposeCount).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "DesktopApplication with admitted media drives renderDirect happy path and failure recovery, re-verifies swapped Victory views, and clears activeCutsceneMediaSet on runtime start failure and completion")
    void entryApplicationHandlesAdmittedMediaDirectRenderVerificationAndCutsceneCleanup(@TempDir Path tempDir)
            throws Exception {
        byte[] modBytes = minimalProTrackerMod();
        Path mediaRoot = tempDir.resolve("media");
        Path modFile = mediaRoot.resolve("VICTORY/ENDSEQ.MOD");
        Files.createDirectories(modFile.getParent());
        Files.write(modFile, modBytes);
        String sha = MediaAdmission.sha256Hex(modBytes);
        var recipe = new MediaRecipe(
                "victory-seam-test",
                1,
                16,
                List.of(new MediaRecipe.EditionVariant(
                        "victory-seam-test",
                        List.of(new MediaRecipe.RequiredMember(
                                "music.mod", "VICTORY/ENDSEQ.MOD", modBytes.length, sha)))));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("prefs.json"));
        ApplicationPreferences prefs = ApplicationPreferences.defaults().withMediaDirectory(mediaRoot);
        prefStore.save(prefs);
        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                recipe,
                91L,
                SaveStorage.unavailable(),
                () -> 91L);
        var app = DesktopApplication.forTesting(session, prefStore.load(), prefStore);
        try {
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            var viewOne = new RecordingVictoryView(false);
            var viewTwo = new RecordingVictoryView(false);
            SessionProjection victoryProj = victoryProjectionOf(session);

            // Swapping VictoryEndingPresentation on the same AdmittedMediaSet triggers re-verification.
            app.uiState().setVictoryEndingPresentation(viewOne);
            assertThat(app.verifyVictoryEndingMediaIfNeededForTesting(victoryProj))
                    .isFalse();
            assertThat(viewOne.verifyCount).isEqualTo(1);
            assertThat(app.verifyVictoryEndingMediaIfNeededForTesting(victoryProj))
                    .isFalse();
            assertThat(viewOne.verifyCount).isEqualTo(1);
            app.uiState().setVictoryEndingPresentation(viewTwo);
            assertThat(app.verifyVictoryEndingMediaIfNeededForTesting(victoryProj))
                    .isFalse();
            assertThat(viewTwo.verifyCount).isEqualTo(1);

            // Direct Victory rendering succeeds with admitted media and recovers cleanly on MediaVerificationException.
            assertThat(app.renderDirectVictoryEndingOrRecover(victoryProj, 1920, 1080))
                    .isTrue();
            assertThat(viewTwo.directRenderCount).isEqualTo(1);
            assertThat(viewTwo.lastDirectW).isEqualTo(1920);
            assertThat(viewTwo.lastDirectH).isEqualTo(1080);

            // Non-MediaVerificationException thrown during startOpeningIntro() still clears activeCutsceneMediaSet.
            var customIntro = new RecordingCutscenePresentation();
            customIntro.throwOnStart = new IllegalStateException("start boom");
            app.setOpeningCutscenePresentationForTesting(customIntro);
            assertThatThrownBy(app::startOpeningIntro).isInstanceOf(IllegalStateException.class);
            assertThat(app.resolveCutsceneMediaSet()).isSameAs(admitted);

            // Completing the intro via stepAnimationFrameForTesting clears activeCutsceneMediaSet.
            customIntro.throwOnStart = null;
            customIntro.finishOnNextUpdate = true;
            assertThat(app.startOpeningIntro()).isTrue();
            app.stepAnimationFrameForTesting();
            assertThat(app.isOpeningIntroActive()).isFalse();

            // Direct Victory rendering recovers cleanly on MediaVerificationException, unbinding media so
            // resolveCutsceneMediaSet confirms activeCutsceneMediaSet was cleared too.
            viewTwo.throwOnDirect = new MediaVerificationException(new MediaRejection(
                    MediaRejectionReason.MISSING_REQUIRED_MEMBER,
                    "victory",
                    "X.PIC",
                    "victory-seam-test",
                    1,
                    "missing"));
            assertThat(app.renderDirectVictoryEndingOrRecover(victoryProj, 1920, 1080))
                    .isFalse();
            assertThat(viewTwo.resetCount).isEqualTo(1);
            assertThatThrownBy(app::resolveCutsceneMediaSet).isInstanceOf(IllegalStateException.class);
        } finally {
            app.dispose();
        }
    }

    private static SessionProjection victoryProjectionOf(PlaySession session) {
        SessionProjection base = session.projection();
        return new SessionProjection(
                base.sessionId(),
                base.revision(),
                base.health(),
                NavigationScreen.VICTORY_ENDING,
                base.campaignCreated(),
                base.mediaState(),
                base.improvementSelections(),
                base.campaign(),
                base.saveRequestStatus(),
                base.legalNextCommands());
    }

    private static byte[] minimalProTrackerMod() {
        byte[] mod = new byte[1084 + 1024];
        mod[950] = 1;
        mod[1080] = 'M';
        mod[1081] = '.';
        mod[1082] = 'K';
        mod[1083] = '.';
        return mod;
    }

    private static AdmittedMediaSet emptyMediaSet() {
        return new AdmittedMediaSet("test", 1, "test", Path.of("."), Map.of(), 1);
    }

    private static final class RecordingVictoryView implements VictoryEndingPresentation {
        private final boolean indexed;
        int verifyCount;
        int indexedRenderCount;
        int directRenderCount;
        int lastDirectW;
        int lastDirectH;
        int resetCount;
        int disposeCount;
        MediaVerificationException throwOnDirect;

        RecordingVictoryView(boolean indexed) {
            this.indexed = indexed;
        }

        @Override
        public boolean rendersToIndexedCanvas() {
            return indexed;
        }

        @Override
        public void verifyAllResources(MediaRoleRepository repo, AdmittedMediaSet mediaSet) {
            verifyCount++;
        }

        @Override
        public void renderToIndexedCanvas(
                IndexedCanvas canvas,
                VgaDac dac,
                MediaRoleRepository repo,
                AdmittedMediaSet mediaSet,
                VictoryEndingUiView ui) {
            indexedRenderCount++;
        }

        @Override
        public void renderDirect(
                int framebufferWidth,
                int framebufferHeight,
                MediaRoleRepository repo,
                AdmittedMediaSet mediaSet,
                VictoryEndingUiView ui) {
            directRenderCount++;
            lastDirectW = framebufferWidth;
            lastDirectH = framebufferHeight;
            if (throwOnDirect != null) {
                throw throwOnDirect;
            }
        }

        @Override
        public void reset() {
            resetCount++;
        }

        @Override
        public void dispose() {
            disposeCount++;
        }
    }

    private static final class RecordingCutscenePresentation implements OpeningCutscenePresentation {
        boolean active;
        boolean finishOnNextUpdate;
        int stopCount;
        int disposeCount;
        int lastRenderW;
        int lastRenderH;
        RuntimeException throwOnStart;
        RuntimeException throwOnDispose;

        @Override
        public void start(AdmittedMediaSet mediaSet) {
            if (throwOnStart != null) {
                throw throwOnStart;
            }
            active = true;
        }

        @Override
        public void stop() {
            active = false;
            stopCount++;
        }

        @Override
        public void dispose() {
            disposeCount++;
            if (throwOnDispose != null) {
                throw throwOnDispose;
            }
        }

        @Override
        public boolean update(double deltaSeconds) {
            if (finishOnNextUpdate) {
                finishOnNextUpdate = false;
                active = false;
                return true;
            }
            return false;
        }

        @Override
        public void observePointer(
                int pressedButtons,
                boolean windowHovered,
                double logicalX,
                double logicalY,
                int viewportW,
                int viewportH) {}

        @Override
        public void observePointer(
                int pressedButtons,
                boolean windowHovered,
                double logicalX,
                double logicalY,
                int viewportW,
                int viewportH,
                int framebufferW,
                int framebufferH) {}

        @Override
        public void disarmPointerForSettingsOverlay() {}

        @Override
        public void onEscapePressed() {}

        @Override
        public void render(int framebufferWidth, int framebufferHeight) {
            lastRenderW = framebufferWidth;
            lastRenderH = framebufferHeight;
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public int sceneWidth() {
            return 1920;
        }

        @Override
        public int sceneHeight() {
            return 1080;
        }

        @Override
        public SceneViewport activeLogicalViewport(
                int logicalWidth, int logicalHeight, int framebufferWidth, int framebufferHeight) {
            return new SceneViewport(1920, 1080, Math.max(1, logicalWidth), Math.max(1, logicalHeight));
        }

        @Override
        public SkipPromptKind activePromptKind() {
            return SkipPromptKind.SKIP_CREDITS;
        }
    }
}
