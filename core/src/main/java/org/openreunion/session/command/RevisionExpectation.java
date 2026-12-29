package org.openreunion.session.command;

/** Optional optimistic concurrency guard on a submitted {@link CommandEnvelope}. */
public sealed interface RevisionExpectation permits RevisionExpectation.Any, RevisionExpectation.Exact {
    /** Accepts any current session revision. */
    record Any() implements RevisionExpectation {}

    /** Requires the live session revision to equal {@code expectedRevision} before execution. */
    record Exact(long expectedRevision) implements RevisionExpectation {
        public Exact {
            if (expectedRevision < 0L) {
                throw new IllegalArgumentException("expectedRevision cannot be negative: " + expectedRevision);
            }
        }
    }
}
