package org.openreunion.desktop.platform;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import org.openreunion.diagnostics.OperationalFailure;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.platform.UserDirectories;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

/** Executes external directory picker commands with cooperative cancellation and sanitised stdout parsing. */
final class DirectoryPickerProcessRunner {
    private static final Logger LOG = LoggerFactory.getLogger(DirectoryPickerProcessRunner.class);

    record PickerCommand(NativePickerTool tool, List<String> command, Map<String, String> environment) {
        PickerCommand {
            Objects.requireNonNull(tool, "tool");
            command = List.copyOf(Objects.requireNonNull(command, "command"));
            environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
        }
    }

    @FunctionalInterface
    interface ProcessStarter {
        Process start(PickerCommand command) throws IOException;
    }

    private final Predicate<Path> isExecutable;
    private final UnaryOperator<String> env;
    private final ProcessStarter processStarter;
    private volatile TextCatalogue textCatalogue;
    private final AtomicReference<Process> activeProcess = new AtomicReference<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    DirectoryPickerProcessRunner(
            Predicate<Path> isExecutable, UnaryOperator<String> env, ProcessStarter processStarter) {
        this(isExecutable, env, processStarter, TextCatalogue.keyEcho());
    }

    DirectoryPickerProcessRunner(
            Predicate<Path> isExecutable,
            UnaryOperator<String> env,
            ProcessStarter processStarter,
            TextCatalogue textCatalogue) {
        this.isExecutable = Objects.requireNonNull(isExecutable, "isExecutable");
        this.env = Objects.requireNonNull(env, "env");
        this.processStarter = Objects.requireNonNull(processStarter, "processStarter");
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    void setTextCatalogue(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    boolean isClosed() {
        return closed.get();
    }

    void cancelActive() {
        closed.set(true);
        Process running = activeProcess.getAndSet(null);
        if (running != null) {
            running.destroyForcibly();
        }
    }

    boolean isExecutableFile(Path candidate) {
        return isExecutable.test(candidate);
    }

    Optional<Path> findBinary(Path preferred, NativePickerTool tool) {
        Objects.requireNonNull(preferred, "preferred");
        Objects.requireNonNull(tool, "tool");
        if (isExecutable.test(preferred)) {
            return Optional.of(preferred);
        }
        return findOnPath(tool);
    }

    Optional<Path> findOnPath(NativePickerTool tool) {
        Objects.requireNonNull(tool, "tool");
        String pathEnv = env.apply("PATH");
        if (pathEnv == null || pathEnv.isBlank()) {
            return Optional.empty();
        }
        String executableName = tool.executableName();
        for (String entry : pathEnv.split(Pattern.quote(File.pathSeparator))) {
            if (entry.isBlank()) {
                continue;
            }
            try {
                Path candidate = Path.of(entry).resolve(executableName);
                if (isExecutable.test(candidate)) {
                    return Optional.of(candidate);
                }
            } catch (InvalidPathException _) {
                // Skip malformed PATH entries.
            }
        }
        return Optional.empty();
    }

    Path resolveStartDirectory(InitialDirectory initialDirectory) {
        Optional<Path> candidate = switch (initialDirectory) {
            case InitialDirectory.AtPath(Path directory) -> Optional.of(directory);
            case InitialDirectory.SystemDefault() -> Optional.empty();
        };
        return candidate
                .filter(Files::isDirectory)
                .map(path -> path.toAbsolutePath().normalize())
                .orElseGet(() -> UserDirectories.homeDirectory()
                        .filter(Files::isDirectory)
                        .orElseGet(() -> Path.of(".").toAbsolutePath().normalize()));
    }

    DirectoryChoice run(PickerCommand pickerCommand) {
        NativePickerTool tool = pickerCommand.tool();
        String toolName = tool.toolName();
        Process process = null;
        try {
            if (closed.get()) {
                return new DirectoryChoice.Cancelled();
            }
            process = processStarter.start(pickerCommand);
            activeProcess.set(process);
            if (closed.get()) {
                process.destroyForcibly();
                return new DirectoryChoice.Cancelled();
            }
            String rawStdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String pathText = stripTrailingLineEndings(stripUtf8Bom(rawStdout));
            int exitCode = process.waitFor();
            if (closed.get()) {
                return new DirectoryChoice.Cancelled();
            }
            if (exitCode == 0) {
                if (pathText.isEmpty()) {
                    return new DirectoryChoice.Cancelled();
                }
                try {
                    return new DirectoryChoice.Selected(Path.of(pathText));
                } catch (InvalidPathException ex) {
                    OperationalFailure.report(LOG, Level.WARN, toolName + " returned invalid directory path", ex);
                    return new DirectoryChoice.Unavailable(
                            textCatalogue.format(TextKey.PLATFORM_CHOOSER_INVALID_PATH, Map.of("tool", toolName)));
                }
            }
            if (tool.isCancelExitCode(exitCode)) {
                return new DirectoryChoice.Cancelled();
            }
            LOG.warn("Native directory chooser {} exited with status {}", toolName, exitCode);
            return new DirectoryChoice.Unavailable(textCatalogue.format(
                    TextKey.PLATFORM_CHOOSER_EXITED_STATUS,
                    Map.of("tool", toolName, "status", Integer.toString(exitCode))));
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            return new DirectoryChoice.Unavailable(textCatalogue.get(TextKey.PLATFORM_CHOOSER_INTERRUPTED));
        } catch (IOException ex) {
            OperationalFailure.report(LOG, Level.WARN, "Failed to run native directory chooser " + toolName, ex);
            String detail =
                    ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            return new DirectoryChoice.Unavailable(textCatalogue.format(
                    TextKey.PLATFORM_CHOOSER_LAUNCH_FAILED, Map.of("tool", toolName, "detail", detail)));
        } finally {
            activeProcess.compareAndSet(process, null);
        }
    }

    static Process startDefaultProcess(PickerCommand pickerCommand) throws IOException {
        var builder = new ProcessBuilder(new ArrayList<>(pickerCommand.command()));
        if (!pickerCommand.environment().isEmpty()) {
            builder.environment().putAll(pickerCommand.environment());
        }
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        return builder.start();
    }

    private static String stripUtf8Bom(String text) {
        return !text.isEmpty() && text.charAt(0) == '\uFEFF' ? text.substring(1) : text;
    }

    static String stripTrailingLineEndings(String text) {
        int end = text.length();
        while (end > 0) {
            char c = text.charAt(end - 1);
            if (c == '\n' || c == '\r') {
                end--;
            } else {
                break;
            }
        }
        return text.substring(0, end);
    }
}
