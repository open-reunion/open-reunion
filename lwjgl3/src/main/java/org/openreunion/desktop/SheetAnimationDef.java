package org.openreunion.desktop;

import java.util.Objects;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;

/**
 * Declarative definition for a sprite-sheet animation composited into the canonical {@code 320x200} canvas.
 *
 * <p>Groups sheet layout ({@link SheetGrid}), canvas destination &amp; masking ({@link BlitTarget}), and {@code 60 Hz}
 * cycle pacing ({@link TrackPacing}) so renderers never compute ad-hoc frame offsets or modulo timing.
 */
record SheetAnimationDef(SheetGrid grid, BlitTarget target, TrackPacing pacing) {
    SheetAnimationDef {
        Objects.requireNonNull(grid, "grid");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(pacing, "pacing");
    }

    /** Frame progression pattern across active playback. */
    enum CycleMode {
        LOOP,
        PING_PONG,
        PING_PONG_HOLD_PEAK,
        ONE_SHOT
    }

    /** Sprite-sheet source grid geometry with optional column and row separator gaps. */
    record SheetGrid(
            PictureAsset asset,
            int baseX,
            int baseY,
            int width,
            int height,
            int colGap,
            int rowGap,
            int frames,
            int framesPerRow) {
        SheetGrid {
            Objects.requireNonNull(asset, "asset");
            if (baseX < 0 || baseY < 0) {
                throw new IllegalArgumentException("Sheet origin must be non-negative: " + baseX + "," + baseY);
            }
            if (width < 1 || height < 1) {
                throw new IllegalArgumentException("Frame size must be positive: " + width + "x" + height);
            }
            if (colGap < 0 || rowGap < 0) {
                throw new IllegalArgumentException("Grid gaps must be non-negative: " + colGap + "," + rowGap);
            }
            if (frames < 1 || framesPerRow < 1) {
                throw new IllegalArgumentException(
                        "Frame counts must be positive: frames=" + frames + ", framesPerRow=" + framesPerRow);
            }
        }

        /** Creates a plain builder for a sprite sheet backed by a typed {@link PictureAsset}. */
        static Builder builder(PictureAsset asset) {
            return new Builder(asset);
        }

        /** Returns the source X coordinate in pixels for zero-based {@code frameIndex}. */
        int sourceX(int frameIndex) {
            validateFrameIndex(frameIndex);
            return baseX + ((frameIndex % framesPerRow) * (width + colGap));
        }

        /** Returns the source Y coordinate in pixels for zero-based {@code frameIndex}. */
        int sourceY(int frameIndex) {
            validateFrameIndex(frameIndex);
            return baseY + ((frameIndex / framesPerRow) * (height + rowGap));
        }

        /** Returns {@code true} when every frame {@code 0..frames-1} fits inside {@code picture}. */
        boolean fitsIn(IndexedPicture picture) {
            Objects.requireNonNull(picture, "picture");
            for (int f = 0; f < frames; f++) {
                int sx = sourceX(f);
                int sy = sourceY(f);
                if (sx + width > picture.width() || sy + height > picture.height()) {
                    return false;
                }
            }
            return true;
        }

        private void validateFrameIndex(int frameIndex) {
            if (frameIndex < 0 || frameIndex >= frames) {
                throw new IndexOutOfBoundsException("Frame index " + frameIndex + " out of range 0.." + (frames - 1));
            }
        }

        /** Validated builder for {@link SheetGrid}. */
        static final class Builder {
            private final PictureAsset asset;
            private int baseX;
            private int baseY;
            private int width;
            private int height;
            private int colGap;
            private int rowGap;
            private int frames;
            private int framesPerRow;
            private boolean framesPerRowSet;

            private Builder(PictureAsset asset) {
                this.asset = Objects.requireNonNull(asset, "asset");
            }

            Builder origin(int baseX, int baseY) {
                this.baseX = baseX;
                this.baseY = baseY;
                return this;
            }

            Builder frameSize(int width, int height) {
                this.width = width;
                this.height = height;
                return this;
            }

            Builder gaps(int colGap, int rowGap) {
                this.colGap = colGap;
                this.rowGap = rowGap;
                return this;
            }

            Builder frameCount(int frames) {
                this.frames = frames;
                return this;
            }

            Builder framesPerRow(int framesPerRow) {
                this.framesPerRow = framesPerRow;
                this.framesPerRowSet = true;
                return this;
            }

            SheetGrid build() {
                int effectiveFramesPerRow = framesPerRowSet ? framesPerRow : frames;
                return new SheetGrid(asset, baseX, baseY, width, height, colGap, rowGap, frames, effectiveFramesPerRow);
            }
        }
    }

    /** Destination coordinates, palette shift, transparency key, and optional frame-0 draw suppression. */
    record BlitTarget(int dstX, int dstY, int transparentKey, int paletteOffset, boolean skipFrameZero) {
        BlitTarget {
            if (transparentKey < -1 || transparentKey > 255) {
                throw new IllegalArgumentException("transparentKey must be -1 or 0..255: " + transparentKey);
            }
            if (paletteOffset < 0 || paletteOffset > 255) {
                throw new IllegalArgumentException("paletteOffset must be in 0..255: " + paletteOffset);
            }
        }

        static BlitTarget opaque(int dstX, int dstY, int paletteOffset) {
            return new BlitTarget(dstX, dstY, -1, paletteOffset, false);
        }

        static BlitTarget keyed(int dstX, int dstY, int paletteOffset, int transparentKey) {
            if (transparentKey < 0 || transparentKey > 255) {
                throw new IllegalArgumentException("transparentKey must be in 0..255: " + transparentKey);
            }
            return new BlitTarget(dstX, dstY, transparentKey, paletteOffset, false);
        }

        BlitTarget withSkipFrameZero() {
            return new BlitTarget(dstX, dstY, transparentKey, paletteOffset, true);
        }

        boolean isOpaque() {
            return transparentKey < 0;
        }
    }

    /** {@code 60 Hz} tick pacing, cycle shape, initial entry stagger, and post-cycle idle pause. */
    record TrackPacing(int ticksPerFrame, CycleMode cycleMode, int initialDelayTicks, int idlePauseTicks) {
        TrackPacing {
            Objects.requireNonNull(cycleMode, "cycleMode");
            if (ticksPerFrame < 1) {
                throw new IllegalArgumentException("ticksPerFrame must be positive: " + ticksPerFrame);
            }
            if (initialDelayTicks < 0 || idlePauseTicks < 0) {
                throw new IllegalArgumentException(
                        "Delay and pause ticks must be non-negative: " + initialDelayTicks + "," + idlePauseTicks);
            }
            if (cycleMode == CycleMode.ONE_SHOT && idlePauseTicks > 0) {
                throw new IllegalArgumentException("ONE_SHOT pacing cannot specify positive idlePauseTicks");
            }
        }

        static TrackPacing loop(int ticksPerFrame) {
            return new TrackPacing(ticksPerFrame, CycleMode.LOOP, 0, 0);
        }

        static TrackPacing oneShot(int ticksPerFrame) {
            return new TrackPacing(ticksPerFrame, CycleMode.ONE_SHOT, 0, 0);
        }

        static Builder builder(CycleMode cycleMode, int ticksPerFrame) {
            return new Builder(cycleMode, ticksPerFrame);
        }

        /** Validated builder for {@link TrackPacing}. */
        static final class Builder {
            private final CycleMode cycleMode;
            private final int ticksPerFrame;
            private int initialDelayTicks;
            private int idlePauseTicks;

            private Builder(CycleMode cycleMode, int ticksPerFrame) {
                this.cycleMode = Objects.requireNonNull(cycleMode, "cycleMode");
                this.ticksPerFrame = ticksPerFrame;
            }

            Builder initialDelayTicks(int initialDelayTicks) {
                this.initialDelayTicks = initialDelayTicks;
                return this;
            }

            Builder idlePauseTicks(int idlePauseTicks) {
                this.idlePauseTicks = idlePauseTicks;
                return this;
            }

            TrackPacing build() {
                return new TrackPacing(ticksPerFrame, cycleMode, initialDelayTicks, idlePauseTicks);
            }
        }
    }

    /** Composites {@code frameIndex} from {@code sheet} onto {@code canvas} at {@link BlitTarget} coordinates. */
    void blitFrame(IndexedCanvas canvas, IndexedPicture sheet, int frameIndex) {
        blitFrameAt(canvas, sheet, frameIndex, target.dstX(), target.dstY());
    }

    /** Composites {@code frameIndex} from {@code sheet} onto {@code canvas} at explicit destination coordinates. */
    void blitFrameAt(IndexedCanvas canvas, IndexedPicture sheet, int frameIndex, int dstX, int dstY) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(sheet, "sheet");
        if (target.skipFrameZero() && frameIndex == 0) {
            return;
        }
        int sx = grid.sourceX(frameIndex);
        int sy = grid.sourceY(frameIndex);
        if (sx + grid.width() > sheet.width() || sy + grid.height() > sheet.height()) {
            return;
        }
        if (target.isOpaque()) {
            canvas.blitOpaque(sheet, sx, sy, grid.width(), grid.height(), dstX, dstY, target.paletteOffset());
        } else {
            canvas.blitKeyed(
                    sheet,
                    sx,
                    sy,
                    grid.width(),
                    grid.height(),
                    dstX,
                    dstY,
                    target.paletteOffset(),
                    target.transparentKey());
        }
    }
}
