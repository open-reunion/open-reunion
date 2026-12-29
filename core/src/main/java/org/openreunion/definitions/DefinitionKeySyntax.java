package org.openreunion.definitions;

import java.util.Objects;

/** Validates local definition slug syntax and derived geographic body keys for {@link DefinitionKey}. */
final class DefinitionKeySyntax {
    private DefinitionKeySyntax() {}

    static void validate(String value, DefinitionKind expectedKind) {
        Objects.requireNonNull(value, "key value");
        Objects.requireNonNull(expectedKind, "expectedKind");
        String kindPrefix = expectedKind.wireName();
        int split = kindPrefix.length();
        if (value.length() > split
                && value.startsWith(kindPrefix)
                && (value.charAt(split) == '/'
                        || value.charAt(split) == ':'
                        || (expectedKind != DefinitionKind.BODY && value.charAt(split) == '.'))) {
            throw new IllegalArgumentException(
                    "Definition key for " + expectedKind + " must not repeat kind prefix: '" + value + "'");
        }
        if (expectedKind == DefinitionKind.BODY) {
            validateBodyTaggedKey(value);
            return;
        }
        if (!slug(value, value.length())) {
            throw new IllegalArgumentException("Invalid definition key slug for " + expectedKind + ": '" + value + "'");
        }
    }

    private static boolean slug(String value, int end) {
        if (end <= 0 || value.charAt(0) < 'a' || value.charAt(0) > 'z') {
            return false;
        }
        for (int i = 1; i < end; i++) {
            char ch = value.charAt(i);
            if (ch == '-' && i + 1 < end && value.charAt(i - 1) != '-') {
                continue;
            }
            if (!(ch >= 'a' && ch <= 'z') && !(ch >= '0' && ch <= '9')) {
                return false;
            }
        }
        return true;
    }

    private static boolean ordinal(String value, int start, int end) {
        if (start >= end || value.charAt(start) == '0') {
            return false;
        }
        for (int i = start; i < end; i++) {
            char ch = value.charAt(i);
            if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return true;
    }

    static boolean bodyShape(String value) {
        int planet = value.indexOf('.');
        if (!slug(value, planet) || !value.startsWith(".p", planet)) {
            return false;
        }
        int moon = value.indexOf('.', planet + 2);
        if (moon < 0) {
            return ordinal(value, planet + 2, value.length());
        }
        return ordinal(value, planet + 2, moon)
                && value.startsWith(".m", moon)
                && ordinal(value, moon + 2, value.length());
    }

    private static void validateBodyTaggedKey(String value) {
        if (!bodyShape(value)) {
            throw new IllegalArgumentException("Invalid derived body key: '" + value + "'");
        }
        int planet = value.indexOf('.') + 2;
        int moon = value.indexOf('.', planet);
        try {
            Integer.parseInt(value, planet, moon < 0 ? value.length() : moon, 10);
            if (moon >= 0) {
                Integer.parseInt(value, moon + 2, value.length(), 10);
            }
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Ordinal overflow in body key: '" + value + "'", ex);
        }
    }
}
