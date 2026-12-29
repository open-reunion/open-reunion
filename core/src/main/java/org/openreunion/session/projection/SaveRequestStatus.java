package org.openreunion.session.projection;

import java.util.Objects;
import org.openreunion.time.GameDate;

/** Public status of the current or latest session-bound manual save request. */
public sealed interface SaveRequestStatus
        permits SaveRequestStatus.None,
                SaveRequestStatus.Deferred,
                SaveRequestStatus.Written,
                SaveRequestStatus.Cancelled,
                SaveRequestStatus.AlreadyWritten,
                SaveRequestStatus.Failed,
                SaveRequestStatus.SessionFaulted {

    /** No manual save request has been issued in this session. */
    record None() implements SaveRequestStatus {}

    /** Manual save was accepted at an unsupported boundary and waits for the first safe top-level boundary. */
    record Deferred(String requestId, int slotIndex, long requestedRevision, String reason)
            implements SaveRequestStatus {
        public Deferred {
            Objects.requireNonNull(requestId, "requestId");
            Objects.requireNonNull(reason, "reason");
        }
    }

    /** Manual save captured and atomically replaced the target slot. */
    record Written(
            String requestId,
            int slotIndex,
            long capturedRevision,
            GameDate capturedDate,
            String sha256,
            String durabilityWarning)
            implements SaveRequestStatus {
        public Written {
            Objects.requireNonNull(requestId, "requestId");
            Objects.requireNonNull(capturedDate, "capturedDate");
            Objects.requireNonNull(sha256, "sha256");
            Objects.requireNonNull(durabilityWarning, "durabilityWarning");
        }
    }

    /** Pending deferred manual save was explicitly cancelled before replacement. */
    record Cancelled(String requestId, int slotIndex) implements SaveRequestStatus {
        public Cancelled {
            Objects.requireNonNull(requestId, "requestId");
        }
    }

    /** Cancel was requested after the save had already replaced its target slot. */
    record AlreadyWritten(String requestId, int slotIndex, long capturedRevision, GameDate capturedDate, String sha256)
            implements SaveRequestStatus {
        public AlreadyWritten {
            Objects.requireNonNull(requestId, "requestId");
            Objects.requireNonNull(capturedDate, "capturedDate");
            Objects.requireNonNull(sha256, "sha256");
        }
    }

    /** Manual save failed before slot replacement; the previous slot remains intact. */
    record Failed(String requestId, int slotIndex, long attemptedRevision, String reason) implements SaveRequestStatus {
        public Failed {
            Objects.requireNonNull(requestId, "requestId");
            Objects.requireNonNull(reason, "reason");
        }
    }

    /** Pending manual save failed because the session latched {@code SESSION_FAULTED}. */
    record SessionFaulted(String requestId, int slotIndex, String reason) implements SaveRequestStatus {
        public SessionFaulted {
            Objects.requireNonNull(requestId, "requestId");
            Objects.requireNonNull(reason, "reason");
        }
    }
}
