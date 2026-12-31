package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.GameplayPreferences;

/** Immutable snapshot of user-local preferences rendered on the {@code F12} Settings {@code Gameplay} tab. */
public record GameplaySettingsState(
        boolean playIntroOnLaunch,
        boolean classicHeroTransition,
        boolean toolbarInterlace,
        boolean toolbarPageScroll,
        boolean screenFades) {
    public static final GameplaySettingsState DEFAULTS = new GameplaySettingsState(
            false,
            false,
            GameplayPreferences.DEFAULT_CLASSIC_TOOLBAR_INTERLACE,
            GameplayPreferences.DEFAULT_CLASSIC_TOOLBAR_PAGE_SCROLL,
            GameplayPreferences.DEFAULT_CLASSIC_SCREEN_FADES);

    /** Builds overlay state matching the display values of {@code preferences}. */
    public static GameplaySettingsState from(ApplicationPreferences preferences) {
        Objects.requireNonNull(preferences, "preferences");
        return new GameplaySettingsState(
                preferences.isPlayIntroOnLaunchEnabled(),
                preferences.isClassicHeroTransitionEnabled(),
                preferences.isClassicToolbarInterlaceEnabled(),
                preferences.isClassicToolbarPageScrollEnabled(),
                preferences.isClassicScreenFadesEnabled());
    }

    public GameplaySettingsState withPlayIntroOnLaunch(boolean enabled) {
        return new GameplaySettingsState(
                enabled, classicHeroTransition, toolbarInterlace, toolbarPageScroll, screenFades);
    }

    public GameplaySettingsState withClassicHeroTransition(boolean enabled) {
        return new GameplaySettingsState(playIntroOnLaunch, enabled, toolbarInterlace, toolbarPageScroll, screenFades);
    }

    public GameplaySettingsState withToolbarInterlace(boolean enabled) {
        return new GameplaySettingsState(
                playIntroOnLaunch, classicHeroTransition, enabled, toolbarPageScroll, screenFades);
    }

    public GameplaySettingsState withToolbarPageScroll(boolean enabled) {
        return new GameplaySettingsState(
                playIntroOnLaunch, classicHeroTransition, toolbarInterlace, enabled, screenFades);
    }

    public GameplaySettingsState withScreenFades(boolean enabled) {
        return new GameplaySettingsState(
                playIntroOnLaunch, classicHeroTransition, toolbarInterlace, toolbarPageScroll, enabled);
    }
}
