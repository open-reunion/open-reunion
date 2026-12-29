package org.openreunion.session.workflow;

import java.util.List;
import java.util.Objects;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.session.command.RejectionReason;

/** Engine-internal outcome of dispatching a command in {@link SessionCommandHandler}. */
public sealed interface CommandDispatchResult
        permits CommandDispatchResult.Applied,
                CommandDispatchResult.Observed,
                CommandDispatchResult.Rejected,
                CommandDispatchResult.Terminal {

    /** Command succeeded and mutated state, advancing the session revision. */
    record Applied(String detail, List<String> changedIdentities) implements CommandDispatchResult {
        public Applied {
            Objects.requireNonNull(detail, "detail");
            Objects.requireNonNull(changedIdentities, "changedIdentities");
            changedIdentities = List.copyOf(changedIdentities);
        }
    }

    /** Command read current state without advancing the session revision. */
    record Observed(String detail) implements CommandDispatchResult {
        public Observed {
            Objects.requireNonNull(detail, "detail");
        }
    }

    /** Command failed validation or admission without advancing the session revision. */
    record Rejected(RejectionReason reason, String detail, LocalisedText localisedDetail)
            implements CommandDispatchResult {
        public Rejected {
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(detail, "detail");
            Objects.requireNonNull(localisedDetail, "localisedDetail");
        }

        /** Preserves 2-argument construction when no localised rejection message applies. */
        public Rejected(RejectionReason reason, String detail) {
            this(reason, detail, LocalisedText.NONE);
        }
    }

    /** Command cleanly transitioned the session into a terminal exited state. */
    record Terminal(String detail, List<String> changedIdentities) implements CommandDispatchResult {
        public Terminal {
            Objects.requireNonNull(detail, "detail");
            Objects.requireNonNull(changedIdentities, "changedIdentities");
            changedIdentities = List.copyOf(changedIdentities);
        }
    }
}
