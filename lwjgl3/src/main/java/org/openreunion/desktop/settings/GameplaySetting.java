package org.openreunion.desktop.settings;

import java.util.List;
import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/** User-local settings exposed inside the {@code F12} Settings {@code Gameplay} tab. */
public enum GameplaySetting {
    PLAY_INTRO_ON_LAUNCH(
            GameplaySubTab.GENERAL,
            TextKey.GAMEPLAY_PLAY_INTRO_ON_LAUNCH_NAME,
            TextKey.GAMEPLAY_PLAY_INTRO_ON_LAUNCH_DESC),
    CLASSIC_HERO_TRANSITION(
            GameplaySubTab.GENERAL,
            TextKey.GAMEPLAY_CLASSIC_HERO_TRANSITION_NAME,
            TextKey.GAMEPLAY_CLASSIC_HERO_TRANSITION_DESC),
    TOOLBAR_INTERLACE(
            GameplaySubTab.UI, TextKey.GAMEPLAY_TOOLBAR_INTERLACE_NAME, TextKey.GAMEPLAY_TOOLBAR_INTERLACE_DESC),
    TOOLBAR_PAGE_SCROLL(
            GameplaySubTab.UI, TextKey.GAMEPLAY_TOOLBAR_PAGE_SCROLL_NAME, TextKey.GAMEPLAY_TOOLBAR_PAGE_SCROLL_DESC),
    SCREEN_FADES(GameplaySubTab.UI, TextKey.GAMEPLAY_SCREEN_FADES_NAME, TextKey.GAMEPLAY_SCREEN_FADES_DESC);

    private static final List<GameplaySetting> GENERAL_SETTINGS =
            List.of(PLAY_INTRO_ON_LAUNCH, CLASSIC_HERO_TRANSITION);
    private static final List<GameplaySetting> UI_SETTINGS =
            List.of(TOOLBAR_INTERLACE, TOOLBAR_PAGE_SCROLL, SCREEN_FADES);

    private final GameplaySubTab subTab;
    private final TextKey displayNameKey;
    private final TextKey descriptionKey;

    GameplaySetting(GameplaySubTab subTab, TextKey displayNameKey, TextKey descriptionKey) {
        this.subTab = Objects.requireNonNull(subTab, "subTab");
        this.displayNameKey = Objects.requireNonNull(displayNameKey, "displayNameKey");
        this.descriptionKey = Objects.requireNonNull(descriptionKey, "descriptionKey");
    }

    /** Returns the {@code Gameplay} sub-tab that owns this setting. */
    public GameplaySubTab subTab() {
        return subTab;
    }

    /** Returns the ordered settings displayed under {@code subTab}. */
    public static List<GameplaySetting> forSubTab(GameplaySubTab subTab) {
        Objects.requireNonNull(subTab, "subTab");
        return switch (subTab) {
            case GENERAL -> GENERAL_SETTINGS;
            case UI -> UI_SETTINGS;
        };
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
