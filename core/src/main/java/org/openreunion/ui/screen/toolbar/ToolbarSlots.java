package org.openreunion.ui.screen.toolbar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Immutable 12-slot top toolbar layout supporting two 6-slot pages without sentinel IDs or public nulls.
 *
 * <p>Page 2 is considered available only when slot index {@code 6} (1-based slot 7) is occupied, matching the classic
 * toolbar paging rule.
 */
public final class ToolbarSlots {
    public static final int SLOT_COUNT = 12;
    public static final int SLOTS_PER_PAGE = 6;

    private static final ToolbarSlots EMPTY = new ToolbarSlots(new ToolbarCommand[SLOT_COUNT]);

    private final ToolbarCommand[] slots;

    private ToolbarSlots(ToolbarCommand[] slots) {
        this.slots = slots;
    }

    /** Returns the shared empty 12-slot toolbar. */
    public static ToolbarSlots empty() {
        return EMPTY;
    }

    /** Creates a toolbar populated sequentially from {@code commands}, leaving trailing slots empty. */
    public static ToolbarSlots of(ToolbarCommand... commands) {
        Objects.requireNonNull(commands, "commands");
        if (commands.length > SLOT_COUNT) {
            throw new IllegalArgumentException(
                    "Toolbar supports at most " + SLOT_COUNT + " commands, got " + commands.length);
        }
        if (commands.length == 0) {
            return EMPTY;
        }
        var copy = new ToolbarCommand[SLOT_COUNT];
        for (int i = 0; i < commands.length; i++) {
            copy[i] = Objects.requireNonNull(commands[i], "commands[" + i + "]");
        }
        return new ToolbarSlots(copy);
    }

    /** Creates a toolbar populated sequentially from {@code commands}, leaving trailing slots empty. */
    public static ToolbarSlots of(List<ToolbarCommand> commands) {
        Objects.requireNonNull(commands, "commands");
        if (commands.size() > SLOT_COUNT) {
            throw new IllegalArgumentException(
                    "Toolbar supports at most " + SLOT_COUNT + " commands, got " + commands.size());
        }
        if (commands.isEmpty()) {
            return EMPTY;
        }
        var copy = new ToolbarCommand[SLOT_COUNT];
        for (int i = 0; i < commands.size(); i++) {
            copy[i] = Objects.requireNonNull(commands.get(i), "commands[" + i + "]");
        }
        return new ToolbarSlots(copy);
    }

    /** Returns a mutable builder for constructing toolbars conditionally or with interior empty slots. */
    public static Builder builder() {
        return new Builder();
    }

    /** Returns the command occupying 0-based {@code slotIndex} ({@code 0..11}), or empty if unoccupied. */
    public Optional<ToolbarCommand> commandAt(int slotIndex) {
        Objects.checkIndex(slotIndex, SLOT_COUNT);
        return Optional.ofNullable(slots[slotIndex]);
    }

    /** Returns the command occupying the hit-tested 1-based {@code slot}, or empty if unoccupied. */
    public Optional<ToolbarCommand> commandAt(ScreenToolbar.ToolbarHit.Slot slot) {
        Objects.requireNonNull(slot, "slot");
        return Optional.ofNullable(slots[slot.slotIndex() - 1]);
    }

    /** Returns {@code true} when slot index {@code 6} (1-based slot 7) is occupied and enables page 2. */
    public boolean hasPageTwo() {
        return slots[SLOTS_PER_PAGE] != null;
    }

    /** Returns {@code true} when all 12 slots are empty. */
    public boolean isEmpty() {
        for (ToolbarCommand slot : slots) {
            if (slot != null) {
                return false;
            }
        }
        return true;
    }

    /** Returns {@code true} if {@code command} occupies at least one slot. */
    public boolean contains(ToolbarCommand command) {
        Objects.requireNonNull(command, "command");
        return indexOf(command).isPresent();
    }

    /** Returns the first 0-based slot index occupied by {@code command}, or empty if absent. */
    public OptionalInt indexOf(ToolbarCommand command) {
        Objects.requireNonNull(command, "command");
        for (int i = 0; i < SLOT_COUNT; i++) {
            if (slots[i] == command) {
                return OptionalInt.of(i);
            }
        }
        return OptionalInt.empty();
    }

    /** Returns all occupied commands in ascending slot order without empty gaps. */
    public List<ToolbarCommand> presentCommands() {
        var present = new ArrayList<ToolbarCommand>(SLOT_COUNT);
        for (ToolbarCommand slot : slots) {
            if (slot != null) {
                present.add(slot);
            }
        }
        return List.copyOf(present);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ToolbarSlots that && Arrays.equals(this.slots, that.slots);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(slots);
    }

    @Override
    public String toString() {
        var labels = new String[SLOT_COUNT];
        for (int i = 0; i < SLOT_COUNT; i++) {
            labels[i] = slots[i] == null ? "<empty>" : slots[i].name();
        }
        return "ToolbarSlots" + Arrays.toString(labels);
    }

    /** Sequential and indexed builder for {@link ToolbarSlots}. */
    public static final class Builder {
        private final ToolbarCommand[] slots = new ToolbarCommand[SLOT_COUNT];
        private int cursor;

        private Builder() {}

        /** Appends {@code command} at the current cursor slot and advances the cursor. */
        public Builder add(ToolbarCommand command) {
            Objects.requireNonNull(command, "command");
            if (cursor >= SLOT_COUNT) {
                throw new IllegalStateException("Toolbar already full (" + SLOT_COUNT + " slots)");
            }
            slots[cursor++] = command;
            return this;
        }

        /** Leaves the current cursor slot empty and advances the cursor. */
        public Builder skip() {
            if (cursor >= SLOT_COUNT) {
                throw new IllegalStateException("Toolbar already full (" + SLOT_COUNT + " slots)");
            }
            cursor++;
            return this;
        }

        /** Places {@code command} at 0-based {@code slotIndex} and advances the cursor past it when behind. */
        public Builder set(int slotIndex, ToolbarCommand command) {
            Objects.checkIndex(slotIndex, SLOT_COUNT);
            Objects.requireNonNull(command, "command");
            slots[slotIndex] = command;
            if (slotIndex >= cursor) {
                cursor = slotIndex + 1;
            }
            return this;
        }

        /** Appends orbital and planetary body action commands in canonical order. */
        public Builder appendBodyActionTail(
                boolean canAddStockSatellite,
                boolean canAddCarriedSatellite,
                boolean canAddSpySatellite,
                boolean canAddSpyShip,
                boolean canAddSolarSatellite,
                boolean canAddMinerStation,
                boolean canColonise) {
            if (canAddStockSatellite) {
                add(ToolbarCommand.ADD_SATELLITE_STOCK);
            } else if (canAddCarriedSatellite) {
                add(ToolbarCommand.ADD_SATELLITE);
            }
            if (canAddSpySatellite) {
                add(ToolbarCommand.ADD_SPY_SAT);
            }
            if (canAddSpyShip) {
                add(ToolbarCommand.ADD_SPY_SHIP);
            }
            if (canAddSolarSatellite) {
                add(ToolbarCommand.ADD_SOLAR_SAT);
            }
            if (canAddMinerStation) {
                add(ToolbarCommand.ADD_MINER_STATION);
            }
            if (canColonise) {
                add(ToolbarCommand.COLONISATION);
            }
            return this;
        }

        /** Returns an immutable {@link ToolbarSlots} snapshot of the configured slots. */
        public ToolbarSlots build() {
            for (ToolbarCommand slot : slots) {
                if (slot != null) {
                    return new ToolbarSlots(slots.clone());
                }
            }
            return EMPTY;
        }
    }
}
