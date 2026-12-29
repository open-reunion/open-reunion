package org.openreunion.desktop;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntPredicate;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Persists custom 19-character {@code CHARSET1.PIC} manual save-slot titles outside native campaign saves.
 *
 * <p>Uses {@code slot-labels.json} with atomic file replacement and POSIX {@code 0600} permissions when backed by a
 * configuration directory, or stays strictly in memory for ephemeral test sessions.
 */
final class SaveSlotLabelStore {
    static final int MAX_LABEL_LENGTH = 19;
    private static final Logger LOG = LoggerFactory.getLogger(SaveSlotLabelStore.class);
    private static final int SCHEMA_VERSION = 1;
    private static final String FILE_NAME = "slot-labels.json";
    private static final Map<String, Integer> VALID_SLOT_KEYS = createValidSlotKeys();
    private static final Set<PosixFilePermission> OWNER_ONLY = UnmodifiableEnumSet.builder(PosixFilePermission.class)
            .add(PosixFilePermission.OWNER_READ)
            .add(PosixFilePermission.OWNER_WRITE)
            .build();

    private static Map<String, Integer> createValidSlotKeys() {
        var keys = new LinkedHashMap<String, Integer>();
        for (int s = SaveSlot.ManualSlot.MIN_SLOT; s <= SaveSlot.ManualSlot.MAX_SLOT; s++) {
            keys.put(Integer.toString(s), s);
        }
        return Map.copyOf(keys);
    }

    private final Path filePath;
    private TextCatalogue textCatalogue;
    private final Map<Integer, String> labels;
    private long version;

    private record LabelFile(Object key, long size, FileTime modified, FileTime changed) {}

    private LabelFile lastFile;

    private static LabelFile identify(Path path) {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        try {
            var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile() || attributes.fileKey() == null) {
                return null;
            }
            FileTime modified = attributes.lastModifiedTime();
            FileTime changed =
                    path.getFileSystem().supportedFileAttributeViews().contains("unix")
                            ? (FileTime) Files.getAttribute(path, "unix:ctime", LinkOption.NOFOLLOW_LINKS)
                            : modified;
            return new LabelFile(attributes.fileKey(), attributes.size(), modified, changed);
        } catch (IOException | SecurityException | UnsupportedOperationException _) {
            // An unreliable identity cannot justify reusing the previous labels.
            return null;
        }
    }

    /** Refreshes externally replaced titles only while the Disk list is visible. */
    synchronized void refresh() {
        if (filePath == null) {
            return;
        }
        var current = identify(filePath);
        if (current != null && current.equals(lastFile)) {
            return;
        }
        var updated = loadExisting(filePath);
        lastFile = current;
        if (!labels.equals(updated)) {
            labels.clear();
            labels.putAll(updated);
            version++;
        }
    }

    private SaveSlotLabelStore(Path filePath, TextCatalogue textCatalogue, Map<Integer, String> initialLabels) {
        this.filePath = filePath;
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
        this.labels = new LinkedHashMap<>(initialLabels);
    }

    /** Creates an in-memory label store using the default English {@link TextCatalogue}. */
    static SaveSlotLabelStore inMemory() {
        return inMemory(TextCatalogueLoader.loadEnglish());
    }

    /** Creates an in-memory label store for isolated or ephemeral sessions. */
    static SaveSlotLabelStore inMemory(TextCatalogue textCatalogue) {
        return new SaveSlotLabelStore(null, textCatalogue, Map.of());
    }

    /** Loads or initialises {@code slot-labels.json} inside {@code configDirectory} with English defaults. */
    static SaveSlotLabelStore forDirectory(Path configDirectory) {
        return forDirectory(configDirectory, TextCatalogueLoader.loadEnglish());
    }

    /** Loads or initialises {@code slot-labels.json} inside {@code configDirectory}. */
    static SaveSlotLabelStore forDirectory(Path configDirectory, TextCatalogue textCatalogue) {
        Objects.requireNonNull(configDirectory, "configDirectory");
        Path file = configDirectory.normalize().resolve(FILE_NAME);
        var store = new SaveSlotLabelStore(file, textCatalogue, Map.of());
        store.refresh();
        return store;
    }

    /** Updates the {@link TextCatalogue} used for default slot labels on subsequent reads. */
    synchronized void setTextCatalogue(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
        version++;
    }

    /** Returns the localised label for an empty save slot. */
    synchronized String emptySlotLabel() {
        return textCatalogue.get(TextKey.DISK_EMPTY_SLOT);
    }

    /** Formats a single-line 19-character display label for manual slot {@code slot1To12}. */
    synchronized String labelFor(int slot1To12, SaveSlotSummary summary) {
        return labelFor(slot1To12, summary, textCatalogue);
    }

    /** Formats a single-line 19-character display label for manual slot {@code slot1To12} using {@code catalogue}. */
    synchronized String labelFor(int slot1To12, SaveSlotSummary summary, TextCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        validateSlotIndex(slot1To12);
        return switch (summary) {
            case SaveSlotSummary.Occupied _ -> {
                String custom = labels.get(slot1To12);
                if (custom != null && !custom.isBlank()) {
                    yield custom;
                }
                yield catalogue.format(TextKey.DISK_SAVE_SLOT, Map.of("slot", slot1To12));
            }
            case SaveSlotSummary.Corrupt _ -> catalogue.get(TextKey.DISK_CORRUPT_SLOT);
            case SaveSlotSummary.Empty _ -> catalogue.get(TextKey.DISK_EMPTY_SLOT);
            case null -> catalogue.get(TextKey.DISK_EMPTY_SLOT);
        };
    }

    /** Returns the custom saved label for {@code slot1To12}, if recorded. */
    synchronized Optional<String> customLabel(int slot1To12) {
        validateSlotIndex(slot1To12);
        return Optional.ofNullable(labels.get(slot1To12));
    }

    /** Sanitises, records, and atomically persists {@code rawLabel} for manual slot {@code slot1To12}. */
    synchronized void setLabel(int slot1To12, String rawLabel) {
        validateSlotIndex(slot1To12);
        String sanitised = sanitiseLabel(rawLabel);
        if (sanitised.isEmpty()) {
            labels.remove(slot1To12);
        } else {
            labels.put(slot1To12, sanitised);
        }
        version++;
        persistIfConfigured();
    }

    /** Returns a monotonically increasing revision incremented on every label update. */
    synchronized long version() {
        return version;
    }

    /** Sanitises a manual label to at most {@value #MAX_LABEL_LENGTH} display cells. */
    static String sanitiseLabel(String rawLabel) {
        return sanitise(rawLabel, SaveSlotLabelStore::isAllowedLabelChar);
    }

    static String sanitiseDiscoveryName(String name) {
        return sanitise(name, SaveSlotLabelStore::isAllowedInputChar);
    }

    private static byte[] readBoundedBytes(Path filePath) throws IOException {
        int maxBytes = JsonBudget.PREFERENCES.maxBytes();
        BasicFileAttributes attrs =
                Files.readAttributes(filePath, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attrs.isSymbolicLink() || !attrs.isRegularFile()) {
            return null;
        }
        if (attrs.size() > maxBytes) {
            LOG.warn(
                    "Ignoring slot-labels.json ({}) exceeding maximum size of {} bytes",
                    filePath.getFileName(),
                    maxBytes);
            return null;
        }
        try (InputStream input = Files.newInputStream(filePath, LinkOption.NOFOLLOW_LINKS)) {
            return readBoundedStream(input, filePath, maxBytes);
        } catch (UnsupportedOperationException _) {
            // Some providers support no-follow attributes but reject the open option.
            if (!Files.isRegularFile(filePath, LinkOption.NOFOLLOW_LINKS)) {
                return null;
            }
            try (InputStream input = Files.newInputStream(filePath)) {
                return readBoundedStream(input, filePath, maxBytes);
            }
        }
    }

    private static byte[] readBoundedStream(InputStream input, Path filePath, int maxBytes) throws IOException {
        byte[] buffer = new byte[maxBytes];
        int offset = 0;
        while (offset < buffer.length) {
            int read = input.read(buffer, offset, buffer.length - offset);
            if (read < 0) {
                return Arrays.copyOf(buffer, offset);
            }
            offset += read;
        }
        if (input.read() != -1) {
            LOG.warn(
                    "Ignoring slot-labels.json ({}) exceeding maximum size of {} bytes",
                    filePath.getFileName(),
                    maxBytes);
            return null;
        }
        return buffer;
    }

    private static String sanitise(String rawLabel, IntPredicate allowed) {
        if (rawLabel == null || rawLabel.isEmpty()) {
            return "";
        }
        var out = new StringBuilder(MAX_LABEL_LENGTH);
        for (int i = 0; i < rawLabel.length() && out.length() < MAX_LABEL_LENGTH; i++) {
            char ch = rawLabel.charAt(i);
            if (allowed.test(ch)) {
                out.append(ch);
            }
        }
        return out.toString().stripTrailing();
    }

    /** Returns {@code true} when {@code ch} is permitted in manual save names. */
    static boolean isAllowedLabelChar(int ch) {
        return isAllowedInputChar(ch) || "-_.'()".indexOf(ch) >= 0;
    }

    static boolean isAllowedInputChar(int ch) {
        return ch == ' ' || (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9');
    }

    private void persistIfConfigured() {
        if (filePath == null) {
            return;
        }
        var stringKeys = new LinkedHashMap<String, String>();
        for (int s = SaveSlot.ManualSlot.MIN_SLOT; s <= SaveSlot.ManualSlot.MAX_SLOT; s++) {
            String value = labels.get(s);
            if (value != null && !value.isEmpty()) {
                stringKeys.put(Integer.toString(s), value);
            }
        }
        byte[] encoded = StrictJson.writePrettyJson(new SlotLabelsFile(SCHEMA_VERSION, stringKeys))
                .concat("\n")
                .getBytes(StandardCharsets.UTF_8);
        try {
            Path parent = filePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = filePath.resolveSibling(FILE_NAME + ".tmp");
            Files.write(tmp, encoded);
            applyOwnerOnlyPermissions(tmp);
            try {
                Files.move(tmp, filePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException _) {
                Files.move(tmp, filePath, StandardCopyOption.REPLACE_EXISTING);
            }
            applyOwnerOnlyPermissions(filePath);
            lastFile = identify(filePath);
        } catch (IOException ex) {
            LOG.warn("Unable to persist save slot labels: {}", ex.getMessage());
        }
    }

    private static Map<Integer, String> loadExisting(Path filePath) {
        var loaded = new LinkedHashMap<Integer, String>();
        if (!Files.isRegularFile(filePath, LinkOption.NOFOLLOW_LINKS)) {
            return loaded;
        }
        try {
            byte[] bytes = readBoundedBytes(filePath);
            if (bytes == null) {
                return loaded;
            }
            SlotLabelsFile file =
                    StrictJson.readStrict(bytes, SlotLabelsFile.class, JsonBudget.PREFERENCES, NullPolicy.FORBID_ALL);
            if (file.schemaVersion() == null || file.schemaVersion() != SCHEMA_VERSION) {
                LOG.warn(
                        "Ignoring slot-labels.json ({}) with unsupported schemaVersion: {}",
                        filePath.getFileName(),
                        file.schemaVersion());
                return loaded;
            }
            if (file.slots() == null) {
                LOG.warn("Ignoring slot-labels.json ({}) with missing slots object", filePath.getFileName());
                return loaded;
            }
            var parsed = new LinkedHashMap<Integer, String>();
            for (var entry : file.slots().entrySet()) {
                Integer slot = VALID_SLOT_KEYS.get(entry.getKey());
                if (slot == null) {
                    LOG.warn(
                            "Ignoring slot-labels.json ({}) with invalid slot key: {}",
                            filePath.getFileName(),
                            entry.getKey());
                    return loaded;
                }
                String sanitised = sanitiseLabel(entry.getValue());
                if (!sanitised.isEmpty()) {
                    parsed.put(slot, sanitised);
                }
            }
            return parsed;
        } catch (RuntimeException | IOException ex) {
            LOG.warn("Ignoring unreadable slot-labels.json ({}): {}", filePath.getFileName(), ex.getMessage());
        }
        return loaded;
    }

    private static void applyOwnerOnlyPermissions(Path path) {
        try {
            Files.setPosixFilePermissions(path, OWNER_ONLY);
        } catch (UnsupportedOperationException | IOException _) {
            // Non-POSIX filesystems ignore POSIX mode enforcement.
        }
    }

    private static void validateSlotIndex(int slot1To12) {
        if (slot1To12 < SaveSlot.ManualSlot.MIN_SLOT || slot1To12 > SaveSlot.ManualSlot.MAX_SLOT) {
            throw new IllegalArgumentException("Slot index out of 1..12 range: " + slot1To12);
        }
    }

    record SlotLabelsFile(Integer schemaVersion, Map<String, String> slots) {}
}
