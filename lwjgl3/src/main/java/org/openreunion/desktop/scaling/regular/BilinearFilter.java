package org.openreunion.desktop.scaling.regular;

import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.scaling.ShaderTemplates;
import org.openreunion.desktop.scaling.TextureFilterKind;
import org.openreunion.desktop.scaling.UniformViewportPolicy;
import org.openreunion.desktop.scaling.ViewportSizingPolicy;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/** Smooth hardware bilinear scaling descriptor. */
public final class BilinearFilter implements ScalingFilterDescriptor {
    private static final String FRAGMENT_SHADER = ShaderTemplates.viewportFragmentShader("", """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 texel = (centre - vec2(u_vx, u_vy)) / u_scale;
                vec2 sampleCoord = clamp(texel, vec2(0.5), texSize - 0.5);
                gl_FragColor = vec4(texture2D(u_texture, sampleCoord / texSize).rgb, 1.0);
            """);

    @Override
    public ScalingMode mode() {
        return ScalingMode.BILINEAR;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.REGULAR;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_BILINEAR_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_BILINEAR_DESC;
    }

    @Override
    public TextureFilterKind textureFilter() {
        return TextureFilterKind.LINEAR;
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
