package org.openreunion.random;

/**
 * Production 32-bit linear congruential generator implementing {@code reunion-lcg32} revision {@code 1} with adapter
 * {@code reunion-word-scale} revision {@code 1}.
 *
 * <p>Each draw computes {@code s' = (0x08088405 * s + 1) mod 2^32}. Word scaling computes {@code floor(s' *
 * uint16(bound) / 2^32)} without rejection sampling or modulo bias.
 */
public final class ReunionLcg32 implements SemanticRandom {
    public static final String ALGORITHM_ID = "reunion-lcg32";
    public static final int ALGORITHM_REVISION = 1;
    public static final String ADAPTER_ID = "reunion-word-scale";
    public static final int ADAPTER_REVISION = 1;
    public static final int MAX_WORD_BOUND = 65535;
    private static final long MULTIPLIER = 0x08088405L;
    private static final long INCREMENT = 1L;
    private static final long MASK_32 = 0xFFFF_FFFFL;

    private long state;
    private long drawCount;

    /** Creates a generator initialised with an unsigned 32-bit seed in {@code 0..4294967295}. */
    public ReunionLcg32(long unsignedSeed) {
        if (unsignedSeed < 0L || unsignedSeed > MASK_32) {
            throw new IllegalArgumentException("Unsigned 32-bit seed out of range: " + unsignedSeed);
        }
        this.state = unsignedSeed;
    }

    public String algorithmId() {
        return ALGORITHM_ID;
    }

    public int algorithmRevision() {
        return ALGORITHM_REVISION;
    }

    public String adapterId() {
        return ADAPTER_ID;
    }

    public int adapterRevision() {
        return ADAPTER_REVISION;
    }

    @Override
    public long stateUnsigned() {
        return state;
    }

    @Override
    public long drawCount() {
        return drawCount;
    }

    @Override
    public long nextUnsigned32() {
        state = ((MULTIPLIER * state) + INCREMENT) & MASK_32;
        drawCount++;
        return state;
    }

    @Override
    public int nextWord(int bound) {
        if (bound < 0 || bound > MAX_WORD_BOUND) {
            throw new IllegalArgumentException("Word bound out of unsigned 16-bit range 0..65535: " + bound);
        }
        long next = nextUnsigned32();
        return (int) ((next * bound) >>> 32);
    }
}
