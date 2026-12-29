package org.openreunion.diplomacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.Menu;
import org.openreunion.diplomacy.AlienTalkTable.MenuRef;
import org.openreunion.diplomacy.AlienTalkTable.OpenMenu;
import org.openreunion.diplomacy.AlienTalkTable.Question;
import org.openreunion.diplomacy.AlienTalkTable.Reply;
import org.openreunion.diplomacy.AlienTalkTable.ReturnToCommandRoom;
import org.openreunion.diplomacy.AlienTalkTable.Transition;

class AlienTalkTableTest {
    @Test
    @DisplayName("An alien table keeps option order, opening menu, MenuRef factory data, and menu-scoped transitions")
    void keepsOrderedOptionsOpeningMenuAndMenuScopedTransitions() {
        Transition repeated = Transition.returnsToCommand(Choice.DECLINE, 6, Effect.ACCEPT_KALL_STARFIGHTERS);
        Transition customInquire =
                Transition.opensMenu(new CustomQuestion(1), 2, TestMenu.SECOND, Effect.LEND_SCIENTIST);
        List<Transition> authored = new ArrayList<>(List.of(repeated, customInquire));
        Menu openingMenu = TestMenu.THIRD.menu(authored);
        var table = new AlienTalkTable(5, openingMenu, TestMenu.SECOND.menu(repeated));
        authored.clear();

        assertThat(table.talkId()).isEqualTo(5);
        assertThat(table.openingMenuNumber()).isEqualTo(3);
        assertThat(table.hasMenu(3)).isTrue();
        assertThat(table.hasMenu(2)).isTrue();
        assertThat(table.hasMenu(0)).isFalse();
        assertThat(table.hasMenu(1)).isFalse();
        assertThat(table.questionIds(3)).containsExactly(5, 1);
        assertThat(table.questionIds(2)).containsExactly(5);
        assertThat(table.questionIds(99)).isEmpty();
        assertThatThrownBy(() -> table.questionIds(3).add(99)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> openingMenu.options().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(table.transition(3, 5)).contains(repeated);
        assertThat(table.transition(3, 1)).contains(customInquire);
        assertThat(customInquire.effect()).isEqualTo(Effect.LEND_SCIENTIST);
        assertThat(Transition.opensMenu(Choice.INQUIRE, 2, 2).effect()).isEqualTo(Effect.NONE);
        assertThat(Transition.returnsToCommand(Choice.DECLINE, 6).effect()).isEqualTo(Effect.NONE);
        assertThat(table.transition(2, 5)).contains(repeated);
        assertThat(table.transition(2, 1)).isEmpty();
        assertThat(table.transition(99, 5)).isEmpty();
    }

    @Test
    @DisplayName("Transition and Menu preserve record value equality across independent instances")
    void transitionAndMenuPreserveRecordValueEquality() {
        Transition first = Transition.opensMenu(Choice.INQUIRE, 2, 2, Effect.NONE);
        Transition second = Transition.opensMenu(Choice.INQUIRE, 2, TestMenu.SECOND);
        Menu menuOne = TestMenu.FIRST.menu(first);
        Menu menuTwo = new Menu(1, List.of(second));

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        assertThat(menuOne).isEqualTo(menuTwo).hasSameHashCodeAs(menuTwo);
    }

    @Test
    @DisplayName("hasReply matches admitted OpenMenu and exit replies within the target menu only")
    void hasReplyMatchesAdmittedOpenMenuAndExitRepliesOnly() {
        Reply exitReply = new Reply(5, new ReturnToCommandRoom());
        Reply nextMenuReply = new Reply(4, new OpenMenu(2));
        var table = new AlienTalkTable(
                3,
                TestMenu.FIRST.menu(
                        Transition.returnsToCommand(Choice.DECLINE, 5),
                        Transition.returnsToCommand(new CustomQuestion(2), 5),
                        Transition.opensMenu(Choice.INQUIRE, 4, TestMenu.SECOND)),
                TestMenu.SECOND.menu(Transition.returnsToCommand(Choice.ACCEPT, 6)));

        assertThat(table.hasReply(1, exitReply)).isTrue();
        assertThat(table.hasReply(1, nextMenuReply)).isTrue();
        assertThat(table.hasReply(1, new Reply(6, new ReturnToCommandRoom()))).isFalse();
        assertThat(table.hasReply(1, new Reply(5, new OpenMenu(2)))).isFalse();
        assertThat(table.hasReply(1, new Reply(4, new ReturnToCommandRoom()))).isFalse();
        assertThat(table.hasReply(1, new Reply(4, new OpenMenu(1)))).isFalse();
        assertThat(table.hasReply(2, exitReply)).isFalse();
        assertThat(table.hasReply(2, new Reply(6, new ReturnToCommandRoom()))).isTrue();
        assertThat(table.hasReply(99, exitReply)).isFalse();
        assertThatNullPointerException().isThrownBy(() -> table.hasReply(1, null));
    }

    @Test
    @DisplayName("Alien talk constructors and factories reject invalid IDs, missing targets, and null arguments")
    void rejectsInvalidOrNullTableComponents() {
        Transition decline = Transition.returnsToCommand(Choice.DECLINE, 6);
        Menu validOpening = TestMenu.FIRST.menu(decline);
        Menu validSecond = TestMenu.SECOND.menu(decline);

        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMenu(0));
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMenu(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Reply(0, new ReturnToCommandRoom()));
        assertThatIllegalArgumentException().isThrownBy(() -> new Reply(-2, new ReturnToCommandRoom()));
        assertThatNullPointerException().isThrownBy(() -> new Reply(1, null));

        assertThatIllegalArgumentException().isThrownBy(() -> Transition.returnsToCommand(new CustomQuestion(0), 2));
        assertThatIllegalArgumentException().isThrownBy(() -> Transition.returnsToCommand(new CustomQuestion(-1), 2));
        assertThatIllegalArgumentException().isThrownBy(() -> Transition.opensMenu(Choice.INQUIRE, 2, 0, Effect.NONE));
        assertThatNullPointerException().isThrownBy(() -> Transition.returnsToCommand(null, 2));
        assertThatNullPointerException().isThrownBy(() -> Transition.returnsToCommand(Choice.INQUIRE, 2, null));
        assertThatNullPointerException().isThrownBy(() -> Transition.opensMenu(Choice.INQUIRE, 2, (MenuRef) null));
        assertThatNullPointerException()
                .isThrownBy(() -> Transition.opensMenu(Choice.INQUIRE, 2, (MenuRef) null, Effect.NONE));
        assertThatNullPointerException()
                .isThrownBy(() -> Transition.opensMenu(Choice.INQUIRE, 2, TestMenu.SECOND, null));
        assertThatNullPointerException().isThrownBy(() -> new Transition(Choice.INQUIRE, null, Effect.NONE));

        assertThatIllegalArgumentException().isThrownBy(() -> new Menu(0, List.of(decline)));
        assertThatIllegalArgumentException().isThrownBy(() -> new Menu(-1, List.of(decline)));
        assertThatIllegalArgumentException().isThrownBy(() -> new Menu(1, List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> TestMenu.FIRST.menu(List.of()));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Menu(1, List.of(decline, Transition.returnsToCommand(Choice.DECLINE_AGAIN, 7))));
        assertThatNullPointerException().isThrownBy(() -> new Menu(1, null));
        assertThatNullPointerException().isThrownBy(() -> TestMenu.FIRST.menu((List<Transition>) null));
        assertThatNullPointerException().isThrownBy(() -> TestMenu.FIRST.menu(Arrays.asList(decline, null)));
        assertThatNullPointerException().isThrownBy(() -> TestMenu.FIRST.menu((Transition[]) null));
        assertThatNullPointerException().isThrownBy(() -> TestMenu.FIRST.menu(decline, null));

        assertThatIllegalArgumentException().isThrownBy(() -> new AlienTalkTable(0, validOpening));
        assertThatIllegalArgumentException().isThrownBy(() -> new AlienTalkTable(-1, validOpening));
        assertThatIllegalArgumentException().isThrownBy(() -> new AlienTalkTable(5, validOpening, validOpening));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new AlienTalkTable(5, validOpening, validSecond, validSecond));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> new AlienTalkTable(5, TestMenu.FIRST.menu(Transition.opensMenu(Choice.INQUIRE, 2, 2))));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new AlienTalkTable(
                        5, validOpening, TestMenu.SECOND.menu(Transition.opensMenu(Choice.INQUIRE, 2, 99))));
        assertThatNullPointerException().isThrownBy(() -> new AlienTalkTable(5, null));
        assertThatNullPointerException().isThrownBy(() -> new AlienTalkTable(5, validOpening, (Menu[]) null));
        assertThatNullPointerException().isThrownBy(() -> new AlienTalkTable(5, validOpening, (Menu) null));
    }

    private enum Choice implements Question {
        INQUIRE(1),
        DECLINE(5),
        DECLINE_AGAIN(5),
        ACCEPT(6);

        private final int questionId;

        Choice(int questionId) {
            this.questionId = questionId;
        }

        @Override
        public int questionId() {
            return questionId;
        }
    }

    private enum TestMenu implements MenuRef {
        FIRST(1),
        SECOND(2),
        THIRD(3);

        private final int number;

        TestMenu(int number) {
            this.number = number;
        }

        @Override
        public int menuNumber() {
            return number;
        }
    }

    private record CustomQuestion(int questionId) implements Question {}
}
