package org.openreunion.desktop;

import java.util.List;
import java.util.Objects;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AnimAsset;
import org.openreunion.media.asset.CutsceneAnimAsset;
import org.openreunion.media.asset.CutsceneStillAsset;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;

/**
 * Renders the full-screen {@code 320x200} Victory ending sequence without shared chrome or a software cursor.
 *
 * <p>Executes the ordered presentation from {@code VICTORY/TX1.PIC} through clamped 16-frame {@code VICTORY/ANIM1.ANI},
 * white-flash {@code VICTORY/RETURN.PIC}, epilogue cards, and the 800-line vertical scroll over {@code CR1..CR3}.
 */
final class VictoryEndingRenderer {
    private static final int ANIM1_FRAME_LIMIT = 16;
    private static final int ANIM1_FADE_START_TICK = ANIM1_FRAME_LIMIT * 5;
    private static final int ANIM1_HALF_WHITE_TICKS = 10;
    private static final int RETURN_WHITE_FADE_TICKS = 10;
    private static final int RETURN_HOLD_END_TICK = 160;
    private static final int RETURN_BLACK_FADE_TICKS = 80;

    private static final List<CutsceneStillAsset> CREDITS_PAGE_ASSETS =
            List.of(CutsceneStillAsset.VICTORY_CR1, CutsceneStillAsset.VICTORY_CR2, CutsceneStillAsset.VICTORY_CR3);

    private static final List<CutsceneStillAsset> REQUIRED_PICTURE_ASSETS = List.of(
            CutsceneStillAsset.VICTORY_TX1,
            CutsceneStillAsset.VICTORY_TX2,
            CutsceneStillAsset.VICTORY_PAL1,
            CutsceneStillAsset.VICTORY_RETURN,
            CutsceneStillAsset.VICTORY_TX3,
            CutsceneStillAsset.VICTORY_EARTH,
            CutsceneStillAsset.VICTORY_END,
            CutsceneStillAsset.VICTORY_TX4,
            CutsceneStillAsset.VICTORY_TX5,
            CutsceneStillAsset.VICTORY_CR1,
            CutsceneStillAsset.VICTORY_CR2,
            CutsceneStillAsset.VICTORY_CR3);

    private static final List<CutsceneAnimAsset> REQUIRED_ANIM_ASSETS = List.of(CutsceneAnimAsset.VICTORY_ENDING);

    private sealed interface StageSpec permits CardSpec, AnimOneSpec, ReturnSpec, CreditsScrollSpec, CompletedSpec {}

    private record CardSpec(CutsceneStillAsset asset, int fadeInTicks, int holdTicks, int fadeOutTicks)
            implements StageSpec {}

    private record AnimOneSpec() implements StageSpec {}

    private record ReturnSpec() implements StageSpec {}

    private record CreditsScrollSpec() implements StageSpec {}

    private record CompletedSpec() implements StageSpec {}

    private static final AnimOneSpec ANIM_ONE_SPEC = new AnimOneSpec();
    private static final ReturnSpec RETURN_SPEC = new ReturnSpec();
    private static final CreditsScrollSpec CREDITS_SCROLL_SPEC = new CreditsScrollSpec();
    private static final CompletedSpec COMPLETED_SPEC = new CompletedSpec();

    /** Visual-asset lookup seam enabling deterministic CPU tests without on-disk media admission. */
    interface VictoryVisualSource {
        IndexedPicture readPicture(PictureAsset asset);

        List<IndexedPicture> readAnimFrames(AnimAsset asset);

        static VictoryVisualSource from(MediaRoleRepository repo, AdmittedMediaSet mediaSet) {
            Objects.requireNonNull(repo, "repo");
            Objects.requireNonNull(mediaSet, "mediaSet");
            return new VictoryVisualSource() {
                @Override
                public IndexedPicture readPicture(PictureAsset asset) {
                    return repo.readIndexedPicture(mediaSet, asset);
                }

                @Override
                public List<IndexedPicture> readAnimFrames(AnimAsset asset) {
                    return repo.readAnimFrames(mediaSet, asset);
                }
            };
        }
    }

    private VictoryEndingRenderer() {}

    private static StageSpec specFor(VictoryStage stage) {
        return switch (stage) {
            case TX1 -> new CardSpec(CutsceneStillAsset.VICTORY_TX1, 40, 60, 40);
            case TX2 -> new CardSpec(CutsceneStillAsset.VICTORY_TX2, 40, 180, 80);
            case PAL1 -> new CardSpec(CutsceneStillAsset.VICTORY_PAL1, 70, 30, 0);
            case ANIM1 -> ANIM_ONE_SPEC;
            case RETURN -> RETURN_SPEC;
            case TX3 -> new CardSpec(CutsceneStillAsset.VICTORY_TX3, 40, 150, 30);
            case EARTH -> new CardSpec(CutsceneStillAsset.VICTORY_EARTH, 70, 180, 30);
            case END -> new CardSpec(CutsceneStillAsset.VICTORY_END, 70, 180, 30);
            case TX4 -> new CardSpec(CutsceneStillAsset.VICTORY_TX4, 70, 150, 30);
            case TX5 -> new CardSpec(CutsceneStillAsset.VICTORY_TX5, 70, 150, 70);
            case CREDITS_SCROLL -> CREDITS_SCROLL_SPEC;
            case COMPLETED -> COMPLETED_SPEC;
        };
    }

    /**
     * Verifies and pre-decodes all 12 Victory picture assets and 1 animation asset so admission gaps surface
     * immediately on entry.
     */
    static void verifyAllResources(MediaRoleRepository repo, AdmittedMediaSet mediaSet) {
        verifyAllResources(VictoryVisualSource.from(repo, mediaSet));
    }

    static void verifyAllResources(VictoryVisualSource source) {
        Objects.requireNonNull(source, "source");
        for (CutsceneStillAsset pictureAsset : REQUIRED_PICTURE_ASSETS) {
            source.readPicture(pictureAsset);
        }
        for (CutsceneAnimAsset animAsset : REQUIRED_ANIM_ASSETS) {
            source.readAnimFrames(animAsset);
        }
    }

    /** Composites the active Victory ending stage into {@code canvas} and {@code dac}. */
    static void renderVictoryEnding(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            VictoryEndingUiView ui) {
        renderVictoryEnding(canvas, dac, VictoryVisualSource.from(repo, mediaSet), ui);
    }

    static void renderVictoryEnding(
            IndexedCanvas canvas, VgaDac dac, VictoryVisualSource source, VictoryEndingUiView ui) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(dac, "dac");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(ui, "ui");
        int tick = ui.victoryStageTick();
        switch (specFor(ui.victoryStage())) {
            case CardSpec card -> renderFadedCard(canvas, dac, source, card, tick);
            case AnimOneSpec _ -> renderAnimOne(canvas, dac, source, ui.victoryAnimFrame(), tick);
            case ReturnSpec _ -> renderReturnCard(canvas, dac, source, tick);
            case CreditsScrollSpec _ -> renderCreditsScroll(canvas, dac, source, ui.victoryScrollLine());
            case CompletedSpec _ -> renderBlackFrame(canvas, dac);
        }
    }

    private static void renderFadedCard(
            IndexedCanvas canvas, VgaDac dac, VictoryVisualSource source, CardSpec card, int tick) {
        IndexedPicture pic = source.readPicture(card.asset());
        dac.loadFullScreenPalette(pic);
        canvas.blitOpaque(pic, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0);
        if (tick < card.fadeInTicks()) {
            dac.scaleFullScreenBrightness(tick, card.fadeInTicks());
            return;
        }
        int holdEnd = card.fadeInTicks() + card.holdTicks();
        if (card.fadeOutTicks() > 0 && tick > holdEnd) {
            int totalEnd = holdEnd + card.fadeOutTicks();
            dac.scaleFullScreenBrightness(Math.max(0, totalEnd - tick), card.fadeOutTicks());
        }
    }

    private static void renderAnimOne(
            IndexedCanvas canvas, VgaDac dac, VictoryVisualSource source, int frameIndex, int tick) {
        IndexedPicture palPic = source.readPicture(CutsceneStillAsset.VICTORY_PAL1);
        List<IndexedPicture> frames = source.readAnimFrames(CutsceneAnimAsset.VICTORY_ENDING);
        int clampedFrame = Math.clamp(frameIndex, 0, Math.min(ANIM1_FRAME_LIMIT, frames.size()) - 1);
        dac.loadFullScreenPalette(palPic);
        canvas.blitOpaque(frames.get(clampedFrame), 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0);
        if (tick >= ANIM1_FADE_START_TICK) {
            int remaining = ANIM1_HALF_WHITE_TICKS - (tick - ANIM1_FADE_START_TICK);
            dac.whitenFullScreen(remaining, ANIM1_HALF_WHITE_TICKS);
        }
    }

    private static void renderReturnCard(IndexedCanvas canvas, VgaDac dac, VictoryVisualSource source, int tick) {
        IndexedPicture pic = source.readPicture(CutsceneStillAsset.VICTORY_RETURN);
        dac.loadFullScreenPalette(pic);
        canvas.blitOpaque(pic, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0);
        if (tick <= RETURN_WHITE_FADE_TICKS) {
            dac.whitenFullScreen(tick, RETURN_WHITE_FADE_TICKS);
            return;
        }
        if (tick > RETURN_HOLD_END_TICK) {
            int totalEnd = VictoryStage.RETURN.lastTick();
            dac.scaleFullScreenBrightness(Math.max(0, totalEnd - tick), RETURN_BLACK_FADE_TICKS);
        }
    }

    static void renderCreditsScroll(IndexedCanvas canvas, VgaDac dac, VictoryVisualSource source, int scrollY) {
        List<IndexedPicture> pages =
                CREDITS_PAGE_ASSETS.stream().map(source::readPicture).toList();
        dac.loadFullScreenPalette(pages.getFirst());
        canvas.clear(0);
        if (scrollY <= 0 || scrollY >= (pages.size() + 1) * IndexedCanvas.HEIGHT) {
            return;
        }
        int viewportTop = scrollY;
        int viewportBottom = scrollY + IndexedCanvas.HEIGHT;
        for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
            int pageTop = (pageIndex + 1) * IndexedCanvas.HEIGHT;
            int pageBottom = pageTop + IndexedCanvas.HEIGHT;
            int visibleStart = Math.max(viewportTop, pageTop);
            int visibleEnd = Math.min(viewportBottom, pageBottom);
            if (visibleEnd > visibleStart) {
                canvas.blitOpaque(
                        pages.get(pageIndex),
                        0,
                        visibleStart - pageTop,
                        IndexedCanvas.WIDTH,
                        visibleEnd - visibleStart,
                        0,
                        visibleStart - viewportTop,
                        0);
            }
        }
    }

    private static void renderBlackFrame(IndexedCanvas canvas, VgaDac dac) {
        canvas.clear(0);
        dac.scaleFullScreenBrightness(0, 1);
    }
}
