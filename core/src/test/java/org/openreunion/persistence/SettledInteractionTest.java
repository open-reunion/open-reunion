package org.openreunion.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SettledInteractionTest {
    @Test
    @DisplayName("SettledInteraction.AlienTalk admits valid choice-ready, reopen-reply, and exit-reply tuples")
    void admitsValidAlienTalkTuples() {
        var choiceReady = new SettledInteraction.AlienTalk(2, 1, false, 0, 0, 0);
        var reopenReply = new SettledInteraction.AlienTalk(5, 3, true, 6, 3, 4);
        var prisonerReopen = new SettledInteraction.AlienTalk(6, 1, true, 2, 3, 2);
        var prisonerNextMenuReopen = new SettledInteraction.AlienTalk(6, 2, true, 4, 4, 3);
        var exitReply = new SettledInteraction.AlienTalk(5, 4, true, 4, 5, 0);
        var prisonerExitReply = new SettledInteraction.AlienTalk(6, 3, true, 5, 2, 0);
        var deviceRefuse = new SettledInteraction.AlienTalk(3, 3, true, 3, 5, 0);
        var deviceDecline = new SettledInteraction.AlienTalk(3, 3, true, 4, 5, 0);

        assertThat(choiceReady.locked()).isFalse();
        assertThat(reopenReply.nextMenuNumber()).isEqualTo(4);
        assertThat(prisonerReopen.nextMenuNumber()).isEqualTo(2);
        assertThat(prisonerNextMenuReopen.nextMenuNumber()).isEqualTo(3);
        assertThat(exitReply.nextMenuNumber()).isZero();
        assertThat(prisonerExitReply.nextMenuNumber()).isZero();
        assertThat(deviceRefuse).isNotEqualTo(deviceDecline);
        assertThat(deviceRefuse.selectedQuestion()).isEqualTo(3);
        assertThat(deviceDecline.selectedQuestion()).isEqualTo(4);
    }

    @Test
    @DisplayName(
            "SettledInteraction.AlienTalk rejects unsupported talks, invalid menus, mismatched questions, and mismatched reply tuples")
    void rejectsInvalidAlienTalkTuplesWithExpectedMessages() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(1, 1, false, 0, 0, 0))
                .withMessage("Unsupported AlienTalk id: 1");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(5, 9, false, 0, 0, 0))
                .withMessage("Invalid menuNumber 9 for AlienTalk 5");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(6, 4, false, 0, 0, 0))
                .withMessage("Invalid menuNumber 4 for AlienTalk 6");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(6, 2, true, 4, 4, 0))
                .withMessage("Invalid locked AlienTalk tuple: talk=6, menu=2, question=4, reply=4, nextMenu=0");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(2, 1, false, 1, 0, 0))
                .withMessage("Choice-ready AlienTalk cannot carry selectedQuestion, replyLine, or nextMenuNumber");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(2, 1, false, 0, 2, 0))
                .withMessage("Choice-ready AlienTalk cannot carry selectedQuestion, replyLine, or nextMenuNumber");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(2, 1, false, 0, 0, 2))
                .withMessage("Choice-ready AlienTalk cannot carry selectedQuestion, replyLine, or nextMenuNumber");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(5, 4, true, 0, 5, 0))
                .withMessage("Invalid locked AlienTalk tuple: talk=5, menu=4, question=0, reply=5, nextMenu=0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(5, 4, true, 5, 5, 0))
                .withMessage("Invalid locked AlienTalk tuple: talk=5, menu=4, question=5, reply=5, nextMenu=0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(5, 4, true, 4, 5, 2))
                .withMessage("Invalid locked AlienTalk tuple: talk=5, menu=4, question=4, reply=5, nextMenu=2");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(5, 4, true, 4, 0, 0))
                .withMessage("Invalid locked AlienTalk tuple: talk=5, menu=4, question=4, reply=0, nextMenu=0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(5, 4, true, 4, -1, 0))
                .withMessage("Invalid locked AlienTalk tuple: talk=5, menu=4, question=4, reply=-1, nextMenu=0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SettledInteraction.AlienTalk(5, 4, true, 4, 5, -1))
                .withMessage("Invalid locked AlienTalk tuple: talk=5, menu=4, question=4, reply=5, nextMenu=-1");
    }
}
