package org.openreunion.session.projection;

import java.util.Objects;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.StaffRole;

/** Public view of an active blocking notice awaiting explicit acknowledgement. */
public sealed interface PendingNoticeView
        permits PendingNoticeView.None,
                PendingNoticeView.IdeaReady,
                PendingNoticeView.CourseCompleted,
                PendingNoticeView.CivilNotice,
                PendingNoticeView.DiscoveryPrompt,
                PendingNoticeView.LocalJobReturned,
                PendingNoticeView.ResearchCompleted,
                PendingNoticeView.ResearchAdvisory,
                PendingNoticeView.MoonExploration,
                PendingNoticeView.ReconNotice,
                PendingNoticeView.SatelliteTheft,
                PendingNoticeView.FirstContact,
                PendingNoticeView.StoryMessageLine,
                PendingNoticeView.ColonyFounded,
                PendingNoticeView.CampaignAlert {

    /** No blocking notice is currently pending. */
    record None() implements PendingNoticeView {}

    /** A scheduled technology idea has matured and awaits explicit acknowledgement. */
    record IdeaReady(String noticeId, String inventionId) implements PendingNoticeView {
        public IdeaReady {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(inventionId, "inventionId");
            if (noticeId.isBlank() || inventionId.isBlank()) {
                throw new IllegalArgumentException("noticeId and inventionId must be non-blank");
            }
        }
    }

    /** An advisor returned from a university training course. */
    record CourseCompleted(String noticeId, StaffRole role) implements PendingNoticeView {
        public CourseCompleted {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(role, "role");
            if (noticeId.isBlank()) {
                throw new IllegalArgumentException("noticeId must be non-blank");
            }
        }
    }

    /** A colony shortage escalation, hazard impact, revolt, or collapse awaits acknowledgement. */
    record CivilNotice(String noticeId, String bodyId, String kind, LocalisedText detail, boolean homeLost)
            implements PendingNoticeView {
        public CivilNotice {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(bodyId, "bodyId");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(detail, "detail");
            if (noticeId.isBlank() || bodyId.isBlank() || kind.isBlank()) {
                throw new IllegalArgumentException("noticeId, bodyId, and kind must be non-blank");
            }
        }
    }

    /** A newly discovered body awaits naming acknowledgement before Treasury settlement. */
    record DiscoveryPrompt(String noticeId, String bodyId, DiscoveryRoute route, String currentName)
            implements PendingNoticeView {
        public DiscoveryPrompt {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(bodyId, "bodyId");
            Objects.requireNonNull(route, "route");
            Objects.requireNonNull(currentName, "currentName");
            if (noticeId.isBlank() || bodyId.isBlank() || currentName.isBlank()) {
                throw new IllegalArgumentException("Discovery prompt fields must be non-blank");
            }
        }
    }

    /** A completed Space Local job or pirate deal outcome awaits acknowledgement. */
    record LocalJobReturned(String noticeId, String kind, LocalisedText detail) implements PendingNoticeView {
        public LocalJobReturned {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(detail, "detail");
            if (noticeId.isBlank() || kind.isBlank()) {
                throw new IllegalArgumentException("noticeId and kind must be non-blank");
            }
        }
    }

    /** A research or analysis project reached zero remaining work and awaits acknowledgement. */
    record ResearchCompleted(String noticeId, String inventionId) implements PendingNoticeView {
        public ResearchCompleted {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(inventionId, "inventionId");
            if (noticeId.isBlank() || inventionId.isBlank()) {
                throw new IllegalArgumentException("noticeId and inventionId must be non-blank");
            }
        }
    }

    /** A follow-on research briefing advisory line awaits player acknowledgement. */
    record ResearchAdvisory(String noticeId, String inventionId, int messageLine) implements PendingNoticeView {
        public ResearchAdvisory {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(inventionId, "inventionId");
            if (noticeId.isBlank() || inventionId.isBlank()) {
                throw new IllegalArgumentException("noticeId and inventionId must be non-blank");
            }
            if (messageLine < 1) {
                throw new IllegalArgumentException("messageLine must be positive: " + messageLine);
            }
        }
    }

    /** An arriving or orbiting fleet revealed a previously unknown moon and awaits player acknowledgement. */
    record MoonExploration(String noticeId, String bodyId, boolean byCarrier, String bodyName)
            implements PendingNoticeView {
        public MoonExploration {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(bodyId, "bodyId");
            Objects.requireNonNull(bodyName, "bodyName");
            if (noticeId.isBlank() || bodyId.isBlank() || bodyName.isBlank()) {
                throw new IllegalArgumentException("noticeId, bodyId, and bodyName must be non-blank");
            }
        }
    }

    /**
     * A reconnaissance threshold crossing (mining, living suitability, alien activity, or colony) awaits
     * acknowledgement.
     */
    record ReconNotice(String noticeId, String bodyId, String kind, LocalisedText detail, String factionId)
            implements PendingNoticeView {
        public ReconNotice {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(bodyId, "bodyId");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(detail, "detail");
            Objects.requireNonNull(factionId, "factionId");
            if (noticeId.isBlank() || bodyId.isBlank() || kind.isBlank()) {
                throw new IllegalArgumentException("noticeId, bodyId, and kind must be non-blank");
            }
        }
    }

    /** An off-home satellite deployment triggered theft reporting and awaits acknowledgement. */
    record SatelliteTheft(String noticeId, LocalisedText detail) implements PendingNoticeView {
        public SatelliteTheft {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(detail, "detail");
            if (noticeId.isBlank()) {
                throw new IllegalArgumentException("noticeId must be non-blank");
            }
        }
    }

    /** First contact with an alien faction on non-carrier arrival awaits acknowledgement before status commit. */
    record FirstContact(
            String noticeId,
            String factionId,
            LocalisedText factionName,
            String systemName,
            String bodyId,
            LocalisedText text)
            implements PendingNoticeView {
        public FirstContact {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(factionId, "factionId");
            Objects.requireNonNull(factionName, "factionName");
            Objects.requireNonNull(systemName, "systemName");
            Objects.requireNonNull(bodyId, "bodyId");
            Objects.requireNonNull(text, "text");
            if (noticeId.isBlank() || factionId.isBlank() || bodyId.isBlank()) {
                throw new IllegalArgumentException("noticeId, factionId, and bodyId must be non-blank");
            }
        }
    }

    /** A numbered story message briefing line awaits acknowledgement before subsequent effects run. */
    record StoryMessageLine(String noticeId, int lineNumber, String subjectId) implements PendingNoticeView {
        public StoryMessageLine {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(subjectId, "subjectId");
            if (noticeId.isBlank()) {
                throw new IllegalArgumentException("noticeId must be non-blank");
            }
            if (lineNumber < 1) {
                throw new IllegalArgumentException("lineNumber must be positive: " + lineNumber);
            }
        }
    }

    /** A paid remote colony founding timer expired and awaits acknowledgement before settlement. */
    record ColonyFounded(String noticeId, String bodyId, String bodyName) implements PendingNoticeView {
        public ColonyFounded {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(bodyId, "bodyId");
            Objects.requireNonNull(bodyName, "bodyName");
            if (noticeId.isBlank() || bodyId.isBlank() || bodyName.isBlank()) {
                throw new IllegalArgumentException("ColonyFounded fields must be non-blank");
            }
        }
    }

    /**
     * A blocking exploration or war alert banner (such as system discovery, enemy approach, or colony/fleet attack)
     * awaiting player acknowledgement before continuing settlement or entering Space Combat staging.
     */
    record CampaignAlert(String noticeId, String kind, String factionId, String targetId, LocalisedText text)
            implements PendingNoticeView {
        public CampaignAlert {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(factionId, "factionId");
            Objects.requireNonNull(targetId, "targetId");
            Objects.requireNonNull(text, "text");
            if (noticeId.isBlank() || kind.isBlank() || targetId.isBlank()) {
                throw new IllegalArgumentException("CampaignAlert required fields must be non-blank");
            }
        }
    }
}
