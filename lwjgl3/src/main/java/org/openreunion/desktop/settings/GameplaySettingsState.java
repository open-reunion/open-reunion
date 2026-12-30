package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.preferences.ApplicationPreferences;

/** Immutable snapshot of user-local preferences rendered on the {@code F12} Settings {@code Gameplay} tab. */
public record GameplaySettingsState(boolean playIntroOnLaunch, boolean classicHeroTransition) {
    public static final GameplaySettingsState DEFAULTS = new GameplaySettingsState(false, false);

    /** Builds overlay state matching the display values of {@code preferences}. */
    public static GameplaySettingsState from(ApplicationPreferences preferences) {
        Objects.requireNonNull(preferences, "preferences");
        return new GameplaySettingsState(
                preferences.isPlayIntroOnLaunchEnabled(), preferences.isClassicHeroTransitionEnabled());
    }

    public GameplaySettingsState withPlayIntroOnLaunch(boolean enabled) {
        return new GameplaySettingsState(enabled, classicHeroTransition);
    }

    public GameplaySettingsState withClassicHeroTransition(boolean enabled) {
        return new GameplaySettingsState(playIntroOnLaunch, enabled);
    }
}
