package org.openreunion.desktop;

import java.util.List;
import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.StaffRole;
import org.openreunion.preferences.Improvement;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.GroundCombatView;
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.hit.PackedHitRect;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.input.PressGate;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.colony.SurfaceScrollGrid;
import org.openreunion.ui.screen.entry.EntryMenuAction;
import org.openreunion.ui.screen.entry.EntryMenuHotspots;
import org.openreunion.ui.screen.entry.EntryPointerAdapter;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ScreenHotspotTable;
import org.openreunion.ui.screen.toolbar.ScreenToolbar;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Translates logical viewport pointer coordinates and button transitions into canonical {@code 320x200} hover updates,
 * continuous hold gestures, and release-then-press {@link GameCommand} dispatches.
 */
final class DesktopInputRouter {
    private final PressGate scenePressGate = new PressGate();
    private final EntryPointerAdapter entryPointerAdapter = new EntryPointerAdapter();

    void disarmAll() {
        scenePressGate.disarm();
        entryPointerAdapter.disarm();
    }

    /** Processes one pointer frame (hover, continuous holds, releases, and release-gated clicks). */
    void processPointer(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            int buttonMask,
            boolean shiftHeld,
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH) {
        processPointerInternal(
                host, projection, ui, buttonMask, shiftHeld, logicalX, logicalY, viewportW, viewportH, true);
    }

    /**
     * Processes one render-frame pointer observation without stepping rate-based holds (which step on the {@code 60 Hz}
     * {@link PresentationClock} tick cadence), returning {@code true} when a discrete clock press stepped or boosted
     * the campaign clock.
     */
    boolean processPointerFrame(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            int buttonMask,
            boolean shiftHeld,
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH) {
        return processPointerInternal(
                host, projection, ui, buttonMask, shiftHeld, logicalX, logicalY, viewportW, viewportH, false);
    }

    /**
     * Steps active rate-based pointer holds once per {@code 60 Hz} {@link PresentationClock} tick, returning
     * {@code true} when this tick already advanced the campaign clock.
     */
    boolean stepContinuousPointerHold(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            int buttonMask,
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH) {
        if (!isRateBasedHold(ui.activeHold())) {
            return false;
        }
        NavigationScreen screen = projection.activeScreen();
        int activeButtons = buttonMask & PointerButtons.ACTIVE_BUTTONS_MASK;
        if (viewportW <= 0
                || viewportH <= 0
                || activeButtons == 0
                || screen == NavigationScreen.EXITED
                || screen == NavigationScreen.MEDIA_BOOTSTRAP
                || screen == NavigationScreen.NEW_GAME_SETUP
                || screen == NavigationScreen.ENTRY_MENU
                || screen == NavigationScreen.HERO_SELECTION
                || ui.inlineEditorKind() != DesktopUiState.InlineEditorKind.NONE
                || DesktopModalRenderer.hasBlockingModal(ui, projection)
                || (screen == NavigationScreen.COMMAND_ROOM
                        && (ui.heroConfirmationSplash() != null || ui.isCommandRoomDoorAnimating()))
                || (screen == NavigationScreen.PERSONNEL && ui.isHireAcceptancePending())) {
            ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
            return false;
        }
        var sceneOpt = host.activeLogicalViewportFor(viewportW, viewportH).viewportToScene(logicalX, logicalY);
        if (sceneOpt.isEmpty()) {
            ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
            return false;
        }
        return updateRateBasedHold(
                host,
                projection,
                ui,
                activeButtons,
                sceneOpt.get().x(),
                sceneOpt.get().y(),
                true);
    }

    /** Cancels active holds and clears stale pointer state when the OS pointer is outside or unfocused. */
    void handlePointerOutsideWindow(DesktopUiState ui, int buttonMask) {
        boolean physicalButtonDown = (buttonMask & PointerButtons.ACTIVE_BUTTONS_MASK) != 0;
        boolean keepKeyboardFocus = ui.clearPhysicalPointerOutsideWindow(physicalButtonDown);
        if (!keepKeyboardFocus) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
        }
        resetOffSceneDragHolds(ui);
        scenePressGate.admit(buttonMask);
        entryPointerAdapter.observe(buttonMask, Double.NaN, Double.NaN, OriginalCanvasPresenter.logicalViewport(1, 1));
    }

    private boolean processPointerInternal(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            int buttonMask,
            boolean shiftHeld,
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH,
            boolean stepRateBasedHolds) {
        if (viewportW <= 0 || viewportH <= 0) {
            return false;
        }
        SceneViewport viewport = host.activeLogicalViewportFor(viewportW, viewportH);
        var sceneOpt = viewport.viewportToScene(logicalX, logicalY);
        int physX = sceneOpt.isPresent() ? sceneOpt.get().x() : -1;
        int physY = sceneOpt.isPresent() ? sceneOpt.get().y() : -1;
        boolean physicalButtonDown = (buttonMask & PointerButtons.ACTIVE_BUTTONS_MASK) != 0;
        boolean keepKeyboardFocus =
                ui.observePhysicalPointer(logicalX, logicalY, physX, physY, sceneOpt.isPresent(), physicalButtonDown);
        if (!keepKeyboardFocus && sceneOpt.isEmpty()) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            resetOffSceneDragHolds(ui);
            scenePressGate.admit(buttonMask);
            entryPointerAdapter.observe(buttonMask, logicalX, logicalY, viewport);
            return false;
        }

        int sx = keepKeyboardFocus ? ui.pointerSceneX() : physX;
        int sy = keepKeyboardFocus ? ui.pointerSceneY() : physY;

        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.ENTRY_MENU) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            entryPointerAdapter
                    .observe(buttonMask, logicalX, logicalY, viewport)
                    .ifPresent(action -> {
                        boolean wasFadeOut = ui.isSceneFadeOutActive();
                        ui.finishScreenTransitions();
                        if (wasFadeOut) {
                            disarmAll();
                            return;
                        }
                        dispatchEntryMenuAction(host, action);
                    });
            return false;
        }

        if (screen == NavigationScreen.HERO_SELECTION) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            if (!scenePressGate.admit(buttonMask)) {
                return false;
            }
            if (consumeFadeOutClick(ui)) {
                return false;
            }
            selectHeroAt(host, ui, sx, sy);
            return false;
        }

        // Inline editors and blocking modals lock out toolbar, clock, and underlying hotspots.
        if (ui.inlineEditorKind() != DesktopUiState.InlineEditorKind.NONE) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            if ((buttonMask & PointerButtons.ACTIVE_BUTTONS_MASK) == 0) {
                scenePressGate.admit(0);
            }
            return false;
        }

        if (DesktopModalRenderer.hasBlockingModal(ui, projection)) {
            resetOffSceneDragHolds(ui);
            ui.setHoverCaption("");
            ui.setCursorId(0);
            if (scenePressGate.admit(buttonMask)) {
                if (consumeFadeOutClick(ui)) {
                    return false;
                }
                dismissNonEditableModal(host, projection, ui);
                disarmAll();
            }
            return false;
        }

        if (screen == NavigationScreen.COMMAND_ROOM && ui.heroConfirmationSplash() != null) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            if (scenePressGate.admit(buttonMask)) {
                ui.clearHeroConfirmationSplash();
                host.audioController().stopHeroSelectSfx();
                disarmAll();
            }
            return false;
        }

        if (screen == NavigationScreen.COMMAND_ROOM && ui.isCommandRoomDoorAnimating()) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            if ((buttonMask & PointerButtons.ACTIVE_BUTTONS_MASK) == 0) {
                scenePressGate.admit(0);
            }
            return false;
        }

        if (screen == NavigationScreen.PERSONNEL && ui.isHireAcceptancePending()) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            if ((buttonMask & PointerButtons.ACTIVE_BUTTONS_MASK) == 0) {
                scenePressGate.admit(0);
            }
            return false;
        }

        if (screen == NavigationScreen.COMMAND_ROOM && ui.commandRoomHologram().isActive()) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            if (scenePressGate.admit(buttonMask)) {
                ui.commandRoomHologram().requestDismiss();
                disarmAll();
            }
            return false;
        }

        if (screen == NavigationScreen.ALIEN_SCENE) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            if (scenePressGate.admit(buttonMask)) {
                if (consumeFadeOutClick(ui)) {
                    return false;
                }
                host.dispatchFromUi(new GameCommand.DismissAlienScene());
                disarmAll();
            }
            return false;
        }

        if (screen == NavigationScreen.DEFEAT_ENDING) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            if (scenePressGate.admit(buttonMask)) {
                if (consumeFadeOutClick(ui)) {
                    return false;
                }
                ui.advanceDefeatEndingSlide();
                disarmAll();
            }
            return false;
        }

        if (screen == NavigationScreen.VICTORY_ENDING) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            return false;
        }

        if (screen == NavigationScreen.ALIEN_TALK && ui.isPrisonerIntroActive()) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            if (scenePressGate.admit(buttonMask)) {
                if (consumeFadeOutClick(ui)) {
                    return false;
                }
                ui.dismissPrisonerIntro();
                host.audioController().stopRegularVoices();
                disarmAll();
            }
            return false;
        }

        if (ui.survey().isSatelliteAnimActive()) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            if (scenePressGate.admit(buttonMask)) {
                if (consumeFadeOutClick(ui)) {
                    return false;
                }
                ui.survey().dismissSatelliteLaunchOverlay();
                disarmAll();
            }
            return false;
        }

        ToolbarSlots toolbarCmds =
                DesktopToolbarResolver.activeToolbar(host.session().catalogue(), projection, ui);
        boolean hasSecondPage = toolbarCmds.hasPageTwo();
        List<ScreenHotspot> hotspots = activeScreenHotspots(host, projection, ui);
        List<PackedHitRect> rects = hotspots.stream().map(ScreenHotspot::bounds).toList();
        boolean tradeRoutes = projection.improvementSelections().isEnabled(Improvement.TRADE_ROUTES);

        var hoverResult = ScreenHotspotTable.resolvePriority(
                sx,
                sy,
                (hasSecondPage ? ui.toolbarPage() : 0) + 1,
                hasSecondPage,
                isClockLiveScreen(projection, ui),
                rects);
        applyHoverFeedback(hoverResult, toolbarCmds, hotspots, tradeRoutes, ui);

        int activeButtons = buttonMask & PointerButtons.ACTIVE_BUTTONS_MASK;
        if (activeButtons == 0) {
            // Release can be the first observation at a new pointer location.
            updateDialogueHover(host, projection, ui, hoverResult, sx, sy);
            endActiveDragHold(host, projection, ui);
            scenePressGate.admit(0);
            return false;
        }

        if (ui.activeHold() != DesktopUiState.ActiveHold.NONE) {
            continueActiveHold(host, projection, ui, activeButtons, sx, sy, stepRateBasedHolds);
            return false;
        }

        if (!scenePressGate.admit(buttonMask)) {
            return false;
        }

        return dispatchResolvedClick(
                host, projection, ui, hoverResult, toolbarCmds, hotspots, activeButtons, shiftHeld, sx, sy);
    }

    /** Activates an arbitrary scene point programmatically (used by {@link KeyboardFocusController}). */
    boolean activateSyntheticClick(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            int buttonMask,
            boolean shiftHeld,
            int sx,
            int sy) {
        if (ui.inlineEditorKind() != DesktopUiState.InlineEditorKind.NONE) {
            return false;
        }
        if (DesktopModalRenderer.hasBlockingModal(ui, projection)) {
            dismissNonEditableModal(host, projection, ui);
            disarmAll();
            return false;
        }
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.ENTRY_MENU) {
            EntryMenuHotspots.resolve(sx, sy).ifPresent(action -> dispatchEntryMenuAction(host, action));
            return false;
        }
        if (screen == NavigationScreen.HERO_SELECTION) {
            selectHeroAt(host, ui, sx, sy);
            return false;
        }
        if (screen == NavigationScreen.COMMAND_ROOM && ui.heroConfirmationSplash() != null) {
            ui.clearHeroConfirmationSplash();
            host.audioController().stopHeroSelectSfx();
            disarmAll();
            return false;
        }
        if (screen == NavigationScreen.COMMAND_ROOM && ui.isCommandRoomDoorAnimating()) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            return false;
        }
        if (screen == NavigationScreen.PERSONNEL && ui.isHireAcceptancePending()) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            return false;
        }
        if (screen == NavigationScreen.COMMAND_ROOM && ui.commandRoomHologram().isActive()) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            ui.commandRoomHologram().requestDismiss();
            disarmAll();
            return false;
        }
        if (screen == NavigationScreen.ALIEN_SCENE) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            host.dispatchFromUi(new GameCommand.DismissAlienScene());
            disarmAll();
            return false;
        }
        if (screen == NavigationScreen.DEFEAT_ENDING) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            ui.advanceDefeatEndingSlide();
            disarmAll();
            return false;
        }
        if (screen == NavigationScreen.VICTORY_ENDING) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            return false;
        }
        if (ui.survey().isSatelliteAnimActive()) {
            ui.survey().dismissSatelliteLaunchOverlay();
            disarmAll();
            return false;
        }

        ToolbarSlots toolbarCmds =
                DesktopToolbarResolver.activeToolbar(host.session().catalogue(), projection, ui);
        boolean hasSecondPage = toolbarCmds.hasPageTwo();
        List<ScreenHotspot> hotspots = activeScreenHotspots(host, projection, ui);
        List<PackedHitRect> rects = hotspots.stream().map(ScreenHotspot::bounds).toList();
        var hit = ScreenHotspotTable.resolvePriority(
                sx,
                sy,
                (hasSecondPage ? ui.toolbarPage() : 0) + 1,
                hasSecondPage,
                isClockLiveScreen(projection, ui),
                rects);
        boolean clockStepped =
                dispatchResolvedClick(host, projection, ui, hit, toolbarCmds, hotspots, buttonMask, shiftHeld, sx, sy);
        if (ui.activeHold() == DesktopUiState.ActiveHold.ADVISOR_MENU_DRAG) {
            int row = PersonnelAndCommandRoomInput.advisorHoverRowAt(sx, sy, ui);
            ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
            if (row > 0 && PersonnelAndCommandRoomInput.executeAdvisorMenuChoice(host, ui, row)) {
                disarmAll();
            }
        } else if (ui.activeHold() == DesktopUiState.ActiveHold.BAR_MENU_DRAG) {
            int row = DiplomacyAndLocalInput.barHoverRowAt(host, sx, sy, projection);
            ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
            int questionId = DiplomacyAndLocalInput.wrappedBarQuestionIdAtRow(host, projection, row);
            if (questionId > 0) {
                host.dispatchFromUi(new GameCommand.ChooseLocalQuestion(questionId));
                disarmAll();
            }
        } else if (ui.activeHold() == DesktopUiState.ActiveHold.ALIEN_TALK_MENU_DRAG) {
            int row = DiplomacyAndLocalInput.alienTalkHoverRowAt(host, sx, sy, projection);
            ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
            int questionLine = DiplomacyAndLocalInput.wrappedAlienTalkQuestionLineAtRow(host, projection, row);
            if (questionLine > 0) {
                ui.resetTypewriter();
                host.dispatchFromUi(new GameCommand.AnswerAlienTalk(questionLine));
                disarmAll();
            }
        } else {
            ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
        }
        return clockStepped;
    }

    /** Executes one toolbar command directly (also used by keyboard shortcuts). */
    void executeToolbarCommand(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui, ToolbarCommand command) {
        Objects.requireNonNull(command, "command");
        if (projection.activeScreen() == NavigationScreen.PERSONNEL && ui.isHireAcceptancePending()) {
            return;
        }
        commitPendingFleetRenameIfNeeded(host, projection, ui);
        if (SurveyDesktopInput.handleToolbarCommand(host, ui, projection.activeScreen(), command)) {
            disarmAll();
            return;
        }
        if (FleetDesktopInput.handleToolbarCommand(host, ui, projection.activeScreen(), command)) {
            disarmAll();
            return;
        }
        if (projection.activeScreen() == NavigationScreen.COLONISATION) {
            ColonySurfaceInput.handleColonisationToolbar(host, projection, ui, command);
            disarmAll();
            return;
        }
        DesktopToolbarActions.playCommandSfx(
                host.audioController(), host.session().admittedMediaSet().orElse(null), command);
        switch (command) {
            case DISK_OPERATIONS -> {
                ui.survey().setCreditsSubscreenActive(false);
                host.dispatchFromUi(new GameCommand.OpenCampaignDisk());
                disarmAll();
            }
            case BACK_TO_MAIN -> {
                ui.setSurfaceShowingMine(false);
                host.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
                disarmAll();
            }
            case MAIN_COMPUTER -> {
                ui.setMainComputerTopIndex(0);
                host.dispatchFromUi(new GameCommand.OpenMainComputer());
                disarmAll();
            }
            case YOUR_PLANETS, USEFUL_PLANETS, ALIEN_PLANETS -> {
                ui.setMainComputerTopIndex(0);
                MainComputerMode mode = switch (command) {
                    case USEFUL_PLANETS -> MainComputerMode.USEFUL;
                    case ALIEN_PLANETS -> MainComputerMode.ALIEN;
                    default -> MainComputerMode.OWNED;
                };
                host.dispatchFromUi(new GameCommand.SelectMainComputerMode(mode));
                disarmAll();
            }
            case SPACEPORT -> {
                host.dispatchFromUi(new GameCommand.OpenShipInfo());
                disarmAll();
            }
            case PLANET_FORCES -> {
                CommandOutcome outcome = host.dispatchFromUi(new GameCommand.OpenPlanetForces());
                if (outcome.status() != CommandStatus.APPLIED) {
                    host.audioController()
                            .playSfx(host.session().admittedMediaSet().orElse(null), "hiba");
                    ui.showLocalModal(
                            "colony:planetforces",
                            List.of(" " + DesktopInputSupport.formatOutcomeDetail(outcome, ui.textCatalogue()) + " "));
                }
                disarmAll();
            }
            case RETREAT -> {
                if (projection.activeScreen() == NavigationScreen.SPACE_COMBAT) {
                    host.audioController().stopRegularVoices();
                    host.audioController()
                            .playSfx(host.session().admittedMediaSet().orElse(null), "retreat");
                    host.dispatchFromUi(new GameCommand.RetreatFromSpaceCombat());
                    ui.spaceCombatCinema().reset();
                    disarmAll();
                }
            }
            case END_BATTLE -> {
                if (projection.activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT
                        && projection.campaign() instanceof CampaignView.Active active) {
                    host.audioController()
                            .playSfx(host.session().admittedMediaSet().orElse(null), "endbattl");
                    SpaceCombatView.SpaceCombatResultView result =
                            active.economy().spaceCombat().result();
                    host.dispatchFromUi(new GameCommand.EndSpaceBattle(result.battleId(), result.resultId()));
                    ui.spaceCombatCinema().reset();
                    disarmAll();
                } else if (projection.activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT
                        && projection.campaign() instanceof CampaignView.Active active) {
                    host.audioController()
                            .playSfx(host.session().admittedMediaSet().orElse(null), "endbattl");
                    GroundCombatView.GroundCombatResultView result =
                            active.economy().groundCombat().result();
                    host.dispatchFromUi(new GameCommand.EndGroundBattle(result.battleId(), result.resultId()));
                    ui.setGroundOrderMode(GroundOrderMode.NONE);
                    ui.groundCombatPresentation().reset();
                    disarmAll();
                }
            }
            case PLANET_MAIN -> {
                ui.setSurfaceShowingMine(false);
                if (projection.activeScreen() != NavigationScreen.COLONY_SURFACE) {
                    ColonySurfaceInput.openColonySurface(
                            host, projection.activeScreen() == NavigationScreen.COMMAND_ROOM);
                }
                disarmAll();
            }
            case PLANET_INFO -> {
                host.dispatchFromUi(new GameCommand.OpenColonyInfo());
                disarmAll();
            }
            case COMMANDERS -> {
                host.dispatchFromUi(new GameCommand.OpenPersonnel());
                disarmAll();
            }
            case SPACE_LOCAL -> {
                host.dispatchFromUi(new GameCommand.OpenSpaceLocal());
                disarmAll();
            }
            case PILOTS ->
                PersonnelAndCommandRoomInput.switchHireRole(
                        host.audioController(),
                        host.session().admittedMediaSet().orElse(null),
                        ui,
                        StaffRole.PILOT,
                        "pilots");
            case BUILDERS ->
                PersonnelAndCommandRoomInput.switchHireRole(
                        host.audioController(),
                        host.session().admittedMediaSet().orElse(null),
                        ui,
                        StaffRole.BUILDER,
                        "builders");
            case FIGHTERS ->
                PersonnelAndCommandRoomInput.switchHireRole(
                        host.audioController(),
                        host.session().admittedMediaSet().orElse(null),
                        ui,
                        StaffRole.FIGHTER,
                        "fighters");
            case DEVELOPERS ->
                PersonnelAndCommandRoomInput.switchHireRole(
                        host.audioController(),
                        host.session().admittedMediaSet().orElse(null),
                        ui,
                        StaffRole.DEVELOPER,
                        "develope");
            case HIRE_MAN -> {
                if (PersonnelAndCommandRoomInput.handleHireCandidate(host, projection, ui)) {
                    disarmAll();
                }
            }
            case INCREASE_TAX -> ColonySurfaceInput.adjustColonyTax(host, projection, +1);
            case DECREASE_TAX -> ColonySurfaceInput.adjustColonyTax(host, projection, -1);
            case LOAD -> {
                if (DiskAndCombatInput.handleDiskLoad(host, projection, ui)) {
                    disarmAll();
                }
            }
            case SAVE -> DiskAndCombatInput.beginDiskSavePrompt(host, projection, ui);
            case EXIT_TO_DOS -> {
                host.dispatchFromUi(new GameCommand.RequestExit());
                disarmAll();
            }
            case ADD_DROIDS -> {
                var mediaSet = host.session().admittedMediaSet().orElse(null);
                var audio = host.audioController();
                if (projection.activeScreen() == NavigationScreen.COLONY_SURFACE
                        && ui.isSurfaceShowingMine()
                        && projection.campaign() instanceof CampaignView.Active active) {
                    CommandOutcome outcome = host.dispatchFromUi(
                            new GameCommand.DeployMinerDroid(active.economy().selectedBodyId()));
                    if (outcome.status() == CommandStatus.APPLIED) {
                        audio.playSfx(mediaSet, "addroid");
                    } else {
                        audio.playSfx(mediaSet, "hiba");
                        ui.triggerStatusMessage(
                                ColonySurfaceInput.mapDeployDroidRejection(outcome, ui.textCatalogue()), 60);
                    }
                    disarmAll();
                } else {
                    audio.playSfx(mediaSet, "x");
                    ui.showLocalModal("feature:droids", ui.textCatalogue().getLines(TextKey.NOTICE_DROID_UNAVAILABLE));
                }
            }
            case END_TALK -> {
                if (projection.activeScreen() == NavigationScreen.SPACE_LOCAL) {
                    ui.resetTypewriter();
                    host.dispatchFromUi(new GameCommand.AcknowledgeLocalReply());
                    disarmAll();
                }
            }
            case OK_ATTACK -> {
                if (projection.activeScreen() == NavigationScreen.GROUND_ASSIGNMENT) {
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.StartGroundBattle());
                    var mediaSet = host.session().admittedMediaSet().orElse(null);
                    if (outcome.status() == CommandStatus.APPLIED) {
                        host.audioController().playSfx(mediaSet, "attack");
                        ui.setGroundOrderMode(GroundOrderMode.NONE);
                        disarmAll();
                    } else {
                        host.audioController().playSfx(mediaSet, "hiba");
                    }
                }
            }
            case CANCEL_ATTACK -> {
                if (projection.activeScreen() == NavigationScreen.GROUND_ASSIGNMENT) {
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.CancelGroundAttack());
                    if (outcome.status() == CommandStatus.APPLIED) {
                        host.audioController()
                                .playSfx(host.session().admittedMediaSet().orElse(null), "cancel");
                        disarmAll();
                    }
                }
            }
            case ADD_TROOPER, ADD_TANK, ADD_AIRCRAFT, ADD_MISSILE -> {
                if (projection.activeScreen() == NavigationScreen.GROUND_ASSIGNMENT) {
                    GroundUnitType unitType = switch (command) {
                        case ADD_TROOPER -> GroundUnitType.TROOPER;
                        case ADD_TANK -> GroundUnitType.BATTLE_TANK;
                        case ADD_AIRCRAFT -> GroundUnitType.AIRCRAFT;
                        default -> GroundUnitType.MISSILE_LAUNCHER;
                    };
                    CommandOutcome outcome = host.dispatchFromUi(new GameCommand.AssignGroundUnitSlot(unitType));
                    var mediaSet = host.session().admittedMediaSet().orElse(null);
                    if (outcome.status() == CommandStatus.APPLIED) {
                        host.audioController().playSfx(mediaSet, "unitadd");
                        disarmAll();
                    } else {
                        host.audioController().playSfx(mediaSet, "hiba");
                    }
                }
            }
            case GROUND_RETREAT -> {
                if (projection.activeScreen() == NavigationScreen.GROUND_COMBAT) {
                    groundCombatActionsFor(host).retreat();
                    ui.setGroundOrderMode(GroundOrderMode.NONE);
                    ui.groundCombatPresentation().reset();
                    disarmAll();
                }
            }
            default -> {}
        }
    }

    /** Advances the live campaign clock by one held step when keyboard clock control is permitted. */
    boolean stepLiveClockFromKeyboard(DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        if (ui.inlineEditorKind() != DesktopUiState.InlineEditorKind.NONE
                || DesktopModalRenderer.hasBlockingModal(ui, projection)
                || !isClockLiveScreen(projection, ui)) {
            return false;
        }
        advanceClockStep(host, false);
        return true;
    }

    /** Refreshes hover caption and cursor ID for the current scene pointer coordinates. */
    void refreshHoverAtCurrentPointer(DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.EXITED
                || screen == NavigationScreen.ENTRY_MENU
                || screen == NavigationScreen.HERO_SELECTION
                || ui.inlineEditorKind() != DesktopUiState.InlineEditorKind.NONE
                || DesktopModalRenderer.hasBlockingModal(ui, projection)
                || (screen == NavigationScreen.COMMAND_ROOM && ui.heroConfirmationSplash() != null)
                || (screen == NavigationScreen.COMMAND_ROOM && ui.isCommandRoomDoorAnimating())
                || (screen == NavigationScreen.COMMAND_ROOM
                        && ui.commandRoomHologram().isActive())
                || (screen == NavigationScreen.PERSONNEL && ui.isHireAcceptancePending())
                || screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.DEFEAT_ENDING
                || screen == NavigationScreen.VICTORY_ENDING) {
            ui.setHoverCaption("");
            ui.setCursorId(0);
            return;
        }
        ToolbarSlots toolbarCmds =
                DesktopToolbarResolver.activeToolbar(host.session().catalogue(), projection, ui);
        boolean hasSecondPage = toolbarCmds.hasPageTwo();
        List<ScreenHotspot> hotspots = activeScreenHotspots(host, projection, ui);
        List<PackedHitRect> rects = hotspots.stream().map(ScreenHotspot::bounds).toList();
        boolean tradeRoutes = projection.improvementSelections().isEnabled(Improvement.TRADE_ROUTES);
        var hoverResult = ScreenHotspotTable.resolvePriority(
                ui.pointerSceneX(),
                ui.pointerSceneY(),
                (hasSecondPage ? ui.toolbarPage() : 0) + 1,
                hasSecondPage,
                isClockLiveScreen(projection, ui),
                rects);
        applyHoverFeedback(hoverResult, toolbarCmds, hotspots, tradeRoutes, ui);
    }

    void commitDiskSave(DesktopScreenHost host, int slot1To12, String labelText) {
        DiskAndCombatInput.commitDiskSave(host, slot1To12, labelText);
        disarmAll();
    }

    static List<ScreenHotspot> activeScreenHotspots(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        if (projection.activeScreen() == NavigationScreen.ENTRY_DISK
                || (projection.activeScreen() == NavigationScreen.CAMPAIGN_DISK
                        && !ui.survey().isCreditsSubscreenActive())) {
            boolean autosave = projection.improvementSelections().isEnabled(Improvement.AUTOSAVE);
            var deck = ColonyScreenHotspots.diskHotspots(autosave, ui.textCatalogue());
            return ui.isDiskTrayAnimating()
                    ? deck.stream().filter(h -> h.logicalId() <= 5).toList()
                    : deck;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return List.of();
        }
        TextCatalogue textCatalogue = ui.textCatalogue();
        return switch (projection.activeScreen()) {
            case COMMAND_ROOM ->
                ColonyScreenHotspots.commandRoomHotspots(
                        CommandRoomAndPersonnelRenderer.computeVisibleAdvisors(
                                active.economy().personnel()),
                        CommandRoomAndPersonnelRenderer.computeAdvisorCaptions(
                                active.economy().personnel(), textCatalogue),
                        textCatalogue);
            case PERSONNEL -> {
                if (ui.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE) {
                    yield ColonyScreenHotspots.advisorHotspots(textCatalogue);
                }
                List<String> names = PersonnelAndCommandRoomInput.namesForHireRole(
                        active.economy().personnel(), ui.selectedHireRole(), textCatalogue);
                yield ColonyScreenHotspots.commandersHotspots(
                        names.size() > 0 ? names.get(0) : "",
                        names.size() > 1 ? names.get(1) : "",
                        names.size() > 2 ? names.get(2) : "");
            }
            case COLONY_SURFACE -> {
                if (ui.isSurfaceShowingMine()) {
                    yield ColonyScreenHotspots.minerHotspots(textCatalogue);
                }
                if (ui.surfaceMode() == DesktopUiState.SurfaceMode.CATALOGUE_INFO
                        || ui.surfaceMode() == DesktopUiState.SurfaceMode.INSPECT) {
                    yield ColonyScreenHotspots.surfaceInfoHotspots(
                            ui.surfaceMode() == DesktopUiState.SurfaceMode.CATALOGUE_INFO, textCatalogue);
                }
                boolean buildable = ColonySurfaceInput.isSelectedBodyBuildable(active.economy());
                yield ColonyScreenHotspots.surfaceMapHotspots(buildable, textCatalogue);
            }
            case COLONY_INFO -> {
                if (ui.colonyInfoMode() == 1 || ui.colonyInfoMode() == 3) {
                    yield ColonyScreenHotspots.planetInfoReturnHotspots(textCatalogue);
                }
                yield ColonyScreenHotspots.planetInfoMode0Hotspots(textCatalogue);
            }
            case SPACE_LOCAL -> {
                var local = active.economy().spaceLocal();
                if (local.pendingOffer() instanceof SpaceLocalView.PendingOfferView.Active offer) {
                    yield ColonyScreenHotspots.spaceLocalDialogueHotspots(offer.replied(), textCatalogue);
                }
                yield ColonyScreenHotspots.spaceLocalBarHotspots(
                        SpaceLocalAndDiplomacyRenderer.barPatronsVisible(local),
                        SpaceLocalAndDiplomacyRenderer.barPatronCaptions(local, textCatalogue));
            }
            case ALIEN_TALK -> {
                boolean lockedReply =
                        active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk
                                && talk.locked();
                yield ColonyScreenHotspots.alienTalkHotspots(lockedReply, textCatalogue);
            }
            case ALIEN_SCENE -> ColonyScreenHotspots.alienSceneHotspots();
            case MAIN_COMPUTER -> ColonyScreenHotspots.mainComputerHotspots(textCatalogue);
            case SPACE_COMBAT -> ColonyScreenHotspots.spaceCombatHotspots();
            case SPACE_COMBAT_RESULT -> ColonyScreenHotspots.spaceCombatResultHotspots();
            case GROUND_ASSIGNMENT -> ColonyScreenHotspots.groundAssignmentHotspots(textCatalogue);
            case GROUND_COMBAT ->
                ColonyScreenHotspots.groundCombatHotspots(
                        ui.groundOrderMode() != GroundOrderMode.NONE ? 5 : 0, textCatalogue);
            case GROUND_COMBAT_RESULT -> ColonyScreenHotspots.groundCombatResultHotspots();
            case DEFEAT_ENDING -> ColonyScreenHotspots.defeatEndingHotspots();
            case VICTORY_ENDING -> ColonyScreenHotspots.victoryEndingHotspots();
            case COLONISATION ->
                ColonyScreenHotspots.colonisationHotspots(
                        DesktopWorldTextCatalogue.colonisationStarterCaptions(textCatalogue), textCatalogue);
            case CAMPAIGN_DISK, RESEARCH, INFO_BUY, STAR_MAP, MESSAGES_LOG ->
                SurveyDesktopInput.resolveScreenHotspots(
                        host.session().catalogue(), active, projection.activeScreen(), ui);
            case SHIP_INFO,
                    FLEET_CONTROL,
                    CARGO_MANIFEST,
                    DESTINATION_PICKER,
                    NEW_FLEET_GROUP,
                    GROUP_COMPOSITION,
                    TRADE_ROUTE_INSPECTOR ->
                FleetDesktopInput.resolveScreenHotspots(
                        host.session().catalogue(), active, projection.activeScreen(), ui);
            default -> List.of();
        };
    }

    /**
     * Returns whether automatic {@code 60 Hz} strategic clock ticking may dispatch an opportunity right now, excluding
     * paused screens, blocking modals, blocking inline text editors, and blocking desktop overlays.
     */
    static boolean canAutoAdvanceClock(SessionProjection projection, DesktopUiState ui) {
        return isClockLiveScreen(projection, ui)
                && !DesktopModalRenderer.hasBlockingModal(ui, projection)
                && ui.inlineEditorKind() == DesktopUiState.InlineEditorKind.NONE
                && !ui.isPrisonerIntroActive();
    }

    /** Advances the campaign clock by one passive {@code 60 Hz} opportunity step when allowed. */
    void stepPassiveClock(DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        if (!canAutoAdvanceClock(projection, ui)) {
            return;
        }
        host.dispatchFromUi(new GameCommand.AdvanceOpportunity(Phase.WAITING));
    }

    static boolean isClockLiveScreen(SessionProjection projection, DesktopUiState ui) {
        if (projection.activeScreen() == NavigationScreen.ENTRY_DISK
                || projection.activeScreen() == NavigationScreen.CAMPAIGN_DISK
                || projection.activeScreen() == NavigationScreen.COLONISATION
                || projection.activeScreen() == NavigationScreen.DESTINATION_PICKER
                || projection.activeScreen() == NavigationScreen.NEW_FLEET_GROUP
                || projection.activeScreen() == NavigationScreen.ALIEN_TALK
                || projection.activeScreen() == NavigationScreen.ALIEN_SCENE
                || projection.activeScreen() == NavigationScreen.SPACE_COMBAT
                || projection.activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT
                || projection.activeScreen() == NavigationScreen.GROUND_ASSIGNMENT
                || projection.activeScreen() == NavigationScreen.GROUND_COMBAT
                || projection.activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT
                || projection.activeScreen() == NavigationScreen.DEFEAT_ENDING
                || projection.activeScreen() == NavigationScreen.VICTORY_ENDING) {
            return false;
        }
        if (ui.survey().isSatelliteAnimActive()) {
            return false;
        }
        if (projection.activeScreen() == NavigationScreen.COMMAND_ROOM
                && (ui.heroConfirmationSplash() != null
                        || ui.isCommandRoomDoorAnimating()
                        || ui.commandRoomHologram().isActive())) {
            return false;
        }
        if (projection.activeScreen() == NavigationScreen.PERSONNEL
                && (ui.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE
                        || ui.isHireAcceptancePending())) {
            return false;
        }
        if (projection.activeScreen() == NavigationScreen.SPACE_LOCAL
                && projection.campaign() instanceof CampaignView.Active active
                && active.economy().spaceLocal().pendingOffer() instanceof SpaceLocalView.PendingOfferView.Active) {
            return false;
        }
        return projection.campaign() instanceof CampaignView.Active active
                && !(active.economy().manufacturing().editor()
                        instanceof ManufacturingView.ActiveManufacturingEditorView.Open);
    }

    private void updateDialogueHover(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            ScreenHotspotTable.HotspotResult hit,
            int sx,
            int sy) {
        boolean onScreen = hit instanceof ScreenHotspotTable.HotspotResult.Screen;
        switch (projection.activeScreen()) {
            case PERSONNEL -> {
                if (ui.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE) {
                    ui.setAdvisorHoverRow(onScreen ? PersonnelAndCommandRoomInput.advisorHoverRowAt(sx, sy, ui) : 0);
                }
            }
            case SPACE_LOCAL ->
                ui.setBarHoverRow(onScreen ? DiplomacyAndLocalInput.barHoverRowAt(host, sx, sy, projection) : 0);
            case ALIEN_TALK ->
                ui.setAlienTalkHoverRow(
                        onScreen ? DiplomacyAndLocalInput.alienTalkHoverRowAt(host, sx, sy, projection) : 0);
            default -> {}
        }
    }

    private void selectHeroAt(DesktopScreenHost host, DesktopUiState ui, int sx, int sy) {
        List<ScreenHotspot> halves = ColonyScreenHotspots.heroSelectionHotspots();
        HeroId selected = null;
        if (halves.get(0).bounds().contains(sx, sy)) {
            selected = HeroId.HERO_TWO;
        } else if (halves.get(1).bounds().contains(sx, sy)) {
            selected = HeroId.HERO_ONE;
        }
        if (selected != null) {
            host.dispatchFromUi(new GameCommand.SelectHero(selected));
            disarmAll();
        }
    }

    private void applyHoverFeedback(
            ScreenHotspotTable.HotspotResult result,
            ToolbarSlots toolbarCmds,
            List<ScreenHotspot> hotspots,
            boolean tradeRoutes,
            DesktopUiState ui) {
        switch (result) {
            case ScreenHotspotTable.HotspotResult.Toolbar(ScreenToolbar.ToolbarHit hit) -> {
                ui.setCursorId(0);
                switch (hit) {
                    case ScreenToolbar.ToolbarHit.PageToggle() -> ui.setHoverCaption("");
                    case ScreenToolbar.ToolbarHit.Slot slot ->
                        ui.setHoverCaption(toolbarCmds
                                .commandAt(slot)
                                .map(cmd -> cmd.hoverCaption(tradeRoutes, ui.textCatalogue()))
                                .orElse(""));
                }
            }
            case ScreenHotspotTable.HotspotResult.ClockControl() -> {
                ui.setHoverCaption(ui.textCatalogue().get(TextKey.CHROME_CLOCK_HOVER));
                ui.setCursorId(0);
            }
            case ScreenHotspotTable.HotspotResult.Screen(int idx) -> {
                if (idx >= 0 && idx < hotspots.size()) {
                    var hs = hotspots.get(idx);
                    ui.setHoverCaption(hs.caption());
                    ui.setCursorId(hs.cursorId());
                } else {
                    ui.setHoverCaption("");
                    ui.setCursorId(0);
                }
            }
            case ScreenHotspotTable.HotspotResult.Miss() -> {
                ui.setHoverCaption("");
                ui.setCursorId(0);
            }
        }
    }

    private boolean consumeFadeOutClick(DesktopUiState ui) {
        boolean wasFadeOut = ui.isSceneFadeOutActive();
        ui.finishScreenTransitions();
        if (wasFadeOut) {
            disarmAll();
            return true;
        }
        return false;
    }

    private boolean dispatchResolvedClick(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            ScreenHotspotTable.HotspotResult hit,
            ToolbarSlots toolbarCmds,
            List<ScreenHotspot> hotspots,
            int activeButtons,
            boolean shiftHeld,
            int sx,
            int sy) {
        boolean wasFadeOut = ui.isSceneFadeOutActive();
        ui.finishScreenTransitions();
        if (wasFadeOut
                && (hit instanceof ScreenHotspotTable.HotspotResult.Screen
                        || hit instanceof ScreenHotspotTable.HotspotResult.Miss)) {
            disarmAll();
            return false;
        }
        return switch (hit) {
            case ScreenHotspotTable.HotspotResult.Toolbar(ScreenToolbar.ToolbarHit tbHit) -> {
                switch (tbHit) {
                    case ScreenToolbar.ToolbarHit.PageToggle() -> {
                        host.audioController()
                                .playSfx(host.session().admittedMediaSet().orElse(null), "icon");
                        ui.toggleToolbarPage(
                                projection.activeScreen(),
                                toolbarCmds,
                                projection.improvementSelections().isEnabled(Improvement.TRADE_ROUTES));
                    }
                    case ScreenToolbar.ToolbarHit.Slot slot ->
                        toolbarCmds.commandAt(slot).ifPresent(cmd -> executeToolbarCommand(host, projection, ui, cmd));
                }
                yield false;
            }
            case ScreenHotspotTable.HotspotResult.ClockControl() ->
                handleClockClick(host, projection, ui, activeButtons);
            case ScreenHotspotTable.HotspotResult.Screen(int idx) -> {
                if (idx >= 0 && idx < hotspots.size()) {
                    handleScreenHotspotPress(host, projection, ui, hotspots.get(idx), activeButtons, shiftHeld, sx, sy);
                }
                yield false;
            }
            case ScreenHotspotTable.HotspotResult.Miss() -> {
                if (ui.isTypewriterTyping() && isTypewriterTextClick(projection, ui, sy)) {
                    ui.completeTypewriter();
                    disarmAll();
                } else if (projection.activeScreen() == NavigationScreen.PERSONNEL
                        && ui.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE
                        && sy >= 49
                        && sy < 93
                        && projection.campaign() instanceof CampaignView.Active active
                        && active.economy().diplomacy().interaction() instanceof ActiveInteractionView.Advisor adv
                        && adv.locked()) {
                    host.dispatchFromUi(new GameCommand.AcknowledgeAdvisorReply());
                    ui.clearAdvisorTranscript();
                    ui.resetTypewriter();
                    disarmAll();
                }
                yield false;
            }
        };
    }

    private boolean handleClockClick(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui, int activeButtons) {
        if (!isClockLiveScreen(projection, ui)) {
            return false;
        }
        commitPendingFleetRenameIfNeeded(host, projection, ui);
        boolean fast = (activeButtons & PointerButtons.RIGHT_BUTTON_BIT) != 0;
        ui.setActiveHold(fast ? DesktopUiState.ActiveHold.CLOCK_FAST : DesktopUiState.ActiveHold.CLOCK_SLOW);
        if (fast) {
            advanceClockStep(host, true);
            return true;
        }
        if (projection.campaign() instanceof CampaignView.Active active
                && !active.owedHourPending()
                && active.opportunityCounter() < 95) {
            host.dispatchFromUi(new GameCommand.BoostClock(ClockGesture.LEFT_HELD));
            return true;
        }
        return false;
    }

    private void advanceClockStep(DesktopScreenHost host, boolean fast) {
        SessionProjection current = host.session().gateway().readProjection();
        if (!(current.campaign() instanceof CampaignView.Active active)) {
            return;
        }
        if (active.owedHourPending()) {
            host.dispatchFromUi(new GameCommand.AdvanceOpportunity(Phase.WAITING));
            return;
        }
        if (fast) {
            if (active.opportunityCounter() < 100) {
                host.dispatchFromUi(new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            }
            host.dispatchFromUi(new GameCommand.AdvanceOpportunity(Phase.WAITING));
        } else {
            if (active.opportunityCounter() < 95) {
                host.dispatchFromUi(new GameCommand.BoostClock(ClockGesture.LEFT_HELD));
            }
            host.dispatchFromUi(new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private void continueActiveHold(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            int activeButtons,
            int sx,
            int sy,
            boolean stepRateBasedHolds) {
        if (isRateBasedHold(ui.activeHold())) {
            updateRateBasedHold(host, projection, ui, activeButtons, sx, sy, stepRateBasedHolds);
            return;
        }
        switch (ui.activeHold()) {
            case SURFACE_RADAR_DRAG -> {
                int[] mapDim = ColonySurfaceInput.mapDimensions(host, projection);
                if (ColonySurfaceInput.isSurfaceMapMode(projection, ui)
                        && sx >= 0
                        && sx <= 88
                        && sy >= 138
                        && sy <= 199) {
                    ColonySurfaceInput.centreRadarScroll(ui, sx, sy, mapDim[0], mapDim[1]);
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case ADVISOR_MENU_DRAG -> {
                int row = PersonnelAndCommandRoomInput.advisorHoverRowAt(sx, sy, ui);
                if (row <= 0) {
                    ui.setAdvisorHoverRow(0);
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                } else {
                    ui.setAdvisorHoverRow(row);
                }
            }
            case BAR_MENU_DRAG -> {
                int row = DiplomacyAndLocalInput.barHoverRowAt(host, sx, sy, projection);
                if (row <= 0) {
                    ui.setBarHoverRow(0);
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                } else {
                    ui.setBarHoverRow(row);
                }
            }
            case ALIEN_TALK_MENU_DRAG -> {
                int row = DiplomacyAndLocalInput.alienTalkHoverRowAt(host, sx, sy, projection);
                if (row <= 0) {
                    ui.setAlienTalkHoverRow(0);
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                } else {
                    ui.setAlienTalkHoverRow(row);
                }
            }
            case DISK_SLOT_DRAG -> {
                boolean autosave = projection.improvementSelections().isEnabled(Improvement.AUTOSAVE);
                PackedHitRect slotRect =
                        autosave ? PackedHitRect.of(11, 58, 130, 117) : PackedHitRect.of(11, 64, 130, 108);
                if (slotRect.contains(sx, sy)) {
                    DiskAndCombatInput.selectDiskSlotAtY(ui, sy, autosave);
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case MAIN_COMPUTER_SCROLL_DRAG -> {
                PackedHitRect scrollRect = PackedHitRect.of(308, 55, 12, 140);
                if (scrollRect.contains(sx, sy)
                        && projection.activeScreen() == NavigationScreen.MAIN_COMPUTER
                        && projection.campaign() instanceof CampaignView.Active active) {
                    ui.scrollMainComputerToY(
                            sy, active.economy().mainComputer().rows().size());
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            default -> {}
        }
    }

    private boolean updateRateBasedHold(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            int activeButtons,
            int sx,
            int sy,
            boolean performStep) {
        switch (ui.activeHold()) {
            case CLOCK_FAST -> {
                if ((activeButtons & PointerButtons.RIGHT_BUTTON_BIT) != 0
                        && ScreenHotspotTable.DEFAULT_CLOCK_CONTROL.contains(sx, sy)
                        && isClockLiveScreen(projection, ui)) {
                    if (performStep) {
                        advanceClockStep(host, true);
                        return true;
                    }
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case CLOCK_SLOW -> {
                if ((activeButtons & PointerButtons.LEFT_BUTTON_BIT) != 0
                        && (activeButtons & PointerButtons.RIGHT_BUTTON_BIT) == 0
                        && ScreenHotspotTable.DEFAULT_CLOCK_CONTROL.contains(sx, sy)
                        && isClockLiveScreen(projection, ui)) {
                    if (performStep) {
                        advanceClockStep(host, false);
                        return true;
                    }
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case SURFACE_EDGE_LEFT -> {
                if (ColonySurfaceInput.isSurfaceMapMode(projection, ui)
                        && sx >= 89
                        && sx <= 92
                        && sy >= 53
                        && sy <= 196) {
                    if (performStep) {
                        int[] mapDim = ColonySurfaceInput.mapDimensions(host, projection);
                        ui.scrollSurfaceBy(-1, 0, mapDim[0], mapDim[1]);
                    }
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case SURFACE_EDGE_RIGHT -> {
                if (ColonySurfaceInput.isSurfaceMapMode(projection, ui)
                        && sx >= 317
                        && sx <= 319
                        && sy >= 53
                        && sy <= 196) {
                    if (performStep) {
                        int[] mapDim = ColonySurfaceInput.mapDimensions(host, projection);
                        ui.scrollSurfaceBy(1, 0, mapDim[0], mapDim[1]);
                    }
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case SURFACE_EDGE_UP -> {
                if (ColonySurfaceInput.isSurfaceMapMode(projection, ui)
                        && sx >= 93
                        && sx <= 316
                        && sy >= 49
                        && sy <= 52) {
                    if (performStep) {
                        int[] mapDim = ColonySurfaceInput.mapDimensions(host, projection);
                        ui.scrollSurfaceBy(0, -1, mapDim[0], mapDim[1]);
                    }
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case SURFACE_EDGE_DOWN -> {
                if (ColonySurfaceInput.isSurfaceMapMode(projection, ui)
                        && sx >= 93
                        && sx <= 316
                        && sy >= 197
                        && sy <= 199) {
                    if (performStep) {
                        int[] mapDim = ColonySurfaceInput.mapDimensions(host, projection);
                        ui.scrollSurfaceBy(0, 1, mapDim[0], mapDim[1]);
                    }
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case SURFACE_RIGHT_DRAG -> {
                if (ColonySurfaceInput.isSurfaceMapMode(projection, ui)
                        && (activeButtons & PointerButtons.RIGHT_BUTTON_BIT) != 0) {
                    if (performStep) {
                        int[] mapDim = ColonySurfaceInput.mapDimensions(host, projection);
                        int code = SurfaceScrollGrid.directionCodeAt(sx, sy);
                        var delta = SurfaceScrollGrid.deltaForDirection(code);
                        ui.scrollSurfaceBy(delta.dx(), delta.dy(), mapDim[0], mapDim[1]);
                    }
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case INFO_BUY_SCROLL_UP -> {
                if ((activeButtons & PointerButtons.LEFT_BUTTON_BIT) != 0
                        && projection.activeScreen() == NavigationScreen.INFO_BUY
                        && ui.survey().isInfoBuyListMode()
                        && SurveyDesktopInput.isInfoBuyScrollHoldHit(true, sx, sy)
                        && projection.campaign() instanceof CampaignView.Active active) {
                    if (performStep) {
                        int total =
                                SurveyUiState.unlockedEntries(active.economy()).size();
                        ui.survey().stepInfoBuyScrollHold(-1, total);
                    }
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case INFO_BUY_SCROLL_DOWN -> {
                if ((activeButtons & PointerButtons.LEFT_BUTTON_BIT) != 0
                        && projection.activeScreen() == NavigationScreen.INFO_BUY
                        && ui.survey().isInfoBuyListMode()
                        && SurveyDesktopInput.isInfoBuyScrollHoldHit(false, sx, sy)
                        && projection.campaign() instanceof CampaignView.Active active) {
                    if (performStep) {
                        int total =
                                SurveyUiState.unlockedEntries(active.economy()).size();
                        ui.survey().stepInfoBuyScrollHold(1, total);
                    }
                } else {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case SHIP_COUNT -> {
                var change = ui.heldShipChange();
                int button = change.delta() > 0 ? PointerButtons.LEFT_BUTTON_BIT : PointerButtons.RIGHT_BUTTON_BIT;
                if (activeButtons != button
                        || projection.activeScreen() != NavigationScreen.GROUP_COMPOSITION
                        || !(projection.campaign() instanceof CampaignView.Active active)
                        || !change.fleetId()
                                .equals(FleetDesktopInput.selectedGroupId(
                                        active.economy().fleets()))
                        || change.category() != ui.fleet().compositionCategory()
                        || ui.fleet().isGroupRenameActive()
                        || !isPointerInsideHotspot(host, projection, ui, 8 + change.shipSlot(), sx, sy)) {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                } else if (performStep
                        && ui.stepShipHoldTick()
                        && host.dispatchFromUi(change).status() != CommandStatus.APPLIED) {
                    ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
                }
            }
            case CARGO_TRANSFER -> {
                int holdButtonBit =
                        ui.isCargoTransferHoldLeft() ? PointerButtons.LEFT_BUTTON_BIT : PointerButtons.RIGHT_BUTTON_BIT;
                if ((activeButtons & holdButtonBit) != 0
                        && projection.activeScreen() == NavigationScreen.CARGO_MANIFEST
                        && ui.localModal() == null
                        && isPointerInsideHotspot(host, projection, ui, ui.cargoTransferHotspotId(), sx, sy)
                        && projection.campaign() instanceof CampaignView.Active active) {
                    if (performStep && ui.stepCargoTransferHoldTick()) {
                        FleetDesktopInput.executeCargoTransferStep(
                                host,
                                active,
                                ui,
                                ui.cargoTransferHotspotId(),
                                ui.isCargoTransferHoldLeft(),
                                host.audioController(),
                                host.session().admittedMediaSet().orElse(null));
                    }
                } else {
                    ui.clearCargoTransferHold();
                }
            }
            default -> {}
        }
        return false;
    }

    private static boolean isRateBasedHold(DesktopUiState.ActiveHold hold) {
        return switch (hold) {
            case CLOCK_SLOW,
                    CLOCK_FAST,
                    SURFACE_EDGE_LEFT,
                    SURFACE_EDGE_RIGHT,
                    SURFACE_EDGE_UP,
                    SURFACE_EDGE_DOWN,
                    SURFACE_RIGHT_DRAG,
                    INFO_BUY_SCROLL_UP,
                    INFO_BUY_SCROLL_DOWN,
                    SHIP_COUNT,
                    CARGO_TRANSFER -> true;
            case NONE,
                    SURFACE_RADAR_DRAG,
                    ADVISOR_MENU_DRAG,
                    BAR_MENU_DRAG,
                    ALIEN_TALK_MENU_DRAG,
                    DISK_SLOT_DRAG,
                    MAIN_COMPUTER_SCROLL_DRAG -> false;
        };
    }

    private void endActiveDragHold(DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        var hold = ui.activeHold();
        ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
        if (hold == DesktopUiState.ActiveHold.CARGO_TRANSFER) {
            ui.clearCargoTransferHold();
        } else if (hold == DesktopUiState.ActiveHold.ADVISOR_MENU_DRAG) {
            int row = ui.advisorHoverRow();
            ui.setAdvisorHoverRow(0);
            if (row > 0 && PersonnelAndCommandRoomInput.executeAdvisorMenuChoice(host, ui, row)) {
                disarmAll();
            }
        } else if (hold == DesktopUiState.ActiveHold.BAR_MENU_DRAG) {
            int row = ui.barHoverRow();
            ui.setBarHoverRow(0);
            int questionId = DiplomacyAndLocalInput.wrappedBarQuestionIdAtRow(host, projection, row);
            if (questionId > 0) {
                host.dispatchFromUi(new GameCommand.ChooseLocalQuestion(questionId));
                disarmAll();
            }
        } else if (hold == DesktopUiState.ActiveHold.ALIEN_TALK_MENU_DRAG) {
            int row = ui.alienTalkHoverRow();
            ui.setAlienTalkHoverRow(0);
            int questionLine = DiplomacyAndLocalInput.wrappedAlienTalkQuestionLineAtRow(host, projection, row);
            if (questionLine > 0) {
                ui.resetTypewriter();
                host.dispatchFromUi(new GameCommand.AnswerAlienTalk(questionLine));
                disarmAll();
            }
        }
    }

    private static void resetOffSceneDragHolds(DesktopUiState ui) {
        ui.setAdvisorHoverRow(0);
        ui.setBarHoverRow(0);
        ui.setAlienTalkHoverRow(0);
        ui.clearCargoTransferHold();
        ui.setActiveHold(DesktopUiState.ActiveHold.NONE);
    }

    private void handleScreenHotspotPress(
            DesktopScreenHost host,
            SessionProjection projection,
            DesktopUiState ui,
            ScreenHotspot hotspot,
            int activeButtons,
            boolean shiftHeld,
            int sx,
            int sy) {
        if (projection.activeScreen() == NavigationScreen.ENTRY_DISK
                || projection.activeScreen() == NavigationScreen.CAMPAIGN_DISK) {
            if (projection.activeScreen() == NavigationScreen.CAMPAIGN_DISK
                    && ui.survey().isCreditsSubscreenActive()) {
                return;
            }
            DiskAndCombatInput.handleDiskHotspot(host, projection, ui, hotspot.logicalId(), sy);
            return;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return;
        }
        switch (projection.activeScreen()) {
            case COMMAND_ROOM -> {
                if (PersonnelAndCommandRoomInput.handleCommandRoomHotspot(host, ui, hotspot)) {
                    disarmAll();
                }
            }
            case PERSONNEL -> {
                if (ui.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE) {
                    int row = PersonnelAndCommandRoomInput.advisorHoverRowAt(sx, sy, ui);
                    if (row > 0) {
                        ui.setAdvisorHoverRow(row);
                        ui.setActiveHold(DesktopUiState.ActiveHold.ADVISOR_MENU_DRAG);
                    } else if (ui.isTypewriterTyping() && sy >= 49 && sy < 93) {
                        ui.completeTypewriter();
                        disarmAll();
                    }
                } else {
                    PersonnelAndCommandRoomInput.handleCommandersHotspot(
                            active.economy().personnel(), ui, hotspot.logicalId());
                }
            }
            case COLONY_SURFACE -> {
                if (ColonySurfaceInput.handleHotspot(
                        host, projection, active, ui, hotspot.logicalId(), activeButtons, shiftHeld, sx, sy)) {
                    disarmAll();
                }
            }
            case COLONY_INFO -> {
                if (ColonySurfaceInput.handleColonyInfoHotspot(host, active, ui, hotspot.logicalId())) {
                    disarmAll();
                }
            }
            case SPACE_LOCAL -> {
                if (DiplomacyAndLocalInput.handleSpaceLocalHotspot(host, active, ui, hotspot.logicalId(), sx, sy)) {
                    disarmAll();
                }
            }
            case ALIEN_TALK -> {
                if (DiplomacyAndLocalInput.handleAlienTalkHotspot(host, active, ui, sx, sy)) {
                    disarmAll();
                }
            }
            case COLONISATION -> ColonySurfaceInput.handleColonisationHotspot(host, active, ui, hotspot.logicalId());
            case ALIEN_SCENE -> {
                host.dispatchFromUi(new GameCommand.DismissAlienScene());
                disarmAll();
            }
            case MAIN_COMPUTER -> {
                if (hotspot.logicalId() == 1) {
                    ui.scrollMainComputerToY(
                            sy, active.economy().mainComputer().rows().size());
                    ui.setActiveHold(DesktopUiState.ActiveHold.MAIN_COMPUTER_SCROLL_DRAG);
                }
            }
            case RESEARCH, INFO_BUY, STAR_MAP, MESSAGES_LOG ->
                SurveyDesktopInput.handleScreenHotspot(
                        host, active, projection.activeScreen(), ui, hotspot, activeButtons, sy);
            case SHIP_INFO,
                    FLEET_CONTROL,
                    CARGO_MANIFEST,
                    DESTINATION_PICKER,
                    NEW_FLEET_GROUP,
                    GROUP_COMPOSITION,
                    TRADE_ROUTE_INSPECTOR ->
                FleetDesktopInput.handleScreenHotspot(
                        host, active, projection.activeScreen(), ui, hotspot, activeButtons);
            case GROUND_ASSIGNMENT -> {
                if (DiskAndCombatInput.handleGroundAssignmentHotspot(host, hotspot.logicalId(), activeButtons)) {
                    disarmAll();
                }
            }
            case GROUND_COMBAT ->
                ui.groundCombatPresentation()
                        .handleScreenClick(
                                active.economy().groundCombat().pendingEncounter(),
                                ui,
                                groundCombatActionsFor(host),
                                hotspot.logicalId(),
                                activeButtons,
                                sx,
                                sy);
            default -> {}
        }
    }

    private void dismissNonEditableModal(DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        if (ui.localModal() != null && !ui.localModal().editable()) {
            ui.clearLocalModal();
            return;
        }
        if (projection.campaign() instanceof CampaignView.Active active
                && !(active.pendingNotice() instanceof PendingNoticeView.None)) {
            if (active.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt prompt) {
                if (ui.isDiscoveryAnnouncementActive(prompt.noticeId())) {
                    ui.advanceDiscoveryToNaming(prompt.noticeId(), prompt.currentName());
                }
                return;
            }
            String noticeId = DesktopInputSupport.noticeIdOf(active.pendingNotice());
            if (noticeId != null) {
                host.dispatchFromUi(new GameCommand.AcknowledgeNotice(noticeId));
            }
        }
    }

    private static boolean isPointerInsideHotspot(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui, int hotspotId, int sx, int sy) {
        if (hotspotId <= 0) {
            return false;
        }
        for (var hs : activeScreenHotspots(host, projection, ui)) {
            if (hs.logicalId() == hotspotId) {
                return hs.bounds().contains(sx, sy);
            }
        }
        return false;
    }

    private static boolean isTypewriterTextClick(SessionProjection projection, DesktopUiState ui, int sy) {
        if (projection.activeScreen() == NavigationScreen.PERSONNEL) {
            if (ui.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.COMMANDERS_HIRING) {
                return sy >= 164;
            }
            return sy >= 49 && sy < 93;
        }
        if (projection.activeScreen() == NavigationScreen.CAMPAIGN_DISK
                && ui.survey().isCreditsSubscreenActive()) {
            return sy >= 49;
        }
        return ((projection.activeScreen() == NavigationScreen.SPACE_LOCAL
                                && projection.campaign() instanceof CampaignView.Active active
                                && active.economy().spaceLocal().pendingOffer()
                                        instanceof SpaceLocalView.PendingOfferView.Active offer
                                && offer.replied())
                        || (projection.activeScreen() == NavigationScreen.ALIEN_TALK
                                && projection.campaign() instanceof CampaignView.Active activeTalk
                                && activeTalk.economy().diplomacy().interaction()
                                        instanceof ActiveInteractionView.AlienTalk talk
                                && talk.locked()))
                && sy >= 49;
    }

    private static void commitPendingFleetRenameIfNeeded(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        if (projection.activeScreen() == NavigationScreen.GROUP_COMPOSITION
                && projection.campaign() instanceof CampaignView.Active active
                && ui.fleet().isGroupRenameActive()) {
            FleetDesktopInput.commitInlineGroupRename(host, active, ui);
        }
    }

    private void dispatchEntryMenuAction(DesktopScreenHost host, EntryMenuAction action) {
        if (action == EntryMenuAction.REPLAY_INTRO) {
            host.startOpeningIntro();
        } else {
            host.dispatchFromUi(toEntryMenuCommand(action));
        }
        disarmAll();
    }

    private static GameCommand toEntryMenuCommand(EntryMenuAction action) {
        return switch (action) {
            case OPEN_NEW_GAME_SETUP -> new GameCommand.OpenNewGameSetup();
            case OPEN_ENTRY_DISK -> new GameCommand.OpenEntryDisk();
            case REQUEST_EXIT -> new GameCommand.RequestExit();
            case REPLAY_INTRO ->
                throw new IllegalStateException("REPLAY_INTRO is handled directly by DesktopApplication");
        };
    }

    private static GroundCombatActions groundCombatActionsFor(DesktopScreenHost host) {
        Objects.requireNonNull(host, "host");
        return new GroundCombatActions(host::dispatchFromUi, new GroundCombatActions.AudioSink() {
            @Override
            public void playGroundSfx(int groundSoundId) {
                host.audioController()
                        .playGroundSfx(host.session().admittedMediaSet().orElse(null), groundSoundId);
            }

            @Override
            public void playNamedSfx(String cueName) {
                host.audioController().playSfx(host.session().admittedMediaSet().orElse(null), cueName);
            }

            @Override
            public void stopRegularVoices() {
                host.audioController().stopRegularVoices();
            }
        });
    }
}
