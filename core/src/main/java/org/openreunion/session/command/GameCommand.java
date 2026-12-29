package org.openreunion.session.command;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.OreKind;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.Improvement;
import org.openreunion.time.OpportunityGate;

/** Closed set of semantic entry, setup, and campaign commands admitted through the command gateway. */
public sealed interface GameCommand
        permits GameCommand.SelectMediaDirectory,
                GameCommand.RetryMedia,
                GameCommand.CancelMediaSelection,
                GameCommand.OpenMediaSelection,
                GameCommand.OpenNewGameSetup,
                GameCommand.OpenEntryDisk,
                GameCommand.SetImprovement,
                GameCommand.AdvanceFromNewGameSetup,
                GameCommand.SelectHero,
                GameCommand.ReturnToEntryMenu,
                GameCommand.ReturnToNewGameSetup,
                GameCommand.BoostClock,
                GameCommand.AdvanceOpportunity,
                GameCommand.AcknowledgeNotice,
                GameCommand.OpenCampaignDisk,
                GameCommand.OpenColonySurface,
                GameCommand.OpenColonyInfo,
                GameCommand.OpenPersonnel,
                GameCommand.OpenAdvisorDialogue,
                GameCommand.SelectAdvisorMenu,
                GameCommand.ShowAdvisorReply,
                GameCommand.AcknowledgeAdvisorReply,
                GameCommand.OpenSpaceLocal,
                GameCommand.OpenResearch,
                GameCommand.OpenInfoBuy,
                GameCommand.OpenStarMap,
                GameCommand.OpenFleetControl,
                GameCommand.OpenCargoManifest,
                GameCommand.OpenGroupComposition,
                GameCommand.OpenNewFleetEditor,
                GameCommand.CancelNewFleetEditor,
                GameCommand.OpenDestinationPicker,
                GameCommand.CancelDestinationPicker,
                GameCommand.SelectFleetListMode,
                GameCommand.SelectFleetGroup,
                GameCommand.SetNewFleetEditorName,
                GameCommand.CycleNewFleetEditorKind,
                GameCommand.CommitNewFleetGroup,
                GameCommand.BeginGroupRename,
                GameCommand.RenameFleetGroup,
                GameCommand.EndGroupRename,
                GameCommand.AdjustGroupUnit,
                GameCommand.AdjustGroupAttachment,
                GameCommand.DisbandFleetGroup,
                GameCommand.ToggleFleetLaunchOrDock,
                GameCommand.OrderFleetMove,
                GameCommand.OrderFleetInterstellarMove,
                GameCommand.OpenTradeRouteBuilder,
                GameCommand.CreateTradeRoute,
                GameCommand.DeleteTradeRoute,
                GameCommand.OpenTradeRouteInspector,
                GameCommand.OpenShipInfo,
                GameCommand.OpenPlanetForces,
                GameCommand.OpenMainComputer,
                GameCommand.SelectMainComputerMode,
                GameCommand.InitiateSpaceAttack,
                GameCommand.InitiateGroundAssault,
                GameCommand.StepSpaceCombat,
                GameCommand.RetreatFromSpaceCombat,
                GameCommand.EndSpaceBattle,
                GameCommand.AssignGroundUnitSlot,
                GameCommand.RemoveGroundUnitSlot,
                GameCommand.AdjustGroundUnitSlot,
                GameCommand.CancelGroundAttack,
                GameCommand.StartGroundBattle,
                GameCommand.StepGroundCombat,
                GameCommand.SelectGroundUnit,
                GameCommand.IssueGroundMoveOrder,
                GameCommand.IssueGroundAttackOrder,
                GameCommand.ToggleGroundCombatPause,
                GameCommand.RetreatFromGroundCombat,
                GameCommand.EndGroundBattle,
                GameCommand.OpenMessagesLog,
                GameCommand.ReturnToCommandRoom,
                GameCommand.SelectBody,
                GameCommand.HireCandidate,
                GameCommand.RequestCourseQuote,
                GameCommand.ConfirmCourseQuote,
                GameCommand.CancelCourseQuote,
                GameCommand.PlaceFacility,
                GameCommand.DemolishFacility,
                GameCommand.DeployMinerDroid,
                GameCommand.SetColonyTax,
                GameCommand.OpenLocalActor,
                GameCommand.ChooseLocalQuestion,
                GameCommand.AcknowledgeLocalReply,
                GameCommand.CloseLocalDialogue,
                GameCommand.AcknowledgeDiscoveryNaming,
                GameCommand.ToggleResearch,
                GameCommand.OpenManufacturingEditor,
                GameCommand.AdjustManufacturingQuantity,
                GameCommand.ConfirmManufacturingOrder,
                GameCommand.CancelManufacturingOrder,
                GameCommand.DeployStockSatellite,
                GameCommand.DeployCarriedSatellite,
                GameCommand.DeploySpySatellite,
                GameCommand.DeploySpyShip,
                GameCommand.DeploySolarSatellite,
                GameCommand.DeployMinerStation,
                GameCommand.OpenColonisation,
                GameCommand.ToggleColonisationStarter,
                GameCommand.ConfirmColonisation,
                GameCommand.CancelColonisation,
                GameCommand.TransferCargoOre,
                GameCommand.TransferCargoItem,
                GameCommand.AnswerAlienTalk,
                GameCommand.AcknowledgeAlienTalkReply,
                GameCommand.DismissAlienScene,
                GameCommand.SwitchStarMapSystem,
                GameCommand.RequestSave,
                GameCommand.CancelSave,
                GameCommand.LoadSave,
                GameCommand.QuickSave,
                GameCommand.RequestExit {

    /** Validates and selects an external user-supplied original media directory. */
    record SelectMediaDirectory(Path directory) implements GameCommand {
        public SelectMediaDirectory {
            Objects.requireNonNull(directory, "directory");
        }
    }

    /** Rechecks the last admitted directory after a required resource became unavailable. */
    record RetryMedia() implements GameCommand {}

    /** Cancels active media directory selection, returning to entry menu if previously admitted. */
    record CancelMediaSelection() implements GameCommand {}

    /** Navigates to the media bootstrap/reselection screen without discarding campaign state. */
    record OpenMediaSelection() implements GameCommand {}

    /** Opens the static pre-campaign New Game Improvement setup screen from the entry menu. */
    record OpenNewGameSetup() implements GameCommand {}

    /** Opens the entry Disk view from the entry menu without creating a campaign. */
    record OpenEntryDisk() implements GameCommand {}

    /** Independently sets one of the eight Improvements on the New Game setup screen. */
    record SetImprovement(Improvement improvement, boolean enabled) implements GameCommand {
        public SetImprovement {
            Objects.requireNonNull(improvement, "improvement");
        }
    }

    /** Advances from New Game setup to Hero selection without creating a campaign. */
    record AdvanceFromNewGameSetup() implements GameCommand {}

    /** Selects the campaign protagonist, freezes Improvements, initialises the world, and enters the Command Room. */
    record SelectHero(HeroId hero) implements GameCommand {
        public SelectHero {
            Objects.requireNonNull(hero, "hero");
        }
    }

    /** Returns to the entry menu from setup, Hero selection, or entry Disk. */
    record ReturnToEntryMenu() implements GameCommand {}

    /** Returns from Hero selection back to New Game setup. */
    record ReturnToNewGameSetup() implements GameCommand {}

    /** Applies the Command Room clock control, raising the opportunity counter towards the hour threshold. */
    record BoostClock(OpportunityGate.ClockGesture gesture) implements GameCommand {
        public BoostClock {
            Objects.requireNonNull(gesture, "gesture");
        }
    }

    /** Evaluates one strategic opportunity in the active screen context, advancing at most one hour if due. */
    record AdvanceOpportunity(OpportunityGate.Phase phase) implements GameCommand {
        public AdvanceOpportunity {
            Objects.requireNonNull(phase, "phase");
        }
    }

    /** Acknowledges an active blocking notice by its opaque session-scoped identity. */
    record AcknowledgeNotice(String noticeId) implements GameCommand {
        public AcknowledgeNotice {
            Objects.requireNonNull(noticeId, "noticeId");
        }
    }

    /** Opens the in-campaign Disk screen from the Command Room, pausing clock counter increments. */
    record OpenCampaignDisk() implements GameCommand {}

    /** Returns from the in-campaign Disk screen back to the Command Room. */
    record ReturnToCommandRoom() implements GameCommand {}

    /**
     * Requests a session-bound manual save to {@code slotIndex} (1..12) with correlation {@code requestId}. A save
     * completed on Disk returns to the Command Room.
     */
    record RequestSave(int slotIndex, String requestId) implements GameCommand {
        public RequestSave {
            Objects.requireNonNull(requestId, "requestId");
            if (requestId.isBlank()) {
                throw new IllegalArgumentException("requestId must be non-blank");
            }
        }
    }

    /** Cancels a pending deferred manual save request matching {@code requestId}. */
    record CancelSave(String requestId) implements GameCommand {
        public CancelSave {
            Objects.requireNonNull(requestId, "requestId");
            if (requestId.isBlank()) {
                throw new IllegalArgumentException("requestId must be non-blank");
            }
        }
    }

    /** Validates and loads a native save from {@code slot}, replacing the execution session on success. */
    record LoadSave(SaveSlot slot) implements GameCommand {
        public LoadSave {
            Objects.requireNonNull(slot, "slot");
        }
    }

    /** Captures live waiting state to the rolling autosave slot when Autosave is enabled. */
    record QuickSave() implements GameCommand {}

    /** Opens the Colony Surface placement and inspection screen. */
    record OpenColonySurface() implements GameCommand {}

    /** Opens the Colony Info status, tax, capacity, and storage stock screen. */
    record OpenColonyInfo() implements GameCommand {}

    /** Opens the Personnel hiring and university course management screen. */
    record OpenPersonnel() implements GameCommand {}

    /** Opens Command Room Advisor dialogue for appointed, available {@code role}. */
    record OpenAdvisorDialogue(StaffRole role) implements GameCommand {
        public OpenAdvisorDialogue {
            Objects.requireNonNull(role, "role");
        }
    }

    /** Switches active Command Room Advisor dialogue menu ({@code 1..3}). */
    record SelectAdvisorMenu(int menuNumber) implements GameCommand {
        public SelectAdvisorMenu {
            if (menuNumber < 1 || menuNumber > 3) {
                throw new IllegalArgumentException("menuNumber must be in 1..3: " + menuNumber);
            }
        }
    }

    /** Records an active locked-reply state in Command Room Advisor dialogue. */
    record ShowAdvisorReply(int menuNumber, int replyLine) implements GameCommand {
        public ShowAdvisorReply {
            if (menuNumber < 1 || menuNumber > 3) {
                throw new IllegalArgumentException("menuNumber must be in 1..3: " + menuNumber);
            }
            if (replyLine <= 0) {
                throw new IllegalArgumentException("replyLine must be positive: " + replyLine);
            }
        }
    }

    /** Clears the locked-reply state in active Command Room Advisor dialogue. */
    record AcknowledgeAdvisorReply() implements GameCommand {}

    /** Opens the Space Local bar and local deal negotiation screen. */
    record OpenSpaceLocal() implements GameCommand {}

    /** Changes the currently displayed body key without redirecting physical ownership of buildings or mines. */
    record SelectBody(String bodyId) implements GameCommand {
        public SelectBody {
            Objects.requireNonNull(bodyId, "bodyId");
            if (bodyId.isBlank()) {
                throw new IllegalArgumentException("bodyId must be non-blank");
            }
        }
    }

    /** Hires or replaces an advisor candidate by canonical candidate slug. */
    record HireCandidate(String candidateId) implements GameCommand {
        public HireCandidate {
            Objects.requireNonNull(candidateId, "candidateId");
            if (candidateId.isBlank()) {
                throw new IllegalArgumentException("candidateId must be non-blank");
            }
        }
    }

    /** Requests a university tuition quote for {@code role} and optional {@code developerCourse} ({@code 1..4}). */
    record RequestCourseQuote(StaffRole role, int developerCourse) implements GameCommand {
        public RequestCourseQuote {
            Objects.requireNonNull(role, "role");
        }
    }

    /** Accepts the settled active university tuition quote, debiting Credits and drawing duration. */
    record ConfirmCourseQuote() implements GameCommand {}

    /** Dismisses an active unconfirmed university tuition quote without debit or RNG draws. */
    record CancelCourseQuote() implements GameCommand {}

    /** Places a facility on {@code bodyId} at 1-based surface cell {@code (column, row)}. */
    record PlaceFacility(String facilityTypeId, String bodyId, int column, int row, boolean shiftHeld)
            implements GameCommand {
        public PlaceFacility {
            Objects.requireNonNull(facilityTypeId, "facilityTypeId");
            Objects.requireNonNull(bodyId, "bodyId");
            if (facilityTypeId.isBlank() || bodyId.isBlank()) {
                throw new IllegalArgumentException("facilityTypeId and bodyId must be non-blank");
            }
        }
    }

    /** Demolishes one finished non-Command Centre facility on {@code bodyId}. */
    record DemolishFacility(String facilityId, String bodyId) implements GameCommand {
        public DemolishFacility {
            Objects.requireNonNull(facilityId, "facilityId");
            Objects.requireNonNull(bodyId, "bodyId");
            if (facilityId.isBlank() || bodyId.isBlank()) {
                throw new IllegalArgumentException("facilityId and bodyId must be non-blank");
            }
        }
    }

    /** Deploys one spare miner droid from home stores onto founded player colony {@code bodyId}. */
    record DeployMinerDroid(String bodyId) implements GameCommand {
        public DeployMinerDroid {
            Objects.requireNonNull(bodyId, "bodyId");
            if (bodyId.isBlank()) {
                throw new IllegalArgumentException("bodyId must be non-blank");
            }
        }
    }

    /** Sets tax rate ({@code 0..7}) for future hourly evaluations of colony {@code bodyId}. */
    record SetColonyTax(String bodyId, int taxRate) implements GameCommand {
        public SetColonyTax {
            Objects.requireNonNull(bodyId, "bodyId");
            if (bodyId.isBlank()) {
                throw new IllegalArgumentException("bodyId must be non-blank");
            }
        }
    }

    /** Opens dialogue with a selectable Space Local actor. */
    record OpenLocalActor(LocalActor actor) implements GameCommand {
        public OpenLocalActor {
            Objects.requireNonNull(actor, "actor");
        }
    }

    /** Submits one question choice inside the currently open Space Local dialogue. */
    record ChooseLocalQuestion(int questionId) implements GameCommand {}

    /** Acknowledges the currently locked Space Local reply to advance menu or finish dialogue. */
    record AcknowledgeLocalReply() implements GameCommand {}

    /** Exits an unanswered Space Local menu cleanly without mutating campaign state. */
    record CloseLocalDialogue() implements GameCommand {}

    /** Acknowledges a pending planetary discovery prompt with optional player-chosen display name. */
    record AcknowledgeDiscoveryNaming(String noticeId, String chosenName) implements GameCommand {
        public AcknowledgeDiscoveryNaming {
            Objects.requireNonNull(noticeId, "noticeId");
            Objects.requireNonNull(chosenName, "chosenName");
            if (noticeId.isBlank()) {
                throw new IllegalArgumentException("noticeId must be non-blank");
            }
        }
    }

    /** Opens the Research-Design screen. */
    record OpenResearch() implements GameCommand {}

    /** Opens the Info-Buy production and shipbuilding catalogue screen. */
    record OpenInfoBuy() implements GameCommand {}

    /** Opens the Galactic and System Star Map screen. */
    record OpenStarMap() implements GameCommand {}

    /** Opens the Ship Info catalogue screen. */
    record OpenShipInfo() implements GameCommand {}

    /** Opens the Messages Log screen. */
    record OpenMessagesLog() implements GameCommand {}

    /** Starts, switches, or pauses research/analysis on {@code inventionId}. */
    record ToggleResearch(String inventionId) implements GameCommand {
        public ToggleResearch {
            Objects.requireNonNull(inventionId, "inventionId");
            if (inventionId.isBlank()) {
                throw new IllegalArgumentException("inventionId must be non-blank");
            }
        }
    }

    /** Opens the staged manufacturing quantity editor for {@code recipeId}. */
    record OpenManufacturingEditor(String recipeId) implements GameCommand {
        public OpenManufacturingEditor {
            Objects.requireNonNull(recipeId, "recipeId");
            if (recipeId.isBlank()) {
                throw new IllegalArgumentException("recipeId must be non-blank");
            }
        }
    }

    /** Adjusts the currently staged manufacturing order quantity by signed {@code delta}. */
    record AdjustManufacturingQuantity(int delta) implements GameCommand {}

    /** Commits the staged manufacturing quantity order and releases the editor lock. */
    record ConfirmManufacturingOrder() implements GameCommand {}

    /** Cancels the staged manufacturing quantity editor without mutating campaign state. */
    record CancelManufacturingOrder() implements GameCommand {}

    /** Deploys one stock satellite directly onto eligible target {@code bodyId}. */
    record DeployStockSatellite(String bodyId) implements GameCommand {
        public DeployStockSatellite {
            Objects.requireNonNull(bodyId, "bodyId");
            if (bodyId.isBlank()) {
                throw new IllegalArgumentException("bodyId must be non-blank");
            }
        }
    }

    /** Deploys one Carrier-borne regular satellite onto eligible target {@code bodyId}. */
    record DeployCarriedSatellite(String bodyId) implements GameCommand {
        public DeployCarriedSatellite {
            Objects.requireNonNull(bodyId, "bodyId");
            if (bodyId.isBlank()) {
                throw new IllegalArgumentException("bodyId must be non-blank");
            }
        }
    }

    /** Deploys one Carrier-borne spy satellite onto eligible target {@code bodyId}. */
    record DeploySpySatellite(String bodyId) implements GameCommand {
        public DeploySpySatellite {
            Objects.requireNonNull(bodyId, "bodyId");
            if (bodyId.isBlank()) {
                throw new IllegalArgumentException("bodyId must be non-blank");
            }
        }
    }

    /** Deploys one Carrier-borne spy ship onto eligible surveyed foreign target {@code bodyId}. */
    record DeploySpyShip(String bodyId) implements GameCommand {
        public DeploySpyShip {
            Objects.requireNonNull(bodyId, "bodyId");
            if (bodyId.isBlank()) {
                throw new IllegalArgumentException("bodyId must be non-blank");
            }
        }
    }

    /** Deploys one Carrier-borne solar satellite into orbit around founded player colony {@code bodyId}. */
    record DeploySolarSatellite(String bodyId) implements GameCommand {
        public DeploySolarSatellite {
            Objects.requireNonNull(bodyId, "bodyId");
            if (bodyId.isBlank()) {
                throw new IllegalArgumentException("bodyId must be non-blank");
            }
        }
    }

    /** Opens the Fleet Control ({@code COMMAND}) screen. */
    record OpenFleetControl() implements GameCommand {}

    /** Opens the Cargo Manifest ({@code CARGO}) screen for the currently selected mobile fleet group. */
    record OpenCargoManifest() implements GameCommand {}

    /** Opens the Group Composition ({@code TRANSFER}) screen for mobile fleets or stationed planet forces. */
    record OpenGroupComposition(boolean planetForceMode) implements GameCommand {}

    /** Opens the non-blocking New Fleet Group creation overlay from Ship Info. */
    record OpenNewFleetEditor() implements GameCommand {}

    /** Closes the New Fleet Group creation overlay without forming a fleet group. */
    record CancelNewFleetEditor() implements GameCommand {}

    /** Opens the local Destination Picker from Fleet Control or the Star Map. */
    record OpenDestinationPicker() implements GameCommand {}

    /** Cancels active destination selection and returns to the invoking screen without issuing a move order. */
    record CancelDestinationPicker() implements GameCommand {}

    /**
     * Switches Fleet Control list display between {@link FleetListMode#MOBILE} groups and {@link FleetListMode#LOCAL}
     * planet forces.
     */
    record SelectFleetListMode(FleetListMode listMode) implements GameCommand {
        public SelectFleetListMode {
            Objects.requireNonNull(listMode, "listMode");
        }
    }

    /** Selects a mobile fleet group or stationed planet force row by canonical entity ID string. */
    record SelectFleetGroup(String fleetId) implements GameCommand {
        public SelectFleetGroup {
            Objects.requireNonNull(fleetId, "fleetId");
            if (fleetId.isBlank()) {
                throw new IllegalArgumentException("fleetId must be non-blank");
            }
        }
    }

    /** Updates the staged group name inside the active New Fleet Group editor. */
    record SetNewFleetEditorName(String name) implements GameCommand {
        public SetNewFleetEditorName {
            Objects.requireNonNull(name, "name");
        }
    }

    /** Cycles the staged group kind to the next unlocked kind inside the active New Fleet Group editor. */
    record CycleNewFleetEditorKind() implements GameCommand {}

    /** Creates an empty docked mobile fleet group from the staged New Fleet Group editor. */
    record CommitNewFleetGroup() implements GameCommand {}

    /** Activates non-blocking inline group renaming on Group Composition for the selected mobile group. */
    record BeginGroupRename() implements GameCommand {}

    /** Applies a validated group name to mobile fleet {@code fleetId} and exits inline renaming. */
    record RenameFleetGroup(String fleetId, String newName) implements GameCommand {
        public RenameFleetGroup {
            Objects.requireNonNull(fleetId, "fleetId");
            Objects.requireNonNull(newName, "newName");
            if (fleetId.isBlank()) {
                throw new IllegalArgumentException("fleetId must be non-blank");
            }
        }
    }

    /** Ends active inline group renaming cleanly without altering the group's stored name. */
    record EndGroupRename() implements GameCommand {}

    /** Transfers {@code delta} ships/vehicles in {@code category}, slot {@code 0..3} with docked body force. */
    record AdjustGroupUnit(String fleetId, FleetEquipmentCategory category, int shipSlot, int delta)
            implements GameCommand {
        public AdjustGroupUnit {
            Objects.requireNonNull(fleetId, "fleetId");
            Objects.requireNonNull(category, "category");
            if (fleetId.isBlank()) {
                throw new IllegalArgumentException("fleetId must be non-blank");
            }
            if (shipSlot < 0 || shipSlot > 3) {
                throw new IllegalArgumentException("shipSlot must be in 0..3: " + shipSlot);
            }
            if (delta == 0) {
                throw new IllegalArgumentException("delta must be non-zero");
            }
        }
    }

    /** Attaches or detaches {@code delta} weapons/vehicles in {@code (category, shipSlot, weaponSlot)}. */
    record AdjustGroupAttachment(
            String fleetId, FleetEquipmentCategory category, int shipSlot, int weaponSlot, int delta)
            implements GameCommand {
        public AdjustGroupAttachment {
            Objects.requireNonNull(fleetId, "fleetId");
            Objects.requireNonNull(category, "category");
            if (fleetId.isBlank()) {
                throw new IllegalArgumentException("fleetId must be non-blank");
            }
            if (shipSlot < 0 || shipSlot > 3) {
                throw new IllegalArgumentException("shipSlot must be in 0..3: " + shipSlot);
            }
            if (weaponSlot < 0 || weaponSlot > 3) {
                throw new IllegalArgumentException("weaponSlot must be in 0..3: " + weaponSlot);
            }
            if (delta == 0) {
                throw new IllegalArgumentException("delta must be non-zero");
            }
        }
    }

    /** Manually disbands mobile fleet group {@code fleetId} following empty/military-return rules. */
    record DisbandFleetGroup(String fleetId) implements GameCommand {
        public DisbandFleetGroup {
            Objects.requireNonNull(fleetId, "fleetId");
            if (fleetId.isBlank()) {
                throw new IllegalArgumentException("fleetId must be non-blank");
            }
        }
    }

    /** Launches a docked fleet into orbit or docks an orbiting fleet onto its target body. */
    record ToggleFleetLaunchOrDock(String fleetId) implements GameCommand {
        public ToggleFleetLaunchOrDock {
            Objects.requireNonNull(fleetId, "fleetId");
            if (fleetId.isBlank()) {
                throw new IllegalArgumentException("fleetId must be non-blank");
            }
        }
    }

    /** Orders fleet {@code fleetId} to fly locally to target body {@code targetBodyId}. */
    record OrderFleetMove(String fleetId, String targetBodyId) implements GameCommand {
        public OrderFleetMove {
            Objects.requireNonNull(fleetId, "fleetId");
            Objects.requireNonNull(targetBodyId, "targetBodyId");
            if (fleetId.isBlank() || targetBodyId.isBlank()) {
                throw new IllegalArgumentException("fleetId and targetBodyId must be non-blank");
            }
        }
    }

    /** Orders eligible Trade or Army fleet {@code fleetId} to perform an interstellar jump to {@code systemId}. */
    record OrderFleetInterstellarMove(String fleetId, String systemId) implements GameCommand {
        public OrderFleetInterstellarMove {
            Objects.requireNonNull(fleetId, "fleetId");
            Objects.requireNonNull(systemId, "systemId");
            if (fleetId.isBlank() || systemId.isBlank()) {
                throw new IllegalArgumentException("fleetId and systemId must be non-blank");
            }
        }
    }

    /** Enters Star Map trade-route builder mode for the currently selected mobile Trade group. */
    record OpenTradeRouteBuilder() implements GameCommand {}

    /** Commits a 2..5 stop automated trade route on mobile Trade group {@code fleetId} and launches immediately. */
    record CreateTradeRoute(String fleetId, List<String> stopBodyIds) implements GameCommand {
        public CreateTradeRoute {
            Objects.requireNonNull(fleetId, "fleetId");
            Objects.requireNonNull(stopBodyIds, "stopBodyIds");
            if (fleetId.isBlank()) {
                throw new IllegalArgumentException("fleetId must be non-blank");
            }
            stopBodyIds = List.copyOf(stopBodyIds);
            for (String stop : stopBodyIds) {
                if (stop == null || stop.isBlank()) {
                    throw new IllegalArgumentException("stopBodyIds entries must be non-null and non-blank");
                }
            }
        }
    }

    /** Removes any active automated trade route assigned to mobile Trade group {@code fleetId}. */
    record DeleteTradeRoute(String fleetId) implements GameCommand {
        public DeleteTradeRoute {
            Objects.requireNonNull(fleetId, "fleetId");
            if (fleetId.isBlank()) {
                throw new IllegalArgumentException("fleetId must be non-blank");
            }
        }
    }

    /** Opens the read-only automated Trade Route Inspector screen. */
    record OpenTradeRouteInspector() implements GameCommand {}

    /** Opens Group Composition in stationed planet-force mode for the currently inspected owned colony surface. */
    record OpenPlanetForces() implements GameCommand {}

    /** Opens the Ship's Main Computer planet directory screen. */
    record OpenMainComputer() implements GameCommand {}

    /**
     * Selects the active planet directory mode ({@link MainComputerMode#OWNED}, {@link MainComputerMode#USEFUL}, or
     * {@link MainComputerMode#ALIEN}).
     */
    record SelectMainComputerMode(MainComputerMode mode) implements GameCommand {
        public SelectMainComputerMode {
            Objects.requireNonNull(mode, "mode");
        }
    }

    /**
     * Initiates tactical space combat staging around {@code targetBodyId}'s planet against stationed hostile foreign
     * fleet {@code (factionId, forceNumber)} when an armed player Army group is present.
     */
    record InitiateSpaceAttack(String targetBodyId, String factionId, int forceNumber) implements GameCommand {
        public InitiateSpaceAttack {
            Objects.requireNonNull(targetBodyId, "targetBodyId");
            Objects.requireNonNull(factionId, "factionId");
            if (targetBodyId.isBlank() || factionId.isBlank()) {
                throw new IllegalArgumentException("targetBodyId and factionId must be non-blank");
            }
            if (forceNumber <= 0) {
                throw new IllegalArgumentException("forceNumber must be positive: " + forceNumber);
            }
        }
    }

    /**
     * Initiates a ground assault check for player Army group {@code fleetId} against hostile owned alien colony
     * {@code targetBodyId}.
     */
    record InitiateGroundAssault(String fleetId, String targetBodyId) implements GameCommand {
        public InitiateGroundAssault {
            Objects.requireNonNull(fleetId, "fleetId");
            Objects.requireNonNull(targetBodyId, "targetBodyId");
            if (fleetId.isBlank() || targetBodyId.isBlank()) {
                throw new IllegalArgumentException("fleetId and targetBodyId must be non-blank");
            }
        }
    }

    /**
     * Advances active tactical space combat by {@code ticks} simulation frames and transitions automatically to the
     * battle result summary once combat finishes.
     */
    record StepSpaceCombat(int ticks) implements GameCommand {
        public StepSpaceCombat {
            if (ticks < 1 || ticks > 10_000) {
                throw new IllegalArgumentException("ticks out of range 1..10000: " + ticks);
            }
        }
    }

    /** Invokes Retreat from active Space Combat, booking casualties immediately and entering the battle summary. */
    record RetreatFromSpaceCombat() implements GameCommand {}

    /** Concludes the settled Space Combat Result summary when matching the active {@code (battleId, resultId)} pair. */
    record EndSpaceBattle(long battleId, long resultId) implements GameCommand {
        public EndSpaceBattle {
            if (battleId < 1L || resultId < 1L) {
                throw new IllegalArgumentException("battleId and resultId must be positive");
            }
        }
    }

    /** Assigns a new attacker unit slot of ground {@code unitType} from the unassigned reserve pool. */
    record AssignGroundUnitSlot(GroundUnitType unitType) implements GameCommand {
        public AssignGroundUnitSlot {
            Objects.requireNonNull(unitType, "unitType");
        }
    }

    /** Removes one-based attacker assignment slot {@code slotIndex} ({@code 1..20}) back into the reserve pool. */
    record RemoveGroundUnitSlot(int slotIndex) implements GameCommand {
        public RemoveGroundUnitSlot {
            if (slotIndex < 1 || slotIndex > 20) {
                throw new IllegalArgumentException("slotIndex out of range 1..20: " + slotIndex);
            }
        }
    }

    /**
     * Adjusts one-based attacker assignment slot {@code slotIndex} ({@code 1..20}) by {@code delta} ({@code +1} or
     * {@code -1}).
     */
    record AdjustGroundUnitSlot(int slotIndex, int delta) implements GameCommand {
        public AdjustGroundUnitSlot {
            if (slotIndex < 1 || slotIndex > 20) {
                throw new IllegalArgumentException("slotIndex out of range 1..20: " + slotIndex);
            }
            if (delta != 1 && delta != -1) {
                throw new IllegalArgumentException("delta must be 1 or -1: " + delta);
            }
        }
    }

    /** Cancels a pending offensive ground attack from the assignment screen and returns to the Star Map. */
    record CancelGroundAttack() implements GameCommand {}

    /** Starts tactical ground combat from the active ground unit assignment screen. */
    record StartGroundBattle() implements GameCommand {}

    /**
     * Advances active tactical ground combat by {@code ticks} rounds and enters the battle result summary once settled.
     */
    record StepGroundCombat(int ticks) implements GameCommand {
        public StepGroundCombat {
            if (ticks < 1 || ticks > 10_000) {
                throw new IllegalArgumentException("ticks out of range 1..10000: " + ticks);
            }
        }
    }

    /**
     * Selects an attacker ({@code ownSide=true}) or defender ({@code ownSide=false}) ground unit slot ({@code 1..21}),
     * or {@code 0} to clear selection.
     */
    record SelectGroundUnit(boolean ownSide, int slotIndex) implements GameCommand {
        public SelectGroundUnit {
            if (slotIndex < 0 || slotIndex > 21) {
                throw new IllegalArgumentException("slotIndex out of range 0..21: " + slotIndex);
            }
        }
    }

    /**
     * Issues a manual Move order to active own ground unit {@code slotIndex} ({@code 1..20}) towards grid cell
     * {@code (targetX, targetY)}.
     */
    record IssueGroundMoveOrder(int slotIndex, int targetX, int targetY) implements GameCommand {
        public IssueGroundMoveOrder {
            if (slotIndex < 1 || slotIndex > 20) {
                throw new IllegalArgumentException("slotIndex out of range 1..20: " + slotIndex);
            }
            if (targetX < 0 || targetX >= 16 || targetY < 0 || targetY >= 9) {
                throw new IllegalArgumentException(
                        "target cell out of bounds 16x9: (" + targetX + ", " + targetY + ")");
            }
        }
    }

    /**
     * Issues a manual Attack order from active own ground unit {@code slotIndex} ({@code 1..20}) to enemy slot
     * {@code targetSlotIndex} ({@code 1..21}).
     */
    record IssueGroundAttackOrder(int slotIndex, int targetSlotIndex) implements GameCommand {
        public IssueGroundAttackOrder {
            if (slotIndex < 1 || slotIndex > 20) {
                throw new IllegalArgumentException("slotIndex out of range 1..20: " + slotIndex);
            }
            if (targetSlotIndex < 1 || targetSlotIndex > 21) {
                throw new IllegalArgumentException("targetSlotIndex out of range 1..21: " + targetSlotIndex);
            }
        }
    }

    /** Sets paused state on active tactical ground combat. */
    record ToggleGroundCombatPause(boolean paused) implements GameCommand {}

    /** Retreats from active tactical ground combat, booking casualties immediately and opening the result summary. */
    record RetreatFromGroundCombat() implements GameCommand {}

    /** Concludes the settled Ground Combat Result summary when matching {@code (battleId, resultId)}. */
    record EndGroundBattle(long battleId, long resultId) implements GameCommand {
        public EndGroundBattle {
            if (battleId < 1L || resultId < 1L) {
                throw new IllegalArgumentException("battleId and resultId must be positive");
            }
        }
    }

    /** Deploys one counted Miner Station from an eligible Trade group at the same {@code (system, planet)}. */
    record DeployMinerStation(String bodyId) implements GameCommand {
        public DeployMinerStation {
            Objects.requireNonNull(bodyId, "bodyId");
            if (bodyId.isBlank()) {
                throw new IllegalArgumentException("bodyId must be non-blank");
            }
        }
    }

    /** Opens the interactive Colonisation starter-package editor for {@code bodyId}. */
    record OpenColonisation(String bodyId) implements GameCommand {
        public OpenColonisation {
            Objects.requireNonNull(bodyId, "bodyId");
            if (bodyId.isBlank()) {
                throw new IllegalArgumentException("bodyId must be non-blank");
            }
        }
    }

    /** Toggles one of the six Colonisation starter slots ({@code 1..6}) on the active editor screen. */
    record ToggleColonisationStarter(int slotIndex) implements GameCommand {
        public ToggleColonisationStarter {
            if (slotIndex < 1 || slotIndex > 6) {
                throw new IllegalArgumentException("slotIndex out of range 1..6: " + slotIndex);
            }
        }
    }

    /** Commits and pays for the active Colonisation package, arming its founding countdown. */
    record ConfirmColonisation() implements GameCommand {}

    /** Discards the active Colonisation draft without debit or state mutation. */
    record CancelColonisation() implements GameCommand {}

    /** Transfers ore between docked fleet {@code fleetId} and its docked owned body. */
    record TransferCargoOre(String fleetId, OreKind oreKind, boolean toPlanet, boolean heldLeft)
            implements GameCommand {
        public TransferCargoOre {
            Objects.requireNonNull(fleetId, "fleetId");
            Objects.requireNonNull(oreKind, "oreKind");
            if (fleetId.isBlank()) {
                throw new IllegalArgumentException("fleetId must be non-blank");
            }
        }
    }

    /** Transfers one generic cargo item in {@code itemSlotIndex} ({@code 0..12}) between fleet and colony. */
    record TransferCargoItem(String fleetId, int itemSlotIndex, boolean toPlanet) implements GameCommand {
        public TransferCargoItem {
            Objects.requireNonNull(fleetId, "fleetId");
            if (fleetId.isBlank()) {
                throw new IllegalArgumentException("fleetId must be non-blank");
            }
            if (itemSlotIndex < 0 || itemSlotIndex > 12) {
                throw new IllegalArgumentException("itemSlotIndex must be in 0..12: " + itemSlotIndex);
            }
        }
    }

    /** Selects dialogue question {@code questionId} inside an active choice-ready Alien Talk session. */
    record AnswerAlienTalk(int questionId) implements GameCommand {
        public AnswerAlienTalk {
            if (questionId <= 0) {
                throw new IllegalArgumentException("questionId must be positive: " + questionId);
            }
        }
    }

    /** Acknowledges the locked reply in Alien Talk to advance to the next menu or finish diplomacy. */
    record AcknowledgeAlienTalkReply() implements GameCommand {}

    /** Dismisses an active Alien Scene back to Command Room. */
    record DismissAlienScene() implements GameCommand {}

    /** Switches the Star Map overview system when hyperspace navigation has been unlocked. */
    record SwitchStarMapSystem(String systemId) implements GameCommand {
        public SwitchStarMapSystem {
            Objects.requireNonNull(systemId, "systemId");
            if (systemId.isBlank()) {
                throw new IllegalArgumentException("systemId must be non-blank");
            }
        }
    }

    /** Requests clean termination from media bootstrap, entry menu, entry Disk, Command Room, or campaign Disk. */
    record RequestExit() implements GameCommand {}
}
