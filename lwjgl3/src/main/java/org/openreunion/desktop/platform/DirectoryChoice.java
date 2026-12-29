package org.openreunion.desktop.platform;

import java.nio.file.Path;
import java.util.Objects;

/** Result of an interactive native media directory selection attempt. */
public sealed interface DirectoryChoice
        permits DirectoryChoice.Selected, DirectoryChoice.Cancelled, DirectoryChoice.Unavailable {

    /** User chose an external directory path. */
    record Selected(Path directory) implements DirectoryChoice {
        public Selected {
            Objects.requireNonNull(directory, "directory");
        }
    }

    /** User cancelled or dismissed the directory chooser dialogue without picking a directory. */
    record Cancelled() implements DirectoryChoice {}

    /** No native directory chooser backend succeeded or could be launched. */
    record Unavailable(String reason) implements DirectoryChoice {
        public Unavailable {
            Objects.requireNonNull(reason, "reason");
        }
    }
}
