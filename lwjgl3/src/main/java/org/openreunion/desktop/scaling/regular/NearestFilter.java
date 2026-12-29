package org.openreunion.desktop.scaling.regular;

import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.scaling.ShaderTemplates;
import org.openreunion.desktop.scaling.TextureFilterKind;
import org.openreunion.desktop.scaling.UniformViewportPolicy;
import org.openreunion.desktop.scaling.ViewportSizingPolicy;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/** Raw nearest-neighbour uniform scaling descriptor matching the original pixel-oracle presentation. */
public final class NearestFilter implements ScalingFilterDescriptor {
    public static final String FRAGMENT_SHADER = ShaderTemplates.viewportFragmentShader("", """
                float cx = clamp(floor((centre.x - u_vx) / u_scale), 0.0, u_texWidth - 1.0);
                float cy = clamp(floor((centre.y - u_vy) / u_scale), 0.0, u_texHeight - 1.0);
                vec2 uv = vec2((cx + 0.5) / u_texWidth, (cy + 0.5) / u_texHeight);
                gl_FragColor = vec4(texture2D(u_texture, uv).rgb, 1.0);
            """);

    @Override
    public ScalingMode mode() {
        return ScalingMode.NEAREST;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.REGULAR;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_NEAREST_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_NEAREST_DESC;
    }

    @Override
    public TextureFilterKind textureFilter() {
        return TextureFilterKind.NEAREST;
    }

    @Override
    public ViewportSizingPolicy viewportPolicy() {
        return UniformViewportPolicy.INSTANCE;
    }

    @Override
    public String fragmentShaderSource() {
        return FRAGMENT_SHADER;
    }
}
