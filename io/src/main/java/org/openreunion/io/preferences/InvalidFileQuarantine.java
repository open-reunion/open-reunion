package org.openreunion.io.preferences;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Non-clobbering sibling quarantine and bounded retention pruning for invalid regular preferences files.
 *
 * <p>Has zero knowledge of JSON, schemas, or preferences contents.
 */
final class InvalidFileQuarantine {
    static final int MAX_INVALID_BACKUPS = 3;
    private static final int MAX_QUARANTINE_COLLISION_ATTEMPTS = 64;
    private static final DateTimeFormatter BACKUP_TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private record BackupEntry(Path path, String timestamp, int suffix) {}

    private final Clock clock;
    private final int maxBackups;

    InvalidFileQuarantine() {
        this(Clock.systemUTC(), MAX_INVALID_BACKUPS);
    }

    InvalidFileQuarantine(Clock clock, int maxBackups) {
        this.clock = Objects.requireNonNull(clock, "clock");
        if (maxBackups < 1) {
            throw new IllegalArgumentException("maxBackups must be at least 1: " + maxBackups);
        }
        this.maxBackups = maxBackups;
    }

    Path quarantine(Path absoluteFile) throws IOException {
        Objects.requireNonNull(absoluteFile, "absoluteFile");
        Path parent = absoluteFile.getParent();
        Path fileNamePath = absoluteFile.getFileName();
        if (parent == null || fileNamePath == null) {
            throw new IOException("Preferences path has no parent directory or file name");
        }
        BasicFileAttributes attrs =
                Files.readAttributes(absoluteFile, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attrs.isSymbolicLink() || !attrs.isRegularFile()) {
            throw new IOException("Refusing to quarantine non-regular preferences path");
        }

        String fileName = fileNamePath.toString();
        String baseName = fileName + ".invalid-" + BACKUP_TIMESTAMP_FORMAT.format(clock.instant());
        IOException lastFailure = null;
        for (int attempt = 0; attempt <= MAX_QUARANTINE_COLLISION_ATTEMPTS; attempt++) {
            String candidateName = attempt == 0 ? baseName : baseName + "-" + attempt;
            Path candidate = parent.resolve(candidateName);
            if (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            if (tryHardLinkAndDelete(absoluteFile, candidate)) {
                AtomicPreferencesFile.syncDirectoryBestEffort(parent);
                return candidate;
            }
            if (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            try {
                // Deliberately omit REPLACE_EXISTING and ATOMIC_MOVE so POSIX rename(2) never overwrites a backup.
                Files.move(absoluteFile, candidate);
                AtomicPreferencesFile.syncDirectoryBestEffort(parent);
                return candidate;
            } catch (FileAlreadyExistsException ex) {
                lastFailure = ex;
            }
        }
        throw new IOException("Unable to find unused quarantine backup filename for " + fileName, lastFailure);
    }

    void restoreBestEffort(Path backupPath, Path originalFile, PreferencesException primary) {
        Objects.requireNonNull(backupPath, "backupPath");
        Objects.requireNonNull(originalFile, "originalFile");
        Objects.requireNonNull(primary, "primary");
        try {
            if (!Files.exists(originalFile, LinkOption.NOFOLLOW_LINKS)) {
                Files.move(backupPath, originalFile);
                Path parent = originalFile.getParent();
                if (parent != null) {
                    AtomicPreferencesFile.syncDirectoryBestEffort(parent);
                }
            }
        } catch (IOException | RuntimeException rollbackEx) {
            primary.addSuppressed(rollbackEx);
        }
    }

    void pruneOldBackups(Path parent, String fileName, Path pinnedBackup) {
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(pinnedBackup, "pinnedBackup");
        Pattern backupPattern =
                Pattern.compile("^" + Pattern.quote(fileName) + "\\.invalid-(\\d{8}T\\d{6}Z)(?:-([1-9]\\d*))?$");
        List<BackupEntry> entries = new ArrayList<>();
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
                entries.add(new BackupEntry(child, matcher.group(1), suffix));
            }
        } catch (IOException _) {
            return;
        }
        entries.sort(Comparator.comparing(BackupEntry::timestamp)
                .reversed()
                .thenComparing(Comparator.comparingInt(BackupEntry::suffix).reversed()));

        int kept = 1; // Always retain the newly created backup even if the wall clock moved backwards.
        for (BackupEntry entry : entries) {
            if (isSameFilePath(entry.path(), pinnedBackup)) {
                continue;
            }
            if (kept < maxBackups) {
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

    private static boolean isSameFilePath(Path first, Path second) {
        return first.toAbsolutePath().normalize().equals(second.toAbsolutePath().normalize());
    }
}
