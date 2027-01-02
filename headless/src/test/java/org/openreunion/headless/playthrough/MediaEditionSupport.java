package org.openreunion.headless.playthrough;

import java.nio.file.Path;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots.MediaRoot;
import org.openreunion.testing.OriginalMediaTestPaths;

/** Resolves optional read-only original Floppy and Official English CD directories from system properties. */
final class MediaEditionSupport {
    private MediaEditionSupport() {}

    /** Returns the configured Floppy media directory, or throws if unset. */
    static Path resolveFloppyDir() {
        return OriginalMediaTestPaths.configuredFloppyDir()
                .orElseThrow(() -> new IllegalStateException(
                        "System property " + OriginalMediaTestPaths.FLOPPY_PROPERTY + " is not configured"));
    }

    /** Returns the configured Official English CD media directory, or throws if unset. */
    static Path resolveEnglishCdDir() {
        return OriginalMediaTestPaths.configuredEnglishCdDir()
                .orElseThrow(() -> new IllegalStateException(
                        "System property " + OriginalMediaTestPaths.ENGLISH_CD_PROPERTY + " is not configured"));
    }

    /** Returns the configured media directory for {@code mode}, throwing for synthetic or dual-edition modes. */
    static Path resolveMediaDir(PlaythroughMediaMode mode) {
        return switch (mode) {
            case FLOPPY -> resolveFloppyDir();
            case ENGLISH_CD -> resolveEnglishCdDir();
            case SYNTHETIC, PROCEDURAL_SYNTHETIC, DUAL_EDITION ->
                throw new IllegalArgumentException("Single media directory requested for mode: " + mode);
        };
    }

    /** Returns {@code true} when the requested original media directory is configured and exists on disk. */
    static boolean isAvailable(PlaythroughMediaMode mode) {
        return switch (mode) {
            case SYNTHETIC, PROCEDURAL_SYNTHETIC -> true;
            case FLOPPY -> OriginalMediaTestPaths.existingFloppyDir().isPresent();
            case ENGLISH_CD -> OriginalMediaTestPaths.existingEnglishCdDir().isPresent();
            case DUAL_EDITION ->
                OriginalMediaTestPaths.existingFloppyDir().isPresent()
                        && OriginalMediaTestPaths.existingEnglishCdDir().isPresent();
        };
    }

    /** Returns available read-only media roots for {@link PlaythroughSuiteRunner}. */
    static MediaRoots mediaRoots() {
        MediaRoot floppyRoot = OriginalMediaTestPaths.existingFloppyDir()
                .<MediaRoot>map(MediaRoot.Directory::new)
                .orElseGet(MediaRoot.Unavailable::new);
        MediaRoot cdRoot = OriginalMediaTestPaths.existingEnglishCdDir()
                .<MediaRoot>map(MediaRoot.Directory::new)
                .orElseGet(MediaRoot.Unavailable::new);
        return new MediaRoots(floppyRoot, cdRoot);
    }
}
