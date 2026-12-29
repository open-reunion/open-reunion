package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.model.OreKind;

/** Player-visible manufacturing rate, queue/pieceWork/stock catalogue rows, and staged quantity editor. */
public record ManufacturingView(
        int productionRate, List<ManufacturingEntryView> entries, ActiveManufacturingEditorView editor) {

    public ManufacturingView {
        Objects.requireNonNull(entries, "entries");
        Objects.requireNonNull(editor, "editor");
        entries = List.copyOf(entries);
    }

    /** Returns an empty manufacturing projection with no queued recipes or active editor. */
    public static ManufacturingView empty() {
        return new ManufacturingView(0, List.of(), new ActiveManufacturingEditorView.None());
    }

    /** Active manufacturing quantity editor sub-state. */
    public sealed interface ActiveManufacturingEditorView
            permits ActiveManufacturingEditorView.None, ActiveManufacturingEditorView.Open {
        record None() implements ActiveManufacturingEditorView {}

        record Open(
                String recipeId,
                int minQuantity,
                int maxQuantity,
                int stagedQuantity,
                int existingQueue,
                long unitPrice,
                long netCreditDelta,
                boolean creditsExceededOnLastAdjust,
                Set<OreKind> shortOresOnLastAdjust)
                implements ActiveManufacturingEditorView {
            public Open {
                Objects.requireNonNull(recipeId, "recipeId");
                shortOresOnLastAdjust = UnmodifiableEnumSet.copyOf(OreKind.class, shortOresOnLastAdjust);
            }
        }
    }

    /** Player-visible manufacturing catalogue entry combining live queue, piece work, and stock. */
    public record ManufacturingEntryView(
            String recipeId,
            String itemId,
            String inventionId,
            int queue,
            int pieceWork,
            int stock,
            int unitPrice,
            int baseProductionTime,
            boolean requiresSpaceStation) {
        public ManufacturingEntryView {
            Objects.requireNonNull(recipeId, "recipeId");
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(inventionId, "inventionId");
        }
    }
}
