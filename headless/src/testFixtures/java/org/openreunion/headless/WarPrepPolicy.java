package org.openreunion.headless;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.preferences.Improvement;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Drives the outbound war-preparation campaign journey strictly from player-visible {@link SessionProjection}
 * observations: delegates through Jaanosian distress, observes the fall of Jade and Jade dock Radio discovery, waits
 * for Alien Device revelation, trains Developer skills, completes Hyperspace Drive, Galleon, and Satellite Carrier
 * research, establishes an Army group and Carrier expedition, and explores the Phoenix system.
 */
public final class WarPrepPolicy {
    public static final String POLICY_ID = "war-prep-policy-v1";
    private static final WarPrepLandmark[] LANDMARKS = WarPrepLandmark.values();
    private static final String HOME = ApolloSurveyPolicy.HOME_BODY_ID;
    private static final String JADE = "amnesty.p7";
    private static final String ZEUS = "amnesty.p4";
    private static final String PHOENIX = "phoenix";
    private static final String ENVOY = "Jade Envoy";
    private static final String VANGUARD = "Vanguard";
    private static final String PATHFINDER = "Pathfinder";
    private static final String HUNTER = "hunter";
    private static final String LASER_CANNON = "laser-cannon";
    private static final String RADIO = "radio";
    private static final String HYPERSPACE_DRIVE = "hyperspace-drive";
    private static final String GALLEON = "galleon";
    private static final String SATELLITE = "satellite";
    private static final String SATELLITE_CARRIER = "satellite-carrier";
    private static final String UNIVERSITY = "university";
    private static final String DERRICK = "derrick";
    private static final long UNIVERSITY_COST = 53_000L;
    private static final long DERRICK_COST = 7_000L;
    private static final int PLACEMENT_COLUMNS = 42;
    private static final int PLACEMENT_ROWS = 22;
    private static final int KALL_TALK = 5;
    private static final Map<Integer, Map<Integer, Integer>> TALK_PREFERENCES =
            Map.of(KALL_TALK, Map.of(1, 1, 2, 2, 4, 4));
    private static final int WAR_PREP_TARGET_HOME_MINES = 9;
    private static final int WAR_PREP_POST_WAVE1_HOME_MINES = 9;
    private static final int WAR_PREP_TARGET_HUNTERS = 60;

    private final CampaignPlaythroughPolicy prefix;
    private final boolean qualificationMode;
    private final EnhancedExerciseTracker tracker;
    private int nextLandmark;
    private int placementCell;
    private boolean needUniversity;

    public WarPrepPolicy() {
        this(false, null);
    }

    WarPrepPolicy(boolean qualificationMode, EnhancedExerciseTracker tracker) {
        this.qualificationMode = qualificationMode;
        this.tracker = tracker;
        this.prefix = new CampaignPlaythroughPolicy(qualificationMode, tracker);
    }

    private WarPrepPolicy(WarPrepPolicy source, EnhancedExerciseTracker sharedTracker) {
        this.qualificationMode = source.qualificationMode;
        this.tracker = sharedTracker;
        this.prefix = source.prefix.copy(sharedTracker);
        nextLandmark = source.nextLandmark;
        placementCell = source.placementCell;
        needUniversity = source.needUniversity;
    }

    /** Returns an independent policy holding the same retained public history, for continuing from a checkpoint. */
    public WarPrepPolicy copy() {
        return new WarPrepPolicy(this, tracker != null ? tracker.copy() : null);
    }

    WarPrepPolicy copy(EnhancedExerciseTracker sharedTracker) {
        return new WarPrepPolicy(this, sharedTracker);
    }

    /** Advances through the requested landmark or reports the visible condition that prevented reaching it. */
    public RunResult advanceTo(PlaySession session, WarPrepLandmark target, int maxSteps) {
        return advanceUntil(session, target, _ -> false, maxSteps);
    }

    /** Also stops before issuing a command at an intermediate observation matched by the caller. */
    public RunResult advanceUntil(
            PlaySession session, WarPrepLandmark target, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, target, pause, maxSteps, PolicyRunHook.unbounded());
    }

    RunResult advanceUntil(
            PlaySession session,
            WarPrepLandmark target,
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
            if (tracker != null) {
                tracker.observe(projection);
            }
            while (nextLandmark <= target.ordinal() && reached(LANDMARKS[nextLandmark], projection)) {
                nextLandmark++;
            }
            if (nextLandmark > target.ordinal() || pause.test(projection)) {
                return hook.finish(true, baseCount, "Reached requested observation", projection);
            }
            WarPrepLandmark goal = LANDMARKS[nextLandmark];
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING && target != WarPrepLandmark.CLEAN_EXIT) {
                return hook.finish(false, baseCount, goal + ": Reached DEFEAT_ENDING", projection);
            }
            if (hook.remainingSteps(baseCount, maxSteps) == 0L) {
                String visible = projection.campaign() instanceof CampaignView.Active active
                        ? " at hour " + active.elapsedHours() + ", " + active.resources() + ", notice "
                                + active.pendingNotice()
                        : "";
                return hook.finish(
                        false,
                        baseCount,
                        "Step budget exhausted before " + goal + " on " + projection.activeScreen() + visible,
                        projection);
            }
            if (goal == WarPrepLandmark.JAANOSIAN_DISTRESS_ANSWERED) {
                var run = prefix.advanceUntil(
                        session,
                        CampaignLandmark.JAANOSIAN_DISTRESS_ANSWERED,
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
            var command = choose(goal, projection);
            var outcome = gateway.submit(CommandEnvelope.atRevision(
                    projection.sessionId(), projection.revision(), CommandSource.HEADLESS, command));
            projection = outcome.projection();
            boolean trackerRetry = tracker != null && tracker.recordCommandOutcome(command, outcome, projection);
            boolean localSpatialRetry = !trackerRetry
                    && command instanceof GameCommand.PlaceFacility
                    && outcome.status() == CommandStatus.REJECTED
                    && ApolloSurveyPolicy.isSpatialPlacementRefusal(outcome.detail())
                    && placementCell + 1 < PLACEMENT_COLUMNS * PLACEMENT_ROWS;
            boolean spatialRetry = trackerRetry || localSpatialRetry;
            hook.record(command, before, outcome, spatialRetry);
            if (command instanceof GameCommand.PlaceFacility && !trackerRetry) {
                if (outcome.status() == CommandStatus.APPLIED) {
                    placementCell = 0;
                } else if (localSpatialRetry) {
                    placementCell++;
                    continue;
                }
            }
            if (trackerRetry) {
                continue;
            }
            if (!qualificationMode
                    && command instanceof GameCommand.RequestCourseQuote
                    && outcome.status() == CommandStatus.REJECTED
                    && outcome.detail().contains("NO_UNIVERSITY")) {
                needUniversity = true;
                continue;
            }
            if (outcome.status() != CommandStatus.APPLIED
                    && !(command instanceof GameCommand.RequestExit && outcome.status() == CommandStatus.TERMINAL)) {
                return hook.finish(false, baseCount, goal + ": " + command + ": " + outcome.detail(), projection);
            }
        }
    }

    private boolean reached(WarPrepLandmark goal, SessionProjection projection) {
        if (goal == WarPrepLandmark.CLEAN_EXIT) {
            return projection.activeScreen() == NavigationScreen.EXITED;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)
                || projection.activeScreen() == NavigationScreen.ALIEN_SCENE
                || projection.activeScreen() == NavigationScreen.SPACE_COMBAT
                || projection.activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT
                || active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk) {
            return false;
        }
        return switch (goal) {
            case JAANOSIAN_DISTRESS_ANSWERED ->
                done(active, HUNTER)
                        && done(active, LASER_CANNON)
                        && Boolean.TRUE.equals(
                                active.economy().fleets().groupKindPermissions().getFirst());
            case JAANOSIAN_FELL ->
                active.storyGrade() >= 2
                        && active.economy().diplomacy().contactedFactions().stream()
                                .noneMatch(f -> "jaanosian".equals(f.factionId()));
            case JADE_MORGRUL_CONTACTED -> knowledge(active, RADIO) != ResearchKnowledge.UNKNOWN;
            case DEVICE_REVEALED -> active.economy().research().deviceRevealed();
            case GALLEON_AND_CARRIER_READY ->
                done(active, HYPERSPACE_DRIVE)
                        && done(active, GALLEON)
                        && done(active, SATELLITE_CARRIER)
                        && findFleet(active, VANGUARD).isPresent()
                        && findFleet(active, PATHFINDER)
                                .filter(PlayerFleetView::hasFlightCapableShip)
                                .isPresent();
            case PHOENIX_EXPLORED ->
                active.economy()
                                .starMap()
                                .systemKnowledge()
                                .getOrDefault(PHOENIX, SystemKnowledge.HIDDEN)
                                .isOpen()
                        && findFleet(active, PATHFINDER)
                                .filter(f -> PHOENIX.equals(f.targetSystemId())
                                        && !f.systemStarTarget()
                                        && f.status() == FleetStatus.ORBITING)
                                .isPresent();
            case CLEAN_EXIT -> throw new AssertionError(goal);
        };
    }

    private GameCommand choose(WarPrepLandmark goal, SessionProjection projection) {
        var screen = projection.activeScreen();
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            throw new IllegalStateException("Active campaign required on " + screen);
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
            if (active.storyGrade() >= 2
                    && (goal == WarPrepLandmark.GALLEON_AND_CARRIER_READY
                            || goal == WarPrepLandmark.PHOENIX_EXPLORED)) {
                GameCommand uniCmd = tracker.maybeRunConcurrentUniversityCourse(projection, active, screen, 120_000L);
                if (uniCmd != null) {
                    return uniCmd;
                }
            }
        }
        return switch (goal) {
            case JAANOSIAN_FELL, DEVICE_REVEALED -> {
                long reserve = 5_000L;
                if (goal == WarPrepLandmark.DEVICE_REVEALED) {
                    int equippedHunters = DefenceSupport.findFleet(active, DefenceSupport.VANGUARD)
                            .map(f -> DefenceSupport.fleetUnitCount(f, 0, 0))
                            .orElse(0);
                    if (qualificationMode) {
                        reserve = equippedHunters < 20 ? 0L : 5_000L;
                    } else {
                        reserve = 65_000L;
                    }
                }
                GameCommand prep = DefenceSupport.prepareHomeDefenceAndFreight(
                        active,
                        screen,
                        placementCell,
                        WAR_PREP_TARGET_HOME_MINES,
                        WAR_PREP_TARGET_HUNTERS,
                        true,
                        false,
                        reserve,
                        4,
                        qualificationMode);
                yield prep != null ? prep : waitForHour(active, screen);
            }
            case JADE_MORGRUL_CONTACTED -> dockJadeForRadioOrPrepare(active, screen);
            case GALLEON_AND_CARRIER_READY -> prepareOutboundAndMilitary(projection, active, screen);
            case PHOENIX_EXPLORED -> explorePhoenixOrPrepare(active, screen);
            case CLEAN_EXIT -> exitFrom(active, screen);
            case JAANOSIAN_DISTRESS_ANSWERED -> throw new AssertionError(goal);
        };
    }

    private GameCommand dockJadeForRadioOrPrepare(CampaignView.Active active, NavigationScreen screen) {
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        Optional<PlayerFleetView> envoyOpt = findFleet(active, ENVOY);
        if (envoyOpt.isEmpty()) {
            return prepareHomeOrWait(active, screen, 5_000L);
        }
        PlayerFleetView envoy = envoyOpt.get();
        if (envoy.status() == FleetStatus.IN_TRANSIT || envoy.status() == FleetStatus.APPROACHING_JUMP) {
            GameCommand prep = DefenceSupport.prepareHomeDefenceAndFreight(
                    active,
                    screen,
                    placementCell,
                    targetHomeMines(active),
                    WAR_PREP_TARGET_HUNTERS,
                    true,
                    false,
                    5_000L,
                    4,
                    qualificationMode);
            return prep != null ? prep : waitForHour(active, screen);
        }
        return dockJadeForRadio(active, screen);
    }

    private GameCommand explorePhoenixOrPrepare(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView pathfinder = findFleet(active, PATHFINDER).orElseThrow();
        if (PHOENIX.equals(pathfinder.targetSystemId())
                || knowledge(active, DefenceSupport.TWIN_LASER_GUN) == ResearchKnowledge.UNKNOWN) {
            return prepareHomeOrWait(active, screen, 5_000L);
        }
        return explorePhoenix(active, screen);
    }

    private GameCommand dockJadeForRadio(CampaignView.Active active, NavigationScreen screen) {
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        Optional<PlayerFleetView> envoyOpt = findFleet(active, ENVOY);
        if (envoyOpt.isEmpty()) {
            return prepareHomeOrWait(active, screen, 5_000L);
        }
        PlayerFleetView envoy = envoyOpt.get();
        if (envoy.status() == FleetStatus.IN_TRANSIT || envoy.status() == FleetStatus.APPROACHING_JUMP) {
            return waitForHour(active, screen);
        }
        if (JADE.equals(envoy.targetBodyId())) {
            if (screen != NavigationScreen.FLEET_CONTROL) {
                return new GameCommand.OpenFleetControl();
            }
            if (active.economy().fleets().activeListMode() != FleetListMode.MOBILE) {
                return new GameCommand.SelectFleetListMode(FleetListMode.MOBILE);
            }
            if (!envoy.id().equals(active.economy().fleets().selectedMobileFleetId())) {
                return new GameCommand.SelectFleetGroup(envoy.id());
            }
            return new GameCommand.ToggleFleetLaunchOrDock(envoy.id());
        }
        if (screen == NavigationScreen.DESTINATION_PICKER) {
            return new GameCommand.OrderFleetMove(envoy.id(), JADE);
        }
        if (screen != NavigationScreen.FLEET_CONTROL) {
            return new GameCommand.OpenFleetControl();
        }
        if (active.economy().fleets().activeListMode() != FleetListMode.MOBILE) {
            return new GameCommand.SelectFleetListMode(FleetListMode.MOBILE);
        }
        if (!envoy.id().equals(active.economy().fleets().selectedMobileFleetId())) {
            return new GameCommand.SelectFleetGroup(envoy.id());
        }
        return envoy.status() == FleetStatus.DOCKED
                ? new GameCommand.ToggleFleetLaunchOrDock(envoy.id())
                : new GameCommand.OpenDestinationPicker();
    }

    private GameCommand prepareOutboundAndMilitary(
            SessionProjection projection, CampaignView.Active active, NavigationScreen screen) {
        var skills = active.economy().personnel().developerSkills();
        int maths = skills.getOrDefault(ResearchDiscipline.MATHEMATICS, 0);
        int phys = skills.getOrDefault(ResearchDiscipline.PHYSICS, 0);
        int elec = skills.getOrDefault(ResearchDiscipline.ELECTRONICS, 0);
        String activeInvention = active.economy().research().activeInventionId();
        boolean devIdle = !DefenceSupport.isDeveloperOnCourse(active.economy().personnel());
        if (devIdle) {
            if (activeInvention.isEmpty()) {
                if (DefenceSupport.isResearchable(knowledge(active, DefenceSupport.MINER_DROID))) {
                    return DefenceSupport.startResearch(active, screen, DefenceSupport.MINER_DROID);
                }
                if (DefenceSupport.isResearchable(knowledge(active, DefenceSupport.MINER_STATION))) {
                    return DefenceSupport.startResearch(active, screen, DefenceSupport.MINER_STATION);
                }
                if (maths >= 2
                        && phys >= 3
                        && elec >= 2
                        && knowledge(active, DefenceSupport.TWIN_LASER_GUN) == ResearchKnowledge.AVAILABLE) {
                    return DefenceSupport.startResearch(active, screen, DefenceSupport.TWIN_LASER_GUN);
                }
            } else if (DefenceSupport.MINER_DROID.equals(activeInvention)
                    || DefenceSupport.MINER_STATION.equals(activeInvention)
                    || DefenceSupport.TWIN_LASER_GUN.equals(activeInvention)) {
                return prepareHomeOrWait(active, screen, 5_000L);
            }
        }
        if (maths < 5 || phys < 5 || elec < 4) {
            return trainDeveloperForOutbound(projection, active, screen, maths);
        }
        if (!done(active, HYPERSPACE_DRIVE)) {
            return research(active, screen, HYPERSPACE_DRIVE, 5_000L);
        }
        if (!done(active, SATELLITE_CARRIER)) {
            if (knowledge(active, SATELLITE_CARRIER) == ResearchKnowledge.UNKNOWN) {
                return triggerOffHomeSatelliteTheft(active, screen);
            }
            return research(active, screen, SATELLITE_CARRIER, 5_000L);
        }
        ResearchKnowledge galleonKnowledge = knowledge(active, GALLEON);
        if (galleonKnowledge != ResearchKnowledge.UNKNOWN && galleonKnowledge != ResearchKnowledge.DONE) {
            return research(active, screen, GALLEON, 5_000L);
        }
        ResearchKnowledge controlCentreKnowledge = knowledge(active, DefenceSupport.CONTROL_CENTRE);
        if (controlCentreKnowledge != ResearchKnowledge.UNKNOWN && controlCentreKnowledge != ResearchKnowledge.DONE) {
            return research(active, screen, DefenceSupport.CONTROL_CENTRE, 5_000L);
        }
        boolean needPathfinderHull = findFleet(active, PATHFINDER)
                .filter(PlayerFleetView::hasFlightCapableShip)
                .isEmpty();
        if (needPathfinderHull && stock(active, SATELLITE_CARRIER) == 0) {
            return manufacture(active, screen, SATELLITE_CARRIER, 5_000L);
        }
        if (findFleet(active, VANGUARD).isEmpty()) {
            return createFleetGroup(active, screen, "army", VANGUARD);
        }
        if (needPathfinderHull) {
            Optional<PlayerFleetView> pathfinder = findFleet(active, PATHFINDER);
            if (pathfinder.isEmpty()) {
                return createFleetGroup(active, screen, "carrier", PATHFINDER);
            }
            GameCommand cleared = clearEditorOrPickerOverlays(active, screen);
            if (cleared != null) {
                return cleared;
            }
            String pathfinderId = pathfinder.get().id();
            if (screen != NavigationScreen.GROUP_COMPOSITION
                    && screen != NavigationScreen.FLEET_CONTROL
                    && screen != NavigationScreen.SHIP_INFO) {
                return new GameCommand.OpenFleetControl();
            }
            if (active.economy().fleets().activeListMode() != FleetListMode.MOBILE) {
                return new GameCommand.SelectFleetListMode(FleetListMode.MOBILE);
            }
            if (!pathfinderId.equals(active.economy().fleets().selectedMobileFleetId())) {
                return new GameCommand.SelectFleetGroup(pathfinderId);
            }
            if (screen != NavigationScreen.GROUP_COMPOSITION) {
                return new GameCommand.OpenGroupComposition(false);
            }
            return new GameCommand.AdjustGroupUnit(pathfinderId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1);
        }
        return prepareHomeOrWait(active, screen, 5_000L);
    }

    private GameCommand trainDeveloperForOutbound(
            SessionProjection projection, CampaignView.Active active, NavigationScreen screen, int maths) {
        var personnel = active.economy().personnel();
        if (qualificationMode
                && projection.improvementSelections().isEnabled(Improvement.UNIVERSITY_COURSES)
                && EnhancedExerciseTracker.countFinishedPoweredUniversities(active) == 0) {
            needUniversity = true;
        }
        long reserve = needUniversity && !hasFacility(active, UNIVERSITY) ? 65_000L : 15_000L;
        if (DefenceSupport.isDeveloperOnCourse(personnel)) {
            return prepareHomeOrWait(active, screen, reserve);
        }
        if (needUniversity && !hasFinishedPoweredFacility(active, UNIVERSITY)) {
            if (!hasFacility(active, UNIVERSITY)) {
                int vanguardHunters = DefenceSupport.findFleet(active, DefenceSupport.VANGUARD)
                        .map(f -> DefenceSupport.fleetUnitCount(f, 0, 0))
                        .orElse(0);
                if (!done(active, DefenceSupport.TWIN_LASER_GUN) || vanguardHunters < 30) {
                    return prepareHomeOrWait(active, screen, 5_000L);
                }
                if (active.resources().credits() < UNIVERSITY_COST) {
                    return prepareHomeOrWait(active, screen, UNIVERSITY_COST);
                }
                return buildHomeFacility(active, screen, UNIVERSITY, UNIVERSITY_COST);
            }
            return prepareHomeOrWait(active, screen, reserve);
        }
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        int desiredCourse = maths < 5 ? 1 : 2;
        if (personnel.activeQuote() instanceof ActiveCourseQuoteView.Quoted quote) {
            if (quote.role() != StaffRole.DEVELOPER || quote.developerCourse() != desiredCourse) {
                return screen == NavigationScreen.PERSONNEL
                        ? new GameCommand.CancelCourseQuote()
                        : new GameCommand.OpenPersonnel();
            }
            if (active.resources().credits() < quote.price()) {
                return waitForHour(active, screen);
            }
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.ConfirmCourseQuote()
                    : new GameCommand.OpenPersonnel();
        }
        if (qualificationMode
                && !EnhancedExerciseTracker.canRequestCourseQuote(
                        projection, active, StaffRole.DEVELOPER, desiredCourse)) {
            return prepareHomeOrWait(active, screen, reserve);
        }
        return screen == NavigationScreen.PERSONNEL
                ? new GameCommand.RequestCourseQuote(StaffRole.DEVELOPER, desiredCourse)
                : new GameCommand.OpenPersonnel();
    }

    private GameCommand triggerOffHomeSatelliteTheft(CampaignView.Active active, NavigationScreen screen) {
        if (active.economy().recon().satelliteTheftDone()
                || !(active.economy().recon().bodySatellites().getOrDefault(ZEUS, SatelliteState.NONE)
                        instanceof SatelliteState.None)) {
            return prepareHomeOrWait(active, screen, 5_000L);
        }
        if (stock(active, SATELLITE) > 0) {
            GameCommand cleared = clearBlockingOverlay(active, screen);
            if (cleared != null) {
                return cleared;
            }
            return screen == NavigationScreen.STAR_MAP
                    ? new GameCommand.DeployStockSatellite(ZEUS)
                    : new GameCommand.OpenStarMap();
        }
        if (active.resources().detoxin() < 37 && !hasFacility(active, DERRICK)) {
            return buildHomeFacility(active, screen, DERRICK, DERRICK_COST);
        }
        return manufacture(active, screen, SATELLITE, 5_000L);
    }

    private static GameCommand createFleetGroup(
            CampaignView.Active active, NavigationScreen screen, String targetKind, String targetName) {
        if (active.economy().fleets().newFleetEditor() instanceof NewFleetEditorView.Open editor) {
            if (!targetKind.equals(editor.kind().key())) {
                return new GameCommand.CycleNewFleetEditorKind();
            }
            if (!targetName.equals(editor.name())) {
                return new GameCommand.SetNewFleetEditorName(targetName);
            }
            return new GameCommand.CommitNewFleetGroup();
        }
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        return screen == NavigationScreen.SHIP_INFO
                ? new GameCommand.OpenNewFleetEditor()
                : new GameCommand.OpenShipInfo();
    }

    private static GameCommand explorePhoenix(CampaignView.Active active, NavigationScreen screen) {
        PlayerFleetView pathfinder = findFleet(active, PATHFINDER).orElseThrow();
        if (PHOENIX.equals(pathfinder.targetSystemId())) {
            return waitForHour(active, screen);
        }
        if (screen == NavigationScreen.DESTINATION_PICKER) {
            if (active.economy().fleets().destinationPicker() instanceof DestinationPickerView.Open picker
                    && !pathfinder.id().equals(picker.fleetId())) {
                return new GameCommand.CancelDestinationPicker();
            }
            return new GameCommand.OrderFleetInterstellarMove(pathfinder.id(), PHOENIX);
        }
        GameCommand cleared = clearEditorOrPickerOverlays(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen != NavigationScreen.FLEET_CONTROL) {
            return new GameCommand.OpenFleetControl();
        }
        if (active.economy().fleets().activeListMode() != FleetListMode.MOBILE) {
            return new GameCommand.SelectFleetListMode(FleetListMode.MOBILE);
        }
        if (!pathfinder.id().equals(active.economy().fleets().selectedMobileFleetId())) {
            return new GameCommand.SelectFleetGroup(pathfinder.id());
        }
        if (pathfinder.status() == FleetStatus.DOCKED) {
            return new GameCommand.ToggleFleetLaunchOrDock(pathfinder.id());
        }
        return new GameCommand.OpenDestinationPicker();
    }

    private GameCommand buildHomeFacility(
            CampaignView.Active active, NavigationScreen screen, String type, long price) {
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (active.resources().credits() < price) {
            return waitForHour(active, screen);
        }
        if (!HOME.equals(active.economy().selectedBodyId())) {
            return new GameCommand.SelectBody(HOME);
        }
        if (screen != NavigationScreen.COLONY_SURFACE) {
            return new GameCommand.OpenColonySurface();
        }
        return new GameCommand.PlaceFacility(
                type, HOME, placementCell % PLACEMENT_COLUMNS + 1, placementCell / PLACEMENT_COLUMNS + 1, false);
    }

    private GameCommand prepareHomeOrWait(CampaignView.Active active, NavigationScreen screen, long reserveCredits) {
        GameCommand prep = DefenceSupport.prepareHomeDefenceAndFreight(
                active,
                screen,
                placementCell,
                targetHomeMines(active),
                WAR_PREP_TARGET_HUNTERS,
                true,
                false,
                reserveCredits,
                4,
                qualificationMode);
        return prep != null ? prep : waitForHour(active, screen);
    }

    private static int targetHomeMines(CampaignView.Active active) {
        return knowledge(active, DefenceSupport.TWIN_LASER_GUN) == ResearchKnowledge.UNKNOWN
                ? WAR_PREP_TARGET_HOME_MINES
                : WAR_PREP_POST_WAVE1_HOME_MINES;
    }

    private GameCommand research(
            CampaignView.Active active, NavigationScreen screen, String inventionId, long reserveCredits) {
        if (knowledge(active, inventionId) == ResearchKnowledge.UNKNOWN
                || inventionId.equals(active.economy().research().activeInventionId())) {
            return prepareHomeOrWait(active, screen, reserveCredits);
        }
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        return screen == NavigationScreen.RESEARCH
                ? new GameCommand.ToggleResearch(inventionId)
                : new GameCommand.OpenResearch();
    }

    private GameCommand manufacture(
            CampaignView.Active active, NavigationScreen screen, String recipe, long reserveCredits) {
        var resources = active.resources();
        boolean hasOres = switch (recipe) {
            case SATELLITE ->
                resources.detoxin() >= 37
                        && resources.energon() >= 31
                        && resources.kremir() >= 12
                        && resources.lepitium() >= 5;
            case SATELLITE_CARRIER ->
                resources.detoxin() >= 55
                        && resources.energon() >= 105
                        && resources.kremir() >= 27
                        && resources.lepitium() >= 18;
            default -> throw new IllegalArgumentException("Unsupported war-prep recipe: " + recipe);
        };
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor
                && recipe.equals(editor.recipeId())) {
            return editor.stagedQuantity() == 0
                    ? new GameCommand.AdjustManufacturingQuantity(1)
                    : new GameCommand.ConfirmManufacturingOrder();
        }
        var entry = active.economy().manufacturing().entries().stream()
                .filter(candidate -> recipe.equals(candidate.recipeId()))
                .findFirst()
                .orElseThrow();
        if (resources.credits() < entry.unitPrice()) {
            return waitForHour(active, screen);
        }
        if (!hasOres || entry.queue() > 0) {
            return prepareHomeOrWait(active, screen, Math.max(reserveCredits, entry.unitPrice()));
        }
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        return screen == NavigationScreen.INFO_BUY
                ? new GameCommand.OpenManufacturingEditor(recipe)
                : new GameCommand.OpenInfoBuy();
    }

    private static GameCommand exitFrom(CampaignView.Active active, NavigationScreen screen) {
        if (screen == NavigationScreen.COMMAND_ROOM) {
            return new GameCommand.RequestExit();
        }
        GameCommand cleared = clearBlockingOverlay(active, screen);
        return cleared != null ? cleared : new GameCommand.ReturnToCommandRoom();
    }

    private static GameCommand waitForHour(CampaignView.Active active, NavigationScreen screen) {
        GameCommand cleared = clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen != NavigationScreen.COMMAND_ROOM) {
            return new GameCommand.ReturnToCommandRoom();
        }
        if (active.opportunityCounter() < 100 && !active.owedHourPending()) {
            return new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED);
        }
        return new GameCommand.AdvanceOpportunity(Phase.WAITING);
    }

    private static GameCommand clearBlockingOverlay(CampaignView.Active active, NavigationScreen screen) {
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open) {
            return new GameCommand.CancelManufacturingOrder();
        }
        return clearEditorOrPickerOverlays(active, screen);
    }

    private static GameCommand clearEditorOrPickerOverlays(CampaignView.Active active, NavigationScreen screen) {
        if (screen == NavigationScreen.DESTINATION_PICKER) {
            return new GameCommand.CancelDestinationPicker();
        }
        if (screen == NavigationScreen.NEW_FLEET_GROUP
                || active.economy().fleets().newFleetEditor() instanceof NewFleetEditorView.Open) {
            return new GameCommand.CancelNewFleetEditor();
        }
        if (screen == NavigationScreen.COLONISATION) {
            return new GameCommand.CancelColonisation();
        }
        return null;
    }

    private static Optional<PlayerFleetView> findFleet(CampaignView.Active active, String name) {
        return active.economy().fleets().playerFleets().stream()
                .filter(fleet -> name.equals(fleet.name()))
                .findFirst();
    }

    private static boolean hasFacility(CampaignView.Active active, String type) {
        return active.economy().facilities().stream()
                .anyMatch(facility -> HOME.equals(facility.bodyId()) && type.equals(facility.typeId()));
    }

    private static boolean hasFinishedPoweredFacility(CampaignView.Active active, String type) {
        return active.economy().facilities().stream()
                .anyMatch(facility -> HOME.equals(facility.bodyId())
                        && type.equals(facility.typeId())
                        && facility.remainingWork() == 0
                        && facility.powered());
    }

    private static int stock(CampaignView.Active active, String item) {
        return active.economy().homeItemStock().getOrDefault(item, 0);
    }

    private static boolean done(CampaignView.Active active, String id) {
        return knowledge(active, id) == ResearchKnowledge.DONE;
    }

    private static ResearchKnowledge knowledge(CampaignView.Active active, String id) {
        return active.economy().research().projects().stream()
                .filter(project -> id.equals(project.inventionId()))
                .findFirst()
                .orElseThrow()
                .knowledge();
    }
}
