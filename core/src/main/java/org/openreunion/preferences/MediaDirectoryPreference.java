package org.openreunion.preferences;

import java.nio.file.Path;
import java.util.Objects;

/** Explicit preference state for the user-supplied original media directory. */
public sealed interface MediaDirectoryPreference
        permits MediaDirectoryPreference.Unset, MediaDirectoryPreference.Remembered {

    /** No original media directory has been remembered yet. */
    record Unset() implements MediaDirectoryPreference {}

    /** A previously selected original media directory path. */
    record Remembered(Path directory) implements MediaDirectoryPreference {
        public Remembered {
            Objects.requireNonNull(directory, "directory");
            if (directory.toString().isBlank()) {
                throw new IllegalArgumentException("Remembered media directory path cannot be blank");
            }
        }
    }
}
