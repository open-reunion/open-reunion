package org.openreunion.spacelocal;

import java.util.List;
import java.util.Objects;
import org.openreunion.model.LocalActor;

/**
 * Snapshot of an open Space Local dialogue menu or locked post-answer reply, preserving quoted Spy intelligence terms,
 * phrasing choices, and active Pirate deal context across save and restore without replaying opening or answer side
 * effects.
 *
 * <p>{@code quotedTargetFactionOrdinal} holds the Spy report target faction ordinal ({@code 0} before a target is
 * chosen) and must remain {@code 0} for all other contacts. {@code offerPrice} carries the quoted credit fee without
 * re-checking the Spy pricing formula so independently constructed quotes remain representable.
 */
public record PendingLocalOffer(
        LocalActor actor,
        int menuIndex,
        List<Integer> questions,
        boolean replied,
        int selectedQuestion,
        int replyLine,
        int nextMenuIndex,
        int quotedTargetFactionOrdinal,
        long offerPrice,
        int replyVariant,
        int activeDealIndex) {

    public PendingLocalOffer {
        Objects.requireNonNull(actor, "actor");
        questions = List.copyOf(questions);
        if (menuIndex < 1) {
            throw new IllegalArgumentException("menuIndex must be >= 1: " + menuIndex);
        }
        if (quotedTargetFactionOrdinal < 0) {
            throw new IllegalArgumentException(
                    "quotedTargetFactionOrdinal cannot be negative: " + quotedTargetFactionOrdinal);
        }
        if (actor != LocalActor.SPY && quotedTargetFactionOrdinal != 0) {
            throw new IllegalArgumentException("Only SPY offers may carry quotedTargetFactionOrdinal, got "
                    + quotedTargetFactionOrdinal
                    + " for "
                    + actor);
        }
        if (offerPrice < 0L) {
            throw new IllegalArgumentException("offerPrice cannot be negative: " + offerPrice);
        }
        if (replied && selectedQuestion <= 0) {
            throw new IllegalArgumentException("Locked Space Local reply requires selectedQuestion > 0");
        }
        if (actor == LocalActor.PIRATE && (menuIndex == 3 || menuIndex == 4 || menuIndex == 5)) {
            if (activeDealIndex < 1 || activeDealIndex > 10) {
                throw new IllegalArgumentException("Forged Pirate offer missing valid active deal");
            }
        }
    }
}
