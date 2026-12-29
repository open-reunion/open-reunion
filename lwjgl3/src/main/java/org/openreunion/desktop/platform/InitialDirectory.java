package org.openreunion.desktop.platform;

import java.nio.file.Path;
import java.util.Objects;

/** Starting directory hint supplied to a {@link DirectoryChooser}. */
public sealed interface InitialDirectory permits InitialDirectory.SystemDefault, InitialDirectory.AtPath {

    /** Let the chooser pick a default starting location such as the user's home directory. */
    record SystemDefault() implements InitialDirectory {}

    /** Suggest opening the chooser at {@code directory} when it exists. */
    record AtPath(Path directory) implements InitialDirectory {
        public AtPath {
            Objects.requireNonNull(directory, "directory");
        }
    }
}
