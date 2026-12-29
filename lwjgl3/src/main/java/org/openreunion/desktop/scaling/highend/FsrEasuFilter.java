/*
 * Adapted from AMD FidelityFX FSR 1.0 (ffx_fsr1.h):
 *
 * Copyright (c) 2021 Advanced Micro Devices, Inc. All rights reserved.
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

/** Single-pass 12-tap directional edge-adaptive Lanczos-2 (FSR-EASU style) scaling descriptor. */
public final class FsrEasuFilter implements ScalingFilterDescriptor {
    private static final String HELPERS = """
            vec3 fetchTap(vec2 base, float dx, float dy, vec2 texSize) {
                vec2 coord = clamp(base + vec2(dx, dy) + 0.5, vec2(0.5), texSize - 0.5);
                return texture2D(u_texture, coord / texSize).rgb;
            }
            float easuLuma(vec3 rgb) {
                return 0.25 * rgb.r + 0.5 * rgb.g + 0.25 * rgb.b;
            }
            void accumSet(
                    inout vec2 dir,
                    inout float len,
                    vec2 pp,
                    bool biS,
                    bool biT,
                    bool biU,
                    bool biV,
                    float lA,
                    float lB,
                    float lC,
                    float lD,
                    float lE) {
                float w = 0.0;
                if (biS) {
                    w = (1.0 - pp.x) * (1.0 - pp.y);
                }
                if (biT) {
                    w = pp.x * (1.0 - pp.y);
                }
                if (biU) {
                    w = (1.0 - pp.x) * pp.y;
                }
                if (biV) {
                    w = pp.x * pp.y;
                }
                float dc = lD - lC;
                float cb = lC - lB;
                float lenX = max(abs(dc), abs(cb));
                float dirX = lD - lB;
                dir.x += dirX * w;
                float lenXClamped = clamp(abs(dirX) / max(lenX, 0.00001), 0.0, 1.0);
                len += (lenXClamped * lenXClamped) * w;

                float ec = lE - lC;
                float ca = lC - lA;
                float lenY = max(abs(ec), abs(ca));
                float dirY = lE - lA;
                dir.y += dirY * w;
                float lenYClamped = clamp(abs(dirY) / max(lenY, 0.00001), 0.0, 1.0);
                len += (lenYClamped * lenYClamped) * w;
            }
            void easuTap(
                    inout vec3 colourSum,
                    inout float weightSum,
                    vec2 off,
                    vec2 dir,
                    vec2 scale,
                    float lob,
                    float clp,
                    vec3 tap) {
                vec2 rot = vec2(dot(off, dir), dot(off, vec2(-dir.y, dir.x))) * scale;
                float d2 = min(dot(rot, rot), clp);
                float base = 0.4 * d2 - 1.0;
                float win = lob * d2 - 1.0;
                float w = (1.5625 * base * base - 0.5625) * (win * win);
                colourSum += tap * w;
                weightSum += w;
            }
            """;

    private static final String BODY = """
                vec2 texSize = vec2(u_texWidth, u_texHeight);
                vec2 texel = (centre - vec2(u_vx, u_vy)) / u_scale;
                vec2 shifted = texel - 0.5;
                vec2 base = floor(shifted);
                vec2 pp = shifted - base;

                vec3 b = fetchTap(base, 0.0, -1.0, texSize);
                vec3 c = fetchTap(base, 1.0, -1.0, texSize);
                vec3 e = fetchTap(base, -1.0, 0.0, texSize);
                vec3 f = fetchTap(base, 0.0, 0.0, texSize);
                vec3 g = fetchTap(base, 1.0, 0.0, texSize);
                vec3 h = fetchTap(base, 2.0, 0.0, texSize);
                vec3 i = fetchTap(base, -1.0, 1.0, texSize);
                vec3 j = fetchTap(base, 0.0, 1.0, texSize);
                vec3 k = fetchTap(base, 1.0, 1.0, texSize);
                vec3 l = fetchTap(base, 2.0, 1.0, texSize);
                vec3 n = fetchTap(base, 0.0, 2.0, texSize);
                vec3 o = fetchTap(base, 1.0, 2.0, texSize);

                float bL = easuLuma(b);
                float cL = easuLuma(c);
                float eL = easuLuma(e);
                float fL = easuLuma(f);
                float gL = easuLuma(g);
                float hL = easuLuma(h);
                float iL = easuLuma(i);
                float jL = easuLuma(j);
                float kL = easuLuma(k);
                float lL = easuLuma(l);
                float nL = easuLuma(n);
                float oL = easuLuma(o);

                vec2 dir = vec2(0.0);
                float len = 0.0;
                accumSet(dir, len, pp, true, false, false, false, bL, eL, fL, gL, jL);
                accumSet(dir, len, pp, false, true, false, false, cL, fL, gL, hL, kL);
                accumSet(dir, len, pp, false, false, true, false, fL, iL, jL, kL, nL);
                accumSet(dir, len, pp, false, false, false, true, gL, jL, kL, lL, oL);

                float dirLen2 = dot(dir, dir);
                bool zeroDir = dirLen2 < 0.00001;
                dir = zeroDir ? vec2(1.0, 0.0) : (dir / sqrt(dirLen2));
                len = zeroDir ? 0.0 : (len * 0.5);
                len *= len;

                float stretch = 1.0 / max(abs(dir.x), abs(dir.y));
                vec2 anisoScale = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);
                float lob = 0.5 - 0.29 * len;
                float clp = 1.0 / lob;

                vec3 min2x2 = min(min(f, g), min(j, k));
                vec3 max2x2 = max(max(f, g), max(j, k));

                vec3 colourSum = vec3(0.0);
                float weightSum = 0.0;
                easuTap(colourSum, weightSum, vec2(0.0, -1.0) - pp, dir, anisoScale, lob, clp, b);
                easuTap(colourSum, weightSum, vec2(1.0, -1.0) - pp, dir, anisoScale, lob, clp, c);
                easuTap(colourSum, weightSum, vec2(-1.0, 0.0) - pp, dir, anisoScale, lob, clp, e);
                easuTap(colourSum, weightSum, vec2(0.0, 0.0) - pp, dir, anisoScale, lob, clp, f);
                easuTap(colourSum, weightSum, vec2(1.0, 0.0) - pp, dir, anisoScale, lob, clp, g);
                easuTap(colourSum, weightSum, vec2(2.0, 0.0) - pp, dir, anisoScale, lob, clp, h);
                easuTap(colourSum, weightSum, vec2(-1.0, 1.0) - pp, dir, anisoScale, lob, clp, i);
                easuTap(colourSum, weightSum, vec2(0.0, 1.0) - pp, dir, anisoScale, lob, clp, j);
                easuTap(colourSum, weightSum, vec2(1.0, 1.0) - pp, dir, anisoScale, lob, clp, k);
                easuTap(colourSum, weightSum, vec2(2.0, 1.0) - pp, dir, anisoScale, lob, clp, l);
                easuTap(colourSum, weightSum, vec2(0.0, 2.0) - pp, dir, anisoScale, lob, clp, n);
                easuTap(colourSum, weightSum, vec2(1.0, 2.0) - pp, dir, anisoScale, lob, clp, o);

                vec3 rgb = clamp(clamp(colourSum / max(weightSum, 0.00001), min2x2, max2x2), 0.0, 1.0);
                gl_FragColor = vec4(rgb, 1.0);
            """;

    private static final String FRAGMENT_SHADER = ShaderTemplates.viewportFragmentShader(HELPERS, BODY);

    @Override
    public ScalingMode mode() {
        return ScalingMode.EASU;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.HIGH_END;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_FSR_EASU_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_FSR_EASU_DESC;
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
