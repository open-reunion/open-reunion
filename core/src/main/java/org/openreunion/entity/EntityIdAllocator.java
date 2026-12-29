package org.openreunion.entity;

import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;

/**
 * Monotonic, never-reused unsigned 64-bit sequence allocator scoped to an {@link EntityKind} and optional owner.
 *
 * <p>Stores the last issued sequence ({@code 0} when none issued yet) and throws {@link AllocationExhaustedException}
 * before allocating past {@code 18446744073709551615}.
 */
public final class EntityIdAllocator {
    private static final long MAX_UNSIGNED_SEQUENCE = -1L;

    private final EntityKind kind;
    private final String ownerScope;
    private long lastIssuedSequence;

    private EntityIdAllocator(EntityKind kind, String ownerScope, long lastIssuedSequence) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.ownerScope = Objects.requireNonNull(ownerScope, "ownerScope");
        if (kind.isOwnerScoped() && ownerScope.isBlank()) {
            throw new IllegalArgumentException("EntityKind " + kind + " requires a non-blank ownerScope");
        }
        if (!kind.isOwnerScoped() && !ownerScope.isEmpty()) {
            throw new IllegalArgumentException("EntityKind " + kind + " does not accept an ownerScope");
        }
        this.lastIssuedSequence = lastIssuedSequence;
    }

    /** Creates a fresh campaign-scoped allocator starting at {@code lastIssued = 0}. */
    public static EntityIdAllocator create(EntityKind kind) {
        return new EntityIdAllocator(kind, "", 0L);
    }

    /** Creates a fresh owner-scoped allocator starting at {@code lastIssued = 0}. */
    public static EntityIdAllocator createScoped(EntityKind kind, String ownerScope) {
        return new EntityIdAllocator(kind, ownerScope, 0L);
    }

    /**
     * Restores an allocator from persisted {@code lastIssuedSequence} and verifies every existing ID belongs to this
     * scope, is unique, and does not exceed {@code lastIssuedSequence}.
     *
     * <p>Allows restoring an exhausted allocator ({@code lastIssuedSequence == -1L}) without allocating a new ID.
     */
    public static EntityIdAllocator restore(
            EntityKind kind, String ownerScope, long lastIssuedSequence, Collection<EntityId> existingIds) {
        Objects.requireNonNull(existingIds, "existingIds");
        var allocator = new EntityIdAllocator(kind, ownerScope, lastIssuedSequence);
        var seen = new HashSet<EntityId>(existingIds.size());
        for (var id : existingIds) {
            Objects.requireNonNull(id, "existingId");
            if (id.kind() != kind || !id.ownerScope().equals(ownerScope)) {
                throw new IllegalArgumentException(
                        "EntityId " + id + " does not match allocator scope (" + kind + ", '" + ownerScope + "')");
            }
            if (!seen.add(id)) {
                throw new IllegalArgumentException("Duplicate EntityId in restored scope: " + id);
            }
            if (lastIssuedSequence == 0L || Long.compareUnsigned(id.sequence(), lastIssuedSequence) > 0) {
                throw new IllegalArgumentException("EntityId sequence " + id.sequenceDecimal()
                        + " exceeds allocator lastIssuedSequence " + Long.toUnsignedString(lastIssuedSequence));
            }
        }
        return allocator;
    }

    public EntityKind kind() {
        return kind;
    }

    public String ownerScope() {
        return ownerScope;
    }

    /** Returns the unsigned last issued sequence, or {@code 0} if none has been allocated yet. */
    public long lastIssuedSequence() {
        return lastIssuedSequence;
    }

    /** Returns the canonical unsigned decimal representation of {@link #lastIssuedSequence()}. */
    public String lastIssuedDecimal() {
        return Long.toUnsignedString(lastIssuedSequence);
    }

    /** Returns {@code true} when unsigned maximum {@code 2^64 - 1} has been issued. */
    public boolean isExhausted() {
        return lastIssuedSequence == MAX_UNSIGNED_SEQUENCE;
    }

    /** Allocates the next monotonic {@link EntityId}, failing before wraparound if exhausted. */
    public EntityId allocate() {
        if (lastIssuedSequence == MAX_UNSIGNED_SEQUENCE) {
            throw new AllocationExhaustedException(
                    "Allocator exhausted for kind " + kind + " scope '" + ownerScope + "'");
        }
        lastIssuedSequence += 1L;
        return new EntityId(kind, ownerScope, lastIssuedSequence);
    }
}
