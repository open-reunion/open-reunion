package org.openreunion.entity;

/**
 * Thrown when an {@link EntityIdAllocator} has reached unsigned 64-bit maximum {@code 2^64 - 1} and cannot issue
 * another identity without wrapping or reusing a prior sequence.
 */
public final class AllocationExhaustedException extends RuntimeException {
    /** Creates an exhaustion exception describing the saturated allocator scope. */
    public AllocationExhaustedException(String message) {
        super(message);
    }
}
