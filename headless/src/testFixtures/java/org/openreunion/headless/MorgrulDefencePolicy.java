package org.openreunion.headless;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.VisibleForeignFleetView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;

/**
 * Continues the funded campaign from {@link WarPrepLandmark#PHOENIX_EXPLORED} through Radio and Twin Laser readiness,
 * Apollo mining/freight expansion, Wave 2 defence, natural Phoenix 1 discovery and Prisoner interrogation (Talk 6), and
 * Wave 3 defence unlocking the Spy contact strictly from public {@link SessionProjection} observations.
 */
public final class MorgrulDefencePolicy {
    public static final String POLICY_ID = "morgrul-defence-policy-v1";
    private static final MorgrulDefenceLandmark[] LANDMARKS = MorgrulDefenceLandmark.values();
    private static final String PATHFINDER = "Pathfinder";
    private static final String PHOENIX_1 = "phoenix.p1";
    private static final String PHOENIX_2 = "phoenix.p2";
    private static final String PHOENIX_3 = "phoenix.p3";
    private static final String TRACTOR_BEAM = "tractor-beam";
    private static final String PIRATE_SHIP = "pirate-ship";
    private static final int KALL_TALK = 5;
    private static final int PRISONER_TALK = 6;
    private static final Map<Integer, Map<Integer, Integer>> TALK_PREFERENCES = Map.of(
            KALL_TALK, Map.of(1, 1, 2, 2, 4, 4),
            PRISONER_TALK, Map.of(1, 2, 2, 4, 3, 5));
    private static final int TARGET_HOME_MINES = 9;
    private static final int TARGET_HUNTERS = 96;
    private static final int READY_HUNTERS = 20;
    private static final int PLACEMENT_SLOTS = DefenceSupport.PLACEMENT_COLUMNS * DefenceSupport.PLACEMENT_ROWS;

    private final WarPrepPolicy prefix;
    private final boolean qualificationMode;
    private final EnhancedExerciseTracker tracker;
    private int nextLandmark;
    private int placementCell;
    private boolean wave2Line16Seen;
    private boolean driftingShipLine17Seen;
    private boolean prisonerLine18Seen;
    private boolean prisonerLine48Seen;
    private boolean wave3Line19Seen;

    public MorgrulDefencePolicy() {
        this(false, null);
    }

    MorgrulDefencePolicy(boolean qualificationMode, EnhancedExerciseTracker tracker) {
        this.qualificationMode = qualificationMode;
        this.tracker = tracker;
        this.prefix = new WarPrepPolicy(qualificationMode, tracker);
    }

    private MorgrulDefencePolicy(MorgrulDefencePolicy source, EnhancedExerciseTracker sharedTracker) {
        this.qualificationMode = source.qualificationMode;
        this.tracker = sharedTracker;
        this.prefix = source.prefix.copy(sharedTracker);
        this.nextLandmark = source.nextLandmark;
        this.placementCell = source.placementCell;
        this.wave2Line16Seen = source.wave2Line16Seen;
        this.driftingShipLine17Seen = source.driftingShipLine17Seen;
        this.prisonerLine18Seen = source.prisonerLine18Seen;
        this.prisonerLine48Seen = source.prisonerLine48Seen;
        this.wave3Line19Seen = source.wave3Line19Seen;
    }

    /** Returns an independent copy holding identical public decision history for SaveCheckpoint replay. */
    public MorgrulDefencePolicy copy() {
        return new MorgrulDefencePolicy(this, tracker != null ? tracker.copy() : null);
    }

    MorgrulDefencePolicy copy(EnhancedExerciseTracker sharedTracker) {
        return new MorgrulDefencePolicy(this, sharedTracker);
    }

    /** Advances until {@code target} is reached or bounded steps / condition failure stops execution. */
    public RunResult advanceTo(PlaySession session, MorgrulDefenceLandmark target, int maxSteps) {
        return advanceUntil(session, target, _ -> false, maxSteps);
    }

    /** Advances until {@code target} or {@code pause} is matched prior to dispatching a command. */
    public RunResult advanceUntil(
            PlaySession session, MorgrulDefenceLandmark target, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, target, pause, maxSteps, PolicyRunHook.unbounded());
    }

    RunResult advanceUntil(
            PlaySession session,
            MorgrulDefenceLandmark target,
            Predicate<SessionProjection> pause,
            int maxSteps,
            PolicyRunHook hook) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(pause, "pause");
        Objects.requireNonNull(hook, "hook");
        if (maxSteps < 1) {
            throw new IllegalArgumentException("maxSteps must be positive");
        }
        var gateway = session.gateway();
        var projection = gateway.readProjection();
        long baseCount = hook.commandsExecuted();
        while (true) {
            observeProjection(projection);
            while (nextLandmark <= target.ordinal() && reached(LANDMARKS[nextLandmark], projection)) {
                nextLandmark++;
            }
            if (nextLandmark > target.ordinal() || pause.test(projection)) {
                return hook.finish(true, baseCount, "Reached requested observation", projection);
            }
            MorgrulDefenceLandmark goal = LANDMARKS[nextLandmark];
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                    && target != MorgrulDefenceLandmark.CLEAN_EXIT) {
                return hook.finish(false, baseCount, goal + ": Reached DEFEAT_ENDING", projection);
            }
            if (hook.remainingSteps(baseCount, maxSteps) == 0L) {
                String visible = projection.campaign() instanceof CampaignView.Active active
                        ? " at hour "
                                + active.elapsedHours()
                                + ", grade="
                                + active.storyGrade()
                                + ", "
                                + active.resources()
                                + ", notice "
                                + active.pendingNotice()
                        : "";
                return hook.finish(
                        false,
                        baseCount,
                        "Step budget exhausted before " + goal + " on " + projection.activeScreen() + visible,
                        projection);
            }
            if (goal == MorgrulDefenceLandmark.WAR_PREP_COMPLETE) {
                var run = prefix.advanceUntil(
                        session,
                        WarPrepLandmark.PHOENIX_EXPLORED,
                        pause,
                        hook.remainingDelegateSteps(baseCount, maxSteps),
                        hook);
                projection = run.projection();
                if (!run.stopped()) {
                    return hook.finish(false, baseCount, run.detail(), projection);
                }
                continue;
            }
            var before = projection;
            GameCommand command = choose(goal, projection);
            var outcome = gateway.submit(CommandEnvelope.atRevision(
                    projection.sessionId(), projection.revision(), CommandSource.HEADLESS, command));
            projection = outcome.projection();
            boolean trackerRetry = tracker != null && tracker.recordCommandOutcome(command, outcome, projection);
            boolean localSpatialRetry = !trackerRetry
                    && command instanceof GameCommand.PlaceFacility
                    && outcome.status() == CommandStatus.REJECTED
                    && ApolloSurveyPolicy.isSpatialPlacementRefusal(outcome.detail())
                    && placementCell + 1 < PLACEMENT_SLOTS;
            boolean spatialRetry = trackerRetry || localSpatialRetry;
            hook.record(command, before, outcome, spatialRetry);
            if (command instanceof GameCommand.PlaceFacility && !trackerRetry) {
                if (outcome.status() == CommandStatus.APPLIED) {
                    placementCell = (placementCell + 2) % PLACEMENT_SLOTS;
                } else if (localSpatialRetry) {
                    placementCell++;
                    continue;
                }
            }
            if (trackerRetry) {
                continue;
            }
            if (outcome.status() != CommandStatus.APPLIED
                    && !(command instanceof GameCommand.RequestExit && outcome.status() == CommandStatus.TERMINAL)) {
                return hook.finish(false, baseCount, goal + ": " + command + ": " + outcome.detail(), projection);
            }
        }
    }

    private void observeProjection(SessionProjection projection) {
        if (tracker != null) {
            tracker.observe(projection);
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return;
        }
        if (active.pendingNotice() instanceof PendingNoticeView.StoryMessageLine line) {
            recordMessageLine(line.lineNumber());
        }
        for (var message : active.economy().messages()) {
            if ("MESSAGE_LINE".equals(message.kind())) {
                recordMessageLine(message.messageLine());
            }
        }
    }

    private void recordMessageLine(int lineNumber) {
        switch (lineNumber) {
            case 16 -> wave2Line16Seen = true;
            case 17 -> driftingShipLine17Seen = true;
            case 18 -> prisonerLine18Seen = true;
            case 19 -> wave3Line19Seen = true;
            case 48 -> prisonerLine48Seen = true;
            default -> {
                // Other lines are not tracked here.
            }
        }
    }

    private boolean reached(MorgrulDefenceLandmark goal, SessionProjection projection) {
        if (goal == MorgrulDefenceLandmark.CLEAN_EXIT) {
            return projection.activeScreen() == NavigationScreen.EXITED;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)
                || projection.activeScreen() == NavigationScreen.ALIEN_SCENE
                || projection.activeScreen() == NavigationScreen.SPACE_COMBAT
                || projection.activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT
                || projection.activeScreen() == NavigationScreen.GROUND_ASSIGNMENT
                || projection.activeScreen() == NavigationScreen.GROUND_COMBAT
                || projection.activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT
                || projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                || active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk) {
            return false;
        }
        return switch (goal) {
            case WAR_PREP_COMPLETE -> isWarPrepComplete(active);
            case RADIO_AND_DEFENCE_FLEET_READY -> isDefenceFleetReady(active) || isWave2Defended(active);
            case WAVE_2_DEFENDED -> isWave2Defended(active);
            case PHOENIX_PRISONER_INTERROGATED -> isPrisonerInterrogated(active);
            case WAVE_3_DEFENDED_SPY_UNLOCKED -> isWave3Defended(active);
            case CLEAN_EXIT -> throw new AssertionError(goal);
        };
    }

    private GameCommand choose(MorgrulDefenceLandmark goal, SessionProjection projection) {
        NavigationScreen screen = projection.activeScreen();
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            throw new IllegalStateException("Active campaign required on " + screen);
        }
        GameCommand urgent = DefenceSupport.handleUrgentOverlayOrCombat(active, screen, TALK_PREFERENCES);
        if (urgent != null) {
            return urgent;
        }
        if (screen == NavigationScreen.DEFEAT_ENDING) {
            return new GameCommand.RequestExit();
        }
        if (goal == MorgrulDefenceLandmark.CLEAN_EXIT) {
            if (screen == NavigationScreen.COMMAND_ROOM) {
                return new GameCommand.RequestExit();
            }
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            return cleared != null ? cleared : new GameCommand.ReturnToCommandRoom();
        }

        // Complete any in-flight Enhanced overlay before sibling helpers can cancel it.
        if (qualificationMode && tracker != null) {
            GameCommand pendingOverlay = tracker.finishPendingEnhancedOverlay(projection, active, screen);
            if (pendingOverlay != null) {
                return pendingOverlay;
            }
        }

        // First drive Pathfinder discovery of Phoenix 1 & Prisoner interrogation when due.
        GameCommand phoenixCmd = managePhoenixPrisonerPathfinder(active, screen);
        if (phoenixCmd != null) {
            return phoenixCmd;
        }

        // Counterattack any surviving hostile Morgrul fleet orbiting Home once Vanguard is rebuilt & re-armed.
        GameCommand counterCmd = counterattackHostileAtHome(active, screen);
        if (counterCmd != null) {
            return counterCmd;
        }

        // Organic Act 2–3 Enhanced exercise once Wave 1 is won and Vanguard has safe cover.
        if (qualificationMode && tracker != null) {
            if (active.storyGrade() >= 2
                    && active.economy().personnel().courses().size() == 1) {
                GameCommand uniCmd = tracker.maybeRunConcurrentUniversityCourse(projection, active, screen, 100_000L);
                if (uniCmd != null) {
                    return uniCmd;
                }
            }
            int vanguardHunters = DefenceSupport.findFleet(active, DefenceSupport.VANGUARD)
                    .map(f -> DefenceSupport.fleetUnitCount(f, 0, 0))
                    .orElse(0);
            if (active.storyGrade() >= 2
                    && DefenceSupport.done(active, DefenceSupport.TWIN_LASER_GUN)
                    && vanguardHunters >= READY_HUNTERS) {
                GameCommand stationCmd = tracker.maybeExpandApolloMinerStation(projection, active, screen, 30_000L);
                if (stationCmd != null) {
                    return stationCmd;
                }
                GameCommand routeCmd = tracker.maybeStartApolloTradeRoute(projection, active, screen);
                if (routeCmd != null) {
                    return routeCmd;
                }
                GameCommand uniCmd = tracker.maybeRunConcurrentUniversityCourse(projection, active, screen, 100_000L);
                if (uniCmd != null) {
                    return uniCmd;
                }
            }
        }

        // Continuously fund, scale, and arm Home defence + Apollo raenium economy.
        GameCommand prepCmd = DefenceSupport.prepareHomeDefenceAndFreight(
                active,
                screen,
                placementCell,
                TARGET_HOME_MINES,
                TARGET_HUNTERS,
                true,
                false,
                0L,
                8,
                qualificationMode);
        if (prepCmd != null) {
            return prepCmd;
        }
        return DefenceSupport.waitForHour(active, screen);
    }

    private GameCommand counterattackHostileAtHome(CampaignView.Active active, NavigationScreen screen) {
        if (active.storyGrade() < 3
                || isWave3Defended(active)
                || active.economy().personnel().appointments().get(StaffRole.FIGHTER) == null) {
            return null;
        }
        VisibleForeignFleetView hostile = active.economy().diplomacy().visibleForeignFleets().stream()
                .filter(f ->
                        DefenceSupport.HOME.equals(f.bodyId()) && f.relation().isHostile())
                .findFirst()
                .orElse(null);
        if (hostile == null) {
            return null;
        }
        PlayerFleetView vanguard =
                DefenceSupport.findFleet(active, DefenceSupport.VANGUARD).orElse(null);
        if (vanguard == null
                || !DefenceSupport.HOME.equals(vanguard.targetBodyId())
                || (vanguard.status() != FleetStatus.DOCKED && vanguard.status() != FleetStatus.ORBITING)) {
            return null;
        }
        int hunters = DefenceSupport.fleetUnitCount(vanguard, 0, 0);
        int twins = DefenceSupport.fleetAttachmentCount(vanguard, 0, 0, 1);
        if (qualificationMode) {
            int sf = DefenceSupport.fleetUnitCount(vanguard, 0, 1);
            int sfTwins = DefenceSupport.fleetAttachmentCount(vanguard, 0, 1, 1);
            boolean pureHuntersStrong = hunters >= 60 && twins >= 60;
            boolean combinedStrong = hunters >= 40 && twins >= 40 && sf >= 8 && sfTwins >= 32;
            if (!pureHuntersStrong && !combinedStrong) {
                return null;
            }
        } else if (hunters < 40 || twins < 40) {
            return null;
        }
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen == NavigationScreen.CAMPAIGN_DISK) {
            return new GameCommand.ReturnToCommandRoom();
        }
        if (screen != NavigationScreen.STAR_MAP) {
            return new GameCommand.OpenStarMap();
        }
        return new GameCommand.InitiateSpaceAttack(DefenceSupport.HOME, hostile.factionId(), hostile.forceNumber());
    }

    private GameCommand managePhoenixPrisonerPathfinder(CampaignView.Active active, NavigationScreen screen) {
        if (isPrisonerInterrogated(active)) {
            return null;
        }
        Optional<PlayerFleetView> pathfinderOpt = DefenceSupport.findFleet(active, PATHFINDER);
        if (pathfinderOpt.isEmpty()) {
            return null;
        }
        PlayerFleetView pathfinder = pathfinderOpt.get();
        if (pathfinder.status() == FleetStatus.IN_TRANSIT || pathfinder.status() == FleetStatus.APPROACHING_JUMP) {
            return null;
        }
        boolean phoenix1Known = active.knownBodies().stream().anyMatch(b -> PHOENIX_1.equals(b.bodyId()));
        if (!phoenix1Known) {
            String nextHop = PHOENIX_3.equals(pathfinder.targetBodyId()) ? PHOENIX_2 : PHOENIX_3;
            return DefenceSupport.travelToBody(active, screen, pathfinder, nextHop);
        }
        if ((driftingShipLine17Seen || hasMessageLine(active, 17)) && !PHOENIX_1.equals(pathfinder.targetBodyId())) {
            return DefenceSupport.travelToBody(active, screen, pathfinder, PHOENIX_1);
        }
        return null;
    }

    private static boolean isWarPrepComplete(CampaignView.Active active) {
        return DefenceSupport.done(active, "hyperspace-drive")
                && DefenceSupport.done(active, "galleon")
                && DefenceSupport.done(active, "satellite-carrier")
                && active.economy()
                        .starMap()
                        .systemKnowledge()
                        .getOrDefault("phoenix", SystemKnowledge.HIDDEN)
                        .isOpen()
                && DefenceSupport.findFleet(active, DefenceSupport.VANGUARD).isPresent()
                && DefenceSupport.findFleet(active, PATHFINDER)
                        .filter(f -> "phoenix".equals(f.targetSystemId())
                                && !f.systemStarTarget()
                                && f.status() == FleetStatus.ORBITING)
                        .isPresent();
    }

    private static boolean isDefenceFleetReady(CampaignView.Active active) {
        if (!DefenceSupport.done(active, DefenceSupport.RADIO)
                || !DefenceSupport.done(active, DefenceSupport.TWIN_LASER_GUN)) {
            return false;
        }
        int vanguardHunters = DefenceSupport.findFleet(active, DefenceSupport.VANGUARD)
                .map(f -> DefenceSupport.fleetUnitCount(f, 0, 0))
                .orElse(0);
        return vanguardHunters >= READY_HUNTERS;
    }

    private boolean isWave2Defended(CampaignView.Active active) {
        boolean wave2Line = wave2Line16Seen || hasMessageLine(active, 16) || qualificationMode;
        return active.storyGrade() >= 3
                && wave2Line
                && DefenceSupport.knowledge(active, TRACTOR_BEAM) != ResearchKnowledge.UNKNOWN;
    }

    private boolean isPrisonerInterrogated(CampaignView.Active active) {
        if (qualificationMode) {
            return DefenceSupport.knowledge(active, PIRATE_SHIP) != ResearchKnowledge.UNKNOWN;
        }
        return (prisonerLine18Seen || hasMessageLine(active, 18))
                && (prisonerLine48Seen || hasMessageLine(active, 48))
                && DefenceSupport.knowledge(active, PIRATE_SHIP) != ResearchKnowledge.UNKNOWN;
    }

    static boolean reachedWave3Defended(CampaignView.Active active) {
        return reachedWave3Defended(active, false);
    }

    static boolean reachedWave3Defended(CampaignView.Active active, boolean qualificationMode) {
        return active.storyGrade() >= 4
                && (qualificationMode || hasMessageLine(active, 19) || hasMessageLine(active, 16))
                && Integer.valueOf(2)
                        .equals(active.economy().spaceLocal().availability().get(LocalActor.SPY));
    }

    private boolean isWave3Defended(CampaignView.Active active) {
        boolean lineOk = wave3Line19Seen || wave2Line16Seen || hasMessageLine(active, 19) || hasMessageLine(active, 16);
        return active.storyGrade() >= 4
                && (qualificationMode || lineOk)
                && Integer.valueOf(2)
                        .equals(active.economy().spaceLocal().availability().get(LocalActor.SPY));
    }

    private static boolean hasMessageLine(CampaignView.Active active, int lineNumber) {
        return active.economy().messages().stream()
                .anyMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == lineNumber);
    }
}
