package org.openreunion.headless;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.openreunion.headless.LiberationPolicyConfig.EnhancedExerciseEvidence;
import org.openreunion.model.BattleSide;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.StaffRole;
import org.openreunion.model.UnitClass;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.PersonnelView.CandidateView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.session.projection.TerminalOutcome;

/**
 * Deterministic public-observation policy driving the complete natural campaign through Earth liberation.
 *
 * <p>Delegates pre-Earth campaign progression to {@link RigelToEarthPolicy}, reinforces {@code Strike} at Home with a
 * space-dominant escort and a compact probing ground wave, suffers an actual ground defeat while inflicting persistent
 * defender casualties, manufactures and equips paid Home replacements after settlement, retries against the retained
 * Earth defenders until decisive liberation, acknowledges faction elimination into {@code VICTORY_ENDING}, and exits
 * cleanly.
 */
public final class LiberationPolicy {

    private static final String AMNESTY = "amnesty";
    private static final String HOME = DefenceSupport.HOME;
    private static final String APOLLO = DefenceSupport.APOLLO;
    private static final String PENELOPE = "amnesty.p4.m4";
    private static final String SUN = "sun";
    private static final String EARTH = "sun.p3";

    private static final int HOME_LOCAL_TANKS = 65;
    private static final int HOME_LOCAL_AIRCRAFT = 50;
    private static final int HOME_LOCAL_ML = 45;
    // In qualificationMode, use combined-arms 65 BT + 35..60 Aircraft + 25 ML (3+6+5 = 14 <= 20 Home ground slots).
    private static final int QUAL_HOME_LOCAL_TANKS = 65;
    private static final int QUAL_HOME_LOCAL_AIRCRAFT_FLOOR = 35;
    private static final int QUAL_HOME_LOCAL_AIRCRAFT = 60;
    private static final int QUAL_HOME_LOCAL_ML = 25;

    private static final String STRIKE = "Strike";
    private static final String ENVOY = "Jade Envoy";
    private static final String HAULER = DefenceSupport.HAULER;
    private static final String EARTHLING = "earthling";

    private static final String STARFIGHTER = "starfighter";
    private static final String DESTROYER = "destroyer";
    private static final String CRUISER = "cruiser";
    private static final String TROOPER = "trooper";
    private static final String BATTLE_TANK = "battle-tank";
    private static final String AIRCRAFT = "aircraft";
    private static final String MISSILE_LAUNCHER = "missile-launcher";
    private static final String SPACE_STATION = "space-station";
    private static final String TRADE_SHIP = DefenceSupport.TRADE_SHIP;
    private static final String LASER_CANNON = "laser-cannon";
    private static final String TWIN_LASER_GUN = "twin-laser-gun";
    private static final String MISSILE = "missile";
    private static final String PLASMA_GUN = "plasma-gun";

    private static final int MAX_GROUND_SLOTS = 20;
    private static final int COMBAT_STEP_TICKS = 20;
    private static final String STADIUM = "stadium";
    private static final String NUCLEAR = "nuclear-generator";
    private static final String UNIVERSITY = "university";
    private static final String MINER_STATION = DefenceSupport.MINER_STATION;
    private static final long ENHANCED_COURSE_SAFE_CREDITS = 100_000L;
    private static final int MAX_UNIVERSITY_EXERCISE_ATTEMPTS = 12;
    private static final int MAX_STATION_EXERCISE_ATTEMPTS = 8;
    private static final int MAX_TRADE_ROUTE_EXERCISE_ATTEMPTS = 6;
    private static final int TRADE_ROUTE_TIMEOUT_HOURS = 480;
    private static final int MAX_PLACEMENT_CELLS = DefenceSupport.PLACEMENT_COLUMNS * DefenceSupport.PLACEMENT_ROWS;

    // Wave 1: Space-dominant escort plus compact probing ground wave that guarantees space win + persistent
    // defender casualties before ground defeat.
    private static final int WAVE1_CRUISERS = 1;
    private static final int WAVE1_DESTROYERS = 10;
    private static final int WAVE1_STARFIGHTERS = 125;
    private static final int WAVE1_TROOPERS = 20;
    private static final int WAVE1_TANKS = 30;
    private static final int WAVE1_AIRCRAFT = 20;
    private static final int WAVE1_ML = 10;

    // Wave 2: Decisive reinforced army (fits cleanly in 20 ground slots: 1*20 + 2*55 + 6*55 + 7*35 = 16 slots) +
    // escort.
    private static final int WAVE2_CRUISERS = 1;
    private static final int WAVE2_DESTROYERS = 10;
    private static final int WAVE2_STARFIGHTERS = 125;
    private static final int WAVE2_TROOPERS = 20;
    private static final int WAVE2_TANKS = 55;
    private static final int WAVE2_AIRCRAFT = 55;
    private static final int WAVE2_ML = 35;

    // Qualification single-wave decisive Earth liberation army: 30T(1) + 60BT(2) + 80A(8) + 45ML(9) = 20 slots exact.
    private static final int QUAL_WAVE1_TROOPERS = 30;
    private static final int QUAL_WAVE1_TANKS = 60;
    private static final int QUAL_WAVE1_AIRCRAFT = 80;
    private static final int QUAL_WAVE1_ML = 45;

    private record ProductionCost(
            String recipeId,
            long credits,
            int detoxin,
            int energon,
            int kremir,
            int lepitium,
            int raenium,
            int texon) {}

    private record EquipSpec(
            String unitRecipe,
            FleetEquipmentCategory category,
            int row,
            int slot,
            int[] weaponsPerUnit,
            String[] weaponRecipes) {}

    private static final ProductionCost COST_CRUISER =
            new ProductionCost(CRUISER, 340_000L, 10_000, 18_675, 12_377, 6_665, 1_200, 2_860);
    private static final ProductionCost COST_DESTROYER =
            new ProductionCost(DESTROYER, 38_000L, 7_500, 13_500, 2_056, 8_000, 2_000, 1_530);
    private static final ProductionCost COST_STARFIGHTER =
            new ProductionCost(STARFIGHTER, 8_400L, 1_490, 1_730, 506, 490, 120, 515);
    private static final ProductionCost COST_TROOPER =
            new ProductionCost(TROOPER, 4_500L, 1_000, 970, 60, 335, 130, 236);
    private static final ProductionCost COST_TANK =
            new ProductionCost(BATTLE_TANK, 6_000L, 1_300, 1_215, 66, 95, 780, 150);
    private static final ProductionCost COST_AIRCRAFT =
            new ProductionCost(AIRCRAFT, 17_000L, 700, 2_455, 1_455, 500, 200, 200);
    private static final ProductionCost COST_ML =
            new ProductionCost(MISSILE_LAUNCHER, 26_000L, 630, 510, 345, 48, 90, 0);
    private static final ProductionCost COST_SPACE_STATION =
            new ProductionCost(SPACE_STATION, 28_500L, 60_000, 48_000, 6_590, 2_585, 2_000, 3_270);
    private static final ProductionCost COST_TRADE_SHIP =
            new ProductionCost(TRADE_SHIP, 4_590L, 300, 1_625, 366, 355, 0, 0);
    private static final ProductionCost COST_PLASMA =
            new ProductionCost(PLASMA_GUN, 5_000L, 290, 35, 156, 335, 599, 2_300);
    private static final ProductionCost COST_MISSILE = new ProductionCost(MISSILE, 3_000L, 40, 50, 60, 50, 80, 300);
    private static final ProductionCost COST_TWIN_LASER =
            new ProductionCost(TWIN_LASER_GUN, 2_650L, 85, 75, 35, 25, 118, 0);
    private static final ProductionCost COST_LASER = new ProductionCost(LASER_CANNON, 1_550L, 50, 35, 16, 15, 78, 0);

    private static final String[] SHIP_WEAPON_RECIPES = {LASER_CANNON, TWIN_LASER_GUN, MISSILE, PLASMA_GUN};
    private static final String[] GROUND_WEAPON_RECIPES = {LASER_CANNON, TWIN_LASER_GUN, MISSILE, ""};

    private static final List<EquipSpec> STRIKE_EQUIP_SPECS = List.of(
            new EquipSpec(
                    CRUISER, FleetEquipmentCategory.SPACE_SHIPS, 0, 3, new int[] {0, 0, 6, 3}, SHIP_WEAPON_RECIPES),
            new EquipSpec(
                    DESTROYER, FleetEquipmentCategory.SPACE_SHIPS, 0, 2, new int[] {0, 2, 4, 1}, SHIP_WEAPON_RECIPES),
            new EquipSpec(
                    STARFIGHTER, FleetEquipmentCategory.SPACE_SHIPS, 0, 1, new int[] {0, 4, 1, 0}, SHIP_WEAPON_RECIPES),
            new EquipSpec(
                    TROOPER, FleetEquipmentCategory.GROUND_UNITS, 1, 0, new int[] {1, 0, 0, 0}, GROUND_WEAPON_RECIPES),
            new EquipSpec(
                    BATTLE_TANK,
                    FleetEquipmentCategory.GROUND_UNITS,
                    1,
                    1,
                    new int[] {3, 1, 0, 0},
                    GROUND_WEAPON_RECIPES),
            new EquipSpec(
                    AIRCRAFT, FleetEquipmentCategory.GROUND_UNITS, 1, 2, new int[] {0, 4, 1, 0}, GROUND_WEAPON_RECIPES),
            new EquipSpec(
                    MISSILE_LAUNCHER,
                    FleetEquipmentCategory.GROUND_UNITS,
                    1,
                    3,
                    new int[] {0, 0, 5, 0},
                    GROUND_WEAPON_RECIPES));

    private final LiberationPolicyConfig config;
    private final RigelToEarthPolicy prefix;
    private boolean prefixSettled;
    private int homeDefenceBattlesWon;
    private boolean wave1HomeFortified;
    private boolean wave1Outfitted;
    private boolean firstGroundLossSettled;
    private boolean wave2OrdersPlaced;
    private boolean wave2Outfitted;
    private int placementCell = 6 * DefenceSupport.PLACEMENT_COLUMNS;
    private int placementAttempts;
    private final List<String> traceEvents = new ArrayList<>();

    private int maxConcurrentUniversityCourses;
    private int universityExerciseAttempts;
    private boolean universityExerciseExhausted;
    private static final int MIN_DEVELOPER_COURSE = 1;
    private static final int MAX_DEVELOPER_COURSE = 4;
    private static final int MAX_DEVELOPER_SKILL_LEVEL = 9;
    private StaffRole pendingEnhancedCourseRole;
    private int pendingEnhancedCourseCode;
    private final Set<Integer> rejectedDeveloperCourses = new LinkedHashSet<>();
    private int maxMinerStationsOnOutpost;
    private String stationExpansionBodyId = "";
    private String stationTargetBodyId = "";
    private String activeStationFleetId = "";
    private final Set<String> rejectedStationBodies = new LinkedHashSet<>();
    private int stationExerciseAttempts;
    private boolean stationExerciseExhausted;
    private boolean automatedTradeRouteTransferred;
    private String activeTradeRouteFleetId = "";
    private long activeTradeRoutePeakCargo;
    private int tradeRouteStartHour = -1;
    private int stationIdleStartHour = -1;
    private int tradeRouteExerciseAttempts;
    private boolean tradeRouteExerciseExhausted;
    private boolean storageAlertObserved;
    private boolean autosaveEnabled;

    private final EnhancedExerciseTracker tracker;

    /** Creates a public-observation liberation policy with the standard energy-shield default. */
    public LiberationPolicy() {
        this(LiberationPolicyConfig.referenceDefaults());
    }

    /** Creates a public-observation liberation policy specifying optional energy-shield construction. */
    public LiberationPolicy(boolean buildEnergyShield) {
        this(LiberationPolicyConfig.builder()
                .hero(HeroId.HERO_ONE)
                .buildEnergyShield(buildEnergyShield)
                .build());
    }

    /** Creates a public-observation liberation policy configured by {@code config}. */
    public LiberationPolicy(LiberationPolicyConfig config) {
        this.config = Objects.requireNonNull(config, "config");
        this.tracker = (config.qualificationMode() && config.exerciseEnhancedImprovements())
                ? new EnhancedExerciseTracker()
                : null;
        var leaguePrefix = new LeagueResolutionPolicy(
                config.leagueConquestOrder(), config.eranAlliance(), config.qualificationMode(), this.tracker);
        this.prefix = new RigelToEarthPolicy(
                config.buildEnergyShield(), leaguePrefix, config.qualificationMode(), this.tracker);
    }

    private LiberationPolicy(LiberationPolicy other) {
        this.config = other.config;
        this.tracker = other.tracker != null ? other.tracker.copy() : null;
        this.prefix = other.prefix.copy(this.tracker);
        this.prefixSettled = other.prefixSettled;
        this.homeDefenceBattlesWon = other.homeDefenceBattlesWon;
        this.wave1HomeFortified = other.wave1HomeFortified;
        this.wave1Outfitted = other.wave1Outfitted;
        this.firstGroundLossSettled = other.firstGroundLossSettled;
        this.wave2OrdersPlaced = other.wave2OrdersPlaced;
        this.wave2Outfitted = other.wave2Outfitted;
        this.placementCell = other.placementCell;
        this.placementAttempts = other.placementAttempts;
        this.maxConcurrentUniversityCourses = other.maxConcurrentUniversityCourses;
        this.universityExerciseAttempts = other.universityExerciseAttempts;
        this.universityExerciseExhausted = other.universityExerciseExhausted;
        this.pendingEnhancedCourseRole = other.pendingEnhancedCourseRole;
        this.pendingEnhancedCourseCode = other.pendingEnhancedCourseCode;
        this.rejectedDeveloperCourses.addAll(other.rejectedDeveloperCourses);
        this.maxMinerStationsOnOutpost = other.maxMinerStationsOnOutpost;
        this.stationExpansionBodyId = other.stationExpansionBodyId;
        this.stationTargetBodyId = other.stationTargetBodyId;
        this.activeStationFleetId = other.activeStationFleetId;
        this.rejectedStationBodies.addAll(other.rejectedStationBodies);
        this.stationExerciseAttempts = other.stationExerciseAttempts;
        this.stationExerciseExhausted = other.stationExerciseExhausted;
        this.stationIdleStartHour = other.stationIdleStartHour;
        this.automatedTradeRouteTransferred = other.automatedTradeRouteTransferred;
        this.activeTradeRouteFleetId = other.activeTradeRouteFleetId;
        this.activeTradeRoutePeakCargo = other.activeTradeRoutePeakCargo;
        this.tradeRouteStartHour = other.tradeRouteStartHour;
        this.tradeRouteExerciseAttempts = other.tradeRouteExerciseAttempts;
        this.tradeRouteExerciseExhausted = other.tradeRouteExerciseExhausted;
        this.storageAlertObserved = other.storageAlertObserved;
        this.autosaveEnabled = other.autosaveEnabled;
    }

    /** Returns an immutable snapshot of enhanced-improvement exercise evidence gathered during this run. */
    public EnhancedExerciseEvidence enhancedEvidence() {
        if (tracker == null) {
            return new EnhancedExerciseEvidence(
                    maxConcurrentUniversityCourses,
                    maxMinerStationsOnOutpost,
                    stationExpansionBodyId,
                    automatedTradeRouteTransferred,
                    storageAlertObserved,
                    autosaveEnabled);
        }
        EnhancedExerciseEvidence tracked = tracker.toEvidence();
        int maxUni = Math.max(maxConcurrentUniversityCourses, tracked.maxConcurrentUniversityCourses());
        int maxMiners = Math.max(maxMinerStationsOnOutpost, tracked.maxMinerStationsOnOutpost());
        String bodyId = tracked.maxMinerStationsOnOutpost() >= maxMinerStationsOnOutpost
                        && !tracked.stationExpansionBodyId().isEmpty()
                ? tracked.stationExpansionBodyId()
                : stationExpansionBodyId;
        return new EnhancedExerciseEvidence(
                maxUni,
                maxMiners,
                bodyId,
                automatedTradeRouteTransferred || tracked.automatedTradeRouteTransferred(),
                storageAlertObserved || tracked.storageAlertObserved(),
                autosaveEnabled || tracked.autosaveEnabled());
    }

    private void recordEvent(String event) {
        if (traceEvents.size() > 80) {
            traceEvents.removeFirst();
        }
        traceEvents.add(event);
    }

    /** Returns an independent stateful copy for matched-next-draw save-reload differentials. */
    public LiberationPolicy copy() {
        return new LiberationPolicy(this);
    }

    /** Advances {@code session} within {@code maxSteps} until reaching {@code goal}. */
    public CampaignPlaythroughPolicy.RunResult advanceTo(PlaySession session, LiberationLandmark goal, int maxSteps) {
        return advanceUntil(session, goal, _ -> false, maxSteps);
    }

    /** Advances {@code session} within {@code maxSteps} until reaching {@code goal}, reporting via {@code hook}. */
    public CampaignPlaythroughPolicy.RunResult advanceTo(
            PlaySession session, LiberationLandmark goal, int maxSteps, PolicyRunHook hook) {
        return advanceUntil(session, goal, _ -> false, maxSteps, hook);
    }

    /**
     * Advances {@code session} within {@code maxSteps} until either {@code goal} or {@code pause} evaluates true on
     * public observations.
     */
    public CampaignPlaythroughPolicy.RunResult advanceUntil(
            PlaySession session, LiberationLandmark goal, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, goal, pause, maxSteps, PolicyRunHook.unbounded());
    }

    /**
     * Advances {@code session} within {@code maxSteps} until either {@code goal} or {@code pause} evaluates true on
     * public observations, recording commands and observations into {@code hook}.
     */
    public CampaignPlaythroughPolicy.RunResult advanceUntil(
            PlaySession session,
            LiberationLandmark goal,
            Predicate<SessionProjection> pause,
            int maxSteps,
            PolicyRunHook hook) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(goal, "goal");
        Objects.requireNonNull(pause, "pause");
        Objects.requireNonNull(hook, "hook");
        if (maxSteps <= 0) {
            throw new IllegalArgumentException("maxSteps must be positive: " + maxSteps);
        }

        long baseCount = hook.commandsExecuted();
        SessionProjection projection = session.gateway().readProjection();
        syncStateFromProjection(projection);
        if (reached(goal, projection) || pause.test(projection)) {
            return hook.finish(true, baseCount, "Reached " + goal + " immediately", projection);
        }

        if (!prefixSettled && !isAlreadyPastEarthReady(projection)) {
            while (!(projection.campaign() instanceof CampaignView.Active)
                    && hook.remainingSteps(baseCount, maxSteps) > 0L) {
                var before = projection;
                GameCommand intro = choose(goal, projection);
                CommandOutcome outcome = session.gateway()
                        .submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, intro));
                projection = outcome.projection();
                hook.record(intro, before, outcome, false);
                if (outcome.status() != CommandStatus.APPLIED && outcome.status() != CommandStatus.TERMINAL) {
                    return hook.finish(
                            false,
                            baseCount,
                            "Intro command rejected: " + intro + " -> " + outcome.detail(),
                            projection);
                }
                syncStateFromProjection(projection);
                if (reached(goal, projection) || pause.test(projection)) {
                    return hook.finish(
                            true,
                            baseCount,
                            "Stopped at milestone (" + (hook.commandsExecuted() - baseCount) + " cmds)",
                            projection);
                }
            }
            if (!(projection.campaign() instanceof CampaignView.Active)) {
                return hook.finish(
                        false, baseCount, "Step budget " + maxSteps + " exhausted before campaign start", projection);
            }
            Predicate<SessionProjection> prefixStop = proj ->
                    pause.test(proj) || (goal == LiberationLandmark.EARTH_ASSAULT_READY && isEarthAssaultReady(proj));
            int remainingBudget = hook.remainingDelegateSteps(baseCount, maxSteps);
            CampaignPlaythroughPolicy.RunResult prefixRun = prefix.advanceUntil(
                    session, RigelToEarthLandmark.EARTH_ASSAULT_READY, prefixStop, remainingBudget, hook);
            projection = prefixRun.projection();
            syncStateFromProjection(projection);
            if (!prefixRun.stopped()) {
                return hook.finish(
                        false,
                        baseCount,
                        "Prefix stalled before EARTH_ASSAULT_READY: " + prefixRun.detail(),
                        projection);
            }
            if (isEarthAssaultReady(projection)) {
                prefixSettled = true;
            }
            if (reached(goal, projection) || pause.test(projection)) {
                return hook.finish(
                        true,
                        baseCount,
                        "Stopped at milestone (" + (hook.commandsExecuted() - baseCount) + " cmds)",
                        projection);
            }
        } else {
            prefixSettled = true;
        }

        while (hook.remainingSteps(baseCount, maxSteps) > 0L) {
            if (projection.activeScreen() == NavigationScreen.EXITED && goal != LiberationLandmark.CLEAN_EXIT) {
                return hook.finish(
                        false, baseCount, "Session exited unexpectedly at " + projection.revision(), projection);
            }
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING) {
                return hook.finish(
                        false,
                        baseCount,
                        "Reached DEFEAT_ENDING before "
                                + goal
                                + " homeWins="
                                + homeDefenceBattlesWon
                                + " trace="
                                + traceEvents,
                        projection);
            }
            var before = projection;
            GameCommand next = choose(goal, projection);
            boolean endingLossBattle = projection.activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT
                    && next instanceof GameCommand.EndGroundBattle
                    && projection.campaign() instanceof CampaignView.Active active
                    && active.economy().groundCombat().result().active()
                    && active.economy().groundCombat().result().playerAttack()
                    && !active.economy().groundCombat().result().playerWon();
            boolean endingHomeDefenceWin = projection.activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT
                    && next instanceof GameCommand.EndGroundBattle
                    && projection.campaign() instanceof CampaignView.Active active
                    && active.economy().groundCombat().result().active()
                    && !active.economy().groundCombat().result().playerAttack()
                    && active.economy().groundCombat().result().playerWon()
                    && HOME.equals(active.economy().groundCombat().result().battleBodyId());

            CommandOutcome outcome =
                    session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, next));
            projection = outcome.projection();
            boolean spatialRetry = next instanceof GameCommand.PlaceFacility
                    && outcome.status() == CommandStatus.REJECTED
                    && ApolloSurveyPolicy.isSpatialPlacementRefusal(outcome.detail())
                    && placementAttempts + 1 < MAX_PLACEMENT_CELLS;
            hook.record(next, before, outcome, spatialRetry);

            if (outcome.status() == CommandStatus.APPLIED || outcome.status() == CommandStatus.TERMINAL) {
                if (tracker != null) {
                    tracker.recordCommandOutcome(next, outcome, projection);
                }
                if (next instanceof GameCommand.PlaceFacility) {
                    placementAttempts = 0;
                }
                if (next instanceof GameCommand.ConfirmCourseQuote && pendingEnhancedCourseRole != null) {
                    pendingEnhancedCourseRole = null;
                    pendingEnhancedCourseCode = 0;
                }
                if (next instanceof GameCommand.CancelCourseQuote && pendingEnhancedCourseRole != null) {
                    pendingEnhancedCourseRole = null;
                    pendingEnhancedCourseCode = 0;
                }
                if (next instanceof GameCommand.CreateTradeRoute create
                        && config.exerciseEnhancedImprovements()
                        && projection.campaign() instanceof CampaignView.Active activeAfter) {
                    activeTradeRouteFleetId = create.fleetId();
                    activeTradeRoutePeakCargo = 0L;
                    tradeRouteStartHour = activeAfter.elapsedHours();
                }
                if (endingLossBattle) {
                    firstGroundLossSettled = true;
                }
                if (endingHomeDefenceWin) {
                    homeDefenceBattlesWon++;
                }
                if (firstGroundLossSettled
                        && !wave2Outfitted
                        && next instanceof GameCommand.ConfirmManufacturingOrder) {
                    wave2OrdersPlaced = true;
                }
            } else {
                if (spatialRetry) {
                    placementCell = (placementCell + 1) % MAX_PLACEMENT_CELLS;
                    placementAttempts++;
                    syncStateFromProjection(projection);
                    continue;
                }
                if (config.exerciseEnhancedImprovements() && handleEnhancedCommandRejection(next, outcome)) {
                    syncStateFromProjection(projection);
                    continue;
                }
                return hook.finish(
                        false,
                        baseCount,
                        "Rejected command "
                                + next
                                + ": "
                                + outcome.reason()
                                + " - "
                                + outcome.detail()
                                + " ["
                                + formatDiagnosticState(projection)
                                + "]",
                        projection);
            }

            syncStateFromProjection(projection);
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING) {
                return hook.finish(
                        false,
                        baseCount,
                        "Reached DEFEAT_ENDING after "
                                + next
                                + " homeWins="
                                + homeDefenceBattlesWon
                                + " trace="
                                + traceEvents,
                        projection);
            }
            if (reached(goal, projection) || pause.test(projection)) {
                return hook.finish(
                        true,
                        baseCount,
                        "Reached " + goal + " in " + (hook.commandsExecuted() - baseCount) + " commands",
                        projection);
            }
        }

        return hook.finish(false, baseCount, buildExhaustionDetail(goal, maxSteps, projection), projection);
    }

    private String buildExhaustionDetail(LiberationLandmark goal, int maxSteps, SessionProjection projection) {
        String extra = "";
        if (projection.campaign() instanceof CampaignView.Active active) {
            BodyEconomyView apollo = DefenceSupport.body(active, APOLLO).orElse(null);
            String fleetDiag = active.economy().fleets().playerFleets().stream()
                    .map(f -> f.name()
                            + "(id="
                            + f.id()
                            + ",k="
                            + f.kind()
                            + ",st="
                            + f.status()
                            + "@"
                            + f.targetBodyId()
                            + ",ms="
                            + countCarriedMinerStations(f)
                            + ",rt="
                            + f.tradeRoute()
                            + ")")
                    .toList()
                    .toString();
            extra = " homeUniv="
                    + countAllFinishedPoweredUniversities(active)
                    + "/"
                    + DefenceSupport.countFacilities(active, HOME, UNIVERSITY, false)
                    + " univExh="
                    + universityExerciseExhausted
                    + " univAtt="
                    + universityExerciseAttempts
                    + " courses="
                    + active.economy().personnel().courses()
                    + " msStock="
                    + DefenceSupport.stock(active, MINER_STATION)
                    + " msQ="
                    + DefenceSupport.queue(active, MINER_STATION)
                    + " stExh="
                    + stationExerciseExhausted
                    + " apollo="
                    + (apollo != null
                            ? "(own="
                                    + apollo.ownedByPlayer()
                                    + ",fnd="
                                    + apollo.founded()
                                    + ",dr="
                                    + apollo.deployedDroids()
                                    + ",ms="
                                    + DefenceSupport.countFacilities(active, APOLLO, MINER_STATION, true)
                                    + ")"
                            : "none")
                    + " fleets="
                    + fleetDiag;
        }
        return "Step budget "
                + maxSteps
                + " exhausted before "
                + goal
                + " evidence="
                + enhancedEvidence()
                + " stationTarget="
                + stationTargetBodyId
                + " stationFleet="
                + activeStationFleetId
                + " routeFleet="
                + activeTradeRouteFleetId
                + " pendingCourse="
                + pendingEnhancedCourseRole
                + extra
                + " "
                + formatDiagnosticState(projection);
    }

    private String formatDiagnosticState(SessionProjection projection) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return "on " + projection.activeScreen();
        }
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        String strikeDesc = strike == null
                ? "missing"
                : strike.status()
                        + "@"
                        + strike.targetBodyId()
                        + "[space="
                        + DefenceSupport.fleetUnitCount(strike, 0, 3)
                        + "c/"
                        + DefenceSupport.fleetUnitCount(strike, 0, 2)
                        + "d/"
                        + DefenceSupport.fleetUnitCount(strike, 0, 1)
                        + "sf, ground="
                        + DefenceSupport.fleetUnitCount(strike, 1, 0)
                        + "t/"
                        + DefenceSupport.fleetUnitCount(strike, 1, 1)
                        + "k/"
                        + DefenceSupport.fleetUnitCount(strike, 1, 2)
                        + "a/"
                        + DefenceSupport.fleetUnitCount(strike, 1, 3)
                        + "ml]";
        return "on "
                + projection.activeScreen()
                + " hour="
                + active.elapsedHours()
                + " flags=[prefix="
                + prefixSettled
                + ",w1="
                + wave1Outfitted
                + ",loss="
                + firstGroundLossSettled
                + ",w2ord="
                + wave2OrdersPlaced
                + ",w2="
                + wave2Outfitted
                + "] res="
                + active.resources()
                + " strike="
                + strikeDesc
                + " stock=[c="
                + DefenceSupport.stock(active, CRUISER)
                + ",d="
                + DefenceSupport.stock(active, DESTROYER)
                + ",sf="
                + DefenceSupport.stock(active, STARFIGHTER)
                + ",t="
                + DefenceSupport.stock(active, TROOPER)
                + ",k="
                + DefenceSupport.stock(active, BATTLE_TANK)
                + ",a="
                + DefenceSupport.stock(active, AIRCRAFT)
                + ",ml="
                + DefenceSupport.stock(active, MISSILE_LAUNCHER)
                + ",p="
                + DefenceSupport.stock(active, PLASMA_GUN)
                + ",m="
                + DefenceSupport.stock(active, MISSILE)
                + "] notice="
                + active.pendingNotice()
                + " trace="
                + traceEvents;
    }

    private void syncStateFromProjection(SessionProjection projection) {
        if (tracker != null) {
            tracker.observe(projection);
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return;
        }
        autosaveEnabled = projection.improvementSelections().isEnabled(Improvement.AUTOSAVE);
        if (!storageAlertObserved
                && active.economy().messages().stream().anyMatch(m -> "STORAGE_FULL".equals(m.kind()))) {
            storageAlertObserved = true;
        }
        if (config.exerciseEnhancedImprovements()) {
            syncEnhancedExerciseState(active);
        }
        if (isEarthContacted(active)) {
            prefixSettled = true;
        }
        if (!firstGroundLossSettled && !wave1Outfitted && isPostLossEarthOrbit(active, projection.activeScreen())) {
            prefixSettled = true;
            homeDefenceBattlesWon = 3;
            wave1HomeFortified = true;
            wave1Outfitted = true;
            firstGroundLossSettled = true;
        }
        if (wave2Outfitted && !isBodyOwned(active, EARTH)) {
            PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
            if (strike == null || totalUnitsInRow(strike, 1) == 0) {
                wave2Outfitted = false;
            }
        }
    }

    private boolean reached(LiberationLandmark goal, SessionProjection projection) {
        if (goal == LiberationLandmark.CLEAN_EXIT) {
            return projection.activeScreen() == NavigationScreen.EXITED;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return false;
        }
        return switch (goal) {
            case EARTH_ASSAULT_READY -> prefixSettled && isEarthAssaultReady(projection);
            case EARTH_FIRST_LOSS_SETTLED ->
                firstGroundLossSettled
                        && projection.activeScreen() == NavigationScreen.STAR_MAP
                        && active.pendingNotice() instanceof PendingNoticeView.None
                        && !active.economy().groundCombat().pendingEncounter().active()
                        && !active.economy().groundCombat().result().active()
                        && !isBodyOwned(active, EARTH);
            case EARTH_REINFORCED ->
                firstGroundLossSettled
                        && wave2OrdersPlaced
                        && wave2Outfitted
                        && projection.activeScreen() == NavigationScreen.STAR_MAP
                        && active.pendingNotice() instanceof PendingNoticeView.None
                        && isStrikeOrbitingEarthWithWave2(active);
            case EARTH_LIBERATED, VICTORY_ENDING ->
                projection.activeScreen() == NavigationScreen.VICTORY_ENDING
                        && active.economy().terminalOutcome() instanceof TerminalOutcome.Victory
                        && isBodyOwned(active, EARTH)
                        && isEarthlingEliminated(active);
            case CLEAN_EXIT -> false;
        };
    }

    private GameCommand choose(LiberationLandmark goal, SessionProjection projection) {
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.VICTORY_ENDING) {
            if (goal != LiberationLandmark.CLEAN_EXIT) {
                CampaignView.Active active = projection.campaign() instanceof CampaignView.Active a ? a : null;
                throw new IllegalStateException("VICTORY_ENDING did not satisfy goal="
                        + goal
                        + " rev="
                        + projection.revision()
                        + " outcome="
                        + (active != null ? active.economy().terminalOutcome() : null)
                        + " earthOwned="
                        + (active != null ? isBodyOwned(active, EARTH) : null)
                        + " earthling="
                        + (active != null ? contactedFaction(active, EARTHLING) : null)
                        + " trace="
                        + traceEvents);
            }
            return new GameCommand.RequestExit();
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return switch (screen) {
                case ENTRY_MENU -> new GameCommand.OpenNewGameSetup();
                case NEW_GAME_SETUP -> new GameCommand.AdvanceFromNewGameSetup();
                case HERO_SELECTION -> new GameCommand.SelectHero(config.hero());
                default ->
                    throw new IllegalStateException(
                            "Non-active campaign on screen=" + screen + " rev=" + projection.revision());
            };
        }

        if (screen == NavigationScreen.SPACE_COMBAT) {
            return new GameCommand.StepSpaceCombat(COMBAT_STEP_TICKS);
        }
        if (screen == NavigationScreen.SPACE_COMBAT_RESULT) {
            var res = active.economy().spaceCombat().result();
            recordEvent("SPACE_RES@"
                    + active.elapsedHours()
                    + ":"
                    + res.battleBodyId()
                    + " won="
                    + res.playerWon()
                    + " pLoss="
                    + res.playerLosses()
                    + " hLoss="
                    + res.hostileLosses());
            return new GameCommand.EndSpaceBattle(res.battleId(), res.resultId());
        }
        if (screen == NavigationScreen.GROUND_ASSIGNMENT) {
            recordEvent("GROUND_ASSIGN@"
                    + active.elapsedHours()
                    + ":"
                    + active.economy().groundCombat().pendingAssignment().battleBodyId()
                    + " slots="
                    + active.economy().groundCombat().pendingAssignment().attackerSlots());
            return chooseGroundAssignment(active.economy().groundCombat().pendingAssignment());
        }
        if (screen == NavigationScreen.GROUND_COMBAT) {
            return chooseGroundCombat(active.economy().groundCombat().pendingEncounter());
        }
        if (screen == NavigationScreen.GROUND_COMBAT_RESULT) {
            var res = active.economy().groundCombat().result();
            recordEvent("GROUND_RES@"
                    + active.elapsedHours()
                    + ":"
                    + res.battleBodyId()
                    + " atk="
                    + res.playerAttack()
                    + " won="
                    + res.playerWon()
                    + " pLoss="
                    + res.playerLosses()
                    + " hLoss="
                    + res.hostileLosses());
            if (res.active() && !res.playerAttack() && res.playerWon()) {
                wave1HomeFortified = true;
            }
            if (res.active() && res.playerAttack() && firstGroundLossSettled && !res.playerWon()) {
                wave2Outfitted = false;
            }
            return new GameCommand.EndGroundBattle(res.battleId(), res.resultId());
        }

        if (active.pendingNotice() instanceof PendingNoticeView.CampaignAlert alert) {
            return new GameCommand.AcknowledgeNotice(alert.noticeId());
        }
        GameCommand urgent =
                DefenceSupport.handleUrgentOverlayOrCombat(active, screen, PaidIntelligencePolicy.TALK_PREFERENCES);
        if (urgent != null) {
            return urgent;
        }
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor) {
            return finishManufacturingEditor(active, editor);
        }
        if (active.economy().personnel().activeQuote() instanceof ActiveCourseQuoteView.Quoted quote) {
            GameCommand enhancedQuote = handleEnhancedCourseQuote(active, screen, quote);
            if (enhancedQuote != null) {
                return enhancedQuote;
            }
            return new GameCommand.CancelCourseQuote();
        }
        if (active.economy().colonisationEditor().open()) {
            return PaidIntelligencePolicy.handleOpenColonisation(
                    active, active.economy().colonisationEditor());
        }
        if (screen == NavigationScreen.SPACE_LOCAL) {
            if (active.economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer) {
                return offer.replied() ? new GameCommand.AcknowledgeLocalReply() : new GameCommand.CloseLocalDialogue();
            }
            return new GameCommand.ReturnToCommandRoom();
        }

        if (screen == NavigationScreen.NEW_FLEET_GROUP
                || active.economy().fleets().newFleetEditor() instanceof NewFleetEditorView.Open) {
            if (DefenceSupport.findFleet(active, STRIKE).isEmpty()) {
                return createOrFinishStrikeFleet(active, screen);
            }
            if (DefenceSupport.findFleet(active, ENVOY).isEmpty()) {
                return DefenceSupport.createFleetGroup(active, screen, "trade", ENVOY);
            }
            if (DefenceSupport.findFleet(active, HAULER).isEmpty()) {
                return DefenceSupport.createFleetGroup(active, screen, "trade", HAULER);
            }
            return new GameCommand.CancelNewFleetEditor();
        }

        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        if (strike == null) {
            return createOrFinishStrikeFleet(active, screen);
        }

        // Preserve any in-progress DestinationPicker / CargoManifest for its owning fleet without cancelling it.
        if (screen == NavigationScreen.DESTINATION_PICKER
                && active.economy().fleets().destinationPicker() instanceof DestinationPickerView.Open picker) {
            if (strike.id().equals(picker.fleetId())) {
                return firstGroundLossSettled
                        ? chooseWave2Action(goal, active, screen, strike)
                        : chooseWave1Action(active, screen, strike);
            }
            if (config.exerciseEnhancedImprovements() && shouldRunEnhancedExercises(active, strike)) {
                GameCommand enhancedCmd = manageEnhancedImprovements(projection, active, screen);
                if (enhancedCmd != null) {
                    return enhancedCmd;
                }
            }
            GameCommand haulerCmd = manageOreHaulers(active, screen);
            return haulerCmd != null ? haulerCmd : new GameCommand.CancelDestinationPicker();
        }
        if (screen == NavigationScreen.CARGO_MANIFEST) {
            GameCommand haulerCmd = manageOreHaulers(active, screen);
            return haulerCmd != null ? haulerCmd : new GameCommand.OpenFleetControl();
        }

        if (DefenceSupport.isInTransit(strike)) {
            GameCommand logistics = manageOreHaulers(active, screen);
            if (logistics != null) {
                return logistics;
            }
            return DefenceSupport.waitForHour(active, screen);
        }

        if (homeDefenceBattlesWon >= 3) {
            GameCommand civicCmd = ensureHomeStadiumAndPower(active, screen);
            if (civicCmd != null) {
                return civicCmd;
            }
        }
        GameCommand taxCmd = manageColonyTaxes(active, screen);
        if (taxCmd != null) {
            return taxCmd;
        }

        if (config.exerciseEnhancedImprovements()
                && shouldRunEnhancedExercises(active, strike)
                && hasPendingEnhancedExercise(projection)) {
            GameCommand enhancedCmd = manageEnhancedImprovements(projection, active, screen);
            if (enhancedCmd != null) {
                return enhancedCmd;
            }
            GameCommand logistics = manageOreHaulers(active, screen);
            return logistics != null ? logistics : DefenceSupport.waitForHour(active, screen);
        }

        GameCommand strikeCmd = firstGroundLossSettled
                ? chooseWave2Action(goal, active, screen, strike)
                : chooseWave1Action(active, screen, strike);
        if (strikeCmd != null) {
            return strikeCmd;
        }
        GameCommand logistics = manageOreHaulers(active, screen);
        return logistics != null ? logistics : DefenceSupport.waitForHour(active, screen);
    }

    private GameCommand manageColonyTaxes(CampaignView.Active active, NavigationScreen screen) {
        int lowerTarget = config.qualificationMode() ? 30 : 20;
        double lowerMorale = config.qualificationMode() ? 26.0 : 16.0;
        int raiseTarget = config.qualificationMode() ? 40 : 30;
        double raiseMorale = config.qualificationMode() ? 35.0 : 25.0;
        for (BodyEconomyView body : active.economy().bodies()) {
            if (body.ownedByPlayer()
                    && body.founded()
                    && body.taxRate() > 0
                    && (body.moraleTarget() < lowerTarget || body.morale() < lowerMorale)) {
                GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
                return cleared != null ? cleared : new GameCommand.SetColonyTax(body.bodyId(), body.taxRate() - 1);
            }
        }
        for (BodyEconomyView body : active.economy().bodies()) {
            if (body.ownedByPlayer()
                    && body.founded()
                    && body.taxRate() < 7
                    && body.moraleTarget() >= raiseTarget
                    && body.morale() >= raiseMorale) {
                GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
                return cleared != null ? cleared : new GameCommand.SetColonyTax(body.bodyId(), body.taxRate() + 1);
            }
        }
        return null;
    }

    private GameCommand chooseWave1Action(CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike) {
        if (!wave1Outfitted || !hasInterstellarDrive(strike)) {
            wave1Outfitted = false;
            int[] targets = wave1Targets();
            return prepareStrikeAtHomeSafely(active, screen, strike, targets, false);
        }

        if (!EARTH.equals(strike.targetBodyId()) || strike.status() != FleetStatus.ORBITING) {
            GameCommand travel = PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, SUN, EARTH);
            return travel != null ? travel : DefenceSupport.waitForHour(active, screen);
        }
        if (screen != NavigationScreen.STAR_MAP) {
            return new GameCommand.OpenStarMap();
        }
        return PaidIntelligencePolicy.deployViaStarMap(
                active, screen, SUN, EARTH, new GameCommand.InitiateGroundAssault(strike.id(), EARTH));
    }

    private GameCommand chooseWave2Action(
            LiberationLandmark goal, CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike) {
        if (!wave2Outfitted || totalUnitsInRow(strike, 1) == 0 || !hasInterstellarDrive(strike)) {
            wave2Outfitted = false;
            int[] targets = wave2Targets();
            return prepareStrikeAtHomeSafely(active, screen, strike, targets, !wave2OrdersPlaced);
        }

        if (!EARTH.equals(strike.targetBodyId()) || strike.status() != FleetStatus.ORBITING) {
            GameCommand travel = PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, SUN, EARTH);
            return travel != null ? travel : DefenceSupport.waitForHour(active, screen);
        }
        if (screen != NavigationScreen.STAR_MAP) {
            return new GameCommand.OpenStarMap();
        }
        if (goal == LiberationLandmark.EARTH_REINFORCED) {
            return DefenceSupport.waitForHour(active, screen);
        }
        return PaidIntelligencePolicy.deployViaStarMap(
                active, screen, SUN, EARTH, new GameCommand.InitiateGroundAssault(strike.id(), EARTH));
    }

    private GameCommand prepareStrikeAtHomeSafely(
            CampaignView.Active active,
            NavigationScreen screen,
            PlayerFleetView strike,
            int[] targets,
            boolean forcePostLossOrder) {
        int[] trimTargets = (!firstGroundLossSettled && homeDefenceBattlesWon < 3) ? spaceOnlyCounts(strike) : targets;
        // First unload any excess units (including Strike's ground forces to reinforce Home against Earth waves).
        if (hasExcessUnits(strike, trimTargets)) {
            if (!HOME.equals(strike.targetBodyId())) {
                return travelToHomeBody(active, screen, strike, HOME);
            }
            if (strike.status() != FleetStatus.DOCKED) {
                return toggleLaunchOrDock(active, screen, strike.id());
            }
            GameCommand unload = unloadExcessStrikeUnits(active, screen, strike, trimTargets);
            if (unload != null) {
                return unload;
            }
        }
        // Keep Home LocalForce fortified until all three Earthling home assaults (Forces 3, 4, 5) are repelled.
        int[] fortifyTargets = desiredHomeLocalCounts();
        if (fortifyTargets[1] > 0 || fortifyTargets[2] > 0 || fortifyTargets[3] > 0) {
            GameCommand localCmd = fortifyHomeLocalFromStock(active, screen, fortifyTargets);
            if (localCmd != null) {
                return localCmd;
            }
        } else {
            GameCommand reclaimed = unloadHomeLocalGroundToStock(active, screen);
            if (reclaimed != null) {
                return reclaimed;
            }
        }
        boolean readyToBoard = (firstGroundLossSettled || homeDefenceBattlesWon >= 3)
                && !forcePostLossOrder
                && !needHomeLocalDefence(active)
                && waveReadyToBoardFromHomeStock(active, strike, targets);
        if (readyToBoard) {
            if (!HOME.equals(strike.targetBodyId())) {
                return travelToHomeBody(active, screen, strike, HOME);
            }
            if (strike.status() != FleetStatus.DOCKED) {
                return toggleLaunchOrDock(active, screen, strike.id());
            }
            GameCommand equip = equipOrTrimStrikeAtHome(active, screen, strike, targets);
            if (equip != null) {
                return equip;
            }
            if (isFleetAtTargetAndArmed(strike, targets)) {
                if (!firstGroundLossSettled) {
                    wave1Outfitted = true;
                } else {
                    wave2Outfitted = true;
                }
                return toggleLaunchOrDock(active, screen, strike.id());
            }
        }
        // Keep Strike parked at Penelope during build-up so orbiting Earthling raids never strip hyperdrive ships.
        String stagingBody = PENELOPE;
        if (!stagingBody.equals(strike.targetBodyId())) {
            if (strike.status() == FleetStatus.DOCKED) {
                return toggleLaunchOrDock(active, screen, strike.id());
            }
            return travelToHomeBody(active, screen, strike, stagingBody);
        }
        return queueNextNeededProduction(active, screen, strike, targets, forcePostLossOrder);
    }

    private static boolean hasInterstellarDrive(PlayerFleetView fleet) {
        return DefenceSupport.fleetUnitCount(fleet, 0, 2) > 0 || DefenceSupport.fleetUnitCount(fleet, 0, 3) > 0;
    }

    private boolean needsHomeStadiumOrPower(CampaignView.Active active) {
        if (homeDefenceBattlesWon < 3) {
            return false;
        }
        boolean inBuild =
                active.economy().facilities().stream().anyMatch(f -> HOME.equals(f.bodyId()) && f.remainingWork() > 0);
        if (inBuild) {
            return false;
        }
        boolean civicUnpowered = active.economy().facilities().stream()
                .anyMatch(f -> HOME.equals(f.bodyId())
                        && STADIUM.equals(f.typeId())
                        && f.remainingWork() == 0
                        && !f.powered());
        return (civicUnpowered && DefenceSupport.countFacilities(active, HOME, NUCLEAR, false) < 8)
                || !DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, STADIUM, false);
    }

    private GameCommand ensureHomeStadiumAndPower(CampaignView.Active active, NavigationScreen screen) {
        boolean inBuild =
                active.economy().facilities().stream().anyMatch(f -> HOME.equals(f.bodyId()) && f.remainingWork() > 0);
        if (inBuild) {
            return null;
        }
        boolean civicUnpowered = active.economy().facilities().stream()
                .anyMatch(f -> HOME.equals(f.bodyId())
                        && STADIUM.equals(f.typeId())
                        && f.remainingWork() == 0
                        && !f.powered());
        long credits = active.resources().credits();
        if (civicUnpowered && DefenceSupport.countFacilities(active, HOME, NUCLEAR, false) < 8 && credits >= 35_000L) {
            return placeHomeFacility(active, screen, NUCLEAR);
        }
        if (!DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, STADIUM, false) && credits >= 40_000L) {
            return placeHomeFacility(active, screen, STADIUM);
        }
        return null;
    }

    private GameCommand placeHomeFacility(CampaignView.Active active, NavigationScreen screen, String facilityType) {
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (!HOME.equals(active.economy().selectedBodyId())) {
            return new GameCommand.SelectBody(HOME);
        }
        if (screen != NavigationScreen.COLONY_SURFACE) {
            return new GameCommand.OpenColonySurface();
        }
        return new GameCommand.PlaceFacility(
                facilityType,
                HOME,
                placementCell % DefenceSupport.PLACEMENT_COLUMNS + 1,
                placementCell / DefenceSupport.PLACEMENT_COLUMNS + 1,
                false);
    }

    private static GameCommand travelToHomeBody(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView fleet, String bodyId) {
        boolean inAmnesty = fleet.targetBodyId() != null && fleet.targetBodyId().startsWith(AMNESTY + ".");
        GameCommand cmd = inAmnesty
                ? DefenceSupport.travelToBody(active, screen, fleet, bodyId)
                : PaidIntelligencePolicy.travelInterstellarToBody(active, screen, fleet, AMNESTY, bodyId);
        return cmd != null ? cmd : DefenceSupport.waitForHour(active, screen);
    }

    private static boolean hasExcessUnits(PlayerFleetView strike, int[] targets) {
        for (int i = 0; i < STRIKE_EQUIP_SPECS.size(); i++) {
            EquipSpec spec = STRIKE_EQUIP_SPECS.get(i);
            if (DefenceSupport.fleetUnitCount(strike, spec.row(), spec.slot()) > targets[i]) {
                return true;
            }
        }
        return false;
    }

    private static GameCommand unloadExcessStrikeUnits(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike, int[] targets) {
        for (int i = 0; i < STRIKE_EQUIP_SPECS.size(); i++) {
            EquipSpec spec = STRIKE_EQUIP_SPECS.get(i);
            int current = DefenceSupport.fleetUnitCount(strike, spec.row(), spec.slot());
            if (current > targets[i]) {
                GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, strike.id());
                return nav != null
                        ? nav
                        : new GameCommand.AdjustGroupUnit(
                                strike.id(), spec.category(), spec.slot(), targets[i] - current);
            }
        }
        return null;
    }

    private static boolean waveReadyToBoardFromHomeStock(
            CampaignView.Active active, PlayerFleetView strike, int[] targets) {
        int[] weaponShortage = new int[4];
        for (int i = 0; i < STRIKE_EQUIP_SPECS.size(); i++) {
            EquipSpec spec = STRIKE_EQUIP_SPECS.get(i);
            int onFleet = DefenceSupport.fleetUnitCount(strike, spec.row(), spec.slot());
            if (onFleet + DefenceSupport.stock(active, spec.unitRecipe()) < targets[i]) {
                return false;
            }
            for (int w = 0; w < 4; w++) {
                int needed = spec.weaponsPerUnit()[w] * targets[i];
                int fitted = DefenceSupport.fleetAttachmentCount(strike, spec.row(), spec.slot(), w);
                if (needed > fitted) {
                    weaponShortage[w] += needed - fitted;
                }
            }
        }
        String[] recipes = {LASER_CANNON, TWIN_LASER_GUN, MISSILE, PLASMA_GUN};
        for (int w = 0; w < 4; w++) {
            if (weaponShortage[w] > DefenceSupport.stock(active, recipes[w])) {
                return false;
            }
        }
        return true;
    }

    private int[] desiredHomeLocalCounts() {
        if (firstGroundLossSettled || homeDefenceBattlesWon >= 3) {
            return new int[] {0, 0, 0, 0};
        }
        if (!config.eranAlliance()) {
            if (homeDefenceBattlesWon == 2) {
                return new int[] {0, 60, 0, 55};
            }
            if (homeDefenceBattlesWon == 1) {
                return new int[] {0, 90, 0, 55};
            }
            return new int[] {0, 120, 0, 55};
        }
        if (config.qualificationMode()) {
            if (homeDefenceBattlesWon == 2) {
                return new int[] {0, 0, QUAL_HOME_LOCAL_AIRCRAFT, QUAL_HOME_LOCAL_ML};
            }
            if (homeDefenceBattlesWon == 1) {
                return new int[] {0, 50, QUAL_HOME_LOCAL_AIRCRAFT, QUAL_HOME_LOCAL_ML};
            }
            return new int[] {0, QUAL_HOME_LOCAL_TANKS, QUAL_HOME_LOCAL_AIRCRAFT, QUAL_HOME_LOCAL_ML};
        }
        if (homeDefenceBattlesWon == 2) {
            return new int[] {0, 0, 50, 45};
        }
        if (homeDefenceBattlesWon == 1) {
            return new int[] {0, 50, HOME_LOCAL_AIRCRAFT, HOME_LOCAL_ML};
        }
        return new int[] {0, HOME_LOCAL_TANKS, HOME_LOCAL_AIRCRAFT, HOME_LOCAL_ML};
    }

    private static GameCommand unloadHomeLocalGroundToStock(CampaignView.Active active, NavigationScreen screen) {
        LocalForceView homeLocal = homeLocalForce(active).orElse(null);
        if (homeLocal == null) {
            return null;
        }
        UnitClass[] unitClasses = {
            UnitClass.TROOPER, UnitClass.BATTLE_TANK, UnitClass.AIRCRAFT, UnitClass.MISSILE_LAUNCHER
        };
        for (int slot = 3; slot >= 0; slot--) {
            int current = homeLocal.units().getOrDefault(unitClasses[slot], 0);
            if (current > 0) {
                GameCommand nav = navigateToLocalGroupComposition(active, screen, homeLocal.id());
                return nav != null
                        ? nav
                        : new GameCommand.AdjustGroupUnit(
                                homeLocal.id(), FleetEquipmentCategory.GROUND_UNITS, slot, -current);
            }
        }
        return null;
    }

    private boolean needHomeLocalDefence(CampaignView.Active active) {
        int[] desired = desiredHomeLocalCounts();
        if (desired[1] == 0 && desired[2] == 0 && desired[3] == 0) {
            return false;
        }
        LocalForceView homeLocal = homeLocalForce(active).orElse(null);
        if (homeLocal == null) {
            return false;
        }
        return homeLocal.units().getOrDefault(UnitClass.BATTLE_TANK, 0) < desired[1]
                || homeLocal.units().getOrDefault(UnitClass.AIRCRAFT, 0) < desired[2]
                || homeLocal.units().getOrDefault(UnitClass.MISSILE_LAUNCHER, 0) < desired[3];
    }

    private GameCommand fortifyHomeLocalFromStock(
            CampaignView.Active active, NavigationScreen screen, int[] desiredCounts) {
        LocalForceView homeLocal = homeLocalForce(active).orElse(null);
        if (homeLocal == null) {
            return null;
        }
        String[] recipes = {TROOPER, BATTLE_TANK, AIRCRAFT, MISSILE_LAUNCHER};
        UnitClass[] unitClasses = {
            UnitClass.TROOPER, UnitClass.BATTLE_TANK, UnitClass.AIRCRAFT, UnitClass.MISSILE_LAUNCHER
        };
        int[] unitSlotOrder = config.qualificationMode() ? new int[] {2, 3, 1} : new int[] {3, 2, 1};
        for (int slot : unitSlotOrder) {
            int current = homeLocal.units().getOrDefault(unitClasses[slot], 0);
            int stock = DefenceSupport.stock(active, recipes[slot]);
            if (current < desiredCounts[slot] && stock > 0) {
                int add = Math.min(desiredCounts[slot] - current, stock);
                GameCommand nav = navigateToLocalGroupComposition(active, screen, homeLocal.id());
                return nav != null
                        ? nav
                        : new GameCommand.AdjustGroupUnit(
                                homeLocal.id(), FleetEquipmentCategory.GROUND_UNITS, slot, add);
            }
        }
        // Always arm Missile Launchers with Missiles before Aircraft consume Missile stock.
        int[] weaponSlotOrder = {3, 2, 1};
        int[][] weaponCaps = {{0, 0, 0, 0}, {3, 1, 0, 0}, {0, 4, 1, 0}, {0, 0, 5, 0}};
        for (int slot : weaponSlotOrder) {
            int unitCount = homeLocal.units().getOrDefault(unitClasses[slot], 0);
            if (unitCount <= 0) {
                continue;
            }
            List<Integer> weapons = homeLocal.weapons().getOrDefault(unitClasses[slot], List.of(0, 0, 0, 0));
            for (int w = 0; w < 3; w++) {
                int needed = weaponCaps[slot][w] * unitCount;
                int fitted = w < weapons.size() ? weapons.get(w) : 0;
                int stock = DefenceSupport.stock(active, GROUND_WEAPON_RECIPES[w]);
                if (fitted < needed && stock > 0) {
                    int add = Math.min(needed - fitted, stock);
                    GameCommand nav = navigateToLocalGroupComposition(active, screen, homeLocal.id());
                    return nav != null
                            ? nav
                            : new GameCommand.AdjustGroupAttachment(
                                    homeLocal.id(), FleetEquipmentCategory.GROUND_UNITS, slot, w, add);
                }
            }
        }
        return null;
    }

    private static Optional<LocalForceView> homeLocalForce(CampaignView.Active active) {
        return active.localForces().stream()
                .filter(lf -> HOME.equals(lf.bodyId()))
                .findFirst();
    }

    private static GameCommand navigateToLocalGroupComposition(
            CampaignView.Active active, NavigationScreen screen, String forceId) {
        GameCommand cleared = DefenceSupport.clearEditorOrPickerOverlays(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen != NavigationScreen.GROUP_COMPOSITION
                && screen != NavigationScreen.FLEET_CONTROL
                && screen != NavigationScreen.SHIP_INFO) {
            return new GameCommand.OpenFleetControl();
        }
        if (active.economy().fleets().activeListMode() != FleetListMode.LOCAL) {
            return new GameCommand.SelectFleetListMode(FleetListMode.LOCAL);
        }
        if (!forceId.equals(active.economy().fleets().selectedPlanetForceId())) {
            return new GameCommand.SelectFleetGroup(forceId);
        }
        if (screen != NavigationScreen.GROUP_COMPOSITION) {
            return new GameCommand.OpenGroupComposition(true);
        }
        return null;
    }

    private static GameCommand chooseGroundAssignment(PendingGroundAssignmentView assignment) {
        if (assignment.attackerSlots().size() < MAX_GROUND_SLOTS) {
            GroundUnitType[] assignOrder = {
                GroundUnitType.MISSILE_LAUNCHER,
                GroundUnitType.AIRCRAFT,
                GroundUnitType.BATTLE_TANK,
                GroundUnitType.TROOPER
            };
            for (GroundUnitType unitType : assignOrder) {
                int poolIndex = switch (unitType) {
                    case TROOPER -> 0;
                    case BATTLE_TANK -> 1;
                    case AIRCRAFT -> 2;
                    case MISSILE_LAUNCHER -> 3;
                };
                if (assignment.attackerPool().get(poolIndex) > 0) {
                    return new GameCommand.AssignGroundUnitSlot(unitType);
                }
            }
        }
        return new GameCommand.StartGroundBattle();
    }

    private GameCommand chooseGroundCombat(PendingGroundEncounterView encounter) {
        if (encounter.paused()) {
            return new GameCommand.ToggleGroundCombatPause(false);
        }
        List<GroundUnitView> enemies = encounter.units().stream()
                .filter(u -> u.side() == BattleSide.DEFENDER && u.count() > 0)
                .toList();
        if (enemies.isEmpty()) {
            return new GameCommand.StepGroundCombat(COMBAT_STEP_TICKS);
        }
        for (GroundUnitView own : encounter.units()) {
            if (own.side() != BattleSide.ATTACKER || own.count() <= 0) {
                continue;
            }
            GroundUnitView bestTarget = pickBestTargetFor(own, enemies);
            if (bestTarget == null) {
                continue;
            }
            GroundUnitView currentTarget =
                    own.mode() == GroundUnitMode.ATTACK ? findLivingUnitAt(enemies, own.targetSlot()) : null;
            boolean shouldRetarget = currentTarget == null
                    || (currentTarget.slotIndex() != bestTarget.slotIndex()
                            && !isWithinImmediateRange(own, currentTarget));
            if (shouldRetarget) {
                return new GameCommand.IssueGroundAttackOrder(own.slotIndex(), bestTarget.slotIndex());
            }
        }
        return new GameCommand.StepGroundCombat(COMBAT_STEP_TICKS);
    }

    private static GroundUnitView findLivingUnitAt(List<GroundUnitView> enemies, int slotIndex) {
        for (GroundUnitView e : enemies) {
            if (e.slotIndex() == slotIndex && e.count() > 0) {
                return e;
            }
        }
        return null;
    }

    private static boolean isWithinImmediateRange(GroundUnitView own, GroundUnitView target) {
        int distSq = distanceSq(own, target);
        if (own.unitKind() == GroundUnitType.MISSILE_LAUNCHER) {
            return distSq >= 4 && distSq <= 16;
        }
        return distSq <= 9;
    }

    private static int distanceSq(GroundUnitView a, GroundUnitView b) {
        int dx = a.x() - b.x();
        int dy = a.y() - b.y();
        return dx * dx + dy * dy;
    }

    private static GroundUnitView pickBestTargetFor(GroundUnitView own, List<GroundUnitView> enemies) {
        GroundUnitView best = null;
        int bestScore = Integer.MIN_VALUE;
        for (GroundUnitView candidate : enemies) {
            int score = targetPriorityScore(own, candidate);
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    private static int targetPriorityScore(GroundUnitView own, GroundUnitView candidate) {
        int distSq = distanceSq(own, candidate);
        GroundUnitType enemyType = candidate.unitKind();
        GroundUnitType ownType = own.unitKind();
        if (ownType == GroundUnitType.MISSILE_LAUNCHER) {
            int artilleryBonus = (distSq >= 4 && distSq <= 16) ? 500 : 0;
            int typeBonus = switch (enemyType) {
                case AIRCRAFT -> 60;
                case MISSILE_LAUNCHER -> 40;
                case BATTLE_TANK -> 20;
                case TROOPER -> 10;
            };
            return artilleryBonus + typeBonus - distSq * 4;
        }
        if (ownType == GroundUnitType.AIRCRAFT) {
            int typeBonus = switch (enemyType) {
                case AIRCRAFT -> 80;
                case MISSILE_LAUNCHER -> 60;
                case BATTLE_TANK -> 20;
                case TROOPER -> 10;
            };
            return typeBonus - distSq * 12;
        }
        int typeBonus = switch (enemyType) {
            case MISSILE_LAUNCHER -> 60;
            case AIRCRAFT -> 40;
            case BATTLE_TANK -> 30;
            case TROOPER -> 20;
        };
        return typeBonus - distSq * 15;
    }

    private static GameCommand equipOrTrimStrikeAtHome(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike, int[] targets) {
        // First unload any excess units beyond wave target back into Home stock.
        for (int i = 0; i < STRIKE_EQUIP_SPECS.size(); i++) {
            EquipSpec spec = STRIKE_EQUIP_SPECS.get(i);
            int current = DefenceSupport.fleetUnitCount(strike, spec.row(), spec.slot());
            if (current > targets[i]) {
                GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, strike.id());
                return nav != null
                        ? nav
                        : new GameCommand.AdjustGroupUnit(
                                strike.id(), spec.category(), spec.slot(), targets[i] - current);
            }
        }
        // Then load missing units up to target from available Home stock.
        for (int i = 0; i < STRIKE_EQUIP_SPECS.size(); i++) {
            EquipSpec spec = STRIKE_EQUIP_SPECS.get(i);
            int current = DefenceSupport.fleetUnitCount(strike, spec.row(), spec.slot());
            int stock = DefenceSupport.stock(active, spec.unitRecipe());
            if (current < targets[i] && stock > 0) {
                int add = Math.min(targets[i] - current, stock);
                GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, strike.id());
                return nav != null
                        ? nav
                        : new GameCommand.AdjustGroupUnit(strike.id(), spec.category(), spec.slot(), add);
            }
        }
        // Finally fit weapons for all loaded units up to per-unit capacities from Home stock.
        for (EquipSpec spec : STRIKE_EQUIP_SPECS) {
            int count = DefenceSupport.fleetUnitCount(strike, spec.row(), spec.slot());
            if (count <= 0) {
                continue;
            }
            for (int w = 0; w < 4; w++) {
                int perUnit = spec.weaponsPerUnit()[w];
                if (perUnit <= 0) {
                    continue;
                }
                int needed = perUnit * count;
                int fitted = DefenceSupport.fleetAttachmentCount(strike, spec.row(), spec.slot(), w);
                String weaponRecipe = spec.weaponRecipes()[w];
                int stock = weaponRecipe.isEmpty() ? 0 : DefenceSupport.stock(active, weaponRecipe);
                if (fitted < needed && stock > 0) {
                    int add = Math.min(needed - fitted, stock);
                    GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, strike.id());
                    return nav != null
                            ? nav
                            : new GameCommand.AdjustGroupAttachment(strike.id(), spec.category(), spec.slot(), w, add);
                }
            }
        }
        return null;
    }

    private GameCommand queueNextNeededProduction(
            CampaignView.Active active,
            NavigationScreen screen,
            PlayerFleetView strike,
            int[] targets,
            boolean forceMinimumPostLossOrder) {
        // Reserve credits for earlier unqueued unit orders so cheaper weapons never drain treasury below unit prices.
        List<ProductionNeed> needs = computeProductionNeeds(active, strike, targets, forceMinimumPostLossOrder);
        boolean homePriority = !firstGroundLossSettled && needHomeLocalDefence(active);
        long homeEnergon =
                DefenceSupport.body(active, HOME).orElseThrow().ores().energon();
        long creditReserve = needsHomeStadiumOrPower(active) ? 40_000L : 0L;
        long energonReserve = 0L;
        for (ProductionNeed need : needs) {
            String recipeId = need.cost().recipeId();
            if (need.missing() <= 0 || DefenceSupport.queue(active, recipeId) > 0) {
                continue;
            }
            if (!DefenceSupport.done(active, recipeId)) {
                if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, recipeId))) {
                    return DefenceSupport.startResearch(active, screen, recipeId);
                }
                continue;
            }
            if ((DESTROYER.equals(recipeId) || CRUISER.equals(recipeId))
                    && DefenceSupport.stock(active, SPACE_STATION) <= 0) {
                continue;
            }
            ProductionCost c = need.cost();
            if (!hasNonEnergonOres(active, c)) {
                continue;
            }
            if (active.resources().credits() >= c.credits() + creditReserve
                    && homeEnergon >= c.energon() + energonReserve) {
                return PaidIntelligencePolicy.manufactureItem(active, screen, recipeId, need.missing(), c.credits());
            }
            if (homePriority || c.credits() >= 15_000L) {
                creditReserve += c.credits();
            }
            if (homePriority) {
                energonReserve += c.energon();
            }
        }
        return null;
    }

    private static boolean hasNonEnergonOres(CampaignView.Active active, ProductionCost c) {
        return PaidIntelligencePolicy.hasResources(
                active, 0L, c.detoxin(), 0, c.kremir(), c.lepitium(), c.raenium(), c.texon());
    }

    private GameCommand finishManufacturingEditor(
            CampaignView.Active active, ActiveManufacturingEditorView.Open editor) {
        if (config.exerciseEnhancedImprovements()
                && MINER_STATION.equals(editor.recipeId())
                && maxMinerStationsOnOutpost < 2
                && !stationExerciseExhausted) {
            int needed = neededMinerStationsForExpansion(
                    active, findStationCarrier(active, resolveStationExpansionTarget(active)));
            if (needed <= 0) {
                recordStationCancelOrExhaust("needed<=0");
                return new GameCommand.CancelManufacturingOrder();
            }
            int cap = Math.min(editor.existingQueue() + needed, editor.maxQuantity());
            boolean blocked = editor.creditsExceededOnLastAdjust()
                    || !editor.shortOresOnLastAdjust().isEmpty();
            if (!blocked && editor.stagedQuantity() < cap) {
                return new GameCommand.AdjustManufacturingQuantity(1);
            }
            if (editor.stagedQuantity() > 0) {
                return new GameCommand.ConfirmManufacturingOrder();
            }
            recordStationCancelOrExhaust("staged=0,cap=" + cap + ",blocked=" + blocked);
            return new GameCommand.CancelManufacturingOrder();
        }
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        int[] targets = currentActiveTargets();
        int desired = computeDesiredDeltaForRecipe(active, strike, targets, editor.recipeId());
        if (desired <= 0) {
            return new GameCommand.CancelManufacturingOrder();
        }
        int cap = Math.min(editor.existingQueue() + desired, editor.maxQuantity());
        boolean blocked = editor.creditsExceededOnLastAdjust()
                || !editor.shortOresOnLastAdjust().isEmpty();
        if (!blocked && editor.stagedQuantity() < cap) {
            int step = Math.min(Math.max(1, (cap - editor.stagedQuantity() + 1) / 2), cap - editor.stagedQuantity());
            return new GameCommand.AdjustManufacturingQuantity(step);
        }
        if (editor.stagedQuantity() > 0) {
            return new GameCommand.ConfirmManufacturingOrder();
        }
        return new GameCommand.CancelManufacturingOrder();
    }

    private List<ProductionNeed> computeProductionNeeds(
            CampaignView.Active active, PlayerFleetView strike, int[] targets, boolean forceMinimumPostLossOrder) {
        boolean earthWaveBuildupReady = firstGroundLossSettled || homeDefenceBattlesWon >= 3;
        int[] effectiveTargets = earthWaveBuildupReady ? targets : currentStrikeCounts(strike);
        int[] weaponTargets = computeTotalWeaponTargets(active, strike, effectiveTargets);
        int[] desiredHome = desiredHomeLocalCounts();
        LocalForceView homeLocal = (desiredHome[1] > 0 || desiredHome[2] > 0 || desiredHome[3] > 0)
                ? homeLocalForce(active).orElse(null)
                : null;
        int extraHomeTanks = 0;
        int extraHomeAir = 0;
        int extraHomeMl = 0;
        boolean homeWeaponsMissing = false;
        if (homeLocal != null) {
            int homeTanks = homeLocal.units().getOrDefault(UnitClass.BATTLE_TANK, 0);
            int homeAir = homeLocal.units().getOrDefault(UnitClass.AIRCRAFT, 0);
            int homeMl = homeLocal.units().getOrDefault(UnitClass.MISSILE_LAUNCHER, 0);
            extraHomeTanks = Math.max(0, desiredHome[1] - homeTanks);
            extraHomeAir = Math.max(0, desiredHome[2] - homeAir);
            extraHomeMl = Math.max(0, desiredHome[3] - homeMl);
            int[] homeWeaponBasis = {
                0,
                homeTanks + Math.min(extraHomeTanks, DefenceSupport.stock(active, BATTLE_TANK)),
                homeAir + Math.min(extraHomeAir, DefenceSupport.stock(active, AIRCRAFT)),
                homeMl + Math.min(extraHomeMl, DefenceSupport.stock(active, MISSILE_LAUNCHER))
            };
            UnitClass[] homeUnitClasses = {
                UnitClass.TROOPER, UnitClass.BATTLE_TANK, UnitClass.AIRCRAFT, UnitClass.MISSILE_LAUNCHER
            };
            String[] weaponRecipes = {LASER_CANNON, TWIN_LASER_GUN, MISSILE};
            int[][] weaponCaps = {{0, 0, 0, 0}, {3, 1, 0, 0}, {0, 4, 1, 0}, {0, 0, 5, 0}};
            int[] neededHomeWeapons = new int[3];
            for (int slot = 1; slot <= 3; slot++) {
                List<Integer> fitted = homeLocal.weapons().getOrDefault(homeUnitClasses[slot], List.of(0, 0, 0, 0));
                for (int w = 0; w < 3; w++) {
                    int fittedCount = w < fitted.size() ? fitted.get(w) : 0;
                    int neededCount = homeWeaponBasis[slot] * weaponCaps[slot][w];
                    if (neededCount > fittedCount) {
                        int delta = neededCount - fittedCount;
                        weaponTargets[w] += delta;
                        neededHomeWeapons[w] += delta;
                    }
                }
            }
            for (int w = 0; w < 3; w++) {
                if (neededHomeWeapons[w] > DefenceSupport.stock(active, weaponRecipes[w])) {
                    homeWeaponsMissing = true;
                }
            }
        }
        int bonusTrooper = forceMinimumPostLossOrder
                        && DefenceSupport.stock(active, TROOPER)
                                        + DefenceSupport.queue(active, TROOPER)
                                        + DefenceSupport.fleetUnitCount(strike, 1, 0)
                                >= effectiveTargets[3]
                ? 1
                : 0;
        var needs = new ArrayList<ProductionNeed>();
        boolean prioritiseHomeDefence = extraHomeMl > 0 || extraHomeAir > 0 || extraHomeTanks > 0 || homeWeaponsMissing;
        // Always arm already-built/stocked units before queuing more hulls so units never fight unarmed.
        needs.add(needForWeapon(active, strike, COST_MISSILE, 2, weaponTargets[2]));
        needs.add(needForWeapon(active, strike, COST_TWIN_LASER, 1, weaponTargets[1]));
        needs.add(needForWeapon(active, strike, COST_LASER, 0, weaponTargets[0]));
        needs.add(needForWeapon(active, strike, COST_PLASMA, 3, weaponTargets[3]));
        if (prioritiseHomeDefence) {
            if (config.qualificationMode()) {
                int homeAir = homeLocal != null ? homeLocal.units().getOrDefault(UnitClass.AIRCRAFT, 0) : 0;
                int extraAirFloor = Math.max(0, Math.min(desiredHome[2], QUAL_HOME_LOCAL_AIRCRAFT_FLOOR) - homeAir);
                if (extraAirFloor > 0) {
                    needs.add(needForUnit(active, strike, COST_AIRCRAFT, 1, 2, effectiveTargets[5] + extraAirFloor));
                }
                needs.add(needForUnit(active, strike, COST_ML, 1, 3, effectiveTargets[6] + extraHomeMl));
                if (extraAirFloor == 0 && extraHomeAir > 0) {
                    needs.add(needForUnit(active, strike, COST_AIRCRAFT, 1, 2, effectiveTargets[5] + extraHomeAir));
                }
                needs.add(needForUnit(active, strike, COST_TANK, 1, 1, effectiveTargets[4] + extraHomeTanks));
            } else {
                needs.add(needForUnit(active, strike, COST_ML, 1, 3, effectiveTargets[6] + extraHomeMl));
                needs.add(needForUnit(active, strike, COST_AIRCRAFT, 1, 2, effectiveTargets[5] + extraHomeAir));
                needs.add(needForUnit(active, strike, COST_TANK, 1, 1, effectiveTargets[4] + extraHomeTanks));
            }
        }
        int missingTradeShips = countMissingHaulerTradeShips(active);
        if (missingTradeShips > 0) {
            needs.add(new ProductionNeed(COST_TRADE_SHIP, missingTradeShips));
        }
        if ((effectiveTargets[0] > 0 || effectiveTargets[1] > 0) && DefenceSupport.stock(active, SPACE_STATION) == 0) {
            needs.add(new ProductionNeed(
                    COST_SPACE_STATION, Math.max(0, 1 - DefenceSupport.queue(active, SPACE_STATION))));
        }
        needs.add(needForUnit(active, strike, COST_STARFIGHTER, 0, 1, effectiveTargets[2]));
        needs.add(needForUnit(active, strike, COST_DESTROYER, 0, 2, effectiveTargets[1]));
        needs.add(needForUnit(active, strike, COST_TROOPER, 1, 0, effectiveTargets[3] + bonusTrooper));
        if (!prioritiseHomeDefence) {
            needs.add(needForUnit(active, strike, COST_TANK, 1, 1, effectiveTargets[4]));
            needs.add(needForUnit(active, strike, COST_AIRCRAFT, 1, 2, effectiveTargets[5]));
            needs.add(needForUnit(active, strike, COST_ML, 1, 3, effectiveTargets[6]));
        }
        needs.add(needForUnit(active, strike, COST_CRUISER, 0, 3, effectiveTargets[0]));
        return List.copyOf(needs);
    }

    private static int[] spaceOnlyCounts(PlayerFleetView strike) {
        int[] current = new int[STRIKE_EQUIP_SPECS.size()];
        if (strike == null) {
            return current;
        }
        for (int i = 0; i < 3; i++) {
            EquipSpec spec = STRIKE_EQUIP_SPECS.get(i);
            current[i] = DefenceSupport.fleetUnitCount(strike, spec.row(), spec.slot());
        }
        return current;
    }

    private static int[] currentStrikeCounts(PlayerFleetView strike) {
        int[] current = new int[STRIKE_EQUIP_SPECS.size()];
        if (strike == null) {
            return current;
        }
        for (int i = 0; i < STRIKE_EQUIP_SPECS.size(); i++) {
            EquipSpec spec = STRIKE_EQUIP_SPECS.get(i);
            current[i] = DefenceSupport.fleetUnitCount(strike, spec.row(), spec.slot());
        }
        return current;
    }

    private int computeDesiredDeltaForRecipe(
            CampaignView.Active active, PlayerFleetView strike, int[] targets, String recipeId) {
        boolean forceBonus = firstGroundLossSettled && !wave2OrdersPlaced && !wave2Outfitted;
        int batchLimit;
        if (isWeaponRecipe(recipeId)) {
            batchLimit = 24;
        } else if (!firstGroundLossSettled && needHomeLocalDefence(active)) {
            batchLimit = 15;
        } else {
            batchLimit = 6;
        }
        for (ProductionNeed need : computeProductionNeeds(active, strike, targets, forceBonus)) {
            if (need.cost().recipeId().equals(recipeId)) {
                return Math.min(batchLimit, need.missing());
            }
        }
        return 0;
    }

    private static boolean isWeaponRecipe(String recipeId) {
        return LASER_CANNON.equals(recipeId)
                || TWIN_LASER_GUN.equals(recipeId)
                || MISSILE.equals(recipeId)
                || PLASMA_GUN.equals(recipeId);
    }

    private static ProductionNeed needForUnit(
            CampaignView.Active active,
            PlayerFleetView strike,
            ProductionCost cost,
            int row,
            int slot,
            int targetCount) {
        int onFleet = strike != null ? DefenceSupport.fleetUnitCount(strike, row, slot) : 0;
        int have =
                onFleet + DefenceSupport.stock(active, cost.recipeId()) + DefenceSupport.queue(active, cost.recipeId());
        return new ProductionNeed(cost, Math.max(0, targetCount - have));
    }

    private static ProductionNeed needForWeapon(
            CampaignView.Active active, PlayerFleetView strike, ProductionCost cost, int weaponSlot, int totalTarget) {
        int fitted = 0;
        if (strike != null) {
            for (EquipSpec spec : STRIKE_EQUIP_SPECS) {
                if (spec.weaponsPerUnit()[weaponSlot] > 0) {
                    fitted += DefenceSupport.fleetAttachmentCount(strike, spec.row(), spec.slot(), weaponSlot);
                }
            }
        }
        int have =
                fitted + DefenceSupport.stock(active, cost.recipeId()) + DefenceSupport.queue(active, cost.recipeId());
        return new ProductionNeed(cost, Math.max(0, totalTarget - have));
    }

    private static int[] computeTotalWeaponTargets(CampaignView.Active active, PlayerFleetView strike, int[] targets) {
        int[] total = new int[4];
        for (int i = 0; i < STRIKE_EQUIP_SPECS.size(); i++) {
            EquipSpec spec = STRIKE_EQUIP_SPECS.get(i);
            int current = strike != null ? DefenceSupport.fleetUnitCount(strike, spec.row(), spec.slot()) : 0;
            int inStock = DefenceSupport.stock(active, spec.unitRecipe());
            int countForWeapons = Math.min(targets[i], current + inStock);
            for (int w = 0; w < 4; w++) {
                total[w] += spec.weaponsPerUnit()[w] * countForWeapons;
            }
        }
        return total;
    }

    private static boolean isFleetAtTargetAndArmed(PlayerFleetView strike, int[] targets) {
        for (int i = 0; i < STRIKE_EQUIP_SPECS.size(); i++) {
            EquipSpec spec = STRIKE_EQUIP_SPECS.get(i);
            int count = DefenceSupport.fleetUnitCount(strike, spec.row(), spec.slot());
            if (count != targets[i]) {
                return false;
            }
            for (int w = 0; w < 4; w++) {
                int needed = spec.weaponsPerUnit()[w] * count;
                if (needed > 0 && DefenceSupport.fleetAttachmentCount(strike, spec.row(), spec.slot(), w) < needed) {
                    return false;
                }
            }
        }
        return true;
    }

    private int[] currentActiveTargets() {
        return firstGroundLossSettled ? wave2Targets() : wave1Targets();
    }

    private int[] wave1Targets() {
        if (!config.eranAlliance()) {
            return new int[] {WAVE1_CRUISERS, WAVE1_DESTROYERS, WAVE1_STARFIGHTERS, 20, 45, 0, 15};
        }
        if (config.qualificationMode()) {
            return new int[] {
                WAVE1_CRUISERS,
                WAVE1_DESTROYERS,
                WAVE1_STARFIGHTERS,
                QUAL_WAVE1_TROOPERS,
                QUAL_WAVE1_TANKS,
                QUAL_WAVE1_AIRCRAFT,
                QUAL_WAVE1_ML
            };
        }
        return new int[] {
            WAVE1_CRUISERS, WAVE1_DESTROYERS, WAVE1_STARFIGHTERS, WAVE1_TROOPERS, WAVE1_TANKS, WAVE1_AIRCRAFT, WAVE1_ML
        };
    }

    private int[] wave2Targets() {
        if (!config.eranAlliance()) {
            return new int[] {WAVE2_CRUISERS, WAVE2_DESTROYERS, WAVE2_STARFIGHTERS, 20, 120, 0, 50};
        }
        return new int[] {
            WAVE2_CRUISERS, WAVE2_DESTROYERS, WAVE2_STARFIGHTERS, WAVE2_TROOPERS, WAVE2_TANKS, WAVE2_AIRCRAFT, WAVE2_ML
        };
    }

    private static int countMissingHaulerTradeShips(CampaignView.Active active) {
        int needed = 0;
        if (needsTradeShip(active, ENVOY)) {
            needed++;
        }
        if (needsTradeShip(active, HAULER)) {
            needed++;
        }
        int have = DefenceSupport.stock(active, TRADE_SHIP) + DefenceSupport.queue(active, TRADE_SHIP);
        return Math.max(0, needed - have);
    }

    private static boolean needsTradeShip(CampaignView.Active active, String fleetName) {
        PlayerFleetView fleet = DefenceSupport.findFleet(active, fleetName).orElse(null);
        return fleet == null || !fleet.hasFlightCapableShip();
    }

    private GameCommand manageOreHaulers(CampaignView.Active active, NavigationScreen screen) {
        CampaignResources homeOres =
                DefenceSupport.body(active, HOME).orElseThrow().ores();
        GameCommand envoyCmd = manageShuttle(active, screen, ENVOY, PENELOPE, homeOres);
        if (envoyCmd != null) {
            return envoyCmd;
        }
        return manageShuttle(active, screen, HAULER, APOLLO, homeOres);
    }

    private GameCommand manageShuttle(
            CampaignView.Active active,
            NavigationScreen screen,
            String fleetName,
            String mineBodyId,
            CampaignResources homeOres) {
        PlayerFleetView shuttle = DefenceSupport.findFleet(active, fleetName).orElse(null);
        if (shuttle == null) {
            if (Boolean.TRUE.equals(
                            active.economy().fleets().groupKindPermissions().get(1))
                    && DefenceSupport.stock(active, TRADE_SHIP) > 0) {
                return DefenceSupport.createFleetGroup(active, screen, "trade", fleetName);
            }
            return null;
        }
        if (EnhancedExerciseTracker.isTradeRouteActive(shuttle)) {
            if (config.qualificationMode()
                    && isEarthContacted(active)
                    && homeDefenceBattlesWon < 3
                    && tracker != null
                    && tracker.automatedTradeRouteTransferred()) {
                GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, shuttle.id());
                return nav != null ? nav : new GameCommand.DeleteTradeRoute(shuttle.id());
            }
            return null;
        }
        if (isFleetReservedForEnhancedExercise(shuttle.id())) {
            return null;
        }
        if (DefenceSupport.isInTransit(shuttle)) {
            return null;
        }
        if (!shuttle.hasFlightCapableShip()) {
            if (!HOME.equals(shuttle.targetBodyId())) {
                return travelToHomeBody(active, screen, shuttle, HOME);
            }
            if (shuttle.status() != FleetStatus.DOCKED) {
                return toggleLaunchOrDock(active, screen, shuttle.id());
            }
            if (DefenceSupport.stock(active, TRADE_SHIP) > 0) {
                GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, shuttle.id());
                return nav != null
                        ? nav
                        : new GameCommand.AdjustGroupUnit(shuttle.id(), FleetEquipmentCategory.TRADE_SHIPS, 1, 1);
            }
            return null;
        }
        BodyEconomyView mine = DefenceSupport.body(active, mineBodyId).orElse(null);
        if (HOME.equals(shuttle.targetBodyId())) {
            if (DefenceSupport.totalOreTonnes(shuttle.cargoOres()) > 0) {
                String unload = DefenceSupport.unloadableHomeOre(shuttle.cargoOres(), homeOres)
                        .orElse(null);
                if (unload != null) {
                    return DefenceSupport.transferHaulerOre(active, screen, shuttle, unload, true);
                }
            }
            if (mine != null && mine.ownedByPlayer() && needAnyOreFromMine(homeOres, mine.ores())) {
                return travelToHomeBody(active, screen, shuttle, mineBodyId);
            }
            BodyEconomyView penelope = DefenceSupport.body(active, PENELOPE).orElse(null);
            if (penelope != null && penelope.ownedByPlayer()) {
                // Keep idle haulers safely parked away from Home orbit during Earthling assaults.
                return travelToHomeBody(active, screen, shuttle, PENELOPE);
            }
            return null;
        }
        if (mineBodyId.equals(shuttle.targetBodyId()) && mine != null) {
            long freeRoom = Math.max(0L, shuttle.cargoCapacityTonnes() - shuttle.usedCargoSpaceTonnes());
            if (freeRoom >= 100) {
                if (mineBodyId.equals(PENELOPE)) {
                    if (homeOres.kremir() < 50_000L && mine.ores().kremir() >= 100) {
                        return DefenceSupport.transferHaulerOre(active, screen, shuttle, "kremir", false);
                    }
                    if (homeOres.raenium() < 45_000L && mine.ores().raenium() >= 100) {
                        return DefenceSupport.transferHaulerOre(active, screen, shuttle, "raenium", false);
                    }
                    if (homeOres.texon() < 35_000L && mine.ores().texon() >= 100) {
                        return DefenceSupport.transferHaulerOre(active, screen, shuttle, "texon", false);
                    }
                } else {
                    if (homeOres.energon() < 60_000L && mine.ores().energon() >= 100) {
                        return DefenceSupport.transferHaulerOre(active, screen, shuttle, "energon", false);
                    }
                    if (homeOres.detoxin() < 60_000L && mine.ores().detoxin() >= 100) {
                        return DefenceSupport.transferHaulerOre(active, screen, shuttle, "detoxin", false);
                    }
                }
            }
            if (DefenceSupport.totalOreTonnes(shuttle.cargoOres()) > 0) {
                return travelToHomeBody(active, screen, shuttle, HOME);
            }
            if (APOLLO.equals(mineBodyId)) {
                BodyEconomyView penelope = DefenceSupport.body(active, PENELOPE).orElse(null);
                if (penelope != null && penelope.ownedByPlayer()) {
                    return travelToHomeBody(active, screen, shuttle, PENELOPE);
                }
            }
            return null;
        }
        if (PENELOPE.equals(shuttle.targetBodyId())) {
            if (DefenceSupport.totalOreTonnes(shuttle.cargoOres()) > 0) {
                return travelToHomeBody(active, screen, shuttle, HOME);
            }
            if (mine != null && mine.ownedByPlayer() && needAnyOreFromMine(homeOres, mine.ores())) {
                return travelToHomeBody(active, screen, shuttle, mineBodyId);
            }
            return null;
        }
        return travelToHomeBody(active, screen, shuttle, HOME);
    }

    private static boolean needAnyOreFromMine(CampaignResources homeOres, CampaignResources mineOres) {
        return (homeOres.energon() < 60_000L && mineOres.energon() >= 250)
                || (homeOres.detoxin() < 60_000L && mineOres.detoxin() >= 250)
                || (homeOres.kremir() < 50_000L && mineOres.kremir() >= 250)
                || (homeOres.raenium() < 45_000L && mineOres.raenium() >= 250)
                || (homeOres.texon() < 35_000L && mineOres.texon() >= 250);
    }

    private static boolean isAlreadyPastEarthReady(SessionProjection projection) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return false;
        }
        return isEarthContacted(active)
                || isBodyOwned(active, EARTH)
                || active.economy().terminalOutcome() instanceof TerminalOutcome.Victory;
    }

    private static boolean isEarthAssaultReady(SessionProjection projection) {
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return false;
        }
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        PlayerFleetView pathfinder =
                DefenceSupport.findFleet(active, "Pathfinder").orElse(null);
        return isEarthContacted(active)
                && PaidIntelligencePolicy.knownBodyInfo(active, EARTH) >= 40
                && strike != null
                && EARTH.equals(strike.targetBodyId())
                && strike.status() == FleetStatus.ORBITING
                && pathfinder != null
                && EARTH.equals(pathfinder.targetBodyId());
    }

    private static boolean isPostLossEarthOrbit(CampaignView.Active active, NavigationScreen screen) {
        boolean validScreen = screen == NavigationScreen.STAR_MAP || screen == NavigationScreen.COMMAND_ROOM;
        if (!validScreen
                || isBodyOwned(active, EARTH)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)
                || active.economy().groundCombat().pendingEncounter().active()
                || active.economy().groundCombat().result().active()) {
            return false;
        }
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        if (strike == null || !EARTH.equals(strike.targetBodyId()) || strike.status() != FleetStatus.ORBITING) {
            return false;
        }
        int groundCount = totalUnitsInRow(strike, 1);
        int spaceCount = totalUnitsInRow(strike, 0);
        return isEarthContacted(active) && groundCount == 0 && spaceCount > 0;
    }

    private boolean isStrikeOrbitingEarthWithWave2(CampaignView.Active active) {
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        return strike != null
                && EARTH.equals(strike.targetBodyId())
                && strike.status() == FleetStatus.ORBITING
                && totalUnitsInRow(strike, 1) >= WAVE2_TROOPERS + WAVE2_TANKS + WAVE2_AIRCRAFT + WAVE2_ML;
    }

    private static int totalUnitsInRow(PlayerFleetView fleet, int row) {
        int sum = 0;
        for (int slot = 0; slot < 4; slot++) {
            sum += DefenceSupport.fleetUnitCount(fleet, row, slot);
        }
        return sum;
    }

    private static boolean isEarthContacted(CampaignView.Active active) {
        return contactedFaction(active, EARTHLING)
                .map(f -> f.relation().isHostile() && f.alive())
                .orElse(false);
    }

    private static boolean isEarthlingEliminated(CampaignView.Active active) {
        return contactedFaction(active, EARTHLING)
                .map(f -> !f.alive() && f.relation() == FactionRelation.ELIMINATED)
                .orElse(true);
    }

    private static boolean isBodyOwned(CampaignView.Active active, String bodyId) {
        return DefenceSupport.body(active, bodyId)
                .map(BodyEconomyView::ownedByPlayer)
                .orElse(false);
    }

    private static Optional<ContactedFactionView> contactedFaction(CampaignView.Active active, String factionId) {
        return active.economy().diplomacy().contactedFactions().stream()
                .filter(f -> factionId.equals(f.factionId()))
                .findFirst();
    }

    private static GameCommand createOrFinishStrikeFleet(CampaignView.Active active, NavigationScreen screen) {
        if (DefenceSupport.findFleet(active, STRIKE).isPresent()) {
            return new GameCommand.CancelNewFleetEditor();
        }
        if (active.economy().fleets().newFleetEditor() instanceof NewFleetEditorView.Open editor) {
            if (editor.kind() != FleetKind.ARMY) {
                return new GameCommand.CycleNewFleetEditorKind();
            }
            if (!STRIKE.equals(editor.name())) {
                return new GameCommand.SetNewFleetEditorName(STRIKE);
            }
            return new GameCommand.CommitNewFleetGroup();
        }
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        return screen == NavigationScreen.SHIP_INFO
                ? new GameCommand.OpenNewFleetEditor()
                : new GameCommand.OpenShipInfo();
    }

    private static GameCommand toggleLaunchOrDock(CampaignView.Active active, NavigationScreen screen, String fleetId) {
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen != NavigationScreen.FLEET_CONTROL) {
            return new GameCommand.OpenFleetControl();
        }
        if (active.economy().fleets().activeListMode() != FleetListMode.MOBILE) {
            return new GameCommand.SelectFleetListMode(FleetListMode.MOBILE);
        }
        if (!fleetId.equals(active.economy().fleets().selectedMobileFleetId())) {
            return new GameCommand.SelectFleetGroup(fleetId);
        }
        return new GameCommand.ToggleFleetLaunchOrDock(fleetId);
    }

    private boolean isFleetReservedForEnhancedExercise(String fleetId) {
        return config.exerciseEnhancedImprovements()
                && ((fleetId.equals(activeTradeRouteFleetId) && !automatedTradeRouteTransferred)
                        || (fleetId.equals(activeStationFleetId)
                                && maxMinerStationsOnOutpost < 2
                                && !stationExerciseExhausted));
    }

    private boolean shouldRunEnhancedExercises(CampaignView.Active active, PlayerFleetView strike) {
        return homeDefenceBattlesWon >= 3
                && !firstGroundLossSettled
                && !wave1Outfitted
                && strike != null
                && !DefenceSupport.isInTransit(strike)
                && !EARTH.equals(strike.targetBodyId())
                && isEarthContacted(active);
    }

    private boolean hasPendingEnhancedExercise(SessionProjection projection) {
        if (config.qualificationMode() && tracker != null && tracker.allOrganicTargetsAchieved(projection)) {
            return false;
        }
        ImprovementSelections selections = projection.improvementSelections();
        boolean needUniversity = selections.isEnabled(Improvement.UNIVERSITY_COURSES)
                && maxConcurrentUniversityCourses < 2
                && (tracker == null || tracker.maxConcurrentUniversityCourses() < 2)
                && !universityExerciseExhausted;
        boolean needStation = selections.isEnabled(Improvement.STATION_EXPANSION)
                && maxMinerStationsOnOutpost < 2
                && (tracker == null || tracker.maxMinerStationsOnOutpost() < 2)
                && !stationExerciseExhausted;
        boolean needTradeRoute = selections.isEnabled(Improvement.TRADE_ROUTES)
                && !automatedTradeRouteTransferred
                && (tracker == null || !tracker.automatedTradeRouteTransferred())
                && !tradeRouteExerciseExhausted;
        return needUniversity || needStation || needTradeRoute;
    }

    private void syncEnhancedExerciseState(CampaignView.Active active) {
        int activeCourses = active.economy().personnel().courses().size();
        if (activeCourses > maxConcurrentUniversityCourses) {
            maxConcurrentUniversityCourses = activeCourses;
        }
        for (BodyEconomyView body : active.economy().bodies()) {
            if (!body.ownedByPlayer() || body.founded() || body.foundingPending()) {
                continue;
            }
            int droids = body.deployedDroids();
            int stations = DefenceSupport.countFacilities(active, body.bodyId(), MINER_STATION, true);
            if (droids >= 2 && stations >= 2 && droids > maxMinerStationsOnOutpost) {
                maxMinerStationsOnOutpost = droids;
                stationExpansionBodyId = body.bodyId();
                activeStationFleetId = "";
                stationTargetBodyId = "";
            }
        }
        if (!activeTradeRouteFleetId.isEmpty() && !automatedTradeRouteTransferred) {
            PlayerFleetView routed = active.economy().fleets().playerFleets().stream()
                    .filter(f -> activeTradeRouteFleetId.equals(f.id()))
                    .findFirst()
                    .orElse(null);
            if (routed == null) {
                activeTradeRouteFleetId = "";
                activeTradeRoutePeakCargo = 0L;
                tradeRouteExerciseAttempts++;
                if (tradeRouteExerciseAttempts >= MAX_TRADE_ROUTE_EXERCISE_ATTEMPTS) {
                    tradeRouteExerciseExhausted = true;
                }
            } else {
                long cargo = routed.usedCargoSpaceTonnes();
                boolean routeActive = routed.tradeRoute() instanceof TradeRouteAssignment.Active;
                if (routeActive && cargo > activeTradeRoutePeakCargo) {
                    activeTradeRoutePeakCargo = cargo;
                }
                boolean unloadedAtHome = routeActive
                        && activeTradeRoutePeakCargo > 0L
                        && cargo < activeTradeRoutePeakCargo
                        && HOME.equals(routed.targetBodyId());
                if (unloadedAtHome) {
                    automatedTradeRouteTransferred = true;
                    activeTradeRouteFleetId = "";
                    activeTradeRoutePeakCargo = 0L;
                } else if (!routeActive) {
                    activeTradeRouteFleetId = "";
                    activeTradeRoutePeakCargo = 0L;
                    tradeRouteExerciseAttempts++;
                    if (tradeRouteExerciseAttempts >= MAX_TRADE_ROUTE_EXERCISE_ATTEMPTS) {
                        tradeRouteExerciseExhausted = true;
                    }
                } else if (tradeRouteStartHour >= 0
                        && active.elapsedHours() - tradeRouteStartHour > TRADE_ROUTE_TIMEOUT_HOURS) {
                    activeTradeRouteFleetId = "";
                    activeTradeRoutePeakCargo = 0L;
                    tradeRouteStartHour = -1;
                    tradeRouteExerciseAttempts++;
                    if (tradeRouteExerciseAttempts >= MAX_TRADE_ROUTE_EXERCISE_ATTEMPTS) {
                        tradeRouteExerciseExhausted = true;
                    }
                }
            }
        }
    }

    private boolean handleEnhancedCommandRejection(GameCommand command, CommandOutcome outcome) {
        if (command instanceof GameCommand.RequestCourseQuote(StaffRole role, int devCourse)
                && pendingEnhancedCourseRole != null) {
            recordEvent("ENHANCED_COURSE_REJECT:" + outcome.detail());
            if (role == StaffRole.DEVELOPER && outcome.detail().contains("NO_HIGHER_SKILL_NEEDED")) {
                rejectedDeveloperCourses.add(devCourse);
            }
            pendingEnhancedCourseRole = null;
            pendingEnhancedCourseCode = 0;
            universityExerciseAttempts++;
            if (universityExerciseAttempts >= MAX_UNIVERSITY_EXERCISE_ATTEMPTS) {
                universityExerciseExhausted = true;
            }
            return true;
        }
        if (command instanceof GameCommand.DeployMinerStation deploy
                && maxMinerStationsOnOutpost < 2
                && !stationExerciseExhausted) {
            recordEvent("ENHANCED_STATION_REJECT@" + deploy.bodyId() + ":" + outcome.detail());
            rejectedStationBodies.add(deploy.bodyId());
            stationTargetBodyId = "";
            stationExerciseAttempts++;
            if (stationExerciseAttempts >= MAX_STATION_EXERCISE_ATTEMPTS) {
                activeStationFleetId = "";
                stationExerciseExhausted = true;
            }
            return true;
        }
        if (command instanceof GameCommand.CreateTradeRoute
                && !automatedTradeRouteTransferred
                && !tradeRouteExerciseExhausted) {
            recordEvent("ENHANCED_ROUTE_REJECT:" + outcome.detail());
            tradeRouteExerciseAttempts++;
            if (tradeRouteExerciseAttempts >= MAX_TRADE_ROUTE_EXERCISE_ATTEMPTS) {
                tradeRouteExerciseExhausted = true;
            }
            return true;
        }
        return false;
    }

    private GameCommand handleEnhancedCourseQuote(
            CampaignView.Active active, NavigationScreen screen, ActiveCourseQuoteView.Quoted quote) {
        if (!config.exerciseEnhancedImprovements()
                || pendingEnhancedCourseRole == null
                || quote.role() != pendingEnhancedCourseRole) {
            return null;
        }
        if (quote.role() == StaffRole.DEVELOPER && quote.developerCourse() != pendingEnhancedCourseCode) {
            return null;
        }
        if (active.resources().credits() < quote.price()) {
            return null;
        }
        return screen == NavigationScreen.PERSONNEL
                ? new GameCommand.ConfirmCourseQuote()
                : new GameCommand.OpenPersonnel();
    }

    private GameCommand manageEnhancedImprovements(
            SessionProjection projection, CampaignView.Active active, NavigationScreen screen) {
        ImprovementSelections selections = projection.improvementSelections();
        if (screen == NavigationScreen.DESTINATION_PICKER
                && active.economy().fleets().destinationPicker() instanceof DestinationPickerView.Open picker
                && picker.mode() == DestinationPickerMode.TRADE_ROUTE) {
            if (selections.isEnabled(Improvement.TRADE_ROUTES)
                    && !automatedTradeRouteTransferred
                    && !tradeRouteExerciseExhausted) {
                String mineStop = pickUnloadableMineStop(active, picker.fleetId());
                if (mineStop != null) {
                    return new GameCommand.CreateTradeRoute(picker.fleetId(), List.of(HOME, mineStop));
                }
            }
            return new GameCommand.CancelDestinationPicker();
        }
        if (selections.isEnabled(Improvement.UNIVERSITY_COURSES)
                && maxConcurrentUniversityCourses < 2
                && (tracker == null || tracker.maxConcurrentUniversityCourses() < 2)
                && !universityExerciseExhausted) {
            GameCommand univCmd = manageUniversityCourseExercise(projection, active, screen);
            if (univCmd != null) {
                return univCmd;
            }
        }
        if (selections.isEnabled(Improvement.STATION_EXPANSION)
                && maxMinerStationsOnOutpost < 2
                && (tracker == null || tracker.maxMinerStationsOnOutpost() < 2)
                && !stationExerciseExhausted) {
            GameCommand stationCmd = manageStationExpansionExercise(active, screen);
            if (stationCmd != null) {
                return stationCmd;
            }
        }
        if (selections.isEnabled(Improvement.TRADE_ROUTES)
                && !automatedTradeRouteTransferred
                && (tracker == null || !tracker.automatedTradeRouteTransferred())
                && !tradeRouteExerciseExhausted) {
            GameCommand routeCmd = manageTradeRouteExercise(active, screen);
            if (routeCmd != null) {
                return routeCmd;
            }
        }
        return null;
    }

    private GameCommand manageUniversityCourseExercise(
            SessionProjection projection, CampaignView.Active active, NavigationScreen screen) {
        int finishedPowered = countAllFinishedPoweredUniversities(active);
        boolean universityBuilding = active.economy().facilities().stream()
                .anyMatch(f -> HOME.equals(f.bodyId()) && UNIVERSITY.equals(f.typeId()) && f.remainingWork() > 0);
        boolean nuclearBuilding = active.economy().facilities().stream()
                .anyMatch(f -> HOME.equals(f.bodyId()) && NUCLEAR.equals(f.typeId()) && f.remainingWork() > 0);
        boolean anyUniversityUnpowered = active.economy().facilities().stream()
                .anyMatch(f -> HOME.equals(f.bodyId())
                        && UNIVERSITY.equals(f.typeId())
                        && f.remainingWork() == 0
                        && !f.powered());
        if (anyUniversityUnpowered && !nuclearBuilding && active.resources().credits() >= 35_000L) {
            return placeHomeFacility(active, screen, NUCLEAR);
        }
        if (finishedPowered < 2) {
            int homeUnivTotal = DefenceSupport.countFacilities(active, HOME, UNIVERSITY, false);
            if (homeUnivTotal < 2
                    && !universityBuilding
                    && active.resources().credits() >= ENHANCED_COURSE_SAFE_CREDITS) {
                return placeHomeFacility(active, screen, UNIVERSITY);
            }
            return null;
        }
        if (active.economy().personnel().courses().size() >= 2) {
            return null;
        }
        if (universityExerciseAttempts >= MAX_UNIVERSITY_EXERCISE_ATTEMPTS) {
            universityExerciseExhausted = true;
            return null;
        }
        if (active.resources().credits() < ENHANCED_COURSE_SAFE_CREDITS) {
            return null;
        }
        int activeCourses = active.economy().personnel().courses().size();
        // Ensure at least two distinct trainable roles are hired and funds cover back-to-back quotes before
        // enrolling the first role, so course #1 cannot expire while waiting to afford or hire course #2.
        if (activeCourses == 0) {
            int trainableHired = countEligibleHiredCourseRoles(active);
            if (trainableHired < 2) {
                CandidateView hireCandidate = pickUnhiredTrainableCandidate(active);
                if (hireCandidate != null) {
                    long neededCredits = hireCandidate.hireCost() + 2L * ENHANCED_COURSE_SAFE_CREDITS;
                    if (active.resources().credits() < neededCredits) {
                        return null;
                    }
                    GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
                    if (cleared != null) {
                        return cleared;
                    }
                    if (screen != NavigationScreen.PERSONNEL) {
                        return new GameCommand.OpenPersonnel();
                    }
                    return new GameCommand.HireCandidate(hireCandidate.id());
                }
            }
            if (trainableHired >= 2 && active.resources().credits() < 2L * ENHANCED_COURSE_SAFE_CREDITS) {
                return null;
            }
        }
        CourseCandidate choice = pickNextEligibleCourseCandidate(active);
        if (choice == null) {
            CandidateView hireCandidate = pickUnhiredTrainableCandidate(active);
            if (hireCandidate != null) {
                if (active.resources().credits() < hireCandidate.hireCost() + ENHANCED_COURSE_SAFE_CREDITS) {
                    return null;
                }
                GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
                if (cleared != null) {
                    return cleared;
                }
                if (screen != NavigationScreen.PERSONNEL) {
                    return new GameCommand.OpenPersonnel();
                }
                return new GameCommand.HireCandidate(hireCandidate.id());
            }
            universityExerciseExhausted = true;
            return null;
        }
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen != NavigationScreen.PERSONNEL) {
            return new GameCommand.OpenPersonnel();
        }
        if (config.qualificationMode()
                && !EnhancedExerciseTracker.canRequestCourseQuote(
                        projection, active, choice.role(), choice.developerCourse())) {
            universityExerciseExhausted = true;
            return null;
        }
        pendingEnhancedCourseRole = choice.role();
        pendingEnhancedCourseCode = choice.developerCourse();
        universityExerciseAttempts++;
        return new GameCommand.RequestCourseQuote(choice.role(), choice.developerCourse());
    }

    private static int countAllFinishedPoweredUniversities(CampaignView.Active active) {
        int count = 0;
        for (var facility : active.economy().facilities()) {
            if (UNIVERSITY.equals(facility.typeId()) && facility.remainingWork() == 0 && facility.powered()) {
                count++;
            }
        }
        return count;
    }

    private CourseCandidate pickNextEligibleCourseCandidate(CampaignView.Active active) {
        var personnel = active.economy().personnel();
        List<StaffRole> preferredRoles = List.of(StaffRole.BUILDER, StaffRole.FIGHTER, StaffRole.PILOT);
        for (StaffRole role : preferredRoles) {
            boolean alreadyOnCourse = personnel.courses().stream().anyMatch(slot -> slot.role() == role);
            if (alreadyOnCourse) {
                continue;
            }
            for (CandidateView candidate : personnel.candidates()) {
                if (candidate.role() == role
                        && candidate.hired()
                        && !candidate.away()
                        && candidate.experience() < candidate.experienceCap()) {
                    return new CourseCandidate(role, 0);
                }
            }
        }
        boolean devOnCourse = personnel.courses().stream().anyMatch(slot -> slot.role() == StaffRole.DEVELOPER);
        if (!devOnCourse && active.economy().research().activeInventionId().isEmpty()) {
            for (CandidateView candidate : personnel.candidates()) {
                if (candidate.role() == StaffRole.DEVELOPER && candidate.hired() && !candidate.away()) {
                    int courseCode = pickEligibleDeveloperCourse(personnel.developerSkills());
                    if (courseCode > 0) {
                        return new CourseCandidate(StaffRole.DEVELOPER, courseCode);
                    }
                }
            }
        }
        return null;
    }

    private int pickEligibleDeveloperCourse(Map<ResearchDiscipline, Integer> skillsMap) {
        int maths = skillsMap.getOrDefault(ResearchDiscipline.MATHEMATICS, 0);
        int physics = skillsMap.getOrDefault(ResearchDiscipline.PHYSICS, 0);
        int electronics = skillsMap.getOrDefault(ResearchDiscipline.ELECTRONICS, 0);
        int ai = skillsMap.getOrDefault(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 0);
        for (int courseCode = MIN_DEVELOPER_COURSE; courseCode <= MAX_DEVELOPER_COURSE; courseCode++) {
            if (rejectedDeveloperCourses.contains(courseCode)) {
                continue;
            }
            boolean belowPublicMax = switch (courseCode) {
                case 1 -> maths < MAX_DEVELOPER_SKILL_LEVEL || physics < MAX_DEVELOPER_SKILL_LEVEL;
                case 2 -> physics < MAX_DEVELOPER_SKILL_LEVEL || electronics < MAX_DEVELOPER_SKILL_LEVEL;
                case 3 -> maths < MAX_DEVELOPER_SKILL_LEVEL || electronics < MAX_DEVELOPER_SKILL_LEVEL;
                case 4 -> ai < MAX_DEVELOPER_SKILL_LEVEL;
                default -> false;
            };
            if (belowPublicMax) {
                return courseCode;
            }
        }
        return 0;
    }

    private int countEligibleHiredCourseRoles(CampaignView.Active active) {
        var personnel = active.economy().personnel();
        int count = 0;
        for (StaffRole role : List.of(StaffRole.BUILDER, StaffRole.FIGHTER, StaffRole.PILOT)) {
            boolean eligible = personnel.candidates().stream()
                    .anyMatch(c -> c.role() == role && c.hired() && !c.away() && c.experience() < c.experienceCap());
            if (eligible) {
                count++;
            }
        }
        if (active.economy().research().activeInventionId().isEmpty()) {
            boolean devEligible = personnel.candidates().stream()
                    .anyMatch(c -> c.role() == StaffRole.DEVELOPER
                            && c.hired()
                            && !c.away()
                            && pickEligibleDeveloperCourse(personnel.developerSkills()) > 0);
            if (devEligible) {
                count++;
            }
        }
        return count;
    }

    private static CandidateView pickUnhiredTrainableCandidate(CampaignView.Active active) {
        var personnel = active.economy().personnel();
        List<StaffRole> preferredRoles = List.of(StaffRole.FIGHTER, StaffRole.BUILDER, StaffRole.PILOT);
        for (StaffRole role : preferredRoles) {
            boolean alreadyOnCourse = personnel.courses().stream().anyMatch(slot -> slot.role() == role);
            if (alreadyOnCourse) {
                continue;
            }
            int incumbentGrade = EnhancedExerciseTracker.incumbentGrade(personnel, role);
            CandidateView best = null;
            for (CandidateView candidate : personnel.candidates()) {
                if (candidate.role() == role
                        && !candidate.hired()
                        && !candidate.away()
                        && candidate.grade() > incumbentGrade
                        && candidate.experience() < candidate.experienceCap()) {
                    if (best == null || candidate.grade() > best.grade()) {
                        best = candidate;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }

    private void recordStationCancelOrExhaust(String reason) {
        recordEvent("ENHANCED_STATION_CANCEL:" + reason);
        stationExerciseAttempts++;
        if (stationExerciseAttempts >= MAX_STATION_EXERCISE_ATTEMPTS) {
            activeStationFleetId = "";
            stationExerciseExhausted = true;
        }
    }

    private GameCommand manageStationExpansionExercise(CampaignView.Active active, NavigationScreen screen) {
        String target = resolveStationExpansionTarget(active);
        if (target == null) {
            activeStationFleetId = "";
            stationTargetBodyId = "";
            stationIdleStartHour = -1;
            stationExerciseExhausted = true;
            return null;
        }
        stationTargetBodyId = target;
        PlayerFleetView carrier = findStationCarrier(active, target);
        if (carrier == null || !carrier.hasFlightCapableShip() || carrier.id().equals(activeTradeRouteFleetId)) {
            if (stationIdleStartHour < 0) {
                stationIdleStartHour = active.elapsedHours();
            } else if (active.elapsedHours() - stationIdleStartHour > 500) {
                activeStationFleetId = "";
                stationTargetBodyId = "";
                stationIdleStartHour = -1;
                stationExerciseExhausted = true;
            }
            return null;
        }
        activeStationFleetId = carrier.id();
        if (DefenceSupport.isInTransit(carrier)) {
            stationIdleStartHour = -1;
            return null;
        }
        int carriedStations = countCarriedMinerStations(carrier);
        if (carriedStations <= 0) {
            if (!HOME.equals(carrier.targetBodyId())) {
                stationIdleStartHour = -1;
                return travelToHomeBody(active, screen, carrier, HOME);
            }
            if (carrier.status() != FleetStatus.DOCKED) {
                stationIdleStartHour = -1;
                return toggleLaunchOrDock(active, screen, carrier.id());
            }
            if (DefenceSupport.stock(active, MINER_STATION) > 0) {
                int shipSlot = findTradeShipSlot(carrier);
                if (shipSlot < 0) {
                    activeStationFleetId = "";
                    stationExerciseExhausted = true;
                    return null;
                }
                stationIdleStartHour = -1;
                GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, carrier.id());
                return nav != null
                        ? nav
                        : new GameCommand.AdjustGroupAttachment(
                                carrier.id(), FleetEquipmentCategory.TRADE_SHIPS, shipSlot, 3, 1);
            }
            if (DefenceSupport.queue(active, MINER_STATION) == 0
                    && neededMinerStationsForExpansion(active, carrier) > 0
                    && PaidIntelligencePolicy.hasResources(active, 9_700L, 1_500, 1_024, 333, 212, 0, 0)) {
                stationIdleStartHour = -1;
                return PaidIntelligencePolicy.manufactureItem(active, screen, MINER_STATION, 1, 9_700L);
            }
            if (DefenceSupport.queue(active, MINER_STATION) > 0) {
                stationIdleStartHour = -1;
            } else if (stationIdleStartHour < 0) {
                stationIdleStartHour = active.elapsedHours();
            } else if (active.elapsedHours() - stationIdleStartHour > 500) {
                activeStationFleetId = "";
                stationTargetBodyId = "";
                stationIdleStartHour = -1;
                stationExerciseExhausted = true;
            }
            return null;
        }
        stationIdleStartHour = -1;
        boolean inAmnesty = target.startsWith(AMNESTY + ".");
        if (!target.equals(carrier.targetBodyId())) {
            if (inAmnesty) {
                return travelToHomeBody(active, screen, carrier, target);
            }
            String systemId = systemIdOf(target);
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, carrier, systemId, target);
        }
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen == NavigationScreen.COLONY_INFO
                && target.equals(active.economy().selectedBodyId())) {
            return new GameCommand.DeployMinerStation(target);
        }
        if (screen == NavigationScreen.STAR_MAP) {
            return target.equals(active.economy().selectedBodyId())
                    ? new GameCommand.OpenColonyInfo()
                    : new GameCommand.SelectBody(target);
        }
        return new GameCommand.OpenStarMap();
    }

    private String resolveStationExpansionTarget(CampaignView.Active active) {
        if (!stationTargetBodyId.isEmpty() && !rejectedStationBodies.contains(stationTargetBodyId)) {
            BodyEconomyView existing =
                    DefenceSupport.body(active, stationTargetBodyId).orElse(null);
            if (existing != null
                    && !existing.founded()
                    && !existing.foundingPending()
                    && existing.deployedDroids() <= 3) {
                return stationTargetBodyId;
            }
        }
        // Priority 1: player-owned non-founded outpost with 1..3 deployed miner stations.
        String ownedCandidate = null;
        for (BodyEconomyView body : active.economy().bodies()) {
            if (rejectedStationBodies.contains(body.bodyId())
                    || !body.ownedByPlayer()
                    || body.founded()
                    || body.foundingPending()
                    || body.deployedDroids() < 1
                    || body.deployedDroids() > 3) {
                continue;
            }
            if (body.bodyId().startsWith(AMNESTY + ".")) {
                return body.bodyId();
            }
            if (ownedCandidate == null) {
                ownedCandidate = body.bodyId();
            }
        }
        if (ownedCandidate != null) {
            return ownedCandidate;
        }
        // Priority 2: unowned surveyed mining-ready body with info > 9 (preferring Amnesty system).
        String unownedInterstellar = null;
        for (KnownBodyView kb : active.knownBodies()) {
            String bodyId = kb.bodyId();
            if (rejectedStationBodies.contains(bodyId) || !kb.surveyed() || !kb.miningReady() || kb.infoLevel() <= 9) {
                continue;
            }
            BodyEconomyView econ = DefenceSupport.body(active, bodyId).orElse(null);
            if (econ == null
                    || econ.ownedByPlayer()
                    || econ.founded()
                    || econ.foundingPending()
                    || econ.deployedDroids() != 0
                    || econ.visibleOwnerOrdinal() != 0
                    || econ.alienColonyVisible()
                    || econ.alienMinerStationVisible()) {
                continue;
            }
            if (bodyId.startsWith(AMNESTY + ".")) {
                return bodyId;
            }
            if (unownedInterstellar == null) {
                unownedInterstellar = bodyId;
            }
        }
        return unownedInterstellar;
    }

    private PlayerFleetView findStationCarrier(CampaignView.Active active, String target) {
        if (target == null) {
            return null;
        }
        boolean inAmnesty = target.startsWith(AMNESTY + ".");
        String preferredName = inAmnesty ? HAULER : ENVOY;
        PlayerFleetView carrier = active.economy().fleets().playerFleets().stream()
                .filter(f -> f.kind() == FleetKind.TRADE
                        && f.hasFlightCapableShip()
                        && !f.id().equals(activeTradeRouteFleetId)
                        && countCarriedMinerStations(f) > 0)
                .findFirst()
                .orElseGet(() -> DefenceSupport.findFleet(active, preferredName).orElse(null));
        if ((carrier == null || !carrier.hasFlightCapableShip()) && inAmnesty) {
            carrier = DefenceSupport.findFleet(active, ENVOY).orElse(null);
        }
        return carrier;
    }

    private int neededMinerStationsForExpansion(CampaignView.Active active, PlayerFleetView carrier) {
        String target = resolveStationExpansionTarget(active);
        if (target == null) {
            return 0;
        }
        BodyEconomyView body = DefenceSupport.body(active, target).orElse(null);
        int targetStations = (body != null && body.ownedByPlayer() && body.deployedDroids() >= 1) ? 1 : 2;
        int carried = carrier != null ? countCarriedMinerStations(carrier) : 0;
        int available =
                carried + DefenceSupport.stock(active, MINER_STATION) + DefenceSupport.queue(active, MINER_STATION);
        return Math.max(0, targetStations - available);
    }

    private static int countCarriedMinerStations(PlayerFleetView fleet) {
        int total = 0;
        for (int slot = 0; slot < 4; slot++) {
            total += DefenceSupport.fleetAttachmentCount(fleet, 0, slot, 3);
        }
        return total;
    }

    private static int findTradeShipSlot(PlayerFleetView fleet) {
        for (int slot = 0; slot < 4; slot++) {
            if (DefenceSupport.fleetUnitCount(fleet, 0, slot) > 0) {
                return slot;
            }
        }
        return -1;
    }

    private static String systemIdOf(String bodyId) {
        int dot = bodyId.indexOf('.');
        return dot > 0 ? bodyId.substring(0, dot) : bodyId;
    }

    private GameCommand manageTradeRouteExercise(CampaignView.Active active, NavigationScreen screen) {
        if (!activeTradeRouteFleetId.isEmpty()) {
            return null;
        }
        PlayerFleetView candidate = pickTradeRouteCandidate(active);
        if (candidate == null) {
            boolean anyAlreadyRouted = active.economy().fleets().playerFleets().stream()
                    .anyMatch(
                            f -> f.kind() == FleetKind.TRADE && f.tradeRoute() instanceof TradeRouteAssignment.Active);
            if (anyAlreadyRouted) {
                tradeRouteExerciseExhausted = true;
            }
            return null;
        }
        String mineStop = pickUnloadableMineStop(active, candidate.id());
        if (mineStop == null) {
            return null;
        }
        GameCommand cleared = DefenceSupport.clearEditorOrPickerOverlays(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen == NavigationScreen.GROUP_COMPOSITION
                && active.economy().fleets().activeListMode() == FleetListMode.MOBILE
                && candidate.id().equals(active.economy().fleets().selectedMobileFleetId())) {
            return new GameCommand.OpenTradeRouteBuilder();
        }
        return DefenceSupport.navigateToGroupComposition(active, screen, candidate.id());
    }

    private PlayerFleetView pickTradeRouteCandidate(CampaignView.Active active) {
        for (String name : List.of(HAULER, ENVOY)) {
            PlayerFleetView fleet = DefenceSupport.findFleet(active, name).orElse(null);
            if (fleet == null
                    || fleet.kind() != FleetKind.TRADE
                    || !fleet.hasFlightCapableShip()
                    || DefenceSupport.isInTransit(fleet)
                    || fleet.id().equals(activeStationFleetId)
                    || countCarriedMinerStations(fleet) > 0
                    || !(fleet.tradeRoute() instanceof TradeRouteAssignment.None)) {
                continue;
            }
            if (fleet.cargoCapacityTonnes() - fleet.usedCargoSpaceTonnes() <= 0L
                    && fleet.usedCargoSpaceTonnes() <= 0L) {
                continue;
            }
            if (pickUnloadableMineStop(active, fleet.id()) != null) {
                return fleet;
            }
        }
        return null;
    }

    private static String pickUnloadableMineStop(CampaignView.Active active, String fleetId) {
        BodyEconomyView home = DefenceSupport.body(active, HOME).orElseThrow();
        long cap = home.storageCapacityPerOre();
        CampaignResources homeOres = home.ores();
        PlayerFleetView fleet = active.economy().fleets().playerFleets().stream()
                .filter(f -> fleetId.equals(f.id()))
                .findFirst()
                .orElse(null);
        String preferredMine = (fleet != null && ENVOY.equals(fleet.name())) ? PENELOPE : APOLLO;
        for (String mineId : List.of(preferredMine, APOLLO, PENELOPE)) {
            BodyEconomyView mine = DefenceSupport.body(active, mineId).orElse(null);
            if (mine == null || !mine.ownedByPlayer()) {
                continue;
            }
            if (hasUnloadableOre(mine.ores(), homeOres, cap)) {
                return mineId;
            }
        }
        return null;
    }

    private static boolean hasUnloadableOre(CampaignResources mineOres, CampaignResources homeOres, long cap) {
        return (mineOres.detoxin() >= 100 && homeOres.detoxin() + 100L < cap)
                || (mineOres.energon() >= 100 && homeOres.energon() + 100L < cap)
                || (mineOres.kremir() >= 100 && homeOres.kremir() + 100L < cap)
                || (mineOres.lepitium() >= 100 && homeOres.lepitium() + 100L < cap)
                || (mineOres.raenium() >= 100 && homeOres.raenium() + 100L < cap)
                || (mineOres.texon() >= 100 && homeOres.texon() + 100L < cap);
    }

    private record CourseCandidate(StaffRole role, int developerCourse) {}

    private record ProductionNeed(ProductionCost cost, int missing) {}
}
