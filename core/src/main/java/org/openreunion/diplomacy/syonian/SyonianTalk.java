package org.openreunion.diplomacy.syonian;

import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.MenuRef;
import org.openreunion.diplomacy.AlienTalkTable.Transition;

/** Syonian high-council dialogue on Rigel 2 revealing the Sol system and granting energy shield knowledge. */
public final class SyonianTalk {
    public static final AlienTalkTable TABLE = new AlienTalkTable(
            10,
            MenuId.COUNCIL_GREETING.menu(Transition.opensMenu(Question.WHO_ARE_YOU, 2, MenuId.ORIGINS)),
            MenuId.ORIGINS.menu(Transition.opensMenu(Question.WHY_SEPARATE, 3, MenuId.EARTH_HOMEWORLD)),
            MenuId.EARTH_HOMEWORLD.menu(Transition.opensMenu(Question.ASK_LOCATION, 4, MenuId.EARTH_CRISIS)),
            MenuId.EARTH_CRISIS.menu(Transition.opensMenu(Question.ASK_THREAT, 5, MenuId.DEFENCE_TECH)),
            MenuId.DEFENCE_TECH.menu(Transition.opensMenu(Question.ASK_DEFENCE, 6, MenuId.TRANSFER)),
            MenuId.TRANSFER.menu(
                    Transition.returnsToCommand(Question.ACCEPT_TRANSFER, 7, Effect.REVEAL_SOL_AND_SHIELD)));

    private SyonianTalk() {}

    private enum Question implements AlienTalkTable.Question {
        WHO_ARE_YOU(1),
        WHY_SEPARATE(2),
        ASK_LOCATION(3),
        ASK_THREAT(4),
        ASK_DEFENCE(5),
        ACCEPT_TRANSFER(6);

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
        COUNCIL_GREETING(1),
        ORIGINS(2),
        EARTH_HOMEWORLD(3),
        EARTH_CRISIS(4),
        DEFENCE_TECH(5),
        TRANSFER(6);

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
