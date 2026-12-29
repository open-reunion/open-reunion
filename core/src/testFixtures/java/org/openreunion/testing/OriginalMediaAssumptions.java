package org.openreunion.testing;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import org.junit.jupiter.api.Assumptions;

/**
 * JUnit assumption helpers that abort media-backed tests cleanly when required original media directories are unset or
 * do not exist as directories.
 */
public final class OriginalMediaAssumptions {
    private OriginalMediaAssumptions() {}

    /** Returns the existing Floppy media directory from {@value OriginalMediaTestPaths#FLOPPY_PROPERTY}, or aborts. */
    public static Path assumeFloppyDir() {
        return assumePropertyDir("Floppy", OriginalMediaTestPaths.FLOPPY_PROPERTY);
    }

    /**
     * Returns the existing Official English CD media directory from
     * {@value OriginalMediaTestPaths#ENGLISH_CD_PROPERTY}, or aborts.
     */
    public static Path assumeEnglishCdDir() {
        return assumePropertyDir("Official English CD", OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
    }

    /** Returns the first existing media directory (preferring Floppy over Official English CD), or aborts. */
    public static Path assumeFirstMediaDir() {
        return OriginalMediaTestPaths.firstExistingMediaDir()
                .orElseGet(() -> Assumptions.abort("Original media unavailable; set -D"
                        + OriginalMediaTestPaths.FLOPPY_PROPERTY
                        + " or -D"
                        + OriginalMediaTestPaths.ENGLISH_CD_PROPERTY));
    }

    /**
     * Verifies that {@code configuredDir} is an existing directory for {@code edition}, aborting cleanly otherwise.
     *
     * @throws NullPointerException if {@code edition} is null
     */
    public static Path assumeMediaDir(String edition, Path configuredDir) {
        Objects.requireNonNull(edition, "edition");
        if (OriginalMediaTestPaths.isDirectory(configuredDir)) {
            return configuredDir;
        }
        String detail = configuredDir == null
                ? "unset; set -D"
                        + OriginalMediaTestPaths.FLOPPY_PROPERTY
                        + " or -D"
                        + OriginalMediaTestPaths.ENGLISH_CD_PROPERTY
                : configuredDir.toString();
        return Assumptions.abort(edition + " media unavailable (" + detail + ")");
    }

    private static Path assumePropertyDir(String edition, String propertyName) {
        Optional<Path> configured = OriginalMediaTestPaths.configuredDir(propertyName);
        return configured
                .filter(Files::isDirectory)
                .orElseGet(() -> Assumptions.abort(
                        edition + " media unavailable (" + formatConfigured(propertyName, configured) + ")"));
    }

    private static String formatConfigured(String propertyName, Optional<Path> configured) {
        return configured.map(path -> "-D" + propertyName + "=" + path).orElse("set -D" + propertyName);
    }
}
