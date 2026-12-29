package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.i18n.TextCatalogue;

/** Radio row item displayed under the Graphics settings tab. */
public sealed interface GraphicsFilterOption
        permits GraphicsFilterOption.Implemented, GraphicsFilterOption.ExperimentalPlaceholder {

    String displayName();

    String description();

    /** Returns the localised display name resolved from {@code textCatalogue}. */
    default String displayName(TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        return displayName();
    }

    /** Returns the localised description resolved from {@code textCatalogue}. */
    default String description(TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        return description();
    }

    default boolean selectable() {
        return this instanceof Implemented;
    }

    /** Active single-pass GPU filter option backed by a live {@link ScalingFilterDescriptor}. */
    record Implemented(ScalingFilterDescriptor descriptor) implements GraphicsFilterOption {
        public Implemented {
            Objects.requireNonNull(descriptor, "descriptor");
        }

        @Override
        public String displayName() {
            return descriptor.displayName();
        }

        @Override
        public String description() {
            return descriptor.description();
        }

        @Override
        public String displayName(TextCatalogue textCatalogue) {
            return descriptor.displayName(textCatalogue);
        }

        @Override
        public String description(TextCatalogue textCatalogue) {
            return descriptor.description(textCatalogue);
        }
    }

    /** Deferred multi-pass FBO placeholder shown greyed-out on the Experimental sub-tab. */
    record ExperimentalPlaceholder(String displayName, String description) implements GraphicsFilterOption {
        public ExperimentalPlaceholder {
            Objects.requireNonNull(displayName, "displayName");
            Objects.requireNonNull(description, "description");
        }
    }
}
