package org.openreunion.desktop.cutscene;

import java.util.ArrayList;
import java.util.List;
import org.openreunion.desktop.cutscene.TimelineEvent.CameraShake;
import org.openreunion.desktop.cutscene.TimelineEvent.PaletteFade;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.AnimEffect;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FrameComposition;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.CountLimit;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.FrameRange;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.FrameSequence;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayFlyby;
import org.openreunion.desktop.cutscene.TimelineEvent.ScrollStill;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowMode12Slide;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowStill;
import org.openreunion.desktop.cutscene.TimelineEvent.SwitchVideoMode;
import org.openreunion.desktop.cutscene.TimelineEvent.Wait;
import org.openreunion.desktop.cutscene.TimelineEvent.WaitRetraces;
import org.openreunion.desktop.cutscene.TimelineEvent.WhitenessRamp;
import org.openreunion.media.asset.CutsceneAnimAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.asset.CutsceneStillAsset;

/**
 * Declares the standard opening cutscene sequence: {@code CREDITS} followed by the 11 {@code INTRO} chapters.
 *
 * <p>All musical cues use natural 1-based {@code (order, row)} ordering, and frame sequences use immutable 0-based
 * frame indices.
 */
final class OpeningSequenceCatalogue {
    private static final List<Integer> ATTACK_MONITOR_SEQUENCE = List.of(
            1, 2, 1, 2, 1, 2, 1, 3, 0, 3, 0, 0, 2, 2, 1, 0, 3, 4, 2, 3, 4, 5, 6, 7, 8, 9, 1, 5, 8, 1, 3, 2, 8, 9);

    private static final OpeningTimeline STANDARD = build();

    private OpeningSequenceCatalogue() {}

    static OpeningTimeline buildStandardTimeline() {
        return STANDARD;
    }

    private static OpeningTimeline build() {
        return new OpeningTimeline(
                creditsChapter(),
                List.of(
                        intro1Chapter(),
                        intro2Chapter(),
                        intro3Chapter(),
                        intro4Chapter(),
                        rebelChapter(),
                        base1Chapter(),
                        base2Chapter(),
                        tunnelChapter(),
                        intro5Chapter(),
                        intro6Chapter(),
                        intro7Chapter()));
    }

    private static CutsceneChapter creditsChapter() {
        var events = new ArrayList<TimelineEvent>();
        events.add(PlayAnimation.builder(CutsceneAnimAsset.credits(3))
                .palette(CutsceneStillAsset.CREDITS_PAL3)
                .at(1, 1)
                .frameDelayRetraces(3)
                .framePlan(new FrameRange(30, 165, false))
                .build());
        events.add(new Wait(CueTrigger.at(2, 32)));
        events.add(new PaletteFade(PaletteTransitionKind.TO_BLACK, 5, PaletteSpan.NON_ZERO, CueTrigger.IMMEDIATE));
        events.add(ShowStill.presentDeferredPalette(CutsceneStillAsset.CREDITS_PRESENTS));
        events.add(new PaletteFade(
                PaletteTransitionKind.WHITE_TO_PALETTE, 20, PaletteSpan.NON_ZERO, CueTrigger.IMMEDIATE));
        events.add(ShowStill.fadeIn(CutsceneStillAsset.CREDITS_GAMEBY, CueTrigger.at(3, 1), 5, 70));

        events.add(ShowMode12Slide.creditsSlide(
                CueTrigger.at(3, 43), 5, CueTrigger.at(4, 1), RevealEffect.fadeFromBlack(70)));
        events.add(PlayAnimation.builder(CutsceneAnimAsset.credits(4))
                .palette(CutsceneStillAsset.CREDITS_PAL4)
                .at(4, 52)
                .frameDelayRetraces(3)
                .framePlan(new FrameRange(0, 41, true))
                .switchToMode13OnReveal()
                .build());
        events.add(new Wait(CueTrigger.at(5, 1)));
        events.add(new PaletteFade(PaletteTransitionKind.TO_HALF_WHITE, 4, PaletteSpan.ALL, CueTrigger.IMMEDIATE));
        events.add(ShowStill.presentDeferredPalette(CutsceneStillAsset.CREDITS_REUNION));
        events.add(new PaletteFade(PaletteTransitionKind.WHITE_TO_PALETTE, 10, PaletteSpan.ALL, CueTrigger.IMMEDIATE));

        events.add(ShowStill.fadeIn(CutsceneStillAsset.CREDITS_PAL10, CueTrigger.at(8, 1), 195, 70));
        List<MusicCue> rollingCreditsCues = List.of(
                new MusicCue(9, 22),
                new MusicCue(9, 53),
                new MusicCue(10, 23),
                new MusicCue(10, 54),
                new MusicCue(11, 22),
                new MusicCue(11, 54),
                new MusicCue(12, 22),
                new MusicCue(12, 55),
                new MusicCue(13, 23),
                new MusicCue(13, 55),
                new MusicCue(14, 23),
                new MusicCue(14, 55),
                new MusicCue(15, 56),
                new MusicCue(16, 28),
                new MusicCue(16, 58),
                new MusicCue(17, 23),
                new MusicCue(17, 55),
                new MusicCue(18, 23));
        for (int i = 0; i < rollingCreditsCues.size(); i++) {
            MusicCue cue = rollingCreditsCues.get(i);
            events.add(PlayAnimation.builder(CutsceneAnimAsset.credits(10 + i))
                    .at(cue.order(), cue.row())
                    .frameDelayRetraces(3)
                    .framePlan(new FrameRange(0, 30, true))
                    .build());
        }

        events.add(new Wait(CueTrigger.at(20, 1)));
        events.add(new PaletteFade(PaletteTransitionKind.TO_WHITE, 5, PaletteSpan.ALL, CueTrigger.IMMEDIATE));
        events.add(ShowStill.presentDeferredPalette(CutsceneStillAsset.CREDITS_PAL10));
        events.add(
                new PaletteFade(PaletteTransitionKind.HALF_WHITE_TO_PALETTE, 5, PaletteSpan.ALL, CueTrigger.IMMEDIATE));
        events.add(new Wait(CueTrigger.at(37, 63)));
        events.add(new PaletteFade(PaletteTransitionKind.TO_BLACK, 35, PaletteSpan.ALL, CueTrigger.IMMEDIATE));
        return new CutsceneChapter("CREDITS", VideoMode.MODE_13H, CutsceneMusicAsset.CREDITS_STEAL2, events);
    }

    private static CutsceneChapter intro1Chapter() {
        List<TimelineEvent> events = List.of(
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL20, CueTrigger.at(1, 1), 5, 70),
                PlayAnimation.builder(CutsceneAnimAsset.intro(20))
                        .at(1, 15)
                        .frameDelayMillis(84)
                        .framePlan(new CountLimit(29))
                        .build(),
                PlayAnimation.builder(CutsceneAnimAsset.intro(21))
                        .at(2, 3)
                        .frameDelayMillis(84)
                        .framePlan(new CountLimit(42))
                        .build(),
                new PaletteFade(PaletteTransitionKind.TO_BLACK, 30, PaletteSpan.ALL, CueTrigger.at(2, 16)),
                new SwitchVideoMode(VideoMode.MODE_12H),
                ShowMode12Slide.introSlide(
                        "1", CueTrigger.at(1, 1), 10, CueTrigger.at(2, 30), RevealEffect.fadeFromBlack(100)),
                ShowMode12Slide.introSlide(
                        "2", CueTrigger.at(3, 8), 70, CueTrigger.at(3, 54), RevealEffect.fadeFromBlack(100)),
                ShowMode12Slide.introSlide(
                        "3", CueTrigger.at(4, 25), 70, CueTrigger.at(4, 36), RevealEffect.fadeFromBlack(100)),
                ShowMode12Slide.introSlide(
                        "4", CueTrigger.at(6, 2), 140, CueTrigger.at(6, 56), RevealEffect.fadeFromBlack(100)),
                new Wait(CueTrigger.at(7, 48)));
        return new CutsceneChapter("INTRO1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1, events);
    }

    private static CutsceneChapter intro2Chapter() {
        List<TimelineEvent> events = List.of(
                ShowMode12Slide.introSlide(
                        "5", CueTrigger.IMMEDIATE, 30, CueTrigger.at(2, 1), RevealEffect.fadeFromBlack(100)),
                ShowMode12Slide.introSlide(
                        "6", CueTrigger.at(3, 15), 70, CueTrigger.at(3, 32), RevealEffect.fadeFromBlack(100)),
                new Wait(CueTrigger.at(5, 32)));
        return new CutsceneChapter("INTRO2", VideoMode.MODE_12H, CutsceneMusicAsset.INTRO_2, events);
    }

    private static CutsceneChapter intro3Chapter() {
        List<TimelineEvent> events = List.of(
                ShowMode12Slide.introSlide(
                        "7", CueTrigger.IMMEDIATE, 30, CueTrigger.at(1, 18), RevealEffect.fadeFromBlack(300)),
                ShowMode12Slide.introSlide(
                        "8", CueTrigger.at(2, 40), 70, CueTrigger.at(3, 1), RevealEffect.fadeFromBlack(5)),
                ShowMode12Slide.introSlide(
                        "9", CueTrigger.at(3, 50), 70, CueTrigger.at(4, 1), RevealEffect.fadeFromBlack(5)),
                ShowMode12Slide.introSlide(
                        "10", CueTrigger.at(4, 50), 70, CueTrigger.at(5, 1), RevealEffect.fadeFromBlack(5)),
                ShowMode12Slide.introSlide(
                        "10_2", CueTrigger.at(5, 20), 70, CueTrigger.at(5, 32), RevealEffect.fadeFromBlack(100)),
                ShowMode12Slide.introSlide(
                        "11", CueTrigger.at(5, 45), 70, CueTrigger.at(5, 58), RevealEffect.fadeFromBlack(100)),
                new Wait(CueTrigger.at(7, 14)));
        return new CutsceneChapter("INTRO3", VideoMode.MODE_12H, CutsceneMusicAsset.INTRO_3, events);
    }

    private static CutsceneChapter intro4Chapter() {
        List<TimelineEvent> events = List.of(
                ShowMode12Slide.introSlide(
                        "12", CueTrigger.IMMEDIATE, 30, CueTrigger.at(2, 1), RevealEffect.fadeFromBlack(20)),
                ShowMode12Slide.introSlide(
                        "13", CueTrigger.at(3, 16), 70, CueTrigger.at(4, 1), RevealEffect.fadeFromBlack(100)),
                ShowMode12Slide.introSlide(
                        "14", CueTrigger.at(5, 40), 70, CueTrigger.at(6, 1), RevealEffect.fadeFromBlack(100)),
                ShowMode12Slide.introSlide(
                        "15", CueTrigger.at(7, 12), 70, CueTrigger.at(8, 1), RevealEffect.FLASH_REVEAL),
                new PaletteFade(PaletteTransitionKind.TO_BLACK, 70, PaletteSpan.ALL, CueTrigger.at(8, 40)),
                new Wait(CueTrigger.at(8, 60)));
        return new CutsceneChapter("INTRO4", VideoMode.MODE_12H, CutsceneMusicAsset.INTRO_4, events);
    }

    private static CutsceneChapter rebelChapter() {
        List<TimelineEvent> events = List.of(
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_STARS, CueTrigger.at(1, 1), 5, 5),
                new PlayFlyby(CueTrigger.at(1, 6)),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL12, CueTrigger.at(2, 64), 5, 5),
                PlayAnimation.builder(CutsceneAnimAsset.intro(12))
                        .at(3, 16)
                        .frameDelayMillis(155)
                        .framePlan(new CountLimit(102))
                        .preDelayRetraces(18)
                        .build(),
                PlayAnimation.builder(CutsceneAnimAsset.intro(13))
                        .at(4, 56)
                        .frameDelayMillis(41)
                        .framePlan(new CountLimit(187))
                        .build(),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_BASE, CueTrigger.at(6, 24), 5, 5),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL15, CueTrigger.at(6, 46), 99, 40),
                PlayAnimation.builder(CutsceneAnimAsset.intro(15))
                        .at(8, 8)
                        .frameDelayMillis(42)
                        .framePlan(new CountLimit(120))
                        .build(),
                PlayAnimation.builder(CutsceneAnimAsset.intro(14))
                        .at(9, 5)
                        .frameDelayMillis(50)
                        .framePlan(new CountLimit(91))
                        .build(),
                new Wait(CueTrigger.at(10, 6)),
                new PaletteFade(PaletteTransitionKind.TO_BLACK, 180, PaletteSpan.ALL, CueTrigger.IMMEDIATE));
        return new CutsceneChapter("REBEL", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_REBEL, events);
    }

    private static CutsceneChapter base1Chapter() {
        List<TimelineEvent> events = List.of(
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_BASE0, CueTrigger.at(1, 10), 5, 255),
                new ScrollStill(CueTrigger.at(1, 32), CutsceneStillAsset.INTRO_BASE),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL1, CueTrigger.at(2, 1), 5, 5),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_BASE, CueTrigger.at(3, 1), 5, 5),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL11X, CueTrigger.at(3, 10), 5, 5),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL1, CueTrigger.at(4, 1), 5, 5),
                PlayAnimation.builder(CutsceneAnimAsset.intro(1))
                        .at(4, 55)
                        .frameDelayMillis(42)
                        .framePlan(new CountLimit(6))
                        .build(),
                PlayAnimation.builder(CutsceneAnimAsset.intro(1))
                        .at(4, 63)
                        .frameDelayMillis(42)
                        .framePlan(new CountLimit(6))
                        .build(),
                ShowStill.stageOnly(CutsceneStillAsset.INTRO_PAL1, CueTrigger.at(5, 1)),
                new CameraShake(3, 1, 15),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_BASE, CueTrigger.at(5, 12), 5, 5),
                new Wait(CueTrigger.at(5, 20)),
                new PaletteFade(PaletteTransitionKind.TO_WHITE, 2, PaletteSpan.ALL, CueTrigger.IMMEDIATE),
                new PaletteFade(PaletteTransitionKind.HALF_WHITE_TO_PALETTE, 2, PaletteSpan.ALL, CueTrigger.IMMEDIATE),
                new Wait(CueTrigger.at(5, 24)),
                new PaletteFade(PaletteTransitionKind.TO_WHITE, 2, PaletteSpan.ALL, CueTrigger.IMMEDIATE),
                new PaletteFade(PaletteTransitionKind.HALF_WHITE_TO_PALETTE, 2, PaletteSpan.ALL, CueTrigger.IMMEDIATE),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_FOLYOSO, CueTrigger.at(5, 40), 5, 5),
                new Wait(CueTrigger.at(5, 41)),
                new CameraShake(3, 1, 20),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_BASE, CueTrigger.at(6, 1), 5, 5),
                PlayAnimation.builder(CutsceneAnimAsset.intro(3))
                        .palette(CutsceneStillAsset.INTRO_PAL3)
                        .at(7, 1)
                        .frameDelayMillis(84)
                        .framePlan(new CountLimit(26))
                        .fadeInCountsTowardsFirstFrame()
                        .build(),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_MUSZER, CueTrigger.at(7, 32), 5, 5),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_BASE, CueTrigger.at(8, 1), 5, 5),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_TRACE, CueTrigger.at(9, 1), 5, 5),
                PlayAnimation.builder(CutsceneAnimAsset.intro(4))
                        .palette(CutsceneStillAsset.INTRO_PAL4)
                        .at(9, 10)
                        .frameDelayMillis(70)
                        .framePlan(new CountLimit(42))
                        .fadeInCountsTowardsFirstFrame()
                        .build(),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL5, CueTrigger.at(10, 10), 5, 5),
                PlayAnimation.builder(CutsceneAnimAsset.intro(5))
                        .at(10, 30)
                        .frameDelayMillis(64)
                        .framePlan(new CountLimit(16))
                        .build(),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_BASE, CueTrigger.at(11, 1), 5, 5),
                PlayAnimation.builder(CutsceneAnimAsset.intro(6))
                        .palette(CutsceneStillAsset.INTRO_PAL6)
                        .at(12, 5)
                        .frameDelayMillis(70)
                        .framePlan(new CountLimit(51))
                        .fadeInCountsTowardsFirstFrame()
                        .build(),
                PlayAnimation.builder(CutsceneAnimAsset.intro(7))
                        .palette(CutsceneStillAsset.INTRO_PAL7)
                        .at(13, 1)
                        .frameDelayMillis(74)
                        .framePlan(new CountLimit(31))
                        .composition(FrameComposition.FIRST_FRAME)
                        .fadeInCountsTowardsFirstFrame()
                        .build(),
                PlayAnimation.builder(CutsceneAnimAsset.intro(8))
                        .palette(CutsceneStillAsset.INTRO_PAL8)
                        .at(13, 36)
                        .frameDelayMillis(70)
                        .framePlan(new CountLimit(28))
                        .fadeInCountsTowardsFirstFrame()
                        .build(),
                new PaletteFade(PaletteTransitionKind.TO_HALF_WHITE, 10, PaletteSpan.ALL, CueTrigger.IMMEDIATE),
                new PaletteFade(PaletteTransitionKind.WHITE_TO_PALETTE, 70, PaletteSpan.ALL, CueTrigger.IMMEDIATE),
                new Wait(CueTrigger.at(14, 38)));
        return new CutsceneChapter("BASE1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_BASE1, events);
    }

    private static CutsceneChapter base2Chapter() {
        List<TimelineEvent> events = List.of(
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL11, CueTrigger.at(2, 32), 5, 5),
                new Wait(CueTrigger.at(2, 54)),
                new CameraShake(3, 1, 15),
                new Wait(CueTrigger.at(3, 22)),
                new CameraShake(3, 1, 15),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL10, CueTrigger.at(4, 1), 5, 5),
                PlayAnimation.builder(CutsceneAnimAsset.intro(10))
                        .at(4, 39)
                        .frameDelayMillis(42)
                        .framePlan(new CountLimit(5))
                        .build(),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL11, CueTrigger.at(5, 1), 5, 5),
                new Wait(CueTrigger.at(5, 22)),
                new CameraShake(3, 1, 15),
                PlayAnimation.builder(CutsceneAnimAsset.intro(11))
                        .at(6, 28)
                        .frameDelayMillis(120)
                        .composition(FrameComposition.FIRST_FRAME)
                        .framePlan(new FrameSequence(ATTACK_MONITOR_SEQUENCE))
                        .build(),
                ShowStill.instantCut(CutsceneStillAsset.INTRO_MON1),
                new WaitRetraces(40),
                ShowStill.instantCut(CutsceneStillAsset.INTRO_MON2),
                new WaitRetraces(40),
                ShowStill.instantCut(CutsceneStillAsset.INTRO_MON3),
                // ANIM11 + MON1 + MON2 reach 39.30 s (past BASE2.MOD (7, 6) at 39.12 s), so hold MON3.PIC for 40
                // retraces (0.57 s, matching MON1/MON2) during BASE2.MOD's silent tail before entering TUNNEL.
                new WaitRetraces(40),
                new Wait(CueTrigger.at(7, 6)));
        return new CutsceneChapter("BASE2", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_BASE2, events);
    }

    private static CutsceneChapter tunnelChapter() {
        List<TimelineEvent> events = List.of(
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL16, CueTrigger.at(1, 1), 5, 70),
                PlayAnimation.builder(CutsceneAnimAsset.intro(16))
                        .at(3, 1)
                        .frameDelayMillis(42)
                        .framePlan(new CountLimit(18))
                        .effect(AnimEffect.INITIAL_SHAKE)
                        .build(),
                PlayAnimation.builder(CutsceneAnimAsset.intro(23))
                        .at(4, 4)
                        .frameDelayMillis(42)
                        .framePlan(new CountLimit(47))
                        .build(),
                PlayAnimation.builder(CutsceneAnimAsset.intro(24))
                        .at(4, 4)
                        .frameDelayMillis(42)
                        .framePlan(new CountLimit(75))
                        .build(),
                PlayAnimation.builder(CutsceneAnimAsset.intro(18))
                        .at(5, 2)
                        .frameDelayMillis(42)
                        .framePlan(new CountLimit(85))
                        .build(),
                PlayAnimation.builder(CutsceneAnimAsset.intro(19))
                        .at(5, 45)
                        .frameDelayMillis(42)
                        .framePlan(new CountLimit(52))
                        .effect(AnimEffect.TUNNEL_WHITE_END)
                        .build(),
                new WhitenessRamp(2, 0, 5),
                ShowStill.presentDeferredPalette(CutsceneStillAsset.INTRO_ATTACK),
                new Wait(CueTrigger.at(6, 20)),
                new PaletteFade(PaletteTransitionKind.WHITE_TO_PALETTE, 100, PaletteSpan.ALL, CueTrigger.IMMEDIATE),
                new Wait(CueTrigger.at(6, 64)),
                new PaletteFade(PaletteTransitionKind.TO_BLACK, 100, PaletteSpan.ALL, CueTrigger.IMMEDIATE));
        return new CutsceneChapter("TUNNEL", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_TUNNEL, events);
    }

    private static CutsceneChapter intro5Chapter() {
        List<TimelineEvent> events = List.of(
                ShowMode12Slide.introSlide(
                        "16", CueTrigger.IMMEDIATE, 0, CueTrigger.at(1, 32), RevealEffect.fadeFromBlack(100)),
                // Sync 17X visual & caption with S19 narration (order 4 row 22 = 27.70 s) while preserving the
                // white asteroid-impact flash on the musical drop at order 6 row 1 (35.20 s).
                ShowMode12Slide.introSlide(
                        "17", CueTrigger.at(4, 1), 70, CueTrigger.at(4, 15), RevealEffect.fadeFromBlack(50)),
                new Wait(CueTrigger.at(6, 1)),
                new PaletteFade(PaletteTransitionKind.TO_HALF_WHITE, 5, PaletteSpan.ALL, CueTrigger.IMMEDIATE),
                new PaletteFade(PaletteTransitionKind.WHITE_TO_PALETTE, 10, PaletteSpan.ALL, CueTrigger.IMMEDIATE),
                ShowMode12Slide.introSlide(
                        "18", CueTrigger.at(7, 32), 70, CueTrigger.at(8, 1), RevealEffect.fadeFromBlack(70)),
                new PaletteFade(PaletteTransitionKind.TO_BLACK, 70, PaletteSpan.ALL, CueTrigger.at(8, 40)),
                new Wait(CueTrigger.at(8, 63)));
        return new CutsceneChapter("INTRO5", VideoMode.MODE_12H, CutsceneMusicAsset.INTRO_5, events);
    }

    private static CutsceneChapter intro6Chapter() {
        List<TimelineEvent> events = List.of(
                ShowMode12Slide.introSlide(
                        "19", CueTrigger.IMMEDIATE, 0, CueTrigger.at(2, 1), RevealEffect.fadeFromBlack(10)),
                ShowMode12Slide.introSlide(
                        "20", CueTrigger.at(2, 24), 20, CueTrigger.at(2, 32), RevealEffect.fadeFromBlack(20)),
                ShowMode12Slide.introSlide(
                        "21", CueTrigger.at(3, 10), 70, CueTrigger.at(3, 40), RevealEffect.fadeFromBlack(70)),
                new PaletteFade(PaletteTransitionKind.TO_BLACK, 70, PaletteSpan.ALL, CueTrigger.at(4, 16)),
                new Wait(CueTrigger.at(4, 24)));
        return new CutsceneChapter("INTRO6", VideoMode.MODE_12H, CutsceneMusicAsset.INTRO_6, events);
    }

    private static CutsceneChapter intro7Chapter() {
        List<TimelineEvent> events = List.of(
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_PAL22, CueTrigger.at(1, 1), 5, 70),
                PlayAnimation.builder(CutsceneAnimAsset.intro(22))
                        .at(1, 63)
                        .frameDelayMillis(70)
                        .framePlan(new CountLimit(17))
                        .build(),
                new PaletteFade(PaletteTransitionKind.TO_BLACK, 70, PaletteSpan.ALL, CueTrigger.at(3, 1)),
                ShowStill.solidFill(0),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_LEADER, CueTrigger.at(3, 18), 5, 140),
                ShowStill.fadeIn(CutsceneStillAsset.INTRO_GABOR, CueTrigger.at(7, 1), 5, 70),
                new PaletteFade(PaletteTransitionKind.TO_BLACK, 70, PaletteSpan.ALL, CueTrigger.at(7, 63)),
                new WaitRetraces(35));
        return new CutsceneChapter("INTRO7", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_7, events);
    }
}
