package org.openreunion.desktop.scaling;

import org.openreunion.ui.geometry.SceneViewport;

/** Centred uniform aspect-preserving viewport fitting any positive window size. */
public enum UniformViewportPolicy implements ViewportSizingPolicy {
    INSTANCE;

    @Override
    public SceneViewport physicalViewport(int sceneWidth, int sceneHeight, int framebufferW, int framebufferH) {
        return new SceneViewport(sceneWidth, sceneHeight, Math.max(1, framebufferW), Math.max(1, framebufferH));
    }

    @Override
    public SceneViewport logicalViewport(
            int sceneWidth, int sceneHeight, int logicalW, int logicalH, int framebufferW, int framebufferH) {
        return new SceneViewport(sceneWidth, sceneHeight, Math.max(1, logicalW), Math.max(1, logicalH));
    }
}
