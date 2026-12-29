package org.openreunion.desktop.scaling;

import java.util.List;
import org.openreunion.preferences.ScalingMode;

/** Registry resolving scaling filter descriptors by mode and presentation category. */
public interface ScalingFilterCatalogue {
    /** Returns the descriptor registered for {@code mode}. */
    ScalingFilterDescriptor descriptorFor(ScalingMode mode);

    /** Returns an immutable ordered list of descriptors belonging to {@code category}. */
    List<ScalingFilterDescriptor> byCategory(ScalingCategory category);

    /** Returns planned (unimplemented) filter placeholders belonging to {@code category} in display order. */
    default List<PlannedFilterDescriptor> plannedByCategory(ScalingCategory category) {
        return List.of();
    }
}
