package org.openreunion.entity;

import java.util.Objects;

/**
 * Stable runtime identity combining {@link EntityKind}, optional owner scope, and an unsigned 64-bit sequence.
 *
 * <p>Valid sequences occupy the unsigned 64-bit range {@code 1..18446744073709551615}; sequence {@code 0} is reserved
 * to represent an unused allocator state and is rejected as an entity identity.
 */
public record EntityId(EntityKind kind, String ownerScope, long sequence) {
    public EntityId {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(ownerScope, "ownerScope");
        if (kind.isOwnerScoped() && ownerScope.isBlank()) {
            throw new IllegalArgumentException("EntityKind " + kind + " requires a non-blank ownerScope");
        }
        if (!kind.isOwnerScoped() && !ownerScope.isEmpty()) {
            throw new IllegalArgumentException("EntityKind " + kind + " does not accept an ownerScope");
        }
        if (sequence == 0L) {
            throw new IllegalArgumentException("Entity sequence must be in unsigned range 1..2^64-1");
        }
    }

    /** Creates a campaign-scoped entity identity for a non-owner-scoped kind. */
    public static EntityId of(EntityKind kind, long sequence) {
        return new EntityId(kind, "", sequence);
    }

    /** Creates an owner-scoped entity identity. */
    public static EntityId scoped(EntityKind kind, String ownerScope, long sequence) {
        return new EntityId(kind, ownerScope, sequence);
    }

    /** Returns the canonical base-10 unsigned decimal string for {@link #sequence()}. */
    public String sequenceDecimal() {
        return Long.toUnsignedString(sequence);
    }

    /**
     * Parses a canonical decimal unsigned 64-bit entity sequence in {@code 1..18446744073709551615}.
     *
     * <p>Rejects {@code "0"}, leading zeros, signs, whitespace, and out-of-range values.
     */
    public static long parseSequence(String decimal) {
        Objects.requireNonNull(decimal, "decimal");
        if (decimal.isEmpty() || decimal.equals("0") || decimal.startsWith("0") || decimal.startsWith("+")) {
            throw new IllegalArgumentException("Invalid canonical entity sequence: '" + decimal + "'");
        }
        for (int i = 0; i < decimal.length(); i++) {
            char c = decimal.charAt(i);
            if (c < '0' || c > '9') {
                throw new IllegalArgumentException("Invalid canonical entity sequence: '" + decimal + "'");
            }
        }
        try {
            long parsed = Long.parseUnsignedLong(decimal);
            if (parsed == 0L) {
                throw new IllegalArgumentException("Entity sequence cannot be zero");
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Entity sequence exceeds unsigned 64-bit range: '" + decimal + "'", ex);
        }
    }
}
