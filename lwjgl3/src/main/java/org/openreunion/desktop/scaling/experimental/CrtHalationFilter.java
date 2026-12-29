package org.openreunion.desktop.scaling.experimental;

import java.util.List;
import org.openreunion.desktop.scaling.CrtShaderMaths;
import org.openreunion.desktop.scaling.FboTargetSpec;
import org.openreunion.desktop.scaling.PassInputBinding;
import org.openreunion.desktop.scaling.PassInputSource;
import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.scaling.ShaderPassGraph;
import org.openreunion.desktop.scaling.ShaderPassSpec;
import org.openreunion.desktop.scaling.ShaderTemplates;
import org.openreunion.desktop.scaling.TextureFilterKind;
import org.openreunion.desktop.scaling.UniformViewportPolicy;
import org.openreunion.desktop.scaling.ViewportSizingPolicy;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/**
 * Linear-light VGA CRT Aperture Grille shader with a two-pass separable optical halation bloom halo around bright
 * phosphor emission.
 */
public final class CrtHalationFilter implements ScalingFilterDescriptor {
    private static final String BLOOM_EXTRACT_HELPERS = """
            vec3 extractEmission(vec2 uv) {
                vec3 raw = texture2D(u_texture, uv).rgb;
                vec3 s = max(raw, vec3(0.0001));
                vec3 lin = mix(vec3(0.0), pow(s, vec3(2.2)), step(vec3(0.0001), raw));
                float emission = max(max(lin.r, lin.g), lin.b);
                float mask = smoothstep(0.28, 0.92, emission);
                return lin * mask;
            }
            """;

    private static final String BLOOM_H_BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 outSize = vec2(u_outWidth, u_outHeight);
                vec2 uv = gl_FragCoord.xy / outSize;
                float radiusScale = max(1.0, texSize.y / 200.0);
                vec2 stepUv = vec2(radiusScale / texSize.x, 0.0);
                vec2 minUv = vec2(0.5) / texSize;
                vec2 maxUv = vec2(1.0) - minUv;
                vec3 sum = extractEmission(clamp(uv, minUv, maxUv)) * 0.2270;
                sum += extractEmission(clamp(uv + stepUv * 1.0, minUv, maxUv)) * 0.1946;
                sum += extractEmission(clamp(uv - stepUv * 1.0, minUv, maxUv)) * 0.1946;
                sum += extractEmission(clamp(uv + stepUv * 2.0, minUv, maxUv)) * 0.1216;
                sum += extractEmission(clamp(uv - stepUv * 2.0, minUv, maxUv)) * 0.1216;
                sum += extractEmission(clamp(uv + stepUv * 3.0, minUv, maxUv)) * 0.0541;
                sum += extractEmission(clamp(uv - stepUv * 3.0, minUv, maxUv)) * 0.0541;
                sum += extractEmission(clamp(uv + stepUv * 4.0, minUv, maxUv)) * 0.0162;
                sum += extractEmission(clamp(uv - stepUv * 4.0, minUv, maxUv)) * 0.0162;
                gl_FragColor = vec4(sqrt(clamp(sum, 0.0, 1.0)), 1.0);
            """;

    private static final String BLOOM_V_HELPERS = """
            vec3 samplePass0Linear(vec2 uv) {
                vec3 c = texture2D(u_pass0, uv).rgb;
                return c * c;
            }
            """;

    private static final String BLOOM_V_BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 outSize = vec2(u_outWidth, u_outHeight);
                vec2 uv = gl_FragCoord.xy / outSize;
                float radiusScale = max(1.0, texSize.y / 200.0);
                vec2 stepUv = vec2(0.0, radiusScale / texSize.y);
                vec2 minUv = vec2(0.5) / texSize;
                vec2 maxUv = vec2(1.0) - minUv;
                vec3 sum = samplePass0Linear(clamp(uv, minUv, maxUv)) * 0.2270;
                sum += samplePass0Linear(clamp(uv + stepUv * 1.0, minUv, maxUv)) * 0.1946;
                sum += samplePass0Linear(clamp(uv - stepUv * 1.0, minUv, maxUv)) * 0.1946;
                sum += samplePass0Linear(clamp(uv + stepUv * 2.0, minUv, maxUv)) * 0.1216;
                sum += samplePass0Linear(clamp(uv - stepUv * 2.0, minUv, maxUv)) * 0.1216;
                sum += samplePass0Linear(clamp(uv + stepUv * 3.0, minUv, maxUv)) * 0.0541;
                sum += samplePass0Linear(clamp(uv - stepUv * 3.0, minUv, maxUv)) * 0.0541;
                sum += samplePass0Linear(clamp(uv + stepUv * 4.0, minUv, maxUv)) * 0.0162;
                sum += samplePass0Linear(clamp(uv - stepUv * 4.0, minUv, maxUv)) * 0.0162;
                gl_FragColor = vec4(sqrt(clamp(sum, 0.0, 1.0)), 1.0);
            """;

    private static final String COMPOSITE_HELPERS = CrtShaderMaths.helpers(0.28, 0.48, 1.0);

    private static final String COMPOSITE_BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 texel = (centre - vec2(u_vx, u_vy)) / u_scale;
                vec2 shifted = texel - 0.5;
                vec2 base = floor(shifted);
                vec2 cellFrac = shifted - base;
                float blendX = clamp((cellFrac.x - 0.5) * max(u_scale, 1.0) + 0.5, 0.0, 1.0);

                float rowCentre = floor(texel.y);
                float dy0 = texel.y - (rowCentre + 0.5);
                float scanStrength = clamp((u_scale - 1.5) / 1.5, 0.18, 1.0);

                vec3 rowPrev = sampleRowLinear(base.x, base.x + 1.0, rowCentre - 1.0, blendX, texSize);
                vec3 rowCurr = sampleRowLinear(base.x, base.x + 1.0, rowCentre, blendX, texSize);
                vec3 rowNext = sampleRowLinear(base.x, base.x + 1.0, rowCentre + 1.0, blendX, texSize);

                float wPrev = scanlineWeight(dy0 + 1.0, rowPrev, scanStrength);
                float wCurr = scanlineWeight(dy0, rowCurr, scanStrength);
                float wNext = scanlineWeight(dy0 - 1.0, rowNext, scanStrength);

                vec3 beamColour = rowPrev * wPrev + rowCurr * wCurr + rowNext * wNext;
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

                vec2 minUv = vec2(0.5) / texSize;
                vec2 maxUv = vec2(1.0) - minUv;
                vec3 glowRaw = texture2D(u_bloom, clamp(texel / texSize, minUv, maxUv)).rgb;
                vec3 glow = glowRaw * glowRaw;
                vec3 lit = normalised * mask * mix(1.0, 1.16, scanStrength) + glow * 0.36;
                vec3 excess = max(lit - vec3(0.72), vec3(0.0));
                lit = min(lit, vec3(0.72)) + vec3(0.28) * (excess / (vec3(0.28) + excess));
                vec3 rgb = clamp(toSrgb(clamp(lit, 0.0, 1.0)), 0.0, 1.0);
                gl_FragColor = vec4(rgb, 1.0);
            """;

    private static final String COMPOSITE_SHADER =
            ShaderTemplates.viewportFragmentShader("uniform sampler2D u_bloom;", COMPOSITE_HELPERS, COMPOSITE_BODY);

    private static final ShaderPassGraph GRAPH = new ShaderPassGraph(List.of(
            new ShaderPassSpec(
                    "crt-halation-blur-h",
                    new FboTargetSpec.SourceRelative(1.0, 1.0),
                    List.of(new PassInputBinding(
                            "u_texture", new PassInputSource.OriginalSource(), TextureFilterKind.LINEAR)),
                    ShaderTemplates.intermediatePassShader(
                            "uniform sampler2D u_texture;", BLOOM_EXTRACT_HELPERS, BLOOM_H_BODY)),
            new ShaderPassSpec(
                    "crt-halation-blur-v",
                    new FboTargetSpec.SourceRelative(1.0, 1.0),
                    List.of(new PassInputBinding(
                            "u_pass0", new PassInputSource.PassOutput(0), TextureFilterKind.LINEAR)),
                    ShaderTemplates.intermediatePassShader(
                            "uniform sampler2D u_pass0;", BLOOM_V_HELPERS, BLOOM_V_BODY)),
            new ShaderPassSpec(
                    "crt-halation-composite",
                    new FboTargetSpec.FinalViewport(),
                    List.of(
                            new PassInputBinding(
                                    "u_texture", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                            new PassInputBinding(
                                    "u_bloom", new PassInputSource.PassOutput(1), TextureFilterKind.LINEAR)),
                    COMPOSITE_SHADER)));

    @Override
    public ScalingMode mode() {
        return ScalingMode.CRT_HALATION;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.EXPERIMENTAL;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_CRT_HALATION_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_CRT_HALATION_DESC;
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
        return COMPOSITE_SHADER;
    }

    @Override
    public ShaderPassGraph passGraph() {
        return GRAPH;
    }
}
