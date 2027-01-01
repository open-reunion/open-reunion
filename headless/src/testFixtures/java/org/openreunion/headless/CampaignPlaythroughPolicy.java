package org.openreunion.headless;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;

/**
 * Drives a funded Hero One campaign through Apollo survey, local flight, Jade contact, Communicator research, the
 * Jaanosian developer loan and return, and the alien device purchase using player observations and its own answer
 * history.
 */
public final class CampaignPlaythroughPolicy {
    public static final String POLICY_ID = "alien-device-policy-v2";
    private static final CampaignLandmark[] LANDMARKS = CampaignLandmark.values();
    private static final String HOME = ApolloSurveyPolicy.HOME_BODY_ID;
    private static final String APOLLO = ApolloSurveyPolicy.TARGET_BODY_ID;
    private static final String JADE = "amnesty.p7";
    private static final String SATELLITE = ApolloSurveyPolicy.SATELLITE_ID;
    private static final String MINER_STATION = "miner-station";
    private static final String TRANSFER_SHIP = "transfer-ship";
    private static final String ENVOY = "Jade Envoy";
    private static final String COMMUNICATOR = "communicator";
    private static final String TRADE_SHIP = "trade-ship";
    private static final int LOAN_TALK = 2;
    private static final int LOAN_ACCEPTED_QUESTION = 4;
    private static final int DEVICE_TALK = 3;
    private static final int DEVICE_PURCHASE_QUESTION = 6;
    private static final int DISTRESS_TALK = 4;
    private static final int DISTRESS_HELP_QUESTION = 5;
    private static final String HUNTER = "hunter";
    private static final String LASER_CANNON = "laser-cannon";
    // Declared branch preference: accept the loan, buy the device, and answer Talk 4 accepting Jaanosian help.
    private static final Map<Integer, List<Integer>> PREFERRED_QUESTIONS = Map.of(
            LOAN_TALK, List.of(LOAN_ACCEPTED_QUESTION),
            DEVICE_TALK, List.of(DEVICE_PURCHASE_QUESTION, 5),
            DISTRESS_TALK, List.of(DISTRESS_HELP_QUESTION, 3, 1));
    private static final int PLACEMENT_COLUMNS = 42;
    private static final int PLACEMENT_ROWS = 22;

    private final boolean qualificationMode;
    private final EnhancedExerciseTracker tracker;
    private int nextLandmark;
    private int placementCell;
    private Inspection inspection = Inspection.DOCK;
    private boolean loanAccepted;
    private boolean devicePurchased;

    public CampaignPlaythroughPolicy() {
        this(false, null);
    }

    CampaignPlaythroughPolicy(boolean qualificationMode, EnhancedExerciseTracker tracker) {
        this.qualificationMode = qualificationMode;
        this.tracker = tracker;
    }

    private CampaignPlaythroughPolicy(CampaignPlaythroughPolicy source, EnhancedExerciseTracker sharedTracker) {
        this.qualificationMode = source.qualificationMode;
        this.tracker = sharedTracker;
        nextLandmark = source.nextLandmark;
        placementCell = source.placementCell;
        inspection = source.inspection;
        loanAccepted = source.loanAccepted;
        devicePurchased = source.devicePurchased;
    }

    /** Returns an independent policy holding the same retained public history, for continuing from a checkpoint. */
    public CampaignPlaythroughPolicy copy() {
        return new CampaignPlaythroughPolicy(this, tracker != null ? tracker.copy() : null);
    }

    CampaignPlaythroughPolicy copy(EnhancedExerciseTracker sharedTracker) {
        return new CampaignPlaythroughPolicy(this, sharedTracker);
    }

    /** Outcome of a bounded run, including the last visible state and the exact number of command attempts. */
    public record RunResult(
            boolean stopped,
            List<GameCommand> commands,
            long commandsExecuted,
            String detail,
            SessionProjection projection) {
        public RunResult {
            commands = List.copyOf(commands);
            if (commandsExecuted < commands.size()) {
                throw new IllegalArgumentException("commandsExecuted (" + commandsExecuted
                        + ") must be >= commands.size() (" + commands.size() + ")");
            }
        }

        /** Creates a result whose {@code commandsExecuted} equals {@code commands.size()}. */
        public RunResult(boolean stopped, List<GameCommand> commands, String detail, SessionProjection projection) {
            this(stopped, commands, commands.size(), detail, projection);
        }

        public int steps() {
            return Math.toIntExact(commandsExecuted);
        }
    }

    /** Advances through the requested milestone or reports the visible condition that prevented reaching it. */
    public RunResult advanceTo(PlaySession session, CampaignLandmark target, int maxSteps) {
        return advanceUntil(session, target, _ -> false, maxSteps);
    }

    /** Also stops before issuing a command at an intermediate observation matched by the caller. */
    public RunResult advanceUntil(
            PlaySession session, CampaignLandmark target, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, target, pause, maxSteps, PolicyRunHook.unbounded());
    }

    RunResult advanceUntil(
            PlaySession session,
            CampaignLandmark target,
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
            CampaignLandmark goal = LANDMARKS[nextLandmark];
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING && target != CampaignLandmark.CLEAN_EXIT) {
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
            var before = projection;
            var command = choose(goal, projection);
            var talk = visibleTalk(projection);
            var outcome = gateway.submit(CommandEnvelope.atRevision(
                    projection.sessionId(), projection.revision(), CommandSource.HEADLESS, command));
            projection = outcome.projection();
            boolean spatialRetry = command instanceof GameCommand.PlaceFacility
                    && outcome.status() == CommandStatus.REJECTED
                    && ApolloSurveyPolicy.isSpatialPlacementRefusal(outcome.detail())
                    && placementCell + 1 < PLACEMENT_COLUMNS * PLACEMENT_ROWS;
            hook.record(command, before, outcome, spatialRetry);
            if (command instanceof GameCommand.PlaceFacility) {
                if (outcome.status() == CommandStatus.APPLIED) {
                    placementCell = 0;
                } else if (spatialRetry) {
                    placementCell++;
                    continue;
                }
            }
            if (outcome.status() != CommandStatus.APPLIED
                    && !(command instanceof GameCommand.RequestExit && outcome.status() == CommandStatus.TERMINAL)) {
                return hook.finish(false, baseCount, goal + ": " + command + ": " + outcome.detail(), projection);
            }
            if (goal == CampaignLandmark.JADE_POST_CONTACT_INSPECTED) {
                inspection = inspection.after(command);
            }
            if (command instanceof GameCommand.AnswerAlienTalk answer && talk != null) {
                loanAccepted |= talk.talkId() == LOAN_TALK && answer.questionId() == LOAN_ACCEPTED_QUESTION;
                devicePurchased |= talk.talkId() == DEVICE_TALK && answer.questionId() == DEVICE_PURCHASE_QUESTION;
            }
        }
    }

    private boolean reached(CampaignLandmark goal, SessionProjection projection) {
        if (goal == CampaignLandmark.CLEAN_EXIT) {
            return projection.activeScreen() == NavigationScreen.EXITED;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)
                || !(active.economy().diplomacy().interaction() instanceof ActiveInteractionView.None)
                || isDiplomacyScreen(projection.activeScreen())) {
            return false;
        }
        return switch (goal) {
            case FIRST_HOUR -> active.elapsedHours() >= 1;
            case PAID_HOME_ECONOMY -> staffedAndEquipped(active);
            case APOLLO_SURVEY ->
                active.knownBodies().stream().anyMatch(body -> APOLLO.equals(body.bodyId()) && body.infoLevel() >= 10)
                        && active.economy()
                                .recon()
                                .bodySatellites()
                                .getOrDefault(APOLLO, SatelliteState.NONE)
                                .isActive();
            case LOCAL_FLIGHT_READY ->
                done(active, TRANSFER_SHIP)
                        && (stock(active, TRANSFER_SHIP) > 0
                                || !active.economy().fleets().playerFleets().isEmpty());
            case JADE_DISCOVERED -> active.knownBodies().stream().anyMatch(body -> JADE.equals(body.bodyId()));
            case JADE_FIRST_CONTACT ->
                active.economy().diplomacy().contactedFactions().stream()
                        .anyMatch(faction -> "jaanosian".equals(faction.factionId()));
            case JADE_POST_CONTACT_INSPECTED -> inspection == Inspection.COMPLETE;
            case COMMUNICATOR_RESEARCHED -> done(active, COMMUNICATOR);
            case DEVELOPER_LOANED ->
                loanAccepted && (!active.economy().research().developerAvailable() || returned(active));
            case TRADE_SHIP_GRANTED -> returned(active);
            case ALIEN_DEVICE_PURCHASED -> devicePurchased;
            case JAANOSIAN_DISTRESS_ANSWERED ->
                done(active, HUNTER)
                        && done(active, LASER_CANNON)
                        && Boolean.TRUE.equals(
                                active.economy().fleets().groupKindPermissions().getFirst());
            case CLEAN_EXIT -> throw new AssertionError(goal);
        };
    }

    private boolean returned(CampaignView.Active active) {
        return loanAccepted
                && done(active, TRADE_SHIP)
                && active.economy().research().developerAvailable();
    }

    private static boolean isDiplomacyScreen(NavigationScreen screen) {
        return screen == NavigationScreen.ALIEN_TALK || screen == NavigationScreen.ALIEN_SCENE;
    }

    private static ActiveInteractionView.AlienTalk visibleTalk(SessionProjection projection) {
        if (projection.campaign() instanceof CampaignView.Active active
                && active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk) {
            return talk;
        }
        return null;
    }

    private static GameCommand converse(ActiveInteractionView.AlienTalk talk) {
        if (talk.locked()) {
            return new GameCommand.AcknowledgeAlienTalkReply();
        }
        for (int preferred : PREFERRED_QUESTIONS.getOrDefault(talk.talkId(), List.of())) {
            if (talk.questions().contains(preferred)) {
                return new GameCommand.AnswerAlienTalk(preferred);
            }
        }
        return new GameCommand.AnswerAlienTalk(talk.questions().getFirst());
    }

    private GameCommand choose(CampaignLandmark goal, SessionProjection projection) {
        var screen = projection.activeScreen();
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return switch (screen) {
                case ENTRY_MENU -> new GameCommand.OpenNewGameSetup();
                case NEW_GAME_SETUP -> new GameCommand.AdvanceFromNewGameSetup();
                case HERO_SELECTION -> new GameCommand.SelectHero(HeroId.HERO_ONE);
                default -> throw new IllegalStateException("New Game required on " + screen);
            };
        }
        if (active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk) {
            return converse(talk);
        }
        if (screen == NavigationScreen.ALIEN_SCENE) {
            return new GameCommand.DismissAlienScene();
        }
        if (active.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt prompt) {
            String name = JADE.equals(prompt.bodyId()) ? prompt.currentName() : "Disc-" + prompt.bodyId();
            return new GameCommand.AcknowledgeDiscoveryNaming(prompt.noticeId(), name);
        }
        if (!(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return ApolloSurveyPolicy.acknowledgeNoticeCommand(active.pendingNotice());
        }
        return switch (goal) {
            case FIRST_HOUR -> waitForHour(active, screen);
            case JADE_DISCOVERED ->
                qualificationMode ? prepareEarlyEconomy(active, screen, 5_000L) : waitForHour(active, screen);
            case PAID_HOME_ECONOMY -> developHome(active, screen);
            case APOLLO_SURVEY -> surveyApollo(active, screen);
            case LOCAL_FLIGHT_READY -> prepareLocalFlight(active, screen);
            case JADE_FIRST_CONTACT -> travelToJade(active, screen);
            case JADE_POST_CONTACT_INSPECTED -> inspectJade(active, screen);
            case COMMUNICATOR_RESEARCHED -> research(active, screen, COMMUNICATOR);
            case DEVELOPER_LOANED, TRADE_SHIP_GRANTED ->
                qualificationMode ? prepareEarlyEconomy(active, screen, 5_000L) : waitForHour(active, screen);
            case ALIEN_DEVICE_PURCHASED ->
                qualificationMode ? prepareEarlyEconomy(active, screen, 20_000L) : waitForHour(active, screen);
            case JAANOSIAN_DISTRESS_ANSWERED -> prepareBeforeDistress(active, screen);
            case CLEAN_EXIT -> exitFrom(active, screen);
        };
    }

    private static boolean staffedAndEquipped(CampaignView.Active active) {
        return nextHire(active).isEmpty()
                && active.economy().body(HOME).orElseThrow().deployedDroids() >= 3
                && hasFacility(active, "mine")
                && observatoryPowered(active);
    }

    private static String nextHire(CampaignView.Active active) {
        var appointments = active.economy().personnel().appointments();
        return List.of("thomas-dempsey", "bruce-jordan", "arwen-nielson").stream()
                .filter(candidate -> !appointments.containsValue(candidate))
                .findFirst()
                .orElse("");
    }

    private GameCommand developHome(CampaignView.Active active, NavigationScreen screen) {
        String hire = nextHire(active);
        if (!hire.isEmpty()) {
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.HireCandidate(hire)
                    : new GameCommand.OpenPersonnel();
        }
        int deployed = active.economy().body(HOME).orElseThrow().deployedDroids();
        if (deployed < 3) {
            long slots = active.economy().facilities().stream()
                    .filter(facility -> HOME.equals(facility.bodyId())
                            && ("mine".equals(facility.typeId()) || MINER_STATION.equals(facility.typeId())))
                    .count();
            if (deployed < slots) {
                return screen == NavigationScreen.COLONY_SURFACE
                        ? new GameCommand.DeployMinerDroid(HOME)
                        : new GameCommand.OpenColonySurface();
            }
            return buildWhenAffordable(active, screen, "mine", 6_000);
        }
        if (!hasFacility(active, "observatory")) {
            return buildWhenAffordable(active, screen, "observatory", 42_000);
        }
        if (!hasFacility(active, "nuclear-generator")) {
            return buildWhenAffordable(active, screen, "nuclear-generator", 35_000);
        }
        return waitForHour(active, screen);
    }

    private GameCommand buildWhenAffordable(
            CampaignView.Active active, NavigationScreen screen, String type, long price) {
        if (active.resources().credits() < price) {
            return waitForHour(active, screen);
        }
        return screen == NavigationScreen.COLONY_SURFACE ? place(type) : new GameCommand.OpenColonySurface();
    }

    private GameCommand place(String type) {
        return new GameCommand.PlaceFacility(
                type, HOME, placementCell % PLACEMENT_COLUMNS + 1, placementCell / PLACEMENT_COLUMNS + 1, false);
    }

    private static boolean hasFacility(CampaignView.Active active, String type) {
        return active.economy().facilities().stream()
                .anyMatch(facility -> HOME.equals(facility.bodyId()) && type.equals(facility.typeId()));
    }

    private static boolean observatoryPowered(CampaignView.Active active) {
        return active.economy().facilities().stream()
                .anyMatch(facility -> HOME.equals(facility.bodyId())
                        && "observatory".equals(facility.typeId())
                        && facility.powered());
    }

    private GameCommand surveyApollo(CampaignView.Active active, NavigationScreen screen) {
        if (active.economy()
                .recon()
                .bodySatellites()
                .getOrDefault(APOLLO, SatelliteState.NONE)
                .isActive()) {
            return waitForHour(active, screen);
        }
        if (stock(active, SATELLITE) > 0) {
            return screen == NavigationScreen.STAR_MAP
                    ? new GameCommand.DeployStockSatellite(APOLLO)
                    : new GameCommand.OpenStarMap();
        }
        if (!done(active, SATELLITE)) {
            return research(active, screen, SATELLITE);
        }
        if (active.resources().detoxin() < 37 && !hasFacility(active, "derrick")) {
            return buildWhenAffordable(active, screen, "derrick", 7_000);
        }
        return manufacture(active, screen, SATELLITE);
    }

    private static GameCommand prepareLocalFlight(CampaignView.Active active, NavigationScreen screen) {
        if (!done(active, MINER_STATION)) {
            return research(active, screen, MINER_STATION);
        }
        if (!done(active, TRANSFER_SHIP)) {
            return research(active, screen, TRANSFER_SHIP);
        }
        return manufacture(active, screen, TRANSFER_SHIP);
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

    private static GameCommand research(CampaignView.Active active, NavigationScreen screen, String id) {
        if (knowledge(active, id) == ResearchKnowledge.UNKNOWN
                || id.equals(active.economy().research().activeInventionId())) {
            return waitForHour(active, screen);
        }
        return screen == NavigationScreen.RESEARCH
                ? new GameCommand.ToggleResearch(id)
                : new GameCommand.OpenResearch();
    }

    private static int stock(CampaignView.Active active, String item) {
        return active.economy().homeItemStock().getOrDefault(item, 0);
    }

    private static GameCommand manufacture(CampaignView.Active active, NavigationScreen screen, String recipe) {
        var resources = active.resources();
        boolean hasOres = switch (recipe) {
            case SATELLITE ->
                resources.detoxin() >= 37
                        && resources.energon() >= 31
                        && resources.kremir() >= 12
                        && resources.lepitium() >= 5;
            case TRANSFER_SHIP ->
                resources.detoxin() >= 223
                        && resources.energon() >= 521
                        && resources.kremir() >= 451
                        && resources.lepitium() >= 56;
            default -> throw new IllegalArgumentException("Unsupported campaign recipe: " + recipe);
        };
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor) {
            return editor.stagedQuantity() == 0
                    ? new GameCommand.AdjustManufacturingQuantity(1)
                    : new GameCommand.ConfirmManufacturingOrder();
        }
        var entry = active.economy().manufacturing().entries().stream()
                .filter(candidate -> recipe.equals(candidate.recipeId()))
                .findFirst()
                .orElseThrow();
        if (!hasOres || resources.credits() < entry.unitPrice() || entry.queue() > 0) {
            return waitForHour(active, screen);
        }
        return screen == NavigationScreen.INFO_BUY
                ? new GameCommand.OpenManufacturingEditor(recipe)
                : new GameCommand.OpenInfoBuy();
    }

    private static GameCommand travelToJade(CampaignView.Active active, NavigationScreen screen) {
        var roster = active.economy().fleets();
        if (roster.newFleetEditor() instanceof NewFleetEditorView.Open editor) {
            return ENVOY.equals(editor.name())
                    ? new GameCommand.CommitNewFleetGroup()
                    : new GameCommand.SetNewFleetEditorName(ENVOY);
        }
        var envoy = roster.playerFleets().stream()
                .filter(fleet -> ENVOY.equals(fleet.name()))
                .findFirst();
        if (envoy.isEmpty()) {
            return screen == NavigationScreen.SHIP_INFO
                    ? new GameCommand.OpenNewFleetEditor()
                    : new GameCommand.OpenShipInfo();
        }
        PlayerFleetView fleet = envoy.orElseThrow();
        if (JADE.equals(fleet.targetBodyId())) {
            return waitForHour(active, screen);
        }
        if (!fleet.hasFlightCapableShip()) {
            return new GameCommand.AdjustGroupUnit(fleet.id(), FleetEquipmentCategory.TRADE_SHIPS, 0, 1);
        }
        if (screen == NavigationScreen.DESTINATION_PICKER) {
            return new GameCommand.OrderFleetMove(fleet.id(), JADE);
        }
        if (screen != NavigationScreen.FLEET_CONTROL) {
            return new GameCommand.OpenFleetControl();
        }
        return fleet.status() == FleetStatus.DOCKED
                ? new GameCommand.ToggleFleetLaunchOrDock(fleet.id())
                : new GameCommand.OpenDestinationPicker();
    }

    private GameCommand inspectJade(CampaignView.Active active, NavigationScreen screen) {
        String fleetId = active.economy().fleets().selectedMobileFleetId();
        return switch (inspection) {
            case DOCK ->
                switch (screen) {
                    case FLEET_CONTROL -> new GameCommand.ToggleFleetLaunchOrDock(fleetId);
                    case SHIP_INFO -> new GameCommand.OpenFleetControl();
                    default -> new GameCommand.OpenShipInfo();
                };
            case RELAUNCH ->
                screen == NavigationScreen.FLEET_CONTROL
                        ? new GameCommand.ToggleFleetLaunchOrDock(fleetId)
                        : new GameCommand.OpenFleetControl();
            case STAR_MAP -> new GameCommand.OpenStarMap();
            case SELECT_JADE -> new GameCommand.SelectBody(JADE);
            case SURFACE -> new GameCommand.OpenColonySurface();
            case PLANET_INFO -> new GameCommand.OpenColonyInfo();
            case SHIP_INFO -> new GameCommand.OpenShipInfo();
            case MESSAGES -> new GameCommand.OpenMessagesLog();
            case COMPLETE -> throw new AssertionError(inspection);
        };
    }

    private GameCommand prepareEarlyEconomy(CampaignView.Active active, NavigationScreen screen, long reserveCredits) {
        GameCommand prep = DefenceSupport.prepareHomeDefenceAndFreight(
                active, screen, placementCell, 7, 0, false, false, reserveCredits, 4, true);
        return prep != null ? prep : waitForHour(active, screen);
    }

    private GameCommand prepareBeforeDistress(CampaignView.Active active, NavigationScreen screen) {
        GameCommand prep = DefenceSupport.prepareHomeDefenceAndFreight(
                active, screen, placementCell, 4, 0, false, false, 5_000L, 4, qualificationMode);
        return prep != null ? prep : waitForHour(active, screen);
    }

    private static GameCommand exitFrom(CampaignView.Active active, NavigationScreen screen) {
        if (screen == NavigationScreen.COMMAND_ROOM) {
            return new GameCommand.RequestExit();
        }
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        return cleared != null ? cleared : new GameCommand.ReturnToCommandRoom();
    }

    private static GameCommand waitForHour(CampaignView.Active active, NavigationScreen screen) {
        return DefenceSupport.waitForHour(active, screen);
    }

    private enum Inspection {
        DOCK,
        RELAUNCH,
        STAR_MAP,
        SELECT_JADE,
        SURFACE,
        PLANET_INFO,
        SHIP_INFO,
        MESSAGES,
        COMPLETE;

        Inspection after(GameCommand command) {
            boolean stepComplete = switch (this) {
                case DOCK, RELAUNCH -> command instanceof GameCommand.ToggleFleetLaunchOrDock;
                case STAR_MAP -> command instanceof GameCommand.OpenStarMap;
                case SELECT_JADE ->
                    command instanceof GameCommand.SelectBody selected && JADE.equals(selected.bodyId());
                case SURFACE -> command instanceof GameCommand.OpenColonySurface;
                case PLANET_INFO -> command instanceof GameCommand.OpenColonyInfo;
                case SHIP_INFO -> command instanceof GameCommand.OpenShipInfo;
                case MESSAGES -> command instanceof GameCommand.OpenMessagesLog;
                case COMPLETE -> false;
            };
            return stepComplete ? values()[ordinal() + 1] : this;
        }
    }
}
