package org.openreunion.diplomacy.kall;

import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.MenuRef;
import org.openreunion.diplomacy.AlienTalkTable.Transition;

/** Kall first contact and the offer of Starfighters. */
public final class StarfighterGiftTalk {
    private static final Transition DECLINE_GIFT = Transition.returnsToCommand(Question.DECLINE_GIFT, 6);

    public static final AlienTalkTable TABLE = new AlienTalkTable(
            5,
            MenuId.GREETING.menu(Transition.opensMenu(Question.GREET_ENVOY, 2, MenuId.MORGRUL_THREAT)),
            MenuId.MORGRUL_THREAT.menu(
                    Transition.opensMenu(Question.CONFIRM_MORGRUL_THREAT, 3, MenuId.GIFT_OFFER),
                    Transition.opensMenu(Question.BOAST, 4, MenuId.AFTER_BOAST)),
            MenuId.AFTER_BOAST.menu(DECLINE_GIFT, Transition.opensMenu(Question.RECONSIDER_GIFT, 3, MenuId.GIFT_OFFER)),
            MenuId.GIFT_OFFER.menu(
                    Transition.returnsToCommand(Question.ACCEPT_STARFIGHTERS, 5, Effect.ACCEPT_KALL_STARFIGHTERS),
                    DECLINE_GIFT));

    private StarfighterGiftTalk() {}

    private enum Question implements AlienTalkTable.Question {
        GREET_ENVOY(1),
        CONFIRM_MORGRUL_THREAT(2),
        BOAST(3),
        ACCEPT_STARFIGHTERS(4),
        DECLINE_GIFT(5),
        RECONSIDER_GIFT(6);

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
        MORGRUL_THREAT(2),
        AFTER_BOAST(3),
        GIFT_OFFER(4);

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
