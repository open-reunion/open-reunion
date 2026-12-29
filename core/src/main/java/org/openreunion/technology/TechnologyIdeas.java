package org.openreunion.technology;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;

/** Owns invention knowledge and scheduled idea countdowns in catalogue order. */
public final class TechnologyIdeas {
    private static final int UNSCHEDULED = -1;
    private static final int MENTAL_RADAR_WARNING_HOURS = 50;
    private static final int GALLEON_HOLD_HOURS = 10;

    private final List<InventionId> order;
    private final Map<InventionId, Idea> ideas = new HashMap<>();

    /** Result of visiting a scheduled idea once in an eligible hour. */
    public enum Visit {
        CONTINUE,
        MIDPOINT_WARNING,
        IDEA_READY
    }

    private record Idea(ResearchKnowledge knowledge, int hours) {}

    /** Starts with each invention's knowledge and no scheduled ideas. */
    public TechnologyIdeas(List<InventionId> catalogueOrder, Map<InventionId, ResearchKnowledge> initialKnowledge) {
        order = List.copyOf(catalogueOrder);
        var knowledge = Map.copyOf(initialKnowledge);
        for (var invention : order) {
            var state = knowledge.get(invention);
            if (state == null || ideas.putIfAbsent(invention, new Idea(state, UNSCHEDULED)) != null) {
                throw new IllegalArgumentException("Missing or duplicate initial invention knowledge");
            }
        }
        if (ideas.size() != knowledge.size()) {
            throw new IllegalArgumentException("Initial invention knowledge has an unknown invention");
        }
    }

    /** Restores invention knowledge and scheduled idea countdowns in catalogue order without consuming RNG. */
    public static TechnologyIdeas restore(
            List<InventionId> catalogueOrder,
            Map<InventionId, ResearchKnowledge> knowledgeMap,
            Map<InventionId, Integer> ideaHoursMap) {
        Objects.requireNonNull(catalogueOrder, "catalogueOrder");
        Objects.requireNonNull(knowledgeMap, "knowledgeMap");
        Objects.requireNonNull(ideaHoursMap, "ideaHoursMap");
        var instance = new TechnologyIdeas(catalogueOrder, knowledgeMap);
        for (var invention : instance.order) {
            Integer hours = ideaHoursMap.get(invention);
            if (hours == null || hours < UNSCHEDULED || hours > Short.MAX_VALUE) {
                throw new IllegalArgumentException("Invalid restored idea hours for " + invention.value());
            }
            ResearchKnowledge state = instance.ideas.get(invention).knowledge();
            instance.ideas.put(invention, new Idea(state, hours));
        }
        if (ideaHoursMap.size() != instance.order.size()) {
            throw new IllegalArgumentException("Restored idea hours map has an unknown invention");
        }
        return instance;
    }

    /** Schedules the first eligible contender. An ineligible attempt takes no draw. */
    public boolean schedule(InventionId invention, int baseHours, int randomBound, SemanticRandom random) {
        var idea = requireIdea(invention);
        if (idea.knowledge() != ResearchKnowledge.UNKNOWN || idea.hours() != UNSCHEDULED) {
            return false;
        }
        if (baseHours <= 0
                || randomBound < 0
                || randomBound > ReunionLcg32.MAX_WORD_BOUND
                || (long) baseHours + Math.max(0, randomBound - 1) > Short.MAX_VALUE) {
            throw new IllegalArgumentException("Idea countdown parameters out of range");
        }
        ideas.put(invention, new Idea(idea.knowledge(), baseHours + random.nextWord(randomBound)));
        return true;
    }

    public List<InventionId> inventionOrder() {
        return order;
    }

    public ResearchKnowledge knowledge(InventionId invention) {
        return requireIdea(invention).knowledge();
    }

    /** Returns the remaining idea countdown hours, or {@code -1} when unscheduled. */
    public int ideaHours(InventionId invention) {
        return requireIdea(invention).hours();
    }

    /**
     * Offers an unknown invention for analysis without consuming RNG or resetting remaining research work, clearing any
     * scheduled idea timer so a competing scheduled idea cannot later fire {@link #announce(InventionId)}.
     */
    public boolean offerForAnalysis(InventionId invention) {
        Idea idea = requireIdea(invention);
        if (idea.knowledge() != ResearchKnowledge.UNKNOWN) {
            return false;
        }
        ideas.put(invention, new Idea(ResearchKnowledge.FOR_ANALYSIS, UNSCHEDULED));
        return true;
    }

    /** Visits one invention after the hourly caller has admitted the developer guard. */
    public Visit visit(InventionId invention) {
        var idea = requireIdea(invention);
        if (idea.knowledge() != ResearchKnowledge.UNKNOWN || idea.hours() <= 0) {
            return Visit.CONTINUE;
        }
        int remaining = idea.hours() - 1;
        if (Inventions.GALLEON.equals(invention) && remaining == 0) {
            Idea tradeShip = ideas.get(Inventions.TRADE_SHIP);
            if (tradeShip != null && tradeShip.knowledge() != ResearchKnowledge.DONE) {
                remaining = GALLEON_HOLD_HOURS;
            }
        }
        ideas.put(invention, new Idea(idea.knowledge(), remaining));
        if (Inventions.MENTAL_RADAR.equals(invention) && remaining == MENTAL_RADAR_WARNING_HOURS) {
            return Visit.MIDPOINT_WARNING;
        }
        return remaining == 0 ? Visit.IDEA_READY : Visit.CONTINUE;
    }

    /** Publishes availability after the caller has validated the corresponding acknowledgement. */
    public void announce(InventionId invention) {
        var idea = requireIdea(invention);
        if (idea.hours() != 0 || idea.knowledge() != ResearchKnowledge.UNKNOWN) {
            throw new IllegalStateException("Idea is not ready to announce");
        }
        ideas.put(invention, new Idea(ResearchKnowledge.AVAILABLE, 0));
    }

    void setKnowledgePackagePrivate(InventionId invention, ResearchKnowledge nextKnowledge) {
        Idea current = requireIdea(invention);
        ideas.put(invention, new Idea(Objects.requireNonNull(nextKnowledge, "nextKnowledge"), current.hours()));
    }

    void clearIdeaHoursPackagePrivate(InventionId invention) {
        Idea current = requireIdea(invention);
        ideas.put(invention, new Idea(current.knowledge(), UNSCHEDULED));
    }

    private Idea requireIdea(InventionId invention) {
        var idea = ideas.get(Objects.requireNonNull(invention, "invention"));
        if (idea == null) {
            throw new IllegalArgumentException("Unknown invention");
        }
        return idea;
    }
}
