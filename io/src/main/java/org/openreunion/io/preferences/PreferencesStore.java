package org.openreunion.io.preferences;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.preferences.ApplicationPreferences;

/**
 * Package-private composition root combining {@link AtomicPreferencesFile}, {@link PreferencesJsonCodec}, and
 * {@link InvalidFileQuarantine} behind {@link PreferencesPersistence}.
 */
final class PreferencesStore implements PreferencesPersistence {
    private final AtomicPreferencesFile file;
    private final PreferencesJsonCodec codec;
    private final InvalidFileQuarantine quarantine;

    private PreferencesStore(AtomicPreferencesFile file, PreferencesJsonCodec codec, InvalidFileQuarantine quarantine) {
        this.file = Objects.requireNonNull(file, "file");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.quarantine = Objects.requireNonNull(quarantine, "quarantine");
    }

    static PreferencesStore create(Path preferencesFile) {
        return create(preferencesFile, Clock.systemUTC());
    }

    static PreferencesStore create(Path preferencesFile, Clock clock) {
        return new PreferencesStore(
                new AtomicPreferencesFile(preferencesFile),
                new PreferencesJsonCodec(),
                new InvalidFileQuarantine(clock, InvalidFileQuarantine.MAX_INVALID_BACKUPS));
    }

    @Override
    public Optional<Path> configDirectory() {
        return file.parentDirectory();
    }

    @Override
    public ApplicationPreferences load() {
        if (!file.existsNoFollow()) {
            return ApplicationPreferences.defaults();
        }
        return codec.decode(file.readBoundedBytes());
    }

    @Override
    public void save(ApplicationPreferences preferences) {
        file.writeAtomically(codec.encode(preferences));
    }

    @Override
    public PreferencesLoadReport open() {
        try {
            return new PreferencesLoadReport.Loaded(load(), PreferencesWriter.direct(this));
        } catch (PreferencesException ex) {
            if (ex.failureKind() != PreferencesException.FailureKind.CONTENT_OR_SCHEMA) {
                return preservedReport(ex);
            }
            Path absoluteFile = file.absoluteFile();
            Path parent = absoluteFile.getParent();
            Path fileNamePath = absoluteFile.getFileName();
            if (parent == null || fileNamePath == null) {
                return preservedReport(ex);
            }

            Path backupPath;
            try {
                backupPath = quarantine.quarantine(absoluteFile);
            } catch (IOException | RuntimeException quarantineEx) {
                ex.addSuppressed(quarantineEx);
                return preservedReport(ex);
            }

            ApplicationPreferences defaults = ApplicationPreferences.defaults();
            try {
                save(defaults);
            } catch (PreferencesException saveEx) {
                ex.addSuppressed(saveEx);
                quarantine.restoreBestEffort(backupPath, absoluteFile, ex);
                return preservedReport(ex);
            }

            quarantine.pruneOldBackups(parent, fileNamePath.toString(), backupPath);
            return new PreferencesLoadReport.QuarantinedAndReset(
                    defaults,
                    PreferencesWriter.direct(this),
                    backupPath.getFileName().toString(),
                    PreferencesJsonCodec.summariseFailure(ex),
                    ex);
        }
    }

    private PreferencesLoadReport.UnreadablePreserved preservedReport(PreferencesException cause) {
        PreferencesWriter locked = configDirectory()
                .map(PreferencesWriter::preservedReadOnly)
                .orElseGet(PreferencesWriter::preservedReadOnly);
        return new PreferencesLoadReport.UnreadablePreserved(ApplicationPreferences.defaults(), locked, cause);
    }
}
