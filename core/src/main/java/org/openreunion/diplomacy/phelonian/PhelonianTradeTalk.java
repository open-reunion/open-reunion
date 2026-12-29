package org.openreunion.diplomacy.phelonian;

import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.MenuRef;
import org.openreunion.diplomacy.AlienTalkTable.Transition;

/** Phelonian mineral-trade and battle-tank technology negotiation triggered after first contact. */
public final class PhelonianTradeTalk {
    public static final AlienTalkTable TABLE = new AlienTalkTable(
            7,
            MenuId.GREETING.menu(Transition.opensMenu(Question.WHO_ARE_YOU, 2, MenuId.IDENTIFICATION)),
            MenuId.IDENTIFICATION.menu(Transition.opensMenu(Question.HOW_HELP_US, 3, MenuId.OFFER_SELECTION)),
            MenuId.OFFER_SELECTION.menu(
                    Transition.opensMenu(Question.WHAT_TECHNOLOGY, 5, MenuId.TANK_BARTER),
                    Transition.returnsToCommand(Question.ACCEPT_PRICE_10, 6, Effect.SELL_ORE2_AT_10),
                    Transition.opensMenu(Question.DEMAND_MORE, 4, MenuId.PRICE_NEGOTIATION)),
            MenuId.PRICE_NEGOTIATION.menu(
                    Transition.returnsToCommand(Question.ACCEPT_PRICE_12, 6, Effect.SELL_ORE2_AT_12),
                    Transition.returnsToCommand(Question.REFUSE_OFFER, 7)),
            MenuId.TANK_BARTER.menu(
                    Transition.opensMenu(Question.SELL_ORE_INSTEAD, 4, MenuId.PRICE_NEGOTIATION),
                    Transition.returnsToCommand(Question.TRADE_FOR_TANK, 6, Effect.TRADE_HALF_ORE2_FOR_BATTLE_TANK)));

    private PhelonianTradeTalk() {}

    private enum Question implements AlienTalkTable.Question {
        WHO_ARE_YOU(1),
        HOW_HELP_US(2),
        SELL_ORE_INSTEAD(3),
        WHAT_TECHNOLOGY(4),
        ACCEPT_PRICE_10(5),
        DEMAND_MORE(6),
        REFUSE_OFFER(7),
        ACCEPT_PRICE_12(8),
        TRADE_FOR_TANK(9);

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
        IDENTIFICATION(2),
        OFFER_SELECTION(3),
        PRICE_NEGOTIATION(4),
        TANK_BARTER(5);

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
