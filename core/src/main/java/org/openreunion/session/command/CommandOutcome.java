package org.openreunion.session.command;

import java.util.List;
import java.util.Objects;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.session.SessionId;
import org.openreunion.session.projection.SessionProjection;

/** Correlated result of submitting a command through the command gateway. */
public record CommandOutcome(
        CommandStatus status,
        RejectionReason reason,
        String detail,
        SessionId sessionId,
        long revision,
        List<String> changedIdentities,
        SessionProjection projection,
        LocalisedText localisedDetail) {

    public CommandOutcome {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(changedIdentities, "changedIdentities");
        changedIdentities = List.copyOf(changedIdentities);
        Objects.requireNonNull(projection, "projection");
        Objects.requireNonNull(localisedDetail, "localisedDetail");
    }
}
