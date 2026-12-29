package org.openreunion.persistence;

import java.util.Objects;
import org.openreunion.diplomacy.catalogue.AlienTalkCatalogue;
import org.openreunion.model.StaffRole;

/**
 * Closed detached representation of an active in-campaign dialogue interaction ({@code None}, {@code AlienTalk},
 * {@code Advisor}, or {@code SpaceLocal}) without UI handles or cached text buffers.
 */
public sealed interface SettledInteraction
        permits SettledInteraction.None,
                SettledInteraction.AlienTalk,
                SettledInteraction.Advisor,
                SettledInteraction.SpaceLocal {

    /** No active dialogue interaction. */
    record None() implements SettledInteraction {}

    /** Active Alien Diplomacy interaction: either awaiting question choice or awaiting reply acknowledgement. */
    record AlienTalk(
            int talkId, int menuNumber, boolean locked, int selectedQuestion, int replyLine, int nextMenuNumber)
            implements SettledInteraction {
        public AlienTalk {
            if (!AlienTalkCatalogue.isSupportedTalk(talkId)) {
                throw new IllegalArgumentException("Unsupported AlienTalk id: " + talkId);
            }
            if (!AlienTalkCatalogue.hasMenu(talkId, menuNumber)) {
                throw new IllegalArgumentException("Invalid menuNumber " + menuNumber + " for AlienTalk " + talkId);
            }
            if (!locked && (selectedQuestion != 0 || replyLine != 0 || nextMenuNumber != 0)) {
                throw new IllegalArgumentException(
                        "Choice-ready AlienTalk cannot carry selectedQuestion, replyLine, or nextMenuNumber");
            }
            if (locked
                    && !AlienTalkCatalogue.hasLockedTransition(
                            talkId, menuNumber, selectedQuestion, replyLine, nextMenuNumber)) {
                throw new IllegalArgumentException("Invalid locked AlienTalk tuple: talk=" + talkId + ", menu="
                        + menuNumber + ", question=" + selectedQuestion + ", reply=" + replyLine + ", nextMenu="
                        + nextMenuNumber);
            }
        }
    }

    /** Active Command Room Advisor interaction: either choice-ready or awaiting reply acknowledgement. */
    record Advisor(StaffRole role, int menuNumber, boolean locked, int replyLine) implements SettledInteraction {
        public Advisor {
            Objects.requireNonNull(role, "role");
            if (menuNumber < 1 || menuNumber > 3) {
                throw new IllegalArgumentException("Advisor menuNumber out of range 1..3: " + menuNumber);
            }
            if (!locked && replyLine != 0) {
                throw new IllegalArgumentException("Choice-ready Advisor interaction cannot carry replyLine");
            }
            if (locked && replyLine <= 0) {
                throw new IllegalArgumentException("Locked Advisor reply requires positive replyLine");
            }
        }
    }

    /** Active Space Local dialogue paired with {@code spaceLocal.pendingOffer()}. */
    record SpaceLocal(boolean locked) implements SettledInteraction {}
}
