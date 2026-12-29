package org.openreunion.diplomacy.eran;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.OpenMenu;
import org.openreunion.diplomacy.AlienTalkTable.ReturnToCommandRoom;

class EranRescueTalkTest {
    @Test
    @DisplayName("EranRescueTalk defines Menus 1 through 3 and exact alliance and refusal transitions")
    void definesAllThreeMenusAndRescueEffects() {
        assertThat(EranRescueTalk.TABLE.talkId()).isEqualTo(9);
        assertThat(EranRescueTalk.TABLE.openingMenuNumber()).isEqualTo(1);
        assertThat(EranRescueTalk.TABLE.questionIds(1)).containsExactly(1);
        assertThat(EranRescueTalk.TABLE.questionIds(2)).containsExactly(2);
        assertThat(EranRescueTalk.TABLE.questionIds(3)).containsExactly(3, 4);

        var q1 = EranRescueTalk.TABLE.transition(1, 1).orElseThrow();
        assertThat(q1.reply().line()).isEqualTo(2);
        assertThat(q1.reply().continuation()).isEqualTo(new OpenMenu(2));
        assertThat(q1.effect()).isEqualTo(Effect.NONE);

        var q2 = EranRescueTalk.TABLE.transition(2, 2).orElseThrow();
        assertThat(q2.reply().line()).isEqualTo(3);
        assertThat(q2.reply().continuation()).isEqualTo(new OpenMenu(3));
        assertThat(q2.effect()).isEqualTo(Effect.NONE);

        var q3 = EranRescueTalk.TABLE.transition(3, 3).orElseThrow();
        assertThat(q3.reply().line()).isEqualTo(4);
        assertThat(q3.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
        assertThat(q3.effect()).isEqualTo(Effect.ALLY_ERANS);

        var q4 = EranRescueTalk.TABLE.transition(3, 4).orElseThrow();
        assertThat(q4.reply().line()).isEqualTo(5);
        assertThat(q4.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
        assertThat(q4.effect()).isEqualTo(Effect.NONE);
    }
}
