package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/** User-local toggle settings exposed inside the {@code F12} Settings {@code Gameplay} tab. */
public enum GameplaySetting {
    CLASSIC_HERO_TRANSITION(
            TextKey.GAMEPLAY_CLASSIC_HERO_TRANSITION_NAME, TextKey.GAMEPLAY_CLASSIC_HERO_TRANSITION_DESC),
    PLAY_INTRO_ON_LAUNCH(TextKey.GAMEPLAY_PLAY_INTRO_ON_LAUNCH_NAME, TextKey.GAMEPLAY_PLAY_INTRO_ON_LAUNCH_DESC);

    private final TextKey displayNameKey;
    private final TextKey descriptionKey;

    GameplaySetting(TextKey displayNameKey, TextKey descriptionKey) {
        this.displayNameKey = Objects.requireNonNull(displayNameKey, "displayNameKey");
        this.descriptionKey = Objects.requireNonNull(descriptionKey, "descriptionKey");
    }

    /** Returns the localised label resolved from {@code textCatalogue}. */
    public String displayName(TextCatalogue textCatalogue) {
        return Objects.requireNonNull(textCatalogue, "textCatalogue").get(displayNameKey);
    }

    /** Returns the localised summary description resolved from {@code textCatalogue}. */
    public String description(TextCatalogue textCatalogue) {
        return Objects.requireNonNull(textCatalogue, "textCatalogue").get(descriptionKey);
    }
}
