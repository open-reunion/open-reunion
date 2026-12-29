package org.openreunion.entity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Ordered collection of runtime entities backed by a monotonic {@link EntityIdAllocator}.
 *
 * <p>Preserves explicit insertion order across removals without compacting or reusing identities, and rejects
 * cross-kind, cross-scope, or dangling references.
 *
 * @param <T> immutable or domain-managed entity value type
 */
public final class OrderedEntityRegistry<T> {
    private final EntityIdAllocator allocator;
    private final List<Entry<T>> orderedEntries;
    private final Map<EntityId, Integer> indexById;
    private long mutationVersion;
    private List<Entry<T>> cachedOrderedEntries;

    private OrderedEntityRegistry(EntityIdAllocator allocator, List<Entry<T>> orderedEntries) {
        this.allocator = allocator;
        this.orderedEntries = new ArrayList<>(orderedEntries);
        this.indexById = new HashMap<>(orderedEntries.size());
        for (int i = 0; i < this.orderedEntries.size(); i++) {
            this.indexById.put(this.orderedEntries.get(i).id(), i);
        }
    }

    /** Immutable ordered pair of entity identity and value. */
    public record Entry<T>(EntityId id, T value) {
        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(value, "value");
        }
    }

    /** Creates an empty campaign-scoped ordered registry. */
    public static <T> OrderedEntityRegistry<T> create(EntityKind kind) {
        return new OrderedEntityRegistry<>(EntityIdAllocator.create(kind), List.of());
    }

    /** Creates an empty owner-scoped ordered registry. */
    public static <T> OrderedEntityRegistry<T> createScoped(EntityKind kind, String ownerScope) {
        return new OrderedEntityRegistry<>(EntityIdAllocator.createScoped(kind, ownerScope), List.of());
    }

    /** Restores an ordered registry and validates allocator bounds against existing entries. */
    public static <T> OrderedEntityRegistry<T> restore(
            EntityKind kind, String ownerScope, long lastIssuedSequence, List<Entry<T>> entries) {
        Objects.requireNonNull(entries, "entries");
        var ids = new ArrayList<EntityId>(entries.size());
        for (var entry : entries) {
            Objects.requireNonNull(entry, "entry");
            ids.add(entry.id());
        }
        var allocator = EntityIdAllocator.restore(kind, ownerScope, lastIssuedSequence, ids);
        return new OrderedEntityRegistry<>(allocator, entries);
    }

    /** Allocates a new unique identity and appends the created value at the end of the order list. */
    public Entry<T> create(Function<EntityId, T> factory) {
        Objects.requireNonNull(factory, "factory");
        EntityId id = allocator.allocate();
        T value = Objects.requireNonNull(factory.apply(id), "factory result");
        var entry = new Entry<T>(id, value);
        indexById.put(id, orderedEntries.size());
        orderedEntries.add(entry);
        mutationVersion++;
        cachedOrderedEntries = null;
        return entry;
    }

    /** Returns the entry for {@code id}, rejecting wrong kind, wrong scope, or removed/missing identities. */
    public T require(EntityId id) {
        int index = requireIndex(id);
        return orderedEntries.get(index).value();
    }

    /** Returns the value for {@code id} when live in this registry, rejecting wrong kind or wrong scope. */
    public Optional<T> find(EntityId id) {
        validateScope(id);
        Integer idx = indexById.get(id);
        if (idx == null) {
            return Optional.empty();
        }
        return Optional.of(orderedEntries.get(idx).value());
    }

    /** Replaces an existing live entity's value in place while preserving its identity and visit order. */
    public Entry<T> replace(EntityId id, UnaryOperator<T> updater) {
        Objects.requireNonNull(updater, "updater");
        int index = requireIndex(id);
        T updated =
                Objects.requireNonNull(updater.apply(orderedEntries.get(index).value()), "updated value");
        var entry = new Entry<T>(id, updated);
        orderedEntries.set(index, entry);
        mutationVersion++;
        cachedOrderedEntries = null;
        return entry;
    }

    /** Removes {@code id} while preserving the relative order of surviving entries and never reusing {@code id}. */
    public T remove(EntityId id) {
        int index = requireIndex(id);
        T removed = orderedEntries.remove(index).value();
        indexById.remove(id);
        for (int i = index; i < orderedEntries.size(); i++) {
            indexById.put(orderedEntries.get(i).id(), i);
        }
        mutationVersion++;
        cachedOrderedEntries = null;
        return removed;
    }

    public long lastIssuedSequence() {
        return allocator.lastIssuedSequence();
    }

    public int size() {
        return orderedEntries.size();
    }

    /** Returns a monotonically increasing counter bumped on every structural or value mutation in this registry. */
    public long mutationVersion() {
        return mutationVersion;
    }

    /** Returns an immutable snapshot of live identities in exact visit order. */
    public List<EntityId> orderedIds() {
        var ids = new ArrayList<EntityId>(orderedEntries.size());
        for (var entry : orderedEntries) {
            ids.add(entry.id());
        }
        return List.copyOf(ids);
    }

    /** Returns an immutable snapshot of live entries in exact visit order. */
    public List<Entry<T>> orderedEntries() {
        if (cachedOrderedEntries == null) {
            cachedOrderedEntries = List.copyOf(orderedEntries);
        }
        return cachedOrderedEntries;
    }

    private int requireIndex(EntityId id) {
        validateScope(id);
        Integer idx = indexById.get(id);
        if (idx == null) {
            throw new IllegalArgumentException("Unknown or removed EntityId: " + id);
        }
        return idx;
    }

    private void validateScope(EntityId id) {
        Objects.requireNonNull(id, "id");
        if (id.kind() != allocator.kind() || !id.ownerScope().equals(allocator.ownerScope())) {
            throw new IllegalArgumentException("EntityId " + id + " does not match registry scope (" + allocator.kind()
                    + ", '" + allocator.ownerScope() + "')");
        }
    }
}
