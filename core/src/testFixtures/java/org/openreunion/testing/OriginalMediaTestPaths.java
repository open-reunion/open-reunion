package org.openreunion.testing;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Resolves optional original Floppy and Official English CD media directories strictly from JVM system properties.
 *
 * <p>No default or developer-local filesystem paths are consulted. Callers that need JUnit assumption skipping should
 * use {@link OriginalMediaAssumptions}.
 */
public final class OriginalMediaTestPaths {
    public static final String FLOPPY_PROPERTY = "openreunion.mediaDir";
    public static final String ENGLISH_CD_PROPERTY = "openreunion.cdMediaDir";

    private OriginalMediaTestPaths() {}

    /**
     * Returns the stripped path configured by {@value #FLOPPY_PROPERTY}, or empty when unset or blank.
     *
     * @throws InvalidPathException if the configured value cannot be converted to a {@link Path}
     */
    public static Optional<Path> configuredFloppyDir() {
        return configuredDir(FLOPPY_PROPERTY);
    }

    /**
     * Returns the stripped path configured by {@value #ENGLISH_CD_PROPERTY}, or empty when unset or blank.
     *
     * @throws InvalidPathException if the configured value cannot be converted to a {@link Path}
     */
    public static Optional<Path> configuredEnglishCdDir() {
        return configuredDir(ENGLISH_CD_PROPERTY);
    }

    /**
     * Returns the stripped path configured by {@code propertyName}, or empty when the property is unset or blank.
     *
     * @throws NullPointerException if {@code propertyName} is null
     * @throws IllegalArgumentException if {@code propertyName} is blank
     * @throws InvalidPathException if the configured value cannot be converted to a {@link Path}
     */
    public static Optional<Path> configuredDir(String propertyName) {
        Objects.requireNonNull(propertyName, "propertyName");
        if (propertyName.isBlank()) {
            throw new IllegalArgumentException("System property name must not be blank");
        }
        String configured = System.getProperty(propertyName);
        if (configured == null || configured.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(Path.of(configured.strip()));
    }

    /** Returns the configured Floppy media directory only if it currently exists as a directory. */
    public static Optional<Path> existingFloppyDir() {
        return configuredFloppyDir().filter(Files::isDirectory);
    }

    /** Returns the configured Official English CD media directory only if it currently exists as a directory. */
    public static Optional<Path> existingEnglishCdDir() {
        return configuredEnglishCdDir().filter(Files::isDirectory);
    }

    /** Returns the first available media directory, preferring Floppy over Official English CD. */
    public static Optional<Path> firstExistingMediaDir() {
        return existingFloppyDir().or(OriginalMediaTestPaths::existingEnglishCdDir);
    }

    /** Returns {@code true} when {@code path} is non-null and references an existing directory. */
    public static boolean isDirectory(Path path) {
        return path != null && Files.isDirectory(path);
    }
}
