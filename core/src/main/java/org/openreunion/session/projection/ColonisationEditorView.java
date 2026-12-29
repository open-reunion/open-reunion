package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;

/** Player-visible active Colonisation editor projection ({@code open=false} outside the Colonisation screen). */
public record ColonisationEditorView(boolean open, String bodyId, long totalCost, List<ColonisationSlotView> slots) {
    public ColonisationEditorView {
        Objects.requireNonNull(bodyId, "bodyId");
        Objects.requireNonNull(slots, "slots");
        slots = List.copyOf(slots);
    }

    /** Returns a closed placeholder editor state. */
    public static ColonisationEditorView closed() {
        return new ColonisationEditorView(false, "", 0L, List.of());
    }

    /** Player-visible Colonisation starter slot on the interactive colony purchase screen. */
    public record ColonisationSlotView(
            int slotIndex, String facilityTypeId, int cost, boolean available, boolean selected) {
        public ColonisationSlotView {
            Objects.requireNonNull(facilityTypeId, "facilityTypeId");
        }
    }
}
