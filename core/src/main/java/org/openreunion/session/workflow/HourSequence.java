package org.openreunion.session.workflow;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.openreunion.colonies.CivilNoticeEvent;
import org.openreunion.colonies.ColonyCivilSimulator;
import org.openreunion.colonies.ColonyCivilSimulator.CivilBodySession;
import org.openreunion.colonies.ColonyState;
import org.openreunion.colonies.DiscoveryEvaluator;
import org.openreunion.colonies.DiscoveryEvaluator.DiscoveryResult;
import org.openreunion.colonies.ReconnaissanceState;
import org.openreunion.colonies.ReconnaissanceState.BodyReconRecord;
import org.openreunion.colonies.ReconnaissanceState.DateSamples;
import org.openreunion.colonies.ReconnaissanceState.ReconMilestone;
import org.openreunion.colonies.ReconnaissanceState.ReconVisitOutcome;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.RecipeId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
import org.openreunion.definitions.StandardCampaignKeys.Facilities;
import org.openreunion.definitions.StandardCampaignKeys.Factions;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.definitions.StandardCampaignKeys.Surfaces;
import org.openreunion.definitions.StandardCampaignKeys.Systems;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.eran.EranRescueTalk;
import org.openreunion.diplomacy.jaanosian.DistressHelpTalk;
import org.openreunion.diplomacy.jaanosian.HyperspaceDeviceTalk;
import org.openreunion.diplomacy.kall.StarfighterGiftTalk;
import org.openreunion.diplomacy.morgrul.PrisonerTalk;
import org.openreunion.diplomacy.syonian.SyonianTalk;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityIdAllocator;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.BodyCapacityResolver;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.FleetEquipmentTables;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.forces.TradeRouteTransfer;
import org.openreunion.forces.TradeRouteTransfer.LoadOutcome;
import org.openreunion.forces.TradeRouteTransfer.UnloadOutcome;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.manufacturing.ManufacturingState;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.LocalActor;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.MessageLogEntry;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.politics.Politics;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.spacelocal.LocalJobReturnEvent;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.stores.Stores;
import org.openreunion.technology.ResearchManager;
import org.openreunion.technology.ResearchManager.CompletionFollowOn;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.treasury.Treasury;

/**
 * Authoritative single-dispatcher hourly simulation driver preserving exact phase ordering and resumable mid-hour
 * caller state across blocking notices and terminal home collapse/revolt.
 */
final class HourSequence {
    private static final List<FactionId> LEAGUE_MEMBERS =
            List.of(Factions.LISONIAN, Factions.UNDORLING, Factions.HIRACHI, Factions.DRUEDIAN);

    private enum TravelSubstep {
        ADVANCE,
        DRIFTING_SHIP_CHECK,
        SYSTEM_EXPLORE,
        SYSTEM_PLANET_DISCOVERY,
        MOON_EXPLORATION,
        BODY_CONTACT,
        FORCE_CONTACT
    }

    private enum DispatcherStage {
        IDLE,
        IDEAS,
        STORY_TIMERS,
        RESEARCH,
        MANUFACTURING,
        PERSONNEL_NOTICES,
        FOUNDING,
        CONSTRUCTION,
        STARTER_SETUP,
        CIVIL,
        RECONNAISSANCE,
        DISCOVERY,
        DISCOVERY_NAMING,
        TREASURY_SETTLE,
        MINING,
        FLEET_TRAVEL,
        TRADE_ROUTES,
        FOREIGN_FORCE_TRAVEL,
        SPACE_LOCAL
    }

    sealed interface PendingScreenTransition
            permits PendingScreenTransition.None,
                    PendingScreenTransition.EnterAlienTalk,
                    PendingScreenTransition.EnterAlienScene,
                    PendingScreenTransition.EnterSpaceCombat {
        record None() implements PendingScreenTransition {}

        record EnterAlienTalk(AlienTalkTable table) implements PendingScreenTransition {}

        record EnterAlienScene(int sceneId) implements PendingScreenTransition {}

        record EnterSpaceCombat(
                BodyRef.Planet battlePlanet,
                BodyRef battleBody,
                FactionId attackerFaction,
                LocalisedText attackerDisplayName,
                int attackerForceNumber,
                boolean groundMode,
                boolean raceMissionHigh)
                implements PendingScreenTransition {
            public EnterSpaceCombat {
                Objects.requireNonNull(battlePlanet, "battlePlanet");
                Objects.requireNonNull(battleBody, "battleBody");
                BodyRef.Planet bodyParent = battleBody.parentRef().orElseGet(() -> (BodyRef.Planet) battleBody);
                if (!bodyParent.equals(battlePlanet)) {
                    throw new IllegalArgumentException(
                            "battleBody must belong to battlePlanet: " + battleBody + " vs " + battlePlanet);
                }
                Objects.requireNonNull(attackerFaction, "attackerFaction");
                Objects.requireNonNull(attackerDisplayName, "attackerDisplayName");
                if (attackerForceNumber < 0) {
                    throw new IllegalArgumentException(
                            "attackerForceNumber cannot be negative: " + attackerForceNumber);
                }
            }
        }
    }

    /** Rich sealed notification emitted by the full hourly dispatcher at resumable intra-hour yield points. */
    sealed interface BlockingNotification
            permits IdeaReadyNotification,
                    CourseNotification,
                    CivilNotification,
                    DiscoveryNotification,
                    LocalJobNotification,
                    ResearchCompletedNotification,
                    ResearchAdvisoryNotification,
                    MoonExplorationNotification,
                    ReconNotification,
                    SatelliteTheftNotification,
                    FirstContactNotification,
                    StoryMessageLineNotification,
                    ColonyFoundedNotification,
                    CampaignAlertNotification {
        EntityId id();
    }

    record IdeaReadyNotification(EntityId id, InventionId invention) implements BlockingNotification {}

    record CourseNotification(EntityId id, StaffRole role) implements BlockingNotification {}

    record CivilNotification(EntityId id, CivilNoticeEvent event) implements BlockingNotification {}

    record DiscoveryNotification(EntityId id, BodyRef.Planet body, DiscoveryRoute route, String currentName)
            implements BlockingNotification {}

    record LocalJobNotification(EntityId id, LocalJobReturnEvent event) implements BlockingNotification {}

    record ResearchCompletedNotification(EntityId id, InventionId invention) implements BlockingNotification {}

    record ResearchAdvisoryNotification(EntityId id, InventionId invention, int messageLine)
            implements BlockingNotification {}

    record MoonExplorationNotification(EntityId id, BodyRef body, boolean byCarrier, String bodyName)
            implements BlockingNotification {}

    record ReconNotification(EntityId id, ReconMilestone milestone, String bodyName) implements BlockingNotification {}

    record SatelliteTheftNotification(EntityId id, LocalisedText detail) implements BlockingNotification {
        SatelliteTheftNotification {
            Objects.requireNonNull(detail, "detail");
        }
    }

    record FirstContactNotification(
            EntityId id,
            FactionId factionId,
            LocalisedText factionName,
            String systemName,
            BodyRef body,
            LocalisedText text)
            implements BlockingNotification {
        FirstContactNotification {
            Objects.requireNonNull(factionName, "factionName");
            Objects.requireNonNull(text, "text");
        }
    }

    record StoryMessageLineNotification(EntityId id, int lineNumber, String subjectId)
            implements BlockingNotification {}

    record ColonyFoundedNotification(EntityId id, BodyRef body, String bodyName) implements BlockingNotification {}

    record CampaignAlertNotification(
            EntityId id, String kind, String factionId, String targetId, LocalisedText localisedText)
            implements BlockingNotification {
        CampaignAlertNotification {
            Objects.requireNonNull(localisedText, "localisedText");
        }
    }

    private final OpportunityGate gate;
    private final TechnologyIdeas technology;
    private final EntityIdAllocator noticeIds;
    private final ArrayDeque<MessageLogEntry> messageLog = new ArrayDeque<>(RetainedEconomyState.MAX_MESSAGES);

    private GameDate date;
    private int nextIdea;
    private BlockingNotification pending;

    // Optional full campaign world collaborators (null in lightweight idea-only tests).
    private final DefinitionCatalogue catalogue;
    private final Treasury treasury;
    private final Stores stores;
    private final PersonnelState personnel;
    private final FacilityManager facilities;
    private Forces forces;
    private Politics politics;
    private boolean faultMidHomeLoss;
    private final Map<BodyRef, ColonyState> colonies;
    private final SpaceLocalState spaceLocal;
    private final Map<SystemId, SystemKnowledge> systemKnowledge;
    private final Map<BodyRef.Planet, PlanetKnowledge> planetKnowledge;
    private final Map<BodyRef, Integer> bodyDroids;
    private final ResearchManager researchManager;
    private final ManufacturingState manufacturing;
    private final ReconnaissanceState reconnaissance;
    private final boolean stationExpansionEnabled;
    private final boolean storageAlertsEnabled;
    private final boolean extendedBuildingsEnabled;
    private final boolean tradeRoutesEnabled;
    private final Function<String, String> bodyNameLookup;
    private boolean onSurfaceScreen;
    private boolean unsafeFoundingContext;
    private BodyRef watchedSurfaceBody;
    private Optional<SurfaceTerrain> watchedSurfaceTerrain = Optional.empty();
    private Optional<GameDate> lastDiscoveryDate;
    private final StoryClockController storyClock;
    private final SpyReportDispatcher spyReports = new SpyReportDispatcher();
    private final SystemAnnihilationService annihilation = new SystemAnnihilationService();
    private final StoryClockController.Host storyHost = new StoryClockHost();
    private final SystemAnnihilationService.Host annihilationHost = new AnnihilationHost();
    private final Map<BodyRef, Integer> bodySpyShips;
    private final Map<BodyRef, Integer> bodySolarSats;

    // Live within-hour resumable cursor & state.
    private DispatcherStage stage = DispatcherStage.IDLE;
    private boolean currentWorkingDeveloper;
    private int storyGrade = 1;
    private boolean pendingJaanosianTimerInit;
    private boolean pendingLoanReturnPostAck;
    private boolean pendingMeeting2PostAck;
    private boolean pendingSosPostAck;
    private boolean pendingSosTranslated;
    private boolean pendingFallPostAck;
    private boolean pendingDeviceRevealPostAck;
    private boolean pendingFirstJumpScenePostAck;
    private boolean pendingKallTalkPostAck;
    private boolean pendingKallTurnPostAck;
    private boolean pendingRadioOfferPostAck;
    private boolean pendingJadeRadioPostAck;
    private long pendingJadeRadioCost;
    private String pendingJadeRadioLocalForceName = "";
    private boolean jadeForceCreatedOnAck;
    private boolean pendingDriftingShipTalkPostAck;
    private boolean pendingExplorer1Line21PostAck;
    private boolean pendingExplorer1Line36PostAck;
    private boolean pendingExplorer2Line31PostAck;
    private boolean pendingMorgrulAttack2PostAck;
    private boolean pendingMorgrulAttack3PostAck;
    private boolean pendingMorgrulAttack3LineAfterWave2;
    private PendingGroundPrincipalConquest pendingGroundPrincipalConquest;
    private boolean pendingMorgrulLine35PostAck;
    private boolean pendingLeagueLine32PostAck;
    private boolean pendingMorgrulAttack3GroundPostAck;
    private boolean pendingMorgrulAttack3GroundLineAfterWave2;
    private boolean pendingGroundWave2PostConquest;
    private boolean pendingGroundWave3PostConquest;
    private boolean pendingAntaresWarnPostAck;
    private boolean pendingAntaresRescueTalkPostAck;
    private boolean pendingAntaresDestroyPostAck;
    private boolean pendingLeagueContactPostAck;
    private boolean pendingSyonianTalkPostAck;
    private boolean pendingEarthContactPostAck;
    private Optional<EranMissionTarget> pendingEranDealReturn = Optional.empty();
    private PendingScreenTransition.EnterSpaceCombat pendingCombatPostAck;
    private int pendingHologramVecOrdinal;
    private final Deque<PendingScreenTransition> pendingScreenTransitions = new ArrayDeque<>();
    private PendingMinerStationAutoPlace pendingMinerStationAutoPlace;

    private record PendingGroundPrincipalConquest(
            BodyRef body, FactionId principalOwner, Optional<SurfaceTerrain> watchedTerrain, int facilityLimit) {}

    private record PendingMinerStationAutoPlace(
            BodyRef body, Optional<SurfaceTerrain> watchedTerrain, int facilityLimit) {}

    private TravelSubstep travelSubstep = TravelSubstep.ADVANCE;
    private int forceScanFactionIndex;
    private final List<BodyRef.Planet> pendingTravelDiscoveryPlanets = new ArrayList<>();
    private int pendingTravelDiscoveryCursor;
    private final Set<EntityId> fleetsJumpedThisHour = new HashSet<>();
    private int foreignFactionCursor;
    private int foreignForceSubstep;
    private int foreignForceCursor;
    private int nextResearchInventionIndex;
    private final ArrayDeque<PendingAdvisory> pendingResearchAdvisories = new ArrayDeque<>();
    private int personnelCourseStep;
    private int foundingBodyCursor;
    private final Set<BodyRef> newlyFoundedThisHour = new HashSet<>();
    private final List<BodyRef> civilBodyOrder = new ArrayList<>();
    private int civilBodyCursor;
    private CivilBodySession activeCivilSession;
    private boolean reconPrepared;
    private int reconBodyCursor;
    private final List<ReconMilestone> pendingReconMilestones = new ArrayList<>();
    private int nextReconMilestoneIndex;
    private long pendingTaxTwentyFourths;
    private boolean pendingHomeDestruction;
    private int nextTravelFleetIndex;
    private final List<LocalJobReturnEvent> pendingLocalEvents = new ArrayList<>();
    private int nextLocalEventIndex;
    private TerminalOutcome terminalOutcome = new TerminalOutcome.None();

    private record PendingAdvisory(InventionId invention, int line) {}

    /** Creates a builder for a full-campaign hourly dispatcher. */
    static Builder builder(GameDate date, int counter, TechnologyIdeas technology, DefinitionCatalogue catalogue) {
        return new Builder(date, counter, technology, catalogue);
    }

    private HourSequence(Builder builder) {
        this.date = builder.date;
        this.gate = new OpportunityGate(builder.counter);
        this.technology = builder.technology;
        this.noticeIds =
                EntityIdAllocator.restore(EntityKind.NOTICE, "", builder.noticeAllocatorLastSequence, List.of());
        if (builder.restoredMessages.size() > RetainedEconomyState.MAX_MESSAGES) {
            throw new IllegalArgumentException("Restored messages exceed capacity");
        }
        this.messageLog.addAll(builder.restoredMessages);
        this.catalogue = builder.catalogue;
        this.treasury = builder.treasury;
        this.stores = builder.stores;
        this.personnel = builder.personnel;
        this.facilities = builder.facilities;
        this.forces = builder.forces;
        this.politics = builder.politics;
        this.colonies = builder.colonies;
        this.spaceLocal = builder.spaceLocal;
        this.systemKnowledge = builder.systemKnowledge;
        this.planetKnowledge = builder.planetKnowledge;
        this.bodyDroids = builder.bodyDroids;
        this.lastDiscoveryDate = builder.lastDiscoveryDate;
        this.stationExpansionEnabled = builder.stationExpansionEnabled;
        this.storageAlertsEnabled = builder.storageAlertsEnabled;
        this.extendedBuildingsEnabled = builder.extendedBuildingsEnabled;
        this.tradeRoutesEnabled = builder.tradeRoutesEnabled;
        this.bodyNameLookup = builder.bodyNameLookup;
        this.onSurfaceScreen = builder.onSurfaceScreen;
        this.researchManager =
                builder.researchManager != null ? builder.researchManager : defaultResearchManager(builder.technology);
        this.manufacturing =
                builder.manufacturing != null ? builder.manufacturing : ManufacturingState.empty(builder.catalogue, 10);
        this.reconnaissance = builder.reconnaissance != null
                ? builder.reconnaissance
                : defaultReconnaissance(builder.catalogue, builder.colonies);
        this.storyClock =
                new StoryClockController(builder.storyClocks, builder.satelliteTheftDone, builder.satelliteTheftTimer);
        this.bodySpyShips = builder.bodySpyShips != null ? builder.bodySpyShips : new LinkedHashMap<>();
        this.bodySolarSats = builder.bodySolarSats != null ? builder.bodySolarSats : new LinkedHashMap<>();
    }

    /** Validated builder for full-campaign {@link HourSequence} dispatchers. */
    static final class Builder {
        private final GameDate date;
        private final int counter;
        private final TechnologyIdeas technology;
        private final DefinitionCatalogue catalogue;
        private long noticeAllocatorLastSequence;

        // Required live campaign owners.
        private Treasury treasury;
        private Stores stores;
        private PersonnelState personnel;
        private FacilityManager facilities;
        private Forces forces;
        private Politics politics;
        private Map<BodyRef, ColonyState> colonies;
        private SpaceLocalState spaceLocal;
        private Map<SystemId, SystemKnowledge> systemKnowledge;
        private Map<BodyRef.Planet, PlanetKnowledge> planetKnowledge;
        private Map<BodyRef, Integer> bodyDroids;

        // Optional feature flags & UI context.
        private boolean stationExpansionEnabled;
        private boolean storageAlertsEnabled;
        private boolean extendedBuildingsEnabled;
        private boolean tradeRoutesEnabled;
        private boolean onSurfaceScreen;
        private Function<String, String> bodyNameLookup = Function.identity();

        // Optional restored runtime state.
        private Optional<GameDate> lastDiscoveryDate = Optional.empty();
        private ResearchManager researchManager;
        private ManufacturingState manufacturing;
        private ReconnaissanceState reconnaissance;
        private boolean satelliteTheftDone;
        private int satelliteTheftTimer;
        private List<MessageLogEntry> restoredMessages = List.of();
        private StoryClockState storyClocks = StoryClockState.empty();
        private Map<BodyRef, Integer> bodySpyShips;
        private Map<BodyRef, Integer> bodySolarSats;

        private Builder(GameDate date, int counter, TechnologyIdeas technology, DefinitionCatalogue catalogue) {
            this.date = Objects.requireNonNull(date, "date");
            this.counter = counter;
            this.technology = Objects.requireNonNull(technology, "technology");
            this.catalogue = Objects.requireNonNull(catalogue, "catalogue");
        }

        Builder noticeAllocatorLastSequence(long value) {
            this.noticeAllocatorLastSequence = value;
            return this;
        }

        Builder treasury(Treasury value) {
            this.treasury = Objects.requireNonNull(value, "treasury");
            return this;
        }

        Builder stores(Stores value) {
            this.stores = Objects.requireNonNull(value, "stores");
            return this;
        }

        Builder personnel(PersonnelState value) {
            this.personnel = Objects.requireNonNull(value, "personnel");
            return this;
        }

        Builder facilities(FacilityManager value) {
            this.facilities = Objects.requireNonNull(value, "facilities");
            return this;
        }

        Builder forces(Forces value) {
            this.forces = Objects.requireNonNull(value, "forces");
            return this;
        }

        Builder politics(Politics value) {
            this.politics = Objects.requireNonNull(value, "politics");
            return this;
        }

        Builder colonies(Map<BodyRef, ColonyState> value) {
            this.colonies = Objects.requireNonNull(value, "colonies");
            return this;
        }

        Builder spaceLocal(SpaceLocalState value) {
            this.spaceLocal = Objects.requireNonNull(value, "spaceLocal");
            return this;
        }

        Builder systemKnowledge(Map<SystemId, SystemKnowledge> value) {
            this.systemKnowledge = Objects.requireNonNull(value, "systemKnowledge");
            return this;
        }

        Builder planetKnowledge(Map<BodyRef.Planet, PlanetKnowledge> value) {
            this.planetKnowledge = Objects.requireNonNull(value, "planetKnowledge");
            return this;
        }

        Builder bodyDroids(Map<BodyRef, Integer> value) {
            this.bodyDroids = Objects.requireNonNull(value, "bodyDroids");
            return this;
        }

        Builder lastDiscoveryDate(GameDate value) {
            this.lastDiscoveryDate = Optional.of(Objects.requireNonNull(value, "lastDiscoveryDate"));
            return this;
        }

        Builder stationExpansionEnabled(boolean value) {
            this.stationExpansionEnabled = value;
            return this;
        }

        Builder storageAlertsEnabled(boolean value) {
            this.storageAlertsEnabled = value;
            return this;
        }

        Builder extendedBuildingsEnabled(boolean value) {
            this.extendedBuildingsEnabled = value;
            return this;
        }

        Builder tradeRoutesEnabled(boolean value) {
            this.tradeRoutesEnabled = value;
            return this;
        }

        Builder onSurfaceScreen(boolean value) {
            this.onSurfaceScreen = value;
            return this;
        }

        Builder bodyNameLookup(Function<String, String> value) {
            this.bodyNameLookup = Objects.requireNonNull(value, "bodyNameLookup");
            return this;
        }

        Builder researchManager(ResearchManager value) {
            this.researchManager = Objects.requireNonNull(value, "researchManager");
            return this;
        }

        Builder manufacturing(ManufacturingState value) {
            this.manufacturing = Objects.requireNonNull(value, "manufacturing");
            return this;
        }

        Builder reconnaissance(ReconnaissanceState value) {
            this.reconnaissance = Objects.requireNonNull(value, "reconnaissance");
            return this;
        }

        Builder satelliteTheft(boolean done, int timer) {
            this.satelliteTheftDone = done;
            this.satelliteTheftTimer = timer;
            return this;
        }

        Builder restoredMessages(List<MessageLogEntry> value) {
            this.restoredMessages = Objects.requireNonNull(value, "restoredMessages");
            return this;
        }

        Builder storyClocks(StoryClockState value) {
            this.storyClocks = Objects.requireNonNull(value, "storyClocks");
            return this;
        }

        Builder bodySpyShips(Map<BodyRef, Integer> value) {
            this.bodySpyShips = Objects.requireNonNull(value, "bodySpyShips");
            return this;
        }

        Builder bodySolarSats(Map<BodyRef, Integer> value) {
            this.bodySolarSats = Objects.requireNonNull(value, "bodySolarSats");
            return this;
        }

        /** Validates required live campaign owners and constructs the hourly dispatcher. */
        HourSequence build() {
            Objects.requireNonNull(treasury, "treasury is required");
            Objects.requireNonNull(stores, "stores is required");
            Objects.requireNonNull(personnel, "personnel is required");
            Objects.requireNonNull(facilities, "facilities is required");
            Objects.requireNonNull(forces, "forces is required");
            Objects.requireNonNull(politics, "politics is required");
            Objects.requireNonNull(colonies, "colonies is required");
            Objects.requireNonNull(spaceLocal, "spaceLocal is required");
            Objects.requireNonNull(systemKnowledge, "systemKnowledge is required");
            Objects.requireNonNull(planetKnowledge, "planetKnowledge is required");
            Objects.requireNonNull(bodyDroids, "bodyDroids is required");
            if (restoredMessages.size() > RetainedEconomyState.MAX_MESSAGES) {
                throw new IllegalArgumentException("Restored messages exceed capacity");
            }
            return new HourSequence(this);
        }
    }

    private static ResearchManager defaultResearchManager(TechnologyIdeas technology) {
        var workMap = new java.util.LinkedHashMap<InventionId, Integer>(
                technology.inventionOrder().size());
        for (InventionId id : technology.inventionOrder()) {
            workMap.put(id, technology.knowledge(id) == ResearchKnowledge.DONE ? 0 : ResearchManager.INITIAL_WORK);
        }
        return ResearchManager.restore(technology, workMap);
    }

    private static ReconnaissanceState defaultReconnaissance(
            DefinitionCatalogue catalogue, Map<BodyRef, ColonyState> colonies) {
        var seeds = new java.util.LinkedHashMap<BodyRef, BodyReconRecord>(
                catalogue.bodies().size());
        for (BodyDefinition def : catalogue.bodies()) {
            BodyRef body = def.location();
            ColonyState colony = colonies.get(body);
            int initialInfo = (colony != null && colony.founded()) ? 100 : 0;
            seeds.put(
                    body,
                    new BodyReconRecord(
                            body, false, initialInfo, false, 0, SatelliteState.NONE, new DateSamples.Empty()));
        }
        return ReconnaissanceState.initialise(catalogue, seeds);
    }

    boolean boostClock(ClockGesture gesture) {
        if (hasAnyPending() || isTerminal()) {
            return false;
        }
        gate.boost(gesture);
        return true;
    }

    boolean admitOpportunity(Phase phase, Context context) {
        if (hasAnyPending() || isTerminal()) {
            return false;
        }
        return gate.admit(phase, context);
    }

    int startAdmittedHour(boolean workingDeveloper, SemanticRandom random) {
        if (hasAnyPending() || isTerminal()) {
            return 0;
        }
        date = date.nextHour();
        Objects.requireNonNull(random, "random");
        currentWorkingDeveloper = workingDeveloper;
        nextIdea = 0;
        nextResearchInventionIndex = 0;
        pendingResearchAdvisories.clear();
        personnelCourseStep = 0;
        foundingBodyCursor = 0;
        newlyFoundedThisHour.clear();
        civilBodyOrder.clear();
        civilBodyCursor = 0;
        activeCivilSession = null;
        reconPrepared = false;
        reconBodyCursor = 0;
        pendingReconMilestones.clear();
        nextReconMilestoneIndex = 0;
        pendingTaxTwentyFourths = 0L;
        pendingHomeDestruction = false;
        nextTravelFleetIndex = 0;
        travelSubstep = TravelSubstep.ADVANCE;
        forceScanFactionIndex = 0;
        pendingTravelDiscoveryPlanets.clear();
        pendingTravelDiscoveryCursor = 0;
        fleetsJumpedThisHour.clear();
        foreignFactionCursor = 0;
        foreignForceSubstep = 0;
        foreignForceCursor = 1;
        pendingLocalEvents.clear();
        nextLocalEventIndex = 0;
        spyReports.clear();
        storyClock.resetHourlyCursor();
        pendingJaanosianTimerInit = false;
        pendingLoanReturnPostAck = false;
        pendingMeeting2PostAck = false;
        pendingSosPostAck = false;
        pendingSosTranslated = false;
        pendingFallPostAck = false;
        pendingDeviceRevealPostAck = false;
        pendingFirstJumpScenePostAck = false;
        pendingKallTalkPostAck = false;
        pendingKallTurnPostAck = false;
        pendingRadioOfferPostAck = false;
        pendingJadeRadioPostAck = false;
        pendingJadeRadioCost = 0L;
        pendingJadeRadioLocalForceName = "";
        jadeForceCreatedOnAck = false;
        pendingExplorer1Line21PostAck = false;
        pendingExplorer1Line36PostAck = false;
        pendingExplorer2Line31PostAck = false;
        pendingSyonianTalkPostAck = false;
        pendingEarthContactPostAck = false;
        pendingGroundPrincipalConquest = null;
        pendingMorgrulLine35PostAck = false;
        pendingLeagueLine32PostAck = false;
        pendingMorgrulAttack3GroundPostAck = false;
        pendingMorgrulAttack3GroundLineAfterWave2 = false;
        pendingGroundWave2PostConquest = false;
        pendingGroundWave3PostConquest = false;
        pendingCombatPostAck = null;
        pendingHologramVecOrdinal = 0;
        pendingScreenTransitions.clear();
        stage = DispatcherStage.IDEAS;
        drivePipeline(random);
        return 1;
    }

    int opportunity(Phase phase, Context context, boolean workingDeveloper, SemanticRandom random) {
        if (!admitOpportunity(phase, context)) {
            return 0;
        }
        return startAdmittedHour(workingDeveloper, random);
    }

    boolean acknowledge(EntityId noticeId, SemanticRandom random) {
        if (pending == null || !pending.id().equals(noticeId)) {
            return false;
        }
        Objects.requireNonNull(random, "random");
        BlockingNotification acknowledged = pending;
        pending = null;
        switch (acknowledged) {
            case IdeaReadyNotification idea -> technology.announce(idea.invention());
            case CourseNotification _ -> {}
            case CivilNotification civil -> {
                BodyRef civilBody = civil.event().body();
                LocalisedText civilLongBody =
                        formatBodyLongName(capitaliseSystemId(civilBody.system().value()), civilBody);
                appendMessageLog(new MessageLogEntry(
                        date.year(),
                        date.month(),
                        date.day(),
                        date.hour(),
                        "CIVIL_NOTICE",
                        civilBody.taggedKey(),
                        PendingNoticeProjector.civilNoticeKind(civil.event()),
                        PendingNoticeProjector.civilNoticeLocalised(civil.event(), civilLongBody),
                        0));
                if (pendingHomeDestruction) {
                    finaliseHomeLoss();
                    return true;
                }
            }
            case DiscoveryNotification _ -> {
                if (stage == DispatcherStage.DISCOVERY || stage == DispatcherStage.DISCOVERY_NAMING) {
                    stage = DispatcherStage.TREASURY_SETTLE;
                }
            }
            case LocalJobNotification(var _, LocalJobReturnEvent ev) -> {
                if (ev instanceof LocalJobReturnEvent.SpyReportReady(int raceIdx, SpyReportKind reportKind)) {
                    Optional<CampaignAlertNotification> firstModal = spyReports.beginReport(
                            raceIdx,
                            reportKind,
                            catalogue,
                            politics,
                            colonies,
                            forces,
                            noticeIds,
                            body -> formatBodyLongName(
                                    capitaliseSystemId(body.system().value()), body));
                    if (firstModal.isPresent()) {
                        pending = firstModal.get();
                        return true;
                    }
                    politics = spyReports.commitFinish(catalogue, politics, spaceLocal);
                } else if (ev instanceof LocalJobReturnEvent.EranReturned(EranMissionTarget target)) {
                    FactionId chosenFaction =
                            target == EranMissionTarget.LISONIAN ? Factions.LISONIAN : Factions.UNDORLING;
                    appendMessageLog(MessageLogEntry.storyMessageLine(date, "", Factions.ERAN.value(), 40));
                    pendingEranDealReturn = Optional.of(target);
                    int lineNumber = target == EranMissionTarget.LISONIAN ? 43 : 44;
                    pending = new StoryMessageLineNotification(noticeIds.allocate(), lineNumber, chosenFaction.value());
                    return true;
                } else if (ev instanceof LocalJobReturnEvent.BountyReturned) {
                    appendMessageLog(MessageLogEntry.storyMessageLine(date, "", Factions.EARTHLING.value(), 41));
                }
            }
            case ResearchCompletedNotification(var _, InventionId completed) -> {
                CompletionFollowOn followOn = researchManager.applyCompletionFollowOn(completed, random);
                if (followOn.enableFleetAccess()
                        || !followOn.unlockedGroupKindIndices().isEmpty()) {
                    forces =
                            forces.unlockGroupAccess(followOn.enableFleetAccess(), followOn.unlockedGroupKindIndices());
                }
                appendMessageLog(new MessageLogEntry(
                        date.year(),
                        date.month(),
                        date.day(),
                        date.hour(),
                        "RESEARCH_COMPLETED",
                        "",
                        completed.value(),
                        LocalisedText.of(TextKey.COMMON_RESEARCH_READY_LOG, Map.of("product", completed.value())),
                        0));
                pendingHologramVecOrdinal = resolveInventionOrdinal(completed);
                for (int line : followOn.messageLineNumbers()) {
                    pendingResearchAdvisories.addLast(new PendingAdvisory(completed, line));
                }
            }
            case ResearchAdvisoryNotification _ -> {}
            case MoonExplorationNotification _ -> {}
            case ReconNotification(var _, ReconMilestone milestone, String bodyName) -> {
                appendMessageLog(new MessageLogEntry(
                        date.year(),
                        date.month(),
                        date.day(),
                        date.hour(),
                        reconMessageKind(milestone),
                        milestone.body().taggedKey(),
                        reconSubject(milestone),
                        reconLocalised(milestone, bodyName),
                        0));
                if (milestone instanceof ReconMilestone.MiningReadiness mr && mr.minerStationIdeaScheduled()) {
                    appendMessageLog(MessageLogEntry.storyMessageLine(
                            date, milestone.body().taggedKey(), Inventions.MINER_STATION.value(), 2));
                }
            }
            case SatelliteTheftNotification _ ->
                enqueueScreenTransition(new PendingScreenTransition.EnterAlienScene(9));
            case FirstContactNotification fc -> {
                appendMessageLog(new MessageLogEntry(
                        date.year(),
                        date.month(),
                        date.day(),
                        date.hour(),
                        "FIRST_CONTACT",
                        fc.body().taggedKey(),
                        fc.factionId().value(),
                        fc.text(),
                        0));
                FactionRelation nextRelation = initialContactRelation(fc.factionId());
                politics = politics.withRelation(fc.factionId(), nextRelation);
                if (Factions.JAANOSIAN.equals(fc.factionId())) {
                    if (technology.knowledge(Inventions.COMMUNICATOR) == ResearchKnowledge.UNKNOWN
                            && technology.ideaHours(Inventions.COMMUNICATOR) == -1) {
                        technology.schedule(Inventions.COMMUNICATOR, 20, 20, random);
                        pendingJaanosianTimerInit = true;
                        pending = new StoryMessageLineNotification(noticeIds.allocate(), 5, Factions.JAANOSIAN.value());
                        return true;
                    }
                    storyClock.initialiseJaanosianStoryTimers(random);
                } else if (Factions.MORGRUL.equals(fc.factionId())
                        && technology.knowledge(Inventions.COMMUNICATOR) == ResearchKnowledge.UNKNOWN
                        && technology.ideaHours(Inventions.COMMUNICATOR) == -1) {
                    pending = new StoryMessageLineNotification(noticeIds.allocate(), 5, Factions.MORGRUL.value());
                    return true;
                } else if (Factions.KALL.equals(fc.factionId())) {
                    pendingKallTalkPostAck = true;
                    pending = new StoryMessageLineNotification(noticeIds.allocate(), 15, Factions.KALL.value());
                    return true;
                } else if (Factions.PHELONIAN.equals(fc.factionId())) {
                    storyClock.armPhelonianTalkTimerIfNotDone(random);
                } else if (isLeagueMember(fc.factionId())) {
                    if (!storyClock.leagueFirstAttackDone()
                            && storyClock.leagueFirstAttackTimer() == 0
                            && !pendingLeagueContactPostAck) {
                        pendingLeagueContactPostAck = true;
                        pending = new StoryMessageLineNotification(
                                noticeIds.allocate(), 28, fc.factionId().value());
                        return true;
                    }
                } else if (Factions.SYONIAN.equals(fc.factionId())) {
                    pendingSyonianTalkPostAck = true;
                    pending = new StoryMessageLineNotification(noticeIds.allocate(), 29, Factions.SYONIAN.value());
                    return true;
                } else if (Factions.EARTHLING.equals(fc.factionId())) {
                    pendingEarthContactPostAck = true;
                    pending = new StoryMessageLineNotification(noticeIds.allocate(), 38, Factions.EARTHLING.value());
                    return true;
                }
            }
            case StoryMessageLineNotification(var _, int lineNumber, var subjectId) -> {
                appendMessageLog(MessageLogEntry.storyMessageLine(date, "", subjectId, lineNumber));
                if (pendingJaanosianTimerInit) {
                    pendingJaanosianTimerInit = false;
                    storyClock.initialiseJaanosianStoryTimers(random);
                } else if (pendingLoanReturnPostAck) {
                    pendingLoanReturnPostAck = false;
                    if (technology.inventionOrder().contains(Inventions.TRADE_SHIP)) {
                        researchManager.grantDirectly(Inventions.TRADE_SHIP);
                    }
                    pendingHologramVecOrdinal = 9;
                } else if (pendingMeeting2PostAck) {
                    pendingMeeting2PostAck = false;
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienTalk(HyperspaceDeviceTalk.TABLE));
                } else if (pendingSosPostAck) {
                    pendingSosPostAck = false;
                    boolean openTalk4 = pendingSosTranslated;
                    pendingSosTranslated = false;
                    storyClock.executeJaanosianSosConsequences(storyHost, random);
                    if (openTalk4) {
                        enqueueScreenTransition(new PendingScreenTransition.EnterAlienTalk(DistressHelpTalk.TABLE));
                    }
                } else if (pendingFallPostAck) {
                    pendingFallPostAck = false;
                    storyClock.executeJaanosianFall(storyHost, random);
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienScene(1));
                } else if (pendingDeviceRevealPostAck) {
                    pendingDeviceRevealPostAck = false;
                    storyClock.markDeviceRevealed();
                } else if (pendingFirstJumpScenePostAck) {
                    pendingFirstJumpScenePostAck = false;
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienScene(2));
                } else if (pendingKallTalkPostAck) {
                    pendingKallTalkPostAck = false;
                    storyClock.armKallFirstClockTimerIfNotDone(random);
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienTalk(StarfighterGiftTalk.TABLE));
                } else if (pendingKallTurnPostAck) {
                    pendingKallTurnPostAck = false;
                    storyClock.executeKallTurnConsequences(storyHost, random);
                } else if (pendingRadioOfferPostAck) {
                    pendingRadioOfferPostAck = false;
                    technology.offerForAnalysis(Inventions.RADIO);
                } else if (pendingJadeRadioPostAck) {
                    pendingJadeRadioPostAck = false;
                    treasury.adjustSigned(-pendingJadeRadioCost);
                    pendingJadeRadioCost = 0L;
                    technology.offerForAnalysis(Inventions.RADIO);
                    forces = forces.ensureLocalForceForBody(Bodies.JADE, pendingJadeRadioLocalForceName);
                    pendingJadeRadioLocalForceName = "";
                    jadeForceCreatedOnAck = true;
                } else if (pendingMinerStationAutoPlace != null) {
                    PendingMinerStationAutoPlace autoPlace = pendingMinerStationAutoPlace;
                    pendingMinerStationAutoPlace = null;
                    autoPlaceMinerStation(
                            autoPlace.body(), autoPlace.watchedTerrain(), autoPlace.facilityLimit(), random);
                } else if (pendingDriftingShipTalkPostAck) {
                    pendingDriftingShipTalkPostAck = false;
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienTalk(PrisonerTalk.TABLE));
                } else if (pendingExplorer1Line21PostAck && lineNumber == 21) {
                    pendingExplorer1Line21PostAck = false;
                    if (technology.inventionOrder().contains(Inventions.MISSILE)) {
                        technology.offerForAnalysis(Inventions.MISSILE);
                    }
                    if (technology.inventionOrder().contains(Inventions.DESTROYER)) {
                        technology.offerForAnalysis(Inventions.DESTROYER);
                    }
                    pendingExplorer1Line36PostAck = true;
                    pending = new StoryMessageLineNotification(noticeIds.allocate(), 36, Inventions.MISSILE.value());
                    return true;
                } else if (pendingExplorer1Line36PostAck && lineNumber == 36) {
                    pendingExplorer1Line36PostAck = false;
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienScene(4));
                } else if (pendingExplorer2Line31PostAck && lineNumber == 31) {
                    pendingExplorer2Line31PostAck = false;
                    if (technology.inventionOrder().contains(Inventions.PLASMA_GUN)) {
                        technology.offerForAnalysis(Inventions.PLASMA_GUN);
                    }
                    if (technology.inventionOrder().contains(Inventions.MISSILE_LAUNCHER)) {
                        technology.offerForAnalysis(Inventions.MISSILE_LAUNCHER);
                    }
                    if (technology.inventionOrder().contains(Inventions.MENTAL_RADAR)) {
                        technology.schedule(Inventions.MENTAL_RADAR, 100, 20, random);
                    }
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienScene(6));
                } else if (pendingMorgrulAttack2PostAck && lineNumber == 16) {
                    pendingMorgrulAttack2PostAck = false;
                    storyGrade = Math.max(storyGrade, 3);
                    if (pendingMorgrulAttack3LineAfterWave2) {
                        pendingMorgrulAttack3LineAfterWave2 = false;
                        pendingMorgrulAttack3PostAck = true;
                        pending = new StoryMessageLineNotification(noticeIds.allocate(), 19, Factions.MORGRUL.value());
                        return true;
                    }
                    if (pendingMorgrulAttack3GroundLineAfterWave2) {
                        pendingMorgrulAttack3GroundLineAfterWave2 = false;
                        pendingMorgrulAttack3GroundPostAck = true;
                        pending = new StoryMessageLineNotification(noticeIds.allocate(), 16, Factions.MORGRUL.value());
                        return true;
                    }
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienScene(3));
                } else if (pendingMorgrulAttack3PostAck && lineNumber == 19) {
                    pendingMorgrulAttack3PostAck = false;
                    if (spaceLocal != null) {
                        spaceLocal.setAvailability(LocalActor.SPY, 2);
                    }
                    storyClock.markMorgrulAttack3Won();
                    technology.schedule(Inventions.SPY_SATELLITE, 30, 10, random);
                    technology.schedule(Inventions.SPY_SHIP, 500, 100, random);
                    storyGrade = Math.max(storyGrade, 4);
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienScene(3));
                } else if (pendingMorgrulAttack3GroundPostAck && lineNumber == 16) {
                    pendingMorgrulAttack3GroundPostAck = false;
                    if (spaceLocal != null) {
                        spaceLocal.setAvailability(LocalActor.SPY, 2);
                    }
                    storyClock.markMorgrulAttack3Won();
                    technology.schedule(Inventions.SPY_SATELLITE, 30, 10, random);
                    technology.schedule(Inventions.SPY_SHIP, 500, 100, random);
                    storyGrade = Math.max(storyGrade, 4);
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienScene(3));
                } else if (pendingMorgrulLine35PostAck && lineNumber == 35) {
                    pendingMorgrulLine35PostAck = false;
                    PendingGroundPrincipalConquest conquest = pendingGroundPrincipalConquest;
                    pendingGroundPrincipalConquest = null;
                    storyClock.markMorgrulBeaten();
                    storyClock.consumeDriftingShipArmed();
                    storyClock.markDriftingShipDone();
                    if (technology.inventionOrder().contains(Inventions.PIRATE_SHIP)) {
                        technology.offerForAnalysis(Inventions.PIRATE_SHIP);
                    }
                    technology.schedule(Inventions.PIRATE_SHIP, 50, 20, random);
                    if (politics != null && politics.relationOf(Factions.KALL).isContacted()) {
                        politics = politics.withRelation(Factions.KALL, FactionRelation.ALLIED);
                    }
                    revealSystemIfUnknown(Systems.ANTARES);
                    revealSystemIfUnknown(Systems.ORIONIS);
                    revealSystemIfUnknown(Systems.LYRAE);
                    if (spaceLocal != null) {
                        spaceLocal.setAvailability(LocalActor.PIRATE, 2);
                    }
                    storyGrade = Math.max(storyGrade, 5);
                    if (politics != null && forces != null) {
                        eliminateFaction(Factions.MORGRUL);
                        if (conquest != null) {
                            claimBodyForPlayer(
                                    conquest.body(), conquest.watchedTerrain(), conquest.facilityLimit(), random);
                        }
                    }
                    if (emitDeferredGroundWaveNoticesIfAny()) {
                        return true;
                    } else {
                        enqueueScreenTransition(new PendingScreenTransition.EnterAlienScene(3));
                    }
                } else if (pendingLeagueLine32PostAck && lineNumber == 32) {
                    pendingLeagueLine32PostAck = false;
                    PendingGroundPrincipalConquest conquest = pendingGroundPrincipalConquest;
                    pendingGroundPrincipalConquest = null;
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienScene(5));
                    storyGrade = Math.max(storyGrade, 6);
                    revealSystemIfUnknown(Systems.RIGEL);
                    if (technology.inventionOrder().contains(Inventions.CRUISER)) {
                        researchManager.grantDirectly(Inventions.CRUISER);
                    }
                    if (politics != null && forces != null && conquest != null) {
                        eliminateFaction(conquest.principalOwner());
                        claimBodyForPlayer(
                                conquest.body(), conquest.watchedTerrain(), conquest.facilityLimit(), random);
                    }
                    if (emitDeferredGroundWaveNoticesIfAny()) {
                        return true;
                    }
                } else if (pendingAntaresWarnPostAck && lineNumber == 25) {
                    pendingAntaresWarnPostAck = false;
                    storyClock.armAntaresDestroyTimerIfIntact(1_000, 100, random);
                } else if (pendingAntaresRescueTalkPostAck && lineNumber == 45) {
                    pendingAntaresRescueTalkPostAck = false;
                    storyClock.armAntaresDestroyTimerIfIntact(560, 10, random);
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienTalk(EranRescueTalk.TABLE));
                } else if (pendingAntaresDestroyPostAck && lineNumber == 27) {
                    pendingAntaresDestroyPostAck = false;
                    storyClock.disarmAntaresRescueTalk();
                    annihilation.annihilateAntares(tradeRoutesEnabled, annihilationHost, random);
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienScene(7));
                } else if (pendingLeagueContactPostAck && lineNumber == 28) {
                    pendingLeagueContactPostAck = false;
                    storyClock.armLeagueFirstAttackTimerIfIdle(random);
                } else if (pendingSyonianTalkPostAck && lineNumber == 29) {
                    pendingSyonianTalkPostAck = false;
                    enqueueScreenTransition(new PendingScreenTransition.EnterAlienTalk(SyonianTalk.TABLE));
                } else if (pendingEarthContactPostAck && lineNumber == 38) {
                    pendingEarthContactPostAck = false;
                    if (forces != null) {
                        forces = forces.scheduleForeignLaunch(
                                Factions.EARTHLING, 3, 1000 + random.nextWord(200), ForeignForceMission.ASSAULT);
                    }
                } else if (pendingEranDealReturn.isPresent() && (lineNumber == 43 || lineNumber == 44)) {
                    EranMissionTarget target = pendingEranDealReturn.orElseThrow();
                    pendingEranDealReturn = Optional.empty();
                    if (target == EranMissionTarget.UNDORLING) {
                        if (technology.inventionOrder().contains(Inventions.ION_CANNON)) {
                            researchManager.grantDirectly(Inventions.ION_CANNON);
                        }
                        if (technology.inventionOrder().contains(Inventions.AIRCRAFT)) {
                            technology.offerForAnalysis(Inventions.AIRCRAFT);
                        }
                        if (spaceLocal != null) {
                            spaceLocal.setAvailability(LocalActor.UNDORLING, 2);
                        }
                    }
                }
            }
            case ColonyFoundedNotification(var _, BodyRef body, String bodyName) -> {
                appendMessageLog(new MessageLogEntry(
                        date.year(),
                        date.month(),
                        date.day(),
                        date.hour(),
                        "COLONY_FOUNDED",
                        body.taggedKey(),
                        body.taggedKey(),
                        LocalisedText.of(TextKey.NOTICE_COLONY_FOUNDED_LOG, Map.of("body", bodyName)),
                        0));
                int addedPopulation = 2_000 + random.nextWord(3_000);
                ColonyState colony = colonies.computeIfAbsent(body, _ -> ColonyState.unfounded(ColonyHazardState.NONE));
                int nextPopulation = Math.toIntExact((long) colony.population() + addedPopulation);
                colony.foundColony(nextPopulation, 20, 3, 30.0);
                if (reconnaissance != null) {
                    reconnaissance.setSatellite(body, SatelliteState.NONE);
                }
                int solarSats = totalSolarSats(body);
                forces = facilities.balanceBody(body, catalogue, forces, colony.population(), solarSats);
                newlyFoundedThisHour.add(body);
            }
            case CampaignAlertNotification alert -> {
                if (!"SATELLITE_LOST".equals(alert.kind())) {
                    appendMessageLog(new MessageLogEntry(
                            date.year(),
                            date.month(),
                            date.day(),
                            date.hour(),
                            alert.kind(),
                            alert.targetId(),
                            alert.factionId(),
                            alert.localisedText(),
                            0));
                }
                if ("SPY_REPORT".equals(alert.kind())) {
                    Optional<CampaignAlertNotification> nextModal = spyReports.pollNextModal();
                    if (nextModal.isPresent()) {
                        pending = nextModal.get();
                        return true;
                    }
                    politics = spyReports.commitFinish(catalogue, politics, spaceLocal);
                }
                if ("FACTION_ELIMINATED".equals(alert.kind()) && pendingGroundPrincipalConquest != null) {
                    PendingGroundPrincipalConquest conquest = pendingGroundPrincipalConquest;
                    if (Factions.MORGRUL.equals(conquest.principalOwner())) {
                        pendingMorgrulLine35PostAck = true;
                        pending = new StoryMessageLineNotification(noticeIds.allocate(), 35, Factions.MORGRUL.value());
                        return true;
                    }
                    if (politics != null && qualifiesForLeagueResolution(politics, conquest.principalOwner())) {
                        pendingLeagueLine32PostAck = true;
                        pending = new StoryMessageLineNotification(
                                noticeIds.allocate(),
                                32,
                                conquest.principalOwner().value());
                        return true;
                    }
                    pendingGroundPrincipalConquest = null;
                    if (politics != null && forces != null) {
                        eliminateFaction(conquest.principalOwner());
                        claimBodyForPlayer(
                                conquest.body(), conquest.watchedTerrain(), conquest.facilityLimit(), random);
                    }
                    if (Factions.EARTHLING.equals(conquest.principalOwner())) {
                        terminalOutcome = new TerminalOutcome.Victory("EARTH_LIBERATED");
                        pendingScreenTransitions.clear();
                        pendingGroundWave2PostConquest = false;
                        pendingGroundWave3PostConquest = false;
                        pendingCombatPostAck = null;
                        stage = DispatcherStage.IDLE;
                        gate.settleHour();
                        return true;
                    }
                    if (emitDeferredGroundWaveNoticesIfAny()) {
                        return true;
                    }
                }
                if (pendingCombatPostAck != null) {
                    PendingScreenTransition.EnterSpaceCombat combatTransition = pendingCombatPostAck;
                    pendingCombatPostAck = null;
                    enqueueScreenTransition(combatTransition);
                }
            }
        }
        if (!pendingResearchAdvisories.isEmpty()) {
            PendingAdvisory nextAdvisory = pendingResearchAdvisories.removeFirst();
            pending = new ResearchAdvisoryNotification(
                    noticeIds.allocate(), nextAdvisory.invention(), nextAdvisory.line());
            return true;
        }
        drivePipeline(random);
        return true;
    }

    /** Acknowledges a discovery prompt with an optional player-edited body name before resuming Treasury settlement. */
    boolean acknowledgeDiscoveryNaming(
            EntityId noticeId, String chosenName, Map<BodyRef, String> mutableNames, SemanticRandom random) {
        Objects.requireNonNull(mutableNames, "mutableNames");
        Objects.requireNonNull(random, "random");
        if (!(pending instanceof DiscoveryNotification dn) || !dn.id().equals(noticeId)) {
            return false;
        }
        if (chosenName != null && !chosenName.isBlank()) {
            mutableNames.put(dn.body(), chosenName);
        }
        pending = null;
        if (stage == DispatcherStage.DISCOVERY || stage == DispatcherStage.DISCOVERY_NAMING) {
            stage = DispatcherStage.TREASURY_SETTLE;
        }
        drivePipeline(random);
        return true;
    }

    private void drivePipeline(SemanticRandom random) {
        while (stage != DispatcherStage.IDLE) {
            switch (stage) {
                case IDEAS -> {
                    if (currentWorkingDeveloper) {
                        var order = technology.inventionOrder();
                        while (nextIdea < order.size()) {
                            var invention = order.get(nextIdea++);
                            TechnologyIdeas.Visit visit = technology.visit(invention);
                            if (visit == TechnologyIdeas.Visit.MIDPOINT_WARNING) {
                                pending = new StoryMessageLineNotification(noticeIds.allocate(), 33, invention.value());
                                return;
                            } else if (visit == TechnologyIdeas.Visit.IDEA_READY) {
                                EntityId id = noticeIds.allocate();
                                pending = new IdeaReadyNotification(id, invention);
                                return;
                            }
                        }
                    }
                    stage = DispatcherStage.STORY_TIMERS;
                }
                case STORY_TIMERS -> {
                    if (storyClock.advanceStoryTimers(storyHost, random)) {
                        return;
                    }
                    stage = DispatcherStage.RESEARCH;
                }
                case RESEARCH -> {
                    boolean devAppointed =
                            personnel.appointment(StaffRole.DEVELOPER).isPresent();
                    boolean devAvail = devAppointed
                            && personnel.isAvailable(StaffRole.DEVELOPER)
                            && personnel.experience(StaffRole.DEVELOPER) > 0
                            && personnel.scientistLoanTimer() == 0;
                    int devExp = devAvail ? personnel.experience(StaffRole.DEVELOPER) : 0;
                    boolean devUnavailable = devAppointed
                            && (!personnel.isAvailable(StaffRole.DEVELOPER) || personnel.scientistLoanTimer() > 0);
                    List<InventionId> order = technology.inventionOrder();
                    while (nextResearchInventionIndex < order.size()) {
                        InventionId invention = order.get(nextResearchInventionIndex++);
                        if (researchManager.advanceSingleInvention(
                                invention, catalogue, devExp, personnel.currentSkills(), devUnavailable)) {
                            EntityId id = noticeIds.allocate();
                            pending = new ResearchCompletedNotification(id, invention);
                            return;
                        }
                    }
                    stage = DispatcherStage.MANUFACTURING;
                }
                case MANUFACTURING -> {
                    List<RecipeId> produced = manufacturing.advanceHour(catalogue, stores);
                    for (RecipeId recipeId : produced) {
                        appendMessageLog(new MessageLogEntry(
                                date.year(),
                                date.month(),
                                date.day(),
                                date.hour(),
                                "MANUFACTURING_COMPLETED",
                                "",
                                recipeId.value(),
                                LocalisedText.of(TextKey.COMMON_MANUFACTURED_LOG, Map.of("product", recipeId.value())),
                                0));
                    }
                    personnelCourseStep = 0;
                    stage = DispatcherStage.PERSONNEL_NOTICES;
                }
                case PERSONNEL_NOTICES -> {
                    if (personnelCourseStep == 0) {
                        personnelCourseStep = 1;
                        personnel.advancePassiveExperience(random);
                    }
                    StaffRole[] roles = StaffRole.values();
                    while (personnelCourseStep <= roles.length) {
                        StaffRole role = roles[personnelCourseStep - 1];
                        personnelCourseStep++;
                        if (personnel.advanceCourseHour(role, random, storyGrade)) {
                            EntityId id = noticeIds.allocate();
                            pending = new CourseNotification(id, role);
                            return;
                        }
                    }
                    prepareCivilOrder();
                    foundingBodyCursor = 0;
                    stage = DispatcherStage.FOUNDING;
                }
                case FOUNDING -> {
                    int facilityLimit =
                            extendedBuildingsEnabled ? FacilityManager.UNBOUNDED_LIMIT : FacilityManager.STANDARD_LIMIT;
                    while (foundingBodyCursor < civilBodyOrder.size()) {
                        BodyRef body = civilBodyOrder.get(foundingBodyCursor++);
                        ColonyState colony = colonies.get(body);
                        if (colony == null || colony.founded() || !colony.foundingPending()) {
                            continue;
                        }
                        if (colony.decrementFoundingHour() && !unsafeFoundingContext) {
                            Optional<SurfaceTerrain> watched = (onSurfaceScreen && body.equals(watchedSurfaceBody))
                                    ? watchedSurfaceTerrain
                                    : Optional.empty();
                            facilities.activateStarterTasksForBody(body, catalogue, watched, facilityLimit, random);
                            int solarSats = totalSolarSats(body);
                            forces = facilities.balanceBody(body, catalogue, forces, 0, solarSats);
                            EntityId id = noticeIds.allocate();
                            String bodyName = resolveBodyDisplayName(body);
                            pending = new ColonyFoundedNotification(id, body, bodyName);
                            return;
                        }
                    }
                    stage = DispatcherStage.CONSTRUCTION;
                }
                case CONSTRUCTION -> {
                    var result = facilities.advanceConstructionHour(
                            catalogue,
                            personnel,
                            forces,
                            body -> {
                                ColonyState state = colonies.get(body);
                                return (state != null && state.founded()) ? state.population() : 0;
                            },
                            this::totalSolarSats,
                            random);
                    forces = result.updatedForces();
                    stage = DispatcherStage.STARTER_SETUP;
                }
                case STARTER_SETUP -> {
                    int facilityLimit =
                            extendedBuildingsEnabled ? FacilityManager.UNBOUNDED_LIMIT : FacilityManager.STANDARD_LIMIT;
                    facilities.advanceStarterSetupHour(
                            catalogue,
                            body -> (onSurfaceScreen && body.equals(watchedSurfaceBody))
                                    ? watchedSurfaceTerrain
                                    : Optional.empty(),
                            facilityLimit,
                            random);
                    prepareCivilOrder();
                    stage = DispatcherStage.CIVIL;
                }
                case CIVIL -> {
                    while (civilBodyCursor < civilBodyOrder.size()) {
                        BodyRef body = civilBodyOrder.get(civilBodyCursor);
                        ColonyState colony = colonies.get(body);
                        if (activeCivilSession == null) {
                            if (!politics.isOwnedByPlayer(body)
                                    || colony == null
                                    || !colony.founded()
                                    || newlyFoundedThisHour.contains(body)) {
                                civilBodyCursor++;
                                continue;
                            }
                            activeCivilSession = ColonyCivilSimulator.startBodyEvaluation(
                                    body,
                                    catalogue,
                                    facilities,
                                    colony,
                                    technology,
                                    bodyDroids.getOrDefault(body, 0),
                                    onSurfaceScreen);
                        }
                        Optional<CivilNoticeEvent> notice = activeCivilSession.advanceUntilNoticeOrDone(random);
                        if (notice.isPresent()) {
                            CivilNoticeEvent event = notice.get();
                            boolean homeDestructionNotice =
                                    (event instanceof CivilNoticeEvent.ColonyCollapsed c && c.homeLost())
                                            || (event instanceof CivilNoticeEvent.ColonyRevolted r && r.homeLost());
                            if (homeDestructionNotice) {
                                pendingHomeDestruction = true;
                            }
                            EntityId id = noticeIds.allocate();
                            pending = new CivilNotification(id, event);
                            return;
                        }
                        finishCompletedCivilBody(body, colony);
                        civilBodyCursor++;
                    }
                    stage = DispatcherStage.RECONNAISSANCE;
                }
                case RECONNAISSANCE -> {
                    if (!reconPrepared) {
                        reconPrepared = true;
                        // Refresh infrastructure for any surviving founded player colonies after civil work.
                        for (BodyRef body : civilBodyOrder) {
                            ColonyState colony = colonies.get(body);
                            if (politics.isOwnedByPlayer(body) && colony != null && colony.founded()) {
                                int solarSats = totalSolarSats(body);
                                forces =
                                        facilities.balanceBody(body, catalogue, forces, colony.population(), solarSats);
                            }
                        }
                    }
                    while (true) {
                        if (nextReconMilestoneIndex < pendingReconMilestones.size()) {
                            ReconMilestone milestone = pendingReconMilestones.get(nextReconMilestoneIndex++);
                            EntityId id = noticeIds.allocate();
                            String bodyName = resolveBodyDisplayName(milestone.body());
                            pending = new ReconNotification(id, milestone, bodyName);
                            return;
                        }
                        if (reconBodyCursor >= civilBodyOrder.size()) {
                            break;
                        }
                        BodyRef body = civilBodyOrder.get(reconBodyCursor++);
                        ColonyState colony = colonies.get(body);
                        boolean foundedPlayerColony =
                                politics.isOwnedByPlayer(body) && colony != null && colony.founded();
                        ReconVisitOutcome outcome = reconnaissance.visitBody(
                                body,
                                date,
                                true,
                                politics,
                                bodyDroids.getOrDefault(body, 0),
                                foundedPlayerColony,
                                catalogue,
                                technology,
                                random);
                        pendingReconMilestones.clear();
                        pendingReconMilestones.addAll(outcome.milestones());
                        nextReconMilestoneIndex = 0;
                    }
                    stage = DispatcherStage.DISCOVERY;
                }
                case DISCOVERY -> {
                    DiscoveryResult discovery = DiscoveryEvaluator.evaluateGlobalDiscovery(
                            date,
                            lastDiscoveryDate,
                            catalogue,
                            facilities,
                            systemKnowledge,
                            planetKnowledge,
                            movingFleetSystemsGt2(),
                            technology,
                            random);
                    if (discovery.discovered()) {
                        BodyRef.Planet body = discovery.body().orElseThrow();
                        DiscoveryRoute route = discovery.route().orElseThrow();
                        planetKnowledge.put(body, PlanetKnowledge.DISCOVERED);
                        lastDiscoveryDate = discovery.updatedLastDiscoveryDate();
                        EntityId id = noticeIds.allocate();
                        String defaultName = body.taggedKey();
                        String resolvedName = bodyNameLookup.apply(defaultName);
                        String currentName =
                                (resolvedName != null && !resolvedName.isBlank()) ? resolvedName : defaultName;
                        pending = new DiscoveryNotification(id, body, route, currentName);
                        stage = DispatcherStage.DISCOVERY_NAMING;
                        return;
                    }
                    stage = DispatcherStage.TREASURY_SETTLE;
                }
                case DISCOVERY_NAMING -> stage = DispatcherStage.TREASURY_SETTLE;
                case TREASURY_SETTLE -> {
                    treasury.accrueTwentyFourths(pendingTaxTwentyFourths);
                    pendingTaxTwentyFourths = 0L;
                    stage = DispatcherStage.MINING;
                }
                case MINING -> {
                    var mining = MiningExecutor.executeMiningPhase(
                            catalogue,
                            systemKnowledge,
                            politics,
                            colonies,
                            facilities,
                            forces,
                            stores,
                            bodyDroids,
                            stationExpansionEnabled,
                            storageAlertsEnabled,
                            random);
                    for (BodyRef body : mining.alertedBodies()) {
                        appendMessageLog(new MessageLogEntry(
                                date.year(),
                                date.month(),
                                date.day(),
                                date.hour(),
                                "STORAGE_FULL",
                                body.taggedKey(),
                                "",
                                LocalisedText.of(
                                        TextKey.NOTICE_STORAGE_FULL, Map.of("body", resolveBodyDisplayName(body))),
                                0));
                    }
                    nextTravelFleetIndex = 0;
                    stage = DispatcherStage.FLEET_TRAVEL;
                }
                case FLEET_TRAVEL -> {
                    if (advanceFleetTravelPass(random)) {
                        return;
                    }
                    stage = DispatcherStage.TRADE_ROUTES;
                }
                case TRADE_ROUTES -> {
                    advanceTradeRoutesPass(random);
                    foreignFactionCursor = 0;
                    foreignForceSubstep = 0;
                    foreignForceCursor = 1;
                    pendingCombatPostAck = null;
                    stage = DispatcherStage.FOREIGN_FORCE_TRAVEL;
                }
                case FOREIGN_FORCE_TRAVEL -> {
                    if (advanceForeignForceTravelPass()) {
                        return;
                    }
                    stage = DispatcherStage.SPACE_LOCAL;
                    spyReports.clear();
                    pendingLocalEvents.addAll(spaceLocal.advanceHourly(date, stores, random));
                    nextLocalEventIndex = 0;
                }
                case SPACE_LOCAL -> {
                    if (nextLocalEventIndex < pendingLocalEvents.size()) {
                        LocalJobReturnEvent ev = pendingLocalEvents.get(nextLocalEventIndex++);
                        if (ev instanceof LocalJobReturnEvent.EranReturned(EranMissionTarget target)
                                && politics != null) {
                            FactionId chosenFaction =
                                    target == EranMissionTarget.LISONIAN ? Factions.LISONIAN : Factions.UNDORLING;
                            if (politics.faction(chosenFaction).isPresent()) {
                                politics = politics.withRelation(chosenFaction, FactionRelation.ALLIED);
                            }
                        } else if (ev instanceof LocalJobReturnEvent.BountyReturned) {
                            applyBountyEarthGarrisonClamp();
                        }
                        EntityId id = noticeIds.allocate();
                        pending = new LocalJobNotification(id, ev);
                        return;
                    }
                    stage = DispatcherStage.IDLE;
                    gate.settleHour();
                }
                case IDLE -> {}
            }
        }
    }

    private void prepareCivilOrder() {
        civilBodyOrder.clear();
        civilBodyCursor = 0;
        for (SystemDefinition system : catalogue.systems()) {
            if (!systemKnowledge
                    .getOrDefault(system.id(), SystemKnowledge.HIDDEN)
                    .isOpen()) {
                continue;
            }
            for (BodyRef.Planet planet : system.planets()) {
                civilBodyOrder.add(planet);
                civilBodyOrder.addAll(catalogue.moonsOf(planet));
            }
        }
    }

    private void finishCompletedCivilBody(BodyRef body, ColonyState colony) {
        pendingTaxTwentyFourths = Math.addExact(pendingTaxTwentyFourths, activeCivilSession.taxTwentyFourths());
        bodyDroids.put(body, activeCivilSession.updatedDroids());
        if (activeCivilSession.colonyLost()) {
            destroyBodyHoldings(body);
        } else {
            int solarSats = totalSolarSats(body);
            forces = facilities.balanceBody(body, catalogue, forces, colony.population(), solarSats);
        }
        activeCivilSession = null;
    }

    private void finaliseHomeLoss() {
        pendingHomeDestruction = false;
        if (activeCivilSession != null) {
            pendingTaxTwentyFourths = Math.addExact(pendingTaxTwentyFourths, activeCivilSession.taxTwentyFourths());
            activeCivilSession = null;
        }
        destroyBodyHoldings(Bodies.NEW_EARTH);
        if (faultMidHomeLoss) {
            faultMidHomeLoss = false;
            throw new IllegalStateException("Injected mid-home-loss settlement failure");
        }
        treasury.accrueTwentyFourths(pendingTaxTwentyFourths);
        pendingTaxTwentyFourths = 0L;
        terminalOutcome = new TerminalOutcome.Defeat("HOME_COLONY_LOST_CIVIL");
        pendingScreenTransitions.clear();
        stage = DispatcherStage.IDLE;
        gate.settleHour();
    }

    void clearBodyState(BodyRef body) {
        annihilation.clearBodyState(body, annihilationHost);
    }

    void destroyBodyHoldings(BodyRef body) {
        annihilation.destroyBodyHoldings(body, annihilationHost);
    }

    void eliminateFaction(FactionId factionId) {
        annihilation.eliminateFaction(factionId, annihilationHost);
    }

    void claimBodyForForeign(FactionId owner, BodyRef body, SemanticRandom random) {
        annihilation.claimBodyForForeign(owner, body, storyClock.morgrulAttack2Done(), annihilationHost, random);
    }

    void claimBodyForPlayer(
            BodyRef body, Optional<SurfaceTerrain> watchedTerrain, int facilityLimit, SemanticRandom random) {
        annihilation.claimBodyForPlayer(body, watchedTerrain, facilityLimit, annihilationHost, random);
    }

    private void visitIdeas() {
        var order = technology.inventionOrder();
        while (nextIdea < order.size()) {
            var invention = order.get(nextIdea++);
            var visit = technology.visit(invention);
            switch (visit) {
                case CONTINUE, MIDPOINT_WARNING -> {}
                case IDEA_READY -> pending = new IdeaReadyNotification(noticeIds.allocate(), invention);
            }
            if (pending != null) {
                return;
            }
        }
        gate.settleHour();
    }

    private boolean hasAnyPending() {
        return pending != null;
    }

    GameDate date() {
        return date;
    }

    int counter() {
        return gate.counter();
    }

    boolean hasPendingNotification() {
        return pending != null;
    }

    Optional<BlockingNotification> pendingNotification() {
        return Optional.ofNullable(pending);
    }

    long noticeAllocatorLastSequence() {
        return noticeIds.lastIssuedSequence();
    }

    boolean terminalHomeLoss() {
        return terminalOutcome instanceof TerminalOutcome.Defeat;
    }

    boolean terminalVictory() {
        return terminalOutcome instanceof TerminalOutcome.Victory;
    }

    boolean isTerminal() {
        return terminalOutcome.isTerminal();
    }

    TerminalOutcome terminalOutcome() {
        return terminalOutcome;
    }

    Forces forces() {
        return forces;
    }

    void setForces(Forces forces) {
        this.forces = Objects.requireNonNull(forces, "forces");
    }

    Politics politics() {
        return politics;
    }

    void setPolitics(Politics politics) {
        this.politics = Objects.requireNonNull(politics, "politics");
    }

    Optional<GameDate> lastDiscoveryDate() {
        return lastDiscoveryDate;
    }

    void setOnSurfaceScreen(boolean onSurfaceScreen) {
        this.onSurfaceScreen = onSurfaceScreen;
    }

    void setUnsafeFoundingContext(boolean unsafeFoundingContext) {
        this.unsafeFoundingContext = unsafeFoundingContext;
    }

    void setWatchedSurfaceContext(BodyRef watchedSurfaceBody, Optional<SurfaceTerrain> watchedSurfaceTerrain) {
        this.watchedSurfaceBody = watchedSurfaceBody;
        this.watchedSurfaceTerrain = Objects.requireNonNull(watchedSurfaceTerrain, "watchedSurfaceTerrain");
    }

    int storyGrade() {
        return storyGrade;
    }

    void setStoryGrade(int storyGrade) {
        this.storyGrade = storyGrade;
    }

    StoryClockState storyClocks() {
        return storyClock.snapshot();
    }

    private Set<SystemId> movingFleetSystemsGt2() {
        if (forces == null || forces.playerFleets().isEmpty()) {
            return Set.of();
        }
        var systems = new HashSet<SystemId>();
        for (OrderedEntityRegistry.Entry<PlayerFleet> entry : forces.playerFleets()) {
            PlayerFleet fleet = entry.value();
            if (fleet.status().isTravelling()) {
                systems.add(fleet.target().system());
            }
        }
        return systems;
    }

    void armMirachRevealTimer(int hours) {
        storyClock.armMirachRevealTimer(hours);
    }

    private static FactionRelation initialContactRelation(FactionId factionId) {
        if (Factions.MORGRUL.equals(factionId)
                || Factions.LISONIAN.equals(factionId)
                || Factions.UNDORLING.equals(factionId)
                || Factions.HIRACHI.equals(factionId)
                || Factions.DRUEDIAN.equals(factionId)
                || Factions.EARTHLING.equals(factionId)) {
            return FactionRelation.HOSTILE;
        }
        if (Factions.KALL.equals(factionId) || Factions.SYONIAN.equals(factionId)) {
            return FactionRelation.ALLIED;
        }
        return FactionRelation.NEUTRAL;
    }

    private boolean advanceFleetTravelPass(SemanticRandom random) {
        if (forces == null || forces.playerFleets().isEmpty()) {
            return false;
        }
        int pilotExp = personnel != null ? personnel.experience(StaffRole.PILOT) : 0;
        int step = pilotExp + 1;
        List<OrderedEntityRegistry.Entry<PlayerFleet>> entries = forces.playerFleets();
        while (nextTravelFleetIndex < entries.size()) {
            OrderedEntityRegistry.Entry<PlayerFleet> entry = entries.get(nextTravelFleetIndex);
            PlayerFleet fleet = entry.value();
            if (travelSubstep == TravelSubstep.ADVANCE) {
                if (!fleet.status().isTravelling()) {
                    nextTravelFleetIndex++;
                    continue;
                }
                int leg1 = fleet.leg1Work();
                int jump = fleet.jumpWork();
                int leg2 = fleet.leg2Work();
                boolean enteredJumpThisHour = (jump == 1 && leg1 == 0);
                boolean enteringJumpBoundary = (leg1 > 0 && leg1 <= step);
                if (enteringJumpBoundary && jump > 0) {
                    fleetsJumpedThisHour.add(entry.id());
                }
                if (leg1 > 0) {
                    leg1 = Math.max(0, leg1 - step);
                } else if (jump > 0) {
                    jump = Math.max(0, jump - 1);
                } else if (leg2 > 0) {
                    leg2 = Math.max(0, leg2 - step);
                }
                FleetStatus nextStatus;
                if (leg2 == 0) {
                    nextStatus = FleetStatus.ORBITING;
                } else if (leg1 > 0) {
                    nextStatus = FleetStatus.APPROACHING_JUMP;
                } else if (jump > 0) {
                    nextStatus = FleetStatus.HYPERSPACE_JUMP;
                } else {
                    nextStatus = FleetStatus.IN_TRANSIT;
                }
                final boolean resolvingSystemStarArrival =
                        nextStatus == FleetStatus.ORBITING && (fleet.target() instanceof FleetDestination.SystemStar);
                final FleetStatus committedStatus = resolvingSystemStarArrival ? FleetStatus.IN_TRANSIT : nextStatus;
                final int committedLeg1 = leg1;
                final int committedJump = jump;
                final int committedLeg2 = resolvingSystemStarArrival ? 1 : leg2;
                forces = forces.updatePlayerFleet(
                        entry.id(),
                        f -> new PlayerFleet(
                                f.name(),
                                f.kind(),
                                committedStatus,
                                f.target(),
                                committedLeg1,
                                committedJump,
                                committedLeg2,
                                f.composition(),
                                f.cargo()));
                if (enteredJumpThisHour && !storyClock.firstJumpSeen()) {
                    storyClock.markFirstJumpSeen();
                    pendingFirstJumpScenePostAck = true;
                    if (nextStatus != FleetStatus.ORBITING) {
                        nextTravelFleetIndex++;
                    } else {
                        travelSubstep = TravelSubstep.DRIFTING_SHIP_CHECK;
                    }
                    pending = new StoryMessageLineNotification(
                            noticeIds.allocate(), 34, Inventions.HYPERSPACE_DRIVE.value());
                    return true;
                }
                if (nextStatus != FleetStatus.ORBITING) {
                    nextTravelFleetIndex++;
                    continue;
                }
                travelSubstep = TravelSubstep.DRIFTING_SHIP_CHECK;
            }
            if (travelSubstep == TravelSubstep.DRIFTING_SHIP_CHECK) {
                travelSubstep = TravelSubstep.SYSTEM_EXPLORE;
                if (storyClock.driftingShipArmed()
                        && fleet.targetBody().isPresent()
                        && fleet.targetBody().get().equals(Bodies.PHOENIX_1)) {
                    storyClock.consumeDriftingShipArmed();
                    technology.offerForAnalysis(Inventions.PIRATE_SHIP);
                    pendingDriftingShipTalkPostAck = true;
                    pending =
                            new StoryMessageLineNotification(noticeIds.allocate(), 18, Inventions.PIRATE_SHIP.value());
                    return true;
                }
            }
            if (travelSubstep == TravelSubstep.SYSTEM_EXPLORE) {
                String sysName = capitaliseSystemId(fleet.targetSystem().value());
                if (!tradeRoutesEnabled || forces.tradeRouteOf(entry.id()).isEmpty()) {
                    String fleetName = fleet.name();
                    String arrivalBodyId = fleet.targetBody()
                            .map(b -> b.taggedKey())
                            .orElse(fleet.targetSystem().value());
                    LocalisedText arrivalDetail = fleet.targetBody()
                            .map(b -> LocalisedText.of(
                                    TextKey.NOTICE_FLEET_ARRIVED,
                                    Map.of("fleet", fleetName, "body", sysName + " " + formatArrivalBodyName(b))))
                            .orElseGet(() -> LocalisedText.of(
                                    TextKey.NOTICE_FLEET_ARRIVED_SYSTEM,
                                    Map.of("fleet", fleetName, "system", sysName)));
                    appendMessageLog(new MessageLogEntry(
                            date.year(),
                            date.month(),
                            date.day(),
                            date.hour(),
                            "FLEET_ARRIVED",
                            arrivalBodyId,
                            fleetName,
                            arrivalDetail,
                            0));
                }
                if (fleet.target() instanceof FleetDestination.SystemStar(SystemId sysId)) {
                    pendingTravelDiscoveryPlanets.clear();
                    pendingTravelDiscoveryCursor = 0;
                    if (Systems.ANTARES.equals(sysId) && storyClock.antaresDestroyed()) {
                        travelSubstep = TravelSubstep.ADVANCE;
                        forceScanFactionIndex = 0;
                        nextTravelFleetIndex++;
                        continue;
                    }
                    if (systemKnowledge.getOrDefault(sysId, SystemKnowledge.HIDDEN) == SystemKnowledge.DISCOVERED) {
                        systemKnowledge.put(sysId, SystemKnowledge.EXPLORED);
                        if (Systems.ANTARES.equals(sysId)) {
                            storyClock.armAntaresWarnTimerIfUnwarned();
                            technology.schedule(Inventions.SOLAR_PLANT, 150, 70, random);
                        }
                        for (BodyRef.Planet planet : catalogue.system(sysId).planets()) {
                            if (planetKnowledge.getOrDefault(planet, PlanetKnowledge.HIDDEN)
                                    == PlanetKnowledge.HIDDEN) {
                                pendingTravelDiscoveryPlanets.add(planet);
                            }
                        }
                        travelSubstep = TravelSubstep.SYSTEM_PLANET_DISCOVERY;
                        LocalisedText exploredText =
                                LocalisedText.of(TextKey.NOTICE_SYSTEM_EXPLORED, Map.of("system", sysName));
                        pending = new CampaignAlertNotification(
                                noticeIds.allocate(), "SYSTEM_EXPLORED", "", sysId.value(), exploredText);
                        return true;
                    }
                    List<BodyRef.Planet> sysPlanets = catalogue.system(sysId).planets();
                    BodyRef.Planet resolved = sysPlanets.getLast();
                    for (BodyRef.Planet planet : sysPlanets) {
                        if (planetKnowledge
                                .getOrDefault(planet, PlanetKnowledge.HIDDEN)
                                .isKnown()) {
                            resolved = planet;
                        }
                    }
                    final BodyRef resolvedTarget = resolved;
                    forces = forces.updatePlayerFleet(
                            entry.id(),
                            f -> new PlayerFleet(
                                    f.name(),
                                    f.kind(),
                                    FleetStatus.ORBITING,
                                    resolvedTarget,
                                    0,
                                    0,
                                    0,
                                    f.composition(),
                                    f.cargo()));
                    fleet = forces.playerFleet(entry.id()).orElseThrow().value();
                }
                travelSubstep = TravelSubstep.MOON_EXPLORATION;
            }
            if (travelSubstep == TravelSubstep.SYSTEM_PLANET_DISCOVERY) {
                while (pendingTravelDiscoveryCursor < pendingTravelDiscoveryPlanets.size()) {
                    BodyRef.Planet planet = pendingTravelDiscoveryPlanets.get(pendingTravelDiscoveryCursor++);
                    planetKnowledge.put(planet, PlanetKnowledge.DISCOVERED);
                    forces = forces.updatePlayerFleet(
                            entry.id(),
                            f -> new PlayerFleet(
                                    f.name(),
                                    f.kind(),
                                    FleetStatus.ORBITING,
                                    planet,
                                    0,
                                    0,
                                    0,
                                    f.composition(),
                                    f.cargo()));
                    pending = new DiscoveryNotification(
                            noticeIds.allocate(), planet, DiscoveryRoute.FLEET, resolveBodyDisplayName(planet));
                    return true;
                }
                if (fleet.target() instanceof FleetDestination.SystemStar(SystemId fallbackSys)) {
                    List<BodyRef.Planet> sysPlanets =
                            catalogue.system(fallbackSys).planets();
                    BodyRef.Planet resolved = sysPlanets.getLast();
                    for (BodyRef.Planet planet : sysPlanets) {
                        if (planetKnowledge
                                .getOrDefault(planet, PlanetKnowledge.HIDDEN)
                                .isKnown()) {
                            resolved = planet;
                        }
                    }
                    final BodyRef resolvedTarget = resolved;
                    forces = forces.updatePlayerFleet(
                            entry.id(),
                            f -> new PlayerFleet(
                                    f.name(),
                                    f.kind(),
                                    FleetStatus.ORBITING,
                                    resolvedTarget,
                                    0,
                                    0,
                                    0,
                                    f.composition(),
                                    f.cargo()));
                }
                pendingTravelDiscoveryPlanets.clear();
                pendingTravelDiscoveryCursor = 0;
                travelSubstep = TravelSubstep.MOON_EXPLORATION;
            }
            if (travelSubstep == TravelSubstep.MOON_EXPLORATION) {
                travelSubstep = TravelSubstep.BODY_CONTACT;
                forceScanFactionIndex = 0;
                if (fleet.targetBody().isPresent()) {
                    BodyRef target = fleet.requireTargetBody();
                    if (storyClock.antaresDestroyed() && Systems.ANTARES.equals(target.system())) {
                        travelSubstep = TravelSubstep.ADVANCE;
                        forceScanFactionIndex = 0;
                        nextTravelFleetIndex++;
                        continue;
                    }
                    BodyRef.Planet parentPlanet = target.parentRef().orElseGet(() -> (BodyRef.Planet) target);
                    if (planetKnowledge.getOrDefault(parentPlanet, PlanetKnowledge.HIDDEN)
                            == PlanetKnowledge.DISCOVERED) {
                        planetKnowledge.put(parentPlanet, PlanetKnowledge.EXPLORED);
                        EntityId noticeId = noticeIds.allocate();
                        pending = new MoonExplorationNotification(
                                noticeId,
                                parentPlanet,
                                fleet.kind() == FleetKind.CARRIER,
                                resolveBodyDisplayName(parentPlanet));
                        return true;
                    }
                }
            }
            if (travelSubstep == TravelSubstep.BODY_CONTACT) {
                travelSubstep = TravelSubstep.FORCE_CONTACT;
                forceScanFactionIndex = 0;
                if (fleet.kind() != FleetKind.CARRIER && fleet.targetBody().isPresent()) {
                    BodyRef target = fleet.requireTargetBody();
                    if (fleet.kind() == FleetKind.ARMY && Bodies.EARTH.equals(target) && spaceLocal != null) {
                        spaceLocal.setAvailability(LocalActor.MKA_CONTACT, 2);
                    }
                    Optional<Politics.Owner> owner = politics.ownerOf(target);
                    if (owner.isPresent() && owner.get() instanceof Politics.Foreign(var fid)) {
                        if (politics.relationOf(fid).isUncontacted()) {
                            pending = buildFirstContactNotification(
                                    fid, target, FirstContactContext.PLAYER_FLEET_AT_FOREIGN_BODY);
                            return true;
                        }
                    }
                }
            }
            if (travelSubstep == TravelSubstep.FORCE_CONTACT) {
                if (fleet.kind() != FleetKind.CARRIER && fleet.targetBody().isPresent()) {
                    BodyRef target = fleet.requireTargetBody();
                    List<Politics.Faction> factionList = politics.factions();
                    while (forceScanFactionIndex < factionList.size()) {
                        Politics.Faction faction = factionList.get(forceScanFactionIndex++);
                        if (!faction.relation().isUncontacted()) {
                            continue;
                        }
                        if (hasActiveForeignForceAt(faction.id(), target)) {
                            pending = buildFirstContactNotification(
                                    faction.id(), target, FirstContactContext.PLAYER_FLEET_AT_FOREIGN_FORCE);
                            return true;
                        }
                    }
                }
                if (storyClock.antaresRescueTalkArmed()
                        && !storyClock.antaresDestroyed()
                        && fleet.targetBody().isPresent()) {
                    BodyRef target = fleet.requireTargetBody();
                    if (Systems.ANTARES.equals(target.system()) && isIntactAntaresRescueColony(target)) {
                        storyClock.consumeAntaresRescueTalkArmed();
                        pendingAntaresRescueTalkPostAck = true;
                        travelSubstep = TravelSubstep.ADVANCE;
                        forceScanFactionIndex = 0;
                        nextTravelFleetIndex++;
                        pending = new StoryMessageLineNotification(noticeIds.allocate(), 45, Factions.ERAN.value());
                        return true;
                    }
                }
                travelSubstep = TravelSubstep.ADVANCE;
                forceScanFactionIndex = 0;
                nextTravelFleetIndex++;
            }
        }
        return false;
    }

    private boolean advanceForeignForceTravelPass() {
        if (forces == null || politics == null) {
            return false;
        }
        List<Politics.Faction> factionList = politics.factions();
        while (foreignFactionCursor < factionList.size()) {
            Politics.Faction faction = factionList.get(foreignFactionCursor);
            int factionForceCount = countForeignForces(faction.id());
            if (foreignForceSubstep == 0) {
                while (foreignForceCursor <= factionForceCount) {
                    int forceNum = foreignForceCursor++;
                    OrderedEntityRegistry.Entry<ForeignForce> entry =
                            forces.foreignForceEntry(faction.id(), forceNum).orElse(null);
                    if (entry == null || entry.value().activity() != ForeignForceActivity.IN_TRANSIT) {
                        continue;
                    }
                    ForeignForce existing = entry.value();
                    int remaining = Math.max(0, existing.travel() - 1);
                    ForeignForceActivity nextActivity =
                            remaining == 0 ? ForeignForceActivity.STATIONED : ForeignForceActivity.IN_TRANSIT;
                    forces = forces.updateForeignForce(
                            entry.id(),
                            ff -> new ForeignForce(
                                    ff.location(),
                                    ff.mission(),
                                    nextActivity,
                                    ff.nextMission(),
                                    remaining,
                                    ff.timer(),
                                    ff.units()));
                    if (remaining == 0) {
                        BodyRef target = existing.location().orElseThrow();
                        FactionRelation currentRelation = politics.relationOf(faction.id());
                        boolean atLocalColony = forces.localForceAt(target).isPresent();
                        boolean atStationaryFleet = hasStationaryNonCarrierPlayerFleetAt(target);
                        if (currentRelation.isUncontacted() && (atLocalColony || atStationaryFleet)) {
                            FirstContactContext context = atLocalColony
                                    ? FirstContactContext.FOREIGN_FORCE_AT_PLAYER_COLONY
                                    : FirstContactContext.FOREIGN_FORCE_AT_PLAYER_FLEET;
                            pending = buildFirstContactNotification(faction.id(), target, context);
                            return true;
                        }
                        if (currentRelation.isHostile() && (atLocalColony || atStationaryFleet)) {
                            String sysName = capitaliseSystemId(target.system().value());
                            LocalisedText where = formatBodyLongName(sysName, target);
                            LocalisedText approachingText =
                                    LocalisedText.of(TextKey.NOTICE_ENEMY_APPROACHING, Map.of("longBody", where));
                            pending = new CampaignAlertNotification(
                                    noticeIds.allocate(),
                                    "ENEMY_APPROACHING",
                                    faction.id().value(),
                                    target.taggedKey(),
                                    approachingText);
                            return true;
                        }
                    }
                }
                foreignForceSubstep = 1;
                foreignForceCursor = 1;
            }
            if (foreignForceSubstep == 1) {
                while (foreignForceCursor <= factionForceCount) {
                    int forceNum = foreignForceCursor++;
                    OrderedEntityRegistry.Entry<ForeignForce> entry =
                            forces.foreignForceEntry(faction.id(), forceNum).orElse(null);
                    if (entry == null) {
                        continue;
                    }
                    ForeignForce existing = entry.value();
                    if (existing.activity() != ForeignForceActivity.STATIONED
                            || existing.nextMission() == ForeignForceMission.NONE
                            || existing.timer() <= 0) {
                        continue;
                    }
                    int nextTimer = existing.timer() - 1;
                    if (nextTimer > 0) {
                        forces = forces.updateForeignForce(
                                entry.id(),
                                ff -> new ForeignForce(
                                        ff.location(),
                                        ff.mission(),
                                        ff.activity(),
                                        ff.nextMission(),
                                        ff.travel(),
                                        nextTimer,
                                        ff.units()));
                        continue;
                    }
                    ForeignForceMission triggeredMission = existing.nextMission();
                    forces = forces.updateForeignForce(
                            entry.id(),
                            ff -> new ForeignForce(
                                    ff.location(),
                                    ff.mission(),
                                    ff.activity(),
                                    ForeignForceMission.NONE,
                                    ff.travel(),
                                    0,
                                    ff.units()));
                    BodyRef target = existing.location().orElseThrow();
                    boolean isGroundMission = triggeredMission.triggersGroundAssault();
                    if (isGroundMission && politics.isOwnedByPlayer(target) && !Bodies.NEW_EARTH.equals(target)) {
                        throw new IllegalStateException(
                                "Unsupported pending defensive ground mission outside New Earth: "
                                        + target.taggedKey());
                    }
                    boolean groundBattle =
                            isGroundMission && Bodies.NEW_EARTH.equals(target) && politics.isOwnedByPlayer(target);
                    boolean defended = hasDefendingPlayerArmyOrPirateAtPlanet(target);
                    if (!defended && !groundBattle) {
                        continue;
                    }
                    BodyRef.Planet battlePlanet = target.parentRef().orElseGet(() -> (BodyRef.Planet) target);
                    LocalisedText attackerName =
                            LocalisedText.of(FactionPresentationCatalogue.singularNameKey(faction.id()));
                    pendingCombatPostAck = new PendingScreenTransition.EnterSpaceCombat(
                            battlePlanet,
                            target,
                            faction.id(),
                            attackerName,
                            forceNum,
                            groundBattle,
                            triggeredMission.isHighMission());
                    String sysName = capitaliseSystemId(target.system().value());
                    LocalisedText where = groundBattle
                            ? formatBodyLongName(sysName, target)
                            : formatBodyLongName(sysName, battlePlanet);
                    LocalisedText factionToken =
                            LocalisedText.of(FactionPresentationCatalogue.singularNameKey(faction.id()));
                    LocalisedText attackText = LocalisedText.of(
                            groundBattle ? TextKey.NOTICE_ATTACK_COLONY : TextKey.NOTICE_ATTACK_FLEET,
                            Map.of("faction", factionToken, "longBody", where));
                    pending = new CampaignAlertNotification(
                            noticeIds.allocate(),
                            "FOREIGN_ATTACK",
                            faction.id().value(),
                            target.taggedKey(),
                            attackText);
                    return true;
                }
            }
            foreignFactionCursor++;
            foreignForceSubstep = 0;
            foreignForceCursor = 1;
        }
        return false;
    }

    private int countForeignForces(FactionId factionId) {
        int count = 0;
        String scope = factionId.value();
        for (OrderedEntityRegistry.Entry<ForeignForce> entry : forces.foreignForces()) {
            if (scope.equals(entry.id().ownerScope())) {
                count++;
            }
        }
        return count;
    }

    private boolean hasDefendingPlayerArmyOrPirateAtPlanet(BodyRef target) {
        BodyRef.Planet battlePlanet = target.parentRef().orElseGet(() -> (BodyRef.Planet) target);
        for (OrderedEntityRegistry.Entry<PlayerFleet> entry : forces.playerFleets()) {
            PlayerFleet fleet = entry.value();
            if (!fleet.status().isTravelling()
                    && (fleet.kind() == FleetKind.ARMY || fleet.kind() == FleetKind.PIRATE)
                    && fleet.targetBody().isPresent()) {
                BodyRef fleetBody = fleet.targetBody().get();
                BodyRef.Planet fleetPlanet = fleetBody.parentRef().orElseGet(() -> (BodyRef.Planet) fleetBody);
                if (fleetPlanet.equals(battlePlanet)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasStationaryNonCarrierPlayerFleetAt(BodyRef target) {
        for (OrderedEntityRegistry.Entry<PlayerFleet> entry : forces.playerFleets()) {
            PlayerFleet fleet = entry.value();
            if (fleet.kind() != FleetKind.CARRIER
                    && !fleet.status().isTravelling()
                    && fleet.targetBody().equals(Optional.of(target))) {
                return true;
            }
        }
        return false;
    }

    boolean hasActiveForeignForceAt(FactionId factionId, BodyRef target) {
        String scope = factionId.value();
        for (OrderedEntityRegistry.Entry<ForeignForce> entry : forces.foreignForces()) {
            if (!scope.equals(entry.id().ownerScope())) {
                continue;
            }
            ForeignForce ff = entry.value();
            if (ff.activity() == ForeignForceActivity.STATIONED && ff.location().equals(Optional.of(target))) {
                return true;
            }
        }
        return false;
    }

    void emitJadeRadioNotice(long cost, String localForceName) {
        Objects.requireNonNull(localForceName, "localForceName");
        this.pendingJadeRadioPostAck = true;
        this.pendingJadeRadioCost = cost;
        this.pendingJadeRadioLocalForceName = localForceName;
        this.pending = new StoryMessageLineNotification(noticeIds.allocate(), 13, Inventions.RADIO.value());
    }

    void emitRadioOnlyNotice() {
        this.pendingRadioOfferPostAck = true;
        this.pending = new StoryMessageLineNotification(noticeIds.allocate(), 13, Inventions.RADIO.value());
    }

    void emitExplorer1Line21Notice() {
        this.pendingExplorer1Line21PostAck = true;
        this.pending = new StoryMessageLineNotification(noticeIds.allocate(), 21, Inventions.MISSILE.value());
    }

    void emitExplorer2Line31Notice() {
        this.pendingExplorer2Line31PostAck = true;
        this.pending = new StoryMessageLineNotification(noticeIds.allocate(), 31, Inventions.PLASMA_GUN.value());
    }

    void emitTransientAlertNotice(String kind, String targetId, LocalisedText localisedText) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(localisedText, "localisedText");
        this.pending = new CampaignAlertNotification(noticeIds.allocate(), kind, "", targetId, localisedText);
    }

    private int totalSolarSats(BodyRef body) {
        return facilities.countFinished(body, CampaignState.SOLAR_PLANT_FACILITY, true)
                + bodySolarSats.getOrDefault(body, 0);
    }

    boolean consumeJadeForceCreatedOnAck() {
        boolean created = jadeForceCreatedOnAck;
        jadeForceCreatedOnAck = false;
        return created;
    }

    boolean isAntaresDestroyed() {
        return storyClock.antaresDestroyed();
    }

    boolean isAntaresAnnihilated() {
        return storyClock.antaresDestroyed() && !pendingAntaresDestroyPostAck;
    }

    boolean isPendingAntaresDestroyNotice(EntityId noticeId) {
        return pendingAntaresDestroyPostAck
                && pending instanceof StoryMessageLineNotification line
                && line.id().equals(noticeId)
                && line.lineNumber() == 27;
    }

    private boolean emitDeferredGroundWaveNoticesIfAny() {
        boolean wave2 = pendingGroundWave2PostConquest;
        boolean wave3 = pendingGroundWave3PostConquest;
        pendingGroundWave2PostConquest = false;
        pendingGroundWave3PostConquest = false;
        if (!wave2 && !wave3) {
            return false;
        }
        emitGroundWaveNotices(wave2, wave3);
        return pending != null;
    }

    static boolean qualifiesForLeagueResolution(Politics politics, FactionId principalOwner) {
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(principalOwner, "principalOwner");
        if (!isLeagueMember(principalOwner)) {
            return false;
        }
        for (FactionId member : LEAGUE_MEMBERS) {
            if (member.equals(principalOwner)) {
                continue;
            }
            Politics.Faction faction = politics.faction(member).orElse(null);
            if (faction == null || (faction.alive() && !faction.relation().isAllied())) {
                return false;
            }
        }
        return true;
    }

    private static boolean isLeagueMember(FactionId factionId) {
        return LEAGUE_MEMBERS.contains(factionId);
    }

    private boolean hasPoweredAntaresObservatory() {
        if (facilities == null) {
            return false;
        }
        for (OrderedEntityRegistry.Entry<FacilityInstallation> entry : facilities.entries()) {
            FacilityInstallation inst = entry.value();
            if (Systems.ANTARES.equals(inst.site().body().system())
                    && Facilities.OBSERVATORY.equals(inst.type())
                    && inst.work().remaining() == 0
                    && inst.operation().powered()) {
                return true;
            }
        }
        return false;
    }

    private boolean isIntactAntaresRescueColony(BodyRef target) {
        if (colonies == null || politics == null) {
            return false;
        }
        ColonyState colony = colonies.get(target);
        if (colony == null || !colony.founded()) {
            return false;
        }
        Optional<Politics.Owner> owner = politics.ownerOf(target);
        if (owner.isEmpty()) {
            return false;
        }
        return owner.get() instanceof Politics.Player
                || (owner.get() instanceof Politics.Foreign(FactionId fid) && Factions.ERAN.equals(fid));
    }

    Set<EntityId> fleetsJumpedThisHour() {
        return Set.copyOf(fleetsJumpedThisHour);
    }

    private enum FirstContactContext {
        PLAYER_FLEET_AT_FOREIGN_BODY,
        PLAYER_FLEET_AT_FOREIGN_FORCE,
        FOREIGN_FORCE_AT_PLAYER_COLONY,
        FOREIGN_FORCE_AT_PLAYER_FLEET
    }

    private FirstContactNotification buildFirstContactNotification(
            FactionId factionId, BodyRef target, FirstContactContext context) {
        LocalisedText raceName = LocalisedText.of(FactionPresentationCatalogue.pluralNameKey(factionId));
        String sysName = capitaliseSystemId(target.system().value());
        LocalisedText localised = switch (context) {
            case PLAYER_FLEET_AT_FOREIGN_BODY ->
                LocalisedText.of(TextKey.NOTICE_FIRST_CONTACT_TRADE, Map.of("system", sysName, "faction", raceName));
            case PLAYER_FLEET_AT_FOREIGN_FORCE ->
                LocalisedText.of(TextKey.NOTICE_FIRST_CONTACT_EXPLORE, Map.of("system", sysName, "faction", raceName));
            case FOREIGN_FORCE_AT_PLAYER_COLONY ->
                LocalisedText.of(TextKey.NOTICE_FIRST_CONTACT_HOME, Map.of("system", sysName, "faction", raceName));
            case FOREIGN_FORCE_AT_PLAYER_FLEET ->
                LocalisedText.of(
                        TextKey.NOTICE_FIRST_CONTACT_SYSTEM,
                        Map.of("longBody", formatBodyLongName(sysName, target), "faction", raceName));
        };
        return new FirstContactNotification(noticeIds.allocate(), factionId, raceName, sysName, target, localised);
    }

    LocalisedText formatBodyLongName(BodyRef target) {
        return formatBodyLongName(capitaliseSystemId(target.system().value()), target);
    }

    private LocalisedText formatBodyLongName(String sysName, BodyRef target) {
        if (target.isMoon()) {
            BodyRef.Planet parent = target.parentRef().orElseThrow();
            return LocalisedText.of(
                    TextKey.COMMON_LONG_BODY_MOON,
                    Map.of(
                            "system",
                            sysName,
                            "planet",
                            resolveBodyDisplayName(parent),
                            "moon",
                            resolveBodyDisplayName(target)));
        }
        return LocalisedText.of(
                TextKey.COMMON_LONG_BODY_PLANET, Map.of("system", sysName, "body", resolveBodyDisplayName(target)));
    }

    private static String capitaliseSystemId(String rawSystemId) {
        if (rawSystemId == null || rawSystemId.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(rawSystemId.charAt(0))
                + rawSystemId.substring(1).toLowerCase(Locale.ROOT);
    }

    private String formatArrivalBodyName(BodyRef target) {
        if (target.isMoon()) {
            BodyRef.Planet parent = target.parentRef().orElseThrow();
            return resolveBodyDisplayName(parent) + " / " + resolveBodyDisplayName(target);
        }
        return resolveBodyDisplayName(target);
    }

    private String resolveBodyDisplayName(BodyRef body) {
        String key = body.taggedKey();
        String resolved = bodyNameLookup.apply(key);
        return (resolved != null && !resolved.isBlank()) ? resolved : key;
    }

    static String reconMessageKind(ReconMilestone milestone) {
        return switch (milestone) {
            case ReconMilestone.MiningReadiness mr -> mr.miningReady() ? "MINING_READY" : "MINING_UNSUITABLE";
            case ReconMilestone.ColonisationSuitability cs ->
                cs.suitable() ? "COLONISATION_SUITABLE" : "COLONISATION_UNSUITABLE";
            case ReconMilestone.AlienActivity _ -> "ALIEN_ACTIVITY";
            case ReconMilestone.ForeignColonyFound _ -> "FOREIGN_COLONY_FOUND";
        };
    }

    static String reconSubject(ReconMilestone milestone) {
        return milestone instanceof ReconMilestone.ForeignColonyFound fc
                ? fc.faction().value()
                : "";
    }

    static LocalisedText reconLocalised(ReconMilestone milestone, String bodyName) {
        return switch (milestone) {
            case ReconMilestone.MiningReadiness mr ->
                LocalisedText.of(
                        mr.miningReady() ? TextKey.NOTICE_RECON_MINING_YES : TextKey.NOTICE_RECON_MINING_NO,
                        Map.of("body", bodyName));
            case ReconMilestone.ColonisationSuitability cs ->
                LocalisedText.of(
                        cs.suitable() ? TextKey.NOTICE_RECON_LIVING_YES : TextKey.NOTICE_RECON_LIVING_NO,
                        Map.of("body", bodyName));
            case ReconMilestone.AlienActivity _ ->
                LocalisedText.of(TextKey.NOTICE_RECON_ALIEN_ACTIVITY, Map.of("body", bodyName));
            case ReconMilestone.ForeignColonyFound fc ->
                LocalisedText.of(
                        TextKey.NOTICE_RECON_FOREIGN_COLONY,
                        Map.of(
                                "body",
                                bodyName,
                                "faction",
                                LocalisedText.of(FactionPresentationCatalogue.pluralNameKey(fc.faction()))));
        };
    }

    void appendMessageLog(MessageLogEntry entry) {
        Objects.requireNonNull(entry, "entry");
        if (messageLog.size() == RetainedEconomyState.MAX_MESSAGES) {
            messageLog.removeFirst();
        }
        messageLog.addLast(entry);
    }

    List<MessageLogEntry> messageLog() {
        return List.copyOf(messageLog);
    }

    boolean satelliteTheftDone() {
        return storyClock.satelliteTheftDone();
    }

    int satelliteTheftTimer() {
        return storyClock.satelliteTheftTimer();
    }

    void scheduleSatelliteTheftTimer(int hours) {
        storyClock.scheduleSatelliteTheftTimer(hours);
    }

    void armFaultMidHomeLoss() {
        this.faultMidHomeLoss = true;
    }

    void emitMinerStationControlCentreNotice(BodyRef body, Optional<SurfaceTerrain> watchedTerrain, int facilityLimit) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(watchedTerrain, "watchedTerrain");
        this.pendingMinerStationAutoPlace = new PendingMinerStationAutoPlace(body, watchedTerrain, facilityLimit);
        this.pending = new StoryMessageLineNotification(noticeIds.allocate(), 4, body.taggedKey());
    }

    void autoPlaceMinerStation(
            BodyRef body, Optional<SurfaceTerrain> watchedTerrain, int facilityLimit, SemanticRandom random) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(watchedTerrain, "watchedTerrain");
        Objects.requireNonNull(random, "random");
        Optional<EntityId> placed = facilities.placeAutoFacility(
                body, Facilities.MINER_STATION, catalogue, watchedTerrain, facilityLimit, random);
        if (placed.isPresent()) {
            ColonyState colony = colonies.get(body);
            int pop = (colony != null && colony.founded()) ? colony.population() : 0;
            int solarSats = totalSolarSats(body);
            forces = facilities.balanceBody(body, catalogue, forces, pop, solarSats);
        }
    }

    void markJaanosianMeeting1Done() {
        storyClock.markJaanosianMeeting1Done();
    }

    boolean deviceRevealed() {
        return storyClock.deviceRevealed();
    }

    int consumeCommandRoomHologramVecOrdinal() {
        int ordinal = pendingHologramVecOrdinal;
        pendingHologramVecOrdinal = 0;
        return ordinal;
    }

    private int resolveInventionOrdinal(InventionId completed) {
        List<InventionDefinition> inventions = catalogue.inventions();
        for (int i = 0; i < inventions.size(); i++) {
            if (inventions.get(i).id().equals(completed)) {
                return Math.clamp(i + 1, 1, 35);
            }
        }
        throw new IllegalArgumentException("Unknown invention in catalogue: " + completed.value());
    }

    private void enqueueScreenTransition(PendingScreenTransition transition) {
        Objects.requireNonNull(transition, "transition");
        if (!(transition instanceof PendingScreenTransition.None)) {
            pendingScreenTransitions.addLast(transition);
        }
    }

    boolean hasPendingScreenTransition() {
        return !pendingScreenTransitions.isEmpty();
    }

    PendingScreenTransition consumePendingScreenTransition() {
        PendingScreenTransition next = pendingScreenTransitions.pollFirst();
        return next != null ? next : new PendingScreenTransition.None();
    }

    void setStoryClocksForTesting(StoryClockState clocks) {
        storyClock.loadForTesting(clocks);
    }

    void cancelKallBetrayal(SemanticRandom random) {
        storyClock.cancelKallBetrayal(storyHost, random);
    }

    void delayMorgrulAttack3IfPending() {
        storyClock.delayMorgrulAttack3IfPending();
    }

    void emitStoryMessageLine(int lineNumber, String subjectId) {
        if (pending != null) {
            throw new IllegalStateException("Cannot emit StoryMessageLine while a blocking notice is pending");
        }
        pending = new StoryMessageLineNotification(noticeIds.allocate(), lineNumber, subjectId);
    }

    void applySpaceBattleEndEffects(BodyRef.Planet battlePlanet, boolean playerWon, SemanticRandom random) {
        if (!playerWon) {
            return;
        }
        if (!storyClock.firstBattleWon()) {
            storyClock.markFirstBattleWon();
            technology.schedule(Inventions.TWIN_LASER_GUN, 20, 20, random);
            technology.schedule(Inventions.TROOPER, 90, 50, random);
        }
        boolean emitWave2 = storyClock.consumeMorgrulAttack2Open();
        if (emitWave2) {
            technology.schedule(Inventions.TRACTOR_BEAM, 3, 0, random);
        }
        boolean emitWave3 = storyClock.consumeMorgrulAttack3Open();
        if (Systems.SUN.equals(battlePlanet.system()) && spaceLocal != null) {
            spaceLocal.setAvailability(LocalActor.MKA_CONTACT, 2);
        }
        if (emitWave2 && emitWave3) {
            pendingMorgrulAttack2PostAck = true;
            pendingMorgrulAttack3LineAfterWave2 = true;
            emitStoryMessageLine(16, Factions.MORGRUL.value());
        } else if (emitWave2) {
            pendingMorgrulAttack2PostAck = true;
            emitStoryMessageLine(16, Factions.MORGRUL.value());
        } else if (emitWave3) {
            pendingMorgrulAttack3PostAck = true;
            emitStoryMessageLine(19, Factions.MORGRUL.value());
        }
    }

    void applyGroundBattleEndEffects(
            BodyRef battleBody,
            boolean playerAttack,
            boolean playerWon,
            Optional<SurfaceTerrain> watchedTerrain,
            int facilityLimit,
            SemanticRandom random) {
        Objects.requireNonNull(battleBody, "battleBody");
        Objects.requireNonNull(watchedTerrain, "watchedTerrain");
        Objects.requireNonNull(random, "random");
        if (!playerAttack && !Bodies.NEW_EARTH.equals(battleBody)) {
            throw new IllegalStateException(
                    "Unsupported non-home defensive ground settlement: " + battleBody.taggedKey());
        }
        if (!playerWon && !playerAttack && Bodies.NEW_EARTH.equals(battleBody)) {
            triggerHomeLossDefeatFromGroundBattle(random);
            return;
        }
        if (!playerWon) {
            return;
        }
        if (!storyClock.firstBattleWon()) {
            storyClock.markFirstBattleWon();
            technology.schedule(Inventions.TWIN_LASER_GUN, 20, 20, random);
        }
        boolean emitWave2 = storyClock.consumeMorgrulAttack2Open();
        boolean emitWave3 = storyClock.consumeMorgrulAttack3Open();
        if (playerAttack && politics != null) {
            Politics.Holding oldHolding = null;
            for (Politics.Holding holding : politics.ownership()) {
                if (holding.body().equals(battleBody)) {
                    oldHolding = holding;
                    break;
                }
            }
            if (oldHolding != null
                    && oldHolding.principal()
                    && oldHolding.owner() instanceof Politics.Foreign(FactionId principalOwner)) {
                pendingGroundPrincipalConquest =
                        new PendingGroundPrincipalConquest(battleBody, principalOwner, watchedTerrain, facilityLimit);
                pendingGroundWave2PostConquest = emitWave2;
                pendingGroundWave3PostConquest = emitWave3;
                LocalisedText factionToken =
                        LocalisedText.of(FactionPresentationCatalogue.pluralNameKey(principalOwner));
                LocalisedText eliminatedText =
                        LocalisedText.of(TextKey.NOTICE_FACTION_ELIMINATED, Map.of("faction", factionToken));
                pending = new CampaignAlertNotification(
                        noticeIds.allocate(),
                        "FACTION_ELIMINATED",
                        principalOwner.value(),
                        battleBody.taggedKey(),
                        eliminatedText);
                return;
            }
            claimBodyForPlayer(battleBody, watchedTerrain, facilityLimit, random);
        }
        if (emitWave2 || emitWave3) {
            emitGroundWaveNotices(emitWave2, emitWave3);
        }
    }

    private void triggerHomeLossDefeatFromGroundBattle(SemanticRandom random) {
        destroyBodyHoldings(Bodies.NEW_EARTH);
        random.nextWord(3_000);
        terminalOutcome = new TerminalOutcome.Defeat("HOME_COLONY_LOST_GROUND");
        pendingScreenTransitions.clear();
        stage = DispatcherStage.IDLE;
        gate.settleHour();
    }

    private void emitGroundWaveNotices(boolean emitWave2, boolean emitWave3) {
        if (emitWave2 && emitWave3) {
            pendingMorgrulAttack2PostAck = true;
            pendingMorgrulAttack3GroundLineAfterWave2 = true;
            emitStoryMessageLine(16, Factions.MORGRUL.value());
        } else if (emitWave2) {
            pendingMorgrulAttack2PostAck = true;
            emitStoryMessageLine(16, Factions.MORGRUL.value());
        } else if (emitWave3) {
            pendingMorgrulAttack3GroundPostAck = true;
            emitStoryMessageLine(16, Factions.MORGRUL.value());
        }
    }

    private void applyBountyEarthGarrisonClamp() {
        if (forces == null) {
            return;
        }
        Optional<Forces.Garrison> existing = forces.garrisonAt(Bodies.EARTH);
        if (existing.isEmpty()) {
            return;
        }
        EnumMap<UnitClass, Integer> updated =
                new EnumMap<>(existing.get().units().counts());
        subtractClamped(updated, UnitClass.HUNTER, 20);
        subtractClamped(updated, UnitClass.DESTROYER, 1);
        subtractClamped(updated, UnitClass.CRUISER, 2);
        subtractClamped(updated, UnitClass.BATTLE_TANK, 10);
        subtractClamped(updated, UnitClass.AIRCRAFT, 10);
        subtractClamped(updated, UnitClass.MISSILE_LAUNCHER, 10);
        forces = forces.replaceGarrison(Bodies.EARTH, new UnitCounts(updated));
    }

    private static void subtractClamped(EnumMap<UnitClass, Integer> counts, UnitClass unit, int delta) {
        counts.put(unit, Math.max(0, counts.getOrDefault(unit, 0) - delta));
    }

    void revealSystemIfUnknown(SystemId systemId) {
        if (systemKnowledge != null
                && systemKnowledge.getOrDefault(systemId, SystemKnowledge.HIDDEN) == SystemKnowledge.HIDDEN) {
            systemKnowledge.put(systemId, SystemKnowledge.DISCOVERED);
        }
    }

    void advanceTradeRoutesPass(SemanticRandom random) {
        if (!tradeRoutesEnabled || forces == null || forces.tradeRoutes().isEmpty()) {
            return;
        }
        List<OrderedEntityRegistry.Entry<PlayerFleet>> originalFleets = forces.playerFleets();
        List<TradeRoute> originalRoutes = forces.tradeRoutes();
        Map<EntityId, Integer> routeSlotByFleet = HashMap.newHashMap(originalRoutes.size());
        for (int i = 0; i < originalRoutes.size(); i++) {
            routeSlotByFleet.put(originalRoutes.get(i).fleetId(), i);
        }
        int pilotExp = personnel != null ? personnel.experience(StaffRole.PILOT) : 0;
        int pilotGrade = pilotExp > 0
                ? personnel
                        .appointment(StaffRole.PILOT)
                        .map(id -> PersonnelCatalogue.candidate(id).grade())
                        .orElse(0)
                : 0;
        Map<BodyRef, Boolean> tradableStopCache = new HashMap<>();
        Map<BodyRef, Long> hubCapacityCache = new HashMap<>();
        var batch = new TradeRoutesPassBatch(originalFleets, originalRoutes);

        for (int fleetIdx = 0; fleetIdx < originalFleets.size(); fleetIdx++) {
            OrderedEntityRegistry.Entry<PlayerFleet> entry = originalFleets.get(fleetIdx);
            Integer routeSlotObj = routeSlotByFleet.get(entry.id());
            if (routeSlotObj == null) {
                continue;
            }
            int routeSlot = routeSlotObj;
            TradeRoute route = originalRoutes.get(routeSlot);
            PlayerFleet fleet = entry.value();
            if (fleet.kind() != FleetKind.TRADE) {
                batch.removeRoute(routeSlot);
                continue;
            }
            List<BodyRef> stops = route.stops();
            int lostIdx = firstUnownedOrUntradableStopIndex(stops, tradableStopCache);
            if (lostIdx >= 0) {
                batch.removeRoute(routeSlot);
                appendTradeRouteEndedLog(
                        fleet.name(),
                        stops.get(lostIdx),
                        LocalisedText.of(TextKey.ROUTE_REASON_WAYPOINT_UNAVAILABLE, Map.of("stop", lostIdx + 1)));
                continue;
            }
            int reachIdx = firstReachFailureStopIndex(fleet, stops, pilotExp, pilotGrade, catalogue);
            if (reachIdx >= 0) {
                batch.removeRoute(routeSlot);
                appendTradeRouteEndedLog(
                        fleet.name(),
                        stops.get(reachIdx),
                        LocalisedText.of(TextKey.ROUTE_REASON_WAYPOINT_RANGE, Map.of("stop", reachIdx + 1)));
                continue;
            }
            if (FleetEquipmentTables.availableCargoRoomTonnes(fleet) <= 0L
                    && TradeRouteTransfer.totalOreAboard(fleet.cargo()) <= 0L) {
                batch.removeRoute(routeSlot);
                appendTradeRouteEndedLog(
                        fleet.name(),
                        stops.get(route.currentStopIndex()),
                        LocalisedText.of(TextKey.ROUTE_REASON_NO_CARGO));
                continue;
            }
            if (route.phase() == TradeRoutePhase.FLYING) {
                advanceFlyingTradeRoute(fleetIdx, routeSlot, fleet, route, batch, hubCapacityCache, random);
            } else {
                advanceDockedTradeRoute(fleetIdx, routeSlot, fleet, route, batch, hubCapacityCache, random);
            }
        }
        forces = batch.commitIfChanged(forces);
    }

    private void advanceFlyingTradeRoute(
            int fleetIdx,
            int routeSlot,
            PlayerFleet fleet,
            TradeRoute route,
            TradeRoutesPassBatch batch,
            Map<BodyRef, Long> hubCapacityCache,
            SemanticRandom random) {
        if (fleet.status().isTravelling()) {
            return;
        }
        BodyRef targetStop = route.currentTarget();
        if (!fleet.targetBody().equals(Optional.of(targetStop))) {
            batch.setFleet(fleetIdx, buildLaunchedTradeLeg(fleet, targetStop, random));
            return;
        }
        if (route.isHeadingToHub()) {
            long hubCap = hubCapacityCache.computeIfAbsent(targetStop, this::resolveTradeBodyCapacity);
            long unloadable =
                    TradeRouteTransfer.totalUnloadableTonnes(stores.oresOn(targetStop), fleet.cargo(), hubCap);
            if (unloadable > 0L) {
                dockAutomatedFleet(fleetIdx, routeSlot, fleet, targetStop, route, batch);
            } else {
                boolean carryingOre = TradeRouteTransfer.totalOreAboard(fleet.cargo()) > 0L;
                boolean nextArmed = route.hubFullAlertArmed();
                if (carryingOre && nextArmed) {
                    emitHubFullAlert(fleet.name(), targetStop);
                    nextArmed = false;
                }
                TradeRoute nextRoute =
                        route.withNextLeg(route.resumePickupIndex(), route.resumePickupIndex(), nextArmed);
                launchAutomatedRouteLeg(fleetIdx, routeSlot, fleet, fleet.cargo(), nextRoute, batch, random);
            }
            return;
        }
        long room = FleetEquipmentTables.availableCargoRoomTonnes(fleet);
        boolean stopHasOre = TradeRouteTransfer.hasPositiveOre(stores.oresOn(targetStop));
        if (room <= 0L) {
            int nextResume =
                    stopHasOre ? route.currentStopIndex() : route.nextPickupIndexAfter(route.currentStopIndex());
            TradeRoute nextRoute = route.withNextLeg(0, nextResume, route.hubFullAlertArmed());
            launchAutomatedRouteLeg(fleetIdx, routeSlot, fleet, fleet.cargo(), nextRoute, batch, random);
        } else if (stopHasOre) {
            dockAutomatedFleet(fleetIdx, routeSlot, fleet, targetStop, route, batch);
        } else {
            boolean hasCargo = TradeRouteTransfer.totalOreAboard(fleet.cargo()) > 0L;
            TradeRoute nextRoute = advanceAfterPickupStop(route, false, hasCargo, route.hubFullAlertArmed(), true);
            launchAutomatedRouteLeg(fleetIdx, routeSlot, fleet, fleet.cargo(), nextRoute, batch, random);
        }
    }

    private void advanceDockedTradeRoute(
            int fleetIdx,
            int routeSlot,
            PlayerFleet fleet,
            TradeRoute route,
            TradeRoutesPassBatch batch,
            Map<BodyRef, Long> hubCapacityCache,
            SemanticRandom random) {
        if (route.dwellHours() > 1) {
            batch.setRoute(routeSlot, route.withDecrementedDwell());
            return;
        }
        int idx = route.currentStopIndex();
        BodyRef stop = route.currentTarget();
        if (idx == 0) {
            long hubCap = hubCapacityCache.computeIfAbsent(stop, this::resolveTradeBodyCapacity);
            long initialRoom = FleetEquipmentTables.availableCargoRoomTonnes(fleet);
            UnloadOutcome outcome =
                    TradeRouteTransfer.unloadPartiallyToHub(stores.oresOn(stop), fleet.cargo(), hubCap, initialRoom);
            FleetCargo nextCargo = fleet.cargo();
            if (outcome.movedTonnes() > 0L) {
                stores.setOresOn(stop, outcome.updatedHubOres());
                nextCargo = outcome.updatedCargo();
            }
            boolean nextArmed = outcome.movedTonnes() > 0L || route.hubFullAlertArmed();
            if (outcome.movedTonnes() == 0L && TradeRouteTransfer.totalOreAboard(nextCargo) > 0L && nextArmed) {
                emitHubFullAlert(fleet.name(), stop);
                nextArmed = false;
            }
            TradeRoute nextRoute = route.withNextLeg(route.resumePickupIndex(), route.resumePickupIndex(), nextArmed);
            launchAutomatedRouteLeg(fleetIdx, routeSlot, fleet, nextCargo, nextRoute, batch, random);
            return;
        }

        long room = FleetEquipmentTables.availableCargoRoomTonnes(fleet);
        LoadOutcome outcome = TradeRouteTransfer.loadUniformly(stores.oresOn(stop), fleet.cargo(), room);
        FleetCargo nextCargo = fleet.cargo();
        if (outcome.movedTonnes() > 0L) {
            stores.setOresOn(stop, outcome.updatedBodyOres());
            nextCargo = outcome.updatedCargo();
        }
        boolean hasCargo = TradeRouteTransfer.totalOreAboard(nextCargo) > 0L;
        TradeRoute nextRoute = advanceAfterPickupStop(
                route,
                outcome.bodyHasRemainingOre(),
                hasCargo,
                route.hubFullAlertArmed(),
                outcome.remainingShipRoom() > 0L);
        launchAutomatedRouteLeg(fleetIdx, routeSlot, fleet, nextCargo, nextRoute, batch, random);
    }

    static TradeRoute advanceAfterPickupStop(
            TradeRoute route,
            boolean bodyStillHasOre,
            boolean fleetCarriesOre,
            boolean nextArmed,
            boolean shipHasRemainingRoom) {
        int idx = route.currentStopIndex();
        if (!shipHasRemainingRoom) {
            int nextResume = bodyStillHasOre ? idx : route.nextPickupIndexAfter(idx);
            return route.withNextLeg(0, nextResume, nextArmed);
        }
        if (idx == route.stops().size() - 1) {
            int nextTarget = (fleetCarriesOre || route.stops().size() == 2) ? 0 : 1;
            return route.withNextLeg(nextTarget, 1, nextArmed);
        }
        return route.withNextLeg(idx + 1, idx + 1, nextArmed);
    }

    private void dockAutomatedFleet(
            int fleetIdx,
            int routeSlot,
            PlayerFleet fleet,
            BodyRef body,
            TradeRoute route,
            TradeRoutesPassBatch batch) {
        if (reconnaissance != null) {
            reconnaissance.grantInfoCapped(body, 6, 6);
        }
        batch.setFleet(
                fleetIdx,
                new PlayerFleet(
                        fleet.name(),
                        fleet.kind(),
                        FleetStatus.DOCKED,
                        body,
                        0,
                        0,
                        0,
                        fleet.composition(),
                        fleet.cargo()));
        batch.setRoute(routeSlot, route.withStartedDocking());
    }

    private static void launchAutomatedRouteLeg(
            int fleetIdx,
            int routeSlot,
            PlayerFleet fleet,
            FleetCargo cargo,
            TradeRoute nextRoute,
            TradeRoutesPassBatch batch,
            SemanticRandom random) {
        batch.setFleet(fleetIdx, buildLaunchedTradeLeg(fleet, cargo, nextRoute.currentTarget(), random));
        batch.setRoute(routeSlot, nextRoute);
    }

    static PlayerFleet buildLaunchedTradeLeg(PlayerFleet fleet, BodyRef targetStop, SemanticRandom random) {
        return buildLaunchedTradeLeg(fleet, fleet.cargo(), targetStop, random);
    }

    private static PlayerFleet buildLaunchedTradeLeg(
            PlayerFleet fleet, FleetCargo cargo, BodyRef targetStop, SemanticRandom random) {
        boolean crossSystem = !fleet.targetSystem().equals(targetStop.system());
        if (crossSystem) {
            int leg1Work = 200 + random.nextWord(50);
            int leg2Work = 200 + random.nextWord(50);
            return new PlayerFleet(
                    fleet.name(),
                    fleet.kind(),
                    FleetStatus.APPROACHING_JUMP,
                    targetStop,
                    leg1Work,
                    1,
                    leg2Work,
                    fleet.composition(),
                    cargo);
        }
        BodyRef.Planet targetParent = targetStop.parentRef().orElseGet(() -> (BodyRef.Planet) targetStop);
        boolean sameParent = fleet.targetBody()
                .map(cur ->
                        cur.parentRef().orElseGet(() -> (BodyRef.Planet) cur).equals(targetParent))
                .orElse(false);
        int leg2Work = sameParent ? (80 + random.nextWord(20)) : (150 + random.nextWord(50));
        return new PlayerFleet(
                fleet.name(),
                fleet.kind(),
                FleetStatus.IN_TRANSIT,
                targetStop,
                0,
                0,
                leg2Work,
                fleet.composition(),
                cargo);
    }

    private int firstUnownedOrUntradableStopIndex(List<BodyRef> stops, Map<BodyRef, Boolean> tradableStopCache) {
        for (int i = 0; i < stops.size(); i++) {
            BodyRef stop = stops.get(i);
            Boolean cached = tradableStopCache.get(stop);
            boolean ok;
            if (cached != null) {
                ok = cached;
            } else {
                boolean owned = politics != null && politics.isOwnedByPlayer(stop);
                ColonyState col = colonies != null ? colonies.get(stop) : null;
                boolean tradable =
                        (col != null && col.founded()) || (bodyDroids != null && bodyDroids.getOrDefault(stop, 0) > 0);
                boolean nonGaseous =
                        !Surfaces.GASEOUS.equals(catalogue.bodyByRef(stop).surfaceProfile());
                ok = owned && tradable && nonGaseous;
                tradableStopCache.put(stop, ok);
            }
            if (!ok) {
                return i;
            }
        }
        return -1;
    }

    static int firstReachFailureStopIndex(
            PlayerFleet fleet, List<BodyRef> stops, PersonnelState personnel, DefinitionCatalogue catalogue) {
        int pilotExp = personnel != null ? personnel.experience(StaffRole.PILOT) : 0;
        if (pilotExp <= 0) {
            return 0;
        }
        int pilotGrade = personnel
                .appointment(StaffRole.PILOT)
                .map(id -> PersonnelCatalogue.candidate(id).grade())
                .orElse(0);
        return firstReachFailureStopIndex(fleet, stops, pilotExp, pilotGrade, catalogue);
    }

    private static int firstReachFailureStopIndex(
            PlayerFleet fleet, List<BodyRef> stops, int pilotExp, int pilotGrade, DefinitionCatalogue catalogue) {
        if (pilotExp <= 0 || !FleetEquipmentTables.hasFlightCapableShip(fleet)) {
            return 0;
        }
        boolean hasGalleon = fleet.composition().slot(0, 3).count() > 0;
        SystemId curSys = fleet.targetSystem();
        SystemId hubSys = stops.getFirst().system();
        int curOrd = -1;
        int hubOrd = -1;
        for (int i = 0; i < stops.size(); i++) {
            BodyRef stop = stops.get(i);
            SystemId stopSys = stop.system();
            boolean needCurrentJump = !curSys.equals(stopSys);
            boolean needLoopJump = !hubSys.equals(stopSys);
            if (!needCurrentJump && !needLoopJump) {
                continue;
            }
            if (!hasGalleon) {
                return i;
            }
            int stopOrd = CampaignState.systemOrdinal(catalogue, stopSys);
            if (needCurrentJump) {
                if (curOrd < 0) {
                    curOrd = CampaignState.systemOrdinal(catalogue, curSys);
                }
                if (!pilotCanBridgeSystems(pilotGrade, curOrd, stopOrd)) {
                    return i;
                }
            }
            if (needLoopJump) {
                if (hubOrd < 0) {
                    hubOrd = CampaignState.systemOrdinal(catalogue, hubSys);
                }
                if (!pilotCanBridgeSystems(pilotGrade, hubOrd, stopOrd)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static boolean pilotCanBridgeSystems(int pilotGrade, int originOrd, int targetOrd) {
        return pilotGrade == 3 || (pilotGrade == 2 && originOrd < 4 && targetOrd < 4);
    }

    private long resolveTradeBodyCapacity(BodyRef body) {
        ColonyState col = colonies != null ? colonies.get(body) : null;
        boolean founded = col != null && col.founded();
        boolean pendingFounding = col != null && col.foundingPending();
        int droids = bodyDroids != null ? bodyDroids.getOrDefault(body, 0) : 0;
        return BodyCapacityResolver.resolveCapacityTonnes(
                body, forces, true, founded, pendingFounding, droids, stationExpansionEnabled);
    }

    void appendTradeRouteEndedLog(String fleetName, BodyRef stop, LocalisedText reason) {
        LocalisedText localised =
                LocalisedText.of(TextKey.ROUTE_CANCELLED, Map.of("fleet", fleetName, "reason", reason));
        appendMessageLog(new MessageLogEntry(
                date.year(),
                date.month(),
                date.day(),
                date.hour(),
                "TRADE_ROUTE_ENDED",
                stop.taggedKey(),
                fleetName,
                localised,
                0));
    }

    private void emitHubFullAlert(String fleetName, BodyRef hub) {
        LocalisedText localised = LocalisedText.of(
                TextKey.ROUTE_HUB_FULL_LOG, Map.of("fleet", fleetName, "body", resolveBodyDisplayName(hub)));
        appendMessageLog(new MessageLogEntry(
                date.year(),
                date.month(),
                date.day(),
                date.hour(),
                "TRADE_ROUTE_HUB_FULL",
                hub.taggedKey(),
                fleetName,
                localised,
                0));
    }

    private final class StoryClockHost implements StoryClockController.Host {
        @Override
        public GameDate date() {
            return date;
        }

        @Override
        public PersonnelState personnel() {
            return personnel;
        }

        @Override
        public TechnologyIdeas technology() {
            return technology;
        }

        @Override
        public Politics politics() {
            return politics;
        }

        @Override
        public void updatePolitics(Politics updated) {
            politics = updated;
        }

        @Override
        public Forces forces() {
            return forces;
        }

        @Override
        public void updateForces(Forces updated) {
            forces = updated;
        }

        @Override
        public Map<SystemId, SystemKnowledge> systemKnowledge() {
            return systemKnowledge;
        }

        @Override
        public boolean hasPoweredAntaresObservatory() {
            return HourSequence.this.hasPoweredAntaresObservatory();
        }

        @Override
        public void setStoryGrade(int grade) {
            storyGrade = grade;
        }

        @Override
        public void appendMessageLog(MessageLogEntry entry) {
            HourSequence.this.appendMessageLog(entry);
        }

        @Override
        public void emitSatelliteTheftNotice(LocalisedText detail) {
            pending = new SatelliteTheftNotification(noticeIds.allocate(), detail);
        }

        @Override
        public void emitStoryLineNotice(int lineNumber, String subjectId) {
            pending = new StoryMessageLineNotification(noticeIds.allocate(), lineNumber, subjectId);
        }

        @Override
        public void enqueueScreenTransition(PendingScreenTransition transition) {
            HourSequence.this.enqueueScreenTransition(transition);
        }

        @Override
        public void markLoanReturnPostAck() {
            pendingLoanReturnPostAck = true;
        }

        @Override
        public void markMeeting2PostAck() {
            pendingMeeting2PostAck = true;
        }

        @Override
        public void markSosPostAck(boolean translated) {
            pendingSosPostAck = true;
            pendingSosTranslated = translated;
        }

        @Override
        public void markFallPostAck() {
            pendingFallPostAck = true;
        }

        @Override
        public void markDeviceRevealPostAck() {
            pendingDeviceRevealPostAck = true;
        }

        @Override
        public void markKallTurnPostAck() {
            pendingKallTurnPostAck = true;
        }

        @Override
        public void markAntaresWarnPostAck() {
            pendingAntaresWarnPostAck = true;
        }

        @Override
        public void markAntaresDestroyPostAck() {
            pendingAntaresDestroyPostAck = true;
        }

        @Override
        public void eliminateFaction(FactionId factionId) {
            HourSequence.this.eliminateFaction(factionId);
        }

        @Override
        public void purgeJaanosianAndOccupyJade(boolean morgrulAttack2Done, SemanticRandom random) {
            annihilation.purgeJaanosianAndOccupyJade(morgrulAttack2Done, annihilationHost, random);
        }
    }

    private final class AnnihilationHost implements SystemAnnihilationService.Host {
        @Override
        public DefinitionCatalogue catalogue() {
            return catalogue;
        }

        @Override
        public Politics politics() {
            return politics;
        }

        @Override
        public void updatePolitics(Politics updated) {
            politics = updated;
        }

        @Override
        public Forces forces() {
            return forces;
        }

        @Override
        public void updateForces(Forces updated) {
            forces = updated;
        }

        @Override
        public Stores stores() {
            return stores;
        }

        @Override
        public FacilityManager facilities() {
            return facilities;
        }

        @Override
        public Map<BodyRef, ColonyState> colonies() {
            return colonies;
        }

        @Override
        public ReconnaissanceState reconnaissance() {
            return reconnaissance;
        }

        @Override
        public Map<BodyRef, Integer> bodyDroids() {
            return bodyDroids;
        }

        @Override
        public Map<BodyRef, Integer> bodySolarSats() {
            return bodySolarSats;
        }

        @Override
        public Map<BodyRef, Integer> bodySpyShips() {
            return bodySpyShips;
        }

        @Override
        public int totalSolarSats(BodyRef body) {
            return HourSequence.this.totalSolarSats(body);
        }

        @Override
        public String resolveBodyDisplayName(BodyRef body) {
            return HourSequence.this.resolveBodyDisplayName(body);
        }

        @Override
        public void appendTradeRouteEndedLog(String fleetName, BodyRef stop, LocalisedText reason) {
            HourSequence.this.appendTradeRouteEndedLog(fleetName, stop, reason);
        }
    }

    private static final class TradeRoutesPassBatch {
        private final List<OrderedEntityRegistry.Entry<PlayerFleet>> originalFleets;
        private final List<TradeRoute> originalRoutes;
        private ArrayList<OrderedEntityRegistry.Entry<PlayerFleet>> workingFleets;
        private TradeRoute[] workingRoutes;
        private boolean fleetsChanged;
        private boolean routesChanged;

        private TradeRoutesPassBatch(
                List<OrderedEntityRegistry.Entry<PlayerFleet>> originalFleets, List<TradeRoute> originalRoutes) {
            this.originalFleets = originalFleets;
            this.originalRoutes = originalRoutes;
        }

        private void setFleet(int fleetIndex, PlayerFleet updatedFleet) {
            if (workingFleets == null) {
                workingFleets = new ArrayList<>(originalFleets);
            }
            OrderedEntityRegistry.Entry<PlayerFleet> existing = workingFleets.get(fleetIndex);
            workingFleets.set(fleetIndex, new OrderedEntityRegistry.Entry<>(existing.id(), updatedFleet));
            fleetsChanged = true;
        }

        private void setRoute(int routeSlot, TradeRoute updatedRoute) {
            ensureWorkingRoutes();
            workingRoutes[routeSlot] = Objects.requireNonNull(updatedRoute, "updatedRoute");
            routesChanged = true;
        }

        private void removeRoute(int routeSlot) {
            ensureWorkingRoutes();
            workingRoutes[routeSlot] = null;
            routesChanged = true;
        }

        private void ensureWorkingRoutes() {
            if (workingRoutes == null) {
                workingRoutes = originalRoutes.toArray(TradeRoute[]::new);
            }
        }

        private Forces commitIfChanged(Forces base) {
            if (!fleetsChanged && !routesChanged) {
                return base;
            }
            List<OrderedEntityRegistry.Entry<PlayerFleet>> nextFleets = fleetsChanged ? workingFleets : originalFleets;
            List<TradeRoute> nextRoutes;
            if (!routesChanged) {
                nextRoutes = originalRoutes;
            } else {
                var compacted = new ArrayList<TradeRoute>(workingRoutes.length);
                for (TradeRoute route : workingRoutes) {
                    if (route != null) {
                        compacted.add(route);
                    }
                }
                nextRoutes = compacted;
            }
            return base.withPlayerFleetsAndTradeRoutes(nextFleets, nextRoutes);
        }
    }
}
