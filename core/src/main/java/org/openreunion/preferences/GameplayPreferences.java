package org.openreunion.preferences;

/**
 * User-local gameplay presentation preferences stored outside campaign state.
 *
 * <p>Fresh profiles auto-play the opening intro and classic hero transition once, flipping off once started. Manually
 * enabling either toggle in the {@code F12} Gameplay {@code General} sub-tab persists it until explicitly turned off
 * again. The {@code UI} sub-tab transition toggles default to {@code true} and apply live.
 */
public record GameplayPreferences(
        boolean playIntroOnLaunch,
        boolean classicHeroTransition,
        boolean classicHeroTransitionSeen,
        boolean classicToolbarInterlace,
        boolean classicToolbarPageScroll,
        boolean classicScreenFades) {

    public static final boolean DEFAULT_CLASSIC_TOOLBAR_INTERLACE = true;
    public static final boolean DEFAULT_CLASSIC_TOOLBAR_PAGE_SCROLL = true;
    public static final boolean DEFAULT_CLASSIC_SCREEN_FADES = true;
    public static final GameplayPreferences DEFAULTS = new GameplayPreferences(
            false,
            false,
            false,
            DEFAULT_CLASSIC_TOOLBAR_INTERLACE,
            DEFAULT_CLASSIC_TOOLBAR_PAGE_SCROLL,
            DEFAULT_CLASSIC_SCREEN_FADES);

    /** Returns a copy with updated {@link #playIntroOnLaunch()}. */
    public GameplayPreferences withPlayIntroOnLaunch(boolean enabled) {
        return new GameplayPreferences(
                enabled,
                classicHeroTransition,
                classicHeroTransitionSeen,
                classicToolbarInterlace,
                classicToolbarPageScroll,
                classicScreenFades);
    }

    /** Returns a copy with updated {@link #classicHeroTransition()}. */
    public GameplayPreferences withClassicHeroTransition(boolean enabled) {
        return new GameplayPreferences(
                playIntroOnLaunch,
                enabled,
                classicHeroTransitionSeen,
                classicToolbarInterlace,
                classicToolbarPageScroll,
                classicScreenFades);
    }

    /** Returns a copy with updated {@link #classicHeroTransitionSeen()}. */
    public GameplayPreferences withClassicHeroTransitionSeen(boolean seen) {
        return new GameplayPreferences(
                playIntroOnLaunch,
                classicHeroTransition,
                seen,
                classicToolbarInterlace,
                classicToolbarPageScroll,
                classicScreenFades);
    }

    /** Returns a copy with updated {@link #classicToolbarInterlace()}. */
    public GameplayPreferences withClassicToolbarInterlace(boolean enabled) {
        return new GameplayPreferences(
                playIntroOnLaunch,
                classicHeroTransition,
                classicHeroTransitionSeen,
                enabled,
                classicToolbarPageScroll,
                classicScreenFades);
    }

    /** Returns a copy with updated {@link #classicToolbarPageScroll()}. */
    public GameplayPreferences withClassicToolbarPageScroll(boolean enabled) {
        return new GameplayPreferences(
                playIntroOnLaunch,
                classicHeroTransition,
                classicHeroTransitionSeen,
                classicToolbarInterlace,
                enabled,
                classicScreenFades);
    }

    /** Returns a copy with updated {@link #classicScreenFades()}. */
    public GameplayPreferences withClassicScreenFades(boolean enabled) {
        return new GameplayPreferences(
                playIntroOnLaunch,
                classicHeroTransition,
                classicHeroTransitionSeen,
                classicToolbarInterlace,
                classicToolbarPageScroll,
                enabled);
    }
}
