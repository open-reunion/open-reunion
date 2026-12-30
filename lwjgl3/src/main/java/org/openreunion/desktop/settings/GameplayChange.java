package org.openreunion.desktop.settings;

import java.util.Objects;

/** Typed mutation event emitted by the {@code F12} Settings {@code Gameplay} tab. */
public record GameplayChange(GameplaySetting setting, boolean enabled) {
    public GameplayChange {
        Objects.requireNonNull(setting, "setting");
    }
}
