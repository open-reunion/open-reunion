package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.OpenMenu;
import org.openreunion.diplomacy.AlienTalkTable.Reply;
import org.openreunion.diplomacy.AlienTalkTable.ReturnToCommandRoom;
import org.openreunion.diplomacy.AlienTalkTable.Transition;
import org.openreunion.diplomacy.catalogue.AlienTalkCatalogue;
import org.openreunion.persistence.SettledInteraction;

class AlienTalkInteractionTest {
    @Test
    @DisplayName(
            "Distinct device refusals remain distinguishable by selectedQuestion and restore distinctly from native tuples")
    void locksAndRestoresSharedLegacyExitReply() {
        AlienTalkTable table = AlienTalkCatalogue.require(3);
        var menu = new AlienTalkInteraction.ChoiceReady(table, 3);
        Transition refuseDeal = table.transition(3, 3).orElseThrow();
        Transition declineObject = table.transition(3, 4).orElseThrow();

        var lockedFromRefuse = new AlienTalkInteraction.LockedReply(menu, 3, refuseDeal.reply());
        var lockedFromDecline = new AlienTalkInteraction.LockedReply(menu, 4, declineObject.reply());
        var refuseSnapshot = new SettledInteraction.AlienTalk(3, 3, true, 3, 5, 0);
        var declineSnapshot = new SettledInteraction.AlienTalk(3, 3, true, 4, 5, 0);

        assertThat(refuseDeal.question()).isNotEqualTo(declineObject.question());
        assertThat(lockedFromRefuse).isNotEqualTo(lockedFromDecline);
        assertThat(lockedFromRefuse.snapshot()).isEqualTo(refuseSnapshot);
        assertThat(lockedFromDecline.snapshot()).isEqualTo(declineSnapshot);
        assertThat(AlienTalkInteraction.restore(refuseSnapshot)).isEqualTo(lockedFromRefuse);
        assertThat(AlienTalkInteraction.restore(declineSnapshot)).isEqualTo(lockedFromDecline);
    }

    @Test
    @DisplayName("ChoiceReady and OpenMenu LockedReply interactions round-trip through SettledInteraction snapshots")
    void roundTripsChoiceReadyAndOpenMenuReplies() {
        AlienTalkTable table = AlienTalkCatalogue.require(2);
        var menu = new AlienTalkInteraction.ChoiceReady(table, 2);
        var unlockedSnapshot = new SettledInteraction.AlienTalk(2, 2, false, 0, 0, 0);
        assertThat(menu.snapshot()).isEqualTo(unlockedSnapshot);
        assertThat(AlienTalkInteraction.restore(unlockedSnapshot)).isEqualTo(menu);

        Reply reply = table.transition(2, 2).orElseThrow().reply();
        var locked = new AlienTalkInteraction.LockedReply(menu, 2, reply);
        var lockedSnapshot = new SettledInteraction.AlienTalk(2, 2, true, 2, 3, 3);
        assertThat(locked.snapshot()).isEqualTo(lockedSnapshot);
        assertThat(AlienTalkInteraction.restore(lockedSnapshot)).isEqualTo(locked);
    }

    @Test
    @DisplayName(
            "AlienTalkInteraction rejects null inputs, invalid menu numbers, invalid selectedQuestion, and mismatched replies")
    void rejectsInvalidInteractionStates() {
        AlienTalkTable table = AlienTalkCatalogue.require(2);
        var menu = new AlienTalkInteraction.ChoiceReady(table, 2);
        Reply otherMenuReply = new Reply(2, new OpenMenu(2));
        Reply wrongContinuation = new Reply(3, new ReturnToCommandRoom());

        assertThatNullPointerException().isThrownBy(() -> AlienTalkInteraction.restore(null));
        assertThatNullPointerException().isThrownBy(() -> new AlienTalkInteraction.ChoiceReady(null, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new AlienTalkInteraction.ChoiceReady(table, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new AlienTalkInteraction.ChoiceReady(table, 99));

        assertThatNullPointerException()
                .isThrownBy(() -> new AlienTalkInteraction.LockedReply(null, 2, new Reply(3, new OpenMenu(3))));
        assertThatNullPointerException().isThrownBy(() -> new AlienTalkInteraction.LockedReply(menu, 2, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new AlienTalkInteraction.LockedReply(menu, 0, new Reply(3, new OpenMenu(3))));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new AlienTalkInteraction.LockedReply(menu, 99, new Reply(3, new OpenMenu(3))));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new AlienTalkInteraction.LockedReply(menu, 2, otherMenuReply));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new AlienTalkInteraction.LockedReply(menu, 2, wrongContinuation));
    }
}
