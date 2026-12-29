package org.openreunion.desktop.scaling;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Validated acyclic pass DAG defining a single-pass or multi-pass GPU scaling filter.
 *
 * <p>Passes {@code 0..N-2} must target intermediate offscreen FBOs and may only read
 * {@link PassInputSource.OriginalSource}, {@link PassInputSource.PreviousFrameOutput}, or strictly earlier
 * {@link PassInputSource.PassOutput} stages. Pass {@code N-1} must target {@link FboTargetSpec.FinalViewport}.
 */
public record ShaderPassGraph(List<ShaderPassSpec> passes) {
    /** Validates DAG acyclicity and final-viewport termination invariants. */
    public ShaderPassGraph {
        Objects.requireNonNull(passes, "passes");
        passes = List.copyOf(passes);
        if (passes.isEmpty()) {
            throw new IllegalArgumentException("ShaderPassGraph must contain at least one pass");
        }
        int lastIndex = passes.size() - 1;
        var seenPassNames = new HashSet<String>(passes.size());
        for (int i = 0; i < passes.size(); i++) {
            ShaderPassSpec pass = Objects.requireNonNull(passes.get(i), "pass");
            if (!seenPassNames.add(pass.passName())) {
                throw new IllegalArgumentException("Duplicate pass name '" + pass.passName() + "' in ShaderPassGraph");
            }
            boolean isFinal = i == lastIndex;
            if (isFinal && !(pass.target() instanceof FboTargetSpec.FinalViewport)) {
                throw new IllegalArgumentException("Final pass '" + pass.passName() + "' must target FinalViewport");
            }
            if (!isFinal && pass.target() instanceof FboTargetSpec.FinalViewport) {
                throw new IllegalArgumentException(
                        "Intermediate pass '" + pass.passName() + "' cannot target FinalViewport");
            }
            for (PassInputBinding binding : pass.inputs()) {
                if (binding.source() instanceof PassInputSource.PassOutput(int passIndex) && passIndex >= i) {
                    throw new IllegalArgumentException("Pass '" + pass.passName() + "' (index " + i
                            + ") references non-preceding pass output " + passIndex);
                }
            }
        }
    }

    /** Wraps a legacy single-pass viewport fragment shader into a 1-pass {@link ShaderPassGraph}. */
    public static ShaderPassGraph singlePass(TextureFilterKind filter, String fragmentShaderSource) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(fragmentShaderSource, "fragmentShaderSource");
        return new ShaderPassGraph(List.of(new ShaderPassSpec(
                "present",
                new FboTargetSpec.FinalViewport(),
                List.of(new PassInputBinding("u_texture", new PassInputSource.OriginalSource(), filter)),
                fragmentShaderSource)));
    }

    /** Returns {@code true} when this graph executes one or more intermediate offscreen FBO passes. */
    public boolean isMultiPass() {
        return passes.size() > 1;
    }

    /** Returns {@code true} when any pass samples {@link PassInputSource.PreviousFrameOutput}. */
    public boolean usesTemporalHistory() {
        for (ShaderPassSpec pass : passes) {
            for (PassInputBinding binding : pass.inputs()) {
                if (binding.source() instanceof PassInputSource.PreviousFrameOutput) {
                    return true;
                }
            }
        }
        return false;
    }
}
