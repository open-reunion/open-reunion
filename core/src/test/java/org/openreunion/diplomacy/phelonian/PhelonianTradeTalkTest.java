package org.openreunion.diplomacy.phelonian;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.diplomacy.AlienTalkTable.Effect;
import org.openreunion.diplomacy.AlienTalkTable.OpenMenu;
import org.openreunion.diplomacy.AlienTalkTable.ReturnToCommandRoom;

class PhelonianTradeTalkTest {
    @Test
    @DisplayName("PhelonianTradeTalk defines Menus 1 through 5 and exact mineral-trade and barter effects")
    void definesAllFiveMenusAndTradeEffects() {
        assertThat(PhelonianTradeTalk.TABLE.talkId()).isEqualTo(7);
        assertThat(PhelonianTradeTalk.TABLE.openingMenuNumber()).isEqualTo(1);
        assertThat(PhelonianTradeTalk.TABLE.questionIds(1)).containsExactly(1);
        assertThat(PhelonianTradeTalk.TABLE.questionIds(2)).containsExactly(2);
        assertThat(PhelonianTradeTalk.TABLE.questionIds(3)).containsExactly(4, 5, 6);
        assertThat(PhelonianTradeTalk.TABLE.questionIds(4)).containsExactly(8, 7);
        assertThat(PhelonianTradeTalk.TABLE.questionIds(5)).containsExactly(3, 9);

        var q1 = PhelonianTradeTalk.TABLE.transition(1, 1).orElseThrow();
        assertThat(q1.reply().line()).isEqualTo(2);
        assertThat(q1.reply().continuation()).isEqualTo(new OpenMenu(2));
        assertThat(q1.effect()).isEqualTo(Effect.NONE);

        var q2 = PhelonianTradeTalk.TABLE.transition(2, 2).orElseThrow();
        assertThat(q2.reply().line()).isEqualTo(3);
        assertThat(q2.reply().continuation()).isEqualTo(new OpenMenu(3));
        assertThat(q2.effect()).isEqualTo(Effect.NONE);

        var q4 = PhelonianTradeTalk.TABLE.transition(3, 4).orElseThrow();
        assertThat(q4.reply().line()).isEqualTo(5);
        assertThat(q4.reply().continuation()).isEqualTo(new OpenMenu(5));
        assertThat(q4.effect()).isEqualTo(Effect.NONE);

        var q5 = PhelonianTradeTalk.TABLE.transition(3, 5).orElseThrow();
        assertThat(q5.reply().line()).isEqualTo(6);
        assertThat(q5.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
        assertThat(q5.effect()).isEqualTo(Effect.SELL_ORE2_AT_10);

        var q6 = PhelonianTradeTalk.TABLE.transition(3, 6).orElseThrow();
        assertThat(q6.reply().line()).isEqualTo(4);
        assertThat(q6.reply().continuation()).isEqualTo(new OpenMenu(4));
        assertThat(q6.effect()).isEqualTo(Effect.NONE);

        var q8 = PhelonianTradeTalk.TABLE.transition(4, 8).orElseThrow();
        assertThat(q8.reply().line()).isEqualTo(6);
        assertThat(q8.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
        assertThat(q8.effect()).isEqualTo(Effect.SELL_ORE2_AT_12);

        var q7 = PhelonianTradeTalk.TABLE.transition(4, 7).orElseThrow();
        assertThat(q7.reply().line()).isEqualTo(7);
        assertThat(q7.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
        assertThat(q7.effect()).isEqualTo(Effect.NONE);

        var q3 = PhelonianTradeTalk.TABLE.transition(5, 3).orElseThrow();
        assertThat(q3.reply().line()).isEqualTo(4);
        assertThat(q3.reply().continuation()).isEqualTo(new OpenMenu(4));
        assertThat(q3.effect()).isEqualTo(Effect.NONE);

        var q9 = PhelonianTradeTalk.TABLE.transition(5, 9).orElseThrow();
        assertThat(q9.reply().line()).isEqualTo(6);
        assertThat(q9.reply().continuation()).isEqualTo(new ReturnToCommandRoom());
        assertThat(q9.effect()).isEqualTo(Effect.TRADE_HALF_ORE2_FOR_BATTLE_TANK);
    }
}
