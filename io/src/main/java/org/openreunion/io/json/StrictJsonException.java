package org.openreunion.io.json;

/**
 * Thrown when JSON input violates strict closed-schema syntax, UTF-8/BOM rules, resource budgets, scalar exactness, or
 * binding constraints.
 */
public final class StrictJsonException extends RuntimeException {
    private final String conciseMessage;

    /** Creates an exception explaining the strict JSON violation. */
    public StrictJsonException(String message) {
        super(message);
        this.conciseMessage = normaliseConciseMessage(message, getClass().getSimpleName());
    }

    /** Creates an exception preserving the underlying Jackson or decoding failure cause. */
    public StrictJsonException(String message, Throwable cause) {
        super(message, cause);
        this.conciseMessage = normaliseConciseMessage(message, getClass().getSimpleName());
    }

    StrictJsonException(String message, String conciseMessage, Throwable cause) {
        super(message, cause);
        this.conciseMessage = normaliseConciseMessage(
                conciseMessage, normaliseConciseMessage(message, getClass().getSimpleName()));
    }

    /**
     * Returns a concise single-line summary of this violation free of Jackson-internal class metadata or multi-line
     * location blocks, suitable for operator-facing warnings.
     */
    public String conciseMessage() {
        return conciseMessage;
    }

    private static String normaliseConciseMessage(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        int start = 0;
        int len = raw.length();
        while (start < len) {
            int end = start;
            while (end < len && raw.charAt(end) != '\n' && raw.charAt(end) != '\r') {
                end++;
            }
            String candidate = raw.substring(start, end).trim();
            if (!candidate.isEmpty()) {
                return candidate;
            }
            start = end + 1;
        }
        return fallback;
    }
}
