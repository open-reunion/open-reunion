package org.openreunion.session.workflow;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.OreKind;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.Improvement;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Engine-internal command dispatcher executing session navigation, setup, active campaign, tactical combat, and
 * persistence commands against {@link SessionWorkflowState}.
 *
 * <p>Callers must hold {@code state}'s owning {@link SessionLock} throughout {@link #handle(SessionWorkflowState,
 * GameCommand)}; calling without that lock fails fast with {@link IllegalStateException}.
 */
public final class SessionCommandHandler {
    private SessionCommandHandler() {}

    /**
     * Executes {@code command} against {@code state} and returns an immutable {@link CommandDispatchResult}. Throws
     * {@link IllegalStateException} unless the owning {@link SessionLock} is held by the current thread.
     */
    public static CommandDispatchResult handle(SessionWorkflowState state, GameCommand command) {
        return handle(state, null, 0L, command);
    }

    /**
     * Executes {@code command} against {@code state} using {@code catalogue} and {@code campaignSeed} when initialising
     * a new campaign. Throws {@link IllegalStateException} unless the owning {@link SessionLock} is held by the current
     * thread.
     */
    public static CommandDispatchResult handle(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long campaignSeed, GameCommand command) {
        return handle(
                state,
                catalogue,
                () -> new ReunionLcg32(campaignSeed),
                () -> 0L,
                0L,
                false,
                SaveStorage.unavailable(),
                command);
    }

    /**
     * Executes {@code command} against {@code state} with full persistence and fault-recovery context. Throws
     * {@link IllegalStateException} unless the owning {@link SessionLock} is held by the current thread.
     */
    public static CommandDispatchResult handle(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            Supplier<SemanticRandom> newGameRandom,
            LongSupplier freshLoadSeed,
            long currentRevision,
            boolean sessionFaulted,
            SaveStorage saveStorage,
            GameCommand command) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(saveStorage, "saveStorage");
        Objects.requireNonNull(command, "command");
        state.requireLockHeld();
        state.clearClockOnlyProjectionReuse();

        if (sessionFaulted) {
            if (command instanceof GameCommand.LoadSave(SaveSlot slot)) {
                return PersistenceCommandHandler.handleLoadSave(
                        state, catalogue, freshLoadSeed, currentRevision, true, saveStorage, slot);
            }
            return new CommandDispatchResult.Rejected(
                    RejectionReason.SESSION_FAULTED, "Session is faulted; only LoadSave recovery is permitted");
        }

        if (state.owedHourPending()
                && SessionCommandSupport.isCampaignScreen(state.activeScreen())
                && !(command instanceof GameCommand.AdvanceOpportunity
                        || command instanceof GameCommand.RequestSave
                        || command instanceof GameCommand.CancelSave
                        || command instanceof GameCommand.RequestExit)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Continue the admitted hour before issuing another gameplay command");
        }

        return switch (command) {
            case GameCommand.SelectMediaDirectory(Path directory) ->
                SessionSetupCommandHandler.handleSelectMedia(state, directory);
            case GameCommand.RetryMedia() -> SessionSetupCommandHandler.handleRetryMedia(state);
            case GameCommand.CancelMediaSelection() -> SessionSetupCommandHandler.handleCancelMedia(state);
            case GameCommand.OpenMediaSelection() -> SessionSetupCommandHandler.handleOpenMediaSelection(state);
            case GameCommand.OpenNewGameSetup() -> SessionSetupCommandHandler.handleOpenNewGameSetup(state);
            case GameCommand.OpenEntryDisk() -> SessionSetupCommandHandler.handleOpenEntryDisk(state);
            case GameCommand.SetImprovement(Improvement improvement, boolean enabled) ->
                SessionSetupCommandHandler.handleSetImprovement(state, improvement, enabled);
            case GameCommand.AdvanceFromNewGameSetup() -> SessionSetupCommandHandler.handleAdvanceFromSetup(state);
            case GameCommand.SelectHero(HeroId hero) ->
                SessionSetupCommandHandler.handleSelectHero(state, catalogue, newGameRandom, currentRevision, hero);
            case GameCommand.ReturnToEntryMenu() -> SessionSetupCommandHandler.handleReturnToEntryMenu(state);
            case GameCommand.ReturnToNewGameSetup() -> SessionSetupCommandHandler.handleReturnToSetup(state);
            case GameCommand.BoostClock(ClockGesture gesture) ->
                CampaignClockCommandHandler.handleBoostClock(state, gesture);
            case GameCommand.AdvanceOpportunity(Phase phase) ->
                CampaignClockCommandHandler.handleAdvanceOpportunity(
                        state, catalogue, currentRevision, saveStorage, phase);
            case GameCommand.AcknowledgeNotice(String noticeId) ->
                CampaignClockCommandHandler.handleAcknowledgeNotice(
                        state, catalogue, currentRevision, saveStorage, noticeId);
            case GameCommand.AcknowledgeDiscoveryNaming(String noticeId, String chosenName) ->
                CampaignClockCommandHandler.handleAcknowledgeDiscoveryNaming(
                        state, catalogue, currentRevision, saveStorage, noticeId, chosenName);
            case GameCommand.OpenCampaignDisk() -> CampaignNavigationCommandHandler.handleOpenCampaignDisk(state);
            case GameCommand.OpenColonySurface() ->
                CampaignNavigationCommandHandler.handleOpenColonyScreen(state, NavigationScreen.COLONY_SURFACE);
            case GameCommand.OpenColonyInfo() ->
                CampaignNavigationCommandHandler.handleOpenColonyScreen(state, NavigationScreen.COLONY_INFO);
            case GameCommand.OpenPersonnel() ->
                CampaignNavigationCommandHandler.handleOpenColonyScreen(state, NavigationScreen.PERSONNEL);
            case GameCommand.OpenSpaceLocal() ->
                CampaignNavigationCommandHandler.handleOpenColonyScreen(state, NavigationScreen.SPACE_LOCAL);
            case GameCommand.OpenResearch() ->
                CampaignNavigationCommandHandler.handleOpenColonyScreen(state, NavigationScreen.RESEARCH);
            case GameCommand.OpenInfoBuy() ->
                CampaignNavigationCommandHandler.handleOpenColonyScreen(state, NavigationScreen.INFO_BUY);
            case GameCommand.OpenStarMap() ->
                CampaignNavigationCommandHandler.handleOpenColonyScreen(state, NavigationScreen.STAR_MAP);
            case GameCommand.OpenShipInfo() ->
                CampaignNavigationCommandHandler.handleOpenColonyScreen(state, NavigationScreen.SHIP_INFO);
            case GameCommand.OpenMainComputer() ->
                CampaignNavigationCommandHandler.handleOpenColonyScreen(state, NavigationScreen.MAIN_COMPUTER);
            case GameCommand.OpenMessagesLog() ->
                CampaignNavigationCommandHandler.handleOpenColonyScreen(state, NavigationScreen.MESSAGES_LOG);
            case GameCommand.ReturnToCommandRoom() -> CampaignNavigationCommandHandler.handleReturnToCommandRoom(state);
            case GameCommand.SwitchStarMapSystem(String systemId) ->
                CampaignNavigationCommandHandler.handleSwitchStarMapSystem(state, systemId);
            case GameCommand.SelectMainComputerMode(MainComputerMode mode) ->
                CampaignNavigationCommandHandler.handleSelectMainComputerMode(state, mode);
            case GameCommand.OpenAdvisorDialogue(StaffRole role) ->
                PersonnelAndDiplomacyCommandHandler.handleOpenAdvisorDialogue(state, role);
            case GameCommand.SelectAdvisorMenu(int menuNumber) ->
                PersonnelAndDiplomacyCommandHandler.handleSelectAdvisorMenu(state, menuNumber);
            case GameCommand.ShowAdvisorReply(int menuNumber, int replyLine) ->
                PersonnelAndDiplomacyCommandHandler.handleShowAdvisorReply(state, menuNumber, replyLine);
            case GameCommand.AcknowledgeAdvisorReply() ->
                PersonnelAndDiplomacyCommandHandler.handleAcknowledgeAdvisorReply(state);
            case GameCommand.HireCandidate(String candidateId) ->
                PersonnelAndDiplomacyCommandHandler.handleHireCandidate(state, candidateId);
            case GameCommand.RequestCourseQuote(StaffRole role, int developerCourse) ->
                PersonnelAndDiplomacyCommandHandler.handleRequestCourseQuote(state, role, developerCourse);
            case GameCommand.ConfirmCourseQuote() ->
                PersonnelAndDiplomacyCommandHandler.handleConfirmCourseQuote(state);
            case GameCommand.CancelCourseQuote() -> PersonnelAndDiplomacyCommandHandler.handleCancelCourseQuote(state);
            case GameCommand.OpenLocalActor(LocalActor actor) ->
                PersonnelAndDiplomacyCommandHandler.handleOpenLocalActor(state, actor);
            case GameCommand.ChooseLocalQuestion(int questionId) ->
                PersonnelAndDiplomacyCommandHandler.handleChooseLocalQuestion(state, questionId);
            case GameCommand.AcknowledgeLocalReply() ->
                PersonnelAndDiplomacyCommandHandler.handleAcknowledgeLocalReply(
                        state, catalogue, currentRevision, saveStorage);
            case GameCommand.CloseLocalDialogue() ->
                PersonnelAndDiplomacyCommandHandler.handleCloseLocalDialogue(state);
            case GameCommand.AnswerAlienTalk(int questionId) ->
                PersonnelAndDiplomacyCommandHandler.handleAnswerAlienTalk(state, questionId);
            case GameCommand.AcknowledgeAlienTalkReply() ->
                PersonnelAndDiplomacyCommandHandler.handleAcknowledgeAlienTalkReply(
                        state, catalogue, currentRevision, saveStorage);
            case GameCommand.DismissAlienScene() ->
                PersonnelAndDiplomacyCommandHandler.handleDismissAlienScene(
                        state, catalogue, currentRevision, saveStorage);
            case GameCommand.SelectBody(String bodyId) -> ColonyCommandHandler.handleSelectBody(state, bodyId);
            case GameCommand.PlaceFacility(
                    String facilityTypeId,
                    String bodyId,
                    int column,
                    int row,
                    boolean shiftHeld) ->
                ColonyCommandHandler.handlePlaceFacility(state, facilityTypeId, bodyId, column, row, shiftHeld);
            case GameCommand.DemolishFacility(String facilityId, String bodyId) ->
                ColonyCommandHandler.handleDemolishFacility(state, facilityId, bodyId);
            case GameCommand.DeployMinerDroid(String bodyId) ->
                ColonyCommandHandler.handleDeployMinerDroid(state, bodyId);
            case GameCommand.SetColonyTax(String bodyId, int taxRate) ->
                ColonyCommandHandler.handleSetColonyTax(state, bodyId, taxRate);
            case GameCommand.ToggleResearch(String inventionId) ->
                ColonyCommandHandler.handleToggleResearch(state, inventionId);
            case GameCommand.OpenManufacturingEditor(String recipeId) ->
                ColonyCommandHandler.handleOpenManufacturingEditor(state, recipeId);
            case GameCommand.AdjustManufacturingQuantity(int delta) ->
                ColonyCommandHandler.handleAdjustManufacturingQuantity(state, delta);
            case GameCommand.ConfirmManufacturingOrder() ->
                ColonyCommandHandler.handleConfirmManufacturingOrder(state, catalogue, currentRevision, saveStorage);
            case GameCommand.CancelManufacturingOrder() ->
                ColonyCommandHandler.handleCancelManufacturingOrder(state, catalogue, currentRevision, saveStorage);
            case GameCommand.DeployStockSatellite(String bodyId) ->
                ColonyCommandHandler.handleDeployStockSatellite(state, bodyId);
            case GameCommand.DeployCarriedSatellite(String bodyId) ->
                ColonyCommandHandler.handleDeployCarriedAttachment(state, 0, bodyId);
            case GameCommand.DeploySpySatellite(String bodyId) ->
                ColonyCommandHandler.handleDeployCarriedAttachment(state, 1, bodyId);
            case GameCommand.DeploySpyShip(String bodyId) ->
                ColonyCommandHandler.handleDeployCarriedAttachment(state, 2, bodyId);
            case GameCommand.DeploySolarSatellite(String bodyId) ->
                ColonyCommandHandler.handleDeployCarriedAttachment(state, 3, bodyId);
            case GameCommand.DeployMinerStation(String bodyId) ->
                ColonyCommandHandler.handleDeployMinerStation(state, bodyId);
            case GameCommand.OpenColonisation(String bodyId) ->
                ColonyCommandHandler.handleOpenColonisation(state, bodyId);
            case GameCommand.ToggleColonisationStarter(int slotIndex) ->
                ColonyCommandHandler.handleToggleColonisationStarter(state, slotIndex);
            case GameCommand.ConfirmColonisation() ->
                ColonyCommandHandler.handleConfirmColonisation(state, catalogue, currentRevision, saveStorage);
            case GameCommand.CancelColonisation() ->
                ColonyCommandHandler.handleCancelColonisation(state, catalogue, currentRevision, saveStorage);
            case GameCommand.OpenFleetControl() -> FleetCommandHandler.handleOpenFleetControl(state);
            case GameCommand.OpenCargoManifest() -> FleetCommandHandler.handleOpenCargoManifest(state);
            case GameCommand.OpenGroupComposition(boolean planetForceMode) ->
                FleetCommandHandler.handleOpenGroupComposition(state, planetForceMode);
            case GameCommand.OpenNewFleetEditor() -> FleetCommandHandler.handleOpenNewFleetEditor(state);
            case GameCommand.CancelNewFleetEditor() ->
                FleetCommandHandler.handleCancelNewFleetEditor(state, catalogue, currentRevision, saveStorage);
            case GameCommand.OpenDestinationPicker() -> FleetCommandHandler.handleOpenDestinationPicker(state);
            case GameCommand.CancelDestinationPicker() ->
                FleetCommandHandler.handleCancelDestinationPicker(state, catalogue, currentRevision, saveStorage);
            case GameCommand.SelectFleetListMode(FleetListMode listMode) ->
                FleetCommandHandler.handleSelectFleetListMode(state, listMode);
            case GameCommand.SelectFleetGroup(String fleetId) ->
                FleetCommandHandler.handleSelectFleetGroup(state, fleetId);
            case GameCommand.SetNewFleetEditorName(String name) ->
                FleetCommandHandler.handleSetNewFleetEditorName(state, name);
            case GameCommand.CycleNewFleetEditorKind() -> FleetCommandHandler.handleCycleNewFleetEditorKind(state);
            case GameCommand.CommitNewFleetGroup() ->
                FleetCommandHandler.handleCommitNewFleetGroup(state, catalogue, currentRevision, saveStorage);
            case GameCommand.BeginGroupRename() -> FleetCommandHandler.handleBeginGroupRename(state);
            case GameCommand.RenameFleetGroup(String fleetId, String newName) ->
                FleetCommandHandler.handleRenameFleetGroup(
                        state, catalogue, currentRevision, saveStorage, fleetId, newName);
            case GameCommand.EndGroupRename() ->
                FleetCommandHandler.handleEndGroupRename(state, catalogue, currentRevision, saveStorage);
            case GameCommand.AdjustGroupUnit(
                    String fleetId,
                    FleetEquipmentCategory category,
                    int shipSlot,
                    int delta) -> FleetCommandHandler.handleAdjustGroupUnit(state, fleetId, category, shipSlot, delta);
            case GameCommand.AdjustGroupAttachment(
                    String fleetId,
                    FleetEquipmentCategory category,
                    int shipSlot,
                    int weaponSlot,
                    int delta) ->
                FleetCommandHandler.handleAdjustGroupAttachment(state, fleetId, category, shipSlot, weaponSlot, delta);
            case GameCommand.DisbandFleetGroup(String fleetId) ->
                FleetCommandHandler.handleDisbandFleetGroup(state, fleetId);
            case GameCommand.ToggleFleetLaunchOrDock(String fleetId) ->
                FleetCommandHandler.handleToggleFleetLaunchOrDock(state, fleetId);
            case GameCommand.OrderFleetMove(String fleetId, String targetBodyId) ->
                FleetCommandHandler.handleOrderFleetMove(
                        state, catalogue, currentRevision, saveStorage, fleetId, targetBodyId);
            case GameCommand.TransferCargoOre(String fleetId, OreKind oreKind, boolean toPlanet, boolean heldLeft) ->
                FleetCommandHandler.handleTransferCargoOre(state, fleetId, oreKind, toPlanet, heldLeft);
            case GameCommand.TransferCargoItem(String fleetId, int itemSlotIndex, boolean toPlanet) ->
                FleetCommandHandler.handleTransferCargoItem(state, fleetId, itemSlotIndex, toPlanet);
            case GameCommand.OrderFleetInterstellarMove(String fleetId, String systemId) ->
                FleetCommandHandler.handleOrderFleetInterstellarMove(
                        state, catalogue, currentRevision, saveStorage, fleetId, systemId);
            case GameCommand.OpenTradeRouteBuilder() -> FleetCommandHandler.handleOpenTradeRouteBuilder(state);
            case GameCommand.CreateTradeRoute(String fleetId, List<String> stopBodyIds) ->
                FleetCommandHandler.handleCreateTradeRoute(
                        state, catalogue, currentRevision, saveStorage, fleetId, stopBodyIds);
            case GameCommand.DeleteTradeRoute(String fleetId) ->
                FleetCommandHandler.handleDeleteTradeRoute(state, fleetId);
            case GameCommand.OpenTradeRouteInspector() -> FleetCommandHandler.handleOpenTradeRouteInspector(state);
            case GameCommand.OpenPlanetForces() -> FleetCommandHandler.handleOpenPlanetForces(state);
            case GameCommand.InitiateSpaceAttack(String targetBodyId, String factionId, int forceNumber) ->
                CombatCommandHandler.handleInitiateSpaceAttack(
                        state, saveStorage, targetBodyId, factionId, forceNumber);
            case GameCommand.InitiateGroundAssault(String fleetId, String targetBodyId) ->
                CombatCommandHandler.handleInitiateGroundAssault(state, saveStorage, fleetId, targetBodyId);
            case GameCommand.StepSpaceCombat(int ticks) -> CombatCommandHandler.handleStepSpaceCombat(state, ticks);
            case GameCommand.RetreatFromSpaceCombat() -> CombatCommandHandler.handleRetreatFromSpaceCombat(state);
            case GameCommand.EndSpaceBattle(long battleId, long resultId) ->
                CombatCommandHandler.handleEndSpaceBattle(
                        state, catalogue, currentRevision, saveStorage, battleId, resultId);
            case GameCommand.AssignGroundUnitSlot(GroundUnitType unitType) ->
                CombatCommandHandler.handleAssignGroundUnitSlot(state, unitType);
            case GameCommand.RemoveGroundUnitSlot(int slotIndex) ->
                CombatCommandHandler.handleRemoveGroundUnitSlot(state, slotIndex);
            case GameCommand.AdjustGroundUnitSlot(int slotIndex, int delta) ->
                CombatCommandHandler.handleAdjustGroundUnitSlot(state, slotIndex, delta);
            case GameCommand.CancelGroundAttack() ->
                CombatCommandHandler.handleCancelGroundAttack(state, catalogue, currentRevision, saveStorage);
            case GameCommand.StartGroundBattle() -> CombatCommandHandler.handleStartGroundBattle(state);
            case GameCommand.StepGroundCombat(int ticks) -> CombatCommandHandler.handleStepGroundCombat(state, ticks);
            case GameCommand.SelectGroundUnit(boolean ownSide, int slotIndex) ->
                CombatCommandHandler.handleSelectGroundUnit(state, ownSide, slotIndex);
            case GameCommand.IssueGroundMoveOrder(int slotIndex, int targetX, int targetY) ->
                CombatCommandHandler.handleIssueGroundMoveOrder(state, slotIndex, targetX, targetY);
            case GameCommand.IssueGroundAttackOrder(int slotIndex, int targetSlotIndex) ->
                CombatCommandHandler.handleIssueGroundAttackOrder(state, slotIndex, targetSlotIndex);
            case GameCommand.ToggleGroundCombatPause(boolean paused) ->
                CombatCommandHandler.handleToggleGroundCombatPause(state, paused);
            case GameCommand.RetreatFromGroundCombat() -> CombatCommandHandler.handleRetreatFromGroundCombat(state);
            case GameCommand.EndGroundBattle(long battleId, long resultId) ->
                CombatCommandHandler.handleEndGroundBattle(
                        state, catalogue, currentRevision, saveStorage, battleId, resultId);
            case GameCommand.RequestSave(int slotIndex, String requestId) ->
                PersistenceCommandHandler.handleRequestSave(
                        state, catalogue, currentRevision, saveStorage, slotIndex, requestId);
            case GameCommand.CancelSave(String requestId) ->
                PersistenceCommandHandler.handleCancelSave(state, requestId);
            case GameCommand.LoadSave(SaveSlot slot) ->
                PersistenceCommandHandler.handleLoadSave(
                        state, catalogue, freshLoadSeed, currentRevision, false, saveStorage, slot);
            case GameCommand.QuickSave() ->
                PersistenceCommandHandler.handleQuickSave(state, catalogue, currentRevision, saveStorage);
            case GameCommand.RequestExit() -> SessionSetupCommandHandler.handleRequestExit(state);
        };
    }
}
