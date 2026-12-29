package org.openreunion.io.json;

/** Controls whether explicit JSON {@code null} literals on object fields are admitted during lexical validation. */
public enum NullPolicy {
    /** Rejects every {@code null} literal token anywhere in the JSON document. */
    FORBID_ALL,
    /**
     * Permits {@code null} literals as object property values while rejecting top-level {@code null} and {@code null}
     * array elements during lexical validation (typed map binding additionally rejects {@code null} map values).
     */
    ALLOW_FIELD_NULLS
}
