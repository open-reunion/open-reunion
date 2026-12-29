package org.openreunion.io.media;

/** Unchecked exception thrown when a bundled or supplied media manifest fails strict JSON or schema validation. */
public final class MediaManifestException extends RuntimeException {
    /** Creates an exception describing a media manifest validation failure. */
    public MediaManifestException(String message) {
        super(message);
    }

    /** Creates an exception describing a media manifest validation failure with its underlying cause. */
    public MediaManifestException(String message, Throwable cause) {
        super(message, cause);
    }
}
