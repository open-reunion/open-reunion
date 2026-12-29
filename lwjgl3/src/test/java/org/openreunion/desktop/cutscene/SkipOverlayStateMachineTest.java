package org.openreunion.desktop.cutscene;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;

class SkipOverlayStateMachineTest {

    @Test
    @DisplayName(
            "SkipOverlayStateMachine fades in over 400ms, holds 3.0s initially, pauses on hover, auto-hides after 2.5s, and respects release-then-press arming")
    void managesTimersHoverPauseAndPressArming() {
        var sm = new SkipOverlayStateMachine();
        var backend = new UniformVisualBackend();
        SkipButtonBounds skipCredits = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_CREDITS);

        sm.resetForNewSegment();
        assertThat(sm.promptAlpha()).isZero();
        sm.updateTimers(0.200, false);
        assertThat(sm.promptAlpha()).isBetween(0.49, 0.51);
        sm.updateTimers(0.200, false);
        assertThat(sm.promptAlpha()).isEqualTo(1.0);

        // Still visible after 2.8s of the 3.0s initial hold.
        sm.updateTimers(2.8, false);
        assertThat(sm.promptAlpha()).isEqualTo(1.0);
        sm.updateTimers(0.25, false);
        sm.updateTimers(0.40, false);
        assertThat(sm.promptAlpha()).isZero();

        // Moving onto SKIP_CREDITS with button already held reveals prompt without skipping.
        assertThat(sm.observePointer(
                        PointerButtons.LEFT_BUTTON_BIT,
                        true,
                        skipCredits.minX() + 1,
                        skipCredits.minY() + 1,
                        320,
                        200,
                        320,
                        200,
                        SkipPromptKind.SKIP_CREDITS,
                        false,
                        backend))
                .isEqualTo(SkipOverlayStateMachine.PointerAction.NONE);
        sm.updateTimers(0.45, false);
        assertThat(sm.promptAlpha()).isEqualTo(1.0);
        assertThat(sm.isHoveringSkipButton()).isTrue();
        SkipOverlayState snapshot = sm.snapshot(SkipPromptKind.SKIP_CREDITS);
        assertThat(snapshot.isVisible()).isTrue();
        assertThat(snapshot.hoveringSkipButton()).isTrue();
        assertThat(snapshot.pointerInScene()).isTrue();
        assertThat(snapshot.promptKind()).isEqualTo(SkipPromptKind.SKIP_CREDITS);

        // Hover pauses auto-hide beyond 2.5s.
        sm.updateTimers(5.0, false);
        assertThat(sm.promptAlpha()).isEqualTo(1.0);

        // Settings overlay disarm blocks clicks until release.
        sm.disarmForSettingsOverlay();
        assertThat(sm.isHoveringSkipButton()).isFalse();
        assertThat(sm.observePointer(
                        PointerButtons.LEFT_BUTTON_BIT,
                        true,
                        skipCredits.minX() + 1,
                        skipCredits.minY() + 1,
                        320,
                        200,
                        320,
                        200,
                        SkipPromptKind.SKIP_CREDITS,
                        false,
                        backend))
                .isEqualTo(SkipOverlayStateMachine.PointerAction.NONE);

        // Release then press inside SKIP_CREDITS emits SKIP_CURRENT_PHASE.
        sm.observePointer(
                0,
                true,
                skipCredits.minX() + 1,
                skipCredits.minY() + 1,
                320,
                200,
                320,
                200,
                SkipPromptKind.SKIP_CREDITS,
                false,
                backend);
        assertThat(sm.observePointer(
                        PointerButtons.LEFT_BUTTON_BIT,
                        true,
                        skipCredits.minX() + 1,
                        skipCredits.minY() + 1,
                        320,
                        200,
                        320,
                        200,
                        SkipPromptKind.SKIP_CREDITS,
                        false,
                        backend))
                .isEqualTo(SkipOverlayStateMachine.PointerAction.SKIP_CURRENT_PHASE);
    }

    @Test
    @DisplayName(
            "Stationary pointer across Mode 13h/12h switches never reveals hidden overlay, cumulative motion > 0.5px reveals, and pillarbox crawl hides")
    void tracksMotionEpsilonAcrossModeSwitchesAndPillarbox() {
        var sm = new SkipOverlayStateMachine();
        var backend = new UniformVisualBackend();
        sm.resetForNewSegment();
        sm.observePointer(0, true, 500.0, 350.0, 1000, 700, 1000, 700, SkipPromptKind.SKIP_CREDITS, false, backend);
        sm.updateTimers(0.4, false);
        sm.updateTimers(3.0, false);
        sm.updateTimers(0.4, false);
        assertThat(sm.promptAlpha()).isZero();

        // Mode 12h reprojection keeps overlay hidden and updates scene coordinates to centre (320, 240).
        backend.mode12 = true;
        sm.refreshHover(SkipPromptKind.SKIP_CREDITS, backend);
        assertThat(sm.isPointerInScene()).isTrue();
        assertThat(sm.pointerSceneX()).isEqualTo(320);
        assertThat(sm.pointerSceneY()).isEqualTo(240);
        assertThat(sm.promptAlpha()).isZero();

        // Single sub-epsilon nudge (0.4 px) does not reveal; cumulative 0.8 px reveals.
        sm.observePointer(0, true, 500.4, 350.0, 1000, 700, 1000, 700, SkipPromptKind.SKIP_CREDITS, false, backend);
        sm.updateTimers(0.1, false);
        assertThat(sm.promptAlpha()).isZero();
        sm.observePointer(0, true, 500.8, 350.0, 1000, 700, 1000, 700, SkipPromptKind.SKIP_CREDITS, false, backend);
        sm.updateTimers(0.4, false);
        assertThat(sm.promptAlpha()).isEqualTo(1.0);

        // Moving into Mode 12h pillarbox triggers fade-out to zero.
        double leftEdge = backend.activeLogicalViewport(1000, 700, 1000, 700).offsetX();
        sm.observePointer(
                0, true, leftEdge - 2.0, 350.0, 1000, 700, 1000, 700, SkipPromptKind.SKIP_CREDITS, false, backend);
        assertThat(sm.isPointerInScene()).isFalse();
        sm.updateTimers(0.45, false);
        assertThat(sm.promptAlpha()).isZero();
    }

    @Test
    @DisplayName(
            "Hover recomputation across CREDITS -> INTRO drops hover when pointer sits inside SKIP CREDITS-only left edge")
    void recomputesHoverAcrossCreditsToIntroBoundary() {
        var sm = new SkipOverlayStateMachine();
        var backend = new UniformVisualBackend();
        SkipButtonBounds credits = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_CREDITS);
        SkipButtonBounds intro = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_INTRO);
        int edgeX = credits.minX() + 1;
        assertThat(edgeX).isLessThan(intro.minX());

        sm.resetForNewSegment();
        sm.observePointer(
                0, true, edgeX, credits.minY() + 2, 320, 200, 320, 200, SkipPromptKind.SKIP_CREDITS, false, backend);
        assertThat(sm.isHoveringSkipButton()).isTrue();
        sm.refreshHover(SkipPromptKind.SKIP_INTRO, backend);
        assertThat(sm.isHoveringSkipButton()).isFalse();
    }

    @Test
    @DisplayName(
            "Window leave, invalid viewport, held-outside entry, skip fadeout freeze, zero-alpha click, and epsilon boundary behave deterministically")
    void coversLeaveInvalidViewportFadeoutFreezeAndEpsilonEdges() {
        var sm = new SkipOverlayStateMachine();
        var backend = new UniformVisualBackend();
        SkipButtonBounds skipCredits = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_CREDITS);

        sm.resetForNewSegment();
        // Held button outside window stays disarmed on entry.
        sm.observePointer(
                PointerButtons.LEFT_BUTTON_BIT,
                false,
                10,
                10,
                320,
                200,
                320,
                200,
                SkipPromptKind.SKIP_CREDITS,
                false,
                backend);
        assertThat(sm.observePointer(
                        PointerButtons.LEFT_BUTTON_BIT,
                        true,
                        skipCredits.minX() + 1,
                        skipCredits.minY() + 1,
                        320,
                        200,
                        320,
                        200,
                        SkipPromptKind.SKIP_CREDITS,
                        false,
                        backend))
                .isEqualTo(SkipOverlayStateMachine.PointerAction.NONE);

        // Click inside pill while promptAlpha == 0.0 does NOT skip.
        sm.observePointer(
                0,
                true,
                skipCredits.minX() + 1,
                skipCredits.minY() + 1,
                320,
                200,
                320,
                200,
                SkipPromptKind.SKIP_CREDITS,
                false,
                backend);
        assertThat(sm.observePointer(
                        PointerButtons.LEFT_BUTTON_BIT,
                        true,
                        skipCredits.minX() + 1,
                        skipCredits.minY() + 1,
                        320,
                        200,
                        320,
                        200,
                        SkipPromptKind.SKIP_CREDITS,
                        false,
                        backend))
                .isEqualTo(SkipOverlayStateMachine.PointerAction.NONE);

        // Fade in -> leave window -> fades out and clears tracking; refreshHover handles !pointerInWindow.
        sm.updateTimers(0.4, false);
        assertThat(sm.promptAlpha()).isEqualTo(1.0);
        sm.observePointer(0, false, 50, 50, 320, 200, 320, 200, SkipPromptKind.SKIP_CREDITS, false, backend);
        assertThat(sm.isPointerInWindow()).isFalse();
        sm.refreshHover(SkipPromptKind.SKIP_CREDITS, backend);
        assertThat(sm.isPointerInScene()).isFalse();
        sm.updateTimers(0.4, false);
        assertThat(sm.promptAlpha()).isZero();

        // Click outside while HIDDEN reveals prompt; exact 0.5 px Y motion stays hidden once auto-hidden.
        sm.observePointer(0, true, 160, 100, 320, 200, 320, 200, SkipPromptKind.SKIP_CREDITS, false, backend);
        sm.updateTimers(0.4, false);
        sm.updateTimers(2.5, false);
        sm.updateTimers(0.4, false);
        assertThat(sm.promptAlpha()).isZero();
        sm.observePointer(0, true, 160, 100.5, 320, 200, 320, 200, SkipPromptKind.SKIP_CREDITS, false, backend);
        sm.updateTimers(0.2, false);
        assertThat(sm.promptAlpha()).isZero();
        sm.observePointer(0, true, 160, 100.6, 320, 200, 320, 200, SkipPromptKind.SKIP_CREDITS, false, backend);
        sm.updateTimers(0.4, false);
        assertThat(sm.promptAlpha()).isEqualTo(1.0);

        // Invalid viewport / NaN clears pointer tracking and hides prompt.
        sm.observePointer(0, true, Double.NaN, 100, 0, 200, 0, 200, SkipPromptKind.SKIP_CREDITS, false, backend);
        assertThat(sm.isPointerInWindow()).isFalse();
        sm.updateTimers(0.4, false);
        assertThat(sm.promptAlpha()).isZero();

        // Click outside while HIDDEN reveals; skipFadeoutActive freezes timers and ignores pointer input.
        sm.observePointer(
                PointerButtons.LEFT_BUTTON_BIT,
                true,
                160,
                100,
                320,
                200,
                320,
                200,
                SkipPromptKind.SKIP_CREDITS,
                false,
                backend);
        sm.updateTimers(0.2, false);
        double frozenAlpha = sm.promptAlpha();
        assertThat(frozenAlpha).isGreaterThan(0.0);
        sm.updateTimers(0.5, true);
        assertThat(sm.promptAlpha()).isEqualTo(frozenAlpha);
        assertThat(sm.observePointer(
                        PointerButtons.LEFT_BUTTON_BIT,
                        true,
                        skipCredits.minX() + 1,
                        skipCredits.minY() + 1,
                        320,
                        200,
                        320,
                        200,
                        SkipPromptKind.SKIP_CREDITS,
                        true,
                        backend))
                .isEqualTo(SkipOverlayStateMachine.PointerAction.NONE);

        // clearForSkipFadeout & resetOnFinish clear alpha and hover; refreshHover drops scene flag in pillarbox.
        sm.clearForSkipFadeout();
        assertThat(sm.promptAlpha()).isZero();
        assertThat(sm.isHoveringSkipButton()).isFalse();
        sm.observePointer(0, true, 10, 350, 1000, 700, 1000, 700, SkipPromptKind.SKIP_CREDITS, false, backend);
        assertThat(sm.isPointerInScene()).isTrue();
        backend.mode12 = true;
        sm.refreshHover(SkipPromptKind.SKIP_CREDITS, backend);
        assertThat(sm.isPointerInScene()).isFalse();
        sm.resetOnFinish();
        assertThat(sm.isPointerInWindow()).isFalse();
    }

    private static final class UniformVisualBackend implements CutsceneVisualBackend {
        boolean mode12;

        @Override
        public void prepareForPlayback(OpeningTimeline timeline, AdmittedMediaSet mediaSet) {}

        @Override
        public void resetForSegment(CutsceneSurfaceKind initialSurface) {
            mode12 = initialSurface == CutsceneSurfaceKind.SLIDE;
        }

        @Override
        public void enterChapterSurface(String chapterId, CutsceneSurfaceKind initialSurface) {
            mode12 = initialSurface == CutsceneSurfaceKind.SLIDE;
        }

        @Override
        public void switchSurface(CutsceneSurfaceKind surface) {
            mode12 = surface == CutsceneSurfaceKind.SLIDE;
        }

        @Override
        public void stopAndCleanup() {}

        @Override
        public int sceneWidth() {
            return mode12 ? 640 : 320;
        }

        @Override
        public int sceneHeight() {
            return mode12 ? 480 : 200;
        }

        @Override
        public SceneViewport activeLogicalViewport(
                int logicalWidth, int logicalHeight, int framebufferWidth, int framebufferHeight) {
            return new SceneViewport(
                    sceneWidth(), sceneHeight(), Math.max(1, logicalWidth), Math.max(1, logicalHeight));
        }

        @Override
        public SkipButtonBounds skipButtonBounds(SkipPromptKind promptKind) {
            return SkipButtonBounds.forPrompt(mode12, promptKind);
        }

        @Override
        public void render(
                String sceneKey, int framebufferWidth, int framebufferHeight, SkipOverlayState overlayState) {}

        @Override
        public void fillSolid(int colourIndex) {}

        @Override
        public void stageStill(PictureAsset asset) {}

        @Override
        public void presentStagedStill(TimelineEvent.ShowStill.PaletteCommit paletteCommit, RevealEffect reveal) {}

        @Override
        public void stageSlide(TimelineEvent.ShowMode12Slide slide) {}

        @Override
        public void commitStagedPalette() {}

        @Override
        public void revealImmediate() {}

        @Override
        public void beginPaletteFade(
                PaletteTransitionKind kind, PaletteSpan span, boolean commitStagedFirst, double peakWhiteness) {}

        @Override
        public void updatePaletteFade(
                PaletteTransitionKind kind, PaletteSpan span, double progress, double peakWhiteness) {}

        @Override
        public void blackoutSpan(PaletteSpan span) {}

        @Override
        public void applyWhiteness(double whiteness) {}

        @Override
        public void beginSkipFadeout() {}

        @Override
        public void applySkipFadeout(double progress) {}

        @Override
        public void stageScroll(PictureAsset nextStill) {}

        @Override
        public void beginScroll() {}

        @Override
        public void renderScroll(double progress) {}

        @Override
        public void commitScroll() {}

        @Override
        public void stageFlyby(PictureAsset planet, PictureAsset ship) {}

        @Override
        public void renderFlyby(int stepIndex, double progress) {}

        @Override
        public void commitFlyby() {}

        @Override
        public void applyCameraShake(int amplitude, int offsetX, int offsetY) {}

        @Override
        public int stageAnimation(TimelineEvent.PlayAnimation anim) {
            return 0;
        }

        @Override
        public void revealAnimationStart(boolean returnToStandardSurface, boolean hasPalette) {}

        @Override
        public void presentAnimationFrame(int zeroBasedFrameIndex) {}

        @Override
        public void finishAnimation() {}
    }
}
