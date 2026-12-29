package org.openreunion.desktop.cutscene;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.desktop.cutscene.TimelineEvent.CameraShake;
import org.openreunion.desktop.cutscene.TimelineEvent.PaletteFade;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.AnimEffect;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FrameComposition;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.CountLimit;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.FrameRange;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.FrameSequence;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowMode12Slide;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowStill;
import org.openreunion.desktop.cutscene.TimelineEvent.WhitenessRamp;
import org.openreunion.media.asset.CutsceneAnimAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.asset.CutsceneStillAsset;
import org.openreunion.media.asset.MediaAssetPaths;

class OpeningTimelineTest {

    @Test
    @DisplayName(
            "Standard opening timeline defines CREDITS plus all 11 INTRO chapters in exact order with expected initial modes and music")
    void standardTimelineDefinesExpectedChaptersAndModes() {
        OpeningTimeline timeline = OpeningTimeline.standard();

        assertThat(timeline.credits().id()).isEqualTo("CREDITS");
        assertThat(timeline.credits().initialMode()).isEqualTo(VideoMode.MODE_13H);
        assertThat(timeline.credits().musicTrack()).isEqualTo(CutsceneMusicAsset.CREDITS_STEAL2);

        assertThat(timeline.introChapters())
                .extracting(CutsceneChapter::id, CutsceneChapter::initialMode, CutsceneChapter::musicTrack)
                .containsExactly(
                        tuple("INTRO1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1),
                        tuple("INTRO2", VideoMode.MODE_12H, CutsceneMusicAsset.INTRO_2),
                        tuple("INTRO3", VideoMode.MODE_12H, CutsceneMusicAsset.INTRO_3),
                        tuple("INTRO4", VideoMode.MODE_12H, CutsceneMusicAsset.INTRO_4),
                        tuple("REBEL", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_REBEL),
                        tuple("BASE1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_BASE1),
                        tuple("BASE2", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_BASE2),
                        tuple("TUNNEL", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_TUNNEL),
                        tuple("INTRO5", VideoMode.MODE_12H, CutsceneMusicAsset.INTRO_5),
                        tuple("INTRO6", VideoMode.MODE_12H, CutsceneMusicAsset.INTRO_6),
                        tuple("INTRO7", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_7));

        assertThat(timeline.allChapters()).hasSize(12);
        assertThat(timeline.findChapter("TUNNEL")).isPresent();
        assertThat(timeline.findChapter("MISSING")).isEmpty();
    }

    @Test
    @DisplayName("Standard opening timeline uses FlashReveal for INTROP/15X and immutable 0-based sequence for ANIM11")
    void standardTimelineUsesTypedEffectsAndZeroBasedMonitorSequence() {
        OpeningTimeline timeline = OpeningTimeline.standard();

        CutsceneChapter intro4 = timeline.findChapter("INTRO4").orElseThrow();
        ShowMode12Slide slide15x = intro4.events().stream()
                .filter(ShowMode12Slide.class::isInstance)
                .map(ShowMode12Slide.class::cast)
                .filter(s -> "15X".equals(s.stripPrefix()))
                .findFirst()
                .orElseThrow();
        assertThat(slide15x.reveal()).isEqualTo(RevealEffect.FLASH_REVEAL);
        assertThat(slide15x.revealCue()).isEqualTo(CueTrigger.at(8, 1));
        assertThat(slide15x.fadeOutCue()).isEqualTo(CueTrigger.at(7, 12));

        CutsceneChapter base2 = timeline.findChapter("BASE2").orElseThrow();
        PlayAnimation anim11 = base2.events().stream()
                .filter(PlayAnimation.class::isInstance)
                .map(PlayAnimation.class::cast)
                .filter(a -> CutsceneAnimAsset.intro(11).equals(a.anim()))
                .findFirst()
                .orElseThrow();
        assertThat(anim11.trigger()).isEqualTo(CueTrigger.at(6, 28));
        assertThat(anim11.composition()).isEqualTo(FrameComposition.FIRST_FRAME);
        assertThat(anim11.framePlan()).isInstanceOfSatisfying(FrameSequence.class, seq -> {
            assertThat(seq.zeroBasedFrames())
                    .containsExactly(
                            1, 2, 1, 2, 1, 2, 1, 3, 0, 3, 0, 0, 2, 2, 1, 0, 3, 4, 2, 3, 4, 5, 6, 7, 8, 9, 1, 5, 8, 1, 3,
                            2, 8, 9)
                    .isUnmodifiable();
        });
    }

    @Test
    @DisplayName(
            "Standard requiredAssetPaths includes overlay and all chapter media while excluding unused corpus assets")
    void requiredAssetPathsCoversStandardTimelineAndExcludesUnusedFiles() {
        Set<String> required = OpeningTimeline.standard().requiredAssetPaths();

        assertThat(required)
                .contains(
                        "GRAFIKA/CHARSET1.PIC",
                        "ICON/ICONMAIN.PIC",
                        "CREDITS/STEAL2.MOD",
                        "CREDITS/A1.PIC",
                        "CREDITS/A5.PIC",
                        "INTRO/PLANET.PIC",
                        "INTRO/SHIP.PIC",
                        "INTRO/ATTACK.PIC",
                        "INTROP/19X5.PIC",
                        "INTRO/GABOR.PIC")
                .doesNotContain(
                        "CREDITS/ANIM28.ANI",
                        "CREDITS/CHARMED.PIC",
                        "CREDITS/GRANDSLA.PIC",
                        "CREDITS/STEAL3.MOD",
                        "INTRO/PAL13.PIC",
                        "INTRO/PAL14.PIC",
                        "INTRO/PAL21.PIC",
                        "INTRO/PLANET2.PIC");
        for (String path : required) {
            assertThat(MediaAssetPaths.findByCanonicalPath(path))
                    .as("Expected admitted MediaAssetPath member: %s", path)
                    .isPresent();
        }
    }

    @Test
    @DisplayName("Timeline, chapter, and FrameSequence collections are defensively copied and unmodifiable")
    void timelineCollectionsAreDefensivelyImmutable() {
        var mutableEvents = new ArrayList<TimelineEvent>();
        mutableEvents.add(ShowStill.instantCut(CutsceneStillAsset.INTRO_ATTACK));
        var chapter = new CutsceneChapter("C1", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1, mutableEvents);
        mutableEvents.clear();
        assertThat(chapter.events()).hasSize(1);
        assertThatThrownBy(() -> chapter.events().add(ShowStill.solidFill(0)))
                .isInstanceOf(UnsupportedOperationException.class);

        var mutableIntro = new ArrayList<CutsceneChapter>();
        mutableIntro.add(chapter);
        var credits = new CutsceneChapter("CREDITS", VideoMode.MODE_13H, CutsceneMusicAsset.CREDITS_STEAL2, List.of());
        var timeline = new OpeningTimeline(credits, mutableIntro);
        mutableIntro.clear();
        assertThat(timeline.introChapters()).hasSize(1);
        assertThatThrownBy(() -> timeline.introChapters().add(chapter))
                .isInstanceOf(UnsupportedOperationException.class);

        var mutableFrames = new ArrayList<>(List.of(0, 1, 2));
        var seq = new FrameSequence(mutableFrames);
        mutableFrames.set(0, 99);
        assertThat(seq.zeroBasedFrames()).containsExactly(0, 1, 2);
        assertThatThrownBy(() -> seq.zeroBasedFrames().add(3)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName(
            "Timeline value primitives and PlayAnimation.Builder reject invalid cues, spans, sentinels, and combinations")
    void timelinePrimitivesAndBuilderValidateContracts() {
        assertThatIllegalArgumentException().isThrownBy(() -> new MusicCue(0, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new MusicCue(1, 0));
        assertThatNullPointerException().isThrownBy(() -> new CueTrigger.AtMusicCue(null));

        assertThatIllegalArgumentException().isThrownBy(() -> new PaletteSpan(-1, 10));
        assertThatIllegalArgumentException().isThrownBy(() -> new PaletteSpan(0, 256));
        assertThatIllegalArgumentException().isThrownBy(() -> new PaletteSpan(20, 10));

        assertThatIllegalArgumentException().isThrownBy(() -> RevealEffect.fadeFromBlack(0));
        assertThatIllegalArgumentException().isThrownBy(() -> new WhitenessRamp(1, 0, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new WhitenessRamp(6, 0, 5));
        assertThatIllegalArgumentException().isThrownBy(() -> new WhitenessRamp(0, 6, 5));
        assertThatIllegalArgumentException().isThrownBy(() -> new CameraShake(0, 1, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new ShowStill.StillSource.SolidFill(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> new ShowStill.StillSource.SolidFill(256));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CutsceneChapter(" ", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1, List.of()));
        assertThatNullPointerException()
                .isThrownBy(() -> new CutsceneChapter("ID", VideoMode.MODE_13H, null, List.of()));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new OpeningTimeline(
                        new CutsceneChapter(
                                "CREDITS", VideoMode.MODE_13H, CutsceneMusicAsset.CREDITS_STEAL2, List.of()),
                        List.of()));
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new PaletteFade(PaletteTransitionKind.TO_BLACK, -1, PaletteSpan.ALL, CueTrigger.IMMEDIATE));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ShowStill(
                        new ShowStill.StillSource.Picture(CutsceneStillAsset.INTRO_ATTACK),
                        CueTrigger.IMMEDIATE,
                        0,
                        RevealEffect.FLASH_REVEAL,
                        ShowStill.PaletteCommit.REVEAL_VIA_DAC));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ShowStill(
                        new ShowStill.StillSource.SolidFill(0),
                        CueTrigger.at(1, 1),
                        0,
                        RevealEffect.INSTANT_CUT,
                        ShowStill.PaletteCommit.DEFER_DAC_WRITE));

        assertThatIllegalStateException()
                .isThrownBy(() -> PlayAnimation.builder(CutsceneAnimAsset.intro(1))
                        .framePlan(new CountLimit(4))
                        .build());
        assertThatIllegalStateException()
                .isThrownBy(() -> PlayAnimation.builder(CutsceneAnimAsset.intro(1))
                        .frameDelayMillis(40)
                        .build());
        assertThatIllegalStateException()
                .isThrownBy(() -> PlayAnimation.builder(CutsceneAnimAsset.intro(1))
                        .frameDelayMillis(40)
                        .framePlan(new CountLimit(4))
                        .fadeInCountsTowardsFirstFrame()
                        .build());
        assertThatIllegalStateException()
                .isThrownBy(() -> PlayAnimation.builder(CutsceneAnimAsset.intro(1))
                        .frameDelayMillis(40)
                        .palette(CutsceneStillAsset.CREDITS_PAL3)
                        .composition(FrameComposition.FIRST_FRAME)
                        .framePlan(new FrameSequence(List.of(0, 1)))
                        .build());
        assertThatIllegalStateException()
                .isThrownBy(() -> PlayAnimation.builder(CutsceneAnimAsset.intro(1))
                        .frameDelayMillis(40)
                        .composition(FrameComposition.FIRST_FRAME)
                        .effect(AnimEffect.INITIAL_SHAKE)
                        .framePlan(new FrameSequence(List.of(0, 1)))
                        .build());
        assertThatIllegalStateException()
                .isThrownBy(() -> PlayAnimation.builder(CutsceneAnimAsset.intro(1))
                        .frameDelayMillis(40)
                        .composition(FrameComposition.FIRST_FRAME)
                        .framePlan(new FrameRange(0, 5, true))
                        .build());
        assertThatIllegalArgumentException().isThrownBy(() -> new FrameRange(5, 5, false));
        assertThatIllegalArgumentException().isThrownBy(() -> new FrameSequence(List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new FrameSequence(List.of(0, -1)));

        var duplicateChapter = new CutsceneChapter("DUP", VideoMode.MODE_13H, CutsceneMusicAsset.INTRO_1, List.of());
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new OpeningTimeline(duplicateChapter, List.of(duplicateChapter)));
    }
}
