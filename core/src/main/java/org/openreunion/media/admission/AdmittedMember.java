package org.openreunion.media.admission;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;

/** Verified read-only member inside an {@link AdmittedMediaSet}. */
public record AdmittedMember(
        String role, String canonicalRelativePath, Path resolvedPath, long sizeBytes, String sha256, Content content) {
    public AdmittedMember {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(canonicalRelativePath, "canonicalRelativePath");
        Objects.requireNonNull(resolvedPath, "resolvedPath");
        Objects.requireNonNull(sha256, "sha256");
        Objects.requireNonNull(content, "content");
        if (content.bytes.length != sizeBytes) {
            throw new IllegalArgumentException("Content length differs from admitted size");
        }
        if (sizeBytes <= 0L) {
            throw new IllegalArgumentException("sizeBytes must be positive: " + sizeBytes);
        }
    }

    /** Immutable session bytes shared across roles with the same verified member. */
    public static final class Content {
        private final byte[] bytes;

        Content(byte[] bytes) {
            this.bytes = bytes.clone();
        }

        byte[] copy() {
            return bytes.clone();
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Content content && Arrays.equals(bytes, content.bytes);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(bytes);
        }
    }
}
