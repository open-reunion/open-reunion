package org.openreunion.io.json;

/**
 * Thrown when JSON input violates strict closed-schema syntax, UTF-8/BOM rules, resource budgets, scalar exactness, or
 * binding constraints.
 */
public final class StrictJsonException extends RuntimeException {
    /** Creates an exception explaining the strict JSON violation. */
    public StrictJsonException(String message) {
        super(message);
    }

    /** Creates an exception preserving the underlying Jackson or decoding failure cause. */
    public StrictJsonException(String message, Throwable cause) {
        super(message, cause);
    }
}
