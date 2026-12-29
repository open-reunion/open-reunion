package org.openreunion.desktop.scaling;

import java.util.Objects;

/** Shared GLSL 1.10 / GL20 shader framing used by single-pass and multi-pass viewport scaling filters. */
public final class ShaderTemplates {
    public static final String VERTEX_SHADER = """
            attribute vec2 a_position;
            void main() {
                gl_Position = vec4(a_position, 0.0, 1.0);
            }
            """;

    private ShaderTemplates() {}

    /** Builds a complete GLSL fragment shader with shared viewport clipping and opaque black letterbox margins. */
    public static String viewportFragmentShader(String helperFunctions, String inBoundsBody) {
        return viewportFragmentShader("", helperFunctions, inBoundsBody);
    }

    /**
     * Builds a viewport-clipped final-pass GLSL fragment shader supporting extra sampler/uniform declarations for
     * multi-pass composite shaders.
     */
    public static String viewportFragmentShader(String extraUniforms, String helperFunctions, String inBoundsBody) {
        Objects.requireNonNull(extraUniforms, "extraUniforms");
        Objects.requireNonNull(helperFunctions, "helperFunctions");
        Objects.requireNonNull(inBoundsBody, "inBoundsBody");
        return """
                #ifdef GL_ES
                precision highp float;
                #endif
                uniform sampler2D u_texture;
                %s
                uniform float u_fbHeight;
                uniform float u_vx;
                uniform float u_vy;
                uniform float u_vw;
                uniform float u_vh;
                uniform float u_scale;
                uniform float u_texWidth;
                uniform float u_texHeight;
                %s
                void main() {
                    vec2 centre = vec2(gl_FragCoord.x, u_fbHeight - gl_FragCoord.y);
                    if (centre.x < u_vx || centre.x >= u_vx + u_vw || centre.y < u_vy || centre.y >= u_vy + u_vh) {
                        gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                        return;
                    }
                %s
                }
                """.formatted(extraUniforms, helperFunctions, inBoundsBody);
    }

    /**
     * Builds an intermediate offscreen FBO fragment shader operating directly in texel-memory orientation
     * ({@code gl_FragCoord.xy} with no Y-flip) so {@code v = 0} remains scene top across chained passes.
     */
    public static String intermediatePassShader(String samplerUniforms, String helperFunctions, String body) {
        Objects.requireNonNull(samplerUniforms, "samplerUniforms");
        Objects.requireNonNull(helperFunctions, "helperFunctions");
        Objects.requireNonNull(body, "body");
        return """
                #ifdef GL_ES
                precision highp float;
                #endif
                %s
                uniform float u_texWidth;
                uniform float u_texHeight;
                uniform float u_outWidth;
                uniform float u_outHeight;
                %s
                void main() {
                %s
                }
                """.formatted(samplerUniforms, helperFunctions, body);
    }
}
