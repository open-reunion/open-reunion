package org.openreunion.desktop.settings;

import org.openreunion.preferences.ScalingMode;

/** Callback invoked immediately when the user switches graphics scaling filters in real time. */
@FunctionalInterface
public interface ScalingSelectionHandler {
    void onSelect(ScalingMode mode);
}
