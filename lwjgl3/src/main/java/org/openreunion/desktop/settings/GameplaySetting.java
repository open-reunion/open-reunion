package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/** User-local settings exposed inside the {@code F12} Settings {@code Gameplay} tab. */
public enum GameplaySetting {
    CLASSIC_HERO_TRANSITION(
            TextKey.GAMEPLAY_CLASSIC_HERO_TRANSITION_NAME, TextKey.GAMEPLAY_CLASSIC_HERO_TRANSITION_DESC),
    PLAY_INTRO_ON_LAUNCH(TextKey.GAMEPLAY_PLAY_INTRO_ON_LAUNCH_NAME, TextKey.GAMEPLAY_PLAY_INTRO_ON_LAUNCH_DESC),
    MUTE_AUDIO(TextKey.GAMEPLAY_MUTE_AUDIO_NAME, TextKey.GAMEPLAY_MUTE_AUDIO_DESC),
    MUSIC_VOLUME(TextKey.GAMEPLAY_MUSIC_VOLUME_NAME, TextKey.GAMEPLAY_MUSIC_VOLUME_DESC),
    EFFECTS_VOLUME(TextKey.GAMEPLAY_EFFECTS_VOLUME_NAME, TextKey.GAMEPLAY_EFFECTS_VOLUME_DESC),
    MUSIC_FORMAT(TextKey.GAMEPLAY_MUSIC_FORMAT_NAME, TextKey.GAMEPLAY_MUSIC_FORMAT_DESC),
    MUSIC_DSP(TextKey.GAMEPLAY_MUSIC_DSP_NAME, TextKey.GAMEPLAY_MUSIC_DSP_DESC);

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
