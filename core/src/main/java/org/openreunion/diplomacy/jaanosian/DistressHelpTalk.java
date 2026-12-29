package org.openreunion.diplomacy.jaanosian;

import java.util.List;
import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.MenuRef;
import org.openreunion.diplomacy.AlienTalkTable.Transition;

/** The translated Jaanosian distress call and its request for military help. */
public final class DistressHelpTalk {
    private static final List<Transition> HELP_CHOICES = List.of(
            Transition.returnsToCommand(Question.PROMISE_HELP, 5, Effect.ACCEPT_JAANOSIAN_HELP),
            Transition.returnsToCommand(Question.REQUEST_WEAPON_PLANS, 6, Effect.ACCEPT_JAANOSIAN_HELP),
            Transition.returnsToCommand(Question.REFUSE_HELP, 7));

    public static final AlienTalkTable TABLE = new AlienTalkTable(
            4,
            MenuId.GREETING.menu(Transition.opensMenu(Question.GREET_ENVOY, 2, MenuId.REQUEST_FOR_HELP)),
            MenuId.REQUEST_FOR_HELP.menu(
                    Transition.opensMenu(Question.ASK_FOR_WEAPONS, 3, MenuId.WEAPONS_OFFER),
                    Transition.opensMenu(Question.OBJECT_TO_WAR, 4, MenuId.RECONSIDER_HELP)),
            MenuId.WEAPONS_OFFER.menu(HELP_CHOICES),
            MenuId.RECONSIDER_HELP.menu(HELP_CHOICES));

    private DistressHelpTalk() {}

    private enum Question implements AlienTalkTable.Question {
        GREET_ENVOY(1),
        ASK_FOR_WEAPONS(2),
        OBJECT_TO_WAR(3),
        PROMISE_HELP(4),
        REQUEST_WEAPON_PLANS(5),
        REFUSE_HELP(6);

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
        REQUEST_FOR_HELP(2),
        WEAPONS_OFFER(3),
        RECONSIDER_HELP(4);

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
