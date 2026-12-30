package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.GameplayPreferences;

/** Immutable snapshot of user-local preferences rendered on the {@code F12} Settings {@code Gameplay} tab. */
public record GameplaySettingsState(
        boolean playIntroOnLaunch, boolean classicHeroTransition, boolean classicScreenTransitions) {
    public static final GameplaySettingsState DEFAULTS =
            new GameplaySettingsState(false, false, GameplayPreferences.DEFAULT_CLASSIC_SCREEN_TRANSITIONS);

    /** Builds overlay state matching the display values of {@code preferences}. */
    public static GameplaySettingsState from(ApplicationPreferences preferences) {
        Objects.requireNonNull(preferences, "preferences");
        return new GameplaySettingsState(
                preferences.isPlayIntroOnLaunchEnabled(),
                preferences.isClassicHeroTransitionEnabled(),
                preferences.isClassicScreenTransitionsEnabled());
    }

    public GameplaySettingsState withPlayIntroOnLaunch(boolean enabled) {
        return new GameplaySettingsState(enabled, classicHeroTransition, classicScreenTransitions);
    }

    public GameplaySettingsState withClassicHeroTransition(boolean enabled) {
        return new GameplaySettingsState(playIntroOnLaunch, enabled, classicScreenTransitions);
    }

    public GameplaySettingsState withClassicScreenTransitions(boolean enabled) {
        return new GameplaySettingsState(playIntroOnLaunch, classicHeroTransition, enabled);
    }
}
