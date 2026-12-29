package org.openreunion.desktop.scaling.highend;

import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.scaling.ShaderTemplates;
import org.openreunion.desktop.scaling.TextureFilterKind;
import org.openreunion.desktop.scaling.UniformViewportPolicy;
import org.openreunion.desktop.scaling.ViewportSizingPolicy;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/** Single-pass 3x3 chequerboard de-dithering filter fused with Sharp-Bilinear pixel-art seams. */
public final class DeDitherPixelArtFilter implements ScalingFilterDescriptor {
    private static final String HELPERS = """
            vec3 fetchPx(vec2 coord, vec2 texSize) {
                vec2 clamped = clamp(coord + 0.5, vec2(0.5), texSize - 0.5);
                return texture2D(u_texture, clamped / texSize).rgb;
            }
            float colDist(vec3 a, vec3 b) {
                vec3 d = abs(a - b);
                return max(max(d.r, d.g), d.b);
            }
            vec3 deditherTexel(vec2 coord, vec2 texSize) {
                vec3 c = fetchPx(coord, texSize);
                vec3 n = fetchPx(coord + vec2(0.0, -1.0), texSize);
                vec3 s = fetchPx(coord + vec2(0.0, 1.0), texSize);
                vec3 w = fetchPx(coord + vec2(-1.0, 0.0), texSize);
                vec3 e = fetchPx(coord + vec2(1.0, 0.0), texSize);
                vec3 nw = fetchPx(coord + vec2(-1.0, -1.0), texSize);
                vec3 ne = fetchPx(coord + vec2(1.0, -1.0), texSize);
                vec3 sw = fetchPx(coord + vec2(-1.0, 1.0), texSize);
                vec3 se = fetchPx(coord + vec2(1.0, 1.0), texSize);

                vec3 orthoRef = 0.25 * (n + s + w + e);
                float orthoSpread = max(
                        max(colDist(n, orthoRef), colDist(s, orthoRef)),
                        max(colDist(w, orthoRef), colDist(e, orthoRef)));
                float diff = colDist(c, orthoRef);

                int diagMatches = 0;
                if (colDist(nw, c) < 0.08) {
                    diagMatches += 1;
                }
                if (colDist(ne, c) < 0.08) {
                    diagMatches += 1;
                }
                if (colDist(sw, c) < 0.08) {
                    diagMatches += 1;
                }
                if (colDist(se, c) < 0.08) {
                    diagMatches += 1;
                }

                if (orthoSpread < 0.09 && diff > 0.03 && diff < 0.65 && diagMatches >= 2) {
                    return mix(c, orthoRef, 0.5);
                }
                return c;
            }
            """;

    private static final String BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 texel = (centre - vec2(u_vx, u_vy)) / u_scale;
                vec2 shifted = texel - 0.5;
                vec2 base = floor(shifted);
                vec2 cellFrac = shifted - base;
                vec2 blend = clamp((cellFrac - 0.5) * max(u_scale, 1.0) + 0.5, 0.0, 1.0);

                vec3 c00 = deditherTexel(base, texSize);
                vec3 c10 = deditherTexel(base + vec2(1.0, 0.0), texSize);
                vec3 c01 = deditherTexel(base + vec2(0.0, 1.0), texSize);
                vec3 c11 = deditherTexel(base + vec2(1.0, 1.0), texSize);

                vec3 top = mix(c00, c10, blend.x);
                vec3 bottom = mix(c01, c11, blend.x);
                vec3 rgb = clamp(mix(top, bottom, blend.y), 0.0, 1.0);
                gl_FragColor = vec4(rgb, 1.0);
            """;

    private static final String FRAGMENT_SHADER = ShaderTemplates.viewportFragmentShader(HELPERS, BODY);

    @Override
    public ScalingMode mode() {
        return ScalingMode.DEDITHER;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.HIGH_END;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_DEDITH_PIXEL_ART_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_DEDITH_PIXEL_ART_DESC;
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
