package org.openreunion.session.workflow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.openreunion.colonies.ColonyCivilSimulator;
import org.openreunion.colonies.ColonyState;
import org.openreunion.colonies.ReconnaissanceState;
import org.openreunion.colonies.ReconnaissanceState.BodyReconRecord;
import org.openreunion.colonies.ReconnaissanceState.DateSamples;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.RecipeId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
import org.openreunion.definitions.StandardCampaignKeys.Facilities;
import org.openreunion.definitions.StandardCampaignKeys.Factions;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.definitions.StandardCampaignKeys.Items;
import org.openreunion.definitions.StandardCampaignKeys.Surfaces;
import org.openreunion.definitions.StandardCampaignKeys.Systems;
import org.openreunion.definitions.manufacturing.ManufacturingRecipe;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.Continuation;
import org.openreunion.diplomacy.AlienTalkTable.OpenMenu;
import org.openreunion.diplomacy.AlienTalkTable.ReturnToCommandRoom;
import org.openreunion.diplomacy.AlienTalkTable.Transition;
import org.openreunion.diplomacy.catalogue.AlienTalkCatalogue;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.ColonyStarterCatalogue;
import org.openreunion.facilities.DemolitionResult;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.facilities.FacilityPlacementContext;
import org.openreunion.facilities.PlacementOutcome;
import org.openreunion.facilities.PlacementResult;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.BodyCapacityResolver;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.FleetEquipmentTables;
import org.openreunion.forces.FleetEquipmentTables.CargoItemSlotSpec;
import org.openreunion.forces.FleetEquipmentTables.EquipmentSlotSpec;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.forces.TradeRouteTransfer;
import org.openreunion.forces.ground.GroundAssignmentDraft;
import org.openreunion.forces.ground.GroundBattleBooker;
import org.openreunion.forces.ground.GroundBattleResult;
import org.openreunion.forces.ground.GroundCombatSimulator;
import org.openreunion.forces.ground.GroundCombatSimulator.OrderOutcome;
import org.openreunion.forces.ground.GroundEncounterCollector;
import org.openreunion.forces.ground.GroundEncounterRoster;
import org.openreunion.forces.space.SpaceBattleBooker;
import org.openreunion.forces.space.SpaceBattleResult;
import org.openreunion.forces.space.SpaceCombatSimulator;
import org.openreunion.forces.space.SpaceEncounterCollector;
import org.openreunion.forces.space.SpaceEncounterRoster;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.manufacturing.ManufacturingState;
import org.openreunion.manufacturing.ManufacturingState.EditorOutcome;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.AdmittedMember;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.asset.SurfaceMapAsset;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.OreKind;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.ReconDetail;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.personnel.CandidateProfile;
import org.openreunion.personnel.CourseStartResult;
import org.openreunion.personnel.HireResult;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.personnel.QuoteResult;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonisationEditorView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.spacelocal.PendingLocalOffer;
import org.openreunion.spacelocal.SpaceLocalChoiceResult;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.Stores;
import org.openreunion.technology.ResearchManager;
import org.openreunion.technology.ResearchManager.ToggleOutcome;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.treasury.Treasury;

/**
 * Lock-confined mutable runtime state of an active campaign.
 *
 * <p>Every read and mutation requires the owning {@link SessionLock} to be held by the calling thread.
 */
final class CampaignState {
    private static final String NOTICE_PREFIX = "notice#";
    private static final String FACILITY_PREFIX = "facility#";
    private static final int ROLLING_MIDNIGHT_INTERVAL = 7;
    // Bundled facilities.json has no surface solar-plant; retained for custom/synthetic catalogues defining one.
    static final FacilityTypeId SOLAR_PLANT_FACILITY = new FacilityTypeId(Items.SOLAR_PLANT.value());
    private static final UnitClass[] UNIT_CLASSES = UnitClass.values();

    private final SessionLock lock;
    private final DefinitionCatalogue catalogue;
    private final UUID campaignId;
    private final HeroId hero;
    private final ImprovementSelections frozenImprovements;
    private final SemanticRandom random;
    private final int sampledDeadline;
    private final int productionRate;
    private int storyGrade;

    private final TechnologyIdeas technology;
    private final ResearchManager researchManager;
    private final ManufacturingState manufacturing;
    private final ReconnaissanceState reconnaissance;
    private final HourSequence hourSequence;

    // Live mutable economy, civil, local, and strategic owners.
    private final Treasury treasury;
    private final Stores stores;
    private final PersonnelState personnel;
    private final FacilityManager facilityManager;
    private final LinkedHashMap<BodyRef, ColonyState> colonies;
    private final SpaceLocalState spaceLocal;
    private final LinkedHashMap<BodyRef, String> universeNames;
    private final LinkedHashMap<SystemId, SystemKnowledge> systemKnowledge;
    private final LinkedHashMap<BodyRef.Planet, PlanetKnowledge> planetKnowledge;
    private final List<BodyKnowledge> bodyKnowledge;
    private final LinkedHashMap<BodyRef, Integer> bodyDroids;
    private final LinkedHashMap<BodyRef, Integer> bodySpyShips;
    private final LinkedHashMap<BodyRef, Integer> bodySolarSats;
    private final StrategicState baselineStrategic;
    private final Set<String> baselineItemKeys;

    private BodyRef selectedBody;
    private Optional<GameDate> lastDiscoveryDate;
    private Forces currentForces;
    private Politics currentPolitics;
    private FleetListMode activeFleetListMode;
    private String selectedMobileFleetId;
    private String selectedPlanetForceId;
    private boolean newFleetEditorOpen;
    private String newFleetEditorName = PlayerFleet.DEFAULT_NEW_GROUP_NAME;
    private FleetKind newFleetEditorKind = FleetKind.ARMY;
    private boolean destinationPickerOpen;
    private String destinationPickerFleetId = "";
    private NavigationScreen destinationPickerReturnScreen = NavigationScreen.FLEET_CONTROL;
    private DestinationPickerMode destinationPickerMode = DestinationPickerMode.MANUAL;
    private boolean groupRenameActive;
    private boolean colonisationEditorOpen;
    private BodyRef colonisationEditorBody;
    private final boolean[] colonisationSlots = new boolean[ColonyStarterCatalogue.SLOT_COUNT];
    private long colonisationTotalCost;
    private boolean testUnsafeFoundingContext;

    private boolean workingDeveloper;
    private boolean testFaultAfterPaidDebit;
    private boolean testFaultAfterAlienTalkAnswer;
    private int elapsedHours;
    private int lastCommandElapsedHours;
    private boolean owedHourPending;
    private Phase lastInputPhase = Phase.WAITING;
    private CampaignSnapshot rollingCandidate;
    private long rollingCandidateId;
    private long rollingCandidateWrittenId;
    private int midnightsSinceLastRollingWrite;
    private NavigationScreen activeScreenRef = NavigationScreen.COMMAND_ROOM;
    private LiveInteraction liveInteraction = new LiveInteraction.None();
    private String selectedStarMapSystemId = Systems.AMNESTY.value();
    private int activeAlienScene;
    private int commandRoomHologramCue;
    private int commandRoomHologramVecOrdinal = 9;
    private MainComputerMode mainComputerMode = MainComputerMode.OWNED;
    private ActiveSpaceBattle activeSpaceBattle;
    private SettledSpaceResult activeSpaceResult;
    private boolean testFaultAfterSpaceCasualtyBooking;
    private long nextSpaceBattleId = 1L;
    private long nextSpaceResultId = 1L;
    private ActiveGroundAssignment activeGroundAssignment;
    private ActiveGroundBattle activeGroundBattle;
    private SettledGroundResult activeGroundResult;
    private boolean testFaultAfterGroundCasualtyBooking;
    private long nextGroundBattleId = 1L;
    private long nextGroundResultId = 1L;

    private record ActiveSpaceBattle(PendingSpaceEncounter encounter, long battleId, SpaceCombatSimulator simulator) {}

    private record SettledSpaceResult(
            PendingSpaceEncounter encounter, SpaceBattleResult result, boolean groundHandoff) {}

    private record ActiveGroundAssignment(
            PendingGroundEncounter encounter, long battleId, GroundAssignmentDraft draft) {}

    private record ActiveGroundBattle(
            PendingGroundEncounter encounter, long battleId, GroundCombatSimulator simulator) {}

    private record SettledGroundResult(PendingGroundEncounter encounter, GroundBattleResult result) {}

    CampaignState(SessionLock lock, InitialisedCampaign initialised, DefinitionCatalogue catalogue) {
        this.lock = Objects.requireNonNull(lock, "lock");
        Objects.requireNonNull(initialised, "initialised");
        this.catalogue = Objects.requireNonNull(catalogue, "catalogue");
        this.campaignId = initialised.campaignId();
        this.hero = initialised.hero();
        this.frozenImprovements = initialised.frozenImprovements();
        this.random = initialised.random();
        this.sampledDeadline = initialised.sampledDeadline();
        this.productionRate = initialised.productionRate();
        this.storyGrade = initialised.storyGrade();
        this.technology = initialised.technology();

        StrategicState st = initialised.strategic();
        OpeningRecords records = st.records();
        RetainedEconomyState eco = st.economy();
        this.baselineStrategic = st;
        this.baselineItemKeys = Set.copyOf(records.items().keySet());

        this.treasury = new Treasury(initialised.credits(), eco.treasuryCarry());
        this.stores = eco.toStores(initialised.homeOres(), records.items());
        this.personnel = eco.toPersonnelState(records.candidateMemory());
        this.facilityManager = FacilityManager.restore(
                initialised.facilities().lastIssuedSequence(),
                initialised.facilities().orderedEntries(),
                RetainedEconomyState.toRetainedConstructionPower(records.retainedConstructionPower()),
                eco.starterTasks());
        this.colonies = new LinkedHashMap<>(eco.toColonyStates(records.colonies()));
        this.spaceLocal = eco.toSpaceLocalState(records.localAvailability());
        this.bodyDroids = new LinkedHashMap<>(RetainedEconomyState.toBodyDroids(records.deployments()));
        this.bodySpyShips = new LinkedHashMap<>(RetainedEconomyState.toBodySpyShips(records.deployments()));
        this.bodySolarSats = new LinkedHashMap<>(RetainedEconomyState.toBodySolarSats(records.deployments()));
        this.selectedBody = eco.selectedBody();
        this.lastDiscoveryDate = eco.lastDiscoveryDate();
        this.currentForces = st.forces();
        this.currentPolitics = st.politics();
        this.activeFleetListMode = eco.activeFleetListMode();
        this.selectedMobileFleetId = eco.selectedMobileFleetId();
        this.selectedPlanetForceId = eco.selectedPlanetForceId();
        reconcileFleetSelections();

        UniverseKnowledge uk = initialised.universe();
        this.universeNames = new LinkedHashMap<>(uk.names());
        this.systemKnowledge = new LinkedHashMap<>(uk.systems());
        this.planetKnowledge = new LinkedHashMap<>(uk.planets());
        this.bodyKnowledge = new ArrayList<>(uk.bodies());

        this.researchManager = createResearchManager(technology, records, eco);
        this.manufacturing = createManufacturingState(catalogue, productionRate, records);
        this.reconnaissance = createReconnaissanceState(catalogue, uk, records, eco);

        this.hourSequence = buildHourSequence(initialised.initialDate(), initialised.initialCounter(), 0L, eco);
    }

    private CampaignState(
            SessionLock lock, CampaignSnapshot snapshot, DefinitionCatalogue catalogue, SemanticRandom freshRandom) {
        this.lock = Objects.requireNonNull(lock, "lock");
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(freshRandom, "freshRandom");
        this.catalogue = Objects.requireNonNull(catalogue, "catalogue");
        this.campaignId = UUID.fromString(snapshot.campaignId());
        this.hero = HeroId.fromId(snapshot.heroId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown heroId: " + snapshot.heroId()));
        this.frozenImprovements = snapshot.improvements();
        this.random = freshRandom;
        this.sampledDeadline = snapshot.sampledDeadline();
        this.productionRate = snapshot.productionRate();
        this.storyGrade = snapshot.storyGrade();
        this.elapsedHours = snapshot.elapsedHours();

        var facilityEntries = new ArrayList<OrderedEntityRegistry.Entry<FacilityInstallation>>(
                snapshot.facilities().size());
        for (FacilityEntry entry : snapshot.facilities()) {
            facilityEntries.add(new OrderedEntityRegistry.Entry<>(
                    EntityId.of(EntityKind.FACILITY, entry.sequence()), entry.installation()));
        }

        var order = new ArrayList<InventionId>(snapshot.inventions().size());
        var knowledgeMap = new LinkedHashMap<InventionId, ResearchKnowledge>(
                snapshot.inventions().size());
        var ideaHoursMap =
                new LinkedHashMap<InventionId, Integer>(snapshot.inventions().size());
        for (InventionEntry inv : snapshot.inventions()) {
            order.add(inv.id());
            knowledgeMap.put(inv.id(), inv.knowledge());
            ideaHoursMap.put(inv.id(), inv.ideaHours());
        }
        this.technology = TechnologyIdeas.restore(order, knowledgeMap, ideaHoursMap);

        StrategicState st = snapshot.strategic();
        OpeningRecords records = st.records();
        RetainedEconomyState eco = st.economy();
        this.baselineStrategic = st;
        this.baselineItemKeys = Set.copyOf(records.items().keySet());

        this.treasury = new Treasury(snapshot.credits(), eco.treasuryCarry());
        this.stores = eco.toStores(snapshot.homeOres(), records.items());
        this.personnel = eco.toPersonnelState(records.candidateMemory());
        this.facilityManager = FacilityManager.restore(
                snapshot.facilityAllocatorLastSequence(),
                facilityEntries,
                RetainedEconomyState.toRetainedConstructionPower(records.retainedConstructionPower()),
                eco.starterTasks());
        this.colonies = new LinkedHashMap<>(eco.toColonyStates(records.colonies()));
        this.spaceLocal = eco.toSpaceLocalState(records.localAvailability());
        this.bodyDroids = new LinkedHashMap<>(RetainedEconomyState.toBodyDroids(records.deployments()));
        this.bodySpyShips = new LinkedHashMap<>(RetainedEconomyState.toBodySpyShips(records.deployments()));
        this.bodySolarSats = new LinkedHashMap<>(RetainedEconomyState.toBodySolarSats(records.deployments()));
        this.selectedBody = eco.selectedBody();
        this.lastDiscoveryDate = eco.lastDiscoveryDate();
        this.currentForces = st.forces();
        this.currentPolitics = st.politics();
        this.activeFleetListMode = eco.activeFleetListMode();
        this.selectedMobileFleetId = eco.selectedMobileFleetId();
        this.selectedPlanetForceId = eco.selectedPlanetForceId();
        reconcileFleetSelections();

        UniverseKnowledge uk = snapshot.universe();
        this.universeNames = new LinkedHashMap<>(uk.names());
        this.systemKnowledge = new LinkedHashMap<>(uk.systems());
        this.planetKnowledge = new LinkedHashMap<>(uk.planets());
        this.bodyKnowledge = new ArrayList<>(uk.bodies());

        this.researchManager = createResearchManager(technology, records, eco);
        this.manufacturing = createManufacturingState(catalogue, productionRate, records);
        this.reconnaissance = createReconnaissanceState(catalogue, uk, records, eco);

        this.hourSequence = buildHourSequence(
                snapshot.date(), snapshot.opportunityCounter(), snapshot.noticeAllocatorLastSequence(), eco);
        this.owedHourPending = snapshot.continuation() == ContinuationKind.HOUR_READY;
        this.lastInputPhase = snapshot.admittedPhase();
        this.rollingCandidate = snapshot;
        this.rollingCandidateId = 1L;
        this.rollingCandidateWrittenId = 0L;
        this.midnightsSinceLastRollingWrite = 0;
        this.liveInteraction = switch (eco.interaction()) {
            case SettledInteraction.None _ -> new LiveInteraction.None();
            case SettledInteraction.AlienTalk savedTalk ->
                new LiveInteraction.AlienTalk(AlienTalkInteraction.restore(savedTalk));
            case SettledInteraction.Advisor advisor -> new LiveInteraction.Advisor(advisor);
            case SettledInteraction.SpaceLocal _ -> new LiveInteraction.None();
        };
        this.selectedStarMapSystemId = eco.selectedStarMapSystemId();
        this.activeAlienScene = 0;
    }

    private static ResearchManager createResearchManager(
            TechnologyIdeas technology, OpeningRecords records, RetainedEconomyState eco) {
        var workMap = new LinkedHashMap<InventionId, Integer>(
                technology.inventionOrder().size());
        for (InventionId id : technology.inventionOrder()) {
            Integer retained = records.researchWork().get(id.value());
            if (retained != null) {
                workMap.put(id, retained);
            } else {
                workMap.put(id, technology.knowledge(id) == ResearchKnowledge.DONE ? 0 : ResearchManager.INITIAL_WORK);
            }
        }
        if (eco.activeResearchId().isEmpty()) {
            return ResearchManager.restore(technology, workMap);
        }
        return ResearchManager.restoreActive(technology, workMap, new InventionId(eco.activeResearchId()));
    }

    private static ManufacturingState createManufacturingState(
            DefinitionCatalogue catalogue, int productionRate, OpeningRecords records) {
        var queueMap = new LinkedHashMap<RecipeId, Integer>(catalogue.recipes().size());
        var pieceMap = new LinkedHashMap<RecipeId, Integer>(catalogue.recipes().size());
        for (ManufacturingRecipe r : catalogue.recipes()) {
            String key = r.id().value();
            queueMap.put(r.id(), records.queue().getOrDefault(key, 0));
            pieceMap.put(r.id(), records.pieceWork().getOrDefault(key, 0));
        }
        return ManufacturingState.restore(catalogue, productionRate, queueMap, pieceMap);
    }

    private static ReconnaissanceState createReconnaissanceState(
            DefinitionCatalogue catalogue, UniverseKnowledge uk, OpeningRecords records, RetainedEconomyState eco) {
        var satMap = RetainedEconomyState.toBodySatellites(records.deployments());
        var detailMap =
                new LinkedHashMap<BodyRef, ReconDetail>(eco.reconDetails().size());
        for (ReconDetail rd : eco.reconDetails()) {
            detailMap.put(rd.body(), rd);
        }
        var bodyKnowledgeMap =
                new LinkedHashMap<BodyRef, BodyKnowledge>(uk.bodies().size());
        for (BodyKnowledge bk : uk.bodies()) {
            bodyKnowledgeMap.put(bk.body(), bk);
        }
        var seeds =
                new LinkedHashMap<BodyRef, BodyReconRecord>(catalogue.bodies().size());
        for (var bodyDef : catalogue.bodies()) {
            BodyRef ref = bodyDef.location();
            BodyKnowledge bk = bodyKnowledgeMap.get(ref);
            boolean surveyed = bk != null && bk.surveyed();
            int infoLevel = bk != null ? bk.infoLevel() : 0;
            boolean miningReady = bk != null && bk.miningReady();
            SatelliteState sat = satMap.getOrDefault(ref, SatelliteState.NONE);
            ReconDetail detail = detailMap.get(ref);
            int rem = detail != null ? detail.infoRemainder() : 0;
            DateSamples samples = detail != null ? detail.dateSamples() : new DateSamples.Empty();
            seeds.put(ref, new BodyReconRecord(ref, surveyed, infoLevel, miningReady, rem, sat, samples));
        }
        return ReconnaissanceState.initialise(catalogue, seeds);
    }

    private HourSequence buildHourSequence(
            GameDate date, int counter, long noticeAllocatorLastSequence, RetainedEconomyState eco) {
        var builder = HourSequence.builder(date, counter, technology, catalogue)
                .noticeAllocatorLastSequence(noticeAllocatorLastSequence)
                .treasury(treasury)
                .stores(stores)
                .personnel(personnel)
                .facilities(facilityManager)
                .forces(currentForces)
                .politics(currentPolitics)
                .colonies(colonies)
                .spaceLocal(spaceLocal)
                .systemKnowledge(systemKnowledge)
                .planetKnowledge(planetKnowledge)
                .bodyDroids(bodyDroids)
                .stationExpansionEnabled(frozenImprovements.isEnabled(Improvement.STATION_EXPANSION))
                .storageAlertsEnabled(frozenImprovements.isEnabled(Improvement.STORAGE_ALERTS))
                .extendedBuildingsEnabled(frozenImprovements.isEnabled(Improvement.EXTENDED_BUILDINGS))
                .tradeRoutesEnabled(frozenImprovements.isEnabled(Improvement.TRADE_ROUTES))
                .bodyNameLookup(this::resolveBodyDisplayName)
                .researchManager(researchManager)
                .manufacturing(manufacturing)
                .reconnaissance(reconnaissance)
                .satelliteTheft(eco.satelliteTheftDone(), eco.satelliteTheftTimer())
                .restoredMessages(eco.messages())
                .storyClocks(eco.storyClocks())
                .bodySpyShips(bodySpyShips)
                .bodySolarSats(bodySolarSats);
        lastDiscoveryDate.ifPresent(builder::lastDiscoveryDate);
        var seq = builder.build();
        seq.setStoryGrade(storyGrade);
        return seq;
    }

    private String resolveBodyDisplayName(String bodyId) {
        try {
            BodyRef ref = BodyRef.parseTaggedKey(bodyId);
            String name = universeNames.get(ref);
            return (name != null && !name.isBlank()) ? name : bodyId;
        } catch (IllegalArgumentException _) {
            return bodyId;
        }
    }

    static CampaignState restore(
            SessionLock lock, CampaignSnapshot snapshot, DefinitionCatalogue catalogue, SemanticRandom freshRandom) {
        return new CampaignState(lock, snapshot, catalogue, freshRandom);
    }

    void initialiseRollingCandidate(long revision, DefinitionCatalogue catalogue, NavigationScreen activeScreen) {
        lock.requireHeld();
        this.activeScreenRef = activeScreen;
        this.rollingCandidate = toSnapshot(
                revision,
                catalogue,
                activeScreen,
                owedHourPending ? ContinuationKind.HOUR_READY : ContinuationKind.AWAITING_INPUT,
                lastInputPhase,
                savedClockContext(activeScreen));
        this.rollingCandidateId++;
        this.midnightsSinceLastRollingWrite = 0;
    }

    Context savedClockContext(NavigationScreen screen) {
        lock.requireHeld();
        if (screen == NavigationScreen.CAMPAIGN_DISK
                || screen == NavigationScreen.ALIEN_TALK
                || (screen == NavigationScreen.PERSONNEL && hasActiveAdvisorDialogue())
                || (screen == NavigationScreen.SPACE_LOCAL && (hasUnrepliedLocalDialogue() || hasLockedLocalReply()))) {
            return Context.DISK;
        }
        return Context.RUNNING;
    }

    void enableWorkingDeveloperForTesting() {
        lock.requireHeld();
        this.workingDeveloper = true;
    }

    ImprovementSelections frozenImprovements() {
        lock.requireHeld();
        return frozenImprovements;
    }

    boolean hasPendingNotice() {
        lock.requireHeld();
        return hourSequence.hasPendingNotification();
    }

    boolean owedHourPending() {
        lock.requireHeld();
        return owedHourPending;
    }

    Phase lastInputPhase() {
        lock.requireHeld();
        return lastInputPhase;
    }

    boolean boostClock(ClockGesture gesture) {
        lock.requireHeld();
        lastCommandElapsedHours = 0;
        return hourSequence.boostClock(gesture);
    }

    int advanceOpportunity(
            Phase phase,
            Context context,
            DefinitionCatalogue catalogue,
            long currentRevision,
            NavigationScreen activeScreen,
            SaveStorage saveStorage) {
        return advanceOpportunity(phase, context, catalogue, currentRevision, activeScreen, saveStorage, null, false);
    }

    int advanceOpportunity(
            Phase phase,
            Context context,
            DefinitionCatalogue catalogue,
            long currentRevision,
            NavigationScreen activeScreen,
            SaveStorage saveStorage,
            AdmittedMediaSet admittedMedia,
            boolean syntheticTest) {
        lock.requireHeld();
        if (owedHourPending) {
            if (context != Context.RUNNING) {
                lastCommandElapsedHours = 0;
                return 0;
            }
            syncWatchedSurfaceContext(activeScreen, admittedMedia, syntheticTest);
            owedHourPending = false;
            return startAdmittedHour(saveStorage);
        }
        lastInputPhase = phase;
        if (!hourSequence.admitOpportunity(phase, context)) {
            lastCommandElapsedHours = 0;
            return 0;
        }
        syncWatchedSurfaceContext(activeScreen, admittedMedia, syntheticTest);
        if (isSavableSnapshotScreen(activeScreen)
                && (context == Context.RUNNING || activeScreen == NavigationScreen.CAMPAIGN_DISK)
                && !hasOpenManufacturingEditor()
                && !hasOpenColonisationEditor()
                && !hasGroupRenameActive()
                && context == savedClockContext(activeScreen)) {
            rollingCandidateId++;
            rollingCandidate =
                    toSnapshot(currentRevision, catalogue, activeScreen, ContinuationKind.HOUR_READY, phase, context);
        } else {
            rollingCandidate = null;
        }
        return startAdmittedHour(saveStorage);
    }

    private static boolean isSavableSnapshotScreen(NavigationScreen screen) {
        return switch (screen) {
            case COMMAND_ROOM,
                    COLONY_SURFACE,
                    COLONY_INFO,
                    PERSONNEL,
                    SPACE_LOCAL,
                    RESEARCH,
                    INFO_BUY,
                    STAR_MAP,
                    FLEET_CONTROL,
                    CARGO_MANIFEST,
                    GROUP_COMPOSITION,
                    TRADE_ROUTE_INSPECTOR,
                    SHIP_INFO,
                    MESSAGES_LOG,
                    CAMPAIGN_DISK,
                    MAIN_COMPUTER,
                    ALIEN_TALK -> true;
            case MEDIA_BOOTSTRAP,
                    ENTRY_MENU,
                    NEW_GAME_SETUP,
                    HERO_SELECTION,
                    ENTRY_DISK,
                    COLONISATION,
                    DESTINATION_PICKER,
                    NEW_FLEET_GROUP,
                    SPACE_COMBAT,
                    SPACE_COMBAT_RESULT,
                    GROUND_ASSIGNMENT,
                    GROUND_COMBAT,
                    GROUND_COMBAT_RESULT,
                    DEFEAT_ENDING,
                    VICTORY_ENDING,
                    ALIEN_SCENE,
                    EXITED -> false;
        };
    }

    private void syncWatchedSurfaceContext(
            NavigationScreen screen, AdmittedMediaSet admittedMedia, boolean syntheticTest) {
        if (screen == NavigationScreen.COLONY_SURFACE && selectedBody != null) {
            SurfaceTerrain terrain = resolveSurfaceTerrain(selectedBody, admittedMedia, syntheticTest);
            hourSequence.setWatchedSurfaceContext(selectedBody, Optional.of(terrain));
        } else {
            hourSequence.setWatchedSurfaceContext(null, Optional.empty());
        }
    }

    private int startAdmittedHour(SaveStorage saveStorage) {
        boolean devWorking = workingDeveloper
                || (personnel.appointment(StaffRole.DEVELOPER).isPresent()
                        && personnel.isAvailable(StaffRole.DEVELOPER)
                        && personnel.experience(StaffRole.DEVELOPER) > 0
                        && personnel.scientistLoanTimer() == 0);
        int advanced = hourSequence.startAdmittedHour(devWorking, random);
        syncFromDispatcher();
        elapsedHours += advanced;
        lastCommandElapsedHours = advanced;
        if (advanced > 0 && !isTerminal() && !hasPendingNotice()) {
            maybeTriggerMidnightRollingSave(saveStorage);
            captureCommandRoomHologramCueIfTriggered();
        }
        return advanced;
    }

    boolean acknowledgeNotice(EntityId noticeId, SaveStorage saveStorage) {
        return acknowledgeNotice(noticeId, saveStorage, null, false);
    }

    boolean acknowledgeNotice(
            EntityId noticeId, SaveStorage saveStorage, AdmittedMediaSet admittedMedia, boolean syntheticTest) {
        lock.requireHeld();
        if (isPendingAntaresDestroyNotice(noticeId) && isEvacuatedBeforeAntaresDestroy(activeScreenRef)) {
            syncScreen(NavigationScreen.COMMAND_ROOM);
        }
        syncWatchedSurfaceContext(activeScreenRef, admittedMedia, syntheticTest);
        lastCommandElapsedHours = 0;
        boolean acked = hourSequence.acknowledge(noticeId, random);
        syncFromDispatcher();
        if (acked && hourSequence.consumeJadeForceCreatedOnAck()) {
            this.activeFleetListMode = FleetListMode.LOCAL;
            for (var lfEntry : currentForces.localForces()) {
                if (lfEntry.value().body().equals(Bodies.JADE)) {
                    this.selectedPlanetForceId = lfEntry.id().sequenceDecimal();
                    break;
                }
            }
        }
        if (acked && !isTerminal() && !hasPendingNotice()) {
            maybeTriggerMidnightRollingSave(saveStorage);
            captureCommandRoomHologramCueIfTriggered();
        }
        return acked;
    }

    private void captureCommandRoomHologramCueIfTriggered() {
        int vecOrdinal = hourSequence.consumeCommandRoomHologramVecOrdinal();
        if (vecOrdinal > 0 && activeScreenRef == NavigationScreen.COMMAND_ROOM) {
            commandRoomHologramCue++;
            commandRoomHologramVecOrdinal = vecOrdinal;
        }
    }

    private void syncFromDispatcher() {
        currentForces = hourSequence.forces();
        currentPolitics = hourSequence.politics();
        lastDiscoveryDate = hourSequence.lastDiscoveryDate();
        storyGrade = hourSequence.storyGrade();
        if (hourSequence.isAntaresAnnihilated() && Systems.ANTARES.equals(selectedBody.system())) {
            selectedBody = ColonyCivilSimulator.HOME_BODY;
        }
        reconcileFleetSelections();
    }

    void resetRollingMidnightCount() {
        lock.requireHeld();
        midnightsSinceLastRollingWrite = 0;
    }

    int midnightsSinceLastRollingWrite() {
        lock.requireHeld();
        return midnightsSinceLastRollingWrite;
    }

    Optional<CampaignSnapshot> rollingCandidate() {
        lock.requireHeld();
        return Optional.ofNullable(rollingCandidate);
    }

    private void maybeTriggerMidnightRollingSave(SaveStorage saveStorage) {
        if (hourSequence.date().hour() != 0) {
            return;
        }
        midnightsSinceLastRollingWrite++;
        if (!frozenImprovements.isEnabled(Improvement.AUTOSAVE)
                || midnightsSinceLastRollingWrite < ROLLING_MIDNIGHT_INTERVAL
                || rollingCandidate == null) {
            return;
        }
        writeRollingCandidateOnce(saveStorage);
    }

    void writeRollingCandidateOnScreenEntry(SaveStorage saveStorage) {
        lock.requireHeld();
        writeRollingCandidateOnce(saveStorage);
    }

    private void writeRollingCandidateOnce(SaveStorage saveStorage) {
        if (!frozenImprovements.isEnabled(Improvement.AUTOSAVE)
                || rollingCandidate == null
                || rollingCandidateWrittenId == rollingCandidateId) {
            return;
        }
        SaveStorage.WriteResult result =
                saveStorage.write(new SaveSlot.RollingSlot(), SaveKind.AUTOSAVE, rollingCandidate);
        rollingCandidateWrittenId = rollingCandidateId;
        if (result instanceof SaveStorage.WriteResult.Written) {
            midnightsSinceLastRollingWrite = 0;
        }
    }

    boolean hasPendingScreenTransition() {
        lock.requireHeld();
        return hourSequence.hasPendingScreenTransition();
    }

    HourSequence.PendingScreenTransition consumeSettledScreenTransition() {
        lock.requireHeld();
        if (hasPendingNotice()) {
            return new HourSequence.PendingScreenTransition.None();
        }
        HourSequence.PendingScreenTransition transition = hourSequence.consumePendingScreenTransition();
        if (transition instanceof HourSequence.PendingScreenTransition.EnterAlienTalk(AlienTalkTable table)) {
            openAlienTalk(table);
        } else if (transition instanceof HourSequence.PendingScreenTransition.EnterAlienScene(int sceneId)) {
            this.activeAlienScene = sceneId;
        } else if (transition instanceof HourSequence.PendingScreenTransition.EnterSpaceCombat combat) {
            startDefensiveSpaceBattle(combat);
        }
        return transition;
    }

    int sampledDeadline() {
        lock.requireHeld();
        return sampledDeadline;
    }

    long drawCount() {
        lock.requireHeld();
        return random.drawCount();
    }

    SemanticRandom random() {
        lock.requireHeld();
        return random;
    }

    OrderedEntityRegistry<FacilityInstallation> facilities() {
        lock.requireHeld();
        return OrderedEntityRegistry.restore(
                EntityKind.FACILITY, "", facilityManager.lastIssuedSequence(), facilityManager.entries());
    }

    TechnologyIdeas technology() {
        lock.requireHeld();
        return technology;
    }

    GameDate date() {
        lock.requireHeld();
        return hourSequence.date();
    }

    int opportunityCounter() {
        lock.requireHeld();
        return hourSequence.counter();
    }

    int lastCommandElapsedHours() {
        lock.requireHeld();
        return lastCommandElapsedHours;
    }

    private UniverseKnowledge currentUniverseKnowledge() {
        if (bodyKnowledge.isEmpty()) {
            return new UniverseKnowledge(universeNames, systemKnowledge, planetKnowledge, bodyKnowledge);
        }
        var updatedBodies = new ArrayList<BodyKnowledge>(bodyKnowledge.size());
        for (BodyKnowledge bk : bodyKnowledge) {
            BodyReconRecord rec = reconnaissance.body(bk.body());
            updatedBodies.add(new BodyKnowledge(rec.body(), rec.surveyed(), rec.infoLevel(), rec.miningReady()));
        }
        return new UniverseKnowledge(universeNames, systemKnowledge, planetKnowledge, updatedBodies);
    }

    private StrategicState currentStrategicState() {
        return currentStrategicState(activeScreenRef);
    }

    private StrategicState currentStrategicState(NavigationScreen captureScreen) {
        var colonyRecords = new ArrayList<OpeningRecords.Colony>(colonies.size());
        var colonyDetails = new ArrayList<RetainedEconomyState.ColonyDetail>();
        RetainedEconomyState.exportColonies(colonies, colonyRecords, colonyDetails);
        OpeningRecords baseRecords = baselineStrategic.records();
        var researchWorkOut = exportResearchWork(researchManager);
        var queueOut = exportRecipeMap(manufacturing.queueSnapshot());
        var pieceWorkOut = exportRecipeMap(manufacturing.pieceWorkSnapshot());
        var deploymentsOut = RetainedEconomyState.exportDeployments(
                baseRecords.deployments(), bodyDroids, reconnaissance.satellitesByBody(), bodySpyShips, bodySolarSats);
        OpeningRecords records = new OpeningRecords(
                colonyRecords,
                deploymentsOut,
                RetainedEconomyState.exportConstructionPower(facilityManager.retainedConstructionPowerMap()),
                RetainedEconomyState.exportCandidateMemory(personnel),
                researchWorkOut,
                queueOut,
                pieceWorkOut,
                RetainedEconomyState.exportItems(stores, baselineItemKeys),
                spaceLocal.availabilityMap());
        var reconDetails = new ArrayList<ReconDetail>();
        for (BodyReconRecord r : reconnaissance.records()) {
            var detail = new ReconDetail(r.body(), r.infoRemainder(), r.dateSamples());
            if (!detail.isDefault()) {
                reconDetails.add(detail);
            }
        }
        var economy = new RetainedEconomyState(
                treasury.carry(),
                stores.remoteOres(),
                List.copyOf(stores.alerts().entries().values()),
                colonyDetails,
                RetainedEconomyState.snapshotPersonnel(personnel),
                RetainedEconomyState.snapshotSpaceLocal(spaceLocal),
                lastDiscoveryDate,
                selectedBody,
                researchManager.activeResearch().map(InventionId::value).orElse(""),
                hourSequence.satelliteTheftDone(),
                hourSequence.satelliteTheftTimer(),
                reconDetails,
                hourSequence.messageLog(),
                activeFleetListMode,
                selectedMobileFleetId,
                selectedPlanetForceId,
                hourSequence.storyClocks(),
                effectiveInteraction(captureScreen),
                selectedStarMapSystemId,
                facilityManager.starterTasks());
        return new StrategicState(currentPolitics, currentForces, records, economy);
    }

    private static LinkedHashMap<String, Integer> exportResearchWork(ResearchManager manager) {
        var map = new LinkedHashMap<String, Integer>();
        manager.remainingWorkSnapshot().forEach((id, work) -> map.put(id.value(), work));
        return map;
    }

    private static LinkedHashMap<String, Integer> exportRecipeMap(java.util.Map<RecipeId, Integer> raw) {
        var map = new LinkedHashMap<String, Integer>(raw.size());
        raw.forEach((id, val) -> map.put(id.value(), val));
        return map;
    }

    /** Captures a detached immutable {@link CampaignSnapshot} at the current coherent boundary. */
    CampaignSnapshot toSnapshot(
            long capturedRevision,
            DefinitionCatalogue catalogue,
            NavigationScreen activeScreen,
            ContinuationKind continuation,
            Phase admittedPhase,
            Context admittedContext) {
        lock.requireHeld();
        if (hasPendingNotice()) {
            throw new IllegalStateException("Cannot snapshot while a blocking notice is pending");
        }
        var facilityEntries = new ArrayList<FacilityEntry>(facilityManager.count());
        for (var entry : facilityManager.entries()) {
            facilityEntries.add(new FacilityEntry(entry.id().sequence(), entry.value()));
        }
        var inventionEntries =
                new ArrayList<InventionEntry>(technology.inventionOrder().size());
        for (InventionId id : technology.inventionOrder()) {
            inventionEntries.add(new InventionEntry(id, technology.knowledge(id), technology.ideaHours(id)));
        }
        return new CampaignSnapshot(
                campaignId.toString(),
                capturedRevision,
                hero.stableId(),
                frozenImprovements,
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                catalogue.catalogueSetId(),
                catalogue.semanticFingerprint(),
                hourSequence.date(),
                hourSequence.counter(),
                continuation,
                admittedPhase,
                admittedContext,
                activeScreen.name(),
                treasury.credits(),
                RetainedEconomyState.toHomeOreAmounts(stores),
                productionRate,
                storyGrade,
                sampledDeadline,
                elapsedHours,
                currentUniverseKnowledge(),
                facilityEntries,
                facilityManager.lastIssuedSequence(),
                inventionEntries,
                hourSequence.noticeAllocatorLastSequence(),
                currentStrategicState(activeScreen));
    }

    /** Formats a session-scoped opaque notice identifier for public projections. */
    static String formatNoticeId(EntityId noticeId) {
        return NOTICE_PREFIX + noticeId.sequenceDecimal();
    }

    /** Parses a session-scoped opaque notice identifier, or returns empty if malformed. */
    static Optional<EntityId> parseNoticeId(String rawNoticeId) {
        if (rawNoticeId == null || !rawNoticeId.startsWith(NOTICE_PREFIX)) {
            return Optional.empty();
        }
        String suffix = rawNoticeId.substring(NOTICE_PREFIX.length());
        try {
            long sequence = EntityId.parseSequence(suffix);
            return Optional.of(EntityId.of(EntityKind.NOTICE, sequence));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    CampaignDiagnostics diagnostics() {
        lock.requireHeld();
        return new CampaignDiagnostics(
                currentUniverseKnowledge(),
                currentStrategicState(),
                sampledDeadline,
                random.stateUnsigned(),
                random.drawCount());
    }

    /** Builds the redacted public {@link CampaignView.Active} snapshot without exposing privileged state. */
    CampaignView.Active toPublicView() {
        return toPublicView(null);
    }

    /**
     * Builds the redacted public {@link CampaignView.Active} snapshot, retaining the suspended interaction view when
     * viewing {@link NavigationScreen#CAMPAIGN_DISK} mid-dialogue.
     */
    CampaignView.Active toPublicView(NavigationScreen suspendedInteractionScreen) {
        lock.requireHeld();
        OreStock home = stores.homeOres();
        var resources = new CampaignResources(
                treasury.credits(),
                home.detoxin(),
                home.energon(),
                home.kremir(),
                home.lepitium(),
                home.raenium(),
                home.texon(),
                productionRate);

        PendingNoticeView pendingView = PendingNoticeProjector.projectPendingNotice(hourSequence);

        var visibleBodies = new ArrayList<BodyKnowledge>(bodyKnowledge.size());
        var knownBodyViews = new ArrayList<KnownBodyView>(bodyKnowledge.size());
        for (BodyKnowledge bk : bodyKnowledge) {
            BodyRef body = bk.body();
            BodyRef.Planet parentPlanet = parentPlanetOf(body);
            if (!systemKnowledge
                            .getOrDefault(body.system(), SystemKnowledge.HIDDEN)
                            .isOpen()
                    || !planetKnowledge
                            .getOrDefault(parentPlanet, PlanetKnowledge.HIDDEN)
                            .isKnown()) {
                continue;
            }
            BodyKnowledge resolved;
            if (reconnaissance != null) {
                BodyReconRecord rec = reconnaissance.body(body);
                resolved = (rec.surveyed() == bk.surveyed()
                                && rec.infoLevel() == bk.infoLevel()
                                && rec.miningReady() == bk.miningReady())
                        ? bk
                        : new BodyKnowledge(rec.body(), rec.surveyed(), rec.infoLevel(), rec.miningReady());
            } else {
                resolved = bk;
            }
            visibleBodies.add(resolved);
            boolean visited =
                    planetKnowledge.getOrDefault(parentPlanet, PlanetKnowledge.HIDDEN) == PlanetKnowledge.EXPLORED;
            knownBodyViews.add(new KnownBodyView(
                    body.taggedKey(),
                    body.system().value(),
                    universeNames.getOrDefault(body, body.taggedKey()),
                    resolved.surveyed(),
                    resolved.infoLevel(),
                    resolved.miningReady(),
                    visited));
        }

        var knownSystems = new ArrayList<String>();
        for (var sys : catalogue.systems()) {
            if (systemKnowledge.getOrDefault(sys.id(), SystemKnowledge.HIDDEN) != SystemKnowledge.HIDDEN) {
                knownSystems.add(sys.id().value());
            }
        }
        ColonisationEditorView colonisationEditorView = ColonyAndFacilityProjector.projectColonisationEditor(
                colonisationEditorOpen,
                colonisationEditorBody,
                colonisationSlots,
                colonisationTotalCost,
                catalogue,
                technology,
                personnel);
        ColonyEconomyView economyView = ColonyEconomyProjector.projectEconomy(
                selectedBody,
                hourSequence.terminalHomeLoss(),
                treasury.carry(),
                productionRate,
                catalogue,
                visibleBodies,
                currentPolitics,
                colonies,
                facilityManager,
                currentForces,
                stores,
                bodyDroids,
                bodySpyShips,
                bodySolarSats,
                personnel,
                spaceLocal,
                frozenImprovements.isEnabled(Improvement.STATION_EXPANSION),
                researchManager,
                manufacturing,
                reconnaissance,
                hourSequence.satelliteTheftDone(),
                hourSequence.satelliteTheftTimer(),
                hourSequence.messageLog(),
                activeFleetListMode,
                selectedMobileFleetId,
                selectedPlanetForceId,
                newFleetEditorOpen,
                newFleetEditorName,
                newFleetEditorKind,
                destinationPickerOpen,
                destinationPickerFleetId,
                destinationPickerReturnScreen,
                groupRenameActive,
                hourSequence.deviceRevealed(),
                commandRoomHologramCue,
                commandRoomHologramVecOrdinal,
                selectedStarMapSystemId,
                knownSystems,
                systemKnowledge,
                effectiveInteraction(
                        (activeScreenRef == NavigationScreen.CAMPAIGN_DISK && suspendedInteractionScreen != null)
                                ? suspendedInteractionScreen
                                : activeScreenRef),
                activeAlienScene,
                colonisationEditorView,
                mainComputerMode,
                activeSpaceBattle != null ? activeSpaceBattle.encounter() : null,
                activeSpaceBattle != null ? activeSpaceBattle.battleId() : 0L,
                activeSpaceBattle != null ? activeSpaceBattle.simulator() : null,
                activeSpaceResult != null ? activeSpaceResult.encounter() : null,
                activeSpaceResult != null ? activeSpaceResult.result() : null,
                activeSpaceResult != null && activeSpaceResult.groundHandoff(),
                activeGroundAssignment != null ? activeGroundAssignment.encounter() : null,
                activeGroundAssignment != null ? activeGroundAssignment.battleId() : 0L,
                activeGroundAssignment != null ? activeGroundAssignment.draft() : null,
                activeGroundBattle != null ? activeGroundBattle.encounter() : null,
                activeGroundBattle != null ? activeGroundBattle.battleId() : 0L,
                activeGroundBattle != null ? activeGroundBattle.simulator() : null,
                activeGroundResult != null ? activeGroundResult.encounter() : null,
                activeGroundResult != null ? activeGroundResult.result() : null,
                hourSequence.fleetsJumpedThisHour(),
                this::resolveBodyDisplayName,
                frozenImprovements.isEnabled(Improvement.TRADE_ROUTES),
                destinationPickerMode,
                isAntaresAnnihilated(),
                hourSequence.terminalOutcome());

        List<LocalForceView> localForceViews = currentForces.localForces().stream()
                .map(entry -> {
                    var local = entry.value();
                    return new LocalForceView(
                            entry.id().sequenceDecimal(),
                            local.body().taggedKey(),
                            local.name(),
                            local.capacityThousands(),
                            local.units().counts(),
                            local.weapons().weapons(),
                            local.items());
                })
                .toList();

        return new CampaignView.Active(
                campaignId.toString(),
                hero,
                hourSequence.date(),
                hourSequence.counter(),
                resources,
                facilityManager.count(),
                storyGrade,
                elapsedHours,
                lastCommandElapsedHours,
                owedHourPending,
                knownBodyViews,
                localForceViews,
                pendingView,
                economyView);
    }

    private static BodyRef.Planet parentPlanetOf(BodyRef body) {
        return switch (body) {
            case BodyRef.Planet planet -> planet;
            case BodyRef.Moon moon -> new BodyRef.Planet(moon.system(), moon.planetOrdinal());
        };
    }

    boolean isTerminalVictory() {
        lock.requireHeld();
        return hourSequence.terminalVictory();
    }

    boolean isTerminal() {
        lock.requireHeld();
        return hourSequence.isTerminal();
    }

    boolean hasLockedLocalReply() {
        lock.requireHeld();
        return spaceLocal.pendingOffer().map(PendingLocalOffer::replied).orElse(false);
    }

    boolean hasUnrepliedLocalDialogue() {
        lock.requireHeld();
        return spaceLocal.pendingOffer().map(offer -> !offer.replied()).orElse(false);
    }

    boolean hasOpenManufacturingEditor() {
        lock.requireHeld();
        return manufacturing != null && manufacturing.isEditorOpen();
    }

    CommandDispatchResult toggleResearch(String inventionIdRaw) {
        lock.requireHeld();
        InventionId id;
        try {
            id = new InventionId(inventionIdRaw);
            catalogue.invention(id);
        } catch (IllegalArgumentException ex) {
            return new CommandDispatchResult.Rejected(RejectionReason.INVALID_TARGET, ex.getMessage());
        }
        if (Inventions.HYPERSPACE_DRIVE.equals(id) && !hourSequence.deviceRevealed()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Invention is not yet revealed for research: " + id.value());
        }
        ToggleOutcome outcome = researchManager.toggleProject(id);
        return switch (outcome) {
            case STARTED -> new CommandDispatchResult.Applied("Started research on " + id.value(), List.of("campaign"));
            case PAUSED -> new CommandDispatchResult.Applied("Paused research on " + id.value(), List.of("campaign"));
            case UNAVAILABLE ->
                new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Invention is not yet available for research: " + id.value());
            case ALREADY_DONE ->
                new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Invention is already researched: " + id.value());
        };
    }

    CommandDispatchResult openManufacturingEditor(String recipeIdRaw) {
        lock.requireHeld();
        RecipeId recipeId;
        try {
            recipeId = new RecipeId(recipeIdRaw);
        } catch (IllegalArgumentException ex) {
            return new CommandDispatchResult.Rejected(RejectionReason.INVALID_TARGET, ex.getMessage());
        }
        EditorOutcome outcome = manufacturing.openEditor(recipeId, catalogue, technology, treasury, stores);
        return switch (outcome) {
            case OPENED ->
                new CommandDispatchResult.Applied(
                        "Opened quantity editor for " + recipeId.value(), List.of("campaign"));
            case UNKNOWN_RECIPE ->
                new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET, "Unknown manufacturing recipe: " + recipeIdRaw);
            case ALREADY_OPEN, NOT_RESEARCHED, NO_SPACE_STATION ->
                new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE,
                        "Cannot open manufacturing editor: " + outcome,
                        outcome == EditorOutcome.NO_SPACE_STATION
                                ? LocalisedText.of(TextKey.REJECT_MFG_NO_SPACE_STATION)
                                : LocalisedText.NONE);
        };
    }

    CommandDispatchResult adjustManufacturingQuantity(int delta) {
        lock.requireHeld();
        if (!manufacturing.adjustEditor(delta)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No manufacturing quantity editor is open");
        }
        return new CommandDispatchResult.Applied("Adjusted staged manufacturing quantity", List.of("campaign"));
    }

    CommandDispatchResult confirmManufacturingOrder() {
        lock.requireHeld();
        if (!manufacturing.confirmEditor(treasury, stores)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No manufacturing quantity editor is open");
        }
        return new CommandDispatchResult.Applied("Confirmed manufacturing order", List.of("campaign"));
    }

    CommandDispatchResult cancelManufacturingOrder() {
        lock.requireHeld();
        if (!manufacturing.cancelEditor()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No manufacturing quantity editor is open");
        }
        return new CommandDispatchResult.Applied("Cancelled manufacturing order", List.of("campaign"));
    }

    CommandDispatchResult deployStockSatellite(String bodyIdRaw) {
        lock.requireHeld();
        BodyRef body = parseVisibleBodyRef(bodyIdRaw).orElse(null);
        if (body == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown or undiscovered body: " + bodyIdRaw);
        }
        BodyReconRecord rec = reconnaissance.body(body);
        if (!(rec.satellite() instanceof SatelliteState.None)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Target body already has a satellite: " + bodyIdRaw);
        }
        ColonyState colony = colonies.get(body);
        boolean founded = colony != null && colony.founded();
        int droids = bodyDroids.getOrDefault(body, 0);
        boolean isForeign = currentPolitics
                .ownerOf(body)
                .map(Politics.Foreign.class::isInstance)
                .orElse(false);
        if ((founded || droids > 0) && !isForeign) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Direct satellite deployment requires an uninhabited body without droids or a foreign body");
        }
        boolean homePlanet5OrMoon = isHomePlanet5OrMoon(body);
        if (hourSequence.satelliteTheftDone() && !homePlanet5OrMoon) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Off-home direct satellite deployment is disabled after satellite interception");
        }
        if (!stores.consumeItems(Items.SATELLITE, 1)) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "No satellite in stock");
        }
        if (homePlanet5OrMoon) {
            reconnaissance.setSatellite(body, SatelliteState.REGULAR);
            return new CommandDispatchResult.Applied(
                    "Deployed orbital satellite directly on " + bodyIdRaw, List.of("campaign"));
        }
        reconnaissance.setSatellite(
                body, new SatelliteState.TheftCooldown(SatelliteState.INITIAL_THEFT_COOLDOWN_POINTS));
        int theftDelay = 5 + random.nextWord(10);
        hourSequence.scheduleSatelliteTheftTimer(theftDelay);
        return new CommandDispatchResult.Applied(
                "Dispatched off-home satellite towards " + bodyIdRaw, List.of("campaign"));
    }

    CommandDispatchResult deployCarriedSatellite(String bodyIdRaw, boolean preferSelectedFleet) {
        lock.requireHeld();
        BodyRef body = parseVisibleBodyRef(bodyIdRaw).orElse(null);
        if (body == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown or undiscovered body: " + bodyIdRaw);
        }
        BodyReconRecord rec = reconnaissance.body(body);
        if (!(rec.satellite() instanceof SatelliteState.None)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Target body already has a satellite: " + bodyIdRaw);
        }
        ColonyState colony = colonies.get(body);
        boolean founded = colony != null && colony.founded();
        int droids = bodyDroids.getOrDefault(body, 0);
        boolean isForeign = currentPolitics
                .ownerOf(body)
                .map(Politics.Foreign.class::isInstance)
                .orElse(false);
        if ((founded || droids > 0) && !isForeign) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Carried satellite deployment requires an uninhabited body without droids or a foreign body");
        }
        if (countCarrierAttachments(body, 0) < 1) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No regular satellite carried in an eligible Satellite Carrier");
        }
        deductCarrierAttachments(body, 0, 1, preferSelectedFleet);
        syncForcesToDispatcher();
        if (isForeign) {
            LocalisedText lostText = LocalisedText.of(
                    TextKey.NOTICE_SATELLITE_LOST, Map.of("body", resolveBodyDisplayName(body.taggedKey())));
            hourSequence.emitTransientAlertNotice("SATELLITE_LOST", body.taggedKey(), lostText);
            return new CommandDispatchResult.Applied(
                    "Lost contact with carried satellite deployed at " + bodyIdRaw, List.of("campaign"));
        }
        reconnaissance.setSatellite(body, SatelliteState.REGULAR);
        checkStoryLocations(body);
        return new CommandDispatchResult.Applied("Deployed carried satellite onto " + bodyIdRaw, List.of("campaign"));
    }

    CommandDispatchResult deploySpySatellite(String bodyIdRaw, boolean preferSelectedFleet) {
        lock.requireHeld();
        BodyRef body = parseVisibleBodyRef(bodyIdRaw).orElse(null);
        if (body == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown or undiscovered body: " + bodyIdRaw);
        }
        BodyReconRecord rec = reconnaissance.body(body);
        if (!(rec.satellite() instanceof SatelliteState.None)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Target body already has a satellite: " + bodyIdRaw);
        }
        ColonyState colony = colonies.get(body);
        boolean founded = colony != null && colony.founded();
        int droids = bodyDroids.getOrDefault(body, 0);
        boolean isForeign = currentPolitics
                .ownerOf(body)
                .map(Politics.Foreign.class::isInstance)
                .orElse(false);
        if ((founded || droids > 0) && !isForeign) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Spy satellite deployment requires an uninhabited body without droids or a foreign body");
        }
        if (countCarrierAttachments(body, 1) < 1) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No spy satellite carried in an eligible Satellite Carrier");
        }
        deductCarrierAttachments(body, 1, 1, preferSelectedFleet);
        syncForcesToDispatcher();
        reconnaissance.setSatellite(body, SatelliteState.SPY);
        checkStoryLocations(body);
        return new CommandDispatchResult.Applied("Deployed spy satellite onto " + bodyIdRaw, List.of("campaign"));
    }

    CommandDispatchResult deploySpyShip(String bodyIdRaw, boolean preferSelectedFleet) {
        lock.requireHeld();
        BodyRef body = parseVisibleBodyRef(bodyIdRaw).orElse(null);
        if (body == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown or undiscovered body: " + bodyIdRaw);
        }
        if (bodySpyShips.getOrDefault(body, 0) != 0) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Target body already has a deployed spy ship: " + bodyIdRaw);
        }
        boolean isForeign = currentPolitics
                .ownerOf(body)
                .map(Politics.Foreign.class::isInstance)
                .orElse(false);
        if (!isForeign) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Spy ship deployment requires a foreign-owned target body");
        }
        BodyReconRecord rec = reconnaissance.body(body);
        if (rec.infoLevel() <= 29) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Spy ship deployment requires survey info level > 29");
        }
        if (countCarrierAttachments(body, 2) < 1) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No spy ship carried in an eligible Satellite Carrier");
        }
        deductCarrierAttachments(body, 2, 1, preferSelectedFleet);
        syncForcesToDispatcher();
        bodySpyShips.put(body, 1);
        checkStoryLocations(body);
        return new CommandDispatchResult.Applied("Deployed spy ship onto " + bodyIdRaw, List.of("campaign"));
    }

    CommandDispatchResult deploySolarSatellite(String bodyIdRaw, boolean preferSelectedFleet) {
        lock.requireHeld();
        BodyRef body = parseVisibleBodyRef(bodyIdRaw).orElse(null);
        if (body == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown or undiscovered body: " + bodyIdRaw);
        }
        ColonyState colony = colonies.get(body);
        if (!currentPolitics.isOwnedByPlayer(body) || colony == null || !colony.founded()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Solar satellite deployment requires a founded player colony");
        }
        int currentSolar = bodySolarSats.getOrDefault(body, 0);
        if (currentSolar >= 5) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Body already has maximum of 5 orbital solar satellites");
        }
        if (countCarrierAttachments(body, 3) < 1) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No solar satellite carried in an eligible Satellite Carrier");
        }
        deductCarrierAttachments(body, 3, 1, preferSelectedFleet);
        bodySolarSats.put(body, currentSolar + 1);
        int totalSolar = facilityManager.countFinished(body, SOLAR_PLANT_FACILITY, true) + currentSolar + 1;
        currentForces = facilityManager.balanceBody(body, catalogue, currentForces, colony.population(), totalSolar);
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied(
                "Deployed solar satellite to orbit around " + bodyIdRaw, List.of("campaign"));
    }

    int countCarrierAttachments(BodyRef body, int attachmentSlot) {
        BodyRef.Planet targetParent = body.parentRef().orElseGet(() -> (BodyRef.Planet) body);
        int total = 0;
        for (OrderedEntityRegistry.Entry<PlayerFleet> entry : currentForces.playerFleets()) {
            PlayerFleet fleet = entry.value();
            if (!isEligibleCarrierFleet(fleet, body.system(), targetParent)) {
                continue;
            }
            total += fleet.composition().slot(0, 0).attachment(attachmentSlot);
        }
        return total;
    }

    void deductCarrierAttachments(BodyRef body, int attachmentSlot, int amount, boolean preferSelectedFleet) {
        BodyRef.Planet targetParent = body.parentRef().orElseGet(() -> (BodyRef.Planet) body);
        int remaining = amount;
        if (preferSelectedFleet && !selectedMobileFleetId.isEmpty()) {
            EntityId selId = parseEntityId(EntityKind.PLAYER_FLEET, selectedMobileFleetId)
                    .orElse(null);
            PlayerFleet selFleet = selId != null
                    ? currentForces
                            .playerFleet(selId)
                            .map(OrderedEntityRegistry.Entry::value)
                            .orElse(null)
                    : null;
            if (selFleet != null && isEligibleCarrierFleet(selFleet, body.system(), targetParent)) {
                remaining = takeCarrierAttachmentFromFleet(selId, selFleet, attachmentSlot, remaining);
                if (remaining == 0) {
                    return;
                }
            }
        }
        for (OrderedEntityRegistry.Entry<PlayerFleet> entry : currentForces.playerFleets()) {
            if (!isEligibleCarrierFleet(entry.value(), body.system(), targetParent)) {
                continue;
            }
            PlayerFleet latest = currentForces
                    .playerFleet(entry.id())
                    .map(OrderedEntityRegistry.Entry::value)
                    .orElse(entry.value());
            remaining = takeCarrierAttachmentFromFleet(entry.id(), latest, attachmentSlot, remaining);
            if (remaining == 0) {
                return;
            }
        }
        throw new IllegalStateException("Insufficient carrier attachments for slot " + attachmentSlot);
    }

    private int takeCarrierAttachmentFromFleet(EntityId fleetId, PlayerFleet fleet, int attachmentSlot, int remaining) {
        FleetUnitSlot slot = fleet.composition().slot(0, 0);
        int available = slot.attachment(attachmentSlot);
        if (available <= 0 || remaining <= 0) {
            return remaining;
        }
        int taken = Math.min(available, remaining);
        FleetUnitSlot updatedSlot = slot.withAttachment(attachmentSlot, available - taken);
        currentForces = currentForces.updatePlayerFleet(fleetId, f -> replaceSlot(f, 0, 0, updatedSlot));
        return remaining - taken;
    }

    private static boolean isEligibleCarrierFleet(PlayerFleet fleet, SystemId system, BodyRef.Planet targetParent) {
        if (fleet.kind() != FleetKind.CARRIER) {
            return false;
        }
        if (fleet.status() != FleetStatus.DOCKED && fleet.status() != FleetStatus.ORBITING) {
            return false;
        }
        return fleet.targetBody()
                .map(b -> {
                    BodyRef.Planet p = b.parentRef().orElseGet(() -> (BodyRef.Planet) b);
                    return system.equals(b.system()) && targetParent.equals(p);
                })
                .orElse(false);
    }

    private void checkStoryLocations(BodyRef body) {
        if (Bodies.MIRACH_2_MOON_1.equals(body)
                && technology.inventionOrder().contains(Inventions.MISSILE)
                && technology.knowledge(Inventions.MISSILE) == ResearchKnowledge.UNKNOWN) {
            hourSequence.emitExplorer1Line21Notice();
        } else if (Bodies.RIGEL_1.equals(body)
                && technology.inventionOrder().contains(Inventions.PLASMA_GUN)
                && technology.knowledge(Inventions.PLASMA_GUN) == ResearchKnowledge.UNKNOWN) {
            hourSequence.emitExplorer2Line31Notice();
        }
    }

    private static boolean isHomePlanet5OrMoon(BodyRef body) {
        if (!Systems.AMNESTY.equals(body.system())) {
            return false;
        }
        return body.parentRef()
                .map(p -> p.planetOrdinal() == 5)
                .orElse(body instanceof BodyRef.Planet p && p.planetOrdinal() == 5);
    }

    private Optional<BodyRef> parseVisibleBodyRef(String rawBodyId) {
        try {
            BodyRef ref = BodyRef.parseTaggedKey(rawBodyId);
            if (Systems.ANTARES.equals(ref.system()) && isAntaresAnnihilated()) {
                return Optional.empty();
            }
            boolean visible = currentUniverseKnowledge().knownBodies().stream()
                    .anyMatch(bk -> bk.body().equals(ref));
            return visible ? Optional.of(ref) : Optional.empty();
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    void syncScreen(NavigationScreen screen) {
        lock.requireHeld();
        this.activeScreenRef = screen;
        hourSequence.setOnSurfaceScreen(screen == NavigationScreen.COLONY_SURFACE);
        hourSequence.setUnsafeFoundingContext(screen == NavigationScreen.COLONISATION || testUnsafeFoundingContext);
        if (screen != NavigationScreen.COLONISATION && colonisationEditorOpen) {
            clearColonisationDraft();
        }
        if (screen != NavigationScreen.GROUP_COMPOSITION) {
            groupRenameActive = false;
        }
        if (screen != NavigationScreen.NEW_FLEET_GROUP) {
            newFleetEditorOpen = false;
        }
        if (screen != NavigationScreen.DESTINATION_PICKER) {
            destinationPickerOpen = false;
            destinationPickerFleetId = "";
            destinationPickerMode = DestinationPickerMode.MANUAL;
        }
        if (screen != NavigationScreen.PERSONNEL
                && screen != NavigationScreen.CAMPAIGN_DISK
                && liveInteraction instanceof LiveInteraction.Advisor) {
            liveInteraction = new LiveInteraction.None();
        }
        if (screen != NavigationScreen.SPACE_LOCAL && screen != NavigationScreen.CAMPAIGN_DISK) {
            closeLocalDialogueIfUnreplied();
        }
    }

    void setUnsafeFoundingContextForTesting(boolean unsafe) {
        lock.requireHeld();
        this.testUnsafeFoundingContext = unsafe;
        hourSequence.setUnsafeFoundingContext(
                activeScreenRef == NavigationScreen.COLONISATION || testUnsafeFoundingContext);
    }

    void adjustHomeEnergonForTesting(int delta) {
        lock.requireHeld();
        stores.addOreWrapped(stores.homeBody(), OreKind.ENERGON, delta);
    }

    boolean hasOpenColonisationEditor() {
        lock.requireHeld();
        return colonisationEditorOpen;
    }

    void placeUnplacedOnSelectedSurface(AdmittedMediaSet admittedMedia, boolean syntheticTest) {
        lock.requireHeld();
        if (selectedBody == null || !currentPolitics.isOwnedByPlayer(selectedBody)) {
            return;
        }
        SurfaceTerrain terrain = resolveSurfaceTerrain(selectedBody, admittedMedia, syntheticTest);
        facilityManager.placeUnplacedOnSurface(selectedBody, catalogue, terrain);
    }

    private void clearColonisationDraft() {
        colonisationEditorOpen = false;
        colonisationEditorBody = null;
        Arrays.fill(colonisationSlots, false);
        colonisationTotalCost = 0L;
    }

    void armTestFaultAfterAlienTalkAnswer() {
        lock.requireHeld();
        this.testFaultAfterAlienTalkAnswer = true;
    }

    void injectFaultAfterSpaceCasualtyBookingForTesting() {
        lock.requireHeld();
        this.testFaultAfterSpaceCasualtyBooking = true;
    }

    void injectFaultAfterGroundCasualtyBookingForTesting() {
        lock.requireHeld();
        this.testFaultAfterGroundCasualtyBooking = true;
    }

    boolean hasGroupRenameActive() {
        lock.requireHeld();
        return groupRenameActive;
    }

    NavigationScreen destinationPickerReturnScreen() {
        lock.requireHeld();
        return destinationPickerReturnScreen;
    }

    void armTestFaultAfterPaidDebit() {
        lock.requireHeld();
        this.testFaultAfterPaidDebit = true;
    }

    void armTestFaultMidHomeLoss() {
        lock.requireHeld();
        hourSequence.armFaultMidHomeLoss();
    }

    boolean acknowledgeDiscoveryNaming(EntityId noticeId, String chosenName, SaveStorage saveStorage) {
        return acknowledgeDiscoveryNaming(noticeId, chosenName, saveStorage, null, false);
    }

    boolean acknowledgeDiscoveryNaming(
            EntityId noticeId,
            String chosenName,
            SaveStorage saveStorage,
            AdmittedMediaSet admittedMedia,
            boolean syntheticTest) {
        lock.requireHeld();
        syncWatchedSurfaceContext(activeScreenRef, admittedMedia, syntheticTest);
        lastCommandElapsedHours = 0;
        boolean acked = hourSequence.acknowledgeDiscoveryNaming(noticeId, chosenName, universeNames, random);
        syncFromDispatcher();
        if (acked && hourSequence.consumeJadeForceCreatedOnAck()) {
            this.activeFleetListMode = FleetListMode.LOCAL;
            for (var lfEntry : currentForces.localForces()) {
                if (lfEntry.value().body().equals(Bodies.JADE)) {
                    this.selectedPlanetForceId = lfEntry.id().sequenceDecimal();
                    break;
                }
            }
        }
        if (acked && !isTerminal() && !hasPendingNotice()) {
            maybeTriggerMidnightRollingSave(saveStorage);
            captureCommandRoomHologramCueIfTriggered();
        }
        return acked;
    }

    void closeLocalDialogueIfUnreplied() {
        lock.requireHeld();
        if (spaceLocal.pendingOffer().isPresent()
                && !spaceLocal.pendingOffer().get().replied()) {
            spaceLocal.exitUnansweredMenu();
        }
    }

    CommandDispatchResult selectBody(String bodyId) {
        lock.requireHeld();
        BodyRef parsed = parseKnownBodyRef(bodyId).orElse(null);
        if (parsed == null) {
            return new CommandDispatchResult.Rejected(RejectionReason.INVALID_TARGET, "Unknown body: " + bodyId);
        }
        selectedBody = parsed;
        return new CommandDispatchResult.Applied("Selected body " + bodyId, List.of("campaign"));
    }

    BodyRef selectedBody() {
        lock.requireHeld();
        return selectedBody;
    }

    void onOpenPersonnelCommanders() {
        lock.requireHeld();
        if (liveInteraction instanceof LiveInteraction.Advisor) {
            liveInteraction = new LiveInteraction.None();
        }
    }

    CommandDispatchResult openAdvisorDialogue(StaffRole role) {
        lock.requireHeld();
        Objects.requireNonNull(role, "role");
        if (personnel.appointment(role).isEmpty()
                || !personnel.isAvailable(role)
                || (role == StaffRole.DEVELOPER && personnel.scientistLoanTimer() > 0)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Staff advisor is not available: " + role.name().toLowerCase(Locale.ROOT));
        }
        this.liveInteraction = new LiveInteraction.Advisor(new SettledInteraction.Advisor(role, 1, false, 0));
        return new CommandDispatchResult.Applied(
                "Opened Advisor dialogue for " + role.name().toLowerCase(Locale.ROOT),
                List.of("campaign", "navigation"));
    }

    CommandDispatchResult selectAdvisorMenu(int menuNumber) {
        lock.requireHeld();
        if (!(liveInteraction instanceof LiveInteraction.Advisor(SettledInteraction.Advisor adv))) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Advisor dialogue is not active");
        }
        if (menuNumber == 3 && adv.role() != StaffRole.DEVELOPER) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Specialisation menu is only available for Developer");
        }
        if (menuNumber == 2
                && personnel.activeQuote().map(q -> q.role() != adv.role()).orElse(true)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Course confirmation menu requires an active quote");
        }
        this.liveInteraction =
                new LiveInteraction.Advisor(new SettledInteraction.Advisor(adv.role(), menuNumber, false, 0));
        return new CommandDispatchResult.Applied("Selected Advisor menu " + menuNumber, List.of("campaign"));
    }

    CommandDispatchResult showAdvisorReply(int menuNumber, int replyLine) {
        lock.requireHeld();
        if (!(liveInteraction instanceof LiveInteraction.Advisor(SettledInteraction.Advisor adv))) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Advisor dialogue is not active");
        }
        if (menuNumber == 3 && adv.role() != StaffRole.DEVELOPER) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Specialisation menu is only available for Developer");
        }
        if (menuNumber == 2
                && personnel.activeQuote().map(q -> q.role() != adv.role()).orElse(true)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Course confirmation menu requires an active quote");
        }
        this.liveInteraction =
                new LiveInteraction.Advisor(new SettledInteraction.Advisor(adv.role(), menuNumber, true, replyLine));
        return new CommandDispatchResult.Applied("Displayed Advisor reply line " + replyLine, List.of("campaign"));
    }

    CommandDispatchResult acknowledgeAdvisorReply() {
        lock.requireHeld();
        if (!(liveInteraction instanceof LiveInteraction.Advisor(SettledInteraction.Advisor adv)) || !adv.locked()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No locked Advisor reply is awaiting acknowledgement");
        }
        this.liveInteraction =
                new LiveInteraction.Advisor(new SettledInteraction.Advisor(adv.role(), adv.menuNumber(), false, 0));
        return new CommandDispatchResult.Applied("Acknowledged Advisor reply", List.of("campaign"));
    }

    CommandDispatchResult hireCandidate(String candidateId) {
        lock.requireHeld();
        CandidateProfile profile;
        try {
            profile = PersonnelCatalogue.candidate(candidateId);
        } catch (IllegalArgumentException ex) {
            return new CommandDispatchResult.Rejected(RejectionReason.INVALID_TARGET, ex.getMessage());
        }
        String incumbentId = personnel.appointment(profile.role()).orElse(null);
        if (incumbentId != null) {
            if (profile.id().equals(incumbentId)) {
                LocalisedText rejected = LocalisedText.of(TextKey.CANDIDATE_BIO_HIRED);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
            }
            if (profile.grade() <= PersonnelCatalogue.candidate(incumbentId).grade()) {
                LocalisedText rejected = LocalisedText.of(TextKey.CANDIDATE_BIO_OUTCLASSED);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
            }
        }
        if (!treasury.canAfford(profile.hireCost())) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_HIRE_CREDITS);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (testFaultAfterPaidDebit) {
            testFaultAfterPaidDebit = false;
            treasury.spend(profile.hireCost());
            throw new IllegalStateException("Injected internal failure after hiring debit");
        }
        HireResult result = personnel.hire(candidateId, treasury);
        if (result != HireResult.HIRED) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Hire failed: " + result);
        }
        return new CommandDispatchResult.Applied("Hired " + candidateId, List.of("campaign"));
    }

    CommandDispatchResult requestCourseQuote(StaffRole role, int developerCourse) {
        lock.requireHeld();
        Objects.requireNonNull(role, "role");
        if (role == StaffRole.DEVELOPER
                && (developerCourse < PersonnelCatalogue.MIN_DEVELOPER_COURSE
                        || developerCourse > PersonnelCatalogue.MAX_DEVELOPER_COURSE)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Developer course must be in 1..4: " + developerCourse);
        }
        int finishedUniversities = countAllFinishedPoweredUniversities();
        boolean universityCoursesEnabled = frozenImprovements.isEnabled(Improvement.UNIVERSITY_COURSES);
        QuoteResult result = personnel.requestCourseQuote(
                role, developerCourse, storyGrade, finishedUniversities, universityCoursesEnabled, random);
        return switch (result) {
            case QuoteResult.Quoted q -> {
                if (activeScreenRef == NavigationScreen.PERSONNEL) {
                    liveInteraction =
                            new LiveInteraction.Advisor(new SettledInteraction.Advisor(q.role(), 2, false, 0));
                }
                yield new CommandDispatchResult.Applied(
                        "Quoted " + q.price() + " Credits for " + q.role().name(), List.of("campaign"));
            }
            case QuoteResult.Refusal refusal ->
                new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Course quote refused: " + refusal);
        };
    }

    CommandDispatchResult confirmCourseQuote() {
        lock.requireHeld();
        CourseStartResult result = personnel.startQuotedCourse(treasury, random);
        if (result == CourseStartResult.STARTED && testFaultAfterPaidDebit) {
            testFaultAfterPaidDebit = false;
            throw new IllegalStateException("Injected internal failure after course payment");
        }
        return switch (result) {
            case STARTED -> {
                if (activeScreenRef == NavigationScreen.PERSONNEL
                        && liveInteraction instanceof LiveInteraction.Advisor(SettledInteraction.Advisor adv)) {
                    liveInteraction =
                            new LiveInteraction.Advisor(new SettledInteraction.Advisor(adv.role(), 1, false, 0));
                }
                yield new CommandDispatchResult.Applied("Confirmed university course", List.of("campaign"));
            }
            case NO_ACTIVE_QUOTE, UNAVAILABLE ->
                new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Cannot start course: " + result);
            case INSUFFICIENT_FUNDS -> {
                LocalisedText rejected = LocalisedText.of(TextKey.REJECT_COURSE_CREDITS);
                yield new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET, TextCatalogue.keyEcho().format(rejected), rejected);
            }
        };
    }

    CommandDispatchResult cancelCourseQuote() {
        lock.requireHeld();
        if (personnel.activeQuote().isEmpty()) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "No active course quote to cancel");
        }
        personnel.clearActiveQuote();
        if (activeScreenRef == NavigationScreen.PERSONNEL
                && liveInteraction instanceof LiveInteraction.Advisor(SettledInteraction.Advisor adv)) {
            liveInteraction = new LiveInteraction.Advisor(new SettledInteraction.Advisor(adv.role(), 1, false, 0));
        }
        return new CommandDispatchResult.Applied("Cancelled university course quote", List.of("campaign"));
    }

    CommandDispatchResult placeFacility(
            String facilityTypeIdRaw,
            String bodyId,
            int column,
            int row,
            boolean shiftHeld,
            AdmittedMediaSet admittedMedia,
            boolean syntheticTest) {
        lock.requireHeld();
        Objects.requireNonNull(catalogue, "catalogue");
        BodyRef body = parseKnownBodyRef(bodyId).orElse(null);
        if (body == null) {
            return new CommandDispatchResult.Rejected(RejectionReason.INVALID_TARGET, "Unknown body: " + bodyId);
        }
        FacilityTypeId typeId = new FacilityTypeId(facilityTypeIdRaw);
        boolean validFacilityType = catalogue.facilityTypes().stream().anyMatch(f -> f.id().equals(typeId));
        if (!validFacilityType) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown facility type: " + facilityTypeIdRaw);
        }

        SurfaceTerrain terrain = resolveSurfaceTerrain(body, admittedMedia, syntheticTest);
        ColonyState colony = colonies.get(body);
        boolean founded = colony != null && colony.founded();
        int pop = founded ? colony.population() : 0;
        var bodyKnowledgeEntry = bodyKnowledge.stream()
                .filter(bk -> bk.body().equals(body))
                .findFirst()
                .orElse(null);
        boolean mineable = bodyKnowledgeEntry != null && bodyKnowledgeEntry.miningReady();
        var bodyDef = catalogue.bodyByRef(body);

        var ctx = new FacilityPlacementContext(
                catalogue,
                body,
                typeId,
                column,
                row,
                terrain,
                currentPolitics.isOwnedByPlayer(body),
                founded,
                mineable,
                bodyDef.oreRichness().detoxin(),
                buildKnowledgeMap(),
                personnel,
                treasury,
                currentForces,
                pop,
                facilityManager.countFinished(body, SOLAR_PLANT_FACILITY, true) + bodySolarSats.getOrDefault(body, 0),
                frozenImprovements.isEnabled(Improvement.EXTENDED_BUILDINGS),
                frozenImprovements.isEnabled(Improvement.REPEAT_PLACEMENT),
                shiftHeld);

        if (testFaultAfterPaidDebit) {
            PlacementResult dryRun = facilityManager.placeFacility(ctx, random);
            if (dryRun.outcome() == PlacementOutcome.PLACED) {
                testFaultAfterPaidDebit = false;
                throw new IllegalStateException("Injected internal failure after facility payment");
            }
            return mapPlacementRefusal(dryRun.outcome(), facilityTypeIdRaw);
        }

        PlacementResult result = facilityManager.placeFacility(ctx, random);
        if (result.outcome() != PlacementOutcome.PLACED) {
            return mapPlacementRefusal(result.outcome(), facilityTypeIdRaw);
        }
        if (colony != null && result.populationDelta() != 0) {
            colony.setPopulation(colony.population() + result.populationDelta());
        }
        currentForces = result.updatedForces();
        hourSequence.setForces(currentForces);
        return new CommandDispatchResult.Applied(
                "Placed " + facilityTypeIdRaw + " on " + bodyId + " (repeat=" + result.continueBuildMode() + ")",
                List.of("campaign"));
    }

    CommandDispatchResult demolishFacility(String facilityIdRaw, String bodyId) {
        lock.requireHeld();
        Objects.requireNonNull(catalogue, "catalogue");
        BodyRef body = parseKnownBodyRef(bodyId).orElse(null);
        EntityId facilityId = parseFacilityId(facilityIdRaw).orElse(null);
        if (body == null || facilityId == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Invalid facility or body target: " + facilityIdRaw);
        }
        ColonyState colony = colonies.get(body);
        int pop = (colony != null && colony.founded()) ? colony.population() : 0;
        int solarSats =
                facilityManager.countFinished(body, SOLAR_PLANT_FACILITY, true) + bodySolarSats.getOrDefault(body, 0);
        int currentDroids = bodyDroids.getOrDefault(body, 0);

        DemolitionResult result = facilityManager.demolish(
                facilityId, body, catalogue, treasury, stores, currentForces, pop, solarSats, currentDroids);
        return switch (result.outcome()) {
            case DEMOLISHED -> {
                if (testFaultAfterPaidDebit) {
                    testFaultAfterPaidDebit = false;
                    throw new IllegalStateException("Injected internal failure after demolition debit");
                }
                bodyDroids.put(body, result.updatedBodyDroids());
                currentForces = result.updatedForces();
                if (result.returnedDroidToLocalForce()) {
                    currentForces = currentForces.updateLocalForce(body, lf -> {
                        if (lf.items().get(12) < FleetUnitSlot.MAX_WORD_VALUE) {
                            return adjustLocalItem(lf, 12, 1);
                        }
                        return lf;
                    });
                }
                syncForcesToDispatcher();
                yield new CommandDispatchResult.Applied(
                        "Demolished " + facilityIdRaw + " on " + bodyId, List.of("campaign"));
            }
            case CANNOT_DEMOLISH_COMMAND_CENTRE, FACILITY_UNFINISHED ->
                new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Cannot demolish facility: " + result.outcome());
            case FACILITY_NOT_FOUND ->
                new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET, "Facility not found on body: " + facilityIdRaw);
        };
    }

    CommandDispatchResult deployMinerDroid(String bodyId) {
        lock.requireHeld();
        BodyRef parsed = parseKnownBodyRef(bodyId).orElse(null);
        if (parsed == null) {
            return new CommandDispatchResult.Rejected(RejectionReason.INVALID_TARGET, "Unknown body: " + bodyId);
        }
        ColonyState colony = colonies.get(parsed);
        if (!currentPolitics.isOwnedByPlayer(parsed) || colony == null || !colony.founded()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Body is not a founded player colony: " + bodyId);
        }
        int currentDroids = bodyDroids.getOrDefault(parsed, 0);
        if (currentDroids >= 9) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_DROID_LIMIT);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        int miningCapacity = 0;
        for (var entry : facilityManager.entries()) {
            FacilityInstallation f = entry.value();
            if (f.site().body().equals(parsed)
                    && (Facilities.MINE.equals(f.type()) || Facilities.MINER_STATION.equals(f.type()))) {
                miningCapacity++;
            }
        }
        if (currentDroids >= miningCapacity) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_DROID_NO_SLOT);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (ColonyCivilSimulator.HOME_BODY.equals(parsed)) {
            if (!stores.consumeItems(Items.MINER_DROID, 1)) {
                LocalisedText rejected = LocalisedText.of(TextKey.REJECT_DROID_NO_STOCK);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
            }
        } else {
            LocalForce remoteForce = currentForces.localForceAt(parsed).orElse(null);
            if (remoteForce == null || remoteForce.items().get(12) <= 0) {
                LocalisedText rejected = LocalisedText.of(TextKey.REJECT_DROID_NO_STOCK);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
            }
            currentForces = currentForces.updateLocalForce(parsed, lf -> adjustLocalItem(lf, 12, -1));
            syncForcesToDispatcher();
        }
        bodyDroids.put(parsed, currentDroids + 1);
        return new CommandDispatchResult.Applied("Deployed miner droid to " + bodyId, List.of("campaign"));
    }

    CommandDispatchResult setColonyTax(String bodyId, int taxRate) {
        lock.requireHeld();
        if (taxRate < 0 || taxRate > ColonyState.MAX_TAX_RATE) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET,
                    "Tax rate must be in 0.." + ColonyState.MAX_TAX_RATE + ", got " + taxRate);
        }
        BodyRef body = parseKnownBodyRef(bodyId).orElse(null);
        if (body == null || !currentPolitics.isOwnedByPlayer(body)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Body is not a player-owned colony: " + bodyId);
        }
        ColonyState colony = colonies.get(body);
        if (colony == null || !colony.founded()) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Colony is not founded: " + bodyId);
        }
        colony.setTaxRate(taxRate);
        return new CommandDispatchResult.Applied("Set tax rate on " + bodyId + " to " + taxRate, List.of("campaign"));
    }

    CommandDispatchResult openLocalActor(LocalActor actor) {
        lock.requireHeld();
        Objects.requireNonNull(actor, "actor");
        if (spaceLocal.pendingOffer().isPresent()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Close active Space Local dialogue before opening another");
        }
        if (!spaceLocal.isSelectable(actor)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Space Local actor is not available: " + actor);
        }
        spaceLocal.openActor(
                actor, hourSequence.date(), activeSpyTopicRaceNumbers(), isLeagueSystemsOpen(), currentPolitics);
        return new CommandDispatchResult.Applied("Opened Space Local dialogue with " + actor, List.of("campaign"));
    }

    CommandDispatchResult chooseLocalQuestion(int questionId) {
        lock.requireHeld();
        PendingLocalOffer current = spaceLocal.pendingOffer().orElse(null);
        if (current == null || current.replied()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No unanswered Space Local offer is active");
        }
        if (!current.questions().contains(questionId)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Question " + questionId + " is not admitted");
        }
        long beforeCredits = treasury.credits();
        SpaceLocalChoiceResult chosen =
                spaceLocal.chooseQuestion(questionId, treasury, hourSequence.date(), random, currentPolitics);
        if (testFaultAfterPaidDebit && treasury.credits() < beforeCredits) {
            testFaultAfterPaidDebit = false;
            throw new IllegalStateException("Injected internal failure after Space Local payment");
        }
        if (current.actor() == LocalActor.SPY && questionId == 8) {
            if (systemKnowledge.getOrDefault(Systems.MIRACH, SystemKnowledge.HIDDEN) == SystemKnowledge.HIDDEN) {
                systemKnowledge.put(Systems.MIRACH, SystemKnowledge.DISCOVERED);
            }
        } else if (current.actor() == LocalActor.SPY_HUNTER && questionId == 4) {
            hourSequence.armMirachRevealTimer(200);
        }
        return new CommandDispatchResult.Applied(
                "Chose Space Local question " + chosen.selectedQuestion() + " (reply " + chosen.replyLine() + ")",
                List.of("campaign"));
    }

    CommandDispatchResult acknowledgeLocalReply() {
        lock.requireHeld();
        PendingLocalOffer current = spaceLocal.pendingOffer().orElse(null);
        if (current == null || !current.replied()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No locked Space Local reply is awaiting acknowledgement");
        }
        spaceLocal.acknowledgeReply(activeSpyTopicRaceNumbers());
        return new CommandDispatchResult.Applied("Acknowledged Space Local reply", List.of("campaign"));
    }

    private Set<Integer> activeSpyTopicRaceNumbers() {
        if (currentPolitics == null) {
            return Set.of();
        }
        var active = new HashSet<Integer>();
        if (isFactionActiveForSpy(Factions.MORGRUL)
                && systemKnowledge
                        .getOrDefault(Systems.MIRACH, SystemKnowledge.HIDDEN)
                        .isOpen()) {
            active.add(3);
        }
        FactionRelation morgrulRelation = currentPolitics
                .faction(Factions.MORGRUL)
                .map(Politics.Faction::relation)
                .orElse(FactionRelation.ELIMINATED);
        if (morgrulRelation != FactionRelation.ELIMINATED) {
            if (isFactionActiveForSpy(Factions.KALL)) {
                active.add(4);
            }
            if (isFactionActiveForSpy(Factions.PHELONIAN)) {
                active.add(5);
            }
        }
        if (isFactionActiveForSpy(Factions.ERAN) && !isAntaresDestroyed()) {
            active.add(6);
        }
        if (isFactionActiveForSpy(Factions.LISONIAN)) {
            active.add(7);
        }
        if (isFactionActiveForSpy(Factions.UNDORLING)) {
            active.add(8);
        }
        if (isFactionActiveForSpy(Factions.HIRACHI)) {
            active.add(9);
        }
        if (isFactionActiveForSpy(Factions.DRUEDIAN)) {
            active.add(10);
        }
        if (isFactionActiveForSpy(Factions.EARTHLING)) {
            active.add(12);
        }
        return Set.copyOf(active);
    }

    private boolean isFactionActiveForSpy(FactionId factionId) {
        return currentPolitics
                .faction(factionId)
                .map(f -> f.relation().isActiveDiplomatically())
                .orElse(false);
    }

    private boolean isLeagueSystemsOpen() {
        return systemKnowledge
                        .getOrDefault(Systems.ORIONIS, SystemKnowledge.HIDDEN)
                        .isOpen()
                || systemKnowledge
                        .getOrDefault(Systems.LYRAE, SystemKnowledge.HIDDEN)
                        .isOpen();
    }

    CommandDispatchResult closeLocalDialogue() {
        lock.requireHeld();
        PendingLocalOffer current = spaceLocal.pendingOffer().orElse(null);
        if (current == null || current.replied()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cannot close without an unanswered Space Local menu");
        }
        spaceLocal.exitUnansweredMenu();
        return new CommandDispatchResult.Applied("Closed Space Local dialogue", List.of("campaign"));
    }

    private static CommandDispatchResult mapPlacementRefusal(PlacementOutcome outcome, String typeId) {
        RejectionReason reason = switch (outcome) {
            case NOT_MANUALLY_BUILDABLE, NO_BUILDER_HIRED, PREREQUISITE_NOT_MET, BUILDING_LIMIT_REACHED ->
                RejectionReason.WRONG_PHASE;
            case BODY_NOT_ELIGIBLE, TERRAIN_BLOCKED, SITE_OCCUPIED, INSUFFICIENT_FUNDS ->
                RejectionReason.INVALID_TARGET;
            case PLACED -> RejectionReason.NONE;
        };
        return new CommandDispatchResult.Rejected(reason, "Cannot place " + typeId + ": " + outcome);
    }

    private int countAllFinishedPoweredUniversities() {
        var university = Facilities.UNIVERSITY;
        int count = 0;
        for (var entry : facilityManager.entries()) {
            FacilityInstallation f = entry.value();
            if (university.equals(f.type())
                    && f.work().remaining() == 0
                    && f.operation().powered()) {
                count++;
            }
        }
        return count;
    }

    private SurfaceTerrain resolveSurfaceTerrain(BodyRef body, AdmittedMediaSet admittedMedia, boolean syntheticTest) {
        if (!syntheticTest && admittedMedia != null) {
            BodyDefinition def = catalogue.bodyByRef(body);
            var binding = def.mapBinding();
            Optional<AdmittedMember> mapMember = SurfaceMapAsset.tryOf(binding.surfaceCode(), binding.variant())
                    .flatMap(admittedMedia::findMember);
            if (mapMember.isPresent()) {
                return SurfaceTerrain.fromMapBytes(MediaAdmission.readVerifiedBytes(admittedMedia, mapMember.get()));
            }
        }
        // Synthetic fallback 64x40 grid leaves play cells clear and keeps (64, 40) blocked tile 12 for testing.
        byte[] tiles = new byte[64 * 40];
        tiles[(40 * 64) - 1] = 12;
        return SurfaceTerrain.fromGrid(64, 40, tiles);
    }

    private Optional<BodyRef> parseKnownBodyRef(String rawBodyId) {
        try {
            BodyRef ref = BodyRef.parseTaggedKey(rawBodyId);
            if (Systems.ANTARES.equals(ref.system()) && isAntaresAnnihilated()) {
                return Optional.empty();
            }
            boolean present = colonies.containsKey(ref)
                    || currentUniverseKnowledge().knownBodies().stream()
                            .anyMatch(bk -> bk.body().equals(ref));
            return present ? Optional.of(ref) : Optional.empty();
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    private static Optional<EntityId> parseFacilityId(String raw) {
        if (raw == null || !raw.startsWith(FACILITY_PREFIX)) {
            return Optional.empty();
        }
        try {
            long seq = EntityId.parseSequence(raw.substring(FACILITY_PREFIX.length()));
            return Optional.of(EntityId.of(EntityKind.FACILITY, seq));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    void onOpenFleetControl() {
        lock.requireHeld();
        groupRenameActive = false;
        activeFleetListMode = FleetListMode.MOBILE;
        ensureActiveSelectionForListMode();
    }

    CommandDispatchResult openCargoManifest() {
        lock.requireHeld();
        groupRenameActive = false;
        if (!currentForces.fleetAccess()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet cargo screen requires fleet access to be unlocked");
        }
        if (activeFleetListMode != FleetListMode.MOBILE
                || resolveSelectedMobileFleet().isEmpty()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cargo Manifest requires a selected mobile fleet group");
        }
        PlayerFleet fleet = resolveSelectedMobileFleet().orElseThrow().value();
        if (fleet.kind() != FleetKind.TRADE && fleet.kind() != FleetKind.PIRATE) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cargo Manifest requires a Trade or Pirate fleet group");
        }
        return new CommandDispatchResult.Applied("Opened Cargo Manifest", List.of("navigation"));
    }

    CommandDispatchResult openGroupComposition(boolean planetForceMode) {
        lock.requireHeld();
        groupRenameActive = false;
        if (planetForceMode) {
            activeFleetListMode = FleetListMode.LOCAL;
            ensureActiveSelectionForListMode();
            if (resolveSelectedPlanetForce().isEmpty()) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "No stationed planet force available to inspect");
            }
            return new CommandDispatchResult.Applied("Opened Planet Force Composition", List.of("navigation"));
        }
        activeFleetListMode = FleetListMode.MOBILE;
        ensureActiveSelectionForListMode();
        if (resolveSelectedMobileFleet().isEmpty()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No mobile fleet group selected to inspect");
        }
        return new CommandDispatchResult.Applied("Opened Mobile Group Composition", List.of("navigation"));
    }

    CommandDispatchResult selectFleetListMode(FleetListMode listMode) {
        lock.requireHeld();
        Objects.requireNonNull(listMode, "listMode");
        groupRenameActive = false;
        activeFleetListMode = listMode;
        ensureActiveSelectionForListMode();
        return new CommandDispatchResult.Applied(
                "Selected fleet list mode " + listMode.name().toLowerCase(Locale.ROOT), List.of("campaign"));
    }

    CommandDispatchResult selectFleetGroup(String fleetIdRaw, NavigationScreen screen) {
        lock.requireHeld();
        groupRenameActive = false;
        if (activeFleetListMode == FleetListMode.MOBILE) {
            EntityId parsed = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
            OrderedEntityRegistry.Entry<PlayerFleet> fleetEntry =
                    parsed != null ? currentForces.playerFleet(parsed).orElse(null) : null;
            if (fleetEntry == null) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
            }
            if (screen == NavigationScreen.TRADE_ROUTE_INSPECTOR
                    && fleetEntry.value().kind() != FleetKind.TRADE) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET, "Trade Route Inspector can only select Trade fleet groups");
            }
            selectedMobileFleetId = parsed.sequenceDecimal();
            return new CommandDispatchResult.Applied(
                    "Selected mobile fleet group " + selectedMobileFleetId, List.of("campaign"));
        }
        EntityId parsed = parseEntityId(EntityKind.LOCAL_FORCE, fleetIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<LocalForce> local =
                parsed != null ? findLocalForce(parsed).orElse(null) : null;
        if (local == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown planet force: " + fleetIdRaw);
        }
        if (screen == NavigationScreen.TRADE_ROUTE_INSPECTOR) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Trade Route Inspector can only select Trade fleet groups");
        }
        selectedPlanetForceId = parsed.sequenceDecimal();
        return new CommandDispatchResult.Applied("Selected planet force " + selectedPlanetForceId, List.of("campaign"));
    }

    CommandDispatchResult openNewFleetEditor() {
        lock.requireHeld();
        groupRenameActive = false;
        Optional<FleetKind> firstKind = currentForces.firstUnlockedKind();
        if (!currentForces.fleetAccess() || firstKind.isEmpty()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet creation is not yet unlocked");
        }
        if (currentForces.playerFleets().size() >= PlayerFleet.MAX_PLAYER_FLEETS) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Maximum player fleet count reached (" + PlayerFleet.MAX_PLAYER_FLEETS + ")");
        }
        newFleetEditorOpen = true;
        newFleetEditorName = PlayerFleet.DEFAULT_NEW_GROUP_NAME;
        newFleetEditorKind = firstKind.orElseThrow();
        return new CommandDispatchResult.Applied("Opened New Fleet Group editor", List.of("navigation"));
    }

    CommandDispatchResult cancelNewFleetEditor() {
        lock.requireHeld();
        if (!newFleetEditorOpen) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "New Fleet Group editor is not open");
        }
        newFleetEditorOpen = false;
        return new CommandDispatchResult.Applied("Cancelled New Fleet Group editor", List.of("navigation"));
    }

    CommandDispatchResult setNewFleetEditorName(String name) {
        lock.requireHeld();
        if (!newFleetEditorOpen) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "New Fleet Group editor is not open");
        }
        if (name.length() > PlayerFleet.MAX_CREATE_NAME_LENGTH) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET,
                    "New fleet name must be at most " + PlayerFleet.MAX_CREATE_NAME_LENGTH + " characters");
        }
        for (int i = 0; i < name.length(); i++) {
            if (!PlayerFleet.isAllowedNameChar(name.charAt(i))) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET, "New fleet name permits only spaces, letters, and digits");
            }
        }
        newFleetEditorName = name;
        return new CommandDispatchResult.Applied("Updated staged group name", List.of("campaign"));
    }

    CommandDispatchResult cycleNewFleetEditorKind() {
        lock.requireHeld();
        if (!newFleetEditorOpen) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "New Fleet Group editor is not open");
        }
        newFleetEditorKind = currentForces.nextUnlockedKind(newFleetEditorKind);
        return new CommandDispatchResult.Applied(
                "Selected staged group kind " + newFleetEditorKind.key(), List.of("campaign"));
    }

    CommandDispatchResult commitNewFleetGroup() {
        lock.requireHeld();
        if (!newFleetEditorOpen) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "New Fleet Group editor is not open");
        }
        if (newFleetEditorName.isBlank()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Fleet group name cannot be blank");
        }
        try {
            PlayerFleet.validateFleetName(newFleetEditorName, PlayerFleet.MAX_CREATE_NAME_LENGTH);
        } catch (IllegalArgumentException ex) {
            return new CommandDispatchResult.Rejected(RejectionReason.INVALID_TARGET, ex.getMessage());
        }
        if (currentForces.playerFleets().size() >= PlayerFleet.MAX_PLAYER_FLEETS) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Maximum player fleet count reached (" + PlayerFleet.MAX_PLAYER_FLEETS + ")");
        }
        if (!currentForces.isKindUnlocked(newFleetEditorKind)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Selected group kind is not unlocked");
        }
        Forces.CreatedFleet created =
                currentForces.createPlayerFleet(newFleetEditorName, newFleetEditorKind, ColonyCivilSimulator.HOME_BODY);
        currentForces = created.forces();
        syncForcesToDispatcher();
        activeFleetListMode = FleetListMode.MOBILE;
        selectedMobileFleetId = created.created().id().sequenceDecimal();
        newFleetEditorOpen = false;
        return new CommandDispatchResult.Applied(
                "Created mobile fleet group " + newFleetEditorName, List.of("campaign", "navigation"));
    }

    CommandDispatchResult beginGroupRename() {
        lock.requireHeld();
        boolean eligible = switch (activeFleetListMode) {
            case MOBILE -> resolveSelectedMobileFleet().isPresent();
            case LOCAL -> resolveSelectedPlanetForce().isPresent();
        };
        if (!eligible) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Renaming requires a selected fleet group or planet force");
        }
        groupRenameActive = true;
        return new CommandDispatchResult.Applied("Activated inline group rename", List.of("campaign"));
    }

    CommandDispatchResult renameFleetGroup(String fleetIdRaw, String newName) {
        lock.requireHeld();
        if (newName.isBlank()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Fleet group name cannot be blank");
        }
        try {
            PlayerFleet.validateFleetName(newName, PlayerFleet.MAX_RENAME_LENGTH);
        } catch (IllegalArgumentException ex) {
            return new CommandDispatchResult.Rejected(RejectionReason.INVALID_TARGET, ex.getMessage());
        }
        if (activeFleetListMode == FleetListMode.MOBILE) {
            EntityId parsed = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
            if (parsed == null || currentForces.playerFleet(parsed).isEmpty()) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
            }
            currentForces = currentForces.updatePlayerFleet(
                    parsed,
                    f -> new PlayerFleet(
                            newName,
                            f.kind(),
                            f.status(),
                            f.target(),
                            f.leg1Work(),
                            f.jumpWork(),
                            f.leg2Work(),
                            f.composition(),
                            f.cargo()));
        } else {
            EntityId parsed = parseEntityId(EntityKind.LOCAL_FORCE, fleetIdRaw).orElse(null);
            OrderedEntityRegistry.Entry<LocalForce> entry =
                    parsed != null ? findLocalForce(parsed).orElse(null) : null;
            if (entry == null) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET, "Unknown planet force: " + fleetIdRaw);
            }
            currentForces = currentForces.updateLocalForce(
                    entry.value().body(),
                    lf -> new LocalForce(
                            lf.body(), newName, lf.units(), lf.weapons(), lf.capacityThousands(), lf.items()));
        }
        syncForcesToDispatcher();
        groupRenameActive = false;
        return new CommandDispatchResult.Applied("Renamed fleet group to " + newName, List.of("campaign"));
    }

    CommandDispatchResult endGroupRename() {
        lock.requireHeld();
        if (!groupRenameActive) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Inline group rename is not active");
        }
        groupRenameActive = false;
        return new CommandDispatchResult.Applied("Ended inline group rename", List.of("campaign"));
    }

    CommandDispatchResult adjustGroupUnit(String fleetIdRaw, FleetEquipmentCategory category, int shipSlot, int delta) {
        lock.requireHeld();
        Objects.requireNonNull(category, "category");
        groupRenameActive = false;
        if (activeFleetListMode == FleetListMode.LOCAL) {
            return adjustLocalForceUnit(fleetIdRaw, category, shipSlot, delta);
        }
        EntityId fleetId = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<PlayerFleet> entry =
                fleetId != null ? currentForces.playerFleet(fleetId).orElse(null) : null;
        if (entry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
        }
        PlayerFleet fleet = entry.value();
        if (fleet.status() != FleetStatus.DOCKED) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet must be docked to transfer units");
        }
        BodyRef body = fleet.requireTargetBody();
        ColonyState colony = colonies.get(body);
        if (!currentPolitics.isOwnedByPlayer(body) || colony == null || !colony.founded()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Transfers require a founded player-owned colony");
        }
        if (!fleet.kind().usesCategory(category)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET,
                    "Category " + category + " is not valid for group kind "
                            + fleet.kind().key());
        }
        List<EquipmentSlotSpec> specs = FleetEquipmentTables.unitSlots(category);
        if (shipSlot < 0 || shipSlot >= specs.size()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Ship slot out of bounds for category " + category);
        }
        EquipmentSlotSpec shipSpec = specs.get(shipSlot);
        if (technology.knowledge(shipSpec.productId()) == ResearchKnowledge.UNKNOWN) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Unit class is not yet known: " + shipSpec.productId().value());
        }
        boolean atHome = ColonyCivilSimulator.HOME_BODY.equals(body);
        if (!atHome && shipSpec.remoteStockIndex() == 0) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "This ship class can only be transferred at the homeworld");
        }
        int physicalRow = FleetEquipmentTables.physicalRow(fleet.kind(), category);
        FleetUnitSlot currentSlot = fleet.composition().slot(physicalRow, shipSlot);
        int currentCount = currentSlot.count();
        LocalForce remoteForce = (!atHome) ? currentForces.localForceAt(body).orElse(null) : null;
        if (!atHome && remoteForce == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Remote planet force unavailable at " + body.taggedKey());
        }
        int remoteShipItemIdx = shipSpec.remoteStockIndex() - 1;

        if (delta > 0) {
            if (currentCount + delta > FleetUnitSlot.MAX_MANUAL_ASSIGNMENT) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE,
                        "Cannot assign more than " + FleetUnitSlot.MAX_MANUAL_ASSIGNMENT + " units per slot");
            }
            if (atHome) {
                if (!stores.consumeItems(shipSpec.itemId(), delta)) {
                    return new CommandDispatchResult.Rejected(
                            RejectionReason.WRONG_PHASE,
                            "Insufficient home stock for " + shipSpec.itemId().value());
                }
            } else {
                int avail = remoteForce.items().get(remoteShipItemIdx);
                if (avail < delta) {
                    return new CommandDispatchResult.Rejected(
                            RejectionReason.WRONG_PHASE,
                            "Insufficient planet force stock for "
                                    + shipSpec.itemId().value());
                }
                currentForces =
                        currentForces.updateLocalForce(body, lf -> adjustLocalItem(lf, remoteShipItemIdx, -delta));
            }
            FleetUnitSlot nextSlot = currentSlot.withCount(currentCount + delta);
            currentForces =
                    currentForces.updatePlayerFleet(fleetId, f -> replaceSlot(f, physicalRow, shipSlot, nextSlot));
            syncForcesToDispatcher();
            return new CommandDispatchResult.Applied(
                    "Added " + delta + " " + shipSpec.itemId().value(), List.of("campaign"));
        }

        int removeCount = -delta;
        if (currentCount < removeCount) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cannot remove more units than assigned in slot");
        }
        int newCount = currentCount - removeCount;
        List<EquipmentSlotSpec> attSpecs = FleetEquipmentTables.attachmentSlots(fleet.kind(), category);
        int[] nextAtts = {
            currentSlot.attachment0(), currentSlot.attachment1(), currentSlot.attachment2(), currentSlot.attachment3()
        };
        int[] returnedAtts = new int[FleetUnitSlot.ATTACHMENT_SLOTS];
        for (int w = 0; w < attSpecs.size(); w++) {
            int maxCap = FleetEquipmentTables.perUnitCapacity(category, shipSlot, w) * newCount;
            if (nextAtts[w] > maxCap) {
                returnedAtts[w] = nextAtts[w] - maxCap;
                nextAtts[w] = maxCap;
            }
        }
        if (fleet.kind() == FleetKind.CARRIER) {
            int total = nextAtts[0] + nextAtts[1] + nextAtts[2] + nextAtts[3];
            for (int w = attSpecs.size() - 1; w >= 0 && total > newCount; w--) {
                int excess = Math.min(nextAtts[w], total - newCount);
                nextAtts[w] -= excess;
                returnedAtts[w] += excess;
                total -= excess;
            }
        }
        if (!atHome) {
            var remoteDeltas = new LinkedHashMap<Integer, Integer>();
            remoteDeltas.put(remoteShipItemIdx, removeCount);
            for (int w = 0; w < attSpecs.size(); w++) {
                if (returnedAtts[w] > 0 && attSpecs.get(w).remoteStockIndex() > 0) {
                    remoteDeltas.merge(attSpecs.get(w).remoteStockIndex() - 1, returnedAtts[w], Integer::sum);
                }
            }
            for (var deltaEntry : remoteDeltas.entrySet()) {
                long updatedCount = (long) remoteForce.items().get(deltaEntry.getKey()) + (long) deltaEntry.getValue();
                if (updatedCount > FleetUnitSlot.MAX_WORD_VALUE) {
                    return new CommandDispatchResult.Rejected(
                            RejectionReason.WRONG_PHASE, "Planet store capacity exceeded");
                }
            }
            currentForces = currentForces.updateLocalForce(body, lf -> {
                LocalForce nextLf = lf;
                for (var deltaEntry : remoteDeltas.entrySet()) {
                    nextLf = adjustLocalItem(nextLf, deltaEntry.getKey(), deltaEntry.getValue());
                }
                return nextLf;
            });
        } else {
            stores.addItems(shipSpec.itemId(), removeCount);
            for (int w = 0; w < attSpecs.size(); w++) {
                if (returnedAtts[w] > 0) {
                    stores.addItems(attSpecs.get(w).itemId(), returnedAtts[w]);
                }
            }
        }
        FleetUnitSlot nextSlot = new FleetUnitSlot(newCount, nextAtts[0], nextAtts[1], nextAtts[2], nextAtts[3]);
        currentForces = currentForces.updatePlayerFleet(fleetId, f -> replaceSlot(f, physicalRow, shipSlot, nextSlot));
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied(
                "Removed " + removeCount + " " + shipSpec.itemId().value(), List.of("campaign"));
    }

    CommandDispatchResult adjustGroupAttachment(
            String fleetIdRaw, FleetEquipmentCategory category, int shipSlot, int weaponSlot, int delta) {
        lock.requireHeld();
        Objects.requireNonNull(category, "category");
        groupRenameActive = false;
        if (activeFleetListMode == FleetListMode.LOCAL) {
            return adjustLocalForceAttachment(fleetIdRaw, category, shipSlot, weaponSlot, delta);
        }
        EntityId fleetId = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<PlayerFleet> entry =
                fleetId != null ? currentForces.playerFleet(fleetId).orElse(null) : null;
        if (entry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
        }
        PlayerFleet fleet = entry.value();
        if (fleet.status() != FleetStatus.DOCKED) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet must be docked to transfer attachments");
        }
        BodyRef body = fleet.requireTargetBody();
        ColonyState colony = colonies.get(body);
        if (!currentPolitics.isOwnedByPlayer(body) || colony == null || !colony.founded()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Transfers require a founded player-owned colony");
        }
        if (!fleet.kind().usesCategory(category)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET,
                    "Category " + category + " is not valid for group kind "
                            + fleet.kind().key());
        }
        List<EquipmentSlotSpec> unitSpecs = FleetEquipmentTables.unitSlots(category);
        if (shipSlot < 0 || shipSlot >= unitSpecs.size()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Ship slot out of bounds for category " + category);
        }
        List<EquipmentSlotSpec> attSpecs = FleetEquipmentTables.attachmentSlots(fleet.kind(), category);
        if (weaponSlot < 0 || weaponSlot >= attSpecs.size()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Attachment slot out of bounds for category " + category);
        }
        EquipmentSlotSpec shipSpec = unitSpecs.get(shipSlot);
        EquipmentSlotSpec attSpec = attSpecs.get(weaponSlot);
        if (technology.knowledge(shipSpec.productId()) == ResearchKnowledge.UNKNOWN
                || technology.knowledge(attSpec.productId()) == ResearchKnowledge.UNKNOWN) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Both hull and attachment must be known before transferring");
        }
        int perUnitCap = FleetEquipmentTables.perUnitCapacity(category, shipSlot, weaponSlot);
        if (perUnitCap <= 0) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "This unit class does not carry that attachment");
        }
        boolean atHome = ColonyCivilSimulator.HOME_BODY.equals(body);
        if (!atHome && attSpec.remoteStockIndex() == 0) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "This attachment can only be transferred at the homeworld");
        }
        int physicalRow = FleetEquipmentTables.physicalRow(fleet.kind(), category);
        FleetUnitSlot currentSlot = fleet.composition().slot(physicalRow, shipSlot);
        int currentAtt = currentSlot.attachment(weaponSlot);
        LocalForce remoteForce = (!atHome) ? currentForces.localForceAt(body).orElse(null) : null;
        if (!atHome && remoteForce == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Remote planet force unavailable at " + body.taggedKey());
        }
        int remoteAttItemIdx = attSpec.remoteStockIndex() - 1;

        if (delta > 0) {
            if (currentSlot.count() == 0) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Assign ships before equipping attachments");
            }
            int maxSlotCap = perUnitCap * currentSlot.count();
            if ((long) currentAtt + (long) delta > maxSlotCap) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Attachment slot capacity exceeded");
            }
            if (fleet.kind() == FleetKind.CARRIER
                    && (long) currentSlot.totalAttachments() + (long) delta > currentSlot.count()) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Carrier payload capacity exceeded");
            }
            if (atHome) {
                if (!stores.consumeItems(attSpec.itemId(), delta)) {
                    return new CommandDispatchResult.Rejected(
                            RejectionReason.WRONG_PHASE,
                            "Insufficient home stock for " + attSpec.itemId().value());
                }
            } else {
                int avail = remoteForce.items().get(remoteAttItemIdx);
                if (avail < delta) {
                    return new CommandDispatchResult.Rejected(
                            RejectionReason.WRONG_PHASE,
                            "Insufficient remote item stock for "
                                    + attSpec.itemId().value());
                }
                currentForces =
                        currentForces.updateLocalForce(body, lf -> adjustLocalItem(lf, remoteAttItemIdx, -delta));
            }
            FleetUnitSlot nextSlot = currentSlot.withAttachment(weaponSlot, currentAtt + delta);
            currentForces =
                    currentForces.updatePlayerFleet(fleetId, f -> replaceSlot(f, physicalRow, shipSlot, nextSlot));
            syncForcesToDispatcher();
            return new CommandDispatchResult.Applied(
                    "Equipped " + delta + " " + attSpec.itemId().value(), List.of("campaign"));
        }

        int removeAtt = -delta;
        if (currentAtt < removeAtt) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cannot remove more attachments than equipped");
        }
        if (!atHome
                && (long) remoteForce.items().get(remoteAttItemIdx) + (long) removeAtt > FleetUnitSlot.MAX_WORD_VALUE) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Planet store capacity exceeded");
        }
        FleetUnitSlot nextSlot = currentSlot.withAttachment(weaponSlot, currentAtt - removeAtt);
        if (atHome) {
            stores.addItems(attSpec.itemId(), removeAtt);
        } else {
            currentForces =
                    currentForces.updateLocalForce(body, lf -> adjustLocalItem(lf, remoteAttItemIdx, removeAtt));
        }
        currentForces = currentForces.updatePlayerFleet(fleetId, f -> replaceSlot(f, physicalRow, shipSlot, nextSlot));
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied(
                "Detached " + removeAtt + " " + attSpec.itemId().value(), List.of("campaign"));
    }

    private CommandDispatchResult adjustLocalForceUnit(
            String forceIdRaw, FleetEquipmentCategory category, int shipSlot, int delta) {
        EntityId forceId = parseEntityId(EntityKind.LOCAL_FORCE, forceIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<LocalForce> entry =
                forceId != null ? findLocalForce(forceId).orElse(null) : null;
        if (entry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown planet force: " + forceIdRaw);
        }
        if (category != FleetEquipmentCategory.SPACE_SHIPS && category != FleetEquipmentCategory.GROUND_UNITS) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET,
                    "Category " + category + " is not valid for stationed planet force");
        }
        LocalForce local = entry.value();
        BodyRef body = local.body();
        ColonyState colony = colonies.get(body);
        if (!currentPolitics.isOwnedByPlayer(body) || colony == null || !colony.founded()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Transfers require a founded player-owned colony");
        }
        List<EquipmentSlotSpec> specs = FleetEquipmentTables.unitSlots(category);
        if (shipSlot < 0 || shipSlot >= specs.size()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Ship slot out of bounds for category " + category);
        }
        EquipmentSlotSpec shipSpec = specs.get(shipSlot);
        if (technology.knowledge(shipSpec.productId()) == ResearchKnowledge.UNKNOWN) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Unit class is not yet known: " + shipSpec.productId().value());
        }
        boolean atHome = ColonyCivilSimulator.HOME_BODY.equals(body);
        if (!atHome && shipSpec.remoteStockIndex() == 0) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "This unit class can only be transferred at the homeworld");
        }
        UnitClass unitClass = category == FleetEquipmentCategory.SPACE_SHIPS
                ? FleetEquipmentTables.spaceClasses().get(shipSlot)
                : FleetEquipmentTables.groundClasses().get(shipSlot);
        int currentCount = local.units().counts().getOrDefault(unitClass, 0);
        int remoteShipItemIdx = shipSpec.remoteStockIndex() - 1;

        if (delta > 0) {
            if (currentCount + delta > FleetUnitSlot.MAX_MANUAL_ASSIGNMENT) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE,
                        "Cannot assign more than " + FleetUnitSlot.MAX_MANUAL_ASSIGNMENT + " units per slot");
            }
            if (atHome) {
                if (!stores.consumeItems(shipSpec.itemId(), delta)) {
                    return new CommandDispatchResult.Rejected(
                            RejectionReason.WRONG_PHASE,
                            "Insufficient home stock for " + shipSpec.itemId().value());
                }
            } else {
                int avail = local.items().get(remoteShipItemIdx);
                if (avail < delta) {
                    return new CommandDispatchResult.Rejected(
                            RejectionReason.WRONG_PHASE,
                            "Insufficient planet force stock for "
                                    + shipSpec.itemId().value());
                }
            }
            int nextCount = currentCount + delta;
            currentForces = currentForces.updateLocalForce(body, lf -> {
                LocalForce next = replaceLocalUnitCount(lf, unitClass, nextCount);
                return atHome ? next : adjustLocalItem(next, remoteShipItemIdx, -delta);
            });
            syncForcesToDispatcher();
            return new CommandDispatchResult.Applied(
                    "Added " + delta + " " + shipSpec.itemId().value(), List.of("campaign"));
        }

        int removeCount = -delta;
        if (currentCount < removeCount) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cannot remove more units than stationed in slot");
        }
        int newCount = currentCount - removeCount;
        List<EquipmentSlotSpec> attSpecs = FleetEquipmentTables.planetForceAttachmentSlots(category);
        List<Integer> curWeapons = local.weapons().countsFor(unitClass);
        int[] nextWeapons = {curWeapons.get(0), curWeapons.get(1), curWeapons.get(2), curWeapons.get(3)};
        int[] returnedAtts = new int[FleetUnitSlot.ATTACHMENT_SLOTS];
        for (int w = 0; w < attSpecs.size(); w++) {
            int maxCap = FleetEquipmentTables.perUnitCapacity(category, shipSlot, w) * newCount;
            if (nextWeapons[w] > maxCap) {
                returnedAtts[w] = nextWeapons[w] - maxCap;
                nextWeapons[w] = maxCap;
            }
        }
        if (!atHome) {
            var remoteDeltas = new LinkedHashMap<Integer, Integer>();
            remoteDeltas.put(remoteShipItemIdx, removeCount);
            for (int w = 0; w < attSpecs.size(); w++) {
                if (returnedAtts[w] > 0 && attSpecs.get(w).remoteStockIndex() > 0) {
                    remoteDeltas.merge(attSpecs.get(w).remoteStockIndex() - 1, returnedAtts[w], Integer::sum);
                }
            }
            for (var deltaEntry : remoteDeltas.entrySet()) {
                long updatedCount = (long) local.items().get(deltaEntry.getKey()) + (long) deltaEntry.getValue();
                if (updatedCount > FleetUnitSlot.MAX_WORD_VALUE) {
                    return new CommandDispatchResult.Rejected(
                            RejectionReason.WRONG_PHASE, "Planet store capacity exceeded");
                }
            }
            currentForces = currentForces.updateLocalForce(body, lf -> {
                LocalForce updated = replaceLocalUnitAndWeapons(lf, unitClass, newCount, nextWeapons);
                for (var deltaEntry : remoteDeltas.entrySet()) {
                    updated = adjustLocalItem(updated, deltaEntry.getKey(), deltaEntry.getValue());
                }
                return updated;
            });
        } else {
            stores.addItems(shipSpec.itemId(), removeCount);
            for (int w = 0; w < attSpecs.size(); w++) {
                if (returnedAtts[w] > 0) {
                    stores.addItems(attSpecs.get(w).itemId(), returnedAtts[w]);
                }
            }
            currentForces = currentForces.updateLocalForce(
                    body, lf -> replaceLocalUnitAndWeapons(lf, unitClass, newCount, nextWeapons));
        }
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied(
                "Removed " + removeCount + " " + shipSpec.itemId().value(), List.of("campaign"));
    }

    private CommandDispatchResult adjustLocalForceAttachment(
            String forceIdRaw, FleetEquipmentCategory category, int shipSlot, int weaponSlot, int delta) {
        EntityId forceId = parseEntityId(EntityKind.LOCAL_FORCE, forceIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<LocalForce> entry =
                forceId != null ? findLocalForce(forceId).orElse(null) : null;
        if (entry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown planet force: " + forceIdRaw);
        }
        if (category != FleetEquipmentCategory.SPACE_SHIPS && category != FleetEquipmentCategory.GROUND_UNITS) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET,
                    "Category " + category + " is not valid for stationed planet force");
        }
        LocalForce local = entry.value();
        BodyRef body = local.body();
        ColonyState colony = colonies.get(body);
        if (!currentPolitics.isOwnedByPlayer(body) || colony == null || !colony.founded()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Transfers require a founded player-owned colony");
        }
        List<EquipmentSlotSpec> unitSpecs = FleetEquipmentTables.unitSlots(category);
        if (shipSlot < 0 || shipSlot >= unitSpecs.size()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Ship slot out of bounds for category " + category);
        }
        List<EquipmentSlotSpec> attSpecs = FleetEquipmentTables.planetForceAttachmentSlots(category);
        if (weaponSlot < 0 || weaponSlot >= attSpecs.size()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Attachment slot out of bounds for category " + category);
        }
        EquipmentSlotSpec shipSpec = unitSpecs.get(shipSlot);
        EquipmentSlotSpec attSpec = attSpecs.get(weaponSlot);
        if (technology.knowledge(shipSpec.productId()) == ResearchKnowledge.UNKNOWN
                || technology.knowledge(attSpec.productId()) == ResearchKnowledge.UNKNOWN) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Both hull and attachment must be known before transferring");
        }
        int perUnitCap = FleetEquipmentTables.perUnitCapacity(category, shipSlot, weaponSlot);
        if (perUnitCap <= 0) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "This unit class does not carry that attachment");
        }
        boolean atHome = ColonyCivilSimulator.HOME_BODY.equals(body);
        if (!atHome && attSpec.remoteStockIndex() == 0) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "This attachment can only be transferred at the homeworld");
        }
        UnitClass unitClass = category == FleetEquipmentCategory.SPACE_SHIPS
                ? FleetEquipmentTables.spaceClasses().get(shipSlot)
                : FleetEquipmentTables.groundClasses().get(shipSlot);
        int unitCount = local.units().counts().getOrDefault(unitClass, 0);
        List<Integer> curWeapons = local.weapons().countsFor(unitClass);
        int currentAtt = curWeapons.get(weaponSlot);
        int remoteAttItemIdx = attSpec.remoteStockIndex() - 1;

        if (delta > 0) {
            if (unitCount == 0) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Assign units before equipping attachments");
            }
            int maxSlotCap = perUnitCap * unitCount;
            if ((long) currentAtt + (long) delta > maxSlotCap) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Attachment slot capacity exceeded");
            }
            if (atHome) {
                if (!stores.consumeItems(attSpec.itemId(), delta)) {
                    return new CommandDispatchResult.Rejected(
                            RejectionReason.WRONG_PHASE,
                            "Insufficient home stock for " + attSpec.itemId().value());
                }
            } else {
                int avail = local.items().get(remoteAttItemIdx);
                if (avail < delta) {
                    return new CommandDispatchResult.Rejected(
                            RejectionReason.WRONG_PHASE,
                            "Insufficient remote item stock for "
                                    + attSpec.itemId().value());
                }
            }
            int[] nextWeapons = {curWeapons.get(0), curWeapons.get(1), curWeapons.get(2), curWeapons.get(3)};
            nextWeapons[weaponSlot] = currentAtt + delta;
            currentForces = currentForces.updateLocalForce(body, lf -> {
                LocalForce next = replaceLocalUnitAndWeapons(lf, unitClass, unitCount, nextWeapons);
                return atHome ? next : adjustLocalItem(next, remoteAttItemIdx, -delta);
            });
            syncForcesToDispatcher();
            return new CommandDispatchResult.Applied(
                    "Equipped " + delta + " " + attSpec.itemId().value(), List.of("campaign"));
        }

        int removeAtt = -delta;
        if (currentAtt < removeAtt) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cannot remove more attachments than equipped");
        }
        if (!atHome && (long) local.items().get(remoteAttItemIdx) + (long) removeAtt > FleetUnitSlot.MAX_WORD_VALUE) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Planet store capacity exceeded");
        }
        int[] nextWeapons = {curWeapons.get(0), curWeapons.get(1), curWeapons.get(2), curWeapons.get(3)};
        nextWeapons[weaponSlot] = currentAtt - removeAtt;
        if (atHome) {
            stores.addItems(attSpec.itemId(), removeAtt);
            currentForces = currentForces.updateLocalForce(
                    body, lf -> replaceLocalUnitAndWeapons(lf, unitClass, unitCount, nextWeapons));
        } else {
            currentForces = currentForces.updateLocalForce(body, lf -> {
                LocalForce updated = replaceLocalUnitAndWeapons(lf, unitClass, unitCount, nextWeapons);
                return adjustLocalItem(updated, remoteAttItemIdx, removeAtt);
            });
        }
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied(
                "Detached " + removeAtt + " " + attSpec.itemId().value(), List.of("campaign"));
    }

    private static LocalForce replaceLocalUnitCount(LocalForce lf, UnitClass unitClass, int newCount) {
        var nextCounts = new EnumMap<UnitClass, Integer>(lf.units().counts());
        nextCounts.put(unitClass, newCount);
        return new LocalForce(
                lf.body(), lf.name(), new UnitCounts(nextCounts), lf.weapons(), lf.capacityThousands(), lf.items());
    }

    private static LocalForce replaceLocalUnitAndWeapons(
            LocalForce lf, UnitClass unitClass, int newCount, int[] weapons) {
        var nextCounts = new EnumMap<UnitClass, Integer>(lf.units().counts());
        nextCounts.put(unitClass, newCount);
        var nextWeapons = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
        for (UnitClass uc : UNIT_CLASSES) {
            nextWeapons.put(
                    uc,
                    uc == unitClass
                            ? List.of(weapons[0], weapons[1], weapons[2], weapons[3])
                            : lf.weapons().countsFor(uc));
        }
        return new LocalForce(
                lf.body(),
                lf.name(),
                new UnitCounts(nextCounts),
                new UnitWeapons(nextWeapons),
                lf.capacityThousands(),
                lf.items());
    }

    CommandDispatchResult disbandFleetGroup(String fleetIdRaw) {
        lock.requireHeld();
        groupRenameActive = false;
        EntityId fleetId = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
        if (fleetId == null || currentForces.playerFleet(fleetId).isEmpty()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
        }
        if (!currentForces.canManuallyDisband(fleetId, currentPolitics, colonies)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Group must be docked at a founded colony and completely empty to disband");
        }
        logRouteInterruption(fleetId, LocalisedText.of(TextKey.ROUTE_REASON_DISBANDED));
        currentForces = currentForces.disbandPlayerFleet(fleetId);
        syncForcesToDispatcher();
        reconcileFleetSelections();
        return new CommandDispatchResult.Applied("Disbanded fleet group " + fleetIdRaw, List.of("campaign"));
    }

    private void logRouteInterruption(EntityId fleetId, LocalisedText reason) {
        if (frozenImprovements.isEnabled(Improvement.TRADE_ROUTES)) {
            currentForces.tradeRouteOf(fleetId).ifPresent(route -> {
                String name =
                        currentForces.playerFleet(fleetId).orElseThrow().value().name();
                hourSequence.appendTradeRouteEndedLog(name, route.currentTarget(), reason);
            });
        }
    }

    CommandDispatchResult toggleFleetLaunchOrDock(String fleetIdRaw) {
        lock.requireHeld();
        groupRenameActive = false;
        EntityId fleetId = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<PlayerFleet> entry =
                fleetId != null ? currentForces.playerFleet(fleetId).orElse(null) : null;
        if (entry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
        }
        PlayerFleet fleet = entry.value();
        if (fleet.status() != FleetStatus.DOCKED && fleet.status() != FleetStatus.ORBITING) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet cannot launch or dock while in transit");
        }
        if (Surfaces.GASEOUS.equals(
                catalogue.bodyByRef(fleet.requireTargetBody()).surfaceProfile())) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Cannot land on or launch from a gaseous planet");
        }
        BodyRef fleetBody = fleet.requireTargetBody();
        if (fleet.kind() == FleetKind.CARRIER && !ColonyCivilSimulator.HOME_BODY.equals(fleetBody)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Satellite carriers can only land on your main planet");
        }
        if (!FleetEquipmentTables.hasFlightCapableShip(fleet)) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_LAUNCH_NO_SHIPS);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        FleetStatus nextStatus = fleet.status() == FleetStatus.DOCKED ? FleetStatus.ORBITING : FleetStatus.DOCKED;
        reconnaissance.grantInfoCapped(fleetBody, 6, 6);
        UnaryOperator<PlayerFleet> updater =
                f -> new PlayerFleet(f.name(), f.kind(), nextStatus, f.target(), 0, 0, 0, f.composition(), f.cargo());
        logRouteInterruption(fleetId, LocalisedText.of(TextKey.ROUTE_REASON_REASSIGNED));
        currentForces = frozenImprovements.isEnabled(Improvement.TRADE_ROUTES)
                ? currentForces.updatePlayerFleetWithoutTradeRoute(fleetId, updater)
                : currentForces.updatePlayerFleet(fleetId, updater);
        syncForcesToDispatcher();
        if (Bodies.JADE.equals(fleetBody)
                && !isBodyOwnedByFaction(Bodies.JADE, Factions.JAANOSIAN)
                && technology.inventionOrder().contains(Inventions.RADIO)
                && technology.knowledge(Inventions.RADIO) == ResearchKnowledge.UNKNOWN) {
            hourSequence.emitRadioOnlyNotice();
        } else {
            checkStoryLocations(fleetBody);
        }
        return new CommandDispatchResult.Applied(
                (nextStatus == FleetStatus.ORBITING ? "Launched " : "Docked ") + fleet.name(), List.of("campaign"));
    }

    CommandDispatchResult openDestinationPicker(NavigationScreen returnScreen) {
        lock.requireHeld();
        groupRenameActive = false;
        if (!currentForces.fleetAccess()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet operations require fleet access");
        }
        if (activeFleetListMode != FleetListMode.MOBILE) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Select a mobile fleet group before issuing move orders");
        }
        OrderedEntityRegistry.Entry<PlayerFleet> entry =
                resolveSelectedMobileFleet().orElse(null);
        if (entry == null) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "No mobile fleet selected");
        }
        PlayerFleet fleet = entry.value();
        int pilotExp = personnel.experience(StaffRole.PILOT);
        if (returnScreen == NavigationScreen.STAR_MAP) {
            if (pilotExp <= 0 && fleet.kind() != FleetKind.CARRIER) {
                LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_PILOT);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
            }
            if (!FleetEquipmentTables.hasFlightCapableShip(fleet)) {
                LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_SHIPS);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
            }
            if (fleet.status() != FleetStatus.ORBITING) {
                LocalisedText rejected = LocalisedText.of(TextKey.FLEET_MODAL_ON_GROUND);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
            }
        } else {
            if (fleet.status() == FleetStatus.DOCKED) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Docked fleet must launch into orbit before moving");
            }
            if (pilotExp <= 0 && fleet.kind() != FleetKind.CARRIER) {
                LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_PILOT);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
            }
            if (!FleetEquipmentTables.hasFlightCapableShip(fleet)) {
                LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_SHIPS);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
            }
        }
        destinationPickerOpen = true;
        destinationPickerFleetId = entry.id().sequenceDecimal();
        destinationPickerReturnScreen = returnScreen;
        destinationPickerMode = DestinationPickerMode.MANUAL;
        return new CommandDispatchResult.Applied("Opened Destination Picker", List.of("navigation"));
    }

    CommandDispatchResult cancelDestinationPicker() {
        lock.requireHeld();
        if (!destinationPickerOpen) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Destination Picker is not open");
        }
        destinationPickerOpen = false;
        destinationPickerFleetId = "";
        destinationPickerMode = DestinationPickerMode.MANUAL;
        return new CommandDispatchResult.Applied("Cancelled Destination Picker", List.of("navigation"));
    }

    CommandDispatchResult orderFleetMove(String fleetIdRaw, String targetBodyIdRaw) {
        lock.requireHeld();
        if (!destinationPickerOpen) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Destination Picker must be open before ordering fleet move");
        }
        if (destinationPickerMode == DestinationPickerMode.TRADE_ROUTE) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Manual flight orders cannot be issued while building a trade route");
        }
        if (!destinationPickerFleetId.equals(fleetIdRaw)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Move order must target the active picker fleet");
        }
        EntityId fleetId = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<PlayerFleet> entry =
                fleetId != null ? currentForces.playerFleet(fleetId).orElse(null) : null;
        if (entry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
        }
        PlayerFleet fleet = entry.value();
        if (fleet.status() == FleetStatus.DOCKED) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Docked fleet cannot fly until launched");
        }
        int pilotExp = personnel.experience(StaffRole.PILOT);
        if (pilotExp <= 0 && fleet.kind() != FleetKind.CARRIER) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_PILOT);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (!FleetEquipmentTables.hasFlightCapableShip(fleet)) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_SHIPS);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        BodyRef target = parseVisibleBodyRef(targetBodyIdRaw).orElse(null);
        if (target == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown or undiscovered local destination: " + targetBodyIdRaw);
        }
        boolean crossSystem = !fleet.targetSystem().equals(target.system());
        if (crossSystem) {
            if (!systemKnowledge
                    .getOrDefault(target.system(), SystemKnowledge.HIDDEN)
                    .isOpen()) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET,
                        "Unexplored target system must use system-star navigation: "
                                + target.system().value());
            }
            CommandDispatchResult interstellarGate = validateInterstellarMoveGates(fleet, target.system());
            if (interstellarGate != null) {
                return interstellarGate;
            }
        }
        destinationPickerOpen = false;
        destinationPickerFleetId = "";
        destinationPickerMode = DestinationPickerMode.MANUAL;
        logRouteInterruption(fleetId, LocalisedText.of(TextKey.ROUTE_REASON_REASSIGNED));
        boolean tradeRoutesActive = frozenImprovements.isEnabled(Improvement.TRADE_ROUTES);
        if (fleet.targetBody().equals(Optional.of(target))) {
            if (tradeRoutesActive) {
                Forces withoutRoute = currentForces.withoutTradeRoute(fleetId);
                if (withoutRoute != currentForces) {
                    currentForces = withoutRoute;
                    syncForcesToDispatcher();
                }
            }
            return new CommandDispatchResult.Applied(
                    fleet.name() + " remains on current target " + target.taggedKey(), List.of("navigation"));
        }
        UnaryOperator<PlayerFleet> moveUpdater;
        if (crossSystem) {
            int leg1Work = 200 + random.nextWord(50);
            int leg2Work = 200 + random.nextWord(50);
            moveUpdater = f -> new PlayerFleet(
                    f.name(),
                    f.kind(),
                    FleetStatus.APPROACHING_JUMP,
                    target,
                    leg1Work,
                    1,
                    leg2Work,
                    f.composition(),
                    f.cargo());
        } else {
            BodyRef.Planet targetParent = target.parentRef().orElseGet(() -> (BodyRef.Planet) target);
            boolean sameParent = fleet.targetBody()
                    .map(cur -> cur.parentRef()
                            .orElseGet(() -> (BodyRef.Planet) cur)
                            .equals(targetParent))
                    .orElse(false);
            int leg2Work = sameParent ? (80 + random.nextWord(20)) : (150 + random.nextWord(50));
            moveUpdater = f -> new PlayerFleet(
                    f.name(), f.kind(), FleetStatus.IN_TRANSIT, target, 0, 0, leg2Work, f.composition(), f.cargo());
        }
        currentForces = tradeRoutesActive
                ? currentForces.updatePlayerFleetWithoutTradeRoute(fleetId, moveUpdater)
                : currentForces.updatePlayerFleet(fleetId, moveUpdater);
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied(
                "Ordered " + fleet.name() + " to fly to " + target.taggedKey(), List.of("campaign", "navigation"));
    }

    CommandDispatchResult orderFleetInterstellarMove(String fleetIdRaw, String systemIdRaw) {
        lock.requireHeld();
        if (!destinationPickerOpen) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Destination Picker must be open before ordering fleet move");
        }
        if (destinationPickerMode == DestinationPickerMode.TRADE_ROUTE) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Manual flight orders cannot be issued while building a trade route");
        }
        if (!destinationPickerFleetId.equals(fleetIdRaw)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Move order must target the active picker fleet");
        }
        EntityId fleetId = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<PlayerFleet> entry =
                fleetId != null ? currentForces.playerFleet(fleetId).orElse(null) : null;
        if (entry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
        }
        PlayerFleet fleet = entry.value();
        if (fleet.status() == FleetStatus.DOCKED) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Docked fleet cannot fly until launched");
        }
        int pilotExp = personnel.experience(StaffRole.PILOT);
        if (pilotExp <= 0 && fleet.kind() != FleetKind.CARRIER) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_PILOT);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (!FleetEquipmentTables.hasFlightCapableShip(fleet)) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_SHIPS);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        SystemId targetSystem;
        try {
            targetSystem = new SystemId(systemIdRaw.trim());
            catalogue.system(targetSystem);
        } catch (IllegalArgumentException _) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown destination system: " + systemIdRaw);
        }
        if (systemKnowledge.getOrDefault(targetSystem, SystemKnowledge.HIDDEN) == SystemKnowledge.HIDDEN) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "System is not yet known: " + targetSystem.value());
        }
        if (Systems.ANTARES.equals(targetSystem) && isAntaresAnnihilated()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Antares system has been destroyed");
        }
        if (!fleet.targetSystem().equals(targetSystem)) {
            CommandDispatchResult interstellarGate = validateInterstellarMoveGates(fleet, targetSystem);
            if (interstellarGate != null) {
                return interstellarGate;
            }
        }
        logRouteInterruption(fleetId, LocalisedText.of(TextKey.ROUTE_REASON_REASSIGNED));
        boolean tradeRoutesActive = frozenImprovements.isEnabled(Improvement.TRADE_ROUTES);
        if (fleet.targetSystem().equals(targetSystem) && fleet.target() instanceof FleetDestination.SystemStar) {
            destinationPickerOpen = false;
            destinationPickerFleetId = "";
            destinationPickerMode = DestinationPickerMode.MANUAL;
            if (tradeRoutesActive) {
                Forces withoutRoute = currentForces.withoutTradeRoute(fleetId);
                if (withoutRoute != currentForces) {
                    currentForces = withoutRoute;
                    syncForcesToDispatcher();
                }
            }
            return new CommandDispatchResult.Applied(
                    fleet.name() + " remains on current target " + targetSystem.value(), List.of("navigation"));
        }
        destinationPickerOpen = false;
        destinationPickerFleetId = "";
        destinationPickerMode = DestinationPickerMode.MANUAL;
        FleetDestination nextDestination = new FleetDestination.SystemStar(targetSystem);
        UnaryOperator<PlayerFleet> moveUpdater;
        if (!fleet.targetSystem().equals(targetSystem)) {
            int leg1Work = 200 + random.nextWord(50);
            int leg2Work = 200 + random.nextWord(50);
            moveUpdater = f -> new PlayerFleet(
                    f.name(),
                    f.kind(),
                    FleetStatus.APPROACHING_JUMP,
                    nextDestination,
                    leg1Work,
                    1,
                    leg2Work,
                    f.composition(),
                    f.cargo());
        } else {
            int leg2Work = 150 + random.nextWord(50);
            moveUpdater = f -> new PlayerFleet(
                    f.name(),
                    f.kind(),
                    FleetStatus.IN_TRANSIT,
                    nextDestination,
                    0,
                    0,
                    leg2Work,
                    f.composition(),
                    f.cargo());
        }
        currentForces = tradeRoutesActive
                ? currentForces.updatePlayerFleetWithoutTradeRoute(fleetId, moveUpdater)
                : currentForces.updatePlayerFleet(fleetId, moveUpdater);
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied(
                "Ordered " + fleet.name() + " to fly to system " + targetSystem.value(),
                List.of("campaign", "navigation"));
    }

    private CommandDispatchResult validateInterstellarMoveGates(PlayerFleet fleet, SystemId targetSystem) {
        FleetComposition comp = fleet.composition();
        boolean hasHyperdriveKit = switch (fleet.kind()) {
            case ARMY, PIRATE -> comp.slot(0, 2).count() > 0 || comp.slot(0, 3).count() > 0;
            case TRADE -> comp.slot(0, 3).count() > 0;
            case CARRIER -> {
                var hd = Inventions.HYPERSPACE_DRIVE;
                var galleon = Inventions.GALLEON;
                boolean hdDone =
                        technology.inventionOrder().contains(hd) && technology.knowledge(hd) == ResearchKnowledge.DONE;
                boolean galDone = technology.inventionOrder().contains(galleon)
                        && technology.knowledge(galleon) == ResearchKnowledge.DONE;
                yield hdDone || galDone;
            }
        };
        if (!hasHyperdriveKit) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_INTERSTELLAR_NO_HYPERDRIVE);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.NO_HYPERDRIVE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (fleet.kind() == FleetKind.CARRIER) {
            return null;
        }
        int pilotGrade = personnel
                .appointment(StaffRole.PILOT)
                .map(id -> PersonnelCatalogue.candidate(id).grade())
                .orElse(0);
        int originOrd = systemOrdinal(catalogue, fleet.targetSystem());
        int targetOrd = systemOrdinal(catalogue, targetSystem);
        boolean pilotCanReach = pilotGrade == 3 || (pilotGrade == 2 && originOrd < 4 && targetOrd < 4);
        if (!pilotCanReach) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_INTERSTELLAR_PILOT_RANGE);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.PILOT_OUT_OF_RANGE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        return null;
    }

    private void syncForcesToDispatcher() {
        hourSequence.setForces(currentForces);
    }

    private void reconcileFleetSelections() {
        if (!selectedMobileFleetId.isEmpty()) {
            EntityId parsed = parseEntityId(EntityKind.PLAYER_FLEET, selectedMobileFleetId)
                    .orElse(null);
            if (parsed == null || currentForces.playerFleet(parsed).isEmpty()) {
                selectedMobileFleetId = currentForces.playerFleets().isEmpty()
                        ? ""
                        : currentForces.playerFleets().getFirst().id().sequenceDecimal();
            }
        }
        if (!selectedPlanetForceId.isEmpty()) {
            EntityId parsed =
                    parseEntityId(EntityKind.LOCAL_FORCE, selectedPlanetForceId).orElse(null);
            if (parsed == null || findLocalForce(parsed).isEmpty()) {
                selectedPlanetForceId = currentForces.localForces().isEmpty()
                        ? ""
                        : currentForces.localForces().getFirst().id().sequenceDecimal();
            }
        }
    }

    private void ensureActiveSelectionForListMode() {
        if (activeFleetListMode == FleetListMode.MOBILE) {
            if (selectedMobileFleetId.isEmpty() && !currentForces.playerFleets().isEmpty()) {
                selectedMobileFleetId =
                        currentForces.playerFleets().getFirst().id().sequenceDecimal();
            }
        } else if (selectedPlanetForceId.isEmpty()
                && !currentForces.localForces().isEmpty()) {
            selectedPlanetForceId = currentForces.localForces().getFirst().id().sequenceDecimal();
        }
    }

    private Optional<OrderedEntityRegistry.Entry<PlayerFleet>> resolveSelectedMobileFleet() {
        if (selectedMobileFleetId.isEmpty()) {
            return Optional.empty();
        }
        return parseEntityId(EntityKind.PLAYER_FLEET, selectedMobileFleetId).flatMap(currentForces::playerFleet);
    }

    private Optional<OrderedEntityRegistry.Entry<LocalForce>> resolveSelectedPlanetForce() {
        if (selectedPlanetForceId.isEmpty()) {
            return Optional.empty();
        }
        return parseEntityId(EntityKind.LOCAL_FORCE, selectedPlanetForceId).flatMap(this::findLocalForce);
    }

    private Optional<OrderedEntityRegistry.Entry<LocalForce>> findLocalForce(EntityId id) {
        for (OrderedEntityRegistry.Entry<LocalForce> entry : currentForces.localForces()) {
            if (entry.id().equals(id)) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    private static Optional<EntityId> parseEntityId(EntityKind kind, String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(EntityId.of(kind, EntityId.parseSequence(raw)));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    private static PlayerFleet replaceSlot(PlayerFleet fleet, int row, int shipSlot, FleetUnitSlot nextSlot) {
        return new PlayerFleet(
                fleet.name(),
                fleet.kind(),
                fleet.status(),
                fleet.target(),
                fleet.leg1Work(),
                fleet.jumpWork(),
                fleet.leg2Work(),
                fleet.composition().withSlot(row, shipSlot, nextSlot),
                fleet.cargo());
    }

    private static LocalForce adjustLocalItem(LocalForce force, int itemSlotIndex, int delta) {
        var nextItems = new ArrayList<Integer>(force.items());
        nextItems.set(itemSlotIndex, nextItems.get(itemSlotIndex) + delta);
        return new LocalForce(
                force.body(), force.name(), force.units(), force.weapons(), force.capacityThousands(), nextItems);
    }

    CommandDispatchResult deployMinerStation(
            String bodyIdRaw,
            boolean onWatchedSurface,
            boolean preferSelectedFleet,
            AdmittedMediaSet admittedMedia,
            boolean syntheticTest) {
        lock.requireHeld();
        BodyRef body = parseVisibleBodyRef(bodyIdRaw).orElse(null);
        if (body == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown or undiscovered body: " + bodyIdRaw);
        }
        boolean secondOrMoreStation = false;
        if (currentPolitics.ownerOf(body).isPresent()) {
            if (!frozenImprovements.isEnabled(Improvement.STATION_EXPANSION)
                    || !currentPolitics.isOwnedByPlayer(body)) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Miner station requires an unowned body: " + bodyIdRaw);
            }
            secondOrMoreStation = true;
        }
        ColonyState colony = colonies.get(body);
        if (colony != null && (colony.founded() || (!secondOrMoreStation && colony.foundingPending()))) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Body already has a colony or pending founding: " + bodyIdRaw);
        }
        int currentDroids = bodyDroids.getOrDefault(body, 0);
        if (secondOrMoreStation) {
            if (currentDroids <= 0 || currentDroids >= 4) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE,
                        currentDroids <= 0
                                ? "Additional miner station requires an existing station: " + bodyIdRaw
                                : "Body already reached maximum of 4 miner stations: " + bodyIdRaw);
            }
        } else {
            if (currentDroids != 0) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Body already has deployed droids/station: " + bodyIdRaw);
            }
            BodyReconRecord rec = reconnaissance.body(body);
            if (rec.infoLevel() <= 9) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Body requires info level > 9 before deploying miner station");
            }
            if (!rec.miningReady()) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Body is not suitable for mining: " + bodyIdRaw);
            }
        }
        if (countTradeStationsAtPlanet(body) < 1) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No miner station available in an eligible Trade group");
        }

        deductOneTradeStation(body, preferSelectedFleet);
        if (!secondOrMoreStation) {
            reconnaissance.grantInfoCapped(body, 10, 60);
            currentPolitics = currentPolitics.claimBodyForPlayer(body, false);
        }
        bodyDroids.put(body, currentDroids + 1);
        syncForcesToDispatcher();
        hourSequence.setPolitics(currentPolitics);

        Optional<SurfaceTerrain> watchedTerrain = onWatchedSurface
                ? Optional.of(resolveSurfaceTerrain(body, admittedMedia, syntheticTest))
                : Optional.empty();
        int facilityLimit = frozenImprovements.isEnabled(Improvement.EXTENDED_BUILDINGS)
                ? FacilityManager.UNBOUNDED_LIMIT
                : FacilityManager.STANDARD_LIMIT;
        var controlCentreId = Inventions.CONTROL_CENTRE;
        BodyReconRecord rec = reconnaissance.body(body);
        boolean colonisable = catalogue
                .surfaceProfile(catalogue.bodyByRef(body).surfaceProfile())
                .colonisable();
        if (!secondOrMoreStation
                && technology.knowledge(controlCentreId) == ResearchKnowledge.UNKNOWN
                && technology.ideaHours(controlCentreId) == -1
                && rec.surveyed()
                && colonisable) {
            technology.schedule(controlCentreId, 20, 40, random);
            reconnaissance.grantInfoUncapped(body, 10);
            hourSequence.emitMinerStationControlCentreNotice(body, watchedTerrain, facilityLimit);
        } else {
            hourSequence.autoPlaceMinerStation(body, watchedTerrain, facilityLimit, random);
            syncFromDispatcher();
        }
        return new CommandDispatchResult.Applied("Deployed miner station to " + bodyIdRaw, List.of("campaign"));
    }

    CommandDispatchResult openColonisation(String bodyIdRaw) {
        lock.requireHeld();
        if (colonisationEditorOpen) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Colonisation editor is already open");
        }
        BodyRef body = parseVisibleBodyRef(bodyIdRaw).orElse(null);
        if (body == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown or undiscovered body: " + bodyIdRaw);
        }
        var controlCentreId = Inventions.CONTROL_CENTRE;
        if (technology.knowledge(controlCentreId) != ResearchKnowledge.DONE) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Control Centre research is required before founding a colony");
        }
        if (facilityManager.starterTaskCount() >= ColonyStarterCatalogue.MAX_PENDING_SETUPS) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Maximum of 10 pending colony setups reached");
        }
        if (currentPolitics.ownerOf(body).orElse(null) instanceof Politics.Foreign) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cannot colonise foreign-owned body: " + bodyIdRaw);
        }
        ColonyState colony = colonies.get(body);
        if (colony != null && (colony.founded() || colony.foundingPending())) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Body already has a colony or pending founding: " + bodyIdRaw);
        }
        BodyReconRecord rec = reconnaissance.body(body);
        if (!rec.surveyed() || rec.infoLevel() <= 29) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Body requires full survey and info level >= 30 before colonisation");
        }
        if (!FacilityManager.isColonisableSurface(catalogue, body)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Surface is not colonisable: " + bodyIdRaw);
        }
        String builderId = personnel.appointment(StaffRole.BUILDER).orElse(null);
        if (builderId == null) {
            LocalisedText rejected = LocalisedText.of(TextKey.SURFACE_BUILD_NO_BUILDER);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        int builderGrade = PersonnelCatalogue.candidate(builderId).grade();
        int sysOrdinal = systemOrdinal(catalogue, body.system());
        if (!((builderGrade == 2 && sysOrdinal < 3) || builderGrade == 3)) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_COLONISATION_BUILDER);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }

        this.selectedBody = body;
        this.colonisationEditorOpen = true;
        this.colonisationEditorBody = body;
        Arrays.fill(this.colonisationSlots, false);
        this.colonisationTotalCost = ColonyStarterCatalogue.BASE_COLONY_COST;
        return new CommandDispatchResult.Applied(
                "Opened Colonisation editor for " + bodyIdRaw, List.of("campaign", "navigation"));
    }

    CommandDispatchResult toggleColonisationStarter(int slotIndex) {
        lock.requireHeld();
        if (!colonisationEditorOpen || colonisationEditorBody == null) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Colonisation editor is not active");
        }
        FacilityManager.StarterSlotSpec spec = FacilityManager.starterSlotSpec(
                catalogue,
                colonisationEditorBody,
                slotIndex,
                id -> technology.inventionOrder().contains(id) && technology.knowledge(id) == ResearchKnowledge.DONE,
                personnel.experience(StaffRole.BUILDER));
        String facilityId = spec.facilityTypeId().value();
        if (!spec.available()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Sorry: starter facility " + facilityId + " is not available");
        }
        int idx = slotIndex - 1;
        if (!colonisationSlots[idx]) {
            if (colonisationTotalCost + spec.cost() > treasury.credits()) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Insufficient credits to add starter facility " + facilityId);
            }
            colonisationSlots[idx] = true;
            colonisationTotalCost += spec.cost();
            return new CommandDispatchResult.Applied(
                    "Selected Colonisation starter " + facilityId, List.of("campaign"));
        }
        colonisationSlots[idx] = false;
        colonisationTotalCost -= spec.cost();
        return new CommandDispatchResult.Applied("Deselected Colonisation starter " + facilityId, List.of("campaign"));
    }

    CommandDispatchResult confirmColonisation() {
        lock.requireHeld();
        if (!colonisationEditorOpen || colonisationEditorBody == null) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Colonisation editor is not active");
        }
        if (treasury.credits() < colonisationTotalCost) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Insufficient credits for paid colonisation");
        }
        BodyRef body = colonisationEditorBody;
        if (currentPolitics.ownerOf(body).orElse(null) instanceof Politics.Foreign) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Body was claimed by a foreign faction: " + body.taggedKey());
        }
        ColonyState existing = colonies.get(body);
        if (existing != null && (existing.founded() || existing.foundingPending())) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Body already has a colony or pending founding: " + body.taggedKey());
        }
        if (facilityManager.starterTaskCount() >= ColonyStarterCatalogue.MAX_PENDING_SETUPS) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Maximum of 10 pending colony setups reached");
        }

        boolean deferJadeRadio = Bodies.JADE.equals(body)
                && technology.inventionOrder().contains(Inventions.RADIO)
                && technology.knowledge(Inventions.RADIO) == ResearchKnowledge.UNKNOWN;
        if (!deferJadeRadio) {
            treasury.adjustSigned(-colonisationTotalCost);
            if (testFaultAfterPaidDebit) {
                testFaultAfterPaidDebit = false;
                throw new IllegalStateException("Injected internal failure after colonisation payment");
            }
        }
        currentPolitics = currentPolitics.claimBodyForPlayer(body, false);
        reconnaissance.grantInfoCapped(body, 10, 60);
        int foundingHours = 24 * (1 + random.nextWord(2));
        ColonyState colony = colonies.computeIfAbsent(body, _ -> ColonyState.unfounded(ColonyHazardState.NONE));
        colony.startPendingFounding(foundingHours);
        String defaultLocalName =
                SystemAnnihilationService.formatLocalForceName(resolveBodyDisplayName(body.taggedKey()));
        var selectedFlags = new ArrayList<Boolean>(ColonyStarterCatalogue.SLOT_COUNT);
        for (boolean slot : colonisationSlots) {
            selectedFlags.add(slot);
        }
        facilityManager.addStarterTask(ColonySetupTask.inactive(body, selectedFlags));
        hourSequence.setPolitics(currentPolitics);
        long paidCost = colonisationTotalCost;
        clearColonisationDraft();
        if (deferJadeRadio) {
            syncForcesToDispatcher();
            hourSequence.emitJadeRadioNotice(paidCost, defaultLocalName);
            return new CommandDispatchResult.Applied(
                    "Confirmed Jade colonisation (" + foundingHours + "h pending Radio notice acknowledgement)",
                    List.of("campaign", "navigation"));
        }
        currentForces = currentForces.ensureLocalForceForBody(body, defaultLocalName);
        this.activeFleetListMode = FleetListMode.LOCAL;
        for (var lfEntry : currentForces.localForces()) {
            if (lfEntry.value().body().equals(body)) {
                this.selectedPlanetForceId = lfEntry.id().sequenceDecimal();
                break;
            }
        }
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied(
                "Confirmed colonisation on " + body.taggedKey() + " (" + foundingHours + "h)",
                List.of("campaign", "navigation"));
    }

    CommandDispatchResult cancelColonisation() {
        lock.requireHeld();
        if (!colonisationEditorOpen) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Colonisation editor is not active");
        }
        clearColonisationDraft();
        return new CommandDispatchResult.Applied("Cancelled Colonisation setup", List.of("campaign", "navigation"));
    }

    static int systemOrdinal(DefinitionCatalogue catalogue, SystemId systemId) {
        List<SystemDefinition> systems = catalogue.systems();
        for (int i = 0; i < systems.size(); i++) {
            if (systems.get(i).id().equals(systemId)) {
                return i + 1;
            }
        }
        return Integer.MAX_VALUE;
    }

    CommandDispatchResult transferCargoOre(String fleetIdRaw, OreKind oreKind, boolean toPlanet, boolean heldLeft) {
        lock.requireHeld();
        Objects.requireNonNull(oreKind, "oreKind");
        EntityId fleetId = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<PlayerFleet> entry =
                fleetId != null ? currentForces.playerFleet(fleetId).orElse(null) : null;
        if (entry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
        }
        PlayerFleet fleet = entry.value();
        if (fleet.kind() != FleetKind.TRADE && fleet.kind() != FleetKind.PIRATE) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cargo transfer requires a Trade or Pirate fleet group");
        }
        if (fleet.status() != FleetStatus.DOCKED) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet must be docked to transfer cargo");
        }
        BodyRef body = fleet.requireTargetBody();
        ColonyState colony = colonies.get(body);
        boolean owned = currentPolitics.isOwnedByPlayer(body);
        boolean founded = colony != null && colony.founded();
        int droids = bodyDroids.getOrDefault(body, 0);
        if (!owned || (!founded && droids == 0)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Cargo transfer requires a docked player-owned colony or mining outpost");
        }

        boolean pendingFounding = colony != null && colony.foundingPending();
        int planetCap = (int) BodyCapacityResolver.resolveCapacityTonnes(
                body,
                currentForces,
                true,
                founded,
                pendingFounding,
                droids,
                frozenImprovements.isEnabled(Improvement.STATION_EXPANSION));
        int store = stores.oresOn(body).get(oreKind);
        int cargo = fleet.cargo().ores().get(oreKind);
        int moved = 0;
        if (toPlanet) {
            if (cargo > 0) {
                int amount = (heldLeft && cargo > 100) ? 100 : cargo;
                int after = store + amount;
                if (after > planetCap) {
                    amount = planetCap - store;
                }
                moved = amount;
            }
        } else {
            if (store > 0) {
                int amount = (heldLeft && store > 100) ? 100 : store;
                int room = FleetEquipmentTables.availableCargoRoomTonnes(fleet);
                if (room < amount) {
                    amount = room;
                }
                moved = amount;
            }
        }
        if (moved == 0) {
            return new CommandDispatchResult.Applied("No ore transferred", List.of());
        }
        int planetDelta = toPlanet ? moved : -moved;
        stores.addOreWrapped(body, oreKind, planetDelta);
        OreStock nextOres = fleet.cargo().ores().withAddedWrapping(oreKind, -planetDelta);
        FleetCargo nextCargo = new FleetCargo(nextOres, fleet.cargo().items());
        currentForces = currentForces.updatePlayerFleet(
                fleetId,
                f -> new PlayerFleet(
                        f.name(),
                        f.kind(),
                        f.status(),
                        f.target(),
                        f.leg1Work(),
                        f.jumpWork(),
                        f.leg2Work(),
                        f.composition(),
                        nextCargo));
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied("Transferred " + moved + " t " + oreKind.key(), List.of("campaign"));
    }

    CommandDispatchResult transferCargoItem(String fleetIdRaw, int itemSlotIndex, boolean toPlanet) {
        lock.requireHeld();
        CargoItemSlotSpec spec =
                FleetEquipmentTables.cargoItemSlot(itemSlotIndex).orElse(null);
        if (spec == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unsupported cargo item slot: " + itemSlotIndex);
        }
        if (technology.knowledge(spec.productId()) != ResearchKnowledge.DONE) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Item class is not yet researched: " + spec.productId().value());
        }
        EntityId fleetId = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<PlayerFleet> entry =
                fleetId != null ? currentForces.playerFleet(fleetId).orElse(null) : null;
        if (entry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
        }
        PlayerFleet fleet = entry.value();
        if (fleet.kind() != FleetKind.TRADE && fleet.kind() != FleetKind.PIRATE) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cargo transfer requires a Trade or Pirate fleet group");
        }
        if (fleet.status() != FleetStatus.DOCKED) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet must be docked to transfer cargo");
        }
        BodyRef body = fleet.requireTargetBody();
        ColonyState colony = colonies.get(body);
        boolean owned = currentPolitics.isOwnedByPlayer(body);
        boolean founded = colony != null && colony.founded();
        int droids = bodyDroids.getOrDefault(body, 0);
        if (!owned || (!founded && droids == 0)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Cargo transfer requires a docked player-owned colony or mining outpost");
        }
        if (!founded || facilityManager.countFinished(body, Facilities.SPACEPORT, false) < 1) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_TRANSFER_SPACEPORT);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.SPACEPORT_REQUIRED, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        boolean atHome = ColonyCivilSimulator.HOME_BODY.equals(body);
        LocalForce remoteForce =
                atHome ? null : currentForces.localForceAt(body).orElse(null);
        if (!atHome && remoteForce == null) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_TRANSFER_SPACEPORT);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.NO_REMOTE_LOCAL_FORCE,
                    TextCatalogue.keyEcho().format(rejected),
                    rejected);
        }

        int fleetCount = fleet.cargo().items().get(itemSlotIndex);
        int endpointCount =
                atHome ? stores.itemCount(spec.itemId()) : remoteForce.items().get(itemSlotIndex);
        if (toPlanet) {
            if (fleetCount <= 0) {
                return new CommandDispatchResult.Applied("No item transferred", List.of());
            }
            if (!atHome && endpointCount >= FleetUnitSlot.MAX_WORD_VALUE) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "Planet store capacity exceeded");
            }
            if (atHome) {
                stores.addItems(spec.itemId(), 1);
            } else {
                currentForces = currentForces.updateLocalForce(body, lf -> adjustLocalItem(lf, itemSlotIndex, 1));
            }
            var nextItems = new ArrayList<Integer>(fleet.cargo().items());
            nextItems.set(itemSlotIndex, fleetCount - 1);
            FleetCargo nextCargo = new FleetCargo(fleet.cargo().ores(), nextItems);
            currentForces = currentForces.updatePlayerFleet(
                    fleetId,
                    f -> new PlayerFleet(
                            f.name(),
                            f.kind(),
                            f.status(),
                            f.target(),
                            f.leg1Work(),
                            f.jumpWork(),
                            f.leg2Work(),
                            f.composition(),
                            nextCargo));
            syncForcesToDispatcher();
            return new CommandDispatchResult.Applied(
                    "Unloaded 1 " + spec.itemId().value(), List.of("campaign"));
        }

        int room = FleetEquipmentTables.availableCargoRoomTonnes(fleet);
        if (endpointCount <= 0 || spec.spaceTonnes() > room) {
            return new CommandDispatchResult.Applied("No item transferred", List.of());
        }
        if (fleetCount >= FleetUnitSlot.MAX_WORD_VALUE) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "Cargo item slot capacity exceeded");
        }
        if (atHome) {
            stores.consumeItems(spec.itemId(), 1);
        } else {
            currentForces = currentForces.updateLocalForce(body, lf -> adjustLocalItem(lf, itemSlotIndex, -1));
        }
        var nextItems = new ArrayList<Integer>(fleet.cargo().items());
        nextItems.set(itemSlotIndex, fleetCount + 1);
        FleetCargo nextCargo = new FleetCargo(fleet.cargo().ores(), nextItems);
        currentForces = currentForces.updatePlayerFleet(
                fleetId,
                f -> new PlayerFleet(
                        f.name(),
                        f.kind(),
                        f.status(),
                        f.target(),
                        f.leg1Work(),
                        f.jumpWork(),
                        f.leg2Work(),
                        f.composition(),
                        nextCargo));
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied("Loaded 1 " + spec.itemId().value(), List.of("campaign"));
    }

    private int countTradeStationsAtPlanet(BodyRef body) {
        BodyRef.Planet targetParent = body.parentRef().orElseGet(() -> (BodyRef.Planet) body);
        int total = 0;
        for (OrderedEntityRegistry.Entry<PlayerFleet> entry : currentForces.playerFleets()) {
            PlayerFleet fleet = entry.value();
            if (!isEligibleTradeStationFleet(fleet, body.system(), targetParent)) {
                continue;
            }
            for (int k = 0; k < FleetComposition.SLOTS_PER_ROW; k++) {
                total += fleet.composition().slot(0, k).attachment3();
            }
        }
        return total;
    }

    private void deductOneTradeStation(BodyRef body, boolean preferSelectedFleet) {
        BodyRef.Planet targetParent = body.parentRef().orElseGet(() -> (BodyRef.Planet) body);
        if (preferSelectedFleet && !selectedMobileFleetId.isEmpty()) {
            EntityId selId = parseEntityId(EntityKind.PLAYER_FLEET, selectedMobileFleetId)
                    .orElse(null);
            PlayerFleet selFleet = selId != null
                    ? currentForces
                            .playerFleet(selId)
                            .map(OrderedEntityRegistry.Entry::value)
                            .orElse(null)
                    : null;
            if (selFleet != null
                    && isEligibleTradeStationFleet(selFleet, body.system(), targetParent)
                    && deductStationFromFleet(selId, selFleet)) {
                return;
            }
        }
        for (OrderedEntityRegistry.Entry<PlayerFleet> entry : currentForces.playerFleets()) {
            if (isEligibleTradeStationFleet(entry.value(), body.system(), targetParent)
                    && deductStationFromFleet(entry.id(), entry.value())) {
                return;
            }
        }
        throw new IllegalStateException("No miner station found to deduct");
    }

    private boolean deductStationFromFleet(EntityId fleetId, PlayerFleet fleet) {
        for (int k = 0; k < FleetComposition.SLOTS_PER_ROW; k++) {
            final int slotIdx = k;
            FleetUnitSlot slot = fleet.composition().slot(0, slotIdx);
            if (slot.attachment3() > 0) {
                FleetUnitSlot updatedSlot = slot.withAttachment(3, slot.attachment3() - 1);
                currentForces = currentForces.updatePlayerFleet(fleetId, f -> replaceSlot(f, 0, slotIdx, updatedSlot));
                return true;
            }
        }
        return false;
    }

    private static boolean isEligibleTradeStationFleet(
            PlayerFleet fleet, SystemId system, BodyRef.Planet targetParent) {
        if (fleet.kind() != FleetKind.TRADE) {
            return false;
        }
        if (fleet.status() != FleetStatus.DOCKED && fleet.status() != FleetStatus.ORBITING) {
            return false;
        }
        BodyRef fleetBody = fleet.targetBody().orElse(null);
        if (fleetBody == null || !fleetBody.system().equals(system)) {
            return false;
        }
        BodyRef.Planet fleetParent = fleetBody.parentRef().orElseGet(() -> (BodyRef.Planet) fleetBody);
        return fleetParent.equals(targetParent);
    }

    void acceptTestStoresAndOutpost(BodyRef body, OreStock ores, int droids) {
        lock.requireHeld();
        currentPolitics = currentPolitics.claimBodyForPlayer(body, false);
        bodyDroids.put(body, droids);
        for (OreKind ok : OreKind.values()) {
            int cur = stores.oresOn(body).get(ok);
            stores.addOreWrapped(body, ok, ores.get(ok) - cur);
        }
        hourSequence.setPolitics(currentPolitics);
    }

    void addTestSpaceport(BodyRef body, boolean powered) {
        lock.requireHeld();
        facilityManager.addSeeded(
                Facilities.SPACEPORT,
                new FacilityInstallation.Site(body, 2, 2),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(powered, 10, 100, 100));
    }

    void setTestFleetForCargoTest(String fleetIdRaw, BodyRef target, int transferShips, OreStock ores) {
        lock.requireHeld();
        EntityId id = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElseThrow();
        currentForces = currentForces.updatePlayerFleet(
                id,
                f -> new PlayerFleet(
                        f.name(),
                        FleetKind.TRADE,
                        FleetStatus.DOCKED,
                        target,
                        0,
                        0,
                        0,
                        FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(transferShips, 0, 0, 0, 0)),
                        new FleetCargo(ores, FleetCargo.empty().items())));
        syncForcesToDispatcher();
    }

    void setTestLocalCapacity(BodyRef body, int capacityThousands) {
        lock.requireHeld();
        currentForces = currentForces.updateLocalForceCapacity(body, capacityThousands);
        syncForcesToDispatcher();
    }

    void setTestHomeOre(OreKind ore, int targetAmount) {
        lock.requireHeld();
        int cur = stores.oresOn(ColonyCivilSimulator.HOME_BODY).get(ore);
        stores.addOreWrapped(ColonyCivilSimulator.HOME_BODY, ore, targetAmount - cur);
    }

    boolean hasActiveAdvisorDialogue() {
        lock.requireHeld();
        return liveInteraction instanceof LiveInteraction.Advisor;
    }

    boolean hasActiveAlienTalk() {
        lock.requireHeld();
        return liveInteraction instanceof LiveInteraction.AlienTalk;
    }

    boolean hasLockedAlienReply() {
        lock.requireHeld();
        return liveInteraction instanceof LiveInteraction.AlienTalk(AlienTalkInteraction.LockedReply _);
    }

    SettledInteraction effectiveInteraction(NavigationScreen screenForCapture) {
        lock.requireHeld();
        if (screenForCapture == NavigationScreen.ALIEN_TALK
                && liveInteraction instanceof LiveInteraction.AlienTalk(AlienTalkInteraction talk)) {
            return talk.snapshot();
        }
        if (screenForCapture == NavigationScreen.SPACE_LOCAL
                && spaceLocal.pendingOffer().isPresent()) {
            return new SettledInteraction.SpaceLocal(
                    spaceLocal.pendingOffer().get().replied());
        }
        if (screenForCapture == NavigationScreen.PERSONNEL
                && liveInteraction instanceof LiveInteraction.Advisor(SettledInteraction.Advisor advisor)) {
            return advisor;
        }
        return new SettledInteraction.None();
    }

    CommandDispatchResult answerAlienTalk(int questionId) {
        lock.requireHeld();
        if (!(liveInteraction instanceof LiveInteraction.AlienTalk(AlienTalkInteraction.ChoiceReady menu))) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No unanswered Alien Talk menu is active");
        }
        Transition transition =
                menu.table().transition(menu.menuNumber(), questionId).orElse(null);
        if (transition == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET,
                    "Question " + questionId + " is not admitted in talk "
                            + menu.table().talkId() + " menu " + menu.menuNumber());
        }
        switch (transition.effect()) {
            case NONE -> {}
            case LEND_SCIENTIST -> {
                hourSequence.markJaanosianMeeting1Done();
                personnel.startScientistLoan(60 + random.nextWord(30));
            }
            case DECLINE_SCIENTIST_LOAN -> {
                hourSequence.markJaanosianMeeting1Done();
                personnel.clearScientistLoan();
            }
            case BUY_HYPERSPACE_DEVICE -> {
                var hyperspaceId = Inventions.HYPERSPACE_DRIVE;
                technology.offerForAnalysis(hyperspaceId);
                treasury.adjustSigned(-16_000L);
            }
            case ACCEPT_JAANOSIAN_HELP -> {
                researchManager.grantDirectly(Inventions.HUNTER);
                researchManager.grantDirectly(Inventions.LASER_CANNON);
                currentForces = currentForces.unlockGroupAccess(false, List.of(0));
                syncForcesToDispatcher();
            }
            case ACCEPT_KALL_STARFIGHTERS -> {
                technology.offerForAnalysis(Inventions.STARFIGHTER);
                stores.addItems(Items.STARFIGHTER, 10);
            }
            case CANCEL_KALL_BETRAYAL -> {
                syncForcesToDispatcher();
                hourSequence.cancelKallBetrayal(random);
                currentForces = hourSequence.forces();
            }
            case DELAY_MORGRUL_THIRD_WAVE -> hourSequence.delayMorgrulAttack3IfPending();
            case SELL_ORE2_AT_10 -> sellHomeEnergon(10L);
            case SELL_ORE2_AT_12 -> sellHomeEnergon(12L);
            case TRADE_HALF_ORE2_FOR_BATTLE_TANK -> {
                int energon = stores.homeOres().energon();
                stores.addOreWrapped(stores.homeBody(), OreKind.ENERGON, -(energon / 2));
                if (technology.inventionOrder().contains(Inventions.BATTLE_TANK)) {
                    researchManager.grantDirectly(Inventions.BATTLE_TANK);
                }
            }
            case ALLY_ERANS -> {
                if (currentPolitics != null
                        && currentPolitics.faction(Factions.ERAN).isPresent()) {
                    currentPolitics = currentPolitics.withRelation(Factions.ERAN, FactionRelation.ALLIED);
                    hourSequence.setPolitics(currentPolitics);
                }
                if (spaceLocal != null) {
                    spaceLocal.setAvailability(LocalActor.ERAN, 2);
                }
            }
            case REVEAL_SOL_AND_SHIELD -> {
                if (catalogue.systems().stream().anyMatch(s -> Systems.SUN.equals(s.id()))) {
                    hourSequence.revealSystemIfUnknown(Systems.SUN);
                }
                if (technology.inventionOrder().contains(Inventions.ENERGY_SHIELD)) {
                    researchManager.grantDirectly(Inventions.ENERGY_SHIELD);
                }
                if (spaceLocal != null) {
                    spaceLocal.setAvailability(LocalActor.BOUNTY_HUNTER, 2);
                }
            }
        }
        liveInteraction = new LiveInteraction.AlienTalk(
                new AlienTalkInteraction.LockedReply(menu, questionId, transition.reply()));
        if (testFaultAfterAlienTalkAnswer) {
            testFaultAfterAlienTalkAnswer = false;
            throw new IllegalStateException("Injected internal failure after Alien Talk consequence");
        }
        return new CommandDispatchResult.Applied(
                "Answered Alien Talk question " + questionId + " (reply "
                        + transition.reply().line() + ")",
                List.of("campaign"));
    }

    private void sellHomeEnergon(long unitPrice) {
        int energon = stores.homeOres().energon();
        int sold = Math.min(energon, 10_000);
        stores.addOreWrapped(stores.homeBody(), OreKind.ENERGON, -sold);
        treasury.adjustSigned(sold * unitPrice);
    }

    /** Advances a locked reply and returns the continuation applied by this acknowledgement. */
    Optional<Continuation> acknowledgeAlienTalkReply() {
        lock.requireHeld();
        if (!(liveInteraction instanceof LiveInteraction.AlienTalk(AlienTalkInteraction.LockedReply locked))) {
            return Optional.empty();
        }
        int talkId = locked.origin().table().talkId();
        Continuation continuation = locked.reply().continuation();
        liveInteraction = switch (continuation) {
            case OpenMenu(int number) ->
                new LiveInteraction.AlienTalk(
                        new AlienTalkInteraction.ChoiceReady(locked.origin().table(), number));
            case ReturnToCommandRoom _ -> {
                if (talkId == 6) {
                    hourSequence.emitStoryMessageLine(48, Factions.MORGRUL.value());
                } else if (talkId == 9 && spaceLocal != null && spaceLocal.availability(LocalActor.ERAN) == 2) {
                    hourSequence.emitStoryMessageLine(46, Factions.ERAN.value());
                }
                yield new LiveInteraction.None();
            }
        };
        return Optional.of(continuation);
    }

    private void openAlienTalk(AlienTalkTable table) {
        liveInteraction =
                new LiveInteraction.AlienTalk(new AlienTalkInteraction.ChoiceReady(table, table.openingMenuNumber()));
    }

    private sealed interface LiveInteraction {
        record None() implements LiveInteraction {}

        record Advisor(SettledInteraction.Advisor state) implements LiveInteraction {
            public Advisor {
                Objects.requireNonNull(state, "state");
            }
        }

        record AlienTalk(AlienTalkInteraction state) implements LiveInteraction {
            public AlienTalk {
                Objects.requireNonNull(state, "state");
            }
        }
    }

    void dismissAlienScene() {
        lock.requireHeld();
        this.activeAlienScene = 0;
    }

    CommandDispatchResult switchStarMapSystem(String systemIdRaw) {
        lock.requireHeld();
        var hyperspace = Inventions.HYPERSPACE_DRIVE;
        var galleon = Inventions.GALLEON;
        boolean hyperspaceDone = technology.inventionOrder().contains(hyperspace)
                && technology.knowledge(hyperspace) == ResearchKnowledge.DONE;
        boolean galleonDone = technology.inventionOrder().contains(galleon)
                && technology.knowledge(galleon) == ResearchKnowledge.DONE;
        if (!hyperspaceDone && !galleonDone) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Hyperspace navigation requires Hyperspace Drive or Galleon");
        }
        SystemId targetSystem;
        try {
            targetSystem = new SystemId(systemIdRaw.trim());
            catalogue.system(targetSystem);
        } catch (IllegalArgumentException _) {
            return new CommandDispatchResult.Rejected(RejectionReason.INVALID_TARGET, "Unknown system: " + systemIdRaw);
        }
        if (systemKnowledge.getOrDefault(targetSystem, SystemKnowledge.HIDDEN) == SystemKnowledge.HIDDEN) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "System is not yet known: " + targetSystem.value());
        }
        this.selectedStarMapSystemId = targetSystem.value();
        return new CommandDispatchResult.Applied(
                "Switched Star Map system to " + targetSystem.value(), List.of("campaign"));
    }

    void setTestStoryClocks(StoryClockState clocks) {
        lock.requireHeld();
        hourSequence.setStoryClocksForTesting(clocks);
    }

    void setTestScientistLoan(int hours) {
        lock.requireHeld();
        if (hours > 0) {
            personnel.startScientistLoan(hours);
        }
    }

    void enterTestAlienTalk(int talkId) {
        lock.requireHeld();
        openAlienTalk(AlienTalkCatalogue.require(talkId));
    }

    StoryClockState storyClocks() {
        lock.requireHeld();
        return hourSequence.storyClocks();
    }

    boolean isAntaresDestroyed() {
        lock.requireHeld();
        return hourSequence.isAntaresDestroyed();
    }

    boolean isAntaresAnnihilated() {
        lock.requireHeld();
        return hourSequence.isAntaresAnnihilated();
    }

    boolean isPendingAntaresDestroyNotice(EntityId noticeId) {
        lock.requireHeld();
        return hourSequence.isPendingAntaresDestroyNotice(noticeId);
    }

    static boolean isEvacuatedBeforeAntaresDestroy(NavigationScreen screen) {
        return switch (screen) {
            case COLONY_SURFACE,
                    COLONY_INFO,
                    CARGO_MANIFEST,
                    SHIP_INFO,
                    FLEET_CONTROL,
                    GROUP_COMPOSITION,
                    TRADE_ROUTE_INSPECTOR,
                    COLONISATION,
                    DESTINATION_PICKER,
                    NEW_FLEET_GROUP -> true;
            default -> false;
        };
    }

    Forces forces() {
        lock.requireHeld();
        return currentForces;
    }

    void onOpenMainComputer() {
        lock.requireHeld();
        this.mainComputerMode = MainComputerMode.OWNED;
    }

    CommandDispatchResult selectMainComputerMode(MainComputerMode mode) {
        lock.requireHeld();
        Objects.requireNonNull(mode, "mode");
        this.mainComputerMode = mode;
        return new CommandDispatchResult.Applied(
                "Selected Main Computer mode " + mode.name().toLowerCase(Locale.ROOT), List.of("campaign"));
    }

    CommandDispatchResult openPlanetForces() {
        lock.requireHeld();
        groupRenameActive = false;
        ColonyState colony = colonies.get(selectedBody);
        if (!currentPolitics.isOwnedByPlayer(selectedBody) || colony == null || !colony.founded()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Planet forces require a founded player-owned colony: " + selectedBody.taggedKey());
        }
        OrderedEntityRegistry.Entry<LocalForce> found = null;
        for (var entry : currentForces.localForces()) {
            if (entry.value().body().equals(selectedBody)) {
                found = entry;
                break;
            }
        }
        if (found == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.NO_REMOTE_LOCAL_FORCE, "No stationed local force at " + selectedBody.taggedKey());
        }
        this.activeFleetListMode = FleetListMode.LOCAL;
        this.selectedPlanetForceId = found.id().sequenceDecimal();
        return new CommandDispatchResult.Applied(
                "Opened planet forces for " + selectedBody.taggedKey(), List.of("campaign", "navigation"));
    }

    CommandDispatchResult initiateSpaceAttack(String targetBodyIdRaw, String factionIdRaw, int forceNumber) {
        lock.requireHeld();
        BodyRef targetBody = parseVisibleBodyRef(targetBodyIdRaw).orElse(null);
        if (targetBody == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown or undiscovered body: " + targetBodyIdRaw);
        }
        FactionId factionId = new FactionId(factionIdRaw.trim());
        Politics.Faction faction = currentPolitics.faction(factionId).orElse(null);
        if (faction == null || !faction.alive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.ASSAULT_NOT_AUTHORISED, "Target faction is not active: " + factionIdRaw);
        }
        OrderedEntityRegistry.Entry<ForeignForce> foreignEntry;
        try {
            foreignEntry =
                    currentForces.foreignForceEntry(factionId, forceNumber).orElse(null);
        } catch (IllegalArgumentException _) {
            foreignEntry = null;
        }
        if (foreignEntry == null
                || foreignEntry.value().activity() != ForeignForceActivity.STATIONED
                || !foreignEntry.value().mission().isDeployedMission()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.ASSAULT_NOT_AUTHORISED,
                    "Stationed hostile/neutral foreign force not found at target");
        }
        BodyRef.Planet battlePlanet = targetBody.parentRef().orElseGet(() -> (BodyRef.Planet) targetBody);
        BodyRef forceLoc = foreignEntry.value().location().orElse(null);
        if (forceLoc == null
                || !forceLoc.parentRef()
                        .orElseGet(() -> (BodyRef.Planet) forceLoc)
                        .equals(battlePlanet)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.ASSAULT_NOT_AUTHORISED, "Foreign force is not at " + battlePlanet.taggedKey());
        }
        if (faction.relation().isAtLeastAllied()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.ASSAULT_NOT_AUTHORISED, "Cannot attack an allied faction");
        }
        if (!hasStationaryPlayerArmyAtPlanet(battlePlanet)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.ASSAULT_NOT_AUTHORISED,
                    "At least one stationed player Army group is required at " + battlePlanet.taggedKey());
        }
        int fighterExp = personnel.experience(StaffRole.FIGHTER);
        if (fighterExp <= 0) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_SPACE_ATTACK_UNAVAILABLE);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.NO_FIGHTER, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        currentPolitics = currentPolitics.withRelation(factionId, FactionRelation.HOSTILE);
        hourSequence.setPolitics(currentPolitics);
        int fighterGrade = currentFighterGrade();
        SpaceEncounterRoster roster =
                SpaceEncounterCollector.collect(catalogue, currentPolitics, currentForces, battlePlanet, fighterExp);
        startSpaceBattle(new PendingSpaceEncounter(
                battlePlanet,
                battlePlanet,
                factionId,
                LocalisedText.of(FactionPresentationCatalogue.singularNameKey(factionId)),
                forceNumber,
                false,
                false,
                true,
                fighterGrade,
                roster));
        return new CommandDispatchResult.Applied(
                "Entered Space Combat around " + battlePlanet.taggedKey(), List.of("campaign", "navigation"));
    }

    CommandDispatchResult initiateGroundAssault(String fleetIdRaw, String targetBodyIdRaw) {
        lock.requireHeld();
        EntityId fleetId = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<PlayerFleet> fleetEntry =
                fleetId != null ? currentForces.playerFleet(fleetId).orElse(null) : null;
        if (fleetEntry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown player fleet: " + fleetIdRaw);
        }
        PlayerFleet fleet = fleetEntry.value();
        BodyRef targetBody = parseVisibleBodyRef(targetBodyIdRaw).orElse(null);
        if (targetBody == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown or undiscovered target body: " + targetBodyIdRaw);
        }
        if (fleet.kind() != FleetKind.ARMY
                || fleet.status().isTravelling()
                || !fleet.targetBody().equals(Optional.of(targetBody))) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.ASSAULT_NOT_AUTHORISED,
                    "Selected stationary Army group must be stationed at target body");
        }
        Politics.Owner owner = currentPolitics.ownerOf(targetBody).orElse(null);
        if (!(owner instanceof Politics.Foreign(FactionId factionId))) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.ASSAULT_NOT_AUTHORISED, "Ground assault requires a foreign-owned target body");
        }
        int infoLevel = reconnaissance.body(targetBody).infoLevel();
        FactionRelation relation = currentPolitics.relationOf(factionId);
        if (infoLevel < 40 || relation.isAtLeastAllied()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.ASSAULT_NOT_AUTHORISED,
                    "Ground assault requires survey info >= 40 and non-allied relation");
        }
        int fighterExp = personnel.experience(StaffRole.FIGHTER);
        if (fighterExp <= 0) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_GROUND_ASSAULT_UNAVAILABLE);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.NO_FIGHTER, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        int fighterGrade = currentFighterGrade();
        if (fighterGrade < 2) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_GROUND_ASSAULT_UNAVAILABLE);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.FIGHTER_UNSKILLED_FOR_GROUND,
                    TextCatalogue.keyEcho().format(rejected),
                    rejected);
        }
        currentPolitics = currentPolitics.withRelation(factionId, FactionRelation.HOSTILE);
        hourSequence.setPolitics(currentPolitics);
        BodyRef.Planet battlePlanet = targetBody.parentRef().orElseGet(() -> (BodyRef.Planet) targetBody);
        SpaceEncounterRoster roster =
                SpaceEncounterCollector.collect(catalogue, currentPolitics, currentForces, targetBody, fighterExp);
        startSpaceBattle(new PendingSpaceEncounter(
                battlePlanet,
                targetBody,
                factionId,
                LocalisedText.of(FactionPresentationCatalogue.singularNameKey(factionId)),
                0,
                true,
                false,
                true,
                fighterGrade,
                roster));
        return new CommandDispatchResult.Applied(
                "Entered Space Combat (ground assault) at " + targetBody.taggedKey(),
                List.of("campaign", "navigation"));
    }

    private void startDefensiveSpaceBattle(HourSequence.PendingScreenTransition.EnterSpaceCombat combat) {
        int fighterExp = personnel.experience(StaffRole.FIGHTER);
        int fighterGrade = currentFighterGrade();
        SpaceEncounterRoster roster = SpaceEncounterCollector.collect(
                catalogue, currentPolitics, currentForces, combat.battleBody(), fighterExp);
        startSpaceBattle(new PendingSpaceEncounter(
                combat.battlePlanet(),
                combat.battleBody(),
                combat.attackerFaction(),
                combat.attackerDisplayName(),
                combat.attackerForceNumber(),
                combat.groundMode(),
                combat.raceMissionHigh(),
                false,
                fighterGrade,
                roster));
    }

    private void startSpaceBattle(PendingSpaceEncounter encounter) {
        long battleId = nextSpaceBattleId++;
        SpaceCombatSimulator sim = SpaceCombatSimulator.create(encounter.roster(), random);
        sim.step(random);
        this.activeSpaceBattle = new ActiveSpaceBattle(encounter, battleId, sim);
        this.activeSpaceResult = null;
        if (sim.isBattleOver()) {
            finaliseActiveSpaceBattle(false);
        }
    }

    CommandDispatchResult stepSpaceCombat(int ticks) {
        lock.requireHeld();
        if (activeSpaceBattle == null || activeSpaceResult != null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No active tactical space battle to step");
        }
        for (int t = 0; t < ticks && !activeSpaceBattle.simulator().isBattleOver(); t++) {
            activeSpaceBattle.simulator().step(random);
        }
        if (activeSpaceBattle.simulator().isBattleOver()) {
            finaliseActiveSpaceBattle(false);
            return new CommandDispatchResult.Applied(
                    "Completed tactical space battle step", List.of("campaign", "navigation"));
        }
        return new CommandDispatchResult.Applied("Stepped tactical space battle", List.of("campaign"));
    }

    CommandDispatchResult retreatFromSpaceCombat() {
        lock.requireHeld();
        if (activeSpaceBattle == null || activeSpaceResult != null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No pending space tactical encounter");
        }
        finaliseActiveSpaceBattle(true);
        return new CommandDispatchResult.Applied(
                "Retreated from tactical space battle", List.of("campaign", "navigation"));
    }

    private void finaliseActiveSpaceBattle(boolean retreated) {
        if (activeSpaceBattle == null || activeSpaceResult != null) {
            return;
        }
        long resultId = nextSpaceResultId++;
        var outcome = activeSpaceBattle.simulator().outcome(retreated);
        SpaceBattleResult result = SpaceBattleBooker.book(
                catalogue, currentPolitics, currentForces, outcome, activeSpaceBattle.battleId(), resultId);
        currentForces = result.updatedForces();
        syncForcesToDispatcher();
        if (testFaultAfterSpaceCasualtyBooking) {
            testFaultAfterSpaceCasualtyBooking = false;
            throw new IllegalStateException("Injected internal failure after space casualty booking");
        }
        boolean groundHandoff = activeSpaceBattle.encounter().groundMode()
                && (activeSpaceBattle.encounter().playerAttack() == result.playerWon());
        this.activeSpaceResult = new SettledSpaceResult(activeSpaceBattle.encounter(), result, groundHandoff);
        this.activeSpaceBattle = null;
    }

    CommandDispatchResult endSpaceBattle(long battleId, long resultId) {
        lock.requireHeld();
        if (activeSpaceResult == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No settled space battle result is awaiting END");
        }
        SpaceBattleResult result = activeSpaceResult.result();
        if (result.battleId() != battleId || result.resultId() != resultId) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET,
                    "Mismatched EndSpaceBattle identity: expected ("
                            + result.battleId()
                            + ", "
                            + result.resultId()
                            + "), got ("
                            + battleId
                            + ", "
                            + resultId
                            + ")");
        }
        PendingSpaceEncounter encounter = activeSpaceResult.encounter();
        boolean groundHandoff = activeSpaceResult.groundHandoff();
        this.activeSpaceResult = null;
        var lostRoutedFleetNames = new ArrayList<String>();
        if (!result.playerWon() && frozenImprovements.isEnabled(Improvement.TRADE_ROUTES)) {
            for (OrderedEntityRegistry.Entry<PlayerFleet> entry : currentForces.playerFleets()) {
                PlayerFleet pf = entry.value();
                if (pf.status().isTravelling()
                        || currentForces.tradeRouteOf(entry.id()).isEmpty()) {
                    continue;
                }
                BodyRef body = pf.targetBody().orElse(null);
                if (body != null
                        && body.parentRef()
                                .orElseGet(() -> (BodyRef.Planet) body)
                                .equals(encounter.battlePlanet())) {
                    lostRoutedFleetNames.add(pf.name());
                }
            }
        }
        currentForces = currentForces.applySpaceBattleEndReactions(
                encounter.battlePlanet(),
                result.playerWon(),
                currentPolitics,
                random,
                frozenImprovements.isEnabled(Improvement.TRADE_ROUTES));
        reconcileFleetSelections();
        syncForcesToDispatcher();
        for (String fleetName : lostRoutedFleetNames) {
            hourSequence.appendTradeRouteEndedLog(
                    fleetName, encounter.battlePlanet(), LocalisedText.of(TextKey.ROUTE_REASON_LOST_COMBAT));
        }
        this.selectedBody = encounter.battleBody();
        this.selectedStarMapSystemId = encounter.battlePlanet().system().value();
        hourSequence.applySpaceBattleEndEffects(encounter.battlePlanet(), result.playerWon(), random);
        syncFromDispatcher();
        if (groundHandoff) {
            if (!encounter.playerAttack() && !ColonyCivilSimulator.HOME_BODY.equals(encounter.battleBody())) {
                throw new IllegalStateException("Unsupported non-home defensive ground handoff: "
                        + encounter.battleBody().taggedKey());
            }
            GroundEncounterRoster roster = GroundEncounterCollector.collect(
                    currentPolitics, currentForces, encounter.battleBody(), encounter.playerAttack());
            var draft = new GroundAssignmentDraft(roster);
            var groundEncounter = new PendingGroundEncounter(
                    encounter.battlePlanet(),
                    encounter.battleBody(),
                    encounter.attackerFaction(),
                    encounter.attackerDisplayName(),
                    encounter.playerAttack());
            this.activeGroundAssignment = new ActiveGroundAssignment(groundEncounter, nextGroundBattleId++, draft);
            this.activeGroundBattle = null;
            this.activeGroundResult = null;
        }
        return new CommandDispatchResult.Applied(
                result.playerWon() ? "Ended won space battle" : "Ended space battle",
                List.of("campaign", "navigation"));
    }

    boolean hasActiveGroundAssignment() {
        lock.requireHeld();
        return activeGroundAssignment != null;
    }

    boolean hasActiveGroundResult() {
        lock.requireHeld();
        return activeGroundResult != null;
    }

    boolean hasPendingGroundEncounter() {
        lock.requireHeld();
        return activeGroundAssignment != null || activeGroundBattle != null || activeGroundResult != null;
    }

    CommandDispatchResult assignGroundUnitSlot(GroundUnitType type) {
        lock.requireHeld();
        Objects.requireNonNull(type, "type");
        if (activeGroundAssignment == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No ground assignment screen is active");
        }
        if (!activeGroundAssignment.draft().assignSlot(type)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET,
                    "Cannot assign ground slot for " + type.key() + " (20-slot limit reached or reserve pool empty)");
        }
        return new CommandDispatchResult.Applied("Assigned ground slot for " + type.key(), List.of("campaign"));
    }

    CommandDispatchResult removeGroundUnitSlot(int slotIndex) {
        lock.requireHeld();
        if (activeGroundAssignment == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No ground assignment screen is active");
        }
        if (!activeGroundAssignment.draft().removeSlot(slotIndex)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Invalid ground assignment slot index: " + slotIndex);
        }
        return new CommandDispatchResult.Applied("Removed ground slot " + slotIndex, List.of("campaign"));
    }

    CommandDispatchResult adjustGroundUnitSlot(int slotIndex, int delta) {
        lock.requireHeld();
        if (activeGroundAssignment == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No ground assignment screen is active");
        }
        if (!activeGroundAssignment.draft().adjustSlot(slotIndex, delta)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Cannot adjust ground slot " + slotIndex + " by " + delta);
        }
        return new CommandDispatchResult.Applied(
                "Adjusted ground slot " + slotIndex + " by " + delta, List.of("campaign"));
    }

    CommandDispatchResult cancelGroundAttack() {
        lock.requireHeld();
        if (activeGroundAssignment == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No ground assignment screen is active");
        }
        PendingGroundEncounter enc = activeGroundAssignment.encounter();
        if (!enc.playerAttack()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cancel Attack is only available for offensive ground assaults");
        }
        this.selectedBody = enc.battleBody();
        this.selectedStarMapSystemId = enc.battlePlanet().system().value();
        this.activeGroundAssignment = null;
        return new CommandDispatchResult.Applied("Cancelled ground attack", List.of("campaign", "navigation"));
    }

    CommandDispatchResult startGroundBattle() {
        lock.requireHeld();
        if (activeGroundAssignment == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No ground assignment screen is active");
        }
        PendingGroundEncounter enc = activeGroundAssignment.encounter();
        long battleId = activeGroundAssignment.battleId();
        GroundCombatSimulator sim = GroundCombatSimulator.enter(activeGroundAssignment.draft(), random);
        this.activeGroundAssignment = null;
        this.activeGroundBattle = new ActiveGroundBattle(enc, battleId, sim);
        this.activeGroundResult = null;
        if (sim.isBattleOver()) {
            finaliseActiveGroundBattle(false);
            return new CommandDispatchResult.Applied(
                    "Completed ground battle upon entry", List.of("campaign", "navigation"));
        }
        return new CommandDispatchResult.Applied("Started tactical ground battle", List.of("campaign", "navigation"));
    }

    CommandDispatchResult stepGroundCombat(int ticks) {
        lock.requireHeld();
        if (activeGroundBattle == null || activeGroundResult != null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No active tactical ground battle to step");
        }
        for (int t = 0; t < ticks && !activeGroundBattle.simulator().isBattleOver(); t++) {
            activeGroundBattle.simulator().step(random);
        }
        if (activeGroundBattle.simulator().isBattleOver()) {
            finaliseActiveGroundBattle(false);
            return new CommandDispatchResult.Applied(
                    "Completed tactical ground battle step", List.of("campaign", "navigation"));
        }
        return new CommandDispatchResult.Applied("Stepped tactical ground battle", List.of("campaign"));
    }

    CommandDispatchResult selectGroundUnit(boolean ownSide, int slotIndex) {
        lock.requireHeld();
        if (activeGroundBattle == null || activeGroundResult != null) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "No active tactical ground battle");
        }
        if (!activeGroundBattle.simulator().selectUnit(ownSide, slotIndex)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET,
                    "Cannot select ground slot " + slotIndex + " (ownSide=" + ownSide + ")");
        }
        return new CommandDispatchResult.Applied("Selected ground unit slot " + slotIndex, List.of("campaign"));
    }

    CommandDispatchResult issueGroundMoveOrder(int slotIndex, int targetX, int targetY) {
        lock.requireHeld();
        if (activeGroundBattle == null || activeGroundResult != null) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "No active tactical ground battle");
        }
        OrderOutcome outcome = activeGroundBattle.simulator().issueMoveOrder(slotIndex, targetX, targetY);
        if (outcome != OrderOutcome.APPLIED) {
            return new CommandDispatchResult.Rejected(
                    mapGroundOrderRejection(outcome), "Ground move order rejected: " + outcome.name());
        }
        return new CommandDispatchResult.Applied(
                "Issued ground move order for slot " + slotIndex + " to (" + targetX + ", " + targetY + ")",
                List.of("campaign"));
    }

    CommandDispatchResult issueGroundAttackOrder(int slotIndex, int targetSlotIndex) {
        lock.requireHeld();
        if (activeGroundBattle == null || activeGroundResult != null) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "No active tactical ground battle");
        }
        OrderOutcome outcome = activeGroundBattle.simulator().issueAttackOrder(slotIndex, targetSlotIndex);
        if (outcome != OrderOutcome.APPLIED) {
            return new CommandDispatchResult.Rejected(
                    mapGroundOrderRejection(outcome), "Ground attack order rejected: " + outcome.name());
        }
        return new CommandDispatchResult.Applied(
                "Issued ground attack order for slot " + slotIndex + " targeting enemy " + targetSlotIndex,
                List.of("campaign"));
    }

    CommandDispatchResult toggleGroundCombatPause(boolean paused) {
        lock.requireHeld();
        if (activeGroundBattle == null || activeGroundResult != null) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "No active tactical ground battle");
        }
        activeGroundBattle.simulator().setPaused(paused);
        return new CommandDispatchResult.Applied(
                paused ? "Paused ground combat" : "Resumed ground combat", List.of("campaign"));
    }

    CommandDispatchResult retreatFromGroundCombat() {
        lock.requireHeld();
        if (activeGroundBattle == null || activeGroundResult != null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No pending ground tactical encounter");
        }
        finaliseActiveGroundBattle(true);
        return new CommandDispatchResult.Applied(
                "Retreated from tactical ground battle", List.of("campaign", "navigation"));
    }

    private void finaliseActiveGroundBattle(boolean retreated) {
        if (activeGroundBattle == null || activeGroundResult != null) {
            return;
        }
        long resultId = nextGroundResultId++;
        var outcome = activeGroundBattle.simulator().outcome(retreated);
        GroundBattleResult result = GroundBattleBooker.book(
                currentPolitics, currentForces, outcome, activeGroundBattle.battleId(), resultId);
        currentForces = result.updatedForces();
        syncForcesToDispatcher();
        if (testFaultAfterGroundCasualtyBooking) {
            testFaultAfterGroundCasualtyBooking = false;
            throw new IllegalStateException("Injected internal failure after ground casualty booking");
        }
        this.activeGroundResult = new SettledGroundResult(activeGroundBattle.encounter(), result);
        this.activeGroundBattle = null;
    }

    CommandDispatchResult endGroundBattle(long battleId, long resultId) {
        lock.requireHeld();
        if (activeGroundResult == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No settled ground battle result is awaiting END");
        }
        GroundBattleResult result = activeGroundResult.result();
        if (result.battleId() != battleId || result.resultId() != resultId) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET,
                    "Mismatched EndGroundBattle identity: expected ("
                            + result.battleId()
                            + ", "
                            + result.resultId()
                            + "), got ("
                            + battleId
                            + ", "
                            + resultId
                            + ")");
        }
        PendingGroundEncounter encounter = activeGroundResult.encounter();
        this.activeGroundResult = null;
        this.selectedBody = encounter.battleBody();
        this.selectedStarMapSystemId = encounter.battlePlanet().system().value();
        int facilityLimit = frozenImprovements.isEnabled(Improvement.EXTENDED_BUILDINGS)
                ? FacilityManager.UNBOUNDED_LIMIT
                : FacilityManager.STANDARD_LIMIT;
        hourSequence.applyGroundBattleEndEffects(
                encounter.battleBody(),
                encounter.playerAttack(),
                result.playerWon(),
                Optional.empty(),
                facilityLimit,
                random);
        syncFromDispatcher();
        return new CommandDispatchResult.Applied(
                result.playerWon() ? "Ended won ground battle" : "Ended ground battle",
                List.of("campaign", "navigation"));
    }

    private static RejectionReason mapGroundOrderRejection(OrderOutcome outcome) {
        return switch (outcome) {
            case BATTLE_ALREADY_OVER -> RejectionReason.WRONG_PHASE;
            case INVALID_SLOT, DEAD_UNIT, OUT_OF_BOUNDS, CELL_OCCUPIED, INVALID_TARGET ->
                RejectionReason.INVALID_TARGET;
            case APPLIED -> RejectionReason.NONE;
        };
    }

    boolean hasPendingSpaceEncounter() {
        lock.requireHeld();
        return activeSpaceBattle != null || activeSpaceResult != null;
    }

    boolean hasActiveSpaceResult() {
        lock.requireHeld();
        return activeSpaceResult != null;
    }

    boolean isActiveSpaceResultOffensiveDefeat() {
        lock.requireHeld();
        return activeSpaceResult != null
                && activeSpaceResult.encounter().playerAttack()
                && !activeSpaceResult.result().playerWon();
    }

    private boolean hasStationaryPlayerArmyAtPlanet(BodyRef.Planet battlePlanet) {
        for (OrderedEntityRegistry.Entry<PlayerFleet> entry : currentForces.playerFleets()) {
            PlayerFleet fleet = entry.value();
            if (fleet.kind() != FleetKind.ARMY || fleet.status().isTravelling()) {
                continue;
            }
            BodyRef body = fleet.targetBody().orElse(null);
            if (body != null
                    && body.parentRef().orElseGet(() -> (BodyRef.Planet) body).equals(battlePlanet)) {
                return true;
            }
        }
        return false;
    }

    private int currentFighterGrade() {
        return personnel
                .appointment(StaffRole.FIGHTER)
                .map(id -> PersonnelCatalogue.candidate(id).grade())
                .orElse(0);
    }

    private boolean isBodyOwnedByFaction(BodyRef body, FactionId factionId) {
        return currentPolitics.ownerOf(body).orElse(null) instanceof Politics.Foreign(FactionId owner)
                && owner.equals(factionId);
    }

    private LinkedHashMap<InventionId, ResearchKnowledge> buildKnowledgeMap() {
        var map = new LinkedHashMap<InventionId, ResearchKnowledge>(
                technology.inventionOrder().size());
        for (InventionId id : technology.inventionOrder()) {
            map.put(id, technology.knowledge(id));
        }
        return map;
    }

    CommandDispatchResult openTradeRouteBuilder() {
        lock.requireHeld();
        groupRenameActive = false;
        if (!frozenImprovements.isEnabled(Improvement.TRADE_ROUTES)) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_DISABLED);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (!currentForces.fleetAccess()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet operations require fleet access");
        }
        if (activeFleetListMode != FleetListMode.MOBILE) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_NO_TRADE_FLEETS);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        OrderedEntityRegistry.Entry<PlayerFleet> entry =
                resolveSelectedMobileFleet().orElse(null);
        if (entry == null) {
            return new CommandDispatchResult.Rejected(RejectionReason.WRONG_PHASE, "No mobile fleet selected");
        }
        PlayerFleet fleet = entry.value();
        if (fleet.kind() != FleetKind.TRADE) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_NO_TRADE_FLEETS);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (currentForces.tradeRouteOf(entry.id()).isPresent()) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_ALREADY_ACTIVE);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (fleet.status() == FleetStatus.APPROACHING_JUMP || fleet.status() == FleetStatus.HYPERSPACE_JUMP) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_IN_JUMP);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (personnel.experience(StaffRole.PILOT) <= 0) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_PILOT);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (!FleetEquipmentTables.hasFlightCapableShip(fleet)) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_SHIPS);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (FleetEquipmentTables.availableCargoRoomTonnes(fleet) <= 0L
                && TradeRouteTransfer.totalOreAboard(fleet.cargo()) <= 0L) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_NO_CARGO);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        destinationPickerOpen = true;
        destinationPickerFleetId = entry.id().sequenceDecimal();
        destinationPickerReturnScreen = NavigationScreen.GROUP_COMPOSITION;
        destinationPickerMode = DestinationPickerMode.TRADE_ROUTE;
        return new CommandDispatchResult.Applied("Opened Trade Route builder", List.of("navigation"));
    }

    CommandDispatchResult createTradeRoute(String fleetIdRaw, List<String> stopBodyIdsRaw) {
        lock.requireHeld();
        groupRenameActive = false;
        if (!frozenImprovements.isEnabled(Improvement.TRADE_ROUTES)) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_DISABLED);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (!currentForces.fleetAccess()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet operations require fleet access");
        }
        EntityId fleetId = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<PlayerFleet> entry =
                fleetId != null ? currentForces.playerFleet(fleetId).orElse(null) : null;
        if (entry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
        }
        PlayerFleet fleet = entry.value();
        if (fleet.kind() != FleetKind.TRADE) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_NO_TRADE_FLEETS);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (currentForces.tradeRouteOf(fleetId).isPresent()) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_ALREADY_ACTIVE);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (fleet.status() == FleetStatus.APPROACHING_JUMP || fleet.status() == FleetStatus.HYPERSPACE_JUMP) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_IN_JUMP);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (stopBodyIdsRaw.size() < TradeRoute.MIN_STOPS || stopBodyIdsRaw.size() > TradeRoute.MAX_STOPS) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_STOP_COUNT);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        var parsedStops = new ArrayList<BodyRef>(stopBodyIdsRaw.size());
        var seenStops = new HashSet<BodyRef>(stopBodyIdsRaw.size());
        for (String rawStop : stopBodyIdsRaw) {
            BodyRef ref = parseVisibleBodyRef(rawStop).orElse(null);
            if (ref == null) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET, "Unknown or undiscovered route stop: " + rawStop);
            }
            if (!seenStops.add(ref)) {
                LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_STOP_DUPLICATE);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET, TextCatalogue.keyEcho().format(rejected), rejected);
            }
            if (!isTradablePlayerStop(ref)) {
                LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_STOP_INVALID);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.INVALID_TARGET, TextCatalogue.keyEcho().format(rejected), rejected);
            }
            parsedStops.add(ref);
        }

        int pilotExp = personnel.experience(StaffRole.PILOT);
        if (pilotExp <= 0) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_PILOT);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (!FleetEquipmentTables.hasFlightCapableShip(fleet)) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_MOVE_NO_SHIPS);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        long room = FleetEquipmentTables.availableCargoRoomTonnes(fleet);
        if (room <= 0L && TradeRouteTransfer.totalOreAboard(fleet.cargo()) <= 0L) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_NO_CARGO);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        CommandDispatchResult reachGate = validateRouteReachability(fleet, parsedStops);
        if (reachGate != null) {
            return reachGate;
        }

        destinationPickerOpen = false;
        destinationPickerFleetId = "";
        destinationPickerMode = DestinationPickerMode.MANUAL;

        int initialTargetIdx = room <= 0L ? 0 : 1;
        BodyRef initialTarget = parsedStops.get(initialTargetIdx);
        var route = new TradeRoute(fleetId, parsedStops, initialTargetIdx, 1, TradeRoutePhase.FLYING, 0, true);

        if (!fleet.status().isTravelling() && fleet.targetBody().equals(Optional.of(initialTarget))) {
            if (initialTargetIdx == 0) {
                long hubCap = resolveBodyCapacityTonnes(initialTarget);
                long unloadable =
                        TradeRouteTransfer.totalUnloadableTonnes(stores.oresOn(initialTarget), fleet.cargo(), hubCap);
                if (unloadable > 0L) {
                    dockRouteFleetAtCreation(fleetId, initialTarget, route);
                } else {
                    boolean nextArmed = true;
                    if (TradeRouteTransfer.totalOreAboard(fleet.cargo()) > 0L) {
                        hourSequence.appendMessageLog(new RetainedEconomyState.MessageLogEntry(
                                hourSequence.date().year(),
                                hourSequence.date().month(),
                                hourSequence.date().day(),
                                hourSequence.date().hour(),
                                "TRADE_ROUTE_HUB_FULL",
                                initialTarget.taggedKey(),
                                fleet.name(),
                                LocalisedText.of(
                                        TextKey.ROUTE_HUB_FULL_LOG,
                                        Map.of(
                                                "fleet",
                                                fleet.name(),
                                                "body",
                                                resolveBodyDisplayName(initialTarget.taggedKey()))),
                                0));
                        nextArmed = false;
                    }
                    TradeRoute nextRoute = route.withNextLeg(1, 1, nextArmed);
                    launchRouteFleetAtCreation(fleetId, nextRoute);
                }
            } else {
                boolean hasOre = TradeRouteTransfer.hasPositiveOre(stores.oresOn(initialTarget));
                if (hasOre) {
                    dockRouteFleetAtCreation(fleetId, initialTarget, route);
                } else {
                    boolean hasCargo = TradeRouteTransfer.totalOreAboard(fleet.cargo()) > 0L;
                    TradeRoute nextRoute = HourSequence.advanceAfterPickupStop(route, false, hasCargo, true, true);
                    launchRouteFleetAtCreation(fleetId, nextRoute);
                }
            }
        } else {
            launchRouteFleetAtCreation(fleetId, route);
        }
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied(
                "Started automated trade route for " + fleet.name(), List.of("campaign", "navigation"));
    }

    CommandDispatchResult deleteTradeRoute(String fleetIdRaw) {
        lock.requireHeld();
        groupRenameActive = false;
        if (!frozenImprovements.isEnabled(Improvement.TRADE_ROUTES)) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_DISABLED);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        EntityId fleetId = parseEntityId(EntityKind.PLAYER_FLEET, fleetIdRaw).orElse(null);
        OrderedEntityRegistry.Entry<PlayerFleet> entry =
                fleetId != null ? currentForces.playerFleet(fleetId).orElse(null) : null;
        if (entry == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Unknown mobile fleet group: " + fleetIdRaw);
        }
        if (currentForces.tradeRouteOf(fleetId).isEmpty()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet group does not have an active automated trade route");
        }
        currentForces = currentForces.withoutTradeRoute(fleetId);
        syncForcesToDispatcher();
        return new CommandDispatchResult.Applied(
                "Deleted automated trade route for " + entry.value().name(), List.of("campaign"));
    }

    CommandDispatchResult openTradeRouteInspector() {
        lock.requireHeld();
        groupRenameActive = false;
        if (!frozenImprovements.isEnabled(Improvement.TRADE_ROUTES)) {
            LocalisedText rejected = LocalisedText.of(TextKey.REJECT_ROUTE_DISABLED);
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, TextCatalogue.keyEcho().format(rejected), rejected);
        }
        if (!currentForces.fleetAccess()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Fleet operations require fleet access");
        }
        OrderedEntityRegistry.Entry<PlayerFleet> selected =
                resolveSelectedMobileFleet().orElse(null);
        if (selected == null || selected.value().kind() != FleetKind.TRADE) {
            EntityId firstTradeId = null;
            for (OrderedEntityRegistry.Entry<PlayerFleet> candidate : currentForces.playerFleets()) {
                if (candidate.value().kind() == FleetKind.TRADE) {
                    firstTradeId = candidate.id();
                    break;
                }
            }
            if (firstTradeId == null) {
                return new CommandDispatchResult.Rejected(
                        RejectionReason.WRONG_PHASE, "No Trade fleet groups available");
            }
            selectedMobileFleetId = firstTradeId.sequenceDecimal();
        }
        activeFleetListMode = FleetListMode.MOBILE;
        return new CommandDispatchResult.Applied("Opened Trade Route Inspector", List.of("navigation"));
    }

    private boolean isTradablePlayerStop(BodyRef body) {
        if (!currentPolitics.isOwnedByPlayer(body)) {
            return false;
        }
        ColonyState colony = colonies.get(body);
        boolean founded = colony != null && colony.founded();
        boolean hasDroids = bodyDroids.getOrDefault(body, 0) > 0;
        if (!founded && !hasDroids) {
            return false;
        }
        if (Surfaces.GASEOUS.equals(catalogue.bodyByRef(body).surfaceProfile())) {
            return false;
        }
        return true;
    }

    private CommandDispatchResult validateRouteReachability(PlayerFleet fleet, List<BodyRef> stops) {
        SystemId curSys = fleet.targetSystem();
        SystemId hubSys = stops.getFirst().system();
        boolean hasGalleon = fleet.composition().slot(0, 3).count() > 0;
        int pilotGrade = personnel
                .appointment(StaffRole.PILOT)
                .map(id -> PersonnelCatalogue.candidate(id).grade())
                .orElse(0);
        int curOrd = systemOrdinal(catalogue, curSys);
        int hubOrd = systemOrdinal(catalogue, hubSys);
        for (BodyRef stop : stops) {
            SystemId stopSys = stop.system();
            boolean needCurrentJump = !curSys.equals(stopSys);
            boolean needLoopJump = !hubSys.equals(stopSys);
            if (!needCurrentJump && !needLoopJump) {
                continue;
            }
            if (!hasGalleon) {
                LocalisedText rejected = LocalisedText.of(TextKey.REJECT_INTERSTELLAR_NO_HYPERDRIVE);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.NO_HYPERDRIVE, TextCatalogue.keyEcho().format(rejected), rejected);
            }
            int stopOrd = systemOrdinal(catalogue, stopSys);
            boolean okCur = !needCurrentJump || pilotGrade == 3 || (pilotGrade == 2 && curOrd < 4 && stopOrd < 4);
            boolean okLoop = !needLoopJump || pilotGrade == 3 || (pilotGrade == 2 && hubOrd < 4 && stopOrd < 4);
            if (!okCur || !okLoop) {
                LocalisedText rejected = LocalisedText.of(TextKey.REJECT_INTERSTELLAR_PILOT_RANGE);
                return new CommandDispatchResult.Rejected(
                        RejectionReason.PILOT_OUT_OF_RANGE,
                        TextCatalogue.keyEcho().format(rejected),
                        rejected);
            }
        }
        return null;
    }

    private long resolveBodyCapacityTonnes(BodyRef body) {
        ColonyState colony = colonies.get(body);
        boolean founded = colony != null && colony.founded();
        boolean pendingFounding = colony != null && colony.foundingPending();
        int droids = bodyDroids.getOrDefault(body, 0);
        return BodyCapacityResolver.resolveCapacityTonnes(
                body,
                currentForces,
                true,
                founded,
                pendingFounding,
                droids,
                frozenImprovements.isEnabled(Improvement.STATION_EXPANSION));
    }

    private void dockRouteFleetAtCreation(EntityId fleetId, BodyRef body, TradeRoute route) {
        if (reconnaissance != null) {
            reconnaissance.grantInfoCapped(body, 6, 6);
        }
        currentForces = currentForces.updatePlayerFleetAndTradeRoute(
                fleetId,
                f -> new PlayerFleet(f.name(), f.kind(), FleetStatus.DOCKED, body, 0, 0, 0, f.composition(), f.cargo()),
                route.withStartedDocking());
    }

    private void launchRouteFleetAtCreation(EntityId fleetId, TradeRoute route) {
        BodyRef targetStop = route.currentTarget();
        currentForces = currentForces.updatePlayerFleetAndTradeRoute(
                fleetId, f -> HourSequence.buildLaunchedTradeLeg(f, targetStop, random), route);
    }

    HourSequence hourSequenceForTesting() {
        lock.requireHeld();
        return hourSequence;
    }

    Stores storesForTesting() {
        lock.requireHeld();
        return stores;
    }

    void setFleetCargoForTesting(EntityId fleetId, FleetCargo cargo) {
        lock.requireHeld();
        currentForces = currentForces.updatePlayerFleet(
                fleetId,
                f -> new PlayerFleet(
                        f.name(),
                        f.kind(),
                        f.status(),
                        f.target(),
                        f.leg1Work(),
                        f.jumpWork(),
                        f.leg2Work(),
                        f.composition(),
                        cargo));
        syncForcesToDispatcher();
    }

    void setFleetOrbitingForTesting(EntityId fleetId, BodyRef body) {
        lock.requireHeld();
        currentForces = currentForces.updatePlayerFleet(
                fleetId,
                f -> new PlayerFleet(
                        f.name(), f.kind(), FleetStatus.ORBITING, body, 0, 0, 0, f.composition(), f.cargo()));
        syncForcesToDispatcher();
    }

    void setBodyOwnerForTesting(BodyRef body, FactionId owner) {
        lock.requireHeld();
        if (owner == null) {
            currentPolitics = currentPolitics.claimBodyForPlayer(body, false);
            colonies.putIfAbsent(body, ColonyState.founded(1_000, 0, 2, 50.0, ColonyHazardState.NONE));
        } else {
            currentPolitics = currentPolitics.claimBodyForFaction(body, owner, false);
        }
        hourSequence.setPolitics(currentPolitics);
    }

    void hirePilotForTesting(String candidateId) {
        lock.requireHeld();
        personnel.hire(candidateId, new Treasury(1_000_000L, 0));
    }

    void clearFleetCompositionForTesting(EntityId fleetId) {
        lock.requireHeld();
        currentForces = currentForces.updatePlayerFleet(
                fleetId,
                f -> new PlayerFleet(
                        f.name(),
                        f.kind(),
                        f.status(),
                        f.target(),
                        f.leg1Work(),
                        f.jumpWork(),
                        f.leg2Work(),
                        FleetComposition.empty(),
                        f.cargo()));
        syncForcesToDispatcher();
    }

    void restoreGalleonForTesting(EntityId fleetId) {
        lock.requireHeld();
        currentForces = currentForces.updatePlayerFleet(
                fleetId,
                f -> new PlayerFleet(
                        f.name(),
                        f.kind(),
                        f.status(),
                        f.target(),
                        f.leg1Work(),
                        f.jumpWork(),
                        f.leg2Work(),
                        FleetComposition.empty().withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0)),
                        f.cargo()));
        syncForcesToDispatcher();
    }
}
