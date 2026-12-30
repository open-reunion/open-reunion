package org.openreunion.preferences;

/**
 * User-local gameplay presentation preferences stored outside campaign state.
 *
 * <p>Fresh profiles auto-play the opening intro and classic hero transition once, flipping off once started. Manually
 * enabling either toggle in the {@code F12} Gameplay tab persists it until explicitly turned off again.
 */
public record GameplayPreferences(
        boolean playIntroOnLaunch, boolean classicHeroTransition, boolean classicHeroTransitionSeen) {

    public static final GameplayPreferences DEFAULTS = new GameplayPreferences(false, false, false);

    /** Returns a copy with updated {@link #playIntroOnLaunch()}. */
    public GameplayPreferences withPlayIntroOnLaunch(boolean enabled) {
        return new GameplayPreferences(enabled, classicHeroTransition, classicHeroTransitionSeen);
    }

    /** Returns a copy with updated {@link #classicHeroTransition()}. */
    public GameplayPreferences withClassicHeroTransition(boolean enabled) {
        return new GameplayPreferences(playIntroOnLaunch, enabled, classicHeroTransitionSeen);
    }

    /** Returns a copy with updated {@link #classicHeroTransitionSeen()}. */
    public GameplayPreferences withClassicHeroTransitionSeen(boolean seen) {
        return new GameplayPreferences(playIntroOnLaunch, classicHeroTransition, seen);
    }
}
