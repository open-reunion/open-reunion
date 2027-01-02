package org.openreunion.headless;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonisationEditorView.ColonisationSlotView;
import org.openreunion.session.projection.FacilityView;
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
 * Drives the independent funded Hero One remote freight and paid colony expansion journey from player observations: it
 * reuses the local-flight prefix, builds a Miner Station, fits a Trade group, deploys the Apollo outpost, hauls
 * remotely mined ore back to Home, completes developer training and Control Centre research, purchases paid
 * colonisation on Apollo, completes founding and starter placement, and sustains power, housing, and food supply.
 */
public final class RemoteFreightPolicy {
    public static final String POLICY_ID = "remote-freight-policy-v2";
    private static final RemoteFreightLandmark[] LANDMARKS = RemoteFreightLandmark.values();
    private static final String HOME = ApolloSurveyPolicy.HOME_BODY_ID;
    private static final String APOLLO = ApolloSurveyPolicy.TARGET_BODY_ID;
    private static final String MINER_STATION = "miner-station";
    private static final String TRANSFER_SHIP = "transfer-ship";
    private static final String CONTROL_CENTRE = "control-centre";
    private static final String COMMAND_CENTRE = "command-centre";
    private static final String WINDTRAP = "windtrap";
    private static final String MINE = "mine";
    private static final String HOUSING = "housing";
    private static final String FARM = "farm";
    private static final String BUILDER_RANK_TWO = "elanor-brady";
    private static final String HAULER = "Apollo Hauler";
    private static final long MINIMUM_HAUL_TONNES = 100;
    private static final long BUILDER_RANK_TWO_COST = 26_000L;
    private static final long PAID_COLONY_PACKAGE_COST = 121_000L;
    private static final int PLACEMENT_COLUMNS = 42;
    private static final int PLACEMENT_ROWS = 22;
    private static final int SUSTAINED_HOURS = 24;
    private static final List<Integer> STARTER_SLOTS = List.of(2, 4, 6);
    private static final List<String> ORES = List.of("detoxin", "energon", "kremir", "lepitium", "raenium", "texon");

    private final CampaignPlaythroughPolicy prefix;
    private int nextLandmark;
    private boolean everLoaded;
    private int placementCell;
    private int sustainedHours;
    private int lastObservedHour = -1;

    public RemoteFreightPolicy() {
        prefix = new CampaignPlaythroughPolicy();
    }

    private RemoteFreightPolicy(RemoteFreightPolicy source) {
        prefix = source.prefix.copy();
        nextLandmark = source.nextLandmark;
        everLoaded = source.everLoaded;
        placementCell = source.placementCell;
        sustainedHours = source.sustainedHours;
        lastObservedHour = source.lastObservedHour;
    }

    /** Returns an independent policy holding the same retained public history, for continuing from a checkpoint. */
    public RemoteFreightPolicy copy() {
        return new RemoteFreightPolicy(this);
    }

    /** Advances through the requested milestone or reports the visible condition that prevented reaching it. */
    public RunResult advanceTo(PlaySession session, RemoteFreightLandmark target, int maxSteps) {
        return advanceUntil(session, target, _ -> false, maxSteps);
    }

    /** Also stops before issuing a command at an intermediate observation matched by the caller. */
    public RunResult advanceUntil(
            PlaySession session, RemoteFreightLandmark target, Predicate<SessionProjection> pause, int maxSteps) {
        return advanceUntil(session, target, pause, maxSteps, PolicyRunHook.unbounded());
    }

    RunResult advanceUntil(
            PlaySession session,
            RemoteFreightLandmark target,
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
            observe(projection);
            while (nextLandmark <= target.ordinal() && reached(LANDMARKS[nextLandmark], projection)) {
                nextLandmark++;
            }
            if (nextLandmark > target.ordinal() || pause.test(projection)) {
                return hook.finish(true, baseCount, "Reached requested observation", projection);
            }
            var goal = LANDMARKS[nextLandmark];
            if (projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                    && target != RemoteFreightLandmark.CLEAN_EXIT) {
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
            if (goal == RemoteFreightLandmark.LOCAL_FLIGHT_READY) {
                var run = prefix.advanceUntil(
                        session,
                        CampaignLandmark.LOCAL_FLIGHT_READY,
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
        }
    }

    private void observe(SessionProjection projection) {
        if (projection.campaign() instanceof CampaignView.Active active) {
            if (hauler(active)
                    .filter(fleet -> cargoTonnes(fleet.cargoOres()) > 0)
                    .isPresent()) {
                everLoaded = true;
            }
            int elapsed = active.elapsedHours();
            if (elapsed != lastObservedHour) {
                lastObservedHour = elapsed;
                if (isApolloSustainable(active)) {
                    sustainedHours++;
                } else {
                    sustainedHours = 0;
                }
            }
        }
    }

    private boolean reached(RemoteFreightLandmark goal, SessionProjection projection) {
        if (goal == RemoteFreightLandmark.CLEAN_EXIT) {
            return projection.activeScreen() == NavigationScreen.EXITED;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.pendingNotice() instanceof PendingNoticeView.None)
                || (goal != RemoteFreightLandmark.PAID_COLONY_PURCHASED
                        && projection.activeScreen() == NavigationScreen.COLONISATION)) {
            return false;
        }
        return switch (goal) {
            case LOCAL_FLIGHT_READY ->
                done(active, TRANSFER_SHIP)
                        && done(active, MINER_STATION)
                        && (stock(active, TRANSFER_SHIP) > 0
                                || !active.economy().fleets().playerFleets().isEmpty());
            case MINER_STATION_BUILT ->
                stock(active, MINER_STATION) > 0 || hauler(active).isPresent() || outpost(active);
            case TRADE_GROUP_FITTED -> fitted(active) || outpost(active);
            case APOLLO_OUTPOST_DEPLOYED -> outpost(active);
            case CONTROL_CENTRE_IDEA_RECEIVED -> knowledge(active, CONTROL_CENTRE) != ResearchKnowledge.UNKNOWN;
            case APOLLO_ORE_LOADED -> everLoaded;
            case ORE_UNLOADED_AT_HOME -> everLoaded && returnedEmpty(active);
            case CONTROL_CENTRE_RESEARCHED -> done(active, CONTROL_CENTRE);
            case PAID_COLONY_PURCHASED ->
                apollo(active).filter(b -> b.foundingPending() || b.founded()).isPresent();
            case COLONY_FOUNDED ->
                apollo(active).filter(BodyEconomyView::founded).isPresent();
            case COLONY_SUSTAINABLE -> sustainedHours >= SUSTAINED_HOURS && isApolloSustainable(active);
            case CLEAN_EXIT -> throw new AssertionError(goal);
        };
    }

    private GameCommand choose(RemoteFreightLandmark goal, SessionProjection projection) {
        var screen = projection.activeScreen();
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            throw new IllegalStateException("Active campaign required on " + screen);
        }
        if (active.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt prompt) {
            return new GameCommand.AcknowledgeDiscoveryNaming(prompt.noticeId(), prompt.currentName());
        }
        if (!(active.pendingNotice() instanceof PendingNoticeView.None)) {
            return ApolloSurveyPolicy.acknowledgeNoticeCommand(active.pendingNotice());
        }
        return switch (goal) {
            case MINER_STATION_BUILT -> manufactureStation(active, screen);
            case TRADE_GROUP_FITTED -> fit(active, screen);
            case APOLLO_OUTPOST_DEPLOYED -> deploy(active, screen);
            case CONTROL_CENTRE_IDEA_RECEIVED, COLONY_FOUNDED -> waitForHour(active, screen);
            case APOLLO_ORE_LOADED -> collect(active, screen);
            case ORE_UNLOADED_AT_HOME -> deliver(active, screen);
            case CONTROL_CENTRE_RESEARCHED -> researchControlCentre(active, screen);
            case PAID_COLONY_PURCHASED -> purchaseApolloColony(active, screen);
            case COLONY_SUSTAINABLE -> sustainApollo(active, screen);
            case CLEAN_EXIT -> exitFrom(screen);
            case LOCAL_FLIGHT_READY -> throw new AssertionError(goal);
        };
    }

    private static GameCommand exitFrom(NavigationScreen screen) {
        if (screen == NavigationScreen.COMMAND_ROOM) {
            return new GameCommand.RequestExit();
        }
        if (screen == NavigationScreen.COLONISATION) {
            return new GameCommand.CancelColonisation();
        }
        return new GameCommand.ReturnToCommandRoom();
    }

    private static GameCommand researchControlCentre(CampaignView.Active active, NavigationScreen screen) {
        if (screen == NavigationScreen.COLONISATION) {
            return new GameCommand.CancelColonisation();
        }
        int physics = active.economy().personnel().developerSkills().getOrDefault(ResearchDiscipline.PHYSICS, 0);
        if (physics < 4) {
            return trainDeveloperForPhysicsFour(active, screen);
        }
        if (CONTROL_CENTRE.equals(active.economy().research().activeInventionId())
                || knowledge(active, CONTROL_CENTRE) == ResearchKnowledge.UNKNOWN) {
            return waitForHour(active, screen);
        }
        if (screen == NavigationScreen.RESEARCH) {
            return new GameCommand.ToggleResearch(CONTROL_CENTRE);
        }
        return new GameCommand.OpenResearch();
    }

    private static GameCommand trainDeveloperForPhysicsFour(CampaignView.Active active, NavigationScreen screen) {
        var personnel = active.economy().personnel();
        if (DefenceSupport.isDeveloperOnCourse(personnel)) {
            return waitForHour(active, screen);
        }
        if (personnel.activeQuote() instanceof ActiveCourseQuoteView.Quoted quote) {
            if (quote.role() != StaffRole.DEVELOPER || quote.developerCourse() != 2) {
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
        return screen == NavigationScreen.PERSONNEL
                ? new GameCommand.RequestCourseQuote(StaffRole.DEVELOPER, 2)
                : new GameCommand.OpenPersonnel();
    }

    private static GameCommand purchaseApolloColony(CampaignView.Active active, NavigationScreen screen) {
        String builder = active.economy().personnel().appointments().get(StaffRole.BUILDER);
        if (!BUILDER_RANK_TWO.equals(builder)) {
            if (screen == NavigationScreen.COLONISATION) {
                return new GameCommand.CancelColonisation();
            }
            if (active.resources().credits() < BUILDER_RANK_TWO_COST) {
                return waitForHour(active, screen);
            }
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.HireCandidate(BUILDER_RANK_TWO)
                    : new GameCommand.OpenPersonnel();
        }
        if (screen == NavigationScreen.COLONISATION) {
            var editor = active.economy().colonisationEditor();
            for (int desiredSlot : STARTER_SLOTS) {
                ColonisationSlotView slot = editor.slots().stream()
                        .filter(candidate -> candidate.slotIndex() == desiredSlot)
                        .findFirst()
                        .orElseThrow();
                if (!slot.selected() && slot.available()) {
                    if (active.resources().credits() >= editor.totalCost() + slot.cost()) {
                        return new GameCommand.ToggleColonisationStarter(desiredSlot);
                    }
                    return new GameCommand.CancelColonisation();
                }
            }
            if (active.resources().credits() < editor.totalCost()) {
                return new GameCommand.CancelColonisation();
            }
            return new GameCommand.ConfirmColonisation();
        }
        boolean apolloReady = active.knownBodies().stream()
                .anyMatch(body -> APOLLO.equals(body.bodyId()) && body.surveyed() && body.infoLevel() >= 30);
        if (!apolloReady || active.resources().credits() < PAID_COLONY_PACKAGE_COST) {
            return waitForHour(active, screen);
        }
        if (screen != NavigationScreen.COMMAND_ROOM) {
            return new GameCommand.ReturnToCommandRoom();
        }
        return new GameCommand.OpenColonisation(APOLLO);
    }

    private GameCommand sustainApollo(CampaignView.Active active, NavigationScreen screen) {
        if (screen == NavigationScreen.COLONISATION) {
            return new GameCommand.CancelColonisation();
        }
        if (hasStarterTask(active, APOLLO)) {
            return waitForHour(active, screen);
        }
        boolean hasUnplaced = active.economy().facilities().stream()
                .anyMatch(f -> APOLLO.equals(f.bodyId())
                        && (f.column() == SurfaceTerrain.UNPLACED_COORD || f.row() == SurfaceTerrain.UNPLACED_COORD));
        if (hasUnplaced) {
            return openApolloSurface(active, screen);
        }
        GameCommand buildWindtrap = buildApolloFacilityIfMissing(active, screen, WINDTRAP, 10_000L);
        if (buildWindtrap != null) {
            return buildWindtrap;
        }
        GameCommand buildHousing = buildApolloFacilityIfMissing(active, screen, HOUSING, 5_000L);
        if (buildHousing != null) {
            return buildHousing;
        }
        GameCommand buildFarm = buildApolloFacilityIfMissing(active, screen, FARM, 6_000L);
        if (buildFarm != null) {
            return buildFarm;
        }
        GameCommand buildMine = buildApolloFacilityIfMissing(active, screen, MINE, 6_000L);
        if (buildMine != null) {
            return buildMine;
        }
        return waitForHour(active, screen);
    }

    private static GameCommand openApolloSurface(CampaignView.Active active, NavigationScreen screen) {
        if (!APOLLO.equals(active.economy().selectedBodyId())) {
            return new GameCommand.SelectBody(APOLLO);
        }
        if (screen != NavigationScreen.COLONY_SURFACE) {
            return new GameCommand.OpenColonySurface();
        }
        return new GameCommand.ReturnToCommandRoom();
    }

    private GameCommand buildApolloFacilityIfMissing(
            CampaignView.Active active, NavigationScreen screen, String facilityType, long cost) {
        boolean present = active.economy().facilities().stream()
                .anyMatch(f -> APOLLO.equals(f.bodyId()) && facilityType.equals(f.typeId()));
        if (present) {
            return null;
        }
        if (active.resources().credits() < cost) {
            return waitForHour(active, screen);
        }
        if (!APOLLO.equals(active.economy().selectedBodyId())) {
            return new GameCommand.SelectBody(APOLLO);
        }
        if (screen != NavigationScreen.COLONY_SURFACE) {
            return new GameCommand.OpenColonySurface();
        }
        return new GameCommand.PlaceFacility(
                facilityType,
                APOLLO,
                placementCell % PLACEMENT_COLUMNS + 1,
                placementCell / PLACEMENT_COLUMNS + 1,
                false);
    }

    private static GameCommand manufactureStation(CampaignView.Active active, NavigationScreen screen) {
        var resources = active.resources();
        boolean hasOres = resources.detoxin() >= 1_500
                && resources.energon() >= 1_024
                && resources.kremir() >= 333
                && resources.lepitium() >= 212;
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor) {
            return editor.stagedQuantity() == 0
                    ? new GameCommand.AdjustManufacturingQuantity(1)
                    : new GameCommand.ConfirmManufacturingOrder();
        }
        var entry = active.economy().manufacturing().entries().stream()
                .filter(candidate -> MINER_STATION.equals(candidate.recipeId()))
                .findFirst()
                .orElseThrow();
        if (!hasOres || resources.credits() < entry.unitPrice() || entry.queue() > 0) {
            return waitForHour(active, screen);
        }
        return screen == NavigationScreen.INFO_BUY
                ? new GameCommand.OpenManufacturingEditor(MINER_STATION)
                : new GameCommand.OpenInfoBuy();
    }

    private static GameCommand fit(CampaignView.Active active, NavigationScreen screen) {
        if (active.economy().fleets().newFleetEditor() instanceof NewFleetEditorView.Open editor) {
            return HAULER.equals(editor.name())
                    ? new GameCommand.CommitNewFleetGroup()
                    : new GameCommand.SetNewFleetEditorName(HAULER);
        }
        var found = hauler(active);
        if (found.isEmpty()) {
            return screen == NavigationScreen.SHIP_INFO
                    ? new GameCommand.OpenNewFleetEditor()
                    : new GameCommand.OpenShipInfo();
        }
        var fleet = found.orElseThrow();
        if (!fleet.hasFlightCapableShip()) {
            return new GameCommand.AdjustGroupUnit(fleet.id(), FleetEquipmentCategory.TRADE_SHIPS, 0, 1);
        }
        return new GameCommand.AdjustGroupAttachment(fleet.id(), FleetEquipmentCategory.TRADE_SHIPS, 0, 3, 1);
    }

    private static GameCommand deploy(CampaignView.Active active, NavigationScreen screen) {
        if (screen == NavigationScreen.COLONY_INFO
                && APOLLO.equals(active.economy().selectedBodyId())) {
            return new GameCommand.DeployMinerStation(APOLLO);
        }
        if (screen == NavigationScreen.STAR_MAP) {
            return APOLLO.equals(active.economy().selectedBodyId())
                    ? new GameCommand.OpenColonyInfo()
                    : new GameCommand.SelectBody(APOLLO);
        }
        return new GameCommand.OpenStarMap();
    }

    private GameCommand collect(CampaignView.Active active, NavigationScreen screen) {
        var fleet = hauler(active).orElseThrow();
        boolean docked = fleet.status() == FleetStatus.DOCKED;
        if (docked && APOLLO.equals(fleet.targetBodyId())) {
            return transfer(active, screen, fleet, false);
        }
        if (docked && HOME.equals(fleet.targetBodyId()) && richestStore(active) < MINIMUM_HAUL_TONNES) {
            return waitForHour(active, screen);
        }
        return travel(active, screen, fleet, APOLLO);
    }

    private GameCommand deliver(CampaignView.Active active, NavigationScreen screen) {
        var fleet = hauler(active).orElseThrow();
        if (fleet.status() == FleetStatus.DOCKED && HOME.equals(fleet.targetBodyId())) {
            return transfer(active, screen, fleet, true);
        }
        return travel(active, screen, fleet, HOME);
    }

    private static GameCommand transfer(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView fleet, boolean toPlanet) {
        if (screen != NavigationScreen.CARGO_MANIFEST) {
            if (screen == NavigationScreen.SHIP_INFO || screen == NavigationScreen.FLEET_CONTROL) {
                return new GameCommand.OpenCargoManifest();
            }
            return new GameCommand.OpenShipInfo();
        }
        var source = toPlanet
                ? fleet.cargoOres()
                : active.economy().body(APOLLO).orElseThrow().ores();
        String ore = richest(source);
        return new GameCommand.TransferCargoOre(fleet.id(), OreKind.fromKey(ore).orElseThrow(), toPlanet, false);
    }

    private static GameCommand travel(
            CampaignView.Active active, NavigationScreen screen, PlayerFleetView fleet, String destination) {
        if (fleet.status() == FleetStatus.IN_TRANSIT) {
            return waitForHour(active, screen);
        }
        boolean arrived = destination.equals(fleet.targetBodyId());
        boolean docked = fleet.status() == FleetStatus.DOCKED;
        if (screen == NavigationScreen.DESTINATION_PICKER) {
            return new GameCommand.OrderFleetMove(fleet.id(), destination);
        }
        if (screen != NavigationScreen.FLEET_CONTROL) {
            return new GameCommand.OpenFleetControl();
        }
        if (docked || arrived) {
            return new GameCommand.ToggleFleetLaunchOrDock(fleet.id());
        }
        return new GameCommand.OpenDestinationPicker();
    }

    private static Optional<PlayerFleetView> hauler(CampaignView.Active active) {
        return active.economy().fleets().playerFleets().stream()
                .filter(fleet -> HAULER.equals(fleet.name()))
                .findFirst();
    }

    private static boolean fitted(CampaignView.Active active) {
        return hauler(active).filter(PlayerFleetView::hasFlightCapableShip).isPresent()
                && stock(active, MINER_STATION) == 0;
    }

    private static boolean outpost(CampaignView.Active active) {
        return active.economy()
                        .body(APOLLO)
                        .filter(body -> body.ownedByPlayer())
                        .isPresent()
                && active.economy().facilities().stream()
                        .anyMatch(facility ->
                                APOLLO.equals(facility.bodyId()) && MINER_STATION.equals(facility.typeId()));
    }

    private static boolean returnedEmpty(CampaignView.Active active) {
        return hauler(active)
                .filter(fleet -> fleet.status() == FleetStatus.DOCKED
                        && HOME.equals(fleet.targetBodyId())
                        && cargoTonnes(fleet.cargoOres()) == 0)
                .isPresent();
    }

    private static long richestStore(CampaignView.Active active) {
        return active.economy()
                .body(APOLLO)
                .map(body -> amount(body.ores(), richest(body.ores())))
                .orElse(0L);
    }

    private static long cargoTonnes(CampaignResources ores) {
        return ORES.stream().mapToLong(kind -> amount(ores, kind)).sum();
    }

    private static String richest(CampaignResources ores) {
        String best = ORES.getFirst();
        for (String kind : ORES) {
            if (amount(ores, kind) > amount(ores, best)) {
                best = kind;
            }
        }
        return best;
    }

    private static long amount(CampaignResources ores, String kind) {
        return switch (kind) {
            case "detoxin" -> ores.detoxin();
            case "energon" -> ores.energon();
            case "kremir" -> ores.kremir();
            case "lepitium" -> ores.lepitium();
            case "raenium" -> ores.raenium();
            case "texon" -> ores.texon();
            default -> throw new IllegalArgumentException(kind);
        };
    }

    private static Optional<BodyEconomyView> apollo(CampaignView.Active active) {
        return active.economy().body(APOLLO);
    }

    private static boolean hasStarterTask(CampaignView.Active active, String bodyId) {
        return active.economy().starterTasks().stream().anyMatch(task -> bodyId.equals(task.bodyId()));
    }

    private static boolean isApolloSustainable(CampaignView.Active active) {
        if (hasStarterTask(active, APOLLO)) {
            return false;
        }
        BodyEconomyView apollo = apollo(active).orElse(null);
        if (apollo == null
                || !apollo.founded()
                || apollo.foodShortage()
                || apollo.housingShortage()
                || apollo.livingCapacity() < apollo.population()
                || apollo.foodCapacity() < apollo.population()) {
            return false;
        }
        boolean hasCommandCentre = false;
        boolean hasWindtrap = false;
        boolean hasMine = false;
        boolean hasHousing = false;
        boolean hasFarm = false;
        for (FacilityView facility : active.economy().facilities()) {
            if (!APOLLO.equals(facility.bodyId())) {
                continue;
            }
            if (facility.column() == SurfaceTerrain.UNPLACED_COORD
                    || facility.row() == SurfaceTerrain.UNPLACED_COORD
                    || facility.remainingWork() > 0
                    || !facility.powered()) {
                return false;
            }
            switch (facility.typeId()) {
                case COMMAND_CENTRE -> hasCommandCentre = true;
                case WINDTRAP -> hasWindtrap = true;
                case MINE -> hasMine = true;
                case HOUSING -> hasHousing = true;
                case FARM -> hasFarm = true;
                default -> {}
            }
        }
        return hasCommandCentre && hasWindtrap && hasMine && hasHousing && hasFarm;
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

    private static int stock(CampaignView.Active active, String item) {
        return active.economy().homeItemStock().getOrDefault(item, 0);
    }

    private static GameCommand waitForHour(CampaignView.Active active, NavigationScreen screen) {
        if (screen == NavigationScreen.COLONISATION) {
            return new GameCommand.CancelColonisation();
        }
        if (screen != NavigationScreen.COMMAND_ROOM) {
            return new GameCommand.ReturnToCommandRoom();
        }
        if (active.opportunityCounter() < 100 && !active.owedHourPending()) {
            return new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED);
        }
        return new GameCommand.AdvanceOpportunity(Phase.WAITING);
    }
}
