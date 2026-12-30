package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;
import org.openreunion.desktop.scaling.GlScalingShaderPipeline;
import org.openreunion.desktop.scaling.ScalingReferenceEvaluator;
import org.openreunion.desktop.scaling.ScalingReferenceEvaluator.PixelClass;
import org.openreunion.desktop.settings.OverlayRect;
import org.openreunion.desktop.settings.SettingsOverlayController;
import org.openreunion.desktop.settings.SettingsOverlayKey;
import org.openreunion.desktop.settings.SettingsOverlayLayout;
import org.openreunion.desktop.settings.SettingsOverlaySnapshot;
import org.openreunion.desktop.settings.render.GlSettingsOverlayRenderer;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Exercises rendering, cached quad re-presentation, all 14 GPU scaling shaders (including multi-pass FBO experimental
 * filters), translucent settings overlay compositing, and window-close handling on a real desktop backend.
 */
class DesktopSmokeTest {
    @Test
    @DisplayName("Desktop window exercises cached presentation, all 14 scaling shaders, settings overlay, and disposal")
    void desktopWindowRendersShadersAndOverlayCleanly() {
        var window = new SmokeWindow();
        try {
            DesktopLauncher.launch(window);
        } finally {
            SmokeTestHarness.resetStaticGdxState();
        }
        assertThat(window.frames).isGreaterThanOrEqualTo(2);
        assertThat(window.disposals).isEqualTo(1);
    }

    private static final class SmokeWindow extends DesktopLauncher.Window {
        private final OriginalCanvasPresenter presenter = new OriginalCanvasPresenter();
        private int frames;
        private int disposals;

        @Override
        void draw() {
            super.draw();
            assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
            frames++;
            int fbw = Gdx.graphics.getBackBufferWidth();
            int fbh = Gdx.graphics.getBackBufferHeight();
            if (frames == 1) {
                presenter.canvas().clear(0x00);
                presenter.dac().setAlertFlashStep(31);
                presenter.present("desktop-smoke-cached-test", fbw, fbh);
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                assertThat(presenter.uploads()).isEqualTo(1L);
                assertThat(presenter.fullPresents()).isEqualTo(1L);
                assertThat(presenter.cachedPresents()).isZero();
                assertThat(presenter.canPresentCached()).isTrue();
                return;
            }
            if (frames == 2) {
                assertThat(presenter.presentCached(fbw, fbh)).isTrue();
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                assertThat(presenter.uploads()).isEqualTo(1L);
                assertThat(presenter.fullPresents()).isEqualTo(1L);
                assertThat(presenter.cachedPresents()).isEqualTo(1L);

                SceneViewport viewport = OriginalCanvasPresenter.physicalViewport(fbw, fbh);
                int centreX = (int) Math.round(viewport.offsetX() + (viewport.scaledWidth() / 2.0));
                int centreY = (int) Math.round(viewport.offsetY() + (viewport.scaledHeight() / 2.0));
                byte[] rgba = presenter.rgbaBytesCopy();
                assertThat(readPixelRgba(centreX, centreY))
                        .containsExactly(rgba[0] & 0xFF, rgba[1] & 0xFF, rgba[2] & 0xFF, rgba[3] & 0xFF);
                assertThat(readPixelRgba(centreX, centreY)).containsExactly(243, 0, 0, 255);
                if (viewport.offsetX() > 0 || viewport.offsetY() > 0) {
                    assertThat(readPixelRgba(0, 0)).containsExactly(0, 0, 0, 255);
                }

                var graphics = (Lwjgl3Graphics) Gdx.graphics;
                var handle = graphics.getWindow().getWindowHandle();
                assertThat(GLFW.glfwGetWindowAttrib(handle, GLFW.GLFW_VISIBLE)).isEqualTo(GLFW.GLFW_TRUE);

                // Verify live DesktopCursorController.lwjgl3Bridge() focus/hover queries and OS cursor hide/restore
                var cursorController = new DesktopCursorController();
                DesktopCursorController.WindowCursorBridge bridge = DesktopCursorController.lwjgl3Bridge();
                bridge.isFocused();
                bridge.isHovered();
                assertThat(GLFW.glfwGetInputMode(handle, GLFW.GLFW_CURSOR)).isEqualTo(GLFW.GLFW_CURSOR_NORMAL);
                assertThat(cursorController.applyVisibility(bridge, true)).isTrue();
                assertThat(cursorController.isOsCursorHidden()).isTrue();
                assertThat(GLFW.glfwGetInputMode(handle, GLFW.GLFW_CURSOR)).isEqualTo(GLFW.GLFW_CURSOR_HIDDEN);
                assertThat(cursorController.applyVisibility(bridge, true)).isFalse();
                cursorController.restoreNormal(bridge);
                assertThat(cursorController.isOsCursorHidden()).isFalse();
                assertThat(GLFW.glfwGetInputMode(handle, GLFW.GLFW_CURSOR)).isEqualTo(GLFW.GLFW_CURSOR_NORMAL);
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);

                verifyAllShadersAndScalingParity(fbw, fbh);
                verifySettingsOverlayTranslucency();

                int platform = GLFW.glfwGetPlatform();
                assertThat(platform).isNotEqualTo(GLFW.GLFW_PLATFORM_NULL);
                var backend = switch (platform) {
                    case GLFW.GLFW_PLATFORM_WAYLAND -> "Wayland";
                    case GLFW.GLFW_PLATFORM_X11 -> "X11";
                    default -> "0x" + Integer.toHexString(platform);
                };
                System.out.printf(
                        "GLFW backend=%s logical=%dx%d framebuffer=%dx%d%n",
                        backend, graphics.getWidth(), graphics.getHeight(), fbw, fbh);
                GLFW.glfwSetWindowShouldClose(handle, true);
            }
        }

        private void verifyAllShadersAndScalingParity(int swapW, int swapH) {
            prepareSynthetic320x200Pattern();
            presenter.setScalingMode(ScalingMode.NEAREST);
            presenter.present("scaling-pattern-320x200", swapW, swapH);
            byte[] source320 = presenter.rgbaBytesCopy();
            long uploadsAfter320 = presenter.uploads();

            // Cycle every implemented filter live via presentCached (zero texture re-upload) on 320x200.
            for (ScalingMode mode : ScalingMode.values()) {
                presenter.setScalingMode(mode);
                assertThat(presenter.presentCached(swapW, swapH)).isTrue();
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                assertThat(presenter.uploads()).isEqualTo(uploadsAfter320);
            }

            // Live swapchain verification for PIXEL_ART.
            presenter.setScalingMode(ScalingMode.PIXEL_ART);
            assertThat(presenter.presentCached(swapW, swapH)).isTrue();
            assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
            byte[] livePixelArt = readCurrentTargetTopDown(swapW, swapH);
            assertPixelArtContract(
                    source320,
                    IndexedCanvas.WIDTH,
                    IndexedCanvas.HEIGHT,
                    livePixelArt,
                    null,
                    presenter.activePhysicalViewport(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, swapW, swapH),
                    swapW,
                    swapH,
                    false);

            // Offscreen fractional 1250x875 (3.125x) verification for PIXEL_ART vs NEAREST + INTEGER (3x = 960x600).
            verifyOffscreen320x200(source320, 1250, 875, true);
            // Offscreen exact integer scale parity: PIXEL_ART is bit-identical to NEAREST at 2x (640x400) & 3x
            // (960x600).
            verifyOffscreen320x200(source320, 640, 400, false);
            verifyOffscreen320x200(source320, 960, 600, false);
            verifyXbrBlueEdgeSmoothing(swapW, swapH);
            verifyExperimentalMultiPassShaders(swapW, swapH);

            // Cycle all 14 filters on Mode 12h (640x480), check margins on experimental filters, and verify 2x parity.
            Mode12Canvas mode12 = buildSyntheticMode12Canvas();
            presenter.setScalingMode(ScalingMode.NEAREST);
            presenter.presentMode12("scaling-pattern-640x480", mode12, swapW, swapH, null);
            long uploadsAfter640 = presenter.uploads();
            for (ScalingMode mode : ScalingMode.values()) {
                presenter.setScalingMode(mode);
                assertThat(presenter.presentCached(swapW, swapH)).isTrue();
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                assertThat(presenter.uploads()).isEqualTo(uploadsAfter640);
                if (mode == ScalingMode.SUPER_XBR || mode == ScalingMode.CRT_HALATION || mode == ScalingMode.SCALEFX) {
                    byte[] m12Pixels = readCurrentTargetTopDown(swapW, swapH);
                    SceneViewport m12Vp =
                            presenter.activePhysicalViewport(Mode12Canvas.WIDTH, Mode12Canvas.HEIGHT, swapW, swapH);
                    assertBlackMarginsAndNonZeroScene(m12Pixels, m12Vp, swapW, swapH, mode.stableId() + "-mode12");
                }
            }
            verifyIntegerExactParity(1280, 960);

            presenter.setScalingMode(ScalingMode.NEAREST);
        }

        private void verifyXbrBlueEdgeSmoothing(int swapW, int swapH) {
            byte[] indices = new byte[IndexedCanvas.PIXEL_COUNT];
            byte[] rawPalette = new byte[IndexedPicture.PALETTE_BYTES];
            setRawPaletteColour(rawPalette, 0, 0, 0, 0);
            setRawPaletteColour(rawPalette, 1, 0, 0, 255);
            presenter
                    .dac()
                    .loadFullScreenPalette(
                            new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, indices, rawPalette, "xbr"));
            IndexedCanvas canvas = presenter.canvas();
            canvas.clear(0);
            // Draw 1-texel staircase diagonals in blue on pure black inside centre region.
            for (int i = 0; i < 20; i++) {
                canvas.fillRect(100 + i, 80 + i, 6, 1, 1);
            }
            presenter.setScalingMode(ScalingMode.NEAREST);
            presenter.present("xbr-blue-step", swapW, swapH);
            var fbo = new FrameBuffer(Pixmap.Format.RGBA8888, 1250, 875, false);
            try {
                fbo.begin();
                presenter.setScalingMode(ScalingMode.NEAREST);
                assertThat(presenter.presentCached(1250, 875)).isTrue();
                byte[] nearest = readCurrentTargetTopDown(1250, 875);

                presenter.setScalingMode(ScalingMode.XBR);
                assertThat(presenter.presentCached(1250, 875)).isTrue();
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                byte[] xbr = readCurrentTargetTopDown(1250, 875);

                SceneViewport vp =
                        presenter.activePhysicalViewport(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 1250, 875);
                assertBlackMarginsAndNonZeroScene(xbr, vp, 1250, 875, "xbr-blue-step");
                int diff = countDifferingScenePixels(xbr, nearest, vp, 1250, 875);
                assertThat(diff)
                        .as("XBR must smooth pure blue vs black diagonals")
                        .isGreaterThan(0);
            } finally {
                fbo.end();
                fbo.dispose();
            }
        }

        private void verifyExperimentalMultiPassShaders(int swapW, int swapH) {
            byte[] indices = new byte[IndexedCanvas.PIXEL_COUNT];
            byte[] rawPalette = new byte[IndexedPicture.PALETTE_BYTES];
            setRawPaletteColour(rawPalette, 0, 240, 20, 20);
            setRawPaletteColour(rawPalette, 1, 20, 220, 40);
            setRawPaletteColour(rawPalette, 2, 20, 60, 240);
            setRawPaletteColour(rawPalette, 3, 245, 225, 20);
            presenter
                    .dac()
                    .loadFullScreenPalette(
                            new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, indices, rawPalette, "quad"));
            IndexedCanvas canvas = presenter.canvas();
            canvas.fillRect(0, 0, 160, 100, 0);
            canvas.fillRect(160, 0, 160, 100, 1);
            canvas.fillRect(0, 100, 160, 100, 2);
            canvas.fillRect(160, 100, 160, 100, 3);
            presenter.setScalingMode(ScalingMode.NEAREST);
            presenter.present("multipass-orientation", swapW, swapH);

            ScalingMode[] experimentalModes = {ScalingMode.SUPER_XBR, ScalingMode.CRT_HALATION, ScalingMode.SCALEFX};
            var fbo = new FrameBuffer(Pixmap.Format.RGBA8888, 1250, 875, false);
            IntBuffer intBuf =
                    ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder()).asIntBuffer();
            try {
                fbo.begin();
                int expectedFbo = fbo.getFramebufferHandle();
                SceneViewport vp =
                        presenter.activePhysicalViewport(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 1250, 875);
                int leftX = (int) Math.round(vp.offsetX() + (80.0 * vp.scale()));
                int rightX = (int) Math.round(vp.offsetX() + (240.0 * vp.scale()));
                int topY = (int) Math.round(vp.offsetY() + (50.0 * vp.scale()));
                int bottomY = (int) Math.round(vp.offsetY() + (150.0 * vp.scale()));
                for (ScalingMode mode : experimentalModes) {
                    presenter.setScalingMode(mode);
                    assertThat(presenter.presentCached(1250, 875)).isTrue();
                    assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                    intBuf.clear();
                    Gdx.gl.glGetIntegerv(GL20.GL_FRAMEBUFFER_BINDING, intBuf);
                    assertThat(intBuf.get(0)).isEqualTo(expectedFbo);
                    intBuf.clear();
                    Gdx.gl.glGetIntegerv(GL20.GL_ACTIVE_TEXTURE, intBuf);
                    assertThat(intBuf.get(0)).isEqualTo(GL20.GL_TEXTURE0);
                    byte[] out = readCurrentTargetTopDown(1250, 875);
                    assertBlackMarginsAndNonZeroScene(out, vp, 1250, 875, mode.stableId() + "-orientation");
                    assertDominantColour(out, 1250, leftX, topY, "red", mode.stableId() + " TL");
                    assertDominantColour(out, 1250, rightX, topY, "green", mode.stableId() + " TR");
                    assertDominantColour(out, 1250, leftX, bottomY, "blue", mode.stableId() + " BL");
                    assertDominantColour(out, 1250, rightX, bottomY, "yellow", mode.stableId() + " BR");
                }
            } finally {
                fbo.end();
                fbo.dispose();
            }

            verifyPipelineStateRestoration();

            // Discriminating diagonal smoothing ('\\' AND '/'), edge recentring, and white+red H/V phosphor bloom.
            setRawPaletteColour(rawPalette, 0, 0, 0, 0);
            setRawPaletteColour(rawPalette, 1, 255, 255, 255);
            setRawPaletteColour(rawPalette, 2, 243, 0, 0);
            presenter
                    .dac()
                    .loadFullScreenPalette(
                            new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, indices, rawPalette, "halo"));
            canvas.clear(0);
            // White box (60..99, 60..99), pure red alert box (60..99, 130..169), both '\' and '/' staircases.
            canvas.fillRect(60, 60, 40, 40, 1);
            canvas.fillRect(60, 130, 40, 40, 2);
            for (int i = 0; i < 20; i++) {
                canvas.fillRect(150 + i, 80 + i, 6, 1, 1);
                canvas.fillRect(230 - i, 80 + i, 6, 1, 1);
            }
            // Crisp vertical white edge at x=270 for SUPER_XBR recentring parity check.
            canvas.fillRect(270, 40, 20, 80, 1);
            presenter.setScalingMode(ScalingMode.NEAREST);
            presenter.present("multipass-halo-and-diag", swapW, swapH);

            var testFbo = new FrameBuffer(Pixmap.Format.RGBA8888, 1250, 875, false);
            try {
                testFbo.begin();
                SceneViewport vp =
                        presenter.activePhysicalViewport(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 1250, 875);

                presenter.setScalingMode(ScalingMode.NEAREST);
                assertThat(presenter.presentCached(1250, 875)).isTrue();
                byte[] nearest = readCurrentTargetTopDown(1250, 875);

                presenter.setScalingMode(ScalingMode.CRT_GRILLE);
                assertThat(presenter.presentCached(1250, 875)).isTrue();
                byte[] grille = readCurrentTargetTopDown(1250, 875);

                presenter.setScalingMode(ScalingMode.SUPER_XBR);
                assertThat(presenter.presentCached(1250, 875)).isTrue();
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                byte[] superXbr = readCurrentTargetTopDown(1250, 875);
                assertBlackMarginsAndNonZeroScene(superXbr, vp, 1250, 875, "super-xbr-diag");
                assertThat(countDifferingScenePixels(superXbr, nearest, vp, 1250, 875))
                        .as("SUPER_XBR must smooth diagonal staircases relative to NEAREST")
                        .isGreaterThan(0);
                // Verify symmetric vertical edge recentring at x=270 (left 269.4 dark, edge 270.0 centred, right
                // 270.6 bright).
                int leftEdgeX = (int) Math.floor(vp.offsetX() + (269.4 * vp.scale()));
                int midEdgeX = (int) Math.floor(vp.offsetX() + (270.0 * vp.scale()));
                int rightEdgeX = (int) Math.floor(vp.offsetX() + (270.6 * vp.scale()));
                int midEdgeY = (int) Math.round(vp.offsetY() + (80.5 * vp.scale()));
                assertThat(pixelLuma(superXbr, 1250, leftEdgeX, midEdgeY))
                        .as("SUPER_XBR left interior at x=269.4 must stay dark")
                        .isLessThan(30);
                assertThat(pixelLuma(superXbr, 1250, midEdgeX, midEdgeY))
                        .as("SUPER_XBR edge midpoint at x=270.0 must stay centred without shifting left/right")
                        .isBetween(300, 460);
                assertThat(pixelLuma(superXbr, 1250, rightEdgeX, midEdgeY))
                        .as("SUPER_XBR right interior at x=270.6 must stay bright")
                        .isGreaterThan(735);
                assertThat(countMidtonePixels(superXbr, vp, 1250, 148, 78, 178, 104))
                        .as("SUPER_XBR must smooth '\\' staircase")
                        .isGreaterThan(0);
                assertThat(countMidtonePixels(superXbr, vp, 1250, 208, 78, 238, 104))
                        .as("SUPER_XBR must smooth '/' staircase")
                        .isGreaterThan(0);

                presenter.setScalingMode(ScalingMode.SCALEFX);
                assertThat(presenter.presentCached(1250, 875)).isTrue();
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                byte[] scaleFx = readCurrentTargetTopDown(1250, 875);
                assertBlackMarginsAndNonZeroScene(scaleFx, vp, 1250, 875, "scalefx-diag");
                assertThat(countDifferingScenePixels(scaleFx, nearest, vp, 1250, 875))
                        .as("SCALEFX must smooth diagonal corners relative to NEAREST")
                        .isGreaterThan(0);
                assertThat(countMidtonePixels(scaleFx, vp, 1250, 148, 78, 178, 104))
                        .as("SCALEFX must smooth '\\' staircase")
                        .isGreaterThan(0);
                assertThat(countMidtonePixels(scaleFx, vp, 1250, 208, 78, 238, 104))
                        .as("SCALEFX must smooth '/' staircase (NE corner metric mNE.w)")
                        .isGreaterThan(0);

                presenter.setScalingMode(ScalingMode.CRT_HALATION);
                assertThat(presenter.presentCached(1250, 875)).isTrue();
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                byte[] halation = readCurrentTargetTopDown(1250, 875);
                assertBlackMarginsAndNonZeroScene(halation, vp, 1250, 875, "crt-halation-bloom");

                // Horizontal bloom right of white box (x=102.5, y=80.5).
                int hHaloX = (int) Math.round(vp.offsetX() + (102.5 * vp.scale()));
                int hHaloY = (int) Math.round(vp.offsetY() + (80.5 * vp.scale()));
                assertThat(pixelLuma(halation, 1250, hHaloX, hHaloY))
                        .as("CRT_HALATION must cast horizontal bloom beyond white box edge")
                        .isGreaterThan(pixelLuma(nearest, 1250, hHaloX, hHaloY))
                        .isGreaterThan(pixelLuma(grille, 1250, hHaloX, hHaloY));

                // Vertical bloom below white box (x=80.5, y=102.5) proves vertical Pass 1 blur runs.
                int vHaloX = (int) Math.round(vp.offsetX() + (80.5 * vp.scale()));
                int vHaloY = (int) Math.round(vp.offsetY() + (102.5 * vp.scale()));
                assertThat(pixelLuma(halation, 1250, vHaloX, vHaloY))
                        .as("CRT_HALATION must cast vertical bloom below white box edge")
                        .isGreaterThan(pixelLuma(nearest, 1250, vHaloX, vHaloY))
                        .isGreaterThan(pixelLuma(grille, 1250, vHaloX, vHaloY));

                // Pure red alert box (243, 0, 0) must also cast measurable red halation bloom.
                int rHaloX = (int) Math.round(vp.offsetX() + (102.5 * vp.scale()));
                int rHaloY = (int) Math.round(vp.offsetY() + (150.5 * vp.scale()));
                int rHaloOff = ((rHaloY * 1250) + rHaloX) * 4;
                assertThat(halation[rHaloOff] & 0xFF)
                        .as("CRT_HALATION must cast measurable bloom around pure red alert elements")
                        .isGreaterThan(nearest[rHaloOff] & 0xFF)
                        .isGreaterThan(grille[rHaloOff] & 0xFF);
            } finally {
                testFbo.end();
                testFbo.dispose();
            }
        }

        private void verifyPipelineStateRestoration() {
            var restoreFbo = new FrameBuffer(Pixmap.Format.RGBA8888, 640, 480, false);
            var tex = new Texture(16, 16, Pixmap.Format.RGBA8888);
            var quad = new Mesh(
                    true,
                    4,
                    0,
                    new VertexAttribute(VertexAttributes.Usage.Position, 2, ShaderProgram.POSITION_ATTRIBUTE));
            quad.setVertices(new float[] {-1.0f, -1.0f, 1.0f, -1.0f, 1.0f, 1.0f, -1.0f, 1.0f});
            var pipeline = new GlScalingShaderPipeline();
            IntBuffer intBuf =
                    ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder()).asIntBuffer();
            FloatBuffer floatBuf =
                    ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder()).asFloatBuffer();
            try {
                restoreFbo.begin();
                int expectedFbo = restoreFbo.getFramebufferHandle();
                Gdx.gl.glViewport(17, 23, 500, 300);
                Gdx.gl.glClearColor(0.25f, 0.50f, 0.75f, 1.0f);
                Gdx.gl.glEnable(GL20.GL_BLEND);
                Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
                Gdx.gl.glScissor(17, 23, 500, 300);

                SceneViewport vp = OriginalCanvasPresenter.physicalViewport(16, 16, 640, 480);
                pipeline.drawFullscreenQuad(
                        presenter.filterCatalogue().descriptorFor(ScalingMode.SCALEFX),
                        tex,
                        quad,
                        vp,
                        16,
                        16,
                        640,
                        480);

                intBuf.clear();
                Gdx.gl.glGetIntegerv(GL20.GL_FRAMEBUFFER_BINDING, intBuf);
                assertThat(intBuf.get(0)).isEqualTo(expectedFbo);
                intBuf.clear();
                Gdx.gl.glGetIntegerv(GL20.GL_VIEWPORT, intBuf);
                assertThat(new int[] {intBuf.get(0), intBuf.get(1), intBuf.get(2), intBuf.get(3)})
                        .containsExactly(17, 23, 500, 300);
                floatBuf.clear();
                Gdx.gl.glGetFloatv(GL20.GL_COLOR_CLEAR_VALUE, floatBuf);
                assertThat(floatBuf.get(0)).isCloseTo(0.25f, Offset.offset(0.01f));
                assertThat(floatBuf.get(1)).isCloseTo(0.50f, Offset.offset(0.01f));
                assertThat(floatBuf.get(2)).isCloseTo(0.75f, Offset.offset(0.01f));
                assertThat(floatBuf.get(3)).isCloseTo(1.00f, Offset.offset(0.01f));
                intBuf.clear();
                Gdx.gl.glGetIntegerv(GL20.GL_ACTIVE_TEXTURE, intBuf);
                assertThat(intBuf.get(0)).isEqualTo(GL20.GL_TEXTURE0);
                assertThat(Gdx.gl.glIsEnabled(GL20.GL_BLEND)).isTrue();
                assertThat(Gdx.gl.glIsEnabled(GL20.GL_SCISSOR_TEST)).isTrue();
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
            } finally {
                Gdx.gl.glDisable(GL20.GL_BLEND);
                Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
                pipeline.dispose();
                quad.dispose();
                tex.dispose();
                restoreFbo.end();
                restoreFbo.dispose();
            }
        }

        private static int pixelLuma(byte[] rgba, int width, int px, int py) {
            int off = ((py * width) + px) * 4;
            return (rgba[off] & 0xFF) + (rgba[off + 1] & 0xFF) + (rgba[off + 2] & 0xFF);
        }

        private static int countMidtonePixels(byte[] rgba, SceneViewport vp, int fbW, int x0, int y0, int x1, int y1) {
            int px0 = Math.max(0, (int) Math.floor(vp.offsetX() + (x0 * vp.scale())));
            int py0 = Math.max(0, (int) Math.floor(vp.offsetY() + (y0 * vp.scale())));
            int px1 = Math.min(fbW - 1, (int) Math.ceil(vp.offsetX() + (x1 * vp.scale())));
            int py1 = (int) Math.ceil(vp.offsetY() + (y1 * vp.scale()));
            int count = 0;
            for (int py = py0; py <= py1; py++) {
                for (int px = px0; px <= px1; px++) {
                    int luma = pixelLuma(rgba, fbW, px, py);
                    if (luma > 30 && luma < 720) {
                        count++;
                    }
                }
            }
            return count;
        }

        private static void assertDominantColour(
                byte[] rgba, int width, int px, int py, String expected, String label) {
            int off = ((py * width) + px) * 4;
            int r = rgba[off] & 0xFF;
            int g = rgba[off + 1] & 0xFF;
            int b = rgba[off + 2] & 0xFF;
            switch (expected) {
                case "red" ->
                    assertThat(r)
                            .as(label + " red dominance")
                            .isGreaterThan(g + 80)
                            .isGreaterThan(b + 80);
                case "green" ->
                    assertThat(g)
                            .as(label + " green dominance")
                            .isGreaterThan(r + 80)
                            .isGreaterThan(b + 80);
                case "blue" ->
                    assertThat(b)
                            .as(label + " blue dominance")
                            .isGreaterThan(r + 80)
                            .isGreaterThan(g + 80);
                case "yellow" -> {
                    assertThat(r).as(label + " yellow R").isGreaterThan(b + 80);
                    assertThat(g).as(label + " yellow G").isGreaterThan(b + 80);
                }
                default -> throw new IllegalArgumentException("Unknown expected colour: " + expected);
            }
        }

        private void verifyOffscreen320x200(
                byte[] sourceRgba, int targetW, int targetH, boolean checkFractionalAndInt) {
            var fbo = new FrameBuffer(Pixmap.Format.RGBA8888, targetW, targetH, false);
            try {
                fbo.begin();
                presenter.setScalingMode(ScalingMode.NEAREST);
                assertThat(presenter.presentCached(targetW, targetH)).isTrue();
                byte[] nearestPixels = readCurrentTargetTopDown(targetW, targetH);

                presenter.setScalingMode(ScalingMode.PIXEL_ART);
                assertThat(presenter.presentCached(targetW, targetH)).isTrue();
                byte[] pixelArtPixels = readCurrentTargetTopDown(targetW, targetH);
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);

                SceneViewport uniformVp =
                        presenter.activePhysicalViewport(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, targetW, targetH);
                if (checkFractionalAndInt) {
                    assertPixelArtContract(
                            sourceRgba,
                            IndexedCanvas.WIDTH,
                            IndexedCanvas.HEIGHT,
                            pixelArtPixels,
                            nearestPixels,
                            uniformVp,
                            targetW,
                            targetH,
                            true);

                    // Verify every remaining filter draws clean black margins & non-zero scene pixels.
                    for (ScalingMode mode : ScalingMode.values()) {
                        presenter.setScalingMode(mode);
                        assertThat(presenter.presentCached(targetW, targetH)).isTrue();
                        assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                        byte[] modePixels = readCurrentTargetTopDown(targetW, targetH);
                        SceneViewport modeVp = presenter.activePhysicalViewport(
                                IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, targetW, targetH);
                        assertBlackMarginsAndNonZeroScene(modePixels, modeVp, targetW, targetH, mode.stableId());
                        if (mode == ScalingMode.CRT_GRILLE || mode == ScalingMode.CRT_SHADOW) {
                            assertThat(countDifferingScenePixels(modePixels, nearestPixels, modeVp, targetW, targetH))
                                    .as(mode + " scanline/mask must differ measurably from NEAREST")
                                    .isGreaterThan(0);
                        }
                    }

                    presenter.setScalingMode(ScalingMode.INTEGER);
                    assertThat(presenter.presentCached(targetW, targetH)).isTrue();
                    assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                    SceneViewport integerVp = presenter.activePhysicalViewport(
                            IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, targetW, targetH);
                    assertThat(integerVp.scaledWidth()).isEqualTo(960.0);
                    assertThat(integerVp.scaledHeight()).isEqualTo(600.0);
                    assertThat(integerVp.offsetX()).isEqualTo(145.0);
                    assertThat(integerVp.offsetY()).isEqualTo(137.0);
                    byte[] integerPixels = readCurrentTargetTopDown(targetW, targetH);
                    byte[] expectedInteger = ScalingReferenceEvaluator.evaluateNearest(
                            sourceRgba, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, integerVp, targetW, targetH);
                    assertBitIdentical(expectedInteger, integerPixels, targetW, targetH, "INTEGER 1250x875");
                } else {
                    assertBitIdentical(
                            nearestPixels,
                            pixelArtPixels,
                            targetW,
                            targetH,
                            "PIXEL_ART vs NEAREST " + targetW + "x" + targetH);
                }
            } finally {
                fbo.end();
                fbo.dispose();
            }
        }

        private void verifyIntegerExactParity(int targetW, int targetH) {
            var fbo = new FrameBuffer(Pixmap.Format.RGBA8888, targetW, targetH, false);
            try {
                fbo.begin();
                presenter.setScalingMode(ScalingMode.NEAREST);
                assertThat(presenter.presentCached(targetW, targetH)).isTrue();
                byte[] nearestPixels = readCurrentTargetTopDown(targetW, targetH);

                presenter.setScalingMode(ScalingMode.PIXEL_ART);
                assertThat(presenter.presentCached(targetW, targetH)).isTrue();
                byte[] pixelArtPixels = readCurrentTargetTopDown(targetW, targetH);
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                assertBitIdentical(nearestPixels, pixelArtPixels, targetW, targetH, "Mode12 1280x960");
            } finally {
                fbo.end();
                fbo.dispose();
            }
        }

        private void verifySettingsOverlayTranslucency() {
            var controller = SettingsOverlayController.builder(
                            presenter.filterCatalogue(), ScalingMode.NEAREST, _ -> {})
                    .build();
            controller.open();
            controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
            SettingsOverlaySnapshot snapshot = controller.snapshot();
            SettingsOverlayLayout.Layout layout = SettingsOverlayLayout.compute(
                    1000.0f, 700.0f, snapshot.visibleOptions().size());
            OverlayRect panel = layout.panel();
            var renderer = new GlSettingsOverlayRenderer();
            var fbo = new FrameBuffer(Pixmap.Format.RGBA8888, 1000, 700, false);
            try {
                fbo.begin();
                Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
                Gdx.gl.glViewport(0, 0, 1000, 700);
                Gdx.gl.glClearColor(0.85f, 0.15f, 0.15f, 1.0f);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
                renderer.render(snapshot, 1000, 700, 700);
                byte[] redPass = readCurrentTargetTopDown(1000, 700);

                Gdx.gl.glViewport(0, 0, 1000, 700);
                Gdx.gl.glClearColor(0.10f, 0.25f, 0.90f, 1.0f);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
                renderer.render(snapshot, 1000, 700, 700);
                byte[] bluePass = readCurrentTargetTopDown(1000, 700);
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);

                // Unobstructed outer top/left/right/bottom margins must stay untouched (zero outer dimming).
                int[][] outerSamples = {{160, 40}, {500, 100}, {500, 185}, {80, 350}, {920, 350}, {500, 650}};
                for (int[] pt : outerSamples) {
                    int off = ((pt[1] * 1000) + pt[0]) * 4;
                    assertChannelNear(redPass, off, 217, 38, 38, "red outer margin " + pt[0] + "," + pt[1]);
                    assertChannelNear(bluePass, off, 26, 64, 230, "blue outer margin " + pt[0] + "," + pt[1]);
                }

                // Interior panel padding over plain PANEL_FILL must reflect underlying red vs blue translucency.
                int innerX = Math.round(panel.x() + 10.0f);
                int innerY = Math.round(panel.y() + panel.height() - 10.0f);
                int innerOff = ((innerY * 1000) + innerX) * 4;
                int redR = redPass[innerOff] & 0xFF;
                int blueR = bluePass[innerOff] & 0xFF;
                int redB = redPass[innerOff + 2] & 0xFF;
                int blueB = bluePass[innerOff + 2] & 0xFF;
                assertThat(redR - blueR).isGreaterThanOrEqualTo(35);
                assertThat(blueB - redB).isGreaterThanOrEqualTo(35);
            } finally {
                fbo.end();
                fbo.dispose();
            }

            // Also verify 125% HiDPI (1000x700 logical / 1250x875 physical) overlay rendering and margins.
            var hidpiFbo = new FrameBuffer(Pixmap.Format.RGBA8888, 1250, 875, false);
            try {
                hidpiFbo.begin();
                Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
                Gdx.gl.glViewport(0, 0, 1250, 875);
                Gdx.gl.glClearColor(0.85f, 0.15f, 0.15f, 1.0f);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
                renderer.render(snapshot, 1000, 700, 875);
                byte[] redHiDpi = readCurrentTargetTopDown(1250, 875);

                Gdx.gl.glViewport(0, 0, 1250, 875);
                Gdx.gl.glClearColor(0.10f, 0.25f, 0.90f, 1.0f);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
                renderer.render(snapshot, 1000, 700, 875);
                byte[] blueHiDpi = readCurrentTargetTopDown(1250, 875);
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);

                // Outer margin check in physical pixels (logical * 1.25).
                int[][] hidpiOuter = {{200, 50}, {625, 125}, {100, 437}, {1150, 437}, {625, 812}};
                for (int[] pt : hidpiOuter) {
                    int off = ((pt[1] * 1250) + pt[0]) * 4;
                    assertChannelNear(redHiDpi, off, 217, 38, 38, "hidpi red outer");
                    assertChannelNear(blueHiDpi, off, 26, 64, 230, "hidpi blue outer");
                }
                int innerPx = Math.round((panel.x() + 10.0f) * 1.25f);
                int innerPy = Math.round((panel.y() + panel.height() - 10.0f) * 1.25f);
                int innerOff = ((innerPy * 1250) + innerPx) * 4;
                assertThat((redHiDpi[innerOff] & 0xFF) - (blueHiDpi[innerOff] & 0xFF))
                        .isGreaterThanOrEqualTo(35);
                assertThat((blueHiDpi[innerOff + 2] & 0xFF) - (redHiDpi[innerOff + 2] & 0xFF))
                        .isGreaterThanOrEqualTo(35);
                // Also verify the 8-row Experimental sub-tab fits inside panel margins with translucent interior.
                controller.handleKeyDown(SettingsOverlayKey.RIGHT);
                controller.handleKeyDown(SettingsOverlayKey.RIGHT);
                SettingsOverlaySnapshot expSnapshot = controller.snapshot();
                assertThat(expSnapshot.visibleOptions()).hasSize(8);
                SettingsOverlayLayout.Layout expLayout = SettingsOverlayLayout.compute(
                        1000.0f, 700.0f, expSnapshot.visibleOptions().size());
                OverlayRect expPanel = expLayout.panel();
                assertThat(expPanel.y()).isGreaterThanOrEqualTo(192.0f);
                assertThat(expPanel.y() + expPanel.height()).isLessThanOrEqualTo(608.0f);

                Gdx.gl.glViewport(0, 0, 1250, 875);
                Gdx.gl.glClearColor(0.85f, 0.15f, 0.15f, 1.0f);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
                renderer.render(expSnapshot, 1000, 700, 875);
                byte[] expRed = readCurrentTargetTopDown(1250, 875);

                Gdx.gl.glViewport(0, 0, 1250, 875);
                Gdx.gl.glClearColor(0.10f, 0.25f, 0.90f, 1.0f);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
                renderer.render(expSnapshot, 1000, 700, 875);
                byte[] expBlue = readCurrentTargetTopDown(1250, 875);
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
                for (int[] pt : hidpiOuter) {
                    int off = ((pt[1] * 1250) + pt[0]) * 4;
                    assertChannelNear(expRed, off, 217, 38, 38, "exp hidpi red outer");
                    assertChannelNear(expBlue, off, 26, 64, 230, "exp hidpi blue outer");
                }
                int expInnerPx = Math.round((expPanel.x() + 10.0f) * 1.25f);
                int expInnerPy = Math.round((expPanel.y() + expPanel.height() - 10.0f) * 1.25f);
                int expInnerOff = ((expInnerPy * 1250) + expInnerPx) * 4;
                assertThat((expRed[expInnerOff] & 0xFF) - (expBlue[expInnerOff] & 0xFF))
                        .isGreaterThanOrEqualTo(35);
                assertThat((expBlue[expInnerOff + 2] & 0xFF) - (expRed[expInnerOff + 2] & 0xFF))
                        .isGreaterThanOrEqualTo(35);
            } finally {
                hidpiFbo.end();
                hidpiFbo.dispose();
                renderer.dispose();
                assertThat(Gdx.gl.glGetError()).isEqualTo(GL20.GL_NO_ERROR);
            }
        }

        private void prepareSynthetic320x200Pattern() {
            byte[] indices = new byte[IndexedCanvas.PIXEL_COUNT];
            byte[] rawPalette = new byte[IndexedPicture.PALETTE_BYTES];
            setRawPaletteColour(rawPalette, 0, 12, 20, 36);
            setRawPaletteColour(rawPalette, 1, 240, 200, 40);
            setRawPaletteColour(rawPalette, 2, 40, 200, 240);
            setRawPaletteColour(rawPalette, 3, 244, 48, 84);
            presenter
                    .dac()
                    .loadFullScreenPalette(
                            new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, indices, rawPalette, "p"));

            IndexedCanvas canvas = presenter.canvas();
            canvas.clear(0);
            for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
                for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                    if (x == 0 || x == IndexedCanvas.WIDTH - 1 || y == 0 || y == IndexedCanvas.HEIGHT - 1) {
                        canvas.setPixel(x, y, 2);
                    } else if ((x >= 40 && x < 120 && y >= 40 && y < 120) && ((x + y) & 1) == 0) {
                        canvas.setPixel(x, y, 1);
                    } else if ((x % 2) == 0 && y >= 130 && y < 180) {
                        canvas.setPixel(x, y, 3);
                    }
                }
            }
        }

        private Mode12Canvas buildSyntheticMode12Canvas() {
            byte[] m12Pixels = new byte[Mode12Canvas.PIXEL_COUNT];
            byte[] rawPalette = new byte[IndexedPicture.PALETTE_BYTES];
            setRawPaletteColour(rawPalette, 0, 10, 12, 24);
            setRawPaletteColour(rawPalette, 1, 248, 220, 72);
            setRawPaletteColour(rawPalette, 2, 64, 212, 248);
            for (int y = 0; y < Mode12Canvas.HEIGHT; y++) {
                for (int x = 0; x < Mode12Canvas.WIDTH; x++) {
                    m12Pixels[(y * Mode12Canvas.WIDTH) + x] = (byte) (((x + y) & 1) == 0 ? 1 : 2);
                }
            }
            var strip = new IndexedPicture(Mode12Canvas.WIDTH, Mode12Canvas.HEIGHT, m12Pixels, rawPalette, "m12");
            presenter.dac().loadFullScreenPalette(strip);
            var canvas = new Mode12Canvas();
            canvas.blitStrip(0, Mode12Canvas.HEIGHT, strip);
            return canvas;
        }

        private static void setRawPaletteColour(byte[] rawPalette, int slot, int r8, int g8, int b8) {
            int off = slot * 3;
            rawPalette[off] = (byte) r8;
            rawPalette[off + 1] = (byte) g8;
            rawPalette[off + 2] = (byte) b8;
        }

        private static void assertPixelArtContract(
                byte[] sourceRgba,
                int texW,
                int texH,
                byte[] actualRgba,
                byte[] nearestRgbaOrNull,
                SceneViewport vp,
                int fbW,
                int fbH,
                boolean requireSeamDifference) {
            byte[] expected = ScalingReferenceEvaluator.evaluatePixelArt(sourceRgba, texW, texH, vp, fbW, fbH);
            int badLetterbox = 0;
            int maxInteriorDiff = 0;
            int maxSeamDiff = 0;
            int seamDiffFromNearest = 0;

            for (int py = 0; py < fbH; py++) {
                for (int px = 0; px < fbW; px++) {
                    int off = ((py * fbW) + px) * 4;
                    int ar = actualRgba[off] & 0xFF;
                    int ag = actualRgba[off + 1] & 0xFF;
                    int ab = actualRgba[off + 2] & 0xFF;
                    int aa = actualRgba[off + 3] & 0xFF;
                    PixelClass cls = ScalingReferenceEvaluator.classifyPixelArtPixel(px, py, vp, texW, texH);
                    switch (cls) {
                        case PixelClass.Outside _ -> {
                            if (ar != 0 || ag != 0 || ab != 0 || aa != 255) {
                                badLetterbox++;
                            }
                        }
                        case PixelClass.Interior _ -> {
                            int er = expected[off] & 0xFF;
                            int eg = expected[off + 1] & 0xFF;
                            int eb = expected[off + 2] & 0xFF;
                            int diff = Math.max(Math.abs(ar - er), Math.max(Math.abs(ag - eg), Math.abs(ab - eb)));
                            maxInteriorDiff = Math.max(maxInteriorDiff, diff);
                        }
                        case PixelClass.Seam seam -> {
                            int er = expected[off] & 0xFF;
                            int eg = expected[off + 1] & 0xFF;
                            int eb = expected[off + 2] & 0xFF;
                            int diff = Math.max(Math.abs(ar - er), Math.max(Math.abs(ag - eg), Math.abs(ab - eb)));
                            maxSeamDiff = Math.max(maxSeamDiff, diff);
                            assertInConvexHull(sourceRgba, texW, seam, ar, ag, ab);
                            if (nearestRgbaOrNull != null) {
                                int nr = nearestRgbaOrNull[off] & 0xFF;
                                int ng = nearestRgbaOrNull[off + 1] & 0xFF;
                                int nb = nearestRgbaOrNull[off + 2] & 0xFF;
                                if (ar != nr || ag != ng || ab != nb) {
                                    seamDiffFromNearest++;
                                }
                            }
                        }
                    }
                }
            }
            assertThat(badLetterbox).isZero();
            assertThat(maxInteriorDiff).isZero();
            assertThat(maxSeamDiff).isLessThanOrEqualTo(2);
            if (requireSeamDifference) {
                assertThat(seamDiffFromNearest).isGreaterThan(0);
            }
        }

        private static void assertInConvexHull(
                byte[] sourceRgba, int texW, PixelClass.Seam seam, int ar, int ag, int ab) {
            int[][] coords = {
                {seam.x0(), seam.y0()}, {seam.x1(), seam.y0()}, {seam.x0(), seam.y1()}, {seam.x1(), seam.y1()}
            };
            int minR = 255;
            int minG = 255;
            int minB = 255;
            int maxR = 0;
            int maxG = 0;
            int maxB = 0;
            for (int[] c : coords) {
                int off = ((c[1] * texW) + c[0]) * 4;
                int r = sourceRgba[off] & 0xFF;
                int g = sourceRgba[off + 1] & 0xFF;
                int b = sourceRgba[off + 2] & 0xFF;
                minR = Math.min(minR, r);
                minG = Math.min(minG, g);
                minB = Math.min(minB, b);
                maxR = Math.max(maxR, r);
                maxG = Math.max(maxG, g);
                maxB = Math.max(maxB, b);
            }
            assertThat(ar).isBetween(minR - 2, maxR + 2);
            assertThat(ag).isBetween(minG - 2, maxG + 2);
            assertThat(ab).isBetween(minB - 2, maxB + 2);
        }

        private static void assertBitIdentical(byte[] expected, byte[] actual, int w, int h, String label) {
            int maxDiff = 0;
            int mismatched = 0;
            for (int i = 0; i < w * h * 4; i += 4) {
                int dr = Math.abs((expected[i] & 0xFF) - (actual[i] & 0xFF));
                int dg = Math.abs((expected[i + 1] & 0xFF) - (actual[i + 1] & 0xFF));
                int db = Math.abs((expected[i + 2] & 0xFF) - (actual[i + 2] & 0xFF));
                int da = Math.abs((expected[i + 3] & 0xFF) - (actual[i + 3] & 0xFF));
                int d = Math.max(Math.max(dr, dg), Math.max(db, da));
                if (d > 0) {
                    mismatched++;
                    maxDiff = Math.max(maxDiff, d);
                }
            }
            assertThat(mismatched).as(label + " mismatched pixels").isZero();
            assertThat(maxDiff).as(label + " maxDiff").isZero();
        }

        private static void assertBlackMarginsAndNonZeroScene(
                byte[] pixels, SceneViewport vp, int fbW, int fbH, String label) {
            int badLetterbox = 0;
            int nonBlackScene = 0;
            double vx = vp.offsetX();
            double vy = vp.offsetY();
            double vw = vp.scaledWidth();
            double vh = vp.scaledHeight();
            for (int py = 0; py < fbH; py++) {
                double cy = py + 0.5;
                for (int px = 0; px < fbW; px++) {
                    double cx = px + 0.5;
                    int off = ((py * fbW) + px) * 4;
                    int r = pixels[off] & 0xFF;
                    int g = pixels[off + 1] & 0xFF;
                    int b = pixels[off + 2] & 0xFF;
                    int a = pixels[off + 3] & 0xFF;
                    if (cx < vx || cx >= vx + vw || cy < vy || cy >= vy + vh) {
                        if (r != 0 || g != 0 || b != 0 || a != 255) {
                            badLetterbox++;
                        }
                    } else if (r > 0 || g > 0 || b > 0) {
                        nonBlackScene++;
                    }
                }
            }
            assertThat(badLetterbox).as(label + " bad letterbox").isZero();
            assertThat(nonBlackScene).as(label + " non-black scene pixels").isGreaterThan(0);
        }

        private static int countDifferingScenePixels(
                byte[] actual, byte[] reference, SceneViewport vp, int fbW, int fbH) {
            int diff = 0;
            double vx = vp.offsetX();
            double vy = vp.offsetY();
            double vw = vp.scaledWidth();
            double vh = vp.scaledHeight();
            for (int py = 0; py < fbH; py++) {
                double cy = py + 0.5;
                if (cy < vy || cy >= vy + vh) {
                    continue;
                }
                for (int px = 0; px < fbW; px++) {
                    double cx = px + 0.5;
                    if (cx < vx || cx >= vx + vw) {
                        continue;
                    }
                    int off = ((py * fbW) + px) * 4;
                    if (actual[off] != reference[off]
                            || actual[off + 1] != reference[off + 1]
                            || actual[off + 2] != reference[off + 2]) {
                        diff++;
                    }
                }
            }
            return diff;
        }

        private static void assertChannelNear(byte[] rgba, int off, int er, int eg, int eb, String label) {
            assertThat(rgba[off] & 0xFF).as(label + " R").isCloseTo(er, Offset.offset(1));
            assertThat(rgba[off + 1] & 0xFF).as(label + " G").isCloseTo(eg, Offset.offset(1));
            assertThat(rgba[off + 2] & 0xFF).as(label + " B").isCloseTo(eb, Offset.offset(1));
        }

        private static byte[] readCurrentTargetTopDown(int w, int h) {
            ByteBuffer raw = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            Gdx.gl.glReadPixels(0, 0, w, h, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, raw);
            byte[] topDown = new byte[w * h * 4];
            int rowBytes = w * 4;
            for (int py = 0; py < h; py++) {
                int srcRowOffset = (h - 1 - py) * rowBytes;
                raw.position(srcRowOffset);
                raw.get(topDown, py * rowBytes, rowBytes);
            }
            return topDown;
        }

        private static int[] readPixelRgba(int x, int yBottomUp) {
            ByteBuffer buf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder());
            Gdx.gl.glReadPixels(x, yBottomUp, 1, 1, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, buf);
            return new int[] {buf.get(0) & 0xFF, buf.get(1) & 0xFF, buf.get(2) & 0xFF, buf.get(3) & 0xFF};
        }

        @Override
        public void dispose() {
            presenter.dispose();
            assertThat(presenter.uploads()).isEqualTo(2L);
            assertThat(presenter.disposals()).isEqualTo(presenter.uploads());
            assertThat(presenter.canPresentCached()).isFalse();
            disposals++;
        }
    }
}
