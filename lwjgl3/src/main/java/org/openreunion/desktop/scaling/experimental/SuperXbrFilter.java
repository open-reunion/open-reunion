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
 * Two-pass edge-directed diagonal and orthogonal cubic Super-xBR scaler with a final Sharp-Bilinear viewport pass.
 *
 * <p>Implements the published Super-xBR algorithm conceptualised by Hyllian.
 */
public final class SuperXbrFilter implements ScalingFilterDescriptor {
    private static final String LUMA_HELPER = """
            float xbrLuma(vec3 c) {
                return dot(c, vec3(0.2126, 0.7152, 0.0722));
            }
            """;

    private static final String PASS0_HELPERS = LUMA_HELPER + """
            vec3 fetchSrc(vec2 coord, vec2 texSize) {
                vec2 clamped = clamp(coord + 0.5, vec2(0.5), texSize - 0.5);
                return texture2D(u_texture, clamped / texSize).rgb;
            }
            """;

    private static final String PASS0_BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 outPx = floor(gl_FragCoord.xy);
                vec2 srcPos = floor(outPx * 0.5);
                vec2 parity = mod(outPx, 2.0);
                vec3 rgb;
                if (parity.x < 0.5 && parity.y < 0.5) {
                    rgb = fetchSrc(srcPos, texSize);
                } else if (parity.x > 0.5 && parity.y > 0.5) {
                    vec3 a = fetchSrc(srcPos, texSize);
                    vec3 b = fetchSrc(srcPos + vec2(1.0, 0.0), texSize);
                    vec3 c = fetchSrc(srcPos + vec2(0.0, 1.0), texSize);
                    vec3 d = fetchSrc(srcPos + vec2(1.0, 1.0), texSize);
                    vec3 p0 = fetchSrc(srcPos + vec2(-1.0, -1.0), texSize);
                    vec3 p3 = fetchSrc(srcPos + vec2(2.0, 2.0), texSize);
                    vec3 q0 = fetchSrc(srcPos + vec2(2.0, -1.0), texSize);
                    vec3 q3 = fetchSrc(srcPos + vec2(-1.0, 2.0), texSize);
                    vec3 sL = fetchSrc(srcPos + vec2(-1.0, 0.0), texSize);
                    vec3 sR = fetchSrc(srcPos + vec2(2.0, 1.0), texSize);
                    vec3 sU = fetchSrc(srcPos + vec2(0.0, -1.0), texSize);
                    vec3 sD = fetchSrc(srcPos + vec2(1.0, 2.0), texSize);
                    vec3 sRU = fetchSrc(srcPos + vec2(1.0, -1.0), texSize);
                    vec3 sLD = fetchSrc(srcPos + vec2(-1.0, 1.0), texSize);
                    vec3 sR2 = fetchSrc(srcPos + vec2(2.0, 0.0), texSize);
                    vec3 sRD = fetchSrc(srcPos + vec2(0.0, 2.0), texSize);

                    float d1 = abs(xbrLuma(a) - xbrLuma(d)) * 2.0
                            + abs(xbrLuma(p0) - xbrLuma(a))
                            + abs(xbrLuma(d) - xbrLuma(p3))
                            + abs(xbrLuma(sU) - xbrLuma(b))
                            + abs(xbrLuma(sL) - xbrLuma(c))
                            + abs(xbrLuma(b) - xbrLuma(sR))
                            + abs(xbrLuma(c) - xbrLuma(sD));
                    float d2 = abs(xbrLuma(b) - xbrLuma(c)) * 2.0
                            + abs(xbrLuma(q0) - xbrLuma(b))
                            + abs(xbrLuma(c) - xbrLuma(q3))
                            + abs(xbrLuma(sRU) - xbrLuma(a))
                            + abs(xbrLuma(sLD) - xbrLuma(a))
                            + abs(xbrLuma(sR2) - xbrLuma(d))
                            + abs(xbrLuma(d) - xbrLuma(sRD));

                    float w = 0.0625;
                    vec3 c1 = (a + d) * (0.5 + w) - (p0 + p3) * w;
                    vec3 c2 = (b + c) * (0.5 + w) - (q0 + q3) * w;
                    float edge = clamp(0.5 + (d2 - d1) / (d1 + d2 + 0.001) * 2.5, 0.0, 1.0);
                    vec3 lo = min(min(a, b), min(c, d));
                    vec3 hi = max(max(a, b), max(c, d));
                    rgb = clamp(mix(c2, c1, edge), lo, hi);
                } else if (parity.x > 0.5) {
                    rgb = mix(fetchSrc(srcPos, texSize), fetchSrc(srcPos + vec2(1.0, 0.0), texSize), 0.5);
                } else {
                    rgb = mix(fetchSrc(srcPos, texSize), fetchSrc(srcPos + vec2(0.0, 1.0), texSize), 0.5);
                }
                gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);
            """;

    private static final String PASS1_HELPERS = LUMA_HELPER + """
            vec3 fetchP0(vec2 coord, vec2 outSize) {
                vec2 clamped = clamp(coord + 0.5, vec2(0.5), outSize - 0.5);
                return texture2D(u_pass0, clamped / outSize).rgb;
            }
            """;

    private static final String PASS1_BODY = """
                vec2 outSize = vec2(u_outWidth, u_outHeight);
                vec2 outPx = floor(gl_FragCoord.xy);
                vec2 parity = mod(outPx, 2.0);
                bool sameParity = (parity.x < 0.5 && parity.y < 0.5) || (parity.x > 0.5 && parity.y > 0.5);
                vec3 rgb;
                if (sameParity) {
                    rgb = fetchP0(outPx, outSize);
                } else {
                    vec3 l = fetchP0(outPx + vec2(-1.0, 0.0), outSize);
                    vec3 r = fetchP0(outPx + vec2(1.0, 0.0), outSize);
                    vec3 u = fetchP0(outPx + vec2(0.0, -1.0), outSize);
                    vec3 d = fetchP0(outPx + vec2(0.0, 1.0), outSize);
                    vec3 l2 = fetchP0(outPx + vec2(-3.0, 0.0), outSize);
                    vec3 r2 = fetchP0(outPx + vec2(3.0, 0.0), outSize);
                    vec3 u2 = fetchP0(outPx + vec2(0.0, -3.0), outSize);
                    vec3 d2t = fetchP0(outPx + vec2(0.0, 3.0), outSize);
                    vec3 ul = fetchP0(outPx + vec2(-1.0, -1.0), outSize);
                    vec3 ur = fetchP0(outPx + vec2(1.0, -1.0), outSize);
                    vec3 dl = fetchP0(outPx + vec2(-1.0, 1.0), outSize);
                    vec3 dr = fetchP0(outPx + vec2(1.0, 1.0), outSize);

                    float dh = abs(xbrLuma(l) - xbrLuma(r)) * 2.0
                            + abs(xbrLuma(ul) - xbrLuma(ur))
                            + abs(xbrLuma(dl) - xbrLuma(dr))
                            + abs(xbrLuma(l2) - xbrLuma(l))
                            + abs(xbrLuma(r) - xbrLuma(r2));
                    float dv = abs(xbrLuma(u) - xbrLuma(d)) * 2.0
                            + abs(xbrLuma(ul) - xbrLuma(dl))
                            + abs(xbrLuma(ur) - xbrLuma(dr))
                            + abs(xbrLuma(u2) - xbrLuma(u))
                            + abs(xbrLuma(d) - xbrLuma(d2t));

                    float w = 0.0625;
                    vec3 ch = (l + r) * (0.5 + w) - (l2 + r2) * w;
                    vec3 cv = (u + d) * (0.5 + w) - (u2 + d2t) * w;
                    float edge = clamp(0.5 + (dv - dh) / (dh + dv + 0.001) * 2.5, 0.0, 1.0);
                    vec3 lo = min(min(l, r), min(u, d));
                    vec3 hi = max(max(l, r), max(u, d));
                    rgb = clamp(mix(cv, ch, edge), lo, hi);
                }
                gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);
            """;

    private static final String PRESENT_SHADER = ShaderTemplates.viewportFragmentShader("", """
                vec2 superSize = vec2(u_texWidth, u_texHeight) * 2.0;
                float superScale = max(u_scale * 0.5, 0.0001);
                vec2 texel = (centre - vec2(u_vx, u_vy)) / superScale - 0.5;
                vec2 shifted = texel - 0.5;
                vec2 base = floor(shifted);
                vec2 cellFrac = shifted - base;
                vec2 blend = clamp((cellFrac - 0.5) * max(superScale, 1.0) + 0.5, 0.0, 1.0);
                vec2 sampleCoord = clamp(base + 0.5 + blend, vec2(0.5), superSize - 0.5);
                gl_FragColor = vec4(texture2D(u_texture, sampleCoord / superSize).rgb, 1.0);
            """);

    private static final ShaderPassGraph GRAPH = new ShaderPassGraph(List.of(
            new ShaderPassSpec(
                    "super-xbr-pass0",
                    new FboTargetSpec.SourceRelative(2.0, 2.0),
                    List.of(new PassInputBinding(
                            "u_texture", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST)),
                    ShaderTemplates.intermediatePassShader("uniform sampler2D u_texture;", PASS0_HELPERS, PASS0_BODY)),
            new ShaderPassSpec(
                    "super-xbr-pass1",
                    new FboTargetSpec.SourceRelative(2.0, 2.0),
                    List.of(new PassInputBinding(
                            "u_pass0", new PassInputSource.PassOutput(0), TextureFilterKind.NEAREST)),
                    ShaderTemplates.intermediatePassShader("uniform sampler2D u_pass0;", PASS1_HELPERS, PASS1_BODY)),
            new ShaderPassSpec(
                    "super-xbr-present",
                    new FboTargetSpec.FinalViewport(),
                    List.of(new PassInputBinding(
                            "u_texture", new PassInputSource.PassOutput(1), TextureFilterKind.LINEAR)),
                    PRESENT_SHADER)));

    @Override
    public ScalingMode mode() {
        return ScalingMode.SUPER_XBR;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.EXPERIMENTAL;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_SUPER_XBR_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_SUPER_XBR_DESC;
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
        return PRESENT_SHADER;
    }

    @Override
    public ShaderPassGraph passGraph() {
        return GRAPH;
    }
}
