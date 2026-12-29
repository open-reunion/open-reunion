package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.TradeRoutePhase;

/**
 * Redacted player-visible fleet roster, permissions, selection cursors, staged new-group editor, and destination picker
 * state exposed inside {@link ColonyEconomyView}.
 */
public record FleetRosterView(
        boolean fleetAccess,
        List<Boolean> groupKindPermissions,
        FleetListMode activeListMode,
        String selectedMobileFleetId,
        String selectedPlanetForceId,
        List<PlayerFleetView> playerFleets,
        NewFleetEditorView newFleetEditor,
        DestinationPickerView destinationPicker,
        boolean groupRenameActive) {

    public FleetRosterView {
        Objects.requireNonNull(groupKindPermissions, "groupKindPermissions");
        if (groupKindPermissions.size() != 4 || groupKindPermissions.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("groupKindPermissions must contain exactly 4 non-null booleans");
        }
        groupKindPermissions = List.copyOf(groupKindPermissions);

        Objects.requireNonNull(activeListMode, "activeListMode");
        Objects.requireNonNull(selectedMobileFleetId, "selectedMobileFleetId");
        Objects.requireNonNull(selectedPlanetForceId, "selectedPlanetForceId");

        Objects.requireNonNull(playerFleets, "playerFleets");
        for (PlayerFleetView fleet : playerFleets) {
            Objects.requireNonNull(fleet, "playerFleets entry");
        }
        playerFleets = List.copyOf(playerFleets);

        Objects.requireNonNull(newFleetEditor, "newFleetEditor");
        Objects.requireNonNull(destinationPicker, "destinationPicker");
    }

    /** Returns an empty placeholder view when fleet state has not yet been populated. */
    public static FleetRosterView empty() {
        return new FleetRosterView(
                false,
                List.of(false, false, false, false),
                FleetListMode.MOBILE,
                "",
                "",
                List.of(),
                new NewFleetEditorView.None(),
                new DestinationPickerView.None(),
                false);
    }

    /** Player-visible projection of a single mobile fleet group, its composition, cargo, and legal actions. */
    public record PlayerFleetView(
            String id,
            String name,
            FleetKind kind,
            FleetStatus status,
            String targetBodyId,
            String targetSystemId,
            boolean systemStarTarget,
            boolean justPerformedHyperspaceJump,
            int leg1Work,
            int jumpWork,
            int leg2Work,
            int estimatedRemainingHours,
            List<FleetSlotRowView> slots,
            CampaignResources cargoOres,
            List<Integer> cargoItems,
            long cargoCapacityTonnes,
            long usedCargoSpaceTonnes,
            boolean hasFlightCapableShip,
            boolean manuallyDisbandable,
            TradeRouteAssignment tradeRoute) {
        public PlayerFleetView {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(targetBodyId, "targetBodyId");
            Objects.requireNonNull(targetSystemId, "targetSystemId");
            Objects.requireNonNull(slots, "slots");
            Objects.requireNonNull(cargoOres, "cargoOres");
            Objects.requireNonNull(cargoItems, "cargoItems");
            Objects.requireNonNull(tradeRoute, "tradeRoute");
            slots = List.copyOf(slots);
            cargoItems = List.copyOf(cargoItems);
        }

        /** Creates a mutable builder requiring core identity, classification, and cargo snapshots. */
        public static Builder builder(
                String id, String name, FleetKind kind, FleetStatus status, CampaignResources cargoOres) {
            return new Builder(id, name, kind, status, cargoOres);
        }

        /** Creates a mutable builder pre-populated with this fleet view. */
        public Builder toBuilder() {
            return new Builder(this);
        }

        /** Validated builder for {@link PlayerFleetView}. */
        public static final class Builder {
            private String id;
            private String name;
            private FleetKind kind;
            private FleetStatus status;
            private String targetBodyId = "";
            private String targetSystemId = "";
            private boolean systemStarTarget;
            private boolean justPerformedHyperspaceJump;
            private int leg1Work;
            private int jumpWork;
            private int leg2Work;
            private int estimatedRemainingHours;
            private List<FleetSlotRowView> slots = List.of();
            private CampaignResources cargoOres;
            private List<Integer> cargoItems = List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            private long cargoCapacityTonnes;
            private long usedCargoSpaceTonnes;
            private boolean hasFlightCapableShip;
            private boolean manuallyDisbandable;
            private TradeRouteAssignment tradeRoute = TradeRouteAssignment.NONE;

            private Builder(String id, String name, FleetKind kind, FleetStatus status, CampaignResources cargoOres) {
                this.id = Objects.requireNonNull(id, "id");
                this.name = Objects.requireNonNull(name, "name");
                this.kind = Objects.requireNonNull(kind, "kind");
                this.status = Objects.requireNonNull(status, "status");
                this.cargoOres = Objects.requireNonNull(cargoOres, "cargoOres");
            }

            private Builder(PlayerFleetView src) {
                this.id = src.id;
                this.name = src.name;
                this.kind = src.kind;
                this.status = src.status;
                this.targetBodyId = src.targetBodyId;
                this.targetSystemId = src.targetSystemId;
                this.systemStarTarget = src.systemStarTarget;
                this.justPerformedHyperspaceJump = src.justPerformedHyperspaceJump;
                this.leg1Work = src.leg1Work;
                this.jumpWork = src.jumpWork;
                this.leg2Work = src.leg2Work;
                this.estimatedRemainingHours = src.estimatedRemainingHours;
                this.slots = src.slots;
                this.cargoOres = src.cargoOres;
                this.cargoItems = src.cargoItems;
                this.cargoCapacityTonnes = src.cargoCapacityTonnes;
                this.usedCargoSpaceTonnes = src.usedCargoSpaceTonnes;
                this.hasFlightCapableShip = src.hasFlightCapableShip;
                this.manuallyDisbandable = src.manuallyDisbandable;
                this.tradeRoute = src.tradeRoute;
            }

            public Builder id(String value) {
                this.id = Objects.requireNonNull(value, "id");
                return this;
            }

            public Builder name(String value) {
                this.name = Objects.requireNonNull(value, "name");
                return this;
            }

            public Builder kind(FleetKind value) {
                this.kind = Objects.requireNonNull(value, "kind");
                return this;
            }

            public Builder status(FleetStatus value) {
                this.status = Objects.requireNonNull(value, "status");
                return this;
            }

            public Builder targetBodyId(String value) {
                this.targetBodyId = Objects.requireNonNull(value, "targetBodyId");
                return this;
            }

            public Builder targetSystemId(String value) {
                this.targetSystemId = Objects.requireNonNull(value, "targetSystemId");
                return this;
            }

            public Builder systemStarTarget(boolean value) {
                this.systemStarTarget = value;
                return this;
            }

            public Builder justPerformedHyperspaceJump(boolean value) {
                this.justPerformedHyperspaceJump = value;
                return this;
            }

            public Builder leg1Work(int value) {
                this.leg1Work = value;
                return this;
            }

            public Builder jumpWork(int value) {
                this.jumpWork = value;
                return this;
            }

            public Builder leg2Work(int value) {
                this.leg2Work = value;
                return this;
            }

            public Builder estimatedRemainingHours(int value) {
                this.estimatedRemainingHours = value;
                return this;
            }

            public Builder slots(List<FleetSlotRowView> value) {
                this.slots = Objects.requireNonNull(value, "slots");
                return this;
            }

            public Builder cargoOres(CampaignResources value) {
                this.cargoOres = Objects.requireNonNull(value, "cargoOres");
                return this;
            }

            public Builder cargoItems(List<Integer> value) {
                this.cargoItems = Objects.requireNonNull(value, "cargoItems");
                return this;
            }

            public Builder cargoCapacityTonnes(long value) {
                this.cargoCapacityTonnes = value;
                return this;
            }

            public Builder usedCargoSpaceTonnes(long value) {
                this.usedCargoSpaceTonnes = value;
                return this;
            }

            public Builder hasFlightCapableShip(boolean value) {
                this.hasFlightCapableShip = value;
                return this;
            }

            public Builder manuallyDisbandable(boolean value) {
                this.manuallyDisbandable = value;
                return this;
            }

            public Builder tradeRoute(TradeRouteAssignment value) {
                this.tradeRoute = Objects.requireNonNull(value, "tradeRoute");
                return this;
            }

            /** Validates invariants and constructs the immutable {@link PlayerFleetView}. */
            public PlayerFleetView build() {
                return new PlayerFleetView(
                        id,
                        name,
                        kind,
                        status,
                        targetBodyId,
                        targetSystemId,
                        systemStarTarget,
                        justPerformedHyperspaceJump,
                        leg1Work,
                        jumpWork,
                        leg2Work,
                        estimatedRemainingHours,
                        slots,
                        cargoOres,
                        cargoItems,
                        cargoCapacityTonnes,
                        usedCargoSpaceTonnes,
                        hasFlightCapableShip,
                        manuallyDisbandable,
                        tradeRoute);
            }
        }
    }

    /** Redacted automated trade-route assignment attached to a mobile Trade fleet. */
    public sealed interface TradeRouteAssignment permits TradeRouteAssignment.None, TradeRouteAssignment.Active {
        /** Shared immutable empty assignment sentinel for fleets without an active trade route. */
        None NONE = new None();

        record None() implements TradeRouteAssignment {}

        record Active(
                List<String> stopBodyIds,
                int currentStopIndex,
                int resumePickupIndex,
                TradeRoutePhase phase,
                int dwellHours,
                boolean hubFullAlertArmed)
                implements TradeRouteAssignment {
            public Active {
                Objects.requireNonNull(stopBodyIds, "stopBodyIds");
                Objects.requireNonNull(phase, "phase");
                stopBodyIds = List.copyOf(stopBodyIds);
                for (String stop : stopBodyIds) {
                    if (stop.isBlank()) {
                        throw new IllegalArgumentException("stopBodyIds entries must be non-blank");
                    }
                }
            }
        }
    }

    /** One slot inside a player fleet composition grid ({@code row 0} = space, {@code row 1} = ground). */
    public record FleetSlotRowView(int row, int slotIndex, int count, List<Integer> attachments) {
        public FleetSlotRowView {
            Objects.requireNonNull(attachments, "attachments");
            attachments = List.copyOf(attachments);
        }
    }

    /** Transient New Fleet Group editor state. */
    public sealed interface NewFleetEditorView permits NewFleetEditorView.None, NewFleetEditorView.Open {
        record None() implements NewFleetEditorView {}

        record Open(String name, FleetKind kind) implements NewFleetEditorView {
            public Open {
                Objects.requireNonNull(name, "name");
                Objects.requireNonNull(kind, "kind");
            }
        }
    }

    /** Transient Destination Picker overlay/screen state tracking the ordered fleet, return screen, and mode. */
    public sealed interface DestinationPickerView permits DestinationPickerView.None, DestinationPickerView.Open {
        record None() implements DestinationPickerView {}

        record Open(String fleetId, NavigationScreen returnScreen, DestinationPickerMode mode)
                implements DestinationPickerView {
            public Open(String fleetId, NavigationScreen returnScreen) {
                this(fleetId, returnScreen, DestinationPickerMode.MANUAL);
            }

            public Open {
                Objects.requireNonNull(fleetId, "fleetId");
                Objects.requireNonNull(returnScreen, "returnScreen");
                Objects.requireNonNull(mode, "mode");
            }
        }
    }
}
