package org.openreunion.desktop.platform;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import org.openreunion.desktop.platform.DirectoryPickerProcessRunner.ProcessStarter;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.io.platform.OperatingSystem;

/**
 * Selects the active OS's native {@link DirectoryChooser} implementation ({@code kdialog}/{@code zenity} on Linux,
 * {@code osascript} on macOS, PowerShell {@code FolderBrowserDialog} on Windows) without blocking caller threads.
 */
public final class NativeDirectoryChooser implements DirectoryChooser {
    private final DirectoryChooser delegate;

    /** Creates a native directory chooser configured for the current host OS with key-echo fallback diagnostics. */
    public NativeDirectoryChooser() {
        this(TextCatalogue.keyEcho());
    }

    /** Creates a native directory chooser configured for the current host OS and localised {@code textCatalogue}. */
    public NativeDirectoryChooser(TextCatalogue textCatalogue) {
        this(
                OperatingSystem.current(),
                path -> Files.isRegularFile(path) && Files.isExecutable(path),
                System::getenv,
                DirectoryPickerProcessRunner::startDefaultProcess,
                textCatalogue);
    }

    NativeDirectoryChooser(
            OperatingSystem operatingSystem,
            Predicate<Path> isExecutable,
            UnaryOperator<String> env,
            ProcessStarter processStarter,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(operatingSystem, "operatingSystem");
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        var runner = new DirectoryPickerProcessRunner(isExecutable, env, processStarter, textCatalogue);
        this.delegate = switch (operatingSystem) {
            case WINDOWS -> new WindowsDirectoryPicker(runner, env, textCatalogue);
            case MACOS -> new MacOsDirectoryPicker(runner, textCatalogue);
            case UNIX -> new LinuxDirectoryPicker(runner, textCatalogue);
        };
    }

    @Override
    public DirectoryChoice chooseDirectory(String title, InitialDirectory initialDirectory) {
        return delegate.chooseDirectory(title, initialDirectory);
    }

    @Override
    public void setTextCatalogue(TextCatalogue textCatalogue) {
        delegate.setTextCatalogue(Objects.requireNonNull(textCatalogue, "textCatalogue"));
    }

    @Override
    public void cancelActive() {
        delegate.cancelActive();
    }
}
