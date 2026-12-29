package org.openreunion.desktop.cutscene.classic;

import java.util.Objects;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverrideSource;
import org.openreunion.desktop.cutscene.CutsceneAudioPort;
import org.openreunion.desktop.cutscene.OpeningIntroController;
import org.openreunion.desktop.cutscene.OpeningTimeline;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.presentation.MediaRoleRepository;

/** Public factory entry point wiring the classic VGA opening-cutscene backend to {@link OpeningIntroController}. */
public final class ClassicOpeningCutscene {
    private ClassicOpeningCutscene() {}

    /** Creates an {@link OpeningIntroController} executing the standard timeline on the classic VGA backend. */
    public static OpeningIntroController createController(
            MediaRoleRepository mediaRoles, CutsceneAudioPort audio, ClassicCutsceneDisplayPort display) {
        return createController(mediaRoles, audio, display, TextCatalogue.keyEcho());
    }

    /** Creates an {@link OpeningIntroController} with localised overlay text resolution via {@code textCatalogue}. */
    public static OpeningIntroController createController(
            MediaRoleRepository mediaRoles,
            CutsceneAudioPort audio,
            ClassicCutsceneDisplayPort display,
            TextCatalogue textCatalogue) {
        return createController(mediaRoles, audio, display, textCatalogue, CutsceneArtworkOverrideSource.none());
    }

    /**
     * Creates an {@link OpeningIntroController} with localised overlay text resolution and optional external
     * user-supplied cutscene artwork overrides via {@code artworkOverrides}.
     */
    public static OpeningIntroController createController(
            MediaRoleRepository mediaRoles,
            CutsceneAudioPort audio,
            ClassicCutsceneDisplayPort display,
            TextCatalogue textCatalogue,
            CutsceneArtworkOverrideSource artworkOverrides) {
        Objects.requireNonNull(mediaRoles, "mediaRoles");
        Objects.requireNonNull(audio, "audio");
        Objects.requireNonNull(display, "display");
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        Objects.requireNonNull(artworkOverrides, "artworkOverrides");
        return OpeningIntroController.withBackend(
                OpeningTimeline.standard(),
                ClassicCutsceneVisualBackend.builder(mediaRoles, display)
                        .textCatalogue(textCatalogue)
                        .artworkOverrides(artworkOverrides)
                        .build(),
                audio);
    }

    /**
     * Creates an {@link OpeningIntroController} with localised overlay text resolution, optional external cutscene
     * artwork overrides, and a {@code referenceRecipe} used to label missing-member diagnostics.
     */
    public static OpeningIntroController createController(
            MediaRoleRepository mediaRoles,
            CutsceneAudioPort audio,
            ClassicCutsceneDisplayPort display,
            TextCatalogue textCatalogue,
            CutsceneArtworkOverrideSource artworkOverrides,
            MediaRecipe referenceRecipe) {
        Objects.requireNonNull(mediaRoles, "mediaRoles");
        Objects.requireNonNull(audio, "audio");
        Objects.requireNonNull(display, "display");
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        Objects.requireNonNull(artworkOverrides, "artworkOverrides");
        Objects.requireNonNull(referenceRecipe, "referenceRecipe");
        return OpeningIntroController.withBackend(
                OpeningTimeline.standard(),
                ClassicCutsceneVisualBackend.builder(mediaRoles, display)
                        .textCatalogue(textCatalogue)
                        .artworkOverrides(artworkOverrides)
                        .referenceRecipe(referenceRecipe)
                        .build(),
                audio);
    }

    static OpeningIntroController forTesting(
            OpeningTimeline timeline,
            CutsceneAssetSource assets,
            OpeningIntroOverlay overlay,
            CutsceneAudioPort audio,
            ClassicCutsceneDisplayPort display) {
        return OpeningIntroController.withBackend(
                timeline,
                ClassicCutsceneVisualBackend.testingBuilder(assets, overlay, display)
                        .build(),
                audio);
    }
}
