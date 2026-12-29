package org.openreunion.diplomacy.jaanosian;

import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.MenuRef;
import org.openreunion.diplomacy.AlienTalkTable.Transition;

/** The Jaanosian offer to sell a recovered device for analysis. */
public final class HyperspaceDeviceTalk {
    public static final AlienTalkTable TABLE = new AlienTalkTable(
            3,
            MenuId.GREETING.menu(Transition.opensMenu(Question.GREET_ENVOY, 2, MenuId.PROPOSITION)),
            MenuId.PROPOSITION.menu(Transition.opensMenu(Question.ASK_ABOUT_PROPOSITION, 3, MenuId.DEVICE_OFFER)),
            MenuId.DEVICE_OFFER.menu(
                    Transition.returnsToCommand(Question.REFUSE_DEAL, 5),
                    Transition.returnsToCommand(Question.DECLINE_UNKNOWN_DEVICE, 5),
                    Transition.opensMenu(Question.ASK_PRICE, 4, MenuId.PRICE_QUOTED)),
            MenuId.PRICE_QUOTED.menu(
                    Transition.returnsToCommand(Question.BUY_DEVICE, 6, Effect.BUY_HYPERSPACE_DEVICE),
                    Transition.returnsToCommand(Question.DECLINE_PRICE, 5)));

    private HyperspaceDeviceTalk() {}

    private enum Question implements AlienTalkTable.Question {
        GREET_ENVOY(1),
        ASK_ABOUT_PROPOSITION(2),
        REFUSE_DEAL(3),
        DECLINE_UNKNOWN_DEVICE(4),
        ASK_PRICE(5),
        BUY_DEVICE(6),
        DECLINE_PRICE(7);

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
        PROPOSITION(2),
        DEVICE_OFFER(3),
        PRICE_QUOTED(4);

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
