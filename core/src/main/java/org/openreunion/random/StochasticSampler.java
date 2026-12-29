package org.openreunion.random;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Exact rational-to-32-bit-grid quantisation and stochastic event/route sampling.
 *
 * <p>Quantises probabilities in {@code [0, 1]} onto {@code 0..2^32} using deterministic nearest-integer rounding with
 * ties to even. Draw admission follows exact probabilities: exact {@code 0} and {@code 1} consume zero draws, while
 * interior probabilities consume one draw even if grid quantisation rounds to {@code 0} or {@code 2^32}.
 */
public final class StochasticSampler {
    public static final long GRID_SIZE = 1L << 32;
    private static final BigInteger BIG_GRID_SIZE = BigInteger.ONE.shiftLeft(32);
    private static final int HOURS_PER_DAY = 24;

    private StochasticSampler() {}

    /** Quantises an exact probability in {@code [0, 1]} onto {@code 0..2^32} using ties-to-even rounding. */
    public static long quantiseProbability32(Rational probability) {
        requireUnitInterval(probability, "probability");
        if (probability.isZero()) {
            return 0L;
        }
        if (probability.isOne()) {
            return GRID_SIZE;
        }
        BigInteger scaled = probability.numerator().multiply(BIG_GRID_SIZE);
        BigInteger[] divRem = scaled.divideAndRemainder(probability.denominator());
        BigInteger quotient = divRem[0];
        BigInteger remainder = divRem[1];
        int cmp = remainder.shiftLeft(1).compareTo(probability.denominator());
        if (cmp > 0 || (cmp == 0 && quotient.testBit(0))) {
            quotient = quotient.add(BigInteger.ONE);
        }
        return quotient.longValueExact();
    }

    /** Computes exact {@code round_even(2^32 * (1 - (1 - P_day)^(1/24)))} without floating-point approximation. */
    public static long quantiseHourlyThresholdFromDaily(Rational dailyProbability) {
        requireUnitInterval(dailyProbability, "dailyProbability");
        if (dailyProbability.isZero()) {
            return 0L;
        }
        if (dailyProbability.isOne()) {
            return GRID_SIZE;
        }
        Rational survival = Rational.ONE.subtract(dailyProbability);
        BigInteger sNum = survival.numerator();
        BigInteger sDen = survival.denominator();
        BigInteger gridPower = BIG_GRID_SIZE.pow(HOURS_PER_DAY);
        BigInteger target = sNum.multiply(gridPower);

        long low = 0L;
        long high = GRID_SIZE;
        while (low < high) {
            long mid = low + ((high - low + 1L) >>> 1);
            BigInteger lhs = BigInteger.valueOf(mid).pow(HOURS_PER_DAY).multiply(sDen);
            if (lhs.compareTo(target) <= 0) {
                low = mid;
            } else {
                high = mid - 1L;
            }
        }
        // Now low <= 2^32 * S^(1/24) < low + 1. Compare S^(1/24) to midpoint (2*low + 1) / 2.
        BigInteger midpointNum = BigInteger.valueOf(low).shiftLeft(1).add(BigInteger.ONE);
        BigInteger midpointPow = midpointNum.pow(HOURS_PER_DAY).multiply(sDen);
        BigInteger targetHalf = target.shiftLeft(HOURS_PER_DAY);
        int cmp = midpointPow.compareTo(targetHalf);
        long survivalGrid;
        if (cmp < 0) {
            // Midpoint < 2^32 * S^(1/24), so S^(1/24) is strictly above midpoint.
            survivalGrid = low + 1L;
        } else if (cmp > 0) {
            survivalGrid = low;
        } else {
            // Exact half-tie: round to even. Note GRID_SIZE is even, so GRID_SIZE - u is even iff u is even.
            if ((low & 1L) != 0L) {
                survivalGrid = low + 1L;
            } else {
                survivalGrid = low;
            }
        }
        return GRID_SIZE - survivalGrid;
    }

    /**
     * Evaluates a Bernoulli trial using exact draw admission and ties-to-even grid quantisation.
     *
     * <p>Exact {@code 0} returns {@code false} and exact {@code 1} returns {@code true}, both with zero draws. Any
     * strictly interior probability consumes one {@link SemanticRandom#nextUnsigned32()} draw.
     */
    public static boolean sampleEvent(Rational exactProbability, SemanticRandom random) {
        requireUnitInterval(exactProbability, "exactProbability");
        Objects.requireNonNull(random, "random");
        if (exactProbability.isZero()) {
            return false;
        }
        if (exactProbability.isOne()) {
            return true;
        }
        long threshold = quantiseProbability32(exactProbability);
        long draw = random.nextUnsigned32();
        return draw < threshold;
    }

    /**
     * Evaluates one hourly Bernoulli trial derived from {@code dailyProbability} via {@code 1 - (1 - P_day)^(1/24)},
     * drawing zero times for exact {@code 0} or {@code 1} and strictly once for any interior daily probability.
     */
    public static boolean sampleHourlyFromDailyProbability(Rational dailyProbability, SemanticRandom random) {
        requireUnitInterval(dailyProbability, "dailyProbability");
        Objects.requireNonNull(random, "random");
        if (dailyProbability.isZero()) {
            return false;
        }
        if (dailyProbability.isOne()) {
            return true;
        }
        long threshold = quantiseHourlyThresholdFromDaily(dailyProbability);
        long draw = random.nextUnsigned32();
        return draw < threshold;
    }

    /** Computes exact source-ordered weights {@code w_j = p_j * prod_{i < j} (1 - p_i)} for candidate routes. */
    public static List<Rational> computeOrderedRouteWeights(List<Rational> orderedProbabilities) {
        Objects.requireNonNull(orderedProbabilities, "orderedProbabilities");
        var weights = new ArrayList<Rational>(orderedProbabilities.size());
        Rational surviving = Rational.ONE;
        for (int i = 0; i < orderedProbabilities.size(); i++) {
            Rational probability = orderedProbabilities.get(i);
            requireUnitInterval(probability, "orderedProbabilities[" + i + "]");
            weights.add(probability.multiply(surviving));
            surviving = surviving.multiply(Rational.ONE.subtract(probability));
        }
        return List.copyOf(weights);
    }

    /**
     * Selects one index from ordered route probabilities conditional on at least one route having positive weight.
     *
     * <p>When only one route has positive weight, returns that route with zero RNG draws. When multiple routes have
     * positive weight, consumes one full-width draw against ties-to-even quantised cumulative boundaries.
     */
    public static int selectOrderedRoute(List<Rational> orderedProbabilities, SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        List<Rational> weights = computeOrderedRouteWeights(orderedProbabilities);
        int positiveCount = 0;
        int solePositiveIndex = -1;
        Rational total = Rational.ZERO;
        for (int i = 0; i < weights.size(); i++) {
            Rational weight = weights.get(i);
            if (!weight.isZero()) {
                positiveCount++;
                solePositiveIndex = i;
                total = total.add(weight);
            }
        }
        if (positiveCount == 0) {
            throw new IllegalArgumentException("At least one route must have positive weight");
        }
        if (positiveCount == 1) {
            return solePositiveIndex;
        }

        long[] cumulativeBoundaries = new long[weights.size()];
        Rational running = Rational.ZERO;
        for (int i = 0; i < weights.size(); i++) {
            running = running.add(weights.get(i));
            Rational cumulative = running.divide(total);
            cumulativeBoundaries[i] = quantiseProbability32(cumulative);
        }

        long draw = random.nextUnsigned32();
        for (int i = 0; i < weights.size(); i++) {
            if (!weights.get(i).isZero() && cumulativeBoundaries[i] > draw) {
                return i;
            }
        }
        return solePositiveIndex;
    }

    private static void requireUnitInterval(Rational value, String name) {
        Objects.requireNonNull(value, name);
        if (value.compareTo(Rational.ZERO) < 0 || value.compareTo(Rational.ONE) > 0) {
            throw new IllegalArgumentException(name + " must be in [0, 1], got " + value);
        }
    }
}
