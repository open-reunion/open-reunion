package org.openreunion.headless;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;

/**
 * Lawful public-observation player policy composing {@link LeagueResolutionPolicy} from settled Stage 6 through Rigel
 * exploration, guarded Rigel 1 wreck discovery, Mental Radar research, Syonian Talk 10, Sol revelation and exploration,
 * late Cruiser/Plasma Gun/Missile Launcher refit, optional Energy Shield colony construction, separate Earthling
 * contact, and Earth Ground Assault staging readiness.
 */
public final class RigelToEarthPolicy {

    private static final String AMNESTY = "amnesty";
    private static final String HOME = DefenceSupport.HOME;
    private static final String APOLLO = DefenceSupport.APOLLO;
    private static final String PENELOPE = "amnesty.p4.m4";
    private static final String RIGEL = "rigel";
    private static final String RIGEL_1 = "rigel.p1";
    private static final String RIGEL_2 = "rigel.p2";
    private static final String SUN = "sun";
    private static final String EARTH = "sun.p3";

    private static final String STRIKE = "Strike";
    private static final String PATHFINDER = "Pathfinder";
    private static final String ENVOY = "Jade Envoy";
    private static final String HAULER = DefenceSupport.HAULER;

    private static final String SPACE_STATION = "space-station";
    private static final String SATELLITE_CARRIER = "satellite-carrier";
    private static final String SPY_SATELLITE = "spy-satellite";
    private static final String CRUISER = "cruiser";
    private static final String PLASMA_GUN = "plasma-gun";
    private static final String MISSILE_LAUNCHER = "missile-launcher";
    private static final String AIRCRAFT = "aircraft";
    private static final String TWIN_LASER_GUN = DefenceSupport.TWIN_LASER_GUN;
    private static final String MISSILE = "missile";
    private static final String MENTAL_RADAR = "mental-radar";
    private static final String ENERGY_SHIELD = "energy-shield";
    private static final String UNIVERSITY = "university";
    private static final String NUCLEAR = DefenceSupport.NUCLEAR_GENERATOR;

    private static final String KLAATOO = "klaatoo";
    private static final String BUILDER_THREE = "william-forbs";
    private static final String PILOT_THREE = "julie-anne-roxford";
    private static final String FIGHTER_HIGH = "mach";
    private static final String EARTHLING = "earthling";

    private static final long KLAATOO_COST = 250_000L;
    private static final long COURSE_SAFE_CREDITS = 100_000L;
    private static final long ENERGY_SHIELD_COST = 170_000L;
    private static final int TARGET_CRUISERS = 1;
    private static final int TARGET_MISSILE_LAUNCHERS = 2;
    private static final int QUAL_TARGET_MISSILE_LAUNCHERS = 25;
    private static final int QUAL_TARGET_AIRCRAFT = 60;
    private static final int PLACEMENT_SLOTS = DefenceSupport.PLACEMENT_COLUMNS * DefenceSupport.PLACEMENT_ROWS;

    private static final Map<Integer, Map<Integer, Integer>> TALK_PREFERENCES = createTalkPreferences();

    private final boolean buildEnergyShield;
    private final LeagueResolutionPolicy prefix;
    private final PaidIntelligencePolicy infraHelper;
    private final boolean qualificationMode;
    private final EnhancedExerciseTracker tracker;
    private boolean prefixSettled;
    private int placementCell;
    private boolean earthContactLine38Seen;

    /** Creates the default Rigel-to-Earth policy without optional Energy Shield colony construction. */
    public RigelToEarthPolicy() {
        this(false);
    }

    /** Creates a Rigel-to-Earth policy with optional Energy Shield colony construction enabled. */
    public static RigelToEarthPolicy withEnergyShield() {
        return new RigelToEarthPolicy(true);
    }

    /**
     * Creates a configurable Rigel-to-Earth policy using the default Eran-allied League prefix.
     *
     * @param buildEnergyShield whether to construct and power an optional Energy Shield facility on Home once granted
     */
    public RigelToEarthPolicy(boolean buildEnergyShield) {
        this(buildEnergyShield, new LeagueResolutionPolicy());
    }

    /**
     * Creates a configurable Rigel-to-Earth policy delegating League resolution to {@code leaguePrefix}.
     *
     * @param buildEnergyShield whether to construct and power an optional Energy Shield facility on Home once granted
     * @param leaguePrefix pre-configured League resolution prefix policy
     */
    public RigelToEarthPolicy(boolean buildEnergyShield, LeagueResolutionPolicy leaguePrefix) {
        this(buildEnergyShield, leaguePrefix, false, null);
    }

    RigelToEarthPolicy(
            boolean buildEnergyShield,
            LeagueResolutionPolicy leaguePrefix,
            boolean qualificationMode,
            EnhancedExerciseTracker tracker) {
        this.buildEnergyShield = buildEnergyShield;
        this.prefix = Objects.requireNonNull(leaguePrefix, "leaguePrefix");
        this.qualificationMode = qualificationMode;
        this.tracker = tracker;
        this.infraHelper = new PaidIntelligencePolicy(qualificationMode, tracker);
    }

    private RigelToEarthPolicy(RigelToEarthPolicy source, EnhancedExerciseTracker sharedTracker) {
        this.buildEnergyShield = source.buildEnergyShield;
        this.qualificationMode = source.qualificationMode;
        this.tracker = sharedTracker;
        this.prefix = source.prefix.copy(sharedTracker);
        this.infraHelper = source.infraHelper.copy(sharedTracker);
        this.prefixSettled = source.prefixSettled;
        this.placementCell = source.placementCell;
        this.earthContactLine38Seen = source.earthContactLine38Seen;
    }

    /** Returns an independent copy preserving exact public policy progression state. */
    public RigelToEarthPolicy copy() {
        return new RigelToEarthPolicy(this, tracker != null ? tracker.copy() : null);
    }

    RigelToEarthPolicy copy(EnhancedExerciseTracker sharedTracker) {
        return new RigelToEarthPolicy(this, sharedTracker);
    }

    /**
     * Drives {@code session} using only public projections until {@code goal} is reached or {@code maxSteps} expires.
     */
    public RunResult advanceTo(PlaySession session, RigelToEarthLandmark goal, int maxSteps) {
        return advanceUntil(session, goal, _ -> false, maxSteps);
    }

    /**
     * Drives {@code session} using only public projections until {@code goal} is reached or {@code pause} evaluates
     * true.
     */
    public RunResult advanceUntil(
            PlaySession session, RigelToEarthLandmark goal, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, goal, pause, maxSteps, PolicyRunHook.unbounded());
    }

    RunResult advanceUntil(
            PlaySession session,
            RigelToEarthLandmark goal,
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
        var recentCmds = new ArrayDeque<String>();
        while (true) {
            observeProjection(projection);
            if (reached(goal, projection) || pause.test(projection)) {
                return hook.finish(true, baseCount, "Reached " + goal, projection);
            }
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                    && goal != RigelToEarthLandmark.CLEAN_EXIT) {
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
                    RunResult prefixRun = prefix.advanceUntil(
                            session,
                            LeagueResolutionLandmark.LEAGUE_RESOLVED,
                            pause,
                            hook.remainingDelegateSteps(baseCount, maxSteps),
                            hook);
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
            boolean placementAdvanced = recordPlacementOutcome(command, outcome);
            projection = outcome.projection();
            boolean infraAdvanced = infraHelper.recordCommandOutcome(command, outcome, projection);
            boolean spatialRetryFlag = command instanceof GameCommand.PlaceFacility
                    && outcome.status() == CommandStatus.REJECTED
                    && ApolloSurveyPolicy.isSpatialPlacementRefusal(outcome.detail());
            hook.record(command, before, outcome, spatialRetryFlag && (placementAdvanced || infraAdvanced));
            if (projection.activeScreen() == NavigationScreen.EXITED && goal != RigelToEarthLandmark.CLEAN_EXIT) {
                return hook.finish(false, baseCount, goal + ": Campaign exited unexpectedly on " + command, projection);
            }
            if (outcome.status() != CommandStatus.APPLIED
                    && !(command instanceof GameCommand.RequestExit && outcome.status() == CommandStatus.TERMINAL)) {
                if (spatialRetryFlag && (placementAdvanced || infraAdvanced)) {
                    continue;
                }
                return hook.finish(false, baseCount, goal + ": " + command + ": " + outcome.detail(), projection);
            }
        }
    }

    private boolean recordPlacementOutcome(GameCommand command, CommandOutcome outcome) {
        if (command instanceof GameCommand.PlaceFacility) {
            if (outcome.status() == CommandStatus.APPLIED) {
                placementCell = 0;
            } else if (ApolloSurveyPolicy.isSpatialPlacementRefusal(outcome.detail())
                    && placementCell + 1 < PLACEMENT_SLOTS) {
                placementCell++;
                return true;
            }
        }
        return false;
    }

    private static boolean isAlreadyPastPrefix(SessionProjection projection) {
        return projection.campaign() instanceof CampaignView.Active active && isLeagueResolved(active);
    }

    private boolean reached(RigelToEarthLandmark goal, SessionProjection projection) {
        if (goal == RigelToEarthLandmark.CLEAN_EXIT) {
            return projection.activeScreen() == NavigationScreen.EXITED;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return false;
        }
        if (goal == RigelToEarthLandmark.SYONIAN_TALK_READY) {
            return (projection.activeScreen() == NavigationScreen.ALIEN_TALK
                            && active.economy().diplomacy().interaction()
                                    instanceof ActiveInteractionView.AlienTalk talk
                            && talk.talkId() == 10)
                    || isSolRevealed(active);
        }
        if (isBusyTransientScreen(projection.activeScreen(), active)
                || projection.activeScreen() != NavigationScreen.COMMAND_ROOM) {
            return false;
        }
        return switch (goal) {
            case LEAGUE_RESOLVED -> isLeagueResolved(active);
            case RIGEL_EXPLORED -> isRigelExplored(active);
            case WRECK_TRIGGERED -> isRigelExplored(active) && isWreckTriggered(active);
            case RADAR_RESEARCHED -> isRadarResearched(active);
            case SYONIAN_TALK_READY -> false;
            case SOL_REVEALED -> isSolRevealed(active);
            case SOL_EXPLORED -> isSolExplored(active);
            case EARTH_CONTACTED -> isEarthContacted(active);
            case EARTH_ASSAULT_READY -> isEarthAssaultReady(active);
            case CLEAN_EXIT -> false;
        };
    }

    private static boolean isLeagueResolved(CampaignView.Active active) {
        return active.storyGrade() >= 6
                && active.economy().starMap().systemKnowledge().getOrDefault(RIGEL, SystemKnowledge.HIDDEN)
                        != SystemKnowledge.HIDDEN
                && DefenceSupport.done(active, CRUISER);
    }

    private static boolean isRigelExplored(CampaignView.Active active) {
        return active.economy().starMap().systemKnowledge().get(RIGEL) == SystemKnowledge.EXPLORED
                && knownBody(active, RIGEL_1).filter(KnownBodyView::visited).isPresent();
    }

    private static boolean isWreckTriggered(CampaignView.Active active) {
        return DefenceSupport.knowledge(active, PLASMA_GUN) != ResearchKnowledge.UNKNOWN
                && DefenceSupport.knowledge(active, MISSILE_LAUNCHER) != ResearchKnowledge.UNKNOWN;
    }

    private static boolean isRadarResearched(CampaignView.Active active) {
        return isWreckTriggered(active) && DefenceSupport.done(active, MENTAL_RADAR);
    }

    private static boolean isSolRevealed(CampaignView.Active active) {
        return active.economy().starMap().systemKnowledge().getOrDefault(SUN, SystemKnowledge.HIDDEN)
                        != SystemKnowledge.HIDDEN
                && DefenceSupport.done(active, ENERGY_SHIELD)
                && active.economy().spaceLocal().availability().getOrDefault(LocalActor.BOUNTY_HUNTER, 0) >= 1;
    }

    private static boolean isSolExplored(CampaignView.Active active) {
        return isSolRevealed(active)
                && active.economy().starMap().systemKnowledge().get(SUN) == SystemKnowledge.EXPLORED
                && knownBody(active, EARTH).isPresent();
    }

    private void observeProjection(SessionProjection projection) {
        if (tracker != null) {
            tracker.observe(projection);
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return;
        }
        if (active.pendingNotice() instanceof PendingNoticeView.StoryMessageLine line && line.lineNumber() == 38) {
            earthContactLine38Seen = true;
        }
        if (!earthContactLine38Seen && hasMessageLine(active, 38)) {
            earthContactLine38Seen = true;
        }
    }

    private boolean isEarthContacted(CampaignView.Active active) {
        boolean lineOk = earthContactLine38Seen || hasMessageLine(active, 38) || qualificationMode;
        return isSolExplored(active) && factionRelation(active, EARTHLING) == FactionRelation.HOSTILE && lineOk;
    }

    private boolean isEarthAssaultReady(CampaignView.Active active) {
        if (!isEarthContacted(active)
                || PaidIntelligencePolicy.knownBodyInfo(active, EARTH) < 40
                || !DefenceSupport.done(active, PLASMA_GUN)
                || !DefenceSupport.done(active, MISSILE_LAUNCHER)
                || !DefenceSupport.done(active, CRUISER)) {
            return false;
        }
        if (buildEnergyShield && DefenceSupport.countPoweredFinishedFacilities(active, HOME, ENERGY_SHIELD) < 1) {
            return false;
        }
        String fighter = active.economy().personnel().appointments().get(StaffRole.FIGHTER);
        if (!"kyle-douglas".equals(fighter) && !FIGHTER_HIGH.equals(fighter)) {
            return false;
        }
        if (PaidIntelligencePolicy.pilotGrade(active) < 2) {
            return false;
        }
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        return strike != null
                && strike.status() == FleetStatus.ORBITING
                && EARTH.equals(strike.targetBodyId())
                && isStrikeLateKitComplete(active, strike);
    }

    private GameCommand choose(RigelToEarthLandmark goal, SessionProjection projection) {
        NavigationScreen screen = projection.activeScreen();
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            throw new IllegalStateException("Active campaign required on " + screen);
        }
        if (goal == RigelToEarthLandmark.CLEAN_EXIT) {
            if (screen == NavigationScreen.COMMAND_ROOM) {
                return new GameCommand.RequestExit();
            }
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : new GameCommand.ReturnToCommandRoom();
        }
        if (screen == NavigationScreen.DEFEAT_ENDING) {
            return new GameCommand.RequestExit();
        }
        GameCommand urgent = DefenceSupport.handleUrgentOverlayOrCombat(active, screen, TALK_PREFERENCES);
        if (urgent != null) {
            return urgent;
        }
        if (reachedForWaiting(goal, projection)) {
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
        if (screen == NavigationScreen.SPACE_LOCAL) {
            if (active.economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer) {
                return offer.replied() ? new GameCommand.AcknowledgeLocalReply() : new GameCommand.CloseLocalDialogue();
            }
            return new GameCommand.ReturnToCommandRoom();
        }

        GameCommand devCmd = ensureKlaatooTrained(projection, active, screen);
        if (devCmd != null) {
            return devCmd;
        }

        GameCommand researchCmd = manageLateResearch(active, screen);
        if (researchCmd != null) {
            return researchCmd;
        }

        if (qualificationMode && tracker != null) {
            GameCommand uniCmd = tracker.maybeRunConcurrentUniversityCourse(projection, active, screen, 80_000L);
            if (uniCmd != null) {
                return uniCmd;
            }
        }

        if (buildEnergyShield && isSolRevealed(active)) {
            GameCommand shieldCmd = ensureHomeEnergyShield(active, screen);
            if (shieldCmd != null) {
                return shieldCmd;
            }
        }

        GameCommand pathfinderCmd = managePathfinderForSol(active, screen);
        if (pathfinderCmd != null) {
            return pathfinderCmd;
        }

        GameCommand strikeCmd = manageStrikeRigelAndEarthAssault(active, screen);
        if (strikeCmd != null) {
            return strikeCmd;
        }

        GameCommand envoyCmd = manageEnvoyShuttle(active, screen);
        if (envoyCmd != null) {
            return envoyCmd;
        }

        GameCommand haulerCmd = manageApolloHauler(active, screen);
        if (haulerCmd != null) {
            return haulerCmd;
        }

        long reserve = computeCreditReserve(active);
        GameCommand infra =
                infraHelper.maintainColonyInfrastructureWithoutCarrier(projection, active, screen, reserve, 0);
        return infra != null ? infra : DefenceSupport.waitForHour(active, screen);
    }

    private boolean reachedForWaiting(RigelToEarthLandmark goal, SessionProjection projection) {
        return switch (goal) {
            case CLEAN_EXIT, SYONIAN_TALK_READY -> false;
            default -> reached(goal, projection);
        };
    }

    private GameCommand ensureKlaatooTrained(
            SessionProjection projection, CampaignView.Active active, NavigationScreen screen) {
        String dev = active.economy().personnel().appointments().get(StaffRole.DEVELOPER);
        if (!KLAATOO.equals(dev)) {
            if (active.resources().credits() >= KLAATOO_COST) {
                return PaidIntelligencePolicy.hireCandidate(active, screen, KLAATOO);
            }
            return null;
        }
        int desiredCourse = desiredKlaatooCourse(active);
        if (desiredCourse <= 0) {
            return null;
        }
        if (!hasFinishedPoweredFacility(active, HOME, UNIVERSITY)) {
            if (DefenceSupport.countFacilities(active, HOME, UNIVERSITY, false) == 0) {
                if (active.resources().credits() >= 53_000L) {
                    return placeHomeFacility(active, screen, UNIVERSITY);
                }
                return null;
            }
            boolean anyUnpowered = active.economy().facilities().stream()
                    .anyMatch(f -> HOME.equals(f.bodyId()) && f.remainingWork() == 0 && !f.powered());
            if (anyUnpowered
                    && !DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, NUCLEAR, true)
                    && active.resources().credits() >= 35_000L) {
                return placeHomeFacility(active, screen, NUCLEAR);
            }
            return null;
        }
        if (active.economy().research().activeInventionId().isEmpty()
                && !DefenceSupport.isDeveloperOnCourse(active.economy().personnel())
                && !(active.economy().personnel().activeQuote() instanceof ActiveCourseQuoteView.Quoted)
                && active.resources().credits() >= COURSE_SAFE_CREDITS) {
            if (qualificationMode
                    && !EnhancedExerciseTracker.canRequestCourseQuote(
                            projection, active, StaffRole.DEVELOPER, desiredCourse)) {
                return null;
            }
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            if (cleared != null) {
                return cleared;
            }
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.RequestCourseQuote(StaffRole.DEVELOPER, desiredCourse)
                    : new GameCommand.OpenPersonnel();
        }
        return null;
    }

    private GameCommand handleCourseQuote(
            CampaignView.Active active, NavigationScreen screen, ActiveCourseQuoteView.Quoted quote) {
        String dev = active.economy().personnel().appointments().get(StaffRole.DEVELOPER);
        int desiredCourse = KLAATOO.equals(dev) ? desiredKlaatooCourse(active) : 0;
        if (desiredCourse > 0 && quote.role() == StaffRole.DEVELOPER && quote.developerCourse() == desiredCourse) {
            if (active.resources().credits() < quote.price()) {
                return null;
            }
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.ConfirmCourseQuote()
                    : new GameCommand.OpenPersonnel();
        }
        return PaidIntelligencePolicy.handleCourseQuote(active, screen, quote, computeCreditReserve(active));
    }

    private static int desiredKlaatooCourse(CampaignView.Active active) {
        var skills = active.economy().personnel().developerSkills();
        int maths = skills.getOrDefault(ResearchDiscipline.MATHEMATICS, 0);
        int phys = skills.getOrDefault(ResearchDiscipline.PHYSICS, 0);
        int elec = skills.getOrDefault(ResearchDiscipline.ELECTRONICS, 0);
        int ai = skills.getOrDefault(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 0);
        if (maths <= 6) {
            return 1;
        }
        if (elec < 8) {
            return 3;
        }
        if (maths < 8) {
            return 1;
        }
        if (phys < 8) {
            return 2;
        }
        if (ai < 9) {
            return 4;
        }
        return 0;
    }

    private static GameCommand manageLateResearch(CampaignView.Active active, NavigationScreen screen) {
        if (!KLAATOO.equals(active.economy().personnel().appointments().get(StaffRole.DEVELOPER))
                || desiredKlaatooCourse(active) > 0
                || !active.economy().research().activeInventionId().isEmpty()
                || DefenceSupport.isDeveloperOnCourse(active.economy().personnel())) {
            return null;
        }
        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, MENTAL_RADAR))) {
            return DefenceSupport.startResearch(active, screen, MENTAL_RADAR);
        }
        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, PLASMA_GUN))) {
            return DefenceSupport.startResearch(active, screen, PLASMA_GUN);
        }
        if (DefenceSupport.isResearchable(DefenceSupport.knowledge(active, MISSILE_LAUNCHER))) {
            return DefenceSupport.startResearch(active, screen, MISSILE_LAUNCHER);
        }
        return null;
    }

    private GameCommand ensureHomeEnergyShield(CampaignView.Active active, NavigationScreen screen) {
        if (!DefenceSupport.done(active, ENERGY_SHIELD)) {
            return null;
        }
        int totalShields = DefenceSupport.countFacilities(active, HOME, ENERGY_SHIELD, false);
        if (totalShields >= 1) {
            boolean shieldUnpowered = active.economy().facilities().stream()
                    .anyMatch(f -> HOME.equals(f.bodyId())
                            && ENERGY_SHIELD.equals(f.typeId())
                            && f.remainingWork() == 0
                            && !f.powered());
            if (shieldUnpowered
                    && !DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, NUCLEAR, true)
                    && active.resources().credits() >= 35_000L) {
                return placeHomeFacility(active, screen, NUCLEAR);
            }
            return null;
        }
        String builder = active.economy().personnel().appointments().get(StaffRole.BUILDER);
        if (!BUILDER_THREE.equals(builder)) {
            if (active.resources().credits() >= 70_000L) {
                return PaidIntelligencePolicy.hireCandidate(active, screen, BUILDER_THREE);
            }
            return null;
        }
        boolean anyUnpowered = active.economy().facilities().stream()
                .anyMatch(f -> HOME.equals(f.bodyId()) && f.remainingWork() == 0 && !f.powered());
        if (anyUnpowered
                && !DefenceSupport.hasFacilityQueuedOrBuilt(active, HOME, NUCLEAR, true)
                && active.resources().credits() >= 35_000L) {
            return placeHomeFacility(active, screen, NUCLEAR);
        }
        if (active.resources().credits() >= ENERGY_SHIELD_COST) {
            return placeHomeFacility(active, screen, ENERGY_SHIELD);
        }
        return null;
    }

    private GameCommand managePathfinderForSol(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView pathfinder =
                DefenceSupport.findFleet(active, PATHFINDER).orElse(null);
        if (pathfinder == null || DefenceSupport.isInTransit(pathfinder)) {
            return null;
        }
        SatelliteState earthSat = active.economy().recon().bodySatellites().getOrDefault(EARTH, SatelliteState.NONE);
        int earthInfo = PaidIntelligencePolicy.knownBodyInfo(active, EARTH);
        if (earthSat instanceof SatelliteState.Spy || earthInfo >= 40) {
            return null;
        }
        int carriers = DefenceSupport.fleetUnitCount(pathfinder, 0, 0);
        int carriedSpySats = DefenceSupport.fleetAttachmentCount(pathfinder, 0, 0, 1);

        if (!isSolRevealed(active)) {
            if (!isWreckTriggered(active) || carriedSpySats > 0) {
                return null;
            }
            return loadPathfinderSpySatAtHome(active, screen, pathfinder, carriers);
        }

        if (!isSolExplored(active)) {
            if (carriedSpySats == 0) {
                return loadPathfinderSpySatAtHome(active, screen, pathfinder, carriers);
            }
            if (!SUN.equals(pathfinder.targetSystemId())) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, pathfinder, SUN, EARTH);
            }
            return null;
        }

        if (carriedSpySats == 0) {
            return loadPathfinderSpySatAtHome(active, screen, pathfinder, carriers);
        }
        if (!EARTH.equals(pathfinder.targetBodyId()) || pathfinder.status() != FleetStatus.ORBITING) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, pathfinder, SUN, EARTH);
        }
        return PaidIntelligencePolicy.deployViaStarMap(
                active, screen, SUN, EARTH, new GameCommand.DeploySpySatellite(EARTH));
    }

    private static GameCommand loadPathfinderSpySatAtHome(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView pathfinder, int carriers) {
        if (!HOME.equals(pathfinder.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, pathfinder, AMNESTY, HOME);
        }
        if (carriers < 1) {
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
                return PaidIntelligencePolicy.manufactureItem(active, screen, SATELLITE_CARRIER, 1, 1_530L);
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
        if (DefenceSupport.queue(active, SPY_SATELLITE) == 0
                && PaidIntelligencePolicy.hasResources(active, 3_546L, 53, 255, 80, 335, 890, 900)) {
            return PaidIntelligencePolicy.manufactureItem(active, screen, SPY_SATELLITE, 1, 3_546L);
        }
        return null;
    }

    private GameCommand manageStrikeRigelAndEarthAssault(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        if (strike == null || DefenceSupport.isInTransit(strike)) {
            return null;
        }
        if (!PILOT_THREE.equals(active.economy().personnel().appointments().get(StaffRole.PILOT))
                && active.resources().credits() >= 120_000L) {
            return PaidIntelligencePolicy.hireCandidate(active, screen, PILOT_THREE);
        }

        if (!isRigelExplored(active)) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, RIGEL, RIGEL_1);
        }

        if (!isWreckTriggered(active)) {
            if (!RIGEL_1.equals(strike.targetBodyId())) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, RIGEL, RIGEL_1);
            }
            return toggleLaunchOrDock(active, screen, strike.id());
        }

        if (!isSolRevealed(active)) {
            if (knownBody(active, RIGEL_2).isPresent() && !RIGEL_2.equals(strike.targetBodyId())) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, RIGEL, RIGEL_2);
            }
            return null;
        }

        if (!isStrikeLateKitComplete(active, strike)) {
            if (!HOME.equals(strike.targetBodyId())) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, AMNESTY, HOME);
            }
            if (strike.status() != FleetStatus.DOCKED) {
                return toggleLaunchOrDock(active, screen, strike.id());
            }
            GameCommand equipCmd = equipStrikeLateKit(active, screen, strike);
            if (equipCmd != null) {
                return equipCmd;
            }
            return manufactureStrikeLateKit(active, screen, strike);
        }

        if (!isSolExplored(active)) {
            return null;
        }
        SatelliteState earthSat = active.economy().recon().bodySatellites().getOrDefault(EARTH, SatelliteState.NONE);
        boolean earthCappedOrContacted = factionRelation(active, EARTHLING) == FactionRelation.HOSTILE
                || (earthSat instanceof SatelliteState.Spy
                        && PaidIntelligencePolicy.knownBodyInfo(active, EARTH) >= 31);
        if (!earthCappedOrContacted) {
            return null;
        }
        if (buildEnergyShield && DefenceSupport.countPoweredFinishedFacilities(active, HOME, ENERGY_SHIELD) < 1) {
            return null;
        }
        if (!EARTH.equals(strike.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, SUN, EARTH);
        }
        return null;
    }

    private int targetMissileLaunchers() {
        return qualificationMode ? QUAL_TARGET_MISSILE_LAUNCHERS : TARGET_MISSILE_LAUNCHERS;
    }

    private int targetAircraft(CampaignView.Active active) {
        return qualificationMode && DefenceSupport.done(active, AIRCRAFT) ? QUAL_TARGET_AIRCRAFT : 0;
    }

    private boolean isStrikeLateKitComplete(CampaignView.Active active, PlayerFleetView strike) {
        int targetMl = targetMissileLaunchers();
        int targetAir = targetAircraft(active);
        int cruisers = DefenceSupport.fleetUnitCount(strike, 0, 3);
        int cruiserPlasma = DefenceSupport.fleetAttachmentCount(strike, 0, 3, 3);
        int cruiserMissiles = DefenceSupport.fleetAttachmentCount(strike, 0, 3, 2);
        int missileLaunchers = DefenceSupport.fleetUnitCount(strike, 1, 3);
        int mlMissiles = DefenceSupport.fleetAttachmentCount(strike, 1, 3, 2);
        boolean baseComplete = cruisers >= TARGET_CRUISERS
                && cruiserPlasma >= 3 * cruisers
                && cruiserMissiles >= 6 * cruisers
                && missileLaunchers >= targetMl
                && mlMissiles >= 5 * missileLaunchers;
        if (!baseComplete || targetAir == 0) {
            return baseComplete;
        }
        int aircraft = DefenceSupport.fleetUnitCount(strike, 1, 2);
        int aircraftTwins = DefenceSupport.fleetAttachmentCount(strike, 1, 2, 1);
        int aircraftMissiles = DefenceSupport.fleetAttachmentCount(strike, 1, 2, 2);
        return aircraft >= targetAir && aircraftTwins >= 4 * aircraft && aircraftMissiles >= aircraft;
    }

    private GameCommand equipStrikeLateKit(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike) {
        int targetMl = targetMissileLaunchers();
        int targetAir = targetAircraft(active);
        int cruisers = DefenceSupport.fleetUnitCount(strike, 0, 3);
        int cruiserPlasma = DefenceSupport.fleetAttachmentCount(strike, 0, 3, 3);
        int cruiserMissiles = DefenceSupport.fleetAttachmentCount(strike, 0, 3, 2);
        int missileLaunchers = DefenceSupport.fleetUnitCount(strike, 1, 3);
        int mlMissiles = DefenceSupport.fleetAttachmentCount(strike, 1, 3, 2);
        int aircraft = DefenceSupport.fleetUnitCount(strike, 1, 2);
        int aircraftTwins = DefenceSupport.fleetAttachmentCount(strike, 1, 2, 1);
        int aircraftMissiles = DefenceSupport.fleetAttachmentCount(strike, 1, 2, 2);

        boolean needCruiser = cruisers < TARGET_CRUISERS
                && DefenceSupport.done(active, CRUISER)
                && DefenceSupport.stock(active, CRUISER) > 0;
        boolean needPlasma = cruiserPlasma < 3 * cruisers
                && DefenceSupport.done(active, PLASMA_GUN)
                && DefenceSupport.stock(active, PLASMA_GUN) > 0;
        boolean needCruiserMissiles = cruiserMissiles < 6 * cruisers
                && DefenceSupport.done(active, MISSILE)
                && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needMl = missileLaunchers < targetMl
                && DefenceSupport.done(active, MISSILE_LAUNCHER)
                && DefenceSupport.stock(active, MISSILE_LAUNCHER) > 0;
        boolean needMlMissiles = mlMissiles < 5 * missileLaunchers
                && DefenceSupport.done(active, MISSILE)
                && DefenceSupport.stock(active, MISSILE) > 0;
        boolean needAircraft = targetAir > 0 && aircraft < targetAir && DefenceSupport.stock(active, AIRCRAFT) > 0;
        boolean needAircraftTwins = targetAir > 0
                && aircraftTwins < 4 * aircraft
                && DefenceSupport.done(active, TWIN_LASER_GUN)
                && DefenceSupport.stock(active, TWIN_LASER_GUN) > 0;
        boolean needAircraftMissiles = targetAir > 0
                && aircraftMissiles < aircraft
                && DefenceSupport.done(active, MISSILE)
                && DefenceSupport.stock(active, MISSILE) > 0;

        if (!needCruiser
                && !needPlasma
                && !needCruiserMissiles
                && !needMl
                && !needMlMissiles
                && !needAircraft
                && !needAircraftTwins
                && !needAircraftMissiles) {
            return null;
        }
        GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, strike.id());
        if (nav != null) {
            return nav;
        }
        if (needCruiser) {
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 3, 1);
        }
        if (needPlasma) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 3, 3, 1);
        }
        if (needCruiserMissiles) {
            return new GameCommand.AdjustGroupAttachment(strike.id(), FleetEquipmentCategory.SPACE_SHIPS, 3, 2, 1);
        }
        if (needMl) {
            int addMl = qualificationMode
                    ? Math.min(targetMl - missileLaunchers, DefenceSupport.stock(active, MISSILE_LAUNCHER))
                    : 1;
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 3, addMl);
        }
        if (needMlMissiles) {
            int addMissiles = qualificationMode
                    ? Math.min(5 * missileLaunchers - mlMissiles, DefenceSupport.stock(active, MISSILE))
                    : 1;
            return new GameCommand.AdjustGroupAttachment(
                    strike.id(), FleetEquipmentCategory.GROUND_UNITS, 3, 2, addMissiles);
        }
        if (needAircraft) {
            int addAircraft = Math.min(targetAir - aircraft, DefenceSupport.stock(active, AIRCRAFT));
            return new GameCommand.AdjustGroupUnit(strike.id(), FleetEquipmentCategory.GROUND_UNITS, 2, addAircraft);
        }
        if (needAircraftTwins) {
            int addTwins = Math.min(4 * aircraft - aircraftTwins, DefenceSupport.stock(active, TWIN_LASER_GUN));
            return new GameCommand.AdjustGroupAttachment(
                    strike.id(), FleetEquipmentCategory.GROUND_UNITS, 2, 1, addTwins);
        }
        int addAirMissiles = Math.min(aircraft - aircraftMissiles, DefenceSupport.stock(active, MISSILE));
        return new GameCommand.AdjustGroupAttachment(
                strike.id(), FleetEquipmentCategory.GROUND_UNITS, 2, 2, addAirMissiles);
    }

    private GameCommand manufactureStrikeLateKit(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView strike) {
        int targetMl = targetMissileLaunchers();
        int targetAir = targetAircraft(active);
        int missileBatch = qualificationMode ? 24 : 12;
        int cruisersHave = DefenceSupport.fleetUnitCount(strike, 0, 3)
                + DefenceSupport.stock(active, CRUISER)
                + DefenceSupport.queue(active, CRUISER);
        int mlHave = DefenceSupport.fleetUnitCount(strike, 1, 3)
                + DefenceSupport.stock(active, MISSILE_LAUNCHER)
                + DefenceSupport.queue(active, MISSILE_LAUNCHER);
        int airHave = DefenceSupport.fleetUnitCount(strike, 1, 2)
                + DefenceSupport.stock(active, AIRCRAFT)
                + DefenceSupport.queue(active, AIRCRAFT);

        if (cruisersHave < TARGET_CRUISERS) {
            if (DefenceSupport.stock(active, SPACE_STATION) == 0 && DefenceSupport.queue(active, SPACE_STATION) == 0) {
                if (PaidIntelligencePolicy.hasResources(active, 28_500L, 60_000, 48_000, 6_590, 2_585, 2_000, 3_270)) {
                    return PaidIntelligencePolicy.manufactureItem(active, screen, SPACE_STATION, 1, 28_500L);
                }
                return null;
            }
            if (DefenceSupport.stock(active, SPACE_STATION) > 0
                    && DefenceSupport.queue(active, CRUISER) == 0
                    && PaidIntelligencePolicy.hasResources(
                            active, 340_000L, 10_000, 18_675, 12_377, 6_665, 1_200, 2_860)) {
                return PaidIntelligencePolicy.manufactureItem(active, screen, CRUISER, 1, 340_000L);
            }
        }

        int plasmaNeeded = (3 * Math.max(TARGET_CRUISERS, cruisersHave))
                - (DefenceSupport.fleetAttachmentCount(strike, 0, 3, 3)
                        + DefenceSupport.stock(active, PLASMA_GUN)
                        + DefenceSupport.queue(active, PLASMA_GUN));
        if (plasmaNeeded > 0
                && DefenceSupport.done(active, PLASMA_GUN)
                && DefenceSupport.queue(active, PLASMA_GUN) == 0
                && PaidIntelligencePolicy.hasResources(active, 5_000L, 290, 35, 156, 335, 599, 2_300)) {
            return PaidIntelligencePolicy.manufactureItem(active, screen, PLASMA_GUN, plasmaNeeded, 5_000L);
        }

        int mlNeeded = targetMl - mlHave;
        if (mlNeeded > 0
                && DefenceSupport.done(active, MISSILE_LAUNCHER)
                && DefenceSupport.queue(active, MISSILE_LAUNCHER) == 0
                && PaidIntelligencePolicy.hasResources(active, 26_000L, 630, 510, 345, 48, 90, 0)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, MISSILE_LAUNCHER, Math.min(10, mlNeeded), 26_000L);
        }

        if (targetAir > 0) {
            int airNeeded = targetAir - airHave;
            if (airNeeded > 0
                    && DefenceSupport.queue(active, AIRCRAFT) == 0
                    && PaidIntelligencePolicy.hasResources(active, 17_000L, 700, 2_455, 1_455, 500, 200, 200)) {
                return PaidIntelligencePolicy.manufactureItem(
                        active, screen, AIRCRAFT, Math.min(10, airNeeded), 17_000L);
            }
            int twinsNeeded = (4 * Math.max(targetAir, airHave))
                    - (DefenceSupport.fleetAttachmentCount(strike, 1, 2, 1)
                            + DefenceSupport.stock(active, TWIN_LASER_GUN)
                            + DefenceSupport.queue(active, TWIN_LASER_GUN));
            if (twinsNeeded > 0
                    && DefenceSupport.done(active, TWIN_LASER_GUN)
                    && DefenceSupport.queue(active, TWIN_LASER_GUN) == 0
                    && PaidIntelligencePolicy.hasResources(active, 2_650L, 85, 75, 35, 25, 118, 0)) {
                return PaidIntelligencePolicy.manufactureItem(
                        active, screen, TWIN_LASER_GUN, Math.min(24, twinsNeeded), 2_650L);
            }
        }

        int missilesNeeded = (6 * Math.max(TARGET_CRUISERS, cruisersHave)
                        + 5 * Math.max(targetMl, mlHave)
                        + (targetAir > 0 ? Math.max(targetAir, airHave) : 0))
                - (DefenceSupport.fleetAttachmentCount(strike, 0, 3, 2)
                        + DefenceSupport.fleetAttachmentCount(strike, 1, 3, 2)
                        + (targetAir > 0 ? DefenceSupport.fleetAttachmentCount(strike, 1, 2, 2) : 0)
                        + DefenceSupport.stock(active, MISSILE)
                        + DefenceSupport.queue(active, MISSILE));
        if (missilesNeeded > 0
                && DefenceSupport.done(active, MISSILE)
                && DefenceSupport.queue(active, MISSILE) == 0
                && PaidIntelligencePolicy.hasResources(active, 3_000L, 40, 50, 60, 50, 80, 300)) {
            return PaidIntelligencePolicy.manufactureItem(
                    active, screen, MISSILE, Math.min(missileBatch, missilesNeeded), 3_000L);
        }
        return null;
    }

    private GameCommand finishManufacturingEditor(
            CampaignView.Active active, ActiveManufacturingEditorView.Open editor) {
        int targetMl = targetMissileLaunchers();
        int targetAir = targetAircraft(active);
        int missileBatch = qualificationMode ? 24 : 12;
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        PlayerFleetView pathfinder =
                DefenceSupport.findFleet(active, PATHFINDER).orElse(null);
        int carriedSpySats = pathfinder != null ? DefenceSupport.fleetAttachmentCount(pathfinder, 0, 0, 1) : 0;
        int cruisersHave = (strike != null ? DefenceSupport.fleetUnitCount(strike, 0, 3) : 0)
                + DefenceSupport.stock(active, CRUISER)
                + DefenceSupport.queue(active, CRUISER);
        int mlHave = (strike != null ? DefenceSupport.fleetUnitCount(strike, 1, 3) : 0)
                + DefenceSupport.stock(active, MISSILE_LAUNCHER)
                + DefenceSupport.queue(active, MISSILE_LAUNCHER);
        int airHave = (strike != null ? DefenceSupport.fleetUnitCount(strike, 1, 2) : 0)
                + DefenceSupport.stock(active, AIRCRAFT)
                + DefenceSupport.queue(active, AIRCRAFT);

        int desiredDelta = switch (editor.recipeId()) {
            case SPACE_STATION -> 1 - DefenceSupport.stock(active, SPACE_STATION) - editor.existingQueue();
            case SATELLITE_CARRIER ->
                1
                        - (pathfinder != null ? DefenceSupport.fleetUnitCount(pathfinder, 0, 0) : 0)
                        - DefenceSupport.stock(active, SATELLITE_CARRIER)
                        - editor.existingQueue();
            case SPY_SATELLITE ->
                1 - carriedSpySats - DefenceSupport.stock(active, SPY_SATELLITE) - editor.existingQueue();
            case CRUISER -> TARGET_CRUISERS - cruisersHave;
            case PLASMA_GUN ->
                (3 * Math.max(TARGET_CRUISERS, cruisersHave))
                        - ((strike != null ? DefenceSupport.fleetAttachmentCount(strike, 0, 3, 3) : 0)
                                + DefenceSupport.stock(active, PLASMA_GUN)
                                + editor.existingQueue());
            case MISSILE_LAUNCHER -> Math.min(10, targetMl - mlHave);
            case AIRCRAFT -> targetAir > 0 ? Math.min(10, targetAir - airHave) : -1;
            case TWIN_LASER_GUN ->
                targetAir > 0
                        ? Math.min(
                                24,
                                (4 * Math.max(targetAir, airHave))
                                        - ((strike != null ? DefenceSupport.fleetAttachmentCount(strike, 1, 2, 1) : 0)
                                                + DefenceSupport.stock(active, TWIN_LASER_GUN)
                                                + editor.existingQueue()))
                        : -1;
            case MISSILE ->
                Math.min(
                        missileBatch,
                        (6 * Math.max(TARGET_CRUISERS, cruisersHave)
                                        + 5 * Math.max(targetMl, mlHave)
                                        + (targetAir > 0 ? Math.max(targetAir, airHave) : 0))
                                - ((strike != null
                                                ? DefenceSupport.fleetAttachmentCount(strike, 0, 3, 2)
                                                        + DefenceSupport.fleetAttachmentCount(strike, 1, 3, 2)
                                                        + (targetAir > 0
                                                                ? DefenceSupport.fleetAttachmentCount(strike, 1, 2, 2)
                                                                : 0)
                                                : 0)
                                        + DefenceSupport.stock(active, MISSILE)
                                        + editor.existingQueue()));
            default -> -1;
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

    private static GameCommand manageEnvoyShuttle(CampaignView.Active active, NavigationScreen screen) {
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
            boolean needTex = homeOres.texon() < 35_000L
                    && penelope != null
                    && penelope.ores().texon() >= 200;
            if (penelope != null && penelope.founded() && (needRae || needTex)) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, envoy, AMNESTY, PENELOPE);
            }
            return null;
        }
        if (PENELOPE.equals(envoy.targetBodyId())) {
            long freeRoom = Math.max(0L, envoy.cargoCapacityTonnes() - envoy.usedCargoSpaceTonnes());
            if (freeRoom >= 100 && penelope != null) {
                if (homeOres.texon() < 35_000L && penelope.ores().texon() >= 100) {
                    return DefenceSupport.transferHaulerOre(active, screen, envoy, "texon", false);
                }
                if (homeOres.raenium() < 45_000L && penelope.ores().raenium() >= 100) {
                    return DefenceSupport.transferHaulerOre(active, screen, envoy, "raenium", false);
                }
            }
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, envoy, AMNESTY, HOME);
        }
        return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, envoy, AMNESTY, HOME);
    }

    private static GameCommand manageApolloHauler(CampaignView.Active active, NavigationScreen screen) {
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
            if (homeOres.energon() < 35_000L && apollo != null && apollo.ores().energon() >= 250) {
                return DefenceSupport.travelToBody(active, screen, hauler, APOLLO);
            }
            return null;
        }
        if (APOLLO.equals(hauler.targetBodyId())) {
            if (homeOres.energon() >= 35_000L) {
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

    private long computeCreditReserve(CampaignView.Active active) {
        long reserve = 30_000L;
        if (!KLAATOO.equals(active.economy().personnel().appointments().get(StaffRole.DEVELOPER))) {
            reserve = Math.max(reserve, KLAATOO_COST);
        } else if (desiredKlaatooCourse(active) > 0) {
            reserve = Math.max(reserve, COURSE_SAFE_CREDITS);
        }
        if (isSolRevealed(active)) {
            PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
            if (strike != null && !isStrikeLateKitComplete(active, strike)) {
                int cruisersHave = DefenceSupport.fleetUnitCount(strike, 0, 3)
                        + DefenceSupport.stock(active, CRUISER)
                        + DefenceSupport.queue(active, CRUISER);
                if (cruisersHave < TARGET_CRUISERS) {
                    reserve = Math.max(reserve, 340_000L);
                } else {
                    reserve = Math.max(reserve, 60_000L);
                }
            }
            if (buildEnergyShield && DefenceSupport.countFacilities(active, HOME, ENERGY_SHIELD, false) == 0) {
                reserve = Math.max(reserve, ENERGY_SHIELD_COST);
            }
        }
        return reserve;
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

    private static Optional<KnownBodyView> knownBody(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst();
    }

    private static boolean hasFinishedPoweredFacility(CampaignView.Active active, String bodyId, String type) {
        return DefenceSupport.countPoweredFinishedFacilities(active, bodyId, type) > 0;
    }

    private static FactionRelation factionRelation(CampaignView.Active active, String factionId) {
        return active.economy().diplomacy().contactedFactions().stream()
                .filter(f -> factionId.equals(f.factionId()))
                .findFirst()
                .map(f -> f.relation())
                .orElse(FactionRelation.UNCONTACTED);
    }

    private static boolean hasMessageLine(CampaignView.Active active, int lineNumber) {
        return active.economy().messages().stream()
                .anyMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == lineNumber);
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

    private String diagnosticTail(SessionProjection projection) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return "";
        }
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        PlayerFleetView pathfinder =
                DefenceSupport.findFleet(active, PATHFINDER).orElse(null);
        return " screen="
                + projection.activeScreen()
                + " hours="
                + active.elapsedHours()
                + " cr="
                + active.resources().credits()
                + " tex="
                + active.resources().texon()
                + " dev="
                + active.economy().personnel().appointments().get(StaffRole.DEVELOPER)
                + "/"
                + active.economy().personnel().developerSkills()
                + " rigel="
                + active.economy().starMap().systemKnowledge().get(RIGEL)
                + " sun="
                + active.economy().starMap().systemKnowledge().get(SUN)
                + " earthInfo="
                + PaidIntelligencePolicy.knownBodyInfo(active, EARTH)
                + " earthRel="
                + factionRelation(active, EARTHLING)
                + " radar="
                + DefenceSupport.knowledge(active, MENTAL_RADAR)
                + " plasma="
                + DefenceSupport.knowledge(active, PLASMA_GUN)
                + " ml="
                + DefenceSupport.knowledge(active, MISSILE_LAUNCHER)
                + " strike="
                + (strike != null
                        ? strike.status()
                                + "@"
                                + strike.targetBodyId()
                                + "(Cr="
                                + DefenceSupport.fleetUnitCount(strike, 0, 3)
                                + ",Pl="
                                + DefenceSupport.fleetAttachmentCount(strike, 0, 3, 3)
                                + ",ML="
                                + DefenceSupport.fleetUnitCount(strike, 1, 3)
                                + ")"
                        : "none")
                + " pf="
                + (pathfinder != null ? pathfinder.status() + "@" + pathfinder.targetBodyId() : "none");
    }

    private static Map<Integer, Map<Integer, Integer>> createTalkPreferences() {
        var prefs = new LinkedHashMap<Integer, Map<Integer, Integer>>(PaidIntelligencePolicy.TALK_PREFERENCES);
        prefs.put(9, Map.of(1, 1, 2, 2, 3, 3));
        prefs.put(10, Map.of(1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6));
        return Map.copyOf(prefs);
    }
}
