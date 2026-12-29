package org.openreunion.desktop.scaling.regular;

import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.scaling.ShaderTemplates;
import org.openreunion.desktop.scaling.TextureFilterKind;
import org.openreunion.desktop.scaling.UniformViewportPolicy;
import org.openreunion.desktop.scaling.ViewportSizingPolicy;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/** Sharp-Bilinear area-sampled pixel-art descriptor eliminating fractional-scale stroke jitter. */
public final class PixelArtFilter implements ScalingFilterDescriptor {
    private static final String FRAGMENT_SHADER = ShaderTemplates.viewportFragmentShader("", """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 texel = (centre - vec2(u_vx, u_vy)) / u_scale;
                vec2 shifted = texel - 0.5;
                vec2 base = floor(shifted);
                vec2 cellFrac = shifted - base;
                vec2 blend = clamp((cellFrac - 0.5) * max(u_scale, 1.0) + 0.5, 0.0, 1.0);
                vec2 sampleCoord = clamp(base + 0.5 + blend, vec2(0.5), texSize - 0.5);
                gl_FragColor = vec4(texture2D(u_texture, sampleCoord / texSize).rgb, 1.0);
            """);

    @Override
    public ScalingMode mode() {
        return ScalingMode.PIXEL_ART;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.REGULAR;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_PIXEL_ART_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_PIXEL_ART_DESC;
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
