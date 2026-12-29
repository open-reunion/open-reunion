package org.openreunion.desktop.scaling.experimental;

import java.util.List;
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
 * Four-pass ScaleFX vectorising pixel-art scaler resolving perceptual colour metrics, corner strengths, multi-texel
 * junctions, and anti-aliased sub-pixel slope curves.
 *
 * <p>Implements the published ScaleFX algorithm conceptualised by Sp00kyFox.
 */
public final class ScaleFxFilter implements ScalingFilterDescriptor {
    private static final String PASS0_HELPERS = """
            vec3 fetchSrc(vec2 coord, vec2 texSize) {
                vec2 clamped = clamp(coord + 0.5, vec2(0.5), texSize - 0.5);
                return texture2D(u_texture, clamped / texSize).rgb;
            }
            float redmeanDist(vec3 a, vec3 b) {
                vec3 d = a - b;
                float rbar = 0.5 * (a.r + b.r);
                float metric = (2.0 + rbar) * d.r * d.r + 4.0 * d.g * d.g + (3.0 - rbar) * d.b * d.b;
                return clamp(sqrt(max(metric, 0.0)) / 3.0, 0.0, 1.0);
            }
            """;

    private static final String PASS0_BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 p = floor(gl_FragCoord.xy);
                vec3 e = fetchSrc(p, texSize);
                vec3 f = fetchSrc(p + vec2(1.0, 0.0), texSize);
                vec3 h = fetchSrc(p + vec2(0.0, 1.0), texSize);
                vec3 i = fetchSrc(p + vec2(1.0, 1.0), texSize);
                vec3 g = fetchSrc(p + vec2(-1.0, 1.0), texSize);
                gl_FragColor = vec4(redmeanDist(e, f), redmeanDist(e, h), redmeanDist(e, i), redmeanDist(e, g));
            """;

    private static final String PASS1_HELPERS = """
            vec4 fetchMetric(vec2 coord, vec2 size) {
                vec2 clamped = clamp(coord + 0.5, vec2(0.5), size - 0.5);
                return texture2D(u_pass0, clamped / size);
            }
            float cornerStrength(float sideA, float sideB, float diagOpp) {
                float diff = abs(sideA - sideB);
                float eq = 1.0 - diff;
                float same = max(sideA, sideB) - diagOpp;
                float raw = (sideA + sideB) * 0.5 - diagOpp * 0.75;
                float bonus = step(0.05, same) * 0.15 + step(0.85, eq) * 0.05;
                return clamp(raw + bonus - diff * 0.35, 0.0, 1.0);
            }
            """;

    private static final String PASS1_BODY = """
                vec2 outSize = vec2(u_outWidth, u_outHeight);
                vec2 p = floor(gl_FragCoord.xy);
                vec4 mE = fetchMetric(p, outSize);
                vec4 mW = fetchMetric(p + vec2(-1.0, 0.0), outSize);
                vec4 mN = fetchMetric(p + vec2(0.0, -1.0), outSize);
                vec4 mNW = fetchMetric(p + vec2(-1.0, -1.0), outSize);
                vec4 mNE = fetchMetric(p + vec2(1.0, -1.0), outSize);

                float dR = mE.x;
                float dD = mE.y;
                float dDR = mE.z;
                float dDL = mE.w;
                float dL = mW.x;
                float dU = mN.y;
                float dUL = mNW.z;
                float dUR = mNE.w;

                float strNW = cornerStrength(dL, dU, dUL);
                float strNE = cornerStrength(dR, dU, dUR);
                float strSW = cornerStrength(dL, dD, dDL);
                float strSE = cornerStrength(dR, dD, dDR);
                gl_FragColor = vec4(strNW, strNE, strSW, strSE);
            """;

    private static final String PASS2_HELPERS = """
            vec4 fetchMetric(vec2 coord, vec2 size) {
                vec2 clamped = clamp(coord + 0.5, vec2(0.5), size - 0.5);
                return texture2D(u_pass0, clamped / size);
            }
            vec4 fetchStrength(vec2 coord, vec2 size) {
                vec2 clamped = clamp(coord + 0.5, vec2(0.5), size - 0.5);
                return texture2D(u_pass1, clamped / size);
            }
            float resolveTag(
                    float ownStr,
                    float oppStr,
                    float dSideX,
                    float dSideY,
                    float dDiag,
                    float dExtX,
                    float dExtY) {
                float eps = 0.04;
                bool activeCorner = ownStr > 0.08 && ownStr > oppStr + 0.01 && dSideX > eps && dSideY > eps;
                if (!activeCorner) {
                    return 0.0;
                }
                bool extH = dExtX < eps && dSideX > eps && dDiag < dSideX;
                bool extV = dExtY < eps && dSideY > eps && dDiag < dSideY;
                if (extH && !extV) {
                    return 0.50;
                }
                if (extV && !extH) {
                    return 0.75;
                }
                if (extH && extV) {
                    return 1.00;
                }
                return 0.25;
            }
            """;

    private static final String PASS2_BODY = """
                vec2 outSize = vec2(u_outWidth, u_outHeight);
                vec2 p = floor(gl_FragCoord.xy);
                vec4 mE = fetchMetric(p, outSize);
                vec4 mW = fetchMetric(p + vec2(-1.0, 0.0), outSize);
                vec4 mN = fetchMetric(p + vec2(0.0, -1.0), outSize);
                vec4 mNW = fetchMetric(p + vec2(-1.0, -1.0), outSize);
                vec4 mNE = fetchMetric(p + vec2(1.0, -1.0), outSize);
                vec4 mE2 = fetchMetric(p + vec2(1.0, 0.0), outSize);
                vec4 mS = fetchMetric(p + vec2(0.0, 1.0), outSize);
                vec4 mW2 = fetchMetric(p + vec2(-2.0, 0.0), outSize);
                vec4 mN2 = fetchMetric(p + vec2(0.0, -2.0), outSize);

                vec4 sE = fetchStrength(p, outSize);
                vec4 sNW = fetchStrength(p + vec2(-1.0, -1.0), outSize);
                vec4 sNE = fetchStrength(p + vec2(1.0, -1.0), outSize);
                vec4 sSW = fetchStrength(p + vec2(-1.0, 1.0), outSize);
                vec4 sSE = fetchStrength(p + vec2(1.0, 1.0), outSize);

                float tNW = resolveTag(sE.x, sNW.w, mW.x, mN.y, mNW.z, mW2.x, mN2.y);
                float tNE = resolveTag(sE.y, sNE.z, mE.x, mN.y, mNE.w, mE2.x, mN2.y);
                float tSW = resolveTag(sE.z, sSW.y, mW.x, mE.y, mE.w, mW2.x, mS.y);
                float tSE = resolveTag(sE.w, sSE.x, mE.x, mE.y, mE.z, mE2.x, mS.y);
                gl_FragColor = vec4(tNW, tNE, tSW, tSE);
            """;

    private static final String PRESENT_HELPERS = """
            vec3 fetchSrc(vec2 coord, vec2 texSize) {
                vec2 clamped = clamp(coord + 0.5, vec2(0.5), texSize - 0.5);
                return texture2D(u_texture, clamped / texSize).rgb;
            }
            vec4 fetchTags(vec2 coord, vec2 texSize) {
                vec2 clamped = clamp(coord + 0.5, vec2(0.5), texSize - 0.5);
                return texture2D(u_tags, clamped / texSize);
            }
            float rgbDist(vec3 a, vec3 b) {
                return length(a - b);
            }
            """;

    private static final String PRESENT_BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 texel = (centre - vec2(u_vx, u_vy)) / u_scale;
                vec2 centreTex = floor(texel);
                vec3 E = fetchSrc(centreTex, texSize);
                if (u_scale <= 1.0001) {
                    gl_FragColor = vec4(E, 1.0);
                    return;
                }
                vec2 fp = (texel - centreTex) - 0.5;
                float sx = fp.x >= 0.0 ? 1.0 : -1.0;
                float sy = fp.y >= 0.0 ? 1.0 : -1.0;
                vec2 p = abs(fp);

                vec3 H = fetchSrc(centreTex + vec2(sx, 0.0), texSize);
                vec3 V = fetchSrc(centreTex + vec2(0.0, sy), texSize);
                vec4 tags = fetchTags(centreTex, texSize);

                float tag;
                if (sy < 0.0) {
                    tag = sx < 0.0 ? tags.x : tags.y;
                } else {
                    tag = sx < 0.0 ? tags.z : tags.w;
                }

                float aa = 0.5 / max(u_scale, 1.0);
                vec3 blendColour = rgbDist(E, H) <= rgbDist(E, V) ? H : V;
                vec3 rgb = E;
                if (tag >= 0.125 && tag < 0.375) {
                    rgb = mix(E, blendColour, smoothstep(-aa, aa, p.x + p.y - 0.5));
                } else if (tag >= 0.375 && tag < 0.625) {
                    rgb = mix(E, blendColour, smoothstep(-aa, aa, p.x + 2.0 * p.y - 1.0));
                } else if (tag >= 0.625 && tag < 0.875) {
                    rgb = mix(E, blendColour, smoothstep(-aa, aa, 2.0 * p.x + p.y - 1.0));
                } else if (tag >= 0.875) {
                    rgb = mix(E, blendColour, smoothstep(-aa, aa, p.x + p.y - 0.5));
                }
                gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);
            """;

    private static final String PRESENT_SHADER =
            ShaderTemplates.viewportFragmentShader("uniform sampler2D u_tags;", PRESENT_HELPERS, PRESENT_BODY);

    private static final ShaderPassGraph GRAPH = new ShaderPassGraph(List.of(
            new ShaderPassSpec(
                    "scalefx-pass0-metric",
                    new FboTargetSpec.SourceRelative(1.0, 1.0),
                    List.of(new PassInputBinding(
                            "u_texture", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST)),
                    ShaderTemplates.intermediatePassShader("uniform sampler2D u_texture;", PASS0_HELPERS, PASS0_BODY)),
            new ShaderPassSpec(
                    "scalefx-pass1-strength",
                    new FboTargetSpec.SourceRelative(1.0, 1.0),
                    List.of(new PassInputBinding(
                            "u_pass0", new PassInputSource.PassOutput(0), TextureFilterKind.NEAREST)),
                    ShaderTemplates.intermediatePassShader("uniform sampler2D u_pass0;", PASS1_HELPERS, PASS1_BODY)),
            new ShaderPassSpec(
                    "scalefx-pass2-resolve",
                    new FboTargetSpec.SourceRelative(1.0, 1.0),
                    List.of(
                            new PassInputBinding(
                                    "u_pass0", new PassInputSource.PassOutput(0), TextureFilterKind.NEAREST),
                            new PassInputBinding(
                                    "u_pass1", new PassInputSource.PassOutput(1), TextureFilterKind.NEAREST)),
                    ShaderTemplates.intermediatePassShader(
                            "uniform sampler2D u_pass0;\nuniform sampler2D u_pass1;", PASS2_HELPERS, PASS2_BODY)),
            new ShaderPassSpec(
                    "scalefx-pass3-present",
                    new FboTargetSpec.FinalViewport(),
                    List.of(
                            new PassInputBinding(
                                    "u_texture", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                            new PassInputBinding(
                                    "u_tags", new PassInputSource.PassOutput(2), TextureFilterKind.NEAREST)),
                    PRESENT_SHADER)));

    @Override
    public ScalingMode mode() {
        return ScalingMode.SCALEFX;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.EXPERIMENTAL;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_SCALE_FX_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_SCALE_FX_DESC;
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
        return PRESENT_SHADER;
    }

    @Override
    public ShaderPassGraph passGraph() {
        return GRAPH;
    }
}
