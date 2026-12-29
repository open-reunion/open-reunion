package org.openreunion.desktop.scaling.regular;

import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.scaling.ShaderTemplates;
import org.openreunion.desktop.scaling.TextureFilterKind;
import org.openreunion.desktop.scaling.UniformViewportPolicy;
import org.openreunion.desktop.scaling.ViewportSizingPolicy;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/** Separable 16-tap Catmull-Rom bicubic interpolation descriptor. */
public final class BicubicFilter implements ScalingFilterDescriptor {
    private static final String HELPERS = """
            float catmullWeight(float d) {
                float a = abs(d);
                if (a < 1.0) {
                    return 1.5 * a * a * a - 2.5 * a * a + 1.0;
                }
                if (a < 2.0) {
                    return -0.5 * a * a * a + 2.5 * a * a - 4.0 * a + 2.0;
                }
                return 0.0;
            }
            """;

    private static final String BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 texel = (centre - vec2(u_vx, u_vy)) / u_scale;
                vec2 shifted = texel - 0.5;
                vec2 base = floor(shifted);
                vec2 cellFrac = shifted - base;

                vec3 colourSum = vec3(0.0);
                float weightSum = 0.0;
                for (int dy = -1; dy <= 2; dy++) {
                    float fdy = float(dy);
                    float wy = catmullWeight(fdy - cellFrac.y);
                    for (int dx = -1; dx <= 2; dx++) {
                        float fdx = float(dx);
                        float w = catmullWeight(fdx - cellFrac.x) * wy;
                        vec2 coord = clamp(base + vec2(fdx, fdy) + 0.5, vec2(0.5), texSize - 0.5);
                        colourSum += texture2D(u_texture, coord / texSize).rgb * w;
                        weightSum += w;
                    }
                }
                vec3 rgb = clamp(colourSum / max(weightSum, 0.00001), 0.0, 1.0);
                gl_FragColor = vec4(rgb, 1.0);
            """;

    private static final String FRAGMENT_SHADER = ShaderTemplates.viewportFragmentShader(HELPERS, BODY);

    @Override
    public ScalingMode mode() {
        return ScalingMode.BICUBIC;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.REGULAR;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_BICUBIC_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_BICUBIC_DESC;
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
