package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/** Top-level horizontal tabs available inside the desktop Settings overlay. */
public enum SettingsTab {
    GAMEPLAY(TextKey.SETTINGS_TAB_GAMEPLAY),
    GRAPHICS(TextKey.SETTINGS_TAB_GRAPHICS),
    AUDIO(TextKey.SETTINGS_TAB_AUDIO),
    LANGUAGE(TextKey.SETTINGS_TAB_LANGUAGE);

    private final TextKey labelKey;

    SettingsTab(TextKey labelKey) {
        this.labelKey = Objects.requireNonNull(labelKey, "labelKey");
    }

    /** Returns the user-visible horizontal tab label resolved from {@code textCatalogue}. */
    public String label(TextCatalogue textCatalogue) {
        return Objects.requireNonNull(textCatalogue, "textCatalogue").get(labelKey);
    }
}
