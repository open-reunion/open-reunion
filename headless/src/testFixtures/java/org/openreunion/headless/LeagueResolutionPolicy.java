package org.openreunion.headless;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.model.BattleSide;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.SessionProjection;

/**
 * Lawful headless player policy composing {@link AntaresAndLeaguePolicy} through League reconnaissance, fleet
 * refitting, ordered League conquests (or four-member direct war without Eran alliance), and Stage 6 Command Room
 * settlement before Rigel exploration.
 */
public final class LeagueResolutionPolicy {

    /** Default three-principal League conquest sequence when Undorlings are allied via Eran. */
    public static final List<String> DEFAULT_CONQUEST_ORDER = List.of("orionis.p3", "lyrae.p5", "lyrae.p7");

    /** Default four-principal conquest sequence when pursuing direct war without Eran alliance. */
    public static final List<String> DIRECT_WAR_CONQUEST_ORDER =
            List.of("orionis.p3", "lyrae.p5", "lyrae.p7", "lyrae.p3");

    private static final Set<String> VALID_PRINCIPALS = Set.of("orionis.p3", "lyrae.p5", "lyrae.p7", "lyrae.p3");
    private static final String AMNESTY = "amnesty";
    private static final String HOME = DefenceSupport.HOME;
    private static final String APOLLO = DefenceSupport.APOLLO;
    private static final String PENELOPE = "amnesty.p4.m4";
    private static final String STRIKE = "Strike";
    private static final String PATHFINDER = "Pathfinder";
    private static final String ENVOY = "Jade Envoy";
    private static final String HAULER = DefenceSupport.HAULER;
    private static final String SPACE_STATION = "space-station";
    private static final String SATELLITE_CARRIER = "satellite-carrier";
    private static final String SPY_SATELLITE = "spy-satellite";
    private static final String DESTROYER = "destroyer";
    private static final String MISSILE = "missile";
    private static final String BATTLE_TANK = "battle-tank";
    private static final String AIRCRAFT = "aircraft";
    private static final String FIGHTER_HIGH = "mach";
    private static final long FIGHTER_HIGH_COST = 300_000L;
    private static final int TARGET_HOME_HUNTERS = 160;
    private static final int TARGET_DESTROYERS = 4;
    private static final int TARGET_STARFIGHTERS = 55;
    private static final int MIN_REFIT_DESTROYERS = 3;
    private static final int MIN_REFIT_STARFIGHTERS = 38;
    private static final int TARGET_TANKS_ALLY = 90;
    private static final int TARGET_AIRCRAFT_ALLY = 40;
    private static final int TARGET_TANKS_DIRECT_WAR = 180;
    private static final int MIN_LAUNCH_TANKS_ALLY = 75;
    private static final int MIN_LAUNCH_AIRCRAFT_ALLY = 30;
    private static final int MIN_LAUNCH_TANKS_DIRECT_WAR = 150;
    private static final int MIN_LEAGUE_INFO = 40;

    private final List<String> conquestOrder;
    private final boolean eranAlliance;
    private final AntaresAndLeaguePolicy prefix;
    private final PaidIntelligencePolicy infraHelper;
    private final boolean qualificationMode;
    private final EnhancedExerciseTracker tracker;
    private boolean prefixSettled;

    /** Creates the default League-resolution policy with Eran Undorling alliance enabled. */
    public LeagueResolutionPolicy() {
        this(DEFAULT_CONQUEST_ORDER, true);
    }

    /** Creates a direct-war policy skipping Eran Undorling alliance and conquering all four principals. */
    public static LeagueResolutionPolicy directWar() {
        return new LeagueResolutionPolicy(DIRECT_WAR_CONQUEST_ORDER, false);
    }

    /**
     * Creates a configurable League-resolution policy.
     *
     * @param conquestOrder non-empty unique sequence of principal target body IDs to conquer
     * @param eranAlliance whether to settle the Eran Menu 2 alliance before recon and invasion
     */
    public LeagueResolutionPolicy(List<String> conquestOrder, boolean eranAlliance) {
        this(conquestOrder, eranAlliance, false, null);
    }

    LeagueResolutionPolicy(
            List<String> conquestOrder,
            boolean eranAlliance,
            boolean qualificationMode,
            EnhancedExerciseTracker tracker) {
        Objects.requireNonNull(conquestOrder, "conquestOrder");
        if (conquestOrder.isEmpty()) {
            throw new IllegalArgumentException("conquestOrder must not be empty");
        }
        var seen = new LinkedHashSet<String>();
        for (String target : conquestOrder) {
            if (target == null || !VALID_PRINCIPALS.contains(target)) {
                throw new IllegalArgumentException("Invalid League principal target: " + target);
            }
            if (!seen.add(target)) {
                throw new IllegalArgumentException("Duplicate League principal target: " + target);
            }
        }
        if (eranAlliance && seen.contains("lyrae.p3")) {
            throw new IllegalArgumentException(
                    "Allied Undorling home lyrae.p3 must not be targeted under Eran alliance");
        }
        if (!eranAlliance && !seen.containsAll(VALID_PRINCIPALS)) {
            throw new IllegalArgumentException("Direct-war route requires conquering all four League principals");
        }
        this.conquestOrder = List.copyOf(conquestOrder);
        this.eranAlliance = eranAlliance;
        this.qualificationMode = qualificationMode;
        this.tracker = tracker;
        this.prefix = new AntaresAndLeaguePolicy(qualificationMode, tracker);
        this.infraHelper = new PaidIntelligencePolicy(qualificationMode, tracker);
    }

    private LeagueResolutionPolicy(LeagueResolutionPolicy source, EnhancedExerciseTracker sharedTracker) {
        this.conquestOrder = source.conquestOrder;
        this.eranAlliance = source.eranAlliance;
        this.qualificationMode = source.qualificationMode;
        this.tracker = sharedTracker;
        this.prefix = source.prefix.copy(sharedTracker);
        this.infraHelper = source.infraHelper.copy(sharedTracker);
        this.prefixSettled = source.prefixSettled;
    }

    /** Returns an independent copy preserving exact public policy progression state. */
    public LeagueResolutionPolicy copy() {
        return new LeagueResolutionPolicy(this, tracker != null ? tracker.copy() : null);
    }

    LeagueResolutionPolicy copy(EnhancedExerciseTracker sharedTracker) {
        return new LeagueResolutionPolicy(this, sharedTracker);
    }

    /**
     * Drives {@code session} using only public projections until {@code goal} is reached or {@code maxSteps} expires.
     */
    public RunResult advanceTo(PlaySession session, LeagueResolutionLandmark goal, int maxSteps) {
        return advanceUntil(session, goal, _ -> false, maxSteps);
    }

    /**
     * Drives {@code session} using only public projections until {@code goal} is reached or {@code pause} evaluates
     * true.
     */
    public RunResult advanceUntil(
            PlaySession session, LeagueResolutionLandmark goal, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, goal, pause, maxSteps, PolicyRunHook.unbounded());
    }

    RunResult advanceUntil(
            PlaySession session,
            LeagueResolutionLandmark goal,
            Predicate<SessionProjection> pause,
            int maxSteps,
            PolicyRunHook hook) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(goal, "goal");
        Objects.requireNonNull(pause, "pause");
        Objects.requireNonNull(hook, "hook");
        if (maxSteps < 1) {
            throw new IllegalArgumentException("maxSteps must be positive");
        }

        var gateway = session.gateway();
        SessionProjection projection = gateway.readProjection();
        long baseCount = hook.commandsExecuted();
        var recentCmds = new java.util.ArrayDeque<String>();
        while (true) {
            if (tracker != null) {
                tracker.observe(projection);
            }
            if (reached(goal, projection) || pause.test(projection)) {
                return hook.finish(true, baseCount, "Reached " + goal, projection);
            }
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                    && goal != LeagueResolutionLandmark.CLEAN_EXIT) {
                return hook.finish(false, baseCount, goal + ": Reached DEFEAT_ENDING", projection);
            }
            if (hook.remainingSteps(baseCount, maxSteps) == 0L) {
                return hook.finish(
                        false,
                        baseCount,
                        "Step budget exhausted before " + goal + diagnosticTail(projection) + " recent=" + recentCmds,
                        projection);
            }
            if (!prefixSettled) {
                if (isAlreadyPastPrefix(projection)) {
                    prefixSettled = true;
                } else {
                    AntaresAndLeagueLandmark prefixGoal = eranAlliance
                            ? AntaresAndLeagueLandmark.ERAN_DEAL_SETTLED
                            : AntaresAndLeagueLandmark.LEAGUE_CONTACTED_AND_TIP_PAID;
                    RunResult prefixRun = prefix.advanceUntil(
                            session, prefixGoal, pause, hook.remainingDelegateSteps(baseCount, maxSteps), hook);
                    projection = prefixRun.projection();
                    if (!prefixRun.stopped()) {
                        return hook.finish(false, baseCount, prefixRun.detail(), projection);
                    }
                    if (pause.test(projection)) {
                        return hook.finish(true, baseCount, "Paused before " + goal, projection);
                    }
                    prefixSettled = true;
                    if (reached(goal, projection)) {
                        return hook.finish(true, baseCount, "Reached " + goal, projection);
                    }
                    continue;
                }
            }

            var before = projection;
            GameCommand command = choose(goal, projection);
            recentCmds.addLast(command.toString());
            if (recentCmds.size() > 8) {
                recentCmds.removeFirst();
            }
            CommandOutcome outcome = gateway.submit(CommandEnvelope.atRevision(
                    projection.sessionId(), projection.revision(), CommandSource.HEADLESS, command));
            projection = outcome.projection();
            boolean spatialRetry = infraHelper.recordCommandOutcome(command, outcome, projection);
            hook.record(command, before, outcome, spatialRetry);
            if (outcome.status() == CommandStatus.REJECTED && spatialRetry) {
                continue;
            }
            if (projection.activeScreen() == NavigationScreen.EXITED && goal != LeagueResolutionLandmark.CLEAN_EXIT) {
                return hook.finish(false, baseCount, goal + ": Campaign exited unexpectedly on " + command, projection);
            }
            if (outcome.status() != CommandStatus.APPLIED
                    && !(command instanceof GameCommand.RequestExit && outcome.status() == CommandStatus.TERMINAL)) {
                return hook.finish(false, baseCount, goal + ": " + command + ": " + outcome.detail(), projection);
            }
        }
    }

    private boolean isAlreadyPastPrefix(SessionProjection projection) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return false;
        }
        if (active.storyGrade() >= 6) {
            return true;
        }
        if (!active.economy().starMap().antaresDestroyed()) {
            return false;
        }
        if (!eranAlliance) {
            return hasLocalFlag(active, SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID);
        }
        return hasLocalFlag(active, SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED)
                && active.economy().spaceLocal().activeJobs().isEmpty();
    }

    private String diagnosticTail(SessionProjection projection) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return "";
        }
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        PlayerFleetView pathfinder =
                DefenceSupport.findFleet(active, PATHFINDER).orElse(null);
        PlayerFleetView envoy = DefenceSupport.findFleet(active, ENVOY).orElse(null);
        BodyEconomyView penelope = DefenceSupport.body(active, PENELOPE).orElse(null);
        CampaignResources homeOres =
                DefenceSupport.body(active, HOME).orElseThrow().ores();
        return " screen="
                + projection.activeScreen()
                + " next="
                + nextUnconqueredTarget(active)
                + " conq="
                + conqueredCount(active)
                + " envoy="
                + (envoy != null
                        ? envoy.status() + "@" + envoy.targetBodyId() + "(used=" + envoy.usedCargoSpaceTonnes() + ")"
                        : "none")
                + " pen="
                + (penelope != null
                        ? "("
                                + penelope.founded()
                                + ",dr="
                                + penelope.deployedDroids()
                                + ",rae="
                                + penelope.ores().raenium()
                                + ",tex="
                                + penelope.ores().texon()
                                + ")"
                        : "none")
                + " hours="
                + active.elapsedHours()
                + " cr="
                + active.resources().credits()
                + " ores=("
                + homeOres.detoxin()
                + ","
                + homeOres.energon()
                + ","
                + homeOres.kremir()
                + ","
                + homeOres.lepitium()
                + ","
                + homeOres.raenium()
                + ","
                + homeOres.texon()
                + ")"
                + " air="
                + DefenceSupport.knowledge(active, AIRCRAFT)
                + " actRes="
                + active.economy().research().activeInventionId()
                + " skills="
                + active.economy().personnel().developerSkills()
                + " editor="
                + active.economy().manufacturing().editor()
                + " pf="
                + (pathfinder != null
                        ? pathfinder.status()
                                + "@"
                                + pathfinder.targetBodyId()
                                + "(sc="
                                + DefenceSupport.fleetUnitCount(pathfinder, 0, 0)
                                + ",spy="
                                + DefenceSupport.fleetAttachmentCount(pathfinder, 0, 0, 1)
                                + ")"
                        : "none")
                + " strike="
                + (strike != null
                        ? strike.status()
                                + "@"
                                + strike.targetBodyId()
                                + "(D="
                                + DefenceSupport.fleetUnitCount(strike, 0, 2)
                                + ",SF="
                                + DefenceSupport.fleetUnitCount(strike, 0, 1)
                                + ",Tk="
                                + DefenceSupport.fleetUnitCount(strike, 1, 1)
                                + ",Ac="
                                + DefenceSupport.fleetUnitCount(strike, 1, 2)
                                + ",armed="
                                + areUnitsArmed(strike)
                                + ",DT="
                                + DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1)
                                + ",DM="
                                + DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2)
                                + ",ST="
                                + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1)
                                + ",SM="
                                + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2)
                                + ",TL="
                                + DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0)
                                + ",TT="
                                + DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1)
                                + ",AT="
                                + DefenceSupport.fleetAttachmentCount(strike, 1, 2, 1)
                                + ",AM="
                                + DefenceSupport.fleetAttachmentCount(strike, 1, 2, 2)
                                + ")"
                        : "none")
                + " ready="
                + readyToLaunchFromHome(active)
                + " infos="
                + conquestOrder.stream()
                        .map(t -> t + ":" + PaidIntelligencePolicy.knownBodyInfo(active, t)
                                + "/s"
                                + active.economy().recon().bodySatellites().getOrDefault(t, SatelliteState.NONE))
                        .toList()
                + " wStock=("
                + DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                + ","
                + DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                + ","
                + DefenceSupport.stock(active, MISSILE)
                + ")";
    }

    private boolean reached(LeagueResolutionLandmark goal, SessionProjection projection) {
        if (goal == LeagueResolutionLandmark.CLEAN_EXIT) {
            return projection.activeScreen() == NavigationScreen.EXITED;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)
                || isBusyTransientScreen(projection.activeScreen(), active)) {
            return false;
        }
        return switch (goal) {
            case ERAN_DEAL_SETTLED -> prefixSettled && projection.activeScreen() == NavigationScreen.COMMAND_ROOM;
            case LEAGUE_ASSAULT_READY ->
                projection.activeScreen() == NavigationScreen.COMMAND_ROOM && isAssaultReadyLandmark(active);
            case FIRST_LEAGUE_CONQUERED ->
                projection.activeScreen() == NavigationScreen.COMMAND_ROOM && conqueredCount(active) >= 1;
            case SECOND_LEAGUE_CONQUERED ->
                projection.activeScreen() == NavigationScreen.COMMAND_ROOM && conqueredCount(active) >= 2;
            case LEAGUE_RESOLVED ->
                projection.activeScreen() == NavigationScreen.COMMAND_ROOM && isLeagueResolved(active);
            case CLEAN_EXIT -> false;
        };
    }

    private boolean isAssaultReadyLandmark(CampaignView.Active active) {
        if (!allUnconqueredTargetsInfoReady(active)) {
            return false;
        }
        if (eranAlliance && !DefenceSupport.done(active, AIRCRAFT)) {
            return false;
        }
        String firstTarget = nextUnconqueredTarget(active);
        if (firstTarget == null) {
            return false;
        }
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        return strike != null
                && strike.status() == FleetStatus.ORBITING
                && firstTarget.equals(strike.targetBodyId())
                && isStrikeMeetMinimumLaunch(active, strike);
    }

    private static boolean isLeagueResolved(CampaignView.Active active) {
        return active.storyGrade() >= 6
                && active.economy().starMap().systemKnowledge().get("rigel") == SystemKnowledge.DISCOVERED
                && DefenceSupport.done(active, "cruiser");
    }

    private GameCommand choose(LeagueResolutionLandmark goal, SessionProjection projection) {
        NavigationScreen screen = projection.activeScreen();
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            throw new IllegalStateException("Active campaign required on " + screen);
        }
        if (goal == LeagueResolutionLandmark.CLEAN_EXIT) {
            if (screen == NavigationScreen.COMMAND_ROOM) {
                return new GameCommand.RequestExit();
            }
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : new GameCommand.ReturnToCommandRoom();
        }
        if (screen == NavigationScreen.DEFEAT_ENDING) {
            return new GameCommand.RequestExit();
        }
        if (active.pendingNotice() instanceof PendingNoticeView.None) {
            if (screen == NavigationScreen.GROUND_ASSIGNMENT) {
                return new GameCommand.StartGroundBattle();
            }
            if (screen == NavigationScreen.GROUND_COMBAT) {
                return handleGroundCombat(active.economy().groundCombat().pendingEncounter());
            }
        }
        GameCommand urgent =
                DefenceSupport.handleUrgentOverlayOrCombat(active, screen, PaidIntelligencePolicy.TALK_PREFERENCES);
        if (urgent != null) {
            return urgent;
        }
        if (isLeagueResolved(active)
                || (goal == LeagueResolutionLandmark.FIRST_LEAGUE_CONQUERED && conqueredCount(active) >= 1)
                || (goal == LeagueResolutionLandmark.SECOND_LEAGUE_CONQUERED && conqueredCount(active) >= 2)) {
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : DefenceSupport.waitForHour(active, screen);
        }
        if (qualificationMode && tracker != null) {
            GameCommand pendingOverlay = tracker.finishPendingEnhancedOverlay(projection, active, screen);
            if (pendingOverlay != null) {
                return pendingOverlay;
            }
        }
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor) {
            return finishManufacturingEditor(active, editor);
        }
        if (active.economy().personnel().activeQuote() instanceof ActiveCourseQuoteView.Quoted quote) {
            GameCommand quoteCmd = handleCourseQuote(active, screen, quote);
            if (quoteCmd != null) {
                return quoteCmd;
            }
        }
        if (active.economy().colonisationEditor().open()) {
            return PaidIntelligencePolicy.handleOpenColonisation(
                    active, active.economy().colonisationEditor());
        }

        // Complete any open Hauler / Envoy / Pathfinder / Strike destination or cargo screen if started cleanly.
        GameCommand envoyPark = parkEnvoySafelyOrShuttle(active, screen);
        if (envoyPark != null) {
            return envoyPark;
        }

        GameCommand aircraftTech = ensureAircraftResearch(projection, active, screen);
        if (aircraftTech != null) {
            return aircraftTech;
        }

        if (qualificationMode
                && tracker != null
                && (DefenceSupport.done(active, AIRCRAFT)
                        || !active.economy().research().activeInventionId().isEmpty()
                        || active.economy().personnel().courses().size() == 1)) {
            GameCommand uniCmd = tracker.maybeRunConcurrentUniversityCourse(projection, active, screen, 80_000L);
            if (uniCmd != null) {
                return uniCmd;
            }
        }

        boolean savingForCourses =
                qualificationMode && tracker != null && tracker.isSavingForConcurrentCourses(projection, active);

        GameCommand reconCmd = manageLeagueSpyRecon(active, screen);
        if (reconCmd != null) {
            return reconCmd;
        }

        if (!savingForCourses) {
            GameCommand assaultCmd = manageStrikeRefitAndInvasion(active, screen);
            if (assaultCmd != null) {
                return assaultCmd;
            }
        }

        GameCommand haulerCmd = haulApolloEnergon(active, screen);
        if (haulerCmd != null) {
            return haulerCmd;
        }

        long infraReserve = active.resources().credits() >= 320_000L && !FIGHTER_HIGH.equals(fighterAppointment(active))
                ? FIGHTER_HIGH_COST
                : 30_000L;
        if (savingForCourses) {
            infraReserve = Math.max(infraReserve, 200_000L);
        }
        GameCommand infra = infraHelper.maintainColonyInfrastructureWithoutCarrier(
                projection, active, screen, infraReserve, TARGET_HOME_HUNTERS);
        return infra != null ? infra : DefenceSupport.waitForHour(active, screen);
    }

    private GameCommand parkEnvoySafelyOrShuttle(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView envoy = DefenceSupport.findFleet(active, ENVOY).orElse(null);
        if (envoy == null || DefenceSupport.isInTransit(envoy)) {
            return null;
        }
        BodyEconomyView penelope = DefenceSupport.body(active, PENELOPE).orElse(null);
        CampaignResources homeOres =
                DefenceSupport.body(active, HOME).orElseThrow().ores();
        if (HOME.equals(envoy.targetBodyId())) {
            if (DefenceSupport.totalOreTonnes(envoy.cargoOres()) > 0) {
                String unload = DefenceSupport.unloadableHomeOre(envoy.cargoOres(), homeOres)
                        .orElse(null);
                if (unload != null) {
                    return DefenceSupport.transferHaulerOre(active, screen, envoy, unload, true);
                }
            }
            boolean needRae = homeOres.raenium() < 45_000L
                    && penelope != null
                    && penelope.ores().raenium() >= 300;
            boolean needTex = homeOres.texon() < 25_000L
                    && penelope != null
                    && penelope.ores().texon() >= 400;
            if (penelope != null && penelope.founded() && (needRae || needTex)) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, envoy, AMNESTY, PENELOPE);
            }
            String contactTarget = nextUncontactedLeagueTarget(active);
            if (contactTarget != null) {
                return PaidIntelligencePolicy.travelInterstellarToBody(
                        active, screen, envoy, systemOf(contactTarget), contactTarget);
            }
            return null;
        }
        String contactTarget = nextUncontactedLeagueTarget(active);
        if (contactTarget != null && !PENELOPE.equals(envoy.targetBodyId())) {
            if (!contactTarget.equals(envoy.targetBodyId())) {
                return PaidIntelligencePolicy.travelInterstellarToBody(
                        active, screen, envoy, systemOf(contactTarget), contactTarget);
            }
            return null;
        }
        if (PENELOPE.equals(envoy.targetBodyId())) {
            long freeRoom = Math.max(0L, envoy.cargoCapacityTonnes() - envoy.usedCargoSpaceTonnes());
            if (freeRoom >= 100 && penelope != null) {
                if (homeOres.raenium() < 45_000L && penelope.ores().raenium() >= 100) {
                    return DefenceSupport.transferHaulerOre(active, screen, envoy, "raenium", false);
                }
                if (homeOres.texon() < 25_000L && penelope.ores().texon() >= 100) {
                    return DefenceSupport.transferHaulerOre(active, screen, envoy, "texon", false);
                }
            }
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, envoy, AMNESTY, HOME);
        }
        return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, envoy, AMNESTY, HOME);
    }

    private static GameCommand haulApolloEnergon(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView hauler = DefenceSupport.findFleet(active, HAULER).orElse(null);
        if (hauler == null
                || DefenceSupport.isInTransit(hauler)
                || EnhancedExerciseTracker.isTradeRouteActive(hauler)) {
            return null;
        }
        CampaignResources homeOres =
                DefenceSupport.body(active, HOME).orElseThrow().ores();
        BodyEconomyView apollo = DefenceSupport.body(active, APOLLO).orElse(null);
        if (HOME.equals(hauler.targetBodyId())) {
            if (DefenceSupport.totalOreTonnes(hauler.cargoOres()) > 0) {
                String unload = DefenceSupport.unloadableHomeOre(hauler.cargoOres(), homeOres)
                        .orElse(null);
                if (unload != null) {
                    return DefenceSupport.transferHaulerOre(active, screen, hauler, unload, true);
                }
            }
            if (homeOres.energon() < 30_000L && apollo != null && apollo.ores().energon() >= 250) {
                return DefenceSupport.travelToBody(active, screen, hauler, APOLLO);
            }
            return null;
        }
        if (APOLLO.equals(hauler.targetBodyId())) {
            if (homeOres.energon() >= 30_000L) {
                if (hauler.cargoOres().energon() > 0) {
                    return DefenceSupport.travelToBody(active, screen, hauler, HOME);
                }
                return null;
            }
            long freeRoom = Math.max(0L, hauler.cargoCapacityTonnes() - hauler.usedCargoSpaceTonnes());
            if (freeRoom > 0 && apollo != null && apollo.ores().energon() > 0) {
                return DefenceSupport.transferHaulerOre(active, screen, hauler, "energon", false);
            }
            if (hauler.cargoOres().energon() > 0) {
                return DefenceSupport.travelToBody(active, screen, hauler, HOME);
            }
            return null;
        }
        return null;
    }

    private GameCommand ensureAircraftResearch(
            SessionProjection projection, CampaignView.Active active, NavigationScreen screen) {
        if (!eranAlliance || DefenceSupport.done(active, AIRCRAFT)) {
            return null;
        }
        var skills = active.economy().personnel().developerSkills();
        int maths = skills.getOrDefault(ResearchDiscipline.MATHEMATICS, 0);
        int phys = skills.getOrDefault(ResearchDiscipline.PHYSICS, 0);
        int elec = skills.getOrDefault(ResearchDiscipline.ELECTRONICS, 0);
        int ai = skills.getOrDefault(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 0);
        if (maths >= 6 && phys >= 7 && elec >= 5 && ai >= 1) {
            if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, AIRCRAFT))
                    && active.economy().research().activeInventionId().isEmpty()) {
                return DefenceSupport.startResearch(active, screen, AIRCRAFT);
            }
            return null;
        }
        int neededCourse = desiredAircraftDeveloperCourse(maths, phys, elec, ai);
        if (neededCourse > 0
                && active.economy().research().activeInventionId().isEmpty()
                && !DefenceSupport.isDeveloperOnCourse(active.economy().personnel())
                && !(active.economy().personnel().activeQuote() instanceof ActiveCourseQuoteView.Quoted)
                && active.resources().credits() >= 60_000L) {
            if (qualificationMode
                    && !EnhancedExerciseTracker.canRequestCourseQuote(
                            projection, active, StaffRole.DEVELOPER, neededCourse)) {
                return null;
            }
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            if (cleared != null) {
                return cleared;
            }
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.RequestCourseQuote(StaffRole.DEVELOPER, neededCourse)
                    : new GameCommand.OpenPersonnel();
        }
        return null;
    }

    private GameCommand handleCourseQuote(
            CampaignView.Active active, NavigationScreen screen, ActiveCourseQuoteView.Quoted quote) {
        if (eranAlliance && !DefenceSupport.done(active, AIRCRAFT)) {
            var skills = active.economy().personnel().developerSkills();
            int needed = desiredAircraftDeveloperCourse(
                    skills.getOrDefault(ResearchDiscipline.MATHEMATICS, 0),
                    skills.getOrDefault(ResearchDiscipline.PHYSICS, 0),
                    skills.getOrDefault(ResearchDiscipline.ELECTRONICS, 0),
                    skills.getOrDefault(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 0));
            if (needed > 0 && quote.role() == StaffRole.DEVELOPER && quote.developerCourse() == needed) {
                return screen == NavigationScreen.PERSONNEL
                        ? new GameCommand.ConfirmCourseQuote()
                        : new GameCommand.OpenPersonnel();
            }
        }
        return PaidIntelligencePolicy.handleCourseQuote(active, screen, quote, 0L);
    }

    private static int desiredAircraftDeveloperCourse(int maths, int phys, int elec, int ai) {
        if (phys < 7) {
            return 2;
        }
        if (maths < 6) {
            return 1;
        }
        if (elec < 5) {
            return 3;
        }
        if (ai < 1) {
            return 4;
        }
        return 0;
    }

    private GameCommand manageLeagueSpyRecon(CampaignView.Active active, NavigationScreen screen) {
        List<String> missingSpySatTargets = new ArrayList<>();
        for (String target : conquestOrder) {
            boolean owned = DefenceSupport.body(active, target)
                    .map(BodyEconomyView::ownedByPlayer)
                    .orElse(false);
            if (owned) {
                continue;
            }
            int info = PaidIntelligencePolicy.knownBodyInfo(active, target);
            SatelliteState sat = active.economy().recon().bodySatellites().getOrDefault(target, SatelliteState.NONE);
            if (info < MIN_LEAGUE_INFO && !(sat instanceof SatelliteState.Spy)) {
                missingSpySatTargets.add(target);
            }
        }
        PlayerFleetView pathfinder =
                DefenceSupport.findFleet(active, PATHFINDER).orElse(null);
        if (pathfinder == null || DefenceSupport.isInTransit(pathfinder)) {
            return null;
        }
        if (missingSpySatTargets.isEmpty()) {
            if (!HOME.equals(pathfinder.targetBodyId())) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, pathfinder, AMNESTY, HOME);
            }
            return null;
        }

        int carriers = DefenceSupport.fleetUnitCount(pathfinder, 0, 0);
        int carriedSpySats = DefenceSupport.fleetAttachmentCount(pathfinder, 0, 0, 1);
        int desiredBatch = missingSpySatTargets.size();
        boolean finishLoadingAtHome = HOME.equals(pathfinder.targetBodyId()) && carriedSpySats < desiredBatch;
        if (!finishLoadingAtHome && carriedSpySats > 0) {
            String nextSpyTarget = missingSpySatTargets.getFirst();
            String systemId = systemOf(nextSpyTarget);
            if (!nextSpyTarget.equals(pathfinder.targetBodyId()) || pathfinder.status() != FleetStatus.ORBITING) {
                return PaidIntelligencePolicy.travelInterstellarToBody(
                        active, screen, pathfinder, systemId, nextSpyTarget);
            }
            return PaidIntelligencePolicy.deployViaStarMap(
                    active, screen, systemId, nextSpyTarget, new GameCommand.DeploySpySatellite(nextSpyTarget));
        }

        // Load Carriers and Spy Satellites at Home.
        if (!HOME.equals(pathfinder.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, pathfinder, AMNESTY, HOME);
        }
        if (carriers < desiredBatch) {
            if (DefenceSupport.stock(active, SATELLITE_CARRIER) > 0) {
                if (pathfinder.status() != FleetStatus.DOCKED) {
                    return toggleLaunchOrDock(active, screen, pathfinder.id());
                }
                GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, pathfinder.id());
                return nav != null
                        ? nav
                        : new GameCommand.AdjustGroupUnit(
                                pathfinder.id(), FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1);
            }
            if (DefenceSupport.queue(active, SATELLITE_CARRIER) == 0
                    && PaidIntelligencePolicy.hasResources(active, 1_530L, 55, 105, 27, 18, 0, 0)) {
                return PaidIntelligencePolicy.manufactureItem(
                        active, screen, SATELLITE_CARRIER, desiredBatch - carriers, 1_530L);
            }
            return null;
        }
        if (DefenceSupport.stock(active, SPY_SATELLITE) > 0) {
            if (pathfinder.status() != FleetStatus.DOCKED) {
                return toggleLaunchOrDock(active, screen, pathfinder.id());
            }
            GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, pathfinder.id());
            return nav != null
                    ? nav
                    : new GameCommand.AdjustGroupAttachment(
                            pathfinder.id(), FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1, 1);
        }
        int missingSats = desiredBatch
                - DefenceSupport.stock(active, SPY_SATELLITE)
                - DefenceSupport.queue(active, SPY_SATELLITE);
        if (missingSats > 0 && PaidIntelligencePolicy.hasResources(active, 3_546L, 53, 255, 80, 335, 890, 900)) {
            return PaidIntelligencePolicy.manufactureItem(active, screen, SPY_SATELLITE, missingSats, 3_546L);
        }
        return null;
    }

    private GameCommand manageStrikeRefitAndInvasion(CampaignView.Active active, NavigationScreen screen) {
        if (!FIGHTER_HIGH.equals(fighterAppointment(active))
                && active.resources().credits() >= FIGHTER_HIGH_COST + 40_000L) {
            return PaidIntelligencePolicy.hireCandidate(active, screen, FIGHTER_HIGH);
        }

        String nextTarget = nextUnconqueredTarget(active);
        if (nextTarget == null) {
            return null;
        }
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        if (strike == null || DefenceSupport.isInTransit(strike)) {
            return null;
        }

        if (HOME.equals(strike.targetBodyId())) {
            if (strike.status() != FleetStatus.DOCKED) {
                if (isStrikeMeetFullTarget(active, strike) && readyToLaunchFromHome(active)) {
                    return PaidIntelligencePolicy.travelInterstellarToBody(
                            active, screen, strike, systemOf(nextTarget), nextTarget);
                }
                return toggleLaunchOrDock(active, screen, strike.id());
            }
            GameCommand equipCmd = equipStrikeAtHome(active, screen, strike);
            if (equipCmd != null) {
                return equipCmd;
            }
            GameCommand mfgCmd = manufactureStrikeStock(active, screen, strike);
            if (mfgCmd != null) {
                return mfgCmd;
            }
            if (isStrikeMeetFullTarget(active, strike) && readyToLaunchFromHome(active)) {
                return PaidIntelligencePolicy.travelInterstellarToBody(
                        active, screen, strike, systemOf(nextTarget), nextTarget);
            }
            return null;
        }

        if (needsEmergencyRefitMidCampaign(strike)) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, AMNESTY, HOME);
        }

        if (!nextTarget.equals(strike.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(
                    active, screen, strike, systemOf(nextTarget), nextTarget);
        }

        if (strike.status() == FleetStatus.ORBITING
                && PaidIntelligencePolicy.knownBodyInfo(active, nextTarget) >= MIN_LEAGUE_INFO
                && PaidIntelligencePolicy.pilotGrade(active) >= 3
                && hasFighterGradeAtLeastTwo(active)) {
            if (!allUnconqueredTargetsInfoReady(active) && !isPastFirstConquest(active)) {
                // Keep parked at initial target until all conquest targets reach info >= 40 so LEAGUE_ASSAULT_READY
                // fires cleanly before battle #1 while all spy satellites run in parallel.
                return null;
            }
            return PaidIntelligencePolicy.deployViaStarMap(
                    active,
                    screen,
                    systemOf(nextTarget),
                    nextTarget,
                    new GameCommand.InitiateGroundAssault(strike.id(), nextTarget));
        }
        return null;
    }

    private boolean readyToLaunchFromHome(CampaignView.Active active) {
        if (eranAlliance && !DefenceSupport.done(active, AIRCRAFT)) {
            return false;
        }
        return allUnconqueredTargetsInfoReady(active);
    }

    private boolean isStrikeMeetFullTarget(CampaignView.Active active, PlayerFleetView strike) {
        int dest = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int tanks = DefenceSupport.fleetUnitCount(strike, 1, 1);
        int aircraft = DefenceSupport.fleetUnitCount(strike, 1, 2);
        int tgtTanks = eranAlliance ? TARGET_TANKS_ALLY : TARGET_TANKS_DIRECT_WAR;
        if (dest < TARGET_DESTROYERS || sf < TARGET_STARFIGHTERS || tanks < tgtTanks) {
            return false;
        }
        if (eranAlliance && DefenceSupport.done(active, AIRCRAFT) && aircraft < TARGET_AIRCRAFT_ALLY) {
            return false;
        }
        return areUnitsArmed(strike);
    }

    private boolean isStrikeMeetMinimumLaunch(CampaignView.Active active, PlayerFleetView strike) {
        int dest = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int tanks = DefenceSupport.fleetUnitCount(strike, 1, 1);
        int aircraft = DefenceSupport.fleetUnitCount(strike, 1, 2);
        int minTanks = eranAlliance ? MIN_LAUNCH_TANKS_ALLY : MIN_LAUNCH_TANKS_DIRECT_WAR;
        if (dest < MIN_REFIT_DESTROYERS || sf < MIN_REFIT_STARFIGHTERS || tanks < minTanks) {
            return false;
        }
        if (eranAlliance && DefenceSupport.done(active, AIRCRAFT) && aircraft < MIN_LAUNCH_AIRCRAFT_ALLY) {
            return false;
        }
        return areUnitsArmed(strike);
    }

    private boolean needsEmergencyRefitMidCampaign(PlayerFleetView strike) {
        int dest = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int tanks = DefenceSupport.fleetUnitCount(strike, 1, 1);
        int aircraft = DefenceSupport.fleetUnitCount(strike, 1, 2);
        if (dest < 2 || sf < 28) {
            return true;
        }
        return eranAlliance ? (tanks < 55 && aircraft < 22) : tanks < 120;
    }

    private static boolean areUnitsArmed(PlayerFleetView strike) {
        int dest = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int tanks = DefenceSupport.fleetUnitCount(strike, 1, 1);
        int aircraft = DefenceSupport.fleetUnitCount(strike, 1, 2);
        return DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1) >= 2 * dest
                && DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2) >= 4 * dest
                && DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1) >= 4 * sf
                && DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2) >= sf
                && DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0) >= 3 * tanks
                && DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1) >= tanks
                && DefenceSupport.fleetAttachmentCount(strike, 1, 2, 1) >= 4 * aircraft
                && DefenceSupport.fleetAttachmentCount(strike, 1, 2, 2) >= aircraft;
    }

    private GameCommand equipStrikeAtHome(CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike) {
        int dest = DefenceSupport.fleetUnitCount(strike, 0, 2);
        int sf = DefenceSupport.fleetUnitCount(strike, 0, 1);
        int tanks = DefenceSupport.fleetUnitCount(strike, 1, 1);
        int aircraft = DefenceSupport.fleetUnitCount(strike, 1, 2);

        boolean needDest = dest < TARGET_DESTROYERS && DefenceSupport.stock(active, DESTROYER) > 0;
        boolean needSf = sf < TARGET_STARFIGHTERS && DefenceSupport.stock(active, DefenceSupport.STARFIGHTER) > 0;
        int tgtTanks = eranAlliance ? TARGET_TANKS_ALLY : TARGET_TANKS_DIRECT_WAR;
        boolean needTank = tanks < tgtTanks && DefenceSupport.stock(active, BATTLE_TANK) > 0;
        boolean needAir = eranAlliance
                && DefenceSupport.done(active, AIRCRAFT)
                && aircraft < TARGET_AIRCRAFT_ALLY
                && DefenceSupport.stock(active, AIRCRAFT) > 0;

        boolean needDestTwin = DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1) < 2 * dest
                && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needDestMiss = DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2) < 4 * dest
                && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needSfTwin = DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1) < 4 * sf
                && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needSfMiss =
                DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2) < sf && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needTankLaser = DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0) < 3 * tanks
                && DefenceSupport.stock(active, DefenceSupport.LASER_CANNON) > 0;
        boolean needTankTwin = DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1) < tanks
                && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needAirTwin = DefenceSupport.fleetAttachmentCount(strike, 1, 2, 1) < 4 * aircraft
                && DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN) > 0;
        boolean needAirMiss = DefenceSupport.fleetAttachmentCount(strike, 1, 2, 2) < aircraft
                && DefenceSupport.stock(active, MISSILE) > 0;

        if (!needDest
                && !needSf
                && !needTank
                && !needAir
                && !needDestTwin
                && !needDestMiss
                && !needSfTwin
                && !needSfMiss
                && !needTankLaser
                && !needTankTwin
                && !needAirTwin
                && !needAirMiss) {
            return null;
        }
        GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, strike.id());
        if (nav != null) {
            return nav;
        }
        if (needDest) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 1);
        }
        if (needDestTwin) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 1, 1);
        }
        if (needDestMiss) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 2, 2, 1);
        }
        if (needSf) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1);
        }
        if (needSfTwin) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 1, 1);
        }
        if (needSfMiss) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 1, 2, 1);
        }
        if (needTank) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 1);
        }
        if (needTankLaser) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 0, 1);
        }
        if (needTankTwin) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 1, 1, 1);
        }
        if (needAir) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 2, 1);
        }
        if (needAirTwin) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 2, 1, 1);
        }
        return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 2, 2, 1);
    }

    private GameCommand manufactureStrikeStock(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike) {
        int destHave = DefenceSupport.fleetUnitCount(strike, 0, 2)
                + DefenceSupport.stock(active, DESTROYER)
                + DefenceSupport.queue(active, DESTROYER);
        int sfHave = DefenceSupport.fleetUnitCount(strike, 0, 1)
                + DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                + DefenceSupport.queue(active, DefenceSupport.STARFIGHTER);
        int tanksHave = DefenceSupport.fleetUnitCount(strike, 1, 1)
                + DefenceSupport.stock(active, BATTLE_TANK)
                + DefenceSupport.queue(active, BATTLE_TANK);
        int airHave = DefenceSupport.fleetUnitCount(strike, 1, 2)
                + DefenceSupport.stock(active, AIRCRAFT)
                + DefenceSupport.queue(active, AIRCRAFT);
        int tgtTanks = eranAlliance ? TARGET_TANKS_ALLY : TARGET_TANKS_DIRECT_WAR;
        int tgtAir = eranAlliance && DefenceSupport.done(active, AIRCRAFT) ? TARGET_AIRCRAFT_ALLY : 0;

        if (destHave < TARGET_DESTROYERS
                && DefenceSupport.stock(active, SPACE_STATION) == 0
                && DefenceSupport.queue(active, SPACE_STATION) == 0
                && PaidIntelligencePolicy.hasResources(active, 28_500L, 60_000, 48_000, 6_590, 2_585, 2_000, 3_270)) {
            return PaidIntelligencePolicy.manufactureItem(active, screen, SPACE_STATION, 1, 28_500L);
        }

        // Arm owned space & ground units first, then build missing hulls.
        int missilesForOwned = (4 * destHave + sfHave + airHave)
                - (DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2)
                        + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2)
                        + DefenceSupport.fleetAttachmentCount(strike, 1, 2, 2)
                        + DefenceSupport.stock(active, MISSILE)
                        + DefenceSupport.queue(active, MISSILE));
        if (missilesForOwned > 0
                && DefenceSupport.queue(active, MISSILE) == 0
                && PaidIntelligencePolicy.hasResources(active, 3_000L, 40, 50, 60, 50, 80, 300)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, MISSILE, Math.min(12, missilesForOwned), 3_000L);
        }

        int twinsForOwned = (2 * destHave + 4 * sfHave + tanksHave + 4 * airHave)
                - (DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1)
                        + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1)
                        + DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1)
                        + DefenceSupport.fleetAttachmentCount(strike, 1, 2, 1)
                        + DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                        + DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN));
        if (twinsForOwned > 0
                && DefenceSupport.queue(active, DefenceSupport.TWIN_LASER_GUN) == 0
                && PaidIntelligencePolicy.hasResources(active, 2_650L, 85, 75, 35, 25, 118, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.TWIN_LASER_GUN, Math.min(16, twinsForOwned), 2_650L);
        }

        int lasersForOwned = (3 * tanksHave)
                - (DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0)
                        + DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                        + DefenceSupport.queue(active, DefenceSupport.LASER_CANNON));
        if (lasersForOwned > 0
                && DefenceSupport.queue(active, DefenceSupport.LASER_CANNON) == 0
                && PaidIntelligencePolicy.hasResources(active, 1_550L, 50, 35, 16, 15, 78, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.LASER_CANNON, Math.min(16, lasersForOwned), 1_550L);
        }

        if (destHave < TARGET_DESTROYERS
                && DefenceSupport.stock(active, SPACE_STATION) > 0
                && DefenceSupport.queue(active, DESTROYER) == 0
                && PaidIntelligencePolicy.hasResources(active, 38_000L, 7_500, 13_500, 2_056, 8_000, 2_000, 1_530)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DESTROYER, Math.min(2, TARGET_DESTROYERS - destHave), 38_000L);
        }

        if (sfHave < TARGET_STARFIGHTERS
                && DefenceSupport.queue(active, DefenceSupport.STARFIGHTER) == 0
                && PaidIntelligencePolicy.hasResources(active, 8_400L, 1_490, 1_730, 506, 490, 120, 515)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, DefenceSupport.STARFIGHTER, Math.min(10, TARGET_STARFIGHTERS - sfHave), 8_400L);
        }

        if (tanksHave < tgtTanks
                && DefenceSupport.queue(active, BATTLE_TANK) == 0
                && PaidIntelligencePolicy.hasResources(active, 6_000L, 1_300, 1_215, 66, 95, 780, 150)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, BATTLE_TANK, Math.min(12, tgtTanks - tanksHave), 6_000L);
        }

        if (airHave < tgtAir
                && DefenceSupport.done(active, AIRCRAFT)
                && DefenceSupport.queue(active, AIRCRAFT) == 0
                && PaidIntelligencePolicy.hasResources(active, 17_000L, 700, 2_455, 1_455, 500, 200, 200)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, AIRCRAFT, Math.min(10, tgtAir - airHave), 17_000L);
        }
        return null;
    }

    private GameCommand finishManufacturingEditor(
            CampaignView.Active active, ActiveManufacturingEditorView.Open editor) {
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        int destHave = strike != null ? DefenceSupport.fleetUnitCount(strike, 0, 2) : 0;
        int sfHave = strike != null ? DefenceSupport.fleetUnitCount(strike, 0, 1) : 0;
        int tanksHave = strike != null ? DefenceSupport.fleetUnitCount(strike, 1, 1) : 0;
        int airHave = strike != null ? DefenceSupport.fleetUnitCount(strike, 1, 2) : 0;

        int destOwned = destHave + DefenceSupport.stock(active, DESTROYER) + DefenceSupport.queue(active, DESTROYER);
        int sfOwned = sfHave
                + DefenceSupport.stock(active, DefenceSupport.STARFIGHTER)
                + DefenceSupport.queue(active, DefenceSupport.STARFIGHTER);
        int tanksOwned =
                tanksHave + DefenceSupport.stock(active, BATTLE_TANK) + DefenceSupport.queue(active, BATTLE_TANK);
        int airOwned = airHave + DefenceSupport.stock(active, AIRCRAFT) + DefenceSupport.queue(active, AIRCRAFT);
        int tgtTanks = eranAlliance ? TARGET_TANKS_ALLY : TARGET_TANKS_DIRECT_WAR;
        int tgtAir = eranAlliance && DefenceSupport.done(active, AIRCRAFT) ? TARGET_AIRCRAFT_ALLY : 0;

        int missingTargets = 0;
        for (String t : conquestOrder) {
            boolean owned = DefenceSupport.body(active, t)
                    .map(BodyEconomyView::ownedByPlayer)
                    .orElse(false);
            SatelliteState sat = active.economy().recon().bodySatellites().getOrDefault(t, SatelliteState.NONE);
            if (!owned
                    && PaidIntelligencePolicy.knownBodyInfo(active, t) < MIN_LEAGUE_INFO
                    && !(sat instanceof SatelliteState.Spy)) {
                missingTargets++;
            }
        }
        PlayerFleetView pathfinder =
                DefenceSupport.findFleet(active, PATHFINDER).orElse(null);
        int carriers = pathfinder != null ? DefenceSupport.fleetUnitCount(pathfinder, 0, 0) : 0;
        boolean strikeLoadingAtHome =
                strike != null && HOME.equals(strike.targetBodyId()) && strike.status() == FleetStatus.DOCKED;

        int desiredDelta = switch (editor.recipeId()) {
            case SPACE_STATION ->
                strikeLoadingAtHome ? 1 - DefenceSupport.stock(active, SPACE_STATION) - editor.existingQueue() : -1;
            case SATELLITE_CARRIER ->
                missingTargets - carriers - DefenceSupport.stock(active, SATELLITE_CARRIER) - editor.existingQueue();
            case SPY_SATELLITE -> missingTargets - DefenceSupport.stock(active, SPY_SATELLITE) - editor.existingQueue();
            case DESTROYER -> strikeLoadingAtHome ? Math.min(2, TARGET_DESTROYERS - destOwned) : -1;
            case DefenceSupport.STARFIGHTER -> strikeLoadingAtHome ? Math.min(10, TARGET_STARFIGHTERS - sfOwned) : -1;
            case BATTLE_TANK -> strikeLoadingAtHome ? Math.min(12, tgtTanks - tanksOwned) : -1;
            case AIRCRAFT -> strikeLoadingAtHome ? Math.min(10, tgtAir - airOwned) : -1;
            case MISSILE ->
                strikeLoadingAtHome
                        ? Math.min(
                                12,
                                (4 * destOwned + sfOwned + airOwned)
                                        - ((DefenceSupport.fleetAttachmentCount(strike, 0, 2, 2)
                                                        + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 2)
                                                        + DefenceSupport.fleetAttachmentCount(strike, 1, 2, 2))
                                                + DefenceSupport.stock(active, MISSILE)
                                                + editor.existingQueue()))
                        : -1;
            case DefenceSupport.TWIN_LASER_GUN ->
                strikeLoadingAtHome
                        ? Math.min(
                                16,
                                (2 * destOwned + 4 * sfOwned + tanksOwned + 4 * airOwned)
                                        - ((DefenceSupport.fleetAttachmentCount(strike, 0, 2, 1)
                                                        + DefenceSupport.fleetAttachmentCount(strike, 0, 1, 1)
                                                        + DefenceSupport.fleetAttachmentCount(strike, 1, 1, 1)
                                                        + DefenceSupport.fleetAttachmentCount(strike, 1, 2, 1))
                                                + DefenceSupport.stock(active, DefenceSupport.TWIN_LASER_GUN)
                                                + editor.existingQueue()))
                        : -1;
            case DefenceSupport.LASER_CANNON ->
                strikeLoadingAtHome
                        ? Math.min(
                                16,
                                (3 * tanksOwned)
                                        - (DefenceSupport.fleetAttachmentCount(strike, 1, 1, 0)
                                                + DefenceSupport.stock(active, DefenceSupport.LASER_CANNON)
                                                + editor.existingQueue()))
                        : -1;
            default -> {
                yield -1;
            }
        };
        if (desiredDelta <= 0) {
            return infraHelper.finishManufacturingEditor(active, editor, 0L);
        }
        boolean blockedOnResources = editor.creditsExceededOnLastAdjust()
                || !editor.shortOresOnLastAdjust().isEmpty();
        int targetStaged = Math.min(editor.existingQueue() + desiredDelta, editor.maxQuantity());
        if (!blockedOnResources && editor.stagedQuantity() < targetStaged) {
            return new GameCommand.AdjustManufacturingQuantity(targetStaged - editor.stagedQuantity());
        }
        if (editor.stagedQuantity() > targetStaged && editor.stagedQuantity() > editor.minQuantity()) {
            return new GameCommand.AdjustManufacturingQuantity(
                    Math.max(editor.minQuantity(), targetStaged) - editor.stagedQuantity());
        }
        return editor.stagedQuantity() > 0
                ? new GameCommand.ConfirmManufacturingOrder()
                : new GameCommand.CancelManufacturingOrder();
    }

    private static GameCommand handleGroundCombat(PendingGroundEncounterView encounter) {
        if (encounter.paused()) {
            return new GameCommand.ToggleGroundCombatPause(false);
        }
        for (GroundUnitView unit : encounter.units()) {
            if (unit.side() != BattleSide.ATTACKER || unit.count() <= 0 || unit.mode() == GroundUnitMode.MOVE) {
                continue;
            }
            GroundUnitView target = selectPriorityEnemyGroundUnit(encounter.units());
            if (target != null && (unit.mode() != GroundUnitMode.ATTACK || unit.targetSlot() != target.slotIndex())) {
                return new GameCommand.IssueGroundAttackOrder(unit.slotIndex(), target.slotIndex());
            }
        }
        return new GameCommand.StepGroundCombat(encounter.playerAttack() ? 20 : 10);
    }

    private static GroundUnitView selectPriorityEnemyGroundUnit(List<GroundUnitView> units) {
        GroundUnitView bestMobile = null;
        for (GroundUnitView candidate : units) {
            if (candidate.side() == BattleSide.ATTACKER || candidate.count() <= 0) {
                continue;
            }
            if (bestMobile == null || isHigherPriorityTarget(candidate, bestMobile)) {
                bestMobile = candidate;
            }
        }
        return bestMobile;
    }

    private static boolean isHigherPriorityTarget(GroundUnitView candidate, GroundUnitView current) {
        int candPriority = targetTypePriority(candidate.unitKind());
        int curPriority = targetTypePriority(current.unitKind());
        if (candPriority != curPriority) {
            return candPriority > curPriority;
        }
        if (candidate.count() != current.count()) {
            return candidate.count() > current.count();
        }
        return candidate.slotIndex() < current.slotIndex();
    }

    private static int targetTypePriority(GroundUnitType kind) {
        return switch (kind) {
            case TROOPER -> 1;
            case BATTLE_TANK -> 2;
            case AIRCRAFT -> 3;
            case MISSILE_LAUNCHER -> 4;
        };
    }

    private String nextUnconqueredTarget(CampaignView.Active active) {
        for (String target : conquestOrder) {
            boolean owned = DefenceSupport.body(active, target)
                    .map(BodyEconomyView::ownedByPlayer)
                    .orElse(false);
            if (!owned) {
                return target;
            }
        }
        return null;
    }

    private int conqueredCount(CampaignView.Active active) {
        int count = 0;
        for (String target : conquestOrder) {
            if (DefenceSupport.body(active, target)
                    .map(BodyEconomyView::ownedByPlayer)
                    .orElse(false)) {
                count++;
            }
        }
        return count;
    }

    private boolean isPastFirstConquest(CampaignView.Active active) {
        return conqueredCount(active) > 0;
    }

    private boolean allUnconqueredTargetsInfoReady(CampaignView.Active active) {
        for (String target : conquestOrder) {
            boolean owned = DefenceSupport.body(active, target)
                    .map(BodyEconomyView::ownedByPlayer)
                    .orElse(false);
            if (!owned && PaidIntelligencePolicy.knownBodyInfo(active, target) < MIN_LEAGUE_INFO) {
                return false;
            }
        }
        return true;
    }

    private String nextUncontactedLeagueTarget(CampaignView.Active active) {
        if (conquestOrder.contains("orionis.p3") && needsForeignContact(active, "druedian", "orionis.p3")) {
            return "orionis.p3";
        }
        if (conquestOrder.contains("lyrae.p5") && needsForeignContact(active, "hirachi", "lyrae.p5")) {
            return "lyrae.p5";
        }
        return null;
    }

    private static boolean needsForeignContact(CampaignView.Active active, String factionId, String targetBodyId) {
        boolean alreadyOwned = DefenceSupport.body(active, targetBodyId)
                .map(BodyEconomyView::ownedByPlayer)
                .orElse(false);
        if (alreadyOwned || PaidIntelligencePolicy.knownBodyInfo(active, targetBodyId) >= MIN_LEAGUE_INFO) {
            return false;
        }
        boolean eliminatedInMessages = active.economy().messages().stream()
                .anyMatch(m -> "FACTION_ELIMINATED".equals(m.kind()) && factionId.equals(m.subjectId()));
        boolean eliminatedByView = active.economy().diplomacy().contactedFactions().stream()
                .anyMatch(f -> factionId.equals(f.factionId()) && !f.alive());
        return !eliminatedInMessages && !eliminatedByView && !isFactionContacted(active, factionId);
    }

    private static boolean isFactionContacted(CampaignView.Active active, String factionId) {
        return active.economy().diplomacy().contactedFactions().stream().anyMatch(f -> factionId.equals(f.factionId()));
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

    private static String systemOf(String bodyId) {
        int dot = bodyId.indexOf('.');
        return dot >= 0 ? bodyId.substring(0, dot) : bodyId;
    }

    private static String fighterAppointment(CampaignView.Active active) {
        return active.economy().personnel().appointments().get(StaffRole.FIGHTER);
    }

    private static boolean hasFighterGradeAtLeastTwo(CampaignView.Active active) {
        String fighter = fighterAppointment(active);
        return "kyle-douglas".equals(fighter) || FIGHTER_HIGH.equals(fighter);
    }

    private static boolean hasLocalFlag(CampaignView.Active active, SpaceLocalFlag flag) {
        return active.economy().spaceLocal().hasFlag(flag);
    }

    private static boolean isBusyTransientScreen(NavigationScreen screen, CampaignView.Active active) {
        return screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.ALIEN_TALK
                || screen == NavigationScreen.SPACE_COMBAT
                || screen == NavigationScreen.SPACE_COMBAT_RESULT
                || screen == NavigationScreen.GROUND_ASSIGNMENT
                || screen == NavigationScreen.GROUND_COMBAT
                || screen == NavigationScreen.GROUND_COMBAT_RESULT
                || screen == NavigationScreen.DEFEAT_ENDING
                || active.economy().spaceCombat().pendingEncounter().active()
                || active.economy().groundCombat().pendingAssignment().active()
                || active.economy().groundCombat().pendingEncounter().active();
    }
}
