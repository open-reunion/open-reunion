package org.openreunion.desktop.cutscene;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.media.asset.AnimAsset;
import org.openreunion.media.asset.CutsceneStillAsset;
import org.openreunion.media.asset.IntroMode12StripAsset;
import org.openreunion.media.asset.PictureAsset;

/**
 * Semantic events composing an opening cutscene chapter timeline.
 *
 * <p>Replaces low-level framebuffer-register opcodes and sentinel arguments with explicit video mode, cue trigger,
 * palette span, reveal effect, and animation-plan contracts.
 */
public sealed interface TimelineEvent
        permits TimelineEvent.SwitchVideoMode,
                TimelineEvent.Wait,
                TimelineEvent.WaitRetraces,
                TimelineEvent.PaletteFade,
                TimelineEvent.WhitenessRamp,
                TimelineEvent.ShowStill,
                TimelineEvent.ShowMode12Slide,
                TimelineEvent.ScrollStill,
                TimelineEvent.PlayFlyby,
                TimelineEvent.CameraShake,
                TimelineEvent.PlayAnimation {

    /** Switches the active display surface to {@code mode} and clears that surface. */
    record SwitchVideoMode(VideoMode mode) implements TimelineEvent {
        public SwitchVideoMode {
            Objects.requireNonNull(mode, "mode");
        }
    }

    /** Suspends chapter progression until {@code trigger} is satisfied. */
    record Wait(CueTrigger trigger) implements TimelineEvent {
        public Wait {
            Objects.requireNonNull(trigger, "trigger");
        }
    }

    /** Suspends chapter progression for {@code retraces} vertical retraces. */
    record WaitRetraces(int retraces) implements TimelineEvent {
        public WaitRetraces {
            if (retraces < 0) {
                throw new IllegalArgumentException("retraces must be non-negative: " + retraces);
            }
        }
    }

    /** Waits for {@code trigger}, then interpolates {@code span} according to {@code kind} over {@code retraces}. */
    record PaletteFade(PaletteTransitionKind kind, int retraces, PaletteSpan span, CueTrigger trigger)
            implements TimelineEvent {
        public PaletteFade {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(trigger, "trigger");
            if (retraces < 0) {
                throw new IllegalArgumentException("retraces must be non-negative: " + retraces);
            }
        }
    }

    /** Ramps target palette whiteness linearly from {@code startStep/denominator} to {@code endStep/denominator}. */
    record WhitenessRamp(int startStep, int endStep, int denominator) implements TimelineEvent {
        public WhitenessRamp {
            if (startStep < 0 || endStep < 0 || denominator < 1 || startStep > denominator || endStep > denominator) {
                throw new IllegalArgumentException(
                        "Invalid whiteness ramp (" + startStep + " -> " + endStep + " / " + denominator + ")");
            }
        }
    }

    /**
     * Stages a Mode 13h still picture or solid colour fill, optionally fading out the previous frame and revealing the
     * new image according to {@code reveal} and {@code paletteCommit}.
     */
    record ShowStill(
            StillSource source,
            CueTrigger trigger,
            int fadeOutRetraces,
            RevealEffect reveal,
            PaletteCommit paletteCommit)
            implements TimelineEvent {
        /** Image source for a {@link ShowStill} event. */
        public sealed interface StillSource permits StillSource.Picture, StillSource.SolidFill {
            /** Typed picture asset handle. */
            record Picture(PictureAsset asset) implements StillSource {
                public Picture {
                    Objects.requireNonNull(asset, "asset");
                }
            }

            /** Solid Mode 13h indexed fill in {@code 0..255}. */
            record SolidFill(int colourIndex) implements StillSource {
                public SolidFill {
                    if (colourIndex < 0 || colourIndex > 255) {
                        throw new IllegalArgumentException("colourIndex must be in 0..255: " + colourIndex);
                    }
                }
            }
        }

        /** Controls how a staged picture's pixels and palette commit to the canvas and DAC. */
        public enum PaletteCommit {
            /** Decodes pixels and target palette into staging buffers without writing canvas or DAC. */
            STAGE_ONLY,
            /**
             * Writes staged pixels to the canvas and commits the target palette to current palette while deferring DAC
             * updates to a following palette fade event.
             */
            DEFER_DAC_WRITE,
            /** Writes staged pixels to the canvas, commits target palette, and applies {@code reveal} via the DAC. */
            REVEAL_VIA_DAC
        }

        public ShowStill {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(trigger, "trigger");
            Objects.requireNonNull(reveal, "reveal");
            Objects.requireNonNull(paletteCommit, "paletteCommit");
            if (fadeOutRetraces < 0) {
                throw new IllegalArgumentException("fadeOutRetraces must be non-negative: " + fadeOutRetraces);
            }
            if (reveal instanceof RevealEffect.FlashReveal) {
                throw new IllegalArgumentException("FlashReveal is only supported on ShowMode12Slide");
            }
            if (source instanceof StillSource.SolidFill
                    && (trigger != CueTrigger.IMMEDIATE
                            || fadeOutRetraces != 0
                            || reveal != RevealEffect.INSTANT_CUT
                            || paletteCommit != PaletteCommit.DEFER_DAC_WRITE)) {
                throw new IllegalArgumentException(
                        "SolidFill requires immediate trigger, 0 fade-out retraces, instant cut, and deferred DAC write");
            }
        }

        /** Stages a typed picture, waits for {@code trigger}, fades out, displays pixels, and fades in from black. */
        public static ShowStill fadeIn(
                PictureAsset asset, CueTrigger trigger, int fadeOutRetraces, int fadeInRetraces) {
            return new ShowStill(
                    new StillSource.Picture(asset),
                    trigger,
                    fadeOutRetraces,
                    RevealEffect.fadeFromBlack(fadeInRetraces),
                    PaletteCommit.REVEAL_VIA_DAC);
        }

        /** Stages a typed picture and immediately displays its pixels and palette without fading. */
        public static ShowStill instantCut(PictureAsset asset) {
            return new ShowStill(
                    new StillSource.Picture(asset),
                    CueTrigger.IMMEDIATE,
                    0,
                    RevealEffect.INSTANT_CUT,
                    PaletteCommit.REVEAL_VIA_DAC);
        }

        /** Displays a typed picture immediately while deferring palette revelation to a following fade. */
        public static ShowStill presentDeferredPalette(PictureAsset asset) {
            return new ShowStill(
                    new StillSource.Picture(asset),
                    CueTrigger.IMMEDIATE,
                    0,
                    RevealEffect.INSTANT_CUT,
                    PaletteCommit.DEFER_DAC_WRITE);
        }

        /** Loads a typed picture's pixels and target palette into staging buffers, then waits for {@code trigger}. */
        public static ShowStill stageOnly(PictureAsset asset, CueTrigger trigger) {
            return new ShowStill(
                    new StillSource.Picture(asset), trigger, 0, RevealEffect.INSTANT_CUT, PaletteCommit.STAGE_ONLY);
        }

        /** Fills the active Mode 13h canvas immediately with indexed colour {@code colourIndex}. */
        public static ShowStill solidFill(int colourIndex) {
            return new ShowStill(
                    new StillSource.SolidFill(colourIndex),
                    CueTrigger.IMMEDIATE,
                    0,
                    RevealEffect.INSTANT_CUT,
                    PaletteCommit.DEFER_DAC_WRITE);
        }
    }

    /**
     * Composes a 5-strip Mode 12h ({@code 640x480}) slide from {@code directory/stripPrefix1..5.PIC}, optionally fading
     * out the prior slide at {@code fadeOutCue} and revealing at {@code revealCue}.
     */
    record ShowMode12Slide(
            String directory,
            String stripPrefix,
            CueTrigger fadeOutCue,
            int fadeOutRetraces,
            CueTrigger revealCue,
            RevealEffect reveal)
            implements TimelineEvent {
        public ShowMode12Slide {
            if (directory == null || directory.isBlank()) {
                throw new IllegalArgumentException("directory must not be blank");
            }
            if (stripPrefix == null || stripPrefix.isBlank()) {
                throw new IllegalArgumentException("stripPrefix must not be blank");
            }
            Objects.requireNonNull(fadeOutCue, "fadeOutCue");
            Objects.requireNonNull(revealCue, "revealCue");
            Objects.requireNonNull(reveal, "reveal");
            if (fadeOutRetraces < 0) {
                throw new IllegalArgumentException("fadeOutRetraces must be non-negative: " + fadeOutRetraces);
            }
            stripAssets(directory, stripPrefix);
        }

        /** Creates the validated 5-strip {@code CREDITS/A1..5.PIC} Mode 12h slide event. */
        public static ShowMode12Slide creditsSlide(
                CueTrigger fadeOutCue, int fadeOutRetraces, CueTrigger revealCue, RevealEffect reveal) {
            return new ShowMode12Slide("CREDITS", "A", fadeOutCue, fadeOutRetraces, revealCue, reveal);
        }

        /**
         * Creates a validated 5-strip {@code INTROP/<slidePrefix>X1..5.PIC} Mode 12h slide event.
         *
         * @param slidePrefix admitted {@code INTROP} prefix without the trailing {@code 'X'} (for example {@code "1"}
         *     or {@code "10_2"})
         */
        public static ShowMode12Slide introSlide(
                String slidePrefix,
                CueTrigger fadeOutCue,
                int fadeOutRetraces,
                CueTrigger revealCue,
                RevealEffect reveal) {
            IntroMode12StripAsset firstStrip =
                    IntroMode12StripAsset.of(slidePrefix, IntroMode12StripAsset.MIN_STRIP_INDEX);
            return new ShowMode12Slide(
                    "INTROP", firstStrip.slidePrefix() + "X", fadeOutCue, fadeOutRetraces, revealCue, reveal);
        }

        /** Returns the logical {@code "DIR/PREFIX"} slide identifier (used for override lookup and diagnostics). */
        public String slideId() {
            return directory + "/" + stripPrefix;
        }

        /** Returns the 5 ordered typed strip picture assets composing this Mode 12h slide. */
        public List<PictureAsset> stripAssets() {
            return stripAssets(directory, stripPrefix);
        }

        /** Resolves the 5 ordered typed strip assets for {@code directory/stripPrefix1..5.PIC}. */
        public static List<PictureAsset> stripAssets(String directory, String stripPrefix) {
            Objects.requireNonNull(directory, "directory");
            Objects.requireNonNull(stripPrefix, "stripPrefix");
            var assets = new ArrayList<PictureAsset>(IntroMode12StripAsset.MAX_STRIP_INDEX);
            if ("CREDITS".equals(directory) && "A".equals(stripPrefix)) {
                for (int strip = 1; strip <= IntroMode12StripAsset.MAX_STRIP_INDEX; strip++) {
                    assets.add(CutsceneStillAsset.creditsMode12Strip(strip));
                }
                return List.copyOf(assets);
            }
            if ("INTROP".equals(directory) && stripPrefix.endsWith("X") && stripPrefix.length() > 1) {
                String prefix = stripPrefix.substring(0, stripPrefix.length() - 1);
                if (IntroMode12StripAsset.tryOf(prefix, IntroMode12StripAsset.MIN_STRIP_INDEX)
                        .isPresent()) {
                    for (int strip = IntroMode12StripAsset.MIN_STRIP_INDEX;
                            strip <= IntroMode12StripAsset.MAX_STRIP_INDEX;
                            strip++) {
                        assets.add(IntroMode12StripAsset.of(prefix, strip));
                    }
                    return List.copyOf(assets);
                }
            }
            throw new IllegalArgumentException(
                    "Unsupported Mode 12h slide identifier: " + directory + "/" + stripPrefix);
        }
    }

    /** Vertically scrolls {@code asset} upwards over the currently staged Mode 13h image at {@code trigger}. */
    record ScrollStill(CueTrigger trigger, PictureAsset asset) implements TimelineEvent {
        public ScrollStill {
            Objects.requireNonNull(trigger, "trigger");
            Objects.requireNonNull(asset, "asset");
        }
    }

    /** Runs the 168-frame starfield, planet, and ship parallax flyby starting at {@code trigger}. */
    record PlayFlyby(CueTrigger trigger) implements TimelineEvent {
        public static final CutsceneStillAsset PLANET_ASSET = CutsceneStillAsset.INTRO_PLANET;
        public static final CutsceneStillAsset SHIP_ASSET = CutsceneStillAsset.INTRO_SHIP;

        public PlayFlyby {
            Objects.requireNonNull(trigger, "trigger");
        }
    }

    /** Applies {@code stepCount} random offset shakes of {@code amplitude} pixels spaced by {@code retracesPerStep}. */
    record CameraShake(int amplitude, int retracesPerStep, int stepCount) implements TimelineEvent {
        public CameraShake {
            if (amplitude < 1) {
                throw new IllegalArgumentException("amplitude must be positive: " + amplitude);
            }
            if (retracesPerStep < 0 || stepCount < 0) {
                throw new IllegalArgumentException(
                        "retracesPerStep and stepCount must be non-negative: " + retracesPerStep + ", " + stepCount);
            }
        }
    }

    /**
     * Plays a multi-frame animation asset with explicit frame composition, playback plan, timing, and optional palette
     * reveal or special effects.
     */
    final class PlayAnimation implements TimelineEvent {
        /** Frame decoding accumulation strategy. */
        public enum FrameComposition {
            PREVIOUS_FRAME,
            FIRST_FRAME
        }

        /** Special per-frame visual effect coupled to animation playback. */
        public enum AnimEffect {
            NONE,
            INITIAL_SHAKE,
            TUNNEL_WHITE_END
        }

        /** Determines which frames of an animation are displayed and in what order. */
        public sealed interface FramePlan permits FramePlan.CountLimit, FramePlan.FrameRange, FramePlan.FrameSequence {
            /** Plays frames {@code 0..maxFrames-1} from the decoded animation. */
            record CountLimit(int maxFrames) implements FramePlan {
                public CountLimit {
                    if (maxFrames < 1) {
                        throw new IllegalArgumentException("maxFrames must be positive: " + maxFrames);
                    }
                }
            }

            /** Plays decoded frames in {@code [startInclusive, endExclusive)}. */
            record FrameRange(int startInclusive, int endExclusive, boolean accumulateBeforeStart)
                    implements FramePlan {
                public FrameRange {
                    if (startInclusive < 0 || endExclusive <= startInclusive) {
                        throw new IllegalArgumentException(
                                "Invalid frame range: [" + startInclusive + ", " + endExclusive + ")");
                    }
                }
            }

            /** Plays frame {@code 0} immediately, then steps through an immutable list of 0-based frame indices. */
            record FrameSequence(List<Integer> zeroBasedFrames) implements FramePlan {
                public FrameSequence {
                    Objects.requireNonNull(zeroBasedFrames, "zeroBasedFrames");
                    if (zeroBasedFrames.isEmpty()) {
                        throw new IllegalArgumentException("zeroBasedFrames must not be empty");
                    }
                    zeroBasedFrames = List.copyOf(zeroBasedFrames);
                    for (int frameIndex : zeroBasedFrames) {
                        if (frameIndex < 0) {
                            throw new IllegalArgumentException("Frame index must be non-negative: " + frameIndex);
                        }
                    }
                }
            }
        }

        private final AnimAsset anim;
        private final PictureAsset palette;
        private final CueTrigger trigger;
        private final double frameDelaySeconds;
        private final FramePlan framePlan;
        private final int preDelayRetraces;
        private final FrameComposition composition;
        private final AnimEffect effect;
        private final boolean switchToMode13OnReveal;
        private final boolean fadeInCountsTowardsFirstFrame;

        private PlayAnimation(Builder builder) {
            this.anim = builder.anim;
            this.palette = builder.palette;
            this.trigger = builder.trigger;
            this.frameDelaySeconds = builder.frameDelaySeconds;
            this.framePlan = builder.framePlan;
            this.preDelayRetraces = builder.preDelayRetraces;
            this.composition = builder.composition;
            this.effect = builder.effect;
            this.switchToMode13OnReveal = builder.switchToMode13OnReveal;
            this.fadeInCountsTowardsFirstFrame = builder.fadeInCountsTowardsFirstFrame;
        }

        /** Starts building a {@link PlayAnimation} backed by a typed {@link AnimAsset}. */
        public static Builder builder(AnimAsset anim) {
            return new Builder(anim);
        }

        public AnimAsset anim() {
            return anim;
        }

        public Optional<PictureAsset> paletteAsset() {
            return Optional.ofNullable(palette);
        }

        public CueTrigger trigger() {
            return trigger;
        }

        public double frameDelaySeconds() {
            return frameDelaySeconds;
        }

        public FramePlan framePlan() {
            return framePlan;
        }

        public int preDelayRetraces() {
            return preDelayRetraces;
        }

        public FrameComposition composition() {
            return composition;
        }

        public AnimEffect effect() {
            return effect;
        }

        public boolean switchToMode13OnReveal() {
            return switchToMode13OnReveal;
        }

        public boolean fadeInCountsTowardsFirstFrame() {
            return fadeInCountsTowardsFirstFrame;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof PlayAnimation that)) {
                return false;
            }
            return Double.compare(frameDelaySeconds, that.frameDelaySeconds) == 0
                    && preDelayRetraces == that.preDelayRetraces
                    && switchToMode13OnReveal == that.switchToMode13OnReveal
                    && fadeInCountsTowardsFirstFrame == that.fadeInCountsTowardsFirstFrame
                    && anim.equals(that.anim)
                    && Objects.equals(palette, that.palette)
                    && trigger.equals(that.trigger)
                    && framePlan.equals(that.framePlan)
                    && composition == that.composition
                    && effect == that.effect;
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    anim,
                    palette,
                    trigger,
                    frameDelaySeconds,
                    framePlan,
                    preDelayRetraces,
                    composition,
                    effect,
                    switchToMode13OnReveal,
                    fadeInCountsTowardsFirstFrame);
        }

        @Override
        public String toString() {
            return "PlayAnimation[anim="
                    + anim
                    + ", palette="
                    + palette
                    + ", trigger="
                    + trigger
                    + ", frameDelaySeconds="
                    + frameDelaySeconds
                    + ", framePlan="
                    + framePlan
                    + ", preDelayRetraces="
                    + preDelayRetraces
                    + ", composition="
                    + composition
                    + ", effect="
                    + effect
                    + ", switchToMode13OnReveal="
                    + switchToMode13OnReveal
                    + ", fadeInCountsTowardsFirstFrame="
                    + fadeInCountsTowardsFirstFrame
                    + "]";
        }

        /** Mutable builder enforcing {@link PlayAnimation} invariants before construction. */
        public static final class Builder {
            private final AnimAsset anim;
            private PictureAsset palette;
            private CueTrigger trigger = CueTrigger.IMMEDIATE;
            private double frameDelaySeconds;
            private boolean delayConfigured;
            private FramePlan framePlan;
            private int preDelayRetraces;
            private FrameComposition composition = FrameComposition.PREVIOUS_FRAME;
            private AnimEffect effect = AnimEffect.NONE;
            private boolean switchToMode13OnReveal;
            private boolean fadeInCountsTowardsFirstFrame;

            private Builder(AnimAsset anim) {
                this.anim = Objects.requireNonNull(anim, "anim");
            }

            /** Sets an accompanying typed palette picture to load and fade in over 5 retraces on reveal. */
            public Builder palette(PictureAsset palette) {
                this.palette = Objects.requireNonNull(palette, "palette");
                return this;
            }

            /** Sets the trigger cue in natural 1-based {@code (order, row)} order. */
            public Builder at(int order, int row) {
                this.trigger = CueTrigger.at(order, row);
                return this;
            }

            /** Sets the per-frame delay in milliseconds. */
            public Builder frameDelayMillis(int millis) {
                if (millis <= 0) {
                    throw new IllegalArgumentException("frameDelayMillis must be positive: " + millis);
                }
                this.frameDelaySeconds = millis / 1000.0;
                this.delayConfigured = true;
                return this;
            }

            /** Sets the per-frame delay in vertical retraces. */
            public Builder frameDelayRetraces(int retraces) {
                if (retraces <= 0) {
                    throw new IllegalArgumentException("frameDelayRetraces must be positive: " + retraces);
                }
                this.frameDelaySeconds = retraces * OpeningTimeline.RETRACE_SECONDS;
                this.delayConfigured = true;
                return this;
            }

            /** Sets which animation frames are displayed. */
            public Builder framePlan(FramePlan framePlan) {
                this.framePlan = Objects.requireNonNull(framePlan, "framePlan");
                return this;
            }

            /** Sets an additional wait in vertical retraces after {@link #trigger(CueTrigger)} before revealing. */
            public Builder preDelayRetraces(int preDelayRetraces) {
                if (preDelayRetraces < 0) {
                    throw new IllegalArgumentException("preDelayRetraces must be non-negative: " + preDelayRetraces);
                }
                this.preDelayRetraces = preDelayRetraces;
                return this;
            }

            /** Sets frame decoding composition strategy. */
            public Builder composition(FrameComposition composition) {
                this.composition = Objects.requireNonNull(composition, "composition");
                return this;
            }

            /** Sets an optional special effect synchronised to animation playback. */
            public Builder effect(AnimEffect effect) {
                this.effect = Objects.requireNonNull(effect, "effect");
                return this;
            }

            /** Switches back to a cleared Mode 13h surface right before presenting frame 0. */
            public Builder switchToMode13OnReveal() {
                this.switchToMode13OnReveal = true;
                return this;
            }

            /** Counts the 5-retrace palette fade-in towards frame 0's display duration. */
            public Builder fadeInCountsTowardsFirstFrame() {
                this.fadeInCountsTowardsFirstFrame = true;
                return this;
            }

            /** Validates invariants and constructs the immutable {@link PlayAnimation}. */
            public PlayAnimation build() {
                if (!delayConfigured) {
                    throw new IllegalStateException("Frame delay must be configured for " + anim);
                }
                if (framePlan == null) {
                    throw new IllegalStateException("Frame plan must be configured for " + anim);
                }
                if (fadeInCountsTowardsFirstFrame && palette == null) {
                    throw new IllegalStateException("fadeInCountsTowardsFirstFrame requires a palette for " + anim);
                }
                if (framePlan instanceof FramePlan.FrameRange && composition != FrameComposition.PREVIOUS_FRAME) {
                    throw new IllegalStateException("FrameRange requires PREVIOUS_FRAME composition for " + anim);
                }
                if (framePlan instanceof FramePlan.FrameSequence && palette != null) {
                    throw new IllegalStateException("FrameSequence does not support a separate palette for " + anim);
                }
                if (framePlan instanceof FramePlan.FrameSequence && effect != AnimEffect.NONE) {
                    throw new IllegalStateException("FrameSequence does not support special effects for " + anim);
                }
                if (framePlan instanceof FramePlan.FrameSequence && composition != FrameComposition.FIRST_FRAME) {
                    throw new IllegalStateException("FrameSequence requires FIRST_FRAME composition for " + anim);
                }
                if (framePlan instanceof FramePlan.FrameSequence && switchToMode13OnReveal) {
                    throw new IllegalStateException(
                            "FrameSequence does not support switchToMode13OnReveal for " + anim);
                }
                return new PlayAnimation(this);
            }
        }
    }
}
