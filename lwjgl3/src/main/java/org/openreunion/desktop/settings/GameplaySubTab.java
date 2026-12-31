package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/** Sub-tabs inside the {@code F12} Settings {@code Gameplay} tab separating startup options from live UI toggles. */
public enum GameplaySubTab {
    GENERAL(TextKey.SETTINGS_GAMEPLAY_SUBTAB_GENERAL),
    UI(TextKey.SETTINGS_GAMEPLAY_SUBTAB_UI);

    private final TextKey labelKey;

    GameplaySubTab(TextKey labelKey) {
        this.labelKey = Objects.requireNonNull(labelKey, "labelKey");
    }

    /** Returns the localised sub-tab label resolved from {@code textCatalogue}. */
    public String label(TextCatalogue textCatalogue) {
        return Objects.requireNonNull(textCatalogue, "textCatalogue").get(labelKey);
    }
}
