package org.openreunion.desktop.cutscene.classic;

import org.openreunion.desktop.cutscene.CutsceneVisualBackend;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Classic VGA presenter bridge decoupling {@link ClassicCutsceneVisualBackend} from the desktop GPU presenter.
 *
 * <p>Exposes the shared Mode 13h canvas, live VGA DAC, logical-to-scene viewport projection, and CPU-staged frame
 * presentation for classic Mode 13h ({@code 320x200}) and Mode 12h ({@code 640x480}) playback. Used solely by
 * {@link ClassicOpeningCutscene#createController}; alternate HD or GPU {@link CutsceneVisualBackend} implementations
 * render directly and do not depend on this interface.
 */
public interface ClassicCutsceneDisplayPort {
    /** Optional CPU RGBA8888 overlay callback executed directly on the staged buffer before upload. */
    @FunctionalInterface
    interface RgbaOverlayBlender {
        /** Blends overlay pixels directly into the {@code width x height} RGBA8888 destination buffer. */
        void blend(byte[] rgba, int width, int height);
    }

    /** Returns the shared {@code 320x200} Mode 13h indexed canvas owned by the host. */
    IndexedCanvas mode13Canvas();

    /** Returns the shared 256-entry 6-bit VGA DAC owned by the host. */
    VgaDac dac();

    /** Maps logical window coordinates into active scene space using the host's scaling policy and HiDPI ratio. */
    SceneViewport activeLogicalViewport(
            int sceneWidth,
            int sceneHeight,
            int logicalWidth,
            int logicalHeight,
            int framebufferWidth,
            int framebufferHeight);

    /** Presents the active Mode 13h canvas without an overlay. */
    void presentMode13(String sceneKey, int framebufferWidth, int framebufferHeight);

    /** Presents the active Mode 13h canvas after applying {@code overlay} to the staged RGBA8888 buffer. */
    void presentMode13(String sceneKey, int framebufferWidth, int framebufferHeight, RgbaOverlayBlender overlay);

    /** Presents {@code mode12Canvas} without an overlay. */
    void presentMode12(String sceneKey, Mode12Canvas mode12Canvas, int framebufferWidth, int framebufferHeight);

    /** Presents {@code mode12Canvas} after applying {@code overlay} to the staged RGBA8888 buffer. */
    void presentMode12(
            String sceneKey,
            Mode12Canvas mode12Canvas,
            int framebufferWidth,
            int framebufferHeight,
            RgbaOverlayBlender overlay);
}
