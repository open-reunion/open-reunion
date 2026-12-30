package org.openreunion.desktop.settings;

/** Callback invoked when the user toggles an option inside the {@code F12} Settings {@code Gameplay} tab. */
@FunctionalInterface
public interface GameplayToggleHandler {
    void onToggle(GameplaySetting setting, boolean enabled);
}
