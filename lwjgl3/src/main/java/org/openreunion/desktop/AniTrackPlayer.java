package org.openreunion.desktop;

import java.util.List;
import java.util.Objects;
import org.openreunion.media.presentation.IndexedPicture;

/**
 * Reusable {@code 60 Hz} tick-paced frame cursor for {@code SpidyAnim} ({@code .ANI}) {@link IndexedPicture} sequences.
 *
 * <p>Operates strictly on {@link IndexedPicture} lists supplied through {@code MediaRoleRepository} rather than
 * touching format decoders directly, supporting forward, reverse, target-seeking, and looping playback.
 */
final class AniTrackPlayer {
    private enum PlaybackMode {
        STOPPED,
        TO_TARGET,
        LOOP
    }

    private final int frameCount;
    private final int ticksPerFrame;
    private int currentFrame;
    private int targetFrame;
    private int tickInFrame;
    private PlaybackMode mode = PlaybackMode.STOPPED;

    AniTrackPlayer(int frameCount, int ticksPerFrame, int initialFrame) {
        if (frameCount < 1) {
            throw new IllegalArgumentException("frameCount must be positive: " + frameCount);
        }
        if (ticksPerFrame < 1) {
            throw new IllegalArgumentException("ticksPerFrame must be positive: " + ticksPerFrame);
        }
        validateFrameIndex(initialFrame, frameCount);
        this.frameCount = frameCount;
        this.ticksPerFrame = ticksPerFrame;
        this.currentFrame = initialFrame;
        this.targetFrame = initialFrame;
    }

    /** Creates an {@link AniTrackPlayer} sized to an already decoded {@link IndexedPicture} sequence. */
    static AniTrackPlayer forFrames(List<IndexedPicture> frames, int ticksPerFrame, int initialFrame) {
        Objects.requireNonNull(frames, "frames");
        return new AniTrackPlayer(frames.size(), ticksPerFrame, initialFrame);
    }

    /** Immediately snaps to {@code frameIndex} and stops playback. */
    void jumpTo(int frameIndex) {
        validateFrameIndex(frameIndex, frameCount);
        currentFrame = frameIndex;
        targetFrame = frameIndex;
        tickInFrame = 0;
        mode = PlaybackMode.STOPPED;
    }

    /** Plays forwards or backwards at {@link #ticksPerFrame()} until reaching {@code targetFrameIndex}. */
    void playTo(int targetFrameIndex) {
        validateFrameIndex(targetFrameIndex, frameCount);
        targetFrame = targetFrameIndex;
        tickInFrame = 0;
        if (currentFrame == targetFrame) {
            mode = PlaybackMode.STOPPED;
        } else {
            mode = PlaybackMode.TO_TARGET;
        }
    }

    /** Plays forward from the current frame to the last frame ({@code frameCount - 1}). */
    void playForward() {
        playTo(frameCount - 1);
    }

    /** Plays backwards from the current frame to frame {@code 0}. */
    void playReverse() {
        playTo(0);
    }

    /** Plays forward continuously from the current frame, wrapping around {@code frameCount}. */
    void playLooping() {
        targetFrame = frameCount - 1;
        tickInFrame = 0;
        mode = frameCount == 1 ? PlaybackMode.STOPPED : PlaybackMode.LOOP;
    }

    /** Halts playback at {@link #currentFrame()}. */
    void stop() {
        targetFrame = currentFrame;
        tickInFrame = 0;
        mode = PlaybackMode.STOPPED;
    }

    /** Advances playback by one {@code 60 Hz} tick and returns {@code true} if the frame index changed. */
    boolean advanceOneTick() {
        if (mode == PlaybackMode.STOPPED) {
            return false;
        }
        tickInFrame++;
        if (tickInFrame < ticksPerFrame) {
            return false;
        }
        tickInFrame = 0;
        if (mode == PlaybackMode.LOOP) {
            currentFrame = (currentFrame + 1) % frameCount;
            return true;
        }
        if (currentFrame == targetFrame) {
            mode = PlaybackMode.STOPPED;
            return false;
        }
        currentFrame += Integer.compare(targetFrame, currentFrame);
        if (currentFrame == targetFrame) {
            mode = PlaybackMode.STOPPED;
        }
        return true;
    }

    boolean isPlaying() {
        return mode != PlaybackMode.STOPPED;
    }

    boolean isAtTarget() {
        return mode != PlaybackMode.LOOP && currentFrame == targetFrame;
    }

    int currentFrame() {
        return currentFrame;
    }

    int frameCount() {
        return frameCount;
    }

    /** Returns the safely clamped {@link IndexedPicture} matching {@link #currentFrame()} from {@code frames}. */
    IndexedPicture selectFrame(List<IndexedPicture> frames) {
        Objects.requireNonNull(frames, "frames");
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("frames must not be empty");
        }
        int clamped = Math.clamp(currentFrame, 0, frames.size() - 1);
        return frames.get(clamped);
    }

    private static void validateFrameIndex(int frameIndex, int frameCount) {
        if (frameIndex < 0 || frameIndex >= frameCount) {
            throw new IndexOutOfBoundsException("Frame index " + frameIndex + " out of range 0.." + (frameCount - 1));
        }
    }
}
