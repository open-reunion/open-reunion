package org.openreunion.headless;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.diagnostics.OperationalFailure;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesException;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesStore;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.session.CommandGateway;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.RejectionReason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

/**
 * Finite local JSON Lines command runner bound directly to {@link PlaySession} and {@link CommandGateway}.
 *
 * <p>Emits compact single-line JSON responses exclusively on {@code stdout}, routing diagnostics strictly to
 * {@code stderr} via {@link OperationalFailure}. Production CLI execution requires user-supplied admitted original
 * media and never accepts resource-free test flags.
 */
public final class HeadlessCommandRunner {
    private static final Logger LOG = LoggerFactory.getLogger(HeadlessCommandRunner.class);

    private HeadlessCommandRunner() {}

    /**
     * CLI entry point reading JSON Lines from {@code --script} or {@code stdin} and writing JSON Lines to
     * {@code stdout}.
     */
    public static void main(String[] args) {
        try {
            int exitCode = executeCli(args);
            if (exitCode != 0) {
                System.exit(exitCode);
            }
        } catch (RuntimeException | Error failure) {
            OperationalFailure.report(LOG, Level.ERROR, "Fatal headless runner failure", failure);
            System.exit(1);
        }
    }

    static int executeCli(String[] args) {
        Path mediaDir = null;
        Path scriptFile = null;
        Path configDir = null;
        Path saveDir = null;
        boolean ephemeralPreferences = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--media-dir" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("Missing argument after --media-dir");
                        return 2;
                    }
                    try {
                        mediaDir = Path.of(args[++i]);
                    } catch (InvalidPathException ex) {
                        System.err.println("Invalid --media-dir path: " + ex.getMessage());
                        return 2;
                    }
                }
                case "--script" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("Missing argument after --script");
                        return 2;
                    }
                    try {
                        scriptFile = Path.of(args[++i]);
                    } catch (InvalidPathException ex) {
                        System.err.println("Invalid --script path: " + ex.getMessage());
                        return 2;
                    }
                }
                case "--config-dir" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("Missing argument after --config-dir");
                        return 2;
                    }
                    try {
                        configDir = Path.of(args[++i]);
                    } catch (InvalidPathException ex) {
                        System.err.println("Invalid --config-dir path: " + ex.getMessage());
                        return 2;
                    }
                }
                case "--save-dir" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("Missing argument after --save-dir");
                        return 2;
                    }
                    try {
                        saveDir = Path.of(args[++i]);
                    } catch (InvalidPathException ex) {
                        System.err.println("Invalid --save-dir path: " + ex.getMessage());
                        return 2;
                    }
                }
                case "--ephemeral-preferences" -> ephemeralPreferences = true;
                default -> {
                    System.err.println("Unknown option: " + arg);
                    return 2;
                }
            }
        }

        PreferencesPersistence preferencesPersistence = PreferencesPersistence.ephemeral();
        ApplicationPreferences preferences = ApplicationPreferences.defaults();
        if (!ephemeralPreferences) {
            if (configDir != null) {
                preferencesPersistence = new PreferencesStore(configDir.resolve("preferences.json"));
            } else {
                preferencesPersistence = PreferencesStore.defaultStore();
            }
            try {
                preferences = preferencesPersistence.load();
            } catch (PreferencesException ex) {
                OperationalFailure.report(LOG, Level.WARN, "Failed loading preferences; continuing with defaults", ex);
                preferences = ApplicationPreferences.defaults();
            }
        }
        if (mediaDir != null) {
            preferences = preferences.withMediaDirectory(mediaDir);
        }

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        SaveStorage saveStorage = saveDir != null ? new FileSaveStorage(saveDir) : SaveStorage.unavailable();
        PlaySession session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                preferences,
                MediaManifestLoader.loadDefault(),
                saveStorage);

        try (var out = new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true)) {
            if (scriptFile != null) {
                try (var reader = Files.newBufferedReader(scriptFile, StandardCharsets.UTF_8)) {
                    return runInternal(reader, out, session, preferencesPersistence, preferences);
                }
            } else {
                var reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8.newDecoder()));
                return runInternal(reader, out, session, preferencesPersistence, preferences);
            }
        } catch (IOException ex) {
            OperationalFailure.report(LOG, Level.ERROR, "Failed running headless script", ex);
            return 1;
        }
    }

    /** Executes JSON Lines commands against {@code session} without persisting preference files. */
    public static int run(BufferedReader input, PrintWriter output, PlaySession session) throws IOException {
        return runInternal(
                input, output, session, PreferencesPersistence.ephemeral(), ApplicationPreferences.defaults());
    }

    /**
     * Executes JSON Lines commands against {@code session} and updates {@code preferencesPersistence} on admitted media
     * selection.
     */
    public static int run(
            BufferedReader input,
            PrintWriter output,
            PlaySession session,
            PreferencesPersistence preferencesPersistence)
            throws IOException {
        Objects.requireNonNull(preferencesPersistence, "preferencesPersistence");
        var initialPrefs = ApplicationPreferences.defaults();
        try {
            initialPrefs = preferencesPersistence.load();
        } catch (PreferencesException ex) {
            OperationalFailure.report(LOG, Level.WARN, "Failed loading preferences; using defaults", ex);
        }
        return runInternal(input, output, session, preferencesPersistence, initialPrefs);
    }

    private static int runInternal(
            BufferedReader input,
            PrintWriter output,
            PlaySession session,
            PreferencesPersistence preferencesPersistence,
            ApplicationPreferences currentPreferences)
            throws IOException {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(preferencesPersistence, "preferencesPersistence");
        ApplicationPreferences preferences = currentPreferences;
        int maxLineChars = JsonBudget.COMMAND_LINE.maxBytes();
        while (true) {
            LineRead read = readBoundedLine(input, maxLineChars);
            switch (read) {
                case LineRead.EndOfStream() -> {
                    return 0;
                }
                case LineRead.Oversized() -> {
                    CommandOutcome outcome = HeadlessCommandDispatcher.syntheticRejection(
                            session,
                            RejectionReason.INVALID_TARGET,
                            "Command line exceeds maximum budget of " + maxLineChars + " bytes");
                    writeBoundedResponse(output, HeadlessProjectionSerialiser.serialiseOutcome(outcome));
                }
                case LineRead.Text(String line) -> {
                    if (line.isBlank()) {
                        continue;
                    }
                    HeadlessCommandDispatcher.LineResult response =
                            HeadlessCommandDispatcher.processLine(line, session, preferencesPersistence, preferences);
                    if (response.updatedPreferences() != null) {
                        preferences = response.updatedPreferences();
                    }
                    writeBoundedResponse(
                            output,
                            HeadlessProjectionSerialiser.serialiseOutcome(
                                    response.outcome(), response.advance(), response.saveSlotSummaries()));
                }
            }
        }
    }

    private static void writeBoundedResponse(PrintWriter output, String jsonLine) {
        // Enforce only the UTF-8 byte ceiling here to bound stdout lines without reparsing every response.
        int maxBytes = JsonBudget.COMMAND_RESPONSE.maxBytes();
        int utf8Bytes = jsonLine.getBytes(StandardCharsets.UTF_8).length;
        if (utf8Bytes > maxBytes) {
            throw new StrictJsonException("Headless JSON response size " + utf8Bytes + " exceeds budget " + maxBytes);
        }
        output.println(jsonLine);
        output.flush();
    }

    private sealed interface LineRead permits LineRead.EndOfStream, LineRead.Text, LineRead.Oversized {
        record EndOfStream() implements LineRead {}

        record Text(String value) implements LineRead {}

        record Oversized() implements LineRead {}
    }

    private static LineRead readBoundedLine(BufferedReader input, int maxChars) throws IOException {
        var buffer = new StringBuilder();
        boolean sawAny = false;
        boolean oversized = false;
        while (true) {
            int ch = input.read();
            if (ch == -1) {
                if (!sawAny) {
                    return new LineRead.EndOfStream();
                }
                return oversized ? new LineRead.Oversized() : new LineRead.Text(buffer.toString());
            }
            if (ch == '\n') {
                return oversized ? new LineRead.Oversized() : new LineRead.Text(buffer.toString());
            }
            if (ch == '\r') {
                input.mark(1);
                int next = input.read();
                if (next != '\n' && next != -1) {
                    input.reset();
                }
                return oversized ? new LineRead.Oversized() : new LineRead.Text(buffer.toString());
            }
            sawAny = true;
            if (!oversized) {
                if (buffer.length() >= maxChars) {
                    oversized = true;
                    buffer.setLength(0);
                } else {
                    buffer.append((char) ch);
                }
            }
        }
    }
}
