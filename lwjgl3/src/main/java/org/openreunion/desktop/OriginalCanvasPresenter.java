package org.openreunion.desktop;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.desktop.scaling.DefaultScalingFilterCatalogue;
import org.openreunion.desktop.scaling.GlScalingShaderPipeline;
import org.openreunion.desktop.scaling.ScalingFilterCatalogue;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.scaling.ScalingShaderPipeline;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Owns the canonical {@code 320x200} / {@code 640x480} indexed framebuffer, live 256-entry 6-bit VGA DAC, and
 * single-pass or multi-pass FBO OpenGL fullscreen quad presenter driven by {@link ScalingFilterCatalogue}.
 *
 * <p>Performs zero synthetic post-upscale drawing: clears letterbox bars to opaque black {@code (0, 0, 0, 255)},
 * expands and uploads the canonical RGBA8888 surface on dirty frames via {@link #present}, re-presents the already
 * uploaded texture without CPU work on unchanged frames via {@link #presentCached}, and switches GPU scaling filters in
 * real time without texture re-uploads.
 */
final class OriginalCanvasPresenter implements Disposable {

    /** Optional CPU RGBA8888 overlay callback executed directly on the staged buffer before texture upload. */
    @FunctionalInterface
    interface CpuOverlayBlender {
        void blend(byte[] rgba, int width, int height);
    }

    private final IndexedCanvas canvas = new IndexedCanvas();
    private final VgaDac dac = new VgaDac();
    private final byte[] rgbaBuffer = new byte[IndexedCanvas.RGBA_BYTE_COUNT];
    private final byte[] rgbaBuffer12 = new byte[Mode12Canvas.RGBA_BYTE_COUNT];
    private final ScalingFilterCatalogue filterCatalogue;
    private final ScalingShaderPipeline shaderPipeline;

    private ScalingMode scalingMode;
    private int activeWidth = IndexedCanvas.WIDTH;
    private int activeHeight = IndexedCanvas.HEIGHT;
    private Pixmap stagingPixmap;
    private Texture gpuTexture;
    private Mesh fullscreenQuad;
    private String cachedKey;
    private long uploads;
    private long disposals;
    private long fullPresents;
    private long cachedPresents;
    private long gpuInvalidations;
    private boolean disposed;

    OriginalCanvasPresenter() {
        this(WindowPreferences.DEFAULT_SCALING_MODE);
    }

    OriginalCanvasPresenter(ScalingMode initialMode) {
        this(initialMode, new DefaultScalingFilterCatalogue(), new GlScalingShaderPipeline());
    }

    OriginalCanvasPresenter(
            ScalingMode initialMode, ScalingFilterCatalogue filterCatalogue, ScalingShaderPipeline shaderPipeline) {
        this.scalingMode = Objects.requireNonNull(initialMode, "initialMode");
        this.filterCatalogue = Objects.requireNonNull(filterCatalogue, "filterCatalogue");
        this.shaderPipeline = Objects.requireNonNull(shaderPipeline, "shaderPipeline");
    }

    ScalingFilterCatalogue filterCatalogue() {
        return filterCatalogue;
    }

    ScalingMode scalingMode() {
        return scalingMode;
    }

    /** Switches the active GPU scaling filter immediately with zero texture re-upload. */
    void setScalingMode(ScalingMode scalingMode) {
        this.scalingMode = Objects.requireNonNull(scalingMode, "scalingMode");
    }

    IndexedCanvas canvas() {
        return canvas;
    }

    VgaDac dac() {
        return dac;
    }

    int activeWidth() {
        return activeWidth;
    }

    int activeHeight() {
        return activeHeight;
    }

    /** Expands the current {@code 320x200} indexed surface into CPU {@code rgbaBuffer} without touching OpenGL. */
    void expandCpuRgba() {
        activeWidth = IndexedCanvas.WIDTH;
        activeHeight = IndexedCanvas.HEIGHT;
        canvas.expandToRgba8888(dac, rgbaBuffer);
    }

    /** Returns a defensive copy of the most recently expanded RGBA8888 bytes for the active canvas mode. */
    byte[] rgbaBytesCopy() {
        return activeHeight == Mode12Canvas.HEIGHT ? rgbaBuffer12.clone() : rgbaBuffer.clone();
    }

    /** Uploads {@link #rgbaBuffer} and blits once with the active GPU scaling filter to the physical backbuffer. */
    void present(String sceneKey, int framebufferW, int framebufferH) {
        present(sceneKey, framebufferW, framebufferH, null);
    }

    /**
     * Expands the {@code 320x200} canvas, applies an optional CPU overlay before upload, and blits once with the active
     * GPU scaling filter.
     */
    void present(String sceneKey, int framebufferW, int framebufferH, CpuOverlayBlender overlay) {
        if (disposed) {
            throw new IllegalStateException("OriginalCanvasPresenter has been disposed");
        }
        expandCpuRgba();
        if (overlay != null) {
            overlay.blend(rgbaBuffer, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT);
        }
        presentRgbaBuffer(sceneKey, rgbaBuffer, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, framebufferW, framebufferH);
    }

    /**
     * Expands {@code mode12Canvas} ({@code 640x480}) through the EGA attribute map and live {@link #dac()}, applies an
     * optional CPU overlay before upload, and blits once with the active GPU scaling filter.
     */
    void presentMode12(
            String sceneKey, Mode12Canvas mode12Canvas, int framebufferW, int framebufferH, CpuOverlayBlender overlay) {
        Objects.requireNonNull(mode12Canvas, "mode12Canvas");
        if (disposed) {
            throw new IllegalStateException("OriginalCanvasPresenter has been disposed");
        }
        activeWidth = Mode12Canvas.WIDTH;
        activeHeight = Mode12Canvas.HEIGHT;
        mode12Canvas.expandToRgba8888(dac, rgbaBuffer12);
        if (overlay != null) {
            overlay.blend(rgbaBuffer12, Mode12Canvas.WIDTH, Mode12Canvas.HEIGHT);
        }
        presentRgbaBuffer(sceneKey, rgbaBuffer12, Mode12Canvas.WIDTH, Mode12Canvas.HEIGHT, framebufferW, framebufferH);
    }

    private void presentRgbaBuffer(
            String sceneKey, byte[] sourceRgba, int texWidth, int texHeight, int framebufferW, int framebufferH) {
        fullPresents++;
        if (Gdx.gl == null) {
            cachedKey = sceneKey;
            return;
        }
        int safeW = Math.max(1, framebufferW);
        int safeH = Math.max(1, framebufferH);
        ensureGlResources(sceneKey, texWidth, texHeight);

        ByteBuffer pixels = stagingPixmap.getPixels();
        pixels.clear();
        pixels.put(sourceRgba);
        pixels.flip();
        gpuTexture.draw(stagingPixmap, 0, 0);

        drawFullscreenQuad(safeW, safeH);
    }

    /** Returns {@code true} when an already uploaded canvas/texture can be re-presented without CPU recomposition. */
    boolean canPresentCached() {
        if (disposed) {
            return false;
        }
        if (Gdx.gl == null) {
            return cachedKey != null;
        }
        return gpuTexture != null
                && gpuTexture.getWidth() == activeWidth
                && gpuTexture.getHeight() == activeHeight
                && fullscreenQuad != null;
    }

    /**
     * Re-presents the previously uploaded surface with the active GPU scaling filter and zero CPU expansion or texture
     * upload.
     */
    boolean presentCached(int framebufferW, int framebufferH) {
        if (!canPresentCached()) {
            return false;
        }
        cachedPresents++;
        if (Gdx.gl == null) {
            return true;
        }
        drawFullscreenQuad(Math.max(1, framebufferW), Math.max(1, framebufferH));
        return true;
    }

    private void drawFullscreenQuad(int safeW, int safeH) {
        Gdx.gl.glDisable(GL20.GL_BLEND);
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
        Gdx.gl.glViewport(0, 0, safeW, safeH);
        Gdx.gl.glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        ScalingFilterDescriptor descriptor = filterCatalogue.descriptorFor(scalingMode);
        SceneViewport viewport = descriptor.viewportPolicy().physicalViewport(activeWidth, activeHeight, safeW, safeH);
        shaderPipeline.drawFullscreenQuad(
                descriptor, gpuTexture, fullscreenQuad, viewport, activeWidth, activeHeight, safeW, safeH);
    }

    /** Maps logical GLFW cursor coordinates into {@code 320x200} scene space using the active viewport policy. */
    SceneViewport activeLogicalViewport(int logicalW, int logicalH) {
        return activeLogicalViewport(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, logicalW, logicalH, logicalW, logicalH);
    }

    /**
     * Maps logical GLFW cursor coordinates into {@code sceneWidth x sceneHeight} scene space using the active filter's
     * viewport policy and framebuffer HiDPI ratio.
     */
    SceneViewport activeLogicalViewport(
            int sceneWidth, int sceneHeight, int logicalW, int logicalH, int framebufferW, int framebufferH) {
        return filterCatalogue
                .descriptorFor(scalingMode)
                .viewportPolicy()
                .logicalViewport(sceneWidth, sceneHeight, logicalW, logicalH, framebufferW, framebufferH);
    }

    /** Maps physical backbuffer coordinates into active scene space under the current viewport policy. */
    SceneViewport activePhysicalViewport(int sceneWidth, int sceneHeight, int framebufferW, int framebufferH) {
        return filterCatalogue
                .descriptorFor(scalingMode)
                .viewportPolicy()
                .physicalViewport(sceneWidth, sceneHeight, framebufferW, framebufferH);
    }

    /** Maps logical GLFW cursor coordinates into canonical {@code 320x200} scene space (uniform policy). */
    static SceneViewport logicalViewport(int logicalW, int logicalH) {
        return logicalViewport(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, logicalW, logicalH);
    }

    /** Maps logical GLFW cursor coordinates into {@code sceneWidth x sceneHeight} scene space (uniform policy). */
    static SceneViewport logicalViewport(int sceneWidth, int sceneHeight, int logicalW, int logicalH) {
        return new SceneViewport(sceneWidth, sceneHeight, Math.max(1, logicalW), Math.max(1, logicalH));
    }

    /** Maps physical backbuffer coordinates into canonical {@code 320x200} scene space (uniform policy). */
    static SceneViewport physicalViewport(int framebufferW, int framebufferH) {
        return physicalViewport(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, framebufferW, framebufferH);
    }

    /** Maps physical backbuffer coordinates into {@code sceneWidth x sceneHeight} scene space (uniform policy). */
    static SceneViewport physicalViewport(int sceneWidth, int sceneHeight, int framebufferW, int framebufferH) {
        return new SceneViewport(sceneWidth, sceneHeight, Math.max(1, framebufferW), Math.max(1, framebufferH));
    }

    /** Drops GPU textures and shader objects while keeping CPU framebuffer state intact. */
    void invalidateGpu() {
        gpuInvalidations++;
        disposeGlResources();
    }

    Optional<String> cachedKey() {
        return Optional.ofNullable(cachedKey);
    }

    long uploads() {
        return uploads;
    }

    long disposals() {
        return disposals;
    }

    long fullPresents() {
        return fullPresents;
    }

    long cachedPresents() {
        return cachedPresents;
    }

    long gpuInvalidations() {
        return gpuInvalidations;
    }

    long postBlitBatchCalls() {
        return 0L;
    }

    boolean isDisposed() {
        return disposed;
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        disposeGlResources();
    }

    private void ensureGlResources(String sceneKey, int texWidth, int texHeight) {
        if (gpuTexture != null && (gpuTexture.getWidth() != texWidth || gpuTexture.getHeight() != texHeight)) {
            disposeGlResources();
        }
        if (gpuTexture != null) {
            if (sceneKey == null || !sceneKey.equals(cachedKey)) {
                cachedKey = sceneKey;
            }
            return;
        }
        try {
            stagingPixmap = new Pixmap(texWidth, texHeight, Pixmap.Format.RGBA8888);
            gpuTexture = new Texture(stagingPixmap, Pixmap.Format.RGBA8888, false);
            gpuTexture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
            gpuTexture.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge);

            fullscreenQuad = new Mesh(
                    true,
                    4,
                    0,
                    new VertexAttribute(VertexAttributes.Usage.Position, 2, ShaderProgram.POSITION_ATTRIBUTE));
            fullscreenQuad.setVertices(new float[] {-1.0f, -1.0f, 1.0f, -1.0f, 1.0f, 1.0f, -1.0f, 1.0f});
            cachedKey = sceneKey;
            uploads++;
        } catch (RuntimeException | Error ex) {
            disposeGlResources();
            throw ex;
        }
    }

    private void disposeGlResources() {
        cachedKey = null;
        if (gpuTexture != null) {
            disposals++;
        }
        Texture tex = gpuTexture;
        Pixmap pix = stagingPixmap;
        Mesh mesh = fullscreenQuad;
        gpuTexture = null;
        stagingPixmap = null;
        fullscreenQuad = null;
        DesktopResources.dispose(tex, pix, mesh, shaderPipeline::invalidate);
    }
}
