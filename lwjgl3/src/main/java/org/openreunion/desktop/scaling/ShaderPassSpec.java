package org.openreunion.desktop.scaling;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Immutable specification of one GLSL fragment pass inside a {@link ShaderPassGraph}. */
public record ShaderPassSpec(
        String passName, FboTargetSpec target, List<PassInputBinding> inputs, String fragmentShaderSource) {
    /** Maximum guaranteed simultaneous sampler units under GLES 2.0 / GL20. */
    public static final int MAX_TEXTURE_UNITS = 8;

    /** Validates pass metadata, unique sampler bindings, texture unit limit, and shader source. */
    public ShaderPassSpec {
        Objects.requireNonNull(passName, "passName");
        if (passName.isBlank()) {
            throw new IllegalArgumentException("passName must not be blank");
        }
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(inputs, "inputs");
        inputs = List.copyOf(inputs);
        if (inputs.isEmpty()) {
            throw new IllegalArgumentException("inputs must not be empty for pass '" + passName + "'");
        }
        if (inputs.size() > MAX_TEXTURE_UNITS) {
            throw new IllegalArgumentException(
                    "Pass '" + passName + "' exceeds max texture units (" + MAX_TEXTURE_UNITS + "): " + inputs.size());
        }
        var seenUniforms = new HashSet<String>(inputs.size());
        var sourceFilters = new HashMap<PassInputSource, TextureFilterKind>(inputs.size());
        for (PassInputBinding binding : inputs) {
            Objects.requireNonNull(binding, "input binding");
            if (!seenUniforms.add(binding.uniformName())) {
                throw new IllegalArgumentException(
                        "Duplicate sampler uniform '" + binding.uniformName() + "' in pass '" + passName + "'");
            }
            TextureFilterKind priorFilter = sourceFilters.putIfAbsent(binding.source(), binding.filter());
            if (priorFilter != null && priorFilter != binding.filter()) {
                throw new IllegalArgumentException("Source " + binding.source() + " in pass '" + passName
                        + "' binds conflicting filters " + priorFilter + " and " + binding.filter());
            }
        }
        Objects.requireNonNull(fragmentShaderSource, "fragmentShaderSource");
        if (fragmentShaderSource.isBlank()) {
            throw new IllegalArgumentException("fragmentShaderSource must not be blank for pass '" + passName + "'");
        }
    }
}
