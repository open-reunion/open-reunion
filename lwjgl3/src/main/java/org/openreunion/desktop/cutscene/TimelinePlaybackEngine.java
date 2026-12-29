package org.openreunion.desktop.cutscene;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import org.openreunion.desktop.cutscene.TimelineEvent.CameraShake;
import org.openreunion.desktop.cutscene.TimelineEvent.PaletteFade;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.AnimEffect;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.CountLimit;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.FrameRange;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayAnimation.FramePlan.FrameSequence;
import org.openreunion.desktop.cutscene.TimelineEvent.PlayFlyby;
import org.openreunion.desktop.cutscene.TimelineEvent.ScrollStill;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowMode12Slide;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowStill;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowStill.PaletteCommit;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowStill.StillSource;
import org.openreunion.desktop.cutscene.TimelineEvent.SwitchVideoMode;
import org.openreunion.desktop.cutscene.TimelineEvent.Wait;
import org.openreunion.desktop.cutscene.TimelineEvent.WaitRetraces;
import org.openreunion.desktop.cutscene.TimelineEvent.WhitenessRamp;
import org.openreunion.media.asset.ModuleMusicAsset;
import org.openreunion.media.asset.PictureAsset;

/**
 * Executes an {@link OpeningTimeline} chapter by chapter against a backend-agnostic {@link CutsceneVisualBackend} and
 * chapter-keyed {@link CutsceneAudioPort}.
 *
 * <p>Owns chapter stepping, cue waits, timed fade/scroll/flyby progress, animation scheduling, and the deterministic
 * {@link SplittableRandom} camera-shake sequence (which persists across chapters and repeated {@link #start} calls on
 * the same engine instance) so classic and future alternate backends share identical pacing and RNG draws.
 */
final class TimelinePlaybackEngine {
    static final long DEFAULT_SHAKE_SEED = 0x5245554E494F4EL;
    static final double SKIP_FADEOUT_SECONDS = 0.400;
    private static final int CLASSIC_SCENE_HEIGHT = 200;
    private static final int MAX_DISPATCH_ITERATIONS = 4096;

    enum SkipTarget {
        TO_INTRO,
        TO_ENTRY_MENU
    }

    interface PlaybackCallbacks {
        void onEnterSegment();

        void onSkipFadeoutStarted();

        void onEnteredIntroPhase();

        void onFinished();
    }

    private sealed interface ActiveOp
            permits WaitCueOp,
                    WaitSecondsOp,
                    FadeOp,
                    WhiteStepRampOp,
                    ScrollPicOp,
                    FlybyOp,
                    ShakeOp,
                    AnimPlayOp,
                    ScriptedAnimOp,
                    SkipFadeoutOp,
                    SyncOp {}

    private record WaitCueOp(MusicCue cue) implements ActiveOp {}

    private static final class WaitSecondsOp implements ActiveOp {
        final double durationSeconds;
        double elapsedSeconds;

        WaitSecondsOp(double durationSeconds) {
            this.durationSeconds = durationSeconds;
        }
    }

    private static final class FadeOp implements ActiveOp {
        final PaletteTransitionKind kind;
        final double durationSeconds;
        final PaletteSpan span;
        final boolean commitStagedFirst;
        final double peakWhiteness;
        double elapsedSeconds;

        FadeOp(
                PaletteTransitionKind kind,
                double durationSeconds,
                PaletteSpan span,
                boolean commitStagedFirst,
                double peakWhiteness) {
            this.kind = kind;
            this.durationSeconds = durationSeconds;
            this.span = span;
            this.commitStagedFirst = commitStagedFirst;
            this.peakWhiteness = peakWhiteness;
        }
    }

    private static final class WhiteStepRampOp implements ActiveOp {
        final double startWhiteness;
        final double endWhiteness;
        final double durationSeconds;
        double elapsedSeconds;

        WhiteStepRampOp(int startStep, int endStep, int denominator) {
            this.startWhiteness = 1.0 - ((double) startStep / denominator);
            this.endWhiteness = 1.0 - ((double) endStep / denominator);
            this.durationSeconds = (Math.abs(startStep - endStep) + 1) * OpeningTimeline.RETRACE_SECONDS;
        }
    }

    private static final class ScrollPicOp implements ActiveOp {
        final double durationSeconds = CLASSIC_SCENE_HEIGHT * OpeningTimeline.RETRACE_SECONDS;
        double elapsedSeconds;
    }

    private static final class FlybyOp implements ActiveOp {
        static final int FRAME_COUNT = 168;
        static final double FRAME_SECONDS = 0.014;
        double elapsedSeconds;
    }

    private static final class ShakeOp implements ActiveOp {
        final int amplitude;
        final double stepSeconds;
        final int totalSteps;
        int stepsDone;
        double stepElapsed;

        ShakeOp(int amplitude, double stepSeconds, int totalSteps) {
            this.amplitude = amplitude;
            this.stepSeconds = stepSeconds;
            this.totalSteps = totalSteps;
        }
    }

    private static final class AnimPlayOp implements ActiveOp {
        final int totalFramesToShow;
        final double frameDelaySeconds;
        final AnimEffect effect;
        int nextFrameIndex = 1;
        double frameElapsed;

        AnimPlayOp(int totalFramesToShow, double frameDelaySeconds, AnimEffect effect, double initialElapsedSeconds) {
            this.totalFramesToShow = totalFramesToShow;
            this.frameDelaySeconds = frameDelaySeconds;
            this.effect = effect;
            this.frameElapsed = Math.max(0.0, initialElapsedSeconds);
        }
    }

    private static final class ScriptedAnimOp implements ActiveOp {
        final List<Integer> zeroBasedFrames;
        final double frameDelaySeconds;
        int nextSeqIndex;
        double frameElapsed;

        ScriptedAnimOp(List<Integer> zeroBasedFrames, double frameDelaySeconds) {
            this.zeroBasedFrames = zeroBasedFrames;
            this.frameDelaySeconds = frameDelaySeconds;
        }
    }

    private static final class SkipFadeoutOp implements ActiveOp {
        final double durationSeconds;
        SkipTarget target;
        double elapsedSeconds;

        SkipFadeoutOp(SkipTarget target, double durationSeconds) {
            this.target = target;
            this.durationSeconds = durationSeconds;
        }
    }

    private record SyncOp(Runnable action) implements ActiveOp {}

    private final CutsceneVisualBackend visualBackend;
    private final CutsceneAudioPort audio;
    private final PlaybackCallbacks callbacks;
    private final SplittableRandom shakeRandom;
    private final Deque<ActiveOp> pendingOps = new ArrayDeque<>();

    private List<CutsceneChapter> chapters = List.of();
    private boolean active;
    private boolean inIntroPhase;
    private int chapterIndex;
    private int eventIndex;
    private boolean chapterEntered;
    private int dispatchedEventCount;
    private ActiveOp currentOp;
    private CutsceneSurfaceKind activeSurface = CutsceneSurfaceKind.STANDARD;
    private int stagedAnimFrameCount;

    TimelinePlaybackEngine(CutsceneVisualBackend visualBackend, CutsceneAudioPort audio, PlaybackCallbacks callbacks) {
        this.visualBackend = Objects.requireNonNull(visualBackend, "visualBackend");
        this.audio = Objects.requireNonNull(audio, "audio");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.shakeRandom = new SplittableRandom(DEFAULT_SHAKE_SEED);
    }

    void start(OpeningTimeline timeline) {
        Objects.requireNonNull(timeline, "timeline");
        this.chapters = timeline.allChapters();
        enterChapter(0);
    }

    void jumpToChapter(String chapterId) {
        if (!active) {
            throw new IllegalStateException("Opening intro is not active");
        }
        Objects.requireNonNull(chapterId, "chapterId");
        int targetIndex = findChapterIndex(chapterId);
        audio.stopTrack();
        enterChapter(targetIndex);
    }

    boolean isActive() {
        return active;
    }

    boolean isSlideSurfaceActive() {
        return activeSurface == CutsceneSurfaceKind.SLIDE;
    }

    boolean isInIntroPhase() {
        return inIntroPhase;
    }

    boolean isSkipFadeoutActive() {
        return currentOp instanceof SkipFadeoutOp;
    }

    boolean isSkippingToIntro() {
        return currentOp instanceof SkipFadeoutOp skip && skip.target == SkipTarget.TO_INTRO;
    }

    int dispatchedEventCount() {
        return dispatchedEventCount;
    }

    SkipPromptKind activePromptKind() {
        return inIntroPhase ? SkipPromptKind.SKIP_INTRO : SkipPromptKind.SKIP_CREDITS;
    }

    void triggerSkipFadeout(SkipTarget target) {
        pendingOps.clear();
        stagedAnimFrameCount = 0;
        callbacks.onSkipFadeoutStarted();
        visualBackend.beginSkipFadeout();
        currentOp = new SkipFadeoutOp(target, SKIP_FADEOUT_SECONDS);
    }

    void promoteSkipFadeoutToEntryMenu() {
        if (currentOp instanceof SkipFadeoutOp skip) {
            skip.target = SkipTarget.TO_ENTRY_MENU;
            return;
        }
        triggerSkipFadeout(SkipTarget.TO_ENTRY_MENU);
    }

    void stop() {
        if (!active) {
            return;
        }
        finishAndCleanup();
    }

    void advance(double dt) {
        if (currentOp instanceof SkipFadeoutOp skip) {
            skip.elapsedSeconds += dt;
            double duration = skip.durationSeconds > 0.0 ? skip.durationSeconds : SKIP_FADEOUT_SECONDS;
            double progress = Math.clamp(skip.elapsedSeconds / duration, 0.0, 1.0);
            visualBackend.applySkipFadeout(progress);
            audio.setFadeGain((float) (1.0 - progress));
            if (skip.elapsedSeconds >= duration) {
                switch (skip.target) {
                    case TO_INTRO -> {
                        audio.stopTrack();
                        enterChapter(1);
                    }
                    case TO_ENTRY_MENU -> finishAndCleanup();
                }
            }
            return;
        }

        double budget = dt;
        int guard = 0;
        while (active && guard++ < MAX_DISPATCH_ITERATIONS) {
            if (currentOp == null) {
                if (!pendingOps.isEmpty()) {
                    currentOp = pendingOps.removeFirst();
                    prepareOpOnEnter(currentOp);
                    continue;
                }
                if (enqueueNextTimelineEvent()) {
                    continue;
                }
                finishAndCleanup();
                return;
            }

            boolean consumeZeroDt = budget <= 0.0;
            double remainingBudget = stepCurrentOp(budget, consumeZeroDt);
            if (remainingBudget < 0.0) {
                return;
            }
            budget = remainingBudget;
            currentOp = null;
        }
    }

    private int findChapterIndex(String chapterId) {
        for (int i = 0; i < chapters.size(); i++) {
            if (chapters.get(i).id().equals(chapterId)) {
                return i;
            }
        }
        throw new IllegalArgumentException("Unknown opening cutscene chapter: " + chapterId);
    }

    private void enterChapter(int targetChapterIndex) {
        pendingOps.clear();
        currentOp = null;
        stagedAnimFrameCount = 0;
        CutsceneSurfaceKind initialSurface =
                surfaceKindFor(chapters.get(targetChapterIndex).initialMode());
        activeSurface = initialSurface;
        visualBackend.resetForSegment(initialSurface);

        active = true;
        chapterIndex = targetChapterIndex;
        eventIndex = 0;
        chapterEntered = false;
        inIntroPhase = targetChapterIndex >= 1;
        dispatchedEventCount = eventOffsetBeforeChapter(targetChapterIndex);
        callbacks.onEnterSegment();

        advance(0.0);
    }

    private int eventOffsetBeforeChapter(int targetChapterIndex) {
        int offset = 0;
        for (int i = 0; i < targetChapterIndex; i++) {
            offset += chapters.get(i).events().size();
        }
        return offset;
    }

    private boolean enqueueNextTimelineEvent() {
        while (chapterIndex < chapters.size()) {
            CutsceneChapter chapter = chapters.get(chapterIndex);
            if (!chapterEntered) {
                if (!inIntroPhase && chapterIndex >= 1) {
                    inIntroPhase = true;
                    callbacks.onEnteredIntroPhase();
                }
                chapterEntered = true;
                enqueueChapterEntry(chapter);
                return true;
            }
            if (eventIndex < chapter.events().size()) {
                TimelineEvent event = chapter.events().get(eventIndex++);
                dispatchedEventCount++;
                enqueueEvent(event);
                return true;
            }
            chapterIndex++;
            eventIndex = 0;
            chapterEntered = false;
        }
        return false;
    }

    private void enqueueChapterEntry(CutsceneChapter chapter) {
        String chapterId = chapter.id();
        ModuleMusicAsset track = chapter.musicTrack();
        CutsceneSurfaceKind initialSurface = surfaceKindFor(chapter.initialMode());
        pendingOps.addLast(new SyncOp(() -> {
            audio.playTrack(chapterId, track);
            activeSurface = initialSurface;
            visualBackend.enterChapterSurface(chapterId, initialSurface);
        }));
    }

    private void prepareOpOnEnter(ActiveOp op) {
        switch (op) {
            case FadeOp fade ->
                visualBackend.beginPaletteFade(fade.kind, fade.span, fade.commitStagedFirst, fade.peakWhiteness);
            case WhiteStepRampOp ramp -> applyWhiteStep(ramp, 0.0);
            case FlybyOp _ -> visualBackend.renderFlyby(0, 0.0);
            case ShakeOp shake -> performSingleShakeStep(shake);
            case AnimPlayOp anim -> applyAnimPreWaitEffect(anim, anim.nextFrameIndex);
            default -> {}
        }
    }

    private double stepCurrentOp(double dt, boolean consumeZeroDt) {
        return switch (currentOp) {
            case SyncOp(Runnable action) -> {
                action.run();
                yield dt;
            }
            case WaitCueOp(MusicCue cue) -> {
                CutsceneAudioPort.MusicCuePosition pos = audio.musicPosition();
                boolean reached = pos.ended()
                        || pos.order() > cue.order()
                        || (pos.order() == cue.order() && pos.row() >= cue.row());
                yield reached ? 0.0 : -1.0;
            }
            case WaitSecondsOp wait -> {
                if (wait.durationSeconds <= 0.0) {
                    yield dt;
                }
                if (consumeZeroDt) {
                    yield -1.0;
                }
                wait.elapsedSeconds += dt;
                if (wait.elapsedSeconds < wait.durationSeconds) {
                    yield -1.0;
                }
                yield Math.min(dt, wait.elapsedSeconds - wait.durationSeconds);
            }
            case FadeOp fade -> {
                if (fade.durationSeconds <= 0.0) {
                    visualBackend.updatePaletteFade(fade.kind, fade.span, 1.0, fade.peakWhiteness);
                    yield dt;
                }
                if (consumeZeroDt) {
                    yield -1.0;
                }
                fade.elapsedSeconds += dt;
                double progress = Math.clamp(fade.elapsedSeconds / fade.durationSeconds, 0.0, 1.0);
                visualBackend.updatePaletteFade(fade.kind, fade.span, progress, fade.peakWhiteness);
                if (fade.elapsedSeconds < fade.durationSeconds) {
                    yield -1.0;
                }
                yield Math.min(dt, fade.elapsedSeconds - fade.durationSeconds);
            }
            case WhiteStepRampOp ramp -> {
                if (consumeZeroDt) {
                    yield -1.0;
                }
                ramp.elapsedSeconds += dt;
                double progress = Math.clamp(ramp.elapsedSeconds / ramp.durationSeconds, 0.0, 1.0);
                applyWhiteStep(ramp, progress);
                if (ramp.elapsedSeconds < ramp.durationSeconds) {
                    yield -1.0;
                }
                yield Math.min(dt, ramp.elapsedSeconds - ramp.durationSeconds);
            }
            case ScrollPicOp scroll -> {
                if (consumeZeroDt) {
                    yield -1.0;
                }
                scroll.elapsedSeconds += dt;
                double progress = Math.clamp(scroll.elapsedSeconds / scroll.durationSeconds, 0.0, 1.0);
                visualBackend.renderScroll(progress);
                if (scroll.elapsedSeconds < scroll.durationSeconds) {
                    yield -1.0;
                }
                visualBackend.commitScroll();
                yield Math.min(dt, scroll.elapsedSeconds - scroll.durationSeconds);
            }
            case FlybyOp flyby -> {
                if (consumeZeroDt) {
                    yield -1.0;
                }
                flyby.elapsedSeconds += dt;
                double totalDuration = FlybyOp.FRAME_COUNT * FlybyOp.FRAME_SECONDS;
                int frameIdx = Math.clamp(
                        (int) Math.floor(flyby.elapsedSeconds / FlybyOp.FRAME_SECONDS), 0, FlybyOp.FRAME_COUNT - 1);
                double progress = Math.clamp(flyby.elapsedSeconds / totalDuration, 0.0, 1.0);
                visualBackend.renderFlyby(frameIdx, progress);
                if (flyby.elapsedSeconds < totalDuration) {
                    yield -1.0;
                }
                visualBackend.commitFlyby();
                yield Math.min(dt, flyby.elapsedSeconds - totalDuration);
            }
            case ShakeOp shake -> {
                if (shake.totalSteps <= 0) {
                    yield dt;
                }
                if (shake.stepSeconds <= 0.0) {
                    while (shake.stepsDone < shake.totalSteps) {
                        performSingleShakeStep(shake);
                    }
                    yield dt;
                }
                if (consumeZeroDt) {
                    yield -1.0;
                }
                shake.stepElapsed += dt;
                while (shake.stepElapsed >= shake.stepSeconds && shake.stepsDone < shake.totalSteps) {
                    shake.stepElapsed -= shake.stepSeconds;
                    performSingleShakeStep(shake);
                }
                yield shake.stepsDone >= shake.totalSteps ? Math.min(dt, shake.stepElapsed) : -1.0;
            }
            case AnimPlayOp anim -> stepAnimPlay(anim, dt, consumeZeroDt);
            case ScriptedAnimOp scripted -> stepScriptedAnim(scripted, dt, consumeZeroDt);
            case SkipFadeoutOp _ -> -1.0;
        };
    }

    private double stepAnimPlay(AnimPlayOp anim, double dt, boolean consumeZeroDt) {
        if (stagedAnimFrameCount <= 0 || anim.nextFrameIndex >= anim.totalFramesToShow) {
            return dt;
        }
        if (consumeZeroDt && anim.frameElapsed < anim.frameDelaySeconds) {
            return -1.0;
        }
        if (!consumeZeroDt) {
            anim.frameElapsed += dt;
        }
        while (anim.frameElapsed >= anim.frameDelaySeconds && anim.nextFrameIndex < anim.totalFramesToShow) {
            anim.frameElapsed -= anim.frameDelaySeconds;
            int idx = anim.nextFrameIndex++;
            visualBackend.presentAnimationFrame(idx);
            applyAnimPreWaitEffect(anim, anim.nextFrameIndex);
        }
        return anim.nextFrameIndex >= anim.totalFramesToShow ? Math.min(dt, anim.frameElapsed) : -1.0;
    }

    private void applyAnimPreWaitEffect(AnimPlayOp anim, int upcomingIdx) {
        if (upcomingIdx >= anim.totalFramesToShow) {
            return;
        }
        switch (anim.effect) {
            case NONE -> {}
            case INITIAL_SHAKE -> {
                if (upcomingIdx >= 1 && upcomingIdx <= 3) {
                    emitShake(3);
                }
            }
            case TUNNEL_WHITE_END -> {
                if (upcomingIdx == 50) {
                    visualBackend.applyWhiteness(1.0 - (4.0 / 5.0));
                } else if (upcomingIdx == 51) {
                    visualBackend.applyWhiteness(1.0 - (3.0 / 5.0));
                }
            }
        }
    }

    private double stepScriptedAnim(ScriptedAnimOp scripted, double dt, boolean consumeZeroDt) {
        if (stagedAnimFrameCount <= 0 || scripted.nextSeqIndex >= scripted.zeroBasedFrames.size()) {
            return dt;
        }
        if (consumeZeroDt) {
            return -1.0;
        }
        scripted.frameElapsed += dt;
        while (scripted.frameElapsed >= scripted.frameDelaySeconds
                && scripted.nextSeqIndex < scripted.zeroBasedFrames.size()) {
            scripted.frameElapsed -= scripted.frameDelaySeconds;
            int requested = scripted.zeroBasedFrames.get(scripted.nextSeqIndex++);
            int zeroBased = Math.clamp(requested, 0, stagedAnimFrameCount - 1);
            visualBackend.presentAnimationFrame(zeroBased);
        }
        return scripted.nextSeqIndex >= scripted.zeroBasedFrames.size() ? Math.min(dt, scripted.frameElapsed) : -1.0;
    }

    private void enqueueEvent(TimelineEvent event) {
        switch (event) {
            case SwitchVideoMode(VideoMode mode) -> {
                CutsceneSurfaceKind surface = surfaceKindFor(mode);
                pendingOps.addLast(new SyncOp(() -> {
                    activeSurface = surface;
                    visualBackend.switchSurface(surface);
                }));
            }
            case Wait(CueTrigger trigger) -> enqueueTriggerWait(trigger);
            case WaitRetraces(int retraces) ->
                pendingOps.addLast(new WaitSecondsOp(retraces * OpeningTimeline.RETRACE_SECONDS));
            case PaletteFade(PaletteTransitionKind kind, int retraces, PaletteSpan span, CueTrigger trigger) ->
                enqueuePaletteFade(kind, retraces, span, trigger);
            case WhitenessRamp(int startStep, int endStep, int denominator) ->
                pendingOps.addLast(new WhiteStepRampOp(startStep, endStep, denominator));
            case ShowStill still -> enqueueShowStill(still);
            case ShowMode12Slide slide -> enqueueMode12Slide(slide);
            case ScrollStill(CueTrigger trigger, PictureAsset asset) -> {
                pendingOps.addLast(new SyncOp(() -> visualBackend.stageScroll(asset)));
                enqueueTriggerWait(trigger);
                pendingOps.addLast(new SyncOp(() -> {
                    visualBackend.beginScroll();
                    pendingOps.addFirst(new ScrollPicOp());
                }));
            }
            case PlayFlyby(CueTrigger trigger) -> {
                pendingOps.addLast(
                        new SyncOp(() -> visualBackend.stageFlyby(PlayFlyby.PLANET_ASSET, PlayFlyby.SHIP_ASSET)));
                enqueueTriggerWait(trigger);
                pendingOps.addLast(new SyncOp(() -> pendingOps.addFirst(new FlybyOp())));
            }
            case CameraShake(int amplitude, int retracesPerStep, int stepCount) ->
                pendingOps.addLast(
                        new ShakeOp(amplitude, retracesPerStep * OpeningTimeline.RETRACE_SECONDS, stepCount));
            case PlayAnimation anim -> enqueuePlayAnimation(anim);
        }
    }

    private void enqueueTriggerWait(CueTrigger trigger) {
        if (trigger instanceof CueTrigger.AtMusicCue(MusicCue cue)) {
            pendingOps.addLast(new WaitCueOp(cue));
        }
    }

    private void enqueuePaletteFade(PaletteTransitionKind kind, int retraces, PaletteSpan span, CueTrigger trigger) {
        enqueueTriggerWait(trigger);
        pendingOps.addLast(createFadeOp(kind, retraces, span, false));
        if (trigger instanceof CueTrigger.AtMusicCue && kind == PaletteTransitionKind.TO_BLACK) {
            pendingOps.addLast(new SyncOp(() -> visualBackend.blackoutSpan(span)));
        }
    }

    private void enqueueShowStill(ShowStill still) {
        switch (still.source()) {
            case StillSource.SolidFill(int colourIndex) ->
                pendingOps.addLast(new SyncOp(() -> visualBackend.fillSolid(colourIndex)));
            case StillSource.Picture(PictureAsset asset) -> {
                pendingOps.addLast(new SyncOp(() -> visualBackend.stageStill(asset)));
                enqueueTriggerWait(still.trigger());
                if (still.paletteCommit() == PaletteCommit.STAGE_ONLY) {
                    return;
                }
                if (still.fadeOutRetraces() > 0) {
                    pendingOps.addLast(createFadeOp(
                            PaletteTransitionKind.TO_BLACK, still.fadeOutRetraces(), PaletteSpan.ALL, false));
                }
                PaletteCommit paletteCommit = still.paletteCommit();
                RevealEffect reveal = still.reveal();
                pendingOps.addLast(new SyncOp(() -> visualBackend.presentStagedStill(paletteCommit, reveal)));
                if (paletteCommit != PaletteCommit.DEFER_DAC_WRITE
                        && reveal instanceof RevealEffect.FadeFromBlack(int fadeInRetraces)) {
                    pendingOps.addLast(
                            createFadeOp(PaletteTransitionKind.FROM_BLACK, fadeInRetraces, PaletteSpan.ALL, false));
                }
            }
        }
    }

    private void enqueueMode12Slide(ShowMode12Slide slide) {
        enqueueTriggerWait(slide.fadeOutCue());
        if (slide.fadeOutRetraces() > 0) {
            pendingOps.addLast(
                    createFadeOp(PaletteTransitionKind.TO_BLACK, slide.fadeOutRetraces(), PaletteSpan.ALL, false));
        }
        pendingOps.addLast(new SyncOp(() -> {
            activeSurface = CutsceneSurfaceKind.SLIDE;
            visualBackend.stageSlide(slide);
        }));
        enqueueTriggerWait(slide.revealCue());
        pendingOps.addLast(new SyncOp(visualBackend::commitStagedPalette));
        switch (slide.reveal()) {
            case RevealEffect.FadeFromBlack(int fadeInRetraces) ->
                pendingOps.addLast(
                        createFadeOp(PaletteTransitionKind.FROM_BLACK, fadeInRetraces, PaletteSpan.ALL, false));
            case RevealEffect.FlashReveal _ -> {
                pendingOps.addLast(createFadeOp(PaletteTransitionKind.FROM_BLACK, 5, PaletteSpan.ALL, false));
                pendingOps.addLast(createFadeOp(PaletteTransitionKind.TO_HALF_WHITE, 5, PaletteSpan.ALL, false));
                pendingOps.addLast(createFadeOp(PaletteTransitionKind.WHITE_TO_PALETTE, 10, PaletteSpan.ALL, false));
            }
            case RevealEffect.InstantCut _ -> pendingOps.addLast(new SyncOp(visualBackend::revealImmediate));
        }
    }

    private void enqueuePlayAnimation(PlayAnimation anim) {
        boolean hasPalette = anim.paletteAsset().isPresent();
        pendingOps.addLast(new SyncOp(() -> stagedAnimFrameCount = visualBackend.stageAnimation(anim)));

        enqueueTriggerWait(anim.trigger());
        if (anim.preDelayRetraces() > 0) {
            pendingOps.addLast(new WaitSecondsOp(anim.preDelayRetraces() * OpeningTimeline.RETRACE_SECONDS));
        }

        if (anim.framePlan() instanceof FrameSequence(List<Integer> zeroBasedFrames)) {
            pendingOps.addLast(new SyncOp(() -> {
                if (stagedAnimFrameCount > 0) {
                    visualBackend.presentAnimationFrame(0);
                }
                pendingOps.addFirst(new ScriptedAnimOp(zeroBasedFrames, anim.frameDelaySeconds()));
            }));
            pendingOps.addLast(new SyncOp(this::finishAnimOp));
            return;
        }

        if (hasPalette) {
            pendingOps.addLast(createFadeOp(PaletteTransitionKind.TO_BLACK, 5, PaletteSpan.ALL, false));
        }
        boolean returnToStandardSurface = anim.switchToMode13OnReveal();
        pendingOps.addLast(new SyncOp(() -> {
            if (returnToStandardSurface) {
                activeSurface = CutsceneSurfaceKind.STANDARD;
            }
            visualBackend.revealAnimationStart(returnToStandardSurface, hasPalette);
        }));
        if (hasPalette) {
            pendingOps.addLast(createFadeOp(PaletteTransitionKind.FROM_BLACK, 5, PaletteSpan.ALL, true));
        }
        int expectedFrames = switch (anim.framePlan()) {
            case CountLimit(int maxFrames) -> maxFrames;
            case FrameRange(int start, int end, boolean _) -> end - start;
            case FrameSequence _ -> throw new IllegalStateException("FrameSequence already handled");
        };
        double initialElapsed = anim.fadeInCountsTowardsFirstFrame() ? 5.0 * OpeningTimeline.RETRACE_SECONDS : 0.0;
        pendingOps.addLast(new SyncOp(() -> {
            int total = Math.min(expectedFrames, stagedAnimFrameCount);
            pendingOps.addFirst(new AnimPlayOp(total, anim.frameDelaySeconds(), anim.effect(), initialElapsed));
        }));
        pendingOps.addLast(new SyncOp(this::finishAnimOp));
    }

    static int halfWhiteRetraces(int retraces) {
        return retraces > 0 ? retraces - (retraces / 2) : 0;
    }

    static double halfWhitePeak(int retraces) {
        return retraces > 0 ? 1.0 - ((double) (retraces / 2) / retraces) : 0.5;
    }

    private static FadeOp createFadeOp(
            PaletteTransitionKind kind, int retraces, PaletteSpan span, boolean commitStagedFirst) {
        if (kind == PaletteTransitionKind.TO_HALF_WHITE || kind == PaletteTransitionKind.HALF_WHITE_TO_PALETTE) {
            return new FadeOp(
                    kind,
                    halfWhiteRetraces(retraces) * OpeningTimeline.RETRACE_SECONDS,
                    span,
                    commitStagedFirst,
                    halfWhitePeak(retraces));
        }
        return new FadeOp(kind, retraces * OpeningTimeline.RETRACE_SECONDS, span, commitStagedFirst, 1.0);
    }

    private void applyWhiteStep(WhiteStepRampOp ramp, double progress) {
        double whiteness = ramp.startWhiteness + ((ramp.endWhiteness - ramp.startWhiteness) * progress);
        visualBackend.applyWhiteness(whiteness);
    }

    private void performSingleShakeStep(ShakeOp shake) {
        emitShake(shake.amplitude);
        shake.stepsDone++;
    }

    private void emitShake(int amplitude) {
        if (amplitude <= 0 || amplitude >= CLASSIC_SCENE_HEIGHT) {
            return;
        }
        int dx = shakeRandom.nextInt(amplitude);
        int dy = shakeRandom.nextInt(amplitude);
        visualBackend.applyCameraShake(amplitude, dx, dy);
    }

    private void finishAnimOp() {
        stagedAnimFrameCount = 0;
        visualBackend.finishAnimation();
    }

    private static CutsceneSurfaceKind surfaceKindFor(VideoMode mode) {
        return mode == VideoMode.MODE_12H ? CutsceneSurfaceKind.SLIDE : CutsceneSurfaceKind.STANDARD;
    }

    private void finishAndCleanup() {
        active = false;
        inIntroPhase = false;
        activeSurface = CutsceneSurfaceKind.STANDARD;
        pendingOps.clear();
        currentOp = null;
        stagedAnimFrameCount = 0;
        audio.stopTrack();
        visualBackend.stopAndCleanup();
        callbacks.onFinished();
    }
}
