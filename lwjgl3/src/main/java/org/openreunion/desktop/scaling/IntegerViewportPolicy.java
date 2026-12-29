package org.openreunion.desktop.scaling;

import org.openreunion.ui.geometry.SceneViewport;

/**
 * Centred whole-pixel integer scaling policy in physical backbuffer pixels, falling back cleanly to uniform downscale
 * when the physical surface is smaller than the canonical scene.
 */
public enum IntegerViewportPolicy implements ViewportSizingPolicy {
    INSTANCE;

    @Override
    public SceneViewport physicalViewport(int sceneWidth, int sceneHeight, int framebufferW, int framebufferH) {
        validateSceneDimensions(sceneWidth, sceneHeight);
        int safeFbW = Math.max(1, framebufferW);
        int safeFbH = Math.max(1, framebufferH);
        int intScale = Math.min(safeFbW / sceneWidth, safeFbH / sceneHeight);
        if (intScale < 1) {
            return UniformViewportPolicy.INSTANCE.physicalViewport(sceneWidth, sceneHeight, safeFbW, safeFbH);
        }
        double scaledW = (double) sceneWidth * intScale;
        double scaledH = (double) sceneHeight * intScale;
        double offsetX = Math.floor((safeFbW - scaledW) * 0.5);
        double offsetY = Math.floor((safeFbH - scaledH) * 0.5);
        return SceneViewport.withExplicitBounds(
                sceneWidth, sceneHeight, safeFbW, safeFbH, offsetX, offsetY, intScale, intScale);
    }

    @Override
    public SceneViewport logicalViewport(
            int sceneWidth, int sceneHeight, int logicalW, int logicalH, int framebufferW, int framebufferH) {
        validateSceneDimensions(sceneWidth, sceneHeight);
        int safeLw = Math.max(1, logicalW);
        int safeLh = Math.max(1, logicalH);
        int safeFbW = Math.max(1, framebufferW);
        int safeFbH = Math.max(1, framebufferH);
        int intScale = Math.min(safeFbW / sceneWidth, safeFbH / sceneHeight);
        if (intScale < 1) {
            return UniformViewportPolicy.INSTANCE.logicalViewport(
                    sceneWidth, sceneHeight, safeLw, safeLh, safeFbW, safeFbH);
        }
        SceneViewport physical = physicalViewport(sceneWidth, sceneHeight, safeFbW, safeFbH);
        double ratioX = (double) safeLw / safeFbW;
        double ratioY = (double) safeLh / safeFbH;
        return SceneViewport.withExplicitBounds(
                sceneWidth,
                sceneHeight,
                safeLw,
                safeLh,
                physical.offsetX() * ratioX,
                physical.offsetY() * ratioY,
                physical.scale() * ratioX,
                physical.scale() * ratioY);
    }

    private static void validateSceneDimensions(int sceneWidth, int sceneHeight) {
        if (sceneWidth < 1 || sceneHeight < 1) {
            throw new IllegalArgumentException("Scene dimensions must be positive: " + sceneWidth + "x" + sceneHeight);
        }
    }
}
