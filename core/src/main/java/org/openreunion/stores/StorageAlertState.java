package org.openreunion.stores;

import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.model.OreKind;

/**
 * Tracks per-body mineral storage-full ore flags and message arming latches.
 *
 * <p>Each body records the ores currently at or above capacity alongside a body-level armed flag. Reaching capacity
 * while armed triggers at most one alert (when storage-full messages are enabled) and disarms the body until a tracked
 * ore drops back below capacity.
 */
public final class StorageAlertState {
    /** Immutable per-body alert state snapshot for serialisation or restoration. */
    public record Entry(BodyRef body, Set<OreKind> fullOres, boolean armed) {
        public Entry {
            Objects.requireNonNull(body, "body");
            fullOres = UnmodifiableEnumSet.copyOf(OreKind.class, fullOres);
        }
    }

    private static final class BodyAlertLatch {
        final EnumSet<OreKind> fullOres;
        boolean armed;

        BodyAlertLatch(EnumSet<OreKind> fullOres, boolean armed) {
            this.fullOres = fullOres;
            this.armed = armed;
        }

        boolean isDefault() {
            return fullOres.isEmpty() && armed;
        }
    }

    private final Map<BodyRef, BodyAlertLatch> states = new LinkedHashMap<>();

    /** Creates an empty alert tracker where untouched bodies default to armed with no full ores. */
    public StorageAlertState() {}

    /** Creates an alert tracker restored from persisted per-body entries. */
    public StorageAlertState(Iterable<Entry> entries) {
        Objects.requireNonNull(entries, "entries");
        for (Entry entry : entries) {
            Objects.requireNonNull(entry, "entry");
            var fullOres = EnumSet.noneOf(OreKind.class);
            fullOres.addAll(entry.fullOres());
            BodyAlertLatch previous = states.put(entry.body(), new BodyAlertLatch(fullOres, entry.armed()));
            if (previous != null) {
                throw new IllegalArgumentException("Duplicate storage alert state entry for " + entry.body());
            }
        }
    }

    /** Returns an independent copy of this alert state. */
    public StorageAlertState copy() {
        return new StorageAlertState(entries().values());
    }

    /**
     * Evaluates a produced ore against {@code capacityTonnes} before adding mined output and returns {@code true} only
     * when this call newly marks a previously armed body full while {@code alertsEnabled} is {@code true}.
     *
     * <p>Reaching capacity on an armed body still disarms the body when {@code alertsEnabled} is {@code false}. A body
     * re-arms only when an ore already tracked in {@code fullOres} drops below {@code capacityTonnes}.
     */
    public boolean evaluateProduction(
            BodyRef body, OreKind ore, int stock, long capacityTonnes, boolean alertsEnabled) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(ore, "ore");
        BodyAlertLatch latch = states.get(body);
        if (stock >= capacityTonnes) {
            if (latch == null) {
                states.put(body, new BodyAlertLatch(EnumSet.of(ore), false));
                return alertsEnabled;
            }
            if (!latch.fullOres.add(ore)) {
                return false;
            }
            if (latch.armed) {
                latch.armed = false;
                return alertsEnabled;
            }
            return false;
        }
        if (latch != null && latch.fullOres.remove(ore)) {
            latch.armed = true;
        }
        return false;
    }

    /** Clears retained full-ore flags and disarmed state when a colony or holding on {@code body} is purged. */
    public void clearBody(BodyRef body) {
        Objects.requireNonNull(body, "body");
        states.remove(body);
    }

    /**
     * Returns all non-default body states (where {@code fullOres} is non-empty or disarmed) in canonical body order.
     */
    public Map<BodyRef, Entry> entries() {
        var result = new LinkedHashMap<BodyRef, Entry>();
        states.entrySet().stream()
                .filter(e -> !e.getValue().isDefault())
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(BodyRef::taggedKey)))
                .forEachOrdered(
                        e -> result.put(e.getKey(), new Entry(e.getKey(), e.getValue().fullOres, e.getValue().armed)));
        return Collections.unmodifiableMap(result);
    }
}
