package org.openreunion.io.i18n;

/**
 * Thrown when a localised text catalogue bundle fails UTF-8 decoding, strict JSON parsing, key/placeholder validation,
 * or resource loading.
 */
public final class TextCatalogueLoadException extends RuntimeException {
    /** Creates an exception describing a catalogue load or validation failure. */
    public TextCatalogueLoadException(String message) {
        super(message);
    }

    /** Creates an exception wrapping the underlying parse or I/O failure cause. */
    public TextCatalogueLoadException(String message, Throwable cause) {
        super(message, cause);
    }
}
