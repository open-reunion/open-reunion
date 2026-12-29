package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;
import org.openreunion.model.ResearchKnowledge;

/** Player-visible research queue, developer availability, device revelation, hologram cue, and project progress. */
public record ResearchView(
        String activeInventionId,
        int developerAwayTimer,
        boolean developerAvailable,
        boolean developerHiredWithExperience,
        boolean deviceRevealed,
        int commandRoomHologramCue,
        int commandRoomHologramVecOrdinal,
        List<ResearchProjectView> projects) {

    public ResearchView {
        Objects.requireNonNull(activeInventionId, "activeInventionId");
        if (developerAwayTimer < 0
                || commandRoomHologramCue < 0
                || commandRoomHologramVecOrdinal < 1
                || commandRoomHologramVecOrdinal > 35) {
            throw new IllegalArgumentException("Research counters or VEC ordinal out of range");
        }
        Objects.requireNonNull(projects, "projects");
        projects = List.copyOf(projects);
    }

    /** Returns an empty research projection with default Command Room hologram ordinal. */
    public static ResearchView empty() {
        return new ResearchView("", 0, false, false, false, 0, 9, List.of());
    }

    /** Player-visible progress row for one invention on the Research-Design screen. */
    public record ResearchProjectView(
            String inventionId,
            ResearchKnowledge knowledge,
            int remainingWork,
            int completedPercent,
            int skillShortfall) {
        public ResearchProjectView {
            Objects.requireNonNull(inventionId, "inventionId");
            Objects.requireNonNull(knowledge, "knowledge");
        }
    }
}
