package org.openreunion.session.workflow;

import java.util.Objects;
import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.OpenMenu;
import org.openreunion.diplomacy.AlienTalkTable.Reply;
import org.openreunion.diplomacy.AlienTalkTable.ReturnToCommandRoom;
import org.openreunion.diplomacy.AlienTalkTable.Transition;
import org.openreunion.diplomacy.catalogue.AlienTalkCatalogue;
import org.openreunion.persistence.SettledInteraction;

/** The current menu or the reply awaiting acknowledgement in a live alien conversation. */
sealed interface AlienTalkInteraction {
    SettledInteraction.AlienTalk snapshot();

    static AlienTalkInteraction restore(SettledInteraction.AlienTalk saved) {
        Objects.requireNonNull(saved, "saved");
        AlienTalkTable table = AlienTalkCatalogue.require(saved.talkId());
        ChoiceReady origin = new ChoiceReady(table, saved.menuNumber());
        if (!saved.locked()) {
            return origin;
        }
        Transition transition = table.transition(saved.menuNumber(), saved.selectedQuestion())
                .orElseThrow(() -> new IllegalArgumentException("Invalid saved AlienTalk question "
                        + saved.selectedQuestion()
                        + " for talk "
                        + saved.talkId()
                        + " menu "
                        + saved.menuNumber()));
        int expectedNextMenu = switch (transition.reply().continuation()) {
            case OpenMenu(int number) -> number;
            case ReturnToCommandRoom _ -> 0;
        };
        if (transition.reply().line() != saved.replyLine() || expectedNextMenu != saved.nextMenuNumber()) {
            throw new IllegalArgumentException("Mismatched saved AlienTalk reply tuple for talk "
                    + saved.talkId()
                    + " menu "
                    + saved.menuNumber()
                    + " question "
                    + saved.selectedQuestion());
        }
        return new LockedReply(origin, saved.selectedQuestion(), transition.reply());
    }

    record ChoiceReady(AlienTalkTable table, int menuNumber) implements AlienTalkInteraction {
        public ChoiceReady {
            Objects.requireNonNull(table, "table");
            if (!table.hasMenu(menuNumber)) {
                throw new IllegalArgumentException(
                        "Invalid menuNumber " + menuNumber + " for AlienTalk " + table.talkId());
            }
        }

        @Override
        public SettledInteraction.AlienTalk snapshot() {
            return new SettledInteraction.AlienTalk(table.talkId(), menuNumber, false, 0, 0, 0);
        }
    }

    record LockedReply(ChoiceReady origin, int selectedQuestion, Reply reply) implements AlienTalkInteraction {
        public LockedReply {
            Objects.requireNonNull(origin, "origin");
            Objects.requireNonNull(reply, "reply");
            Transition expected = origin.table()
                    .transition(origin.menuNumber(), selectedQuestion)
                    .orElseThrow(() -> new IllegalArgumentException("Invalid question "
                            + selectedQuestion
                            + " for AlienTalk "
                            + origin.table().talkId()
                            + " menu "
                            + origin.menuNumber()));
            if (!expected.reply().equals(reply)) {
                throw new IllegalArgumentException("Invalid locked reply for AlienTalk "
                        + origin.table().talkId()
                        + " menu "
                        + origin.menuNumber()
                        + " question "
                        + selectedQuestion);
            }
        }

        @Override
        public SettledInteraction.AlienTalk snapshot() {
            int nextMenuNumber = switch (reply.continuation()) {
                case OpenMenu(int number) -> number;
                case ReturnToCommandRoom _ -> 0;
            };
            return new SettledInteraction.AlienTalk(
                    origin.table().talkId(), origin.menuNumber(), true, selectedQuestion, reply.line(), nextMenuNumber);
        }
    }
}
