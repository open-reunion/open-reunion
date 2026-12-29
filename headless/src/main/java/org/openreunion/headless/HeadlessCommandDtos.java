package org.openreunion.headless;

import java.util.List;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.MainComputerMode;

/** Package-private inbound JSON command DTO records for {@link HeadlessCommandRunner}. */
final class HeadlessCommandDtos {
    private HeadlessCommandDtos() {}

    record BaseCommandDto(String command, String sessionId, Long expectedRevision) {}

    record SelectMediaCommandDto(String command, String sessionId, Long expectedRevision, String directory) {}

    record SetImprovementCommandDto(
            String command, String sessionId, Long expectedRevision, String improvement, Boolean enabled) {}

    record SelectHeroCommandDto(String command, String sessionId, Long expectedRevision, String hero) {}

    record BoostClockCommandDto(String command, String sessionId, Long expectedRevision, String gesture) {}

    record AdvanceOpportunityCommandDto(String command, String sessionId, Long expectedRevision, String phase) {}

    record AdvanceHoursCommandDto(
            String command,
            String sessionId,
            Long expectedRevision,
            String phase,
            Integer hours,
            Integer opportunities) {}

    record AcknowledgeNoticeCommandDto(String command, String sessionId, Long expectedRevision, String noticeId) {}

    record RequestSaveCommandDto(
            String command, String sessionId, Long expectedRevision, Integer slot, String requestId) {}

    record CancelSaveCommandDto(String command, String sessionId, Long expectedRevision, String requestId) {}

    record LoadSaveCommandDto(String command, String sessionId, Long expectedRevision, Integer slot, String slotKind) {}

    /**
     * Closed-schema DTO for the legacy {@code attemptEntryDiskLoad} CLI alias delegating to manual {@code loadSave}.
     */
    record AttemptEntryDiskLoadCommandDto(String command, String sessionId, Long expectedRevision, Integer slot) {}

    record SelectBodyCommandDto(String command, String sessionId, Long expectedRevision, String bodyId) {}

    record HireCandidateCommandDto(String command, String sessionId, Long expectedRevision, String candidateId) {}

    record RequestCourseQuoteCommandDto(
            String command, String sessionId, Long expectedRevision, String role, Integer developerCourse) {}

    record PlaceFacilityCommandDto(
            String command,
            String sessionId,
            Long expectedRevision,
            String facilityTypeId,
            String bodyId,
            Integer column,
            Integer row,
            Boolean shiftHeld) {}

    record DemolishFacilityCommandDto(
            String command, String sessionId, Long expectedRevision, String facilityId, String bodyId) {}

    record DeployMinerDroidCommandDto(String command, String sessionId, Long expectedRevision, String bodyId) {}

    record SetColonyTaxCommandDto(
            String command, String sessionId, Long expectedRevision, String bodyId, Integer taxRate) {}

    record OpenLocalActorCommandDto(String command, String sessionId, Long expectedRevision, String actor) {}

    record ChooseLocalQuestionCommandDto(String command, String sessionId, Long expectedRevision, Integer questionId) {}

    record AcknowledgeDiscoveryNamingCommandDto(
            String command, String sessionId, Long expectedRevision, String noticeId, String chosenName) {}

    record ToggleResearchCommandDto(String command, String sessionId, Long expectedRevision, String inventionId) {}

    record OpenManufacturingEditorCommandDto(
            String command, String sessionId, Long expectedRevision, String recipeId) {}

    record AdjustManufacturingQuantityCommandDto(
            String command, String sessionId, Long expectedRevision, Integer delta) {}

    record DeployStockSatelliteCommandDto(String command, String sessionId, Long expectedRevision, String bodyId) {}

    record OpenGroupCompositionCommandDto(
            String command, String sessionId, Long expectedRevision, Boolean planetForceMode) {}

    record SelectFleetListModeCommandDto(
            String command, String sessionId, Long expectedRevision, FleetListMode listMode) {}

    record FleetActionCommandDto(String command, String sessionId, Long expectedRevision, String fleetId) {}

    record SetNewFleetEditorNameCommandDto(String command, String sessionId, Long expectedRevision, String name) {}

    record RenameFleetGroupCommandDto(
            String command, String sessionId, Long expectedRevision, String fleetId, String newName) {}

    record AdjustGroupUnitCommandDto(
            String command,
            String sessionId,
            Long expectedRevision,
            String fleetId,
            Integer category,
            Integer shipSlot,
            Integer delta) {}

    record AdjustGroupAttachmentCommandDto(
            String command,
            String sessionId,
            Long expectedRevision,
            String fleetId,
            Integer category,
            Integer shipSlot,
            Integer weaponSlot,
            Integer delta) {}

    record OrderFleetMoveCommandDto(
            String command, String sessionId, Long expectedRevision, String fleetId, String targetBodyId) {}

    record DeployMinerStationCommandDto(String command, String sessionId, Long expectedRevision, String bodyId) {}

    record OpenColonisationCommandDto(String command, String sessionId, Long expectedRevision, String bodyId) {}

    record ToggleColonisationStarterCommandDto(
            String command, String sessionId, Long expectedRevision, Integer slotIndex) {}

    record TransferCargoOreCommandDto(
            String command,
            String sessionId,
            Long expectedRevision,
            String fleetId,
            String oreKind,
            Boolean toPlanet,
            Boolean heldLeft) {}

    record TransferCargoItemCommandDto(
            String command,
            String sessionId,
            Long expectedRevision,
            String fleetId,
            Integer itemSlotIndex,
            Boolean toPlanet) {}

    record AnswerAlienTalkCommandDto(String command, String sessionId, Long expectedRevision, Integer questionId) {}

    record OpenAdvisorDialogueCommandDto(String command, String sessionId, Long expectedRevision, String role) {}

    record SelectAdvisorMenuCommandDto(String command, String sessionId, Long expectedRevision, Integer menuNumber) {}

    record ShowAdvisorReplyCommandDto(
            String command, String sessionId, Long expectedRevision, Integer menuNumber, Integer replyLine) {}

    record SwitchStarMapSystemCommandDto(String command, String sessionId, Long expectedRevision, String systemId) {}

    record SelectMainComputerModeCommandDto(
            String command, String sessionId, Long expectedRevision, MainComputerMode mode) {}

    record OrderFleetInterstellarMoveCommandDto(
            String command, String sessionId, Long expectedRevision, String fleetId, String systemId) {}

    record CreateTradeRouteCommandDto(
            String command, String sessionId, Long expectedRevision, String fleetId, List<String> stopBodyIds) {}

    record InitiateSpaceAttackCommandDto(
            String command,
            String sessionId,
            Long expectedRevision,
            String targetBodyId,
            String factionId,
            Integer forceNumber) {}

    record InitiateGroundAssaultCommandDto(
            String command, String sessionId, Long expectedRevision, String fleetId, String targetBodyId) {}

    record StepSpaceCombatCommandDto(String command, String sessionId, Long expectedRevision, Integer ticks) {}

    record EndSpaceBattleCommandDto(
            String command, String sessionId, Long expectedRevision, Long battleId, Long resultId) {}

    record AssignGroundUnitSlotCommandDto(String command, String sessionId, Long expectedRevision, Integer unitType) {}

    record GroundSlotCommandDto(String command, String sessionId, Long expectedRevision, Integer slotIndex) {}

    record AdjustGroundUnitSlotCommandDto(
            String command, String sessionId, Long expectedRevision, Integer slotIndex, Integer delta) {}

    record SelectGroundUnitCommandDto(
            String command, String sessionId, Long expectedRevision, Boolean ownSide, Integer slotIndex) {}

    record IssueGroundMoveOrderCommandDto(
            String command,
            String sessionId,
            Long expectedRevision,
            Integer slotIndex,
            Integer targetX,
            Integer targetY) {}

    record IssueGroundAttackOrderCommandDto(
            String command, String sessionId, Long expectedRevision, Integer slotIndex, Integer targetSlotIndex) {}

    record ToggleGroundCombatPauseCommandDto(String command, String sessionId, Long expectedRevision, Boolean paused) {}
}
