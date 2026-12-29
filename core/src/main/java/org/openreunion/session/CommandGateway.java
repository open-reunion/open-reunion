package org.openreunion.session;

import java.util.Objects;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.projection.SessionProjection;

/** Single production command and read boundary shared by desktop input adapters and the headless command runner. */
public final class CommandGateway {
    private final PlaySession session;

    CommandGateway(PlaySession session) {
        this.session = Objects.requireNonNull(session, "session");
    }

    /** Submits a typed command envelope through serialised session admission. */
    public CommandOutcome submit(CommandEnvelope envelope) {
        return session.execute(envelope);
    }

    /** Returns an immutable point-in-time session projection without mutating state or drawing RNG. */
    public SessionProjection readProjection() {
        return session.projection();
    }
}
