package org.openreunion.desktop.scaling.regular;

import org.openreunion.desktop.scaling.IntegerViewportPolicy;
import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.scaling.TextureFilterKind;
import org.openreunion.desktop.scaling.ViewportSizingPolicy;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ScalingMode;

/** Strict whole-pixel nearest-neighbour scaling with centred margins and DPI-synced pointer mapping. */
public final class IntegerNearestFilter implements ScalingFilterDescriptor {

    @Override
    public ScalingMode mode() {
        return ScalingMode.INTEGER;
    }

    @Override
    public ScalingCategory category() {
        return ScalingCategory.REGULAR;
    }

    @Override
    public TextKey displayNameKey() {
        return TextKey.SCALING_FILTER_INTEGER_NEAREST_NAME;
    }

    @Override
    public TextKey descriptionKey() {
        return TextKey.SCALING_FILTER_INTEGER_NEAREST_DESC;
    }

    @Override
    public TextureFilterKind textureFilter() {
        return TextureFilterKind.NEAREST;
    }

    @Override
    public ViewportSizingPolicy viewportPolicy() {
        return IntegerViewportPolicy.INSTANCE;
    }

    @Override
    public String fragmentShaderSource() {
        return NearestFilter.FRAGMENT_SHADER;
    }
}
