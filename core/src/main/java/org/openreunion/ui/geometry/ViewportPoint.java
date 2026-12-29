package org.openreunion.ui.geometry;

/** Continuous coordinate in logical viewport space (top-left origin). */
public record ViewportPoint(double x, double y) {
    public ViewportPoint {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Viewport coordinates must be finite: (" + x + ", " + y + ")");
        }
    }
}
