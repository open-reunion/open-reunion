package org.openreunion.random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SemanticRandomTest {
    @ParameterizedTest(name = "seed={0} bound={1} -> result={2}, nextState={3}")
    @CsvSource({"1467157059, 176, 77, 1889648464", "89025297, 6, 2, 1782897494", "3809547925, 176, 106, 2611102954"})
    @DisplayName("Word scaler reproduces exact pinned state transitions and outputs")
    void reproducesPinnedWordScaleVectors(long seed, int bound, int expectedValue, long expectedNextState) {
        var rng = new ReunionLcg32(seed);
        assertThat(rng.algorithmId()).isEqualTo("reunion-lcg32");
        assertThat(rng.algorithmRevision()).isEqualTo(1);
        assertThat(rng.adapterId()).isEqualTo("reunion-word-scale");
        assertThat(rng.adapterRevision()).isEqualTo(1);

        int actual = rng.nextWord(bound);
        assertThat(actual).isEqualTo(expectedValue);
        assertThat(rng.stateUnsigned()).isEqualTo(expectedNextState);
        assertThat(rng.drawCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Six-draw sequence from 0x12345678 matches state and return vectors including bound zero")
    void reproducesSixDrawReferenceSequence() {
        var rng = new ReunionLcg32(0x12345678L);
        int[] bounds = {100, 20, 60, 80, 3000, 0};
        int[] expectedValues = {79, 9, 51, 75, 2695, 0};
        long[] expectedStates = {0xCB5B9059L, 0x79FFB5BEL, 0xD9A484B7L, 0xF25CF394L, 0xE60911E5L, 0xE28F6D7AL};

        for (int i = 0; i < bounds.length; i++) {
            assertThat(rng.nextWord(bounds[i])).isEqualTo(expectedValues[i]);
            assertThat(rng.stateUnsigned()).isEqualTo(expectedStates[i]);
            assertThat(rng.drawCount()).isEqualTo(i + 1L);
        }
    }

    @Test
    @DisplayName("Bound 1 advances state once and invalid bounds reject without advancing")
    void handlesBoundOneAndRejectsInvalidBounds() {
        var rng = new ReunionLcg32(0x12345678L);
        assertThat(rng.nextWord(1)).isZero();
        assertThat(rng.stateUnsigned()).isEqualTo(0xCB5B9059L);
        assertThat(rng.drawCount()).isEqualTo(1L);

        assertThatThrownBy(() -> rng.nextWord(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rng.nextWord(65536)).isInstanceOf(IllegalArgumentException.class);
        assertThat(rng.drawCount()).isEqualTo(1L);
        assertThat(rng.stateUnsigned()).isEqualTo(0xCB5B9059L);
    }

    @Test
    @DisplayName("Quantisation rounds ties to even and exact 0/1 skip draws while interior endpoints still draw")
    void quantisesTiesToEvenAndPreservesInteriorDrawAdmission() {
        long twoGrid = 2L * StochasticSampler.GRID_SIZE;
        assertThat(StochasticSampler.quantiseProbability32(Rational.ZERO)).isZero();
        assertThat(StochasticSampler.quantiseProbability32(Rational.ONE)).isEqualTo(StochasticSampler.GRID_SIZE);
        assertThat(StochasticSampler.quantiseProbability32(Rational.of(1L, twoGrid)))
                .isZero();
        assertThat(StochasticSampler.quantiseProbability32(Rational.of(3L, twoGrid)))
                .isEqualTo(2L);
        assertThat(StochasticSampler.quantiseProbability32(Rational.of(1L, 2L))).isEqualTo(1L << 31);

        var rng = new ReunionLcg32(42L);
        assertThat(StochasticSampler.sampleEvent(Rational.ZERO, rng)).isFalse();
        assertThat(StochasticSampler.sampleEvent(Rational.ONE, rng)).isTrue();
        assertThat(rng.drawCount()).isZero();

        // Interior probability that quantises to 0 still consumes one draw and returns false.
        assertThat(StochasticSampler.sampleEvent(Rational.of(1L, twoGrid), rng)).isFalse();
        assertThat(rng.drawCount()).isEqualTo(1L);

        // Interior probability that quantises to 2^32 still consumes one draw and returns true.
        var nearOne = Rational.ONE.subtract(Rational.of(1L, twoGrid));
        assertThat(StochasticSampler.quantiseProbability32(nearOne)).isEqualTo(StochasticSampler.GRID_SIZE);
        assertThat(StochasticSampler.sampleEvent(nearOne, rng)).isTrue();
        assertThat(rng.drawCount()).isEqualTo(2L);
    }

    @Test
    @DisplayName(
            "Ordered route selection avoids drawing for one positive weight and uses cumulative boundaries for two")
    void selectsOrderedRoutesWithoutExtraDraws() {
        var zeroDrawRng = new ReunionLcg32(99L);
        int single = StochasticSampler.selectOrderedRoute(
                List.of(Rational.ZERO, Rational.of(1L, 5L), Rational.ZERO), zeroDrawRng);
        assertThat(single).isEqualTo(1);
        assertThat(zeroDrawRng.drawCount()).isZero();

        var routes = List.of(Rational.of(1L, 5L), Rational.of(1L, 10L));
        var weights = StochasticSampler.computeOrderedRouteWeights(routes);
        assertThat(weights).containsExactly(Rational.of(1L, 5L), Rational.of(2L, 25L));

        long boundary = StochasticSampler.quantiseProbability32(Rational.of(5L, 7L));
        var belowTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(boundary - 1L)));
        assertThat(StochasticSampler.selectOrderedRoute(routes, belowTape)).isZero();

        var exactBoundaryTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(boundary)));
        assertThat(StochasticSampler.selectOrderedRoute(routes, exactBoundaryTape))
                .isEqualTo(1);

        // Even when first route's quantised boundary rounds to 0, two positive weights still consume one draw.
        long twoGrid = 2L * StochasticSampler.GRID_SIZE;
        var tinyFirst = Rational.of(1L, twoGrid);
        var tinyPair = List.of(tinyFirst, Rational.ONE);
        var tinyTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(0L)));
        assertThat(StochasticSampler.selectOrderedRoute(tinyPair, tinyTape)).isEqualTo(1);
        assertThat(tinyTape.drawCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Hourly threshold derivation computes exact 24th-root quantisation without floating point error")
    void computesExactHourlyThresholds() {
        assertThat(StochasticSampler.quantiseHourlyThresholdFromDaily(Rational.ZERO))
                .isZero();
        assertThat(StochasticSampler.quantiseHourlyThresholdFromDaily(Rational.ONE))
                .isEqualTo(StochasticSampler.GRID_SIZE);

        // Daily survival = (1/2)^24 => hourly survival = 1/2 => hourly threshold = 2^31 exactly.
        var exactHalfHourlyDaily = Rational.ONE.subtract(Rational.of(1L, 1L << 24));
        assertThat(StochasticSampler.quantiseHourlyThresholdFromDaily(exactHalfHourlyDaily))
                .isEqualTo(1L << 31);
    }

    @Test
    @DisplayName("Test draw tape rejects wrong bounds, wrong entry types, and tape exhaustion")
    void enforcesDrawTapeBoundsAndExhaustion() {
        var tape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(6, 2)));
        assertThat(tape.algorithmId()).isEqualTo("test-draw-tape");
        assertThat(tape.algorithmRevision()).isEqualTo(1);
        assertThat(tape.adapterId()).isEqualTo("reunion-word-scale");
        assertThat(tape.adapterRevision()).isEqualTo(1);
        assertThatThrownBy(() -> tape.nextWord(5)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(tape::nextUnsigned32).isInstanceOf(IllegalArgumentException.class);
        assertThat(tape.nextWord(6)).isEqualTo(2);
        assertThat(tape.remaining()).isZero();
        assertThatThrownBy(() -> tape.nextWord(6)).isInstanceOf(IllegalStateException.class);
    }
}
