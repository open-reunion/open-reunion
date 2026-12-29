package org.openreunion.desktop.scaling;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.BufferUtils;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Lazy-compiling OpenGL {@link ShaderProgram} cache, reusable offscreen FBO executor, and per-binding texture filter
 * manager for single-pass and multi-pass scaling filters.
 *
 * <p>For temporal persistence shaders binding {@link PassInputSource.PreviousFrameOutput}, this pipeline clears and
 * tracks black-initialised ping-pong history buffers and exposes {@code u_hasHistory = 0.0}; final-pass writeback into
 * the history target is reserved for the future temporal persistence filter implementation.
 */
public final class GlScalingShaderPipeline implements ScalingShaderPipeline {
    private final Map<ScalingMode, ShaderProgram[]> compiledGraphs = new EnumMap<>(ScalingMode.class);
    private final GlFramebufferPool framebufferPool = new GlFramebufferPool();
    private final IntBuffer prevFboBuffer = BufferUtils.newIntBuffer(1);
    private final IntBuffer prevViewportBuffer = BufferUtils.newIntBuffer(4);
    private final FloatBuffer prevClearColourBuffer = BufferUtils.newFloatBuffer(4);
    private FrameBuffer[] passOutputsScratch = new FrameBuffer[0];

    private TextureFilterKind appliedSourceFilter;
    private Texture appliedSourceTexture;
    private ScalingMode lastHistoryMode;
    private int lastHistoryTexW;
    private int lastHistoryTexH;
    private int lastHistoryW;
    private int lastHistoryH;

    @Override
    public void drawFullscreenQuad(
            ScalingFilterDescriptor descriptor,
            Texture texture,
            Mesh fullscreenQuad,
            SceneViewport viewport,
            int texWidth,
            int texHeight,
            int backBufferW,
            int backBufferH) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(texture, "texture");
        Objects.requireNonNull(fullscreenQuad, "fullscreenQuad");
        Objects.requireNonNull(viewport, "viewport");

        ShaderPassGraph graph = descriptor.passGraph();
        ShaderProgram[] programs = obtainCompiledGraph(descriptor.mode(), graph);
        boolean eligibleFastPath = !graph.isMultiPass()
                && !graph.usesTemporalHistory()
                && "u_texture"
                        .equals(graph.passes().getFirst().inputs().getFirst().uniformName());
        if (eligibleFastPath) {
            clearHistoryIfActive();
            drawSinglePassFastPath(
                    descriptor, programs[0], texture, fullscreenQuad, viewport, texWidth, texHeight, backBufferH);
            return;
        }
        drawMultiPassGraph(
                descriptor.mode(),
                graph,
                programs,
                texture,
                fullscreenQuad,
                viewport,
                texWidth,
                texHeight,
                backBufferW,
                backBufferH);
    }

    @Override
    public void invalidate() {
        dispose();
    }

    @Override
    public void dispose() {
        appliedSourceFilter = null;
        appliedSourceTexture = null;
        clearHistoryState();
        passOutputsScratch = new FrameBuffer[0];
        Throwable primaryFailure = null;
        var entries = compiledGraphs.values().toArray(ShaderProgram[][]::new);
        compiledGraphs.clear();
        for (ShaderProgram[] programs : entries) {
            if (programs == null) {
                continue;
            }
            for (ShaderProgram program : programs) {
                primaryFailure = GlFramebufferPool.disposeQuietly(program, primaryFailure);
            }
        }
        primaryFailure = GlFramebufferPool.disposeQuietly(framebufferPool, primaryFailure);
        if (primaryFailure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (primaryFailure instanceof Error error) {
            throw error;
        }
    }

    private void drawSinglePassFastPath(
            ScalingFilterDescriptor descriptor,
            ShaderProgram shader,
            Texture texture,
            Mesh fullscreenQuad,
            SceneViewport viewport,
            int texWidth,
            int texHeight,
            int backBufferH) {
        texture.bind(0);
        applySourceFilterIfChanged(texture, descriptor.textureFilter());
        shader.bind();
        shader.setUniformi("u_texture", 0);
        setViewportUniforms(shader, viewport, texWidth, texHeight, backBufferH);
        fullscreenQuad.render(shader, GL20.GL_TRIANGLE_FAN, 0, 4);
    }

    private void drawMultiPassGraph(
            ScalingMode mode,
            ShaderPassGraph graph,
            ShaderProgram[] programs,
            Texture sourceTexture,
            Mesh fullscreenQuad,
            SceneViewport viewport,
            int texWidth,
            int texHeight,
            int backBufferW,
            int backBufferH) {
        List<ShaderPassSpec> passes = graph.passes();
        int finalIndex = passes.size() - 1;
        if (passOutputsScratch.length < finalIndex) {
            passOutputsScratch = new FrameBuffer[finalIndex];
        }
        FrameBuffer[] passOutputs = passOutputsScratch;

        boolean usesHistory = graph.usesTemporalHistory();
        if (usesHistory) {
            if (lastHistoryMode != mode
                    || lastHistoryTexW != texWidth
                    || lastHistoryTexH != texHeight
                    || lastHistoryW != backBufferW
                    || lastHistoryH != backBufferH) {
                framebufferPool.clearHistory();
                lastHistoryMode = mode;
                lastHistoryTexW = texWidth;
                lastHistoryTexH = texHeight;
                lastHistoryW = backBufferW;
                lastHistoryH = backBufferH;
            }
        } else {
            clearHistoryIfActive();
        }

        if (finalIndex > 0) {
            prevFboBuffer.clear();
            Gdx.gl.glGetIntegerv(GL20.GL_FRAMEBUFFER_BINDING, prevFboBuffer);
            int previousFbo = prevFboBuffer.get(0);
            prevViewportBuffer.clear();
            Gdx.gl.glGetIntegerv(GL20.GL_VIEWPORT, prevViewportBuffer);
            int prevVx = prevViewportBuffer.get(0);
            int prevVy = prevViewportBuffer.get(1);
            int prevVw = prevViewportBuffer.get(2);
            int prevVh = prevViewportBuffer.get(3);
            prevClearColourBuffer.clear();
            Gdx.gl.glGetFloatv(GL20.GL_COLOR_CLEAR_VALUE, prevClearColourBuffer);
            float prevCr = prevClearColourBuffer.get(0);
            float prevCg = prevClearColourBuffer.get(1);
            float prevCb = prevClearColourBuffer.get(2);
            float prevCa = prevClearColourBuffer.get(3);
            boolean blendWasEnabled = Gdx.gl.glIsEnabled(GL20.GL_BLEND);
            boolean depthWasEnabled = Gdx.gl.glIsEnabled(GL20.GL_DEPTH_TEST);
            boolean scissorWasEnabled = Gdx.gl.glIsEnabled(GL20.GL_SCISSOR_TEST);

            try {
                Gdx.gl.glDisable(GL20.GL_BLEND);
                Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
                Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
                for (int i = 0; i < finalIndex; i++) {
                    ShaderPassSpec pass = passes.get(i);
                    int outW = pass.target().resolveWidth(texWidth, viewport.scaledWidth());
                    int outH = pass.target().resolveHeight(texHeight, viewport.scaledHeight());
                    FrameBuffer targetFbo = framebufferPool.obtainPassTarget(i, outW, outH);
                    passOutputs[i] = targetFbo;

                    Gdx.gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, targetFbo.getFramebufferHandle());
                    Gdx.gl.glViewport(0, 0, targetFbo.getWidth(), targetFbo.getHeight());
                    Gdx.gl.glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
                    Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

                    ShaderProgram shader = programs[i];
                    shader.bind();
                    bindPassInputs(pass.inputs(), shader, sourceTexture, passOutputs, backBufferW, backBufferH);
                    setOptionalFloatUniform(shader, "u_texWidth", (float) texWidth);
                    setOptionalFloatUniform(shader, "u_texHeight", (float) texHeight);
                    setOptionalFloatUniform(shader, "u_outWidth", (float) targetFbo.getWidth());
                    setOptionalFloatUniform(shader, "u_outHeight", (float) targetFbo.getHeight());
                    setOptionalFloatUniform(shader, "u_hasHistory", 0.0f);
                    fullscreenQuad.render(shader, GL20.GL_TRIANGLE_FAN, 0, 4);
                }
            } finally {
                Gdx.gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, previousFbo);
                Gdx.gl.glViewport(prevVx, prevVy, prevVw, prevVh);
                Gdx.gl.glClearColor(prevCr, prevCg, prevCb, prevCa);
                restoreCapability(GL20.GL_BLEND, blendWasEnabled);
                restoreCapability(GL20.GL_DEPTH_TEST, depthWasEnabled);
                restoreCapability(GL20.GL_SCISSOR_TEST, scissorWasEnabled);
                Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
            }
        }

        ShaderPassSpec finalPass = passes.get(finalIndex);
        ShaderProgram finalShader = programs[finalIndex];
        try {
            finalShader.bind();
            bindPassInputs(finalPass.inputs(), finalShader, sourceTexture, passOutputs, backBufferW, backBufferH);
            setViewportUniforms(finalShader, viewport, texWidth, texHeight, backBufferH);
            setOptionalFloatUniform(finalShader, "u_hasHistory", 0.0f);
            fullscreenQuad.render(finalShader, GL20.GL_TRIANGLE_FAN, 0, 4);
        } finally {
            Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
        }
    }

    private void bindPassInputs(
            List<PassInputBinding> bindings,
            ShaderProgram shader,
            Texture sourceTexture,
            FrameBuffer[] passOutputs,
            int backBufferW,
            int backBufferH) {
        for (int unit = 0; unit < bindings.size(); unit++) {
            PassInputBinding binding = bindings.get(unit);
            Texture tex = switch (binding.source()) {
                case PassInputSource.OriginalSource() -> sourceTexture;
                case PassInputSource.PassOutput(int passIndex) -> passOutputs[passIndex].getColorBufferTexture();
                case PassInputSource.PreviousFrameOutput() ->
                    framebufferPool
                            .obtainHistoryReadTarget(backBufferW, backBufferH)
                            .getColorBufferTexture();
            };
            Texture.TextureFilter glFilter = binding.filter() == TextureFilterKind.LINEAR
                    ? Texture.TextureFilter.Linear
                    : Texture.TextureFilter.Nearest;
            tex.bind(unit);
            if (binding.source() instanceof PassInputSource.OriginalSource) {
                applySourceFilterIfChanged(sourceTexture, binding.filter());
            } else {
                tex.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge);
                tex.setFilter(glFilter, glFilter);
            }
            shader.setUniformi(binding.uniformName(), unit);
        }
    }

    private void applySourceFilterIfChanged(Texture texture, TextureFilterKind requiredFilter) {
        if (appliedSourceTexture != texture || appliedSourceFilter != requiredFilter) {
            Texture.TextureFilter glFilter = requiredFilter == TextureFilterKind.LINEAR
                    ? Texture.TextureFilter.Linear
                    : Texture.TextureFilter.Nearest;
            texture.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge);
            texture.setFilter(glFilter, glFilter);
            appliedSourceTexture = texture;
            appliedSourceFilter = requiredFilter;
        }
    }

    private void clearHistoryIfActive() {
        if (lastHistoryMode != null) {
            framebufferPool.clearHistory();
            clearHistoryState();
        }
    }

    private void clearHistoryState() {
        lastHistoryMode = null;
        lastHistoryTexW = 0;
        lastHistoryTexH = 0;
        lastHistoryW = 0;
        lastHistoryH = 0;
    }

    private static void restoreCapability(int capability, boolean enabled) {
        if (enabled) {
            Gdx.gl.glEnable(capability);
        } else {
            Gdx.gl.glDisable(capability);
        }
    }

    private static void setOptionalFloatUniform(ShaderProgram shader, String name, float value) {
        if (shader.hasUniform(name)) {
            shader.setUniformf(name, value);
        }
    }

    private static void setViewportUniforms(
            ShaderProgram shader, SceneViewport viewport, int texWidth, int texHeight, int backBufferH) {
        shader.setUniformf("u_fbHeight", (float) backBufferH);
        shader.setUniformf("u_vx", (float) viewport.offsetX());
        shader.setUniformf("u_vy", (float) viewport.offsetY());
        shader.setUniformf("u_vw", (float) viewport.scaledWidth());
        shader.setUniformf("u_vh", (float) viewport.scaledHeight());
        shader.setUniformf("u_scale", (float) viewport.scale());
        shader.setUniformf("u_texWidth", (float) texWidth);
        shader.setUniformf("u_texHeight", (float) texHeight);
    }

    private ShaderProgram[] obtainCompiledGraph(ScalingMode mode, ShaderPassGraph graph) {
        ShaderProgram[] existing = compiledGraphs.get(mode);
        if (existing != null) {
            return existing;
        }
        List<ShaderPassSpec> passes = graph.passes();
        var programs = new ShaderProgram[passes.size()];
        boolean priorPedantic = ShaderProgram.pedantic;
        ShaderProgram.pedantic = true;
        try {
            for (int i = 0; i < passes.size(); i++) {
                ShaderPassSpec pass = passes.get(i);
                var compiled = new ShaderProgram(ShaderTemplates.VERTEX_SHADER, pass.fragmentShaderSource());
                if (!compiled.isCompiled()) {
                    String log = compiled.getLog();
                    Throwable suppressed = GlFramebufferPool.disposeQuietly(compiled, null);
                    var failure = new IllegalStateException(
                            "Failed to compile scaling shader " + mode + " pass '" + pass.passName() + "': " + log);
                    if (suppressed != null) {
                        failure.addSuppressed(suppressed);
                    }
                    throw failure;
                }
                programs[i] = compiled;
            }
        } catch (RuntimeException | Error ex) {
            Throwable cleanup = null;
            for (ShaderProgram partial : programs) {
                cleanup = GlFramebufferPool.disposeQuietly(partial, cleanup);
            }
            if (cleanup != null && cleanup != ex) {
                ex.addSuppressed(cleanup);
            }
            throw ex;
        } finally {
            ShaderProgram.pedantic = priorPedantic;
        }
        compiledGraphs.put(mode, programs);
        return programs;
    }
}
