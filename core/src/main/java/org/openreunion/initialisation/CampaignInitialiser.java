package org.openreunion.initialisation;

import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.UUID;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics.Faction;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.SemanticRandom;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.time.GameDate;

/**
 * Constructs an isolated, ordinary funded New Game state from definitions, an admitted {@link NewGameSeed}, verified
 * {@code SAVE/INIT}, frozen Improvements, and a fresh semantic RNG stream.
 */
public final class CampaignInitialiser {
    public static final GameDate INITIAL_DATE = new GameDate(2927, 8, 13, 23);
    public static final int INITIAL_OPPORTUNITY_COUNTER = 0;
    public static final long INITIAL_CREDITS = 120_000L;
    public static final int INITIAL_PRODUCTION_RATE = 10;
    public static final int INITIAL_STORY_GRADE = 1;
    public static final int DEADLINE_BASE_HOURS = 6000;
    public static final int DEADLINE_RANDOM_BOUND = 400;

    private CampaignInitialiser() {}

    /** Detached initialised campaign values ready to install into a session. */
    public record InitialisedCampaign(
            UUID campaignId,
            HeroId hero,
            ImprovementSelections frozenImprovements,
            SemanticRandom random,
            int sampledDeadline,
            GameDate initialDate,
            int initialCounter,
            long credits,
            OreAmounts homeOres,
            int productionRate,
            int storyGrade,
            UniverseKnowledge universe,
            OrderedEntityRegistry<FacilityInstallation> facilities,
            TechnologyIdeas technology,
            StrategicState strategic) {
        public InitialisedCampaign {
            Objects.requireNonNull(campaignId, "campaignId");
            Objects.requireNonNull(hero, "hero");
            Objects.requireNonNull(frozenImprovements, "frozenImprovements");
            Objects.requireNonNull(random, "random");
            Objects.requireNonNull(initialDate, "initialDate");
            Objects.requireNonNull(homeOres, "homeOres");
            Objects.requireNonNull(universe, "universe");
            Objects.requireNonNull(facilities, "facilities");
            Objects.requireNonNull(technology, "technology");
            Objects.requireNonNull(strategic, "strategic");
        }
    }

    /** Starts the ordinary campaign from the admitted seed and verified {@code SAVE/INIT} opening installations. */
    public static InitialisedCampaign initialise(
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            AdmittedMediaSet media,
            HeroId hero,
            ImprovementSelections improvements,
            SemanticRandom random) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(seed, "seed");
        Objects.requireNonNull(media, "media");
        Objects.requireNonNull(hero, "hero");
        Objects.requireNonNull(improvements, "improvements");
        Objects.requireNonNull(random, "random");
        return initialiseSeed(catalogue, seed, InitialFacilities.load(catalogue, media), hero, improvements, random);
    }

    /** Starts from an admitted seed with installations supplied by a test fixture. */
    public static InitialisedCampaign initialiseSeed(
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            OrderedEntityRegistry<FacilityInstallation> facilities,
            HeroId hero,
            ImprovementSelections improvements,
            SemanticRandom random) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(seed, "seed");
        Objects.requireNonNull(facilities, "facilities");
        Objects.requireNonNull(hero, "hero");
        Objects.requireNonNull(improvements, "improvements");
        Objects.requireNonNull(random, "random");
        seed.requireCatalogue(catalogue);
        var states = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var ideas = new LinkedHashMap<InventionId, Integer>();
        for (var entry : seed.inventions()) {
            states.put(entry.id(), entry.knowledge());
            ideas.put(entry.id(), entry.ideaHours());
        }
        var technology = TechnologyIdeas.restore(
                seed.inventions().stream().map(InventionEntry::id).toList(), states, ideas);
        var factions = seed.politics().factions().stream().map(Faction::id).toList();
        int sampledDeadline = DEADLINE_BASE_HOURS + random.nextWord(DEADLINE_RANDOM_BOUND);
        var strategic = new StrategicState(
                seed.politics(),
                seed.forces().instantiate(factions),
                seed.records(),
                RetainedEconomyState.emptyWithStoryClocks(StoryClockState.initialForNewGame(sampledDeadline)));
        return new InitialisedCampaign(
                UUID.randomUUID(),
                hero,
                improvements,
                random,
                sampledDeadline,
                seed.date(),
                INITIAL_OPPORTUNITY_COUNTER,
                seed.credits(),
                seed.homeOres(),
                seed.productionRate(),
                seed.storyGrade(),
                seed.universe(),
                facilities,
                technology,
                strategic);
    }
}
