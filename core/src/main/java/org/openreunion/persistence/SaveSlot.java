package org.openreunion.persistence;

/** Target slot for native campaign save/load operations. */
public sealed interface SaveSlot permits SaveSlot.ManualSlot, SaveSlot.RollingSlot {

    /** Player-selectable manual slot in {@code 1..12}. */
    record ManualSlot(int slotIndex) implements SaveSlot {
        public static final int MIN_SLOT = 1;
        public static final int MAX_SLOT = 12;

        public ManualSlot {
            if (slotIndex < MIN_SLOT || slotIndex > MAX_SLOT) {
                throw new IllegalArgumentException("Manual save slot must be in 1..12, got " + slotIndex);
            }
        }
    }

    /** Rolling autosave / quick-save slot. */
    record RollingSlot() implements SaveSlot {}
}
