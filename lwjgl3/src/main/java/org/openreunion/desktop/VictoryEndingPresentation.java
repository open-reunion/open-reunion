package org.openreunion.desktop;

import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;

/**
 * Swappable presentation seam for the full-screen {@code VICTORY_ENDING} sequence, mirroring
 * {@link GroundCombatPresentation} so alternate high-resolution views can replace the classic renderer without altering
 * {@link VictoryStage} progression.
 */
interface VictoryEndingPresentation {
    /** Returns {@code true} when this view composites into the {@code 320x200} indexed canvas. */
    boolean rendersToIndexedCanvas();

    /** Verifies all resources required to present the Victory ending for {@code mediaSet}. */
    void verifyAllResources(MediaRoleRepository repo, AdmittedMediaSet mediaSet);

    /** Composites the active Victory ending stage into the classic {@code 320x200} indexed canvas and DAC. */
    void renderToIndexedCanvas(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            VictoryEndingUiView ui);

    /**
     * Renders directly to the host framebuffer when {@link #rendersToIndexedCanvas()} returns {@code false}.
     *
     * <p>{@code framebufferWidth} and {@code framebufferHeight} are physical framebuffer pixel dimensions (or
     * {@code 320x200} during headless CPU-frame testing). Implementations that touch OpenGL must tolerate calls without
     * an active GL context (for example, by checking {@code Gdx.gl}). The default implementation is a no-op for
     * indexed-canvas views.
     */
    default void renderDirect(
            int framebufferWidth,
            int framebufferHeight,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            VictoryEndingUiView ui) {}

    /**
     * Resets any transient view-owned state when entering or leaving {@code VICTORY_ENDING}, replacing the active
     * session, recovering from media failure, or rebinding admitted media.
     */
    void reset();

    /** Releases any resources owned by this Victory ending presentation view. */
    void dispose();
}
