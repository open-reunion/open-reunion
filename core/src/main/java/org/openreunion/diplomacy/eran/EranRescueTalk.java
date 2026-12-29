package org.openreunion.diplomacy.eran;

import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.MenuRef;
import org.openreunion.diplomacy.AlienTalkTable.Transition;

/** Eran supernova warning and evacuation rescue dialogue triggered upon arriving at an Antares colony. */
public final class EranRescueTalk {
    public static final AlienTalkTable TABLE = new AlienTalkTable(
            9,
            MenuId.GREETING.menu(Transition.opensMenu(Question.SUPERNOVA_WARNING, 2, MenuId.TIME_REMAINING)),
            MenuId.TIME_REMAINING.menu(Transition.opensMenu(Question.DAYS_LEFT, 3, MenuId.EVACUATION_CHOICE)),
            MenuId.EVACUATION_CHOICE.menu(
                    Transition.returnsToCommand(Question.WELCOME_ERANS, 4, Effect.ALLY_ERANS),
                    Transition.returnsToCommand(Question.DECLINE_RESCUE, 5)));

    private EranRescueTalk() {}

    private enum Question implements AlienTalkTable.Question {
        SUPERNOVA_WARNING(1),
        DAYS_LEFT(2),
        WELCOME_ERANS(3),
        DECLINE_RESCUE(4);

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
        TIME_REMAINING(2),
        EVACUATION_CHOICE(3);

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
