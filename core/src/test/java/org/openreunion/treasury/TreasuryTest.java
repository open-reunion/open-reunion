package org.openreunion.treasury;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TreasuryTest {
    @Test
    @DisplayName("Treasury initialises with exact balance and signed twenty-fourths carry bounds")
    void initialisesAndValidatesCarryBounds() {
        var treasury = new Treasury(120_000L, -2);
        assertThat(treasury.credits()).isEqualTo(120_000L);
        assertThat(treasury.carry()).isEqualTo(-2);

        assertThatThrownBy(() -> new Treasury(0L, 24)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Treasury(0L, -24)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Treasury spend refuses insufficient or negative debits atomically without altering carry")
    void spendChecksBalanceAndPreservesCarry() {
        var treasury = new Treasury(1_000L, 11);

        assertThat(treasury.canAfford(1_000L)).isTrue();
        assertThat(treasury.canAfford(1_001L)).isFalse();
        assertThat(treasury.spend(1_001L)).isFalse();
        assertThat(treasury.credits()).isEqualTo(1_000L);
        assertThat(treasury.carry()).isEqualTo(11);

        assertThat(treasury.spend(400L)).isTrue();
        assertThat(treasury.credits()).isEqualTo(600L);
        assertThat(treasury.carry()).isEqualTo(11);

        assertThatThrownBy(() -> treasury.spend(-1L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> treasury.credit(-5L)).isInstanceOf(IllegalArgumentException.class);

        treasury.adjustSigned(-1_000L);
        assertThat(treasury.credits()).isEqualTo(-400L);
        assertThat(treasury.carry()).isEqualTo(11);
        treasury.adjustSigned(500L);
        assertThat(treasury.credits()).isEqualTo(100L);
    }

    @Test
    @DisplayName("Treasury pools signed tax twenty-fourths with truncation towards zero and signed carry retention")
    void poolsSignedTwentyFourthsWithExactCarry() {
        var positive = new Treasury(0L, 0);
        assertThat(positive.accrueTwentyFourths(13L + 13L)).isEqualTo(1L);
        assertThat(positive.credits()).isEqualTo(1L);
        assertThat(positive.carry()).isEqualTo(2);

        var negative = new Treasury(10L, 0);
        assertThat(negative.accrueTwentyFourths(-13L - 13L)).isEqualTo(-1L);
        assertThat(negative.credits()).isEqualTo(9L);
        assertThat(negative.carry()).isEqualTo(-2);

        assertThat(negative.accrueTwentyFourths(13L)).isZero();
        assertThat(negative.credits()).isEqualTo(9L);
        assertThat(negative.carry()).isEqualTo(11);

        var highBalance = new Treasury(1_000_000_000L, 0);
        assertThat(highBalance.accrueTwentyFourths(-25L)).isEqualTo(-1L);
        assertThat(highBalance.credits()).isEqualTo(999_999_999L);
        assertThat(highBalance.carry()).isEqualTo(-1);
    }

    @Test
    @DisplayName("Treasury settlement overflow publishes neither credits nor carry update")
    void settlementOverflowIsAtomic() {
        var maxTreasury = new Treasury(Long.MAX_VALUE, 20);
        assertThatThrownBy(() -> maxTreasury.accrueTwentyFourths(4L)).isInstanceOf(ArithmeticException.class);
        assertThat(maxTreasury.credits()).isEqualTo(Long.MAX_VALUE);
        assertThat(maxTreasury.carry()).isEqualTo(20);

        var minTreasury = new Treasury(Long.MIN_VALUE, -20);
        assertThatThrownBy(() -> minTreasury.accrueTwentyFourths(-4L)).isInstanceOf(ArithmeticException.class);
        assertThat(minTreasury.credits()).isEqualTo(Long.MIN_VALUE);
        assertThat(minTreasury.carry()).isEqualTo(-20);
    }
}
