package org.openreunion.io.preferences;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.io.platform.UserDirectories;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MediaDirectoryPreference;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.preferences.WindowPreferences;

/**
 * Persists and loads {@link ApplicationPreferences} using strict closed-schema UTF-8 JSON and atomic replacement.
 *
 * <p>Resolves the default directory via {@link UserDirectories#configDirectory()}. Rejects oversized files, malformed
 * UTF-8, BOMs, unknown fields, invalid path syntax, or unsupported Improvement IDs with {@link PreferencesException}
 * without modifying existing files.
 */
public record PreferencesStore(Path preferencesFile) implements PreferencesPersistence {
    private static final int SCHEMA_VERSION = 1;
    static final int MAX_INVALID_BACKUPS = 3;
    private static final int MAX_QUARANTINE_COLLISION_ATTEMPTS = 64;
    private static final DateTimeFormatter BACKUP_TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    public static final int MAX_PREFERENCES_BYTES = JsonBudget.PREFERENCES.maxBytes();
    private static final Set<String> SUPPORTED_LANGUAGES = Set.copyOf(TextCatalogueLoader.bundledLocales());

    private record InvalidBackupEntry(Path path, String timestamp, int suffix) {}

    /** Creates a store bound to an explicit preferences file path. */
    public PreferencesStore(Path preferencesFile) {
        this.preferencesFile = Objects.requireNonNull(preferencesFile, "preferencesFile");
    }

    /** Creates a store at the resolved user configuration directory. */
    public static PreferencesStore defaultStore() {
        return new PreferencesStore(defaultPreferencesDirectory().resolve("preferences.json"));
    }

    /** Resolves the OS-appropriate user configuration directory via {@link UserDirectories#configDirectory()}. */
    public static Path defaultPreferencesDirectory() {
        return UserDirectories.configDirectory();
    }

    /**
     * Loads preferences from disk, returning {@link ApplicationPreferences#defaults()} when no file exists yet.
     *
     * <p>Throws {@link PreferencesException} on unreadable/oversized files, invalid UTF-8/BOM, malformed JSON, unknown
     * fields, invalid scalar ranges or paths, unsupported languages, or unknown Improvement identifiers.
     */
    @Override
    public ApplicationPreferences load() {
        if (!Files.exists(preferencesFile, LinkOption.NOFOLLOW_LINKS)) {
            return ApplicationPreferences.defaults();
        }
        byte[] rawBytes = readBoundedBytes();
        PreferencesDto dto;
        try {
            dto = StrictJson.readStrict(rawBytes, PreferencesDto.class, JsonBudget.PREFERENCES, NullPolicy.FORBID_ALL);
        } catch (StrictJsonException ex) {
            throw new PreferencesException("Malformed preferences JSON: " + ex.getMessage(), ex);
        }

        int schemaVersion = requireField(dto.schemaVersion(), "preferences.schemaVersion");
        if (schemaVersion != SCHEMA_VERSION) {
            throw new PreferencesException("Unsupported preferences schemaVersion: " + schemaVersion);
        }

        MediaDirectoryPreference mediaDir = new MediaDirectoryPreference.Unset();
        if (dto.mediaDirectory() != null) {
            if (dto.mediaDirectory().isBlank()) {
                throw new PreferencesException("preferences.mediaDirectory must be a non-blank string");
            }
            try {
                mediaDir = new MediaDirectoryPreference.Remembered(Path.of(dto.mediaDirectory()));
            } catch (InvalidPathException ex) {
                throw new PreferencesException("preferences.mediaDirectory is not a valid filesystem path", ex);
            }
        }

        WindowDto windowDto = requireField(dto.window(), "preferences.window");
        AudioDto audioDto = requireField(dto.audio(), "preferences.audio");
        String language = requireSupportedLanguage(requireField(dto.language(), "preferences.language"));

        List<String> enabledIds = requireField(dto.improvements(), "preferences.improvements");
        WindowPreferences window;
        AudioPreferences audio;
        ImprovementSelections improvements;
        try {
            ScalingMode scalingMode =
                    ScalingMode.fromStableId(requireField(windowDto.scalingMode(), "preferences.window.scalingMode"));
            window = new WindowPreferences(
                    requireField(windowDto.width(), "preferences.window.width"),
                    requireField(windowDto.height(), "preferences.window.height"),
                    requireField(windowDto.maximized(), "preferences.window.maximized"),
                    scalingMode);
            int musicTrack = requireField(audioDto.musicTrack(), "preferences.audio.musicTrack");
            MusicFormat musicFormat =
                    MusicFormat.fromStableId(requireField(audioDto.musicFormat(), "preferences.audio.musicFormat"));
            boolean musicDspEnabled = requireField(audioDto.musicDspEnabled(), "preferences.audio.musicDspEnabled");
            audio = new AudioPreferences(
                    requireField(audioDto.musicVolume(), "preferences.audio.musicVolume"),
                    requireField(audioDto.effectsVolume(), "preferences.audio.effectsVolume"),
                    requireField(audioDto.muted(), "preferences.audio.muted"),
                    musicTrack,
                    musicFormat,
                    musicDspEnabled);
            improvements = ImprovementSelections.fromStableIds(enabledIds);
            boolean introSeen = requireField(dto.introSeen(), "preferences.introSeen");
            return new ApplicationPreferences(mediaDir, window, audio, language, improvements, introSeen);
        } catch (IllegalArgumentException ex) {
            throw new PreferencesException("Invalid preferences configuration: " + ex.getMessage(), ex);
        }
    }

    @Override
    public PreferencesLoadOutcome loadWithRecovery() {
        return loadWithRecovery(Clock.systemUTC());
    }

    PreferencesLoadOutcome loadWithRecovery(Clock clock) {
        Objects.requireNonNull(clock, "clock");
        try {
            return new PreferencesLoadOutcome.Loaded(load());
        } catch (PreferencesException ex) {
            if (ex.failureKind() != PreferencesException.FailureKind.CONTENT_OR_SCHEMA) {
                return new PreferencesLoadOutcome.UnreadablePreserved(ApplicationPreferences.defaults(), ex);
            }
            Path absoluteFile = preferencesFile.toAbsolutePath();
            Path parent = absoluteFile.getParent();
            Path fileNamePath = absoluteFile.getFileName();
            if (parent == null || fileNamePath == null) {
                return new PreferencesLoadOutcome.UnreadablePreserved(ApplicationPreferences.defaults(), ex);
            }
            try {
                BasicFileAttributes attrs =
                        Files.readAttributes(absoluteFile, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attrs.isSymbolicLink() || !attrs.isRegularFile()) {
                    return new PreferencesLoadOutcome.UnreadablePreserved(ApplicationPreferences.defaults(), ex);
                }
            } catch (IOException ioEx) {
                ex.addSuppressed(ioEx);
                return new PreferencesLoadOutcome.UnreadablePreserved(ApplicationPreferences.defaults(), ex);
            }

            String fileName = fileNamePath.toString();
            Path backupPath;
            try {
                backupPath = quarantineInvalidFile(absoluteFile, parent, fileName, clock);
            } catch (IOException | RuntimeException quarantineEx) {
                ex.addSuppressed(quarantineEx);
                return new PreferencesLoadOutcome.UnreadablePreserved(ApplicationPreferences.defaults(), ex);
            }

            ApplicationPreferences defaults = ApplicationPreferences.defaults();
            try {
                save(defaults);
            } catch (PreferencesException saveEx) {
                ex.addSuppressed(saveEx);
                restoreQuarantinedFileBestEffort(backupPath, absoluteFile, parent, ex);
                return new PreferencesLoadOutcome.UnreadablePreserved(defaults, ex);
            }

            pruneInvalidBackups(parent, fileName, backupPath);
            return new PreferencesLoadOutcome.QuarantinedAndReset(
                    defaults, backupPath.getFileName().toString(), ex);
        }
    }

    private static void restoreQuarantinedFileBestEffort(
            Path backupPath, Path originalFile, Path parent, PreferencesException primary) {
        try {
            if (!Files.exists(originalFile, LinkOption.NOFOLLOW_LINKS)) {
                Files.move(backupPath, originalFile);
                syncDirectoryBestEffort(parent);
            }
        } catch (IOException | RuntimeException rollbackEx) {
            primary.addSuppressed(rollbackEx);
        }
    }

    private static Path quarantineInvalidFile(Path source, Path parent, String fileName, Clock clock)
            throws IOException {
        String baseName = fileName + ".invalid-" + BACKUP_TIMESTAMP_FORMAT.format(clock.instant());
        IOException lastFailure = null;
        for (int attempt = 0; attempt <= MAX_QUARANTINE_COLLISION_ATTEMPTS; attempt++) {
            String candidateName = attempt == 0 ? baseName : baseName + "-" + attempt;
            Path candidate = parent.resolve(candidateName);
            if (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            if (tryHardLinkAndDelete(source, candidate)) {
                syncDirectoryBestEffort(parent);
                return candidate;
            }
            if (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            try {
                // Deliberately omit REPLACE_EXISTING and ATOMIC_MOVE so POSIX rename(2) never overwrites a backup.
                Files.move(source, candidate);
                syncDirectoryBestEffort(parent);
                return candidate;
            } catch (FileAlreadyExistsException ex) {
                lastFailure = ex;
            }
        }
        throw new IOException("Unable to find unused quarantine backup filename for " + fileName, lastFailure);
    }

    private static boolean tryHardLinkAndDelete(Path source, Path candidate) throws IOException {
        try {
            Files.createLink(candidate, source);
        } catch (FileAlreadyExistsException _) {
            return false;
        } catch (UnsupportedOperationException | SecurityException | IOException _) {
            return false;
        }
        try {
            Files.delete(source);
            return true;
        } catch (IOException deleteEx) {
            try {
                Files.deleteIfExists(candidate);
            } catch (IOException cleanupEx) {
                if (cleanupEx != deleteEx) {
                    deleteEx.addSuppressed(cleanupEx);
                }
            }
            throw deleteEx;
        }
    }

    private static void pruneInvalidBackups(Path parent, String fileName, Path pinnedBackup) {
        Pattern backupPattern =
                Pattern.compile("^" + Pattern.quote(fileName) + "\\.invalid-(\\d{8}T\\d{6}Z)(?:-([1-9]\\d*))?$");
        List<InvalidBackupEntry> entries = new ArrayList<>();
        try (var stream = Files.newDirectoryStream(parent)) {
            for (Path child : stream) {
                Path childName = child.getFileName();
                if (childName == null) {
                    continue;
                }
                Matcher matcher = backupPattern.matcher(childName.toString());
                if (!matcher.matches()) {
                    continue;
                }
                try {
                    BasicFileAttributes attrs =
                            Files.readAttributes(child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (attrs.isSymbolicLink() || !attrs.isRegularFile()) {
                        continue;
                    }
                } catch (IOException _) {
                    continue;
                }
                String suffixText = matcher.group(2);
                int suffix = 0;
                if (suffixText != null) {
                    try {
                        suffix = Integer.parseInt(suffixText);
                    } catch (NumberFormatException _) {
                        continue;
                    }
                }
                entries.add(new InvalidBackupEntry(child, matcher.group(1), suffix));
            }
        } catch (IOException _) {
            return;
        }
        entries.sort(Comparator.comparing(InvalidBackupEntry::timestamp)
                .reversed()
                .thenComparing(
                        Comparator.comparingInt(InvalidBackupEntry::suffix).reversed()));

        int kept = 1; // Always retain the newly created backup even if the wall clock moved backwards.
        for (InvalidBackupEntry entry : entries) {
            if (isSameFilePath(entry.path(), pinnedBackup)) {
                continue;
            }
            if (kept < MAX_INVALID_BACKUPS) {
                kept++;
                continue;
            }
            try {
                Files.deleteIfExists(entry.path());
            } catch (IOException _) {
                // Pruning is best-effort and must not turn a successful recovery into a startup failure.
            }
        }
    }

    private static boolean isSameFilePath(Path first, Path second) {
        return first.toAbsolutePath().normalize().equals(second.toAbsolutePath().normalize());
    }

    private static void syncDirectoryBestEffort(Path directory) {
        try (var dirChannel = FileChannel.open(directory, StandardOpenOption.READ)) {
            dirChannel.force(true);
        } catch (IOException _) {
            // Directory fsync is best-effort across host filesystems.
        }
    }

    /**
     * Atomically writes {@code preferences} as UTF-8 JSON to disk via an exclusive temporary file and fsync.
     *
     * <p>Rejects unsupported languages with {@link PreferencesException} and leaves any previous preferences file
     * intact if validation, encoding, or replacement fails.
     */
    @Override
    public void save(ApplicationPreferences preferences) {
        Objects.requireNonNull(preferences, "preferences");
        requireSupportedLanguage(preferences.language());
        Path parent = preferencesFile.toAbsolutePath().getParent();
        if (parent == null) {
            throw new PreferencesException("Preferences file has no parent directory: " + preferencesFile);
        }
        try {
            Files.createDirectories(parent);
        } catch (IOException ex) {
            throw new PreferencesException("Failed to create preferences directory: " + parent, ex);
        }

        String mediaPath = null;
        if (preferences.mediaDirectory() instanceof MediaDirectoryPreference.Remembered(Path directory)) {
            mediaPath = directory.toString();
        }
        var dto = new PreferencesDto(
                SCHEMA_VERSION,
                mediaPath,
                new WindowDto(
                        preferences.window().width(),
                        preferences.window().height(),
                        preferences.window().maximised(),
                        preferences.window().scalingMode().stableId()),
                new AudioDto(
                        preferences.audio().musicVolume(),
                        preferences.audio().effectsVolume(),
                        preferences.audio().muted(),
                        preferences.audio().musicTrack(),
                        preferences.audio().musicFormat().stableId(),
                        preferences.audio().musicDspEnabled()),
                preferences.language(),
                preferences.defaultImprovements().enabledIds(),
                preferences.introSeen());

        byte[] encoded;
        try {
            String json = StrictJson.writePrettyJson(dto) + "\n";
            encoded = json.getBytes(StandardCharsets.UTF_8);
        } catch (StrictJsonException ex) {
            throw new PreferencesException("Failed to serialise preferences", ex);
        }

        Path tempFile = null;
        try {
            tempFile = Files.createTempFile(parent, "preferences-", ".tmp");
            try (var channel =
                    FileChannel.open(tempFile, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                var buf = ByteBuffer.wrap(encoded);
                while (buf.hasRemaining()) {
                    channel.write(buf);
                }
                channel.force(true);
            }
            try {
                Files.move(
                        tempFile, preferencesFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException _) {
                Files.move(tempFile, preferencesFile, StandardCopyOption.REPLACE_EXISTING);
            }
            tempFile = null;
            syncDirectoryBestEffort(parent);
        } catch (IOException ex) {
            throw new PreferencesException(
                    "Failed to write preferences file: " + preferencesFile,
                    ex,
                    PreferencesException.FailureKind.IO_ERROR);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException _) {
                    // Preserve primary failure.
                }
            }
        }
    }

    private byte[] readBoundedBytes() {
        try {
            BasicFileAttributes attrs =
                    Files.readAttributes(preferencesFile, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attrs.isSymbolicLink() || !attrs.isRegularFile()) {
                throw new PreferencesException(
                        "Preferences path is not a regular file", PreferencesException.FailureKind.NON_REGULAR_FILE);
            }
            if (attrs.size() > MAX_PREFERENCES_BYTES) {
                throw new PreferencesException(
                        "Preferences file exceeds maximum size of " + MAX_PREFERENCES_BYTES + " bytes",
                        PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
            }
            byte[] buffer = new byte[MAX_PREFERENCES_BYTES];
            int offset = 0;
            try (InputStream in = Files.newInputStream(preferencesFile, LinkOption.NOFOLLOW_LINKS)) {
                while (offset < buffer.length) {
                    int read = in.read(buffer, offset, buffer.length - offset);
                    if (read < 0) {
                        return Arrays.copyOf(buffer, offset);
                    }
                    offset += read;
                }
                if (in.read() != -1) {
                    throw new PreferencesException(
                            "Preferences file exceeds maximum size of " + MAX_PREFERENCES_BYTES + " bytes",
                            PreferencesException.FailureKind.CONTENT_OR_SCHEMA);
                }
                return buffer;
            }
        } catch (IOException ex) {
            throw new PreferencesException(
                    "Failed to read preferences file: " + preferencesFile,
                    ex,
                    PreferencesException.FailureKind.IO_ERROR);
        }
    }

    private static String requireSupportedLanguage(String language) {
        if (!SUPPORTED_LANGUAGES.contains(language)) {
            throw new PreferencesException("Unsupported preferences language: '" + language + "'");
        }
        return language;
    }

    private static <T> T requireField(T value, String fieldName) {
        if (value == null) {
            throw new PreferencesException(fieldName + " is required");
        }
        return value;
    }

    record PreferencesDto(
            Integer schemaVersion,
            String mediaDirectory,
            WindowDto window,
            AudioDto audio,
            String language,
            List<String> improvements,
            Boolean introSeen) {}

    record WindowDto(Integer width, Integer height, Boolean maximized, String scalingMode) {}

    record AudioDto(
            Integer musicVolume,
            Integer effectsVolume,
            Boolean muted,
            Integer musicTrack,
            String musicFormat,
            Boolean musicDspEnabled) {}
}
