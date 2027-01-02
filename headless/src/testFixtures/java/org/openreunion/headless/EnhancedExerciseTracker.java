package org.openreunion.headless;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.openreunion.headless.LiberationPolicyConfig.EnhancedExerciseEvidence;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.StaffRole;
import org.openreunion.preferences.Improvement;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.PersonnelView.CandidateView;
import org.openreunion.session.projection.SessionProjection;

/**
 * Shared deep-copyable tracker and precondition-safe organic driver for {@code v1.1-qual} Enhanced Improvements across
 * Acts 1–6. Uses only public {@link SessionProjection} observations and validates engine preconditions before emitting
 * any command.
 */
final class EnhancedExerciseTracker {
    private static final String HOME = DefenceSupport.HOME;
    private static final String APOLLO = DefenceSupport.APOLLO;
    private static final String PENELOPE = "amnesty.p4.m4";
    private static final String HAULER = DefenceSupport.HAULER;
    private static final String MINER_STATION = DefenceSupport.MINER_STATION;
    private static final String UNIVERSITY = "university";
    private static final String NUCLEAR = DefenceSupport.NUCLEAR_GENERATOR;
    private static final long UNIVERSITY_COST = 53_000L;
    private static final long NUCLEAR_COST = 35_000L;
    private static final long MINER_STATION_COST = 9_700L;
    private static final long QUOTE_PRICE_MAX_RANDOM_CREDITS = 10_000L;
    private static final int PLACEMENT_SLOTS = DefenceSupport.PLACEMENT_COLUMNS * DefenceSupport.PLACEMENT_ROWS;
    private static final int TRADE_ROUTE_TIMEOUT_HOURS = 15_000;
    private static final int MAX_ATTEMPTS = 12;

    private static final int[][][] DEVELOPER_SKILL_CAPS = {
        {{1, 2, 2, 1}, {3, 3, 4, 2}, {5, 7, 6, 5}},
        {{4, 3, 3, 2}, {5, 6, 5, 2}, {9, 9, 9, 9}},
        {{4, 4, 4, 4}, {6, 7, 7, 5}, {9, 9, 9, 9}},
        {{4, 4, 5, 4}, {7, 7, 7, 7}, {9, 9, 9, 9}},
        {{4, 4, 4, 4}, {7, 7, 7, 7}, {9, 9, 9, 9}},
        {{4, 4, 4, 4}, {7, 7, 7, 7}, {9, 9, 9, 9}},
        {{4, 4, 4, 4}, {7, 7, 7, 7}, {9, 9, 9, 9}}
    };

    private int maxConcurrentUniversityCourses;
    private int maxMinerStationsOnOutpost;
    private String stationExpansionBodyId = "";
    private String activeStationFleetId = "";
    private int stationAttempts;
    private boolean stationExhausted;
    private boolean automatedTradeRouteTransferred;
    private String activeTradeRouteFleetId = "";
    private long activeTradeRoutePeakCargo;
    private int tradeRouteStartHour = -1;
    private int tradeRouteAttempts;
    private boolean tradeRouteExhausted;
    private boolean storageAlertObserved;
    private boolean autosaveEnabled;
    private int universityPlacementCell = 6 * DefenceSupport.PLACEMENT_COLUMNS;
    private String universityBuildBodyId = HOME;
    private String pendingFacilityType = "";
    private String pendingFacilityBodyId = "";
    private boolean homeUniversityCellsExhausted;
    private StaffRole pendingCourseRole;
    private int pendingCourseCode;
    private int universityAttempts;
    private boolean universityExhausted;

    EnhancedExerciseTracker() {}

    private EnhancedExerciseTracker(EnhancedExerciseTracker source) {
        this.maxConcurrentUniversityCourses = source.maxConcurrentUniversityCourses;
        this.maxMinerStationsOnOutpost = source.maxMinerStationsOnOutpost;
        this.stationExpansionBodyId = source.stationExpansionBodyId;
        this.activeStationFleetId = source.activeStationFleetId;
        this.stationAttempts = source.stationAttempts;
        this.stationExhausted = source.stationExhausted;
        this.automatedTradeRouteTransferred = source.automatedTradeRouteTransferred;
        this.activeTradeRouteFleetId = source.activeTradeRouteFleetId;
        this.activeTradeRoutePeakCargo = source.activeTradeRoutePeakCargo;
        this.tradeRouteStartHour = source.tradeRouteStartHour;
        this.tradeRouteAttempts = source.tradeRouteAttempts;
        this.tradeRouteExhausted = source.tradeRouteExhausted;
        this.storageAlertObserved = source.storageAlertObserved;
        this.autosaveEnabled = source.autosaveEnabled;
        this.universityPlacementCell = source.universityPlacementCell;
        this.universityBuildBodyId = source.universityBuildBodyId;
        this.pendingFacilityType = source.pendingFacilityType;
        this.pendingFacilityBodyId = source.pendingFacilityBodyId;
        this.homeUniversityCellsExhausted = source.homeUniversityCellsExhausted;
        this.pendingCourseRole = source.pendingCourseRole;
        this.pendingCourseCode = source.pendingCourseCode;
        this.universityAttempts = source.universityAttempts;
        this.universityExhausted = source.universityExhausted;
    }

    /** Returns an independent deep copy preserving all tracked evidence and cursor state. */
    EnhancedExerciseTracker copy() {
        return new EnhancedExerciseTracker(this);
    }

    void observe(SessionProjection projection) {
        if (projection == null) {
            return;
        }
        autosaveEnabled |= projection.improvementSelections().isEnabled(Improvement.AUTOSAVE);
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return;
        }
        if (!storageAlertObserved
                && active.economy().messages().stream().anyMatch(m -> "STORAGE_FULL".equals(m.kind()))) {
            storageAlertObserved = true;
        }
        maxConcurrentUniversityCourses = Math.max(
                maxConcurrentUniversityCourses,
                active.economy().personnel().courses().size());
        if (pendingCourseRole != null
                && active.economy().personnel().courses().stream().anyMatch(c -> c.role() == pendingCourseRole)) {
            pendingCourseRole = null;
            pendingCourseCode = 0;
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
            }
        }
        observeTradeRouteTransfer(active);
    }

    private void observeTradeRouteTransfer(CampaignView.Active active) {
        if (automatedTradeRouteTransferred) {
            return;
        }
        if (activeTradeRouteFleetId.isEmpty()) {
            active.economy().fleets().playerFleets().stream()
                    .filter(EnhancedExerciseTracker::isTradeRouteActive)
                    .findFirst()
                    .ifPresent(routed -> {
                        activeTradeRouteFleetId = routed.id();
                        activeTradeRoutePeakCargo = routed.usedCargoSpaceTonnes();
                        tradeRouteStartHour = active.elapsedHours();
                    });
            return;
        }
        PlayerFleetView routed = active.economy().fleets().playerFleets().stream()
                .filter(f -> activeTradeRouteFleetId.equals(f.id()))
                .findFirst()
                .orElse(null);
        boolean routeActive = isTradeRouteActive(routed);
        if (routed != null && routeActive) {
            long cargo = routed.usedCargoSpaceTonnes();
            activeTradeRoutePeakCargo = Math.max(activeTradeRoutePeakCargo, cargo);
            if (activeTradeRoutePeakCargo > 0L
                    && cargo < activeTradeRoutePeakCargo
                    && HOME.equals(routed.targetBodyId())) {
                automatedTradeRouteTransferred = true;
                clearActiveTradeRoute();
                return;
            }
        }
        if (routed == null
                || !routeActive
                || (tradeRouteStartHour >= 0
                        && active.elapsedHours() - tradeRouteStartHour > TRADE_ROUTE_TIMEOUT_HOURS)) {
            clearActiveTradeRoute();
            tradeRouteExhausted = ++tradeRouteAttempts >= MAX_ATTEMPTS;
        }
    }

    private void clearActiveTradeRoute() {
        activeTradeRouteFleetId = "";
        activeTradeRoutePeakCargo = 0L;
        tradeRouteStartHour = -1;
    }

    /** Returns {@code true} when a spatial refusal advanced the university/nuclear placement cursor. */
    boolean recordCommandOutcome(GameCommand command, CommandOutcome outcome, SessionProjection projection) {
        if (command instanceof GameCommand.PlaceFacility place
                && !pendingFacilityType.isEmpty()
                && pendingFacilityType.equals(place.facilityTypeId())
                && pendingFacilityBodyId.equals(place.bodyId())) {
            if (outcome.status() == CommandStatus.APPLIED) {
                universityPlacementCell = 0;
                clearPendingFacility();
                return false;
            }
            if (outcome.status() == CommandStatus.REJECTED
                    && ApolloSurveyPolicy.isSpatialPlacementRefusal(outcome.detail())) {
                if (universityPlacementCell + 1 < PLACEMENT_SLOTS) {
                    universityPlacementCell++;
                    return true;
                }
                if (UNIVERSITY.equals(pendingFacilityType) && HOME.equals(universityBuildBodyId)) {
                    homeUniversityCellsExhausted = true;
                    universityBuildBodyId = PENELOPE;
                    universityPlacementCell = 0;
                    clearPendingFacility();
                    return true;
                }
                clearPendingFacility();
                universityExhausted = true;
                return false;
            }
            clearPendingFacility();
        }
        if (outcome.status() == CommandStatus.APPLIED) {
            if (command instanceof GameCommand.ConfirmCourseQuote || command instanceof GameCommand.CancelCourseQuote) {
                pendingCourseRole = null;
                pendingCourseCode = 0;
            } else if (command instanceof GameCommand.CreateTradeRoute create
                    && projection.campaign() instanceof CampaignView.Active activeAfter) {
                activeTradeRouteFleetId = create.fleetId();
                activeTradeRoutePeakCargo = 0L;
                tradeRouteStartHour = activeAfter.elapsedHours();
            } else if (command instanceof GameCommand.DeleteTradeRoute delete
                    && delete.fleetId().equals(activeTradeRouteFleetId)) {
                clearActiveTradeRoute();
            }
        }
        return false;
    }

    private void clearPendingFacility() {
        pendingFacilityType = "";
        pendingFacilityBodyId = "";
    }

    EnhancedExerciseEvidence toEvidence() {
        return new EnhancedExerciseEvidence(
                maxConcurrentUniversityCourses,
                maxMinerStationsOnOutpost,
                stationExpansionBodyId,
                automatedTradeRouteTransferred,
                storageAlertObserved,
                autosaveEnabled);
    }

    int maxConcurrentUniversityCourses() {
        return maxConcurrentUniversityCourses;
    }

    int maxMinerStationsOnOutpost() {
        return maxMinerStationsOnOutpost;
    }

    boolean automatedTradeRouteTransferred() {
        return automatedTradeRouteTransferred;
    }

    boolean allOrganicTargetsAchieved(SessionProjection projection) {
        var selections = projection.improvementSelections();
        return (!selections.isEnabled(Improvement.UNIVERSITY_COURSES) || maxConcurrentUniversityCourses >= 2)
                && (!selections.isEnabled(Improvement.STATION_EXPANSION) || maxMinerStationsOnOutpost >= 2)
                && (!selections.isEnabled(Improvement.TRADE_ROUTES) || automatedTradeRouteTransferred);
    }

    boolean isFleetReserved(String fleetId) {
        return (fleetId.equals(activeTradeRouteFleetId) && !automatedTradeRouteTransferred)
                || (fleetId.equals(activeStationFleetId) && maxMinerStationsOnOutpost < 2 && !stationExhausted);
    }

    static boolean isTradeRouteActive(PlayerFleetView fleet) {
        return fleet != null && fleet.tradeRoute() instanceof TradeRouteAssignment.Active;
    }

    static int countFinishedPoweredUniversities(CampaignView.Active active) {
        int count = 0;
        for (var facility : active.economy().facilities()) {
            if (UNIVERSITY.equals(facility.typeId()) && facility.remainingWork() == 0 && facility.powered()) {
                count++;
            }
        }
        return count;
    }

    static int universityCapacity(SessionProjection projection, CampaignView.Active active) {
        return projection.improvementSelections().isEnabled(Improvement.UNIVERSITY_COURSES)
                ? countFinishedPoweredUniversities(active)
                : 1;
    }

    static int incumbentGrade(PersonnelView personnel, StaffRole role) {
        String incumbentId = personnel.appointments().get(role);
        if (incumbentId == null) {
            return 0;
        }
        for (CandidateView candidate : personnel.candidates()) {
            if (incumbentId.equals(candidate.id())) {
                return candidate.grade();
            }
        }
        return 0;
    }

    static boolean canDeveloperBenefitFromCourse(
            int courseNumber, int storyGrade, int candidateGrade, Map<ResearchDiscipline, Integer> skills) {
        int stage = Math.min(Math.max(0, storyGrade), DEVELOPER_SKILL_CAPS.length - 1);
        int[] caps = DEVELOPER_SKILL_CAPS[stage][Math.min(Math.max(1, candidateGrade), 3) - 1];
        int maths = skills.getOrDefault(ResearchDiscipline.MATHEMATICS, 0);
        int phys = skills.getOrDefault(ResearchDiscipline.PHYSICS, 0);
        int elec = skills.getOrDefault(ResearchDiscipline.ELECTRONICS, 0);
        int ai = skills.getOrDefault(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 0);
        return switch (courseNumber) {
            case 1 -> maths < caps[0] || phys < caps[1];
            case 2 -> phys < caps[1] || elec < caps[2];
            case 3 -> maths < caps[0] || elec < caps[2];
            case 4 -> ai < caps[3];
            default -> false;
        };
    }

    /** Checks every engine precondition of {@code PersonnelState.checkEligibility} from public observations. */
    static boolean canRequestCourseQuote(
            SessionProjection projection, CampaignView.Active active, StaffRole role, int developerCourse) {
        var personnel = active.economy().personnel();
        String hiredId = personnel.appointments().get(role);
        if (hiredId == null || personnel.courses().stream().anyMatch(c -> c.role() == role)) {
            return false;
        }
        CandidateView hired = personnel.candidates().stream()
                .filter(c -> hiredId.equals(c.id()))
                .findFirst()
                .orElse(null);
        if (hired == null || hired.away()) {
            return false;
        }
        if (role != StaffRole.DEVELOPER && hired.experience() >= hired.experienceCap()) {
            return false;
        }
        int capacity = universityCapacity(projection, active);
        if (capacity <= 0 || personnel.courses().size() >= capacity) {
            return false;
        }
        return role != StaffRole.DEVELOPER
                || canDeveloperBenefitFromCourse(
                        developerCourse, active.storyGrade(), hired.grade(), personnel.developerSkills());
    }

    static int countCarriedMinerStations(PlayerFleetView fleet) {
        int total = 0;
        for (int slot = 0; slot < 4; slot++) {
            total += DefenceSupport.fleetAttachmentCount(fleet, 0, slot, 3);
        }
        return total;
    }

    /**
     * Completes any in-flight overlay opened by this tracker (Trade Route picker, tracker Course Quote, or Apollo
     * {@code miner-station} manufacturing editor) so sibling helpers never cancel them.
     */
    GameCommand finishPendingEnhancedOverlay(
            SessionProjection projection, CampaignView.Active active, NavigationScreen screen) {
        if (screen == NavigationScreen.DESTINATION_PICKER
                && active.economy().fleets().destinationPicker() instanceof DestinationPickerView.Open picker
                && picker.mode() == DestinationPickerMode.TRADE_ROUTE) {
            return finishTradeRoutePicker(projection, active, picker.fleetId());
        }
        if (pendingCourseRole != null
                && active.economy().personnel().activeQuote() instanceof ActiveCourseQuoteView.Quoted quote) {
            return handleCourseQuote(active, screen, quote);
        }
        if (active.economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open editor
                && MINER_STATION.equals(editor.recipeId())
                && maxMinerStationsOnOutpost < 2
                && !stationExhausted) {
            return finishMinerStationEditor(editor);
        }
        return null;
    }

    private GameCommand finishTradeRoutePicker(
            SessionProjection projection, CampaignView.Active active, String fleetId) {
        if (projection.improvementSelections().isEnabled(Improvement.TRADE_ROUTES)
                && !automatedTradeRouteTransferred
                && !tradeRouteExhausted
                && apolloHasUnloadableOre(active)) {
            return new GameCommand.CreateTradeRoute(fleetId, List.of(HOME, APOLLO));
        }
        return new GameCommand.CancelDestinationPicker();
    }

    private GameCommand handleCourseQuote(
            CampaignView.Active active, NavigationScreen screen, ActiveCourseQuoteView.Quoted quote) {
        if (quote.role() != pendingCourseRole
                || (quote.role() == StaffRole.DEVELOPER && quote.developerCourse() != pendingCourseCode)) {
            return null;
        }
        if (active.resources().credits() < quote.price()) {
            return screen == NavigationScreen.PERSONNEL
                    ? new GameCommand.CancelCourseQuote()
                    : new GameCommand.OpenPersonnel();
        }
        return screen == NavigationScreen.PERSONNEL
                ? new GameCommand.ConfirmCourseQuote()
                : new GameCommand.OpenPersonnel();
    }

    private GameCommand finishMinerStationEditor(ActiveManufacturingEditorView.Open editor) {
        int cap = Math.min(editor.existingQueue() + 1, editor.maxQuantity());
        boolean blocked = editor.creditsExceededOnLastAdjust()
                || !editor.shortOresOnLastAdjust().isEmpty();
        if (!blocked && editor.stagedQuantity() < cap) {
            return new GameCommand.AdjustManufacturingQuantity(1);
        }
        if (editor.stagedQuantity() > 0) {
            return new GameCommand.ConfirmManufacturingOrder();
        }
        if (++stationAttempts >= MAX_ATTEMPTS) {
            activeStationFleetId = "";
            stationExhausted = true;
        }
        return new GameCommand.CancelManufacturingOrder();
    }

    GameCommand maybeExpandApolloMinerStation(
            SessionProjection projection, CampaignView.Active active, NavigationScreen screen, long minCredits) {
        if (!projection.improvementSelections().isEnabled(Improvement.STATION_EXPANSION)
                || maxMinerStationsOnOutpost >= 2
                || stationExhausted
                || !DefenceSupport.done(active, MINER_STATION)) {
            return null;
        }
        BodyEconomyView apollo = DefenceSupport.body(active, APOLLO).orElse(null);
        if (apollo == null
                || !apollo.ownedByPlayer()
                || apollo.founded()
                || apollo.foundingPending()
                || apollo.deployedDroids() != 1) {
            return null;
        }
        PlayerFleetView hauler = DefenceSupport.findFleet(active, HAULER).orElse(null);
        if (hauler == null || !hauler.hasFlightCapableShip() || isTradeRouteActive(hauler)) {
            return null;
        }
        // Branch 1: already carrying a miner station -> fly to Apollo and deploy immediately.
        if (countCarriedMinerStations(hauler) > 0) {
            activeStationFleetId = hauler.id();
            if (DefenceSupport.isInTransit(hauler)) {
                return null;
            }
            if (!APOLLO.equals(hauler.targetBodyId())) {
                return DefenceSupport.travelToBody(active, screen, hauler, APOLLO);
            }
            GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
            if (cleared != null) {
                return cleared;
            }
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
        // Branch 2: station already manufactured in Home stock -> recall, dock, and load Hauler (zero ping-pong).
        if (DefenceSupport.stock(active, MINER_STATION) > 0) {
            activeStationFleetId = hauler.id();
            if (DefenceSupport.isInTransit(hauler)) {
                return null;
            }
            if (!HOME.equals(hauler.targetBodyId())) {
                return DefenceSupport.travelToBody(active, screen, hauler, HOME);
            }
            if (hauler.status() != FleetStatus.DOCKED) {
                return PaidIntelligencePolicy.toggleLaunchOrDock(active, screen, hauler.id());
            }
            int shipSlot = findTradeShipSlot(hauler);
            if (shipSlot < 0) {
                activeStationFleetId = "";
                stationExhausted = true;
                return null;
            }
            GameCommand nav = DefenceSupport.navigateToGroupComposition(active, screen, hauler.id());
            return nav != null
                    ? nav
                    : new GameCommand.AdjustGroupAttachment(
                            hauler.id(), FleetEquipmentCategory.TRADE_SHIPS, shipSlot, 3, 1);
        }
        // Branch 3: queue one miner station when affordable without touching Hauler.
        if (DefenceSupport.queue(active, MINER_STATION) == 0
                && active.resources().credits() >= Math.max(minCredits, MINER_STATION_COST)
                && PaidIntelligencePolicy.hasResources(active, MINER_STATION_COST, 1_500, 1_024, 333, 212, 0, 0)) {
            activeStationFleetId = hauler.id();
            return PaidIntelligencePolicy.manufactureItem(active, screen, MINER_STATION, 1, MINER_STATION_COST);
        }
        // Branch 4: station not ready yet -> release Hauler so Raenium hauling continues uninterrupted.
        activeStationFleetId = "";
        return null;
    }

    GameCommand maybeStartApolloTradeRoute(
            SessionProjection projection, CampaignView.Active active, NavigationScreen screen) {
        if (!projection.improvementSelections().isEnabled(Improvement.TRADE_ROUTES)
                || automatedTradeRouteTransferred
                || tradeRouteExhausted
                || !activeTradeRouteFleetId.isEmpty()) {
            return null;
        }
        if (projection.improvementSelections().isEnabled(Improvement.STATION_EXPANSION)
                && maxMinerStationsOnOutpost < 2
                && !stationExhausted) {
            return null;
        }
        PlayerFleetView hauler = DefenceSupport.findFleet(active, HAULER).orElse(null);
        if (hauler == null
                || hauler.kind() != FleetKind.TRADE
                || !hauler.hasFlightCapableShip()
                || DefenceSupport.isInTransit(hauler)
                || countCarriedMinerStations(hauler) > 0
                || !(hauler.tradeRoute() instanceof TradeRouteAssignment.None)
                || (hauler.cargoCapacityTonnes() - hauler.usedCargoSpaceTonnes() <= 0L
                        && hauler.usedCargoSpaceTonnes() <= 0L)
                || !apolloHasUnloadableOre(active)) {
            return null;
        }
        GameCommand cleared = DefenceSupport.clearEditorOrPickerOverlays(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen == NavigationScreen.GROUP_COMPOSITION
                && active.economy().fleets().activeListMode() == FleetListMode.MOBILE
                && hauler.id().equals(active.economy().fleets().selectedMobileFleetId())) {
            return new GameCommand.OpenTradeRouteBuilder();
        }
        return DefenceSupport.navigateToGroupComposition(active, screen, hauler.id());
    }

    boolean isSavingForConcurrentCourses(SessionProjection projection, CampaignView.Active active) {
        if (!projection.improvementSelections().isEnabled(Improvement.UNIVERSITY_COURSES)
                || maxConcurrentUniversityCourses >= 2
                || universityExhausted
                || universityAttempts >= MAX_ATTEMPTS) {
            return false;
        }
        if (countFinishedPoweredUniversities(active) < 2) {
            return true;
        }
        int activeCourses = active.economy().personnel().courses().size();
        List<CourseChoice> eligible = listEligibleCoursesCheapestFirst(projection, active);
        return (activeCourses == 0 && eligible.size() >= 2) || (activeCourses == 1 && !eligible.isEmpty());
    }

    GameCommand maybeRunConcurrentUniversityCourse(
            SessionProjection projection, CampaignView.Active active, NavigationScreen screen, long buildMinCredits) {
        if (!projection.improvementSelections().isEnabled(Improvement.UNIVERSITY_COURSES)
                || maxConcurrentUniversityCourses >= 2
                || universityExhausted) {
            return null;
        }
        if (countFinishedPoweredUniversities(active) < 2) {
            return ensureSecondUniversity(active, screen, buildMinCredits);
        }
        int activeCourses = active.economy().personnel().courses().size();
        if (activeCourses >= 2) {
            return null;
        }
        if (universityAttempts >= MAX_ATTEMPTS) {
            universityExhausted = true;
            return null;
        }
        List<CourseChoice> eligible = listEligibleCoursesCheapestFirst(projection, active);
        if (eligible.isEmpty()) {
            return null;
        }
        if (activeCourses == 0) {
            if (eligible.size() < 2) {
                return null;
            }
            long requiredCredits = maxCoursePrice(active, eligible.get(0).role())
                    + maxCoursePrice(active, eligible.get(1).role());
            if (active.resources().credits() < requiredCredits) {
                return null;
            }
        } else if (activeCourses == 1) {
            if (active.resources().credits()
                    < maxCoursePrice(active, eligible.get(0).role())) {
                return null;
            }
        }
        CourseChoice choice = eligible.get(0);
        GameCommand cleared = DefenceSupport.clearBlockingOverlay(active, screen);
        if (cleared != null) {
            return cleared;
        }
        if (screen != NavigationScreen.PERSONNEL) {
            return new GameCommand.OpenPersonnel();
        }
        pendingCourseRole = choice.role();
        pendingCourseCode = choice.developerCourse();
        universityAttempts++;
        return new GameCommand.RequestCourseQuote(choice.role(), choice.developerCourse());
    }

    private static long maxCoursePrice(CampaignView.Active active, StaffRole role) {
        PersonnelView personnel = active.economy().personnel();
        String hiredId = personnel.appointments().get(role);
        if (hiredId == null) {
            return Long.MAX_VALUE;
        }
        for (CandidateView candidate : personnel.candidates()) {
            if (hiredId.equals(candidate.id())) {
                return candidate.experience() * 1_000L + QUOTE_PRICE_MAX_RANDOM_CREDITS;
            }
        }
        return Long.MAX_VALUE;
    }

    private GameCommand ensureSecondUniversity(CampaignView.Active active, NavigationScreen screen, long minCredits) {
        String unpoweredBody = active.economy().facilities().stream()
                .filter(f -> UNIVERSITY.equals(f.typeId())
                        && f.remainingWork() == 0
                        && !f.powered()
                        && (HOME.equals(f.bodyId()) || PENELOPE.equals(f.bodyId())))
                .map(f -> f.bodyId())
                .findFirst()
                .orElse(null);
        if (unpoweredBody != null) {
            if (!DefenceSupport.hasFacilityQueuedOrBuilt(active, unpoweredBody, NUCLEAR, true)
                    && active.resources().credits() >= NUCLEAR_COST) {
                return placeFacilityOnBody(active, screen, unpoweredBody, NUCLEAR);
            }
            return null;
        }
        if (active.economy().facilities().stream()
                .anyMatch(f -> UNIVERSITY.equals(f.typeId()) && f.remainingWork() > 0)) {
            return null;
        }
        if (active.resources().credits() >= Math.max(minCredits, UNIVERSITY_COST)) {
            BodyEconomyView penelope = DefenceSupport.body(active, PENELOPE).orElse(null);
            universityBuildBodyId =
                    homeUniversityCellsExhausted && penelope != null && penelope.ownedByPlayer() && penelope.founded()
                            ? PENELOPE
                            : HOME;
            return placeFacilityOnBody(active, screen, universityBuildBodyId, UNIVERSITY);
        }
        return null;
    }

    private GameCommand placeFacilityOnBody(
            CampaignView.Active active, NavigationScreen screen, String bodyId, String facilityType) {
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
        int cell = universityPlacementCell % PLACEMENT_SLOTS;
        pendingFacilityType = facilityType;
        pendingFacilityBodyId = bodyId;
        return new GameCommand.PlaceFacility(
                facilityType,
                bodyId,
                cell % DefenceSupport.PLACEMENT_COLUMNS + 1,
                cell / DefenceSupport.PLACEMENT_COLUMNS + 1,
                false);
    }

    private List<CourseChoice> listEligibleCoursesCheapestFirst(
            SessionProjection projection, CampaignView.Active active) {
        var eligible = new ArrayList<CourseChoice>();
        for (StaffRole role : List.of(StaffRole.BUILDER, StaffRole.FIGHTER, StaffRole.PILOT)) {
            if (canRequestCourseQuote(projection, active, role, 0)) {
                eligible.add(new CourseChoice(role, 0));
            }
        }
        if (active.economy().research().activeInventionId().isEmpty()) {
            int code = pickDeveloperCourse(projection, active);
            if (code > 0) {
                eligible.add(new CourseChoice(StaffRole.DEVELOPER, code));
            }
        }
        eligible.sort(Comparator.comparingLong((CourseChoice c) -> maxCoursePrice(active, c.role()))
                .thenComparingInt(c -> c.role() == StaffRole.DEVELOPER ? 1 : 0));
        return eligible;
    }

    private int pickDeveloperCourse(SessionProjection projection, CampaignView.Active active) {
        for (int courseCode = 1; courseCode <= 4; courseCode++) {
            if (canRequestCourseQuote(projection, active, StaffRole.DEVELOPER, courseCode)) {
                return courseCode;
            }
        }
        return 0;
    }

    private static int findTradeShipSlot(PlayerFleetView fleet) {
        for (int slot = 0; slot < 4; slot++) {
            if (DefenceSupport.fleetUnitCount(fleet, 0, slot) > 0) {
                return slot;
            }
        }
        return -1;
    }

    private static boolean apolloHasUnloadableOre(CampaignView.Active active) {
        BodyEconomyView apollo = DefenceSupport.body(active, APOLLO).orElse(null);
        BodyEconomyView home = DefenceSupport.body(active, HOME).orElse(null);
        if (apollo == null || !apollo.ownedByPlayer() || home == null) {
            return false;
        }
        long cap = home.storageCapacityPerOre();
        CampaignResources m = apollo.ores();
        CampaignResources h = home.ores();
        return (m.detoxin() >= 100 && h.detoxin() + 100L < cap)
                || (m.energon() >= 100 && h.energon() + 100L < cap)
                || (m.kremir() >= 100 && h.kremir() + 100L < cap)
                || (m.lepitium() >= 100 && h.lepitium() + 100L < cap)
                || (m.raenium() >= 100 && h.raenium() + 100L < cap)
                || (m.texon() >= 100 && h.texon() + 100L < cap);
    }

    private record CourseChoice(StaffRole role, int developerCourse) {}
}
