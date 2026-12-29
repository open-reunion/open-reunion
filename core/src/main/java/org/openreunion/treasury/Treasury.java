package org.openreunion.treasury;

/**
 * Authoritative campaign treasury holding whole Credits and exact twenty-fourths carry.
 *
 * <p>Direct spending and credits operate strictly on whole {@code credits} while hourly tax settlement accrues exact
 * integer numerators in units of {@code 1/24} Credit, retaining the signed remainder {@code -23..23} across hours and
 * body losses.
 */
public final class Treasury {
    public static final int CARRY_DENOMINATOR = 24;
    private static final int MAX_ABS_CARRY = CARRY_DENOMINATOR - 1;

    private long credits;
    private int carry;

    /** Creates a treasury initialised with whole {@code credits} and signed twenty-fourths {@code carry}. */
    public Treasury(long credits, int carry) {
        if (carry < -MAX_ABS_CARRY || carry > MAX_ABS_CARRY) {
            throw new IllegalArgumentException(
                    "Treasury carry must be within [-" + MAX_ABS_CARRY + ", " + MAX_ABS_CARRY + "]: " + carry);
        }
        this.credits = credits;
        this.carry = carry;
    }

    /** Returns the whole-Credit balance. */
    public long credits() {
        return credits;
    }

    /** Returns the signed remainder numerator in twenty-fourths of a Credit ({@code -23..23}). */
    public int carry() {
        return carry;
    }

    /** Returns {@code true} when {@code amount} is non-negative and whole {@code credits} cover it. */
    public boolean canAfford(long amount) {
        return amount >= 0L && credits >= amount;
    }

    /**
     * Atomically debits {@code amount} whole Credits when affordable, returning {@code false} without mutating balance
     * or carry if funds are insufficient.
     */
    public boolean spend(long amount) {
        if (amount < 0L) {
            throw new IllegalArgumentException("Spend amount must be non-negative: " + amount);
        }
        if (credits < amount) {
            return false;
        }
        credits -= amount;
        return true;
    }

    /** Credits {@code amount} whole Credits without touching retained twenty-fourths carry. */
    public void credit(long amount) {
        if (amount < 0L) {
            throw new IllegalArgumentException("Credit amount must be non-negative: " + amount);
        }
        credits = Math.addExact(credits, amount);
    }

    /** Applies a signed whole-Credit adjustment (such as demolition fees) without modifying twenty-fourths carry. */
    public void adjustSigned(long deltaCredits) {
        credits = Math.addExact(credits, deltaCredits);
    }

    /**
     * Accrues a signed numerator in twenty-fourths of a Credit, truncating whole Credits towards zero and retaining the
     * signed remainder atomically. If whole-balance arithmetic overflows {@code long}, neither {@code credits} nor
     * {@code carry} is modified.
     */
    public long accrueTwentyFourths(long deltaTwentyFourths) {
        long combined = Math.addExact((long) carry, deltaTwentyFourths);
        long whole = combined / CARRY_DENOMINATOR;
        int nextCarry = (int) (combined % CARRY_DENOMINATOR);
        long nextCredits = Math.addExact(credits, whole);
        credits = nextCredits;
        carry = nextCarry;
        return whole;
    }
}
