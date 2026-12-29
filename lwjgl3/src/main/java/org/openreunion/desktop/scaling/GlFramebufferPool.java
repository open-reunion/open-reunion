package org.openreunion.desktop.scaling;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.utils.BufferUtils;
import com.badlogic.gdx.utils.Disposable;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * Manages reusable offscreen RGBA8888 {@link FrameBuffer} targets for multi-pass scaling shaders plus a lazily
 * allocated, black-initialised ping-pong history pair reserved for future temporal persistence filters.
 *
 * <p>Pass targets remain cached across mode switches until {@link #dispose()} to avoid GPU reallocation churn while
 * toggling filters interactively.
 */
final class GlFramebufferPool implements Disposable {
    private static final int DEFAULT_MAX_TEXTURE_SIZE = 4096;

    private final Map<Integer, FrameBuffer> passTargets = new HashMap<>();
    private final IntBuffer queryBuffer = BufferUtils.newIntBuffer(1);
    private final IntBuffer viewportBuffer = BufferUtils.newIntBuffer(4);
    private final FloatBuffer clearColourBuffer = BufferUtils.newFloatBuffer(4);
    private FrameBuffer historyRead;
    private int cachedMaxTextureSize;

    /** Returns a pass target matching {@code width x height}, recreating only when dimensions change. */
    FrameBuffer obtainPassTarget(int slotIndex, int width, int height) {
        if (slotIndex < 0) {
            throw new IllegalArgumentException("slotIndex must be non-negative: " + slotIndex);
        }
        int maxDim = maxTextureSize();
        int safeW = Math.clamp(width, 1, maxDim);
        int safeH = Math.clamp(height, 1, maxDim);
        FrameBuffer existing = passTargets.get(slotIndex);
        if (existing != null && existing.getWidth() == safeW && existing.getHeight() == safeH) {
            return existing;
        }
        if (existing != null) {
            passTargets.remove(slotIndex);
            existing.dispose();
        }
        FrameBuffer created = allocateRgbaTarget(safeW, safeH, false);
        passTargets.put(slotIndex, created);
        return created;
    }

    /** Returns the black-cleared read FBO of a lazy ping-pong temporal history pair sized {@code width x height}. */
    FrameBuffer obtainHistoryReadTarget(int width, int height) {
        ensureHistoryPair(width, height);
        return historyRead;
    }

    /** Clears both ping-pong temporal history FBOs without releasing intermediate pass targets. */
    void clearHistory() {
        FrameBuffer oldRead = historyRead;
        historyRead = null;
        rethrowIfFatal(disposeQuietly(oldRead, null));
    }

    @Override
    public void dispose() {
        Throwable primaryFailure = null;
        FrameBuffer oldRead = historyRead;
        historyRead = null;
        cachedMaxTextureSize = 0;
        var targets = passTargets.values().toArray(FrameBuffer[]::new);
        passTargets.clear();
        for (FrameBuffer fbo : targets) {
            primaryFailure = disposeQuietly(fbo, primaryFailure);
        }
        primaryFailure = disposeQuietly(oldRead, primaryFailure);
        rethrowIfFatal(primaryFailure);
    }

    private void ensureHistoryPair(int width, int height) {
        int maxDim = maxTextureSize();
        int safeW = Math.clamp(width, 1, maxDim);
        int safeH = Math.clamp(height, 1, maxDim);
        if (historyRead != null && historyRead.getWidth() == safeW && historyRead.getHeight() == safeH) {
            return;
        }
        clearHistory();
        historyRead = allocateRgbaTarget(safeW, safeH, true);
    }

    private int maxTextureSize() {
        if (cachedMaxTextureSize > 0) {
            return cachedMaxTextureSize;
        }
        if (Gdx.gl == null) {
            return DEFAULT_MAX_TEXTURE_SIZE;
        }
        queryBuffer.clear();
        Gdx.gl.glGetIntegerv(GL20.GL_MAX_TEXTURE_SIZE, queryBuffer);
        int queried = queryBuffer.get(0);
        cachedMaxTextureSize = queried > 0 ? queried : DEFAULT_MAX_TEXTURE_SIZE;
        return cachedMaxTextureSize;
    }

    private FrameBuffer allocateRgbaTarget(int width, int height, boolean clearToBlack) {
        var fbo = new FrameBuffer(Pixmap.Format.RGBA8888, width, height, false);
        Texture tex = fbo.getColorBufferTexture();
        tex.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge);
        tex.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        if (clearToBlack && Gdx.gl != null) {
            queryBuffer.clear();
            Gdx.gl.glGetIntegerv(GL20.GL_FRAMEBUFFER_BINDING, queryBuffer);
            int prevFbo = queryBuffer.get(0);
            viewportBuffer.clear();
            Gdx.gl.glGetIntegerv(GL20.GL_VIEWPORT, viewportBuffer);
            int vx = viewportBuffer.get(0);
            int vy = viewportBuffer.get(1);
            int vw = viewportBuffer.get(2);
            int vh = viewportBuffer.get(3);
            clearColourBuffer.clear();
            Gdx.gl.glGetFloatv(GL20.GL_COLOR_CLEAR_VALUE, clearColourBuffer);
            float cr = clearColourBuffer.get(0);
            float cg = clearColourBuffer.get(1);
            float cb = clearColourBuffer.get(2);
            float ca = clearColourBuffer.get(3);
            boolean scissorWasEnabled = Gdx.gl.glIsEnabled(GL20.GL_SCISSOR_TEST);
            try {
                Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
                Gdx.gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, fbo.getFramebufferHandle());
                Gdx.gl.glViewport(0, 0, width, height);
                Gdx.gl.glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
            } finally {
                Gdx.gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, prevFbo);
                Gdx.gl.glViewport(vx, vy, vw, vh);
                Gdx.gl.glClearColor(cr, cg, cb, ca);
                if (scissorWasEnabled) {
                    Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
                }
            }
        }
        return fbo;
    }

    static Throwable disposeQuietly(Disposable resource, Throwable primaryFailure) {
        if (resource == null) {
            return primaryFailure;
        }
        try {
            resource.dispose();
            return primaryFailure;
        } catch (RuntimeException | Error ex) {
            if (primaryFailure == null) {
                return ex;
            }
            if (primaryFailure != ex) {
                primaryFailure.addSuppressed(ex);
            }
            return primaryFailure;
        }
    }

    private static void rethrowIfFatal(Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }
}
