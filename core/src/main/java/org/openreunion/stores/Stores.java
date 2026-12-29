package org.openreunion.stores;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;

/**
 * Authoritative mineral and manufactured item stores separated by physical body.
 *
 * <p>The campaign home body uses the canonical home ore vector while every remote body maintains its own independent
 * local ore stock, with zero pooling across bodies. Item inventory tracks counts by {@link ItemId}.
 */
public final class Stores {
    private final BodyRef homeBody;
    private OreStock homeOres;
    private final Map<BodyRef, OreStock> remoteOres;
    private final Map<ItemId, Integer> items;
    private final StorageAlertState alerts;

    /**
     * Creates stores from home ore stock, nonzero remote body stocks, item counts, and persisted mineral storage alert
     * states.
     */
    public Stores(
            BodyRef homeBody,
            OreStock homeOres,
            Map<BodyRef, OreStock> remoteOres,
            Map<ItemId, Integer> items,
            StorageAlertState alerts) {
        this.homeBody = Objects.requireNonNull(homeBody, "homeBody");
        this.homeOres = Objects.requireNonNull(homeOres, "homeOres");
        Objects.requireNonNull(remoteOres, "remoteOres");
        Objects.requireNonNull(items, "items");
        this.alerts = Objects.requireNonNull(alerts, "alerts").copy();

        this.remoteOres = new LinkedHashMap<>();
        remoteOres.forEach((body, stock) -> {
            Objects.requireNonNull(body, "remote body");
            Objects.requireNonNull(stock, "remote stock");
            if (body.equals(homeBody)) {
                throw new IllegalArgumentException("Home body cannot appear inside remoteOres: " + body);
            }
            if (!stock.equals(OreStock.ZERO)) {
                this.remoteOres.put(body, stock);
            }
        });

        this.items = new LinkedHashMap<>();
        items.forEach((itemId, count) -> {
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(count, "count");
            if (count < 0) {
                throw new IllegalArgumentException(
                        "Item count cannot be negative for " + itemId.value() + ": " + count);
            }
            if (count > 0) {
                this.items.put(itemId, count);
            }
        });
    }

    /** Returns the per-body mineral storage-full transition alert tracker. */
    public StorageAlertState alerts() {
        return alerts;
    }

    /** Adds {@code delta} to {@code ore} on {@code body} using signed 32-bit wrapping without capacity checks. */
    public void addOreWrapped(BodyRef body, OreKind ore, int delta) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(ore, "ore");
        setOresOn(body, oresOn(body).withAddedWrapping(ore, delta));
    }

    /** Clears ore stock and alert tracking on {@code body} during colony destruction/purge. */
    public void clearBodyOres(BodyRef body) {
        Objects.requireNonNull(body, "body");
        setOresOn(body, OreStock.ZERO);
        alerts.clearBody(body);
    }

    /** Returns the campaign home body that owns canonical home stocks. */
    public BodyRef homeBody() {
        return homeBody;
    }

    /** Returns the canonical home ore stock. */
    public OreStock homeOres() {
        return homeOres;
    }

    /** Returns an immutable snapshot of nonzero remote-body ore stocks. */
    public Map<BodyRef, OreStock> remoteOres() {
        return Map.copyOf(remoteOres);
    }

    /** Returns the authoritative ore stock residing on physical {@code body}. */
    public OreStock oresOn(BodyRef body) {
        Objects.requireNonNull(body, "body");
        if (body.equals(homeBody)) {
            return homeOres;
        }
        return remoteOres.getOrDefault(body, OreStock.ZERO);
    }

    /**
     * Checks {@code current < capacityTonnes} before adding {@code delta} with signed 32-bit wrapping to the stock of
     * {@code ore} on physical {@code body}, leaving every other body untouched and applying no positive post-clamp.
     */
    public boolean addMinedIfBelowCapacity(BodyRef body, OreKind ore, int delta, long capacityTonnes) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(ore, "ore");
        OreStock stock = oresOn(body);
        int current = stock.get(ore);
        if (current >= capacityTonnes) {
            return false;
        }
        setOresOn(body, stock.withAddedWrapping(ore, delta));
        return true;
    }

    /** Returns {@code true} when {@code body} holds at least every non-negative quantity in {@code cost}. */
    public boolean hasOres(BodyRef body, OreAmounts cost) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(cost, "cost");
        OreStock stock = oresOn(body);
        for (OreKind ore : OreKind.values()) {
            if (stock.get(ore) < cost.get(ore)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Atomically deducts {@code cost} ores from {@code body}, returning {@code false} without mutation if any ore stock
     * is insufficient.
     */
    public boolean consumeOres(BodyRef body, OreAmounts cost) {
        if (!hasOres(body, cost)) {
            return false;
        }
        OreStock current = oresOn(body);
        OreStock updated = current;
        for (OreKind ore : OreKind.values()) {
            int debit = cost.get(ore);
            if (debit > 0) {
                updated = updated.with(ore, current.get(ore) - debit);
            }
        }
        setOresOn(body, updated);
        return true;
    }

    /** Replaces the entire ore vector stored on {@code body}. */
    public void setOresOn(BodyRef body, OreStock updated) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(updated, "updated");
        if (body.equals(homeBody)) {
            homeOres = updated;
        } else if (updated.equals(OreStock.ZERO)) {
            remoteOres.remove(body);
        } else {
            remoteOres.put(body, updated);
        }
    }

    /** Returns the current non-negative count of manufactured item {@code itemId}. */
    public int itemCount(ItemId itemId) {
        Objects.requireNonNull(itemId, "itemId");
        return items.getOrDefault(itemId, 0);
    }

    /** Returns an immutable view of nonzero manufactured item counts keyed by {@link ItemId}. */
    public Map<ItemId, Integer> items() {
        return Map.copyOf(items);
    }

    /** Adds {@code quantity} (>= 0) units of {@code itemId} to home stores. */
    public void addItems(ItemId itemId, int quantity) {
        Objects.requireNonNull(itemId, "itemId");
        if (quantity < 0) {
            throw new IllegalArgumentException("Item quantity cannot be negative: " + quantity);
        }
        if (quantity == 0) {
            return;
        }
        int next = Math.addExact(itemCount(itemId), quantity);
        items.put(itemId, next);
    }

    /**
     * Consumes {@code quantity} (>= 0) units of {@code itemId}, returning {@code false} without mutation when stock is
     * insufficient.
     */
    public boolean consumeItems(ItemId itemId, int quantity) {
        Objects.requireNonNull(itemId, "itemId");
        if (quantity < 0) {
            throw new IllegalArgumentException("Item quantity cannot be negative: " + quantity);
        }
        if (quantity == 0) {
            return true;
        }
        int current = itemCount(itemId);
        if (current < quantity) {
            return false;
        }
        int next = current - quantity;
        if (next == 0) {
            items.remove(itemId);
        } else {
            items.put(itemId, next);
        }
        return true;
    }
}
