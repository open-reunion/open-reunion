package org.openreunion.desktop.cutscene;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.desktop.cutscene.TimelineEvent.CameraShake;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.AnimEffect;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.CountLimit;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.FrameSequence;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayFlyby;
import org.openreunion.desktop.cutscene.TimelineEvent.ScrollStill;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowMode12Slide;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowStill;
import org.openreunion.desktop.cutscene.TimelineEvent.WaitRetraces;
import org.openreunion.desktop.cutscene.TimelineEvent.WhitenessRamp;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.CutsceneAnimAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.asset.CutsceneStillAsset;
import org.openreunion.media.asset.ModuleMusicAsset;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.ui.geometry.SceneViewport;

class OpeningIntroControllerBackendSeamTest {

    @Test
    @DisplayName(
            "OpeningIntroController.withBackend drives a non-VGA 1920x1080 backend with chapter-keyed audio, deterministic shake RNG, all visual commands, skip fadeout, and dispose")
    void drivesNonVgaBackendThroughSharedTimelineEngine() {
        var credits = new CutsceneChapter(
                "CREDITS",
                VideoMode.MODE_13H,
                CutsceneMusicAsset.CREDITS_STEAL2,
                List.of(
                        ShowStill.instantCut(CutsceneStillAsset.CREDITS_PRESENTS),
                        new ShowMode12Slide(
                                "INTROP",
                                "15X",
                                CueTrigger.IMMEDIATE,
                                0,
                                CueTrigger.IMMEDIATE,
                                RevealEffect.FLASH_REVEAL),
                        new ScrollStill(CueTrigger.IMMEDIATE, CutsceneStillAsset.INTRO_ATTACK),
                        new PlayFlyby(CueTrigger.IMMEDIATE),
                        new CameraShake(5, 1, 2),
                        new WhitenessRamp(4, 2, 5)));
        var intro = new CutsceneChapter(
                "INTRO1",
                VideoMode.MODE_13H,
                CutsceneMusicAsset.INTRO_1,
                List.of(
                        PlayAnimation.builder(CutsceneAnimAsset.intro(11))
                                .frameDelayMillis(50)
                                .composition(TimelineEvent.PlayAnimation.FrameComposition.FIRST_FRAME)
                                .framePlan(new FrameSequence(List.of(2, 0)))
                                .build(),
                        PlayAnimation.builder(CutsceneAnimAsset.intro(16))
                                .frameDelayMillis(50)
                                .effect(AnimEffect.INITIAL_SHAKE)
                                .framePlan(new CountLimit(4))
                                .build(),
                        PlayAnimation.builder(CutsceneAnimAsset.intro(19))
                                .frameDelayMillis(50)
                                .effect(AnimEffect.TUNNEL_WHITE_END)
                                .framePlan(new CountLimit(52))
                                .build(),
                        new WaitRetraces(200)));
        var timeline = new OpeningTimeline(credits, List.of(intro));
        var backend = new RecordingHdBackend(1920, 1080);
        var audio = new RecordingAudioPort();
        OpeningCutscenePresentation presentation = OpeningIntroController.withBackend(timeline, backend, audio);

        presentation.start(emptyMediaSet());
        assertThat(presentation.isActive()).isTrue();
        assertThat(presentation.sceneWidth()).isEqualTo(1920);
        assertThat(presentation.sceneHeight()).isEqualTo(1080);
        assertThat(backend.preparedCount).isEqualTo(1);
        assertThat(audio.playedEntries).containsExactly("CREDITS->CREDITS/STEAL2.MOD");

        // Advance through ScrollStill, 168-frame Flyby, CameraShake, WhitenessRamp, and into INTRO1 animations.
        for (int i = 0; i < 180 && presentation.isActive(); i++) {
            presentation.update(0.050);
        }

        assertThat(audio.playedEntries).containsExactly("CREDITS->CREDITS/STEAL2.MOD", "INTRO1->INTRO/INTRO1.MOD");
        assertThat(backend.resetSurfaces).containsExactly(CutsceneSurfaceKind.STANDARD);
        assertThat(backend.enteredChapters).containsExactly("CREDITS:STANDARD", "INTRO1:STANDARD");
        assertThat(backend.stagedStills).containsExactly("CREDITS/PRESENTS.PIC");
        assertThat(backend.presentedStills).hasSize(1);
        assertThat(backend.stagedSlides).containsExactly("INTROP/15X");
        assertThat(backend.committedPalettes).isGreaterThanOrEqualTo(1);
        assertThat(backend.fadeKinds)
                .contains(
                        PaletteTransitionKind.FROM_BLACK,
                        PaletteTransitionKind.TO_HALF_WHITE,
                        PaletteTransitionKind.WHITE_TO_PALETTE);
        assertThat(backend.fadeProgresses).contains(1.0);
        assertThat(backend.scrollOrder).containsExactly("stageScroll", "beginScroll", "commitScroll");
        assertThat(backend.scrollProgresses).contains(1.0);
        assertThat(backend.flybyOrder).containsExactly("stageFlyby", "commitFlyby");
        assertThat(backend.maxFlybyStep).isEqualTo(167);
        assertThat(backend.maxFlybyProgress).isEqualTo(1.0);
        assertThat(backend.revealAnimationStartCount).isEqualTo(2);
        assertThat(backend.finishAnimationCount).isEqualTo(3);
        assertThat(backend.presentedAnimFrames).contains(2, 0, 50, 51);
        assertThat(backend.whitenessValues).anySatisfy(v -> assertThat(v).isBetween(0.19, 0.21));
        assertThat(backend.whitenessValues).anySatisfy(v -> assertThat(v).isBetween(0.39, 0.41));

        // Verify deterministic shake RNG sequence crosses CREDITS (CameraShake) into INTRO1 (INITIAL_SHAKE).
        var expectedRng = new SplittableRandom(TimelinePlaybackEngine.DEFAULT_SHAKE_SEED);
        var expectedShakes = new ArrayList<String>();
        for (int i = 0; i < 2; i++) {
            expectedShakes.add("5:" + expectedRng.nextInt(5) + "," + expectedRng.nextInt(5));
        }
        for (int i = 0; i < 3; i++) {
            expectedShakes.add("3:" + expectedRng.nextInt(3) + "," + expectedRng.nextInt(3));
        }
        assertThat(backend.shakes).isEqualTo(expectedShakes);

        // Escape skip fadeout runs through backend begin/apply and finishes cleanly.
        presentation.onEscapePressed();
        assertThat(backend.skipFadeoutStarted).isTrue();
        presentation.update(0.100);
        presentation.update(0.100);
        assertThat(backend.lastSkipFadeProgress).isBetween(0.49, 0.51);
        assertThat(audio.lastFadeGain).isBetween(0.49f, 0.51f);
        presentation.update(0.100);
        assertThat(presentation.update(0.100)).isTrue();
        assertThat(presentation.isActive()).isFalse();
        assertThat(backend.lastSkipFadeProgress).isEqualTo(1.0);
        assertThat(audio.stopCount).isEqualTo(1);
        assertThat(backend.stopAndCleanupCount).isEqualTo(1);

        presentation.dispose();
        assertThat(backend.disposedCount).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "Empty animations (0 staged frames) skip frame display without throwing, and half-white timing maths handles even and odd retraces")
    void emptyAnimationsAndHalfWhiteTimingAreAccurate() {
        var credits = new CutsceneChapter(
                "CREDITS",
                VideoMode.MODE_13H,
                CutsceneMusicAsset.CREDITS_STEAL2,
                List.of(
                        ShowStill.solidFill(4),
                        new TimelineEvent.PaletteFade(
                                PaletteTransitionKind.TO_BLACK, 1, PaletteSpan.ALL, CueTrigger.at(1, 1)),
                        PlayAnimation.builder(CutsceneAnimAsset.intro(1))
                                .frameDelayMillis(50)
                                .composition(TimelineEvent.PlayAnimation.FrameComposition.FIRST_FRAME)
                                .framePlan(new FrameSequence(List.of(0, 1)))
                                .build(),
                        PlayAnimation.builder(CutsceneAnimAsset.intro(3))
                                .frameDelayMillis(50)
                                .framePlan(new CountLimit(3))
                                .build(),
                        new ShowMode12Slide(
                                "INTROP",
                                "1X",
                                CueTrigger.IMMEDIATE,
                                0,
                                CueTrigger.IMMEDIATE,
                                RevealEffect.INSTANT_CUT)));
        var timeline = new OpeningTimeline(
                credits,
                List.of(new CutsceneChapter("INTRO1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1, List.of())));
        var backend = new RecordingHdBackend(1920, 1080);
        backend.stagedFramesToReturn = 0;
        var audio = new RecordingAudioPort();
        var controller = OpeningIntroController.withBackend(timeline, backend, audio);

        controller.start(emptyMediaSet());
        for (int i = 0; i < 10 && controller.isActive(); i++) {
            controller.update(0.050);
        }
        assertThat(controller.isActive()).isFalse();
        assertThat(backend.solidFills).containsExactly(4);
        assertThat(backend.blackoutSpans).containsExactly(PaletteSpan.ALL);
        assertThat(backend.revealedImmediateCount).isEqualTo(1);
        assertThat(backend.presentedAnimFrames).isEmpty();

        assertThat(TimelinePlaybackEngine.halfWhiteRetraces(0)).isZero();
        assertThat(TimelinePlaybackEngine.halfWhitePeak(0)).isEqualTo(0.5);
        assertThat(TimelinePlaybackEngine.halfWhiteRetraces(-1)).isZero();
        assertThat(TimelinePlaybackEngine.halfWhitePeak(-1)).isEqualTo(0.5);
        assertThat(TimelinePlaybackEngine.halfWhiteRetraces(1)).isEqualTo(1);
        assertThat(TimelinePlaybackEngine.halfWhitePeak(1)).isEqualTo(1.0);
        assertThat(TimelinePlaybackEngine.halfWhiteRetraces(3)).isEqualTo(2);
        assertThat(TimelinePlaybackEngine.halfWhitePeak(3)).isEqualTo(1.0 - (1.0 / 3.0));
        assertThat(TimelinePlaybackEngine.halfWhiteRetraces(5)).isEqualTo(3);
        assertThat(TimelinePlaybackEngine.halfWhitePeak(5)).isEqualTo(0.6);
        assertThat(TimelinePlaybackEngine.halfWhiteRetraces(10)).isEqualTo(5);
        assertThat(TimelinePlaybackEngine.halfWhitePeak(10)).isEqualTo(0.5);
        assertThat(TimelinePlaybackEngine.halfWhiteRetraces(4)).isEqualTo(2);
        assertThat(TimelinePlaybackEngine.halfWhitePeak(4)).isEqualTo(0.5);
    }

    @Test
    @DisplayName(
            "OpeningIntroController.dispose still disposes backend when stop throws, attaches suppressed errors, rejects null arguments, and refreshes hover on mode-only flips")
    void disposeFaultContainmentNullChecksAndModeOnlyHoverRefresh() {
        var credits = new CutsceneChapter(
                "CREDITS",
                VideoMode.MODE_13H,
                CutsceneMusicAsset.CREDITS_STEAL2,
                List.of(
                        new WaitRetraces(5),
                        new TimelineEvent.SwitchVideoMode(VideoMode.MODE_12H),
                        new WaitRetraces(50)));
        var intro = new CutsceneChapter(
                "INTRO1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1, List.of(new WaitRetraces(50)));
        var timeline = new OpeningTimeline(credits, List.of(intro));
        var backend = new RecordingHdBackend(1920, 1080);
        var audio = new RecordingAudioPort();

        assertThatThrownBy(() -> OpeningIntroController.withBackend(null, backend, audio))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> OpeningIntroController.withBackend(timeline, null, audio))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> OpeningIntroController.withBackend(timeline, backend, null))
                .isInstanceOf(NullPointerException.class);

        // Bounds-only change (dimensions unchanged) during update() still refreshes hover and passes promptKind.
        backend.keepDimensionsOnSwitch = true;
        var controller = OpeningIntroController.withBackend(timeline, backend, audio);
        controller.start(emptyMediaSet());
        controller.update(0.050);
        controller.observePointer(0, true, 120, 930, 1920, 1080);
        assertThat(backend.lastPromptKindQueried).isEqualTo(SkipPromptKind.SKIP_CREDITS);
        assertThat(controller.isHoveringSkipButtonForTesting()).isTrue();
        controller.update(0.050);
        assertThat(controller.isMode12()).isTrue();
        assertThat(controller.sceneWidth()).isEqualTo(1920);
        assertThat(controller.sceneHeight()).isEqualTo(1080);
        assertThat(controller.isHoveringSkipButtonForTesting()).isFalse();

        // stop() failure still runs visualBackend.dispose() and chains secondary failure as suppressed.
        var stopBoom = new IllegalStateException("stop failed");
        var disposeBoom = new IllegalArgumentException("dispose failed");
        backend.throwOnStop = stopBoom;
        backend.throwOnDispose = disposeBoom;
        assertThatThrownBy(controller::dispose).isSameAs(stopBoom).hasSuppressedException(disposeBoom);
        assertThat(backend.disposedCount).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "SkipOverlayStateMachine uses custom backend viewport and bounds, refreshes hover on resolution change, and emits SkipOverlayState to render")
    void projectsSkipOverlayAgainstCustomBackendGeometryAndEmitsState() {
        var credits = new CutsceneChapter(
                "CREDITS",
                VideoMode.MODE_13H,
                CutsceneMusicAsset.CREDITS_STEAL2,
                List.of(
                        new WaitRetraces(10),
                        new TimelineEvent.SwitchVideoMode(VideoMode.MODE_12H),
                        new WaitRetraces(100)));
        var intro = new CutsceneChapter(
                "INTRO1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1, List.of(new WaitRetraces(100)));
        var timeline = new OpeningTimeline(credits, List.of(intro));
        var backend = new RecordingHdBackend(1920, 1080);
        var audio = new RecordingAudioPort();
        var controller = OpeningIntroController.withBackend(timeline, backend, audio);
        controller.start(emptyMediaSet());

        // Fade in prompt and move pointer into the backend's custom bottom-left skip box [40..240, 900..960].
        controller.update(0.100);
        controller.observePointer(0, true, 120, 930, 1920, 1080);
        controller.render(1920, 1080);
        assertThat(backend.lastOverlayState).isNotNull();
        assertThat(backend.lastOverlayState.isVisible()).isTrue();
        assertThat(backend.lastOverlayState.hoveringSkipButton()).isTrue();
        assertThat(backend.lastOverlayState.pointerSceneX()).isEqualTo(120);
        assertThat(backend.lastOverlayState.pointerSceneY()).isEqualTo(930);

        // Switching video mode inside update() changes backend dimensions (1920x1080 -> 1280x720) and bounds,
        // triggering hover refresh so hoveringSkipButton drops cleanly.
        controller.update(0.100);
        assertThat(backend.width).isEqualTo(1280);
        assertThat(backend.height).isEqualTo(720);
        controller.render(1280, 720);
        assertThat(backend.lastOverlayState.hoveringSkipButton()).isFalse();
    }

    @Test
    @DisplayName("SkipOverlayState rejects null promptKind and clamps out-of-range or non-finite alpha into [0.0, 1.0]")
    void skipOverlayStateValidatesAndClampsAlpha() {
        assertThatThrownBy(() -> new SkipOverlayState(null, 0.5, false, false, 0, 0))
                .isInstanceOf(NullPointerException.class);
        assertThat(new SkipOverlayState(SkipPromptKind.SKIP_CREDITS, Double.NaN, false, false, 0, 0).promptAlpha())
                .isZero();
        assertThat(new SkipOverlayState(SkipPromptKind.SKIP_CREDITS, Double.POSITIVE_INFINITY, false, false, 0, 0)
                        .isVisible())
                .isFalse();
        assertThat(new SkipOverlayState(SkipPromptKind.SKIP_INTRO, -0.4, false, false, 0, 0).promptAlpha())
                .isZero();
        assertThat(new SkipOverlayState(SkipPromptKind.SKIP_INTRO, 1.8, false, false, 0, 0).promptAlpha())
                .isEqualTo(1.0);
    }

    private static AdmittedMediaSet emptyMediaSet() {
        return new AdmittedMediaSet("test", 1, "test", Path.of("."), Map.of(), 1);
    }

    private static final class RecordingAudioPort implements CutsceneAudioPort {
        final List<String> playedEntries = new ArrayList<>();
        int stopCount;
        float lastFadeGain = 1.0f;

        @Override
        public void playTrack(String chapterId, ModuleMusicAsset track) {
            playedEntries.add(chapterId + "->" + track.canonicalRelativePath());
            lastFadeGain = 1.0f;
        }

        @Override
        public void stopTrack() {
            stopCount++;
        }

        @Override
        public void advanceClock(double deltaSeconds) {}

        @Override
        public void setFadeGain(float gain) {
            lastFadeGain = gain;
        }

        @Override
        public MusicCuePosition musicPosition() {
            return new MusicCuePosition(1, 1, false);
        }
    }

    private static final class RecordingHdBackend implements CutsceneVisualBackend {
        int width;
        int height;
        boolean mode12;
        boolean keepDimensionsOnSwitch;
        int stagedFramesToReturn = 52;
        RuntimeException throwOnStop;
        RuntimeException throwOnDispose;
        SkipButtonBounds skipBounds = new SkipButtonBounds(40, 240, 900, 960, 2);
        SkipPromptKind lastPromptKindQueried;
        int preparedCount;
        int stopAndCleanupCount;
        int disposedCount;
        int committedPalettes;
        int revealedImmediateCount;
        int revealAnimationStartCount;
        int finishAnimationCount;
        boolean skipFadeoutStarted;
        double lastSkipFadeProgress;
        int maxFlybyStep = -1;
        double maxFlybyProgress = -1.0;
        SkipOverlayState lastOverlayState;
        final List<CutsceneSurfaceKind> resetSurfaces = new ArrayList<>();
        final List<String> enteredChapters = new ArrayList<>();
        final List<Integer> solidFills = new ArrayList<>();
        final List<String> stagedStills = new ArrayList<>();
        final List<TimelineEvent.ShowStill.PaletteCommit> presentedStills = new ArrayList<>();
        final List<String> stagedSlides = new ArrayList<>();
        final List<PaletteTransitionKind> fadeKinds = new ArrayList<>();
        final List<Double> fadeProgresses = new ArrayList<>();
        final List<PaletteSpan> blackoutSpans = new ArrayList<>();
        final List<String> scrollOrder = new ArrayList<>();
        final List<Double> scrollProgresses = new ArrayList<>();
        final List<String> flybyOrder = new ArrayList<>();
        final List<String> shakes = new ArrayList<>();
        final List<Integer> presentedAnimFrames = new ArrayList<>();
        final List<Double> whitenessValues = new ArrayList<>();

        RecordingHdBackend(int width, int height) {
            this.width = width;
            this.height = height;
        }

        @Override
        public void prepareForPlayback(OpeningTimeline timeline, AdmittedMediaSet mediaSet) {
            preparedCount++;
        }

        @Override
        public void resetForSegment(CutsceneSurfaceKind initialSurface) {
            resetSurfaces.add(initialSurface);
            mode12 = initialSurface == CutsceneSurfaceKind.SLIDE;
        }

        @Override
        public void enterChapterSurface(String chapterId, CutsceneSurfaceKind initialSurface) {
            enteredChapters.add(chapterId + ":" + initialSurface);
            mode12 = initialSurface == CutsceneSurfaceKind.SLIDE;
        }

        @Override
        public void switchSurface(CutsceneSurfaceKind surface) {
            mode12 = surface == CutsceneSurfaceKind.SLIDE;
            if (mode12) {
                skipBounds = new SkipButtonBounds(1000, 1200, 20, 80, 2);
                if (!keepDimensionsOnSwitch) {
                    width = 1280;
                    height = 720;
                }
            } else {
                skipBounds = new SkipButtonBounds(40, 240, 900, 960, 2);
                if (!keepDimensionsOnSwitch) {
                    width = 1920;
                    height = 1080;
                }
            }
        }

        @Override
        public void stopAndCleanup() {
            stopAndCleanupCount++;
            if (throwOnStop != null) {
                throw throwOnStop;
            }
        }

        @Override
        public void dispose() {
            disposedCount++;
            if (throwOnDispose != null) {
                throw throwOnDispose;
            }
        }

        @Override
        public int sceneWidth() {
            return width;
        }

        @Override
        public int sceneHeight() {
            return height;
        }

        @Override
        public SceneViewport activeLogicalViewport(
                int logicalWidth, int logicalHeight, int framebufferWidth, int framebufferHeight) {
            return new SceneViewport(width, height, Math.max(1, logicalWidth), Math.max(1, logicalHeight));
        }

        @Override
        public SkipButtonBounds skipButtonBounds(SkipPromptKind promptKind) {
            lastPromptKindQueried = promptKind;
            return skipBounds;
        }

        @Override
        public void render(
                String sceneKey, int framebufferWidth, int framebufferHeight, SkipOverlayState overlayState) {
            lastOverlayState = overlayState;
        }

        @Override
        public void fillSolid(int colourIndex) {
            solidFills.add(colourIndex);
        }

        @Override
        public void stageStill(PictureAsset asset) {
            stagedStills.add(asset.canonicalRelativePath());
        }

        @Override
        public void presentStagedStill(TimelineEvent.ShowStill.PaletteCommit paletteCommit, RevealEffect reveal) {
            presentedStills.add(paletteCommit);
        }

        @Override
        public void stageSlide(ShowMode12Slide slide) {
            stagedSlides.add(slide.slideId());
            mode12 = true;
        }

        @Override
        public void commitStagedPalette() {
            committedPalettes++;
        }

        @Override
        public void revealImmediate() {
            revealedImmediateCount++;
        }

        @Override
        public void beginPaletteFade(
                PaletteTransitionKind kind, PaletteSpan span, boolean commitStagedFirst, double peakWhiteness) {
            fadeKinds.add(kind);
        }

        @Override
        public void updatePaletteFade(
                PaletteTransitionKind kind, PaletteSpan span, double progress, double peakWhiteness) {
            fadeProgresses.add(progress);
        }

        @Override
        public void blackoutSpan(PaletteSpan span) {
            blackoutSpans.add(span);
        }

        @Override
        public void applyWhiteness(double whiteness) {
            whitenessValues.add(whiteness);
        }

        @Override
        public void beginSkipFadeout() {
            skipFadeoutStarted = true;
        }

        @Override
        public void applySkipFadeout(double progress) {
            lastSkipFadeProgress = progress;
        }

        @Override
        public void stageScroll(PictureAsset nextStill) {
            scrollOrder.add("stageScroll");
        }

        @Override
        public void beginScroll() {
            scrollOrder.add("beginScroll");
        }

        @Override
        public void renderScroll(double progress) {
            scrollProgresses.add(progress);
        }

        @Override
        public void commitScroll() {
            scrollOrder.add("commitScroll");
        }

        @Override
        public void stageFlyby(PictureAsset planet, PictureAsset ship) {
            flybyOrder.add("stageFlyby");
        }

        @Override
        public void renderFlyby(int stepIndex, double progress) {
            maxFlybyStep = Math.max(maxFlybyStep, stepIndex);
            maxFlybyProgress = Math.max(maxFlybyProgress, progress);
        }

        @Override
        public void commitFlyby() {
            flybyOrder.add("commitFlyby");
        }

        @Override
        public void applyCameraShake(int amplitude, int offsetX, int offsetY) {
            shakes.add(amplitude + ":" + offsetX + "," + offsetY);
        }

        @Override
        public int stageAnimation(TimelineEvent.PlayAnimation anim) {
            return stagedFramesToReturn;
        }

        @Override
        public void revealAnimationStart(boolean switchToMode13, boolean hasPalette) {
            revealAnimationStartCount++;
            if (switchToMode13) {
                mode12 = false;
            }
        }

        @Override
        public void presentAnimationFrame(int zeroBasedFrameIndex) {
            presentedAnimFrames.add(zeroBasedFrameIndex);
        }

        @Override
        public void finishAnimation() {
            finishAnimationCount++;
        }
    }
}
