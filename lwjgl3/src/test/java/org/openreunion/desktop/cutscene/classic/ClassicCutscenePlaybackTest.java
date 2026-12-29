package org.openreunion.desktop.cutscene.classic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.desktop.cutscene.CueTrigger;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverride;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverrideSource;
import org.openreunion.desktop.cutscene.CutsceneAudioPort;
import org.openreunion.desktop.cutscene.CutsceneChapter;
import org.openreunion.desktop.cutscene.OpeningTimeline;
import org.openreunion.desktop.cutscene.PaletteSpan;
import org.openreunion.desktop.cutscene.PaletteTransitionKind;
import org.openreunion.desktop.cutscene.RevealEffect;
import org.openreunion.desktop.cutscene.SkipButtonBounds;
import org.openreunion.desktop.cutscene.SkipOverlayState;
import org.openreunion.desktop.cutscene.SkipPromptKind;
import org.openreunion.desktop.cutscene.TimelineEvent;
import org.openreunion.desktop.cutscene.TimelineEvent.PaletteFade;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.AnimEffect;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FrameComposition;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.CountLimit;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.FrameSequence;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowMode12Slide;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowStill;
import org.openreunion.desktop.cutscene.TimelineEvent.Wait;
import org.openreunion.desktop.cutscene.TimelineEvent.WaitRetraces;
import org.openreunion.desktop.cutscene.VideoMode;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.asset.AnimAsset;
import org.openreunion.media.asset.CutsceneAnimAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.asset.CutsceneStillAsset;
import org.openreunion.media.asset.ModuleMusicAsset;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.ui.geometry.SceneViewport;

class ClassicCutscenePlaybackTest {
    private static final long SHAKE_SEED = 0x5245554E494F4EL;

    @Test
    @DisplayName("Missing timeline asset throws MediaVerificationException before playback starts")
    void missingAssetThrowsMediaVerificationException() {
        var audio = new FakeAudioPort();
        var display = new FakeDisplayPort();
        var controller = ClassicOpeningCutscene.createController(new MediaRoleRepository(), audio, display);
        var emptySet = new AdmittedMediaSet("test", 1, "test", Path.of("."), Map.of(), 1);

        assertThatThrownBy(() -> controller.start(emptySet)).isInstanceOf(MediaVerificationException.class);
        assertThat(controller.isActive()).isFalse();
        assertThat(audio.playedTracks).isEmpty();
    }

    @Test
    @DisplayName("FlashReveal executes fade-in, half-white pulse, and white-to-palette settle on Mode 12h slide")
    void mode12FlashRevealProducesExpectedBrightnessEnvelope() {
        var credits = new CutsceneChapter(
                "CREDITS",
                VideoMode.MODE_12H,
                CutsceneMusicAsset.CREDITS_STEAL2,
                List.of(
                        new ShowMode12Slide(
                                "INTROP",
                                "15X",
                                CueTrigger.IMMEDIATE,
                                0,
                                CueTrigger.IMMEDIATE,
                                RevealEffect.FLASH_REVEAL),
                        new WaitRetraces(60)));
        var intro = new CutsceneChapter(
                "INTRO1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1, List.of(new WaitRetraces(5)));
        var timeline = new OpeningTimeline(credits, List.of(intro));

        var audio = new FakeAudioPort();
        var display = new FakeDisplayPort();
        var controller = ClassicOpeningCutscene.forTesting(
                timeline, new SyntheticAssets(40), syntheticOverlay(), audio, display);
        controller.start(emptyMediaSet());

        assertThat(controller.isActive()).isTrue();
        assertThat(controller.isMode12()).isTrue();
        assertThat(audio.playedChapters).containsExactly("CREDITS");
        assertThat(audio.playedTracks).containsExactly("CREDITS/STEAL2.MOD");

        int slot0 = Mode12Canvas.mappedDacSlot(0);
        int maxDuringFlash = 0;
        for (int f = 0; f < 30; f++) {
            maxDuringFlash = Math.max(maxDuringFlash, display.dac().sixBitChannel(slot0, 0));
            controller.update(1.0 / 60.0);
        }
        assertThat(maxDuringFlash).isGreaterThanOrEqualTo(55);
        assertThat(display.dac().sixBitChannel(slot0, 0)).isEqualTo(10);
    }

    @Test
    @DisplayName(
            "ClassicCutsceneVisualBackend applies slide, still, and scroll overrides while preserving transparent pixels and DAC fades")
    void backendAppliesSlideStillAndScrollOverridesWithFades() {
        byte[] slidePal = new byte[IndexedPicture.PALETTE_BYTES];
        slidePal[3 * 3] = (byte) (20 << 2);
        slidePal[3 * 3 + 1] = (byte) (20 << 2);
        slidePal[3 * 3 + 2] = (byte) (20 << 2);
        slidePal[15 * 3] = (byte) (63 << 2);
        slidePal[15 * 3 + 1] = (byte) (63 << 2);
        slidePal[15 * 3 + 2] = (byte) (63 << 2);

        byte[] stillPal = new byte[IndexedPicture.PALETTE_BYTES];
        stillPal[9 * 3] = (byte) (60 << 2);
        stillPal[12 * 3 + 1] = (byte) (60 << 2);

        var assets = new CutsceneAssetSource() {
            @Override
            public IndexedPicture readIndexedPicture(PictureAsset asset) {
                String canonicalPath = asset.canonicalRelativePath();
                if (canonicalPath.startsWith("INTROP/")) {
                    byte[] pixels = new byte[640 * 100];
                    Arrays.fill(pixels, (byte) 3);
                    return new IndexedPicture(640, 100, pixels, slidePal, canonicalPath);
                }
                byte[] pixels = new byte[IndexedCanvas.PIXEL_COUNT];
                Arrays.fill(pixels, (byte) 12);
                return new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, pixels, stillPal, canonicalPath);
            }

            @Override
            public byte[] readCutscenePalette(PictureAsset asset) {
                return new byte[IndexedPicture.PALETTE_BYTES];
            }

            @Override
            public List<IndexedPicture> decodeAnimFrames(AnimAsset asset, boolean firstFrameComposition) {
                return List.of();
            }

            @Override
            public List<IndexedPicture> decodeAnimFramesRange(
                    AnimAsset asset, int startFrameInclusive, int endFrameExclusive, boolean accumulateBeforeStart) {
                return List.of();
            }
        };

        byte[] slideRgba = new byte[Mode12Canvas.RGBA_BYTE_COUNT];
        int domePx = ((105 * Mode12Canvas.WIDTH) + 240) * 4;
        slideRgba[domePx] = (byte) 252;
        slideRgba[domePx + 1] = (byte) 252;
        slideRgba[domePx + 2] = (byte) 252;
        slideRgba[domePx + 3] = (byte) 255;

        byte[] stillRgba = new byte[IndexedCanvas.RGBA_BYTE_COUNT];
        int stillPx = ((10 * IndexedCanvas.WIDTH) + 15) * 4;
        stillRgba[stillPx] = (byte) 240;
        stillRgba[stillPx + 3] = (byte) 255;

        var overrides = new CutsceneArtworkOverrideSource() {
            @Override
            public Optional<CutsceneArtworkOverride> loadSlideOverride(String slideId) {
                return "INTROP/3X".equals(slideId)
                        ? Optional.of(new CutsceneArtworkOverride(Mode12Canvas.WIDTH, Mode12Canvas.HEIGHT, slideRgba))
                        : Optional.empty();
            }

            @Override
            public Optional<CutsceneArtworkOverride> loadStillOverride(String canonicalPath) {
                return "INTRO/ATTACK.PIC".equals(canonicalPath)
                        ? Optional.of(new CutsceneArtworkOverride(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, stillRgba))
                        : Optional.empty();
            }
        };

        var display = new FakeDisplayPort();
        var backend = ClassicCutsceneVisualBackend.testingBuilder(assets, syntheticOverlay(), display)
                .artworkOverrides(overrides)
                .build();

        backend.stageSlide(ShowMode12Slide.introSlide(
                "3", CueTrigger.IMMEDIATE, 0, CueTrigger.IMMEDIATE, RevealEffect.INSTANT_CUT));
        backend.commitStagedPalette();
        backend.revealImmediate();
        backend.render("slide", 640, 480, new SkipOverlayState(SkipPromptKind.SKIP_CREDITS, 0.0, false, false, 0, 0));
        assertThat(display.lastMode12Canvas.pixelAt(240, 105)).isEqualTo(15);
        assertThat(display.lastMode12Canvas.pixelAt(10, 10)).isEqualTo(3);
        int slot15 = Mode12Canvas.mappedDacSlot(15);
        assertThat(display.dac().sixBitChannel(slot15, 0)).isEqualTo(63);
        backend.beginPaletteFade(PaletteTransitionKind.TO_BLACK, PaletteSpan.ALL, false, 0.0);
        backend.updatePaletteFade(PaletteTransitionKind.TO_BLACK, PaletteSpan.ALL, 0.5, 0.0);
        assertThat(display.dac().sixBitChannel(slot15, 0)).isEqualTo(32);

        backend.stageStill(CutsceneStillAsset.INTRO_ATTACK);
        backend.presentStagedStill(ShowStill.PaletteCommit.REVEAL_VIA_DAC, RevealEffect.INSTANT_CUT);
        assertThat(display.mode13Canvas().pixelAt(15, 10)).isEqualTo(9);
        assertThat(display.mode13Canvas().pixelAt(20, 10)).isEqualTo(12);

        backend.stageScroll(CutsceneStillAsset.INTRO_ATTACK);
        backend.beginScroll();
        backend.commitScroll();
        assertThat(display.mode13Canvas().pixelAt(15, 10)).isEqualTo(9);
        assertThat(display.mode13Canvas().pixelAt(20, 10)).isEqualTo(12);
    }

    @Test
    @DisplayName(
            "Natural CREDITS to INTRO crossing flips prompt kind without revealing hidden overlay, and Esc skips straight to finish")
    void naturalCrossingAndEscapeFadeoutWorkAgainstFakePorts() {
        var credits = new CutsceneChapter(
                "CREDITS", VideoMode.MODE_13H, CutsceneMusicAsset.CREDITS_STEAL2, List.of(new WaitRetraces(2)));
        var intro = new CutsceneChapter(
                "INTRO1",
                VideoMode.MODE_13H,
                CutsceneMusicAsset.INTRO_1,
                List.of(ShowStill.instantCut(CutsceneStillAsset.INTRO_ATTACK), new WaitRetraces(60)));
        var timeline = new OpeningTimeline(credits, List.of(intro));

        var audio = new FakeAudioPort();
        var display = new FakeDisplayPort();
        var controller = ClassicOpeningCutscene.forTesting(
                timeline, new SyntheticAssets(10), syntheticOverlay(), audio, display);
        controller.start(emptyMediaSet());

        assertThat(controller.activePromptKind()).isEqualTo(SkipPromptKind.SKIP_CREDITS);
        for (int f = 0; f < 5; f++) {
            controller.update(1.0 / 60.0);
        }
        assertThat(controller.isInIntroPhaseForTesting()).isTrue();
        assertThat(controller.activePromptKind()).isEqualTo(SkipPromptKind.SKIP_INTRO);
        assertThat(audio.playedChapters).containsExactly("CREDITS", "INTRO1");
        assertThat(audio.playedTracks).containsExactly("CREDITS/STEAL2.MOD", "INTRO/INTRO1.MOD");

        // Pressing Esc fades gain from 1.0 -> 0.0 over 400 ms (clamped to 100 ms max delta per update).
        controller.onEscapePressed();
        assertThat(controller.isSkipFadeoutActiveForTesting()).isTrue();
        controller.update(0.100);
        controller.update(0.100);
        assertThat(audio.lastFadeGain).isBetween(0.49f, 0.51f);
        assertThat(controller.isActive()).isTrue();
        controller.update(0.100);
        assertThat(controller.isActive()).isTrue();
        assertThat(controller.update(0.100)).isTrue();
        assertThat(controller.isActive()).isFalse();
        assertThat(audio.stopCount).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "SKIP CREDITS click jumps to INTRO, cross-chapter Mode 12h preserves prior slide pixels, and Esc promotes fadeout")
    void skipCreditsJumpPreservesMode12HandoffAndEscapePromotesFadeout() {
        var credits = new CutsceneChapter(
                "CREDITS", VideoMode.MODE_13H, CutsceneMusicAsset.CREDITS_STEAL2, List.of(new WaitRetraces(60)));
        var intro1 = new CutsceneChapter(
                "INTRO1",
                VideoMode.MODE_12H,
                CutsceneMusicAsset.INTRO_1,
                List.of(
                        new ShowMode12Slide(
                                "INTROP",
                                "1X",
                                CueTrigger.IMMEDIATE,
                                0,
                                CueTrigger.IMMEDIATE,
                                RevealEffect.INSTANT_CUT),
                        new Wait(CueTrigger.at(1, 5))));
        var intro2 = new CutsceneChapter(
                "INTRO2", VideoMode.MODE_12H, CutsceneMusicAsset.INTRO_2, List.of(new WaitRetraces(20)));
        var timeline = new OpeningTimeline(credits, List.of(intro1, intro2));

        var audio = new FakeAudioPort();
        var display = new FakeDisplayPort();
        var controller = ClassicOpeningCutscene.forTesting(
                timeline, new SyntheticAssets(10), syntheticOverlay(), audio, display);
        controller.start(emptyMediaSet());

        SkipButtonBounds bounds = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_CREDITS);
        controller.update(0.100);
        controller.observePointer(0, true, bounds.minX() + 1, bounds.minY() + 1, 320, 200);
        controller.observePointer(1, true, bounds.minX() + 1, bounds.minY() + 1, 320, 200);
        assertThat(controller.isSkippingToIntroForTesting()).isTrue();
        controller.update(0.100);
        controller.update(0.100);
        controller.update(0.100);
        controller.update(0.100);

        assertThat(controller.isInIntroPhaseForTesting()).isTrue();
        assertThat(controller.isMode12()).isTrue();
        assertThat(audio.playedTracks).containsExactly("CREDITS/STEAL2.MOD", "INTRO/INTRO1.MOD");

        // Advance past INTRO1 into INTRO2; Mode 12h remains set and displays INTRO1's 1X frame without clearing.
        audio.position = new CutsceneAudioPort.MusicCuePosition(1, 5, false);
        controller.update(1.0 / 60.0);
        assertThat(audio.playedTracks).containsExactly("CREDITS/STEAL2.MOD", "INTRO/INTRO1.MOD", "INTRO/INTRO2.MOD");
        assertThat(controller.isMode12()).isTrue();
        controller.render(640, 480);
        assertThat(display.mode12Presents).isEqualTo(1);
        assertThat(display.lastMode12Canvas.pixelAt(0, 0)).isEqualTo(1);

        // Jumping to CREDITS, clicking SKIP CREDITS, then pressing Esc mid-fadeout promotes to TO_ENTRY_MENU.
        controller.jumpToChapterForTesting("CREDITS");
        controller.update(0.100);
        controller.observePointer(0, true, bounds.minX() + 1, bounds.minY() + 1, 320, 200);
        controller.observePointer(1, true, bounds.minX() + 1, bounds.minY() + 1, 320, 200);
        assertThat(controller.isSkippingToIntroForTesting()).isTrue();
        controller.onEscapePressed();
        assertThat(controller.isSkipFadeoutActiveForTesting()).isTrue();
        assertThat(controller.isSkippingToIntroForTesting()).isFalse();
        assertThat(controller.update(0.100)).isFalse();
        assertThat(controller.update(0.100)).isFalse();
        assertThat(controller.update(0.100)).isFalse();
        assertThat(controller.update(0.150)).isTrue();
        assertThat(controller.isActive()).isFalse();
    }

    @Test
    @DisplayName(
            "PlayAnimation executes FrameSequence 0-based indices, INITIAL_SHAKE offsets, and TUNNEL_WHITE_END ramps")
    void playAnimationCoversSequenceShakeAndTunnelWhiteEnd() {
        var credits = new CutsceneChapter(
                "CREDITS",
                VideoMode.MODE_13H,
                CutsceneMusicAsset.CREDITS_STEAL2,
                List.of(
                        PlayAnimation.builder(CutsceneAnimAsset.intro(11))
                                .frameDelayMillis(50)
                                .composition(FrameComposition.FIRST_FRAME)
                                .framePlan(new FrameSequence(List.of(2, 0, 1)))
                                .build(),
                        new WaitRetraces(10),
                        ShowStill.instantCut(CutsceneStillAsset.INTRO_ATTACK),
                        PlayAnimation.builder(CutsceneAnimAsset.intro(16))
                                .frameDelayMillis(50)
                                .effect(AnimEffect.INITIAL_SHAKE)
                                .framePlan(new CountLimit(4))
                                .build(),
                        ShowStill.instantCut(CutsceneStillAsset.INTRO_PAL22),
                        PlayAnimation.builder(CutsceneAnimAsset.intro(19))
                                .frameDelayMillis(50)
                                .effect(AnimEffect.TUNNEL_WHITE_END)
                                .framePlan(new CountLimit(52))
                                .build(),
                        new PaletteFade(PaletteTransitionKind.TO_BLACK, 1, PaletteSpan.ALL, CueTrigger.IMMEDIATE)));
        var intro = new CutsceneChapter("INTRO1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1, List.of());
        var timeline = new OpeningTimeline(credits, List.of(intro));

        var audio = new FakeAudioPort();
        var display = new FakeDisplayPort();
        var controller = ClassicOpeningCutscene.forTesting(
                timeline, new SyntheticAssets(52), syntheticOverlay(), audio, display);
        controller.start(emptyMediaSet());

        // Immediately frame 0 of ANIM11 is shown.
        assertThat(display.mode13Canvas().pixelAt(0, 0)).isEqualTo(1);
        controller.update(0.051); // seq[0] = 2 -> pixel 3
        assertThat(display.mode13Canvas().pixelAt(0, 0)).isEqualTo(3);
        controller.update(0.051); // seq[1] = 0 -> pixel 1
        assertThat(display.mode13Canvas().pixelAt(0, 0)).isEqualTo(1);
        controller.update(0.051); // seq[2] = 1 -> pixel 2 (WaitRetraces holds it on canvas)
        assertThat(display.mode13Canvas().pixelAt(0, 0)).isEqualTo(2);

        // Advance past WaitRetraces(10) into BASE.PIC and ANIM16 INITIAL_SHAKE on upcoming frames 1..3.
        for (int i = 0; i < 6; i++) {
            controller.update(0.025);
        }
        var refRng = new SplittableRandom(SHAKE_SEED);
        int dx = refRng.nextInt(3);
        int dy = refRng.nextInt(3);
        assertThat(display.mode13Canvas().pixelAt(1, 1)).isEqualTo(SyntheticAssets.basePixelAt(dx, dy));

        // Advance through ANIM16 (4 frames * 50ms) into ANIM19 and observe 20% and 40% white steps using PAL22 (25).
        boolean sawTwenty = false;
        boolean sawForty = false;
        int baseVal = 25; // distinct PAL22 slot 0 six-bit value (BASE.PIC uses 10)
        int expected20 = Math.toIntExact(Math.round(baseVal + ((63 - baseVal) * 0.2)));
        int expected40 = Math.toIntExact(Math.round(baseVal + ((63 - baseVal) * 0.4)));
        for (int i = 0; i < 120 && controller.isActive(); i++) {
            controller.update(0.025);
            int s0 = display.dac().sixBitChannel(0, 0);
            if (s0 == expected20) {
                sawTwenty = true;
            }
            if (s0 == expected40) {
                sawForty = true;
            }
        }
        assertThat(sawTwenty).isTrue();
        assertThat(sawForty).isTrue();
    }

    @Test
    @DisplayName("ShowStill.presentDeferredPalette commits the staged palette for a following WHITE_TO_PALETTE fade")
    void presentDeferredPaletteCommitsTargetPaletteBeforeFollowingFade() {
        var credits = new CutsceneChapter(
                "CREDITS",
                VideoMode.MODE_13H,
                CutsceneMusicAsset.CREDITS_STEAL2,
                List.of(
                        ShowStill.instantCut(CutsceneStillAsset.INTRO_ATTACK),
                        ShowStill.presentDeferredPalette(CutsceneStillAsset.INTRO_LEADER),
                        new PaletteFade(
                                PaletteTransitionKind.WHITE_TO_PALETTE, 5, PaletteSpan.ALL, CueTrigger.IMMEDIATE),
                        new WaitRetraces(20)));
        var intro = new CutsceneChapter("INTRO1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1, List.of());
        var timeline = new OpeningTimeline(credits, List.of(intro));

        var customAssets = new CutsceneAssetSource() {
            @Override
            public IndexedPicture readIndexedPicture(PictureAsset asset) {
                String canonicalPath = asset.canonicalRelativePath();
                int pal0 = asset.equals(CutsceneStillAsset.INTRO_LEADER) ? 42 : 10;
                int px = asset.equals(CutsceneStillAsset.INTRO_LEADER) ? 77 : 11;
                byte[] pixels = new byte[IndexedCanvas.PIXEL_COUNT];
                Arrays.fill(pixels, (byte) px);
                byte[] pal = new byte[IndexedPicture.PALETTE_BYTES];
                pal[0] = (byte) (pal0 << 2);
                return new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, pixels, pal, canonicalPath);
            }

            @Override
            public byte[] readCutscenePalette(PictureAsset asset) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<IndexedPicture> decodeAnimFrames(AnimAsset asset, boolean firstFrameComposition) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<IndexedPicture> decodeAnimFramesRange(
                    AnimAsset asset, int startFrameInclusive, int endFrameExclusive, boolean accumulateBeforeStart) {
                throw new UnsupportedOperationException();
            }
        };

        var audio = new FakeAudioPort();
        var display = new FakeDisplayPort();
        var controller = ClassicOpeningCutscene.forTesting(timeline, customAssets, syntheticOverlay(), audio, display);
        controller.start(emptyMediaSet());

        assertThat(display.mode13Canvas().pixelAt(0, 0)).isEqualTo(77);
        assertThat(display.dac().sixBitChannel(0, 0)).isEqualTo(63);
        controller.update(0.080);
        assertThat(display.dac().sixBitChannel(0, 0)).isEqualTo(42);
    }

    @Test
    @DisplayName(
            "Playback engine executes ScrollStill, 168-frame PlayFlyby, CameraShake, WhitenessRamp, ShowStill variants, FrameRange anim options, zero-retrace TO_BLACK, ended-track cues, stop, and invalid jumps")
    void coversRemainingTimelineEventsAndFailurePaths() {
        var credits = new CutsceneChapter(
                "CREDITS",
                VideoMode.MODE_12H,
                CutsceneMusicAsset.CREDITS_STEAL2,
                List.of(
                        ShowStill.solidFill(9),
                        ShowStill.stageOnly(CutsceneStillAsset.INTRO_ATTACK, CueTrigger.IMMEDIATE),
                        ShowStill.fadeIn(CutsceneStillAsset.INTRO_LEADER, CueTrigger.IMMEDIATE, 2, 2),
                        new TimelineEvent.ScrollStill(CueTrigger.IMMEDIATE, CutsceneStillAsset.INTRO_GABOR),
                        new TimelineEvent.PlayFlyby(CueTrigger.IMMEDIATE),
                        new TimelineEvent.CameraShake(3, 1, 2),
                        new TimelineEvent.WhitenessRamp(2, 0, 5),
                        PlayAnimation.builder(CutsceneAnimAsset.credits(4))
                                .palette(CutsceneStillAsset.CREDITS_PAL4)
                                .frameDelayRetraces(2)
                                .framePlan(new TimelineEvent.PlayAnimation.FramePlan.FrameRange(2, 5, true))
                                .preDelayRetraces(1)
                                .switchToMode13OnReveal()
                                .build(),
                        PlayAnimation.builder(CutsceneAnimAsset.intro(3))
                                .palette(CutsceneStillAsset.INTRO_PAL3)
                                .frameDelayMillis(50)
                                .framePlan(new CountLimit(2))
                                .fadeInCountsTowardsFirstFrame()
                                .build(),
                        new PaletteFade(PaletteTransitionKind.TO_BLACK, 2, PaletteSpan.ALL, CueTrigger.at(2, 1)),
                        new PaletteFade(PaletteTransitionKind.TO_BLACK, 0, PaletteSpan.ALL, CueTrigger.at(3, 1)),
                        new Wait(CueTrigger.at(5, 1))));
        var intro = new CutsceneChapter(
                "INTRO1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1, List.of(new WaitRetraces(10)));
        var timeline = new OpeningTimeline(credits, List.of(intro));

        var audio = new FakeAudioPort();
        var display = new FakeDisplayPort();
        var controller = ClassicOpeningCutscene.forTesting(
                timeline, new SyntheticAssets(20), syntheticOverlay(), audio, display);
        // jumpToChapter before start throws IllegalStateException.
        assertThatThrownBy(() -> controller.jumpToChapterForTesting("INTRO1"))
                .isInstanceOf(IllegalStateException.class);

        controller.start(emptyMediaSet());
        assertThatThrownBy(() -> controller.jumpToChapterForTesting("NO_SUCH_CHAPTER"))
                .isInstanceOf(IllegalArgumentException.class);

        // Run through ScrollStill (~2.85s), 168-frame Flyby (~2.35s), Shake, WhitenessRamp, FrameRange, and
        // fadeInCountsTowardsFirstFrame (~0.45s).
        for (int i = 0; i < 120 && controller.isActive(); i++) {
            controller.update(0.050);
        }
        assertThat(controller.isMode12()).isFalse();
        assertThat(controller.isInIntroPhaseForTesting()).isFalse();
        // 2-retrace TO_BLACK waits for (2, 1); zero-retrace TO_BLACK also waits for (3, 1) and blacks out consistently.
        audio.position = new CutsceneAudioPort.MusicCuePosition(2, 1, false);
        controller.update(0.050); // releases WaitCueOp(2, 1) and enters 2-retrace TO_BLACK
        controller.update(0.050); // completes 2-retrace TO_BLACK (~0.0285s) and waits on WaitCueOp(3, 1)
        assertThat(display.dac().sixBitChannel(0, 0)).isZero();
        audio.position = new CutsceneAudioPort.MusicCuePosition(3, 1, false);
        controller.update(0.050); // releases WaitCueOp(3, 1) and applies zero-retrace TO_BLACK + blackoutSpan
        assertThat(display.dac().sixBitChannel(0, 0)).isZero();
        // Track end satisfies Wait(at(5, 1)) and crosses to INTRO1.
        audio.position = new CutsceneAudioPort.MusicCuePosition(3, 1, true);
        controller.update(0.050);
        controller.update(0.050);
        assertThat(controller.isInIntroPhaseForTesting()).isTrue();

        controller.stop();
        assertThat(controller.isActive()).isFalse();
        assertThat(display.dac().sixBitChannel(0, 0)).isZero();
    }

    @Test
    @DisplayName(
            "ClassicCutsceneVisualBackend enforces prepareForPlayback, validates slideId format, and tolerates out-of-sequence direct calls")
    void classicBackendGuardsPrepareSlideIdAndOutOfSequenceCalls() {
        var display = new FakeDisplayPort();
        var classic = ClassicCutsceneVisualBackend.builder(new MediaRoleRepository(), display)
                .build();
        assertThatThrownBy(() -> classic.stageStill(CutsceneStillAsset.INTRO_ATTACK))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> classic.stageSlide(ShowMode12Slide.introSlide(
                        "1", CueTrigger.IMMEDIATE, 0, CueTrigger.IMMEDIATE, RevealEffect.INSTANT_CUT)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ShowMode12Slide.stripAssets("MISSING_SLASH", ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShowMode12Slide.stripAssets("", "1X")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShowMode12Slide.stripAssets("INTROP", ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShowMode12Slide.stripAssets(" ", "1X")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShowMode12Slide.stripAssets("INTROP", " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ShowMode12Slide(
                        "MISSING_SLASH", "1X", CueTrigger.IMMEDIATE, 0, CueTrigger.IMMEDIATE, RevealEffect.INSTANT_CUT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> classic.stageScroll(CutsceneStillAsset.INTRO_LEADER))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() ->
                        classic.stageFlyby(TimelineEvent.PlayFlyby.PLANET_ASSET, TimelineEvent.PlayFlyby.SHIP_ASSET))
                .isInstanceOf(IllegalStateException.class);
        classic.updatePaletteFade(PaletteTransitionKind.FROM_BLACK, PaletteSpan.ALL, 0.5, 1.0);
        classic.applySkipFadeout(0.5);
        classic.renderScroll(0.5);
        classic.commitScroll();
        classic.renderFlyby(0, 0.0);
        classic.presentAnimationFrame(0);
        classic.revealAnimationStart(true, false);
        classic.render("hidden", 320, 200, new SkipOverlayState(SkipPromptKind.SKIP_CREDITS, 0.0, false, false, 0, 0));
        assertThat(display.mode13Presents).isEqualTo(1);
        assertThat(display.lastBlenderPresent).isFalse();
    }

    private static AdmittedMediaSet emptyMediaSet() {
        return new AdmittedMediaSet("test", 1, "test", Path.of("."), Map.of(), 1);
    }

    private static OpeningIntroOverlay syntheticOverlay() {
        var charset = new CharsetGlyphSheet(
                false, new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT], "cs");
        var icon = new IndexedPicture(320, 200, new byte[IndexedCanvas.PIXEL_COUNT], new byte[768], "ic");
        return new OpeningIntroOverlay(charset, icon);
    }

    private static final class FakeAudioPort implements CutsceneAudioPort {
        final List<String> playedChapters = new ArrayList<>();
        final List<String> playedTracks = new ArrayList<>();
        int stopCount;
        float lastFadeGain = 1.0f;
        MusicCuePosition position = new MusicCuePosition(1, 1, false);

        @Override
        public void playTrack(String chapterId, ModuleMusicAsset track) {
            playedChapters.add(chapterId);
            playedTracks.add(track.canonicalRelativePath());
            lastFadeGain = 1.0f;
        }

        @Override
        public void stopTrack() {
            stopCount++;
            lastFadeGain = 1.0f;
        }

        @Override
        public void advanceClock(double deltaSeconds) {}

        @Override
        public void setFadeGain(float gain) {
            lastFadeGain = gain;
        }

        @Override
        public MusicCuePosition musicPosition() {
            return position;
        }
    }

    private static final class FakeDisplayPort implements ClassicCutsceneDisplayPort {
        final IndexedCanvas canvas = new IndexedCanvas();
        final VgaDac dac = new VgaDac();
        int mode13Presents;
        boolean lastBlenderPresent;
        int mode12Presents;
        Mode12Canvas lastMode12Canvas;

        @Override
        public IndexedCanvas mode13Canvas() {
            return canvas;
        }

        @Override
        public VgaDac dac() {
            return dac;
        }

        @Override
        public SceneViewport activeLogicalViewport(
                int sceneWidth,
                int sceneHeight,
                int logicalWidth,
                int logicalHeight,
                int framebufferWidth,
                int framebufferHeight) {
            return new SceneViewport(sceneWidth, sceneHeight, Math.max(1, logicalWidth), Math.max(1, logicalHeight));
        }

        @Override
        public void presentMode13(String sceneKey, int framebufferWidth, int framebufferHeight) {
            mode13Presents++;
            lastBlenderPresent = false;
        }

        @Override
        public void presentMode13(
                String sceneKey, int framebufferWidth, int framebufferHeight, RgbaOverlayBlender overlay) {
            mode13Presents++;
            lastBlenderPresent = true;
        }

        @Override
        public void presentMode12(
                String sceneKey, Mode12Canvas mode12Canvas, int framebufferWidth, int framebufferHeight) {
            mode12Presents++;
            lastMode12Canvas = mode12Canvas;
        }

        @Override
        public void presentMode12(
                String sceneKey,
                Mode12Canvas mode12Canvas,
                int framebufferWidth,
                int framebufferHeight,
                RgbaOverlayBlender overlay) {
            mode12Presents++;
            lastMode12Canvas = mode12Canvas;
        }
    }

    private static final class SyntheticAssets implements CutsceneAssetSource {
        private final int animFrames;

        SyntheticAssets(int animFrames) {
            this.animFrames = animFrames;
        }

        static int basePixelAt(int x, int y) {
            return ((x + (y * 5)) % 200) + 1;
        }

        @Override
        public IndexedPicture readIndexedPicture(PictureAsset asset) {
            String canonicalPath = asset.canonicalRelativePath();
            if (canonicalPath.startsWith("INTROP/")) {
                byte[] pixels = new byte[640 * 100];
                Arrays.fill(pixels, (byte) 1);
                byte[] pal = new byte[768];
                pal[0] = (byte) (10 << 2);
                return new IndexedPicture(640, 100, pixels, pal, canonicalPath);
            }
            byte[] pixels = new byte[IndexedCanvas.PIXEL_COUNT];
            for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
                for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                    pixels[(y * IndexedCanvas.WIDTH) + x] = (byte) basePixelAt(x, y);
                }
            }
            byte[] pal = new byte[768];
            int pal0 = asset.equals(CutsceneStillAsset.INTRO_PAL22) ? 25 : 10;
            pal[0] = (byte) (pal0 << 2);
            return new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, pixels, pal, canonicalPath);
        }

        @Override
        public byte[] readCutscenePalette(PictureAsset asset) {
            byte[] pal = new byte[768];
            pal[0] = 10;
            return pal;
        }

        @Override
        public List<IndexedPicture> decodeAnimFrames(AnimAsset asset, boolean firstFrameComposition) {
            String canonicalPath = asset.canonicalRelativePath();
            var list = new ArrayList<IndexedPicture>(animFrames);
            for (int i = 0; i < animFrames; i++) {
                byte[] pixels = new byte[IndexedCanvas.PIXEL_COUNT];
                Arrays.fill(pixels, (byte) ((i % 200) + 1));
                list.add(new IndexedPicture(
                        IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, pixels, new byte[768], canonicalPath + i));
            }
            return list;
        }

        @Override
        public List<IndexedPicture> decodeAnimFramesRange(
                AnimAsset asset, int startFrameInclusive, int endFrameExclusive, boolean accumulateBeforeStart) {
            List<IndexedPicture> all = decodeAnimFrames(asset, false);
            return all.subList(startFrameInclusive, Math.min(endFrameExclusive, all.size()));
        }
    }
}
