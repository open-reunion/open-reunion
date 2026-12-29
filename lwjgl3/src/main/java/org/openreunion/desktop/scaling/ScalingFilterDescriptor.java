package org.openreunion.desktop.scaling;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/** Self-contained metadata, viewport policy, texture filter, and GLSL program source for one scaling filter. */
public interface ScalingFilterDescriptor {
    ScalingMode mode();

    ScalingCategory category();

    /** Returns the localised catalogue key for this filter's display name. */
    TextKey displayNameKey();

    /** Returns the localised catalogue key for this filter's description. */
    TextKey descriptionKey();

    /** Returns the localised display name resolved from {@code textCatalogue}. */
    default String displayName(TextCatalogue textCatalogue) {
        return Objects.requireNonNull(textCatalogue, "textCatalogue").get(displayNameKey());
    }

    /** Returns the localised description resolved from {@code textCatalogue}. */
    default String description(TextCatalogue textCatalogue) {
        return Objects.requireNonNull(textCatalogue, "textCatalogue").get(descriptionKey());
    }

    /** Returns the fallback display name identifier when no catalogue is supplied. */
    default String displayName() {
        return displayNameKey().id();
    }

    /** Returns the fallback description identifier when no catalogue is supplied. */
    default String description() {
        return descriptionKey().id();
    }

    TextureFilterKind textureFilter();

    ViewportSizingPolicy viewportPolicy();

    String fragmentShaderSource();

    /** Returns the validated pass DAG for this filter (defaults to a single-pass viewport shader). */
    default ShaderPassGraph passGraph() {
        return ShaderPassGraph.singlePass(textureFilter(), fragmentShaderSource());
    }
}
