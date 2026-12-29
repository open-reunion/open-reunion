package org.openreunion.desktop.platform;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.desktop.platform.DirectoryPickerProcessRunner.PickerCommand;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/** Invokes {@code kdialog} or {@code zenity} on Linux and other Unix desktop environments. */
final class LinuxDirectoryPicker implements DirectoryChooser {
    private static final Path KDIALOG_BINARY = Path.of("/usr/bin/kdialog");
    private static final Path ZENITY_BINARY = Path.of("/usr/bin/zenity");

    private final DirectoryPickerProcessRunner runner;
    private volatile TextCatalogue textCatalogue;

    LinuxDirectoryPicker(DirectoryPickerProcessRunner runner) {
        this(runner, TextCatalogue.keyEcho());
    }

    LinuxDirectoryPicker(DirectoryPickerProcessRunner runner, TextCatalogue textCatalogue) {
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
        Optional<Path> kdialogBinary = runner.findBinary(KDIALOG_BINARY, NativePickerTool.KDIALOG);
        if (kdialogBinary.isPresent() && !runner.isClosed()) {
            DirectoryChoice kdialog = runner.run(new PickerCommand(
                    NativePickerTool.KDIALOG,
                    List.of(
                            kdialogBinary.get().toString(),
                            "--getexistingdirectory",
                            startDir.toString(),
                            "--title",
                            title),
                    Map.of()));
            if (!(kdialog instanceof DirectoryChoice.Unavailable)) {
                return kdialog;
            }
        }

        Optional<Path> zenityBinary = runner.findBinary(ZENITY_BINARY, NativePickerTool.ZENITY);
        if (zenityBinary.isPresent() && !runner.isClosed()) {
            String rawStart = startDir.toString();
            String sep = startDir.getFileSystem().getSeparator();
            String filenameArg = "--filename=" + (rawStart.endsWith(sep) ? rawStart : rawStart + sep);
            return runner.run(new PickerCommand(
                    NativePickerTool.ZENITY,
                    List.of(
                            zenityBinary.get().toString(),
                            "--file-selection",
                            "--directory",
                            "--title=" + title,
                            filenameArg),
                    Map.of()));
        }

        if (runner.isClosed()) {
            return new DirectoryChoice.Cancelled();
        }
        return new DirectoryChoice.Unavailable(textCatalogue.get(TextKey.PLATFORM_CHOOSER_NO_LINUX));
    }

    @Override
    public void cancelActive() {
        runner.cancelActive();
    }
}
