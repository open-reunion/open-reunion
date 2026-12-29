package org.openreunion.desktop.scaling;

import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.Disposable;
import org.openreunion.ui.geometry.SceneViewport;

/** Manages GPU shader programs, hardware texture filter bindings, and fullscreen quad drawing across scaling modes. */
public interface ScalingShaderPipeline extends Disposable {
    /** Compiles or selects the GPU shader graph for {@code descriptor}, executes all passes, and presents one quad. */
    void drawFullscreenQuad(
            ScalingFilterDescriptor descriptor,
            Texture texture,
            Mesh fullscreenQuad,
            SceneViewport viewport,
            int texWidth,
            int texHeight,
            int backBufferW,
            int backBufferH);

    /** Releases all compiled GPU shader programs cleanly; safe to re-initialise lazily on future draws. */
    void invalidate();
}
