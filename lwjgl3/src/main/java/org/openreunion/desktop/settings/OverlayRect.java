package org.openreunion.desktop.settings;

import java.util.Objects;

/** Axis-aligned rectangle in top-left logical viewport coordinates for Settings overlay hit-testing and drawing. */
public record OverlayRect(float x, float y, float width, float height) {
    public OverlayRect {
        if (!Float.isFinite(x)
                || !Float.isFinite(y)
                || !Float.isFinite(width)
                || !Float.isFinite(height)
                || width <= 0.0f
                || height <= 0.0f) {
            throw new IllegalArgumentException(
                    "Invalid overlay rectangle: (" + x + ", " + y + ", " + width + ", " + height + ")");
        }
    }

    /** Returns {@code true} when {@code (px, py)} lies inside this half-open top-left rectangle. */
    public boolean contains(double px, double py) {
        return Double.isFinite(px) && Double.isFinite(py) && px >= x && px < x + width && py >= y && py < y + height;
    }

    /** Returns {@code true} when this rectangle overlaps {@code other} with positive area. */
    public boolean intersects(OverlayRect other) {
        Objects.requireNonNull(other, "other");
        return x < other.x + other.width && x + width > other.x && y < other.y + other.height && y + height > other.y;
    }

    /** Returns horizontal centre X in top-left logical coordinates. */
    public float centreX() {
        return x + (width * 0.5f);
    }

    /** Returns vertical centre Y in top-left logical coordinates. */
    public float centreY() {
        return y + (height * 0.5f);
    }

    /** Converts top-left {@code y} into bottom-up OpenGL viewport Y for height {@code height}. */
    public float bottomUpY(float viewportHeight) {
        return viewportHeight - y - height;
    }
}
