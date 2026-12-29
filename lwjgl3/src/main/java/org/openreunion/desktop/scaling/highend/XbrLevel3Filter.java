/*
 * Adapted from Hyllian's xBR-lv3 Shader:
 *
 * Copyright (C) 2011-2015 Hyllian - sergiogdb@gmail.com
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package org.openreunion.desktop.scaling.highend;

import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.scaling.ShaderTemplates;
import org.openreunion.desktop.scaling.TextureFilterKind;
import org.openreunion.desktop.scaling.UniformViewportPolicy;
import org.openreunion.desktop.scaling.ViewportSizingPolicy;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/** Single-pass 5x5 xBR Level 3 edge-directed vector scaler supporting 45-degree and 2:1 shallow slopes. */
public final class XbrLevel3Filter implements ScalingFilterDescriptor {
    private static final String HELPERS = """
            vec3 fetchXbr(vec2 coord, vec2 texSize) {
                vec2 clamped = clamp(coord + 0.5, vec2(0.5), texSize - 0.5);
                return texture2D(u_texture, clamped / texSize).rgb;
            }
            float xbrDiff(vec3 a, vec3 b) {
                vec3 d = (a - b) * 255.0;
                float y = abs(dot(d, vec3(0.299, 0.587, 0.114)));
                float u = abs(dot(d, vec3(-0.169, -0.331, 0.5)));
                float v = abs(dot(d, vec3(0.5, -0.419, -0.081)));
                return y * 48.0 + u * 7.0 + v * 6.0;
            }
            bool xbrEq(vec3 a, vec3 b) {
                return xbrDiff(a, b) < 15.5;
            }
            """;

    private static final String BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 texel = (centre - vec2(u_vx, u_vy)) / u_scale;
                vec2 centreTex = floor(texel);
                vec2 fp = (texel - centreTex) - 0.5;
                float sx = fp.x >= 0.0 ? 1.0 : -1.0;
                float sy = fp.y >= 0.0 ? 1.0 : -1.0;
                vec2 p = abs(fp);

                vec3 E = fetchXbr(centreTex, texSize);
                vec3 F = fetchXbr(centreTex + vec2(sx, 0.0), texSize);
                vec3 H = fetchXbr(centreTex + vec2(0.0, sy), texSize);
                vec3 I = fetchXbr(centreTex + vec2(sx, sy), texSize);
                vec3 D = fetchXbr(centreTex + vec2(-sx, 0.0), texSize);
                vec3 B = fetchXbr(centreTex + vec2(0.0, -sy), texSize);
                vec3 C = fetchXbr(centreTex + vec2(sx, -sy), texSize);
                vec3 G = fetchXbr(centreTex + vec2(-sx, sy), texSize);
                vec3 F4 = fetchXbr(centreTex + vec2(2.0 * sx, 0.0), texSize);
                vec3 I4 = fetchXbr(centreTex + vec2(2.0 * sx, sy), texSize);
                vec3 H5 = fetchXbr(centreTex + vec2(0.0, 2.0 * sy), texSize);
                vec3 I5 = fetchXbr(centreTex + vec2(sx, 2.0 * sy), texSize);
                vec3 C4 = fetchXbr(centreTex + vec2(2.0 * sx, -sy), texSize);
                vec3 G5 = fetchXbr(centreTex + vec2(-sx, 2.0 * sy), texSize);

                float eCost = xbrDiff(E, C) + xbrDiff(E, G) + xbrDiff(I, H5) + xbrDiff(I, F4) + 4.0 * xbrDiff(H, F);
                float iCost = xbrDiff(H, D) + xbrDiff(F, B) + xbrDiff(I, I4) + xbrDiff(I, I5) + 4.0 * xbrDiff(E, I);

                bool diffEF = !xbrEq(E, F);
                bool diffEH = !xbrEq(E, H);
                bool cornerEdr = (eCost < iCost) && diffEF && diffEH;
                bool doLeft = cornerEdr && (xbrDiff(F, G) * 2.0 <= xbrDiff(H, C)) && !xbrEq(E, G);
                bool doUp = cornerEdr && (xbrDiff(H, C) * 2.0 <= xbrDiff(F, G)) && !xbrEq(E, C);

                bool extLeft = !diffEF && diffEH && !xbrEq(E, G) && xbrEq(H, I) && xbrEq(E, C);
                bool extUp = !diffEH && diffEF && !xbrEq(E, C) && xbrEq(F, I) && xbrEq(E, G);

                float aa = 0.5 / max(u_scale, 1.0);
                vec3 cornerBlendTarget = xbrDiff(E, F) <= xbrDiff(E, H) ? F : H;
                vec3 rgb = E;

                if (cornerEdr) {
                    float d45 = p.x + p.y - 0.5;
                    float d21L = p.x + 2.0 * p.y - 0.5;
                    float d21U = 2.0 * p.x + p.y - 0.5;
                    float d = d45;
                    if (doLeft && !doUp) {
                        d = d21L;
                    } else if (doUp && !doLeft) {
                        d = d21U;
                    }
                    float amount = smoothstep(-aa, aa, d);
                    rgb = mix(E, cornerBlendTarget, amount);
                } else if (extLeft && !xbrEq(F, C4)) {
                    float d = 2.0 * p.y - p.x - 0.5;
                    float amount = smoothstep(-aa, aa, d);
                    rgb = mix(E, H, amount);
                } else if (extUp && !xbrEq(H, G5)) {
                    float d = 2.0 * p.x - p.y - 0.5;
                    float amount = smoothstep(-aa, aa, d);
                    rgb = mix(E, F, amount);
                }
                gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);
            """;

    private static final String FRAGMENT_SHADER = ShaderTemplates.viewportFragmentShader(HELPERS, BODY);

    @Override
    public ScalingMode mode() {
        return ScalingMode.XBR;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.HIGH_END;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_XBR_LEVEL3_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_XBR_LEVEL3_DESC;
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
