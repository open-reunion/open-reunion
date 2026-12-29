package org.openreunion.io.catalogue;

/**
 * Thrown when authored definition documents violate schema structure, key typing, traversal ordering, or reference
 * integrity.
 */
public final class CatalogueValidationException extends RuntimeException {
    /** Creates an exception explaining the schema or reference failure. */
    public CatalogueValidationException(String message) {
        super(message);
    }

    /** Creates an exception preserving the underlying parse or construction failure cause. */
    public CatalogueValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
