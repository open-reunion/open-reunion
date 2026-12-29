package org.openreunion.desktop.cutscene;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Non-blocking frame-driven lifecycle facade coordinating the unified {@code CREDITS -> INTRO} opening cutscene.
 *
 * <p>Delegates timeline stepping, deterministic camera-shake RNG, and skip-overlay state across a swappable
 * {@link CutsceneVisualBackend} and chapter-keyed {@link CutsceneAudioPort}. Use {@link #withBackend} to pair the
 * shared timeline engine with any renderer implementation (such as the classic VGA backend under
 * {@code org.openreunion.desktop.cutscene.classic}).
 */
public final class OpeningIntroController implements OpeningCutscenePresentation {
    private static final double MAX_FRAME_DELTA_SECONDS = 0.1;

    private final OpeningTimeline timeline;
    private final CutsceneVisualBackend visualBackend;
    private final CutsceneAudioPort audio;
    private final SkipOverlayStateMachine skipOverlay = new SkipOverlayStateMachine();
    private final TimelinePlaybackEngine playback;

    private long renderCounter;

    private OpeningIntroController(
            OpeningTimeline timeline, CutsceneVisualBackend visualBackend, CutsceneAudioPort audio) {
        this.timeline = Objects.requireNonNull(timeline, "timeline");
        this.visualBackend = Objects.requireNonNull(visualBackend, "visualBackend");
        this.audio = Objects.requireNonNull(audio, "audio");
        this.playback =
                new TimelinePlaybackEngine(visualBackend, audio, new TimelinePlaybackEngine.PlaybackCallbacks() {
                    @Override
                    public void onEnterSegment() {
                        skipOverlay.resetForNewSegment();
                    }

                    @Override
                    public void onSkipFadeoutStarted() {
                        skipOverlay.clearForSkipFadeout();
                    }

                    @Override
                    public void onEnteredIntroPhase() {
                        skipOverlay.refreshHover(playback.activePromptKind(), visualBackend);
                    }

                    @Override
                    public void onFinished() {
                        skipOverlay.resetOnFinish();
                    }
                });
    }

    /** Updates the localised {@link TextCatalogue} used by the underlying cutscene backend. */
    @Override
    public void setTextCatalogue(TextCatalogue textCatalogue) {
        visualBackend.setTextCatalogue(Objects.requireNonNull(textCatalogue, "textCatalogue"));
    }

    /**
     * Creates an opening-cutscene controller executing {@code timeline} on a {@link CutsceneVisualBackend} and
     * chapter-keyed {@link CutsceneAudioPort}.
     */
    public static OpeningIntroController withBackend(
            OpeningTimeline timeline, CutsceneVisualBackend visualBackend, CutsceneAudioPort audio) {
        return new OpeningIntroController(timeline, visualBackend, audio);
    }

    @Override
    public boolean isActive() {
        return playback.isActive();
    }

    /** Returns {@code true} when the active timeline surface is a slide surface (Mode 12h on classic VGA). */
    public boolean isMode12() {
        return playback.isSlideSurfaceActive();
    }

    @Override
    public int sceneWidth() {
        return visualBackend.sceneWidth();
    }

    @Override
    public int sceneHeight() {
        return visualBackend.sceneHeight();
    }

    @Override
    public SceneViewport activeLogicalViewport(
            int logicalWidth, int logicalHeight, int framebufferWidth, int framebufferHeight) {
        return visualBackend.activeLogicalViewport(logicalWidth, logicalHeight, framebufferWidth, framebufferHeight);
    }

    @Override
    public SkipPromptKind activePromptKind() {
        return playback.activePromptKind();
    }

    /** Returns current skip prompt opacity in {@code [0.0, 1.0]} for integration verification. */
    public double promptAlphaForTesting() {
        return skipOverlay.promptAlpha();
    }

    /** Returns {@code true} while a skip fadeout transition is running. */
    public boolean isSkipFadeoutActiveForTesting() {
        return playback.isSkipFadeoutActive();
    }

    /** Returns {@code true} while the pointer hovers the active skip pill. */
    public boolean isHoveringSkipButtonForTesting() {
        return skipOverlay.isHoveringSkipButton();
    }

    /** Returns the cumulative count of timeline events dispatched in the active playthrough. */
    public int currentStepIndexForTesting() {
        return playback.dispatchedEventCount();
    }

    /** Returns {@code true} once playback has entered the {@code INTRO} chapters. */
    public boolean isInIntroPhaseForTesting() {
        return playback.isInIntroPhase();
    }

    /** Returns {@code true} while fading out from {@code CREDITS} into {@code INTRO}. */
    public boolean isSkippingToIntroForTesting() {
        return playback.isSkippingToIntro();
    }

    /** Returns {@code true} when the last projected pointer lies inside the active video surface. */
    public boolean isPointerInSceneForTesting() {
        return skipOverlay.isPointerInScene();
    }

    /** Returns the last projected scene X coordinate. */
    public int pointerSceneXForTesting() {
        return skipOverlay.pointerSceneX();
    }

    /** Returns the last projected scene Y coordinate. */
    public int pointerSceneYForTesting() {
        return skipOverlay.pointerSceneY();
    }

    /** Stops the active track and jumps immediately to the start of {@code chapterId} for testing. */
    public void jumpToChapterForTesting(String chapterId) {
        playback.jumpToChapter(chapterId);
    }

    @Override
    public void start(AdmittedMediaSet mediaSet) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        visualBackend.prepareForPlayback(timeline, mediaSet);
        playback.start(timeline);
    }

    @Override
    public void stop() {
        playback.stop();
    }

    @Override
    public void dispose() {
        Throwable failure = null;
        try {
            stop();
        } catch (Throwable ex) {
            failure = ex;
        }
        try {
            visualBackend.dispose();
        } catch (Throwable ex) {
            if (failure == null) {
                failure = ex;
            } else {
                failure.addSuppressed(ex);
            }
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

    @Override
    public boolean update(double deltaSeconds) {
        if (!playback.isActive()) {
            return false;
        }
        double safeDt = Double.isFinite(deltaSeconds) && deltaSeconds > 0.0
                ? Math.min(deltaSeconds, MAX_FRAME_DELTA_SECONDS)
                : 0.0;
        int startWidth = visualBackend.sceneWidth();
        int startHeight = visualBackend.sceneHeight();
        SkipButtonBounds startBounds = visualBackend.skipButtonBounds(playback.activePromptKind());
        skipOverlay.updateTimers(safeDt, playback.isSkipFadeoutActive());
        audio.advanceClock(safeDt);
        playback.advance(safeDt);
        if (playback.isActive()
                && skipOverlay.isPointerInWindow()
                && (visualBackend.sceneWidth() != startWidth
                        || visualBackend.sceneHeight() != startHeight
                        || !visualBackend
                                .skipButtonBounds(playback.activePromptKind())
                                .equals(startBounds))) {
            skipOverlay.refreshHover(playback.activePromptKind(), visualBackend);
        }
        return !playback.isActive();
    }

    @Override
    public void observePointer(
            int pressedButtons, boolean windowHovered, double logicalX, double logicalY, int viewportW, int viewportH) {
        observePointer(pressedButtons, windowHovered, logicalX, logicalY, viewportW, viewportH, viewportW, viewportH);
    }

    @Override
    public void observePointer(
            int pressedButtons,
            boolean windowHovered,
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH,
            int framebufferW,
            int framebufferH) {
        if (!playback.isActive()) {
            return;
        }
        SkipOverlayStateMachine.PointerAction action = skipOverlay.observePointer(
                pressedButtons,
                windowHovered,
                logicalX,
                logicalY,
                viewportW,
                viewportH,
                framebufferW,
                framebufferH,
                playback.activePromptKind(),
                playback.isSkipFadeoutActive(),
                visualBackend);
        if (action == SkipOverlayStateMachine.PointerAction.SKIP_CURRENT_PHASE) {
            playback.triggerSkipFadeout(
                    playback.isInIntroPhase()
                            ? TimelinePlaybackEngine.SkipTarget.TO_ENTRY_MENU
                            : TimelinePlaybackEngine.SkipTarget.TO_INTRO);
        }
    }

    @Override
    public void disarmPointerForSettingsOverlay() {
        skipOverlay.disarmForSettingsOverlay();
    }

    @Override
    public void onEscapePressed() {
        if (!playback.isActive()) {
            return;
        }
        playback.promoteSkipFadeoutToEntryMenu();
    }

    @Override
    public void render(int framebufferWidth, int framebufferHeight) {
        if (!playback.isActive()) {
            return;
        }
        String sceneKey = "opening-intro:" + (++renderCounter);
        visualBackend.render(
                sceneKey, framebufferWidth, framebufferHeight, skipOverlay.snapshot(playback.activePromptKind()));
    }
}
