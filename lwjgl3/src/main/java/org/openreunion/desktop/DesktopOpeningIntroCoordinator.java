package org.openreunion.desktop;

import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverrideSource;
import org.openreunion.desktop.cutscene.CutsceneAudioPort;
import org.openreunion.desktop.cutscene.OpeningCutscenePresentation;
import org.openreunion.desktop.cutscene.OpeningIntroController;
import org.openreunion.desktop.cutscene.classic.ClassicCutsceneDisplayPort;
import org.openreunion.desktop.cutscene.classic.ClassicOpeningCutscene;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.asset.ModuleMusicAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.session.PlaySession;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.ui.geometry.SceneViewport;

/** Coordinates opening intro playback, first-launch auto-play gating, and cutscene audio/display ports. */
final class DesktopOpeningIntroCoordinator {
    private final PlaySession session;
    private final MediaRoleRepository mediaRoles;
    private final DesktopAudioController audioController;
    private final OriginalCanvasPresenter canvasPresenter;
    private final DesktopPreferencesCoordinator preferences;
    private final DesktopInputRouter inputRouter;
    private final boolean autoPlayIntroOnFirstLaunch;
    private final Runnable onGameplaySettingsChanged;
    private OpeningCutscenePresentation openingIntro;
    private AdmittedMediaSet activeCutsceneMediaSet;
    private boolean firstLaunchAutoPlayChecked;
    private boolean autoPlayReady;

    DesktopOpeningIntroCoordinator(
            PlaySession session,
            MediaRoleRepository mediaRoles,
            DesktopAudioController audioController,
            OriginalCanvasPresenter canvasPresenter,
            DesktopPreferencesCoordinator preferences,
            DesktopInputRouter inputRouter,
            TextCatalogue textCatalogue,
            CutsceneArtworkOverrideSource artworkOverrides,
            boolean autoPlayIntroOnFirstLaunch,
            boolean autoPlayReady) {
        this(
                session,
                mediaRoles,
                audioController,
                canvasPresenter,
                preferences,
                inputRouter,
                textCatalogue,
                artworkOverrides,
                autoPlayIntroOnFirstLaunch,
                autoPlayReady,
                () -> {});
    }

    DesktopOpeningIntroCoordinator(
            PlaySession session,
            MediaRoleRepository mediaRoles,
            DesktopAudioController audioController,
            OriginalCanvasPresenter canvasPresenter,
            DesktopPreferencesCoordinator preferences,
            DesktopInputRouter inputRouter,
            TextCatalogue textCatalogue,
            CutsceneArtworkOverrideSource artworkOverrides,
            boolean autoPlayIntroOnFirstLaunch,
            boolean autoPlayReady,
            Runnable onGameplaySettingsChanged) {
        this.session = Objects.requireNonNull(session, "session");
        this.mediaRoles = Objects.requireNonNull(mediaRoles, "mediaRoles");
        this.audioController = Objects.requireNonNull(audioController, "audioController");
        this.canvasPresenter = Objects.requireNonNull(canvasPresenter, "canvasPresenter");
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.inputRouter = Objects.requireNonNull(inputRouter, "inputRouter");
        this.autoPlayIntroOnFirstLaunch = autoPlayIntroOnFirstLaunch;
        this.autoPlayReady = autoPlayReady;
        this.onGameplaySettingsChanged = Objects.requireNonNull(onGameplaySettingsChanged, "onGameplaySettingsChanged");
        CutsceneAudioPort audioPort = createCutsceneAudioPort(this.audioController, this::resolveCutsceneMediaSet);
        ClassicCutsceneDisplayPort displayPort = createCutsceneDisplayPort(this.canvasPresenter);
        this.openingIntro = ClassicOpeningCutscene.createController(
                this.mediaRoles,
                audioPort,
                displayPort,
                Objects.requireNonNull(textCatalogue, "textCatalogue"),
                Objects.requireNonNull(artworkOverrides, "artworkOverrides"),
                MediaManifestLoader.loadDefault());
    }

    boolean isActive() {
        return openingIntro.isActive();
    }

    void markAutoPlayReady() {
        this.autoPlayReady = true;
    }

    void setTextCatalogue(TextCatalogue textCatalogue) {
        openingIntro.setTextCatalogue(textCatalogue);
    }

    void clearActiveMediaSet() {
        activeCutsceneMediaSet = null;
    }

    void stop() {
        openingIntro.stop();
    }

    void dispose() {
        activeCutsceneMediaSet = null;
        openingIntro.dispose();
    }

    void onEscapePressed() {
        openingIntro.onEscapePressed();
    }

    void disarmPointerForSettingsOverlay() {
        openingIntro.disarmPointerForSettingsOverlay();
    }

    void render(int width, int height) {
        openingIntro.render(width, height);
    }

    int sceneWidth() {
        return openingIntro.sceneWidth();
    }

    int sceneHeight() {
        return openingIntro.sceneHeight();
    }

    SceneViewport activeLogicalViewport(int logicalW, int logicalH, int fbW, int fbH) {
        return openingIntro.activeLogicalViewport(logicalW, logicalH, fbW, fbH);
    }

    void observePointer(
            int buttonMask,
            boolean insideWindow,
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH,
            int fbW,
            int fbH) {
        openingIntro.observePointer(buttonMask, insideWindow, logicalX, logicalY, viewportW, viewportH, fbW, fbH);
    }

    void observePointerOutside(int buttonMask) {
        openingIntro.observePointer(buttonMask, false, Double.NaN, Double.NaN, 0, 0);
    }

    boolean start(
            Runnable beforeStart,
            Runnable onMissingMedia,
            BiConsumer<AdmittedMediaSet, MediaVerificationException> onFailure) {
        AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
        if (mediaSet == null) {
            onMissingMedia.run();
            return false;
        }
        beforeStart.run();
        activeCutsceneMediaSet = mediaSet;
        boolean started = false;
        try {
            openingIntro.start(mediaSet);
            inputRouter.disarmAll();
            started = true;
            return true;
        } catch (MediaVerificationException ex) {
            onFailure.accept(mediaSet, ex);
            return false;
        } finally {
            if (!started) {
                activeCutsceneMediaSet = null;
            }
        }
    }

    void maybeAutoPlayOnStartup(
            SessionProjection projection,
            Runnable beforeStart,
            Runnable onMissingMedia,
            BiConsumer<AdmittedMediaSet, MediaVerificationException> onFailure) {
        if (!autoPlayReady
                || !autoPlayIntroOnFirstLaunch
                || firstLaunchAutoPlayChecked
                || projection.activeScreen() != NavigationScreen.ENTRY_MENU) {
            return;
        }
        if (session.admittedMediaSet().isEmpty()) {
            return;
        }
        firstLaunchAutoPlayChecked = true;
        if (preferences.current().shouldAutoPlayIntroOnLaunch() && start(beforeStart, onMissingMedia, onFailure)) {
            if (!preferences.current().introSeen()) {
                preferences.persistIntroSeen();
            }
            onGameplaySettingsChanged.run();
        }
    }

    boolean updateWithRecovery(double dt, BiConsumer<AdmittedMediaSet, MediaVerificationException> onFailure) {
        try {
            return openingIntro.update(dt);
        } catch (MediaVerificationException ex) {
            AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
            if (mediaSet != null) {
                onFailure.accept(mediaSet, ex);
                return true;
            }
            throw ex;
        }
    }

    AdmittedMediaSet resolveCutsceneMediaSet() {
        AdmittedMediaSet mediaSet = activeCutsceneMediaSet != null
                ? activeCutsceneMediaSet
                : session.admittedMediaSet().orElse(null);
        if (mediaSet == null) {
            throw new IllegalStateException("No admitted media set is active for cutscene audio playback");
        }
        return mediaSet;
    }

    OpeningIntroController controllerForTesting() {
        if (openingIntro instanceof OpeningIntroController controller) {
            return controller;
        }
        throw new IllegalStateException(
                "Active opening cutscene presentation is not OpeningIntroController: " + openingIntro.getClass());
    }

    void setPresentationForTesting(OpeningCutscenePresentation presentation) {
        Objects.requireNonNull(presentation, "presentation");
        openingIntro.dispose();
        activeCutsceneMediaSet = null;
        this.openingIntro = presentation;
    }

    private static CutsceneAudioPort createCutsceneAudioPort(
            DesktopAudioController audio, Supplier<AdmittedMediaSet> mediaSetSupplier) {
        return new CutsceneAudioPort() {
            @Override
            public void playTrack(String chapterId, ModuleMusicAsset track) {
                Objects.requireNonNull(chapterId, "chapterId");
                Objects.requireNonNull(track, "track");
                audio.playCutsceneMusic(mediaSetSupplier.get(), track);
            }

            @Override
            public void stopTrack() {
                audio.stopCutsceneMusic();
            }

            @Override
            public void advanceClock(double deltaSeconds) {
                audio.advanceCutsceneClock(deltaSeconds);
            }

            @Override
            public void setFadeGain(float gain) {
                audio.setCutsceneFadeGain(gain);
            }

            @Override
            public MusicCuePosition musicPosition() {
                DesktopAudioController.CutsceneMusicPosition pos = audio.cutsceneMusicPosition();
                return new MusicCuePosition(pos.order(), pos.row(), pos.ended());
            }
        };
    }

    private static ClassicCutsceneDisplayPort createCutsceneDisplayPort(OriginalCanvasPresenter presenter) {
        return new ClassicCutsceneDisplayPort() {
            @Override
            public IndexedCanvas mode13Canvas() {
                return presenter.canvas();
            }

            @Override
            public VgaDac dac() {
                return presenter.dac();
            }

            @Override
            public SceneViewport activeLogicalViewport(
                    int sceneWidth,
                    int sceneHeight,
                    int logicalWidth,
                    int logicalHeight,
                    int framebufferWidth,
                    int framebufferHeight) {
                return presenter.activeLogicalViewport(
                        sceneWidth, sceneHeight, logicalWidth, logicalHeight, framebufferWidth, framebufferHeight);
            }

            @Override
            public void presentMode13(String sceneKey, int framebufferWidth, int framebufferHeight) {
                presenter.present(sceneKey, framebufferWidth, framebufferHeight);
            }

            @Override
            public void presentMode13(
                    String sceneKey, int framebufferWidth, int framebufferHeight, RgbaOverlayBlender overlay) {
                Objects.requireNonNull(overlay, "overlay");
                presenter.present(sceneKey, framebufferWidth, framebufferHeight, overlay::blend);
            }

            @Override
            public void presentMode12(
                    String sceneKey, Mode12Canvas mode12Canvas, int framebufferWidth, int framebufferHeight) {
                presenter.presentMode12(sceneKey, mode12Canvas, framebufferWidth, framebufferHeight, null);
            }

            @Override
            public void presentMode12(
                    String sceneKey,
                    Mode12Canvas mode12Canvas,
                    int framebufferWidth,
                    int framebufferHeight,
                    RgbaOverlayBlender overlay) {
                Objects.requireNonNull(overlay, "overlay");
                presenter.presentMode12(sceneKey, mode12Canvas, framebufferWidth, framebufferHeight, overlay::blend);
            }
        };
    }
}
