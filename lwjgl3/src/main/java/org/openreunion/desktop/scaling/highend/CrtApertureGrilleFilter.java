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

/** Linear-light VGA CRT shader with luminance-adaptive Gaussian scanlines and vertical aperture-grille stripes. */
public final class CrtApertureGrilleFilter implements ScalingFilterDescriptor {
    private static final String HELPERS = CrtShaderMaths.helpers(0.28, 0.48, 1.0);

    private static final String BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 texel = (centre - vec2(u_vx, u_vy)) / u_scale;
                vec2 shifted = texel - 0.5;
                vec2 base = floor(shifted);
                vec2 cellFrac = shifted - base;
                float blendX = clamp((cellFrac.x - 0.5) * max(u_scale, 1.0) + 0.5, 0.0, 1.0);

                float rowCentre = floor(texel.y);
                float dy0 = (texel.y - (rowCentre + 0.5));
                float scanStrength = clamp((u_scale - 1.5) / 1.5, 0.18, 1.0);

                vec3 rowPrev = sampleRowLinear(base.x, base.x + 1.0, rowCentre - 1.0, blendX, texSize);
                vec3 rowCurr = sampleRowLinear(base.x, base.x + 1.0, rowCentre, blendX, texSize);
                vec3 rowNext = sampleRowLinear(base.x, base.x + 1.0, rowCentre + 1.0, blendX, texSize);

                float wPrev = scanlineWeight(dy0 + 1.0, rowPrev, scanStrength);
                float wCurr = scanlineWeight(dy0, rowCurr, scanStrength);
                float wNext = scanlineWeight(dy0 - 1.0, rowNext, scanStrength);

                vec3 beamColour = (rowPrev * wPrev + rowCurr * wCurr + rowNext * wNext);
                float wTotal = max(wPrev + wCurr + wNext, 0.0001);
                vec3 normalised = mix(beamColour / wTotal, beamColour, scanStrength);

                float phase = mod(floor(gl_FragCoord.x), 3.0);
                vec3 grille = vec3(0.91);
                if (phase < 0.5) {
                    grille = vec3(1.18, 0.91, 0.91);
                } else if (phase < 1.5) {
                    grille = vec3(0.91, 1.18, 0.91);
                } else {
                    grille = vec3(0.91, 0.91, 1.18);
                }
                vec3 mask = mix(vec3(1.0), grille, 0.65);
                vec3 lit = normalised * mask * mix(1.0, 1.18, scanStrength);
                vec3 rgb = clamp(toSrgb(clamp(lit, 0.0, 1.0)), 0.0, 1.0);
                gl_FragColor = vec4(rgb, 1.0);
            """;

    private static final String FRAGMENT_SHADER = ShaderTemplates.viewportFragmentShader(HELPERS, BODY);

    @Override
    public ScalingMode mode() {
        return ScalingMode.CRT_GRILLE;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.HIGH_END;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_CRT_APERTURE_GRILLE_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_CRT_APERTURE_GRILLE_DESC;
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
