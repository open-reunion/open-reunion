package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;

/** Snapshot row model for a boolean toggle inside the {@code F12} Settings {@code Gameplay} tab. */
public record GameplayOption(GameplaySetting setting, boolean enabled) {
    public GameplayOption {
        Objects.requireNonNull(setting, "setting");
    }

    /** Returns the localised label resolved from {@code textCatalogue}. */
    public String displayName(TextCatalogue textCatalogue) {
        return setting.displayName(textCatalogue);
    }

    /** Returns the localised description resolved from {@code textCatalogue}. */
    public String description(TextCatalogue textCatalogue) {
        return setting.description(textCatalogue);
    }
}
