package org.openreunion.desktop.cutscene.classic;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverrideSource;
import org.openreunion.desktop.cutscene.CutsceneSurfaceKind;
import org.openreunion.desktop.cutscene.CutsceneVisualBackend;
import org.openreunion.desktop.cutscene.OpeningTimeline;
import org.openreunion.desktop.cutscene.PaletteSpan;
import org.openreunion.desktop.cutscene.PaletteTransitionKind;
import org.openreunion.desktop.cutscene.RevealEffect;
import org.openreunion.desktop.cutscene.SkipButtonBounds;
import org.openreunion.desktop.cutscene.SkipOverlayState;
import org.openreunion.desktop.cutscene.SkipPromptKind;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FrameComposition;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.CountLimit;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.FrameRange;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.FrameSequence;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowMode12Slide;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowStill.PaletteCommit;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.asset.AnimAsset;
import org.openreunion.media.asset.MediaAssetPath;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Classic VGA ({@code 320x200} Mode 13h and {@code 640x480} Mode 12h) implementation of {@link CutsceneVisualBackend}.
 *
 * <p>Wraps {@link CutscenePaletteEngine}, {@link CutsceneEffectsCompositor}, {@link OpeningIntroOverlay}, and
 * {@link ClassicCutsceneDisplayPort} so classic playback remains pixel- and DAC-identical while sharing timeline
 * execution and camera-shake RNG with future alternate renderers.
 */
final class ClassicCutsceneVisualBackend implements CutsceneVisualBackend {
    private final CutscenePaletteEngine palettes = new CutscenePaletteEngine();
    private final CutsceneEffectsCompositor effects = new CutsceneEffectsCompositor();
    private final MediaRoleRepository mediaRoles;
    private final ClassicCutsceneDisplayPort display;
    private final CutsceneArtworkOverrideSource artworkOverrides;
    private final MediaRecipe referenceRecipe;
    private TextCatalogue textCatalogue;
    private final boolean injectedTestCollaborators;

    private CutsceneAssetSource assets;
    private OpeningIntroOverlay overlay;
    private boolean mode12;
    private byte[] activeFadeBase;
    private byte[] skipFadeStart;
    private byte[] stagedScrollNextPixels;
    private byte[] activeScrollOldPixels;
    private byte[] activeScrollNextPixels;
    private byte[] activeFlybyStars;
    private byte[] activeFlybyPlanet;
    private byte[] activeFlybyShip;
    private byte[] flybyCompose;
    private List<IndexedPicture> activeAnimFrames;

    /** Creates a builder for production classic cutscene playback. */
    static Builder builder(MediaRoleRepository mediaRoles, ClassicCutsceneDisplayPort display) {
        return new Builder(mediaRoles, display);
    }

    /** Creates a builder for synthetic tests injecting pre-built asset and overlay collaborators. */
    static TestingBuilder testingBuilder(
            CutsceneAssetSource assets, OpeningIntroOverlay overlay, ClassicCutsceneDisplayPort display) {
        return new TestingBuilder(assets, overlay, display);
    }

    private ClassicCutsceneVisualBackend(Builder builder) {
        this.mediaRoles = builder.mediaRoles;
        this.display = builder.display;
        this.textCatalogue = builder.textCatalogue;
        this.artworkOverrides = builder.artworkOverrides;
        this.referenceRecipe = builder.referenceRecipe;
        this.injectedTestCollaborators = false;
    }

    private ClassicCutsceneVisualBackend(TestingBuilder builder) {
        this.mediaRoles = null;
        this.assets = builder.assets;
        this.overlay = builder.overlay;
        this.display = builder.display;
        this.artworkOverrides = builder.artworkOverrides;
        this.referenceRecipe = null;
        this.textCatalogue = TextCatalogue.keyEcho();
        this.injectedTestCollaborators = true;
    }

    /** Validated builder for production {@link ClassicCutsceneVisualBackend} instances. */
    static final class Builder {
        private final MediaRoleRepository mediaRoles;
        private final ClassicCutsceneDisplayPort display;
        private TextCatalogue textCatalogue = TextCatalogue.keyEcho();
        private CutsceneArtworkOverrideSource artworkOverrides = CutsceneArtworkOverrideSource.none();
        private MediaRecipe referenceRecipe;

        private Builder(MediaRoleRepository mediaRoles, ClassicCutsceneDisplayPort display) {
            this.mediaRoles = Objects.requireNonNull(mediaRoles, "mediaRoles");
            this.display = Objects.requireNonNull(display, "display");
        }

        Builder textCatalogue(TextCatalogue value) {
            this.textCatalogue = Objects.requireNonNull(value, "textCatalogue");
            return this;
        }

        Builder artworkOverrides(CutsceneArtworkOverrideSource value) {
            this.artworkOverrides = Objects.requireNonNull(value, "artworkOverrides");
            return this;
        }

        Builder referenceRecipe(MediaRecipe value) {
            this.referenceRecipe = Objects.requireNonNull(value, "referenceRecipe");
            return this;
        }

        ClassicCutsceneVisualBackend build() {
            return new ClassicCutsceneVisualBackend(this);
        }
    }

    /** Validated builder for test-injected {@link ClassicCutsceneVisualBackend} instances. */
    static final class TestingBuilder {
        private final CutsceneAssetSource assets;
        private final OpeningIntroOverlay overlay;
        private final ClassicCutsceneDisplayPort display;
        private CutsceneArtworkOverrideSource artworkOverrides = CutsceneArtworkOverrideSource.none();

        private TestingBuilder(
                CutsceneAssetSource assets, OpeningIntroOverlay overlay, ClassicCutsceneDisplayPort display) {
            this.assets = Objects.requireNonNull(assets, "assets");
            this.overlay = Objects.requireNonNull(overlay, "overlay");
            this.display = Objects.requireNonNull(display, "display");
        }

        TestingBuilder artworkOverrides(CutsceneArtworkOverrideSource value) {
            this.artworkOverrides = Objects.requireNonNull(value, "artworkOverrides");
            return this;
        }

        ClassicCutsceneVisualBackend build() {
            return new ClassicCutsceneVisualBackend(this);
        }
    }

    @Override
    public void setTextCatalogue(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (this.overlay != null) {
            this.overlay.setTextCatalogue(this.textCatalogue);
        }
    }

    @Override
    public void prepareForPlayback(OpeningTimeline timeline, AdmittedMediaSet mediaSet) {
        Objects.requireNonNull(timeline, "timeline");
        Objects.requireNonNull(mediaSet, "mediaSet");
        if (injectedTestCollaborators) {
            return;
        }
        verifyAllTimelineAssetsPresent(timeline, mediaSet, referenceRecipe);
        this.overlay = new OpeningIntroOverlay(mediaRoles, mediaSet, textCatalogue);
        this.assets = CutsceneAssetSource.from(mediaRoles, mediaSet);
    }

    @Override
    public void resetForSegment(CutsceneSurfaceKind initialSurface) {
        Objects.requireNonNull(initialSurface, "initialSurface");
        clearTransientState();
        effects.resetBuffers();
        palettes.reset();
        display.mode13Canvas().clear(0);
        display.dac().clearAlertFlash();
        display.dac().setBlackRange(0, VgaDac.ENTRY_COUNT - 1);
        mode12 = initialSurface == CutsceneSurfaceKind.SLIDE;
    }

    @Override
    public void enterChapterSurface(String chapterId, CutsceneSurfaceKind initialSurface) {
        Objects.requireNonNull(chapterId, "chapterId");
        Objects.requireNonNull(initialSurface, "initialSurface");
        if (initialSurface == CutsceneSurfaceKind.STANDARD) {
            mode12 = false;
            display.mode13Canvas().clear(0);
        } else if (!mode12) {
            mode12 = true;
            effects.clearMode12Canvas();
        }
    }

    @Override
    public void switchSurface(CutsceneSurfaceKind surface) {
        Objects.requireNonNull(surface, "surface");
        if (surface == CutsceneSurfaceKind.SLIDE) {
            mode12 = true;
            effects.clearMode12Canvas();
        } else {
            mode12 = false;
            display.mode13Canvas().clear(0);
        }
    }

    @Override
    public void stopAndCleanup() {
        mode12 = false;
        clearTransientState();
        display.mode13Canvas().clear(0);
        display.dac().setBlackRange(0, VgaDac.ENTRY_COUNT - 1);
    }

    @Override
    public int sceneWidth() {
        return mode12 ? Mode12Canvas.WIDTH : IndexedCanvas.WIDTH;
    }

    @Override
    public int sceneHeight() {
        return mode12 ? Mode12Canvas.HEIGHT : IndexedCanvas.HEIGHT;
    }

    @Override
    public SceneViewport activeLogicalViewport(
            int logicalWidth, int logicalHeight, int framebufferWidth, int framebufferHeight) {
        return display.activeLogicalViewport(
                sceneWidth(), sceneHeight(), logicalWidth, logicalHeight, framebufferWidth, framebufferHeight);
    }

    @Override
    public SkipButtonBounds skipButtonBounds(SkipPromptKind promptKind) {
        Objects.requireNonNull(promptKind, "promptKind");
        int length = overlay != null
                ? overlay.normalisedLabelLength(promptKind)
                : promptKind.label(textCatalogue).length();
        return SkipButtonBounds.forLabelLength(mode12, length);
    }

    @Override
    public void render(String sceneKey, int framebufferWidth, int framebufferHeight, SkipOverlayState overlayState) {
        Objects.requireNonNull(sceneKey, "sceneKey");
        Objects.requireNonNull(overlayState, "overlayState");
        if (overlayState.isVisible() && overlay != null) {
            ClassicCutsceneDisplayPort.RgbaOverlayBlender blender = (rgba, w, h) -> overlay.blendOntoRgba(
                    rgba,
                    w,
                    h,
                    overlayState.promptKind(),
                    overlayState.promptAlpha(),
                    overlayState.hoveringSkipButton(),
                    overlayState.pointerInScene(),
                    overlayState.pointerSceneX(),
                    overlayState.pointerSceneY());
            if (mode12) {
                display.presentMode12(sceneKey, effects.mode12Canvas(), framebufferWidth, framebufferHeight, blender);
            } else {
                display.presentMode13(sceneKey, framebufferWidth, framebufferHeight, blender);
            }
            return;
        }
        if (mode12) {
            display.presentMode12(sceneKey, effects.mode12Canvas(), framebufferWidth, framebufferHeight);
        } else {
            display.presentMode13(sceneKey, framebufferWidth, framebufferHeight);
        }
    }

    @Override
    public void fillSolid(int colourIndex) {
        display.mode13Canvas().clear(colourIndex);
    }

    @Override
    public void stageStill(PictureAsset asset) {
        Objects.requireNonNull(asset, "asset");
        IndexedPicture pic = requireAssets().readIndexedPicture(asset);
        effects.loadPicIntoBuffer(pic);
        palettes.loadTargetFromRawPalette(pic.rawPaletteBytes());
        artworkOverrides
                .loadStillOverride(asset.canonicalRelativePath())
                .ifPresent(override -> effects.applyMode13Override(override, palettes.snapshotTarget()));
    }

    @Override
    public void presentStagedStill(PaletteCommit paletteCommit, RevealEffect reveal) {
        Objects.requireNonNull(paletteCommit, "paletteCommit");
        Objects.requireNonNull(reveal, "reveal");
        effects.showPicBufferOnCanvas(display.mode13Canvas());
        palettes.commitTargetToCurrent();
        if (paletteCommit == PaletteCommit.DEFER_DAC_WRITE) {
            return;
        }
        if (reveal instanceof RevealEffect.FadeFromBlack) {
            display.dac().setBlackRange(0, VgaDac.ENTRY_COUNT - 1);
        } else {
            palettes.loadCurrentToDac(display.dac());
        }
    }

    @Override
    public void stageSlide(ShowMode12Slide slide) {
        Objects.requireNonNull(slide, "slide");
        mode12 = true;
        effects.loadMode12Strips(requireAssets(), palettes, display.dac(), slide);
        artworkOverrides
                .loadSlideOverride(slide.slideId())
                .ifPresent(override -> effects.applyMode12Override(override, palettes.snapshotTarget()));
    }

    @Override
    public void commitStagedPalette() {
        palettes.commitTargetToCurrent();
    }

    @Override
    public void revealImmediate() {
        palettes.loadCurrentToDac(display.dac());
    }

    @Override
    public void beginPaletteFade(
            PaletteTransitionKind kind, PaletteSpan span, boolean commitStagedFirst, double peakWhiteness) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(span, "span");
        if (commitStagedFirst) {
            palettes.commitTargetToCurrent();
        }
        activeFadeBase = switch (kind) {
            case TO_BLACK -> display.dac().snapshotSixBit();
            case FROM_BLACK, TO_WHITE, TO_HALF_WHITE, HALF_WHITE_TO_PALETTE, WHITE_TO_PALETTE ->
                palettes.snapshotCurrent();
        };
        palettes.applyFadeProgress(display.dac(), kind, activeFadeBase, span, 0.0, peakWhiteness);
    }

    @Override
    public void updatePaletteFade(PaletteTransitionKind kind, PaletteSpan span, double progress, double peakWhiteness) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(span, "span");
        if (activeFadeBase == null) {
            return;
        }
        palettes.applyFadeProgress(display.dac(), kind, activeFadeBase, span, progress, peakWhiteness);
    }

    @Override
    public void blackoutSpan(PaletteSpan span) {
        Objects.requireNonNull(span, "span");
        palettes.setCurrentAndDacBlack(display.dac(), span);
    }

    @Override
    public void applyWhiteness(double whiteness) {
        palettes.whitenTarget(display.dac(), whiteness);
    }

    @Override
    public void beginSkipFadeout() {
        clearTransientState();
        skipFadeStart = display.dac().snapshotSixBit();
    }

    @Override
    public void applySkipFadeout(double progress) {
        if (skipFadeStart == null) {
            return;
        }
        palettes.scaleSkipFadeout(display.dac(), skipFadeStart, progress);
    }

    @Override
    public void stageScroll(PictureAsset nextStill) {
        Objects.requireNonNull(nextStill, "nextStill");
        IndexedPicture nextPic = requireAssets().readIndexedPicture(nextStill);
        stagedScrollNextPixels = nextPic.visibleIndices();
        palettes.loadTargetFromRawPalette(nextPic.rawPaletteBytes());
        artworkOverrides
                .loadStillOverride(nextStill.canonicalRelativePath())
                .ifPresent(override -> effects.applyMode13OverrideToBuffer(
                        stagedScrollNextPixels, override, palettes.snapshotTarget()));
    }

    @Override
    public void beginScroll() {
        activeScrollOldPixels = effects.snapshotPicBuffer();
        activeScrollNextPixels = stagedScrollNextPixels;
        stagedScrollNextPixels = null;
    }

    @Override
    public void renderScroll(double progress) {
        if (activeScrollOldPixels == null || activeScrollNextPixels == null) {
            return;
        }
        int topLine = Math.clamp(
                IndexedCanvas.HEIGHT - 1 - (int) Math.floor(progress * IndexedCanvas.HEIGHT),
                0,
                IndexedCanvas.HEIGHT - 1);
        effects.renderScrollFrame(activeScrollOldPixels, activeScrollNextPixels, topLine, display.mode13Canvas());
    }

    @Override
    public void commitScroll() {
        if (activeScrollNextPixels != null) {
            effects.commitScrollResult(activeScrollNextPixels, display.mode13Canvas());
            palettes.commitTargetToCurrent();
        }
        activeScrollOldPixels = null;
        activeScrollNextPixels = null;
    }

    @Override
    public void stageFlyby(PictureAsset planetAsset, PictureAsset shipAsset) {
        Objects.requireNonNull(planetAsset, "planetAsset");
        Objects.requireNonNull(shipAsset, "shipAsset");
        CutsceneAssetSource preparedAssets = requireAssets();
        activeFlybyStars = effects.snapshotStarsForFlyby();
        IndexedPicture planet = preparedAssets.readIndexedPicture(planetAsset);
        IndexedPicture ship = preparedAssets.readIndexedPicture(shipAsset);
        activeFlybyPlanet = planet.visibleIndices();
        activeFlybyShip = ship.visibleIndices();
        flybyCompose = new byte[IndexedCanvas.PIXEL_COUNT];
        palettes.loadTargetFromRawPalette(ship.rawPaletteBytes());
    }

    @Override
    public void renderFlyby(int stepIndex, double progress) {
        if (activeFlybyStars == null || activeFlybyPlanet == null || activeFlybyShip == null || flybyCompose == null) {
            return;
        }
        effects.renderFlybyFrame(
                activeFlybyStars, activeFlybyPlanet, activeFlybyShip, flybyCompose, stepIndex, display.mode13Canvas());
    }

    @Override
    public void commitFlyby() {
        palettes.commitTargetToCurrent();
        activeFlybyStars = null;
        activeFlybyPlanet = null;
        activeFlybyShip = null;
        flybyCompose = null;
    }

    @Override
    public void applyCameraShake(int amplitude, int offsetX, int offsetY) {
        effects.applyShakeOffset(amplitude, offsetX, offsetY, display.mode13Canvas());
    }

    @Override
    public int stageAnimation(PlayAnimation anim) {
        Objects.requireNonNull(anim, "anim");
        CutsceneAssetSource preparedAssets = requireAssets();
        AnimAsset animAsset = anim.anim();
        PictureAsset paletteAsset = anim.paletteAsset().orElse(null);
        boolean firstFrameComposition = anim.composition() == FrameComposition.FIRST_FRAME;
        if (paletteAsset != null) {
            palettes.loadTargetSixBit(preparedAssets.readCutscenePalette(paletteAsset));
        }
        activeAnimFrames = switch (anim.framePlan()) {
            case FrameRange(int start, int end, boolean accumulate) ->
                (start == 0 && accumulate)
                        ? preparedAssets.decodeAnimFrames(animAsset, false)
                        : preparedAssets.decodeAnimFramesRange(animAsset, start, end, accumulate);
            case CountLimit _ -> preparedAssets.decodeAnimFrames(animAsset, firstFrameComposition);
            case FrameSequence _ -> preparedAssets.decodeAnimFrames(animAsset, true);
        };
        return activeAnimFrames.size();
    }

    @Override
    public void revealAnimationStart(boolean returnToStandardSurface, boolean hasPalette) {
        if (returnToStandardSurface) {
            mode12 = false;
            display.mode13Canvas().clear(0);
        }
        if (hasPalette) {
            palettes.setCurrentAndDacBlack(display.dac(), PaletteSpan.ALL);
        }
        if (activeAnimFrames != null && !activeAnimFrames.isEmpty()) {
            presentAnimationFrame(0);
        }
    }

    @Override
    public void presentAnimationFrame(int zeroBasedFrameIndex) {
        if (activeAnimFrames == null || zeroBasedFrameIndex < 0 || zeroBasedFrameIndex >= activeAnimFrames.size()) {
            return;
        }
        effects.blitAnimFrame(activeAnimFrames.get(zeroBasedFrameIndex), display.mode13Canvas());
    }

    @Override
    public void finishAnimation() {
        activeAnimFrames = null;
        palettes.commitTargetToCurrent();
    }

    private CutsceneAssetSource requireAssets() {
        if (assets == null) {
            throw new IllegalStateException("Backend is not prepared for playback");
        }
        return assets;
    }

    private void clearTransientState() {
        activeFadeBase = null;
        skipFadeStart = null;
        stagedScrollNextPixels = null;
        activeScrollOldPixels = null;
        activeScrollNextPixels = null;
        activeFlybyStars = null;
        activeFlybyPlanet = null;
        activeFlybyShip = null;
        flybyCompose = null;
        activeAnimFrames = null;
    }

    private static void verifyAllTimelineAssetsPresent(
            OpeningTimeline timeline, AdmittedMediaSet mediaSet, MediaRecipe referenceRecipe) {
        List<MediaAssetPath> missing = new ArrayList<>();
        for (MediaAssetPath asset : timeline.requiredAssets()) {
            if (mediaSet.findMember(asset).isEmpty()) {
                missing.add(asset);
            }
        }
        if (!missing.isEmpty()) {
            MediaAssetPath firstAsset = missing.getFirst();
            String firstPath = firstAsset.canonicalRelativePath();
            String role = "opening-intro";
            if (referenceRecipe != null) {
                role = referenceRecipe
                        .findMember(firstAsset)
                        .map(MediaRecipe.RequiredMember::role)
                        .orElse("opening-intro");
            }
            throw new MediaVerificationException(new MediaRejection(
                    MediaRejectionReason.MISSING_REQUIRED_MEMBER,
                    role,
                    firstPath,
                    mediaSet.recipeId(),
                    mediaSet.recipeRevision(),
                    "Opening intro requires missing media asset '" + firstPath + "'"));
        }
    }
}
