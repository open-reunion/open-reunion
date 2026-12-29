package org.openreunion.diplomacy.morgrul;

import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.MenuRef;
import org.openreunion.diplomacy.AlienTalkTable.Transition;

/** Captured Morgrul prisoner interrogation after intercepting the armed Phoenix vessel. */
public final class PrisonerTalk {
    private static final Transition REFUSE_OFFER = Transition.returnsToCommand(Question.REFUSE_OFFER, 5);
    private static final Transition REFUSE_RELEASE = Transition.returnsToCommand(Question.REFUSE_RELEASE, 5);

    public static final AlienTalkTable TABLE = new AlienTalkTable(
            6,
            MenuId.GREETING.menu(
                    Transition.returnsToCommand(Question.RELEASE_IMMEDIATELY, 2),
                    Transition.opensMenu(
                            Question.INTERROGATE_ALLIES, 3, MenuId.RELEASE_WARNING, Effect.CANCEL_KALL_BETRAYAL),
                    REFUSE_OFFER),
            MenuId.RELEASE_WARNING.menu(Transition.opensMenu(Question.SEND_WARNING, 4, MenuId.RELEASE_DECISION)),
            MenuId.RELEASE_DECISION.menu(
                    Transition.returnsToCommand(Question.ALLOW_ESCAPE, 2, Effect.DELAY_MORGRUL_THIRD_WAVE),
                    REFUSE_RELEASE));

    private PrisonerTalk() {}

    private enum Question implements AlienTalkTable.Question {
        RELEASE_IMMEDIATELY(1),
        INTERROGATE_ALLIES(2),
        REFUSE_OFFER(3),
        SEND_WARNING(4),
        ALLOW_ESCAPE(5),
        REFUSE_RELEASE(6);

        private final int questionId;

        Question(int questionId) {
            this.questionId = questionId;
        }

        @Override
        public int questionId() {
            return questionId;
        }
    }

    private enum MenuId implements MenuRef {
        GREETING(1),
        RELEASE_WARNING(2),
        RELEASE_DECISION(3);

        private final int number;

        MenuId(int number) {
            this.number = number;
        }

        @Override
        public int menuNumber() {
            return number;
        }
    }
}
