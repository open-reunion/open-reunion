package org.openreunion.manufacturing;

import java.util.Objects;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.definitions.DefinitionKey.RecipeId;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.stores.OreStock;

/** Immutable view of a staged manufacturing quantity-editor session before confirm or cancel. */
public record QuantityEditorSession(
        RecipeId recipeId,
        int pricePerUnit,
        int workPerPiece,
        OreAmounts oreCostPerUnit,
        long availableCreditsWithRefund,
        OreStock availableHomeOresWithRefund,
        int originalQuantity,
        int originalPieceWork,
        int stagedQuantity,
        int minQuantity,
        int maxQuantity,
        int creditLimit,
        int stationLimit,
        boolean creditsExceededOnLastAdjust,
        Set<OreKind> shortOresOnLastAdjust) {

    public QuantityEditorSession {
        Objects.requireNonNull(recipeId, "recipeId");
        Objects.requireNonNull(oreCostPerUnit, "oreCostPerUnit");
        Objects.requireNonNull(availableHomeOresWithRefund, "availableHomeOresWithRefund");
        shortOresOnLastAdjust = UnmodifiableEnumSet.copyOf(OreKind.class, shortOresOnLastAdjust);
        if (pricePerUnit < 0 || workPerPiece < 0 || originalQuantity < 0 || originalPieceWork < 0) {
            throw new IllegalArgumentException("Manufacturing editor quantities cannot be negative");
        }
        if (minQuantity < 0
                || maxQuantity < minQuantity
                || stagedQuantity < minQuantity
                || stagedQuantity > maxQuantity
                || creditLimit < maxQuantity
                || stationLimit < maxQuantity) {
            throw new IllegalArgumentException("Staged manufacturing quantity bounds invalid");
        }
    }

    QuantityEditorSession adjustedBy(int delta) {
        long target = (long) stagedQuantity + delta;
        boolean creditsShort = delta > 0 && target > creditLimit;
        long floored = Math.max(minQuantity, target);
        long afterCreditsAndStation = Math.min(floored, Math.min(creditLimit, stationLimit));
        int clamped = (int) Math.clamp(target, minQuantity, maxQuantity);
        Set<OreKind> shortOres = UnmodifiableEnumSet.empty(OreKind.class);
        if (afterCreditsAndStation != stagedQuantity) {
            var flagged = UnmodifiableEnumSet.builder(OreKind.class);
            long nextUnitCount = (long) clamped + 1L;
            for (OreKind ore : OreKind.values()) {
                int cost = oreCostPerUnit.get(ore);
                if (cost > 0 && nextUnitCount * cost > availableHomeOresWithRefund.get(ore)) {
                    flagged.add(ore);
                }
            }
            shortOres = flagged.build();
        }
        return new QuantityEditorSession(
                recipeId,
                pricePerUnit,
                workPerPiece,
                oreCostPerUnit,
                availableCreditsWithRefund,
                availableHomeOresWithRefund,
                originalQuantity,
                originalPieceWork,
                clamped,
                minQuantity,
                maxQuantity,
                creditLimit,
                stationLimit,
                creditsShort,
                shortOres);
    }
}
