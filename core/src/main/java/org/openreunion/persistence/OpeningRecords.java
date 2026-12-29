package org.openreunion.persistence;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.LocalActor;
import org.openreunion.model.SatelliteState;

/** Retained authored facts whose domains have no opening commands yet. */
public record OpeningRecords(
        List<Colony> colonies,
        List<Deployment> deployments,
        Map<String, Integer> retainedConstructionPower,
        List<CandidateMemory> candidateMemory,
        Map<String, Integer> researchWork,
        Map<String, Integer> queue,
        Map<String, Integer> pieceWork,
        Map<String, Integer> items,
        Map<LocalActor, Integer> localAvailability) {
    public OpeningRecords {
        colonies = List.copyOf(colonies);
        deployments = List.copyOf(deployments);
        retainedConstructionPower = Map.copyOf(retainedConstructionPower);
        candidateMemory = List.copyOf(candidateMemory);
        researchWork = Map.copyOf(researchWork);
        queue = Map.copyOf(queue);
        pieceWork = Map.copyOf(pieceWork);
        items = Map.copyOf(items);
        localAvailability = UnmodifiableEnumMap.copyOf(LocalActor.class, localAvailability);
    }

    /** Retained population and civil measurements, including an independent body-local hazard state. */
    public record Colony(
            String body,
            Boolean founded,
            Integer population,
            Integer development,
            Integer tax,
            String morale,
            ColonyHazardState hazard,
            Integer foundingDays) {}

    /** Independently retained deployments at a body. */
    public record Deployment(String body, Integer droids, Integer solar, SatelliteState satellite, Integer spyShips) {}

    /** Experience and grade-zero skill memory for a named candidate. */
    public record CandidateMemory(String candidate, Integer experience, Map<String, Integer> skills) {
        public CandidateMemory {
            skills = Map.copyOf(skills);
        }
    }

    /** Creates a mutable builder initialised with these records. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /** Validated builder for {@link OpeningRecords}. */
    public static final class Builder {
        private List<Colony> colonies;
        private List<Deployment> deployments;
        private Map<String, Integer> retainedConstructionPower;
        private List<CandidateMemory> candidateMemory;
        private Map<String, Integer> researchWork;
        private Map<String, Integer> queue;
        private Map<String, Integer> pieceWork;
        private Map<String, Integer> items;
        private Map<LocalActor, Integer> localAvailability;

        private Builder(OpeningRecords src) {
            this.colonies = src.colonies;
            this.deployments = src.deployments;
            this.retainedConstructionPower = src.retainedConstructionPower;
            this.candidateMemory = src.candidateMemory;
            this.researchWork = src.researchWork;
            this.queue = src.queue;
            this.pieceWork = src.pieceWork;
            this.items = src.items;
            this.localAvailability = src.localAvailability;
        }

        public Builder colonies(List<Colony> value) {
            this.colonies = Objects.requireNonNull(value, "colonies");
            return this;
        }

        public Builder deployments(List<Deployment> value) {
            this.deployments = Objects.requireNonNull(value, "deployments");
            return this;
        }

        public Builder retainedConstructionPower(Map<String, Integer> value) {
            this.retainedConstructionPower = Objects.requireNonNull(value, "retainedConstructionPower");
            return this;
        }

        public Builder candidateMemory(List<CandidateMemory> value) {
            this.candidateMemory = Objects.requireNonNull(value, "candidateMemory");
            return this;
        }

        public Builder researchWork(Map<String, Integer> value) {
            this.researchWork = Objects.requireNonNull(value, "researchWork");
            return this;
        }

        public Builder queue(Map<String, Integer> value) {
            this.queue = Objects.requireNonNull(value, "queue");
            return this;
        }

        public Builder pieceWork(Map<String, Integer> value) {
            this.pieceWork = Objects.requireNonNull(value, "pieceWork");
            return this;
        }

        public Builder items(Map<String, Integer> value) {
            this.items = Objects.requireNonNull(value, "items");
            return this;
        }

        public Builder localAvailability(Map<LocalActor, Integer> value) {
            this.localAvailability = Objects.requireNonNull(value, "localAvailability");
            return this;
        }

        /** Validates invariants and constructs the immutable {@link OpeningRecords}. */
        public OpeningRecords build() {
            return new OpeningRecords(
                    colonies,
                    deployments,
                    retainedConstructionPower,
                    candidateMemory,
                    researchWork,
                    queue,
                    pieceWork,
                    items,
                    localAvailability);
        }
    }
}
