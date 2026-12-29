package org.openreunion.i18n;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.openreunion.collections.UnmodifiableEnumMap;

/**
 * Immutable lookup and formatting contract for localised engine-owned UI strings keyed by {@link TextKey}.
 *
 * <p>Production runs load a validated bundle via {@code TextCatalogueLoader}; isolated {@code core} tests may use
 * {@link #keyEcho()} without depending on {@code io}.
 */
public interface TextCatalogue {
    /** Returns the normalised lowercase locale tag for this catalogue (for example, {@code "en"}). */
    String locale();

    /** Returns the single-line string bound to {@code key}, rejecting multi-line keys. */
    String get(TextKey key);

    /** Returns the immutable list of lines bound to {@code key} (size {@code 1} for single-line keys). */
    List<String> getLines(TextKey key);

    /** Interpolates the single-line template bound to {@code key} with exact {@code arguments}. */
    String format(TextKey key, Map<String, ?> arguments);

    /** Interpolates each line bound to {@code key} with exact {@code arguments}. */
    List<String> formatLines(TextKey key, Map<String, ?> arguments);

    /** Formats a count-sensitive pair of keys without extra arguments. */
    default String formatPlural(TextKey singularKey, TextKey pluralKey, long count) {
        return formatPlural(singularKey, pluralKey, count, Map.of());
    }

    /** Formats a count-sensitive pair of keys using {@code singularKey} when {@code count == 1}. */
    String formatPlural(TextKey singularKey, TextKey pluralKey, long count, Map<String, ?> extraArguments);

    /** Formats a {@link LocalisedText} descriptor into a single string (joining multi-line parts with spaces). */
    String format(LocalisedText text);

    /** Formats a {@link LocalisedText} descriptor into an immutable sequence of display lines. */
    List<String> formatLines(LocalisedText text);

    /** Returns a cached sorted string of distinct BMP characters appearing across all entries in this catalogue. */
    String uniqueCharacters();

    /**
     * Builds an immutable catalogue validating exact key coverage for {@link TextKey#values()}, single-line vs
     * multi-line cardinality, and placeholder syntax and parity.
     */
    static TextCatalogue of(String locale, Map<TextKey, List<String>> entries) {
        Objects.requireNonNull(locale, "locale");
        Objects.requireNonNull(entries, "entries");
        if (locale.isBlank()) {
            throw new IllegalArgumentException("locale must not be blank");
        }
        if (entries.size() != TextKey.values().length) {
            throw new IllegalArgumentException("Catalogue must contain exact TextKey entries: expected "
                    + TextKey.values().length
                    + ", got "
                    + entries.size());
        }
        var copy = UnmodifiableEnumMap.<TextKey, List<String>>builder(TextKey.class);
        var uniqueChars = new TreeSet<Character>();
        for (TextKey key : TextKey.values()) {
            List<String> rawLines = entries.get(key);
            if (rawLines == null || rawLines.isEmpty()) {
                throw new IllegalArgumentException("Missing catalogue entry for key: " + key.id());
            }
            if (!key.multiLine() && rawLines.size() != 1) {
                throw new IllegalArgumentException(
                        "Single-line key " + key.id() + " must have exactly 1 line, got " + rawLines.size());
            }
            var lines = List.copyOf(rawLines);
            var seenPlaceholders = new LinkedHashSet<String>();
            for (String line : lines) {
                seenPlaceholders.addAll(TextInterpolator.extractPlaceholders(line));
                collectBmpChars(line, uniqueChars);
            }
            if (!seenPlaceholders.equals(key.placeholders())) {
                throw new IllegalArgumentException("Placeholders "
                        + seenPlaceholders
                        + " for key "
                        + key.id()
                        + " do not match declared "
                        + key.placeholders());
            }
            copy.put(key, lines);
        }
        var frozen = copy.build();
        var charBuffer = new StringBuilder(uniqueChars.size());
        for (char ch : uniqueChars) {
            charBuffer.append(ch);
        }
        return new MapTextCatalogue(locale, frozen, charBuffer.toString());
    }

    /**
     * Returns a deterministic fallback catalogue that echoes each key ID and sorted arguments without requiring JSON
     * resources from {@code io}.
     */
    static TextCatalogue keyEcho() {
        return KeyEchoCatalogue.INSTANCE;
    }

    private static void collectBmpChars(String text, Set<Character> out) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!Character.isSurrogate(ch)) {
                out.add(ch);
            }
        }
    }

    /** Standard immutable map-backed {@link TextCatalogue}. */
    final class MapTextCatalogue implements TextCatalogue {
        private final String locale;
        private final Map<TextKey, List<String>> entries;
        private final String uniqueCharacters;

        MapTextCatalogue(String locale, Map<TextKey, List<String>> entries, String uniqueCharacters) {
            this.locale = locale;
            this.entries = entries;
            this.uniqueCharacters = uniqueCharacters;
        }

        @Override
        public String locale() {
            return locale;
        }

        @Override
        public String get(TextKey key) {
            Objects.requireNonNull(key, "key");
            if (key.multiLine()) {
                throw new IllegalArgumentException("Key is multi-line; call getLines(): " + key.id());
            }
            return entries.get(key).getFirst();
        }

        @Override
        public List<String> getLines(TextKey key) {
            Objects.requireNonNull(key, "key");
            return entries.get(key);
        }

        @Override
        public String format(TextKey key, Map<String, ?> arguments) {
            return formatWithDepth(key, arguments, 0);
        }

        private String formatWithDepth(TextKey key, Map<String, ?> arguments, int depth) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(arguments, "arguments");
            if (key.multiLine()) {
                throw new IllegalArgumentException("Key is multi-line; call formatLines(): " + key.id());
            }
            return TextInterpolator.interpolate(entries.get(key).getFirst(), resolveArguments(arguments, depth));
        }

        @Override
        public List<String> formatLines(TextKey key, Map<String, ?> arguments) {
            return formatLinesWithDepth(key, arguments, 0);
        }

        private List<String> formatLinesWithDepth(TextKey key, Map<String, ?> arguments, int depth) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(arguments, "arguments");
            if (!arguments.keySet().equals(key.placeholders())) {
                throw new IllegalArgumentException("Arguments "
                        + arguments.keySet()
                        + " do not match placeholders "
                        + key.placeholders()
                        + " for key "
                        + key.id());
            }
            List<String> templates = entries.get(key);
            var out = new ArrayList<String>(templates.size());
            for (String line : templates) {
                Set<String> lineKeys = TextInterpolator.extractPlaceholders(line);
                if (lineKeys.isEmpty()) {
                    out.add(line);
                    continue;
                }
                var subset = new LinkedHashMap<String, Object>(lineKeys.size());
                for (String name : lineKeys) {
                    Object value = arguments.get(name);
                    if (value == null) {
                        throw new IllegalArgumentException(
                                "Null value for placeholder '" + name + "' in key " + key.id());
                    }
                    subset.put(name, resolveArgumentValue(value, depth));
                }
                out.add(TextInterpolator.interpolate(line, subset));
            }
            return List.copyOf(out);
        }

        private Map<String, Object> resolveArguments(Map<String, ?> arguments, int depth) {
            if (arguments.isEmpty()) {
                return Map.of();
            }
            var resolved = new LinkedHashMap<String, Object>(arguments.size());
            for (var entry : arguments.entrySet()) {
                resolved.put(entry.getKey(), resolveArgumentValue(entry.getValue(), depth));
            }
            return resolved;
        }

        private Object resolveArgumentValue(Object value, int depth) {
            if (value instanceof LocalisedText lt) {
                if (depth >= LocalisedText.MAX_NESTING_DEPTH) {
                    return "";
                }
                return formatWithDepth(lt, depth + 1);
            }
            return value;
        }

        @Override
        public String formatPlural(TextKey singularKey, TextKey pluralKey, long count, Map<String, ?> extraArguments) {
            LocalisedText plural = LocalisedText.plural(singularKey, pluralKey, count, extraArguments);
            return format(plural);
        }

        @Override
        public String format(LocalisedText text) {
            return formatWithDepth(text, 0);
        }

        private String formatWithDepth(LocalisedText text, int depth) {
            Objects.requireNonNull(text, "text");
            if (depth > LocalisedText.MAX_NESTING_DEPTH) {
                return "";
            }
            return switch (text) {
                case LocalisedText.None _ -> "";
                case LocalisedText.Plain(String value) -> value;
                case LocalisedText.Entry(TextKey key, Map<String, LocalisedText> args) ->
                    key.multiLine()
                            ? String.join(" ", formatLinesWithDepth(key, args, depth))
                            : formatWithDepth(key, args, depth);
                case LocalisedText.Plural plural -> {
                    TextKey chosen = plural.selectedKey();
                    Map<String, LocalisedText> args = plural.argumentsFor(chosen);
                    yield chosen.multiLine()
                            ? String.join(" ", formatLinesWithDepth(chosen, args, depth))
                            : formatWithDepth(chosen, args, depth);
                }
                case LocalisedText.Sequence(List<LocalisedText> items) -> {
                    var parts = new ArrayList<String>(items.size());
                    for (LocalisedText item : items) {
                        String rendered = formatWithDepth(item, depth + 1);
                        if (!rendered.isEmpty()) {
                            parts.add(rendered);
                        }
                    }
                    yield String.join(" ", parts);
                }
            };
        }

        @Override
        public List<String> formatLines(LocalisedText text) {
            return formatLinesWithDepth(text, 0);
        }

        private List<String> formatLinesWithDepth(LocalisedText text, int depth) {
            Objects.requireNonNull(text, "text");
            if (depth > LocalisedText.MAX_NESTING_DEPTH) {
                return List.of();
            }
            return switch (text) {
                case LocalisedText.None _ -> List.of();
                case LocalisedText.Plain(String value) -> value.isEmpty() ? List.of() : List.of(value);
                case LocalisedText.Entry(TextKey key, Map<String, LocalisedText> args) ->
                    formatLinesWithDepth(key, args, depth);
                case LocalisedText.Plural plural -> {
                    TextKey chosen = plural.selectedKey();
                    yield formatLinesWithDepth(chosen, plural.argumentsFor(chosen), depth);
                }
                case LocalisedText.Sequence(List<LocalisedText> items) -> {
                    var lines = new ArrayList<String>();
                    for (LocalisedText item : items) {
                        lines.addAll(formatLinesWithDepth(item, depth + 1));
                    }
                    yield List.copyOf(lines);
                }
            };
        }

        @Override
        public String uniqueCharacters() {
            return uniqueCharacters;
        }
    }

    /** Deterministic {@code core}-only fallback catalogue echoing key identifiers and sorted arguments. */
    final class KeyEchoCatalogue implements TextCatalogue {
        static final KeyEchoCatalogue INSTANCE = new KeyEchoCatalogue();
        private static final String UNIQUE_CHARS = buildEchoChars();

        private KeyEchoCatalogue() {}

        @Override
        public String locale() {
            return "x-key-echo";
        }

        @Override
        public String get(TextKey key) {
            Objects.requireNonNull(key, "key");
            return key.id();
        }

        @Override
        public List<String> getLines(TextKey key) {
            Objects.requireNonNull(key, "key");
            return List.of(key.id());
        }

        @Override
        public String format(TextKey key, Map<String, ?> arguments) {
            return formatWithDepth(key, arguments, 0);
        }

        private String formatWithDepth(TextKey key, Map<String, ?> arguments, int depth) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(arguments, "arguments");
            if (arguments.isEmpty()) {
                return key.id();
            }
            var sorted = new TreeMap<String, String>();
            for (var entry : arguments.entrySet()) {
                Object raw = entry.getValue();
                Object resolved = raw instanceof LocalisedText lt
                        ? (depth >= LocalisedText.MAX_NESTING_DEPTH ? "" : formatWithDepth(lt, depth + 1))
                        : raw;
                sorted.put(entry.getKey(), String.valueOf(resolved));
            }
            var sb = new StringBuilder(key.id()).append('[');
            boolean first = true;
            for (var entry : sorted.entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append(entry.getKey()).append('=').append(entry.getValue());
            }
            return sb.append(']').toString();
        }

        @Override
        public List<String> formatLines(TextKey key, Map<String, ?> arguments) {
            return List.of(format(key, arguments));
        }

        @Override
        public String formatPlural(TextKey singularKey, TextKey pluralKey, long count, Map<String, ?> extraArguments) {
            return format(LocalisedText.plural(singularKey, pluralKey, count, extraArguments));
        }

        @Override
        public String format(LocalisedText text) {
            return formatWithDepth(text, 0);
        }

        private String formatWithDepth(LocalisedText text, int depth) {
            Objects.requireNonNull(text, "text");
            if (depth > LocalisedText.MAX_NESTING_DEPTH) {
                return "";
            }
            return switch (text) {
                case LocalisedText.None _ -> "";
                case LocalisedText.Plain(String value) -> value;
                case LocalisedText.Entry(TextKey key, Map<String, LocalisedText> args) ->
                    formatWithDepth(key, args, depth);
                case LocalisedText.Plural plural -> {
                    TextKey chosen = plural.selectedKey();
                    yield formatWithDepth(chosen, plural.argumentsFor(chosen), depth);
                }
                case LocalisedText.Sequence(List<LocalisedText> items) -> {
                    var parts = new ArrayList<String>(items.size());
                    for (LocalisedText item : items) {
                        String rendered = formatWithDepth(item, depth + 1);
                        if (!rendered.isEmpty()) {
                            parts.add(rendered);
                        }
                    }
                    yield String.join(" ", parts);
                }
            };
        }

        @Override
        public List<String> formatLines(LocalisedText text) {
            return formatLinesWithDepth(text, 0);
        }

        private List<String> formatLinesWithDepth(LocalisedText text, int depth) {
            Objects.requireNonNull(text, "text");
            if (depth > LocalisedText.MAX_NESTING_DEPTH) {
                return List.of();
            }
            return switch (text) {
                case LocalisedText.None _ -> List.of();
                case LocalisedText.Plain(String value) -> value.isEmpty() ? List.of() : List.of(value);
                case LocalisedText.Entry(TextKey key, Map<String, LocalisedText> args) ->
                    List.of(formatWithDepth(key, args, depth));
                case LocalisedText.Plural plural -> {
                    TextKey chosen = plural.selectedKey();
                    yield List.of(formatWithDepth(chosen, plural.argumentsFor(chosen), depth));
                }
                case LocalisedText.Sequence(List<LocalisedText> items) -> {
                    var lines = new ArrayList<String>();
                    for (LocalisedText item : items) {
                        lines.addAll(formatLinesWithDepth(item, depth + 1));
                    }
                    yield List.copyOf(lines);
                }
            };
        }

        @Override
        public String uniqueCharacters() {
            return UNIQUE_CHARS;
        }

        private static String buildEchoChars() {
            var chars = new TreeSet<Character>();
            for (TextKey key : TextKey.values()) {
                collectBmpChars(key.id(), chars);
            }
            collectBmpChars("[=,]", chars);
            var sb = new StringBuilder(chars.size());
            for (char ch : chars) {
                sb.append(ch);
            }
            return sb.toString();
        }
    }
}
