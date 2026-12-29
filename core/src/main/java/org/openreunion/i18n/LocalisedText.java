package org.openreunion.i18n;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Immutable locale-neutral message descriptor carrying plain text, a {@link TextKey} entry, a count-sensitive plural,
 * or an ordered sequence of components.
 *
 * <p>Instances are formatted via {@link TextCatalogue#format(LocalisedText)} or
 * {@link TextCatalogue#formatLines(LocalisedText)} and persisted directly as structured objects in Native Save v1.
 */
public sealed interface LocalisedText
        permits LocalisedText.None,
                LocalisedText.Plain,
                LocalisedText.Entry,
                LocalisedText.Plural,
                LocalisedText.Sequence {

    /** Shared empty message sentinel. */
    LocalisedText NONE = new None();

    /** Maximum nesting depth honoured when formatting nested {@link LocalisedText} descriptors. */
    int MAX_NESTING_DEPTH = 8;

    /** Represents absence of localised text. */
    record None() implements LocalisedText {}

    /** Literal locale-neutral text value (such as a player-authored name or bare diagnostic prose). */
    record Plain(String text) implements LocalisedText {
        public Plain {
            Objects.requireNonNull(text, "text");
        }
    }

    /** Single {@link TextKey} reference with exact sorted {@link LocalisedText} placeholder arguments. */
    record Entry(TextKey key, Map<String, LocalisedText> arguments) implements LocalisedText {
        public Entry {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(arguments, "arguments");
            arguments = copySortedArgs(arguments);
            if (!arguments.keySet().equals(key.placeholders())) {
                throw new IllegalArgumentException("Arguments "
                        + arguments.keySet()
                        + " do not match placeholders "
                        + key.placeholders()
                        + " for key "
                        + key.id());
            }
        }
    }

    /**
     * Count-sensitive choice between {@code singularKey} (when {@code count == 1}) and {@code pluralKey} (otherwise).
     *
     * <p>Each branch key may omit {@code {count}} (for example, {@code "Miner Station"} paired with {@code "Miner
     * Station x{count}"}) or include {@code {count}} alongside {@code extraArguments}.
     */
    record Plural(TextKey singularKey, TextKey pluralKey, long count, Map<String, LocalisedText> extraArguments)
            implements LocalisedText {
        public Plural {
            Objects.requireNonNull(singularKey, "singularKey");
            Objects.requireNonNull(pluralKey, "pluralKey");
            Objects.requireNonNull(extraArguments, "extraArguments");
            extraArguments = copySortedArgs(extraArguments);
            if (extraArguments.containsKey("count")) {
                throw new IllegalArgumentException("extraArguments must not override reserved 'count' placeholder");
            }
            validatePluralBranch(singularKey, extraArguments);
            validatePluralBranch(pluralKey, extraArguments);
        }

        /** Selects the key for {@link #count()} ({@code singularKey} when {@code count == 1}). */
        public TextKey selectedKey() {
            return count == 1L ? singularKey : pluralKey;
        }

        /** Builds the exact argument map required by {@code key}. */
        public Map<String, LocalisedText> argumentsFor(TextKey key) {
            Objects.requireNonNull(key, "key");
            if (!key.placeholders().contains("count")) {
                return extraArguments;
            }
            var combined = new TreeMap<String, LocalisedText>(extraArguments);
            combined.put("count", new Plain(Long.toString(count)));
            return Collections.unmodifiableMap(combined);
        }
    }

    /** Ordered composite sequence of localised text elements. */
    record Sequence(List<LocalisedText> items) implements LocalisedText {
        public Sequence {
            Objects.requireNonNull(items, "items");
            items = List.copyOf(items);
        }
    }

    /** Wraps literal text, returning {@link #NONE} for empty strings. */
    static LocalisedText plain(String text) {
        Objects.requireNonNull(text, "text");
        return text.isEmpty() ? NONE : new Plain(text);
    }

    /** Creates a parameterless entry for {@code key}. */
    static LocalisedText of(TextKey key) {
        return new Entry(key, Map.of());
    }

    /**
     * Creates an entry for {@code key}, keeping {@link LocalisedText} values directly and wrapping other non-null
     * values via {@link Object#toString()} as {@link Plain}.
     */
    static LocalisedText of(TextKey key, Map<String, ?> arguments) {
        Objects.requireNonNull(arguments, "arguments");
        return new Entry(key, normaliseArgs(arguments));
    }

    /** Creates a plural choice without extra placeholders. */
    static LocalisedText plural(TextKey singularKey, TextKey pluralKey, long count) {
        return new Plural(singularKey, pluralKey, count, Map.of());
    }

    /**
     * Creates a plural choice with optional extra placeholders shared by both branches, keeping {@link LocalisedText}
     * values directly and wrapping other non-null values as {@link Plain}.
     */
    static LocalisedText plural(TextKey singularKey, TextKey pluralKey, long count, Map<String, ?> extraArguments) {
        Objects.requireNonNull(extraArguments, "extraArguments");
        return new Plural(singularKey, pluralKey, count, normaliseArgs(extraArguments));
    }

    /** Creates an immutable composite sequence. */
    static LocalisedText sequence(List<LocalisedText> items) {
        return new Sequence(items);
    }

    private static Map<String, LocalisedText> normaliseArgs(Map<String, ?> rawArgs) {
        var copy = new TreeMap<String, LocalisedText>();
        for (var entry : rawArgs.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw new IllegalArgumentException("Argument keys and values must be non-null");
            }
            Object value = entry.getValue();
            LocalisedText wrapped = value instanceof LocalisedText lt ? lt : new Plain(value.toString());
            copy.put(entry.getKey(), wrapped);
        }
        return Collections.unmodifiableMap(copy);
    }

    private static Map<String, LocalisedText> copySortedArgs(Map<String, LocalisedText> rawArgs) {
        var sorted = new TreeMap<String, LocalisedText>();
        for (var entry : rawArgs.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw new IllegalArgumentException("Argument keys and values must be non-null");
            }
            sorted.put(entry.getKey(), entry.getValue());
        }
        return Collections.unmodifiableMap(sorted);
    }

    private static void validatePluralBranch(TextKey key, Map<String, LocalisedText> extraArguments) {
        var withCount = new TreeMap<String, LocalisedText>(extraArguments);
        withCount.put("count", new Plain("0"));
        boolean matchesWithoutCount = key.placeholders().equals(extraArguments.keySet());
        boolean matchesWithCount = key.placeholders().equals(withCount.keySet());
        if (!matchesWithoutCount && !matchesWithCount) {
            throw new IllegalArgumentException("Plural branch key "
                    + key.id()
                    + " placeholders "
                    + key.placeholders()
                    + " do not match arguments "
                    + extraArguments.keySet()
                    + " (with or without 'count')");
        }
    }
}
