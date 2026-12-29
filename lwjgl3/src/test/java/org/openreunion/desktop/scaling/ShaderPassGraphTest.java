package org.openreunion.desktop.scaling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ShaderPassGraphTest {

    @Test
    @DisplayName("ShaderPassGraph.singlePass wraps one viewport pass without intermediate FBOs or temporal history")
    void wrapsSinglePassCleanly() {
        ShaderPassGraph graph = ShaderPassGraph.singlePass(TextureFilterKind.NEAREST, "void main() {}");

        assertThat(graph.isMultiPass()).isFalse();
        assertThat(graph.usesTemporalHistory()).isFalse();
        assertThat(graph.passes()).hasSize(1);
        ShaderPassSpec pass = graph.passes().getFirst();
        assertThat(pass.target()).isInstanceOf(FboTargetSpec.FinalViewport.class);
        assertThat(pass.inputs())
                .containsExactly(new PassInputBinding(
                        "u_texture", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST));
    }

    @Test
    @DisplayName("FboTargetSpec resolves source-relative, viewport-relative, and separable dimensions accurately")
    void resolvesTargetDimensionsAcrossAllSpecVariants() {
        assertThat(new FboTargetSpec.SourceRelative(2.0, 2.0).resolveWidth(320, 1000.0))
                .isEqualTo(640);
        assertThat(new FboTargetSpec.SourceRelative(2.0, 2.0).resolveHeight(200, 625.0))
                .isEqualTo(400);
        assertThat(new FboTargetSpec.ViewportRelative(0.5, 0.5).resolveWidth(320, 1000.0))
                .isEqualTo(500);
        assertThat(new FboTargetSpec.ViewportRelative(0.5, 0.5).resolveHeight(200, 625.0))
                .isEqualTo(313);
        var separable = new FboTargetSpec.HorizontalViewportVerticalSource();
        assertThat(separable.resolveWidth(320, 1000.0)).isEqualTo(1000);
        assertThat(separable.resolveHeight(200, 625.0)).isEqualTo(200);
        assertThat(new FboTargetSpec.FinalViewport().resolveWidth(320, 1250.0)).isEqualTo(1250);
        assertThat(new FboTargetSpec.FinalViewport().resolveHeight(200, 875.0)).isEqualTo(875);

        assertThatThrownBy(() -> new FboTargetSpec.SourceRelative(0.0, 1.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FboTargetSpec.ViewportRelative(Double.NaN, 1.0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "ShaderPassGraph rejects empty graphs, non-final viewport targets, forward pass references, duplicate uniforms, and >8 units")
    void validatesDagTerminationAndBindingConstraints() {
        var srcBinding =
                new PassInputBinding("u_texture", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST);
        var pass0 = new ShaderPassSpec("p0", new FboTargetSpec.SourceRelative(1.0, 1.0), List.of(srcBinding), "p0");
        var badFinal = new ShaderPassSpec("p1", new FboTargetSpec.SourceRelative(1.0, 1.0), List.of(srcBinding), "p1");
        var earlyFinal = new ShaderPassSpec("pf", new FboTargetSpec.FinalViewport(), List.of(srcBinding), "pf");
        var selfRef = new ShaderPassSpec(
                "self",
                new FboTargetSpec.SourceRelative(1.0, 1.0),
                List.of(new PassInputBinding("u_prev", new PassInputSource.PassOutput(0), TextureFilterKind.NEAREST)),
                "self");
        var goodFinal = new ShaderPassSpec(
                "final",
                new FboTargetSpec.FinalViewport(),
                List.of(
                        srcBinding,
                        new PassInputBinding("u_p0", new PassInputSource.PassOutput(0), TextureFilterKind.LINEAR)),
                "final");

        assertThatThrownBy(() -> new ShaderPassGraph(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ShaderPassGraph(List.of(pass0, badFinal)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("FinalViewport");
        assertThatThrownBy(() -> new ShaderPassGraph(List.of(earlyFinal, goodFinal)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Intermediate pass");
        assertThatThrownBy(() -> new ShaderPassGraph(List.of(selfRef, goodFinal)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-preceding");
        assertThatThrownBy(() -> new ShaderPassSpec(
                        "dup", new FboTargetSpec.FinalViewport(), List.of(srcBinding, srcBinding), "dup"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Duplicate");

        var nineBindings = List.of(
                new PassInputBinding("u0", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                new PassInputBinding("u1", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                new PassInputBinding("u2", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                new PassInputBinding("u3", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                new PassInputBinding("u4", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                new PassInputBinding("u5", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                new PassInputBinding("u6", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                new PassInputBinding("u7", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                new PassInputBinding("u8", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST));
        assertThatThrownBy(() -> new ShaderPassSpec("tooMany", new FboTargetSpec.FinalViewport(), nineBindings, "glsl"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max texture units");

        // Same source bound twice with conflicting GL20 texture filters must be rejected.
        var conflictingFilters = List.of(
                new PassInputBinding("u_near", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                new PassInputBinding("u_lin", new PassInputSource.OriginalSource(), TextureFilterKind.LINEAR));
        assertThatThrownBy(() ->
                        new ShaderPassSpec("conflict", new FboTargetSpec.FinalViewport(), conflictingFilters, "glsl"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("conflicting");

        // Duplicate pass names across a graph must be rejected.
        var dupNameFinal = new ShaderPassSpec("p0", new FboTargetSpec.FinalViewport(), List.of(srcBinding), "p0");
        assertThatThrownBy(() -> new ShaderPassGraph(List.of(pass0, dupNameFinal)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Duplicate pass name");
    }

    @Test
    @DisplayName("ShaderPassGraph detects temporal history usage when a pass binds PreviousFrameOutput")
    void detectsTemporalHistoryFlag() {
        var temporalPass = new ShaderPassSpec(
                "temporal",
                new FboTargetSpec.FinalViewport(),
                List.of(
                        new PassInputBinding(
                                "u_texture", new PassInputSource.OriginalSource(), TextureFilterKind.NEAREST),
                        new PassInputBinding(
                                "u_history", new PassInputSource.PreviousFrameOutput(), TextureFilterKind.LINEAR)),
                "void main() {}");
        var graph = new ShaderPassGraph(List.of(temporalPass));

        assertThat(graph.usesTemporalHistory()).isTrue();
    }
}
