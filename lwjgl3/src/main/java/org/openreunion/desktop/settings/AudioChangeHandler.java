package org.openreunion.desktop.settings;

/** Callback invoked when the user changes a setting inside the {@code F12} Settings {@code Audio} tab. */
@FunctionalInterface
public interface AudioChangeHandler {
    void onChange(AudioChange change);
}
