package org.openreunion.i18n;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Strict single-pass placeholder parser and interpolator for {@code {name}} template tokens.
 *
 * <p>Valid placeholder identifiers match {@code [a-zA-Z][a-zA-Z0-9_]*}. Unclosed, nested, empty, or stray braces are
 * rejected. Apostrophes and other punctuation are preserved literally, and replacement values are never re-parsed.
 */
public final class TextInterpolator {
    private TextInterpolator() {}

    /**
     * Validates placeholder syntax inside {@code template} and returns its distinct placeholder names in first-seen
     * order.
     *
     * @throws IllegalArgumentException if {@code template} contains malformed braces or invalid placeholder names
     */
    public static Set<String> extractPlaceholders(String template) {
        Objects.requireNonNull(template, "template");
        var placeholders = new LinkedHashSet<String>();
        int length = template.length();
        int i = 0;
        while (i < length) {
            char ch = template.charAt(i);
            if (ch == '}') {
                throw new IllegalArgumentException("Unmatched closing brace in template: " + template);
            }
            if (ch != '{') {
                i++;
                continue;
            }
            int close = findPlaceholderEnd(template, i);
            String name = template.substring(i + 1, close);
            validatePlaceholderName(name, template);
            placeholders.add(name);
            i = close + 1;
        }
        return Collections.unmodifiableSet(placeholders);
    }

    /**
     * Validates that {@code template} uses only well-formed {@code {name}} placeholders and no stray braces.
     *
     * @throws IllegalArgumentException if {@code template} has invalid placeholder syntax
     */
    public static void validateSyntax(String template) {
        extractPlaceholders(template);
    }

    /**
     * Replaces every {@code {name}} placeholder in {@code template} with the matching entry from {@code arguments}.
     *
     * <p>The keys in {@code arguments} must exactly equal the distinct placeholder set of {@code template}, and all
     * values must be non-null.
     *
     * @throws IllegalArgumentException on malformed syntax, missing arguments, unexpected arguments, or null values
     */
    public static String interpolate(String template, Map<String, ?> arguments) {
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(arguments, "arguments");
        Set<String> expected = extractPlaceholders(template);
        validateExactArguments(expected, arguments, template);
        if (expected.isEmpty()) {
            return template;
        }
        var out = new StringBuilder(template.length() + 16);
        int length = template.length();
        int i = 0;
        while (i < length) {
            char ch = template.charAt(i);
            if (ch == '{') {
                int close = template.indexOf('}', i + 1);
                String name = template.substring(i + 1, close);
                out.append(arguments.get(name));
                i = close + 1;
            } else {
                out.append(ch);
                i++;
            }
        }
        return out.toString();
    }

    private static int findPlaceholderEnd(String template, int openIndex) {
        int length = template.length();
        for (int j = openIndex + 1; j < length; j++) {
            char ch = template.charAt(j);
            if (ch == '{') {
                throw new IllegalArgumentException("Nested placeholder brace in template: " + template);
            }
            if (ch == '}') {
                return j;
            }
        }
        throw new IllegalArgumentException("Unclosed placeholder brace in template: " + template);
    }

    private static void validatePlaceholderName(String name, String template) {
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Empty placeholder in template: " + template);
        }
        char first = name.charAt(0);
        if (!isAsciiLetter(first)) {
            throw new IllegalArgumentException("Invalid placeholder name '{" + name + "}' in template: " + template);
        }
        for (int i = 1; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (!isAsciiLetter(ch) && !(ch >= '0' && ch <= '9') && ch != '_') {
                throw new IllegalArgumentException(
                        "Invalid placeholder name '{" + name + "}' in template: " + template);
            }
        }
    }

    private static void validateExactArguments(Set<String> expected, Map<String, ?> arguments, String template) {
        for (var entry : arguments.entrySet()) {
            String key = entry.getKey();
            if (key == null || !expected.contains(key)) {
                throw new IllegalArgumentException(
                        "Unexpected placeholder argument '" + key + "' for template: " + template);
            }
            if (entry.getValue() == null) {
                throw new IllegalArgumentException("Null value for placeholder '" + key + "' in template: " + template);
            }
        }
        for (String name : expected) {
            if (!arguments.containsKey(name)) {
                throw new IllegalArgumentException(
                        "Missing placeholder argument '" + name + "' for template: " + template);
            }
        }
    }

    private static boolean isAsciiLetter(char ch) {
        return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
    }
}
