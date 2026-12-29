package org.openreunion.desktop.platform;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.desktop.platform.DirectoryPickerProcessRunner.PickerCommand;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/** Invokes macOS {@code osascript} with {@code argv}-bound AppleScript {@code choose folder}. */
final class MacOsDirectoryPicker implements DirectoryChooser {
    private static final Path OSASCRIPT_BINARY = Path.of("/usr/bin/osascript");

    private final DirectoryPickerProcessRunner runner;
    private volatile TextCatalogue textCatalogue;

    MacOsDirectoryPicker(DirectoryPickerProcessRunner runner) {
        this(runner, TextCatalogue.keyEcho());
    }

    MacOsDirectoryPicker(DirectoryPickerProcessRunner runner, TextCatalogue textCatalogue) {
        this.runner = Objects.requireNonNull(runner, "runner");
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    @Override
    public void setTextCatalogue(TextCatalogue textCatalogue) {
        TextCatalogue verified = Objects.requireNonNull(textCatalogue, "textCatalogue");
        this.textCatalogue = verified;
        this.runner.setTextCatalogue(verified);
    }

    @Override
    public DirectoryChoice chooseDirectory(String title, InitialDirectory initialDirectory) {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(initialDirectory, "initialDirectory");
        if (runner.isClosed()) {
            return new DirectoryChoice.Cancelled();
        }

        Path startDir = runner.resolveStartDirectory(initialDirectory);
        Optional<Path> osascriptBinary = runner.findBinary(OSASCRIPT_BINARY, NativePickerTool.OSASCRIPT);
        if (osascriptBinary.isEmpty()) {
            if (runner.isClosed()) {
                return new DirectoryChoice.Cancelled();
            }
            return new DirectoryChoice.Unavailable(textCatalogue.get(TextKey.PLATFORM_CHOOSER_NO_MACOS));
        }

        return runner.run(new PickerCommand(
                NativePickerTool.OSASCRIPT,
                List.of(
                        osascriptBinary.get().toString(),
                        "-e",
                        "on run argv",
                        "-e",
                        "set promptText to item 1 of argv",
                        "-e",
                        "set defaultLoc to POSIX file (item 2 of argv)",
                        "-e",
                        "try",
                        "-e",
                        "return POSIX path of (choose folder with prompt promptText default location defaultLoc)",
                        "-e",
                        "on error number -128",
                        "-e",
                        "return \"\"",
                        "-e",
                        "end try",
                        "-e",
                        "end run",
                        "--",
                        title,
                        startDir.toString()),
                Map.of()));
    }

    @Override
    public void cancelActive() {
        runner.cancelActive();
    }
}
