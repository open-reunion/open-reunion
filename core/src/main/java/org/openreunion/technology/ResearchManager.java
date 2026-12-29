package org.openreunion.technology;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.technology.ResearchRequirement;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.random.SemanticRandom;

/**
 * Owns invention research progress, start/pause/switch transitions, hourly research advancement, and completion-time
 * follow-on scheduling without exposing an arbitrary state setter.
 */
public final class ResearchManager {
    public static final int INITIAL_WORK = 10_000;

    private final TechnologyIdeas technology;
    private final LinkedHashMap<InventionId, Integer> remainingWork;
    private InventionId activeResearch;

    /** Result of attempting to start or pause research or analysis on an invention. */
    public enum ToggleOutcome {
        STARTED,
        PAUSED,
        UNAVAILABLE,
        ALREADY_DONE
    }

    /** Follow-on ideas, advisory lines, and force-permission unlocks produced upon acknowledging completion. */
    public record CompletionFollowOn(
            List<InventionId> scheduledIdeas,
            List<Integer> messageLineNumbers,
            boolean enableFleetAccess,
            List<Integer> unlockedGroupKindIndices) {
        public static final CompletionFollowOn NONE = new CompletionFollowOn(List.of(), List.of(), false, List.of());

        public CompletionFollowOn {
            scheduledIdeas = List.copyOf(scheduledIdeas);
            messageLineNumbers = List.copyOf(messageLineNumbers);
            unlockedGroupKindIndices = List.copyOf(unlockedGroupKindIndices);
        }
    }

    private ResearchManager(
            TechnologyIdeas technology, LinkedHashMap<InventionId, Integer> remainingWork, InventionId activeResearch) {
        this.technology = Objects.requireNonNull(technology, "technology");
        this.remainingWork = Objects.requireNonNull(remainingWork, "remainingWork");
        this.activeResearch = activeResearch;
    }

    /**
     * Restores research work with no active project selected alongside {@link TechnologyIdeas} without consuming RNG.
     */
    public static ResearchManager restore(TechnologyIdeas technology, Map<InventionId, Integer> workMap) {
        return restoreInternal(technology, workMap, null);
    }

    /**
     * Restores research work and an active project selector alongside {@link TechnologyIdeas} without consuming RNG.
     *
     * <p>{@code activeResearch} must be in {@link ResearchKnowledge#DEVELOPING} or {@link ResearchKnowledge#ANALYSING}.
     */
    public static ResearchManager restoreActive(
            TechnologyIdeas technology, Map<InventionId, Integer> workMap, InventionId activeResearch) {
        Objects.requireNonNull(activeResearch, "activeResearch");
        return restoreInternal(technology, workMap, activeResearch);
    }

    private static ResearchManager restoreInternal(
            TechnologyIdeas technology, Map<InventionId, Integer> workMap, InventionId activeResearchOrNull) {
        Objects.requireNonNull(technology, "technology");
        Objects.requireNonNull(workMap, "workMap");
        var copiedWork = new LinkedHashMap<InventionId, Integer>(
                technology.inventionOrder().size());
        for (InventionId id : technology.inventionOrder()) {
            Integer work = workMap.get(id);
            if (work == null) {
                throw new IllegalArgumentException("Missing remaining research work for " + id.value());
            }
            copiedWork.put(id, work);
        }
        if (copiedWork.size() != workMap.size()) {
            throw new IllegalArgumentException("Research work map contains an unknown invention");
        }
        if (activeResearchOrNull != null) {
            ResearchKnowledge state = technology.knowledge(activeResearchOrNull);
            if (state != ResearchKnowledge.DEVELOPING && state != ResearchKnowledge.ANALYSING) {
                throw new IllegalArgumentException(
                        "Active research selection requires DEVELOPING or ANALYSING state for "
                                + activeResearchOrNull.value());
            }
        }
        return new ResearchManager(technology, copiedWork, activeResearchOrNull);
    }

    public TechnologyIdeas technology() {
        return technology;
    }

    /** Returns the currently selected active research project, if any. */
    public Optional<InventionId> activeResearch() {
        return Optional.ofNullable(activeResearch);
    }

    /** Returns the signed remaining research work for {@code invention}. */
    public int remainingWork(InventionId invention) {
        Integer work = remainingWork.get(Objects.requireNonNull(invention, "invention"));
        if (work == null) {
            throw new IllegalArgumentException("Unknown invention: " + invention.value());
        }
        return work;
    }

    /** Returns an unmodifiable view of remaining work in catalogue order. */
    public Map<InventionId, Integer> remainingWorkSnapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(remainingWork));
    }

    /**
     * Toggles active research or analysis on {@code invention}, preserving accumulated work on pause and pausing any
     * previously selected active project before starting a replacement.
     */
    public ToggleOutcome toggleProject(InventionId invention) {
        Objects.requireNonNull(invention, "invention");
        ResearchKnowledge current = technology.knowledge(invention);
        return switch (current) {
            case UNKNOWN -> ToggleOutcome.UNAVAILABLE;
            case DONE -> ToggleOutcome.ALREADY_DONE;
            case DEVELOPING -> {
                technology.setKnowledgePackagePrivate(invention, ResearchKnowledge.AVAILABLE);
                if (invention.equals(activeResearch)) {
                    activeResearch = null;
                }
                yield ToggleOutcome.PAUSED;
            }
            case ANALYSING -> {
                technology.setKnowledgePackagePrivate(invention, ResearchKnowledge.FOR_ANALYSIS);
                if (invention.equals(activeResearch)) {
                    activeResearch = null;
                }
                yield ToggleOutcome.PAUSED;
            }
            case AVAILABLE -> {
                pauseActiveSelection();
                technology.setKnowledgePackagePrivate(invention, ResearchKnowledge.DEVELOPING);
                activeResearch = invention;
                yield ToggleOutcome.STARTED;
            }
            case FOR_ANALYSIS -> {
                pauseActiveSelection();
                technology.setKnowledgePackagePrivate(invention, ResearchKnowledge.ANALYSING);
                activeResearch = invention;
                yield ToggleOutcome.STARTED;
            }
        };
    }

    /**
     * Advances all active projects in ascending catalogue order under shared developer, loan, and university-course
     * guards, clamping completed projects to {@code 0}, installing {@link ResearchKnowledge#DONE}, and clearing
     * {@link #activeResearch()} before completion notices are emitted.
     */
    public List<InventionId> advanceHour(
            DefinitionCatalogue catalogue,
            int developerExperience,
            DisciplineLevels developerSkills,
            boolean developerInCourse) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(developerSkills, "developerSkills");
        if (developerExperience <= 0 || developerInCourse) {
            return List.of();
        }
        var completed = new ArrayList<InventionId>();
        for (InventionId id : technology.inventionOrder()) {
            if (advanceSingleInvention(id, catalogue, developerExperience, developerSkills, developerInCourse)) {
                completed.add(id);
            }
        }
        return List.copyOf(completed);
    }

    /**
     * Advances a single invention by one hourly research step under shared developer, loan, and university-course
     * guards, returning {@code true} if it reached {@link ResearchKnowledge#DONE} on this visit (clearing
     * {@link #activeResearch()} before completion notification).
     */
    public boolean advanceSingleInvention(
            InventionId id,
            DefinitionCatalogue catalogue,
            int developerExperience,
            DisciplineLevels developerSkills,
            boolean developerInCourse) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(developerSkills, "developerSkills");
        if (developerExperience <= 0 || developerInCourse) {
            return false;
        }
        ResearchKnowledge state = technology.knowledge(id);
        if (state != ResearchKnowledge.DEVELOPING && state != ResearchKnowledge.ANALYSING) {
            return false;
        }
        InventionDefinition def = catalogue.invention(id);
        ResearchRequirement req = def.research();
        int shortfall = skillShortfall(req.requiredSkills(), developerSkills);
        int limit = INITIAL_WORK - (INITIAL_WORK / (shortfall + 1));
        int rem = remainingWork.get(id);
        short signedBase = (short) req.baseTime();
        if (rem > limit && signedBase > 0) {
            int decrement = (developerExperience * INITIAL_WORK) / signedBase;
            rem -= decrement;
        }
        if (rem <= 0) {
            remainingWork.put(id, 0);
            technology.setKnowledgePackagePrivate(id, ResearchKnowledge.DONE);
            activeResearch = null;
            return true;
        }
        remainingWork.put(id, rem);
        return false;
    }

    /**
     * Executes guarded completion-time idea schedules, advisory lines, and group permissions after the player
     * acknowledges an ordinary research completion notice.
     */
    public CompletionFollowOn applyCompletionFollowOn(InventionId completed, SemanticRandom random) {
        Objects.requireNonNull(completed, "completed");
        Objects.requireNonNull(random, "random");
        if (completed.equals(Inventions.SATELLITE_CARRIER)) {
            return new CompletionFollowOn(List.of(), List.of(), true, List.of(3));
        } else if (completed.equals(Inventions.MINER_STATION)) {
            List<InventionId> ideas = technology.schedule(Inventions.TRANSFER_SHIP, 30, 10, random)
                    ? List.of(Inventions.TRANSFER_SHIP)
                    : List.of();
            return new CompletionFollowOn(ideas, List.of(3), false, List.of());
        } else if (completed.equals(Inventions.TRANSFER_SHIP)) {
            return new CompletionFollowOn(List.of(), List.of(), true, List.of(1));
        } else if (completed.equals(Inventions.HUNTER)) {
            return new CompletionFollowOn(List.of(), List.of(), false, List.of(0));
        } else if (completed.equals(Inventions.TWIN_LASER_GUN)) {
            List<InventionId> ideas =
                    technology.schedule(Inventions.GALLEON, 200, 30, random) ? List.of(Inventions.GALLEON) : List.of();
            return new CompletionFollowOn(ideas, List.of(), false, List.of());
        } else if (completed.equals(Inventions.HYPERSPACE_DRIVE)) {
            List<InventionId> ideas =
                    technology.schedule(Inventions.GALLEON, 50, 70, random) ? List.of(Inventions.GALLEON) : List.of();
            return new CompletionFollowOn(ideas, List.of(12), false, List.of());
        } else if (completed.equals(Inventions.DESTROYER)) {
            List<InventionId> ideas = technology.schedule(Inventions.SPACE_STATION, 50, 70, random)
                    ? List.of(Inventions.SPACE_STATION)
                    : List.of();
            return new CompletionFollowOn(ideas, List.of(22), false, List.of());
        }
        return CompletionFollowOn.NONE;
    }

    /**
     * Grants {@link ResearchKnowledge#DONE} directly (for diplomatic/story rewards) without running completion
     * follow-ons or consuming RNG.
     */
    public boolean grantDirectly(InventionId invention) {
        Objects.requireNonNull(invention, "invention");
        if (technology.knowledge(invention) != ResearchKnowledge.UNKNOWN) {
            return false;
        }
        remainingWork.put(invention, 0);
        technology.clearIdeaHoursPackagePrivate(invention);
        technology.setKnowledgePackagePrivate(invention, ResearchKnowledge.DONE);
        if (invention.equals(activeResearch)) {
            activeResearch = null;
        }
        return true;
    }

    /**
     * Computes true completion percentage ({@code 0..100}) from remaining research work using integer truncation after
     * clamping to {@code 0..10000}.
     */
    public static int completedPercent(int remainingWork) {
        int clamped = Math.clamp(remainingWork, 0, INITIAL_WORK);
        return (INITIAL_WORK - clamped) / 100;
    }

    /** Computes non-negative developer discipline shortfall relative to {@code required}. */
    public static int skillShortfall(DisciplineLevels required, DisciplineLevels actual) {
        return Math.max(0, required.mathematics() - actual.mathematics())
                + Math.max(0, required.physics() - actual.physics())
                + Math.max(0, required.electronics() - actual.electronics())
                + Math.max(0, required.artificialIntelligence() - actual.artificialIntelligence());
    }

    private void pauseActiveSelection() {
        if (activeResearch == null) {
            return;
        }
        ResearchKnowledge activeState = technology.knowledge(activeResearch);
        if (activeState == ResearchKnowledge.DEVELOPING) {
            technology.setKnowledgePackagePrivate(activeResearch, ResearchKnowledge.AVAILABLE);
        } else if (activeState == ResearchKnowledge.ANALYSING) {
            technology.setKnowledgePackagePrivate(activeResearch, ResearchKnowledge.FOR_ANALYSIS);
        }
        activeResearch = null;
    }
}
