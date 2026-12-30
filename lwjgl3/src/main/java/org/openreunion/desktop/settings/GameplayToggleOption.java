package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;

/** Snapshot row pairing one {@link GameplaySetting} with its current checkbox state. */
public record GameplayToggleOption(GameplaySetting setting, boolean enabled) {
    public GameplayToggleOption {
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
