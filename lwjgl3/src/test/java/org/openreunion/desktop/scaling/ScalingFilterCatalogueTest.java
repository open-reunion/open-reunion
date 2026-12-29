package org.openreunion.desktop.scaling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

class ScalingFilterCatalogueTest {
    private static final List<String> REQUIRED_UNIFORMS =
            List.of("u_texture", "u_fbHeight", "u_vx", "u_vy", "u_vw", "u_vh", "u_scale", "u_texWidth", "u_texHeight");

    private static final List<String> FORBIDDEN_GLSL_TOKENS =
            List.of("texelFetch", "textureSize", "fwidth", "dFdx", "dFdy");

    private static final Map<ScalingMode, TextKey> EXPECTED_DISPLAY_NAME_KEYS = Map.ofEntries(
            Map.entry(ScalingMode.NEAREST, TextKey.SCALING_FILTER_NEAREST_NAME),
            Map.entry(ScalingMode.PIXEL_ART, TextKey.SCALING_FILTER_PIXEL_ART_NAME),
            Map.entry(ScalingMode.INTEGER, TextKey.SCALING_FILTER_INTEGER_NEAREST_NAME),
            Map.entry(ScalingMode.BILINEAR, TextKey.SCALING_FILTER_BILINEAR_NAME),
            Map.entry(ScalingMode.BICUBIC, TextKey.SCALING_FILTER_BICUBIC_NAME),
            Map.entry(ScalingMode.JINC, TextKey.SCALING_FILTER_JINC_ANTI_RINGING_NAME),
            Map.entry(ScalingMode.EASU, TextKey.SCALING_FILTER_FSR_EASU_NAME),
            Map.entry(ScalingMode.DEDITHER, TextKey.SCALING_FILTER_DEDITH_PIXEL_ART_NAME),
            Map.entry(ScalingMode.CRT_GRILLE, TextKey.SCALING_FILTER_CRT_APERTURE_GRILLE_NAME),
            Map.entry(ScalingMode.CRT_SHADOW, TextKey.SCALING_FILTER_CRT_SHADOW_MASK_NAME),
            Map.entry(ScalingMode.XBR, TextKey.SCALING_FILTER_XBR_LEVEL3_NAME),
            Map.entry(ScalingMode.SUPER_XBR, TextKey.SCALING_FILTER_SUPER_XBR_NAME),
            Map.entry(ScalingMode.CRT_HALATION, TextKey.SCALING_FILTER_CRT_HALATION_NAME),
            Map.entry(ScalingMode.SCALEFX, TextKey.SCALING_FILTER_SCALE_FX_NAME));

    private static final List<String> INTERMEDIATE_UNIFORMS =
            List.of("u_texWidth", "u_texHeight", "u_outWidth", "u_outHeight");

    @Test
    @DisplayName(
            "DefaultScalingFilterCatalogue registers all 14 modes across Regular, High-End, and Experimental plus 5 planned placeholders")
    void registersAllFourteenModesInOrder() {
        ScalingFilterCatalogue catalogue = new DefaultScalingFilterCatalogue();

        assertThat(catalogue.byCategory(ScalingCategory.REGULAR))
                .extracting(ScalingFilterDescriptor::mode)
                .containsExactly(
                        ScalingMode.NEAREST,
                        ScalingMode.PIXEL_ART,
                        ScalingMode.INTEGER,
                        ScalingMode.BILINEAR,
                        ScalingMode.BICUBIC);

        assertThat(catalogue.byCategory(ScalingCategory.HIGH_END))
                .extracting(ScalingFilterDescriptor::mode)
                .containsExactly(
                        ScalingMode.JINC,
                        ScalingMode.EASU,
                        ScalingMode.DEDITHER,
                        ScalingMode.CRT_GRILLE,
                        ScalingMode.CRT_SHADOW,
                        ScalingMode.XBR);

        assertThat(catalogue.byCategory(ScalingCategory.EXPERIMENTAL))
                .extracting(ScalingFilterDescriptor::mode)
                .containsExactly(ScalingMode.SUPER_XBR, ScalingMode.CRT_HALATION, ScalingMode.SCALEFX);

        assertThat(catalogue.plannedByCategory(ScalingCategory.REGULAR)).isEmpty();
        assertThat(catalogue.plannedByCategory(ScalingCategory.HIGH_END)).isEmpty();
        assertThat(catalogue.plannedByCategory(ScalingCategory.EXPERIMENTAL))
                .extracting(PlannedFilterDescriptor::id)
                .containsExactly("crt-royale", "temporal-crt", "lanczos3", "xbrz-omniscale", "mdapt-dedither");

        TextCatalogue textCatalogue = TextCatalogue.keyEcho();
        var seen = EnumSet.noneOf(ScalingMode.class);
        for (ScalingMode mode : ScalingMode.values()) {
            ScalingFilterDescriptor descriptor = catalogue.descriptorFor(mode);
            TextKey expectedKey = EXPECTED_DISPLAY_NAME_KEYS.get(mode);
            assertThat(descriptor.mode()).isEqualTo(mode);
            assertThat(descriptor.displayNameKey()).isEqualTo(expectedKey);
            assertThat(descriptor.displayName(textCatalogue)).isEqualTo(expectedKey.id());
            assertThat(descriptor.description(textCatalogue))
                    .isEqualTo(descriptor.descriptionKey().id())
                    .isNotBlank();
            assertThat(descriptor.textureFilter()).isNotNull();
            assertThat(descriptor.viewportPolicy()).isNotNull();
            assertThat(descriptor.passGraph()).isNotNull();
            assertThat(seen.add(mode)).isTrue();
        }
        assertThat(seen).hasSize(ScalingMode.values().length);
        assertThat(catalogue.descriptorFor(ScalingMode.SUPER_XBR).passGraph().passes())
                .hasSize(3);
        assertThat(catalogue.descriptorFor(ScalingMode.CRT_HALATION).passGraph().passes())
                .hasSize(3);
        assertThat(catalogue.descriptorFor(ScalingMode.SCALEFX).passGraph().passes())
                .hasSize(4);
    }

    @Test
    @DisplayName(
            "DefaultScalingFilterCatalogue rejects duplicate planned IDs and collisions with implemented ScalingMode IDs")
    void rejectsDuplicateAndCollidingPlannedIds() {
        var base = new DefaultScalingFilterCatalogue();
        List<ScalingFilterDescriptor> implemented =
                Arrays.stream(ScalingMode.values()).map(base::descriptorFor).toList();
        var colliding = new PlannedFilterDescriptor(
                ScalingMode.NEAREST.stableId(), ScalingCategory.EXPERIMENTAL, "Collision", "Collides with live mode");
        assertThatThrownBy(() -> new DefaultScalingFilterCatalogue(implemented, List.of(colliding)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("collides");

        var dupA = new PlannedFilterDescriptor("dup-id", ScalingCategory.EXPERIMENTAL, "Dup A", "First");
        var dupB = new PlannedFilterDescriptor("dup-id", ScalingCategory.EXPERIMENTAL, "Dup B", "Second");
        assertThatThrownBy(() -> new DefaultScalingFilterCatalogue(implemented, List.of(dupA, dupB)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Duplicate planned filter id");
    }

    @Test
    @DisplayName(
            "Every catalogue shader pass declares GLES precision, actively uses its uniforms, and stays GLSL 1.10 clean")
    void everyShaderIsGl20CleanAndUsesDeclaredUniforms() {
        ScalingFilterCatalogue catalogue = new DefaultScalingFilterCatalogue();
        for (ScalingMode mode : ScalingMode.values()) {
            ShaderPassGraph graph = catalogue.descriptorFor(mode).passGraph();
            int lastIdx = graph.passes().size() - 1;
            for (int p = 0; p < graph.passes().size(); p++) {
                ShaderPassSpec pass = graph.passes().get(p);
                String glsl = pass.fragmentShaderSource();
                assertThat(glsl)
                        .as("Pass %s of %s must include precision highp float", pass.passName(), mode)
                        .contains("precision highp float;");
                assertThat(glsl).contains("gl_FragColor");

                List<String> expectedUniforms = p == lastIdx ? REQUIRED_UNIFORMS : INTERMEDIATE_UNIFORMS;
                for (String uniform : expectedUniforms) {
                    assertThat(glsl)
                            .as("Pass %s of %s must declare uniform %s", pass.passName(), mode, uniform)
                            .contains(uniform);
                    // Intermediate passes may omit unused metadata uniforms (GlScalingShaderPipeline checks
                    // hasUniform).
                    if (p == lastIdx) {
                        int first = glsl.indexOf(uniform);
                        int second = glsl.indexOf(uniform, first + uniform.length());
                        assertThat(second)
                                .as("Final pass %s of %s must actively use uniform %s", pass.passName(), mode, uniform)
                                .isGreaterThan(first);
                    }
                }
                for (PassInputBinding binding : pass.inputs()) {
                    assertThat(glsl)
                            .as("Pass %s of %s must declare sampler %s", pass.passName(), mode, binding.uniformName())
                            .contains(binding.uniformName());
                }
                for (String forbidden : FORBIDDEN_GLSL_TOKENS) {
                    assertThat(glsl)
                            .as("Pass %s of %s must stay GLSL 1.10 clean (no %s)", pass.passName(), mode, forbidden)
                            .doesNotContain(forbidden);
                }
            }
        }
        String xbrGlsl = catalogue.descriptorFor(ScalingMode.XBR).fragmentShaderSource();
        assertThat(xbrGlsl).contains("vec3 d = (a - b) * 255.0;");
        assertThat(xbrGlsl).doesNotContain("vec3 d = abs(a - b);");

        // Experimental multi-pass symmetry & precision invariants (regression tests).
        String superXbrPass0 = catalogue
                .descriptorFor(ScalingMode.SUPER_XBR)
                .passGraph()
                .passes()
                .get(0)
                .fragmentShaderSource();
        assertThat(superXbrPass0)
                .contains("abs(xbrLuma(sLD) - xbrLuma(a))")
                .contains("abs(xbrLuma(d) - xbrLuma(sRD))")
                .doesNotContain("abs(xbrLuma(sLD) - xbrLuma(d))")
                .doesNotContain("abs(xbrLuma(a) - xbrLuma(sRD))");
        String superXbrPresent = catalogue
                .descriptorFor(ScalingMode.SUPER_XBR)
                .passGraph()
                .passes()
                .get(2)
                .fragmentShaderSource();
        assertThat(superXbrPresent).contains("/ superScale - 0.5;");

        String halationPass0 = catalogue
                .descriptorFor(ScalingMode.CRT_HALATION)
                .passGraph()
                .passes()
                .get(0)
                .fragmentShaderSource();
        String halationPass1 = catalogue
                .descriptorFor(ScalingMode.CRT_HALATION)
                .passGraph()
                .passes()
                .get(1)
                .fragmentShaderSource();
        String halationPresent = catalogue
                .descriptorFor(ScalingMode.CRT_HALATION)
                .passGraph()
                .passes()
                .get(2)
                .fragmentShaderSource();
        assertThat(halationPass0).contains("max(max(lin.r, lin.g), lin.b)").contains("sqrt(clamp(sum");
        assertThat(halationPass1).contains("c * c").contains("sqrt(clamp(sum");
        assertThat(halationPresent).contains("glowRaw * glowRaw").contains("0.72");

        String scaleFxPass1 = catalogue
                .descriptorFor(ScalingMode.SCALEFX)
                .passGraph()
                .passes()
                .get(1)
                .fragmentShaderSource();
        String scaleFxPass2 = catalogue
                .descriptorFor(ScalingMode.SCALEFX)
                .passGraph()
                .passes()
                .get(2)
                .fragmentShaderSource();
        String scaleFxPresent = catalogue
                .descriptorFor(ScalingMode.SCALEFX)
                .passGraph()
                .passes()
                .get(3)
                .fragmentShaderSource();
        assertThat(scaleFxPass1).contains("mNE.w").doesNotContain("mN.w");
        assertThat(scaleFxPass2).contains("mNE.w").doesNotContain("mN.w");
        assertThat(scaleFxPresent)
                .contains("u_scale <= 1.0001")
                .contains("rgbDist")
                .doesNotContain("lumaDist");
    }
}
