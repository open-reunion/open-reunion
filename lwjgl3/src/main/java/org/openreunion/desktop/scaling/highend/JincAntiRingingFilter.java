package org.openreunion.desktop.scaling.highend;

import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.scaling.ShaderTemplates;
import org.openreunion.desktop.scaling.TextureFilterKind;
import org.openreunion.desktop.scaling.UniformViewportPolicy;
import org.openreunion.desktop.scaling.ViewportSizingPolicy;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/** Circular 4x4 radial EWA Lanczos (Jinc) scaling descriptor with local min-max anti-ringing clamp. */
public final class JincAntiRingingFilter implements ScalingFilterDescriptor {
    private static final String HELPERS = """
            float jinc0(float x) {
                float q = -0.25 * x * x;
                float term = 1.0;
                float sum = 1.0;
                for (int k = 1; k <= 12; k++) {
                    float fk = float(k);
                    term *= q / (fk * (fk + 1.0));
                    sum += term;
                }
                return sum;
            }
            float jinc2Weight(float r) {
                if (r >= 2.0) {
                    return 0.0;
                }
                return jinc0(r * 3.5077933) * jinc0(r * 1.9158530);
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
                vec3 min2x2 = vec3(1.0);
                vec3 max2x2 = vec3(0.0);
                for (int dy = -1; dy <= 2; dy++) {
                    float fdy = float(dy);
                    for (int dx = -1; dx <= 2; dx++) {
                        float fdx = float(dx);
                        vec2 coord = clamp(base + vec2(fdx, fdy) + 0.5, vec2(0.5), texSize - 0.5);
                        vec3 tap = texture2D(u_texture, coord / texSize).rgb;
                        if (dx >= 0 && dx <= 1 && dy >= 0 && dy <= 1) {
                            min2x2 = min(min2x2, tap);
                            max2x2 = max(max2x2, tap);
                        }
                        float r = length(vec2(fdx, fdy) - cellFrac);
                        float w = jinc2Weight(r);
                        colourSum += tap * w;
                        weightSum += w;
                    }
                }
                vec3 filtered = colourSum / max(weightSum, 0.00001);
                vec3 rgb = clamp(clamp(filtered, min2x2, max2x2), 0.0, 1.0);
                gl_FragColor = vec4(rgb, 1.0);
            """;

    private static final String FRAGMENT_SHADER = ShaderTemplates.viewportFragmentShader(HELPERS, BODY);

    @Override
    public ScalingMode mode() {
        return ScalingMode.JINC;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.HIGH_END;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_JINC_ANTI_RINGING_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_JINC_ANTI_RINGING_DESC;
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
