package org.openreunion.headless;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchKnowledge;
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
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;

/**
 * Lawful headless player policy composing {@link MorgrulConquestPolicy} from {@code NewGame} through settled Morgrul
 * conquest into voluntary Antares colonisation and Observatory warning, Talk {@code 9} Eran evacuation, Antares
 * supernova survival, Orionis/Lyrae League contact and strikes, Space Local Bartender tip, and Eran Menu {@code 2}
 * rescue job completion.
 */
public final class AntaresAndLeaguePolicy {

    private static final String HOME = DefenceSupport.HOME;
    private static final String AMNESTY = "amnesty";
    private static final String ANTARES = "antares";
    private static final String ANTARES_2 = "antares.p2";
    private static final String ANTARES_3 = "antares.p3";
    private static final String ORIONIS = "orionis";
    private static final String ORIONIS_2 = "orionis.p2";
    private static final String LYRAE = "lyrae";
    private static final String LYRAE_3 = "lyrae.p3";
    private static final String BUILDER_THREE = "william-forbs";
    private static final String PILOT_THREE = "julie-anne-roxford";
    private static final String ENVOY = "Jade Envoy";
    private static final String OBSERVATORY = "observatory";
    private static final String NUCLEAR = "nuclear-generator";
    private static final String HOUSING = "housing";
    private static final String SATELLITE = "satellite";
    private static final String STRIKE = "Strike";
    private static final int PLACEMENT_SLOTS = DefenceSupport.PLACEMENT_COLUMNS * DefenceSupport.PLACEMENT_ROWS;

    private static final Map<Integer, Map<Integer, Integer>> TALK_PREFERENCES = createTalkPreferences();

    private final MorgrulConquestPolicy prefix;
    private final PaidIntelligencePolicy infraHelper;
    private final boolean qualificationMode;
    private final EnhancedExerciseTracker tracker;
    private boolean prefixConquered;
    private boolean warnedSeen;
    private boolean rescuedSeen;
    private boolean lisonianAttackSeen;
    private boolean dealLine44Seen;
    private int placementCell;

    /** Creates a policy starting from New Game with fresh Stage 5 progression state. */
    public AntaresAndLeaguePolicy() {
        this(false, null);
    }

    AntaresAndLeaguePolicy(boolean qualificationMode, EnhancedExerciseTracker tracker) {
        this.qualificationMode = qualificationMode;
        this.tracker = tracker;
        this.prefix = new MorgrulConquestPolicy(qualificationMode, tracker);
        this.infraHelper = new PaidIntelligencePolicy(qualificationMode, tracker);
    }

    private AntaresAndLeaguePolicy(AntaresAndLeaguePolicy source, EnhancedExerciseTracker sharedTracker) {
        this.qualificationMode = source.qualificationMode;
        this.tracker = sharedTracker;
        this.prefix = source.prefix.copy(sharedTracker);
        this.infraHelper = source.infraHelper.copy(sharedTracker);
        this.prefixConquered = source.prefixConquered;
        this.warnedSeen = source.warnedSeen;
        this.rescuedSeen = source.rescuedSeen;
        this.lisonianAttackSeen = source.lisonianAttackSeen;
        this.dealLine44Seen = source.dealLine44Seen;
        this.placementCell = source.placementCell;
    }

    /** Returns an independent copy preserving exact public policy progression state. */
    public AntaresAndLeaguePolicy copy() {
        return new AntaresAndLeaguePolicy(this, tracker != null ? tracker.copy() : null);
    }

    AntaresAndLeaguePolicy copy(EnhancedExerciseTracker sharedTracker) {
        return new AntaresAndLeaguePolicy(this, sharedTracker);
    }

    /**
     * Drives {@code session} using only public projections until {@code goal} is reached or {@code maxSteps} expires.
     */
    public RunResult advanceTo(PlaySession session, AntaresAndLeagueLandmark goal, int maxSteps) {
        return advanceUntil(session, goal, _ -> false, maxSteps);
    }

    /**
     * Drives {@code session} using only public projections until {@code goal} is reached or {@code pause} evaluates
     * true.
     */
    public RunResult advanceUntil(
            PlaySession session, AntaresAndLeagueLandmark goal, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, goal, pause, maxSteps, PolicyRunHook.unbounded());
    }

    RunResult advanceUntil(
            PlaySession session,
            AntaresAndLeagueLandmark goal,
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
        while (true) {
            if (tracker != null) {
                tracker.observe(projection);
            }
            if (reached(goal, projection) || pause.test(projection)) {
                return hook.finish(true, baseCount, "Reached " + goal, projection);
            }
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                    && goal != AntaresAndLeagueLandmark.CLEAN_EXIT) {
                String defeatDiag = projection.campaign() instanceof CampaignView.Active a
                        ? " hours=" + a.elapsedHours()
                                + " lisRel=" + factionRelation(a, "lisonian")
                                + " undRel=" + factionRelation(a, "undorling")
                                + " fleets="
                                + a.economy().fleets().playerFleets().stream()
                                        .map(f -> f.name() + "(" + f.status() + "@" + f.targetBodyId() + ":"
                                                + DefenceSupport.fleetUnitCount(f, 0, 0) + "/"
                                                + DefenceSupport.fleetUnitCount(f, 0, 1) + "/"
                                                + DefenceSupport.fleetUnitCount(f, 0, 2) + "/"
                                                + DefenceSupport.fleetUnitCount(f, 1, 1) + ")")
                                        .toList()
                                + " local="
                                + a.localForces().stream()
                                        .map(lf -> lf.bodyId() + ":" + lf.units())
                                        .toList()
                                + " hostiles="
                                + a.economy().diplomacy().visibleForeignFleets().stream()
                                        .map(vf -> vf.factionId() + "@" + vf.bodyId() + "r" + vf.relation())
                                        .toList()
                        : "";
                return hook.finish(false, baseCount, goal + ": Reached DEFEAT_ENDING" + defeatDiag, projection);
            }
            if (hook.remainingSteps(baseCount, maxSteps) == 0L) {
                String diag = projection.campaign() instanceof CampaignView.Active a
                        ? " screen=" + projection.activeScreen()
                                + " hours=" + a.elapsedHours()
                                + " antaresDestroyed=" + a.economy().starMap().antaresDestroyed()
                                + " lisRel=" + factionRelation(a, "lisonian")
                                + " undRel=" + factionRelation(a, "undorling")
                                + " lisAtk=" + (lisonianAttackSeen || hasLisonianAttack(a))
                                + " f4=" + localFlag(a, SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID)
                                + " f5=" + localFlag(a, SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED)
                                + " eranAv="
                                + a.economy().spaceLocal().availability().get(LocalActor.ERAN)
                                + " undAv="
                                + a.economy().spaceLocal().availability().get(LocalActor.UNDORLING)
                                + " ion=" + DefenceSupport.done(a, "ion-cannon")
                                + " airF=" + isProjectKnowledge(a, "aircraft", ResearchKnowledge.FOR_ANALYSIS)
                                + " airDone=" + DefenceSupport.done(a, "aircraft")
                                + " jobs=" + a.economy().spaceLocal().activeJobs()
                        : "";
                return hook.finish(false, baseCount, "Step budget exhausted before " + goal + diag, projection);
            }
            if (!prefixConquered) {
                RunResult prefixRun = prefix.advanceUntil(
                        session,
                        MorgrulConquestLandmark.MORGRUL_CONQUERED,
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
                prefixConquered = true;
                if (reached(goal, projection)) {
                    return hook.finish(true, baseCount, "Reached " + goal, projection);
                }
            }

            var before = projection;
            GameCommand command = choose(goal, projection);
            CommandOutcome outcome = gateway.submit(CommandEnvelope.atRevision(
                    projection.sessionId(), projection.revision(), CommandSource.HEADLESS, command));
            boolean placementAdvanced = recordPlacementOutcome(command, outcome);
            projection = outcome.projection();
            boolean spatialRetryFlag = command instanceof GameCommand.PlaceFacility
                    && outcome.status() == CommandStatus.REJECTED
                    && ApolloSurveyPolicy.isSpatialPlacementRefusal(outcome.detail());
            boolean infraAdvanced = infraHelper.recordCommandOutcome(command, outcome, projection);
            hook.record(command, before, outcome, spatialRetryFlag && (placementAdvanced || infraAdvanced));
            if (projection.activeScreen() == NavigationScreen.EXITED && goal != AntaresAndLeagueLandmark.CLEAN_EXIT) {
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

    private boolean reached(AntaresAndLeagueLandmark goal, SessionProjection projection) {
        if (goal == AntaresAndLeagueLandmark.CLEAN_EXIT) {
            return projection.activeScreen() == NavigationScreen.EXITED;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)
                || isBusyTransientScreen(projection.activeScreen(), active)) {
            return false;
        }
        observe(active);
        return switch (goal) {
            case MORGRUL_CONQUERED -> prefixConquered && projection.activeScreen() == NavigationScreen.COMMAND_ROOM;
            case ANTARES_EXPLORED_AND_WARNED ->
                projection.activeScreen() == NavigationScreen.COMMAND_ROOM && isAntaresWarned(active);
            case ERAN_RESCUED -> projection.activeScreen() == NavigationScreen.COMMAND_ROOM && isEranRescued(active);
            case ANTARES_DESTROYED ->
                projection.activeScreen() == NavigationScreen.COMMAND_ROOM
                        && active.economy().starMap().antaresDestroyed();
            case LEAGUE_CONTACTED_AND_TIP_PAID ->
                projection.activeScreen() == NavigationScreen.COMMAND_ROOM && isLeagueTipPaid(active);
            case ERAN_DEAL_SETTLED ->
                projection.activeScreen() == NavigationScreen.COMMAND_ROOM && isEranDealSettled(active);
            case CLEAN_EXIT -> false;
        };
    }

    private void observe(CampaignView.Active active) {
        if (hasMessageLine(active, 25) || active.economy().starMap().antaresDestroyed()) {
            warnedSeen = true;
        }
        if ((hasMessageLine(active, 46)
                        && factionRelation(active, "eran") == FactionRelation.ALLIED
                        && Integer.valueOf(2)
                                .equals(active.economy()
                                        .spaceLocal()
                                        .availability()
                                        .get(LocalActor.ERAN)))
                || (factionRelation(active, "eran") == FactionRelation.ALLIED
                        && Integer.valueOf(2)
                                .equals(active.economy()
                                        .spaceLocal()
                                        .availability()
                                        .get(LocalActor.ERAN)))) {
            rescuedSeen = true;
        }
        if (hasLisonianAttack(active) || localFlag(active, SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID)) {
            lisonianAttackSeen = true;
        }
        if (hasMessageLine(active, 44)) {
            dealLine44Seen = true;
        }
    }

    private boolean isAntaresWarned(CampaignView.Active active) {
        return warnedSeen
                || (active.economy().starMap().systemKnowledge().get(ANTARES) == SystemKnowledge.EXPLORED
                        && hasMessageLine(active, 25));
    }

    private boolean isEranRescued(CampaignView.Active active) {
        return (rescuedSeen || hasMessageLine(active, 46))
                && factionRelation(active, "eran") == FactionRelation.ALLIED
                && Integer.valueOf(2)
                        .equals(active.economy().spaceLocal().availability().get(LocalActor.ERAN));
    }

    private boolean isLeagueTipPaid(CampaignView.Active active) {
        return active.economy().starMap().antaresDestroyed()
                && factionRelation(active, "lisonian") == FactionRelation.HOSTILE
                && factionRelation(active, "undorling") == FactionRelation.HOSTILE
                && (lisonianAttackSeen || hasLisonianAttack(active))
                && localFlag(active, SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID);
    }

    private boolean isEranDealSettled(CampaignView.Active active) {
        return (dealLine44Seen || hasMessageLine(active, 44))
                && localFlag(active, SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED)
                && active.economy().spaceLocal().activeJobs().isEmpty()
                && DefenceSupport.done(active, "ion-cannon")
                && isProjectKnowledge(active, "aircraft", ResearchKnowledge.FOR_ANALYSIS)
                && Integer.valueOf(2)
                        .equals(active.economy().spaceLocal().availability().get(LocalActor.UNDORLING))
                && factionRelation(active, "undorling") == FactionRelation.ALLIED;
    }

    private GameCommand choose(AntaresAndLeagueLandmark goal, SessionProjection projection) {
        NavigationScreen screen = projection.activeScreen();
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            throw new IllegalStateException("Active campaign required on " + screen);
        }
        observe(active);
        if (goal == AntaresAndLeagueLandmark.CLEAN_EXIT) {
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
        if (qualificationMode && tracker != null) {
            GameCommand pendingOverlay = tracker.finishPendingEnhancedOverlay(projection, active, screen);
            if (pendingOverlay != null) {
                return pendingOverlay;
            }
        }
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor) {
            return infraHelper.finishManufacturingEditor(active, editor, 0L);
        }
        if (active.economy().personnel().activeQuote() instanceof ActiveCourseQuoteView.Quoted quote) {
            GameCommand quoteCmd = PaidIntelligencePolicy.handleCourseQuote(active, screen, quote, 0L);
            if (quoteCmd != null) {
                return quoteCmd;
            }
        }
        if (active.economy().colonisationEditor().open()) {
            return PaidIntelligencePolicy.handleOpenColonisation(
                    active, active.economy().colonisationEditor());
        }
        if (screen == NavigationScreen.SPACE_LOCAL) {
            GameCommand localCmd = driveSpaceLocalStage(active, goal);
            if (localCmd != null) {
                return localCmd;
            }
            return new GameCommand.ReturnToCommandRoom();
        }

        // Keep Strike anchored at Home for defence once Morgrul falls.
        PlayerFleetView strike = DefenceSupport.findFleet(active, STRIKE).orElse(null);
        if (strike != null && !DefenceSupport.isInTransit(strike) && !HOME.equals(strike.targetBodyId())) {
            GameCommand recall = PaidIntelligencePolicy.travelInterstellarToBody(active, screen, strike, AMNESTY, HOME);
            if (recall != null) {
                return recall;
            }
        }

        if (active.economy().starMap().antaresDestroyed()) {
            if (!isLeagueTipPaid(active)) {
                GameCommand leagueCmd = driveLeagueContactAndTip(active, screen);
                if (leagueCmd != null) {
                    return leagueCmd;
                }
            } else if (!localFlag(active, SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED)) {
                return enterSpaceLocal(active, screen);
            }
        } else if (!isAntaresWarned(active)) {
            GameCommand warnCmd = driveAntaresExplorationAndWarning(active, screen);
            if (warnCmd != null) {
                return warnCmd;
            }
        } else if (!isEranRescued(active)) {
            GameCommand rescueCmd = driveEranRescueArrival(active, screen);
            if (rescueCmd != null) {
                return rescueCmd;
            }
        } else {
            GameCommand evacuateCmd = evacuateCarrierFromAntares(active, screen);
            if (evacuateCmd != null) {
                return evacuateCmd;
            }
        }

        long infraReserve = resolveInfraReserve(projection, active);
        if (qualificationMode
                && tracker != null
                && isAntaresWarned(active)
                && PILOT_THREE.equals(
                        active.economy().personnel().appointments().get(StaffRole.PILOT))) {
            GameCommand uniCmd = tracker.maybeRunConcurrentUniversityCourse(projection, active, screen, 80_000L);
            if (uniCmd != null) {
                return uniCmd;
            }
        }
        GameCommand infra =
                infraHelper.maintainColonyInfrastructureWithoutCarrier(projection, active, screen, infraReserve, 160);
        return infra != null ? infra : DefenceSupport.waitForHour(active, screen);
    }

    private long resolveInfraReserve(SessionProjection projection, CampaignView.Active active) {
        if (!isAntaresWarned(active)) {
            return 180_000L;
        }
        String appointedPilot = active.economy().personnel().appointments().get(StaffRole.PILOT);
        long baseReserve = PILOT_THREE.equals(appointedPilot) ? 20_000L : 125_000L;
        if (qualificationMode
                && tracker != null
                && PILOT_THREE.equals(appointedPilot)
                && tracker.isSavingForConcurrentCourses(projection, active)) {
            return Math.max(baseReserve, 200_000L);
        }
        return baseReserve;
    }

    private GameCommand driveAntaresExplorationAndWarning(CampaignView.Active active, NavigationScreen screen) {
        BodyEconomyView ant3 = DefenceSupport.body(active, ANTARES_3).orElse(null);
        boolean founded = ant3 != null && ant3.founded();
        boolean pending = ant3 != null && ant3.foundingPending();
        if (!founded && !pending) {
            if (PaidIntelligencePolicy.knownBodyInfo(active, ANTARES_3) < 30) {
                return deployNormalSatelliteOnAntares3(active, screen);
            }
            String builder = active.economy().personnel().appointments().get(StaffRole.BUILDER);
            if (!BUILDER_THREE.equals(builder)) {
                if (active.resources().credits() >= 70_000L) {
                    return PaidIntelligencePolicy.hireCandidate(active, screen, BUILDER_THREE);
                }
                return null;
            }
            if (active.resources().credits() >= 100_000L) {
                GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
                return cleared != null ? cleared : new GameCommand.OpenColonisation(ANTARES_3);
            }
            return null;
        }
        if (!founded) {
            return null;
        }
        boolean hasUnplaced = active.economy().facilities().stream()
                .anyMatch(f -> ANTARES_3.equals(f.bodyId()) && (f.column() < 0 || f.row() < 0));
        if (hasUnplaced) {
            return openColonySurface(active, screen, ANTARES_3);
        }
        boolean inBuild = active.economy().facilities().stream()
                .anyMatch(f -> ANTARES_3.equals(f.bodyId()) && f.remainingWork() > 0);
        if (inBuild) {
            return null;
        }
        boolean anyUnpowered = active.economy().facilities().stream()
                .anyMatch(f -> ANTARES_3.equals(f.bodyId()) && f.remainingWork() == 0 && !f.powered());
        long credits = active.resources().credits();
        if (anyUnpowered) {
            if (DefenceSupport.countFacilities(active, ANTARES_3, HOUSING, false) < 2 && credits >= 5_000L) {
                return placeColonyFacility(active, screen, ANTARES_3, HOUSING, placementCell);
            }
            if (credits >= 35_000L) {
                return placeColonyFacility(active, screen, ANTARES_3, NUCLEAR, placementCell);
            }
            return null;
        }
        if (DefenceSupport.countFacilities(active, ANTARES_3, OBSERVATORY, false) == 0 && credits >= 42_000L) {
            return placeColonyFacility(active, screen, ANTARES_3, OBSERVATORY, placementCell);
        }
        return null;
    }

    private GameCommand deployNormalSatelliteOnAntares3(CampaignView.Active active, NavigationScreen screen) {
        if (active.economy()
                .recon()
                .bodySatellites()
                .getOrDefault(ANTARES_3, SatelliteState.NONE)
                .isActive()) {
            return null;
        }
        PlayerFleetView carrier = findCarrier(active);
        if (carrier == null || DefenceSupport.isInTransit(carrier)) {
            return null;
        }
        int carriedSat = DefenceSupport.fleetAttachmentCount(carrier, 0, 0, 0);
        if (carriedSat == 0) {
            if (DefenceSupport.stock(active, SATELLITE) == 0) {
                if (PaidIntelligencePolicy.hasResources(active, 780L, 37, 31, 12, 5, 0, 0)) {
                    return PaidIntelligencePolicy.manufactureItem(active, screen, SATELLITE, 1, 780L);
                }
                return null;
            }
            if (!HOME.equals(carrier.targetBodyId())) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, carrier, AMNESTY, HOME);
            }
            if (carrier.status() != FleetStatus.DOCKED) {
                return toggleLaunchOrDock(active, screen, carrier.id());
            }
            GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, carrier.id());
            return nav != null
                    ? nav
                    : new GameCommand.AdjustGroupAttachment(
                            carrier.id(), FleetEquipmentCategory.SATELLITE_CARRIER, 0, 0, 1);
        }
        if (!ANTARES.equals(carrier.targetSystemId()) || !ANTARES_3.equals(carrier.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, carrier, ANTARES, ANTARES_3);
        }
        return PaidIntelligencePolicy.deployViaStarMap(
                active, screen, ANTARES, ANTARES_3, new GameCommand.DeployCarriedSatellite(ANTARES_3));
    }

    private GameCommand driveEranRescueArrival(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView carrier = findCarrier(active);
        if (carrier == null || DefenceSupport.isInTransit(carrier)) {
            return null;
        }
        if (!ANTARES_2.equals(carrier.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, carrier, ANTARES, ANTARES_2);
        }
        return null;
    }

    private GameCommand evacuateCarrierFromAntares(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView carrier = findCarrier(active);
        if (carrier == null || DefenceSupport.isInTransit(carrier)) {
            return null;
        }
        if (ANTARES.equals(carrier.targetSystemId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, carrier, AMNESTY, HOME);
        }
        return null;
    }

    private GameCommand driveLeagueContactAndTip(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView envoy = DefenceSupport.findFleet(active, ENVOY)
                .or(() -> active.economy().fleets().playerFleets().stream()
                        .filter(f -> f.kind() == FleetKind.TRADE)
                        .findFirst())
                .orElse(null);
        boolean lisonianMet = factionRelation(active, "lisonian") == FactionRelation.HOSTILE;
        boolean undorlingMet = factionRelation(active, "undorling") == FactionRelation.HOSTILE;
        if (!lisonianMet || !undorlingMet) {
            if (!lisonianMet && PaidIntelligencePolicy.countHomeSpaceDefenceHunters(active) < 140) {
                return null;
            }
            if (!PILOT_THREE.equals(active.economy().personnel().appointments().get(StaffRole.PILOT))) {
                if (active.resources().credits() >= 120_000L) {
                    return PaidIntelligencePolicy.hireCandidate(active, screen, PILOT_THREE);
                }
                return null;
            }
            if (envoy == null || DefenceSupport.isInTransit(envoy)) {
                return null;
            }
            if (!lisonianMet) {
                if (!ORIONIS_2.equals(envoy.targetBodyId())) {
                    return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, envoy, ORIONIS, ORIONIS_2);
                }
                return null;
            }
            if (!LYRAE_3.equals(envoy.targetBodyId())) {
                return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, envoy, LYRAE, LYRAE_3);
            }
            return null;
        }
        if (envoy != null && !DefenceSupport.isInTransit(envoy) && !HOME.equals(envoy.targetBodyId())) {
            return PaidIntelligencePolicy.travelInterstellarToBody(active, screen, envoy, AMNESTY, HOME);
        }
        if ((lisonianAttackSeen || hasLisonianAttack(active))
                && !localFlag(active, SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID)
                && active.resources().credits() >= 5_000L) {
            return enterSpaceLocal(active, screen);
        }
        return null;
    }

    private static GameCommand enterSpaceLocal(CampaignView.Active active, NavigationScreen screen) {
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        return cleared != null ? cleared : new GameCommand.OpenSpaceLocal();
    }

    private static GameCommand driveSpaceLocalStage(CampaignView.Active active, AntaresAndLeagueLandmark goal) {
        if (active.economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer) {
            if (offer.replied()) {
                return new GameCommand.AcknowledgeLocalReply();
            }
            if (offer.actor() == LocalActor.BARTENDER) {
                if (offer.questions().contains(12)) {
                    return new GameCommand.ChooseLocalQuestion(12);
                }
                if (offer.questions().contains(13)) {
                    return new GameCommand.ChooseLocalQuestion(13);
                }
                if (offer.questions().contains(11)) {
                    return new GameCommand.ChooseLocalQuestion(11);
                }
                return new GameCommand.CloseLocalDialogue();
            }
            if (offer.actor() == LocalActor.ERAN) {
                for (int q : List.of(2, 3, 4, 6)) {
                    if (offer.questions().contains(q)) {
                        return new GameCommand.ChooseLocalQuestion(q);
                    }
                }
                return new GameCommand.CloseLocalDialogue();
            }
            return new GameCommand.CloseLocalDialogue();
        }
        if (!localFlag(active, SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID)) {
            return new GameCommand.OpenLocalActor(LocalActor.BARTENDER);
        }
        if (!localFlag(active, SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED)
                && goal != AntaresAndLeagueLandmark.LEAGUE_CONTACTED_AND_TIP_PAID
                && Integer.valueOf(2)
                        .equals(active.economy().spaceLocal().availability().get(LocalActor.ERAN))) {
            return new GameCommand.OpenLocalActor(LocalActor.ERAN);
        }
        return new GameCommand.ReturnToCommandRoom();
    }

    private static PlayerFleetView findCarrier(CampaignView.Active active) {
        for (PlayerFleetView fleet : active.economy().fleets().playerFleets()) {
            if (fleet.kind() == FleetKind.CARRIER) {
                return fleet;
            }
        }
        return null;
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

    private static GameCommand openColonySurface(CampaignView.Active active, NavigationScreen screen, String bodyId) {
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (!bodyId.equals(active.economy().selectedBodyId())) {
            return new GameCommand.SelectBody(bodyId);
        }
        return screen == NavigationScreen.COLONY_SURFACE
                ? new GameCommand.ReturnToCommandRoom()
                : new GameCommand.OpenColonySurface();
    }

    private static GameCommand placeColonyFacility(
            CampaignView.Active active, NavigationScreen screen, String bodyId, String facilityType, int cell) {
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (!bodyId.equals(active.economy().selectedBodyId())) {
            return new GameCommand.SelectBody(bodyId);
        }
        if (screen != NavigationScreen.COLONY_SURFACE) {
            return new GameCommand.OpenColonySurface();
        }
        return new GameCommand.PlaceFacility(
                facilityType,
                bodyId,
                cell % DefenceSupport.PLACEMENT_COLUMNS + 1,
                cell / DefenceSupport.PLACEMENT_COLUMNS + 1,
                false);
    }

    private static boolean hasMessageLine(CampaignView.Active active, int lineNumber) {
        return active.economy().messages().stream()
                .anyMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == lineNumber);
    }

    private static boolean hasLisonianAttack(CampaignView.Active active) {
        return active.economy().messages().stream()
                .anyMatch(m -> "FOREIGN_ATTACK".equals(m.kind()) && "lisonian".equals(m.subjectId()));
    }

    private static FactionRelation factionRelation(CampaignView.Active active, String factionId) {
        return active.economy().diplomacy().contactedFactions().stream()
                .filter(f -> factionId.equals(f.factionId()))
                .findFirst()
                .map(f -> f.relation())
                .orElse(FactionRelation.UNCONTACTED);
    }

    private static boolean localFlag(CampaignView.Active active, SpaceLocalFlag flag) {
        return active.economy().spaceLocal().hasFlag(flag);
    }

    private static boolean isProjectKnowledge(
            CampaignView.Active active, String inventionId, ResearchKnowledge knowledge) {
        return active.economy().research().projects().stream()
                .anyMatch(p -> inventionId.equals(p.inventionId()) && p.knowledge() == knowledge);
    }

    private static boolean isBusyTransientScreen(NavigationScreen screen, CampaignView.Active active) {
        return screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.ALIEN_TALK
                || screen == NavigationScreen.SPACE_COMBAT
                || screen == NavigationScreen.SPACE_COMBAT_RESULT
                || screen == NavigationScreen.GROUND_ASSIGNMENT
                || screen == NavigationScreen.GROUND_COMBAT
                || screen == NavigationScreen.GROUND_COMBAT_RESULT
                || active.economy().spaceCombat().pendingEncounter().active()
                || active.economy().groundCombat().pendingAssignment().active()
                || active.economy().groundCombat().pendingEncounter().active();
    }

    private static Map<Integer, Map<Integer, Integer>> createTalkPreferences() {
        var prefs = new LinkedHashMap<Integer, Map<Integer, Integer>>(PaidIntelligencePolicy.TALK_PREFERENCES);
        prefs.put(9, Map.of(1, 1, 2, 2, 3, 3));
        return Map.copyOf(prefs);
    }
}
