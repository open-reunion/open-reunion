package org.openreunion.diplomacy.jaanosian;

import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.MenuRef;
import org.openreunion.diplomacy.AlienTalkTable.Transition;

/** The Jaanosian request to borrow the player's senior scientist. */
public final class ScientistLoanTalk {
    private static final Transition LEND_SCIENTIST =
            Transition.returnsToCommand(Question.LEND_SCIENTIST, 5, Effect.LEND_SCIENTIST);

    public static final AlienTalkTable TABLE = new AlienTalkTable(
            2,
            MenuId.GREETING.menu(
                    Transition.opensMenu(Question.ACKNOWLEDGE_TRANSLATION, 2, MenuId.COLLABORATION_PROPOSAL)),
            MenuId.COLLABORATION_PROPOSAL.menu(Transition.opensMenu(Question.ASK_FOR_DETAILS, 3, MenuId.LOAN_REQUEST)),
            MenuId.LOAN_REQUEST.menu(Transition.opensMenu(Question.ASK_HOW_TO_HELP, 4, MenuId.LOAN_DECISION)),
            MenuId.LOAN_DECISION.menu(
                    LEND_SCIENTIST,
                    Transition.opensMenu(
                            Question.OBJECT_TO_LOAN, 6, MenuId.RECONSIDER_LOAN, Effect.DECLINE_SCIENTIST_LOAN)),
            MenuId.RECONSIDER_LOAN.menu(
                    LEND_SCIENTIST,
                    Transition.returnsToCommand(Question.CONFIRM_REFUSAL, 7, Effect.DECLINE_SCIENTIST_LOAN)));

    private ScientistLoanTalk() {}

    private enum Question implements AlienTalkTable.Question {
        ACKNOWLEDGE_TRANSLATION(1),
        ASK_FOR_DETAILS(2),
        ASK_HOW_TO_HELP(3),
        LEND_SCIENTIST(4),
        OBJECT_TO_LOAN(5),
        CONFIRM_REFUSAL(6);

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
        COLLABORATION_PROPOSAL(2),
        LOAN_REQUEST(3),
        LOAN_DECISION(4),
        RECONSIDER_LOAN(5);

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
