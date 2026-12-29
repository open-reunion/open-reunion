package org.openreunion.random;

/**
 * Authoritative deterministic random source for campaign simulation and test tapes.
 *
 * <p>Rendering, queries, and save captures must never advance this stream.
 */
public interface SemanticRandom {
    /** Returns the current unsigned 32-bit internal generator state in {@code 0..4294967295}. */
    long stateUnsigned();

    /** Returns the total number of draws consumed on this stream instance. */
    long drawCount();

    /** Advances the stream by one full-width unsigned 32-bit draw in {@code 0..4294967295}. */
    long nextUnsigned32();

    /**
     * Advances the stream once and returns a scaled integer for an unsigned 16-bit bound {@code 0..65535}.
     *
     * <p>Both bound {@code 0} and bound {@code 1} advance the generator state once, increment {@link #drawCount()}
     * once, and return {@code 0}.
     */
    int nextWord(int bound);
}
