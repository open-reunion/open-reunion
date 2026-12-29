package org.openreunion.desktop.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.desktop.platform.DirectoryPickerProcessRunner.PickerCommand;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.platform.OperatingSystem;

class NativeDirectoryChooserTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("macOS directory picker invokes osascript with argv-bound prompt and distinguishes cancel vs error")
    void macOsInvokesOsascriptSafelyAndHandlesCancel() throws IOException {
        Path initial = Files.createDirectory(tempDir.resolve("media-root"));
        var captured = new AtomicReference<PickerCommand>();
        var chooser = new NativeDirectoryChooser(
                OperatingSystem.MACOS,
                path -> path.equals(Path.of("/usr/bin/osascript")),
                _ -> null,
                command -> {
                    captured.set(command);
                    return fakeProcess(0, "/Volumes/Games/Reunion\n");
                },
                TextCatalogue.keyEcho());

        var choice = chooser.chooseDirectory("Select \"Reunion\" $Dir", new InitialDirectory.AtPath(initial));
        assertThat(choice).isEqualTo(new DirectoryChoice.Selected(Path.of("/Volumes/Games/Reunion")));
        var cmd = captured.get();
        assertThat(cmd.tool()).isEqualTo(NativePickerTool.OSASCRIPT);
        assertThat(cmd.command().getFirst())
                .isEqualTo(Path.of("/usr/bin/osascript").toString());
        int separator = cmd.command().indexOf("--");
        assertThat(separator).isGreaterThan(0);
        assertThat(cmd.command().subList(separator + 1, cmd.command().size()))
                .containsExactly(
                        "Select \"Reunion\" $Dir",
                        initial.toAbsolutePath().normalize().toString());

        var cancelPicker = new MacOsDirectoryPicker(new DirectoryPickerProcessRunner(
                path -> path.equals(Path.of("/usr/bin/osascript")), _ -> null, _ -> fakeProcess(0, "")));
        assertThat(cancelPicker.chooseDirectory("Pick", new InitialDirectory.SystemDefault()))
                .isInstanceOf(DirectoryChoice.Cancelled.class);

        TextCatalogue textCatalogue = TextCatalogue.keyEcho();
        var errorPicker = new MacOsDirectoryPicker(
                new DirectoryPickerProcessRunner(
                        path -> path.equals(Path.of("/usr/bin/osascript")),
                        _ -> null,
                        _ -> fakeProcess(1, ""),
                        textCatalogue),
                textCatalogue);
        assertThat(errorPicker.chooseDirectory("Pick", new InitialDirectory.SystemDefault()))
                .isInstanceOfSatisfying(
                        DirectoryChoice.Unavailable.class,
                        unavailable -> assertThat(unavailable.reason())
                                .contains(TextKey.PLATFORM_CHOOSER_EXITED_STATUS.id())
                                .contains("status=1"));
    }

    @Test
    @DisplayName("Windows directory picker strips UTF-8 BOM from stdout and configures non-BOM PowerShell encoding")
    void windowsInvokesPowerShellStaWithEnvArgs() throws IOException {
        Path initial = Files.createDirectory(tempDir.resolve("win-start"));
        Path expectedPs = Path.of("/win/System32/WindowsPowerShell/v1.0/powershell.exe");
        var captured = new AtomicReference<PickerCommand>();
        var chooser = new NativeDirectoryChooser(
                OperatingSystem.WINDOWS,
                path -> path.equals(expectedPs),
                Map.of("SystemRoot", "/win")::get,
                command -> {
                    captured.set(command);
                    return fakeProcess(0, "\uFEFF/Games/Reunion\r\n");
                },
                TextCatalogue.keyEcho());

        var choice = chooser.chooseDirectory("Select 'Reunion' Folder", new InitialDirectory.AtPath(initial));
        assertThat(choice).isEqualTo(new DirectoryChoice.Selected(Path.of("/Games/Reunion")));
        var cmd = captured.get();
        assertThat(cmd.tool()).isEqualTo(NativePickerTool.POWERSHELL);
        assertThat(cmd.command()).contains(expectedPs.toString(), "-NoProfile", "-STA", "-Command");
        assertThat(cmd.environment())
                .containsEntry(WindowsDirectoryPicker.ENV_PICKER_TITLE, "Select 'Reunion' Folder")
                .containsEntry(
                        WindowsDirectoryPicker.ENV_PICKER_START_DIR,
                        initial.toAbsolutePath().normalize().toString());
        assertThat(cmd.command().getLast())
                .doesNotContain("Select 'Reunion' Folder")
                .contains("UTF8Encoding]::new($false)")
                .contains("exit 2");
        assertThatThrownBy(() -> cmd.command().add("extra")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> cmd.environment().put("K", "V")).isInstanceOf(UnsupportedOperationException.class);

        var winCancelPicker = new WindowsDirectoryPicker(
                new DirectoryPickerProcessRunner(
                        path -> path.equals(expectedPs), Map.of("WINDIR", "/win")::get, _ -> fakeProcess(1, "")),
                Map.of("WINDIR", "/win")::get);
        assertThat(winCancelPicker.chooseDirectory("Pick", new InitialDirectory.SystemDefault()))
                .isInstanceOf(DirectoryChoice.Cancelled.class);
    }

    @Test
    @DisplayName(
            "Linux directory picker falls back from kdialog to zenity, handles root start dir, and ignores directories")
    void linuxFallsBackAndReportsUnavailable() throws IOException {
        var tried = new ArrayList<NativePickerTool>();
        var zenityCommand = new AtomicReference<PickerCommand>();
        var fallbackChooser = new NativeDirectoryChooser(
                OperatingSystem.UNIX,
                path -> path.equals(Path.of("/usr/bin/kdialog")) || path.equals(Path.of("/usr/bin/zenity")),
                _ -> null,
                command -> {
                    tried.add(command.tool());
                    if (NativePickerTool.KDIALOG == command.tool()) {
                        return fakeProcess(2, "");
                    }
                    zenityCommand.set(command);
                    return fakeProcess(0, "/mnt/cdrom/reunion\n");
                },
                TextCatalogue.keyEcho());

        Path fsRoot = Path.of("/").toAbsolutePath().normalize();
        String expectedRoot = fsRoot.toString();
        String sep = fsRoot.getFileSystem().getSeparator();
        assertThat(fallbackChooser.chooseDirectory("Pick", new InitialDirectory.AtPath(fsRoot)))
                .isEqualTo(new DirectoryChoice.Selected(Path.of("/mnt/cdrom/reunion")));
        assertThat(tried).containsExactly(NativePickerTool.KDIALOG, NativePickerTool.ZENITY);
        assertThat(zenityCommand.get().command())
                .contains("--filename=" + expectedRoot)
                .doesNotContain("--filename=" + expectedRoot + sep);

        TextCatalogue textCatalogue = TextCatalogue.keyEcho();
        var missingPicker = new LinuxDirectoryPicker(
                new DirectoryPickerProcessRunner(_ -> false, _ -> null, _ -> fakeProcess(0, ""), textCatalogue),
                textCatalogue);
        assertThat(missingPicker.chooseDirectory("Pick", new InitialDirectory.SystemDefault()))
                .isInstanceOfSatisfying(
                        DirectoryChoice.Unavailable.class,
                        unavailable ->
                                assertThat(unavailable.reason()).isEqualTo(TextKey.PLATFORM_CHOOSER_NO_LINUX.id()));

        Path fakeDir = Files.createDirectory(tempDir.resolve("kdialog"));
        assertThat(Files.isExecutable(fakeDir)).isTrue();
        List<String> launched = new ArrayList<>();
        var dirInPathPicker = new LinuxDirectoryPicker(new DirectoryPickerProcessRunner(
                path -> path.startsWith(tempDir) && Files.isRegularFile(path) && Files.isExecutable(path),
                key -> "PATH".equals(key) ? fakeDir.getParent().toString() : null,
                command -> {
                    launched.addAll(command.command());
                    return fakeProcess(0, "/tmp/picked\n");
                }));
        assertThat(dirInPathPicker.chooseDirectory("Pick", new InitialDirectory.SystemDefault()))
                .isInstanceOf(DirectoryChoice.Unavailable.class);
        assertThat(launched).isEmpty();
    }

    @Test
    @DisplayName("Cancelling an active chooser forcibly destroys its subprocess and returns Cancelled")
    void cancelActiveDestroysSubprocess() {
        var destroyed = new AtomicBoolean(false);
        var chooserRef = new AtomicReference<NativeDirectoryChooser>();
        var chooser = new NativeDirectoryChooser(
                OperatingSystem.MACOS,
                path -> path.equals(Path.of("/usr/bin/osascript")),
                _ -> null,
                _ -> new Process() {
                    @Override
                    public OutputStream getOutputStream() {
                        return OutputStream.nullOutputStream();
                    }

                    @Override
                    public InputStream getInputStream() {
                        return InputStream.nullInputStream();
                    }

                    @Override
                    public InputStream getErrorStream() {
                        return InputStream.nullInputStream();
                    }

                    @Override
                    public int waitFor() {
                        chooserRef.get().cancelActive();
                        return 0;
                    }

                    @Override
                    public int exitValue() {
                        return 0;
                    }

                    @Override
                    public void destroy() {}

                    @Override
                    public Process destroyForcibly() {
                        destroyed.set(true);
                        return this;
                    }
                },
                TextCatalogue.keyEcho());
        chooserRef.set(chooser);

        assertThat(chooser.chooseDirectory("Pick", new InitialDirectory.SystemDefault()))
                .isInstanceOf(DirectoryChoice.Cancelled.class);
        assertThat(destroyed).isTrue();
    }

    @Test
    @DisplayName("IOException during picker launch returns Unavailable with cause details and runner preserves spaces")
    void ioExceptionReturnsUnavailableAndRunnerTrimsOnlyLineEndings() {
        var chooser = new NativeDirectoryChooser(
                OperatingSystem.WINDOWS,
                path -> path.equals(Path.of("/win/System32/WindowsPowerShell/v1.0/powershell.exe")),
                Map.of("SystemRoot", "/win")::get,
                _ -> {
                    throw new IOException("spawn blocked");
                },
                TextCatalogue.keyEcho());

        var result = chooser.chooseDirectory("Pick", new InitialDirectory.SystemDefault());
        assertThat(result)
                .isInstanceOfSatisfying(
                        DirectoryChoice.Unavailable.class,
                        unavailable -> assertThat(unavailable.reason()).contains("spawn blocked"));

        assertThat(DirectoryPickerProcessRunner.stripTrailingLineEndings(" /tmp/my dir \r\n"))
                .isEqualTo(" /tmp/my dir ");
        assertThat(NativePickerTool.OSASCRIPT.isCancelExitCode(1)).isFalse();
        assertThat(NativePickerTool.POWERSHELL.isCancelExitCode(1)).isTrue();
        assertThat(NativePickerTool.KDIALOG.isCancelExitCode(1)).isTrue();
        assertThat(NativePickerTool.ZENITY.isCancelExitCode(1)).isTrue();
    }

    private static Process fakeProcess(int exitCode, String stdout) {
        byte[] bytes = stdout.getBytes(StandardCharsets.UTF_8);
        return new Process() {
            @Override
            public OutputStream getOutputStream() {
                return OutputStream.nullOutputStream();
            }

            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(bytes);
            }

            @Override
            public InputStream getErrorStream() {
                return InputStream.nullInputStream();
            }

            @Override
            public int waitFor() {
                return exitCode;
            }

            @Override
            public int exitValue() {
                return exitCode;
            }

            @Override
            public void destroy() {}
        };
    }
}
