package org.openreunion.persistence;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate;

/**
 * Immutable detached semantic memento of a settled campaign boundary for native persistence.
 *
 * <p>Excludes presentation handles, host paths, and live LCG seeds or draw counts.
 */
public record CampaignSnapshot(
        String campaignId,
        long capturedRevision,
        String heroId,
        ImprovementSelections improvements,
        String ruleSetId,
        int ruleSetRevision,
        String catalogueSetId,
        String catalogueFingerprint,
        GameDate date,
        int opportunityCounter,
        ContinuationKind continuation,
        OpportunityGate.Phase admittedPhase,
        OpportunityGate.Context admittedContext,
        String activeScreen,
        long credits,
        OreAmounts homeOres,
        int productionRate,
        int storyGrade,
        int sampledDeadline,
        int elapsedHours,
        UniverseKnowledge universe,
        List<FacilityEntry> facilities,
        long facilityAllocatorLastSequence,
        List<InventionEntry> inventions,
        long noticeAllocatorLastSequence,
        StrategicState strategic) {

    public static final String RULE_SET_ID = "open-reunion-rules";
    public static final int RULE_SET_REVISION = 1;

    /** Retained names and separate system, parent, and body knowledge. */
    public record UniverseKnowledge(
            Map<BodyRef, String> names,
            Map<SystemId, SystemKnowledge> systems,
            Map<BodyRef.Planet, PlanetKnowledge> planets,
            List<BodyKnowledge> bodies) {
        public UniverseKnowledge {
            names = Map.copyOf(names);
            systems = Map.copyOf(systems);
            planets = Map.copyOf(planets);
            bodies = List.copyOf(bodies);
            if (bodies.stream().map(BodyKnowledge::body).distinct().count() != bodies.size()) {
                throw new IllegalArgumentException("Invalid universe knowledge");
            }
        }

        /** Builds a reduced universe snapshot marking every supplied system and planet as {@code EXPLORED}. */
        public static UniverseKnowledge explored(
                List<SystemId> systems, List<BodyRef.Planet> planets, List<BodyKnowledge> bodies) {
            return new UniverseKnowledge(
                    Map.of(),
                    indexVisible(systems, SystemKnowledge.EXPLORED),
                    indexVisible(planets, PlanetKnowledge.EXPLORED),
                    bodies);
        }

        private static <K, V> Map<K, V> indexVisible(List<K> entries, V value) {
            var indexed = new LinkedHashMap<K, V>();
            for (var entry : entries) {
                if (indexed.putIfAbsent(entry, value) != null) {
                    throw new IllegalArgumentException("Duplicate universe knowledge reference");
                }
            }
            return indexed;
        }

        /** Returns whether {@code systemId} has been opened ({@link SystemKnowledge#EXPLORED}). */
        public boolean isSystemOpen(SystemId systemId) {
            Objects.requireNonNull(systemId, "systemId");
            return systems.getOrDefault(systemId, SystemKnowledge.HIDDEN).isOpen();
        }

        /** Returns whether {@code planet} is known ({@link PlanetKnowledge#isKnown()}). */
        public boolean isPlanetKnown(BodyRef.Planet planet) {
            Objects.requireNonNull(planet, "planet");
            return planets.getOrDefault(planet, PlanetKnowledge.HIDDEN).isKnown();
        }

        /** Returns only the bodies exposed by the opened system and known parent. */
        public List<BodyKnowledge> knownBodies() {
            return bodies.stream()
                    .filter(entry -> {
                        var body = entry.body();
                        var planet = body.parentRef().orElseGet(() -> (BodyRef.Planet) body);
                        return isSystemOpen(body.system()) && isPlanetKnown(planet);
                    })
                    .toList();
        }

        /** Creates a mutable builder initialised with this universe knowledge. */
        public Builder toBuilder() {
            return new Builder(this);
        }

        /** Validated builder for {@link UniverseKnowledge}. */
        public static final class Builder {
            private Map<BodyRef, String> names;
            private Map<SystemId, SystemKnowledge> systems;
            private Map<BodyRef.Planet, PlanetKnowledge> planets;
            private List<BodyKnowledge> bodies;

            private Builder(UniverseKnowledge src) {
                this.names = src.names;
                this.systems = src.systems;
                this.planets = src.planets;
                this.bodies = src.bodies;
            }

            public Builder names(Map<BodyRef, String> value) {
                this.names = Objects.requireNonNull(value, "names");
                return this;
            }

            public Builder systems(Map<SystemId, SystemKnowledge> value) {
                this.systems = Objects.requireNonNull(value, "systems");
                return this;
            }

            public Builder planets(Map<BodyRef.Planet, PlanetKnowledge> value) {
                this.planets = Objects.requireNonNull(value, "planets");
                return this;
            }

            public Builder bodies(List<BodyKnowledge> value) {
                this.bodies = Objects.requireNonNull(value, "bodies");
                return this;
            }

            /** Validates invariants and constructs the immutable {@link UniverseKnowledge}. */
            public UniverseKnowledge build() {
                return new UniverseKnowledge(names, systems, planets, bodies);
            }
        }
    }

    /** Survey, information and mining readiness retained independently for a known body. */
    public record BodyKnowledge(BodyRef body, boolean surveyed, int infoLevel, boolean miningReady) {
        public BodyKnowledge {
            Objects.requireNonNull(body, "body");
            if (infoLevel < 0 || infoLevel > 100) {
                throw new IllegalArgumentException("Body information is outside the supported range");
            }
        }
    }

    /** Ordered persisted facility record with its monotonic unsigned 64-bit entity sequence. */
    public record FacilityEntry(long sequence, FacilityInstallation installation) {
        public FacilityEntry {
            if (sequence == 0L) {
                throw new IllegalArgumentException("Facility entity sequence cannot be zero");
            }
            Objects.requireNonNull(installation, "installation");
        }
    }

    /** Persisted invention state and scheduled idea countdown in catalogue order. */
    public record InventionEntry(InventionId id, ResearchKnowledge knowledge, int ideaHours) {
        public InventionEntry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(knowledge, "knowledge");
            if (ideaHours < -1 || ideaHours > Short.MAX_VALUE) {
                throw new IllegalArgumentException("Idea hours out of range: " + ideaHours);
            }
        }
    }

    public CampaignSnapshot {
        Objects.requireNonNull(campaignId, "campaignId");
        Objects.requireNonNull(heroId, "heroId");
        Objects.requireNonNull(improvements, "improvements");
        Objects.requireNonNull(ruleSetId, "ruleSetId");
        Objects.requireNonNull(catalogueSetId, "catalogueSetId");
        Objects.requireNonNull(catalogueFingerprint, "catalogueFingerprint");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(continuation, "continuation");
        Objects.requireNonNull(admittedPhase, "admittedPhase");
        Objects.requireNonNull(admittedContext, "admittedContext");
        Objects.requireNonNull(activeScreen, "activeScreen");
        Objects.requireNonNull(homeOres, "homeOres");
        Objects.requireNonNull(universe, "universe");
        Objects.requireNonNull(strategic, "strategic");
        Objects.requireNonNull(facilities, "facilities");
        Objects.requireNonNull(inventions, "inventions");
        if (campaignId.isBlank() || heroId.isBlank() || ruleSetId.isBlank()) {
            throw new IllegalArgumentException("Required identifiers must be non-blank");
        }
        if (capturedRevision < 0L || opportunityCounter < 0 || opportunityCounter > 65535 || elapsedHours < 0) {
            throw new IllegalArgumentException("Campaign counters out of range");
        }
        SettledInteraction interaction = strategic.economy().interaction();
        var expectedContext = switch (activeScreen) {
            case "COMMAND_ROOM",
                    "COLONY_SURFACE",
                    "COLONY_INFO",
                    "RESEARCH",
                    "INFO_BUY",
                    "STAR_MAP",
                    "FLEET_CONTROL",
                    "CARGO_MANIFEST",
                    "GROUP_COMPOSITION",
                    "SHIP_INFO",
                    "MESSAGES_LOG",
                    "MAIN_COMPUTER",
                    "TRADE_ROUTE_INSPECTOR" -> OpportunityGate.Context.RUNNING;
            case "PERSONNEL" ->
                interaction instanceof SettledInteraction.Advisor
                        ? OpportunityGate.Context.DISK
                        : OpportunityGate.Context.RUNNING;
            case "SPACE_LOCAL" ->
                interaction instanceof SettledInteraction.SpaceLocal
                        ? OpportunityGate.Context.DISK
                        : OpportunityGate.Context.RUNNING;
            case "CAMPAIGN_DISK", "ALIEN_TALK" -> OpportunityGate.Context.DISK;
            default -> throw new IllegalArgumentException("Unsupported saved screen: " + activeScreen);
        };
        if (admittedContext != expectedContext) {
            throw new IllegalArgumentException("Saved clock context does not match the screen");
        }
        if ("ALIEN_TALK".equals(activeScreen) && !(interaction instanceof SettledInteraction.AlienTalk)) {
            throw new IllegalArgumentException("ALIEN_TALK screen requires an AlienTalk interaction");
        }
        if (!"ALIEN_TALK".equals(activeScreen) && interaction instanceof SettledInteraction.AlienTalk) {
            throw new IllegalArgumentException("AlienTalk interaction requires ALIEN_TALK screen");
        }
        if (interaction instanceof SettledInteraction.Advisor && !"PERSONNEL".equals(activeScreen)) {
            throw new IllegalArgumentException("Advisor interaction requires PERSONNEL screen");
        }
        if (interaction instanceof SettledInteraction.SpaceLocal && !"SPACE_LOCAL".equals(activeScreen)) {
            throw new IllegalArgumentException("SpaceLocal interaction requires SPACE_LOCAL screen");
        }
        if (continuation == ContinuationKind.HOUR_READY
                && !OpportunityGate.isDue(opportunityCounter, admittedPhase, admittedContext)) {
            throw new IllegalArgumentException("Hour-ready continuation requires an admitted due opportunity");
        }
        if (continuation == ContinuationKind.HOUR_READY
                && admittedContext == OpportunityGate.Context.DISK
                && !"CAMPAIGN_DISK".equals(activeScreen)) {
            throw new IllegalArgumentException("Hour-ready continuation is not permitted on a paused dialogue screen");
        }
        if (credits < Integer.MIN_VALUE || credits > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Treasury balance exceeds the signed Credit range");
        }
        if (productionRate <= 0 || storyGrade < 1 || sampledDeadline < 6000 || sampledDeadline > 6399) {
            throw new IllegalArgumentException("Campaign invariants out of range");
        }
        facilities = List.copyOf(facilities);
        inventions = List.copyOf(inventions);
    }

    /** Creates a mutable builder initialised with this snapshot's values. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /** Validated builder for {@link CampaignSnapshot}. */
    public static final class Builder {
        private String campaignId;
        private long capturedRevision;
        private String heroId;
        private ImprovementSelections improvements;
        private String ruleSetId;
        private int ruleSetRevision;
        private String catalogueSetId;
        private String catalogueFingerprint;
        private GameDate date;
        private int opportunityCounter;
        private ContinuationKind continuation;
        private OpportunityGate.Phase admittedPhase;
        private OpportunityGate.Context admittedContext;
        private String activeScreen;
        private long credits;
        private OreAmounts homeOres;
        private int productionRate;
        private int storyGrade;
        private int sampledDeadline;
        private int elapsedHours;
        private UniverseKnowledge universe;
        private List<FacilityEntry> facilities;
        private long facilityAllocatorLastSequence;
        private List<InventionEntry> inventions;
        private long noticeAllocatorLastSequence;
        private StrategicState strategic;

        private Builder(CampaignSnapshot src) {
            this.campaignId = src.campaignId;
            this.capturedRevision = src.capturedRevision;
            this.heroId = src.heroId;
            this.improvements = src.improvements;
            this.ruleSetId = src.ruleSetId;
            this.ruleSetRevision = src.ruleSetRevision;
            this.catalogueSetId = src.catalogueSetId;
            this.catalogueFingerprint = src.catalogueFingerprint;
            this.date = src.date;
            this.opportunityCounter = src.opportunityCounter;
            this.continuation = src.continuation;
            this.admittedPhase = src.admittedPhase;
            this.admittedContext = src.admittedContext;
            this.activeScreen = src.activeScreen;
            this.credits = src.credits;
            this.homeOres = src.homeOres;
            this.productionRate = src.productionRate;
            this.storyGrade = src.storyGrade;
            this.sampledDeadline = src.sampledDeadline;
            this.elapsedHours = src.elapsedHours;
            this.universe = src.universe;
            this.facilities = src.facilities;
            this.facilityAllocatorLastSequence = src.facilityAllocatorLastSequence;
            this.inventions = src.inventions;
            this.noticeAllocatorLastSequence = src.noticeAllocatorLastSequence;
            this.strategic = src.strategic;
        }

        public Builder campaignId(String value) {
            this.campaignId = Objects.requireNonNull(value, "campaignId");
            return this;
        }

        public Builder capturedRevision(long value) {
            this.capturedRevision = value;
            return this;
        }

        public Builder heroId(String value) {
            this.heroId = Objects.requireNonNull(value, "heroId");
            return this;
        }

        public Builder improvements(ImprovementSelections value) {
            this.improvements = Objects.requireNonNull(value, "improvements");
            return this;
        }

        public Builder ruleSetId(String value) {
            this.ruleSetId = Objects.requireNonNull(value, "ruleSetId");
            return this;
        }

        public Builder ruleSetRevision(int value) {
            this.ruleSetRevision = value;
            return this;
        }

        public Builder catalogueSetId(String value) {
            this.catalogueSetId = Objects.requireNonNull(value, "catalogueSetId");
            return this;
        }

        public Builder catalogueFingerprint(String value) {
            this.catalogueFingerprint = Objects.requireNonNull(value, "catalogueFingerprint");
            return this;
        }

        public Builder date(GameDate value) {
            this.date = Objects.requireNonNull(value, "date");
            return this;
        }

        public Builder opportunityCounter(int value) {
            this.opportunityCounter = value;
            return this;
        }

        public Builder continuation(ContinuationKind value) {
            this.continuation = Objects.requireNonNull(value, "continuation");
            return this;
        }

        public Builder admittedPhase(OpportunityGate.Phase value) {
            this.admittedPhase = Objects.requireNonNull(value, "admittedPhase");
            return this;
        }

        public Builder admittedContext(OpportunityGate.Context value) {
            this.admittedContext = Objects.requireNonNull(value, "admittedContext");
            return this;
        }

        public Builder activeScreen(String value) {
            this.activeScreen = Objects.requireNonNull(value, "activeScreen");
            return this;
        }

        public Builder credits(long value) {
            this.credits = value;
            return this;
        }

        public Builder homeOres(OreAmounts value) {
            this.homeOres = Objects.requireNonNull(value, "homeOres");
            return this;
        }

        public Builder productionRate(int value) {
            this.productionRate = value;
            return this;
        }

        public Builder storyGrade(int value) {
            this.storyGrade = value;
            return this;
        }

        public Builder sampledDeadline(int value) {
            this.sampledDeadline = value;
            return this;
        }

        public Builder elapsedHours(int value) {
            this.elapsedHours = value;
            return this;
        }

        public Builder universe(UniverseKnowledge value) {
            this.universe = Objects.requireNonNull(value, "universe");
            return this;
        }

        public Builder facilities(List<FacilityEntry> value) {
            this.facilities = Objects.requireNonNull(value, "facilities");
            return this;
        }

        public Builder facilityAllocatorLastSequence(long value) {
            this.facilityAllocatorLastSequence = value;
            return this;
        }

        public Builder inventions(List<InventionEntry> value) {
            this.inventions = Objects.requireNonNull(value, "inventions");
            return this;
        }

        public Builder noticeAllocatorLastSequence(long value) {
            this.noticeAllocatorLastSequence = value;
            return this;
        }

        public Builder strategic(StrategicState value) {
            this.strategic = Objects.requireNonNull(value, "strategic");
            return this;
        }

        /** Validates invariants and constructs the immutable {@link CampaignSnapshot}. */
        public CampaignSnapshot build() {
            return new CampaignSnapshot(
                    campaignId,
                    capturedRevision,
                    heroId,
                    improvements,
                    ruleSetId,
                    ruleSetRevision,
                    catalogueSetId,
                    catalogueFingerprint,
                    date,
                    opportunityCounter,
                    continuation,
                    admittedPhase,
                    admittedContext,
                    activeScreen,
                    credits,
                    homeOres,
                    productionRate,
                    storyGrade,
                    sampledDeadline,
                    elapsedHours,
                    universe,
                    facilities,
                    facilityAllocatorLastSequence,
                    inventions,
                    noticeAllocatorLastSequence,
                    strategic);
        }
    }
}
