package org.openreunion.media.presentation;

import java.util.List;
import java.util.Objects;

/**
 * Immutable horizontal-span cutout mask derived from a {@code 320x151} interface picture or an analytic fallback.
 *
 * <p>Spans cover picture-local coordinates {@code [x .. x + width - 1]} on row {@code y}. When source artwork fails
 * geometric sanity checks, {@link #isSyntheticFallback()} reports {@code true}.
 */
public final class PicMask {
    /** Contiguous horizontal span covering {@code [x .. x + width - 1]} on picture-local row {@code y}. */
    public record RowSpan(int y, int x, int width) {
        public RowSpan {
            if (y < 0) {
                throw new IllegalArgumentException("Row span y must be non-negative: " + y);
            }
            if (x < 0) {
                throw new IllegalArgumentException("Row span x must be non-negative: " + x);
            }
            if (width <= 0) {
                throw new IllegalArgumentException("Row span width must be positive: " + width);
            }
        }
    }

    private final int width;
    private final int height;
    private final List<RowSpan> rowSpans;
    private final boolean syntheticFallback;
    private final int pixelCount;

    /** Constructs a validated immutable cutout mask with a defensive copy of {@code rowSpans}. */
    public PicMask(int width, int height, List<RowSpan> rowSpans, boolean syntheticFallback) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Mask dimensions must be positive: " + width + "x" + height);
        }
        Objects.requireNonNull(rowSpans, "rowSpans");
        List<RowSpan> copy = List.copyOf(rowSpans);
        long totalPixels = 0;
        for (RowSpan span : copy) {
            if (span.y() >= height || (long) span.x() + span.width() > width) {
                throw new IllegalArgumentException("Row span out of mask bounds " + width + "x" + height + ": " + span);
            }
            totalPixels = Math.addExact(totalPixels, span.width());
        }
        if (totalPixels > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Mask pixel count exceeds int range: " + totalPixels);
        }
        this.width = width;
        this.height = height;
        this.rowSpans = copy;
        this.syntheticFallback = syntheticFallback;
        this.pixelCount = (int) totalPixels;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** Returns an unmodifiable list of picture-local horizontal spans. */
    public List<RowSpan> rowSpans() {
        return rowSpans;
    }

    /** Returns the sum of pixel widths across {@link #rowSpans()}. */
    public int pixelCount() {
        return pixelCount;
    }

    /** Returns {@code true} when generated from an analytic fallback rather than admitted artwork. */
    public boolean isSyntheticFallback() {
        return syntheticFallback;
    }

    /** Returns {@code true} when picture-local coordinate {@code (x, y)} lies inside any span. */
    public boolean contains(int x, int y) {
        if (x < 0 || x >= width || y < 0 || y >= height) {
            return false;
        }
        for (RowSpan span : rowSpans) {
            if (span.y() == y && x >= span.x() && (x - span.x()) < span.width()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof PicMask that)) {
            return false;
        }
        return width == that.width
                && height == that.height
                && syntheticFallback == that.syntheticFallback
                && rowSpans.equals(that.rowSpans);
    }

    @Override
    public int hashCode() {
        return Objects.hash(width, height, rowSpans, syntheticFallback);
    }

    @Override
    public String toString() {
        return "PicMask[width=" + width
                + ", height=" + height
                + ", rowSpans=" + rowSpans.size()
                + ", pixelCount=" + pixelCount
                + ", syntheticFallback=" + syntheticFallback
                + "]";
    }
}
