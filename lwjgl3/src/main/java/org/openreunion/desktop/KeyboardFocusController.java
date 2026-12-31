package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.preferences.Improvement;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.KeyboardCommandTranslator;
import org.openreunion.session.command.KeyboardCommandTranslator.KeyAction;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.ui.hit.PackedHitRect;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Handles keyboard shortcuts, inline text entry, quick-save keys, semantic focus navigation, and orbiting-body focus
 * tracking across desktop screens.
 */
final class KeyboardFocusController {
    static final int FINE_CURSOR_STEP_PX = 5;
    static final int SCENE_MAX_X = IndexedCanvas.WIDTH - 1;
    static final int SCENE_MAX_Y = IndexedCanvas.HEIGHT - 1;

    private static final long LATERAL_DISTANCE_WEIGHT = 6L;
    private static final int MAIN_COMPUTER_VISIBLE_ROWS = 15;
    private static final int TOOLBAR_SLOT_COUNT = 6;
    private static final int TOOLBAR_SLOT_WIDTH = 48;
    private static final int TOOLBAR_HEIGHT = 33;
    private static final int TOOLBAR_PAGE_FLIP_X = 288;
    private static final int TOOLBAR_PAGE_FLIP_WIDTH = 32;

    record FocusTarget(int x, int y) {}

    enum CardinalDirection {
        UP(0, -1),
        DOWN(0, 1),
        LEFT(-1, 0),
        RIGHT(1, 0);

        private final int unitX;
        private final int unitY;

        CardinalDirection(int unitX, int unitY) {
            this.unitX = unitX;
            this.unitY = unitY;
        }

        int unitX() {
            return unitX;
        }

        int unitY() {
            return unitY;
        }

        boolean reversesLinearOrder() {
            return this == UP || this == LEFT;
        }

        static Optional<CardinalDirection> fromKeyCode(int keyCode) {
            return switch (keyCode) {
                case Input.Keys.UP -> Optional.of(UP);
                case Input.Keys.DOWN -> Optional.of(DOWN);
                case Input.Keys.LEFT -> Optional.of(LEFT);
                case Input.Keys.RIGHT -> Optional.of(RIGHT);
                default -> Optional.empty();
            };
        }
    }

    /** Chooses the highest-priority dismissal or return command available on the active toolbar. */
    static final class BackNavigationPolicy {
        private BackNavigationPolicy() {}

        /** Returns the preferred back/cancel command present in {@code toolbar}, or empty when none applies. */
        static Optional<ToolbarCommand> selectBackCommand(ToolbarSlots toolbar) {
            Objects.requireNonNull(toolbar, "toolbar");
            ToolbarCommand chosenCommand = null;
            int bestRank = Integer.MAX_VALUE;
            for (ToolbarCommand command : toolbar.presentCommands()) {
                int rank = priorityRank(command);
                if (rank < bestRank) {
                    bestRank = rank;
                    chosenCommand = command;
                }
            }
            return Optional.ofNullable(chosenCommand);
        }

        private static int priorityRank(ToolbarCommand command) {
            return switch (command) {
                case BACK_TO_MAIN -> 0;
                case ABORT -> 1;
                case ABORT_MOVE -> 2;
                case ZOOM_OUT -> 3;
                case CANCEL_BUY -> 4;
                case CANCEL_ATTACK -> 5;
                case SELECT_OFF -> 6;
                case END_TALK -> 7;
                default -> Integer.MAX_VALUE;
            };
        }
    }

    private KeyboardFocusController() {}

    /** Handles key-down transitions for gameplay shortcuts, inline editing, and {@code QuickSave}. */
    /** Returns {@code true} when a discrete clock key or clock click stepped or boosted the campaign clock. */
    static boolean handleKeyDown(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            int keyCode,
            boolean shiftHeld) {
        NavigationScreen activeScreen = projection.activeScreen();
        if (activeScreen == NavigationScreen.EXITED
                || activeScreen == NavigationScreen.MEDIA_BOOTSTRAP
                || activeScreen == NavigationScreen.VICTORY_ENDING) {
            return false;
        }

        if (ui.inlineEditorKind() != DesktopUiState.InlineEditorKind.NONE) {
            handleInlineKeyDown(host, projection, ui, input, keyCode);
            return false;
        }

        if (ui.fleet().isInlineTextActive(activeScreen)) {
            handleFleetInlineKeyDown(host, projection, ui, input, activeScreen, keyCode);
            return false;
        }

        if (ui.survey().isSatelliteAnimActive()) {
            ui.finishScreenTransitions();
            ui.blockClockHoldKeyUntilRelease();
            ui.survey().dismissSatelliteLaunchOverlay();
            return false;
        }

        if (tryQuickSave(host, projection, ui, keyCode)) {
            return false;
        }

        if (tryDismissOverlayOrBlockPendingTransition(host, ui, input, activeScreen)) {
            return false;
        }

        if (!projection.improvementSelections().isEnabled(Improvement.KEYBOARD_INPUT)) {
            return false;
        }

        if (activeScreen == NavigationScreen.NEW_GAME_SETUP) {
            if (keyCode == Input.Keys.ENTER || keyCode == Input.Keys.NUMPAD_ENTER) {
                host.dispatchFromUi(new GameCommand.AdvanceFromNewGameSetup());
            } else if (keyCode == Input.Keys.ESCAPE) {
                host.dispatchFromUi(new GameCommand.ReturnToEntryMenu());
            }
            return false;
        }

        ui.finishScreenTransitions();

        if (DesktopModalRenderer.hasBlockingModal(ui, projection)) {
            if (keyCode == Input.Keys.ENTER || keyCode == Input.Keys.NUMPAD_ENTER || keyCode == Input.Keys.SPACE) {
                input.activateSyntheticClick(host, projection, ui, PointerButtons.LEFT_BUTTON_BIT, false, 160, 120);
            }
            return false;
        }

        return dispatchKeyboardShortcut(host, projection, ui, input, keyCode, shiftHeld);
    }

    /** Handles typed characters for active inline editors. */
    static void handleKeyTyped(DesktopUiState ui, char ch) {
        NavigationScreen screen = ui.lastScreen();
        if (screen != null && ui.fleet().isInlineTextActive(screen)) {
            ui.fleet().appendInlineChar(screen, ch);
            return;
        }
        ui.appendInlineChar(ch);
    }

    /** Builds ordered semantic focus nodes for the active screen, placing toolbar slots before scene controls. */
    static List<FocusNode> computeFocusNodes(DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.ENTRY_MENU) {
            return List.of(
                    pointNode(FocusRegionKind.ENTRY_ACTION, 163, 62, "entry.action.0"),
                    pointNode(FocusRegionKind.ENTRY_ACTION, 163, 90, "entry.action.1"),
                    pointNode(FocusRegionKind.ENTRY_ACTION, 163, 119, "entry.action.2"),
                    pointNode(FocusRegionKind.ENTRY_ACTION, 274, 187, "entry.action.3"));
        }
        if (screen == NavigationScreen.HERO_SELECTION) {
            return List.of(
                    new FocusNode(FocusRegionKind.HERO_CARD, 80, 100, "hero.card.0"),
                    new FocusNode(FocusRegionKind.HERO_CARD, 240, 100, "hero.card.1"));
        }

        ToolbarSlots toolbar =
                DesktopToolbarResolver.activeToolbar(host.session().catalogue(), projection, ui);
        List<FocusNode> toolbarNodes = buildToolbarNodes(toolbar, ui.toolbarPage());
        List<FocusNode> sceneNodes = buildSceneNodes(host, projection, ui, screen);
        return assembleOrderedNodes(toolbarNodes, sceneNodes);
    }

    /**
     * Adapter returning {@code 320x200} anchor points from {@link #computeFocusNodes} for legacy coordinate callers.
     */
    static List<FocusTarget> computeFocusTargets(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        List<FocusNode> nodes = computeFocusNodes(host, projection, ui);
        var targets = new ArrayList<FocusTarget>(nodes.size());
        for (FocusNode node : nodes) {
            targets.add(new FocusTarget(node.anchorX(), node.anchorY()));
        }
        return targets;
    }

    /** Builds semantic directory controls for the Main Computer planet list without synthetic scrollbar notches. */
    static List<FocusNode> buildMainComputerDirectoryNodes() {
        return List.of(
                new FocusNode(FocusRegionKind.PLANET_DIRECTORY_CONTROL, 314, 62, "directory.top"),
                new FocusNode(FocusRegionKind.PLANET_DIRECTORY_CONTROL, 314, 125, "directory.viewport"),
                new FocusNode(FocusRegionKind.PLANET_DIRECTORY_CONTROL, 314, 187, "directory.bottom"));
    }

    /** Combines toolbar nodes left-to-right followed by scene nodes in reading order (top-to-bottom, left-to-right). */
    static List<FocusNode> assembleOrderedNodes(List<FocusNode> toolbarNodes, List<FocusNode> sceneNodes) {
        Objects.requireNonNull(toolbarNodes, "toolbarNodes");
        Objects.requireNonNull(sceneNodes, "sceneNodes");
        var orderedToolbar = new ArrayList<FocusNode>(toolbarNodes);
        orderedToolbar.sort(Comparator.comparingInt(FocusNode::anchorX).thenComparingInt(FocusNode::anchorY));

        var orderedScene = new ArrayList<FocusNode>(sceneNodes);
        orderedScene.sort(Comparator.comparingInt(FocusNode::anchorY).thenComparingInt(FocusNode::anchorX));

        var combined = new ArrayList<FocusNode>(orderedToolbar.size() + orderedScene.size());
        combined.addAll(orderedToolbar);
        combined.addAll(orderedScene);
        return List.copyOf(combined);
    }

    /**
     * Selects the best candidate strictly forward along {@code direction} using squared Euclidean cone penalty
     * ({@code primaryProjection^2 + 6 * lateralOffset^2}), breaking ties by smaller lateral offset and list index.
     */
    static OptionalInt selectDirectionalNodeIndex(
            List<FocusNode> nodes, int originX, int originY, CardinalDirection direction) {
        Objects.requireNonNull(nodes, "nodes");
        Objects.requireNonNull(direction, "direction");
        int chosenIndex = -1;
        long lowestPenalty = Long.MAX_VALUE;
        long lowestLateral = Long.MAX_VALUE;
        int unitX = direction.unitX();
        int unitY = direction.unitY();
        for (int index = 0; index < nodes.size(); index++) {
            FocusNode candidate = nodes.get(index);
            long deltaX = (long) candidate.anchorX() - originX;
            long deltaY = (long) candidate.anchorY() - originY;
            long primaryProjection = (deltaX * unitX) + (deltaY * unitY);
            if (primaryProjection <= 0L) {
                continue;
            }
            long lateralOffset = Math.abs((deltaX * unitY) - (deltaY * unitX));
            long penalty =
                    (primaryProjection * primaryProjection) + (LATERAL_DISTANCE_WEIGHT * lateralOffset * lateralOffset);
            if (penalty < lowestPenalty || (penalty == lowestPenalty && lateralOffset < lowestLateral)) {
                lowestPenalty = penalty;
                lowestLateral = lateralOffset;
                chosenIndex = index;
            }
        }
        return chosenIndex >= 0 ? OptionalInt.of(chosenIndex) : OptionalInt.empty();
    }

    /** Moves a scene coordinate by {@link #FINE_CURSOR_STEP_PX} along {@code direction}, clamped to {@code 320x200}. */
    static FocusTarget stepFineCursor(int currentX, int currentY, CardinalDirection direction) {
        Objects.requireNonNull(direction, "direction");
        int nextX = Math.clamp(currentX + (direction.unitX() * FINE_CURSOR_STEP_PX), 0, SCENE_MAX_X);
        int nextY = Math.clamp(currentY + (direction.unitY() * FINE_CURSOR_STEP_PX), 0, SCENE_MAX_Y);
        return new FocusTarget(nextX, nextY);
    }

    /** Resolves an orbiting body hotspot into a semantic {@link OrbitFollowTarget} when on a map screen. */
    static Optional<OrbitFollowTarget> resolveOrbitFollowTarget(
            DefinitionCatalogue catalogue,
            NavigationScreen screen,
            List<SurveyScreenHotspots.StarMapBodyPlacement> placements,
            int hotspotId,
            SurveyUiState survey,
            String activeSystemId) {
        if (screen != NavigationScreen.STAR_MAP && screen != NavigationScreen.DESTINATION_PICKER) {
            return Optional.empty();
        }
        if (hotspotId <= 19) {
            return Optional.empty();
        }
        for (SurveyScreenHotspots.StarMapBodyPlacement placement : placements) {
            if (placement.logicalId() == hotspotId) {
                String systemId = resolveMapSystemId(catalogue, survey, activeSystemId);
                return Optional.of(
                        new OrbitFollowTarget(screen, systemId, survey.starMapZoomedBodyId(), placement.bodyId()));
            }
        }
        return Optional.empty();
    }

    /** Looks up the live placement matching {@code target} if the screen, system, and zoom context still agree. */
    static Optional<SurveyScreenHotspots.StarMapBodyPlacement> findFollowedPlacement(
            OrbitFollowTarget target,
            NavigationScreen currentScreen,
            String currentSystemId,
            String currentZoomedPlanetId,
            List<SurveyScreenHotspots.StarMapBodyPlacement> placements) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(placements, "placements");
        if (currentScreen != target.screen()
                || !target.systemId().equals(currentSystemId)
                || !target.zoomedPlanetId().equals(currentZoomedPlanetId)) {
            return Optional.empty();
        }
        for (SurveyScreenHotspots.StarMapBodyPlacement placement : placements) {
            if (target.bodyId().equals(placement.bodyId())) {
                return Optional.of(placement);
            }
        }
        return Optional.empty();
    }

    /**
     * Follows the live centre of an active orbiting Star Map or Destination Picker focus target, clearing if absent.
     */
    static void stepOrbitingFocusFollow(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            boolean mouseButtonHeld) {
        Optional<OrbitFollowTarget> targetOpt = ui.orbitFollowTarget();
        if (targetOpt.isEmpty()) {
            return;
        }
        if (mouseButtonHeld
                || ui.isOrbitFollowSuppressedByHold()
                || ui.activeHold() != DesktopUiState.ActiveHold.NONE
                || !ui.isKeyboardFocusVisible()
                || !projection.improvementSelections().isEnabled(Improvement.KEYBOARD_INPUT)) {
            return;
        }
        OrbitFollowTarget target = targetOpt.get();
        NavigationScreen screen = projection.activeScreen();
        if (screen != target.screen()
                || (screen != NavigationScreen.STAR_MAP && screen != NavigationScreen.DESTINATION_PICKER)
                || !(projection.campaign() instanceof CampaignView.Active active)) {
            ui.clearOrbitingFocusFollow();
            return;
        }
        String currentSystemId = resolveMapSystemId(
                host.session().catalogue(),
                ui.survey(),
                active.economy().starMap().selectedSystemId());
        List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                        host.session().catalogue(), active, ui.survey());
        Optional<SurveyScreenHotspots.StarMapBodyPlacement> placementOpt = findFollowedPlacement(
                target, screen, currentSystemId, ui.survey().starMapZoomedBodyId(), placements);
        if (placementOpt.isEmpty() || placementOpt.get().size() <= 0) {
            ui.clearOrbitingFocusFollow();
            return;
        }
        SurveyScreenHotspots.StarMapBodyPlacement placement = placementOpt.get();
        int liveCentreX = placement.x() + (placement.size() / 2);
        int liveCentreY = placement.y() + (placement.size() / 2);
        if (ui.pointerSceneX() != liveCentreX || ui.pointerSceneY() != liveCentreY) {
            ui.updateFollowedPointerLocation(liveCentreX, liveCentreY);
            input.refreshHoverAtCurrentPointer(host, projection, ui);
        }
    }

    private static void handleFleetInlineKeyDown(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            NavigationScreen activeScreen,
            int keyCode) {
        if (keyCode == Input.Keys.BACKSPACE) {
            ui.fleet().backspaceInlineChar(activeScreen);
        } else if (keyCode == Input.Keys.ENTER || keyCode == Input.Keys.NUMPAD_ENTER) {
            if (activeScreen == NavigationScreen.NEW_FLEET_GROUP
                    && !ui.fleet().newGroupDraftName().trim().isEmpty()) {
                input.executeToolbarCommand(host, projection, ui, ToolbarCommand.OK_CREATE_IT);
            } else if (activeScreen == NavigationScreen.GROUP_COMPOSITION
                    && !ui.fleet().groupRenameDraftName().trim().isEmpty()
                    && projection.campaign() instanceof CampaignView.Active active) {
                FleetDesktopInput.commitInlineGroupRename(host, active, ui);
            }
        }
    }

    private static boolean tryQuickSave(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui, int keyCode) {
        if ((keyCode != Input.Keys.F5 && keyCode != Input.Keys.F11)
                || !projection.improvementSelections().isEnabled(Improvement.AUTOSAVE)
                || !isQuickSaveIdleScreen(ui, projection)) {
            return false;
        }
        if (keyCode == Input.Keys.F5 && !projection.improvementSelections().isEnabled(Improvement.KEYBOARD_INPUT)) {
            host.dispatchFromUi(new GameCommand.QuickSave());
            return true;
        }
        if (keyCode == Input.Keys.F11) {
            host.dispatchFromUi(new GameCommand.QuickSave());
            return true;
        }
        return false;
    }

    private static boolean tryDismissOverlayOrBlockPendingTransition(
            DesktopScreenHost host, DesktopUiState ui, DesktopInputRouter input, NavigationScreen activeScreen) {
        if (activeScreen == NavigationScreen.COMMAND_ROOM && ui.heroConfirmationSplash() != null) {
            ui.blockClockHoldKeyUntilRelease();
            ui.clearHeroConfirmationSplash();
            host.audioController().stopHeroSelectSfx();
            return true;
        }
        if (activeScreen == NavigationScreen.COMMAND_ROOM && ui.isCommandRoomDoorAnimating()) {
            ui.blockClockHoldKeyUntilRelease();
            return true;
        }
        if (activeScreen == NavigationScreen.PERSONNEL && ui.isHireAcceptancePending()) {
            ui.blockClockHoldKeyUntilRelease();
            return true;
        }
        if (activeScreen == NavigationScreen.COMMAND_ROOM
                && ui.commandRoomHologram().isActive()) {
            ui.blockClockHoldKeyUntilRelease();
            ui.commandRoomHologram().requestDismiss();
            input.disarmAll();
            return true;
        }
        if (activeScreen == NavigationScreen.ALIEN_SCENE) {
            ui.finishScreenTransitions();
            ui.blockClockHoldKeyUntilRelease();
            host.dispatchFromUi(new GameCommand.DismissAlienScene());
            input.disarmAll();
            return true;
        }
        if (activeScreen == NavigationScreen.ALIEN_TALK && ui.isPrisonerIntroActive()) {
            ui.finishScreenTransitions();
            ui.blockClockHoldKeyUntilRelease();
            ui.dismissPrisonerIntro();
            host.audioController().stopRegularVoices();
            input.disarmAll();
            return true;
        }
        return false;
    }

    private static boolean dispatchKeyboardShortcut(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            int keyCode,
            boolean shiftHeld) {
        return switch (keyCode) {
            case Input.Keys.TAB -> {
                moveFocusLinear(host, projection, ui, input, shiftHeld ? -1 : 1);
                yield false;
            }
            case Input.Keys.UP, Input.Keys.DOWN, Input.Keys.LEFT, Input.Keys.RIGHT -> {
                CardinalDirection direction =
                        CardinalDirection.fromKeyCode(keyCode).orElseThrow();
                if (shiftHeld) {
                    nudgePointer(host, projection, ui, input, direction);
                } else {
                    moveFocusDirectional(host, projection, ui, input, direction);
                }
                yield false;
            }
            case Input.Keys.ENTER, Input.Keys.NUMPAD_ENTER ->
                input.activateSyntheticClick(
                        host,
                        projection,
                        ui,
                        PointerButtons.LEFT_BUTTON_BIT,
                        shiftHeld,
                        ui.pointerSceneX(),
                        ui.pointerSceneY());
            case Input.Keys.SPACE -> handleSpaceAction(host, projection, ui, input, shiftHeld);
            case Input.Keys.ESCAPE -> {
                handleEscapeBack(host, projection, ui, input);
                yield false;
            }
            case Input.Keys.H -> handleHourStepKey(host, projection, ui, input);
            case Input.Keys.NUM_1,
                    Input.Keys.NUM_2,
                    Input.Keys.NUM_3,
                    Input.Keys.NUM_4,
                    Input.Keys.NUM_5,
                    Input.Keys.NUM_6 -> {
                activateToolbarSlot(host, projection, ui, input, keyCode - Input.Keys.NUM_1);
                yield false;
            }
            case Input.Keys.NUM_7 -> {
                toggleToolbarPageShortcut(host, projection, ui);
                yield false;
            }
            case Input.Keys.F2 -> {
                if (!isManufacturingEditorOpen(projection)) {
                    executeBackToCommandRoom(host, projection, ui, input);
                }
                yield false;
            }
            case Input.Keys.F3 -> {
                jumpRoomShortcut(host, projection, ui, input, 9);
                yield false;
            }
            case Input.Keys.F4 -> {
                jumpRoomShortcut(host, projection, ui, input, 12);
                yield false;
            }
            case Input.Keys.F5 -> {
                jumpRoomShortcut(host, projection, ui, input, 11);
                yield false;
            }
            case Input.Keys.F6 -> {
                jumpRoomShortcut(host, projection, ui, input, 10);
                yield false;
            }
            case Input.Keys.F7 -> {
                jumpRoomShortcut(host, projection, ui, input, 5);
                yield false;
            }
            case Input.Keys.F8 -> {
                jumpRoomShortcut(host, projection, ui, input, 7);
                yield false;
            }
            case Input.Keys.F9 -> {
                jumpRoomShortcut(host, projection, ui, input, 8);
                yield false;
            }
            case Input.Keys.F10 -> {
                jumpRoomShortcut(host, projection, ui, input, 6);
                yield false;
            }
            case Input.Keys.D -> {
                handleLetterD(host, projection, input);
                yield false;
            }
            case Input.Keys.T -> handleLetterT(host, projection);
            default -> false;
        };
    }

    private static boolean handleHourStepKey(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui, DesktopInputRouter input) {
        if (isManufacturingEditorOpen(projection)) {
            ui.disarmClockHoldKey();
            return false;
        }
        ui.setKeyboardPointerLocation(268, 40, false);
        input.refreshHoverAtCurrentPointer(host, projection, ui);
        if (input.stepLiveClockFromKeyboard(host, projection, ui)) {
            ui.armClockHoldKey();
            return true;
        }
        ui.disarmClockHoldKey();
        return false;
    }

    private static void toggleToolbarPageShortcut(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        if (isManufacturingEditorOpen(projection)) {
            return;
        }
        ToolbarSlots commands =
                DesktopToolbarResolver.activeToolbar(host.session().catalogue(), projection, ui);
        if (commands.hasPageTwo()) {
            host.audioController().playSfx(host.session().admittedMediaSet().orElse(null), "icon");
            ui.toggleToolbarPage(
                    projection.activeScreen(),
                    commands,
                    projection.improvementSelections().isEnabled(Improvement.TRADE_ROUTES));
        }
    }

    private static void jumpRoomShortcut(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            int hotspotId) {
        if (!isManufacturingEditorOpen(projection)) {
            jumpFromRoomHotspot(host, projection, ui, input, hotspotId);
        }
    }

    private static void handleLetterD(DesktopScreenHost host, SessionProjection projection, DesktopInputRouter input) {
        boolean lockedLocalReply =
                projection.campaign() instanceof CampaignView.Active active && hasLockedLocalReply(active);
        Optional<GameCommand> mapped = KeyboardCommandTranslator.translate(
                projection.improvementSelections(),
                projection.activeScreen(),
                activeNoticeId(projection),
                suppressSubscreenShortcuts(projection),
                lockedLocalReply,
                KeyAction.KEY_D);
        mapped.ifPresent(cmd -> {
            host.dispatchFromUi(cmd);
            input.disarmAll();
        });
    }

    private static boolean handleLetterT(DesktopScreenHost host, SessionProjection projection) {
        Optional<GameCommand> mapped = KeyboardCommandTranslator.translate(
                projection.improvementSelections(),
                projection.activeScreen(),
                activeNoticeId(projection),
                suppressSubscreenShortcuts(projection),
                KeyAction.KEY_T);
        if (mapped.isEmpty()) {
            return false;
        }
        GameCommand command = mapped.get();
        CommandOutcome outcome = host.dispatchFromUi(command);
        return isClockAdvancingCommand(command) && outcome.status() == CommandStatus.APPLIED;
    }

    private static boolean isClockAdvancingCommand(GameCommand command) {
        return command instanceof GameCommand.BoostClock || command instanceof GameCommand.AdvanceOpportunity;
    }

    private static List<FocusNode> buildToolbarNodes(ToolbarSlots toolbar, int toolbarPage) {
        var nodes = new ArrayList<FocusNode>(TOOLBAR_SLOT_COUNT + 1);
        boolean hasPage2 = toolbar.hasPageTwo();
        int offset = (hasPage2 ? toolbarPage : 0) * TOOLBAR_SLOT_COUNT;
        for (int slot = 0; slot < TOOLBAR_SLOT_COUNT; slot++) {
            var commandOpt = toolbar.commandAt(offset + slot);
            if (commandOpt.isPresent()) {
                PackedHitRect bounds =
                        PackedHitRect.of(slot * TOOLBAR_SLOT_WIDTH, 0, TOOLBAR_SLOT_WIDTH, TOOLBAR_HEIGHT);
                nodes.add(rectNode(
                        FocusRegionKind.TOOLBAR_COMMAND,
                        bounds,
                        "toolbar." + commandOpt.get().hoverKey().id()));
            }
        }
        if (hasPage2) {
            PackedHitRect pageFlipBounds =
                    PackedHitRect.of(TOOLBAR_PAGE_FLIP_X, 0, TOOLBAR_PAGE_FLIP_WIDTH, TOOLBAR_HEIGHT);
            nodes.add(rectNode(FocusRegionKind.TOOLBAR_PAGE_FLIP, pageFlipBounds, "toolbar.page-flip"));
        }
        return nodes;
    }

    private static List<FocusNode> buildSceneNodes(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui, NavigationScreen screen) {
        if ((screen == NavigationScreen.CAMPAIGN_DISK || screen == NavigationScreen.ENTRY_DISK)
                && !(screen == NavigationScreen.CAMPAIGN_DISK && ui.survey().isCreditsSubscreenActive())) {
            return buildDiskNodes(host, projection, ui);
        }
        if (screen == NavigationScreen.PERSONNEL
                && ui.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE) {
            return buildAdvisorDialogueNodes(ui);
        }
        if (screen == NavigationScreen.SPACE_LOCAL
                && projection.campaign() instanceof CampaignView.Active active
                && active.economy().spaceLocal().pendingOffer() instanceof SpaceLocalView.PendingOfferView.Active offer
                && !offer.replied()) {
            return buildDialogueOptionRows(
                    DiplomacyAndLocalInput.spaceLocalVisualRowCount(host, offer), "local.reply.");
        }
        if (screen == NavigationScreen.ALIEN_TALK
                && projection.campaign() instanceof CampaignView.Active active
                && active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk
                && !talk.locked()) {
            return buildDialogueOptionRows(DiplomacyAndLocalInput.alienTalkVisualRowCount(host, talk), "alien.reply.");
        }
        if (screen == NavigationScreen.COLONISATION) {
            return buildHotspotNodes(DesktopInputRouter.activeScreenHotspots(host, projection, ui), 4, null);
        }
        if (screen == NavigationScreen.INFO_BUY
                && ui.survey().isInfoBuyListMode()
                && !isManufacturingEditorOpen(projection)) {
            return buildInfoBuyListNodes(host, projection, ui);
        }
        if (screen == NavigationScreen.COLONY_SURFACE
                && !ui.isSurfaceShowingMine()
                && isSurfaceGridInteractive(ui.surfaceMode())) {
            return buildColonySurfaceNodes(host, projection, ui);
        }
        if (screen == NavigationScreen.MAIN_COMPUTER) {
            return buildMainComputerDirectoryNodes();
        }
        List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                (screen == NavigationScreen.STAR_MAP || screen == NavigationScreen.DESTINATION_PICKER)
                                && projection.campaign() instanceof CampaignView.Active active
                        ? StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                                host.session().catalogue(), active, ui.survey())
                        : List.of();
        return buildHotspotNodes(DesktopInputRouter.activeScreenHotspots(host, projection, ui), 0, placements);
    }

    private static List<FocusNode> buildDiskNodes(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        var nodes = new ArrayList<FocusNode>();
        boolean autosave = projection.improvementSelections().isEnabled(Improvement.AUTOSAVE);
        int startY = autosave ? 58 : 64;
        int rowCount = autosave ? 13 : 12;
        for (int row = 0; row < rowCount; row++) {
            nodes.add(rectNode(
                    FocusRegionKind.DISK_SLOT, PackedHitRect.of(11, startY + (row * 9), 130, 9), "disk.slot." + row));
        }
        List<ScreenHotspot> diskHotspots = DesktopInputRouter.activeScreenHotspots(host, projection, ui);
        for (int index = 0; index < diskHotspots.size(); index++) {
            int logicalId = diskHotspots.get(index).logicalId();
            if (logicalId == 5) {
                continue;
            }
            FocusRegionKind kind =
                    (logicalId >= 6 && logicalId <= 8) ? FocusRegionKind.DISK_TOGGLE : FocusRegionKind.SCENE_CONTROL;
            nodes.add(pickUnoccludedNode(index, diskHotspots, kind, "disk.control." + logicalId));
        }
        return nodes;
    }

    private static List<FocusNode> buildAdvisorDialogueNodes(DesktopUiState ui) {
        int optionCount = switch (ui.advisorMenuIndex()) {
            case 2 -> 2;
            case 3 -> 4;
            default -> 5;
        };
        var nodes = new ArrayList<FocusNode>(optionCount);
        for (int row = 0; row < optionCount; row++) {
            nodes.add(rectNode(
                    FocusRegionKind.DIALOGUE_OPTION,
                    PackedHitRect.of(112, 93 + (row * 9), 96, 9),
                    "advisor.option." + row));
        }
        return nodes;
    }

    private static List<FocusNode> buildDialogueOptionRows(int rowCount, String idPrefix) {
        var nodes = new ArrayList<FocusNode>(rowCount);
        for (int row = 0; row < rowCount; row++) {
            nodes.add(rectNode(
                    FocusRegionKind.DIALOGUE_OPTION, PackedHitRect.of(6, 134 + (row * 9), 210, 9), idPrefix + row));
        }
        return nodes;
    }

    private static List<FocusNode> buildInfoBuyListNodes(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        var nodes = new ArrayList<FocusNode>();
        List<ScreenHotspot> infoHotspots = DesktopInputRouter.activeScreenHotspots(host, projection, ui);
        for (int index = 0; index < infoHotspots.size(); index++) {
            ScreenHotspot hotspot = infoHotspots.get(index);
            if (hotspot.logicalId() == 2) {
                for (int row = 0; row < 13; row++) {
                    nodes.add(rectNode(
                            FocusRegionKind.PRODUCT_ROW,
                            PackedHitRect.of(14, 57 + (row * 9), 98, 9),
                            "product.row." + row));
                }
            } else {
                nodes.add(pickUnoccludedNode(
                        index, infoHotspots, FocusRegionKind.SCENE_CONTROL, "info-buy." + hotspot.logicalId()));
            }
        }
        return nodes;
    }

    private static List<FocusNode> buildColonySurfaceNodes(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        var nodes = new ArrayList<FocusNode>();
        List<ScreenHotspot> surfaceHotspots = DesktopInputRouter.activeScreenHotspots(host, projection, ui);
        for (int index = 0; index < surfaceHotspots.size(); index++) {
            ScreenHotspot hotspot = surfaceHotspots.get(index);
            if (hotspot.logicalId() == 1) {
                for (int row = 0; row < 9; row++) {
                    for (int col = 0; col < 14; col++) {
                        nodes.add(rectNode(
                                FocusRegionKind.SURFACE_CELL,
                                PackedHitRect.of(93 + (col * 16), 53 + (row * 16), 16, 16),
                                "surface.cell." + col + "." + row));
                    }
                }
            } else {
                nodes.add(pickUnoccludedNode(
                        index, surfaceHotspots, FocusRegionKind.SCENE_CONTROL, "surface." + hotspot.logicalId()));
            }
        }
        return nodes;
    }

    private static List<FocusNode> buildHotspotNodes(
            List<ScreenHotspot> hotspots,
            int minimumLogicalId,
            List<SurveyScreenHotspots.StarMapBodyPlacement> mapPlacements) {
        var nodes = new ArrayList<FocusNode>(hotspots.size());
        for (int index = 0; index < hotspots.size(); index++) {
            ScreenHotspot hotspot = hotspots.get(index);
            if (hotspot.logicalId() < minimumLogicalId) {
                continue;
            }
            boolean orbitingBody = mapPlacements != null && hotspot.logicalId() > 19;
            FocusRegionKind kind = orbitingBody ? FocusRegionKind.ORBITING_BODY : FocusRegionKind.SCENE_CONTROL;
            String targetId = resolveHotspotTargetId(hotspot.logicalId(), orbitingBody, mapPlacements);
            nodes.add(pickUnoccludedNode(index, hotspots, kind, targetId));
        }
        return nodes;
    }

    private static String resolveHotspotTargetId(
            int logicalId, boolean orbitingBody, List<SurveyScreenHotspots.StarMapBodyPlacement> mapPlacements) {
        if (orbitingBody && mapPlacements != null) {
            for (SurveyScreenHotspots.StarMapBodyPlacement placement : mapPlacements) {
                if (placement.logicalId() == logicalId) {
                    return "body:" + placement.bodyId();
                }
            }
            return "orbit-hotspot:" + logicalId;
        }
        return "hotspot:" + logicalId;
    }

    private static FocusNode pointNode(FocusRegionKind kind, int anchorX, int anchorY, String semanticTargetId) {
        return new FocusNode(kind, anchorX, anchorY, semanticTargetId);
    }

    private static FocusNode rectNode(FocusRegionKind kind, PackedHitRect bounds, String semanticTargetId) {
        return new FocusNode(
                kind, bounds.x() + (bounds.width() / 2), bounds.y() + (bounds.height() / 2), semanticTargetId);
    }

    private static FocusNode pickUnoccludedNode(
            int index, List<ScreenHotspot> hotspots, FocusRegionKind kind, String semanticTargetId) {
        PackedHitRect bounds = hotspots.get(index).bounds();
        int centreX = bounds.x() + (bounds.width() / 2);
        int centreY = bounds.y() + (bounds.height() / 2);
        if (!isOccludedByEarlier(centreX, centreY, index, hotspots)) {
            return new FocusNode(kind, centreX, centreY, semanticTargetId);
        }
        int rightEdge = bounds.x() + bounds.width() - 1;
        int bottomEdge = bounds.y() + bounds.height() - 1;
        for (int py = bounds.y() + 2; py <= bottomEdge - 2; py += 4) {
            for (int px = bounds.x() + 2; px <= rightEdge - 2; px += 4) {
                if (!isOccludedByEarlier(px, py, index, hotspots)) {
                    return new FocusNode(kind, px, py, semanticTargetId);
                }
            }
        }
        for (int py = bounds.y(); py <= bottomEdge; py++) {
            for (int px = bounds.x(); px <= rightEdge; px++) {
                if (!isOccludedByEarlier(px, py, index, hotspots)) {
                    return new FocusNode(kind, px, py, semanticTargetId);
                }
            }
        }
        return new FocusNode(kind, centreX, centreY, semanticTargetId);
    }

    private static boolean isOccludedByEarlier(int px, int py, int targetIndex, List<ScreenHotspot> hotspots) {
        for (int earlierIndex = 0; earlierIndex < targetIndex; earlierIndex++) {
            if (hotspots.get(earlierIndex).bounds().contains(px, py)) {
                return true;
            }
        }
        return false;
    }

    private static void handleInlineKeyDown(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            int keyCode) {
        switch (keyCode) {
            case Input.Keys.BACKSPACE -> ui.backspaceInlineChar();
            case Input.Keys.ESCAPE -> {
                if (ui.inlineEditorKind() == DesktopUiState.InlineEditorKind.DISK_SAVE_NAME) {
                    ui.cancelInlineEditor();
                    if (!(projection.campaign() instanceof CampaignView.Active active
                            && DesktopInputSupport.isSuspendedInteraction(active.economy()))) {
                        host.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
                    }
                    input.disarmAll();
                }
            }
            case Input.Keys.ENTER, Input.Keys.NUMPAD_ENTER -> {
                if (ui.inlineText().isEmpty()) {
                    return;
                }
                if (ui.inlineEditorKind() == DesktopUiState.InlineEditorKind.DISK_SAVE_NAME) {
                    int slot = ui.inlineEditSlot();
                    String text = ui.inlineText();
                    ui.cancelInlineEditor();
                    input.commitDiskSave(host, slot, text);
                } else if (ui.inlineEditorKind() == DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME
                        && projection.campaign() instanceof CampaignView.Active active
                        && active.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt prompt) {
                    host.dispatchFromUi(new GameCommand.AcknowledgeDiscoveryNaming(
                            prompt.noticeId(), ui.inlineText().trim()));
                    input.disarmAll();
                }
            }
            default -> {}
        }
    }

    private static boolean handleSpaceAction(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            boolean shiftHeld) {
        Optional<GameCommand> translated = KeyboardCommandTranslator.translate(
                projection.improvementSelections(),
                projection.activeScreen(),
                activeNoticeId(projection),
                suppressSubscreenShortcuts(projection),
                shiftHeld ? KeyAction.SHIFT_SPACE : KeyAction.SPACE);
        if (translated.isPresent()) {
            GameCommand command = translated.get();
            CommandOutcome outcome = host.dispatchFromUi(command);
            return isClockAdvancingCommand(command) && outcome.status() == CommandStatus.APPLIED;
        }
        return input.activateSyntheticClick(
                host, projection, ui, PointerButtons.RIGHT_BUTTON_BIT, false, ui.pointerSceneX(), ui.pointerSceneY());
    }

    private static void handleEscapeBack(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui, DesktopInputRouter input) {
        NavigationScreen activeScreen = projection.activeScreen();
        if (activeScreen == NavigationScreen.COMMAND_ROOM) {
            host.dispatchFromUi(new GameCommand.RequestExit());
            input.disarmAll();
            return;
        }
        if (activeScreen == NavigationScreen.HERO_SELECTION) {
            host.dispatchFromUi(new GameCommand.ReturnToNewGameSetup());
            input.disarmAll();
            return;
        }
        if (activeScreen == NavigationScreen.ENTRY_DISK) {
            host.dispatchFromUi(new GameCommand.ReturnToEntryMenu());
            input.disarmAll();
            return;
        }
        ToolbarSlots toolbar =
                DesktopToolbarResolver.activeToolbar(host.session().catalogue(), projection, ui);
        Optional<ToolbarCommand> backCommand = BackNavigationPolicy.selectBackCommand(toolbar);
        if (backCommand.isPresent()) {
            input.executeToolbarCommand(host, projection, ui, backCommand.get());
            return;
        }
        if (activeScreen == NavigationScreen.CAMPAIGN_DISK) {
            host.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
            input.disarmAll();
        }
    }

    private static void executeBackToCommandRoom(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui, DesktopInputRouter input) {
        ToolbarSlots toolbar =
                DesktopToolbarResolver.activeToolbar(host.session().catalogue(), projection, ui);
        if (toolbar.contains(ToolbarCommand.BACK_TO_MAIN)) {
            input.executeToolbarCommand(host, projection, ui, ToolbarCommand.BACK_TO_MAIN);
        }
    }

    private static void activateToolbarSlot(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            int columnIndex) {
        ToolbarSlots toolbar =
                DesktopToolbarResolver.activeToolbar(host.session().catalogue(), projection, ui);
        boolean hasPage2 = toolbar.hasPageTwo();
        int slotIndex = ((hasPage2 ? ui.toolbarPage() : 0) * TOOLBAR_SLOT_COUNT) + columnIndex;
        if (slotIndex >= 0 && slotIndex < ToolbarSlots.SLOT_COUNT) {
            toolbar.commandAt(slotIndex).ifPresent(cmd -> input.executeToolbarCommand(host, projection, ui, cmd));
        }
    }

    private static void jumpFromRoomHotspot(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            int hotspotId) {
        if (projection.activeScreen() != NavigationScreen.COMMAND_ROOM) {
            ToolbarSlots toolbar =
                    DesktopToolbarResolver.activeToolbar(host.session().catalogue(), projection, ui);
            if (!toolbar.contains(ToolbarCommand.BACK_TO_MAIN)) {
                return;
            }
            host.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
            projection = host.session().gateway().readProjection();
            if (projection.activeScreen() != NavigationScreen.COMMAND_ROOM) {
                return;
            }
        }
        ScreenHotspot hotspot =
                findHotspotById(DesktopInputRouter.activeScreenHotspots(host, projection, ui), hotspotId);
        if (hotspot != null) {
            input.activateSyntheticClick(
                    host,
                    projection,
                    ui,
                    PointerButtons.LEFT_BUTTON_BIT,
                    false,
                    hotspot.bounds().x() + (hotspot.bounds().width() / 2),
                    hotspot.bounds().y() + (hotspot.bounds().height() / 2));
        }
    }

    private static void moveFocusLinear(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            int step) {
        List<FocusNode> nodes = computeFocusNodes(host, projection, ui);
        if (nodes.isEmpty()) {
            return;
        }
        int nextIndex;
        if (ui.isKeyboardFocusVisible()) {
            nextIndex = Math.floorMod(ui.focusTargetIndex() + step, nodes.size());
        } else if (step >= 0) {
            nextIndex = 0;
        } else {
            nextIndex = nodes.size() - 1;
        }
        landOnFocusNode(host, projection, ui, input, nextIndex, nodes.get(nextIndex));
    }

    private static void moveFocusDirectional(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            CardinalDirection direction) {
        if (tryScrollSurfaceOuterEdge(host, projection, ui, input, direction)) {
            return;
        }
        if (tryScrollMainComputerDirectory(projection, ui, direction)) {
            return;
        }
        List<FocusNode> nodes = computeFocusNodes(host, projection, ui);
        if (nodes.isEmpty()) {
            return;
        }
        OptionalInt chosen = selectDirectionalNodeIndex(nodes, ui.pointerSceneX(), ui.pointerSceneY(), direction);
        if (chosen.isEmpty()) {
            moveFocusLinear(host, projection, ui, input, direction.reversesLinearOrder() ? -1 : 1);
            return;
        }
        int targetIndex = chosen.getAsInt();
        landOnFocusNode(host, projection, ui, input, targetIndex, nodes.get(targetIndex));
    }

    private static void landOnFocusNode(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            int targetIndex,
            FocusNode node) {
        ui.setFocusTargetIndex(targetIndex);
        ui.setKeyboardPointerLocation(node.anchorX(), node.anchorY(), true);
        input.refreshHoverAtCurrentPointer(host, projection, ui);
        NavigationScreen screen = projection.activeScreen();
        if (node.kind() == FocusRegionKind.ORBITING_BODY
                && (screen == NavigationScreen.STAR_MAP || screen == NavigationScreen.DESTINATION_PICKER)
                && projection.campaign() instanceof CampaignView.Active active) {
            List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                    StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            host.session().catalogue(), active, ui.survey());
            for (ScreenHotspot hotspot : DesktopInputRouter.activeScreenHotspots(host, projection, ui)) {
                if (hotspot.logicalId() > 19 && hotspot.bounds().contains(node.anchorX(), node.anchorY())) {
                    Optional<OrbitFollowTarget> target = resolveOrbitFollowTarget(
                            host.session().catalogue(),
                            screen,
                            placements,
                            hotspot.logicalId(),
                            ui.survey(),
                            active.economy().starMap().selectedSystemId());
                    target.ifPresent(ui::trackOrbitingBody);
                    break;
                }
            }
        }
    }

    private static boolean tryScrollSurfaceOuterEdge(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            CardinalDirection direction) {
        if (projection.activeScreen() != NavigationScreen.COLONY_SURFACE
                || ui.isSurfaceShowingMine()
                || !isSurfaceGridInteractive(ui.surfaceMode())) {
            return false;
        }
        int currentX = ui.pointerSceneX();
        int currentY = ui.pointerSceneY();
        if (!ui.isPointerInScene() || currentX < 93 || currentX > 316 || currentY < 53 || currentY > 196) {
            return false;
        }
        int col = (currentX - 93) / 16;
        int row = (currentY - 53) / 16;
        int[] mapDimensions = ColonySurfaceInput.mapDimensions(host, projection);
        int maxScrollX = Math.max(0, mapDimensions[0] - 14);
        int maxScrollY = Math.max(0, mapDimensions[1] - 9);
        int shiftX = 0;
        int shiftY = 0;
        if (direction == CardinalDirection.LEFT && col == 0 && ui.surfaceScrollX() > 0) {
            shiftX = -1;
        } else if (direction == CardinalDirection.RIGHT && col == 13 && ui.surfaceScrollX() < maxScrollX) {
            shiftX = 1;
        } else if (direction == CardinalDirection.UP && row == 0 && ui.surfaceScrollY() > 0) {
            shiftY = -1;
        } else if (direction == CardinalDirection.DOWN && row == 8 && ui.surfaceScrollY() < maxScrollY) {
            shiftY = 1;
        }
        if (shiftX == 0 && shiftY == 0) {
            return false;
        }
        ui.scrollSurfaceBy(shiftX, shiftY, mapDimensions[0], mapDimensions[1]);
        ui.setKeyboardPointerLocation(currentX, currentY, true);
        input.refreshHoverAtCurrentPointer(host, projection, ui);
        return true;
    }

    private static boolean tryScrollMainComputerDirectory(
            SessionProjection projection, DesktopUiState ui, CardinalDirection direction) {
        if (projection.activeScreen() != NavigationScreen.MAIN_COMPUTER
                || (direction != CardinalDirection.UP && direction != CardinalDirection.DOWN)
                || !ui.isPointerInScene()
                || ui.pointerSceneY() < 49
                || !(projection.campaign() instanceof CampaignView.Active active)) {
            return false;
        }
        int rowCount = active.economy().mainComputer().rows().size();
        int maxTopIndex = Math.max(0, rowCount - MAIN_COMPUTER_VISIBLE_ROWS);
        int currentTop = ui.mainComputerTopIndex();
        int nextTop = Math.clamp(currentTop + direction.unitY(), 0, maxTopIndex);
        if (nextTop == currentTop) {
            return false;
        }
        ui.setMainComputerTopIndex(nextTop);
        return true;
    }

    private static void nudgePointer(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            DesktopInputRouter input,
            CardinalDirection direction) {
        FocusTarget next = stepFineCursor(ui.pointerSceneX(), ui.pointerSceneY(), direction);
        ui.setKeyboardPointerLocation(next.x(), next.y(), true);
        input.refreshHoverAtCurrentPointer(host, projection, ui);
    }

    private static boolean isSurfaceGridInteractive(DesktopUiState.SurfaceMode mode) {
        return mode == DesktopUiState.SurfaceMode.BROWSE
                || mode == DesktopUiState.SurfaceMode.BUILD
                || mode == DesktopUiState.SurfaceMode.DEMOLISH;
    }

    private static String resolveMapSystemId(
            DefinitionCatalogue catalogue, SurveyUiState survey, String activeSystemId) {
        String zoomBodyId = survey.starMapZoomedBodyId();
        String fallbackSystem = !survey.starMapSystemId().isEmpty()
                ? survey.starMapSystemId()
                : (activeSystemId != null && !activeSystemId.isEmpty() ? activeSystemId : "amnesty");
        if (zoomBodyId.isEmpty()) {
            return fallbackSystem;
        }
        for (var body : catalogue.bodies()) {
            if (body.id().value().equals(zoomBodyId)) {
                return body.location().system().value();
            }
        }
        return fallbackSystem;
    }

    private static ScreenHotspot findHotspotById(List<ScreenHotspot> hotspots, int logicalId) {
        for (ScreenHotspot hotspot : hotspots) {
            if (hotspot.logicalId() == logicalId) {
                return hotspot;
            }
        }
        return null;
    }

    private static boolean hasLockedLocalReply(CampaignView.Active active) {
        return active.economy().spaceLocal().pendingOffer() instanceof SpaceLocalView.PendingOfferView.Active offer
                && offer.replied();
    }

    private static boolean isManufacturingEditorOpen(SessionProjection projection) {
        return projection.campaign() instanceof CampaignView.Active active
                && active.economy().manufacturing().editor()
                        instanceof ManufacturingView.ActiveManufacturingEditorView.Open;
    }

    private static boolean suppressSubscreenShortcuts(SessionProjection projection) {
        return projection.campaign() instanceof CampaignView.Active active
                && (active.owedHourPending()
                        || hasLockedLocalReply(active)
                        || active.economy().manufacturing().editor()
                                instanceof ManufacturingView.ActiveManufacturingEditorView.Open);
    }

    private static boolean isQuickSaveIdleScreen(DesktopUiState ui, SessionProjection projection) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return false;
        }
        if (DesktopModalRenderer.hasBlockingModal(ui, projection)
                || ui.heroConfirmationSplash() != null
                || ui.isCommandRoomDoorAnimating()
                || ui.isHireAcceptancePending()
                || ui.commandRoomHologram().isActive()
                || (projection.activeScreen() == NavigationScreen.PERSONNEL
                        && ui.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE)
                || (projection.activeScreen() == NavigationScreen.SPACE_LOCAL
                        && active.economy().spaceLocal().pendingOffer()
                                instanceof SpaceLocalView.PendingOfferView.Active)
                || active.owedHourPending()
                || hasLockedLocalReply(active)
                || active.economy().manufacturing().editor()
                        instanceof ManufacturingView.ActiveManufacturingEditorView.Open) {
            return false;
        }
        return switch (projection.activeScreen()) {
            case COMMAND_ROOM,
                    COLONY_SURFACE,
                    COLONY_INFO,
                    PERSONNEL,
                    SPACE_LOCAL,
                    RESEARCH,
                    INFO_BUY,
                    STAR_MAP,
                    SHIP_INFO,
                    FLEET_CONTROL,
                    CARGO_MANIFEST,
                    GROUP_COMPOSITION,
                    TRADE_ROUTE_INSPECTOR,
                    MAIN_COMPUTER,
                    MESSAGES_LOG -> true;
            case MEDIA_BOOTSTRAP,
                    ENTRY_MENU,
                    NEW_GAME_SETUP,
                    HERO_SELECTION,
                    ENTRY_DISK,
                    CAMPAIGN_DISK,
                    DESTINATION_PICKER,
                    NEW_FLEET_GROUP,
                    ALIEN_TALK,
                    ALIEN_SCENE,
                    SPACE_COMBAT,
                    SPACE_COMBAT_RESULT,
                    GROUND_ASSIGNMENT,
                    GROUND_COMBAT,
                    GROUND_COMBAT_RESULT,
                    DEFEAT_ENDING,
                    VICTORY_ENDING,
                    COLONISATION,
                    EXITED -> false;
        };
    }

    private static String activeNoticeId(SessionProjection projection) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return null;
        }
        return switch (active.pendingNotice()) {
            case PendingNoticeView.IdeaReady idea -> idea.noticeId();
            case PendingNoticeView.CourseCompleted course -> course.noticeId();
            case PendingNoticeView.LocalJobReturned job -> job.noticeId();
            case PendingNoticeView.CivilNotice civil -> civil.noticeId();
            case PendingNoticeView.DiscoveryPrompt prompt -> prompt.noticeId();
            case PendingNoticeView.ResearchCompleted research -> research.noticeId();
            case PendingNoticeView.ResearchAdvisory advisory -> advisory.noticeId();
            case PendingNoticeView.MoonExploration moon -> moon.noticeId();
            case PendingNoticeView.ReconNotice recon -> recon.noticeId();
            case PendingNoticeView.SatelliteTheft theft -> theft.noticeId();
            case PendingNoticeView.FirstContact contact -> contact.noticeId();
            case PendingNoticeView.StoryMessageLine storyMsg -> storyMsg.noticeId();
            case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
            case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
            case PendingNoticeView.None _ -> null;
        };
    }
}
