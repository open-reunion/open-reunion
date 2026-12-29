package org.openreunion.manufacturing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.RecipeId;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.definitions.StandardCampaignKeys.Items;
import org.openreunion.definitions.manufacturing.ManufacturingRecipe;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.Stores;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.treasury.Treasury;

/**
 * Authoritative manufacturing queue, piece countdown, and staged quantity-editor owner.
 *
 * <p>Opening a staged quantity editor keeps settled {@link Treasury}, {@link Stores}, and manufacturing queues
 * untouched until confirmation while preventing concurrent spending or hourly production progress.
 */
public final class ManufacturingState {
    private final int productionRate;
    private final LinkedHashMap<RecipeId, Integer> queue;
    private final LinkedHashMap<RecipeId, Integer> pieceWork;
    private QuantityEditorSession activeEditor;

    /** Result of attempting to open the staged manufacturing quantity editor. */
    public enum EditorOutcome {
        OPENED,
        ALREADY_OPEN,
        UNKNOWN_RECIPE,
        NOT_RESEARCHED,
        NO_SPACE_STATION
    }

    private ManufacturingState(
            int productionRate, LinkedHashMap<RecipeId, Integer> queue, LinkedHashMap<RecipeId, Integer> pieceWork) {
        if (productionRate <= 0) {
            throw new IllegalArgumentException("productionRate must be positive: " + productionRate);
        }
        this.productionRate = productionRate;
        this.queue = Objects.requireNonNull(queue, "queue");
        this.pieceWork = Objects.requireNonNull(pieceWork, "pieceWork");
    }

    /** Creates an empty manufacturing state with zero queued pieces and zero piece work across all recipes. */
    public static ManufacturingState empty(DefinitionCatalogue catalogue, int productionRate) {
        Objects.requireNonNull(catalogue, "catalogue");
        var q = new LinkedHashMap<RecipeId, Integer>(catalogue.recipes().size());
        var w = new LinkedHashMap<RecipeId, Integer>(catalogue.recipes().size());
        for (ManufacturingRecipe recipe : catalogue.recipes()) {
            q.put(recipe.id(), 0);
            w.put(recipe.id(), 0);
        }
        return new ManufacturingState(productionRate, q, w);
    }

    /** Restores persisted queue counts and remaining piece work across all catalogue recipes. */
    public static ManufacturingState restore(
            DefinitionCatalogue catalogue,
            int productionRate,
            Map<RecipeId, Integer> queueMap,
            Map<RecipeId, Integer> pieceWorkMap) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(queueMap, "queueMap");
        Objects.requireNonNull(pieceWorkMap, "pieceWorkMap");
        var copiedQueue =
                new LinkedHashMap<RecipeId, Integer>(catalogue.recipes().size());
        var copiedWork =
                new LinkedHashMap<RecipeId, Integer>(catalogue.recipes().size());
        for (ManufacturingRecipe recipe : catalogue.recipes()) {
            RecipeId id = recipe.id();
            Integer q = queueMap.get(id);
            Integer w = pieceWorkMap.get(id);
            if (q == null || w == null || q < 0 || w < 0 || (q == 0 && w > 0)) {
                throw new IllegalArgumentException("Invalid or negative manufacturing values for " + id.value());
            }
            copiedQueue.put(id, q);
            copiedWork.put(id, w);
        }
        if (copiedQueue.size() != queueMap.size() || copiedWork.size() != pieceWorkMap.size()) {
            throw new IllegalArgumentException("Manufacturing state contains an unknown recipe");
        }
        return new ManufacturingState(productionRate, copiedQueue, copiedWork);
    }

    public int productionRate() {
        return productionRate;
    }

    public int queue(RecipeId recipeId) {
        Integer value = queue.get(Objects.requireNonNull(recipeId, "recipeId"));
        if (value == null) {
            throw new IllegalArgumentException("Unknown recipe: " + recipeId.value());
        }
        return value;
    }

    public int pieceWork(RecipeId recipeId) {
        Integer value = pieceWork.get(Objects.requireNonNull(recipeId, "recipeId"));
        if (value == null) {
            throw new IllegalArgumentException("Unknown recipe: " + recipeId.value());
        }
        return value;
    }

    public Map<RecipeId, Integer> queueSnapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(queue));
    }

    public Map<RecipeId, Integer> pieceWorkSnapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(pieceWork));
    }

    public boolean isEditorOpen() {
        return activeEditor != null;
    }

    public Optional<QuantityEditorSession> activeEditor() {
        return Optional.ofNullable(activeEditor);
    }

    /**
     * Opens a staged quantity editor for {@code recipeId} against notional refunded resources without mutating settled
     * {@link Treasury} or {@link Stores}.
     */
    public EditorOutcome openEditor(
            RecipeId recipeId,
            DefinitionCatalogue catalogue,
            TechnologyIdeas technology,
            Treasury treasury,
            Stores stores) {
        Objects.requireNonNull(recipeId, "recipeId");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(technology, "technology");
        Objects.requireNonNull(treasury, "treasury");
        Objects.requireNonNull(stores, "stores");
        if (activeEditor != null) {
            return EditorOutcome.ALREADY_OPEN;
        }
        ManufacturingRecipe recipe = findRecipe(catalogue, recipeId);
        if (recipe == null || !queue.containsKey(recipeId)) {
            return EditorOutcome.UNKNOWN_RECIPE;
        }
        if (technology.knowledge(recipe.invention()) != ResearchKnowledge.DONE) {
            return EditorOutcome.NOT_RESEARCHED;
        }
        int existingQueue = queue.get(recipeId);
        int existingPieceWork = pieceWork.get(recipeId);
        int stationCap = Integer.MAX_VALUE;
        if (recipe.requiresSpaceStation()) {
            int stations = technology.knowledge(Inventions.SPACE_STATION) == ResearchKnowledge.DONE
                    ? stores.itemCount(Items.SPACE_STATION)
                    : 0;
            if (stations <= 0 && existingQueue <= 0) {
                return EditorOutcome.NO_SPACE_STATION;
            }
            stationCap = stations;
        }
        int minQuantity = existingPieceWork > 0 ? 1 : 0;

        long availCredits = Math.addExact(treasury.credits(), (long) existingQueue * recipe.price());
        long creditCapLong =
                recipe.price() == 0 ? Integer.MAX_VALUE : (availCredits <= 0L ? 0L : availCredits / recipe.price());
        int creditLimit = (int) Math.min(Integer.MAX_VALUE, creditCapLong);

        OreStock currentHome = stores.homeOres();
        OreStock notionalHome = currentHome;
        long resourceCap = creditLimit;
        OreAmounts perPieceOres = recipe.ores();
        for (OreKind ore : OreKind.values()) {
            int cost = perPieceOres.get(ore);
            long availOre = (long) currentHome.get(ore) + ((long) existingQueue * cost);
            notionalHome = notionalHome.with(ore, (int) Math.clamp(availOre, Integer.MIN_VALUE, Integer.MAX_VALUE));
            if (cost > 0) {
                long oreCap = availOre <= 0L ? 0L : availOre / cost;
                resourceCap = Math.min(resourceCap, oreCap);
            }
        }
        int affordableLimit = (int) Math.min(stationCap, resourceCap);
        int maxQuantity = Math.max(Math.max(minQuantity, existingQueue), affordableLimit);
        int initialStaged = Math.clamp(existingQueue, minQuantity, maxQuantity);
        int effectiveCreditLimit = Math.max(Math.max(minQuantity, existingQueue), creditLimit);
        int stationLimit = recipe.requiresSpaceStation()
                ? Math.max(Math.max(minQuantity, existingQueue), stationCap)
                : Integer.MAX_VALUE;

        activeEditor = new QuantityEditorSession(
                recipeId,
                recipe.price(),
                recipe.workPerPiece(),
                perPieceOres,
                availCredits,
                notionalHome,
                existingQueue,
                existingPieceWork,
                initialStaged,
                minQuantity,
                maxQuantity,
                effectiveCreditLimit,
                stationLimit,
                false,
                UnmodifiableEnumSet.empty(OreKind.class));
        return EditorOutcome.OPENED;
    }

    /** Adjusts the active editor's staged replacement quantity, clamping within permitted bounds. */
    public boolean adjustEditor(int delta) {
        if (activeEditor == null) {
            return false;
        }
        activeEditor = activeEditor.adjustedBy(delta);
        return true;
    }

    /** Commits the staged replacement quantity, adjusting Credits, home ores, queue, and piece work atomically. */
    public boolean confirmEditor(Treasury treasury, Stores stores) {
        Objects.requireNonNull(treasury, "treasury");
        Objects.requireNonNull(stores, "stores");
        if (activeEditor == null) {
            return false;
        }
        QuantityEditorSession session = activeEditor;
        int oldQty = session.originalQuantity();
        int newQty = session.stagedQuantity();
        if (newQty != oldQty) {
            long netCreditDelta = ((long) oldQty * session.pricePerUnit()) - ((long) newQty * session.pricePerUnit());
            OreStock home = stores.homeOres();
            OreStock updated = home;
            OreAmounts perPiece = session.oreCostPerUnit();
            for (OreKind ore : OreKind.values()) {
                int cost = perPiece.get(ore);
                if (cost > 0) {
                    long nextOre = (long) home.get(ore) + (((long) oldQty - newQty) * cost);
                    updated = updated.with(ore, Math.toIntExact(nextOre));
                }
            }
            treasury.adjustSigned(netCreditDelta);
            stores.setOresOn(stores.homeBody(), updated);
        }
        queue.put(session.recipeId(), newQty);
        if (newQty == 0) {
            pieceWork.put(session.recipeId(), 0);
        } else if (pieceWork.get(session.recipeId()) == 0) {
            pieceWork.put(session.recipeId(), session.workPerPiece());
        }
        activeEditor = null;
        return true;
    }

    /** Cancels the active staged editor without altering settled funds, ores, queue, or partial work. */
    public boolean cancelEditor() {
        if (activeEditor == null) {
            return false;
        }
        activeEditor = null;
        return true;
    }

    /**
     * Advances production across all recipes in canonical invention order, globally skipping manufacturing while the
     * staged quantity editor is open.
     */
    public List<RecipeId> advanceHour(DefinitionCatalogue catalogue, Stores stores) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(stores, "stores");
        if (activeEditor != null) {
            return List.of();
        }
        var completed = new ArrayList<RecipeId>();
        for (ManufacturingRecipe recipe : catalogue.recipes()) {
            RecipeId id = recipe.id();
            int currentQueue = queue.getOrDefault(id, 0);
            if (currentQueue <= 0) {
                continue;
            }
            int currentWork = pieceWork.getOrDefault(id, 0);
            int nextWork = currentWork - productionRate;
            if (nextWork <= 0) {
                stores.addItems(recipe.item(), 1);
                int remainingQueue = currentQueue - 1;
                queue.put(id, remainingQueue);
                pieceWork.put(id, remainingQueue > 0 ? recipe.workPerPiece() : 0);
                completed.add(id);
            } else {
                pieceWork.put(id, nextWork);
            }
        }
        return List.copyOf(completed);
    }

    private static ManufacturingRecipe findRecipe(DefinitionCatalogue catalogue, RecipeId recipeId) {
        for (ManufacturingRecipe recipe : catalogue.recipes()) {
            if (recipe.id().equals(recipeId)) {
                return recipe;
            }
        }
        return null;
    }
}
