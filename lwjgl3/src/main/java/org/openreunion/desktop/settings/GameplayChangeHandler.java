package org.openreunion.desktop.settings;

/** Callback invoked when the user changes a setting inside the {@code F12} Settings {@code Gameplay} tab. */
@FunctionalInterface
public interface GameplayChangeHandler {
    void onChange(GameplayChange change);
}
