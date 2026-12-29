package org.openreunion.session.command;

import java.util.Objects;
import org.openreunion.session.SessionId;

/** Typed invocation envelope carrying target session identity, revision guard, source, and command. */
public record CommandEnvelope(
        SessionId sessionId, RevisionExpectation revisionExpectation, CommandSource source, GameCommand command) {

    public CommandEnvelope {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(revisionExpectation, "revisionExpectation");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(command, "command");
    }

    /** Creates an envelope without an exact revision precondition. */
    public static CommandEnvelope of(SessionId sessionId, CommandSource source, GameCommand command) {
        return new CommandEnvelope(sessionId, new RevisionExpectation.Any(), source, command);
    }

    /** Creates an envelope requiring the session to currently match {@code expectedRevision}. */
    public static CommandEnvelope atRevision(
            SessionId sessionId, long expectedRevision, CommandSource source, GameCommand command) {
        return new CommandEnvelope(sessionId, new RevisionExpectation.Exact(expectedRevision), source, command);
    }
}
