package org.openreunion.desktop.scaling;

import java.util.Locale;

/** Shared linear-light sRGB conversion and row-beam GLSL helper functions for VGA CRT shaders. */
public final class CrtShaderMaths {
    private CrtShaderMaths() {}

    /** Emits GLSL 1.10 linear/sRGB transfer and luminance-adaptive scanline functions using {@link Locale#ROOT}. */
    public static String helpers(double sigmaDark, double sigmaBright, double scanAttenuation) {
        return String.format(Locale.ROOT, """
                vec3 toLinear(vec3 c) {
                    vec3 s = max(c, vec3(0.0001));
                    vec3 p = pow(s, vec3(2.2));
                    return mix(vec3(0.0), p, step(vec3(0.0001), c));
                }
                vec3 toSrgb(vec3 c) {
                    vec3 s = max(c, vec3(0.0001));
                    vec3 p = pow(s, vec3(1.0 / 2.2));
                    return mix(vec3(0.0), p, step(vec3(0.0001), c));
                }
                vec3 sampleRowLinear(float x0, float x1, float rowY, float blendX, vec2 texSize) {
                    float yClamped = clamp(rowY + 0.5, 0.5, texSize.y - 0.5);
                    float x0Clamped = clamp(x0 + 0.5, 0.5, texSize.x - 0.5);
                    float x1Clamped = clamp(x1 + 0.5, 0.5, texSize.x - 0.5);
                    vec3 c0 = toLinear(texture2D(u_texture, vec2(x0Clamped, yClamped) / texSize).rgb);
                    vec3 c1 = toLinear(texture2D(u_texture, vec2(x1Clamped, yClamped) / texSize).rgb);
                    return mix(c0, c1, blendX);
                }
                float scanlineWeight(float dy, vec3 linearColour, float scanStrength) {
                    float luma = dot(linearColour, vec3(0.2126, 0.7152, 0.0722));
                    float wid = mix(%.4f, %.4f, clamp(luma, 0.0, 1.0));
                    float w = exp(-(dy * dy) / (2.0 * wid * wid));
                    return mix(1.0, w, scanStrength * %.4f);
                }
                """, sigmaDark, sigmaBright, scanAttenuation);
    }
}
