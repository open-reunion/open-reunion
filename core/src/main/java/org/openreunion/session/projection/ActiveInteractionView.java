package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;
import org.openreunion.model.StaffRole;

/**
 * Player-visible active dialogue interaction view ({@code None}, {@code AlienTalk}, {@code Advisor}, or
 * {@code SpaceLocal}).
 */
public sealed interface ActiveInteractionView
        permits ActiveInteractionView.None,
                ActiveInteractionView.AlienTalk,
                ActiveInteractionView.Advisor,
                ActiveInteractionView.SpaceLocal {

    record None() implements ActiveInteractionView {}

    record AlienTalk(
            int talkId, int menuNumber, List<Integer> questions, boolean locked, int replyLine, int nextMenuNumber)
            implements ActiveInteractionView {
        public AlienTalk {
            Objects.requireNonNull(questions, "questions");
            questions = List.copyOf(questions);
        }
    }

    record Advisor(StaffRole role, int menuNumber, boolean locked, int replyLine) implements ActiveInteractionView {
        public Advisor {
            Objects.requireNonNull(role, "role");
        }
    }

    record SpaceLocal(boolean locked) implements ActiveInteractionView {}
}
