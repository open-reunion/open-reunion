package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.ui.screen.fleet.FleetInlineTextFilter;

/**
 * Isolated transient desktop presentation state for Ship Info, Fleet Control, Cargo Manifest, Destination Picker, New
 * Fleet Group, and Group Composition.
 *
 * <p>Uses a disposable {@link SplittableRandom} exclusively for cockpit instrument animations and the procedural travel
 * starfield so rendering never touches the authoritative gameplay RNG stream.
 */
final class FleetUiState {
    static final int STAR_COUNT = CockpitStarfield.STAR_COUNT;
    private static final PlanetPictureAsset ORBIT_PIC = PlanetPictureAsset.largeGlobe(0);
    private static final int[] MOVE_GAUGE_SEQUENCE = {1, 2, 3, 4, 3, 2, 1};
    private static final int LAUNCH_TAIL_START = 97;
    private static final int[][] LAUNCH_TAIL = {
        {10, 4}, {10, 4}, {9, 4}, {8, 4}, {8, 4}, {7, 4},
        {6, 3}, {6, 3}, {5, 2}, {5, 2}, {4, 1}, {4, 1},
        {3, 1}, {3, 1}, {3, 1}, {2, 1}, {2, 1}, {2, 1},
        {1, 1}, {1, 1}, {1, 1}, {1, 1}
    };
    private static final int DOCK_TAIL_START = 106;
    private static final int[][] DOCK_TAIL = {{42, 3}, {41, 2}, {42, 2}, {43, 1}, {42, 1}, {43, 1}};

    enum LaunchDockKind {
        NONE,
        LAUNCHING,
        DOCKING
    }

    record LaunchDockFrame(
            PlanetPictureAsset viewportPic,
            int rowOffset,
            int dockDoorFrame,
            int viewportWhitenLevel,
            int cockpitWhitenLevel) {
        LaunchDockFrame {
            Objects.requireNonNull(viewportPic, "viewportPic");
        }

        String viewportPicPath() {
            return viewportPic.canonicalRelativePath();
        }
    }

    static final int STARFIELD_WIDTH = CockpitStarfield.WIDTH;
    static final int STARFIELD_HEIGHT = CockpitStarfield.HEIGHT;
    private static final int HYPERSPACE_EXIT_MIDPOINT_STEP = 16;
    private static final int HYPERSPACE_EXIT_MAX_STEP = 31;

    private final SplittableRandom visualRandom = new SplittableRandom(0x5A17_9F11L);
    private final CockpitStarfield starfield;
    private PlayerFleetView watchedRoute;
    private boolean automatedMotion;
    private String lastFleetControlId = "";
    private int lastFleetControlStatus = -1;
    private int hyperspaceExitFlashStep;
    private final boolean[] statusLightsOn = new boolean[6];

    private int blinkCounter;
    private int blinkLightFrame;
    private int spinnerCounter;
    private int moveGaugeStepTicks;
    private LaunchDockKind launchDockKind = LaunchDockKind.NONE;
    private PlanetPictureAsset launchDockSurfacePic = PlanetPictureAsset.largeGlobe(1);
    private int launchDockStep;

    private boolean newGroupNameActive;
    private String newGroupDraftName = "New Group";
    private boolean groupRenameActive;
    private String groupRenameDraftName = "";
    private FleetEquipmentCategory compositionCategory = FleetEquipmentCategory.SPACE_SHIPS;
    private boolean planetForceMode;
    private String syncedGroupKey = "";

    private int destinationBlinkTimer = 20;
    private String savedPickerSystemId = "amnesty";
    private String savedPickerZoomBodyId = "";
    private boolean hasSavedPickerReturnZoom;
    private List<String> tradeRouteDraftStops = List.of();
    private boolean tradeRoutesEnabled;
    private int cargoFlashRow;
    private int cargoFlashTicks;

    record FleetVisualSnapshot(
            int blinkLightFrame,
            int spinnerFrame,
            int lightsMask,
            int starStepTick,
            int moveGaugeFrame,
            int dockDoorFrame,
            LaunchDockKind launchDockKind,
            int launchDockStep,
            boolean newGroupNameActive,
            String newGroupDraftName,
            boolean groupRenameActive,
            String groupRenameDraftName,
            FleetEquipmentCategory compositionCategory,
            boolean planetForceMode,
            boolean destinationBlinkVisible,
            List<String> tradeRouteDraftStops,
            int cargoFlashRow,
            int hyperspaceExitFlashStep) {
        FleetVisualSnapshot {
            tradeRouteDraftStops = List.copyOf(tradeRouteDraftStops);
        }
    }

    FleetUiState() {
        starfield = new CockpitStarfield(visualRandom);
        resetUiFields();
    }

    FleetVisualSnapshot snapshot() {
        int mask = 0;
        for (int i = 0; i < statusLightsOn.length; i++) {
            if (statusLightsOn[i]) {
                mask |= (1 << i);
            }
        }
        return new FleetVisualSnapshot(
                blinkLightFrame,
                spinnerFrameIndex(),
                mask,
                starfield.stepTick(),
                moveGaugeFrame(),
                dockDoorFrame(),
                launchDockKind,
                launchDockStep,
                newGroupNameActive,
                newGroupDraftName,
                groupRenameActive,
                groupRenameDraftName,
                compositionCategory,
                planetForceMode,
                isDestinationBlinkBarsVisible(),
                tradeRouteDraftStops,
                cargoFlashTicks > 0 ? cargoFlashRow : 0,
                hyperspaceExitFlashStep);
    }

    void resetAll() {
        starfield.reset();
        resetUiFields();
    }

    private void resetUiFields() {
        watchedRoute = null;
        Arrays.fill(statusLightsOn, false);
        blinkCounter = 0;
        blinkLightFrame = 0;
        spinnerCounter = 0;
        lastFleetControlId = "";
        lastFleetControlStatus = -1;
        hyperspaceExitFlashStep = 0;
        moveGaugeStepTicks = 0;
        clearLaunchDockAnimation();
        newGroupNameActive = false;
        newGroupDraftName = "New Group";
        groupRenameActive = false;
        groupRenameDraftName = "";
        compositionCategory = FleetEquipmentCategory.SPACE_SHIPS;
        planetForceMode = false;
        syncedGroupKey = "";
        destinationBlinkTimer = 20;
        savedPickerSystemId = "amnesty";
        savedPickerZoomBodyId = "";
        hasSavedPickerReturnZoom = false;
        tradeRouteDraftStops = List.of();
        tradeRoutesEnabled = false;
        cargoFlashRow = 0;
        cargoFlashTicks = 0;
    }

    List<String> tradeRouteDraftStops() {
        return tradeRouteDraftStops;
    }

    boolean addTradeRouteDraftStop(String bodyId) {
        Objects.requireNonNull(bodyId, "bodyId");
        if (tradeRouteDraftStops.size() >= 5 || tradeRouteDraftStops.contains(bodyId)) {
            return false;
        }
        var updated = new ArrayList<String>(tradeRouteDraftStops.size() + 1);
        updated.addAll(tradeRouteDraftStops);
        updated.add(bodyId);
        tradeRouteDraftStops = List.copyOf(updated);
        return true;
    }

    boolean undoTradeRouteDraftStop() {
        int size = tradeRouteDraftStops.size();
        if (size == 0) {
            return false;
        }
        tradeRouteDraftStops = size == 1 ? List.of() : List.copyOf(tradeRouteDraftStops.subList(0, size - 1));
        return true;
    }

    void clearTradeRouteDraft() {
        tradeRouteDraftStops = List.of();
    }

    boolean isTradeRoutesEnabled() {
        return tradeRoutesEnabled;
    }

    void setTradeRoutesEnabled(boolean tradeRoutesEnabled) {
        this.tradeRoutesEnabled = tradeRoutesEnabled;
    }

    void savePickerReturnZoom(SurveyUiState survey) {
        this.savedPickerSystemId = survey.starMapSystemId();
        this.savedPickerZoomBodyId = survey.starMapZoomedBodyId();
        this.hasSavedPickerReturnZoom = true;
    }

    void restorePickerReturnZoom(SurveyUiState survey) {
        if (!hasSavedPickerReturnZoom) {
            return;
        }
        survey.setStarMapSystemId(savedPickerSystemId);
        survey.setStarMapZoomedBodyId(savedPickerZoomBodyId);
        hasSavedPickerReturnZoom = false;
    }

    void clearDestroyedAntaresZoom() {
        if (savedPickerZoomBodyId.startsWith("antares.")) {
            savedPickerZoomBodyId = "";
        }
    }

    void syncWithProjection(
            NavigationScreen previousScreen, NavigationScreen currentScreen, SessionProjection projection) {
        syncWithProjection(previousScreen, currentScreen, projection, false);
    }

    void syncWithProjection(
            NavigationScreen previousScreen,
            NavigationScreen currentScreen,
            SessionProjection projection,
            boolean blockingModal) {
        if (currentScreen != NavigationScreen.NEW_FLEET_GROUP) {
            newGroupNameActive = false;
        }
        if (currentScreen != NavigationScreen.GROUP_COMPOSITION) {
            groupRenameActive = false;
            planetForceMode = false;
        } else if (previousScreen != NavigationScreen.GROUP_COMPOSITION) {
            planetForceMode = previousScreen == NavigationScreen.COLONY_SURFACE;
        }
        if (currentScreen != NavigationScreen.FLEET_CONTROL) {
            clearLaunchDockAnimation();
            lastFleetControlId = "";
            lastFleetControlStatus = -1;
            hyperspaceExitFlashStep = 0;
        }
        if (currentScreen != NavigationScreen.DESTINATION_PICKER) {
            clearTradeRouteDraft();
        } else if (previousScreen != NavigationScreen.DESTINATION_PICKER) {
            restartDestinationPrompt();
            clearTradeRouteDraft();
        }

        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return;
        }
        FleetRosterView fleets = active.economy().fleets();
        if (currentScreen == NavigationScreen.FLEET_CONTROL) {
            syncFleetControlVisualState(previousScreen, fleets, blockingModal);
        }

        if (currentScreen == NavigationScreen.NEW_FLEET_GROUP) {
            if (previousScreen != NavigationScreen.NEW_FLEET_GROUP) {
                newGroupNameActive = true;
                String initial =
                        fleets.newFleetEditor() instanceof NewFleetEditorView.Open open ? open.name() : "New Group";
                newGroupDraftName = FleetInlineTextFilter.sanitise(initial, FleetInlineTextFilter.MAX_CREATE_LENGTH);
            }
            return;
        }

        String nextGroupKey = buildSelectedGroupKey(active);
        if (!nextGroupKey.equals(syncedGroupKey)) {
            syncedGroupKey = nextGroupKey;
            groupRenameActive = false;
            compositionCategory = defaultCategoryForSelection(active);
        } else {
            compositionCategory = clampCategoryForSelection(active, compositionCategory);
        }

        if (currentScreen == NavigationScreen.GROUP_COMPOSITION) {
            if (fleets.groupRenameActive() && !groupRenameActive) {
                groupRenameActive = true;
                groupRenameDraftName = FleetInlineTextFilter.sanitise(
                        selectedGroupDisplayName(active), FleetInlineTextFilter.MAX_RENAME_LENGTH);
            } else if (!fleets.groupRenameActive() && groupRenameActive) {
                groupRenameActive = false;
            }
        }
    }

    void tick60Hz(NavigationScreen screen, SessionProjection projection) {
        tick60Hz(screen, projection, false);
    }

    void tick60Hz(NavigationScreen screen, SessionProjection projection, boolean blockingModal) {
        if (screen == NavigationScreen.FLEET_CONTROL) {
            tickCockpitLightsAndSpinner();
            if (!blockingModal) {
                boolean reachedFlashMidpoint = advanceHyperspaceExitFlash();
                PlayerFleetView inTransitFleet = selectedInTransitFleet(projection);
                advanceStarfieldOnTick(inTransitFleet, reachedFlashMidpoint);
            }
            if (moveGaugeStepTicks > 0) {
                moveGaugeStepTicks++;
                if ((moveGaugeStepTicks - 1) / 2 >= MOVE_GAUGE_SEQUENCE.length) {
                    moveGaugeStepTicks = 0;
                }
            }
            if (launchDockKind != LaunchDockKind.NONE) {
                launchDockStep++;
                int totalSteps = launchDockKind == LaunchDockKind.LAUNCHING
                        ? LAUNCH_TAIL_START + LAUNCH_TAIL.length
                        : DOCK_TAIL_START + DOCK_TAIL.length;
                if (launchDockStep >= totalSteps) {
                    clearLaunchDockAnimation();
                }
            }
        }
        if (screen == NavigationScreen.DESTINATION_PICKER) {
            destinationBlinkTimer = destinationBlinkTimer == 0 ? 20 : destinationBlinkTimer - 1;
        }
        if (cargoFlashTicks > 0) {
            cargoFlashTicks--;
            if (cargoFlashTicks == 0) {
                cargoFlashRow = 0;
            }
        }
    }

    boolean isInlineTextActive(NavigationScreen screen) {
        return (screen == NavigationScreen.NEW_FLEET_GROUP && newGroupNameActive)
                || (screen == NavigationScreen.GROUP_COMPOSITION && groupRenameActive);
    }

    boolean isNewGroupNameEditing() {
        return newGroupNameActive;
    }

    String newGroupDraftName() {
        return newGroupDraftName;
    }

    void activateNewGroupNameEdit() {
        newGroupNameActive = true;
    }

    boolean isGroupRenameActive() {
        return groupRenameActive;
    }

    String groupRenameDraftName() {
        return groupRenameDraftName;
    }

    void activateGroupRename(String currentName) {
        groupRenameActive = true;
        groupRenameDraftName = FleetInlineTextFilter.sanitise(
                currentName == null ? "" : currentName, FleetInlineTextFilter.MAX_RENAME_LENGTH);
    }

    void clearGroupRename() {
        groupRenameActive = false;
    }

    void appendInlineChar(NavigationScreen screen, char ch) {
        if (screen == NavigationScreen.NEW_FLEET_GROUP && newGroupNameActive) {
            newGroupDraftName =
                    FleetInlineTextFilter.appendChar(newGroupDraftName, ch, FleetInlineTextFilter.MAX_CREATE_LENGTH);
        } else if (screen == NavigationScreen.GROUP_COMPOSITION && groupRenameActive) {
            groupRenameDraftName =
                    FleetInlineTextFilter.appendChar(groupRenameDraftName, ch, FleetInlineTextFilter.MAX_RENAME_LENGTH);
        }
    }

    void backspaceInlineChar(NavigationScreen screen) {
        if (screen == NavigationScreen.NEW_FLEET_GROUP && newGroupNameActive) {
            newGroupDraftName = FleetInlineTextFilter.backspace(newGroupDraftName);
        } else if (screen == NavigationScreen.GROUP_COMPOSITION && groupRenameActive) {
            groupRenameDraftName = FleetInlineTextFilter.backspace(groupRenameDraftName);
        }
    }

    FleetEquipmentCategory compositionCategory() {
        return compositionCategory;
    }

    void pageCompositionCategory(CampaignView.Active active, int delta) {
        List<FleetEquipmentCategory> allowed = allowedCategoriesForSelection(active);
        if (allowed.isEmpty()) {
            compositionCategory = FleetEquipmentCategory.SPACE_SHIPS;
            return;
        }
        int idx = allowed.indexOf(compositionCategory);
        if (idx < 0) {
            compositionCategory = allowed.getFirst();
            return;
        }
        int nextIdx = Math.clamp(idx + delta, 0, allowed.size() - 1);
        compositionCategory = allowed.get(nextIdx);
    }

    boolean isPlanetForceMode() {
        return planetForceMode;
    }

    int blinkLightFrame() {
        return blinkLightFrame;
    }

    int spinnerFrameIndex() {
        return (spinnerCounter / 8) % 4;
    }

    boolean isStatusLightOn(int index0To5) {
        return statusLightsOn[Math.clamp(index0To5, 0, statusLightsOn.length - 1)];
    }

    int moveGaugeFrame() {
        if (moveGaugeStepTicks <= 0) {
            return 0;
        }
        int idx = (moveGaugeStepTicks - 1) / 2;
        return idx < MOVE_GAUGE_SEQUENCE.length ? MOVE_GAUGE_SEQUENCE[idx] : 0;
    }

    int dockDoorFrame() {
        return launchDockKind == LaunchDockKind.NONE ? 0 : launchDockFrame().dockDoorFrame();
    }

    boolean isLaunchDockAnimating() {
        return launchDockKind != LaunchDockKind.NONE;
    }

    LaunchDockKind launchDockKind() {
        return launchDockKind;
    }

    LaunchDockFrame launchDockFrame() {
        return switch (launchDockKind) {
            case LAUNCHING -> computeLaunchFrame(launchDockStep);
            case DOCKING -> computeDockingFrame(launchDockStep);
            case NONE -> new LaunchDockFrame(ORBIT_PIC, 0, 0, 15, 15);
        };
    }

    void triggerMoveGaugeAnimation() {
        moveGaugeStepTicks = 1;
    }

    void startLaunchAnimation(PlanetPictureAsset surfacePic) {
        launchDockSurfacePic = Objects.requireNonNull(surfacePic, "surfacePic");
        launchDockKind = LaunchDockKind.LAUNCHING;
        launchDockStep = 0;
    }

    void startDockingAnimation(PlanetPictureAsset surfacePic) {
        launchDockSurfacePic = Objects.requireNonNull(surfacePic, "surfacePic");
        launchDockKind = LaunchDockKind.DOCKING;
        launchDockStep = 0;
    }

    // Observe each projection, including intermediate hours consumed in one display frame.
    LaunchDockKind observeRoute(SessionProjection projection, DefinitionCatalogue catalogue, boolean blocked) {
        var previous = watchedRoute;
        watchedRoute = null;
        if (blocked
                || !tradeRoutesEnabled
                || projection.activeScreen() != NavigationScreen.FLEET_CONTROL
                || !(projection.campaign() instanceof CampaignView.Active active)) {
            return cancelAutomatedMotion();
        }
        var selected = findSelectedMobileFleet(active.economy().fleets());
        if (selected == null || !(selected.tradeRoute() instanceof TradeRouteAssignment.Active route)) {
            return cancelAutomatedMotion();
        }
        watchedRoute = selected;
        if (previous == null
                || !previous.id().equals(selected.id())
                || !(previous.tradeRoute() instanceof TradeRouteAssignment.Active prior)
                || !prior.stopBodyIds().equals(route.stopBodyIds())) {
            return cancelAutomatedMotion();
        }
        if (prior.phase() == TradeRoutePhase.FLYING
                && route.phase() == TradeRoutePhase.DOCKED
                && selected.status() == FleetStatus.DOCKED) {
            startDockingAnimation(DesktopWorldTextCatalogue.resolveCockpitSurfaceAsset(
                    catalogue, active.economy(), selected.targetBodyId()));
        } else if (prior.phase() == TradeRoutePhase.DOCKED
                && previous.status() == FleetStatus.DOCKED
                && route.phase() == TradeRoutePhase.FLYING
                && (selected.status() == FleetStatus.IN_TRANSIT || selected.status() == FleetStatus.APPROACHING_JUMP)) {
            // The new leg already points at the next body.
            startLaunchAnimation(DesktopWorldTextCatalogue.resolveCockpitSurfaceAsset(
                    catalogue, active.economy(), previous.targetBodyId()));
        } else if (previous.status() != selected.status()
                || !previous.targetBodyId().equals(selected.targetBodyId())) {
            return cancelAutomatedMotion();
        } else {
            return LaunchDockKind.NONE;
        }
        automatedMotion = true;
        return launchDockKind;
    }

    private LaunchDockKind cancelAutomatedMotion() {
        if (automatedMotion) {
            clearLaunchDockAnimation();
        }
        return LaunchDockKind.NONE;
    }

    void clearLaunchDockAnimation() {
        automatedMotion = false;
        launchDockKind = LaunchDockKind.NONE;
        launchDockStep = 0;
    }

    private LaunchDockFrame computeLaunchFrame(int step) {
        if (step <= 43) {
            int row = 43 - step;
            int door = launchStage1DoorFrame(row);
            int viewWhiten = row <= 14 ? row : 15;
            int cockpitWhiten = row <= 1 ? row + 13 : 15;
            return new LaunchDockFrame(launchDockSurfacePic, row, door, viewWhiten, cockpitWhiten);
        }
        if (step <= 63) {
            return new LaunchDockFrame(ORBIT_PIC, 44, 4, 0, 15);
        }
        if (step < LAUNCH_TAIL_START) {
            int row = 43 - (step - 64);
            int delta = 43 - row;
            int viewWhiten = delta < 16 ? delta : 15;
            int cockpitWhiten = delta < 3 ? 13 + delta : 15;
            return new LaunchDockFrame(ORBIT_PIC, row, 4, viewWhiten, cockpitWhiten);
        }
        int tailIdx = Math.clamp(step - LAUNCH_TAIL_START, 0, LAUNCH_TAIL.length - 1);
        int[] pair = LAUNCH_TAIL[tailIdx];
        return new LaunchDockFrame(ORBIT_PIC, pair[0], pair[1], 15, 15);
    }

    private LaunchDockFrame computeDockingFrame(int step) {
        if (step <= 42) {
            int row = step + 1;
            int door = dockStage1DoorFrame(row);
            int viewWhiten = row > 28 ? 43 - row : 15;
            int cockpitWhiten = row > 41 ? 56 - row : 15;
            return new LaunchDockFrame(ORBIT_PIC, row, door, viewWhiten, cockpitWhiten);
        }
        if (step <= 62) {
            return new LaunchDockFrame(launchDockSurfacePic, 0, 4, 0, 15);
        }
        if (step < DOCK_TAIL_START) {
            int row = (step - 63) + 1;
            int viewWhiten = row < 16 ? row : 15;
            int cockpitWhiten = row < 3 ? row + 13 : 15;
            return new LaunchDockFrame(launchDockSurfacePic, row, 4, viewWhiten, cockpitWhiten);
        }
        int tailIdx = Math.clamp(step - DOCK_TAIL_START, 0, DOCK_TAIL.length - 1);
        int[] pair = DOCK_TAIL[tailIdx];
        return new LaunchDockFrame(launchDockSurfacePic, pair[0], pair[1], 15, 15);
    }

    private static int launchStage1DoorFrame(int row) {
        if (row >= 42) {
            return 2;
        }
        if (row >= 39) {
            return 3;
        }
        return 4;
    }

    private static int dockStage1DoorFrame(int row) {
        if (row <= 2) {
            return 2;
        }
        if (row <= 4) {
            return 3;
        }
        return 4;
    }

    void restartDestinationPrompt() {
        destinationBlinkTimer = 20;
    }

    boolean isDestinationBlinkBarsVisible() {
        return destinationBlinkTimer > 7;
    }

    void triggerCargoFlashRow(int row1Based) {
        cargoFlashRow = Math.max(0, row1Based);
        cargoFlashTicks = cargoFlashRow > 0 ? 4 : 0;
    }

    private void tickCockpitLightsAndSpinner() {
        int idx = visualRandom.nextInt(statusLightsOn.length);
        if (visualRandom.nextInt(2) == 0) {
            statusLightsOn[idx] = !statusLightsOn[idx];
        }
        blinkCounter = (blinkCounter + 1) % 6;
        if (blinkCounter == 0) {
            blinkLightFrame = visualRandom.nextInt(6);
        }
        spinnerCounter = (spinnerCounter + 1) % 32;
    }

    boolean isHyperspaceExitFlashing() {
        return hyperspaceExitFlashStep > 0;
    }

    int hyperspaceExitWhitenLevel() {
        if (hyperspaceExitFlashStep <= 0) {
            return 15;
        }
        if (hyperspaceExitFlashStep < HYPERSPACE_EXIT_MIDPOINT_STEP) {
            return 15 - hyperspaceExitFlashStep;
        }
        if (hyperspaceExitFlashStep == HYPERSPACE_EXIT_MIDPOINT_STEP) {
            return 0;
        }
        return Math.clamp(hyperspaceExitFlashStep - HYPERSPACE_EXIT_MIDPOINT_STEP, 0, 15);
    }

    int starfieldPixel(int relX, int relY) {
        return starfield.pixelAt(relX, relY);
    }

    private void syncFleetControlVisualState(
            NavigationScreen previousScreen, FleetRosterView fleets, boolean blockingModal) {
        PlayerFleetView selected = findSelectedMobileFleet(fleets);
        if (selected == null) {
            lastFleetControlId = "";
            lastFleetControlStatus = -1;
            hyperspaceExitFlashStep = 0;
            return;
        }
        boolean sameFleetOnScreen = previousScreen == NavigationScreen.FLEET_CONTROL
                && selected.id().equals(lastFleetControlId);
        if (!sameFleetOnScreen) {
            hyperspaceExitFlashStep = 0;
            starfield.clearAndPlot();
        } else if (lastFleetControlStatus == FleetStatus.HYPERSPACE_JUMP.statusCode()
                && selected.status() == FleetStatus.IN_TRANSIT
                && !blockingModal) {
            hyperspaceExitFlashStep = 1;
        }
        lastFleetControlId = selected.id();
        lastFleetControlStatus = selected.status().statusCode();
    }

    private boolean advanceHyperspaceExitFlash() {
        if (hyperspaceExitFlashStep <= 0) {
            return false;
        }
        hyperspaceExitFlashStep++;
        if (hyperspaceExitFlashStep == HYPERSPACE_EXIT_MIDPOINT_STEP) {
            return true;
        }
        if (hyperspaceExitFlashStep > HYPERSPACE_EXIT_MAX_STEP) {
            hyperspaceExitFlashStep = 0;
        }
        return false;
    }

    private void advanceStarfieldOnTick(PlayerFleetView inTransitFleet, boolean reachedFlashMidpoint) {
        if (inTransitFleet == null) {
            if (reachedFlashMidpoint) {
                starfield.clearAndPlot();
            }
            return;
        }
        boolean keepTrails = inTransitFleet.status() == FleetStatus.HYPERSPACE_JUMP
                || (hyperspaceExitFlashStep >= 1 && hyperspaceExitFlashStep < HYPERSPACE_EXIT_MIDPOINT_STEP);
        if (reachedFlashMidpoint && keepTrails) {
            starfield.clearAndPlot();
        }
        starfield.step(keepTrails);
    }

    private static PlayerFleetView selectedInTransitFleet(SessionProjection projection) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return null;
        }
        PlayerFleetView selected = findSelectedMobileFleet(active.economy().fleets());
        return selected != null && selected.status().isTravelling() ? selected : null;
    }

    static PlayerFleetView findSelectedMobileFleet(FleetRosterView fleets) {
        Objects.requireNonNull(fleets, "fleets");
        String selId = fleets.selectedMobileFleetId();
        for (PlayerFleetView fleet : fleets.playerFleets()) {
            if (fleet.id().equals(selId)) {
                return fleet;
            }
        }
        return fleets.playerFleets().isEmpty() ? null : fleets.playerFleets().getFirst();
    }

    static LocalForceView findSelectedLocalForce(CampaignView.Active active) {
        Objects.requireNonNull(active, "active");
        String selId = active.economy().fleets().selectedPlanetForceId();
        for (LocalForceView force : active.localForces()) {
            if (force.id().equals(selId)) {
                return force;
            }
        }
        return active.localForces().isEmpty() ? null : active.localForces().getFirst();
    }

    static List<FleetEquipmentCategory> allowedCategoriesForSelection(CampaignView.Active active) {
        FleetRosterView fleets = active.economy().fleets();
        if (fleets.activeListMode() == FleetListMode.LOCAL) {
            return List.of(FleetEquipmentCategory.SPACE_SHIPS, FleetEquipmentCategory.GROUND_UNITS);
        }
        PlayerFleetView fleet = findSelectedMobileFleet(fleets);
        if (fleet == null) {
            return List.of(FleetEquipmentCategory.SPACE_SHIPS);
        }
        return fleet.kind().categories();
    }

    private static FleetEquipmentCategory defaultCategoryForSelection(CampaignView.Active active) {
        List<FleetEquipmentCategory> allowed = allowedCategoriesForSelection(active);
        return allowed.isEmpty() ? FleetEquipmentCategory.SPACE_SHIPS : allowed.getFirst();
    }

    private static FleetEquipmentCategory clampCategoryForSelection(
            CampaignView.Active active, FleetEquipmentCategory current) {
        List<FleetEquipmentCategory> allowed = allowedCategoriesForSelection(active);
        if (allowed.contains(current)) {
            return current;
        }
        return allowed.isEmpty() ? FleetEquipmentCategory.SPACE_SHIPS : allowed.getFirst();
    }

    private static String buildSelectedGroupKey(CampaignView.Active active) {
        FleetRosterView fleets = active.economy().fleets();
        if (fleets.activeListMode() == FleetListMode.LOCAL) {
            LocalForceView lf = findSelectedLocalForce(active);
            return lf == null ? "local:" : "local:" + lf.id();
        }
        PlayerFleetView fleet = findSelectedMobileFleet(fleets);
        return fleet == null
                ? "mobile:"
                : "mobile:" + fleet.id() + ":" + fleet.kind().kindNumber();
    }

    private static String selectedGroupDisplayName(CampaignView.Active active) {
        FleetRosterView fleets = active.economy().fleets();
        if (fleets.activeListMode() == FleetListMode.LOCAL) {
            LocalForceView lf = findSelectedLocalForce(active);
            return lf != null ? lf.name() : "";
        }
        PlayerFleetView fleet = findSelectedMobileFleet(fleets);
        return fleet != null ? fleet.name() : "";
    }
}
