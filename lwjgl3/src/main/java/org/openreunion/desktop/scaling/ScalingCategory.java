package org.openreunion.desktop.scaling;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/** Presentation tier grouping for graphics scaling filters inside the Settings overlay. */
public enum ScalingCategory {
    REGULAR(TextKey.SCALING_CATEGORY_REGULAR),
    HIGH_END(TextKey.SCALING_CATEGORY_HIGH_END),
    EXPERIMENTAL(TextKey.SCALING_CATEGORY_EXPERIMENTAL);

    private final TextKey labelKey;

    ScalingCategory(TextKey labelKey) {
        this.labelKey = Objects.requireNonNull(labelKey, "labelKey");
    }

    /** Returns the user-visible horizontal sub-tab label resolved from {@code textCatalogue}. */
    public String label(TextCatalogue textCatalogue) {
        return Objects.requireNonNull(textCatalogue, "textCatalogue").get(labelKey);
    }
}
