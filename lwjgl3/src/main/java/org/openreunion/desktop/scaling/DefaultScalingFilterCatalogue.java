package org.openreunion.desktop.scaling;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.desktop.scaling.experimental.CrtHalationFilter;
import org.openreunion.desktop.scaling.experimental.ScaleFxFilter;
import org.openreunion.desktop.scaling.experimental.SuperXbrFilter;
import org.openreunion.desktop.scaling.highend.CrtApertureGrilleFilter;
import org.openreunion.desktop.scaling.highend.CrtShadowMaskFilter;
import org.openreunion.desktop.scaling.highend.DeDitherPixelArtFilter;
import org.openreunion.desktop.scaling.highend.FsrEasuFilter;
import org.openreunion.desktop.scaling.highend.JincAntiRingingFilter;
import org.openreunion.desktop.scaling.highend.XbrLevel3Filter;
import org.openreunion.desktop.scaling.regular.BicubicFilter;
import org.openreunion.desktop.scaling.regular.BilinearFilter;
import org.openreunion.desktop.scaling.regular.IntegerNearestFilter;
import org.openreunion.desktop.scaling.regular.NearestFilter;
import org.openreunion.desktop.scaling.regular.PixelArtFilter;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/**
 * Composes all implemented Regular, High-End, and Experimental GPU scaling descriptors alongside planned multi-pass
 * filter placeholders displayed in the Settings overlay.
 */
public final class DefaultScalingFilterCatalogue implements ScalingFilterCatalogue {
    private static final List<PlannedFilterDescriptor> PLANNED_EXPERIMENTAL = List.of(
            new PlannedFilterDescriptor(
                    "crt-royale",
                    ScalingCategory.EXPERIMENTAL,
                    TextKey.SCALING_FILTER_CRT_ROYALE_NAME,
                    TextKey.SCALING_FILTER_CRT_ROYALE_DESC),
            new PlannedFilterDescriptor(
                    "temporal-crt",
                    ScalingCategory.EXPERIMENTAL,
                    TextKey.SCALING_FILTER_TEMPORAL_CRT_NAME,
                    TextKey.SCALING_FILTER_TEMPORAL_CRT_DESC),
            new PlannedFilterDescriptor(
                    "lanczos3",
                    ScalingCategory.EXPERIMENTAL,
                    TextKey.SCALING_FILTER_LANCZOS3_NAME,
                    TextKey.SCALING_FILTER_LANCZOS3_DESC),
            new PlannedFilterDescriptor(
                    "xbrz-omniscale",
                    ScalingCategory.EXPERIMENTAL,
                    TextKey.SCALING_FILTER_XBRZ_OMNISCALE_NAME,
                    TextKey.SCALING_FILTER_XBRZ_OMNISCALE_DESC),
            new PlannedFilterDescriptor(
                    "mdapt-dedither",
                    ScalingCategory.EXPERIMENTAL,
                    TextKey.SCALING_FILTER_MDAPT_DEDITHER_NAME,
                    TextKey.SCALING_FILTER_MDAPT_DEDITHER_DESC));

    private final Map<ScalingMode, ScalingFilterDescriptor> byMode;
    private final Map<ScalingCategory, List<ScalingFilterDescriptor>> byCategory;
    private final Map<ScalingCategory, List<PlannedFilterDescriptor>> plannedByCategory;

    /** Creates the default scaling catalogue with 5 Regular, 6 High-End, and 3 Experimental filters plus 5 planned. */
    public DefaultScalingFilterCatalogue() {
        this(
                List.of(
                        new NearestFilter(),
                        new PixelArtFilter(),
                        new IntegerNearestFilter(),
                        new BilinearFilter(),
                        new BicubicFilter(),
                        new JincAntiRingingFilter(),
                        new FsrEasuFilter(),
                        new DeDitherPixelArtFilter(),
                        new CrtApertureGrilleFilter(),
                        new CrtShadowMaskFilter(),
                        new XbrLevel3Filter(),
                        new SuperXbrFilter(),
                        new CrtHalationFilter(),
                        new ScaleFxFilter()),
                PLANNED_EXPERIMENTAL);
    }

    DefaultScalingFilterCatalogue(
            List<ScalingFilterDescriptor> descriptors, List<PlannedFilterDescriptor> plannedDescriptors) {
        Objects.requireNonNull(descriptors, "descriptors");
        Objects.requireNonNull(plannedDescriptors, "plannedDescriptors");
        var modeBuilder = UnmodifiableEnumMap.<ScalingMode, ScalingFilterDescriptor>builder(ScalingMode.class);
        var categoryBuilders = new EnumMap<ScalingCategory, List<ScalingFilterDescriptor>>(ScalingCategory.class);
        var plannedBuilders = new EnumMap<ScalingCategory, List<PlannedFilterDescriptor>>(ScalingCategory.class);
        for (ScalingCategory cat : ScalingCategory.values()) {
            categoryBuilders.put(cat, new ArrayList<>());
            plannedBuilders.put(cat, new ArrayList<>());
        }
        for (ScalingFilterDescriptor descriptor : descriptors) {
            Objects.requireNonNull(descriptor, "descriptor");
            if (modeBuilder.containsKey(descriptor.mode())) {
                throw new IllegalArgumentException("Duplicate scaling descriptor for mode " + descriptor.mode());
            }
            modeBuilder.put(descriptor.mode(), descriptor);
            categoryBuilders.get(descriptor.category()).add(descriptor);
        }
        var liveIds = new HashSet<String>(ScalingMode.values().length);
        for (ScalingMode mode : ScalingMode.values()) {
            if (!modeBuilder.containsKey(mode)) {
                throw new IllegalStateException("Missing scaling descriptor for mode " + mode);
            }
            liveIds.add(mode.stableId());
        }
        var plannedIds = new HashSet<String>(plannedDescriptors.size());
        for (PlannedFilterDescriptor planned : plannedDescriptors) {
            Objects.requireNonNull(planned, "planned");
            if (liveIds.contains(planned.id())) {
                throw new IllegalArgumentException(
                        "Planned filter id '" + planned.id() + "' collides with an implemented ScalingMode");
            }
            if (!plannedIds.add(planned.id())) {
                throw new IllegalArgumentException("Duplicate planned filter id '" + planned.id() + "'");
            }
            plannedBuilders.get(planned.category()).add(planned);
        }
        var frozenCategories =
                UnmodifiableEnumMap.<ScalingCategory, List<ScalingFilterDescriptor>>builder(ScalingCategory.class);
        for (var entry : categoryBuilders.entrySet()) {
            frozenCategories.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        var frozenPlanned =
                UnmodifiableEnumMap.<ScalingCategory, List<PlannedFilterDescriptor>>builder(ScalingCategory.class);
        for (var entry : plannedBuilders.entrySet()) {
            frozenPlanned.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.byMode = modeBuilder.build();
        this.byCategory = frozenCategories.build();
        this.plannedByCategory = frozenPlanned.build();
    }

    @Override
    public ScalingFilterDescriptor descriptorFor(ScalingMode mode) {
        Objects.requireNonNull(mode, "mode");
        ScalingFilterDescriptor descriptor = byMode.get(mode);
        if (descriptor == null) {
            throw new IllegalArgumentException("No scaling descriptor registered for mode " + mode);
        }
        return descriptor;
    }

    @Override
    public List<ScalingFilterDescriptor> byCategory(ScalingCategory category) {
        Objects.requireNonNull(category, "category");
        return byCategory.getOrDefault(category, List.of());
    }

    @Override
    public List<PlannedFilterDescriptor> plannedByCategory(ScalingCategory category) {
        Objects.requireNonNull(category, "category");
        return plannedByCategory.getOrDefault(category, List.of());
    }
}
