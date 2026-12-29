package org.openreunion.desktop.cutscene;

import org.openreunion.i18n.TextCatalogue;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Backend-oriented visual execution contract driven by {@link TimelinePlaybackEngine} and
 * {@link OpeningIntroController}.
 *
 * <p>Keeps chapter stepping, audio cue waits, fade pacing, animation scheduling, deterministic camera-shake RNG, and
 * skip-overlay state shared while allowing alternate renderers (such as high-resolution GPU backends) to replace the
 * classic VGA implementation without exposing {@code IndexedCanvas}, {@code Mode12Canvas}, {@code VgaDac}, or DOS
 * video-mode names in its method signatures. {@code AdmittedMediaSet} is retained at {@link #prepareForPlayback} for
 * upfront media-admission verification, and {@link CutsceneSurfaceKind}, {@link #fillSolid(int)},
 * {@link #revealAnimationStart(boolean, boolean)}, and classic {@code 320x200} shake amplitude units serve as timeline
 * compatibility hints when executing the standard {@link OpeningTimeline}.
 */
public interface CutsceneVisualBackend {
    /** Validates and binds assets required to play {@code timeline} against {@code mediaSet}. */
    void prepareForPlayback(OpeningTimeline timeline, AdmittedMediaSet mediaSet);

    /** Resets transient buffers and visual state before entering a fresh segment with {@code initialSurface}. */
    void resetForSegment(CutsceneSurfaceKind initialSurface);

    /**
     * Applies the surface role declared at the start of {@code chapterId} during natural chapter transitions, allowing
     * compatible adjacent chapters to retain prior frame pixels.
     */
    void enterChapterSurface(String chapterId, CutsceneSurfaceKind initialSurface);

    /** Explicitly switches to {@code surface} and clears that surface. */
    void switchSurface(CutsceneSurfaceKind surface);

    /** Clears staged and active buffers and blanks the presentation surface on exit or forced stop. */
    void stopAndCleanup();

    /** Updates the localised {@link TextCatalogue} used for chapter-skip overlays. */
    default void setTextCatalogue(TextCatalogue textCatalogue) {}

    /** Releases any GPU or native resources held by this backend. */
    default void dispose() {}

    /** Returns the active logical scene width in pixels. */
    int sceneWidth();

    /** Returns the active logical scene height in pixels. */
    int sceneHeight();

    /** Maps logical window coordinates into this backend's active scene space. */
    SceneViewport activeLogicalViewport(
            int logicalWidth, int logicalHeight, int framebufferWidth, int framebufferHeight);

    /** Returns the inclusive scene-space bounding rectangle for {@code promptKind}. */
    SkipButtonBounds skipButtonBounds(SkipPromptKind promptKind);

    /** Presents the active scene frame with the current {@code overlayState} to the host framebuffer. */
    void render(String sceneKey, int framebufferWidth, int framebufferHeight, SkipOverlayState overlayState);

    /** Fills the active surface with a solid classic colour index. */
    void fillSolid(int colourIndex);

    /**
     * Decodes and stages a still picture asset without revealing it yet. Backends configured with a
     * {@link CutsceneArtworkOverrideSource} may composite a user-supplied override over the decoded still.
     */
    void stageStill(PictureAsset asset);

    /** Reveals the previously staged still according to {@code paletteCommit} and {@code reveal}. */
    void presentStagedStill(TimelineEvent.ShowStill.PaletteCommit paletteCommit, RevealEffect reveal);

    /**
     * Loads and stages the illustrated narrative slide (for example {@code "INTROP/15X"}). Classic backends expand the
     * slide into VGA strip files and may composite a user-supplied override from {@link CutsceneArtworkOverrideSource};
     * high-resolution backends may resolve a single native asset.
     */
    void stageSlide(TimelineEvent.ShowMode12Slide slide);

    /** Promotes the most recently staged palette into the active current palette. */
    void commitStagedPalette();

    /** Immediately displays the current active palette without fading. */
    void revealImmediate();

    /** Snapshots the base palette and applies progress {@code 0.0} for a timed palette fade. */
    void beginPaletteFade(
            PaletteTransitionKind kind, PaletteSpan span, boolean commitStagedFirst, double peakWhiteness);

    /** Updates an active palette fade to normalised {@code progress} in {@code [0.0, 1.0]}. */
    void updatePaletteFade(PaletteTransitionKind kind, PaletteSpan span, double progress, double peakWhiteness);

    /** Forces both current and displayed palette entries in {@code span} to black. */
    void blackoutSpan(PaletteSpan span);

    /** Blends the staged target palette towards full white by {@code whiteness} in {@code [0.0, 1.0]}. */
    void applyWhiteness(double whiteness);

    /** Snapshots displayed colours and drops active animation/scroll/flyby state for a skip fadeout. */
    void beginSkipFadeout();

    /** Scales the skip-fadeout snapshot towards black at normalised {@code progress} in {@code [0.0, 1.0]}. */
    void applySkipFadeout(double progress);

    /** Stages the incoming still image and palette for a vertical {@code ScrollStill} transition. */
    void stageScroll(PictureAsset nextStill);

    /** Locks the current still buffer as the outgoing image and activates the staged incoming scroll image. */
    void beginScroll();

    /** Renders the vertical scroll transition at normalised {@code progress} in {@code [0.0, 1.0]}. */
    void renderScroll(double progress);

    /** Commits the incoming scroll image and palette as the active still state. */
    void commitScroll();

    /** Snapshots the current starfield and stages the planet and ship layers for the parallax flyby. */
    void stageFlyby(PictureAsset planet, PictureAsset ship);

    /**
     * Renders flyby frame {@code stepIndex} ({@code 0..167}) with normalised {@code progress} in {@code [0.0, 1.0]}.
     */
    void renderFlyby(int stepIndex, double progress);

    /** Commits the flyby target palette and releases temporary flyby staging state. */
    void commitFlyby();

    /**
     * Applies one deterministic camera-shake offset generated by the shared timeline RNG.
     *
     * @param amplitude shake amplitude in classic {@code 320x200} pixel units
     * @param offsetX deterministic X draw in {@code [0, amplitude - 1]}
     * @param offsetY deterministic Y draw in {@code [0, amplitude - 1]}
     */
    void applyCameraShake(int amplitude, int offsetX, int offsetY);

    /**
     * Loads optional palette and decodes frames for {@code anim}.
     *
     * @return the number of decoded frames available for presentation
     */
    int stageAnimation(TimelineEvent.PlayAnimation anim);

    /**
     * Prepares the surface/palette for an animation start (switching back to {@link CutsceneSurfaceKind#STANDARD} when
     * {@code returnToStandardSurface} is {@code true}) and displays frame {@code 0} when at least one frame was staged.
     * Implementations must tolerate {@code 0} staged frames without throwing.
     */
    void revealAnimationStart(boolean returnToStandardSurface, boolean hasPalette);

    /**
     * Displays the staged animation frame at {@code zeroBasedFrameIndex}. Implementations must tolerate {@code 0}
     * staged frames or out-of-range indices without throwing.
     */
    void presentAnimationFrame(int zeroBasedFrameIndex);

    /** Releases staged animation frames and commits the staged target palette. */
    void finishAnimation();
}
