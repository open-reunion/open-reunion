package org.openreunion.preferences;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable user-local application preferences stored outside campaign state.
 *
 * <p>Stores the remembered media directory, window/audio/language preferences, and the default pre-New-Game Improvement
 * toggle state. Accepted campaigns snapshot their own immutable {@link ImprovementSelections} independently of later
 * preference edits.
 */
public record ApplicationPreferences(
        MediaDirectoryPreference mediaDirectory,
        WindowPreferences window,
        AudioPreferences audio,
        String language,
        ImprovementSelections defaultImprovements,
        boolean introSeen,
        GameplayPreferences gameplay) {

    public static final String DEFAULT_LANGUAGE = "en";
    public static final boolean DEFAULT_INTRO_SEEN = false;

    public ApplicationPreferences {
        Objects.requireNonNull(mediaDirectory, "mediaDirectory");
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(audio, "audio");
        Objects.requireNonNull(language, "language");
        if (language.isBlank()) {
            throw new IllegalArgumentException("language cannot be blank");
        }
        Objects.requireNonNull(defaultImprovements, "defaultImprovements");
        Objects.requireNonNull(gameplay, "gameplay");
    }

    /** Creates preferences using {@link GameplayPreferences#DEFAULTS}. */
    public ApplicationPreferences(
            MediaDirectoryPreference mediaDirectory,
            WindowPreferences window,
            AudioPreferences audio,
            String language,
            ImprovementSelections defaultImprovements,
            boolean introSeen) {
        this(mediaDirectory, window, audio, language, defaultImprovements, introSeen, GameplayPreferences.DEFAULTS);
    }

    /**
     * Returns clean default preferences with no remembered media directory, all Improvements enabled, intro unseen, and
     * default gameplay preferences.
     */
    public static ApplicationPreferences defaults() {
        return new ApplicationPreferences(
                new MediaDirectoryPreference.Unset(),
                WindowPreferences.DEFAULTS,
                AudioPreferences.DEFAULTS,
                DEFAULT_LANGUAGE,
                ImprovementSelections.allOn(),
                DEFAULT_INTRO_SEEN,
                GameplayPreferences.DEFAULTS);
    }

    /** Returns a copy remembering {@code directory} as the preferred original media root. */
    public ApplicationPreferences withMediaDirectory(Path directory) {
        return new ApplicationPreferences(
                new MediaDirectoryPreference.Remembered(Objects.requireNonNull(directory, "directory")),
                window,
                audio,
                language,
                defaultImprovements,
                introSeen,
                gameplay);
    }

    /** Returns a copy with updated {@link #defaultImprovements()}. */
    public ApplicationPreferences withDefaultImprovements(ImprovementSelections selections) {
        return new ApplicationPreferences(
                mediaDirectory,
                window,
                audio,
                language,
                Objects.requireNonNull(selections, "selections"),
                introSeen,
                gameplay);
    }

    /** Returns a copy with updated audio settings. */
    public ApplicationPreferences withAudio(AudioPreferences audioPreferences) {
        return new ApplicationPreferences(
                mediaDirectory,
                window,
                Objects.requireNonNull(audioPreferences, "audioPreferences"),
                language,
                defaultImprovements,
                introSeen,
                gameplay);
    }

    /** Returns a copy with updated window settings. */
    public ApplicationPreferences withWindow(WindowPreferences windowPreferences) {
        return new ApplicationPreferences(
                mediaDirectory,
                Objects.requireNonNull(windowPreferences, "windowPreferences"),
                audio,
                language,
                defaultImprovements,
                introSeen,
                gameplay);
    }

    /** Returns a copy with updated {@link #language()} tag. */
    public ApplicationPreferences withLanguage(String updatedLanguage) {
        return new ApplicationPreferences(
                mediaDirectory, window, audio, updatedLanguage, defaultImprovements, introSeen, gameplay);
    }

    /** Returns a copy with updated {@link #introSeen()} state. */
    public ApplicationPreferences withIntroSeen(boolean introSeen) {
        return new ApplicationPreferences(
                mediaDirectory, window, audio, language, defaultImprovements, introSeen, gameplay);
    }

    /** Returns a copy with updated {@link #gameplay()} preferences. */
    public ApplicationPreferences withGameplay(GameplayPreferences gameplayPreferences) {
        return new ApplicationPreferences(
                mediaDirectory,
                window,
                audio,
                language,
                defaultImprovements,
                introSeen,
                Objects.requireNonNull(gameplayPreferences, "gameplayPreferences"));
    }

    /** Returns {@code true} when launch should automatically play the credits and opening intro. */
    public boolean shouldAutoPlayIntroOnLaunch() {
        return !introSeen || gameplay.playIntroOnLaunch();
    }

    /** Returns {@code true} when the Play Intro on Launch toggle should display as enabled. */
    public boolean isPlayIntroOnLaunchEnabled() {
        return !introSeen || gameplay.playIntroOnLaunch();
    }

    /** Records an explicit Play Intro on Launch toggle, marking first-launch intro seen so the choice stays sticky. */
    public ApplicationPreferences withPlayIntroOnLaunch(boolean enabled) {
        return new ApplicationPreferences(
                mediaDirectory,
                window,
                audio,
                language,
                defaultImprovements,
                true,
                gameplay.withPlayIntroOnLaunch(enabled));
    }

    /** Returns {@code true} when the Classic Hero Transition toggle should display as enabled. */
    public boolean isClassicHeroTransitionEnabled() {
        return !gameplay.classicHeroTransitionSeen() || gameplay.classicHeroTransition();
    }

    /**
     * Returns {@code true} when hero selection should play the classic white-flash sequence.
     *
     * <p>When {@code allowFirstPlay} is {@code false}, only an explicitly enabled manual toggle activates the classic
     * sequence.
     */
    public boolean shouldPlayClassicHeroTransition(boolean allowFirstPlay) {
        return gameplay.classicHeroTransition() || (!gameplay.classicHeroTransitionSeen() && allowFirstPlay);
    }

    /** Marks the first-play classic hero transition as seen without clearing a sticky manual enable. */
    public ApplicationPreferences withClassicHeroTransitionSeen() {
        return new ApplicationPreferences(
                mediaDirectory,
                window,
                audio,
                language,
                defaultImprovements,
                introSeen,
                gameplay.withClassicHeroTransitionSeen(true));
    }

    /** Records an explicit Classic Hero Transition toggle, marking first-play seen so the choice stays sticky. */
    public ApplicationPreferences withClassicHeroTransition(boolean enabled) {
        return new ApplicationPreferences(
                mediaDirectory,
                window,
                audio,
                language,
                defaultImprovements,
                introSeen,
                gameplay.withClassicHeroTransition(enabled).withClassicHeroTransitionSeen(true));
    }

    /** Returns {@code true} when classic two-pass interlaced toolbar reveals are enabled. */
    public boolean isClassicToolbarInterlaceEnabled() {
        return gameplay.classicToolbarInterlace();
    }

    /** Records an explicit Interlaced Toolbar toggle. */
    public ApplicationPreferences withClassicToolbarInterlace(boolean enabled) {
        return new ApplicationPreferences(
                mediaDirectory,
                window,
                audio,
                language,
                defaultImprovements,
                introSeen,
                gameplay.withClassicToolbarInterlace(enabled));
    }

    /** Returns {@code true} when classic 21-step vertical toolbar page scrolls are enabled. */
    public boolean isClassicToolbarPageScrollEnabled() {
        return gameplay.classicToolbarPageScroll();
    }

    /** Records an explicit Toolbar Page Scroll toggle. */
    public ApplicationPreferences withClassicToolbarPageScroll(boolean enabled) {
        return new ApplicationPreferences(
                mediaDirectory,
                window,
                audio,
                language,
                defaultImprovements,
                introSeen,
                gameplay.withClassicToolbarPageScroll(enabled));
    }

    /** Returns {@code true} when brief dark fade transitions between screens and sub-panels are enabled. */
    public boolean isClassicScreenFadesEnabled() {
        return gameplay.classicScreenFades();
    }

    /** Records an explicit Screen Fades toggle. */
    public ApplicationPreferences withClassicScreenFades(boolean enabled) {
        return new ApplicationPreferences(
                mediaDirectory,
                window,
                audio,
                language,
                defaultImprovements,
                introSeen,
                gameplay.withClassicScreenFades(enabled));
    }
}
