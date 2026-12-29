package org.openreunion.desktop.platform;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.openreunion.desktop.platform.DirectoryPickerProcessRunner.PickerCommand;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/** Invokes Windows PowerShell 5.1 in STA mode to show a {@code FolderBrowserDialog}. */
final class WindowsDirectoryPicker implements DirectoryChooser {
    static final String ENV_PICKER_TITLE = "OPENREUNION_PICKER_TITLE";
    static final String ENV_PICKER_START_DIR = "OPENREUNION_PICKER_START_DIR";
    private static final String WINDOWS_POWERSHELL_SCRIPT = """
            [Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
            try {
                $ErrorActionPreference = 'Stop'
                Add-Type -AssemblyName System.Windows.Forms
                [System.Windows.Forms.Application]::EnableVisualStyles()
                $owner = New-Object System.Windows.Forms.Form
                $owner.TopMost = $true
                $dialog = New-Object System.Windows.Forms.FolderBrowserDialog
                if ($dialog.PSObject.Properties['AutoUpgradeEnabled']) { $dialog.AutoUpgradeEnabled = $true }
                if ($dialog.PSObject.Properties['UseDescriptionForTitle']) { $dialog.UseDescriptionForTitle = $true }
                $dialog.ShowNewFolderButton = $false
                $dialog.Description = $env:OPENREUNION_PICKER_TITLE
                $startDir = $env:OPENREUNION_PICKER_START_DIR
                if (-not [string]::IsNullOrWhiteSpace($startDir) -and (Test-Path -LiteralPath $startDir -PathType Container)) {
                    $dialog.SelectedPath = $startDir
                }
                try {
                    $result = $dialog.ShowDialog($owner)
                    if ($result -eq [System.Windows.Forms.DialogResult]::OK -and -not [string]::IsNullOrWhiteSpace($dialog.SelectedPath)) {
                        [Console]::Out.WriteLine($dialog.SelectedPath)
                        exit 0
                    }
                    exit 1
                } finally {
                    if ($dialog) { $dialog.Dispose() }
                    if ($owner) { $owner.Dispose() }
                }
            } catch {
                exit 2
            }
            """;

    private final DirectoryPickerProcessRunner runner;
    private final UnaryOperator<String> env;
    private volatile TextCatalogue textCatalogue;

    WindowsDirectoryPicker(DirectoryPickerProcessRunner runner, UnaryOperator<String> env) {
        this(runner, env, TextCatalogue.keyEcho());
    }

    WindowsDirectoryPicker(
            DirectoryPickerProcessRunner runner, UnaryOperator<String> env, TextCatalogue textCatalogue) {
        this.runner = Objects.requireNonNull(runner, "runner");
        this.env = Objects.requireNonNull(env, "env");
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
        Optional<Path> powershellExecutable = resolvePowerShell();
        if (powershellExecutable.isEmpty()) {
            if (runner.isClosed()) {
                return new DirectoryChoice.Cancelled();
            }
            return new DirectoryChoice.Unavailable(textCatalogue.get(TextKey.PLATFORM_CHOOSER_NO_WINDOWS));
        }

        return runner.run(new PickerCommand(
                NativePickerTool.POWERSHELL,
                List.of(
                        powershellExecutable.get().toString(),
                        "-NoProfile",
                        "-NonInteractive",
                        "-WindowStyle",
                        "Hidden",
                        "-STA",
                        "-Command",
                        WINDOWS_POWERSHELL_SCRIPT),
                Map.of(ENV_PICKER_TITLE, title, ENV_PICKER_START_DIR, startDir.toString())));
    }

    @Override
    public void cancelActive() {
        runner.cancelActive();
    }

    private Optional<Path> resolvePowerShell() {
        return Stream.of("SystemRoot", "WINDIR")
                .map(env)
                .filter(value -> value != null && !value.isBlank())
                .map(WindowsDirectoryPicker::powerShellPath)
                .flatMap(Optional::stream)
                .filter(runner::isExecutableFile)
                .findFirst()
                .or(() -> runner.findOnPath(NativePickerTool.POWERSHELL));
    }

    private static Optional<Path> powerShellPath(String windowsRoot) {
        try {
            return Optional.of(Path.of(windowsRoot, "System32", "WindowsPowerShell", "v1.0", "powershell.exe"));
        } catch (InvalidPathException _) {
            // Skip malformed SystemRoot/WINDIR values and try remaining candidates.
            return Optional.empty();
        }
    }
}
