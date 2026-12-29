package org.openreunion.diplomacy.morgrul;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.OpenMenu;
import org.openreunion.diplomacy.AlienTalkTable.ReturnToCommandRoom;

class PrisonerTalkTest {
    @Test
    @DisplayName("PrisonerTalk defines Menus 1 through 3, interrogation branch, and prisoner-release delay effect")
    void definesAllThreeMenusAndBranchEffects() {
        assertThat(PrisonerTalk.TABLE.talkId()).isEqualTo(6);
        assertThat(PrisonerTalk.TABLE.openingMenuNumber()).isEqualTo(1);
        assertThat(PrisonerTalk.TABLE.questionIds(1)).containsExactly(1, 2, 3);
        assertThat(PrisonerTalk.TABLE.questionIds(2)).containsExactly(4);
        assertThat(PrisonerTalk.TABLE.questionIds(3)).containsExactly(5, 6);

        var t1 = PrisonerTalk.TABLE.transition(1, 1).orElseThrow();
        assertThat(t1.reply().line()).isEqualTo(2);
        assertThat(t1.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
        assertThat(t1.effect()).isEqualTo(Effect.NONE);

        var t2 = PrisonerTalk.TABLE.transition(1, 2).orElseThrow();
        assertThat(t2.reply().line()).isEqualTo(3);
        assertThat(t2.reply().continuation()).isEqualTo(new OpenMenu(2));
        assertThat(t2.effect()).isEqualTo(Effect.CANCEL_KALL_BETRAYAL);

        var t3 = PrisonerTalk.TABLE.transition(1, 3).orElseThrow();
        assertThat(t3.reply().line()).isEqualTo(5);
        assertThat(t3.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
        assertThat(t3.effect()).isEqualTo(Effect.NONE);

        var t4 = PrisonerTalk.TABLE.transition(2, 4).orElseThrow();
        assertThat(t4.reply().line()).isEqualTo(4);
        assertThat(t4.reply().continuation()).isEqualTo(new OpenMenu(3));
        assertThat(t4.effect()).isEqualTo(Effect.NONE);

        var t5 = PrisonerTalk.TABLE.transition(3, 5).orElseThrow();
        assertThat(t5.reply().line()).isEqualTo(2);
        assertThat(t5.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
        assertThat(t5.effect()).isEqualTo(Effect.DELAY_MORGRUL_THIRD_WAVE);

        var t6 = PrisonerTalk.TABLE.transition(3, 6).orElseThrow();
        assertThat(t6.reply().line()).isEqualTo(5);
        assertThat(t6.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
        assertThat(t6.effect()).isEqualTo(Effect.NONE);
    }
}
