package org.openreunion.ui.geometry;

import java.util.Optional;

/**
 * Single centred uniform scaling transform between a fixed logical scene canvas and a window viewport.
 *
 * <p>Uses top-left origin coordinates in both spaces. Rejects zero-extent viewports, non-finite coordinates,
 * letterbox/pillarbox margins, and exclusive right/bottom scene edges when mapping pointer positions to scene space.
 */
public final class SceneViewport {
    private final int sceneWidth;
    private final int sceneHeight;
    private final double scaleX;
    private final double scaleY;
    private final double scaledWidth;
    private final double scaledHeight;
    private final double offsetX;
    private final double offsetY;

    /** Creates a centred uniform viewport mapping for {@code sceneWidth x sceneHeight}. */
    public SceneViewport(int sceneWidth, int sceneHeight, double viewportWidth, double viewportHeight) {
        if (sceneWidth < 1 || sceneHeight < 1) {
            throw new IllegalArgumentException("Scene dimensions must be positive: " + sceneWidth + "x" + sceneHeight);
        }
        if (!Double.isFinite(viewportWidth)
                || !Double.isFinite(viewportHeight)
                || viewportWidth < 0.0
                || viewportHeight < 0.0) {
            throw new IllegalArgumentException(
                    "Viewport dimensions must be finite and non-negative: " + viewportWidth + "x" + viewportHeight);
        }
        this.sceneWidth = sceneWidth;
        this.sceneHeight = sceneHeight;
        if (viewportWidth > 0.0 && viewportHeight > 0.0) {
            double uniformScale = Math.min(viewportWidth / sceneWidth, viewportHeight / sceneHeight);
            this.scaleX = uniformScale;
            this.scaleY = uniformScale;
            this.scaledWidth = sceneWidth * uniformScale;
            this.scaledHeight = sceneHeight * uniformScale;
            this.offsetX = (viewportWidth - this.scaledWidth) * 0.5;
            this.offsetY = (viewportHeight - this.scaledHeight) * 0.5;
        } else {
            this.scaleX = 0.0;
            this.scaleY = 0.0;
            this.scaledWidth = 0.0;
            this.scaledHeight = 0.0;
            this.offsetX = 0.0;
            this.offsetY = 0.0;
        }
    }

    private SceneViewport(
            int sceneWidth,
            int sceneHeight,
            double viewportWidth,
            double viewportHeight,
            double scaleX,
            double scaleY,
            double scaledWidth,
            double scaledHeight,
            double offsetX,
            double offsetY) {
        this.sceneWidth = sceneWidth;
        this.sceneHeight = sceneHeight;
        this.scaleX = scaleX;
        this.scaleY = scaleY;
        this.scaledWidth = scaledWidth;
        this.scaledHeight = scaledHeight;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
    }

    /**
     * Creates a viewport mapping with explicit offsets and per-axis scales, used to keep integer-scaled physical bounds
     * and DPI-projected logical pointer bounds synchronised.
     */
    public static SceneViewport withExplicitBounds(
            int sceneWidth,
            int sceneHeight,
            double viewportWidth,
            double viewportHeight,
            double offsetX,
            double offsetY,
            double scaleX,
            double scaleY) {
        if (sceneWidth < 1 || sceneHeight < 1) {
            throw new IllegalArgumentException("Scene dimensions must be positive: " + sceneWidth + "x" + sceneHeight);
        }
        if (!Double.isFinite(viewportWidth)
                || !Double.isFinite(viewportHeight)
                || viewportWidth < 0.0
                || viewportHeight < 0.0) {
            throw new IllegalArgumentException(
                    "Viewport dimensions must be finite and non-negative: " + viewportWidth + "x" + viewportHeight);
        }
        if (viewportWidth == 0.0 || viewportHeight == 0.0) {
            return new SceneViewport(sceneWidth, sceneHeight, viewportWidth, viewportHeight);
        }
        if (!Double.isFinite(offsetX)
                || !Double.isFinite(offsetY)
                || offsetX < 0.0
                || offsetY < 0.0
                || !Double.isFinite(scaleX)
                || !Double.isFinite(scaleY)
                || scaleX <= 0.0
                || scaleY <= 0.0) {
            throw new IllegalArgumentException(
                    "Explicit viewport bounds require non-negative finite offsets and positive scales");
        }
        double scaledW = sceneWidth * scaleX;
        double scaledH = sceneHeight * scaleY;
        if (offsetX + scaledW > viewportWidth + 1e-4 || offsetY + scaledH > viewportHeight + 1e-4) {
            throw new IllegalArgumentException("Explicit viewport bounds exceed target viewport dimensions");
        }
        return new SceneViewport(
                sceneWidth,
                sceneHeight,
                viewportWidth,
                viewportHeight,
                scaleX,
                scaleY,
                scaledW,
                scaledH,
                offsetX,
                offsetY);
    }

    public int sceneWidth() {
        return sceneWidth;
    }

    public int sceneHeight() {
        return sceneHeight;
    }

    /** Returns {@code true} when both viewport extents are strictly positive. */
    public boolean hasPositiveExtent() {
        return scaleX > 0.0 && scaleY > 0.0;
    }

    public double scale() {
        return Math.min(scaleX, scaleY);
    }

    public double scaleX() {
        return scaleX;
    }

    public double scaleY() {
        return scaleY;
    }

    public double scaledWidth() {
        return scaledWidth;
    }

    public double scaledHeight() {
        return scaledHeight;
    }

    public double offsetX() {
        return offsetX;
    }

    public double offsetY() {
        return offsetY;
    }

    /** Maps a finite scene-space position into logical viewport coordinates. */
    public ViewportPoint sceneToViewport(double sceneX, double sceneY) {
        if (!hasPositiveExtent()) {
            throw new IllegalStateException("Cannot project scene coordinates onto a zero-extent viewport");
        }
        if (!Double.isFinite(sceneX) || !Double.isFinite(sceneY)) {
            throw new IllegalArgumentException("Scene coordinates must be finite: (" + sceneX + ", " + sceneY + ")");
        }
        return new ViewportPoint(offsetX + (sceneX * scaleX), offsetY + (sceneY * scaleY));
    }

    /**
     * Inverse-maps a top-down logical viewport point into discrete {@code 0..sceneWidth-1 x 0..sceneHeight-1} scene
     * coordinates, returning empty for zero extents, non-finite inputs, letterbox margins, and exclusive edges.
     */
    public Optional<ScenePoint> viewportToScene(double viewportX, double viewportY) {
        if (!hasPositiveExtent() || !Double.isFinite(viewportX) || !Double.isFinite(viewportY)) {
            return Optional.empty();
        }
        if (viewportX < offsetX
                || viewportX >= offsetX + scaledWidth
                || viewportY < offsetY
                || viewportY >= offsetY + scaledHeight) {
            return Optional.empty();
        }
        double sx = (viewportX - offsetX) / scaleX;
        double sy = (viewportY - offsetY) / scaleY;
        if (sx < 0.0 || sx >= sceneWidth || sy < 0.0 || sy >= sceneHeight) {
            return Optional.empty();
        }
        return Optional.of(new ScenePoint((int) Math.floor(sx), (int) Math.floor(sy)));
    }
}
