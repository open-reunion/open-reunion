package org.openreunion.io.i18n;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextInterpolator;
import org.openreunion.i18n.TextKey;
import org.openreunion.i18n.TextSlotSpec;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Strict loader and validator for localised {@link TextCatalogue} JSON bundles backed by {@link StrictJson}.
 *
 * <p>Validates UTF-8 without BOM, schema version {@code 1}, exact 1:1 key coverage against {@link TextKey#values()},
 * single-line string versus multi-line array cardinality, absence of pipe ({@code |}) delimiters inside
 * {@link TextSlotSpec.InGame6x8} entries, and exact placeholder syntax and set parity.
 */
public final class TextCatalogueLoader {
    public static final int SUPPORTED_SCHEMA_VERSION = 1;
    public static final String ENGLISH_RESOURCE = "/org/openreunion/i18n/en.json";
    public static final String CLASSIC_ENGLISH_RESOURCE = "/org/openreunion/i18n/en-classic.json";

    private static final Logger LOG = LoggerFactory.getLogger(TextCatalogueLoader.class);
    private static final List<String> BUNDLED_LOCALES = List.of("en", "en-classic");
    private static final Set<String> BUNDLED_LOCALE_SET = Set.copyOf(BUNDLED_LOCALES);
    private static final int READ_BUFFER_BYTES = 8192;
    private static final ConcurrentHashMap<String, TextCatalogue> CACHED_BUNDLED = new ConcurrentHashMap<>();

    /** Returns the ordered list of bundled locale identifiers shipped with Open Reunion. */
    public static List<String> bundledLocales() {
        return BUNDLED_LOCALES;
    }

    record TextCatalogueBundleDto(Integer schemaVersion, String locale, Map<String, Object> entries) {}

    private TextCatalogueLoader() {}

    /**
     * Parses and strictly validates a UTF-8 encoded JSON catalogue bundle.
     *
     * @throws TextCatalogueLoadException on invalid UTF-8, BOM, duplicate keys, schema mismatch, or placeholder errors
     */
    public static TextCatalogue load(byte[] utf8Bytes) {
        Objects.requireNonNull(utf8Bytes, "utf8Bytes");
        TextCatalogueBundleDto dto;
        try {
            dto = StrictJson.readStrict(
                    utf8Bytes, TextCatalogueBundleDto.class, JsonBudget.TEXT_CATALOGUE, NullPolicy.FORBID_ALL);
        } catch (StrictJsonException ex) {
            throw new TextCatalogueLoadException("Failed to parse text catalogue JSON: " + ex.getMessage(), ex);
        }
        return validateAndBuild(dto);
    }

    /**
     * Reads up to {@link JsonBudget#TEXT_CATALOGUE} bytes from {@code stream} and parses a validated
     * {@link TextCatalogue}.
     *
     * @throws TextCatalogueLoadException if reading fails, exceeds budget, or bundle validation fails
     */
    public static TextCatalogue load(InputStream stream) {
        Objects.requireNonNull(stream, "stream");
        int maxBytes = JsonBudget.TEXT_CATALOGUE.maxBytes();
        var out = new ByteArrayOutputStream(Math.min(maxBytes, 65_536));
        byte[] buffer = new byte[READ_BUFFER_BYTES];
        int total = 0;
        try {
            int read;
            while ((read = stream.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new TextCatalogueLoadException("Text catalogue stream exceeds byte budget " + maxBytes);
                }
                out.write(buffer, 0, read);
            }
        } catch (IOException ex) {
            throw new TextCatalogueLoadException("Failed to read text catalogue stream", ex);
        }
        return load(out.toByteArray());
    }

    /**
     * Reads bounded UTF-8 text from {@code reader} and parses a validated {@link TextCatalogue}.
     *
     * @throws TextCatalogueLoadException if reading fails, exceeds byte budget, or bundle validation fails
     */
    public static TextCatalogue load(Reader reader) {
        Objects.requireNonNull(reader, "reader");
        int maxBytes = JsonBudget.TEXT_CATALOGUE.maxBytes();
        var chars = new StringBuilder();
        char[] buffer = new char[READ_BUFFER_BYTES];
        long estimatedBytes = 0;
        try {
            int read;
            while ((read = reader.read(buffer)) != -1) {
                for (int i = 0; i < read; i++) {
                    char ch = buffer[i];
                    estimatedBytes += ch < 0x80 ? 1 : (ch < 0x800 ? 2 : 3);
                    if (estimatedBytes > maxBytes) {
                        throw new TextCatalogueLoadException("Text catalogue reader exceeds byte budget " + maxBytes);
                    }
                    chars.append(ch);
                }
            }
            StrictJson.validateNoUnpairedSurrogates(chars.toString());
        } catch (StrictJsonException ex) {
            throw new TextCatalogueLoadException("Invalid Unicode surrogate in text catalogue reader", ex);
        } catch (IOException ex) {
            throw new TextCatalogueLoadException("Failed to read text catalogue reader", ex);
        }
        return load(chars.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Loads and caches the bundled canonical English ({@code en}) catalogue singleton. */
    public static TextCatalogue loadEnglish() {
        return loadBundledCached("en", ENGLISH_RESOURCE);
    }

    /** Loads and caches the bundled classic-phrased English ({@code en-classic}) catalogue singleton. */
    public static TextCatalogue loadClassicEnglish() {
        return loadBundledCached("en-classic", CLASSIC_ENGLISH_RESOURCE);
    }

    private static TextCatalogue loadBundledCached(String locale, String resourcePath) {
        TextCatalogue cached = CACHED_BUNDLED.get(locale);
        if (cached != null) {
            return cached;
        }
        TextCatalogue loaded;
        try (InputStream stream = TextCatalogueLoader.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new TextCatalogueLoadException("Missing bundled text catalogue: " + resourcePath);
            }
            loaded = load(stream);
        } catch (IOException ex) {
            throw new TextCatalogueLoadException("Failed to close text catalogue stream: " + resourcePath, ex);
        }
        TextCatalogue existing = CACHED_BUNDLED.putIfAbsent(locale, loaded);
        return existing != null ? existing : loaded;
    }

    /**
     * Loads a bundled catalogue matching {@code requestedLocale} (normalised lowercase), warning and falling back to
     * {@link #loadEnglish()} if the locale is blank, unsupported, or fails to load.
     */
    public static TextCatalogue loadForLocaleOrFallback(String requestedLocale) {
        String normalised =
                requestedLocale == null ? "" : requestedLocale.trim().toLowerCase(Locale.ROOT);
        if (normalised.isEmpty()) {
            LOG.warn("Requested locale is empty; falling back to bundled English text catalogue");
            return loadEnglish();
        }
        if (!BUNDLED_LOCALE_SET.contains(normalised)) {
            LOG.warn("Unsupported locale '{}'; falling back to bundled English text catalogue", normalised);
            return loadEnglish();
        }
        try {
            return switch (normalised) {
                case "en" -> loadEnglish();
                case "en-classic" -> loadClassicEnglish();
                default -> loadBundledCached(normalised, "/org/openreunion/i18n/" + normalised + ".json");
            };
        } catch (RuntimeException ex) {
            LOG.warn("Failed to load locale '{}'; falling back to English", normalised, ex);
            return loadEnglish();
        }
    }

    private static TextCatalogue validateAndBuild(TextCatalogueBundleDto dto) {
        if (dto.schemaVersion() == null || dto.schemaVersion() != SUPPORTED_SCHEMA_VERSION) {
            throw new TextCatalogueLoadException("Unsupported text catalogue schemaVersion: " + dto.schemaVersion());
        }
        if (dto.locale() == null || dto.locale().isBlank()) {
            throw new TextCatalogueLoadException("Text catalogue locale must be non-blank");
        }
        if (dto.entries() == null) {
            throw new TextCatalogueLoadException("Text catalogue entries map must be present");
        }
        var mapped = new EnumMap<TextKey, List<String>>(TextKey.class);
        for (var entry : dto.entries().entrySet()) {
            String keyId = entry.getKey();
            TextKey key = TextKey.fromId(keyId)
                    .orElseThrow(() -> new TextCatalogueLoadException("Unknown text catalogue key: " + keyId));
            List<String> lines = extractAndValidateLines(key, entry.getValue());
            mapped.put(key, lines);
        }
        for (TextKey key : TextKey.values()) {
            if (!mapped.containsKey(key)) {
                throw new TextCatalogueLoadException("Missing required text catalogue key: " + key.id());
            }
        }
        try {
            return TextCatalogue.of(dto.locale(), mapped);
        } catch (IllegalArgumentException ex) {
            throw new TextCatalogueLoadException("Invalid text catalogue bundle: " + ex.getMessage(), ex);
        }
    }

    private static List<String> extractAndValidateLines(TextKey key, Object rawValue) {
        List<String> lines;
        if (key.multiLine()) {
            if (!(rawValue instanceof List<?> rawList)) {
                throw new TextCatalogueLoadException("Multi-line key " + key.id() + " must be a JSON string array");
            }
            if (rawList.isEmpty()) {
                throw new TextCatalogueLoadException("Multi-line key " + key.id() + " must not be empty");
            }
            lines = new ArrayList<>(rawList.size());
            for (Object element : rawList) {
                if (!(element instanceof String line)) {
                    throw new TextCatalogueLoadException(
                            "Multi-line key " + key.id() + " array elements must all be strings");
                }
                validateLineContent(key, line);
                lines.add(line);
            }
        } else {
            if (!(rawValue instanceof String singleLine)) {
                throw new TextCatalogueLoadException("Single-line key " + key.id() + " must be a JSON string");
            }
            validateLineContent(key, singleLine);
            lines = List.of(singleLine);
        }
        var observedPlaceholders = new LinkedHashSet<String>();
        for (String line : lines) {
            try {
                observedPlaceholders.addAll(TextInterpolator.extractPlaceholders(line));
            } catch (IllegalArgumentException ex) {
                throw new TextCatalogueLoadException(
                        "Invalid placeholder syntax in key " + key.id() + ": " + ex.getMessage(), ex);
            }
        }
        if (!observedPlaceholders.equals(key.placeholders())) {
            throw new TextCatalogueLoadException("Placeholder mismatch in key "
                    + key.id()
                    + ": expected "
                    + key.placeholders()
                    + " but found "
                    + observedPlaceholders);
        }
        return List.copyOf(lines);
    }

    private static void validateLineContent(TextKey key, String line) {
        if (line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0) {
            throw new TextCatalogueLoadException("Line breaks are forbidden inside string for key " + key.id());
        }
        if (key.slot() instanceof TextSlotSpec.InGame6x8 && line.indexOf('|') >= 0) {
            throw new TextCatalogueLoadException("Pipe separator '|' is forbidden inside InGame6x8 key " + key.id());
        }
    }
}
