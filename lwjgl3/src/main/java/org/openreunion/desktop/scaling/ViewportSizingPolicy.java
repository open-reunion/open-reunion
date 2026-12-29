package org.openreunion.desktop.scaling;

import org.openreunion.ui.geometry.SceneViewport;

/** Computes physical blit bounds and synchronised logical pointer bounds for a canonical scene surface. */
public interface ViewportSizingPolicy {
    /** Computes centred target bounds in physical framebuffer pixels. */
    SceneViewport physicalViewport(int sceneWidth, int sceneHeight, int framebufferW, int framebufferH);

    /**
     * Computes synchronised target bounds in logical GLFW window coordinates, accounting for HiDPI framebuffer ratios
     * when physical placement snaps to whole-pixel steps.
     */
    SceneViewport logicalViewport(
            int sceneWidth, int sceneHeight, int logicalW, int logicalH, int framebufferW, int framebufferH);
}
