package org.openreunion.desktop.cutscene;

import org.openreunion.i18n.TextCatalogue;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Outer lifecycle, input, geometry, and rendering contract for the full-screen opening cutscene consumed by the desktop
 * shell.
 *
 * <p>Allows swapping the entire opening presentation (for example, between the timeline-driven
 * {@link OpeningIntroController} and a standalone video player) behind a single shell seam. {@link AdmittedMediaSet} is
 * passed to {@link #start(AdmittedMediaSet)} so implementations can verify required admitted media members upfront.
 */
public interface OpeningCutscenePresentation {
    /** Validates required cutscene assets for {@code mediaSet} and begins playback. */
    void start(AdmittedMediaSet mediaSet);

    /** Immediately halts active playback, stops cutscene audio, and resets transient visual state. */
    void stop();

    /**
     * Advances active playback by {@code deltaSeconds}.
     *
     * @return {@code true} when playback just finished (naturally or after a skip fadeout)
     */
    boolean update(double deltaSeconds);

    /** Processes logical pointer state using viewport dimensions as both logical and framebuffer sizes. */
    void observePointer(
            int pressedButtons, boolean windowHovered, double logicalX, double logicalY, int viewportW, int viewportH);

    /**
     * Processes pointer state in logical window coordinates using physical framebuffer dimensions so whole-pixel
     * scaling policies map hits accurately on HiDPI displays.
     */
    void observePointer(
            int pressedButtons,
            boolean windowHovered,
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH,
            int framebufferW,
            int framebufferH);

    /** Disarms click release-then-press gating and clears hover highlights while the Settings overlay is open. */
    void disarmPointerForSettingsOverlay();

    /** Handles {@code Esc} by starting (or promoting) a fadeout directly back to the entry menu. */
    void onEscapePressed();

    /** Renders the active cutscene frame into a framebuffer of size {@code framebufferWidth x framebufferHeight}. */
    void render(int framebufferWidth, int framebufferHeight);

    /** Returns {@code true} while the opening cutscene (or its skip fadeout) is active. */
    boolean isActive();

    /** Returns the active logical scene width in pixels. */
    int sceneWidth();

    /** Returns the active logical scene height in pixels. */
    int sceneHeight();

    /**
     * Maps logical window coordinates into the active scene space using the backend's scaling policy and HiDPI ratio.
     */
    SceneViewport activeLogicalViewport(
            int logicalWidth, int logicalHeight, int framebufferWidth, int framebufferHeight);

    /** Returns the skip pill label matching the active cutscene phase. */
    SkipPromptKind activePromptKind();

    /** Updates the localised {@link TextCatalogue} used for chapter-skip overlays during playback. */
    default void setTextCatalogue(TextCatalogue textCatalogue) {}

    /** Releases any backend-owned resources after halting active playback. */
    default void dispose() {
        stop();
    }
}
