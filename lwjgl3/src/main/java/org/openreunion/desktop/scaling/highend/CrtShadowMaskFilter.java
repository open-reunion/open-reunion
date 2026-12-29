package org.openreunion.desktop.scaling.highend;

import org.openreunion.desktop.scaling.CrtShaderMaths;
import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.scaling.ShaderTemplates;
import org.openreunion.desktop.scaling.TextureFilterKind;
import org.openreunion.desktop.scaling.UniformViewportPolicy;
import org.openreunion.desktop.scaling.ViewportSizingPolicy;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/** Linear-light 1994 PC SVGA shadow-mask CRT shader with staggered RGB phosphor triads and warm beam roll-off. */
public final class CrtShadowMaskFilter implements ScalingFilterDescriptor {
    private static final String HELPERS = CrtShaderMaths.helpers(0.32, 0.52, 0.85);

    private static final String BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 texel = (centre - vec2(u_vx, u_vy)) / u_scale;
                vec2 shifted = texel - 0.5;
                vec2 base = floor(shifted);
                vec2 cellFrac = shifted - base;
                float sharpX = clamp((cellFrac.x - 0.5) * max(u_scale, 1.0) + 0.5, 0.0, 1.0);
                float blendX = mix(sharpX, cellFrac.x, 0.25);

                float rowCentre = floor(texel.y);
                float dy0 = texel.y - (rowCentre + 0.5);
                float scanStrength = clamp((u_scale - 1.5) / 1.5, 0.18, 1.0);

                vec3 rowPrev = sampleRowLinear(base.x, base.x + 1.0, rowCentre - 1.0, blendX, texSize);
                vec3 rowCurr = sampleRowLinear(base.x, base.x + 1.0, rowCentre, blendX, texSize);
                vec3 rowNext = sampleRowLinear(base.x, base.x + 1.0, rowCentre + 1.0, blendX, texSize);

                float wPrev = scanlineWeight(dy0 + 1.0, rowPrev, scanStrength);
                float wCurr = scanlineWeight(dy0, rowCurr, scanStrength);
                float wNext = scanlineWeight(dy0 - 1.0, rowNext, scanStrength);

                vec3 beamColour = (rowPrev * wPrev + rowCurr * wCurr + rowNext * wNext);
                float wTotal = max(wPrev + wCurr + wNext, 0.0001);
                vec3 normalised = mix(beamColour / wTotal, beamColour, scanStrength * 0.85);

                float px = floor(gl_FragCoord.x);
                float py = floor(gl_FragCoord.y);
                float triad = mod(px + mod(py, 2.0) * 1.5, 3.0);
                vec3 mask = vec3(0.92);
                if (triad < 1.0) {
                    mask = vec3(1.16, 0.92, 0.92);
                } else if (triad < 2.0) {
                    mask = vec3(0.92, 1.16, 0.92);
                } else {
                    mask = vec3(0.92, 0.92, 1.16);
                }
                float rowShade = mix(0.94, 1.06, mod(py, 2.0));
                vec3 warm = vec3(1.03, 1.00, 0.96);
                vec3 lit = normalised * mix(vec3(1.0), mask * rowShade, 0.72) * warm * mix(1.0, 1.15, scanStrength);
                vec3 rgb = clamp(toSrgb(clamp(lit, 0.0, 1.0)), 0.0, 1.0);
                gl_FragColor = vec4(rgb, 1.0);
            """;

    private static final String FRAGMENT_SHADER = ShaderTemplates.viewportFragmentShader(HELPERS, BODY);

    @Override
    public ScalingMode mode() {
        return ScalingMode.CRT_SHADOW;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.HIGH_END;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_CRT_SHADOW_MASK_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_CRT_SHADOW_MASK_DESC;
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
